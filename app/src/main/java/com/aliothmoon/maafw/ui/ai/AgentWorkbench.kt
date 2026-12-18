package com.aliothmoon.maafw.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aliothmoon.maafw.ai.*
import com.aliothmoon.maafw.config.UserConfigurationStore
import com.aliothmoon.maafw.domain.RunConfigurationId
import com.aliothmoon.maafw.privileged.PrivilegedServicePort
import com.aliothmoon.maafw.project.PiInstaller
import com.aliothmoon.maafw.runner.RunKeepAlive
import com.aliothmoon.maafw.runner.RunnerPort
import com.aliothmoon.maafw.schedule.ScheduleAlarmManager
import com.aliothmoon.maafw.schedule.ScheduleStrategyStore
import com.aliothmoon.maafw.schedule.validationErrors
import com.aliothmoon.maafw.settings.AppSettingsGateway
import com.aliothmoon.maafw.ui.editor.EditorWorkspace
import com.aliothmoon.maafw.vision.VisionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.koin.compose.koinInject
import java.util.UUID

@Composable
internal fun AgentWorkbench(workspace: EditorWorkspace, instruction: String, dismiss: () -> Unit) {
    val configurationStore = koinInject<UserConfigurationStore>()
    val runner = koinInject<RunnerPort>()
    val settings = koinInject<AppSettingsGateway>()
    val port = koinInject<PrivilegedServicePort>()
    val installer = koinInject<PiInstaller>()
    val keepAlive = koinInject<RunKeepAlive>()
    val scheduleStore = koinInject<ScheduleStrategyStore>()
    val scheduleAlarms = koinInject<ScheduleAlarmManager>()
    val context = LocalContext.current.applicationContext
    val provider = remember { VisionStore(context) }
    val aiStore = remember { AiStore(context) }
    val authorizations = remember { AgentAuthorizationStore(context) }
    val display = remember(runner, settings, port, installer, keepAlive) { AgentDisplay(runner, settings, port, installer, keepAlive) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(workspace) { workspace.loadOnce() }
    val selected = workspace.data.value.tasks.firstOrNull { it.id == workspace.selectedTaskId.value }
    val target = selected?.packageName.orEmpty()
    val endpoint = runCatching { provider.read().url().toString() }.getOrNull()
    var saved by remember { mutableStateOf(authorizations.read()) }
    val reusable = saved?.takeIf { selected != null && endpoint != null && it.matches(selected.id, target, endpoint) }
    var grantKey by remember(selected?.id, target, reusable) { mutableStateOf(reusable?.capability?.name?.lowercase()) }
    var status by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }

    fun saveAuthorization() {
        val task = selected ?: return
        val mode = grantKey ?: return
        if (job != null || endpoint == null || !provider.read().hasKey) return
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val capability = AgentCapability.valueOf(mode.uppercase())
                val configId = if (capability.needsConfiguration) {
                    val data = configurationStore.data.first()
                    checkNotNull(data.configuration(data.activeConfigurationId)).id.value
                } else null
                check(workspace.selectedTaskId.value == task.id && workspace.data.value.tasks.any { it.id == task.id && it.packageName == target })
                check(provider.read().url().toString() == endpoint)
                val value = AgentAuthorization(task.id, target, endpoint, capability, configId, UUID.randomUUID().toString())
                authorizations.save(value)
                saved = value
                status = "已保存授权。"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = "无法保存授权，请检查目标、配置和 AI 服务。" }
            finally { job = null }
        }
        job?.start()
    }

    fun execute() {
        val task = selected ?: return
        val requested = grantKey ?: return
        val stored = reusable?.takeIf { it.capability.name.equals(requested, true) }
        val composing = requested == "compose"
        if (instruction.isBlank() || target.isBlank() || job != null) return
        if (composing && stored == null) { status = "请先保存组合授权。"; return }
        val base = AgentGrant(target, task.id, null,
            mayCreateTask = requested == "task" || composing,
            mayEditTask = requested == "task" || composing,
            mayCopyConfiguration = requested == "copy" || composing,
            mayStartDisplay = requested in setOf("display", "run") || composing,
            mayRunTask = requested == "run" || composing,
            maySchedule = requested == "schedule",
            maxSteps = aiStore.stepLimit)
        val grant = stored?.grant(aiStore.stepLimit) ?: base
        val snapshot = workspace.data.value
        val selectedId = task.id
        val completed = mutableListOf<String>()
        status = "正在理解指令…"
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val settingsAtStart = provider.read()
                check(settingsAtStart.hasKey)
                val local = configurationStore.data.first()
                val source = local.configuration(local.activeConfigurationId)
                val needsConfiguration = grant.mayCopyConfiguration || grant.maySchedule || requested in setOf("copy", "schedule")
                if (needsConfiguration) checkNotNull(source)
                if (stored?.capability?.needsConfiguration == true) check(source?.id?.value == stored.configurationId)
                val sourceId = if (requested == "copy" || requested == "schedule" || composing) checkNotNull(source).id.value else grant.configurationId
                val finalGrant = if (stored == null) grant.copy(configurationId = sourceId) else grant
                val recipe = buildString {
                    appendLine("Return JSON object only: {\"actions\":[\"ACTION\"]}. Choose action names only; no arguments, operations, steps, package names or multiple action objects.")
                    appendLine("Allowed by local grant: create=${finalGrant.mayCreateTask}, edit=${finalGrant.mayEditTask}, copy=${finalGrant.mayCopyConfiguration}, display=${finalGrant.mayStartDisplay}, run=${finalGrant.mayRunTask}, schedule=${finalGrant.maySchedule}.")
                    appendLine("Possible action names: CREATE_TASK, REPLACE_STEPS, COPY_CONFIGURATION, START_DISPLAY, RUN_TASK${if (finalGrant.maySchedule) ", SCHEDULE_DAILY" else ""}. Return only actions directly required by the user; no assumptions.")
                    appendLine("A run uses a deterministic local WAIT-only template. Copy uses local source configuration ID ${sourceId ?: "none"}. Schedule time is parsed locally from your instruction. No screenshots.")
                }
                val remaining = java.util.concurrent.atomic.AtomicReference<Long?>(null)
                val answer = AiChatClient.propose(provider, settingsAtStart, recipe, instruction, AiMemoryStore(context)) { count, limit ->
                    AiStore(context).recordRemainingQuota(settingsAtStart.url().toString(), count, limit)
                    remaining.set(count?.takeIf { it in 0L..5L })
                }
                fun authorized() = (stored == null || authorizations.read() == stored) && provider.read() == settingsAtStart &&
                    aiStore.stepLimit >= finalGrant.maxSteps && workspace.selectedTaskId.value == selectedId &&
                    workspace.data.value.tasks.any { it.id == selectedId && it.packageName == target }
                check(authorized())
                val actionKinds = AgentPlanDecoder.parseActions(answer, finalGrant)
                var runTask = task
                if (AgentAction.Kind.RUN_TASK in actionKinds) {
                    check(workspace.data.value.tasks.single { it.id == selectedId } == task)
                    runTask = task.copy(steps = AgentAction.fixedRunSteps())
                    display.validateTask(finalGrant, runTask)
                }
                for (kind in actionKinds) {
                    check(authorized())
                    when (kind) {
                        AgentAction.Kind.CREATE_TASK, AgentAction.Kind.REPLACE_STEPS -> {
                            val fixed = if (kind == AgentAction.Kind.CREATE_TASK) {
                                val names = workspace.data.value.tasks.map { it.name }.toSet()
                                AgentAction.dailyTask(uniqueName("Agent 固定等待任务", names))
                            } else AgentAction(AgentAction.Kind.REPLACE_STEPS, steps = AgentAction.dailyTask("template").steps)
                            val updated = AgentEdits.tasks(fixed, finalGrant, workspace.data.value, snapshot)
                            workspace.store.save(updated)
                            workspace.data.value = updated
                            if (kind == AgentAction.Kind.REPLACE_STEPS) {
                                runTask = updated.tasks.single { it.id == selectedId }
                            }
                            completed += if (kind == AgentAction.Kind.CREATE_TASK) "已创建固定等待模板任务。" else "已将当前任务替换为固定等待模板。"
                        }
                        AgentAction.Kind.COPY_CONFIGURATION -> {
                            val id = RunConfigurationId(UUID.randomUUID().toString())
                            val name = uniqueName("Agent 配置副本", local.configurations.map { it.name }.toSet())
                            val copy = AgentAction(AgentAction.Kind.COPY_CONFIGURATION, name = name)
                            val updated = configurationStore.update { current ->
                                check(authorized() && current.activeConfigurationId == local.activeConfigurationId)
                                AgentEdits.copyConfiguration(copy, finalGrant, current, local, id)
                            }
                            check(updated.configuration(id) != null)
                            completed += "已复制配置「$name」。"
                        }
                        AgentAction.Kind.START_DISPLAY -> {
                            completed += display.verify(finalGrant, workspace.store, ::authorized)
                        }
                        AgentAction.Kind.RUN_TASK -> {
                            display.validateTask(finalGrant, runTask)
                            completed += display.execute(finalGrant, runTask, workspace.store) {
                                authorized() && workspace.data.value.tasks.singleOrNull { it.id == selectedId }?.packageName == target
                            }
                        }
                        AgentAction.Kind.SCHEDULE_DAILY -> {
                            val time = parseDailyTime(instruction) ?: error("指令里没有可解析的每天时间，请写如“每天 8 点”或“每天 08:15”。")
                            val configId = checkNotNull(finalGrant.configurationId) { "请先在任务页选择要定时运行的配置。" }
                            val configKey = RunConfigurationId(configId)
                            val config = checkNotNull(local.configuration(configKey)) { "要定时的配置已不存在。" }
                            val strategy = agentDailyStrategy(config, time)
                            require(strategy.validationErrors.isEmpty())
                            val live = configurationStore.data.first()
                            check(live.activeConfigurationId == local.activeConfigurationId) {
                                "当前配置已切换，请重新发起定时任务。"
                            }
                            check(live.configuration(configKey) == config) {
                                "配置内容已变化，请重新发起定时任务。"
                            }
                            check(authorized()) { "授权已失效或目标已变化，未创建定时任务。" }
                            withTimeout(10_000) { scheduleStore.isLoaded.first { it } }
                            // 等待规则表读出期间用户仍可能撤销授权或改动配置，写入前再读一次最新值。
                            check(authorized()) { "授权已失效或目标已变化，未创建定时任务。" }
                            val latest = configurationStore.data.first()
                            check(latest.activeConfigurationId == local.activeConfigurationId &&
                                latest.configuration(configKey) == config) {
                                "配置内容已变化，请重新发起定时任务。"
                            }
                            if (!scheduleStore.addIfAbsent(strategy)) {
                                completed += "已存在相同的每日定时「${strategy.name}」。"
                            } else {
                                scheduleAlarms.scheduleNext(strategy)
                                val suffix = if (scheduleAlarms.canScheduleExact()) "" else "；未授予精确闹钟权限，触发可能延迟"
                                completed += "已创建每日定时「${strategy.name}」，本地时间 $time$suffix。"
                            }
                        }
                    }
                }
                status = completed.joinToString("\n").ifBlank { "无需执行操作。" }
                remaining.get()?.let { status += "\n服务商请求余量：$it（非账户余额）" }
            } catch (e: CancellationException) {
                status = (completed + "已请求停止，已完成的保存不会回滚。").joinToString("\n")
                throw e
            } catch (e: AiProviderQuotaError) { status = e.message.orEmpty() }
            catch (e: AiRequestLimitReached) { status = e.message.orEmpty() }
            catch (e: IllegalArgumentException) {
                status = (completed + (e.message?.takeIf { it.isNotBlank() }?.let { "失败：$it" } ?: "参数不合法，已停止。")).joinToString("\n")
            }
            catch (e: IllegalStateException) {
                status = (completed + (e.message?.takeIf { it.isNotBlank() }?.let { "失败：$it" } ?: "当前状态不允许该操作，已停止。")).joinToString("\n")
            }
            catch (_: Exception) { status = (completed + "未完成剩余操作；请检查目标、授权和 AI 服务。").joinToString("\n") }
            finally { job = null }
        }
        job?.start()
    }

    AlertDialog(onDismissRequest = { if (job == null) dismiss() }, title = { Text("Agent · 任务与配置") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("目标：${selected?.name ?: "未选择编辑任务"}（${target.ifBlank { "未选应用" }}）")
            Text(instruction.ifBlank { "授权管理" })
            Text("指令允许模型选择本地固定操作；操作步骤、配置源、目标包和运行时长由本机控制。不会自动发截图。")
            if (saved != null) {
                Text(if (reusable != null) "已保存授权：${saved?.capability}" else "已保存授权不匹配当前目标或服务")
                TextButton(onClick = { job?.cancel(); authorizations.revoke(); saved = null; grantKey = null; status = "已撤销授权。" }) { Text("撤销授权并停止") }
            }
            TextButton(enabled = job == null && grantKey != null && target.isNotBlank() && endpoint != null, onClick = ::saveAuthorization) { Text("保存选定授权") }
            TextButton(enabled = job == null && target.isNotBlank(), onClick = { grantKey = "task" }) { Text("授权创建／编辑固定模板任务") }
            TextButton(enabled = job == null && target.isNotBlank(), onClick = { grantKey = "copy" }) { Text("授权复制当前配置") }
            TextButton(enabled = job == null && target.isNotBlank(), onClick = { grantKey = "display" }) { Text("授权验证后台虚拟屏") }
            TextButton(enabled = job == null && target.isNotBlank(), onClick = { grantKey = "run" }) { Text("授权运行固定模板") }
            TextButton(enabled = job == null && target.isNotBlank(), onClick = { grantKey = "compose" }) { Text("组合授权：任务、配置和后台运行") }
            TextButton(enabled = job == null && target.isNotBlank(), onClick = { grantKey = "schedule" }) { Text("授权设置每日定时") }
            if (status.isNotBlank()) Text(status)
        } },
        confirmButton = { if (instruction.isNotBlank()) TextButton(enabled = job == null && grantKey != null, onClick = ::execute) { Text("执行指令") } },
        dismissButton = { TextButton(onClick = { if (job == null) dismiss() else job?.cancel() }) { Text(if (job == null) "关闭" else "停止") } })
}

private fun uniqueName(base: String, existing: Set<String>): String {
    if (base !in existing) return base
    var n = 2
    while ("$base $n" in existing) n++
    return "$base $n"
}
