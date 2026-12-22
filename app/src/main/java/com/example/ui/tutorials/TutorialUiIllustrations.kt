package com.example.ui.tutorials

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StudioTheme

/**
 * Crisp schematic UI illustrations depicting the real layout of each PIANO STUDIO screen
 * (avoids fabricated screenshots while visually showing beginners where controls live).
 */
@Composable
fun TutorialUiIllustration(
    type: TutorialIllustrationType,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val cardBg = if (c.isLight) Color(0xFFF3F0E8) else Color(0xFF141722)
    val surfaceLine = c.border
    val inkSoft = c.textMuted.copy(alpha = 0.55f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(118.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(
                    listOf(cardBg, accent.copy(alpha = 0.14f))
                )
            )
            .border(0.8.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val pad = 12.dp.toPx()

            when (type) {
                TutorialIllustrationType.STUDIO_KEYS -> {
                    // 5-role bar at top
                    val barW = (w - pad * 2f)
                    val pillW = (barW - 16f) / 5f
                    val roleCols = listOf(Color(0xFFC98A2B), Color(0xFF2E7DE9), Color(0xFF1F9D6B), Color(0xFFD94A58), Color(0xFF7B57D1))
                    roleCols.forEachIndexed { i, col ->
                        drawRoundRect(
                            color = if (i == 0) col else col.copy(alpha = 0.35f),
                            topLeft = Offset(pad + i * (pillW + 4f), pad),
                            size = Size(pillW, 13.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )
                    }
                    // Bright ivory piano keys at bottom
                    val kbY = h * 0.42f
                    val kbH = h - kbY - 8.dp.toPx()
                    val numW = 14
                    val kw = barW / numW
                    for (i in 0 until numW) {
                        val pressed = i == 4 || i == 6 || i == 8
                        drawRoundRect(
                            color = if (pressed) accent.copy(alpha = 0.85f) else Color(0xFFFDFCF9),
                            topLeft = Offset(pad + i * kw + 1f, kbY),
                            size = Size(kw - 2f, kbH),
                            cornerRadius = CornerRadius(2.dp.toPx())
                        )
                        if (i in listOf(0, 2, 4, 5, 7, 9, 11)) {
                            drawCircle(
                                color = if (i == 0) accent else accent.copy(alpha = 0.55f),
                                radius = if (i == 0) 3.dp.toPx() else 2.dp.toPx(),
                                center = Offset(pad + i * kw + kw * 0.5f, kbY + kbH - 8.dp.toPx())
                            )
                        }
                    }
                    // Graphite black keys
                    for (i in 0 until numW - 1) {
                        if (i % 7 !in listOf(2, 6)) {
                            drawRoundRect(
                                color = Color(0xFF333947),
                                topLeft = Offset(pad + (i + 1) * kw - kw * 0.3f, kbY),
                                size = Size(kw * 0.6f, kbH * 0.56f),
                                cornerRadius = CornerRadius(2.dp.toPx())
                            )
                        }
                    }
                    // Felt rail accent
                    drawRect(color = Color(0xFF9E2B3B), topLeft = Offset(pad, kbY - 3.dp.toPx()), size = Size(barW, 3.dp.toPx()))
                }

                TutorialIllustrationType.SCORE_STUDIO, TutorialIllustrationType.LEARN_PIANO -> {
                    // Grand staff lines
                    val topStaffY = pad + 8.dp.toPx()
                    val gap = 5.5.dp.toPx()
                    for (line in 0..4) {
                        val y = topStaffY + line * gap
                        drawLine(inkSoft, Offset(pad, y), Offset(w - pad, y), strokeWidth = 1.2f)
                    }
                    if (type == TutorialIllustrationType.SCORE_STUDIO) {
                        val botStaffY = topStaffY + 38.dp.toPx()
                        for (line in 0..4) {
                            val y = botStaffY + line * gap
                            drawLine(inkSoft, Offset(pad, y), Offset(w - pad, y), strokeWidth = 1.2f)
                        }
                    }
                    // Noteheads + stems
                    val notes = listOf(0.20f to 2, 0.33f to 1, 0.46f to 3, 0.60f to 0, 0.74f to 2)
                    notes.forEachIndexed { idx, (fx, ln) ->
                        val cx = pad + (w - pad * 2f) * fx
                        val cy = topStaffY + ln * gap
                        drawCircle(color = if (idx == 2) accent else c.textPrimary, radius = 4.dp.toPx(), center = Offset(cx, cy))
                        drawLine(
                            color = if (idx == 2) accent else c.textPrimary,
                            start = Offset(cx + 3.5.dp.toPx(), cy),
                            end = Offset(cx + 3.5.dp.toPx(), cy - 18.dp.toPx()),
                            strokeWidth = 1.8f
                        )
                    }
                    // Bottom mini keyboard in Learn mode
                    if (type == TutorialIllustrationType.LEARN_PIANO) {
                        val kbY = h * 0.62f
                        val kbH = h - kbY - 8.dp.toPx()
                        val kw = (w - pad * 2f) / 12f
                        for (i in 0..11) {
                            drawRoundRect(
                                color = if (i == 5) accent else Color(0xFFFAF8F3),
                                topLeft = Offset(pad + i * kw + 1f, kbY),
                                size = Size(kw - 2f, kbH),
                                cornerRadius = CornerRadius(2.dp.toPx())
                            )
                        }
                    }
                }

                TutorialIllustrationType.WATERFALL_PLAYER, TutorialIllustrationType.VIRTUAL_HANDS -> {
                    // Falling note bars (RH gold / LH blue)
                    val bars = listOf(
                        Triple(0.16f, 0.14f, Color(0xFF6BA6FF)),
                        Triple(0.32f, 0.30f, Color(0xFF6BA6FF)),
                        Triple(0.56f, 0.10f, Color(0xFFDEC186)),
                        Triple(0.68f, 0.28f, Color(0xFFDEC186)),
                        Triple(0.80f, 0.18f, Color(0xFFDEC186))
                    )
                    val kbY = h * 0.68f
                    bars.forEach { (fx, fy, col) ->
                        drawRoundRect(
                            color = col,
                            topLeft = Offset(pad + (w - pad * 2f) * fx, pad + kbY * fy),
                            size = Size(14.dp.toPx(), 24.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )
                    }
                    // Keybed
                    val kw = (w - pad * 2f) / 12f
                    for (i in 0..11) {
                        drawRoundRect(
                            color = when (i) {
                                2, 4 -> Color(0xFF6BA6FF)
                                7, 9 -> Color(0xFFDEC186)
                                else -> Color(0xFFF9F7F2)
                            },
                            topLeft = Offset(pad + i * kw + 1f, kbY),
                            size = Size(kw - 2f, h - kbY - 8.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx())
                        )
                    }
                    if (type == TutorialIllustrationType.VIRTUAL_HANDS) {
                        // Subtle translucent hand ovals
                        drawCircle(color = accent.copy(alpha = 0.28f), radius = 16.dp.toPx(), center = Offset(w * 0.30f, kbY - 6.dp.toPx()))
                        drawCircle(color = accent.copy(alpha = 0.28f), radius = 16.dp.toPx(), center = Offset(w * 0.72f, kbY - 6.dp.toPx()))
                    }
                }

                TutorialIllustrationType.STUDIO_ARRANGE, TutorialIllustrationType.STUDIO_PIANO_ROLL -> {
                    val laneCols = listOf(Color(0xFFDEC186), Color(0xFF6BA6FF), Color(0xFF56D89B), Color(0xFFEF6C6C))
                    val laneH = 16.dp.toPx()
                    laneCols.forEachIndexed { r, col ->
                        val y = pad + 4.dp.toPx() + r * (laneH + 6.dp.toPx())
                        drawRoundRect(color = surfaceLine.copy(alpha = 0.35f), topLeft = Offset(pad, y), size = Size(44.dp.toPx(), laneH), cornerRadius = CornerRadius(3.dp.toPx()))
                        drawRoundRect(color = col.copy(alpha = 0.85f), topLeft = Offset(pad + 50.dp.toPx() + r * 14.dp.toPx(), y), size = Size((w - pad * 2f) * (0.28f + (r % 2) * 0.18f), laneH), cornerRadius = CornerRadius(4.dp.toPx()))
                    }
                    // Playhead line
                    drawLine(color = Color(0xFFDEC186), start = Offset(w * 0.45f, pad), end = Offset(w * 0.45f, h - pad), strokeWidth = 2.dp.toPx())
                }

                TutorialIllustrationType.STUDIO_MIXER -> {
                    val count = 6
                    val bw = (w - pad * 2f) / count
                    val heights = listOf(0.72f, 0.54f, 0.82f, 0.45f, 0.66f, 0.88f)
                    val cols = listOf(Color(0xFFDEC186), Color(0xFF6BA6FF), Color(0xFF56D89B), Color(0xFFEF6C6C), Color(0xFFA78BFF), accent)
                    heights.forEachIndexed { i, f ->
                        val x = pad + i * bw + bw * 0.28f
                        val trackH = h - pad * 2f
                        drawRoundRect(color = surfaceLine.copy(alpha = 0.4f), topLeft = Offset(x, pad), size = Size(8.dp.toPx(), trackH), cornerRadius = CornerRadius(4.dp.toPx()))
                        val fillH = trackH * f
                        drawRoundRect(color = cols[i], topLeft = Offset(x, pad + trackH - fillH), size = Size(8.dp.toPx(), fillH), cornerRadius = CornerRadius(4.dp.toPx()))
                        drawCircle(color = Color.White, radius = 5.dp.toPx(), center = Offset(x + 4.dp.toPx(), pad + trackH - fillH))
                    }
                }

                TutorialIllustrationType.STAGE_3D -> {
                    // Concert hall arch + grand piano silhouette + audience rows
                    drawArc(
                        color = accent.copy(alpha = 0.35f),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(w * 0.14f, 10.dp.toPx()),
                        size = Size(w * 0.72f, h * 0.9f),
                        style = Stroke(width = 3.dp.toPx())
                    )
                    // Piano body
                    drawRoundRect(color = c.textPrimary.copy(alpha = 0.82f), topLeft = Offset(w * 0.38f, h * 0.36f), size = Size(w * 0.24f, 22.dp.toPx()), cornerRadius = CornerRadius(6.dp.toPx()))
                    // Audience seat rows
                    for (row in 0..1) {
                        val ry = h * (0.68f + row * 0.14f)
                        for (col in 0..7) {
                            drawCircle(color = accent.copy(alpha = 0.45f + row * 0.15f), radius = 4.dp.toPx(), center = Offset(w * 0.18f + col * w * 0.09f, ry))
                        }
                    }
                }

                TutorialIllustrationType.MIDI_CONNECTION -> {
                    // Phone <-> USB cable <-> Piano icon blocks
                    drawRoundRect(color = c.surface, topLeft = Offset(pad + 8.dp.toPx(), h * 0.24f), size = Size(44.dp.toPx(), 54.dp.toPx()), cornerRadius = CornerRadius(8.dp.toPx()))
                    drawRoundRect(color = accent, topLeft = Offset(pad + 8.dp.toPx(), h * 0.24f), size = Size(44.dp.toPx(), 54.dp.toPx()), cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(width = 2.dp.toPx()))
                    drawLine(color = accent, start = Offset(pad + 56.dp.toPx(), h * 0.50f), end = Offset(w - pad - 88.dp.toPx(), h * 0.50f), strokeWidth = 3.dp.toPx())
                    val kbX = w - pad - 84.dp.toPx()
                    drawRoundRect(color = Color(0xFFFAF8F3), topLeft = Offset(kbX, h * 0.30f), size = Size(78.dp.toPx(), 42.dp.toPx()), cornerRadius = CornerRadius(6.dp.toPx()))
                    for (i in 1..4) {
                        val bx = kbX + i * 15.dp.toPx()
                        drawLine(Color(0xFF343B4A), Offset(bx, h * 0.30f), Offset(bx, h * 0.54f), strokeWidth = 4.dp.toPx())
                    }
                }

                else -> {
                    // Clean modular cards schematic (Home / AI Lab / Settings / Instruments / Import-Export)
                    val cols = 3
                    val cw = (w - pad * 2f - 12.dp.toPx()) / cols
                    for (i in 0 until cols) {
                        drawRoundRect(
                            color = if (i == 0) accent.copy(alpha = 0.28f) else c.surface.copy(alpha = 0.9f),
                            topLeft = Offset(pad + i * (cw + 6.dp.toPx()), pad + 4.dp.toPx()),
                            size = Size(cw, h - pad * 2f - 8.dp.toPx()),
                            cornerRadius = CornerRadius(8.dp.toPx())
                        )
                        drawRoundRect(
                            color = accent.copy(alpha = 0.65f),
                            topLeft = Offset(pad + i * (cw + 6.dp.toPx()) + 8.dp.toPx(), pad + 14.dp.toPx()),
                            size = Size(cw - 16.dp.toPx(), 8.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )
                        drawRoundRect(
                            color = inkSoft.copy(alpha = 0.35f),
                            topLeft = Offset(pad + i * (cw + 6.dp.toPx()) + 8.dp.toPx(), pad + 30.dp.toPx()),
                            size = Size((cw - 16.dp.toPx()) * 0.7f, 6.dp.toPx()),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )
                    }
                }
            }
        }
    }
}
