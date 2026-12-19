package ai.engines.pdf

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Inflater

enum class PdfPageKind { VECTOR, SCANNED, HYBRID }

data class PdfPageAnalysis(
    val pageIndex: Int,
    val kind: PdfPageKind,
    val imageCount: Int,
    val hasVectorMusicFonts: Boolean,
    val hasContentStream: Boolean
)

data class PdfEmbeddedAttachment(
    val fileName: String,
    val kind: String, // MUSIC_XML, MXL, MIDI
    val bytes: ByteArray
)

data class PdfStructureReport(
    val pageCount: Int,
    val dominantKind: PdfPageKind,
    val pageAnalyses: List<PdfPageAnalysis>,
    val musicFontsDetected: List<String>,
    val embeddedJpegCount: Int,
    val embeddedAttachments: List<PdfEmbeddedAttachment>
)

/**
 * Pure-JVM PDF structure analyzer:
 * - Distinguishes VECTOR vs SCANNED vs HYBRID PDFs per page.
 * - Detects SMuFL / MuseScore / LilyPond / Finale / Sibelius music fonts.
 * - Extracts FlateDecode content streams safely.
 * - Extracts raw /DCTDecode JPEG image streams directly (enabling real JVM + Android OMR on scanned PDFs
 *   like the uploaded Sonata PDF without requiring external binaries like pdftoppm).
 * - Detects embedded MusicXML/MXL/MIDI file streams when present.
 */
object PdfStructureAnalyzer {

    private val MUSIC_FONT_KEYWORDS = listOf(
        "bravura", "mscore", "feta", "emmentaler", "petaluma", "leland",
        "maestro", "opus", "gonville", "helsinki", "jazzcord", "engru", "smufl",
        "music", "sonata", "engraver", "finale", "sibelius"
    )

    fun analyze(file: File): PdfStructureReport = analyzeBytes(file.readBytes())

    fun analyzeBytes(pdfBytes: ByteArray): PdfStructureReport {
        val raw = String(pdfBytes, Charsets.ISO_8859_1)
        val pageCount = countPages(raw)
        val musicFonts = detectMusicFonts(raw)
        val hasAnyVectorFonts = musicFonts.isNotEmpty()
        val jpegs = extractEmbeddedJpegs(pdfBytes)
        val imageTokenCount = Regex("""/Subtype\s*/Image\b""").findAll(raw).count()
        val effectiveImgCount = maxOf(jpegs.size, imageTokenCount)
        val attachments = extractEmbeddedAttachments(pdfBytes, raw)

        val streamBlocks = extractContentStreams(pdfBytes)
        val hasVectorDrawingOps = streamBlocks.any { s ->
            (s.contains(" l\n") || s.contains(" l ") || s.contains(" re\n") || s.contains(" c\n")) &&
                (s.contains(" Tj") || s.contains(" TJ"))
        } || raw.contains("/FlateDecode") && hasAnyVectorFonts

        val pages = (0 until pageCount).map { idx ->
            val kind = when {
                effectiveImgCount >= pageCount && hasAnyVectorFonts -> PdfPageKind.HYBRID
                effectiveImgCount >= pageCount -> PdfPageKind.SCANNED
                effectiveImgCount > 0 && hasVectorDrawingOps -> PdfPageKind.HYBRID
                hasAnyVectorFonts || hasVectorDrawingOps -> PdfPageKind.VECTOR
                else -> PdfPageKind.SCANNED
            }
            PdfPageAnalysis(
                pageIndex = idx,
                kind = kind,
                imageCount = if (effectiveImgCount >= pageCount) 1 else if (idx < effectiveImgCount) 1 else 0,
                hasVectorMusicFonts = hasAnyVectorFonts,
                hasContentStream = streamBlocks.isNotEmpty()
            )
        }

        val dominant = when {
            pages.any { it.kind == PdfPageKind.HYBRID } -> PdfPageKind.HYBRID
            pages.all { it.kind == PdfPageKind.VECTOR } && pages.isNotEmpty() -> PdfPageKind.VECTOR
            pages.any { it.kind == PdfPageKind.SCANNED } && pages.any { it.kind == PdfPageKind.VECTOR } -> PdfPageKind.HYBRID
            else -> PdfPageKind.SCANNED
        }

        return PdfStructureReport(
            pageCount = pageCount,
            dominantKind = dominant,
            pageAnalyses = pages,
            musicFontsDetected = musicFonts,
            embeddedJpegCount = jpegs.size,
            embeddedAttachments = attachments
        )
    }

