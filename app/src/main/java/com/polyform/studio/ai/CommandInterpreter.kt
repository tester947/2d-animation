package com.polyform.studio.ai

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.PrimitiveType
import com.polyform.studio.core.scene.Environment
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.editor.TemplateKind

enum class MaterialPreset(val metallic: Float, val roughness: Float, val emission: Float = 0f) {
    METAL(1f, 0.3f), CHROME(1f, 0.08f), GOLD(1f, 0.25f), GLOSSY(0f, 0.12f), MATTE(0f, 0.9f), RUBBER(0f, 0.95f), PLASTIC(0f, 0.4f), GLOW(0f, 0.5f, 1f),
}

enum class AnimationKind { SPIN, BOUNCE, FLOAT, PULSE, WOBBLE }

/** Safe, predefined operations the assistant is allowed to perform on the scene. */
interface StudioActions {
    fun addPrimitive(type: PrimitiveType, color: Int?, scale: Float, material: MaterialPreset?, offset: Vec3): String
    fun addTemplate(kind: TemplateKind, color: Int?, scale: Float, offset: Vec3): String
    fun addLight(spot: Boolean): String
    fun addCamera(): String
    fun selected(): SceneObject?
    fun updateSelected(f: (SceneObject) -> SceneObject): Boolean
    fun deleteSelected(): Boolean
    fun clearScene()
    fun duplicateSelected(): String?
    fun selectByName(name: String): SceneObject?
    fun updateEnvironment(f: (Environment) -> Environment)
    fun animateSelected(kind: AnimationKind): Boolean
    fun meshOperation(op: String): Boolean
}

/**
 * Offline natural-language command interpreter. It does not need a model download:
 * it maps everyday phrases onto [StudioActions], so it is fast, private and never edits
 * anything outside the scene. A quantized on-device LLM can later be plugged in to
 * produce the same action calls for open-ended prompts.
 */
class CommandInterpreter(private val actions: StudioActions) {

