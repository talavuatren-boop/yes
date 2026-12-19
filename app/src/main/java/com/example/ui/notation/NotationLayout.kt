package com.example.ui.notation

import com.example.music.model.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class BeatXAnchor(
    val beatInMeasure: Double,
    val x: Float
)

data class NoteLayout(
    val note: ScoreNote,
    val x: Float,
    val y: Float,
    val stemUp: Boolean,
    val measureIndex: Int,
    val pageIndex: Int
)

data class PedalMarkLayout(
    val pedalType: PedalType,
    val x: Float,
    val endX: Float?,
    val beatGlobal: Double,
    val isDown: Boolean
)

data class MeasureLayout(
    val measureIndex: Int,
    val measureNumber: Int,
    val pageIndex: Int,
    val systemIndex: Int,
    val leftX: Float,
    val rightX: Float,
    val contentStartX: Float,
    val trebleTopY: Float,
    val bassTopY: Float,
    val systemTopY: Float,
    val systemBottomY: Float,
    val showClefAndKey: Boolean,
    val showTimeSignature: Boolean,
    val keySignature: KeySignature,
    val timeSignature: TimeSignature,
    val startBeatGlobal: Double,
    val durationBeats: Double,
    val anchors: List<BeatXAnchor>,
    val noteLayouts: List<NoteLayout>,
    val pedalMarks: List<PedalMarkLayout> = emptyList(),
    val repeatStart: Boolean = false,
    val repeatEnd: Boolean = false,
    val repeatTimes: Int = 2,
    val endingNumbers: List<Int> = emptyList(),
    val endingStop: Boolean = false,
    val navigationMarker: String? = null,
    val activeTrebleClef: Clef = Clef.TREBLE,
    val activeBassClef: Clef = Clef.BASS,
    val showTrebleClefChange: Boolean = false,
    val showBassClefChange: Boolean = false
) {
    fun xForBeatInMeasure(beatInMeasure: Double): Float {
        if (anchors.isEmpty()) return contentStartX
        val clamped = beatInMeasure.coerceIn(0.0, durationBeats)
        if (clamped <= anchors.first().beatInMeasure) {
            val first = anchors.first()
            val t = if (first.beatInMeasure > 0.0) (clamped / first.beatInMeasure).toFloat() else 1f
            return contentStartX + (first.x - contentStartX) * t
        }
        for (i in 0 until anchors.size - 1) {
            val a = anchors[i]
            val b = anchors[i + 1]
            if (clamped <= b.beatInMeasure) {
                val span = (b.beatInMeasure - a.beatInMeasure).coerceAtLeast(1e-5)
                val t = ((clamped - a.beatInMeasure) / span).toFloat()
                return a.x + (b.x - a.x) * t
            }
        }
        val last = anchors.last()
        val remSpan = (durationBeats - last.beatInMeasure).coerceAtLeast(1e-5)
        val t = ((clamped - last.beatInMeasure) / remSpan).toFloat().coerceIn(0f, 1f)
        return last.x + ((rightX - 8f) - last.x) * t
    }
}

data class PageLayout(
    val pageIndex: Int,
    val width: Float,
    val height: Float,
    val showHeader: Boolean,
    val measures: List<MeasureLayout>
)

data class ScorePagePlan(
    val pages: List<PageLayout>,
    val allMeasures: List<MeasureLayout>,
    val staffStep: Float = NotationLayoutEngine.STAFF_STEP,
    val segments: List<PlaybackSegment> = emptyList()
) {
    fun cursorPositionAtBeat(globalBeat: Double): CursorLocation? {
        if (allMeasures.isEmpty()) return null
        val activeSeg = segments.lastOrNull { it.startBeatGlobal <= globalBeat + 1e-6 }
        val m = if (activeSeg != null) {
            allMeasures.getOrNull(activeSeg.writtenMeasureIndex)
                ?: allMeasures.lastOrNull { it.startBeatGlobal <= globalBeat + 1e-6 }
                ?: allMeasures.first()
        } else {
            allMeasures.lastOrNull { it.startBeatGlobal <= globalBeat + 1e-6 } ?: allMeasures.first()
        }
        val segStart = activeSeg?.startBeatGlobal ?: m.startBeatGlobal
        val segDur = activeSeg?.durationBeats ?: m.durationBeats
        val localBeat = (globalBeat - segStart).coerceIn(0.0, segDur)
        val x = m.xForBeatInMeasure(localBeat)
        return CursorLocation(
            pageIndex = m.pageIndex,
            measureIndex = m.measureIndex,
            x = x,
            topY = m.trebleTopY - 16f,
            bottomY = m.bassTopY + NotationLayoutEngine.STAFF_HEIGHT + 16f
        )
    }
}

