package com.aliothmoon.maafw.ai

import android.content.Context
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class AiRequestLimitReached : IllegalStateException("已达到今日 AI 请求上限。")

/** 聊天专属设置；模型名 / HTTPS 地址 / 加密密钥复用视觉 API 的 [com.aliothmoon.maafw.vision.VisionStore] */
data class AiChatSettings(
    /** 每次请求携带的上下文轮数（一轮 = 一条用户消息 + 一条助手回复） */
    val contextTurns: Int = 30,
    /** 当前选中人格的 id */
    val personaId: String = AiPersona.DAN_HENG.id,
)

/**
 * 聊天会话与设置的本地持久化。会话按 JSON 落盘到私有 SharedPreferences，
 * 切换 tab / 重启后仍可继续；不保存任何 API 密钥（密钥只走 Keystore）。
 */
class AiStore(context: Context) {
    private val prefs = context.getSharedPreferences("ai_chat", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun loadSessions(): List<AiSession> {
        val raw = prefs.getString(KEY_SESSIONS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<AiSession>>(raw) }.getOrElse { emptyList() }
    }

    fun saveSessions(sessions: List<AiSession>) {
        prefs.edit().putString(KEY_SESSIONS, json.encodeToString(sessions)).apply()
    }

    fun readSettings(): AiChatSettings {
        val turns = prefs.getInt(KEY_TURNS, 30).coerceIn(1, 50)
        val persona = prefs.getString(KEY_PERSONA, AiPersona.DAN_HENG.id)
            ?: AiPersona.DAN_HENG.id
        return AiChatSettings(contextTurns = turns, personaId = persona)
    }

    fun saveSettings(settings: AiChatSettings) {
        prefs.edit()
            .putInt(KEY_TURNS, settings.contextTurns.coerceIn(1, 50))
            .putString(KEY_PERSONA, settings.personaId)
            .apply()
    }

    var dailyRequestLimit: Int
        get() = prefs.getInt("daily_request_limit", 100).coerceIn(1, 10000)
        set(value) { prefs.edit().putInt("daily_request_limit", value.coerceIn(1, 10000)).apply() }

    internal fun consumeRequest() = synchronized(usageLock) {
        val day = java.time.LocalDate.now().toString()
        val used = if (day == prefs.getString("usage_day", null)) prefs.getInt("usage_count", 0).coerceAtLeast(0) else 0
        if (used >= dailyRequestLimit) throw AiRequestLimitReached()
        check(prefs.edit().putString("usage_day", day).putInt("usage_count", used + 1).commit())
    }

    fun usageToday(): Int = if (prefs.getString("usage_day", null) == java.time.LocalDate.now().toString())
        prefs.getInt("usage_count", 0).coerceAtLeast(0) else 0

    fun recordRemainingQuota(endpoint: String, remaining: Long?, limit: Long?) {
        prefs.edit().putString("provider_quota_endpoint", endpoint)
            .putLong("provider_remaining", remaining?.takeIf { it >= 0 } ?: -1)
            .putLong("provider_limit", limit?.takeIf { it > 0 } ?: -1)
            .apply()
    }

    fun providerQuotaNotice(endpoint: String): String {
        val unknown = "账户余额未知"
        val snapshot = prefs.all
        if (endpoint != snapshot["provider_quota_endpoint"]) return unknown
        val remaining = (snapshot["provider_remaining"] as? Long)?.takeIf { it >= 0 } ?: return unknown
        val limit = (snapshot["provider_limit"] as? Long)?.takeIf { it > 0 }
        return "上次服务商请求余量：$remaining${limit?.let { " / $it" }.orEmpty()}；$unknown"
    }

    var stepLimit: Int
        get() = prefs.getInt("step_limit", 8).coerceIn(1, 8)
        set(value) { prefs.edit().putInt("step_limit", value.coerceIn(1, 8)).apply() }

    fun readActiveSessionId(): String? = prefs.getString(KEY_ACTIVE, null)

    fun saveActiveSessionId(id: String?) {
        val edit = prefs.edit()
        if (id == null) edit.remove(KEY_ACTIVE) else edit.putString(KEY_ACTIVE, id)
        edit.apply()
    }

    private companion object {
        val usageLock = Any()
        const val KEY_SESSIONS = "sessions"
        const val KEY_TURNS = "context_turns"
        const val KEY_PERSONA = "persona"
        const val KEY_ACTIVE = "active_session"
    }
}
