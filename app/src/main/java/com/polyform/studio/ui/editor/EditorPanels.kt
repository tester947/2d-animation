package com.polyform.studio.ui.editor

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.polyform.studio.ai.AnimationKind
import com.polyform.studio.ai.CommandInterpreter
import com.polyform.studio.ai.MaterialPreset
import com.polyform.studio.core.mesh.PrimitiveType
import com.polyform.studio.core.mesh.UvProjection
import com.polyform.studio.core.scene.Environment
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.Scene
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.editor.*
import com.polyform.studio.ui.components.*
import com.polyform.studio.ui.theme.StudioColors

/** Groups slider drags into a single undo step. */
private class LiveEdit { var active = false; fun record(): Boolean { val r = !active; active = true; return r }; fun done() { active = false } }

@Composable
fun PanelHost(ui: EditorUi, scene: Scene, vm: EditorViewModel, maxH: Dp, onPickTexture: () -> Unit, onImport: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ui.panel.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = vm::closePanel, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Close", tint = StudioColors.TextDim) }
        }
        when (ui.panel) {
            Panel.AI -> AiPanel(ui, vm, maxH)
            Panel.OUTLINER -> OutlinerPanel(ui, scene, vm)
            else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                when (ui.panel) {
                    Panel.ADD -> AddPanel(vm, onImport)
                    Panel.OBJECT -> ObjectPanel(ui, scene, vm)
                    Panel.MATERIAL -> MaterialPanel(vm.selected, vm, onPickTexture)
                    Panel.WORLD -> WorldPanel(scene.environment, vm)
                    Panel.ANIMATE -> AnimatePanel(ui, scene, vm)
                    Panel.SCULPT -> SculptPanel(ui.brush, vm)
                    Panel.EDIT -> EditPanel(ui, vm)
                    else -> Unit
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

private fun primIcon(p: PrimitiveType): ImageVector = when (p) {
    PrimitiveType.CUBE -> Icons.Outlined.CheckBoxOutlineBlank; PrimitiveType.SPHERE -> Icons.Outlined.Circle
    PrimitiveType.CYLINDER -> Icons.Outlined.ViewColumn; PrimitiveType.CONE -> Icons.Outlined.ChangeHistory
    PrimitiveType.TORUS -> Icons.Outlined.DonutLarge; PrimitiveType.PLANE -> Icons.Outlined.Crop54
    PrimitiveType.ICOSPHERE -> Icons.Outlined.Hexagon; PrimitiveType.CAPSULE -> Icons.Outlined.Medication
    PrimitiveType.PYRAMID -> Icons.Outlined.Landscape
}

@Composable
private fun Grid(count: Int, columns: Int, cell: @Composable RowScope.(Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (r in 0 until (count + columns - 1) / columns) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in 0 until columns) { val i = r * columns + c; if (i < count) cell(i) else Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun AddPanel(vm: EditorViewModel, onImport: () -> Unit) {
    SectionTitle("Mesh")
    val prims = PrimitiveType.entries
    Grid(prims.size, 4) { i -> ActionTile(primIcon(prims[i]), prims[i].label, { vm.addPrimitiveFromMenu(prims[i]) }, Modifier.weight(1f)) }
    SectionTitle("Ready-made models")
    val t = TemplateKind.entries
    Grid(t.size, 3) { i -> ActionTile(Icons.Outlined.Widgets, t[i].label, { vm.addTemplateFromMenu(t[i]) }, Modifier.weight(1f), StudioColors.Cyan) }
    SectionTitle("Light & camera")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(Icons.Outlined.Lightbulb, "Point light", { vm.addLight(false) }, Modifier.weight(1f), Color(0xFFFFD54F))
        ActionTile(Icons.Outlined.Highlight, "Spot light", { vm.addLight(true) }, Modifier.weight(1f), Color(0xFFFFD54F))
        ActionTile(Icons.Outlined.Videocam, "Camera", { vm.addCamera() }, Modifier.weight(1f), StudioColors.Purple)
        ActionTile(Icons.Outlined.FileOpen, "Import", { vm.closePanel(); onImport() }, Modifier.weight(1f))
    }
}

private fun kindIcon(o: SceneObject) = when (o.kind) {
    ObjectKind.MESH -> Icons.Outlined.ViewInAr; ObjectKind.POINT_LIGHT -> Icons.Outlined.Lightbulb; ObjectKind.SPOT_LIGHT -> Icons.Outlined.Highlight
    ObjectKind.CAMERA -> Icons.Outlined.Videocam; ObjectKind.GROUP -> Icons.Outlined.FolderOpen
}

@Composable
private fun OutlinerPanel(ui: EditorUi, scene: Scene, vm: EditorViewModel) {
    val rows = remember(scene.objects) {
        val out = mutableListOf<Pair<SceneObject, Int>>()
        fun walk(parent: String?, depth: Int) { scene.objects.filter { it.parentId == parent || (depth == 0 && parent == null && it.parentId != null && scene.byId(it.parentId) == null) }.forEach { out += it to depth; walk(it.id, depth + 1) } }
        walk(null, 0); out
    }
    if (rows.isEmpty()) Text("The scene is empty. Tap + to add something.", color = StudioColors.TextDim, modifier = Modifier.padding(vertical = 16.dp))
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
        items(rows, key = { it.first.id }) { (o, depth) ->
            val sel = ui.selectedId == o.id
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (sel) StudioColors.Orange.copy(alpha = 0.18f) else Color.Transparent)
                    .clickable { vm.select(o.id) }.padding(start = (8 + depth * 18).dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(kindIcon(o), null, tint = if (sel) StudioColors.Orange else StudioColors.TextDim, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(o.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (o.visible) StudioColors.Text else StudioColors.TextDim)
                if (o.keyframes.isNotEmpty()) Icon(Icons.Outlined.Diamond, "Animated", tint = Color(0xFFFFD54F), modifier = Modifier.size(14.dp))
                if (scene.activeCameraId == o.id) Icon(Icons.Filled.Star, "Active camera", tint = StudioColors.Purple, modifier = Modifier.size(14.dp))
                IconButton(onClick = { vm.toggleVisibility(o.id) }, modifier = Modifier.size(34.dp)) {
                    Icon(if (o.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, "Toggle visibility", tint = StudioColors.TextDim, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ObjectPanel(ui: EditorUi, scene: Scene, vm: EditorViewModel) {
    val o = vm.selected
    if (o == null) { Text("Tap an object in the viewport or the Scene list to edit it.", color = StudioColors.TextDim, modifier = Modifier.padding(vertical = 12.dp)); return }
    var name by remember(o.id) { mutableStateOf(o.name) }
    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { vm.rename(o.id, name) }),
        trailingIcon = { if (name != o.name) IconButton(onClick = { vm.rename(o.id, name) }) { Icon(Icons.Default.Check, "Apply") } })
    val t = com.polyform.studio.core.scene.Animator.evaluate(o, ui.frame.toFloat(), scene.animation.easing)
    SectionTitle("Transform" + if (o.keyframes.isNotEmpty()) " · auto-key on" else "")
    Vec3Row("Location", t.position.x, t.position.y, t.position.z) { i, v -> vm.setTransformField(t.copy(position = t.position.with(i, v))) }
    Vec3Row("Rotation (°)", t.rotation.x, t.rotation.y, t.rotation.z) { i, v -> vm.setTransformField(t.copy(rotation = t.rotation.with(i, v))) }
    Vec3Row("Scale", t.scale.x, t.scale.y, t.scale.z) { i, v -> vm.setTransformField(t.copy(scale = t.scale.with(i, v))) }
    SectionTitle("Actions")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(Icons.Outlined.ContentCopy, "Duplicate", { vm.duplicateSelected() }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.CenterFocusStrong, "Focus", { vm.frameSelected() }, Modifier.weight(1f))
        ActionTile(if (o.visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (o.visible) "Hide" else "Show", { vm.toggleVisibility(o.id) }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.Delete, "Delete", { vm.deleteSelected() }, Modifier.weight(1f), Color(0xFFFF6B6B))
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(Icons.Outlined.CreateNewFolder, "Group", { vm.groupSelectedWithNew() }, Modifier.weight(1f))
        ParentPicker(o, scene, vm, Modifier.weight(1f))
        ActionTile(Icons.Outlined.RestartAlt, "Reset", { vm.setTransformField(com.polyform.studio.core.scene.Transform(t.position)) }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.VerticalAlignBottom, "To floor", { vm.setTransformField(t.copy(position = t.position.copy(y = 0f))) }, Modifier.weight(1f))
    }
    when (o.kind) {
        ObjectKind.MESH -> {
            SectionTitle("Geometry")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Smooth shading", o.smoothShading, { vm.meshOperation("shade_smooth") })
                Pill("Flat shading", !o.smoothShading, { vm.meshOperation("flat") })
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.Outlined.GridView, "Subdivide", { vm.meshOperation("subdivide") }, Modifier.weight(1f))
                ActionTile(Icons.Outlined.Waves, "Smooth", { vm.meshOperation("smooth") }, Modifier.weight(1f))
                ActionTile(Icons.Outlined.Compress, "Decimate", { vm.meshOperation("decimate") }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.Outlined.FlipToBack, "Flip normals", { vm.meshOperation("flip") }, Modifier.weight(1f))
                ActionTile(Icons.Outlined.FilterCenterFocus, "Origin to center", { vm.meshOperation("recenter") }, Modifier.weight(1f))
                ActionTile(Icons.Outlined.Hexagon, "Edit mesh", { vm.setMode(EditorMode.EDIT) }, Modifier.weight(1f))
            }
            SectionTitle("UV mapping")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(UvProjection.entries) { p -> Pill(p.label, false, { vm.applyUv(p) }) } }
        }
        ObjectKind.POINT_LIGHT, ObjectKind.SPOT_LIGHT -> LightProps(o, vm)
        ObjectKind.CAMERA -> {
            SectionTitle("Camera")
            val live = remember { LiveEdit() }
            LabeledSlider("Field of view", o.fov, 15f..110f, { v -> vm.updateSelectedLive(live.record()) { it.copy(fov = v) } }, format = { "${it.toInt()}°" }, onDone = live::done)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.Outlined.Star, if (scene.activeCameraId == o.id) "Active" else "Set active", { vm.setActiveCamera(o.id) }, Modifier.weight(1f), if (scene.activeCameraId == o.id) StudioColors.Purple else StudioColors.Text)
                ActionTile(Icons.Outlined.Visibility, "Look through", { vm.setActiveCamera(o.id); vm.toggleLookThrough() }, Modifier.weight(1f))
                ActionTile(Icons.Outlined.CameraAlt, "Align to view", { vm.alignCameraToView() }, Modifier.weight(1f))
            }
        }
        ObjectKind.GROUP -> Text("Groups move, rotate and scale all of their children together. Tap a child in the viewport again to edit just that part.", color = StudioColors.TextDim, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun ParentPicker(o: SceneObject, scene: Scene, vm: EditorViewModel, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ActionTile(Icons.Outlined.Link, if (o.parentId == null) "Parent…" else "Unparent", { if (o.parentId != null) vm.setParent(o.id, null) else open = true }, Modifier.fillMaxWidth())
        DropdownMenu(open, { open = false }, containerColor = StudioColors.Surface2) {
            val candidates = scene.objects.filter { it.id != o.id && scene.descendants(o.id).none { d -> d.id == it.id } }
            if (candidates.isEmpty()) DropdownMenuItem(text = { Text("No other objects") }, onClick = { open = false })
            candidates.forEach { c -> DropdownMenuItem(text = { Text(c.name) }, leadingIcon = { Icon(kindIcon(c), null) }, onClick = { open = false; vm.setParent(o.id, c.id) }) }
        }
    }
}

@Composable
private fun LightProps(o: SceneObject, vm: EditorViewModel) {
    val live = remember { LiveEdit() }
    SectionTitle("Light")
    ColorRow(o.lightColor) { c -> vm.updateSelectedLive(true) { it.copy(lightColor = c) } }
    LabeledSlider("Intensity", o.lightIntensity, 0f..80f, { v -> vm.updateSelectedLive(live.record()) { it.copy(lightIntensity = v) } }, format = { "%.1f".format(it) }, onDone = live::done)
    LabeledSlider("Range", o.lightRange, 1f..60f, { v -> vm.updateSelectedLive(live.record()) { it.copy(lightRange = v) } }, format = { "%.1f m".format(it) }, onDone = live::done)
    if (o.kind == ObjectKind.SPOT_LIGHT) LabeledSlider("Cone angle", o.spotAngle, 5f..80f, { v -> vm.updateSelectedLive(live.record()) { it.copy(spotAngle = v) } }, format = { "${it.toInt()}°" }, onDone = live::done)
}

private val materialPresets = listOf(
    "Plastic" to MaterialPreset.PLASTIC, "Matte" to MaterialPreset.MATTE, "Glossy" to MaterialPreset.GLOSSY, "Metal" to MaterialPreset.METAL,
    "Chrome" to MaterialPreset.CHROME, "Gold" to MaterialPreset.GOLD, "Rubber" to MaterialPreset.RUBBER, "Glow" to MaterialPreset.GLOW,
)

@Composable
private fun MaterialPanel(o: SceneObject?, vm: EditorViewModel, onPickTexture: () -> Unit) {
    if (o == null || o.kind != ObjectKind.MESH) { Text("Select a mesh object to edit its material.", color = StudioColors.TextDim, modifier = Modifier.padding(vertical = 12.dp)); return }
    val m = o.material
    val live = remember { LiveEdit() }
    SectionTitle("Presets")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(materialPresets) { (label, p) ->
            Pill(label, false, {
                vm.updateSelectedLive(true) { it.copy(material = it.material.copy(metallic = p.metallic, roughness = p.roughness, emission = p.emission,
                    baseColor = if (p == MaterialPreset.GOLD) 0xFFFFC53D.toInt() else if (p == MaterialPreset.CHROME) 0xFFE6E8EC.toInt() else it.material.baseColor)) }
            })
        }
    }
    SectionTitle("Base color")
    ColorRow(m.baseColor) { c -> vm.updateSelectedLive(live.record()) { it.copy(material = it.material.copy(baseColor = c)) }; live.done() }
    SectionTitle("Surface")
    LabeledSlider("Metallic", m.metallic, 0f..1f, { v -> vm.updateSelectedLive(live.record()) { it.copy(material = it.material.copy(metallic = v)) } }, onDone = live::done)
    LabeledSlider("Roughness", m.roughness, 0f..1f, { v -> vm.updateSelectedLive(live.record()) { it.copy(material = it.material.copy(roughness = v)) } }, onDone = live::done)
    LabeledSlider("Emission", m.emission, 0f..2f, { v -> vm.updateSelectedLive(live.record()) { it.copy(material = it.material.copy(emission = v)) } }, onDone = live::done)
    SectionTitle("Texture")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ActionTile(Icons.Outlined.Image, if (m.texture == null) "Choose image" else "Replace", onPickTexture, Modifier.weight(1f))
        if (m.texture != null) ActionTile(Icons.Outlined.HideImage, "Remove", { vm.removeTexture() }, Modifier.weight(1f))
    }
    if (m.texture != null) LabeledSlider("Texture tiling", m.uvScale, 0.1f..10f, { v -> vm.updateSelectedLive(live.record()) { it.copy(material = it.material.copy(uvScale = v)) } }, format = { "%.1f×".format(it) }, onDone = live::done)
}

private val skyPresets = listOf(
    "Studio" to Environment(),
    "Daylight" to Environment(sunAzimuth = 30f, sunElevation = 60f, sunIntensity = 3.2f, sunColor = 0xFFFFF8EE.toInt(), ambient = 0.6f, skyTop = 0xFF4A90E2.toInt(), skyBottom = 0xFFCFE6FF.toInt()),
    "Sunset" to Environment(sunAzimuth = 250f, sunElevation = 12f, sunIntensity = 2.6f, sunColor = 0xFFFFB070.toInt(), ambient = 0.5f, skyTop = 0xFF3A2C5A.toInt(), skyBottom = 0xFFE07A4F.toInt()),
    "Night" to Environment(sunAzimuth = 120f, sunElevation = 35f, sunIntensity = 0.6f, sunColor = 0xFF9FB4FF.toInt(), ambient = 0.25f, skyTop = 0xFF05070F.toInt(), skyBottom = 0xFF141A2E.toInt()),
    "Dark stage" to Environment(sunIntensity = 1.0f, ambient = 0.2f, skyTop = 0xFF15161C.toInt(), skyBottom = 0xFF050507.toInt()),
)

@Composable
private fun WorldPanel(env: Environment, vm: EditorViewModel) {
    val live = remember { LiveEdit() }
    fun set(f: (Environment) -> Environment) = vm.updateEnvironmentLive(live.record(), f)
    SectionTitle("Lighting presets")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(skyPresets) { (label, p) -> Pill(label, false, { vm.updateEnvironment { p.copy(showGrid = it.showGrid, exposure = it.exposure) } }) }
    }
    SectionTitle("Sun")
    LabeledSlider("Direction", env.sunAzimuth, 0f..360f, { v -> set { it.copy(sunAzimuth = v) } }, format = { "${it.toInt()}°" }, onDone = live::done)
    LabeledSlider("Height", env.sunElevation, -10f..90f, { v -> set { it.copy(sunElevation = v) } }, format = { "${it.toInt()}°" }, onDone = live::done)
    LabeledSlider("Strength", env.sunIntensity, 0f..8f, { v -> set { it.copy(sunIntensity = v) } }, onDone = live::done)
    ColorRow(env.sunColor) { c -> vm.updateEnvironment { it.copy(sunColor = c) } }
    SectionTitle("Environment")
    LabeledSlider("Ambient light", env.ambient, 0f..2f, { v -> set { it.copy(ambient = v) } }, onDone = live::done)
    LabeledSlider("Exposure", env.exposure, 0.2f..3f, { v -> set { it.copy(exposure = v) } }, onDone = live::done)
    Text("Sky top", style = MaterialTheme.typography.bodySmall, color = StudioColors.TextDim)
    ColorRow(env.skyTop) { c -> vm.updateEnvironment { it.copy(skyTop = c) } }
    Text("Sky horizon", style = MaterialTheme.typography.bodySmall, color = StudioColors.TextDim)
    ColorRow(env.skyBottom) { c -> vm.updateEnvironment { it.copy(skyBottom = c) } }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        Text("Show grid", modifier = Modifier.weight(1f))
        Switch(env.showGrid, { v -> vm.updateEnvironment { it.copy(showGrid = v) } })
    }
    SectionTitle("View")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(listOf("Perspective" to "persp", "Front" to "front", "Back" to "back", "Right" to "right", "Left" to "left", "Top" to "top")) { (l, k) -> Pill(l, false, { vm.viewPreset(k) }) }
    }
}

