package com.example.ui.performance3d

import com.example.ui.hands.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared drawing callbacks passed from [PerformanceSceneRenderer] to modular room,
 * piano, and pianist builders so shaders and GPU meshes stay centralized.
 */
internal interface StageDrawContext {
    val textures: PerformanceTextureLibrary

    fun drawBox(
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        spec: Float, shine: Float,
        texId: Int = 0, texScaleU: Float = 1f, texScaleV: Float = 1f,
        emissive: Float = 0f,
        rotX: Float = 0f, rotY: Float = 0f, rotZ: Float = 0f
    )

    fun drawSphere(
        c: Vec3, sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        spec: Float, shine: Float,
        rotX: Float = 0f, rotY: Float = 0f, rotZ: Float = 0f,
        texId: Int = 0, texScale: Float = 1f
    )

    fun drawLimb(
        a: Vec3, b: Vec3, radius: Float,
        r: Float, g: Float, bl: Float,
        spec: Float, shine: Float,
        tapered: Boolean = false
    )

    fun drawCustomLimb(
        mesh: GpuMesh, a: Vec3, b: Vec3, radiusX: Float, radiusZ: Float,
        r: Float, g: Float, bl: Float, spec: Float, shine: Float,
        texId: Int = 0, texScale: Float = 1f
    )

    fun drawModelMesh(
        mesh: GpuMesh,
        tx: Float, ty: Float, tz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        spec: Float, shine: Float,
        rotX: Float = 0f, rotY: Float = 0f, rotZ: Float = 0f,
        pivotX: Float = 0f, pivotY: Float = 0f, pivotZ: Float = 0f,
        texId: Int = 0, texScaleU: Float = 1f, texScaleV: Float = 1f
    )

    fun drawSoftShadow(cx: Float, cy: Float, cz: Float, rx: Float, rz: Float, alpha: Float = 0.65f)

    fun drawGlowRibbon(
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        alphaBottom: Float, alphaTop: Float
    )
}

/**
 * Draws a complete 360-degree architectural music studio / concert hall so there is NEVER
 * an empty void from any camera orbit angle.
 */
internal object PerformanceRoomRenderer {

    private const val ROOM_HALF_W = 10.5f
    private const val BACK_Z = -8.6f
    private const val FRONT_Z = 9.2f
    private const val FLOOR_Y = -1.28f
    private const val CEIL_Y = 6.2f

