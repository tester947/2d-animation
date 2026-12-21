package com.polyform.studio.ai

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.PrimitiveType.*
import com.polyform.studio.core.scene.AnimationSettings
import com.polyform.studio.core.scene.Environment
import com.polyform.studio.core.scene.Keyframe
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.core.scene.Transform
import com.polyform.studio.editor.SceneBuilder
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * Offline "scene director": turns a short story prompt such as
 * "a kid walking on the city road, suddenly a bus came" into an animated scene
 * (set, characters with faces and walk cycles, vehicles, lights and camera shots).
 * Everything is built from the app's own procedural assets, so the look is stylized
 * (toy-like), not photorealistic.
 */
object StoryDirector {

    enum class Setting { CITY, PARK, BEACH, PLAIN }
    enum class Action { WALK, RUN, IDLE, WAVE, JUMP, DANCE }
    enum class CharKind(val words: List<String>, val scale: Float) {
        KID(listOf("kid", "child", "boy", "girl", "baby", "toddler", "student", "son", "daughter"), 0.68f),
        ADULT(listOf("man", "woman", "person", "lady", "guy", "mother", "father", "mom", "dad", "teacher", "girlfriend", "boyfriend", "people", "police", "doctor"), 1f),
        OLD(listOf("old man", "old woman", "grandpa", "grandma", "grandfather", "grandmother"), 0.95f),
        ROBOT(listOf("robot", "android"), 1f),
        DOG(listOf("dog", "puppy"), 1f),
    }
    enum class VehicleKind(val words: List<String>) {
        BUS(listOf("bus", "school bus")), CAR(listOf("car", "taxi", "cab", "jeep")), TRUCK(listOf("truck", "lorry")), BIKE(listOf("bike", "motorbike", "motorcycle", "scooter")),
    }

    data class Plan(
        val setting: Setting, val night: Boolean, val sunset: Boolean, val seconds: Int,
        val characters: List<Pair<CharKind, Int?>>, val action: Action, val vehicle: Pair<VehicleKind, Int?>?,
        val sudden: Boolean, val rain: Boolean,
    )

    class Result(
        val objects: List<SceneObject>, val meshes: Map<String, Mesh>, val environment: Environment,
        val animation: AnimationSettings, val cameraId: String, val summary: String,
    )

    private fun has(t: String, w: String) = Regex("\\b${Regex.escape(w)}s?\\b").containsMatchIn(t)
    private fun colorBefore(t: String, noun: String): Int? {
        val i = Regex("\\b${Regex.escape(noun)}").find(t)?.range?.first ?: return null
        val before = t.substring(max(0, i - 30), i)
        return CommandInterpreter.COLORS.entries.filter { before.contains(it.key) }.maxByOrNull { before.lastIndexOf(it.key) }?.value
    }
    private fun colorAfter(t: String, noun: String): Int? {
        val i = Regex("\\b${Regex.escape(noun)}").find(t)?.range?.last ?: return null
        val after = t.substring(i + 1, min(t.length, i + 30))
        if (!Regex("\\b(in|with|wearing)\\b").containsMatchIn(after)) return null
        return CommandInterpreter.COLORS.entries.filter { after.contains(it.key) }.minByOrNull { after.indexOf(it.key) }?.value
    }

    private val ACTION_WORDS = listOf("walk", "walking", "walks", "run", "running", "runs", "jump", "jumping", "wave", "waving", "dance", "dancing", "came", "comes", "coming", "drive", "drives", "driving", "arrive", "arrives", "stand", "standing", "play", "playing", "cross", "crossing")

    /** True when the prompt describes something happening over time (a little movie). */
    fun looksLikeStory(text: String): Boolean {
        val t = text.lowercase()
        if (Regex("\\b(video|movie|film|story|animation|animate a scene|cartoon|clip|mp4)\\b").containsMatchIn(t)) return true
        val hasChar = CharKind.entries.any { k -> k.words.any { has(t, it) } }
        val hasAction = ACTION_WORDS.any { has(t, it) }
        return hasChar && hasAction
    }

