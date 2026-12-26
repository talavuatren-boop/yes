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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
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
 * Pure-JVM polyphonic pitch & live chord detector using residual harmonic-ratio peeling.
 * Unlike rigid interval blacklisting, peeling preserves genuine octaves (C4+C5) and fifths (C4+G4)
 * while suppressing single-string overtones.
 */
object LivePitchDetector {

    private val OVERTONE_RATIOS = floatArrayOf(0.55f, 0.34f, 0.22f, 0.14f, 0.09f)

    fun detectSalientNotes(
        mag: FloatArray,
        sampleRate: Int,
        fftSize: Int,
        maxNotes: Int = 5
    ): List<Pair<Int, Float>> {
        val minBin = ((82.0 * fftSize) / sampleRate).toInt().coerceAtLeast(2)   // E2
        val maxBin = ((1760.0 * fftSize) / sampleRate).toInt().coerceAtMost(mag.size - 2) // A6
        if (maxBin <= minBin) return emptyList()

        val sorted = mag.sliceArray(minBin..maxBin).sortedArray()
        val noiseFloor = (sorted.getOrNull((sorted.size * 0.65).toInt()) ?: 0.001f).coerceAtLeast(0.0008f)
        val residual = mag.copyOf()
        val chosen = ArrayList<Pair<Int, Float>>(maxNotes)
        val chosenMidis = HashSet<Int>(maxNotes)

        var globalMax = 0f
        for (k in minBin until maxBin) if (mag[k] > globalMax) globalMax = mag[k]
        if (globalMax < noiseFloor * 4.2f) return emptyList()

        val threshold = maxOf(noiseFloor * 4.2f, globalMax * 0.14f)

        repeat(maxNotes * 2) {
            if (chosen.size >= maxNotes) return@repeat

            // Find strongest local peak remaining in the residual spectrum
            var bestBin = -1
            var bestStrength = threshold
            for (k in minBin until maxBin) {
                val m = residual[k]
                if (m > bestStrength && m >= residual[k - 1] && m >= residual[k + 1]) {
                    bestStrength = m
                    bestBin = k
                }
            }
            if (bestBin < 0) return chosen.sortedBy { it.first }

            // Parabolic interpolation around original spectrum for clean sub-bin pitch estimate
            val mL = mag[bestBin - 1]
            val mC = mag[bestBin]
            val mR = mag[bestBin + 1]
            val denom = mL - 2f * mC + mR
            val delta = if (abs(denom) > 1e-6f) (0.5f * (mL - mR) / denom).coerceIn(-0.5f, 0.5f) else 0f
            val freq = (bestBin + delta) * sampleRate.toDouble() / fftSize.toDouble()
            val midiFloat = 69.0 + 12.0 * (ln(freq / 440.0) / ln(2.0))
            val midi = midiFloat.roundToInt()

            // Zero out this peak's immediate lobe in residual so we never pick it twice
            val clearStart = (bestBin - 2).coerceAtLeast(0)
            val clearEnd = (bestBin + 2).coerceAtMost(residual.lastIndex)
            for (k in clearStart..clearEnd) residual[k] = 0f

            if (midi !in 36..96 || midi in chosenMidis) return@repeat
            // Check sub-fundamental: if freq/2 or freq/3 is actually stronger, prefer peeling from lower note first
            val subHalfBin = ((freq * 0.5) * fftSize / sampleRate).roundToInt()
            if (subHalfBin in minBin until maxBin && residual[subHalfBin] > bestStrength * 0.68f) {
                return@repeat
            }

            // Compute residual confidence relative to noise floor & original loudest peak
            val snr = (bestStrength / noiseFloor).coerceAtLeast(1f)
            val conf = ((snr - 3.2f) / 14f).coerceIn(0f, 1f) * (0.45f + 0.55f * (bestStrength / globalMax))
            if (conf >= 0.42f) {
                chosen.add(midi to conf.coerceIn(0.42f, 0.99f))
                chosenMidis.add(midi)

                // Residual harmonic peeling: subtract expected overtone energy at k * freq
                // Real simultaneous octaves/fifths retain strong surplus energy and remain detectable!
                for (hIdx in OVERTONE_RATIOS.indices) {
                    val harmonic = hIdx + 2
                    val hFreq = freq * harmonic
                    val centerBin = (hFreq * fftSize / sampleRate).roundToInt()
                    if (centerBin >= residual.size - 1) break
                    val expected = bestStrength * OVERTONE_RATIOS[hIdx]
                    for (offset in -2..2) {
                        val b = centerBin + offset
                        if (b in minBin until residual.size) {
                            val lobeWeight = when (abs(offset)) {
                                0 -> 1.0f
                                1 -> 0.72f
                                else -> 0.35f
                            }
                            residual[b] = (residual[b] - expected * lobeWeight).coerceAtLeast(0f)
                        }
                    }
                }
            }
        }
        return chosen.sortedBy { it.first }
    }

