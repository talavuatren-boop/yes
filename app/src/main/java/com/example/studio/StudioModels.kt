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
    STRINGS("String Ensemble", "Strings", "Orchestra", 48, "Built-in Bowed Synth (SF2 Ready)"),
    VIOLIN("Solo Violin", "Violin", "Orchestra", 40, "Built-in Bowed Synth (SF2 Ready)"),
    CELLO("Solo Cello", "Cello", "Orchestra", 42, "Built-in Bowed Synth (SF2 Ready)"),
    FLUTE("Concert Flute", "Flute", "Woodwind", 73, "Built-in Breath Synth (SF2 Ready)"),
    SYNTHESIZER("Analog Synth", "Synth", "Synth", 81, "Built-in Saw/Sub Synth Engine"),
    BASS("Warm Bass", "Bass", "Bass", 33, "Built-in Pluck/Sub Engine"),
    DRUM_KIT("Acoustic Drum Kit", "Drums", "Percussion", 0, "Built-in Drum DSP Engine", isDrumKit = true)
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

enum class StudioTemplate(
    val displayName: String,
    val subtitle: String,
    val bpm: Int
) {
    PIANO_SKETCH("Piano Solo", "Grand Piano ready for melody & chords", 96),
    MODERN_POP("Piano + Strings + Beat", "4-track starter groove with bass & drums", 116),
    CHAMBER_TRIO("Chamber Trio", "Grand Piano, Violin & Cello", 88),
    LOFI_KEYS("Electric Piano & Beat", "Warm Rhodes, Bass & Drum Kit", 84)
}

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

