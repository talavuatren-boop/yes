package com.example.ui.performance3d

import android.opengl.Matrix
import com.example.ui.hands.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bundled GPU meshes dedicated to the sculpted pianist, multi-strand 3D hair,
 * and genuine 3D layered clothing (no flat printed textures).
 */
internal class PianistDetailMeshes(
    val headMesh: GpuMesh,
    val torsoMesh: GpuMesh,
    val upperLimbMesh: GpuMesh,
    val lowerLimbMesh: GpuMesh,
    val shoeMesh: GpuMesh,
    val hairCapMesh: GpuMesh,
    val hairLockMesh: GpuMesh,
    val hollowCuffMesh: GpuMesh,
    val openCollarMesh: GpuMesh,
    val lapelLeftMesh: GpuMesh,
    val lapelRightMesh: GpuMesh,
    val shirtBibMesh: GpuMesh,
    val bowTieMesh: GpuMesh,
    val seatedSkirtMesh: GpuMesh
) {
    fun release() {
        headMesh.release()
        torsoMesh.release()
        upperLimbMesh.release()
        lowerLimbMesh.release()
        shoeMesh.release()
        hairCapMesh.release()
        hairLockMesh.release()
        hollowCuffMesh.release()
        openCollarMesh.release()
        lapelLeftMesh.release()
        lapelRightMesh.release()
        shirtBibMesh.release()
        bowTieMesh.release()
        seatedSkirtMesh.release()
    }
}

/**
 * Renders the pianist's rigid hierarchical head (sculpted face + eyes + brows + lips +
 * multi-strand 3D layered hair per preset) and genuine 3D layered clothing
 * (collars, curved beveled lapels, dress-shirt bib, 3D bow tie / slim tie, buttons,
 * pocket square, pearl necklace, pleated seated evening gown skirt, and hollow cuffs).
 */
internal object PerformancePianistHairAndOutfit {

