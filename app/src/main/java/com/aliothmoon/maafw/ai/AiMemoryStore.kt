package com.aliothmoon.maafw.ai

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.util.UUID

/** Built-in default memory provider. It stores only explicit, short, non-secret user facts. */
@Serializable
data class AiMemory(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val endpoint: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
)

class AiMemoryStore(context: Context, private val endpoint: String = "") {
    private val prefs = context.getSharedPreferences("ai_memory", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun list(): List<AiMemory> = readAll().filter { it.endpoint == endpoint }

    private fun readAll(): List<AiMemory> = runCatching {
        json.decodeFromString<List<AiMemory>>(prefs.getString(KEY, "[]") ?: "[]")
    }.getOrDefault(emptyList()).takeLast(MAX_ITEMS)

    fun remember(text: String): Boolean {
        val normalized = text.trim()
        if (normalized.length !in 2..240 || SECRET_MARKER.containsMatchIn(normalized)) return false
        val next = (readAll().filterNot { it.endpoint == endpoint && it.text.equals(normalized, true) } +
            AiMemory(text = normalized, endpoint = endpoint)).takeLast(MAX_ITEMS)
        prefs.edit().putString(KEY, json.encodeToString(next)).apply()
        return true
    }

    fun forget(id: String) {
        prefs.edit().putString(KEY, json.encodeToString(readAll().filterNot { it.id == id && it.endpoint == endpoint })).apply()
    }

    fun promptContext(forEndpoint: String = endpoint, maxChars: Int = 4000): String {
        val recentFirst = readAll().filter { forEndpoint.isNotEmpty() && it.endpoint == forEndpoint }.asReversed()
        val result = StringBuilder()
        for (item in recentFirst) {
            val line = "- ${item.text}\n"
            if (result.length + line.length > maxChars) break
            result.append(line)
        }
        return result.toString().trim()
    }

    internal companion object {
        const val KEY = "memories"
        const val MAX_ITEMS = 100
        internal val SECRET_MARKER = Regex("(api[_ -]?key|token|password|密钥|验证码|私钥|bearer)\\s*[:：=]", RegexOption.IGNORE_CASE)
    }
}