    fun plan(text: String): Plan {
        val t = text.lowercase()
        val setting = when {
            listOf("city", "road", "street", "town", "traffic", "crossing", "bus stop", "downtown").any { has(t, it) } -> Setting.CITY
            listOf("park", "garden", "forest", "field", "village").any { has(t, it) } -> Setting.PARK
            listOf("beach", "sea", "ocean", "sand").any { has(t, it) } -> Setting.BEACH
            VehicleKind.entries.any { v -> v.words.any { has(t, it) } } -> Setting.CITY
            else -> Setting.PLAIN
        }
        val chars = mutableListOf<Pair<CharKind, Int?>>()
        // Old people first so "old man" isn't read as a plain adult.
        for (k in listOf(CharKind.OLD, CharKind.KID, CharKind.ADULT, CharKind.ROBOT, CharKind.DOG)) {
            val w = k.words.firstOrNull { has(t, it) } ?: continue
            if (k == CharKind.ADULT && CharKind.OLD.words.any { has(t, it) } && (w == "man" || w == "woman")) continue
            val n = Regex("\\b(two|2|three|3)\\s+(\\w+\\s+)?${Regex.escape(w)}").find(t)?.groupValues?.get(1)?.let { if (it == "two" || it == "2") 2 else 3 } ?: 1
            repeat(n) { chars += k to (colorAfter(t, w) ?: colorBefore(t, w)) }
        }
        if (chars.isEmpty()) chars += CharKind.ADULT to null
        val action = when {
            listOf("run", "running", "runs", "chasing", "race").any { has(t, it) } -> Action.RUN
            listOf("dance", "dancing").any { has(t, it) } -> Action.DANCE
            listOf("jump", "jumping").any { has(t, it) } && !has(t, "suddenly") -> Action.JUMP
            listOf("wave", "waving", "hello", "bye").any { has(t, it) } -> Action.WAVE
            listOf("stand", "standing", "wait", "waiting").any { has(t, it) } -> Action.IDLE
            else -> Action.WALK
        }
        val vehicle = VehicleKind.entries.firstNotNullOfOrNull { v -> v.words.firstOrNull { has(t, it) }?.let { w -> v to colorBefore(t, w) } }
        val seconds = Regex("(\\d+)\\s*(s|sec|secs|second|seconds)\\b").find(t)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(3, 30) ?: 8
        return Plan(
            setting = setting,
            night = listOf("night", "dark", "midnight").any { has(t, it) },
            sunset = listOf("evening", "sunset", "dusk").any { has(t, it) },
            seconds = seconds, characters = chars.take(4), action = action, vehicle = vehicle,
            sudden = listOf("suddenly", "sudden", "all of a sudden", "out of nowhere", "came", "comes", "appears").any { has(t, it) },
            rain = has(t, "rain"),
        )
    }

