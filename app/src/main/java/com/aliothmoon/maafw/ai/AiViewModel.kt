package com.aliothmoon.maafw.ai

import android.content.Context
import androidx.lifecycle.ViewModel
import com.aliothmoon.maafw.vision.VisionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

data class AiUiState(
    val sessions: List<AiSession> = emptyList(),
    val activeSessionId: String? = null,
    val persona: AiPersona = AiPersona.DAN_HENG,
    val contextTurns: Int = 10,
    val generating: Boolean = false,
    /** 未配置 API 时用于引导；由 UI 展示 */
    val needsConfig: Boolean = false,
)

/**
 * 聊天会话的进程级单例：会话跨 tab 保留，纯文本聊天不依赖虚拟屏。
 * 模型 / HTTPS 地址 / 加密密钥复用视觉 API 的 [VisionStore]，上下文轮数与人格存 [AiStore]。
 */
class AiViewModel(context: Context) : ViewModel() {

    private val aiStore = AiStore(context)
    private val visionStore = VisionStore(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var generationJob: Job? = null

    private val settings = aiStore.readSettings()
    private val _uiState = MutableStateFlow(
        AiUiState(
            sessions = aiStore.loadSessions(),
            activeSessionId = aiStore.readActiveSessionId(),
            persona = AiPersona.fromId(settings.personaId),
            contextTurns = settings.contextTurns,
            needsConfig = !visionStore.read().hasKey,
        ),
    )
    val uiState: StateFlow<AiUiState> = _uiState.asStateFlow()

    private fun activeSession(): AiSession? =
        _uiState.value.sessions.firstOrNull { it.id == _uiState.value.activeSessionId }

    private fun upsert(session: AiSession) {
        val sessions = _uiState.value.sessions.map { if (it.id == session.id) session else it }
        _uiState.update { it.copy(sessions = sessions, activeSessionId = session.id) }
        aiStore.saveSessions(sessions)
        aiStore.saveActiveSessionId(session.id)
    }

    private fun updateSettings() {
        aiStore.saveSettings(
            AiChatSettings(contextTurns = _uiState.value.contextTurns, personaId = _uiState.value.persona.id),
        )
    }

    /** 新建对话并切到它；标题随第一条用户消息回填。 */
    fun newSession() {
        val session = AiSession()
        val sessions = listOf(session) + _uiState.value.sessions
        _uiState.update { it.copy(sessions = sessions, activeSessionId = session.id) }
        aiStore.saveSessions(sessions)
        aiStore.saveActiveSessionId(session.id)
    }

    fun selectSession(id: String) {
        if (_uiState.value.sessions.none { it.id == id }) return
        _uiState.update { it.copy(activeSessionId = id) }
        aiStore.saveActiveSessionId(id)
    }

    fun deleteSession(id: String) {
        val remaining = _uiState.value.sessions.filterNot { it.id == id }
        val nextActive = if (_uiState.value.activeSessionId == id) remaining.firstOrNull()?.id else _uiState.value.activeSessionId
        _uiState.update { it.copy(sessions = remaining, activeSessionId = nextActive) }
        aiStore.saveSessions(remaining)
        aiStore.saveActiveSessionId(nextActive)
    }

    /** 清空当前会话的消息（保留会话本身与标题）。 */
    fun clearActiveSession() {
        val session = activeSession() ?: return
        upsert(session.copy(messages = emptyList()))
    }

    fun setPersona(persona: AiPersona) {
        _uiState.update { it.copy(persona = persona) }
        updateSettings()
    }

    fun setContextTurns(turns: Int) {
        _uiState.update { it.copy(contextTurns = turns.coerceIn(1, 20)) }
        updateSettings()
    }

    fun refreshConfig() {
        _uiState.update { it.copy(needsConfig = !visionStore.read().hasKey) }
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _uiState.value.generating) return
        val session = activeSession() ?: run { newSession(); activeSession()!! }
        val userMessage = AiMessage(role = AiRole.USER, content = trimmed)
        val withUser = session.copy(
            title = if (session.messages.isEmpty()) sessionTitle(trimmed) else session.title,
            messages = session.messages + userMessage,
        )
        upsert(withUser)
        generate(withUser, trimmed)
    }

    private fun generate(session: AiSession, userText: String) {
        _uiState.update { it.copy(generating = true) }
        generationJob = scope.launch {
            val persona = _uiState.value.persona
            val turns = _uiState.value.contextTurns
            try {
                val reply = AiChatClient.chat(visionStore, visionStore.read(), persona, session.messages, userText, turns)
                val finished = session.copy(messages = session.messages + AiMessage(role = AiRole.ASSISTANT, content = reply))
                upsert(finished)
            } catch (_: CancellationException) {
                // 用户点停止：不追加回复
            } catch (_: Exception) {
                val failed = session.copy(
                    messages = session.messages + AiMessage(
                        role = AiRole.ASSISTANT,
                        content = "请求失败。请检查模型、地址与密钥后重试，或点下方按钮重发。",
                        failed = true,
                    ),
                )
                upsert(failed)
            } finally {
                _uiState.update { it.copy(generating = false) }
                generationJob = null
            }
        }
    }

    /** 停止当前生成：取消网络请求，用户消息保留，助手侧不再追加。 */
    fun stop() {
        generationJob?.cancel()
        generationJob = null
        _uiState.update { it.copy(generating = false) }
    }

    /** 重试：移除最近一条失败回复并重发它前面的用户消息。 */
    fun retry() {
        val session = activeSession() ?: return
        if (_uiState.value.generating) return
        val failedIndex = session.messages.indexOfLast { it.failed }
        if (failedIndex < 0) return
        val userMessage = session.messages.take(failedIndex).lastOrNull { it.role == AiRole.USER } ?: return
        val cleaned = session.copy(messages = session.messages.take(failedIndex))
        upsert(cleaned)
        generate(cleaned, userMessage.content)
    }

    /** 连接测试：返回错误信息，成功返回 null。 */
    suspend fun testConnection(): String? = try {
        AiChatClient.test(visionStore, visionStore.read())
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: "连接失败"
    }

    private fun sessionTitle(text: String): String {
        val singleLine = text.replace('\n', ' ').trim()
        return if (singleLine.length <= 20) singleLine else singleLine.take(20) + "…"
    }
}
