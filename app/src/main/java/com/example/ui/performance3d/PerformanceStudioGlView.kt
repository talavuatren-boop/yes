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
import kotlin.math.sin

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
        targetCamera = cam.copy(distance = distance.coerceIn(2.0f, 15.5f))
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
                controller.targetCamera = cam.copy(distance = (cam.distance / factor).coerceIn(2.0f, 15.5f))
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
                    val newPitch = (cam.pitchDeg + dy * 0.28f).coerceIn(4f, 82f)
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
        thread = RenderThread(context.applicationContext, surface, width, height, controller).apply { start() }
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
        private val appContext: Context,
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
            renderer = PerformanceSceneRenderer(appContext).also { it.initGl() }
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

internal class GpuMesh(data: SimpleMeshData) {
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

private data class ShadowDecal(val cx: Float, val cy: Float, val cz: Float, val rx: Float, val rz: Float, val alpha: Float)

private data class GlowRibbonCmd(
    val cx: Float, val cy: Float, val cz: Float,
    val sx: Float, val sy: Float, val sz: Float,
    val r: Float, val g: Float, val b: Float,
    val alphaBottom: Float, val alphaTop: Float
)

/**
 * OpenGL ES 3.0 textured PBR-inspired renderer uniting:
 * - Complete 360-degree architectural studio/concert hall ([PerformanceRoomRenderer])
 * - High-detail hollow-rim Concert Grand & molded Upright pianos + sculpted pianist ([PerformancePianoAndPianistRenderer])
 * - Procedural mipmapped textures ([PerformanceTextureLibrary])
 * - Soft alpha-blended radial contact shadows
 * - Watertight articulated 5-finger hands ([AnatomicalHandMeshBuffer])
 */
private class PerformanceSceneRenderer(
    private val appContext: Context
) : StageDrawContext {
    override val textures = PerformanceTextureLibrary()

    private var program = 0
    private var glbProgram = 0
    private var handProgram = 0
    private var shadowProgram = 0
    private var ribbonProgram = 0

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
    private var uUseTex = 0
    private var uTexScale = 0
    private var uEmissive = 0
    private var uFogColor = 0
    private var uTex = 0

    private var sMvp = 0
    private var sAlpha = 0
    private var sTex = 0

    private var rMvp = 0
    private var rColor = 0
    private var rAlphaRange = 0

    private var hMvp = 0
    private var hSkin = 0
    private var hSleeve = 0
    private var hCamPos = 0
    private var hKeyLight = 0
    private var hRimLight = 0
    private var hLightMult = 0

    private var gMvp = 0
    private var gModel = 0
    private var gColor = 0
    private var gSpec = 0
    private var gShininess = 0
    private var gCamPos = 0
    private var gKeyLight = 0
    private var gFillLight = 0
    private var gRimLight = 0
    private var gLightMult = 0
    private var gUseTex = 0
    private var gEmissive = 0
    private var gFogColor = 0
    private var gTex = 0

    private var grandPianoGlb: GlbGpuModel? = null
    private var uprightPianoGlb: GlbGpuModel? = null
    private var auditoriumGlb: GlbGpuModel? = null
    private var theatreGlb: GlbGpuModel? = null
    private var theatreLoadAttempted = false
    private var audienceGlb: SkinnedGlbCharacter? = null
    private val instancedAudience = InstancedAudienceRenderer()
    private val glbRootM = FloatArray(16)

    private lateinit var boxMesh: GpuMesh
    private lateinit var cylMesh: GpuMesh
    private lateinit var taperedCylMesh: GpuMesh
    private lateinit var sphereMesh: GpuMesh
    private lateinit var shadowDiscMesh: GpuMesh
    private lateinit var grandBodyMesh: GpuMesh
    private lateinit var grandRimMesh: GpuMesh
    private lateinit var grandLidMesh: GpuMesh
    private lateinit var pianistMeshes: PianistDetailMeshes

    private val leftHandBuf = AnatomicalHandMeshBuffer(Hand.LEFT)
    private val rightHandBuf = AnatomicalHandMeshBuffer(Hand.RIGHT)
    private var leftHandVbo = 0
    private var leftHandIbo = 0
    private var rightHandVbo = 0
    private var rightHandIbo = 0

    private val shadowQueue = ArrayList<ShadowDecal>(16)
    private val ribbonQueue = ArrayList<GlowRibbonCmd>(96)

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

        textures.init()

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
        uUseTex = GLES30.glGetUniformLocation(program, "uUseTex")
        uTexScale = GLES30.glGetUniformLocation(program, "uTexScale")
        uEmissive = GLES30.glGetUniformLocation(program, "uEmissive")
        uFogColor = GLES30.glGetUniformLocation(program, "uFogColor")
        uTex = GLES30.glGetUniformLocation(program, "uTex")

        shadowProgram = compileProgram(SHADOW_VERT, SHADOW_FRAG)
        sMvp = GLES30.glGetUniformLocation(shadowProgram, "uMvp")
        sAlpha = GLES30.glGetUniformLocation(shadowProgram, "uAlpha")
        sTex = GLES30.glGetUniformLocation(shadowProgram, "uTex")

        ribbonProgram = compileProgram(RIBBON_VERT, RIBBON_FRAG)
        rMvp = GLES30.glGetUniformLocation(ribbonProgram, "uMvp")
        rColor = GLES30.glGetUniformLocation(ribbonProgram, "uColor")
        rAlphaRange = GLES30.glGetUniformLocation(ribbonProgram, "uAlphaRange")

        handProgram = compileProgram(HAND_VERT, HAND_FRAG)
        hMvp = GLES30.glGetUniformLocation(handProgram, "uMvp")
        hSkin = GLES30.glGetUniformLocation(handProgram, "uSkin")
        hSleeve = GLES30.glGetUniformLocation(handProgram, "uSleeve")
        hCamPos = GLES30.glGetUniformLocation(handProgram, "uCamPos")
        hKeyLight = GLES30.glGetUniformLocation(handProgram, "uKeyLight")
        hRimLight = GLES30.glGetUniformLocation(handProgram, "uRimLight")
        hLightMult = GLES30.glGetUniformLocation(handProgram, "uLightMult")

        glbProgram = compileProgram(GLB_VERT, GLB_FRAG)
        gMvp = GLES30.glGetUniformLocation(glbProgram, "uMvp")
        gModel = GLES30.glGetUniformLocation(glbProgram, "uModel")
        gColor = GLES30.glGetUniformLocation(glbProgram, "uColor")
        gSpec = GLES30.glGetUniformLocation(glbProgram, "uSpec")
        gShininess = GLES30.glGetUniformLocation(glbProgram, "uShininess")
        gCamPos = GLES30.glGetUniformLocation(glbProgram, "uCamPos")
        gKeyLight = GLES30.glGetUniformLocation(glbProgram, "uKeyLight")
        gFillLight = GLES30.glGetUniformLocation(glbProgram, "uFillLight")
        gRimLight = GLES30.glGetUniformLocation(glbProgram, "uRimLight")
        gLightMult = GLES30.glGetUniformLocation(glbProgram, "uLightMult")
        gUseTex = GLES30.glGetUniformLocation(glbProgram, "uUseTex")
        gEmissive = GLES30.glGetUniformLocation(glbProgram, "uEmissive")
        gFogColor = GLES30.glGetUniformLocation(glbProgram, "uFogColor")
        gTex = GLES30.glGetUniformLocation(glbProgram, "uTex")

        grandPianoGlb = GlbModelLoader.loadFromAssets(appContext, "grand-piano-runtime.glb")?.let { GlbGpuModel(it) }
        uprightPianoGlb = GlbModelLoader.loadFromAssets(appContext, "upright-piano.glb")?.let { GlbGpuModel(it) }
        auditoriumGlb = GlbModelLoader.loadFromAssets(appContext, "auditorium-hall-interior.glb")?.let { GlbGpuModel(it) }
        audienceGlb = SkinnedGlbCharacter.loadFromAssets(appContext, "whythetrick-character.glb")?.also { it.initGl() }
        instancedAudience.initGl()

        boxMesh = GpuMesh(PerformanceSceneMeshBuilder.buildUnitBox())
        cylMesh = GpuMesh(PerformanceSceneMeshBuilder.buildCylinder(24, 1.0f))
        taperedCylMesh = GpuMesh(PerformanceSceneMeshBuilder.buildCylinder(24, 0.72f))
        sphereMesh = GpuMesh(PerformanceSceneMeshBuilder.buildSphere(18, 26))
        shadowDiscMesh = GpuMesh(PerformanceSceneMeshBuilder.buildDisc(28))

        val outline = PerformanceSceneMeshBuilder.grandPianoOutline()
        grandBodyMesh = GpuMesh(PerformanceSceneMeshBuilder.buildExtrudedPolygon(outline, -0.44f, 0.055f))
        grandRimMesh = GpuMesh(PerformanceSceneMeshBuilder.buildHollowRimWall(outline, thickness = 0.14f, yBottom = 0.04f, yTop = 0.16f))
        grandLidMesh = GpuMesh(PerformanceSceneMeshBuilder.buildExtrudedPolygon(outline, 0f, 0.052f))

        pianistMeshes = PianistDetailMeshes(
            headMesh = GpuMesh(PerformanceSceneMeshBuilder.buildSculptedHead()),
            torsoMesh = GpuMesh(PerformanceSceneMeshBuilder.buildTailoredTorso()),
            upperLimbMesh = GpuMesh(PerformanceSceneMeshBuilder.buildSculptedLimb(1.0f, 1.06f, 0.78f)),
            lowerLimbMesh = GpuMesh(PerformanceSceneMeshBuilder.buildSculptedLimb(0.96f, 1.04f, 0.68f)),
            shoeMesh = GpuMesh(PerformanceSceneMeshBuilder.buildDressShoe()),
            hairCapMesh = GpuMesh(PerformancePianistGeometry.buildHairCapMesh()),
            hairLockMesh = GpuMesh(PerformancePianistGeometry.buildHairLockMesh()),
            hollowCuffMesh = GpuMesh(PerformancePianistGeometry.buildHollowCuffMesh(innerRatio = 0.76f)),
            openCollarMesh = GpuMesh(PerformancePianistGeometry.buildOpenCollarMesh()),
            lapelLeftMesh = GpuMesh(PerformancePianistGeometry.buildLapelMesh(-1f)),
            lapelRightMesh = GpuMesh(PerformancePianistGeometry.buildLapelMesh(1f)),
            shirtBibMesh = GpuMesh(PerformancePianistGeometry.buildDressShirtBibMesh()),
            bowTieMesh = GpuMesh(PerformancePianistGeometry.buildBowTieMesh()),
            seatedSkirtMesh = GpuMesh(PerformancePianistGeometry.buildSeatedSkirtMesh())
        )

        val ids = IntArray(4)
        GLES30.glGenBuffers(4, ids, 0)
        leftHandVbo = ids[0]; leftHandIbo = ids[1]
        rightHandVbo = ids[2]; rightHandIbo = ids[3]
        uploadShortIbo(leftHandIbo, leftHandBuf.indices)
        uploadShortIbo(rightHandIbo, rightHandBuf.indices)
    }

