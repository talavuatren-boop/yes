package ai.correction

import ai.core.music_data.*
import ai.core.validation.ScoreValidator
import java.util.UUID

sealed class CorrectionCommand {
    abstract val label: String

    data class ChangePitch(val noteId: String, val newPitch: CanonicalPitch) : CorrectionCommand() {
        override val label = "Change pitch to ${newPitch.label}"
    }

    data class ShiftOctave(val noteId: String, val octaveDelta: Int) : CorrectionCommand() {
        override val label = "Shift octave by ${if (octaveDelta >= 0) "+$octaveDelta" else "$octaveDelta"}"
    }

    data class SetAccidental(val noteId: String, val accidental: CanonicalAccidental) : CorrectionCommand() {
        override val label = "Set accidental ${accidental.symbol.ifBlank { "none" }}"
    }

    data class ChangeDuration(val noteId: String, val durationBeats: Double) : CorrectionCommand() {
        override val label = "Change duration to $durationBeats beats"
    }

    data class DeleteNote(val noteId: String) : CorrectionCommand() {
        override val label = "Delete note"
    }

    data class AddNote(val measureNumber: Int, val note: CanonicalNote) : CorrectionCommand() {
        override val label = "Add note ${note.pitch?.label ?: "rest"} in M.$measureNumber"
    }

    data class ConfirmNote(val noteId: String) : CorrectionCommand() {
        override val label = "Confirm note as verified"
    }
}

data class NoteDiffEntry(
    val noteId: String,
    val measureNumber: Int,
    val changeKind: String, // MODIFIED, ADDED, DELETED, VERIFIED
    val originalSummary: String,
    val currentSummary: String
)

/**
 * Interactive professional correction session backed by immutable snapshots:
 * - Full Undo / Redo command history.
 * - Source-vs-current diff listing every modified, added, deleted, or verified note.
 * - Automatic ScoreValidator re-validation after every edit.
 * - Durable `resolvedNoteIds` suppression so user-verified notes are never repeatedly re-flagged
 *   for soft uncertainty while still catching real hard errors like duplicate notes.
 */
