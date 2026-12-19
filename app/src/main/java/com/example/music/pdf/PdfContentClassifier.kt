package com.example.music.pdf

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Inflater

enum class PdfPageContentType {
    VECTOR,
    SCANNED,
    HYBRID
}

enum class PdfDocumentContentType {
    VECTOR,
    SCANNED,
    HYBRID,
    UNKNOWN
}

data class PdfPageClassification(
    val pageIndex: Int,
    val contentType: PdfPageContentType,
    val hasRasterImage: Boolean,
    val hasVectorDrawing: Boolean,
    val hasMusicOrTextFont: Boolean,
    val rasterImageCount: Int,
    val vectorOpCount: Int,
    val textOpCount: Int
)

data class PdfInspectionResult(
    val documentType: PdfDocumentContentType,
    val pageCount: Int,
    val pages: List<PdfPageClassification>,
    val hasEmbeddedMusicXml: Boolean = false,
    val hasEmbeddedMidi: Boolean = false
) {
    val vectorPageCount: Int get() = pages.count { it.contentType == PdfPageContentType.VECTOR }
    val scannedPageCount: Int get() = pages.count { it.contentType == PdfPageContentType.SCANNED }
    val hybridPageCount: Int get() = pages.count { it.contentType == PdfPageContentType.HYBRID }

    fun pageTypeFor(pageIndex: Int): PdfPageContentType =
        pages.firstOrNull { it.pageIndex == pageIndex }?.contentType
            ?: when (documentType) {
                PdfDocumentContentType.VECTOR -> PdfPageContentType.VECTOR
                PdfDocumentContentType.SCANNED -> PdfPageContentType.SCANNED
                PdfDocumentContentType.HYBRID -> PdfPageContentType.HYBRID
                PdfDocumentContentType.UNKNOWN -> PdfPageContentType.HYBRID
            }

    fun summaryLabel(): String = when (documentType) {
        PdfDocumentContentType.VECTOR -> "Vector PDF"
        PdfDocumentContentType.SCANNED -> "Scanned PDF"
        PdfDocumentContentType.HYBRID -> "Hybrid PDF (${vectorPageCount}v/${scannedPageCount}s/${hybridPageCount}h)"
        PdfDocumentContentType.UNKNOWN -> "PDF"
    }
}

/**
 * Pure-JVM PDF structure & content-stream inspector.
 * Classifies each page as VECTOR (engraved lines/curves/glyph fonts), SCANNED (embedded raster images),
 * or HYBRID (both raster background/excerpts and vector markings/text) without modifying PDF bytes.
 * Also flags embedded MusicXML / MIDI file attachments when present inside a PDF portfolio.
 */
object PdfContentClassifier {

    private val OBJ_REGEX = Regex("""(\d+)\s+\d+\s+obj\b""")
    private val REF_REGEX = Regex("""(\d+)\s+\d+\s+R\b""")
    private val TYPE_PAGE_REGEX = Regex("""/Type\s*/Page\b(?!s)""")
    private val SUBTYPE_IMAGE_REGEX = Regex("""/Subtype\s*/Image\b""")
    private val FONT_KEY_REGEX = Regex("""/Font\b""")
    private val CONTENTS_ARRAY_REGEX = Regex("""/Contents\s*\[([^\]]*)]""")
    private val CONTENTS_SINGLE_REGEX = Regex("""/Contents\s+(\d+)\s+\d+\s+R\b""")
    private val XOBJECT_REF_REGEX = Regex("""/XObject\s+(\d+)\s+\d+\s+R\b""")
    private val XOBJECT_DICT_REGEX = Regex("""/XObject\s*<<([^>]*)>>""")
    private val RESOURCES_REF_REGEX = Regex("""/Resources\s+(\d+)\s+\d+\s+R\b""")
    private val EMBEDDED_XML_REGEX = Regex("""(?i)\.(musicxml|mxl|xml)\b|application/vnd\.recordare\.musicxml""")
    private val EMBEDDED_MIDI_REGEX = Regex("""(?i)\.(mid|midi)\b|audio/midi""")
    private val DO_IMAGE_REGEX = Regex("""/[A-Za-z0-9_.-]+\s+Do\b""")
    private val VECTOR_OP_REGEX = Regex("""(?m)(?:^|[\s\])])(?:m|l|c|v|y|re|S|s|f|F|f\*|B|B\*|b|b\*)(?=$|[\s\[])""")
    private val TEXT_OP_REGEX = Regex("""\b(?:Tj|TJ|'|")\b""")
    private val IMAGE_BYTES_MARKER = "/Subtype /Image".toByteArray(Charsets.ISO_8859_1)

