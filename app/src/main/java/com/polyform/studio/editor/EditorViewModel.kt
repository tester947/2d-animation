package com.polyform.studio.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.polyform.studio.StudioApp
import com.polyform.studio.ai.cartoon.CartoonCompiler
import com.polyform.studio.ai.cartoon.CartoonEditor
import com.polyform.studio.ai.cartoon.CartoonLibrary
import com.polyform.studio.ai.cartoon.CartoonPlanner
import com.polyform.studio.ai.cartoon.CartoonScene
import com.polyform.studio.ai.cartoon.CartoonValidator
import com.polyform.studio.ai.AnimationKind
import com.polyform.studio.ai.CommandInterpreter
import com.polyform.studio.ai.MaterialPreset
import com.polyform.studio.ai.StudioActions
import com.polyform.studio.core.math.Mat4
import com.polyform.studio.core.math.Ray
import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.MeshOps
import com.polyform.studio.core.mesh.PrimitiveType
import com.polyform.studio.core.mesh.Primitives
import com.polyform.studio.core.mesh.UvProjection
import com.polyform.studio.core.scene.Animator
import com.polyform.studio.core.scene.Environment
import com.polyform.studio.core.scene.Keyframe
import com.polyform.studio.core.scene.MaterialData
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.ProjectMeta
import com.polyform.studio.core.scene.Scene
import com.polyform.studio.core.scene.SceneMath
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.core.scene.Transform
import com.polyform.studio.core.scene.newId
import com.polyform.studio.io.ExportBuilder
import com.polyform.studio.io.GlbExporter
import com.polyform.studio.io.GlbImporter
import com.polyform.studio.io.ImportedPart
import com.polyform.studio.io.ObjExporter
import com.polyform.studio.io.ObjImporter
import com.polyform.studio.io.StlExporter
import com.polyform.studio.io.StlImporter
import com.polyform.studio.render.BrushCursor
import com.polyform.studio.render.CaptureRequest
import com.polyform.studio.render.EditOverlay
import com.polyform.studio.render.OrbitCamera
import com.polyform.studio.render.RenderItem
import com.polyform.studio.render.RenderLight
import com.polyform.studio.render.RenderSnapshot
import com.polyform.studio.render.StudioRenderer
import com.polyform.studio.render.ViewportInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

enum class ExportFormat(val ext: String, val mime: String) { GLB("glb", "model/gltf-binary"), OBJ("obj", "text/plain"), STL("stl", "model/stl") }

private class HistoryEntry(val scene: Scene, val meshes: Map<String, Mesh>, val selectedId: String?)

class EditorViewModel(app: Application) : AndroidViewModel(app), ViewportInput, StudioActions {
    private val studio = app as StudioApp
    private val repo = studio.repository

    val camera = OrbitCamera()
    private val meshes = ConcurrentHashMap<String, Mesh>()
    private val _scene = MutableStateFlow(Scene())
    val scene: StateFlow<Scene> = _scene
    private val _ui = MutableStateFlow(EditorUi())
    val ui: StateFlow<EditorUi> = _ui
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages
    private val _renderResult = MutableStateFlow<Bitmap?>(null)
    val renderResult: StateFlow<Bitmap?> = _renderResult

    @Volatile var snapshot = RenderSnapshot(); private set
    var renderer: StudioRenderer? = null
    /** Set by the viewport; asks the GL view to draw a frame (rendering is on demand to save battery). */
    var invalidate: (() -> Unit)? = null
    private var meta: ProjectMeta? = null
    private val undo = ArrayDeque<HistoryEntry>(); private val redo = ArrayDeque<HistoryEntry>()
    private var playJob: Job? = null; private var autosaveJob: Job? = null
    private var editTris: Set<Int> = emptySet(); private var editVerts: IntArray = IntArray(0)
    private var cursor: BrushCursor? = null
    private val interpreter = CommandInterpreter(this)
    private val density get() = getApplication<Application>().resources.displayMetrics.density

    // ---------------------------------------------------------------- lifecycle

    val currentProjectId: String? get() = meta?.id

    fun open(projectId: String) {
        if (meta?.id == projectId) return
        viewModelScope.launch {
            runCatching { repo.load(projectId) }.onSuccess { p ->
                meta = p.meta; meshes.clear(); meshes.putAll(p.meshes)
                _scene.value = p.scene
                undo.clear(); redo.clear()
                _ui.update { it.copy(loading = false, projectName = p.meta.name, frame = 0, selectedId = null) }
                frameAll()
                rebuild()
                startAutosave()
            }.onFailure {
                _ui.update { it.copy(loading = false) }
                toast("Could not open project: ${it.message}")
            }
        }
    }

