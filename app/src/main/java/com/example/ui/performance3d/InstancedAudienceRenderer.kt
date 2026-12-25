package com.example.ui.performance3d

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * Per-instance data for GPU-instanced concert hall spectators.
 * 16 floats per instance packed into a single VBO for minimal draw calls at smooth 60fps.
 */
data class InstancedAudienceSeat(
    val x: Float,
    val y: Float,
    val z: Float,
    val yawRad: Float,
    val scale: Float,
    val phase: Float,
    val cheerWeight: Float,
    val coatR: Float,
    val coatG: Float,
    val coatB: Float,
    val skinR: Float,
    val skinG: Float,
    val skinB: Float,
    val hairR: Float,
    val hairG: Float,
    val hairB: Float
)

/**
 * GPU-instanced (`glDrawElementsInstanced`) seated spectator crowd renderer for
 * large multi-level concert halls (rear orchestra + Mezzanine balcony + 2nd Gallery).
 *
 * Each spectator is built from a clean multi-part stylized human silhouette:
 * tailored jacket torso, shirt collar, head, sculpted hair cap, seated legs,
 * and clapping/cheering arms animated directly in the vertex shader via per-instance phase.
 */
internal class InstancedAudienceRenderer {
    private var program = 0
    private var vao = 0
    private var meshVbo = 0
    private var meshIbo = 0
    private var instanceVbo = 0
    private var indexCount = 0
    private var capacity = 0
    private var instanceData = FloatArray(0)

    private var uVp = 0
    private var uTime = 0
    private var uApplause = 0
    private var uLightMult = 0
    private var uKeyLight = 0
    private var uRimLight = 0
    private var uFogColor = 0
    private var uCamPos = 0

    fun initGl() {
        program = compileProgram(INST_VERT, INST_FRAG)
        uVp = GLES30.glGetUniformLocation(program, "uVp")
        uTime = GLES30.glGetUniformLocation(program, "uTime")
        uApplause = GLES30.glGetUniformLocation(program, "uApplause")
        uLightMult = GLES30.glGetUniformLocation(program, "uLightMult")
        uKeyLight = GLES30.glGetUniformLocation(program, "uKeyLight")
        uRimLight = GLES30.glGetUniformLocation(program, "uRimLight")
        uFogColor = GLES30.glGetUniformLocation(program, "uFogColor")
        uCamPos = GLES30.glGetUniformLocation(program, "uCamPos")

        val (verts, idxs) = buildSpectatorMesh()
        indexCount = idxs.size

        val vaoIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        vao = vaoIds[0]
        GLES30.glBindVertexArray(vao)

        val bufs = IntArray(3)
        GLES30.glGenBuffers(3, bufs, 0)
        meshVbo = bufs[0]
        meshIbo = bufs[1]
        instanceVbo = bufs[2]

        val fb: FloatBuffer = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(verts); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, meshVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, fb, GLES30.GL_STATIC_DRAW)

        val sb: ShortBuffer = ByteBuffer.allocateDirect(idxs.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(idxs); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, meshIbo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, idxs.size * 2, sb, GLES30.GL_STATIC_DRAW)

        val vStride = 7 * 4 // pos(3), norm(3), partId(1)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, vStride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, vStride, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, vStride, 24)

