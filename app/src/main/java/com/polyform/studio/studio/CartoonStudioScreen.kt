package com.polyform.studio.studio

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentContainerView
import com.polyform.studio.R
import com.polyform.studio.ai.cartoon.CartoonLibrary

/** Dark purple Cartoon Studio palette. */
private object Studio {
    val Bg = Color(0xFF120A24)
    val Bg2 = Color(0xFF1B1035)
    val Panel = Color(0xFF221541)
    val Panel2 = Color(0xFF2D1D55)
    val Stroke = Color(0x33B79CFF)
    val Violet = Color(0xFF8B5CFF)
    val Pink = Color(0xFFFF5FA2)
    val Cyan = Color(0xFF52E0FF)
    val Text = Color(0xFFF1ECFF)
    val Dim = Color(0xFFA99BCB)
    val Accent = Brush.linearGradient(listOf(Color(0xFF7B4DFF), Color(0xFFC14DFF), Pink))
    val ShotColors = listOf(Color(0xFF7B4DFF), Color(0xFF3FB6FF), Color(0xFFFF7A59), Color(0xFF39D98A), Color(0xFFFFC542), Color(0xFFFF5FA2))
}

@Composable
fun CartoonStudioScreen(vm: CartoonStudioViewModel, onBack: () -> Unit, attachStage: () -> Unit) {
    val ui by vm.ui.collectAsState()
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Studio.Bg, Studio.Bg2)))) {
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            val wide = maxWidth > maxHeight && maxWidth >= 600.dp
            Column(Modifier.fillMaxSize()) {
                TopBar(ui, onBack, onExport = vm::exportVideo, onCamera = { vm.setFreeCamera(!ui.freeCamera) })
                if (wide) {
                    Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                StageView(ui, vm, attachStage, Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = true))
                            }
                            TimelineBar(ui, vm)
                        }
                        ChatPanel(ui, vm, Modifier.width(340.dp).fillMaxHeight())
                    }
                } else {
                    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StageView(ui, vm, attachStage, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        TimelineBar(ui, vm)
                        ChatPanel(ui, vm, Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        }
    }

    ui.videoUri?.let { uri ->
        AlertDialog(
            onDismissRequest = vm::clearVideo,
            containerColor = Studio.Panel,
            icon = { Icon(Icons.Default.Movie, null, tint = Studio.Cyan) },
            title = { Text("Your cartoon is ready", color = Studio.Text) },
            text = { Text("Saved to Movies/Polyform as a 720p MP4 with voices.", color = Studio.Dim) },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                    vm.clearVideo()
                }) { Text("Watch", color = Studio.Cyan) }
            },
            dismissButton = {
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(Intent.createChooser(send, "Share video")) }
                    vm.clearVideo()
                }) { Icon(Icons.Default.Share, null, tint = Studio.Dim, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Share", color = Studio.Dim) }
            },
        )
    }
    ui.error?.let { msg ->
        AlertDialog(
            onDismissRequest = vm::clearError, containerColor = Studio.Panel,
            title = { Text("Something went wrong", color = Studio.Text) }, text = { Text(msg, color = Studio.Dim) },
            confirmButton = { TextButton(onClick = vm::clearError) { Text("OK", color = Studio.Cyan) } },
        )
    }
}

@Composable
private fun TopBar(ui: StudioUi, onBack: () -> Unit, onExport: () -> Unit, onCamera: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Studio.Text) }
        Column(Modifier.weight(1f)) {
            Text("AI Cartoon Studio", color = Studio.Dim, fontSize = 11.sp, letterSpacing = 1.sp)
            Text(ui.projectName, color = Studio.Text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (ui.hasScene) {
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(Studio.Panel).clickable(onClick = onCamera).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (ui.freeCamera) Icons.Default.Explore else Icons.Default.Videocam, null, tint = Studio.Cyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (ui.freeCamera) "Free view" else "Story cam", color = Studio.Text, fontSize = 13.sp)
            }
            Spacer(Modifier.width(8.dp))
        }
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).background(if (ui.hasScene && ui.busy == null) Studio.Accent else Brush.linearGradient(listOf(Studio.Panel2, Studio.Panel2)))
                .clickable(enabled = ui.hasScene && ui.busy == null, onClick = onExport).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Movie, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Export MP4", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(6.dp))
    }
}

