package com.polyform.studio.ai.cartoon

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Chat edits on an existing cartoon ("make the boy walk to the farmer", "close up on the boy",
 * "make the farmer happy", "add a football"...). Each edit returns a new scene plan, which the
 * editor stores as one undoable transaction.
 */
object CartoonEditor {
    sealed class Outcome {
        class Changed(val scene: CartoonScene, val reply: String) : Outcome()
        class Export(val reply: String) : Outcome()
        object NotUnderstood : Outcome()
    }

    private fun has(t: String, vararg w: String) = w.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(t) }

    private fun shotNumber(t: String, count: Int): Int? {
        Regex("\\b(?:scene|shot|part)\\s*(\\d+)").find(t)?.let { return (it.groupValues[1].toInt() - 1).takeIf { i -> i in 0 until count } }
        val ord = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth")
        ord.forEachIndexed { i, w -> if (Regex("\\b$w\\s+(scene|shot|part)\\b").containsMatchIn(t)) return i.takeIf { it < count } }
        if (Regex("\\b(last|final)\\s+(scene|shot|part)\\b").containsMatchIn(t)) return count - 1
        if (Regex("\\b(opening|start|beginning)\\b").containsMatchIn(t)) return 0
        return null
    }

    fun apply(input: CartoonScene, text: String): Outcome {
        val t = text.lowercase().trim().trimEnd('.', '!')
        var s = input
        val fps = s.settings.fps
        val cast = s.assets.characters
        fun name(id: String) = CartoonLibrary.character(id)?.name?.lowercase() ?: CartoonLibrary.obj(id)?.info?.name?.lowercase() ?: id
        val chars = CartoonPlanner.characterMentions(t).map { it.id }
        val inCast = chars.filter { it in cast }
        val objs = CartoonPlanner.objectMentions(t).map { it.id }
        val shotIdx = shotNumber(t, s.timeline.size)

        // Make the video
        if (Regex("^(ok(ay)?[, ]+)?(yes|sure|go ahead|do it)\\b").containsMatchIn(t) ||
            Regex("\\b(make|create|render|export|generate|build|produce)\\s+(the\\s+|my\\s+|this\\s+)?(video|mp4|movie|animation|film)\\b").containsMatchIn(t) || t == "export" || t == "render") {
            return Outcome.Export("Making the video now. It will be saved in Movies/Polyform.")
        }

        // Duration
        Regex("\\b(?:make it|make the video|duration|length)\\b.*?(\\d+)\\s*(seconds?|secs?|s\\b|minutes?|mins?)").find(t)?.let { m ->
            val n = m.groupValues[1].toInt().let { if (m.groupValues[2].startsWith("m")) it * 60 else it }.coerceIn(4, 120)
            return Outcome.Changed(retime(s, n), "The video is now $n seconds long.")
        }
        if (has(t, "longer", "slower") && has(t, "make")) return Outcome.Changed(retime(s, (s.settings.duration * 1.3f).roundToInt().coerceAtMost(120)), "I made it longer.")
        if (has(t, "shorter", "faster") && has(t, "make")) return Outcome.Changed(retime(s, (s.settings.duration * 0.75f).roundToInt().coerceAtLeast(4)), "I made it shorter.")

        // Time of day
        val tod = when { has(t, "night", "dark") -> "night"; has(t, "sunset", "evening") -> "sunset"; has(t, "morning") -> "morning"; has(t, "daytime", "day time", "sunny", "day") -> "day"; else -> null }
        if (tod != null && (has(t, "make it", "change", "set", "turn") || t.startsWith("at ")) && chars.isEmpty()) {
            return Outcome.Changed(s.copy(settings = s.settings.copy(timeOfDay = tod)), "It's ${if (tod == "day") "daytime" else tod} now.")
        }

        // Background
        val env = CartoonLibrary.environments.firstOrNull { e -> e.info.tags.any { has(t, it) } }
        if (env != null && (has(t, "background", "location", "place", "set", "scene", "move", "go", "change") || t.startsWith("in the") || t.startsWith("at the")) && objs.isEmpty() && (chars.isEmpty() || has(t, "move", "go", "take"))) {
            return Outcome.Changed(s.copy(assets = s.assets.copy(environment = env.id)), "Moved the scene to the ${env.info.name.lowercase()}.")
        }

        // Remove things
        if (has(t, "remove", "delete", "take away", "get rid of")) {
            val c = chars.firstOrNull { it in cast }
            if (c != null) {
                if (cast.size == 1) return Outcome.Changed(s, "The scene needs at least one character, so I kept the ${name(c)}.")
                s = s.copy(assets = s.assets.copy(characters = cast - c), timeline = s.timeline.map { sh ->
                    sh.copy(actors = sh.actors.filter { it.assetId != c }, dialogue = sh.dialogue.filter { it.character != c },
                        props = sh.props.map { if (it.parent == c) it.copy(parent = null, position = listOf(1.6f, 0f, -0.6f)) else it },
                        camera = if (sh.camera.target == c) sh.camera.copy(target = null) else sh.camera)
                })
                return Outcome.Changed(s, "Removed the ${name(c)} and their lines.")
            }
            val o = objs.firstOrNull { it in s.assets.objects }
            if (o != null) return Outcome.Changed(s.copy(assets = s.assets.copy(objects = s.assets.objects - o), timeline = s.timeline.map { sh -> sh.copy(props = sh.props.filter { it.assetId != o }) }), "Removed the ${name(o)}.")
        }

        // Give / hold an object
        if (objs.isNotEmpty() && has(t, "give", "gives", "hold", "holds", "holding", "carry", "carries", "hand")) {
            val o = objs.first()
            val holder = if (has(t, "give", "gives", "hand")) inCast.lastOrNull() ?: chars.lastOrNull() else inCast.firstOrNull()
            if (holder != null && holder in cast) {
                if (o !in s.assets.objects) s = s.copy(assets = s.assets.copy(objects = s.assets.objects + o))
                s = s.copy(timeline = s.timeline.mapIndexed { i, sh ->
                    if (shotIdx != null && i < shotIdx) sh
                    else sh.copy(props = sh.props.filter { it.assetId != o } + Prop(o, parent = holder))
                })
                return Outcome.Changed(s, "The ${name(holder)} is holding the ${name(o)} now.")
            }
        }

        // Add a character or an object
        if (has(t, "add", "bring", "include", "put", "place", "there is", "there's")) {
            val newChar = chars.firstOrNull { it !in cast }
            if (newChar != null) {
                if (cast.size >= 5) return Outcome.Changed(s, "There are already ${cast.size} characters; remove one first so phones can keep up.")
                val xs = s.timeline.flatMap { sh -> sh.actors.map { it.walkTo?.get(0) ?: it.position[0] } }
                val x = (xs.maxOrNull() ?: 0f) + 1.5f
                s = s.copy(assets = s.assets.copy(characters = cast + newChar), timeline = s.timeline.map { sh -> sh.copy(actors = sh.actors + Actor(newChar, listOf(x, 0f, 0.4f), expression = "happy")) })
                return Outcome.Changed(s, "Added the ${name(newChar)} to the scene.")
            }
            val o = objs.firstOrNull()
            if (o != null) {
                val near = inCast.firstOrNull()
                val already = o in s.assets.objects
                if (!already) s = s.copy(assets = s.assets.copy(objects = s.assets.objects + o))
                val count = s.assets.objects.size
                val spot = listOf(listOf(-2.1f, 0f, -0.5f), listOf(2.2f, 0f, -0.6f), listOf(-2.6f, 0f, 0.6f), listOf(2.7f, 0f, 0.5f), listOf(0f, 0f, -1.3f))[(count - 1) % 5]
                s = s.copy(timeline = s.timeline.map { sh -> sh.copy(props = sh.props.filter { it.assetId != o } + if (near != null && has(t, "hand", "hold")) Prop(o, parent = near) else Prop(o, position = spot)) })
                return Outcome.Changed(s, if (already) "Moved the ${name(o)}." else "Added a ${name(o)}.")
            }
        }

        // Walk / run to someone
        if (inCast.size >= 2 && has(t, "walk", "walks", "run", "runs", "go", "goes", "come", "comes", "move", "moves") && (t.contains(" to") || has(t, "toward", "towards", "near"))) {
            val mover = inCast[0]; val goal = inCast[1]
            val si = shotIdx ?: 0
            val run = has(t, "run", "runs", "rush")
            s = walkTo(s, si, mover, goal, run)
            return Outcome.Changed(s, "${if (run) "Running" else "Walking"} animation added. The ${name(mover)} will ${if (run) "run" else "walk"} to the ${name(goal)}${if (shotIdx != null) " in scene ${si + 1}" else " at the start"}.")
        }

        // Expressions
        val expr = when {
            has(t, "happy", "smile", "smiles", "smiling", "cheerful", "glad") -> "happy"
            has(t, "sad", "upset", "unhappy", "frown", "frowns") -> "sad"
            has(t, "angry", "mad", "furious", "cross") -> "angry"
            has(t, "surprised", "shocked", "amazed") -> "surprised"
            has(t, "curious", "interested") -> "curious"
            has(t, "thoughtful", "thinking") && !has(t, "think about") -> "thinking"
            has(t, "neutral", "calm", "normal face") -> "neutral"
            else -> null
        }
        if (expr != null && inCast.isNotEmpty() && !has(t, "say", "says", "ask", "asks")) {
            val who = inCast.first()
            s = s.copy(timeline = s.timeline.mapIndexed { i, sh -> if (shotIdx != null && i != shotIdx) sh else sh.copy(actors = sh.actors.map { if (it.assetId == who) it.copy(expression = expr) else it }) })
            return Outcome.Changed(s, "The ${name(who)} looks $expr${shotIdx?.let { " in scene ${it + 1}" } ?: " now"}.")
        }

        // Camera
        val preset = when {
            Regex("close[ -]?up|closeup|zoom in|closer").containsMatchIn(t) -> "close_up"
            Regex("medium shot|mid shot|waist").containsMatchIn(t) -> "medium_shot"
            Regex("wide shot|wide angle|zoom out|show everything|full shot|long shot").containsMatchIn(t) -> "wide"
            Regex("two[ -]?shot|both of them").containsMatchIn(t) -> "two_shot"
            Regex("over (the )?shoulder").containsMatchIn(t) -> "over_shoulder"
            else -> null
        }
        if (preset != null) {
            val who = inCast.firstOrNull()
            val targets: List<Int> = when {
                shotIdx != null -> listOf(shotIdx)
                who != null -> s.timeline.indices.filter { i -> s.timeline[i].dialogue.any { it.character == who } }.ifEmpty { listOf(0) }
                else -> listOf(0)
            }
            s = s.copy(timeline = s.timeline.mapIndexed { i, sh -> if (i in targets) sh.copy(camera = CameraSpec(preset, who ?: sh.camera.target)) else sh })
            val label = preset.replace('_', ' ').replace("close up", "close-up")
            return Outcome.Changed(s, "Camera set to a $label${who?.let { " on the ${name(it)}" } ?: ""} in scene${if (targets.size > 1) "s" else ""} ${targets.joinToString { (it + 1).toString() }}.")
        }

        // Dialogue: "the boy says ..." / "the farmer asks ..."
        val speaker = inCast.firstOrNull()
        if (speaker != null && has(t, "say", "says", "tell", "tells", "ask", "asks", "shout", "shouts", "reply", "replies", "answer", "answers")) {
            val quote = Regex("[\"“”]([^\"“”]{1,200})[\"“”]").find(text)?.groupValues?.get(1)
            val line = when {
                quote != null -> quote.trim().replaceFirstChar { it.uppercase() }.let { if (it.last() in ".!?") it else "$it." }
                has(t, "ask", "asks") -> CartoonPlanner.question(t)
                else -> Regex("\\b(?:says?|tells?|shouts?|replies|reply|answers?)\\b(?:\\s+(?:to\\s+)?(?:him|her|them|the \\w+))?\\s*(?:that\\s+)?(.*)").find(t)?.groupValues?.get(1)?.trim()
                    ?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }?.let { if (it.last() in ".!?") it else "$it." } ?: "Hello!"
            }
            val listener = inCast.getOrNull(1) ?: cast.firstOrNull { it != speaker }
            val secs = (CartoonCompiler.estimateFrames(line, fps) / fps.toFloat() + 1.2f).coerceAtLeast(2.6f)
            s = appendShot(s, secs) { start, base ->
                base.copy(
                    actors = base.actors.map { a -> when (a.assetId) { speaker -> a.copy(animation = "talk", lookAt = listener); listener -> a.copy(animation = "listen", lookAt = speaker); else -> a.copy(animation = "idle") } },
                    camera = CameraSpec(if (line.endsWith("?")) "over_shoulder" else "close_up", speaker),
                    dialogue = listOf(Line(speaker, line, "en", start + fps / 3)),
                )
            }
            return Outcome.Changed(s, "Added a new scene where the ${name(speaker)} says: \"$line\"")
        }

        // Actions: "make the boy dance"
        val action = mapOf(
            "wave" to listOf("wave", "waves"), "dance" to listOf("dance", "dances"), "jump" to listOf("jump", "jumps"),
            "clap" to listOf("clap", "claps"), "laugh" to listOf("laugh", "laughs"), "cry" to listOf("cry", "cries"),
            "think" to listOf("think", "thinks"), "point" to listOf("point", "points"), "nod" to listOf("nod", "nods"),
            "surprise" to listOf("surprise", "jump back"), "show" to listOf("show", "shows"),
        ).entries.firstOrNull { (_, w) -> w.any { has(t, it) } }?.key
        if (action != null && (speaker != null || has(t, "everyone", "everybody", "all", "they", "both"))) {
            val who = if (speaker == null) cast else listOf(speaker)
            if (shotIdx != null) {
                s = s.copy(timeline = s.timeline.mapIndexed { i, sh -> if (i != shotIdx) sh else sh.copy(actors = sh.actors.map { if (it.assetId in who) it.copy(animation = action) else it }) })
                return Outcome.Changed(s, "${who.joinToString(" and ") { "The ${name(it)}" }.replace(" and The", " and the")} will $action in scene ${shotIdx + 1}.")
            }
            s = appendShot(s, 3.2f) { _, base ->
                base.copy(actors = base.actors.map { if (it.assetId in who) it.copy(animation = action, expression = if (action == "cry") "sad" else "happy") else it.copy(animation = "idle") },
                    camera = CameraSpec(if (who.size > 1) "wide" else "medium_shot", who.first()), dialogue = emptyList())
            }
            return Outcome.Changed(s, "Added a new scene at the end where ${who.joinToString(" and ") { "the ${name(it)}" }} ${if (who.size > 1) action else action + "s"}.".replace("dancs", "dances").replace("cry s", "cries").replace("crys", "cries").replace("surprises", "looks surprised").replace("shows", "shows off"))
        }
        return Outcome.NotUnderstood
    }

    /** Stretches or squeezes every shot to a new total length. */
    fun retime(s: CartoonScene, seconds: Int): CartoonScene {
        val fps = s.settings.fps
        val oldTotal = s.totalFrames.toFloat(); val newTotal = seconds * fps
        val k = newTotal / oldTotal
        val shots = s.timeline.mapIndexed { i, sh ->
            val start = (sh.startFrame * k).roundToInt()
            val end = if (i == s.timeline.lastIndex) newTotal - 1 else ((sh.endFrame + 1) * k).roundToInt() - 1
            sh.copy(startFrame = start, endFrame = end, dialogue = sh.dialogue.map { it.copy(startFrame = start + ((it.startFrame - sh.startFrame) * k).roundToInt()) })
        }
        return s.copy(settings = s.settings.copy(duration = seconds), timeline = shots)
    }

    private fun endPositions(sh: Shot) = sh.actors.associate { it.assetId to (it.walkTo ?: it.position) }

    private fun appendShot(s: CartoonScene, seconds: Float, make: (Int, Shot) -> Shot): CartoonScene {
        val fps = s.settings.fps
        val last = s.timeline.lastOrNull()
        val start = s.totalFrames
        val len = (seconds * fps).roundToInt()
        val ends = last?.let { endPositions(it) } ?: emptyMap()
        val base = Shot(
            "scene_${"%03d".format(s.timeline.size + 1)}", start, start + len - 1,
            actors = (last?.actors ?: emptyList()).map { it.copy(position = ends[it.assetId] ?: it.position, walkTo = null) },
            props = last?.props ?: emptyList(),
        )
        val newDuration = kotlin.math.ceil((start + len) / fps.toFloat()).toInt()
        val shot = make(start, base).copy(endFrame = newDuration * fps - 1)
        return s.copy(settings = s.settings.copy(duration = newDuration), timeline = s.timeline + shot)
    }

    /** Makes [mover] start away from [goal] in shot [si] and walk up to them; later shots start from there. */
    fun walkTo(s: CartoonScene, si: Int, mover: String, goal: String, run: Boolean): CartoonScene {
        val shots = s.timeline.toMutableList()
        val sh = shots[si]
        val g = sh.actors.firstOrNull { it.assetId == goal } ?: return s
        val m = sh.actors.firstOrNull { it.assetId == mover } ?: return s
        val gp = g.walkTo ?: g.position
        var dx = m.position[0] - gp[0]; var dz = m.position[2] - gp[2]
        var dl = sqrt(dx * dx + dz * dz)
        if (dl < 0.1f) { dx = 1f; dz = 0f; dl = 1f }
        val start = if (dl < 3f) listOf(gp[0] + dx / dl * 5f, 0f, gp[2] + dz / dl * 5f + 0.6f) else m.position
        val dest = listOf(gp[0] + dx / dl * 1.3f, 0f, gp[2] + dz / dl * 1.3f)
        shots[si] = sh.copy(actors = sh.actors.map {
            when (it.assetId) {
                mover -> it.copy(position = start, walkTo = dest, animation = if (run) "run" else "walk", lookAt = goal)
                goal -> it.copy(animation = if (it.animation == "idle") "wave" else it.animation, lookAt = mover)
                else -> it
            }
        })
        // Make sure the walk fits in the shot.
        val fps = s.settings.fps
        val dist = sqrt((dest[0] - start[0]) * (dest[0] - start[0]) + (dest[2] - start[2]) * (dest[2] - start[2]))
        val need = (dist / (if (run) 2.8f else 1.15f) * fps).roundToInt() + fps / 2
        var out = s.copy(timeline = shots)
        val have = shots[si].endFrame - shots[si].startFrame + 1
        if (have < need) {
            val extra = need - have
            out = out.copy(
                settings = out.settings.copy(duration = kotlin.math.ceil((out.totalFrames + extra) / fps.toFloat()).toInt()),
                timeline = out.timeline.mapIndexed { i, x ->
                    when {
                        i < si -> x
                        i == si -> x.copy(endFrame = x.endFrame + extra, dialogue = x.dialogue.map { l -> l.copy(startFrame = l.startFrame + extra) })
                        else -> x.copy(startFrame = x.startFrame + extra, endFrame = x.endFrame + extra, dialogue = x.dialogue.map { l -> l.copy(startFrame = l.startFrame + extra) })
                    }
                },
            )
            val last = out.timeline.last(); out = out.copy(timeline = out.timeline.dropLast(1) + last.copy(endFrame = out.totalFrames - 1))
        }
        // Later shots begin where the walk ended.
        out = out.copy(timeline = out.timeline.mapIndexed { i, x ->
            if (i <= si) x else x.copy(actors = x.actors.map { if (it.assetId == mover && it.walkTo == null) it.copy(position = dest) else it })
        })
        return out
    }
}
