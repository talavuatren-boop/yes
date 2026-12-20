package com.example

import com.example.music.model.Hand
import com.example.studio.StudioClip
import com.example.studio.StudioInstrumentType
import com.example.studio.StudioMidiNote
import com.example.studio.StudioProject
import com.example.studio.StudioProjectManager
import com.example.studio.StudioTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioProjectConversionTest {

    @Test
    fun toScoreDocument_preservesBpmPitchTimingAndRespectsMuteAndDrums() {
        val project = StudioProject(
            id = "test_1",
            title = "Midnight Sketch",
            bpm = 128,
            timeSigNumerator = 4,
            timeSigDenominator = 4,
            totalBars = 4,
            tracks = listOf(
                StudioTrack(
                    name = "Grand",
                    instrument = StudioInstrumentType.ACOUSTIC_GRAND,
                    clips = listOf(
                        StudioClip(
                            name = "Main",
                            startBeat = 0.0,
                            lengthBeats = 8.0,
                            notes = listOf(
                                StudioMidiNote(id = "n1", midi = 60, startBeat = 0.0, durationBeats = 1.0, velocity = 95),
                                StudioMidiNote(id = "n2", midi = 48, startBeat = 4.0, durationBeats = 2.0, velocity = 82)
                            )
                        )
                    )
                ),
                StudioTrack(
                    name = "Muted Pad",
                    instrument = StudioInstrumentType.STRINGS,
                    muted = true,
                    clips = listOf(
                        StudioClip(
                            name = "Pad",
                            startBeat = 0.0,
                            lengthBeats = 4.0,
                            notes = listOf(StudioMidiNote(id = "n3", midi = 72, startBeat = 0.0, durationBeats = 4.0))
                        )
                    )
                ),
                StudioTrack(
                    name = "Drums",
                    instrument = StudioInstrumentType.DRUM_KIT,
                    clips = listOf(
                        StudioClip(
                            name = "Beat",
                            startBeat = 0.0,
                            lengthBeats = 4.0,
                            notes = listOf(StudioMidiNote(id = "n4", midi = 36, startBeat = 0.0, durationBeats = 0.5))
                        )
                    )
                )
            )
        )

        val score = StudioProjectManager.toScoreDocument(project)
        assertEquals("Midnight Sketch", score.title)
        assertEquals(128, score.tempoBpm)
        assertEquals(4, score.timeSignature.beats)
        assertEquals(4, score.timeSignature.beatType)

        val allNotes = score.measures.flatMap { it.notes }
        assertEquals(2, allNotes.size)
        val c4 = allNotes.first { it.id == "n1" }
        assertEquals(60, c4.pitch?.midiNumber)
        assertEquals(Hand.RIGHT, c4.hand)
        assertEquals(0.0, c4.startBeatInMeasure, 0.001)
        assertEquals(1.0, c4.durationBeats, 0.001)
        assertEquals(95, c4.velocity)

        val c3 = allNotes.first { it.id == "n2" }
        assertEquals(48, c3.pitch?.midiNumber)
        assertEquals(Hand.LEFT, c3.hand)
        assertEquals(2.0, c3.durationBeats, 0.001)

        // Round-trip back into StudioProject
        val roundTrip = StudioProjectManager.fromScoreDocument(score)
        assertEquals(128, roundTrip.bpm)
        assertEquals(2, roundTrip.tracks.size)
        val totalRtNotes = roundTrip.tracks.sumOf { t -> t.clips.sumOf { it.notes.size } }
        assertEquals(2, totalRtNotes)
        assertTrue(roundTrip.tracks.any { t -> t.clips.any { c -> c.notes.any { it.midi == 60 } } })
        assertTrue(roundTrip.tracks.any { t -> t.clips.any { c -> c.notes.any { it.midi == 48 } } })
    }
}
