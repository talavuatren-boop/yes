package com.example

import com.example.music.ScoreSanitizer
import com.example.music.model.*
import org.junit.Assert.*
import org.junit.Test

class ScoreSanitizerTest {

    private fun note(id: String, midiStep: Char, oct: Int, start: Double, dur: Double, type: NoteType, hand: Hand = Hand.RIGHT) =
        ScoreNote(id, Pitch(midiStep, 0, oct), false, hand, startBeatInMeasure = start, durationBeats = dur, noteType = type)

    private fun doc(vararg notes: ScoreNote) = ScoreDocument(
        id = "t", title = "t", composer = "t",
        measures = listOf(ScoreMeasure(1, notes.toList()))
    )

    @Test
    fun removesDuplicateNotes() {
        val out = ScoreSanitizer.clean(
            doc(
                note("a", 'C', 5, 0.0, 1.0, NoteType.QUARTER),
                note("b", 'C', 5, 0.0, 2.0, NoteType.HALF)
            )
        )
        val notes = out.measures[0].notes.filter { !it.isRest }
        assertEquals(1, notes.size)
        assertEquals(2.0, notes[0].durationBeats, 1e-6)
    }

    @Test
    fun clampsNoteThatOverrunsBarline() {
        val out = ScoreSanitizer.clean(doc(note("a", 'D', 5, 3.0, 4.0, NoteType.WHOLE)))
        val n = out.measures[0].notes.single()
        assertTrue(n.startBeatInMeasure + n.durationBeats <= 4.0 + 1e-6)
    }

    @Test
    fun capsHugeChordStacks() {
        val stack = (0 until 10).map { note("n$it", "CDEFGAB"[it % 7], 4 + it / 7, 0.0, 1.0, NoteType.QUARTER) }
        val out = ScoreSanitizer.clean(doc(*stack.toTypedArray()))
        assertTrue(out.measures[0].notes.count { !it.isRest } <= 6)
    }
}
