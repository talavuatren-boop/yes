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
import java.nio.ShortBuffer
import kotlin.math.abs

/**
 * Pure-Kotlin, zero-dependency binary glTF 2.0 (.glb) parser and OpenGL ES 3.0 mesh/texture container.
 * Supports multi-node scene hierarchies, TRS/matrix transforms, embedded JPEG/PNG PBR baseColor textures,
 * u8/u16/u32 index buffers, per-node visibility/rotation overrides (e.g., animated grand piano lid),
 * and safe fallback when extensions like Draco/KTX2 are present.
 */
internal data class GlbMaterialData(
    val name: String,
    val baseR: Float,
    val baseG: Float,
    val baseB: Float,
    val baseA: Float,
    val metallic: Float,
    val roughness: Float,
    val baseColorImageIndex: Int
)

internal class GlbPrimitiveCpu(
    val vertices: FloatArray, // interleaved: px,py,pz, nx,ny,nz, u,v (8 floats/vert)
    val indicesU16: ShortArray?,
    val indicesU32: IntArray?,
    val vertexCount: Int,
    val materialIndex: Int
)

internal class GlbNodeCpu(
    val name: String,
    val localMatrix: FloatArray, // 16 floats column-major
    val meshIndex: Int,
    val children: IntArray
)

internal class GlbAssetCpu(
    val assetName: String,
    val nodes: List<GlbNodeCpu>,
    val rootNodes: IntArray,
    val meshes: List<List<GlbPrimitiveCpu>>,
    val materials: List<GlbMaterialData>,
    val embeddedImages: List<ByteArray?> // raw JPEG/PNG bytes
) {
    val totalTriangles: Int by lazy {
        var sum = 0
        for (m in meshes) {
            for (p in m) {
                sum += when {
                    p.indicesU32 != null -> p.indicesU32.size / 3
                    p.indicesU16 != null -> p.indicesU16.size / 3
                    else -> p.vertexCount / 3
                }
            }
        }
        sum
    }
}

internal object GlbModelLoader {
    private const val GLB_MAGIC = 0x46546C67 // "glTF"
    private const val CHUNK_JSON = 0x4E4F534A // "JSON"
    private const val CHUNK_BIN = 0x004E4942 // "BIN\0"

    fun loadFromAssets(context: Context, assetPath: String): GlbAssetCpu? = runCatching {
        context.assets.open(assetPath).use { it.readBytes() }
    }.getOrNull()?.let { bytes -> parseGlbBytes(assetPath, bytes) }