    fun direct(text: String, fps: Int = 24): Result {
        val p = plan(text)
        val b = SceneBuilder()
        val end = p.seconds * fps
        val env = when {
            p.night -> Environment(sunAzimuth = 120f, sunElevation = 35f, sunIntensity = 0.7f, sunColor = 0xFF9FB4FF.toInt(), ambient = 0.35f, skyTop = 0xFF05070F.toInt(), skyBottom = 0xFF1A2238.toInt(), showGrid = false)
            p.sunset -> Environment(sunAzimuth = 250f, sunElevation = 14f, sunIntensity = 2.6f, sunColor = 0xFFFFB070.toInt(), ambient = 0.5f, skyTop = 0xFF3A2C5A.toInt(), skyBottom = 0xFFE07A4F.toInt(), showGrid = false)
            p.rain -> Environment(sunAzimuth = 40f, sunElevation = 50f, sunIntensity = 1.1f, sunColor = 0xFFDDE3EA.toInt(), ambient = 0.6f, skyTop = 0xFF5B6470.toInt(), skyBottom = 0xFF9AA3AD.toInt(), showGrid = false)
            else -> Environment(sunAzimuth = 35f, sunElevation = 55f, sunIntensity = 3.0f, sunColor = 0xFFFFF6E8.toInt(), ambient = 0.6f, skyTop = 0xFF4A90E2.toInt(), skyBottom = 0xFFCFE6FF.toInt(), showGrid = false)
        }
        buildSet(b, p)

        // ---- characters walk along +X on the near sidewalk
        val speed = when (p.action) { Action.RUN -> 3.2f; Action.WALK -> 1.25f; else -> 0f }
        val eventFrame = if (p.vehicle != null) (end * 0.45f).toInt() else end
        val startX = -speed * p.seconds * 0.35f - 1f
        val laneZ = if (p.setting == Setting.CITY) 4.6f else 2f
        val chars = mutableListOf<Rig>()
        p.characters.forEachIndexed { i, (kind, color) ->
            val rig = character(b, kind, color, i)
            chars += rig
            val z = laneZ + i * 0.9f
            val x0 = startX - i * 1.3f
            val stopX = x0 + speed * eventFrame / fps
            val endX = if (p.vehicle != null) stopX else x0 + speed * end / fps
            val face = 90f
            val rootKeys = mutableListOf(Keyframe(0, tf(Vec3(x0, 0f, z), Vec3(0f, face, 0f), rig.scale)))
            if (p.vehicle != null) {
                // Walk, stop when the vehicle appears, turn toward it, startled hop backwards.
                rootKeys += Keyframe(eventFrame, tf(Vec3(stopX, 0f, z), Vec3(0f, face, 0f), rig.scale))
                rootKeys += Keyframe(eventFrame + fps / 3, tf(Vec3(stopX - 0.15f, 0.45f * rig.scale, z + 0.4f), Vec3(0f, face + 40f, 0f), rig.scale))
                rootKeys += Keyframe(eventFrame + fps * 2 / 3, tf(Vec3(stopX - 0.25f, 0f, z + 0.7f), Vec3(0f, face + 60f, 0f), rig.scale))
                rootKeys += Keyframe(end, tf(Vec3(stopX - 0.25f, 0f, z + 0.7f), Vec3(0f, face + 60f, 0f), rig.scale))
            } else if (p.action == Action.JUMP) {
                var f = 0; var up = false
                while (f <= end) { rootKeys += Keyframe(f, tf(Vec3(x0, if (up) 0.6f * rig.scale else 0f, z), Vec3(0f, face - 60f, 0f), rig.scale)); up = !up; f += fps / 3 }
            } else if (p.action == Action.DANCE || p.action == Action.WAVE || p.action == Action.IDLE) {
                val spin = if (p.action == Action.DANCE) 360f else 0f
                rootKeys[0] = Keyframe(0, tf(Vec3(x0 + 3f, 0f, z), Vec3(0f, 30f, 0f), rig.scale))
                rootKeys += Keyframe(end, tf(Vec3(x0 + 3f, 0f, z), Vec3(0f, 30f + spin, 0f), rig.scale))
            } else rootKeys += Keyframe(end, tf(Vec3(endX, 0f, z), Vec3(0f, face, 0f), rig.scale))
            b.setKeys(rig.root, rootKeys)

            val moving = speed > 0f
            val cycleStop = if (p.vehicle != null) eventFrame else end
            limbCycle(b, rig, p.action, fps, cycleStop, end, moving)
            faceAnim(b, rig, fps, end, if (p.vehicle != null && p.sudden) eventFrame else -1, p.vehicle != null)
        }

        // ---- vehicle drives in from the right and brakes next to the characters
        var vehicleRoot: SceneObject? = null
        var vehicleStopX = 0f
        p.vehicle?.let { (kind, color) ->
            val v = vehicle(b, kind, color)
            vehicleRoot = v
            val lead = chars.first()
            val kidStopX = (b.keysOf(lead.root).getOrNull(1)?.transform?.position?.x) ?: 0f
            vehicleStopX = kidStopX + when (kind) { VehicleKind.BUS -> 5.2f; VehicleKind.TRUCK -> 4.6f; else -> 3.2f }
            val laneVz = if (p.setting == Setting.CITY) 1.6f else 0f
            val arrive = (eventFrame - fps * 1.2f).toInt().coerceAtLeast(0)
            val keys = mutableListOf(
                Keyframe(0, Transform(Vec3(40f, 0f, laneVz), Vec3(0f, 180f, 0f))),
                Keyframe(arrive, Transform(Vec3(40f, 0f, laneVz), Vec3(0f, 180f, 0f))),
                Keyframe(eventFrame + fps / 4, Transform(Vec3(vehicleStopX, 0f, laneVz), Vec3(0f, 180f, 0f))),
                // Brake dip
                Keyframe(eventFrame + fps / 2, Transform(Vec3(vehicleStopX - 0.1f, 0f, laneVz), Vec3(0f, 180f, -2f))),
                Keyframe(eventFrame + fps, Transform(Vec3(vehicleStopX, 0f, laneVz), Vec3(0f, 180f, 0f))),
                Keyframe(end, Transform(Vec3(vehicleStopX, 0f, laneVz), Vec3(0f, 180f, 0f))),
            )
            b.setKeys(v, keys)
        }

        // ---- lights for night scenes (street lamps)
        if (p.night || p.sunset) {
            listOf(-6f, 2f, 10f).forEach { x -> b.light("Street light", Vec3(x, 4.2f, 6.2f), 0xFFFFD9A0.toInt(), 18f) }
        }

        // ---- camera: follow the lead character, then pull back to frame the event
        val lead = chars.first()
        val camKeys = mutableListOf<Keyframe>()
        val leadKeys = b.keysOf(lead.root)
        fun leadPos(f: Int): Vec3 = com.polyform.studio.core.scene.Animator.evaluate(SceneObject(name = "", keyframes = leadKeys), f.toFloat(), true).position
        val shots = if (p.vehicle != null) listOf(0, eventFrame - fps, eventFrame + fps / 2, end) else listOf(0, end / 2, end)
        for ((i, f) in shots.withIndex()) {
            val lp = leadPos(f)
            val (eye, target) = if (p.vehicle != null && i >= 2) {
                val mid = Vec3((lp.x + vehicleStopX) / 2f, 1.2f, 2.5f)
                (mid + Vec3(-2.5f, 3.2f, 11.5f)) to mid
            } else if (i == 0) (lp + Vec3(-3.2f, 1.6f, 5.5f)) to (lp + Vec3(1.5f, 0.8f, 0f))
            else (lp + Vec3(-2.2f, 1.4f, 4.8f)) to (lp + Vec3(1.2f, 0.9f, 0f))
            camKeys += Keyframe(f.coerceIn(0, end), Transform(eye, lookRotation(eye, target)))
        }
        val cam = SceneObject(name = "Story camera", kind = ObjectKind.CAMERA, transform = camKeys.first().transform, keyframes = camKeys.distinctBy { it.frame }.sortedBy { it.frame }, fov = 42f)
        b.objects += cam

        val verb = when (p.action) {
            Action.WALK -> "walking"; Action.RUN -> "running"; Action.IDLE -> "standing"
            Action.WAVE -> "waving"; Action.JUMP -> "jumping"; Action.DANCE -> "dancing"
        }
        val who = p.characters.joinToString(" and ") { "a " + it.first.name.lowercase().replace("adult", "person").replace("old", "old person") }
        val summary = buildString {
            append("Here is your ${p.seconds}-second scene: $who $verb")
            append(when (p.setting) { Setting.CITY -> " on a city road"; Setting.PARK -> " in a park"; Setting.BEACH -> " on a beach"; Setting.PLAIN -> "" })
            p.vehicle?.let { append(", then a ${it.first.name.lowercase()} ${if (p.sudden) "suddenly " else ""}drives in and brakes. The character stops, looks and jumps back in surprise") }
            append(if (p.night) ", at night." else if (p.sunset) ", at sunset." else ".")
        }
        return Result(b.objects.toList(), b.meshes, env, AnimationSettings(fps = fps, endFrame = end, easing = true), cam.id, summary)
    }

