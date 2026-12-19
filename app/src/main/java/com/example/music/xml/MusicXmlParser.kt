package com.example.music.xml

import com.example.music.model.*
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.StringReader
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

object MusicXmlParser {

    fun parseBytes(
        bytes: ByteArray,
        fileName: String,
        scoreId: String = UUID.randomUUID().toString(),
        genre: String = "Imported",
        difficulty: String = "Custom"
    ): ScoreDocument {
        val xmlString = if (fileName.endsWith(".mxl", ignoreCase = true) || isZipHeader(bytes)) {
            extractXmlFromMxl(bytes)
        } else {
            bytes.toString(Charsets.UTF_8)
        }
        return parseXmlString(
            xml = xmlString,
            fallbackTitle = fileName.substringBeforeLast('.').replace('_', ' '),
            scoreId = scoreId,
            genre = genre,
            difficulty = difficulty
        )
    }

    private fun isZipHeader(bytes: ByteArray): Boolean {
        return bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
    }

    private fun extractXmlFromMxl(bytes: ByteArray): String {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entries[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val containerBytes = entries["META-INF/container.xml"]
        if (containerBytes != null) {
            val containerXml = containerBytes.toString(Charsets.UTF_8)
            val match = Regex("full-path\\s*=\\s*\"([^\"]+)\"").find(containerXml)
            val rootPath = match?.groupValues?.getOrNull(1)
            if (rootPath != null && entries.containsKey(rootPath)) {
                return entries[rootPath]!!.toString(Charsets.UTF_8)
            }
        }
        val xmlEntry = entries.entries.firstOrNull {
            !it.key.startsWith("META-INF") &&
                (it.key.endsWith(".xml", ignoreCase = true) || it.key.endsWith(".musicxml", ignoreCase = true))
        } ?: throw IllegalArgumentException("No MusicXML document found inside .mxl archive")
        return xmlEntry.value.toString(Charsets.UTF_8)
    }

    fun parseStream(
        inputStream: InputStream,
        fallbackTitle: String,
        scoreId: String = UUID.randomUUID().toString(),
        genre: String = "Classical",
        difficulty: String = "Intermediate"
    ): ScoreDocument {
        return parseXmlString(
            xml = inputStream.bufferedReader(Charsets.UTF_8).readText(),
            fallbackTitle = fallbackTitle,
            scoreId = scoreId,
            genre = genre,
            difficulty = difficulty
        )
    }

    fun parseXmlString(
        xml: String,
        fallbackTitle: String = "Untitled Score",
        scoreId: String = UUID.randomUUID().toString(),
        genre: String = "Classical",
        difficulty: String = "Intermediate"
    ): ScoreDocument {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }
        val cleanXml = xml.trimStart('\uFEFF', ' ', '\t', '\r', '\n').let { s ->
            val firstTag = s.indexOf('<')
            if (firstTag > 0) s.substring(firstTag) else s
        }
        val doc = builder.parse(InputSource(StringReader(cleanXml)))
        val root = doc.documentElement

        val workTitle = root.firstChildElement("work")?.firstChildElement("work-title")?.textContent?.trim()
        val movementTitle = root.firstChildElement("movement-title")?.textContent?.trim()
        var composer: String? = null
        val identEl = root.firstChildElement("identification")
        identEl?.childElements("creator")?.forEach { creatorEl ->
            val type = creatorEl.getAttribute("type")
            val text = creatorEl.textContent?.trim().orEmpty()
            if ((type == "composer" || composer == null) && text.isNotEmpty()) {
                composer = text
            }
        }
        val softwareTag = identEl?.firstChildElement("encoding")?.firstChildElement("software")?.textContent?.trim().orEmpty()
        var parsedProvenance = identEl?.firstChildElement("miscellaneous")
            ?.childElements("miscellaneous-field")
            ?.firstOrNull { it.getAttribute("name") == "provenance" }
            ?.textContent?.trim().orEmpty()
        val parsedIsAiArrangement = parsedProvenance.contains("Arrangement", ignoreCase = true) ||
            softwareTag.contains("AI Arrangement", ignoreCase = true)
        if (parsedProvenance.isBlank()) {
            parsedProvenance = if (parsedIsAiArrangement) "AI Arrangement" else "Original"
        }

        var globalKey = KeySignature()
        var globalTime = TimeSignature()
        var globalTempo = 100
        var hasSetGlobalKey = false
        var hasSetGlobalTime = false
        var hasSetGlobalTempo = false

        val measureOrder = mutableListOf<Int>()
        val measureNotesMap = linkedMapOf<Int, MutableList<ScoreNote>>()
        val measureMetaMap = linkedMapOf<Int, MeasureMeta>()
        val rawPedals = mutableListOf<RawPedal>()
        var noteIdCounter = 0

        val partElements = root.childElements("part")
        partElements.forEachIndexed { partIndex, partEl ->
            var currentDivisions = 1.0
            var currentStaves = 1
            var activeKey = globalKey
            val activeClefs = mutableMapOf<Int, Clef>()
            var openEndingNumbers: List<Int> = emptyList()

            partEl.childElements("measure").forEachIndexed { mIdx, measureEl ->
                val numStr = measureEl.getAttribute("number")
                val measureNum = numStr.toIntOrNull() ?: (mIdx + 1)
                val isImplicit = measureEl.getAttribute("implicit").equals("yes", ignoreCase = true)
                if (!measureNotesMap.containsKey(measureNum)) {
                    measureOrder.add(measureNum)
                    measureNotesMap[measureNum] = mutableListOf()
                    measureMetaMap[measureNum] = MeasureMeta(isImplicit = isImplicit)
                } else {
                    measureMetaMap[measureNum]?.keySignature?.let { activeKey = it }
                    if (isImplicit) measureMetaMap[measureNum]?.isImplicit = true
                }
                if (partIndex == 0 && openEndingNumbers.isNotEmpty()) {
                    measureMetaMap[measureNum]?.let { meta ->
                        if (meta.endingNumbers.isEmpty()) meta.endingNumbers = openEndingNumbers
                    }
                }

                // Reset measure-specific accidental memory at every barline
                val activeMeasureAlters = HashMap<Triple<Int, Char, Int>, Int>()
                var pendingDynamic: String? = null
                var cursorTicks = 0.0
                var lastNoteStartTicks = 0.0

                val children = measureEl.childNodes
                for (i in 0 until children.length) {
                    val node = children.item(i)
                    if (node.nodeType != Node.ELEMENT_NODE) continue
                    val el = node as Element
                    when (el.tagName) {
                        "attributes" -> {
                            el.firstChildElement("divisions")?.textContent?.trim()?.toDoubleOrNull()?.let {
                                if (it > 0.0) currentDivisions = it
                            }
                            el.firstChildElement("staves")?.textContent?.trim()?.toIntOrNull()?.let {
                                if (it > 0) currentStaves = it
                            }
                            el.childElements("clef").forEach { clefEl ->
                                val cNum = clefEl.getAttribute("number").toIntOrNull() ?: (if (partIndex >= 1) 2 else 1)
                                val sign = clefEl.firstChildElement("sign")?.textContent?.trim()?.uppercase()
                                val line = clefEl.firstChildElement("line")?.textContent?.trim()?.toIntOrNull()
                                val parsedClef = when (sign) {
                                    "F" -> Clef.BASS
                                    "G" -> Clef.TREBLE
                                    "C" -> if (line == 4) Clef.TENOR else Clef.ALTO
                                    else -> null
                                }
                                if (parsedClef != null) {
                                    activeClefs[cNum] = parsedClef
                                    measureMetaMap[measureNum]?.clefChanges?.set(cNum, parsedClef)
                                }
                            }
                            el.firstChildElement("key")?.let { keyEl ->
                                val fifths = keyEl.firstChildElement("fifths")?.textContent?.trim()?.toIntOrNull()
                                val mode = keyEl.firstChildElement("mode")?.textContent?.trim()?.ifEmpty { "major" } ?: "major"
                                if (fifths != null) {
                                    val k = KeySignature(fifths.coerceIn(-7, 7), mode)
                                    if (!hasSetGlobalKey) {
                                        globalKey = k
                                        hasSetGlobalKey = true
                                    }
                                    activeKey = k
                                    measureMetaMap[measureNum]?.keySignature = k
                                }
                            }
                            el.firstChildElement("time")?.let { timeEl ->
                                val symbol = timeEl.getAttribute("symbol").lowercase()
                                val beats = timeEl.firstChildElement("beats")?.textContent?.trim()?.toIntOrNull()
                                    ?: when (symbol) {
                                        "common" -> 4
                                        "cut" -> 2
                                        else -> null
                                    }
                                val beatType = timeEl.firstChildElement("beat-type")?.textContent?.trim()?.toIntOrNull()
                                    ?: when (symbol) {
                                        "common" -> 4
                                        "cut" -> 2
                                        else -> null
                                    }
                                if (beats != null && beatType != null && beats > 0 && beatType > 0) {
                                    val t = TimeSignature(beats, beatType)
                                    if (!hasSetGlobalTime) {
                                        globalTime = t
                                        hasSetGlobalTime = true
                                    }
                                    measureMetaMap[measureNum]?.timeSignature = t
                                }
                            }
                        }
                        "direction" -> {
                            val dirTypeEl = el.firstChildElement("direction-type")
                            val soundTempo = el.firstChildElement("sound")
                                ?.getAttribute("tempo")?.toDoubleOrNull()?.toInt()
                            val metroTempo = dirTypeEl
                                ?.firstChildElement("metronome")
                                ?.firstChildElement("per-minute")
                                ?.textContent?.trim()?.toDoubleOrNull()?.toInt()
                            val tempo = soundTempo ?: metroTempo
                            if (tempo != null && tempo in 20..300) {
                                if (!hasSetGlobalTempo) {
                                    globalTempo = tempo
                                    hasSetGlobalTempo = true
                                }
                                measureMetaMap[measureNum]?.tempoBpm = tempo
                            }

                            val offsetTicks = el.firstChildElement("offset")?.textContent?.trim()?.toDoubleOrNull() ?: 0.0
                            val div = currentDivisions.coerceAtLeast(1.0)
                            val dirBeat = ((cursorTicks + offsetTicks).coerceAtLeast(0.0)) / div

                            val dynEl = dirTypeEl?.firstChildElement("dynamics")
                            if (dynEl != null) {
                                val dynKids = dynEl.childNodes
                                for (di in 0 until dynKids.length) {
                                    val dn = dynKids.item(di)
                                    if (dn.nodeType == Node.ELEMENT_NODE) {
                                        val dynName = dn.nodeName.lowercase()
                                        if (dynName in setOf("ppp", "pp", "p", "mp", "mf", "f", "ff", "fff", "fp", "sfz", "sf", "rfz")) {
                                            pendingDynamic = dynName
                                            break
                                        }
                                    }
                                }
                            }

                            // Check <pedal type="start|stop|change|continue"/>
                            val pedalEl = dirTypeEl?.firstChildElement("pedal")
                            if (pedalEl != null) {
                                val pTypeAttr = pedalEl.getAttribute("type").lowercase()
                                val attrStr = buildString {
                                    append(pedalEl.getAttribute("line"))
                                    append(' ')
                                    append(pedalEl.getAttribute("sign"))
                                    append(' ')
                                    append(pedalEl.getAttribute("sostenuto"))
                                    append(' ')
                                    append(pedalEl.getAttribute("soft"))
                                    append(' ')
                                    append(el.getAttribute("type"))
                                }.lowercase()
                                val resolvedType = when {
                                    "sost" in attrStr || pedalEl.getAttribute("sostenuto") == "yes" -> PedalType.SOSTENUTO
                                    "soft" in attrStr || "una" in attrStr || pedalEl.getAttribute("soft") == "yes" -> PedalType.UNA_CORDA
                                    else -> PedalType.SUSTAIN
                                }
                                when (pTypeAttr) {
                                    "start", "sostenuto" -> rawPedals.add(RawPedal(measureNum, dirBeat, isDown = true, resolvedType))
                                    "stop" -> rawPedals.add(RawPedal(measureNum, dirBeat, isDown = false, resolvedType))
                                    "change", "discontinue" -> {
                                        rawPedals.add(RawPedal(measureNum, (dirBeat - 0.01).coerceAtLeast(0.0), isDown = false, resolvedType))
                                        if (pTypeAttr == "change") {
                                            rawPedals.add(RawPedal(measureNum, dirBeat, isDown = true, resolvedType))
                                        }
                                    }
                                }
                            } else {
                                // Check <words> for pedal text markings or navigation markers
                                val rawWords = dirTypeEl?.firstChildElement("words")?.textContent?.trim().orEmpty()
                                val wordsText = rawWords.lowercase()
                                when {
                                    wordsText.contains("una corda") || wordsText.contains("con sordino") ->
                                        rawPedals.add(RawPedal(measureNum, dirBeat, isDown = true, PedalType.UNA_CORDA))
                                    wordsText.contains("tre corde") || wordsText.contains("senza sordino") ->
                                        rawPedals.add(RawPedal(measureNum, dirBeat, isDown = false, PedalType.UNA_CORDA))
                                    wordsText.contains("sost.") || wordsText.contains("sostenuto") ->
                                        rawPedals.add(RawPedal(measureNum, dirBeat, isDown = true, PedalType.SOSTENUTO))
                                    wordsText == "ped." || wordsText == "ped" ->
                                        rawPedals.add(RawPedal(measureNum, dirBeat, isDown = true, PedalType.SUSTAIN))
                                    wordsText == "*" ->
                                        rawPedals.add(RawPedal(measureNum, dirBeat, isDown = false, PedalType.SUSTAIN))
                                    wordsText.contains("d.c. al fine") ->
                                        measureMetaMap[measureNum]?.navigationMarker = "D.C. al Fine"
                                    wordsText.contains("d.c. al coda") ->
                                        measureMetaMap[measureNum]?.navigationMarker = "D.C. al Coda"
                                    wordsText.contains("d.s. al fine") ->
                                        measureMetaMap[measureNum]?.navigationMarker = "D.S. al Fine"
                                    wordsText.contains("d.s. al coda") ->
                                        measureMetaMap[measureNum]?.navigationMarker = "D.S. al Coda"
                                    wordsText == "fine" ->
                                        measureMetaMap[measureNum]?.navigationMarker = "Fine"
                                    wordsText == "da capo" ->
                                        measureMetaMap[measureNum]?.navigationMarker = "D.C. al Fine"
                                }
                                if (dirTypeEl?.firstChildElement("segno") != null && measureMetaMap[measureNum]?.navigationMarker == null) {
                                    measureMetaMap[measureNum]?.navigationMarker = "Segno"
                                }
                                if (dirTypeEl?.firstChildElement("coda") != null && measureMetaMap[measureNum]?.navigationMarker == null) {
                                    measureMetaMap[measureNum]?.navigationMarker = "Coda"
                                }
                            }
                        }
                        "barline" -> {
                            el.firstChildElement("repeat")?.let { repEl ->
                                when (repEl.getAttribute("direction").lowercase()) {
                                    "forward" -> measureMetaMap[measureNum]?.repeatStart = true
                                    "backward" -> {
                                        measureMetaMap[measureNum]?.repeatEnd = true
                                        val times = repEl.getAttribute("times").toIntOrNull()?.coerceIn(2, 16) ?: 2
                                        measureMetaMap[measureNum]?.repeatTimes = times
                                    }
                                }
                            }
                            el.firstChildElement("ending")?.let { endEl ->
                                val nums = endEl.getAttribute("number")
                                    .split(',')
                                    .mapNotNull { it.trim().toIntOrNull() }
                                    .distinct()
                                    .sorted()
                                when (endEl.getAttribute("type").lowercase()) {
                                    "start" -> {
                                        val resolved = nums.ifEmpty { listOf(1) }
                                        measureMetaMap[measureNum]?.endingNumbers = resolved
                                        openEndingNumbers = resolved
                                    }
                                    "stop", "discontinue" -> {
                                        val resolved = nums.ifEmpty { openEndingNumbers }
                                        if (resolved.isNotEmpty()) {
                                            measureMetaMap[measureNum]?.endingNumbers = resolved
                                        }
                                        measureMetaMap[measureNum]?.endingStop = true
                                        openEndingNumbers = emptyList()
                                    }
                                }
                            }
                        }
                        "sound" -> {
                            val tempo = el.getAttribute("tempo").toDoubleOrNull()?.toInt()
                            if (tempo != null && tempo in 20..300) {
                                if (!hasSetGlobalTempo) {
                                    globalTempo = tempo
                                    hasSetGlobalTempo = true
                                }
                                measureMetaMap[measureNum]?.tempoBpm = tempo
                            }
                            // MIDI damper attributes on <sound damper-pedal="yes|no"/>
                            when (el.getAttribute("damper-pedal").lowercase()) {
                                "yes", "127" -> rawPedals.add(
                                    RawPedal(measureNum, cursorTicks / currentDivisions.coerceAtLeast(1.0), true, PedalType.SUSTAIN)
                                )
                                "no", "0" -> rawPedals.add(
                                    RawPedal(measureNum, cursorTicks / currentDivisions.coerceAtLeast(1.0), false, PedalType.SUSTAIN)
                                )
                            }
                        }
                        "backup" -> {
                            val dur = el.firstChildElement("duration")?.textContent?.trim()?.toDoubleOrNull() ?: 0.0
                            cursorTicks = (cursorTicks - dur).coerceAtLeast(0.0)
                        }
                        "forward" -> {
                            val dur = el.firstChildElement("duration")?.textContent?.trim()?.toDoubleOrNull() ?: 0.0
                            cursorTicks += dur
                        }
                        "note" -> {
                            val isChord = el.firstChildElement("chord") != null
                            val isGrace = el.firstChildElement("grace") != null
                            val isRestAttr = el.firstChildElement("rest") != null
                            val pitchEl = el.firstChildElement("pitch")
                            val pitch = if (!isRestAttr && pitchEl != null) {
                                val step = pitchEl.firstChildElement("step")?.textContent?.trim()?.firstOrNull()
                                val alter = pitchEl.firstChildElement("alter")?.textContent?.trim()?.toDoubleOrNull()?.toInt() ?: 0
                                val octave = pitchEl.firstChildElement("octave")?.textContent?.trim()?.toIntOrNull() ?: 4
                                if (step != null) Pitch(step = step, alter = alter, octave = octave) else null
                            } else null

                            val durTicks = el.firstChildElement("duration")?.textContent?.trim()?.toDoubleOrNull() ?: 1.0
                            val voice = el.firstChildElement("voice")?.textContent?.trim()?.toIntOrNull() ?: 1
                            val staff = el.firstChildElement("staff")?.textContent?.trim()?.toIntOrNull() ?: 1
                            val typeText = el.firstChildElement("type")?.textContent?.trim()
                            val dotCount = el.childElements("dot").size.coerceIn(0, 2)
                            val dotted = dotCount > 0

                            var tieStart = false
                            var tieStop = false
                            el.childElements("tie").forEach { tieEl ->
                                when (tieEl.getAttribute("type").lowercase()) {
                                    "start" -> tieStart = true
                                    "stop" -> tieStop = true
                                }
                            }
                            val notationsEl = el.firstChildElement("notations")
                            notationsEl?.childElements("tied")?.forEach { tiedEl ->
                                when (tiedEl.getAttribute("type").lowercase()) {
                                    "start" -> tieStart = true
                                    "stop" -> tieStop = true
                                }
                            }
                            var slurStart = false
                            var slurStop = false
                            notationsEl?.childElements("slur")?.forEach { slurEl ->
                                when (slurEl.getAttribute("type").lowercase()) {
                                    "start" -> slurStart = true
                                    "stop" -> slurStop = true
                                }
                            }
                            val artEl = notationsEl?.firstChildElement("articulations")
                            val parsedArticulation = when {
                                artEl == null -> if (notationsEl?.firstChildElement("fermata") != null) "fermata" else null
                                artEl.firstChildElement("staccato") != null -> "staccato"
                                artEl.firstChildElement("strong-accent") != null -> "marcato"
                                artEl.firstChildElement("accent") != null -> "accent"
                                artEl.firstChildElement("tenuto") != null -> "tenuto"
                                artEl.firstChildElement("staccatissimo") != null -> "staccatissimo"
                                notationsEl.firstChildElement("fermata") != null -> "fermata"
                                else -> null
                            }
                            val noteDyn = if (!isRestAttr && pitch != null) {
                                val d = pendingDynamic
                                if (!isChord) pendingDynamic = null
                                d
                            } else null

                            val accText = el.firstChildElement("accidental")?.textContent?.trim()?.lowercase()
                            val explicitAcc = when (accText) {
                                "sharp" -> Accidental.SHARP
                                "flat" -> Accidental.FLAT
                                "natural" -> Accidental.NATURAL
                                "double-sharp", "sharp-sharp" -> Accidental.DOUBLE_SHARP
                                "flat-flat", "double-flat" -> Accidental.DOUBLE_FLAT
                                "natural-sharp" -> Accidental.SHARP
                                "natural-flat" -> Accidental.FLAT
                                else -> null
                            }
                            val finger = notationsEl
                                ?.firstChildElement("technical")
                                ?.firstChildElement("fingering")
                                ?.textContent?.trim()?.toIntOrNull()?.takeIf { it in 1..5 }
                            val timeModEl = el.firstChildElement("time-modification")
                            val tupletActual = timeModEl?.firstChildElement("actual-notes")?.textContent?.trim()?.toIntOrNull()
                            val tupletNormal = timeModEl?.firstChildElement("normal-notes")?.textContent?.trim()?.toIntOrNull()

                            val div = currentDivisions.coerceAtLeast(1.0)
                            val startTicks = if (isChord) lastNoteStartTicks else cursorTicks
                            if (!isChord) {
                                lastNoteStartTicks = startTicks
                                if (!isGrace) cursorTicks += durTicks
                            }

                            val startBeat = snapBeat(startTicks / div)
                            val durBeats = if (isGrace) 0.125 else snapBeat(durTicks / div).coerceAtLeast(1.0 / 16.0)
                            val noteType = if (typeText != null) NoteType.fromXml(typeText) else NoteType.fromDurationWithDots(durBeats).first

                            val staffClef = activeClefs[staff] ?: activeClefs[if (partIndex >= 1) 2 else 1]
                            val hand = when {
                                staff >= 2 -> Hand.LEFT
                                currentStaves >= 2 -> Hand.RIGHT
                                partIndex >= 1 -> Hand.LEFT
                                staffClef == Clef.BASS -> Hand.LEFT
                                staffClef == Clef.TREBLE -> Hand.RIGHT
                                pitch != null && pitch.midiNumber < 60 -> Hand.LEFT
                                else -> Hand.RIGHT
                            }
                            val finalStaff = if (hand == Hand.RIGHT) 1 else 2
                            val acc = if (pitch != null) {
                                val keyAlter = activeKey.keyAlterForStep(pitch.step)
                                val mKey = Triple(finalStaff, pitch.step.uppercaseChar(), pitch.octave)
                                val prevailing = activeMeasureAlters[mKey] ?: keyAlter
                                val resolved = explicitAcc ?: if (!tieStop && pitch.alter != prevailing) {
                                    when (pitch.alter) {
                                        1 -> Accidental.SHARP
                                        -1 -> Accidental.FLAT
                                        0 -> Accidental.NATURAL
                                        2 -> Accidental.DOUBLE_SHARP
                                        -2 -> Accidental.DOUBLE_FLAT
                                        else -> Accidental.NONE
                                    }
                                } else {
                                    Accidental.NONE
                                }
                                if (resolved != Accidental.NONE || pitch.alter != prevailing) {
                                    activeMeasureAlters[mKey] = pitch.alter
                                }
                                resolved
                            } else {
                                Accidental.NONE
                            }

                            measureNotesMap[measureNum]?.add(
                                ScoreNote(
                                    id = "${scoreId}_m${measureNum}_n${noteIdCounter++}",
                                    pitch = pitch,
                                    isRest = isRestAttr || pitch == null,
                                    hand = hand,
                                    staff = finalStaff,
                                    voice = voice,
                                    startBeatInMeasure = startBeat,
                                    durationBeats = durBeats,
                                    noteType = noteType,
                                    dotted = dotted,
                                    accidental = acc,
                                    tieStart = tieStart,
                                    tieStop = tieStop,
                                    chordWithPrevious = isChord,
                                    finger = finger,
                                    isGrace = isGrace,
                                    tupletActual = tupletActual,
                                    tupletNormal = tupletNormal,
                                    dotCount = dotCount,
                                    clef = staffClef,
                                    slurStart = slurStart,
                                    slurStop = slurStop,
                                    articulation = parsedArticulation,
                                    dynamicMark = noteDyn
                                )
                            )
                        }
                    }
                }
            }
        }

        var activeTsForRest = globalTime
        val measures = measureOrder.mapIndexed { idx, num ->
            val meta = measureMetaMap[num]
            meta?.timeSignature?.let { activeTsForRest = it }
            val notes = (measureNotesMap[num] ?: mutableListOf()).toMutableList()
            val mQuarter = activeTsForRest.measureQuarterBeats
            val maxContentEnd = notes.filter { !it.isGrace }.maxOfOrNull { it.startBeatInMeasure + it.durationBeats } ?: 0.0
            val isPickup = (meta?.isImplicit == true) ||
                (idx == 0 && measureOrder.size >= 2 && maxContentEnd > 0.1 && maxContentEnd < mQuarter - 0.15)
            val actualDur = if (isPickup && maxContentEnd > 0.1 && maxContentEnd < mQuarter - 0.05) {
                snapBeat(maxContentEnd)
            } else {
                null
            }
            val effectiveBarDur = actualDur ?: mQuarter
            val (rt, rd) = NoteType.fromDurationBeats(effectiveBarDur)
            if (notes.none { it.hand == Hand.RIGHT }) {
                notes.add(ScoreNote("${scoreId}_m${num}_r_rest", null, true, Hand.RIGHT, 1, 1, 0.0, effectiveBarDur, rt, rd))
            }
            if (notes.none { it.hand == Hand.LEFT }) {
                notes.add(ScoreNote("${scoreId}_m${num}_l_rest", null, true, Hand.LEFT, 2, 2, 0.0, effectiveBarDur, rt, rd))
            }
            ScoreMeasure(
                number = num,
                notes = notes.sortedWith(compareBy({ it.startBeatInMeasure }, { it.staff }, { it.voice }, { -(it.pitch?.midiNumber ?: 0) })),
                keySignature = meta?.keySignature,
                timeSignature = meta?.timeSignature,
                tempoBpm = meta?.tempoBpm,
                repeatStart = meta?.repeatStart ?: false,
                repeatEnd = meta?.repeatEnd ?: false,
                repeatTimes = meta?.repeatTimes ?: 2,
                endingNumbers = meta?.endingNumbers ?: emptyList(),
                endingStop = meta?.endingStop ?: false,
                navigationMarker = meta?.navigationMarker,
                isPickup = isPickup,
                actualDurationBeats = actualDur,
                clefChanges = meta?.clefChanges?.toMap() ?: emptyMap()
            )
        }.ifEmpty {
            listOf(
                ScoreMeasure(
                    number = 1,
                    notes = listOf(
                        ScoreNote("${scoreId}_m1_r_rest", null, true, Hand.RIGHT, 1, 1, 0.0, globalTime.measureQuarterBeats, NoteType.WHOLE),
                        ScoreNote("${scoreId}_m1_l_rest", null, true, Hand.LEFT, 2, 2, 0.0, globalTime.measureQuarterBeats, NoteType.WHOLE)
                    )
                )
            )
        }

        // Convert raw per-measure pedal cues into global beat positions using the computed timeline
        val measureStartBeats = mutableMapOf<Int, Double>()
        var beatAcc = 0.0
        var activeTs = globalTime
        for (m in measures) {
            m.timeSignature?.let { activeTs = it }
            measureStartBeats[m.number] = beatAcc
            beatAcc += m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTs.measureQuarterBeats
        }
        val pedalEvents = rawPedals.mapNotNull { rp ->
            val mStart = measureStartBeats[rp.measureNumber] ?: return@mapNotNull null
            PedalEvent(
                beatGlobal = (mStart + rp.beatInMeasure).coerceAtLeast(0.0),
                isDown = rp.isDown,
                pedalType = rp.pedalType
            )
        }.sortedWith(compareBy({ it.beatGlobal }, { if (it.isDown) 1 else 0 }))

        val finalTitle = listOfNotNull(workTitle, movementTitle)
            .firstOrNull { it.isNotBlank() } ?: fallbackTitle.ifBlank { "Untitled Score" }

        return ScoreDocument(
            id = scoreId,
            title = finalTitle,
            composer = composer?.ifBlank { "Unknown Composer" } ?: "Unknown Composer",
            genre = genre,
            difficulty = difficulty,
            keySignature = globalKey,
            timeSignature = globalTime,
            tempoBpm = globalTempo,
            measures = measures,
            pedalEvents = pedalEvents,
            sourceFormat = ScoreFormat.MUSIC_XML,
            isEditable = true,
            pageCount = ((measures.size + 11) / 12).coerceAtLeast(1),
            isAiArrangement = parsedIsAiArrangement,
            sourceProvenance = parsedProvenance
        )
    }

