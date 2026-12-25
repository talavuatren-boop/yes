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
        val pianistBodyIndices: IntArray,
        val texIndex: Int,
        val baseColor: FloatArray,
        val isShoe: Boolean = false
    )

    private class GpuSkinnedPrim(
        val vbo: Int,
        val ibo: Int,
        val indexCount: Int,
        val pianistBodyIbo: Int,
        val pianistBodyIndexCount: Int,
        val texId: Int,
        val baseColor: FloatArray,
        val isShoe: Boolean = false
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
    private val modelM = FloatArray(16)
    private val mvpM = FloatArray(16)
    private val tmpJointM = FloatArray(16)
    private val pianistRigSnapshot = GlbRigSnapshot()
    private val audienceRigPool = ArrayList<GlbRigSnapshot>()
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
            val bufIds = IntArray(3)
            GLES30.glGenBuffers(3, bufIds, 0)
            val fb: FloatBuffer = ByteBuffer.allocateDirect(p.interleaved.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(p.interleaved); position(0) }
            val ib: IntBuffer = ByteBuffer.allocateDirect(p.indices.size * 4)
                .order(ByteOrder.nativeOrder()).asIntBuffer().apply { put(p.indices); position(0) }
            val pib: IntBuffer = ByteBuffer.allocateDirect(p.pianistBodyIndices.size * 4)
                .order(ByteOrder.nativeOrder()).asIntBuffer().apply { put(p.pianistBodyIndices); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufIds[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, p.interleaved.size * 4, fb, GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufIds[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.indices.size * 4, ib, GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufIds[2])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.pianistBodyIndices.size * 4, pib, GLES30.GL_STATIC_DRAW)
            val tid = if (p.texIndex in texIds.indices) texIds[p.texIndex] else 0
            gpuPrims.add(
                GpuSkinnedPrim(
                    vbo = bufIds[0],
                    ibo = bufIds[1],
                    indexCount = p.indices.size,
                    pianistBodyIbo = bufIds[2],
                    pianistBodyIndexCount = p.pianistBodyIndices.size,
                    texId = tid,
                    baseColor = p.baseColor,
                    isShoe = p.isShoe
                )
            )
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun release() {
        for (p in gpuPrims) {
            GLES30.glDeleteBuffers(3, intArrayOf(p.vbo, p.ibo, p.pianistBodyIbo), 0)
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
     * Draws the rigged GLB pianist seated on the concert bench facing -Z with warm natural skin
     * and dark dress shoes, then returns the live joint snapshot so real 3D sculpted hair and
     * tailored tuxedo/gown clothing attach seamlessly to the moving rig.
     */
    fun drawPianistBody(
        vpMatrix: FloatArray,
        frame: PerformanceFrameState,
        character: PianistCharacterPreset,
        env: PerformanceEnvironmentPreset,
        camX: Float, camY: Float, camZ: Float,
        lightMult: Float,
        fogR: Float, fogG: Float, fogB: Float
    ): GlbRigSnapshot? {
        if (program == 0 || gpuPrims.isEmpty()) return null
        val b = frame.body
        val scale = 0.76f
        val pelvisX = b.pelvis.x
        val seatZ = b.pelvis.z - 0.14f
        val rootY = b.pelvis.y - 2.50f * scale

        for (j in 0 until jointCount) Matrix.setIdentityM(localDeltas[j], 0)

        val pedalDipDeg = b.sustainPedalPress.coerceIn(0f, 1f) * 14f
        setJointRot("thigh_L", -62f, 4f, -3f)
        setJointRot("thigh_R", -60f + pedalDipDeg * 0.35f, -4f, 3f)
        setJointRot("shin_L", 44f, 0f, 0f)
        setJointRot("shin_R", 42f - pedalDipDeg * 0.65f, 0f, 0f)

        val leanFwdDeg = (14f + (b.pelvis.z - b.neckBase.z) * 28f).coerceIn(8f, 24f)
        val swayZDeg = ((b.neckBase.x - b.pelvis.x) * 22f).coerceIn(-12f, 12f)
        val headYawDeg = -(b.headYawRad * 180f / Math.PI.toFloat()).coerceIn(-28f, 28f)
        val headPitchDeg = (b.headPitchRad * 180f / Math.PI.toFloat()).coerceIn(-4f, 26f)
        setJointRot("spine_002", leanFwdDeg, 0f, swayZDeg)
        setJointRot("spine_006", headPitchDeg * 0.6f, headYawDeg, -swayZDeg * 0.3f)

        for (j in 0 until jointCount) {
            val p = jointParents[j]
            if (p in 0 until j) {
                Matrix.multiplyMM(worldDeltas[j], 0, worldDeltas[p], 0, localDeltas[j], 0)
            } else {
                System.arraycopy(localDeltas[j], 0, worldDeltas[j], 0, 16)
            }
        }

        fun toMesh(wx: Float, wy: Float, wz: Float): FloatArray = floatArrayOf(
            -(wx - pelvisX) / scale,
            (wy - rootY) / scale,
            -(wz - seatZ) / scale
        )

        val leftWriTarget = toMesh(frame.leftSkeleton.wristCenter.x, frame.leftSkeleton.wristCenter.y, frame.leftSkeleton.wristCenter.z)
        val rightWriTarget = toMesh(frame.rightSkeleton.wristCenter.x, frame.rightSkeleton.wristCenter.y, frame.rightSkeleton.wristCenter.z)

        applyTwoBoneArmIk("upper_arm_L", "forearm_L", "hand_L", leftWriTarget, sideSign = +1f)
        applyTwoBoneArmIk("upper_arm_R", "forearm_R", "hand_R", rightWriTarget, sideSign = -1f)

        for (j in 0 until jointCount) System.arraycopy(worldDeltas[j], 0, packedJoints, j * 16, 16)
        for (j in jointCount until MAX_JOINTS) Matrix.setIdentityM(packedJoints, j * 16)

        Matrix.setIdentityM(modelM, 0)
        Matrix.translateM(modelM, 0, pelvisX, rootY, seatZ)
        Matrix.rotateM(modelM, 0, 180f, 0f, 1f, 0f)
        Matrix.scaleM(modelM, 0, scale, scale, scale)
        Matrix.multiplyMM(mvpM, 0, vpMatrix, 0, modelM, 0)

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
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpM, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelM, 0)
        GLES30.glUniformMatrix4fv(uJoints, MAX_JOINTS, false, packedJoints, 0)

        val skin = character.skinRgb
        for (p in gpuPrims) {
            // Render natural warm skin & dark dress shoes (no chalky white texture or printed logo)
            GLES30.glUniform1i(uUseTex, 0)
            if (p.isShoe) {
                GLES30.glUniform3f(uColor, 0.07f, 0.06f, 0.06f)
            } else {
                GLES30.glUniform3f(uColor, skin[0], skin[1], skin[2])
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vbo)
            if (p.pianistBodyIndexCount <= 0) continue
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.pianistBodyIbo)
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
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, p.pianistBodyIndexCount, GLES30.GL_UNSIGNED_INT, 0)
        }
        for (attr in 0..4) GLES30.glDisableVertexAttribArray(attr)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES30.glEnable(GLES30.GL_CULL_FACE)

        captureRigSnapshot(pianistRigSnapshot, scaleUnit = 1f)
        return pianistRigSnapshot
    }

    /**
     * Exact Law-of-Cosines 2-bone arm IK solved directly using the GLB's own true bone lengths
     * so elbows sit naturally beside the ribs and cuffs ALWAYS meet the 10-finger MIDI wrists with 0 gap.
     */
    private fun applyTwoBoneArmIk(
        upperName: String,
        foreName: String,
        handName: String,
        wristTargetMesh: FloatArray,
        sideSign: Float
    ): FloatArray? {
        val uIdx = jointIndexByName[upperName] ?: return null
        val fIdx = jointIndexByName[foreName] ?: return null
        val hIdx = jointIndexByName[handName]
        val shPivot = jointPivots[uIdx]
        val elPivot = jointPivots[fIdx]
        val haPivot = if (hIdx != null) jointPivots[hIdx] else floatArrayOf(elPivot[0] * 1.55f, elPivot[1], elPivot[2])

        val parentIdx = jointParents[uIdx]
        val shCur = if (parentIdx in 0 until jointCount) transformPoint(worldDeltas[parentIdx], shPivot) else shPivot.copyOf()

        val restUpper = floatArrayOf(elPivot[0] - shPivot[0], elPivot[1] - shPivot[1], elPivot[2] - shPivot[2])
        val restFore = floatArrayOf(haPivot[0] - elPivot[0], haPivot[1] - elPivot[1], haPivot[2] - elPivot[2])
        val uLen = vecLen(restUpper).coerceAtLeast(0.1f)
        val fLen = vecLen(restFore).coerceAtLeast(0.1f)

        val toW = floatArrayOf(wristTargetMesh[0] - shCur[0], wristTargetMesh[1] - shCur[1], wristTargetMesh[2] - shCur[2])
        val dist = vecLen(toW).coerceAtLeast(0.05f)
        val dir = floatArrayOf(toW[0] / dist, toW[1] / dist, toW[2] / dist)
        val maxReach = (uLen + fLen) * 0.985f
        val dEff = dist.coerceIn(abs(uLen - fLen) + 0.08f, maxReach)

        val cosA = ((uLen * uLen + dEff * dEff - fLen * fLen) / (2f * uLen * dEff)).coerceIn(-1f, 1f)
        val sinA = kotlin.math.sqrt((1f - cosA * cosA).coerceAtLeast(0f).toDouble()).toFloat()

        // Natural pianist elbow pole: comfortably downward, gently outward, slightly back toward torso
        val pole = floatArrayOf(sideSign * 0.56f, -0.78f, -0.28f)
        val pDot = pole[0] * dir[0] + pole[1] * dir[1] + pole[2] * dir[2]
        var ox = pole[0] - dir[0] * pDot
        var oy = pole[1] - dir[1] * pDot
        var oz = pole[2] - dir[2] * pDot
        val oLen = kotlin.math.sqrt((ox * ox + oy * oy + oz * oz).toDouble()).toFloat().coerceAtLeast(1e-4f)
        ox /= oLen; oy /= oLen; oz /= oLen

        val elCur = floatArrayOf(
            shCur[0] + dir[0] * (uLen * cosA) + ox * (uLen * sinA),
            shCur[1] + dir[1] * (uLen * cosA) + oy * (uLen * sinA),
            shCur[2] + dir[2] * (uLen * cosA) + oz * (uLen * sinA)
        )

        // Rotate upper arm from restUpper -> (elCur - shCur)
        val tgtUpper = floatArrayOf(elCur[0] - shCur[0], elCur[1] - shCur[1], elCur[2] - shCur[2])
        val rUpper = rotFromTo4x4(restUpper, tgtUpper)
        buildPivotTransform(worldDeltas[uIdx], shCur, rUpper, shPivot)

        // Pure rigid rotation from restFore -> (wristTargetMesh - elCur) to preserve 100% standard GLB proportions
        val tgtFore = floatArrayOf(wristTargetMesh[0] - elCur[0], wristTargetMesh[1] - elCur[1], wristTargetMesh[2] - elCur[2])
        val rFore = rotFromTo4x4(restFore, tgtFore)
        buildPivotTransform(worldDeltas[fIdx], elCur, rFore, elPivot)

        // Keep hand/finger children locked smoothly to forearm cuff so zero vertices tear at the wrist seam
        if (hIdx != null) {
            System.arraycopy(worldDeltas[fIdx], 0, worldDeltas[hIdx], 0, 16)
            for (j in hIdx + 1 until jointCount) {
                val jn = jointNames[j]
                if ((jn.startsWith("finger") || jn.startsWith("thumb")) && jn.endsWith(if (sideSign > 0f) "_L" else "_R")) {
                    System.arraycopy(worldDeltas[fIdx], 0, worldDeltas[j], 0, 16)
                }
            }
        }
        return elCur
    }

    private fun vecLen(v: FloatArray): Float =
        kotlin.math.sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble()).toFloat()

    /**
     * Draws all seated cheering/applauding instances of the real rigged GLB character
     * in neat straight parallel auditorium rows BELOW the stage lip facing the piano,
     * returning their live joint snapshots so real 3D blazers, trousers, and sculpted hair
     * are rendered in a single batched pass immediately afterwards.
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
    ): List<GlbRigSnapshot> {
        if (program == 0 || gpuPrims.isEmpty()) return emptyList()
        val clampedDensity = density.coerceIn(0f, 1f)
        if (clampedDensity <= 0.01f) return emptyList()
        val vis = visibility.coerceIn(0.32f, 1f)
        val cheer = applauseIntensity.coerceIn(0f, 1f)

        val seats = PerformanceRoomRenderer.audienceSeatsFor(env, clampedDensity)
        if (seats.isEmpty()) return emptyList()

        while (audienceRigPool.size < seats.size) audienceRigPool.add(GlbRigSnapshot())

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

        val charScale = if (env == PerformanceEnvironmentPreset.THEATRE_STAGE) 0.50f else 0.46f
        val rootOffsetY = if (env == PerformanceEnvironmentPreset.THEATRE_STAGE) -0.50f else -0.54f
        val scaleUnit = charScale / 0.76f
        for (i in seats.indices) {
            val (sx, sz, seatFloor) = seats[i]
            val yawDeg = 180f + Math.toDegrees(atan2(sx.toDouble(), sz.toDouble())).toFloat().coerceIn(-10f, 10f)
            val phase = audiencePhase * (1f + cheer * 2.2f) + i * 1.13f
            val isHighCheer = (i % 3 == 0)
            val style = GlbCharacterOutfitRenderer.audienceStyleFor(i)

            poseSeated(phase, cheer, isHighCheer, i)

            val bounceY = sin(phase * 1.5f) * (0.01f + cheer * 0.032f)
            Matrix.setIdentityM(modelM, 0)
            Matrix.translateM(modelM, 0, sx, seatFloor + rootOffsetY + bounceY, sz)
            Matrix.rotateM(modelM, 0, yawDeg, 0f, 1f, 0f)
            Matrix.scaleM(modelM, 0, charScale, charScale, charScale)
            Matrix.multiplyMM(mvpM, 0, vpMatrix, 0, modelM, 0)

            captureRigSnapshot(audienceRigPool[i], scaleUnit)

            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpM, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, modelM, 0)
            GLES30.glUniformMatrix4fv(uJoints, MAX_JOINTS, false, packedJoints, 0)

            for (p in gpuPrims) {
                GLES30.glUniform1i(uUseTex, 0)
                if (p.isShoe) {
                    GLES30.glUniform3f(uColor, 0.08f * vis, 0.07f * vis, 0.07f * vis)
                } else {
                    GLES30.glUniform3f(uColor, style.skin[0] * vis, style.skin[1] * vis, style.skin[2] * vis)
                }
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
        return audienceRigPool.subList(0, seats.size)
    }

    private fun captureRigSnapshot(out: GlbRigSnapshot, scaleUnit: Float) {
        val invBaseScale = 1f / 0.76f // Converts GLB local mesh units to PianistDetailMeshes world unit size
        // Torso frame anchored to spine_002, facing -Z (rotate 180 deg Y from GLB's +Z front)
        buildJointFrame(out.torsoFrame, "spine_002", yOff = 0.08f, zOff = -0.02f, meshScale = invBaseScale)
        // Head frame anchored to spine_006 cranium center
        buildJointFrame(out.headFrame, "spine_006", yOff = 0.21f, zOff = 0.01f, meshScale = invBaseScale)
        out.shL = jointWorldVec("upper_arm_L")
        out.elL = jointWorldVec("forearm_L")
        out.wrL = jointWorldVec("hand_L")
        out.shR = jointWorldVec("upper_arm_R")
        out.elR = jointWorldVec("forearm_R")
        out.wrR = jointWorldVec("hand_R")
        out.hipL = jointWorldVec("thigh_L")
        out.kneeL = jointWorldVec("shin_L")
        out.ankleL = jointWorldVec("foot_L")
        out.hipR = jointWorldVec("thigh_R")
        out.kneeR = jointWorldVec("shin_R")
        out.ankleR = jointWorldVec("foot_R")
        out.pelvisPos = jointWorldVec("spine")
        out.neckBasePos = jointWorldVec("spine_004")
        out.headCenterPos = jointWorldVec("spine_006", yOff = 0.21f)
        out.scaleUnit = scaleUnit
    }

    private fun buildJointFrame(out: FloatArray, name: String, yOff: Float, zOff: Float, meshScale: Float) {
        val j = jointIndexByName[name]
        if (j == null) {
            System.arraycopy(modelM, 0, out, 0, 16)
            return
        }
        val pv = jointPivots[j]
        Matrix.multiplyMM(tmpJointM, 0, modelM, 0, worldDeltas[j], 0)
        Matrix.translateM(tmpJointM, 0, pv[0], pv[1] + yOff, pv[2] + zOff)
        Matrix.rotateM(tmpJointM, 0, 180f, 0f, 1f, 0f)
        Matrix.scaleM(tmpJointM, 0, meshScale, meshScale, meshScale)
        System.arraycopy(tmpJointM, 0, out, 0, 16)
    }

    private fun jointWorldVec(name: String, yOff: Float = 0f, zOff: Float = 0f): com.example.ui.hands.Vec3 {
        val j = jointIndexByName[name] ?: return com.example.ui.hands.Vec3(0f, 0f, 0f)
        val pv = jointPivots[j]
        val mp = transformPoint(worldDeltas[j], floatArrayOf(pv[0], pv[1] + yOff, pv[2] + zOff))
        val wp = transformPoint(modelM, mp)
        return com.example.ui.hands.Vec3(wp[0], wp[1], wp[2])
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

    private fun transformPoint(m: FloatArray, p: FloatArray): FloatArray = floatArrayOf(
        m[0] * p[0] + m[4] * p[1] + m[8] * p[2] + m[12],
        m[1] * p[0] + m[5] * p[1] + m[9] * p[2] + m[13],
        m[2] * p[0] + m[6] * p[1] + m[10] * p[2] + m[14]
    )

    private fun buildPivotTransform(out: FloatArray, dstPivot: FloatArray, rot: FloatArray, srcPivot: FloatArray) {
        val t1 = FloatArray(16)
        val tmp = FloatArray(16)
        Matrix.setIdentityM(t1, 0)
        Matrix.translateM(t1, 0, dstPivot[0], dstPivot[1], dstPivot[2])
        Matrix.multiplyMM(tmp, 0, t1, 0, rot, 0)
        Matrix.translateM(tmp, 0, -srcPivot[0], -srcPivot[1], -srcPivot[2])
        System.arraycopy(tmp, 0, out, 0, 16)
    }

    private fun rotFromTo4x4(from: FloatArray, to: FloatArray): FloatArray {
        val fl = kotlin.math.sqrt((from[0] * from[0] + from[1] * from[1] + from[2] * from[2]).toDouble()).toFloat()
        val tl = kotlin.math.sqrt((to[0] * to[0] + to[1] * to[1] + to[2] * to[2]).toDouble()).toFloat()
        val res = FloatArray(16)
        Matrix.setIdentityM(res, 0)
        if (fl < 1e-5f || tl < 1e-5f) return res
        val ux = from[0] / fl; val uy = from[1] / fl; val uz = from[2] / fl
        val vx = to[0] / tl; val vy = to[1] / tl; val vz = to[2] / tl
        val dot = (ux * vx + uy * vy + uz * vz).coerceIn(-1f, 1f)
        if (dot > 0.9999f) return res
        if (dot < -0.9999f) {
            // 180-degree rotation around any orthogonal axis
            val ax = if (abs(ux) < 0.9f) 1f else 0f
            val ay = if (abs(ux) < 0.9f) 0f else 1f
            val cx = uy * 0f - uz * ay
            val cy = uz * ax - ux * 0f
            val cz = ux * ay - uy * ax
            val cl = kotlin.math.sqrt((cx * cx + cy * cy + cz * cz).toDouble()).toFloat().coerceAtLeast(1e-5f)
            Matrix.rotateM(res, 0, 180f, cx / cl, cy / cl, cz / cl)
            return res
        }
        val cx = uy * vz - uz * vy
        val cy = uz * vx - ux * vz
        val cz = ux * vy - uy * vx
        val angleDeg = Math.toDegrees(kotlin.math.acos(dot.toDouble())).toFloat()
        val cl = kotlin.math.sqrt((cx * cx + cy * cy + cz * cz).toDouble()).toFloat().coerceAtLeast(1e-5f)
        Matrix.rotateM(res, 0, angleDeg, cx / cl, cy / cl, cz / cl)
        return res
    }

    companion object {
        private const val MAX_JOINTS = 48

        private val SKIP_NODE_NAMES = setOf(
            "Deck", "Front Bush Bottom", "Front Bush Top", "Front left wheel",
            "Front right wheel", "Front Truck", "Rear Bush Bottom", "Rear Bush Top",
            "Rear left wheel", "Rear right wheel", "Rear Truck", "Ground",
            "chest logo"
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
                vec3 H = normalize(Lkey + V);
                float diffK = max(dot(N, Lkey), 0.0);
                float diffF = max(dot(N, Lfill), 0.0) * 0.58;
                float spec = pow(max(dot(N, H), 0.0), 22.0) * 0.16;
                float rim = pow(max(1.0 - max(dot(N, V), 0.0), 0.0), 2.5) * max(dot(N, Lrim) * 0.5 + 0.5, 0.25);
                float hemi = N.y * 0.5 + 0.5;
                vec3 amb = mix(albedo * 0.28, albedo * 0.50, hemi);
                vec3 col = amb + (albedo * (diffK * uKeyLight + diffF * uFillLight) + spec * uKeyLight + rim * uRimLight * 0.30) * uLightMult;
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

            // Load all human meshes unmodified (`man.actual`, `chest logo`, `shoes`), skipping only skateboard & ground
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
                    val baseColor = floatArrayOf(1f, 1f, 1f)
                    if (prim.has("material")) {
                        val mat = materials.getJSONObject(prim.getInt("material"))
                        val pbr = mat.optJSONObject("pbrMetallicRoughness")
                        if (pbr != null) {
                            val bcf = pbr.optJSONArray("baseColorFactor")
                            if (bcf != null && bcf.length() >= 3) {
                                baseColor[0] = bcf.getDouble(0).toFloat()
                                baseColor[1] = bcf.getDouble(1).toFloat()
                                baseColor[2] = bcf.getDouble(2).toFloat()
                            }
                            val bct = pbr.optJSONObject("baseColorTexture")
                            if (bct != null) {
                                val ti = bct.getInt("index")
                                texIndex = textures.getJSONObject(ti).optInt("source", -1)
                            }
                        }
                    }
                    // Filter out GLB hand/finger/thumb triangles from the pianist body mesh
                    // so the articulated 5-finger pianist hands never overlap static GLB hands.
                    val isHandJoint = BooleanArray(jCount) { ji ->
                        val jn = jNames[ji].lowercase()
                        jn.startsWith("hand_") || jn.startsWith("finger") || jn.startsWith("thumb")
                    }
                    val handWeightedVert = BooleanArray(vCount) { v ->
                        var hw = 0f
                        val jo = v * 4
                        for (k in 0 until 4) {
                            val ji = jnts[jo + k]
                            if (ji in 0 until jCount && isHandJoint[ji]) {
                                hw += wts[jo + k]
                            }
                        }
                        hw > 0.35f
                    }
                    val bodyIdxList = ArrayList<Int>(indices.size)
                    var ti = 0
                    while (ti + 2 < indices.size) {
                        val a = indices[ti]
                        val b = indices[ti + 1]
                        val c = indices[ti + 2]
                        val drop = (a in 0 until vCount && handWeightedVert[a]) ||
                            (b in 0 until vCount && handWeightedVert[b]) ||
                            (c in 0 until vCount && handWeightedVert[c])
                        if (!drop) {
                            bodyIdxList.add(a)
                            bodyIdxList.add(b)
                            bodyIdxList.add(c)
                        }
                        ti += 3
                    }
                    val pianistBodyIndices = if (bodyIdxList.isNotEmpty()) bodyIdxList.toIntArray() else indices
                    loadedPrims.add(
                        CpuSkinnedPrim(
                            interleaved = interleaved,
                            indices = indices,
                            pianistBodyIndices = pianistBodyIndices,
                            texIndex = texIndex,
                            baseColor = baseColor,
                            isShoe = name.equals("shoes", ignoreCase = true)
                        )
                    )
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