    private fun tf(pos: Vec3, rot: Vec3, scale: Float) = Transform(pos, rot, Vec3.ONE * scale)

    /** Euler (pitch, yaw) so a camera at [eye] looks at [target]. */
    fun lookRotation(eye: Vec3, target: Vec3): Vec3 {
        val f = (target - eye).normalized()
        val pitch = Math.toDegrees(asin(f.y.toDouble().coerceIn(-1.0, 1.0))).toFloat()
        val yaw = Math.toDegrees(atan2(-f.x.toDouble(), -f.z.toDouble())).toFloat()
        return Vec3(pitch, yaw, 0f)
    }

    // ------------------------------------------------------------------ sets

    private fun buildSet(b: SceneBuilder, p: Plan) {
        val g = b.group("Set")
        when (p.setting) {
            Setting.CITY -> {
                b.part("Road", CUBE, Vec3(0f, -0.05f, 1.5f), Vec3(90f, 0.1f, 7f), color = 0xFF34373D.toInt(), roughness = 0.9f, parent = g)
                for (x in -40..40 step 4) b.part("Lane mark", CUBE, Vec3(x.toFloat(), 0.01f, 1.5f), Vec3(2f, 0.02f, 0.15f), color = 0xFFF2F2F2.toInt(), roughness = 0.6f, parent = g)
                b.part("Sidewalk", CUBE, Vec3(0f, 0.08f, 6f), Vec3(90f, 0.16f, 2.2f), color = 0xFFB8B4AC.toInt(), roughness = 0.9f, parent = g)
                b.part("Sidewalk", CUBE, Vec3(0f, 0.08f, -3f), Vec3(90f, 0.16f, 2f), color = 0xFFB8B4AC.toInt(), roughness = 0.9f, parent = g)
                b.part("Ground", CUBE, Vec3(0f, -0.12f, 0f), Vec3(120f, 0.1f, 60f), color = 0xFF6F7A5A.toInt(), roughness = 1f, parent = g)
                val palette = listOf(0xFFCC7A5C, 0xFF8DA6C4, 0xFFE3C58F, 0xFF9C8FB8, 0xFFB5B9BE, 0xFF7FA38A).map { it.toInt() }
                var x = -36f; var i = 0
                while (x < 40f) {
                    val w = 4f + (i * 37 % 5); val h = 5f + (i * 53 % 11)
                    b.part("Building", CUBE, Vec3(x + w / 2f, h / 2f, -7f), Vec3(w, h, 5f), color = palette[i % palette.size], roughness = 0.85f, parent = g)
                    var wy = 1.5f
                    while (wy < h - 0.8f) {
                        b.part("Window", CUBE, Vec3(x + w / 2f, wy, -4.47f), Vec3(w * 0.7f, 0.7f, 0.05f), color = if (p.night) 0xFFFFD27A.toInt() else 0xFF9CC3E6.toInt(), metallic = 0.2f, roughness = 0.15f, emission = if (p.night) 0.9f else 0f, parent = g)
                        wy += 1.8f
                    }
                    x += w + 0.6f; i++
                }
                for (lx in listOf(-14f, -6f, 2f, 10f, 18f)) {
                    b.part("Lamp post", CYLINDER, Vec3(lx, 2.2f, 6.8f), Vec3(0.12f, 4.4f, 0.12f), color = 0xFF3A3D44.toInt(), metallic = 0.7f, roughness = 0.4f, parent = g)
                    b.part("Lamp", SPHERE, Vec3(lx, 4.45f, 6.8f), Vec3.ONE * 0.35f, color = 0xFFFFE7B0.toInt(), emission = if (p.night || p.sunset) 1.2f else 0.2f, parent = g)
                }
                for (tx in listOf(-18f, -10f, 6f, 14f)) tree(b, Vec3(tx, 0.16f, 7.4f), g)
            }
            Setting.PARK -> {
                b.part("Grass", CUBE, Vec3(0f, -0.05f, 0f), Vec3(120f, 0.1f, 60f), color = 0xFF5D9A45.toInt(), roughness = 1f, parent = g)
                b.part("Path", CUBE, Vec3(0f, 0.01f, 2f), Vec3(90f, 0.02f, 2.4f), color = 0xFFCDB58C.toInt(), roughness = 1f, parent = g)
                for (i in 0 until 14) tree(b, Vec3(-30f + i * 4.6f, 0f, if (i % 2 == 0) -4f else -8f), g)
                b.part("Bench", CUBE, Vec3(3f, 0.45f, -0.6f), Vec3(1.8f, 0.12f, 0.5f), color = 0xFF8B5A2B.toInt(), parent = g)
            }
            Setting.BEACH -> {
                b.part("Sand", CUBE, Vec3(0f, -0.05f, 4f), Vec3(120f, 0.1f, 30f), color = 0xFFE8D3A2.toInt(), roughness = 1f, parent = g)
                b.part("Sea", CUBE, Vec3(0f, -0.08f, -20f), Vec3(120f, 0.1f, 40f), color = 0xFF2E86C1.toInt(), metallic = 0.1f, roughness = 0.08f, parent = g)
                for (x in listOf(-8f, 7f)) {
                    b.part("Palm trunk", CYLINDER, Vec3(x, 2f, -1f), Vec3(0.3f, 4f, 0.3f), Vec3(0f, 0f, 8f), color = 0xFF8B6A3B.toInt(), parent = g)
                    b.part("Palm leaves", SPHERE, Vec3(x - 0.3f, 4.1f, -1f), Vec3(2.4f, 0.6f, 2.4f), color = 0xFF3E8E41.toInt(), parent = g)
                }
            }
            Setting.PLAIN -> b.part("Floor", CUBE, Vec3(0f, -0.05f, 0f), Vec3(120f, 0.1f, 60f), color = 0xFFA9AFBA.toInt(), roughness = 0.8f, parent = g)
        }
    }

