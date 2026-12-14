package com.aliothmoon.maafw.editor

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class UserTaskPipelineTest {
    @Test
    fun buildsStartAppThenTemplateClickAndDelay() {
        val template = UserTemplate(id = "tpl-1", name = "开始按钮", fileName = "start.png")
        val task = UserTask(
            id = "task-1",
            name = "测试任务",
            packageName = "com.miHoYo.hkrpg",
            steps = listOf(
                UserStep(
                    id = "step-1",
                    type = UserStepType.CLICK_TEMPLATE,
                    templateId = "tpl-1",
                    threshold = 0.85f,
                ),
                UserStep(
                    id = "step-2",
                    type = UserStepType.WAIT,
                    waitMs = 1500L,
                ),
            ),
        )
        val pipeline = UserTaskPipeline.build(task, listOf(template))

        val start = pipeline["Start"]!!.jsonObject
        assertEquals("StartApp", start["action"]!!.jsonPrimitive.content)
        assertEquals("com.miHoYo.hkrpg", start["package"]!!.jsonPrimitive.content)
        assertEquals("Step_0", start["next"]!!.jsonArray[0].jsonPrimitive.content)

        val click = pipeline["Step_0"]!!.jsonObject
        assertEquals("TemplateMatch", click["recognition"]!!.jsonPrimitive.content)
        assertEquals("start.png", click["template"]!!.jsonPrimitive.content)
        assertEquals("Click", click["action"]!!.jsonPrimitive.content)
        assertEquals("Step_1", click["next"]!!.jsonArray[0].jsonPrimitive.content)

        val wait = pipeline["Step_1"]!!.jsonObject
        assertEquals("DirectHit", wait["recognition"]!!.jsonPrimitive.content)
        assertEquals("DoNothing", wait["action"]!!.jsonPrimitive.content)
        assertEquals("1500", wait["post_delay"]!!.jsonPrimitive.content)
        assertEquals(0, wait["next"]!!.jsonArray.size)
    }

    @Test
    fun emptyTaskStartsWithOnlyStartApp() {
        val pipeline = UserTaskPipeline.build(UserTask(id = "task-2"), emptyList())
        assertEquals(1, pipeline.size)
        assertEquals(0, pipeline["Start"]!!.jsonObject["next"]!!.jsonArray.size)
    }
}
