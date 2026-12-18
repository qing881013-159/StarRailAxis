package com.aliothmoon.maafw.ai

import com.aliothmoon.maafw.domain.RunConfiguration
import com.aliothmoon.maafw.domain.RunConfigurationId
import com.aliothmoon.maafw.schedule.validationErrors
import org.junit.Assert.*
import org.junit.Test

class AgentPlanTest {
    private val grant = AgentGrant("com.example.game", "task-1", "config-1", true, true, true, true, true, maxSteps = 3)

    @Test fun decodesOnlyAuthorizedFixedActionNames() {
        assertEquals(setOf(AgentAction.Kind.CREATE_TASK, AgentAction.Kind.RUN_TASK),
            AgentPlanDecoder.parseActions("""{"actions":["CREATE_TASK","RUN_TASK"]}""", grant))
        assertEquals(setOf(AgentAction.Kind.COPY_CONFIGURATION),
            AgentPlanDecoder.parseActions("""{"actions":["COPY_CONFIGURATION"]}""", grant))
    }

    @Test fun rejectsModelSuppliedOperationsStepsAndTargets() {
        for (text in listOf(
            """{"actions":["RUN_TASK"],"taskId":"other"}""",
            """{"actions":["RUN_TASK","RUN_TASK"]}""",
            """{"actions":["RUN_TASK"]} {"operation":"run_task"}""",
            """{"actions":["SHELL"]}""",
            """{"actions":["RUN_TASK","COPY_CONFIGURATION"]}""", 
            """{"actions":["RUN_TASK"],"actions":["COPY_CONFIGURATION"]}""",
            """{"actions":["RUN_TASK"],"operations":[]}""",
        )) assertTrue(text, runCatching { AgentPlanDecoder.parseActions(text, grant) }.isFailure)
    }

    @Test fun runOnlyGrantCannotCreateOrCopy() {
        val runOnly = grant.copy(mayCreateTask = false, mayEditTask = false, mayCopyConfiguration = false)
        assertTrue(runCatching { AgentPlanDecoder.parseActions("""{"actions":["CREATE_TASK"]}""", runOnly) }.isFailure)
        assertTrue(runCatching { AgentPlanDecoder.parseActions("""{"actions":["COPY_CONFIGURATION"]}""", runOnly) }.isFailure)
    }

    @Test fun scheduleRequiresExplicitPermissionAndParsesLocalTime() {
        val scheduleGrant = grant.copy(maySchedule = true, mayCreateTask = false, mayEditTask = false,
            mayCopyConfiguration = false, mayStartDisplay = false, mayRunTask = false)
        assertEquals(setOf(AgentAction.Kind.SCHEDULE_DAILY), AgentPlanDecoder.parseActions(
            """{"actions":["SCHEDULE_DAILY"]}""", scheduleGrant))
        assertTrue(runCatching { AgentPlanDecoder.parseActions("""{"actions":["SCHEDULE_DAILY"]}""", grant) }.isFailure)
    }

    @Test fun parsesDailyTimeFromNaturalInstruction() {
        assertEquals(java.time.LocalTime.of(8, 0), parseDailyTime("每天 8 点跑日常"))
        assertEquals(java.time.LocalTime.of(8, 15), parseDailyTime("每天 08:15"))
        assertEquals(java.time.LocalTime.of(20, 30), parseDailyTime("每晚 20点30分"))
        assertEquals(null, parseDailyTime("帮我看看没有时间的任务"))
        assertEquals(null, parseDailyTime("每天 25:00"))
    }

    @Test fun dailyStrategyIsLocalAndDeterministicForDeduplication() {
        val config = RunConfiguration(RunConfigurationId("cfg-1"), "日常配置")
        val morning = agentDailyStrategy(config, java.time.LocalTime.of(8, 0))
        assertEquals("agent-daily-cfg-1-08:00", morning.id)
        assertEquals("Agent：日常配置 每日 08:00", morning.name)
        assertEquals("cfg-1", morning.runConfigurationId)
        assertEquals(java.time.DayOfWeek.values().toSet(), morning.daysOfWeek)
        assertEquals(listOf(java.time.LocalTime.of(8, 0)), morning.executionTimes)
        assertTrue(morning.validationErrors.isEmpty())
        val renamed = agentDailyStrategy(config.copy(name = "改过名字"), java.time.LocalTime.of(8, 0))
        assertEquals(morning.id, renamed.id)
        assertEquals(morning.executionTimes, renamed.executionTimes)
        assertNotEquals(morning.id, agentDailyStrategy(config, java.time.LocalTime.of(8, 5)).id)
        assertNotEquals(morning.id, agentDailyStrategy(config.copy(id = RunConfigurationId("cfg-2")),
            java.time.LocalTime.of(8, 0)).id)
    }

    @Test fun rejectsOverlongUnorderedAndConflictingCombinations() {
        val broad = grant.copy(maySchedule = true)
        assertTrue(runCatching { AgentPlanDecoder.parseActions(
            """{"actions":["CREATE_TASK","COPY_CONFIGURATION","RUN_TASK","SCHEDULE_DAILY","START_DISPLAY"]}""", broad) }.isFailure)
        assertTrue(runCatching { AgentPlanDecoder.parseActions(
            """{"actions":["CREATE_TASK","REPLACE_STEPS"]}""", broad) }.isFailure)
        assertTrue(runCatching { AgentPlanDecoder.parseActions(
            """{"actions":["START_DISPLAY","RUN_TASK"]}""", broad) }.isFailure)
    }
}
