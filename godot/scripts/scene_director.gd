extends RefCounted
## Builds the 3D stage from the render JSON that the app writes (see GodotSceneWriter.kt)
## and poses every node for a given frame.
##
## Node record: {id, kind: mesh|group|light|camera, prim, parent, t: [px,py,pz, rx,ry,rz, sx,sy,sz],
##   color: "#rrggbbaa", rough, metal, emit, visible, k: [frame, px..sz, frame, ...],
##   light: {color, energy, range}, fov}
## Rotations are Euler degrees applied Y * X * Z, which is Godot's default YXZ order.

const STRIDE := 10

var root: Node3D
var world_env: WorldEnvironment
var sun: DirectionalLight3D
var scene_camera: Camera3D
var fps := 25
var frames := 1
var easing := true
var title := ""

var _nodes := {}            # id -> Node3D
var _tracks: Array = []     # [Node3D, PackedFloat32Array]
var _meshes := {}
var _materials := {}


func clear() -> void:
	if root != null:
		root.queue_free()
	root = null
	world_env = null
	sun = null
	scene_camera = null
	_nodes.clear()
	_tracks.clear()


func build(data: Dictionary, parent: Node) -> void:
	clear()
	root = Node3D.new()
	root.name = "Stage"
	parent.add_child(root)
	fps = int(data.get("fps", 25))
	frames = maxi(1, int(data.get("frames", 1)))
	easing = bool(data.get("easing", true))
	title = str(data.get("title", ""))
	_build_environment(data.get("env", {}))
	var list: Array = data.get("nodes", [])
	# Create every node first, then parent them, so the order in the file does not matter.
	for rec in list:
		var n := _make_node(rec)
		if n == null:
			continue
		_nodes[str(rec.get("id", ""))] = n
	for rec in list:
		var n: Node3D = _nodes.get(str(rec.get("id", "")))
		if n == null:
			continue
		var p: Node3D = _nodes.get(str(rec.get("parent", "")), root)
		p.add_child(n)
		_apply(n, rec.get("t", []), 0)
		n.visible = bool(rec.get("visible", true))
		var k = rec.get("k", [])
		if k is Array and k.size() >= STRIDE * 2:
			_tracks.append([n, PackedFloat32Array(k)])
	var cam_id := str(data.get("camera", ""))
	if _nodes.get(cam_id) is Camera3D:
		scene_camera = _nodes[cam_id]


func apply_frame(frame: float) -> void:
	for tr in _tracks:
		var n: Node3D = tr[0]
		var k: PackedFloat32Array = tr[1]
		var count := k.size() / STRIDE
		if frame <= k[0]:
			_apply(n, k, 1)
			continue
		var last := (count - 1) * STRIDE
		if frame >= k[last]:
			_apply(n, k, last + 1)
			continue
		# Binary search for the segment that holds the frame.
		var lo := 0
		var hi := count - 1
		while hi - lo > 1:
			var mid := (lo + hi) >> 1
			if k[mid * STRIDE] <= frame:
				lo = mid
			else:
				hi = mid
		var a := lo * STRIDE
		var b := hi * STRIDE
		var t := (frame - k[a]) / maxf(0.0001, k[b] - k[a])
		if easing:
			t = t * t * (3.0 - 2.0 * t)
		n.position = Vector3(lerpf(k[a + 1], k[b + 1], t), lerpf(k[a + 2], k[b + 2], t), lerpf(k[a + 3], k[b + 3], t))
		n.rotation_degrees = Vector3(lerpf(k[a + 4], k[b + 4], t), lerpf(k[a + 5], k[b + 5], t), lerpf(k[a + 6], k[b + 6], t))
		n.scale = _safe_scale(Vector3(lerpf(k[a + 7], k[b + 7], t), lerpf(k[a + 8], k[b + 8], t), lerpf(k[a + 9], k[b + 9], t)))


func bounds_center() -> Vector3:
	return Vector3(0, 1, 0)


# --- building -----------------------------------------------------------------

func _apply(n: Node3D, t, o: int) -> void:
	if t == null or t.size() < o + 9:
		return
	n.position = Vector3(t[o], t[o + 1], t[o + 2])
	n.rotation_degrees = Vector3(t[o + 3], t[o + 4], t[o + 5])
	n.scale = _safe_scale(Vector3(t[o + 6], t[o + 7], t[o + 8]))


func _safe_scale(s: Vector3) -> Vector3:
	# A zero scale makes a singular basis; keep a tiny size instead (used for blinks and hidden parts).
	return Vector3(_nz(s.x), _nz(s.y), _nz(s.z))


func _nz(v: float) -> float:
	if absf(v) < 0.0005:
		return 0.0005 if v >= 0.0 else -0.0005
	return v


func _make_node(rec: Dictionary) -> Node3D:
	var kind := str(rec.get("kind", "group"))
	match kind:
		"mesh":
			var mi := MeshInstance3D.new()
			mi.mesh = _mesh(str(rec.get("prim", "cube")))
			mi.material_override = _material(rec)
			mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON
			return mi
		"light":
			var l: Dictionary = rec.get("light", {})
			var omni := OmniLight3D.new()
			omni.light_color = Color.html(str(l.get("color", "#fff1dc")))
			omni.light_energy = float(l.get("energy", 2.0))
			omni.omni_range = float(l.get("range", 8.0))
			omni.omni_attenuation = 1.2
			return omni
		"camera":
			var cam := Camera3D.new()
			cam.fov = float(rec.get("fov", 50.0))
			cam.near = 0.05
			cam.far = 500.0
			return cam
		_:
			return Node3D.new()


