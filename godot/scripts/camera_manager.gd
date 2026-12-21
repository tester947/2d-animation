extends Node
## Switches between the story camera from the scene JSON and a free orbit camera
## that the user moves with one finger (orbit) and two fingers (pinch to zoom, drag to pan).

signal mode_changed(free: bool)

var free_camera: Camera3D
var scene_camera: Camera3D
var free_mode := false

var _target := Vector3(0, 1, 0)
var _yaw := 0.0
var _pitch := -12.0
var _distance := 9.0
var _touches := {}
var _pinch_start := 0.0
var _pinch_distance := 9.0


func _ready() -> void:
	free_camera = Camera3D.new()
	free_camera.name = "FreeCamera"
	free_camera.fov = 50.0
	free_camera.near = 0.05
	free_camera.far = 500.0
	add_child(free_camera)
	_update_free()


func attach(cam: Camera3D) -> void:
	scene_camera = cam
	set_free(scene_camera == null)


func set_free(on: bool) -> void:
	if on and not free_mode and scene_camera != null:
		# Start orbiting from where the story camera is looking.
		var t := scene_camera.global_transform
		var forward := -t.basis.z
		_target = t.origin + forward * clampf(_distance, 4.0, 14.0)
		var d := t.origin - _target
		_distance = d.length()
		_yaw = rad_to_deg(atan2(d.x, d.z))
		_pitch = -rad_to_deg(asin(clampf(d.y / maxf(_distance, 0.001), -1.0, 1.0)))
		free_camera.fov = scene_camera.fov
	free_mode = on or scene_camera == null
	if free_mode:
		_update_free()
		free_camera.make_current()
	elif scene_camera != null:
		scene_camera.make_current()
	mode_changed.emit(free_mode)


func reset_view(center: Vector3) -> void:
	_target = center
	_yaw = 0.0
	_pitch = -12.0
	_distance = 9.0
	_update_free()


func _update_free() -> void:
	_pitch = clampf(_pitch, -85.0, 85.0)
	_distance = clampf(_distance, 1.0, 60.0)
	var rot := Basis.from_euler(Vector3(deg_to_rad(_pitch), deg_to_rad(_yaw), 0.0))
	var pos := _target + rot * Vector3(0, 0, _distance)
	free_camera.global_transform = Transform3D(rot, pos)


func _unhandled_input(event: InputEvent) -> void:
	if event is InputEventScreenTouch:
		if event.pressed:
			_touches[event.index] = event.position
		else:
			_touches.erase(event.index)
		if _touches.size() == 2:
			var p: Array = _touches.values()
			_pinch_start = (p[0] as Vector2).distance_to(p[1])
			_pinch_distance = _distance
	elif event is InputEventScreenDrag:
		var prev: Vector2 = _touches.get(event.index, event.position)
		_touches[event.index] = event.position
		if not free_mode:
			set_free(true)
		if _touches.size() == 1:
			_yaw -= event.relative.x * 0.3
			_pitch -= event.relative.y * 0.3
		elif _touches.size() >= 2:
			var p: Array = _touches.values()
			var span := (p[0] as Vector2).distance_to(p[1])
			if _pinch_start > 1.0 and span > 1.0:
				_distance = _pinch_distance * _pinch_start / span
			var move: Vector2 = (event.position - prev) * 0.5
			var basis := free_camera.global_transform.basis
			_target += (-basis.x * move.x + basis.y * move.y) * _distance * 0.0015
		_update_free()
	elif event is InputEventMouseMotion and (event.button_mask & MOUSE_BUTTON_MASK_LEFT):
		if not free_mode:
			set_free(true)
		_yaw -= event.relative.x * 0.3
		_pitch -= event.relative.y * 0.3
		_update_free()
	elif event is InputEventMouseButton and event.pressed:
		if event.button_index == MOUSE_BUTTON_WHEEL_UP:
			_distance *= 0.9
			_update_free()
		elif event.button_index == MOUSE_BUTTON_WHEEL_DOWN:
			_distance *= 1.1
			_update_free()
