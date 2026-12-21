extends Node
## Renders every frame of the timeline offscreen at the video size, through the story camera,
## and hands the RGBA pixels to the app, which encodes the MP4 (H.264 + AAC).

signal progress(done: int, total: int)
signal finished(cancelled: bool)

var recording := false
var _cancel := false


func cancel() -> void:
	_cancel = true


## sink: Callable(index: int, rgba: PackedByteArray, width: int, height: int)
func record(director, timeline, cameras, width: int, height: int, sink: Callable, only: Array = []) -> void:
	if recording or director == null:
		return
	recording = true
	_cancel = false
	timeline.pause()
	var view := SubViewport.new()
	view.size = Vector2i(width, height)
	view.own_world_3d = false
	view.world_3d = get_viewport().world_3d
	view.msaa_3d = Viewport.MSAA_4X
	view.render_target_update_mode = SubViewport.UPDATE_ALWAYS
	view.transparent_bg = false
	add_child(view)
	var cam := Camera3D.new()
	view.add_child(cam)
	var source: Camera3D = director.scene_camera if director.scene_camera != null else cameras.free_camera
	cam.fov = source.fov
	cam.near = source.near
	cam.far = source.far
	cam.make_current()
	var total: int = director.frames
	var order: Array = only if not only.is_empty() else range(total)
	for i in order:
		if _cancel:
			break
		director.apply_frame(float(i))
		cam.global_transform = source.global_transform
		cam.fov = source.fov
		await RenderingServer.frame_post_draw
		var img := view.get_texture().get_image()
		if img == null:
			continue
		if img.get_format() != Image.FORMAT_RGBA8:
			img.convert(Image.FORMAT_RGBA8)
		sink.call(i, img.get_data(), img.get_width(), img.get_height())
		progress.emit(i + 1, total)
	view.queue_free()
	recording = false
	timeline.seek(timeline.frame)
	finished.emit(_cancel)