    private val parentM = FloatArray(16)
    private val childM = FloatArray(16)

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
     * Draws the full layered 3D outfit torso anchored rigidly inside [torsoMid]'s tilted frame
     * so lapels, shirt bib, collars, ties, buttons, and pocket square never detach or Z-fight.
     */
    fun drawLayeredTorsoAndOutfit(
        ctx: StageDrawContext,
        b: BodyKinematicsState,
        ch: PianistCharacterPreset,
        meshes: PianistDetailMeshes,
        sphereMesh: GpuMesh,
        boxMesh: GpuMesh
    ) {
        val skin = ch.skinRgb
        val coat = ch.coatRgb
        val pants = ch.trousersRgb
        val isGown = ch == PianistCharacterPreset.CONCERT_TAILCOAT || ch == PianistCharacterPreset.MIDNIGHT_VELVET
        val isIvory = ch == PianistCharacterPreset.CONSERVATORY_IVORY
        val sx = ch.shoulderScale

        val torsoMid = Vec3(
            (b.pelvis.x + b.neckBase.x) * 0.5f,
            (b.pelvis.y + b.neckBase.y) * 0.5f + 0.05f,
            (b.pelvis.z + b.neckBase.z) * 0.5f
        )
        val torsoH = (b.neckBase.y - b.pelvis.y).coerceAtLeast(0.88f) + 0.22f
        val leanDegX = (b.pelvis.z - b.neckBase.z) * 34f
        val leanDegZ = -(b.neckBase.x - b.pelvis.x) * 28f

        Matrix.setIdentityM(parentM, 0)
        Matrix.translateM(parentM, 0, torsoMid.x, torsoMid.y, torsoMid.z)
        Matrix.rotateM(parentM, 0, -leanDegX, 1f, 0f, 0f)
        Matrix.rotateM(parentM, 0, leanDegZ, 0f, 0f, 1f)

        val coatSpec = if (isGown) 0.28f else if (isIvory) 0.16f else 0.15f
        val coatShine = if (isGown) 30f else if (isIvory) 16f else 14f

        // 1. Main tailored jacket/bodice shell (clean woven-free solid material — zero smeared triplanar stripes!)
        drawChild(ctx, meshes.torsoMesh, parentM, 0f, 0f, 0f, 0.55f * sx, torsoH, 0.52f, coat[0], coat[1], coat[2], coatSpec, coatShine)

        // Structured upper shoulder yoke / trapezius blend (keeps jacket silhouette broad & tailored)
        drawChild(ctx, sphereMesh, parentM, 0f, torsoH * 0.36f, 0.015f, 0.50f * sx, 0.16f, 0.25f, coat[0], coat[1], coat[2], coatSpec, coatShine)

        if (!isGown) {
            // === TAILORED 3D TUXEDO (Julian) or IVORY BLAZER (Sora) ===
            val lapelColor = if (isIvory) floatArrayOf(0.11f, 0.11f, 0.14f) else floatArrayOf(coat[0] * 1.35f, coat[1] * 1.35f, coat[2] * 1.45f)
            val shirtColor = if (isIvory) floatArrayOf(0.12f, 0.15f, 0.22f) else floatArrayOf(0.95f, 0.94f, 0.91f)
            val lapelSpec = 0.48f
            val lapelShine = 44f
            val neckTopY = torsoH * 0.46f

            // Inner dress-shirt front bib strictly recessed inside the V-opening (proud of torso at -0.315, behind lapels at -0.361)
            drawChild(ctx, meshes.shirtBibMesh, parentM, 0f, neckTopY - 0.26f, -0.225f, 0.44f * sx, 0.56f, 0.52f, shirtColor[0], shirtColor[1], shirtColor[2], 0.12f, 12f)

            // Crisp 3D open standing shirt collar wrapping neatly around the neck base (inner 0.119 > neck 0.108)
            drawChild(ctx, meshes.openCollarMesh, parentM, 0f, neckTopY + 0.025f, 0.01f, 0.152f, 0.105f, 0.148f, shirtColor[0], shirtColor[1], shirtColor[2], 0.14f, 12f)

            // Outer 3D structured jacket collar band cleanly wrapping outside shirt collar (inner 0.156 > shirt outer 0.152!)
            drawChild(ctx, meshes.openCollarMesh, parentM, 0f, neckTopY - 0.020f, 0.018f, 0.200f, 0.122f, 0.192f, lapelColor[0], lapelColor[1], lapelColor[2], lapelSpec, lapelShine)

            // Real curved thick beveled 3D satin lapels sweeping proudly in front of shirt bib & chest
            drawChild(ctx, meshes.lapelLeftMesh, parentM, 0f, neckTopY - 0.25f, -0.025f, 0.56f * sx, 0.62f, 0.58f, lapelColor[0], lapelColor[1], lapelColor[2], lapelSpec, lapelShine)
            drawChild(ctx, meshes.lapelRightMesh, parentM, 0f, neckTopY - 0.25f, -0.025f, 0.56f * sx, 0.62f, 0.58f, lapelColor[0], lapelColor[1], lapelColor[2], lapelSpec, lapelShine)

            if (isIvory) {
                // Sora: slim tailored silk tie + brushed gold lapel pin
                drawChild(ctx, sphereMesh, parentM, 0f, neckTopY - 0.03f, -0.195f, 0.030f, 0.026f, 0.028f, 0.42f, 0.14f, 0.18f, 0.36f, 30f)
                drawChild(ctx, boxMesh, parentM, 0f, neckTopY - 0.21f, -0.328f, 0.044f, 0.32f, 0.018f, 0.42f, 0.14f, 0.18f, 0.36f, 30f, rotX = -6f)
                // Gold lapel pin sitting proudly on left lapel face
                drawChild(ctx, sphereMesh, parentM, -0.148f * sx, neckTopY - 0.11f, -0.342f, 0.014f, 0.014f, 0.010f, 0.90f, 0.76f, 0.36f, 0.96f, 92f)
            } else {
                // Julian: sculpted 3D pleated silk bow tie + 2 pearl-gold shirt studs
                drawChild(ctx, meshes.bowTieMesh, parentM, 0f, neckTopY - 0.025f, -0.182f, 0.088f, 0.046f, 0.044f, 0.05f, 0.05f, 0.06f, 0.55f, 44f)
                drawChild(ctx, sphereMesh, parentM, 0f, neckTopY - 0.025f, -0.204f, 0.022f, 0.024f, 0.020f, 0.07f, 0.07f, 0.09f, 0.62f, 52f)
                for (syOff in listOf(-0.14f, -0.24f)) {
                    drawChild(ctx, sphereMesh, parentM, 0f, neckTopY + syOff, -0.344f, 0.012f, 0.012f, 0.009f, 0.92f, 0.80f, 0.44f, 0.96f, 94f)
                }
            }

            // Center jacket front buttons + crisp 3D welt breast pocket & folded pocket square
            val btnColor = if (isIvory) floatArrayOf(0.28f, 0.20f, 0.14f) else floatArrayOf(0.14f, 0.14f, 0.16f)
            for (by in listOf(-0.08f, -0.20f)) {
                drawChild(ctx, sphereMesh, parentM, 0f, by, -0.322f, 0.021f, 0.021f, 0.012f, btnColor[0], btnColor[1], btnColor[2], 0.72f, 64f)
            }
            // Left breast welt pocket + angled 3D white pocket square
            drawChild(ctx, boxMesh, parentM, 0.21f * sx, neckTopY - 0.23f, -0.312f, 0.125f, 0.022f, 0.022f, lapelColor[0], lapelColor[1], lapelColor[2], lapelSpec, lapelShine, rotY = -18f)
            drawChild(ctx, boxMesh, parentM, 0.21f * sx, neckTopY - 0.205f, -0.306f, 0.086f, 0.044f, 0.012f, 0.96f, 0.95f, 0.92f, 0.10f, 10f, rotY = -18f, rotZ = 8f)

            // Back jacket seam detail & tailored vent waist cinch so Back/3-4 views look crisp
            drawChild(ctx, boxMesh, parentM, 0f, -0.04f, 0.275f, 0.014f, torsoH * 0.72f, 0.016f, coat[0] * 0.65f, coat[1] * 0.65f, coat[2] * 0.65f, 0.08f, 8f)
            // Seated hips / upper trouser waistband
            ctx.drawSphere(
                b.pelvis + Vec3(0f, -0.02f, 0.05f),
                0.44f * sx, 0.22f, 0.36f,
                pants[0], pants[1], pants[2], 0.12f, 12f
            )
            // Crisp leather belt peeking slightly at waist
            drawChild(ctx, meshes.hollowCuffMesh, parentM, 0f, -torsoH * 0.30f, 0.01f, 0.42f * sx, 0.055f, 0.295f, 0.07f, 0.055f, 0.05f, 0.56f, 44f)
            drawChild(ctx, boxMesh, parentM, 0f, -torsoH * 0.30f, -0.288f, 0.056f, 0.046f, 0.022f, 0.88f, 0.74f, 0.36f, 0.94f, 92f)
            // Draped jacket lower hem flaring softly onto bench cushion
            drawChild(ctx, meshes.hollowCuffMesh, parentM, 0f, -torsoH * 0.42f, 0.04f, 0.47f * sx, 0.19f, 0.33f, coat[0], coat[1], coat[2], coatSpec, coatShine)
        } else {
            // === CONCERT EVENING GOWN (Elena) or MIDNIGHT VELVET (Maya) ===
            val isVelvet = ch == PianistCharacterPreset.MIDNIGHT_VELVET
            val trimColor = if (isVelvet) floatArrayOf(0.84f, 0.70f, 0.38f) else floatArrayOf(0.18f, 0.16f, 0.24f)
            val neckTopY = torsoH * 0.46f

            // Subtle collarbone skin area recessed above sculpted bodice neckline
            drawChild(ctx, sphereMesh, parentM, 0f, neckTopY - 0.08f, -0.10f, 0.25f * sx, 0.14f, 0.17f, skin[0], skin[1], skin[2], 0.16f, 12f)
            // Sculpted draped shawl/V-neckline collar wrapping shoulders & collarbone cleanly
            drawChild(ctx, meshes.openCollarMesh, parentM, 0f, neckTopY - 0.08f, 0.02f, 0.36f * sx, 0.11f, 0.25f, coat[0] * 1.18f, coat[1] * 1.18f, coat[2] * 1.18f, 0.38f, 36f)
            drawChild(ctx, meshes.lapelLeftMesh, parentM, 0f, neckTopY - 0.22f, 0.015f, 0.50f * sx, 0.42f, 0.54f, coat[0] * 1.18f, coat[1] * 1.18f, coat[2] * 1.18f, 0.38f, 36f)
            drawChild(ctx, meshes.lapelRightMesh, parentM, 0f, neckTopY - 0.22f, 0.015f, 0.50f * sx, 0.42f, 0.54f, coat[0] * 1.18f, coat[1] * 1.18f, coat[2] * 1.18f, 0.38f, 36f)

            // Individual 3D pearl necklace beads curving smoothly around the collarbone
            for (i in -4..4) {
                val a = i * 0.23f
                val px = sin(a) * 0.165f
                val pz = -0.165f + (1f - cos(a)) * 0.14f
                val py = neckTopY - 0.075f - cos(a * 0.9f) * 0.026f
                drawChild(ctx, sphereMesh, parentM, px, py, pz, 0.015f, 0.015f, 0.015f, 0.96f, 0.94f, 0.89f, 0.92f, 96f)
            }

            // Contoured pleated satin waist sash + delicate metallic buckle clasp
            drawChild(ctx, meshes.hollowCuffMesh, parentM, 0f, -torsoH * 0.22f, 0.0f, 0.42f * sx, 0.085f, 0.29f, trimColor[0], trimColor[1], trimColor[2], 0.52f, 48f)
            drawChild(ctx, sphereMesh, parentM, 0f, -torsoH * 0.22f, -0.295f, 0.030f, 0.026f, 0.018f, 0.92f, 0.78f, 0.40f, 0.96f, 96f)

            // Flowing pleated 3D concert gown skirt draping from waist over bench cushion & knees
            Matrix.setIdentityM(childM, 0)
            Matrix.translateM(childM, 0, b.pelvis.x, b.pelvis.y - 0.18f, b.pelvis.z - 0.26f)
            Matrix.scaleM(childM, 0, 0.58f * sx, 0.78f, 0.76f)
            ctx.drawMatrixMesh(meshes.seatedSkirtMesh, childM, coat[0], coat[1], coat[2], coatSpec, coatShine)
        }
    }

