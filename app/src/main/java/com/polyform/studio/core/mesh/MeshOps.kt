package com.polyform.studio.core.mesh

import com.polyform.studio.core.math.Mat4
import com.polyform.studio.core.math.Ray
import com.polyform.studio.core.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

data class Hit(val t: Float, val triangle: Int, val point: Vec3)

enum class UvProjection(val label: String) { BOX("Box"), PLANAR("Planar (top)"), CYLINDRICAL("Cylindrical"), SPHERICAL("Spherical") }

object MeshOps {

    /** Möller–Trumbore ray/mesh intersection in mesh-local space. */
    fun raycast(mesh: Mesh, ray: Ray): Hit? {
        val p = mesh.positions; val idx = mesh.indices
        var best: Hit? = null
        val ox = ray.origin.x; val oy = ray.origin.y; val oz = ray.origin.z
        val dx = ray.dir.x; val dy = ray.dir.y; val dz = ray.dir.z
        for (t in 0 until idx.size / 3) {
            val a = idx[t * 3] * 3; val b = idx[t * 3 + 1] * 3; val c = idx[t * 3 + 2] * 3
            val e1x = p[b] - p[a]; val e1y = p[b + 1] - p[a + 1]; val e1z = p[b + 2] - p[a + 2]
            val e2x = p[c] - p[a]; val e2y = p[c + 1] - p[a + 1]; val e2z = p[c + 2] - p[a + 2]
            val hx = dy * e2z - dz * e2y; val hy = dz * e2x - dx * e2z; val hz = dx * e2y - dy * e2x
            val det = e1x * hx + e1y * hy + e1z * hz
            if (abs(det) < 1e-9f) continue
            val inv = 1f / det
            val sx = ox - p[a]; val sy = oy - p[a + 1]; val sz = oz - p[a + 2]
            val u = inv * (sx * hx + sy * hy + sz * hz)
            if (u < 0f || u > 1f) continue
            val qx = sy * e1z - sz * e1y; val qy = sz * e1x - sx * e1z; val qz = sx * e1y - sy * e1x
            val v = inv * (dx * qx + dy * qy + dz * qz)
            if (v < 0f || u + v > 1f) continue
            val dist = inv * (e2x * qx + e2y * qy + e2z * qz)
            if (dist > 1e-5f && (best == null || dist < best.t)) best = Hit(dist, t, ray.at(dist))
        }
        return best
    }

    fun recomputeNormals(mesh: Mesh) {
        val n = FloatArray(mesh.positions.size)
        val p = mesh.positions; val idx = mesh.indices
        for (t in 0 until idx.size / 3) {
            val a = idx[t * 3]; val b = idx[t * 3 + 1]; val c = idx[t * 3 + 2]
            val e1x = p[b * 3] - p[a * 3]; val e1y = p[b * 3 + 1] - p[a * 3 + 1]; val e1z = p[b * 3 + 2] - p[a * 3 + 2]
            val e2x = p[c * 3] - p[a * 3]; val e2y = p[c * 3 + 1] - p[a * 3 + 1]; val e2z = p[c * 3 + 2] - p[a * 3 + 2]
            val fx = e1y * e2z - e1z * e2y; val fy = e1z * e2x - e1x * e2z; val fz = e1x * e2y - e1y * e2x
            for (v in intArrayOf(a, b, c)) { n[v * 3] += fx; n[v * 3 + 1] += fy; n[v * 3 + 2] += fz }
        }
        for (i in 0 until n.size / 3) {
            val l = sqrt(n[i * 3] * n[i * 3] + n[i * 3 + 1] * n[i * 3 + 1] + n[i * 3 + 2] * n[i * 3 + 2])
            if (l > 1e-12f) { n[i * 3] /= l; n[i * 3 + 1] /= l; n[i * 3 + 2] /= l } else n[i * 3 + 1] = 1f
        }
        mesh.normals = n
    }

