package ai.engines.omr

import ai.preprocessing.BinaryImage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class DetectedStaff(
    val linesY: IntArray, // length = 5, top -> bottom
    val xStart: Int,
    val xEnd: Int,
    val spacing: Double
) {
    val topY: Int get() = linesY[0]
    val bottomY: Int get() = linesY[4]
    val width: Int get() = (xEnd - xStart).coerceAtLeast(1)

    /**
     * Returns diatonic half-steps upward from the bottom staff line (line 4 = 0, space 3..4 = 1, ..., line 0 = 8).
     */
    fun staffStepForY(y: Double): Int = ((bottomY - y) / (spacing * 0.5)).roundToInt()

    fun yForStaffStep(step: Int): Double = bottomY - step * (spacing * 0.5)
}

data class DetectedSystem(
    val index: Int,
    val trebleStaff: DetectedStaff,
    val bassStaff: DetectedStaff?, // null for single-staff systems
    val pageIndex: Int
) {
    val xStart: Int get() = trebleStaff.xStart
    val xEnd: Int get() = trebleStaff.xEnd
    val topY: Int get() = trebleStaff.topY
    val bottomY: Int get() = bassStaff?.bottomY ?: trebleStaff.bottomY
}

/**
 * Independent 5-line staff tracker and grand-staff system segmenter.
 * Uses arithmetic-progression consistency to reject stray horizontal text/beams
 * and requires vertical barline/brace bridging before pairing two staves into a grand staff.
 */
object StaffAndSystemDetector {

    fun detectSystems(binary: BinaryImage, pageIndex: Int = 0): List<DetectedSystem> {
        val staves = detectStaves(binary)
        if (staves.isEmpty()) return emptyList()
        return pairGrandStaves(binary, staves, pageIndex)
    }

    fun detectStaves(binary: BinaryImage): List<DetectedStaff> {
        val w = binary.width
        val h = binary.height
        if (w < 80 || h < 60) return emptyList()

        // Horizontal ink projection
        val rowCounts = IntArray(h)
        for (y in 0 until h) {
            val off = y * w
            var c = 0
            for (x in 0 until w) if (binary.ink[off + x]) c++
            rowCounts[y] = c
        }

        // Candidate staff-line rows: rows carrying >= 35% of page width in dark ink
        val minLineInk = (w * 0.34).toInt().coerceAtLeast(30)
        val rawRuns = mutableListOf<Pair<Int, Int>>() // (startY, endY)
        var y = 0
        while (y < h) {
            if (rowCounts[y] >= minLineInk) {
                val start = y
                while (y + 1 < h && rowCounts[y + 1] >= minLineInk) y++
                rawRuns.add(start to y)
            }
            y++
        }
        if (rawRuns.size < 5) return emptyList()

        // Merge thick anti-aliased line bands (thickness <= 6px) into center Y coordinates
        val lineCenters = rawRuns.mapNotNull { (s, e) ->
            if (e - s > max(6, h / 120)) null else ((s + e) * 0.5).roundToInt()
        }
        if (lineCenters.size < 5) return emptyList()

        // Estimate dominant staff-line spacing from consecutive gaps
        val gaps = ArrayList<Int>()
        for (i in 0 until lineCenters.lastIndex) {
            val g = lineCenters[i + 1] - lineCenters[i]
            if (g in 4..max(60, h / 16)) gaps.add(g)
        }
        if (gaps.isEmpty()) return emptyList()
        val sortedGaps = gaps.sorted()
        val estSpacing = estimateModalSpacing(sortedGaps) ?: return emptyList()
        val tol = max(2.2, estSpacing * 0.24)

        val used = BooleanArray(lineCenters.size)
        val staves = mutableListOf<DetectedStaff>()
        var i = 0
        while (i <= lineCenters.size - 5) {
            if (used[i]) { i++; continue }
            val picked = IntArray(5)
            picked[0] = lineCenters[i]
            var found = true
            var lastIdx = i
            for (k in 1..4) {
                val targetY = picked[0] + k * estSpacing
                var bestIdx = -1
                var bestErr = Double.MAX_VALUE
                for (j in lastIdx + 1 until lineCenters.size) {
                    if (used[j]) continue
                    val err = abs(lineCenters[j] - targetY)
                    if (err <= tol && err < bestErr) {
                        bestErr = err
                        bestIdx = j
                    }
                    if (lineCenters[j] > targetY + tol) break
                }
                if (bestIdx < 0) { found = false; break }
                picked[k] = lineCenters[bestIdx]
                lastIdx = bestIdx
            }
            if (found) {
                val spacing = (picked[4] - picked[0]) / 4.0
                val (xs, xe) = findHorizontalSpan(binary, picked)
                if (xe - xs >= (w * 0.30).toInt()) {
                    staves.add(DetectedStaff(picked, xs, xe, spacing))
                    // Mark consumed line indices
                    for (idx in lineCenters.indices) {
                        if (lineCenters[idx] in picked[0]..picked[4] && abs(picked.minOf { abs(it - lineCenters[idx]) }) <= 2) {
                            used[idx] = true
                        }
                    }
                    i = lastIdx + 1
                    continue
                }
            }
            i++
        }
        return staves.sortedBy { it.topY }
    }