    fun releaseGl() {
        grandPianoGlb?.release(); grandPianoGlb = null
        uprightPianoGlb?.release(); uprightPianoGlb = null
        auditoriumGlb?.release(); auditoriumGlb = null
        theatreGlb?.release(); theatreGlb = null
        audienceGlb?.release(); audienceGlb = null
        instancedAudience.release()
        textures.release()
        boxMesh.release(); cylMesh.release(); taperedCylMesh.release()
        sphereMesh.release(); shadowDiscMesh.release()
        grandBodyMesh.release(); grandRimMesh.release(); grandLidMesh.release()
        pianistMeshes.release()
        GLES30.glDeleteBuffers(4, intArrayOf(leftHandVbo, leftHandIbo, rightHandVbo, rightHandIbo), 0)
        GLES30.glDeleteProgram(program)
        GLES30.glDeleteProgram(glbProgram)
        GLES30.glDeleteProgram(shadowProgram)
        GLES30.glDeleteProgram(ribbonProgram)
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
        ) keepAnimating = true

        val targetLid = s.lidPosition.angleDeg
        smoothLidDeg += (targetLid - smoothLidDeg) * (dt * 6f).coerceIn(0.05f, 0.4f)
        if (kotlin.math.abs(targetLid - smoothLidDeg) > 0.1f) keepAnimating = true

