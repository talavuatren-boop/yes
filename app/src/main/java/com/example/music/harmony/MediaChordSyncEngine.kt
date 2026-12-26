package com.example.music.harmony

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.audio.AppMediaCodecCoordinator
import com.example.music.model.TimeSignature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM audio chord, key, tuning, tempo, and meter analyzer.
 * Decoupled from Android MediaCodec so it can be unit-tested directly on synthetic PCM.
 */
object ChordAudioAnalyzer {

    data class AnalysisResult(
        val keyRootPc: Int,
        val isMinor: Boolean,
        val keyLabel: String,
        val tempoBpm: Int,
        val timeSignature: TimeSignature,
        val detectedVibe: ArrangementTier,
        val tuningOffsetSemitones: Double,
        val secondBySecondChords: List<ChordSpan>,
        val measureSpans: List<ChordSpan>
    )

    private data class CandidateChord(
        val rootPc: Int,
        val quality: ChordQuality,
        val intervals: IntArray,
        val template: DoubleArray,
        val complexityPenalty: Double
    )

    private val CANDIDATE_CHORDS: List<CandidateChord> = buildCandidateChords()
    private val FLAT_NAMES = arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
    private val SHARP_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private data class DualChromaFrame(
        val harmonic: DoubleArray,
        val bass: DoubleArray,
        val rms: Double,
        val bassEnergy: Double
    )

    /**
     * Analyzes mono float PCM into tuning-compensated 9-quality chord spans (with real slash bass),
     * key signature, BPM, meter (2/4, 3/4, 4/4, 6/8), and energy vibe.
     */
    fun analyzePcm(
        pcm: FloatArray,
        sampleRate: Int,
        durationMs: Long = (pcm.size * 1000L / sampleRate.coerceAtLeast(1))
    ): AnalysisResult {
        val safeRate = sampleRate.coerceAtLeast(4000)
        val tuningOffset = estimateTuningOffsetSemitones(pcm, safeRate)
        val hopFrames = computeDualChromagrams(pcm, safeRate, hopSec = 0.5, tuningOffset = tuningOffset)

        val tempoBpm = estimateTempoBpm(pcm, safeRate)
        val energyLevel = computeNormalizedEnergy(pcm)
        val onsetDensity = computeOnsetDensity(pcm, safeRate)
        val timeSignature = estimateTimeSignature(pcm, safeRate, tempoBpm)

        // Aggregate global pitch-class weights (ignore silent frames)
        val activeFrames = hopFrames.filter { it.rms > 0.008 }
        val keyFrames = activeFrames.ifEmpty { hopFrames }
        val globalPcWeights = (0..11).map { pc ->
            pc to keyFrames.sumOf { it.harmonic[pc] * 0.72 + it.bass[pc] * 0.45 }
        }
        val (keyRootPc, isMinor, _) = HarmonyRhythmAnalyzer.estimateKey(globalPcWeights)
        val preferFlat = keyRootPc in setOf(1, 3, 5, 8, 10)
        val keyLabel = "${if (preferFlat) FLAT_NAMES[keyRootPc] else SHARP_NAMES[keyRootPc]} ${if (isMinor) "Minor" else "Major"}"

        // Viterbi decode across 0.5-second hops using functional harmony transitions + bass evidence
        val hopChords = viterbiDecodeChords(
            frames = hopFrames,
            hopMs = 500L,
            keyRootPc = keyRootPc,
            isMinor = isMinor,
            preferFlat = preferFlat
        )

        // Downsample 0.5s hop sequence into clean 1-second timeline chords
        val totalSeconds = ((durationMs + 999L) / 1000L).toInt().coerceAtLeast(1)
        val secondChords = ArrayList<ChordSpan>(totalSeconds)
        for (sec in 0 until totalSeconds) {
            val h0 = hopChords.getOrNull(sec * 2)
            val h1 = hopChords.getOrNull(sec * 2 + 1)
            val chosen = when {
                h0 != null && h1 != null -> if (h1.confidence > h0.confidence + 0.06f) h1 else h0
                h0 != null -> h0
                h1 != null -> h1
                else -> hopChords.lastOrNull() ?: defaultChordSpan(sec, sec * 1000L, (sec + 1) * 1000L, keyRootPc, isMinor, preferFlat)
            }
            secondChords.add(chosen.copy(index = sec, startMs = sec * 1000L, endMs = (sec + 1) * 1000L))
        }

        val detectedVibe = when {
            (tempoBpm >= 114 && energyLevel >= 0.24) || onsetDensity >= 3.2 -> ArrangementTier.ADVANCED_ROCK
            tempoBpm <= 86 || energyLevel <= 0.16 -> ArrangementTier.ADVANCED_BALLAD
            else -> ArrangementTier.ADVANCED_GROOVE
        }

        val msPerBar = (timeSignature.measureQuarterBeats * (60_000.0 / tempoBpm)).roundToInt().toLong().coerceAtLeast(900L)
        val barCount = ((durationMs + msPerBar - 1L) / msPerBar).toInt().coerceAtLeast(1)
        val measureSpans = ArrayList<ChordSpan>(barCount)
        for (b in 0 until barCount) {
            val startMs = b * msPerBar
            val endMs = ((b + 1) * msPerBar).coerceAtMost(durationMs.coerceAtLeast(startMs + 500L))
            val overlapping = hopChords.filter { it.endMs > startMs && it.startMs < endMs }
            val chosen = if (overlapping.isNotEmpty()) {
                overlapping.groupBy { Triple(it.rootPc, it.quality, it.bassPc) }
                    .maxByOrNull { (_, list) -> list.sumOf { it.confidence.toDouble() } }?.value?.first()
                    ?: overlapping.first()
            } else {
                secondChords.lastOrNull() ?: defaultChordSpan(b, startMs, endMs, keyRootPc, isMinor, preferFlat)
            }
            measureSpans.add(chosen.copy(index = b, startMs = startMs, endMs = endMs))
        }

        return AnalysisResult(
            keyRootPc = keyRootPc,
            isMinor = isMinor,
            keyLabel = keyLabel,
            tempoBpm = tempoBpm,
            timeSignature = timeSignature,
            detectedVibe = detectedVibe,
            tuningOffsetSemitones = tuningOffset,
            secondBySecondChords = secondChords,
            measureSpans = measureSpans
        )
    }

