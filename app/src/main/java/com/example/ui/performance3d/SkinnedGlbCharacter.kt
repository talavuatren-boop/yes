package com.example.ui.performance3d

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sin

/**
 * Lightweight GPU linear-blend-skinning loader & renderer for rigged glTF 2.0 humanoid `.glb` files
 * (specifically `whythetrick-character.glb`, skipping skateboard/ground nodes).
 * Uses delta transforms in mesh space (`D_j = D_parent * T(P_j) * R_j * T(-P_j)`) so zero angles
 * guarantee exact rest-pose identity regardless of Blender bind scale.
 */
internal class SkinnedGlbCharacter(
    private val prims: List<CpuSkinnedPrim>,
    private val texturesPng: List<ByteArray?>,
    private val jointParents: IntArray,
    private val jointNames: Array<String>,
    private val jointPivots: Array<FloatArray> // [j][0..2] mesh-space pivot from inv(IBM)
) {
    class CpuSkinnedPrim(
        val interleaved: FloatArray, // pos(3), norm(3), uv(2), joints(4 as float), weights(4) = 16 floats/vert
        val indices: IntArray,
        val texIndex: Int,
        val baseColor: FloatArray
    )

    private class GpuSkinnedPrim(
        val vbo: Int,
        val ibo: Int,
        val indexCount: Int,
        val texId: Int,
        val baseColor: FloatArray
    )

    private val gpuPrims = ArrayList<GpuSkinnedPrim>()
    private val texIds = IntArray(texturesPng.size)
    private var program = 0
    private var uMvp = 0
    private var uModel = 0
    private var uJoints = 0
    private var uColor = 0
    private var uUseTex = 0
    private var uTex = 0
    private var uCamPos = 0
    private var uKeyLight = 0
    private var uFillLight = 0
    private var uRimLight = 0
    private var uLightMult = 0
    private var uFogColor = 0

    // Pre-allocated scratch buffers for zero-GC 60fps posing
    private val jointCount = jointParents.size.coerceAtMost(MAX_JOINTS)
    private val localDeltas = Array(jointCount) { FloatArray(16) }
    private val worldDeltas = Array(jointCount) { FloatArray(16) }
    private val packedJoints = FloatArray(MAX_JOINTS * 16)
    private val tmpM = FloatArray(16)
    private val modelM = FloatArray(16)
    private val mvpM = FloatArray(16)
    private val jointIndexByName = HashMap<String, Int>().apply {
        for (i in 0 until jointCount) put(jointNames[i], i)
    }

    fun initGl() {
        program = compileProgram(SKIN_VERT, SKIN_FRAG)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uJoints = GLES30.glGetUniformLocation(program, "uJoints")
        uColor = GLES30.glGetUniformLocation(program, "uColor")
        uUseTex = GLES30.glGetUniformLocation(program, "uUseTex")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        uCamPos = GLES30.glGetUniformLocation(program, "uCamPos")
        uKeyLight = GLES30.glGetUniformLocation(program, "uKeyLight")
        uFillLight = GLES30.glGetUniformLocation(program, "uFillLight")
        uRimLight = GLES30.glGetUniformLocation(program, "uRimLight")
        uLightMult = GLES30.glGetUniformLocation(program, "uLightMult")
        uFogColor = GLES30.glGetUniformLocation(program, "uFogColor")

        for (i in texturesPng.indices) {
            val bytes = texturesPng[i] ?: continue
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            texIds[i] = ids[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            bmp.recycle()
        }

        for (p in prims) {
            val bufIds = IntArray(2)
            GLES30.glGenBuffers(2, bufIds, 0)
            val fb: FloatBuffer = ByteBuffer.allocateDirect(p.interleaved.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(p.interleaved); position(0) }
            val ib: IntBuffer = ByteBuffer.allocateDirect(p.indices.size * 4)
                .order(ByteOrder.nativeOrder()).asIntBuffer().apply { put(p.indices); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufIds[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, p.interleaved.size * 4, fb, GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufIds[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.indices.size * 4, ib, GLES30.GL_STATIC_DRAW)
            val tid = if (p.texIndex in texIds.indices) texIds[p.texIndex] else 0
            gpuPrims.add(GpuSkinnedPrim(bufIds[0], bufIds[1], p.indices.size, tid, p.baseColor))
        }
    }

    fun release() {
        for (p in gpuPrims) {
            GLES30.glDeleteBuffers(2, intArrayOf(p.vbo, p.ibo), 0)
        }
        gpuPrims.clear()
        val nonZero = texIds.filter { it != 0 }.toIntArray()
        if (nonZero.isNotEmpty()) GLES30.glDeleteTextures(nonZero.size, nonZero, 0)
        if (program != 0) {
            GLES30.glDeleteProgram(program)
            program = 0
        }
    }

    /**
     * Draws all seated cheering/applauding instances of the real rigged GLB character facing the piano.
     */
    fun drawSeatedAudience(
        vpMatrix: FloatArray,
        env: PerformanceEnvironmentPreset,
        density: Float,
        visibility: Float,
        audiencePhase: Float,
        applauseIntensity: Float,
        camX: Float, camY: Float, camZ: Float,
        lightMult: Float,
        fogR: Float, fogG: Float, fogB: Float
    ) {
        if (program == 0 || gpuPrims.isEmpty()) return
        val clampedDensity = density.coerceIn(0f, 1f)
        if (clampedDensity <= 0.01f) return
        val vis = visibility.coerceIn(0.32f, 1f)
        val cheer = applauseIntensity.coerceIn(0f, 1f)

        val isHallOrTheatre = env == PerformanceEnvironmentPreset.CONCERT_HALL || env == PerformanceEnvironmentPreset.THEATRE_STAGE
        val floorY = PerformanceRoomRenderer.FLOOR_Y
        val seats = if (isHallOrTheatre) {
            listOf(
                Triple(-6.8f, 3.4f, floorY),
                Triple(6.8f, 3.4f, floorY),
                Triple(-8.2f, 0.4f, floorY),
                Triple(8.2f, 0.4f, floorY),
                Triple(-6.4f, 8.2f, floorY - 0.30f),
                Triple(-3.4f, 8.5f, floorY - 0.30f),
                Triple(0.0f, 8.7f, floorY - 0.30f),
                Triple(3.4f, 8.5f, floorY - 0.30f),
                Triple(6.4f, 8.2f, floorY - 0.30f),
                Triple(-5.0f, 10.6f, floorY - 0.14f),
                Triple(0.0f, 10.9f, floorY - 0.14f),
                Triple(5.0f, 10.6f, floorY - 0.14f)
            )
        } else {
            listOf(
                Triple(-6.8f, 3.6f, floorY),
                Triple(6.8f, 3.6f, floorY),
                Triple(-5.2f, 5.8f, floorY),
                Triple(5.2f, 5.8f, floorY),
                Triple(-2.6f, 6.7f, floorY),
                Triple(2.6f, 6.7f, floorY)
            )
        }
        val count = (4 + (clampedDensity * (seats.size - 4)).toInt()).coerceIn(0, seats.size)

        // Subtle distinct outfit tint multipliers so the crowd looks natural and varied
        val tints = arrayOf(
            floatArrayOf(0.95f, 0.92f, 0.96f),
            floatArrayOf(0.76f, 0.84f, 1.05f),
            floatArrayOf(1.06f, 0.84f, 0.80f),
            floatArrayOf(0.80f, 0.98f, 0.88f),
            floatArrayOf(1.04f, 0.96f, 0.80f),
            floatArrayOf(0.88f, 0.80f, 1.04f)
        )

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uCamPos, camX, camY, camZ)
        GLES30.glUniform3fv(uKeyLight, 1, env.keyLightColor, 0)
        GLES30.glUniform3fv(uFillLight, 1, env.fillLightColor, 0)
        GLES30.glUniform3fv(uRimLight, 1, env.rimLightColor, 0)
        GLES30.glUniform1f(uLightMult, lightMult)
        GLES30.glUniform3f(uFogColor, fogR, fogG, fogB)
        GLES30.glUniform1i(uTex, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        val charScale = 0.46f
        for (i in 0 until count) {
            val (sx, sz, seatFloor) = seats[i]
            val yawDeg = Math.toDegrees(atan2(-sx.toDouble(), (-sz - 0.5f).toDouble())).toFloat()
            val phase = audiencePhase * (1f + cheer * 2.2f) + i * 1.13f
            val isHighCheer = (i % 3 == 0)

            poseSeated(phase, cheer, isHighCheer, i)

            // Ground hips (mesh y=2.50 -> +0.61 above floor) & shoe bottoms (mesh y=1.17 -> 0.00) cleanly
            val bounceY = sin(phase * 1.5f) * (0.01f + cheer * 0.032f)
            Matrix.setIdentityM(modelM, 0)
            Matrix.translateM(modelM, 0, sx, seatFloor - 0.54f + bounceY, sz)
            Matrix.rotateM(modelM, 0, yawDeg, 0f, 1f, 0f)
            Matrix.scaleM(modelM, 0, charScale, charScale, charScale)
            Matrix.multiplyMM(mvpM, 0, vpMatrix, 0, modelM, 0)

            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpM, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, modelM, 0)
            GLES30.glUniformMatrix4fv(uJoints, MAX_JOINTS, false, packedJoints, 0)

            val tint = tints[i % tints.size]
            for (p in gpuPrims) {
                if (p.texId != 0) {
                    GLES30.glUniform1i(uUseTex, 1)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, p.texId)
                } else {
                    GLES30.glUniform1i(uUseTex, 0)
                }
                GLES30.glUniform3f(
                    uColor,
                    p.baseColor[0] * tint[0] * vis,
                    p.baseColor[1] * tint[1] * vis,
                    p.baseColor[2] * tint[2] * vis
                )
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vbo)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.ibo)
                val stride = 16 * 4
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
                GLES30.glEnableVertexAttribArray(2)
                GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 24)
                GLES30.glEnableVertexAttribArray(3)
                GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, stride, 32)
                GLES30.glEnableVertexAttribArray(4)
                GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, stride, 48)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, p.indexCount, GLES30.GL_UNSIGNED_INT, 0)
            }
        }
        for (attr in 0..4) GLES30.glDisableVertexAttribArray(attr)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
    }

    private fun poseSeated(phase: Float, cheer: Float, isHighCheer: Boolean, idx: Int) {
        for (j in 0 until jointCount) Matrix.setIdentityM(localDeltas[j], 0)

        // Seated legs: hips forward (-86° X) and knees bent down (+86° X)
        setJointRot("thigh_L", -86f, 4f, -4f)
        setJointRot("thigh_R", -86f, -4f, 4f)
        setJointRot("shin_L", 86f, 0f, 0f)
        setJointRot("shin_R", 86f, 0f, 0f)

        // Expressive torso sway & head nod
        val swayZ = sin(phase * 0.7f) * (2.5f + cheer * 4.0f)
        val nodX = (4f + sin(phase * 1.3f) * (4f + cheer * 8f))
        val yawY = sin(phase * 0.5f + idx * 0.6f) * (3.5f + cheer * 5f)
        setJointRot("spine_002", 4f + cheer * 6f, yawY * 0.3f, swayZ * 0.4f)
        setJointRot("spine_006", nodX, yawY, swayZ * 0.5f)

        // Mathematically verified T-pose arm deltas (left arm = +X, right arm = -X, forward = +Z)
        val clap01 = abs(sin(phase * 4.2f + idx * 1.3f)) // 0 = hands together, 1 = open
        val cheerWave = sin(phase * 3.1f + idx * 0.9f) * 10f * cheer
        if (isHighCheer) {
            // Relaxed lap rest (-14, -8, -72) -> High V cheering overhead (18, 0, 56)
            val lX = -14f + cheer * 32f
            val lY = -8f * (1f - cheer)
            val lZ = -72f + cheer * (128f - cheerWave)
            val fY = -76f + cheer * 58f
            val fZ = -24f + cheer * (36f + cheerWave * 0.5f)
            setJointRot("upper_arm_L", lX, lY, lZ)
            setJointRot("upper_arm_R", lX, -lY, -lZ)
            setJointRot("forearm_L", 0f, fY, fZ)
            setJointRot("forearm_R", 0f, -fY, -fZ)
        } else {
            // Relaxed lap rest -> clapping palms together cleanly in front of chest
            val uX = -14f + cheer * -40f
            val uY = -8f + cheer * (-26f + clap01 * 12f)
            val uZ = -72f + cheer * 20f
            val fY = -76f + cheer * (-6f + clap01 * 14f)
            val fZ = -24f + cheer * (14f + clap01 * 4f)
            setJointRot("upper_arm_L", uX, uY, uZ)
            setJointRot("upper_arm_R", uX, -uY, -uZ)
            setJointRot("forearm_L", 0f, fY, fZ)
            setJointRot("forearm_R", 0f, -fY, -fZ)
        }

        // Propagate parent -> child deltas safely
        for (j in 0 until jointCount) {
            val p = jointParents[j]
            if (p in 0 until j) {
                Matrix.multiplyMM(worldDeltas[j], 0, worldDeltas[p], 0, localDeltas[j], 0)
            } else {
                System.arraycopy(localDeltas[j], 0, worldDeltas[j], 0, 16)
            }
            System.arraycopy(worldDeltas[j], 0, packedJoints, j * 16, 16)
        }
        // Fill unused tail slots with identity
        for (j in jointCount until MAX_JOINTS) {
            Matrix.setIdentityM(packedJoints, j * 16)
        }
    }

    private fun setJointRot(name: String, rxDeg: Float, ryDeg: Float, rzDeg: Float) {
        val j = jointIndexByName[name] ?: return
        val pv = jointPivots[j]
        val m = localDeltas[j]
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, pv[0], pv[1], pv[2])
        if (abs(ryDeg) > 0.01f) {
            Matrix.rotateM(m, 0, ryDeg, 0f, 1f, 0f)
        }
        if (abs(rxDeg) > 0.01f) {
            Matrix.rotateM(m, 0, rxDeg, 1f, 0f, 0f)
        }
        if (abs(rzDeg) > 0.01f) {
            Matrix.rotateM(m, 0, rzDeg, 0f, 0f, 1f)
        }
        Matrix.translateM(m, 0, -pv[0], -pv[1], -pv[2])
    }

    companion object {
        private const val MAX_JOINTS = 48

        private val SKIP_NODE_NAMES = setOf(
            "Deck", "Front Bush Bottom", "Front Bush Top", "Front left wheel",
            "Front right wheel", "Front Truck", "Rear Bush Bottom", "Rear Bush Top",
            "Rear left wheel", "Rear right wheel", "Rear Truck", "Ground"
        )

        private const val SKIN_VERT = """#version 300 es
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec3 aNorm;
            layout(location=2) in vec2 aUv;
            layout(location=3) in vec4 aJoints;
            layout(location=4) in vec4 aWeights;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform mat4 uJoints[48];
            out vec3 vWorldPos;
            out vec3 vNormal;
            out vec2 vUv;
            void main() {
                float wSum = aWeights.x + aWeights.y + aWeights.z + aWeights.w;
                vec4 w = wSum > 0.001 ? (aWeights / wSum) : vec4(1.0, 0.0, 0.0, 0.0);
                int j0 = clamp(int(aJoints.x + 0.5), 0, 47);
                int j1 = clamp(int(aJoints.y + 0.5), 0, 47);
                int j2 = clamp(int(aJoints.z + 0.5), 0, 47);
                int j3 = clamp(int(aJoints.w + 0.5), 0, 47);
                mat4 skin = w.x * uJoints[j0] + w.y * uJoints[j1] + w.z * uJoints[j2] + w.w * uJoints[j3];
                vec4 localP = skin * vec4(aPos, 1.0);
                vec3 localN = mat3(skin) * aNorm;
                vWorldPos = (uModel * localP).xyz;
                vNormal = normalize(mat3(uModel) * localN);
                vUv = aUv;
                gl_Position = uMvp * localP;
            }
        """

        private const val SKIN_FRAG = """#version 300 es
            precision mediump float;
            in vec3 vWorldPos;
            in vec3 vNormal;
            in vec2 vUv;
            uniform vec3 uColor;
            uniform int uUseTex;
            uniform sampler2D uTex;
            uniform vec3 uCamPos;
            uniform vec3 uKeyLight;
            uniform vec3 uFillLight;
            uniform vec3 uRimLight;
            uniform float uLightMult;
            uniform vec3 uFogColor;
            out vec4 fragColor;
            void main() {
                vec3 albedo = uColor;
                if (uUseTex == 1) {
                    albedo *= texture(uTex, vUv).rgb;
                }
                vec3 N = normalize(vNormal);
                if (!gl_FrontFacing) N = -N;
                vec3 V = normalize(uCamPos - vWorldPos);
                vec3 Lkey = normalize(vec3(0.36, 0.90, 0.48));
                vec3 Lfill = normalize(vec3(-0.78, 0.36, 0.42));
                vec3 Lrim = normalize(vec3(-0.18, 0.48, -0.86));
                float diffK = max(dot(N, Lkey), 0.0);
                float diffF = max(dot(N, Lfill), 0.0) * 0.58;
                float rim = pow(max(1.0 - max(dot(N, V), 0.0), 0.0), 2.5) * max(dot(N, Lrim) * 0.5 + 0.5, 0.25);
                float hemi = N.y * 0.5 + 0.5;
                vec3 amb = mix(albedo * 0.30, albedo * 0.52, hemi);
                vec3 col = amb + (albedo * (diffK * uKeyLight + diffF * uFillLight) + rim * uRimLight * 0.35) * uLightMult;
                float camDist = length(uCamPos - vWorldPos);
                float fogF = smoothstep(28.0, 62.0, camDist) * 0.20;
                col = mix(col, uFogColor, fogF);
                col = col / (col + vec3(0.84)) * 1.24;
                fragColor = vec4(col, 1.0);
            }
        """

        private fun compileProgram(vertSrc: String, fragSrc: String): Int {
            fun compile(type: Int, src: String): Int {
                val id = GLES30.glCreateShader(type)
                GLES30.glShaderSource(id, src)
                GLES30.glCompileShader(id)
                return id
            }
            val v = compile(GLES30.GL_VERTEX_SHADER, vertSrc)
            val f = compile(GLES30.GL_FRAGMENT_SHADER, fragSrc)
            val p = GLES30.glCreateProgram()
            GLES30.glAttachShader(p, v)
            GLES30.glAttachShader(p, f)
            GLES30.glLinkProgram(p)
            GLES30.glDeleteShader(v)
            GLES30.glDeleteShader(f)
            return p
        }

        fun loadFromAssets(context: Context, assetPath: String): SkinnedGlbCharacter? = runCatching {
            val bytes = context.assets.open(assetPath).use { it.readBytes() }
            if (bytes.size < 20) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = bb.int
            if (magic != 0x46546C67) return null
            bb.int // version
            bb.int // total length
            val jsonLen = bb.int
            bb.int // json chunk type
            val jsonStr = String(bytes, 20, jsonLen, Charsets.UTF_8)
            val binStart = 20 + jsonLen + 8
            val gltf = JSONObject(jsonStr)
            val bufferViews = gltf.getJSONArray("bufferViews")
            val accessors = gltf.getJSONArray("accessors")
            val nodes = gltf.getJSONArray("nodes")
            val meshes = gltf.getJSONArray("meshes")
            val skins = gltf.getJSONArray("skins")
            val materials = gltf.optJSONArray("materials") ?: JSONArray()
            val textures = gltf.optJSONArray("textures") ?: JSONArray()
            val images = gltf.optJSONArray("images") ?: JSONArray()

            // Extract embedded PNG/JPEG bytes
            val texBytes = List(images.length()) { idx ->
                val img = images.getJSONObject(idx)
                val bvIdx = img.optInt("bufferView", -1)
                if (bvIdx < 0) null
                else {
                    val bv = bufferViews.getJSONObject(bvIdx)
                    val off = binStart + bv.optInt("byteOffset", 0)
                    val len = bv.getInt("byteLength")
                    bytes.copyOfRange(off, off + len)
                }
            }

            // Pick skin used by `man.actual` (falls back to skin 0)
            var skinIdx = 0
            for (i in 0 until nodes.length()) {
                val n = nodes.getJSONObject(i)
                if (n.optString("name") == "man.actual" && n.has("skin")) {
                    skinIdx = n.getInt("skin")
                    break
                }
            }
            val skin = skins.getJSONObject(skinIdx)
            val jointsArr = skin.getJSONArray("joints")
            val jCount = jointsArr.length().coerceAtMost(MAX_JOINTS)
            val nodeToJoint = HashMap<Int, Int>()
            val jNames = Array(jCount) { "" }
            for (j in 0 until jCount) {
                val ni = jointsArr.getInt(j)
                nodeToJoint[ni] = j
                jNames[j] = nodes.getJSONObject(ni).optString("name", "j_$j")
            }

            // Build parent index map for the skeleton
            val nodeParent = HashMap<Int, Int>()
            for (i in 0 until nodes.length()) {
                val ch = nodes.getJSONObject(i).optJSONArray("children") ?: continue
                for (c in 0 until ch.length()) nodeParent[ch.getInt(c)] = i
            }
            val jParents = IntArray(jCount) { j ->
                var cur = nodeParent[jointsArr.getInt(j)]
                var found = -1
                while (cur != null) {
                    val pj = nodeToJoint[cur]
                    if (pj != null) { found = pj; break }
                    cur = nodeParent[cur]
                }
                found
            }

            // Invert inverseBindMatrices to recover exact mesh-space pivots
            val ibmFloats = readFloatAccessor(bytes, binStart, bufferViews, accessors, skin.getInt("inverseBindMatrices"), 16)
            val jPivots = Array(jCount) { j ->
                val inv = invert4x4(ibmFloats, j * 16)
                floatArrayOf(inv[12], inv[13], inv[14])
            }

            // Load only the human meshes (`man.actual`, `chest logo`, `shoes`), skipping skateboard & ground
            val loadedPrims = ArrayList<CpuSkinnedPrim>()
            for (i in 0 until nodes.length()) {
                val n = nodes.getJSONObject(i)
                if (!n.has("mesh")) continue
                val name = n.optString("name", "")
                if (SKIP_NODE_NAMES.contains(name)) continue
                val mesh = meshes.getJSONObject(n.getInt("mesh"))
                val primsArr = mesh.getJSONArray("primitives")
                for (pi in 0 until primsArr.length()) {
                    val prim = primsArr.getJSONObject(pi)
                    val attrs = prim.getJSONObject("attributes")
                    if (!attrs.has("POSITION") || !attrs.has("JOINTS_0") || !attrs.has("WEIGHTS_0")) continue
                    val posAccIdx = attrs.getInt("POSITION")
                    val vCount = accessors.getJSONObject(posAccIdx).getInt("count")
                    val pos = readFloatAccessor(bytes, binStart, bufferViews, accessors, posAccIdx, 3)
                    val norm = if (attrs.has("NORMAL")) readFloatAccessor(bytes, binStart, bufferViews, accessors, attrs.getInt("NORMAL"), 3) else FloatArray(vCount * 3) { if (it % 3 == 1) 1f else 0f }
                    val uv = if (attrs.has("TEXCOORD_0")) readFloatAccessor(bytes, binStart, bufferViews, accessors, attrs.getInt("TEXCOORD_0"), 2) else FloatArray(vCount * 2)
                    val jnts = readJointAccessor(bytes, binStart, bufferViews, accessors, attrs.getInt("JOINTS_0"))
                    val wts = readFloatAccessor(bytes, binStart, bufferViews, accessors, attrs.getInt("WEIGHTS_0"), 4)
                    val indices = if (prim.has("indices")) readIndexAccessor(bytes, binStart, bufferViews, accessors, prim.getInt("indices")) else IntArray(vCount) { it }

                    val interleaved = FloatArray(vCount * 16)
                    for (v in 0 until vCount) {
                        val o = v * 16
                        interleaved[o + 0] = pos[v * 3 + 0]
                        interleaved[o + 1] = pos[v * 3 + 1]
                        interleaved[o + 2] = pos[v * 3 + 2]
                        interleaved[o + 3] = norm[v * 3 + 0]
                        interleaved[o + 4] = norm[v * 3 + 1]
                        interleaved[o + 5] = norm[v * 3 + 2]
                        interleaved[o + 6] = uv[v * 2 + 0]
                        interleaved[o + 7] = uv[v * 2 + 1]
                        interleaved[o + 8] = jnts[v * 4 + 0].toFloat()
                        interleaved[o + 9] = jnts[v * 4 + 1].toFloat()
                        interleaved[o + 10] = jnts[v * 4 + 2].toFloat()
                        interleaved[o + 11] = jnts[v * 4 + 3].toFloat()
                        interleaved[o + 12] = wts[v * 4 + 0]
                        interleaved[o + 13] = wts[v * 4 + 1]
                        interleaved[o + 14] = wts[v * 4 + 2]
                        interleaved[o + 15] = wts[v * 4 + 3]
                    }

                    var texIndex = -1
                    val baseColor = floatArrayOf(0.16f, 0.16f, 0.19f) // default dark dress sneakers for untextured shoes
                    if (prim.has("material")) {
                        val mat = materials.getJSONObject(prim.getInt("material"))
                        val pbr = mat.optJSONObject("pbrMetallicRoughness")
                        if (pbr != null) {
                            val bcf = pbr.optJSONArray("baseColorFactor")
                            if (bcf != null && bcf.length() >= 3) {
                                baseColor[0] = bcf.getDouble(0).toFloat()
                                baseColor[1] = bcf.getDouble(1).toFloat()
                                baseColor[2] = bcf.getDouble(2).toFloat()
                            } else {
                                baseColor[0] = 1f; baseColor[1] = 1f; baseColor[2] = 1f
                            }
                            val bct = pbr.optJSONObject("baseColorTexture")
                            if (bct != null) {
                                val ti = bct.getInt("index")
                                texIndex = textures.getJSONObject(ti).optInt("source", -1)
                            }
                        }
                    }
                    loadedPrims.add(CpuSkinnedPrim(interleaved, indices, texIndex, baseColor))
                }
            }
            if (loadedPrims.isEmpty()) return null
            SkinnedGlbCharacter(loadedPrims, texBytes, jParents, jNames, jPivots)
        }.getOrNull()

        private fun readFloatAccessor(
            bytes: ByteArray, binStart: Int, bufferViews: JSONArray, accessors: JSONArray, idx: Int, comps: Int
        ): FloatArray {
            val acc = accessors.getJSONObject(idx)
            val bv = bufferViews.getJSONObject(acc.getInt("bufferView"))
            val count = acc.getInt("count")
            val off = binStart + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val stride = bv.optInt("byteStride", comps * 4)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = FloatArray(count * comps)
            for (i in 0 until count) {
                val base = off + i * stride
                for (c in 0 until comps) out[i * comps + c] = bb.getFloat(base + c * 4)
            }
            return out
        }

        private fun readJointAccessor(
            bytes: ByteArray, binStart: Int, bufferViews: JSONArray, accessors: JSONArray, idx: Int
        ): IntArray {
            val acc = accessors.getJSONObject(idx)
            val bv = bufferViews.getJSONObject(acc.getInt("bufferView"))
            val count = acc.getInt("count")
            val ct = acc.getInt("componentType")
            val off = binStart + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val compSize = if (ct == 5121) 1 else 2
            val stride = bv.optInt("byteStride", 4 * compSize)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = IntArray(count * 4)
            for (i in 0 until count) {
                val base = off + i * stride
                for (c in 0 until 4) {
                    out[i * 4 + c] = if (ct == 5121) (bytes[base + c].toInt() and 0xFF) else (bb.getShort(base + c * 2).toInt() and 0xFFFF)
                }
            }
            return out
        }

        private fun readIndexAccessor(
            bytes: ByteArray, binStart: Int, bufferViews: JSONArray, accessors: JSONArray, idx: Int
        ): IntArray {
            val acc = accessors.getJSONObject(idx)
            val bv = bufferViews.getJSONObject(acc.getInt("bufferView"))
            val count = acc.getInt("count")
            val ct = acc.getInt("componentType")
            val off = binStart + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = IntArray(count)
            for (i in 0 until count) {
                out[i] = when (ct) {
                    5121 -> bytes[off + i].toInt() and 0xFF
                    5123 -> bb.getShort(off + i * 2).toInt() and 0xFFFF
                    else -> bb.getInt(off + i * 4)
                }
            }
            return out
        }

        private fun invert4x4(src: FloatArray, offset: Int): FloatArray {
            val a = Array(4) { r ->
                FloatArray(8) { c ->
                    if (c < 4) src[offset + c * 4 + r] else if (c - 4 == r) 1f else 0f
                }
            }
            for (i in 0 until 4) {
                var piv = i
                for (r in i + 1 until 4) {
                    if (abs(a[r][i]) > abs(a[piv][i])) piv = r
                }
                val tmp = a[i]; a[i] = a[piv]; a[piv] = tmp
                val d = a[i][i].let { if (abs(it) < 1e-8f) 1e-8f else it }
                for (c in 0 until 8) a[i][c] /= d
                for (r in 0 until 4) {
                    if (r == i) continue
                    val f = a[r][i]
                    for (c in 0 until 8) a[r][c] -= f * a[i][c]
                }
            }
            val out = FloatArray(16)
            for (c in 0 until 4) for (r in 0 until 4) out[c * 4 + r] = a[r][4 + c]
            return out
        }
    }
}