@Composable
private fun StageView(ui: StudioUi, vm: CartoonStudioViewModel, attachStage: () -> Unit, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black).border(1.dp, Studio.Stroke, RoundedCornerShape(16.dp))) {
        AndroidView(factory = { ctx -> FragmentContainerView(ctx).apply { id = R.id.godot_stage } }, modifier = Modifier.fillMaxSize())
        LaunchedEffect(Unit) { attachStage() }
        if (!ui.stageReady) {
            Column(Modifier.fillMaxSize().background(Studio.Bg2), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Studio.Violet, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(10.dp))
                Text("Starting the Godot stage…", color = Studio.Dim, fontSize = 13.sp)
            }
        } else if (!ui.hasScene) {
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Text("Describe your cartoon in the chat and it appears here.", color = Studio.Dim, fontSize = 13.sp)
            }
        }
        ui.busy?.let { label ->
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC120A24)).padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = Studio.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text("Cancel", color = Studio.Pink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.cancelExport() }.padding(6.dp))
                }
                Spacer(Modifier.height(6.dp))
                val p = ui.progress
                if (p == null) LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape), color = Studio.Cyan, trackColor = Studio.Panel2)
                else LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().clip(CircleShape), color = Studio.Cyan, trackColor = Studio.Panel2)
            }
        }
    }
}

@Composable
private fun TimelineBar(ui: StudioUi, vm: CartoonStudioViewModel) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val total = (ui.frames - 1).coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Studio.Panel).padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (ui.hasScene) Studio.Accent else Brush.linearGradient(listOf(Studio.Panel2, Studio.Panel2)))
                    .clickable(enabled = ui.hasScene && ui.busy == null) { vm.togglePlay() },
                contentAlignment = Alignment.Center,
            ) { Icon(if (ui.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (ui.playing) "Pause" else "Play", tint = Color.White) }
            Spacer(Modifier.width(10.dp))
            val shown = if (dragging) dragValue.toInt() else ui.frame
            Text("${clock(shown, ui.fps)} / ${clock(ui.frames, ui.fps)}", color = Studio.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("${ui.fps} fps · 720p", color = Studio.Dim, fontSize = 12.sp)
        }
        Slider(
            value = if (dragging) dragValue else ui.frame.toFloat().coerceIn(0f, total.toFloat()),
            onValueChange = { dragging = true; dragValue = it; vm.seek(it.toInt()) },
            onValueChangeFinished = { dragging = false },
            valueRange = 0f..total.toFloat(),
            enabled = ui.hasScene && ui.busy == null,
            colors = SliderDefaults.colors(thumbColor = Studio.Cyan, activeTrackColor = Studio.Violet, inactiveTrackColor = Studio.Panel2),
            modifier = Modifier.height(30.dp),
        )
        if (ui.shots.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                ui.shots.forEachIndexed { i, sh ->
                    val active = ui.frame in sh.start..sh.end
                    val c = Studio.ShotColors[i % Studio.ShotColors.size]
                    Box(
                        Modifier.weight((sh.end - sh.start + 1).toFloat().coerceAtLeast(1f)).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                            .background(c.copy(alpha = if (active) 0.95f else 0.45f))
                            .border(if (active) 1.5.dp else 0.dp, if (active) Color.White else Color.Transparent, RoundedCornerShape(8.dp))
                            .clickable(enabled = ui.busy == null) { vm.seek(sh.start) }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text("${i + 1} ${sh.label}", color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun clock(frame: Int, fps: Int): String {
    val s = frame / fps.coerceAtLeast(1)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun ChatPanel(ui: StudioUi, vm: CartoonStudioViewModel, modifier: Modifier) {
    var text by remember { mutableStateOf("") }
    var showAssets by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(ui.chat.size) { if (ui.chat.isNotEmpty()) list.animateScrollToItem(ui.chat.size - 1) }
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Studio.Panel).border(1.dp, Studio.Stroke, RoundedCornerShape(16.dp))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, tint = Studio.Pink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("AI director", color = Studio.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).background(if (showAssets) Studio.Violet else Studio.Panel2).clickable { showAssets = !showAssets }.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (showAssets) Icons.Default.Close else Icons.Default.Widgets, null, tint = Studio.Text, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Assets", color = Studio.Text, fontSize = 12.sp)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ui.chat) { m -> Bubble(m) }
        }
        AnimatedVisibility(showAssets) { AssetDrawer(vm) }
        Suggestions(ui) { vm.ask(it) }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                placeholder = { Text(if (ui.hasScene) "Change something… e.g. make it night" else "Describe a cartoon…", color = Studio.Dim, fontSize = 14.sp) },
                modifier = Modifier.weight(1f), maxLines = 4, shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { vm.ask(text); text = "" }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Studio.Text, unfocusedTextColor = Studio.Text, focusedBorderColor = Studio.Violet, unfocusedBorderColor = Studio.Stroke,
                    cursorColor = Studio.Cyan, focusedContainerColor = Studio.Bg2, unfocusedContainerColor = Studio.Bg2,
                ),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(Studio.Accent).clickable(enabled = text.isNotBlank() && ui.busy == null) { vm.ask(text); text = "" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.White) }
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(14.dp, 14.dp, if (m.fromUser) 4.dp else 14.dp, if (m.fromUser) 14.dp else 4.dp))
                .background(if (m.fromUser) Studio.Violet else Studio.Panel2).padding(horizontal = 12.dp, vertical = 9.dp),
        ) { Text(m.text, color = Studio.Text, fontSize = 14.sp, lineHeight = 19.sp) }
    }
}

