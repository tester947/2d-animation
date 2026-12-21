package com.polyform.studio

import com.polyform.studio.ai.cartoon.CartoonCompiler
import com.polyform.studio.ai.cartoon.CartoonPlanner
import com.polyform.studio.ai.cartoon.CartoonValidator
import com.polyform.studio.studio.GodotSceneWriter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GodotSceneWriterTest {
    @Test fun writesStageJson() {
        val prompt = "Create a 30-second cartoon video. A farmer and a small boy are talking in a village. " +
            "The farmer shows the boy a tomato. The boy smiles and asks how tomatoes grow."
        val spec = CartoonValidator.validate(CartoonPlanner.plan(prompt).scene).scene
        val r = CartoonCompiler.compile(spec)
        val json = GodotSceneWriter.write(spec.projectName, r.objects, r.environment, r.animation, r.cameraId)
        System.getenv("STAGE_JSON_OUT")?.let { java.io.File(it).writeText(json) }
        val root = Json.parseToJsonElement(json).jsonObject
        assertEquals(750, root["frames"]!!.jsonPrimitive.int)
        val nodes = root["nodes"]!!.jsonArray
        assertEquals(r.objects.size, nodes.size)
        val ids = nodes.map { it.jsonObject["id"]!!.jsonPrimitive.content }.toSet()
        assertTrue(root["camera"]!!.jsonPrimitive.content in ids)
        nodes.forEach { n ->
            val o = n.jsonObject
            assertEquals(9, o["t"]!!.jsonArray.size)
            o["parent"]?.let { assertTrue(it.jsonPrimitive.content in ids) }
            (o["k"] as JsonArray?)?.let { assertEquals(0, it.size % 10) }
        }
        assertTrue(nodes.count { it.jsonObject["k"] != null } > 20)
        assertEquals("#ff8000", GodotSceneWriter.color(0xFFFF8000.toInt()))
        assertEquals("1.25", GodotSceneWriter.num(1.25f))
        assertEquals("-3", GodotSceneWriter.num(-3f))
    }
}
