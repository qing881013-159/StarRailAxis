package com.aliothmoon.maafw.ui.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.aliothmoon.maafw.editor.UserStep
import com.aliothmoon.maafw.editor.UserStepType
import com.aliothmoon.maafw.vision.VisionClient
import com.aliothmoon.maafw.vision.VisionFrame
import com.aliothmoon.maafw.vision.VisionPlan
import com.aliothmoon.maafw.vision.VisionSettings
import com.aliothmoon.maafw.vision.VisionStore
import com.aliothmoon.maafw.ui.components.MaaButton
import com.aliothmoon.maafw.ui.components.MaaOutlinedButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.coroutineContext

@Composable
internal fun VisionPanel(
    enabled: Boolean,
    capture: suspend () -> ByteArray?,
    onSave: (List<UserStep>) -> Unit,
    execute: suspend (UserStep) -> Unit,
    initialPrompt: String = "",
    persona: com.aliothmoon.maafw.ai.AiPersona? = null,
    targetLabel: String = "",
) {
    var open by remember { mutableStateOf(false) }
    MaaOutlinedButton(onClick = { open = true }) { Text(if (persona == null) "AI 识图" else "虚拟屏指令 · 截图预览") }
    if (!open) return
    val context = LocalContext.current.applicationContext
    val store = remember { VisionStore(context) }
    var settings by remember { mutableStateOf(store.read()) }
    var editing by remember { mutableStateOf(!settings.hasKey) }
    val limit = remember { com.aliothmoon.maafw.ai.AiStore(context).stepLimit }
    var prompt by remember { mutableStateOf(initialPrompt.takeIf { it.length <= 1000 }.orEmpty()) }
    var frame by remember { mutableStateOf<VisionFrame?>(null) }
    var preview by remember { mutableStateOf<VisionPlan?>(null) }
    var status by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val currentExecute by rememberUpdatedState(execute)
    val currentEnabled by rememberUpdatedState(enabled)
    val idle = job == null

    fun runAction(label: String, failure: String, block: suspend () -> Unit) {
        if (job != null) return
        status = label
        job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                withTimeout(35_000) { block() }
            } catch (_: TimeoutCancellationException) {
                status = "超时，已停止后续操作"
            } catch (e: CancellationException) {
                status = "已取消后续操作"
                throw e
            } catch (_: Exception) {
                status = failure
            } finally {
                job = null
            }
        }
        job?.start()
    }

    LaunchedEffect(enabled) {
        if (!enabled && !editing) {
            job?.cancel()
            frame = null
            preview = null
        }
    }
    Dialog(onDismissRequest = { if (idle) open = false else job?.cancel() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AI 识图 · 仅限当前虚拟屏 · 最多 $limit 步")
                if (targetLabel.isNotBlank()) Text(targetLabel)
                if (initialPrompt.length > 1000) Text("请将指令缩短到 1000 字以内后再截图。")
                val shot = frame
                val plan = preview
                if (editing) {
                    key(settings) {
                        VisionConfig(settings, idle, save = { config, secret ->
                            runAction("保存中…", "保存失败，请检查完整 HTTPS 地址、模型和密钥，或清除后重试") {
                                withContext(Dispatchers.IO) { store.save(config, secret) }
                                settings = store.read()
                                editing = false
                                status = "已保存配置"
                            }
                        }, clear = {
                            runAction("正在清除…", "清除失败，请重试") {
                                withContext(Dispatchers.IO) { store.clear() }
                                settings = store.read()
                                status = "已清除配置和密钥"
                            }
                        })
                    }
                } else if (shot == null && plan == null && idle) {
                    Text("${settings.model} · ${settings.url().host}")
                    TextButton(onClick = { editing = true; status = "" }) { Text("配置视觉 API") }
                    OutlinedTextField(prompt, { if (it.length <= 1000) prompt = it },
                        label = { Text("目标（最多 1000 字符）") }, modifier = Modifier.fillMaxWidth())
                    if (!enabled) Text("请先启动虚拟屏并选择任务")
                    MaaButton(enabled = enabled && prompt.isNotBlank(), onClick = {
                        runAction("本地截图中…", "截图失败，请检查虚拟屏和图片大小") {
                            frame = VisionClient.prepare(checkNotNull(capture()))
                            status = ""
                        }
                    }) { Text("截图并检查") }
                } else if (shot != null && idle) {
                    Image(shot.image.asImageBitmap(), "本次待发送截图",
                        Modifier.fillMaxWidth().heightIn(max = 260.dp))
                    Text("将向以下服务发送上方整张截图和目标，仅限本次。请确认不含隐私、账号或支付信息。")
                    Text(settings.url().toString())
                    Text("模型：${settings.model}\n目标：$prompt")
                    MaaButton(enabled = enabled, onClick = {
                        frame = null
                        runAction("正在识图…", "请求失败或没有合规步骤，请检查配置、目标与截图") {
                            check(store.read() == settings)
                            preview = VisionClient.request(store, settings, prompt, shot, limit,
                                persona?.let { "${it.title} · ${it.subtitle}" } ?: "任务助手")
                            status = ""
                        }
                    }) { Text("同意本次发送") }
                } else if (plan != null && idle) {
                    Text("动作预览 · 坐标从左上角起，范围 0–1。模型可能误判，请核对当前画面，勿执行涉及支付、授权等敏感操作。")
                    plan.steps.forEachIndexed { index, step -> Text("${index + 1}. ${step.describe()}") }
                    MaaButton(enabled = enabled, onClick = {
                        preview = null
                        try {
                            onSave(plan.steps)
                            status = "已保存 ${plan.steps.size} 步，可在编辑页查看和设置执行条件。"
                        } catch (_: Exception) {
                            status = "任务已变更或写入失败，请重新检查。"
                        }
                    }) { Text("确认保存到任务（不执行）") }
                    MaaOutlinedButton(enabled = enabled, onClick = {
                        preview = null
                        runAction("正在执行本轮动作…", "执行中断，请检查当前画面") {
                            withTimeout(20_000) {
                                for (step in plan.steps) {
                                    coroutineContext.ensureActive()
                                    check(currentEnabled)
                                    currentExecute(step)
                                }
                            }
                            status = "本轮结束，可再次截图继续识别"
                        }
                    }) { Text("确认执行本轮 ${plan.steps.size} 步（不保存）") }
                }
                if (status.isNotBlank()) Text(status)
                Row {
                    if (idle && (shot != null || plan != null)) {
                        TextButton(onClick = { frame = null; preview = null; status = "" }) { Text("丢弃并返回") }
                    }
                    if (idle && editing && settings.hasKey) {
                        TextButton(onClick = { editing = false; status = "" }) { Text("返回") }
                    }
                    TextButton(onClick = { if (idle) open = false else job?.cancel() }) {
                        Text(if (idle) "关闭" else "取消后续操作")
                    }
                }
            }
        }
    }
}