        GLES30.glViewport(0, 0, width.coerceAtLeast(1), height.coerceAtLeast(1))
        val fogR = (env.skyBottom[0] * bgBright).coerceIn(0f, 1f)
        val fogG = (env.skyBottom[1] * bgBright).coerceIn(0f, 1f)
        val fogB = (env.skyBottom[2] * bgBright).coerceIn(0f, 1f)
        GLES30.glClearColor(fogR, fogG, fogB, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        val verticalFovDeg = when {
            aspect < 0.72f -> 58f
            aspect < 1.0f -> 50f
            else -> 42f
        }
        Matrix.perspectiveM(projM, 0, verticalFovDeg, aspect, 0.1f, 80f)

        val yawRad = smoothCam.yawDeg * PI.toFloat() / 180f
        val pitchRad = smoothCam.pitchDeg * PI.toFloat() / 180f
        val camX = (smoothCam.targetX + sin(yawRad) * cos(pitchRad) * smoothCam.distance).coerceIn(-9.6f, 9.6f)
        val camY = (smoothCam.targetY + sin(pitchRad) * smoothCam.distance).coerceIn(-0.85f, 5.4f)
        val camZ = (smoothCam.targetZ + cos(yawRad) * cos(pitchRad) * smoothCam.distance).coerceIn(-7.8f, 8.4f)
        Matrix.setLookAtM(viewM, 0, camX, camY, camZ, smoothCam.targetX, smoothCam.targetY, smoothCam.targetZ, 0f, 1f, 0f)
        Matrix.multiplyMM(vpM, 0, projM, 0, viewM, 0)

        shadowQueue.clear()
        ribbonQueue.clear()

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uCamPos, camX, camY, camZ)
        GLES30.glUniform3fv(uKeyLight, 1, env.keyLightColor, 0)
        GLES30.glUniform3fv(uFillLight, 1, env.fillLightColor, 0)
        GLES30.glUniform3fv(uRimLight, 1, env.rimLightColor, 0)
        GLES30.glUniform1f(uLightMult, lightMult)
        GLES30.glUniform3f(uFogColor, fogR, fogG, fogB)
        GLES30.glUniform1i(uTex, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        // 1. Complete 360-degree Room / Real GLB Concert Hall or Theatre Stage + Lightweight Seated Audience
        val frame = controller.latestFrame
        if (s.useGlbModels && env == PerformanceEnvironmentPreset.THEATRE_STAGE && !theatreLoadAttempted) {
            theatreLoadAttempted = true
            theatreGlb = GlbModelLoader.loadFromAssets(appContext, "theatre-stage-and-backstage.glb")?.let { GlbGpuModel(it) }
        }
        val useGlbHall = s.useGlbModels && (
            (env == PerformanceEnvironmentPreset.CONCERT_HALL && auditoriumGlb != null) ||
                (env == PerformanceEnvironmentPreset.THEATRE_STAGE && theatreGlb != null)
            )
        if (useGlbHall) {
            drawGlbEnvironment(env, camX, camY, camZ, lightMult, fogR, fogG, fogB)
            if (env == PerformanceEnvironmentPreset.CONCERT_HALL) {
                PerformanceRoomRenderer.drawAuditoriumHallPatch(this, bgBright)
            }
        } else {
            PerformanceRoomRenderer.drawRoom(this, env, bgBright, s.qualityTier.drawEnvironmentProps)
        }
        val useGlbAudience = s.useGlbModels && audienceGlb != null && s.showAudience &&
            s.qualityTier.drawEnvironmentProps && env != PerformanceEnvironmentPreset.MINIMAL_MODERN
        PerformanceRoomRenderer.drawAudience(
            ctx = this,
            env = env,
            showAudience = s.showAudience,
            density = s.audienceDensity,
            visibility = s.audienceVisibility,
            audiencePhase = frame?.audiencePhase ?: 0f,
            applauseIntensity = frame?.applauseIntensity ?: 0f,
            drawProps = s.qualityTier.drawEnvironmentProps,
            drawPeople = !useGlbAudience
        )
        if (useGlbAudience) {
            val rigs = audienceGlb?.drawSeatedAudience(
                vpMatrix = vpM,
                env = env,
                density = s.audienceDensity,
                visibility = s.audienceVisibility,
                audiencePhase = frame?.audiencePhase ?: 0f,
                applauseIntensity = frame?.applauseIntensity ?: 0f,
                camX = camX, camY = camY, camZ = camZ,
                lightMult = lightMult,
                fogR = fogR, fogG = fogG, fogB = fogB
            ).orEmpty()
            GLES30.glUseProgram(program)
            val vis = s.audienceVisibility.coerceIn(0.32f, 1f)
            for (i in rigs.indices) {
                GlbCharacterOutfitRenderer.drawAudienceOutfitAndHair(
                    ctx = this,
                    rig = rigs[i],
                    style = GlbCharacterOutfitRenderer.audienceStyleFor(i),
                    vis = vis,
                    meshes = pianistMeshes,
                    sphereMesh = sphereMesh,
                    boxMesh = boxMesh
                )
            }
        }
        if (s.showAudience && s.qualityTier.drawEnvironmentProps &&
            (env == PerformanceEnvironmentPreset.CONCERT_HALL || env == PerformanceEnvironmentPreset.THEATRE_STAGE)
        ) {
            val crowdSeats = PerformanceRoomRenderer.instancedAudienceSeatsFor(env, s.audienceDensity)
            if (crowdSeats.isNotEmpty()) {
                instancedAudience.draw(
                    vpMatrix = vpM,
                    seats = crowdSeats,
                    timeSec = frame?.audiencePhase ?: 0f,
                    applauseIntensity = frame?.applauseIntensity ?: 0f,
                    env = env,
                    camX = camX, camY = camY, camZ = camZ,
                    lightMult = lightMult * s.audienceVisibility.coerceIn(0.45f, 1f),
                    fogR = fogR, fogG = fogG, fogB = fogB
                )
                GLES30.glUseProgram(program)
            }
        }
        drawSoftShadow(-0.35f, -1.258f, -1.95f, 3.6f, 3.8f, alpha = 0.68f)

        val f = s.finish
        val sustainDown = frame?.body?.sustainPedalPress ?: 0f
        val sostenutoDown = frame?.body?.sostenutoPedalPress ?: 0f
        val softDown = frame?.body?.softPedalPress ?: 0f
        val benchZ = if (s.instrument == PianoInstrumentType.GRAND_PIANO) 1.72f else 1.70f

        // 2. Instrument Model (Real GLB geometry when enabled + fallback procedural) & Concert Bench
        val drewGlbPiano = s.useGlbModels && drawGlbPiano(s.instrument, f, smoothLidDeg, camX, camY, camZ, env, lightMult, fogR, fogG, fogB)
        if (!drewGlbPiano) {
            if (s.instrument == PianoInstrumentType.GRAND_PIANO) {
                PerformancePianoAndPianistRenderer.drawGrandPiano(this, grandBodyMesh, grandRimMesh, grandLidMesh, f, smoothLidDeg, sustainDown, sostenutoDown, softDown)
            } else {
                PerformancePianoAndPianistRenderer.drawUprightPiano(this, f, sustainDown, sostenutoDown, softDown)
            }
        }
        PerformancePianoAndPianistRenderer.drawConcertBench(this, f, benchZ)

        // 3. Animated 88 Keys & Rigged GLB Pianist dressed in real 3D hair & tailored concert wear
        if (frame != null) {
            PerformancePianoAndPianistRenderer.drawKeyboardKeys(this, frame, s.fallingNoteColorMode, s.showKeyGlowRibbons)
            val useGlbPianist = s.useGlbModels && audienceGlb != null
            if (useGlbPianist) {
                val pianistRig = audienceGlb?.drawPianistBody(
                    vpMatrix = vpM,
                    frame = frame,
                    character = s.character,
                    env = env,
                    camX = camX, camY = camY, camZ = camZ,
                    lightMult = lightMult,
                    fogR = fogR, fogG = fogG, fogB = fogB
                )
                GLES30.glUseProgram(program)
                if (pianistRig != null) {
                    GlbCharacterOutfitRenderer.drawPianistOutfitAndHair(
                        ctx = this,
                        rig = pianistRig,
                        ch = s.character,
                        meshes = pianistMeshes,
                        sphereMesh = sphereMesh,
                        boxMesh = boxMesh
                    )
                    // Always render two complete articulated 5-finger hands (individual thumb + 4 fingers)
                    // actively playing and touching every MIDI piano key, anchored to the live GLB wrists/elbows!
                    val leftDir = (frame.leftSkeleton.wristCenter - pianistRig.elL).normalized()
                    val rightDir = (frame.rightSkeleton.wristCenter - pianistRig.elR).normalized()
                    val leftBackDir = Vec3(-leftDir.x, -leftDir.y, -leftDir.z)
                    val rightBackDir = Vec3(-rightDir.x, -rightDir.y, -rightDir.z)
                    leftHandBuf.updateFromSkeleton(frame.leftSkeleton, HandSkinPreset.STUDIO_3D, externalSleeve = true, overrideForearmDir = leftBackDir)
                    rightHandBuf.updateFromSkeleton(frame.rightSkeleton, HandSkinPreset.STUDIO_3D, externalSleeve = true, overrideForearmDir = rightBackDir)
                    uploadFloatVbo(leftHandVbo, leftHandBuf.vertexData)
                    uploadFloatVbo(rightHandVbo, rightHandBuf.vertexData)
                    GLES30.glUseProgram(handProgram)
                    GLES30.glUniformMatrix4fv(hMvp, 1, false, vpM, 0)
                    GLES30.glUniform3fv(hSkin, 1, s.character.skinRgb, 0)
                    GLES30.glUniform3fv(hSleeve, 1, s.character.coatRgb, 0)
                    GLES30.glUniform1f(hLightMult, lightMult)
                    GLES30.glUniform3fv(hKeyLight, 1, env.keyLightColor, 0)
                    GLES30.glUniform3fv(hRimLight, 1, env.rimLightColor, 0)
                    GLES30.glUniform3f(hCamPos, camX, camY, camZ)
                    drawHandMesh(leftHandVbo, leftHandIbo, leftHandBuf.indexCount)
                    drawHandMesh(rightHandVbo, rightHandIbo, rightHandBuf.indexCount)
                    GLES30.glUseProgram(program)
                } else {
                    drawArticulatedHands(frame, s.character, camX, camY, camZ, env, lightMult)
                }
            } else {
                PerformancePianoAndPianistRenderer.drawPianistBody(this, frame.body, s.character, pianistMeshes, sphereMesh, boxMesh)
                drawArticulatedHands(frame, s.character, camX, camY, camZ, env, lightMult)
            }
            if (s.showCalibrationDebug && frame.calibrationEntries.isNotEmpty()) {
                for (entry in frame.calibrationEntries) {
                    val (cr, cg, cb) = when {
                        entry.errorWorldUnits < 0.015f -> Triple(0.18f, 0.96f, 0.56f)
                        entry.errorWorldUnits < 0.045f -> Triple(1.00f, 0.78f, 0.22f)
                        else -> Triple(1.00f, 0.28f, 0.30f)
                    }
                    // Emissive marker right on the target key strike point
                    drawBox(
                        cx = entry.targetPos.x,
                        cy = entry.targetPos.y,
                        cz = entry.targetPos.z,
                        sx = 0.028f, sy = 0.028f, sz = 0.028f,
                        r = cr, g = cg, b = cb,
                        spec = 0.2f, shine = 10f,
                        emissive = 1.0f
                    )
                    // Vertical plumb tick down to the key surface so floating/offset is unmistakable
                    drawBox(
                        cx = entry.targetPos.x,
                        cy = entry.targetPos.y + 0.09f,
                        cz = entry.targetPos.z,
                        sx = 0.008f, sy = 0.18f, sz = 0.008f,
                        r = cr, g = cg, b = cb,
                        spec = 0.2f, shine = 10f,
                        emissive = 0.85f
                    )
                    // Connector segment between actual fingertip and target strike point
                    val err = (entry.actualTip - entry.targetPos).length()
                    if (err > 0.002f) {
                        drawLimb(
                            a = entry.actualTip,
                            b = entry.targetPos,
                            radius = 0.009f,
                            r = cr, g = cg, bl = cb,
                            spec = 0.1f, shine = 8f,
                            tapered = false
                        )
                    }
                    drawSphere(
                        c = entry.actualTip,
                        sx = 0.016f, sy = 0.016f, sz = 0.016f,
                        r = 0.25f, g = 0.86f, b = 1.0f,
                        spec = 0.4f, shine = 16f
                    )
                }
            }
            PerformancePianoAndPianistRenderer.drawFallingNotesAndRibbons(
                this, frame, s.showFallingNotes, s.showKeyGlowRibbons, s.fallingNoteColorMode
            )
        }

        // 4. Soft Alpha-Blended Contact Shadow Pass + Additive Falling Note / Key Glow Pass
        flushSoftShadows()
        flushGlowRibbons()
        return keepAnimating
    }

