package com.polyform.studio.core.mesh

import com.polyform.studio.core.math.Vec3

/**
 * Indexed triangle mesh. Arrays are mutable so sculpt/edit tools can modify vertices in place;
 * bump [version] after edits so the renderer re-uploads GPU buffers.
 */
class Mesh(
    var positions: FloatArray,
    var normals: FloatArray,
    var uvs: FloatArray,
    var indices: IntArray,
) {
    @Volatile var version: Int = 0
    /** Bump when [indices] change (topology edits). */
    @Volatile var topology: Int = 0
    val vertexCount get() = positions.size / 3
    val triangleCount get() = indices.size / 3

    fun pos(i: Int) = Vec3(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2])
    fun setPos(i: Int, v: Vec3) { positions[i * 3] = v.x; positions[i * 3 + 1] = v.y; positions[i * 3 + 2] = v.z }
    fun normal(i: Int) = Vec3(normals[i * 3], normals[i * 3 + 1], normals[i * 3 + 2])

    fun copy() = Mesh(positions.copyOf(), normals.copyOf(), uvs.copyOf(), indices.copyOf())
    fun touch() { version++ }
    fun touchTopology() { topology++; version++ }

    fun bounds(): Pair<Vec3, Vec3> {
        if (vertexCount == 0) return Vec3.ZERO to Vec3.ZERO
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until vertexCount) {
            val x = positions[i * 3]; val y = positions[i * 3 + 1]; val z = positions[i * 3 + 2]
            if (x < minX) minX = x; if (y < minY) minY = y; if (z < minZ) minZ = z
            if (x > maxX) maxX = x; if (y > maxY) maxY = y; if (z > maxZ) maxZ = z
        }
        return Vec3(minX, minY, minZ) to Vec3(maxX, maxY, maxZ)
    }

    /** Bounding sphere radius around the local origin. */
    fun radius(): Float {
        var r = 0f
        for (i in 0 until vertexCount) {
            val x = positions[i * 3]; val y = positions[i * 3 + 1]; val z = positions[i * 3 + 2]
            val d = x * x + y * y + z * z
            if (d > r) r = d
        }
        return kotlin.math.sqrt(r)
    }
}

/** Builds meshes vertex by vertex. */
class MeshBuilder {
    private val p = ArrayList<Float>(); private val n = ArrayList<Float>(); private val t = ArrayList<Float>()
    private val idx = ArrayList<Int>()
    val count get() = p.size / 3

    fun vertex(pos: Vec3, normal: Vec3, u: Float, v: Float): Int {
        p.add(pos.x); p.add(pos.y); p.add(pos.z)
        n.add(normal.x); n.add(normal.y); n.add(normal.z)
        t.add(u); t.add(v)
        return count - 1
    }
    fun tri(a: Int, b: Int, c: Int) { idx.add(a); idx.add(b); idx.add(c) }
    fun quad(a: Int, b: Int, c: Int, d: Int) { tri(a, b, c); tri(a, c, d) }
    fun build() = Mesh(p.toFloatArray(), n.toFloatArray(), t.toFloatArray(), idx.toIntArray())
}
