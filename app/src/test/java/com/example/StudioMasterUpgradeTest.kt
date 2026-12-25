package com.example

import com.example.studio.*
import org.junit.Assert.*
import org.junit.Test

class StudioMasterUpgradeTest {

    // ─── StudioEditMath: Snap ────────────────────────────────────────────────

    @Test
    fun snapBeat_respectsEnabledDisabledAndTriplets() {
        assertEquals(1.0, StudioEditMath.snapBeatFloor(1.24, 0.25, true), 1e-6)
        assertEquals(1.24, StudioEditMath.snapBeatFloor(1.24, 0.25, false), 1e-6)
        assertEquals(1.25, StudioEditMath.snapBeatNearest(1.24, 0.25, true), 1e-6)
        assertEquals(1.24, StudioEditMath.snapBeatNearest(1.24, 0.25, false), 1e-6)
        // Triplet 1/8T = 1/3 beat
        val triplet = GridDivision.EIGHTH_TRIPLET.beats
        assertEquals(2.0 / 3.0, StudioEditMath.snapBeatNearest(0.65, triplet, true), 1e-5)
        assertEquals(0.0, StudioEditMath.snapBeatNearest(-0.5, 0.25, true), 1e-6)
    }

    // ─── StudioEditMath: Note Resize & Move ──────────────────────────────────

    @Test
    fun resizeNoteRight_keepsStartFixedAndSnapsOrClamps() {
        val note = StudioMidiNote(id = "n1", midi = 60, startBeat = 1.0, durationBeats = 1.0, velocity = 90)
        val grown = StudioEditMath.resizeNoteRight(note, targetEndBeat = 3.24, gridBeats = 0.25, snapEnabled = true)
        assertEquals(1.0, grown.startBeat, 1e-6)
        assertEquals(2.25, grown.durationBeats, 1e-6)

        val free = StudioEditMath.resizeNoteRight(note, targetEndBeat = 2.37, gridBeats = 0.25, snapEnabled = false)
        assertEquals(1.0, free.startBeat, 1e-6)
        assertEquals(1.37, free.durationBeats, 1e-6)

        val clamped = StudioEditMath.resizeNoteRight(note, targetEndBeat = 0.5, gridBeats = 0.25, snapEnabled = true)
        assertEquals(0.25, clamped.durationBeats, 1e-6)
    }

    @Test
    fun resizeNoteLeft_keepsEndBeatFixedAndClampsMinDuration() {
        val note = StudioMidiNote(id = "n2", midi = 64, startBeat = 2.0, durationBeats = 2.0, velocity = 96)
        val trimmed = StudioEditMath.resizeNoteLeft(note, targetStartBeat = 2.74, gridBeats = 0.25, snapEnabled = true)
        assertEquals(2.75, trimmed.startBeat, 1e-6)
        assertEquals(1.25, trimmed.durationBeats, 1e-6)
        assertEquals(4.0, trimmed.startBeat + trimmed.durationBeats, 1e-6)

        val overDragged = StudioEditMath.resizeNoteLeft(note, targetStartBeat = 4.5, gridBeats = 0.25, snapEnabled = true)
        assertEquals(3.75, overDragged.startBeat, 1e-6)
        assertEquals(0.25, overDragged.durationBeats, 1e-6)
        assertEquals(4.0, overDragged.startBeat + overDragged.durationBeats, 1e-6)
    }

    @Test
    fun moveNote_preservesDurationAndClampsPitch() {
        val note = StudioMidiNote(id = "n3", midi = 60, startBeat = 1.0, durationBeats = 1.5, velocity = 88)
        val movedHigh = StudioEditMath.moveNote(note, targetStartBeat = 2.6, targetMidi = 120, minMidi = 36, maxMidi = 84, gridBeats = 0.5, snapEnabled = true)
        assertEquals(2.5, movedHigh.startBeat, 1e-6)
        assertEquals(1.5, movedHigh.durationBeats, 1e-6)
        assertEquals(84, movedHigh.midi)

        val movedLow = StudioEditMath.moveNote(note, targetStartBeat = -1.0, targetMidi = 10, minMidi = 36, maxMidi = 84, gridBeats = 0.5, snapEnabled = true)
        assertEquals(0.0, movedLow.startBeat, 1e-6)
        assertEquals(36, movedLow.midi)
    }

