package com.polyform.studio.studio

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.polyform.studio.ai.cartoon.CartoonCompiler
import com.polyform.studio.ai.cartoon.CartoonEditor
import com.polyform.studio.ai.cartoon.CartoonLibrary
import com.polyform.studio.ai.cartoon.CartoonPlanner
import com.polyform.studio.ai.cartoon.CartoonScene
import com.polyform.studio.ai.cartoon.CartoonValidator
import com.polyform.studio.core.project.ProjectRepository
import com.polyform.studio.core.scene.ProjectMeta
import com.polyform.studio.core.scene.Scene
import com.polyform.studio.io.DialogueVoice
import com.polyform.studio.io.SoundtrackMixer
import com.polyform.studio.io.VideoEncoder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.ceil

data class ChatMessage(val fromUser: Boolean, val text: String)

data class ShotBlock(val id: String, val start: Int, val end: Int, val label: String)

data class StudioUi(
    val projectName: String = "Cartoon",
    val loading: Boolean = true,
    val stageReady: Boolean = false,
    val hasScene: Boolean = false,
    val chat: List<ChatMessage> = emptyList(),
    val frame: Int = 0,
    val frames: Int = 1,
    val fps: Int = 25,
    val playing: Boolean = false,
    val freeCamera: Boolean = false,
    val shots: List<ShotBlock> = emptyList(),
    val cast: List<String> = emptyList(),
    val busy: String? = null,
    val progress: Float? = null,
    val videoUri: Uri? = null,
    val error: String? = null,
)

/**
 * Cartoon Studio logic: the offline planner and chat edits produce the scene JSON (schema 1.0),
 * the compiler animates it, and the Godot stage renders it. Video export records voices with the
 * phone's offline TTS, has Godot render every frame, and encodes H.264 + AAC into an MP4.
 */
class CartoonStudioViewModel(app: Application) : AndroidViewModel(app), StudioBridge.Listener {
    private val repo = ProjectRepository(app)
    private val _ui = MutableStateFlow(StudioUi())
    val ui: StateFlow<StudioUi> = _ui

    var bridge: StudioBridge? = null
    private var projectId: String? = null
    private var meta: ProjectMeta? = null
    private var spec: CartoonScene? = null
    private var lineFrames: Map<String, Int> = emptyMap()
    private var pendingPrompt: String? = null
    private var sceneFile: File = File(app.cacheDir, "stage/scene.json")
    private var loadedSignal: CompletableDeferred<Unit>? = null

    // Recording state (touched from the Godot thread).
    @Volatile private var encoder: VideoEncoder? = null
    private var recordDone: CompletableDeferred<Boolean>? = null
    private var exportJob: Job? = null

    fun open(id: String?, prompt: String?) {
        if (projectId != null || !_ui.value.loading && id == null) return
        projectId = id
        pendingPrompt = prompt?.takeIf { it.isNotBlank() }
        viewModelScope.launch {
            if (id != null) runCatching { repo.load(id) }.onSuccess { p ->
                meta = p.meta
                spec = p.scene.cartoon?.let { runCatching { CartoonScene.fromJson(it) }.getOrNull() }
                _ui.update { it.copy(projectName = p.meta.name) }
            }
            _ui.update { it.copy(loading = false) }
            if (spec == null && pendingPrompt == null) {
                say("Hi! Describe a cartoon and I'll build it, for example: \"A farmer and a small boy are talking in a village. The farmer shows the boy a tomato and the boy asks how tomatoes grow.\"")
            }
            startWhenReady()
        }
    }

    private fun startWhenReady() {
        if (!_ui.value.stageReady || _ui.value.loading) return
        spec?.let { pushToStage(it, keepFrame = false) }
        pendingPrompt?.let { pendingPrompt = null; ask(it) }
    }

    // --- chat -------------------------------------------------------------------------------

