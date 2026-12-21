package com.polyform.studio.ai.cartoon

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.PrimitiveType.*
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.editor.SceneBuilder

/** Backgrounds. Characters act around the origin; the camera usually looks toward -Z. */
internal object CartoonSets {
    private fun c(v: Long) = v.toInt()

    private fun tree(b: SceneBuilder, at: Vec3, g: SceneObject, size: Float = 1f) {
        b.part("Tree trunk", CYLINDER, at + Vec3(0f, 0.9f * size, 0f), Vec3(0.32f, 1.8f, 0.32f) * size, color = c(0xFF7A5230), roughness = 0.9f, parent = g)
        b.part("Tree top", ICOSPHERE, at + Vec3(0f, 2.6f * size, 0f), Vec3(2.2f, 2.3f, 2.2f) * size, color = c(0xFF4C9A3F), roughness = 0.85f, parent = g)
        b.part("Tree top", ICOSPHERE, at + Vec3(0.5f, 3.3f * size, 0.2f), Vec3(1.4f, 1.4f, 1.4f) * size, color = c(0xFF5DAE4B), roughness = 0.85f, parent = g)
    }

    private fun hill(b: SceneBuilder, at: Vec3, s: Vec3, g: SceneObject) =
        b.part("Hill", SPHERE, at, s, color = c(0xFF7DBB5A), roughness = 1f, parent = g)

    fun village(b: SceneBuilder, night: Boolean) {
        val g = b.group("Village farm")
        b.part("Ground", CUBE, Vec3(0f, -0.05f, 0f), Vec3(120f, 0.1f, 80f), color = c(0xFF79B04F), roughness = 1f, parent = g)
        b.part("Dirt path", CUBE, Vec3(0f, 0.005f, 0.5f), Vec3(60f, 0.02f, 2.6f), color = c(0xFFC9A46A), roughness = 1f, parent = g)
        // Crop rows with tomato plants
        for (row in 0 until 4) {
            val z = -3.2f - row * 1.1f
            b.part("Crop row", CUBE, Vec3(-1f, 0.06f, z), Vec3(9f, 0.14f, 0.55f), color = c(0xFF6B4A2E), roughness = 1f, parent = g)
            var x = -5f
            while (x <= 3f) {
                b.part("Plant", ICOSPHERE, Vec3(x, 0.38f, z), Vec3(0.5f, 0.55f, 0.5f), color = c(0xFF3F8F3A), roughness = 0.9f, parent = g)
                if ((x * 10).toInt() % 3 == 0) b.part("Ripe tomato", SPHERE, Vec3(x + 0.18f, 0.32f, z + 0.2f), Vec3.ONE * 0.12f, color = c(0xFFE0301E), roughness = 0.3f, parent = g)
                x += 0.9f
            }
        }
        // Barn
        b.part("Barn", CUBE, Vec3(7.5f, 1.6f, -7f), Vec3(4.4f, 3.2f, 3.6f), color = c(0xFFB23A2E), roughness = 0.85f, parent = g)
        b.part("Barn roof", PYRAMID, Vec3(7.5f, 3.9f, -7f), Vec3(4.8f, 1.5f, 3.9f), color = c(0xFF5A3A2A), roughness = 0.9f, parent = g)
        b.part("Barn door", CUBE, Vec3(7.5f, 0.9f, -5.17f), Vec3(1.5f, 1.8f, 0.05f), color = c(0xFFF2E6D0), parent = g)
        // Fence
        var fx = -12f
        while (fx <= 12f) { b.part("Fence post", CUBE, Vec3(fx, 0.45f, -1.6f), Vec3(0.1f, 0.9f, 0.1f), color = c(0xFFD9B98A), parent = g); fx += 1.5f }
        for (y in listOf(0.35f, 0.7f)) b.part("Fence rail", CUBE, Vec3(0f, y, -1.6f), Vec3(24f, 0.07f, 0.05f), color = c(0xFFD9B98A), parent = g)
        // Hay bales, trees, hills
        b.part("Hay bale", CYLINDER, Vec3(-4.2f, 0.45f, 1.9f), Vec3(0.9f, 1f, 0.9f), Vec3(0f, 0f, 90f), c(0xFFE8C766), roughness = 1f, parent = g)
        b.part("Hay bale", CYLINDER, Vec3(-5.3f, 0.45f, 2.3f), Vec3(0.9f, 1f, 0.9f), Vec3(0f, 0f, 90f), c(0xFFE8C766), roughness = 1f, parent = g)
        tree(b, Vec3(-8f, 0f, -6f), g, 1.2f); tree(b, Vec3(-11f, 0f, -3f), g); tree(b, Vec3(12f, 0f, -4f), g)
        hill(b, Vec3(-10f, -3f, -28f), Vec3(40f, 10f, 14f), g); hill(b, Vec3(18f, -4f, -30f), Vec3(46f, 12f, 16f), g)
        if (!night) for (x in listOf(-14f, 6f, 20f)) b.part("Cloud", SPHERE, Vec3(x, 11f, -26f), Vec3(5f, 1.6f, 2f), color = c(0xFFFFFFFF), roughness = 1f, emission = 0.3f, parent = g)
    }