    private fun inferExplicitAccidental(pitch: Pitch?, key: KeySignature): Accidental {
        if (pitch == null) return Accidental.NONE
        val keyAlter = key.keyAlterForStep(pitch.step)
        return if (pitch.alter != keyAlter) {
            when (pitch.alter) {
                1 -> Accidental.SHARP
                -1 -> Accidental.FLAT
                0 -> Accidental.NATURAL
                2 -> Accidental.DOUBLE_SHARP
                -2 -> Accidental.DOUBLE_FLAT
                else -> Accidental.NONE
            }
        } else {
            Accidental.NONE
        }
    }

    private fun Element.firstChildElement(tag: String): Element? {
        val children = childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE && (n as Element).tagName == tag) return n
        }
        return null
    }

    private fun Element.childElements(tag: String): List<Element> {
        val list = mutableListOf<Element>()
        val children = childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE && (n as Element).tagName == tag) list.add(n)
        }
        return list
    }

    private data class MeasureMeta(
        var keySignature: KeySignature? = null,
        var timeSignature: TimeSignature? = null,
        var tempoBpm: Int? = null,
        var repeatStart: Boolean = false,
        var repeatEnd: Boolean = false,
        var repeatTimes: Int = 2,
        var endingNumbers: List<Int> = emptyList(),
        var endingStop: Boolean = false,
        var navigationMarker: String? = null,
        var isImplicit: Boolean = false,
        val clefChanges: MutableMap<Int, Clef> = mutableMapOf()
    )

    private data class RawPedal(
        val measureNumber: Int,
        val beatInMeasure: Double,
        val isDown: Boolean,
        val pedalType: PedalType
    )
}