    private fun bindGlbUniforms(
        camX: Float, camY: Float, camZ: Float,
        env: PerformanceEnvironmentPreset,
        lightMult: Float,
        fogR: Float, fogG: Float, fogB: Float
    ) {
        GLES30.glUseProgram(glbProgram)
        GLES30.glUniform3f(gCamPos, camX, camY, camZ)
        GLES30.glUniform3fv(gKeyLight, 1, env.keyLightColor, 0)
        GLES30.glUniform3fv(gFillLight, 1, env.fillLightColor, 0)
        GLES30.glUniform3fv(gRimLight, 1, env.rimLightColor, 0)
        GLES30.glUniform1f(gLightMult, lightMult)
        GLES30.glUniform3f(gFogColor, fogR, fogG, fogB)
    }

    private fun drawGlbEnvironment(
        env: PerformanceEnvironmentPreset,
        camX: Float, camY: Float, camZ: Float,
        lightMult: Float,
        fogR: Float, fogG: Float, fogB: Float
    ) {
        bindGlbUniforms(camX, camY, camZ, env, lightMult, fogR, fogG, fogB)
        Matrix.setIdentityM(glbRootM, 0)
        if (env == PerformanceEnvironmentPreset.CONCERT_HALL) {
            val model = auditoriumGlb ?: return
            // Stage floor of auditorium-hall-interior.glb is at y = -0.371; with sy = 16, ty = 4.676 grounds piano casters flush at y = -1.26
            Matrix.translateM(glbRootM, 0, 0f, 4.676f, 1.5f)
            Matrix.scaleM(glbRootM, 0, 26f, 16f, 26f)
            model.draw(
                vpMatrix = vpM, rootMatrix = glbRootM,
                uMvp = gMvp, uModel = gModel, uColor = gColor, uSpec = gSpec, uShininess = gShininess,
                uUseTex = gUseTex, uEmissive = gEmissive, uTex = gTex,
                doubleSided = true
            )
        } else if (env == PerformanceEnvironmentPreset.THEATRE_STAGE) {
            val model = theatreGlb ?: return
            // Theatre stage center sits at (-3.0, +1.50, +8.3) facing -Z; rotate 180° around Y, scale 1.35x, and clear stage furniture props
            Matrix.translateM(glbRootM, 0, 0f, -1.26f, -1.6f)
            Matrix.rotateM(glbRootM, 0, 180f, 0f, 1f, 0f)
            Matrix.scaleM(glbRootM, 0, 1.35f, 1.15f, 1.35f)
            Matrix.translateM(glbRootM, 0, 3.0f, -1.50f, -8.3f)
            model.draw(
                vpMatrix = vpM, rootMatrix = glbRootM,
                uMvp = gMvp, uModel = gModel, uColor = gColor, uSpec = gSpec, uShininess = gShininess,
                uUseTex = gUseTex, uEmissive = gEmissive, uTex = gTex,
                skipNodes = setOf("Sofa_55", "Armchair_56", "Side_Table_57", "Coffee_Table_59"),
                doubleSided = false
            )
        }
        GLES30.glUseProgram(program)
    }

