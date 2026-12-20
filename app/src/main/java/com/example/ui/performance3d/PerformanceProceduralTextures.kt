package com.example.ui.performance3d

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES30
import android.opengl.GLUtils
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generates crisp, seamless procedural OpenGL ES 3.0 textures in memory on GL initialization.
 * Zero external image assets required; works offline immediately with mipmaps and anisotropy-friendly filtering.
 */
internal class PerformanceTextureLibrary {
    var woodFloorTex = 0
        private set
    var rugTex = 0
        private set
    var acousticSlatTex = 0
        private set
    var soundboardTex = 0
        private set
    var sheetMusicTex = 0
        private set
    var woodTrimTex = 0
        private set
    var shadowDiscTex = 0
        private set
    var windowGlowTex = 0
        private set
    var fabricTex = 0
        private set

    fun init() {
        woodFloorTex = uploadBitmap(createHerringboneFloorBitmap(512), wrap = GLES30.GL_REPEAT)
        rugTex = uploadBitmap(createConcertRugBitmap(512), wrap = GLES30.GL_CLAMP_TO_EDGE)
        acousticSlatTex = uploadBitmap(createAcousticSlatBitmap(512), wrap = GLES30.GL_REPEAT)
        soundboardTex = uploadBitmap(createSpruceSoundboardBitmap(512), wrap = GLES30.GL_REPEAT)
        sheetMusicTex = uploadBitmap(createSheetMusicBitmap(512), wrap = GLES30.GL_CLAMP_TO_EDGE)
        woodTrimTex = uploadBitmap(createWarmWoodGrainBitmap(256), wrap = GLES30.GL_REPEAT)
        shadowDiscTex = uploadBitmap(createRadialShadowBitmap(128), wrap = GLES30.GL_CLAMP_TO_EDGE)
        windowGlowTex = uploadBitmap(createWindowGlowBitmap(256), wrap = GLES30.GL_CLAMP_TO_EDGE)
        fabricTex = uploadBitmap(createFineFabricBitmap(256), wrap = GLES30.GL_REPEAT)
    }

    fun release() {
        val ids = intArrayOf(
            woodFloorTex, rugTex, acousticSlatTex, soundboardTex,
            sheetMusicTex, woodTrimTex, shadowDiscTex, windowGlowTex, fabricTex
        ).filter { it != 0 }.toIntArray()
        if (ids.isNotEmpty()) GLES30.glDeleteTextures(ids.size, ids, 0)
        woodFloorTex = 0; rugTex = 0; acousticSlatTex = 0; soundboardTex = 0
        sheetMusicTex = 0; woodTrimTex = 0; shadowDiscTex = 0; windowGlowTex = 0; fabricTex = 0
    }

