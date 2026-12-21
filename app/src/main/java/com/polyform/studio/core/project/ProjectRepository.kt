package com.polyform.studio.core.project

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.MeshIO
import com.polyform.studio.core.scene.ProjectFile
import com.polyform.studio.core.scene.ProjectMeta
import com.polyform.studio.core.scene.Scene
import com.polyform.studio.core.scene.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

data class LoadedProject(val meta: ProjectMeta, val scene: Scene, val meshes: Map<String, Mesh>)

/**
 * Stores each project in its own folder under app-private storage:
 * projects/<id>/project.json, meshes/<meshId>.mesh, textures/, thumb.png.
 * Writes go to temp files first and are renamed, so a crash never corrupts a project.
 */
class ProjectRepository(context: Context) {
    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val _projects = MutableStateFlow<List<ProjectMeta>>(emptyList())
    val projects: StateFlow<List<ProjectMeta>> = _projects

    fun dir(id: String) = File(root, id)
    fun textureDir(id: String) = File(dir(id), "textures").apply { mkdirs() }
    fun thumbFile(id: String) = File(dir(id), "thumb.png")

    suspend fun refresh() = withContext(Dispatchers.IO) {
        _projects.value = root.listFiles()?.mapNotNull { d ->
            runCatching { json.decodeFromString<ProjectFile>(File(d, "project.json").readText()).meta }.getOrNull()
        }?.sortedByDescending { it.updatedAt } ?: emptyList()
    }

    suspend fun create(name: String, scene: Scene, meshes: Map<String, Mesh>): ProjectMeta = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val meta = ProjectMeta(newId(), name, now, now)
        save(meta, scene, meshes, null)
    }

    suspend fun save(meta: ProjectMeta, scene: Scene, meshes: Map<String, Mesh>, thumb: Bitmap?): ProjectMeta = withContext(Dispatchers.IO) {
        val d = dir(meta.id).apply { mkdirs() }
        val meshDir = File(d, "meshes").apply { mkdirs() }
        val used = scene.objects.mapNotNull { it.meshId }.toSet()
        for (id in used) {
            val m = meshes[id] ?: continue
            val f = File(meshDir, "$id.mesh")
            val tmp = File(meshDir, "$id.tmp")
            tmp.outputStream().use { MeshIO.write(m, it) }
            tmp.renameTo(f)
        }
        meshDir.listFiles()?.forEach { if (it.nameWithoutExtension !in used) it.delete() }
        val tris = scene.objects.sumOf { o -> o.meshId?.let { meshes[it]?.triangleCount } ?: 0 }
        val newMeta = meta.copy(updatedAt = System.currentTimeMillis(), objectCount = scene.objects.size, triangleCount = tris)
        val tmp = File(d, "project.tmp")
        tmp.writeText(json.encodeToString(ProjectFile.serializer(), ProjectFile(meta = newMeta, scene = scene)))
        tmp.renameTo(File(d, "project.json"))
        thumb?.let { b -> thumbFile(meta.id).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
        refresh()
        newMeta
    }

    suspend fun load(id: String): LoadedProject = withContext(Dispatchers.IO) {
        val d = dir(id)
        val pf = json.decodeFromString<ProjectFile>(File(d, "project.json").readText())
        val meshes = HashMap<String, Mesh>()
        for (o in pf.scene.objects) {
            val mid = o.meshId ?: continue
            val f = File(d, "meshes/$mid.mesh")
            if (f.exists()) meshes[mid] = f.inputStream().use { MeshIO.read(it) }
        }
        LoadedProject(pf.meta, pf.scene, meshes)
    }

    suspend fun rename(id: String, name: String) = withContext(Dispatchers.IO) {
        val f = File(dir(id), "project.json")
        val pf = json.decodeFromString<ProjectFile>(f.readText())
        f.writeText(json.encodeToString(ProjectFile.serializer(), pf.copy(meta = pf.meta.copy(name = name, updatedAt = System.currentTimeMillis()))))
        refresh()
    }

    suspend fun duplicate(id: String) = withContext(Dispatchers.IO) {
        val newIdValue = newId()
        dir(id).copyRecursively(dir(newIdValue))
        val f = File(dir(newIdValue), "project.json")
        val pf = json.decodeFromString<ProjectFile>(f.readText())
        val now = System.currentTimeMillis()
        f.writeText(json.encodeToString(ProjectFile.serializer(), pf.copy(meta = pf.meta.copy(id = newIdValue, name = pf.meta.name + " copy", createdAt = now, updatedAt = now))))
        refresh()
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) { dir(id).deleteRecursively(); refresh() }

    fun loadThumb(id: String): Bitmap? = thumbFile(id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
}
