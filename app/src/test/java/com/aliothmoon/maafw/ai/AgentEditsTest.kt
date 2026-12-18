package com.aliothmoon.maafw.ai

import com.aliothmoon.maafw.domain.ConfiguredTask
import com.aliothmoon.maafw.domain.RunConfiguration
import com.aliothmoon.maafw.domain.RunConfigurationId
import com.aliothmoon.maafw.domain.UserConfiguration
import com.aliothmoon.maafw.editor.UserTask
import com.aliothmoon.maafw.editor.UserTaskData
import org.junit.Assert.*
import org.junit.Test

class AgentEditsTest {
    private val target = "com.example.game"
    private val task = UserTask(id = "allowed", packageName = target)
    private val grant = AgentGrant(target, task.id, "config-a", true, true, true, true, true)

    @Test fun fixedTemplateCreatesAndReplacesBoundTask() {
        val empty = UserTaskData()
        val create = AgentAction.dailyTask("Wait")
        val updated = AgentEdits.tasks(create, grant, empty, empty)
        assertEquals(target, updated.tasks.single().packageName)
        assertEquals(1, updated.tasks.single().steps.size)
        val snapshot = UserTaskData(listOf(task))
        val replace = AgentAction(AgentAction.Kind.REPLACE_STEPS, steps = create.steps)
        assertEquals(task.copy(steps = create.steps!!.steps), AgentEdits.tasks(replace, grant, snapshot, snapshot).tasks.single())
    }

    @Test fun copiesConfigurationWithoutChangingActiveConfigurationOrReusingTaskIds() {
        val sourceId = RunConfigurationId("config-a")
        val newId = RunConfigurationId("new")
        val source = RunConfiguration(sourceId, "Original", listOf(ConfiguredTask("daily")))
        val current = UserConfiguration(configurations = listOf(source), activeConfigurationId = sourceId)
        val copy = AgentAction(AgentAction.Kind.COPY_CONFIGURATION, name = "Copy")
        val updated = AgentEdits.copyConfiguration(copy, grant, current, current, newId)
        assertEquals(sourceId, updated.activeConfigurationId)
        assertEquals(source, updated.configuration(sourceId))
        assertNotEquals(source.tasks.single().instanceId, updated.configuration(newId)!!.tasks.single().instanceId)
    }

    @Test fun rejectsDuplicateTaskNameAndStaleSnapshots() {
        val existing = UserTaskData(listOf(task.copy(name = "Wait")))
        val create = AgentAction.dailyTask("Wait")
        assertTrue(runCatching { AgentEdits.tasks(create, grant, existing, existing) }.isFailure)
        val replace = AgentAction(AgentAction.Kind.REPLACE_STEPS, steps = create.steps)
        assertTrue(runCatching { AgentEdits.tasks(replace, grant, existing, UserTaskData()) }.isFailure)
        assertTrue(runCatching { AgentEdits.tasks(replace, grant.copy(taskId = "other"), existing, existing) }.isFailure)
    }

    @Test fun copyRequiresBoundSourceAndUniqueName() {
        val sourceId = RunConfigurationId("config-a")
        val source = RunConfiguration(sourceId, "Original")
        val current = UserConfiguration(configurations = listOf(source), activeConfigurationId = sourceId)
        val copy = AgentAction(AgentAction.Kind.COPY_CONFIGURATION, name = "Copy")
        assertTrue(runCatching { AgentEdits.copyConfiguration(copy, grant.copy(configurationId = "other"),
            current, current, RunConfigurationId("new")) }.isFailure)
        assertTrue(runCatching { AgentEdits.copyConfiguration(copy.copy(name = "Original"), grant,
            current, current, RunConfigurationId("new")) }.isFailure)
        assertTrue(runCatching { AgentEdits.copyConfiguration(copy, grant.copy(configurationId = null),
            current, current, RunConfigurationId("new")) }.isFailure)
    }
}
