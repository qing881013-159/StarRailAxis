package com.aliothmoon.maafw.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class AiChatTest {

    @Test fun buildMessagesPutsSystemPersonaFirstAndUserLast() {
        val history = listOf(
            AiMessage(role = AiRole.USER, content = "u1"),
            AiMessage(role = AiRole.ASSISTANT, content = "a1"),
        )
        val result = AiChatClient.buildMessages(AiPersona.DAN_HENG, history, "hello", 10)
        assertEquals("system", result.first().first)
        assertTrue(result.first().second.contains("丹恒"))
        assertEquals("user" to "hello", result.last())
        assertEquals(4, result.size) // system + u1 + a1 + hello
    }

    @Test fun buildMessagesTrimsToContextTurnsAndDropsFailed() {
        val history = (1..6).flatMap { i ->
            listOf(
                AiMessage(role = AiRole.USER, content = "u$i"),
                AiMessage(role = AiRole.ASSISTANT, content = "a$i"),
            )
        } + AiMessage(role = AiRole.ASSISTANT, content = "boom", failed = true)
        val result = AiChatClient.buildMessages(AiPersona.MARCH_7, history, "x", 2)
        // 取最近 2 轮 = u5,a5,u6,a6（失败条目被丢弃），system + 4 + user
        assertEquals(6, result.size)
        assertEquals("u5", result[1].second)
        assertEquals("u6", result[3].second)
        assertTrue(result.none { it.second == "boom" })
    }

    @Test fun buildMessagesRejectsBlankAndOversized() {
        assertThrows(IllegalArgumentException::class.java) {
            AiChatClient.buildMessages(AiPersona.DAN_HENG, emptyList(), "   ", 10)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AiChatClient.buildMessages(AiPersona.DAN_HENG, emptyList(), "x".repeat(4001), 10)
        }
    }

    @Test fun parseReplyExtractsAssistantContent() {
        val body = """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"你好，开拓者。"}}]}"""
        assertEquals("你好，开拓者。", AiChatClient.parseReply(body))
    }

    @Test fun parseReplyRejectsNonStopOrNonAssistant() {
        assertThrows(IllegalArgumentException::class.java) {
            AiChatClient.parseReply("""{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":"x"}}]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AiChatClient.parseReply("""{"choices":[{"finish_reason":"stop","message":{"role":"user","content":"x"}}]}""")
        }
    }

    @Test fun personaFromIdFallsBackToDanHeng() {
        assertEquals(AiPersona.MARCH_7, AiPersona.fromId("march7"))
        assertEquals(AiPersona.DAN_HENG, AiPersona.fromId("unknown"))
    }

    @Test fun retryCannotEraseLaterRepliesOrReplayFailedContext() {
        val u = AiMessage(role = AiRole.USER, content = "旧问题")
        val failed = AiMessage(role = AiRole.ASSISTANT, content = "出错", failed = true)
        val next = AiMessage(role = AiRole.USER, content = "新问题")
        val reply = AiMessage(role = AiRole.ASSISTANT, content = "有效回复")
        val session = AiSession(messages = listOf(u, failed), endpoint = "https://a.example/")
        assertEquals(listOf(u), session.retryTurn()?.messages)
        assertTrue(session.historyFor("https://b.example/").isEmpty())
        val done = session.copy(messages = session.messages + next + reply)
        assertEquals(null, done.retryTurn())
        val prompt = AiChatClient.buildMessages(AiPersona.MARCH_7, done.messages, "继续", 5)
        assertEquals(listOf("新问题", "有效回复", "继续"), prompt.drop(1).map { it.second })
    }

    @Test fun testConnectionRequiresAnAssistantResponseNotJustHttpSuccess() {
        AiChatClient.validateProbe("""{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":"pong"}}]}""")
        for (bad in listOf("{}", "<html>ok</html>", """{"choices":[]}""")) {
            assertTrue(runCatching { AiChatClient.validateProbe(bad) }.isFailure)
        }
    }
}
