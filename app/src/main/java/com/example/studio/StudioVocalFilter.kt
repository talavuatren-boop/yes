package com.example.studio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-device DSP vocal filter modes for Mid/Side vocal isolation/karaoke
 * and SATB frequency-range extraction.
 *
 * Note: This uses deterministic real-time DSP (Mid/Side matrixing + cascaded
 * 2nd-order Butterworth biquad filters), NOT cloud AI neural stem separation.
 */
enum class VocalFilterMode(
    val displayName: String,
    val shortLabel: String,
    val freqSummary: String,
    val lowCutHz: Double,
    val highCutHz: Double
) {
    ISOLATE_VOICE(
        displayName = "Isolate Voice (Mid Focus)",
        shortLabel = "Isolate",
        freqSummary = "Center + 180–4200 Hz",
        lowCutHz = 180.0,
        highCutHz = 4200.0
    ),
    KARAOKE_REMOVE_VOICE(
        displayName = "Remove Voice (Karaoke Side)",
        shortLabel = "Karaoke",
        freqSummary = "Sides + Sub Bass <160 Hz",
        lowCutHz = 0.0,
        highCutHz = 160.0
    ),
    BASS_RANGE(
        displayName = "Bass Voice Filter",
        shortLabel = "Bass",
        freqSummary = "70–330 Hz",
        lowCutHz = 70.0,
        highCutHz = 330.0
    ),
    TENOR_RANGE(
        displayName = "Tenor Voice Filter",
        shortLabel = "Tenor",
        freqSummary = "130–520 Hz",
        lowCutHz = 130.0,
        highCutHz = 520.0
    ),
    ALTO_RANGE(
        displayName = "Alto Voice Filter",
        shortLabel = "Alto",
        freqSummary = "175–780 Hz",
        lowCutHz = 175.0,
        highCutHz = 780.0
    ),
    SOPRANO_RANGE(
        displayName = "Soprano Voice Filter",
        shortLabel = "Soprano",
        freqSummary = "260–1400 Hz",
        lowCutHz = 260.0,
        highCutHz = 1400.0
    )
}

/**
 * Standard SATB choir vocal ranges aligned with MIDI pitches for the playable
 * Studio range-guide piano and 4-part harmony generator.
 */
enum class VocalPartRange(
    val displayName: String,
    val shortName: String,
    val minMidi: Int,
    val maxMidi: Int,
    val rangeText: String,
    val colorArgb: Long,
    val instrument: StudioInstrumentType
) {
    BASS("Bass", "B", 40, 64, "E2 – E4", 0xFF6BA6FFL, StudioInstrumentType.VOCAL_BASS),
    TENOR("Tenor", "T", 48, 72, "C3 – C5", 0xFF56D89BL, StudioInstrumentType.VOCAL_TENOR),
    ALTO("Alto", "A", 53, 77, "F3 – F5", 0xFFF2B84BL, StudioInstrumentType.VOCAL_ALTO),
    SOPRANO("Soprano", "S", 60, 84, "C4 – C6", 0xFFEF6C6CL, StudioInstrumentType.VOCAL_SOPRANO);

    fun contains(midi: Int): Boolean = midi in minMidi..maxMidi
}

/**
 * Voice-led 4-chord progressions used by the 1-tap Piano + SATB track builder.
 * Each chord stores [bassMidi, tenorMidi, altoMidi, sopranoMidi].
 */