    fun ask(text: String) {
        val t = text.trim()
        if (t.isEmpty() || exportJob?.isActive == true) return
        _ui.update { it.copy(chat = (it.chat + ChatMessage(true, t)).takeLast(80)) }
        val current = spec
        if (current != null) {
            when (val o = runCatching { CartoonEditor.apply(current, t) }.getOrElse { CartoonEditor.Outcome.NotUnderstood }) {
                is CartoonEditor.Outcome.Changed -> {
                    val v = CartoonValidator.validate(o.scene)
                    setSpec(v.scene, keepFrame = true)
                    say(o.reply + if (v.warnings.isNotEmpty()) "\n(Fixed: ${v.warnings.take(3).joinToString("; ")})" else "")
                    return
                }
                is CartoonEditor.Outcome.Export -> { say(o.reply); exportVideo(); return }
                CartoonEditor.Outcome.NotUnderstood -> Unit
            }
        }
        if (current == null || CartoonPlanner.looksLikeCartoon(t)) {
            val planned = runCatching { CartoonPlanner.plan(t) }.getOrElse { say("I couldn't plan that scene: ${it.message}"); return }
            val v = CartoonValidator.validate(planned.scene)
            val s = v.scene
            lineFrames = emptyMap()
            setSpec(s, keepFrame = false)
            if (meta?.name?.startsWith("Untitled") != false) rename(s.projectName)
            say(planReply(s, planned.notes))
            return
        }
        val names = current.assets.characters.mapNotNull { CartoonLibrary.character(it)?.name?.lowercase() }
        val a = names.firstOrNull() ?: "boy"; val b = names.getOrElse(1) { "girl" }
        say("I can change this cartoon for you. Try \"make the $b walk to the $a\", \"close up on the $a\", \"make the $a happy\", \"add a football\", \"the $b says 'Hello!'\", \"make it night\" or \"make the video\".")
    }

    private fun planReply(s: CartoonScene, notes: List<String>) = buildString {
        val env = CartoonLibrary.environment(s.assets.environment)?.info?.name?.lowercase() ?: "new"
        val n = s.assets.characters.size
        append("I found ${if (n == 1) "one character" else "$n characters"} and built a $env scene.\n")
        s.assets.characters.forEach { append("• ${CartoonLibrary.character(it)?.name}: $it\n") }
        s.assets.objects.forEach { append("• ${CartoonLibrary.obj(it)?.info?.name}: $it\n") }
        val lines = s.timeline.sumOf { it.dialogue.size }
        append("• ${s.timeline.size} shot${if (s.timeline.size == 1) "" else "s"}, ${s.settings.duration} seconds, $lines spoken line${if (lines == 1) "" else "s"}\n")
        notes.forEach { append("$it\n") }
        append("Press play to preview, drag the stage to look around, or tap Export for the MP4 with voices.")
    }

    private fun say(text: String) = _ui.update { it.copy(chat = (it.chat + ChatMessage(false, text)).takeLast(80)) }

    fun addAsset(kind: String, id: String) {
        if (spec == null) { say("Describe a cartoon first, then add more characters, objects or a new background."); return }
        val text = when (kind) {
            "character" -> CartoonLibrary.character(id)?.let { "add a ${it.name.lowercase()}" }
            "object" -> CartoonLibrary.obj(id)?.let { "add a ${it.info.tags.first()}" }
            else -> CartoonLibrary.environment(id)?.let { "change the background to the ${it.info.tags.first()}" }
        } ?: return
        ask(text)
    }

    // --- stage --------------------------------------------------------------------------------

    private fun setSpec(s: CartoonScene, keepFrame: Boolean) {
        spec = s
        pushToStage(s, keepFrame)
        save()
    }

    private fun pushToStage(s: CartoonScene, keepFrame: Boolean) {
        val r = runCatching { CartoonCompiler.compile(s, lineFrames) }.getOrElse { say("I couldn't build that scene: ${it.message}"); return }
        val json = GodotSceneWriter.write(s.projectName, r.objects, r.environment, r.animation, r.cameraId)
        sceneFile.parentFile?.mkdirs()
        val tmp = File(sceneFile.parentFile, "scene.tmp")
        tmp.writeText(json)
        tmp.renameTo(sceneFile)
        _ui.update {
            it.copy(
                hasScene = true,
                shots = s.timeline.map { sh -> ShotBlock(sh.id, sh.startFrame, sh.endFrame, shotLabel(sh)) },
                cast = s.assets.characters.mapNotNull { id -> CartoonLibrary.character(id)?.name },
                frames = s.totalFrames, fps = s.settings.fps,
            )
        }
        bridge?.send("load", "path" to sceneFile.absolutePath, "keep_frame" to keepFrame)
    }