    private fun defaultChordSpan(
        index: Int,
        startMs: Long,
        endMs: Long,
        keyRootPc: Int,
        isMinor: Boolean,
        preferFlat: Boolean
    ): ChordSpan {
        val q = if (isMinor) ChordQuality.MINOR else ChordQuality.MAJOR
        return ChordSpan(
            index = index,
            startMs = startMs,
            endMs = endMs,
            rootPc = keyRootPc,
            bassPc = keyRootPc,
            quality = q,
            symbol = AccompanimentStyleEngine.chordSymbol(keyRootPc, keyRootPc, q, preferFlat),
            romanNumeral = HarmonyRhythmAnalyzer.toRomanNumeral(keyRootPc, q, keyRootPc, isMinor),
            confidence = 0.5f
        )
    }

    /**
     * Estimates global tuning offset relative to A=440Hz (in semitones, clamped to [-0.45, +0.45]).
     */
    internal fun estimateTuningOffsetSemitones(pcm: FloatArray, sampleRate: Int): Double {
        val fftSize = 4096
        if (pcm.size < fftSize) return 0.0
        val window = DoubleArray(fftSize) { i -> 0.5 - 0.5 * cos(2.0 * PI * i / (fftSize - 1)) }
        val real = DoubleArray(fftSize)
        val imag = DoubleArray(fftSize)
        val deviations = ArrayList<Double>(128)
        val maxFrames = 12
        val step = ((pcm.size - fftSize) / maxFrames.coerceAtLeast(1)).coerceAtLeast(fftSize / 2)

        val minBin = (110.0 * fftSize / sampleRate).toInt().coerceAtLeast(3)
        val maxBin = (1200.0 * fftSize / sampleRate).toInt().coerceAtMost(fftSize / 2 - 2)

        var frame = 0
        var start = 0
        while (start + fftSize <= pcm.size && frame < maxFrames) {
            real.fill(0.0)
            imag.fill(0.0)
            for (i in 0 until fftSize) real[i] = pcm[start + i] * window[i]
            fftInPlace(real, imag)

            val mag = DoubleArray(maxBin + 2)
            var peakMax = 0.0
            for (k in (minBin - 1)..(maxBin + 1)) {
                val m = sqrt(real[k] * real[k] + imag[k] * imag[k])
                mag[k] = m
                if (m > peakMax) peakMax = m
            }
            if (peakMax > 1.0) {
                for (k in minBin..maxBin) {
                    val m = mag[k]
                    if (m < peakMax * 0.2 || m < mag[k - 1] || m < mag[k + 1]) continue
                    val denom = mag[k - 1] - 2.0 * m + mag[k + 1]
                    val delta = if (abs(denom) > 1e-6) (0.5 * (mag[k - 1] - mag[k + 1]) / denom).coerceIn(-0.5, 0.5) else 0.0
                    val freq = (k + delta) * sampleRate.toDouble() / fftSize
                    val midiFloat = 69.0 + 12.0 * (ln(freq / 440.0) / ln(2.0))
                    val dev = midiFloat - midiFloat.roundToInt()
                    deviations.add(dev)
                }
            }
            start += step
            frame++
        }
        if (deviations.size < 6) return 0.0
        deviations.sort()
        val median = deviations[deviations.size / 2]
        return median.coerceIn(-0.45, 0.45)
    }

