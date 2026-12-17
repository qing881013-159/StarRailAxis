package com.aliothmoon.maafw.ui.editor

import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aliothmoon.maafw.ai.AiPersona
import com.aliothmoon.maafw.domain.RunMode
import com.aliothmoon.maafw.editor.*
import com.aliothmoon.maafw.privileged.PrivilegedServicePort
import com.aliothmoon.maafw.runner.*
import com.aliothmoon.maafw.settings.AppSettingsGateway
import org.koin.compose.koinInject

/** Pager 回收页面时保留选择与启动归属，不把 Binder 或截图持久化。 */
class EditorWorkspace {
    val store = UserTaskStore()
    val data = mutableStateOf(UserTaskData())
    val selectedTaskId = mutableStateOf<String?>(null)
    val owner = mutableStateOf<Triple<String, String?, String>?>(null)
    private var loaded = false

    fun loadOnce() {
        if (loaded) return
        data.value = store.load()
        selectedTaskId.value = data.value.tasks.firstOrNull()?.id
        loaded = true
    }
}

@Composable
internal fun VirtualCommand(workspace: EditorWorkspace, prompt: String, persona: AiPersona, openEditor: () -> Unit) {
    val runner = koinInject<RunnerPort>()
    val settings = koinInject<AppSettingsGateway>()
    val port = koinInject<PrivilegedServicePort>()
    val preview = koinInject<PreviewPort>()
    val state by runner.state.collectAsStateWithLifecycle()
    val mode by settings.runMode.collectAsStateWithLifecycle()
    val preset by settings.resolutionPreset.collectAsStateWithLifecycle()
    val epoch by preview.surfaceEpoch.collectAsStateWithLifecycle()
    val owner = workspace.owner.value
    val task = workspace.data.value.tasks.firstOrNull { it.id == workspace.selectedTaskId.value }
    if (owner == null || task == null || task.id != owner.second || task.packageName != owner.third ||
        state.phase != RunnerPhase.Running || state.activeExecution?.executionId != owner.first || mode != RunMode.BACKGROUND) {
        androidx.compose.material3.TextButton(onClick = openEditor) {
            androidx.compose.material3.Text("虚拟屏指令 · 去编辑页选任务并启动")
        }
        return
    }
    key(owner, task.id, task.packageName, preset, epoch, persona) {
        var bound by remember { mutableStateOf<EditorVisionSession?>(null) }
        fun stillCurrent() = workspace.owner.value == owner && workspace.selectedTaskId.value == task.id &&
            runner.state.value.activeExecution?.executionId == owner.first && runner.state.value.phase == RunnerPhase.Running &&
            settings.runMode.value == RunMode.BACKGROUND && settings.resolutionPreset.value == preset && preview.surfaceEpoch.value == epoch &&
            workspace.data.value.tasks.any { it.id == task.id && it.packageName == owner.third }
        VisionPanel(enabled = true, initialPrompt = prompt, persona = persona,
            targetLabel = "${task.name} · ${task.packageName}", capture = {
                check(stillCurrent())
                val session = EditorVisionSession(owner.first, owner.third, preset.resolution, runner, settings, port)
                bound = session
                session.capture()
            }, onSave = { steps ->
                check(stillCurrent())
                val data = workspace.data.value
                val updated = data.copy(tasks = data.tasks.map {
                    if (it.id == task.id) it.copy(steps = it.steps + steps) else it
                })
                workspace.store.save(updated)
                workspace.data.value = updated
            }, execute = {
                check(stillCurrent())
                checkNotNull(bound).execute(it)
            })
    }
}
