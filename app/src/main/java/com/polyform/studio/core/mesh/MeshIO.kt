package com.polyform.studio.core.mesh

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Compact binary mesh format used inside project folders (*.mesh). */
object MeshIO {
    private const val MAGIC = 0x504D5348 // "PMSH"

    fun write(mesh: Mesh, out: OutputStream) {
        val d = DataOutputStream(out.buffered())
        d.writeInt(MAGIC); d.writeInt(1)
        d.writeInt(mesh.vertexCount); d.writeInt(mesh.indices.size)
        val bb = ByteBuffer.allocate(mesh.vertexCount * 32 + mesh.indices.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        bb.asFloatBuffer().put(mesh.positions); bb.position(bb.position() + mesh.positions.size * 4)
        bb.asFloatBuffer().put(mesh.normals); bb.position(bb.position() + mesh.normals.size * 4)
        val uv = if (mesh.uvs.size == mesh.vertexCount * 2) mesh.uvs else FloatArray(mesh.vertexCount * 2)
        bb.asFloatBuffer().put(uv); bb.position(bb.position() + uv.size * 4)
        bb.asIntBuffer().put(mesh.indices)
        d.write(bb.array())
        d.flush()
    }

    fun read(input: InputStream): Mesh {
        val d = DataInputStream(input.buffered())
        require(d.readInt() == MAGIC) { "Not a mesh file" }
        d.readInt()
        val vc = d.readInt(); val ic = d.readInt()
        val bytes = ByteArray(vc * 32 + ic * 4); d.readFully(bytes)
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val pos = FloatArray(vc * 3); val nor = FloatArray(vc * 3); val uv = FloatArray(vc * 2); val idx = IntArray(ic)
        bb.asFloatBuffer().get(pos); bb.position(bb.position() + pos.size * 4)
        bb.asFloatBuffer().get(nor); bb.position(bb.position() + nor.size * 4)
        bb.asFloatBuffer().get(uv); bb.position(bb.position() + uv.size * 4)
        bb.asIntBuffer().get(idx)
        return Mesh(pos, nor, uv, idx)
    }
}