enum class SatbProgression(
    val label: String,
    val chordLabels: List<String>,
    val voicings: List<IntArray>
) {
    POP_C(
        label = "C – Am – F – G",
        chordLabels = listOf("C", "Am", "F", "G"),
        voicings = listOf(
            intArrayOf(48, 55, 64, 72), // C major
            intArrayOf(45, 57, 64, 69), // A minor
            intArrayOf(41, 57, 65, 69), // F major
            intArrayOf(43, 55, 62, 71)  // G major
        )
    ),
    CLASSIC_G(
        label = "G – Em – C – D",
        chordLabels = listOf("G", "Em", "C", "D"),
        voicings = listOf(
            intArrayOf(43, 55, 62, 71), // G
            intArrayOf(40, 55, 64, 71), // Em
            intArrayOf(48, 55, 64, 72), // C
            intArrayOf(50, 57, 62, 69)  // D
        )
    ),
    BALLAD_F(
        label = "F – Dm – Bb – C",
        chordLabels = listOf("F", "Dm", "Bb", "C"),
        voicings = listOf(
            intArrayOf(41, 57, 65, 72), // F
            intArrayOf(50, 57, 62, 69), // Dm
            intArrayOf(46, 58, 62, 70), // Bb
            intArrayOf(48, 55, 64, 72)  // C
        )
    ),
    EPIC_AM(
        label = "Am – F – C – G",
        chordLabels = listOf("Am", "F", "C", "G"),
        voicings = listOf(
            intArrayOf(45, 57, 64, 72), // Am
            intArrayOf(41, 57, 65, 69), // F
            intArrayOf(48, 55, 64, 72), // C
            intArrayOf(43, 55, 62, 71)  // G
        )
    )
}

data class DecodedWav(
    val stereoPcm: ShortArray,
    val sampleRate: Int,
    val originalChannels: Int
)

/**
 * Generates 5 ready-to-play tracks (Grand Piano + Bass, Tenor, Alto, Soprano)
 * with strictly voice-led SATB notes inside every vocal part's range.
 */
fun buildSatbTracksForProgression(
    progression: SatbProgression,
    bars: Int = 4,
    startBeat: Double = 0.0
): List<StudioTrack> {
    val safeBars = bars.coerceIn(1, 16)
    val beatsPerChord = 4.0
    val totalLength = safeBars * beatsPerChord

    val pianoNotes = ArrayList<StudioMidiNote>()
    val bassNotes = ArrayList<StudioMidiNote>()
    val tenorNotes = ArrayList<StudioMidiNote>()
    val altoNotes = ArrayList<StudioMidiNote>()
    val sopranoNotes = ArrayList<StudioMidiNote>()

    for (bar in 0 until safeBars) {
        val v = progression.voicings[bar % progression.voicings.size]
        val beat = bar * beatsPerChord
        val bass = v[0].coerceIn(VocalPartRange.BASS.minMidi, VocalPartRange.BASS.maxMidi)
        val tenor = v[1].coerceIn(VocalPartRange.TENOR.minMidi, VocalPartRange.TENOR.maxMidi)
        val alto = v[2].coerceIn(VocalPartRange.ALTO.minMidi, VocalPartRange.ALTO.maxMidi)
        val soprano = v[3].coerceIn(VocalPartRange.SOPRANO.minMidi, VocalPartRange.SOPRANO.maxMidi)

        // Piano plays full sustained LH/RH voicing plus gentle beat-3 re-attack
        pianoNotes.add(StudioMidiNote(midi = bass, startBeat = beat, durationBeats = 3.8, velocity = 86))
        pianoNotes.add(StudioMidiNote(midi = tenor, startBeat = beat, durationBeats = 1.9, velocity = 78))
        pianoNotes.add(StudioMidiNote(midi = alto, startBeat = beat, durationBeats = 1.9, velocity = 80))
        pianoNotes.add(StudioMidiNote(midi = soprano, startBeat = beat, durationBeats = 1.9, velocity = 84))
        pianoNotes.add(StudioMidiNote(midi = tenor, startBeat = beat + 2.0, durationBeats = 1.8, velocity = 72))
        pianoNotes.add(StudioMidiNote(midi = alto, startBeat = beat + 2.0, durationBeats = 1.8, velocity = 74))
        pianoNotes.add(StudioMidiNote(midi = soprano, startBeat = beat + 2.0, durationBeats = 1.8, velocity = 78))

        bassNotes.add(StudioMidiNote(midi = bass, startBeat = beat, durationBeats = 3.7, velocity = 90))
        tenorNotes.add(StudioMidiNote(midi = tenor, startBeat = beat, durationBeats = 3.7, velocity = 86))
        altoNotes.add(StudioMidiNote(midi = alto, startBeat = beat, durationBeats = 3.7, velocity = 84))
        sopranoNotes.add(StudioMidiNote(midi = soprano, startBeat = beat, durationBeats = 3.7, velocity = 88))
    }

    return listOf(
        StudioTrack(
            name = "Piano Backing",
            instrument = StudioInstrumentType.ACOUSTIC_GRAND,
            colorArgb = StudioTrackColors.palette[0],
            volume = 0.80f,
            clips = listOf(StudioClip(name = "${progression.label} Piano", startBeat = startBeat, lengthBeats = totalLength, notes = pianoNotes))
        ),
        StudioTrack(
            name = "Soprano Vox",
            instrument = VocalPartRange.SOPRANO.instrument,
            colorArgb = VocalPartRange.SOPRANO.colorArgb,
            volume = 0.76f,
            pan = -0.25f,
            fx = StudioFxState(reverbMix = 0.34f),
            clips = listOf(StudioClip(name = "Soprano (${VocalPartRange.SOPRANO.rangeText})", startBeat = startBeat, lengthBeats = totalLength, notes = sopranoNotes))
        ),
        StudioTrack(
            name = "Alto Vox",
            instrument = VocalPartRange.ALTO.instrument,
            colorArgb = VocalPartRange.ALTO.colorArgb,
            volume = 0.74f,
            pan = 0.25f,
            fx = StudioFxState(reverbMix = 0.34f),
            clips = listOf(StudioClip(name = "Alto (${VocalPartRange.ALTO.rangeText})", startBeat = startBeat, lengthBeats = totalLength, notes = altoNotes))
        ),
        StudioTrack(
            name = "Tenor Vox",
            instrument = VocalPartRange.TENOR.instrument,
            colorArgb = VocalPartRange.TENOR.colorArgb,
            volume = 0.76f,
            pan = -0.15f,
            fx = StudioFxState(reverbMix = 0.30f),
            clips = listOf(StudioClip(name = "Tenor (${VocalPartRange.TENOR.rangeText})", startBeat = startBeat, lengthBeats = totalLength, notes = tenorNotes))
        ),
        StudioTrack(
            name = "Bass Vox",
            instrument = VocalPartRange.BASS.instrument,
            colorArgb = VocalPartRange.BASS.colorArgb,
            volume = 0.80f,
            pan = 0.15f,
            fx = StudioFxState(reverbMix = 0.26f),
            clips = listOf(StudioClip(name = "Bass (${VocalPartRange.BASS.rangeText})", startBeat = startBeat, lengthBeats = totalLength, notes = bassNotes))
        )
    )
}

