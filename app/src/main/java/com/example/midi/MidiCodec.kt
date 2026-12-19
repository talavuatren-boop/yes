package com.example.music.midi

import com.example.music.model.*
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

object MidiCodec {

    private data class RawMidiNote(
        val trackIndex: Int,
        val channel: Int,
        val midi: Int,
        val velocity: Int,
        val startTick: Long,
        val endTick: Long
    )

    fun parseBytes(
        bytes: ByteArray,
        fileName: String,
        scoreId: String = UUID.randomUUID().toString()
    ): ScoreDocument {
        if (bytes.size < 14) throw IllegalArgumentException("Invalid MIDI file")

        var midiBytes = bytes
        // Unwrap RIFF RMID container if present
        if (bytes.size > 20 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        ) {
            val mthdIdx = findAsciiMarker(bytes, "MThd")
            if (mthdIdx > 0) {
                midiBytes = bytes.copyOfRange(mthdIdx, bytes.size)
            }
        }

        val buf = ByteBuffer.wrap(midiBytes).order(ByteOrder.BIG_ENDIAN)
        if (buf.remaining() < 14) throw IllegalArgumentException("Invalid MIDI file")

        val headerTag = ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII)
        if (headerTag != "MThd") throw IllegalArgumentException("Missing MThd MIDI header")
        val headerLen = buf.int.coerceAtLeast(6)
        val format = buf.short.toInt() and 0xFFFF
        val numTracks = buf.short.toInt() and 0xFFFF
        val division = buf.short.toInt() and 0xFFFF
        if (headerLen > 6 && buf.remaining() >= (headerLen - 6)) {
            buf.position(buf.position() + (headerLen - 6))
        }

        val ppq = if ((division and 0x8000) == 0) division.coerceAtLeast(1) else 480

        var initialTempoBpm = 110
        var hasTempo = false
        var initialTime = TimeSignature(4, 4)
        var hasTime = false
        var initialKey = KeySignature(0, "major")
        var hasKey = false
        var titleFromTrack: String? = null

        val tempoEvents = mutableListOf<Pair<Long, Int>>()
        val timeEvents = mutableListOf<Pair<Long, TimeSignature>>()
        val keyEvents = mutableListOf<Pair<Long, KeySignature>>()
        val rawNotes = mutableListOf<RawMidiNote>()
        val rawPedalTicks = mutableListOf<Triple<Long, Boolean, PedalType>>()

        var tracksRead = 0
        while (tracksRead < numTracks && buf.remaining() >= 8) {
            val tag = ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII)
            val trackLen = buf.int.coerceIn(0, buf.remaining())
            val trackEnd = (buf.position() + trackLen).coerceAtMost(buf.limit())
            if (tag != "MTrk") {
                buf.position(trackEnd)
                continue
            }
            val trackIdx = tracksRead++
            var tick = 0L
            var runningStatus = 0
            val activeNotes = mutableMapOf<Pair<Int, Int>, Pair<Long, Int>>() // (channel, note) -> (startTick, vel)