    // ─── StudioEditMath: Clip Resize Independence ────────────────────────────

    @Test
    fun resizeClipRight_andLeft_doNotAlterInternalNoteDurations() {
        val originalNotes = listOf(
            StudioMidiNote(id = "a", midi = 60, startBeat = 0.0, durationBeats = 1.0, velocity = 100),
            StudioMidiNote(id = "b", midi = 64, startBeat = 2.0, durationBeats = 0.75, velocity = 90)
        )
        val clip = StudioClip(id = "c1", name = "Verse", startBeat = 4.0, lengthBeats = 4.0, notes = originalNotes)

        val rightResized = StudioEditMath.resizeClipRight(clip, targetEndBeat = 10.0, snapBeats = 0.5)
        assertEquals(4.0, rightResized.startBeat, 1e-6)
        assertEquals(6.0, rightResized.lengthBeats, 1e-6)
        assertEquals(1.0, rightResized.notes[0].durationBeats, 1e-6)
        assertEquals(0.75, rightResized.notes[1].durationBeats, 1e-6)

        val leftResized = StudioEditMath.resizeClipLeft(clip, targetStartBeat = 5.0, snapBeats = 0.5)
        assertEquals(5.0, leftResized.startBeat, 1e-6)
        assertEquals(3.0, leftResized.lengthBeats, 1e-6)
        // Global start of note b stays 4.0 + 2.0 = 6.0 -> relative start becomes 1.0
        assertEquals(1.0, leftResized.notes[1].startBeat, 1e-6)
        assertEquals(6.0, leftResized.startBeat + leftResized.notes[1].startBeat, 1e-6)
        // Internal note durations stay untouched
        assertEquals(1.0, leftResized.notes[0].durationBeats, 1e-6)
        assertEquals(0.75, leftResized.notes[1].durationBeats, 1e-6)
    }

    @Test
    fun moveClip_keepsNotesAndLengthUntouched() {
        val clip = StudioClip(
            id = "c2",
            name = "Hook",
            startBeat = 2.0,
            lengthBeats = 4.0,
            notes = listOf(StudioMidiNote(id = "n", midi = 67, startBeat = 0.5, durationBeats = 1.0))
        )
        val moved = StudioEditMath.moveClip(clip, targetStartBeat = 6.2, snapBeats = 0.5)
        assertEquals(6.0, moved.startBeat, 1e-6)
        assertEquals(4.0, moved.lengthBeats, 1e-6)
        assertEquals(0.5, moved.notes.first().startBeat, 1e-6)
    }

    // ─── KeyboardPointerTracker Multi-Touch ──────────────────────────────────

    @Test
    fun pointerTracker_handlesMultiTouchDualPointerSlideAndStaleCleanup() {
        val tracker = KeyboardPointerTracker<Int>()
        val ons = mutableListOf<Int>()
        val offs = mutableListOf<Int>()

        // Two independent fingers
        tracker.onPointerPressed(1, 60, { ons += it }, { offs += it })
        tracker.onPointerPressed(2, 64, { ons += it }, { offs += it })
        assertEquals(listOf(60, 64), ons)

        // Third finger presses same MIDI 60 (should not re-trigger noteOn)
        tracker.onPointerPressed(3, 60, { ons += it }, { offs += it })
        assertEquals(listOf(60, 64), ons)

        // Release finger 1 -> MIDI 60 must remain sounding because finger 3 holds it
        tracker.onPointerReleased(1) { offs += it }
        assertTrue(offs.isEmpty())

        // Slide finger 2 from 64 to 67 -> releases 64, triggers 67
        tracker.onPointerPressed(2, 67, { ons += it }, { offs += it })
        assertEquals(listOf(64), offs)
        assertEquals(listOf(60, 64, 67), ons)

        // Simulate OS canceling finger 3 (only finger 2 remains active)
        tracker.retainOnlyActive(setOf(2)) { offs += it }
        assertEquals(listOf(64, 60), offs)

        // Release all clears remaining finger 2
        tracker.releaseAll { offs += it }
        assertEquals(listOf(64, 60, 67), offs)
        assertTrue(tracker.activePointers.isEmpty())
    }