    fun inspectFile(file: File): PdfInspectionResult {
        if (!file.exists() || file.length() <= 0L) {
            return PdfInspectionResult(PdfDocumentContentType.UNKNOWN, 0, emptyList())
        }
        // Guard against extreme multi-hundred-MB scans while reading enough to classify cleanly.
        val bytes = if (file.length() <= 64L * 1024L * 1024L) {
            file.readBytes()
        } else {
            file.inputStream().use { input ->
                val cap = 16 * 1024 * 1024
                val buf = ByteArray(cap)
                val read = input.read(buf)
                if (read > 0) buf.copyOf(read) else ByteArray(0)
            }
        }
        return inspectBytes(bytes)
    }

    fun inspectBytes(bytes: ByteArray): PdfInspectionResult {
        if (bytes.size < 8) {
            return PdfInspectionResult(PdfDocumentContentType.UNKNOWN, 0, emptyList())
        }
        val raw = String(bytes, Charsets.ISO_8859_1)
        if (!raw.contains("%PDF-")) {
            return PdfInspectionResult(PdfDocumentContentType.UNKNOWN, 0, emptyList())
        }

        val hasEmbeddedXml = raw.contains("/EmbeddedFile") && EMBEDDED_XML_REGEX.containsMatchIn(raw)
        val hasEmbeddedMidi = raw.contains("/EmbeddedFile") && EMBEDDED_MIDI_REGEX.containsMatchIn(raw)

        val objects = parseObjects(bytes, raw)
        val pageEntries = objects.entries
            .filter { (_, obj) -> TYPE_PAGE_REGEX.containsMatchIn(obj.dictAndText) }
            .sortedBy { it.key }

        if (pageEntries.isEmpty()) {
            // Fallback document-level heuristic when PDF uses compressed object streams (/ObjStm)
            val hasImg = raw.contains(Regex("""/Subtype\s*/Image\b""")) || containsSubsequence(bytes, IMAGE_BYTES_MARKER)
            val hasFont = raw.contains("/Font")
            val hasVec = raw.contains("/FlateDecode") && !hasImg
            val docType = when {
                hasImg && (hasFont || hasVec) -> PdfDocumentContentType.HYBRID
                hasImg -> PdfDocumentContentType.SCANNED
                hasFont || hasVec -> PdfDocumentContentType.VECTOR
                else -> PdfDocumentContentType.UNKNOWN
            }
            return PdfInspectionResult(
                documentType = docType,
                pageCount = 0,
                pages = emptyList(),
                hasEmbeddedMusicXml = hasEmbeddedXml,
                hasEmbeddedMidi = hasEmbeddedMidi
            )
        }

        val classifications = pageEntries.mapIndexed { pageIdx, (_, pageObj) ->
            val dict = pageObj.dictAndText
            val resourceObjText = resolveResourcesText(dict, objects)
            val combinedMeta = dict + "\n" + resourceObjText

            val hasFont = FONT_KEY_REGEX.containsMatchIn(combinedMeta)
            val imageXObjRefs = extractImageXObjectRefs(combinedMeta, objects)

            val contentRefs = mutableListOf<Int>()
            CONTENTS_ARRAY_REGEX.find(dict)?.let { match ->
                REF_REGEX.findAll(match.groupValues[1]).forEach { r ->
                    r.groupValues[1].toIntOrNull()?.let(contentRefs::add)
                }
            }
            if (contentRefs.isEmpty()) {
                CONTENTS_SINGLE_REGEX.find(dict)?.groupValues?.get(1)?.toIntOrNull()?.let(contentRefs::add)
            }

            var vectorOps = 0
            var textOps = 0
            var doCalls = 0
            for (refId in contentRefs) {
                val streamObj = objects[refId] ?: continue
                val streamText = decodeStreamText(bytes, streamObj)
                if (streamText.isNotEmpty()) {
                    vectorOps += VECTOR_OP_REGEX.findAll(streamText).count()
                    textOps += TEXT_OP_REGEX.findAll(streamText).count()
                    doCalls += DO_IMAGE_REGEX.findAll(streamText).count()
                }
            }

            val rasterCount = imageXObjRefs.size.coerceAtLeast(if (imageXObjRefs.isNotEmpty()) doCalls else 0)
            val hasRaster = imageXObjRefs.isNotEmpty()
            val hasVector = vectorOps >= 12 || (hasFont && textOps >= 2)
            val hasMusicOrText = hasFont && textOps > 0

            val pageType = when {
                hasRaster && (vectorOps >= 20 || (hasFont && textOps >= 4)) -> PdfPageContentType.HYBRID
                hasRaster -> PdfPageContentType.SCANNED
                hasVector || hasFont -> PdfPageContentType.VECTOR
                else -> PdfPageContentType.HYBRID
            }

            PdfPageClassification(
                pageIndex = pageIdx,
                contentType = pageType,
                hasRasterImage = hasRaster,
                hasVectorDrawing = hasVector,
                hasMusicOrTextFont = hasMusicOrText,
                rasterImageCount = rasterCount,
                vectorOpCount = vectorOps,
                textOpCount = textOps
            )
        }

        val vecCount = classifications.count { it.contentType == PdfPageContentType.VECTOR }
        val scanCount = classifications.count { it.contentType == PdfPageContentType.SCANNED }
        val docType = when {
            vecCount == classifications.size -> PdfDocumentContentType.VECTOR
            scanCount == classifications.size -> PdfDocumentContentType.SCANNED
            classifications.isNotEmpty() -> PdfDocumentContentType.HYBRID
            else -> PdfDocumentContentType.UNKNOWN
        }

        return PdfInspectionResult(
            documentType = docType,
            pageCount = classifications.size,
            pages = classifications,
            hasEmbeddedMusicXml = hasEmbeddedXml,
            hasEmbeddedMidi = hasEmbeddedMidi
        )
    }

