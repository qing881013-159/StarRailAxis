package com.aliothmoon.maafw.editor

import com.aliothmoon.maafw.privileged.PrivilegedServicePort
import com.aliothmoon.maafw.privileged.callWithTimeout
import com.aliothmoon.maafw.domain.RunMode
import com.aliothmoon.maafw.runner.RunKeepAlive
import com.aliothmoon.maafw.runner.RunPlan
import com.aliothmoon.maafw.runner.RunnerCommandResult
import com.aliothmoon.maafw.runner.RunnerPort
import com.aliothmoon.maafw.runner.isBusy
import com.aliothmoon.maafw.settings.AppSettingsGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * 自定义用户任务的执行封装。
 *
 * 和 PI 任务不同，用户任务不走 RunLauncher 的 hooks；因此这里在任务结束或手动停止后
 * 主动关闭目标应用并销毁虚拟屏，避免界面关闭后特权进程仍保留一个后台游戏。
 */
class UserTaskRunner(
    private val runnerPort: RunnerPort,
    private val servicePort: PrivilegedServicePort,
    private val keepAlive: RunKeepAlive,
    private val settings: AppSettingsGateway,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    fun start(plan: RunPlan, executionId: String) {
        scope.launch {
            val result = runCatching { runnerPort.start(plan, executionId) }
                .getOrElse {
                    _status.value = "启动失败"
                    return@launch
                }
            if (result !is RunnerCommandResult.Accepted) {
                _status.value = "启动失败"
                return@launch
            }
            _status.value = "任务已开始"
            keepAlive.start()
            if (settings.runMode.value == RunMode.BACKGROUND && settings.runScreenOff.value) {
                runCatching {
                    servicePort.callWithTimeout(8.seconds) { it.setDisplayPowerSync(false) }
                }
            }
            runnerPort.state.first { !it.phase.isBusy }
            cleanup()
            _status.value = "任务结束"
        }
    }

    suspend fun stopCurrent() {
        runCatching { runnerPort.stop() }
        withTimeoutOrNull(10.seconds) {
            runnerPort.state.first { !it.phase.isBusy }
        }
        cleanup()
        _status.value = "任务已停止"
    }

    private suspend fun cleanup() {
        runCatching { servicePort.callWithTimeout(8.seconds) { it.stopTargetApp() } }
        runCatching { servicePort.callWithTimeout(8.seconds) { it.stopVirtualDisplay() } }
    }
}
