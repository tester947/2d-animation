package com.polyform.studio.core.mesh

import com.polyform.studio.core.math.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class PrimitiveType(val label: String) {
    CUBE("Cube"), SPHERE("Sphere"), CYLINDER("Cylinder"), CONE("Cone"), TORUS("Torus"),
    PLANE("Plane"), ICOSPHERE("Ico Sphere"), CAPSULE("Capsule"), PYRAMID("Pyramid"),
}

object Primitives {
    fun create(type: PrimitiveType): Mesh = when (type) {
        PrimitiveType.CUBE -> cube()
        PrimitiveType.SPHERE -> uvSphere(48, 24)
        PrimitiveType.CYLINDER -> cylinder(48, 1f, 1f)
        PrimitiveType.CONE -> cylinder(48, 1f, 0f)
        PrimitiveType.TORUS -> torus(48, 24, 0.75f, 0.25f)
        PrimitiveType.PLANE -> plane(10)
        PrimitiveType.ICOSPHERE -> icosphere(4)
        PrimitiveType.CAPSULE -> capsule(32, 12)
        PrimitiveType.PYRAMID -> cylinder(4, 1.2f, 0f, smooth = false)
    }

    /** Unit cube from -0.5..0.5 per axis, flat-shaded faces. */
    fun cube(): Mesh {
        val b = MeshBuilder()
        val faces = listOf(
            Triple(Vec3(0f, 0f, 1f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f)),
            Triple(Vec3(0f, 0f, -1f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f)),
            Triple(Vec3(1f, 0f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f)),
            Triple(Vec3(-1f, 0f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, 1f, 0f)),
            Triple(Vec3(0f, 1f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, -1f)),
            Triple(Vec3(0f, -1f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f)),
        )
        for ((n, u, v) in faces) {
            val c = n * 0.5f; val hu = u * 0.5f; val hv = v * 0.5f
            val a = b.vertex(c - hu - hv, n, 0f, 1f)
            val bb = b.vertex(c + hu - hv, n, 1f, 1f)
            val cc = b.vertex(c + hu + hv, n, 1f, 0f)
            val d = b.vertex(c - hu + hv, n, 0f, 0f)
            b.quad(a, bb, cc, d)
        }
        return b.build()
    }

    fun plane(div: Int): Mesh {
        val b = MeshBuilder(); val n = Vec3(0f, 1f, 0f)
        for (j in 0..div) for (i in 0..div) {
            val u = i / div.toFloat(); val v = j / div.toFloat()
            b.vertex(Vec3(u * 2f - 1f, 0f, v * 2f - 1f), n, u, v)
        }
        val w = div + 1
        for (j in 0 until div) for (i in 0 until div) {
            val a = j * w + i
            b.quad(a, a + w, a + w + 1, a + 1)
        }
        return b.build()
    }

    fun uvSphere(seg: Int, rings: Int, r: Float = 0.5f): Mesh {
        val b = MeshBuilder()
        for (j in 0..rings) {
            val v = j / rings.toFloat(); val phi = v * PI
            for (i in 0..seg) {
                val u = i / seg.toFloat(); val th = u * 2 * PI
                val n = Vec3((sin(phi) * cos(th)).toFloat(), cos(phi).toFloat(), (sin(phi) * sin(th)).toFloat())
                b.vertex(n * r, n, u, v)
            }
        }
        val w = seg + 1
        for (j in 0 until rings) for (i in 0 until seg) {
            val a = j * w + i
            b.quad(a, a + 1, a + w + 1, a + w)
        }
        return b.build()
    }

