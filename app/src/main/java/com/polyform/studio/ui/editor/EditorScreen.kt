package com.polyform.studio.ui.editor

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.polyform.studio.ads.AdsManager
import com.polyform.studio.editor.*
import com.polyform.studio.render.StudioGLView
import com.polyform.studio.render.StudioRenderer
import com.polyform.studio.ui.components.GlassSurface
import com.polyform.studio.ui.components.Pill
import com.polyform.studio.ui.components.ToolButton
import com.polyform.studio.ui.theme.StudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EditorScreen(projectId: String, onBack: () -> Unit, initialPrompt: String? = null, vm: EditorViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scene by vm.scene.collectAsStateWithLifecycle()
    val renderResult by vm.renderResult.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var renderSetup by remember { mutableStateOf(false) }
    var videoSetup by remember { mutableStateOf(false) }
    val videoResult by vm.videoResult.collectAsStateWithLifecycle()
    var renameProject by remember { mutableStateOf(false) }
    var exportSelectionOnly by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<ExportFormat?>(null) }

    LaunchedEffect(projectId) { vm.open(projectId) }
    var promptUsed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ui.loading) {
        if (!ui.loading && !promptUsed && !initialPrompt.isNullOrBlank()) {
            promptUsed = true
            if (ui.panel != Panel.AI) vm.setPanel(Panel.AI)
            vm.askAi(initialPrompt)
        }
    }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) } }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val f = pendingExport; pendingExport = null
        if (uri != null && f != null) vm.exportTo(uri, f, exportSelectionOnly) { ok -> if (ok) activity?.let { AdsManager.maybeShowInterstitial(it) } }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFrom(uri, displayName(context, uri))
    }
    val textureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.setTexture(uri) }

    fun startExport(f: ExportFormat, selection: Boolean) {
        exportSelectionOnly = selection; pendingExport = f
        exportLauncher.launch("${ui.projectName.ifBlank { "model" }.replace(Regex("[^A-Za-z0-9_-]+"), "_")}.${f.ext}")
    }

    BackHandler {
        when {
            ui.panel != Panel.NONE -> vm.closePanel()
            ui.mode != EditorMode.OBJECT -> vm.setMode(EditorMode.OBJECT)
            else -> vm.save(then = onBack)
        }
    }

    // Save when the app goes to the background.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP && vm.ui.value.dirty) vm.save(thumbnail = false, quiet = true) }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Box(Modifier.fillMaxSize().background(StudioColors.Bg)) {
        Viewport(vm)

        // ---------- top bar
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp)) {
            GlassSurface(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.save(then = onBack) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Column(Modifier.weight(1f).clickable { renameProject = true }) {
                        Text(ui.projectName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${scene.objects.size} objects · ${formatCount(ui.triangleCount)} tris" + if (ui.saving) " · saving…" else if (ui.dirty) " · edited" else "",
                            style = MaterialTheme.typography.labelSmall, color = StudioColors.TextDim, maxLines = 1,
                        )
                    }
                    IconButton(onClick = vm::undo, enabled = ui.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                    IconButton(onClick = vm::redo, enabled = ui.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                    IconButton(onClick = { vm.save() }) { Icon(Icons.Outlined.Save, "Save") }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "More") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = StudioColors.Surface2) {
                            MenuItem(Icons.Outlined.FileOpen, "Import GLB / OBJ / STL") { menuOpen = false; importLauncher.launch(arrayOf("*/*")) }
                            HorizontalDivider(color = StudioColors.Stroke)
                            MenuItem(Icons.Outlined.ViewInAr, "Export scene as GLB") { menuOpen = false; startExport(ExportFormat.GLB, false) }
                            MenuItem(Icons.Outlined.Description, "Export scene as OBJ") { menuOpen = false; startExport(ExportFormat.OBJ, false) }
                            MenuItem(Icons.Outlined.Print, "Export scene as STL (3D print)") { menuOpen = false; startExport(ExportFormat.STL, false) }
                            if (ui.selectedId != null) MenuItem(Icons.Outlined.Deselect, "Export selection as GLB") { menuOpen = false; startExport(ExportFormat.GLB, true) }
                            HorizontalDivider(color = StudioColors.Stroke)
                            MenuItem(Icons.Outlined.Camera, "Render image") { menuOpen = false; renderSetup = true }
                            MenuItem(Icons.Outlined.Movie, "Export video (MP4)") { menuOpen = false; videoSetup = true }
                            MenuItem(Icons.Outlined.CenterFocusStrong, "Frame all") { menuOpen = false; vm.frameAll() }
                            MenuItem(Icons.Outlined.Videocam, if (ui.lookThrough) "Exit camera view" else "View through camera") { menuOpen = false; vm.toggleLookThrough() }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // ---------- mode switch
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                GlassSurface(shape = RoundedCornerShape(50)) {
                    Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        EditorMode.entries.forEach { m -> Pill(m.label, ui.mode == m, { vm.setMode(m) }) }
                    }
                }
            }
        }

        // ---------- left rail
        Column(Modifier.align(Alignment.CenterStart).padding(start = 10.dp)) {
            AnimatedContent(ui.mode, label = "rail") { mode ->
                if (mode == EditorMode.SCULPT) SculptRail(ui.brush) { vm.setBrush(it) } else ToolRail(ui, vm)
            }
        }

        // ---------- right rail
        Column(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp)) {
            GlassSurface {
                Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ToolButton(Icons.Filled.Add, "Add", ui.panel == Panel.ADD, { vm.setPanel(Panel.ADD) }, tint = StudioColors.Orange)
                    ToolButton(Icons.Outlined.AccountTree, "Scene", ui.panel == Panel.OUTLINER, { vm.setPanel(Panel.OUTLINER) })
                    ToolButton(Icons.Outlined.CenterFocusStrong, "Focus", false, { vm.frameSelected() })
                    ToolButton(Icons.Outlined.Videocam, "Camera view", ui.lookThrough, { vm.toggleLookThrough() })
                    ToolButton(if (ui.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play", ui.playing, { vm.togglePlay() })
                }
            }
        }

        // ---------- bottom dock
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 10.dp, vertical = 8.dp)) {
            SnackbarHost(snackbar, Modifier.fillMaxWidth()) { data ->
                Snackbar(data, containerColor = StudioColors.Surface3, contentColor = StudioColors.Text, shape = RoundedCornerShape(14.dp))
            }
            val maxH = (LocalConfiguration.current.screenHeightDp * 0.46f).dp
            AnimatedVisibility(ui.panel != Panel.NONE, enter = slideInVertically { it / 2 } + fadeIn(), exit = slideOutVertically { it / 2 } + fadeOut()) {
                GlassSurface(Modifier.fillMaxWidth().heightIn(max = maxH).padding(bottom = 8.dp)) {
                    PanelHost(ui, scene, vm, maxH, onPickTexture = { textureLauncher.launch("image/*") }, onImport = { importLauncher.launch(arrayOf("*/*")) })
                }
            }
            if (ui.mode == EditorMode.OBJECT || ui.panel == Panel.AI) TimelineStrip(ui, scene, vm)
            GlassSurface(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    val tabs = when (ui.mode) {
                        EditorMode.OBJECT -> listOf(Panel.OBJECT, Panel.MATERIAL, Panel.WORLD, Panel.ANIMATE, Panel.AI)
                        EditorMode.EDIT -> listOf(Panel.EDIT, Panel.OBJECT, Panel.MATERIAL, Panel.AI)
                        EditorMode.SCULPT -> listOf(Panel.SCULPT, Panel.MATERIAL, Panel.WORLD, Panel.AI)
                    }
                    tabs.forEach { p -> DockTab(p, ui.panel == p) { vm.setPanel(p) } }
                }
            }
        }

        if (ui.loading || ui.busy != null) {
            Box(Modifier.fillMaxSize().background(Color(0x88000000)).clickable(enabled = true, onClick = {}), contentAlignment = Alignment.Center) {
                GlassSurface {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = StudioColors.Orange, modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(ui.busy ?: "Opening project…")
                        if (ui.busy?.startsWith("Making video") == true) {
                            Spacer(Modifier.width(12.dp))
                            TextButton(onClick = vm::cancelVideo) { Text("Cancel") }
                        }
                    }
                }
            }
        }
    }

    if (renameProject) {
        var name by remember { mutableStateOf(ui.projectName) }
        AlertDialog(
            onDismissRequest = { renameProject = false }, containerColor = StudioColors.Surface,
            title = { Text("Project name") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { Button(onClick = { vm.renameProject(name.ifBlank { ui.projectName }); renameProject = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renameProject = false }) { Text("Cancel") } },
        )
    }

    if (renderSetup) RenderSetupDialog(hasCamera = scene.activeCameraId != null, onDismiss = { renderSetup = false }) { w, h, transparent, useCam ->
        renderSetup = false; vm.render(w, h, transparent, useCam)
    }

    if (videoSetup) VideoSetupDialog(
        hasCamera = scene.activeCameraId != null,
        hasAnimation = scene.objects.any { it.keyframes.size >= 2 },
        frames = scene.animation.endFrame + 1, fps = scene.animation.fps,
        onDismiss = { videoSetup = false },
    ) { w, h, useCam, turntable, seconds -> videoSetup = false; vm.exportVideo(w, h, useCam, turntable, seconds) }

    videoResult?.let { uri ->
        AlertDialog(
            onDismissRequest = { vm.dismissVideo(); activity?.let { AdsManager.maybeShowInterstitial(it) } }, containerColor = StudioColors.Surface,
            icon = { Icon(Icons.Outlined.Movie, null, tint = StudioColors.Orange) },
            title = { Text("Video saved") },
            text = { Text("Your MP4 is in the gallery under Movies/Polyform.") },
            confirmButton = {
                Button(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, "video/mp4"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }) }
                }) { Text("Play") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "video/mp4"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Share video"))
                    }) { Text("Share") }
                    TextButton(onClick = { vm.dismissVideo(); activity?.let { AdsManager.maybeShowInterstitial(it) } }) { Text("Close") }
                }
            },
        )
    }

    renderResult?.let { bmp ->
        RenderResultDialog(bmp, onDismiss = { vm.dismissRender(); activity?.let { AdsManager.maybeShowInterstitial(it) } }, onSave = { share ->
            scope.launch {
                val uri = saveToGallery(context, bmp, ui.projectName)
                if (uri == null) snackbar.showSnackbar("Couldn't save the image") else if (share) {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Share render"))
                } else snackbar.showSnackbar("Saved to Pictures/Polyform")
            }
        })
    }
}

