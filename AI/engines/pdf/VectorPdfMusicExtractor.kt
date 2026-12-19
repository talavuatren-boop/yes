package ai.engines.pdf

import ai.core.music_data.*
import kotlin.math.abs

data class VectorStaffGroup(
    val pageIndex: Int,
    val lineYs: List<Double>, // 5 y-coordinates sorted top to bottom
    val xStart: Double,
    val xEnd: Double,
    val spacing: Double
)

data class VectorExtractionResult(
    val staves: List<VectorStaffGroup>,
    val barlineXs: List<Double>,
    val glyphHits: Int,
    val unmappedGlyphs: Int,
    val decodedUnicodeChars: Int,
    val score: CanonicalScore?,
    val diagnostics: List<String>
)

/**
 * Pure-JVM Vector PDF Music Structure Extractor for MuseScore/SMuFL/Bravura PDFs.
 * Reads FlateDecode content streams, tracks CTM affine matrices (`q`, `Q`, `cm`),
 * extracts exact horizontal staff-line geometry and vertical barlines, and decodes
 * ToUnicode CMap character mappings where present.
 *
 * IMPORTANT: Never fabricates or guesses pitches when a PDF uses custom unmapped glyph IDs.
 * When geometric staff extraction succeeds without complete SMuFL notehead CMap coverage,
 * returns `score = null` with honest diagnostics so PdfTranscriptionEngine falls back to
 * rasterized OMR (Android PdfRenderer / CoreOmrEngine / external omr-backend).
 */
object VectorPdfMusicExtractor {

    private data class Matrix(val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double) {
        fun transform(x: Double, y: Double): Pair<Double, Double> = (a * x + c * y + e) to (b * x + d * y + f)
        fun multiply(m: Matrix): Matrix = Matrix(
            a = a * m.a + b * m.c,
            b = a * m.b + b * m.d,
            c = c * m.a + d * m.c,
            d = c * m.b + d * m.d,
            e = e * m.a + f * m.c + m.e,
            f = e * m.b + f * m.d + m.f
        )
        companion object {
            val IDENTITY = Matrix(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        }
    }

    private data class LineSeg(val x0: Double, val y0: Double, val x1: Double, val y1: Double)