    /** Cylinder/cone/pyramid of height 1 centred at origin. */
    fun cylinder(seg: Int, rBottom: Float, rTop: Float, smooth: Boolean = true): Mesh {
        val b = MeshBuilder(); val h = 0.5f
        val rb = rBottom * 0.5f; val rt = rTop * 0.5f
        val slope = (rb - rt)
        if (smooth) {
            for (j in 0..1) for (i in 0..seg) {
                val u = i / seg.toFloat(); val th = u * 2 * PI
                val c = cos(th).toFloat(); val s = sin(th).toFloat()
                val r = if (j == 0) rb else rt
                val n = Vec3(c, slope, s).normalized()
                b.vertex(Vec3(c * r, if (j == 0) -h else h, s * r), n, u, 1f - j)
            }
            val w = seg + 1
            for (i in 0 until seg) b.quad(i, i + w, i + w + 1, i + 1)
        } else {
            for (i in 0 until seg) {
                val t0 = i / seg.toFloat() * 2 * PI; val t1 = (i + 1) / seg.toFloat() * 2 * PI
                val p0 = Vec3(cos(t0).toFloat() * rb, -h, sin(t0).toFloat() * rb)
                val p1 = Vec3(cos(t1).toFloat() * rb, -h, sin(t1).toFloat() * rb)
                val p2 = Vec3(cos(t1).toFloat() * rt, h, sin(t1).toFloat() * rt)
                val p3 = Vec3(cos(t0).toFloat() * rt, h, sin(t0).toFloat() * rt)
                val n = ((p3 - p0) cross (p1 - p0)).normalized().let { if (it.length() < 0.5f) ((p2 - p1) cross (p0 - p1)).normalized() else it }
                val a = b.vertex(p0, n, 0f, 1f); val bb = b.vertex(p1, n, 1f, 1f)
                val c = b.vertex(p2, n, 1f, 0f); val d = b.vertex(p3, n, 0f, 0f)
                b.tri(a, d, c); b.tri(a, c, bb)
            }
        }
        cap(b, seg, rb, -h, Vec3(0f, -1f, 0f))
        if (rt > 0f) cap(b, seg, rt, h, Vec3(0f, 1f, 0f))
        return b.build()
    }

    private fun cap(b: MeshBuilder, seg: Int, r: Float, y: Float, n: Vec3) {
        val c = b.vertex(Vec3(0f, y, 0f), n, 0.5f, 0.5f)
        val start = b.count
        for (i in 0..seg) {
            val th = i / seg.toFloat() * 2 * PI
            val cx = cos(th).toFloat(); val sz = sin(th).toFloat()
            b.vertex(Vec3(cx * r, y, sz * r), n, 0.5f + cx * 0.5f, 0.5f + sz * 0.5f)
        }
        for (i in 0 until seg) if (n.y > 0) b.tri(c, start + i + 1, start + i) else b.tri(c, start + i, start + i + 1)
    }

    fun torus(seg: Int, sides: Int, R: Float, r: Float): Mesh {
        val b = MeshBuilder()
        for (j in 0..sides) {
            val v = j / sides.toFloat(); val ph = v * 2 * PI
            for (i in 0..seg) {
                val u = i / seg.toFloat(); val th = u * 2 * PI
                val cx = cos(th).toFloat(); val sz = sin(th).toFloat()
                val n = Vec3(cos(ph).toFloat() * cx, sin(ph).toFloat(), cos(ph).toFloat() * sz)
                val p = Vec3(cx * R, 0f, sz * R) + n * r
                b.vertex(p * 0.6667f, n, u, v)
            }
        }
        val w = seg + 1
        for (j in 0 until sides) for (i in 0 until seg) {
            val a = j * w + i
            b.quad(a, a + w, a + w + 1, a + 1)
        }
        return b.build()
    }

    fun capsule(seg: Int, ringsPerCap: Int): Mesh {
        val b = MeshBuilder(); val r = 0.3f; val half = 0.2f
        val rings = ringsPerCap * 2 + 1
        for (j in 0..rings) {
            val (phi, yOff) = if (j <= ringsPerCap) (j / ringsPerCap.toFloat() * PI / 2) to half
            else ((PI / 2) + (j - ringsPerCap - 1) / ringsPerCap.toFloat() * PI / 2) to -half
            for (i in 0..seg) {
                val u = i / seg.toFloat(); val th = u * 2 * PI
                val n = Vec3((sin(phi) * cos(th)).toFloat(), cos(phi).toFloat(), (sin(phi) * sin(th)).toFloat())
                b.vertex(n * r + Vec3(0f, yOff.toFloat(), 0f), n, u, j / rings.toFloat())
            }
        }
        val w = seg + 1
        for (j in 0 until rings) for (i in 0 until seg) {
            val a = j * w + i
            b.quad(a, a + 1, a + w + 1, a + w)
        }
        return b.build()
    }

