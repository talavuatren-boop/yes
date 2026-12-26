package com.example.ui.hands

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.Matrix
import android.util.Log
import android.view.MotionEvent
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.audio.HandPlaybackMode
import com.example.music.model.Hand
import com.example.music.model.PlaybackNoteEvent
import com.example.ui.piano.KeyRect
import com.example.ui.theme.AppGuiMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.PI
import kotlin.math.cos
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
    val cameraPitchDeg: Float = 54f,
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

class Piano3DStageController {
    internal var surfaceView: Piano3DTextureView? = null
    internal var pendingState: GlHandsRenderState = GlHandsRenderState()
    private var hasPushedOnce = false

    fun pushFrame(state: GlHandsRenderState) {
        if (hasPushedOnce && state == pendingState && surfaceView != null) return
        hasPushedOnce = true
        pendingState = state
        surfaceView?.pushRenderState(state)
    }
}

@Composable
fun OpenGl3DPianoHandsView(
    renderState: GlHandsRenderState,
    controller: Piano3DStageController? = null,
    onManualKeyDown: (Int) -> Unit,
    onManualKeyUp: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var boundView by remember { mutableStateOf<Piano3DTextureView?>(null) }

    DisposableEffect(lifecycleOwner, boundView) {
        val view = boundView
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            Piano3DTextureView(ctx).apply {
                boundView = this
                controller?.surfaceView = this
                pushRenderState(controller?.pendingState ?: renderState)
                setKeyCallbacks(onManualKeyDown, onManualKeyUp)
            }
        },
        update = { view ->
            boundView = view
            controller?.surfaceView = view
            view.setKeyCallbacks(onManualKeyDown, onManualKeyUp)
            if (controller == null) {
                view.pushRenderState(renderState)
            }
        },
        onRelease = { view ->
            if (boundView === view) {
                boundView = null
            }
            if (controller?.surfaceView === view) {
                controller.surfaceView = null
            }
            view.releaseRenderer()
        }
    )
}

