package com.polyform.studio.ai.cartoon

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Offline prompt interpreter + story planner. It reads a natural-language description and
 * writes a [CartoonScene] that uses only assets and actions from the library. It is rule
 * based so it runs instantly on any phone; an on-device LLM can later produce the same JSON
 * and go through the same validator.
 */
object CartoonPlanner {

    class Planned(val scene: CartoonScene, val notes: List<String>)

    private val STOP_TAGS = setOf("red", "food", "farm", "vegetable", "vegetables", "fruit", "toy", "school", "garden", "furniture", "harvest", "orange", "plant", "can", "watering")
    private val TALK = listOf("talk", "talking", "talks", "chat", "chatting", "conversation", "greet", "greets", "greeting", "meet", "meets", "meeting", "discuss", "discussing")
    private val ASK = listOf("ask", "asks", "asking", "asked", "wonder", "wonders")
    private val ANSWER = listOf("answer", "answers", "explain", "explains", "replies", "reply", "tells him", "tells her", "teaches", "teach")
    private val SAY = listOf("say", "says", "said", "tell", "tells", "shout", "shouts", "whisper", "whispers")
    private val SHOW = listOf("show", "shows", "showing", "hold", "holds", "holding", "present", "presents")
    private val GIVE = listOf("give", "gives", "giving", "hand", "hands", "offer", "offers")
    private val WALK = listOf("walk", "walks", "walking", "go", "goes", "going", "come", "comes", "coming", "approach", "approaches")
    private val RUN = listOf("run", "runs", "running", "rush", "rushes")
    private val SIMPLE = linkedMapOf(
        "wave" to listOf("wave", "waves", "waving"), "dance" to listOf("dance", "dances", "dancing"),
        "jump" to listOf("jump", "jumps", "jumping"), "clap" to listOf("clap", "claps", "clapping"),
        "cry" to listOf("cry", "cries", "crying"), "think" to listOf("think", "thinks", "thinking", "wonders"),
        "point" to listOf("point", "points", "pointing"), "laugh" to listOf("laugh", "laughs", "laughing", "giggle", "giggles"),
        "surprise" to listOf("surprised", "shocked", "amazed", "gasps"), "angry" to listOf("angry", "shouts angrily", "furious"),
    )
    private val MOODS = linkedMapOf(
        "happy" to listOf("smile", "smiles", "smiling", "happy", "happily", "laugh", "laughs", "excited", "glad", "joy"),
        "sad" to listOf("sad", "sadly", "cry", "cries", "crying", "upset", "unhappy"),
        "angry" to listOf("angry", "angrily", "mad", "furious"),
        "surprised" to listOf("surprised", "shocked", "amazed", "suddenly"),
        "curious" to listOf("curious", "curiously", "asks", "wonders"),
    )

