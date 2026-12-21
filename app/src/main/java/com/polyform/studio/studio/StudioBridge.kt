package com.polyform.studio.studio

import org.godotengine.godot.Godot
import org.godotengine.godot.plugin.GodotPlugin
import org.godotengine.godot.plugin.SignalInfo
import org.godotengine.godot.plugin.UsedByGodot
import org.json.JSONObject

/**
 * Link between the app and the Godot stage (godot/scripts/ai_command_receiver.gd).
 * The app sends JSON commands through the "command" signal; Godot calls back the
 * @UsedByGodot methods on its own thread.
 */
class StudioBridge(godot: Godot, private val listener: Listener) : GodotPlugin(godot) {

    interface Listener {
        fun onStageReady()
        fun onSceneLoaded(frames: Int, fps: Int)
        fun onFrame(frame: Int)
        fun onPlaying(playing: Boolean)
        fun onCameraMode(free: Boolean)
        /** Called on the Godot thread for every recorded frame; blocking here paces the recording. */
        fun onRecordFrame(index: Int, rgba: ByteArray, width: Int, height: Int)
        fun onRecordDone(cancelled: Boolean)
        fun onStageError(message: String)
        fun onSnapshot(path: String) {}
    }

    @Volatile var ready = false
        private set

    override fun getPluginName() = NAME

    override fun getPluginSignals(): Set<SignalInfo> = setOf(COMMAND)

    fun send(op: String, vararg args: Pair<String, Any?>) {
        val json = JSONObject().put("op", op)
        args.forEach { (k, v) -> json.put(k, v) }
        val text = json.toString()
        runOnRenderThread { emitSignal(COMMAND.name, text) }
    }

    @UsedByGodot fun onStageReady() { ready = true; listener.onStageReady() }
    @UsedByGodot fun onSceneLoaded(frames: Int, fps: Int) = listener.onSceneLoaded(frames, fps)
    @UsedByGodot fun onFrame(frame: Int) = listener.onFrame(frame)
    @UsedByGodot fun onPlaying(playing: Boolean) = listener.onPlaying(playing)
    @UsedByGodot fun onCameraMode(free: Boolean) = listener.onCameraMode(free)
    @UsedByGodot fun onRecordFrame(index: Int, rgba: ByteArray, width: Int, height: Int) = listener.onRecordFrame(index, rgba, width, height)
    @UsedByGodot fun onRecordDone(cancelled: Boolean) = listener.onRecordDone(cancelled)
    @UsedByGodot fun onStageError(message: String) = listener.onStageError(message)
    @UsedByGodot fun onSnapshot(path: String) = listener.onSnapshot(path)

    companion object {
        const val NAME = "PolyformStudio"
        private val COMMAND = SignalInfo("command", String::class.java)
    }
}
