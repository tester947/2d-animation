extends Node
## Root of the Cartoon Studio stage. Wires the scene director, timeline, cameras,
## video recorder and the link to the Android app together.
##
## Desktop testing (no app): godot --path godot -- --scene=/path/scene.json [--record=/out/dir] [--size=640x360]

const SceneDirector = preload("res://scripts/scene_director.gd")
const CameraManager = preload("res://scripts/camera_manager.gd")
const TimelineManager = preload("res://scripts/timeline_manager.gd")
const VideoRecorder = preload("res://scripts/video_recorder.gd")
const CommandReceiver = preload("res://scripts/ai_command_receiver.gd")

var director = SceneDirector.new()
var cameras: Node
var timeline: Node
var recorder: Node
var receiver: Node
var world: Node3D


func _ready() -> void:
	world = Node3D.new()
	world.name = "World"
	add_child(world)
	cameras = CameraManager.new()
	cameras.name = "Cameras"
	add_child(cameras)
	timeline = TimelineManager.new()
	timeline.name = "Timeline"
	add_child(timeline)
	recorder = VideoRecorder.new()
	recorder.name = "Recorder"
	add_child(recorder)
	receiver = CommandReceiver.new()
	receiver.name = "AppLink"
	add_child(receiver)

	receiver.command_received.connect(_on_command)
	timeline.frame_changed.connect(receiver.send_frame)
	timeline.playing_changed.connect(receiver.send_playing)
	cameras.mode_changed.connect(receiver.send_camera_mode)
	recorder.finished.connect(receiver.send_record_done)
	_show_placeholder()
	receiver.send_ready()
	_run_desktop_args()


func _on_command(cmd: Dictionary) -> void:
	match str(cmd.get("op", "")):
		"load":
			load_scene_file(str(cmd.get("path", "")), bool(cmd.get("keep_frame", false)))
		"play":
			timeline.play()
		"pause":
			timeline.pause()
		"toggle":
			if timeline.playing:
				timeline.pause()
			else:
				timeline.play()
		"seek":
			timeline.pause()
			timeline.seek(float(cmd.get("frame", 0)))
		"camera":
			cameras.set_free(str(cmd.get("mode", "scene")) == "free")
		"record":
			cameras.set_free(false)
			recorder.record(director, timeline, cameras, int(cmd.get("width", 1280)), int(cmd.get("height", 720)), receiver.send_record_frame)
		"cancel":
			recorder.cancel()
		"snapshot":
			_snapshot(str(cmd.get("path", "")), int(cmd.get("width", 480)))
		_:
			receiver.send_error("Unknown command " + str(cmd.get("op", "")))


func load_scene_file(path: String, keep_frame := false) -> bool:
	var text := FileAccess.get_file_as_string(path)
	if text.is_empty():
		receiver.send_error("Could not read scene " + path)
		return false
	var data = JSON.parse_string(text)
	if not (data is Dictionary):
		receiver.send_error("Scene file is not valid JSON")
		return false
	var frame: float = timeline.frame if keep_frame else 0.0
	var was_free: bool = cameras.free_mode
	timeline.pause()
	var placeholder := world.get_node_or_null("Placeholder")
	if placeholder != null:
		world.remove_child(placeholder)
		placeholder.queue_free()
	director.build(data, world)
	timeline.setup(director)
	cameras.attach(director.scene_camera)
	if keep_frame and was_free:
		cameras.set_free(true)
	timeline.seek(minf(frame, float(director.frames - 1)))
	receiver.send_loaded(director.frames, director.fps)
	return true


func _snapshot(path: String, width: int) -> void:
	# Saves what the stage shows (used for the project thumbnail).
	await RenderingServer.frame_post_draw
	var img := get_viewport().get_texture().get_image()
	if img == null or path.is_empty():
		return
	if img.get_width() > width:
		img.resize(width, int(img.get_height() * float(width) / img.get_width()), Image.INTERPOLATE_BILINEAR)
	img.save_png(path)
	receiver.send_snapshot(path)


func _show_placeholder() -> void:
	# A soft studio backdrop shown until the first scene arrives.
	var env := Environment.new()
	env.background_mode = Environment.BG_COLOR
	env.background_color = Color(0.09, 0.06, 0.16)
	env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	env.ambient_light_color = Color(0.6, 0.55, 0.8)
	var we := WorldEnvironment.new()
	we.name = "Placeholder"
	we.environment = env
	world.add_child(we)
	cameras.set_free(true)


func _run_desktop_args() -> void:
	var scene_path := ""
	var record_dir := ""
	var size := Vector2i(1280, 720)
	var only: Array = []
	for a in OS.get_cmdline_user_args():
		if a.begins_with("--scene="):
			scene_path = a.substr(8)
		elif a.begins_with("--record="):
			record_dir = a.substr(9)
		elif a.begins_with("--frames="):
			for f in a.substr(9).split(","):
				only.append(int(f))
		elif a.begins_with("--size="):
			var p := a.substr(7).split("x")
			size = Vector2i(int(p[0]), int(p[1]))
	if scene_path.is_empty():
		return
	if not load_scene_file(scene_path):
		get_tree().quit(1)
		return
	if record_dir.is_empty():
		timeline.play()
		return
	DirAccess.make_dir_recursive_absolute(record_dir)
	var every := maxi(1, director.frames / 8)
	var sink := func(i: int, rgba: PackedByteArray, w: int, h: int) -> void:
		if not only.is_empty() or i % every == 0 or i == director.frames - 1:
			var img := Image.create_from_data(w, h, false, Image.FORMAT_RGBA8, rgba)
			img.save_png("%s/frame_%04d.png" % [record_dir, i])
	recorder.finished.connect(func(_c): get_tree().quit(0))
	recorder.record(director, timeline, cameras, size.x, size.y, sink, only)
