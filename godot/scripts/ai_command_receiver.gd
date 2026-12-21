extends Node
## Link to the Android app. The app's "PolyformStudio" plugin sends JSON commands
## (load a scene, play, pause, seek, camera mode, record a video) and receives
## the timeline position and the recorded frames.

signal command_received(cmd: Dictionary)

const PLUGIN := "PolyformStudio"

var bridge: Object = null


func _ready() -> void:
	if Engine.has_singleton(PLUGIN):
		bridge = Engine.get_singleton(PLUGIN)
		bridge.connect("command", _on_command)


func has_bridge() -> bool:
	return bridge != null


func _on_command(json: String) -> void:
	var cmd = JSON.parse_string(json)
	if cmd is Dictionary:
		command_received.emit(cmd)
	else:
		send_error("Bad command: " + json.left(80))


func send_ready() -> void:
	if bridge:
		bridge.onStageReady()


func send_loaded(frames: int, fps: int) -> void:
	if bridge:
		bridge.onSceneLoaded(frames, fps)


func send_frame(frame: int) -> void:
	if bridge:
		bridge.onFrame(frame)


func send_playing(playing: bool) -> void:
	if bridge:
		bridge.onPlaying(playing)


func send_camera_mode(free: bool) -> void:
	if bridge:
		bridge.onCameraMode(free)


func send_record_frame(index: int, rgba: PackedByteArray, width: int, height: int) -> void:
	if bridge:
		bridge.onRecordFrame(index, rgba, width, height)


func send_record_done(cancelled: bool) -> void:
	if bridge:
		bridge.onRecordDone(cancelled)


func send_snapshot(path: String) -> void:
	if bridge:
		bridge.onSnapshot(path)


func send_error(message: String) -> void:
	push_warning(message)
	if bridge:
		bridge.onStageError(message)