    private fun drawGlbPiano(
        instrument: PianoInstrumentType,
        f: PianoFinish,
        lidDeg: Float,
        camX: Float, camY: Float, camZ: Float,
        env: PerformanceEnvironmentPreset,
        lightMult: Float,
        fogR: Float, fogG: Float, fogB: Float
    ): Boolean {
        if (instrument == PianoInstrumentType.GRAND_PIANO) {
            val model = grandPianoGlb ?: return false
            bindGlbUniforms(camX, camY, camZ, env, lightMult, fogR, fogG, fogB)
            // Align real GLB legs onto floor y=-1.26, fallboard rear flush at z=0.00, front edge at z=+0.56, and cheek blocks at ±2.194 outside 88 keys
            Matrix.setIdentityM(glbRootM, 0)
            Matrix.translateM(glbRootM, 0, 0f, -1.26f, -2.489f)
            Matrix.scaleM(glbRootM, 0, 3.55f, 1.714f, 2.86f)
            val skip = if (lidDeg < 4f) setOf("bench", "key_cover", "lid_prop") else setOf("bench", "key_cover")
            val lidDeltaZ = -(36f - lidDeg).coerceIn(0f, 36f)
            // Tint both lacquer and non-lacquer body mesh consistently with selected PianoFinish (no flat yellow blocks!)
            val bodyR = (f.baseR * 1.18f + 0.025f).coerceIn(0.05f, 0.90f)
            val bodyG = (f.baseG * 1.12f + 0.020f).coerceIn(0.05f, 0.88f)
            val bodyB = (f.baseB * 1.08f + 0.020f).coerceIn(0.05f, 0.86f)
            model.draw(
                vpMatrix = vpM, rootMatrix = glbRootM,
                uMvp = gMvp, uModel = gModel, uColor = gColor, uSpec = gSpec, uShininess = gShininess,
                uUseTex = gUseTex, uEmissive = gEmissive, uTex = gTex,
                lacquerTint = floatArrayOf(f.baseR, f.baseG, f.baseB),
                lacquerSpec = f.specularStrength,
                lacquerShine = f.shininess,
                bodyTint = floatArrayOf(bodyR, bodyG, bodyB),
                bodySpec = (f.specularStrength * 0.58f).coerceIn(0.22f, 0.65f),
                bodyShine = (f.shininess * 0.55f).coerceIn(22f, 64f),
                skipNodes = skip,
                nodeRotZDeg = mapOf("lid" to lidDeltaZ)
            )
            GLES30.glUseProgram(program)
            return true
        } else {
            val model = uprightPianoGlb ?: return false
            bindGlbUniforms(camX, camY, camZ, env, lightMult, fogR, fogG, fogB)
            // Align real GLB upright cabinet onto floor y=-1.26 cleanly behind animated 88-key keyboard (z=0.00..+0.56)
            Matrix.setIdentityM(glbRootM, 0)
            Matrix.translateM(glbRootM, 0, 0f, 0.194f, -0.68f)
            Matrix.scaleM(glbRootM, 0, 2.52f, 1.85f, 1.85f)
            model.draw(
                vpMatrix = vpM, rootMatrix = glbRootM,
                uMvp = gMvp, uModel = gModel, uColor = gColor, uSpec = gSpec, uShininess = gShininess,
                uUseTex = gUseTex, uEmissive = gEmissive, uTex = gTex
            )
            GLES30.glUseProgram(program)
            return true
        }
    }