            while (buf.position() < trackEnd) {
                val delta = readVlq(buf).coerceAtLeast(0)
                tick += delta
                if (buf.position() >= trackEnd) break

                val rawByte = buf.get().toInt() and 0xFF
                val status: Int
                if (rawByte < 0x80) {
                    if (runningStatus in 0x80..0xEF) {
                        buf.position(buf.position() - 1)
                        status = runningStatus
                    } else {
                        // Orphaned data byte with no active running status: skip safely to prevent infinite loop
                        continue
                    }
                } else {
                    status = rawByte
                    if (status < 0xF0) {
                        runningStatus = status
                    } else if (status in 0xF0..0xF7 || status == 0xFF) {
                        runningStatus = 0
                    }
                }

                if (status == 0xFF) {
                    if (buf.position() >= trackEnd) break
                    val metaType = buf.get().toInt() and 0xFF
                    val len = readVlq(buf).coerceIn(0, (trackEnd - buf.position()).coerceAtLeast(0))
                    val data = ByteArray(len).also { buf.get(it) }
                    when (metaType) {
                        0x03 -> {
                            val name = data.toString(Charsets.UTF_8).trim()
                            if (titleFromTrack == null && name.isNotBlank() && trackIdx == 0) {
                                titleFromTrack = name
                            }
                        }
                        0x51 -> if (len >= 3) {
                            val usPerQuarter = ((data[0].toInt() and 0xFF) shl 16) or
                                ((data[1].toInt() and 0xFF) shl 8) or
                                (data[2].toInt() and 0xFF)
                            if (usPerQuarter > 0) {
                                val bpm = (60_000_000.0 / usPerQuarter).roundToInt().coerceIn(30, 260)
                                tempoEvents.add(tick to bpm)
                                if (!hasTempo || tick == 0L) {
                                    initialTempoBpm = bpm
                                    hasTempo = true
                                }
                            }
                        }
                        0x58 -> if (len >= 2) {
                            val num = data[0].toInt() and 0xFF
                            val denPow = data[1].toInt() and 0xFF
                            val den = 1 shl denPow.coerceIn(0, 5)
                            if (num > 0) {
                                val ts = TimeSignature(num, den)
                                timeEvents.add(tick to ts)
                                if (!hasTime || tick == 0L) {
                                    initialTime = ts
                                    hasTime = true
                                }
                            }
                        }
                        0x59 -> if (len >= 2) {
                            val fifths = data[0].toByte().toInt() // signed byte -7..+7
                            val mode = if ((data[1].toInt() and 0xFF) == 1) "minor" else "major"
                            val ks = KeySignature(fifths.coerceIn(-7, 7), mode)
                            keyEvents.add(tick to ks)
                            if (!hasKey || tick == 0L) {
                                initialKey = ks
                                hasKey = true
                            }
                        }
                        0x2F -> {
                            buf.position(trackEnd)
                            break
                        }
                    }
                } else if (status == 0xF0 || status == 0xF7) {
                    val len = readVlq(buf).coerceIn(0, (trackEnd - buf.position()).coerceAtLeast(0))
                    buf.position(buf.position() + len)
                } else if (status >= 0xF0) {
                    val skipBytes = when (status) {
                        0xF2 -> 2
                        0xF1, 0xF3 -> 1
                        else -> 0
                    }
                    val actualSkip = skipBytes.coerceAtMost((trackEnd - buf.position()).coerceAtLeast(0))
                    buf.position(buf.position() + actualSkip)
                } else {
                    val eventType = status and 0xF0
                    val channel = status and 0x0F
                    when (eventType) {
                        0x80, 0x90, 0xA0, 0xB0, 0xE0 -> {
                            if (buf.position() + 2 > trackEnd) break
                            val d1 = buf.get().toInt() and 0x7F
                            val d2 = buf.get().toInt() and 0x7F
                            if (channel == 9) {
                                // Skip GM percussion channel 10 so drum hits do not map to piano keys
                                continue
                            }
                            if (eventType == 0x90 && d2 > 0) {
                                val prev = activeNotes.put(channel to d1, tick to d2)
                                if (prev != null && tick - prev.first >= max(4, ppq / 32)) {
                                    rawNotes.add(
                                        RawMidiNote(
                                            trackIndex = trackIdx,
                                            channel = channel,
                                            midi = d1.coerceIn(21, 108),
                                            velocity = prev.second,
                                            startTick = prev.first,
                                            endTick = tick
                                        )
                                    )
                                }
                            } else if (eventType == 0x80 || (eventType == 0x90 && d2 == 0)) {
                                val start = activeNotes.remove(channel to d1)
                                if (start != null && tick - start.first >= max(4, ppq / 32)) {
                                    rawNotes.add(
                                        RawMidiNote(
                                            trackIndex = trackIdx,
                                            channel = channel,
                                            midi = d1.coerceIn(21, 108),
                                            velocity = start.second,
                                            startTick = start.first,
                                            endTick = tick
                                        )
                                    )
                                }
                            } else if (eventType == 0xB0) {
                                when (d1) {
                                    64 -> rawPedalTicks.add(Triple(tick, d2 >= 64, PedalType.SUSTAIN))
                                    66 -> rawPedalTicks.add(Triple(tick, d2 >= 64, PedalType.SOSTENUTO))
                                    67 -> rawPedalTicks.add(Triple(tick, d2 >= 64, PedalType.UNA_CORDA))
                                }
                            }
                        }
                        0xC0, 0xD0 -> {
                            if (buf.position() + 1 > trackEnd) break
                            buf.get()
                        }
                    }
                }
            }
            // Close any dangling notes left open at end of track
            activeNotes.forEach { (chMidi, startInfo) ->
                rawNotes.add(
                    RawMidiNote(
                        trackIndex = trackIdx,
                        channel = chMidi.first,
                        midi = chMidi.second.coerceIn(21, 108),
                        velocity = startInfo.second,
                        startTick = startInfo.first,
                        endTick = max(tick, startInfo.first + (ppq / 4))
                    )
                )
            }
            buf.position(trackEnd)
        }

        val minGlitchTicks = max(4, ppq / 32)
        val minKeepTicks = max(6, ppq / 16)
        val maxVel = rawNotes.maxOfOrNull { it.velocity } ?: 0
        val sortedVels = rawNotes.map { it.velocity }.sorted()
        val p90Vel = if (sortedVels.isNotEmpty()) {
            sortedVels[(sortedVels.size * 0.90).toInt().coerceIn(0, sortedVels.lastIndex)]
        } else 0
        val velFloor = when {
            maxVel >= 30 && p90Vel >= 45 -> max(16, (p90Vel * 0.14f).roundToInt())
            maxVel >= 30 -> 16
            else -> 1
        }
        val filteredRaw = rawNotes.filter { n ->
            n.velocity >= velFloor && (n.endTick - n.startTick) >= minGlitchTicks
        }

        val sortedTempos = tempoEvents.sortedBy { it.first }
        val sortedTimes = timeEvents.sortedBy { it.first }
        val sortedKeys = keyEvents.sortedBy { it.first }

        val maxEndTick = if (filteredRaw.isEmpty()) {
            (initialTime.measureQuarterBeats * ppq).roundToInt().toLong()
        } else {
            filteredRaw.maxOf { max(it.endTick, it.startTick + minKeepTicks) }
        }
        val totalBeats = max(initialTime.measureQuarterBeats, maxEndTick.toDouble() / ppq)

        data class MeasureSpan(
            val index: Int,
            val startBeat: Double,
            val lengthBeats: Double,
            val timeSignatureChange: TimeSignature?,
            val keySignatureChange: KeySignature?,
            val tempoChange: Int?,
            val activeTime: TimeSignature,
            val activeKey: KeySignature
        )

        val spans = mutableListOf<MeasureSpan>()
        var cursorBeat = 0.0
        var activeTime = initialTime
        var activeKey = initialKey
        var activeTempo = initialTempoBpm
        var timeCursor = 0
        var keyCursor = 0
        var tempoCursor = 0

        while ((cursorBeat < totalBeats - 1e-4 || spans.isEmpty()) && spans.size < 2000) {
            val barStartTick = (cursorBeat * ppq).roundToInt().toLong()
            var barTimeChange: TimeSignature? = null
            var barKeyChange: KeySignature? = null
            var barTempoChange: Int? = null

            while (timeCursor < sortedTimes.size && sortedTimes[timeCursor].first <= barStartTick + 2) {
                val ts = sortedTimes[timeCursor++].second
                if (ts != activeTime || spans.isEmpty()) {
                    activeTime = ts
                    if (spans.isNotEmpty()) barTimeChange = ts
                }
            }
            while (keyCursor < sortedKeys.size && sortedKeys[keyCursor].first <= barStartTick + 2) {
                val ks = sortedKeys[keyCursor++].second
                if (ks != activeKey || spans.isEmpty()) {
                    activeKey = ks
                    if (spans.isNotEmpty()) barKeyChange = ks
                }
            }
            while (tempoCursor < sortedTempos.size && sortedTempos[tempoCursor].first <= barStartTick + 2) {
                val bpm = sortedTempos[tempoCursor++].second
                if (bpm != activeTempo || spans.isEmpty()) {
                    activeTempo = bpm
                    if (spans.isNotEmpty()) barTempoChange = bpm
                }
            }
            val barLen = activeTime.measureQuarterBeats.coerceAtLeast(0.5)
            // Also catch a tempo change that lands strictly inside this measure if no later measure starts on it
            if (barTempoChange == null && tempoCursor < sortedTempos.size) {
                val nextTempoTick = sortedTempos[tempoCursor].first
                val barEndTick = ((cursorBeat + barLen) * ppq).roundToInt().toLong()
                if (nextTempoTick in (barStartTick + 3) until barEndTick) {
                    val bpm = sortedTempos[tempoCursor++].second
                    if (bpm != activeTempo) {
                        activeTempo = bpm
                        barTempoChange = bpm
                    }
                }
            }
            spans.add(
                MeasureSpan(
                    index = spans.size,
                    startBeat = cursorBeat,
                    lengthBeats = barLen,
                    timeSignatureChange = barTimeChange,
                    keySignatureChange = barKeyChange,
                    tempoChange = barTempoChange,
                    activeTime = activeTime,
                    activeKey = activeKey
                )
            )
            cursorBeat += barLen
        }
        val numMeasures = spans.size

        // Heuristic: if Format 1 has 2 non-empty note tracks, assign higher average pitch track to RIGHT
        val trackAvgPitch = filteredRaw.groupBy { it.trackIndex }
            .mapValues { (_, list) -> list.map { it.midi }.average() }
        val twoTrackRightIdx = if (format == 1 && trackAvgPitch.size == 2) {
            trackAvgPitch.maxByOrNull { it.value }?.key
        } else null

        // Deduplicate near-simultaneous same-pitch ghost re-triggers / layered-channel doubling on the same hand
        val dedupTickTol = max(6, ppq / 16)
        val dedupedRaw = mutableListOf<RawMidiNote>()
        for (n in filteredRaw.sortedWith(compareBy({ it.startTick }, { -it.velocity }))) {
            val nHand = when {
                twoTrackRightIdx != null -> if (n.trackIndex == twoTrackRightIdx) Hand.RIGHT else Hand.LEFT
                n.midi >= 60 -> Hand.RIGHT
                else -> Hand.LEFT
            }
            val dupIdx = dedupedRaw.indexOfLast { prev ->
                val pHand = when {
                    twoTrackRightIdx != null -> if (prev.trackIndex == twoTrackRightIdx) Hand.RIGHT else Hand.LEFT
                    prev.midi >= 60 -> Hand.RIGHT
                    else -> Hand.LEFT
                }
                pHand == nHand && prev.midi == n.midi && kotlin.math.abs(prev.startTick - n.startTick) <= dedupTickTol
            }
            if (dupIdx < 0) {
                dedupedRaw.add(n)
            } else {
                val prev = dedupedRaw[dupIdx]
                if (n.velocity > prev.velocity || (n.velocity == prev.velocity && (n.endTick - n.startTick) > (prev.endTick - prev.startTick))) {
                    dedupedRaw[dupIdx] = n
                }
            }
        }

        val measureNotes = Array(numMeasures) { mutableListOf<ScoreNote>() }
        val activeAltersByMeasure = Array(numMeasures) { HashMap<Triple<Hand, Char, Int>, Int>() }
        var noteSeq = 0

        fun findMeasureIndexForBeat(beat: Double): Int {
            var lo = 0
            var hi = spans.lastIndex
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val sp = spans[mid]
                if (beat < sp.startBeat - 1e-6) {
                    hi = mid - 1
                } else if (beat >= sp.startBeat + sp.lengthBeats - 1e-6) {
                    lo = mid + 1
                } else {
                    return mid
                }
            }
            return lo.coerceIn(0, spans.lastIndex)
        }

        for (raw in dedupedRaw.sortedBy { it.startTick }) {
            val effectiveEndTick = max(raw.endTick, raw.startTick + minKeepTicks)
            val startBeatGlobal = snapBeat(raw.startTick.toDouble() / ppq).coerceAtLeast(0.0)
            var remainingDur = snapBeat((effectiveEndTick - raw.startTick).toDouble() / ppq).coerceAtLeast(0.125)
            var curBeat = startBeatGlobal
            var firstSeg = true
            val hand = when {
                twoTrackRightIdx != null -> if (raw.trackIndex == twoTrackRightIdx) Hand.RIGHT else Hand.LEFT
                raw.midi >= 60 -> Hand.RIGHT
                else -> Hand.LEFT
            }

            while (remainingDur > 0.02) {
                val mIdx = findMeasureIndexForBeat(curBeat)
                val sp = spans[mIdx]
                val startInMeasure = snapBeat((curBeat - sp.startBeat).coerceAtLeast(0.0))
                    .coerceIn(0.0, (sp.lengthBeats - 0.125).coerceAtLeast(0.0))
                val remainingInMeasure = (sp.lengthBeats - startInMeasure).coerceAtLeast(0.125)
                val segDur = snapBeat(remainingDur.coerceAtMost(remainingInMeasure)).coerceAtLeast(0.125)
                val willTieForward = (remainingDur - segDur) > 0.05 && mIdx + 1 < numMeasures
                val (noteType, dotCnt) = NoteType.fromDurationWithDots(segDur)
                val preferFlat = sp.activeKey.fifths < 0
                val pitch = Pitch.fromMidi(raw.midi, preferFlat = preferFlat)

                val activeMap = activeAltersByMeasure[mIdx]
                val stepKey = Triple(hand, pitch.step, pitch.octave)
                val keyAlter = sp.activeKey.keyAlterForStep(pitch.step)
                val prevailing = activeMap[stepKey] ?: keyAlter
                val accidental = if (!firstSeg) {
                    // Tied continuation across a barline must not reprint a spurious accidental
                    activeMap[stepKey] = pitch.alter
                    Accidental.NONE
                } else if (pitch.alter != prevailing) {
                    activeMap[stepKey] = pitch.alter
                    when (pitch.alter) {
                        2 -> Accidental.DOUBLE_SHARP
                        1 -> Accidental.SHARP
                        -1 -> Accidental.FLAT
                        -2 -> Accidental.DOUBLE_FLAT
                        0 -> Accidental.NATURAL
                        else -> Accidental.NONE
                    }
                } else {
                    Accidental.NONE
                }

                measureNotes[mIdx].add(
                    ScoreNote(
                        id = "${scoreId}_mid_${noteSeq++}",
                        pitch = pitch,
                        isRest = false,
                        hand = hand,
                        staff = if (hand == Hand.RIGHT) 1 else 2,
                        voice = if (hand == Hand.RIGHT) 1 else 2,
                        startBeatInMeasure = startInMeasure,
                        durationBeats = segDur,
                        noteType = noteType,
                        dotted = dotCnt > 0,
                        accidental = accidental,
                        tieStart = willTieForward,
                        tieStop = !firstSeg,
                        velocity = raw.velocity,
                        dotCount = dotCnt
                    )
                )
                curBeat += segDur
                remainingDur -= segDur
                firstSeg = false
                if (!willTieForward) break
            }
        }

        val measures = spans.map { sp ->
            val list = measureNotes[sp.index]
            val (wholeRestType, wholeRestDotted) = NoteType.fromDurationBeats(sp.lengthBeats)
            if (list.none { it.hand == Hand.RIGHT }) {
                list.add(
                    ScoreNote(
                        id = "${scoreId}_m${sp.index + 1}_r_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.RIGHT,
                        staff = 1,
                        voice = 1,
                        startBeatInMeasure = 0.0,
                        durationBeats = sp.lengthBeats,
                        noteType = wholeRestType,
                        dotted = wholeRestDotted
                    )
                )
            }
            if (list.none { it.hand == Hand.LEFT }) {
                list.add(
                    ScoreNote(
                        id = "${scoreId}_m${sp.index + 1}_l_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.LEFT,
                        staff = 2,
                        voice = 2,
                        startBeatInMeasure = 0.0,
                        durationBeats = sp.lengthBeats,
                        noteType = wholeRestType,
                        dotted = wholeRestDotted
                    )
                )
            }
            ScoreMeasure(
                number = sp.index + 1,
                notes = list.sortedWith(
                    compareBy({ it.startBeatInMeasure }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) })
                ),
                keySignature = sp.keySignatureChange,
                timeSignature = sp.timeSignatureChange,
                tempoBpm = sp.tempoChange
            )
        }

        val cleanTitle = titleFromTrack?.takeIf { it.isNotBlank() }
            ?: fileName.substringBeforeLast('.').replace('_', ' ').ifBlank { "MIDI Import" }

        val parsedPedals = rawPedalTicks
            .sortedBy { it.first }
            .map { (t, down, pType) ->
                PedalEvent(
                    beatGlobal = (t.toDouble() / ppq).coerceAtLeast(0.0),
                    isDown = down,
                    pedalType = pType
                )
            }

        return ScoreDocument(
            id = scoreId,
            title = cleanTitle,
            composer = "MIDI Import",
            genre = "Imported",
            difficulty = "Custom",
            keySignature = initialKey,
            timeSignature = initialTime,
            tempoBpm = initialTempoBpm,
            measures = measures,
            pedalEvents = parsedPedals,
            sourceFormat = ScoreFormat.MIDI,
            isEditable = true,
            pageCount = ((measures.size + 11) / 12).coerceAtLeast(1)
        )
    }

    fun encodeToMidi(score: ScoreDocument): ByteArray {
        val ppq = 480
        val out = ByteArrayOutputStream()

        // MThd: format 1, 3 tracks (tempo/meta, RH, LH)
        out.write("MThd".toByteArray(Charsets.US_ASCII))
        out.write(intToBytes(6))
        out.write(shortToBytes(1))
        out.write(shortToBytes(3))
        out.write(shortToBytes(ppq))

        // Track 0: Tempo, Time Signature, Key Signature, Title
        val metaTrack = ByteArrayOutputStream()
        writeVlq(metaTrack, 0)
        metaTrack.write(0xFF)
        metaTrack.write(0x03)
        val titleBytes = score.title.toByteArray(Charsets.UTF_8)
        writeVlq(metaTrack, titleBytes.size)
        metaTrack.write(titleBytes)

        // Tempo
        val usPerQuarter = (60_000_000.0 / score.tempoBpm.coerceIn(30, 260)).roundToInt()
        writeVlq(metaTrack, 0)
        metaTrack.write(0xFF)
        metaTrack.write(0x51)
        metaTrack.write(0x03)
        metaTrack.write((usPerQuarter ushr 16) and 0xFF)
        metaTrack.write((usPerQuarter ushr 8) and 0xFF)
        metaTrack.write(usPerQuarter and 0xFF)

        // Time signature
        val denPow = when (score.timeSignature.beatType) {
            1 -> 0
            2 -> 1
            4 -> 2
            8 -> 3
            16 -> 4
            else -> 2
        }
        writeVlq(metaTrack, 0)
        metaTrack.write(0xFF)
        metaTrack.write(0x58)
        metaTrack.write(0x04)
        metaTrack.write(score.timeSignature.beats and 0xFF)
        metaTrack.write(denPow)
        metaTrack.write(24)
        metaTrack.write(8)

        // Key signature
        writeVlq(metaTrack, 0)
        metaTrack.write(0xFF)
        metaTrack.write(0x59)
        metaTrack.write(0x02)
        metaTrack.write(score.keySignature.fifths and 0xFF)
        metaTrack.write(if (score.keySignature.mode.equals("minor", ignoreCase = true)) 1 else 0)

        // Emit mid-score tempo, time signature, and key signature changes accurately
        var metaTickCursor = 0L
        var runningTime = score.timeSignature
        var runningKey = score.keySignature
        var runningTempo = score.tempoBpm
        var beatCursor = 0.0
        for ((idx, m) in score.measures.withIndex()) {
            val mStartTick = (beatCursor * ppq).roundToInt().toLong()
            if (idx > 0) {
                val delta = (mStartTick - metaTickCursor).coerceAtLeast(0L)
                m.timeSignature?.let { ts ->
                    if (ts != runningTime) {
                        val d = (mStartTick - metaTickCursor).coerceAtLeast(0L)
                        metaTickCursor = mStartTick
                        val tsDenPow = when (ts.beatType) {
                            1 -> 0; 2 -> 1; 4 -> 2; 8 -> 3; 16 -> 4; else -> 2
                        }
                        writeVlq(metaTrack, d.toInt())
                        metaTrack.write(0xFF); metaTrack.write(0x58); metaTrack.write(0x04)
                        metaTrack.write(ts.beats and 0xFF); metaTrack.write(tsDenPow)
                        metaTrack.write(24); metaTrack.write(8)
                        runningTime = ts
                    }
                }
                m.keySignature?.let { ks ->
                    if (ks != runningKey) {
                        val d = (mStartTick - metaTickCursor).coerceAtLeast(0L)
                        metaTickCursor = mStartTick
                        writeVlq(metaTrack, d.toInt())
                        metaTrack.write(0xFF); metaTrack.write(0x59); metaTrack.write(0x02)
                        metaTrack.write(ks.fifths and 0xFF)
                        metaTrack.write(if (ks.mode.equals("minor", ignoreCase = true)) 1 else 0)
                        runningKey = ks
                    }
                }
                m.tempoBpm?.let { bpm ->
                    if (bpm != runningTempo) {
                        val d = (mStartTick - metaTickCursor).coerceAtLeast(0L)
                        metaTickCursor = mStartTick
                        val us = (60_000_000.0 / bpm.coerceIn(30, 260)).roundToInt()
                        writeVlq(metaTrack, d.toInt())
                        metaTrack.write(0xFF); metaTrack.write(0x51); metaTrack.write(0x03)
                        metaTrack.write((us ushr 16) and 0xFF)
                        metaTrack.write((us ushr 8) and 0xFF)
                        metaTrack.write(us and 0xFF)
                        runningTempo = bpm
                    }
                }
                // keep lint clean for delta reference
                if (delta < 0L) metaTickCursor = mStartTick
            } else {
                m.timeSignature?.let { runningTime = it }
                m.keySignature?.let { runningKey = it }
                m.tempoBpm?.let { runningTempo = it }
            }
            beatCursor += (m.actualDurationBeats?.takeIf { it > 0.05 } ?: runningTime.measureQuarterBeats)
        }

        // End of track
        writeVlq(metaTrack, 0)
        metaTrack.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))
        writeTrackChunk(out, metaTrack.toByteArray())

        // Track 1: Right Hand (+ CC64 sustain pedal), Track 2: Left Hand
        val events = score.playbackEvents
        writeHandTrack(
            out = out,
            events = events.filter { it.hand == Hand.RIGHT },
            pedalEvents = score.performedPedalEvents,
            channel = 0,
            ppq = ppq,
            name = "Right Hand"
        )
        writeHandTrack(
            out = out,
            events = events.filter { it.hand == Hand.LEFT },
            pedalEvents = emptyList(),
            channel = 1,
            ppq = ppq,
            name = "Left Hand"
        )

        return out.toByteArray()
    }

    private data class MidiMsg(val tick: Long, val status: Int, val d1: Int, val d2: Int)

    private fun writeHandTrack(
        out: ByteArrayOutputStream,
        events: List<PlaybackNoteEvent>,
        pedalEvents: List<PedalEvent>,
        channel: Int,
        ppq: Int,
        name: String
    ) {
        val track = ByteArrayOutputStream()
        writeVlq(track, 0)
        track.write(0xFF)
        track.write(0x03)
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        writeVlq(track, nameBytes.size)
        track.write(nameBytes)

        val msgs = mutableListOf<MidiMsg>()
        events.forEach { ev ->
            val startTick = (ev.startBeatGlobal * ppq).roundToInt().toLong().coerceAtLeast(0L)
            val durTicks = (ev.durationBeats * ppq).roundToInt().toLong().coerceAtLeast(30L)
            msgs.add(MidiMsg(startTick, 0x90 or channel, ev.midiNumber and 0x7F, ev.velocity.coerceIn(1, 127)))
            msgs.add(MidiMsg(startTick + durTicks, 0x80 or channel, ev.midiNumber and 0x7F, 0))
        }
        pedalEvents.forEach { ped ->
            val tick = (ped.beatGlobal * ppq).roundToInt().toLong().coerceAtLeast(0L)
            msgs.add(MidiMsg(tick, 0xB0 or channel, ped.pedalType.ccNumber, if (ped.isDown) 127 else 0))
        }
        msgs.sortWith(compareBy({ it.tick }, { if ((it.status and 0xF0) == 0x80) 0 else 1 }))

        var lastTick = 0L
        for (m in msgs) {
            val delta = (m.tick - lastTick).coerceAtLeast(0L)
            lastTick = m.tick
            writeVlq(track, delta.toInt())
            track.write(m.status)
            track.write(m.d1)
            track.write(m.d2)
        }
        writeVlq(track, 0)
        track.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))
        writeTrackChunk(out, track.toByteArray())
    }

    private fun writeTrackChunk(out: ByteArrayOutputStream, data: ByteArray) {
        out.write("MTrk".toByteArray(Charsets.US_ASCII))
        out.write(intToBytes(data.size))
        out.write(data)
    }

    private fun readVlq(buf: ByteBuffer): Int {
        var value = 0
        var count = 0
        while (buf.hasRemaining() && count < 4) {
            val b = buf.get().toInt() and 0xFF
            value = (value shl 7) or (b and 0x7F)
            if ((b and 0x80) == 0) break
            count++
        }
        return value
    }

    private fun writeVlq(out: ByteArrayOutputStream, value: Int) {
        var v = value.coerceAtLeast(0)
        var buffer = v and 0x7F
        while ((v ushr 7) > 0) {
            v = v ushr 7
            buffer = (buffer shl 8) or ((v and 0x7F) or 0x80)
        }
        while (true) {
            out.write(buffer and 0xFF)
            if ((buffer and 0x80) != 0) {
                buffer = buffer ushr 8
            } else {
                break
            }
        }
    }

    private fun intToBytes(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    private fun shortToBytes(v: Int): ByteArray = byteArrayOf(
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    private fun findAsciiMarker(bytes: ByteArray, marker: String): Int {
        val target = marker.toByteArray(Charsets.US_ASCII)
        if (target.isEmpty() || bytes.size < target.size) return -1
        val limit = (bytes.size - target.size).coerceAtMost(4096)
        for (i in 0..limit) {
            var matched = true
            for (j in target.indices) {
                if (bytes[i + j] != target[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return i
        }
        return -1
    }
}