@Composable
fun TimelineStrip(ui: EditorUi, scene: Scene, vm: EditorViewModel) {
    val sel = vm.selected
    val hasAnim = scene.objects.any { it.keyframes.isNotEmpty() }
    if (!hasAnim && ui.panel != Panel.ANIMATE) return
    GlassSurface(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::togglePlay, modifier = Modifier.size(36.dp)) { Icon(if (ui.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play", tint = StudioColors.Orange) }
            Box(Modifier.weight(1f).height(36.dp), contentAlignment = Alignment.Center) {
                val end = scene.animation.endFrame
                val allKeys = remember(scene.objects) { scene.objects.flatMap { o -> o.keyframes.map { it.frame } }.toSet() }
                val selKeys = sel?.keyframes?.map { it.frame }?.toSet() ?: emptySet()
                Canvas(Modifier.fillMaxWidth().height(10.dp).padding(horizontal = 10.dp)) {
                    allKeys.forEach { f ->
                        val x = size.width * f / end.toFloat()
                        drawCircle(if (f in selKeys) Color(0xFFFFD54F) else Color(0x66FFFFFF), radius = if (f in selKeys) 4.dp.toPx() else 3.dp.toPx(), center = Offset(x, size.height / 2))
                    }
                }
                Slider(
                    value = ui.frame.toFloat(), onValueChange = { vm.setFrame(it.toInt()) }, valueRange = 0f..end.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = StudioColors.Orange, activeTrackColor = Color(0x55FF8A3D), inactiveTrackColor = Color(0x22FFFFFF)),
                )
            }
            Text("${ui.frame}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(36.dp))
            IconButton(onClick = vm::insertKey, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Diamond, "Insert keyframe", tint = Color(0xFFFFD54F)) }
        }
    }
}

