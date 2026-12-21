package com.polyform.studio.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object StudioColors {
    val Bg = Color(0xFF0E1016)
    val Surface = Color(0xFF161922)
    val Surface2 = Color(0xFF1E2230)
    val Surface3 = Color(0xFF282D3D)
    val Stroke = Color(0x22FFFFFF)
    val Orange = Color(0xFFFF8A3D)
    val Purple = Color(0xFF7C5CFF)
    val Cyan = Color(0xFF3DD6FF)
    val Text = Color(0xFFEDEFF5)
    val TextDim = Color(0xFF9AA0B4)
    val AxisX = Color(0xFFF2545B)
    val AxisY = Color(0xFF7BD34F)
    val AxisZ = Color(0xFF4F8DF2)
    val Accent = Brush.linearGradient(listOf(Orange, Color(0xFFFF5E7E), Purple))
    val Glass = Color(0xE6161922)
}

private val scheme = darkColorScheme(
    primary = StudioColors.Orange,
    onPrimary = Color(0xFF1A0E05),
    secondary = StudioColors.Purple,
    onSecondary = Color.White,
    tertiary = StudioColors.Cyan,
    background = StudioColors.Bg,
    onBackground = StudioColors.Text,
    surface = StudioColors.Surface,
    onSurface = StudioColors.Text,
    surfaceVariant = StudioColors.Surface2,
    onSurfaceVariant = StudioColors.TextDim,
    surfaceContainer = StudioColors.Surface,
    surfaceContainerHigh = StudioColors.Surface2,
    surfaceContainerHighest = StudioColors.Surface3,
    outline = Color(0xFF3A4054),
    outlineVariant = Color(0xFF2A2F40),
)

private val typography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

private val shapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun StudioTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes, content = content)
