package com.example.ui.hands

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.example.audio.HandPlaybackMode
import com.example.music.model.Hand
import com.example.music.model.PlaybackNoteEvent
import com.example.ui.piano.KeyRect
import com.example.ui.theme.AppGuiMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

data class GlHandsRenderState(
    val keys: List<KeyRect> = emptyList(),
    val activeMidiHands: Map<Int, Hand> = emptyMap(),
    val manualMidiKeys: Set<Int> = emptySet(),
    val leftSkeleton: Hand3DSkeleton? = null,
    val rightSkeleton: Hand3DSkeleton? = null,
    val handSkinPreset: HandSkinPreset = HandSkinPreset.STUDIO_3D,
    val guiMode: AppGuiMode = AppGuiMode.LUXURY_NOIR,
    val viewMode: HandViewMode = HandViewMode.MODE_3D,
    val cameraPitchDeg: Float = 48f,
    val cameraYawDeg: Float = 0f,
    val cameraZoom: Float = 1.0f,
    val showWaterfall: Boolean = true,
    val waterfallEvents: List<PlaybackNoteEvent> = emptyList(),
    val currentBeat: Double = 0.0,
    val waterfallSpeed: Float = 1.0f,
    val handMode: HandPlaybackMode = HandPlaybackMode.BOTH,
    val transposeOffset: Int = 0,
    val sustainPedalDown: Boolean = false
)

@Composable
fun OpenGl3DPianoHandsView(
    renderState: GlHandsRenderState,
    onManualKeyDown: (Int) -> Unit,
    onManualKeyUp: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            Piano3DGlSurfaceView(ctx).apply {
                updateRenderState(renderState)
                setKeyCallbacks(onManualKeyDown, onManualKeyUp)
            }
        },
        update = { view ->
            view.updateRenderState(renderState)
            view.setKeyCallbacks(onManualKeyDown, onManualKeyUp)
        }
    )
}

private class Piano3DGlSurfaceView(context: Context) : GLSurfaceView(context) {
    private val renderer = Piano3DSceneRenderer()
    private val activePointerMidis = HashMap<Int, Int>()
    private var onKeyDown: (Int) -> Unit = {}
    private var onKeyUp: (Int) -> Unit = {}

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(false)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun updateRenderState(state: GlHandsRenderState) {
        renderer.latestState = state
    }

