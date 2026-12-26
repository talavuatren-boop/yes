package com.example.music.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.example.music.harmony.HarmonyRhythmAnalyzer
import com.example.music.model.Hand
import com.example.music.model.KeySignature
import com.example.music.model.NoteType
import com.example.music.model.Pitch
import com.example.music.model.ScoreDocument
import com.example.music.model.ScoreFormat
import com.example.music.model.ScoreMeasure
import com.example.music.model.ScoreNote
import com.example.music.model.TimeSignature
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class LiveMicState {
    IDLE,
    LISTENING,
    PAUSED,
    ERROR
}

data class LiveDetectedNote(
    val id: String = UUID.randomUUID().toString(),
    val midi: Int,
    val startMs: Long,
    val durationMs: Long,
    val confidence: Float,
    val isBass: Boolean
)

enum class QuantizeGrid(val stepsPerBeat: Int, val label: String) {
    QUARTER(1, "1/4"),
    EIGHTH(2, "1/8"),
    SIXTEENTH(4, "1/16")
}

data class LiveMicSnapshot(
    val state: LiveMicState = LiveMicState.IDLE,
    val rmsLevel: Float = 0f,
    val activeMidis: List<Int> = emptyList(),
    val activeChordLabel: String = "—",
    val estimatedKeyLabel: String = "C Major",
    val averageConfidence: Float = 0f,
    val elapsedMs: Long = 0L,
    val capturedNotes: List<LiveDetectedNote> = emptyList(),
    val spectrumBins: List<Float> = emptyList(),
    val errorMessage: String? = null
)

/**
 * Pure-Kotlin live-capture engraver turning raw detected notes into a clean,
 * properly quantized, chord-grouped Grand Staff [ScoreDocument].
 */
object LiveScoreEngraver {
    fun estimateKeySignature(notes: List<LiveDetectedNote>): Pair<KeySignature, String> {
        if (notes.isEmpty()) return KeySignature(0, "major") to "C Major"
        val weights = notes.map { (it.midi % 12) to (it.durationMs / 1000.0).coerceAtLeast(0.08) }
        val (rootPc, isMinor, _) = HarmonyRhythmAnalyzer.estimateKey(weights)
        val relMajorPc = if (isMinor) (rootPc + 3) % 12 else rootPc
        val fifths = when (relMajorPc) {
            0 -> 0; 7 -> 1; 2 -> 2; 9 -> 3; 4 -> 4; 11 -> 5; 6 -> 6
            5 -> -1; 10 -> -2; 3 -> -3; 8 -> -4; 1 -> -5
            else -> 0
        }
        val ks = KeySignature(fifths = fifths, mode = if (isMinor) "minor" else "major")
        return ks to ks.displayName
    }