    fun drawRoom(
        ctx: StageDrawContext,
        env: PerformanceEnvironmentPreset,
        bgBright: Float,
        drawProps: Boolean
    ) {
        val roomLen = FRONT_Z - BACK_Z
        val roomCenterZ = (FRONT_Z + BACK_Z) * 0.5f
        val roomW = ROOM_HALF_W * 2f
        val roomH = CEIL_Y - FLOOR_Y
        val midY = (CEIL_Y + FLOOR_Y) * 0.5f

        val floorBoost = when (env) {
            PerformanceEnvironmentPreset.CONCERT_HALL -> 1.15f
            PerformanceEnvironmentPreset.WARM_CLASSICAL -> 1.25f
            PerformanceEnvironmentPreset.MINIMAL_MODERN -> 1.18f
            else -> 0.88f
        } * bgBright

        val wallR = env.wallColor[0] * bgBright
        val wallG = env.wallColor[1] * bgBright
        val wallB = env.wallColor[2] * bgBright
        val accR = env.accentColor[0]
        val accG = env.accentColor[1]
        val accB = env.accentColor[2]
        val trimR = 0.22f * bgBright + env.floorColor[0] * 0.55f
        val trimG = 0.16f * bgBright + env.floorColor[1] * 0.50f
        val trimB = 0.12f * bgBright + env.floorColor[2] * 0.44f

        // 1. Textured Herringbone Hardwood Floor
        ctx.drawBox(
            0f, FLOOR_Y - 0.05f, roomCenterZ,
            roomW + 0.8f, 0.10f, roomLen + 0.8f,
            0.78f * floorBoost, 0.72f * floorBoost, 0.66f * floorBoost,
            spec = 0.42f, shine = 36f,
            texId = ctx.textures.woodFloorTex, texScaleU = 7.0f, texScaleV = 6.0f
        )

        // Optional low concert stage platform riser under piano in Concert Hall
        if (env == PerformanceEnvironmentPreset.CONCERT_HALL) {
            ctx.drawBox(
                0f, FLOOR_Y + 0.03f, -1.35f,
                11.8f, 0.08f, 9.6f,
                0.76f * bgBright, 0.62f * bgBright, 0.48f * bgBright,
                spec = 0.38f, shine = 32f,
                texId = ctx.textures.woodTrimTex, texScaleU = 4f, texScaleV = 3f
            )
            // Subtle brass front stage edge molding
            ctx.drawBox(0f, FLOOR_Y + 0.06f, 3.46f, 11.82f, 0.028f, 0.04f, 0.86f, 0.70f, 0.34f, 0.90f, 88f)
        }

        // 2. Ornate Woven Stage Rug directly beneath Piano & Bench
        val rugY = if (env == PerformanceEnvironmentPreset.CONCERT_HALL) FLOOR_Y + 0.075f else FLOOR_Y + 0.015f
        ctx.drawBox(
            0f, rugY, -0.75f,
            7.4f, 0.024f, 8.8f,
            0.92f * bgBright, 0.88f * bgBright, 0.90f * bgBright,
            spec = 0.06f, shine = 8f,
            texId = ctx.textures.rugTex, texScaleU = 1f, texScaleV = 1f
        )

        // 3. All 4 Enclosed Acoustic Slat Walls (Back, Left, Right, Front)
        // Back wall behind the piano
        ctx.drawBox(
            0f, midY, BACK_Z,
            roomW, roomH, 0.30f,
            (0.62f + wallR * 0.9f), (0.58f + wallG * 0.85f), (0.56f + wallB * 0.85f),
            spec = 0.16f, shine = 18f,
            texId = ctx.textures.acousticSlatTex, texScaleU = 5.5f, texScaleV = 2.0f
        )
        // Left & right side walls
        for (side in listOf(-1f, 1f)) {
            val wx = side * ROOM_HALF_W
            ctx.drawBox(
                wx, midY, roomCenterZ,
                0.30f, roomH, roomLen,
                (0.56f + wallR * 0.85f), (0.52f + wallG * 0.82f), (0.52f + wallB * 0.85f),
                spec = 0.14f, shine = 16f,
                texId = ctx.textures.acousticSlatTex, texScaleU = 4.5f, texScaleV = 2.0f
            )
            // Lower wainscoting chair rail + dark wood dado panel
            ctx.drawBox(wx - side * 0.18f, FLOOR_Y + 0.72f, roomCenterZ, 0.08f, 1.44f, roomLen, trimR, trimG, trimB, 0.25f, 22f, texId = ctx.textures.woodTrimTex, texScaleU = 4f, texScaleV = 1f)
            ctx.drawBox(wx - side * 0.21f, FLOOR_Y + 1.45f, roomCenterZ, 0.10f, 0.08f, roomLen, trimR * 1.15f, trimG * 1.15f, trimB * 1.15f, 0.36f, 28f)
            ctx.drawBox(wx - side * 0.20f, FLOOR_Y + 0.09f, roomCenterZ, 0.10f, 0.18f, roomLen, trimR * 0.8f, trimG * 0.8f, trimB * 0.8f, 0.30f, 24f)
            // Upper crown molding
            ctx.drawBox(wx - side * 0.22f, CEIL_Y - 0.12f, roomCenterZ, 0.18f, 0.22f, roomLen, trimR * 1.1f, trimG * 1.1f, trimB * 1.1f, 0.24f, 20f)
        }
        // Front wall behind the camera so spinning 180° still looks inside a finished studio!
        ctx.drawBox(
            0f, midY, FRONT_Z,
            roomW, roomH, 0.30f,
            (0.46f + wallR * 0.75f), (0.44f + wallG * 0.75f), (0.46f + wallB * 0.80f),
            spec = 0.14f, shine = 16f,
            texId = ctx.textures.acousticSlatTex, texScaleU = 5.5f, texScaleV = 2.0f
        )
        // Back wall wainscoting & crown molding
        ctx.drawBox(0f, FLOOR_Y + 0.72f, BACK_Z + 0.18f, roomW, 1.44f, 0.08f, trimR, trimG, trimB, 0.25f, 22f, texId = ctx.textures.woodTrimTex, texScaleU = 5f, texScaleV = 1f)
        ctx.drawBox(0f, FLOOR_Y + 1.45f, BACK_Z + 0.22f, roomW, 0.08f, 0.12f, trimR * 1.15f, trimG * 1.15f, trimB * 1.15f, 0.38f, 28f)
        ctx.drawBox(0f, FLOOR_Y + 0.09f, BACK_Z + 0.20f, roomW, 0.18f, 0.10f, trimR * 0.8f, trimG * 0.8f, trimB * 0.8f, 0.30f, 24f)
        ctx.drawBox(0f, CEIL_Y - 0.12f, BACK_Z + 0.22f, roomW, 0.22f, 0.18f, trimR * 1.1f, trimG * 1.1f, trimB * 1.1f, 0.24f, 20f)

        // 4. Coffered Acoustic Ceiling + Overhead Floating Sound Baffles + Track Spotlights
        ctx.drawBox(0f, CEIL_Y + 0.06f, roomCenterZ, roomW + 0.6f, 0.14f, roomLen + 0.6f, wallR * 0.62f, wallG * 0.60f, wallB * 0.66f, 0.08f, 10f)
        for (bz in listOf(-5.6f, -2.0f, 1.6f, 5.2f)) {
            ctx.drawBox(0f, CEIL_Y - 0.18f, bz, roomW - 0.4f, 0.28f, 0.36f, trimR * 0.9f, trimG * 0.86f, trimB * 0.82f, 0.22f, 20f)
        }
        // Suspended concert canopy acoustic baffles directly above piano
        for (i in -1..1) {
            val cz = -1.6f + i * 2.1f
            ctx.drawBox(0f, CEIL_Y - 0.88f, cz, 5.8f, 0.07f, 1.45f, 0.26f, 0.19f, 0.14f, 0.22f, 22f, texId = ctx.textures.woodTrimTex, texScaleU = 2.5f, texScaleV = 1f)
            for (hx in listOf(-2.4f, 2.4f)) {
                ctx.drawLimb(Vec3(hx, CEIL_Y - 0.1f, cz), Vec3(hx, CEIL_Y - 0.85f, cz), 0.014f, 0.72f, 0.62f, 0.42f, 0.85f, 80f)
            }
        }
        // Warm overhead recessed studio spot bulbs pointing down over keyboard
        for (sx in listOf(-2.2f, 0f, 2.2f)) {
            ctx.drawLimb(Vec3(sx, CEIL_Y - 0.92f, 0.2f), Vec3(sx, CEIL_Y - 1.16f, 0.2f), 0.09f, 0.14f, 0.14f, 0.16f, 0.82f, 70f)
            ctx.drawBox(sx, CEIL_Y - 1.17f, 0.2f, 0.14f, 0.025f, 0.14f, 1.0f, 0.92f, 0.76f, 0.1f, 8f, emissive = 1.15f)
        }

        if (!drawProps) return

        // 5. Back Architectural Columns, Brass Sconces & Curtain Drapes
        for (px in listOf(-8.6f, -4.3f, 4.3f, 8.6f)) {
            ctx.drawBox(px, midY, BACK_Z + 0.34f, 0.46f, roomH - 0.35f, 0.38f, trimR * 0.96f, trimG * 0.90f, trimB * 0.86f, 0.28f, 24f, texId = ctx.textures.woodTrimTex, texScaleU = 1f, texScaleV = 3f)
            // Column brass trim collars
            ctx.drawBox(px, FLOOR_Y + 1.48f, BACK_Z + 0.36f, 0.54f, 0.06f, 0.44f, 0.84f, 0.68f, 0.34f, 0.92f, 92f)
            ctx.drawBox(px, CEIL_Y - 0.30f, BACK_Z + 0.36f, 0.56f, 0.08f, 0.46f, 0.84f, 0.68f, 0.34f, 0.92f, 92f)
            // Warm glowing wall sconce fixture
            ctx.drawBox(px, 2.55f, BACK_Z + 0.58f, 0.14f, 0.06f, 0.14f, 0.84f, 0.68f, 0.32f, 0.90f, 90f)
            ctx.drawLimb(Vec3(px, 2.58f, BACK_Z + 0.60f), Vec3(px, 3.06f, BACK_Z + 0.60f), 0.055f, 1.0f, 0.88f, 0.66f, 0.18f, 12f)
            ctx.drawBox(px, 2.82f, BACK_Z + 0.60f, 0.12f, 0.44f, 0.12f, 1.0f, 0.88f, 0.62f, 0.10f, 6f, emissive = 1.05f)
        }

        // Tall plush velvet stage curtains framing the back acoustic recess in Concert Hall & Luxury Room
        if (env == PerformanceEnvironmentPreset.CONCERT_HALL || env == PerformanceEnvironmentPreset.LUXURY_ROOM) {
            val curtR = if (env == PerformanceEnvironmentPreset.CONCERT_HALL) 0.36f else 0.20f
            val curtG = if (env == PerformanceEnvironmentPreset.CONCERT_HALL) 0.08f else 0.14f
            val curtB = if (env == PerformanceEnvironmentPreset.CONCERT_HALL) 0.11f else 0.22f
            for (side in listOf(-1f, 1f)) {
                for (fold in 0 until 4) {
                    val fx = side * (6.2f + fold * 0.48f)
                    val fz = BACK_Z + 0.46f + (if (fold % 2 == 0) 0.08f else -0.04f)
                    ctx.drawLimb(
                        Vec3(fx, FLOOR_Y + 0.04f, fz),
                        Vec3(fx, CEIL_Y - 0.16f, fz),
                        0.26f, curtR, curtG, curtB, 0.08f, 10f
                    )
                }
            }
        }

        // 6. Centered Framed Gold-Leaf Gallery Art Piece behind the grand piano
        ctx.drawBox(0f, 2.65f, BACK_Z + 0.24f, 4.42f, 2.48f, 0.08f, 0.82f, 0.66f, 0.32f, 0.88f, 84f)
        ctx.drawBox(0f, 2.65f, BACK_Z + 0.28f, 4.18f, 2.24f, 0.05f, 0.08f, 0.07f, 0.10f, 0.20f, 18f, texId = ctx.textures.fabricTex, texScaleU = 2f, texScaleV = 2f)
        // Subtle geometric gold horizon accent inside frame
        ctx.drawBox(0f, 2.65f, BACK_Z + 0.31f, 3.30f, 0.04f, 0.015f, 0.88f, 0.72f, 0.38f, 0.90f, 86f)
        ctx.drawSphere(Vec3(0f, 2.65f, BACK_Z + 0.30f), 0.54f, 0.54f, 0.03f, accR * 0.45f, accG * 0.38f, accB * 0.52f, 0.28f, 28f)

        // 7. Tall Mullioned Studio Windows along Left Wall bringing ambient sky glow
        val winGlowR = env.keyLightColor[0] * 0.62f + env.fillLightColor[0] * 0.38f
        val winGlowG = env.keyLightColor[1] * 0.58f + env.fillLightColor[1] * 0.42f
        val winGlowB = env.keyLightColor[2] * 0.54f + env.fillLightColor[2] * 0.54f
        for (wz in listOf(-4.2f, 0.2f, 4.6f)) {
            val wx = -ROOM_HALF_W + 0.22f
            ctx.drawBox(wx, 2.65f, wz, 0.06f, 3.70f, 2.38f, winGlowR, winGlowG, winGlowB, 0.30f, 24f, texId = ctx.textures.windowGlowTex, texScaleU = 1f, texScaleV = 1f, emissive = 0.58f)
            // Dark bronze window outer frame + mullions
            ctx.drawBox(wx + 0.04f, 4.50f, wz, 0.12f, 0.14f, 2.52f, 0.12f, 0.10f, 0.10f, 0.65f, 52f)
            ctx.drawBox(wx + 0.04f, 0.80f, wz, 0.12f, 0.14f, 2.52f, 0.12f, 0.10f, 0.10f, 0.65f, 52f)
            ctx.drawBox(wx + 0.04f, 2.65f, wz - 1.22f, 0.12f, 3.80f, 0.14f, 0.12f, 0.10f, 0.10f, 0.65f, 52f)
            ctx.drawBox(wx + 0.04f, 2.65f, wz + 1.22f, 0.12f, 3.80f, 0.14f, 0.12f, 0.10f, 0.10f, 0.65f, 52f)
            ctx.drawBox(wx + 0.05f, 2.65f, wz, 0.08f, 3.68f, 0.06f, 0.12f, 0.10f, 0.10f, 0.65f, 52f)
            ctx.drawBox(wx + 0.05f, 2.65f, wz, 0.08f, 0.06f, 2.38f, 0.12f, 0.10f, 0.10f, 0.65f, 52f)
        }

        // Right Wall Brass Sconces + Acoustic Diffuser Panels
        for (rz in listOf(-4.2f, 0.2f, 4.6f)) {
            val rx = ROOM_HALF_W - 0.22f
            ctx.drawBox(rx, 2.65f, rz, 0.08f, 2.8f, 1.85f, trimR * 0.86f, trimG * 0.82f, trimB * 0.78f, 0.22f, 18f, texId = ctx.textures.acousticSlatTex, texScaleU = 1.5f, texScaleV = 1.2f)
            ctx.drawBox(rx - 0.04f, 2.65f, rz - 0.94f, 0.10f, 2.88f, 0.06f, 0.84f, 0.68f, 0.34f, 0.90f, 84f)
            ctx.drawBox(rx - 0.04f, 2.65f, rz + 0.94f, 0.10f, 2.88f, 0.06f, 0.84f, 0.68f, 0.34f, 0.90f, 84f)
            // Brass wall sconce beside each diffuser
            ctx.drawBox(rx - 0.10f, 2.65f, rz + 1.38f, 0.12f, 0.42f, 0.12f, 1.0f, 0.88f, 0.62f, 0.10f, 6f, emissive = 1.0f)
        }

        // 8. Corner Warm Sculptural Floor Lamp (back-left) & Botanical Studio Plant (back-right)
        drawFloorLamp(ctx, -6.4f, FLOOR_Y, -6.2f)
        drawStudioPlant(ctx, 6.4f, FLOOR_Y, -5.8f)
    }