    fun setKeyCallbacks(down: (Int) -> Unit, up: (Int) -> Unit) {
        onKeyDown = down
        onKeyUp = up
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionMasked = event.actionMasked
        val pointerIndex = event.actionIndex

        when (actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = event.getPointerId(pointerIndex)
                val hitMidi = renderer.raycastKeyAtScreen(event.getX(pointerIndex), event.getY(pointerIndex))
                if (hitMidi != null) {
                    val alreadyHeld = hitMidi in activePointerMidis.values
                    activePointerMidis[pid] = hitMidi
                    if (!alreadyHeld) onKeyDown(hitMidi)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val oldMidi = activePointerMidis[pid]
                    val hitMidi = renderer.raycastKeyAtScreen(event.getX(i), event.getY(i))
                    if (hitMidi != oldMidi) {
                        if (oldMidi != null) {
                            activePointerMidis.remove(pid)
                            if (oldMidi !in activePointerMidis.values) onKeyUp(oldMidi)
                        }
                        if (hitMidi != null) {
                            val alreadyHeld = hitMidi in activePointerMidis.values
                            activePointerMidis[pid] = hitMidi
                            if (!alreadyHeld) onKeyDown(hitMidi)
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(pointerIndex)
                val oldMidi = activePointerMidis.remove(pid)
                if (oldMidi != null && oldMidi !in activePointerMidis.values) {
                    onKeyUp(oldMidi)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                val held = activePointerMidis.values.distinct()
                activePointerMidis.clear()
                held.forEach { onKeyUp(it) }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

private class GlMesh(
    val vao: Int,
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int
)

private class Piano3DSceneRenderer : GLSurfaceView.Renderer {

    @Volatile
    var latestState: GlHandsRenderState = GlHandsRenderState()

    @Volatile
    private var viewportW = 1

    @Volatile
    private var viewportH = 1

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val invViewProjMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val normalMatrix = FloatArray(9)
    private val shadowMatrix = FloatArray(16)

    private var program = 0
    private var uMvpLoc = 0
    private var uModelLoc = 0
    private var uViewPosLoc = 0
    private var uBaseColorLoc = 0
    private var uSpecStrengthLoc = 0
    private var uShininessLoc = 0
    private var uAlphaLoc = 0
    private var uFresnelLoc = 0
    private var uEmissiveLoc = 0

    private lateinit var boxMesh: GlMesh
    private lateinit var cylinderMesh: GlMesh
    private lateinit var sphereMesh: GlMesh

    private val matrixLock = Any()

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        program = compileShaderProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        uMvpLoc = GLES30.glGetUniformLocation(program, "uMvp")
        uModelLoc = GLES30.glGetUniformLocation(program, "uModel")
        uViewPosLoc = GLES30.glGetUniformLocation(program, "uViewPos")
        uBaseColorLoc = GLES30.glGetUniformLocation(program, "uBaseColor")
        uSpecStrengthLoc = GLES30.glGetUniformLocation(program, "uSpecStrength")
        uShininessLoc = GLES30.glGetUniformLocation(program, "uShininess")
        uAlphaLoc = GLES30.glGetUniformLocation(program, "uAlpha")
        uFresnelLoc = GLES30.glGetUniformLocation(program, "uFresnel")
        uEmissiveLoc = GLES30.glGetUniformLocation(program, "uEmissive")

        boxMesh = createBeveledBoxMesh()
        cylinderMesh = createTaperedCylinderMesh(16)
        sphereMesh = createSphereMesh(14, 10)

        // Planar directional shadow projection onto y = 0.002 keybed plane
        buildPlanarShadowMatrix(
            out = shadowMatrix,
            lightX = 0.35f,
            lightY = 2.6f,
            lightZ = 0.85f,
            planeY = 0.003f
        )
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportW, viewportH)
        val aspect = viewportW.toFloat() / viewportH.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 38f, aspect, 0.25f, 32f)
    }

    override fun onDrawFrame(unused: GL10?) {
        val st = latestState
        if (st.guiMode == AppGuiMode.FALLING_NOTE) {
            GLES30.glClearColor(0.95f, 0.96f, 0.98f, 0f)
        } else {
            GLES30.glClearColor(0.03f, 0.035f, 0.055f, 0f)
        }
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val pitchRad = if (st.viewMode == HandViewMode.MODE_2D) {
            Math.toRadians(86.0)
        } else {
            Math.toRadians(st.cameraPitchDeg.coerceIn(26f, 80f).toDouble())
        }
        val yawRad = if (st.viewMode == HandViewMode.MODE_2D) {
            0.0
        } else {
            Math.toRadians(st.cameraYawDeg.coerceIn(-35f, 35f).toDouble())
        }
        val aspect = viewportW.toFloat() / viewportH.toFloat()
        val baseDist = if (aspect < 1.1f) 6.3f else 4.5f
        val dist = (baseDist / st.cameraZoom.coerceIn(0.70f, 1.55f))
        val targetZ = if (st.showWaterfall) -0.15f else 0.14f

        val eyeX = (dist * cos(pitchRad) * sin(yawRad)).toFloat()
        val eyeY = (dist * sin(pitchRad)).toFloat()
        val eyeZ = targetZ + (dist * cos(pitchRad) * cos(yawRad)).toFloat()

        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, 0f, 0.04f, targetZ, 0f, 1f, 0f)
        synchronized(matrixLock) {
            Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)
            Matrix.invertM(invViewProjMatrix, 0, viewProjMatrix, 0)
        }

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uViewPosLoc, eyeX, eyeY, eyeZ)

        // 1. Concert Grand Piano Case, Fallboard & Crimson Felt Rail
        drawPianoFrame(st)

        // 2. 3D White & Black Keybed with physical press depression
        drawKeybed(st)

        // 3. 3D Waterfall Note Bars (optional)
        if (st.showWaterfall && st.waterfallEvents.isNotEmpty()) {
            draw3DWaterfallNotes(st)
        }

        // 4. Cast Hand Shadows on Keybed (Depth-disabled subtle multiply pass)
        GLES30.glDepthMask(false)
        if (st.handMode != HandPlaybackMode.RIGHT_ONLY) {
            st.leftSkeleton?.let { drawHandShadow(it, st.handSkinPreset) }
        }
        if (st.handMode != HandPlaybackMode.LEFT_ONLY) {
            st.rightSkeleton?.let { drawHandShadow(it, st.handSkinPreset) }
        }
        GLES30.glDepthMask(true)

        // 5. Genuine 3D Articulated Hands (Sculpted skin / Noel Santa / Noir Silk / Crystal 3D)
        if (st.handMode != HandPlaybackMode.RIGHT_ONLY) {
            st.leftSkeleton?.let { draw3DHand(it, st.handSkinPreset, isLeft = true) }
        }
        if (st.handMode != HandPlaybackMode.LEFT_ONLY) {
            st.rightSkeleton?.let { draw3DHand(it, st.handSkinPreset, isLeft = false) }
        }
    }

    fun raycastKeyAtScreen(sx: Float, sy: Float): Int? {
        val st = latestState
        if (st.keys.isEmpty() || viewportW <= 1 || viewportH <= 1) return null

        val ndcX = (2f * sx / viewportW.toFloat()) - 1f
        val ndcY = 1f - (2f * sy / viewportH.toFloat())

        val nearWorld = FloatArray(4)
        val farWorld = FloatArray(4)
        synchronized(matrixLock) {
            Matrix.multiplyMV(nearWorld, 0, invViewProjMatrix, 0, floatArrayOf(ndcX, ndcY, -1f, 1f), 0)
            Matrix.multiplyMV(farWorld, 0, invViewProjMatrix, 0, floatArrayOf(ndcX, ndcY, 1f, 1f), 0)
        }
        if (nearWorld[3] == 0f || farWorld[3] == 0f) return null
        val origin = Vec3(nearWorld[0] / nearWorld[3], nearWorld[1] / nearWorld[3], nearWorld[2] / nearWorld[3])
        val far = Vec3(farWorld[0] / farWorld[3], farWorld[1] / farWorld[3], farWorld[2] / farWorld[3])
        val dir = (far - origin).normalized()

        // Test upper black key top plane first
        val blackHit = Hand3DKinematics.intersectRayWithPlaneY(origin, dir, Hand3DKinematics.BLACK_KEY_TOP_Y)
        if (blackHit != null && blackHit.z in (Hand3DKinematics.BLACK_KEY_Z_BACK - 0.04f)..(Hand3DKinematics.BLACK_KEY_Z_FRONT + 0.04f)) {
            val xNorm = Hand3DKinematics.worldXToNormX(blackHit.x)
            val bKey = st.keys.firstOrNull {
                it.isBlack && xNorm >= it.xFraction && xNorm <= it.xFraction + it.widthFraction
            }
            if (bKey != null) return bKey.midi
        }

        // Test white key surface plane
        val whiteHit = Hand3DKinematics.intersectRayWithPlaneY(origin, dir, Hand3DKinematics.WHITE_KEY_TOP_Y) ?: return null
        if (whiteHit.z !in (Hand3DKinematics.KEYBED_Z_BACK - 0.05f)..(Hand3DKinematics.KEYBED_Z_FRONT + 0.08f)) return null
        val xNorm = Hand3DKinematics.worldXToNormX(whiteHit.x)
        return st.keys.firstOrNull {
            !it.isBlack && xNorm >= it.xFraction && xNorm <= it.xFraction + it.widthFraction
        }?.midi
    }

    private fun drawPianoFrame(st: GlHandsRenderState) {
        val w = Hand3DKinematics.KEYBED_WIDTH + 0.36f
        val caseColor = if (st.guiMode == AppGuiMode.FALLING_NOTE) {
            floatArrayOf(0.14f, 0.15f, 0.19f)
        } else {
            floatArrayOf(0.05f, 0.055f, 0.075f)
        }
        // Keybed solid underside
        drawTransformedBox(
            cx = 0f, cy = -0.14f, cz = -0.02f,
            sx = w, sy = 0.14f, sz = 1.26f,
            r = caseColor[0], g = caseColor[1], b = caseColor[2],
            spec = 0.45f, shininess = 48f
        )
        // Rear fallboard backwall
        drawTransformedBox(
            cx = 0f, cy = 0.15f, cz = Hand3DKinematics.KEYBED_Z_BACK - 0.11f,
            sx = w, sy = 0.38f, sz = 0.16f,
            r = caseColor[0], g = caseColor[1], b = caseColor[2],
            spec = 0.65f, shininess = 64f
        )
        // Brushed Champagne gold trim line above felt
        drawTransformedBox(
            cx = 0f, cy = 0.082f, cz = Hand3DKinematics.KEYBED_Z_BACK - 0.025f,
            sx = Hand3DKinematics.KEYBED_WIDTH + 0.06f, sy = 0.018f, sz = 0.018f,
            r = 0.87f, g = 0.75f, b = 0.52f,
            spec = 0.90f, shininess = 80f,
            emissive = if (st.sustainPedalDown) 0.35f else 0.05f
        )
        // Crimson felt rail behind keys
        drawTransformedBox(
            cx = 0f, cy = 0.022f, cz = Hand3DKinematics.KEYBED_Z_BACK - 0.015f,
            sx = Hand3DKinematics.KEYBED_WIDTH + 0.03f, sy = 0.044f, sz = 0.042f,
            r = 0.54f, g = 0.09f, b = 0.14f,
            spec = 0.08f, shininess = 8f
        )
        // Left & Right piano cheek blocks
        drawTransformedBox(
            cx = -Hand3DKinematics.KEYBED_WIDTH * 0.5f - 0.09f, cy = -0.01f, cz = -0.02f,
            sx = 0.16f, sy = 0.22f, sz = 1.24f,
            r = caseColor[0], g = caseColor[1], b = caseColor[2],
            spec = 0.60f, shininess = 56f
        )
        drawTransformedBox(
            cx = Hand3DKinematics.KEYBED_WIDTH * 0.5f + 0.09f, cy = -0.01f, cz = -0.02f,
            sx = 0.16f, sy = 0.22f, sz = 1.24f,
            r = caseColor[0], g = caseColor[1], b = caseColor[2],
            spec = 0.60f, shininess = 56f
        )
    }

    private fun drawKeybed(st: GlHandsRenderState) {
        val whiteDepth = Hand3DKinematics.KEYBED_Z_FRONT - Hand3DKinematics.KEYBED_Z_BACK
        val whiteCz = (Hand3DKinematics.KEYBED_Z_FRONT + Hand3DKinematics.KEYBED_Z_BACK) * 0.5f
        val blackDepth = Hand3DKinematics.BLACK_KEY_Z_FRONT - Hand3DKinematics.BLACK_KEY_Z_BACK
        val blackCz = (Hand3DKinematics.BLACK_KEY_Z_FRONT + Hand3DKinematics.BLACK_KEY_Z_BACK) * 0.5f

        for (key in st.keys) {
            val activeHand = st.activeMidiHands[key.midi]
            val isManual = key.midi in st.manualMidiKeys
            val pressed = activeHand != null || isManual
            val dip = if (pressed) Hand3DKinematics.KEY_PRESS_DIP_Y else 0f

            val xCenter = Hand3DKinematics.normXToWorldX(key.xFraction + key.widthFraction * 0.5f)
            val widthWorld = (key.widthFraction * Hand3DKinematics.KEYBED_WIDTH) * if (key.isBlack) 0.90f else 0.92f

            val (r, g, b, emissive) = when {
                isManual || activeHand == Hand.RIGHT -> {
                    if (st.guiMode == AppGuiMode.FALLING_NOTE) {
                        floatArrayOf(0.86f, 0.25f, 0.32f, 0.35f)
                    } else {
                        floatArrayOf(0.90f, 0.76f, 0.48f, 0.32f)
                    }
                }
                activeHand == Hand.LEFT -> {
                    if (st.guiMode == AppGuiMode.FALLING_NOTE) {
                        floatArrayOf(0.16f, 0.62f, 0.35f, 0.35f)
                    } else {
                        floatArrayOf(0.62f, 0.57f, 0.90f, 0.32f)
                    }
                }
                key.isBlack -> floatArrayOf(0.08f, 0.085f, 0.10f, 0f)
                else -> floatArrayOf(0.96f, 0.955f, 0.935f, 0f)
            }

            if (!key.isBlack) {
                drawTransformedBox(
                    cx = xCenter,
                    cy = -0.042f - dip,
                    cz = whiteCz,
                    sx = widthWorld,
                    sy = 0.084f,
                    sz = whiteDepth,
                    r = r, g = g, b = b,
                    spec = 0.42f,
                    shininess = 42f,
                    emissive = emissive,
                    tiltXDeg = if (pressed) 2.6f else 0f
                )
            } else {
                drawTransformedBox(
                    cx = xCenter,
                    cy = 0.016f - dip * 0.85f,
                    cz = blackCz,
                    sx = widthWorld,
                    sy = 0.078f,
                    sz = blackDepth,
                    r = r, g = g, b = b,
                    spec = 0.55f,
                    shininess = 58f,
                    emissive = emissive,
                    tiltXDeg = if (pressed) 2.2f else 0f
                )
            }
        }
    }

    private fun draw3DWaterfallNotes(st: GlHandsRenderState) {
        val keyMap = st.keys.associateBy { it.midi }
        val lookaheadBeats = 6.5 / st.waterfallSpeed.coerceIn(0.4f, 2.5f)
        val zHorizon = Hand3DKinematics.KEYBED_Z_BACK - 0.04f
        val zFar = -3.4f

        for (ev in st.waterfallEvents) {
            val allowed = when (st.handMode) {
                HandPlaybackMode.BOTH -> true
                HandPlaybackMode.RIGHT_ONLY -> ev.hand == Hand.RIGHT
                HandPlaybackMode.LEFT_ONLY -> ev.hand == Hand.LEFT
            }
            if (!allowed) continue
            val evEnd = ev.startBeatGlobal + ev.durationBeats
            if (evEnd < st.currentBeat || ev.startBeatGlobal > st.currentBeat + lookaheadBeats) continue

            val shiftedMidi = (ev.midiNumber + st.transposeOffset).coerceIn(21, 108)
            val key = keyMap[shiftedMidi] ?: continue
            val tStart = ((ev.startBeatGlobal - st.currentBeat) / lookaheadBeats).toFloat().coerceIn(0f, 1f)
            val tEnd = ((evEnd - st.currentBeat) / lookaheadBeats).toFloat().coerceIn(0f, 1f)
            if (tEnd <= tStart + 0.005f) continue

            val zNear = zHorizon + (zFar - zHorizon) * tStart
            val zFarBar = zHorizon + (zFar - zHorizon) * tEnd
            val zCenter = (zNear + zFarBar) * 0.5f
            val lengthZ = (zNear - zFarBar).coerceAtLeast(0.05f)
            val xCenter = Hand3DKinematics.normXToWorldX(key.xFraction + key.widthFraction * 0.5f)
            val barW = (key.widthFraction * Hand3DKinematics.KEYBED_WIDTH) * 0.78f
            val striking = ev.startBeatGlobal <= st.currentBeat && evEnd > st.currentBeat

            val (r, g, b) = if (st.guiMode == AppGuiMode.FALLING_NOTE) {
                if (ev.hand == Hand.RIGHT) floatArrayOf(0.84f, 0.22f, 0.29f) else floatArrayOf(0.15f, 0.60f, 0.34f)
            } else {
                if (ev.hand == Hand.RIGHT) floatArrayOf(0.87f, 0.74f, 0.48f) else floatArrayOf(0.58f, 0.54f, 0.88f)
            }

            drawTransformedBox(
                cx = xCenter,
                cy = 0.06f,
                cz = zCenter,
                sx = barW,
                sy = 0.036f,
                sz = lengthZ,
                r = r, g = g, b = b,
                spec = 0.65f,
                shininess = 48f,
                alpha = 0.92f,
                emissive = if (striking) 0.45f else 0.08f
            )
        }
    }

    private fun drawHandShadow(skeleton: Hand3DSkeleton, skin: HandSkinPreset) {
        val alpha = 0.28f * skin.alpha
        // Palm & forearm cast shadow projected onto y = 0.003
        val palmMid = lerpVec3(skeleton.wristCenter, skeleton.fingers[3]?.mcp ?: skeleton.wristCenter, 0.52f)
        drawShadowCapsule(skeleton.forearmEnd, skeleton.wristCenter, skeleton.palmRadiusX * 0.76f, alpha)
        drawShadowCapsule(skeleton.wristCenter, palmMid, skeleton.palmRadiusX * 0.92f, alpha)
        skeleton.fingers.values.forEach { f ->
            drawShadowCapsule(f.mcp, f.pip, f.baseRadius * 0.95f, alpha)
            drawShadowCapsule(f.pip, f.dip, f.midRadius * 0.95f, alpha)
            drawShadowCapsule(f.dip, f.tip, f.tipRadius * 0.95f, alpha)
        }
    }

    private fun drawShadowCapsule(a: Vec3, b: Vec3, radius: Float, alpha: Float) {
        val dir = b - a
        val len = dir.length().coerceAtLeast(1e-4f)
        val mid = (a + b) * 0.5f

        Matrix.setIdentityM(modelMatrix, 0)
        // Project onto keybed using directional shadow matrix
        val local = FloatArray(16)
        buildAlignCylinderMatrix(local, mid, dir.normalized(), radius, len)
        Matrix.multiplyMM(modelMatrix, 0, shadowMatrix, 0, local, 0)
        Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, modelMatrix, 0)

        GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(uModelLoc, 1, false, modelMatrix, 0)
        GLES30.glUniform3f(uBaseColorLoc, 0.01f, 0.01f, 0.02f)
        GLES30.glUniform1f(uSpecStrengthLoc, 0f)
        GLES30.glUniform1f(uShininessLoc, 2f)
        GLES30.glUniform1f(uAlphaLoc, alpha)
        GLES30.glUniform1f(uFresnelLoc, 0f)
        GLES30.glUniform1f(uEmissiveLoc, 0f)
        bindAndDraw(cylinderMesh)
    }

