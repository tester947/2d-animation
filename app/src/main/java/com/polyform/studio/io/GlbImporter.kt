package com.polyform.studio.io

import com.polyform.studio.core.math.Mat4
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.MeshOps
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

class ImportedPart(
    val name: String,
    val mesh: Mesh,
    val baseColor: Int,
    val metallic: Float,
    val roughness: Float,
    val texture: ByteArray?,
)

/** Reads binary glTF 2.0 (.glb). Node transforms are baked into each part's vertices. */
object GlbImporter {
    fun import(input: InputStream): List<ImportedPart> {
        val bytes = input.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size >= 20 && bb.getInt(0) == 0x46546C67) { "Not a GLB file" }
        var off = 12
        var json: JsonObject? = null; var bin: ByteBuffer? = null
        while (off + 8 <= bytes.size) {
            val len = bb.getInt(off); val type = bb.getInt(off + 4)
            if (type == 0x4E4F534A) json = Json.parseToJsonElement(String(bytes, off + 8, len, Charsets.UTF_8)).jsonObject
            else if (type == 0x004E4942) bin = ByteBuffer.wrap(bytes, off + 8, len).slice().order(ByteOrder.LITTLE_ENDIAN)
            off += 8 + len
        }
        val g = json ?: error("GLB has no JSON chunk")
        val buf = bin ?: error("GLB has no binary chunk (external .bin files are not supported)")

        val accessors = g["accessors"]?.jsonArray ?: JsonArray(emptyList())
        val views = g["bufferViews"]?.jsonArray ?: JsonArray(emptyList())
        val meshes = g["meshes"]?.jsonArray ?: JsonArray(emptyList())
        val nodes = g["nodes"]?.jsonArray ?: JsonArray(emptyList())
        val materials = g["materials"]?.jsonArray
        val textures = g["textures"]?.jsonArray
        val images = g["images"]?.jsonArray