    /**
     * Extracts valid embedded JPEG byte streams (/Filter /DCTDecode or JPEG SOI..EOI inside PDF streams).
     */
    fun extractEmbeddedJpegs(pdfBytes: ByteArray): List<ByteArray> {
        val raw = String(pdfBytes, Charsets.ISO_8859_1)
        val out = mutableListOf<ByteArray>()
        val objPattern = Regex("""(\d+\s+\d+\s+obj\b)(.*?)stream\r?\n""", setOf(RegexOption.DOT_MATCHES_ALL))
        val endStreamMarker = "endstream".toByteArray(Charsets.ISO_8859_1)

        for (match in objPattern.findAll(raw)) {
            val dict = match.groupValues[2]
            if (!dict.contains("/Subtype") || !dict.contains("/Image")) continue
            if (!dict.contains("/DCTDecode")) continue

            val startPos = match.range.last + 1
            val endPos = indexOfBytes(pdfBytes, endStreamMarker, startPos)
            if (endPos <= startPos) continue

            // Trim trailing CRLF before endstream
            var trimmedEnd = endPos
            while (trimmedEnd > startPos && (pdfBytes[trimmedEnd - 1] == '\n'.code.toByte() || pdfBytes[trimmedEnd - 1] == '\r'.code.toByte())) {
                trimmedEnd--
            }
            val length = trimmedEnd - startPos
            if (length < 512) continue

            // Respect declared /Length if valid and shorter/equal
            val declaredLen = Regex("""/Length\s+(\d+)\b""").find(dict)?.groupValues?.get(1)?.toIntOrNull()
            val sliceEnd = if (declaredLen != null && declaredLen in 512..length && startPos + declaredLen <= pdfBytes.size) {
                startPos + declaredLen
            } else {
                trimmedEnd
            }

            // Confirm JPEG magic bytes FF D8
            if ((pdfBytes[startPos].toInt() and 0xFF) == 0xFF && (pdfBytes[startPos + 1].toInt() and 0xFF) == 0xD8) {
                out.add(pdfBytes.copyOfRange(startPos, sliceEnd))
            }
        }
        return out
    }

    /**
     * Inflates FlateDecode streams inside the PDF and returns decoded Latin-1 text payloads.
     */
    fun extractContentStreams(pdfBytes: ByteArray, maxStreamBytes: Int = 2_000_000): List<String> {
        val raw = String(pdfBytes, Charsets.ISO_8859_1)
        val out = mutableListOf<String>()
        val objPattern = Regex("""(\d+\s+\d+\s+obj\b)(.*?)stream\r?\n""", setOf(RegexOption.DOT_MATCHES_ALL))
        val endStreamMarker = "endstream".toByteArray(Charsets.ISO_8859_1)

        for (match in objPattern.findAll(raw)) {
            val dict = match.groupValues[2]
            if (dict.contains("/Subtype") && dict.contains("/Image")) continue
            val startPos = match.range.last + 1
            val endPos = indexOfBytes(pdfBytes, endStreamMarker, startPos)
            if (endPos <= startPos) continue
            var trimmedEnd = endPos
            while (trimmedEnd > startPos && (pdfBytes[trimmedEnd - 1] == '\n'.code.toByte() || pdfBytes[trimmedEnd - 1] == '\r'.code.toByte())) {
                trimmedEnd--
            }
            val streamData = pdfBytes.copyOfRange(startPos, trimmedEnd)
            val decoded = if (dict.contains("/FlateDecode")) {
                inflateSafely(streamData, maxStreamBytes) ?: continue
            } else {
                streamData
            }
            if (decoded.isNotEmpty() && decoded.size <= maxStreamBytes) {
                out.add(String(decoded, Charsets.ISO_8859_1))
            }
        }
        return out
    }

