package com.polyform.studio

import com.polyform.studio.core.math.Mat4
import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.Mesh
import com.polyform.studio.core.mesh.MeshIO
import com.polyform.studio.core.mesh.MeshOps
import com.polyform.studio.core.mesh.PrimitiveType
import com.polyform.studio.core.mesh.Primitives
import com.polyform.studio.core.scene.Animator
import com.polyform.studio.core.scene.Keyframe
import com.polyform.studio.core.scene.MaterialData
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.Scene
import com.polyform.studio.core.scene.SceneMath
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.core.scene.Transform
import com.polyform.studio.editor.BrushSettings
import com.polyform.studio.editor.BrushType
import com.polyform.studio.editor.MeshEdit
import com.polyform.studio.editor.SculptStroke
import com.polyform.studio.io.ExportBuilder
import com.polyform.studio.io.GlbExporter
import com.polyform.studio.io.GlbImporter
import com.polyform.studio.io.ObjExporter
import com.polyform.studio.io.ObjImporter
import com.polyform.studio.io.StlExporter
import com.polyform.studio.io.StlImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class CoreTest {
    private fun close(a: Vec3, b: Vec3, eps: Float = 1e-3f) = assertTrue("$a != $b", (a - b).length() < eps)

    @Test fun primitivesHaveValidIndicesAndOutwardNormals() {
        for (p in PrimitiveType.entries) {
            val m = Primitives.create(p)
            assertTrue("$p empty", m.triangleCount > 0)
            assertTrue("$p bad index", m.indices.all { it in 0 until m.vertexCount })
            assertEquals("$p uv size", m.vertexCount * 2, m.uvs.size)
            // Triangle winding must agree with the stored vertex normals (front faces point outward).
            var agree = 0; var total = 0
            for (t in 0 until m.triangleCount) {
                val a = m.pos(m.indices[t * 3]); val b = m.pos(m.indices[t * 3 + 1]); val c = m.pos(m.indices[t * 3 + 2])
                val fn = (b - a) cross (c - a)
                if (fn.length() < 1e-9f) continue
                val vn = m.normal(m.indices[t * 3]) + m.normal(m.indices[t * 3 + 1]) + m.normal(m.indices[t * 3 + 2])
                total++; if ((fn dot vn) > 0f) agree++
            }
            assertTrue("$p winding agree $agree/$total", agree >= total * 0.98)
        }
    }

    @Test fun matrixInverseRoundTrip() {
        val m = Mat4.trs(Vec3(1f, 2f, 3f), Vec3(30f, 45f, 10f), Vec3(2f, 1f, 0.5f))
        val p = Vec3(0.3f, -1f, 4f)
        close(Mat4.transformPoint(Mat4.invert(m), Mat4.transformPoint(m, p)), p)
    }

    @Test fun quaternionMatchesEulerMatrix() {
        val r = Vec3(20f, 70f, -35f)
        val q = SceneMath.quaternion(r)
        val (x, y, z, w) = q.toList()
        val v = Vec3(0.2f, 0.7f, -1f)
        // Rotate v by quaternion.
        val u = Vec3(x, y, z)
        val rq = u * (2f * (u dot v)) + v * (w * w - (u dot u)) + (u cross v) * (2f * w)
        close(rq, Mat4.transformDir(Mat4.rotation(r), v))
    }

    @Test fun raycastHitsCube() {
        val hit = MeshOps.raycast(Primitives.cube(), com.polyform.studio.core.math.Ray(Vec3(0f, 0f, 5f), Vec3(0f, 0f, -1f)))
        assertNotNull(hit); assertEquals(4.5f, hit!!.t, 1e-4f)
    }

    @Test fun weldAndSubdivide() {
        val w = MeshOps.weld(Primitives.cube())
        assertEquals(8, w.vertexCount)
        val s = MeshOps.subdivide(w)
        assertEquals(w.triangleCount * 4, s.triangleCount)
        assertEquals(26, s.vertexCount)
    }

    @Test fun meshIoRoundTrip() {
        val m = Primitives.create(PrimitiveType.TORUS)
        val out = ByteArrayOutputStream(); MeshIO.write(m, out)
        val r = MeshIO.read(out.toByteArray().inputStream())
        assertTrue(m.positions.contentEquals(r.positions) && m.indices.contentEquals(r.indices) && m.uvs.contentEquals(r.uvs))
    }

    private fun sampleScene(): Pair<Scene, Map<String, Mesh>> {
        val group = SceneObject(name = "Group", kind = ObjectKind.GROUP, transform = Transform(Vec3(2f, 0f, 0f)))
        val cube = SceneObject(name = "Cube", meshId = "m1", parentId = group.id, transform = Transform(Vec3(0f, 1f, 0f), Vec3(0f, 45f, 0f)),
            material = MaterialData(baseColor = 0xFFFF0000.toInt(), metallic = 1f, roughness = 0.2f),
            keyframes = listOf(Keyframe(0, Transform(Vec3(0f, 1f, 0f))), Keyframe(24, Transform(Vec3(0f, 3f, 0f)))))
        val light = SceneObject(name = "Light", kind = ObjectKind.POINT_LIGHT)
        return Scene(objects = listOf(group, cube, light)) to mapOf("m1" to Primitives.cube())
    }

    @Test fun glbExportImportRoundTrip() {
        val (scene, meshes) = sampleScene()
        val es = ExportBuilder.build(scene, meshes, 0f, { null })
        assertEquals(2, es.nodes.size) // light is not exported
        val out = ByteArrayOutputStream(); GlbExporter.export(es, out)
        val bytes = out.toByteArray()
        assertEquals(0x46546C67, java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).int)
        assertEquals(bytes.size, java.nio.ByteBuffer.wrap(bytes, 8, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int)
        assertTrue(String(bytes).contains("\"animations\""))
        val parts = GlbImporter.import(bytes.inputStream())
        assertEquals(1, parts.size)
        val p = parts[0]
        assertEquals(24, p.mesh.vertexCount)
        assertEquals(1f, p.metallic, 1e-4f)
        assertEquals(0xFFFF0000.toInt(), p.baseColor)
        // World transform (group + cube) must be baked into the imported vertices.
        val (mn, mx) = p.mesh.bounds()
        close((mn + mx) * 0.5f, Vec3(2f, 1f, 0f))
    }

    @Test fun objAndStlRoundTrip() {
        val (scene, meshes) = sampleScene()
        val es = ExportBuilder.build(scene, meshes, 0f, { null })
        val obj = ByteArrayOutputStream(); ObjExporter.export(es, obj)
        val m = ObjImporter.import(obj.toByteArray().inputStream())
        assertEquals(12, m.triangleCount)
        val stl = ByteArrayOutputStream(); StlExporter.export(es, stl)
        assertEquals(84 + 12 * 50, stl.size())
        val s = StlImporter.import(stl.toByteArray().inputStream())
        assertEquals(12, s.triangleCount); assertEquals(8, s.vertexCount)
    }

    @Test fun animatorInterpolates() {
        val o = SceneObject(name = "a", keyframes = listOf(Keyframe(0, Transform(Vec3.ZERO)), Keyframe(10, Transform(Vec3(10f, 0f, 0f)))))
        assertEquals(5f, Animator.evaluate(o, 5f, easing = false).position.x, 1e-4f)
        assertEquals(10f, Animator.evaluate(o, 50f, easing = true).position.x, 1e-4f)
    }

    @Test fun extrudeAddsSideWalls() {
        val m = MeshOps.weld(Primitives.cube())
        // Pick the two triangles of the top face (normal +Y).
        val top = (0 until m.triangleCount).filter { t ->
            val a = m.pos(m.indices[t * 3]); val b = m.pos(m.indices[t * 3 + 1]); val c = m.pos(m.indices[t * 3 + 2])
            ((b - a) cross (c - a)).normalized().y > 0.9f
        }.toSet()
        assertEquals(2, top.size)
        val (out, _, verts) = MeshEdit.extrude(m, top, 0.5f)
        assertEquals(12, out.vertexCount)
        assertEquals(12 + 8, out.triangleCount)
        verts.forEach { assertEquals(1.0f, out.pos(it).y, 1e-4f) }
    }

    @Test fun sculptDrawRaisesSurface() {
        val m = Primitives.icosphere(3)
        val before = m.pos(0).length()
        val stroke = SculptStroke(m, BrushSettings(BrushType.DRAW, radius = 0.2f, strength = 1f, symmetryX = false), 0.2f)
        stroke.dab(m.pos(0))
        assertTrue(m.pos(0).length() > before)
    }
}
