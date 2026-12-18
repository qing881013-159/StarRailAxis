package com.aliothmoon.maafw.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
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
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class VisionFrame(val image: Bitmap, val jpeg: ByteArray)

internal object VisionClient {
    private val client by lazy {
        OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS)
            .connectTimeout(8, TimeUnit.SECONDS).writeTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS).retryOnConnectionFailure(false)
            .followRedirects(false).followSslRedirects(false).build()
    }

    suspend fun prepare(bytes: ByteArray): VisionFrame = withContext(Dispatchers.Default) {
        require(bytes.size in 1..12_582_912)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        require(options.outWidth in 1..8192 && options.outHeight in 1..8192)
        while (maxOf(options.outWidth, options.outHeight) > 2048 * options.inSampleSize.coerceAtLeast(1)) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        options.inJustDecodeBounds = false
        val image = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
        val output = ByteArrayOutputStream()
        check(image.compress(Bitmap.CompressFormat.JPEG, 85, output))
        require(output.size() in 1..2_097_152)
        VisionFrame(image, output.toByteArray())
    }

    suspend fun request(store: VisionStore, settings: VisionSettings, prompt: String, frame: VisionFrame,
        limit: Int = 8, role: String = "任务助手"): VisionPlan =
        withContext(Dispatchers.IO) {
            require(limit in 1..8)
            require(prompt.isNotBlank() && prompt.length <= 1000 && frame.jpeg.size in 1..2_097_152)
            val payload = buildJsonObject {
                put("model", settings.model)
                put("max_tokens", 800)
                putJsonArray("messages") {
                    add(buildJsonObject { put("role", "system"); put("content", "$role。$VISION_INSTRUCTION 本轮最多 $limit 步，按更严格的限制生成。") })
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            add(buildJsonObject { put("type", "text"); put("text", prompt) })
                            add(buildJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") {
                                    put("url", "data:image/jpeg;base64," + Base64.encodeToString(frame.jpeg, Base64.NO_WRAP))
                                }
                            })
                        }
                    })
                }
            }.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder().url(settings.url())
                .header("Authorization", "Bearer ${store.token(settings)}")
                .post(payload).build()
            store.consumeRequest()
            val content = exchange(client.newCall(request))
            parseReply(content).also { require(it.steps.size <= limit) }
        }

    private suspend fun exchange(call: Call): String = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        if (!it.isSuccessful) throw IOException()
                        val source = it.body.source()
                        // Limit actual decompressed bytes, not a possibly absent Content-Length.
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

    internal fun parseReply(body: String): VisionPlan {
        require(body.length <= 65_536)
        val choice = Json.parseToJsonElement(body).jsonObject.getValue("choices").jsonArray.single().jsonObject
        require(choice["finish_reason"] == JsonPrimitive("stop"))
        val message = choice.getValue("message").jsonObject
        require(message["role"] == JsonPrimitive("assistant"))
        val content = message.getValue("content").jsonPrimitive
        require(content.isString)
        return VisionPlanParser(content.content).parse()
    }
}
