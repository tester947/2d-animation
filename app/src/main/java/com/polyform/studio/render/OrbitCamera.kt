package com.polyform.studio.render

import com.polyform.studio.core.math.Mat4
import com.polyform.studio.core.math.Ray
import com.polyform.studio.core.math.Vec3
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Turntable camera orbiting a target point. Thread-safe enough for UI writes / GL reads. */
class OrbitCamera {
    @Volatile var yaw = 35f
    @Volatile var pitch = 25f
    @Volatile var distance = 8f
    @Volatile var target = Vec3(0f, 0.5f, 0f)
    @Volatile var fov = 50f
    @Volatile var width = 1
    @Volatile var height = 1
    /** When set, the view is taken from a scene camera (world matrix + fov). */
    @Volatile var override: Pair<FloatArray, Float>? = null

    /** Cheap fingerprint of the view state. */
    fun stateKey(): Long {
        var h = 17L
        for (v in floatArrayOf(yaw, pitch, distance, target.x, target.y, target.z, fov, width.toFloat(), height.toFloat())) h = h * 31 + v.toBits()
        return h * 31 + (override?.first?.contentHashCode() ?: 0)
    }

    fun eye(): Vec3 {
        override?.let { (m, _) -> return Vec3(m[12], m[13], m[14]) }
        val y = Math.toRadians(yaw.toDouble()); val p = Math.toRadians(pitch.toDouble())
        return target + Vec3((cos(p) * sin(y)).toFloat(), sin(p).toFloat(), (cos(p) * cos(y)).toFloat()) * distance
    }

    fun view(): FloatArray = override?.let { Mat4.invert(it.first) } ?: Mat4.lookAt(eye(), target, Vec3(0f, 1f, 0f))
    fun currentFov() = override?.second ?: fov
    fun proj(aspect: Float = width / height.toFloat().coerceAtLeast(1f)) = Mat4.perspective(currentFov(), aspect, 0.05f, 500f)
    fun viewProj(aspect: Float = width / height.toFloat().coerceAtLeast(1f)) = Mat4.mul(proj(aspect), view())

    fun orbit(dx: Float, dy: Float) {
        yaw -= dx * 0.35f
        pitch = (pitch + dy * 0.35f).coerceIn(-89f, 89f)
    }

    fun zoom(factor: Float) { distance = (distance / factor).coerceIn(0.3f, 200f) }

    fun pan(dx: Float, dy: Float) {
        val v = view()
        val right = Vec3(v[0], v[4], v[8]); val up = Vec3(v[1], v[5], v[9])
        val k = worldPerPixel(distance)
        target = target - right * (dx * k) + up * (dy * k)
    }

    fun worldPerPixel(depth: Float) = 2f * depth * tan(Math.toRadians(currentFov() / 2.0)).toFloat() / height.coerceAtLeast(1)

    fun ray(x: Float, y: Float): Ray {
        val inv = Mat4.invert(viewProj())
        val nx = 2f * x / width - 1f; val ny = 1f - 2f * y / height
        val near = Mat4.transformPoint(inv, Vec3(nx, ny, -1f))
        val far = Mat4.transformPoint(inv, Vec3(nx, ny, 1f))
        return Ray(near, (far - near).normalized())
    }

    /** World -> screen pixels; z is NDC depth (null if behind camera). */
    fun project(p: Vec3): Vec3? {
        val vp = viewProj()
        val x = vp[0] * p.x + vp[4] * p.y + vp[8] * p.z + vp[12]
        val y = vp[1] * p.x + vp[5] * p.y + vp[9] * p.z + vp[13]
        val z = vp[2] * p.x + vp[6] * p.y + vp[10] * p.z + vp[14]
        val w = vp[3] * p.x + vp[7] * p.y + vp[11] * p.z + vp[15]
        if (w <= 1e-5f) return null
        return Vec3((x / w * 0.5f + 0.5f) * width, (1f - (y / w * 0.5f + 0.5f)) * height, z / w)
    }

    fun rightUp(): Pair<Vec3, Vec3> { val v = view(); return Vec3(v[0], v[4], v[8]) to Vec3(v[1], v[5], v[9]) }

    fun frame(center: Vec3, radius: Float) {
        target = center
        // Fit the bounding sphere in the narrower of the two field-of-view axes, with margin for the UI.
        val aspect = if (width <= 1 || height <= 1) 0.5f else width / height.toFloat()
        val halfV = Math.toRadians(fov / 2.0)
        val halfH = kotlin.math.atan(kotlin.math.tan(halfV) * aspect.coerceAtMost(1f).coerceAtLeast(0.2f))
        val half = minOf(halfV, halfH)
        distance = (radius.coerceAtLeast(0.2f) / kotlin.math.sin(half).toFloat() * 1.35f).coerceIn(0.5f, 200f)
    }

    fun setView(yawDeg: Float, pitchDeg: Float) { yaw = yawDeg; pitch = pitchDeg }
}