    /**
     * Computes dual-band (harmonic + bass) log-compressed chromagrams at [hopSec] intervals
     * with per-frame median background subtraction for percussion & reverb rejection.
     */
    private fun computeDualChromagrams(
        pcm: FloatArray,
        sampleRate: Int,
        hopSec: Double,
        tuningOffset: Double
    ): List<DualChromaFrame> {
        val fftSize = 4096
        val hopSamples = (sampleRate * hopSec).roundToInt().coerceAtLeast(1024)
        val window = DoubleArray(fftSize) { i -> 0.5 - 0.5 * cos(2.0 * PI * i / (fftSize - 1)) }
        val numHops = ((pcm.size + hopSamples - 1) / hopSamples).coerceAtLeast(1)
        val result = ArrayList<DualChromaFrame>(numHops)

        val real = DoubleArray(fftSize)
        val imag = DoubleArray(fftSize)
        val minHarmBin = (110.0 * fftSize / sampleRate).toInt().coerceAtLeast(2)
        val maxHarmBin = (2100.0 * fftSize / sampleRate).toInt().coerceAtMost(fftSize / 2 - 2)
        val minBassBin = (55.0 * fftSize / sampleRate).toInt().coerceAtLeast(2)
        val maxBassBin = (210.0 * fftSize / sampleRate).toInt().coerceAtMost(fftSize / 2 - 2)

        for (h in 0 until numHops) {
            val center = h * hopSamples
            val start = (center - fftSize / 4).coerceAtLeast(0)
            val end = (start + fftSize).coerceAtMost(pcm.size)
            val avail = (end - start).coerceAtLeast(0)

            real.fill(0.0)
            imag.fill(0.0)
            var sumSq = 0.0
            for (i in 0 until avail) {
                val s = pcm[start + i].toDouble()
                sumSq += s * s
                real[i] = s * window[i]
            }
            val rms = if (avail > 0) sqrt(sumSq / avail) else 0.0
            val harm = DoubleArray(12)
            val bass = DoubleArray(12)
            var bassEnergy = 0.0

            if (rms >= 0.004 && avail >= 512) {
                fftInPlace(real, imag)

                for (k in minBassBin..maxBassBin) {
                    val mag = sqrt(real[k] * real[k] + imag[k] * imag[k])
                    if (mag < 1e-3) continue
                    val freq = k.toDouble() * sampleRate / fftSize
                    val midiFloat = 69.0 + 12.0 * (ln(freq / 440.0) / ln(2.0)) - tuningOffset
                    val pc = (((midiFloat.roundToInt() % 12) + 12) % 12)
                    // Favor lowest fundamental bass frequencies so mid-register thirds don't trigger fake slash chords
                    val bassTilt = (1.15 - (freq - 55.0) / 220.0).coerceIn(0.45, 1.15)
                    val compressed = ln(1.0 + 12.0 * mag)
                    bass[pc] += compressed * bassTilt
                    bassEnergy += mag
                }

                for (k in minHarmBin..maxHarmBin) {
                    val mag = sqrt(real[k] * real[k] + imag[k] * imag[k])
                    if (mag < 1e-3) continue
                    val freq = k.toDouble() * sampleRate / fftSize
                    val midiFloat = 69.0 + 12.0 * (ln(freq / 440.0) / ln(2.0)) - tuningOffset
                    val nearest = midiFloat.roundToInt()
                    val detune = abs(midiFloat - nearest)
                    // Penalize bins halfway between semitones (noise / percussion leakage)
                    val focusWeight = (1.0 - detune * 1.4).coerceIn(0.15, 1.0)
                    val pc = (((nearest % 12) + 12) % 12)
                    val bandWeight = when {
                        freq < 330.0 -> 1.25
                        freq < 1000.0 -> 1.1
                        else -> 0.8
                    }
                    val compressed = ln(1.0 + 12.0 * mag)
                    harm[pc] += compressed * bandWeight * focusWeight
                }

                // Median subtraction removes broadband background / drums / reverb floor
                subtractMedianFloor(harm, factor = 0.55)
                subtractMedianFloor(bass, factor = 0.35)
                normalize(harm)
                normalize(bass)
            }
            result.add(DualChromaFrame(harm, bass, rms, bassEnergy))
        }
        return result
    }