    fun buildScoreDocument(
        rawNotes: List<LiveDetectedNote>,
        title: String = "Bản thu Piano trực tiếp",
        tempoBpm: Int = 96,
        timeSignature: TimeSignature = TimeSignature(4, 4),
        quantizeGrid: QuantizeGrid = QuantizeGrid.EIGHTH,
        minConfidence: Float = 0.42f,
        splitMidi: Int = 60
    ): ScoreDocument {
        val filtered = rawNotes.filter { it.confidence >= minConfidence && it.durationMs >= 75L }
            .sortedWith(compareBy({ it.startMs }, { it.midi }))
        val (keySig, _) = estimateKeySignature(filtered)
        val preferFlat = keySig.fifths < 0
        val bpm = tempoBpm.coerceIn(40, 220)
        val msPerBeat = 60_000.0 / bpm
        val beatsPerBar = timeSignature.measureQuarterBeats.coerceAtLeast(1.5)
        val grid = quantizeGrid.stepsPerBeat.toDouble()
        val minStep = 1.0 / grid

        val measureMap = LinkedHashMap<Int, ArrayList<ScoreNote>>()
        val lastBeatByHand = mutableMapOf<Hand, Double>()

        // Normalize startMs relative to the first sounded note so bars start cleanly at beat 0
        val originMs = filtered.firstOrNull()?.startMs ?: 0L

        filtered.forEachIndexed { idx, dn ->
            val shiftedMs = (dn.startMs - originMs).coerceAtLeast(0L)
            val rawBeat = shiftedMs / msPerBeat
            val qStart = (rawBeat * grid).roundToInt() / grid
            val measureIdx = (qStart / beatsPerBar).toInt()
            val beatInBar = (qStart - measureIdx * beatsPerBar).coerceIn(0.0, (beatsPerBar - minStep).coerceAtLeast(0.0))
            val qDurRaw = ((dn.durationMs / msPerBeat) * grid).roundToInt().coerceAtLeast(1) / grid
            val qDur = qDurRaw.coerceAtMost((beatsPerBar - beatInBar).coerceAtLeast(minStep))
            val (noteType, dotCount) = NoteType.fromDurationWithDots(qDur)
            val hand = if (dn.midi < splitMidi) Hand.LEFT else Hand.RIGHT
            val globalKeyBeat = qStart
            val prevGlobal = lastBeatByHand[hand]
            val chordWithPrev = prevGlobal != null && abs(prevGlobal - globalKeyBeat) < 0.01
            lastBeatByHand[hand] = globalKeyBeat

            val sn = ScoreNote(
                id = "lm_${idx}_${dn.id}",
                pitch = Pitch.fromMidi(dn.midi, preferFlat = preferFlat),
                isRest = false,
                hand = hand,
                staff = if (hand == Hand.RIGHT) 1 else 2,
                voice = if (hand == Hand.RIGHT) 1 else 2,
                startBeatInMeasure = beatInBar,
                durationBeats = qDur,
                noteType = noteType,
                dotted = dotCount > 0,
                dotCount = dotCount,
                chordWithPrevious = chordWithPrev,
                velocity = (68 + (dn.confidence * 44f).toInt()).coerceIn(50, 120),
                confidence = dn.confidence,
                isUncertain = dn.confidence < 0.62f
            )
            measureMap.getOrPut(measureIdx) { ArrayList() }.add(sn)
        }

        val maxBar = measureMap.keys.maxOrNull() ?: 0
        val measures = (0..maxBar).map { mIdx ->
            ScoreMeasure(
                number = mIdx + 1,
                notes = measureMap[mIdx]?.sortedWith(compareBy({ it.hand.ordinal }, { it.startBeatInMeasure }, { it.pitch?.midiNumber ?: 0 })) ?: emptyList()
            )
        }

        return ScoreDocument(
            id = "live_mic_${System.currentTimeMillis()}",
            title = title,
            composer = "Live Piano Studio",
            genre = "Live Transcription",
            difficulty = "Auto",
            keySignature = keySig,
            timeSignature = timeSignature,
            tempoBpm = bpm,
            measures = measures,
            sourceFormat = ScoreFormat.MIDI,
            isEditable = true,
            sourceProvenance = "Live Mic AudioRecord (FFT)"
        )
    }
}

/**
 * Real-time microphone pitch, bass/melody & chord transcriber using Android AudioRecord + Hann FFT.
 * Requires runtime RECORD_AUDIO permission before calling [start].
 * Never fabricates notes when silent or permission is denied; flags uncertain low-SNR detections.
 */
