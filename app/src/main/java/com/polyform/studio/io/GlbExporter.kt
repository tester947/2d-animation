package com.polyform.studio.io

import com.polyform.studio.core.scene.SceneMath
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/** Writes binary glTF 2.0 (.glb) with PBR materials, embedded textures, hierarchy and keyframe animation. */
object GlbExporter {
    private class Bin {
        val data = ByteArrayOutputStream()
        val views = mutableListOf<JsonObject>()
        val accessors = mutableListOf<JsonObject>()

        private fun align() { while (data.size() % 4 != 0) data.write(0) }

        fun view(bytes: ByteArray, target: Int?): Int {
            align()
            val off = data.size(); data.write(bytes)
            views += buildJsonObject {
                put("buffer", 0); put("byteOffset", off); put("byteLength", bytes.size)
                if (target != null) put("target", target)
            }
            return views.size - 1
        }

        fun floats(arr: FloatArray, type: String, comps: Int, target: Int?, minMax: Boolean): Int {
            val bb = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN); bb.asFloatBuffer().put(arr)
            val v = view(bb.array(), target)
            accessors += buildJsonObject {
                put("bufferView", v); put("componentType", 5126); put("count", arr.size / comps); put("type", type)
                if (minMax) {
                    val mn = FloatArray(comps) { Float.MAX_VALUE }; val mx = FloatArray(comps) { -Float.MAX_VALUE }
                    for (i in arr.indices) { val c = i % comps; if (arr[i] < mn[c]) mn[c] = arr[i]; if (arr[i] > mx[c]) mx[c] = arr[i] }
                    put("min", JsonArray(mn.map { JsonPrimitive(it) })); put("max", JsonArray(mx.map { JsonPrimitive(it) }))
                }
            }
            return accessors.size - 1
        }