@Composable
private fun VisionConfig(settings: VisionSettings, idle: Boolean, save: (VisionSettings, String) -> Unit, clear: () -> Unit) {
    var endpoint by remember { mutableStateOf(settings.endpoint) }
    var model by remember { mutableStateOf(settings.model) }
    var secret by remember { mutableStateOf("") }
    Text("OpenAI 兼容视觉服务 · 请仅使用可信服务。密钥由 Android Keystore 加密，变更地址须重新输入。")
    OutlinedTextField(endpoint, { if (it.length <= 512) endpoint = it }, enabled = idle,
        singleLine = true, label = { Text("完整 HTTPS Chat Completions 地址") })
    OutlinedTextField(model, { if (it.length <= 128) model = it }, enabled = idle,
        singleLine = true, label = { Text("视觉模型") })
    OutlinedTextField(secret, { if (it.length <= 2048) secret = it }, enabled = idle,
        singleLine = true, label = { Text(if (settings.hasKey) "API Key（留空保留）" else "API Key") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation())
    MaaButton(enabled = idle, onClick = {
        save(VisionSettings(endpoint.trim(), model.trim(), true), secret.trim())
        secret = ""
    }) { Text("保存配置") }
    if (settings.hasKey) TextButton(enabled = idle, onClick = clear) { Text("清除配置和密钥") }
}

private fun UserStep.describe() = when (type) {
    UserStepType.CLICK_POINT -> "点击 ($fromX, $fromY)"
    UserStepType.WAIT -> "等待 $waitMs ms"
    UserStepType.SWIPE -> "滑动 ($fromX, $fromY) → ($toX, $toY)，$durationMs ms"
    else -> error("非视觉动作")
}