    companion object {
        val COLORS = linkedMapOf(
            "light blue" to 0xFF64B5F6.toInt(), "dark blue" to 0xFF1A3A8A.toInt(), "light green" to 0xFF9CCC65.toInt(), "dark green" to 0xFF1B5E20.toInt(),
            "dark grey" to 0xFF424242.toInt(), "dark gray" to 0xFF424242.toInt(), "light grey" to 0xFFCFD3D8.toInt(), "light gray" to 0xFFCFD3D8.toInt(),
            "red" to 0xFFE53935.toInt(), "green" to 0xFF43A047.toInt(), "blue" to 0xFF1E88E5.toInt(), "yellow" to 0xFFFDD835.toInt(),
            "orange" to 0xFFFB8C00.toInt(), "purple" to 0xFF8E24AA.toInt(), "violet" to 0xFF7E57C2.toInt(), "pink" to 0xFFF06292.toInt(),
            "white" to 0xFFF5F5F5.toInt(), "black" to 0xFF1C1C1E.toInt(), "grey" to 0xFF9E9E9E.toInt(), "gray" to 0xFF9E9E9E.toInt(),
            "brown" to 0xFF795548.toInt(), "cyan" to 0xFF00BCD4.toInt(), "teal" to 0xFF009688.toInt(), "gold" to 0xFFFFC53D.toInt(),
            "golden" to 0xFFFFC53D.toInt(), "silver" to 0xFFC9CDD3.toInt(), "navy" to 0xFF1A237E.toInt(), "lime" to 0xFFC0CA33.toInt(),
            "magenta" to 0xFFD81B60.toInt(), "beige" to 0xFFE8D8B8.toInt(), "maroon" to 0xFF800020.toInt(), "turquoise" to 0xFF1DE9B6.toInt(),
        )
        private val NUMBERS = mapOf("a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "couple" to 2, "few" to 3, "several" to 4)
        private val PRIMS = listOf(
            listOf("ico sphere", "icosphere") to PrimitiveType.ICOSPHERE,
            listOf("cube", "box", "block", "crate", "square") to PrimitiveType.CUBE,
            listOf("sphere", "ball", "orb", "globe") to PrimitiveType.SPHERE,
            listOf("cylinder", "tube", "pipe", "pillar", "column", "can") to PrimitiveType.CYLINDER,
            listOf("cone", "spike") to PrimitiveType.CONE,
            listOf("torus", "ring") to PrimitiveType.TORUS,
            listOf("plane", "floor", "ground") to PrimitiveType.PLANE,
            listOf("pyramid") to PrimitiveType.PYRAMID,
            listOf("capsule", "pill") to PrimitiveType.CAPSULE,
        )
        val SUGGESTIONS = listOf(
            "A kid walking on the city road, suddenly a bus came", "A robot waving on the beach at sunset",
            "Create a red sports bike", "Add 3 blue metal spheres", "Make it gold", "Make it spin",
            "Build a house", "Sunset lighting", "Move it up 2", "Make it bigger", "Add a spot light", "Duplicate it",
        )
    }

    fun execute(input: String): List<String> {
        val text = input.lowercase().replace(Regex("[!?,]"), " ").trim()
        if (text.isBlank()) return listOf("Tell me what to create or change, for example \"create a red sports bike\".")
        val commands = text.split(Regex("\\s+(?:and then|then|and also|also)\\s+|[.;]|\\s+and\\s+(?=(?:add|create|make|build|move|rotate|scale|paint|color|colour|delete|remove|duplicate|animate|spin|set|turn)\\b)"))
            .map { it.trim() }.filter { it.isNotEmpty() }
        return commands.map { runOne(it) }
    }

    private fun has(t: String, vararg words: String) = words.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(t) }
    private fun color(t: String) = COLORS.entries.firstOrNull { has(t, it.key) }?.value
    private fun numbers(t: String) = Regex("-?\\d+(?:\\.\\d+)?").findAll(t).map { it.value.toFloat() }.toList()
    private fun count(t: String): Int {
        Regex("\\b(\\d+)\\b").find(t)?.let { return it.groupValues[1].toInt().coerceIn(1, 25) }
        return NUMBERS.entries.firstOrNull { has(t, it.key) && it.value > 1 }?.value ?: 1
    }
    private fun sizeOf(t: String) = when {
        has(t, "tiny") -> 0.35f; has(t, "small", "little", "mini") -> 0.6f
        has(t, "huge", "giant", "massive", "enormous") -> 2.5f; has(t, "big", "large") -> 1.6f
        else -> 1f
    }
    private fun material(t: String) = when {
        has(t, "chrome", "mirror") -> MaterialPreset.CHROME
        has(t, "gold", "golden") -> MaterialPreset.GOLD
        has(t, "metal", "metallic", "steel", "iron", "silver") -> MaterialPreset.METAL
        has(t, "glowing", "glow", "neon", "emissive", "light up") -> MaterialPreset.GLOW
        has(t, "glossy", "shiny", "polished") -> MaterialPreset.GLOSSY
        has(t, "rubber") -> MaterialPreset.RUBBER
        has(t, "matte", "rough", "clay") -> MaterialPreset.MATTE
        has(t, "plastic") -> MaterialPreset.PLASTIC
        else -> null
    }
    private fun axisOf(t: String) = when { has(t, "x", "x axis", "x-axis") -> 0; has(t, "z", "z axis", "z-axis") -> 2; else -> 1 }

