package com.example.ui.performance3d

import android.opengl.Matrix
import com.example.ui.hands.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Snapshot of a rigged GLB humanoid's live world-space joint frames & limb positions,
 * captured straight from `modelM * worldDeltas[j]` after skinning so real 3D sculpted
 * hair and tailored clothing follow every breath, nod, arm strike, and applause gesture.
 */
internal class GlbRigSnapshot(
    val torsoFrame: FloatArray = FloatArray(16), // centered on torso mid, +Y up, -Z forward, unit scale = u
    val headFrame: FloatArray = FloatArray(16),  // centered on cranium, +Y up, -Z forward, unit scale = u
    var scaleUnit: Float = 1f,                   // 1.0 for pianist (charScale = 0.76f)
    var shL: Vec3 = Vec3(0f, 0f, 0f),
    var elL: Vec3 = Vec3(0f, 0f, 0f),
    var wrL: Vec3 = Vec3(0f, 0f, 0f),
    var shR: Vec3 = Vec3(0f, 0f, 0f),
    var elR: Vec3 = Vec3(0f, 0f, 0f),
    var wrR: Vec3 = Vec3(0f, 0f, 0f),
    var hipL: Vec3 = Vec3(0f, 0f, 0f),
    var kneeL: Vec3 = Vec3(0f, 0f, 0f),
    var ankleL: Vec3 = Vec3(0f, 0f, 0f),
    var hipR: Vec3 = Vec3(0f, 0f, 0f),
    var kneeR: Vec3 = Vec3(0f, 0f, 0f),
    var ankleR: Vec3 = Vec3(0f, 0f, 0f),
    var pelvisPos: Vec3 = Vec3(0f, 0f, 0f),
    var neckBasePos: Vec3 = Vec3(0f, 0f, 0f),
    var headCenterPos: Vec3 = Vec3(0f, 0f, 0f)
)

internal data class AudienceOutfitStyle(
    val skin: FloatArray,
    val hair: FloatArray,
    val jacket: FloatArray,
    val trousers: FloatArray,
    val shirt: FloatArray,
    val accent: FloatArray,
    val hairStyle: Int // 0 = classic side-part, 1 = wavy bob, 2 = updo bun, 3 = textured short crop
)

/**
 * Attaches real sculpted 3D clothing (tailored jackets, evening gowns, collars, beveled lapels,
 * dress-shirt bibs, bow ties/necklaces, hollow cuffs, sleeves, trousers) and multi-strand 3D
 * layered hair directly onto the live skeleton joints of the rigged GLB characters.
 * Zero flat painted textures and zero white mannequin plaster.
 */
internal object GlbCharacterOutfitRenderer {

    private val childM = FloatArray(16)
    private val skirtM = FloatArray(16)

    // Varied concert-hall eveningwear palette (no stark white mannequins, refined real-world hues)
    private val AUDIENCE_STYLES = arrayOf(
        AudienceOutfitStyle(
            skin = floatArrayOf(0.84f, 0.67f, 0.56f),
            hair = floatArrayOf(0.14f, 0.10f, 0.08f),
            jacket = floatArrayOf(0.10f, 0.14f, 0.24f), // Midnight Navy
            trousers = floatArrayOf(0.06f, 0.07f, 0.11f),
            shirt = floatArrayOf(0.92f, 0.90f, 0.86f),
            accent = floatArrayOf(0.46f, 0.14f, 0.18f),
            hairStyle = 0
        ),
        AudienceOutfitStyle(
            skin = floatArrayOf(0.90f, 0.75f, 0.64f),
            hair = floatArrayOf(0.28f, 0.18f, 0.11f),
            jacket = floatArrayOf(0.32f, 0.10f, 0.15f), // Concert Burgundy
            trousers = floatArrayOf(0.12f, 0.07f, 0.09f),
            shirt = floatArrayOf(0.94f, 0.90f, 0.84f),
            accent = floatArrayOf(0.84f, 0.70f, 0.38f),
            hairStyle = 1
        ),
        AudienceOutfitStyle(
            skin = floatArrayOf(0.68f, 0.49f, 0.37f),
            hair = floatArrayOf(0.07f, 0.06f, 0.07f),
            jacket = floatArrayOf(0.11f, 0.22f, 0.18f), // Deep Emerald
            trousers = floatArrayOf(0.07f, 0.10f, 0.09f),
            shirt = floatArrayOf(0.93f, 0.92f, 0.89f),
            accent = floatArrayOf(0.76f, 0.62f, 0.34f),
            hairStyle = 3
        ),
        AudienceOutfitStyle(
            skin = floatArrayOf(0.87f, 0.71f, 0.60f),
            hair = floatArrayOf(0.09f, 0.08f, 0.10f),
            jacket = floatArrayOf(0.18f, 0.18f, 0.22f), // Tailored Charcoal
            trousers = floatArrayOf(0.10f, 0.10f, 0.13f),
            shirt = floatArrayOf(0.92f, 0.92f, 0.94f),
            accent = floatArrayOf(0.18f, 0.26f, 0.44f),
            hairStyle = 2
        ),
        AudienceOutfitStyle(
            skin = floatArrayOf(0.78f, 0.60f, 0.48f),
            hair = floatArrayOf(0.20f, 0.12f, 0.07f),
            jacket = floatArrayOf(0.25f, 0.15f, 0.29f), // Royal Plum
            trousers = floatArrayOf(0.11f, 0.08f, 0.14f),
            shirt = floatArrayOf(0.94f, 0.91f, 0.87f),
            accent = floatArrayOf(0.86f, 0.72f, 0.42f),
            hairStyle = 1
        ),
        AudienceOutfitStyle(
            skin = floatArrayOf(0.82f, 0.65f, 0.54f),
            hair = floatArrayOf(0.42f, 0.32f, 0.20f),
            jacket = floatArrayOf(0.32f, 0.26f, 0.20f), // Warm Espresso
            trousers = floatArrayOf(0.13f, 0.11f, 0.09f),
            shirt = floatArrayOf(0.94f, 0.91f, 0.86f),
            accent = floatArrayOf(0.42f, 0.18f, 0.14f),
            hairStyle = 0
        )
    )

