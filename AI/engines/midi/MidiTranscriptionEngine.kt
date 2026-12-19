package ai.engines.midi

import ai.core.music_data.*
import ai.notation.MeasureAccidentalTracker
import ai.notation.RhythmReconstructor
import ai.postprocessing.ScorePostProcessor
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Independent MIDI parser & encoder supporting SMF Format 0/1/2 and RIFF RMID containers:
 * - Captures all mid-score Tempo, Time Signature, and Key Signature meta events.
 * - Preserves variable measure lengths accurately across meter changes (e.g. 4/4 -> 3/4 -> 6/8).
 * - Filters drum channel 10, ultra-soft ghost notes (< 18 velocity), micro-glitches (< 30 ms), and exact duplicates.
 * - Splits cross-barline notes into properly tied segments without redundant printed accidentals.
 * - Preserves Sustain (CC64), Sostenuto (CC66), and Una Corda (CC67) pedal events.
 */
object MidiTranscriptionEngine {

    private data class RawMidiNote(
        val midi: Int,
        val startTick: Long,
        val endTick: Long,
        val velocity: Int,
        val channel: Int,
        val trackIndex: Int
    )

    private data class TempoEvent(val tick: Long, val bpm: Int)
    private data class TimeEvent(val tick: Long, val timeSig: CanonicalTimeSig)
    private data class KeyEvent(val tick: Long, val keySig: CanonicalKeySig)
    private data class RawPedal(val tick: Long, val isDown: Boolean, val type: CanonicalPedalType)

    private data class MeasureSpan(
        val number: Int,
        val startTick: Long,
        val endTick: Long,
        val startBeat: Double,
        val durationBeats: Double,
        val timeSig: CanonicalTimeSig?,
        val keySig: CanonicalKeySig?,
        val tempoBpm: Int?
    )

