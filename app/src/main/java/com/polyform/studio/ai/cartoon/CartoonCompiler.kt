package com.polyform.studio.ai.cartoon

import com.polyform.studio.ai.StoryDirector
import com.polyform.studio.core.math.Mat4
import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.scene.AnimationSettings
import com.polyform.studio.core.scene.Environment
import com.polyform.studio.core.scene.Keyframe
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.core.scene.Transform
import com.polyform.studio.editor.SceneBuilder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns a validated [CartoonScene] into 3D objects with baked keyframes: body animation,
 * walking, gestures, facial expressions, blinking, lip sync from the dialogue text, held
 * props and a camera that cuts between shot presets.
 */
object CartoonCompiler {

    /** A dialogue line with its final timing (used for lip sync and for the audio track). */
    data class TimedLine(val key: String, val character: String, val text: String, val language: String, val startFrame: Int, val frames: Int)

    class Result(
        val objects: List<SceneObject>, val meshes: Map<String, Mesh>, val environment: Environment,
        val animation: AnimationSettings, val cameraId: String, val lines: List<TimedLine>,
    )

    fun lineKey(shotId: String, index: Int) = "$shotId#$index"

    /** Rough speaking time when no recorded audio is available yet. */
    fun estimateFrames(text: String, fps: Int, rate: Float = 1f): Int {
        val words = text.trim().split(Regex("\\s+")).size
        val pauses = text.count { it in ",.!?;" }
        return ceil((0.25f + words * 0.36f + pauses * 0.18f) / rate * fps).toInt().coerceAtLeast(fps / 2)
    }

    private fun ease(u: Float) = u * u * (3f - 2f * u)
    private fun v(l: List<Float>) = Vec3(l[0], l[1], l[2])

    fun environmentFor(time: String): Environment = when (time) {
        "night" -> Environment(sunAzimuth = 130f, sunElevation = 40f, sunIntensity = 0.9f, sunColor = 0xFFA8B8FF.toInt(), ambient = 0.42f, skyTop = 0xFF070A18.toInt(), skyBottom = 0xFF1E2848.toInt(), showGrid = false)
        "sunset" -> Environment(sunAzimuth = 250f, sunElevation = 16f, sunIntensity = 2.6f, sunColor = 0xFFFFB070.toInt(), ambient = 0.55f, skyTop = 0xFF3A2C5A.toInt(), skyBottom = 0xFFE58A5A.toInt(), showGrid = false)
        "morning" -> Environment(sunAzimuth = 70f, sunElevation = 28f, sunIntensity = 2.6f, sunColor = 0xFFFFE2B8.toInt(), ambient = 0.6f, skyTop = 0xFF6FA8E8.toInt(), skyBottom = 0xFFFFE3C7.toInt(), showGrid = false)
        else -> Environment(sunAzimuth = 35f, sunElevation = 55f, sunIntensity = 2.8f, sunColor = 0xFFFFF6E8.toInt(), ambient = 0.62f, skyTop = 0xFF4A90E2.toInt(), skyBottom = 0xFFCFE6FF.toInt(), showGrid = false)
    }

    private class ActorTrack(val rig: CartoonRig, val blinkOffset: Float)

