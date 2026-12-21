package com.polyform.studio

import com.polyform.studio.ai.CommandInterpreter
import com.polyform.studio.ai.StoryDirector
import com.polyform.studio.core.scene.ObjectKind
import com.polyform.studio.core.scene.Scene
import com.polyform.studio.core.scene.SceneMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryDirectorTest {
    private val prompt = "one kid walking on the city road, suddenly one bus came"

    @Test fun detectsStoriesButNotEditCommands() {
        assertTrue(StoryDirector.looksLikeStory(prompt))
        assertTrue(StoryDirector.looksLikeStory("make a video of a robot dancing at night"))
        for (s in CommandInterpreter.SUGGESTIONS.filterNot { it.contains("walking") || it.contains("waving") }) assertFalse(s, StoryDirector.looksLikeStory(s))
    }

    @Test fun plansKidCityBus() {
        val p = StoryDirector.plan(prompt)
        assertEquals(StoryDirector.Setting.CITY, p.setting)
        assertEquals(StoryDirector.Action.WALK, p.action)
        assertEquals(StoryDirector.CharKind.KID, p.characters.first().first)
        assertEquals(StoryDirector.VehicleKind.BUS, p.vehicle?.first)
        assertTrue(p.sudden)
    }

    @Test fun directsAnimatedSceneWithCameraAndMovingBus() {
        val r = StoryDirector.direct(prompt, 24)
        val scene = Scene(objects = r.objects, environment = r.environment, animation = r.animation, activeCameraId = r.cameraId)
        val cam = scene.byId(r.cameraId)
        assertNotNull(cam); assertEquals(ObjectKind.CAMERA, cam!!.kind); assertTrue(cam.keyframes.size >= 2)
        // every mesh object has its geometry, every parent exists
        for (o in r.objects) {
            o.meshId?.let { assertNotNull(o.name, r.meshes[it]) }
            o.parentId?.let { assertNotNull("parent of ${o.name}", scene.byId(it)) }
        }
        val bus = r.objects.first { it.kind == ObjectKind.GROUP && r.objects.any { c -> c.parentId == it.id && c.name == "Bus body" } }
        val start = SceneMath.worldMatrices(scene, 0f)[bus.id]!!
        val endM = SceneMath.worldMatrices(scene, r.animation.endFrame.toFloat())[bus.id]!!
        assertTrue("bus drives in", kotlin.math.abs(start[12] - endM[12]) > 5f)
        assertTrue(r.objects.count { it.keyframes.isNotEmpty() } > 6)
        assertTrue(r.summary.contains("bus"))
    }
}