    fun parseBytes(rawBytes: ByteArray, fileName: String): CanonicalScore {
        val bytes = unwrapRmid(rawBytes)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        if (bytes.size < 14) throw IllegalArgumentException("MIDI file too short")
        val header = String(bytes, 0, 4, Charsets.US_ASCII)
        require(header == "MThd") { "Invalid MIDI header: $header" }

        val headerLen = buf.getInt(4)
        val trackCount = buf.getShort(10).toInt() and 0xFFFF
        val division = buf.getShort(12).toInt() and 0xFFFF
        val ppq = if (division and 0x8000 == 0) division.coerceAtLeast(1) else 480

        val rawNotes = mutableListOf<RawMidiNote>()
        val tempoEvents = mutableListOf<TempoEvent>()
        val timeEvents = mutableListOf<TimeEvent>()
        val keyEvents = mutableListOf<KeyEvent>()
        val pedalEvents = mutableListOf<RawPedal>()
        var trackTitle: String? = null

        var pos = 8 + headerLen
        for (trackIdx in 0 until trackCount) {
            if (pos + 8 > bytes.size) break
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = buf.getInt(pos + 4)
            pos += 8
            val trackEnd = (pos + len).coerceAtMost(bytes.size)
            if (id != "MTrk") {
                pos = trackEnd
                continue
            }

            var p = pos
            var tick = 0L
            var runningStatus = 0
            val active = HashMap<Pair<Int, Int>, Pair<Long, Int>>() // (ch, note) -> (startTick, vel)

            while (p < trackEnd) {
                val (delta, nextP) = readVlq(bytes, p, trackEnd)
                p = nextP
                tick += delta
                if (p >= trackEnd) break

                val b = bytes[p].toInt() and 0xFF
                val status: Int
                if (b and 0x80 != 0) {
                    status = b
                    p++
                    if (status < 0xF0) runningStatus = status
                } else {
                    status = runningStatus
                }

                when {
                    status == 0xFF -> {
                        if (p >= trackEnd) break
                        val metaType = bytes[p++].toInt() and 0xFF
                        val (metaLenRaw, dataStart) = readVlq(bytes, p, trackEnd)
                        val metaLen = metaLenRaw.toInt().coerceAtLeast(0)
                        p = dataStart
                        val dataEnd = (p + metaLen).coerceAtMost(trackEnd)
                        when (metaType) {
                            0x03 -> if (trackTitle == null && metaLen > 0) {
                                val t = String(bytes, p, dataEnd - p, Charsets.UTF_8).trim()
                                if (t.isNotBlank()) trackTitle = t
                            }
                            0x51 -> if (dataEnd - p >= 3) {
                                val usPerBeat = ((bytes[p].toInt() and 0xFF) shl 16) or
                                    ((bytes[p + 1].toInt() and 0xFF) shl 8) or
                                    (bytes[p + 2].toInt() and 0xFF)
                                if (usPerBeat > 0) {
                                    tempoEvents.add(TempoEvent(tick, (60_000_000.0 / usPerBeat).roundToInt().coerceIn(30, 260)))
                                }
                            }
                            0x58 -> if (dataEnd - p >= 2) {
                                val num = (bytes[p].toInt() and 0xFF).coerceIn(1, 16)
                                val denPow = (bytes[p + 1].toInt() and 0xFF).coerceIn(0, 5)
                                timeEvents.add(TimeEvent(tick, CanonicalTimeSig(num, 1 shl denPow)))
                            }
                            0x59 -> if (dataEnd - p >= 2) {
                                val sf = bytes[p].toByte().toInt().coerceIn(-7, 7)
                                val mi = bytes[p + 1].toInt() and 0xFF
                                keyEvents.add(KeyEvent(tick, CanonicalKeySig(sf, if (mi == 1) "minor" else "major")))
                            }
                        }
                        p = dataEnd
                    }
                    status == 0xF0 || status == 0xF7 -> {
                        val (sysLenRaw, dataStart) = readVlq(bytes, p, trackEnd)
                        val sysLen = sysLenRaw.toInt().coerceAtLeast(0)
                        p = (dataStart + sysLen).coerceAtMost(trackEnd)
                    }
                    else -> {
                        val type = status and 0xF0
                        val ch = status and 0x0F
                        when (type) {
                            0x80, 0x90 -> {
                                if (p + 2 > trackEnd) break
                                val note = bytes[p++].toInt() and 0xFF
                                val vel = bytes[p++].toInt() and 0xFF
                                if (ch == 9) continue // exclude percussion channel 10
                                if (type == 0x90 && vel > 0) {
                                    active[ch to note] = tick to vel
                                } else {
                                    val open = active.remove(ch to note)
                                    if (open != null && tick > open.first && open.second >= 18) {
                                        rawNotes.add(RawMidiNote(note, open.first, tick, open.second, ch, trackIdx))
                                    }
                                }
                            }
                            0xB0 -> {
                                if (p + 2 > trackEnd) break
                                val cc = bytes[p++].toInt() and 0xFF
                                val value = bytes[p++].toInt() and 0xFF
                                val pType = when (cc) {
                                    64 -> CanonicalPedalType.SUSTAIN
                                    66 -> CanonicalPedalType.SOSTENUTO
                                    67 -> CanonicalPedalType.UNA_CORDA
                                    else -> null
                                }
                                if (pType != null) {
                                    pedalEvents.add(RawPedal(tick, value >= 64, pType))
                                }
                            }
                            0xC0, 0xD0 -> p = (p + 1).coerceAtMost(trackEnd)
                            0xA0, 0xE0 -> p = (p + 2).coerceAtMost(trackEnd)
                        }
                    }
                }
            }
            pos = trackEnd
        }

        val initialTempo = tempoEvents.minByOrNull { it.tick }?.bpm ?: 100
        val initialTime = timeEvents.minByOrNull { it.tick }?.timeSig ?: CanonicalTimeSig(4, 4)
        val initialKey = keyEvents.minByOrNull { it.tick }?.keySig ?: CanonicalKeySig(0, "major")

        val minGlitchTicks = maxOf(1L, ((0.030 * initialTempo / 60.0) * ppq).roundToInt().toLong())
        val dedupedNotes = rawNotes
            .filter { (it.endTick - it.startTick) >= minGlitchTicks }
            .sortedWith(compareBy({ it.startTick }, { it.midi }))
            .distinctBy { Triple(it.midi, (it.startTick * 16L) / ppq, it.channel) }

        val scoreId = "ai_midi_${UUID.randomUUID().toString().take(8)}"
        val maxTick = dedupedNotes.maxOfOrNull { it.endTick } ?: (ppq * initialTime.quarterBeats).toLong()
        val spans = buildMeasureSpans(maxTick, ppq, initialTime, initialKey, initialTempo, timeEvents, keyEvents, tempoEvents)

        val tickToBeat = { t: Long -> t.toDouble() / ppq.toDouble() }
        val buckets = Array(spans.size) { mutableListOf<CanonicalNote>() }
        val trackers = spans.map { s -> MeasureAccidentalTracker(s.keySig ?: initialKey) }
        var activeKey = initialKey
        val activeKeysByBar = spans.map { s ->
            s.keySig?.let { activeKey = it }
            activeKey
        }

        val useTrackHands = trackCount >= 3 && dedupedNotes.map { it.trackIndex }.distinct().size >= 2
        val trackAvgMidi = dedupedNotes.groupBy { it.trackIndex }.mapValues { (_, list) -> list.map { it.midi }.average() }
        val lowestTrack = trackAvgMidi.minByOrNull { it.value }?.key

        for ((idx, n) in dedupedNotes.withIndex()) {
            val hand = when {
                useTrackHands && n.trackIndex == lowestTrack && (trackAvgMidi[lowestTrack] ?: 60.0) < 62.0 -> CanonicalHand.LEFT
                useTrackHands -> CanonicalHand.RIGHT
                n.midi < 60 -> CanonicalHand.LEFT
                else -> CanonicalHand.RIGHT
            }
            val staff = if (hand == CanonicalHand.RIGHT) 1 else 2
            val voice = staff

            var cursorTick = n.startTick
            var remTicks = (n.endTick - n.startTick).coerceAtLeast((ppq / 4).toLong())
            var firstSeg = true
            while (remTicks > 0L) {
                val mIdx = spans.indexOfFirst { cursorTick in it.startTick until it.endTick }
                if (mIdx < 0) break
                val sp = spans[mIdx]
                val segEnd = min(sp.endTick, cursorTick + remTicks)
                val segTicks = (segEnd - cursorTick).coerceAtLeast(1L)
                val startBeat = snapCanonicalBeat((cursorTick - sp.startTick).toDouble() / ppq.toDouble())
                val rawDurBeats = segTicks.toDouble() / ppq.toDouble()
                val qDurBeats = snapCanonicalBeat((rawDurBeats * 8.0).roundToInt() / 8.0).coerceIn(0.125, sp.durationBeats)
                val (type, dots) = CanonicalNoteType.decomposeDuration(qDurBeats)
                val pitch = CanonicalPitch.fromMidi(n.midi, preferFlat = activeKeysByBar[mIdx].fifths < 0)
                val acc = trackers[mIdx].resolvePrintedAccidental(staff, pitch, isTieContinuation = !firstSeg)
                val willTie = segEnd < n.endTick && mIdx + 1 < spans.size

                buckets[mIdx].add(
                    CanonicalNote(
                        id = "${scoreId}_n${idx}_m$mIdx",
                        pitch = pitch,
                        isRest = false,
                        hand = hand,
                        staff = staff,
                        voice = voice,
                        startBeat = startBeat.coerceIn(0.0, (sp.durationBeats - 0.125).coerceAtLeast(0.0)),
                        durationBeats = qDurBeats,
                        noteType = type,
                        dotCount = dots,
                        accidental = acc,
                        tieStart = willTie,
                        tieStop = !firstSeg,
                        velocity = n.velocity.coerceIn(24, 127),
                        confidence = 0.99f
                    )
                )
                cursorTick = segEnd
                remTicks -= segTicks
                firstSeg = false
            }
        }

        val measures = spans.mapIndexed { idx, sp ->
            val filled = RhythmReconstructor.fillMissingRests(buckets[idx], sp.durationBeats, scoreId, sp.number)
                .sortedWith(compareBy({ it.startBeat }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) }))
            CanonicalMeasure(
                number = sp.number,
                notes = filled,
                keySignature = if (idx == 0) initialKey else sp.keySig,
                timeSignature = if (idx == 0) initialTime else sp.timeSig,
                tempoBpm = if (idx == 0) initialTempo else sp.tempoBpm,
                actualDurationBeats = sp.durationBeats
            )
        }

        val canonicalPedals = pedalEvents
            .sortedBy { it.tick }
            .map { CanonicalPedalEvent(snapCanonicalBeat(tickToBeat(it.tick)), it.isDown, it.type) }

        val cleanTitle = trackTitle?.takeIf { it.isNotBlank() }
            ?: fileName.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "MIDI Score" }

        val raw = CanonicalScore(
            id = scoreId,
            title = cleanTitle,
            composer = "MIDI Import",
            keySignature = initialKey,
            timeSignature = initialTime,
            tempoBpm = initialTempo,
            measures = measures,
            pedalEvents = canonicalPedals,
            sourceKind = CanonicalSourceKind.MIDI,
            sourceEngine = "AI/ MIDI Engine",
            sourceDetail = "$trackCount track(s), PPQ=$ppq"
        )
        return ScorePostProcessor.normalize(raw, inferPedalsIfEmpty = canonicalPedals.isEmpty())
    }

    /**
     * Encodes a CanonicalScore back to Standard MIDI File (SMF Format 1) preserving
     * mid-score tempo, time signature, key signature, merged ties, and pedal events.
     */
    fun encodeToMidi(score: CanonicalScore, ppq: Int = 480): ByteArray {
        data class MidiEvent(val tick: Long, val priority: Int, val data: ByteArray)
        val events = mutableListOf<MidiEvent>()

        // Measure timeline & meta events
        var cursorBeat = 0.0
        var activeTime = score.timeSignature
        var activeTempo = score.tempoBpm
        var activeKey = score.keySignature
        val barStartBeats = DoubleArray(score.measures.size)

        for ((idx, m) in score.measures.withIndex()) {
            barStartBeats[idx] = cursorBeat
            val tick = (cursorBeat * ppq).roundToInt().toLong()
            if (idx == 0 || (m.tempoBpm != null && m.tempoBpm != activeTempo)) {
                activeTempo = m.tempoBpm ?: activeTempo
                val us = (60_000_000.0 / activeTempo.coerceAtLeast(30)).roundToInt()
                events.add(MidiEvent(tick, 0, byteArrayOf(0xFF.toByte(), 0x51, 3, ((us ushr 16) and 0xFF).toByte(), ((us ushr 8) and 0xFF).toByte(), (us and 0xFF).toByte())))
            }
            if (idx == 0 || (m.timeSignature != null && m.timeSignature != activeTime)) {
                activeTime = m.timeSignature ?: activeTime
                var denPow = 0; var d = activeTime.beatType
                while (d > 1) { d /= 2; denPow++ }
                events.add(MidiEvent(tick, 1, byteArrayOf(0xFF.toByte(), 0x58, 4, activeTime.beats.toByte(), denPow.toByte(), 24, 8)))
            }
            if (idx == 0 || (m.keySignature != null && m.keySignature != activeKey)) {
                activeKey = m.keySignature ?: activeKey
                val mi = if (activeKey.mode.equals("minor", ignoreCase = true)) 1 else 0
                events.add(MidiEvent(tick, 2, byteArrayOf(0xFF.toByte(), 0x59, 2, activeKey.fifths.coerceIn(-7, 7).toByte(), mi.toByte())))
            }
            cursorBeat += m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.quarterBeats
        }

        // Sustain / Sostenuto / Una Corda pedals
        for (ped in score.pedalEvents) {
            val tick = (ped.globalBeat * ppq).roundToInt().toLong()
            events.add(MidiEvent(tick, 3, byteArrayOf(0xB0.toByte(), ped.pedalType.ccNumber.toByte(), if (ped.isDown) 127 else 0)))
        }

        // Merge tied notes into continuous MIDI note-on/off pairs
        data class OpenTie(val startTick: Long, val endTick: Long, val velocity: Int, val ch: Int)
        val openTies = HashMap<Pair<Int, CanonicalHand>, OpenTie>()
        val finalNotes = mutableListOf<Tuple4>()

        for ((mIdx, m) in score.measures.withIndex()) {
            val mStart = barStartBeats[mIdx]
            for (n in m.notes) {
                if (n.isRest || n.pitch == null) continue
                val sTick = ((mStart + n.startBeat) * ppq).roundToInt().toLong()
                val eTick = ((mStart + n.startBeat + n.durationBeats) * ppq).roundToInt().toLong().coerceAtLeast(sTick + 1)
                val ch = if (n.hand == CanonicalHand.RIGHT) 0 else 1
                val key = n.pitch.midiNumber to n.hand
                if (n.tieStop && openTies.containsKey(key)) {
                    val prev = openTies.remove(key)!!
                    val extended = prev.copy(endTick = maxOf(prev.endTick, eTick))
                    if (n.tieStart) openTies[key] = extended
                    else finalNotes.add(Tuple4(key.first, extended.startTick, extended.endTick, extended.velocity, extended.ch))
                } else if (n.tieStart) {
                    openTies[key] = OpenTie(sTick, eTick, n.velocity.coerceIn(18, 127), ch)
                } else {
                    finalNotes.add(Tuple4(key.first, sTick, eTick, n.velocity.coerceIn(18, 127), ch))
                }
            }
        }
        openTies.forEach { (k, v) -> finalNotes.add(Tuple4(k.first, v.startTick, v.endTick, v.velocity, v.ch)) }

        for (fn in finalNotes) {
            events.add(MidiEvent(fn.startTick, 5, byteArrayOf((0x90 or fn.ch).toByte(), fn.midi.toByte(), fn.vel.toByte())))
            events.add(MidiEvent(fn.endTick, 4, byteArrayOf((0x80 or fn.ch).toByte(), fn.midi.toByte(), 0)))
        }

        events.sortWith(compareBy({ it.tick }, { it.priority }))
        val trackBaos = ByteArrayOutputStream()
        var lastTick = 0L
        for (ev in events) {
            writeVlq(trackBaos, (ev.tick - lastTick).coerceAtLeast(0L))
            trackBaos.write(ev.data)
            lastTick = ev.tick
        }
        writeVlq(trackBaos, 0L)
        trackBaos.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))
        val trackBytes = trackBaos.toByteArray()

        val out = ByteArrayOutputStream()
        out.write("MThd".toByteArray(Charsets.US_ASCII))
        out.write(ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN).putInt(6).putShort(1).putShort(1).putShort(ppq.toShort()).array())
        out.write("MTrk".toByteArray(Charsets.US_ASCII))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(trackBytes.size).array())
        out.write(trackBytes)
        return out.toByteArray()
    }

    private data class Tuple4(val midi: Int, val startTick: Long, val endTick: Long, val vel: Int, val ch: Int)

    private fun buildMeasureSpans(
        maxTick: Long,
        ppq: Int,
        initialTime: CanonicalTimeSig,
        initialKey: CanonicalKeySig,
        initialTempo: Int,
        timeEvents: List<TimeEvent>,
        keyEvents: List<KeyEvent>,
        tempoEvents: List<TempoEvent>
    ): List<MeasureSpan> {
        val sortedTimes = timeEvents.sortedBy { it.tick }
        val sortedKeys = keyEvents.sortedBy { it.tick }
        val sortedTempos = tempoEvents.sortedBy { it.tick }
        val spans = mutableListOf<MeasureSpan>()
        var cursorTick = 0L
        var cursorBeat = 0.0
        var activeTime = initialTime
        var activeKey = initialKey
        var activeTempo = initialTempo
        var barNum = 1

        while (cursorTick < maxTick && spans.size < 400) {
            val tChange = sortedTimes.lastOrNull { it.tick <= cursorTick }?.timeSig
            if (tChange != null) activeTime = tChange
            val barTicks = (activeTime.quarterBeats * ppq).roundToInt().toLong().coerceAtLeast(ppq.toLong() / 2)
            val endTick = cursorTick + barTicks
            val kInBar = sortedKeys.lastOrNull { it.tick in cursorTick until endTick }?.keySig
            if (kInBar != null) activeKey = kInBar
            val bpmInBar = sortedTempos.lastOrNull { it.tick in cursorTick until endTick }?.bpm
            if (bpmInBar != null) activeTempo = bpmInBar

            val timeMarker = if (spans.isEmpty() || sortedTimes.any { it.tick in cursorTick until endTick }) activeTime else null
            val keyMarker = if (spans.isEmpty() || kInBar != null) activeKey else null
            val tempoMarker = if (spans.isEmpty() || bpmInBar != null) activeTempo else null

            spans.add(
                MeasureSpan(
                    number = barNum++,
                    startTick = cursorTick,
                    endTick = endTick,
                    startBeat = cursorBeat,
                    durationBeats = activeTime.quarterBeats,
                    timeSig = timeMarker,
                    keySig = keyMarker,
                    tempoBpm = tempoMarker
                )
            )
            cursorTick = endTick
            cursorBeat += activeTime.quarterBeats
        }
        return spans
    }

    private fun unwrapRmid(bytes: ByteArray): ByteArray {
        if (bytes.size >= 16 &&
            String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "RMID"
        ) {
            var p = 12
            while (p + 8 <= bytes.size) {
                val id = String(bytes, p, 4, Charsets.US_ASCII)
                val size = ByteBuffer.wrap(bytes, p + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                p += 8
                if (id == "data" && size > 0 && p + size <= bytes.size) {
                    return bytes.copyOfRange(p, p + size)
                }
                p += size + (size and 1)
            }
        }
        return bytes
    }

    private fun readVlq(bytes: ByteArray, start: Int, limit: Int): Pair<Long, Int> {
        var value = 0L
        var p = start
        while (p < limit) {
            val b = bytes[p++].toInt() and 0xFF
            value = (value shl 7) or (b and 0x7F).toLong()
            if (b and 0x80 == 0) break
        }
        return value to p
    }

    private fun writeVlq(out: ByteArrayOutputStream, value: Long) {
        var v = value
        var buf = v and 0x7F
        while (true) {
            v = v ushr 7
            if (v <= 0) break
            buf = (buf shl 8) or ((v and 0x7F) or 0x80)
        }
        while (true) {
            out.write((buf and 0xFF).toInt())
            if (buf and 0x80 != 0L) buf = buf ushr 8 else break
        }
    }
}