    private fun drawArticulatedHands(
        frame: PerformanceFrameState,
        ch: PianistCharacterPreset,
        camX: Float, camY: Float, camZ: Float,
        env: PerformanceEnvironmentPreset,
        lightMult: Float
    ) {
        val coat = ch.coatRgb
        val isGown = ch == PianistCharacterPreset.CONCERT_TAILCOAT || ch == PianistCharacterPreset.MIDNIGHT_VELVET
        val isIvory = ch == PianistCharacterPreset.CONSERVATORY_IVORY
        val coatSpec = if (isGown) 0.28f else 0.16f
        val coatShine = if (isGown) 30f else 16f

        val leftDir = (frame.leftSkeleton.wristCenter - frame.body.leftElbow).normalized()
        val rightDir = (frame.rightSkeleton.wristCenter - frame.body.rightElbow).normalized()
        val leftBackDir = Vec3(-leftDir.x, -leftDir.y, -leftDir.z)
        val rightBackDir = Vec3(-rightDir.x, -rightDir.y, -rightDir.z)

        // Draw single continuous sleeve -> hollow cuff hem -> shirt cuff / bracelet straight from elbow to wrist!
        val worldUp = Vec3(0f, 1f, 0f)
        for ((idx, triple) in listOf(
            Triple(frame.body.leftElbow, frame.leftSkeleton.wristCenter, leftDir),
            Triple(frame.body.rightElbow, frame.rightSkeleton.wristCenter, rightDir)
        ).withIndex()) {
            val (elbow, wrist, dir) = triple
            val sideSign = if (idx == 0) -1f else 1f
            val sleeveEnd = wrist - dir * 0.195f
            // Swap (sleeveEnd, elbow) so buildSculptedLimb's wide end sits at the elbow and tapered end at the wrist!
            drawCustomLimb(pianistMeshes.lowerLimbMesh, sleeveEnd, elbow, 0.130f, 0.122f, coat[0], coat[1], coat[2], coatSpec, coatShine)

            // Real 3D hollow jacket/gown sleeve hem rim (inner opening 0.082 x 0.070 cleanly encloses shirt cuff)
            drawCustomLimb(
                pianistMeshes.hollowCuffMesh,
                wrist - dir * 0.255f,
                wrist - dir * 0.185f,
                0.108f, 0.092f,
                coat[0] * 1.05f, coat[1] * 1.05f, coat[2] * 1.05f,
                coatSpec + 0.05f, coatShine + 6f
            )

            // Outward forearm axis for placing cuff buttons / cufflinks cleanly on the lateral side
            val sideAxis = (dir.cross(worldUp).normalized() * sideSign)
            if (isGown) {
                // Dainty scalloped satin sleeve cuff edge + delicate brushed gold wrist bracelet
                drawCustomLimb(
                    pianistMeshes.hollowCuffMesh,
                    wrist - dir * 0.195f,
                    wrist - dir * 0.140f,
                    0.082f, 0.066f,
                    coat[0] * 1.22f, coat[1] * 1.22f, coat[2] * 1.26f,
                    0.42f, 40f
                )
                drawCustomLimb(
                    pianistMeshes.hollowCuffMesh,
                    wrist - dir * 0.072f,
                    wrist - dir * 0.048f,
                    0.074f, 0.056f,
                    0.92f, 0.78f, 0.42f,
                    0.96f, 94f
                )
            } else {
                // Crisp 3D hollow white dress-shirt cuff (outer 0.080 x 0.064 inside jacket hem; inner 0.061 x 0.049 around wrist skin)
                drawCustomLimb(
                    pianistMeshes.hollowCuffMesh,
                    wrist - dir * 0.205f,
                    wrist - dir * 0.085f,
                    0.080f, 0.064f,
                    0.95f, 0.94f, 0.91f,
                    0.16f, 16f
                )
                // Metallic cufflink dot on outer shirt cuff
                val linkPos = wrist - dir * 0.132f + sideAxis * 0.080f
                drawSphere(linkPos, 0.013f, 0.013f, 0.013f, 0.90f, 0.76f, 0.36f, 0.96f, 94f)

                // 3 subtle tailoring buttons aligned neatly along outer jacket sleeve cuff
                val btnR = if (isIvory) 0.28f else 0.16f
                val btnG = if (isIvory) 0.22f else 0.16f
                val btnB = if (isIvory) 0.16f else 0.18f
                for (bIdx in 0..2) {
                    val bPos = wrist - dir * (0.22f + bIdx * 0.052f) + sideAxis * 0.106f
                    drawSphere(bPos, 0.013f, 0.013f, 0.013f, btnR, btnG, btnB, 0.78f, 70f)
                }
            }
        }

        // Aim each hand mesh's short wrist stub strictly toward its real elbow with NO painted black sleeve cap!
        leftHandBuf.updateFromSkeleton(frame.leftSkeleton, HandSkinPreset.STUDIO_3D, externalSleeve = true, overrideForearmDir = leftBackDir)
        rightHandBuf.updateFromSkeleton(frame.rightSkeleton, HandSkinPreset.STUDIO_3D, externalSleeve = true, overrideForearmDir = rightBackDir)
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

    override fun drawBox(
        cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, spec: Float, shine: Float,
        texId: Int, texScaleU: Float, texScaleV: Float, emissive: Float,
        rotX: Float, rotY: Float, rotZ: Float
    ) {
        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, cx, cy, cz)
        if (rotY != 0f) Matrix.rotateM(modelM, 0, rotY, 0f, 1f, 0f)
        if (rotX != 0f) Matrix.rotateM(modelM, 0, rotX, 1f, 0f, 0f)
        if (rotZ != 0f) Matrix.rotateM(modelM, 0, rotZ, 0f, 0f, 1f)
        Matrix.scaleM(modelM, 0, sx, sy, sz)
        drawMesh(boxMesh, r, g, b, spec, shine, texId, texScaleU, texScaleV, emissive)
    }