data class CursorLocation(
    val pageIndex: Int,
    val measureIndex: Int,
    val x: Float,
    val topY: Float,
    val bottomY: Float
)

object NotationLayoutEngine {
    const val PAGE_WIDTH = 960f
    const val PAGE_HEIGHT = 1280f
    const val MARGIN_X = 52f
    const val STAFF_STEP = 4.2f             // Engraved half-space (1 space = 8.4f)
    const val STAFF_HEIGHT = STAFF_STEP * 8f // 5 lines = 4 spaces = 33.6f (1 SMuFL em)
    const val GRAND_GAP = 50f               // Space between Treble bottom & Bass top
    const val SYSTEM_HEIGHT = STAFF_HEIGHT * 2f + GRAND_GAP // 117.2f

    fun staffYForDiatonic(diatonicIndex: Int, clef: Clef, staffTopY: Float): Float {
        val topLineDiatonic = when (clef) {
            Clef.TREBLE -> 38
            Clef.BASS -> 26
            Clef.ALTO -> 32
            Clef.TENOR -> 30
        }
        val stepsDown = topLineDiatonic - diatonicIndex
        return staffTopY + stepsDown * STAFF_STEP
    }

    fun layout(score: ScoreDocument, measuresPerSystem: Int = 4): ScorePagePlan {
        val timelines = score.measureTimelines
        val systemsPerPageFirst = 5
        val systemsPerPageNext = 6

        val usableWidth = PAGE_WIDTH - MARGIN_X * 2f
        val measureGroups = score.measures.chunked(measuresPerSystem.coerceIn(1, 5))

        val pages = mutableListOf<PageLayout>()
        val allMeasures = mutableListOf<MeasureLayout>()

        var groupIdx = 0
        var pageIdx = 0
        var globalMeasureIdx = 0
        var runningTrebleClef = Clef.TREBLE
        var runningBassClef = Clef.BASS

        while (groupIdx < measureGroups.size) {
            val isFirstPage = pageIdx == 0
            val maxSys = if (isFirstPage) systemsPerPageFirst else systemsPerPageNext
            var currentTopY = if (isFirstPage) 202f else 84f
            val systemStride = SYSTEM_HEIGHT + if (isFirstPage) 78f else 72f
            val pageMeasures = mutableListOf<MeasureLayout>()

            var sysOnPage = 0
            while (groupIdx < measureGroups.size && sysOnPage < maxSys) {
                val group = measureGroups[groupIdx]
                val trebleTop = currentTopY
                val bassTop = trebleTop + STAFF_HEIGHT + GRAND_GAP
                val sysBottom = bassTop + STAFF_HEIGHT

                var previewTrebleClef = runningTrebleClef
                var previewBassClef = runningBassClef
                val prefixes = group.mapIndexed { posInSys, m ->
                    val prevT = previewTrebleClef
                    val prevB = previewBassClef
                    m.clefChanges[1]?.let { previewTrebleClef = it }
                    m.clefChanges[2]?.let { previewBassClef = it }
                    val midClefChange = posInSys > 0 && ((m.clefChanges[1] != null && m.clefChanges[1] != prevT) || (m.clefChanges[2] != null && m.clefChanges[2] != prevB))
                    val showClef = posInSys == 0
                    val key = timelines.getOrNull(globalMeasureIdx + posInSys)?.keySignature ?: score.keySignature
                    val showKey = showClef || m.keySignature != null
                    val showTime = (globalMeasureIdx + posInSys == 0) || m.timeSignature != null
                    val hasDownbeatGrace = m.notes.any { it.isGrace && it.startBeatInMeasure < 0.1 }
                    var p = 10f
                    if (showClef) p += 30f else if (midClefChange) p += 22f
                    if (showKey && key.fifths != 0) p += (abs(key.fifths).coerceAtMost(7) * 8.2f + 6f)
                    if (showTime) p += 22f
                    if (m.repeatStart) p += 10f
                    if (hasDownbeatGrace) p += 10f
                    p
                }

                val weights = group.map { m ->
                    val distinctBeats = m.notes.map { (it.startBeatInMeasure * 48.0).roundToInt() }.distinct().size
                    max(4, distinctBeats).toFloat()
                }
                val totalPrefix = prefixes.sum()
                val remainingWidth = (usableWidth - totalPrefix).coerceAtLeast(100f)
                val totalWeight = weights.sum().coerceAtLeast(1f)

                var cursorX = MARGIN_X
                group.forEachIndexed { posInSys, m ->
                    val mIdx = globalMeasureIdx + posInSys
                    val prevTrebleClef = runningTrebleClef
                    val prevBassClef = runningBassClef
                    m.clefChanges[1]?.let { runningTrebleClef = it }
                    m.clefChanges[2]?.let { runningBassClef = it }
                    val trebleClefChanged = mIdx > 0 && m.clefChanges[1] != null && m.clefChanges[1] != prevTrebleClef
                    val bassClefChanged = mIdx > 0 && m.clefChanges[2] != null && m.clefChanges[2] != prevBassClef
                    val tl = timelines.getOrNull(mIdx)
                    val activeKey = tl?.keySignature ?: score.keySignature
                    val activeTime = tl?.timeSignature ?: score.timeSignature
                    val startGlobal = tl?.startBeatGlobal ?: 0.0
                    val durGlobal = tl?.durationBeats ?: activeTime.measureQuarterBeats

                    val mWidth = prefixes[posInSys] + remainingWidth * (weights[posInSys] / totalWeight)
                    val leftX = cursorX
                    val rightX = leftX + mWidth
                    val contentStartX = leftX + prefixes[posInSys]
                    val trailingPad = if (m.repeatEnd) 20f else 12f
                    val contentWidth = (rightX - contentStartX - trailingPad).coerceAtLeast(36f)

                    val sortedBeats = m.notes.map { it.startBeatInMeasure }.distinct().sorted()
                    val anchors = if (sortedBeats.isEmpty()) {
                        listOf(BeatXAnchor(0.0, contentStartX + contentWidth * 0.45f))
                    } else {
                        sortedBeats.mapIndexed { idx, b ->
                            val timeFrac = (b / durGlobal.coerceAtLeast(0.5)).toFloat().coerceIn(0f, 0.96f)
                            val slotFrac = idx.toFloat() / max(1, sortedBeats.size).toFloat()
                            val blended = timeFrac * 0.56f + slotFrac * 0.44f
                            BeatXAnchor(b, contentStartX + 6f + blended * contentWidth)
                        }
                    }

                    val anchorMap = anchors.associate { ((it.beatInMeasure * 48.0).roundToInt()) to it.x }
                    val noteLayouts = m.notes.map { note ->
                        val baseNx = anchorMap[(note.startBeatInMeasure * 48.0).roundToInt()]
                            ?: contentStartX + 6f
                        val nx = if (note.isGrace) (baseNx - 10.5f).coerceAtLeast(leftX + 10f) else baseNx
                        val clef = when {
                            note.hand == Hand.RIGHT -> note.clef ?: runningTrebleClef
                            else -> note.clef ?: runningBassClef
                        }
                        val staffTop = if (note.hand == Hand.RIGHT) trebleTop else bassTop
                        val ny = if (note.isRest || note.pitch == null) {
                            staffTop + STAFF_HEIGHT / 2f
                        } else {
                            staffYForDiatonic(note.pitch.diatonicIndex, clef, staffTop)
                        }
                        val midLineDiatonic = when (clef) {
                            Clef.TREBLE -> 34
                            Clef.BASS -> 22
                            Clef.ALTO -> 28
                            Clef.TENOR -> 26
                        }
                        val stemUp = if (note.pitch != null) note.pitch.diatonicIndex < midLineDiatonic else true
                        NoteLayout(
                            note = note,
                            x = nx,
                            y = ny,
                            stemUp = stemUp,
                            measureIndex = mIdx,
                            pageIndex = pageIdx
                        )
                    }

                    val tempMeasure = MeasureLayout(
                        measureIndex = mIdx,
                        measureNumber = m.number,
                        pageIndex = pageIdx,
                        systemIndex = groupIdx,
                        leftX = leftX,
                        rightX = rightX,
                        contentStartX = contentStartX,
                        trebleTopY = trebleTop,
                        bassTopY = bassTop,
                        systemTopY = trebleTop,
                        systemBottomY = sysBottom,
                        showClefAndKey = posInSys == 0,
                        showTimeSignature = (mIdx == 0) || m.timeSignature != null,
                        keySignature = activeKey,
                        timeSignature = activeTime,
                        startBeatGlobal = startGlobal,
                        durationBeats = durGlobal,
                        anchors = anchors,
                        noteLayouts = noteLayouts,
                        repeatStart = m.repeatStart,
                        repeatEnd = m.repeatEnd,
                        repeatTimes = m.repeatTimes,
                        endingNumbers = m.endingNumbers,
                        endingStop = m.endingStop,
                        navigationMarker = m.navigationMarker,
                        activeTrebleClef = runningTrebleClef,
                        activeBassClef = runningBassClef,
                        showTrebleClefChange = posInSys > 0 && trebleClefChanged,
                        showBassClefChange = posInSys > 0 && bassClefChanged
                    )

                    val mPedalMarks = score.pedalEvents
                        .filter { it.beatGlobal >= startGlobal - 0.02 && it.beatGlobal < startGlobal + durGlobal - 0.01 }
                        .map { ped ->
                            val localBeat = (ped.beatGlobal - startGlobal).coerceIn(0.0, durGlobal)
                            val px = tempMeasure.xForBeatInMeasure(localBeat)
                            val endX = if (ped.isDown) {
                                val nextStop = score.pedalEvents.firstOrNull {
                                    it.pedalType == ped.pedalType && !it.isDown && it.beatGlobal > ped.beatGlobal + 0.015
                                }
                                if (nextStop != null && nextStop.beatGlobal <= startGlobal + durGlobal + 0.02) {
                                    tempMeasure.xForBeatInMeasure((nextStop.beatGlobal - startGlobal).coerceIn(0.0, durGlobal))
                                } else {
                                    rightX - 6f
                                }
                            } else null
                            PedalMarkLayout(
                                pedalType = ped.pedalType,
                                x = px,
                                endX = endX,
                                beatGlobal = ped.beatGlobal,
                                isDown = ped.isDown
                            )
                        }

                    val ml = tempMeasure.copy(pedalMarks = mPedalMarks)
                    pageMeasures.add(ml)
                    allMeasures.add(ml)
                    cursorX = rightX
                }

                globalMeasureIdx += group.size
                groupIdx++
                sysOnPage++
                currentTopY += systemStride
            }

            pages.add(
                PageLayout(
                    pageIndex = pageIdx,
                    width = PAGE_WIDTH,
                    height = PAGE_HEIGHT,
                    showHeader = isFirstPage,
                    measures = pageMeasures
                )
            )
            pageIdx++
        }

        return ScorePagePlan(
            pages = pages,
            allMeasures = allMeasures,
            staffStep = STAFF_STEP,
            segments = score.playbackSegments
        )
    }
}