    private fun uploadBitmap(bitmap: Bitmap, wrap: Int): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        bitmap.recycle()
        return id
    }

    private fun createHerringboneFloorBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rng = Random(42)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rows = 8
        val plankH = size / rows
        val plankW = size / 2

        canvas.drawColor(Color.rgb(122, 88, 60))
        for (row in 0 until rows) {
            val offset = if (row % 2 == 0) 0 else plankW / 2
            for (col in -1..2) {
                val x0 = col * plankW + offset
                val y0 = row * plankH
                val tone = rng.nextInt(-18, 20)
                val r = (138 + tone).coerceIn(85, 195)
                val g = (100 + (tone * 0.78f).toInt()).coerceIn(60, 152)
                val b = (70 + (tone * 0.6f).toInt()).coerceIn(42, 118)
                paint.style = Paint.Style.FILL
                paint.shader = LinearGradient(
                    x0.toFloat(), y0.toFloat(), (x0 + plankW).toFloat(), (y0 + plankH).toFloat(),
                    Color.rgb(r, g, b), Color.rgb((r - 12).coerceAtLeast(0), (g - 10).coerceAtLeast(0), (b - 8).coerceAtLeast(0)),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(x0.toFloat(), y0.toFloat(), (x0 + plankW).toFloat(), (y0 + plankH).toFloat(), paint)
                paint.shader = null

                // Fine horizontal wood grain streaks
                for (gLine in 0 until 7) {
                    val gy = y0 + (gLine + 0.5f) * (plankH / 7f) + rng.nextFloat() * 3f - 1.5f
                    val alpha = rng.nextInt(14, 34)
                    paint.color = if (rng.nextBoolean()) Color.argb(alpha, 55, 34, 18) else Color.argb(alpha / 2, 220, 180, 130)
                    paint.strokeWidth = 1.2f + rng.nextFloat() * 1.4f
                    canvas.drawLine(x0.toFloat(), gy, (x0 + plankW).toFloat(), gy + rng.nextFloat() * 4f - 2f, paint)
                }

                // Crisp dark bevel seam
                paint.style = Paint.Style.STROKE
                paint.color = Color.argb(145, 32, 20, 12)
                paint.strokeWidth = 2.2f
                canvas.drawRect(x0.toFloat(), y0.toFloat(), (x0 + plankW).toFloat(), (y0 + plankH).toFloat(), paint)
            }
        }
        return bmp
    }

    private fun createAcousticSlatBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rng = Random(108)
        // Dark acoustic felt backing
        canvas.drawColor(Color.rgb(34, 31, 38))
        val slatCount = 12
        val period = size.toFloat() / slatCount
        val slatW = period * 0.68f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until slatCount) {
            val x = i * period
            val shade = rng.nextInt(-16, 18)
            val baseR = (146 + shade).coerceIn(96, 196)
            val baseG = (106 + (shade * 0.78f).toInt()).coerceIn(68, 152)
            val baseB = (74 + (shade * 0.62f).toInt()).coerceIn(48, 118)
            p.shader = LinearGradient(
                x, 0f, x + slatW, 0f,
                intArrayOf(
                    Color.rgb((baseR * 0.72f).toInt(), (baseG * 0.72f).toInt(), (baseB * 0.72f).toInt()),
                    Color.rgb(baseR, baseG, baseB),
                    Color.rgb((baseR * 1.08f).toInt().coerceAtMost(255), (baseG * 1.06f).toInt().coerceAtMost(255), (baseB * 1.04f).toInt().coerceAtMost(255)),
                    Color.rgb((baseR * 0.68f).toInt(), (baseG * 0.68f).toInt(), (baseB * 0.68f).toInt())
                ),
                floatArrayOf(0f, 0.25f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(x, 0f, x + slatW, size.toFloat(), p)
            p.shader = null
            // Subtle vertical grain lines
            for (gl in 0 until 3) {
                val gx = x + rng.nextFloat() * slatW
                p.color = Color.argb(24, 52, 30, 16)
                p.strokeWidth = 1.1f
                canvas.drawLine(gx, 0f, gx, size.toFloat(), p)
            }
            // Soft AO shadow in the groove beside the slat
            p.shader = LinearGradient(
                x + slatW, 0f, x + period, 0f,
                Color.argb(190, 8, 6, 10),
                Color.argb(80, 12, 10, 15),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(x + slatW, 0f, x + period, size.toFloat(), p)
            p.shader = null
        }
        return bmp
    }

    private fun createConcertRugBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rng = Random(77)
        // Rich woven charcoal-plum core
        canvas.drawColor(Color.rgb(66, 48, 62))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Subtle woven horizontal/vertical textile noise
        for (i in 0 until size step 4) {
            p.color = Color.argb(18, if (i % 8 == 0) 255 else 0, if (i % 8 == 0) 235 else 0, if (i % 8 == 0) 220 else 0)
            canvas.drawLine(0f, i.toFloat(), size.toFloat(), i.toFloat(), p)
            canvas.drawLine(i.toFloat(), 0f, i.toFloat(), size.toFloat(), p)
        }
        // Subtle speckled warp variation
        for (k in 0 until 2400) {
            val sx = rng.nextFloat() * size
            val sy = rng.nextFloat() * size
            p.color = Color.argb(rng.nextInt(8, 22), 208, 178, 130)
            canvas.drawPoint(sx, sy, p)
        }

        // Outer gold border frames
        p.style = Paint.Style.STROKE
        p.color = Color.rgb(192, 156, 86)
        p.strokeWidth = 10f
        canvas.drawRect(18f, 18f, size - 18f, size - 18f, p)
        p.color = Color.rgb(112, 74, 62)
        p.strokeWidth = 22f
        canvas.drawRect(44f, 44f, size - 44f, size - 44f, p)
        p.color = Color.rgb(198, 164, 96)
        p.strokeWidth = 4f
        canvas.drawRect(64f, 64f, size - 64f, size - 64f, p)

        // Repeating corner/edge geometric diamond motif
        p.style = Paint.Style.FILL
        p.color = Color.argb(135, 206, 172, 102)
        val step = 36
        var pos = 44
        while (pos <= size - 44) {
            drawDiamond(canvas, pos.toFloat(), 44f, 6f, p)
            drawDiamond(canvas, pos.toFloat(), (size - 44).toFloat(), 6f, p)
            drawDiamond(canvas, 44f, pos.toFloat(), 6f, p)
            drawDiamond(canvas, (size - 44).toFloat(), pos.toFloat(), 6f, p)
            pos += step
        }

        // Soft centered medallion
        val cx = size * 0.5f
        val cy = size * 0.5f
        p.shader = RadialGradient(
            cx, cy, size * 0.24f,
            intArrayOf(Color.argb(85, 198, 160, 88), Color.argb(35, 118, 66, 74), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, size * 0.24f, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.color = Color.argb(115, 205, 168, 96)
        p.strokeWidth = 3f
        canvas.drawCircle(cx, cy, size * 0.14f, p)
        canvas.drawCircle(cx, cy, size * 0.17f, p)
        return bmp
    }

    private fun drawDiamond(c: Canvas, cx: Float, cy: Float, r: Float, p: Paint) {
        val path = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + r, cy)
            lineTo(cx, cy + r)
            lineTo(cx - r, cy)
            close()
        }
        c.drawPath(path, p)
    }

    private fun createSpruceSoundboardBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rng = Random(202)
        canvas.drawColor(Color.rgb(208, 168, 102))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (x in 0 until size step 3) {
            val wave = sin(x * 0.08f) * 8f
            val a = rng.nextInt(14, 42)
            p.color = if (rng.nextBoolean()) Color.argb(a, 148, 106, 48) else Color.argb(a / 2, 240, 212, 152)
            p.strokeWidth = 1.6f
            canvas.drawLine(x.toFloat(), 0f, x + wave, size.toFloat(), p)
        }
        // Subtle soundboard diagonal ribs
        p.color = Color.argb(48, 118, 76, 30)
        p.strokeWidth = 6f
        for (i in -size..size step 64) {
            canvas.drawLine(i.toFloat(), 0f, (i + size).toFloat(), size.toFloat(), p)
        }
        return bmp
    }

    private fun createWarmWoodGrainBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rng = Random(303)
        canvas.drawColor(Color.rgb(185, 165, 145))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (y in 0 until size step 2) {
            val a = rng.nextInt(10, 32)
            p.color = if (rng.nextBoolean()) Color.argb(a, 78, 56, 36) else Color.argb(a / 2, 232, 214, 192)
            p.strokeWidth = 1.4f
            canvas.drawLine(0f, y.toFloat(), size.toFloat(), y + sin(y * 0.09f) * 4f, p)
        }
        return bmp
    }

    private fun createSheetMusicBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rng = Random(512)
        // Warm ivory paper gradient with subtle center fold shading
        val bgPaint = Paint()
        bgPaint.shader = LinearGradient(
            0f, 0f, size.toFloat(), 0f,
            intArrayOf(Color.rgb(244, 238, 224), Color.rgb(236, 228, 212), Color.rgb(208, 198, 180)),
            floatArrayOf(0f, 0.85f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(34, 30, 28) }
        // Page title placeholder bar
        ink.strokeWidth = 4f
        canvas.drawLine(size * 0.24f, 44f, size * 0.76f, 44f, ink)
        ink.strokeWidth = 2f
        canvas.drawLine(size * 0.34f, 56f, size * 0.66f, 56f, ink)

        // 5 grand-staff systems per page
        for (sys in 0 until 5) {
            val topY = 92f + sys * 80f
            ink.strokeWidth = 1.3f
            for (staff in 0..1) {
                val sy = topY + staff * 30f
                for (ln in 0 until 5) {
                    canvas.drawLine(34f, sy + ln * 4.5f, size - 34f, sy + ln * 4.5f, ink)
                }
            }
            // Barlines
            ink.strokeWidth = 1.6f
            canvas.drawLine(34f, topY, 34f, topY + 48f, ink)
            for (bar in 1..3) {
                val bx = 34f + bar * ((size - 68f) / 3f)
                canvas.drawLine(bx, topY, bx, topY + 48f, ink)
            }
            // Crisp musical note heads & stems
            for (n in 0 until 22) {
                val nx = 52f + n * ((size - 96f) / 22f)
                val ny = topY + rng.nextInt(0, 44).toFloat()
                canvas.drawOval(nx - 4f, ny - 3f, nx + 4f, ny + 3f, ink)
                canvas.drawLine(nx + 3.5f, ny, nx + 3.5f, ny - 15f, ink)
                if (n % 2 == 0 && n < 21) {
                    val nx2 = 52f + (n + 1) * ((size - 96f) / 22f)
                    ink.strokeWidth = 2.6f
                    canvas.drawLine(nx + 3.5f, ny - 15f, nx2 + 3.5f, ny - 13f, ink)
                    ink.strokeWidth = 1.6f
                }
            }
        }
        return bmp
    }

    private fun createRadialShadowBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val c = size * 0.5f
        p.shader = RadialGradient(
            c, c, c,
            intArrayOf(
                Color.argb(175, 4, 3, 6),
                Color.argb(108, 4, 3, 6),
                Color.argb(38, 4, 3, 6),
                Color.argb(0, 4, 3, 6)
            ),
            floatArrayOf(0f, 0.42f, 0.74f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(c, c, c, p)
        return bmp
    }

    private fun createWindowGlowBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, 0f, size.toFloat(),
            intArrayOf(
                Color.rgb(218, 224, 242),
                Color.rgb(176, 186, 214),
                Color.rgb(122, 128, 160),
                Color.rgb(72, 74, 98)
            ),
            floatArrayOf(0f, 0.45f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        // Subtle bokeh city/hall skyline silhouette
        p.shader = null
        p.color = Color.argb(95, 250, 225, 175)
        val rng = Random(999)
        for (i in 0 until 20) {
            val bx = rng.nextFloat() * size
            val by = size * (0.58f + rng.nextFloat() * 0.34f)
            val br = 2f + rng.nextFloat() * 5f
            canvas.drawCircle(bx, by, br, p)
        }
        return bmp
    }

    private fun createFineFabricBitmap(size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(218, 218, 224))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until size step 4) {
            p.color = Color.argb(26, 40, 38, 46)
            canvas.drawLine(0f, i.toFloat(), size.toFloat(), i.toFloat(), p)
            p.color = Color.argb(18, 255, 255, 255)
            canvas.drawLine(i.toFloat(), 0f, i.toFloat(), size.toFloat(), p)
        }
        return bmp
    }
}
