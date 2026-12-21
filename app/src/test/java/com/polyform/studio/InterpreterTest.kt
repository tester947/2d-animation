package com.polyform.studio

import com.polyform.studio.ai.AnimationKind
import com.polyform.studio.ai.CommandInterpreter
import com.polyform.studio.ai.MaterialPreset
import com.polyform.studio.ai.StudioActions
import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.PrimitiveType
import com.polyform.studio.core.scene.Environment
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.editor.TemplateKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterpreterTest {
    private class Fake : StudioActions {
        val log = mutableListOf<String>()
        var sel: SceneObject? = SceneObject(name = "Cube")
        var env = Environment()
        override fun addPrimitive(type: PrimitiveType, color: Int?, scale: Float, material: MaterialPreset?, offset: Vec3) = "p".also { log += "prim:$type:${color?.let { Integer.toHexString(it) }}:$scale:$material" }
        override fun addTemplate(kind: TemplateKind, color: Int?, scale: Float, offset: Vec3) = "t".also { log += "tpl:$kind:${color?.let { Integer.toHexString(it) }}" }
        override fun addLight(spot: Boolean) = "l".also { log += "light:$spot" }
        override fun addCamera() = "c".also { log += "camera" }
        override fun selected() = sel
        override fun updateSelected(f: (SceneObject) -> SceneObject): Boolean { sel = sel?.let(f); return sel != null }
        override fun deleteSelected() = (sel != null).also { log += "delete" }
        override fun clearScene() { log += "clear" }
        override fun duplicateSelected() = "d".also { log += "dup" }
        override fun selectByName(name: String) = null
        override fun updateEnvironment(f: (Environment) -> Environment) { env = f(env); log += "env" }
        override fun animateSelected(kind: AnimationKind) = true.also { log += "anim:$kind" }
        override fun meshOperation(op: String) = true.also { log += "op:$op" }
    }

    @Test fun createsRedSportsBike() {
        val f = Fake(); CommandInterpreter(f).execute("Create a red sports bike.")
        assertEquals(listOf("tpl:BIKE:ffe53935"), f.log)
    }

    @Test fun createsMultipleMaterialPrimitives() {
        val f = Fake(); CommandInterpreter(f).execute("add 3 big blue metal spheres")
        assertEquals(3, f.log.size)
        assertTrue(f.log.all { it == "prim:SPHERE:ff1e88e5:1.6:METAL" })
    }

    @Test fun editsSelection() {
        val f = Fake(); val ai = CommandInterpreter(f)
        ai.execute("make it gold")
        assertEquals(1f, f.sel!!.material.metallic, 0f)
        ai.execute("move it up 2")
        assertEquals(2f, f.sel!!.transform.position.y, 1e-4f)
        ai.execute("rotate 90 around x")
        assertEquals(90f, f.sel!!.transform.rotation.x, 1e-4f)
        ai.execute("make it bigger")
        assertEquals(1.3f, f.sel!!.transform.scale.x, 1e-4f)
        ai.execute("make it spin")
        assertTrue("anim:SPIN" in f.log)
    }

    @Test fun chainedCommandsAndLighting() {
        val f = Fake(); CommandInterpreter(f).execute("build a house and make it red then sunset lighting")
        assertTrue(f.log.first().startsWith("tpl:HOUSE"))
        assertEquals(0xFFE53935.toInt(), f.sel!!.material.baseColor)
        assertEquals(250f, f.env.sunAzimuth, 0f)
    }

    @Test fun lightsAndCamera() {
        val f = Fake(); val ai = CommandInterpreter(f)
        ai.execute("add a spot light"); ai.execute("add a point light"); ai.execute("add a camera")
        assertEquals(listOf("light:true", "light:false", "camera"), f.log)
    }
}
