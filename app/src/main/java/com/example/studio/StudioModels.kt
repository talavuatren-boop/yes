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
    val isDrumKit: Boolean = false,
    val isSampleBacked: Boolean = false
) {
    // Keyboards
    ACOUSTIC_GRAND("Acoustic Grand Piano", "Grand", "Keys", 0, "Salamander Sample Bank", isSampleBacked = true),
    UPRIGHT_PIANO("Upright Piano", "Upright", "Keys", 1, "Salamander Sample Bank (Warm EQ)", isSampleBacked = true),
    ELECTRIC_PIANO("Electric Piano", "E-Piano", "Keys", 4, "Built-in FM Synth DSP"),
    ORGAN("Drawbar Organ", "Organ", "Keys", 16, "Built-in Additive Organ DSP"),
    HARPSICHORD("Baroque Harpsichord", "Harpsi", "Keys", 6, "Built-in Bright Quill Pluck DSP"),
    CLAVINET("Funk Clavinet", "Clav", "Keys", 7, "Built-in Harmonic Pluck DSP"),
    ACCORDION("Concert Accordion", "Accord", "Keys", 21, "Built-in Dual-Reed Chorus DSP"),

    // Strings & Guitars
    ACOUSTIC_GUITAR("Acoustic Guitar", "A-Guitar", "Strings", 25, "Built-in Plucked String DSP"),
    CLASSICAL_GUITAR("Classical Guitar (Nylon)", "C-Guitar", "Strings", 24, "Built-in Warm Nylon Pluck DSP"),
    ELECTRIC_GUITAR_CLEAN("Electric Guitar (Clean)", "E-Guitar", "Strings", 27, "Built-in Chorus Pluck DSP"),
    ELECTRIC_GUITAR_DRIVE("Electric Guitar (Overdrive)", "Drive Gtr", "Strings", 30, "Built-in Tube Drive DSP"),
    HARP("Concert Harp", "Harp", "Strings", 46, "Built-in Arpeggiated Resonant DSP"),
    BANJO("5-String Banjo", "Banjo", "Strings", 105, "Built-in Twang Resonator DSP"),
    MANDOLIN("Acoustic Mandolin", "Mandolin", "Strings", 106, "Built-in Double-Course Pluck DSP"),
    STRINGS("String Ensemble", "Strings", "Strings", 48, "Built-in Bowed Ensemble DSP (SF2 Ready)"),
    VIOLIN("Solo Violin", "Violin", "Strings", 40, "Built-in Bowed Vibrato DSP"),
    VIOLA("Solo Viola", "Viola", "Strings", 41, "Built-in Warm Bowed DSP"),
    CELLO("Solo Cello", "Cello", "Strings", 42, "Built-in Deep Bowed DSP"),
    DOUBLE_BASS("Orchestral Double Bass", "D-Bass", "Strings", 43, "Built-in Deep Bow/Body DSP"),

    // Bass
    BASS("Warm Finger Bass", "Bass", "Bass", 33, "Built-in Pluck/Sub DSP"),
    SLAP_BASS("Funk Slap Bass", "Slap Bass", "Bass", 36, "Built-in Punchy Filter Bass DSP"),
    UPRIGHT_BASS("Acoustic Upright Bass", "Upright B", "Bass", 32, "Built-in Woody Pluck Bass DSP"),

    // Vocal / Choir
    VOCAL_BASS("Bass Voice / Choir", "Bass Vox", "Vocal", 52, "Built-in Formant Choir DSP"),
    VOCAL_TENOR("Tenor Voice / Choir", "Tenor Vox", "Vocal", 52, "Built-in Formant Choir DSP"),
    VOCAL_ALTO("Alto Voice / Choir", "Alto Vox", "Vocal", 53, "Built-in Formant Choir DSP"),
    VOCAL_SOPRANO("Soprano Voice / Choir", "Soprano", "Vocal", 53, "Built-in Formant Choir DSP"),

    // Woodwinds
    FLUTE("Concert Flute", "Flute", "Woodwinds", 73, "Built-in Breath Flute DSP"),
    PICCOLO("Piccolo", "Piccolo", "Woodwinds", 72, "Built-in Bright Breath Pipe DSP"),
    RECORDER("Wooden Recorder", "Recorder", "Woodwinds", 74, "Built-in Pure Whistle Pipe DSP"),
    CLARINET("Bb Clarinet", "Clarinet", "Woodwinds", 71, "Built-in Hollow Odd-Harmonic DSP"),
    OBOE("Concert Oboe", "Oboe", "Woodwinds", 68, "Built-in Double-Reed Formant DSP"),
    BASSOON("Bassoon", "Bassoon", "Woodwinds", 70, "Built-in Low Double-Reed DSP"),
    SOPRANO_SAX("Soprano Saxophone", "S-Sax", "Woodwinds", 64, "Built-in Reed Formant DSP"),
    ALTO_SAX("Alto Saxophone", "A-Sax", "Woodwinds", 65, "Built-in Reed Formant DSP"),
    TENOR_SAX("Tenor Saxophone", "T-Sax", "Woodwinds", 66, "Built-in Reed Formant DSP"),
    BARITONE_SAX("Baritone Saxophone", "B-Sax", "Woodwinds", 67, "Built-in Deep Reed DSP"),

    // Brass
    TRUMPET("Brass Trumpet", "Trumpet", "Brass", 56, "Built-in Lip-Buzz Brass DSP"),
    FRENCH_HORN("French Horn", "Horn", "Brass", 60, "Built-in Warm Cone Brass DSP"),
    TROMBONE("Tenor Trombone", "Trombone", "Brass", 57, "Built-in Slide Brass DSP"),
    TUBA("Orchestral Tuba", "Tuba", "Brass", 58, "Built-in Deep Brass Bell DSP"),
    EUPHONIUM("Euphonium", "Euph", "Brass", 59, "Built-in Mellow Low Brass DSP"),

    // Vietnamese Traditional
    DAN_TRANH("Đàn tranh (16-String Zither)", "Đ.Tranh", "Vietnamese", 107, "Built-in Silk Zither Pluck DSP"),
    DAN_BAU("Đàn bầu (Monochord)", "Đ.Bầu", "Vietnamese", 110, "Built-in Pitch-Bend Vibrato DSP"),
    DAN_NGUYET("Đàn nguyệt (Moon Lute)", "Đ.Nguyệt", "Vietnamese", 105, "Built-in Resonant Lute DSP"),
    DAN_TY_BA("Đàn tỳ bà (Pear Lute)", "Đ.Tỳ Bà", "Vietnamese", 105, "Built-in Crisp Lute Tremolo DSP"),
    DAN_NHI("Đàn nhị (2-String Fiddle)", "Đ.Nhị", "Vietnamese", 110, "Built-in Nasal Bowed Vibrato DSP"),
    SAO_TRUC("Sáo trúc (Bamboo Flute)", "Sáo trúc", "Vietnamese", 77, "Built-in Airy Bamboo Pipe DSP"),
    TIEU("Tiêu (End-Blown Bamboo)", "Tiêu", "Vietnamese", 77, "Built-in Deep Breath Pipe DSP"),

    // World Traditional
    GUZHENG("Guzheng (Chinese Zither)", "Guzheng", "World", 107, "Built-in Bright Zither DSP"),
    ERHU("Erhu (Chinese Fiddle)", "Erhu", "World", 110, "Built-in Expressive Bowed DSP"),
    PIPA("Pipa (Chinese Lute)", "Pipa", "World", 105, "Built-in Sharp Lute Pluck DSP"),
    KOTO("Koto (Japanese Zither)", "Koto", "World", 107, "Built-in Silk Bridge Pluck DSP"),
    SHAKUHACHI("Shakuhachi (Bamboo Flute)", "Shaku", "World", 77, "Built-in Breathy Bamboo DSP"),

    // Percussion & Mallets
    DRUM_KIT("Acoustic Drum Kit", "Drums", "Percussion", 0, "Built-in Drum DSP Engine", isDrumKit = true),
    ELECTRONIC_DRUMS("Electronic Drum Kit (808/909)", "E-Drums", "Percussion", 25, "Built-in 808/909 DSP Engine", isDrumKit = true),
    TIMPANI("Orchestral Timpani", "Timpani", "Percussion", 47, "Built-in Pitched Membrane DSP"),
    XYLOPHONE("Xylophone", "Xylo", "Percussion", 13, "Built-in Bright Wood Mallet DSP"),
    MARIMBA("Concert Marimba", "Marimba", "Percussion", 12, "Built-in Warm Rosewood DSP"),
    VIBRAPHONE("Vibraphone", "Vibes", "Percussion", 11, "Built-in Shimmer Metal Bar DSP"),
    ORCHESTRAL_BELLS("Orchestral Bells (Glock)", "Bells", "Percussion", 9, "Built-in Pure Bell Overtones DSP"),
    LATIN_PERCUSSION("Latin Percussion Kit", "Latin P", "Percussion", 116, "Built-in Conga/Shaker DSP", isDrumKit = true),

    // Electronic & Synths
    SYNTHESIZER("Analog Lead Synth", "Lead", "Electronic", 81, "Built-in Saw/Sub Synth DSP"),
    SYNTH_PAD("Dream Atmosphere Pad", "Pad", "Electronic", 89, "Built-in Shimmer Pad DSP"),
    SYNTH_PLUCK("Crystal Synth Pluck", "Pluck", "Electronic", 80, "Built-in Filtered Pluck DSP"),
    SUB_BASS("Deep Sub Synth Bass", "Sub Bass", "Electronic", 38, "Built-in Sine/Drive Sub DSP"),
    ACID_BASS("Resonant Acid Bass", "Acid", "Electronic", 39, "Built-in Swept Saw Bass DSP")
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