    private fun extractEmbeddedAttachments(pdfBytes: ByteArray, raw: String): List<PdfEmbeddedAttachment> {
        val out = mutableListOf<PdfEmbeddedAttachment>()
        val rawLower = raw.lowercase()
        val hasCandidate = rawLower.contains(".musicxml") || rawLower.contains(".mxl") ||
            rawLower.contains(".xml") || rawLower.contains(".mid") || rawLower.contains("score-partwise")
        if (!hasCandidate) return out

        val objPattern = Regex("""(\d+\s+\d+\s+obj\b)(.*?)stream\r?\n""", setOf(RegexOption.DOT_MATCHES_ALL))
        val endStreamMarker = "endstream".toByteArray(Charsets.ISO_8859_1)
        for (match in objPattern.findAll(raw)) {
            val dict = match.groupValues[2]
            val startPos = match.range.last + 1
            val endPos = indexOfBytes(pdfBytes, endStreamMarker, startPos)
            if (endPos <= startPos) continue
            var trimmedEnd = endPos
            while (trimmedEnd > startPos && (pdfBytes[trimmedEnd - 1] == '\n'.code.toByte() || pdfBytes[trimmedEnd - 1] == '\r'.code.toByte())) {
                trimmedEnd--
            }
            val rawSlice = pdfBytes.copyOfRange(startPos, trimmedEnd)
            val payload = if (dict.contains("/FlateDecode")) inflateSafely(rawSlice, 5_000_000) ?: rawSlice else rawSlice
            if (payload.size < 16) continue

            val headStr = String(payload, 0, minOf(payload.size, 256), Charsets.UTF_8)
            when {
                headStr.contains("<score-partwise") || headStr.contains("<score-timewise") ||
                    (headStr.contains("<?xml") && String(payload, Charsets.UTF_8).contains("<score-partwise")) -> {
                    out.add(PdfEmbeddedAttachment("embedded.musicxml", "MUSIC_XML", payload))
                }
                payload.size >= 14 && payload[0] == 'M'.code.toByte() && payload[1] == 'T'.code.toByte() &&
                    payload[2] == 'h'.code.toByte() && payload[3] == 'd'.code.toByte() -> {
                    out.add(PdfEmbeddedAttachment("embedded.mid", "MIDI", payload))
                }
            }
        }
        return out
    }

    private fun countPages(raw: String): Int {
        // Prefer /Type /Pages ... /Count N
        val counts = Regex("""/Type\s*/Pages\b[^<>]*?<<[^<>]*?>>|/Count\s+(\d+)\b""")
            .findAll(raw)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1..500 }
            .toList()
        val maxDeclared = counts.maxOrNull() ?: 0
        val explicitPageObjs = Regex("""/Type\s*/Page\b(?!s)""").findAll(raw).count()
        return maxOf(maxDeclared, explicitPageObjs, 1)
    }

    private fun detectMusicFonts(raw: String): List<String> {
        val found = linkedSetOf<String>()
        val fontRegex = Regex("""/BaseFont\s*/([A-Za-z0-9_+.\-]+)""")
        for (m in fontRegex.findAll(raw)) {
            val name = m.groupValues[1]
            val lower = name.lowercase()
            if (MUSIC_FONT_KEYWORDS.any { lower.contains(it) }) {
                found.add(name.substringAfter('+'))
            }
        }
        return found.toList()
    }

    private fun inflateSafely(data: ByteArray, maxOutput: Int): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(data)
            val baos = ByteArrayOutputStream(minOf(data.size * 3, maxOutput))
            val buf = ByteArray(8192)
            while (!inflater.finished() && baos.size() < maxOutput) {
                val count = inflater.inflate(buf)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    baos.write(buf, 0, count)
                }
            }
            baos.toByteArray()
        } catch (_: Throwable) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int): Int {
        outer@ for (i in fromIndex..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