@Composable
private fun Viewport(vm: EditorViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var view by remember { mutableStateOf<StudioGLView?>(null) }
    val renderer = remember(vm) { StudioRenderer(vm.camera) { vm.snapshot } }
    AndroidView(
        factory = { ctx ->
            StudioGLView(ctx, renderer, vm).also { v -> view = v; v.currentSnapshot = { vm.snapshot }; v.camera = vm.camera }
        },
        modifier = Modifier.fillMaxSize(),
    )
    // Keep the editor linked to this viewport's renderer (re-applied after every recomposition).
    SideEffect {
        vm.renderer = renderer
        view?.let { v -> vm.invalidate = { v.requestRender() } }
    }
    DisposableEffect(renderer) {
        onDispose { if (vm.renderer === renderer) { vm.renderer = null; vm.invalidate = null } }
    }
    DisposableEffect(lifecycleOwner, view) {
        val v = view
        val obs = LifecycleEventObserver { _, e ->
            when (e) { Lifecycle.Event.ON_RESUME -> v?.onResume(); Lifecycle.Event.ON_PAUSE -> v?.onPause(); else -> Unit }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
}

@Composable
private fun ToolRail(ui: EditorUi, vm: EditorViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassSurface {
            Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ToolButton(Icons.Outlined.NearMe, "Select", ui.tool == Tool.SELECT, { vm.setTool(Tool.SELECT) })
                ToolButton(Icons.Outlined.OpenWith, "Move", ui.tool == Tool.MOVE, { vm.setTool(Tool.MOVE) })
                ToolButton(Icons.Outlined.Sync, "Rotate", ui.tool == Tool.ROTATE, { vm.setTool(Tool.ROTATE) })
                ToolButton(Icons.Outlined.OpenInFull, "Scale", ui.tool == Tool.SCALE, { vm.setTool(Tool.SCALE) })
            }
        }
        AnimatedVisibility(ui.tool != Tool.SELECT) {
            GlassSurface {
                Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AxisButton("All", ui.axis == Axis.FREE, StudioColors.Text) { vm.setAxis(Axis.FREE) }
                    AxisButton("X", ui.axis == Axis.X, StudioColors.AxisX) { vm.setAxis(Axis.X) }
                    AxisButton("Y", ui.axis == Axis.Y, StudioColors.AxisY) { vm.setAxis(Axis.Y) }
                    AxisButton("Z", ui.axis == Axis.Z, StudioColors.AxisZ) { vm.setAxis(Axis.Z) }
                    ToolButton(Icons.Outlined.GridOn, "Snap", ui.snap, { vm.toggleSnap() }, size = 40.dp)
                }
            }
        }
    }
}

