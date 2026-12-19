package ai.core.musicxml

import ai.core.music_data.*
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import kotlin.math.abs

/**
 * Independent MusicXML 3.1 / 4.0 & compressed MXL parser converting directly into CanonicalScore.
 * Uses standard JDK DOM parsing so it executes identically on Android and headless JVM tests
 * without requiring Android XmlPullParser stubs.
 */
object AiMusicXmlParser {

    fun parseBytes(bytes: ByteArray, fileName: String, scoreId: String = UUID.randomUUID().toString()): Pair<CanonicalScore, CanonicalSourceKind> {
        val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
        return if (isZip) {
            val xml = extractMxlXml(bytes)
            parseXmlString(xml, fileName, scoreId, CanonicalSourceKind.MXL) to CanonicalSourceKind.MXL
        } else {
            val xml = String(bytes, Charsets.UTF_8)
            parseXmlString(xml, fileName, scoreId, CanonicalSourceKind.MUSIC_XML) to CanonicalSourceKind.MUSIC_XML
        }
    }

    fun parseXmlString(
        xml: String,
        fallbackTitle: String,
        scoreId: String = UUID.randomUUID().toString(),
        sourceKind: CanonicalSourceKind = CanonicalSourceKind.MUSIC_XML
    ): CanonicalScore {
        val cleanXml = xml.removePrefix("\uFEFF").trim()
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(cleanXml)))
        val root = doc.documentElement

        val workTitle = childText(root, "work", "work-title")
            ?: childText(root, "movement-title")
            ?: fallbackTitle.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Untitled Score" }
        val composer = findCreatorComposer(root) ?: "Unknown Composer"

        val parts = childElements(root, "part")
        if (parts.isEmpty()) {
            throw IllegalArgumentException("MusicXML contains no <part> elements.")
        }

        // Parse up to 2 piano parts (single grand-staff part or separate RH/LH parts)
        val parsedMeasuresByNum = LinkedHashMap<Int, MutableList<CanonicalNote>>()
        val measureMeta = LinkedHashMap<Int, MeasureMeta>()
        val measureOrder = mutableListOf<Int>()
        val pedals = mutableListOf<CanonicalPedalEvent>()

        var initialKey = CanonicalKeySig(0, "major")
        var initialTime = CanonicalTimeSig(4, 4)
        var initialTempo = 100
        var hasInitKey = false
        var hasInitTime = false
        var hasInitTempo = false
        var noteSeq = 0

        for ((partIdx, partEl) in parts.take(2).withIndex()) {
            val defaultStaff = if (partIdx == 0) 1 else 2
            var divisions = 1
            var activeTime = initialTime
            var activeKey = initialKey
            val activeClefs = mutableMapOf(1 to CanonicalClef.TREBLE, 2 to CanonicalClef.BASS)
            var globalCursor = 0.0
            val mEls = childElements(partEl, "measure")

            for ((mIdx, mEl) in mEls.withIndex()) {
                val mNumAttr = mEl.getAttribute("number")
                val mNum = mNumAttr.toIntOrNull() ?: (mIdx + 1)
                val implicit = mEl.getAttribute("implicit").equals("yes", ignoreCase = true)
                if (mNum !in parsedMeasuresByNum) {
                    parsedMeasuresByNum[mNum] = mutableListOf()
                    measureMeta[mNum] = MeasureMeta(isPickup = implicit || mNum == 0)
                    measureOrder.add(mNum)
                }
                val meta = measureMeta[mNum]!!
                val list = parsedMeasuresByNum[mNum]!!
                var cursorBeats = 0.0
                var lastNoteStart = 0.0
                var maxCursor = 0.0
                var currentDynamic: String? = null

                val children = mEl.childNodes
                for (ci in 0 until children.length) {
                    val node = children.item(ci)
                    if (node.nodeType != Node.ELEMENT_NODE) continue
                    val el = node as Element
                    when (el.tagName) {
                        "attributes" -> {
                            directChildText(el, "divisions")?.toIntOrNull()?.takeIf { it > 0 }?.let { divisions = it }
                            directChild(el, "key")?.let { kEl ->
                                val fifths = directChildText(kEl, "fifths")?.toIntOrNull() ?: 0
                                val mode = directChildText(kEl, "mode") ?: "major"
                                val ks = CanonicalKeySig(fifths.coerceIn(-7, 7), mode)
                                if (!hasInitKey) {
                                    initialKey = ks
                                    hasInitKey = true
                                } else if (ks != activeKey && partIdx == 0) {
                                    meta.keyChange = ks
                                }
                                activeKey = ks
                            }
                            directChild(el, "time")?.let { tEl ->
                                val b = directChildText(tEl, "beats")?.toIntOrNull() ?: 4
                                val bt = directChildText(tEl, "beat-type")?.toIntOrNull() ?: 4
                                val ts = CanonicalTimeSig(b.coerceAtLeast(1), bt.coerceAtLeast(1))
                                if (!hasInitTime) {
                                    initialTime = ts
                                    hasInitTime = true
                                } else if (ts != activeTime && partIdx == 0) {
                                    meta.timeChange = ts
                                }
                                activeTime = ts
                            }
                            childElements(el, "clef").forEach { cEl ->
                                val sNum = cEl.getAttribute("number").toIntOrNull() ?: defaultStaff
                                val sign = directChildText(cEl, "sign").orEmpty().uppercase()
                                val line = directChildText(cEl, "line")?.toIntOrNull() ?: 2
                                val clef = when {
                                    sign == "F" -> CanonicalClef.BASS
                                    sign == "C" && line == 4 -> CanonicalClef.TENOR
                                    sign == "C" -> CanonicalClef.ALTO
                                    else -> CanonicalClef.TREBLE
                                }
                                if (activeClefs[sNum] != clef && mIdx > 0) {
                                    meta.clefChanges[sNum] = clef
                                }
                                activeClefs[sNum] = clef
                            }
                        }
                        "direction" -> {
                            directChild(el, "sound")?.getAttribute("tempo")?.toDoubleOrNull()?.toInt()?.takeIf { it in 20..300 }?.let { bpm ->
                                if (!hasInitTempo) {
                                    initialTempo = bpm
                                    hasInitTempo = true
                                } else if (partIdx == 0) {
                                    meta.tempoChange = bpm
                                }
                            }
                            directChild(el, "direction-type")?.let { dt ->
                                directChild(dt, "pedal")?.let { ped ->
                                    val type = ped.getAttribute("type").lowercase()
                                    if (type == "start" || type == "continue") {
                                        pedals.add(CanonicalPedalEvent(globalCursor + cursorBeats, isDown = true))
                                    } else if (type == "stop") {
                                        pedals.add(CanonicalPedalEvent(globalCursor + cursorBeats, isDown = false))
                                    }
                                }
                                directChild(dt, "dynamics")?.let { dynEl ->
                                    val dKids = dynEl.childNodes
                                    for (di in 0 until dKids.length) {
                                        val dn = dKids.item(di)
                                        if (dn.nodeType == Node.ELEMENT_NODE) {
                                            currentDynamic = (dn as Element).tagName
                                            break
                                        }
                                    }
                                }
                            }
                        }
                        "backup" -> {
                            val d = directChildText(el, "duration")?.toDoubleOrNull() ?: 0.0
                            cursorBeats = (cursorBeats - d / divisions).coerceAtLeast(0.0)
                        }
                        "forward" -> {
                            val d = directChildText(el, "duration")?.toDoubleOrNull() ?: 0.0
                            cursorBeats += d / divisions
                            if (cursorBeats > maxCursor) maxCursor = cursorBeats
                        }
                        "barline" -> {
                            directChild(el, "repeat")?.let { rep ->
                                val dir = rep.getAttribute("direction").lowercase()
                                if (dir == "forward") meta.repeatStart = true
                                if (dir == "backward") {
                                    meta.repeatEnd = true
                                    rep.getAttribute("times").toIntOrNull()?.takeIf { it >= 2 }?.let { meta.repeatTimes = it }
                                }
                            }
                        }
                        "note" -> {
                            val isGrace = directChild(el, "grace") != null
                            val isChord = directChild(el, "chord") != null
                            val isRest = directChild(el, "rest") != null
                            val durDiv = directChildText(el, "duration")?.toDoubleOrNull() ?: 0.0
                            val durBeats = if (isGrace) 0.0 else (durDiv / divisions).coerceAtLeast(0.0)
                            val staff = directChildText(el, "staff")?.toIntOrNull() ?: defaultStaff
                            val voice = directChildText(el, "voice")?.toIntOrNull() ?: staff
                            val hand = if (staff == 2) CanonicalHand.LEFT else CanonicalHand.RIGHT
                            val onset = if (isChord) lastNoteStart else cursorBeats

                            val typeStr = directChildText(el, "type")
                            val dots = childElements(el, "dot").size
                            val noteType = if (typeStr != null) CanonicalNoteType.fromXml(typeStr)
                            else CanonicalNoteType.decomposeDuration(durBeats.coerceAtLeast(0.125)).first

                            var tupletActual: Int? = null
                            var tupletNormal: Int? = null
                            directChild(el, "time-modification")?.let { tm ->
                                tupletActual = directChildText(tm, "actual-notes")?.toIntOrNull()
                                tupletNormal = directChildText(tm, "normal-notes")?.toIntOrNull()
                            }

                            var tieStart = false
                            var tieStop = false
                            childElements(el, "tie").forEach { tEl ->
                                when (tEl.getAttribute("type").lowercase()) {
                                    "start" -> tieStart = true
                                    "stop" -> tieStop = true
                                }
                            }

                            val acc = when (directChildText(el, "accidental")?.lowercase()) {
                                "sharp" -> CanonicalAccidental.SHARP
                                "flat" -> CanonicalAccidental.FLAT
                                "natural" -> CanonicalAccidental.NATURAL
                                "double-sharp", "sharp-sharp" -> CanonicalAccidental.DOUBLE_SHARP
                                "flat-flat", "double-flat" -> CanonicalAccidental.DOUBLE_FLAT
                                else -> CanonicalAccidental.NONE
                            }

                            val pitch = if (isRest) null else directChild(el, "pitch")?.let { pEl ->
                                val step = directChildText(pEl, "step")?.firstOrNull()?.uppercaseChar() ?: 'C'
                                val alter = directChildText(pEl, "alter")?.toDoubleOrNull()?.toInt() ?: 0
                                val oct = directChildText(pEl, "octave")?.toIntOrNull() ?: 4
                                CanonicalPitch(step, alter, oct)
                            }

                            var finger: Int? = null
                            var articulation: String? = null
                            var slurStart = false
                            var slurStop = false
                            directChild(el, "notations")?.let { notEl ->
                                directChild(notEl, "technical")?.let { tech ->
                                    finger = directChildText(tech, "fingering")?.trim()?.toIntOrNull()?.takeIf { it in 1..5 }
                                }
                                directChild(notEl, "articulations")?.let { art ->
                                    val kids = art.childNodes
                                    for (ak in 0 until kids.length) {
                                        if (kids.item(ak).nodeType == Node.ELEMENT_NODE) {
                                            articulation = (kids.item(ak) as Element).tagName
                                            break
                                        }
                                    }
                                }
                                childElements(notEl, "slur").forEach { sEl ->
                                    when (sEl.getAttribute("type").lowercase()) {
                                        "start" -> slurStart = true
                                        "stop" -> slurStop = true
                                    }
                                }
                            }

                            list.add(
                                CanonicalNote(
                                    id = "${scoreId}_x_${noteSeq++}",
                                    pitch = pitch,
                                    isRest = isRest,
                                    hand = hand,
                                    staff = staff,
                                    voice = voice,
                                    startBeat = snapCanonicalBeat(onset),
                                    durationBeats = snapCanonicalBeat(durBeats),
                                    noteType = noteType,
                                    dotCount = dots,
                                    accidental = acc,
                                    tieStart = tieStart,
                                    tieStop = tieStop,
                                    chordWithPrevious = isChord,
                                    tupletActual = tupletActual,
                                    tupletNormal = tupletNormal,
                                    isGrace = isGrace,
                                    clef = activeClefs[staff],
                                    finger = finger,
                                    articulation = articulation,
                                    dynamicMark = currentDynamic,
                                    slurStart = slurStart,
                                    slurStop = slurStop
                                )
                            )
                            currentDynamic = null
                            if (!isGrace && !isChord) {
                                lastNoteStart = cursorBeats
                                cursorBeats += durBeats
                                if (cursorBeats > maxCursor) maxCursor = cursorBeats
                            }
                        }
                    }
                }
                if (partIdx == 0 && maxCursor > 0.05) {
                    meta.observedSpan = maxCursor
                    if (mIdx == 0 && measureOrder.size >= 2 && maxCursor < activeTime.quarterBeats - 0.15) {
                        meta.isPickup = true
                    }
                }
                globalCursor += if (maxCursor > 0.05) maxCursor else activeTime.quarterBeats
            }
        }

        // Only allow heuristic pickup marking on multi-measure scores (never mask a broken 1-bar score)
        val finalMeasures = measureOrder.mapIndexed { idx, num ->
            val meta = measureMeta[num]!!
            val pickup = meta.isPickup && (idx == 0 && measureOrder.size >= 2 || num == 0)
            val ts = meta.timeChange ?: initialTime
            val actualDur = meta.observedSpan?.takeIf { pickup && it < ts.quarterBeats - 0.15 }
            CanonicalMeasure(
                number = num,
                notes = parsedMeasuresByNum[num].orEmpty(),
                keySignature = meta.keyChange,
                timeSignature = meta.timeChange,
                tempoBpm = meta.tempoChange,
                isPickup = pickup,
                actualDurationBeats = actualDur,
                repeatStart = meta.repeatStart,
                repeatEnd = meta.repeatEnd,
                repeatTimes = meta.repeatTimes,
                clefChanges = meta.clefChanges.toMap()
            )
        }

        return CanonicalScore(
            id = scoreId,
            title = workTitle,
            composer = composer,
            keySignature = initialKey,
            timeSignature = initialTime,
            tempoBpm = initialTempo,
            measures = finalMeasures,
            pedalEvents = pedals.sortedBy { it.globalBeat },
            sourceKind = sourceKind,
            sourceEngine = "AiMusicXmlParser",
            pageCount = ((finalMeasures.size + 11) / 12).coerceAtLeast(1)
        )
    }

    private data class MeasureMeta(
        var keyChange: CanonicalKeySig? = null,
        var timeChange: CanonicalTimeSig? = null,
        var tempoChange: Int? = null,
        var isPickup: Boolean = false,
        var observedSpan: Double? = null,
        var repeatStart: Boolean = false,
        var repeatEnd: Boolean = false,
        var repeatTimes: Int = 2,
        val clefChanges: MutableMap<Int, CanonicalClef> = mutableMapOf()
    )

    private fun extractMxlXml(zipBytes: ByteArray): String {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    entries[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
            }
        }
        val container = entries["META-INF/container.xml"]?.let { String(it, Charsets.UTF_8) }
        val rootPath = container?.let { Regex("""full-path="([^"]+)"""").find(it)?.groupValues?.get(1) }
        val targetBytes = (rootPath?.let { entries[it] })
            ?: entries.entries.firstOrNull { (k, _) ->
                !k.startsWith("META-INF") && (k.endsWith(".musicxml", true) || k.endsWith(".xml", true))
            }?.value
            ?: throw IllegalArgumentException("MXL archive contains no MusicXML document.")
        return String(targetBytes, Charsets.UTF_8)
    }

    private fun findCreatorComposer(root: Element): String? {
        val id = directChild(root, "identification") ?: return null
        return childElements(id, "creator")
            .firstOrNull { it.getAttribute("type").equals("composer", true) }
            ?.textContent?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun directChild(el: Element, tag: String): Element? {
        val kids = el.childNodes
        for (i in 0 until kids.length) {
            val n = kids.item(i)
            if (n.nodeType == Node.ELEMENT_NODE && (n as Element).tagName == tag) return n
        }
        return null
    }

    private fun childElements(el: Element, tag: String): List<Element> {
        val out = mutableListOf<Element>()
        val kids = el.childNodes
        for (i in 0 until kids.length) {
            val n = kids.item(i)
            if (n.nodeType == Node.ELEMENT_NODE && (n as Element).tagName == tag) out.add(n)
        }
        return out
    }

    private fun directChildText(el: Element, tag: String): String? =
        directChild(el, tag)?.textContent?.trim()

    private fun childText(root: Element, parentTag: String, childTag: String? = null): String? {
        val p = directChild(root, parentTag) ?: return null
        return if (childTag == null) p.textContent?.trim() else directChildText(p, childTag)
    }
}
