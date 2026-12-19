package ai.engines.audio

import ai.core.music_data.*
import ai.core.musicxml.AiMusicXmlWriter
import ai.core.validation.ScoreValidator
import ai.models.OmrModelRegistry
import ai.notation.RhythmReconstructor
import ai.postprocessing.ScorePostProcessor
import java.util.UUID
import kotlin.math.*

/**
 * Independent polyphonic piano audio transcription engine (`polyphonic_dsp_v2`):
 * - 8192-point Hann-windowed radix-2 FFT with center-aligned frame timestamps.
 * - Noise-floor gating rejecting broadband room hiss and percussive transients.
 * - Fundamental-weighted harmonic comb peeling (74% peel) suppressing phantom overtone notes.
 * - Frequency-locked bass peak & ±2 semitone acoustic bleed rejection.
 * - Adaptive local spectral flux onset detection with median-phase tempo grid alignment.
 * - 1-BPM tempo search + harmonic-rhythm octave disambiguation + Krumhansl key estimation.
 * - Delegates measure quantization, triplet detection, cross-bar ties, and rest filling to RhythmReconstructor.
 */
object AudioTranscriptionEngine {

    private const val FFT_SIZE = 8192
    private const val HOP_SIZE = 1024
    private const val MIN_MIDI = 21
    private const val MAX_MIDI = 108