    fun parseGlbBytes(assetName: String, bytes: ByteArray): GlbAssetCpu? {
        if (bytes.size < 20) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.int
        val version = buf.int
        val totalLen = buf.int
        if (magic != GLB_MAGIC || version != 2 || totalLen <= 12) return null

        var jsonText: String? = null
        var binOffset = -1
        var binLength = 0

        while (buf.position() + 8 <= bytes.size && buf.position() < totalLen) {
            val chunkLen = buf.int
            val chunkType = buf.int
            val dataStart = buf.position()
            if (chunkLen < 0 || dataStart + chunkLen > bytes.size) break
            when (chunkType) {
                CHUNK_JSON -> jsonText = String(bytes, dataStart, chunkLen, Charsets.UTF_8)
                CHUNK_BIN -> {
                    binOffset = dataStart
                    binLength = chunkLen
                }
            }
            buf.position(dataStart + chunkLen)
        }

        val json = jsonText?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        if (binOffset < 0 || binLength <= 0) return null

        // Bail safely if model requires unsupported compression extensions
        val reqExts = json.optJSONArray("extensionsRequired")
        if (reqExts != null) {
            for (i in 0 until reqExts.length()) {
                val ext = reqExts.optString(i)
                if (ext == "EXT_meshopt_compression" ||
                    ext == "KHR_draco_mesh_compression" ||
                    ext == "KHR_texture_basisu"
                ) {
                    return null
                }
            }
        }

        val binBuf = ByteBuffer.wrap(bytes, binOffset, binLength).slice().order(ByteOrder.LITTLE_ENDIAN)
        val bufferViews = json.optJSONArray("bufferViews") ?: JSONArray()
        val accessors = json.optJSONArray("accessors") ?: JSONArray()
        val materialsJson = json.optJSONArray("materials") ?: JSONArray()
        val texturesJson = json.optJSONArray("textures") ?: JSONArray()
        val imagesJson = json.optJSONArray("images") ?: JSONArray()
        val meshesJson = json.optJSONArray("meshes") ?: JSONArray()
        val nodesJson = json.optJSONArray("nodes") ?: JSONArray()

        val embeddedImages = ArrayList<ByteArray?>(imagesJson.length())
        for (i in 0 until imagesJson.length()) {
            val img = imagesJson.optJSONObject(i)
            val bvIdx = img?.optInt("bufferView", -1) ?: -1
            val mime = img?.optString("mimeType", "").orEmpty()
            if (bvIdx in 0 until bufferViews.length() && (mime.contains("jpeg") || mime.contains("jpg") || mime.contains("png") || mime.contains("webp") || mime.isEmpty())) {
                val bv = bufferViews.getJSONObject(bvIdx)
                val off = bv.optInt("byteOffset", 0)
                val len = bv.optInt("byteLength", 0)
                if (off >= 0 && len > 0 && off + len <= binLength) {
                    val out = ByteArray(len)
                    System.arraycopy(bytes, binOffset + off, out, 0, len)
                    embeddedImages.add(out)
                } else {
                    embeddedImages.add(null)
                }
            } else {
                embeddedImages.add(null)
            }
        }

        val materials = ArrayList<GlbMaterialData>(materialsJson.length())
        for (i in 0 until materialsJson.length()) {
            val m = materialsJson.getJSONObject(i)
            val pmr = m.optJSONObject("pbrMetallicRoughness")
            val factor = pmr?.optJSONArray("baseColorFactor")
            val texObj = pmr?.optJSONObject("baseColorTexture")
            val texIdx = texObj?.optInt("index", -1) ?: -1
            val imgIdx = if (texIdx in 0 until texturesJson.length()) {
                texturesJson.getJSONObject(texIdx).optInt("source", -1)
            } else -1
            materials.add(
                GlbMaterialData(
                    name = m.optString("name", "mat_$i"),
                    baseR = factor?.optDouble(0, 1.0)?.toFloat() ?: 0.85f,
                    baseG = factor?.optDouble(1, 1.0)?.toFloat() ?: 0.85f,
                    baseB = factor?.optDouble(2, 1.0)?.toFloat() ?: 0.85f,
                    baseA = factor?.optDouble(3, 1.0)?.toFloat() ?: 1.0f,
                    metallic = pmr?.optDouble("metallicFactor", 0.0)?.toFloat() ?: 0.0f,
                    roughness = pmr?.optDouble("roughnessFactor", 0.5)?.toFloat() ?: 0.5f,
                    baseColorImageIndex = imgIdx
                )
            )
        }

        val meshes = ArrayList<List<GlbPrimitiveCpu>>(meshesJson.length())
        for (i in 0 until meshesJson.length()) {
            val meshObj = meshesJson.getJSONObject(i)
            val primsJson = meshObj.optJSONArray("primitives") ?: JSONArray()
            val primList = ArrayList<GlbPrimitiveCpu>(primsJson.length())
            for (pIdx in 0 until primsJson.length()) {
                val p = primsJson.getJSONObject(pIdx)
                val mode = p.optInt("mode", 4) // 4 = TRIANGLES
                if (mode != 4) continue
                val attrs = p.optJSONObject("attributes") ?: continue
                val posAccIdx = attrs.optInt("POSITION", -1)
                if (posAccIdx < 0) continue

                val pos = readFloatVecAccessor(binBuf, bufferViews, accessors, posAccIdx, 3) ?: continue
                val vertCount = pos.size / 3
                val normAccIdx = attrs.optInt("NORMAL", -1)
                val norm = if (normAccIdx >= 0) {
                    readFloatVecAccessor(binBuf, bufferViews, accessors, normAccIdx, 3)
                } else null
                val uvAccIdx = attrs.optInt("TEXCOORD_0", -1)
                val uv = if (uvAccIdx >= 0) {
                    readFloatVecAccessor(binBuf, bufferViews, accessors, uvAccIdx, 2)
                } else null

                val interleaved = FloatArray(vertCount * 8)
                for (v in 0 until vertCount) {
                    val o = v * 8
                    interleaved[o] = pos[v * 3]
                    interleaved[o + 1] = pos[v * 3 + 1]
                    interleaved[o + 2] = pos[v * 3 + 2]
                    if (norm != null && v * 3 + 2 < norm.size) {
                        interleaved[o + 3] = norm[v * 3]
                        interleaved[o + 4] = norm[v * 3 + 1]
                        interleaved[o + 5] = norm[v * 3 + 2]
                    } else {
                        interleaved[o + 3] = 0f
                        interleaved[o + 4] = 1f
                        interleaved[o + 5] = 0f
                    }
                    if (uv != null && v * 2 + 1 < uv.size) {
                        interleaved[o + 6] = uv[v * 2]
                        interleaved[o + 7] = uv[v * 2 + 1]
                    } else {
                        interleaved[o + 6] = 0f
                        interleaved[o + 7] = 0f
                    }
                }

                var u16: ShortArray? = null
                var u32: IntArray? = null
                val idxAccIdx = p.optInt("indices", -1)
                if (idxAccIdx >= 0) {
                    val acc = accessors.getJSONObject(idxAccIdx)
                    val compType = acc.getInt("componentType")
                    val count = acc.getInt("count")
                    val bv = bufferViews.getJSONObject(acc.getInt("bufferView"))
                    val off = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
                    when (compType) {
                        5121 -> { // UNSIGNED_BYTE
                            val out = ShortArray(count)
                            for (k in 0 until count) {
                                out[k] = (binBuf.get(off + k).toInt() and 0xFF).toShort()
                            }
                            u16 = out
                        }
                        5123 -> { // UNSIGNED_SHORT
                            val out = ShortArray(count)
                            for (k in 0 until count) {
                                out[k] = binBuf.getShort(off + k * 2)
                            }
                            u16 = out
                        }
                        5125 -> { // UNSIGNED_INT
                            if (vertCount <= 65535) {
                                val out = ShortArray(count)
                                for (k in 0 until count) {
                                    out[k] = binBuf.getInt(off + k * 4).toShort()
                                }
                                u16 = out
                            } else {
                                val out = IntArray(count)
                                for (k in 0 until count) {
                                    out[k] = binBuf.getInt(off + k * 4)
                                }
                                u32 = out
                            }
                        }
                    }
                }

                primList.add(
                    GlbPrimitiveCpu(
                        vertices = interleaved,
                        indicesU16 = u16,
                        indicesU32 = u32,
                        vertexCount = vertCount,
                        materialIndex = p.optInt("material", -1)
                    )
                )
            }
            meshes.add(primList)
        }

        val nodes = ArrayList<GlbNodeCpu>(nodesJson.length())
        for (i in 0 until nodesJson.length()) {
            val n = nodesJson.getJSONObject(i)
            val m = FloatArray(16)
            val matArr = n.optJSONArray("matrix")
            if (matArr != null && matArr.length() == 16) {
                for (k in 0 until 16) m[k] = matArr.getDouble(k).toFloat()
            } else {
                Matrix.setIdentityM(m, 0)
                val t = n.optJSONArray("translation")
                if (t != null && t.length() == 3) {
                    Matrix.translateM(m, 0, t.getDouble(0).toFloat(), t.getDouble(1).toFloat(), t.getDouble(2).toFloat())
                }
                val r = n.optJSONArray("rotation")
                if (r != null && r.length() == 4) {
                    val rotM = quatToMatrix(
                        r.getDouble(0).toFloat(),
                        r.getDouble(1).toFloat(),
                        r.getDouble(2).toFloat(),
                        r.getDouble(3).toFloat()
                    )
                    val tmp = FloatArray(16)
                    Matrix.multiplyMM(tmp, 0, m, 0, rotM, 0)
                    System.arraycopy(tmp, 0, m, 0, 16)
                }
                val s = n.optJSONArray("scale")
                if (s != null && s.length() == 3) {
                    Matrix.scaleM(m, 0, s.getDouble(0).toFloat(), s.getDouble(1).toFloat(), s.getDouble(2).toFloat())
                }
            }
            val chArr = n.optJSONArray("children")
            val children = if (chArr != null) {
                IntArray(chArr.length()) { chArr.getInt(it) }
            } else IntArray(0)

            nodes.add(
                GlbNodeCpu(
                    name = n.optString("name", "node_$i"),
                    localMatrix = m,
                    meshIndex = n.optInt("mesh", -1),
                    children = children
                )
            )
        }

        val defaultScene = json.optInt("scene", 0)
        val scenesJson = json.optJSONArray("scenes")
        val rootNodes = if (scenesJson != null && defaultScene in 0 until scenesJson.length()) {
            val rn = scenesJson.getJSONObject(defaultScene).optJSONArray("nodes")
            if (rn != null) IntArray(rn.length()) { rn.getInt(it) } else IntArray(0)
        } else if (nodes.isNotEmpty()) {
            intArrayOf(0)
        } else IntArray(0)

        return GlbAssetCpu(assetName, nodes, rootNodes, meshes, materials, embeddedImages)
    }