    fun city(b: SceneBuilder, night: Boolean) {
        val g = b.group("City street")
        b.part("Sidewalk", CUBE, Vec3(0f, 0.05f, 0f), Vec3(60f, 0.1f, 6f), color = c(0xFFBDB8AE), roughness = 0.9f, parent = g)
        b.part("Road", CUBE, Vec3(0f, -0.02f, 6f), Vec3(60f, 0.06f, 6f), color = c(0xFF34373D), roughness = 0.9f, parent = g)
        for (x in -28..28 step 4) b.part("Lane mark", CUBE, Vec3(x.toFloat(), 0.015f, 6f), Vec3(2f, 0.02f, 0.15f), color = c(0xFFF2F2F2), parent = g)
        val palette = listOf(0xFFCC7A5C, 0xFF8DA6C4, 0xFFE3C58F, 0xFF9C8FB8, 0xFFB5B9BE, 0xFF7FA38A).map { it.toInt() }
        var x = -24f; var i = 0
        while (x < 24f) {
            val w = 4f + (i * 37 % 4); val h = 5f + (i * 53 % 9)
            b.part("Building", CUBE, Vec3(x + w / 2f, h / 2f, -5.5f), Vec3(w, h, 5f), color = palette[i % palette.size], roughness = 0.85f, parent = g)
            b.part("Shop window", CUBE, Vec3(x + w / 2f, 1.3f, -2.97f), Vec3(w * 0.6f, 1.4f, 0.05f), color = if (night) c(0xFFFFD27A) else c(0xFF9CC3E6), roughness = 0.1f, emission = if (night) 0.9f else 0.05f, parent = g)
            b.part("Awning", CUBE, Vec3(x + w / 2f, 2.3f, -2.6f), Vec3(w * 0.75f, 0.08f, 0.8f), Vec3(12f, 0f, 0f), if (i % 2 == 0) c(0xFFE53935) else c(0xFF1E88E5), parent = g)
            var wy = 3.6f
            while (wy < h - 0.8f) {
                b.part("Window", CUBE, Vec3(x + w / 2f, wy, -2.97f), Vec3(w * 0.7f, 0.8f, 0.05f), color = if (night) c(0xFFFFD27A) else c(0xFF9CC3E6), roughness = 0.15f, emission = if (night) 0.8f else 0f, parent = g)
                wy += 1.8f
            }
            x += w + 0.4f; i++
        }
        for (lx in listOf(-8f, 0f, 8f)) {
            b.part("Lamp post", CYLINDER, Vec3(lx + 3f, 2.2f, 2.6f), Vec3(0.12f, 4.4f, 0.12f), color = c(0xFF3A3D44), metallic = 0.7f, parent = g)
            b.part("Lamp", SPHERE, Vec3(lx + 3f, 4.45f, 2.6f), Vec3.ONE * 0.35f, color = c(0xFFFFE7B0), emission = if (night) 1.4f else 0.2f, parent = g)
        }
    }

    fun park(b: SceneBuilder, night: Boolean) {
        val g = b.group("Park")
        b.part("Grass", CUBE, Vec3(0f, -0.05f, 0f), Vec3(120f, 0.1f, 80f), color = c(0xFF5D9A45), roughness = 1f, parent = g)
        b.part("Path", CUBE, Vec3(0f, 0.005f, 0.6f), Vec3(60f, 0.02f, 2.4f), color = c(0xFFCDB58C), roughness = 1f, parent = g)
        for (i in 0 until 9) tree(b, Vec3(-16f + i * 4f, 0f, if (i % 2 == 0) -5f else -8.5f), g, if (i % 3 == 0) 1.2f else 1f)
        b.part("Bench seat", CUBE, Vec3(3.2f, 0.45f, -1.8f), Vec3(1.8f, 0.1f, 0.5f), color = c(0xFF8B5A2B), parent = g)
        b.part("Bench back", CUBE, Vec3(3.2f, 0.8f, -2.05f), Vec3(1.8f, 0.5f, 0.08f), color = c(0xFF8B5A2B), parent = g)
        for (x in listOf(2.5f, 3.9f)) b.part("Bench leg", CUBE, Vec3(x, 0.22f, -1.8f), Vec3(0.08f, 0.45f, 0.45f), color = c(0xFF3A3D44), parent = g)
        listOf(Vec3(-3f, 0.12f, -2f) to c(0xFFE91E63), Vec3(-2.5f, 0.12f, -2.4f) to c(0xFFFFEB3B), Vec3(-3.4f, 0.12f, -2.6f) to c(0xFF9C27B0))
            .forEach { (p, col) -> b.part("Flower bush", SPHERE, p, Vec3(0.6f, 0.3f, 0.6f), color = col, parent = g) }
        hill(b, Vec3(0f, -4f, -32f), Vec3(70f, 12f, 16f), g)
        if (night) b.part("Moon", SPHERE, Vec3(-10f, 14f, -30f), Vec3.ONE * 2f, color = c(0xFFFFF6D5), emission = 1.5f, parent = g)
    }