/**
 * Pure-Kotlin Mid/Side & 2nd-order Biquad DSP processor for interleaved stereo 16-bit PCM.
 */
object StudioVocalFilter {

    private class Biquad {
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var z1 = 0.0
        private var z2 = 0.0

        fun configureLowpass(sampleRate: Int, cutoffHz: Double, q: Double = 0.7071) {
            val w0 = 2.0 * PI * cutoffHz.coerceIn(20.0, sampleRate * 0.45) / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = ((1.0 - cosW0) * 0.5) / a0
            b1 = (1.0 - cosW0) / a0
            b2 = ((1.0 - cosW0) * 0.5) / a0
            a1 = (-2.0 * cosW0) / a0
            a2 = (1.0 - alpha) / a0
        }

        fun configureHighpass(sampleRate: Int, cutoffHz: Double, q: Double = 0.7071) {
            val w0 = 2.0 * PI * cutoffHz.coerceIn(20.0, sampleRate * 0.45) / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = ((1.0 + cosW0) * 0.5) / a0
            b1 = -(1.0 + cosW0) / a0
            b2 = ((1.0 + cosW0) * 0.5) / a0
            a1 = (-2.0 * cosW0) / a0
            a2 = (1.0 - alpha) / a0
        }

        fun process(input: Double): Double {
            val out = b0 * input + z1
            z1 = b1 * input - a1 * out + z2
            z2 = b2 * input - a2 * out
            return out
        }
    }

