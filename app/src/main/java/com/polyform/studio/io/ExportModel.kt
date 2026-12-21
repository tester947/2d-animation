package com.polyform.studio.io

import com.polyform.studio.core.math.Mat4
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.scene.Keyframe
import com.polyform.studio.core.scene.MaterialData
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.Scene
import com.polyform.studio.core.scene.SceneMath
import com.polyform.studio.core.scene.Transform

/** Format-neutral description of what gets exported. */
class ExportNode(
    val name: String,
    val mesh: Mesh?,
    val local: Transform,
    val world: FloatArray,
    val parent: Int,
    val material: MaterialData,
    val texturePng: ByteArray?,
    val keyframes: List<Keyframe>,
)

class ExportScene(val nodes: List<ExportNode>, val fps: Int)

object ExportBuilder {
    /** Mesh and group nodes only; lights and cameras are editor helpers and are not exported. */
    fun build(scene: Scene, meshes: Map<String, Mesh>, frame: Float, textureLoader: (String) -> ByteArray?, onlyIds: Set<String>? = null): ExportScene {
        val world = SceneMath.worldMatrices(scene, frame)
        val objs = scene.objects.filter {
            (it.kind == ObjectKind.MESH || it.kind == ObjectKind.GROUP) && SceneMath.isVisible(scene, it) &&
                (onlyIds == null || it.id in onlyIds)
        }
        val index = objs.mapIndexed { i, o -> o.id to i }.toMap()
        val nodes = objs.map { o ->
            val parentIdx = o.parentId?.let { index[it] } ?: -1
            // If the parent is not exported, bake the parent's transform into this node's local transform.
            val local = if (parentIdx == -1 && o.parentId != null) decompose(world[o.id] ?: Mat4.identity(), o) else SceneMathEval.local(scene, o, frame)
            ExportNode(
                name = o.name,
                mesh = o.meshId?.let { meshes[it] },
                local = local,
                world = world[o.id] ?: Mat4.identity(),
                parent = parentIdx,
                material = o.material,
                texturePng = o.material.texture?.let(textureLoader),
                keyframes = if (parentIdx == -1 && o.parentId != null) emptyList() else o.keyframes,
            )
        }
        return ExportScene(nodes, scene.animation.fps)
    }

    private fun decompose(m: FloatArray, o: com.polyform.studio.core.scene.SceneObject): Transform {
        // Only used for orphaned children; keep the object's own rotation/scale and use the world translation.
        return o.transform.copy(position = com.polyform.studio.core.math.Vec3(m[12], m[13], m[14]))
    }
}

private object SceneMathEval {
    fun local(scene: Scene, o: com.polyform.studio.core.scene.SceneObject, frame: Float) =
        com.polyform.studio.core.scene.Animator.evaluate(o, frame, scene.animation.easing)
}