        fun comps(type: String) = when (type) { "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4; else -> 16 }
        fun readFloats(ai: Int): FloatArray {
            val a = accessors[ai].jsonObject
            val count = a["count"]!!.jsonPrimitive.int; val c = comps(a["type"]!!.jsonPrimitive.content)
            val ct = a["componentType"]!!.jsonPrimitive.int
            val normalized = a["normalized"]?.jsonPrimitive?.contentOrNull == "true"
            val out = FloatArray(count * c)
            val vi = a["bufferView"]?.jsonPrimitive?.int ?: return out
            val v = views[vi].jsonObject
            val base = (v["byteOffset"]?.jsonPrimitive?.int ?: 0) + (a["byteOffset"]?.jsonPrimitive?.int ?: 0)
            val csize = when (ct) { 5126, 5125 -> 4; 5123, 5122 -> 2; else -> 1 }
            val stride = v["byteStride"]?.jsonPrimitive?.int ?: (csize * c)
            for (i in 0 until count) for (k in 0 until c) {
                val p = base + i * stride + k * csize
                out[i * c + k] = when (ct) {
                    5126 -> buf.getFloat(p)
                    5123 -> (buf.getShort(p).toInt() and 0xFFFF).let { if (normalized) it / 65535f else it.toFloat() }
                    5122 -> buf.getShort(p).toFloat().let { if (normalized) maxOf(it / 32767f, -1f) else it }
                    5121 -> (buf.get(p).toInt() and 0xFF).let { if (normalized) it / 255f else it.toFloat() }
                    5120 -> buf.get(p).toFloat().let { if (normalized) maxOf(it / 127f, -1f) else it }
                    else -> buf.getInt(p).toFloat()
                }
            }
            return out
        }
        fun readIndices(ai: Int): IntArray {
            val a = accessors[ai].jsonObject
            val count = a["count"]!!.jsonPrimitive.int; val ct = a["componentType"]!!.jsonPrimitive.int
            val v = views[a["bufferView"]!!.jsonPrimitive.int].jsonObject
            val base = (v["byteOffset"]?.jsonPrimitive?.int ?: 0) + (a["byteOffset"]?.jsonPrimitive?.int ?: 0)
            return IntArray(count) { i ->
                when (ct) {
                    5125 -> buf.getInt(base + i * 4)
                    5123 -> buf.getShort(base + i * 2).toInt() and 0xFFFF
                    else -> buf.get(base + i).toInt() and 0xFF
                }
            }
        }
        fun linearToSrgb(v: Float) = ((if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f) * 255f + 0.5f).toInt().coerceIn(0, 255)
        fun imageBytes(texIndex: Int): ByteArray? {
            val src = textures?.getOrNull(texIndex)?.jsonObject?.get("source")?.jsonPrimitive?.int ?: return null
            val img = images?.getOrNull(src)?.jsonObject ?: return null
            val vi = img["bufferView"]?.jsonPrimitive?.int ?: return null
            val v = views[vi].jsonObject
            val o = v["byteOffset"]?.jsonPrimitive?.int ?: 0; val l = v["byteLength"]!!.jsonPrimitive.int
            return ByteArray(l).also { arr -> for (i in 0 until l) arr[i] = buf.get(o + i) }
        }

        fun nodeMatrix(n: JsonObject): FloatArray {
            n["matrix"]?.jsonArray?.let { arr -> return FloatArray(16) { arr[it].jsonPrimitive.float } }
            val t = n["translation"]?.jsonArray?.map { it.jsonPrimitive.float } ?: listOf(0f, 0f, 0f)
            val r = n["rotation"]?.jsonArray?.map { it.jsonPrimitive.float } ?: listOf(0f, 0f, 0f, 1f)
            val s = n["scale"]?.jsonArray?.map { it.jsonPrimitive.float } ?: listOf(1f, 1f, 1f)
            val (x, y, z, w) = r
            val rm = Mat4.identity()
            rm[0] = 1 - 2 * (y * y + z * z); rm[1] = 2 * (x * y + z * w); rm[2] = 2 * (x * z - y * w)
            rm[4] = 2 * (x * y - z * w); rm[5] = 1 - 2 * (x * x + z * z); rm[6] = 2 * (y * z + x * w)
            rm[8] = 2 * (x * z + y * w); rm[9] = 2 * (y * z - x * w); rm[10] = 1 - 2 * (x * x + y * y)
            val tm = Mat4.identity().also { it[12] = t[0]; it[13] = t[1]; it[14] = t[2] }
            val sm = Mat4.identity().also { it[0] = s[0]; it[5] = s[1]; it[10] = s[2] }
            return Mat4.mul(tm, Mat4.mul(rm, sm))
        }

        val parts = mutableListOf<ImportedPart>()
        fun visit(ni: Int, parent: FloatArray, depth: Int) {
            if (depth > 64) return
            val n = nodes[ni].jsonObject
            val world = Mat4.mul(parent, nodeMatrix(n))
            n["mesh"]?.jsonPrimitive?.int?.let { mi ->
                val mesh = meshes[mi].jsonObject
                val meshName = mesh["name"]?.jsonPrimitive?.contentOrNull ?: n["name"]?.jsonPrimitive?.contentOrNull ?: "Imported"
                mesh["primitives"]?.jsonArray?.forEachIndexed { pi, pe ->
                    val p = pe.jsonObject
                    val mode = p["mode"]?.jsonPrimitive?.int ?: 4
                    if (mode != 4) return@forEachIndexed
                    val attrs = p["attributes"]!!.jsonObject
                    val pos = readFloats(attrs["POSITION"]!!.jsonPrimitive.int)
                    val vc = pos.size / 3
                    val nor = attrs["NORMAL"]?.jsonPrimitive?.int?.let { readFloats(it) }
                    val uv = attrs["TEXCOORD_0"]?.jsonPrimitive?.int?.let { readFloats(it) } ?: FloatArray(vc * 2)
                    val idx = p["indices"]?.jsonPrimitive?.int?.let { readIndices(it) } ?: IntArray(vc) { it }
                    var m = Mesh(pos, nor ?: FloatArray(pos.size), uv, idx)
                    if (nor == null) MeshOps.recomputeNormals(m)
                    m = MeshOps.transformed(m, world)
                    var color = 0xFFCCCCCC.toInt(); var metal = 0f; var rough = 0.5f; var tex: ByteArray? = null
                    p["material"]?.jsonPrimitive?.int?.let { mati ->
                        val mat = materials?.getOrNull(mati)?.jsonObject
                        val pbr = mat?.get("pbrMetallicRoughness")?.jsonObject
                        pbr?.get("baseColorFactor")?.jsonArray?.let { f ->
                            color = ((f[3].jsonPrimitive.float * 255).toInt().coerceIn(0, 255) shl 24) or
                                (linearToSrgb(f[0].jsonPrimitive.float) shl 16) or (linearToSrgb(f[1].jsonPrimitive.float) shl 8) or linearToSrgb(f[2].jsonPrimitive.float)
                        }
                        metal = pbr?.get("metallicFactor")?.jsonPrimitive?.float ?: 1f
                        rough = pbr?.get("roughnessFactor")?.jsonPrimitive?.float ?: 1f
                        tex = pbr?.get("baseColorTexture")?.jsonObject?.get("index")?.jsonPrimitive?.int?.let { imageBytes(it) }
                    }
                    parts += ImportedPart(if (pi == 0) meshName else "$meshName.$pi", m, color, metal, rough, tex)
                }
            }
            n["children"]?.jsonArray?.forEach { visit(it.jsonPrimitive.int, world, depth + 1) }
        }
        val sceneIdx = g["scene"]?.jsonPrimitive?.int ?: 0
        val roots = g["scenes"]?.jsonArray?.getOrNull(sceneIdx)?.jsonObject?.get("nodes")?.jsonArray?.map { it.jsonPrimitive.int }
            ?: nodes.indices.toList()
        roots.forEach { visit(it, Mat4.identity(), 0) }
        require(parts.isNotEmpty()) { "GLB contains no triangle meshes" }
        return parts
    }
}
