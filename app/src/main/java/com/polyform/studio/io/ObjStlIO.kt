package com.polyform.studio.io

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.MeshOps
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/** Wavefront OBJ (+ inline MTL comments) and binary STL. Both bake world transforms. */
object ObjExporter {
    fun export(scene: ExportScene, out: OutputStream) {
        val w = OutputStreamWriter(out, Charsets.UTF_8).buffered()
        w.write("# Exported by Polyform 3D Studio\n")
        var base = 1
        for (n in scene.nodes) {
            val m0 = n.mesh ?: continue
            val m = MeshOps.transformed(m0, n.world)
            w.write("o ${n.name.replace(' ', '_')}\n")
            for (i in 0 until m.vertexCount) w.write(String.format(Locale.US, "v %.6f %.6f %.6f\n", m.positions[i * 3], m.positions[i * 3 + 1], m.positions[i * 3 + 2]))
            val hasUv = m.uvs.size == m.vertexCount * 2
            if (hasUv) for (i in 0 until m.vertexCount) w.write(String.format(Locale.US, "vt %.6f %.6f\n", m.uvs[i * 2], 1f - m.uvs[i * 2 + 1]))
            for (i in 0 until m.vertexCount) w.write(String.format(Locale.US, "vn %.6f %.6f %.6f\n", m.normals[i * 3], m.normals[i * 3 + 1], m.normals[i * 3 + 2]))
            for (t in 0 until m.triangleCount) {
                val a = m.indices[t * 3] + base; val b = m.indices[t * 3 + 1] + base; val c = m.indices[t * 3 + 2] + base
                if (hasUv) w.write("f $a/$a/$a $b/$b/$b $c/$c/$c\n") else w.write("f $a//$a $b//$b $c//$c\n")
            }
            base += m.vertexCount
        }
        w.flush()
    }
}

object StlExporter {
    fun export(scene: ExportScene, out: OutputStream) {
        val meshes = scene.nodes.mapNotNull { n -> n.mesh?.let { MeshOps.transformed(it, n.world) } }
        val triCount = meshes.sumOf { it.triangleCount }
        val bb = ByteBuffer.allocate(84 + triCount * 50).order(ByteOrder.LITTLE_ENDIAN)
        val header = "Polyform 3D Studio STL".toByteArray().copyOf(80)
        bb.put(header); bb.putInt(triCount)
        for (m in meshes) for (t in 0 until m.triangleCount) {
            val a = m.pos(m.indices[t * 3]); val b = m.pos(m.indices[t * 3 + 1]); val c = m.pos(m.indices[t * 3 + 2])
            val n = ((b - a) cross (c - a)).normalized()
            for (v in listOf(n, a, b, c)) { bb.putFloat(v.x); bb.putFloat(v.y); bb.putFloat(v.z) }
            bb.putShort(0)
        }
        out.write(bb.array()); out.flush()
    }
}

object ObjImporter {
    fun import(input: InputStream): Mesh {
        val vs = ArrayList<Vec3>(); val vts = ArrayList<Pair<Float, Float>>(); val vns = ArrayList<Vec3>()
        val pos = ArrayList<Float>(); val nor = ArrayList<Float>(); val uv = ArrayList<Float>(); val idx = ArrayList<Int>()
        val cache = HashMap<String, Int>()
        var hasNormals = true
        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line[0] == '#') return@forEachLine
            val parts = line.split(Regex("\\s+"))
            when (parts[0]) {
                "v" -> vs += Vec3(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat())
                "vt" -> vts += parts[1].toFloat() to (1f - parts.getOrElse(2) { "0" }.toFloat())
                "vn" -> vns += Vec3(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat())
                "f" -> {
                    val corner = parts.drop(1).map { tok ->
                        cache.getOrPut(tok) {
                            val s = tok.split('/')
                            fun res(str: String?, size: Int) = str?.takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 0) size + it else it - 1 }
                            val vi = res(s[0], vs.size)!!
                            val ti = res(s.getOrNull(1), vts.size)
                            val ni = res(s.getOrNull(2), vns.size)
                            val p = vs[vi]; pos.add(p.x); pos.add(p.y); pos.add(p.z)
                            val t = ti?.let { vts.getOrNull(it) } ?: (0f to 0f); uv.add(t.first); uv.add(t.second)
                            val n = ni?.let { vns.getOrNull(it) }
                            if (n == null) hasNormals = false
                            val nn = n ?: Vec3(0f, 1f, 0f); nor.add(nn.x); nor.add(nn.y); nor.add(nn.z)
                            pos.size / 3 - 1
                        }
                    }
                    for (k in 1 until corner.size - 1) { idx.add(corner[0]); idx.add(corner[k]); idx.add(corner[k + 1]) }
                }
            }
        }
        require(idx.isNotEmpty()) { "OBJ contains no faces" }
        val m = Mesh(pos.toFloatArray(), nor.toFloatArray(), uv.toFloatArray(), idx.toIntArray())
        if (!hasNormals) MeshOps.recomputeNormals(m)
        return m
    }
}

object StlImporter {
    fun import(input: InputStream): Mesh {
        val bytes = input.readBytes()
        val isAscii = bytes.size > 5 && String(bytes, 0, 5) == "solid" &&
            String(bytes, 0, minOf(bytes.size, 512)).contains("facet")
        val tris = ArrayList<Vec3>()
        if (isAscii) {
            String(bytes).lineSequence().map { it.trim() }.filter { it.startsWith("vertex") }.forEach {
                val p = it.split(Regex("\\s+")); tris += Vec3(p[1].toFloat(), p[2].toFloat(), p[3].toFloat())
            }
        } else {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            bb.position(80); val n = bb.int
            require(84 + n.toLong() * 50 <= bytes.size) { "Truncated STL" }
            repeat(n) {
                bb.position(bb.position() + 12)
                repeat(3) { tris += Vec3(bb.float, bb.float, bb.float) }
                bb.short
            }
        }
        require(tris.isNotEmpty()) { "STL contains no triangles" }
        val pos = FloatArray(tris.size * 3); tris.forEachIndexed { i, v -> pos[i * 3] = v.x; pos[i * 3 + 1] = v.y; pos[i * 3 + 2] = v.z }
        val m = Mesh(pos, FloatArray(pos.size), FloatArray(tris.size * 2), IntArray(tris.size) { it })
        return MeshOps.weld(m)
    }
}