    private data class PdfObjSpan(
        val id: Int,
        val startOffset: Int,
        val endOffset: Int,
        val dictAndText: String,
        val isFlate: Boolean,
        val streamDataStart: Int,
        val streamDataEnd: Int
    )

    private fun parseObjects(bytes: ByteArray, raw: String): Map<Int, PdfObjSpan> {
        val map = LinkedHashMap<Int, PdfObjSpan>()
        val matches = OBJ_REGEX.findAll(raw)
        for (m in matches) {
            val id = m.groupValues[1].toIntOrNull() ?: continue
            val start = m.range.last + 1
            val endObjIdx = raw.indexOf("endobj", start)
            val end = if (endObjIdx > start) endObjIdx else raw.length
            val body = raw.substring(start, end)
            val streamMarkerIdx = body.indexOf("stream")
            if (streamMarkerIdx >= 0) {
                val dictOnly = body.substring(0, streamMarkerIdx)
                var dataStart = start + streamMarkerIdx + 6
                if (dataStart < bytes.size && bytes[dataStart] == '\r'.code.toByte()) dataStart++
                if (dataStart < bytes.size && bytes[dataStart] == '\n'.code.toByte()) dataStart++
                val endStreamRel = body.indexOf("endstream", streamMarkerIdx)
                var dataEnd = if (endStreamRel > streamMarkerIdx) start + endStreamRel else end
                while (dataEnd > dataStart && (bytes[dataEnd - 1] == '\n'.code.toByte() || bytes[dataEnd - 1] == '\r'.code.toByte())) {
                    dataEnd--
                }
                val isFlate = dictOnly.contains("/FlateDecode")
                map[id] = PdfObjSpan(
                    id = id,
                    startOffset = start,
                    endOffset = end,
                    dictAndText = dictOnly,
                    isFlate = isFlate,
                    streamDataStart = dataStart.coerceIn(0, bytes.size),
                    streamDataEnd = dataEnd.coerceIn(0, bytes.size)
                )
            } else {
                map[id] = PdfObjSpan(
                    id = id,
                    startOffset = start,
                    endOffset = end,
                    dictAndText = body,
                    isFlate = false,
                    streamDataStart = -1,
                    streamDataEnd = -1
                )
            }
        }
        return map
    }

