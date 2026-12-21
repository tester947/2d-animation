package com.polyform.studio.core.scene

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.PrimitiveType
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

@Serializable
data class Transform(
    val position: Vec3 = Vec3.ZERO,
    val rotation: Vec3 = Vec3.ZERO, // Euler degrees, applied Y * X * Z
    val scale: Vec3 = Vec3.ONE,
)

@Serializable
data class MaterialData(
    val baseColor: Int = 0xFFB8BCC8.toInt(), // ARGB
    val metallic: Float = 0f,
    val roughness: Float = 0.5f,
    val emission: Float = 0f,
    val texture: String? = null, // file name inside project textures/
    val uvScale: Float = 1f,
    val name: String = "Material",
)

@Serializable
enum class ObjectKind { MESH, POINT_LIGHT, SPOT_LIGHT, CAMERA, GROUP }

@Serializable
data class Keyframe(val frame: Int, val transform: Transform)

@Serializable
data class SceneObject(
    val id: String = newId(),
    val name: String,
    val kind: ObjectKind = ObjectKind.MESH,
    val primitive: PrimitiveType? = null, // how the mesh was created (informational)
    val meshId: String? = null,           // key in the mesh store; null for lights/cameras/groups
    val parentId: String? = null,
    val transform: Transform = Transform(),
    val material: MaterialData = MaterialData(),
    val visible: Boolean = true,
    val smoothShading: Boolean = true,
    val keyframes: List<Keyframe> = emptyList(),
    // Light
    val lightColor: Int = 0xFFFFF1DC.toInt(),
    val lightIntensity: Float = 8f,
    val lightRange: Float = 12f,
    val spotAngle: Float = 35f,
    // Camera
    val fov: Float = 50f,
) {
    val isLight get() = kind == ObjectKind.POINT_LIGHT || kind == ObjectKind.SPOT_LIGHT
}

@Serializable
data class Environment(
    val sunAzimuth: Float = 40f,
    val sunElevation: Float = 50f,
    val sunIntensity: Float = 2.6f,
    val sunColor: Int = 0xFFFFF4E5.toInt(),
    val ambient: Float = 0.45f,
    val skyTop: Int = 0xFF2B3350.toInt(),
    val skyBottom: Int = 0xFF101219.toInt(),
    val showGrid: Boolean = true,
    val exposure: Float = 1f,
)

@Serializable
data class AnimationSettings(val fps: Int = 24, val endFrame: Int = 120, val easing: Boolean = true)

@Serializable
data class Scene(
    val objects: List<SceneObject> = emptyList(),
    val environment: Environment = Environment(),
    val animation: AnimationSettings = AnimationSettings(),
    val activeCameraId: String? = null,
    /** Scene plan JSON (schema 1.0) when this project is an AI cartoon; edits regenerate from it. */
    val cartoon: String? = null,
) {
    fun byId(id: String?) = objects.firstOrNull { it.id == id }
    fun children(id: String) = objects.filter { it.parentId == id }
    fun descendants(id: String): List<SceneObject> = children(id).flatMap { listOf(it) + descendants(it.id) }
}

@Serializable
data class ProjectMeta(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val objectCount: Int = 0,
    val triangleCount: Int = 0,
)

@Serializable
data class ProjectFile(
    val format: Int = 1,
    val meta: ProjectMeta,
    val scene: Scene,
)
