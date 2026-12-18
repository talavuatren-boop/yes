package com.example.ui.hands

import android.content.Context
import com.example.music.model.Hand
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Rigged hand mesh (WebXR "generic-hand", MIT licence) loaded from assets/hands/{left,right}.glb.
 * Skinned on the CPU every frame: the 1360 vertices are cheap, and the IK targets come from Hand3DKinematics.
 */
class HandGlbModel private constructor(
    private val pos: FloatArray,
    private val nrm: FloatArray,
    private val jointIdx: IntArray,
    private val weights: FloatArray,
    val indices: ShortArray,
    private val names: List<String>,
    private val jointPos: Array<Vec3>
) {
    val vertexCount = pos.size / 3
    private val nameToIdx = names.withIndex().associate { it.value to it.index }

    private val matA = Array(names.size) { FloatArray(9) }
    private val matB = Array(names.size) { Vec3(0f, 0f, 0f) }

    private fun jp(n: String) = jointPos[nameToIdx.getValue(n)]

    private val chains = listOf(
        listOf("thumb-metacarpal", "thumb-phalanx-proximal", "thumb-phalanx-distal", "thumb-tip"),
        chain("index"), chain("middle"), chain("ring"), chain("pinky")
    )

    private fun chain(n: String) = listOf(
        "$n-finger-phalanx-proximal", "$n-finger-phalanx-intermediate",
        "$n-finger-phalanx-distal", "$n-finger-tip"
    )

    /** Poses the mesh into [out] (interleaved pos+normal, stride 6). Returns the wrist position. */
    fun pose(sk: Hand3DSkeleton, out: FloatArray): Vec3 {
        val s = sk.palmRadiusX / 0.22f
        val m = if (sk.hand == Hand.LEFT) -1f else 1f
        val w = jp("wrist")

        // Rotation that maps the model's "forward / thumb side" frame onto the keyboard's
        val f = (jp("middle-finger-phalanx-proximal") - w).normalized()
        val sgn = if (jp("thumb-tip").x - w.x >= 0f) 1f else -1f
        var d = Vec3(-sgn, 0f, 0f)
        d = (d - f * d.dot(f)).normalized()
        val bm = arrayOf(f, d, f.cross(d))
        val fw = Vec3(0f, -0.12f, -1f).normalized()
        val dw = (Vec3(0f, 1f, 0f) - fw * fw.y).normalized()
        val bw = arrayOf(fw, dw, fw.cross(dw))
        val rot = FloatArray(9)
        for (r in 0..2) for (c in 0..2) {
            var v = 0f
            for (k in 0..2) v += comp(bw[k], r) * comp(bm[k], c)
            rot[r * 3 + c] = v
        }
        val scale = 3.75f * s
        val wr = sk.wristCenter + Vec3(0f, -0.045f * s, 0f)

        fun place(p: Vec3) = wr + mulVec(rot, p - w) * scale
        val baseA = FloatArray(9) { rot[it] * scale }
        val baseB = wr - mulVec(baseA, w)
        for (i in names.indices) {
            baseA.copyInto(matA[i]); matB[i] = baseB
        }

        for (fi in 0..4) {
            val ch = chains[fi]
            val finger = sk.fingers[fi + 1] ?: continue
            val rest = ch.map { place(jp(it)) }
            val len = FloatArray(3) { (rest[it + 1] - rest[it]).length() }
            var t = finger.tip
            val pr = ((0.06f - t.y) / 0.09f).coerceIn(0f, 1f)
            if (fi > 0) {
                val arc = floatArrayOf(0f, 0.02f, -0.03f, 0f, 0.07f)[fi]
                t = Vec3(
                    t.x + m * (fi - 2) * 0.012f * s,
                    t.y,
                    t.z - (0.20f * (1f - pr) + 0.09f * pr) * s / 1.23f + arc * s
                )
            }
            t = Vec3(t.x, maxOf(t.y + 0.012f, -0.02f), t.z)
            val up = if (fi == 0) Vec3(-m * 0.6f, 0.8f, 0f) else Vec3(0f, 1f, 0f)
            val pts = bend(rest[0], t, len, up)
            for (i in 0..2) {
                val q = rotBetween(rest[i + 1] - rest[i], pts[i + 1] - pts[i])
                val a = mulMat(q, baseA)
                val bj = pts[i] - mulVec(a, jp(ch[i]))
                val ji = nameToIdx.getValue(ch[i])
                matA[ji] = a; matB[ji] = bj
            }
            val tip = nameToIdx.getValue(ch[3])
            val last = nameToIdx.getValue(ch[2])
            matA[tip] = matA[last]; matB[tip] = matB[last]
        }

        for (v in 0 until vertexCount) {
            var ox = 0f; var oy = 0f; var oz = 0f
            var nx = 0f; var ny = 0f; var nz = 0f
            val px = pos[v * 3]; val py = pos[v * 3 + 1]; val pz = pos[v * 3 + 2]
            val qx = nrm[v * 3]; val qy = nrm[v * 3 + 1]; val qz = nrm[v * 3 + 2]
            for (k in 0..3) {
                val wt = weights[v * 4 + k]
                if (wt <= 0f) continue
                val j = jointIdx[v * 4 + k]
                val a = matA[j]; val b = matB[j]
                ox += wt * (a[0] * px + a[1] * py + a[2] * pz + b.x)
                oy += wt * (a[3] * px + a[4] * py + a[5] * pz + b.y)
                oz += wt * (a[6] * px + a[7] * py + a[8] * pz + b.z)
                nx += wt * (a[0] * qx + a[1] * qy + a[2] * qz)
                ny += wt * (a[3] * qx + a[4] * qy + a[5] * qz)
                nz += wt * (a[6] * qx + a[7] * qy + a[8] * qz)
            }
            val nl = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            out[v * 6] = ox; out[v * 6 + 1] = oy; out[v * 6 + 2] = oz
            out[v * 6 + 3] = nx / nl; out[v * 6 + 4] = ny / nl; out[v * 6 + 5] = nz / nl
        }
        return wr
    }

    /** Bends a 3-bone chain so its end reaches [target]; fingers curve like a pianist's. */
    private fun bend(root: Vec3, target: Vec3, len: FloatArray, upIn: Vec3): Array<Vec3> {
        var dir = target - root
        var dist = dir.length()
        dir = dir.normalized()
        val u = (upIn - dir * upIn.dot(dir)).normalized()
        dist = min(dist, (len[0] + len[1] + len[2]) * 0.985f)
        val pat = floatArrayOf(1f, -0.15f, -1.15f)
        fun pts(c: Float): Array<FloatArray> {
            val p = Array(4) { FloatArray(2) }
            for (i in 0..2) {
                val a = c * pat[i]
                p[i + 1][0] = p[i][0] + len[i] * cos(a)
                p[i + 1][1] = p[i][1] + len[i] * sin(a)
            }
            return p
        }
        var lo = 0f; var hi = 1.9f
        repeat(18) {
            val mid = (lo + hi) / 2f
            val e = pts(mid)[3]
            if (kotlin.math.hypot(e[0], e[1]) > dist) lo = mid else hi = mid
        }
        val p = pts((lo + hi) / 2f)
        val th = -atan2(p[3][1], p[3][0])
        val c = cos(th); val sn = sin(th)
        return Array(4) { i ->
            val x = c * p[i][0] - sn * p[i][1]
            val y = sn * p[i][0] + c * p[i][1]
            root + dir * x + u * y
        }
    }

    private fun comp(v: Vec3, i: Int) = when (i) { 0 -> v.x; 1 -> v.y; else -> v.z }

    private fun mulVec(m: FloatArray, v: Vec3) = Vec3(
        m[0] * v.x + m[1] * v.y + m[2] * v.z,
        m[3] * v.x + m[4] * v.y + m[5] * v.z,
        m[6] * v.x + m[7] * v.y + m[8] * v.z
    )

    private fun mulMat(a: FloatArray, b: FloatArray): FloatArray {
        val o = FloatArray(9)
        for (r in 0..2) for (c in 0..2) {
            var v = 0f
            for (k in 0..2) v += a[r * 3 + k] * b[k * 3 + c]
            o[r * 3 + c] = v
        }
        return o
    }

    private fun rotBetween(a0: Vec3, b0: Vec3): FloatArray {
        val a = a0.normalized(); val b = b0.normalized()
        val v = a.cross(b); val c = a.dot(b)
        val k = floatArrayOf(0f, -v.z, v.y, v.z, 0f, -v.x, -v.y, v.x, 0f)
        val k2 = mulMat(k, k)
        val f = 1f / (1f + c + 1e-6f)
        return FloatArray(9) { (if (it % 4 == 0) 1f else 0f) + k[it] + k2[it] * f }
    }

    companion object {
        fun load(ctx: Context, asset: String): HandGlbModel {
            val bytes = ctx.assets.open(asset).use { it.readBytes() }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val jsonLen = bb.getInt(12)
            val json = JSONObject(String(bytes, 20, jsonLen, Charsets.UTF_8))
            val binStart = 20 + jsonLen + 8
            val accessors = json.getJSONArray("accessors")
            val views = json.getJSONArray("bufferViews")

            fun read(i: Int): FloatArray {
                val a = accessors.getJSONObject(i)
                val bv = views.getJSONObject(a.getInt("bufferView"))
                val n = a.getInt("count")
                val nc = when (a.getString("type")) {
                    "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; else -> 16
                }
                val ct = a.getInt("componentType")
                val csz = when (ct) { 5126 -> 4; 5123 -> 2; else -> 1 }
                val off = binStart + bv.optInt("byteOffset", 0) + a.optInt("byteOffset", 0)
                val stride = bv.optInt("byteStride", 0).let { if (it == 0) csz * nc else it }
                val out = FloatArray(n * nc)
                for (e in 0 until n) for (c in 0 until nc) {
                    val p = off + e * stride + c * csz
                    out[e * nc + c] = when (ct) {
                        5126 -> bb.getFloat(p)
                        5123 -> (bb.getShort(p).toInt() and 0xFFFF).toFloat()
                        else -> (bytes[p].toInt() and 0xFF).toFloat()
                    }
                }
                return out
            }

            val prim = json.getJSONArray("meshes").getJSONObject(0)
                .getJSONArray("primitives").getJSONObject(0)
            val at = prim.getJSONObject("attributes")
            val skin = json.getJSONArray("skins").getJSONObject(0)
            val jointNodes = skin.getJSONArray("joints")
            val nodes = json.getJSONArray("nodes")
            val names = ArrayList<String>()
            val jpos = ArrayList<Vec3>()
            for (i in 0 until jointNodes.length()) {
                val nd = nodes.getJSONObject(jointNodes.getInt(i))
                names.add(nd.getString("name"))
                val t = nd.getJSONArray("translation")
                jpos.add(Vec3(t.getDouble(0).toFloat(), t.getDouble(1).toFloat(), t.getDouble(2).toFloat()))
            }
            val idx = read(prim.getInt("indices"))
            return HandGlbModel(
                pos = read(at.getInt("POSITION")),
                nrm = read(at.getInt("NORMAL")),
                jointIdx = read(at.getInt("JOINTS_0")).map { it.toInt() }.toIntArray(),
                weights = read(at.getInt("WEIGHTS_0")),
                indices = ShortArray(idx.size) { idx[it].toInt().toShort() },
                names = names,
                jointPos = jpos.toTypedArray()
            )
        }
    }
}
