package com.polyform.studio.ui.home

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.polyform.studio.ads.BannerAd
import com.polyform.studio.core.scene.ProjectMeta
import com.polyform.studio.ui.components.GradientButton
import com.polyform.studio.ui.theme.StudioColors

private fun StartTemplate.icon(): ImageVector = when (this) {
    StartTemplate.CUBE -> Icons.Outlined.ViewInAr
    StartTemplate.BLANK -> Icons.Outlined.GridOn
    StartTemplate.SCULPT -> Icons.Outlined.Brush
    StartTemplate.CHARACTER -> Icons.Outlined.Accessibility
    StartTemplate.BIKE -> Icons.Outlined.TwoWheeler
    StartTemplate.HOUSE -> Icons.Outlined.Cottage
    StartTemplate.PRODUCT -> Icons.Outlined.Lightbulb
}

private val templateColors = listOf(StudioColors.Orange, StudioColors.Purple, StudioColors.Cyan, Color(0xFFFF5E7E), Color(0xFF7BD34F), Color(0xFFFFC53D), Color(0xFF4F8DF2))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpen: (String) -> Unit, onSettings: () -> Unit, onCartoon: (String, String) -> Unit = { id, _ -> onOpen(id) }, vm: HomeViewModel = viewModel()) {
    val projects by vm.projects.collectAsStateWithLifecycle()
    var newDialog by remember { mutableStateOf<StartTemplate?>(null) }
    var menuFor by remember { mutableStateOf<ProjectMeta?>(null) }
    var renameFor by remember { mutableStateOf<ProjectMeta?>(null) }
    var deleteFor by remember { mutableStateOf<ProjectMeta?>(null) }
    LaunchedEffect(Unit) { vm.refresh() }

    Scaffold(
        containerColor = StudioColors.Bg,
        bottomBar = { Box(Modifier.navigationBarsPadding()) { BannerAd() } },
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Polyform", style = MaterialTheme.typography.headlineLarge)
                        Text("3D Studio · works offline", style = MaterialTheme.typography.bodyMedium, color = StudioColors.TextDim)
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                CartoonCard { prompt -> vm.create(StartTemplate.BLANK, "Untitled cartoon ${projects.size + 1}") { id -> onCartoon(id, prompt) } }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { HeroCard { newDialog = StartTemplate.CUBE } }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text("Start from", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(StartTemplate.entries) { t ->
                            TemplateCard(t, templateColors[t.ordinal % templateColors.size]) { newDialog = t }
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Your projects", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (projects.isNotEmpty()) Text("${projects.size}", color = StudioColors.TextDim)
                }
            }
            if (projects.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyState() }
            items(projects, key = { it.id }) { p ->
                ProjectCard(p, vm, onClick = { onOpen(p.id) }, onMenu = { menuFor = p })
            }
        }
    }

    newDialog?.let { t ->
        var name by remember(t) { mutableStateOf(if (t == StartTemplate.CUBE || t == StartTemplate.BLANK) "Untitled ${projects.size + 1}" else t.title) }
        AlertDialog(
            onDismissRequest = { newDialog = null },
            containerColor = StudioColors.Surface,
            icon = { Icon(t.icon(), null, tint = StudioColors.Orange) },
            title = { Text("New project") },
            text = {
                Column {
                    Text("Template: ${t.title}", color = StudioColors.TextDim, modifier = Modifier.padding(bottom = 12.dp))
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") })
                }
            },
            confirmButton = { Button(onClick = { newDialog = null; vm.create(t, name.ifBlank { "Untitled" }) { onOpen(it) } }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { newDialog = null }) { Text("Cancel") } },
        )
    }

    menuFor?.let { p ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }, containerColor = StudioColors.Surface) {
            Column(Modifier.padding(bottom = 32.dp)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                SheetItem(Icons.Outlined.OpenInNew, "Open") { menuFor = null; onOpen(p.id) }
                SheetItem(Icons.Outlined.Edit, "Rename") { menuFor = null; renameFor = p }
                SheetItem(Icons.Outlined.ContentCopy, "Duplicate") { menuFor = null; vm.duplicate(p.id) }
                SheetItem(Icons.Outlined.Delete, "Delete", Color(0xFFFF6B6B)) { menuFor = null; deleteFor = p }
            }
        }
    }

    renameFor?.let { p ->
        var name by remember(p) { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { renameFor = null }, containerColor = StudioColors.Surface,
            title = { Text("Rename project") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = { Button(onClick = { vm.rename(p.id, name.ifBlank { p.name }); renameFor = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renameFor = null }) { Text("Cancel") } },
        )
    }

    deleteFor?.let { p ->
        AlertDialog(
            onDismissRequest = { deleteFor = null }, containerColor = StudioColors.Surface,
            title = { Text("Delete \"${p.name}\"?") },
            text = { Text("This removes the project and its meshes from this device. It can't be undone.") },
            confirmButton = { Button(onClick = { vm.delete(p.id); deleteFor = null }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE5484D))) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SheetItem(icon: ImageVector, label: String, tint: Color = StudioColors.Text, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint); Spacer(Modifier.width(16.dp)); Text(label, color = tint)
    }
}

