package com.aliothmoon.maafw.ui.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aliothmoon.maafw.ui.components.MaaButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aliothmoon.maafw.domain.GameTarget
import com.aliothmoon.maafw.domain.RunMode
import com.aliothmoon.maafw.editor.UserTask
import com.aliothmoon.maafw.editor.UserTaskData
import com.aliothmoon.maafw.editor.UserTaskRunPlan
import com.aliothmoon.maafw.editor.UserTaskRunner
import com.aliothmoon.maafw.editor.UserTaskStore
import com.aliothmoon.maafw.project.PiInstaller
import com.aliothmoon.maafw.runner.RunnerCommandResult
import com.aliothmoon.maafw.runner.RunnerPort
import com.aliothmoon.maafw.runner.isBusy
import com.aliothmoon.maafw.settings.AppSettingsGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** “自动任务”页顶部的用户任务入口：列出在编辑页保存的任务并直接运行。 */
@Composable
fun UserTaskAutoSection(
    isActivePage: Boolean,
    modifier: Modifier = Modifier,
) {
    val runnerPort = koinInject<RunnerPort>()
    val settings = koinInject<AppSettingsGateway>()
    val installer = koinInject<PiInstaller>()
    val userTaskRunner = koinInject<UserTaskRunner>()
    val scope = rememberCoroutineScope()
    val store = remember { UserTaskStore() }
    var data by remember { mutableStateOf(UserTaskData()) }
    var show by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val runnerState by runnerPort.state.collectAsStateWithLifecycle()
    val userTaskStatus by userTaskRunner.status.collectAsStateWithLifecycle()
    val busy = runnerState.phase.isBusy

    LaunchedEffect(isActivePage) {
        if (isActivePage) data = store.load()
    }

    fun runTask(task: UserTask) {
        scope.launch {
            val installed = runCatching { withContext(Dispatchers.IO) { installer.ensureInstalled() } }.getOrNull()
            if (installed == null) {
                message = "星铁资源尚未安装"
                return@launch
            }
            if (settings.runMode.value != RunMode.BACKGROUND) {
                runCatching { settings.setRunMode(RunMode.BACKGROUND) }
            }
            val current = store.load()
            val resource = runCatching { store.materializeResource(task, current) }.getOrNull()
            if (resource == null) {
                message = "任务资源生成失败"
                return@launch
            }
            userTaskRunner.start(
                UserTaskRunPlan.runPlan(resource, task.name),
                java.util.UUID.randomUUID().toString(),
            )
            message = "任务已提交"
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("我的任务", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.weight(1f))
        Text("${data.tasks.size} 个", style = MaterialTheme.typography.labelMedium)
        TextButton(onClick = { show = true }) { Text("打开") }
    }

    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text("我的任务") },
            confirmButton = {
                TextButton(onClick = { show = false }) { Text("关闭") }
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (data.tasks.isEmpty()) {
                        Text("还没有用户任务，请到“编辑”页截图创建。")
                    }
                    data.tasks.forEach { task ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(task.name)
                                Text(
                                    "${task.steps.size} 步 · ${GameTarget.fromPackage(task.packageName)?.label ?: task.packageName}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            MaaButton(
                                onClick = { runTask(task) },
                                enabled = !busy,
                            ) { Text("运行") }
                        }
                        HorizontalDivider()
                    }
                    if (message.isNotBlank()) {
                        Text(message, modifier = Modifier.padding(top = 8.dp))
                    }
                    if (userTaskStatus.isNotBlank()) {
                        Text(userTaskStatus, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            },
        )
    }
}