    fun compile(scene: CartoonScene, lineFrames: Map<String, Int> = emptyMap()): Result {
        val fps = scene.settings.fps
        val total = scene.totalFrames
        val end = total - 1
        val shots = scene.timeline
        val b = SceneBuilder()
        val night = scene.settings.timeOfDay == "night"
        CartoonLibrary.environment(scene.assets.environment)?.build?.invoke(b, night)
        if (night || scene.settings.timeOfDay == "sunset") b.light("Key light", Vec3(2f, 4f, 4f), 0xFFFFE1B0.toInt(), 14f)

        // ---------------------------------------------------------------- dialogue timing
        val lines = mutableListOf<TimedLine>()
        for (shot in shots) {
            var prevEnd = -1
            shot.dialogue.sortedBy { it.startFrame }.forEachIndexed { i, l ->
                val key = lineKey(shot.id, shot.dialogue.indexOf(l).takeIf { it >= 0 } ?: i)
                val def = CartoonLibrary.character(l.character)
                val frames = lineFrames[key] ?: estimateFrames(l.text, fps, def?.voiceRate ?: 1f)
                val start = max(l.startFrame, prevEnd + fps / 6).coerceAtMost(end)
                lines += TimedLine(key, l.character, l.text, l.language, start, frames)
                prevEnd = start + frames
            }
        }

        // ---------------------------------------------------------------- characters
        val tracks = LinkedHashMap<String, ActorTrack>()
        scene.assets.characters.forEachIndexed { i, id ->
            val def = CartoonLibrary.character(id) ?: return@forEachIndexed
            tracks[id] = ActorTrack(CartoonLibrary.buildCharacter(b, def), i * 1.37f)
        }

        fun shotIndexAt(f: Int): Int {
            var lo = 0; var hi = shots.lastIndex
            while (lo < hi) { val m = (lo + hi + 1) / 2; if (shots[m].startFrame <= f) lo = m else hi = m - 1 }
            return lo
        }
        // Last known entry of an actor at or before a shot (actors left out of a shot keep their place).
        fun actorIn(si: Int, id: String): Actor? {
            for (k in si downTo 0) shots[k].actors.firstOrNull { it.assetId == id }?.let { return if (k == si) it else it.copy(position = it.walkTo ?: it.position, walkTo = null, animation = "idle") }
            return null
        }
        fun walkFrames(a: Actor, shot: Shot): Int {
            val to = a.walkTo ?: return 0
            val dist = (v(to) - v(a.position)).length()
            val speed = if (a.animation == "run") 2.8f else 1.15f
            return (dist / speed * fps).toInt().coerceIn(fps / 2, max(fps / 2, shot.endFrame - shot.startFrame - fps / 4))
        }
        fun posAt(id: String, f: Int): Pair<Vec3, Boolean> {
            if (shots.isEmpty()) return Vec3.ZERO to false
            val si = shotIndexAt(f); val shot = shots[si]
            val a = actorIn(si, id) ?: return Vec3.ZERO to false
            val p = v(a.position)
            val to = a.walkTo ?: return p to false
            val wf = walkFrames(a, shot)
            val local = f - shot.startFrame
            val u = (local / wf.toFloat()).coerceIn(0f, 1f)
            val q = Vec3.lerp(p, v(to), u * 0.9f + ease(u) * 0.1f)
            return q to (local < wf)
        }
        fun speaking(id: String, f: Int): Pair<TimedLine, Float>? =
            lines.firstOrNull { it.character == id && f >= it.startFrame && f < it.startFrame + it.frames }?.let { it to (f - it.startFrame) / it.frames.toFloat() }
        fun anyoneSpeaking(f: Int) = lines.firstOrNull { f >= it.startFrame && f < it.startFrame + it.frames }?.character

        val samples = sortedSetOf<Int>().apply {
            var f = 0; while (f <= end) { add(f); f += 2 }
            add(end); shots.forEach { add(it.startFrame); add(it.endFrame) }
            lines.forEach { add(it.startFrame); add((it.startFrame + it.frames).coerceAtMost(end)) }
        }.filter { it in 0..end }

        // Facing (yaw), smoothed so characters turn instead of snapping.
        val yaws = HashMap<String, FloatArray>()
        for ((id, _) in tracks) {
            val arr = FloatArray(samples.size)
            var prev = Float.NaN
            samples.forEachIndexed { k, f ->
                val si = shotIndexAt(f)
                val a = actorIn(si, id)
                val (p, moving) = posAt(id, f)
                var target: Float = when {
                    a == null -> 0f
                    moving && a.walkTo != null -> { val d = v(a.walkTo) - v(a.position); Math.toDegrees(atan2(d.x.toDouble(), d.z.toDouble())).toFloat() }
                    abs(a.rotation[1]) > 0.01f -> a.rotation[1]
                    else -> {
                        val other = a.lookAt ?: tracks.keys.filter { it != id }.minByOrNull { (posAt(it, f).first - p).length() }
                        if (other == null) 0f else { val d = posAt(other, f).first - p; if (d.length() < 0.05f) 0f else Math.toDegrees(atan2(d.x.toDouble(), d.z.toDouble())).toFloat() }
                    }
                }
                if (!prev.isNaN()) {
                    while (target - prev > 180f) target -= 360f
                    while (target - prev < -180f) target += 360f
                    val dt = if (k > 0) (f - samples[k - 1]).toFloat() / fps else 0f
                    val maxTurn = 400f * dt
                    target = prev + (target - prev).coerceIn(-maxTurn, maxTurn)
                    if (k > 0 && shots.any { it.startFrame == f && f > 0 }) Unit
                }
                arr[k] = target; prev = target
            }
            yaws[id] = arr
        }

        val keys = HashMap<String, MutableList<Keyframe>>()
        fun key(o: SceneObject, f: Int, t: Transform) { keys.getOrPut(o.id) { mutableListOf() } += Keyframe(f, t) }

        for ((id, tr) in tracks) {
            val r = tr.rig; val def = r.def; val d = def.headD
            val base = { o: SceneObject -> b.transformOf(o) }
            val bRoot = base(r.root); val bHead = base(r.head); val bArmL = base(r.armL); val bArmR = base(r.armR)
            val bLegL = base(r.legL); val bLegR = base(r.legR); val bMouth = base(r.mouth); val bBrowL = base(r.browL); val bBrowR = base(r.browR)
            val bEyes = r.eyes.map { base(it) }; val bCheeks = r.cheeks.map { base(it) }
            val yawArr = yaws[id]!!
            samples.forEachIndexed { k, f ->
                val si = shotIndexAt(f); val shot = shots[si]
                val a = actorIn(si, id) ?: Actor(id)
                val (p, moving) = posAt(id, f)
                val t = (f - shot.startFrame) / fps.toFloat()
                val gt = f / fps.toFloat()
                val talk = speaking(id, f)
                val other = anyoneSpeaking(f)
                var anim = a.animation
                if (moving) anim = if (a.animation == "run") "run" else "walk"
                else if (anim == "walk" || anim == "run") anim = "idle"
                if (talk != null && anim in setOf("idle", "listen", "nod")) anim = "talk"
                if (talk == null && anim == "talk") anim = if (other != null) "listen" else "idle"
                if (talk == null && other != null && other != id && anim == "idle") anim = "listen"
                val expr = when (anim) { "surprise" -> "surprised"; "cry" -> "sad"; "laugh" -> "happy"; "think" -> "thinking"; "angry" -> "angry"; else -> a.expression }

                // Root
                var bob = 0f
                var extraYaw = 0f
                val stepHz = if (anim == "run") 2.8f else 1.9f
                val phase = (gt * 2f * PI.toFloat() * stepHz)
                when (anim) {
                    "walk", "run" -> bob = abs(sin(phase)) * (if (anim == "run") 0.07f else 0.035f)
                    "jump" -> bob = abs(sin(t * PI.toFloat() * 1.6f)) * 0.55f
                    "laugh" -> bob = abs(sin(t * 11f)) * 0.03f
                    "dance" -> { bob = abs(sin(t * 2f * PI.toFloat() * 1.8f)) * 0.08f; extraYaw = sin(t * 3.2f) * 28f }
                    "surprise" -> bob = if (t < 0.45f) sin(t / 0.45f * PI.toFloat()) * 0.22f else 0f
                    "angry" -> extraYaw = sin(t * 18f) * 2f
                }
                key(r.root, f, Transform(p + Vec3(0f, bob * def.scale, 0f), Vec3(0f, yawArr[k] + extraYaw, 0f), Vec3.ONE * def.scale))

                // Legs
                val swing = when (anim) { "walk" -> 28f * sin(phase); "run" -> 48f * sin(phase); "dance" -> 15f * sin(t * 2f * PI.toFloat() * 1.8f); "jump" -> -25f * abs(sin(t * PI.toFloat() * 1.6f)); else -> 0f }
                key(r.legL, f, bLegL.copy(rotation = Vec3(swing, 0f, 0f)))
                key(r.legR, f, bLegR.copy(rotation = Vec3(if (anim == "jump") swing else -swing, 0f, 0f)))

                // Arms (pitch forward is negative X; outward is +Z on the left arm, -Z on the right)
                val breathe = sin(gt * 1.7f + tr.blinkOffset) * 2f
                var la = Vec3(0f, 0f, 7f + breathe); var ra = Vec3(0f, 0f, -7f - breathe)
                fun osc(speed: Float, off: Float = 0f) = 0.5f + 0.5f * sin(t * speed + off)
                when (anim) {
                    "walk", "run" -> { val s = (if (anim == "run") 40f else 24f) * sin(phase); la = Vec3(-s, 0f, 8f); ra = Vec3(s, 0f, -8f) }
                    "talk" -> { la = Vec3(-12f * osc(2.3f, 1f), 0f, 10f); ra = Vec3(-30f - 22f * osc(3.1f), 0f, -12f + 6f * osc(1.7f)) }
                    "wave" -> ra = Vec3(-160f, 0f, -18f + 28f * sin(t * 9f))
                    "point" -> ra = Vec3(-85f, 0f, -8f)
                    "show" -> { ra = Vec3(-72f + 4f * sin(t * 2f), 0f, -6f); if (talk != null) la = Vec3(-12f * osc(2.3f), 0f, 10f) }
                    "clap" -> { val c = osc(14f); la = Vec3(-68f, 0f, -8f - 18f * c); ra = Vec3(-68f, 0f, 8f + 18f * c) }
                    "laugh" -> { la = Vec3(-38f, 0f, -22f); ra = Vec3(-38f, 0f, 22f) }
                    "cry" -> { la = Vec3(-145f, 0f, -30f); ra = Vec3(-145f, 0f, 30f) }
                    "think" -> ra = Vec3(-128f, 0f, 32f)
                    "surprise" -> if (t < 0.9f) { la = Vec3(-150f, 0f, 35f); ra = Vec3(-150f, 0f, -35f) } else { la = Vec3(-40f, 0f, 22f); ra = Vec3(-40f, 0f, -22f) }
                    "dance" -> { val c = osc(2f * PI.toFloat() * 1.8f); la = Vec3(-130f * c, 0f, 30f); ra = Vec3(-130f * (1f - c), 0f, -30f) }
                    "jump" -> { val c = abs(sin(t * PI.toFloat() * 1.6f)); la = Vec3(-150f * c, 0f, 25f); ra = Vec3(-150f * c, 0f, -25f) }
                    "angry" -> { la = Vec3(-20f, 0f, -12f); ra = Vec3(-20f, 0f, 12f) }
                }
                key(r.armL, f, bArmL.copy(rotation = la)); key(r.armR, f, bArmR.copy(rotation = ra))

                // Head: look toward whoever is talking (or the look target), small talk/nod motions.
                val focus = (if (talk == null && other != null && other != id) other else a.lookAt)?.takeIf { it in tracks && it != id }
                var headYaw = 0f
                if (focus != null) {
                    val dd = posAt(focus, f).first - p
                    if (dd.length() > 0.05f) {
                        var rel = Math.toDegrees(atan2(dd.x.toDouble(), dd.z.toDouble())).toFloat() - yawArr[k]
                        while (rel > 180f) rel -= 360f; while (rel < -180f) rel += 360f
                        headYaw = rel.coerceIn(-45f, 45f)
                    }
                }
                var pitch = 0f; var roll = 0f
                when (anim) {
                    "talk", "show" -> if (talk != null) { pitch = sin(t * 5.3f) * 3f; roll = sin(t * 2.1f) * 3f }
                    "listen" -> { pitch = 7f * max(0f, sin(t * 2.4f)) ; roll = 5f }
                    "nod" -> pitch = 14f * max(0f, sin(t * 6f))
                    "laugh" -> pitch = -14f + sin(t * 11f) * 4f
                    "cry" -> { pitch = 18f; roll = sin(t * 6f) * 4f }
                    "think" -> { pitch = -10f; roll = 9f }
                    "angry" -> { pitch = 8f; headYaw += sin(t * 9f) * 6f }
                    "walk", "run" -> pitch = sin(phase * 2f) * 2f
                }
                if (expr == "curious") roll += 8f
                key(r.head, f, bHead.copy(rotation = Vec3(pitch, headYaw, roll)))

                // Eyes: blinks, squint when happy, wide when surprised.
                val period = 3.1f
                val bt = (gt + tr.blinkOffset) % period
                val blink = bt < 0.13f
                val eyeScale = when {
                    blink || anim == "laugh" && sin(t * 11f) > 0.6f -> Vec3(1f, 0.12f, 1f)
                    expr == "surprised" -> Vec3(1.25f, 1.3f, 1.1f)
                    expr == "happy" -> Vec3(1f, 0.82f, 1f)
                    expr == "sad" -> Vec3(1f, 0.85f, 1f)
                    expr == "angry" -> Vec3(1.05f, 0.72f, 1f)
                    else -> Vec3.ONE
                }
                r.eyes.forEachIndexed { i, e -> key(e, f, bEyes[i].copy(scale = eyeScale)) }

                // Brows: lift and tilt of the inner end per expression.
                val (lift, inner, liftL) = when (expr) {
                    "happy" -> Triple(0.035f, 4f, 0f)
                    "sad" -> Triple(0.03f, 18f, 0f)
                    "angry" -> Triple(-0.035f, -22f, 0f)
                    "surprised" -> Triple(0.09f, 6f, 0f)
                    "curious" -> Triple(0.01f, 0f, 0.07f)
                    "thinking" -> Triple(0.02f, -8f, 0.06f)
                    else -> Triple(0f, 0f, 0f)
                }
                val talkBrow = if (talk != null) max(0f, sin(t * 4.2f)) * 0.012f else 0f
                key(r.browL, f, bBrowL.copy(position = bBrowL.position + Vec3(0f, (lift + liftL + talkBrow) * d, 0f), rotation = Vec3(0f, 0f, 90f - inner)))
                key(r.browR, f, bBrowR.copy(position = bBrowR.position + Vec3(0f, (lift + talkBrow) * d, 0f), rotation = Vec3(0f, 0f, 90f + inner)))

                // Mouth: expression shape plus lip sync while speaking.
                var mw = 1f; var mh = 1f; var my = 0f; var mx = 0f
                when (expr) {
                    "happy" -> { mw = 1.35f; mh = 1.5f; my = 0.005f }
                    "sad" -> { mw = 0.75f; mh = 0.9f; my = -0.01f }
                    "angry" -> { mw = 0.95f; mh = 0.8f }
                    "surprised" -> { mw = 0.55f; mh = 3.6f; my = -0.01f }
                    "curious" -> { mw = 0.85f; mh = 1.2f; mx = 0.03f }
                    "thinking" -> { mw = 0.7f; mh = 1f; mx = 0.05f }
                }
                if (anim == "laugh") { mw = 1.3f; mh = 3.5f + 1.5f * sin(t * 11f) }
                if (talk != null) {
                    val (open, round) = viseme(talk.first.text, talk.second)
                    mh = mh * 0.6f + open * 4.2f
                    mw *= if (round) 0.68f else 1f + open * 0.12f
                }
                key(r.mouth, f, bMouth.copy(position = bMouth.position + Vec3(mx * d, my * d, 0f), scale = Vec3(bMouth.scale.x * mw, bMouth.scale.y * mh, bMouth.scale.z)))
                val blush = if (expr == "happy" || anim == "laugh") 1f else 0.001f
                r.cheeks.forEachIndexed { i, c -> key(c, f, bCheeks[i].copy(scale = bCheeks[i].scale * blush)) }
            }
            for (o in listOf(r.root, r.head, r.armL, r.armR, r.legL, r.legR, r.mouth, r.browL, r.browR) + r.eyes + r.cheeks) {
                keys[o.id]?.let { b.setKeys(o, reduce(it)) }
            }
        }

        // ---------------------------------------------------------------- props
        fun handWorld(id: String, f: Int): Pair<Vec3, Float>? {
            val tr = tracks[id] ?: return null
            val r = tr.rig
            fun at(o: SceneObject): Transform = com.polyform.studio.core.scene.Animator.evaluate(SceneObject(name = "", transform = b.transformOf(o), keyframes = b.keysOf(o)), f.toFloat(), false)
            val rootT = at(r.root); val armT = at(r.armR); val handT = b.transformOf(r.hand)
            val m = Mat4.mul(Mat4.trs(rootT.position, rootT.rotation, rootT.scale), Mat4.mul(Mat4.trs(armT.position, armT.rotation, armT.scale), Mat4.trs(handT.position, handT.rotation, handT.scale)))
            return Mat4.transformPoint(m, Vec3.ZERO) to rootT.rotation.y
        }
        for (objId in scene.assets.objects) {
            val def = CartoonLibrary.obj(objId) ?: continue
            val g = CartoonLibrary.buildObject(b, def)
            val pk = mutableListOf<Keyframe>()
            for (f in samples) {
                val shot = shots[shotIndexAt(f)]
                val prop = shot.props.firstOrNull { it.assetId == objId }
                val t = when {
                    prop == null -> Transform(Vec3(0f, -50f, 0f), Vec3.ZERO, Vec3.ONE * 0.001f)
                    prop.parent != null && prop.parent in tracks -> {
                        val (hp, yaw) = handWorld(prop.parent, f)!!
                        val holderScale = tracks[prop.parent]!!.rig.def.scale
                        val s = (0.9f / max(def.size, 0.15f)).coerceAtMost(1f) * if (def.size > 0.5f) 0.55f else 1f
                        Transform(hp - Vec3(0f, def.size * 0.45f * s * holderScale.coerceAtLeast(0.7f), 0f), Vec3(0f, yaw, 0f), Vec3.ONE * s)
                    }
                    else -> Transform(v(prop.position), Vec3.ZERO, Vec3.ONE)
                }
                pk += Keyframe(f, t)
            }
            b.setKeys(g, reduce(pk))
        }

        // ---------------------------------------------------------------- camera
        val camKeys = mutableListOf<Keyframe>()
        for (shot in shots) {
            for ((fi, f) in listOf(shot.startFrame, shot.endFrame).withIndex()) {
                val (eye, target) = cameraFor(shot, f, fi == 1, tracks.mapValues { it.value.rig.def }, { id -> posAt(id, f).first }, { id ->
                    val k = samples.indexOfFirst { it >= f }.coerceAtLeast(0); yaws[id]?.get(k) ?: 0f
                })
                camKeys += Keyframe(f, Transform(eye, StoryDirector.lookRotation(eye, target)))
            }
        }
        if (camKeys.isEmpty()) camKeys += Keyframe(0, Transform(Vec3(0f, 2f, 6f), StoryDirector.lookRotation(Vec3(0f, 2f, 6f), Vec3(0f, 1f, 0f))))
        val cam = SceneObject(name = "Story camera", kind = ObjectKind.CAMERA, transform = camKeys.first().transform, keyframes = camKeys.distinctBy { it.frame }.sortedBy { it.frame }, fov = 40f)
        b.objects += cam

        return Result(b.objects.toList(), b.meshes, environmentFor(scene.settings.timeOfDay), AnimationSettings(fps = fps, endFrame = end, easing = true), cam.id, lines)
    }

