package com.aliothmoon.maafw.ai

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AgentAuthorizationTest {
    private val endpoint = "https://example.test/v1/chat/completions"
    private val saved = AgentAuthorization("task-1", "com.example.game", endpoint, AgentCapability.RUN, revision = "rev-1")

    @Test fun persistedGrantRetainsExactScope() {
        val restored = Json.decodeFromString<AgentAuthorization>(Json.encodeToString(AgentAuthorization.serializer(), saved))
        assertEquals(saved, restored)
        assertTrue(restored.matches("task-1", "com.example.game", endpoint))
        assertFalse(restored.matches("task-2", "com.example.game", endpoint))
        assertFalse(restored.matches("task-1", "com.example.other", endpoint))
        assertFalse(restored.matches("task-1", "com.example.game", "$endpoint/other"))
    }

    @Test fun runGrantCannotEditOrCopy() {
        val grant = saved.grant(3)
        assertEquals("task-1", grant.taskId)
        assertEquals(3, grant.maxSteps)
        assertTrue(grant.mayStartDisplay && grant.mayRunTask)
        assertFalse(grant.mayCreateTask || grant.mayEditTask || grant.mayCopyConfiguration)
    }

    @Test fun copyGrantPinsConfigurationId() {
        val grant = saved.copy(capability = AgentCapability.COPY, configurationId = "config-1").grant(1)
        assertEquals(setOf(AgentAction.Kind.COPY_CONFIGURATION), AgentPlanDecoder.parseActions(
            """{"actions":["COPY_CONFIGURATION"]}""", grant))
        assertTrue(runCatching { AgentEdits.copyConfiguration(AgentAction(AgentAction.Kind.COPY_CONFIGURATION, name = "X"),
            grant.copy(configurationId = "config-2"), com.aliothmoon.maafw.domain.UserConfiguration(),
            com.aliothmoon.maafw.domain.UserConfiguration(), com.aliothmoon.maafw.domain.RunConfigurationId("new")) }.isFailure)
    }

    @Test fun scheduleGrantOnlySchedules() {
        val grant = saved.copy(capability = AgentCapability.SCHEDULE, configurationId = "config-1").grant(1)
        assertTrue(grant.maySchedule)
        assertFalse(grant.mayCreateTask || grant.mayEditTask || grant.mayCopyConfiguration ||
            grant.mayStartDisplay || grant.mayRunTask)
        assertEquals(setOf(AgentAction.Kind.SCHEDULE_DAILY), AgentPlanDecoder.parseActions(
            """{"actions":["SCHEDULE_DAILY"]}""", grant))
    }
}