        // Per-instance buffer (20 floats/instance = 5 vec4s: posYaw, anim, coat, skin, hair)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
        val iStride = 20 * 4
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, iStride, 0)
        GLES30.glVertexAttribDivisor(3, 1)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, iStride, 16)
        GLES30.glVertexAttribDivisor(4, 1)
        GLES30.glEnableVertexAttribArray(5)
        GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, iStride, 32)
        GLES30.glVertexAttribDivisor(5, 1)
        GLES30.glEnableVertexAttribArray(6)
        GLES30.glVertexAttribPointer(6, 4, GLES30.GL_FLOAT, false, iStride, 48)
        GLES30.glVertexAttribDivisor(6, 1)
        GLES30.glEnableVertexAttribArray(7)
        GLES30.glVertexAttribPointer(7, 4, GLES30.GL_FLOAT, false, iStride, 64)
        GLES30.glVertexAttribDivisor(7, 1)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun draw(
        vpMatrix: FloatArray,
        seats: List<InstancedAudienceSeat>,
        timeSec: Float,
        applauseIntensity: Float,
        env: PerformanceEnvironmentPreset,
        camX: Float, camY: Float, camZ: Float,
        lightMult: Float,
        fogR: Float, fogG: Float, fogB: Float
    ) {
        if (program == 0 || vao == 0 || seats.isEmpty() || indexCount <= 0) return

        val count = seats.size
        if (count > capacity || instanceData.size < count * 20) {
            capacity = count.coerceAtLeast(64)
            instanceData = FloatArray(capacity * 20)
        }
        for (i in 0 until count) {
            val s = seats[i]
            val o = i * 20
            instanceData[o + 0] = s.x
            instanceData[o + 1] = s.y
            instanceData[o + 2] = s.z
            instanceData[o + 3] = s.yawRad
            instanceData[o + 4] = s.scale
            instanceData[o + 5] = s.phase
            instanceData[o + 6] = s.cheerWeight
            instanceData[o + 7] = 1f
            instanceData[o + 8] = s.coatR
            instanceData[o + 9] = s.coatG
            instanceData[o + 10] = s.coatB
            instanceData[o + 11] = 1f
            instanceData[o + 12] = s.skinR
            instanceData[o + 13] = s.skinG
            instanceData[o + 14] = s.skinB
            instanceData[o + 15] = 1f
            instanceData[o + 16] = s.hairR
            instanceData[o + 17] = s.hairG
            instanceData[o + 18] = s.hairB
            instanceData[o + 19] = 1f
        }

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
        val ib: FloatBuffer = ByteBuffer.allocateDirect(count * 20 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(instanceData, 0, count * 20); position(0) }
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, count * 20 * 4, ib, GLES30.GL_DYNAMIC_DRAW)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uVp, 1, false, vpMatrix, 0)
        GLES30.glUniform1f(uTime, timeSec)
        GLES30.glUniform1f(uApplause, applauseIntensity.coerceIn(0f, 1f))
        GLES30.glUniform1f(uLightMult, lightMult)
        GLES30.glUniform3fv(uKeyLight, 1, env.keyLightColor, 0)
        GLES30.glUniform3fv(uRimLight, 1, env.rimLightColor, 0)
        GLES30.glUniform3f(uFogColor, fogR, fogG, fogB)
        GLES30.glUniform3f(uCamPos, camX, camY, camZ)

        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0, count)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun release() {
        if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        val bufs = intArrayOf(meshVbo, meshIbo, instanceVbo).filter { it != 0 }.toIntArray()
        if (bufs.isNotEmpty()) GLES30.glDeleteBuffers(bufs.size, bufs, 0)
        if (program != 0) GLES30.glDeleteProgram(program)
        vao = 0; meshVbo = 0; meshIbo = 0; instanceVbo = 0; program = 0
    }

    /**
     * partId encoding:
     * 0 = coat/jacket torso & upper arms
     * 1 = skin (head/neck/hands)
     * 2 = hair cap
     * 3 = left arm / hand (animated clap/cheer)
     * 4 = right arm / hand (animated clap/cheer)
     * 5 = dark trousers / seated legs
     * 6 = crisp shirt collar
     */
    private fun buildSpectatorMesh(): Pair<FloatArray, ShortArray> {
        val verts = ArrayList<Float>(4096)
        val idxs = ArrayList<Short>(4096)

        fun addBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, partId: Float) {
            val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
            val faces = arrayOf(
                Triple(floatArrayOf(0f, 0f, 1f), arrayOf(floatArrayOf(-hx,-hy,hz), floatArrayOf(hx,-hy,hz), floatArrayOf(hx,hy,hz), floatArrayOf(-hx,hy,hz)), 0),
                Triple(floatArrayOf(0f, 0f,-1f), arrayOf(floatArrayOf(hx,-hy,-hz), floatArrayOf(-hx,-hy,-hz), floatArrayOf(-hx,hy,-hz), floatArrayOf(hx,hy,-hz)), 0),
                Triple(floatArrayOf(1f, 0f, 0f), arrayOf(floatArrayOf(hx,-hy,hz), floatArrayOf(hx,-hy,-hz), floatArrayOf(hx,hy,-hz), floatArrayOf(hx,hy,hz)), 0),
                Triple(floatArrayOf(-1f,0f, 0f), arrayOf(floatArrayOf(-hx,-hy,-hz), floatArrayOf(-hx,-hy,hz), floatArrayOf(-hx,hy,hz), floatArrayOf(-hx,hy,-hz)), 0),
                Triple(floatArrayOf(0f, 1f, 0f), arrayOf(floatArrayOf(-hx,hy,hz), floatArrayOf(hx,hy,hz), floatArrayOf(hx,hy,-hz), floatArrayOf(-hx,hy,-hz)), 0),
                Triple(floatArrayOf(0f,-1f, 0f), arrayOf(floatArrayOf(-hx,-hy,-hz), floatArrayOf(hx,-hy,-hz), floatArrayOf(hx,-hy,hz), floatArrayOf(-hx,-hy,hz)), 0)
            )
            for ((n, corners, _) in faces) {
                val base = (verts.size / 7).toShort()
                for (p in corners) {
                    verts.add(cx + p[0]); verts.add(cy + p[1]); verts.add(cz + p[2])
                    verts.add(n[0]); verts.add(n[1]); verts.add(n[2])
                    verts.add(partId)
                }
                idxs.add(base); idxs.add((base + 1).toShort()); idxs.add((base + 2).toShort())
                idxs.add(base); idxs.add((base + 2).toShort()); idxs.add((base + 3).toShort())
            }
        }

        fun addEllipsoid(cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float, partId: Float, rings: Int = 6, segs: Int = 8, halfTop: Boolean = false) {
            val base = verts.size / 7
            val maxTheta = if (halfTop) Math.PI * 0.54 else Math.PI
            for (r in 0..rings) {
                val v = r.toFloat() / rings
                val theta = v * maxTheta
                val sinT = sin(theta).toFloat()
                val cosT = cos(theta).toFloat()
                for (s in 0..segs) {
                    val u = s.toFloat() / segs
                    val phi = u * Math.PI * 2.0
                    val nx = sinT * cos(phi).toFloat()
                    val ny = cosT
                    val nz = sinT * sin(phi).toFloat()
                    verts.add(cx + nx * rx); verts.add(cy + ny * ry); verts.add(cz + nz * rz)
                    verts.add(nx); verts.add(ny); verts.add(nz)
                    verts.add(partId)
                }
            }
            val row = segs + 1
            for (r in 0 until rings) {
                for (s in 0 until segs) {
                    val a = (base + r * row + s).toShort()
                    val b = (base + r * row + s + 1).toShort()
                    val c = (base + (r + 1) * row + s).toShort()
                    val d = (base + (r + 1) * row + s + 1).toShort()
                    idxs.add(a); idxs.add(c); idxs.add(b)
                    idxs.add(b); idxs.add(c); idxs.add(d)
                }
            }
        }

        // Seated legs resting on floor
        addBox(-0.11f, 0.24f, -0.22f, 0.16f, 0.48f, 0.18f, 5f)
        addBox(0.11f, 0.24f, -0.22f, 0.16f, 0.48f, 0.18f, 5f)
        addBox(-0.11f, 0.46f, -0.06f, 0.17f, 0.15f, 0.36f, 5f)
        addBox(0.11f, 0.46f, -0.06f, 0.17f, 0.15f, 0.36f, 5f)

        // Tailored jacket torso + shoulders
        addBox(0f, 0.80f, 0.0f, 0.42f, 0.56f, 0.24f, 0f)
        addEllipsoid(0f, 1.07f, 0.0f, 0.26f, 0.09f, 0.13f, 0f, rings = 4, segs = 8)
        // White shirt collar accent
        addBox(0f, 1.11f, -0.06f, 0.16f, 0.08f, 0.14f, 6f)

        // Neck + head + sculpted hair cap
        addBox(0f, 1.16f, 0f, 0.10f, 0.10f, 0.10f, 1f)
        addEllipsoid(0f, 1.32f, 0f, 0.125f, 0.15f, 0.13f, 1f, rings = 6, segs = 10)
        addEllipsoid(0f, 1.35f, 0.015f, 0.138f, 0.145f, 0.145f, 2f, rings = 5, segs = 10, halfTop = true)
        addBox(0f, 1.30f, 0.11f, 0.24f, 0.15f, 0.06f, 2f) // fuller hair back

        // Animated left & right clapping/cheering arms (partId 3 & 4)
        addBox(-0.26f, 0.88f, -0.10f, 0.11f, 0.36f, 0.11f, 3f)
        addBox(0.26f, 0.88f, -0.10f, 0.11f, 0.36f, 0.11f, 4f)

        return verts.toFloatArray() to idxs.toShortArray()
    }

    private fun compileProgram(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            return s
        }
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        return p
    }

    companion object {
        private const val INST_VERT = """#version 300 es
            precision highp float;
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec3 aNorm;
            layout(location=2) in float aPartId;
            layout(location=3) in vec4 aPosYaw;
            layout(location=4) in vec4 aAnim;
            layout(location=5) in vec4 aCoat;
            layout(location=6) in vec4 aSkin;
            layout(location=7) in vec4 aHair;

            uniform mat4 uVp;
            uniform float uTime;
            uniform float uApplause;

            out vec3 vNormal;
            out vec3 vWorldPos;
            out vec3 vBaseColor;

            void main() {
                float scale = aAnim.x;
                float phase = aAnim.y;
                float cheer = clamp(aAnim.z * (0.45 + 0.55 * uApplause), 0.0, 1.0);

                vec3 p = aPos;
                // Gentle breathing & sway for torso/head/arms
                if (p.y > 0.55) {
                    float sway = sin(uTime * 1.45 + phase) * 0.025 * (0.5 + cheer);
                    p.x += sway * (p.y - 0.55);
                    p.y += sin(uTime * 2.1 + phase) * 0.012 * cheer;
                }
                // Clapping / cheering arm animation
                if (abs(aPartId - 3.0) < 0.25 || abs(aPartId - 4.0) < 0.25) {
                    float side = (aPartId < 3.5) ? -1.0 : 1.0;
                    float clap = abs(sin(uTime * 7.8 + phase));
                    p.y += cheer * 0.26 * (0.45 + 0.55 * clap);
                    p.x -= side * cheer * (0.06 + 0.09 * (1.0 - clap));
                    p.z -= cheer * 0.14;
                }

                p *= scale;
                float cy = cos(aPosYaw.w);
                float sy = sin(aPosYaw.w);
                vec3 rp = vec3(p.x * cy + p.z * sy, p.y, -p.x * sy + p.z * cy);
                vec3 rn = vec3(aNorm.x * cy + aNorm.z * sy, aNorm.y, -aNorm.x * sy + aNorm.z * cy);
                vec3 world = rp + aPosYaw.xyz;

                if (aPartId < 0.5) {
                    vBaseColor = aCoat.rgb;
                } else if (aPartId < 1.5) {
                    vBaseColor = aSkin.rgb;
                } else if (aPartId < 2.5) {
                    vBaseColor = aHair.rgb;
                } else if (aPartId < 4.5) {
                    vBaseColor = mix(aCoat.rgb, aSkin.rgb, step(0.82, 1.0 - aPos.y) * 0.6);
                } else if (aPartId < 5.5) {
                    vBaseColor = aCoat.rgb * 0.36;
                } else {
                    vBaseColor = vec3(0.92, 0.90, 0.87);
                }

                vWorldPos = world;
                vNormal = normalize(rn);
                gl_Position = uVp * vec4(world, 1.0);
            }
        """

        private const val INST_FRAG = """#version 300 es
            precision mediump float;
            in vec3 vNormal;
            in vec3 vWorldPos;
            in vec3 vBaseColor;

            uniform float uLightMult;
            uniform vec3 uKeyLight;
            uniform vec3 uRimLight;
            uniform vec3 uFogColor;
            uniform vec3 uCamPos;

            out vec4 fragColor;

            void main() {
                vec3 N = normalize(vNormal);
                vec3 L = normalize(vec3(0.28, 0.82, -0.50));
                vec3 V = normalize(uCamPos - vWorldPos);
                float ndl = max(dot(N, L), 0.0);
                float rim = pow(1.0 - max(dot(N, V), 0.0), 2.5);
                vec3 col = vBaseColor * (0.28 + ndl * 0.72 * uKeyLight) * uLightMult
                         + uRimLight * rim * 0.16 * uLightMult;

                float dist = length(uCamPos - vWorldPos);
                float fog = clamp((dist - 16.0) / 34.0, 0.0, 0.48);
                col = mix(col, uFogColor, fog);
                fragColor = vec4(col, 1.0);
            }
        """
    }
}