    // ─── FreeBeatCatalog ─────────────────────────────────────────────────────

    @Test
    fun freeBeatCatalog_coversAllRegionsGenresTypesAndCc0License() {
        val assets = FreeBeatCatalog.assets
        assertTrue(assets.size >= 30)

        val regions = assets.map { it.region }.toSet()
        assertEquals(setOf(BeatRegion.VIETNAMESE, BeatRegion.KOREAN, BeatRegion.INTERNATIONAL), regions)

        // Requested Vietnamese genres
        val vnGenres = assets.filter { it.region == BeatRegion.VIETNAMESE }.map { it.genre }.toSet()
        assertTrue(vnGenres.containsAll(listOf("V-Pop", "V-Ballad", "V-R&B", "V-Rap", "V-Hip-hop", "Indie", "Acoustic", "Lo-fi", "Dance", "EDM", "Bolero-inspired")))

        // Requested Korean genres
        val krGenres = assets.filter { it.region == BeatRegion.KOREAN }.map { it.genre }.toSet()
        assertTrue(krGenres.containsAll(listOf("K-Pop", "K-R&B", "K-Hip-hop", "K-Ballad", "K-Indie", "K-Dance")))

        // Asset types include drum, bass, chord, melody, backing, fill, transition
        val types = assets.map { it.assetType }.toSet()
        assertEquals(BeatAssetType.entries.toSet(), types)

        // Every asset has honest CC0 license & valid MIDI notes
        for (a in assets) {
            assertEquals(FREE_BEAT_LICENSE, a.license)
            val notes = a.notesProvider(0)
            assertTrue("Asset ${a.id} has no notes", notes.isNotEmpty())
            assertTrue(a.bpm in 40..240)
            for (n in notes) {
                assertTrue("MIDI out of range in ${a.id}: ${n.midi}", n.midi in 21..108)
                assertTrue("Velocity out of range in ${a.id}: ${n.velocity}", n.velocity in 1..127)
                assertTrue("Start beat negative in ${a.id}", n.startBeat >= 0.0)
                assertTrue("Duration non-positive in ${a.id}", n.durationBeats > 0.0)
            }
        }
    }

    @Test
    fun freeBeatCatalog_buildInsertPayload_respectsPitchTransposeAndBpmMatch() {
        val drumAsset = FreeBeatCatalog.assets.first { !it.isPitched }
        val drumPayload = FreeBeatCatalog.buildInsertPayload(drumAsset, transposeSemitones = 5, matchProjectBpm = true, projectBpm = 128)
        assertEquals(0, drumPayload.appliedTranspose)
        assertNull(drumPayload.suggestedBpm)
        assertEquals(drumAsset.notesProvider(0).map { it.midi }, drumPayload.clip.notes.map { it.midi })

        val pitchedAsset = FreeBeatCatalog.assets.first { it.isPitched }
        val pitchedBase = pitchedAsset.notesProvider(0).map { it.midi }
        val pitchedUp = FreeBeatCatalog.buildInsertPayload(pitchedAsset, transposeSemitones = 3, matchProjectBpm = false, projectBpm = 128)
        assertEquals(3, pitchedUp.appliedTranspose)
        assertEquals(pitchedAsset.bpm, pitchedUp.suggestedBpm)
        assertEquals(pitchedBase.map { (it + 3).coerceIn(21, 108) }, pitchedUp.clip.notes.map { it.midi })

        assertEquals("Dm", FreeBeatCatalog.transposedKeyLabel("Am", true, 5))
        assertEquals("Drums", FreeBeatCatalog.transposedKeyLabel("Drums", false, 5))
    }
}