    private fun cameraFor(
        shot: Shot, f: Int, isEnd: Boolean, defs: Map<String, CharacterDef>,
        pos: (String) -> Vec3, yaw: (String) -> Float,
    ): Pair<Vec3, Vec3> {
        val ids = shot.actors.map { it.assetId }.filter { it in defs }
        if (ids.isEmpty()) return Vec3(0f, 2f, 6f) to Vec3(0f, 1f, 0f)
        val targetId = shot.camera.target?.takeIf { it in defs } ?: ids.first()
        val tdef = defs[targetId]!!
        val tp = pos(targetId)
        val push = if (isEnd) 0.92f else 1f
        fun facing(id: String): Vec3 { val y = Math.toRadians(yaw(id).toDouble()); return Vec3(sin(y).toFloat(), 0f, kotlin.math.cos(y).toFloat()) }
        fun threeQuarter(id: String) = (facing(id) * 0.72f + Vec3(0f, 0f, 0.7f)).let { if (it.length() < 0.2f) Vec3(0f, 0f, 1f) else it.normalized() }
        val partnerId = shot.actors.firstOrNull { it.assetId == targetId }?.lookAt?.takeIf { it in defs } ?: ids.filter { it != targetId }.minByOrNull { (pos(it) - tp).length() }
        return when (shot.camera.preset) {
            "close_up" -> {
                val aim = tp + Vec3(0f, tdef.eyeHeight - 0.04f * tdef.scale, 0f)
                (aim + threeQuarter(targetId) * ((0.75f + tdef.height * 0.32f) * push) + Vec3(0f, 0.05f, 0f)) to aim
            }
            "medium_shot" -> {
                val aim = tp + Vec3(0f, tdef.height * 0.72f, 0f)
                (aim + threeQuarter(targetId) * ((1.5f + tdef.height * 0.8f) * push) + Vec3(0f, 0.15f, 0f)) to aim
            }
            "over_shoulder" -> {
                val o = partnerId ?: return cameraFor(shot.copy(camera = shot.camera.copy(preset = "medium_shot")), f, isEnd, defs, pos, yaw)
                val op = pos(o); val odef = defs[o]!!
                val dir = (op - tp).let { Vec3(it.x, 0f, it.z) }.let { if (it.length() < 0.05f) Vec3(0f, 0f, 1f) else it.normalized() }
                val side = Vec3(-dir.z, 0f, dir.x).let { if (it.z < 0f) it * -1f else it }
                val aim = tp + Vec3(0f, tdef.eyeHeight * 0.95f, 0f)
                val eye = op + dir * (0.9f * push) + side * 0.55f + Vec3(0f, max(odef.eyeHeight, tdef.eyeHeight) + 0.12f, 0f)
                eye to aim
            }
            "two_shot" -> {
                val others = (listOfNotNull(partnerId) + targetId).distinct()
                val c = others.map { pos(it) }.reduce { a, b -> a + b } * (1f / others.size)
                val spread = others.maxOf { (pos(it) - c).length() } * 2f
                val h = others.maxOf { defs[it]!!.height }
                val aim = c + Vec3(0f, h * 0.62f, 0f)
                (aim + Vec3(0.1f, 0.25f, 1f).normalized() * ((2.2f + spread * 1.1f + h * 0.6f) * push)) to aim
            }
            else -> { // wide
                val c = ids.map { pos(it) }.reduce { a, b -> a + b } * (1f / ids.size)
                val spread = ids.maxOf { (pos(it) - c).length() } * 2f
                val aim = c + Vec3(0f, 0.95f, 0f)
                (aim + Vec3(0.25f, 0.38f, 1f).normalized() * ((4.6f + spread * 1.2f) * push)) to aim
            }
        }
    }

