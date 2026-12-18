package com.aliothmoon.maafw.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiMemoryStoreTest {
    @Test fun secretFilterRuleIsExplicit() {
        assertTrue(AiMemoryStore.SECRET_MARKER.containsMatchIn("api_key: secret"))
        assertFalse(AiMemoryStore.SECRET_MARKER.containsMatchIn("每天保留 40 点体力"))
    }
}