@Composable
private fun AnimatePanel(ui: EditorUi, scene: Scene, vm: EditorViewModel) {
    val sel = vm.selected
    Text(
        if (sel == null) "Select an object, move to a frame, set its pose and tap the diamond to add a keyframe."
        else "${sel.name}: ${sel.keyframes.size} keyframe(s). Changing an animated object adds a key automatically.",
        color = StudioColors.TextDim, style = MaterialTheme.typography.bodySmall,
    )
    SectionTitle("Keyframes")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(Icons.Outlined.SkipPrevious, "Prev key", { vm.jumpKey(false) }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.Diamond, "Add key", { vm.insertKey() }, Modifier.weight(1f), Color(0xFFFFD54F))
        ActionTile(Icons.Outlined.RemoveCircleOutline, "Delete key", { vm.deleteKey() }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.SkipNext, "Next key", { vm.jumpKey(true) }, Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(Icons.Outlined.FirstPage, "Start", { vm.setFrame(0) }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.LastPage, "End", { vm.setFrame(scene.animation.endFrame) }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.DeleteSweep, "Clear keys", { vm.clearKeys() }, Modifier.weight(1f))
    }
    SectionTitle("Quick animations")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(AnimationKind.entries) { k -> Pill(k.name.lowercase().replaceFirstChar { it.uppercase() }, false, { if (!vm.animateSelected(k)) vm.askAi("animate") }) }
    }
    SectionTitle("Settings")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("FPS", color = StudioColors.TextDim)
        NumberField(scene.animation.fps.toFloat(), { vm.setAnimationSettings(it.toInt(), scene.animation.endFrame, scene.animation.easing) }, Modifier.weight(1f))
        Text("End", color = StudioColors.TextDim)
        NumberField(scene.animation.endFrame.toFloat(), { vm.setAnimationSettings(scene.animation.fps, it.toInt(), scene.animation.easing) }, Modifier.weight(1f))
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        Text("Ease in / out", modifier = Modifier.weight(1f))
        Switch(scene.animation.easing, { vm.setAnimationSettings(scene.animation.fps, scene.animation.endFrame, it) })
    }
    Text("Duration: ${"%.1f".format(scene.animation.endFrame / scene.animation.fps.toFloat())} s. Animation is exported in GLB files.", color = StudioColors.TextDim, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SculptPanel(b: BrushSettings, vm: EditorViewModel) {
    SectionTitle("Brush")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(BrushType.entries) { t -> Pill(t.label, b.type == t, { vm.setBrush(b.copy(type = t)) }) } }
    LabeledSlider("Radius", b.radius, 0.02f..1.5f, { vm.setBrush(b.copy(radius = it)) }, format = { "%.2f".format(it) })
    LabeledSlider("Strength", b.strength, 0.02f..1f, { vm.setBrush(b.copy(strength = it)) }, format = { "${(it * 100).toInt()}%" })
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Subtract (invert)", modifier = Modifier.weight(1f)); Switch(b.invert, { vm.setBrush(b.copy(invert = it)) })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Mirror X symmetry", modifier = Modifier.weight(1f)); Switch(b.symmetryX, { vm.setBrush(b.copy(symmetryX = it)) })
    }
    SectionTitle("Mesh")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(Icons.Outlined.GridView, "Add detail", { vm.meshOperation("subdivide") }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.Waves, "Smooth all", { vm.meshOperation("smooth") }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.Check, "Done", { vm.setMode(EditorMode.OBJECT) }, Modifier.weight(1f), StudioColors.Orange)
    }
    Text("Drag on the model to sculpt. Use two fingers to move the view, or drag off the model to orbit.", color = StudioColors.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun EditPanel(ui: EditorUi, vm: EditorViewModel) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Vertices", ui.editSelect == EditSelect.VERTEX, { vm.setEditSelect(EditSelect.VERTEX) })
        Pill("Faces", ui.editSelect == EditSelect.FACE, { vm.setEditSelect(EditSelect.FACE) })
        Spacer(Modifier.weight(1f))
        Text("${ui.editSelectionCount} selected", color = StudioColors.TextDim, modifier = Modifier.align(Alignment.CenterVertically))
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(Icons.Outlined.SelectAll, "Select all", { vm.editSelectAll() }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.Deselect, "Deselect", { vm.editDeselect() }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.Upload, "Extrude", { vm.editExtrude() }, Modifier.weight(1f), StudioColors.Cyan)
        ActionTile(Icons.Outlined.Delete, "Delete", { vm.editDelete() }, Modifier.weight(1f), Color(0xFFFF6B6B))
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(Icons.Outlined.GridView, "Subdivide", { vm.meshOperation("subdivide") }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.Waves, "Smooth", { vm.meshOperation("smooth") }, Modifier.weight(1f))
        ActionTile(Icons.Outlined.Check, "Done", { vm.setMode(EditorMode.OBJECT) }, Modifier.weight(1f), StudioColors.Orange)
    }
    Text("Tap vertices or faces to select them, then pick Move, Rotate or Scale on the left and drag near the selection.", color = StudioColors.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun AiPanel(ui: EditorUi, vm: EditorViewModel, maxH: Dp) {
    var text by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(ui.aiLog.size) { if (ui.aiLog.isNotEmpty()) listState.animateScrollToItem(ui.aiLog.size - 1) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.askAi(it) }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    Column {
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().heightIn(max = maxH - 170.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ui.aiLog) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
                    Text(
                        m.text, modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (m.fromUser) StudioColors.Purple.copy(alpha = 0.35f) else StudioColors.Surface3).padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        val scene by vm.scene.collectAsState()
        val cartoon = remember(scene.cartoon) { scene.cartoon?.let { runCatching { com.polyform.studio.ai.cartoon.CartoonScene.fromJson(it) }.getOrNull() } }
        var showAssets by remember { mutableStateOf(false) }
        val suggestions = remember(cartoon) {
            if (cartoon == null) listOf("A farmer shows a boy a tomato and the boy asks how tomatoes grow", "A girl and her grandma talk in the park") + CommandInterpreter.SUGGESTIONS
            else {
                val names = cartoon.assets.characters.mapNotNull { com.polyform.studio.ai.cartoon.CartoonLibrary.character(it)?.name?.lowercase() }
                val a = names.getOrElse(0) { "boy" }; val b = names.getOrElse(1) { a }
                listOf("Make the video", "Make the $b walk to the $a", "Close up on the $b", "Make the $a happy", "The $b says \"Thank you!\"", "Make the $b dance", "Make it night", "Change the background to the park", "Make it 20 seconds")
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            if (cartoon != null) item {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Pill("Open in Godot Cartoon Studio", true, {
                    vm.save(quiet = true) { vm.currentProjectId?.let { ctx.startActivity(com.polyform.studio.studio.CartoonStudioActivity.intent(ctx, it)) } }
                }, color = StudioColors.Purple)
            }
            if (cartoon != null) item { Pill(if (showAssets) "Hide assets" else "Assets", showAssets, { showAssets = !showAssets }) }
            items(suggestions) { s -> Pill(s, false, { vm.askAi(s) }) }
        }
        if (cartoon != null && showAssets) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                val lib = com.polyform.studio.ai.cartoon.CartoonLibrary
                items(lib.characters.filter { it.id !in cartoon.assets.characters }) { c -> Pill("+ ${c.name}", false, { vm.askAi("add a ${c.name.lowercase()}") }) }
                items(lib.objects.filter { it.id !in cartoon.assets.objects }) { o -> Pill("+ ${o.info.name}", false, { vm.askAi("add a ${o.info.tags.first()}") }) }
                items(lib.environments.filter { it.id != cartoon.assets.environment }) { e -> Pill(e.info.name, false, { vm.askAi("change the background to the ${e.info.tags.first()}") }) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Describe a scene or a change…") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { vm.askAi(text); text = "" }),
                shape = RoundedCornerShape(16.dp),
            )
            IconButton(onClick = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a command, e.g. \"add a red cube\"")
                }
                runCatching { speech.launch(intent) }.onFailure { android.widget.Toast.makeText(context, "Voice input isn't available on this device", android.widget.Toast.LENGTH_SHORT).show() }
            }) { Icon(Icons.Outlined.Mic, "Voice command", tint = StudioColors.TextDim) }
            Box(Modifier.size(44.dp).clip(CircleShape).background(StudioColors.Accent).clickable { vm.askAi(text); text = "" }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