func _mesh(prim: String) -> Mesh:
	if _meshes.has(prim):
		return _meshes[prim]
	var m: Mesh
	match prim:
		"sphere", "icosphere":
			var s := SphereMesh.new()
			s.radius = 0.5
			s.height = 1.0
			s.radial_segments = 32
			s.rings = 16
			m = s
		"cylinder":
			var c := CylinderMesh.new()
			c.top_radius = 0.5
			c.bottom_radius = 0.5
			c.height = 1.0
			c.radial_segments = 32
			c.rings = 1
			m = c
		"cone":
			var c := CylinderMesh.new()
			c.top_radius = 0.0
			c.bottom_radius = 0.5
			c.height = 1.0
			c.radial_segments = 32
			c.rings = 1
			m = c
		"pyramid":
			var c := CylinderMesh.new()
			c.top_radius = 0.0
			c.bottom_radius = 0.6
			c.height = 1.0
			c.radial_segments = 4
			c.rings = 1
			m = c
		"torus":
			var t := TorusMesh.new()
			t.inner_radius = 0.3333
			t.outer_radius = 0.6667
			t.rings = 32
			t.ring_segments = 16
			m = t
		"plane":
			var p := PlaneMesh.new()
			p.size = Vector2(2, 2)
			m = p
		"capsule":
			var cp := CapsuleMesh.new()
			cp.radius = 0.3
			cp.height = 1.0
			cp.radial_segments = 24
			cp.rings = 6
			m = cp
		_:
			var b := BoxMesh.new()
			b.size = Vector3.ONE
			m = b
	_meshes[prim] = m
	return m


func _material(rec: Dictionary) -> Material:
	var key := "%s|%s|%s|%s" % [rec.get("color", "#b8bcc8ff"), rec.get("rough", 0.5), rec.get("metal", 0.0), rec.get("emit", 0.0)]
	if _materials.has(key):
		return _materials[key]
	var mat := StandardMaterial3D.new()
	var c := Color.html(str(rec.get("color", "#b8bcc8ff")))
	mat.albedo_color = c
	mat.roughness = clampf(float(rec.get("rough", 0.5)), 0.05, 1.0)
	mat.metallic = clampf(float(rec.get("metal", 0.0)), 0.0, 1.0)
	mat.metallic_specular = 0.35
	var emit := float(rec.get("emit", 0.0))
	if emit > 0.0:
		mat.emission_enabled = true
		mat.emission = Color(c.r, c.g, c.b)
		mat.emission_energy_multiplier = emit * 2.0
	if c.a < 0.99:
		mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	_materials[key] = mat
	return mat


func _build_environment(env: Dictionary) -> void:
	var sky_mat := ProceduralSkyMaterial.new()
	var top := Color.html(str(env.get("sky_top", "#4a90e2")))
	var bottom := Color.html(str(env.get("sky_bottom", "#cfe6ff")))
	sky_mat.sky_top_color = top
	sky_mat.sky_horizon_color = bottom
	sky_mat.ground_horizon_color = bottom
	sky_mat.ground_bottom_color = bottom.darkened(0.35)
	sky_mat.sun_angle_max = 20.0
	var sky := Sky.new()
	sky.sky_material = sky_mat
	var e := Environment.new()
	e.background_mode = Environment.BG_SKY
	e.sky = sky
	e.ambient_light_source = Environment.AMBIENT_SOURCE_SKY
	e.ambient_light_energy = float(env.get("ambient", 0.6)) * 0.75
	e.tonemap_mode = Environment.TONE_MAPPER_FILMIC
	e.tonemap_exposure = float(env.get("exposure", 1.0))
	e.glow_enabled = true
	e.glow_intensity = 0.4
	e.glow_hdr_threshold = 1.2
	world_env = WorldEnvironment.new()
	world_env.environment = e
	root.add_child(world_env)

	sun = DirectionalLight3D.new()
	var az := deg_to_rad(float(env.get("sun_azimuth", 35.0)))
	var el := deg_to_rad(float(env.get("sun_elevation", 55.0)))
	var to_sun := Vector3(cos(el) * sin(az), sin(el), cos(el) * cos(az)).normalized()
	sun.light_color = Color.html(str(env.get("sun_color", "#fff6e8")))
	sun.light_energy = float(env.get("sun_intensity", 2.8)) * 0.36
	sun.shadow_enabled = true
	sun.shadow_blur = 1.5
	sun.directional_shadow_mode = DirectionalLight3D.SHADOW_PARALLEL_2_SPLITS
	sun.directional_shadow_max_distance = 40.0
	root.add_child(sun)
	# The light shines along its -Z axis, so point that away from the sun.
	var up := Vector3.UP if absf(to_sun.y) < 0.99 else Vector3.FORWARD
	sun.look_at_from_position(Vector3.ZERO, -to_sun, up)
