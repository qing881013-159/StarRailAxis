package com.aliothmoon.maafw.ai

import com.aliothmoon.maafw.vision.VisionSettings
import com.aliothmoon.maafw.vision.VisionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 纯文本多轮聊天客户端。复用视觉 API 的 [VisionStore]/[VisionSettings] 作为模型与密钥来源：
 * 文本聊天不依赖虚拟屏，也不需要截图；截图与动作执行仍走编辑器里的 Vision 流程，受预览确认把关。
 */
internal object AiChatClient {
    private val client by lazy {
        OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS)
            .connectTimeout(8, TimeUnit.SECONDS).writeTimeout(20, TimeUnit.SECONDS)
            .readTimeout(50, TimeUnit.SECONDS).retryOnConnectionFailure(false)
            .followRedirects(false).followSslRedirects(false).build()
    }

    /** 组装 messages：system 人格提示 + 最近 [contextTurns] 轮历史 + 当前用户输入。纯函数，便于测试。 */
    internal fun buildMessages(
        persona: AiPersona,
        history: List<AiMessage>,
        userText: String,
        contextTurns: Int,
    ): List<Pair<String, String>> {
        require(userText.isNotBlank() && userText.length <= 4000)
        val turns = contextTurns.coerceIn(1, 20)
        // 每轮 = 一条用户 + 一条助手，取最近 turns 轮，只保留非失败条目
        val recent = history.zipWithNext().filter { (question, answer) ->
            question.role == AiRole.USER && !question.failed && answer.role == AiRole.ASSISTANT && !answer.failed
        }.takeLast(turns).flatMap { listOf(it.first, it.second) }
        return buildList {
            add("system" to persona.systemPrompt)
            recent.forEach { message ->
                add(
                    when (message.role) {
                        AiRole.USER -> "user"
                        AiRole.ASSISTANT -> "assistant"
                    } to message.content,
                )
            }
            add("user" to userText)
        }
    }

    suspend fun chat(
        store: VisionStore,
        settings: VisionSettings,
        persona: AiPersona,
        history: List<AiMessage>,
        userText: String,
        contextTurns: Int,
    ): String = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("model", settings.model)
            put("max_tokens", 1200)
            putJsonArray("messages") {
                buildMessages(persona, history, userText, contextTurns).forEach { (role, content) ->
                    add(buildJsonObject { put("role", role); put("content", content) })
                }
            }
        }.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(settings.url())
            .header("Authorization", "Bearer ${store.token(settings)}")
            .post(payload).build()
        parseReply(exchange(client.newCall(request)))
    }

    /** 连接测试：用最小请求验证地址、模型与密钥可用。返回是否连通（异常由调用方捕获）。 */
    suspend fun test(store: VisionStore, settings: VisionSettings, draftKey: String) = withContext(Dispatchers.IO) {
        val url = settings.url()
        val token = draftKey.ifEmpty {
            val saved = store.read()
            require(saved.hasKey && saved.url() == url)
            store.token(saved)
        }
        require(token.length in 1..2048 && token.all { it in '!'..'~' })
        val payload = buildJsonObject {
            put("model", settings.model)
            put("max_tokens", 24)
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "user"); put("content", "ping") })
            }
        }.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer $token")
            .post(payload).build()
        validateProbe(exchange(client.newCall(request)))
    }

    internal fun validateProbe(body: String) {
        val choice = Json.parseToJsonElement(body).jsonObject.getValue("choices").jsonArray.single().jsonObject
        require(choice["finish_reason"] in listOf(JsonPrimitive("stop"), JsonPrimitive("length")))
        val reply = choice.getValue("message").jsonObject
        require(reply["role"] == JsonPrimitive("assistant"))
        require(reply.getValue("content").jsonPrimitive.isString)
    }

    private suspend fun exchange(call: Call): String = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                        val source = it.body.source()
                        require(!source.request(65_537L))
                        source.readByteArray().decodeToString(throwOnInvalidSequence = true)
                    }
                    continuation.resume(result)
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                }
            }
        })
    }

    internal fun parseReply(body: String): String {
        require(body.length <= 65_536)
        val choice = Json.parseToJsonElement(body).jsonObject.getValue("choices").jsonArray.single().jsonObject
        require(choice["finish_reason"] == JsonPrimitive("stop"))
        val message = choice.getValue("message").jsonObject
        require(message["role"] == JsonPrimitive("assistant"))
        val content = message.getValue("content").jsonPrimitive
        require(content.isString && content.content.isNotBlank())
        return content.content
    }
}