    /** Merge vertices that share a position (for sculpting / editing without cracks). */
    fun weld(mesh: Mesh, eps: Float = 1e-5f): Mesh {
        val map = HashMap<Triple<Long, Long, Long>, Int>()
        val remap = IntArray(mesh.vertexCount)
        val pos = ArrayList<Float>(); val uv = ArrayList<Float>()
        val q = 1f / eps
        for (i in 0 until mesh.vertexCount) {
            val key = Triple(Math.round(mesh.positions[i * 3] * q.toDouble()), Math.round(mesh.positions[i * 3 + 1] * q.toDouble()), Math.round(mesh.positions[i * 3 + 2] * q.toDouble()))
            remap[i] = map.getOrPut(key) {
                pos.add(mesh.positions[i * 3]); pos.add(mesh.positions[i * 3 + 1]); pos.add(mesh.positions[i * 3 + 2])
                if (mesh.uvs.size >= (i + 1) * 2) { uv.add(mesh.uvs[i * 2]); uv.add(mesh.uvs[i * 2 + 1]) } else { uv.add(0f); uv.add(0f) }
                pos.size / 3 - 1
            }
        }
        val idx = ArrayList<Int>(mesh.indices.size)
        for (t in 0 until mesh.triangleCount) {
            val a = remap[mesh.indices[t * 3]]; val b = remap[mesh.indices[t * 3 + 1]]; val c = remap[mesh.indices[t * 3 + 2]]
            if (a != b && b != c && a != c) { idx.add(a); idx.add(b); idx.add(c) }
        }
        val m = Mesh(pos.toFloatArray(), FloatArray(pos.size), uv.toFloatArray(), idx.toIntArray())
        recomputeNormals(m)
        return m
    }

    /** Midpoint subdivision (each triangle -> 4), keeps shared vertices welded. */
    fun subdivide(mesh: Mesh): Mesh {
        val pos = ArrayList<Float>(mesh.positions.size * 4); mesh.positions.forEach { pos.add(it) }
        val uv = ArrayList<Float>(mesh.uvs.size * 4); mesh.uvs.forEach { uv.add(it) }
        while (uv.size < pos.size / 3 * 2) uv.add(0f)
        val cache = HashMap<Long, Int>()
        fun mid(a: Int, b: Int): Int {
            val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
            return cache.getOrPut(key) {
                for (k in 0 until 3) pos.add((pos[a * 3 + k] + pos[b * 3 + k]) * 0.5f)
                for (k in 0 until 2) uv.add((uv[a * 2 + k] + uv[b * 2 + k]) * 0.5f)
                pos.size / 3 - 1
            }
        }
        val idx = IntArray(mesh.indices.size * 4); var o = 0
        for (t in 0 until mesh.triangleCount) {
            val v0 = mesh.indices[t * 3]; val v1 = mesh.indices[t * 3 + 1]; val v2 = mesh.indices[t * 3 + 2]
            val a = mid(v0, v1); val b = mid(v1, v2); val c = mid(v2, v0)
            for (x in intArrayOf(v0, a, c, v1, b, a, v2, c, b, a, b, c)) idx[o++] = x
        }
        val m = Mesh(pos.toFloatArray(), FloatArray(pos.size), uv.toFloatArray(), idx)
        recomputeNormals(m)
        return m
    }

    /** Vertex adjacency lists (welded mesh expected). */
    fun neighbors(mesh: Mesh): Array<IntArray> {
        val sets = Array(mesh.vertexCount) { HashSet<Int>(8) }
        val idx = mesh.indices
        for (t in 0 until idx.size / 3) {
            val a = idx[t * 3]; val b = idx[t * 3 + 1]; val c = idx[t * 3 + 2]
            sets[a].add(b); sets[a].add(c); sets[b].add(a); sets[b].add(c); sets[c].add(a); sets[c].add(b)
        }
        return Array(sets.size) { sets[it].toIntArray() }
    }

    /** Laplacian smoothing of the whole mesh. */
    fun smooth(mesh: Mesh, iterations: Int = 1, factor: Float = 0.5f) {
        val nb = neighbors(mesh)
        repeat(iterations) {
            val src = mesh.positions.copyOf()
            for (i in 0 until mesh.vertexCount) {
                val n = nb[i]; if (n.isEmpty()) continue
                var ax = 0f; var ay = 0f; var az = 0f
                for (j in n) { ax += src[j * 3]; ay += src[j * 3 + 1]; az += src[j * 3 + 2] }
                val inv = 1f / n.size
                mesh.positions[i * 3] = src[i * 3] + (ax * inv - src[i * 3]) * factor
                mesh.positions[i * 3 + 1] = src[i * 3 + 1] + (ay * inv - src[i * 3 + 1]) * factor
                mesh.positions[i * 3 + 2] = src[i * 3 + 2] + (az * inv - src[i * 3 + 2]) * factor
            }
        }
        recomputeNormals(mesh)
    }

    fun flipNormals(mesh: Mesh) {
        for (t in 0 until mesh.triangleCount) {
            val tmp = mesh.indices[t * 3 + 1]; mesh.indices[t * 3 + 1] = mesh.indices[t * 3 + 2]; mesh.indices[t * 3 + 2] = tmp
        }
        for (i in mesh.normals.indices) mesh.normals[i] = -mesh.normals[i]
    }