    private fun subtractMedianFloor(v: DoubleArray, factor: Double) {
        val sorted = v.sortedArray()
        val median = (sorted[5] + sorted[6]) * 0.5
        val floor = median * factor
        for (i in v.indices) {
            v[i] = (v[i] - floor).coerceAtLeast(0.0)
        }
    }

    private fun viterbiDecodeChords(
        frames: List<DualChromaFrame>,
        hopMs: Long,
        keyRootPc: Int,
        isMinor: Boolean,
        preferFlat: Boolean
    ): List<ChordSpan> {
        val nFrames = frames.size
        val nStates = CANDIDATE_CHORDS.size
        if (nFrames == 0 || nStates == 0) return emptyList()

        val dp = Array(nFrames) { DoubleArray(nStates) }
        val back = Array(nFrames) { IntArray(nStates) }

        fun emission(t: Int, s: Int): Double {
            val f = frames[t]
            val c = CANDIDATE_CHORDS[s]
            if (f.rms < 0.006) return if (c.quality == ChordQuality.MAJOR || c.quality == ChordQuality.MINOR) 0.05 else 0.0
            var harmDot = 0.0
            for (i in 0..11) {
                harmDot += f.harmonic[i] * c.template[i]
            }
            // Match bass against any chord tone without penalizing 7th templates when bass plays only root/fifth
            val bassMatch = c.intervals.maxOf { iv -> f.bass[(c.rootPc + iv) % 12] }
            val rootBassBonus = f.bass[c.rootPc] * 0.14
            val diatonic = when {
                isDiatonicExtended(c.rootPc, c.quality, keyRootPc, isMinor) -> 0.10
                isSecondaryDominant(c.rootPc, c.quality, keyRootPc, isMinor) -> 0.04
                else -> 0.0
            }
            // Extra check: suppress 7th chords if the 7th pitch class has very weak harmonic support
            val missingColorPenalty = if (c.intervals.size == 4) {
                val colorPc = (c.rootPc + c.intervals[3]) % 12
                if (f.harmonic[colorPc] < 0.15) 0.18 else 0.0
            } else 0.0
            val missingThirdPenalty = if (c.intervals.size >= 3) {
                val thirdPc = (c.rootPc + c.intervals[1]) % 12
                if (f.harmonic[thirdPc] < 0.18 && f.bass[thirdPc] < 0.22) 0.16 else 0.0
            } else 0.0

            return harmDot * 0.85 + bassMatch * 0.14 + rootBassBonus + diatonic -
                c.complexityPenalty - missingColorPenalty - missingThirdPenalty
        }

        for (s in 0 until nStates) dp[0][s] = emission(0, s)

        for (t in 1 until nFrames) {
            val f = frames[t]
            for (s in 0 until nStates) {
                val cur = CANDIDATE_CHORDS[s]
                var bestPrev = 0
                var bestScore = -1e9
                for (p in 0 until nStates) {
                    val prev = CANDIDATE_CHORDS[p]
                    val trans = if (p == s) {
                        // Slightly stronger stay bonus during quiet decay tails
                        if (f.rms < 0.008) 0.45 else 0.16
                    } else {
                        HarmonyRhythmAnalyzer.harmonicTransitionBonus(
                            prevRootPc = prev.rootPc,
                            prevQuality = prev.quality,
                            nextRootPc = cur.rootPc,
                            nextQuality = cur.quality,
                            keyRootPc = keyRootPc,
                            isMinorKey = isMinor
                        ) * 0.72
                    }
                    val cand = dp[t - 1][p] + trans
                    if (cand > bestScore) {
                        bestScore = cand
                        bestPrev = p
                    }
                }
                dp[t][s] = bestScore + emission(t, s)
                back[t][s] = bestPrev
            }
        }

        val path = IntArray(nFrames)
        var lastBest = 0
        for (s in 1 until nStates) if (dp[nFrames - 1][s] > dp[nFrames - 1][lastBest]) lastBest = s
        path[nFrames - 1] = lastBest
        for (t in nFrames - 2 downTo 0) path[t] = back[t + 1][path[t + 1]]

        return List(nFrames) { t ->
            val chord = CANDIDATE_CHORDS[path[t]]
            val frame = frames[t]
            val detectedBassPc = detectSlashBassPc(chord, frame)
            val conf = (emission(t, path[t]) * 0.92 + 0.12).toFloat().coerceIn(0.30f, 0.99f)
            ChordSpan(
                index = t,
                startMs = t * hopMs,
                endMs = (t + 1) * hopMs,
                rootPc = chord.rootPc,
                bassPc = detectedBassPc,
                quality = chord.quality,
                symbol = AccompanimentStyleEngine.chordSymbol(chord.rootPc, detectedBassPc, chord.quality, preferFlat),
                romanNumeral = HarmonyRhythmAnalyzer.toRomanNumeral(chord.rootPc, chord.quality, keyRootPc, isMinor),
                confidence = conf
            )
        }
    }

