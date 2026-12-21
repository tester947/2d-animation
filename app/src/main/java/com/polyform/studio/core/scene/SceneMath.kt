package com.polyform.studio.core.scene

import com.polyform.studio.core.math.Mat4
import com.polyform.studio.core.math.Vec3
import kotlin.math.sqrt

object Animator {
    /** Transform of [obj] at [frame], interpolating its keyframes (if any). */
    fun evaluate(obj: SceneObject, frame: Float, easing: Boolean): Transform {
        val keys = obj.keyframes
        if (keys.isEmpty()) return obj.transform
        if (keys.size == 1 || frame <= keys.first().frame) return keys.first().transform
        if (frame >= keys.last().frame) return keys.last().transform
        val i = keys.indexOfLast { it.frame <= frame }
        val a = keys[i]; val b = keys[i + 1]
        var t = (frame - a.frame) / (b.frame - a.frame).toFloat()
        if (easing) t = t * t * (3f - 2f * t)
        return Transform(
            Vec3.lerp(a.transform.position, b.transform.position, t),
            Vec3.lerp(a.transform.rotation, b.transform.rotation, t),
            Vec3.lerp(a.transform.scale, b.transform.scale, t),
        )
    }

    fun setKey(keys: List<Keyframe>, frame: Int, t: Transform): List<Keyframe> =
        (keys.filter { it.frame != frame } + Keyframe(frame, t)).sortedBy { it.frame }
}

object SceneMath {
    fun localMatrix(t: Transform) = Mat4.trs(t.position, t.rotation, t.scale)

    /** World matrices of every object at [frame], resolving parent chains. */
    fun worldMatrices(scene: Scene, frame: Float): Map<String, FloatArray> {
        val byId = scene.objects.associateBy { it.id }
        val out = HashMap<String, FloatArray>()
        fun resolve(o: SceneObject, depth: Int): FloatArray {
            out[o.id]?.let { return it }
            val local = localMatrix(Animator.evaluate(o, frame, scene.animation.easing))
            val parent = o.parentId?.let { byId[it] }
            val m = if (parent != null && depth < 32) Mat4.mul(resolve(parent, depth + 1), local) else local
            out[o.id] = m
            return m
        }
        scene.objects.forEach { resolve(it, 0) }
        return out
    }

    fun isVisible(scene: Scene, o: SceneObject): Boolean {
        var cur: SceneObject? = o; var d = 0
        while (cur != null && d < 32) { if (!cur.visible) return false; cur = scene.byId(cur.parentId); d++ }
        return true
    }

    /** Quaternion (x, y, z, w) for Euler degrees applied as Ry * Rx * Rz. */
    fun quaternion(rDeg: Vec3): FloatArray {
        val m = Mat4.rotation(rDeg)
        val m00 = m[0]; val m11 = m[5]; val m22 = m[10]
        val m01 = m[4]; val m02 = m[8]; val m10 = m[1]; val m12 = m[9]; val m20 = m[2]; val m21 = m[6]
        val tr = m00 + m11 + m22
        val q = FloatArray(4)
        if (tr > 0) {
            val s = sqrt(tr + 1f) * 2f
            q[3] = 0.25f * s; q[0] = (m21 - m12) / s; q[1] = (m02 - m20) / s; q[2] = (m10 - m01) / s
        } else if (m00 > m11 && m00 > m22) {
            val s = sqrt(1f + m00 - m11 - m22) * 2f
            q[3] = (m21 - m12) / s; q[0] = 0.25f * s; q[1] = (m01 + m10) / s; q[2] = (m02 + m20) / s
        } else if (m11 > m22) {
            val s = sqrt(1f + m11 - m00 - m22) * 2f
            q[3] = (m02 - m20) / s; q[0] = (m01 + m10) / s; q[1] = 0.25f * s; q[2] = (m12 + m21) / s
        } else {
            val s = sqrt(1f + m22 - m00 - m11) * 2f
            q[3] = (m10 - m01) / s; q[0] = (m02 + m20) / s; q[1] = (m12 + m21) / s; q[2] = 0.25f * s
        }
        return q
    }
}