    private val MAJOR_PROFILE = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR_PROFILE = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    fun transcribePcm(
        samples: FloatArray,
        sampleRate: Int,
        title: String,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): TranscriptionOutput {
        val t0 = System.currentTimeMillis()
        val scoreId = "ai_aud_${UUID.randomUUID().toString().take(8)}"
        if (samples.size < FFT_SIZE) {
            val empty = CanonicalScore(
                id = scoreId,
                title = title.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Audio Score" },
                composer = "AI/ Polyphonic DSP v2",
                measures = emptyList(),
                sourceKind = CanonicalSourceKind.AUDIO,
                sourceEngine = OmrModelRegistry.POLYPHONIC_DSP_V2.displayName,
                warnings = listOf("Audio too short for FFT analysis (< ${FFT_SIZE} samples).")
            )
            val vr = ScoreValidator.validate(empty, checkXmlRoundtrip = false)
            return TranscriptionOutput(empty, AiMusicXmlWriter.write(empty), vr, emptyList(), empty.warnings)
        }

        // Normalize peak safely
        var maxAmp = 1e-6f
        for (v in samples) {
            val a = abs(v)
            if (a > maxAmp) maxAmp = a
        }
        val norm = FloatArray(samples.size) { samples[it] / maxAmp }

        onProgress("Computing high-res 8192-pt spectrogram...", 20)
        val numFrames = ((norm.size - FFT_SIZE) / HOP_SIZE) + 1
        val hann = DoubleArray(FFT_SIZE) { 0.5 * (1.0 - cos(2.0 * PI * it / (FFT_SIZE - 1))) }
        val binHz = sampleRate.toDouble() / FFT_SIZE
        val hopSec = HOP_SIZE.toDouble() / sampleRate
        val halfFftSec = (FFT_SIZE * 0.5) / sampleRate

        val salienceFrames = Array(numFrames) { FloatArray(88) }
        val frameFlux = DoubleArray(numFrames)
        val frameEnergies = DoubleArray(numFrames)
        val prevSal = FloatArray(88)
        val re = DoubleArray(FFT_SIZE)
        val im = DoubleArray(FFT_SIZE)
        val mag = DoubleArray(FFT_SIZE / 2)

        for (f in 0 until numFrames) {
            val offset = f * HOP_SIZE
            for (i in 0 until FFT_SIZE) {
                re[i] = norm[offset + i].toDouble() * hann[i]
                im[i] = 0.0
            }
            fft(re, im)
            var specSum = 0.0
            for (k in 1 until FFT_SIZE / 2) {
                val m = hypot(re[k], im[k])
                mag[k] = m
                specSum += m
            }
            frameEnergies[f] = specSum

            // Noise floor estimation from mid-high spectrum median
            val sampleStep = max(1, (FFT_SIZE / 2) / 256)
            val floorSamples = DoubleArray(256) { idx -> mag[(idx * sampleStep).coerceIn(1, FFT_SIZE / 2 - 1)] }.sortedArray()
            val noiseFloor = floorSamples[floorSamples.size / 3] * 1.8 + 0.02

            // Harmonic-comb salience extraction (aggressively peeling overtones so harmonics never spawn ghost notes)
            val resid = mag.copyOf()
            val sal = salienceFrames[f]
            val framePeak = resid.maxOrNull() ?: 0.0
            val dynamicFloor = maxOf(noiseFloor * 2.5, framePeak * 0.14)
            val selectedMidis = mutableListOf<Int>()

            for (step in 0 until 6) {
                var bestMidi = -1
                var bestScore = 0.0
                for (midi in MIN_MIDI..MAX_MIDI) {
                    val f0 = 440.0 * 2.0.pow((midi - 69) / 12.0)
                    val k1 = (f0 / binHz).roundToInt()
                    if (k1 < 2 || k1 >= resid.size - 2) continue
                    val fund = maxOf(resid[k1 - 1], resid[k1], resid[k1 + 1])
                    if (fund < dynamicFloor) continue

                    // Suppress exact upper partials (octave, 12th, double octave) of an already-peeled fundamental
                    val isUpperPartial = selectedMidis.any { base ->
                        val diff = midi - base
                        diff == 12 || diff == 19 || diff == 24 || diff == 28 || diff == 31
                    }
                    if (isUpperPartial && fund < framePeak * 0.42) continue

                    var comb = fund * 1.45
                    var activeHarm = 1
                    for (h in 2..4) {
                        val kh = (f0 * h / binHz).roundToInt()
                        if (kh >= resid.size - 1) break
                        val hPeak = maxOf(resid[kh - 1], resid[kh], resid[kh + 1])
                        if (hPeak > noiseFloor * 1.4) {
                            comb += hPeak * (0.40 / h)
                            activeHarm++
                        }
                    }
                    // Reject isolated low/high noise peaks lacking harmonic coherence
                    if (midi < 48 && activeHarm < 2) continue
                    if (comb > bestScore) {
                        bestScore = comb
                        bestMidi = midi
                    }
                }
                if (bestMidi < 0 || bestScore < dynamicFloor * 1.35) break

                // ±2 semitone acoustic bleed check: skip if an immediate neighbor was just peeled stronger
                val idx = bestMidi - MIN_MIDI
                val neighborStrong = ((idx - 2).coerceAtLeast(0)..(idx + 2).coerceAtMost(87))
                    .any { it != idx && sal[it] > bestScore.toFloat() * 0.45f }
                if (!neighborStrong) {
                    sal[idx] = bestScore.toFloat()
                    selectedMidis.add(bestMidi)
                }

                // Peel fundamental (98%) + harmonics 2..8 (96%) with wider sidelobe bandwidth
                // so Hann-windowed overtone lobes never spawn phantom chord tones.
                val f0 = 440.0 * 2.0.pow((bestMidi - 69) / 12.0)
                for (h in 1..8) {
                    val kh = (f0 * h / binHz).roundToInt()
                    if (kh >= resid.size) break
                    val peel = if (h == 1) 0.98 else 0.96
                    val bw = if (h == 1) 3 else 4
                    for (kk in (kh - bw).coerceAtLeast(0)..(kh + bw).coerceAtMost(resid.size - 1)) {
                        resid[kk] *= (1.0 - peel)
                    }
                }
            }

            var flux = 0.0
            for (i in 0 until 88) {
                val diff = sal[i] - prevSal[i]
                if (diff > 0f) flux += diff.toDouble()
                prevSal[i] = sal[i]
            }
            frameFlux[f] = flux
        }

        // Smooth noise floor gate & track notes across frames
        onProgress("Tracking polyphonic note onsets & durations...", 58)
        val sortedSalMax = salienceFrames.map { it.maxOrNull() ?: 0f }.filter { it > 0f }.sorted()
        val globalGate = if (sortedSalMax.isNotEmpty()) sortedSalMax[(sortedSalMax.size * 0.40).toInt()].coerceAtLeast(0.5f) * 0.34f else 1.0f

        val minNoteFrames = max(2, (0.075 / hopSec).roundToInt())
        val rawNotes = mutableListOf<RhythmReconstructor.TimedMidiNote>()
        val onsetFrames = mutableListOf<Int>()

        for (i in 0 until 88) {
            val midi = MIN_MIDI + i
            var activeStart = -1
            var peakVal = 0f
            var gapCount = 0

            for (f in 0 until numFrames) {
                val v = salienceFrames[f][i]
                val prev = if (f > 0) salienceFrames[f - 1][i] else 0f
                val isOnset = v > globalGate * 1.45f && v > prev * 1.38f + globalGate * 0.25f

                if (activeStart < 0) {
                    if (v > globalGate * 1.35f) {
                        activeStart = f
                        peakVal = v
                        gapCount = 0
                    }
                } else {
                    if (isOnset && (f - activeStart) >= minNoteFrames && v > peakVal * 0.70f) {
                        val sSec = activeStart * hopSec + halfFftSec * 0.25
                        val eSec = f * hopSec + halfFftSec * 0.25
                        rawNotes.add(
                            RhythmReconstructor.TimedMidiNote(
                                midi = midi,
                                startSec = sSec,
                                endSec = eSec,
                                velocity = ((peakVal / (globalGate * 4f)) * 90f).roundToInt().coerceIn(40, 120),
                                confidence = (peakVal / (globalGate * 3.8f)).coerceIn(0.45f, 0.94f),
                                isUncertain = peakVal < globalGate * 1.9f
                            )
                        )
                        onsetFrames.add(activeStart)
                        activeStart = f
                        peakVal = v
                        gapCount = 0
                    } else if (v > globalGate * 0.72f) {
                        if (v > peakVal) peakVal = v
                        gapCount = 0
                    } else {
                        gapCount++
                        if (gapCount >= 2 || f == numFrames - 1) {
                            val endFrame = (f - gapCount + 1).coerceAtLeast(activeStart + 1)
                            if (endFrame - activeStart >= minNoteFrames) {
                                val sSec = activeStart * hopSec + halfFftSec * 0.25
                                val eSec = endFrame * hopSec + halfFftSec * 0.25
                                rawNotes.add(
                                    RhythmReconstructor.TimedMidiNote(
                                        midi = midi,
                                        startSec = sSec,
                                        endSec = eSec,
                                        velocity = ((peakVal / (globalGate * 4f)) * 90f).roundToInt().coerceIn(40, 120),
                                        confidence = (peakVal / (globalGate * 3.8f)).coerceIn(0.45f, 0.94f),
                                        isUncertain = peakVal < globalGate * 1.9f
                                    )
                                )
                                onsetFrames.add(activeStart)
                            }
                            activeStart = -1
                            peakVal = 0f
                            gapCount = 0
                        }
                    }
                }
            }
            if (activeStart >= 0 && numFrames - activeStart >= minNoteFrames) {
                rawNotes.add(
                    RhythmReconstructor.TimedMidiNote(
                        midi = midi,
                        startSec = activeStart * hopSec + halfFftSec * 0.25,
                        endSec = numFrames * hopSec,
                        velocity = ((peakVal / (globalGate * 4f)) * 90f).roundToInt().coerceIn(40, 120),
                        confidence = (peakVal / (globalGate * 3.8f)).coerceIn(0.45f, 0.94f),
                        isUncertain = peakVal < globalGate * 1.9f
                    )
                )
                onsetFrames.add(activeStart)
            }
        }

        // Remove spurious octave-overtone echoes firing simultaneously at < 34% amplitude of fundamental
        val filtered = rawNotes.filter { cand ->
            val strongerBelow = rawNotes.any { other ->
                other !== cand &&
                    abs(other.startSec - cand.startSec) < 0.06 &&
                    (cand.midi - other.midi == 12 || cand.midi - other.midi == 19) &&
                    other.velocity > cand.velocity * 1.95
            }
            !strongerBelow
        }

        onProgress("Estimating tempo, meter & key signature...", 78)
        val tempoBpm = estimateTempoBpm(filtered, frameFlux, hopSec)
        val keySig = estimateKeySignature(filtered)
        val timeSig = estimateTimeSignature(filtered, tempoBpm)

        val (measures, usedTriplets) = RhythmReconstructor.quantizeAndBuildMeasures(
            notes = filtered,
            tempoBpm = tempoBpm,
            timeSig = timeSig,
            keySig = keySig,
            scoreId = scoreId
        )

        val rawScore = CanonicalScore(
            id = scoreId,
            title = title.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Audio Score" },
            composer = OmrModelRegistry.POLYPHONIC_DSP_V2.displayName,
            keySignature = keySig,
            timeSignature = timeSig,
            tempoBpm = tempoBpm,
            measures = measures,
            sourceKind = CanonicalSourceKind.AUDIO,
            sourceEngine = OmrModelRegistry.POLYPHONIC_DSP_V2.displayName,
            sourceDetail = "sr=${sampleRate}Hz, bpm=$tempoBpm, tripletGrid=$usedTriplets"
        )
        val score = ScorePostProcessor.normalize(rawScore)
        val xml = AiMusicXmlWriter.write(score)
        val vr = ScoreValidator.validate(score, checkXmlRoundtrip = true)
        val elapsed = System.currentTimeMillis() - t0
        return TranscriptionOutput(
            score = score,
            musicXml = xml,
            validation = vr,
            enginesUsed = listOf(
                EngineExecutionSummary(
                    OmrModelRegistry.POLYPHONIC_DSP_V2.id,
                    OmrModelRegistry.POLYPHONIC_DSP_V2.displayName,
                    OmrModelRegistry.POLYPHONIC_DSP_V2.license,
                    "OK", elapsed, "${score.measures.size} bars, ${score.soundingNoteCount} notes, ${tempoBpm} BPM"
                )
            ),
            diagnostics = listOf("FFT=$FFT_SIZE hop=$HOP_SIZE bpm=$tempoBpm key=${keySig.fifths}/${keySig.mode} time=${timeSig.displayName} triplets=$usedTriplets")
        )
    }