    fun estimateChordLabel(
        midis: List<Int>,
        keyRootPc: Int? = null,
        isMinorKey: Boolean = false,
        preferFlat: Boolean = false
    ): String = HarmonyRhythmAnalyzer.detectInstantChord(
        midis = midis,
        keyRootPc = keyRootPc,
        isMinorKey = isMinorKey,
        preferFlat = preferFlat
    )
}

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

    private fun estimateAutoSplitMidi(notes: List<LiveDetectedNote>): Int {
        if (notes.size < 4) return 60
        val sorted = notes.map { it.midi }.sorted()
        val median = sorted[sorted.size / 2]
        // Look for the widest pitch gap in the comfortable central piano range (50..68)
        var bestSplit = median.coerceIn(54, 65)
        var bestGap = 0
        for (i in 0 until sorted.size - 1) {
            val lo = sorted[i]
            val hi = sorted[i + 1]
            val mid = (lo + hi + 1) / 2
            if (mid in 52..66 && hi - lo > bestGap) {
                bestGap = hi - lo
                bestSplit = mid
            }
        }
        return if (bestGap >= 4) bestSplit else 60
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
        val effectiveSplit = if (splitMidi < 0) estimateAutoSplitMidi(filtered) else splitMidi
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
            val hand = if (dn.midi < effectiveSplit) Hand.LEFT else Hand.RIGHT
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
            sourceProvenance = "Live Mic AudioRecord (4096-pt FFT + Harmonic Peeling)"
        )
    }
}

/**
 * Real-time microphone pitch, bass/melody & chord transcriber using Android AudioRecord,
 * 4096-pt Hann FFT with 2048-sample overlap, residual harmonic peeling, and 2-frame onset hysteresis.
 */
