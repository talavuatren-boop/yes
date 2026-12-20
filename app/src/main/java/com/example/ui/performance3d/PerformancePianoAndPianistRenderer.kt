package com.example.ui.performance3d

import com.example.music.model.Hand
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

        // Keybed slab + sculpted side cheek blocks + beveled fallboard + keyslip
        ctx.drawBox(0f, -0.14f, 0.06f, 4.68f, 0.18f, 1.34f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawBox(0f, -0.055f, 0.69f, 4.68f, 0.048f, 0.065f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        for (side in listOf(-1f, 1f)) {
            ctx.drawBox(side * 2.26f, 0.04f, 0.05f, 0.17f, 0.28f, 1.32f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
            ctx.drawSphere(Vec3(side * 2.26f, 0.06f, 0.62f), 0.085f, 0.14f, 0.12f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        }
        // Rounded open fallboard + red felt key ribbon + embossed gold logo decal
        ctx.drawBox(0f, 0.15f, -0.66f, 4.42f, 0.30f, 0.12f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawBox(0f, 0.012f, -0.61f, 4.32f, 0.028f, 0.036f, 0.62f, 0.06f, 0.08f, 0.08f, 8f)
        ctx.drawBox(0f, 0.135f, -0.594f, 0.56f, 0.040f, 0.014f, 0.90f, 0.74f, 0.36f, 0.96f, 96f)

        // Sculpted Music Desk + Textured Open Sheet Music + Brass Page Holders
        ctx.drawBox(0f, 0.52f, -0.82f, 2.22f, 0.58f, 0.036f, f.baseR * 1.12f, f.baseG * 1.12f, f.baseB * 1.12f, f.specularStrength * 0.85f, f.shininess, rotX = -18f)
        ctx.drawBox(0f, 0.26f, -0.71f, 2.28f, 0.038f, 0.16f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawSheetMusicPages(ctx, 0f, 0.54f, -0.785f, -18f)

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
        // Keybed, cheek blocks, keyslip, red felt & logo decal
        ctx.drawBox(0f, -0.14f, -0.02f, 4.68f, 0.18f, 1.24f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        ctx.drawBox(0f, -0.055f, 0.57f, 4.68f, 0.048f, 0.06f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        for (side in listOf(-1f, 1f)) {
            ctx.drawBox(side * 2.26f, 0.04f, -0.04f, 0.17f, 0.28f, 1.20f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        }
        ctx.drawBox(0f, 0.012f, -0.61f, 4.32f, 0.028f, 0.036f, 0.62f, 0.06f, 0.08f, 0.08f, 8f)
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
        val keybedW = 4.30f
        val zBack = -0.62f
        val zFrontW = 0.56f
        val zFrontB = 0.14f
        val lenW = zFrontW - zBack
        val lenB = zFrontB - zBack

        for (k in frame.keys) {
            if (k.isBlack) continue
            val depth = frame.keyPressDepths.getOrElse(k.midi) { 0f }
            val dipY = depth * 0.048f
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
            val dipY = depth * 0.038f
            val cx = ((k.xFraction + k.widthFraction * 0.5f) - 0.5f) * keybedW
            val kw = (k.widthFraction * keybedW * 0.94f).coerceAtLeast(0.015f)
            val isRight = frame.activeMidiHands[k.midi] == Hand.RIGHT
            val tint = NoteRibbonColors.colorFor(k.midi, isRight, colorMode)
            val lit = depth > 0.08f
            val r = if (lit) tint[0] * 0.94f else 0.055f
            val g = if (lit) tint[1] * 0.94f else 0.055f
            val b = if (lit) tint[2] * 0.94f else 0.070f
            val em = if (lit && showKeyGlow) depth * 0.92f else 0f
            ctx.drawBox(cx, 0.042f - dipY, (zBack + zFrontB) * 0.5f, kw, 0.072f, lenB, r, g, b, 0.78f, 72f, emissive = em)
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
        val zRibbon = -0.34f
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
                val zPos = if (k.isBlack) -0.44f else -0.26f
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
                val zPos = if (k.isBlack) -0.42f else -0.22f
                val beamH = 1.05f + depth * 0.95f

                // Bright contact flare right across the pressed key
                ctx.drawGlowRibbon(
                    cx, 0.065f, zPos + 0.08f,
                    kw * 1.35f, 0.12f, if (k.isBlack) 0.58f else 0.96f,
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

        // 1. Anatomically sculpted tailored torso (wide shoulders -> cinched waist -> flared coat/gown hem)
        val torsoMid = Vec3(
            (b.pelvis.x + b.neckBase.x) * 0.5f,
            (b.pelvis.y + b.neckBase.y) * 0.5f + 0.04f,
            (b.pelvis.z + b.neckBase.z) * 0.5f
        )
        val torsoH = (b.neckBase.y - b.pelvis.y).coerceAtLeast(0.85f) + 0.16f
        val leanDegX = -(b.pelvis.z - b.neckBase.z) * 32f
        val leanDegZ = -(b.neckBase.x - b.pelvis.x) * 28f
        ctx.drawModelMesh(
            torsoMesh,
            tx = torsoMid.x, ty = torsoMid.y, tz = torsoMid.z,
            sx = 0.48f * sx, sy = torsoH, sz = 0.44f,
            r = coat[0], g = coat[1], b = coat[2],
            spec = if (isGown) 0.28f else 0.18f, shine = if (isGown) 28f else 18f,
            rotX = leanDegX, rotZ = leanDegZ,
            texId = ctx.textures.fabricTex, texScaleU = 2f, texScaleV = 2f
        )
        // Pelvis / seated coat tail drape on bench
        ctx.drawSphere(
            b.pelvis + Vec3(0f, -0.02f, 0.05f),
            0.39f * sx, 0.19f, 0.30f,
            if (isGown) coat[0] else pants[0],
            if (isGown) coat[1] else pants[1],
            if (isGown) coat[2] else pants[2],
            0.16f, 16f
        )

        // Tailored collar, white shirt V-front & bow-tie (or elegant evening gown neckline)
        if (!isGown) {
            // Crisp white shirt front + collar
            ctx.drawBox(b.neckBase.x, b.neckBase.y - 0.18f, b.neckBase.z - 0.19f, 0.22f, 0.32f, 0.06f, 0.94f, 0.92f, 0.88f, 0.12f, 12f, rotX = leanDegX)
            ctx.drawSphere(b.neckBase + Vec3(0f, -0.02f, 0.01f), 0.125f, 0.085f, 0.125f, 0.94f, 0.92f, 0.88f, 0.12f, 12f)
            // Classic black satin bow-tie & jacket notch lapels
            ctx.drawBox(b.neckBase.x, b.neckBase.y - 0.06f, b.neckBase.z - 0.155f, 0.13f, 0.042f, 0.036f, 0.04f, 0.04f, 0.05f, 0.65f, 52f)
            for (side in listOf(-1f, 1f)) {
                ctx.drawBox(b.neckBase.x + side * 0.11f, b.neckBase.y - 0.22f, b.neckBase.z - 0.21f, 0.09f, 0.38f, 0.04f, coat[0] * 1.15f, coat[1] * 1.15f, coat[2] * 1.15f, 0.38f, 36f, rotZ = side * -18f, rotX = leanDegX)
            }
            // Subtle champagne-gold jacket button at waist & pocket square
            ctx.drawSphere(Vec3(torsoMid.x, torsoMid.y - 0.08f, torsoMid.z - 0.24f), 0.020f, 0.020f, 0.014f, 0.88f, 0.72f, 0.36f, 0.94f, 92f)
            ctx.drawBox(torsoMid.x + 0.18f, torsoMid.y + 0.18f, torsoMid.z - 0.23f, 0.075f, 0.026f, 0.016f, 0.92f, 0.90f, 0.88f, 0.12f, 12f)
        } else {
            // Subtle pearl necklace accent along collarbone for gown presets
            ctx.drawSphere(b.neckBase + Vec3(0f, -0.09f, -0.15f), 0.018f, 0.018f, 0.018f, 0.95f, 0.92f, 0.86f, 0.92f, 96f)
            for (dx in listOf(-0.07f, -0.036f, 0.036f, 0.07f)) {
                ctx.drawSphere(b.neckBase + Vec3(dx, -0.075f, -0.14f + kotlin.math.abs(dx) * 0.22f), 0.014f, 0.014f, 0.014f, 0.95f, 0.92f, 0.86f, 0.92f, 96f)
            }
            // Draped exposed shoulders / upper décolleté
            ctx.drawSphere(b.neckBase + Vec3(0f, -0.09f, -0.12f), 0.24f * sx, 0.12f, 0.13f, skin[0], skin[1], skin[2], 0.24f, 18f)
        }

        // 2. Sculpted Neck & Anatomically Rotating Head + Eyes + Brows + Lips + Character Hairstyle
        ctx.drawLimb(b.neckBase + Vec3(0f, -0.04f, 0f), b.headCenter + Vec3(0f, -0.10f, 0.01f), 0.092f, skin[0], skin[1], skin[2], 0.22f, 16f, tapered = true)
        val yawDeg = (b.headYawRad * 180f / PI.toFloat()).coerceIn(-28f, 28f)
        val pitchDeg = (b.headPitchRad * 180f / PI.toFloat()).coerceIn(-8f, 28f)

        // Sculpted anatomical head mesh (nose, brow, jaw, cheekbones baked into geometry!)
        ctx.drawModelMesh(
            headMesh,
            tx = b.headCenter.x, ty = b.headCenter.y, tz = b.headCenter.z,
            sx = 0.225f, sy = 0.245f, sz = 0.235f,
            r = skin[0], g = skin[1], b = skin[2],
            spec = 0.22f, shine = 18f,
            rotX = pitchDeg, rotY = yawDeg
        )
        // Ears
        for (side in listOf(-1f, 1f)) {
            ctx.drawSphere(
                b.headCenter + Vec3(side * 0.195f, -0.015f, 0.015f),
                0.036f, 0.068f, 0.038f,
                skin[0] * 0.92f, skin[1] * 0.88f, skin[2] * 0.88f, 0.2f, 14f,
                rotY = yawDeg
            )
        }
        // Subtle eyes (sclera + dark iris), eyebrows, and muted natural lip tint facing -Z
        for (side in listOf(-1f, 1f)) {
            ctx.drawSphere(b.headCenter + Vec3(side * 0.068f, 0.025f, -0.198f), 0.022f, 0.014f, 0.012f, 0.95f, 0.94f, 0.92f, 0.65f, 64f, rotX = pitchDeg, rotY = yawDeg)
            ctx.drawSphere(b.headCenter + Vec3(side * 0.068f, 0.024f, -0.206f), 0.012f, 0.012f, 0.010f, 0.10f, 0.08f, 0.09f, 0.90f, 92f, rotX = pitchDeg, rotY = yawDeg)
            ctx.drawBox(b.headCenter.x + side * 0.070f, b.headCenter.y + 0.064f, b.headCenter.z - 0.202f, 0.056f, 0.013f, 0.012f, hair[0] * 0.9f, hair[1] * 0.9f, hair[2] * 0.9f, 0.14f, 12f, rotZ = side * 8f)
        }
        ctx.drawSphere(b.headCenter + Vec3(0f, -0.108f, -0.198f), 0.044f, 0.016f, 0.018f, skin[0] * 0.84f, skin[1] * 0.52f, skin[2] * 0.52f, 0.34f, 28f, rotX = pitchDeg, rotY = yawDeg)

        // Character-Specific Multi-Volume Hairstyles
        ctx.drawSphere(b.headCenter + Vec3(0f, 0.098f, 0.028f), 0.228f, 0.215f, 0.244f, hair[0], hair[1], hair[2], 0.38f, 36f, rotX = pitchDeg, rotY = yawDeg)
        when (ch) {
            PianistCharacterPreset.CONCERT_TAILCOAT -> {
                // Elena: elegant parted side waves + low concert chignon bun
                ctx.drawSphere(b.headCenter + Vec3(-0.14f, 0.06f, -0.02f), 0.12f, 0.16f, 0.14f, hair[0], hair[1], hair[2], 0.42f, 38f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0.14f, 0.06f, -0.02f), 0.12f, 0.16f, 0.14f, hair[0], hair[1], hair[2], 0.42f, 38f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0f, -0.04f, 0.23f), 0.125f, 0.125f, 0.11f, hair[0], hair[1], hair[2], 0.42f, 38f, rotX = pitchDeg, rotY = yawDeg)
            }
            PianistCharacterPreset.MIDNIGHT_VELVET -> {
                // Maya: voluminous sculpted curls framing the face & neck
                ctx.drawSphere(b.headCenter + Vec3(-0.17f, 0.01f, 0.04f), 0.125f, 0.21f, 0.16f, hair[0], hair[1], hair[2], 0.36f, 28f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0.17f, 0.01f, 0.04f), 0.125f, 0.21f, 0.16f, hair[0], hair[1], hair[2], 0.36f, 28f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0f, -0.06f, 0.16f), 0.19f, 0.18f, 0.14f, hair[0], hair[1], hair[2], 0.34f, 26f, rotX = pitchDeg, rotY = yawDeg)
            }
            else -> {
                // Julian / Sora: tailored brushed-back waves & clean tapered nape
                ctx.drawSphere(b.headCenter + Vec3(0f, 0.16f, -0.06f), 0.195f, 0.11f, 0.18f, hair[0], hair[1], hair[2], 0.42f, 36f, rotX = pitchDeg, rotY = yawDeg)
                ctx.drawSphere(b.headCenter + Vec3(0f, -0.02f, 0.135f), 0.192f, 0.175f, 0.145f, hair[0], hair[1], hair[2], 0.34f, 30f, rotX = pitchDeg, rotY = yawDeg)
            }
        }

        // 3. Sculpted Upper Arms & Shoulders (smooth muscle taper + rounded deltoids)
        for ((sh, el) in listOf(b.leftShoulder to b.leftElbow, b.rightShoulder to b.rightElbow)) {
            ctx.drawSphere(sh, 0.145f, 0.142f, 0.145f, coat[0], coat[1], coat[2], 0.20f, 20f, texId = ctx.textures.fabricTex, texScale = 2f)
            ctx.drawCustomLimb(upperLimbMesh, sh, el, 0.126f, 0.126f, coat[0], coat[1], coat[2], 0.18f, 18f, texId = ctx.textures.fabricTex, texScale = 2f)
            ctx.drawSphere(el, 0.096f, 0.096f, 0.096f, coat[0], coat[1], coat[2], 0.18f, 18f)
        }

        // 4. Sculpted Legs & Sleek Concert Dress Shoes grounded on Pedals
        for ((hip, knee, ankle, toe) in listOf(
            Quad(b.leftHip, b.leftKnee, b.leftAnkle, b.leftToe),
            Quad(b.rightHip, b.rightKnee, b.rightAnkle, b.rightToe)
        )) {
            ctx.drawSphere(hip, 0.148f, 0.132f, 0.15f, pants[0], pants[1], pants[2], 0.14f, 14f)
            ctx.drawCustomLimb(upperLimbMesh, hip, knee, 0.152f, 0.146f, pants[0], pants[1], pants[2], 0.15f, 14f, texId = ctx.textures.fabricTex, texScale = 2f)
            ctx.drawSphere(knee, 0.106f, 0.106f, 0.108f, pants[0], pants[1], pants[2], 0.15f, 14f)
            ctx.drawCustomLimb(lowerLimbMesh, knee, ankle, 0.112f, 0.106f, pants[0], pants[1], pants[2], 0.15f, 14f, texId = ctx.textures.fabricTex, texScale = 2f)
            // Dress shoe oriented from ankle toward toe with subtle gloss
            val midShoe = Vec3((ankle.x + toe.x) * 0.5f, (ankle.y + toe.y) * 0.5f - 0.025f, (ankle.z + toe.z) * 0.5f)
            val pitchShoe = ((ankle.y - toe.y) * 85f).coerceIn(-12f, 22f)
            ctx.drawModelMesh(
                shoeMesh,
                tx = midShoe.x, ty = midShoe.y, tz = midShoe.z,
                sx = 0.23f, sy = 0.22f, sz = 0.62f,
                r = 0.045f, g = 0.042f, b = 0.052f,
                spec = 0.85f, shine = 78f,
                rotX = pitchShoe
            )
            ctx.drawSoftShadow(midShoe.x, -1.260f, midShoe.z, 0.24f, 0.40f, alpha = 0.45f)
        }
    }

    private data class Quad<T>(val a: T, val b: T, val c: T, val d: T)
}
