package com.example.music.xml

import com.example.music.model.*
import kotlin.math.roundToInt

object MusicXmlSerializer {

    private const val DIVISIONS = 480 // Exact integer ticks for 32nds (60), double-dots (105/210/420/840), triplets (40/80/160/320), quintuplets (48/96)

    fun serialize(score: ScoreDocument): String {
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 3.1 Partwise//EN" "http://www.musicxml.org/dtds/partwise.dtd">""")
        sb.appendLine("""<score-partwise version="3.1">""")
        sb.appendLine("""  <work><work-title>${escapeXml(score.title)}</work-title></work>""")
        sb.appendLine("""  <identification>""")
        sb.appendLine("""    <creator type="composer">${escapeXml(score.composer)}</creator>""")
        sb.appendLine("""    <encoding><software>${if (score.isAiArrangement) "Piano Studio AI Arrangement" else "Piano Studio"}</software></encoding>""")
        sb.appendLine("""    <miscellaneous><miscellaneous-field name="provenance">${escapeXml(score.sourceProvenance)}</miscellaneous-field></miscellaneous>""")
        sb.appendLine("""  </identification>""")
        sb.appendLine("""  <part-list>""")
        sb.appendLine("""    <score-part id="P1"><part-name>Piano</part-name></score-part>""")
        sb.appendLine("""  </part-list>""")
        sb.appendLine("""  <part id="P1">""")

        val timelines = score.measureTimelines
        var activeTime = score.timeSignature
        score.measures.forEachIndexed { index, measure ->
            val prevMeasure = score.measures.getOrNull(index - 1)
            val nextMeasure = score.measures.getOrNull(index + 1)
            val mStartBeat = timelines.getOrNull(index)?.startBeatGlobal ?: 0.0
            val implicitAttr = if (measure.isPickup) """ implicit="yes"""" else ""
            sb.appendLine("""    <measure number="${measure.number}"$implicitAttr>""")

            val startEndingHere = measure.endingNumbers.isNotEmpty() &&
                (prevMeasure == null || prevMeasure.endingStop || prevMeasure.endingNumbers != measure.endingNumbers)
            if (measure.repeatStart || startEndingHere) {
                sb.appendLine("""      <barline location="left">""")
                if (measure.repeatStart) {
                    sb.appendLine("""        <repeat direction="forward"/>""")
                }
                if (startEndingHere) {
                    sb.appendLine("""        <ending number="${measure.endingNumbers.joinToString(",")}" type="start"/>""")
                }
                sb.appendLine("""      </barline>""")
            }

            val emitAttributes = index == 0 || measure.keySignature != null || measure.timeSignature != null || measure.clefChanges.isNotEmpty()
            if (emitAttributes) {
                sb.appendLine("""      <attributes>""")
                if (index == 0) {
                    sb.appendLine("""        <divisions>$DIVISIONS</divisions>""")
                }
                val k = measure.keySignature ?: if (index == 0) score.keySignature else null
                if (k != null) {
                    sb.appendLine("""        <key><fifths>${k.fifths}</fifths><mode>${escapeXml(k.mode)}</mode></key>""")
                }
                val t = measure.timeSignature ?: if (index == 0) score.timeSignature else null
                if (t != null) {
                    activeTime = t
                    sb.appendLine("""        <time><beats>${t.beats}</beats><beat-type>${t.beatType}</beat-type></time>""")
                }
                if (index == 0) {
                    sb.appendLine("""        <staves>2</staves>""")
                    val c1 = measure.clefChanges[1] ?: Clef.TREBLE
                    val c2 = measure.clefChanges[2] ?: Clef.BASS
                    sb.appendLine("""        <clef number="1">${clefXml(c1)}</clef>""")
                    sb.appendLine("""        <clef number="2">${clefXml(c2)}</clef>""")
                } else {
                    measure.clefChanges.forEach { (sNum, clf) ->
                        sb.appendLine("""        <clef number="$sNum">${clefXml(clf)}</clef>""")
                    }
                }
                sb.appendLine("""      </attributes>""")
            }

            val tempo = measure.tempoBpm ?: if (index == 0) score.tempoBpm else null
            if (tempo != null) {
                sb.appendLine("""      <direction placement="above"><direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>$tempo</per-minute></metronome></direction-type><sound tempo="$tempo"/></direction>""")
            }
            if (!measure.navigationMarker.isNullOrBlank()) {
                sb.appendLine("""      <direction placement="above"><direction-type><words font-style="italic">${escapeXml(measure.navigationMarker)}</words></direction-type></direction>""")
            }

            val mDur = measure.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.measureQuarterBeats
            val measureTicks = (mDur * DIVISIONS).roundToInt().coerceAtLeast(1)
            val mPedals = score.pedalEvents.filter {
                it.beatGlobal >= mStartBeat - 0.02 && it.beatGlobal < mStartBeat + mDur - 0.01
            }
            for (ped in mPedals) {
                val offsetTicks = ((ped.beatGlobal - mStartBeat) * DIVISIONS).roundToInt().coerceIn(0, measureTicks)
                when (ped.pedalType) {
                    PedalType.SUSTAIN -> {
                        val pType = if (ped.isDown) "start" else "stop"
                        sb.appendLine("""      <direction placement="below"><direction-type><pedal type="$pType" line="yes" sign="yes"/></direction-type><offset>$offsetTicks</offset></direction>""")
                    }
                    PedalType.SOSTENUTO -> {
                        val pType = if (ped.isDown) "start" else "stop"
                        sb.appendLine("""      <direction placement="below"><direction-type><pedal type="$pType" sostenuto="yes" line="yes" sign="yes"/></direction-type><offset>$offsetTicks</offset></direction>""")
                    }
                    PedalType.UNA_CORDA -> {
                        val words = if (ped.isDown) "una corda" else "tre corde"
                        sb.appendLine("""      <direction placement="below"><direction-type><words font-style="italic">$words</words></direction-type><offset>$offsetTicks</offset></direction>""")
                    }
                }
            }

            val rightNotes = measure.notes.filter { it.hand == Hand.RIGHT }
            val leftNotes = measure.notes.filter { it.hand == Hand.LEFT }
            val rhVoices = rightNotes.map { it.voice }.toSet()

            appendStaffNotes(sb, rightNotes, staff = 1, baseVoice = 1, reservedVoices = emptySet(), measureTicks = measureTicks)
            if (leftNotes.isNotEmpty()) {
                sb.appendLine("""      <backup><duration>$measureTicks</duration></backup>""")
                appendStaffNotes(sb, leftNotes, staff = 2, baseVoice = 2, reservedVoices = rhVoices, measureTicks = measureTicks)
            }

            val stopEndingHere = measure.endingNumbers.isNotEmpty() &&
                (measure.endingStop || nextMeasure == null || nextMeasure.endingNumbers != measure.endingNumbers)
            if (stopEndingHere || measure.repeatEnd) {
                sb.appendLine("""      <barline location="right">""")
                if (stopEndingHere) {
                    val stopType = if (measure.repeatEnd) "stop" else "discontinue"
                    sb.appendLine("""        <ending number="${measure.endingNumbers.joinToString(",")}" type="$stopType"/>""")
                }
                if (measure.repeatEnd) {
                    val timesAttr = if (measure.repeatTimes > 2) """ times="${measure.repeatTimes}"""" else ""
                    sb.appendLine("""        <repeat direction="backward"$timesAttr/>""")
                }
                sb.appendLine("""      </barline>""")
            }

            sb.appendLine("""    </measure>""")
        }

        sb.appendLine("""  </part>""")
        sb.appendLine("""</score-partwise>""")
        return sb.toString()
    }