    /** Detects a genuine slash-bass inversion (e.g. C/E, G/B) from low-band bass chroma. */
    private fun detectSlashBassPc(chord: CandidateChord, frame: DualChromaFrame): Int {
        if (frame.bassEnergy < 1.0 || frame.rms < 0.008) return chord.rootPc
        val rootEnergy = frame.bass[chord.rootPc]
        var bestBassPc = chord.rootPc
        var bestEnergy = rootEnergy
        for (interval in chord.intervals) {
            if (interval == 0) continue
            val pc = (chord.rootPc + interval) % 12
            val e = frame.bass[pc]
            if (e > bestEnergy) {
                bestEnergy = e
                bestBassPc = pc
            }
        }
        return if (bestBassPc != chord.rootPc && bestEnergy > 0.58 && bestEnergy > rootEnergy * 1.40) {
            bestBassPc
        } else {
            chord.rootPc
        }
    }

    private fun buildCandidateChords(): List<CandidateChord> {
        data class Spec(val quality: ChordQuality, val intervals: IntArray, val weights: DoubleArray, val penalty: Double)
        val specs = listOf(
            Spec(ChordQuality.MAJOR, intArrayOf(0, 4, 7), doubleArrayOf(1.0, 0.88, 0.85), 0.0),
            Spec(ChordQuality.MINOR, intArrayOf(0, 3, 7), doubleArrayOf(1.0, 0.88, 0.85), 0.0),
            Spec(ChordQuality.DOM7, intArrayOf(0, 4, 7, 10), doubleArrayOf(1.0, 0.85, 0.78, 0.82), 0.02),
            Spec(ChordQuality.MAJ7, intArrayOf(0, 4, 7, 11), doubleArrayOf(1.0, 0.85, 0.78, 0.82), 0.03),
            Spec(ChordQuality.MIN7, intArrayOf(0, 3, 7, 10), doubleArrayOf(1.0, 0.85, 0.78, 0.82), 0.02),
            Spec(ChordQuality.SUS4, intArrayOf(0, 5, 7), doubleArrayOf(1.0, 0.88, 0.85), 0.07),
            Spec(ChordQuality.SUS2, intArrayOf(0, 2, 7), doubleArrayOf(1.0, 0.88, 0.85), 0.08),
            Spec(ChordQuality.DIMINISHED, intArrayOf(0, 3, 6), doubleArrayOf(1.0, 0.88, 0.85), 0.09),
            Spec(ChordQuality.AUGMENTED, intArrayOf(0, 4, 8), doubleArrayOf(1.0, 0.88, 0.85), 0.11)
        )
        val out = ArrayList<CandidateChord>(12 * specs.size)
        for (root in 0..11) {
            for (spec in specs) {
                val v = DoubleArray(12)
                for (idx in spec.intervals.indices) {
                    v[(root + spec.intervals[idx]) % 12] = spec.weights[idx]
                }
                normalize(v)
                out.add(CandidateChord(root, spec.quality, spec.intervals, v, spec.penalty))
            }
        }
        return out
    }

    private fun estimateTempoBpm(pcm: FloatArray, sampleRate: Int): Int {
        val hop = sampleRate / 100 // 10ms envelope
        val frames = pcm.size / hop
        if (frames < 200) return 96
        val env = DoubleArray(frames) { f ->
            var sum = 0.0
            val base = f * hop
            for (i in 0 until hop) {
                val v = pcm[base + i].toDouble()
                sum += v * v
            }
            sqrt(sum / hop)
        }
        val flux = DoubleArray(frames)
        for (i in 1 until frames) flux[i] = (env[i] - env[i - 1]).coerceAtLeast(0.0)

        var bestBpm = 96
        var bestScore = -1.0
        for (bpm in 60..160) {
            val lag = (6000.0 / bpm).roundToInt() // in 10ms frames
            if (lag <= 0 || lag >= frames) continue
            var sum = 0.0
            var sum2 = 0.0
            var count = 0
            val limit = (frames - lag).coerceAtMost(3000)
            var i = 0
            while (i < limit) {
                sum += flux[i] * flux[i + lag]
                if (i + lag * 2 < frames) sum2 += flux[i] * flux[i + lag * 2]
                count++
                i++
            }
            val normScore = (sum + sum2 * 0.45) / count.coerceAtLeast(1)
            val prior = 1.0 - abs(bpm - 102) * 0.0018
            val score = normScore * prior
            if (score > bestScore) {
                bestScore = score
                bestBpm = bpm
            }
        }
        return bestBpm
    }

