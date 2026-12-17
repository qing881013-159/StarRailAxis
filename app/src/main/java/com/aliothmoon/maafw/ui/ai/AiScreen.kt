package com.aliothmoon.maafw.ui.ai

import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aliothmoon.maafw.ai.AiPersona
import com.aliothmoon.maafw.ai.AiRole
import com.aliothmoon.maafw.ai.AiViewModel
import com.aliothmoon.maafw.vision.VisionStore
import com.aliothmoon.maafw.vision.VisionSettings
import com.aliothmoon.maafw.ui.components.MaaMarkdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiScreen(
    modifier: Modifier = Modifier,
    viewModel: AiViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val active = state.sessions.firstOrNull { it.id == state.activeSessionId }
    val messages = active?.messages.orEmpty()

    var input by remember { mutableStateOf("") }
    var personaMenu by remember { mutableStateOf(false) }
    var sessionMenu by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }

    // 新消息到来时滚到底部
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("AI 助手", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                            onClick = { viewModel.clearActiveSession(); sessionMenu = false },
                        )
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
            ChatInputBar(
                generating = state.generating,
                needsConfig = state.needsConfig,
                value = input,
                onValueChange = { input = it },
                onSend = {
                    viewModel.send(input)
                    input = ""
                },
                onStop = { viewModel.stop() },
                onOpenSettings = { settingsOpen = true },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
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
                    items(messages) { message ->
                        MessageBubble(
                            role = message.role,
                            content = message.content,
                            failed = message.failed,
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

    if (settingsOpen) {
        val store = remember { VisionStore(context.applicationContext) }
        var settings by remember { mutableStateOf(store.read()) }
        AiSettingsDialog(
            settings = settings,
            onSave = { config, secret ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            store.save(config, secret)
                            true
                        }.getOrElse { false }
                    }
                    if (ok) {
                        settings = store.read()
                        viewModel.refreshConfig()
                    }
                }
            },
            onClear = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { store.clear(); true }.getOrElse { false }
                    }
                    if (ok) {
                        settings = store.read()
                        viewModel.refreshConfig()
                    }
                }
            },
            contextTurns = state.contextTurns,
            onContextTurnsChange = viewModel::setContextTurns,
            onTestConnection = viewModel::testConnection,
            onDismiss = { settingsOpen = false },
        )
    }
}

@Composable
private fun EmptyChat(persona: AiPersona, needsConfig: Boolean, onOpenSettings: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(persona.title, style = MaterialTheme.typography.headlineSmall)
        Text(persona.subtitle, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(12.dp))
        Text(
            if (needsConfig) "首次使用请先配置 AI 服务，然后就可以和 ${persona.title} 对话、下达任务了。" 
            else "和 ${persona.title} 聊聊吧。可以让我安排每日任务、清体力，或分析游戏画面。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (needsConfig) {
            Spacer(Modifier.size(16.dp))
            Button(onClick = onOpenSettings) { Text("配置 AI 服务") }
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
                if (isUser) {
                    Text(content, style = MaterialTheme.typography.bodyMedium)
                } else {
                    MaaMarkdown(text = content, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface)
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
private fun AiSettingsDialog(
    settings: VisionSettings,
    onSave: (VisionSettings, String) -> Unit,
    onClear: () -> Unit,
    contextTurns: Int,
    onContextTurnsChange: (Int) -> Unit,
    onTestConnection: suspend () -> String?,
    onDismiss: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
    ) {
        Surface(shape = RoundedCornerShape(20.dp)) {
            Column(
                modifier = Modifier.padding(20.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("AI 服务设置", style = MaterialTheme.typography.titleLarge)
                Text("模型、地址与密钥与「AI 识图」共用；密钥经 Android Keystore 加密，变更地址须重新输入。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                var endpoint by remember(settings) { mutableStateOf(settings.endpoint) }
                var model by remember(settings) { mutableStateOf(settings.model) }
                var secret by remember { mutableStateOf("") }
                var testing by remember { mutableStateOf(false) }
                var testResult by remember { mutableStateOf<String?>(null) }
                var tested by remember { mutableStateOf(false) }

                OutlinedTextField(endpoint, { if (it.length <= 512) endpoint = it }, singleLine = true,
                    label = { Text("完整 HTTPS Chat Completions 地址") })
                OutlinedTextField(model, { if (it.length <= 128) model = it }, singleLine = true,
                    label = { Text("模型") })
                OutlinedTextField(secret, { if (it.length <= 2048) secret = it }, singleLine = true,
                    label = { Text(if (settings.hasKey) "API Key（留空保留）" else "API Key") },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("上下文轮数：$contextTurns", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onContextTurnsChange((contextTurns - 1).coerceAtLeast(1)) }) { Text("−") }
                    TextButton(onClick = { onContextTurnsChange((contextTurns + 1).coerceAtMost(20)) }) { Text("+") }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        onSave(VisionSettings(endpoint.trim(), model.trim(), true), secret.trim())
                        secret = ""
                        onDismiss()
                    }) { Text("保存") }
                    val dialogScope = rememberCoroutineScope()
                    OutlinedButton(onClick = {
                        testing = true
                        tested = false
                        testResult = null
                        dialogScope.launch {
                            val err = onTestConnection()
                            testing = false
                            tested = true
                            testResult = err
                        }
                    }, enabled = !testing) { Text(if (testing) "测试中…" else "测试连接") }
                }
                if (tested) {
                    Text(if (testResult == null) "连接成功" else "连接失败：$testResult",
                        color = if (testResult == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
                if (settings.hasKey) {
                    TextButton(onClick = onClear) {
                        Icon(Icons.Filled.Close, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("清除配置与密钥")
                    }
                }
            }
        }
    }
}
