package com.example.ui.performance3d

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.Matrix
import android.view.MotionEvent
import android.view.ScaleGestureDetector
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
import com.example.music.model.Hand
import com.example.ui.hands.AnatomicalHandMeshBuffer
import com.example.ui.hands.HandSkinPreset
import com.example.ui.hands.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

data class PerformanceCameraState(
    var yawDeg: Float = PerformanceCameraPreset.FULL_PIANO.yawDeg,
    var pitchDeg: Float = PerformanceCameraPreset.FULL_PIANO.pitchDeg,
    var distance: Float = PerformanceCameraPreset.FULL_PIANO.distance,
    var targetX: Float = PerformanceCameraPreset.FULL_PIANO.targetX,
    var targetY: Float = PerformanceCameraPreset.FULL_PIANO.targetY,
    var targetZ: Float = PerformanceCameraPreset.FULL_PIANO.targetZ
)

class PerformanceStageGlController {
    internal var glView: PerformanceStudioTextureView? = null
    @Volatile var settings: PerformanceSettings = PerformanceSettings()
    @Volatile var latestFrame: PerformanceFrameState? = null
    @Volatile var targetCamera: PerformanceCameraState = PerformanceCameraState()
    @Volatile var isPlaying: Boolean = false

    fun applyCameraPreset(preset: PerformanceCameraPreset) {
        targetCamera = PerformanceCameraState(
            yawDeg = preset.yawDeg,
            pitchDeg = preset.pitchDeg,
            distance = preset.distance,
            targetX = preset.targetX,
            targetY = preset.targetY,
            targetZ = preset.targetZ
        )
        glView?.requestRender()
    }

    fun setZoomDistance(distance: Float) {
        val cam = targetCamera
        targetCamera = cam.copy(distance = distance.coerceIn(2.0f, 16.5f))
        glView?.requestRender()
    }

    fun zoomBy(delta: Float) {
        setZoomDistance(targetCamera.distance + delta)
    }

    fun pushFrame(frame: PerformanceFrameState, currentSettings: PerformanceSettings, playing: Boolean) {
        latestFrame = frame
        settings = currentSettings
        isPlaying = playing
        glView?.requestRender()
    }
}

@Composable
fun PerformanceStudioGlView(
    controller: PerformanceStageGlController,
    onCameraUserDrag: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var boundView by remember { mutableStateOf<PerformanceStudioTextureView?>(null) }

    DisposableEffect(lifecycleOwner, boundView) {
        val view = boundView
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PerformanceStudioTextureView(ctx, controller, onCameraUserDrag).also {
                boundView = it
                controller.glView = it
            }
        },
        update = { view ->
            boundView = view
            controller.glView = view
        },
        onRelease = { view ->
            if (boundView === view) boundView = null
            if (controller.glView === view) controller.glView = null
            view.release()
        }
    )
}

internal class PerformanceStudioTextureView(
    context: Context,
    private val controller: PerformanceStageGlController,
    private val onCameraUserDrag: () -> Unit
) : TextureView(context), TextureView.SurfaceTextureListener {

    private var thread: RenderThread? = null
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val cam = controller.targetCamera
                val factor = detector.scaleFactor.coerceIn(0.75f, 1.35f)
                controller.targetCamera = cam.copy(distance = (cam.distance / factor).coerceIn(2.0f, 16.5f))
                onCameraUserDrag()
                requestRender()
                return true
            }
        }
    )

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    fun requestRender() = thread?.requestRender()
    fun onResume() = thread?.setPaused(false)
    fun onPause() = thread?.setPaused(true)
    fun release() {
        thread?.stopLoop()
        thread = null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                isDragging = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && event.pointerCount == 1 && !scaleDetector.isInProgress) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    lastTouchX = event.x
                    lastTouchY = event.y
                    val cam = controller.targetCamera
                    val newYaw = cam.yawDeg - dx * 0.34f
                    val newPitch = (cam.pitchDeg + dy * 0.28f).coerceIn(5f, 84f)
                    controller.targetCamera = cam.copy(yawDeg = newYaw, pitchDeg = newPitch)
                    onCameraUserDrag()
                    requestRender()
                } else if (event.pointerCount == 2) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    lastTouchX = event.x
                    lastTouchY = event.y
                    val cam = controller.targetCamera
                    controller.targetCamera = cam.copy(
                        targetX = (cam.targetX - dx * 0.004f).coerceIn(-2.2f, 2.2f),
                        targetY = (cam.targetY + dy * 0.004f).coerceIn(-0.6f, 1.8f)
                    )
                    requestRender()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        thread = RenderThread(surface, width, height, controller).apply { start() }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        thread?.resize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        release()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private class RenderThread(
        private val surfaceTexture: SurfaceTexture,
        @Volatile private var width: Int,
        @Volatile private var height: Int,
        private val controller: PerformanceStageGlController
    ) : Thread("PianoStudio3D-GL") {

        private val lock = Object()
        @Volatile private var running = true
        @Volatile private var paused = false
        @Volatile private var dirty = true

        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var renderer: PerformanceSceneRenderer? = null

        fun requestRender() {
            synchronized(lock) {
                dirty = true
                lock.notifyAll()
            }
        }

        fun setPaused(p: Boolean) {
            synchronized(lock) {
                paused = p
                lock.notifyAll()
            }
        }

        fun resize(w: Int, h: Int) {
            synchronized(lock) {
                width = w
                height = h
                dirty = true
                lock.notifyAll()
            }
        }

        fun stopLoop() {
            synchronized(lock) {
                running = false
                lock.notifyAll()
            }
            runCatching { join(800) }
        }

        override fun run() {
            if (!initEgl()) return
            renderer = PerformanceSceneRenderer().also { it.initGl() }
            while (running) {
                synchronized(lock) {
                    while (running && (paused || !dirty)) {
                        try {
                            lock.wait(120)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                    dirty = false
                }
                if (!running) break
                val r = renderer ?: break
                val moved = r.draw(width, height, controller)
                EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                if (moved) {
                    synchronized(lock) { dirty = true }
                }
            }
            renderer?.releaseGl()
            releaseEgl()
        }

        private fun initEgl(): Boolean {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
            val ver = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)) return false
            val attribList = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 24, EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numCfg = IntArray(1)
            EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numCfg, 0)
            val cfg = configs[0] ?: return false
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfg, surfaceTexture, intArrayOf(EGL14.EGL_NONE), 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) return false
            return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        }

        private fun releaseEgl() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            eglDisplay = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
        }
    }
}

