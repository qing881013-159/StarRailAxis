package com.aliothmoon.maafw.ai

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aliothmoon.maafw.vision.VisionSettings
import com.aliothmoon.maafw.vision.VisionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart

data class AiUiState(
    val sessions: List<AiSession> = emptyList(),
    val activeSessionId: String? = null,
    val persona: AiPersona = AiPersona.DAN_HENG,
    val contextTurns: Int = 30,
    val generating: Boolean = false,
    val activeRequestId: String? = null,
    /** 未配置 API 时用于引导；由 UI 展示 */
    val needsConfig: Boolean = false,
    val notice: String? = null,
)

/**
 * Activity 级聊天会话：会话跨 tab 保留，纯文本聊天不依赖虚拟屏。
 * 模型 / HTTPS 地址 / 加密密钥复用视觉 API 的 [VisionStore]，上下文轮数与人格存 [AiStore]。
 */
class AiViewModel(context: Context) : ViewModel() {

    private val aiStore = AiStore(context)
    private val visionStore = VisionStore(context)
    private val memoryStore = AiMemoryStore(context)

    private var generationJob: Job? = null

    private val settings = aiStore.readSettings()
    private val _uiState = MutableStateFlow(run {
        val sessions = aiStore.loadSessions()
        val id = aiStore.readActiveSessionId()
        val active = sessions.firstOrNull { it.id == id } ?: sessions.firstOrNull()
        AiUiState(
            sessions = sessions, activeSessionId = active?.id,
            persona = AiPersona.fromId(active?.personaId ?: settings.personaId),
            contextTurns = settings.contextTurns, needsConfig = !visionStore.read().hasKey,
        )
    })
    val uiState: StateFlow<AiUiState> = _uiState.asStateFlow()

    private fun activeSession(): AiSession? = uiState.value.run { sessions.firstOrNull { it.id == activeSessionId } }

    private fun publish(sessions: List<AiSession>, active: AiSession?) {
        val persona = active?.let { AiPersona.fromId(it.personaId) } ?: uiState.value.persona
        _uiState.update { it.copy(sessions = sessions, activeSessionId = active?.id, persona = persona) }
        aiStore.saveSessions(sessions)
        aiStore.saveActiveSessionId(active?.id)
        updateSettings()
    }

    private fun replace(session: AiSession) {
        publish(uiState.value.sessions.map { if (it.id == session.id) session else it }, session)
    }

    private fun updateSettings() {
        aiStore.saveSettings(AiChatSettings(uiState.value.contextTurns, uiState.value.persona.id))
    }

    fun newSession() {
        stop()
        val session = AiSession(personaId = uiState.value.persona.id)
        publish(listOf(session) + uiState.value.sessions, session)
    }

    fun selectSession(id: String) {
        val session = uiState.value.sessions.firstOrNull { it.id == id } ?: return
        if (id == uiState.value.activeSessionId) return
        stop()
        publish(uiState.value.sessions, session)
    }

    fun deleteSession(id: String) {
        if (id != uiState.value.activeSessionId) return
        stop()
        val remaining = uiState.value.sessions.filterNot { it.id == id }
        publish(remaining, remaining.firstOrNull())
    }

    fun clearActiveSession() {
        val session = activeSession() ?: return
        stop()
        replace(session.copy(title = "新对话", messages = emptyList(), endpoint = null))
    }

    fun setPersona(persona: AiPersona) {
        if (persona == uiState.value.persona) return
        stop()
        _uiState.update { it.copy(persona = persona) }
        activeSession()?.let { replace(it.copy(personaId = persona.id)) } ?: updateSettings()
    }

    fun setContextTurns(turns: Int) {
        _uiState.update { it.copy(contextTurns = turns.coerceIn(1, 50)) }
        updateSettings()
    }

    fun refreshConfig() {
        _uiState.update { it.copy(needsConfig = !visionStore.read().hasKey) }
    }

    fun send(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length !in 1..4000 || uiState.value.generating) return false
        val config = visionStore.read()
        if (aiStore.usageToday() >= aiStore.dailyRequestLimit) {
            _uiState.update { it.copy(notice = "已达到今日请求上限（${aiStore.dailyRequestLimit} 次）。") }
            return false
        }
        if (!config.hasKey) { refreshConfig(); return false }
        val url = config.url().toString()
        val current = activeSession()
        if (current != null && current.messages.isNotEmpty() && current.endpoint != url) newSession()
        if (activeSession() == null) newSession()
        val session = checkNotNull(activeSession())
        val pending = session.copy(
            endpoint = url,
            title = if (session.messages.isEmpty()) sessionTitle(trimmed) else session.title,
            messages = session.messages + AiMessage(role = AiRole.USER, content = trimmed),
        )
        generate(pending, config, session.historyFor(url), trimmed)
        return true
    }

    fun retry() {
        if (uiState.value.generating) return
        val original = activeSession() ?: return
        val pending = original.retryTurn() ?: return
        val config = visionStore.read()
        if (!config.hasKey) { refreshConfig(); return }
        if (pending.endpoint != config.url().toString()) return
        val question = pending.messages.lastOrNull { it.role == AiRole.USER } ?: return
        val history = pending.messages.dropLast(1)
        generate(pending, config, history, question.content)
    }

    private fun generate(pending: AiSession, config: VisionSettings, history: List<AiMessage>, userText: String) {
        replace(pending)
        val requestId = pending.messages.last().id + java.util.UUID.randomUUID()
        val persona = AiPersona.fromId(pending.personaId)
        val turns = uiState.value.contextTurns
        _uiState.update { it.copy(generating = true, activeRequestId = requestId, notice = null) }
        generationJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val message = try {
                    val reply = AiChatClient.chat(visionStore, memoryStore, config, persona, history, userText, turns) { remaining, limit ->
                        aiStore.recordRemainingQuota(config.url().toString(), remaining, limit)
                        if (remaining != null && remaining <= 5L) _uiState.update { it.copy(notice = "服务商剩余请求仅 ${remaining} 次。") }
                    }
                    AiMessage(role = AiRole.ASSISTANT, content = reply)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AiProviderQuotaError) {
                    AiMessage(role = AiRole.ASSISTANT, content = e.message.orEmpty(), failed = true)
                } catch (e: AiRequestLimitReached) {
                    AiMessage(role = AiRole.ASSISTANT, content = checkNotNull(e.message), failed = true)
                } catch (_: Exception) {
                    AiMessage(role = AiRole.ASSISTANT, content = "未收到有效回复，请核对网络和 AI 设置。", failed = true)
                }
                if (uiState.value.activeRequestId == requestId && activeSession() == pending) {
                    replace(pending.copy(messages = pending.messages + message))
                }
            } finally {
                if (uiState.value.activeRequestId == requestId) {
                    _uiState.update { it.copy(generating = false, activeRequestId = null) }
                    generationJob = null
                }
            }
        }
        generationJob?.start()
    }

    fun stop() {
        _uiState.update { it.copy(generating = false, activeRequestId = null) }
        generationJob?.cancel()
        generationJob = null
    }

    private fun sessionTitle(text: String): String {
        val singleLine = text.replace('\n', ' ').trim()
        return if (singleLine.length <= 20) singleLine else singleLine.take(20) + "…"
    }
}