    private fun startAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch { while (isActive) { delay(45_000); if (_ui.value.dirty && !_ui.value.playing) save(thumbnail = false, quiet = true) } }
    }

    override fun onCleared() { playJob?.cancel(); super.onCleared() }

    fun save(thumbnail: Boolean = true, quiet: Boolean = false, then: (() -> Unit)? = null) {
        val m = meta ?: return
        _ui.update { it.copy(saving = true) }
        val sceneNow = _scene.value; val meshesNow = HashMap(meshes)
        studio.appScope.launch {
            val thumb = if (thumbnail) kotlinx.coroutines.withTimeoutOrNull(2500) { capture(480, 360, includeHelpers = false, sceneCamera = null, transparent = false) } else null
            runCatching { repo.save(m, sceneNow, meshesNow, thumb) }
                .onSuccess { meta = it; _ui.update { u -> u.copy(saving = false, dirty = false) }; if (!quiet) toast("Project saved") }
                .onFailure { _ui.update { u -> u.copy(saving = false) }; toast("Save failed: ${it.message}") }
            then?.invoke()
        }
    }

    private fun toast(s: String) { _messages.tryEmit(s) }

    // ---------------------------------------------------------------- history

    private fun pushUndo() {
        undo.addLast(HistoryEntry(_scene.value, HashMap(meshes), _ui.value.selectedId))
        while (undo.size > 40) undo.removeFirst()
        redo.clear()
        _ui.update { it.copy(canUndo = true, canRedo = false, dirty = true) }
    }

    private fun restore(e: HistoryEntry) {
        meshes.clear(); meshes.putAll(e.meshes); _scene.value = e.scene
        clearEditSelection()
        _ui.update { it.copy(selectedId = e.selectedId?.takeIf { id -> e.scene.byId(id) != null }, canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(), dirty = true) }
        rebuild()
    }

    fun undo() { val e = undo.removeLastOrNull() ?: return; redo.addLast(HistoryEntry(_scene.value, HashMap(meshes), _ui.value.selectedId)); restore(e) }
    fun redo() { val e = redo.removeLastOrNull() ?: return; undo.addLast(HistoryEntry(_scene.value, HashMap(meshes), _ui.value.selectedId)); restore(e) }

    /** Apply a scene change; records undo unless [record] is false (used during drags). */
    private fun commit(record: Boolean = true, f: (Scene) -> Scene) {
        if (record) pushUndo() else _ui.update { it.copy(dirty = true) }
        _scene.value = f(_scene.value)
        rebuild()
    }

    private fun updateObject(id: String, record: Boolean = true, f: (SceneObject) -> SceneObject) =
        commit(record) { s -> s.copy(objects = s.objects.map { if (it.id == id) f(it) else it }) }

    /** Copy-on-write so undo snapshots keep the old geometry. */
    private fun ownMesh(meshId: String): Mesh { val m = meshes[meshId]!!.copy(); meshes[meshId] = m; return m }

    // ---------------------------------------------------------------- render snapshot

    fun rebuild() {
        val s = _scene.value; val ui = _ui.value
        val world = SceneMath.worldMatrices(s, ui.frame.toFloat())
        val texDir = meta?.let { repo.textureDir(it.id) }
        val sel = ui.selectedId
        val selectedTree = sel?.let { setOf(it) + s.descendants(it).map { d -> d.id } } ?: emptySet()
        val items = ArrayList<RenderItem>(); val lights = ArrayList<RenderLight>()
        var verts = 0; var tris = 0
        for (o in s.objects) {
            if (!SceneMath.isVisible(s, o)) continue
            val m = world[o.id] ?: continue
            val isSel = o.id in selectedTree && ui.mode == EditorMode.OBJECT
            when (o.kind) {
                ObjectKind.MESH -> {
                    val mesh = o.meshId?.let { meshes[it] } ?: continue
                    verts += mesh.vertexCount; tris += mesh.triangleCount
                    val mat = o.material
                    items += RenderItem(mesh, m, mat.baseColor, mat.metallic, mat.roughness, mat.emission,
                        mat.texture?.let { t -> texDir?.let { File(it, t).absolutePath } }, mat.uvScale, o.smoothShading,
                        selected = isSel && ui.mode == EditorMode.OBJECT)
                }
                ObjectKind.POINT_LIGHT, ObjectKind.SPOT_LIGHT -> {
                    val pos = Vec3(m[12], m[13], m[14])
                    val dir = Mat4.transformDir(m, Vec3(0f, -1f, 0f)).normalized()
                    lights += RenderLight(pos, dir, o.lightColor, o.lightIntensity, o.lightRange, o.kind == ObjectKind.SPOT_LIGHT, o.spotAngle)
                    val helper = Mat4.mul(Mat4.translation(pos), Mat4.mul(Mat4.rotation(o.transform.rotation), Mat4.identity()))
                    items += RenderItem(Helpers.light, helper, if (isSel) 0xFFFF8C1A.toInt() else o.lightColor, 0f, 1f, 0f, null, 1f, true, false, unlit = true, exportable = false)
                    if (o.kind == ObjectKind.SPOT_LIGHT) items += RenderItem(Helpers.camera, Mat4.mul(helper, Mat4.rotX(-90f)), if (isSel) 0xFFFF8C1A.toInt() else 0xFFFFE082.toInt(), 0f, 1f, 0f, null, 1f, false, false, unlit = true, exportable = false)
                }
                ObjectKind.CAMERA -> if (!(ui.lookThrough && s.activeCameraId == o.id)) {
                    items += RenderItem(Helpers.camera, stripScale(m), if (isSel) 0xFFFF8C1A.toInt() else if (s.activeCameraId == o.id) 0xFF7C5CFF.toInt() else 0xFFB0B4C0.toInt(), 0f, 1f, 0f, null, 1f, false, false, unlit = true, exportable = false)
                }
                ObjectKind.GROUP -> items += RenderItem(Helpers.group, stripScale(m), if (isSel) 0xFFFF8C1A.toInt() else 0xFF6C7080.toInt(), 0f, 1f, 0f, null, 1f, false, false, unlit = true, exportable = false)
            }
        }
        val edit = if (ui.mode == EditorMode.EDIT) selectedMeshObject()?.let { o -> EditOverlay(meshes[o.meshId]!!, world[o.id]!!, editVerts) } else null
        snapshot = RenderSnapshot(items, lights, s.environment, edit, if (ui.mode == EditorMode.SCULPT) cursor else null)
        if (ui.lookThrough) {
            val cam = s.byId(s.activeCameraId)
            camera.override = cam?.let { world[it.id]?.let { w -> stripScale(w) to it.fov } }
            if (cam == null) _ui.update { it.copy(lookThrough = false) }
        } else camera.override = null
        if (verts != ui.vertexCount || tris != ui.triangleCount) _ui.update { it.copy(vertexCount = verts, triangleCount = tris) }
        invalidate?.invoke()
    }

    private fun stripScale(m: FloatArray): FloatArray {
        val r = m.copyOf()
        for (c in 0 until 3) { val l = Vec3(m[c * 4], m[c * 4 + 1], m[c * 4 + 2]).length().coerceAtLeast(1e-6f); for (k in 0 until 3) r[c * 4 + k] = m[c * 4 + k] / l }
        return r
    }

    // ---------------------------------------------------------------- selection & panels

    val selected: SceneObject? get() = _scene.value.byId(_ui.value.selectedId)
    private fun selectedMeshObject() = selected?.takeIf { it.kind == ObjectKind.MESH && it.meshId != null && meshes.containsKey(it.meshId) }

    fun select(id: String?) {
        _ui.update { it.copy(selectedId = id) }
        clearEditSelection()
        if (id == null && _ui.value.mode != EditorMode.OBJECT) setMode(EditorMode.OBJECT)
        rebuild()
    }

    fun setPanel(p: Panel) = _ui.update { it.copy(panel = if (it.panel == p) Panel.NONE else p) }
    fun closePanel() = _ui.update { it.copy(panel = Panel.NONE) }
    fun setTool(t: Tool) = _ui.update { it.copy(tool = t) }
    fun setAxis(a: Axis) = _ui.update { it.copy(axis = a) }
    fun toggleSnap() = _ui.update { it.copy(snap = !it.snap) }
    fun setBrush(b: BrushSettings) = _ui.update { it.copy(brush = b) }

    fun setMode(mode: EditorMode) {
        if (mode == _ui.value.mode) return
        if (mode != EditorMode.OBJECT) {
            val o = selectedMeshObject() ?: run { toast("Select a mesh object first"); return }
            prepareEditable(o, minVerts = if (mode == EditorMode.SCULPT) 6000 else 0)
        }
        stopPlayback()
        clearEditSelection(); cursor = null
        _ui.update {
            it.copy(mode = mode, panel = when (mode) { EditorMode.SCULPT -> Panel.NONE; EditorMode.EDIT -> Panel.EDIT; else -> if (it.panel == Panel.SCULPT || it.panel == Panel.EDIT) Panel.NONE else it.panel },
                tool = if (mode == EditorMode.EDIT) Tool.SELECT else it.tool)
        }
        rebuild()
    }

    /** Welds (and densifies for sculpting) the mesh so vertex edits don't tear seams. */
    private fun prepareEditable(o: SceneObject, minVerts: Int) {
        val id = o.meshId ?: return
        var m = meshes[id] ?: return
        val needsWeld = MeshOps.weld(m).vertexCount != m.vertexCount
        if (!needsWeld && m.vertexCount >= minVerts) return
        pushUndo()
        if (needsWeld) m = MeshOps.weld(m)
        var guard = 0
        while (m.vertexCount < minVerts && m.triangleCount * 4 <= 400_000 && guard++ < 6) m = MeshOps.subdivide(m)
        meshes[id] = m
        if (!o.smoothShading) updateObject(o.id, record = false) { it.copy(smoothShading = true) }
        toast(if (minVerts > 0) "Prepared mesh for sculpting (${m.vertexCount} vertices)" else "Mesh ready for editing")
    }

    private fun clearEditSelection() { editTris = emptySet(); editVerts = IntArray(0); _ui.update { it.copy(editSelectionCount = 0) } }
    fun setEditSelect(s: EditSelect) { _ui.update { it.copy(editSelect = s) }; clearEditSelection(); rebuild() }

    // ---------------------------------------------------------------- picking

    private fun pick(x: Float, y: Float, ray: Ray = camera.ray(x, y)): Pair<SceneObject, Float>? {
        val s = _scene.value
        val world = SceneMath.worldMatrices(s, _ui.value.frame.toFloat())
        var best: Pair<SceneObject, Float>? = null
        for (o in s.objects) {
            if (!SceneMath.isVisible(s, o)) continue
            if (_ui.value.lookThrough && o.id == s.activeCameraId) continue
            val w = world[o.id] ?: continue
            val mesh = when (o.kind) {
                ObjectKind.MESH -> o.meshId?.let { meshes[it] }
                ObjectKind.CAMERA, ObjectKind.GROUP -> if (o.kind == ObjectKind.CAMERA) Helpers.camera else Helpers.group
                else -> Helpers.light
            } ?: continue
            val m = if (o.kind == ObjectKind.MESH) w else stripScale(w)
            // Helpers are small: give them a generous hit radius using screen distance.
            if (o.kind != ObjectKind.MESH) {
                val sp = camera.project(Vec3(m[12], m[13], m[14])) ?: continue
                if (kotlin.math.hypot(sp.x - x, sp.y - y) < 28 * density) {
                    val d = (Vec3(m[12], m[13], m[14]) - ray.origin).length()
                    if (best == null || d < best.second) best = o to d
                }
                continue
            }
            val inv = Mat4.invert(m)
            val lo = Mat4.transformPoint(inv, ray.origin)
            val ld = Mat4.transformDir(inv, ray.dir)
            val hit = MeshOps.raycast(mesh, Ray(lo, ld)) ?: continue
            val wp = Mat4.transformPoint(m, hit.point)
            val d = (wp - ray.origin).length()
            if (best == null || d < best.second) best = o to d
        }
        return best
    }

    private data class LocalHit(val point: Vec3, val normal: Vec3, val tri: Int, val worldDist: Float)

    private fun hitSelectedLocal(x: Float, y: Float): LocalHit? {
        val o = selectedMeshObject() ?: return null
        val mesh = meshes[o.meshId]!!
        val w = SceneMath.worldMatrices(_scene.value, _ui.value.frame.toFloat())[o.id] ?: return null
        val ray = camera.ray(x, y); val inv = Mat4.invert(w)
        val hit = MeshOps.raycast(mesh, Ray(Mat4.transformPoint(inv, ray.origin), Mat4.transformDir(inv, ray.dir))) ?: return null
        val a = mesh.pos(mesh.indices[hit.triangle * 3]); val b = mesh.pos(mesh.indices[hit.triangle * 3 + 1]); val c = mesh.pos(mesh.indices[hit.triangle * 3 + 2])
        return LocalHit(hit.point, ((b - a) cross (c - a)).normalized(), hit.triangle, (Mat4.transformPoint(w, hit.point) - ray.origin).length())
    }

    // ---------------------------------------------------------------- viewport input

    override fun onTap(x: Float, y: Float) {
        val ui = _ui.value
        if (ui.playing) return
        when (ui.mode) {
            EditorMode.OBJECT -> {
                val hit = pick(x, y)?.first
                if (hit == null) { select(null); return }
                // Tap selects the whole model first; tapping again drills down to the part.
                val s = _scene.value
                var root: SceneObject = hit; var guard = 0
                while (root.parentId != null && guard++ < 32) root = s.byId(root.parentId) ?: break
                val cur = ui.selectedId
                val inCurrentTree = cur != null && (cur == hit.id || s.descendants(cur).any { it.id == hit.id })
                select(if (inCurrentTree && cur != hit.id) hit.id else if (cur == hit.id) hit.id else root.id)
            }
            EditorMode.EDIT -> editTap(x, y)
            EditorMode.SCULPT -> { beginSculpt(x, y)?.let { endSculpt() } }
        }
    }

    override fun onDoubleTap(x: Float, y: Float) {
        if (_ui.value.mode == EditorMode.OBJECT) pick(x, y)?.first?.let { select(it.id) }
        frameSelected()
    }

    private var dragKind = 0 // 0 none, 1 object transform, 2 edit transform, 3 sculpt
    private var dragStart: Transform? = null
    private var dragAccum = Vec3.ZERO
    private var dragDepth = 1f
    private var editOrig: FloatArray? = null
    private var editCentroid = Vec3.ZERO
    private var stroke: SculptStroke? = null
    private var lastDab: Vec3? = null

    override fun onDragStart(x: Float, y: Float): Boolean {
        val ui = _ui.value
        if (ui.playing) return false
        dragKind = 0
        when (ui.mode) {
            EditorMode.SCULPT -> if (beginSculpt(x, y) != null) dragKind = 3
            EditorMode.EDIT -> if (ui.tool != Tool.SELECT && editVerts.isNotEmpty() && nearEditSelection(x, y)) beginEditDrag().also { dragKind = 2 }
            EditorMode.OBJECT -> {
                val o = selected ?: return false
                if (ui.tool == Tool.SELECT) return false
                val w = SceneMath.worldMatrices(_scene.value, ui.frame.toFloat())[o.id] ?: return false
                val center = Vec3(w[12], w[13], w[14])
                val sp = camera.project(center)
                val onObject = pick(x, y)?.first?.let { h -> h.id == o.id || _scene.value.descendants(o.id).any { it.id == h.id } } == true
                val nearCenter = sp != null && kotlin.math.hypot(sp.x - x, sp.y - y) < 70 * density
                if (onObject || nearCenter) {
                    pushUndo()
                    dragStart = Animator.evaluate(o, ui.frame.toFloat(), _scene.value.animation.easing)
                    dragAccum = Vec3.ZERO
                    dragDepth = (center - camera.eye()).length()
                    dragKind = 1
                }
            }
        }
        return dragKind != 0
    }

    override fun onDrag(x: Float, y: Float, dx: Float, dy: Float) {
        when (dragKind) {
            1 -> objectDrag(dx, dy)
            2 -> editDrag(dx, dy)
            3 -> sculptDrag(x, y, dx, dy)
        }
    }

    override fun onDragEnd() {
        if (dragKind == 3) endSculpt()
        if (dragKind == 2) { selectedMeshObject()?.meshId?.let { meshes[it] }?.let { MeshOps.recomputeNormals(it); it.touch() } }
        dragKind = 0; dragStart = null; editOrig = null
        rebuild()
    }

    override fun onOrbit(dx: Float, dy: Float) {
        if (_ui.value.lookThrough) _ui.update { it.copy(lookThrough = false) }.also { rebuild() }
        camera.orbit(dx, dy)
    }

    override fun onPanZoom(dx: Float, dy: Float, scale: Float) {
        if (_ui.value.lookThrough) _ui.update { it.copy(lookThrough = false) }.also { rebuild() }
        camera.pan(dx, dy); camera.zoom(scale)
    }

    /** Screen drag -> world delta, either in the view plane or constrained to an axis. */
    private fun dragToWorld(dx: Float, dy: Float, axis: Axis, origin: Vec3, depth: Float): Vec3 {
        val k = camera.worldPerPixel(depth)
        if (axis == Axis.FREE) { val (r, u) = camera.rightUp(); return r * (dx * k) - u * (dy * k) }
        val dir = when (axis) { Axis.X -> Vec3(1f, 0f, 0f); Axis.Y -> Vec3(0f, 1f, 0f); else -> Vec3(0f, 0f, 1f) }
        val a = camera.project(origin) ?: return Vec3.ZERO
        val b = camera.project(origin + dir) ?: return Vec3.ZERO
        val sx = b.x - a.x; val sy = b.y - a.y
        val len2 = sx * sx + sy * sy
        if (len2 < 1e-3f) return Vec3.ZERO
        return dir * ((dx * sx + dy * sy) / len2)
    }

    private fun snapV(v: Vec3, step: Float) = Vec3((v.x / step).roundToInt() * step, (v.y / step).roundToInt() * step, (v.z / step).roundToInt() * step)

    private fun objectDrag(dx: Float, dy: Float) {
        val o = selected ?: return
        val start = dragStart ?: return
        val ui = _ui.value
        val s = _scene.value
        val world = SceneMath.worldMatrices(s, ui.frame.toFloat())
        val center = world[o.id]?.let { Vec3(it[12], it[13], it[14]) } ?: Vec3.ZERO
        val t = when (ui.tool) {
            Tool.MOVE -> {
                var wd = dragToWorld(dx, dy, ui.axis, center, dragDepth)
                o.parentId?.let { pid -> world[pid]?.let { pw -> wd = Mat4.transformDir(Mat4.invert(pw), wd) } }
                dragAccum += wd
                val p = start.position + dragAccum
                start.copy(position = if (ui.snap) snapV(p, 0.25f) else p)
            }
            Tool.ROTATE -> {
                dragAccum += when (ui.axis) {
                    Axis.FREE -> Vec3(dy * 0.5f, dx * 0.5f, 0f)
                    Axis.X -> Vec3((dx - dy) * 0.5f, 0f, 0f)
                    Axis.Y -> Vec3(0f, (dx - dy) * 0.5f, 0f)
                    Axis.Z -> Vec3(0f, 0f, (dx - dy) * 0.5f)
                }
                val r = start.rotation + dragAccum
                start.copy(rotation = if (ui.snap) snapV(r, 15f) else r)
            }
            Tool.SCALE -> {
                dragAccum += Vec3((dx - dy) * 0.006f, 0f, 0f)
                var f = exp(dragAccum.x)
                if (ui.snap) f = ((f * 4).roundToInt() / 4f).coerceAtLeast(0.25f)
                start.copy(scale = when (ui.axis) {
                    Axis.FREE -> start.scale * f
                    Axis.X -> start.scale.with(0, start.scale.x * f)
                    Axis.Y -> start.scale.with(1, start.scale.y * f)
                    Axis.Z -> start.scale.with(2, start.scale.z * f)
                })
            }
            Tool.SELECT -> return
        }
        applyTransform(o.id, t, record = false)
    }

    /** Sets the transform; animated objects get a key at the current frame (auto-key). */
    private fun applyTransform(id: String, t: Transform, record: Boolean) = updateObject(id, record) { o ->
        if (o.keyframes.isNotEmpty()) o.copy(transform = t, keyframes = Animator.setKey(o.keyframes, _ui.value.frame, t)) else o.copy(transform = t)
    }

    // ---------------------------------------------------------------- edit mode

    private fun editTap(x: Float, y: Float) {
        val o = selectedMeshObject() ?: return
        val mesh = meshes[o.meshId]!!
        val w = SceneMath.worldMatrices(_scene.value, _ui.value.frame.toFloat())[o.id] ?: return
        if (_ui.value.editSelect == EditSelect.FACE) {
            val hit = hitSelectedLocal(x, y)
            if (hit == null) { clearEditSelection(); rebuild(); return }
            editTris = if (hit.tri in editTris) editTris - hit.tri else editTris + hit.tri
            editVerts = MeshEdit.verticesOf(mesh, editTris)
        } else {
            val front = hitSelectedLocal(x, y)?.worldDist ?: Float.MAX_VALUE
            val eye = camera.eye()
            var best = -1; var bestD = 30f * density
            for (i in 0 until mesh.vertexCount) {
                val wp = Mat4.transformPoint(w, mesh.pos(i))
                val sp = camera.project(wp) ?: continue
                val d = kotlin.math.hypot(sp.x - x, sp.y - y)
                if (d < bestD && (wp - eye).length() <= front + 0.02f * (wp - eye).length() + 1e-3f) { bestD = d; best = i }
            }
            if (best < 0) { clearEditSelection(); rebuild(); return }
            editVerts = if (editVerts.contains(best)) editVerts.filter { it != best }.toIntArray() else (editVerts + best).sortedArray()
        }
        _ui.update { it.copy(editSelectionCount = editVerts.size, tool = if (it.tool == Tool.SELECT) Tool.MOVE else it.tool) }
        rebuild()
    }

    fun editSelectAll() {
        val o = selectedMeshObject() ?: return
        val mesh = meshes[o.meshId]!!
        if (_ui.value.editSelect == EditSelect.FACE) { editTris = (0 until mesh.triangleCount).toSet(); editVerts = MeshEdit.verticesOf(mesh, editTris) }
        else editVerts = IntArray(mesh.vertexCount) { it }
        _ui.update { it.copy(editSelectionCount = editVerts.size) }; rebuild()
    }

    fun editDeselect() { clearEditSelection(); rebuild() }

    private fun nearEditSelection(x: Float, y: Float): Boolean {
        val o = selectedMeshObject() ?: return false
        val mesh = meshes[o.meshId]!!
        val w = SceneMath.worldMatrices(_scene.value, _ui.value.frame.toFloat())[o.id] ?: return false
        var c = Vec3.ZERO
        for (v in editVerts) c += mesh.pos(v)
        c = Mat4.transformPoint(w, c * (1f / editVerts.size))
        val sp = camera.project(c)
        if (sp != null && kotlin.math.hypot(sp.x - x, sp.y - y) < 80 * density) return true
        return editVerts.take(2000).any { v -> camera.project(Mat4.transformPoint(w, mesh.pos(v)))?.let { kotlin.math.hypot(it.x - x, it.y - y) < 40 * density } == true }
    }

    private fun beginEditDrag() {
        val o = selectedMeshObject() ?: return
        pushUndo()
        val mesh = ownMesh(o.meshId!!)
        editOrig = mesh.positions.copyOf()
        var c = Vec3.ZERO; for (v in editVerts) c += mesh.pos(v)
        editCentroid = c * (1f / editVerts.size)
        val w = SceneMath.worldMatrices(_scene.value, _ui.value.frame.toFloat())[o.id]!!
        dragDepth = (Mat4.transformPoint(w, editCentroid) - camera.eye()).length()
        dragAccum = Vec3.ZERO
        rebuild()
    }

    private fun editDrag(dx: Float, dy: Float) {
        val o = selectedMeshObject() ?: return
        val mesh = meshes[o.meshId]!!; val orig = editOrig ?: return
        val ui = _ui.value
        val w = SceneMath.worldMatrices(_scene.value, ui.frame.toFloat())[o.id]!!
        val inv = Mat4.invert(w)
        when (ui.tool) {
            Tool.MOVE -> {
                val wd = dragToWorld(dx, dy, ui.axis, Mat4.transformPoint(w, editCentroid), dragDepth)
                dragAccum += Mat4.transformDir(inv, wd)
                for (v in editVerts) mesh.setPos(v, Vec3(orig[v * 3], orig[v * 3 + 1], orig[v * 3 + 2]) + dragAccum)
            }
            Tool.SCALE -> {
                dragAccum += Vec3((dx - dy) * 0.006f, 0f, 0f)
                val f = exp(dragAccum.x)
                val fv = when (ui.axis) { Axis.FREE -> Vec3(f, f, f); Axis.X -> Vec3(f, 1f, 1f); Axis.Y -> Vec3(1f, f, 1f); Axis.Z -> Vec3(1f, 1f, f) }
                for (v in editVerts) mesh.setPos(v, editCentroid + (Vec3(orig[v * 3], orig[v * 3 + 1], orig[v * 3 + 2]) - editCentroid) * fv)
            }
            Tool.ROTATE -> {
                dragAccum += Vec3((dx - dy) * 0.5f, 0f, 0f)
                val rot = Mat4.rotation(when (ui.axis) { Axis.X -> Vec3(dragAccum.x, 0f, 0f); Axis.Z -> Vec3(0f, 0f, dragAccum.x); else -> Vec3(0f, dragAccum.x, 0f) })
                for (v in editVerts) mesh.setPos(v, editCentroid + Mat4.transformDir(rot, Vec3(orig[v * 3], orig[v * 3 + 1], orig[v * 3 + 2]) - editCentroid))
            }
            Tool.SELECT -> return
        }
        mesh.touch()
    }

    fun editExtrude() {
        val o = selectedMeshObject() ?: return
        if (_ui.value.editSelect != EditSelect.FACE || editTris.isEmpty()) { toast("Switch to face select and pick faces to extrude"); return }
        pushUndo()
        val mesh = meshes[o.meshId]!!
        val (r, _) = mesh.bounds()
        val size = (mesh.bounds().second - r).length()
        val (out, tris, verts) = MeshEdit.extrude(mesh, editTris, size * 0.1f)
        out.touchTopology(); meshes[o.meshId!!] = out
        editTris = tris; editVerts = verts
        _ui.update { it.copy(editSelectionCount = verts.size, tool = Tool.MOVE) }
        rebuild(); toast("Extruded. Drag the selection to move it.")
    }

    fun editDelete() {
        val o = selectedMeshObject() ?: return
        if (editVerts.isEmpty()) return
        pushUndo()
        val mesh = meshes[o.meshId]!!
        val out = if (_ui.value.editSelect == EditSelect.FACE) MeshEdit.deleteTriangles(mesh, editTris) else MeshEdit.deleteVertices(mesh, editVerts.toSet())
        if (out.triangleCount == 0) { toast("Can't delete every face; delete the object instead"); undo(); return }
        out.touchTopology(); meshes[o.meshId!!] = out
        clearEditSelection(); rebuild()
    }

    // ---------------------------------------------------------------- sculpt

    private fun beginSculpt(x: Float, y: Float): LocalHit? {
        val o = selectedMeshObject() ?: return null
        val hit = hitSelectedLocal(x, y) ?: return null
        pushUndo()
        val mesh = ownMesh(o.meshId!!)
        val b = _ui.value.brush
        val scale = o.transform.scale.maxComponent().coerceAtLeast(1e-3f)
        val st = SculptStroke(mesh, b, b.radius / scale)
        stroke = st
        if (b.type == BrushType.GRAB) {
            st.beginGrab(hit.point)
            val w = SceneMath.worldMatrices(_scene.value, _ui.value.frame.toFloat())[o.id]!!
            dragDepth = (Mat4.transformPoint(w, hit.point) - camera.eye()).length()
        } else st.dab(hit.point)
        lastDab = hit.point
        setCursor(o, hit)
        return hit
    }

    private fun sculptDrag(x: Float, y: Float, dx: Float, dy: Float) {
        val st = stroke ?: return
        val o = selectedMeshObject() ?: return
        val b = _ui.value.brush
        if (b.type == BrushType.GRAB) {
            val w = SceneMath.worldMatrices(_scene.value, _ui.value.frame.toFloat())[o.id]!!
            val wd = dragToWorld(dx, dy, Axis.FREE, Vec3.ZERO, dragDepth)
            st.grabMove(Mat4.transformDir(Mat4.invert(w), wd))
            return
        }
        val hit = hitSelectedLocal(x, y) ?: return
        val spacing = b.radius / o.transform.scale.maxComponent().coerceAtLeast(1e-3f) * 0.2f
        val last = lastDab
        if (last == null || (hit.point - last).length() >= spacing) { st.dab(hit.point); lastDab = hit.point }
        setCursor(o, hit)
    }

    private fun setCursor(o: SceneObject, hit: LocalHit) {
        val w = SceneMath.worldMatrices(_scene.value, _ui.value.frame.toFloat())[o.id] ?: return
        cursor = BrushCursor(Mat4.transformPoint(w, hit.point), Mat4.transformDir(w, hit.normal).normalized(), _ui.value.brush.radius)
        rebuild()
    }

    private fun endSculpt() { stroke = null; lastDab = null; cursor = null; rebuild() }

    // ---------------------------------------------------------------- object operations

    private fun spawnPosition(mesh: Mesh?, scale: Float, offset: Vec3): Vec3 {
        val minY = mesh?.bounds()?.first?.y ?: -0.5f
        val t = camera.target
        return Vec3(t.x + offset.x, -minY * scale + offset.y, t.z + offset.z)
    }

    private fun uniqueName(base: String): String {
        val names = _scene.value.objects.map { it.name }.toSet()
        if (base !in names) return base
        var i = 1; while ("$base.${i.toString().padStart(3, '0')}" in names) i++
        return "$base.${i.toString().padStart(3, '0')}"
    }

    fun addPrimitiveFromMenu(type: PrimitiveType) { addPrimitive(type, null, 1f, null, Vec3.ZERO); closePanel() }

    override fun addPrimitive(type: PrimitiveType, color: Int?, scale: Float, material: MaterialPreset?, offset: Vec3): String {
        val mesh = Primitives.create(type); val meshId = newId(); meshes[meshId] = mesh
        val obj = SceneObject(
            name = uniqueName(type.label), primitive = type, meshId = meshId,
            transform = Transform(spawnPosition(mesh, scale, offset), Vec3.ZERO, Vec3.ONE * scale),
            smoothShading = type != PrimitiveType.CUBE && type != PrimitiveType.PYRAMID,
            material = MaterialData(baseColor = color ?: 0xFFB8BCC8.toInt(), metallic = material?.metallic ?: 0f, roughness = material?.roughness ?: 0.5f, emission = material?.emission ?: 0f),
        )
        commit { it.copy(objects = it.objects + obj) }
        select(obj.id)
        return obj.id
    }

    override fun addTemplate(kind: TemplateKind, color: Int?, scale: Float, offset: Vec3): String {
        val b = SceneBuilder()
        val g = Templates.build(kind, b, color, Vec3(camera.target.x + offset.x, 0f, camera.target.z + offset.z), scale)
        meshes.putAll(b.meshes)
        val renamed = b.objects.map { if (it.id == g.id) it.copy(name = uniqueName(it.name)) else it }
        commit { it.copy(objects = it.objects + renamed) }
        select(g.id)
        frameSelected()
        return g.id
    }

    fun addTemplateFromMenu(kind: TemplateKind) { addTemplate(kind, null, 1f, Vec3.ZERO); closePanel() }

    override fun addLight(spot: Boolean): String {
        val t = camera.target
        val obj = SceneObject(
            name = uniqueName(if (spot) "Spot light" else "Point light"),
            kind = if (spot) ObjectKind.SPOT_LIGHT else ObjectKind.POINT_LIGHT,
            transform = Transform(Vec3(t.x + 1.5f, 3f, t.z + 1.5f), if (spot) Vec3(-30f, 45f, 0f) else Vec3.ZERO),
            lightIntensity = if (spot) 25f else 10f,
        )
        if (_scene.value.objects.count { it.isLight } >= 4) toast("Only the first 4 lights affect the viewport")
        commit { it.copy(objects = it.objects + obj) }
        select(obj.id); closePanel()
        return obj.id
    }

    override fun addCamera(): String {
        val v = camera.view(); val world = Mat4.invert(v)
        val eye = Vec3(world[12], world[13], world[14])
        // Recover yaw/pitch so that Ry * Rx maps -Z onto the view direction.
        val fwd = Vec3(-world[8], -world[9], -world[10]).normalized()
        val pitch = Math.toDegrees(kotlin.math.asin(fwd.y.toDouble().coerceIn(-1.0, 1.0))).toFloat()
        val yaw = Math.toDegrees(kotlin.math.atan2(-fwd.x.toDouble(), -fwd.z.toDouble())).toFloat()
        val obj = SceneObject(name = uniqueName("Camera"), kind = ObjectKind.CAMERA, transform = Transform(eye, Vec3(pitch, yaw, 0f)), fov = camera.fov)
        commit { s -> s.copy(objects = s.objects + obj, activeCameraId = s.activeCameraId ?: obj.id) }
        select(obj.id); closePanel()
        return obj.id
    }

    fun alignCameraToView() {
        val o = selected?.takeIf { it.kind == ObjectKind.CAMERA } ?: return
        val world = Mat4.invert(camera.view())
        val fwd = Vec3(-world[8], -world[9], -world[10]).normalized()
        val pitch = Math.toDegrees(kotlin.math.asin(fwd.y.toDouble().coerceIn(-1.0, 1.0))).toFloat()
        val yaw = Math.toDegrees(kotlin.math.atan2(-fwd.x.toDouble(), -fwd.z.toDouble())).toFloat()
        applyTransform(o.id, o.transform.copy(position = Vec3(world[12], world[13], world[14]), rotation = Vec3(pitch, yaw, 0f)), record = true)
    }

    fun setActiveCamera(id: String) = commit { it.copy(activeCameraId = id) }

    fun toggleLookThrough() {
        val s = _scene.value
        if (s.activeCameraId == null || s.byId(s.activeCameraId) == null) { toast("Add a camera first"); return }
        _ui.update { it.copy(lookThrough = !it.lookThrough) }
        rebuild()
    }

    override fun selected(): SceneObject? = selected

    override fun updateSelected(f: (SceneObject) -> SceneObject): Boolean {
        val o = selected ?: return false
        updateObject(o.id) { cur ->
            val n = f(cur)
            if (n.transform != cur.transform && cur.keyframes.isNotEmpty()) n.copy(keyframes = Animator.setKey(n.keyframes, _ui.value.frame, n.transform)) else n
        }
        return true
    }

    fun updateSelectedLive(record: Boolean, f: (SceneObject) -> SceneObject) {
        val o = selected ?: return
        updateObject(o.id, record, f)
    }

    fun setTransformField(t: Transform) { val o = selected ?: return; applyTransform(o.id, t, record = true) }

    override fun deleteSelected(): Boolean {
        val o = selected ?: return false
        val s = _scene.value
        val ids = setOf(o.id) + s.descendants(o.id).map { it.id }
        commit { sc -> sc.copy(objects = sc.objects.filter { it.id !in ids }, activeCameraId = sc.activeCameraId.takeIf { it !in ids }) }
        select(null)
        return true
    }

    override fun clearScene() {
        commit { it.copy(objects = emptyList(), activeCameraId = null, cartoon = null) }
        select(null)
    }

    override fun duplicateSelected(): String? {
        val o = selected ?: return null
        val s = _scene.value
        val tree = listOf(o) + s.descendants(o.id)
        val idMap = tree.associate { it.id to newId() }
        val copies = tree.map { src ->
            val meshId = src.meshId?.let { mid -> meshes[mid]?.let { m -> newId().also { meshes[it] = m.copy() } } }
            src.copy(
                id = idMap[src.id]!!, meshId = meshId,
                parentId = if (src.id == o.id) src.parentId else idMap[src.parentId] ?: src.parentId,
                name = if (src.id == o.id) uniqueName(src.name) else src.name,
                transform = if (src.id == o.id) src.transform.copy(position = src.transform.position + Vec3(0.6f, 0f, 0.6f)) else src.transform,
                keyframes = if (src.id == o.id) src.keyframes.map { k -> k.copy(transform = k.transform.copy(position = k.transform.position + Vec3(0.6f, 0f, 0.6f))) } else src.keyframes,
            )
        }
        commit { it.copy(objects = it.objects + copies) }
        select(idMap[o.id])
        return idMap[o.id]
    }

    override fun selectByName(name: String): SceneObject? {
        val o = _scene.value.objects.firstOrNull { it.name.equals(name, true) } ?: _scene.value.objects.firstOrNull { it.name.lowercase().contains(name.lowercase()) }
        o?.let { select(it.id) }
        return o
    }

    override fun updateEnvironment(f: (Environment) -> Environment) = commit { it.copy(environment = f(it.environment)) }
    fun updateEnvironmentLive(record: Boolean, f: (Environment) -> Environment) = commit(record) { it.copy(environment = f(it.environment)) }

    override fun animateSelected(kind: AnimationKind): Boolean {
        val o = selected ?: return false
        val end = _scene.value.animation.endFrame
        val t = o.transform
        val keys = when (kind) {
            AnimationKind.SPIN -> listOf(Keyframe(0, t), Keyframe(end, t.copy(rotation = t.rotation + Vec3(0f, 360f, 0f))))
            AnimationKind.BOUNCE -> (0..4).map { i -> Keyframe(end * i / 4, if (i % 2 == 1) t.copy(position = t.position + Vec3(0f, 1.2f, 0f)) else t) }
            AnimationKind.FLOAT -> (0..2).map { i -> Keyframe(end * i / 2, if (i == 1) t.copy(position = t.position + Vec3(0f, 0.4f, 0f)) else t) }
            AnimationKind.PULSE -> (0..4).map { i -> Keyframe(end * i / 4, if (i % 2 == 1) t.copy(scale = t.scale * 1.25f) else t) }
            AnimationKind.WOBBLE -> (0..6).map { i -> Keyframe(end * i / 6, t.copy(rotation = t.rotation + Vec3(0f, 0f, if (i % 2 == 1) 12f else if (i == 0 || i == 6) 0f else -12f))) }
        }
        val easing = kind != AnimationKind.SPIN
        commit { s -> s.copy(objects = s.objects.map { if (it.id == o.id) it.copy(keyframes = keys) else it }, animation = s.animation.copy(easing = easing)) }
        return true
    }

    override fun meshOperation(op: String): Boolean {
        val o = selectedMeshObject() ?: return false
        val id = o.meshId!!
        pushUndo()
        when (op) {
            "subdivide" -> {
                val src = meshes[id]!!
                if (src.triangleCount * 4 > 500_000) { toast("Mesh is already very dense"); return false }
                meshes[id] = MeshOps.subdivide(MeshOps.weld(src)).also { it.touchTopology() }
                updateObject(o.id, record = false) { it.copy(smoothShading = true) }
            }
            "smooth" -> { val m = MeshOps.weld(meshes[id]!!); MeshOps.smooth(m, 2, 0.5f); m.touchTopology(); meshes[id] = m; updateObject(o.id, record = false) { it.copy(smoothShading = true) } }
            "flip" -> { val m = ownMesh(id); MeshOps.flipNormals(m); m.touchTopology() }
            "flat" -> updateObject(o.id, record = false) { it.copy(smoothShading = false) }
            "shade_smooth" -> updateObject(o.id, record = false) { it.copy(smoothShading = true) }
            "recenter" -> {
                // Move the origin to the geometry centre without moving the object visually.
                val m = ownMesh(id); val (mn, mx) = m.bounds(); val c = (mn + mx) * 0.5f
                for (i in 0 until m.vertexCount) m.setPos(i, m.pos(i) - c)
                m.touch()
                val rotScale = Mat4.mul(Mat4.rotation(o.transform.rotation), Mat4.scale(o.transform.scale))
                updateObject(o.id, record = false) { it.copy(transform = it.transform.copy(position = it.transform.position + Mat4.transformDir(rotScale, c))) }
            }
            "decimate" -> {
                // Simple vertex-clustering decimation to roughly halve dense meshes.
                val src = meshes[id]!!; val (mn, mx) = src.bounds()
                val cell = (mx - mn).maxComponent() / (kotlin.math.sqrt(src.vertexCount / 2f) * 1.3f).coerceAtLeast(4f)
                val snapped = src.copy()
                for (i in 0 until snapped.vertexCount) snapped.setPos(i, snapV(snapped.pos(i) - mn, cell) + mn)
                val out = MeshOps.weld(snapped, cell * 0.25f)
                if (out.triangleCount < 4) { toast("Mesh is too simple to decimate"); return false }
                out.touchTopology(); meshes[id] = out
            }
        }
        meshes[id]?.touch()
        rebuild()
        return true
    }

    fun applyUv(p: UvProjection) {
        val o = selectedMeshObject() ?: return
        pushUndo(); val m = ownMesh(o.meshId!!); MeshOps.applyUvProjection(m, p); m.touch(); rebuild()
        toast("Applied ${p.label} UV mapping")
    }

    fun setParent(childId: String, parentId: String?) {
        val s = _scene.value
        if (parentId != null && (parentId == childId || s.descendants(childId).any { it.id == parentId })) { toast("Can't parent an object to its own child"); return }
        val world = SceneMath.worldMatrices(s, _ui.value.frame.toFloat())
        val child = s.byId(childId) ?: return
        // Keep world position: express child's world position in the new parent's space.
        val cw = world[childId] ?: return
        val newLocalPos = parentId?.let { pid -> world[pid]?.let { Mat4.transformPoint(Mat4.invert(it), Vec3(cw[12], cw[13], cw[14])) } } ?: Vec3(cw[12], cw[13], cw[14])
        updateObject(childId) { it.copy(parentId = parentId, transform = child.transform.copy(position = newLocalPos)) }
    }

    fun groupSelectedWithNew() {
        val o = selected ?: return
        val world = SceneMath.worldMatrices(_scene.value, _ui.value.frame.toFloat())[o.id] ?: return
        val g = SceneObject(name = uniqueName("Group"), kind = ObjectKind.GROUP, parentId = o.parentId, transform = Transform(Vec3(world[12], 0f, world[14])))
        commit { s -> s.copy(objects = s.objects + g) }
        setParent(o.id, g.id)
        select(g.id)
    }

    fun toggleVisibility(id: String) = updateObject(id) { it.copy(visible = !it.visible) }
    fun rename(id: String, name: String) = updateObject(id) { it.copy(name = name.ifBlank { it.name }) }

    // ---------------------------------------------------------------- materials & textures

    fun setTexture(uri: Uri) {
        val o = selectedMeshObject() ?: return
        val m = meta ?: return
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    val cr = getApplication<Application>().contentResolver
                    var bmp = cr.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) } ?: error("Unsupported image")
                    if (bmp.width > 2048 || bmp.height > 2048) {
                        val s = 2048f / maxOf(bmp.width, bmp.height)
                        bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true)
                    }
                    val n = newId() + ".png"
                    File(repo.textureDir(m.id), n).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    n
                }.getOrNull()
            }
            if (name == null) toast("Couldn't read that image") else {
                updateObject(o.id) { it.copy(material = it.material.copy(texture = name)) }
                toast("Texture applied")
            }
        }
    }

    fun removeTexture() = selected?.let { o -> updateObject(o.id) { it.copy(material = it.material.copy(texture = null)) } }

    // ---------------------------------------------------------------- animation

    fun setFrame(f: Int) { _ui.update { it.copy(frame = f.coerceIn(0, _scene.value.animation.endFrame)) }; rebuild() }

    fun togglePlay() { if (_ui.value.playing) stopPlayback() else startPlayback() }

    private fun startPlayback() {
        if (_ui.value.mode != EditorMode.OBJECT) setMode(EditorMode.OBJECT)
        if (_scene.value.objects.none { it.keyframes.size >= 2 }) toast("Nothing is animated yet. Add keyframes at two different frames.")
        _ui.update { it.copy(playing = true) }
        playJob?.cancel()
        playJob = viewModelScope.launch {
            val start = System.nanoTime(); val startFrame = _ui.value.frame
            while (isActive) {
                val a = _scene.value.animation
                val elapsed = (System.nanoTime() - start) / 1e9
                val f = ((startFrame + elapsed * a.fps).toInt()) % (a.endFrame + 1)
                if (f != _ui.value.frame) { _ui.update { it.copy(frame = f) }; rebuild() }
                delay(8)
            }
        }
    }

    private fun stopPlayback() { playJob?.cancel(); playJob = null; _ui.update { it.copy(playing = false) } }

    fun insertKey() {
        val o = selected ?: run { toast("Select an object to keyframe"); return }
        val f = _ui.value.frame
        val t = Animator.evaluate(o, f.toFloat(), _scene.value.animation.easing).let { if (o.keyframes.isEmpty()) o.transform else it }
        updateObject(o.id) { it.copy(keyframes = Animator.setKey(it.keyframes, f, t)) }
        toast("Keyframe added at frame $f")
    }

    fun deleteKey() {
        val o = selected ?: return
        val f = _ui.value.frame
        if (o.keyframes.none { it.frame == f }) { toast("No keyframe at frame $f"); return }
        updateObject(o.id) { cur ->
            val keys = cur.keyframes.filter { it.frame != f }
            cur.copy(keyframes = keys, transform = if (keys.isEmpty()) Animator.evaluate(cur, f.toFloat(), _scene.value.animation.easing) else cur.transform)
        }
    }

    fun clearKeys() { val o = selected ?: return; updateObject(o.id) { it.copy(keyframes = emptyList(), transform = Animator.evaluate(it, _ui.value.frame.toFloat(), _scene.value.animation.easing)) } }

    fun jumpKey(next: Boolean) {
        val o = selected ?: return
        val f = _ui.value.frame
        val k = if (next) o.keyframes.firstOrNull { it.frame > f } else o.keyframes.lastOrNull { it.frame < f }
        k?.let { setFrame(it.frame) }
    }

    fun setAnimationSettings(fps: Int, end: Int, easing: Boolean) = commit { it.copy(animation = it.animation.copy(fps = fps.coerceIn(1, 120), endFrame = end.coerceIn(1, 10_000), easing = easing)) }

    // ---------------------------------------------------------------- AI

    fun askAi(text: String) {
        if (text.isBlank()) return
        val current = _scene.value.cartoon?.let { runCatching { CartoonScene.fromJson(it) }.getOrNull() }
        if (current != null) {
            when (val o = runCatching { CartoonEditor.apply(current, text) }.getOrElse { CartoonEditor.Outcome.NotUnderstood }) {
                is CartoonEditor.Outcome.Changed -> {
                    val v = CartoonValidator.validate(o.scene)
                    applyCartoon(v.scene, record = true)
                    aiSay(text, o.reply + if (v.warnings.isNotEmpty()) "\n(Fixed: ${v.warnings.take(3).joinToString("; ")})" else "\nSay \"make the video\" when you're ready.")
                    return
                }
                is CartoonEditor.Outcome.Export -> { aiSay(text, o.reply); exportCartoonVideo(); return }
                CartoonEditor.Outcome.NotUnderstood -> Unit
            }
        }
        if (CartoonPlanner.looksLikeCartoon(text)) { makeCartoon(text); return }
        if (com.polyform.studio.ai.StoryDirector.looksLikeStory(text)) { makeStoryVideo(text); return }
        if (current != null && interpreterWouldIgnore(text)) {
            aiSay(text, "I can change this cartoon for you. Try \"make the boy walk to the farmer\", \"close up on the boy\", \"make the farmer happy\", \"add a football\", \"the girl says 'Hello!'\", \"make it night\" or \"make the video\".")
            return
        }
        val replies = runCatching { interpreter.execute(text) }.getOrElse { listOf("Something went wrong: ${it.message}") }
        _ui.update { it.copy(aiLog = (it.aiLog + AiMessage(true, text) + replies.map { r -> AiMessage(false, r) }).takeLast(60)) }
    }

    private fun aiSay(user: String?, reply: String) {
        _ui.update { s -> s.copy(aiLog = (s.aiLog + listOfNotNull(user?.let { AiMessage(true, it) }) + AiMessage(false, reply)).takeLast(60)) }
    }

    private fun interpreterWouldIgnore(text: String): Boolean {
        val t = text.lowercase()
        return !Regex("\\b(add|create|make|build|move|rotate|scale|paint|color|colour|delete|remove|duplicate|spin|light|sun|camera|bigger|smaller)\\b").containsMatchIn(t)
    }

    /** Builds 3D objects and baked animation from a scene plan and makes it the current scene. */
    private fun applyCartoon(spec: CartoonScene, record: Boolean, lineFrames: Map<String, Int> = emptyMap()): CartoonCompiler.Result {
        val r = CartoonCompiler.compile(spec, lineFrames)
        stopPlayback()
        if (_ui.value.mode != EditorMode.OBJECT) setMode(EditorMode.OBJECT)
        if (record) pushUndo() else _ui.update { it.copy(dirty = true) }
        meshes.clear(); meshes.putAll(r.meshes)
        _scene.value = Scene(objects = r.objects, environment = r.environment, animation = r.animation, activeCameraId = r.cameraId, cartoon = spec.toJson())
        clearEditSelection()
        _ui.update { it.copy(selectedId = null, frame = 0, lookThrough = true) }
        rebuild()
        return r
    }

    /** Prompt to cartoon: plan, validate, build, then render the MP4 with voices. */
    fun makeCartoon(text: String, export: Boolean = true) {
        val planned = runCatching { CartoonPlanner.plan(text) }.getOrElse { aiSay(text, "I couldn't plan that scene: ${it.message}"); return }
        val v = CartoonValidator.validate(planned.scene)
        val spec = v.scene
        runCatching { applyCartoon(spec, record = true) }.onFailure { aiSay(text, "I couldn't build that scene: ${it.message}"); return }
        if (_ui.value.projectName.startsWith("Untitled")) renameProject(spec.projectName)
        val env = CartoonLibrary.environment(spec.assets.environment)!!.info.name.lowercase()
        val n = spec.assets.characters.size
        val reply = buildString {
            append("I found ${if (n == 1) "one character" else "$n characters"} and created a $env scene.\n")
            spec.assets.characters.forEach { append("• ${CartoonLibrary.character(it)!!.name}: $it\n") }
            spec.assets.objects.forEach { append("• ${CartoonLibrary.obj(it)!!.info.name}: $it\n") }
            append("• Background: ${spec.assets.environment}\n")
            val lines = spec.timeline.sumOf { it.dialogue.size }
            append("• ${spec.timeline.size} shot${if (spec.timeline.size == 1) "" else "s"}, ${spec.settings.duration} seconds, $lines spoken line${if (lines == 1) "" else "s"}\n")
            planned.notes.forEach { append("$it\n") }
            val names = spec.assets.characters.mapNotNull { CartoonLibrary.character(it)?.name?.lowercase() }
            val a = names.first(); val b = names.getOrElse(1) { "camera" }
            val hint = if (names.size > 1) "\"make the $b walk to the $a\" or \"close up on the $b\"" else "\"make the $a dance\" or \"add a girl\""
            if (export) append("Making the video with voices now. Afterwards you can say things like $hint.")
            else append("Say \"make the video\" when you're ready.")
        }
        aiSay(text, reply)
        if (export) exportCartoonVideo()
    }

    /** Records the dialogue with offline TTS, re-times lip sync to the real audio, then renders the MP4 with sound. */
    fun exportCartoonVideo() {
        val spec = _scene.value.cartoon?.let { runCatching { CartoonScene.fromJson(it) }.getOrNull() } ?: return exportVideo(1280, 720, true, false, 0)
        if (videoJob?.isActive == true) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = "Recording voices…") }
            val requests = spec.timeline.flatMap { sh ->
                sh.dialogue.mapIndexed { i, l ->
                    val def = CartoonLibrary.character(l.character)
                    com.polyform.studio.io.DialogueVoice.Request(CartoonCompiler.lineKey(sh.id, i), l.text, l.language, def?.voicePitch ?: 1f, def?.voiceRate ?: 1f)
                }
            }
            val voices = runCatching { withContext(Dispatchers.Default) { com.polyform.studio.io.DialogueVoice(getApplication()).synthesize(requests) } }.getOrNull()
            val fps = spec.settings.fps
            val lineFrames = voices.orEmpty().mapValues { (_, pcm) -> kotlin.math.ceil(pcm.size.toDouble() / com.polyform.studio.io.DialogueVoice.RATE * fps).toInt() }
            val r = applyCartoon(spec, record = false, lineFrames = lineFrames)
            val audio = if (voices.isNullOrEmpty()) null else withContext(Dispatchers.Default) {
                com.polyform.studio.io.SoundtrackMixer.mix(spec.totalFrames, fps, r.lines.mapNotNull { l -> voices[l.key]?.let { l.startFrame to it } })
            }
            _ui.update { it.copy(busy = null) }
            if (requests.isNotEmpty() && voices.isNullOrEmpty()) aiSay(null, "I couldn't record voices because this phone has no offline text-to-speech voice, so the video will be silent. You can add one in Settings > Accessibility > Text-to-speech output (install voice data for \"Speech Services by Google\").")
            exportVideo(spec.settings.width, spec.settings.height, useSceneCamera = true, turntable = false, seconds = 0, audio = audio)
        }
    }

    /** Prompt to video: builds a fully animated story scene offline, then renders it to MP4 through the story camera. */
    fun makeStoryVideo(text: String, export: Boolean = true) {
        val r = runCatching { com.polyform.studio.ai.StoryDirector.direct(text, _scene.value.animation.fps.coerceIn(12, 60)) }.getOrElse {
            _ui.update { s -> s.copy(aiLog = (s.aiLog + AiMessage(true, text) + AiMessage(false, "I couldn't build that scene: ${it.message}")).takeLast(60)) }
            return
        }
        stopPlayback()
        if (_ui.value.mode != EditorMode.OBJECT) setMode(EditorMode.OBJECT)
        pushUndo()
        meshes.clear(); meshes.putAll(r.meshes)
        _scene.value = Scene(objects = r.objects, environment = r.environment, animation = r.animation, activeCameraId = r.cameraId)
        clearEditSelection()
        _ui.update { it.copy(selectedId = null, frame = 0, lookThrough = true) }
        rebuild()
        val tail = if (export) " I'm now rendering it to an MP4 video. It will be saved in Movies/Polyform." else ""
        _ui.update { s -> s.copy(aiLog = (s.aiLog + AiMessage(true, text) + AiMessage(false, r.summary + tail)).takeLast(60)) }
        if (export) exportVideo(1280, 720, useSceneCamera = true, turntable = false, seconds = 0)
    }

    // ---------------------------------------------------------------- camera helpers

    fun frameSelected() {
        val o = selected ?: return frameAll()
        val s = _scene.value
        val world = SceneMath.worldMatrices(s, _ui.value.frame.toFloat())
        val ids = listOf(o) + s.descendants(o.id)
        val pts = ids.flatMap { obj ->
            val w = world[obj.id] ?: return@flatMap emptyList()
            val mesh = obj.meshId?.let { meshes[it] }
            if (mesh == null) listOf(Vec3(w[12], w[13], w[14])) else {
                val (mn, mx) = mesh.bounds()
                listOf(Mat4.transformPoint(w, mn), Mat4.transformPoint(w, mx))
            }
        }
        frameBox(pts)
    }

    fun frameAll() {
        val s = _scene.value
        val world = SceneMath.worldMatrices(s, _ui.value.frame.toFloat())
        val pts = s.objects.filter { it.kind == ObjectKind.MESH }.flatMap { obj ->
            val w = world[obj.id] ?: return@flatMap emptyList()
            val mesh = obj.meshId?.let { meshes[it] } ?: return@flatMap emptyList()
            val (mn, mx) = mesh.bounds(); listOf(Mat4.transformPoint(w, mn), Mat4.transformPoint(w, mx))
        }
        if (pts.isEmpty()) { camera.target = Vec3(0f, 0.5f, 0f); camera.distance = 8f; invalidate?.invoke() } else frameBox(pts)
    }

    private fun frameBox(pts: List<Vec3>) {
        if (pts.isEmpty()) return
        var mn = pts[0]; var mx = pts[0]
        for (p in pts) { mn = Vec3(minOf(mn.x, p.x), minOf(mn.y, p.y), minOf(mn.z, p.z)); mx = Vec3(maxOf(mx.x, p.x), maxOf(mx.y, p.y), maxOf(mx.z, p.z)) }
        camera.frame((mn + mx) * 0.5f, (mx - mn).length() * 0.5f)
        invalidate?.invoke()
        if (_ui.value.lookThrough) { _ui.update { it.copy(lookThrough = false) }; rebuild() }
    }

    fun viewPreset(name: String) {
        when (name) {
            "front" -> camera.setView(0f, 0f); "back" -> camera.setView(180f, 0f)
            "right" -> camera.setView(90f, 0f); "left" -> camera.setView(-90f, 0f)
            "top" -> camera.setView(0f, 89f); else -> camera.setView(35f, 25f)
        }
        invalidate?.invoke()
        if (_ui.value.lookThrough) { _ui.update { it.copy(lookThrough = false) }; rebuild() }
    }

    // ---------------------------------------------------------------- import / export / render

    private suspend fun capture(w: Int, h: Int, includeHelpers: Boolean, sceneCamera: Pair<FloatArray, Float>?, transparent: Boolean, supersample: Boolean = true): Bitmap? {
        val r = renderer ?: run { android.util.Log.e("Polyform", "capture: no renderer"); return null }
        return suspendCancellableCoroutine { cont -> r.requestCapture(CaptureRequest(w, h, includeHelpers, sceneCamera, transparent, { bmp -> if (bmp == null) android.util.Log.e("Polyform", "capture: null bitmap"); if (cont.isActive) cont.resume(bmp) }, supersample)); invalidate?.invoke() }
    }

    // ---------------------------------------------------------------- video

    private val _videoResult = MutableStateFlow<Uri?>(null)
    val videoResult: StateFlow<Uri?> = _videoResult
    @Volatile private var videoCancelled = false
    private var videoJob: Job? = null

    fun cancelVideo() { videoCancelled = true }
    fun dismissVideo() { _videoResult.value = null }

    /**
     * Renders the animation (or a 360° turntable around the current view) frame by frame
     * and encodes it to an MP4 in the phone's Movies/Polyform folder.
     */
    fun exportVideo(width: Int, height: Int, useSceneCamera: Boolean, turntable: Boolean, seconds: Int, audio: ShortArray? = null) {
        if (videoJob?.isActive == true) return
        stopPlayback()
        if (_ui.value.mode != EditorMode.OBJECT) setMode(EditorMode.OBJECT)
        val anim = _scene.value.animation
        val fps = anim.fps.coerceIn(12, 60)
        val total = if (turntable) (seconds * fps).coerceAtLeast(fps) else anim.endFrame + 1
        val startFrame = _ui.value.frame
        val baseYaw = camera.yaw
        val wasLookThrough = _ui.value.lookThrough
        videoCancelled = false
        videoJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val resolver = app.contentResolver
            val name = "${_ui.value.projectName.replace(Regex("[^A-Za-z0-9_-]+"), "_").ifBlank { "animation" }}_${System.currentTimeMillis()}.mp4"
            var uri: Uri? = null
            var encoder: com.polyform.studio.io.VideoEncoder? = null
            var pfd: android.os.ParcelFileDescriptor? = null
            var ok = false
            try {
                uri = withContext(Dispatchers.IO) {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, name)
                        put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_MOVIES + "/Polyform")
                        put(android.provider.MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    resolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                } ?: error("Couldn't create the video file")
                pfd = withContext(Dispatchers.IO) { resolver.openFileDescriptor(uri, "rw") } ?: error("Couldn't open the video file")
                encoder = withContext(Dispatchers.Default) { com.polyform.studio.io.VideoEncoder(pfd.fileDescriptor, width, height, fps, if (turntable) null else audio) }
                val s0 = _scene.value
                val camObj = s0.byId(s0.activeCameraId)
                for (i in 0 until total) {
                    if (videoCancelled) break
                    _ui.update { it.copy(busy = "Making video… frame ${i + 1} of $total") }
                    val frame = if (turntable) (if (anim.endFrame > 0) i % (anim.endFrame + 1) else 0) else i
                    _ui.update { it.copy(frame = frame) }
                    val sceneCam: Pair<FloatArray, Float>? = when {
                        turntable -> {
                            camera.yaw = baseYaw + 360f * i / total
                            Mat4.invert(Mat4.lookAt(camera.eye(), camera.target, Vec3(0f, 1f, 0f))) to camera.fov
                        }
                        useSceneCamera && camObj != null -> null // resolved after rebuild below
                        else -> null
                    }
                    _ui.update { it.copy(lookThrough = false) }
                    rebuild()
                    val cam = sceneCam ?: if (useSceneCamera && camObj != null)
                        SceneMath.worldMatrices(_scene.value, frame.toFloat())[camObj.id]?.let { stripScale(it) to camObj.fov } else null
                    val bmp = kotlinx.coroutines.withTimeoutOrNull(30_000) {
                        capture(width, height, includeHelpers = false, sceneCamera = cam ?: (Mat4.invert(camera.view()) to camera.fov), transparent = false, supersample = width <= 1280)
                    } ?: error("Rendering stopped responding")
                    withContext(Dispatchers.Default) { encoder.addFrame(bmp) }
                    bmp.recycle()
                }
                if (!videoCancelled) {
                    withContext(Dispatchers.Default) { encoder.finish() }
                    encoder = null
                    withContext(Dispatchers.IO) {
                        pfd.close(); pfd = null
                        val values = android.content.ContentValues().apply { put(android.provider.MediaStore.Video.Media.IS_PENDING, 0) }
                        resolver.update(uri, values, null, null)
                    }
                    ok = true
                }
            } catch (t: Throwable) {
                android.util.Log.e("Polyform", "Video export failed", t)
                toast("Video export failed: ${t.message}")
            } finally {
                encoder?.release()
                runCatching { pfd?.close() }
                if (!ok) uri?.let { u -> withContext(Dispatchers.IO) { runCatching { resolver.delete(u, null, null) } } }
                camera.yaw = baseYaw
                _ui.update { it.copy(busy = null, frame = startFrame, lookThrough = wasLookThrough) }
                rebuild()
            }
            if (ok) _videoResult.value = uri else if (videoCancelled) toast("Video export cancelled")
        }
    }

    fun render(width: Int, height: Int, transparent: Boolean, useSceneCamera: Boolean) {
        val s = _scene.value
        val camObj = s.byId(s.activeCameraId)
        val sceneCam = if (useSceneCamera && camObj != null) SceneMath.worldMatrices(s, _ui.value.frame.toFloat())[camObj.id]?.let { stripScale(it) to camObj.fov } else null
        _ui.update { it.copy(busy = "Rendering ${width}×$height…") }
        viewModelScope.launch {
            val bmp = kotlinx.coroutines.withTimeoutOrNull(60_000) { capture(width, height, includeHelpers = false, sceneCamera = sceneCam, transparent = transparent) }
            _ui.update { it.copy(busy = null) }
            if (bmp == null) toast("Render failed on this device") else _renderResult.value = bmp
        }
    }

    fun dismissRender() { _renderResult.value = null }

    fun exportTo(uri: Uri, format: ExportFormat, selectionOnly: Boolean, onDone: (Boolean) -> Unit = {}) {
        val m = meta
        val s = _scene.value; val meshesNow = HashMap(meshes)
        _ui.update { it.copy(busy = "Exporting ${format.name}…") }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val ids = if (selectionOnly) selected?.let { o -> (listOf(o) + s.descendants(o.id)).map { it.id }.toSet() } else null
                    val es = ExportBuilder.build(s, meshesNow, _ui.value.frame.toFloat(), { name -> m?.let { File(repo.textureDir(it.id), name).takeIf { f -> f.exists() }?.readBytes() } }, ids)
                    if (es.nodes.none { it.mesh != null }) error("Nothing to export")
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { out ->
                        when (format) { ExportFormat.GLB -> GlbExporter.export(es, out); ExportFormat.OBJ -> ObjExporter.export(es, out); ExportFormat.STL -> StlExporter.export(es, out) }
                    }
                }.onFailure { toast("Export failed: ${it.message}") }.isSuccess
            }
            _ui.update { it.copy(busy = null) }
            if (ok) toast("Exported ${format.name}")
            onDone(ok)
        }
    }

    fun importFrom(uri: Uri, displayName: String?) {
        val m = meta
        _ui.update { it.copy(busy = "Importing…") }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cr = getApplication<Application>().contentResolver
                    val name = (displayName ?: uri.lastPathSegment ?: "model").substringAfterLast('/')
                    val lower = name.lowercase()
                    cr.openInputStream(uri)!!.use { input ->
                        when {
                            lower.endsWith(".glb") -> GlbImporter.import(input)
                            lower.endsWith(".obj") -> listOf(ImportedPart(name.substringBeforeLast('.'), ObjImporter.import(input), 0xFFB8BCC8.toInt(), 0f, 0.5f, null))
                            lower.endsWith(".stl") -> listOf(ImportedPart(name.substringBeforeLast('.'), StlImporter.import(input), 0xFFB8BCC8.toInt(), 0f, 0.5f, null))
                            else -> {
                                // Sniff the content when the provider hides the extension.
                                val bytes = input.readBytes()
                                when {
                                    bytes.size > 4 && String(bytes, 0, 4) == "glTF" -> GlbImporter.import(bytes.inputStream())
                                    String(bytes, 0, minOf(bytes.size, 200)).contains("\nv ") || String(bytes, 0, 2) == "v " || String(bytes, 0, 1) == "#" -> listOf(ImportedPart("Imported", ObjImporter.import(bytes.inputStream()), 0xFFB8BCC8.toInt(), 0f, 0.5f, null))
                                    else -> listOf(ImportedPart("Imported", StlImporter.import(bytes.inputStream()), 0xFFB8BCC8.toInt(), 0f, 0.5f, null))
                                }
                            }
                        }
                    }.map { part ->
                        val tex = part.texture?.let { bytes -> m?.let { meta -> newId().let { id -> "$id.png".also { n ->
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            File(repo.textureDir(meta.id), n).outputStream().use { o -> bmp?.compress(Bitmap.CompressFormat.PNG, 100, o) ?: o.write(bytes) }
                        } } } }
                        part to tex
                    } to name
                }
            }
            _ui.update { it.copy(busy = null) }
            result.onSuccess { (parts, fileName) ->
                // Normalise the import so it sits on the grid at a sensible size.
                val all = MeshOps.merge(parts.map { it.first.mesh })
                val (mn, mx) = all.bounds(); val size = (mx - mn).maxComponent()
                val scale = if (size > 20f || size < 0.05f) 2f / size.coerceAtLeast(1e-6f) else 1f
                val center = (mn + mx) * 0.5f
                val b = SceneBuilder()
                val group = if (parts.size > 1) b.group(uniqueName(fileName.substringBeforeLast('.')), Vec3(camera.target.x, 0f, camera.target.z)) else null
                val objs = parts.map { (part, tex) ->
                    val id = newId()
                    meshes[id] = part.mesh.also { mesh -> for (i in 0 until mesh.vertexCount) mesh.setPos(i, (mesh.pos(i) - Vec3(center.x, mn.y, center.z)) * scale) }
                    SceneObject(
                        name = uniqueName(part.name), meshId = id, parentId = group?.id,
                        transform = Transform(if (group == null) Vec3(camera.target.x, 0f, camera.target.z) else Vec3.ZERO),
                        material = MaterialData(baseColor = part.baseColor, metallic = part.metallic, roughness = part.roughness, texture = tex, name = part.name),
                    )
                }
                commit { it.copy(objects = it.objects + listOfNotNull(group) + objs) }
                select(group?.id ?: objs.first().id)
                frameSelected()
                toast("Imported ${parts.size} mesh${if (parts.size == 1) "" else "es"}" + if (scale != 1f) " (rescaled to fit)" else "")
            }.onFailure { toast("Import failed: ${it.message}") }
        }
    }

    fun renameProject(name: String) {
        val m = meta ?: return
        meta = m.copy(name = name); _ui.update { it.copy(projectName = name, dirty = true) }
    }

    @Suppress("unused") private fun near(a: Float, b: Float) = abs(a - b) < 1e-4f
}