    private fun draw3DHand(skeleton: Hand3DSkeleton, skin: HandSkinPreset, isLeft: Boolean) {
        val midCol = floatArrayOf(skin.midColor.red, skin.midColor.green, skin.midColor.blue)
        val spec = when (skin) {
            HandSkinPreset.STUDIO_3D -> 0.28f
            HandSkinPreset.NOEL_FESTIVE -> 0.14f
            HandSkinPreset.NOIR_SILK -> 0.45f
            HandSkinPreset.CRYSTAL_3D -> 0.85f
        }
        val shininess = when (skin) {
            HandSkinPreset.STUDIO_3D -> 26f
            HandSkinPreset.NOEL_FESTIVE -> 12f
            HandSkinPreset.NOIR_SILK -> 54f
            HandSkinPreset.CRYSTAL_3D -> 92f
        }
        val fresnel = if (skin == HandSkinPreset.CRYSTAL_3D) 0.55f else 0.10f
        val alpha = skin.alpha

        // 1. Sculpted Dorsal Palm Volume (bridged metacarpal capsules + central dorsal pad)
        val mcp1 = skeleton.fingers[1]?.mcp ?: skeleton.wristCenter
        val mcp2 = skeleton.fingers[2]?.mcp ?: skeleton.wristCenter
        val mcp3 = skeleton.fingers[3]?.mcp ?: skeleton.wristCenter
        val mcp4 = skeleton.fingers[4]?.mcp ?: skeleton.wristCenter
        val mcp5 = skeleton.fingers[5]?.mcp ?: skeleton.wristCenter
        val palmMid = lerpVec3(skeleton.wristCenter, mcp3, 0.52f)

        // Central dorsal metacarpal hull
        drawTransformedSphere(
            center = palmMid,
            sx = skeleton.palmRadiusX * 0.94f,
            sy = skeleton.palmThicknessY * 0.88f,
            sz = skeleton.palmLengthZ * 0.62f,
            r = midCol[0], g = midCol[1], b = midCol[2],
            spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel
        )
        // Metacarpal ray volume bridges from wrist to each MCP knuckle
        listOf(mcp1 to 0.044f, mcp2 to 0.042f, mcp3 to 0.044f, mcp4 to 0.042f, mcp5 to 0.038f).forEach { (k, rad) ->
            drawCapsuleSegment(
                start = skeleton.wristCenter,
                end = k,
                radius = rad * (skeleton.palmRadiusX / 0.22f),
                r = midCol[0], g = midCol[1], b = midCol[2],
                spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel
            )
            drawTransformedSphere(
                center = k,
                sx = rad * 0.95f, sy = rad * 0.90f, sz = rad * 0.95f,
                r = midCol[0], g = midCol[1], b = midCol[2],
                spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel
            )
        }

        // 2. Forearm & Tailored Sleeve / Santa Fur Cuff + Holly + Bell
        drawHandSleeveAndCuff(skeleton, skin, spec, shininess, alpha, fresnel, isLeft)

        // 3. Five 3-segment Articulated Fingers + Joint Spheres + Nails
        val nailCol = floatArrayOf(skin.nailColor.red, skin.nailColor.green, skin.nailColor.blue)
        for (f in 1..5) {
            val ch = skeleton.fingers[f] ?: continue
            val tipGlow = if (ch.isPressed) 0.22f else 0f

            // Proximal phalanx: MCP -> PIP
            drawCapsuleSegment(
                start = ch.mcp, end = ch.pip, radius = (ch.baseRadius + ch.midRadius) * 0.5f,
                r = midCol[0], g = midCol[1], b = midCol[2],
                spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel
            )
            drawTransformedSphere(
                center = ch.pip,
                sx = ch.midRadius * 1.04f, sy = ch.midRadius * 0.98f, sz = ch.midRadius * 1.04f,
                r = midCol[0], g = midCol[1], b = midCol[2],
                spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel
            )

            // Middle phalanx: PIP -> DIP
            drawCapsuleSegment(
                start = ch.pip, end = ch.dip, radius = (ch.midRadius + ch.tipRadius) * 0.5f,
                r = midCol[0], g = midCol[1], b = midCol[2],
                spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel
            )
            drawTransformedSphere(
                center = ch.dip,
                sx = ch.tipRadius * 1.04f, sy = ch.tipRadius * 0.96f, sz = ch.tipRadius * 1.04f,
                r = midCol[0], g = midCol[1], b = midCol[2],
                spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel
            )

            // Distal phalanx & rounded fingertip pad: DIP -> Tip
            drawCapsuleSegment(
                start = ch.dip, end = ch.tip, radius = ch.tipRadius,
                r = midCol[0], g = midCol[1], b = midCol[2],
                spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel,
                emissive = tipGlow
            )
            drawTransformedSphere(
                center = ch.tip,
                sx = ch.tipRadius * 1.02f, sy = ch.tipRadius * 0.92f, sz = ch.tipRadius * 1.05f,
                r = midCol[0], g = midCol[1], b = midCol[2],
                spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel,
                emissive = tipGlow
            )

            // 3D Manicured Fingernail on dorsal distal tip
            if (skin.showNails) {
                val nailPos = lerpVec3(ch.dip, ch.tip, 0.72f) + Vec3(0f, ch.tipRadius * 0.65f, 0f)
                drawTransformedSphere(
                    center = nailPos,
                    sx = ch.tipRadius * 0.72f, sy = ch.tipRadius * 0.28f, sz = ch.tipRadius * 0.76f,
                    r = nailCol[0], g = nailCol[1], b = nailCol[2],
                    spec = 0.75f, shininess = 72f, alpha = alpha * 0.95f
                )
            }
        }
    }