        fun ints(arr: IntArray): Int {
            val bb = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN); bb.asIntBuffer().put(arr)
            val v = view(bb.array(), 34963)
            accessors += buildJsonObject { put("bufferView", v); put("componentType", 5125); put("count", arr.size); put("type", "SCALAR") }
            return accessors.size - 1
        }
    }

    private fun srgbToLinear(c: Int) = (c / 255f).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) }

    fun export(scene: ExportScene, out: OutputStream) {
        val bin = Bin()
        val meshes = mutableListOf<JsonObject>(); val materials = mutableListOf<JsonObject>()
        val images = mutableListOf<JsonObject>(); val textures = mutableListOf<JsonObject>()
        val nodes = mutableListOf<JsonObject>()
        val channels = mutableListOf<JsonObject>(); val samplers = mutableListOf<JsonObject>()

        scene.nodes.forEachIndexed { i, n ->
            var meshIndex: Int? = null
            val m = n.mesh
            if (m != null && m.triangleCount > 0) {
                val mat = n.material
                var texIndex: Int? = null
                if (n.texturePng != null) {
                    val v = bin.view(n.texturePng, null)
                    images += buildJsonObject { put("bufferView", v); put("mimeType", "image/png") }
                    textures += buildJsonObject { put("source", images.size - 1); put("sampler", 0) }
                    texIndex = textures.size - 1
                }
                val c = mat.baseColor
                materials += buildJsonObject {
                    put("name", mat.name)
                    putJsonObject("pbrMetallicRoughness") {
                        putJsonArray("baseColorFactor") {
                            add(JsonPrimitive(srgbToLinear((c shr 16) and 0xFF))); add(JsonPrimitive(srgbToLinear((c shr 8) and 0xFF)))
                            add(JsonPrimitive(srgbToLinear(c and 0xFF))); add(JsonPrimitive(((c ushr 24) and 0xFF) / 255f))
                        }
                        put("metallicFactor", mat.metallic); put("roughnessFactor", mat.roughness)
                        if (texIndex != null) putJsonObject("baseColorTexture") { put("index", texIndex) }
                    }
                    if (mat.emission > 0f) {
                        val e = mat.emission.coerceAtMost(1f)
                        putJsonArray("emissiveFactor") {
                            add(JsonPrimitive(srgbToLinear((c shr 16) and 0xFF) * e)); add(JsonPrimitive(srgbToLinear((c shr 8) and 0xFF) * e)); add(JsonPrimitive(srgbToLinear(c and 0xFF) * e))
                        }
                    }
                    put("doubleSided", true)
                }
                val uvs = if (m.uvs.size == m.vertexCount * 2) m.uvs.copyOf() else FloatArray(m.vertexCount * 2)
                if (mat.uvScale != 1f) for (k in uvs.indices) uvs[k] *= mat.uvScale
                val pos = bin.floats(m.positions, "VEC3", 3, 34962, true)
                val nor = bin.floats(m.normals, "VEC3", 3, 34962, false)
                val uv = bin.floats(uvs, "VEC2", 2, 34962, false)
                val idx = bin.ints(m.indices)
                meshes += buildJsonObject {
                    put("name", n.name)
                    putJsonArray("primitives") {
                        add(buildJsonObject {
                            putJsonObject("attributes") { put("POSITION", pos); put("NORMAL", nor); put("TEXCOORD_0", uv) }
                            put("indices", idx); put("material", materials.size - 1); put("mode", 4)
                        })
                    }
                }
                meshIndex = meshes.size - 1
            }
            val children = scene.nodes.indices.filter { scene.nodes[it].parent == i }
            val q = SceneMath.quaternion(n.local.rotation)
            nodes += buildJsonObject {
                put("name", n.name)
                if (meshIndex != null) put("mesh", meshIndex)
                put("translation", vec(n.local.position.x, n.local.position.y, n.local.position.z))
                put("rotation", vec(q[0], q[1], q[2], q[3]))
                put("scale", vec(n.local.scale.x, n.local.scale.y, n.local.scale.z))
                if (children.isNotEmpty()) put("children", JsonArray(children.map { JsonPrimitive(it) }))
            }

            if (n.keyframes.size >= 2) {
                val times = FloatArray(n.keyframes.size) { n.keyframes[it].frame / scene.fps.toFloat() }
                val input = bin.floats(times, "SCALAR", 1, null, true)
                val t = FloatArray(times.size * 3); val r = FloatArray(times.size * 4); val s = FloatArray(times.size * 3)
                n.keyframes.forEachIndexed { k, kf ->
                    t[k * 3] = kf.transform.position.x; t[k * 3 + 1] = kf.transform.position.y; t[k * 3 + 2] = kf.transform.position.z
                    val kq = SceneMath.quaternion(kf.transform.rotation); for (j in 0 until 4) r[k * 4 + j] = kq[j]
                    s[k * 3] = kf.transform.scale.x; s[k * 3 + 1] = kf.transform.scale.y; s[k * 3 + 2] = kf.transform.scale.z
                }
                for ((path, acc) in listOf(
                    "translation" to bin.floats(t, "VEC3", 3, null, false),
                    "rotation" to bin.floats(r, "VEC4", 4, null, false),
                    "scale" to bin.floats(s, "VEC3", 3, null, false),
                )) {
                    samplers += buildJsonObject { put("input", input); put("output", acc); put("interpolation", "LINEAR") }
                    channels += buildJsonObject {
                        put("sampler", samplers.size - 1)
                        putJsonObject("target") { put("node", i); put("path", path) }
                    }
                }
            }
        }

        while (bin.data.size() % 4 != 0) bin.data.write(0)
        val roots = scene.nodes.indices.filter { scene.nodes[it].parent == -1 }
        val gltf = buildJsonObject {
            putJsonObject("asset") { put("version", "2.0"); put("generator", "Polyform 3D Studio") }
            put("scene", 0)
            putJsonArray("scenes") { add(buildJsonObject { put("name", "Scene"); put("nodes", JsonArray(roots.map { JsonPrimitive(it) })) }) }
            put("nodes", JsonArray(nodes))
            if (meshes.isNotEmpty()) put("meshes", JsonArray(meshes))
            if (materials.isNotEmpty()) put("materials", JsonArray(materials))
            if (images.isNotEmpty()) {
                put("images", JsonArray(images)); put("textures", JsonArray(textures))
                putJsonArray("samplers") { add(buildJsonObject { put("magFilter", 9729); put("minFilter", 9987); put("wrapS", 10497); put("wrapT", 10497) }) }
            }
            if (channels.isNotEmpty()) putJsonArray("animations") {
                add(buildJsonObject { put("name", "Animation"); put("channels", JsonArray(channels)); put("samplers", JsonArray(samplers)) })
            }
            if (bin.accessors.isNotEmpty()) {
                put("accessors", JsonArray(bin.accessors)); put("bufferViews", JsonArray(bin.views))
                putJsonArray("buffers") { add(buildJsonObject { put("byteLength", bin.data.size()) }) }
            }
        }
        var jsonBytes = gltf.toString().toByteArray(Charsets.UTF_8)
        val pad = (4 - jsonBytes.size % 4) % 4
        if (pad > 0) jsonBytes = jsonBytes + ByteArray(pad) { 0x20 }
        val binBytes = bin.data.toByteArray()
        val hasBin = binBytes.isNotEmpty()
        val total = 12 + 8 + jsonBytes.size + if (hasBin) 8 + binBytes.size else 0
        val header = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(0x46546C67); header.putInt(2); header.putInt(total)
        header.putInt(jsonBytes.size); header.putInt(0x4E4F534A)
        out.write(header.array()); out.write(jsonBytes)
        if (hasBin) {
            val bh = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN); bh.putInt(binBytes.size); bh.putInt(0x004E4942)
            out.write(bh.array()); out.write(binBytes)
        }
        out.flush()
    }

    private fun vec(vararg v: Float): JsonElement = buildJsonArray { v.forEach { add(JsonPrimitive(it)) } }
}
