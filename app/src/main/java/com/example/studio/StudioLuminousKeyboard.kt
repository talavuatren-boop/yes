package com.example.studio

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.ui.piano.KeyRect
import com.example.ui.piano.PianoKeyboardGeometry

/**
 * Refined, bright & inviting multi-touch Studio Keyboard Canvas.
 * Default "Pearl Ivory" mode renders sunlit ivory keys, satin graphite black keys,
 * champagne-gold felt trim, and delicate role-colored scale dots (never flooding
 * the whole keybed with dark muddy highlights). Optional dark mode keeps rich warmth.
 */
@Composable
internal fun StudioLuminousKeyboard(
    keys: List<KeyRect>,
    pressedMidis: Set<Int>,
    litPadMidis: Set<Int>,
    scalePitchClasses: Set<Int>,
    rootPitchClass: Int,
    roleAccent: Color,
    lightStyle: Boolean,
    showScaleGuide: Boolean,
    showLabels: Boolean,
    onKeyDown: (Int) -> Unit,
    onKeyUp: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val baseTypeface = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull() ?: Typeface.MONOSPACE
    }
    val boldTypeface = remember(baseTypeface) { Typeface.create(baseTypeface, Typeface.BOLD) }
    val labelPaint = remember(boldTypeface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = boldTypeface
            textAlign = Paint.Align.CENTER
        }
    }
    val noteNames = remember { Array(128) { formatMidiNoteLabel(it) } }
    val whiteKeys = remember(keys) { keys.filter { !it.isBlack } }
    val blackKeys = remember(keys) { keys.filter { it.isBlack } }

    // Pre-computed harmonious brushes so multi-touch gliding never allocates per frame
    val housingBg = if (lightStyle) Color(0xFFE7E2D8) else Color(0xFF1F2430)
    val railBrush = remember(lightStyle) {
        if (lightStyle) {
            Brush.verticalGradient(listOf(Color(0xFFF6F2EA), Color(0xFFE6E0D3), Color(0xFFD5CCBC)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFF2B3242), Color(0xFF202634), Color(0xFF161B26)))
        }
    }
    val feltBrush = remember(roleAccent, lightStyle) {
        Brush.verticalGradient(
            listOf(
                Color(0xFF9E2B3B),
                if (lightStyle) Color(0xFF7D1F2D) else roleAccent.copy(alpha = 0.65f)
            )
        )
    }
    val whiteIdleBrush = remember(lightStyle) {
        if (lightStyle) {
            Brush.verticalGradient(listOf(Color(0xFFFAF8F3), Color(0xFFFFFFFF), Color(0xFFFDFCFA), Color(0xFFF2ECE0)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFFE8E4DC), Color(0xFFF7F4EE), Color(0xFFFBF9F5), Color(0xFFEBE6DC)))
        }
    }
    val whiteLitBrush = remember(roleAccent) {
        val softTop = lerpColor(roleAccent, Color.White, 0.36f)
        val brightMid = lerpColor(roleAccent, Color.White, 0.56f)
        val deepBot = lerpColor(roleAccent, Color(0xFF1E2230), 0.14f)
        Brush.verticalGradient(listOf(softTop, brightMid, lerpColor(roleAccent, Color.White, 0.25f), deepBot))
    }
    val whiteSeamColor = if (lightStyle) Color(0xFFCFC8BA) else Color(0xFF9EA5B5)
    val whiteLipIdle = if (lightStyle) Color(0xFFDED7C8) else Color(0xFFC5BFB3)
    val whiteLipLit = remember(roleAccent) { lerpColor(roleAccent, Color(0xFF1A1E28), 0.26f) }

    val blackBodyBrush = remember(lightStyle) {
        if (lightStyle) {
            Brush.verticalGradient(listOf(Color(0xFF3E4554), Color(0xFF282D38), Color(0xFF1F232C)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFF32394A), Color(0xFF1F2430), Color(0xFF141821)))
        }
    }
    val blackFaceBrush = remember(lightStyle) {
        if (lightStyle) {
            Brush.verticalGradient(listOf(Color(0xFF565E70), Color(0xFF3B4150), Color(0xFF474E5F)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFF444C60), Color(0xFF2B3140), Color(0xFF353C4E)))
        }
    }
    val blackLitBrush = remember(roleAccent) {
        Brush.verticalGradient(
            listOf(
                lerpColor(roleAccent, Color(0xFF141820), 0.25f),
                roleAccent,
                lerpColor(roleAccent, Color.White, 0.42f)
            )
        )
    }

    val topShadowBrush = remember(lightStyle) {
        Brush.verticalGradient(
            listOf(
                Color.Black.copy(alpha = if (lightStyle) 0.14f else 0.26f),
                Color.Black.copy(alpha = 0.03f),
                Color.Transparent
            )
        )
    }

    val cLabelArgb = remember(lightStyle) { Color(0xFF6B6559).toArgb() }
    val middleCArgb = remember(roleAccent) { lerpColor(roleAccent, Color(0xFF1D2230), 0.35f).toArgb() }
    val litLabelArgb = remember { Color(0xFF161A24).toArgb() }
    val mutedNoteArgb = remember { Color(0xFF9C9588).toArgb() }

    val pointerToMidi = remember { mutableMapOf<PointerId, Int>() }

    LaunchedEffect(keys) {
        if (pointerToMidi.isNotEmpty()) {
            val held = pointerToMidi.values.distinct()
            pointerToMidi.clear()
            held.forEach { onKeyUp(it) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val held = pointerToMidi.values.distinct()
            pointerToMidi.clear()
            held.forEach { onKeyUp(it) }
        }
    }

    Canvas(
        modifier = modifier
            .background(housingBg)
            .pointerInput(keys) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        for (change in event.changes) {
                            val pid = change.id
                            val oldMidi = pointerToMidi[pid]
                            if (change.pressed) {
                                val hit = PianoKeyboardGeometry.findKeyAtPosition(
                                    keys,
                                    change.position.x,
                                    change.position.y,
                                    size.width.toFloat(),
                                    size.height.toFloat()
                                )
                                if (hit != oldMidi) {
                                    if (oldMidi != null) {
                                        pointerToMidi.remove(pid)
                                        if (oldMidi !in pointerToMidi.values) onKeyUp(oldMidi)
                                    }
                                    if (hit != null) {
                                        val alreadyHeld = hit in pointerToMidi.values
                                        pointerToMidi[pid] = hit
                                        if (!alreadyHeld) onKeyDown(hit)
                                    }
                                }
                            } else if (oldMidi != null) {
                                pointerToMidi.remove(pid)
                                if (oldMidi !in pointerToMidi.values) onKeyUp(oldMidi)
                            }
                        }
                    }
                }
            }
    ) {
        val w = size.width
        val h = size.height
        if (w <= 24f || h <= 24f) return@Canvas

        val d = density
        val topRailH = (h * 0.042f).coerceIn(6f, 11f)
        val feltH = (h * 0.018f).coerceIn(2.5f, 5f)
        val keyTopY = topRailH + feltH
        val keysAreaH = (h - keyTopY - 2f * d).coerceAtLeast(16f)
        val gap = (1.15f * d).coerceIn(1f, 2.2f)
        val corner = CornerRadius(3.5f * d, 3.5f * d)

        // 0. Satin Pearl / Studio Top Fallboard Rail + Champagne Accent Trim + Felt Line
        drawRect(brush = railBrush, topLeft = Offset.Zero, size = Size(w, topRailH))
        drawLine(
            color = if (lightStyle) Color(0xFFDFC793) else roleAccent.copy(alpha = 0.55f),
            start = Offset(0f, topRailH - 1f),
            end = Offset(w, topRailH - 1f),
            strokeWidth = (1.2f * d).coerceAtLeast(1f)
        )
        drawRect(brush = feltBrush, topLeft = Offset(0f, topRailH), size = Size(w, feltH))

        // 1. Luminous Pearl Ivory White Keys
        for (i in whiteKeys.indices) {
            val key = whiteKeys[i]
            val x = key.xFraction * w
            val kw = key.widthFraction * w
            val isPressed = key.midi in pressedMidis
            val isPadLit = key.midi in litPadMidis
            val isLit = isPressed || isPadLit
            val pc = ((key.midi % 12) + 12) % 12
            val inScale = showScaleGuide && pc in scalePitchClasses
            val isRoot = showScaleGuide && pc == rootPitchClass

            val pressDip = if (isPressed) (3.0f * d).coerceIn(2f, 6f) else if (isPadLit) (1.6f * d) else 0f
            val keyX = x + gap * 0.5f
            val keyW = (kw - gap).coerceAtLeast(2f)
            val keyH = (keysAreaH - pressDip).coerceAtLeast(8f)
            val topY = keyTopY + pressDip
            val lipH = if (isLit) (keysAreaH * 0.042f).coerceIn(3f, 7f) else (keysAreaH * 0.072f).coerceIn(5f, 11f)
            val faceH = (keyH - lipH).coerceAtLeast(4f)

            // Main sculpted key face
            drawRoundRect(
                brush = if (isLit) whiteLitBrush else whiteIdleBrush,
                topLeft = Offset(keyX, topY - 1f),
                size = Size(keyW, faceH + 1f),
                cornerRadius = corner
            )
            // Front bevel lip
            drawRoundRect(
                color = if (isLit) whiteLipLit else whiteLipIdle,
                topLeft = Offset(keyX, topY + faceH - 2f),
                size = Size(keyW, lipH + 2f),
                cornerRadius = corner
            )
            // Crisp specular ridge separating face & lip
            drawLine(
                color = if (isLit) Color.White.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.92f),
                start = Offset(keyX + 1f, topY + faceH - 1.5f),
                end = Offset(keyX + keyW - 1f, topY + faceH - 1.5f),
                strokeWidth = 1f
            )
            // Clean key outline seam
            drawRect(
                color = whiteSeamColor.copy(alpha = 0.55f),
                topLeft = Offset(keyX + keyW, keyTopY),
                size = Size(gap * 0.65f, keysAreaH)
            )
            // Delicate recessed shadow directly under the felt rail
            drawRect(
                brush = topShadowBrush,
                topLeft = Offset(keyX, keyTopY),
                size = Size(keyW, (keysAreaH * 0.09f).coerceIn(4f, 12f))
            )

            // Glowing front LED accent bar when pressed
            if (isLit) {
                drawRoundRect(
                    color = roleAccent,
                    topLeft = Offset(keyX + keyW * 0.14f, topY + faceH - 5f * d),
                    size = Size(keyW * 0.72f, (3.2f * d).coerceAtLeast(2f)),
                    cornerRadius = CornerRadius(99f, 99f)
                )
            }

            // Delicate scale guide dot (keeps white keys crisp & bright!)
            val centerX = keyX + keyW * 0.5f
            val dotY = topY + faceH - (if (showLabels) 20f * d else 10f * d)
            if (!isLit && inScale && dotY > keyTopY + keysAreaH * 0.62f && keyW >= 10f) {
                if (isRoot) {
                    drawCircle(color = roleAccent.copy(alpha = 0.24f), radius = (6.2f * d).coerceAtMost(keyW * 0.28f), center = Offset(centerX, dotY))
                    drawCircle(color = roleAccent, radius = (3.4f * d).coerceAtMost(keyW * 0.16f), center = Offset(centerX, dotY))
                } else {
                    drawCircle(color = roleAccent.copy(alpha = 0.72f), radius = (2.8f * d).coerceAtMost(keyW * 0.13f), center = Offset(centerX, dotY))
                }
            }

            // Crisp note labels
            if (showLabels && keysAreaH >= 42f && kw >= 12f) {
                val showThisLabel = (key.midi % 12 == 0) || isLit || (isRoot && kw >= 18f)
                if (showThisLabel) {
                    val textPx = (if (kw >= 26f) 9.5f else if (kw >= 19f) 8.2f else 6.8f) * d
                    val ly = (topY + faceH - 5.5f * d).coerceIn(keyTopY + textPx + 2f, h - 4f)
                    drawIntoCanvas { canvas ->
                        labelPaint.textSize = textPx
                        labelPaint.color = when {
                            isLit -> litLabelArgb
                            key.midi == 60 -> middleCArgb
                            key.midi % 12 == 0 -> cLabelArgb
                            else -> mutedNoteArgb
                        }
                        canvas.nativeCanvas.drawText(noteNames[key.midi.coerceIn(0, 127)], centerX, ly, labelPaint)
                    }
                }
            }
        }

        // 2. Refined Satin-Graphite 3D Black Keys
        val blackH = keysAreaH * 0.59f
        val blackCorner = CornerRadius(3.5f * d, 3.5f * d)
        val faceCorner = CornerRadius(2.2f * d, 2.2f * d)
        for (i in blackKeys.indices) {
            val key = blackKeys[i]
            val x = key.xFraction * w
            val kw = key.widthFraction * w
            val isPressed = key.midi in pressedMidis
            val isPadLit = key.midi in litPadMidis
            val isLit = isPressed || isPadLit
            val pc = ((key.midi % 12) + 12) % 12
            val inScale = showScaleGuide && pc in scalePitchClasses
            val isRoot = showScaleGuide && pc == rootPitchClass
            val dip = if (isPressed) (2.2f * d).coerceIn(1.5f, 4.5f) else 0f
            val bodyH = (blackH - dip * 0.35f).coerceAtLeast(10f)

            // Soft natural cast shadow onto adjacent ivory keys
            drawRoundRect(
                color = Color.Black.copy(alpha = if (lightStyle) (if (isLit) 0.16f else 0.24f) else 0.36f),
                topLeft = Offset(x + 1.5f * d, keyTopY + 1.5f * d),
                size = Size(kw.coerceAtLeast(2f), (bodyH + 2.5f * d).coerceAtMost(keysAreaH)),
                cornerRadius = blackCorner
            )
            // Main beveled key body flush against felt rail
            drawRoundRect(
                brush = if (isLit) blackLitBrush else blackBodyBrush,
                topLeft = Offset(x, keyTopY),
                size = Size(kw.coerceAtLeast(2f), bodyH),
                cornerRadius = blackCorner
            )
            // Sculpted raised upper playing face
            val sideInset = (kw * 0.15f).coerceIn(1.2f, 4f)
            val topFaceW = (kw - sideInset * 2f).coerceAtLeast(2f)
            val slopeH = (blackH * 0.10f).coerceIn(3f, 10f)
            val topFaceH = (bodyH - slopeH - 1f).coerceAtLeast(4f)
            drawRoundRect(
                brush = if (isLit) blackLitBrush else blackFaceBrush,
                topLeft = Offset(x + sideInset, keyTopY + dip * 0.3f),
                size = Size(topFaceW, topFaceH),
                cornerRadius = faceCorner
            )
            // Delicate highlight edge across key nose
            drawRoundRect(
                color = if (isLit) Color.White.copy(alpha = 0.65f) else Color.White.copy(alpha = if (lightStyle) 0.24f else 0.14f),
                topLeft = Offset(x + sideInset, keyTopY + dip * 0.3f + topFaceH - 2f),
                size = Size(topFaceW, (slopeH * 0.52f).coerceIn(2f, 5f)),
                cornerRadius = faceCorner
            )
            // Subtle crisp border when active
            if (isLit) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.55f),
                    topLeft = Offset(x + 0.5f, keyTopY + 0.5f),
                    size = Size((kw - 1f).coerceAtLeast(1f), (bodyH - 1f).coerceAtLeast(1f)),
                    cornerRadius = blackCorner,
                    style = Stroke(width = 1.1f * d)
                )
            }
            // Tiny luminous scale indicator dot on black keys in key
            if (!isLit && inScale && kw >= 8f && bodyH >= 24f) {
                val dotCenter = Offset(x + kw * 0.5f, keyTopY + topFaceH - 7f * d)
                drawCircle(
                    color = if (isRoot) Color.White else roleAccent.copy(alpha = 0.90f),
                    radius = (if (isRoot) 3.0f else 2.2f) * d,
                    center = dotCenter
                )
            }
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float): Color {
    val f = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = a.alpha + (b.alpha - a.alpha) * f
    )
}

private val STUDIO_NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

private fun formatMidiNoteLabel(midi: Int): String {
    val safe = midi.coerceIn(0, 127)
    val octave = (safe / 12) - 1
    return "${STUDIO_NOTE_NAMES[safe % 12]}$octave"
}
