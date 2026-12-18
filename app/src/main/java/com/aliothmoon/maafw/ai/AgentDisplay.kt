package com.aliothmoon.maafw.ai

import com.aliothmoon.maafw.domain.RunMode
import com.aliothmoon.maafw.editor.UserStep
import com.aliothmoon.maafw.editor.UserStepType
import com.aliothmoon.maafw.editor.UserTask
import com.aliothmoon.maafw.editor.UserTaskRunPlan
import com.aliothmoon.maafw.editor.UserTaskStore
import com.aliothmoon.maafw.privileged.PrivilegedServicePort
import com.aliothmoon.maafw.privileged.callWithTimeout
import com.aliothmoon.maafw.project.PiInstaller
import com.aliothmoon.maafw.runner.*
import com.aliothmoon.maafw.settings.AppSettingsGateway
import com.aliothmoon.maafw.ui.editor.EditorVisionSession
import kotlinx.coroutines.*
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/** A short, target-bound virtual display session. Does not share captures or inject input. */
internal class AgentDisplay(
    private val runner: RunnerPort,
    private val settings: AppSettingsGateway,
    private val port: PrivilegedServicePort,
    private val installer: PiInstaller,
    private val keepAlive: RunKeepAlive,
) {
    suspend fun verify(grant: AgentGrant, store: UserTaskStore, stillAuthorized: () -> Boolean): String =
        run(grant, store, stillAuthorized) { _, displayId, _ ->
            "已核验目标 ${grant.targetPackage} 出现在后台虚拟屏（ID $displayId）。本次仅验证启动，未执行操作步骤。"
        }

    fun validateTask(grant: AgentGrant, task: UserTask) {
        require(grant.mayRunTask && task.id == grant.taskId && task.packageName == grant.targetPackage)
        require(task.steps.size in 1..grant.maxSteps && task.steps.all { it.condition == null && it.type in SIMPLE_STEPS })
        require(task.steps.all {
            when (it.type) {
                UserStepType.WAIT -> it.waitMs in 100L..5000L
                UserStepType.SWIPE -> it.durationMs in 100L..2000L
                UserStepType.CLICK_POINT -> true
                else -> false
            }
        })
        require(task.steps.sumOf { when (it.type) {
            UserStepType.WAIT -> it.waitMs
            UserStepType.SWIPE -> it.durationMs
            else -> 60L
        } } <= 15_000L)
    }

    suspend fun execute(grant: AgentGrant, task: UserTask, store: UserTaskStore, stillAuthorized: () -> Boolean): String {
        validateTask(grant, task)
        return run(grant, store, stillAuthorized) { executionId, displayId, resolution ->
            val session = EditorVisionSession(executionId, grant.targetPackage, resolution, runner, settings, port)
            withTimeout(20.seconds) {
                session.bind(displayId)
                task.steps.forEach { step -> check(stillAuthorized()); session.execute(step) }
                check(stillAuthorized())
                session.verifyBinding()
            }
            "已在 ${grant.targetPackage} 的后台虚拟屏完成 ${task.steps.size} 步（执行 ID $executionId）。未验证游戏内目标是否达成。"
        }
    }

    private suspend fun run(grant: AgentGrant, store: UserTaskStore, stillAuthorized: () -> Boolean,
                            operation: suspend (String, Int, DisplayResolution) -> String): String {
        check(grant.mayStartDisplay && stillAuthorized())
        check(settings.runMode.value == RunMode.BACKGROUND) { "请先开启后台运行模式。" }
        check(!runner.state.value.phase.isBusy) { "已有任务运行，本次未启动。" }
        val resolution = settings.resolutionPreset.value.resolution
        val executionId = "agent-${UUID.randomUUID()}"
        val task = UserTask(id = executionId, name = "Agent 虚拟屏会话", packageName = grant.targetPackage,
            steps = listOf(UserStep(type = UserStepType.WAIT, waitMs = 45_000)))
        try {
            val displayId = withTimeoutOrNull(30.seconds) {
                val resource = withContext(Dispatchers.IO) {
                    installer.ensureInstalled()
                    store.materializeResource(task, store.load(), resolution)
                }
                check(stillAuthorized())
                val plan = UserTaskRunPlan.runPlan(resource, task.name).copy(backgroundOnly = true)
                check(runner.start(plan, executionId) is RunnerCommandResult.Accepted) { "运行器未接受启动。" }
                keepAlive.start()
                var display = -1
                while (display <= 0) {
                    check(stillAuthorized() && settings.runMode.value == RunMode.BACKGROUND)
                    val state = runner.state.value
                    check(state.phase == RunnerPhase.Running && state.activeExecution?.executionId == executionId) {
                        "本次运行已结束，未验证到虚拟屏。"
                    }
                    display = port.callWithTimeout(2.seconds) { it.editorDisplay(grant.targetPackage) } ?: -1
                    if (display <= 0) delay(250)
                }
                check(stillAuthorized() && runner.state.value.activeExecution?.executionId == executionId)
                display
            } ?: error("虚拟屏验证超时。")
            return operation(executionId, displayId, resolution)
        } finally {
            withContext(NonCancellable) { runner.stopExecution(executionId) }
        }
    }

    private companion object {
        val SIMPLE_STEPS = setOf(UserStepType.WAIT, UserStepType.CLICK_POINT, UserStepType.SWIPE)
    }
}