private class GpuMesh(
    data: SimpleMeshData
) {
    val vbo: Int
    val ibo: Int
    val indexCount: Int = data.indices.size

    init {
        val ids = IntArray(2)
        GLES30.glGenBuffers(2, ids, 0)
        vbo = ids[0]
        ibo = ids[1]
        val vb: FloatBuffer = ByteBuffer.allocateDirect(data.vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data.vertices); position(0) }
        val ib: ShortBuffer = ByteBuffer.allocateDirect(data.indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(data.indices); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.vertices.size * 4, vb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, data.indices.size * 2, ib, GLES30.GL_STATIC_DRAW)
    }

    fun release() {
        GLES30.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
    }
}

/**
 * Real OpenGL ES 3.0 PBR-inspired renderer drawing:
 * - Curved Concert Grand Piano (with hinged lid, prop stick, harp, strings, legs, pedal lyre)
 * - Studio Upright Piano (vertical paneled cabinet, music ledge, pedal box)
 * - 88 physically animated keys (with gentle hand-coded accent tint on active keys)
 * - Bench + full articulated human pianist (torso, head, hair, shoulders, 2-bone arms, legs, shoes)
 * - High-resolution watertight AnatomicalHandMeshBuffer hands with 10 moving fingers
 * - 5 distinct lighting/stage environments
 */
private class PerformanceSceneRenderer {
    private var program = 0
    private var handProgram = 0
    private var uMvp = 0
    private var uModel = 0
    private var uColor = 0
    private var uSpec = 0
    private var uShininess = 0
    private var uCamPos = 0
    private var uKeyLight = 0
    private var uFillLight = 0
    private var uRimLight = 0
    private var uLightMult = 0

    private var hMvp = 0
    private var hSkin = 0
    private var hSleeve = 0
    private var hCamPos = 0
    private var hKeyLight = 0
    private var hRimLight = 0
    private var hLightMult = 0

    private lateinit var boxMesh: GpuMesh
    private lateinit var cylMesh: GpuMesh
    private lateinit var taperedCylMesh: GpuMesh
    private lateinit var sphereMesh: GpuMesh
    private lateinit var shadowDiscMesh: GpuMesh
    private lateinit var grandBodyMesh: GpuMesh
    private lateinit var grandLidMesh: GpuMesh

    private val leftHandBuf = AnatomicalHandMeshBuffer(Hand.LEFT)
    private val rightHandBuf = AnatomicalHandMeshBuffer(Hand.RIGHT)
    private var leftHandVbo = 0
    private var leftHandIbo = 0
    private var rightHandVbo = 0
    private var rightHandIbo = 0

    private val smoothCam = PerformanceCameraState()
    private var smoothLidDeg = GrandLidPosition.FULLY_OPEN.angleDeg
    private var autoCamTimer = 0f
    private var autoCamIdx = 0
    private val autoPresets = listOf(
        PerformanceCameraPreset.FULL_PIANO,
        PerformanceCameraPreset.THREE_QUARTER,
        PerformanceCameraPreset.HANDS_CLOSE,
        PerformanceCameraPreset.SIDE,
        PerformanceCameraPreset.CINEMATIC,
        PerformanceCameraPreset.KEYBOARD_CLOSE,
        PerformanceCameraPreset.FRONT
    )

    private val projM = FloatArray(16)
    private val viewM = FloatArray(16)
    private val vpM = FloatArray(16)
    private val modelM = FloatArray(16)
    private val mvpM = FloatArray(16)
    private var lastFrameNs = System.nanoTime()

    fun initGl() {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glFrontFace(GLES30.GL_CCW)

        program = compileProgram(SIMPLE_VERT, SIMPLE_FRAG)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uColor = GLES30.glGetUniformLocation(program, "uColor")
        uSpec = GLES30.glGetUniformLocation(program, "uSpec")
        uShininess = GLES30.glGetUniformLocation(program, "uShininess")
        uCamPos = GLES30.glGetUniformLocation(program, "uCamPos")
        uKeyLight = GLES30.glGetUniformLocation(program, "uKeyLight")
        uFillLight = GLES30.glGetUniformLocation(program, "uFillLight")
        uRimLight = GLES30.glGetUniformLocation(program, "uRimLight")
        uLightMult = GLES30.glGetUniformLocation(program, "uLightMult")

        handProgram = compileProgram(HAND_VERT, HAND_FRAG)
        hMvp = GLES30.glGetUniformLocation(handProgram, "uMvp")
        hSkin = GLES30.glGetUniformLocation(handProgram, "uSkin")
        hSleeve = GLES30.glGetUniformLocation(handProgram, "uSleeve")
        hCamPos = GLES30.glGetUniformLocation(handProgram, "uCamPos")
        hKeyLight = GLES30.glGetUniformLocation(handProgram, "uKeyLight")
        hRimLight = GLES30.glGetUniformLocation(handProgram, "uRimLight")
        hLightMult = GLES30.glGetUniformLocation(handProgram, "uLightMult")

        boxMesh = GpuMesh(PerformanceSceneMeshBuilder.buildUnitBox())
        cylMesh = GpuMesh(PerformanceSceneMeshBuilder.buildCylinder(24, 1.0f))
        taperedCylMesh = GpuMesh(PerformanceSceneMeshBuilder.buildCylinder(24, 0.72f))
        sphereMesh = GpuMesh(PerformanceSceneMeshBuilder.buildSphere(18, 26))
        shadowDiscMesh = GpuMesh(PerformanceSceneMeshBuilder.buildDisc(28))
        val outline = PerformanceSceneMeshBuilder.grandPianoOutline()
        grandBodyMesh = GpuMesh(PerformanceSceneMeshBuilder.buildExtrudedPolygon(outline, -0.44f, 0.06f))
        grandLidMesh = GpuMesh(PerformanceSceneMeshBuilder.buildExtrudedPolygon(outline, 0f, 0.055f))

        val ids = IntArray(4)
        GLES30.glGenBuffers(4, ids, 0)
        leftHandVbo = ids[0]; leftHandIbo = ids[1]
        rightHandVbo = ids[2]; rightHandIbo = ids[3]
        uploadShortIbo(leftHandIbo, leftHandBuf.indices)
        uploadShortIbo(rightHandIbo, rightHandBuf.indices)
    }

