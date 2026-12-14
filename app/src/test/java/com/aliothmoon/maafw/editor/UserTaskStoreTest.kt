package com.aliothmoon.maafw.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class UserTaskStoreTest {
    @Test
    fun materializesPipelineAndTemplateImages() {
        val root = Files.createTempDirectory("user-task-store").toFile()
        val store = UserTaskStore(root)
        val template = store.addTemplate("开始按钮", byteArrayOf(1, 2, 3, 4))
        val task = UserTask(
            id = "task-1",
            name = "测试任务",
            packageName = "com.miHoYo.hkrpg",
            steps = listOf(
                UserStep(type = UserStepType.CLICK_TEMPLATE, templateId = template.id),
                UserStep(type = UserStepType.WAIT, waitMs = 100L),
            ),
        )
        val resource = store.materializeResource(task, store.load())

        assertTrue(java.io.File(resource, "pipeline/task.json").isFile)
        assertTrue(java.io.File(resource, "image/${template.fileName}").isFile)

        val plan = UserTaskRunPlan.runPlan(resource, "测试任务")
        assertEquals(listOf(resource.absolutePath), plan.resource.paths)
        assertEquals("Start", plan.tasks.single().entry)
        assertEquals("测试任务", plan.tasks.single().taskName)
    }
}