    private fun tree(b: SceneBuilder, at: Vec3, parent: SceneObject) {
        b.part("Tree trunk", CYLINDER, at + Vec3(0f, 0.9f, 0f), Vec3(0.3f, 1.8f, 0.3f), color = 0xFF7A5230.toInt(), roughness = 0.9f, parent = parent)
        b.part("Tree top", ICOSPHERE, at + Vec3(0f, 2.6f, 0f), Vec3(2.2f, 2.4f, 2.2f), color = 0xFF3F8F3A.toInt(), roughness = 0.85f, parent = parent)
    }

    // ------------------------------------------------------------------ characters

    class Rig(
        val root: SceneObject, val scale: Float, val head: SceneObject, val armL: SceneObject, val armR: SceneObject,
        val legL: SceneObject, val legR: SceneObject, val mouth: SceneObject, val eyes: List<SceneObject>, val quadruped: Boolean,
    )

    private val SKIN = listOf(0xFFF1C7A5, 0xFFD9A07A, 0xFFA8714F, 0xFF7B4E33).map { it.toInt() }
    private val SHIRTS = listOf(0xFFE53935, 0xFF1E88E5, 0xFF43A047, 0xFFFDD835, 0xFF8E24AA).map { it.toInt() }

    private fun character(b: SceneBuilder, kind: CharKind, color: Int?, index: Int): Rig {
        val name = when (kind) { CharKind.KID -> "Kid"; CharKind.ADULT -> "Person"; CharKind.OLD -> "Grandparent"; CharKind.ROBOT -> "Robot"; CharKind.DOG -> "Dog" } + if (index > 0) " ${index + 1}" else ""
        val root = b.group(name)
        if (kind == CharKind.DOG) return dog(b, root, color)
        val robot = kind == CharKind.ROBOT
        val skin = if (robot) 0xFFB0B8C4.toInt() else SKIN[index % SKIN.size]
        val shirt = color ?: SHIRTS[(index + (if (kind == CharKind.KID) 0 else 1)) % SHIRTS.size]
        val pants = if (kind == CharKind.KID) 0xFF2F4A7A.toInt() else 0xFF2B2D33.toInt()
        val metal = if (robot) 0.8f else 0f
        val bodyPrim = if (robot) CUBE else CAPSULE
        // Proportions: kids get a bigger head.
        val headR = if (kind == CharKind.KID) 0.46f else 0.36f
        b.part("$name torso", bodyPrim, Vec3(0f, 1.2f, 0f), if (robot) Vec3(0.55f, 0.7f, 0.32f) else Vec3(1.15f, 0.95f, 0.75f), color = shirt, metallic = metal, roughness = 0.6f, parent = root)
        val head = b.group("$name head").also { b.reparent(it, root); b.moveTo(it, Vec3(0f, 1.62f, 0f)) }
        b.part("$name face", if (robot) CUBE else SPHERE, Vec3(0f, headR * 0.5f, 0f), Vec3.ONE * headR * (if (robot) 0.9f else 1f), color = skin, metallic = metal, roughness = 0.55f, parent = head)
        if (!robot) b.part("$name hair", SPHERE, Vec3(0f, headR * 0.68f, -0.03f), Vec3(headR * 1.04f, headR * 0.75f, headR * 1.02f), color = if (kind == CharKind.OLD) 0xFFDADADA.toInt() else 0xFF3B2A1E.toInt(), roughness = 0.8f, parent = head)
        val eyes = mutableListOf<SceneObject>()
        for (s in listOf(-1f, 1f)) {
            val e = b.part("$name eye", SPHERE, Vec3(s * headR * 0.2f, headR * 0.56f, headR * 0.44f), Vec3.ONE * headR * 0.2f, color = 0xFFFFFFFF.toInt(), roughness = 0.2f, emission = if (robot) 0.8f else 0f, parent = head)
            b.part("$name pupil", SPHERE, Vec3(s * headR * 0.2f, headR * 0.56f, headR * 0.53f), Vec3.ONE * headR * 0.1f, color = if (robot) 0xFF3DD6FF.toInt() else 0xFF1C1C1E.toInt(), roughness = 0.2f, emission = if (robot) 1f else 0f, parent = head)
            eyes += e
        }
        val mouth = b.part("$name mouth", SPHERE, Vec3(0f, headR * 0.3f, headR * 0.47f), Vec3(headR * 0.28f, headR * 0.06f, headR * 0.08f), color = 0xFF9E2A2B.toInt(), roughness = 0.5f, parent = head)
        fun limb(label: String, at: Vec3, len: Float, thick: Float, c: Int, endPart: Pair<com.polyform.studio.core.mesh.PrimitiveType, Int>?): SceneObject {
            val pivot = b.group("$name $label").also { b.reparent(it, root); b.moveTo(it, at) }
            b.part("$name $label part", if (robot) CYLINDER else CAPSULE, Vec3(0f, -len / 2f, 0f), Vec3(thick, len, thick), color = c, metallic = metal, roughness = 0.6f, parent = pivot)
            endPart?.let { (prim, col) -> b.part("$name $label end", prim, Vec3(0f, -len, if (prim == CUBE) 0.06f else 0f), if (prim == CUBE) Vec3(0.17f, 0.09f, 0.28f) else Vec3.ONE * 0.13f, color = col, metallic = metal, parent = pivot) }
            return pivot
        }
        val armL = limb("left arm", Vec3(0.36f, 1.48f, 0f), 0.62f, 0.3f, shirt, SPHERE to skin)
        val armR = limb("right arm", Vec3(-0.36f, 1.48f, 0f), 0.62f, 0.3f, shirt, SPHERE to skin)
        val legL = limb("left leg", Vec3(0.14f, 0.82f, 0f), 0.78f, 0.36f, pants, CUBE to 0xFF222222.toInt())
        val legR = limb("right leg", Vec3(-0.14f, 0.82f, 0f), 0.78f, 0.36f, pants, CUBE to 0xFF222222.toInt())
        return Rig(root, kind.scale, head, armL, armR, legL, legR, mouth, eyes, false)
    }