    private fun drawFloorLamp(ctx: StageDrawContext, x: Float, floorY: Float, z: Float) {
        ctx.drawSoftShadow(x, floorY + 0.02f, z, 0.72f, 0.72f, alpha = 0.50f)
        ctx.drawLimb(Vec3(x, floorY, z), Vec3(x, floorY + 0.08f, z), 0.34f, 0.14f, 0.13f, 0.15f, 0.65f, 52f)
        ctx.drawLimb(Vec3(x, floorY + 0.08f, z), Vec3(x, floorY + 3.45f, z), 0.036f, 0.84f, 0.68f, 0.34f, 0.92f, 92f)
        // Warm glowing linen drum shade
        ctx.drawLimb(Vec3(x, floorY + 3.15f, z), Vec3(x, floorY + 3.85f, z), 0.44f, 1.0f, 0.90f, 0.72f, 0.10f, 6f, tapered = true)
        ctx.drawBox(x, floorY + 3.48f, z, 0.36f, 0.46f, 0.36f, 1.0f, 0.89f, 0.64f, 0.05f, 4f, emissive = 1.2f)
    }

    private fun drawStudioPlant(ctx: StageDrawContext, x: Float, floorY: Float, z: Float) {
        ctx.drawSoftShadow(x, floorY + 0.02f, z, 0.92f, 0.92f, alpha = 0.52f)
        // Matte ceramic fluted planter
        ctx.drawLimb(Vec3(x, floorY, z), Vec3(x, floorY + 0.96f, z), 0.46f, 0.18f, 0.16f, 0.18f, 0.28f, 22f, tapered = true)
        ctx.drawLimb(Vec3(x, floorY + 0.92f, z), Vec3(x, floorY + 1.00f, z), 0.48f, 0.82f, 0.66f, 0.34f, 0.88f, 84f)
        // Rich dark soil bed
        ctx.drawLimb(Vec3(x, floorY + 0.90f, z), Vec3(x, floorY + 0.95f, z), 0.41f, 0.12f, 0.09f, 0.07f, 0.04f, 6f)
        // Layered arching fiddle-leaf / palm botanical fronds
        val stems = listOf(
            Vec3(-0.34f, 2.35f, 0.18f),
            Vec3(0.32f, 2.55f, -0.14f),
            Vec3(0.10f, 2.85f, 0.28f),
            Vec3(-0.22f, 2.68f, -0.26f),
            Vec3(0.45f, 2.02f, 0.20f),
            Vec3(-0.48f, 1.98f, -0.10f)
        )
        for ((idx, tip) in stems.withIndex()) {
            val top = Vec3(x + tip.x, floorY + tip.y, z + tip.z)
            ctx.drawLimb(Vec3(x, floorY + 0.92f, z), top, 0.026f, 0.18f, 0.26f, 0.14f, 0.16f, 14f)
            val shade = 0.88f + (idx % 3) * 0.10f
            ctx.drawSphere(
                top, 0.26f, 0.07f, 0.42f,
                0.14f * shade, 0.34f * shade, 0.18f * shade,
                0.28f, 26f,
                rotX = 22f + (idx % 2) * 14f, rotY = idx * 62f
            )
        }
    }