    fun audienceStyleFor(index: Int): AudienceOutfitStyle =
        AUDIENCE_STYLES[index.mod(AUDIENCE_STYLES.size)]

    private fun drawChild(
        ctx: StageDrawContext,
        mesh: GpuMesh,
        base: FloatArray,
        tx: Float, ty: Float, tz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        spec: Float, shine: Float,
        rotX: Float = 0f, rotY: Float = 0f, rotZ: Float = 0f
    ) {
        System.arraycopy(base, 0, childM, 0, 16)
        Matrix.translateM(childM, 0, tx, ty, tz)
        if (rotY != 0f) Matrix.rotateM(childM, 0, rotY, 0f, 1f, 0f)
        if (rotX != 0f) Matrix.rotateM(childM, 0, rotX, 1f, 0f, 0f)
        if (rotZ != 0f) Matrix.rotateM(childM, 0, rotZ, 0f, 0f, 1f)
        Matrix.scaleM(childM, 0, sx, sy, sz)
        ctx.drawMatrixMesh(mesh, childM, r, g, b, spec, shine)
    }

    /**
     * Full luxury concert pianist outfit & multi-strand 3D hair bound directly to the GLB rig.
     */
    fun drawPianistOutfitAndHair(
        ctx: StageDrawContext,
        rig: GlbRigSnapshot,
        ch: PianistCharacterPreset,
        meshes: PianistDetailMeshes,
        sphereMesh: GpuMesh,
        boxMesh: GpuMesh
    ) {
        val u = rig.scaleUnit
        val skin = ch.skinRgb
        val hair = ch.hairRgb
        val coat = ch.coatRgb
        val pants = ch.trousersRgb
        val isGown = ch == PianistCharacterPreset.CONCERT_TAILCOAT || ch == PianistCharacterPreset.MIDNIGHT_VELVET
        val isIvory = ch == PianistCharacterPreset.CONSERVATORY_IVORY
        val sx = ch.shoulderScale * 1.08f
        val torsoH = 1.18f
        val coatSpec = if (isGown) 0.28f else if (isIvory) 0.16f else 0.15f
        val coatShine = if (isGown) 30f else if (isIvory) 16f else 14f

        val tm = rig.torsoFrame

        // 1. Tailored 3D jacket / bodice shell covering the GLB torso cleanly
        drawChild(ctx, meshes.torsoMesh, tm, 0f, 0.04f, 0f, 0.62f * sx, torsoH, 0.60f, coat[0], coat[1], coat[2], coatSpec, coatShine)
        drawChild(ctx, sphereMesh, tm, 0f, torsoH * 0.36f, 0.01f, 0.56f * sx, 0.20f, 0.30f, coat[0], coat[1], coat[2], coatSpec, coatShine)

        if (!isGown) {
            val lapelColor = if (isIvory) floatArrayOf(0.11f, 0.11f, 0.14f) else floatArrayOf(coat[0] * 1.38f + 0.03f, coat[1] * 1.38f + 0.03f, coat[2] * 1.48f + 0.04f)
            val shirtColor = if (isIvory) floatArrayOf(0.12f, 0.15f, 0.22f) else floatArrayOf(0.95f, 0.94f, 0.91f)
            val lapelSpec = 0.48f
            val lapelShine = 44f
            val neckTopY = torsoH * 0.47f

            drawChild(ctx, meshes.shirtBibMesh, tm, 0f, neckTopY - 0.25f, -0.255f, 0.48f * sx, 0.60f, 0.56f, shirtColor[0], shirtColor[1], shirtColor[2], 0.12f, 12f)
            drawChild(ctx, meshes.openCollarMesh, tm, 0f, neckTopY + 0.025f, 0.01f, 0.175f, 0.11f, 0.172f, shirtColor[0], shirtColor[1], shirtColor[2], 0.14f, 12f)
            drawChild(ctx, meshes.openCollarMesh, tm, 0f, neckTopY - 0.020f, 0.018f, 0.228f, 0.128f, 0.218f, lapelColor[0], lapelColor[1], lapelColor[2], lapelSpec, lapelShine)
            drawChild(ctx, meshes.lapelLeftMesh, tm, 0f, neckTopY - 0.26f, -0.025f, 0.62f * sx, 0.66f, 0.64f, lapelColor[0], lapelColor[1], lapelColor[2], lapelSpec, lapelShine)
            drawChild(ctx, meshes.lapelRightMesh, tm, 0f, neckTopY - 0.26f, -0.025f, 0.62f * sx, 0.66f, 0.64f, lapelColor[0], lapelColor[1], lapelColor[2], lapelSpec, lapelShine)

            if (isIvory) {
                drawChild(ctx, sphereMesh, tm, 0f, neckTopY - 0.02f, -0.225f, 0.032f, 0.028f, 0.030f, 0.44f, 0.14f, 0.18f, 0.36f, 30f)
                drawChild(ctx, boxMesh, tm, 0f, neckTopY - 0.22f, -0.365f, 0.048f, 0.35f, 0.020f, 0.44f, 0.14f, 0.18f, 0.36f, 30f, rotX = -6f)
                drawChild(ctx, sphereMesh, tm, -0.16f * sx, neckTopY - 0.11f, -0.375f, 0.015f, 0.015f, 0.012f, 0.90f, 0.76f, 0.36f, 0.96f, 92f)
            } else {
                drawChild(ctx, meshes.bowTieMesh, tm, 0f, neckTopY - 0.02f, -0.215f, 0.098f, 0.052f, 0.048f, 0.05f, 0.05f, 0.07f, 0.55f, 44f)
                drawChild(ctx, sphereMesh, tm, 0f, neckTopY - 0.02f, -0.238f, 0.024f, 0.026f, 0.022f, 0.07f, 0.07f, 0.09f, 0.62f, 52f)
                for (syOff in listOf(-0.15f, -0.26f)) {
                    drawChild(ctx, sphereMesh, tm, 0f, neckTopY + syOff, -0.380f, 0.014f, 0.014f, 0.010f, 0.92f, 0.80f, 0.44f, 0.96f, 94f)
                }
            }

            val btnColor = if (isIvory) floatArrayOf(0.28f, 0.20f, 0.14f) else floatArrayOf(0.14f, 0.14f, 0.16f)
            for (by in listOf(-0.08f, -0.21f)) {
                drawChild(ctx, sphereMesh, tm, 0f, by, -0.358f, 0.023f, 0.023f, 0.014f, btnColor[0], btnColor[1], btnColor[2], 0.72f, 64f)
            }
            // Breast pocket + crisp folded white pocket square
            drawChild(ctx, boxMesh, tm, 0.23f * sx, neckTopY - 0.24f, -0.348f, 0.135f, 0.024f, 0.024f, lapelColor[0], lapelColor[1], lapelColor[2], lapelSpec, lapelShine, rotY = -18f)
            drawChild(ctx, boxMesh, tm, 0.23f * sx, neckTopY - 0.215f, -0.342f, 0.094f, 0.048f, 0.014f, 0.96f, 0.95f, 0.92f, 0.10f, 10f, rotY = -18f, rotZ = 8f)

            // Leather belt & brass buckle + lower coat drape
            drawChild(ctx, meshes.hollowCuffMesh, tm, 0f, -torsoH * 0.30f, 0.01f, 0.46f * sx, 0.062f, 0.33f, 0.07f, 0.055f, 0.05f, 0.56f, 44f)
            drawChild(ctx, boxMesh, tm, 0f, -torsoH * 0.30f, -0.325f, 0.062f, 0.050f, 0.024f, 0.88f, 0.74f, 0.36f, 0.94f, 92f)
            drawChild(ctx, meshes.hollowCuffMesh, tm, 0f, -torsoH * 0.44f, 0.04f, 0.51f * sx, 0.22f, 0.37f, coat[0], coat[1], coat[2], coatSpec, coatShine)
        } else {
            // Concert Evening Gown (Elena) or Midnight Velvet (Maya)
            val isVelvet = ch == PianistCharacterPreset.MIDNIGHT_VELVET
            val trimColor = if (isVelvet) floatArrayOf(0.84f, 0.70f, 0.38f) else floatArrayOf(0.22f, 0.19f, 0.28f)
            val neckTopY = torsoH * 0.47f
            drawChild(ctx, sphereMesh, tm, 0f, neckTopY - 0.08f, -0.10f, 0.28f * sx, 0.15f, 0.20f, skin[0], skin[1], skin[2], 0.16f, 12f)
            drawChild(ctx, meshes.openCollarMesh, tm, 0f, neckTopY - 0.08f, 0.02f, 0.40f * sx, 0.12f, 0.28f, coat[0] * 1.18f + 0.02f, coat[1] * 1.18f + 0.02f, coat[2] * 1.22f + 0.02f, 0.38f, 36f)
            drawChild(ctx, meshes.lapelLeftMesh, tm, 0f, neckTopY - 0.24f, 0.015f, 0.55f * sx, 0.46f, 0.58f, coat[0] * 1.2f + 0.02f, coat[1] * 1.2f + 0.02f, coat[2] * 1.22f + 0.02f, 0.38f, 36f)
            drawChild(ctx, meshes.lapelRightMesh, tm, 0f, neckTopY - 0.24f, 0.015f, 0.55f * sx, 0.46f, 0.58f, coat[0] * 1.2f + 0.02f, coat[1] * 1.2f + 0.02f, coat[2] * 1.22f + 0.02f, 0.38f, 36f)

            for (i in -4..4) {
                val a = i * 0.23f
                val px = sin(a) * 0.19f
                val pz = -0.19f + (1f - cos(a)) * 0.15f
                val py = neckTopY - 0.075f - cos(a * 0.9f) * 0.028f
                drawChild(ctx, sphereMesh, tm, px, py, pz, 0.017f, 0.017f, 0.017f, 0.96f, 0.94f, 0.89f, 0.92f, 96f)
            }
            drawChild(ctx, meshes.hollowCuffMesh, tm, 0f, -torsoH * 0.22f, 0.0f, 0.46f * sx, 0.095f, 0.33f, trimColor[0], trimColor[1], trimColor[2], 0.52f, 48f)
            drawChild(ctx, sphereMesh, tm, 0f, -torsoH * 0.22f, -0.335f, 0.034f, 0.030f, 0.020f, 0.92f, 0.78f, 0.40f, 0.96f, 96f)

            // Flowing pleated skirt anchored at pelvis over bench & thighs
            Matrix.setIdentityM(skirtM, 0)
            Matrix.translateM(skirtM, 0, rig.pelvisPos.x, rig.pelvisPos.y - 0.14f * u, rig.pelvisPos.z - 0.24f * u)
            Matrix.scaleM(skirtM, 0, 0.64f * sx * u, 0.82f * u, 0.80f * u)
            ctx.drawMatrixMesh(meshes.seatedSkirtMesh, skirtM, coat[0], coat[1], coat[2], coatSpec, coatShine)
        }

        // 2. Real 3D Tailored Fabric Sleeves & Hollow Dress-Shirt Cuffs (wrapping GLB arms seamlessly)
        drawSleeves(ctx, rig, meshes, sphereMesh, coat, coatSpec, coatShine, isGown, u)

        // 3. Real 3D Tailored Trousers (covering GLB thighs & shins so legs never look bare/white!)
        drawTrousers(ctx, rig, meshes, pants, u)

        // 4. Sculpted Face Features + Real Multi-Strand 3D Layered Hair on live head joint
        drawHeadFeaturesAndHair(
            ctx, rig.headFrame, meshes, sphereMesh, boxMesh, skin, hair,
            hairPreset = when (ch) {
                PianistCharacterPreset.CLASSIC_TUXEDO -> 0
                PianistCharacterPreset.CONCERT_TAILCOAT -> 2
                PianistCharacterPreset.MIDNIGHT_VELVET -> 1
                PianistCharacterPreset.CONSERVATORY_IVORY -> 3
            },
            highDetail = true
        )
    }

