package com.example.ui.performance3d

import com.example.music.model.Hand
import com.example.ui.hands.Hand3DKinematics
import com.example.ui.hands.Vec3
import kotlin.math.PI
import kotlin.math.sin

/**
 * High-detail procedural renderer for:
 * - Curved Concert Grand Piano (hollow double-rim, spruce soundboard, cast-iron gold harp,
 *   cross-strung copper bass + steel treble strings, tuning pins, dampers, sheet music,
 *   hinged lid + brass hinges, Steinway spade legs + dual brass casters, sculpted pedal lyre)
 * - Studio Upright Piano (molded upper/lower panels, crown cornice, rounded pilasters, casters)
 * - Tufted leather concert bench with brass adjustment knobs
 * - Anatomically sculpted articulated human pianist (jaw/brow/nose head, eyes, lips, character-specific
 *   hairstyles, tailored blazer lapels + bow tie OR evening gown, head rotation tracking hands!)
 */
internal object PerformancePianoAndPianistRenderer {

    fun drawGrandPiano(
        ctx: StageDrawContext,
        grandBodyMesh: GpuMesh,
        grandRimMesh: GpuMesh,
        grandLidMesh: GpuMesh,
        f: PianoFinish,
        lidDeg: Float,
        sustain: Float,
        sostenuto: Float,
        soft: Float
    ) {
        // Lower solid belly + deep hollow curved upper rim cavity
        ctx.drawModelMesh(grandBodyMesh, 0f, 0f, 0f, 1f, 1f, 1f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawModelMesh(grandRimMesh, 0f, 0.0f, 0f, 1f, 1f, 1f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)

        // Textured Spruce Soundboard sitting *inside* the hollow curved rim
        ctx.drawBox(
            -0.66f, 0.068f, -1.96f, 2.74f, 0.020f, 2.98f,
            0.92f, 0.86f, 0.72f, 0.36f, 28f,
            texId = ctx.textures.soundboardTex, texScaleU = 1.6f, texScaleV = 1.6f
        )
        // Gold Cast-Iron Harp Plate frame & sculpted radiating ribs
        ctx.drawBox(-0.62f, 0.088f, -1.04f, 3.36f, 0.032f, 0.48f, 0.78f, 0.62f, 0.25f, 0.92f, 92f)
        ctx.drawBox(-1.42f, 0.094f, -2.32f, 0.16f, 0.042f, 2.86f, 0.80f, 0.64f, 0.26f, 0.92f, 90f)
        ctx.drawBox(-0.72f, 0.094f, -2.14f, 0.14f, 0.042f, 2.55f, 0.80f, 0.64f, 0.26f, 0.92f, 90f)
        ctx.drawBox(0.02f, 0.094f, -1.78f, 0.14f, 0.042f, 1.98f, 0.80f, 0.64f, 0.26f, 0.92f, 90f)
        // Curved maple soundboard bridge strip
        ctx.drawBox(-0.56f, 0.104f, -2.85f, 2.1f, 0.032f, 0.09f, 0.48f, 0.30f, 0.16f, 0.38f, 32f, rotY = -28f)
        // Pinblock + rows of glinting chrome tuning pins
        ctx.drawBox(-0.34f, 0.105f, -0.88f, 3.56f, 0.018f, 0.28f, 0.72f, 0.56f, 0.22f, 0.88f, 84f)
        for (px in 0 until 24) {
            val tx = -1.96f + px * 0.148f
            ctx.drawBox(tx, 0.125f, -0.86f, 0.018f, 0.036f, 0.018f, 0.86f, 0.88f, 0.92f, 0.96f, 96f)
            ctx.drawBox(tx + 0.04f, 0.125f, -0.94f, 0.018f, 0.036f, 0.018f, 0.86f, 0.88f, 0.92f, 0.96f, 96f)
        }
        // Fine steel treble strings fan
        for (i in 0 until 22) {
            val sx = -1.16f + i * 0.135f
            val szLen = (2.75f - i * 0.088f).coerceAtLeast(1.10f)
            ctx.drawBox(sx, 0.112f, -0.96f - szLen * 0.48f, 0.008f, 0.008f, szLen, 0.90f, 0.90f, 0.94f, 0.95f, 98f)
        }
        // Overstrung diagonal copper-wound bass strings sweeping across upper harp
        for (i in 0 until 10) {
            val bx = -1.86f + i * 0.095f
            ctx.drawBox(bx + 0.44f, 0.128f, -2.35f, 0.013f, 0.013f, 2.86f, 0.78f, 0.48f, 0.24f, 0.94f, 92f, rotY = -18f)
        }
        // Crimson hitch-pin felt ribbon & row of dark felt dampers
        ctx.drawBox(-0.22f, 0.118f, -1.04f, 3.68f, 0.022f, 0.07f, 0.56f, 0.07f, 0.09f, 0.08f, 10f)
        for (d in 0 until 18) {
            val dx = -1.78f + d * 0.18f
            ctx.drawBox(dx, 0.145f, -1.18f, 0.11f, 0.036f, 0.06f, 0.08f, 0.07f, 0.08f, 0.10f, 8f)
        }

        // Keybed slab + sculpted side cheek blocks + beveled fallboard + keyslip (aligned with z=0.00..0.56 keywell)
        ctx.drawBox(0f, -0.14f, 0.28f, 4.68f, 0.18f, 0.72f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawBox(0f, -0.055f, 0.62f, 4.68f, 0.048f, 0.065f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        for (side in listOf(-1f, 1f)) {
            ctx.drawBox(side * 2.26f, 0.04f, 0.27f, 0.17f, 0.28f, 0.70f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
            ctx.drawSphere(Vec3(side * 2.26f, 0.06f, 0.62f), 0.085f, 0.14f, 0.12f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        }
        // Rounded open fallboard + red felt key ribbon + embossed gold logo decal
        ctx.drawBox(0f, 0.15f, -0.06f, 4.42f, 0.30f, 0.12f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawBox(0f, 0.012f, -0.005f, 4.32f, 0.028f, 0.036f, 0.62f, 0.06f, 0.08f, 0.08f, 8f)
        ctx.drawBox(0f, 0.135f, 0.006f, 0.56f, 0.040f, 0.014f, 0.90f, 0.74f, 0.36f, 0.96f, 96f)

        // Sculpted Music Desk + Textured Open Sheet Music + Brass Page Holders
        ctx.drawBox(0f, 0.52f, -0.26f, 2.22f, 0.58f, 0.036f, f.baseR * 1.12f, f.baseG * 1.12f, f.baseB * 1.12f, f.specularStrength * 0.85f, f.shininess, rotX = -18f)
        ctx.drawBox(0f, 0.26f, -0.15f, 2.28f, 0.038f, 0.16f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawSheetMusicPages(ctx, 0f, 0.54f, -0.225f, -18f)

        // Hinged Glossy Grand Lid + Brass Hinges + Prop Stick + Clasp
        for (hz in listOf(-0.85f, -2.05f, -3.25f)) {
            ctx.drawBox(-2.32f, 0.165f, hz, 0.065f, 0.046f, 0.20f, 0.88f, 0.72f, 0.32f, 0.94f, 94f)
        }
        ctx.drawModelMesh(
            grandLidMesh,
            tx = 0f, ty = 0.16f, tz = 0f,
            sx = 1f, sy = 1f, sz = 1f,
            r = f.baseR, g = f.baseG, b = f.baseB,
            spec = f.specularStrength, shine = f.shininess,
            rotZ = lidDeg,
            pivotX = -2.32f
        )
        if (lidDeg > 2f) {
            val rad = lidDeg * PI.toFloat() / 180f
            val stickH = sin(rad) * 3.16f
            val topX = 1.55f - stickH * 0.18f
            val topY = 0.14f + stickH
            ctx.drawLimb(Vec3(1.55f, 0.12f, -1.05f), Vec3(topX, topY, -1.05f), 0.034f, f.baseR, f.baseG, f.baseB, 0.72f, 64f, tapered = true)
            ctx.drawSphere(Vec3(topX, topY, -1.05f), 0.042f, 0.042f, 0.042f, 0.88f, 0.72f, 0.34f, 0.94f, 92f)
        }

        // 3 Sculpted Steinway Spade Legs + Mounting Blocks + Brass Socket Cups + Dual Brass Casters
        for ((lx, lz) in listOf(-1.95f to -0.15f, 1.95f to -0.15f, -1.25f to -3.85f)) {
            ctx.drawSoftShadow(lx, -1.262f, lz, 0.44f, 0.44f, alpha = 0.62f)
            ctx.drawBox(lx, -0.34f, lz, 0.32f, 0.22f, 0.32f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
            ctx.drawBox(lx, -0.45f, lz, 0.26f, 0.05f, 0.26f, 0.86f, 0.70f, 0.32f, 0.92f, 90f)
            ctx.drawLimb(Vec3(lx, -0.46f, lz), Vec3(lx, -1.08f, lz), 0.128f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess, tapered = true)
            // Brass ferrule socket & wheel caster fork
            ctx.drawLimb(Vec3(lx, -1.08f, lz), Vec3(lx, -1.18f, lz), 0.088f, 0.88f, 0.72f, 0.32f, 0.95f, 96f)
            ctx.drawSphere(Vec3(lx - 0.042f, -1.225f, lz), 0.025f, 0.052f, 0.052f, 0.88f, 0.72f, 0.34f, 0.95f, 96f)
            ctx.drawSphere(Vec3(lx + 0.042f, -1.225f, lz), 0.025f, 0.052f, 0.052f, 0.88f, 0.72f, 0.34f, 0.95f, 96f)
        }

        // Pedal Lyre + Diagonal Stabilizer Braces + Brass Dowel Rods + 3 Animated Pedals
        ctx.drawBox(0f, -1.18f, 0.02f, 1.04f, 0.16f, 0.30f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawBox(0f, -1.18f, 0.172f, 0.82f, 0.09f, 0.02f, 0.86f, 0.70f, 0.34f, 0.92f, 90f)
        for (sx in listOf(-0.40f, 0.40f)) {
            ctx.drawLimb(Vec3(sx, -0.22f, 0.02f), Vec3(sx, -1.18f, 0.02f), 0.052f, f.baseR, f.baseG, f.baseB, 0.68f, 58f)
            // Classic rear diagonal lyre brace rods
            ctx.drawLimb(Vec3(sx, -1.14f, -0.06f), Vec3(sx * 1.15f, -0.24f, -0.88f), 0.024f, f.baseR, f.baseG, f.baseB, 0.65f, 50f)
        }
        for (rx in listOf(-0.22f, 0f, 0.22f)) {
            ctx.drawLimb(Vec3(rx, -0.20f, 0.02f), Vec3(rx, -1.14f, 0.02f), 0.015f, 0.86f, 0.70f, 0.32f, 0.94f, 94f)
        }
        drawPedals(ctx, 0.16f, sustain, sostenuto, soft)
    }

    fun drawUprightPiano(
        ctx: StageDrawContext,
        f: PianoFinish,
        sustain: Float,
        sostenuto: Float,
        soft: Float
    ) {
        // Main vertical soundboard cabinet + layered crown cornice lid
        ctx.drawBox(0f, 0.48f, -1.16f, 4.68f, 3.48f, 1.08f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawBox(0f, 2.24f, -1.14f, 4.84f, 0.08f, 1.22f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawBox(0f, 2.30f, -1.14f, 4.72f, 0.05f, 1.16f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        // Brass top hinge strip
        ctx.drawBox(0f, 2.20f, -0.58f, 4.32f, 0.024f, 0.02f, 0.86f, 0.70f, 0.32f, 0.92f, 90f)
        // Sculpted upper & lower recessed molding panels
        ctx.drawBox(0f, 1.16f, -0.60f, 4.18f, 1.38f, 0.04f, f.baseR * 1.16f + 0.015f, f.baseG * 1.16f + 0.015f, f.baseB * 1.16f + 0.015f, f.specularStrength, f.shininess)
        for (px in listOf(-1.35f, 0f, 1.35f)) {
            ctx.drawBox(px, 1.16f, -0.578f, 1.10f, 1.06f, 0.025f, f.baseR * 0.92f, f.baseG * 0.92f, f.baseB * 0.92f, f.specularStrength, f.shininess)
        }
        // Keybed, cheek blocks, keyslip, red felt & logo decal (aligned with z=0.00..0.56 keywell)
        ctx.drawBox(0f, -0.14f, 0.26f, 4.68f, 0.18f, 0.68f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawBox(0f, -0.055f, 0.57f, 4.68f, 0.048f, 0.06f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        for (side in listOf(-1f, 1f)) {
            ctx.drawBox(side * 2.26f, 0.04f, 0.26f, 0.17f, 0.28f, 0.66f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        }
        ctx.drawBox(0f, 0.012f, -0.005f, 4.32f, 0.028f, 0.036f, 0.62f, 0.06f, 0.08f, 0.08f, 8f)
        ctx.drawBox(0f, 0.16f, -0.596f, 0.54f, 0.040f, 0.016f, 0.90f, 0.74f, 0.36f, 0.96f, 96f)
        // Music ledge + open textured sheet music
        ctx.drawBox(0f, 0.36f, -0.52f, 2.86f, 0.05f, 0.18f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawSheetMusicPages(ctx, 0f, 0.72f, -0.535f, -8f)
        // Sculpted front leg pilasters + brass ferrules & casters
        for (lx in listOf(-2.06f, 2.06f)) {
            ctx.drawSoftShadow(lx, -1.262f, -0.06f, 0.34f, 0.34f, alpha = 0.58f)
            ctx.drawBox(lx, -0.74f, -0.06f, 0.20f, 1.06f, 0.28f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
            ctx.drawLimb(Vec3(lx, -1.18f, -0.06f), Vec3(lx, -1.25f, -0.06f), 0.072f, 0.88f, 0.72f, 0.32f, 0.94f, 96f)
        }
        // Lower brass pedal plate trim
        ctx.drawBox(0f, -1.12f, -0.60f, 1.12f, 0.20f, 0.03f, 0.84f, 0.68f, 0.30f, 0.92f, 90f)
        drawPedals(ctx, 0.10f, sustain, sostenuto, soft)
    }

    private fun drawSheetMusicPages(ctx: StageDrawContext, cx: Float, cy: Float, cz: Float, tiltDeg: Float) {
        for (side in listOf(-0.42f, 0.42f)) {
            ctx.drawBox(
                cx + side, cy, cz, 0.78f, 0.94f, 0.016f,
                0.98f, 0.96f, 0.92f, 0.08f, 8f,
                texId = ctx.textures.sheetMusicTex, texScaleU = 1f, texScaleV = 1f,
                rotX = tiltDeg
            )
        }
        // Brass page-retainer clips at bottom edge
        for (clipX in listOf(-0.62f, 0.62f)) {
            ctx.drawBox(cx + clipX, cy - 0.30f, cz + 0.06f, 0.045f, 0.14f, 0.024f, 0.86f, 0.70f, 0.32f, 0.92f, 90f, rotX = tiltDeg)
        }
    }

    private fun drawPedals(ctx: StageDrawContext, baseZ: Float, sustain: Float, sostenuto: Float, soft: Float) {
        val br = 0.88f; val bg = 0.72f; val bb = 0.32f
        ctx.drawBox(-0.22f, -1.20f - soft * 0.045f, baseZ, 0.085f, 0.030f, 0.32f, br, bg, bb, 0.96f, 98f)
        ctx.drawBox(0.0f, -1.20f - sostenuto * 0.045f, baseZ, 0.085f, 0.030f, 0.32f, br, bg, bb, 0.96f, 98f)
        ctx.drawBox(0.22f, -1.20f - sustain * 0.045f, baseZ, 0.085f, 0.030f, 0.32f, br, bg, bb, 0.96f, 98f)
    }

    fun drawConcertBench(ctx: StageDrawContext, f: PianoFinish, benchZ: Float) {
        ctx.drawSoftShadow(0f, -1.261f, benchZ, 1.55f, 0.88f, alpha = 0.58f)
        // Tufted dark leather cushion + subtle button dimples
        ctx.drawBox(0f, -0.34f, benchZ, 2.02f, 0.12f, 0.92f, 0.08f, 0.07f, 0.09f, 0.44f, 32f, texId = ctx.textures.fabricTex, texScaleU = 3f, texScaleV = 2f)
        for (bx in listOf(-0.62f, 0f, 0.62f)) {
            for (bz in listOf(-0.20f, 0.20f)) {
                ctx.drawSphere(Vec3(bx, -0.278f, benchZ + bz), 0.028f, 0.012f, 0.028f, 0.04f, 0.04f, 0.05f, 0.55f, 40f)
            }
        }
        // Lacquer frame skirt + side brass height-adjustment knobs
        ctx.drawBox(0f, -0.44f, benchZ, 1.92f, 0.09f, 0.84f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        for (side in listOf(-1f, 1f)) {
            ctx.drawLimb(Vec3(side * 0.96f, -0.44f, benchZ), Vec3(side * 1.06f, -0.44f, benchZ), 0.058f, 0.12f, 0.12f, 0.14f, 0.68f, 52f)
            ctx.drawSphere(Vec3(side * 1.07f, -0.44f, benchZ), 0.024f, 0.042f, 0.042f, 0.88f, 0.72f, 0.34f, 0.92f, 92f)
        }
        for ((lx, lz) in listOf(-0.84f to -0.32f, 0.84f to -0.32f, -0.84f to 0.32f, 0.84f to 0.32f)) {
            ctx.drawLimb(Vec3(lx, -0.48f, benchZ + lz), Vec3(lx, -1.21f, benchZ + lz), 0.072f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess, tapered = true)
            ctx.drawLimb(Vec3(lx, -1.21f, benchZ + lz), Vec3(lx, -1.27f, benchZ + lz), 0.058f, 0.86f, 0.70f, 0.32f, 0.94f, 94f)
        }
    }

    fun drawKeyboardKeys(
        ctx: StageDrawContext,
        frame: PerformanceFrameState,
        colorMode: FallingNoteColorMode,
        showKeyGlow: Boolean
    ) {
        val keybedW = Hand3DKinematics.KEYBED_WIDTH
        val zBack = Hand3DKinematics.KEYBED_Z_BACK
        val zFrontW = Hand3DKinematics.KEYBED_Z_FRONT
        val zBackB = Hand3DKinematics.BLACK_KEY_Z_BACK
        val zFrontB = Hand3DKinematics.BLACK_KEY_Z_FRONT
        val lenW = zFrontW - zBack
        val lenB = zFrontB - zBackB

        for (k in frame.keys) {
            if (k.isBlack) continue
            val depth = frame.keyPressDepths.getOrElse(k.midi) { 0f }
            val dipY = depth * Hand3DKinematics.KEY_PRESS_DIP_Y
            val cx = ((k.xFraction + k.widthFraction * 0.5f) - 0.5f) * keybedW
            val kw = (k.widthFraction * keybedW * 0.92f).coerceAtLeast(0.02f)
            val isRight = frame.activeMidiHands[k.midi] == Hand.RIGHT
            val tint = NoteRibbonColors.colorFor(k.midi, isRight, colorMode)
            val lit = depth > 0.08f
            val r = if (lit) tint[0] else 0.96f
            val g = if (lit) tint[1] else 0.94f
            val b = if (lit) tint[2] else 0.90f
            val em = if (lit && showKeyGlow) depth * 0.85f else 0f
            ctx.drawBox(cx, -0.04f - dipY, (zBack + zFrontW) * 0.5f, kw, 0.08f, lenW, r, g, b, 0.62f, 54f, emissive = em)
        }
        for (k in frame.keys) {
            if (!k.isBlack) continue
            val depth = frame.keyPressDepths.getOrElse(k.midi) { 0f }
            val dipY = depth * Hand3DKinematics.BLACK_KEY_PRESS_DIP_Y
            val cx = ((k.xFraction + k.widthFraction * 0.5f) - 0.5f) * keybedW
            val kw = (k.widthFraction * keybedW * 0.96f).coerceAtLeast(0.016f)
            val isRight = frame.activeMidiHands[k.midi] == Hand.RIGHT
            val tint = NoteRibbonColors.colorFor(k.midi, isRight, colorMode)
            val lit = depth > 0.08f
            // Crisp satin-ebony sides + slightly lighter glossy top playing cap so raised black keys pop cleanly against dark fallboards
            val bodyR = if (lit) tint[0] * 0.78f else 0.065f
            val bodyG = if (lit) tint[1] * 0.78f else 0.065f
            val bodyB = if (lit) tint[2] * 0.78f else 0.082f
            val capR = if (lit) tint[0] * 0.96f else 0.115f
            val capG = if (lit) tint[1] * 0.96f else 0.115f
            val capB = if (lit) tint[2] * 0.96f else 0.138f
            val em = if (lit && showKeyGlow) depth * 0.92f else 0f
            val cz = (zBackB + zFrontB) * 0.5f
            // Lower black-key stem (y: 0.002 .. 0.064 at rest)
            ctx.drawBox(cx, 0.033f - dipY, cz, kw, 0.062f, lenB, bodyR, bodyG, bodyB, 0.64f, 52f, emissive = em * 0.8f)
            // Tapered glossy upper cap (top surface exactly at BLACK_KEY_TOP_Y = 0.078f at rest, 0.040f pressed)
            ctx.drawBox(cx, 0.069f - dipY, cz - 0.010f, kw * 0.78f, 0.018f, lenB * 0.92f, capR, capG, capB, 0.90f, 84f, emissive = em)
        }
    }

    /**
     * Draws luminous 3D falling note bars descending strictly onto the exact pressed piano keys,
     * plus upward fading colored light ribbons when keys are pressed.
     */
    fun drawFallingNotesAndRibbons(
        ctx: StageDrawContext,
        frame: PerformanceFrameState,
        showFallingNotes: Boolean,
        showKeyGlowRibbons: Boolean,
        colorMode: FallingNoteColorMode
    ) {
        if (!showFallingNotes && !showKeyGlowRibbons) return

        val keybedW = 4.30f
        val hitY = 0.085f
        val zRibbon = 0.04f
        val speedY = 0.68f // vertical world units per beat
        val maxFallH = 3.95f
        val keyByMidi = frame.keys.associateBy { it.midi }

        // Subtle luminous hit-line rail hovering along the keybed rear edge
        if (showFallingNotes) {
            ctx.drawGlowRibbon(0f, hitY + 0.01f, zRibbon, keybedW + 0.06f, 0.026f, 0.14f, 0.96f, 0.84f, 0.52f, 0.42f, 0.25f)
        }

        // 1. Falling MIDI note bars descending cleanly to each exact key
        if (showFallingNotes) {
            for (n in frame.fallingNotes) {
                val k = keyByMidi[n.midi] ?: continue
                val cx = ((k.xFraction + k.widthFraction * 0.5f) - 0.5f) * keybedW
                val kw = (k.widthFraction * keybedW * (if (k.isBlack) 0.78f else 0.82f)).coerceAtLeast(0.018f)
                val bottomBeat = n.beatsUntilHit.coerceAtLeast(0f)
                val topBeat = (n.beatsUntilHit + n.durationBeats).coerceAtMost(6.0f)
                val y0 = (hitY + bottomBeat * speedY).coerceAtMost(hitY + maxFallH)
                val y1 = (hitY + topBeat * speedY).coerceAtMost(hitY + maxFallH)
                val h = (y1 - y0).coerceAtLeast(0.06f)
                if (y0 >= hitY + maxFallH - 0.02f) continue

                val col = NoteRibbonColors.colorFor(n.midi, n.hand == Hand.RIGHT, colorMode)
                val velBoost = 0.70f + (n.velocity / 127f) * 0.30f
                val zPos = if (k.isBlack) 0.14f else 0.28f
                // Outer soft translucent neon aura
                ctx.drawGlowRibbon(
                    cx, y0 + h * 0.5f, zPos,
                    kw * 1.18f, h + 0.02f, 0.13f,
                    col[0], col[1], col[2],
                    alphaBottom = 0.46f * velBoost, alphaTop = 0.30f * velBoost
                )
                // Bright inner solid-looking core note bar
                ctx.drawGlowRibbon(
                    cx, y0 + h * 0.5f, zPos,
                    kw * 0.82f, h, 0.075f,
                    (col[0] * 0.85f + 0.15f), (col[1] * 0.85f + 0.15f), (col[2] * 0.85f + 0.15f),
                    alphaBottom = 0.90f * velBoost, alphaTop = 0.72f * velBoost
                )
            }
        }

        // 2. Active key-hit glow ribbons & vertical fading light columns on pressed keys
        if (showKeyGlowRibbons) {
            for (k in frame.keys) {
                val depth = frame.keyPressDepths.getOrElse(k.midi) { 0f }
                if (depth < 0.06f) continue
                val cx = ((k.xFraction + k.widthFraction * 0.5f) - 0.5f) * keybedW
                val kw = (k.widthFraction * keybedW * 0.95f).coerceAtLeast(0.02f)
                val isRight = frame.activeMidiHands[k.midi] == Hand.RIGHT
                val col = NoteRibbonColors.colorFor(k.midi, isRight, colorMode)
                val zPos = if (k.isBlack) 0.14f else 0.28f
                val beamH = 1.05f + depth * 0.95f

                // Bright contact flare right across the pressed key
                ctx.drawGlowRibbon(
                    cx, 0.078f, zPos + 0.06f,
                    kw * 1.35f, 0.12f, if (k.isBlack) 0.34f else 0.54f,
                    col[0] * 0.75f + 0.25f, col[1] * 0.75f + 0.25f, col[2] * 0.75f + 0.25f,
                    alphaBottom = 0.88f * depth, alphaTop = 0.28f * depth
                )
                // Soft upward fading color ribbon beam
                ctx.drawGlowRibbon(
                    cx, hitY + beamH * 0.5f, zPos,
                    kw * 1.08f, beamH, 0.16f,
                    col[0], col[1], col[2],
                    alphaBottom = 0.62f * depth, alphaTop = 0.0f
                )
            }
        }
    }

    fun drawPianistBody(
        ctx: StageDrawContext,
        b: BodyKinematicsState,
        ch: PianistCharacterPreset,
        headMesh: GpuMesh,
        torsoMesh: GpuMesh,
        upperLimbMesh: GpuMesh,
        lowerLimbMesh: GpuMesh,
        shoeMesh: GpuMesh
    ) {
        val skin = ch.skinRgb; val hair = ch.hairRgb; val coat = ch.coatRgb; val pants = ch.trousersRgb
        val isGown = ch == PianistCharacterPreset.CONCERT_TAILCOAT || ch == PianistCharacterPreset.MIDNIGHT_VELVET
        val sx = ch.shoulderScale

        // 1. Anatomically sculpted tailored torso (fuller chest, natural upper back, broad trapezius/shoulders)
        val torsoMid = Vec3(
            (b.pelvis.x + b.neckBase.x) * 0.5f,
            (b.pelvis.y + b.neckBase.y) * 0.5f + 0.05f,
            (b.pelvis.z + b.neckBase.z) * 0.5f
        )
        val torsoH = (b.neckBase.y - b.pelvis.y).coerceAtLeast(0.88f) + 0.22f
        val leanDegX = (b.pelvis.z - b.neckBase.z) * 34f
        val leanDegZ = -(b.neckBase.x - b.pelvis.x) * 28f
        ctx.drawModelMesh(
            torsoMesh,
            tx = torsoMid.x, ty = torsoMid.y, tz = torsoMid.z,
            sx = 0.56f * sx, sy = torsoH, sz = 0.54f,
            r = coat[0], g = coat[1], b = coat[2],
            spec = if (isGown) 0.24f else 0.14f, shine = if (isGown) 24f else 14f,
            rotX = -leanDegX, rotZ = leanDegZ,
            texId = ctx.textures.fabricTex, texScaleU = 2f, texScaleV = 2f
        )
        // Smooth shoulder-slope trapezius bridge so neck & jacket shoulders look seamlessly human
        ctx.drawSphere(
            b.neckBase + Vec3(0f, -0.10f, 0.02f),
            0.49f * sx, 0.16f, 0.24f,
            coat[0], coat[1], coat[2],
            0.14f, 14f,
            texId = ctx.textures.fabricTex, texScale = 2f
        )
        // Pelvis / seated hips + natural coat tail resting smoothly onto bench cushion
        ctx.drawSphere(
            b.pelvis + Vec3(0f, -0.02f, 0.05f),
            0.44f * sx, 0.22f, 0.36f,
            if (isGown) coat[0] else pants[0],
            if (isGown) coat[1] else pants[1],
            if (isGown) coat[2] else pants[2],
            0.14f, 14f
        )

        // Tailored collar, white shirt V-front & bow-tie (or elegant evening gown neckline)
        if (!isGown) {
            ctx.drawBox(b.neckBase.x, b.neckBase.y - 0.18f, b.neckBase.z - 0.21f, 0.24f, 0.34f, 0.07f, 0.94f, 0.92f, 0.88f, 0.10f, 10f, rotX = -leanDegX)
            ctx.drawSphere(b.neckBase + Vec3(0f, -0.02f, 0.01f), 0.145f, 0.095f, 0.145f, 0.94f, 0.92f, 0.88f, 0.10f, 10f)
            // Classic satin jacket collar wrapping cleanly around back of neck
            ctx.drawSphere(b.neckBase + Vec3(0f, -0.04f, 0.055f), 0.162f, 0.092f, 0.142f, coat[0] * 1.12f, coat[1] * 1.12f, coat[2] * 1.12f, 0.22f, 20f)
            ctx.drawBox(b.neckBase.x, b.neckBase.y - 0.06f, b.neckBase.z - 0.175f, 0.14f, 0.045f, 0.036f, 0.04f, 0.04f, 0.05f, 0.60f, 48f)
            for (side in listOf(-1f, 1f)) {
                ctx.drawBox(b.neckBase.x + side * 0.12f, b.neckBase.y - 0.24f, b.neckBase.z - 0.23f, 0.10f, 0.40f, 0.045f, coat[0] * 1.15f, coat[1] * 1.15f, coat[2] * 1.15f, 0.32f, 30f, rotZ = side * -18f, rotX = -leanDegX)
            }
            ctx.drawSphere(Vec3(torsoMid.x, torsoMid.y - 0.08f, torsoMid.z - 0.29f), 0.022f, 0.022f, 0.014f, 0.88f, 0.72f, 0.36f, 0.94f, 92f)
            ctx.drawBox(torsoMid.x + 0.20f, torsoMid.y + 0.18f, torsoMid.z - 0.28f, 0.080f, 0.028f, 0.016f, 0.92f, 0.90f, 0.88f, 0.12f, 12f)
        } else {
            ctx.drawSphere(b.neckBase + Vec3(0f, -0.09f, -0.17f), 0.019f, 0.019f, 0.019f, 0.95f, 0.92f, 0.86f, 0.92f, 96f)
            for (dx in listOf(-0.075f, -0.038f, 0.038f, 0.075f)) {
                ctx.drawSphere(b.neckBase + Vec3(dx, -0.075f, -0.155f + kotlin.math.abs(dx) * 0.24f), 0.015f, 0.015f, 0.015f, 0.95f, 0.92f, 0.86f, 0.92f, 96f)
            }
            ctx.drawSphere(b.neckBase + Vec3(0f, -0.09f, -0.13f), 0.27f * sx, 0.13f, 0.15f, skin[0], skin[1], skin[2], 0.20f, 14f)
        }

        // 2. Natural thicker sculpted neck & anatomically proportioned head + soft realistic hair
        ctx.drawLimb(b.neckBase + Vec3(0f, -0.08f, 0.01f), b.headCenter + Vec3(0f, -0.10f, 0.02f), 0.118f, skin[0], skin[1], skin[2], 0.16f, 12f, tapered = true)
        val yawDeg = (b.headYawRad * 180f / PI.toFloat()).coerceIn(-28f, 28f)
        val pitchDeg = (b.headPitchRad * 180f / PI.toFloat()).coerceIn(-8f, 26f)

        ctx.drawModelMesh(
            headMesh,
            tx = b.headCenter.x, ty = b.headCenter.y, tz = b.headCenter.z,
            sx = 0.238f, sy = 0.258f, sz = 0.248f,
            r = skin[0], g = skin[1], b = skin[2],
            spec = 0.16f, shine = 12f,
            rotX = pitchDeg, rotY = yawDeg
        )
        // Ears
        for (side in listOf(-1f, 1f)) {
            ctx.drawSphere(
                b.headCenter + Vec3(side * 0.204f, -0.012f, 0.015f),
                0.036f, 0.072f, 0.042f,
                skin[0] * 0.92f, skin[1] * 0.88f, skin[2] * 0.88f, 0.16f, 10f,
                rotY = yawDeg
            )
        }
        // Subtle eyes (sclera + dark iris), natural eyebrows, and muted lip tint
        for (side in listOf(-1f, 1f)) {
            ctx.drawSphere(b.headCenter + Vec3(side * 0.072f, 0.025f, -0.210f), 0.023f, 0.014f, 0.012f, 0.95f, 0.94f, 0.92f, 0.65f, 64f, rotX = pitchDeg, rotY = yawDeg)
            ctx.drawSphere(b.headCenter + Vec3(side * 0.072f, 0.024f, -0.218f), 0.012f, 0.012f, 0.010f, 0.10f, 0.08f, 0.09f, 0.90f, 92f, rotX = pitchDeg, rotY = yawDeg)
            ctx.drawBox(b.headCenter.x + side * 0.074f, b.headCenter.y + 0.068f, b.headCenter.z - 0.212f, 0.058f, 0.014f, 0.014f, hair[0] * 0.9f, hair[1] * 0.9f, hair[2] * 0.9f, 0.10f, 10f, rotZ = side * 8f)
        }
        ctx.drawSphere(b.headCenter + Vec3(0f, -0.114f, -0.210f), 0.046f, 0.016f, 0.018f, skin[0] * 0.82f, skin[1] * 0.50f, skin[2] * 0.50f, 0.28f, 20f, rotX = pitchDeg, rotY = yawDeg)

        // Matte layered hairstyles wrapping crown, temples, sideburns & nape cleanly (no shiny egg helmet!)
        ctx.drawSphere(b.headCenter + Vec3(0f, 0.088f, 0.026f), 0.242f, 0.228f, 0.256f, hair[0], hair[1], hair[2], 0.16f, 14f, rotX = pitchDeg, rotY = yawDeg)
        ctx.drawSphere(b.headCenter + Vec3(0f, -0.04f, 0.118f), 0.210f, 0.196f, 0.168f, hair[0], hair[1], hair[2], 0.14f, 12f, rotX = pitchDeg, rotY = yawDeg)
        for (side in listOf(-1f, 1f)) {
            ctx.drawSphere(b.headCenter + Vec3(side * 0.172f, 0.032f, 0.058f), 0.088f, 0.148f, 0.152f, hair[0], hair[1], hair[2], 0.15f, 14f, rotX = pitchDeg, rotY = yawDeg)
        }
        when (ch) {
            PianistCharacterPreset.CONCERT_TAILCOAT -> {
                ctx.drawSphere(b.headCenter + Vec3(-0.155f, 0.04f, -0.02f), 0.125f, 0.175f, 0.145f, hair[0], hair[1], hair[2], 0.18f, 16f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0.155f, 0.04f, -0.02f), 0.125f, 0.175f, 0.145f, hair[0], hair[1], hair[2], 0.18f, 16f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0f, -0.06f, 0.24f), 0.132f, 0.132f, 0.116f, hair[0], hair[1], hair[2], 0.18f, 16f, rotX = pitchDeg, rotY = yawDeg)
            }
            PianistCharacterPreset.MIDNIGHT_VELVET -> {
                ctx.drawSphere(b.headCenter + Vec3(-0.18f, -0.01f, 0.04f), 0.132f, 0.22f, 0.165f, hair[0], hair[1], hair[2], 0.16f, 14f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0.18f, -0.01f, 0.04f), 0.132f, 0.22f, 0.165f, hair[0], hair[1], hair[2], 0.16f, 14f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0f, -0.08f, 0.16f), 0.205f, 0.195f, 0.155f, hair[0], hair[1], hair[2], 0.15f, 14f, rotX = pitchDeg, rotY = yawDeg)
            }
            else -> {
                // Soft swept-back crown & neat tapered back neckline
                ctx.drawSphere(b.headCenter + Vec3(0f, 0.155f, -0.055f), 0.208f, 0.120f, 0.192f, hair[0], hair[1], hair[2], 0.18f, 16f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0f, -0.10f, 0.115f), 0.158f, 0.125f, 0.132f, hair[0], hair[1], hair[2], 0.14f, 12f, rotX = pitchDeg, rotY = yawDeg)
            }
        }

        // 3. Fuller Tailored Upper Arms & Rounded Deltoid Shoulders
        for ((sh, el) in listOf(b.leftShoulder to b.leftElbow, b.rightShoulder to b.rightElbow)) {
            ctx.drawSphere(sh, 0.182f, 0.174f, 0.182f, coat[0], coat[1], coat[2], 0.14f, 14f, texId = ctx.textures.fabricTex, texScale = 2f)
            ctx.drawCustomLimb(upperLimbMesh, sh, el, 0.162f, 0.156f, coat[0], coat[1], coat[2], 0.14f, 14f, texId = ctx.textures.fabricTex, texScale = 2f)
            ctx.drawSphere(el, 0.128f, 0.128f, 0.128f, coat[0], coat[1], coat[2], 0.14f, 14f)
        }

        // 4. Fuller Tailored Suit Trousers & Sleek Concert Dress Shoes grounded on Pedals
        for ((hip, knee, ankle, toe) in listOf(
            Quad(b.leftHip, b.leftKnee, b.leftAnkle, b.leftToe),
            Quad(b.rightHip, b.rightKnee, b.rightAnkle, b.rightToe)
        )) {
            ctx.drawSphere(hip, 0.182f, 0.164f, 0.186f, pants[0], pants[1], pants[2], 0.12f, 12f)
            ctx.drawCustomLimb(upperLimbMesh, hip, knee, 0.188f, 0.180f, pants[0], pants[1], pants[2], 0.13f, 12f, texId = ctx.textures.fabricTex, texScale = 2f)
            ctx.drawSphere(knee, 0.136f, 0.136f, 0.138f, pants[0], pants[1], pants[2], 0.13f, 12f)
            ctx.drawCustomLimb(lowerLimbMesh, knee, ankle, 0.142f, 0.136f, pants[0], pants[1], pants[2], 0.13f, 12f, texId = ctx.textures.fabricTex, texScale = 2f)
            ctx.drawSphere(ankle, 0.088f, 0.088f, 0.092f, pants[0], pants[1], pants[2], 0.12f, 12f)
            val midShoe = Vec3((ankle.x + toe.x) * 0.5f, (ankle.y + toe.y) * 0.5f - 0.025f, (ankle.z + toe.z) * 0.5f)
            val pitchShoe = ((ankle.y - toe.y) * 85f).coerceIn(-12f, 22f)
            ctx.drawModelMesh(
                shoeMesh,
                tx = midShoe.x, ty = midShoe.y, tz = midShoe.z,
                sx = 0.25f, sy = 0.24f, sz = 0.64f,
                r = 0.045f, g = 0.042f, b = 0.052f,
                spec = 0.85f, shine = 78f,
                rotX = pitchShoe
            )
            ctx.drawSoftShadow(midShoe.x, -1.260f, midShoe.z, 0.25f, 0.42f, alpha = 0.48f)
        }
    }

    private data class Quad<T>(val a: T, val b: T, val c: T, val d: T)
}