    /**
     * Lightweight seated audience system (3–8 detailed foreground listeners along side/rear edges
     * plus darkened distant silhouettes in Concert Hall). Positioned carefully outside the pianist's
     * line-of-sight and default 3/4 camera cone so they remain subtle and secondary.
     */
    fun drawAudience(
        ctx: StageDrawContext,
        env: PerformanceEnvironmentPreset,
        showAudience: Boolean,
        density: Float,
        visibility: Float,
        audiencePhase: Float,
        applauseIntensity: Float,
        drawProps: Boolean
    ) {
        if (!showAudience || !drawProps) return
        if (env == PerformanceEnvironmentPreset.MINIMAL_MODERN) return

        val clampedDensity = density.coerceIn(0f, 1f)
        val vis = visibility.coerceIn(0.15f, 1f)
        // Concert Hall shows full gallery + side rows; Luxury Studio / Private Room show an intimate 3–5 listener salon
        val maxForeground = if (env == PerformanceEnvironmentPreset.CONCERT_HALL) 8 else 5
        val foregroundCount = (3 + (clampedDensity * (maxForeground - 3)).toInt()).coerceIn(0, maxForeground)
        if (clampedDensity <= 0.01f) return

        // Carefully placed outer-edge viewing arc behind/beside camera zone (never blocks piano or pianist!)
        val foregroundSeats = listOf(
            Triple(-6.8f, 3.6f, 148f),
            Triple(6.8f, 3.6f, -148f),
            Triple(-5.0f, 5.8f, 160f),
            Triple(5.0f, 5.8f, -160f),
            Triple(-2.6f, 6.7f, 170f),
            Triple(2.6f, 6.7f, -170f),
            Triple(-7.6f, 0.8f, 108f),
            Triple(7.6f, 0.8f, -108f)
        )
        val coatPalette = arrayOf(
            floatArrayOf(0.12f, 0.13f, 0.18f),
            floatArrayOf(0.18f, 0.12f, 0.16f),
            floatArrayOf(0.10f, 0.15f, 0.17f),
            floatArrayOf(0.20f, 0.16f, 0.13f)
        )
        val skinPalette = arrayOf(
            floatArrayOf(0.76f, 0.58f, 0.48f),
            floatArrayOf(0.60f, 0.42f, 0.32f),
            floatArrayOf(0.82f, 0.66f, 0.55f)
        )
        val chairR = if (env == PerformanceEnvironmentPreset.CONCERT_HALL) 0.30f * vis else 0.18f * vis
        val chairG = if (env == PerformanceEnvironmentPreset.CONCERT_HALL) 0.08f * vis else 0.14f * vis
        val chairB = if (env == PerformanceEnvironmentPreset.CONCERT_HALL) 0.11f * vis else 0.19f * vis

        // Foreground detailed low-overhead listeners
        for (i in 0 until foregroundCount) {
            val (sx, sz, yawDeg) = foregroundSeats[i]
            val rad = Math.toRadians(yawDeg.toDouble()).toFloat()
            val fwdX = sin(rad)
            val fwdZ = cos(rad)
            val rightX = cos(rad)
            val rightZ = -sin(rad)

            val seatFloor = FLOOR_Y
            ctx.drawSoftShadow(sx, seatFloor + 0.02f, sz, 0.58f, 0.58f, alpha = 0.42f * vis)
            // Velvet auditorium chair seat + curved backrest + slender legs
            ctx.drawBox(sx, seatFloor + 0.46f, sz, 0.54f, 0.08f, 0.50f, chairR, chairG, chairB, 0.12f, 10f, rotY = yawDeg)
            ctx.drawBox(
                sx - fwdX * 0.22f, seatFloor + 0.86f, sz - fwdZ * 0.22f,
                0.52f, 0.72f, 0.08f, chairR * 0.9f, chairG * 0.9f, chairB * 0.9f, 0.12f, 10f, rotY = yawDeg
            )
            ctx.drawLimb(Vec3(sx - rightX * 0.22f, seatFloor, sz - rightZ * 0.22f), Vec3(sx - rightX * 0.22f, seatFloor + 0.46f, sz - rightZ * 0.22f), 0.025f, 0.16f, 0.15f, 0.16f, 0.55f, 40f)
            ctx.drawLimb(Vec3(sx + rightX * 0.22f, seatFloor, sz + rightZ * 0.22f), Vec3(sx + rightX * 0.22f, seatFloor + 0.46f, sz + rightZ * 0.22f), 0.025f, 0.16f, 0.15f, 0.16f, 0.55f, 40f)

            val coat = coatPalette[i % coatPalette.size]
            val skin = skinPalette[i % skinPalette.size]
            val phase = audiencePhase + i * 1.13f
            val nod = sin(phase) * 0.03f
            val breath = sin(phase * 0.8f) * 0.01f

            // Seated legs/knees facing piano
            val kneeL = Vec3(sx - rightX * 0.12f + fwdX * 0.34f, seatFloor + 0.52f, sz - rightZ * 0.12f + fwdZ * 0.34f)
            val kneeR = Vec3(sx + rightX * 0.12f + fwdX * 0.34f, seatFloor + 0.52f, sz + rightZ * 0.12f + fwdZ * 0.34f)
            val hipL = Vec3(sx - rightX * 0.12f, seatFloor + 0.54f, sz - rightZ * 0.12f)
            val hipR = Vec3(sx + rightX * 0.12f, seatFloor + 0.54f, sz + rightZ * 0.12f)
            ctx.drawLimb(hipL, kneeL, 0.09f, coat[0] * 0.7f * vis, coat[1] * 0.7f * vis, coat[2] * 0.7f * vis, 0.08f, 8f)
            ctx.drawLimb(hipR, kneeR, 0.09f, coat[0] * 0.7f * vis, coat[1] * 0.7f * vis, coat[2] * 0.7f * vis, 0.08f, 8f)
            ctx.drawLimb(kneeL, Vec3(kneeL.x, seatFloor + 0.04f, kneeL.z), 0.075f, coat[0] * 0.6f * vis, coat[1] * 0.6f * vis, coat[2] * 0.6f * vis, 0.08f, 8f)
            ctx.drawLimb(kneeR, Vec3(kneeR.x, seatFloor + 0.04f, kneeR.z), 0.075f, coat[0] * 0.6f * vis, coat[1] * 0.6f * vis, coat[2] * 0.6f * vis, 0.08f, 8f)

            // Tailored torso
            ctx.drawSphere(
                Vec3(sx, seatFloor + 0.96f + breath, sz),
                0.22f, 0.36f, 0.15f,
                coat[0] * vis, coat[1] * vis, coat[2] * vis,
                0.10f, 10f,
                rotY = yawDeg
            )
            // Head with subtle attentive sway
            val headPos = Vec3(sx + fwdX * 0.03f, seatFloor + 1.44f + breath + nod * 0.35f, sz + fwdZ * 0.03f)
            ctx.drawSphere(
                headPos, 0.12f, 0.145f, 0.125f,
                skin[0] * vis, skin[1] * vis, skin[2] * vis,
                0.14f, 14f,
                rotY = yawDeg + sin(phase * 0.6f) * 4f
            )
            // Dark hair cap
            ctx.drawSphere(
                Vec3(headPos.x - fwdX * 0.015f, headPos.y + 0.05f, headPos.z - fwdZ * 0.015f),
                0.126f, 0.10f, 0.132f,
                0.08f * vis, 0.06f * vis, 0.06f * vis,
                0.16f, 18f,
                rotY = yawDeg
            )

            // Gentle optional applause animation after performance finishes
            if (applauseIntensity > 0.05f) {
                val clapOsc = sin(audiencePhase * 9.5f + i * 1.4f) * 0.045f * applauseIntensity
                val handTarget = Vec3(
                    sx + fwdX * 0.34f,
                    seatFloor + 1.06f + applauseIntensity * 0.06f,
                    sz + fwdZ * 0.34f
                )
                val shL = Vec3(sx - rightX * 0.21f, seatFloor + 1.16f, sz - rightZ * 0.21f)
                val shR = Vec3(sx + rightX * 0.21f, seatFloor + 1.16f, sz + rightZ * 0.21f)
                ctx.drawLimb(shL, handTarget - Vec3(rightX * (0.04f + kotlin.math.abs(clapOsc)), 0f, rightZ * (0.04f + kotlin.math.abs(clapOsc))), 0.055f, coat[0] * vis, coat[1] * vis, coat[2] * vis, 0.08f, 8f)
                ctx.drawLimb(shR, handTarget + Vec3(rightX * (0.04f + kotlin.math.abs(clapOsc)), 0f, rightZ * (0.04f + kotlin.math.abs(clapOsc))), 0.055f, coat[0] * vis, coat[1] * vis, coat[2] * vis, 0.08f, 8f)
            }
        }

        // Distant darkened low-poly silhouette row along rear concert hall wall (zero facial detail, minimal draw cost)
        if (env == PerformanceEnvironmentPreset.CONCERT_HALL) {
            val backSilCount = (4 + (clampedDensity * 8).toInt()).coerceIn(0, 12)
            for (j in 0 until backSilCount) {
                val frac = if (backSilCount <= 1) 0.5f else j.toFloat() / (backSilCount - 1)
                val bx = -7.2f + frac * 14.4f
                val bz = 8.15f
                val dark = 0.06f * vis
                ctx.drawSphere(Vec3(bx, FLOOR_Y + 0.92f, bz), 0.21f, 0.34f, 0.14f, dark, dark * 0.9f, dark * 1.1f, 0.04f, 6f)
                ctx.drawSphere(Vec3(bx, FLOOR_Y + 1.38f, bz), 0.11f, 0.13f, 0.11f, dark * 1.1f, dark, dark * 1.15f, 0.04f, 6f)
            }
        }
    }
}