    override fun drawSphere(
        c: Vec3, sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, spec: Float, shine: Float,
        rotX: Float, rotY: Float, rotZ: Float, texId: Int, texScale: Float
    ) {
        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, c.x, c.y, c.z)
        if (rotY != 0f) Matrix.rotateM(modelM, 0, rotY, 0f, 1f, 0f)
        if (rotX != 0f) Matrix.rotateM(modelM, 0, rotX, 1f, 0f, 0f)
        if (rotZ != 0f) Matrix.rotateM(modelM, 0, rotZ, 0f, 0f, 1f)
        Matrix.scaleM(modelM, 0, sx, sy, sz)
        drawMesh(sphereMesh, r, g, b, spec, shine, texId, texScale, texScale, 0f)
    }

    override fun drawLimb(
        a: Vec3, b: Vec3, radius: Float, r: Float, g: Float, bl: Float,
        spec: Float, shine: Float, tapered: Boolean
    ) {
        orientLimbMatrix(a, b, radius, radius)
        drawMesh(if (tapered) taperedCylMesh else cylMesh, r, g, bl, spec, shine, 0, 1f, 1f, 0f)
    }

    override fun drawCustomLimb(
        mesh: GpuMesh, a: Vec3, b: Vec3, radiusX: Float, radiusZ: Float,
        r: Float, g: Float, bl: Float, spec: Float, shine: Float, texId: Int, texScale: Float
    ) {
        orientLimbMatrix(a, b, radiusX, radiusZ)
        drawMesh(mesh, r, g, bl, spec, shine, texId, texScale, texScale, 0f)
    }

    override fun drawModelMesh(
        mesh: GpuMesh,
        tx: Float, ty: Float, tz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, spec: Float, shine: Float,
        rotX: Float, rotY: Float, rotZ: Float,
        pivotX: Float, pivotY: Float, pivotZ: Float,
        texId: Int, texScaleU: Float, texScaleV: Float
    ) {
        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, tx + pivotX, ty + pivotY, tz + pivotZ)
        if (rotY != 0f) Matrix.rotateM(modelM, 0, rotY, 0f, 1f, 0f)
        if (rotX != 0f) Matrix.rotateM(modelM, 0, rotX, 1f, 0f, 0f)
        if (rotZ != 0f) Matrix.rotateM(modelM, 0, rotZ, 0f, 0f, 1f)
        Matrix.translateM(modelM, 0, -pivotX, -pivotY, -pivotZ)
        Matrix.scaleM(modelM, 0, sx, sy, sz)
        drawMesh(mesh, r, g, b, spec, shine, texId, texScaleU, texScaleV, 0f)
    }

    override fun drawMatrixMesh(
        mesh: GpuMesh,
        matrix: FloatArray,
        r: Float, g: Float, b: Float,
        spec: Float, shine: Float,
        texId: Int, texScaleU: Float, texScaleV: Float
    ) {
        System.arraycopy(matrix, 0, modelM, 0, 16)
        drawMesh(mesh, r, g, b, spec, shine, texId, texScaleU, texScaleV, 0f)
    }

    override fun drawSoftShadow(cx: Float, cy: Float, cz: Float, rx: Float, rz: Float, alpha: Float) {
        shadowQueue.add(ShadowDecal(cx, cy, cz, rx, rz, alpha))
    }

    override fun drawGlowRibbon(
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        alphaBottom: Float, alphaTop: Float
    ) {
        ribbonQueue.add(GlowRibbonCmd(cx, cy, cz, sx, sy, sz, r, g, b, alphaBottom, alphaTop))
    }

    private fun flushGlowRibbons() {
        if (ribbonQueue.isEmpty()) return
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(ribbonProgram)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, boxMesh.vbo)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, boxMesh.ibo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)

        for (cmd in ribbonQueue) {
            Matrix.setIdentityM(modelM, 0)
            Matrix.translateM(modelM, 0, cmd.cx, cmd.cy, cmd.cz)
            Matrix.scaleM(modelM, 0, cmd.sx, cmd.sy, cmd.sz)
            Matrix.multiplyMM(mvpM, 0, vpM, 0, modelM, 0)
            GLES30.glUniformMatrix4fv(rMvp, 1, false, mvpM, 0)
            GLES30.glUniform3f(rColor, cmd.r, cmd.g, cmd.b)
            GLES30.glUniform2f(rAlphaRange, cmd.alphaBottom, cmd.alphaTop)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, boxMesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        }
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(program)
    }

    private fun flushSoftShadows() {
        if (shadowQueue.isEmpty()) return
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(shadowProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.shadowDiscTex)
        GLES30.glUniform1i(sTex, 0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shadowDiscMesh.vbo)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, shadowDiscMesh.ibo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)

        for (d in shadowQueue) {
            Matrix.setIdentityM(modelM, 0)
            Matrix.translateM(modelM, 0, d.cx, d.cy, d.cz)
            Matrix.scaleM(modelM, 0, d.rx, 1f, d.rz)
            Matrix.multiplyMM(mvpM, 0, vpM, 0, modelM, 0)
            GLES30.glUniformMatrix4fv(sMvp, 1, false, mvpM, 0)
            GLES30.glUniform1f(sAlpha, d.alpha)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, shadowDiscMesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        }
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(program)
    }

    private fun orientLimbMatrix(a: Vec3, b: Vec3, radiusX: Float, radiusZ: Float) {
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
        Matrix.scaleM(modelM, 0, radiusX, len, radiusZ)
    }

    private fun drawMesh(
        mesh: GpuMesh, r: Float, g: Float, b: Float, spec: Float, shine: Float,
        texId: Int, texScaleU: Float, texScaleV: Float, emissive: Float
    ) {
        Matrix.multiplyMM(mvpM, 0, vpM, 0, modelM, 0)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpM, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelM, 0)
        GLES30.glUniform3f(uColor, r, g, b)
        GLES30.glUniform1f(uSpec, spec)
        GLES30.glUniform1f(uShininess, shine)
        GLES30.glUniform1f(uEmissive, emissive)
        if (texId != 0) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glUniform1i(uUseTex, 1)
            GLES30.glUniform2f(uTexScale, texScaleU, texScaleV)
        } else {
            GLES30.glUniform1i(uUseTex, 0)
        }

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
            out vec3 vLocalPos;
            out vec3 vLocalNorm;
            out vec3 vWorldPos;
            out vec3 vNormal;
            void main() {
                vLocalPos = aPos;
                vLocalNorm = aNorm;
                vec4 wp = uModel * vec4(aPos, 1.0);
                vWorldPos = wp.xyz;
                mat3 nMat = transpose(inverse(mat3(uModel)));
                vNormal = normalize(nMat * aNorm);
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val GLB_VERT = """#version 300 es
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec3 aNorm;
            layout(location=2) in vec2 aUv;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec2 vUv;
            void main() {
                vec4 wp = uModel * vec4(aPos, 1.0);
                vWorldPos = wp.xyz;
                mat3 nMat = transpose(inverse(mat3(uModel)));
                vNormal = normalize(nMat * aNorm);
                vUv = aUv;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val GLB_FRAG = """#version 300 es
            precision mediump float;
            in vec3 vWorldPos;
            in vec3 vNormal;
            in vec2 vUv;
            uniform vec3 uColor;
            uniform float uSpec;
            uniform float uShininess;
            uniform vec3 uCamPos;
            uniform vec3 uKeyLight;
            uniform vec3 uFillLight;
            uniform vec3 uRimLight;
            uniform float uLightMult;
            uniform int uUseTex;
            uniform float uEmissive;
            uniform vec3 uFogColor;
            uniform sampler2D uTex;
            out vec4 fragColor;
            void main() {
                vec3 albedo = uColor;
                if (uUseTex == 1) {
                    albedo *= texture(uTex, vUv).rgb;
                }
                if (uEmissive > 0.01) {
                    fragColor = vec4(albedo * (1.0 + uEmissive), 1.0);
                    return;
                }
                vec3 N = normalize(vNormal);
                if (!gl_FrontFacing) N = -N;
                vec3 V = normalize(uCamPos - vWorldPos);
                vec3 Lkey = normalize(vec3(0.36, 0.90, 0.48));
                vec3 Lfill = normalize(vec3(-0.78, 0.36, 0.42));
                vec3 Lrim = normalize(vec3(-0.18, 0.48, -0.86));
                float diffK = max(dot(N, Lkey), 0.0);
                float diffF = max(dot(N, Lfill), 0.0) * 0.54;
                float rim = pow(max(1.0 - max(dot(N, V), 0.0), 0.0), 2.6) * max(dot(N, Lrim) * 0.5 + 0.5, 0.25);
                vec3 H = normalize(Lkey + V);
                float spec = pow(max(dot(N, H), 0.0), max(uShininess, 8.0)) * uSpec;
                float hemi = N.y * 0.5 + 0.5;
                vec3 hemiAmb = mix(albedo * 0.24, albedo * 0.42, hemi);
                vec3 col = hemiAmb + (albedo * (diffK * uKeyLight + diffF * uFillLight) + spec * uKeyLight + rim * uRimLight * 0.32) * uLightMult;
                float camDist = length(uCamPos - vWorldPos);
                float fogF = smoothstep(28.0, 62.0, camDist) * 0.22;
                col = mix(col, uFogColor, fogF);
                col = col / (col + vec3(0.84)) * 1.24;
                fragColor = vec4(col, 1.0);
            }
        """

        private const val SIMPLE_FRAG = """#version 300 es
            precision mediump float;
            in vec3 vLocalPos;
            in vec3 vLocalNorm;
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
            uniform int uUseTex;
            uniform vec2 uTexScale;
            uniform float uEmissive;
            uniform vec3 uFogColor;
            uniform sampler2D uTex;
            out vec4 fragColor;
            void main() {
                vec3 albedo = uColor;
                if (uUseTex == 1) {
                    vec3 an = abs(vLocalNorm);
                    vec2 uv;
                    if (an.y >= an.x && an.y >= an.z) {
                        uv = vLocalPos.xz + vec2(0.5);
                    } else if (an.x >= an.z) {
                        uv = vec2(vLocalPos.z + 0.5, 0.5 - vLocalPos.y);
                    } else {
                        uv = vec2(vLocalPos.x + 0.5, 0.5 - vLocalPos.y);
                    }
                    albedo *= texture(uTex, uv * uTexScale).rgb;
                }
                if (uEmissive > 0.01) {
                    vec3 em = albedo * (1.0 + uEmissive * 0.9);
                    em = em / (em + vec3(0.85)) * 1.18;
                    fragColor = vec4(em, 1.0);
                    return;
                }
                vec3 N = normalize(vNormal);
                vec3 V = normalize(uCamPos - vWorldPos);
                vec3 Lkey = normalize(vec3(0.36, 0.90, 0.48));
                vec3 Lfill = normalize(vec3(-0.78, 0.36, 0.42));
                vec3 Lrim = normalize(vec3(-0.18, 0.48, -0.86));
                float distXZ = length(vWorldPos.xz - vec2(0.0, -0.85));
                float spot = clamp(1.0 - smoothstep(2.6, 12.5, distXZ) * 0.46, 0.54, 1.0);
                float diffK = max(dot(N, Lkey), 0.0);
                float diffF = max(dot(N, Lfill), 0.0) * 0.50;
                float rim = pow(max(1.0 - max(dot(N, V), 0.0), 0.0), 2.8) * max(dot(N, Lrim) * 0.5 + 0.5, 0.22);
                vec3 H = normalize(Lkey + V);
                float spec = pow(max(dot(N, H), 0.0), uShininess) * uSpec;
                float clearcoat = pow(max(dot(N, H), 0.0), uShininess * 2.4) * uSpec * 0.38;
                float hemi = N.y * 0.5 + 0.5;
                vec3 hemiAmb = mix(albedo * 0.22, albedo * 0.38, hemi);
                float contactAo = smoothstep(-1.35, -0.25, vWorldPos.y) * 0.26 + 0.74;
                vec3 col = hemiAmb * contactAo + (albedo * (diffK * uKeyLight * spot + diffF * uFillLight) + (spec + clearcoat) * uKeyLight * spot + rim * uRimLight * 0.34) * uLightMult;
                float camDist = length(uCamPos - vWorldPos);
                float fogF = smoothstep(14.0, 29.0, camDist) * 0.34;
                col = mix(col, uFogColor, fogF);
                col = col / (col + vec3(0.84)) * 1.24;
                fragColor = vec4(col, 1.0);
            }
        """

        private const val SHADOW_VERT = """#version 300 es
            layout(location=0) in vec3 aPos;
            uniform mat4 uMvp;
            out vec2 vUv;
            void main() {
                vUv = aPos.xz * 0.5 + vec2(0.5);
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val SHADOW_FRAG = """#version 300 es
            precision mediump float;
            in vec2 vUv;
            uniform float uAlpha;
            uniform sampler2D uTex;
            out vec4 fragColor;
            void main() {
                vec4 s = texture(uTex, vUv);
                fragColor = vec4(0.02, 0.015, 0.025, s.a * uAlpha);
            }
        """

        private const val RIBBON_VERT = """#version 300 es
            layout(location=0) in vec3 aPos;
            uniform mat4 uMvp;
            out float vGradY;
            void main() {
                vGradY = clamp(aPos.y + 0.5, 0.0, 1.0);
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val RIBBON_FRAG = """#version 300 es
            precision mediump float;
            in float vGradY;
            uniform vec3 uColor;
            uniform vec2 uAlphaRange;
            out vec4 fragColor;
            void main() {
                float a = mix(uAlphaRange.x, uAlphaRange.y, vGradY * vGradY);
                fragColor = vec4(uColor, a);
            }
        """

        private const val HAND_VERT = """#version 300 es
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec3 aNorm;
            layout(location=2) in vec4 aMeta;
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
                vec3 baseSkin = mix(uSkin, uSkin * vec3(1.05, 0.87, 0.87), vMeta.y * 0.42);
                baseSkin = mix(baseSkin, vec3(0.95, 0.87, 0.86), vMeta.x * 0.55);
                vec3 albedo = mix(baseSkin, uSleeve, vMeta.z);
                vec3 L = normalize(vec3(0.35, 0.90, 0.45));
                float diff = max(dot(N, L), 0.0);
                vec3 H = normalize(L + V);
                float spec = pow(max(dot(N, H), 0.0), mix(26.0, 90.0, vMeta.x)) * mix(0.20, 0.72, vMeta.x);
                float rim = pow(max(1.0 - max(dot(N, V), 0.0), 0.0), 3.0) * 0.28;
                vec3 col = (albedo * (0.30 + diff * uKeyLight * 0.85) * vMeta.w + spec * uKeyLight + rim * uRimLight) * uLightMult;
                col = col / (col + vec3(0.86)) * 1.22;
                fragColor = vec4(col, 1.0);
            }
        """
    }
}
