package ai.core.pipeline

import ai.core.music_data.*
import com.example.music.model.*

/**
 * Clean single API boundary mapping between the independent `AI/` CanonicalScore IR
 * and Piano Studio's `ScoreDocument` model used by Score Studio, Piano Player, Waterfall,
 * and Virtual Hands. Keeps `AI/` completely decoupled from UI and database layers.
 */
object CanonicalScoreAdapter {

    fun toScoreDocument(score: CanonicalScore): ScoreDocument {
        val format = when (score.sourceKind) {
            CanonicalSourceKind.MUSIC_XML, CanonicalSourceKind.MXL -> ScoreFormat.MUSIC_XML
            CanonicalSourceKind.MIDI -> ScoreFormat.MIDI
            CanonicalSourceKind.PDF_VECTOR, CanonicalSourceKind.PDF_SCANNED, CanonicalSourceKind.PDF_HYBRID -> ScoreFormat.PDF_REFERENCE
            CanonicalSourceKind.IMAGE_OMR, CanonicalSourceKind.VIDEO_SHEET_FRAME -> ScoreFormat.IMAGE_REFERENCE
            CanonicalSourceKind.AUDIO, CanonicalSourceKind.VIDEO_AUDIO -> ScoreFormat.MIDI
        }

        val measures = score.measures.map { m ->
            ScoreMeasure(
                number = m.number,
                notes = m.notes.map { n ->
                    ScoreNote(
                        id = n.id,
                        pitch = n.pitch?.let { Pitch(it.step, it.alter, it.octave) },
                        isRest = n.isRest,
                        hand = if (n.hand == CanonicalHand.RIGHT) Hand.RIGHT else Hand.LEFT,
                        staff = n.staff,
                        voice = n.voice,
                        startBeatInMeasure = n.startBeat,
                        durationBeats = n.durationBeats,
                        noteType = NoteType.fromXml(n.noteType.xmlName),
                        dotted = n.dotCount > 0,
                        accidental = mapAccidental(n.accidental),
                        tieStart = n.tieStart,
                        tieStop = n.tieStop,
                        chordWithPrevious = n.chordWithPrevious,
                        finger = n.finger,
                        velocity = n.velocity,
                        isGrace = n.isGrace,
                        confidence = n.confidence,
                        isUncertain = n.isUncertain,
                        tupletActual = n.tupletActual,
                        tupletNormal = n.tupletNormal,
                        dotCount = n.dotCount,
                        clef = n.clef?.let { mapClef(it) },
                        slurStart = n.slurStart,
                        slurStop = n.slurStop,
                        articulation = n.articulation,
                        dynamicMark = n.dynamicMark,
                        userVerified = n.userVerified
                    )
                },
                keySignature = m.keySignature?.let { KeySignature(it.fifths, it.mode) },
                timeSignature = m.timeSignature?.let { TimeSignature(it.beats, it.beatType) },
                tempoBpm = m.tempoBpm,
                repeatStart = m.repeatStart,
                repeatEnd = m.repeatEnd,
                repeatTimes = m.repeatTimes,
                endingNumbers = m.endingNumbers,
                endingStop = m.endingStop,
                navigationMarker = m.navigationMarker,
                isPickup = m.isPickup,
                actualDurationBeats = m.actualDurationBeats,
                clefChanges = m.clefChanges.mapValues { (_, c) -> mapClef(c) }
            )
        }

        val pedals = score.pedalEvents.map { p ->
            PedalEvent(
                beatGlobal = p.globalBeat,
                isDown = p.isDown,
                pedalType = when (p.pedalType) {
                    CanonicalPedalType.SUSTAIN -> PedalType.SUSTAIN
                    CanonicalPedalType.SOSTENUTO -> PedalType.SOSTENUTO
                    CanonicalPedalType.UNA_CORDA -> PedalType.UNA_CORDA
                }
            )
        }

        return ScoreDocument(
            id = score.id,
            title = score.title,
            composer = score.composer,
            keySignature = KeySignature(score.keySignature.fifths, score.keySignature.mode),
            timeSignature = TimeSignature(score.timeSignature.beats, score.timeSignature.beatType),
            tempoBpm = score.tempoBpm,
            measures = measures,
            pedalEvents = pedals,
            sourceFormat = format,
            isEditable = true,
            pageCount = score.pageCount,
            isAiArrangement = false,
            sourceProvenance = "${score.sourceEngine} (${score.sourceKind.name})"
        )
    }