    private fun dog(b: SceneBuilder, root: SceneObject, color: Int?): Rig {
        val c = color ?: 0xFFB07A45.toInt()
        b.part("Dog body", CAPSULE, Vec3(0f, 0.55f, 0f), Vec3(0.9f, 0.9f, 0.9f), Vec3(90f, 0f, 0f), c, parent = root)
        val head = b.group("Dog head").also { b.reparent(it, root); b.moveTo(it, Vec3(0f, 0.8f, 0.45f)) }
        b.part("Dog face", SPHERE, Vec3(0f, 0.05f, 0.05f), Vec3.ONE * 0.34f, color = c, parent = head)
        b.part("Dog snout", SPHERE, Vec3(0f, -0.02f, 0.2f), Vec3(0.16f, 0.12f, 0.18f), color = 0xFF2B2B2B.toInt(), parent = head)
        val eyes = listOf(-1f, 1f).map { s -> b.part("Dog eye", SPHERE, Vec3(s * 0.08f, 0.1f, 0.18f), Vec3.ONE * 0.06f, color = 0xFF111111.toInt(), parent = head) }
        listOf(-1f, 1f).forEach { s -> b.part("Dog ear", SPHERE, Vec3(s * 0.13f, 0.18f, -0.02f), Vec3(0.08f, 0.18f, 0.12f), color = 0xFF6B4523.toInt(), parent = head) }
        val mouth = b.part("Dog tongue", SPHERE, Vec3(0f, -0.1f, 0.2f), Vec3(0.06f, 0.02f, 0.06f), color = 0xFFE57373.toInt(), parent = head)
        fun leg(at: Vec3): SceneObject {
            val pv = b.group("Dog leg").also { b.reparent(it, root); b.moveTo(it, at) }
            b.part("Dog leg part", CYLINDER, Vec3(0f, -0.22f, 0f), Vec3(0.12f, 0.44f, 0.12f), color = c, parent = pv)
            return pv
        }
        val fl = leg(Vec3(0.15f, 0.45f, 0.3f)); val fr = leg(Vec3(-0.15f, 0.45f, 0.3f))
        val bl = leg(Vec3(0.15f, 0.45f, -0.3f)); val br = leg(Vec3(-0.15f, 0.45f, -0.3f))
        return Rig(root, 1f, head, fl, fr, br, bl, mouth, eyes, true)
    }