    fun extract(pdfBytes: ByteArray, structure: PdfStructureReport): VectorExtractionResult {
        val streams = PdfStructureAnalyzer.extractContentStreams(pdfBytes)
        val diagnostics = mutableListOf<String>()
        if (streams.isEmpty()) {
            return VectorExtractionResult(
                staves = emptyList(), barlineXs = emptyList(),
                glyphHits = 0, unmappedGlyphs = 0, decodedUnicodeChars = 0,
                score = null, diagnostics = listOf("No decodable vector content streams found.")
            )
        }

        // Parse ToUnicode CMaps present in the PDF streams
        val toUnicodeMap = HashMap<Int, Char>()
        for (s in streams) {
            if (s.contains("beginbfchar") || s.contains("beginbfrange")) {
                parseToUnicodeCMap(s, toUnicodeMap)
            }
        }

        val allStaves = mutableListOf<VectorStaffGroup>()
        val allBarlines = mutableListOf<Double>()
        var glyphHits = 0
        var unmappedGlyphs = 0
        var pageIdx = 0

        val numToken = Regex("""-?\d+(?:\.\d+)?""")
        for (stream in streams) {
            // Only examine graphical content streams (skip CMap/font metadata streams)
            if (!stream.contains(" l\n") && !stream.contains(" l ") && !stream.contains(" re\n") && !stream.contains("Tj") && !stream.contains("TJ")) {
                continue
            }
            if (stream.contains("beginbfchar") || stream.contains("begincmap")) continue

            val stack = ArrayDeque<Matrix>()
            var ctm = Matrix.IDENTITY
            val segments = mutableListOf<LineSeg>()
            var curX = 0.0
            var curY = 0.0

            val lines = stream.lineSequence()
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                when {
                    line == "q" -> stack.addLast(ctm)
                    line == "Q" -> ctm = if (stack.isNotEmpty()) stack.removeLast() else Matrix.IDENTITY
                    line.endsWith(" cm") -> {
                        val nums = numToken.findAll(line).map { it.value.toDouble() }.toList()
                        if (nums.size >= 6) {
                            ctm = Matrix(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5]).multiply(ctm)
                        }
                    }
                    line.endsWith(" m") -> {
                        val nums = numToken.findAll(line).map { it.value.toDouble() }.toList()
                        if (nums.size >= 2) {
                            val (tx, ty) = ctm.transform(nums[nums.size - 2], nums[nums.size - 1])
                            curX = tx; curY = ty
                        }
                    }
                    line.endsWith(" l") -> {
                        val nums = numToken.findAll(line).map { it.value.toDouble() }.toList()
                        if (nums.size >= 2) {
                            val (tx, ty) = ctm.transform(nums[nums.size - 2], nums[nums.size - 1])
                            segments.add(LineSeg(curX, curY, tx, ty))
                            curX = tx; curY = ty
                        }
                    }
                    line.endsWith(" re") -> {
                        val nums = numToken.findAll(line).map { it.value.toDouble() }.toList()
                        if (nums.size >= 4) {
                            val rx = nums[nums.size - 4]
                            val ry = nums[nums.size - 3]
                            val rw = nums[nums.size - 2]
                            val rh = nums[nums.size - 1]
                            val (x0, y0) = ctm.transform(rx, ry)
                            val (x1, y1) = ctm.transform(rx + rw, ry + rh)
                            val h = abs(y1 - y0)
                            val w = abs(x1 - x0)
                            if (w > 80.0 && h < 2.2) {
                                segments.add(LineSeg(minOf(x0, x1), (y0 + y1) * 0.5, maxOf(x0, x1), (y0 + y1) * 0.5))
                            } else if (h > 16.0 && w < 3.0) {
                                segments.add(LineSeg((x0 + x1) * 0.5, minOf(y0, y1), (x0 + x1) * 0.5, maxOf(y0, y1)))
                            }
                        }
                    }
                }
                if (line.contains("Tj") || line.contains("TJ")) {
                    val hexRegex = Regex("""<([0-9A-Fa-f]{2,4})>""")
                    for (hm in hexRegex.findAll(line)) {
                        val code = hm.groupValues[1].toInt(16)
                        if (toUnicodeMap.containsKey(code)) glyphHits++ else unmappedGlyphs++
                    }
                }
            }

            // Detect 5-line horizontal staves from extracted horizontal line segments
            val horiz = segments.filter { abs(it.y1 - it.y0) < 0.8 && abs(it.x1 - it.x0) > 100.0 }
            val verts = segments.filter { abs(it.x1 - it.x0) < 1.2 && abs(it.y1 - it.y0) > 15.0 }
            if (horiz.size >= 5) {
                val grouped = groupHorizontalStaves(horiz, pageIdx)
                allStaves.addAll(grouped)
                allBarlines.addAll(verts.map { (it.x0 + it.x1) * 0.5 })
                pageIdx++
            }
        }

        diagnostics.add(
            "Vector scan: fonts=${structure.musicFontsDetected.ifEmpty { listOf("none") }.joinToString(",")}, " +
                "staves=${allStaves.size}, barlineSegs=${allBarlines.size}, " +
                "toUnicodeEntries=${toUnicodeMap.size}, mappedGlyphs=$glyphHits, unmappedGlyphs=$unmappedGlyphs"
        )
        if (allStaves.isNotEmpty() && glyphHits == 0) {
            diagnostics.add("Vector PDF uses custom glyph indices without complete SMuFL ToUnicode mapping; raster OMR/backend recommended.")
        }

