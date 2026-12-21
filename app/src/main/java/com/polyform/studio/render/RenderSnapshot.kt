package com.polyform.studio.render

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.scene.Environment

class RenderItem(
    val mesh: Mesh,
    val model: FloatArray,
    val color: Int,
    val metallic: Float,
    val roughness: Float,
    val emission: Float,
    val texturePath: String?,
    val uvScale: Float,
    val smooth: Boolean,
    val selected: Boolean,
    val unlit: Boolean = false,
    val exportable: Boolean = true, // helpers (lights/cameras) are hidden in final renders
)

class RenderLight(val position: Vec3, val direction: Vec3, val color: Int, val intensity: Float, val range: Float, val spot: Boolean, val spotAngle: Float)

class EditOverlay(val mesh: Mesh, val model: FloatArray, val selected: IntArray)

class BrushCursor(val center: Vec3, val normal: Vec3, val radius: Float)

class RenderSnapshot(
    val items: List<RenderItem> = emptyList(),
    val lights: List<RenderLight> = emptyList(),
    val env: Environment = Environment(),
    val edit: EditOverlay? = null,
    val cursor: BrushCursor? = null,
)
