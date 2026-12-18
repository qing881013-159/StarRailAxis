package com.aliothmoon.maafw.ui.ai

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.AlertDialog
import com.aliothmoon.maafw.ui.editor.EditorWorkspace
import com.aliothmoon.maafw.ui.editor.VirtualCommand
import com.aliothmoon.maafw.ai.AiStore
import com.aliothmoon.maafw.ai.AiMemoryStore
import com.aliothmoon.maafw.ai.AiModelsApi
import com.aliothmoon.maafw.ai.retryTurn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aliothmoon.maafw.ui.components.MaaButton
import com.aliothmoon.maafw.ui.components.MaaOutlinedButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aliothmoon.maafw.ai.AiPersona
import com.aliothmoon.maafw.ai.AiRole
import com.aliothmoon.maafw.ai.AiViewModel
import com.aliothmoon.maafw.ai.AiChatClient
import com.aliothmoon.maafw.vision.VisionStore
import com.aliothmoon.maafw.vision.VisionSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiScreen(
    workspace: EditorWorkspace,
    visible: Boolean,
    openEditor: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AiViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val active = state.sessions.firstOrNull { it.id == state.activeSessionId }
    val messages = active?.messages.orEmpty()

    var input by androidx.compose.runtime.saveable.rememberSaveable(active?.id) { mutableStateOf("") }
    var personaMenu by remember { mutableStateOf(false) }
    var sessionMenu by remember { mutableStateOf(false) }
    var modelsMenu by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var memoryDialog by remember { mutableStateOf(false) }
    var agentInstruction by remember { mutableStateOf<String?>(null) }
    if (visible) agentInstruction?.let { instruction ->
        AgentWorkbench(workspace, instruction) { agentInstruction = null }
    }

    var destructive by remember(active?.id) { mutableStateOf("") }
    val store = remember { VisionStore(context.applicationContext) }
    var provider by remember { mutableStateOf(store.read()) }
    if (memoryDialog) {
        val memory = remember(provider.endpoint) { AiMemoryStore(context, provider.url().toString()) }
        AgentMemoryDialog(memory) { memoryDialog = false }
    }
    var discoveredModels by remember(provider.endpoint, provider.hasKey) { mutableStateOf<List<String>>(emptyList()) }
    var modelStatus by remember(provider.endpoint, provider.hasKey) { mutableStateOf("") }
    var modelBusy by remember { mutableStateOf(false) }
    LaunchedEffect(visible, settingsOpen) {
        if (visible) { provider = store.read(); viewModel.refreshConfig() }
    }
    LaunchedEffect(active?.id, messages.lastOrNull()?.id) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(active?.title ?: "AI 助手", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${state.persona.title} · ${state.persona.subtitle}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                },
                actions = {
                    // 右上角功能按键：人格 Skill 切换
                    IconButton(onClick = { personaMenu = true }) {
                        Icon(Icons.Filled.Person, contentDescription = "切换人格")
                    }
                    DropdownMenu(expanded = personaMenu, onDismissRequest = { personaMenu = false }) {
                        AiPersona.entries.forEach { persona ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(persona.title)
                                        Text(persona.subtitle, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                                onClick = { viewModel.setPersona(persona); personaMenu = false },
                                trailingIcon = { if (persona == state.persona) Icon(Icons.Filled.Person, null) },
                            )
                        }
                    }
                    // 会话与设置菜单
                    IconButton(onClick = {
                        if (!provider.hasKey) { modelStatus = "请先配置 API Key" }
                        else if (!modelBusy) {
                            modelBusy = true; modelStatus = "正在读取模型列表…"
                            scope.launch {
                                try {
                                    val snapshot = provider
                                    val ids = AiModelsApi.discover(store, snapshot)
                                    if (provider != snapshot || store.read() != snapshot) return@launch
                                    discoveredModels = ids
                                    modelsMenu = true
                                    modelStatus = "读取到 ${ids.size} 个模型"
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: com.aliothmoon.maafw.ai.AiRequestLimitReached) { modelStatus = e.message.orEmpty() }
                                catch (_: Exception) { modelStatus = "无法读取模型列表，可在设置中手动填写。" }
                                finally { modelBusy = false }
                            }
                        } else modelsMenu = true
                    }) { Icon(Icons.Filled.Refresh, contentDescription = "自动识别模型") }
                    DropdownMenu(expanded = modelsMenu, onDismissRequest = { modelsMenu = false }) {
                        discoveredModels.forEach { id -> DropdownMenuItem(text = { Text(id) }, onClick = {
                            val draft = com.aliothmoon.maafw.vision.VisionSettings(provider.endpoint, id, provider.hasKey)
                            scope.launch { runCatching { withContext(Dispatchers.IO) { store.save(draft, "") }; provider = store.read(); viewModel.refreshConfig(); modelStatus = "模型已切换" }
                                .onFailure { modelStatus = "切换失败：请确认服务密钥仍属于此地址。" } }
                            modelsMenu = false
                        }) }
                    }
                    if (modelStatus.isNotBlank()) Text(modelStatus, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconButton(onClick = { sessionMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "会话与设置")
                    }
                    DropdownMenu(expanded = sessionMenu, onDismissRequest = { sessionMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("新建对话") },
                            leadingIcon = { Icon(Icons.Filled.Add, null) },
                            onClick = { viewModel.newSession(); sessionMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("清空当前对话") },
                            leadingIcon = { Icon(Icons.Filled.DeleteSweep, null) },
                            enabled = messages.isNotEmpty(),
                            onClick = { destructive = "清空"; sessionMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("删除当前对话") }, enabled = active != null,
                            onClick = { destructive = "删除"; sessionMenu = false },
                        )
                        DropdownMenuItem(text = { Text("Agent 授权") },
                            onClick = { sessionMenu = false; agentInstruction = "" })
                        DropdownMenuItem(text = { Text("Agent 记忆") },
                            onClick = { sessionMenu = false; memoryDialog = true })
                        DropdownMenuItem(
                            text = { Text("AI 设置") },
                            leadingIcon = { Icon(Icons.Filled.Settings, null) },
                            onClick = { sessionMenu = false; settingsOpen = true },
                        )
                        if (state.sessions.size > 1) {
                            HorizontalDivider()
                            state.sessions.forEach { session ->
                                DropdownMenuItem(
                                    text = { Text(session.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = { viewModel.selectSession(session.id); sessionMenu = false },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth()) {
                if (visible && !state.generating && !state.needsConfig) {
                    val previous = messages.lastOrNull { it.role == AiRole.USER }?.content.orEmpty()
                    val fallback = if (active?.endpoint == provider.url().toString()) previous else ""
                    TextButton(enabled = input.isNotBlank(), onClick = { agentInstruction = input.trim() }) { Text("交给 Agent") }
                    TextButton(enabled = input.isNotBlank() && input.length <= 240, onClick = {
                        val memory = AiMemoryStore(context, provider.url().toString())
                        val accepted = memory.remember(input.removePrefix("记住：").removePrefix("记住 "))
                        if (accepted) input = ""
                    }) { Text("记住这条") }
                    VirtualCommand(workspace, input.trim().ifEmpty { fallback }, state.persona, openEditor)
                }
                ChatInputBar(
                    generating = state.generating,
                    needsConfig = state.needsConfig,
                    value = input,
                    onValueChange = { input = it },
                    onSend = { if (viewModel.send(input)) input = "" else settingsOpen = true },
                    onStop = { viewModel.stop() },
                    onOpenSettings = { settingsOpen = true },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            state.notice?.takeIf(String::isNotBlank)?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.error) }
            if (state.sessions.isEmpty() || messages.isEmpty()) {
                EmptyChat(
                    persona = state.persona,
                    needsConfig = state.needsConfig,
                    onOpenSettings = { settingsOpen = true },
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(messages, key = { it.id }) { message ->
                        MessageBubble(
                            role = message.role,
                            content = message.content,
                            failed = !state.generating && message.id == messages.lastOrNull()?.id &&
                                active?.retryTurn() != null && provider.hasKey && active.endpoint == provider.url().toString(),
                            onRetry = { viewModel.retry() },
                        )
                    }
                    if (state.generating) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("${state.persona.title} 正在回复…", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    if (destructive.isNotEmpty() && active != null) {
        AlertDialog(onDismissRequest = { destructive = "" }, title = { Text("$destructive“${active.title}”？") },
            text = { Text("当前请求会停止，对话内容无法恢复。") },
            confirmButton = { TextButton(onClick = {
                if (destructive == "删除") viewModel.deleteSession(active.id) else viewModel.clearActiveSession()
                input = ""
                destructive = ""
            }) { Text(destructive) } },
            dismissButton = { TextButton(onClick = { destructive = "" }) { Text("取消") } })
    }
    if (settingsOpen) {
        AiSettingsDialog(store, state.contextTurns, viewModel::setContextTurns) {
            settingsOpen = false
            viewModel.refreshConfig()
        }
    }
}

@Composable
private fun EmptyChat(persona: AiPersona, needsConfig: Boolean, onOpenSettings: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(persona.title, style = MaterialTheme.typography.headlineSmall)
        Text(persona.subtitle, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(12.dp))
        Text(
            if (needsConfig) "首次使用请先配置 AI 服务，然后就可以和 ${persona.title} 对话、下达任务了。"
            else "发送文字可规划每日与体力分配。要操作画面，请输入目标后点「虚拟屏指令」，逐轮确认。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (needsConfig) {
            Spacer(Modifier.size(16.dp))
            MaaButton(onClick = onOpenSettings) { Text("配置 AI 服务") }
        }
    }
}

@Composable
private fun MessageBubble(role: AiRole, content: String, failed: Boolean, onRetry: () -> Unit) {
    val isUser = role == AiRole.USER
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
        Surface(
            modifier = Modifier.widthIn(max = 320.dp),
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp,
            ),
            color = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                // 模型输出是纯文本；不自动加载链接、远程图片或本地文件。
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(content, style = MaterialTheme.typography.bodyMedium)
                }
                if (failed) {
                    Spacer(Modifier.size(6.dp))
                    TextButton(onClick = onRetry) {
                        Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("重试")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatInputBar(
    generating: Boolean,
    needsConfig: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.fillMaxWidth().imePadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (needsConfig) {
                TextButton(onClick = onOpenSettings) {
                    Icon(Icons.Filled.Settings, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("未配置 AI 服务，点此设置")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { if (it.length <= 4000) onValueChange(it) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("给 AI 下达指令，如「帮我打今天的每日」") },
                    maxLines = 5,
                )
                Spacer(Modifier.width(8.dp))
                if (generating) {
                    IconButton(onClick = onStop) {
                        Icon(Icons.Filled.Stop, contentDescription = "停止生成")
                    }
                } else {
                    IconButton(onClick = onSend, enabled = value.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
                    }
                }
            }
        }
    }
}

@Composable
private fun AiSettingsDialog(store: VisionStore, contextTurns: Int, setTurns: (Int) -> Unit, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val chat = remember { AiStore(context) }
    val saved = remember { store.read() }
    val scope = rememberCoroutineScope()
    var endpoint by remember { mutableStateOf(saved.endpoint) }
    var model by remember { mutableStateOf(saved.model) }
    var secret by remember { mutableStateOf("") }
    var turns by remember { mutableStateOf(contextTurns) }
    var limit by remember { mutableStateOf(chat.stepLimit) }
    var dailyLimit by remember { mutableStateOf(chat.dailyRequestLimit) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var clearing by remember { mutableStateOf(false) }
    fun submit(test: Boolean, clear: Boolean = false) {
        if (busy) return
        busy = true
        val config = VisionSettings(endpoint.trim(), model.trim(), true)
        val key = secret.trim()
        result = if (test) "正在测试…" else "正在更新…"
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    when {
                        clear -> store.clear()
                        test -> AiChatClient.test(store, config, key)
                        else -> store.save(config, key)
                    }
                }
                if (test) result = "连接成功，点击保存后生效。" else {
                    if (!clear) { setTurns(turns); chat.stepLimit = limit; chat.dailyRequestLimit = dailyLimit }
                    secret = ""
                    close()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                result = when {
                    clear -> "清除失败，请重试。"
                    test -> "测试失败，请核对完整地址、模型、密钥和网络。"
                    else -> "保存失败，请检查配置。更换地址须重新输入密钥。"
                }
            } finally { busy = false }
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) close() },
        properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn)) {
        Surface(shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AI 服务设置", style = MaterialTheme.typography.titleLarge)
                Text("聊天和识图共用配置。密钥由 Android Keystore 加密；更换地址须重填，下次发送将新建对话。",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(endpoint, { if (it.length <= 512) { endpoint = it; result = "" } },
                    enabled = !busy, singleLine = true, label = { Text("完整 HTTPS Chat Completions 地址") })
                OutlinedTextField(model, { if (it.length <= 128) { model = it; result = "" } },
                    enabled = !busy, singleLine = true, label = { Text("模型") })
                OutlinedTextField(secret, { if (it.length <= 2048) { secret = it; result = "" } },
                    enabled = !busy, singleLine = true, label = { Text(if (saved.hasKey) "API Key（原地址可留空）" else "API Key") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                Counter("上下文轮数", turns, 50, !busy) { turns = it }
                Counter("每轮动作上限", limit, 8, !busy) { limit = it }
                Counter("每日请求上限", dailyLimit, 10000, !busy) { dailyLimit = it }
                Text("默认协议：OpenAI Chat Completions。模型自动识别仅适用于提供 /v1/models 的服务。", style = MaterialTheme.typography.bodySmall)
                Text("本地每日请求：${chat.usageToday()} / $dailyLimit；${chat.providerQuotaNotice(runCatching { saved.copy(endpoint = endpoint.trim()).url().toString() }.getOrDefault(""))}", style = MaterialTheme.typography.bodySmall)
                Text("每次外发截图均需确认；动作总时长最多 15 秒，执行超时 20 秒。", style = MaterialTheme.typography.bodySmall)
                if (result.isNotBlank()) Text(result)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MaaButton(enabled = !busy, onClick = { submit(false) }) { Text("保存") }
                    MaaOutlinedButton(enabled = !busy, onClick = { submit(true) }) { Text("测试连接") }
                }
                if (saved.hasKey) TextButton(enabled = !busy, onClick = {
                    if (clearing) submit(false, true) else clearing = true
                }) { Text(if (clearing) "再次点击确认清除" else "清除配置和密钥") }
                TextButton(enabled = !busy, onClick = close) { Text("取消") }
            }
        }
    }
}

@Composable
private fun Counter(label: String, value: Int, max: Int, enabled: Boolean, update: (Int) -> Unit) {
    val step = if (max > 100) 10 else 1
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label：$value", Modifier.weight(1f))
        TextButton(enabled = enabled && value > 1, onClick = { update((value - step).coerceAtLeast(1)) }) { Text("−") }
        TextButton(enabled = enabled && value < max, onClick = { update((value + step).coerceAtMost(max)) }) { Text("+") }
    }
}
