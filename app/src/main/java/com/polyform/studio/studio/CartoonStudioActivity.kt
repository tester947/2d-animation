package com.polyform.studio.studio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import com.polyform.studio.R
import com.polyform.studio.ui.theme.StudioTheme
import org.godotengine.godot.Godot
import org.godotengine.godot.GodotFragment
import org.godotengine.godot.GodotHost
import org.godotengine.godot.plugin.GodotPlugin

/**
 * AI Cartoon Studio: Compose UI (chat, timeline, assets) around an embedded Godot 4 stage.
 * Runs in its own process (":studio") because the Godot engine can start only once per process.
 */
class CartoonStudioActivity : FragmentActivity(), GodotHost {
    private val vm: CartoonStudioViewModel by viewModels()
    private var bridge: StudioBridge? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        vm.open(intent.getStringExtra(EXTRA_PROJECT), intent.getStringExtra(EXTRA_PROMPT))
        setContent {
            StudioTheme {
                CartoonStudioScreen(vm = vm, onBack = { finish() }, attachStage = ::attachStage)
            }
        }
    }

    /** Puts the Godot fragment into the stage container once Compose has created it. */
    private fun attachStage() {
        if (supportFragmentManager.findFragmentById(R.id.godot_stage) != null) return
        if (findViewById<android.view.View>(R.id.godot_stage) == null) return
        supportFragmentManager.beginTransaction()
            .replace(R.id.godot_stage, GodotFragment())
            .commitNowAllowingStateLoss()
    }

    override fun getActivity(): android.app.Activity = this

    override fun getGodot(): Godot = Godot.getInstance(applicationContext)

    override fun getHostPlugins(engine: Godot): Set<GodotPlugin> {
        val b = bridge ?: StudioBridge(engine, vm).also { bridge = it; vm.bridge = it }
        return setOf(b)
    }

    override fun getCommandLine(): List<String> = listOf("--disable_godot_splash")

    override fun onGodotForceQuit(instance: Godot) {
        runOnUiThread { finish() }
    }

    override fun onDestroy() {
        val finishing = isFinishing
        super.onDestroy()
        // The engine cannot restart inside the same process, so end the studio process.
        if (finishing) Process.killProcess(Process.myPid())
    }

    companion object {
        private const val EXTRA_PROJECT = "project"
        private const val EXTRA_PROMPT = "prompt"

        fun intent(context: Context, projectId: String?, prompt: String? = null) =
            Intent(context, CartoonStudioActivity::class.java)
                .putExtra(EXTRA_PROJECT, projectId)
                .putExtra(EXTRA_PROMPT, prompt)
    }
}