@Composable
private fun AxisButton(label: String, active: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (active) color.copy(alpha = 0.25f) else Color.Transparent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = color, style = MaterialTheme.typography.labelLarge) }
}

fun brushIcon(t: BrushType): ImageVector = when (t) {
    BrushType.DRAW -> Icons.Outlined.Gesture
    BrushType.CLAY -> Icons.Outlined.Layers
    BrushType.SMOOTH -> Icons.Outlined.Waves
    BrushType.GRAB -> Icons.Outlined.PanTool
    BrushType.PINCH -> Icons.Outlined.CompareArrows
    BrushType.INFLATE -> Icons.Outlined.BubbleChart
    BrushType.FLATTEN -> Icons.Outlined.HorizontalRule
    BrushType.CREASE -> Icons.Outlined.ChangeHistory
}

@Composable
private fun SculptRail(b: BrushSettings, onChange: (BrushSettings) -> Unit) {
    GlassSurface {
        Column(Modifier.padding(4.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BrushType.entries.forEach { t -> ToolButton(brushIcon(t), t.label, b.type == t, { onChange(b.copy(type = t)) }) }
            HorizontalDivider(color = StudioColors.Stroke, modifier = Modifier.padding(vertical = 2.dp).width(46.dp))
            ToolButton(if (b.invert) Icons.Outlined.Remove else Icons.Outlined.Add, "Invert", b.invert, { onChange(b.copy(invert = !b.invert)) })
        }
    }
}

@Composable
private fun DockTab(p: Panel, active: Boolean, onClick: () -> Unit) {
    val icon = when (p) {
        Panel.OBJECT -> Icons.Outlined.Tune; Panel.MATERIAL -> Icons.Outlined.Palette; Panel.WORLD -> Icons.Outlined.WbSunny
        Panel.ANIMATE -> Icons.Outlined.Movie; Panel.AI -> Icons.Outlined.AutoAwesome; Panel.SCULPT -> Icons.Outlined.Brush
        Panel.EDIT -> Icons.Outlined.Hexagon; else -> Icons.Outlined.Circle
    }
    val color = if (active) StudioColors.Orange else StudioColors.TextDim
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, p.label, tint = color, modifier = Modifier.size(22.dp))
        Text(p.label, color = color, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun MenuItem(icon: ImageVector, text: String, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)

@Composable
private fun RenderSetupDialog(hasCamera: Boolean, onDismiss: () -> Unit, onRender: (Int, Int, Boolean, Boolean) -> Unit) {
    val sizes = listOf("HD 1280×720" to (1280 to 720), "Full HD 1920×1080" to (1920 to 1080), "QHD 2560×1440" to (2560 to 1440), "4K 3840×2160" to (3840 to 2160), "Square 2048" to (2048 to 2048), "Portrait 1080×1920" to (1080 to 1920))
    var sel by remember { mutableIntStateOf(1) }
    var transparent by remember { mutableStateOf(false) }
    var useCam by remember { mutableStateOf(hasCamera) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = StudioColors.Surface,
        icon = { Icon(Icons.Outlined.Camera, null, tint = StudioColors.Orange) },
        title = { Text("Render image") },
        text = {
            Column {
                sizes.forEachIndexed { i, (label, _) ->
                    Row(Modifier.fillMaxWidth().clickable { sel = i }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(sel == i, { sel = i }); Text(label)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(transparent, { transparent = it }); Text("Transparent background") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(useCam, { useCam = it }, enabled = hasCamera); Text(if (hasCamera) "Use scene camera" else "Use scene camera (add one first)")
                }
            }
        },
        confirmButton = { Button(onClick = { val (w, h) = sizes[sel].second; onRender(w, h, transparent, useCam && hasCamera) }) { Text("Render") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun VideoSetupDialog(hasCamera: Boolean, hasAnimation: Boolean, frames: Int, fps: Int, onDismiss: () -> Unit, onExport: (Int, Int, Boolean, Boolean, Int) -> Unit) {
    val sizes = listOf("HD 1280×720" to (1280 to 720), "Full HD 1920×1080" to (1920 to 1080), "Vertical 720×1280 (Reels/Shorts)" to (720 to 1280), "Square 1080×1080" to (1080 to 1080))
    var sel by remember { mutableIntStateOf(0) }
    var useCam by remember { mutableStateOf(hasCamera) }
    var turntable by remember { mutableStateOf(!hasAnimation) }
    var seconds by remember { mutableIntStateOf(6) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = StudioColors.Surface,
        icon = { Icon(Icons.Outlined.Movie, null, tint = StudioColors.Orange) },
        title = { Text("Export video") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                sizes.forEachIndexed { i, (label, _) ->
                    Row(Modifier.fillMaxWidth().clickable { sel = i }, verticalAlignment = Alignment.CenterVertically) { RadioButton(sel == i, { sel = i }); Text(label) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(turntable, { turntable = it }); Text("360° turntable around the view")
                }
                if (turntable) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Length")
                        listOf(4, 6, 10).forEach { sec -> Pill("${sec}s", seconds == sec, { seconds = sec }) }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(useCam, { useCam = it }, enabled = hasCamera); Text(if (hasCamera) "Use scene camera" else "Use scene camera (add one first)")
                    }
                }
                Text(
                    if (turntable) "${seconds * fps} frames at $fps fps." else if (hasAnimation) "$frames frames at $fps fps (${"%.1f".format(frames / fps.toFloat())} s)." else "Nothing is animated yet, so the video would not move. Add keyframes or use the turntable.",
                    color = StudioColors.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { Button(onClick = { val (w, h) = sizes[sel].second; onExport(w, h, useCam && hasCamera && !turntable, turntable, seconds) }) { Text("Export MP4") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RenderResultDialog(bmp: Bitmap, onDismiss: () -> Unit, onSave: (share: Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = StudioColors.Surface,
        title = { Text("Render complete") },
        text = {
            Column {
                Image(bmp.asImageBitmap(), null, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF333333)))
                Text("${bmp.width} × ${bmp.height}", color = StudioColors.TextDim, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { Button(onClick = { onSave(false) }) { Text("Save to gallery") } },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave(true) }) { Text("Share") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

private suspend fun saveToGallery(context: android.content.Context, bmp: Bitmap, name: String): Uri? = withContext(Dispatchers.IO) {
    runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${name.replace(Regex("[^A-Za-z0-9_-]+"), "_")}_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Polyform")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
        context.contentResolver.update(uri, values, null, null)
        uri
    }.getOrNull()
}

private fun displayName(context: android.content.Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}.getOrNull()

fun formatCount(n: Int) = when { n >= 1_000_000 -> "%.1fM".format(n / 1e6); n >= 1000 -> "%.1fk".format(n / 1e3); else -> n.toString() }
