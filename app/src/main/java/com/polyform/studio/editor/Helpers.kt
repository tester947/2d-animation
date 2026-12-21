package com.polyform.studio.editor

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.MeshBuilder
import com.polyform.studio.core.mesh.MeshOps
import com.polyform.studio.core.mesh.Primitives

/** Small meshes drawn for non-geometry objects (lights, cameras, groups). */
object Helpers {
    val light: Mesh by lazy { Primitives.icosphere(1, 0.12f) }
    val group: Mesh by lazy { Primitives.icosphere(0, 0.1f) }
    val camera: Mesh by lazy {
        // Small frustum pointing down -Z, apex at the origin.
        val b = MeshBuilder()
        val apex = Vec3.ZERO
        val c = listOf(Vec3(-0.25f, -0.18f, -0.45f), Vec3(0.25f, -0.18f, -0.45f), Vec3(0.25f, 0.18f, -0.45f), Vec3(-0.25f, 0.18f, -0.45f))
        for (i in 0 until 4) {
            val p1 = c[i]; val p2 = c[(i + 1) % 4]
            val n = ((p1 - apex) cross (p2 - apex)).normalized()
            b.tri(b.vertex(apex, n, 0f, 0f), b.vertex(p2, n, 1f, 0f), b.vertex(p1, n, 0f, 1f))
        }
        val n = Vec3(0f, 0f, -1f)
        val i0 = b.vertex(c[0], n, 0f, 0f); val i1 = b.vertex(c[1], n, 1f, 0f); val i2 = b.vertex(c[2], n, 1f, 1f); val i3 = b.vertex(c[3], n, 0f, 1f)
        b.quad(i0, i1, i2, i3)
        // "Up" marker triangle.
        val u = Vec3(0f, 0f, 1f)
        b.tri(b.vertex(Vec3(-0.12f, 0.22f, -0.45f), u, 0f, 0f), b.vertex(Vec3(0.12f, 0.22f, -0.45f), u, 0f, 0f), b.vertex(Vec3(0f, 0.34f, -0.45f), u, 0f, 0f))
        b.build().also { MeshOps.recomputeNormals(it) }
    }
}