    private fun drawHandSleeveAndCuff(
        skeleton: Hand3DSkeleton,
        skin: HandSkinPreset,
        spec: Float,
        shininess: Float,
        alpha: Float,
        fresnel: Float,
        isLeft: Boolean
    ) {
        val cuffPos = lerpVec3(skeleton.wristCenter, skeleton.forearmEnd, 0.22f)
        val sleeveStart = lerpVec3(skeleton.wristCenter, skeleton.forearmEnd, 0.28f)
        val sleeveEnd = lerpVec3(skeleton.wristCenter, skeleton.forearmEnd, 1.35f)
        val scale = (skeleton.palmRadiusX / 0.22f)

        when {
            skin.santaCuff -> {
                // Red Santa coat sleeve
                drawCapsuleSegment(
                    start = sleeveStart, end = sleeveEnd, radius = 0.175f * scale,
                    r = 0.80f, g = 0.12f, b = 0.18f,
                    spec = 0.16f, shininess = 14f, alpha = alpha
                )
                // Fluffy multi-puff 3D white fur cuff collar
                for (i in -3..3) {
                    val puffOffset = Vec3(i * 0.048f * scale, (0.04f - abs(i) * 0.008f) * scale, -0.01f * scale)
                    drawTransformedSphere(
                        center = cuffPos + puffOffset,
                        sx = 0.068f * scale, sy = 0.062f * scale, sz = 0.072f * scale,
                        r = 0.98f, g = 0.98f, b = 0.99f,
                        spec = 0.12f, shininess = 10f
                    )
                }
                // Gold jingle-bell sphere on fur cuff
                val bellPos = cuffPos + Vec3((if (isLeft) -0.04f else 0.04f) * scale, 0.065f * scale, 0.02f * scale)
                drawTransformedSphere(
                    center = bellPos,
                    sx = 0.032f * scale, sy = 0.032f * scale, sz = 0.032f * scale,
                    r = 0.92f, g = 0.75f, b = 0.24f,
                    spec = 0.92f, shininess = 96f, emissive = 0.12f
                )
                // Green 3D holly leaves & crimson berries
                val hollyPos = cuffPos + Vec3((if (isLeft) 0.03f else -0.03f) * scale, 0.068f * scale, -0.03f * scale)
                drawTransformedSphere(
                    center = hollyPos + Vec3(-0.028f * scale, 0f, 0f),
                    sx = 0.035f * scale, sy = 0.012f * scale, sz = 0.018f * scale,
                    r = 0.12f, g = 0.56f, b = 0.28f,
                    spec = 0.35f, shininess = 28f
                )
                drawTransformedSphere(
                    center = hollyPos + Vec3(0.028f * scale, 0f, 0f),
                    sx = 0.035f * scale, sy = 0.012f * scale, sz = 0.018f * scale,
                    r = 0.12f, g = 0.56f, b = 0.28f,
                    spec = 0.35f, shininess = 28f
                )
                drawTransformedSphere(
                    center = hollyPos + Vec3(0f, 0.012f * scale, 0f),
                    sx = 0.015f * scale, sy = 0.015f * scale, sz = 0.015f * scale,
                    r = 0.88f, g = 0.14f, b = 0.20f,
                    spec = 0.5f, shininess = 48f
                )
            }
            skin.noirCuff -> {
                drawCapsuleSegment(
                    start = sleeveStart, end = sleeveEnd, radius = 0.15f * scale,
                    r = 0.06f, g = 0.065f, b = 0.09f,
                    spec = 0.42f, shininess = 44f, alpha = alpha
                )
                drawCapsuleSegment(
                    start = cuffPos, end = lerpVec3(skeleton.wristCenter, skeleton.forearmEnd, 0.26f),
                    radius = 0.158f * scale,
                    r = 0.86f, g = 0.74f, b = 0.48f,
                    spec = 0.90f, shininess = 88f
                )
            }
            else -> {
                // Studio 3D bare wrist tapering smoothly into tailored concert jacket sleeve
                drawCapsuleSegment(
                    start = skeleton.wristCenter, end = sleeveStart, radius = 0.128f * scale,
                    r = skin.midColor.red, g = skin.midColor.green, b = skin.midColor.blue,
                    spec = spec, shininess = shininess, alpha = alpha, fresnel = fresnel
                )
                drawCapsuleSegment(
                    start = sleeveStart, end = sleeveEnd, radius = 0.152f * scale,
                    r = 0.09f, g = 0.095f, b = 0.13f,
                    spec = 0.30f, shininess = 24f, alpha = alpha
                )
                // Champagne cufflink accent
                drawTransformedSphere(
                    center = cuffPos + Vec3((if (isLeft) -0.10f else 0.10f) * scale, 0.06f * scale, 0f),
                    sx = 0.022f * scale, sy = 0.022f * scale, sz = 0.022f * scale,
                    r = 0.87f, g = 0.75f, b = 0.52f,
                    spec = 0.90f, shininess = 90f
                )
            }
        }
    }

