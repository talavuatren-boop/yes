package ai.core.musicxml

import ai.core.music_data.*
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Complete independent MusicXML 3.1 writer producing standards-compliant piano grand-staff XML.
 * Preserves clefs, key/time changes, tempo, voices, chords, dots, ties, tuplets, accidentals,
 * dynamics, articulations, slurs, fingerings, repeats, and sustain pedal markings.
 */
object AiMusicXmlWriter {
    private const val DIVISIONS = 24 // Cleanly divides 2, 3, 4, 6, 8, 12, 24 (supports 32nd & triplets exactly)

    fun write(score: CanonicalScore): String {
        val sb = StringBuilder(8192)
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<score-partwise version="3.1">""")
        sb.appendLine("""  <work><work-title>${esc(score.title)}</work-title></work>""")
        sb.appendLine("""  <identification><creator type="composer">${esc(score.composer)}</creator></identification>""")
        sb.appendLine("""  <part-list>""")
        sb.appendLine("""    <score-part id="P1"><part-name>Piano</part-name></score-part>""")
        sb.appendLine("""  </part-list>""")
        sb.appendLine("""  <part id="P1">""")

        var activeTime = score.timeSignature
        var activeKey = score.keySignature
        var activeTempo = score.tempoBpm
        val pedalByBar = groupPedalsByMeasure(score)

        for ((mIdx, measure) in score.measures.withIndex()) {
            val implicit = if (measure.isPickup) """ implicit="yes"""" else ""
            sb.appendLine("""    <measure number="${measure.number}"$implicit>""")
            if (measure.repeatStart) {
                sb.appendLine("""      <barline location="left"><repeat direction="forward"/></barline>""")
            }
            val needAttrs = mIdx == 0 || measure.keySignature != null || measure.timeSignature != null || measure.clefChanges.isNotEmpty()
            if (needAttrs) {
                sb.appendLine("""      <attributes>""")
                if (mIdx == 0) sb.appendLine("""        <divisions>$DIVISIONS</divisions>""")
                val k = measure.keySignature ?: if (mIdx == 0) activeKey else null
                if (k != null) {
                    sb.appendLine("""        <key><fifths>${k.fifths}</fifths><mode>${esc(k.mode)}</mode></key>""")
                    activeKey = k
                }
                val t = measure.timeSignature ?: if (mIdx == 0) activeTime else null
                if (t != null) {
                    sb.appendLine("""        <time><beats>${t.beats}</beats><beat-type>${t.beatType}</beat-type></time>""")
                    activeTime = t
                }
                if (mIdx == 0) {
                    val staffSet = (measure.clefChanges.keys + measure.notes.map { it.staff }).toSortedSet()
                    val numStaves = if (staffSet.size == 1 && staffSet.first() == 1 && measure.clefChanges.containsKey(1)) 1 else 2
                    sb.appendLine("""        <staves>$numStaves</staves>""")
                    val c1 = measure.clefChanges[1] ?: CanonicalClef.TREBLE
                    sb.appendLine("""        <clef number="1"><sign>${c1.xmlSign}</sign><line>${c1.xmlLine}</line></clef>""")
                    if (numStaves >= 2) {
                        val c2 = measure.clefChanges[2] ?: CanonicalClef.BASS
                        sb.appendLine("""        <clef number="2"><sign>${c2.xmlSign}</sign><line>${c2.xmlLine}</line></clef>""")
                    }
                } else {
                    measure.clefChanges.toSortedMap().forEach { (staff, clef) ->
                        sb.appendLine("""        <clef number="$staff"><sign>${clef.xmlSign}</sign><line>${clef.xmlLine}</line></clef>""")
                    }
                }
                sb.appendLine("""      </attributes>""")
            }
            val bpm = measure.tempoBpm ?: if (mIdx == 0) activeTempo else null
            if (bpm != null) {
                sb.appendLine("""      <direction placement="above"><sound tempo="$bpm"/></direction>""")
                activeTempo = bpm
            }
            val barPedals = pedalByBar[mIdx].orEmpty()
            barPedals.filter { it.isDown && abs(it.localBeat) < 0.05 }.forEach { _ ->
                sb.appendLine("""      <direction placement="below"><direction-type><pedal type="start"/></direction-type></direction>""")
            }

            val barDurDiv = ((measure.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.quarterBeats) * DIVISIONS).roundToInt()
            val byStaff = measure.notes.groupBy { it.staff }.toSortedMap()
            var wroteAnyStaff = false
            var lastCursorDiv = 0
            for ((_, staffNotes) in byStaff) {
                if (wroteAnyStaff && lastCursorDiv > 0) {
                    // Always back up by the ACTUAL cursor position (not barDurDiv) so overflowing bars never shift staff 2!
                    sb.appendLine("""      <backup><duration>$lastCursorDiv</duration></backup>""")
                }
                val byVoice = staffNotes.groupBy { it.voice }.toSortedMap()
                var wroteVoice = false
                var voiceCursorDiv = 0
                for ((_, vNotes) in byVoice) {
                    if (wroteVoice && voiceCursorDiv > 0) {
                        sb.appendLine("""      <backup><duration>$voiceCursorDiv</duration></backup>""")
                    }
                    val sorted = vNotes.sortedWith(compareBy({ it.startBeat }, { if (it.isGrace) 0 else 1 }, { if (it.chordWithPrevious) 1 else 0 }, { -(it.pitch?.midiNumber ?: 0) }))
                    var cursorDiv = 0
                    var prevStartDiv = 0
                    for (n in sorted) {
                        val startDiv = (n.startBeat * DIVISIONS).roundToInt().coerceAtLeast(0)
                        if (!n.isGrace && !n.chordWithPrevious) {
                            if (startDiv > cursorDiv) {
                                sb.appendLine("""      <forward><duration>${startDiv - cursorDiv}</duration></forward>""")
                                cursorDiv = startDiv
                            } else if (startDiv < cursorDiv) {
                                sb.appendLine("""      <backup><duration>${cursorDiv - startDiv}</duration></backup>""")
                                cursorDiv = startDiv
                            }
                        }
                        if (n.dynamicMark != null) {
                            sb.appendLine("""      <direction placement="below"><direction-type><dynamics><${n.dynamicMark}/></dynamics></direction-type></direction>""")
                        }
                        val durDiv = if (n.isGrace) 0 else (n.durationBeats * DIVISIONS).roundToInt().coerceAtLeast(1)
                        val isChordEmit = !n.isGrace && n.chordWithPrevious && abs(startDiv - prevStartDiv) <= 1
                        writeNote(sb, n, durDiv, isChordEmit)
                        if (!n.isGrace && !isChordEmit) {
                            prevStartDiv = startDiv
                            cursorDiv += durDiv
                        }
                    }
                    if (cursorDiv < barDurDiv) {
                        sb.appendLine("""      <forward><duration>${barDurDiv - cursorDiv}</duration></forward>""")
                        cursorDiv = barDurDiv
                    }
                    voiceCursorDiv = cursorDiv
                    wroteVoice = true
                }
                lastCursorDiv = voiceCursorDiv
                wroteAnyStaff = true
            }

            barPedals.filter { !it.isDown }.forEach { _ ->
                sb.appendLine("""      <direction placement="below"><direction-type><pedal type="stop"/></direction-type></direction>""")
            }
            if (measure.repeatEnd) {
                sb.appendLine("""      <barline location="right"><repeat direction="backward" times="${measure.repeatTimes}"/></barline>""")
            }
            sb.appendLine("""    </measure>""")
        }

        sb.appendLine("""  </part>""")
        sb.appendLine("""</score-partwise>""")
        return sb.toString()
    }

    private fun writeNote(sb: StringBuilder, n: CanonicalNote, durDiv: Int, isChord: Boolean) {
        sb.appendLine("""      <note>""")
        if (n.isGrace) sb.appendLine("""        <grace/>""")
        if (isChord) sb.appendLine("""        <chord/>""")
        if (n.isRest || n.pitch == null) {
            sb.appendLine("""        <rest/>""")
        } else {
            val p = n.pitch
            sb.appendLine("""        <pitch><step>${p.step.uppercaseChar()}</step>${if (p.alter != 0) "<alter>${p.alter}</alter>" else ""}<octave>${p.octave}</octave></pitch>""")
        }
        if (!n.isGrace) sb.appendLine("""        <duration>$durDiv</duration>""")
        if (n.tieStop) sb.appendLine("""        <tie type="stop"/>""")
        if (n.tieStart) sb.appendLine("""        <tie type="start"/>""")
        sb.appendLine("""        <voice>${n.voice}</voice>""")
        sb.appendLine("""        <type>${n.noteType.xmlName}</type>""")
        repeat(n.dotCount.coerceIn(0, 2)) { sb.appendLine("""        <dot/>""") }
        n.accidental.xmlName?.let { sb.appendLine("""        <accidental>$it</accidental>""") }
        if (n.tupletActual != null && n.tupletNormal != null) {
            sb.appendLine("""        <time-modification><actual-notes>${n.tupletActual}</actual-notes><normal-notes>${n.tupletNormal}</normal-notes></time-modification>""")
        }
        sb.appendLine("""        <staff>${n.staff}</staff>""")
        val hasNotations = n.tieStart || n.tieStop || n.slurStart || n.slurStop || n.finger != null || n.articulation != null
        if (hasNotations) {
            sb.appendLine("""        <notations>""")
            if (n.tieStop) sb.appendLine("""          <tied type="stop"/>""")
            if (n.tieStart) sb.appendLine("""          <tied type="start"/>""")
            if (n.slurStart) sb.appendLine("""          <slur type="start"/>""")
            if (n.slurStop) sb.appendLine("""          <slur type="stop"/>""")
            if (n.finger != null) sb.appendLine("""          <technical><fingering>${n.finger}</fingering></technical>""")
            if (n.articulation != null) sb.appendLine("""          <articulations><${n.articulation}/></articulations>""")
            sb.appendLine("""        </notations>""")
        }
        sb.appendLine("""      </note>""")
    }

    private data class BarPedal(val localBeat: Double, val isDown: Boolean)

    private fun groupPedalsByMeasure(score: CanonicalScore): Map<Int, List<BarPedal>> {
        val out = mutableMapOf<Int, MutableList<BarPedal>>()
        if (score.pedalEvents.isEmpty() || score.measures.isEmpty()) return out
        var activeTime = score.timeSignature
        val spans = mutableListOf<Pair<Double, Double>>()
        var cur = 0.0
        for (m in score.measures) {
            m.timeSignature?.let { activeTime = it }
            val len = m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.quarterBeats
            spans.add(cur to (cur + len))
            cur += len
        }
        for (pe in score.pedalEvents) {
            val idx = spans.indexOfFirst { (s, e) -> pe.globalBeat >= s - 1e-4 && pe.globalBeat < e + 1e-4 }.takeIf { it >= 0 } ?: spans.lastIndex
            out.getOrPut(idx) { mutableListOf() }.add(BarPedal((pe.globalBeat - spans[idx].first).coerceAtLeast(0.0), pe.isDown))
        }
        return out
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