internal class Piano3DTextureView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private val renderer = Piano3DSceneRenderer(context.applicationContext)
    private val activePointerMidis = HashMap<Int, Int>()
    private var onKeyDown: (Int) -> Unit = {}
    private var onKeyUp: (Int) -> Unit = {}

    private var renderThread: GlRenderThread? = null
    private var isPaused = false

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    fun pushRenderState(state: GlHandsRenderState) {
        renderer.latestState = state
        renderThread?.requestRender()
    }

    fun setKeyCallbacks(down: (Int) -> Unit, up: (Int) -> Unit) {
        onKeyDown = down
        onKeyUp = up
    }

    fun onResume() {
        isPaused = false
        renderThread?.setPaused(false)
    }

    fun onPause() {
        isPaused = true
        renderThread?.setPaused(true)
    }

    fun releaseRenderer() {
        renderThread?.requestExitAndWait()
        renderThread = null
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        surface.setDefaultBufferSize(w, h)
        renderThread?.requestExitAndWait()
        renderThread = GlRenderThread(surface, renderer, w, h, isPaused).apply { start() }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        surface.setDefaultBufferSize(w, h)
        renderThread?.onWindowResize(w, h)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        renderThread?.requestExitAndWait()
        renderThread = null
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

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

private class GlRenderThread(
    private val surfaceTexture: SurfaceTexture,
    private val renderer: Piano3DSceneRenderer,
    initialWidth: Int,
    initialHeight: Int,
    initialPaused: Boolean
) : Thread("Piano3DGLThread") {

    private val lock = ReentrantLock()
    private val wakeCondition = lock.newCondition()
    private var width = initialWidth.coerceAtLeast(1)
    private var height = initialHeight.coerceAtLeast(1)
    private var paused = initialPaused
    private var sizeChanged = true
    private var renderRequested = true
    private var shouldExit = false

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var eglConfig: EGLConfig? = null

    fun requestRender() {
        lock.withLock {
            renderRequested = true
            wakeCondition.signalAll()
        }
    }

    fun onWindowResize(newWidth: Int, newHeight: Int) {
        lock.withLock {
            width = newWidth.coerceAtLeast(1)
            height = newHeight.coerceAtLeast(1)
            sizeChanged = true
            renderRequested = true
            wakeCondition.signalAll()
        }
    }

    fun setPaused(isPaused: Boolean) {
        lock.withLock {
            paused = isPaused
            if (!isPaused) renderRequested = true
            wakeCondition.signalAll()
        }
    }

    fun requestExitAndWait() {
        lock.withLock {
            shouldExit = true
            wakeCondition.signalAll()
        }
        if (currentThread() !== this) {
            try {
                join(1000L)
            } catch (_: InterruptedException) {
                currentThread().interrupt()
            }
        }
    }

    override fun run() {
        try {
            if (!initEgl()) return
            var surfaceInitialized = false

            while (true) {
                var w = 0
                var h = 0
                var needResize = false
                lock.withLock {
                    while (!shouldExit && (paused || width <= 0 || height <= 0 || (!renderRequested && !sizeChanged))) {
                        try {
                            wakeCondition.await()
                        } catch (_: InterruptedException) {
                            shouldExit = true
                            break
                        }
                    }
                    if (!shouldExit) {
                        w = width
                        h = height
                        needResize = sizeChanged
                        sizeChanged = false
                        renderRequested = false
                    }
                }
                if (shouldExit) break

                if (!surfaceInitialized) {
                    if (!createWindowSurface(w, h)) break
                    renderer.onSurfaceCreated()
                    renderer.onSurfaceChanged(w, h)
                    surfaceInitialized = true
                } else if (needResize) {
                    val surfW = IntArray(1)
                    val surfH = IntArray(1)
                    EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, surfW, 0)
                    EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, surfH, 0)
                    if (surfW[0] != w || surfH[0] != h) {
                        destroyWindowSurface()
                        if (!createWindowSurface(w, h)) break
                    }
                    renderer.onSurfaceChanged(w, h)
                }

                val pendingResize = lock.withLock {
                    if (sizeChanged && !shouldExit) {
                        w = width
                        h = height
                        sizeChanged = false
                        true
                    } else {
                        false
                    }
                }
                if (pendingResize) {
                    destroyWindowSurface()
                    if (!createWindowSurface(w, h)) break
                    renderer.onSurfaceChanged(w, h)
                }

                if (shouldExit || paused) continue

                renderer.onDrawFrame()
                if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
                    val err = EGL14.eglGetError()
                    if (err == EGL14.EGL_CONTEXT_LOST) {
                        break
                    } else if (err == EGL14.EGL_BAD_SURFACE) {
                        destroyWindowSurface()
                        surfaceInitialized = false
                    }
                }
            }
        } finally {
            cleanupEgl()
        }
    }

    private fun initEgl(): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay === EGL14.EGL_NO_DISPLAY) return false
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

        val attribs24 = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 24,
            EGL14.EGL_NONE
        )
        val attribs16 = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_NONE
        )

        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, attribs24, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
            if (!EGL14.eglChooseConfig(eglDisplay, attribs16, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
                return false
            }
        }
        eglConfig = configs[0] ?: return false

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        return eglContext !== EGL14.EGL_NO_CONTEXT
    }

    private fun createWindowSurface(w: Int, h: Int): Boolean {
        val cfg = eglConfig ?: return false
        surfaceTexture.setDefaultBufferSize(w.coerceAtLeast(1), h.coerceAtLeast(1))
        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfg, surfaceTexture, surfaceAttribs, 0)
        if (eglSurface === EGL14.EGL_NO_SURFACE) return false
        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    private fun destroyWindowSurface() {
        if (eglDisplay !== EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface !== EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
        }
    }

    private fun cleanupEgl() {
        destroyWindowSurface()
        if (eglDisplay !== EGL14.EGL_NO_DISPLAY) {
            if (eglContext !== EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }
}

private class GlMesh(
    val vao: Int,
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int
)

private class Piano3DSceneRenderer(
    private val appContext: Context
) {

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

    // Standard scene mesh shader uniforms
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

    // Anatomical polygonal 3D hand mesh shader + GPU buffers
    private var skinProgram = 0
    private var uSViewProjLoc = 0
    private var uSViewPosLoc = 0
    private var uSSkinLoc = 0
    private var uSSkinShadowLoc = 0
    private var uSSleeveLoc = 0
    private var uSModeLoc = 0
    private var uSAlphaLoc = 0
    private var uSInkLoc = 0
    private var uSInflateLoc = 0

    private class HandGlBuffers(
        val mesh: AnatomicalHandMeshBuffer,
        val vao: Int,
        val vbo: Int,
        val ibo: Int,
        val floatBuf: FloatBuffer
    )

    // Rigged WebXR GLB 3D hand shader + GPU buffers
    private var toonProgram = 0
    private var uTViewProjLoc = 0
    private var uTViewPosLoc = 0
    private var uTColorLoc = 0
    private var uTShadowColorLoc = 0
    private var uTAlphaLoc = 0
    private var uTInkLoc = 0
    private var uTInflateLoc = 0
    private var uTModeLoc = 0

    private class SkinGl(
        val vao: Int,
        val vbo: Int,
        val ibo: Int,
        val indexCount: Int,
        val data: FloatArray,
        val buf: FloatBuffer
    )

    private var glbLeft: HandGlbModel? = null
    private var glbRight: HandGlbModel? = null
    private var skinLeft: SkinGl? = null
    private var skinRight: SkinGl? = null

    private var leftHandGl: HandGlBuffers? = null
    private var rightHandGl: HandGlBuffers? = null

    private lateinit var boxMesh: GlMesh
    private lateinit var cylinderMesh: GlMesh
    private lateinit var sphereMesh: GlMesh

    private val matrixLock = Any()
    private val eyePos = FloatArray(3)

    fun onSurfaceCreated() {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFuncSeparate(
            GLES30.GL_SRC_ALPHA,
            GLES30.GL_ONE_MINUS_SRC_ALPHA,
            GLES30.GL_ONE,
            GLES30.GL_ONE_MINUS_SRC_ALPHA
        )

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

        skinProgram = compileShaderProgram(SKIN_VERTEX_SHADER, SKIN_FRAGMENT_SHADER)
        uSViewProjLoc = GLES30.glGetUniformLocation(skinProgram, "uViewProj")
        uSViewPosLoc = GLES30.glGetUniformLocation(skinProgram, "uViewPos")
        uSSkinLoc = GLES30.glGetUniformLocation(skinProgram, "uSkin")
        uSSkinShadowLoc = GLES30.glGetUniformLocation(skinProgram, "uSkinShadow")
        uSSleeveLoc = GLES30.glGetUniformLocation(skinProgram, "uSleeve")
        uSModeLoc = GLES30.glGetUniformLocation(skinProgram, "uMode")
        uSAlphaLoc = GLES30.glGetUniformLocation(skinProgram, "uAlpha")
        uSInkLoc = GLES30.glGetUniformLocation(skinProgram, "uInk")
        uSInflateLoc = GLES30.glGetUniformLocation(skinProgram, "uInflate")

        toonProgram = compileShaderProgram(TOON_VS, TOON_FS)
        uTViewProjLoc = GLES30.glGetUniformLocation(toonProgram, "uViewProj")
        uTViewPosLoc = GLES30.glGetUniformLocation(toonProgram, "uViewPos")
        uTColorLoc = GLES30.glGetUniformLocation(toonProgram, "uColor")
        uTShadowColorLoc = GLES30.glGetUniformLocation(toonProgram, "uShadowColor")
        uTAlphaLoc = GLES30.glGetUniformLocation(toonProgram, "uAlpha")
        uTInkLoc = GLES30.glGetUniformLocation(toonProgram, "uInk")
        uTInflateLoc = GLES30.glGetUniformLocation(toonProgram, "uInflate")
        uTModeLoc = GLES30.glGetUniformLocation(toonProgram, "uMode")

        try {
            glbLeft = HandGlbModel.load(appContext, "hands/left.glb")
            glbRight = HandGlbModel.load(appContext, "hands/right.glb")
            skinLeft = glbLeft?.let { createSkin(it) }
            skinRight = glbRight?.let { createSkin(it) }
        } catch (t: Throwable) {
            Log.w("Piano3DSceneRenderer", "Falling back to procedural hand mesh: ${t.message}", t)
            glbLeft = null
            glbRight = null
            skinLeft = null
            skinRight = null
        }

        if (skinLeft == null || skinRight == null) {
            leftHandGl = createHandGlBuffers(Hand.LEFT)
            rightHandGl = createHandGlBuffers(Hand.RIGHT)
        }

        boxMesh = createBeveledBoxMesh()
        cylinderMesh = createTaperedCylinderMesh(16)
        sphereMesh = createSphereMesh(14, 10)
    }

    fun onSurfaceChanged(width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportW, viewportH)
        val aspect = viewportW.toFloat() / viewportH.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 42f, aspect, 0.25f, 32f)
    }

    fun onDrawFrame() {
        val st = latestState
        GLES30.glColorMask(true, true, true, true)
        GLES30.glDepthMask(true)
        if (st.guiMode == AppGuiMode.FALLING_NOTE) {
            GLES30.glClearColor(0.95f, 0.96f, 0.985f, 1.0f)
        } else {
            GLES30.glClearColor(0.035f, 0.040f, 0.060f, 1.0f)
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
        val aspect = (viewportW.toFloat() / viewportH.toFloat()).coerceAtLeast(0.42f)
        val isLandscape = aspect >= 1.25f
        val tanHalfFov = 0.383864f // tan(21 deg) for 42 deg vertical FOV

        var handsMaxAbsX = 0f
        fun accumulateHandSpan(sk: Hand3DSkeleton?) {
            if (sk == null) return
            val pad = sk.palmRadiusX * 1.15f + 0.14f
            handsMaxAbsX = maxOf(
                handsMaxAbsX,
                kotlin.math.abs(sk.wristCenter.x) + pad,
                kotlin.math.abs(sk.forearmEnd.x) + pad
            )
            for (f in sk.fingers.values) {
                handsMaxAbsX = maxOf(
                    handsMaxAbsX,
                    kotlin.math.abs(f.mcp.x) + 0.12f,
                    kotlin.math.abs(f.tip.x) + 0.12f
                )
            }
        }
        if (st.handMode != HandPlaybackMode.RIGHT_ONLY) accumulateHandSpan(st.leftSkeleton)
        if (st.handMode != HandPlaybackMode.LEFT_ONLY) accumulateHandSpan(st.rightSkeleton)

        val keybedHalfW = if (isLandscape) {
            Hand3DKinematics.KEYBED_WIDTH * 0.495f
        } else {
            Hand3DKinematics.KEYBED_WIDTH * 0.505f
        }
        val targetHalfWidth = maxOf(keybedHalfW, handsMaxAbsX * 0.96f)
        val minDist = if (st.showWaterfall && isLandscape) 2.55f else 2.20f
        val baseDist = (targetHalfWidth / (tanHalfFov * aspect)).coerceIn(minDist, 13.5f)
        val dist = (baseDist / st.cameraZoom.coerceIn(0.75f, 2.25f))

        val targetX = 0f
        val targetY = 0.04f
        val targetZ = when {
            st.showWaterfall && isLandscape -> -0.06f
            st.showWaterfall -> 0.02f
            isLandscape -> 0.16f
            else -> 0.18f
        }

        val eyeX = targetX + (dist * cos(pitchRad) * sin(yawRad)).toFloat()
        val eyeY = targetY + (dist * sin(pitchRad)).toFloat()
        val eyeZ = targetZ + (dist * cos(pitchRad) * cos(yawRad)).toFloat()

        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, targetX, targetY, targetZ, 0f, 1f, 0f)
        synchronized(matrixLock) {
            Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)
            Matrix.invertM(invViewProjMatrix, 0, viewProjMatrix, 0)
        }

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uViewPosLoc, eyeX, eyeY, eyeZ)
        eyePos[0] = eyeX; eyePos[1] = eyeY; eyePos[2] = eyeZ

        // 1. Concert Grand Piano Case, Fallboard & Crimson Felt Rail
        drawPianoFrame(st)

        // 2. Sculpted Hinged 3D White & Black Keybed
        drawKeybed(st)

        // 3. Clean Classic 3D Waterfall Lanes & Falling Note Bars (zero trail/smear)
        if (st.showWaterfall) {
            draw3DWaterfallNotes(st)
        }

        // 4. Rigged WebXR 3D GLB Hands (falls back to procedural mesh if asset unavailable)
        if (st.handMode != HandPlaybackMode.RIGHT_ONLY) {
            st.leftSkeleton?.let { drawGlbHand(it, st.handSkinPreset, isLeft = true) }
        }
        if (st.handMode != HandPlaybackMode.LEFT_ONLY) {
            st.rightSkeleton?.let { drawGlbHand(it, st.handSkinPreset, isLeft = false) }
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
        val w = Hand3DKinematics.KEYBED_WIDTH + 0.34f
        val isFalling = st.guiMode == AppGuiMode.FALLING_NOTE
        val caseColor = if (isFalling) {
            floatArrayOf(0.11f, 0.12f, 0.15f)
        } else {
            floatArrayOf(0.045f, 0.050f, 0.068f)
        }
        // Keybed solid underside (recessed dark bed showing crisp key divider channels)
        drawTransformedBox(
            cx = 0f, cy = -0.115f, cz = -0.02f,
            sx = w, sy = 0.09f, sz = 1.24f,
            r = caseColor[0], g = caseColor[1], b = caseColor[2],
            spec = 0.38f, shininess = 42f
        )
        // Rear fallboard backwall
        drawTransformedBox(
            cx = 0f, cy = 0.11f, cz = Hand3DKinematics.KEYBED_Z_BACK - 0.09f,
            sx = w, sy = 0.28f, sz = 0.14f,
            r = caseColor[0], g = caseColor[1], b = caseColor[2],
            spec = 0.62f, shininess = 64f
        )
        // Brushed Champagne gold trim line above felt
        drawTransformedBox(
            cx = 0f, cy = 0.062f, cz = Hand3DKinematics.KEYBED_Z_BACK - 0.020f,
            sx = Hand3DKinematics.KEYBED_WIDTH + 0.06f, sy = 0.014f, sz = 0.016f,
            r = 0.87f, g = 0.75f, b = 0.52f,
            spec = 0.90f, shininess = 80f,
            emissive = if (st.sustainPedalDown) 0.28f else 0.04f
        )
        // Deep velvet felt rail behind keys
        drawTransformedBox(
            cx = 0f, cy = 0.018f, cz = Hand3DKinematics.KEYBED_Z_BACK - 0.010f,
            sx = Hand3DKinematics.KEYBED_WIDTH + 0.03f, sy = 0.036f, sz = 0.034f,
            r = if (isFalling) 0.14f else 0.56f,
            g = if (isFalling) 0.15f else 0.09f,
            b = if (isFalling) 0.18f else 0.14f,
            spec = 0.06f, shininess = 8f
        )
        // Left & Right piano cheek blocks
        val cheekCz = (Hand3DKinematics.KEYBED_Z_BACK + Hand3DKinematics.KEYBED_Z_FRONT) * 0.5f
        val cheekSz = (Hand3DKinematics.KEYBED_Z_FRONT - Hand3DKinematics.KEYBED_Z_BACK) + 0.06f
        drawTransformedBox(
            cx = -Hand3DKinematics.KEYBED_WIDTH * 0.5f - 0.085f, cy = -0.01f, cz = cheekCz,
            sx = 0.15f, sy = 0.19f, sz = cheekSz,
            r = caseColor[0], g = caseColor[1], b = caseColor[2],
            spec = 0.55f, shininess = 56f
        )
        drawTransformedBox(
            cx = Hand3DKinematics.KEYBED_WIDTH * 0.5f + 0.085f, cy = -0.01f, cz = cheekCz,
            sx = 0.15f, sy = 0.19f, sz = cheekSz,
            r = caseColor[0], g = caseColor[1], b = caseColor[2],
            spec = 0.55f, shininess = 56f
        )
    }

    private fun drawKeybed(st: GlHandsRenderState) {
        val whiteDepth = Hand3DKinematics.KEYBED_Z_FRONT - Hand3DKinematics.KEYBED_Z_BACK
        val whiteCz = (Hand3DKinematics.KEYBED_Z_FRONT + Hand3DKinematics.KEYBED_Z_BACK) * 0.5f
        val blackDepth = Hand3DKinematics.BLACK_KEY_Z_FRONT - Hand3DKinematics.BLACK_KEY_Z_BACK
        val blackCz = (Hand3DKinematics.BLACK_KEY_Z_FRONT + Hand3DKinematics.BLACK_KEY_Z_BACK) * 0.5f
        val isFalling = st.guiMode == AppGuiMode.FALLING_NOTE

        for (key in st.keys) {
            val activeHand = st.activeMidiHands[key.midi]
            val isManual = key.midi in st.manualMidiKeys
            val pressed = activeHand != null || isManual
            val dip = if (pressed) Hand3DKinematics.KEY_PRESS_DIP_Y else 0f

            val xCenter = Hand3DKinematics.normXToWorldX(key.xFraction + key.widthFraction * 0.5f)
            val fullW = key.widthFraction * Hand3DKinematics.KEYBED_WIDTH

            val (r, g, b, emissive) = when {
                isManual || activeHand == Hand.RIGHT -> {
                    if (isFalling) floatArrayOf(0.86f, 0.25f, 0.32f, 0.22f)
                    else floatArrayOf(0.90f, 0.76f, 0.48f, 0.20f)
                }
                activeHand == Hand.LEFT -> {
                    if (isFalling) floatArrayOf(0.16f, 0.62f, 0.35f, 0.22f)
                    else floatArrayOf(0.62f, 0.57f, 0.90f, 0.20f)
                }
                key.isBlack -> floatArrayOf(0.065f, 0.070f, 0.088f, 0f)
                else -> floatArrayOf(0.97f, 0.965f, 0.945f, 0f)
            }

            if (!key.isBlack) {
                val widthWorld = fullW * 0.945f
                val tiltDeg = if (pressed) 2.5f else 0f
                // Hinged white key body (pivots cleanly from rear fallboard rail)
                drawTransformedBox(
                    cx = xCenter,
                    cy = -0.038f - dip * 0.62f,
                    cz = whiteCz,
                    sx = widthWorld,
                    sy = 0.076f,
                    sz = whiteDepth,
                    r = r, g = g, b = b,
                    spec = 0.38f,
                    shininess = 46f,
                    emissive = emissive,
                    tiltXDeg = tiltDeg
                )
                // Crisp front key lip contrast bevel
                drawTransformedBox(
                    cx = xCenter,
                    cy = -0.056f - dip * 0.95f,
                    cz = Hand3DKinematics.KEYBED_Z_FRONT - 0.012f,
                    sx = widthWorld * 0.96f,
                    sy = 0.038f,
                    sz = 0.022f,
                    r = r * 0.78f, g = g * 0.78f, b = b * 0.78f,
                    spec = 0.22f,
                    shininess = 24f,
                    emissive = emissive * 0.5f,
                    tiltXDeg = tiltDeg
                )
            } else {
                val widthWorld = fullW * 0.90f
                val tiltDeg = if (pressed) 2.1f else 0f
                // Lower sculpted ebony base
                drawTransformedBox(
                    cx = xCenter,
                    cy = 0.032f - dip * 0.55f,
                    cz = blackCz,
                    sx = widthWorld,
                    sy = 0.062f,
                    sz = blackDepth,
                    r = r * 0.78f, g = g * 0.78f, b = b * 0.78f,
                    spec = 0.30f,
                    shininess = 32f,
                    emissive = emissive * 0.7f,
                    tiltXDeg = tiltDeg
                )
                // Narrower chamfered upper playing face (top surface = BLACK_KEY_TOP_Y = 0.078f at rest)
                drawTransformedBox(
                    cx = xCenter,
                    cy = 0.063f - dip * 0.78f,
                    cz = blackCz - 0.012f,
                    sx = widthWorld * 0.74f,
                    sy = 0.030f,
                    sz = blackDepth * 0.90f,
                    r = r, g = g, b = b,
                    spec = 0.65f,
                    shininess = 72f,
                    emissive = emissive,
                    tiltXDeg = tiltDeg
                )
            }
        }
    }

    private fun draw3DWaterfallNotes(st: GlHandsRenderState) {
        val zHorizon = Hand3DKinematics.KEYBED_Z_BACK - 0.16f
        val zFar = -3.45f
        val deckDepth = zHorizon - zFar
        val deckCz = (zHorizon + zFar) * 0.5f
        val isFalling = st.guiMode == AppGuiMode.FALLING_NOTE

        // Waterfall Stage Deck
        drawTransformedBox(
            cx = 0f,
            cy = -0.010f,
            cz = deckCz,
            sx = Hand3DKinematics.KEYBED_WIDTH + 0.08f,
            sy = 0.010f,
            sz = deckDepth,
            r = if (isFalling) 0.94f else 0.032f,
            g = if (isFalling) 0.96f else 0.036f,
            b = if (isFalling) 0.985f else 0.052f,
            spec = 0.04f,
            shininess = 10f,
            alpha = 1f
        )

        for (key in st.keys) {
            if (key.isBlack) {
                val xCenter = Hand3DKinematics.normXToWorldX(key.xFraction + key.widthFraction * 0.5f)
                val laneW = key.widthFraction * Hand3DKinematics.KEYBED_WIDTH
                drawTransformedBox(
                    cx = xCenter,
                    cy = -0.003f,
                    cz = deckCz,
                    sx = laneW,
                    sy = 0.004f,
                    sz = deckDepth,
                    r = if (isFalling) 0.89f else 0.020f,
                    g = if (isFalling) 0.91f else 0.024f,
                    b = if (isFalling) 0.95f else 0.034f,
                    spec = 0.02f,
                    shininess = 8f,
                    alpha = 1f
                )
            } else if (key.midi % 12 == 0) {
                val xLine = Hand3DKinematics.normXToWorldX(key.xFraction)
                val isC4 = key.midi == 60
                drawTransformedBox(
                    cx = xLine,
                    cy = -0.001f,
                    cz = deckCz,
                    sx = if (isC4) 0.010f else 0.005f,
                    sy = 0.004f,
                    sz = deckDepth,
                    r = if (isC4 && !isFalling) 0.84f else 0.56f,
                    g = if (isC4 && !isFalling) 0.72f else 0.60f,
                    b = if (isC4 && !isFalling) 0.48f else 0.70f,
                    spec = 0.1f,
                    shininess = 12f,
                    alpha = if (isC4) 0.45f else 0.18f
                )
            }
        }

        if (st.waterfallEvents.isEmpty()) return

        val keyMap = st.keys.associateBy { it.midi }
        val lookaheadBeats = 6.5 / st.waterfallSpeed.coerceIn(0.4f, 2.5f)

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
            val lengthZ = (zNear - zFarBar).coerceAtLeast(0.055f)
            val xCenter = Hand3DKinematics.normXToWorldX(key.xFraction + key.widthFraction * 0.5f)
            val barW = (key.widthFraction * Hand3DKinematics.KEYBED_WIDTH) * 0.82f
            val striking = ev.startBeatGlobal <= st.currentBeat && evEnd > st.currentBeat

            val (r, g, b) = if (isFalling) {
                if (ev.hand == Hand.RIGHT) floatArrayOf(0.86f, 0.23f, 0.30f) else floatArrayOf(0.15f, 0.62f, 0.34f)
            } else {
                if (ev.hand == Hand.RIGHT) floatArrayOf(0.86f, 0.74f, 0.49f) else floatArrayOf(0.58f, 0.55f, 0.88f)
            }

            if (isFalling) {
                // Crisp dark-inked white marshmallow 3D ribbon with green/crimson side & front accent
                drawTransformedBox(
                    cx = xCenter,
                    cy = 0.011f,
                    cz = zCenter,
                    sx = barW,
                    sy = 0.020f,
                    sz = lengthZ,
                    r = 0.14f, g = 0.15f, b = 0.19f,
                    spec = 0.15f, shininess = 18f, alpha = 1f
                )
                drawTransformedBox(
                    cx = xCenter,
                    cy = 0.017f,
                    cz = zCenter,
                    sx = (barW * 0.86f).coerceAtLeast(0.02f),
                    sy = 0.016f,
                    sz = (lengthZ - 0.012f).coerceAtLeast(0.03f),
                    r = 0.99f, g = 0.99f, b = 1.0f,
                    spec = 0.25f, shininess = 28f, alpha = 1f,
                    emissive = if (striking) 0.12f else 0.02f
                )
                drawTransformedBox(
                    cx = xCenter,
                    cy = 0.026f,
                    cz = zNear - 0.010f,
                    sx = (barW * 0.78f).coerceAtLeast(0.02f),
                    sy = 0.008f,
                    sz = 0.018f.coerceAtMost(lengthZ * 0.5f),
                    r = r, g = g, b = b,
                    spec = 0.4f, shininess = 32f, alpha = 1f,
                    emissive = if (striking) 0.22f else 0.04f
                )
            } else {
                // Luxury satin bevelled 3D note ribbon
                drawTransformedBox(
                    cx = xCenter,
                    cy = 0.012f,
                    cz = zCenter,
                    sx = barW,
                    sy = 0.020f,
                    sz = lengthZ,
                    r = r * 0.74f, g = g * 0.74f, b = b * 0.74f,
                    spec = 0.25f, shininess = 22f, alpha = 1f
                )
                drawTransformedBox(
                    cx = xCenter,
                    cy = 0.020f,
                    cz = zCenter,
                    sx = (barW * 0.84f).coerceAtLeast(0.02f),
                    sy = 0.012f,
                    sz = (lengthZ - 0.010f).coerceAtLeast(0.03f),
                    r = r, g = g, b = b,
                    spec = 0.50f, shininess = 42f, alpha = 1f,
                    emissive = if (striking) 0.24f else 0.03f
                )
            }
        }
    }

    private fun createHandGlBuffers(hand: Hand): HandGlBuffers {
        val mesh = AnatomicalHandMeshBuffer(hand)
        val vaos = IntArray(1)
        val vbos = IntArray(1)
        val ibos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        GLES30.glGenBuffers(1, ibos, 0)

        val fBuf = ByteBuffer.allocateDirect(mesh.vertexData.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        fBuf.put(mesh.vertexData).position(0)

        val iBuf = ByteBuffer.allocateDirect(mesh.indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer()
        iBuf.put(mesh.indices).position(0)

        GLES30.glBindVertexArray(vaos[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbos[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.vertexData.size * 4, fBuf, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibos[0])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

        val strideBytes = AnatomicalHandMeshBuffer.FLOATS_PER_VERTEX * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, strideBytes, 6 * 4)
        GLES30.glBindVertexArray(0)

        return HandGlBuffers(mesh, vaos[0], vbos[0], ibos[0], fBuf)
    }

    private fun createSkin(m: HandGlbModel): SkinGl {
        val vao = IntArray(1)
        val vbo = IntArray(1)
        val ibo = IntArray(1)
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
        return SkinGl(vao[0], vbo[0], ibo[0], m.indices.size, data, fb)
    }

    private fun drawGlbHand(sk: Hand3DSkeleton, skin: HandSkinPreset, isLeft: Boolean) {
        val model = if (isLeft) glbLeft else glbRight
        val gl = if (isLeft) skinLeft else skinRight
        if (model == null || gl == null) {
            draw3DHand(sk, skin)
            return
        }

        val wrist = model.pose(sk, gl.data)
        gl.buf.clear()
        gl.buf.put(gl.data)
        gl.buf.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gl.vbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, gl.data.size * 4, gl.buf)

        val base = if (skin.santaCuff) {
            floatArrayOf(0.925f, 0.910f, 0.902f)
        } else {
            floatArrayOf(skin.midColor.red, skin.midColor.green, skin.midColor.blue)
        }
        val modeVal = when {
            skin.santaCuff -> 1f
            skin.noirCuff -> 2f
            skin == HandSkinPreset.CRYSTAL_3D -> 3f
            else -> 0f
        }

        GLES30.glUseProgram(toonProgram)
        GLES30.glUniformMatrix4fv(uTViewProjLoc, 1, false, viewProjMatrix, 0)
        GLES30.glUniform3f(uTViewPosLoc, eyePos[0], eyePos[1], eyePos[2])
        GLES30.glUniform3f(uTColorLoc, base[0], base[1], base[2])
        GLES30.glUniform3f(uTShadowColorLoc, skin.shadowColor.red, skin.shadowColor.green, skin.shadowColor.blue)
        GLES30.glUniform1f(uTAlphaLoc, skin.alpha)
        GLES30.glUniform1f(uTModeLoc, modeVal)

        GLES30.glBindVertexArray(gl.vao)
        if (skin.santaCuff) {
            GLES30.glCullFace(GLES30.GL_FRONT)
            GLES30.glUniform1f(uTInkLoc, 1f)
            GLES30.glUniform1f(uTInflateLoc, 0.009f)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gl.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        }
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glUniform1f(uTInkLoc, 0f)
        GLES30.glUniform1f(uTInflateLoc, 0f)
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
            val col = if (skin.noirCuff) {
                floatArrayOf(0.06f, 0.065f, 0.09f)
            } else {
                floatArrayOf(0.10f, 0.11f, 0.15f)
            }
            drawCapsuleSegment(c, end, 0.152f * s, col[0], col[1], col[2], 0.28f, 24f)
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

    private fun draw3DHand(skeleton: Hand3DSkeleton, skin: HandSkinPreset) {
        val gl = (if (skeleton.hand == Hand.LEFT) leftHandGl else rightHandGl) ?: return
        val s = skeleton.palmRadiusX / 0.205f

        gl.mesh.updateFromSkeleton(skeleton, skin)
        gl.floatBuf.clear()
        gl.floatBuf.put(gl.mesh.vertexData)
        gl.floatBuf.position(0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gl.vbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, gl.mesh.vertexData.size * 4, gl.floatBuf)

        val modeVal = when {
            skin.santaCuff -> 1f // Noel Cartoon Santa
            skin.noirCuff -> 2f  // Matte Noir Silk Glove
            skin == HandSkinPreset.CRYSTAL_3D -> 3f // Crystal 3D
            else -> 0f           // Realistic 3D Human Hand
        }

        val sleeve = when {
            skin.santaCuff -> floatArrayOf(0.77f, 0.07f, 0.19f)
            skin.noirCuff -> floatArrayOf(0.06f, 0.065f, 0.09f)
            else -> floatArrayOf(0.09f, 0.10f, 0.14f)
        }

        GLES30.glUseProgram(skinProgram)
        GLES30.glUniformMatrix4fv(uSViewProjLoc, 1, false, viewProjMatrix, 0)
        GLES30.glUniform3f(uSViewPosLoc, eyePos[0], eyePos[1], eyePos[2])
        GLES30.glUniform3f(uSSkinLoc, skin.midColor.red, skin.midColor.green, skin.midColor.blue)
        GLES30.glUniform3f(uSSkinShadowLoc, skin.shadowColor.red, skin.shadowColor.green, skin.shadowColor.blue)
        GLES30.glUniform3f(uSSleeveLoc, sleeve[0], sleeve[1], sleeve[2])
        GLES30.glUniform1f(uSModeLoc, modeVal)
        GLES30.glUniform1f(uSAlphaLoc, skin.alpha)

        GLES30.glBindVertexArray(gl.vao)
        if (skin.santaCuff) {
            // Crisp comic ink outline around Noel glove
            GLES30.glCullFace(GLES30.GL_FRONT)
            GLES30.glUniform1f(uSInkLoc, 1f)
            GLES30.glUniform1f(uSInflateLoc, 0.0052f * s)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gl.mesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        }
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glUniform1f(uSInkLoc, 0f)
        GLES30.glUniform1f(uSInflateLoc, 0f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gl.mesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glUseProgram(program)

        if (skin.santaCuff) {
            drawSantaCuffDecorations(skeleton)
        }
    }

    private fun drawSantaCuffDecorations(sk: Hand3DSkeleton) {
        val s = sk.palmRadiusX / 0.205f
        val wrist = sk.wristCenter
        val axis = (sk.forearmEnd - wrist).normalized()
        val c = lerpVec3(wrist, sk.forearmEnd, 0.28f)
        val ink = floatArrayOf(0.14f, 0.13f, 0.16f)

        val u = Vec3(0f, 1f, 0f).cross(axis).normalized()
        val v = axis.cross(u)
        val puffs = ArrayList<Vec3>()
        for (row in 0..1) {
            val along = (if (row == 0) -0.056f else 0.060f) * s
            val shift = row * 0.5f
            for (i in 0 until 10) {
                val a = (2.0 * PI * (i + shift) / 10.0).toFloat()
                puffs.add(c + axis * along + (u * cos(a) + v * sin(a)) * (0.132f * s))
            }
        }
        val r = 0.072f * s
        GLES30.glCullFace(GLES30.GL_FRONT)
        for (p in puffs) drawTransformedSphere(p, r + 0.0055f, r + 0.0055f, r + 0.0055f, ink[0], ink[1], ink[2], 0f, 2f)
        drawCapsuleSegment(c - axis * (0.07f * s), c + axis * (0.08f * s), 0.150f * s + 0.0055f, ink[0], ink[1], ink[2], 0f, 2f)
        GLES30.glCullFace(GLES30.GL_BACK)
        drawCapsuleSegment(c - axis * (0.06f * s), c + axis * (0.07f * s), 0.150f * s, 0.97f, 0.97f, 0.99f, 0.05f, 8f)
        for (p in puffs) drawTransformedSphere(p, r, r, r, 0.98f, 0.98f, 1f, 0.05f, 8f)

        // Gold bell
        val bell = c + Vec3(0f, 0.185f, 0.050f) * s
        drawTransformedSphere(bell, 0.048f * s, 0.048f * s, 0.048f * s, ink[0], ink[1], ink[2], 0f, 2f)
        drawTransformedSphere(bell, 0.041f * s, 0.041f * s, 0.041f * s, 0.95f, 0.79f, 0.30f, 0.8f, 80f, emissive = 0.08f)

        // Holly leaves & crimson berries on Left Santa cuff
        if (sk.hand == Hand.LEFT) {
            val h = c + Vec3(0f, 0.180f, -0.075f) * s
            for (sd in listOf(-1f, 1f)) {
                drawTransformedSphere(h + Vec3(sd * 0.054f * s, 0f, 0f), 0.056f * s, 0.015f * s, 0.028f * s, 0.18f, 0.55f, 0.29f, 0.2f, 20f)
            }
            for (o in listOf(Vec3(-0.022f, 0.015f, 0.006f), Vec3(0.022f, 0.015f, 0.008f), Vec3(0f, 0.024f, -0.024f))) {
                drawTransformedSphere(h + o * s, 0.018f * s, 0.018f * s, 0.018f * s, 0.83f, 0.15f, 0.24f, 0.4f, 40f)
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

    private fun createBeveledBoxMesh(): GlMesh {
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
        for (i in 0..stacks) {
            val phi = (PI * i / stacks).toFloat()
            val y = cos(phi)
            val r = sin(phi)
            for (j in 0..slices) {
                val theta = (2.0 * PI * j / slices).toFloat()
                val x = r * cos(theta)
                val z = r * sin(theta)
                verts.addAll(listOf(x, y, z, x, y, z))
            }
        }
        val ring = slices + 1
        for (i in 0 until stacks) {
            for (j in 0 until slices) {
                val a = (i * ring + j).toShort()
                val b = ((i + 1) * ring + j).toShort()
                val c = ((i + 1) * ring + j + 1).toShort()
                val d = (i * ring + j + 1).toShort()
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
        private const val TOON_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uViewProj;
uniform float uInflate;
out vec3 vWorldPos;
out vec3 vN;
void main() {
    vec3 p = aPos + aNormal * uInflate;
    vWorldPos = p;
    vN = aNormal;
    gl_Position = uViewProj * vec4(p, 1.0);
}
"""

        private const val TOON_FS = """#version 300 es
precision mediump float;
in vec3 vWorldPos;
in vec3 vN;
uniform vec3 uViewPos;
uniform vec3 uColor;
uniform vec3 uShadowColor;
uniform float uAlpha;
uniform float uInk;
uniform float uMode; // 0=Natural Skin, 1=Noel Toon, 2=Noir Silk, 3=Crystal 3D
out vec4 fragColor;
void main() {
    if (uInk > 0.5) {
        fragColor = vec4(0.14, 0.13, 0.16, uAlpha);
        return;
    }
    vec3 n = normalize(vN);
    vec3 v = normalize(uViewPos - vWorldPos);
    vec3 l1 = normalize(vec3(-0.45, 0.80, 0.35));
    vec3 l2 = normalize(vec3(0.55, 0.45, -0.58));
    vec3 h1 = normalize(l1 + v);
    float d = dot(n, l1);
    float ndv = max(dot(n, v), 0.0);
    vec3 col;
    float outAlpha = uAlpha;
    if (uMode > 0.5 && uMode < 1.5) {
        // Noel cartoon glove: crisp two-tone cel shading
        col = uColor * mix(vec3(0.83, 0.80, 0.89), vec3(1.0), clamp((d - 0.02) / 0.14, 0.0, 1.0));
    } else if (uMode > 1.5 && uMode < 2.5) {
        // Matte noir concert silk glove
        float diff1 = max(d, 0.0);
        float diff2 = max(dot(n, l2), 0.0) * 0.32;
        float sheen = pow(1.0 - ndv, 2.5) * 0.24;
        col = uColor * (0.42 + 0.58 * diff1 + diff2) + vec3(0.76, 0.72, 0.80) * sheen;
    } else if (uMode > 2.5) {
        // Translucent quartz crystal
        float fres = pow(1.0 - ndv, 2.2);
        float spec = pow(max(dot(n, h1), 0.0), 48.0) * 0.65;
        vec3 base = mix(uShadowColor, uColor, clamp(d * 0.5 + 0.5, 0.0, 1.0));
        col = base * (0.58 + 0.44 * max(d, 0.0)) + vec3(0.85, 0.92, 1.0) * (fres * 0.62 + spec);
        outAlpha = clamp(uAlpha * (0.65 + 0.35 * fres), 0.38, 0.96);
    } else {
        // Natural skin: soft wrap light, warm subsurface shadow, subtle rim & keybed bounce
        float k = clamp(d * 0.5 + 0.5, 0.0, 1.0);
        float wrap2 = clamp((dot(n, l2) + 0.35) / 1.35, 0.0, 1.0) * 0.16;
        float skinSheen = pow(max(dot(n, h1), 0.0), 12.0) * 0.05;
        vec3 keyBounce = vec3(0.10, 0.09, 0.08) * clamp(-n.y * 0.6 + 0.25, 0.0, 1.0);
        col = uColor * (mix(vec3(0.60, 0.48, 0.46), vec3(1.05, 1.02, 0.98), k * k) + wrap2 + keyBounce);
        col += vec3(0.11, 0.035, 0.025) * (1.0 - abs(d)) * 0.85 + vec3(1.0, 0.96, 0.92) * skinSheen;
    }
    fragColor = vec4(clamp(col, 0.0, 1.0), outAlpha);
}
"""

        private const val SKIN_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec4 aAttr;

uniform mat4 uViewProj;
uniform float uInflate;

out vec3 vWorldPos;
out vec3 vNormal;
out vec4 vAttr;

void main() {
    vec3 p = aPos + aNormal * uInflate;
    vWorldPos = p;
    vNormal = normalize(aNormal);
    vAttr = aAttr;
    gl_Position = uViewProj * vec4(p, 1.0);
}
"""

        private const val SKIN_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec4 vAttr; // x = nailMask, y = jointBlush, z = sleeveMask, w = ao

uniform vec3 uViewPos;
uniform vec3 uSkin;
uniform vec3 uSkinShadow;
uniform vec3 uSleeve;
uniform float uMode; // 0=Human 3D, 1=Noel Santa, 2=Noir Silk, 3=Crystal 3D
uniform float uAlpha;
uniform float uInk;

out vec4 fragColor;

void main() {
    if (uInk > 0.5) {
        fragColor = vec4(0.14, 0.13, 0.16, uAlpha);
        return;
    }

    vec3 N = normalize(vNormal);
    vec3 V = normalize(uViewPos - vWorldPos);
    float nail = clamp(vAttr.x, 0.0, 1.0);
    float blush = clamp(vAttr.y, 0.0, 1.0);
    float sleeve = clamp(vAttr.z, 0.0, 1.0);
    float ao = clamp(vAttr.w, 0.45, 1.0);

    vec3 col = uSkin;
    float outAlpha = uAlpha;

    if (uMode > 0.5 && uMode < 1.5) {
        // NOEL_FESTIVE: Crisp 2-tone cel-shaded cartoon white glove + red Santa sleeve
        vec3 base = mix(vec3(0.935, 0.922, 0.916), uSleeve, step(0.5, sleeve));
        vec3 L1 = normalize(vec3(-0.45, 0.80, 0.35));
        float lit = smoothstep(-0.22, -0.06, dot(N, L1));
        col = base * mix(vec3(0.83, 0.80, 0.89), vec3(1.0), lit) * mix(0.90, 1.0, ao);
    } else if (uMode > 1.5 && uMode < 2.5) {
        // NOIR_SILK: Matte woven dark concert glove
        vec3 L1 = normalize(vec3(-0.38, 0.85, 0.35));
        vec3 L2 = normalize(vec3(0.55, 0.45, -0.58));
        float diff1 = max(dot(N, L1), 0.0);
        float diff2 = max(dot(N, L2), 0.0) * 0.30;
        float sheen = pow(1.0 - max(dot(N, V), 0.0), 2.5) * 0.20;
        vec3 base = mix(uSkin, uSleeve, step(0.5, sleeve));
        col = base * (0.38 + 0.60 * diff1 + diff2) * ao + vec3(0.76, 0.72, 0.78) * sheen;
    } else if (uMode > 2.5) {
        // CRYSTAL_3D: Refractive translucent quartz
        vec3 L1 = normalize(vec3(-0.35, 0.88, 0.32));
        vec3 H1 = normalize(L1 + V);
        float ndv = max(dot(N, V), 0.0);
        float fres = pow(1.0 - ndv, 2.2);
        float spec = pow(max(dot(N, H1), 0.0), 56.0) * 0.68;
        vec3 base = mix(uSkinShadow, uSkin, 0.5 + 0.5 * dot(N, L1));
        base = mix(base, uSleeve, step(0.5, sleeve));
        col = base * (0.58 + 0.44 * max(dot(N, L1), 0.0)) * ao + vec3(0.85, 0.92, 1.0) * (fres * 0.62 + spec);
        outAlpha = clamp(uAlpha * (0.65 + 0.35 * fres), 0.38, 0.96);
    } else {
        // STUDIO_3D: Realistic 3D Human Skin + SSS + Knuckle Blush + Keratin Fingernails
        vec3 L1 = normalize(vec3(-0.34, 0.86, 0.38));
        vec3 L2 = normalize(vec3(0.58, 0.45, -0.55));
        vec3 H1 = normalize(L1 + V);

        if (sleeve > 0.5) {
            float diff1 = max(dot(N, L1), 0.0);
            float diff2 = max(dot(N, L2), 0.0) * 0.28;
            col = uSleeve * (0.34 + 0.64 * diff1 + diff2) * ao;
        } else {
            float ndl1 = dot(N, L1);
            float wrap1 = clamp((ndl1 + 0.50) / 1.50, 0.0, 1.0);
            float wrap2 = clamp((dot(N, L2) + 0.40) / 1.40, 0.0, 1.0) * 0.26;
            float ndv = max(dot(N, V), 0.0);

            // Warm hemoglobin subsurface scattering at shadow terminator & grazing edges
            float sssBand = pow(1.0 - ndv, 2.1) * (0.24 + 0.62 * (1.0 - wrap1)) +
                            smoothstep(-0.35, 0.25, ndl1) * (1.0 - smoothstep(0.05, 0.55, ndl1)) * 0.36;
            vec3 sssTint = vec3(0.92, 0.36, 0.24);

            // Natural knuckle & fingertip blush + crisp dorsal fingernail
            vec3 skinAlbedo = mix(uSkin, uSkin * vec3(1.04, 0.88, 0.83), blush * 0.52);
            vec3 nailCol = mix(uSkin * vec3(1.05, 0.93, 0.91), vec3(0.97, 0.90, 0.88), 0.72);
            vec3 albedo = mix(skinAlbedo, nailCol, nail);

            // Soft ivory keybed bounce underneath fingers
            vec3 keyBounce = vec3(0.24, 0.22, 0.19) * clamp(-N.y * 0.7 + 0.3, 0.0, 1.0);

            // Velvety matte skin + crisp glossy keratin ONLY on fingernails
            float skinSheen = pow(max(dot(N, H1), 0.0), 10.0) * 0.048;
            float nailSpec = pow(max(dot(N, H1), 0.0), 40.0) * 0.36 * nail;

            vec3 directLight = vec3(1.02, 0.97, 0.92) * wrap1 + vec3(0.78, 0.82, 0.94) * wrap2;
            vec3 ambient = mix(uSkinShadow * 0.56, vec3(0.45, 0.40, 0.37), 0.5 + 0.5 * N.y);

            col = albedo * (ambient + directLight * 0.76 + keyBounce) * ao
                + sssTint * (sssBand * 0.16 * (1.0 - nail * 0.6))
                + vec3(1.0, 0.96, 0.92) * (skinSheen + nailSpec);
        }
    }

    fragColor = vec4(clamp(col, 0.0, 1.0), outAlpha);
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
