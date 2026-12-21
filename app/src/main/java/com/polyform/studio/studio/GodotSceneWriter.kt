package com.polyform.studio.studio

import com.polyform.studio.core.mesh.PrimitiveType
import com.polyform.studio.core.scene.AnimationSettings
import com.polyform.studio.core.scene.Environment
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.core.scene.Transform
import java.util.Locale

/**
 * Writes the compiled cartoon (objects, keyframes, camera, lighting) as the render JSON that the
 * Godot stage reads (godot/scripts/scene_director.gd). Every cartoon part is a primitive, so the
 * stage builds the meshes itself and only transforms, materials and keyframes travel.
 */
object GodotSceneWriter {

    fun write(
        title: String,
        objects: List<SceneObject>,
        environment: Environment,
        animation: AnimationSettings,
        cameraId: String?,
    ): String {
        val sb = StringBuilder(256 * 1024)
        sb.append("{\"version\":1,\"title\":").append(quote(title))
        sb.append(",\"fps\":").append(animation.fps)
        sb.append(",\"frames\":").append(animation.endFrame + 1)
        sb.append(",\"easing\":").append(animation.easing)
        sb.append(",\"camera\":").append(cameraId?.let { quote(it) } ?: "null")
        sb.append(",\"env\":{")
        sb.append("\"sun_azimuth\":").append(num(environment.sunAzimuth))
        sb.append(",\"sun_elevation\":").append(num(environment.sunElevation))
        sb.append(",\"sun_intensity\":").append(num(environment.sunIntensity))
        sb.append(",\"sun_color\":").append(quote(color(environment.sunColor)))
        sb.append(",\"ambient\":").append(num(environment.ambient))
        sb.append(",\"sky_top\":").append(quote(color(environment.skyTop)))
        sb.append(",\"sky_bottom\":").append(quote(color(environment.skyBottom)))
        sb.append(",\"exposure\":").append(num(environment.exposure))
        sb.append("},\"nodes\":[")
        objects.forEachIndexed { i, o ->
            if (i > 0) sb.append(',')
            node(sb, o)
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun node(sb: StringBuilder, o: SceneObject) {
        val kind = when (o.kind) {
            ObjectKind.MESH -> "mesh"
            ObjectKind.POINT_LIGHT, ObjectKind.SPOT_LIGHT -> "light"
            ObjectKind.CAMERA -> "camera"
            ObjectKind.GROUP -> "group"
        }
        sb.append("{\"id\":").append(quote(o.id))
        sb.append(",\"kind\":\"").append(kind).append('"')
        if (o.parentId != null) sb.append(",\"parent\":").append(quote(o.parentId))
        if (!o.visible) sb.append(",\"visible\":false")
        sb.append(",\"t\":[")
        transform(sb, o.transform)
        sb.append(']')
        when (o.kind) {
            ObjectKind.MESH -> {
                sb.append(",\"prim\":\"").append(prim(o.primitive)).append('"')
                val m = o.material
                sb.append(",\"color\":").append(quote(colorA(m.baseColor)))
                sb.append(",\"rough\":").append(num(m.roughness))
                if (m.metallic > 0f) sb.append(",\"metal\":").append(num(m.metallic))
                if (m.emission > 0f) sb.append(",\"emit\":").append(num(m.emission))
            }
            ObjectKind.POINT_LIGHT, ObjectKind.SPOT_LIGHT -> {
                sb.append(",\"light\":{\"color\":").append(quote(color(o.lightColor)))
                sb.append(",\"energy\":").append(num(o.lightIntensity / 4f))
                sb.append(",\"range\":").append(num(o.lightRange)).append('}')
            }
            ObjectKind.CAMERA -> sb.append(",\"fov\":").append(num(o.fov))
            ObjectKind.GROUP -> Unit
        }
        if (o.keyframes.size >= 2) {
            sb.append(",\"k\":[")
            o.keyframes.forEachIndexed { i, k ->
                if (i > 0) sb.append(',')
                sb.append(k.frame).append(',')
                transform(sb, k.transform)
            }
            sb.append(']')
        }
        sb.append('}')
    }

    private fun transform(sb: StringBuilder, t: Transform) {
        val p = t.position; val r = t.rotation; val s = t.scale
        sb.append(num(p.x)).append(',').append(num(p.y)).append(',').append(num(p.z)).append(',')
        sb.append(num(r.x)).append(',').append(num(r.y)).append(',').append(num(r.z)).append(',')
        sb.append(num(s.x)).append(',').append(num(s.y)).append(',').append(num(s.z))
    }

    fun prim(p: PrimitiveType?): String = when (p) {
        PrimitiveType.SPHERE -> "sphere"
        PrimitiveType.ICOSPHERE -> "icosphere"
        PrimitiveType.CYLINDER -> "cylinder"
        PrimitiveType.CONE -> "cone"
        PrimitiveType.TORUS -> "torus"
        PrimitiveType.PLANE -> "plane"
        PrimitiveType.CAPSULE -> "capsule"
        PrimitiveType.PYRAMID -> "pyramid"
        PrimitiveType.CUBE, null -> "cube"
    }

    fun color(argb: Int): String = String.format(Locale.US, "#%02x%02x%02x", (argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF)

    fun colorA(argb: Int): String = color(argb) + String.format(Locale.US, "%02x", (argb ushr 24) and 0xFF)

    /** Compact number: up to 4 decimals, no trailing zeros, never NaN. */
    fun num(v: Float): String {
        if (v.isNaN() || v.isInfinite()) return "0"
        val r = Math.round(v * 10000.0) / 10000.0
        if (r == Math.rint(r) && kotlin.math.abs(r) < 1e9) return r.toLong().toString()
        return r.toBigDecimal().stripTrailingZeros().toPlainString()
    }

    private fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2).append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c < ' ' -> sb.append(String.format(Locale.US, "\\u%04x", c.code))
            else -> sb.append(c)
        }
        return sb.append('"').toString()
    }
}
