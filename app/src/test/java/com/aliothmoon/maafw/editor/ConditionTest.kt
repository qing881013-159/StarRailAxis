package com.aliothmoon.maafw.editor

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class ConditionTest {
    @Test fun gateRoutesAndStorage() {
        val store = UserTaskStore(Files.createTempDirectory("gate-test").toFile())
        val images = listOf("A", "B").map { store.addTemplate(it, byteArrayOf(1)) }
        val steps = UserGate.entries.map { gate ->
            UserStep(type = UserStepType.CLICK_POINT, fromX = 1f, fromY = .5f,
                condition = UserCondition(gate, images.take(if (gate == UserGate.NOT) 1 else 2).map { it.id }))
        }
        val task = UserTask(steps = steps)
        store.save(UserTaskData(listOf(task), images))
        assertEquals(task, store.load().tasks.single())
        val dir = store.materializeResource(task, store.load())
        images.forEach { assertTrue(dir.resolve("image/${it.fileName}").isFile) }
        val graph = UserTaskPipeline.build(task, images)
        fun next(key: String) = graph.getValue(key).jsonObject.getValue("next").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("Gate_0", "Skip_0"), next("Start"))
        UserGate.entries.forEachIndexed { i, gate ->
            val node = graph.getValue("Gate_$i").jsonObject
            val or = gate == UserGate.OR || gate == UserGate.NOR
            assertEquals(if (or) "Or" else "And", node["recognition"]!!.jsonPrimitive.content)
            assertEquals(gate !in listOf(UserGate.AND, UserGate.OR), node["inverse"]!!.jsonPrimitive.boolean)
            val inputs = node.getValue(if (or) "any_of" else "all_of").jsonArray
            assertEquals(if (gate == UserGate.NOT) 1 else 2, inputs.size)
            inputs.forEachIndexed { j, id -> assertEquals(images[j].fileName, graph[id.jsonPrimitive.content]!!.jsonObject["template"]!!.jsonPrimitive.content) }
            assertEquals(listOf("Step_$i"), next("Gate_$i"))
            assertEquals("[1279,360]", graph["Step_$i"]!!.jsonObject["target"].toString())
            assertEquals(next("Step_$i"), next("Skip_$i"))
            assertEquals(if (i == steps.lastIndex) emptyList() else listOf("Gate_${i+1}", "Skip_${i+1}"), next("Skip_$i"))
        }
    }

    @Test fun oldStepsRemainUnconditional() {
        assertNull(Json.decodeFromString<UserStep>("""{"type":"WAIT"}""").condition)
        assertTrue(runCatching { UserTaskPipeline.build(UserTask(steps = listOf(UserStep(type = UserStepType.WAIT,
            condition = UserCondition(UserGate.NOT, emptyList())))), emptyList()) }.isFailure)
    }
}