    private fun words(t: String, list: List<String>) = list.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(t) }
    private fun matchAt(t: String, tag: String) = Regex("\\b${Regex.escape(tag)}(e?s)?\\b").find(t)?.range

    /** Asset mentions in order of appearance; longer tags win (so "old man" beats "man"). */
    private fun <T> mentions(t: String, items: List<T>, tags: (T) -> List<String>): List<Pair<Int, T>> {
        val taken = BooleanArray(t.length)
        val all = items.flatMap { item -> tags(item).map { item to it } }.sortedByDescending { it.second.length }
        val found = mutableListOf<Pair<Int, T>>()
        for ((item, tag) in all) {
            var from = 0
            while (true) {
                val r = Regex("\\b${Regex.escape(tag)}(e?s)?\\b").find(t, from)?.range ?: break
                from = r.last + 1
                if ((r.first..r.last).any { taken[it] }) continue
                for (i in r) taken[i] = true
                if (found.none { it.second == item }) found += r.first to item
                break
            }
        }
        return found.sortedBy { it.first }
    }

    fun characterMentions(t: String) = mentions(t.lowercase(), CartoonLibrary.characters) { it.info.tags + it.info.name.lowercase() }.map { it.second }
    fun objectMentions(t: String) = mentions(t.lowercase(), CartoonLibrary.objects) { o -> (o.info.tags + o.info.name.lowercase()).filter { it !in STOP_TAGS } }.map { it.second }

    /** True when the prompt reads like a little cartoon story (people talking, showing things...). */
    fun looksLikeCartoon(text: String): Boolean {
        val t = text.lowercase()
        if (Regex("\\b(bus|car|truck|lorry|taxi|motorbike|scooter)s?\\b").containsMatchIn(t)) return false
        val chars = characterMentions(t)
        if (chars.isEmpty()) return false
        val story = words(t, TALK + ASK + ANSWER + SAY + SHOW + GIVE) || t.contains('"') || t.contains('“') || words(t, listOf("cartoon", "video", "story", "scene", "movie", "film"))
        return story || chars.size >= 2 || objectMentions(t).isNotEmpty()
    }

    private data class Beat(
        val speaker: String,
        val listener: String?,
        val animation: String,
        val expression: String?,
        val line: String?,
        val walkTo: String? = null,
        val prop: String? = null,
        val giveTo: String? = null,
        val camera: String? = null,
        val group: Boolean = false,
    )

    fun plan(text: String): Planned {
        val raw = text.trim()
        val t = raw.lowercase()
        val notes = mutableListOf<String>()
        var chars = characterMentions(t)
        if (chars.isEmpty()) chars = listOf(CartoonLibrary.character("boy_001")!!)
        chars = chars.take(4)
        val ids = chars.map { it.id }
        val objs = objectMentions(t).take(6)
        val env = CartoonLibrary.environments.firstOrNull { e -> e.info.tags.any { matchAt(t, it) != null } }
            ?: CartoonLibrary.environments.first {
                it.id == when {
                    "farmer_001" in ids -> "village_farm_001"
                    "teacher_001" in ids -> "home_room_001"
                    "shopkeeper_001" in ids -> "city_street_001"
                    else -> "park_001"
                }
            }
        val time = when {
            words(t, listOf("night", "midnight", "dark")) -> "night"
            words(t, listOf("sunset", "evening", "dusk")) -> "sunset"
            words(t, listOf("morning", "sunrise")) -> "morning"
            else -> "day"
        }
        val requested = Regex("(\\d+)\\s*-?\\s*(seconds?|secs?|s\\b|minutes?|mins?)").find(t)?.let { m ->
            val n = m.groupValues[1].toInt(); if (m.groupValues[2].startsWith("m")) n * 60 else n
        }
        val fps = 25

        // ---------------------------------------------------------------- beats
        val beats = mutableListOf<Beat>()
        var lastSubject: String? = null
        val tagAlt = CartoonLibrary.characters.flatMap { it.info.tags }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val sentences = raw.split(Regex("(?<=[.!?;])\\s+|\\s+then\\s+|,\\s*and then\\s+|,?\\s+and\\s+(?=(?:the|her|his)\\s+(?:\\w+\\s+)?(?:$tagAlt)\\s+\\w+s\\b)", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.isNotEmpty() }
        for (s in sentences) {
            val sl = s.lowercase()
            val inSentence = characterMentions(sl).map { it.id }.filter { it in ids }
            if (inSentence.isEmpty() && Regex("^(please\\s+)?(create|make|generate|produce|render|build)\\b").containsMatchIn(sl)) continue
            val both = words(sl, listOf("both", "they", "everyone", "together", "each other"))
            var subject = inSentence.firstOrNull() ?: if (words(sl, listOf("he", "she", "his", "her")) && lastSubject != null) lastSubject else null
            if (subject == null && (both || inSentence.isEmpty())) subject = lastSubject ?: ids.first()
            val other = inSentence.firstOrNull { it != subject } ?: ids.firstOrNull { it != subject }
            val obj = objectMentions(sl).firstOrNull()?.id
            val mood = MOODS.entries.firstOrNull { (_, w) -> words(sl, w) }?.key
            val quote = (Regex("[\"“”]([^\"“”]{2,160})[\"“”]").find(s) ?: Regex("(?:^|\\s)'([^']{2,160})'(?=\\s|$|[.,!?])").find(s))?.groupValues?.get(1)?.trim()
            val subj = subject ?: continue
            lastSubject = subj
            when {
                quote != null -> beats += Beat(subj, other, "talk", mood, quote.ensurePunct())
                words(sl, TALK) && other != null -> {
                    beats += Beat(subj, other, "wave", "happy", greeting(subj), camera = "two_shot")
                    beats += Beat(other, subj, "talk", "happy", greetingReply(other))
                }
                words(sl, GIVE) && obj != null -> beats += Beat(subj, other, "show", mood ?: "happy", "This ${CartoonLibrary.obj(obj)!!.info.name.lowercase()} is for you!", prop = obj, giveTo = other)
                words(sl, SHOW) && obj != null -> beats += Beat(subj, other, "show", mood ?: "happy", "Look at this ${adjective(obj)} ${CartoonLibrary.obj(obj)!!.info.name.lowercase().removePrefix("red ")}!", prop = obj, camera = "close_up")
                words(sl, ASK) -> beats += Beat(subj, other, "talk", mood?.takeIf { it != "curious" } ?: "curious", question(sl))
                words(sl, ANSWER) -> beats += Beat(subj, other, "talk", mood ?: "happy", answer(beats.lastOrNull { it.line?.endsWith("?") == true }?.line ?: sl))
                words(sl, SAY) -> beats += Beat(subj, other, "talk", mood, sayLine(sl))
                words(sl, RUN) && other != null && (sl.contains(" to") || sl.contains("toward")) -> beats += Beat(subj, other, "run", mood, null, walkTo = other, camera = "wide")
                words(sl, WALK) && other != null && (sl.contains(" to") || sl.contains("toward")) -> beats += Beat(subj, other, "walk", mood, null, walkTo = other, camera = "wide")
                else -> {
                    val anim = SIMPLE.entries.firstOrNull { (_, w) -> words(sl, w) }?.key
                    when {
                        anim != null -> beats += Beat(subj, other, anim, mood ?: defaultMood(anim), if (anim == "wave") "Hi there!" else null, group = both)
                        mood != null -> beats += Beat(subj, other, if (mood == "happy") "laugh" else "idle", mood, null)
                        words(sl, RUN) -> beats += Beat(subj, other, "run", mood, null)
                        words(sl, WALK) -> beats += Beat(subj, other, "walk", mood, null)
                    }
                }
            }
            // "The boy smiles and asks..." also sets a mood on the beat we just added.
        }
        if (beats.isEmpty()) {
            val a = ids.first(); val b = ids.getOrNull(1)
            beats += Beat(a, b, "wave", "happy", greeting(a), camera = if (b != null) "two_shot" else "medium_shot")
            if (b != null) beats += Beat(b, a, "talk", "happy", greetingReply(b))
        }
        // A question at the end deserves an answer and a happy reaction.
        val last = beats.last()
        if (last.line?.endsWith("?") == true && last.listener != null) {
            beats += Beat(last.listener, last.speaker, "talk", "happy", answer(last.line))
            beats += Beat(last.speaker, last.listener, "clap", "happy", closing(last.speaker), camera = "wide")
        }

        // ---------------------------------------------------------------- timing
        fun beatSeconds(b: Beat): Float = when {
            b.line != null -> max(2.6f, 0.9f + b.line.split(' ').size * 0.38f)
            b.walkTo != null -> if (b.animation == "run") 2.6f else 4.2f
            else -> 2.8f
        }
        val lengths = beats.map { beatSeconds(it) }.toMutableList()
        val natural = lengths.sum()
        val duration = when {
            requested == null -> ceil(natural).toInt().coerceAtLeast(8)
            requested < natural -> { notes += "Your story needs about ${ceil(natural).toInt()} seconds, so I made it that long."; ceil(natural).toInt() }
            else -> requested.coerceAtMost(120)
        }
        val scale = duration / natural
        for (i in lengths.indices) lengths[i] *= scale

        // ---------------------------------------------------------------- staging
        val pos = HashMap<String, List<Float>>()
        val n = ids.size
        ids.forEachIndexed { i, id ->
            val spread = if (n == 1) 0f else (i - (n - 1) / 2f) * if (n == 2) 1.8f else 1.5f
            val zz = if (n >= 3 && (i == 0 || i == n - 1)) 0.35f else 0f
            pos[id] = listOf(spread, 0f, zz)
        }
        // Someone who walks over to another character starts further away.
        beats.firstOrNull { it.walkTo != null }?.let { w ->
            val p = pos[w.speaker]!!; val side = if (p[0] < 0f) -1f else 1f
            pos[w.speaker] = listOf(p[0] + side * 4.5f, 0f, p[2] + 0.8f)
        }
        val holder = HashMap<String, String?>()  // prop -> actor holding it
        val groundSpots = listOf(listOf(-2.1f, 0f, -0.5f), listOf(2.2f, 0f, -0.6f), listOf(-2.6f, 0f, 0.6f), listOf(2.7f, 0f, 0.5f), listOf(0f, 0f, -1.3f), listOf(-1.2f, 0f, -1.4f))
        objs.forEach { o -> holder[o.id] = beats.firstOrNull { it.prop == o.id }?.speaker }
        val mood = HashMap<String, String>().apply { ids.forEach { put(it, "neutral") } }
        val cameraCycle = listOf("close_up", "over_shoulder", "medium_shot", "close_up", "two_shot")

        val shots = mutableListOf<Shot>()
        var frame = 0
        beats.forEachIndexed { i, b ->
            val len = (lengths[i] * fps).roundToInt().coerceAtLeast(fps)
            val start = frame; val end = if (i == beats.lastIndex) duration * fps - 1 else start + len - 1
            b.expression?.let { mood[b.speaker] = it }
            val actors = ids.map { id ->
                val p = pos[id]!!
                val walking = b.walkTo != null && id == b.speaker
                val dest = if (walking) {
                    val tp = pos[b.walkTo]!!
                    val dx = p[0] - tp[0]; val dz = p[2] - tp[2]
                    val dl = kotlin.math.sqrt(dx * dx + dz * dz).coerceAtLeast(0.01f)
                    listOf(tp[0] + dx / dl * 1.3f, 0f, tp[2] + dz / dl * 1.3f)
                } else null
                val anim = when {
                    id == b.speaker -> b.animation
                    b.group -> b.animation
                    b.line != null && id == b.listener -> "listen"
                    b.walkTo == id -> "wave"
                    else -> "idle"
                }
                val look = if (id == b.speaker) b.listener else b.speaker
                Actor(id, p, animation = anim, expression = mood[id] ?: "neutral", walkTo = dest, lookAt = look).also { if (dest != null) pos[id] = dest }
            }
            val props = objs.mapIndexed { oi, o ->
                val h = holder[o.id]
                if (h != null) Prop(o.id, parent = h) else Prop(o.id, position = groundSpots[oi % groundSpots.size])
            }
            b.giveTo?.let { r -> b.prop?.let { holder[it] = r } }
            val camera = CameraSpec(
                preset = when {
                    i == 0 && b.camera == null -> if (n > 1) "two_shot" else "medium_shot"
                    b.camera != null -> b.camera
                    i == beats.lastIndex -> "wide"
                    else -> cameraCycle[i % cameraCycle.size]
                },
                target = b.speaker,
            )
            val dialogue = b.line?.let { listOf(Line(b.speaker, it, "en", start + (fps * 0.35f).toInt())) } ?: emptyList()
            shots += Shot("scene_${"%03d".format(i + 1)}", start, end, actors, props, camera, dialogue)
            frame = end + 1
        }
        val name = projectName(chars.map { it.name }, env.info.name)
        val scene = CartoonScene(
            projectName = name,
            settings = CartoonSettings(fps = fps, duration = duration, timeOfDay = time),
            assets = CartoonAssets(ids, objs.map { it.id }, env.id),
            timeline = shots,
        )
        return Planned(scene, notes)
    }

    // ---------------------------------------------------------------- dialogue helpers

    private fun String.ensurePunct() = trim().let { if (it.isNotEmpty() && it.last() !in ".!?") "$it." else it }.replaceFirstChar { it.uppercase() }

    private fun defaultMood(anim: String) = when (anim) { "cry" -> "sad"; "angry" -> "angry"; "surprise" -> "surprised"; "think" -> "thinking"; else -> "happy" }

    private fun adjective(objId: String) = when (objId) { "tomato_001", "apple_001" -> "beautiful"; "carrot_001" -> "big"; "flower_pot_001" -> "lovely"; "book_001" -> "wonderful"; "football_001" -> "new"; else -> "nice" }

    private fun greeting(id: String) = when (id) {
        "farmer_001" -> "Hello there, young friend! Welcome to my farm!"
        "teacher_001" -> "Good morning, everyone!"
        "shopkeeper_001" -> "Welcome to my shop!"
        "grandpa_001", "grandma_001" -> "Hello, my dear!"
        "robot_001" -> "Beep boop! Hello, friend!"
        else -> "Hello! How are you today?"
    }

    private fun greetingReply(id: String) = when (id) {
        "boy_001", "girl_001" -> "Hi! I'm very happy to see you!"
        "robot_001" -> "Beep! Systems are happy!"
        else -> "Hello! It's so nice to see you!"
    }

    private fun closing(id: String) = when (id) {
        "boy_001", "girl_001" -> "Wow! Thank you so much!"
        "robot_001" -> "Beep! Thank you, friend!"
        else -> "Thank you! That was wonderful."
    }

    /** "asks how tomatoes grow" -> "How do tomatoes grow?" */
    fun question(sentence: String): String {
        val m = Regex("\\b(?:asks?|asking|asked|wonders?)\\b(?:\\s+(?:him|her|them|the \\w+|his \\w+|her \\w+))?\\s+(.*)").find(sentence)
        var clause = (m?.groupValues?.get(1) ?: "").trim().trimEnd('.', '!', '?', ' ')
        clause = clause.replace(Regex("^(the farmer|the boy|the girl|the teacher|the mother|him|her)\\s+"), "")
        if (clause.isEmpty()) return "Can I ask you something?"
        if (clause.startsWith("for help")) return "Can you help me, please?"
        if (clause.startsWith("for ")) return "Can I have ${clause.removePrefix("for ")}, please?"
        val wh = Regex("^(how|why|what|where|when|who|which)\\s+(.*)$").find(clause)
        val out = if (wh != null) {
            val (w, rest) = wh.destructured
            val parts = rest.split(' ')
            val aux = setOf("do", "does", "did", "is", "are", "was", "were", "can", "could", "will", "would", "should", "much", "many", "long", "old", "far")
            when {
                parts.first() in aux -> "$w $rest"
                Regex("^(.+?)\\s+(is|are|was|were|can|will)\\s+(.+)$").find(rest) != null -> {
                    val (subj, verb, tail) = Regex("^(.+?)\\s+(is|are|was|were|can|will)\\s+(.+)$").find(rest)!!.destructured
                    "$w $verb $subj $tail"
                }
                parts.size >= 2 -> "$w ${if (parts.first().endsWith("s") && !parts.first().endsWith("ss")) "do" else "does"} $rest"
                else -> "$w $rest"
            }
        } else if (clause.startsWith("if ") || clause.startsWith("whether ")) {
            val rest = clause.substringAfter(' ')
            val r = Regex("^(he|she|they|i|we|you)\\s+can\\s+(.+)$").find(rest)
            if (r != null) "Can I ${r.groupValues[2]}" else "Is it true that $rest"
        } else clause
        return out.replace(Regex("\\bhe\\b|\\bshe\\b"), "you").replaceFirstChar { it.uppercase() } + "?"
    }

    private fun answer(q: String): String {
        val l = q.lowercase()
        return when {
            "grow" in l && ("tomato" in l || "plant" in l || "vegetable" in l || "carrot" in l || "apple" in l || "flower" in l || "tree" in l) ->
                "First we plant a tiny seed. Then we water it every day, and the warm sun helps it grow into a big plant!"
            "grow" in l -> "With water, sunshine and lots of care, everything grows a little every day!"
            "why" in l && "red" in l -> "As the fruit ripens in the warm sunshine, it slowly changes colour until it turns bright red!"
            "how are you" in l -> "I'm very well, thank you for asking!"
            "why" in l && "sky" in l -> "Sunlight bounces around in the air, and blue light bounces the most!"
            "help" in l -> "Of course! Let's do it together."
            "play" in l -> "Yes, let's play together!"
            "name" in l -> "My name is easy to remember. I'm your friend!"
            else -> "That's a great question! Let me show you how it works."
        }
    }

    private fun sayLine(sl: String): String {
        val rest = Regex("\\b(?:says|say|said|tells|tell|shouts|whispers)\\b(?:\\s+(?:to\\s+)?(?:him|her|them|the \\w+))?\\s*(?:that\\s+)?(.*)").find(sl)?.groupValues?.get(1)?.trim().orEmpty()
        return when {
            rest.isEmpty() -> "Hello!"
            rest.startsWith("hello") || rest.startsWith("hi") -> "Hello!"
            rest.startsWith("goodbye") || rest.startsWith("bye") -> "Goodbye! See you soon!"
            rest.startsWith("thank") -> "Thank you so much!"
            rest.startsWith("sorry") -> "I'm sorry!"
            else -> rest.ensurePunct()
        }
    }

    private fun projectName(names: List<String>, env: String) = when (names.size) {
        1 -> "${names[0]} at the ${env.lowercase()}"
        else -> names.take(2).joinToString(" and ")
    }
}