    /**
     * Draws the pianist's rigid head (sculpted cranium, ears, eyes, irises, brows, lips)
     * plus sculpted cranium-hugging hair cap & layered 3D curved hair locks per character preset.
     */
    fun drawHeadAndSculptedHair(
        ctx: StageDrawContext,
        b: BodyKinematicsState,
        ch: PianistCharacterPreset,
        meshes: PianistDetailMeshes,
        sphereMesh: GpuMesh,
        boxMesh: GpuMesh
    ) {
        val skin = ch.skinRgb
        val hair = ch.hairRgb
        val yawDeg = (b.headYawRad * 180f / PI.toFloat()).coerceIn(-28f, 28f)
        val pitchDeg = (b.headPitchRad * 180f / PI.toFloat()).coerceIn(-8f, 26f)

        // Smooth neck anchored cleanly from collar into skull base
        ctx.drawLimb(
            b.neckBase + Vec3(0f, -0.06f, 0.01f),
            b.headCenter + Vec3(0f, -0.10f, 0.02f),
            0.108f, skin[0], skin[1], skin[2], 0.16f, 12f, tapered = true
        )

        Matrix.setIdentityM(parentM, 0)
        Matrix.translateM(parentM, 0, b.headCenter.x, b.headCenter.y, b.headCenter.z)
        Matrix.rotateM(parentM, 0, yawDeg, 0f, 1f, 0f)
        Matrix.rotateM(parentM, 0, pitchDeg, 1f, 0f, 0f)

        // Sculpted human head mesh
        drawChild(ctx, meshes.headMesh, parentM, 0f, 0f, 0f, 0.238f, 0.258f, 0.248f, skin[0], skin[1], skin[2], 0.16f, 12f)

        // Ears anchored rigidly to head frame
        for (side in listOf(-1f, 1f)) {
            drawChild(ctx, sphereMesh, parentM, side * 0.204f, -0.012f, 0.015f, 0.036f, 0.072f, 0.042f, skin[0] * 0.92f, skin[1] * 0.88f, skin[2] * 0.88f, 0.15f, 10f)
        }

        // Eyes (sclera + iris), sculpted curved eyebrows, and natural lips (move rigidly with head!)
        for (side in listOf(-1f, 1f)) {
            drawChild(ctx, sphereMesh, parentM, side * 0.072f, 0.025f, -0.208f, 0.023f, 0.014f, 0.012f, 0.95f, 0.94f, 0.92f, 0.65f, 64f)
            drawChild(ctx, sphereMesh, parentM, side * 0.072f, 0.024f, -0.217f, 0.012f, 0.012f, 0.010f, 0.10f, 0.08f, 0.09f, 0.90f, 92f)
            drawChild(ctx, boxMesh, parentM, side * 0.074f, 0.068f, -0.210f, 0.058f, 0.014f, 0.014f, hair[0] * 0.88f, hair[1] * 0.88f, hair[2] * 0.88f, 0.10f, 10f, rotZ = side * -8f)
        }
        drawChild(ctx, sphereMesh, parentM, 0f, -0.114f, -0.208f, 0.046f, 0.016f, 0.018f, skin[0] * 0.82f, skin[1] * 0.50f, skin[2] * 0.50f, 0.28f, 20f)

        // === REAL 3D SCULPTED LAYERED HAIR (base cranium cap + 26-34 curved ridged locks) ===
        val hairSpec = 0.34f
        val hairShine = 36f
        val hDark = floatArrayOf(hair[0] * 0.78f, hair[1] * 0.78f, hair[2] * 0.78f)
        val hLit = floatArrayOf((hair[0] * 1.24f).coerceAtMost(0.9f), (hair[1] * 1.22f).coerceAtMost(0.9f), (hair[2] * 1.20f).coerceAtMost(0.9f))

        // Cranium-hugging base volume so zero bald scalp peeks between sculpted locks
        drawChild(ctx, meshes.hairCapMesh, parentM, 0f, 0.012f, 0.008f, 0.242f, 0.262f, 0.252f, hDark[0], hDark[1], hDark[2], hairSpec * 0.7f, 24f)

        fun lock(
            tx: Float, ty: Float, tz: Float,
            w: Float, len: Float, d: Float,
            rx: Float = 0f, ry: Float = 0f, rz: Float = 0f,
            shade: FloatArray = hair
        ) {
            drawChild(ctx, meshes.hairLockMesh, parentM, tx, ty, tz, w, len, d, shade[0], shade[1], shade[2], hairSpec, hairShine, rx, ry, rz)
        }

        when (ch) {
            PianistCharacterPreset.CLASSIC_TUXEDO -> {
                // Julian: Classic swept-back side-parted concert cut with layered crown volume & tapered nape
                for (i in 0..8) {
                    val f = (i / 8f) * 2f - 1f // -1..+1 left-to-right across crown
                    val px = f * 0.165f
                    val pz = -0.105f + abs(f) * 0.06f
                    val py = 0.262f - abs(f) * 0.048f
                    val sweep = if (f < -0.3f) -26f else 18f
                    lock(px, py, pz, 0.056f, 0.30f - abs(f) * 0.05f, 0.088f, rx = -76f, ry = f * 18f, rz = sweep, shade = if (i % 2 == 0) hair else hLit)
                }
                // Textured front wave sweeping elegantly off the forehead
                lock(-0.115f, 0.238f, -0.132f, 0.052f, 0.14f, 0.072f, rx = -22f, ry = 180f, rz = -42f, shade = hLit)
                lock(-0.045f, 0.258f, -0.145f, 0.062f, 0.15f, 0.076f, rx = -26f, ry = 180f, rz = 46f, shade = hair)
                lock(0.035f, 0.256f, -0.142f, 0.060f, 0.14f, 0.072f, rx = -24f, ry = 180f, rz = 50f, shade = hLit)
                lock(0.115f, 0.232f, -0.122f, 0.050f, 0.13f, 0.068f, rx = -18f, ry = 180f, rz = 52f, shade = hair)

                // Sculpted side locks & tapered sideburns framing ears
                for (side in listOf(-1f, 1f)) {
                    for (j in 0..3) {
                        val pz = -0.05f + j * 0.068f
                        lock(side * 0.196f, 0.185f - j * 0.015f, pz, 0.046f, 0.20f + (if (j == 0) -0.03f else 0.03f), 0.068f, rx = -6f, ry = side * (92f - j * 14f), rz = 0f, shade = if (j % 2 == 0) hair else hDark)
                    }
                }
                // Layered back nape locks tapering neatly toward collar
                for (k in -4..4) {
                    val a = k * 0.22f
                    val tx = sin(a) * 0.185f
                    val tz = cos(a) * 0.215f + 0.01f
                    lock(tx, 0.14f, tz, 0.054f, 0.30f - abs(k) * 0.014f, 0.074f, rx = 4f, ry = a * 55f, rz = 0f, shade = if (k % 2 == 0) hair else hDark)
                }
            }

            PianistCharacterPreset.CONCERT_TAILCOAT -> {
                // Elena: Smooth side-swept updo with sculpted twisted low chignon bun & loose temple wisps
                for (i in -4..4) {
                    val f = i / 4f
                    lock(f * 0.15f, 0.26f - abs(f) * 0.04f, -0.08f + abs(f) * 0.05f, 0.058f, 0.34f, 0.075f, rx = -68f, ry = f * -24f, rz = f * 10f, shade = if (i % 2 == 0) hair else hLit)
                }
                // Graceful parted side-swept bangs hugging temples
                for (side in listOf(-1f, 1f)) {
                    lock(side * 0.065f, 0.245f, -0.140f, 0.052f, 0.16f, 0.062f, rx = -14f, ry = 180f, rz = side * 44f, shade = hLit)
                    // Delicate loose curled face-framing wisp past each temple
                    lock(side * 0.182f, 0.145f, -0.085f, 0.026f, 0.24f, 0.036f, rx = 6f, ry = side * 120f, rz = side * -6f, shade = hair)
                    lock(side * 0.194f, 0.165f, 0.02f, 0.048f, 0.22f, 0.062f, rx = -24f, ry = side * 66f, rz = 0f, shade = hDark)
                }
                // Multi-layered low chignon bun at the nape + gold/pearl decorative hairpin
                drawChild(ctx, sphereMesh, parentM, 0f, -0.06f, 0.255f, 0.125f, 0.115f, 0.105f, hair[0], hair[1], hair[2], hairSpec, hairShine)
                for (bIdx in 0..5) {
                    val ang = bIdx * 60f
                    val rad = ang * PI.toFloat() / 180f
                    lock(cos(rad) * 0.068f, -0.045f + sin(rad) * 0.058f, 0.295f, 0.048f, 0.15f, 0.056f, rx = 20f, ry = ang * 0.35f, rz = ang + 35f, shade = if (bIdx % 2 == 0) hLit else hDark)
                }
                // Subtle gold hairpin & pearl tip accented on the bun
                drawChild(ctx, boxMesh, parentM, 0.08f, -0.02f, 0.29f, 0.14f, 0.010f, 0.010f, 0.92f, 0.78f, 0.38f, 0.96f, 96f, rotZ = 28f, rotY = -18f)
                drawChild(ctx, sphereMesh, parentM, 0.138f, 0.012f, 0.305f, 0.018f, 0.018f, 0.018f, 0.96f, 0.94f, 0.90f, 0.92f, 96f)
            }

            PianistCharacterPreset.MIDNIGHT_VELVET -> {
                // Maya: Lush shoulder-length layered wavy curls cascading past cheeks & shoulders
                for (i in -4..4) {
                    val f = i / 4f
                    lock(f * 0.155f, 0.268f - abs(f) * 0.042f, -0.085f + abs(f) * 0.045f, 0.062f, 0.32f, 0.088f, rx = -62f, ry = f * 18f, rz = f * -10f, shade = if (i % 2 == 0) hair else hLit)
                }
                // Soft curly parted forehead tendrils
                for (side in listOf(-1f, 1f)) {
                    lock(side * 0.068f, 0.242f, -0.142f, 0.044f, 0.15f, 0.060f, rx = -18f, ry = 180f, rz = side * 34f, shade = hLit)
                    // Flowing voluminous layered shoulder waves on both sides
                    for (j in 0..4) {
                        val pz = -0.06f + j * 0.064f
                        val sway = if (j % 2 == 0) 10f else -8f
                        lock(side * (0.205f + (j % 2) * 0.018f), 0.16f - j * 0.012f, pz, 0.056f, 0.50f + (j % 2) * 0.06f, 0.082f, rx = -8f, ry = side * (96f - j * 14f), rz = side * sway, shade = if (j % 2 == 0) hair else hDark)
                    }
                }
                // Full wavy back layers draping onto upper back
                for (k in -5..5) {
                    val a = k * 0.19f
                    val tx = sin(a) * 0.205f
                    val tz = cos(a) * 0.235f + 0.01f
                    lock(tx, 0.16f, tz, 0.062f, 0.54f - abs(k) * 0.018f, 0.086f, rx = -6f, ry = a * 55f, rz = (if (k % 2 == 0) 7f else -7f), shade = if (k % 2 == 0) hair else hLit)
                }
            }

            PianistCharacterPreset.CONSERVATORY_IVORY -> {
                // Sora: Modern textured layered bob with soft off-center curtain bangs & cheek-hugging locks
                for (i in -4..4) {
                    val f = i / 4f
                    lock(f * 0.16f, 0.264f - abs(f) * 0.044f, -0.095f + abs(f) * 0.05f, 0.058f, 0.31f, 0.084f, rx = -70f, ry = f * 16f, rz = if (f < 0.1f) -14f else 18f, shade = if (i % 2 == 0) hair else hLit)
                }
                // Expressive layered curtain bangs framing forehead
                lock(-0.105f, 0.238f, -0.138f, 0.048f, 0.19f, 0.064f, rx = -16f, ry = 180f, rz = -32f, shade = hLit)
                lock(-0.032f, 0.252f, -0.148f, 0.050f, 0.16f, 0.062f, rx = -18f, ry = 180f, rz = -22f, shade = hair)
                lock(0.052f, 0.250f, -0.145f, 0.052f, 0.17f, 0.064f, rx = -18f, ry = 180f, rz = 32f, shade = hLit)
                lock(0.125f, 0.232f, -0.128f, 0.048f, 0.20f, 0.062f, rx = -14f, ry = 180f, rz = 38f, shade = hair)
                // Cheek-framing textured bob side locks
                for (side in listOf(-1f, 1f)) {
                    for (j in 0..3) {
                        val pz = -0.07f + j * 0.070f
                        lock(side * 0.198f, 0.18f - j * 0.01f, pz, 0.052f, 0.34f + j * 0.025f, 0.072f, rx = 4f, ry = side * (95f - j * 15f), rz = side * -5f, shade = if (j % 2 == 0) hair else hDark)
                    }
                }
                // Neat layered bob back curving under softly at nape
                for (k in -4..4) {
                    val a = k * 0.22f
                    val tx = sin(a) * 0.198f
                    val tz = cos(a) * 0.228f + 0.01f
                    lock(tx, 0.15f, tz, 0.058f, 0.36f - abs(k) * 0.012f, 0.078f, rx = 6f, ry = a * 55f, rz = 0f, shade = if (k % 2 == 0) hair else hDark)
                }
            }
        }
    }
}