    /**
     * Estimates meter (2/4, 3/4, 4/4, or 6/8) from bar-level accent autocorrelation of the beat envelope.
     */
    internal fun estimateTimeSignature(pcm: FloatArray, sampleRate: Int, tempoBpm: Int): TimeSignature {
        val hop = sampleRate / 100 // 10ms
        val frames = pcm.size / hop
        val beatFrames = (6000.0 / tempoBpm.coerceIn(50, 180)).roundToInt().coerceAtLeast(20)
        if (frames < beatFrames * 6) return TimeSignature(4, 4)

        val env = DoubleArray(frames) { f ->
            var sum = 0.0
            val base = f * hop
            for (i in 0 until hop) {
                val v = pcm[base + i].toDouble()
                sum += v * v
            }
            sqrt(sum / hop)
        }
        val rawFlux = DoubleArray(frames)
        for (i in 1 until frames) rawFlux[i] = (env[i] - env[i - 1]).coerceAtLeast(0.0)
        // Smooth onset flux slightly to stay resilient against rounding & slight human rubato
        val flux = DoubleArray(frames) { i ->
            val l = if (i > 0) rawFlux[i - 1] else 0.0
            val r = if (i + 1 < frames) rawFlux[i + 1] else 0.0
            l * 0.25 + rawFlux[i] * 0.5 + r * 0.25
        }

        fun barCorr(beatsPerBar: Int): Double {
            val baseLag = beatFrames * beatsPerBar
            if (baseLag >= frames) return 0.0
            var bestAtBar = 0.0
            for (jitter in -2..2) {
                val lag = baseLag + jitter
                if (lag <= 0 || lag >= frames) continue
                var acc = 0.0
                var count = 0
                val limit = (frames - lag).coerceAtMost(3500)
                var i = 0
                while (i < limit) {
                    acc += flux[i] * flux[i + lag]
                    count++
                    i++
                }
                val avg = acc / count.coerceAtLeast(1)
                if (avg > bestAtBar) bestAtBar = avg
            }
            return bestAtBar
        }

        val c2 = barCorr(2)
        val c3 = barCorr(3)
        val c4 = barCorr(4)
        val best = maxOf(c2, c3, c4)
        if (best <= 1e-6) return TimeSignature(4, 4)

        return when {
            c3 > c4 * 1.15 && c3 > c2 * 1.15 -> TimeSignature(3, 4)
            c2 > c4 * 1.16 && c2 > c3 * 1.16 -> if (tempoBpm <= 82) TimeSignature(6, 8) else TimeSignature(2, 4)
            else -> TimeSignature(4, 4)
        }
    }

    private fun computeNormalizedEnergy(pcm: FloatArray): Double {
        if (pcm.isEmpty()) return 0.0
        var sumSq = 0.0
        val step = (pcm.size / 60_000).coerceAtLeast(1)
        var n = 0
        var i = 0
        while (i < pcm.size) {
            val v = pcm[i].toDouble()
            sumSq += v * v
            n++
            i += step
        }
        return sqrt(sumSq / n.coerceAtLeast(1))
    }

    private fun computeOnsetDensity(pcm: FloatArray, sampleRate: Int): Double {
        val hop = sampleRate / 40 // 25ms
        val frames = pcm.size / hop
        if (frames < 40) return 1.5
        val rms = DoubleArray(frames) { f ->
            var sum = 0.0
            val base = f * hop
            for (i in 0 until hop) {
                val v = pcm[base + i].toDouble()
                sum += v * v
            }
            sqrt(sum / hop)
        }
        val avg = rms.average().coerceAtLeast(1e-4)
        var peaks = 0
        for (i in 2 until frames - 1) {
            if (rms[i] > avg * 1.45 && rms[i] > rms[i - 1] && rms[i] >= rms[i + 1]) peaks++
        }
        val seconds = (pcm.size.toDouble() / sampleRate).coerceAtLeast(1.0)
        return peaks / seconds
    }

