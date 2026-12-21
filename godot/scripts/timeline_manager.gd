extends Node
## Plays the scene timeline at the scene's frame rate and reports the current frame.

signal frame_changed(frame: int)
signal playing_changed(playing: bool)

var director
var playing := false
var loop := true
var frame := 0.0
var _last_reported := -1


func setup(d) -> void:
	director = d
	frame = 0.0
	_last_reported = -1
	seek(0)


func play() -> void:
	if director == null:
		return
	if frame >= director.frames - 1:
		frame = 0.0
	playing = true
	playing_changed.emit(true)


func pause() -> void:
	playing = false
	playing_changed.emit(false)


func seek(f: float) -> void:
	if director == null:
		return
	frame = clampf(f, 0.0, float(director.frames - 1))
	director.apply_frame(frame)
	_report()


func _process(delta: float) -> void:
	if not playing or director == null:
		return
	frame += delta * director.fps
	if frame >= director.frames - 1:
		if loop:
			frame = fmod(frame, float(director.frames))
		else:
			frame = director.frames - 1
			pause()
	director.apply_frame(frame)
	_report()


func _report() -> void:
	var f := int(frame)
	if f != _last_reported:
		_last_reported = f
		frame_changed.emit(f)
