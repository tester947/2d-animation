package com.polyform.studio.ai.cartoon

/**
 * Checks a scene plan (from the planner, a chat edit or an LLM) before anything is built:
 * known asset IDs only, supported actions, frames inside the video, positions inside the set.
 * Problems are repaired where it is safe, and every repair is reported.
 */
object CartoonValidator {
    class Result(val scene: CartoonScene, val warnings: List<String>) { val ok get() = warnings.isEmpty() }

    const val LIMIT = 20f

    fun validate(input: CartoonScene): Result {
        val w = mutableListOf<String>()
        var s = input
        if (s.schemaVersion != "1.0") w += "Unknown schema version ${s.schemaVersion}; reading it as 1.0."
        val fps = s.settings.fps.coerceIn(12, 60).also { if (it != s.settings.fps) w += "fps ${s.settings.fps} changed to $it." }
        val duration = s.settings.duration.coerceIn(2, 300).also { if (it != s.settings.duration) w += "Duration ${s.settings.duration}s changed to ${it}s." }
        val width = s.settings.width.coerceIn(320, 3840); val height = s.settings.height.coerceIn(320, 3840)
        val time = s.settings.timeOfDay.takeIf { it in CartoonVocabulary.TIMES_OF_DAY } ?: "day".also { w += "Unknown time of day ${s.settings.timeOfDay}." }
        val total = fps * duration

        val chars = s.assets.characters.distinct().filter { id -> (CartoonLibrary.character(id) != null).also { if (!it) w += "Character $id is not installed, removed." } }
        val objs = s.assets.objects.distinct().filter { id -> (CartoonLibrary.obj(id) != null).also { if (!it) w += "Object $id is not installed, removed." } }
        val env = s.assets.environment.takeIf { CartoonLibrary.environment(it) != null } ?: "park_001".also { w += "Background ${s.assets.environment} is not installed, using park_001." }

        fun vec(v: List<Float>?, what: String): List<Float>? {
            if (v == null) return null
            if (v.size != 3 || v.any { it.isNaN() || it.isInfinite() }) { w += "$what has an invalid position."; return listOf(0f, 0f, 0f) }
            val c = v.map { it.coerceIn(-LIMIT, LIMIT) }
            if (c != v) w += "$what was outside the set and was moved back in."
            return c
        }

        // Shots: sorted, inside the video, back to back.
        val sorted = s.timeline.sortedBy { it.startFrame }
        val shots = mutableListOf<Shot>()
        var next = 0
        for ((i, shot) in sorted.withIndex()) {
            if (next >= total) { w += "Shot ${shot.id} starts after the end of the video, removed."; continue }
            val start = next
            val end = (if (i == sorted.lastIndex) total - 1 else shot.endFrame).coerceIn(start, total - 1)
            if (shot.startFrame != start || shot.endFrame != end) if (i != sorted.lastIndex || shot.startFrame != start) w += "Shot ${shot.id} frames adjusted to $start-$end."
            val actors = shot.actors.filter { a -> (a.assetId in chars).also { if (!it) w += "Shot ${shot.id}: actor ${a.assetId} is not in the cast." } }.map { a ->
                a.copy(
                    position = vec(a.position, "${a.assetId} in ${shot.id}")!!,
                    rotation = if (a.rotation.size == 3) a.rotation else listOf(0f, 0f, 0f),
                    walkTo = vec(a.walkTo, "${a.assetId} walk target in ${shot.id}"),
                    animation = a.animation.takeIf { it in CartoonVocabulary.ANIMATIONS } ?: "idle".also { w += "Animation ${a.animation} is not supported, using idle." },
                    expression = a.expression.takeIf { it in CartoonVocabulary.EXPRESSIONS } ?: "neutral".also { w += "Expression ${a.expression} is not supported, using neutral." },
                    lookAt = a.lookAt?.takeIf { it in chars && it != a.assetId },
                )
            }
            val props = shot.props.filter { p -> (p.assetId in objs).also { if (!it) w += "Shot ${shot.id}: prop ${p.assetId} is not in the asset list." } }.map { p ->
                p.copy(parent = p.parent?.takeIf { it in chars }, position = vec(p.position, p.assetId)!!)
            }
            val cam = shot.camera.let { c ->
                CameraSpec(
                    c.preset.takeIf { it in CartoonVocabulary.CAMERA_PRESETS } ?: "medium_shot".also { w += "Camera preset ${c.preset} is not supported, using medium_shot." },
                    c.target?.takeIf { it in chars } ?: actors.firstOrNull()?.assetId,
                )
            }
            val lines = shot.dialogue.filter { l -> (l.character in chars && l.text.isNotBlank()).also { if (!it) w += "A line for ${l.character} was dropped." } }.map { l ->
                l.copy(text = l.text.take(240), startFrame = l.startFrame.coerceIn(start, end))
            }
            shots += Shot(shot.id, start, end, actors, props, cam, lines)
            next = end + 1
        }
        if (shots.isEmpty() && chars.isNotEmpty()) {
            shots += Shot("scene_001", 0, total - 1, chars.mapIndexed { i, id -> Actor(id, listOf(i * 1.6f - (chars.size - 1) * 0.8f, 0f, 0f)) }, emptyList(), CameraSpec("wide", chars.first()))
            w += "The plan had no shots, so I added one."
        } else if (shots.isNotEmpty() && shots.last().endFrame < total - 1) {
            shots[shots.lastIndex] = shots.last().copy(endFrame = total - 1)
        }
        s = s.copy(
            schemaVersion = "1.0",
            settings = s.settings.copy(fps = fps, duration = duration, width = width, height = height, timeOfDay = time),
            assets = CartoonAssets(chars, objs, env),
            timeline = shots,
        )
        return Result(s, w)
    }
}