private val CARTOON_EXAMPLES = listOf(
    "A farmer and a small boy are talking in a village. The farmer shows the boy a tomato. The boy smiles and asks how tomatoes grow.",
    "A girl and her grandma are in the park. The girl gives grandma a flower pot. Grandma laughs.",
    "The teacher says \"Today we learn about apples\" and the boy asks why apples are red.",
    "A robot and a boy dance on the beach at sunset.",
)

@Composable
private fun CartoonCard(onCreate: (String) -> Unit) {
    var prompt by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF3B1F78), Color(0xFF241A4A), Color(0xFF1A1D2B))))
            .border(1.dp, Color(0x557C5CFF), RoundedCornerShape(24.dp)).padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AutoAwesome, null, tint = Color(0xFFB9A6FF))
            Spacer(Modifier.width(8.dp))
            Text("AI Cartoon Studio", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Text("Describe a story. The AI picks the characters, objects and place, animates them, adds voices and makes an MP4. Works offline.",
            color = StudioColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
        OutlinedTextField(
            value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
            placeholder = { Text("A farmer shows a boy a tomato…") }, shape = RoundedCornerShape(16.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 10.dp)) {
            items(CARTOON_EXAMPLES) { ex ->
                Text(ex, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(50)).background(Color(0x337C5CFF)).clickable { prompt = ex }.padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        GradientButton("Create cartoon video", Icons.Outlined.Movie, { if (prompt.isNotBlank()) onCreate(prompt.trim()) })
    }
}

@Composable
private fun HeroCard(onNew: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2A1E4F), Color(0xFF1A1D2B), Color(0xFF3A2016))))
            .border(1.dp, StudioColors.Stroke, RoundedCornerShape(24.dp)).padding(20.dp),
    ) {
        Column {
            Text("Model. Sculpt. Animate.", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("A full 3D workspace in your pocket, with an offline AI assistant.", color = StudioColors.TextDim, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
            GradientButton("New project", Icons.Filled.Add, onNew)
        }
        Icon(Icons.Outlined.ViewInAr, null, tint = Color(0x33FFFFFF), modifier = Modifier.align(Alignment.TopEnd).size(64.dp))
    }
}

@Composable
private fun TemplateCard(t: StartTemplate, color: Color, onClick: () -> Unit) {
    Column(
        Modifier.width(140.dp).clip(RoundedCornerShape(18.dp)).background(StudioColors.Surface).border(1.dp, StudioColors.Stroke, RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(14.dp),
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(t.icon(), null, tint = color)
        }
        Spacer(Modifier.height(10.dp))
        Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(t.subtitle, style = MaterialTheme.typography.bodySmall, color = StudioColors.TextDim, maxLines = 2, minLines = 2)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(p: ProjectMeta, vm: HomeViewModel, onClick: () -> Unit, onMenu: () -> Unit) {
    val thumb = remember(p.id, p.updatedAt) { vm.thumb(p.id)?.asImageBitmap() }
    Column(
        Modifier.clip(RoundedCornerShape(18.dp)).background(StudioColors.Surface).border(1.dp, StudioColors.Stroke, RoundedCornerShape(18.dp))
            .combinedClickableCompat(onClick, onMenu),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(Brush.verticalGradient(listOf(Color(0xFF2B3350), Color(0xFF101219))))) {
            if (thumb != null) Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Outlined.ViewInAr, null, tint = Color(0x55FFFFFF), modifier = Modifier.align(Alignment.Center).size(40.dp))
        }
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(DateUtils.getRelativeTimeSpanString(p.updatedAt).toString() + " · ${p.objectCount} obj", style = MaterialTheme.typography.bodySmall, color = StudioColors.TextDim, maxLines = 1)
            }
            IconButton(onClick = onMenu) { Icon(Icons.Default.MoreVert, "Project options", tint = StudioColors.TextDim) }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLong: () -> Unit) =
    this.then(Modifier.combinedClickable(onClick = onClick, onLongClick = onLong))

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(StudioColors.Surface).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.AutoAwesome, null, tint = StudioColors.Purple, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(10.dp))
        Text("No projects yet", style = MaterialTheme.typography.titleMedium)
        Text("Pick a template above to start creating.", color = StudioColors.TextDim)
    }
}