    private fun readFloatVecAccessor(
        binBuf: ByteBuffer,
        bufferViews: JSONArray,
        accessors: JSONArray,
        accIdx: Int,
        components: Int
    ): FloatArray? {
        if (accIdx !in 0 until accessors.length()) return null
        val acc = accessors.getJSONObject(accIdx)
        val compType = acc.getInt("componentType")
        if (compType != 5126) return null // FLOAT only
        val count = acc.getInt("count")
        val bvIdx = acc.optInt("bufferView", -1)
        if (bvIdx !in 0 until bufferViews.length()) return null
        val bv = bufferViews.getJSONObject(bvIdx)
        val baseOff = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val stride = bv.optInt("byteStride", components * 4)
        val out = FloatArray(count * components)
        for (i in 0 until count) {
            val off = baseOff + i * stride
            if (off + components * 4 > binBuf.limit()) break
            for (c in 0 until components) {
                out[i * components + c] = binBuf.getFloat(off + c * 4)
            }
        }
        return out
    }

    private fun quatToMatrix(x: Float, y: Float, z: Float, w: Float): FloatArray {
        val m = FloatArray(16)
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z
        m[0] = 1f - 2f * (yy + zz)
        m[1] = 2f * (xy + wz)
        m[2] = 2f * (xz - wy)
        m[3] = 0f
        m[4] = 2f * (xy - wz)
        m[5] = 1f - 2f * (xx + zz)
        m[6] = 2f * (yz + wx)
        m[7] = 0f
        m[8] = 2f * (xz + wy)
        m[9] = 2f * (yz - wx)
        m[10] = 1f - 2f * (xx + yy)
        m[11] = 0f
        m[12] = 0f; m[13] = 0f; m[14] = 0f; m[15] = 1f
        return m
    }
}