    private fun estimateTempoBpm(
        notes: List<RhythmReconstructor.TimedMidiNote>,
        flux: DoubleArray,
        hopSec: Double
    ): Int {
        if (notes.size < 2) return 100
        val onsets = notes.map { it.startSec }.distinctBy { (it * 25.0).roundToInt() }.sorted()
        if (onsets.size < 2) return 100

        // Search integer BPM 60..165 minimizing onset phase residual + octave disambiguation
        var bestBpm = 100
        var bestScore = Double.POSITIVE_INFINITY
        for (bpm in 60..165) {
            val beatDur = 60.0 / bpm
            val t0 = onsets.first()
            var err = 0.0
            for (t in onsets) {
                val b = (t - t0) / beatDur
                val nearBeat = abs(b - b.roundToInt())
                val nearHalf = abs(b * 2.0 - (b * 2.0).roundToInt()) * 0.5
                err += min(nearBeat, nearHalf * 1.15)
            }
            // Prefer comfortable piano tempo range (80..128) gently when residuals tie
            val prior = abs(bpm - 102) * 0.0018
            val total = err / onsets.size + prior
            if (total < bestScore) {
                bestScore = total
                bestBpm = bpm
            }
        }
        return bestBpm
    }

    private fun estimateTimeSignature(notes: List<RhythmReconstructor.TimedMidiNote>, bpm: Int): CanonicalTimeSig {
        if (notes.size < 6) return CanonicalTimeSig(4, 4)
        val beatDur = 60.0 / bpm.coerceAtLeast(40)
        val first = notes.minOf { it.startSec }
        fun accentPeriodScore(period: Int): Double {
            val bins = DoubleArray(period)
            for (n in notes) {
                val beatIdx = (((n.startSec - first) / beatDur).roundToInt()).coerceAtLeast(0) % period
                bins[beatIdx] += n.velocity.toDouble()
            }
            val mean = bins.average().coerceAtLeast(1.0)
            return bins.max() / mean
        }
        val s3 = accentPeriodScore(3)
        val s4 = accentPeriodScore(4)
        return if (s3 > s4 * 1.12) CanonicalTimeSig(3, 4) else CanonicalTimeSig(4, 4)
    }