    private fun appendStaffNotes(
        sb: StringBuilder,
        notes: List<ScoreNote>,
        staff: Int,
        baseVoice: Int,
        reservedVoices: Set<Int>,
        measureTicks: Int
    ) {
        if (notes.isEmpty()) return
        val maxReserved = (reservedVoices.maxOrNull() ?: 0).coerceAtLeast(baseVoice - 1)
        val byVoice = notes.groupBy { it.voice }.toSortedMap()
        var voiceOffset = 0
        var prevCursorTicks = 0

        byVoice.entries.forEachIndexed { vIdx, (origVoice, voiceNotes) ->
            val xmlVoice = if (origVoice !in reservedVoices && origVoice > 0) {
                origVoice
            } else {
                maxReserved + 1 + voiceOffset++
            }
            if (vIdx > 0 && prevCursorTicks > 0) {
                sb.appendLine("""      <backup><duration>$prevCursorTicks</duration></backup>""")
            }

            val sorted = voiceNotes.sortedWith(
                compareBy({ it.startBeatInMeasure }, { if (it.isGrace) 0 else 1 }, { -(it.pitch?.midiNumber ?: 0) })
            )
            var cursorTicks = 0
            var lastStartTicks = -1

            for (note in sorted) {
                val startTicks = (note.startBeatInMeasure * DIVISIONS).roundToInt().coerceIn(0, measureTicks)
                val isChord = startTicks == lastStartTicks && !note.isRest && !note.isGrace
                if (!isChord) {
                    if (startTicks > cursorTicks) {
                        val gap = startTicks - cursorTicks
                        sb.appendLine("""      <forward><duration>$gap</duration></forward>""")
                        cursorTicks = startTicks
                    } else if (startTicks < cursorTicks) {
                        val back = cursorTicks - startTicks
                        sb.appendLine("""      <backup><duration>$back</duration></backup>""")
                        cursorTicks = startTicks
                    }
                }
                val durTicks = (note.durationBeats * DIVISIONS).roundToInt().coerceAtLeast(1)
                val hasExplicitTuplet = note.tupletActual != null && note.tupletNormal != null &&
                    note.tupletActual > 0 && note.tupletNormal > 0 && note.tupletActual != note.tupletNormal
                val isTripletTick = !hasExplicitTuplet && !note.isGrace &&
                    (durTicks == 40 || durTicks == 80 || durTicks == 160 || durTicks == 320 || durTicks == 640)
                val dotCount = if (note.isGrace || hasExplicitTuplet || isTripletTick) 0 else note.effectiveDotCount

                if (!isChord && !note.dynamicMark.isNullOrBlank() && !note.isRest) {
                    sb.appendLine("""      <direction placement="below"><direction-type><dynamics><${note.dynamicMark}/></dynamics></direction-type></direction>""")
                }
                sb.appendLine("""      <note>""")
                if (note.isGrace) sb.appendLine("""        <grace slash="yes"/>""")
                if (isChord) sb.appendLine("""        <chord/>""")
                if (note.isRest || note.pitch == null) {
                    if (startTicks == 0 && durTicks >= measureTicks - 2) {
                        sb.appendLine("""        <rest measure="yes"/>""")
                    } else {
                        sb.appendLine("""        <rest/>""")
                    }
                } else {
                    sb.appendLine("""        <pitch>""")
                    sb.appendLine("""          <step>${note.pitch.step.uppercaseChar()}</step>""")
                    if (note.pitch.alter != 0) {
                        sb.appendLine("""          <alter>${note.pitch.alter}</alter>""")
                    }
                    sb.appendLine("""          <octave>${note.pitch.octave}</octave>""")
                    sb.appendLine("""        </pitch>""")
                }
                if (!note.isGrace) {
                    sb.appendLine("""        <duration>$durTicks</duration>""")
                }
                if (note.tieStop) sb.appendLine("""        <tie type="stop"/>""")
                if (note.tieStart) sb.appendLine("""        <tie type="start"/>""")
                sb.appendLine("""        <voice>$xmlVoice</voice>""")
                sb.appendLine("""        <type>${if (note.isGrace) "eighth" else note.noteType.xmlName}</type>""")
                repeat(dotCount) {
                    sb.appendLine("""        <dot/>""")
                }
                if ((hasExplicitTuplet || isTripletTick) && !note.isGrace) {
                    val actual = note.tupletActual ?: 3
                    val normal = note.tupletNormal ?: 2
                    sb.appendLine("""        <time-modification><actual-notes>$actual</actual-notes><normal-notes>$normal</normal-notes></time-modification>""")
                }
                val accText = when (note.accidental) {
                    Accidental.SHARP -> "sharp"
                    Accidental.FLAT -> "flat"
                    Accidental.NATURAL -> "natural"
                    Accidental.DOUBLE_SHARP -> "double-sharp"
                    Accidental.DOUBLE_FLAT -> "flat-flat"
                    Accidental.NONE -> null
                }
                if (accText != null && !note.isRest) sb.appendLine("""        <accidental>$accText</accidental>""")
                sb.appendLine("""        <staff>$staff</staff>""")
                if (note.finger != null || note.tieStart || note.tieStop || note.slurStart || note.slurStop || !note.articulation.isNullOrBlank()) {
                    sb.append("""        <notations>""")
                    if (note.tieStop) sb.append("""<tied type="stop"/>""")
                    if (note.tieStart) sb.append("""<tied type="start"/>""")
                    if (note.slurStop) sb.append("""<slur type="stop" number="1"/>""")
                    if (note.slurStart) sb.append("""<slur type="start" number="1"/>""")
                    when (note.articulation) {
                        "staccato" -> sb.append("""<articulations><staccato/></articulations>""")
                        "accent" -> sb.append("""<articulations><accent/></articulations>""")
                        "tenuto" -> sb.append("""<articulations><tenuto/></articulations>""")
                        "marcato" -> sb.append("""<articulations><strong-accent/></articulations>""")
                        "staccatissimo" -> sb.append("""<articulations><staccatissimo/></articulations>""")
                        "fermata" -> sb.append("""<fermata/>""")
                    }
                    if (note.finger != null) sb.append("""<technical><fingering>${note.finger}</fingering></technical>""")
                    sb.appendLine("""</notations>""")
                }
                sb.appendLine("""      </note>""")

                if (!isChord && !note.isGrace) {
                    lastStartTicks = startTicks
                    cursorTicks = (startTicks + durTicks).coerceAtMost(measureTicks)
                }
            }
            if (cursorTicks < measureTicks) {
                sb.appendLine("""      <forward><duration>${measureTicks - cursorTicks}</duration></forward>""")
                cursorTicks = measureTicks
            }
            prevCursorTicks = cursorTicks
        }
    }

    private fun clefXml(clef: Clef): String = when (clef) {
        Clef.TREBLE -> """<sign>G</sign><line>2</line>"""
        Clef.BASS -> """<sign>F</sign><line>4</line>"""
        Clef.ALTO -> """<sign>C</sign><line>3</line>"""
        Clef.TENOR -> """<sign>C</sign><line>4</line>"""
    }

    private fun escapeXml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
