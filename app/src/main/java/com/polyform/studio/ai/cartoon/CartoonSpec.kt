package com.polyform.studio.ai.cartoon

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The scene JSON contract (schema 1.0). Every cartoon project is described by one of these.
 * The planner (rule-based today, an offline LLM later) only produces this structure, the
 * validator checks it against the asset library, and the compiler turns it into 3D animation.
 * Time is measured in frames; at 25 fps frame 250 is 10 seconds.
 */
@Serializable
data class CartoonScene(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("project_id") val projectId: String = "project_001",
    @SerialName("project_name") val projectName: String = "Cartoon",
    val settings: CartoonSettings = CartoonSettings(),
    val assets: CartoonAssets = CartoonAssets(),
    val timeline: List<Shot> = emptyList(),
) {
    val totalFrames get() = settings.fps * settings.duration
    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        val JSON = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        fun fromJson(s: String): CartoonScene = JSON.decodeFromString(serializer(), s)
    }
}

@Serializable
data class CartoonSettings(
    val fps: Int = 25,
    val width: Int = 1280,
    val height: Int = 720,
    val duration: Int = 30,
    @SerialName("time_of_day") val timeOfDay: String = "day",
)

@Serializable
data class CartoonAssets(
    val characters: List<String> = emptyList(),
    val objects: List<String> = emptyList(),
    val environment: String = "village_farm_001",
)

@Serializable
data class Shot(
    val id: String,
    @SerialName("start_frame") val startFrame: Int,
    @SerialName("end_frame") val endFrame: Int,
    val actors: List<Actor> = emptyList(),
    val props: List<Prop> = emptyList(),
    val camera: CameraSpec = CameraSpec(),
    val dialogue: List<Line> = emptyList(),
)

@Serializable
data class Actor(
    @SerialName("asset_id") val assetId: String,
    val position: List<Float> = listOf(0f, 0f, 0f),
    val rotation: List<Float> = listOf(0f, 0f, 0f),
    val animation: String = "idle",
    val expression: String = "neutral",
    @SerialName("walk_to") val walkTo: List<Float>? = null,
    @SerialName("look_at") val lookAt: String? = null,
)

@Serializable
data class Prop(
    @SerialName("asset_id") val assetId: String,
    val parent: String? = null,
    val position: List<Float> = listOf(0f, 0f, 0f),
)

@Serializable
data class CameraSpec(val preset: String = "medium_shot", val target: String? = null)

@Serializable
data class Line(
    val character: String,
    val text: String,
    val language: String = "en",
    @SerialName("start_frame") val startFrame: Int = 0,
)

/** Things the planner, validator and compiler all agree on. */
object CartoonVocabulary {
    val ANIMATIONS = listOf(
        "idle", "talk", "listen", "walk", "run", "wave", "point", "show", "jump", "dance",
        "clap", "laugh", "cry", "think", "surprise", "nod", "angry",
    )
    val EXPRESSIONS = listOf("neutral", "happy", "sad", "angry", "surprised", "curious", "thinking")
    val CAMERA_PRESETS = listOf("wide", "medium_shot", "close_up", "two_shot", "over_shoulder")
    val TIMES_OF_DAY = listOf("day", "morning", "sunset", "night")
}