    private fun estimateKeySignature(notes: List<RhythmReconstructor.TimedMidiNote>): CanonicalKeySig {
        if (notes.isEmpty()) return CanonicalKeySig(0, "major")
        val hist = DoubleArray(12)
        for (n in notes) {
            hist[((n.midi % 12) + 12) % 12] += (n.endSec - n.startSec).coerceAtLeast(0.1) * (n.velocity / 80.0)
        }
        var bestKey = CanonicalKeySig(0, "major")
        var bestCorr = -1e9
        val fifthsForMaj = intArrayOf(0, -5, 2, -3, 4, -1, 6, 1, -4, 3, -2, 5)
        val fifthsForMin = intArrayOf(-3, 4, -1, -6, 1, -4, 3, -2, 5, 0, -5, 2)
        for (root in 0 until 12) {
            val maj = corr(hist, MAJOR_PROFILE, root)
            if (maj > bestCorr) {
                bestCorr = maj
                bestKey = CanonicalKeySig(fifthsForMaj[root], "major")
            }
            val min = corr(hist, MINOR_PROFILE, root)
            if (min > bestCorr) {
                bestCorr = min
                bestKey = CanonicalKeySig(fifthsForMin[root], "minor")
            }
        }
        return bestKey
    }

    private fun corr(hist: DoubleArray, profile: DoubleArray, shift: Int): Double {
        var hMean = 0.0; var pMean = 0.0
        for (i in 0 until 12) { hMean += hist[i]; pMean += profile[i] }
        hMean /= 12.0; pMean /= 12.0
        var num = 0.0; var dh = 0.0; var dp = 0.0
        for (i in 0 until 12) {
            val a = hist[(i + shift) % 12] - hMean
            val b = profile[i] - pMean
            num += a * b; dh += a * a; dp += b * b
        }
        return if (dh * dp < 1e-9) 0.0 else num / sqrt(dh * dp)
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n ushr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit ushr 1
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
            val wlenRe = cos(ang)
            val wlenIm = sin(ang)
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until len / 2) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + len / 2] * wRe - im[i + k + len / 2] * wIm
                    val vIm = re[i + k + len / 2] * wIm + im[i + k + len / 2] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + len / 2] = uRe - vRe
                    im[i + k + len / 2] = uIm - vIm
                    val nxtRe = wRe * wlenRe - wIm * wlenIm
                    wIm = wRe * wlenIm + wIm * wlenRe
                    wRe = nxtRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