    fun applyVocalFilter(
        stereoPcm: ShortArray,
        sampleRate: Int,
        mode: VocalFilterMode,
        strength: Float = 0.9f
    ): ShortArray {
        val frames = stereoPcm.size / 2
        if (frames == 0 || sampleRate <= 0) return ShortArray(0)
        val mix = strength.coerceIn(0f, 1f).toDouble()
        val out = ShortArray(frames * 2)

        when (mode) {
            VocalFilterMode.ISOLATE_VOICE -> {
                val hp1 = Biquad().apply { configureHighpass(sampleRate, mode.lowCutHz) }
                val hp2 = Biquad().apply { configureHighpass(sampleRate, mode.lowCutHz) }
                val lp1 = Biquad().apply { configureLowpass(sampleRate, mode.highCutHz) }
                val lp2 = Biquad().apply { configureLowpass(sampleRate, mode.highCutHz) }

                for (i in 0 until frames) {
                    val l = stereoPcm[i * 2] / 32768.0
                    val r = stereoPcm[i * 2 + 1] / 32768.0
                    val mid = (l + r) * 0.5
                    val filtered = lp2.process(lp1.process(hp2.process(hp1.process(mid))))
                    val outL = filtered * mix + l * (1.0 - mix)
                    val outR = filtered * mix + r * (1.0 - mix)
                    out[i * 2] = clampToShort(outL)
                    out[i * 2 + 1] = clampToShort(outR)
                }
            }

            VocalFilterMode.KARAOKE_REMOVE_VOICE -> {
                // Keep sub-bass center energy below 160 Hz while canceling center-panned lead vocals above 160 Hz
                val bassLpL = Biquad().apply { configureLowpass(sampleRate, 160.0) }
                val bassLpR = Biquad().apply { configureLowpass(sampleRate, 160.0) }
                for (i in 0 until frames) {
                    val l = stereoPcm[i * 2] / 32768.0
                    val r = stereoPcm[i * 2 + 1] / 32768.0
                    val side = (l - r) * 0.7071
                    val lowL = bassLpL.process(l)
                    val lowR = bassLpR.process(r)
                    val karaokeL = side + lowL * 0.85
                    val karaokeR = -side + lowR * 0.85
                    out[i * 2] = clampToShort(karaokeL * mix + l * (1.0 - mix))
                    out[i * 2 + 1] = clampToShort(karaokeR * mix + r * (1.0 - mix))
                }
            }

            VocalFilterMode.BASS_RANGE,
            VocalFilterMode.TENOR_RANGE,
            VocalFilterMode.ALTO_RANGE,
            VocalFilterMode.SOPRANO_RANGE -> {
                // Cascaded 24 dB/oct bandpass per channel for clean vocal-part isolation
                val hpL1 = Biquad().apply { configureHighpass(sampleRate, mode.lowCutHz, 0.7071) }
                val hpL2 = Biquad().apply { configureHighpass(sampleRate, mode.lowCutHz, 0.7071) }
                val lpL1 = Biquad().apply { configureLowpass(sampleRate, mode.highCutHz, 0.7071) }
                val lpL2 = Biquad().apply { configureLowpass(sampleRate, mode.highCutHz, 0.7071) }
                val hpR1 = Biquad().apply { configureHighpass(sampleRate, mode.lowCutHz, 0.7071) }
                val hpR2 = Biquad().apply { configureHighpass(sampleRate, mode.lowCutHz, 0.7071) }
                val lpR1 = Biquad().apply { configureLowpass(sampleRate, mode.highCutHz, 0.7071) }
                val lpR2 = Biquad().apply { configureLowpass(sampleRate, mode.highCutHz, 0.7071) }

                val gain = if (mode == VocalFilterMode.BASS_RANGE) 1.15 else 1.25
                for (i in 0 until frames) {
                    val l = stereoPcm[i * 2] / 32768.0
                    val r = stereoPcm[i * 2 + 1] / 32768.0
                    val fL = lpL2.process(lpL1.process(hpL2.process(hpL1.process(l)))) * gain
                    val fR = lpR2.process(lpR1.process(hpR2.process(hpR1.process(r)))) * gain
                    out[i * 2] = clampToShort(fL * mix + l * (1.0 - mix))
                    out[i * 2 + 1] = clampToShort(fR * mix + r * (1.0 - mix))
                }
            }
        }
        return out
    }