    fun room(b: SceneBuilder, night: Boolean) {
        val g = b.group("Home room")
        b.part("Floor", CUBE, Vec3(0f, -0.05f, 0f), Vec3(14f, 0.1f, 12f), color = c(0xFFB98552), roughness = 0.7f, parent = g)
        b.part("Rug", CYLINDER, Vec3(0f, 0.01f, 0.5f), Vec3(4.5f, 0.02f, 3f), color = c(0xFF5C6BC0), roughness = 1f, parent = g)
        b.part("Back wall", CUBE, Vec3(0f, 2.5f, -4f), Vec3(14f, 5f, 0.2f), color = c(0xFFF3E3C3), roughness = 0.95f, parent = g)
        b.part("Left wall", CUBE, Vec3(-7f, 2.5f, 1f), Vec3(0.2f, 5f, 10f), color = c(0xFFEBD7B0), roughness = 0.95f, parent = g)
        b.part("Right wall", CUBE, Vec3(7f, 2.5f, 1f), Vec3(0.2f, 5f, 10f), color = c(0xFFEBD7B0), roughness = 0.95f, parent = g)
        b.part("Window", CUBE, Vec3(-2.5f, 2.6f, -3.88f), Vec3(2.2f, 1.6f, 0.05f), color = if (night) c(0xFF1A2238) else c(0xFFAEDCF5), emission = if (night) 0f else 0.5f, parent = g)
        b.part("Window frame", CUBE, Vec3(-2.5f, 2.6f, -3.86f), Vec3(0.08f, 1.6f, 0.06f), color = c(0xFFFFFFFF), parent = g)
        b.part("Board", CUBE, Vec3(2.6f, 2.4f, -3.87f), Vec3(2.6f, 1.4f, 0.05f), color = c(0xFF2E5E4E), roughness = 0.8f, parent = g)
        b.part("Shelf", CUBE, Vec3(5.6f, 1.6f, -3.6f), Vec3(1.6f, 0.08f, 0.5f), color = c(0xFF8B5A2B), parent = g)
        listOf(0xFFE53935, 0xFF1E88E5, 0xFF43A047, 0xFFFDD835).forEachIndexed { i, col ->
            b.part("Book", CUBE, Vec3(5.1f + i * 0.25f, 1.85f, -3.6f), Vec3(0.18f, 0.42f, 0.32f), color = col.toInt(), parent = g)
        }
        b.part("Plant pot", CYLINDER, Vec3(-5.6f, 0.3f, -3.2f), Vec3(0.5f, 0.6f, 0.5f), color = c(0xFFC0623A), parent = g)
        b.part("Plant", ICOSPHERE, Vec3(-5.6f, 1.1f, -3.2f), Vec3(1f, 1.2f, 1f), color = c(0xFF3F8F3A), parent = g)
        b.light("Ceiling light", Vec3(0f, 4.2f, 0.5f), c(0xFFFFE6C0), if (night) 22f else 10f, g)
    }

    fun beach(b: SceneBuilder, night: Boolean) {
        val g = b.group("Beach")
        b.part("Sand", CUBE, Vec3(0f, -0.05f, 4f), Vec3(120f, 0.1f, 40f), color = c(0xFFEBD5A4), roughness = 1f, parent = g)
        b.part("Sea", CUBE, Vec3(0f, -0.07f, -22f), Vec3(120f, 0.1f, 40f), color = c(0xFF2E86C1), metallic = 0.1f, roughness = 0.08f, parent = g)
        b.part("Foam", CUBE, Vec3(0f, -0.03f, -2.1f), Vec3(120f, 0.04f, 0.5f), color = c(0xFFFFFFFF), roughness = 0.6f, parent = g)
        for (x in listOf(-6f, 6.5f)) {
            b.part("Palm trunk", CYLINDER, Vec3(x, 2.2f, -0.5f), Vec3(0.32f, 4.4f, 0.32f), Vec3(0f, 0f, 8f), c(0xFF8B6A3B), parent = g)
            for (a in 0 until 5) b.part("Palm leaf", SPHERE, Vec3(x - 0.3f, 4.4f, -0.5f), Vec3(2.6f, 0.12f, 0.6f), Vec3(0f, a * 72f, -18f), c(0xFF3E8E41), parent = g)
        }
        b.part("Umbrella pole", CYLINDER, Vec3(3f, 1.1f, 1.5f), Vec3(0.06f, 2.2f, 0.06f), color = c(0xFFEEEEEE), parent = g)
        b.part("Umbrella", CONE, Vec3(3f, 2.3f, 1.5f), Vec3(2.4f, 0.6f, 2.4f), color = c(0xFFE53935), parent = g)
        b.part("Sun", SPHERE, Vec3(14f, 12f, -40f), Vec3.ONE * 3f, color = if (night) c(0xFFFFF6D5) else c(0xFFFFE082), emission = 1.5f, parent = g)
    }
}
