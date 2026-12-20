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
                StudioInstrumentType.STRINGS, StudioInstrumentType.VIOLIN, StudioInstrumentType.CELLO -> 0.65
                StudioInstrumentType.ELECTRIC_PIANO -> 0.45
                StudioInstrumentType.DRUM_KIT -> 0.35
                else -> 0.25
            }
            if ((v.releasing && v.releaseSec > maxRel) || (v.instrument == StudioInstrumentType.DRUM_KIT && v.ageSec > 0.45)) {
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
        val env = when (v.instrument) {
            StudioInstrumentType.DRUM_KIT -> exp(-v.ageSec * 14.0).toFloat()
            StudioInstrumentType.ELECTRIC_PIANO -> {
                val atk = (v.ageSec / 0.008).coerceIn(0.0, 1.0)
                val dec = exp(-v.ageSec * 1.35)
                val rel = if (v.releasing) exp(-v.releaseSec * 9.0) else 1.0
                (atk * dec * rel).toFloat()
            }
            StudioInstrumentType.STRINGS, StudioInstrumentType.VIOLIN, StudioInstrumentType.CELLO -> {
                val atk = (v.ageSec / 0.16).coerceIn(0.0, 1.0)
                val rel = if (v.releasing) exp(-v.releaseSec * 3.8) else 1.0
                (atk * rel).toFloat()
            }
            StudioInstrumentType.BASS -> {
                val atk = (v.ageSec / 0.012).coerceIn(0.0, 1.0)
                val dec = exp(-v.ageSec * 2.1)
                val rel = if (v.releasing) exp(-v.releaseSec * 11.0) else 1.0
                (atk * dec * rel).toFloat()
            }
            else -> {
                val atk = (v.ageSec / 0.02).coerceIn(0.0, 1.0)
                val rel = if (v.releasing) exp(-v.releaseSec * 8.0) else 1.0
                (atk * rel).toFloat()
            }
        }
        v.envLevel = env
        if (env < 0.0005f && (v.releasing || v.instrument == StudioInstrumentType.DRUM_KIT)) return 0f

        val raw = when (v.instrument) {
            StudioInstrumentType.DRUM_KIT -> {
                when (v.midi) {
                    35, 36 -> { // Kick
                        val f = 52.0 + 115.0 * exp(-v.ageSec * 28.0)
                        v.phase += f * dt
                        sin(twopi * v.phase).toFloat() * exp(-v.ageSec * 9.0).toFloat() * 1.35f
                    }
                    38, 40 -> { // Snare
                        v.phase += 185.0 * dt
                        val body = sin(twopi * v.phase).toFloat() * exp(-v.ageSec * 18.0).toFloat() * 0.55f
                        val noise = (Random.nextFloat() * 2f - 1f) * exp(-v.ageSec * 15.0).toFloat() * 0.72f
                        body + noise
                    }
                    else -> { // Hi-hat / percussion
                        val n = (Random.nextFloat() * 2f - 1f)
                        val hp = n - v.filterState
                        v.filterState = n * 0.65f + v.filterState * 0.35f
                        hp * exp(-v.ageSec * 36.0).toFloat() * 0.62f
                    }
                }
            }
            StudioInstrumentType.ELECTRIC_PIANO -> {
                v.phase += freq * dt
                v.phase2 += freq * 2.0 * dt
                val mod = sin(twopi * v.phase2) * (1.2 * exp(-v.ageSec * 4.2))
                (sin(twopi * v.phase + mod) * 0.85 + sin(twopi * v.phase2) * 0.15).toFloat()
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
                val breath = (Random.nextFloat() * 2f - 1f) * 0.05f
                pure * 0.85f + breath
            }
            StudioInstrumentType.STRINGS, StudioInstrumentType.VIOLIN, StudioInstrumentType.CELLO -> {
                val detune = if (v.instrument == StudioInstrumentType.STRINGS) 1.006 else 1.0025
                v.phase = (v.phase + freq * dt) % 1.0
                v.phase2 = (v.phase2 + freq * detune * dt) % 1.0
                val saw = ((v.phase * 2.0 - 1.0) + (v.phase2 * 2.0 - 1.0)) * 0.42
                v.filterState += ((saw.toFloat()) - v.filterState) * (if (v.instrument == StudioInstrumentType.CELLO) 0.12f else 0.22f)
                v.filterState
            }
            StudioInstrumentType.BASS -> {
                v.phase = (v.phase + freq * dt) % 1.0
                val sub = sin(twopi * v.phase).toFloat() * 0.72f
                val tri = (1f - 4f * abs(v.phase.toFloat() - 0.5f)) * 0.28f
                sub + tri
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
