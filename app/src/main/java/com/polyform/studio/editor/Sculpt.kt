package com.polyform.studio.editor

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.MeshOps
import kotlin.math.sqrt

enum class BrushType(val label: String) {
    DRAW("Draw"), CLAY("Clay"), SMOOTH("Smooth"), GRAB("Grab"), PINCH("Pinch"), INFLATE("Inflate"), FLATTEN("Flatten"), CREASE("Crease"),
}

data class BrushSettings(
    val type: BrushType = BrushType.DRAW,
    val radius: Float = 0.25f,   // world units
    val strength: Float = 0.5f,  // 0..1
    val invert: Boolean = false,
    val symmetryX: Boolean = true,
)

/** One sculpt stroke on a welded mesh (mesh-local coordinates). */
class SculptStroke(val mesh: Mesh, private val settings: BrushSettings, private val radius: Float) {
    private val neighbors by lazy { MeshOps.neighbors(mesh) }
    private var grab: List<Pair<IntArray, FloatArray>>? = null

    private fun falloff(d2: Float, r2: Float): Float { val x = 1f - d2 / r2; return if (x <= 0f) 0f else x * x }

    private fun gather(center: Vec3, r: Float): Pair<IntArray, FloatArray> {
        val r2 = r * r; val p = mesh.positions
        val idx = ArrayList<Int>(); val w = ArrayList<Float>()
        for (i in 0 until mesh.vertexCount) {
            val dx = p[i * 3] - center.x; val dy = p[i * 3 + 1] - center.y; val dz = p[i * 3 + 2] - center.z
            val d2 = dx * dx + dy * dy + dz * dz
            if (d2 < r2) {
                val f = falloff(d2, r2)
                idx.add(i); w.add(if (settings.type == BrushType.CREASE) f * f else f)
            }
        }
        return idx.toIntArray() to w.toFloatArray()
    }

    private fun centers(c: Vec3): List<Pair<Vec3, Float>> =
        if (settings.symmetryX && kotlin.math.abs(c.x) > radius * 0.05f) listOf(c to 1f, Vec3(-c.x, c.y, c.z) to -1f) else listOf(c to 1f)

    /** Start a grab at [center]; affected vertices are fixed for the whole stroke. */
    fun beginGrab(center: Vec3) { grab = centers(center).map { (c, _) -> gather(c, radius) } }

    fun grabMove(delta: Vec3) {
        val g = grab ?: return
        g.forEachIndexed { k, (idx, w) ->
            val d = if (k == 1) Vec3(-delta.x, delta.y, delta.z) else delta
            for (j in idx.indices) {
                val i = idx[j]; val s = w[j]
                mesh.positions[i * 3] += d.x * s; mesh.positions[i * 3 + 1] += d.y * s; mesh.positions[i * 3 + 2] += d.z * s
            }
        }
        finish()
    }

    fun dab(center: Vec3) {
        val sign = if (settings.invert) -1f else 1f
        val amount = settings.strength * radius * 0.12f
        for ((c, _) in centers(center)) {
            val (idx, w) = gather(c, radius)
            if (idx.isEmpty()) continue
            // Area normal and centroid of the affected region.
            var nx = 0f; var ny = 0f; var nz = 0f; var cx = 0f; var cy = 0f; var cz = 0f; var tw = 0f
            for (j in idx.indices) {
                val i = idx[j]; val s = w[j]
                nx += mesh.normals[i * 3] * s; ny += mesh.normals[i * 3 + 1] * s; nz += mesh.normals[i * 3 + 2] * s
                cx += mesh.positions[i * 3] * s; cy += mesh.positions[i * 3 + 1] * s; cz += mesh.positions[i * 3 + 2] * s; tw += s
            }
            val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f); nx /= nl; ny /= nl; nz /= nl
            cx /= tw; cy /= tw; cz /= tw
            val src = if (settings.type == BrushType.SMOOTH) mesh.positions.copyOf() else mesh.positions
            for (j in idx.indices) {
                val i = idx[j]; val s = w[j]
                val px = mesh.positions[i * 3]; val py = mesh.positions[i * 3 + 1]; val pz = mesh.positions[i * 3 + 2]
                when (settings.type) {
                    BrushType.DRAW, BrushType.CREASE -> {
                        val a = amount * s * sign
                        mesh.positions[i * 3] += nx * a; mesh.positions[i * 3 + 1] += ny * a; mesh.positions[i * 3 + 2] += nz * a
                        if (settings.type == BrushType.CREASE) pinch(i, c, nx, ny, nz, s * settings.strength * 0.15f)
                    }
                    BrushType.CLAY -> {
                        // Raise toward a plane slightly above the region, filling cavities first.
                        val planeOffset = radius * 0.15f * sign
                        val d = (px - cx) * nx + (py - cy) * ny + (pz - cz) * nz - planeOffset
                        if (d * sign < 0f) {
                            val a = -d * s * settings.strength * 0.5f
                            mesh.positions[i * 3] += nx * a; mesh.positions[i * 3 + 1] += ny * a; mesh.positions[i * 3 + 2] += nz * a
                        }
                    }
                    BrushType.INFLATE -> {
                        val a = amount * s * sign
                        mesh.positions[i * 3] += mesh.normals[i * 3] * a; mesh.positions[i * 3 + 1] += mesh.normals[i * 3 + 1] * a; mesh.positions[i * 3 + 2] += mesh.normals[i * 3 + 2] * a
                    }
                    BrushType.SMOOTH -> {
                        val nb = neighbors[i]; if (nb.isEmpty()) continue
                        var ax = 0f; var ay = 0f; var az = 0f
                        for (k in nb) { ax += src[k * 3]; ay += src[k * 3 + 1]; az += src[k * 3 + 2] }
                        val inv = 1f / nb.size; val f = (s * settings.strength).coerceAtMost(1f)
                        mesh.positions[i * 3] = px + (ax * inv - px) * f; mesh.positions[i * 3 + 1] = py + (ay * inv - py) * f; mesh.positions[i * 3 + 2] = pz + (az * inv - pz) * f
                    }
                    BrushType.PINCH -> pinch(i, c, nx, ny, nz, s * settings.strength * 0.3f * sign)
                    BrushType.FLATTEN -> {
                        val d = (px - cx) * nx + (py - cy) * ny + (pz - cz) * nz
                        val a = -d * s * settings.strength * 0.4f
                        mesh.positions[i * 3] += nx * a; mesh.positions[i * 3 + 1] += ny * a; mesh.positions[i * 3 + 2] += nz * a
                    }
                    BrushType.GRAB -> Unit
                }
            }
        }
        finish()
    }

    private fun pinch(i: Int, c: Vec3, nx: Float, ny: Float, nz: Float, f: Float) {
        var dx = c.x - mesh.positions[i * 3]; var dy = c.y - mesh.positions[i * 3 + 1]; var dz = c.z - mesh.positions[i * 3 + 2]
        val dn = dx * nx + dy * ny + dz * nz
        dx -= nx * dn; dy -= ny * dn; dz -= nz * dn
        mesh.positions[i * 3] += dx * f; mesh.positions[i * 3 + 1] += dy * f; mesh.positions[i * 3 + 2] += dz * f
    }

    private fun finish() { MeshOps.recomputeNormals(mesh); mesh.touch() }
}