    /** Flip triangles whose geometric normal points toward the origin (for star-shaped meshes). */
    fun fixWindingOutward(mesh: Mesh) {
        for (t in 0 until mesh.triangleCount) {
            val a = mesh.pos(mesh.indices[t * 3]); val b = mesh.pos(mesh.indices[t * 3 + 1]); val c = mesh.pos(mesh.indices[t * 3 + 2])
            val n = (b - a) cross (c - a)
            if ((n dot (a + b + c)) < 0f) {
                val tmp = mesh.indices[t * 3 + 1]; mesh.indices[t * 3 + 1] = mesh.indices[t * 3 + 2]; mesh.indices[t * 3 + 2] = tmp
            }
        }
    }

    fun applyUvProjection(mesh: Mesh, proj: UvProjection) {
        val (mn, mx) = mesh.bounds()
        val size = mx - mn
        fun nx(v: Float, lo: Float, s: Float) = if (s < 1e-6f) 0.5f else (v - lo) / s
        val uv = FloatArray(mesh.vertexCount * 2)
        for (i in 0 until mesh.vertexCount) {
            val p = mesh.pos(i); val n = mesh.normal(i)
            val (u, v) = when (proj) {
                UvProjection.PLANAR -> nx(p.x, mn.x, size.x) to nx(p.z, mn.z, size.z)
                UvProjection.CYLINDRICAL -> (0.5f + (atan2(p.z, p.x) / (2 * PI)).toFloat()) to (1f - nx(p.y, mn.y, size.y))
                UvProjection.SPHERICAL -> {
                    val d = p.normalized()
                    (0.5f + (atan2(d.z, d.x) / (2 * PI)).toFloat()) to (0.5f - (kotlin.math.asin(d.y.coerceIn(-1f, 1f)) / PI).toFloat())
                }
                UvProjection.BOX -> {
                    val ax = abs(n.x); val ay = abs(n.y); val az = abs(n.z)
                    when {
                        ax >= ay && ax >= az -> nx(p.z, mn.z, size.z) to 1f - nx(p.y, mn.y, size.y)
                        ay >= az -> nx(p.x, mn.x, size.x) to nx(p.z, mn.z, size.z)
                        else -> nx(p.x, mn.x, size.x) to 1f - nx(p.y, mn.y, size.y)
                    }
                }
            }
            uv[i * 2] = u; uv[i * 2 + 1] = v
        }
        mesh.uvs = uv
    }

    /** Returns a new mesh with [model] baked into positions/normals. */
    fun transformed(mesh: Mesh, model: FloatArray): Mesh {
        val nm = Mat4.normalMatrix(model)
        val pos = FloatArray(mesh.positions.size); val nor = FloatArray(mesh.normals.size)
        for (i in 0 until mesh.vertexCount) {
            val p = Mat4.transformPoint(model, mesh.pos(i))
            pos[i * 3] = p.x; pos[i * 3 + 1] = p.y; pos[i * 3 + 2] = p.z
            val n = mesh.normal(i)
            val tn = Vec3(nm[0] * n.x + nm[3] * n.y + nm[6] * n.z, nm[1] * n.x + nm[4] * n.y + nm[7] * n.z, nm[2] * n.x + nm[5] * n.y + nm[8] * n.z).normalized()
            nor[i * 3] = tn.x; nor[i * 3 + 1] = tn.y; nor[i * 3 + 2] = tn.z
        }
        val idx = mesh.indices.copyOf()
        // Negative scale flips handedness — keep triangles front-facing.
        val det = model[0] * (model[5] * model[10] - model[9] * model[6]) - model[4] * (model[1] * model[10] - model[9] * model[2]) + model[8] * (model[1] * model[6] - model[5] * model[2])
        if (det < 0f) for (t in 0 until idx.size / 3) { val tmp = idx[t * 3 + 1]; idx[t * 3 + 1] = idx[t * 3 + 2]; idx[t * 3 + 2] = tmp }
        return Mesh(pos, nor, mesh.uvs.copyOf(), idx)
    }

    /** Concatenate several meshes into one. */
    fun merge(meshes: List<Mesh>): Mesh {
        val pos = ArrayList<Float>(); val nor = ArrayList<Float>(); val uv = ArrayList<Float>(); val idx = ArrayList<Int>()
        for (m in meshes) {
            val base = pos.size / 3
            m.positions.forEach { pos.add(it) }; m.normals.forEach { nor.add(it) }
            for (i in 0 until m.vertexCount) { uv.add(m.uvs.getOrElse(i * 2) { 0f }); uv.add(m.uvs.getOrElse(i * 2 + 1) { 0f }) }
            m.indices.forEach { idx.add(it + base) }
        }
        return Mesh(pos.toFloatArray(), nor.toFloatArray(), uv.toFloatArray(), idx.toIntArray())
    }
}