    fun releaseGl() {
        boxMesh.release(); cylMesh.release(); taperedCylMesh.release()
        sphereMesh.release(); shadowDiscMesh.release()
        grandBodyMesh.release(); grandLidMesh.release()
        GLES30.glDeleteBuffers(4, intArrayOf(leftHandVbo, leftHandIbo, rightHandVbo, rightHandIbo), 0)
        GLES30.glDeleteProgram(program)
        GLES30.glDeleteProgram(handProgram)
    }

    fun draw(width: Int, height: Int, controller: PerformanceStageGlController): Boolean {
        val now = System.nanoTime()
        val dt = ((now - lastFrameNs) / 1e9f).coerceIn(0.004f, 0.05f)
        lastFrameNs = now
        val s = controller.settings
        val env = s.environment
        val bgBright = s.backgroundBrightness.coerceIn(0.35f, 1.5f)
        val lightMult = s.lightingIntensity.coerceIn(0.4f, 1.6f)

        // Optional slow Auto-Camera Director (every ~9s during playback)
        var keepAnimating = false
        if (s.autoCameraEnabled && controller.isPlaying) {
            autoCamTimer += dt
            keepAnimating = true
            if (autoCamTimer >= 9.5f) {
                autoCamTimer = 0f
                autoCamIdx = (autoCamIdx + 1) % autoPresets.size
                controller.applyCameraPreset(autoPresets[autoCamIdx])
            }
        }

        // Smooth camera interpolation toward target
        val tc = controller.targetCamera
        val camAlpha = (dt * (4.5f + s.cameraMovementIntensity * 3.5f)).coerceIn(0.04f, 0.35f)
        smoothCam.yawDeg += (tc.yawDeg - smoothCam.yawDeg) * camAlpha
        smoothCam.pitchDeg += (tc.pitchDeg - smoothCam.pitchDeg) * camAlpha
        smoothCam.distance += (tc.distance - smoothCam.distance) * camAlpha
        smoothCam.targetX += (tc.targetX - smoothCam.targetX) * camAlpha
        smoothCam.targetY += (tc.targetY - smoothCam.targetY) * camAlpha
        smoothCam.targetZ += (tc.targetZ - smoothCam.targetZ) * camAlpha

        if (kotlin.math.abs(tc.yawDeg - smoothCam.yawDeg) > 0.08f ||
            kotlin.math.abs(tc.pitchDeg - smoothCam.pitchDeg) > 0.08f ||
            kotlin.math.abs(tc.distance - smoothCam.distance) > 0.01f
        ) {
            keepAnimating = true
        }

        val targetLid = s.lidPosition.angleDeg
        smoothLidDeg += (targetLid - smoothLidDeg) * (dt * 6f).coerceIn(0.05f, 0.4f)
        if (kotlin.math.abs(targetLid - smoothLidDeg) > 0.1f) keepAnimating = true

        GLES30.glViewport(0, 0, width.coerceAtLeast(1), height.coerceAtLeast(1))
        GLES30.glClearColor(
            (env.skyBottom[0] * bgBright).coerceIn(0f, 1f),
            (env.skyBottom[1] * bgBright).coerceIn(0f, 1f),
            (env.skyBottom[2] * bgBright).coerceIn(0f, 1f),
            1f
        )
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        // Widen FOV slightly on tall portrait phones so the full 88-key piano stays in frame!
        val verticalFovDeg = when {
            aspect < 0.72f -> 58f
            aspect < 1.0f -> 50f
            else -> 42f
        }
        Matrix.perspectiveM(projM, 0, verticalFovDeg, aspect, 0.1f, 80f)

        val yawRad = smoothCam.yawDeg * PI.toFloat() / 180f
        val pitchRad = smoothCam.pitchDeg * PI.toFloat() / 180f
        val camX = smoothCam.targetX + sin(yawRad) * cos(pitchRad) * smoothCam.distance
        val camY = (smoothCam.targetY + sin(pitchRad) * smoothCam.distance).coerceAtLeast(-0.85f)
        val camZ = smoothCam.targetZ + cos(yawRad) * cos(pitchRad) * smoothCam.distance
        Matrix.setLookAtM(viewM, 0, camX, camY, camZ, smoothCam.targetX, smoothCam.targetY, smoothCam.targetZ, 0f, 1f, 0f)
        Matrix.multiplyMM(vpM, 0, projM, 0, viewM, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uCamPos, camX, camY, camZ)
        GLES30.glUniform3fv(uKeyLight, 1, env.keyLightColor, 0)
        GLES30.glUniform3fv(uFillLight, 1, env.fillLightColor, 0)
        GLES30.glUniform3fv(uRimLight, 1, env.rimLightColor, 0)
        GLES30.glUniform1f(uLightMult, lightMult)

        // 1. Studio Floor, Carpet, Grounded Shadows & Acoustic Stage Backdrop
        drawBox(0f, -1.32f, -0.5f, 28f, 0.08f, 28f, env.floorColor[0] * bgBright, env.floorColor[1] * bgBright, env.floorColor[2] * bgBright, 0.36f, 28f)
        // Subtle woven stage rug beneath piano & bench
        drawBox(0f, -1.275f, -0.95f, 7.2f, 0.02f, 8.6f, env.wallColor[0] * 0.70f, env.wallColor[1] * 0.62f, env.wallColor[2] * 0.76f, 0.06f, 8f)
        drawBox(0f, -1.272f, -0.95f, 7.28f, 0.015f, 8.68f, env.accentColor[0] * 0.28f, env.accentColor[1] * 0.24f, env.accentColor[2] * 0.34f, 0.12f, 12f)
        if (s.qualityTier.drawEnvironmentProps) {
            // Back acoustic slat wall & warm accent pillars
            drawBox(0f, 2.5f, -9.2f, 28f, 9.0f, 0.28f, env.wallColor[0] * bgBright, env.wallColor[1] * bgBright, env.wallColor[2] * bgBright, 0.12f, 14f)
            for (px in listOf(-7.2f, -3.6f, 0f, 3.6f, 7.2f)) {
                drawBox(px, 2.3f, -9.00f, 0.22f, 8.4f, 0.16f, env.accentColor[0] * 0.44f, env.accentColor[1] * 0.38f, env.accentColor[2] * 0.46f, 0.55f, 44f)
            }
        }
        // Soft grounded shadow under piano footprint & bench
        drawShadowDisc(-0.35f, -1.262f, -1.95f, 3.1f, 3.3f)
        drawShadowDisc(0f, -1.261f, 1.88f, 1.25f, 0.72f)

        val frame = controller.latestFrame
        val f = s.finish
        val sustainDown = frame?.body?.sustainPedalPress ?: 0f
        val sostenutoDown = frame?.body?.sostenutoPedalPress ?: 0f
        val softDown = frame?.body?.softPedalPress ?: 0f

        // 2. Instrument Model (Grand Piano vs Upright Piano)
        if (s.instrument == PianoInstrumentType.GRAND_PIANO) {
            drawGrandPiano(f, smoothLidDeg, sustainDown, sostenutoDown, softDown)
        } else {
            drawUprightPiano(f, sustainDown, sostenutoDown, softDown)
        }

        // 3. Concert Bench (tufted leather cushion + lacquer frame + brass leveling ferrules)
        val benchZ = if (s.instrument == PianoInstrumentType.GRAND_PIANO) 1.88f else 1.84f
        drawBox(0f, -0.34f, benchZ, 1.96f, 0.12f, 0.88f, 0.08f, 0.07f, 0.09f, 0.42f, 28f)
        drawBox(0f, -0.44f, benchZ, 1.86f, 0.09f, 0.80f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        for ((lx, lz) in listOf(-0.82f to -0.30f, 0.82f to -0.30f, -0.82f to 0.30f, 0.82f to 0.30f)) {
            drawLimb(Vec3(lx, -0.48f, benchZ + lz), Vec3(lx, -1.22f, benchZ + lz), 0.068f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess, tapered = true)
            drawLimb(Vec3(lx, -1.22f, benchZ + lz), Vec3(lx, -1.27f, benchZ + lz), 0.056f, 0.82f, 0.66f, 0.30f, 0.90f, 88f)
        }

        // 4. 88 Animated Piano Keys
        if (frame != null) {
            drawKeyboardKeys(frame)
            // 5. Full Articulated Pianist Body (tailored silhouette, face, hair, cuffs, shoes)
            drawPianistBody(frame.body, s.character)
            // 6. High-Resolution Watertight 5-Finger Hands with camera-accurate lighting
            drawArticulatedHands(frame, s.character, camX, camY, camZ, env, lightMult)
        }

        return keepAnimating
    }

    private fun drawGrandPiano(f: PianoFinish, lidDeg: Float, sustain: Float, sostenuto: Float, soft: Float) {
        // Curved Grand Rim Body (solid outward CCW extrusion)
        Matrix.setIdentityM(modelM, 0)
        drawMesh(grandBodyMesh, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        // Warm spruce soundboard & gold cast-iron harp plate inside rim
        drawBox(-0.62f, 0.062f, -1.95f, 2.72f, 0.024f, 2.95f, 0.62f, 0.48f, 0.22f, 0.78f, 68f)
        // Cast-iron harp strut bars & diagonal brass fan strings
        drawBox(-1.10f, 0.078f, -2.10f, 0.14f, 0.025f, 2.9f, 0.76f, 0.60f, 0.26f, 0.88f, 84f)
        drawBox(-0.15f, 0.078f, -1.85f, 0.12f, 0.025f, 2.3f, 0.76f, 0.60f, 0.26f, 0.88f, 84f)
        for (i in 0 until 14) {
            val sx = -1.78f + i * 0.18f
            val szLen = (2.85f - i * 0.10f).coerceAtLeast(1.25f)
            drawBox(sx, 0.088f, -0.68f - szLen * 0.5f, 0.018f, 0.012f, szLen, 0.88f, 0.84f, 0.72f, 0.92f, 96f)
        }
        // Crimson felt hitch-pin ribbon
        drawBox(-0.42f, 0.086f, -0.78f, 3.35f, 0.020f, 0.10f, 0.52f, 0.08f, 0.09f, 0.10f, 10f)
        // Keybed slab + left/right sculpted cheek blocks + fallboard + crimson back key felt
        drawBox(0f, -0.14f, 0.06f, 4.66f, 0.18f, 1.32f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawBox(-2.26f, 0.04f, 0.04f, 0.16f, 0.26f, 1.28f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawBox(2.26f, 0.04f, 0.04f, 0.16f, 0.26f, 1.28f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawBox(0f, 0.14f, -0.66f, 4.42f, 0.30f, 0.12f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        // Red felt ribbon behind keys
        drawBox(0f, 0.012f, -0.61f, 4.32f, 0.028f, 0.035f, 0.58f, 0.06f, 0.08f, 0.08f, 8f)
        // Subtle brass front nameplate decal
        drawBox(0f, 0.13f, -0.595f, 0.52f, 0.042f, 0.014f, 0.86f, 0.70f, 0.34f, 0.94f, 96f)

        // Music desk angled behind keybed + open ivory sheet music pages
        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, 0f, 0.52f, -0.82f)
        Matrix.rotateM(modelM, 0, -18f, 1f, 0f, 0f)
        Matrix.scaleM(modelM, 0, 2.15f, 0.56f, 0.04f)
        drawMesh(boxMesh, f.baseR * 1.15f, f.baseG * 1.15f, f.baseB * 1.15f, f.specularStrength * 0.8f, f.shininess)
        drawSheetMusicOnStand(0f, 0.54f, -0.785f, -18f)

        // Openable Hinged Lid along straight bass spine (-2.32 X) + brass hinges
        for (hz in listOf(-0.85f, -2.05f, -3.25f)) {
            drawBox(-2.32f, 0.08f, hz, 0.06f, 0.04f, 0.18f, 0.84f, 0.68f, 0.30f, 0.92f, 90f)
        }
        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, -2.32f, 0.08f, 0f)
        Matrix.rotateM(modelM, 0, lidDeg, 0f, 0f, 1f)
        Matrix.translateM(modelM, 0, 2.32f, 0f, 0f)
        drawMesh(grandLidMesh, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)

        // Lid prop stick when open
        if (lidDeg > 2f) {
            val stickH = sin(lidDeg * PI.toFloat() / 180f) * 3.15f
            drawLimb(Vec3(1.55f, 0.06f, -1.05f), Vec3(1.55f - stickH * 0.18f, 0.08f + stickH, -1.05f), 0.036f, f.baseR, f.baseG, f.baseB, 0.65f, 52f)
        }

        // 3 Sculpted Tapered Concert Legs + Brass Ferrules & Casters + Contact Shadows
        for ((lx, lz) in listOf(-1.95f to -0.15f, 1.95f to -0.15f, -1.25f to -3.85f)) {
            drawShadowDisc(lx, -1.258f, lz, 0.34f, 0.34f)
            drawBox(lx, -0.34f, lz, 0.28f, 0.18f, 0.28f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
            drawLimb(Vec3(lx, -0.40f, lz), Vec3(lx, -1.16f, lz), 0.12f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess, tapered = true)
            drawLimb(Vec3(lx, -1.15f, lz), Vec3(lx, -1.26f, lz), 0.072f, 0.84f, 0.68f, 0.30f, 0.94f, 96f)
        }

        // Pedal Lyre + Brass Connecting Rods + 3 Moving Brass Pedals
        drawBox(0f, -1.18f, 0.02f, 0.98f, 0.14f, 0.28f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawLimb(Vec3(-0.36f, -0.20f, 0.02f), Vec3(-0.36f, -1.18f, 0.02f), 0.048f, f.baseR, f.baseG, f.baseB, 0.6f, 48f)
        drawLimb(Vec3(0.36f, -0.20f, 0.02f), Vec3(0.36f, -1.18f, 0.02f), 0.048f, f.baseR, f.baseG, f.baseB, 0.6f, 48f)
        for (rx in listOf(-0.22f, 0f, 0.22f)) {
            drawLimb(Vec3(rx, -0.20f, 0.02f), Vec3(rx, -1.14f, 0.02f), 0.015f, 0.82f, 0.66f, 0.30f, 0.92f, 90f)
        }
        drawPedals(0.16f, sustain, sostenuto, soft)
    }

    private fun drawUprightPiano(f: PianoFinish, sustain: Float, sostenuto: Float, soft: Float) {
        // Vertical Cabinet Main Body
        drawBox(0f, 0.48f, -1.16f, 4.66f, 3.48f, 1.08f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        // Top decorative crown lid & brass edge trim
        drawBox(0f, 2.25f, -1.14f, 4.78f, 0.09f, 1.18f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        // Keybed & sculpted cheek blocks + red key felt
        drawBox(0f, -0.14f, -0.02f, 4.66f, 0.18f, 1.24f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawBox(-2.26f, 0.04f, -0.04f, 0.16f, 0.26f, 1.18f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawBox(2.26f, 0.04f, -0.04f, 0.16f, 0.26f, 1.18f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawBox(0f, 0.012f, -0.61f, 4.32f, 0.028f, 0.035f, 0.58f, 0.06f, 0.08f, 0.08f, 8f)
        // Front vertical paneled frame recess + subtle brass trim + music ledge + sheet music
        drawBox(0f, 1.08f, -0.60f, 4.22f, 1.38f, 0.04f, f.baseR * 1.18f + 0.015f, f.baseG * 1.18f + 0.015f, f.baseB * 1.18f + 0.015f, f.specularStrength, f.shininess)
        drawBox(0f, 0.36f, -0.54f, 2.86f, 0.05f, 0.18f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
        drawBox(0f, 0.15f, -0.60f, 0.52f, 0.04f, 0.016f, 0.86f, 0.70f, 0.34f, 0.94f, 96f)
        drawSheetMusicOnStand(0f, 0.68f, -0.55f, -6f)
        // Front legs/toe blocks + brass casters
        for (lx in listOf(-2.06f, 2.06f)) {
            drawShadowDisc(lx, -1.258f, -0.06f, 0.28f, 0.28f)
            drawBox(lx, -0.74f, -0.06f, 0.18f, 1.06f, 0.26f, f.baseR, f.baseG, f.baseB, f.specularStrength, f.shininess)
            drawLimb(Vec3(lx, -1.22f, -0.06f), Vec3(lx, -1.27f, -0.06f), 0.072f, 0.84f, 0.68f, 0.30f, 0.94f, 96f)
        }
        drawPedals(0.10f, sustain, sostenuto, soft)
    }

    private fun drawSheetMusicOnStand(cx: Float, cy: Float, cz: Float, tiltDeg: Float) {
        // Left & right ivory music pages with subtle printed staff bands
        for (side in listOf(-0.42f, 0.42f)) {
            Matrix.setIdentityM(modelM, 0)
            Matrix.translateM(modelM, 0, cx + side, cy, cz)
            Matrix.rotateM(modelM, 0, tiltDeg, 1f, 0f, 0f)
            Matrix.scaleM(modelM, 0, 0.76f, 0.92f, 0.018f)
            drawMesh(boxMesh, 0.94f, 0.91f, 0.84f, 0.12f, 10f)
        }
    }

    private fun drawPedals(baseZ: Float, sustain: Float, sostenuto: Float, soft: Float) {
        val brassR = 0.85f; val brassG = 0.68f; val brassB = 0.30f
        drawBox(-0.22f, -1.20f - soft * 0.045f, baseZ, 0.08f, 0.032f, 0.30f, brassR, brassG, brassB, 0.94f, 96f)
        drawBox(0.0f, -1.20f - sostenuto * 0.045f, baseZ, 0.08f, 0.032f, 0.30f, brassR, brassG, brassB, 0.94f, 96f)
        drawBox(0.22f, -1.20f - sustain * 0.045f, baseZ, 0.08f, 0.032f, 0.30f, brassR, brassG, brassB, 0.94f, 96f)
    }

    private fun drawKeyboardKeys(frame: PerformanceFrameState) {
        val keybedW = 4.30f
        val zBack = -0.62f
        val zFrontW = 0.56f
        val zFrontB = 0.14f
        val lenW = zFrontW - zBack
        val lenB = zFrontB - zBack

        // White keys first
        for (k in frame.keys) {
            if (k.isBlack) continue
            val depth = frame.keyPressDepths.getOrElse(k.midi) { 0f }
            val dipY = depth * 0.048f
            val cx = ((k.xFraction + k.widthFraction * 0.5f) - 0.5f) * keybedW
            val kw = (k.widthFraction * keybedW * 0.92f).coerceAtLeast(0.02f)
            val hand = frame.activeMidiHands[k.midi]
            val r = when {
                depth > 0.1f && hand == Hand.LEFT -> 0.68f
                depth > 0.1f && hand == Hand.RIGHT -> 0.95f
                else -> 0.95f
            }
            val g = when {
                depth > 0.1f && hand == Hand.LEFT -> 0.56f
                depth > 0.1f && hand == Hand.RIGHT -> 0.80f
                else -> 0.93f
            }
            val b = when {
                depth > 0.1f && hand == Hand.LEFT -> 0.95f
                depth > 0.1f && hand == Hand.RIGHT -> 0.45f
                else -> 0.89f
            }
            drawBox(cx, -0.04f - dipY, (zBack + zFrontW) * 0.5f, kw, 0.08f, lenW, r, g, b, 0.55f, 44f)
        }
        // Black keys on top
        for (k in frame.keys) {
            if (!k.isBlack) continue
            val depth = frame.keyPressDepths.getOrElse(k.midi) { 0f }
            val dipY = depth * 0.038f
            val cx = ((k.xFraction + k.widthFraction * 0.5f) - 0.5f) * keybedW
            val kw = (k.widthFraction * keybedW * 0.94f).coerceAtLeast(0.015f)
            val hand = frame.activeMidiHands[k.midi]
            val r = if (depth > 0.1f) (if (hand == Hand.LEFT) 0.50f else 0.88f) else 0.06f
            val g = if (depth > 0.1f) (if (hand == Hand.LEFT) 0.36f else 0.68f) else 0.06f
            val b = if (depth > 0.1f) (if (hand == Hand.LEFT) 0.88f else 0.30f) else 0.08f
            drawBox(cx, 0.042f - dipY, (zBack + zFrontB) * 0.5f, kw, 0.072f, lenB, r, g, b, 0.72f, 64f)
        }
    }

    private fun drawPianistBody(b: BodyKinematicsState, ch: PianistCharacterPreset) {
        val skin = ch.skinRgb; val hair = ch.hairRgb; val coat = ch.coatRgb; val pants = ch.trousersRgb
        // Tailored torso (pelvis -> waist -> upper chest) with solid outward geometry
        drawSphere(b.pelvis, 0.36f * ch.shoulderScale, 0.22f, 0.24f, pants[0], pants[1], pants[2], 0.14f, 14f)
        drawLimb(b.pelvis, b.spineMid, 0.31f * ch.shoulderScale, coat[0], coat[1], coat[2], 0.18f, 18f, tapered = false)
        drawLimb(b.spineMid, b.neckBase, 0.37f * ch.shoulderScale, coat[0], coat[1], coat[2], 0.20f, 22f, tapered = false)
        drawSphere(b.neckBase + Vec3(0f, -0.08f, 0f), 0.34f * ch.shoulderScale, 0.17f, 0.21f, coat[0], coat[1], coat[2], 0.20f, 22f)
        drawLimb(b.leftShoulder, b.rightShoulder, 0.165f, coat[0], coat[1], coat[2], 0.20f, 22f)
        // Crisp white dress shirt front & collar peeking cleanly at the neckline
        drawSphere(b.neckBase + Vec3(0f, -0.10f, -0.14f), 0.12f, 0.15f, 0.08f, 0.92f, 0.90f, 0.87f, 0.12f, 12f)
        drawSphere(b.neckBase + Vec3(0f, -0.02f, 0f), 0.128f, 0.095f, 0.128f, 0.92f, 0.90f, 0.87f, 0.12f, 12f)
        // Neck & sculpted human head (chin/jaw -> face -> ears -> multi-volume hair)
        drawLimb(b.neckBase, b.headCenter + Vec3(0f, -0.08f, 0f), 0.098f, skin[0], skin[1], skin[2], 0.22f, 16f, tapered = true)
        drawSphere(b.headCenter, 0.215f, 0.265f, 0.232f, skin[0], skin[1], skin[2], 0.24f, 18f)
        drawSphere(b.headCenter + Vec3(-0.205f, -0.01f, 0.01f), 0.042f, 0.068f, 0.036f, skin[0] * 0.94f, skin[1] * 0.90f, skin[2] * 0.90f, 0.2f, 14f)
        drawSphere(b.headCenter + Vec3(0.205f, -0.01f, 0.01f), 0.042f, 0.068f, 0.036f, skin[0] * 0.94f, skin[1] * 0.90f, skin[2] * 0.90f, 0.2f, 14f)
        // Hair crown + back volume
        drawSphere(b.headCenter + Vec3(0f, 0.082f, 0.036f), 0.234f, 0.220f, 0.242f, hair[0], hair[1], hair[2], 0.34f, 32f)
        drawSphere(b.headCenter + Vec3(0f, -0.015f, 0.14f), 0.205f, 0.185f, 0.145f, hair[0], hair[1], hair[2], 0.30f, 28f)
        // Arms (rounded shoulders -> tapered upper arms -> rounded elbows)
        drawSphere(b.leftShoulder, 0.148f, 0.148f, 0.148f, coat[0], coat[1], coat[2], 0.18f, 20f)
        drawSphere(b.rightShoulder, 0.148f, 0.148f, 0.148f, coat[0], coat[1], coat[2], 0.18f, 20f)
        drawLimb(b.leftShoulder, b.leftElbow, 0.122f, coat[0], coat[1], coat[2], 0.18f, 20f, tapered = true)
        drawLimb(b.rightShoulder, b.rightElbow, 0.122f, coat[0], coat[1], coat[2], 0.18f, 20f, tapered = true)
        drawSphere(b.leftElbow, 0.098f, 0.098f, 0.098f, coat[0], coat[1], coat[2], 0.18f, 20f)
        drawSphere(b.rightElbow, 0.098f, 0.098f, 0.098f, coat[0], coat[1], coat[2], 0.18f, 20f)
        // Legs (rounded hips -> tapered thighs -> knees -> shins -> glossy dress shoes)
        drawSphere(b.leftHip, 0.14f, 0.13f, 0.14f, pants[0], pants[1], pants[2], 0.14f, 14f)
        drawSphere(b.rightHip, 0.14f, 0.13f, 0.14f, pants[0], pants[1], pants[2], 0.14f, 14f)
        drawLimb(b.leftHip, b.leftKnee, 0.148f, pants[0], pants[1], pants[2], 0.15f, 14f, tapered = true)
        drawLimb(b.rightHip, b.rightKnee, 0.148f, pants[0], pants[1], pants[2], 0.15f, 14f, tapered = true)
        drawSphere(b.leftKnee, 0.105f, 0.105f, 0.105f, pants[0], pants[1], pants[2], 0.15f, 14f)
        drawSphere(b.rightKnee, 0.105f, 0.105f, 0.105f, pants[0], pants[1], pants[2], 0.15f, 14f)
        drawLimb(b.leftKnee, b.leftAnkle, 0.112f, pants[0], pants[1], pants[2], 0.15f, 14f, tapered = true)
        drawLimb(b.rightKnee, b.rightAnkle, 0.112f, pants[0], pants[1], pants[2], 0.15f, 14f, tapered = true)
        drawLimb(b.leftAnkle, b.leftToe, 0.086f, 0.04f, 0.04f, 0.05f, 0.78f, 64f, tapered = true)
        drawLimb(b.rightAnkle, b.rightToe, 0.086f, 0.04f, 0.04f, 0.05f, 0.78f, 64f, tapered = true)
    }

    private fun drawArticulatedHands(
        frame: PerformanceFrameState,
        ch: PianistCharacterPreset,
        camX: Float,
        camY: Float,
        camZ: Float,
        env: PerformanceEnvironmentPreset,
        lightMult: Float
    ) {
        // Connect tapered forearms + crisp white shirt cuffs seamlessly into the wrists
        val coat = ch.coatRgb
        val leftWristJoin = frame.leftSkeleton.wristCenter + Vec3(0f, 0f, 0.34f)
        val rightWristJoin = frame.rightSkeleton.wristCenter + Vec3(0f, 0f, 0.34f)
        drawLimb(frame.body.leftElbow, leftWristJoin, 0.098f, coat[0], coat[1], coat[2], 0.18f, 18f, tapered = true)
        drawLimb(frame.body.rightElbow, rightWristJoin, 0.098f, coat[0], coat[1], coat[2], 0.18f, 18f, tapered = true)
        drawLimb(leftWristJoin + Vec3(0f, 0f, 0.04f), frame.leftSkeleton.wristCenter + Vec3(0f, 0f, 0.28f), 0.078f, 0.93f, 0.91f, 0.88f, 0.14f, 14f)
        drawLimb(rightWristJoin + Vec3(0f, 0f, 0.04f), frame.rightSkeleton.wristCenter + Vec3(0f, 0f, 0.28f), 0.078f, 0.93f, 0.91f, 0.88f, 0.14f, 14f)

        leftHandBuf.updateFromSkeleton(frame.leftSkeleton, HandSkinPreset.STUDIO_3D)
        rightHandBuf.updateFromSkeleton(frame.rightSkeleton, HandSkinPreset.STUDIO_3D)
        uploadFloatVbo(leftHandVbo, leftHandBuf.vertexData)
        uploadFloatVbo(rightHandVbo, rightHandBuf.vertexData)

        GLES30.glUseProgram(handProgram)
        GLES30.glUniformMatrix4fv(hMvp, 1, false, vpM, 0)
        GLES30.glUniform3fv(hSkin, 1, ch.skinRgb, 0)
        GLES30.glUniform3fv(hSleeve, 1, ch.coatRgb, 0)
        GLES30.glUniform1f(hLightMult, lightMult)
        GLES30.glUniform3fv(hKeyLight, 1, env.keyLightColor, 0)
        GLES30.glUniform3fv(hRimLight, 1, env.rimLightColor, 0)
        GLES30.glUniform3f(hCamPos, camX, camY, camZ)

        drawHandMesh(leftHandVbo, leftHandIbo, leftHandBuf.indexCount)
        drawHandMesh(rightHandVbo, rightHandIbo, rightHandBuf.indexCount)
        GLES30.glUseProgram(program)
    }

    private fun drawHandMesh(vbo: Int, ibo: Int, idxCount: Int) {
        val stride = AnatomicalHandMeshBuffer.FLOATS_PER_VERTEX * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 24)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, idxCount, GLES30.GL_UNSIGNED_SHORT, 0)
    }

    private fun drawBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float, spec: Float, shine: Float) {
        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, cx, cy, cz)
        Matrix.scaleM(modelM, 0, sx, sy, sz)
        drawMesh(boxMesh, r, g, b, spec, shine)
    }

    private fun drawSphere(c: Vec3, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float, spec: Float, shine: Float) {
        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, c.x, c.y, c.z)
        Matrix.scaleM(modelM, 0, sx, sy, sz)
        drawMesh(sphereMesh, r, g, b, spec, shine)
    }

    private fun drawShadowDisc(cx: Float, cy: Float, cz: Float, rx: Float, rz: Float) {
        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, cx, cy, cz)
        Matrix.scaleM(modelM, 0, rx, 1f, rz)
        drawMesh(shadowDiscMesh, 0.015f, 0.012f, 0.018f, 0.0f, 4f)
    }

    private fun drawLimb(
        a: Vec3,
        b: Vec3,
        radius: Float,
        r: Float,
        g: Float,
        bl: Float,
        spec: Float,
        shine: Float,
        tapered: Boolean = false
    ) {
        val diff = b - a
        val len = diff.length().coerceAtLeast(1e-4f)
        val mid = Vec3((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f, (a.z + b.z) * 0.5f)
        val dir = diff.normalized()
        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, mid.x, mid.y, mid.z)
        val dot = dir.y.coerceIn(-1f, 1f)
        if (dot < 0.9999f) {
            if (dot < -0.9999f) {
                Matrix.rotateM(modelM, 0, 180f, 1f, 0f, 0f)
            } else {
                val ax = dir.z
                val az = -dir.x
                val angleDeg = (acos(dot) * 180f / PI.toFloat())
                Matrix.rotateM(modelM, 0, angleDeg, ax, 0f, az)
            }
        }
        Matrix.scaleM(modelM, 0, radius, len, radius)
        drawMesh(if (tapered) taperedCylMesh else cylMesh, r, g, bl, spec, shine)
    }

    private fun drawMesh(mesh: GpuMesh, r: Float, g: Float, b: Float, spec: Float, shine: Float) {
        Matrix.multiplyMM(mvpM, 0, vpM, 0, modelM, 0)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpM, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelM, 0)
        GLES30.glUniform3f(uColor, r, g, b)
        GLES30.glUniform1f(uSpec, spec)
        GLES30.glUniform1f(uShininess, shine)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mesh.vbo)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.ibo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
    }

    private fun uploadFloatVbo(vbo: Int, data: FloatArray) {
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(data).position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_DYNAMIC_DRAW)
    }

    private fun uploadShortIbo(ibo: Int, data: ShortArray) {
        val sb = ByteBuffer.allocateDirect(data.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        sb.put(data).position(0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, data.size * 2, sb, GLES30.GL_STATIC_DRAW)
    }

    private fun compileProgram(vsSrc: String, fsSrc: String): Int {
        val vs = GLES30.glCreateShader(GLES30.GL_VERTEX_SHADER).also {
            GLES30.glShaderSource(it, vsSrc); GLES30.glCompileShader(it)
        }
        val fs = GLES30.glCreateShader(GLES30.GL_FRAGMENT_SHADER).also {
            GLES30.glShaderSource(it, fsSrc); GLES30.glCompileShader(it)
        }
        return GLES30.glCreateProgram().also {
            GLES30.glAttachShader(it, vs); GLES30.glAttachShader(it, fs); GLES30.glLinkProgram(it)
            GLES30.glDeleteShader(vs); GLES30.glDeleteShader(fs)
        }
    }

    companion object {
        private const val SIMPLE_VERT = """#version 300 es
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec3 aNorm;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            out vec3 vWorldPos;
            out vec3 vNormal;
            void main() {
                vec4 wp = uModel * vec4(aPos, 1.0);
                vWorldPos = wp.xyz;
                // Exact normal matrix so non-uniformly scaled limbs/head/boxes shade realistically
                mat3 nMat = transpose(inverse(mat3(uModel)));
                vNormal = normalize(nMat * aNorm);
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """
        private const val SIMPLE_FRAG = """#version 300 es
            precision mediump float;
            in vec3 vWorldPos;
            in vec3 vNormal;
            uniform vec3 uColor;
            uniform float uSpec;
            uniform float uShininess;
            uniform vec3 uCamPos;
            uniform vec3 uKeyLight;
            uniform vec3 uFillLight;
            uniform vec3 uRimLight;
            uniform float uLightMult;
            out vec4 fragColor;
            void main() {
                vec3 N = normalize(vNormal);
                vec3 V = normalize(uCamPos - vWorldPos);
                vec3 Lkey = normalize(vec3(0.42, 0.88, 0.52));
                vec3 Lfill = normalize(vec3(-0.75, 0.35, 0.45));
                vec3 Lrim = normalize(vec3(-0.22, 0.52, -0.86));
                // Warm overhead stage spotlight falloff centered on piano & pianist
                float distXZ = length(vWorldPos.xz - vec2(0.0, -0.75));
                float spot = clamp(1.0 - smoothstep(2.2, 11.5, distXZ) * 0.48, 0.52, 1.0);
                float diffK = max(dot(N, Lkey), 0.0);
                float diffF = max(dot(N, Lfill), 0.0) * 0.46;
                float rim = pow(max(1.0 - max(dot(N, V), 0.0), 0.0), 2.6) * max(dot(N, Lrim) * 0.5 + 0.5, 0.25);
                vec3 H = normalize(Lkey + V);
                float spec = pow(max(dot(N, H), 0.0), uShininess) * uSpec;
                // Secondary crisp clearcoat sheen for glossy lacquer & brass
                float clearcoat = pow(max(dot(N, H), 0.0), uShininess * 2.2) * uSpec * 0.35;
                // Hemisphere ambient (cool studio bounce from above + subtle warm bounce from floor)
                float hemi = N.y * 0.5 + 0.5;
                vec3 hemiAmb = mix(uColor * 0.19, uColor * 0.34, hemi);
                float contactAo = smoothstep(-1.35, -0.35, vWorldPos.y) * 0.30 + 0.70;
                vec3 col = hemiAmb * contactAo + (uColor * (diffK * uKeyLight * spot + diffF * uFillLight) + (spec + clearcoat) * uKeyLight * spot + rim * uRimLight * 0.36) * uLightMult;
                // Filmic ACES-like soft roll-off
                col = col / (col + vec3(0.82)) * 1.22;
                fragColor = vec4(col, 1.0);
            }
        """
        private const val HAND_VERT = """#version 300 es
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec3 aNorm;
            layout(location=2) in vec4 aMeta; // nail, blush, sleeve, ao
            uniform mat4 uMvp;
            out vec3 vPos;
            out vec3 vNorm;
            out vec4 vMeta;
            void main() {
                vPos = aPos;
                vNorm = normalize(aNorm);
                vMeta = aMeta;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """
        private const val HAND_FRAG = """#version 300 es
            precision mediump float;
            in vec3 vPos;
            in vec3 vNorm;
            in vec4 vMeta;
            uniform vec3 uSkin;
            uniform vec3 uSleeve;
            uniform vec3 uCamPos;
            uniform vec3 uKeyLight;
            uniform vec3 uRimLight;
            uniform float uLightMult;
            out vec4 fragColor;
            void main() {
                vec3 N = normalize(vNorm);
                vec3 V = normalize(uCamPos - vPos);
                vec3 baseSkin = mix(uSkin, uSkin * vec3(1.04, 0.88, 0.88), vMeta.y * 0.4);
                baseSkin = mix(baseSkin, vec3(0.95, 0.87, 0.86), vMeta.x * 0.55);
                vec3 albedo = mix(baseSkin, uSleeve, vMeta.z);
                vec3 L = normalize(vec3(0.35, 0.90, 0.45));
                float diff = max(dot(N, L), 0.0);
                vec3 H = normalize(L + V);
                float spec = pow(max(dot(N, H), 0.0), mix(28.0, 90.0, vMeta.x)) * mix(0.22, 0.72, vMeta.x);
                float rim = pow(max(1.0 - max(dot(N, V), 0.0), 0.0), 3.0) * 0.25;
                vec3 col = (albedo * (0.28 + diff * uKeyLight * 0.85) * vMeta.w + spec * uKeyLight + rim * uRimLight) * uLightMult;
                fragColor = vec4(col, 1.0);
            }
        """
    }
}