    private fun drawTransformedBox(
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        spec: Float, shininess: Float,
        alpha: Float = 1f, fresnel: Float = 0.06f, emissive: Float = 0f,
        tiltXDeg: Float = 0f
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, cx, cy, cz)
        if (tiltXDeg != 0f) Matrix.rotateM(modelMatrix, 0, tiltXDeg, 1f, 0f, 0f)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        drawMesh(boxMesh, r, g, b, spec, shininess, alpha, fresnel, emissive)
    }

    private fun drawTransformedSphere(
        center: Vec3,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        spec: Float, shininess: Float,
        alpha: Float = 1f, fresnel: Float = 0.08f, emissive: Float = 0f
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, center.x, center.y, center.z)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        drawMesh(sphereMesh, r, g, b, spec, shininess, alpha, fresnel, emissive)
    }

    private fun drawCapsuleSegment(
        start: Vec3,
        end: Vec3,
        radius: Float,
        r: Float, g: Float, b: Float,
        spec: Float, shininess: Float,
        alpha: Float = 1f, fresnel: Float = 0.08f, emissive: Float = 0f
    ) {
        val diff = end - start
        val len = diff.length().coerceAtLeast(1e-4f)
        val mid = (start + end) * 0.5f
        buildAlignCylinderMatrix(modelMatrix, mid, diff.normalized(), radius, len)
        drawMesh(cylinderMesh, r, g, b, spec, shininess, alpha, fresnel, emissive)
    }

    private fun buildAlignCylinderMatrix(
        out: FloatArray,
        center: Vec3,
        axisYDir: Vec3,
        radius: Float,
        length: Float
    ) {
        val up = axisYDir.normalized()
        val ref = if (kotlin.math.abs(up.y) < 0.92f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
        val right = ref.cross(up).normalized()
        val forward = up.cross(right).normalized()

        out[0] = right.x * radius
        out[1] = right.y * radius
        out[2] = right.z * radius
        out[3] = 0f

        out[4] = up.x * length
        out[5] = up.y * length
        out[6] = up.z * length
        out[7] = 0f

        out[8] = forward.x * radius
        out[9] = forward.y * radius
        out[10] = forward.z * radius
        out[11] = 0f

        out[12] = center.x
        out[13] = center.y
        out[14] = center.z
        out[15] = 1f
    }

    private fun drawMesh(
        mesh: GlMesh,
        r: Float, g: Float, b: Float,
        spec: Float, shininess: Float,
        alpha: Float, fresnel: Float, emissive: Float
    ) {
        Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(uModelLoc, 1, false, modelMatrix, 0)
        GLES30.glUniform3f(uBaseColorLoc, r, g, b)
        GLES30.glUniform1f(uSpecStrengthLoc, spec)
        GLES30.glUniform1f(uShininessLoc, shininess)
        GLES30.glUniform1f(uAlphaLoc, alpha)
        GLES30.glUniform1f(uFresnelLoc, fresnel)
        GLES30.glUniform1f(uEmissiveLoc, emissive)
        bindAndDraw(mesh)
    }

    private fun bindAndDraw(mesh: GlMesh) {
        GLES30.glBindVertexArray(mesh.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun buildPlanarShadowMatrix(
        out: FloatArray,
        lightX: Float, lightY: Float, lightZ: Float,
        planeY: Float
    ) {
        // Project onto plane y = planeY: normal = (0, 1, 0), d = -planeY
        val dot = lightY - planeY
        out[0] = dot; out[4] = -lightX; out[8] = 0f; out[12] = lightX * planeY
        out[1] = 0f; out[5] = -planeY + dot * 0f; out[9] = 0f; out[13] = planeY * dot
        // Keep shadow vertices clamped on planeY with tiny offset
        out[1] = 0f; out[5] = 0f; out[9] = 0f; out[13] = planeY * dot
        out[2] = 0f; out[6] = -lightZ; out[10] = dot; out[14] = lightZ * planeY
        out[3] = 0f; out[7] = -1f; out[11] = 0f; out[15] = dot + lightY - planeY
        // Scale by 1 / dot cleanly
        val inv = if (kotlin.math.abs(dot) > 1e-4f) 1f / dot else 1f
        for (i in out.indices) out[i] *= inv
        out[3] = 0f; out[7] = 0f; out[11] = 0f; out[15] = 1f
        out[13] = planeY
    }

    private fun createBeveledBoxMesh(): GlMesh {
        // Unit cube centered at origin with crisp face normals (24 vertices, 36 indices)
        val p = 0.5f
        val verts = floatArrayOf(
            // +Y top
            -p, p, -p, 0f, 1f, 0f, -p, p, p, 0f, 1f, 0f, p, p, p, 0f, 1f, 0f, p, p, -p, 0f, 1f, 0f,
            // -Y bottom
            -p, -p, p, 0f, -1f, 0f, -p, -p, -p, 0f, -1f, 0f, p, -p, -p, 0f, -1f, 0f, p, -p, p, 0f, -1f, 0f,
            // +Z front
            -p, p, p, 0f, 0f, 1f, -p, -p, p, 0f, 0f, 1f, p, -p, p, 0f, 0f, 1f, p, p, p, 0f, 0f, 1f,
            // -Z back
            p, p, -p, 0f, 0f, -1f, p, -p, -p, 0f, 0f, -1f, -p, -p, -p, 0f, 0f, -1f, -p, p, -p, 0f, 0f, -1f,
            // +X right
            p, p, p, 1f, 0f, 0f, p, -p, p, 1f, 0f, 0f, p, -p, -p, 1f, 0f, 0f, p, p, -p, 1f, 0f, 0f,
            // -X left
            -p, p, -p, -1f, 0f, 0f, -p, -p, -p, -1f, 0f, 0f, -p, -p, p, -1f, 0f, 0f, -p, p, p, -1f, 0f, 0f
        )
        val idxList = ArrayList<Short>(36)
        for (face in 0 until 6) {
            val base = (face * 4).toShort()
            idxList.add(base); idxList.add((base + 1).toShort()); idxList.add((base + 2).toShort())
            idxList.add(base); idxList.add((base + 2).toShort()); idxList.add((base + 3).toShort())
        }
        return uploadMesh(verts, idxList.toShortArray())
    }

    private fun createTaperedCylinderMesh(segments: Int): GlMesh {
        val verts = ArrayList<Float>()
        val indices = ArrayList<Short>()
        for (i in 0..segments) {
            val theta = (2.0 * PI * i / segments).toFloat()
            val nx = cos(theta)
            val nz = sin(theta)
            // Bottom ring y = -0.5, Top ring y = +0.5
            verts.addAll(listOf(nx, -0.5f, nz, nx, 0f, nz))
            verts.addAll(listOf(nx, +0.5f, nz, nx, 0f, nz))
        }
        for (i in 0 until segments) {
            val b0 = (i * 2).toShort()
            val t0 = (i * 2 + 1).toShort()
            val b1 = ((i + 1) * 2).toShort()
            val t1 = ((i + 1) * 2 + 1).toShort()
            indices.add(b0); indices.add(t0); indices.add(t1)
            indices.add(b0); indices.add(t1); indices.add(b1)
        }
        return uploadMesh(verts.toFloatArray(), indices.toShortArray())
    }

    private fun createSphereMesh(slices: Int, stacks: Int): GlMesh {
        val verts = ArrayList<Float>()
        val indices = ArrayList<Short>()
        for (st in 0..stacks) {
            val phi = (PI * st / stacks).toFloat()
            val y = cos(phi)
            val rRing = sin(phi)
            for (sl in 0..slices) {
                val theta = (2.0 * PI * sl / slices).toFloat()
                val x = rRing * cos(theta)
                val z = rRing * sin(theta)
                verts.addAll(listOf(x, y, z, x, y, z))
            }
        }
        val stride = slices + 1
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = (st * stride + sl).toShort()
                val b = ((st + 1) * stride + sl).toShort()
                val c = ((st + 1) * stride + sl + 1).toShort()
                val d = (st * stride + sl + 1).toShort()
                indices.add(a); indices.add(b); indices.add(c)
                indices.add(a); indices.add(c); indices.add(d)
            }
        }
        return uploadMesh(verts.toFloatArray(), indices.toShortArray())
    }

    private fun uploadMesh(vertices: FloatArray, indices: ShortArray): GlMesh {
        val vaos = IntArray(1)
        val vbos = IntArray(1)
        val ibos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        GLES30.glGenBuffers(1, ibos, 0)

        val vBuf: FloatBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().put(vertices).apply { position(0) }
        val iBuf: ShortBuffer = ByteBuffer.allocateDirect(indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().put(indices).apply { position(0) }

        GLES30.glBindVertexArray(vaos[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbos[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, vBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibos[0])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

        val strideBytes = 6 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 3 * 4)

        GLES30.glBindVertexArray(0)
        return GlMesh(vaos[0], vbos[0], ibos[0], indices.size)
    }

    private fun compileShaderProgram(vsCode: String, fsCode: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsCode)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsCode)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, code: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, code)
        GLES30.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;

uniform mat4 uMvp;
uniform mat4 uModel;

out vec3 vWorldPos;
out vec3 vWorldNormal;

void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vWorldNormal = normalize(mat3(uModel) * aNormal);
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

        private const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;

in vec3 vWorldPos;
in vec3 vWorldNormal;

uniform vec3 uViewPos;
uniform vec3 uBaseColor;
uniform float uSpecStrength;
uniform float uShininess;
uniform float uAlpha;
uniform float uFresnel;
uniform float uEmissive;

out vec4 fragColor;

void main() {
    vec3 N = normalize(vWorldNormal);
    vec3 V = normalize(uViewPos - vWorldPos);

    // Primary overhead studio key light
    vec3 L1 = normalize(vec3(0.28, 0.92, 0.42));
    vec3 H1 = normalize(L1 + V);
    float diff1 = max(dot(N, L1), 0.0);
    float spec1 = pow(max(dot(N, H1), 0.0), max(uShininess, 2.0)) * uSpecStrength;

    // Warm champagne rim fill from left-rear
    vec3 L2 = normalize(vec3(-0.65, 0.55, -0.52));
    float diff2 = max(dot(N, L2), 0.0) * 0.34;

    // Hemisphere ambient lighting (warm studio ceiling + cool keybed bounce)
    float hemi = 0.5 + 0.5 * N.y;
    vec3 ambient = mix(vec3(0.22, 0.21, 0.27), vec3(0.42, 0.40, 0.44), hemi);

    // Fresnel rim highlight for crystal & satin skins
    float fres = pow(1.0 - max(dot(N, V), 0.0), 3.0) * uFresnel;

    vec3 lit = uBaseColor * (ambient + diff1 * 0.78 + diff2 + uEmissive)
             + vec3(1.0, 0.96, 0.88) * spec1
             + vec3(0.88, 0.80, 1.0) * fres;

    fragColor = vec4(clamp(lit, 0.0, 1.0), uAlpha);
}
"""
    }
}