    private fun runOne(t: String): String {
        when {
            has(t, "help", "what can you do", "commands") -> return "I can create objects (\"add 3 red cubes\", \"build a robot\"), change the selection (\"make it gold\", \"move it up 2\", \"rotate 45\", \"make it bigger\"), animate (\"make it spin\", \"bounce\"), set lighting (\"sunset\", \"night\", \"studio\") and more."
            has(t, "undo") -> return "Use the undo button at the top to step back."
            has(t, "clear scene", "clear everything", "delete everything", "remove everything", "delete all", "remove all", "new scene", "empty scene") -> { actions.clearScene(); return "Cleared the scene." }
        }
        lighting(t)?.let { return it }

        val creating = has(t, "create", "add", "make a", "make an", "make some", "make two", "make three", "build", "generate", "spawn", "insert", "place", "give me", "draw", "model")
        if (creating || (startsWithNoun(t) && !has(t, "it", "this", "that", "selected"))) create(t)?.let { return it }

        if (has(t, "delete", "remove", "erase", "destroy")) {
            return if (actions.deleteSelected()) "Deleted the selected object." else "Select an object first, then ask me to delete it."
        }
        if (has(t, "duplicate", "copy", "clone")) {
            val n = count(t); var last: String? = null
            repeat(n) { last = actions.duplicateSelected() ?: return "Select an object to duplicate." }
            return if (n == 1) "Duplicated it." else "Made $n copies."
        }
        if (has(t, "select")) {
            val name = t.substringAfter("select").replace(Regex("\\b(the|a|an|object)\\b"), "").trim()
            val o = actions.selectByName(name) ?: return "I couldn't find an object called \"$name\"."
            return "Selected ${o.name}."
        }
        if (has(t, "spin", "rotate continuously", "turntable")) return animate(AnimationKind.SPIN, "spin")
        if (has(t, "bounce", "jump", "hop")) return animate(AnimationKind.BOUNCE, "bounce")
        if (has(t, "float", "hover", "levitate")) return animate(AnimationKind.FLOAT, "float")
        if (has(t, "pulse", "breathe", "throb")) return animate(AnimationKind.PULSE, "pulse")
        if (has(t, "wobble", "shake", "wiggle")) return animate(AnimationKind.WOBBLE, "wobble")
        if (has(t, "subdivide")) return if (actions.meshOperation("subdivide")) "Subdivided the mesh." else "Select a mesh first."
        if (has(t, "smooth")) return if (actions.meshOperation("smooth")) "Smoothed the mesh." else "Select a mesh first."
        if (has(t, "flat shading", "shade flat")) return if (actions.meshOperation("flat")) "Switched to flat shading." else "Select a mesh first."
        if (has(t, "hide")) return if (actions.updateSelected { it.copy(visible = false) }) "Hidden." else "Select an object first."
        if (has(t, "show", "unhide")) return if (actions.updateSelected { it.copy(visible = true) }) "Visible again." else "Select an object first."
        if (has(t, "rename", "call it", "name it")) {
            val name = t.substringAfter(if (has(t, "rename")) " to " else if (has(t, "call it")) "call it" else "name it").trim().replaceFirstChar { it.uppercase() }
            return if (name.isNotBlank() && actions.updateSelected { it.copy(name = name) }) "Renamed to $name." else "Select an object first."
        }
        if (has(t, "move", "shift", "push", "raise", "lower", "lift", "drop")) return move(t)
        if (has(t, "rotate", "turn", "tilt", "flip")) return rotate(t)
        if (has(t, "scale", "resize", "bigger", "smaller", "larger", "shrink", "grow", "enlarge", "double", "half", "taller", "shorter", "wider", "thinner")) return scale(t)

        val c = color(t); val m = material(t)
        if (c != null || m != null) {
            val ok = actions.updateSelected { o ->
                var mat = o.material
                if (c != null) mat = mat.copy(baseColor = c)
                if (m != null) mat = mat.copy(metallic = m.metallic, roughness = m.roughness, emission = m.emission)
                if (o.isLight && c != null) o.copy(lightColor = c, material = mat) else o.copy(material = mat)
            }
            return if (ok) "Updated the material." else "Select an object first, then tell me how it should look."
        }
        return "I didn't understand \"$t\". Try \"add a blue sphere\", \"make it gold\" or \"build a house\". Say \"help\" for more."
    }

    private fun startsWithNoun(t: String): Boolean {
        val words = t.split(" ")
        return words.any { w -> PRIMS.any { (k, _) -> k.contains(w) } || TemplateKind.entries.any { it.keywords.contains(w) } } && words.size <= 6
    }

    private fun create(t: String): String? {
        val c = color(t); val size = sizeOf(t); val mat = material(t); val n = count(t)
        if (has(t, "spot light", "spotlight", "spot")) { actions.addLight(true); return "Added a spot light." }
        if (has(t, "point light", "light bulb", "light source") || (has(t, "light") && !has(t, "lighting", "lamp"))) { actions.addLight(false); return "Added a point light." }
        if (has(t, "camera")) { actions.addCamera(); return "Added a camera at the current view." }
        val template = TemplateKind.entries.firstOrNull { k -> k.keywords.any { has(t, it) } }
        if (template != null) {
            repeat(n) { i -> actions.addTemplate(template, c, size, Vec3((i - (n - 1) / 2f) * 3.2f * size, 0f, 0f)) }
            return "Built ${if (n > 1) "$n ${template.label.lowercase()}s" else "a ${template.label.lowercase()}"} from parts. Tap a part to select the whole model, tap again to select just that part."
        }
        val prim = PRIMS.firstOrNull { (keys, _) -> keys.any { has(t, it) || has(t, it + "s") || has(t, it + "es") } }?.second ?: return null
        repeat(n) { i -> actions.addPrimitive(prim, c, size, mat, Vec3((i - (n - 1) / 2f) * 1.5f * size, 0f, 0f)) }
        val what = prim.label.lowercase()
        return if (n > 1) "Added $n ${what}s." else "Added a $what."
    }