class CorrectionSession(
    val sourceScore: CanonicalScore,
    private val uncertainThreshold: Float = 0.72f
) {
    private val undoStack = ArrayDeque<Pair<CanonicalScore, Set<String>>>()
    private val redoStack = ArrayDeque<Pair<CanonicalScore, Set<String>>>()

    var currentScore: CanonicalScore = sourceScore
        private set

    var resolvedNoteIds: Set<String> = emptySet()
        private set

    var latestReport: ValidationReport = ScoreValidator.validate(currentScore, true, uncertainThreshold)
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun apply(command: CorrectionCommand): ValidationReport {
        val nextScore = executeOn(currentScore, command)
        val nextResolved = resolvedNoteIds.toMutableSet()
        when (command) {
            is CorrectionCommand.ChangePitch -> nextResolved.add(command.noteId)
            is CorrectionCommand.ShiftOctave -> nextResolved.add(command.noteId)
            is CorrectionCommand.SetAccidental -> nextResolved.add(command.noteId)
            is CorrectionCommand.ChangeDuration -> nextResolved.add(command.noteId)
            is CorrectionCommand.ConfirmNote -> nextResolved.add(command.noteId)
            is CorrectionCommand.DeleteNote -> nextResolved.add(command.noteId)
            is CorrectionCommand.AddNote -> nextResolved.add(command.note.id)
        }
        undoStack.addLast(currentScore to resolvedNoteIds)
        redoStack.clear()
        currentScore = nextScore
        resolvedNoteIds = nextResolved
        latestReport = revalidate()
        return latestReport
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        redoStack.addLast(currentScore to resolvedNoteIds)
        val (prevScore, prevResolved) = undoStack.removeLast()
        currentScore = prevScore
        resolvedNoteIds = prevResolved
        latestReport = revalidate()
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        undoStack.addLast(currentScore to resolvedNoteIds)
        val (nextScore, nextResolved) = redoStack.removeLast()
        currentScore = nextScore
        resolvedNoteIds = nextResolved
        latestReport = revalidate()
        return true
    }

    fun computeDiff(): List<NoteDiffEntry> {
        val srcMap = LinkedHashMap<String, Pair<Int, CanonicalNote>>()
        sourceScore.measures.forEach { m -> m.notes.forEach { srcMap[it.id] = m.number to it } }
        val curMap = LinkedHashMap<String, Pair<Int, CanonicalNote>>()
        currentScore.measures.forEach { m -> m.notes.forEach { curMap[it.id] = m.number to it } }

        val diffs = mutableListOf<NoteDiffEntry>()
        for ((id, srcPair) in srcMap) {
            val curPair = curMap[id]
            if (curPair == null) {
                diffs.add(NoteDiffEntry(id, srcPair.first, "DELETED", summarize(srcPair.second), "removed"))
            } else {
                val s = srcPair.second
                val c = curPair.second
                val pitchOrRhythmChanged = s.pitch != c.pitch || s.accidental != c.accidental ||
                    kotlin.math.abs(s.durationBeats - c.durationBeats) > 1e-4 || s.isRest != c.isRest
                if (pitchOrRhythmChanged) {
                    diffs.add(NoteDiffEntry(id, curPair.first, "MODIFIED", summarize(s), summarize(c)))
                } else if (!s.userVerified && c.userVerified) {
                    diffs.add(NoteDiffEntry(id, curPair.first, "VERIFIED", summarize(s), "${summarize(c)} ✓"))
                }
            }
        }
        for ((id, curPair) in curMap) {
            if (!srcMap.containsKey(id)) {
                diffs.add(NoteDiffEntry(id, curPair.first, "ADDED", "absent", summarize(curPair.second)))
            }
        }
        return diffs
    }

    private fun revalidate(): ValidationReport {
        val raw = ScoreValidator.validate(currentScore, checkXmlRoundtrip = true, uncertainThreshold = uncertainThreshold)
        // Suppress ONLY soft uncertainty warnings for already-resolved note IDs; never hide hard errors like DUPLICATE_NOTE!
        val filtered = raw.issues.filter { issue ->
            val isSoftUncertain = issue.code in setOf("RH_UNCERTAIN_NOTE", "LH_UNCERTAIN_NOTE", "UNCERTAIN_REST")
            !(isSoftUncertain && issue.noteId != null && issue.noteId in resolvedNoteIds)
        }
        val uncertainRemaining = filtered.count { it.code in setOf("RH_UNCERTAIN_NOTE", "LH_UNCERTAIN_NOTE", "UNCERTAIN_REST") }
        return raw.copy(issues = filtered, uncertainNoteCount = uncertainRemaining)
    }

    private fun executeOn(score: CanonicalScore, cmd: CorrectionCommand): CanonicalScore {
        return score.copy(
            measures = score.measures.map { m ->
                when (cmd) {
                    is CorrectionCommand.ChangePitch -> m.copy(
                        notes = m.notes.map { n ->
                            if (n.id == cmd.noteId) n.copy(
                                pitch = cmd.newPitch,
                                isRest = false,
                                accidental = alterToAccidental(cmd.newPitch.alter),
                                confidence = 1.0f,
                                isUncertain = false,
                                userVerified = true
                            ) else n
                        }
                    )
                    is CorrectionCommand.ShiftOctave -> m.copy(
                        notes = m.notes.map { n ->
                            if (n.id == cmd.noteId && n.pitch != null) {
                                val nextOct = (n.pitch.octave + cmd.octaveDelta).coerceIn(0, 8)
                                n.copy(
                                    pitch = n.pitch.copy(octave = nextOct),
                                    confidence = 1.0f,
                                    isUncertain = false,
                                    userVerified = true
                                )
                            } else n
                        }
                    )
                    is CorrectionCommand.SetAccidental -> m.copy(
                        notes = m.notes.map { n ->
                            if (n.id == cmd.noteId && n.pitch != null) {
                                val nextAlter = cmd.accidental.alterValue ?: 0
                                n.copy(
                                    pitch = n.pitch.copy(alter = nextAlter),
                                    accidental = cmd.accidental,
                                    confidence = 1.0f,
                                    isUncertain = false,
                                    userVerified = true
                                )
                            } else n
                        }
                    )
                    is CorrectionCommand.ChangeDuration -> m.copy(
                        notes = m.notes.map { n ->
                            if (n.id == cmd.noteId) {
                                val safeDur = cmd.durationBeats.coerceIn(0.125, 16.0)
                                val (t, d) = CanonicalNoteType.decomposeDuration(safeDur)
                                n.copy(
                                    durationBeats = safeDur,
                                    noteType = t,
                                    dotCount = d,
                                    confidence = 1.0f,
                                    isUncertain = false,
                                    userVerified = true
                                )
                            } else n
                        }
                    )
                    is CorrectionCommand.DeleteNote -> m.copy(notes = m.notes.filterNot { it.id == cmd.noteId })
                    is CorrectionCommand.AddNote -> if (m.number == cmd.measureNumber) {
                        val ensured = cmd.note.copy(
                            id = cmd.note.id.ifBlank { "edit_${UUID.randomUUID().toString().take(8)}" },
                            confidence = 1.0f,
                            isUncertain = false,
                            userVerified = true
                        )
                        m.copy(notes = (m.notes + ensured).sortedWith(compareBy({ it.startBeat }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) })))
                    } else m
                    is CorrectionCommand.ConfirmNote -> m.copy(
                        notes = m.notes.map { n ->
                            if (n.id == cmd.noteId) n.copy(confidence = 1.0f, isUncertain = false, userVerified = true) else n
                        }
                    )
                }
            }
        )
    }

    private fun alterToAccidental(alter: Int): CanonicalAccidental = when (alter) {
        2 -> CanonicalAccidental.DOUBLE_SHARP
        1 -> CanonicalAccidental.SHARP
        0 -> CanonicalAccidental.NATURAL
        -1 -> CanonicalAccidental.FLAT
        -2 -> CanonicalAccidental.DOUBLE_FLAT
        else -> CanonicalAccidental.NONE
    }

    private fun summarize(n: CanonicalNote): String {
        val label = if (n.isRest || n.pitch == null) "Rest" else n.pitch.label
        val acc = if (n.accidental != CanonicalAccidental.NONE) " (${n.accidental.symbol})" else ""
        return "$label$acc @${n.startBeat} [${n.durationBeats}b]"
    }
}
