package com.polyform.studio.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.polyform.studio.StudioApp
import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.PrimitiveType
import com.polyform.studio.core.scene.Environment
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.Scene
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.core.scene.Transform
import com.polyform.studio.editor.SceneBuilder
import com.polyform.studio.editor.TemplateKind
import com.polyform.studio.editor.Templates
import kotlinx.coroutines.launch

enum class StartTemplate(val title: String, val subtitle: String) {
    CUBE("Default cube", "Classic starting point"),
    BLANK("Empty scene", "Nothing but the grid"),
    SCULPT("Sculpt clay", "Dense sphere ready to sculpt"),
    CHARACTER("Character base", "Body blockout to refine"),
    BIKE("Sports bike", "Procedural vehicle model"),
    HOUSE("Little house", "Scene with lighting"),
    PRODUCT("Product shot", "Turntable on a studio floor"),
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as StudioApp).repository
    val projects = repo.projects

    init { refresh() }
    fun refresh() = viewModelScope.launch { repo.refresh() }
    fun thumb(id: String) = repo.loadThumb(id)

    fun create(template: StartTemplate, name: String, onCreated: (String) -> Unit) = viewModelScope.launch {
        val b = SceneBuilder()
        var env = Environment()
        when (template) {
            StartTemplate.CUBE -> b.part("Cube", PrimitiveType.CUBE, Vec3(0f, 0.5f, 0f))
            StartTemplate.BLANK -> Unit
            StartTemplate.SCULPT -> b.part("Clay", PrimitiveType.ICOSPHERE, Vec3(0f, 1.2f, 0f), Vec3.ONE * 2f, color = 0xFFC98B6B.toInt(), roughness = 0.65f)
            StartTemplate.CHARACTER -> Templates.build(TemplateKind.CHARACTER, b, null, Vec3.ZERO)
            StartTemplate.BIKE -> Templates.build(TemplateKind.BIKE, b, null, Vec3.ZERO)
            StartTemplate.HOUSE -> {
                b.part("Ground", PrimitiveType.PLANE, Vec3.ZERO, Vec3(6f, 1f, 6f), color = 0xFF5D8C3E.toInt(), roughness = 0.95f)
                Templates.build(TemplateKind.HOUSE, b, null, Vec3.ZERO)
                Templates.build(TemplateKind.TREE, b, null, Vec3(-2.6f, 0f, 1.2f))
                Templates.build(TemplateKind.TREE, b, null, Vec3(2.4f, 0f, -1.5f), 0.8f)
                env = Environment(sunAzimuth = 250f, sunElevation = 18f, sunIntensity = 2.6f, sunColor = 0xFFFFB070.toInt(), ambient = 0.5f, skyTop = 0xFF3A2C5A.toInt(), skyBottom = 0xFFE07A4F.toInt())
            }
            StartTemplate.PRODUCT -> {
                b.part("Floor", PrimitiveType.CYLINDER, Vec3(0f, -0.05f, 0f), Vec3(4f, 0.1f, 4f), color = 0xFF2A2D36.toInt(), roughness = 0.35f)
                b.part("Product", PrimitiveType.TORUS, Vec3(0f, 0.9f, 0f), Vec3.ONE * 1.4f, Vec3(70f, 0f, 0f), color = 0xFFFFC53D.toInt(), metallic = 1f, roughness = 0.2f)
                b.light("Key light", Vec3(2f, 3f, 2f), 0xFFFFF1DC.toInt(), 14f)
                b.light("Rim light", Vec3(-2.5f, 2f, -2f), 0xFF7C5CFF.toInt(), 12f)
                env = Environment(sunIntensity = 1.2f, ambient = 0.35f, skyTop = 0xFF1B1E2B.toInt(), skyBottom = 0xFF0B0C11.toInt(), showGrid = false)
            }
        }
        var objects: List<SceneObject> = b.objects
        if (template == StartTemplate.PRODUCT) {
            val keyed = objects.map { o ->
                if (o.name == "Product") o.copy(keyframes = listOf(
                    com.polyform.studio.core.scene.Keyframe(0, o.transform),
                    com.polyform.studio.core.scene.Keyframe(120, o.transform.copy(rotation = o.transform.rotation + Vec3(0f, 360f, 0f))),
                )) else o
            }
            val cam = SceneObject(name = "Camera", kind = ObjectKind.CAMERA, transform = Transform(Vec3(0f, 2.2f, 5.5f), Vec3(-18f, 0f, 0f)), fov = 40f)
            objects = keyed + cam
            val meta = repo.create(name, Scene(objects = objects, environment = env, activeCameraId = cam.id, animation = com.polyform.studio.core.scene.AnimationSettings(easing = false)), b.meshes)
            onCreated(meta.id); return@launch
        }
        val meta = repo.create(name, Scene(objects = objects, environment = env), b.meshes)
        onCreated(meta.id)
    }

    fun rename(id: String, name: String) = viewModelScope.launch { repo.rename(id, name) }
    fun duplicate(id: String) = viewModelScope.launch { repo.duplicate(id) }
    fun delete(id: String) = viewModelScope.launch { repo.delete(id) }
}
