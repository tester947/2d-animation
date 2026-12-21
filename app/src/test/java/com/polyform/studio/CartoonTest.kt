package com.polyform.studio

import com.polyform.studio.ai.cartoon.CartoonCompiler
import com.polyform.studio.ai.cartoon.CartoonEditor
import com.polyform.studio.ai.cartoon.CartoonLibrary
import com.polyform.studio.ai.cartoon.CartoonPlanner
import com.polyform.studio.ai.cartoon.CartoonScene
import com.polyform.studio.ai.cartoon.CartoonValidator
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.Scene
import com.polyform.studio.core.scene.SceneMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CartoonTest {
    private val prompt = "Create a 30-second cartoon video. A farmer and a small boy are talking in a village. " +
        "The farmer shows the boy a tomato. The boy smiles and asks how tomatoes grow."

    @Test fun plansTheBlueprintExample() {
        assertTrue(CartoonPlanner.looksLikeCartoon(prompt))
        assertFalse(CartoonPlanner.looksLikeCartoon("a kid walking on the city road, suddenly a bus came"))
        val p = CartoonPlanner.plan(prompt).scene
        assertEquals(listOf("farmer_001", "boy_001"), p.assets.characters)
        assertEquals("village_farm_001", p.assets.environment)
        assertTrue("tomato_001" in p.assets.objects)
        assertEquals(30, p.settings.duration)
        assertEquals(25, p.settings.fps)
        val lines = p.timeline.flatMap { it.dialogue }
        assertTrue(lines.any { it.character == "boy_001" && it.text == "How do tomatoes grow?" })
        assertTrue(lines.any { it.character == "farmer_001" && it.text.contains("seed") })
        assertTrue(p.timeline.any { sh -> sh.props.any { it.assetId == "tomato_001" && it.parent == "farmer_001" } })
        assertEquals(p.totalFrames - 1, p.timeline.last().endFrame)
        val v = CartoonValidator.validate(p)
        assertTrue(v.warnings.toString(), v.ok)
        // JSON round trip
        assertEquals(p, CartoonScene.fromJson(p.toJson()))
        assertTrue(p.toJson().contains("\"schema_version\": \"1.0\""))
    }

    @Test fun questionsReadNaturally() {
        assertEquals("How do tomatoes grow?", CartoonPlanner.question("the boy asks how tomatoes grow"))
        assertEquals("Why is the sky blue?", CartoonPlanner.question("she asks why the sky is blue"))
        assertEquals("Can you help me, please?", CartoonPlanner.question("the girl asks for help"))
    }

    @Test fun validatorRejectsUnknownThings() {
        val bad = CartoonScene.fromJson(
            """{"schema_version":"1.0","settings":{"fps":25,"duration":10},"assets":{"characters":["farmer_001","dragon_999"],"objects":["tomato_001","laser_001"],"environment":"moon_base"},
            "timeline":[{"id":"s1","start_frame":0,"end_frame":400,"actors":[{"asset_id":"farmer_001","position":[0,0,99],"animation":"backflip","expression":"smug"},{"asset_id":"dragon_999"}],
            "camera":{"preset":"drone","target":"dragon_999"},"dialogue":[{"character":"farmer_001","text":"Hi","start_frame":900}]}]}""",
        )
        val r = CartoonValidator.validate(bad)
        val s = r.scene
        assertEquals(listOf("farmer_001"), s.assets.characters)
        assertEquals(listOf("tomato_001"), s.assets.objects)
        assertEquals("park_001", s.assets.environment)
        val a = s.timeline[0].actors.single()
        assertEquals("idle", a.animation); assertEquals("neutral", a.expression); assertEquals(20f, a.position[2])
        assertEquals("medium_shot", s.timeline[0].camera.preset)
        assertEquals(249, s.timeline[0].endFrame)
        assertTrue(s.timeline[0].dialogue[0].startFrame <= 249)
        assertTrue(r.warnings.size >= 6)
    }

    @Test fun compilesAnimatedTalkingScene() {
        val p = CartoonValidator.validate(CartoonPlanner.plan(prompt).scene).scene
        val r = CartoonCompiler.compile(p)
        val scene = Scene(objects = r.objects, environment = r.environment, animation = r.animation, activeCameraId = r.cameraId)
        val cam = scene.byId(r.cameraId)!!
        assertEquals(ObjectKind.CAMERA, cam.kind)
        assertTrue(cam.keyframes.size >= p.timeline.size * 2 - 1)
        for (o in r.objects) {
            o.meshId?.let { assertNotNull(o.name, r.meshes[it]) }
            o.parentId?.let { assertNotNull("parent of ${o.name}", scene.byId(it)) }
        }
        // The farmer's mouth moves while he talks.
        val mouth = r.objects.first { it.name == "Farmer mouth" }
        assertTrue(mouth.keyframes.size > 20)
        val heights = mouth.keyframes.map { it.transform.scale.y }
        assertTrue(heights.max() > heights.min() * 2f)
        assertEquals(r.lines.size, p.timeline.sumOf { it.dialogue.size })
        // The tomato follows the farmer's hand.
        val tomato = r.objects.first { it.name == "Red tomato" }
        val w0 = SceneMath.worldMatrices(scene, 0f)[tomato.id]!!
        assertTrue("tomato above ground", w0[13] > 0.3f)
        // Everything stays a sensible size.
        assertTrue(r.objects.sumOf { it.keyframes.size } < 20000)
    }

    @Test fun chatEditsChangeThePlan() {
        var s = CartoonValidator.validate(CartoonPlanner.plan(prompt).scene).scene
        val walk = CartoonEditor.apply(s, "Make the boy walk to the farmer") as CartoonEditor.Outcome.Changed
        s = CartoonValidator.validate(walk.scene).scene
        val boy0 = s.timeline[0].actors.first { it.assetId == "boy_001" }
        assertNotNull(boy0.walkTo)
        assertEquals(boy0.walkTo, s.timeline[1].actors.first { it.assetId == "boy_001" }.position)

        val happy = CartoonEditor.apply(s, "make the farmer happy") as CartoonEditor.Outcome.Changed
        assertTrue(happy.scene.timeline.all { sh -> sh.actors.first { it.assetId == "farmer_001" }.expression == "happy" })

        val close = CartoonEditor.apply(s, "close up on the boy") as CartoonEditor.Outcome.Changed
        assertTrue(close.scene.timeline.any { it.camera.preset == "close_up" && it.camera.target == "boy_001" })

        val ball = CartoonEditor.apply(s, "add a football") as CartoonEditor.Outcome.Changed
        assertTrue("football_001" in ball.scene.assets.objects)

        val girl = CartoonEditor.apply(s, "add a girl") as CartoonEditor.Outcome.Changed
        assertTrue("girl_001" in girl.scene.assets.characters)

        val say = CartoonEditor.apply(s, "the boy says \"Thank you, uncle!\"") as CartoonEditor.Outcome.Changed
        assertEquals("Thank you, uncle!", say.scene.timeline.last().dialogue.single().text)
        assertTrue(say.scene.settings.duration > s.settings.duration)

        val night = CartoonEditor.apply(s, "make it night") as CartoonEditor.Outcome.Changed
        assertEquals("night", night.scene.settings.timeOfDay)
        val beach = CartoonEditor.apply(s, "change the background to the beach") as CartoonEditor.Outcome.Changed
        assertEquals("beach_001", beach.scene.assets.environment)
        val longer = CartoonEditor.apply(s, "make it 40 seconds") as CartoonEditor.Outcome.Changed
        assertEquals(40 * 25 - 1, longer.scene.timeline.last().endFrame)
        assertTrue(CartoonEditor.apply(s, "make the video") is CartoonEditor.Outcome.Export)
        for (sc in listOf(walk.scene, happy.scene, close.scene, ball.scene, girl.scene, say.scene, night.scene, beach.scene, longer.scene)) {
            val v = CartoonValidator.validate(sc); CartoonCompiler.compile(v.scene)
        }
    }

    @Test fun librarySearch() {
        assertEquals(9, CartoonLibrary.characters.size)
        assertEquals(10, CartoonLibrary.objects.size)
        assertTrue(CartoonLibrary.search("tomato").any { it.id == "tomato_001" })
        assertTrue(CartoonLibrary.search("farm").any { it.id == "village_farm_001" })
    }
}

