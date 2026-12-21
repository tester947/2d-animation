package com.polyform.studio.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polyform.studio.ui.theme.StudioColors
import java.util.Locale

@Composable
fun GlassSurface(modifier: Modifier = Modifier, shape: RoundedCornerShape = RoundedCornerShape(18.dp), content: @Composable () -> Unit) {
    Box(modifier.clip(shape).background(StudioColors.Glass).border(1.dp, StudioColors.Stroke, shape)) { content() }
}

@Composable
fun ToolButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 46.dp, tint: Color? = null) {
    val bg by animateColorAsState(if (active) StudioColors.Orange else Color.Transparent, label = "toolbg")
    val fg = if (active) Color(0xFF1A0E05) else tint ?: StudioColors.Text
    Box(
        modifier.size(size).clip(RoundedCornerShape(14.dp)).background(bg).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(22.dp)) }
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = StudioColors.Orange) {
    val bg by animateColorAsState(if (selected) color else StudioColors.Surface3, label = "pill")
    Box(
        modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (selected) Color(0xFF14090A) else StudioColors.Text, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = StudioColors.TextDim, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Slider with label + value; [onChange] fires live, [onDone] once when the finger lifts (for undo). */
@Composable
fun LabeledSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit,
    modifier: Modifier = Modifier, format: (Float) -> String = { String.format(Locale.US, "%.2f", it) }, onDone: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(format(value), style = MaterialTheme.typography.labelLarge, color = StudioColors.Orange)
        }
        Slider(
            value = value.coerceIn(range), onValueChange = onChange, onValueChangeFinished = onDone, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = StudioColors.Orange, activeTrackColor = StudioColors.Orange, inactiveTrackColor = StudioColors.Surface3),
            modifier = Modifier.height(32.dp),
        )
    }
}

val SWATCHES = listOf(
    0xFFF5F5F5, 0xFFB8BCC8, 0xFF6B7080, 0xFF1C1C1E, 0xFFE53935, 0xFFFF7043, 0xFFFB8C00, 0xFFFFC53D, 0xFFFDD835, 0xFFC0CA33,
    0xFF43A047, 0xFF009688, 0xFF00BCD4, 0xFF1E88E5, 0xFF3949AB, 0xFF7C5CFF, 0xFF8E24AA, 0xFFF06292, 0xFF795548, 0xFFE8D8B8,
).map { it.toInt() }

@Composable
fun ColorRow(selected: Int, onPick: (Int) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(SWATCHES) { c ->
            val sel = (c and 0xFFFFFF) == (selected and 0xFFFFFF)
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(Color(c)).border(if (sel) 3.dp else 1.dp, if (sel) StudioColors.Orange else StudioColors.Stroke, CircleShape).clickable { onPick(c) },
                contentAlignment = Alignment.Center,
            ) { if (sel) Icon(Icons.Default.Check, null, tint = if (Color(c).luminance() > 0.5f) Color.Black else Color.White, modifier = Modifier.size(16.dp)) }
        }
        item {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))).clickable { custom = !custom },
            )
        }
    }
    if (custom) HsvPicker(selected, onPick)
}

private fun Color.luminance() = 0.299f * red + 0.587f * green + 0.114f * blue

@Composable
fun HsvPicker(color: Int, onPick: (Int) -> Unit) {
    val hsv = remember(color) { FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) } }
    var h by remember(color) { mutableFloatStateOf(hsv[0]) }
    var s by remember(color) { mutableFloatStateOf(hsv[1]) }
    var v by remember(color) { mutableFloatStateOf(hsv[2]) }
    fun emit() = onPick(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
    Column(Modifier.padding(top = 4.dp)) {
        LabeledSlider("Hue", h, 0f..360f, { h = it; emit() }, format = { "${it.toInt()}°" })
        LabeledSlider("Saturation", s, 0f..1f, { s = it; emit() }, format = { "${(it * 100).toInt()}%" })
        LabeledSlider("Brightness", v, 0f..1f, { v = it; emit() }, format = { "${(it * 100).toInt()}%" })
    }
}

/** Compact numeric field that commits on Done / focus loss. */
@Composable
fun NumberField(value: Float, onCommit: (Float) -> Unit, modifier: Modifier = Modifier, accent: Color = StudioColors.TextDim, label: String = "") {
    var text by remember(value) { mutableStateOf(String.format(Locale.US, "%.2f", value)) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun commit() { text.replace(',', '.').toFloatOrNull()?.let { if (it != value) onCommit(it) } }
    Row(
        modifier.clip(RoundedCornerShape(10.dp)).background(StudioColors.Surface3).border(1.dp, if (focused) StudioColors.Orange else Color.Transparent, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label.isNotEmpty()) Text(label, color = accent, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(end = 6.dp))
        BasicTextField(
            value = text, onValueChange = { text = it }, singleLine = true,
            textStyle = TextStyle(color = StudioColors.Text, fontSize = 14.sp, textAlign = TextAlign.End),
            cursorBrush = SolidColor(StudioColors.Orange),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
            modifier = Modifier.weight(1f).onFocusChanged { if (focused && !it.isFocused) commit(); focused = it.isFocused },
        )
    }
}

@Composable
fun Vec3Row(label: String, x: Float, y: Float, z: Float, onCommit: (Int, Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = StudioColors.TextDim, modifier = Modifier.padding(bottom = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NumberField(x, { onCommit(0, it) }, Modifier.weight(1f), StudioColors.AxisX, "X")
            NumberField(y, { onCommit(1, it) }, Modifier.weight(1f), StudioColors.AxisY, "Y")
            NumberField(z, { onCommit(2, it) }, Modifier.weight(1f), StudioColors.AxisZ, "Z")
        }
    }
}

@Composable
fun ActionTile(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = StudioColors.Text) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(StudioColors.Surface2).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable
fun GradientButton(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(16.dp)).background(StudioColors.Accent).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = Color.White, style = MaterialTheme.typography.titleSmall)
    }
}