    private fun isSecondaryDominant(rootPc: Int, quality: ChordQuality, keyRootPc: Int, isMinor: Boolean): Boolean {
        if (quality != ChordQuality.DOM7 && quality != ChordQuality.MAJOR) return false
        val rel = (rootPc - keyRootPc + 12) % 12
        return if (!isMinor) rel in setOf(2, 4, 9, 11) else rel in setOf(0, 2, 5, 7)
    }

    private fun isDiatonicExtended(rootPc: Int, quality: ChordQuality, keyRootPc: Int, isMinor: Boolean): Boolean {
        val rel = (rootPc - keyRootPc + 12) % 12
        return if (!isMinor) {
            when (rel) {
                0, 5 -> quality in setOf(ChordQuality.MAJOR, ChordQuality.MAJ7, ChordQuality.SUS4, ChordQuality.SUS2)
                7 -> quality in setOf(ChordQuality.MAJOR, ChordQuality.DOM7, ChordQuality.SUS4)
                2, 4, 9 -> quality in setOf(ChordQuality.MINOR, ChordQuality.MIN7)
                11 -> quality == ChordQuality.DIMINISHED
                else -> false
            }
        } else {
            when (rel) {
                0, 5 -> quality in setOf(ChordQuality.MINOR, ChordQuality.MIN7)
                3, 8 -> quality in setOf(ChordQuality.MAJOR, ChordQuality.MAJ7)
                10 -> quality in setOf(ChordQuality.MAJOR, ChordQuality.DOM7)
                7 -> quality in setOf(ChordQuality.MAJOR, ChordQuality.MINOR, ChordQuality.DOM7, ChordQuality.MIN7)
                2, 11 -> quality == ChordQuality.DIMINISHED
                else -> false
            }
        }
    }

    private fun normalize(v: DoubleArray) {
        val norm = sqrt(v.sumOf { it * it }).coerceAtLeast(1e-6)
        for (i in v.indices) v[i] /= norm
    }

    /**
     * Iterative Cooley-Tukey radix-2 FFT (size must be power of 2).
     */
    private fun fftInPlace(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenR = cos(ang)
            val wLenI = sin(ang)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                for (k in 0 until len / 2) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + len / 2] * wR - imag[i + k + len / 2] * wI
                    val vI = real[i + k + len / 2] * wI + imag[i + k + len / 2] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + len / 2] = uR - vR
                    imag[i + k + len / 2] = uI - vI
                    val nextR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextR
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/**
 * Decodes real MP4/MP3/M4A/WAV files via Android MediaExtractor + MediaCodec,
 * runs [ChordAudioAnalyzer] for tuning-compensated 9-quality chord tracking with slash bass,
 * and builds Basic & Advanced accompaniment plans.
 */
class MediaChordSyncEngine(private val context: Context) {

    data class MediaDecodeResult(
        val fileName: String,
        val isVideo: Boolean,
        val sampleRate: Int,
        val durationMs: Long,
        val pcm: FloatArray
    )

    suspend fun analyzeMediaUri(
        uri: Uri,
        requestedTier: ArrangementTier? = null,
        onProgress: (stage: String, pct: Int) -> Unit = { _, _ -> }
    ): SongArrangementPlan = withContext(Dispatchers.IO) {
        onProgress("Đang đọc file âm thanh / video...", 12)
        val decoded = decodeUriToMonoPcm(uri, targetSampleRate = 11_025, maxDurationSec = 300.0)
        if (decoded.pcm.size < decoded.sampleRate) {
            throw IllegalArgumentException("File quá ngắn hoặc không có âm thanh để phân tích hợp âm.")
        }

        coroutineContext.ensureActive()
        onProgress("Đang chỉnh chuẩn cao độ & tách phổ hợp âm...", 48)
        val analysis = ChordAudioAnalyzer.analyzePcm(
            pcm = decoded.pcm,
            sampleRate = decoded.sampleRate,
            durationMs = decoded.durationMs
        )

        coroutineContext.ensureActive()
        onProgress("Đang tạo cách đệm cơ bản & nâng cao...", 88)
        val effectiveTier = requestedTier ?: analysis.detectedVibe
        val arranged = AccompanimentStyleEngine.arrangeMeasures(
            chordSpans = analysis.measureSpans,
            timeSignature = analysis.timeSignature,
            tier = effectiveTier,
            keyRootPc = analysis.keyRootPc,
            isMinor = analysis.isMinor
        )

        val cleanTitle = decoded.fileName.substringBeforeLast('.').ifBlank { "Bài nhạc MP4/MP3" }
        val vibeName = when (analysis.detectedVibe) {
            ArrangementTier.ADVANCED_ROCK -> "Rock / Dồn dập"
            ArrangementTier.ADVANCED_BALLAD -> "Ballad"
            else -> "Pop / Groove"
        }
        val meterLabel = analysis.timeSignature.displayName
        onProgress("Hoàn tất!", 100)

        SongArrangementPlan(
            title = cleanTitle,
            sourceLabel = "${if (decoded.isVideo) "MP4 Video" else "Audio"} • $meterLabel • ${analysis.tempoBpm} BPM • $vibeName",
            mediaUriString = uri.toString(),
            isVideo = decoded.isVideo,
            estimatedKeyLabel = analysis.keyLabel,
            keyRootPc = analysis.keyRootPc,
            isMinor = analysis.isMinor,
            timeSignature = analysis.timeSignature,
            tempoBpm = analysis.tempoBpm,
            detectedVibe = analysis.detectedVibe,
            transposeSemitones = 0,
            totalDurationMs = decoded.durationMs,
            tier = effectiveTier,
            measures = arranged,
            secondBySecondChords = analysis.secondBySecondChords
        )
    }

