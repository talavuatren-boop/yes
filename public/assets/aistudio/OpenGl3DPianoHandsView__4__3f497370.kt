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
    private val renderer = Piano3DSceneRenderer(context.applicationContext)
    private val activePointerMidis = HashMap<Int, Int>()
    private var onKeyDown: (Int) -> Unit = {}
    private var onKeyUp: (Int) -> Unit = {}

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 24, 8)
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

private class SkinGl(val vao: Int, val vbo: Int, val indexCount: Int, val data: FloatArray, val buf: FloatBuffer)

private class Piano3DSceneRenderer(private val appContext: Context) : GLSurfaceView.Renderer {
    private var toonProgram = 0
    private var glbLeft: HandGlbModel? = null
    private var glbRight: HandGlbModel? = null
    private var skinLeft: SkinGl? = null
    private var skinRight: SkinGl? = null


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

    private var handProgram = 0
    private val handA = FloatArray(HAND_PRIMS * 4)
    private val handB = FloatArray(HAND_PRIMS * 4)

    private lateinit var boxMesh: GlMesh
    private lateinit var cylinderMesh: GlMesh
    private lateinit var sphereMesh: GlMesh

    private val matrixLock = Any()
    private val eyePos = FloatArray(3)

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

        handProgram = compileShaderProgram(HAND_VERTEX_SHADER, HAND_FRAGMENT_SHADER)
        boxMesh = createBeveledBoxMesh()
        try {
            toonProgram = compileShaderProgram(TOON_VS, TOON_FS)
            glbLeft = HandGlbModel.load(appContext, "hands/left.glb")
            glbRight = HandGlbModel.load(appContext, "hands/right.glb")
            skinLeft = createSkin(glbLeft!!)
            skinRight = createSkin(glbRight!!)
        } catch (e: Exception) {
            android.util.Log.w("PianoHands", "hand glb not loaded, using primitive hands", e)
            glbLeft = null; glbRight = null
        }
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
        GLES30.glClear(
            GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT or GLES30.GL_STENCIL_BUFFER_BIT
        )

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
        eyePos[0] = eyeX; eyePos[1] = eyeY; eyePos[2] = eyeZ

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
        GLES30.glEnable(GLES30.GL_STENCIL_TEST)
        GLES30.glStencilFunc(GLES30.GL_EQUAL, 0, 0xFF)
        GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_INCR)
        if (st.handMode != HandPlaybackMode.RIGHT_ONLY) {
            st.leftSkeleton?.let { drawHandShadow(it, st.handSkinPreset) }
        }
        if (st.handMode != HandPlaybackMode.LEFT_ONLY) {
            st.rightSkeleton?.let { drawHandShadow(it, st.handSkinPreset) }
        }
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glDepthMask(true)

        // 5. Genuine 3D Articulated Hands (Sculpted skin / Noel Santa / Noir Silk / Crystal 3D)
        if (st.handMode != HandPlaybackMode.RIGHT_ONLY) {
            st.leftSkeleton?.let { drawHand(it, st.handSkinPreset, true) }
        }
        if (st.handMode != HandPlaybackMode.LEFT_ONLY) {
            st.rightSkeleton?.let { drawHand(it, st.handSkinPreset, false) }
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

    /**
     * The whole hand is one signed-distance surface, ray-marched on the GPU inside its
     * bounding box, so palm, knuckles and fingers blend like skin instead of looking like beads.
     */
    private fun draw3DHand(skeleton: Hand3DSkeleton, skin: HandSkinPreset) {
        val s = skeleton.palmRadiusX / 0.22f
        val wrist = skeleton.wristCenter
        val lo = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        val hi = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        var i = 0

        fun prim(a: Vec3, ra: Float, b: Vec3, rb: Float) {
            handA[i * 4] = a.x; handA[i * 4 + 1] = a.y; handA[i * 4 + 2] = a.z; handA[i * 4 + 3] = ra
            handB[i * 4] = b.x; handB[i * 4 + 1] = b.y; handB[i * 4 + 2] = b.z; handB[i * 4 + 3] = rb
            for ((p, r) in listOf(a to ra, b to rb)) {
                val c = floatArrayOf(p.x, p.y, p.z)
                for (k in 0..2) {
                    lo[k] = minOf(lo[k], c[k] - r - 0.03f)
                    hi[k] = maxOf(hi[k], c[k] + r + 0.03f)
                }
            }
            i++
        }

        val chains = (1..5).map { skeleton.fingers[it] ?: return }

        // Display rig: the IK chain only supplies the fingertips; the glove gets its own
        // long, smooth, gently arched fingers. Order is thumb .. little finger.
        val mirror = if (skeleton.hand == Hand.LEFT) -1f else 1f
        val knuckleX = floatArrayOf(-0.088f, -0.108f, -0.035f, 0.038f, 0.106f)
        val knuckleY = floatArrayOf(-0.005f, 0.035f, 0.045f, 0.038f, 0.022f)
        val knuckleZ = floatArrayOf(-0.110f, -0.270f, -0.290f, -0.275f, -0.235f)
        // radius at knuckle, middle joint, last joint, tip
        val radii = arrayOf(
            floatArrayOf(0.058f, 0.050f, 0.044f, 0.037f),
            floatArrayOf(0.047f, 0.044f, 0.039f, 0.035f),
            floatArrayOf(0.048f, 0.045f, 0.040f, 0.036f),
            floatArrayOf(0.047f, 0.043f, 0.039f, 0.035f),
            floatArrayOf(0.042f, 0.039f, 0.035f, 0.031f)
        )
        val knuckles = Array(5) { f ->
            wrist + Vec3(mirror * knuckleX[f], knuckleY[f], knuckleZ[f]) * s
        }

        // 0..14: three long slim bones per finger with visibly bent joints
        for (f in 0..4) {
            val from = knuckles[f]
            val r = FloatArray(4) { radii[f][it] * s }
            var to = chains[f].tip
            val press = ((0.06f - to.y) / 0.09f).coerceIn(0f, 1f)
            if (f > 0) {
                // reach further up the keys; fingers fan out a little
                // even arc: middle longest, little finger shortest
                val arc = floatArrayOf(0f, 0.015f, -0.035f, 0f, 0.065f)[f] * s
                to += Vec3(
                    mirror * (f - 2) * 0.012f * s,
                    0f,
                    -(0.25f * (1f - press) + 0.11f * press) * s / 1.23f + arc
                )
            }
            to = Vec3(to.x, maxOf(to.y, r[3] * 0.55f - 0.03f), to.z)
            val d = to - from
            val j1: Vec3
            val j2: Vec3
            if (f == 0) {
                j1 = from + d * 0.40f + Vec3(-mirror * 0.045f, 0.022f, 0.01f) * s
                j2 = from + d * 0.74f + Vec3(-mirror * 0.030f, 0.014f, 0f) * s
            } else {
                j1 = from + d * 0.44f + Vec3(0f, 0.135f - 0.050f * press, 0f) * s
                j2 = from + d * 0.74f + Vec3(0f, 0.112f - 0.030f * press, 0f) * s
            }
            prim(from, r[0], j1, r[1])
            prim(j1, r[1], j2, r[2])
            prim(j2, r[2], to, r[3])
        }
        // 15..19: metacarpals (the palm)
        val palmR = floatArrayOf(0.056f, 0.047f, 0.048f, 0.047f, 0.043f)
        for (f in 0..4) {
            prim(lerpVec3(wrist, knuckles[f], 0.10f), 0.064f * s, knuckles[f], palmR[f] * s * 1.04f)
        }
        // 20: thumb muscle, 21: heel of the hand, 22: wrist
        prim(wrist + Vec3((knuckles[0].x - wrist.x) * 0.3f, -0.008f * s, -0.02f * s), 0.072f * s,
            knuckles[0], 0.058f * s)
        prim(wrist + Vec3(-0.045f * s, 0f, -0.02f * s), 0.074f * s,
            wrist + Vec3(0.045f * s, 0f, -0.02f * s), 0.074f * s)
        val cuff = lerpVec3(wrist, skeleton.forearmEnd, 0.32f)
        prim(wrist, 0.096f * s, cuff, 0.108f * s)
        // 23: sleeve
        prim(cuff, 0.142f * s, lerpVec3(wrist, skeleton.forearmEnd, 1.4f), 0.170f * s)

        val axis = (skeleton.forearmEnd - wrist).normalized()
        val cuffC = lerpVec3(wrist, skeleton.forearmEnd, 0.17f)
        if (skin.santaCuff) {
            for (k in 0..2) {
                val c = floatArrayOf(cuffC.x, cuffC.y, cuffC.z)[k]
                lo[k] = minOf(lo[k], c - 0.37f * s)
                hi[k] = maxOf(hi[k], c + 0.37f * s)
            }
        }

        val sleeve = when {
            skin.santaCuff -> floatArrayOf(0.77f, 0.07f, 0.19f)
            skin.noirCuff -> floatArrayOf(0.06f, 0.065f, 0.09f)
            else -> floatArrayOf(0.10f, 0.11f, 0.15f)
        }

        GLES30.glUseProgram(handProgram)
        fun loc(name: String) = GLES30.glGetUniformLocation(handProgram, name)
        GLES30.glUniformMatrix4fv(loc("uViewProj"), 1, false, viewProjMatrix, 0)
        GLES30.glUniform3f(loc("uViewPos"), eyePos[0], eyePos[1], eyePos[2])
        GLES30.glUniform3f(loc("uBoxMin"), lo[0], lo[1], lo[2])
        GLES30.glUniform3f(loc("uBoxMax"), hi[0], hi[1], hi[2])
        GLES30.glUniform4fv(loc("uA"), HAND_PRIMS, handA, 0)
        GLES30.glUniform4fv(loc("uB"), HAND_PRIMS, handB, 0)
        GLES30.glUniform3f(loc("uSkin"), skin.midColor.red, skin.midColor.green, skin.midColor.blue)
        GLES30.glUniform3f(loc("uSleeve"), sleeve[0], sleeve[1], sleeve[2])
        GLES30.glUniform3f(loc("uCuffC"), cuffC.x, cuffC.y, cuffC.z)
        GLES30.glUniform3f(loc("uAxis"), axis.x, axis.y, axis.z)
        GLES30.glUniform1f(loc("uScale"), s)
        GLES30.glUniform1f(loc("uSanta"), if (skin.santaCuff) 1f else 0f)
        GLES30.glUniform1f(loc("uLeft"), if (skeleton.hand == Hand.LEFT) 1f else 0f)
        GLES30.glUniform1f(loc("uAlpha"), skin.alpha)
        GLES30.glUniform1f(loc("uBlend"), 0.040f * s)

        // Back faces only, so the hand never vanishes if the camera is close to the box.
        GLES30.glCullFace(GLES30.GL_FRONT)
        bindAndDraw(boxMesh)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glUseProgram(program)
    }

    private fun createSkin(m: HandGlbModel): SkinGl {
        val vao = IntArray(1); val vbo = IntArray(1); val ibo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glGenBuffers(1, ibo, 0)
        val data = FloatArray(m.vertexCount * 6)
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val ib = ByteBuffer.allocateDirect(m.indices.size * 2).order(ByteOrder.nativeOrder())
            .asShortBuffer().put(m.indices).apply { position(0) }
        GLES30.glBindVertexArray(vao[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo[0])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.indices.size * 2, ib, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glBindVertexArray(0)
        return SkinGl(vao[0], vbo[0], m.indices.size, data, fb)
    }

    private fun drawHand(sk: Hand3DSkeleton, skin: HandSkinPreset, isLeft: Boolean) {
        val model = if (isLeft) glbLeft else glbRight
        val gl = if (isLeft) skinLeft else skinRight
        if (model == null || gl == null) { draw3DHand(sk, skin); return }

        val wrist = model.pose(sk, gl.data)
        gl.buf.clear(); gl.buf.put(gl.data); gl.buf.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gl.vbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, gl.data.size * 4, gl.buf)

        val base = if (skin.santaCuff) floatArrayOf(0.925f, 0.910f, 0.902f)
        else floatArrayOf(skin.midColor.red, skin.midColor.green, skin.midColor.blue)

        GLES30.glUseProgram(toonProgram)
        val loc = { n: String -> GLES30.glGetUniformLocation(toonProgram, n) }
        GLES30.glUniformMatrix4fv(loc("uViewProj"), 1, false, viewProjMatrix, 0)
        GLES30.glUniform3f(loc("uColor"), base[0], base[1], base[2])
        GLES30.glUniform1f(loc("uAlpha"), skin.alpha)
        GLES30.glUniform1f(loc("uToon"), if (skin.santaCuff) 1f else 0f)
        GLES30.glBindVertexArray(gl.vao)
        if (skin.santaCuff) {
            // Ink outline (cartoon skin only): inflated shell, back faces only
            GLES30.glCullFace(GLES30.GL_FRONT)
            GLES30.glUniform1f(loc("uInk"), 1f)
            GLES30.glUniform1f(loc("uInflate"), 0.009f)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gl.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        }
        // Flat two-tone fill
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glUniform1f(loc("uInk"), 0f)
        GLES30.glUniform1f(loc("uInflate"), 0f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gl.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glUseProgram(program)

        drawGlbCuff(sk, skin, wrist, isLeft)
    }

    private fun drawGlbCuff(sk: Hand3DSkeleton, skin: HandSkinPreset, wrist: Vec3, isLeft: Boolean) {
        val s = sk.palmRadiusX / 0.22f
        val axis = (sk.forearmEnd - sk.wristCenter).normalized()
        val c = wrist + axis * (0.09f * s)
        val ink = floatArrayOf(0.14f, 0.13f, 0.16f)

        if (!skin.santaCuff) {
            val end = c + axis * (0.9f * s)
            val col = if (skin.noirCuff) floatArrayOf(0.06f, 0.065f, 0.09f) else floatArrayOf(0.10f, 0.11f, 0.15f)
            drawCapsuleSegment(c, end, 0.152f * s, col[0], col[1], col[2], 0.3f, 24f)
            return
        }
        // Red sleeve with ink rim
        val end = c + axis * (0.9f * s)
        drawCapsuleSegment(c, end, 0.17f * s + 0.008f, ink[0], ink[1], ink[2], 0f, 2f)
        drawCapsuleSegment(c, end, 0.17f * s, 0.77f, 0.07f, 0.19f, 0.1f, 12f)

        // Fluffy fur: two rings of puffs
        val u = Vec3(0f, 1f, 0f).cross(axis).normalized()
        val v = axis.cross(u)
        val puffs = ArrayList<Vec3>()
        for (row in 0..1) {
            val along = (if (row == 0) -0.065f else 0.072f) * s
            val shift = row * 0.5f
            for (i in 0 until 10) {
                val a = (2.0 * PI * (i + shift) / 10.0).toFloat()
                puffs.add(c + axis * along + (u * cos(a) + v * sin(a)) * (0.158f * s))
            }
        }
        val r = 0.084f * s
        GLES30.glDepthMask(false)
        for (p in puffs) drawTransformedSphere(p, r + 0.008f, r + 0.008f, r + 0.008f, ink[0], ink[1], ink[2], 0f, 2f)
        drawCapsuleSegment(c - axis * (0.08f * s), c + axis * (0.09f * s), 0.175f * s + 0.008f, ink[0], ink[1], ink[2], 0f, 2f)
        GLES30.glDepthMask(true)
        drawCapsuleSegment(c - axis * (0.07f * s), c + axis * (0.08f * s), 0.175f * s, 0.96f, 0.96f, 0.98f, 0.05f, 8f)
        for (p in puffs) drawTransformedSphere(p, r, r, r, 0.98f, 0.98f, 1f, 0.05f, 8f)

        // Gold bell
        val bell = c + Vec3(0f, 0.246f, 0.066f) * s
        drawTransformedSphere(bell, 0.056f * s, 0.056f * s, 0.056f * s, ink[0], ink[1], ink[2], 0f, 2f)
        drawTransformedSphere(bell, 0.048f * s, 0.048f * s, 0.048f * s, 0.95f, 0.79f, 0.30f, 0.8f, 80f, emissive = 0.1f)
        // Holly + berries on the left cuff only
        if (isLeft) {
            val h = c + Vec3(0f, 0.238f, -0.090f) * s
            for (sd in listOf(-1f, 1f)) {
                drawTransformedSphere(h + Vec3(sd * 0.064f * s, 0f, 0f), 0.068f * s, 0.018f * s, 0.034f * s, 0.18f, 0.55f, 0.29f, 0.2f, 20f)
            }
            for (o in listOf(Vec3(-0.026f, 0.018f, 0.008f), Vec3(0.026f, 0.018f, 0.010f), Vec3(0f, 0.028f, -0.030f))) {
                drawTransformedSphere(h + o * s, 0.021f * s, 0.021f * s, 0.021f * s, 0.83f, 0.15f, 0.24f, 0.4f, 40f)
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
        private const val HAND_PRIMS = 24

        private const val TOON_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uViewProj;
uniform float uInflate;
out vec3 vN;
void main() {
    vN = aNormal;
    gl_Position = uViewProj * vec4(aPos + aNormal * uInflate, 1.0);
}
"""

        private const val TOON_FS = """#version 300 es
precision mediump float;
in vec3 vN;
uniform vec3 uColor;
uniform float uAlpha;
uniform float uInk;
uniform float uToon;
out vec4 fragColor;
void main() {
    vec3 n = normalize(vN);
    float d = dot(n, normalize(vec3(-0.45, 0.8, 0.35)));
    vec3 col;
    if (uInk > 0.5) {
        col = vec3(0.14, 0.13, 0.16);
    } else if (uToon > 0.5) {
        col = uColor * mix(vec3(0.83, 0.80, 0.89), vec3(1.0), clamp((d - 0.02) / 0.14, 0.0, 1.0));
    } else {
        // natural skin: soft wrap light, warm shadow, faint rim
        float k = clamp(d * 0.5 + 0.5, 0.0, 1.0);
        col = uColor * mix(vec3(0.62, 0.50, 0.48), vec3(1.05, 1.02, 0.98), k * k);
        col += vec3(0.10, 0.03, 0.02) * (1.0 - abs(d));
    }
    fragColor = vec4(col, uAlpha);
}
"""

        private const val HAND_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProj;
uniform vec3 uBoxMin;
uniform vec3 uBoxMax;
out vec3 vPos;

void main() {
    vPos = mix(uBoxMin, uBoxMax, aPos + 0.5);
    gl_Position = uViewProj * vec4(vPos, 1.0);
}
"""

        private const val HAND_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vPos;
uniform mat4 uViewProj;
uniform vec3 uViewPos;
uniform vec3 uBoxMin;
uniform vec3 uBoxMax;
uniform vec4 uA[24];
uniform vec4 uB[24];
uniform vec3 uSkin;
uniform vec3 uSleeve;
uniform vec3 uCuffC;
uniform vec3 uAxis;
uniform float uScale;
uniform float uSanta;
uniform float uLeft;
uniform float uAlpha;
uniform float uBlend;
out vec4 fragColor;

const vec3 INK = vec3(0.14, 0.13, 0.16);

float cone(vec3 p, int i) {
    vec3 pa = p - uA[i].xyz;
    vec3 ba = uB[i].xyz - uA[i].xyz;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0);
    return length(pa - ba * h) - mix(uA[i].w, uB[i].w, h);
}

float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

// x = distance, y = 1 where two neighbouring fingers touch (gets an ink line)
vec2 handDist(vec3 p) {
    float palm = cone(p, 15);
    for (int i = 16; i < 23; i++) palm = smin(palm, cone(p, i), uBlend);
    float d = 1e5;
    float first = 1e5;
    float second = 1e5;
    for (int f = 0; f < 5; f++) {
        float fg = smin(cone(p, f * 3), cone(p, f * 3 + 1), uBlend * 0.35);
        fg = smin(fg, cone(p, f * 3 + 2), uBlend * 0.30);
        d = min(d, smin(palm, fg, uBlend * 0.6));
        if (fg < first) { second = first; first = fg; } else second = min(second, fg);
    }
    float crease = (second - first < 0.006 && second < 0.008 && palm > 0.006) ? 1.0 : 0.0;
    return vec2(d, crease);
}

// Cloud-shaped fur: two rings of puffs around the wrist
float furDist(vec3 p) {
    vec3 u = normalize(cross(vec3(0.0, 1.0, 0.0), uAxis));
    vec3 v = cross(uAxis, u);
    float d = 1e5;
    for (int row = 0; row < 2; row++) {
        float along = (row == 0 ? -0.065 : 0.072) * uScale;
        vec3 q = p - uCuffC - uAxis * along;
        float step = 6.2831853 / 10.0;
        float shift = float(row) * step * 0.5;
        float ang = atan(dot(q, v), dot(q, u));
        ang = floor((ang - shift) / step + 0.5) * step + shift;
        vec3 c = (u * cos(ang) + v * sin(ang)) * 0.158 * uScale;
        d = min(d, length(q - c) - 0.084 * uScale);
        float h = dot(q, uAxis);
        d = min(d, max(length(q - uAxis * h) - 0.175 * uScale, abs(h) - 0.08 * uScale));
    }
    return d;
}

vec3 bellPos() { return uCuffC + vec3(0.0, 0.246, 0.066) * uScale; }
vec3 hollyPos() { return uCuffC + vec3(0.0, 0.238, -0.090) * uScale; }

float leafDist(vec3 p) {
    float d = 1e5;
    for (int i = -1; i <= 1; i += 2) {
        vec3 q = p - hollyPos() - vec3(float(i) * 0.064, 0.0, 0.0) * uScale;
        vec3 r = vec3(0.068, 0.018, 0.034) * uScale;
        float k0 = length(q / r);
        float k1 = length(q / (r * r));
        d = min(d, k0 * (k0 - 1.0) / max(k1, 1e-5));
    }
    return d;
}

float berryDist(vec3 p) {
    vec3 q = p - hollyPos() - vec3(0.0, 0.018, 0.0) * uScale;
    float r = 0.021 * uScale;
    float d = length(q - vec3(-0.026, 0.0, 0.008) * uScale) - r;
    d = min(d, length(q - vec3(0.026, 0.0, 0.010) * uScale) - r);
    return min(d, length(q - vec3(0.0, 0.010, -0.030) * uScale) - r);
}

// material: 0 hand, 1 sleeve, 2 fur, 3 bell, 4 leaf, 5 berry
void scene(vec3 p, out float d[6]) {
    d[0] = handDist(p).x;
    d[1] = cone(p, 23);
    d[2] = 1e5; d[3] = 1e5; d[4] = 1e5; d[5] = 1e5;
    if (uSanta > 0.5) {
        d[2] = furDist(p);
        d[3] = length(p - bellPos()) - 0.048 * uScale;
        if (uLeft > 0.5) { d[4] = leafDist(p); d[5] = berryDist(p); }
    }
}

float map(vec3 p) {
    float d[6];
    scene(p, d);
    float m = d[0];
    for (int i = 1; i < 6; i++) m = min(m, d[i]);
    return m;
}

void main() {
    vec3 rd = normalize(vPos - uViewPos);
    vec3 t0 = (uBoxMin - uViewPos) / rd;
    vec3 t1 = (uBoxMax - uViewPos) / rd;
    vec3 tn = min(t0, t1);
    vec3 tf = max(t0, t1);
    float t = max(max(max(tn.x, tn.y), tn.z), 0.0);
    float tMax = min(min(tf.x, tf.y), tf.z);

    bool hit = false;
    bool edge = false;
    float prev = 1e5;
    float prevT = t;
    for (int i = 0; i < 96; i++) {
        float d = map(uViewPos + rd * t);
        float w = t * 0.0024; // ink width, about constant on screen
        // Ray grazed a surface and moved away again: that is an outline.
        if (prev < w && d > prev + 0.0002) { edge = true; t = prevT; break; }
        if (d < 0.0008) { hit = true; break; }
        prev = d;
        prevT = t;
        t += d * 0.85;
        if (t > tMax) break;
    }
    if (!hit && !edge) discard;

    vec3 p = uViewPos + rd * t;
    vec3 col = INK;
    if (hit) {
        vec2 k = vec2(1.0, -1.0);
        float e = 0.0025;
        vec3 n = normalize(k.xyy * map(p + k.xyy * e) + k.yyx * map(p + k.yyx * e)
                         + k.yxy * map(p + k.yxy * e) + k.xxx * map(p + k.xxx * e));
        float d[6];
        scene(p, d);
        int m = 0;
        float best = d[0];
        float next = 1e5;
        for (int i = 1; i < 6; i++) {
            if (d[i] < best) { next = best; best = d[i]; m = i; } else next = min(next, d[i]);
        }

        vec3 base = uSkin;
        if (uSanta > 0.5) base = vec3(0.925, 0.910, 0.902);
        if (m == 1) base = uSleeve;
        if (m == 2) base = vec3(1.0);
        if (m == 3) base = vec3(0.95, 0.79, 0.30);
        if (m == 4) base = vec3(0.18, 0.55, 0.29);
        if (m == 5) base = vec3(0.83, 0.15, 0.24);

        // Flat two-tone cartoon shading
        float lit = smoothstep(-0.22, -0.10, dot(n, normalize(vec3(-0.45, 0.80, 0.35))));
        col = base * mix(vec3(0.83, 0.80, 0.89), vec3(1.0), lit);

        bool ink = next - best < 0.0045; // where two parts meet
        if (m == 0) {
            if (handDist(p).y > 0.5) ink = true;
            // three seams on the back of the hand
            for (int f = 16; f <= 18; f++) {
                vec2 a = mix(uA[f].xz, uB[f].xz, 0.34);
                vec2 ba = mix(uA[f].xz, uB[f].xz, 0.80) - a;
                float h = clamp(dot(p.xz - a, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0);
                if (n.y > 0.35 && length(p.xz - a - ba * h) < 0.0042 * uScale) ink = true;
            }
        }
        if (m == 3) {
            vec3 q = p - bellPos();
            if (abs(q.x) < 0.006 * uScale || abs(q.z) < 0.006 * uScale) ink = true;
        }
        if (ink) col = INK;
    }

    vec4 clip = uViewProj * vec4(p, 1.0);
    gl_FragDepth = clip.z / clip.w * 0.5 + 0.5;
    fragColor = vec4(col, uAlpha);
}
"""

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