    private fun lighting(t: String): String? {
        val wants = has(t, "lighting", "light", "scene", "mood", "environment", "sky", "make it", "set") || t.split(" ").size <= 2
        if (!wants) return null
        val preset = when {
            has(t, "sunset", "golden hour", "evening", "dusk") -> Environment(sunAzimuth = 250f, sunElevation = 12f, sunIntensity = 2.6f, sunColor = 0xFFFFB070.toInt(), ambient = 0.5f, skyTop = 0xFF3A2C5A.toInt(), skyBottom = 0xFFE07A4F.toInt())
            has(t, "night", "moonlight", "dark") -> Environment(sunAzimuth = 120f, sunElevation = 35f, sunIntensity = 0.6f, sunColor = 0xFF9FB4FF.toInt(), ambient = 0.25f, skyTop = 0xFF05070F.toInt(), skyBottom = 0xFF141A2E.toInt())
            has(t, "daylight", "day", "sunny", "noon", "outdoor") -> Environment(sunAzimuth = 30f, sunElevation = 60f, sunIntensity = 3.2f, sunColor = 0xFFFFF8EE.toInt(), ambient = 0.6f, skyTop = 0xFF4A90E2.toInt(), skyBottom = 0xFFCFE6FF.toInt())
            has(t, "studio", "neutral", "default lighting") -> Environment()
            else -> null
        } ?: return null
        actions.updateEnvironment { preset.copy(showGrid = it.showGrid, exposure = it.exposure) }
        return "Changed the lighting."
    }

    private fun animate(kind: AnimationKind, word: String) =
        if (actions.animateSelected(kind)) "Added a $word animation. Press play on the timeline to watch it." else "Select an object to animate."

    private fun amount(t: String, default: Float) = numbers(t).firstOrNull() ?: when { has(t, "a lot", "far") -> default * 3; has(t, "a bit", "slightly", "little") -> default * 0.4f; else -> default }

    private fun move(t: String): String {
        val nums = numbers(t)
        if (has(t, "to") && nums.size >= 3) {
            val p = Vec3(nums[0], nums[1], nums[2])
            return if (actions.updateSelected { o -> o.copy(transform = o.transform.copy(position = p)) }) "Moved to (${p.x}, ${p.y}, ${p.z})." else "Select an object first."
        }
        if (has(t, "center", "origin")) return if (actions.updateSelected { o -> o.copy(transform = o.transform.copy(position = Vec3.ZERO)) }) "Moved to the origin." else "Select an object first."
        val d = amount(t, 1f)
        val delta = when {
            has(t, "up", "raise", "lift", "higher") -> Vec3(0f, d, 0f)
            has(t, "down", "lower", "drop") -> Vec3(0f, -d, 0f)
            has(t, "left") -> Vec3(-d, 0f, 0f)
            has(t, "right") -> Vec3(d, 0f, 0f)
            has(t, "forward", "front", "closer", "toward") -> Vec3(0f, 0f, d)
            has(t, "back", "backward", "away", "behind") -> Vec3(0f, 0f, -d)
            else -> return "Which way? Say up, down, left, right, forward or back."
        }
        return if (actions.updateSelected { o -> o.copy(transform = o.transform.copy(position = o.transform.position + delta)) }) "Moved it." else "Select an object first."
    }

    private fun rotate(t: String): String {
        val deg = if (has(t, "flip", "upside down")) 180f else numbers(t).firstOrNull() ?: if (has(t, "around", "half")) 180f else 45f
        val axis = if (has(t, "flip", "upside down")) 0 else axisOf(t)
        val sign = if (has(t, "left", "counter", "anticlockwise", "anti-clockwise")) -1f else 1f
        return if (actions.updateSelected { o ->
                val r = o.transform.rotation
                o.copy(transform = o.transform.copy(rotation = r.with(axis, r[axis] + deg * sign)))
            }) "Rotated ${deg.toInt()}°." else "Select an object first."
    }

    private fun scale(t: String): String {
        val n = numbers(t).firstOrNull()
        val f = when {
            n != null && has(t, "scale", "resize", "times", "x") -> n
            has(t, "double", "twice") -> 2f
            has(t, "half") -> 0.5f
            has(t, "bigger", "larger", "grow", "enlarge", "taller", "wider") -> if (has(t, "much", "lot")) 2f else 1.3f
            has(t, "smaller", "shrink", "shorter", "thinner") -> if (has(t, "much", "lot")) 0.5f else 0.75f
            n != null -> n
            else -> 1.3f
        }.coerceIn(0.01f, 100f)
        val axis = when { has(t, "taller", "shorter") -> 1; has(t, "wider", "thinner") -> 0; else -> -1 }
        return if (actions.updateSelected { o ->
                val s = o.transform.scale
                o.copy(transform = o.transform.copy(scale = if (axis < 0) s * f else s.with(axis, s[axis] * f)))
            }) "Scaled by ${"%.2f".format(f).trimEnd('0').trimEnd('.')}." else "Select an object first."
    }
}
