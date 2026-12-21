package com.polyform.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.polyform.studio.ads.AdsManager
import com.polyform.studio.ui.editor.EditorScreen
import com.polyform.studio.ui.home.HomeScreen
import com.polyform.studio.ui.settings.SettingsScreen
import com.polyform.studio.ui.theme.StudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        AdsManager.start(this)
        setContent {
            StudioTheme {
                val nav = rememberNavController()
                NavHost(navController = nav, startDestination = "home") {
                    composable("home") {
                        HomeScreen(
                            onOpen = { id -> nav.navigate("editor/$id") },
                            onCartoon = { id, prompt -> startActivity(com.polyform.studio.studio.CartoonStudioActivity.intent(this@MainActivity, id, prompt)) },
                            onSettings = { nav.navigate("settings") },
                        )
                    }
                    composable(
                        "editor/{id}?prompt={prompt}",
                        arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("prompt") { type = NavType.StringType; nullable = true; defaultValue = null }),
                    ) { entry ->
                        EditorScreen(projectId = entry.arguments?.getString("id")!!, initialPrompt = entry.arguments?.getString("prompt"), onBack = { nav.popBackStack() })
                    }
                    composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }) }
                }
            }
        }
    }
}