    /**
     * Tailored concert eveningwear blazer, sleeves, trousers, shirt collar, lapels,
     * facial features, and real 3D sculpted layered hair for every seated audience member.
     */
    fun drawAudienceOutfitAndHair(
        ctx: StageDrawContext,
        rig: GlbRigSnapshot,
        style: AudienceOutfitStyle,
        vis: Float,
        meshes: PianistDetailMeshes,
        sphereMesh: GpuMesh,
        boxMesh: GpuMesh
    ) {
        val u = rig.scaleUnit
        val j = floatArrayOf(style.jacket[0] * vis, style.jacket[1] * vis, style.jacket[2] * vis)
        val p = floatArrayOf(style.trousers[0] * vis, style.trousers[1] * vis, style.trousers[2] * vis)
        val sh = floatArrayOf(style.shirt[0] * vis, style.shirt[1] * vis, style.shirt[2] * vis)
        val ac = floatArrayOf(style.accent[0] * vis, style.accent[1] * vis, style.accent[2] * vis)
        val sk = floatArrayOf(style.skin[0] * vis, style.skin[1] * vis, style.skin[2] * vis)
        val hr = floatArrayOf(style.hair[0] * vis, style.hair[1] * vis, style.hair[2] * vis)
        val lapel = floatArrayOf((j[0] * 1.28f + 0.02f).coerceAtMost(0.95f), (j[1] * 1.28f + 0.02f).coerceAtMost(0.95f), (j[2] * 1.32f + 0.02f).coerceAtMost(0.95f))

        val tm = rig.torsoFrame
        val torsoH = 1.18f
        val neckTopY = torsoH * 0.46f

        // Real 3D blazer torso + shoulders + collar + dress shirt + lapels + tie
        drawChild(ctx, meshes.torsoMesh, tm, 0f, 0.04f, 0f, 0.65f, torsoH, 0.62f, j[0], j[1], j[2], 0.16f, 16f)
        drawChild(ctx, sphereMesh, tm, 0f, torsoH * 0.36f, 0.01f, 0.58f, 0.21f, 0.32f, j[0], j[1], j[2], 0.16f, 16f)
        drawChild(ctx, meshes.shirtBibMesh, tm, 0f, neckTopY - 0.25f, -0.26f, 0.48f, 0.58f, 0.56f, sh[0], sh[1], sh[2], 0.10f, 10f)
        drawChild(ctx, meshes.openCollarMesh, tm, 0f, neckTopY + 0.02f, 0.01f, 0.18f, 0.11f, 0.175f, sh[0], sh[1], sh[2], 0.10f, 10f)
        drawChild(ctx, meshes.openCollarMesh, tm, 0f, neckTopY - 0.02f, 0.02f, 0.23f, 0.12f, 0.22f, lapel[0], lapel[1], lapel[2], 0.26f, 22f)
        drawChild(ctx, meshes.lapelLeftMesh, tm, 0f, neckTopY - 0.25f, -0.025f, 0.62f, 0.64f, 0.64f, lapel[0], lapel[1], lapel[2], 0.26f, 22f)
        drawChild(ctx, meshes.lapelRightMesh, tm, 0f, neckTopY - 0.25f, -0.025f, 0.62f, 0.64f, 0.64f, lapel[0], lapel[1], lapel[2], 0.26f, 22f)
        drawChild(ctx, boxMesh, tm, 0f, neckTopY - 0.20f, -0.365f, 0.052f, 0.32f, 0.020f, ac[0], ac[1], ac[2], 0.32f, 26f, rotX = -5f)
        drawChild(ctx, meshes.hollowCuffMesh, tm, 0f, -torsoH * 0.38f, 0.02f, 0.51f, 0.22f, 0.38f, j[0], j[1], j[2], 0.16f, 16f)

        // Real 3D jacket sleeves + dress-shirt wrist cuffs
        for ((shP, elP, wrP) in listOf(Triple(rig.shL, rig.elL, rig.wrL), Triple(rig.shR, rig.elR, rig.wrR))) {
            ctx.drawSphere(shP, 0.155f * u, 0.155f * u, 0.155f * u, j[0], j[1], j[2], 0.16f, 16f)
            ctx.drawCustomLimb(meshes.upperLimbMesh, shP, elP, 0.138f * u, 0.138f * u, j[0], j[1], j[2], 0.16f, 16f)
            ctx.drawSphere(elP, 0.122f * u, 0.122f * u, 0.122f * u, j[0], j[1], j[2], 0.16f, 16f)
            ctx.drawCustomLimb(meshes.lowerLimbMesh, elP, wrP, 0.118f * u, 0.118f * u, j[0], j[1], j[2], 0.16f, 16f)
            val d = (wrP - elP).normalized()
            ctx.drawCustomLimb(meshes.hollowCuffMesh, wrP - d * (0.14f * u), wrP - d * (0.04f * u), 0.102f * u, 0.095f * u, sh[0], sh[1], sh[2], 0.14f, 12f)
        }

        // Real 3D tailored trousers
        drawTrousers(ctx, rig, meshes, p, u)

        // Real 3D sculpted hair + facial features (crisp mid-density for 60fps across full auditorium!)
        drawHeadFeaturesAndHair(
            ctx, rig.headFrame, meshes, sphereMesh, boxMesh, sk, hr,
            hairPreset = style.hairStyle,
            highDetail = false
        )
    }