    /** Leg and arm swings for walk/run, waving, dancing; settles into a neutral pose when movement stops. */
    private fun limbCycle(b: SceneBuilder, r: Rig, action: Action, fps: Int, stopAt: Int, end: Int, moving: Boolean) {
        val step = if (action == Action.RUN) (fps * 0.18f).toInt().coerceAtLeast(2) else (fps * 0.32f).toInt().coerceAtLeast(3)
        val swing = if (action == Action.RUN) 45f else 28f
        val legL = mutableListOf<Keyframe>(); val legR = mutableListOf<Keyframe>(); val armL = mutableListOf<Keyframe>(); val armR = mutableListOf<Keyframe>()
        fun rx(a: Float) = Transform(Vec3.ZERO, Vec3(a, 0f, 0f))
        fun keep(list: MutableList<Keyframe>, f: Int, t: Transform, base: SceneObject) { list += Keyframe(f, t.copy(position = b.positionOf(base))) }
        if (moving) {
            var f = 0; var phase = 1f
            while (f < stopAt) {
                keep(legL, f, rx(swing * phase), r.legL); keep(legR, f, rx(-swing * phase), r.legR)
                keep(armL, f, rx(-swing * 0.8f * phase), r.armL); keep(armR, f, rx(swing * 0.8f * phase), r.armR)
                phase = -phase; f += step
            }
            for ((list, part) in listOf(legL to r.legL, legR to r.legR, armL to r.armL, armR to r.armR)) keep(list, stopAt, rx(0f), part)
            if (stopAt < end) {
                // Startled reaction: arms fly up.
                keep(armL, stopAt + fps / 3, Transform(Vec3.ZERO, Vec3(-150f, 0f, 20f)), r.armL); keep(armR, stopAt + fps / 3, Transform(Vec3.ZERO, Vec3(-150f, 0f, -20f)), r.armR)
                keep(armL, stopAt + fps, Transform(Vec3.ZERO, Vec3(-30f, 0f, 10f)), r.armL); keep(armR, stopAt + fps, Transform(Vec3.ZERO, Vec3(-30f, 0f, -10f)), r.armR)
                keep(armL, end, Transform(Vec3.ZERO, Vec3(-30f, 0f, 10f)), r.armL); keep(armR, end, Transform(Vec3.ZERO, Vec3(-30f, 0f, -10f)), r.armR)
            }
        } else when (action) {
            Action.WAVE -> {
                var f = 0; var up = true
                while (f <= end) { keep(armR, f, Transform(Vec3.ZERO, Vec3(-160f, 0f, if (up) -25f else 15f)), r.armR); up = !up; f += fps / 3 }
            }
            Action.DANCE, Action.JUMP -> {
                var f = 0; var a = 1f
                while (f <= end) {
                    keep(armL, f, Transform(Vec3.ZERO, Vec3(-120f * (a + 1f) / 2f, 0f, 30f)), r.armL); keep(armR, f, Transform(Vec3.ZERO, Vec3(-120f * (1f - a) / 2f, 0f, -30f)), r.armR)
                    keep(legL, f, rx(15f * a), r.legL); keep(legR, f, rx(-15f * a), r.legR)
                    a = -a; f += fps / 3
                }
            }
            else -> { keep(armL, 0, Transform(Vec3.ZERO, Vec3(0f, 0f, 6f)), r.armL); keep(armL, end, Transform(Vec3.ZERO, Vec3(0f, 0f, 10f)), r.armL) }
        }
        listOf(r.legL to legL, r.legR to legR, r.armL to armL, r.armR to armR).forEach { (o, k) -> if (k.size >= 2) b.setKeys(o, k.sortedBy { it.frame }.distinctBy { it.frame }) }
    }

    /** Blinks, a smile, and a surprised "O" mouth with a head turn when something happens. */
    private fun faceAnim(b: SceneBuilder, r: Rig, fps: Int, end: Int, eventFrame: Int, turnToEvent: Boolean) {
        val mouthBase = b.transformOf(r.mouth)
        val smile = mouthBase
        val surprised = mouthBase.copy(scale = Vec3(mouthBase.scale.x * 0.55f, mouthBase.scale.y * 4f, mouthBase.scale.z))
        val mk = mutableListOf(Keyframe(0, smile))
        if (eventFrame in 1 until end) {
            mk += Keyframe(eventFrame, smile); mk += Keyframe(eventFrame + fps / 4, surprised); mk += Keyframe(end, surprised)
        } else mk += Keyframe(end, smile)
        b.setKeys(r.mouth, mk)
        for (e in r.eyes) {
            val base = b.transformOf(e)
            val closed = base.copy(scale = Vec3(base.scale.x, base.scale.y * 0.1f, base.scale.z))
            val wide = base.copy(scale = base.scale * 1.35f)
            val keys = mutableListOf(Keyframe(0, base))
            var f = fps * 2
            while (f < end - 3) {
                if (eventFrame in (f - fps / 2)..(f + fps / 2)) { f += fps * 2; continue }
                keys += Keyframe(f - 2, base); keys += Keyframe(f, closed); keys += Keyframe(f + 2, base)
                f += fps * 3
            }
            if (eventFrame in 1 until end) { keys += Keyframe(eventFrame, base); keys += Keyframe(eventFrame + fps / 4, wide); keys += Keyframe(end, wide) }
            keys += Keyframe(end, keys.last().transform)
            b.setKeys(e, keys.sortedBy { it.frame }.distinctBy { it.frame })
        }
        if (turnToEvent && eventFrame in 1 until end) {
            val hb = b.transformOf(r.head)
            b.setKeys(r.head, listOf(
                Keyframe(0, hb), Keyframe(eventFrame - fps / 3, hb),
                Keyframe(eventFrame + fps / 6, hb.copy(rotation = Vec3(-8f, -35f, 0f))),
                Keyframe(end, hb.copy(rotation = Vec3(-5f, -30f, 0f))),
            ))
        }
    }

