package com.polyform.studio.core.math

import kotlinx.serialization.Serializable
import kotlin.math.sqrt

@Serializable
data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun times(o: Vec3) = Vec3(x * o.x, y * o.y, z * o.z)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 { val l = length(); return if (l < 1e-8f) Vec3(0f, 1f, 0f) else this * (1f / l) }
    operator fun get(i: Int) = when (i) { 0 -> x; 1 -> y; else -> z }
    fun with(i: Int, v: Float) = when (i) { 0 -> copy(x = v); 1 -> copy(y = v); else -> copy(z = v) }
    fun maxComponent() = maxOf(x, maxOf(y, z))

    companion object {
        val ZERO = Vec3()
        val ONE = Vec3(1f, 1f, 1f)
        fun lerp(a: Vec3, b: Vec3, t: Float) = Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)
    }
}

data class Ray(val origin: Vec3, val dir: Vec3) {
    fun at(t: Float) = origin + dir * t
}
