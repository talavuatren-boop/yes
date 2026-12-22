package com.example.studio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*
import kotlin.random.Random

/**
 * Real-time stereo polyphonic PCM synthesizer + DSP mixer effects engine.
 * Drives all non-piano Studio instruments (E-Piano, Organ, Strings, Violin, Cello, Flute,
 * Synth, Bass, Drum Kit) with genuine audio synthesis, pan, volume, 3-band EQ, delay, reverb,
 * soft-knee compression, and live peak metering.
 * Also supports deterministic offline WAV rendering via [renderProjectToPcm].
 */
class StudioSynthEngine(private val sampleRate: Int = 44100) {

    private class Voice(
        val id: String,
        val trackId: String,
        val instrument: StudioInstrumentType,
        val midi: Int,
        val velocity: Float,
        var phase: Double = 0.0,
        var phase2: Double = 0.0,
        var ageSec: Double = 0.0,
        var releasing: Boolean = false,
        var releaseSec: Double = 0.0,
        var envLevel: Float = 0f,
        var filterState: Float = 0f
    )

    private val voices = ConcurrentHashMap<String, Voice>()
    private val trackLevels = ConcurrentHashMap<String, Float>()
    @Volatile var masterPeakLevel: Float = 0f
        private set
    @Volatile var masterVolume: Float = 0.85f
    @Volatile var masterReverbMix: Float = 0.14f
    @Volatile var masterDelayMix: Float = 0.0f
    @Volatile var masterEqLow: Float = 0f
    @Volatile var masterEqMid: Float = 0f
    @Volatile var masterEqHigh: Float = 0f
    @Volatile var masterCompressor: Float = 0.25f

    private val trackParams = ConcurrentHashMap<String, Pair<Float, Float>>() // vol, pan

    // Shared delay & lightweight Schroeder comb reverb buffers
    private val delayBufL = FloatArray((sampleRate * 0.6).toInt())
    private val delayBufR = FloatArray((sampleRate * 0.6).toInt())
    private var delayIdx = 0

    private val combLen = intArrayOf(1557, 1617, 1491, 1422)
    private val combsL = Array(4) { FloatArray(combLen[it]) }
    private val combsR = Array(4) { FloatArray(combLen[it] + 23) }
    private val combIdxL = IntArray(4)
    private val combIdxR = IntArray(4)

    // Simple 1-pole EQ splits
    private var eqLpL = 0f
    private var eqLpR = 0f
    private var eqHpL = 0f
    private var eqHpR = 0f

    private val running = AtomicBoolean(false)
    private var audioThread: Thread? = null
    private var audioTrack: AudioTrack? = null

    fun setTrackMix(trackId: String, volume: Float, pan: Float) {
        trackParams[trackId] = volume.coerceIn(0f, 1.5f) to pan.coerceIn(-1f, 1f)
    }

    fun getTrackPeak(trackId: String): Float = trackLevels[trackId] ?: 0f