class LiveMicTranscriber(
    private val sampleRate: Int = 22050,
    private val fftSize: Int = 4096
) {
    private val hopSize: Int = (fftSize / 2).coerceAtLeast(1024)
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
    private val pendingOnsetFrames = HashMap<Int, Pair<Int, Float>>() // midi -> (consecutiveFrames, maxConf)
    private val missingHangover = HashMap<Int, Int>() // midi -> consecutive missed frames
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
        pendingOnsetFrames.clear()
        missingHangover.clear()
        totalElapsedMs = 0L
        audioRecord = recorder
        running = true
        paused = false
        _snapshot.value = LiveMicSnapshot(state = LiveMicState.LISTENING)

        workerThread = Thread({
            val hopPcm = ShortArray(hopSize)
            val ringBuffer = FloatArray(fftSize)
            val re = FloatArray(fftSize)
            val im = FloatArray(fftSize)
            val mag = FloatArray(fftSize / 2)
            var lastTickNs = System.nanoTime()

            runCatching {
                recorder.startRecording()
                while (running) {
                    val read = recorder.read(hopPcm, 0, hopSize)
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

                    // Slide overlapping ring buffer forward by `read` samples
                    val shift = read.coerceAtMost(fftSize)
                    if (shift < fftSize) {
                        ringBuffer.copyInto(ringBuffer, destinationOffset = 0, startIndex = shift, endIndex = fftSize)
                    }
                    val destStart = fftSize - shift
                    for (i in 0 until shift) {
                        ringBuffer[destStart + i] = hopPcm[i] / 32768f
                    }

                    // RMS & Hann window
                    var sumSq = 0.0
                    for (i in 0 until fftSize) {
                        val s = ringBuffer[i]
                        sumSq += s * s
                        re[i] = s * hannWindow[i]
                        im[i] = 0f
                    }
                    val rms = sqrt(sumSq / fftSize).toFloat()

                    val detected = if (rms >= 0.013f) {
                        fftInPlace(re, im)
                        for (k in 0 until fftSize / 2) {
                            mag[k] = sqrt(re[k] * re[k] + im[k] * im[k])
                        }
                        LivePitchDetector.detectSalientNotes(mag, sampleRate, fftSize)
                    } else {
                        emptyList()
                    }

                    val detectedMap = detected.associate { it.first to it.second }

                    // 2-frame onset confirmation to prevent transient noise clicks
                    val stalePending = pendingOnsetFrames.keys.filter { it !in detectedMap }
                    stalePending.forEach { pendingOnsetFrames.remove(it) }

                    for ((m, conf) in detected) {
                        val existing = activeNoteStartMs[m]
                        if (existing != null) {
                            missingHangover.remove(m)
                            if (conf > existing.second) activeNoteStartMs[m] = existing.first to conf
                        } else {
                            val (count, prevConf) = pendingOnsetFrames[m] ?: (0 to 0f)
                            val nextCount = count + 1
                            val maxConf = maxOf(prevConf, conf)
                            if (nextCount >= 2 || conf >= 0.84f) {
                                pendingOnsetFrames.remove(m)
                                activeNoteStartMs[m] = totalElapsedMs to maxConf
                            } else {
                                pendingOnsetFrames[m] = nextCount to maxConf
                            }
                        }
                    }

                    // 1-frame release hangover to stop micro-dips from chopping sustained chords
                    val missingActive = activeNoteStartMs.keys.filter { it !in detectedMap }
                    for (m in missingActive) {
                        val missCount = (missingHangover[m] ?: 0) + 1
                        if (missCount >= 2 || rms < 0.009f) {
                            missingHangover.remove(m)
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
                        } else {
                            missingHangover[m] = missCount
                        }
                    }

                    val stableActiveMidis = activeNoteStartMs.keys.sorted()
                    val avgConf = if (activeNoteStartMs.isNotEmpty()) {
                        activeNoteStartMs.values.map { it.second }.average().toFloat()
                    } else if (captured.isNotEmpty()) {
                        captured.takeLast(8).map { it.confidence }.average().toFloat()
                    } else 0f

                    val specBins = if (rms >= 0.01f) computeSpectrumBins(mag, 24) else List(24) { 0f }
                    val (estKeySig, estKeyLabel) = LiveScoreEngraver.estimateKeySignature(captured.takeLast(40))
                    val estKeyRootPc = ((estKeySig.fifths * 7) % 12 + 12) % 12
                    val estIsMinor = estKeySig.mode.equals("minor", ignoreCase = true)
                    val chordKeyRoot = if (estIsMinor) (estKeyRootPc + 9) % 12 else estKeyRootPc

                    _snapshot.value = LiveMicSnapshot(
                        state = LiveMicState.LISTENING,
                        rmsLevel = (rms * 5.0f).coerceIn(0f, 1f),
                        activeMidis = stableActiveMidis,
                        activeChordLabel = LivePitchDetector.estimateChordLabel(
                            midis = stableActiveMidis,
                            keyRootPc = if (captured.size >= 4) chordKeyRoot else null,
                            isMinorKey = estIsMinor,
                            preferFlat = estKeySig.fifths < 0
                        ),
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
            pendingOnsetFrames.clear()
            missingHangover.clear()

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
        pendingOnsetFrames.clear()
        missingHangover.clear()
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
            val f0 = minHz * exp(logRatio * i / bands)
            val f1 = minHz * exp(logRatio * (i + 1) / bands)
            val b0 = ((f0 * fftSize) / sampleRate).toInt().coerceIn(1, mag.size - 1)
            val b1 = ((f1 * fftSize) / sampleRate).toInt().coerceIn(b0, mag.size - 1)
            var peak = 0f
            for (k in b0..b1) if (mag[k] > peak) peak = mag[k]
            (peak / maxMag).coerceIn(0f, 1f)
        }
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
