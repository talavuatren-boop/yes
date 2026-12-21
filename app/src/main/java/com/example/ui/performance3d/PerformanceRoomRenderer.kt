package com.example.ui.performance3d

import com.example.ui.hands.Vec3
import kotlin.math.abs
import kotlin.math.atan2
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
    internal const val FLOOR_Y = -1.28f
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
     * Seals the open-shell gaps in `auditorium-hall-interior.glb` (missing front wall at z≈+26.2,
     * missing left/center floor slab at z>+8, stage gap at z∈[-16,-12], missing ceiling deck at z<-10,
     * and upper side wall cornices) with warm textured walnut paneling, acoustic beams, and velvet drapery.
     */
    fun drawAuditoriumHallPatch(ctx: StageDrawContext, brightness: Float) {
        val br = brightness.coerceIn(0.45f, 1.35f)
        val walnutR = 0.24f * br; val walnutG = 0.14f * br; val walnutB = 0.09f * br
        val darkWoodR = 0.15f * br; val darkWoodG = 0.09f * br; val darkWoodB = 0.06f * br
        val velvetR = 0.34f * br; val velvetG = 0.08f * br; val velvetB = 0.11f * br
        val brassR = 0.86f * br; val brassG = 0.68f * br; val brassB = 0.34f * br

        // 1. Continuous polished concert stage floor (sits 0.012 below GLB intact deck to prevent Z-fighting while sealing the z=-16..-12 gap)
        ctx.drawBox(
            0f, FLOOR_Y - 0.092f, -8.4f, 32f, 0.16f, 31.6f,
            0.34f * br, 0.21f * br, 0.12f * br, 0.44f, 44f,
            texId = ctx.textures.woodFloorTex, texScaleU = 9f, texScaleV = 8f
        )
        // Curved/stepped stage apron fascia + brass nosing strip facing audience
        ctx.drawBox(0f, FLOOR_Y - 0.16f, 7.2f, 32f, 0.32f, 0.24f, darkWoodR, darkWoodG, darkWoodB, 0.35f, 28f)
        ctx.drawBox(0f, FLOOR_Y - 0.01f, 7.31f, 32f, 0.045f, 0.05f, brassR, brassG, brassB, 0.90f, 84f)
        // Subtle Persian stage carpet framing the concert grand
        ctx.drawBox(
            0f, FLOOR_Y + 0.008f, -0.8f, 9.2f, 0.016f, 10.6f,
            0.38f * br, 0.14f * br, 0.18f * br, 0.10f, 10f,
            texId = ctx.textures.rugTex, texScaleU = 1.4f, texScaleV = 1.4f
        )

        // 2. Continuous main audience hall floor (seals the huge missing x∈[-10, +5.8], z>+7 chasm)
        ctx.drawBox(
            0f, FLOOR_Y - 0.38f, 17.4f, 38.6f, 0.16f, 20.6f,
            0.18f * br, 0.12f * br, 0.09f * br, 0.18f, 18f,
            texId = ctx.textures.woodFloorTex, texScaleU = 10f, texScaleV = 6f
        )
        // Twin crimson velvet aisle runners leading down from stage lip toward rear wall
        for (ax in listOf(-4.2f, 4.2f)) {
            ctx.drawBox(
                ax, FLOOR_Y - 0.295f, 17.0f, 1.45f, 0.014f, 19.2f,
                velvetR * 1.1f, velvetG * 1.1f, velvetB * 1.1f, 0.08f, 8f,
                texId = ctx.textures.fabricTex, texScaleU = 1.5f, texScaleV = 10f
            )
        }
        // Center stage access step
        ctx.drawBox(0f, FLOOR_Y - 0.16f, 7.65f, 3.8f, 0.14f, 0.65f, walnutR * 1.1f, walnutG * 1.1f, walnutB * 1.1f, 0.30f, 24f)

        // 3. Complete rear/front enclosure wall (z=+26.4) sealing the 24/36 empty front wall void
        ctx.drawBox(
            0f, 4.2f, 26.4f, 39.0f, 18.8f, 0.55f,
            walnutR, walnutG, walnutB, 0.24f, 24f,
            texId = ctx.textures.acousticSlatTex, texScaleU = 8f, texScaleV = 4f
        )
        // Fluted pilasters, crimson velvet acoustic panels & champagne-gold trim bands on rear wall
        for (i in -3..3) {
            val px = i * 5.2f
            ctx.drawBox(px, 4.2f, 25.95f, 0.72f, 17.6f, 0.42f, darkWoodR, darkWoodG, darkWoodB, 0.30f, 28f)
            if (i < 3) {
                val panelX = px + 2.6f
                ctx.drawBox(
                    panelX, 4.4f, 26.08f, 3.9f, 9.6f, 0.14f,
                    velvetR, velvetG, velvetB, 0.08f, 8f,
                    texId = ctx.textures.fabricTex, texScaleU = 3f, texScaleV = 6f
                )
                ctx.drawBox(panelX, 9.4f, 26.02f, 4.1f, 0.18f, 0.22f, brassR, brassG, brassB, 0.86f, 76f)
            }
        }
        ctx.drawBox(0f, 10.2f, 25.98f, 38.6f, 0.28f, 0.32f, brassR * 0.9f, brassG * 0.9f, brassB * 0.9f, 0.82f, 70f)

        // 4. Continuous acoustic ceiling deck + warm timber coffer beams (seals missing ceiling above stage z<-10)
        ctx.drawBox(
            0f, 12.6f, 1.5f, 39.2f, 0.45f, 52.0f,
            darkWoodR * 0.9f, darkWoodG * 0.9f, darkWoodB * 0.9f, 0.18f, 18f,
            texId = ctx.textures.woodTrimTex, texScaleU = 9f, texScaleV = 12f
        )
        for (bz in listOf(-18f, -11f, -4f, 3f, 10f, 17f, 23f)) {
            ctx.drawBox(0f, 11.95f, bz, 38.4f, 0.85f, 0.95f, walnutR * 0.92f, walnutG * 0.92f, walnutB * 0.92f, 0.24f, 22f)
            // Warm recessed acoustic canopy stage downlights
            for (lx in listOf(-8.5f, 0f, 8.5f)) {
                ctx.drawBox(lx, 11.48f, bz, 0.90f, 0.08f, 0.45f, 1.0f, 0.90f, 0.68f, 0.1f, 8f, emissive = 0.85f * br)
            }
        }

        // 5. Upper side frieze strips sealing the narrow gap between GLB side walls (y=10.05) and ceiling (y=12.6)
        for (side in listOf(-1f, 1f)) {
            ctx.drawBox(
                side * 18.25f, 11.2f, 1.5f, 0.45f, 3.2f, 51.6f,
                darkWoodR, darkWoodG, darkWoodB, 0.22f, 20f,
                texId = ctx.textures.acousticSlatTex, texScaleU = 12f, texScaleV = 1f
            )
            ctx.drawBox(side * 18.0f, 9.95f, 1.5f, 0.24f, 0.24f, 51.2f, brassR * 0.85f, brassG * 0.85f, brassB * 0.85f, 0.82f, 70f)
        }
    }

    /**
     * Secondary seated cheering/applauding concert audience placed around the stage perimeter
     * so sightlines to the grand piano and pianist always stay unobstructed.
     */
    fun drawAudience(
        ctx: StageDrawContext,
        env: PerformanceEnvironmentPreset,
        showAudience: Boolean,
        density: Float,
        visibility: Float,
        audiencePhase: Float,
        applauseIntensity: Float,
        drawProps: Boolean,
        drawPeople: Boolean = true
    ) {
        if (!showAudience || !drawProps) return
        if (env == PerformanceEnvironmentPreset.MINIMAL_MODERN) return

        val clampedDensity = density.coerceIn(0f, 1f)
        val vis = visibility.coerceIn(0.28f, 1f)
        if (clampedDensity <= 0.01f) return

        val isHallOrTheatre = env == PerformanceEnvironmentPreset.CONCERT_HALL || env == PerformanceEnvironmentPreset.THEATRE_STAGE
        val maxForeground = if (isHallOrTheatre) 12 else 6
        val foregroundCount = (4 + (clampedDensity * (maxForeground - 4)).toInt()).coerceIn(0, maxForeground)

        // Seated arc carefully placed outside the piano & camera sightline (every viewer faces the piano center!)
        val foregroundSeats = if (isHallOrTheatre) {
            listOf(
                Triple(-6.8f, 3.4f, FLOOR_Y),
                Triple(6.8f, 3.4f, FLOOR_Y),
                Triple(-8.2f, 0.4f, FLOOR_Y),
                Triple(8.2f, 0.4f, FLOOR_Y),
                Triple(-6.4f, 8.2f, FLOOR_Y - 0.30f),
                Triple(-3.4f, 8.5f, FLOOR_Y - 0.30f),
                Triple(0.0f, 8.7f, FLOOR_Y - 0.30f),
                Triple(3.4f, 8.5f, FLOOR_Y - 0.30f),
                Triple(6.4f, 8.2f, FLOOR_Y - 0.30f),
                Triple(-5.0f, 10.6f, FLOOR_Y - 0.14f),
                Triple(0.0f, 10.9f, FLOOR_Y - 0.14f),
                Triple(5.0f, 10.6f, FLOOR_Y - 0.14f)
            )
        } else {
            listOf(
                Triple(-6.8f, 3.6f, FLOOR_Y),
                Triple(6.8f, 3.6f, FLOOR_Y),
                Triple(-5.2f, 5.8f, FLOOR_Y),
                Triple(5.2f, 5.8f, FLOOR_Y),
                Triple(-2.6f, 6.7f, FLOOR_Y),
                Triple(2.6f, 6.7f, FLOOR_Y)
            )
        }
        val coatPalette = arrayOf(
            floatArrayOf(0.18f, 0.22f, 0.34f), // Midnight Navy
            floatArrayOf(0.42f, 0.14f, 0.20f), // Burgundy Velvet
            floatArrayOf(0.14f, 0.30f, 0.26f), // Emerald Silk
            floatArrayOf(0.28f, 0.24f, 0.22f), // Warm Charcoal
            floatArrayOf(0.56f, 0.46f, 0.34f), // Champagne Jacket
            floatArrayOf(0.26f, 0.18f, 0.34f)  // Royal Plum
        )
        val skinPalette = arrayOf(
            floatArrayOf(0.84f, 0.66f, 0.54f),
            floatArrayOf(0.72f, 0.52f, 0.40f),
            floatArrayOf(0.90f, 0.74f, 0.62f),
            floatArrayOf(0.58f, 0.40f, 0.30f)
        )
        val hairPalette = arrayOf(
            floatArrayOf(0.08f, 0.06f, 0.05f),
            floatArrayOf(0.22f, 0.14f, 0.08f),
            floatArrayOf(0.46f, 0.34f, 0.20f),
            floatArrayOf(0.12f, 0.09f, 0.10f)
        )
        val chairR = if (isHallOrTheatre) 0.36f * vis else 0.22f * vis
        val chairG = if (isHallOrTheatre) 0.09f * vis else 0.15f * vis
        val chairB = if (isHallOrTheatre) 0.12f * vis else 0.20f * vis
        val cheer = applauseIntensity.coerceIn(0f, 1f)

        // Detailed seated listeners with full arms (sway/nod while playing, cheer & clap overhead on applause!)
        for (i in 0 until foregroundCount) {
            val (sx, sz, seatFloor) = foregroundSeats[i]
            val yawRad = atan2(-sx, -sz - 0.5f)
            val yawDeg = Math.toDegrees(yawRad.toDouble()).toFloat()
            val fwdX = sin(yawRad)
            val fwdZ = cos(yawRad)
            val rightX = cos(yawRad)
            val rightZ = -sin(yawRad)

            ctx.drawSoftShadow(sx, seatFloor + 0.02f, sz, 0.62f, 0.62f, alpha = 0.46f * vis)
            // Plush velvet theatre seat + curved backrest + brass armrest trims
            ctx.drawBox(sx, seatFloor + 0.46f, sz, 0.56f, 0.09f, 0.52f, chairR, chairG, chairB, 0.14f, 12f, rotY = yawDeg)
            ctx.drawBox(
                sx - fwdX * 0.22f, seatFloor + 0.88f, sz - fwdZ * 0.22f,
                0.54f, 0.78f, 0.09f, chairR * 0.9f, chairG * 0.9f, chairB * 0.9f, 0.14f, 12f, rotY = yawDeg
            )
            for (side in listOf(-1f, 1f)) {
                ctx.drawLimb(
                    Vec3(sx + rightX * (side * 0.27f), seatFloor, sz + rightZ * (side * 0.27f)),
                    Vec3(sx + rightX * (side * 0.27f), seatFloor + 0.62f, sz + rightZ * (side * 0.27f)),
                    0.028f, 0.18f, 0.15f, 0.14f, 0.58f, 44f
                )
                ctx.drawBox(
                    sx + rightX * (side * 0.27f), seatFloor + 0.64f, sz + rightZ * (side * 0.27f),
                    0.07f, 0.04f, 0.42f, 0.78f * vis, 0.62f * vis, 0.30f * vis, 0.82f, 68f, rotY = yawDeg
                )
            }

            if (!drawPeople) continue

            val coat = coatPalette[i % coatPalette.size]
            val skin = skinPalette[i % skinPalette.size]
            val hair = hairPalette[i % hairPalette.size]
            val phase = audiencePhase * (1f + cheer * 2.4f) + i * 1.13f
            val nod = sin(phase * (1f + cheer * 1.6f)) * (0.032f + cheer * 0.045f)
            val breath = sin(phase * 0.9f) * (0.012f + cheer * 0.038f)
            val leanFwd = 0.04f + cheer * 0.09f

            // Seated thighs & lower legs grounded on floor
            val hipL = Vec3(sx - rightX * 0.12f, seatFloor + 0.55f, sz - rightZ * 0.12f)
            val hipR = Vec3(sx + rightX * 0.12f, seatFloor + 0.55f, sz + rightZ * 0.12f)
            val kneeL = Vec3(sx - rightX * 0.12f + fwdX * 0.36f, seatFloor + 0.52f, sz - rightZ * 0.12f + fwdZ * 0.36f)
            val kneeR = Vec3(sx + rightX * 0.12f + fwdX * 0.36f, seatFloor + 0.52f, sz + rightZ * 0.12f + fwdZ * 0.36f)
            ctx.drawLimb(hipL, kneeL, 0.092f, coat[0] * 0.72f * vis, coat[1] * 0.72f * vis, coat[2] * 0.72f * vis, 0.10f, 10f)
            ctx.drawLimb(hipR, kneeR, 0.092f, coat[0] * 0.72f * vis, coat[1] * 0.72f * vis, coat[2] * 0.72f * vis, 0.10f, 10f)
            ctx.drawLimb(kneeL, Vec3(kneeL.x, seatFloor + 0.04f, kneeL.z), 0.076f, coat[0] * 0.60f * vis, coat[1] * 0.60f * vis, coat[2] * 0.60f * vis, 0.10f, 10f)
            ctx.drawLimb(kneeR, Vec3(kneeR.x, seatFloor + 0.04f, kneeR.z), 0.076f, coat[0] * 0.60f * vis, coat[1] * 0.60f * vis, coat[2] * 0.60f * vis, 0.10f, 10f)

            // Tailored torso + crisp white collar shirt accent
            val torsoY = seatFloor + 0.96f + breath
            ctx.drawSphere(
                Vec3(sx + fwdX * (leanFwd * 0.5f), torsoY, sz + fwdZ * (leanFwd * 0.5f)),
                0.23f, 0.36f, 0.15f,
                coat[0] * vis, coat[1] * vis, coat[2] * vis,
                0.14f, 14f,
                rotY = yawDeg
            )
            ctx.drawSphere(
                Vec3(sx + fwdX * (leanFwd + 0.05f), torsoY + 0.25f, sz + fwdZ * (leanFwd + 0.05f)),
                0.085f, 0.08f, 0.085f,
                0.92f * vis, 0.90f * vis, 0.86f * vis,
                0.12f, 10f,
                rotY = yawDeg
            )
            // Head with attentive music sway / joyful cheer bob
            val headPos = Vec3(sx + fwdX * (leanFwd + 0.03f), seatFloor + 1.44f + breath + nod * 0.45f, sz + fwdZ * (leanFwd + 0.03f))
            ctx.drawSphere(
                headPos, 0.125f, 0.15f, 0.13f,
                skin[0] * vis, skin[1] * vis, skin[2] * vis,
                0.16f, 16f,
                rotY = yawDeg + sin(phase * 0.7f) * (4f + cheer * 6f)
            )
            ctx.drawSphere(
                Vec3(headPos.x - fwdX * 0.02f, headPos.y + 0.055f, headPos.z - fwdZ * 0.02f),
                0.132f, 0.105f, 0.138f,
                hair[0] * vis, hair[1] * vis, hair[2] * vis,
                0.20f, 22f,
                rotY = yawDeg
            )

            // Full shoulders -> elbows -> hands (calm lap rest normally, clapping/cheering overhead during applause!)
            val shL = Vec3(sx - rightX * 0.22f + fwdX * leanFwd, torsoY + 0.20f, sz - rightZ * 0.22f + fwdZ * leanFwd)
            val shR = Vec3(sx + rightX * 0.22f + fwdX * leanFwd, torsoY + 0.20f, sz + rightZ * 0.22f + fwdZ * leanFwd)
            val clapOsc = abs(sin(audiencePhase * 11.5f + i * 1.4f)) * 0.085f * cheer
            val cheerLift = cheer * (0.28f + if (i % 3 == 0) 0.26f else 0.0f) // Every 3rd fan raises arms high cheering!
            val elbowL = Vec3(
                sx - rightX * (0.26f - cheer * 0.06f) + fwdX * (0.12f + cheer * 0.14f),
                torsoY - 0.06f + cheerLift * 0.85f,
                sz - rightZ * (0.26f - cheer * 0.06f) + fwdZ * (0.12f + cheer * 0.14f)
            )
            val elbowR = Vec3(
                sx + rightX * (0.26f - cheer * 0.06f) + fwdX * (0.12f + cheer * 0.14f),
                torsoY - 0.06f + cheerLift * 0.85f,
                sz + rightZ * (0.26f - cheer * 0.06f) + fwdZ * (0.12f + cheer * 0.14f)
            )
            val handSpread = if (i % 3 == 0 && cheer > 0.2f) 0.22f else (0.15f - cheer * 0.11f + clapOsc)
            val handL = Vec3(
                sx - rightX * handSpread + fwdX * (0.30f + cheer * 0.08f),
                torsoY - 0.24f + cheer * 0.42f + cheerLift * 0.95f + sin(phase * 1.8f) * 0.03f * cheer,
                sz - rightZ * handSpread + fwdZ * (0.30f + cheer * 0.08f)
            )
            val handR = Vec3(
                sx + rightX * handSpread + fwdX * (0.30f + cheer * 0.08f),
                torsoY - 0.24f + cheer * 0.42f + cheerLift * 0.95f + sin(phase * 1.8f + 0.5f) * 0.03f * cheer,
                sz + rightZ * handSpread + fwdZ * (0.30f + cheer * 0.08f)
            )
            ctx.drawLimb(shL, elbowL, 0.062f, coat[0] * vis, coat[1] * vis, coat[2] * vis, 0.12f, 12f)
            ctx.drawLimb(elbowL, handL, 0.052f, coat[0] * 0.95f * vis, coat[1] * 0.95f * vis, coat[2] * 0.95f * vis, 0.12f, 12f)
            ctx.drawLimb(shR, elbowR, 0.062f, coat[0] * vis, coat[1] * vis, coat[2] * vis, 0.12f, 12f)
            ctx.drawLimb(elbowR, handR, 0.052f, coat[0] * 0.95f * vis, coat[1] * 0.95f * vis, coat[2] * 0.95f * vis, 0.12f, 12f)
            ctx.drawSphere(handL, 0.044f, 0.038f, 0.050f, skin[0] * vis, skin[1] * vis, skin[2] * vis, 0.14f, 14f)
            ctx.drawSphere(handR, 0.044f, 0.038f, 0.050f, skin[0] * vis, skin[1] * vis, skin[2] * vis, 0.14f, 14f)
        }

        // Secondary rear seating rows on the patched concert hall floor for depth & packed atmosphere
        if (env == PerformanceEnvironmentPreset.CONCERT_HALL) {
            val rows = listOf(13.8f to (FLOOR_Y - 0.10f), 16.6f to (FLOOR_Y + 0.12f))
            val rowCount = (5 + (clampedDensity * 5).toInt()).coerceIn(4, 10)
            for ((rowIdx, pair) in rows.withIndex()) {
                val (bz, by) = pair
                for (j in 0 until rowCount) {
                    val frac = if (rowCount <= 1) 0.5f else j.toFloat() / (rowCount - 1)
                    val bx = -9.6f + frac * 19.2f
                    if (abs(bx) in 3.2f..5.2f) continue // Keep velvet aisles clear!
                    val coat = coatPalette[(j + rowIdx * 2) % coatPalette.size]
                    val bob = sin(audiencePhase * (1.2f + cheer * 2.8f) + j * 0.9f + rowIdx) * (0.015f + cheer * 0.05f)
                    ctx.drawSphere(Vec3(bx, by + 0.92f + bob, bz), 0.22f, 0.34f, 0.14f, coat[0] * 0.55f * vis, coat[1] * 0.55f * vis, coat[2] * 0.55f * vis, 0.06f, 8f)
                    ctx.drawSphere(Vec3(bx, by + 1.38f + bob, bz), 0.115f, 0.135f, 0.115f, 0.48f * vis, 0.36f * vis, 0.30f * vis, 0.08f, 10f)
                }
            }
        }
    }
}
