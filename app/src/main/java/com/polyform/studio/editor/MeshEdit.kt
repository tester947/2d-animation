package com.polyform.studio.editor

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.MeshOps

/** Topology edits used by Edit mode. All return a new mesh; the input is untouched. */
object MeshEdit {
    fun verticesOf(mesh: Mesh, tris: Set<Int>): IntArray =
        tris.flatMap { t -> listOf(mesh.indices[t * 3], mesh.indices[t * 3 + 1], mesh.indices[t * 3 + 2]) }.distinct().sorted().toIntArray()

    /**
     * Extrudes the selected triangles along their average normal by [distance].
     * Returns the new mesh, the new (extruded) triangle ids and their vertex ids.
     */
    fun extrude(mesh: Mesh, tris: Set<Int>, distance: Float): Triple<Mesh, Set<Int>, IntArray> {
        if (tris.isEmpty()) return Triple(mesh, tris, IntArray(0))
        val selVerts = verticesOf(mesh, tris)
        val pos = mesh.positions.toMutableList(); val uv = mesh.uvs.toMutableList()
        while (uv.size < mesh.vertexCount * 2) uv.add(0f)
        val map = HashMap<Int, Int>()
        var avgN = Vec3.ZERO
        for (t in tris) {
            val a = mesh.pos(mesh.indices[t * 3]); val b = mesh.pos(mesh.indices[t * 3 + 1]); val c = mesh.pos(mesh.indices[t * 3 + 2])
            avgN = avgN + ((b - a) cross (c - a))
        }
        val n = avgN.normalized()
        for (v in selVerts) {
            val p = mesh.pos(v) + n * distance
            pos.add(p.x); pos.add(p.y); pos.add(p.z); uv.add(mesh.uvs.getOrElse(v * 2) { 0f }); uv.add(mesh.uvs.getOrElse(v * 2 + 1) { 0f })
            map[v] = pos.size / 3 - 1
        }
        // Boundary edges: directed edges of the selection whose reverse is not in the selection.
        val directed = HashSet<Long>()
        fun key(a: Int, b: Int) = (a.toLong() shl 32) or (b.toLong() and 0xFFFFFFFFL)
        for (t in tris) for (k in 0 until 3) directed.add(key(mesh.indices[t * 3 + k], mesh.indices[t * 3 + (k + 1) % 3]))
        val idx = mesh.indices.toMutableList()
        for (t in tris) for (k in 0 until 3) idx[t * 3 + k] = map[mesh.indices[t * 3 + k]]!!
        for (t in tris) for (k in 0 until 3) {
            val a = mesh.indices[t * 3 + k]; val b = mesh.indices[t * 3 + (k + 1) % 3]
            if (key(b, a) !in directed) {
                val a2 = map[a]!!; val b2 = map[b]!!
                idx.add(a); idx.add(b); idx.add(b2)
                idx.add(a); idx.add(b2); idx.add(a2)
            }
        }
        val out = Mesh(pos.toFloatArray(), FloatArray(pos.size), uv.toFloatArray(), idx.toIntArray())
        MeshOps.recomputeNormals(out)
        return Triple(out, tris, selVerts.map { map[it]!! }.toIntArray())
    }

    fun deleteTriangles(mesh: Mesh, tris: Set<Int>): Mesh {
        val idx = ArrayList<Int>()
        for (t in 0 until mesh.triangleCount) if (t !in tris) { idx.add(mesh.indices[t * 3]); idx.add(mesh.indices[t * 3 + 1]); idx.add(mesh.indices[t * 3 + 2]) }
        return compact(mesh, idx.toIntArray())
    }

    fun deleteVertices(mesh: Mesh, verts: Set<Int>): Mesh {
        val idx = ArrayList<Int>()
        for (t in 0 until mesh.triangleCount) {
            val a = mesh.indices[t * 3]; val b = mesh.indices[t * 3 + 1]; val c = mesh.indices[t * 3 + 2]
            if (a !in verts && b !in verts && c !in verts) { idx.add(a); idx.add(b); idx.add(c) }
        }
        return compact(mesh, idx.toIntArray())
    }

    /** Drops unreferenced vertices. */
    fun compact(mesh: Mesh, indices: IntArray): Mesh {
        val remap = IntArray(mesh.vertexCount) { -1 }; var n = 0
        val pos = ArrayList<Float>(); val nor = ArrayList<Float>(); val uv = ArrayList<Float>()
        val out = IntArray(indices.size)
        for ((k, v) in indices.withIndex()) {
            if (remap[v] == -1) {
                remap[v] = n++
                for (j in 0 until 3) { pos.add(mesh.positions[v * 3 + j]); nor.add(mesh.normals.getOrElse(v * 3 + j) { 0f }) }
                uv.add(mesh.uvs.getOrElse(v * 2) { 0f }); uv.add(mesh.uvs.getOrElse(v * 2 + 1) { 0f })
            }
            out[k] = remap[v]
        }
        return Mesh(pos.toFloatArray(), nor.toFloatArray(), uv.toFloatArray(), out)
    }
}
