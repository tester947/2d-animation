package com.polyform.studio

import android.app.Application
import com.polyform.studio.core.project.ProjectRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class StudioApp : Application() {
    lateinit var repository: ProjectRepository
        private set

    /** Outlives screens so saves started while leaving the editor always finish. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        repository = ProjectRepository(this)
    }
}