/**
 * GPU-resident GLB model backed by OpenGL ES 3.0 VBO/IBOs and embedded JPEG/PNG textures.
 */
internal class GlbGpuModel(private val cpu: GlbAssetCpu) {
    private class GpuPrim(
        val vbo: Int,
        val ibo: Int,
        val indexCount: Int,
        val indexType: Int, // GL_UNSIGNED_SHORT / GL_UNSIGNED_INT / 0 (non-indexed)
        val vertexCount: Int,
        val material: GlbMaterialData?
    )

    private val gpuMeshes = ArrayList<List<GpuPrim>>(cpu.meshes.size)
    private val imageTexIds = IntArray(cpu.embeddedImages.size)
    private val tempWorldM = FloatArray(16)
    private val tempMvpM = FloatArray(16)

    init {
        for (i in cpu.embeddedImages.indices) {
            val raw = cpu.embeddedImages[i] ?: continue
            val opts = BitmapFactory.Options().apply {
                // Keep VRAM light on mobile GPUs
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
            var sample = 1
            while (opts.outWidth / sample > 1024 || opts.outHeight / sample > 1024) {
                sample *= 2
            }
            val bmp = BitmapFactory.decodeByteArray(
                raw,
                0,
                raw.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: continue
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            bmp.recycle()
            imageTexIds[i] = tex[0]
        }

        for (meshPrims in cpu.meshes) {
            val gList = ArrayList<GpuPrim>(meshPrims.size)
            for (p in meshPrims) {
                val ids = IntArray(2)
                GLES30.glGenBuffers(2, ids, 0)
                val vbo = ids[0]
                val ibo = ids[1]
                val vb: FloatBuffer = ByteBuffer.allocateDirect(p.vertices.size * 4)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(p.vertices); position(0) }
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, p.vertices.size * 4, vb, GLES30.GL_STATIC_DRAW)

                val (idxCount, idxType) = when {
                    p.indicesU16 != null -> {
                        val sb: ShortBuffer = ByteBuffer.allocateDirect(p.indicesU16.size * 2)
                            .order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(p.indicesU16); position(0) }
                        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
                        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.indicesU16.size * 2, sb, GLES30.GL_STATIC_DRAW)
                        p.indicesU16.size to GLES30.GL_UNSIGNED_SHORT
                    }
                    p.indicesU32 != null -> {
                        val ib: IntBuffer = ByteBuffer.allocateDirect(p.indicesU32.size * 4)
                            .order(ByteOrder.nativeOrder()).asIntBuffer().apply { put(p.indicesU32); position(0) }
                        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
                        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.indicesU32.size * 4, ib, GLES30.GL_STATIC_DRAW)
                        p.indicesU32.size to GLES30.GL_UNSIGNED_INT
                    }
                    else -> 0 to 0
                }
                val mat = if (p.materialIndex in cpu.materials.indices) cpu.materials[p.materialIndex] else null
                gList.add(GpuPrim(vbo, ibo, idxCount, idxType, p.vertexCount, mat))
            }
            gpuMeshes.add(gList)
        }
    }

    fun release() {
        for (list in gpuMeshes) {
            for (p in list) {
                GLES30.glDeleteBuffers(2, intArrayOf(p.vbo, p.ibo), 0)
            }
        }
        val validTex = imageTexIds.filter { it != 0 }.toIntArray()
        if (validTex.isNotEmpty()) {
            GLES30.glDeleteTextures(validTex.size, validTex, 0)
        }
    }

    fun draw(
        vpMatrix: FloatArray,
        rootMatrix: FloatArray,
        uMvp: Int,
        uModel: Int,
        uColor: Int,
        uSpec: Int,
        uShininess: Int,
        uUseTex: Int,
        uEmissive: Int,
        uTex: Int,
        lacquerTint: FloatArray? = null,
        lacquerSpec: Float = 0.85f,
        lacquerShine: Float = 84f,
        bodyTint: FloatArray? = null,
        bodySpec: Float = 0.42f,
        bodyShine: Float = 38f,
        skipNodes: Set<String> = emptySet(),
        nodeRotZDeg: Map<String, Float> = emptyMap(),
        doubleSided: Boolean = false,
        emissiveBoost: Float = 0f
    ) {
        if (doubleSided) GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glUniform1i(uTex, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        for (rn in cpu.rootNodes) {
            drawNodeRecursive(
                rn, rootMatrix, vpMatrix,
                uMvp, uModel, uColor, uSpec, uShininess, uUseTex, uEmissive,
                lacquerTint, lacquerSpec, lacquerShine,
                bodyTint, bodySpec, bodyShine,
                skipNodes, nodeRotZDeg, emissiveBoost
            )
        }
        if (doubleSided) GLES30.glEnable(GLES30.GL_CULL_FACE)
    }

    private fun drawNodeRecursive(
        nodeIdx: Int,
        parentM: FloatArray,
        vpMatrix: FloatArray,
        uMvp: Int,
        uModel: Int,
        uColor: Int,
        uSpec: Int,
        uShininess: Int,
        uUseTex: Int,
        uEmissive: Int,
        lacquerTint: FloatArray?,
        lacquerSpec: Float,
        lacquerShine: Float,
        bodyTint: FloatArray?,
        bodySpec: Float,
        bodyShine: Float,
        skipNodes: Set<String>,
        nodeRotZDeg: Map<String, Float>,
        emissiveBoost: Float
    ) {
        if (nodeIdx !in cpu.nodes.indices) return
        val node = cpu.nodes[nodeIdx]
        if (skipNodes.contains(node.name)) return

        val worldM = FloatArray(16)
        Matrix.multiplyMM(worldM, 0, parentM, 0, node.localMatrix, 0)
        val rotZ = nodeRotZDeg[node.name]
        if (rotZ != null && abs(rotZ) > 0.01f) {
            Matrix.rotateM(worldM, 0, rotZ, 0f, 0f, 1f)
        }

        if (node.meshIndex in gpuMeshes.indices) {
            System.arraycopy(worldM, 0, tempWorldM, 0, 16)
            Matrix.multiplyMM(tempMvpM, 0, vpMatrix, 0, tempWorldM, 0)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, tempMvpM, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, tempWorldM, 0)
            GLES30.glUniform1f(uEmissive, emissiveBoost)

            for (p in gpuMeshes[node.meshIndex]) {
                val mat = p.material
                val texId = if (mat != null && mat.baseColorImageIndex in imageTexIds.indices) {
                    imageTexIds[mat.baseColorImageIndex]
                } else 0
                val isLacquer = mat != null && mat.name.contains("lacquer", ignoreCase = true)
                if (texId != 0) {
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                    GLES30.glUniform1i(uUseTex, 1)
                    GLES30.glUniform3f(uColor, mat!!.baseR, mat.baseG, mat.baseB)
                    val shine = ((1f - mat.roughness).coerceIn(0.08f, 0.96f) * 86f)
                    GLES30.glUniform1f(uSpec, (0.22f + mat.metallic * 0.55f + (1f - mat.roughness) * 0.35f).coerceIn(0.1f, 0.92f))
                    GLES30.glUniform1f(uShininess, shine)
                } else {
                    GLES30.glUniform1i(uUseTex, 0)
                    if (isLacquer && lacquerTint != null) {
                        GLES30.glUniform3f(uColor, lacquerTint[0], lacquerTint[1], lacquerTint[2])
                        GLES30.glUniform1f(uSpec, lacquerSpec)
                        GLES30.glUniform1f(uShininess, lacquerShine)
                    } else if (!isLacquer && bodyTint != null) {
                        GLES30.glUniform3f(uColor, bodyTint[0], bodyTint[1], bodyTint[2])
                        GLES30.glUniform1f(uSpec, bodySpec)
                        GLES30.glUniform1f(uShininess, bodyShine)
                    } else if (mat != null) {
                        GLES30.glUniform3f(uColor, mat.baseR, mat.baseG, mat.baseB)
                        GLES30.glUniform1f(uSpec, (0.35f + mat.metallic * 0.5f).coerceIn(0.15f, 0.9f))
                        GLES30.glUniform1f(uShininess, ((1f - mat.roughness).coerceIn(0.1f, 0.95f) * 88f))
                    } else {
                        GLES30.glUniform3f(uColor, 0.65f, 0.65f, 0.68f)
                        GLES30.glUniform1f(uSpec, 0.3f)
                        GLES30.glUniform1f(uShininess, 32f)
                    }
                }

                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vbo)
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 32, 12)
                GLES30.glEnableVertexAttribArray(2)
                GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 32, 24)
                if (p.indexCount > 0 && p.indexType != 0) {
                    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.ibo)
                    GLES30.glDrawElements(GLES30.GL_TRIANGLES, p.indexCount, p.indexType, 0)
                } else {
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, p.vertexCount)
                }
            }
            GLES30.glDisableVertexAttribArray(2)
        }

        for (c in node.children) {
            drawNodeRecursive(
                c, worldM, vpMatrix,
                uMvp, uModel, uColor, uSpec, uShininess, uUseTex, uEmissive,
                lacquerTint, lacquerSpec, lacquerShine,
                bodyTint, bodySpec, bodyShine,
                skipNodes, nodeRotZDeg, emissiveBoost
            )
        }
    }
}