    private fun drawSleeves(
        ctx: StageDrawContext,
        rig: GlbRigSnapshot,
        meshes: PianistDetailMeshes,
        sphereMesh: GpuMesh,
        coat: FloatArray,
        coatSpec: Float,
        coatShine: Float,
        isGown: Boolean,
        u: Float
    ) {
        val pairs = listOf(Triple(rig.shL, rig.elL, rig.wrL), Triple(rig.shR, rig.elR, rig.wrR))
        for ((shP, elP, wrP) in pairs) {
            ctx.drawSphere(shP, 0.155f * u, 0.155f * u, 0.155f * u, coat[0], coat[1], coat[2], coatSpec, coatShine)
            ctx.drawCustomLimb(meshes.upperLimbMesh, shP, elP, 0.138f * u, 0.138f * u, coat[0], coat[1], coat[2], coatSpec, coatShine)
            ctx.drawSphere(elP, 0.120f * u, 0.120f * u, 0.120f * u, coat[0], coat[1], coat[2], coatSpec, coatShine)
            val d = (wrP - elP).normalized()
            val sleeveEnd = wrP - d * (0.08f * u)
            ctx.drawCustomLimb(meshes.lowerLimbMesh, elP, sleeveEnd, 0.118f * u, 0.118f * u, coat[0], coat[1], coat[2], coatSpec, coatShine)
            if (isGown) {
                ctx.drawCustomLimb(
                    meshes.hollowCuffMesh,
                    wrP - d * (0.14f * u),
                    wrP - d * (0.06f * u),
                    0.098f * u, 0.088f * u,
                    coat[0] * 1.22f + 0.02f, coat[1] * 1.22f + 0.02f, coat[2] * 1.26f + 0.02f,
                    0.42f, 40f
                )
                ctx.drawCustomLimb(
                    meshes.hollowCuffMesh,
                    wrP - d * (0.055f * u),
                    wrP - d * (0.028f * u),
                    0.086f * u, 0.076f * u,
                    0.92f, 0.78f, 0.42f,
                    0.96f, 94f
                )
            } else {
                // Crisp white hollow dress-shirt cuff emerging neatly from tailored jacket sleeve
                ctx.drawCustomLimb(
                    meshes.hollowCuffMesh,
                    wrP - d * (0.135f * u),
                    wrP - d * (0.032f * u),
                    0.096f * u, 0.086f * u,
                    0.95f, 0.94f, 0.91f,
                    0.16f, 16f
                )
            }
        }
    }

