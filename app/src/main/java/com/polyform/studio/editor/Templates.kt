package com.polyform.studio.editor

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.PrimitiveType
import com.polyform.studio.core.mesh.PrimitiveType.*
import com.polyform.studio.core.mesh.Primitives
import com.polyform.studio.core.scene.Keyframe
import com.polyform.studio.core.scene.MaterialData
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.core.scene.Transform
import com.polyform.studio.core.scene.newId

/** Collects new objects + meshes; used by templates, the AI assistant and the add menu. */
class SceneBuilder {
    val objects = mutableListOf<SceneObject>()
    val meshes = HashMap<String, Mesh>()

    fun group(name: String, pos: Vec3 = Vec3.ZERO, scale: Float = 1f): SceneObject =
        SceneObject(name = name, kind = ObjectKind.GROUP, transform = Transform(pos, Vec3.ZERO, Vec3.ONE * scale)).also { objects += it }

    fun part(
        name: String, prim: PrimitiveType, pos: Vec3, scale: Vec3 = Vec3.ONE, rot: Vec3 = Vec3.ZERO,
        color: Int = 0xFFB8BCC8.toInt(), metallic: Float = 0f, roughness: Float = 0.5f, emission: Float = 0f,
        parent: SceneObject? = null, smooth: Boolean = prim != CUBE && prim != PYRAMID,
    ): SceneObject {
        val meshId = newId()
        meshes[meshId] = Primitives.create(prim)
        return SceneObject(
            name = name, primitive = prim, meshId = meshId, parentId = parent?.id,
            transform = Transform(pos, rot, scale), smoothShading = smooth,
            material = MaterialData(baseColor = color, metallic = metallic, roughness = roughness, emission = emission, name = "$name material"),
        ).also { objects += it }
    }

    fun light(name: String, pos: Vec3, color: Int, intensity: Float, parent: SceneObject? = null) =
        SceneObject(name = name, kind = ObjectKind.POINT_LIGHT, parentId = parent?.id, transform = Transform(pos), lightColor = color, lightIntensity = intensity, lightRange = 6f)
            .also { objects += it }

    private fun idx(o: SceneObject) = objects.indexOfFirst { it.id == o.id }
    private fun current(o: SceneObject) = objects.getOrNull(idx(o)) ?: o
    private fun update(o: SceneObject, f: (SceneObject) -> SceneObject) {
        val i = idx(o); if (i >= 0) objects[i] = f(objects[i])
    }

    fun reparent(o: SceneObject, parent: SceneObject?) = update(o) { it.copy(parentId = parent?.id) }
    fun moveTo(o: SceneObject, pos: Vec3) = update(o) { it.copy(transform = it.transform.copy(position = pos)) }
    fun setKeys(o: SceneObject, keys: List<Keyframe>) = update(o) {
        it.copy(keyframes = keys.sortedBy { k -> k.frame }, transform = keys.minByOrNull { k -> k.frame }?.transform ?: it.transform)
    }
    fun keysOf(o: SceneObject): List<Keyframe> = current(o).keyframes
    fun positionOf(o: SceneObject): Vec3 = current(o).transform.position
    fun transformOf(o: SceneObject): Transform = current(o).transform
}

enum class TemplateKind(val label: String, val keywords: List<String>) {
    BIKE("Sports bike", listOf("bike", "motorbike", "motorcycle", "bicycle", "scooter")),
    CAR("Car", listOf("car", "vehicle", "truck", "automobile")),
    HOUSE("House", listOf("house", "home", "hut", "cottage", "building")),
    TREE("Tree", listOf("tree", "pine", "forest")),
    SNOWMAN("Snowman", listOf("snowman", "snow man")),
    TABLE("Table", listOf("table", "desk")),
    CHAIR("Chair", listOf("chair", "seat", "stool")),
    ROBOT("Robot", listOf("robot", "android", "droid", "mech")),
    ROCKET("Rocket", listOf("rocket", "spaceship", "missile")),
    LAMP("Lamp", listOf("lamp", "lantern")),
    CHARACTER("Character base", listOf("character", "person", "human", "man", "woman", "figure", "body")),
    MUSHROOM("Mushroom", listOf("mushroom", "toadstool")),
    PLANET("Planet", listOf("planet", "saturn", "world")),
    DONUT("Donut", listOf("donut", "doughnut")),
    TOWER("Tower", listOf("tower", "castle")),
}

