package com.aliothmoon.maafw.ai

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal enum class AgentCapability { TASK, COPY, DISPLAY, RUN, COMPOSE, SCHEDULE }

internal val AgentCapability.canCopy get() = this == AgentCapability.COPY || this == AgentCapability.COMPOSE
internal val AgentCapability.needsConfiguration get() = canCopy || this == AgentCapability.SCHEDULE

@Serializable
internal data class AgentAuthorization(
    val taskId: String,
    val target: String,
    val endpoint: String,
    val capability: AgentCapability,
    val configurationId: String? = null,
    val revision: String,
) {
    fun matches(taskId: String, target: String, endpoint: String) =
        this.taskId == taskId && this.target == target && this.endpoint == endpoint

    fun grant(maxSteps: Int): AgentGrant = AgentGrant(
        targetPackage = target,
        taskId = taskId,
        configurationId = configurationId,
        mayCreateTask = capability in setOf(AgentCapability.TASK, AgentCapability.COMPOSE),
        mayEditTask = capability in setOf(AgentCapability.TASK, AgentCapability.COMPOSE),
        mayCopyConfiguration = capability.canCopy,
        mayStartDisplay = capability in setOf(AgentCapability.DISPLAY, AgentCapability.RUN, AgentCapability.COMPOSE),
        mayRunTask = capability in setOf(AgentCapability.RUN, AgentCapability.COMPOSE),
        maySchedule = capability == AgentCapability.SCHEDULE,
        maxSteps = maxSteps,
    )
}

internal class AgentAuthorizationStore(context: Context) {
    private val prefs = context.getSharedPreferences("agent_authorization", Context.MODE_PRIVATE)

    fun read(): AgentAuthorization? = runCatching {
        prefs.getString("active", null)?.let { Json.decodeFromString<AgentAuthorization>(it) }
    }.getOrNull()

    fun save(value: AgentAuthorization) {
        value.grant(1)
        check(prefs.edit().putString("active", Json.encodeToString(AgentAuthorization.serializer(), value)).commit())
    }

    fun revoke() {
        check(prefs.edit().remove("active").commit())
    }
}
