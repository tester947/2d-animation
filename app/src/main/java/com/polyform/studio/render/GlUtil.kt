package com.polyform.studio.render

import android.opengl.GLES30.*
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer

object GlUtil {
    fun program(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = glCreateShader(type)
            glShaderSource(s, src); glCompileShader(s)
            val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) { val log = glGetShaderInfoLog(s); Log.e("Polyform", "Shader error: $log"); error("Shader compile failed: $log") }
            return s
        }
        val p = glCreateProgram()
        glAttachShader(p, compile(GL_VERTEX_SHADER, vs)); glAttachShader(p, compile(GL_FRAGMENT_SHADER, fs))
        glLinkProgram(p)
        val ok = IntArray(1); glGetProgramiv(p, GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) error("Program link failed: ${glGetProgramInfoLog(p)}")
        return p
    }

    fun floatBuffer(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
    fun intBuffer(a: IntArray): IntBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().apply { put(a); position(0) }

    fun linear(c: Int, scale: Float = 1f): FloatArray = floatArrayOf(
        Math.pow(((c shr 16) and 0xFF) / 255.0, 2.2).toFloat() * scale,
        Math.pow(((c shr 8) and 0xFF) / 255.0, 2.2).toFloat() * scale,
        Math.pow((c and 0xFF) / 255.0, 2.2).toFloat() * scale,
    )

    fun srgb(c: Int): FloatArray = floatArrayOf(((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f)
}

/** GPU copy of a [com.polyform.studio.core.mesh.Mesh]. */
class GpuMesh {
    val vao = IntArray(1); private val vbo = IntArray(4)
    var indexCount = 0; var uploadedVersion = -1; var edgeTopology = -1; var edgeCount = 0
    var selIbo = 0; var selCount = 0; var selKey: IntArray? = null

    init {
        glGenVertexArrays(1, vao, 0); glGenBuffers(4, vbo, 0)
    }

    fun upload(m: com.polyform.studio.core.mesh.Mesh) {
        glBindVertexArray(vao[0])
        glBindBuffer(GL_ARRAY_BUFFER, vbo[0]); glBufferData(GL_ARRAY_BUFFER, m.positions.size * 4, GlUtil.floatBuffer(m.positions), GL_DYNAMIC_DRAW)
        glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        val n = if (m.normals.size == m.positions.size) m.normals else FloatArray(m.positions.size)
        glBindBuffer(GL_ARRAY_BUFFER, vbo[1]); glBufferData(GL_ARRAY_BUFFER, n.size * 4, GlUtil.floatBuffer(n), GL_DYNAMIC_DRAW)
        glEnableVertexAttribArray(1); glVertexAttribPointer(1, 3, GL_FLOAT, false, 0, 0)
        val uv = if (m.uvs.size == m.vertexCount * 2) m.uvs else FloatArray(m.vertexCount * 2)
        glBindBuffer(GL_ARRAY_BUFFER, vbo[2]); glBufferData(GL_ARRAY_BUFFER, uv.size * 4, GlUtil.floatBuffer(uv), GL_DYNAMIC_DRAW)
        glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, 0, 0)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, vbo[3]); glBufferData(GL_ELEMENT_ARRAY_BUFFER, m.indices.size * 4, GlUtil.intBuffer(m.indices), GL_DYNAMIC_DRAW)
        glBindVertexArray(0)
        indexCount = m.indices.size
        uploadedVersion = m.version
    }

    private val edgeIbo = IntArray(1)
    fun drawEdges(m: com.polyform.studio.core.mesh.Mesh) {
        if (edgeIbo[0] == 0) glGenBuffers(1, edgeIbo, 0)
        glBindVertexArray(vao[0])
        if (edgeTopology != m.topology || edgeCount == 0) {
            val seen = HashSet<Long>(m.indices.size)
            val out = ArrayList<Int>(m.indices.size * 2)
            for (t in 0 until m.triangleCount) for (k in 0 until 3) {
                val a = m.indices[t * 3 + k]; val b = m.indices[t * 3 + (k + 1) % 3]
                val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
                if (seen.add(key)) { out.add(a); out.add(b) }
            }
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, edgeIbo[0])
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, out.size * 4, GlUtil.intBuffer(out.toIntArray()), GL_DYNAMIC_DRAW)
            edgeCount = out.size; edgeTopology = m.topology
        } else glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, edgeIbo[0])
        glDrawElements(GL_LINES, edgeCount, GL_UNSIGNED_INT, 0)
        // Restore the triangle IBO binding stored in the VAO.
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, vbo[3])
        glBindVertexArray(0)
    }

    fun drawPoints(count: Int) { glBindVertexArray(vao[0]); glDrawArrays(GL_POINTS, 0, count); glBindVertexArray(0) }

    fun drawSelectedPoints(sel: IntArray) {
        if (sel.isEmpty()) return
        if (selIbo == 0) { val b = IntArray(1); glGenBuffers(1, b, 0); selIbo = b[0] }
        glBindVertexArray(vao[0])
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, selIbo)
        if (selKey !== sel) { glBufferData(GL_ELEMENT_ARRAY_BUFFER, sel.size * 4, GlUtil.intBuffer(sel), GL_DYNAMIC_DRAW); selKey = sel; selCount = sel.size }
        glDrawElements(GL_POINTS, selCount, GL_UNSIGNED_INT, 0)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, vbo[3])
        glBindVertexArray(0)
    }

    fun draw() { glBindVertexArray(vao[0]); glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0); glBindVertexArray(0) }

    fun release() {
        glDeleteBuffers(4, vbo, 0); glDeleteVertexArrays(1, vao, 0)
        if (edgeIbo[0] != 0) glDeleteBuffers(1, edgeIbo, 0)
        if (selIbo != 0) glDeleteBuffers(1, intArrayOf(selIbo), 0)
    }
}