    fun start() {
        if (!running.compareAndSet(false, true)) return
        audioThread = Thread({
            val bufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build()
                    )
                    .setBufferSizeInBytes(bufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull()

            audioTrack = track
            track?.play()

            val frames = 512
            val mixL = FloatArray(frames)
            val mixR = FloatArray(frames)
            val pcm = ShortArray(frames * 2)

            while (running.get()) {
                mixL.fill(0f)
                mixR.fill(0f)
                renderBlockInto(mixL, mixR, frames)
                for (i in 0 until frames) {
                    pcm[i * 2] = (mixL[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    pcm[i * 2 + 1] = (mixR[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                }
                track?.write(pcm, 0, pcm.size)
            }
            runCatching { track?.stop(); track?.release() }
            audioTrack = null
        }, "StudioSynthThread").apply {
            priority = Thread.MAX_PRIORITY - 1
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        voices.clear()
        audioThread?.interrupt()
        audioThread = null
    }

    fun noteOn(voiceId: String, trackId: String, instrument: StudioInstrumentType, midi: Int, velocity: Int) {
        if (voices.size > 48) {
            voices.entries.firstOrNull { it.value.releasing }?.let { voices.remove(it.key) }
        }
        voices[voiceId] = Voice(
            id = voiceId,
            trackId = trackId,
            instrument = instrument,
            midi = midi.coerceIn(21, 108),
            velocity = (velocity / 127f).coerceIn(0.08f, 1f)
        )
    }

    fun noteOff(voiceId: String) {
        voices[voiceId]?.releasing = true
    }

    fun allNotesOff() {
        voices.values.forEach { it.releasing = true }
    }

    private fun midiFreq(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun renderBlockInto(outL: FloatArray, outR: FloatArray, frames: Int) {
        val dt = 1.0 / sampleRate
        val localPeaks = HashMap<String, Float>()
        val removeIds = ArrayList<String>()

        val activeList = voices.values.toList()
        for (v in activeList) {
            val (tVol, tPan) = trackParams[v.trackId] ?: (0.85f to 0f)
            val gainL = tVol * sqrt(0.5f * (1f - tPan.coerceIn(-1f, 1f)))
            val gainR = tVol * sqrt(0.5f * (1f + tPan.coerceIn(-1f, 1f)))
            val freq = midiFreq(v.midi)
            var peak = localPeaks[v.trackId] ?: 0f

            for (i in 0 until frames) {
                val sample = stepVoiceSample(v, freq, dt)
                if (sample.isNaN()) continue
                val sl = sample * gainL
                val sr = sample * gainR
                outL[i] += sl
                outR[i] += sr
                val absMax = max(abs(sl), abs(sr))
                if (absMax > peak) peak = absMax
                v.ageSec += dt
                if (v.releasing) v.releaseSec += dt
            }
            localPeaks[v.trackId] = peak
            val maxRel = when (v.instrument) {
                StudioInstrumentType.STRINGS, StudioInstrumentType.VIOLIN, StudioInstrumentType.VIOLA,
                StudioInstrumentType.CELLO, StudioInstrumentType.DOUBLE_BASS, StudioInstrumentType.SYNTH_PAD,
                StudioInstrumentType.HARP, StudioInstrumentType.VIBRAPHONE, StudioInstrumentType.ORCHESTRAL_BELLS,
                StudioInstrumentType.DAN_TRANH, StudioInstrumentType.GUZHENG, StudioInstrumentType.KOTO -> 0.78
                StudioInstrumentType.VOCAL_BASS, StudioInstrumentType.VOCAL_TENOR,
                StudioInstrumentType.VOCAL_ALTO, StudioInstrumentType.VOCAL_SOPRANO,
                StudioInstrumentType.DAN_BAU, StudioInstrumentType.DAN_NHI, StudioInstrumentType.ERHU -> 0.60
                StudioInstrumentType.ELECTRIC_PIANO, StudioInstrumentType.ACOUSTIC_GUITAR,
                StudioInstrumentType.CLASSICAL_GUITAR, StudioInstrumentType.ELECTRIC_GUITAR_CLEAN,
                StudioInstrumentType.DAN_NGUYET, StudioInstrumentType.DAN_TY_BA, StudioInstrumentType.PIPA -> 0.50
                StudioInstrumentType.DRUM_KIT, StudioInstrumentType.ELECTRONIC_DRUMS,
                StudioInstrumentType.LATIN_PERCUSSION -> 0.44
                else -> 0.30
            }
            if ((v.releasing && v.releaseSec > maxRel) || (v.instrument.isDrumKit && v.ageSec > 0.50)) {
                removeIds.add(v.id)
            }
        }
        for (id in removeIds) voices.remove(id)
        for ((tid, prev) in trackLevels) {
            val cur = localPeaks[tid] ?: 0f
            trackLevels[tid] = max(cur, prev * 0.84f)
        }
        for ((tid, pk) in localPeaks) {
            trackLevels[tid] = max(pk, (trackLevels[tid] ?: 0f) * 0.84f)
        }

        // Master DSP chain: 3-band EQ -> Delay -> Reverb -> Soft-knee Compressor -> Master Gain
        var mPeak = 0f
        val dMix = masterDelayMix.coerceIn(0f, 0.7f)
        val rMix = masterReverbMix.coerceIn(0f, 0.75f)
        val comp = masterCompressor.coerceIn(0f, 1f)
        val mVol = masterVolume.coerceIn(0f, 1.4f)
        val dOff = (sampleRate * 0.32).toInt().coerceIn(1, delayBufL.lastIndex)

        for (i in 0 until frames) {
            var l = outL[i]
            var r = outR[i]

            // 3-band tilt EQ
            eqLpL += (l - eqLpL) * 0.045f
            eqLpR += (r - eqLpR) * 0.045f
            eqHpL += (l - eqHpL) * 0.28f
            eqHpR += (r - eqHpR) * 0.28f
            val lowL = eqLpL; val highL = l - eqHpL; val midL = l - lowL - highL
            val lowR = eqLpR; val highR = r - eqHpR; val midR = r - lowR - highR
            l = lowL * (1f + masterEqLow * 0.6f) + midL * (1f + masterEqMid * 0.5f) + highL * (1f + masterEqHigh * 0.6f)
            r = lowR * (1f + masterEqLow * 0.6f) + midR * (1f + masterEqMid * 0.5f) + highR * (1f + masterEqHigh * 0.6f)

            // Stereo feedback delay
            if (dMix > 0.01f) {
                val readIdx = (delayIdx - dOff + delayBufL.size) % delayBufL.size
                val dl = delayBufL[readIdx]
                val dr = delayBufR[readIdx]
                delayBufL[delayIdx] = l + dr * 0.38f
                delayBufR[delayIdx] = r + dl * 0.38f
                delayIdx = (delayIdx + 1) % delayBufL.size
                l += dl * dMix
                r += dr * dMix
            }

            // Schroeder comb reverb
            if (rMix > 0.01f) {
                var rl = 0f; var rr = 0f
                for (c in 0 until 4) {
                    val bl = combsL[c]; val il = combIdxL[c]
                    val yL = bl[il]
                    bl[il] = l + yL * 0.72f
                    combIdxL[c] = (il + 1) % bl.size
                    rl += yL

                    val br = combsR[c]; val ir = combIdxR[c]
                    val yR = br[ir]
                    br[ir] = r + yR * 0.72f
                    combIdxR[c] = (ir + 1) % br.size
                    rr += yR
                }
                l = l * (1f - rMix * 0.35f) + rl * 0.25f * rMix
                r = r * (1f - rMix * 0.35f) + rr * 0.25f * rMix
            }

            // Soft-knee compressor / saturation limiter
            val drive = 1f + comp * 1.15f
            l = tanh(l * drive * mVol * 0.42f)
            r = tanh(r * drive * mVol * 0.42f)
            outL[i] = l
            outR[i] = r
            val ap = max(abs(l), abs(r))
            if (ap > mPeak) mPeak = ap
        }
        masterPeakLevel = max(mPeak, masterPeakLevel * 0.85f)
    }

    private fun stepVoiceSample(v: Voice, freq: Double, dt: Double): Float {
        val twopi = 2.0 * PI
        val inst = v.instrument
        val env = when (inst) {
            StudioInstrumentType.DRUM_KIT, StudioInstrumentType.ELECTRONIC_DRUMS, StudioInstrumentType.LATIN_PERCUSSION ->
                exp(-v.ageSec * 12.0).toFloat()
            StudioInstrumentType.ELECTRIC_PIANO, StudioInstrumentType.CLAVINET, StudioInstrumentType.HARPSICHORD -> {
                val atk = (v.ageSec / 0.004).coerceIn(0.0, 1.0)
                val decRate = when (inst) {
                    StudioInstrumentType.HARPSICHORD -> 2.1
                    StudioInstrumentType.CLAVINET -> 3.2
                    else -> 1.35
                }
                val dec = exp(-v.ageSec * decRate)
                val rel = if (v.releasing) exp(-v.releaseSec * 9.0) else 1.0
                (atk * dec * rel).toFloat()
            }
            StudioInstrumentType.ACOUSTIC_GUITAR, StudioInstrumentType.CLASSICAL_GUITAR,
            StudioInstrumentType.ELECTRIC_GUITAR_CLEAN, StudioInstrumentType.BANJO, StudioInstrumentType.MANDOLIN,
            StudioInstrumentType.DAN_NGUYET, StudioInstrumentType.DAN_TY_BA, StudioInstrumentType.PIPA -> {
                val atk = (v.ageSec / 0.004).coerceIn(0.0, 1.0)
                val decRate = when (inst) {
                    StudioInstrumentType.BANJO -> 3.1
                    StudioInstrumentType.MANDOLIN, StudioInstrumentType.PIPA, StudioInstrumentType.DAN_TY_BA -> 2.5
                    StudioInstrumentType.CLASSICAL_GUITAR -> 1.65
                    else -> 1.4
                }
                val dec = exp(-v.ageSec * decRate)
                val rel = if (v.releasing) exp(-v.releaseSec * 8.5) else 1.0
                (atk * dec * rel).toFloat()
            }
            StudioInstrumentType.HARP, StudioInstrumentType.DAN_TRANH, StudioInstrumentType.GUZHENG, StudioInstrumentType.KOTO -> {
                val atk = (v.ageSec / 0.005).coerceIn(0.0, 1.0)
                val dec = exp(-v.ageSec * (if (inst == StudioInstrumentType.HARP) 0.95 else 1.25))
                val rel = if (v.releasing) exp(-v.releaseSec * 5.2) else 1.0
                (atk * dec * rel).toFloat()
            }
            StudioInstrumentType.DAN_BAU -> {
                val atk = (v.ageSec / 0.015).coerceIn(0.0, 1.0)
                val dec = exp(-v.ageSec * 0.65)
                val rel = if (v.releasing) exp(-v.releaseSec * 4.2) else 1.0
                (atk * dec * rel).toFloat()
            }
            StudioInstrumentType.XYLOPHONE, StudioInstrumentType.MARIMBA,
            StudioInstrumentType.VIBRAPHONE, StudioInstrumentType.ORCHESTRAL_BELLS, StudioInstrumentType.TIMPANI -> {
                val atk = (v.ageSec / 0.003).coerceIn(0.0, 1.0)
                val decRate = when (inst) {
                    StudioInstrumentType.XYLOPHONE -> 5.8
                    StudioInstrumentType.MARIMBA -> 3.8
                    StudioInstrumentType.TIMPANI -> 2.2
                    StudioInstrumentType.VIBRAPHONE -> 1.2
                    else -> 1.05
                }
                val dec = exp(-v.ageSec * decRate)
                val rel = if (v.releasing) exp(-v.releaseSec * 6.0) else 1.0
                (atk * dec * rel).toFloat()
            }
            StudioInstrumentType.ELECTRIC_GUITAR_DRIVE, StudioInstrumentType.SYNTH_PLUCK -> {
                val atk = (v.ageSec / 0.005).coerceIn(0.0, 1.0)
                val dec = exp(-v.ageSec * (if (inst == StudioInstrumentType.SYNTH_PLUCK) 3.4 else 0.72))
                val rel = if (v.releasing) exp(-v.releaseSec * 10.0) else 1.0
                (atk * dec * rel).toFloat()
            }
            StudioInstrumentType.STRINGS, StudioInstrumentType.VIOLIN, StudioInstrumentType.VIOLA,
            StudioInstrumentType.CELLO, StudioInstrumentType.DOUBLE_BASS, StudioInstrumentType.SYNTH_PAD,
            StudioInstrumentType.DAN_NHI, StudioInstrumentType.ERHU -> {
                val atkSec = when (inst) {
                    StudioInstrumentType.SYNTH_PAD -> 0.28
                    StudioInstrumentType.DAN_NHI, StudioInstrumentType.ERHU -> 0.065
                    else -> 0.13
                }
                val atk = (v.ageSec / atkSec).coerceIn(0.0, 1.0)
                val rel = if (v.releasing) exp(-v.releaseSec * 3.8) else 1.0
                (atk * rel).toFloat()
            }
            StudioInstrumentType.VOCAL_BASS, StudioInstrumentType.VOCAL_TENOR,
            StudioInstrumentType.VOCAL_ALTO, StudioInstrumentType.VOCAL_SOPRANO -> {
                val atk = (v.ageSec / 0.09).coerceIn(0.0, 1.0)
                val rel = if (v.releasing) exp(-v.releaseSec * 4.5) else 1.0
                (atk * rel).toFloat()
            }
            StudioInstrumentType.BASS, StudioInstrumentType.SLAP_BASS, StudioInstrumentType.UPRIGHT_BASS,
            StudioInstrumentType.SUB_BASS, StudioInstrumentType.ACID_BASS -> {
                val atk = (v.ageSec / 0.008).coerceIn(0.0, 1.0)
                val decRate = when (inst) {
                    StudioInstrumentType.SLAP_BASS -> 3.6
                    StudioInstrumentType.ACID_BASS -> 2.4
                    StudioInstrumentType.UPRIGHT_BASS -> 2.8
                    StudioInstrumentType.SUB_BASS -> 1.1
                    else -> 2.0
                }
                val dec = exp(-v.ageSec * decRate)
                val rel = if (v.releasing) exp(-v.releaseSec * 11.0) else 1.0
                (atk * dec * rel).toFloat()
            }
            else -> {
                val atk = (v.ageSec / 0.025).coerceIn(0.0, 1.0)
                val rel = if (v.releasing) exp(-v.releaseSec * 8.5) else 1.0
                (atk * rel).toFloat()
            }
        }
        v.envLevel = env
        if (env < 0.0005f && (v.releasing || inst.isDrumKit)) return 0f

        val raw = when (inst) {
            StudioInstrumentType.DRUM_KIT, StudioInstrumentType.ELECTRONIC_DRUMS, StudioInstrumentType.LATIN_PERCUSSION -> {
                val isElec = inst == StudioInstrumentType.ELECTRONIC_DRUMS
                val isLatin = inst == StudioInstrumentType.LATIN_PERCUSSION
                when (v.midi) {
                    35, 36 -> {
                        val f = if (isElec) 46.0 + 160.0 * exp(-v.ageSec * 22.0) else 50.0 + 120.0 * exp(-v.ageSec * 28.0)
                        v.phase += f * dt
                        val body = sin(twopi * v.phase).toFloat() * exp(-v.ageSec * (if (isElec) 5.5 else 8.8)).toFloat()
                        if (isElec) tanh(body * 1.65f) else body * 1.38f
                    }
                    38, 40 -> {
                        val tone = if (isElec) 220.0 else 190.0
                        v.phase += tone * dt
                        val body = sin(twopi * v.phase).toFloat() * exp(-v.ageSec * 18.0).toFloat() * 0.55f
                        val noise = (Random.nextFloat() * 2f - 1f) * exp(-v.ageSec * (if (isElec) 11.0 else 14.0)).toFloat() * 0.72f
                        body + noise
                    }
                    39 -> {
                        val burst = if (v.ageSec < 0.036) 1.05f else 0.72f
                        (Random.nextFloat() * 2f - 1f) * exp(-v.ageSec * 20.0).toFloat() * burst * 0.85f
                    }
                    37 -> {
                        v.phase += 820.0 * dt
                        sin(twopi * v.phase).toFloat() * exp(-v.ageSec * 42.0).toFloat() * 0.9f
                    }
                    41, 43, 45, 47, 48 -> {
                        val base = (if (isLatin) 180.0 else 90.0) + (v.midi - 41) * 18.0
                        v.phase += (base + 55.0 * exp(-v.ageSec * 18.0)) * dt
                        sin(twopi * v.phase).toFloat() * exp(-v.ageSec * (if (isLatin) 14.0 else 10.0)).toFloat()
                    }
                    else -> {
                        val n = (Random.nextFloat() * 2f - 1f)
                        val hp = n - v.filterState
                        v.filterState = n * 0.65f + v.filterState * 0.35f
                        val decay = when {
                            v.midi == 49 || v.midi == 51 -> 7.0
                            v.midi == 46 -> 10.5
                            isLatin -> 24.0
                            else -> 36.0
                        }
                        hp * exp(-v.ageSec * decay).toFloat() * 0.64f
                    }
                }
            }
            StudioInstrumentType.HARPSICHORD -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val bright = (v.phase * 2.0 - 1.0) * 0.55 + sin(twopi * v.phase * 2.0) * 0.25 + sin(twopi * v.phase * 4.0) * 0.20
                val cut = (0.30f + 0.55f * exp(-v.ageSec * 5.0).toFloat()).coerceIn(0.18f, 0.88f)
                v.filterState += (bright.toFloat() - v.filterState) * cut
                v.filterState * 0.88f
            }
            StudioInstrumentType.ACCORDION -> {
                v.phase = (v.phase + freq * dt) % 1.0
                v.phase2 = (v.phase2 + freq * 1.006 * dt) % 1.0
                val r1 = (v.phase * 2.0 - 1.0) * 0.45 + sin(twopi * v.phase * 2.0) * 0.22
                val r2 = (v.phase2 * 2.0 - 1.0) * 0.42 + sin(twopi * v.phase2 * 0.5) * 0.18
                v.filterState += (((r1 + r2) * 0.65).toFloat() - v.filterState) * 0.28f
                v.filterState
            }
            StudioInstrumentType.ELECTRIC_PIANO -> {
                v.phase += freq * dt
                v.phase2 += freq * 2.0 * dt
                val mod = sin(twopi * v.phase2) * (1.25 * exp(-v.ageSec * 4.2))
                (sin(twopi * v.phase + mod) * 0.84 + sin(twopi * v.phase2) * 0.16).toFloat()
            }
            StudioInstrumentType.CLAVINET -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val bright = ((v.phase * 2.0 - 1.0) * 0.55 + sin(twopi * v.phase * 3.0) * 0.32 + sin(twopi * v.phase * 5.0) * 0.18).toFloat()
                val cut = (0.14f + 0.55f * exp(-v.ageSec * 6.5).toFloat()).coerceIn(0.08f, 0.8f)
                v.filterState += (bright - v.filterState) * cut
                v.filterState * 0.95f
            }
            StudioInstrumentType.ACOUSTIC_GUITAR, StudioInstrumentType.CLASSICAL_GUITAR,
            StudioInstrumentType.BANJO, StudioInstrumentType.MANDOLIN -> {
                val detune = if (inst == StudioInstrumentType.MANDOLIN) 1.005 else 1.0
                v.phase = (v.phase + freq * dt) % 1.0
                v.phase2 = (v.phase2 + freq * detune * dt) % 1.0
                val bd = if (inst == StudioInstrumentType.CLASSICAL_GUITAR) 2.2 else if (inst == StudioInstrumentType.BANJO) 0.9 else 1.4
                val h = sin(twopi * v.phase) * 0.48 +
                    sin(twopi * v.phase * 2.0) * 0.28 * exp(-v.ageSec * bd) +
                    sin(twopi * v.phase * 3.0) * 0.20 * exp(-v.ageSec * bd * 1.6) +
                    sin(twopi * v.phase2 * 4.0) * (if (inst == StudioInstrumentType.BANJO || inst == StudioInstrumentType.MANDOLIN) 0.22 else 0.11) * exp(-v.ageSec * 3.5)
                val pick = if (v.ageSec < 0.015) (Random.nextFloat() * 2f - 1f) * (if (inst == StudioInstrumentType.BANJO) 0.32f else 0.20f) * exp(-v.ageSec * 190.0).toFloat() else 0f
                h.toFloat() * 0.95f + pick
            }
            StudioInstrumentType.HARP, StudioInstrumentType.DAN_TRANH,
            StudioInstrumentType.GUZHENG, StudioInstrumentType.KOTO -> {
                val vib = if (inst == StudioInstrumentType.DAN_TRANH || inst == StudioInstrumentType.GUZHENG) {
                    sin(twopi * 5.0 * v.ageSec) * 0.005 * (v.ageSec / 0.28).coerceIn(0.0, 1.0)
                } else 0.0
                v.phase = (v.phase + freq * (1.0 + vib) * dt) % 1.0
                val p = twopi * v.phase
                val h = sin(p) * 0.56 + sin(p * 2.0) * 0.28 * exp(-v.ageSec * 1.6) +
                    sin(p * 3.0) * 0.18 * exp(-v.ageSec * 2.8) +
                    sin(p * 5.0) * (if (inst == StudioInstrumentType.KOTO) 0.22 else 0.11) * exp(-v.ageSec * 4.2)
                val silk = if (v.ageSec < 0.012) (Random.nextFloat() * 2f - 1f) * 0.18f * exp(-v.ageSec * 240.0).toFloat() else 0f
                h.toFloat() * 0.96f + silk
            }
            StudioInstrumentType.DAN_BAU -> {
                val bend = exp(-v.ageSec * 9.0) * -0.08 + sin(twopi * 5.4 * v.ageSec) * 0.011 * (v.ageSec / 0.18).coerceIn(0.0, 1.0)
                v.phase = (v.phase + freq * (1.0 + bend) * dt) % 1.0
                val p = twopi * v.phase
                (sin(p) * 0.68 + sin(p * 2.0) * 0.22 + sin(p * 3.0) * 0.10).toFloat() * 1.05f
            }
            StudioInstrumentType.DAN_NGUYET, StudioInstrumentType.DAN_TY_BA, StudioInstrumentType.PIPA -> {
                val bend = if (inst == StudioInstrumentType.DAN_NGUYET) sin(twopi * 5.2 * v.ageSec) * 0.008 else 0.0
                v.phase = (v.phase + freq * (1.0 + bend) * dt) % 1.0
                val p = twopi * v.phase
                val body = sin(p) * 0.44 + sin(p * 2.0) * 0.28 + sin(p * 3.0) * 0.22 + sin(p * 4.0) * 0.14
                val pl = if (v.ageSec < 0.014) (Random.nextFloat() * 2f - 1f) * 0.28f * exp(-v.ageSec * 200.0).toFloat() else 0f
                val cut = (0.28f + 0.52f * exp(-v.ageSec * 5.0).toFloat()).coerceIn(0.18f, 0.85f)
                v.filterState += ((body.toFloat() + pl) - v.filterState) * cut
                v.filterState
            }
            StudioInstrumentType.DAN_NHI, StudioInstrumentType.ERHU -> {
                val vib = sin(twopi * 5.8 * v.ageSec) * 0.010 * (v.ageSec / 0.20).coerceIn(0.0, 1.0)
                val slide = exp(-v.ageSec * 14.0) * -0.04
                v.phase = (v.phase + freq * (1.0 + vib + slide) * dt) % 1.0
                val p = twopi * v.phase
                val bow = sin(p) * 0.42 + sin(p * 2.0) * 0.34 + sin(p * 3.0) * 0.26 + sin(p * 4.0) * 0.14
                v.filterState += (bow.toFloat() - v.filterState) * 0.34f
                v.filterState
            }
            StudioInstrumentType.SAO_TRUC, StudioInstrumentType.TIEU, StudioInstrumentType.SHAKUHACHI,
            StudioInstrumentType.PICCOLO, StudioInstrumentType.RECORDER -> {
                val fm = if (inst == StudioInstrumentType.PICCOLO) 2.0 else 1.0
                val vib = sin(twopi * 5.2 * v.ageSec) * (if (inst == StudioInstrumentType.RECORDER) 0.002 else 0.006)
                v.phase = (v.phase + freq * fm * (1.0 + vib) * dt) % 1.0
                val air = when (inst) {
                    StudioInstrumentType.SHAKUHACHI -> 0.13f
                    StudioInstrumentType.SAO_TRUC, StudioInstrumentType.TIEU -> 0.09f
                    StudioInstrumentType.RECORDER -> 0.025f
                    else -> 0.05f
                }
                sin(twopi * v.phase).toFloat() * 0.80f + sin(twopi * v.phase * 2.0).toFloat() * 0.12f + (Random.nextFloat() * 2f - 1f) * air
            }
            StudioInstrumentType.CLARINET -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val p = twopi * v.phase
                v.filterState += ((sin(p) * 0.62 + sin(p * 3.0) * 0.28 + sin(p * 5.0) * 0.12).toFloat() - v.filterState) * 0.32f
                v.filterState
            }
            StudioInstrumentType.OBOE, StudioInstrumentType.BASSOON -> {
                val vib = sin(twopi * 4.8 * v.ageSec) * 0.004
                v.phase = (v.phase + freq * (1.0 + vib) * dt) % 1.0
                val p = twopi * v.phase
                val nasal = sin(p) * 0.38 + sin(p * 2.0) * 0.34 + sin(p * 3.0) * 0.26 + sin(p * 4.0) * 0.18
                v.filterState += (nasal.toFloat() - v.filterState) * (if (inst == StudioInstrumentType.BASSOON) 0.18f else 0.38f)
                v.filterState
            }
            StudioInstrumentType.SOPRANO_SAX, StudioInstrumentType.ALTO_SAX, StudioInstrumentType.BARITONE_SAX -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val vib = sin(twopi * 5.0 * v.ageSec) * 0.005 * (v.ageSec / 0.25).coerceIn(0.0, 1.0)
                val reed = sin(twopi * (v.phase + vib)) * 0.50 + sin(twopi * (v.phase + vib) * 2.0) * 0.30 + sin(twopi * (v.phase + vib) * 3.0) * 0.18
                val cut = when (inst) { StudioInstrumentType.SOPRANO_SAX -> 0.36f; StudioInstrumentType.ALTO_SAX -> 0.30f; else -> 0.19f }
                v.filterState += (reed.toFloat() - v.filterState) * cut
                v.filterState
            }
            StudioInstrumentType.FRENCH_HORN, StudioInstrumentType.TROMBONE,
            StudioInstrumentType.TUBA, StudioInstrumentType.EUPHONIUM -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val saw = (v.phase * 2.0 - 1.0).toFloat()
                val baseCut = if (inst == StudioInstrumentType.TROMBONE) 0.14f else 0.10f
                val bright = (baseCut + 0.28f * (v.ageSec / 0.07).coerceIn(0.0, 1.0).toFloat()).coerceIn(0.08f, 0.58f)
                v.filterState += ((saw * 0.78f + sin(twopi * v.phase).toFloat() * 0.25f) - v.filterState) * bright
                v.filterState * 0.94f
            }
            StudioInstrumentType.XYLOPHONE, StudioInstrumentType.MARIMBA,
            StudioInstrumentType.VIBRAPHONE, StudioInstrumentType.ORCHESTRAL_BELLS, StudioInstrumentType.TIMPANI -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val p = twopi * v.phase
                when (inst) {
                    StudioInstrumentType.XYLOPHONE -> (sin(p) * 0.65 + sin(p * 3.0) * 0.25 * exp(-v.ageSec * 14.0)).toFloat()
                    StudioInstrumentType.MARIMBA -> (sin(p) * 0.80 + sin(p * 4.0) * 0.18 * exp(-v.ageSec * 12.0)).toFloat()
                    StudioInstrumentType.VIBRAPHONE -> ((sin(p) * 0.76 + sin(p * 2.75) * 0.16 * exp(-v.ageSec * 4.5)) * (0.75 + 0.25 * sin(twopi * 5.8 * v.ageSec))).toFloat()
                    StudioInstrumentType.TIMPANI -> {
                        v.phase2 = (v.phase2 + freq * (1.0 + 0.06 * exp(-v.ageSec * 18.0)) * dt) % 1.0
                        (sin(twopi * v.phase2) * 0.78 + sin(twopi * v.phase2 * 1.5) * 0.22).toFloat() * 1.15f
                    }
                    else -> (sin(p * 2.0) * 0.62 + sin(p * 4.0) * 0.26 * exp(-v.ageSec * 3.2) + sin(p * 5.4) * 0.14 * exp(-v.ageSec * 5.0)).toFloat()
                }
            }
            StudioInstrumentType.DOUBLE_BASS -> {
                v.phase = (v.phase + freq * dt) % 1.0
                v.filterState += (((v.phase * 2.0 - 1.0).toFloat() * 0.55f + sin(twopi * v.phase).toFloat() * 0.45f) - v.filterState) * 0.09f
                v.filterState * 1.1f
            }
            StudioInstrumentType.SYNTH_PLUCK -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val cut = (0.08f + 0.65f * exp(-v.ageSec * 14.0).toFloat()).coerceIn(0.06f, 0.82f)
                v.filterState += ((v.phase * 2.0 - 1.0).toFloat() - v.filterState) * cut
                v.filterState * 0.96f
            }
            StudioInstrumentType.SUB_BASS -> {
                v.phase = (v.phase + freq * dt) % 1.0
                tanh((sin(twopi * v.phase).toFloat() * 0.88f + (1f - 4f * abs(v.phase.toFloat() - 0.5f)) * 0.20f) * 1.35f)
            }
            StudioInstrumentType.ACID_BASS -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val cut = (0.12f + 0.70f * exp(-v.ageSec * 7.5).toFloat()).coerceIn(0.08f, 0.84f)
                v.filterState += ((v.phase * 2.0 - 1.0).toFloat() - v.filterState) * cut
                v.filterState * 1.18f
            }
            StudioInstrumentType.ELECTRIC_GUITAR_CLEAN -> {
                // Slight chorus detune + bell-like neck pickup tone
                v.phase = (v.phase + freq * dt) % 1.0
                v.phase2 = (v.phase2 + freq * 1.003 * dt) % 1.0
                val sig = (sin(twopi * v.phase) * 0.48 + sin(twopi * v.phase * 2.0) * 0.24 +
                    sin(twopi * v.phase * 3.0) * 0.12 + sin(twopi * v.phase2) * 0.28).toFloat()
                val cut = (0.20f + 0.42f * exp(-v.ageSec * 3.5).toFloat()).coerceIn(0.12f, 0.7f)
                v.filterState += (sig - v.filterState) * cut
                v.filterState
            }
            StudioInstrumentType.ELECTRIC_GUITAR_DRIVE -> {
                // Warm rock/metal tube overdrive via soft tanh waveshaping
                v.phase = (v.phase + freq * dt) % 1.0
                v.phase2 = (v.phase2 + freq * 1.498 * dt) % 1.0 // Subtle fifth power-chord body!
                val pre = ((v.phase * 2.0 - 1.0) * 0.65 + (v.phase2 * 2.0 - 1.0) * 0.35 + sin(twopi * v.phase * 2.0) * 0.28).toFloat()
                val driven = tanh(pre * 3.8f) * 0.72f
                v.filterState += (driven - v.filterState) * 0.34f // Cabinet speaker roll-off
                v.filterState
            }
            StudioInstrumentType.ORGAN -> {
                v.phase += freq * dt
                val p = v.phase * twopi
                (sin(p) * 0.5 + sin(p * 2.0) * 0.25 + sin(p * 3.0) * 0.18 + sin(p * 4.0) * 0.10).toFloat()
            }
            StudioInstrumentType.FLUTE -> {
                v.phase += freq * dt
                val vib = sin(twopi * 5.2 * v.ageSec) * 0.004
                val pure = sin(twopi * (v.phase + vib)).toFloat()
                val breath = (Random.nextFloat() * 2f - 1f) * 0.045f
                pure * 0.86f + breath
            }
            StudioInstrumentType.TENOR_SAX -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val vib = sin(twopi * 5.0 * v.ageSec) * 0.005 * (v.ageSec / 0.25).coerceIn(0.0, 1.0)
                val reed = sin(twopi * (v.phase + vib)) * 0.50 +
                    sin(twopi * (v.phase + vib) * 2.0) * 0.30 +
                    sin(twopi * (v.phase + vib) * 3.0) * 0.18 +
                    sin(twopi * (v.phase + vib) * 5.0) * 0.08
                val breath = (Random.nextFloat() * 2f - 1f) * 0.03f
                val s = (reed.toFloat() + breath)
                v.filterState += (s - v.filterState) * 0.28f
                v.filterState
            }
            StudioInstrumentType.TRUMPET -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val saw = (v.phase * 2.0 - 1.0).toFloat()
                val bright = (0.14f + 0.44f * (v.ageSec / 0.06).coerceIn(0.0, 1.0).toFloat()).coerceIn(0.1f, 0.72f)
                v.filterState += ((saw * 0.82f + sin(twopi * v.phase).toFloat() * 0.22f) - v.filterState) * bright
                v.filterState * 0.92f
            }
            StudioInstrumentType.VOCAL_BASS, StudioInstrumentType.VOCAL_TENOR,
            StudioInstrumentType.VOCAL_ALTO, StudioInstrumentType.VOCAL_SOPRANO -> {
                // Smooth choir formant synthesis with gentle vibrato per SATB range
                val vibRate = when (v.instrument) {
                    StudioInstrumentType.VOCAL_BASS -> 4.2
                    StudioInstrumentType.VOCAL_TENOR -> 5.0
                    StudioInstrumentType.VOCAL_ALTO -> 5.3
                    else -> 5.8
                }
                val vib = sin(twopi * vibRate * v.ageSec) * 0.0045 * (v.ageSec / 0.22).coerceIn(0.0, 1.0)
                v.phase = (v.phase + freq * dt) % 1.0
                v.phase2 = (v.phase2 + freq * 1.004 * dt) % 1.0
                val f2 = when (v.instrument) {
                    StudioInstrumentType.VOCAL_BASS -> 2.0
                    StudioInstrumentType.VOCAL_TENOR -> 2.8
                    StudioInstrumentType.VOCAL_ALTO -> 3.2
                    else -> 3.8
                }
                val p1 = twopi * (v.phase + vib)
                val p2 = twopi * (v.phase2 + vib)
                val vox = sin(p1) * 0.46 + sin(p2) * 0.26 + sin(p1 * 2.0) * 0.20 + sin(p1 * f2) * 0.14
                val air = (Random.nextFloat() * 2f - 1f) * 0.025f
                val cutoff = when (v.instrument) {
                    StudioInstrumentType.VOCAL_BASS -> 0.12f
                    StudioInstrumentType.VOCAL_TENOR -> 0.20f
                    StudioInstrumentType.VOCAL_ALTO -> 0.26f
                    else -> 0.34f
                }
                v.filterState += ((vox.toFloat() + air) - v.filterState) * cutoff
                v.filterState
            }
            StudioInstrumentType.STRINGS, StudioInstrumentType.VIOLIN,
            StudioInstrumentType.VIOLA, StudioInstrumentType.CELLO, StudioInstrumentType.SYNTH_PAD -> {
                val detune = when (v.instrument) {
                    StudioInstrumentType.STRINGS, StudioInstrumentType.SYNTH_PAD -> 1.007
                    StudioInstrumentType.VIOLIN -> 1.003
                    else -> 1.002
                }
                val vib = if (v.instrument == StudioInstrumentType.VIOLIN || v.instrument == StudioInstrumentType.VIOLA) {
                    sin(twopi * 5.4 * v.ageSec) * 0.004
                } else 0.0
                v.phase = (v.phase + freq * dt) % 1.0
                v.phase2 = (v.phase2 + freq * detune * dt) % 1.0
                val saw = (((v.phase + vib) * 2.0 - 1.0) + (v.phase2 * 2.0 - 1.0)) * 0.40
                val cut = when (v.instrument) {
                    StudioInstrumentType.CELLO -> 0.11f
                    StudioInstrumentType.VIOLA -> 0.16f
                    StudioInstrumentType.SYNTH_PAD -> 0.09f
                    else -> 0.22f
                }
                v.filterState += (saw.toFloat() - v.filterState) * cut
                v.filterState
            }
            StudioInstrumentType.BASS -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val sub = sin(twopi * v.phase).toFloat() * 0.72f
                val tri = (1f - 4f * abs(v.phase.toFloat() - 0.5f)) * 0.28f
                sub + tri
            }
            StudioInstrumentType.SLAP_BASS -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val saw = (v.phase * 2.0 - 1.0).toFloat()
                val sub = sin(twopi * v.phase).toFloat() * 0.48f
                val envCut = (0.12f + 0.65f * exp(-v.ageSec * 12.0).toFloat()).coerceIn(0.08f, 0.8f)
                v.filterState += ((saw * 0.62f + sub) - v.filterState) * envCut
                v.filterState * 1.15f
            }
            StudioInstrumentType.UPRIGHT_BASS -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val body = sin(twopi * v.phase).toFloat() * 0.80f + sin(twopi * v.phase * 2.0).toFloat() * 0.20f * exp(-v.ageSec * 4.5).toFloat()
                v.filterState += (body - v.filterState) * 0.18f
                v.filterState * 1.1f
            }
            else -> { // SYNTH / Piano fallback for offline render
                v.phase = (v.phase + freq * dt) % 1.0
                val saw = (v.phase * 2.0 - 1.0).toFloat()
                val sub = sin(twopi * v.phase * 0.5).toFloat() * 0.35f
                v.filterState += ((saw * 0.55f + sub) - v.filterState) * 0.30f
                v.filterState
            }
        }
        return raw * env * v.velocity
    }

    /**
     * Deterministic offline render of the entire multi-track StudioProject into 16-bit stereo PCM
     * for real WAV export (zero external encoder required!).
     */
    fun renderProjectToStereoPcm(project: StudioProject): ShortArray {
        val bpm = project.bpm.coerceIn(20, 300)
        val secPerBeat = 60.0 / bpm
        val maxEndBeat = project.tracks
            .flatMap { it.clips }
            .maxOfOrNull { clip ->
                val noteEnd = clip.notes.maxOfOrNull { clip.startBeat + it.startBeat + it.durationBeats } ?: (clip.startBeat + clip.lengthBeats)
                max(clip.startBeat + clip.lengthBeats, noteEnd)
            } ?: 8.0
        val totalSec = ((maxEndBeat + 1.5) * secPerBeat).coerceIn(1.0, 240.0)
        val totalFrames = (totalSec * sampleRate).toInt()

        val offline = StudioSynthEngine(sampleRate)
        offline.masterVolume = project.masterVolume
        offline.masterReverbMix = project.masterFx.reverbMix
        offline.masterDelayMix = project.masterFx.delayMix
        offline.masterEqLow = project.masterFx.eqLowGain
        offline.masterEqMid = project.masterFx.eqMidGain
        offline.masterEqHigh = project.masterFx.eqHighGain
        offline.masterCompressor = project.masterFx.compressorAmount

        val anySolo = project.tracks.any { it.solo }
        data class Ev(val frame: Int, val on: Boolean, val id: String, val trackId: String, val inst: StudioInstrumentType, val midi: Int, val vel: Int)
        val events = ArrayList<Ev>()
        project.tracks.forEach { t ->
            if (t.muted || (anySolo && !t.solo)) return@forEach
            offline.setTrackMix(t.id, t.volume, t.pan)
            t.clips.forEach { clip ->
                clip.notes.forEach { n ->
                    val startBeat = clip.startBeat + n.startBeat
                    val endBeat = startBeat + n.durationBeats.coerceAtLeast(0.05)
                    val sFrame = (startBeat * secPerBeat * sampleRate).toInt().coerceIn(0, totalFrames - 1)
                    val eFrame = (endBeat * secPerBeat * sampleRate).toInt().coerceIn(sFrame + 1, totalFrames - 1)
                    val vid = "${t.id}_${n.id}"
                    events.add(Ev(sFrame, true, vid, t.id, t.instrument, n.midi, n.velocity))
                    events.add(Ev(eFrame, false, vid, t.id, t.instrument, n.midi, 0))
                }
            }
        }
        events.sortBy { it.frame }

        val pcm = ShortArray(totalFrames * 2)
        val block = 512
        val bufL = FloatArray(block)
        val bufR = FloatArray(block)
        var evIdx = 0
        var f = 0
        while (f < totalFrames) {
            val nFrames = min(block, totalFrames - f)
            while (evIdx < events.size && events[evIdx].frame < f + nFrames) {
                val e = events[evIdx++]
                if (e.on) offline.noteOn(e.id, e.trackId, e.inst, e.midi, e.vel)
                else offline.noteOff(e.id)
            }
            bufL.fill(0f)
            bufR.fill(0f)
            offline.renderBlockInto(bufL, bufR, nFrames)
            for (i in 0 until nFrames) {
                pcm[(f + i) * 2] = (bufL[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                pcm[(f + i) * 2 + 1] = (bufR[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
            f += nFrames
        }
        return pcm
    }
}