        // Honest rule: never fabricate note pitches from incomplete glyph CMaps.
        return VectorExtractionResult(
            staves = allStaves,
            barlineXs = allBarlines.distinct(),
            glyphHits = glyphHits,
            unmappedGlyphs = unmappedGlyphs,
            decodedUnicodeChars = toUnicodeMap.size,
            score = null,
            diagnostics = diagnostics
        )
    }

    private fun groupHorizontalStaves(horiz: List<LineSeg>, pageIndex: Int): List<VectorStaffGroup> {
        // Merge duplicate segments on the same Y coordinate
        val byY = horiz.sortedBy { it.y0 }
        val mergedLines = mutableListOf<Triple<Double, Double, Double>>() // (y, xStart, xEnd)
        for (seg in byY) {
            val y = (seg.y0 + seg.y1) * 0.5
            val x0 = minOf(seg.x0, seg.x1)
            val x1 = maxOf(seg.x0, seg.x1)
            val prev = mergedLines.lastOrNull()
            if (prev != null && abs(prev.first - y) < 1.2) {
                mergedLines[mergedLines.lastIndex] = Triple(
                    (prev.first + y) * 0.5,
                    minOf(prev.second, x0),
                    maxOf(prev.third, x1)
                )
            } else {
                mergedLines.add(Triple(y, x0, x1))
            }
        }

        val staves = mutableListOf<VectorStaffGroup>()
        var i = 0
        while (i + 4 < mergedLines.size) {
            val d1 = mergedLines[i + 1].first - mergedLines[i].first
            val d2 = mergedLines[i + 2].first - mergedLines[i + 1].first
            val d3 = mergedLines[i + 3].first - mergedLines[i + 2].first
            val d4 = mergedLines[i + 4].first - mergedLines[i + 3].first
            val avg = (d1 + d2 + d3 + d4) * 0.25
            val uniform = avg in 2.5..25.0 &&
                abs(d1 - avg) < avg * 0.22 &&
                abs(d2 - avg) < avg * 0.22 &&
                abs(d3 - avg) < avg * 0.22 &&
                abs(d4 - avg) < avg * 0.22
            if (uniform) {
                val group = mergedLines.subList(i, i + 5)
                staves.add(
                    VectorStaffGroup(
                        pageIndex = pageIndex,
                        lineYs = group.map { it.first },
                        xStart = group.minOf { it.second },
                        xEnd = group.maxOf { it.third },
                        spacing = avg
                    )
                )
                i += 5
            } else {
                i++
            }
        }
        return staves
    }

    private fun parseToUnicodeCMap(cmap: String, out: MutableMap<Int, Char>) {
        val bfCharRegex = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>""")
        var inBfChar = false
        var inBfRange = false
        for (raw in cmap.lineSequence()) {
            val line = raw.trim()
            when {
                line.contains("beginbfchar") -> inBfChar = true
                line.contains("endbfchar") -> inBfChar = false
                line.contains("beginbfrange") -> inBfRange = true
                line.contains("endbfrange") -> inBfRange = false
                inBfChar -> {
                    val m = bfCharRegex.find(line) ?: continue
                    val src = m.groupValues[1].toIntOrNull(16) ?: continue
                    val dst = m.groupValues[2].take(4).toIntOrNull(16) ?: continue
                    out[src] = dst.toChar()
                }
                inBfRange -> {
                    val tokens = Regex("""<([0-9A-Fa-f]+)>""").findAll(line).map { it.groupValues[1] }.toList()
                    if (tokens.size >= 3) {
                        val s = tokens[0].toIntOrNull(16) ?: continue
                        val e = tokens[1].toIntOrNull(16) ?: continue
                        val d = tokens[2].take(4).toIntOrNull(16) ?: continue
                        for (offset in 0..(e - s).coerceAtMost(256)) {
                            out[s + offset] = (d + offset).toChar()
                        }
                    }
                }
            }
        }
    }
}
