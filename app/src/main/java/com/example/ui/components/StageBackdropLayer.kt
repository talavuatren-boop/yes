package com.example.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StudioTheme
import com.example.ui.theme.ThemeAdaptationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class StageBackgroundPreset(val label: String) {
    NONE("Studio Clean"),
    OBSIDIAN_GRAND("Obsidian Grand"),
    MIDNIGHT_CONCERT("Midnight Purple"),
    WINTER_SNOW("Winter Atelier"),
    CUSTOM_PHOTO("Custom Photo")
}

enum class ParticleStyle(val label: String) {
    GOLD_DUST("Champagne Dust"),
    SNOWFLAKES("Winter Snow"),
    SPARKS("Key Sparks")
}

data class StageAppearanceSettings(
    val themeAdaptationMode: ThemeAdaptationMode = ThemeAdaptationMode.DARK,
    val waterfallRequireLandscape: Boolean = false,
    val backgroundPreset: StageBackgroundPreset = StageBackgroundPreset.NONE,
    val customBackgroundUri: String? = null,
    val backgroundBlurDp: Float = 8f,
    val backgroundClarity: Float = 0.72f,
    val particlesEnabled: Boolean = false,
    val particleStyle: ParticleStyle = ParticleStyle.GOLD_DUST
)

private data class AmbientParticle(
    val xSeed: Float,
    val ySeed: Float,
    val speed: Float,
    val radius: Float,
    val phase: Float,
    val alpha: Float
)

@Composable
fun StageBackdropLayer(
    settings: StageAppearanceSettings,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val context = LocalContext.current

    var customBitmap by remember(settings.customBackgroundUri) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(settings.customBackgroundUri, settings.backgroundPreset) {
        val rawUri = settings.customBackgroundUri
        if (settings.backgroundPreset == StageBackgroundPreset.CUSTOM_PHOTO && !rawUri.isNullOrBlank()) {
            customBitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(rawUri)
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap()
                    }
                }.getOrNull()
            }
        } else {
            customBitmap = null
        }
    }

    val particles = remember {
        List(36) { idx ->
            val s1 = ((idx * 73 + 19) % 100) / 100f
            val s2 = ((idx * 137 + 41) % 100) / 100f
            AmbientParticle(
                xSeed = s1,
                ySeed = s2,
                speed = 0.015f + (idx % 7) * 0.0045f,
                radius = 1.4f + (idx % 4) * 1.1f,
                phase = (idx * 0.7f),
                alpha = 0.16f + (idx % 5) * 0.09f
            )
        }
    }

    var animTime by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(settings.particlesEnabled) {
        if (!settings.particlesEnabled) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = ((now - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    animTime += dt
                }
                lastNs = now
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Preset atmospheric gradient or user photo backdrop
        val clarity = settings.backgroundClarity.coerceIn(0.2f, 1.0f)
        val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && settings.backgroundBlurDp > 0.5f) {
            Modifier.blur(settings.backgroundBlurDp.dp)
        } else {
            Modifier
        }

        when (settings.backgroundPreset) {
            StageBackgroundPreset.NONE -> Unit
            StageBackgroundPreset.OBSIDIAN_GRAND -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurModifier)
                        .alpha(clarity)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF2B2214),
                                    Color(0xFF14111D),
                                    Color(0xFF07080C)
                                )
                            )
                        )
                )
            }
            StageBackgroundPreset.MIDNIGHT_CONCERT -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurModifier)
                        .alpha(clarity)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xFF241A3B),
                                    Color(0xFF131320),
                                    Color(0xFF08090E)
                                )
                            )
                        )
                )
            }
            StageBackgroundPreset.WINTER_SNOW -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurModifier)
                        .alpha(clarity)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xFFE7EFFA),
                                    Color(0xFFF6F8FC),
                                    Color(0xFFE1E8F3)
                                )
                            )
                        )
                )
            }
            StageBackgroundPreset.CUSTOM_PHOTO -> {
                val bmp = customBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "Custom Stage Background",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(blurModifier)
                            .alpha(clarity)
                    )
                    // Scrim ensures readable foreground tools regardless of photo brightness
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(c.bg.copy(alpha = (1f - clarity * 0.65f).coerceIn(0.18f, 0.78f)))
                    )
                }
            }
        }

        if (settings.particlesEnabled) {
            val baseTint = when (settings.particleStyle) {
                ParticleStyle.GOLD_DUST -> c.secondary
                ParticleStyle.SNOWFLAKES -> if (c.isLight) Color(0xFF6B85A8) else Color(0xFFF2F6FF)
                ParticleStyle.SPARKS -> c.accentPurple
            }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                for (p in particles) {
                    val driftX = sin(animTime * 0.65f + p.phase) * 18f
                    val yProgress = if (settings.particleStyle == ParticleStyle.SNOWFLAKES) {
                        (p.ySeed + animTime * p.speed * 1.4f) % 1f
                    } else {
                        ((p.ySeed - animTime * p.speed) % 1f + 1f) % 1f
                    }
                    val cx = (p.xSeed * w + driftX).coerceIn(0f, w)
                    val cy = yProgress * h
                    val twinkle = (0.65f + 0.35f * cos((animTime * 1.4f + p.phase).toDouble()).toFloat())
                    drawCircle(
                        color = baseTint.copy(alpha = (p.alpha * twinkle).coerceIn(0.05f, 0.55f)),
                        radius = p.radius * if (settings.particleStyle == ParticleStyle.SNOWFLAKES) 1.35f else 1f,
                        center = Offset(cx, cy)
                    )
                }
            }
        }
    }
}
