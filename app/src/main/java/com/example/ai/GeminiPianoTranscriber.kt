package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import com.example.music.ScoreSanitizer
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.*
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.abs

private const val TAG = "GeminiPianoTranscriber"
private const val PRIMARY_TIMEOUT_MS = 90_000L
private const val FALLBACK_TIMEOUT_MS = 90_000L
private const val MAX_DIRECT_VIDEO_BYTES = 14 * 1024 * 1024
private const val MAX_DIRECT_AUDIO_BYTES = 16 * 1024 * 1024
private const val MAX_EXTRACTED_AUDIO_BYTES = 11 * 1024 * 1024

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class PreparedMediaPayload(
    val fileName: String,
    val sourceLabel: String,
    val durationMs: Long,
    val inlineBytes: ByteArray?,
    val inlineMimeType: String?,
    val keyframes: List<Bitmap>
)

class GeminiPianoTranscriber(private val context: Context) {

    private val noteSchema = Schema.obj(
        properties = mapOf(
            "midi" to Schema.integer(description = "MIDI pitch 21 (A0) to 108 (C8), Middle C4 = 60. Omit for rests"),
            "rest" to Schema.boolean(description = "True ONLY for a printed/audible rest (then midi is omitted)"),
            "hand" to Schema.enumeration(listOf("R", "L"), description = "Piano hand: R = treble/right, L = bass/left"),
            "beat" to Schema.double(description = "0-based quarter-note beat offset inside the measure (e.g. 0.0, 0.5, 1.0)"),
            "dur" to Schema.double(description = "Duration in quarter-note beats (0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0)"),
            "step" to Schema.enumeration(listOf("C", "D", "E", "F", "G", "A", "B"), description = "Diatonic letter spelling matching key"),
            "alter" to Schema.integer(description = "Semitone alteration: -1 flat, 0 natural, 1 sharp"),
            "tieStart" to Schema.boolean(description = "True if note ties forward into next note"),
            "tieStop" to Schema.boolean(description = "True if note continues a tie from previous note"),
            "finger" to Schema.integer(description = "Recommended piano finger 1..5"),
            "vel" to Schema.integer(description = "MIDI velocity 30..120")
        ),
        optionalProperties = listOf("midi", "rest", "step", "alter", "tieStart", "tieStop", "finger", "vel")
    )

    private val pedalSchema = Schema.obj(
        properties = mapOf(
            "beat" to Schema.double(description = "0-based beat inside the measure"),
            "down" to Schema.boolean(description = "true for Ped. depress, false for * release"),
            "type" to Schema.enumeration(listOf("SUSTAIN", "SOSTENUTO", "UNA_CORDA"))
        ),
        optionalProperties = listOf("type")
    )

    private val measureSchema = Schema.obj(
        properties = mapOf(
            "number" to Schema.integer(description = "1-based measure number"),
            "tempoBpm" to Schema.integer(description = "Optional measure tempo override in BPM"),
            "notes" to Schema.array(items = noteSchema, description = "All RH & LH piano notes in this measure"),
            "pedals" to Schema.array(items = pedalSchema, description = "Optional pedal markings in this measure")
        ),
        optionalProperties = listOf("tempoBpm", "pedals")
    )