    private fun estimateModalSpacing(sortedGaps: List<Int>): Double? {
        if (sortedGaps.isEmpty()) return null
        var bestVal = sortedGaps[0]
        var bestCount = 0
        for (g in sortedGaps) {
            val c = sortedGaps.count { abs(it - g) <= max(2, g / 6) }
            if (c > bestCount) {
                bestCount = c
                bestVal = g
            }
        }
        val cluster = sortedGaps.filter { abs(it - bestVal) <= max(2, bestVal / 6) }
        return if (cluster.size >= 4) cluster.average() else sortedGaps[sortedGaps.size / 2].toDouble()
    }

    private fun findHorizontalSpan(binary: BinaryImage, linesY: IntArray): Pair<Int, Int> {
        val w = binary.width
        var xStart = 0
        while (xStart < w) {
            val hits = linesY.count { y -> (-1..1).any { dy -> binary.isInk(xStart, y + dy) } }
            if (hits >= 3) break
            xStart++
        }
        var xEnd = w - 1
        while (xEnd > xStart) {
            val hits = linesY.count { y -> (-1..1).any { dy -> binary.isInk(xEnd, y + dy) } }
            if (hits >= 3) break
            xEnd--
        }
        return xStart to xEnd
    }

    private fun pairGrandStaves(binary: BinaryImage, staves: List<DetectedStaff>, pageIndex: Int): List<DetectedSystem> {
        val systems = mutableListOf<DetectedSystem>()
        var i = 0
        while (i < staves.size) {
            val top = staves[i]
            if (i + 1 < staves.size) {
                val bot = staves[i + 1]
                val gap = bot.topY - top.bottomY
                val similarSpacing = abs(top.spacing - bot.spacing) <= max(2.5, top.spacing * 0.25)
                val reasonableGap = gap in (top.spacing * 1.5).toInt()..(top.spacing * 16.0).toInt()
                val alignedX = abs(top.xStart - bot.xStart) <= max(40, (top.width * 0.08).toInt())
                // Require genuine vertical barline/brace connection between staves so stacked single-staff melodies stay separate.
                val hasBridge = hasVerticalBridge(binary, top.bottomY, bot.topY, top.xStart, top.xEnd, top.spacing)
                if (similarSpacing && reasonableGap && alignedX && hasBridge) {
                    systems.add(DetectedSystem(systems.size, top, bot, pageIndex))
                    i += 2
                    continue
                }
            }
            systems.add(DetectedSystem(systems.size, top, null, pageIndex))
            i++
        }
        return systems
    }

    private fun hasVerticalBridge(
        binary: BinaryImage,
        yTop: Int,
        yBot: Int,
        xStart: Int,
        xEnd: Int,
        spacing: Double
    ): Boolean {
        val spanH = (yBot - yTop).coerceAtLeast(1)
        val probeXs = listOf(xStart, xStart + 1, xStart + 2, xEnd, xEnd - 1, xEnd - 2, xStart - (spacing * 0.6).roundToInt())
        for (px in probeXs) {
            if (px !in 0 until binary.width) continue
            var hits = 0
            for (y in yTop..yBot) {
                if ((-1..1).any { dx -> binary.isInk(px + dx, y) }) hits++
            }
            if (hits >= spanH * 0.65) return true
        }
        // Check interior left-most system barline near header end
        val scanLimit = (xEnd - (spacing * 2).roundToInt()).coerceAtLeast(xStart)
        var x = xStart
        while (x <= scanLimit) {
            var hits = 0
            for (y in yTop..yBot) {
                if (binary.isInk(x, y)) hits++
            }
            if (hits >= spanH * 0.85) return true
            x += 2
        }
        return false
    }

    /**
     * Produces a staff-erased copy removing ONLY pure horizontal staff-line segments
     * while preserving noteheads, stems, beams, accidentals, and ledger lines passing through them.
     */
    fun eraseStaffLines(binary: BinaryImage, staves: List<DetectedStaff>): BinaryImage {
        val out = binary.ink.copyOf()
        val w = binary.width
        val h = binary.height
        for (staff in staves) {
            val maxRunThick = (staff.spacing * 0.34).roundToInt().coerceIn(2, 5)
            for (lineY in staff.linesY) {
                for (x in staff.xStart..staff.xEnd) {
                    if (!binary.isInk(x, lineY)) continue
                    var top = lineY
                    while (top - 1 >= 0 && binary.isInk(x, top - 1) && lineY - top < maxRunThick + 2) top--
                    var bot = lineY
                    while (bot + 1 < h && binary.isInk(x, bot + 1) && bot - lineY < maxRunThick + 2) bot++
                    val runLen = bot - top + 1
                    if (runLen <= maxRunThick) {
                        for (ry in top..bot) out[ry * w + x] = false
                    }
                }
            }
        }
        return BinaryImage(w, h, out)
    }
}