class LiveMicTranscriber(
    private val sampleRate: Int = 22050,
    private val fftSize: Int = 2048
) {
    private val _snapshot = MutableStateFlow(LiveMicSnapshot())
    val snapshot: StateFlow<LiveMicSnapshot> = _snapshot.asStateFlow()

    @Volatile private var running = false
    @Volatile private var paused = false
    private var workerThread: Thread? = null
    private var audioRecord: AudioRecord? = null

    private val hannWindow = FloatArray(fftSize) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (fftSize - 1))).toFloat()
    }

    private val activeNoteStartMs = HashMap<Int, Pair<Long, Float>>() // midi -> (startMs, maxConf)
    private val captured = ArrayList<LiveDetectedNote>()
    private var totalElapsedMs = 0L

    @SuppressLint("MissingPermission")
    fun start(): Result<Unit> {
        if (running) {
            if (paused) resume()
            return Result.success(Unit)
        }
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            val msg = "Microphone audio input is unavailable on this device."
            _snapshot.value = _snapshot.value.copy(state = LiveMicState.ERROR, errorMessage = msg)
            return Result.failure(IllegalStateException(msg))
        }

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, fftSize * 4)
            )
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            val msg = "Unable to initialize AudioRecord microphone stream."
            _snapshot.value = _snapshot.value.copy(state = LiveMicState.ERROR, errorMessage = msg)
            return Result.failure(IllegalStateException(msg))
        }

        captured.clear()
        activeNoteStartMs.clear()
        totalElapsedMs = 0L
        audioRecord = recorder
        running = true
        paused = false
        _snapshot.value = LiveMicSnapshot(state = LiveMicState.LISTENING)

        workerThread = Thread({
            val pcm = ShortArray(fftSize)
            val re = FloatArray(fftSize)
            val im = FloatArray(fftSize)
            val mag = FloatArray(fftSize / 2)
            var lastTickNs = System.nanoTime()

            runCatching {
                recorder.startRecording()
                while (running) {
                    val read = recorder.read(pcm, 0, fftSize)
                    val nowNs = System.nanoTime()
                    val dtMs = ((nowNs - lastTickNs) / 1_000_000L).coerceIn(0L, 250L)
                    lastTickNs = nowNs

                    if (read <= 0) continue
                    if (paused) {
                        _snapshot.value = _snapshot.value.copy(
                            state = LiveMicState.PAUSED,
                            rmsLevel = 0f,
                            activeMidis = emptyList(),
                            activeChordLabel = "Tạm dừng"
                        )
                        continue
                    }

                    totalElapsedMs += dtMs

                    // RMS & Hann window
                    var sumSq = 0.0
                    for (i in 0 until fftSize) {
                        val s = if (i < read) pcm[i] / 32768f else 0f
                        sumSq += s * s
                        re[i] = s * hannWindow[i]
                        im[i] = 0f
                    }
                    val rms = sqrt(sumSq / fftSize).toFloat()

                    val detected = if (rms >= 0.015f) {
                        fftInPlace(re, im)
                        for (k in 0 until fftSize / 2) {
                            mag[k] = sqrt(re[k] * re[k] + im[k] * im[k])
                        }
                        extractSalientNotes(mag)
                    } else {
                        emptyList()
                    }

                    val detectedMidiSet = detected.map { it.first }.toSet()

                    // Close notes that stopped sounding
                    val ended = activeNoteStartMs.keys.filter { it !in detectedMidiSet }
                    for (m in ended) {
                        val (st, conf) = activeNoteStartMs.remove(m) ?: continue
                        val dur = totalElapsedMs - st
                        if (dur >= 90L) {
                            captured.add(
                                LiveDetectedNote(
                                    midi = m,
                                    startMs = st,
                                    durationMs = dur,
                                    confidence = conf,
                                    isBass = m < 60
                                )
                            )
                        }
                    }

                    // Open or refresh active notes
                    for ((m, conf) in detected) {
                        val existing = activeNoteStartMs[m]
                        if (existing == null) {
                            activeNoteStartMs[m] = totalElapsedMs to conf
                        } else if (conf > existing.second) {
                            activeNoteStartMs[m] = existing.first to conf
                        }
                    }

                    val avgConf = if (detected.isNotEmpty()) {
                        detected.map { it.second }.average().toFloat()
                    } else if (captured.isNotEmpty()) {
                        captured.takeLast(8).map { it.confidence }.average().toFloat()
                    } else 0f

                    val specBins = if (rms >= 0.01f) computeSpectrumBins(mag, 24) else List(24) { 0f }
                    val (_, estKeyLabel) = LiveScoreEngraver.estimateKeySignature(captured.takeLast(40))

                    _snapshot.value = LiveMicSnapshot(
                        state = LiveMicState.LISTENING,
                        rmsLevel = (rms * 5.0f).coerceIn(0f, 1f),
                        activeMidis = detected.map { it.first }.sorted(),
                        activeChordLabel = estimateChordLabel(detected.map { it.first }),
                        estimatedKeyLabel = estKeyLabel,
                        averageConfidence = avgConf,
                        elapsedMs = totalElapsedMs,
                        capturedNotes = captured.toList(),
                        spectrumBins = specBins
                    )
                }
                recorder.stop()
            }.onFailure { err ->
                _snapshot.value = _snapshot.value.copy(
                    state = LiveMicState.ERROR,
                    errorMessage = err.message ?: "Microphone capture error"
                )
            }

            // Flush any trailing active notes
            for ((m, pair) in activeNoteStartMs) {
                val dur = (totalElapsedMs - pair.first).coerceAtLeast(120L)
                captured.add(
                    LiveDetectedNote(
                        midi = m,
                        startMs = pair.first,
                        durationMs = dur,
                        confidence = pair.second,
                        isBass = m < 60
                    )
                )
            }
            activeNoteStartMs.clear()

            runCatching { recorder.release() }
            audioRecord = null
            if (_snapshot.value.state != LiveMicState.ERROR) {
                _snapshot.value = _snapshot.value.copy(
                    state = LiveMicState.IDLE,
                    rmsLevel = 0f,
                    activeMidis = emptyList(),
                    capturedNotes = captured.toList()
                )
            }
        }, "LiveMicTranscriber").apply {
            isDaemon = true
            start()
        }
        return Result.success(Unit)
    }

    fun pause() {
        if (!running) return
        paused = true
        _snapshot.value = _snapshot.value.copy(state = LiveMicState.PAUSED, rmsLevel = 0f, activeMidis = emptyList())
    }

    fun resume() {
        if (!running) return
        paused = false
        _snapshot.value = _snapshot.value.copy(state = LiveMicState.LISTENING)
    }

    fun stop(): List<LiveDetectedNote> {
        running = false
        paused = false
        runCatching { workerThread?.join(500) }
        workerThread = null
        return captured.toList()
    }

    fun undoLastNote(): Boolean {
        if (captured.isEmpty()) return false
        captured.removeAt(captured.lastIndex)
        val (_, estKeyLabel) = LiveScoreEngraver.estimateKeySignature(captured)
        _snapshot.value = _snapshot.value.copy(
            capturedNotes = captured.toList(),
            estimatedKeyLabel = estKeyLabel
        )
        return true
    }

    fun clear() {
        stop()
        captured.clear()
        activeNoteStartMs.clear()
        totalElapsedMs = 0L
        _snapshot.value = LiveMicSnapshot()
    }

    fun buildScoreDocument(
        title: String = "Bản thu Piano trực tiếp",
        tempoBpm: Int = 96,
        timeSignature: TimeSignature = TimeSignature(4, 4),
        quantizeGrid: QuantizeGrid = QuantizeGrid.EIGHTH
    ): ScoreDocument = LiveScoreEngraver.buildScoreDocument(
        rawNotes = captured.toList(),
        title = title,
        tempoBpm = tempoBpm,
        timeSignature = timeSignature,
        quantizeGrid = quantizeGrid
    )

    private fun computeSpectrumBins(mag: FloatArray, bands: Int): List<Float> {
        val minHz = 80.0
        val maxHz = 2200.0
        val logRatio = ln(maxHz / minHz)
        val maxMag = (mag.maxOrNull() ?: 1f).coerceAtLeast(0.05f)
        return List(bands) { i ->
            val f0 = minHz * kotlin.math.exp(logRatio * i / bands)
            val f1 = minHz * kotlin.math.exp(logRatio * (i + 1) / bands)
            val b0 = ((f0 * fftSize) / sampleRate).toInt().coerceIn(1, mag.size - 1)
            val b1 = ((f1 * fftSize) / sampleRate).toInt().coerceIn(b0, mag.size - 1)
            var peak = 0f
            for (k in b0..b1) if (mag[k] > peak) peak = mag[k]
            (peak / maxMag).coerceIn(0f, 1f)
        }
    }

    private fun extractSalientNotes(mag: FloatArray): List<Pair<Int, Float>> {
        val minBin = ((82.0 * fftSize) / sampleRate).toInt().coerceAtLeast(2)   // E2
        val maxBin = ((1760.0 * fftSize) / sampleRate).toInt().coerceAtMost(mag.size - 2) // A6

        val sorted = mag.sliceArray(minBin..maxBin).sortedArray()
        val noiseFloor = (sorted.getOrNull((sorted.size * 0.65).toInt()) ?: 0.001f).coerceAtLeast(0.0008f)

        data class Peak(val midi: Int, val freq: Double, val strength: Float)
        val peaks = ArrayList<Peak>()

        for (k in minBin until maxBin) {
            val m = mag[k]
            if (m < noiseFloor * 4.5f) continue
            if (m < mag[k - 1] || m < mag[k + 1]) continue
            // Parabolic interpolation for cleaner pitch estimate
            val denom = (mag[k - 1] - 2f * m + mag[k + 1])
            val delta = if (kotlin.math.abs(denom) > 1e-6f) {
                (0.5f * (mag[k - 1] - mag[k + 1]) / denom).coerceIn(-0.5f, 0.5f)
            } else 0f
            val freq = (k + delta) * sampleRate.toDouble() / fftSize.toDouble()
            val midi = (69.0 + 12.0 * (ln(freq / 440.0) / ln(2.0))).roundToInt()
            if (midi !in 36..96) continue
            peaks.add(Peak(midi, freq, m))
        }

        val ordered = peaks.sortedByDescending { it.strength }
        val chosen = ArrayList<Pair<Int, Float>>()
        val maxMag = ordered.firstOrNull()?.strength ?: return emptyList()

        for (p in ordered) {
            if (chosen.size >= 4) break
            // Reject duplicate MIDI or strong harmonics of already chosen lower fundamental
            val isHarmonic = chosen.any { (prevMidi, _) ->
                val diff = p.midi - prevMidi
                diff == 12 || diff == 19 || diff == 24 || diff == 28 || diff == 31
            }
            if (p.midi in chosen.map { it.first } || isHarmonic) continue
            val snr = (p.strength / noiseFloor).coerceAtLeast(1f)
            val conf = ((snr - 3.5f) / 14f).coerceIn(0f, 1f) * (0.4f + 0.6f * (p.strength / maxMag))
            if (conf >= 0.42f) {
                chosen.add(p.midi to conf.coerceIn(0.42f, 0.99f))
            }
        }
        return chosen
    }

    private fun estimateChordLabel(midis: List<Int>): String {
        if (midis.isEmpty()) return "—"
        val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        val sorted = midis.distinct().sorted()
        if (sorted.size == 1) return Pitch.fromMidi(sorted[0]).label
        val pcs = sorted.map { it % 12 }.toSet()
        for (root in pcs) {
            val hasMaj3 = ((root + 4) % 12) in pcs
            val hasMin3 = ((root + 3) % 12) in pcs
            val has5 = ((root + 7) % 12) in pcs
            if (hasMaj3 && has5) return "${names[root]} Maj"
            if (hasMin3 && has5) return "${names[root]} Min"
        }
        if (sorted.size == 2) {
            val interval = (sorted[1] - sorted[0]) % 12
            val rootName = names[sorted[0] % 12]
            return if (interval == 7) "${rootName}5" else "${Pitch.fromMidi(sorted[0]).label}+${Pitch.fromMidi(sorted[1]).label}"
        }
        return sorted.joinToString(" ") { names[it % 12] }
    }

    private fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wlenR = cos(ang).toFloat()
            val wlenI = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wr = 1f
                var wi = 0f
                val half = len / 2
                for (k in 0 until half) {
                    val ur = re[i + k]
                    val ui = im[i + k]
                    val vr = re[i + k + half] * wr - im[i + k + half] * wi
                    val vi = re[i + k + half] * wi + im[i + k + half] * wr
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + half] = ur - vr
                    im[i + k + half] = ui - vi
                    val nwr = wr * wlenR - wi * wlenI
                    wi = wr * wlenI + wi * wlenR
                    wr = nwr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