    /** Welded icosphere — ideal base for sculpting. */
    fun icosphere(subdiv: Int, r: Float = 0.5f): Mesh {
        val t = ((1.0 + kotlin.math.sqrt(5.0)) / 2.0).toFloat()
        val verts = mutableListOf(
            Vec3(-1f, t, 0f), Vec3(1f, t, 0f), Vec3(-1f, -t, 0f), Vec3(1f, -t, 0f),
            Vec3(0f, -1f, t), Vec3(0f, 1f, t), Vec3(0f, -1f, -t), Vec3(0f, 1f, -t),
            Vec3(t, 0f, -1f), Vec3(t, 0f, 1f), Vec3(-t, 0f, -1f), Vec3(-t, 0f, 1f),
        ).map { it.normalized() }.toMutableList()
        var faces = mutableListOf(
            intArrayOf(0, 11, 5), intArrayOf(0, 5, 1), intArrayOf(0, 1, 7), intArrayOf(0, 7, 10), intArrayOf(0, 10, 11),
            intArrayOf(1, 5, 9), intArrayOf(5, 11, 4), intArrayOf(11, 10, 2), intArrayOf(10, 7, 6), intArrayOf(7, 1, 8),
            intArrayOf(3, 9, 4), intArrayOf(3, 4, 2), intArrayOf(3, 2, 6), intArrayOf(3, 6, 8), intArrayOf(3, 8, 9),
            intArrayOf(4, 9, 5), intArrayOf(2, 4, 11), intArrayOf(6, 2, 10), intArrayOf(8, 6, 7), intArrayOf(9, 8, 1),
        )
        repeat(subdiv) {
            val cache = HashMap<Long, Int>()
            fun mid(a: Int, b: Int): Int {
                val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
                return cache.getOrPut(key) { verts.add(((verts[a] + verts[b]) * 0.5f).normalized()); verts.size - 1 }
            }
            val nf = ArrayList<IntArray>(faces.size * 4)
            for (f in faces) {
                val a = mid(f[0], f[1]); val b = mid(f[1], f[2]); val c = mid(f[2], f[0])
                nf.add(intArrayOf(f[0], a, c)); nf.add(intArrayOf(f[1], b, a)); nf.add(intArrayOf(f[2], c, b)); nf.add(intArrayOf(a, b, c))
            }
            faces = nf
        }
        val pos = FloatArray(verts.size * 3); val nor = FloatArray(verts.size * 3); val uv = FloatArray(verts.size * 2)
        verts.forEachIndexed { i, v ->
            pos[i * 3] = v.x * r; pos[i * 3 + 1] = v.y * r; pos[i * 3 + 2] = v.z * r
            nor[i * 3] = v.x; nor[i * 3 + 1] = v.y; nor[i * 3 + 2] = v.z
            uv[i * 2] = (0.5 + kotlin.math.atan2(v.z.toDouble(), v.x.toDouble()) / (2 * PI)).toFloat()
            uv[i * 2 + 1] = (0.5 - kotlin.math.asin(v.y.toDouble().coerceIn(-1.0, 1.0)) / PI).toFloat()
        }
        // Faces wind clockwise viewed from outside in this table; flip to CCW.
        val idx = IntArray(faces.size * 3)
        faces.forEachIndexed { i, f -> idx[i * 3] = f[0]; idx[i * 3 + 1] = f[2]; idx[i * 3 + 2] = f[1] }
        val m = Mesh(pos, nor, uv, idx)
        MeshOps.fixWindingOutward(m)
        return m
    }
}
