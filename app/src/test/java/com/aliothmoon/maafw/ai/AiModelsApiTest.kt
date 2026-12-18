package com.aliothmoon.maafw.ai

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AiModelsApiTest {
    @Test fun discoversUnderTheConfiguredPrefix() {
        val chat = "https://provider.test:9443/gateway/v1/chat/completions".toHttpUrl()
        assertEquals("https://provider.test:9443/gateway/v1/models", AiModelsApi.modelsUrl(chat).toString())
        assertThrows(IllegalArgumentException::class.java) { AiModelsApi.modelsUrl("https://provider.test/custom".toHttpUrl()) }
    }

    @Test fun distinguishesBillingErrorsFromRateLimits() {
        assertEquals("服务商计费额度不足，请检查余额或账户限额。",
            AiChatClient.quotaError(429, """{"error":{"code":"insufficient_quota"}}""")?.message)
        assertEquals("服务商返回 HTTP 429，请稍后再试并检查请求限额。",
            AiChatClient.quotaError(429, "invalid JSON")?.message)
        assertEquals("服务商报告需要付款，请检查计费账户。", AiChatClient.quotaError(402, "")?.message)
        assertEquals(null, AiChatClient.quotaError(401, ""))
    }

    @Test fun filtersMalformedAndDuplicateModelIds() {
        val body = """{"data":[{"id":"org/model"},{"id":"test"},{"id":"test"},{"id":5},{"id":""},false]}"""
        assertEquals(listOf("org/model", "test"), AiModelsApi.parseIds(body))
        assertThrows(IllegalArgumentException::class.java) { AiModelsApi.parseIds("""{"data":[]}""") }
    }
}