    /** Mouth opening (0..1) and roundness for a point in a line, from its letters. */
    fun viseme(text: String, progress: Float): Pair<Float, Boolean> {
        val s = text.lowercase()
        if (s.isEmpty()) return 0f to false
        val i = (progress.coerceIn(0f, 0.999f) * s.length).toInt()
        fun open(c: Char) = when (c) {
            'a', 'e', 'i' -> 0.85f; 'o', 'u' -> 0.72f; 'y', 'w' -> 0.5f
            'm', 'b', 'p' -> 0.02f; 'f', 'v' -> 0.22f
            ' ', ',', '.', '!', '?', ';', '\'' -> 0.08f
            else -> 0.38f
        }
        val o = (open(s[i]) * 0.6f + open(s[max(0, i - 1)]) * 0.2f + open(s[min(s.lastIndex, i + 1)]) * 0.2f)
        return o to (s[i] == 'o' || s[i] == 'u' || s[i] == 'w')
    }

    /** Drops keys that sit on a straight line between their neighbours' values (identical ones). */
    fun reduce(keys: List<Keyframe>): List<Keyframe> {
        val k = keys.sortedBy { it.frame }.distinctBy { it.frame }
        if (k.size <= 2) return k
        fun same(a: Transform, b: Transform): Boolean {
            fun close(x: Vec3, y: Vec3) = abs(x.x - y.x) < 1e-4f && abs(x.y - y.y) < 1e-4f && abs(x.z - y.z) < 1e-4f
            return close(a.position, b.position) && close(a.rotation, b.rotation) && close(a.scale, b.scale)
        }
        val out = mutableListOf(k.first())
        for (i in 1 until k.lastIndex) if (!(same(k[i].transform, out.last().transform) && same(k[i].transform, k[i + 1].transform))) out += k[i]
        out += k.last()
        return out
    }
}