    private fun resolveResourcesText(pageDict: String, objects: Map<Int, PdfObjSpan>): String {
        val refId = RESOURCES_REF_REGEX.find(pageDict)?.groupValues?.get(1)?.toIntOrNull()
        return if (refId != null) objects[refId]?.dictAndText.orEmpty() else ""
    }

    private fun extractImageXObjectRefs(meta: String, objects: Map<Int, PdfObjSpan>): Set<Int> {
        val refs = LinkedHashSet<Int>()
        // Direct /XObject << ... >>
        XOBJECT_DICT_REGEX.findAll(meta).forEach { m ->
            REF_REGEX.findAll(m.groupValues[1]).forEach { r ->
                val id = r.groupValues[1].toIntOrNull() ?: return@forEach
                val target = objects[id]
                if (target != null && SUBTYPE_IMAGE_REGEX.containsMatchIn(target.dictAndText)) {
                    refs.add(id)
                }
            }
        }
        // Indirect /XObject N 0 R
        XOBJECT_REF_REGEX.findAll(meta).forEach { m ->
            val xObjDictId = m.groupValues[1].toIntOrNull() ?: return@forEach
            val xObjDict = objects[xObjDictId]?.dictAndText ?: return@forEach
            REF_REGEX.findAll(xObjDict).forEach { r ->
                val id = r.groupValues[1].toIntOrNull() ?: return@forEach
                val target = objects[id]
                if (target != null && SUBTYPE_IMAGE_REGEX.containsMatchIn(target.dictAndText)) {
                    refs.add(id)
                }
            }
        }
        return refs
    }

    private fun decodeStreamText(bytes: ByteArray, obj: PdfObjSpan): String {
        if (obj.streamDataStart < 0 || obj.streamDataEnd <= obj.streamDataStart) return ""
        val len = obj.streamDataEnd - obj.streamDataStart
        if (len > 4 * 1024 * 1024) return ""
        return if (!obj.isFlate) {
            String(bytes, obj.streamDataStart, len, Charsets.ISO_8859_1)
        } else {
            val inflater = Inflater()
            try {
                inflater.setInput(bytes, obj.streamDataStart, len)
                val out = ByteArrayOutputStream(minOf(len * 4, 256 * 1024))
                val buf = ByteArray(8192)
                while (!inflater.finished() && out.size() < 2 * 1024 * 1024) {
                    val count = inflater.inflate(buf)
                    if (count <= 0) break
                    out.write(buf, 0, count)
                }
                String(out.toByteArray(), Charsets.ISO_8859_1)
            } catch (_: Throwable) {
                ""
            } finally {
                inflater.end()
            }
        }
    }

    private fun containsSubsequence(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        val limit = haystack.size - needle.size
        outer@ for (i in 0..limit) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