object Templates {
    private const val WOOD = 0xFF8B5A2B.toInt()
    private const val DARK = 0xFF22242A.toInt()
    private const val CHROME = 0xFFDADDE3.toInt()
    private const val WHITE = 0xFFF2F2F2.toInt()

    fun build(kind: TemplateKind, b: SceneBuilder, color: Int?, origin: Vec3, scale: Float = 1f): SceneObject {
        val g = b.group(kind.label, origin, scale)
        when (kind) {
            TemplateKind.BIKE -> {
                val c = color ?: 0xFFD7261E.toInt()
                for ((n, x) in listOf("Rear wheel" to -1f, "Front wheel" to 1f)) {
                    b.part(n, TORUS, Vec3(x, 0.6f, 0f), Vec3(0.9f, 0.9f, 0.9f), Vec3(90f, 0f, 0f), DARK, roughness = 0.9f, parent = g)
                    b.part("$n hub", CYLINDER, Vec3(x, 0.6f, 0f), Vec3(0.35f, 0.18f, 0.35f), Vec3(90f, 0f, 0f), CHROME, 1f, 0.2f, parent = g)
                }
                b.part("Frame", CYLINDER, Vec3(-0.15f, 0.9f, 0f), Vec3(0.09f, 1.8f, 0.09f), Vec3(0f, 0f, -70.6f), c, 0.3f, 0.35f, parent = g)
                b.part("Fork", CYLINDER, Vec3(0.85f, 0.9f, 0f), Vec3(0.08f, 0.72f, 0.08f), Vec3(0f, 0f, 26.6f), CHROME, 1f, 0.2f, parent = g)
                b.part("Fuel tank", CAPSULE, Vec3(0.25f, 1.25f, 0f), Vec3(0.9f, 1.25f, 1.0f), Vec3(0f, 0f, 90f), c, 0.25f, 0.25f, parent = g)
                b.part("Seat", CUBE, Vec3(-0.45f, 1.22f, 0f), Vec3(0.75f, 0.1f, 0.34f), color = DARK, roughness = 0.8f, parent = g)
                b.part("Engine", CUBE, Vec3(0.05f, 0.72f, 0f), Vec3(0.6f, 0.42f, 0.34f), color = 0xFF55585F.toInt(), metallic = 0.8f, roughness = 0.35f, parent = g)
                b.part("Exhaust", CYLINDER, Vec3(-0.55f, 0.48f, 0.24f), Vec3(0.1f, 0.95f, 0.1f), Vec3(0f, 0f, 85f), CHROME, 1f, 0.15f, parent = g)
                b.part("Handlebar", CYLINDER, Vec3(0.68f, 1.45f, 0f), Vec3(0.06f, 0.8f, 0.06f), Vec3(90f, 0f, 0f), DARK, 0.5f, 0.4f, parent = g)
                b.part("Headlight", SPHERE, Vec3(0.9f, 1.28f, 0f), Vec3(0.2f, 0.2f, 0.2f), color = 0xFFFFF3C4.toInt(), emission = 1f, parent = g)
            }
            TemplateKind.CAR -> {
                val c = color ?: 0xFF1E6FD9.toInt()
                b.part("Body", CUBE, Vec3(0f, 0.55f, 0f), Vec3(2.4f, 0.5f, 1.1f), color = c, metallic = 0.6f, roughness = 0.3f, parent = g)
                b.part("Cabin", CUBE, Vec3(-0.15f, 1.0f, 0f), Vec3(1.3f, 0.45f, 1.0f), color = 0xFF9FC4E8.toInt(), metallic = 0.2f, roughness = 0.1f, parent = g)
                for (x in listOf(-0.8f, 0.8f)) for (z in listOf(-0.55f, 0.55f))
                    b.part("Wheel", CYLINDER, Vec3(x, 0.32f, z), Vec3(0.62f, 0.22f, 0.62f), Vec3(90f, 0f, 0f), DARK, roughness = 0.9f, parent = g)
                for (z in listOf(-0.35f, 0.35f)) b.part("Headlight", SPHERE, Vec3(1.2f, 0.6f, z), Vec3(0.15f, 0.15f, 0.15f), color = 0xFFFFF6D5.toInt(), emission = 1f, parent = g)
            }
            TemplateKind.HOUSE -> {
                b.part("Walls", CUBE, Vec3(0f, 0.75f, 0f), Vec3(2f, 1.5f, 2f), color = color ?: 0xFFE9DCC3.toInt(), roughness = 0.9f, parent = g)
                b.part("Roof", PYRAMID, Vec3(0f, 2.0f, 0f), Vec3(2.4f, 1.0f, 2.4f), Vec3(0f, 45f, 0f), 0xFFA83A2C.toInt(), roughness = 0.7f, parent = g)
                b.part("Door", CUBE, Vec3(0f, 0.45f, 1.0f), Vec3(0.45f, 0.9f, 0.06f), color = WOOD, roughness = 0.7f, parent = g)
                for (x in listOf(-0.6f, 0.6f)) b.part("Window", CUBE, Vec3(x, 0.95f, 1.0f), Vec3(0.4f, 0.4f, 0.05f), color = 0xFFBFE3FF.toInt(), emission = 0.4f, parent = g)
                b.part("Chimney", CUBE, Vec3(0.55f, 2.1f, -0.3f), Vec3(0.25f, 0.7f, 0.25f), color = 0xFF7A4A3A.toInt(), parent = g)
            }
            TemplateKind.TREE -> {
                b.part("Trunk", CYLINDER, Vec3(0f, 0.6f, 0f), Vec3(0.3f, 1.2f, 0.3f), color = WOOD, roughness = 0.9f, parent = g)
                val c = color ?: 0xFF2E8B3E.toInt()
                listOf(Triple(1.4f, 1.1f, 1.6f), Triple(1.1f, 0.95f, 2.2f), Triple(0.8f, 0.8f, 2.75f)).forEach { (w, h, y) ->
                    b.part("Leaves", CONE, Vec3(0f, y, 0f), Vec3(w, h, w), color = c, roughness = 0.8f, parent = g)
                }
            }
            TemplateKind.SNOWMAN -> {
                b.part("Base", SPHERE, Vec3(0f, 0.6f, 0f), Vec3.ONE * 1.2f, color = WHITE, roughness = 0.9f, parent = g)
                b.part("Middle", SPHERE, Vec3(0f, 1.5f, 0f), Vec3.ONE * 0.85f, color = WHITE, roughness = 0.9f, parent = g)
                b.part("Head", SPHERE, Vec3(0f, 2.15f, 0f), Vec3.ONE * 0.6f, color = WHITE, roughness = 0.9f, parent = g)
                for (x in listOf(-0.1f, 0.1f)) b.part("Eye", SPHERE, Vec3(x, 2.22f, 0.27f), Vec3.ONE * 0.07f, color = DARK, parent = g)
                b.part("Nose", CONE, Vec3(0f, 2.13f, 0.38f), Vec3(0.08f, 0.3f, 0.08f), Vec3(90f, 0f, 0f), 0xFFFF7A1A.toInt(), parent = g)
                b.part("Hat", CYLINDER, Vec3(0f, 2.55f, 0f), Vec3(0.4f, 0.4f, 0.4f), color = color ?: DARK, parent = g)
                b.part("Hat brim", CYLINDER, Vec3(0f, 2.37f, 0f), Vec3(0.65f, 0.04f, 0.65f), color = color ?: DARK, parent = g)
            }
            TemplateKind.TABLE -> {
                val c = color ?: WOOD
                b.part("Top", CUBE, Vec3(0f, 0.95f, 0f), Vec3(2f, 0.1f, 1.2f), color = c, roughness = 0.6f, parent = g)
                for (x in listOf(-0.9f, 0.9f)) for (z in listOf(-0.5f, 0.5f)) b.part("Leg", CUBE, Vec3(x, 0.45f, z), Vec3(0.1f, 0.9f, 0.1f), color = c, roughness = 0.6f, parent = g)
            }
            TemplateKind.CHAIR -> {
                val c = color ?: WOOD
                b.part("Seat", CUBE, Vec3(0f, 0.5f, 0f), Vec3(0.8f, 0.08f, 0.8f), color = c, parent = g)
                for (x in listOf(-0.35f, 0.35f)) for (z in listOf(-0.35f, 0.35f)) b.part("Leg", CUBE, Vec3(x, 0.25f, z), Vec3(0.07f, 0.5f, 0.07f), color = c, parent = g)
                b.part("Back", CUBE, Vec3(0f, 0.95f, -0.36f), Vec3(0.8f, 0.8f, 0.08f), color = c, parent = g)
            }
            TemplateKind.ROBOT -> {
                val c = color ?: 0xFFB0B8C4.toInt()
                b.part("Torso", CUBE, Vec3(0f, 1.3f, 0f), Vec3(0.9f, 1.0f, 0.55f), color = c, metallic = 0.8f, roughness = 0.35f, parent = g)
                b.part("Head", CUBE, Vec3(0f, 2.1f, 0f), Vec3(0.6f, 0.5f, 0.5f), color = c, metallic = 0.8f, roughness = 0.35f, parent = g)
                for (x in listOf(-0.14f, 0.14f)) b.part("Eye", SPHERE, Vec3(x, 2.15f, 0.26f), Vec3.ONE * 0.12f, color = 0xFF3DD6FF.toInt(), emission = 1f, parent = g)
                b.part("Antenna", CYLINDER, Vec3(0f, 2.5f, 0f), Vec3(0.04f, 0.3f, 0.04f), color = DARK, parent = g)
                b.part("Antenna tip", SPHERE, Vec3(0f, 2.68f, 0f), Vec3.ONE * 0.1f, color = 0xFFFF4D4D.toInt(), emission = 1f, parent = g)
                for (x in listOf(-0.6f, 0.6f)) b.part("Arm", CYLINDER, Vec3(x, 1.3f, 0f), Vec3(0.18f, 0.9f, 0.18f), color = DARK, metallic = 0.6f, roughness = 0.4f, parent = g)
                for (x in listOf(-0.22f, 0.22f)) b.part("Leg", CYLINDER, Vec3(x, 0.4f, 0f), Vec3(0.22f, 0.8f, 0.22f), color = DARK, metallic = 0.6f, roughness = 0.4f, parent = g)
            }
            TemplateKind.ROCKET -> {
                val c = color ?: WHITE
                b.part("Body", CYLINDER, Vec3(0f, 1.6f, 0f), Vec3(0.6f, 2.2f, 0.6f), color = c, metallic = 0.3f, roughness = 0.3f, parent = g)
                b.part("Nose", CONE, Vec3(0f, 3.1f, 0f), Vec3(0.6f, 0.8f, 0.6f), color = 0xFFE53935.toInt(), parent = g)
                b.part("Window", SPHERE, Vec3(0f, 2.2f, 0.28f), Vec3.ONE * 0.22f, color = 0xFF64B5F6.toInt(), metallic = 0.5f, roughness = 0.1f, parent = g)
                for (a in listOf(0f, 120f, 240f)) {
                    val r = Math.toRadians(a.toDouble())
                    b.part("Fin", CUBE, Vec3((kotlin.math.sin(r) * 0.38).toFloat(), 0.75f, (kotlin.math.cos(r) * 0.38).toFloat()), Vec3(0.05f, 0.6f, 0.4f), Vec3(0f, a, 0f), 0xFFE53935.toInt(), parent = g)
                }
                b.part("Flame", CONE, Vec3(0f, 0.2f, 0f), Vec3(0.4f, 0.6f, 0.4f), Vec3(180f, 0f, 0f), 0xFFFF9800.toInt(), emission = 1f, parent = g)
            }
            TemplateKind.LAMP -> {
                b.part("Base", CYLINDER, Vec3(0f, 0.05f, 0f), Vec3(0.6f, 0.1f, 0.6f), color = DARK, metallic = 0.8f, roughness = 0.3f, parent = g)
                b.part("Pole", CYLINDER, Vec3(0f, 0.8f, 0f), Vec3(0.06f, 1.5f, 0.06f), color = CHROME, metallic = 1f, roughness = 0.2f, parent = g)
                b.part("Shade", CONE, Vec3(0f, 1.6f, 0f), Vec3(0.8f, 0.5f, 0.8f), color = color ?: 0xFFF4E1C1.toInt(), roughness = 0.8f, parent = g)
                b.part("Bulb", SPHERE, Vec3(0f, 1.42f, 0f), Vec3.ONE * 0.2f, color = 0xFFFFF0C0.toInt(), emission = 1f, parent = g)
                b.light("Lamp light", Vec3(0f, 1.35f, 0f), 0xFFFFE0B0.toInt(), 6f, g)
            }
            TemplateKind.CHARACTER -> {
                val c = color ?: 0xFFE0B49A.toInt()
                b.part("Torso", CAPSULE, Vec3(0f, 1.25f, 0f), Vec3(1.2f, 1.1f, 0.8f), color = c, parent = g)
                b.part("Head", SPHERE, Vec3(0f, 1.95f, 0f), Vec3.ONE * 0.45f, color = c, parent = g)
                for (s in listOf(-1f, 1f)) {
                    b.part(if (s < 0) "Arm.R" else "Arm.L", CAPSULE, Vec3(0.48f * s, 1.25f, 0f), Vec3(0.4f, 1.0f, 0.4f), Vec3(0f, 0f, 8f * s), c, parent = g)
                    b.part(if (s < 0) "Leg.R" else "Leg.L", CAPSULE, Vec3(0.17f * s, 0.42f, 0f), Vec3(0.5f, 1.05f, 0.5f), color = c, parent = g)
                }
            }
            TemplateKind.MUSHROOM -> {
                b.part("Stem", CYLINDER, Vec3(0f, 0.4f, 0f), Vec3(0.35f, 0.8f, 0.35f), color = 0xFFF3E9D2.toInt(), roughness = 0.8f, parent = g)
                b.part("Cap", SPHERE, Vec3(0f, 0.85f, 0f), Vec3(1.2f, 0.6f, 1.2f), color = color ?: 0xFFD32F2F.toInt(), roughness = 0.6f, parent = g)
                listOf(Vec3(0.25f, 1.08f, 0.2f), Vec3(-0.3f, 1.05f, 0.1f), Vec3(0f, 1.14f, -0.15f), Vec3(0.1f, 1.0f, 0.42f)).forEach {
                    b.part("Spot", SPHERE, it, Vec3.ONE * 0.12f, color = WHITE, parent = g)
                }
            }
            TemplateKind.PLANET -> {
                b.part("Planet", SPHERE, Vec3(0f, 1.2f, 0f), Vec3.ONE * 1.6f, color = color ?: 0xFFD9A35B.toInt(), roughness = 0.7f, parent = g)
                b.part("Ring", TORUS, Vec3(0f, 1.2f, 0f), Vec3(2.8f, 0.08f, 2.8f), Vec3(20f, 0f, 10f), 0xFFC9B28A.toInt(), roughness = 0.6f, parent = g)
            }
            TemplateKind.DONUT -> {
                b.part("Dough", TORUS, Vec3(0f, 0.25f, 0f), Vec3(1.2f, 1.2f, 1.2f), color = 0xFFC68A4A.toInt(), roughness = 0.7f, parent = g)
                b.part("Frosting", TORUS, Vec3(0f, 0.3f, 0f), Vec3(1.22f, 0.9f, 1.22f), color = color ?: 0xFFF48FB1.toInt(), roughness = 0.3f, parent = g)
            }
            TemplateKind.TOWER -> {
                val c = color ?: 0xFF9E9E9E.toInt()
                b.part("Base", CYLINDER, Vec3(0f, 1.0f, 0f), Vec3(1.2f, 2f, 1.2f), color = c, roughness = 0.9f, parent = g)
                b.part("Top", CYLINDER, Vec3(0f, 2.15f, 0f), Vec3(1.45f, 0.3f, 1.45f), color = c, roughness = 0.9f, parent = g)
                b.part("Roof", CONE, Vec3(0f, 2.8f, 0f), Vec3(1.5f, 1.0f, 1.5f), color = 0xFF3949AB.toInt(), parent = g)
                b.part("Window", CUBE, Vec3(0f, 1.4f, 0.6f), Vec3(0.25f, 0.4f, 0.05f), color = 0xFFFFD54F.toInt(), emission = 0.8f, parent = g)
            }
        }
        return g
    }
}