    /**
     * Safely decodes a standard 16-bit PCM WAV (mono or stereo) into interleaved stereo PCM.
     * Validates chunk bounds strictly and skips metadata chunks (LIST, JUNK, INFO, etc.).
     */
    fun decodeWavToStereoPcm(bytes: ByteArray): DecodedWav? {
        if (bytes.size < 44) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (readFourCc(bytes, 0) != "RIFF" || readFourCc(bytes, 8) != "WAVE") return null

        var offset = 12
        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val chunkId = readFourCc(bytes, offset)
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 0) return null
            val payloadStart = offset + 8
            if (payloadStart > bytes.size) return null

            when (chunkId) {
                "fmt " -> {
                    if (chunkSize < 16 || payloadStart + 16 > bytes.size) return null
                    audioFormat = buf.getShort(payloadStart).toInt() and 0xFFFF
                    channels = buf.getShort(payloadStart + 2).toInt() and 0xFFFF
                    sampleRate = buf.getInt(payloadStart + 4)
                    bitsPerSample = buf.getShort(payloadStart + 14).toInt() and 0xFFFF
                }
                "data" -> {
                    dataOffset = payloadStart
                    dataSize = chunkSize.coerceAtMost(bytes.size - payloadStart)
                    break
                }
            }
            val padded = if (chunkSize % 2 == 1) chunkSize + 1 else chunkSize
            val next = payloadStart.toLong() + padded.toLong()
            if (next <= offset || next > Int.MAX_VALUE) break
            offset = next.toInt()
        }

        if (audioFormat != 1 || bitsPerSample != 16 || (channels != 1 && channels != 2)) return null
        if (sampleRate !in 8000..192000 || dataOffset < 0 || dataSize <= 0) return null

        // Cap decoded buffer at 24 MB (~2.3 min stereo @ 44.1 kHz) to keep on-device memory safe
        val safeDataSize = dataSize.coerceAtMost(24 * 1024 * 1024)
        val bytesPerFrame = channels * 2
        val frames = safeDataSize / bytesPerFrame
        val stereo = ShortArray(frames * 2)

        for (i in 0 until frames) {
            val framePos = dataOffset + i * bytesPerFrame
            if (channels == 1) {
                val s = buf.getShort(framePos)
                stereo[i * 2] = s
                stereo[i * 2 + 1] = s
            } else {
                stereo[i * 2] = buf.getShort(framePos)
                stereo[i * 2 + 1] = buf.getShort(framePos + 2)
            }
        }
        return DecodedWav(stereo, sampleRate, channels)
    }

    fun encodeStereoPcmToWav(pcm: ShortArray, sampleRate: Int): ByteArray {
        val dataSize = pcm.size * 2
        val byteRate = sampleRate * 2 * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(2) // stereo
            putInt(sampleRate)
            putInt(byteRate)
            putShort(4)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()
        out.write(header)
        val dataBuf = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in pcm) dataBuf.putShort(sample)
        out.write(dataBuf.array())
        return out.toByteArray()
    }

    fun midiNoteName(midi: Int): String {
        val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        val octave = (midi / 12) - 1
        return "${names[midi.coerceIn(0, 127) % 12]}$octave"
    }

    fun computeRms(stereoPcm: ShortArray): Double {
        if (stereoPcm.isEmpty()) return 0.0
        var sumSq = 0.0
        for (s in stereoPcm) {
            val v = s / 32768.0
            sumSq += v * v
        }
        return sqrt(sumSq / stereoPcm.size)
    }

    private fun readFourCc(bytes: ByteArray, offset: Int): String =
        if (offset + 4 <= bytes.size) String(bytes, offset, 4, Charsets.US_ASCII) else ""

    private fun clampToShort(v: Double): Short =
        (v * 32767.0).coerceIn(-32768.0, 32767.0).toInt().toShort()
}
