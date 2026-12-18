package com.aliothmoon.maafw.ai

import com.aliothmoon.maafw.vision.VisionSettings
import com.aliothmoon.maafw.vision.VisionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.HttpUrl
import okhttp3.Request

internal object AiModelsApi {
    fun modelsUrl(chat: HttpUrl): HttpUrl {
        require(chat.isHttps && chat.encodedPath.endsWith("/chat/completions"))
        return chat.newBuilder().encodedPath(chat.encodedPath.removeSuffix("/chat/completions") + "/models").build()
    }

    fun parseIds(body: String): List<String> = Json.parseToJsonElement(body).jsonObject.getValue("data").jsonArray
        .mapNotNull { (it as? JsonObject)?.get("id") as? JsonPrimitive }
        .filter { it.isString }
        .map { it.content }
        .filter { it.length in 1..128 && it.all { c -> c in '!'..'~' } }
        .distinct().sorted().take(300)
        .also { require(it.isNotEmpty()) }

    suspend fun discover(store: VisionStore, settings: VisionSettings): List<String> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(modelsUrl(settings.url()))
            .header("Authorization", "Bearer ${store.token(settings)}").get().build()
        store.consumeRequest()
        parseIds(AiChatClient.getModels(request))
    }
}