    private val transcriptionSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Detected song or piece title"),
            "composer" to Schema.string(description = "Composer, pianist, or arrangement credit"),
            "keyFifths" to Schema.integer(description = "Key signature circle-of-fifths from -7 (Cb) to +7 (C#), C major/A minor = 0"),
            "keyMode" to Schema.enumeration(listOf("major", "minor"), description = "Mode of key signature"),
            "timeBeats" to Schema.integer(description = "Time signature numerator (e.g. 4, 3, 6, 2)"),
            "timeBeatType" to Schema.integer(description = "Time signature denominator (4 or 8)"),
            "tempoBpm" to Schema.integer(description = "Estimated tempo in quarter-note BPM (40..220)"),
            "chordProgression" to Schema.array(items = Schema.string(), description = "Main harmonic chord progression symbols"),
            "musicalAnalysis" to Schema.string(description = "Concise Vietnamese explanation of key, meter, melody/accompaniment voicing, and pedal"),
            "measures" to Schema.array(items = measureSchema, description = "Sequential transcribed piano measures")
        ),
        optionalProperties = listOf("chordProgression")
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = transcriptionSchema
        maxOutputTokens = 32768
        temperature = 0.1f
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val systemPrompt = """
        You are an expert concert pianist, music engraver, Optical Music Recognition (OMR) specialist, and polyphonic audio-to-score transcriber.
        Transcribe the provided piano video, audio recording, or sheet music (PDF pages / score image) into an accurate two-hand Grand Staff piano score.

        ACCURACY RULES (most important):
        1. Output ONLY real playable notes and rests. NEVER turn non-note symbols into notes: clefs, key/time signature glyphs, accidental glyphs by themselves,
           dynamics (p, f, cresc.), tempo/text words, lyrics, chord-name letters, fingering numbers, slurs, phrase marks, articulations, ornaments, repeat/volta signs,
           page numbers, titles, headers/footers and watermarks are NOT notes.
        2. Do NOT invent, guess, or "fill in" music that is not clearly visible/audible. If a passage is unreadable, output a rest for it rather than random notes.
        3. Every measure must be rhythmically exact: for EACH hand, durations of consecutive notes/rests must add up to exactly the bar length
           (bar length in quarter beats = timeBeats * 4 / timeBeatType). Chord notes share the same beat. Use rests (rest=true) for silences.
        4. Identify the exact KEY SIGNATURE (keyFifths -7..7, keyMode), TIME SIGNATURE and TEMPO. Apply the key signature to every note: an F in G major is F#, so midi must be F#
           unless a natural sign cancels it. Remember that an accidental stays in force until the end of the measure for that octave.
        5. Treble staff = hand "R", bass staff = hand "L". Check octaves carefully: middle C = 60 sits on the first ledger line below the treble staff / above the bass staff.
        6. Read in strict left-to-right, top-to-bottom system order; do not skip or repeat measures; do not expand repeats. A pickup (anacrusis) measure is allowed to be short.
        7. Use ties (tieStart/tieStop) only for real ties between same-pitch notes. Ignore grace notes unless they are clearly printed as full-size notes.
        8. Use enharmonic spelling (step & alter) consistent with the key signature.
        9. For video/audio: use BOTH visual keyboard/finger cues and audio pitch cues to lock octaves, chord voicings and RH/LH assignment.
        10. Add sustain pedal events only when printed (Ped. / *) or clearly audible. Fingerings only when printed, otherwise omit.
        11. Quantize beats to musical subdivisions (0.0, 0.25, 0.5, 0.75, 1.0, 1.5, ...) strictly inside each measure.
        12. Write musicalAnalysis in short, clear Vietnamese: key, meter, tempo, chord progression, hand phrasing.
    """.trimIndent()

    private val primaryModel by lazy {
        // gemini-4-hydrogen rejects ThinkingLevel.MINIMAL with HTTP 400; LOW keeps latency low safely.
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = content { text(systemPrompt) }
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content { text(systemPrompt) }
        )
    }

    suspend fun prepareMediaPayload(uri: Uri): PreparedMediaPayload = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val fileName = resolveFileName(uri) ?: "piano_clip"
        val rawMime = resolver.getType(uri).orEmpty().lowercase()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val isVideo = rawMime.startsWith("video/") || ext in setOf("mp4", "mov", "mkv", "webm", "3gp", "m4v")
        val mime = when {
            rawMime.isNotBlank() -> rawMime
            isVideo -> "video/mp4"
            ext == "mp3" -> "audio/mpeg"
            ext == "wav" -> "audio/wav"
            ext == "m4a" -> "audio/mp4"
            ext == "aac" -> "audio/aac"
            ext == "ogg" -> "audio/ogg"
            ext == "flac" -> "audio/flac"
            else -> "audio/mp4"
        }

        val retriever = MediaMetadataRetriever()
        val durationMs = try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }

        val declaredSize = queryFileSize(uri)
        if (!isVideo) {
            val bytes = readCappedBytes(uri, MAX_DIRECT_AUDIO_BYTES)
                ?: throw IllegalArgumentException(
                    "Tệp âm thanh vượt quá giới hạn 16 MB để gửi trực tiếp cho AI. Hãy cắt đoạn ngắn hơn."
                )
            if (bytes.isEmpty()) throw IllegalArgumentException("Tệp âm thanh rỗng hoặc không đọc được.")
            return@withContext PreparedMediaPayload(
                fileName = fileName,
                sourceLabel = "Audio (${formatMb(bytes.size)})",
                durationMs = durationMs,
                inlineBytes = bytes,
                inlineMimeType = mime,
                keyframes = emptyList()
            )
        }

        // Video handling: send full video directly when <= 14 MB; otherwise extract compact audio + 6 visual keyframes
        val smallVideoBytes = if (declaredSize in 1L..MAX_DIRECT_VIDEO_BYTES.toLong()) {
            readCappedBytes(uri, MAX_DIRECT_VIDEO_BYTES)
        } else if (declaredSize <= 0L) {
            readCappedBytes(uri, MAX_DIRECT_VIDEO_BYTES)
        } else {
            null
        }

        if (smallVideoBytes != null && smallVideoBytes.isNotEmpty()) {
            return@withContext PreparedMediaPayload(
                fileName = fileName,
                sourceLabel = "Video trực tiếp (${formatMb(smallVideoBytes.size)})",
                durationMs = durationMs,
                inlineBytes = smallVideoBytes,
                inlineMimeType = mime,
                keyframes = emptyList()
            )
        }

        val keyframes = extractVideoKeyframes(uri, durationMs, maxFrames = 6)
        val extractedAudio = extractCompactAudioM4a(uri)

        if (extractedAudio == null && keyframes.isEmpty()) {
            throw IllegalArgumentException(
                "Không thể đọc luồng âm thanh hoặc khung hình từ video này (kích thước quá lớn hoặc định dạng không hỗ trợ)."
            )
        }

        val labelParts = buildList {
            if (extractedAudio != null) add("Audio ${formatMb(extractedAudio.size)}")
            if (keyframes.isNotEmpty()) add("${keyframes.size} khung hình phím đàn")
        }
        PreparedMediaPayload(
            fileName = fileName,
            sourceLabel = labelParts.joinToString(" + "),
            durationMs = durationMs,
            inlineBytes = extractedAudio,
            inlineMimeType = if (extractedAudio != null) "audio/mp4" else null,
            keyframes = keyframes
        )
    }

    suspend fun transcribe(
        payload: PreparedMediaPayload,
        onStreamProgress: (Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val promptContent = content {
            payload.inlineBytes?.let { bytes ->
                val mime = payload.inlineMimeType ?: "audio/mp4"
                inlineData(bytes, mime)
            }
            payload.keyframes.forEach { bmp ->
                image(bmp)
            }
            val durationSec = (payload.durationMs / 1000.0).takeIf { it > 0.5 }
            val durHint = if (durationSec != null) "Duration: ${"%.1f".format(durationSec)} seconds." else ""
            text(
                "Transcribe this piano performance (${payload.fileName}; ${payload.sourceLabel}). $durHint " +
                    "Detect the exact key signature, time signature, tempo BPM, chords, right-hand melody/chords, " +
                    "left-hand bass/accompaniment, pedal markings (Ped./*), and 1-5 fingerings for up to 32 complete measures."
            )
        }

        val jsonText = try {
            runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        onStreamProgress(buffer.length)
                    }
                }
                buffer.toString()
            }
        } finally {
            payload.keyframes.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("Mô hình AI không trả về dữ liệu bản nhạc.")
        }

        return parseJsonToScore(jsonText, payload)
    }

    suspend fun transcribeSheetFile(
        file: File,
        title: String,
        isPdf: Boolean,
        onStreamProgress: (Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val (pageBitmaps, totalPages) = withContext(Dispatchers.IO) {
            if (!file.exists()) {
                throw IllegalStateException("Không tìm thấy tệp bản nhạc trên thiết bị.")
            }
            if (isPdf) {
                renderPdfPagesForOmr(file, maxPages = 6)
            } else {
                val bmp = decodeImageForOmr(file, maxDim = 2200)
                    ?: throw IllegalArgumentException("Không thể đọc ảnh bản nhạc này.")
                listOf(bmp) to 1
            }
        }

        if (pageBitmaps.isEmpty()) {
            throw IllegalStateException("Không thể trích xuất trang nào từ bản nhạc để nhận diện.")
        }

        val sourceLabel = if (isPdf) {
            "PDF OMR (${pageBitmaps.size}/$totalPages trang)"
        } else {
            "Ảnh bản nhạc OMR"
        }

        // One request per page: far fewer truncated answers and much better note accuracy than
        // sending every page in a single call. Page 1 sets key/time/tempo; later pages inherit it.
        var mergedRoot: JSONObject? = null
        var firstPageError: Exception? = null
        var streamedTotal = 0
        try {
            pageBitmaps.forEachIndexed { pageIdx, bmp ->
                currentCoroutineContext().ensureActive()
                val ctx = mergedRoot?.let { r ->
                    val measuresSoFar = r.optJSONArray("measures")?.length() ?: 0
                    " Continue the SAME piece: key signature keyFifths=${r.optInt("keyFifths", 0)} keyMode=${r.optString("keyMode", "major")}, " +
                        "time signature ${r.optInt("timeBeats", 4)}/${r.optInt("timeBeatType", 4)}, tempo ${r.optInt("tempoBpm", 100)} " +
                        "(reuse these values unless this page clearly prints a change). $measuresSoFar measures were already transcribed; " +
                        "number this page's measures starting at ${measuresSoFar + 1}."
                }.orEmpty()
                val pageContent = content {
                    image(bmp)
                    text(
                        "Perform accurate Optical Music Recognition (OMR) on page ${pageIdx + 1} of ${pageBitmaps.size} " +
                            "(document has $totalPages pages) of the piano score \"$title\" ($sourceLabel). " +
                            "Read the grand staff (Treble=R, Bass=L), key signature, time signature, tempo marking, " +
                            "measure-by-measure notes, rests, chords, accidentals, ties and pedal marks in strict reading order. " +
                            "Transcribe only printed notes - ignore text, dynamics, fingering numbers, slurs and other symbols.$ctx"
                    )
                }
                try {
                    val pageJson = runWithFallback { model ->
                        val buffer = StringBuilder()
                        model.generateContentStream(pageContent).collect { chunk ->
                            val delta = chunk.text
                            if (!delta.isNullOrEmpty()) {
                                buffer.append(delta)
                                onStreamProgress(streamedTotal + buffer.length)
                            }
                        }
                        buffer.toString()
                    }
                    streamedTotal += pageJson.length
                    val pageRoot = JSONObject(repairJson(pageJson))
                    val root = mergedRoot
                    if (root == null) {
                        if (!pageRoot.has("measures")) pageRoot.put("measures", JSONArray())
                        mergedRoot = pageRoot
                    } else {
                        val dst = root.optJSONArray("measures") ?: JSONArray().also { root.put("measures", it) }
                        val src = pageRoot.optJSONArray("measures")
                        if (src != null) {
                            for (i in 0 until src.length()) {
                                val m = src.optJSONObject(i) ?: continue
                                m.put("number", dst.length() + 1)
                                dst.put(m)
                            }
                        }
                    }
                } catch (e: Exception) {
                    // Real cancellation must stop everything; a per-page timeout is just a failed page.
                    if (e is CancellationException && e !is TimeoutCancellationException) throw e
                    Log.w(TAG, "OMR page ${pageIdx + 1} failed", e)
                    if (mergedRoot == null && firstPageError == null) firstPageError = e
                    // A later page failing must not throw away pages that already worked.
                }
            }
        } finally {
            pageBitmaps.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }

        val finalRoot = mergedRoot ?: throw (firstPageError
            ?: IllegalStateException("Mô hình AI không trả về dữ liệu nốt nhạc từ PDF/ảnh này."))
        val jsonText = finalRoot.toString()

        val payload = PreparedMediaPayload(
            fileName = title,
            sourceLabel = sourceLabel,
            durationMs = 0L,
            inlineBytes = null,
            inlineMimeType = null,
            keyframes = emptyList()
        )
        val (doc, report) = parseJsonToScore(jsonText, payload)
        return doc to report.copy(usedVisualKeyframes = true)
    }

    private fun renderPdfPagesForOmr(file: File, maxPages: Int): Pair<List<Bitmap>, Int> {
        val bitmaps = ArrayList<Bitmap>(maxPages)
        var totalPages = 0
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { pdf ->
                    totalPages = pdf.pageCount
                    if (totalPages <= 0) {
                        throw IllegalArgumentException("Tệp PDF không có trang nào.")
                    }
                    val renderCount = minOf(maxPages, totalPages)
                    for (i in 0 until renderCount) {
                        pdf.openPage(i).use { page ->
                            val pw = page.width.coerceAtLeast(1)
                            val ph = page.height.coerceAtLeast(1)
                            val targetW = 1700
                            val targetH = ((targetW.toFloat() / pw) * ph).toInt().coerceIn(200, 3000)
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmaps.add(bmp)
                        }
                    }
                }
            }
            return bitmaps to totalPages
        } catch (t: Throwable) {
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            throw t
        }
    }

    private fun decodeImageForOmr(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun parseJsonToScore(
        jsonText: String,
        payload: PreparedMediaPayload
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val root = JSONObject(repairJson(jsonText))
        val rawTitle = root.optString("title", "").trim()
        val title = rawTitle.ifBlank {
            payload.fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().ifBlank { "AI Piano Transcription" }
        }
        val composer = root.optString("composer", "AI Piano Transcription").trim().ifBlank { "AI Piano Transcription" }
        val fifths = root.optInt("keyFifths", 0).coerceIn(-7, 7)
        val keyMode = root.optString("keyMode", "major").let {
            if (it.equals("minor", ignoreCase = true)) "minor" else "major"
        }
        val timeBeats = root.optInt("timeBeats", 4).coerceIn(1, 12)
        val timeBeatType = root.optInt("timeBeatType", 4).let { if (it in listOf(2, 4, 8, 16)) it else 4 }
        val tempoBpm = root.optInt("tempoBpm", 100).coerceIn(36, 240)
        val analysis = root.optString("musicalAnalysis", "").trim()
            .ifBlank { "Bản nhạc được AI phân tích tự động từ tệp ${payload.fileName}." }

        val chordsArray = root.optJSONArray("chordProgression")
        val chords = buildList {
            if (chordsArray != null) {
                for (i in 0 until chordsArray.length()) {
                    val c = chordsArray.optString(i, "").trim()
                    if (c.isNotEmpty()) add(c)
                }
            }
        }

        val keySig = KeySignature(fifths = fifths, mode = keyMode)
        val timeSig = TimeSignature(beats = timeBeats, beatType = timeBeatType)
        val measureQuarterBeats = timeSig.measureQuarterBeats
        val preferFlat = fifths < 0

        val scoreId = "ai_${UUID.randomUUID().toString().take(8)}"
        val measuresJson = root.optJSONArray("measures")
            ?: throw IllegalStateException("Kết quả AI thiếu danh sách ô nhịp (measures).")
        if (measuresJson.length() == 0) {
            throw IllegalStateException("AI không nhận diện được nốt piano rõ ràng trong đoạn media này.")
        }

        val parsedMeasures = ArrayList<ScoreMeasure>(measuresJson.length())
        val parsedPedals = ArrayList<PedalEvent>()
        var globalCursorBeat = 0.0
        var totalNotesCount = 0

        for (mIdx in 0 until measuresJson.length()) {
            val mObj = measuresJson.optJSONObject(mIdx) ?: continue
            val mNumber = mObj.optInt("number", mIdx + 1).coerceAtLeast(1)
            val mTempo = if (mObj.has("tempoBpm") && !mObj.isNull("tempoBpm")) {
                mObj.optInt("tempoBpm", tempoBpm).coerceIn(36, 240)
            } else null

            // Track active accidentals per (step, octave) inside the measure
            val activeMeasureAlters = HashMap<Pair<Char, Int>, Int>()
            val notesInMeasure = ArrayList<ScoreNote>()
            val notesJson = mObj.optJSONArray("notes")

            if (notesJson != null) {
                for (nIdx in 0 until notesJson.length()) {
                    val nObj = notesJson.optJSONObject(nIdx) ?: continue
                    val isRestNote = nObj.optBoolean("rest", false)
                    if (!isRestNote && (!nObj.has("midi") || nObj.isNull("midi"))) continue
                    val midi = nObj.optInt("midi", 60).coerceIn(21, 108)
                    val hand = if (nObj.optString("hand", "R").equals("L", ignoreCase = true)) Hand.LEFT else Hand.RIGHT
                    val rawBeat = nObj.optDouble("beat", 0.0).coerceIn(0.0, (measureQuarterBeats - 0.125).coerceAtLeast(0.0))
                    val snappedBeat = snapBeat(rawBeat).coerceIn(0.0, (measureQuarterBeats - 0.125).coerceAtLeast(0.0))
                    val rawDur = nObj.optDouble("dur", 1.0).coerceIn(0.125, measureQuarterBeats)
                    val maxRemaining = (measureQuarterBeats - snappedBeat).coerceAtLeast(0.125)
                    val clampedDur = rawDur.coerceAtMost(maxRemaining)
                    val (noteType, dotted) = NoteType.fromDurationBeats(clampedDur)
                    val quantizedDur = if (dotted) noteType.baseBeats * 1.5 else noteType.baseBeats

                    if (isRestNote) {
                        notesInMeasure.add(
                            ScoreNote(
                                id = "${scoreId}_m${mNumber}_rest$nIdx",
                                pitch = null,
                                isRest = true,
                                hand = hand,
                                staff = if (hand == Hand.RIGHT) 1 else 2,
                                voice = if (hand == Hand.RIGHT) 1 else 2,
                                startBeatInMeasure = snappedBeat,
                                durationBeats = quantizedDur,
                                noteType = noteType,
                                dotted = dotted
                            )
                        )
                        continue
                    }

                    // Enharmonic pitch resolution aligned with KeySignature
                    val stepHint = nObj.optString("step", "").firstOrNull()?.uppercaseChar()
                    val alterHint = if (nObj.has("alter") && !nObj.isNull("alter")) nObj.optInt("alter", 0).coerceIn(-2, 2) else null
                    val pitch = resolveAlignedPitch(midi, stepHint, alterHint, preferFlat)

                    val stepOctaveKey = pitch.step to pitch.octave
                    val prevailingAlter = activeMeasureAlters[stepOctaveKey] ?: keySig.keyAlterForStep(pitch.step)
                    val displayedAcc = if (pitch.alter != prevailingAlter) {
                        activeMeasureAlters[stepOctaveKey] = pitch.alter
                        when (pitch.alter) {
                            1 -> Accidental.SHARP
                            -1 -> Accidental.FLAT
                            0 -> Accidental.NATURAL
                            2 -> Accidental.DOUBLE_SHARP
                            -2 -> Accidental.DOUBLE_FLAT
                            else -> Accidental.NONE
                        }
                    } else {
                        Accidental.NONE
                    }

                    val finger = if (nObj.has("finger") && !nObj.isNull("finger")) {
                        nObj.optInt("finger", 0).takeIf { it in 1..5 }
                    } else null
                    val velocity = nObj.optInt("vel", if (hand == Hand.RIGHT) 88 else 74).coerceIn(28, 120)

                    notesInMeasure.add(
                        ScoreNote(
                            id = "${scoreId}_m${mNumber}_n$nIdx",
                            pitch = pitch,
                            isRest = false,
                            hand = hand,
                            staff = if (hand == Hand.RIGHT) 1 else 2,
                            voice = if (hand == Hand.RIGHT) 1 else 2,
                            startBeatInMeasure = snappedBeat,
                            durationBeats = quantizedDur,
                            noteType = noteType,
                            dotted = dotted,
                            accidental = displayedAcc,
                            tieStart = nObj.optBoolean("tieStart", false),
                            tieStop = nObj.optBoolean("tieStop", false),
                            finger = finger,
                            velocity = velocity
                        )
                    )
                    totalNotesCount++
                }
            }

            // Ensure both hands have balanced notation if one hand rests for the whole bar
            if (notesInMeasure.none { it.hand == Hand.RIGHT }) {
                val (rt, rd) = NoteType.fromDurationBeats(measureQuarterBeats)
                notesInMeasure.add(
                    ScoreNote(
                        id = "${scoreId}_m${mNumber}_r_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.RIGHT,
                        staff = 1,
                        voice = 1,
                        startBeatInMeasure = 0.0,
                        durationBeats = measureQuarterBeats,
                        noteType = rt,
                        dotted = rd
                    )
                )
            }
            if (notesInMeasure.none { it.hand == Hand.LEFT }) {
                val (lt, ld) = NoteType.fromDurationBeats(measureQuarterBeats)
                notesInMeasure.add(
                    ScoreNote(
                        id = "${scoreId}_m${mNumber}_l_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.LEFT,
                        staff = 2,
                        voice = 2,
                        startBeatInMeasure = 0.0,
                        durationBeats = measureQuarterBeats,
                        noteType = lt,
                        dotted = ld
                    )
                )
            }

            val sortedNotes = notesInMeasure.sortedWith(
                compareBy({ it.startBeatInMeasure }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) })
            )
            parsedMeasures.add(
                ScoreMeasure(
                    number = mNumber,
                    notes = sortedNotes,
                    tempoBpm = mTempo
                )
            )

            val pedalsJson = mObj.optJSONArray("pedals")
            if (pedalsJson != null) {
                for (pIdx in 0 until pedalsJson.length()) {
                    val pObj = pedalsJson.optJSONObject(pIdx) ?: continue
                    val localBeat = snapBeat(pObj.optDouble("beat", 0.0).coerceIn(0.0, (measureQuarterBeats - 0.05).coerceAtLeast(0.0)))
                    val isDown = pObj.optBoolean("down", true)
                    val pType = when (pObj.optString("type", "SUSTAIN").uppercase()) {
                        "SOSTENUTO" -> PedalType.SOSTENUTO
                        "UNA_CORDA" -> PedalType.UNA_CORDA
                        else -> PedalType.SUSTAIN
                    }
                    parsedPedals.add(
                        PedalEvent(
                            beatGlobal = globalCursorBeat + localBeat,
                            isDown = isDown,
                            pedalType = pType
                        )
                    )
                }
            }

            globalCursorBeat += measureQuarterBeats
        }

        if (totalNotesCount == 0) {
            throw IllegalStateException("Không tìm thấy nốt nhạc piano hợp lệ trong kết quả phiên âm.")
        }

        val prelimDoc = ScoreDocument(
            id = scoreId,
            title = title,
            composer = composer,
            genre = "AI Transcription",
            difficulty = "Custom",
            keySignature = keySig,
            timeSignature = timeSig,
            tempoBpm = tempoBpm,
            measures = parsedMeasures,
            pedalEvents = parsedPedals.sortedWith(compareBy({ it.beatGlobal }, { if (it.isDown) 1 else 0 })),
            sourceFormat = ScoreFormat.MUSIC_XML,
            isEditable = true
        )

        // Fill in any omitted fingerings ergonomically via FingeringAnalyzer
        val autoFingers = FingeringAnalyzer.assignFingers(prelimDoc.playbackEvents)
        val enrichedMeasures = prelimDoc.measures.map { m ->
            m.copy(
                notes = m.notes.map { n ->
                    if (!n.isRest && n.finger == null) {
                        n.copy(finger = autoFingers[n.id])
                    } else n
                }
            )
        }
        val finalDoc = ScoreSanitizer.clean(prelimDoc.copy(measures = enrichedMeasures))

        val report = AiTranscriptionReport(
            scoreId = finalDoc.id,
            title = finalDoc.title,
            composer = finalDoc.composer,
            detectedKey = keySig.displayName,
            mode = keyMode,
            timeSignatureLabel = timeSig.displayName,
            tempoBpm = tempoBpm,
            measureCount = finalDoc.measures.size,
            noteCount = totalNotesCount,
            pedalEventCount = finalDoc.pedalEvents.size,
            chordProgression = chords,
            musicalAnalysis = analysis,
            sourceLabel = payload.sourceLabel,
            mediaDurationMs = payload.durationMs,
            usedVisualKeyframes = payload.keyframes.isNotEmpty()
        )
        return finalDoc to report
    }

    /**
     * Gemini sometimes wraps JSON in ``` fences or gets cut off mid-answer. Strip fences and, if the JSON is
     * truncated, keep every fully-closed measure and close the document so the good part is not lost.
     */
    private fun repairJson(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```")) {
            text = text.removePrefix("```json").removePrefix("```JSON").removePrefix("```").trim()
            if (text.endsWith("```")) text = text.removeSuffix("```").trim()
        }
        runCatching { JSONObject(text); return text }

        var depth = 0
        var inString = false
        var escape = false
        var lastClosedMeasureEnd = -1
        for (i in text.indices) {
            val c = text[i]
            if (inString) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> inString = true
                '{', '[' -> depth++
                '}', ']' -> {
                    depth--
                    // root { -> measures [ -> measure { ... }  : closing a measure returns to depth 2
                    if (c == '}' && depth == 2) lastClosedMeasureEnd = i + 1
                }
            }
        }
        if (lastClosedMeasureEnd > 0) {
            val candidate = text.substring(0, lastClosedMeasureEnd) + "]}"
            runCatching { JSONObject(candidate); return candidate }
        }
        return text
    }

    private fun resolveAlignedPitch(
        midi: Int,
        stepHint: Char?,
        alterHint: Int?,
        preferFlat: Boolean
    ): Pitch {
        if (stepHint != null && stepHint in listOf('C', 'D', 'E', 'F', 'G', 'A', 'B') && alterHint != null) {
            val baseOctave = (midi / 12) - 1
            for (oct in (baseOctave - 1)..(baseOctave + 1)) {
                val cand = Pitch(step = stepHint, alter = alterHint, octave = oct)
                if (cand.midiNumber == midi) return cand
            }
        }
        return Pitch.fromMidi(midi, preferFlat = preferFlat)
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun extractVideoKeyframes(uri: Uri, durationMs: Long, maxFrames: Int): List<Bitmap> {
        val frames = ArrayList<Bitmap>(maxFrames)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val effectiveDurMs = durationMs.takeIf { it > 1000L }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: 12_000L
            val stepUs = ((effectiveDurMs * 1000L) / (maxFrames + 1)).coerceAtLeast(400_000L)
            for (i in 1..maxFrames) {
                val timeUs = (i * stepUs).coerceAtMost((effectiveDurMs * 950L).coerceAtLeast(100_000L))
                val bmp = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) {
                    val scaled = scaleBitmapDown(bmp, maxWidth = 860)
                    if (scaled !== bmp) bmp.recycle()
                    frames.add(scaled)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed extracting video keyframes", e)
        } finally {
            runCatching { retriever.release() }
        }
        return frames
    }

    private fun scaleBitmapDown(src: Bitmap, maxWidth: Int): Bitmap {
        if (src.width <= maxWidth) return src
        val ratio = maxWidth.toFloat() / src.width.toFloat()
        val targetH = (src.height * ratio).toInt().coerceAtLeast(64)
        return Bitmap.createScaledBitmap(src, maxWidth, targetH, true)
    }

    private fun extractCompactAudioM4a(uri: Uri): ByteArray? {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        val tempFile = File.createTempFile("ai_audio_", ".m4a", context.cacheDir)
        return try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) return null

            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            // MediaMuxer MP4 output cleanly muxes AAC/MP4A audio tracks without re-encoding
            if (!audioMime.contains("mp4a") && !audioMime.contains("aac")) {
                return null
            }

            extractor.selectTrack(audioTrackIndex)
            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val bufSize = runCatching { audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }
                .getOrDefault(256 * 1024)
                .coerceIn(64 * 1024, 512 * 1024)
            val buffer = ByteBuffer.allocate(bufSize)
            val info = MediaCodec.BufferInfo()
            var writtenEstimate = 0

            while (true) {
                info.offset = 0
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                writtenEstimate += sampleSize
                if (writtenEstimate > MAX_EXTRACTED_AUDIO_BYTES) break
                info.size = sampleSize
                info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                var muxFlags = 0
                val sampleFlags = extractor.sampleFlags
                if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    muxFlags = muxFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                    muxFlags = muxFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                }
                info.flags = muxFlags
                muxer.writeSampleData(muxTrack, buffer, info)
                extractor.advance()
            }

            muxer.stop()
            muxer.release()
            muxer = null

            val bytes = tempFile.readBytes()
            bytes.takeIf { it.isNotEmpty() && it.size <= MAX_DIRECT_AUDIO_BYTES }
        } catch (e: Exception) {
            Log.w(TAG, "Audio mux extraction fallback triggered", e)
            null
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { tempFile.delete() }
        }
    }

    private fun readCappedBytes(uri: Uri, maxBytes: Int): ByteArray? {
        return context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }

    private fun queryFileSize(uri: Uri): Long {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx)
                    }
                }
            }
        }
        return -1L
    }

    private fun resolveFileName(uri: Uri): String? {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) return c.getString(idx)
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun formatMb(bytes: Int): String = "%.1f MB".format(abs(bytes) / (1024f * 1024f))
}