    private suspend fun decodeUriToMonoPcm(
        uri: Uri,
        targetSampleRate: Int,
        maxDurationSec: Double
    ): MediaDecodeResult = AppMediaCodecCoordinator.withExclusiveCodec {
        val fileName = resolveDisplayName(uri)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var started = false
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var hasVideo = false
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) hasVideo = true
                if (audioTrack < 0 && mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                }
            }
            if (audioTrack < 0 || format == null) {
                throw IllegalArgumentException("Không tìm thấy luồng âm thanh trong file đã chọn.")
            }

            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
            var srcEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT

            val declaredDurationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                (format.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(0L)
            } else 0L

            codec = AppMediaCodecCoordinator.createPreferredAudioDecoder(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            started = true

            val maxOutSamples = (maxDurationSec * targetSampleRate).toInt()
            val outChunks = ArrayList<FloatArray>()
            var outCount = 0
            var srcFrameAccum = 0.0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idleCount = 0

            while (!outputDone && outCount < maxOutSamples && idleCount < 600) {
                coroutineContext.ensureActive()
                var progressed = false
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        progressed = true
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }
                when (val outIdx = codec.dequeueOutputBuffer(info, 8_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            srcEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outIdx >= 0) {
                        progressed = true
                        val buf = codec.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val ch = srcChannels.coerceAtLeast(1)
                            val ratio = srcSampleRate.toDouble() / targetSampleRate.toDouble()
                            val chunk = FloatArray((info.size / (2 * ch)) + 4)
                            var wrote = 0

                            if (srcEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                val fb = buf.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                                val frames = fb.remaining() / ch
                                var f = 0
                                while (f < frames) {
                                    if (srcFrameAccum <= 0.0) {
                                        var sum = 0f
                                        for (c in 0 until ch) sum += fb.get(f * ch + c)
                                        if (wrote < chunk.size) chunk[wrote++] = (sum / ch).coerceIn(-1f, 1f)
                                        srcFrameAccum += ratio
                                    }
                                    srcFrameAccum -= 1.0
                                    f++
                                }
                            } else {
                                val sb = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val frames = sb.remaining() / ch
                                var f = 0
                                while (f < frames) {
                                    if (srcFrameAccum <= 0.0) {
                                        var sum = 0f
                                        for (c in 0 until ch) sum += sb.get(f * ch + c) / 32768f
                                        if (wrote < chunk.size) chunk[wrote++] = (sum / ch).coerceIn(-1f, 1f)
                                        srcFrameAccum += ratio
                                    }
                                    srcFrameAccum -= 1.0
                                    f++
                                }
                            }
                            if (wrote > 0) {
                                outChunks.add(chunk.copyOf(wrote))
                                outCount += wrote
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
                if (progressed) idleCount = 0 else idleCount++
            }

            val merged = FloatArray(outCount)
            var cursor = 0
            for (c in outChunks) {
                c.copyInto(merged, cursor)
                cursor += c.size
            }
            val actualDurationMs = (outCount * 1000L / targetSampleRate).coerceAtLeast(declaredDurationMs)
            MediaDecodeResult(
                fileName = fileName,
                isVideo = hasVideo || fileName.endsWith(".mp4", ignoreCase = true) || fileName.endsWith(".mov", ignoreCase = true),
                sampleRate = targetSampleRate,
                durationMs = actualDurationMs,
                pcm = merged
            )
        } finally {
            runCatching { if (started) codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            AppMediaCodecCoordinator.markCodecReleased()
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "media_track"
    }
}