    fun fromScoreDocument(doc: ScoreDocument): CanonicalScore {
        val kind = when (doc.sourceFormat) {
            ScoreFormat.MUSIC_XML -> CanonicalSourceKind.MUSIC_XML
            ScoreFormat.MIDI -> CanonicalSourceKind.MIDI
            ScoreFormat.PDF_REFERENCE -> CanonicalSourceKind.PDF_SCANNED
            ScoreFormat.IMAGE_REFERENCE -> CanonicalSourceKind.IMAGE_OMR
        }
        val measures = doc.measures.map { m ->
            CanonicalMeasure(
                number = m.number,
                notes = m.notes.map { n ->
                    CanonicalNote(
                        id = n.id,
                        pitch = n.pitch?.let { CanonicalPitch(it.step, it.alter, it.octave) },
                        isRest = n.isRest,
                        hand = if (n.hand == Hand.RIGHT) CanonicalHand.RIGHT else CanonicalHand.LEFT,
                        staff = n.staff,
                        voice = n.voice,
                        startBeat = n.startBeatInMeasure,
                        durationBeats = n.durationBeats,
                        noteType = CanonicalNoteType.fromXml(n.noteType.xmlName),
                        dotCount = n.effectiveDotCount,
                        accidental = mapAccidentalReverse(n.accidental),
                        tieStart = n.tieStart,
                        tieStop = n.tieStop,
                        chordWithPrevious = n.chordWithPrevious,
                        tupletActual = n.tupletActual,
                        tupletNormal = n.tupletNormal,
                        isGrace = n.isGrace,
                        clef = n.clef?.let { mapClefReverse(it) },
                        velocity = n.velocity,
                        finger = n.finger,
                        articulation = n.articulation,
                        dynamicMark = n.dynamicMark,
                        slurStart = n.slurStart,
                        slurStop = n.slurStop,
                        confidence = n.confidence,
                        isUncertain = n.isUncertain,
                        userVerified = n.userVerified
                    )
                },
                keySignature = m.keySignature?.let { CanonicalKeySig(it.fifths, it.mode) },
                timeSignature = m.timeSignature?.let { CanonicalTimeSig(it.beats, it.beatType) },
                tempoBpm = m.tempoBpm,
                isPickup = m.isPickup,
                actualDurationBeats = m.actualDurationBeats,
                repeatStart = m.repeatStart,
                repeatEnd = m.repeatEnd,
                repeatTimes = m.repeatTimes,
                endingNumbers = m.endingNumbers,
                endingStop = m.endingStop,
                navigationMarker = m.navigationMarker,
                clefChanges = m.clefChanges.mapValues { (_, c) -> mapClefReverse(c) }
            )
        }
        val pedals = doc.pedalEvents.map { p ->
            CanonicalPedalEvent(
                globalBeat = p.beatGlobal,
                isDown = p.isDown,
                pedalType = when (p.pedalType) {
                    PedalType.SUSTAIN -> CanonicalPedalType.SUSTAIN
                    PedalType.SOSTENUTO -> CanonicalPedalType.SOSTENUTO
                    PedalType.UNA_CORDA -> CanonicalPedalType.UNA_CORDA
                }
            )
        }
        return CanonicalScore(
            id = doc.id,
            title = doc.title,
            composer = doc.composer,
            keySignature = CanonicalKeySig(doc.keySignature.fifths, doc.keySignature.mode),
            timeSignature = CanonicalTimeSig(doc.timeSignature.beats, doc.timeSignature.beatType),
            tempoBpm = doc.tempoBpm,
            measures = measures,
            pedalEvents = pedals,
            sourceKind = kind,
            sourceEngine = doc.sourceProvenance.ifBlank { "AI Trans" },
            pageCount = doc.pageCount
        )
    }

    private fun mapAccidental(a: CanonicalAccidental): Accidental = when (a) {
        CanonicalAccidental.NONE -> Accidental.NONE
        CanonicalAccidental.SHARP -> Accidental.SHARP
        CanonicalAccidental.FLAT -> Accidental.FLAT
        CanonicalAccidental.NATURAL -> Accidental.NATURAL
        CanonicalAccidental.DOUBLE_SHARP -> Accidental.DOUBLE_SHARP
        CanonicalAccidental.DOUBLE_FLAT -> Accidental.DOUBLE_FLAT
    }

    private fun mapAccidentalReverse(a: Accidental): CanonicalAccidental = when (a) {
        Accidental.NONE -> CanonicalAccidental.NONE
        Accidental.SHARP -> CanonicalAccidental.SHARP
        Accidental.FLAT -> CanonicalAccidental.FLAT
        Accidental.NATURAL -> CanonicalAccidental.NATURAL
        Accidental.DOUBLE_SHARP -> CanonicalAccidental.DOUBLE_SHARP
        Accidental.DOUBLE_FLAT -> CanonicalAccidental.DOUBLE_FLAT
    }

    private fun mapClef(c: CanonicalClef): Clef = when (c) {
        CanonicalClef.TREBLE -> Clef.TREBLE
        CanonicalClef.BASS -> Clef.BASS
        CanonicalClef.ALTO -> Clef.ALTO
        CanonicalClef.TENOR -> Clef.TENOR
    }

    private fun mapClefReverse(c: Clef): CanonicalClef = when (c) {
        Clef.TREBLE -> CanonicalClef.TREBLE
        Clef.BASS -> CanonicalClef.BASS
        Clef.ALTO -> CanonicalClef.ALTO
        Clef.TENOR -> CanonicalClef.TENOR
    }
}
