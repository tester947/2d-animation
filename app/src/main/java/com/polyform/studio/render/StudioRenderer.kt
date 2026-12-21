package com.polyform.studio.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import com.polyform.studio.core.math.Mat4
import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

class CaptureRequest(
    val width: Int,
    val height: Int,
    val includeHelpers: Boolean,
    val sceneCamera: Pair<FloatArray, Float>?,
    val transparent: Boolean,
    val callback: (Bitmap?) -> Unit,
    val supersample: Boolean = true,
)

class StudioRenderer(
    private val camera: OrbitCamera,
    private val snapshot: () -> RenderSnapshot,
) : GLSurfaceView.Renderer {

    private var meshProg = 0; private var gridProg = 0; private var bgProg = 0; private var lineProg = 0
    private val locs = HashMap<Int, HashMap<String, Int>>()
    private val gpu = IdentityHashMap<Mesh, GpuMesh>()
    private val textures = HashMap<String, Pair<Long, Int>>()
    private val gridVao = IntArray(1); private val gridVbo = IntArray(1)
    private val ringVao = IntArray(1); private val ringVbo = IntArray(1)
    private val captures = ConcurrentLinkedQueue<CaptureRequest>()
    @Volatile var maxRenderSize = 4096; private set
    @Volatile var fps = 0f; private set
    private var frameCount = 0; private var fpsTime = 0L

    fun requestCapture(r: CaptureRequest) { captures.add(r) }

    private fun loc(p: Int, name: String) = locs.getOrPut(p) { HashMap() }.getOrPut(name) { glGetUniformLocation(p, name) }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Context was (re)created: every GL object from before is gone.
        gpu.clear(); textures.clear(); locs.clear()
        meshProg = GlUtil.program(Shaders.MESH_VS, Shaders.MESH_FS)
        gridProg = GlUtil.program(Shaders.GRID_VS, Shaders.GRID_FS)
        bgProg = GlUtil.program(Shaders.BG_VS, Shaders.BG_FS)
        lineProg = GlUtil.program(Shaders.LINE_VS, Shaders.LINE_FS)
        val s = 400f
        val grid = floatArrayOf(-s, 0f, -s, s, 0f, -s, s, 0f, s, -s, 0f, -s, s, 0f, s, -s, 0f, s)
        glGenVertexArrays(1, gridVao, 0); glGenBuffers(1, gridVbo, 0)
        glBindVertexArray(gridVao[0]); glBindBuffer(GL_ARRAY_BUFFER, gridVbo[0])
        glBufferData(GL_ARRAY_BUFFER, grid.size * 4, GlUtil.floatBuffer(grid), GL_STATIC_DRAW)
        glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        val ring = FloatArray(64 * 3) { i -> val k = i / 3; val a = k / 64.0 * Math.PI * 2; when (i % 3) { 0 -> cos(a).toFloat(); 1 -> 0f; else -> sin(a).toFloat() } }
        glGenVertexArrays(1, ringVao, 0); glGenBuffers(1, ringVbo, 0)
        glBindVertexArray(ringVao[0]); glBindBuffer(GL_ARRAY_BUFFER, ringVbo[0])
        glBufferData(GL_ARRAY_BUFFER, ring.size * 4, GlUtil.floatBuffer(ring), GL_STATIC_DRAW)
        glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        glBindVertexArray(0)
        val mx = IntArray(1); glGetIntegerv(GL_MAX_RENDERBUFFER_SIZE, mx, 0); maxRenderSize = mx[0].coerceAtMost(8192)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        camera.width = width; camera.height = height
        glViewport(0, 0, width, height)
    }

    /** What the last drawn frame showed; lets the view detect a missed redraw. */
    @Volatile var drawnSnapshot: RenderSnapshot? = null; private set
    @Volatile var drawnCameraKey: Long = 0; private set

    override fun onDrawFrame(gl: GL10?) {
        val snap = snapshot()
        drawnSnapshot = snap; drawnCameraKey = camera.stateKey()
        while (true) { val c = captures.poll() ?: break; capture(snap, c) }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, camera.width, camera.height)
        val aspect = camera.width / camera.height.toFloat().coerceAtLeast(1f)
        drawScene(snap, camera.viewProj(aspect), camera.eye(), includeHelpers = true, transparent = false, overlays = true)
        frameCount++
        val now = System.nanoTime()
        if (now - fpsTime > 1_000_000_000L) { fps = frameCount * 1e9f / (now - fpsTime); frameCount = 0; fpsTime = now }
        cleanup(snap)
    }

    private fun cleanup(snap: RenderSnapshot) {
        if (gpu.size <= snap.items.size + 8) return
        val live = java.util.Collections.newSetFromMap(IdentityHashMap<Mesh, Boolean>())
        snap.items.forEach { live.add(it.mesh) }; snap.edit?.let { live.add(it.mesh) }
        val it = gpu.entries.iterator()
        while (it.hasNext()) { val e = it.next(); if (e.key !in live) { e.value.release(); it.remove() } }
    }

    private fun gpuFor(m: Mesh): GpuMesh {
        val g = gpu.getOrPut(m) { GpuMesh() }
        if (g.uploadedVersion != m.version) g.upload(m)
        return g
    }

    private fun texture(path: String): Int {
        val f = File(path)
        if (!f.exists()) return 0
        val cached = textures[path]
        if (cached != null && cached.first == f.lastModified()) return cached.second
        cached?.let { glDeleteTextures(1, intArrayOf(it.second), 0) }
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        var bmp = BitmapFactory.decodeFile(path, opts) ?: return 0
        if (bmp.width > 2048 || bmp.height > 2048) {
            val s = 2048f / maxOf(bmp.width, bmp.height)
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true)
        }
        val t = IntArray(1); glGenTextures(1, t, 0)
        glBindTexture(GL_TEXTURE_2D, t[0])
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bmp, 0)
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        bmp.recycle()
        textures[path] = f.lastModified() to t[0]
        return t[0]
    }

    private fun drawScene(snap: RenderSnapshot, vp: FloatArray, eye: Vec3, includeHelpers: Boolean, transparent: Boolean, overlays: Boolean) {
        val env = snap.env
        glClearColor(0f, 0f, 0f, if (transparent) 0f else 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glDisable(GL_CULL_FACE)
        if (!transparent) {
            glDisable(GL_DEPTH_TEST)
            glUseProgram(bgProg)
            glUniform3fv(loc(bgProg, "uTop"), 1, GlUtil.srgb(env.skyTop), 0)
            glUniform3fv(loc(bgProg, "uBottom"), 1, GlUtil.srgb(env.skyBottom), 0)
            glDrawArrays(GL_TRIANGLES, 0, 3)
        }
        glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LEQUAL); glDepthMask(true)

        glUseProgram(meshProg)
        val p = meshProg
        glUniformMatrix4fv(loc(p, "uViewProj"), 1, false, vp, 0)
        glUniform3f(loc(p, "uCam"), eye.x, eye.y, eye.z)
        val az = Math.toRadians(env.sunAzimuth.toDouble()); val el = Math.toRadians(env.sunElevation.toDouble())
        glUniform3f(loc(p, "uSunDir"), (cos(el) * sin(az)).toFloat(), sin(el).toFloat(), (cos(el) * cos(az)).toFloat())
        glUniform3fv(loc(p, "uSunColor"), 1, GlUtil.linear(env.sunColor, env.sunIntensity), 0)
        glUniform1f(loc(p, "uAmbient"), env.ambient)
        glUniform3fv(loc(p, "uSkyTop"), 1, GlUtil.linear(env.skyTop), 0)
        glUniform3fv(loc(p, "uSkyBottom"), 1, GlUtil.linear(env.skyBottom), 0)
        glUniform1f(loc(p, "uExposure"), env.exposure)
        val lights = snap.lights.take(4)
        glUniform1i(loc(p, "uLightCount"), lights.size)
        if (lights.isNotEmpty()) {
            val pos = FloatArray(16); val col = FloatArray(16); val dir = FloatArray(16)
            lights.forEachIndexed { i, l ->
                pos[i * 4] = l.position.x; pos[i * 4 + 1] = l.position.y; pos[i * 4 + 2] = l.position.z; pos[i * 4 + 3] = if (l.spot) 1f else 0f
                val c = GlUtil.linear(l.color, l.intensity); col[i * 4] = c[0]; col[i * 4 + 1] = c[1]; col[i * 4 + 2] = c[2]; col[i * 4 + 3] = l.range
                val d = l.direction.normalized(); dir[i * 4] = d.x; dir[i * 4 + 1] = d.y; dir[i * 4 + 2] = d.z
                dir[i * 4 + 3] = cos(Math.toRadians(l.spotAngle.toDouble())).toFloat()
            }
            glUniform4fv(loc(p, "uLightPos"), 4, pos, 0)
            glUniform4fv(loc(p, "uLightColor"), 4, col, 0)
            glUniform4fv(loc(p, "uLightDir"), 4, dir, 0)
        }
        glUniform1i(loc(p, "uTex"), 0)

        for (item in snap.items) {
            if (!includeHelpers && !item.exportable) continue
            drawItem(item, p, eye, outline = false, overlays = overlays)
        }
        // Selection outline: inflated back faces in accent colour.
        if (overlays) for (item in snap.items) if (item.selected && !item.unlit) {
            glEnable(GL_CULL_FACE); glCullFace(GL_FRONT)
            drawItem(item, p, eye, outline = true, overlays = true)
            glDisable(GL_CULL_FACE)
        }

        if (env.showGrid && overlays) {
            glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
            glUseProgram(gridProg)
            glUniformMatrix4fv(loc(gridProg, "uViewProj"), 1, false, vp, 0)
            glUniform3f(loc(gridProg, "uCam"), eye.x, eye.y, eye.z)
            glBindVertexArray(gridVao[0]); glDrawArrays(GL_TRIANGLES, 0, 6); glBindVertexArray(0)
            glDepthMask(true); glDisable(GL_BLEND)
        }

        if (overlays) {
            snap.edit?.let { e -> drawEdit(e, vp) }
            snap.cursor?.let { c -> drawCursor(c, vp) }
        }
    }

    private fun drawItem(item: RenderItem, p: Int, eye: Vec3, outline: Boolean, overlays: Boolean) {
        val g = gpuFor(item.mesh)
        glUniformMatrix4fv(loc(p, "uModel"), 1, false, item.model, 0)
        glUniformMatrix3fv(loc(p, "uNormalMat"), 1, false, Mat4.normalMatrix(item.model), 0)
        if (outline) {
            val center = Vec3(item.model[12], item.model[13], item.model[14])
            val dist = (center - eye).length()
            glUniform1f(loc(p, "uOutline"), dist * 0.0028f)
            glUniform4f(loc(p, "uColor"), 1f, 0.55f, 0.12f, 1f)
            glUniform1i(loc(p, "uUnlit"), 1); glUniform1i(loc(p, "uHasTex"), 0)
            g.draw()
            glUniform1f(loc(p, "uOutline"), 0f)
            return
        }
        glUniform1f(loc(p, "uOutline"), 0f)
        val c = item.color
        glUniform4f(loc(p, "uColor"), ((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f, 1f)
        glUniform1f(loc(p, "uMetal"), item.metallic); glUniform1f(loc(p, "uRough"), item.roughness)
        glUniform1f(loc(p, "uEmission"), item.emission)
        glUniform1i(loc(p, "uFlat"), if (item.smooth) 0 else 1)
        glUniform1i(loc(p, "uUnlit"), if (item.unlit) 1 else 0)
        glUniform1f(loc(p, "uSelected"), if (item.selected && overlays) 1f else 0f)
        glUniform1f(loc(p, "uUvScale"), item.uvScale)
        val tex = item.texturePath?.let { texture(it) } ?: 0
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex)
        glUniform1i(loc(p, "uHasTex"), if (tex != 0) 1 else 0)
        g.draw()
    }

    private fun drawEdit(e: EditOverlay, vp: FloatArray) {
        val g = gpuFor(e.mesh)
        val mvp = Mat4.mul(vp, e.model)
        glUseProgram(lineProg)
        glUniformMatrix4fv(loc(lineProg, "uMvp"), 1, false, mvp, 0)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glEnable(GL_POLYGON_OFFSET_FILL)
        glDepthFunc(GL_LEQUAL)
        glUniform1i(loc(lineProg, "uRound"), 0)
        glUniform4f(loc(lineProg, "uColor"), 0.05f, 0.05f, 0.08f, 0.75f)
        g.drawEdges(e.mesh)
        glUniform1i(loc(lineProg, "uRound"), 1)
        if (e.mesh.vertexCount <= 60000) {
            glUniform1f(loc(lineProg, "uPointSize"), 7f)
            glUniform4f(loc(lineProg, "uColor"), 0.08f, 0.08f, 0.1f, 0.9f)
            g.drawPoints(e.mesh.vertexCount)
        }
        glDisable(GL_DEPTH_TEST)
        glUniform1f(loc(lineProg, "uPointSize"), 13f)
        glUniform4f(loc(lineProg, "uColor"), 1f, 0.6f, 0.15f, 1f)
        g.drawSelectedPoints(e.selected)
        glEnable(GL_DEPTH_TEST)
        glDisable(GL_POLYGON_OFFSET_FILL); glDisable(GL_BLEND)
    }

    private fun drawCursor(c: BrushCursor, vp: FloatArray) {
        val n = c.normal.normalized()
        val ref = if (kotlin.math.abs(n.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
        val t = (ref cross n).normalized(); val b = n cross t
        val m = floatArrayOf(t.x * c.radius, t.y * c.radius, t.z * c.radius, 0f, n.x, n.y, n.z, 0f, b.x * c.radius, b.y * c.radius, b.z * c.radius, 0f,
            c.center.x + n.x * 0.002f, c.center.y + n.y * 0.002f, c.center.z + n.z * 0.002f, 1f)
        glUseProgram(lineProg)
        glUniformMatrix4fv(loc(lineProg, "uMvp"), 1, false, Mat4.mul(vp, m), 0)
        glUniform1i(loc(lineProg, "uRound"), 0)
        glUniform4f(loc(lineProg, "uColor"), 1f, 1f, 1f, 0.9f)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDisable(GL_DEPTH_TEST)
        glLineWidth(2f)
        glBindVertexArray(ringVao[0]); glDrawArrays(GL_LINE_LOOP, 0, 64); glBindVertexArray(0)
        glEnable(GL_DEPTH_TEST); glDisable(GL_BLEND)
    }

    /** Off-screen render with 2x supersampling where the GPU allows it. */
    private fun capture(snap: RenderSnapshot, r: CaptureRequest) {
        val ss = if (r.supersample && r.width * 2 <= maxRenderSize && r.height * 2 <= maxRenderSize) 2 else 1
        val w = (r.width * ss).coerceAtMost(maxRenderSize); val h = (r.height * ss).coerceAtMost(maxRenderSize)
        val fbo = IntArray(1); val rb = IntArray(2)
        glGenFramebuffers(1, fbo, 0); glGenRenderbuffers(2, rb, 0)
        glBindRenderbuffer(GL_RENDERBUFFER, rb[0]); glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, w, h)
        glBindRenderbuffer(GL_RENDERBUFFER, rb[1]); glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo[0])
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, rb[0])
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, rb[1])
        var result: Bitmap? = null
        try {
            if (glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
                glViewport(0, 0, w, h)
                val aspect = w / h.toFloat()
                val (vp, eye) = r.sceneCamera?.let { (world, fov) ->
                    Mat4.mul(Mat4.perspective(fov, aspect, 0.05f, 500f), Mat4.invert(world)) to Vec3(world[12], world[13], world[14])
                } ?: (camera.viewProj(aspect) to camera.eye())
                drawScene(snap, vp, eye, r.includeHelpers, r.transparent, overlays = r.includeHelpers)
                val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, buf)
                val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                buf.position(0); raw.copyPixelsFromBuffer(buf)
                val flip = android.graphics.Matrix().apply { preScale(1f, -1f) }
                val flipped = Bitmap.createBitmap(raw, 0, 0, w, h, flip, false)
                raw.recycle()
                result = if (ss > 1) Bitmap.createScaledBitmap(flipped, r.width, r.height, true).also { flipped.recycle() } else flipped
            }
            else android.util.Log.e("Polyform", "Capture framebuffer incomplete ${w}x$h: ${glCheckFramebufferStatus(GL_FRAMEBUFFER)}")
        } catch (t: Throwable) {
            android.util.Log.e("Polyform", "Capture failed ${w}x$h", t)
            result = null
        } finally {
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            glDeleteRenderbuffers(2, rb, 0); glDeleteFramebuffers(1, fbo, 0)
        }
        r.callback(result)
    }
}
