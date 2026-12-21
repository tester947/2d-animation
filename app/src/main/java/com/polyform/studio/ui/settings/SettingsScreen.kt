package com.polyform.studio.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.polyform.studio.BuildConfig
import com.polyform.studio.ads.AdsManager
import com.polyform.studio.ui.theme.StudioColors

private val LICENSES = listOf(
    "AndroidX / Jetpack Compose" to "Apache License 2.0",
    "Kotlin & kotlinx libraries" to "Apache License 2.0",
    "Google Mobile Ads SDK & UMP" to "Google APIs Terms of Service",
    "glTF 2.0 specification (Khronos)" to "Royalty-free open standard",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Scaffold(
        containerColor = StudioColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = StudioColors.Bg),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Group("Privacy") {
                Item(Icons.Outlined.Shield, "Ad privacy choices", "Change how ads are personalised") {
                    (context as? Activity)?.let { AdsManager.showPrivacyOptions(it) }
                }
                if (BuildConfig.PRIVACY_POLICY_URL.isNotBlank()) Item(Icons.Outlined.Policy, "Privacy policy", null) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.PRIVACY_POLICY_URL)))
                }
                Item(Icons.Outlined.CloudOff, "Offline by design", "Projects, sculpting, rendering and the AI assistant run on your device. Internet is used only for ads.", null)
            }
            Group("Controls") {
                Item(Icons.Outlined.TouchApp, "One finger", "Orbit the view. With Move/Rotate/Scale active, drag on the selected object to transform it.", null)
                Item(Icons.Outlined.ZoomIn, "Two fingers", "Pinch to zoom, drag to pan.", null)
                Item(Icons.Outlined.AdsClick, "Tap / double-tap", "Tap selects (tap again to pick a part of a model). Double-tap focuses the view.", null)
            }
            Group("Open-source licenses") { LICENSES.forEach { (n, l) -> Item(Icons.Outlined.Gavel, n, l, null) } }
            Group("About") {
                Item(Icons.Outlined.Info, "Polyform 3D Studio", "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", null)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = StudioColors.TextDim, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp, start = 4.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(StudioColors.Surface), content = content)
}

@Composable
private fun Item(icon: ImageVector, title: String, subtitle: String?, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = StudioColors.Orange)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = StudioColors.TextDim)
        }
    }
}