    private fun drawTrousers(
        ctx: StageDrawContext,
        rig: GlbRigSnapshot,
        meshes: PianistDetailMeshes,
        pants: FloatArray,
        u: Float
    ) {
        ctx.drawSphere(rig.pelvisPos + Vec3(0f, -0.02f * u, 0.02f * u), 0.34f * u, 0.22f * u, 0.28f * u, pants[0], pants[1], pants[2], 0.12f, 12f)
        for ((hipP, kneeP, ankP) in listOf(Triple(rig.hipL, rig.kneeL, rig.ankleL), Triple(rig.hipR, rig.kneeR, rig.ankleR))) {
            ctx.drawCustomLimb(meshes.upperLimbMesh, hipP, kneeP, 0.172f * u, 0.172f * u, pants[0], pants[1], pants[2], 0.12f, 12f)
            ctx.drawSphere(kneeP, 0.145f * u, 0.145f * u, 0.145f * u, pants[0], pants[1], pants[2], 0.12f, 12f)
            ctx.drawCustomLimb(meshes.lowerLimbMesh, kneeP, ankP, 0.140f * u, 0.140f * u, pants[0], pants[1], pants[2], 0.12f, 12f)
        }
    }

    /**
     * Attaches natural facial features (eyes, brows, lips) and real 3D cranium-hugging hair cap
     * plus sculpted curved 3D locks directly to the GLB's live `spine_006` head frame.
     */
    private fun drawHeadFeaturesAndHair(
        ctx: StageDrawContext,
        hm: FloatArray,
        meshes: PianistDetailMeshes,
        sphereMesh: GpuMesh,
        boxMesh: GpuMesh,
        skin: FloatArray,
        hair: FloatArray,
        hairPreset: Int,
        highDetail: Boolean
    ) {
        val hairSpec = 0.34f
        val hairShine = 34f
        val hDark = floatArrayOf(hair[0] * 0.78f, hair[1] * 0.78f, hair[2] * 0.78f)
        val hLit = floatArrayOf((hair[0] * 1.24f + 0.02f).coerceAtMost(0.9f), (hair[1] * 1.22f + 0.02f).coerceAtMost(0.9f), (hair[2] * 1.20f + 0.02f).coerceAtMost(0.9f))

        // Crisp facial features hugging the GLB face surface (-Z forward inside hm!)
        for (side in listOf(-1f, 1f)) {
            drawChild(ctx, sphereMesh, hm, side * 0.088f, 0.042f, -0.228f, 0.026f, 0.016f, 0.014f, 0.96f, 0.95f, 0.93f, 0.65f, 64f)
            drawChild(ctx, sphereMesh, hm, side * 0.088f, 0.040f, -0.240f, 0.014f, 0.014f, 0.011f, 0.09f, 0.08f, 0.10f, 0.90f, 92f)
            drawChild(ctx, boxMesh, hm, side * 0.090f, 0.092f, -0.232f, 0.068f, 0.016f, 0.016f, hair[0] * 0.86f, hair[1] * 0.86f, hair[2] * 0.86f, 0.10f, 10f, rotZ = side * -8f)
        }
        // Subtle nose shade + natural lips
        drawChild(ctx, sphereMesh, hm, 0f, -0.022f, -0.246f, 0.024f, 0.040f, 0.028f, skin[0] * 0.92f, skin[1] * 0.88f, skin[2] * 0.86f, 0.16f, 12f)
        drawChild(ctx, sphereMesh, hm, 0f, -0.106f, -0.225f, 0.052f, 0.018f, 0.020f, skin[0] * 0.82f, skin[1] * 0.48f, skin[2] * 0.48f, 0.28f, 20f)

        // Base sculpted cranium-hugging hair cap (slightly proud of GLB skull so zero white scalp shows)
        drawChild(ctx, meshes.hairCapMesh, hm, 0f, 0.026f, 0.018f, 0.292f, 0.305f, 0.298f, hDark[0], hDark[1], hDark[2], hairSpec * 0.72f, 24f)

        fun lock(
            tx: Float, ty: Float, tz: Float,
            w: Float, len: Float, d: Float,
            rx: Float = 0f, ry: Float = 0f, rz: Float = 0f,
            shade: FloatArray = hair
        ) {
            drawChild(ctx, meshes.hairLockMesh, hm, tx, ty, tz, w, len, d, shade[0], shade[1], shade[2], hairSpec, hairShine, rx, ry, rz)
        }

        val crownStep = if (highDetail) 1 else 2
        val sideMax = if (highDetail) 3 else 2
        val napeStep = if (highDetail) 1 else 2

        when (hairPreset) {
            0 -> {
                // Classic side-parted concert cut
                for (i in 0..8 step crownStep) {
                    val f = (i / 8f) * 2f - 1f
                    lock(f * 0.195f, 0.312f - abs(f) * 0.055f, -0.115f + abs(f) * 0.07f, 0.068f, 0.35f - abs(f) * 0.05f, 0.105f, rx = -76f, ry = f * 18f, rz = if (f < -0.3f) -26f else 18f, shade = if (i % 2 == 0) hair else hLit)
                }
                lock(-0.11f, 0.285f, -0.155f, 0.065f, 0.16f, 0.085f, rx = -24f, ry = 180f, rz = -44f, shade = hLit)
                lock(0.03f, 0.302f, -0.165f, 0.072f, 0.17f, 0.088f, rx = -26f, ry = 180f, rz = 48f, shade = hLit)
                for (side in listOf(-1f, 1f)) {
                    for (j in 0..sideMax) {
                        lock(side * 0.232f, 0.22f - j * 0.018f, -0.05f + j * 0.08f, 0.056f, 0.24f, 0.082f, rx = -6f, ry = side * (92f - j * 14f), shade = if (j % 2 == 0) hair else hDark)
                    }
                }
                for (k in -4..4 step napeStep) {
                    val a = k * 0.22f
                    lock(sin(a) * 0.22f, 0.165f, cos(a) * 0.255f + 0.01f, 0.065f, 0.35f - abs(k) * 0.015f, 0.088f, rx = 4f, ry = a * 55f, shade = if (k % 2 == 0) hair else hDark)
                }
            }

            1 -> {
                // Shoulder-length layered wavy curls
                for (i in -4..4 step crownStep) {
                    val f = i / 4f
                    lock(f * 0.185f, 0.315f - abs(f) * 0.05f, -0.10f + abs(f) * 0.05f, 0.074f, 0.38f, 0.102f, rx = -62f, ry = f * 18f, rz = f * -10f, shade = if (i % 2 == 0) hair else hLit)
                }
                for (side in listOf(-1f, 1f)) {
                    lock(side * 0.08f, 0.285f, -0.168f, 0.054f, 0.18f, 0.072f, rx = -18f, ry = 180f, rz = side * 34f, shade = hLit)
                    for (j in 0..sideMax) {
                        val sway = if (j % 2 == 0) 10f else -8f
                        lock(side * (0.245f + (j % 2) * 0.02f), 0.19f - j * 0.015f, -0.06f + j * 0.08f, 0.068f, 0.58f + (j % 2) * 0.07f, 0.095f, rx = -8f, ry = side * (96f - j * 14f), rz = side * sway, shade = if (j % 2 == 0) hair else hDark)
                    }
                }
                for (k in -4..4 step napeStep) {
                    val a = k * 0.21f
                    lock(sin(a) * 0.245f, 0.19f, cos(a) * 0.278f + 0.01f, 0.074f, 0.62f - abs(k) * 0.02f, 0.102f, rx = -6f, ry = a * 55f, rz = if (k % 2 == 0) 7f else -7f, shade = if (k % 2 == 0) hair else hLit)
                }
            }

            2 -> {
                // Elegant updo chignon bun + gold hairpin
                for (i in -4..4 step crownStep) {
                    val f = i / 4f
                    lock(f * 0.18f, 0.305f - abs(f) * 0.048f, -0.095f + abs(f) * 0.06f, 0.068f, 0.40f, 0.088f, rx = -68f, ry = f * -24f, rz = f * 10f, shade = if (i % 2 == 0) hair else hLit)
                }
                for (side in listOf(-1f, 1f)) {
                    lock(side * 0.078f, 0.285f, -0.165f, 0.060f, 0.19f, 0.074f, rx = -14f, ry = 180f, rz = side * 44f, shade = hLit)
                    lock(side * 0.232f, 0.195f, 0.02f, 0.056f, 0.26f, 0.074f, rx = -24f, ry = side * 66f, shade = hDark)
                }
                drawChild(ctx, sphereMesh, hm, 0f, -0.06f, 0.295f, 0.145f, 0.135f, 0.125f, hair[0], hair[1], hair[2], hairSpec, hairShine)
                if (highDetail) {
                    for (bIdx in 0..5) {
                        val rad = bIdx * 60f * PI.toFloat() / 180f
                        lock(cos(rad) * 0.08f, -0.048f + sin(rad) * 0.068f, 0.345f, 0.056f, 0.175f, 0.065f, rx = 20f, ry = bIdx * 21f, rz = bIdx * 60f + 35f, shade = if (bIdx % 2 == 0) hLit else hDark)
                    }
                    drawChild(ctx, boxMesh, hm, 0.095f, -0.02f, 0.34f, 0.165f, 0.012f, 0.012f, 0.92f, 0.78f, 0.38f, 0.96f, 96f, rotZ = 28f, rotY = -18f)
                    drawChild(ctx, sphereMesh, hm, 0.162f, 0.015f, 0.355f, 0.022f, 0.022f, 0.022f, 0.96f, 0.94f, 0.90f, 0.92f, 96f)
                }
            }

            else -> {
                // Modern layered bob with curtain bangs
                for (i in -4..4 step crownStep) {
                    val f = i / 4f
                    lock(f * 0.19f, 0.312f - abs(f) * 0.052f, -0.11f + abs(f) * 0.055f, 0.068f, 0.36f, 0.098f, rx = -70f, ry = f * 16f, rz = if (f < 0.1f) -14f else 18f, shade = if (i % 2 == 0) hair else hLit)
                }
                lock(-0.115f, 0.285f, -0.162f, 0.058f, 0.22f, 0.076f, rx = -16f, ry = 180f, rz = -32f, shade = hLit)
                lock(0.082f, 0.292f, -0.168f, 0.062f, 0.20f, 0.076f, rx = -18f, ry = 180f, rz = 32f, shade = hLit)
                for (side in listOf(-1f, 1f)) {
                    for (j in 0..sideMax) {
                        lock(side * 0.236f, 0.21f - j * 0.012f, -0.07f + j * 0.08f, 0.060f, 0.40f + j * 0.03f, 0.084f, rx = 4f, ry = side * (95f - j * 15f), rz = side * -5f, shade = if (j % 2 == 0) hair else hDark)
                    }
                }
                for (k in -4..4 step napeStep) {
                    val a = k * 0.22f
                    lock(sin(a) * 0.236f, 0.18f, cos(a) * 0.268f + 0.01f, 0.068f, 0.42f - abs(k) * 0.014f, 0.092f, rx = 6f, ry = a * 55f, shade = if (k % 2 == 0) hair else hDark)
                }
            }
        }
    }
}