fun buildStudioTemplate(template: StudioTemplate): StudioProject {
    return when (template) {
        StudioTemplate.PIANO_SKETCH -> StudioProject(
            title = "Piano Sketch",
            bpm = template.bpm,
            totalBars = 16,
            loopEndBeat = 16.0,
            tracks = listOf(
                StudioTrack(
                    name = "Grand Piano",
                    instrument = StudioInstrumentType.ACOUSTIC_GRAND,
                    colorArgb = StudioTrackColors.palette[0],
                    clips = listOf(
                        StudioClip(
                            name = "Intro Chords",
                            startBeat = 0.0,
                            lengthBeats = 8.0,
                            notes = listOf(
                                StudioMidiNote(midi = 48, startBeat = 0.0, durationBeats = 4.0, velocity = 82),
                                StudioMidiNote(midi = 60, startBeat = 0.0, durationBeats = 1.0, velocity = 90),
                                StudioMidiNote(midi = 64, startBeat = 1.0, durationBeats = 1.0, velocity = 86),
                                StudioMidiNote(midi = 67, startBeat = 2.0, durationBeats = 2.0, velocity = 92),
                                StudioMidiNote(midi = 45, startBeat = 4.0, durationBeats = 4.0, velocity = 80),
                                StudioMidiNote(midi = 60, startBeat = 4.0, durationBeats = 1.0, velocity = 88),
                                StudioMidiNote(midi = 64, startBeat = 5.0, durationBeats = 1.0, velocity = 85),
                                StudioMidiNote(midi = 69, startBeat = 6.0, durationBeats = 2.0, velocity = 94)
                            )
                        )
                    )
                )
            )
        )
        StudioTemplate.MODERN_POP -> StudioProject(
            title = "Modern Pop Session",
            bpm = template.bpm,
            totalBars = 16,
            loopEndBeat = 16.0,
            tracks = listOf(
                StudioTrack(
                    name = "Grand Piano",
                    instrument = StudioInstrumentType.ACOUSTIC_GRAND,
                    colorArgb = StudioTrackColors.palette[0],
                    clips = listOf(
                        StudioClip(
                            name = "Chord Progression",
                            startBeat = 0.0,
                            lengthBeats = 8.0,
                            notes = listOf(
                                StudioMidiNote(midi = 60, startBeat = 0.0, durationBeats = 2.0, velocity = 90),
                                StudioMidiNote(midi = 64, startBeat = 0.0, durationBeats = 2.0, velocity = 86),
                                StudioMidiNote(midi = 67, startBeat = 0.0, durationBeats = 2.0, velocity = 88),
                                StudioMidiNote(midi = 59, startBeat = 2.0, durationBeats = 2.0, velocity = 84),
                                StudioMidiNote(midi = 62, startBeat = 2.0, durationBeats = 2.0, velocity = 82),
                                StudioMidiNote(midi = 67, startBeat = 2.0, durationBeats = 2.0, velocity = 86),
                                StudioMidiNote(midi = 57, startBeat = 4.0, durationBeats = 4.0, velocity = 90),
                                StudioMidiNote(midi = 60, startBeat = 4.0, durationBeats = 4.0, velocity = 86),
                                StudioMidiNote(midi = 64, startBeat = 4.0, durationBeats = 4.0, velocity = 86)
                            )
                        )
                    )
                ),
                StudioTrack(
                    name = "Strings Pad",
                    instrument = StudioInstrumentType.STRINGS,
                    colorArgb = StudioTrackColors.palette[1],
                    volume = 0.62f,
                    fx = StudioFxState(reverbMix = 0.35f),
                    clips = listOf(
                        StudioClip(
                            name = "Warm Pad",
                            startBeat = 0.0,
                            lengthBeats = 8.0,
                            notes = listOf(
                                StudioMidiNote(midi = 60, startBeat = 0.0, durationBeats = 4.0, velocity = 70),
                                StudioMidiNote(midi = 67, startBeat = 0.0, durationBeats = 4.0, velocity = 68),
                                StudioMidiNote(midi = 57, startBeat = 4.0, durationBeats = 4.0, velocity = 72),
                                StudioMidiNote(midi = 64, startBeat = 4.0, durationBeats = 4.0, velocity = 68)
                            )
                        )
                    )
                ),
                StudioTrack(
                    name = "Warm Bass",
                    instrument = StudioInstrumentType.BASS,
                    colorArgb = StudioTrackColors.palette[3],
                    volume = 0.80f,
                    clips = listOf(
                        StudioClip(
                            name = "Bass Line",
                            startBeat = 0.0,
                            lengthBeats = 8.0,
                            notes = listOf(
                                StudioMidiNote(midi = 36, startBeat = 0.0, durationBeats = 2.0, velocity = 96),
                                StudioMidiNote(midi = 43, startBeat = 2.0, durationBeats = 2.0, velocity = 92),
                                StudioMidiNote(midi = 33, startBeat = 4.0, durationBeats = 4.0, velocity = 96)
                            )
                        )
                    )
                ),
                StudioTrack(
                    name = "Drums",
                    instrument = StudioInstrumentType.DRUM_KIT,
                    colorArgb = StudioTrackColors.palette[2],
                    volume = 0.78f,
                    clips = listOf(
                        StudioClip(
                            name = "Basic Beat",
                            startBeat = 0.0,
                            lengthBeats = 8.0,
                            notes = buildList {
                                for (bar in 0..1) {
                                    val base = bar * 4.0
                                    add(StudioMidiNote(midi = 36, startBeat = base + 0.0, durationBeats = 0.25, velocity = 110)) // Kick
                                    add(StudioMidiNote(midi = 38, startBeat = base + 1.0, durationBeats = 0.25, velocity = 98))  // Snare
                                    add(StudioMidiNote(midi = 36, startBeat = base + 2.0, durationBeats = 0.25, velocity = 106)) // Kick
                                    add(StudioMidiNote(midi = 38, startBeat = base + 3.0, durationBeats = 0.25, velocity = 98))  // Snare
                                    for (s in 0..7) {
                                        add(StudioMidiNote(midi = 42, startBeat = base + s * 0.5, durationBeats = 0.15, velocity = if (s % 2 == 0) 76 else 58))
                                    }
                                }
                            }
                        )
                    )
                )
            )
        )
        StudioTemplate.CHAMBER_TRIO -> StudioProject(
            title = "Chamber Trio",
            bpm = template.bpm,
            totalBars = 16,
            loopEndBeat = 16.0,
            tracks = listOf(
                StudioTrack(name = "Grand Piano", instrument = StudioInstrumentType.ACOUSTIC_GRAND, colorArgb = StudioTrackColors.palette[0]),
                StudioTrack(name = "Violin", instrument = StudioInstrumentType.VIOLIN, colorArgb = StudioTrackColors.palette[1], fx = StudioFxState(reverbMix = 0.30f)),
                StudioTrack(name = "Cello", instrument = StudioInstrumentType.CELLO, colorArgb = StudioTrackColors.palette[4], fx = StudioFxState(reverbMix = 0.28f))
            )
        )
        StudioTemplate.LOFI_KEYS -> StudioProject(
            title = "Late Night Keys",
            bpm = template.bpm,
            totalBars = 16,
            loopEndBeat = 16.0,
            tracks = listOf(
                StudioTrack(
                    name = "Electric Piano",
                    instrument = StudioInstrumentType.ELECTRIC_PIANO,
                    colorArgb = StudioTrackColors.palette[0],
                    fx = StudioFxState(reverbMix = 0.28f, delayMix = 0.18f),
                    clips = listOf(
                        StudioClip(
                            name = "Rhodes Chords",
                            startBeat = 0.0,
                            lengthBeats = 8.0,
                            notes = listOf(
                                StudioMidiNote(midi = 57, startBeat = 0.0, durationBeats = 3.5, velocity = 78),
                                StudioMidiNote(midi = 60, startBeat = 0.0, durationBeats = 3.5, velocity = 74),
                                StudioMidiNote(midi = 64, startBeat = 0.0, durationBeats = 3.5, velocity = 72),
                                StudioMidiNote(midi = 67, startBeat = 0.0, durationBeats = 3.5, velocity = 70),
                                StudioMidiNote(midi = 55, startBeat = 4.0, durationBeats = 3.5, velocity = 76),
                                StudioMidiNote(midi = 59, startBeat = 4.0, durationBeats = 3.5, velocity = 72),
                                StudioMidiNote(midi = 62, startBeat = 4.0, durationBeats = 3.5, velocity = 70),
                                StudioMidiNote(midi = 65, startBeat = 4.0, durationBeats = 3.5, velocity = 68)
                            )
                        )
                    )
                ),
                StudioTrack(name = "Warm Bass", instrument = StudioInstrumentType.BASS, colorArgb = StudioTrackColors.palette[3]),
                StudioTrack(name = "Drums", instrument = StudioInstrumentType.DRUM_KIT, colorArgb = StudioTrackColors.palette[2])
            )
        )
    }
}