    // ------------------------------------------------------------------ vehicles

    private fun vehicle(b: SceneBuilder, kind: VehicleKind, color: Int?): SceneObject {
        val root = b.group(kind.name.lowercase().replaceFirstChar { it.uppercase() })
        val dark = 0xFF1F2024.toInt(); val glass = 0xFF8EC3E8.toInt()
        fun wheels(xs: List<Float>, z: Float, r: Float) { for (x in xs) for (s in listOf(-1f, 1f)) b.part("Wheel", CYLINDER, Vec3(x, r, s * z), Vec3(r * 2f, 0.3f, r * 2f), Vec3(90f, 0f, 0f), dark, roughness = 0.9f, parent = root) }
        when (kind) {
            VehicleKind.BUS -> {
                val c = color ?: 0xFFF5B400.toInt()
                b.part("Bus body", CUBE, Vec3(0f, 1.75f, 0f), Vec3(9f, 2.7f, 2.5f), color = c, metallic = 0.3f, roughness = 0.4f, parent = root)
                b.part("Bus roof", CUBE, Vec3(0f, 3.15f, 0f), Vec3(8.8f, 0.12f, 2.4f), color = 0xFFF2F2F2.toInt(), parent = root)
                for (s in listOf(-1f, 1f)) b.part("Windows", CUBE, Vec3(0.3f, 2.25f, s * 1.26f), Vec3(7.6f, 0.9f, 0.04f), color = glass, metallic = 0.3f, roughness = 0.1f, parent = root)
                b.part("Windshield", CUBE, Vec3(4.51f, 2.2f, 0f), Vec3(0.04f, 1.2f, 2.2f), color = glass, metallic = 0.3f, roughness = 0.1f, parent = root)
                b.part("Stripe", CUBE, Vec3(0f, 1.3f, 0f), Vec3(9.02f, 0.18f, 2.52f), color = dark, parent = root)
                for (s in listOf(-1f, 1f)) b.part("Headlight", SPHERE, Vec3(4.5f, 0.85f, s * 0.9f), Vec3.ONE * 0.28f, color = 0xFFFFF6D5.toInt(), emission = 1.2f, parent = root)
                wheels(listOf(-3f, 3f), 1.2f, 0.55f)
            }
            VehicleKind.TRUCK -> {
                val c = color ?: 0xFFD84315.toInt()
                b.part("Cab", CUBE, Vec3(2.8f, 1.6f, 0f), Vec3(2f, 2.2f, 2.3f), color = c, metallic = 0.3f, roughness = 0.4f, parent = root)
                b.part("Cargo", CUBE, Vec3(-1f, 1.9f, 0f), Vec3(5.4f, 2.8f, 2.4f), color = 0xFFE0E0E0.toInt(), parent = root)
                b.part("Windshield", CUBE, Vec3(3.81f, 2f, 0f), Vec3(0.04f, 0.9f, 2f), color = glass, metallic = 0.3f, roughness = 0.1f, parent = root)
                wheels(listOf(-2.5f, -1f, 2.8f), 1.15f, 0.5f)
            }
            VehicleKind.CAR -> {
                val c = color ?: 0xFF1E6FD9.toInt()
                b.part("Car body", CUBE, Vec3(0f, 0.7f, 0f), Vec3(4.2f, 0.75f, 1.8f), color = c, metallic = 0.6f, roughness = 0.3f, parent = root)
                b.part("Cabin", CUBE, Vec3(-0.2f, 1.35f, 0f), Vec3(2.2f, 0.6f, 1.65f), color = glass, metallic = 0.3f, roughness = 0.1f, parent = root)
                for (s in listOf(-1f, 1f)) b.part("Headlight", SPHERE, Vec3(2.1f, 0.75f, s * 0.6f), Vec3.ONE * 0.2f, color = 0xFFFFF6D5.toInt(), emission = 1.2f, parent = root)
                wheels(listOf(-1.4f, 1.4f), 0.85f, 0.38f)
            }
            VehicleKind.BIKE -> {
                val c = color ?: 0xFFD7261E.toInt()
                for (x in listOf(-0.8f, 0.8f)) b.part("Wheel", TORUS, Vec3(x, 0.5f, 0f), Vec3(0.75f, 0.75f, 0.75f), Vec3(90f, 0f, 0f), dark, roughness = 0.9f, parent = root)
                b.part("Tank", CAPSULE, Vec3(0.1f, 1f, 0f), Vec3(0.8f, 1.1f, 0.8f), Vec3(0f, 0f, 90f), c, 0.3f, 0.3f, parent = root)
                b.part("Seat", CUBE, Vec3(-0.45f, 1f, 0f), Vec3(0.7f, 0.1f, 0.3f), color = dark, parent = root)
                b.part("Headlight", SPHERE, Vec3(0.75f, 1.05f, 0f), Vec3.ONE * 0.18f, color = 0xFFFFF6D5.toInt(), emission = 1.2f, parent = root)
            }
        }
        return root
    }
}