    private fun shotLabel(sh: com.polyform.studio.ai.cartoon.Shot): String {
        val line = sh.dialogue.firstOrNull()
        if (line != null) return "${CartoonLibrary.character(line.character)?.name ?: ""}: ${line.text}"
        val a = sh.actors.firstOrNull { it.animation != "idle" } ?: sh.actors.firstOrNull()
        return a?.let { "${CartoonLibrary.character(it.assetId)?.name ?: ""} ${it.animation}" } ?: sh.camera.preset.replace('_', ' ')
    }

    fun togglePlay() = bridge?.send("toggle")
    fun seek(frame: Int) = bridge?.send("seek", "frame" to frame)
    fun setFreeCamera(free: Boolean) = bridge?.send("camera", "mode" to if (free) "free" else "scene")

    // --- saving -------------------------------------------------------------------------------

    private fun rename(name: String) {
        _ui.update { it.copy(projectName = name) }
        meta = meta?.copy(name = name)
    }

    private var saveJob: Job? = null
    private fun save() {
        val s = spec ?: return
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            runCatching {
                val r = withContext(Dispatchers.Default) { CartoonCompiler.compile(s, lineFrames) }
                val scene = Scene(objects = r.objects, environment = r.environment, animation = r.animation, activeCameraId = r.cameraId, cartoon = s.toJson())
                val m = meta ?: repo.create(_ui.value.projectName, scene, r.meshes).also { meta = it; projectId = it.id }
                meta = repo.save(m.copy(name = _ui.value.projectName), scene, r.meshes, null)
            }.onFailure { Log.w(TAG, "Saving the cartoon failed", it) }
        }
    }

    // --- video export -------------------------------------------------------------------------

    fun cancelExport() {
        bridge?.send("cancel")
        exportJob?.cancel()
    }

    fun clearVideo() = _ui.update { it.copy(videoUri = null) }
    fun clearError() = _ui.update { it.copy(error = null) }

    fun exportVideo() {
        val s = spec ?: run { say("Describe a cartoon first, then I can make the video."); return }
        if (exportJob?.isActive == true || bridge?.ready != true) return
        exportJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val resolver = app.contentResolver
            var uri: Uri? = null
            var pfd: ParcelFileDescriptor? = null
            var ok = false
            var cancelled = false
            try {
                _ui.update { it.copy(busy = "Recording voices…", progress = null) }
                val requests = s.timeline.flatMap { sh ->
                    sh.dialogue.mapIndexed { i, l ->
                        val def = CartoonLibrary.character(l.character)
                        DialogueVoice.Request(CartoonCompiler.lineKey(sh.id, i), l.text, l.language, def?.voicePitch ?: 1f, def?.voiceRate ?: 1f)
                    }
                }
                val voices = if (requests.isEmpty()) emptyMap() else runCatching { DialogueVoice(app).synthesize(requests) }.getOrNull()
                if (requests.isNotEmpty() && voices.isNullOrEmpty()) {
                    say("I couldn't record voices because this phone has no offline text-to-speech voice, so the video will be silent. You can add one in Settings > Accessibility > Text-to-speech output (install voice data for \"Speech Services by Google\").")
                }
                val fps = s.settings.fps
                lineFrames = voices.orEmpty().mapValues { (_, pcm) -> ceil(pcm.size.toDouble() / DialogueVoice.RATE * fps).toInt() }
                val compiled = withContext(Dispatchers.Default) { CartoonCompiler.compile(s, lineFrames) }
                val audio = if (voices.isNullOrEmpty()) null else withContext(Dispatchers.Default) {
                    SoundtrackMixer.mix(s.totalFrames, fps, compiled.lines.mapNotNull { l -> voices[l.key]?.let { l.startFrame to it } })
                }
                // Lip sync now follows the real voices: reload the stage before recording.
                val loaded = CompletableDeferred<Unit>().also { loadedSignal = it }
                pushToStage(s, keepFrame = true)
                withTimeoutOrNull(30_000) { loaded.await() } ?: error("The 3D stage did not respond")

                _ui.update { it.copy(busy = "Making video…", progress = 0f) }
                val name = "${_ui.value.projectName.replace(Regex("[^A-Za-z0-9_-]+"), "_").ifBlank { "cartoon" }}_${System.currentTimeMillis()}.mp4"
                uri = withContext(Dispatchers.IO) {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, name)
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Polyform")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                } ?: error("Couldn't create the video file")
                pfd = withContext(Dispatchers.IO) { resolver.openFileDescriptor(uri, "rw") } ?: error("Couldn't open the video file")
                val w = s.settings.width; val h = s.settings.height
                encoder = withContext(Dispatchers.Default) { VideoEncoder(pfd.fileDescriptor, w, h, fps, audio) }
                val done = CompletableDeferred<Boolean>().also { recordDone = it }
                bridge?.send("record", "width" to w, "height" to h)
                cancelled = done.await()
                val enc = encoder; encoder = null
                if (!cancelled && enc != null) {
                    withContext(Dispatchers.Default) { enc.finish() }
                    withContext(Dispatchers.IO) {
                        pfd.close(); pfd = null
                        resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                    }
                    ok = true
                } else enc?.release()
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) cancelled = true
                else {
                    Log.e(TAG, "Video export failed", t)
                    _ui.update { it.copy(error = "Video export failed: ${t.message}") }
                }
                encoder?.release(); encoder = null
            } finally {
                runCatching { pfd?.close() }
                if (!ok) uri?.let { u -> withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { runCatching { resolver.delete(u, null, null) } } }
                _ui.update { it.copy(busy = null, progress = null, videoUri = if (ok) uri else null) }
                if (ok) say("Your video is ready and saved in Movies/Polyform.")
                else if (cancelled) say("Video export cancelled.")
                save()
            }
        }
    }

    // --- StudioBridge.Listener (called on the Godot thread) ----------------------------------

    override fun onStageReady() {
        _ui.update { it.copy(stageReady = true) }
        viewModelScope.launch { startWhenReady() }
    }

    override fun onSceneLoaded(frames: Int, fps: Int) {
        _ui.update { it.copy(frames = frames, fps = fps) }
        loadedSignal?.complete(Unit); loadedSignal = null
        // Refresh the project thumbnail from the stage once the scene has drawn.
        val id = meta?.id ?: projectId
        if (id != null && encoder == null) bridge?.send("snapshot", "path" to repo.thumbFile(id).absolutePath, "width" to 480)
    }

    override fun onFrame(frame: Int) = _ui.update { it.copy(frame = frame) }
    override fun onPlaying(playing: Boolean) = _ui.update { it.copy(playing = playing) }
    override fun onCameraMode(free: Boolean) = _ui.update { it.copy(freeCamera = free) }

    override fun onRecordFrame(index: Int, rgba: ByteArray, width: Int, height: Int) {
        val enc = encoder ?: return
        runCatching { enc.addFrameRgba(rgba, width, height) }.onFailure {
            Log.e(TAG, "Encoding frame $index failed", it)
            bridge?.send("cancel")
        }
        val total = _ui.value.frames.coerceAtLeast(1)
        _ui.update { it.copy(frame = index, progress = (index + 1f) / total, busy = "Making video… ${index + 1} / $total") }
    }

    override fun onRecordDone(cancelled: Boolean) {
        recordDone?.complete(cancelled); recordDone = null
    }

    override fun onStageError(message: String) {
        Log.w(TAG, "Stage: $message")
    }

    override fun onCleared() {
        encoder?.release(); encoder = null
        super.onCleared()
    }

    companion object { private const val TAG = "CartoonStudio" }
}
