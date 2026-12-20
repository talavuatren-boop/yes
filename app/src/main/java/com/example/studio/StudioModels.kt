package com.example.studio

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Virtual instrument roster for the Studio DAW workstation.
 * Acoustic Grand & Upright reuse the bundled Salamander Grand Piano sample engine;
 * other instruments synthesize real-time stereo PCM via [StudioSynthEngine]
 * with honest asset/licensing labels for future SoundFont (SF2) expansion.
 */
enum class StudioInstrumentType(
    val displayName: String,
    val shortName: String,
    val category: String,
    val gmProgram: Int,
    val engineLabel: String,
    val isDrumKit: Boolean = false
) {
    ACOUSTIC_GRAND("Acoustic Grand Piano", "Grand", "Keys", 0, "Salamander Sample Bank"),
    UPRIGHT_PIANO("Upright Piano", "Upright", "Keys", 1, "Salamander Sample Bank (Warm EQ)"),
    ELECTRIC_PIANO("Electric Piano", "E-Piano", "Keys", 4, "Built-in FM Synth Engine"),
    ORGAN("Drawbar Organ", "Organ", "Keys", 16, "Built-in Additive Engine"),
    CLAVINET("Funk Clavinet", "Clav", "Keys", 7, "Built-in Harmonic Pluck"),
    ACOUSTIC_GUITAR("Acoustic Guitar", "A-Guitar", "Guitar", 25, "Built-in Plucked String DSP"),
    ELECTRIC_GUITAR_CLEAN("Electric Guitar (Clean)", "E-Guitar", "Guitar", 27, "Built-in Chorus Pluck DSP"),
    ELECTRIC_GUITAR_DRIVE("Electric Guitar (Overdrive)", "Drive Gtr", "Guitar", 30, "Built-in Tube Drive DSP"),
    BASS("Warm Finger Bass", "Bass", "Bass", 33, "Built-in Pluck/Sub Engine"),
    SLAP_BASS("Funk Slap Bass", "Slap Bass", "Bass", 36, "Built-in Punchy Filter Bass"),
    UPRIGHT_BASS("Acoustic Upright Bass", "Upright B", "Bass", 32, "Built-in Woody Pluck Bass"),
    STRINGS("String Ensemble", "Strings", "Orchestra", 48, "Built-in Bowed Synth (SF2 Ready)"),
    VIOLIN("Solo Violin", "Violin", "Orchestra", 40, "Built-in Bowed Vibrato Synth"),
    VIOLA("Solo Viola", "Viola", "Orchestra", 41, "Built-in Warm Bowed Synth"),
    CELLO("Solo Cello", "Cello", "Orchestra", 42, "Built-in Deep Bowed Synth"),
    VOCAL_BASS("Bass Voice / Choir", "Bass Vox", "Vocal", 52, "Built-in Formant Choir DSP"),
    VOCAL_TENOR("Tenor Voice / Choir", "Tenor Vox", "Vocal", 52, "Built-in Formant Choir DSP"),
    VOCAL_ALTO("Alto Voice / Choir", "Alto Vox", "Vocal", 53, "Built-in Formant Choir DSP"),
    VOCAL_SOPRANO("Soprano Voice / Choir", "Soprano", "Vocal", 53, "Built-in Formant Choir DSP"),
    FLUTE("Concert Flute", "Flute", "Wind", 73, "Built-in Breath Synth"),
    TENOR_SAX("Tenor Saxophone", "Tenor Sax", "Wind", 66, "Built-in Reed Formant DSP"),
    TRUMPET("Brass Trumpet", "Trumpet", "Wind", 56, "Built-in Lip-Buzz Brass DSP"),
    SYNTHESIZER("Analog Lead Synth", "Synth", "Synth", 81, "Built-in Saw/Sub Synth Engine"),
    SYNTH_PAD("Dream Atmosphere Pad", "Pad", "Synth", 89, "Built-in Shimmer Pad Engine"),
    DRUM_KIT("Acoustic Drum Kit", "Drums", "Drums", 0, "Built-in Drum DSP Engine", isDrumKit = true)
}

enum class GridDivision(
    val label: String,
    val beats: Double,
    val isTriplet: Boolean = false
) {
    WHOLE("1/1", 4.0),
    HALF("1/2", 2.0),
    QUARTER("1/4", 1.0),
    EIGHTH("1/8", 0.5),
    SIXTEENTH("1/16", 0.25),
    THIRTY_SECOND("1/32", 0.125),
    QUARTER_TRIPLET("1/4T", 2.0 / 3.0, true),
    EIGHTH_TRIPLET("1/8T", 1.0 / 3.0, true),
    SIXTEENTH_TRIPLET("1/16T", 1.0 / 6.0, true)
}

data class StudioMidiNote(
    val id: String = UUID.randomUUID().toString(),
    val midi: Int,
    val startBeat: Double,
    val durationBeats: Double,
    val velocity: Int = 96
)

data class StudioFxState(
    val reverbMix: Float = 0.18f,
    val delayMix: Float = 0.0f,
    val delayBeats: Float = 0.5f,
    val eqLowGain: Float = 0.0f,    // -1..+1
    val eqMidGain: Float = 0.0f,    // -1..+1
    val eqHighGain: Float = 0.0f,   // -1..+1
    val compressorAmount: Float = 0.2f
)

enum class StudioClipKind {
    MIDI,
    AUDIO
}

data class StudioClip(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: StudioClipKind = StudioClipKind.MIDI,
    val startBeat: Double,
    val lengthBeats: Double,
    val notes: List<StudioMidiNote> = emptyList(),
    val audioFileName: String? = null
)

data class StudioTrack(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val instrument: StudioInstrumentType = StudioInstrumentType.ACOUSTIC_GRAND,
    val colorArgb: Long = 0xFFDEC186L,
    val volume: Float = 0.85f,
    val pan: Float = 0.0f, // -1 (L) .. +1 (R)
    val muted: Boolean = false,
    val solo: Boolean = false,
    val fx: StudioFxState = StudioFxState(),
    val clips: List<StudioClip> = emptyList()
)

data class StudioProject(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Untitled Session",
    val bpm: Int = 112,
    val timeSigNumerator: Int = 4,
    val timeSigDenominator: Int = 4,
    val totalBars: Int = 16,
    val loopEnabled: Boolean = true,
    val loopStartBeat: Double = 0.0,
    val loopEndBeat: Double = 16.0,
    val masterVolume: Float = 0.85f,
    val masterFx: StudioFxState = StudioFxState(reverbMix = 0.14f, compressorAmount = 0.25f),
    val tracks: List<StudioTrack> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Creates a clean empty Studio session with zero pre-filled sample notes or demo clips.
 */
fun createBlankStudioProject(
    title: String = "Untitled Session",
    bpm: Int = 112
): StudioProject = StudioProject(
    title = title,
    bpm = bpm,
    totalBars = 16,
    loopEndBeat = 16.0,
    tracks = emptyList()
)

object StudioTrackColors {
    val palette: List<Long> = listOf(
        0xFFDEC186L, // Champagne Gold
        0xFF8E7AD6L, // Midnight Purple
        0xFF56D89BL, // Emerald
        0xFF6BA6FFL, // Cobalt
        0xFFF2B84BL, // Amber
        0xFFEF6C6CL, // Coral
        0xFF64D2D6L  // Cyan
    )
}