@Composable
private fun Suggestions(ui: StudioUi, onPick: (String) -> Unit) {
    val cast = ui.cast.map { it.lowercase() }
    val items = if (!ui.hasScene) listOf(
        "A farmer and a small boy are talking in a village. The farmer shows the boy a tomato and the boy asks how tomatoes grow.",
        "A girl and her grandma are in the park. The girl waves and says hello. Grandma laughs.",
        "A teacher and a boy in a room. The boy asks why the sky is blue.",
        "A robot and a girl dance on the beach at sunset.",
    ) else buildList {
        val a = cast.firstOrNull() ?: "boy"; val b = cast.getOrElse(1) { "girl" }
        add("make the $b walk to the $a"); add("close up on the $a"); add("make the $a happy")
        add("make it night"); add("add a football"); add("the $b says \"This is fun!\""); add("make it 20 seconds"); add("make the video")
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { s ->
            Text(
                s, color = Studio.Text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 240.dp).clip(RoundedCornerShape(10.dp)).background(Studio.Bg2).border(1.dp, Studio.Stroke, RoundedCornerShape(10.dp))
                    .clickable(enabled = ui.busy == null) { onPick(s) }.padding(horizontal = 10.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
private fun AssetDrawer(vm: CartoonStudioViewModel) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AssetRow("Characters", CartoonLibrary.characters.map { it.info.id to it.info.name }) { vm.addAsset("character", it) }
        AssetRow("Objects", CartoonLibrary.objects.map { it.info.id to it.info.name }) { vm.addAsset("object", it) }
        AssetRow("Backgrounds", CartoonLibrary.environments.map { it.info.id to it.info.name }) { vm.addAsset("background", it) }
    }
}

@Composable
private fun ColumnScope.AssetRow(title: String, items: List<Pair<String, String>>, onPick: (String) -> Unit) {
    Text(title, color = Studio.Dim, fontSize = 11.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (id, name) ->
            Text(
                "+ $name", color = Studio.Text, fontSize = 12.sp,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Studio.Panel2).clickable { onPick(id) }.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}
