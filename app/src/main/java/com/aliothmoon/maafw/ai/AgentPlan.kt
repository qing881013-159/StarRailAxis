package com.aliothmoon.maafw.ai

import com.aliothmoon.maafw.domain.RunConfiguration
import com.aliothmoon.maafw.schedule.ScheduleStrategy
import com.aliothmoon.maafw.vision.VisionPlan
import com.aliothmoon.maafw.vision.VisionPlanParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.DayOfWeek
import java.time.LocalTime

/** Local authority, never populated from a model response. Identifiers refer to a snapshot of local data. */
internal data class AgentGrant(
    val targetPackage: String,
    val taskId: String,
    val configurationId: String?,
    val mayCreateTask: Boolean,
    val mayEditTask: Boolean,
    val mayCopyConfiguration: Boolean,
    val mayStartDisplay: Boolean,
    val mayRunTask: Boolean,
    val maySchedule: Boolean = false,
    val maxSteps: Int = 8,
) {
    init {
        require(PACKAGE.matches(targetPackage))
        require(maxSteps in 1..8)
    }
    private companion object { val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+") }
}

internal data class AgentAction(val kind: Kind, val name: String? = null, val steps: VisionPlan? = null, val time: String? = null) {
    enum class Kind { CREATE_TASK, REPLACE_STEPS, COPY_CONFIGURATION, START_DISPLAY, RUN_TASK, SCHEDULE_DAILY }
    companion object {
        fun dailyTask(title: String) = AgentAction(Kind.CREATE_TASK, name = title.take(60).ifBlank { "每日 Agent 任务" },
            steps = VisionPlanParser("""{"steps":[{"type":"wait","ms":1000}]}""").parse())
        fun fixedRunSteps() = VisionPlanParser("""{"steps":[{"type":"wait","ms":1000}]}""").parse().steps
    }
}

internal object AgentPlanDecoder {
    /**
     * The model may only select fixed action names. Steps, configuration contents, target packages and
     * durations are produced locally, never parsed from a model response.
     */
    fun parseActions(text: String, grant: AgentGrant): Set<AgentAction.Kind> {
        require(text.length in 1..4096)
        require(ACTIONS_KEY.findAll(text).count() == 1) { "Duplicate or missing actions key" }
        val root = Json.parseToJsonElement(text) as? JsonObject ?: error("Expected object")
        require(root.keys == setOf("actions"))
        val values = root.getValue("actions") as? JsonArray ?: error("Expected actions")
        require(values.size in 1..4)
        val names = values.map { item -> (item as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("Invalid action") }
        require(names.distinct().size == names.size) { "Duplicate action" }
        val actions = names.map { name -> AgentAction.Kind.entries.singleOrNull { it.name == name } ?: error("Unsupported action") }
        val permissions = mapOf(
            AgentAction.Kind.CREATE_TASK to grant.mayCreateTask,
            AgentAction.Kind.REPLACE_STEPS to grant.mayEditTask,
            AgentAction.Kind.COPY_CONFIGURATION to grant.mayCopyConfiguration,
            AgentAction.Kind.START_DISPLAY to grant.mayStartDisplay,
            AgentAction.Kind.RUN_TASK to grant.mayRunTask,
            AgentAction.Kind.SCHEDULE_DAILY to grant.maySchedule,
        )
        require(actions.all { permissions.getValue(it) })
        val priority = listOf(AgentAction.Kind.CREATE_TASK, AgentAction.Kind.REPLACE_STEPS, AgentAction.Kind.COPY_CONFIGURATION,
            AgentAction.Kind.START_DISPLAY, AgentAction.Kind.RUN_TASK, AgentAction.Kind.SCHEDULE_DAILY)
        require(actions == priority.filter { it in actions })
        require(!(AgentAction.Kind.CREATE_TASK in actions && AgentAction.Kind.REPLACE_STEPS in actions))
        require(!(AgentAction.Kind.START_DISPLAY in actions && AgentAction.Kind.RUN_TASK in actions))
        return actions.toSet()
    }

    private val ACTIONS_KEY = Regex("""\"actions\"\s*:""")
}

/** 本地从用户指令解析每天触发时间；模型不参与时间解析。返回 null 表示指令里没有可解析的时间。 */
internal fun parseDailyTime(instruction: String): LocalTime? {
    val match = TIME_PATTERN.find(instruction) ?: return null
    val hour = match.groupValues[1].toIntOrNull() ?: return null
    val minute = match.groupValues[2].toIntOrNull() ?: 0
    if (hour !in 0..23 || minute !in 0..59) return null
    return LocalTime.of(hour, minute)
}

private val TIME_PATTERN = Regex("""(\d{1,2})\s*[:：点时]\s*(\d{1,2})?""")

/**
 * 本地生成每日定时规则。ID 只由配置与时刻决定，因此同一条授权重复执行不会产生重复闹钟；
 * 名称、目标配置和时间都不取自模型输出。
 */
internal fun agentDailyStrategy(config: RunConfiguration, time: LocalTime): ScheduleStrategy =
    ScheduleStrategy(
        id = "agent-daily-${config.id.value}-$time",
        name = "Agent：${config.name} 每日 $time",
        runConfigurationId = config.id.value,
        daysOfWeek = DayOfWeek.values().toSet(),
        executionTimes = listOf(time),
    )
