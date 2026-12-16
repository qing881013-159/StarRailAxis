package com.aliothmoon.maafw.vision

import com.aliothmoon.maafw.editor.UserStepType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VisionPlanTest {
    private val click = """{"x":0.123456,"y":1,"type":"click"}"""
    private val wait = """{"type":"wait","ms":5000}"""
    private val swipe = """{"type":"swipe","x":0,"y":1.0,"toX":0.5,"toY":0.25,"ms":2000}"""
    private fun parse(actions: String) = VisionPlanParser("""{"steps":[$actions]}""").parse()

    @Test fun mapsActionsWithoutChangingCoordinates() {
        val (a, b, c) = parse(" $click,\n $wait, $swipe ").steps
        assertEquals(UserStepType.CLICK_POINT, a.type)
        assertEquals(0.123456f, a.fromX)
        assertEquals(1f, a.fromY)
        assertEquals(UserStepType.WAIT, b.type)
        assertEquals(5000L, b.waitMs)
        assertEquals(UserStepType.SWIPE, c.type)
        assertEquals(0.5f, c.toX)
        assertEquals(0.25f, c.toY)
        assertEquals(2000L, c.durationMs)
        assertEquals(8, parse(List(8) { click }.joinToString()).steps.size)
    }

    @Test fun rejectsEntirePlanOnAnyInvalidStep() {
        val invalid = listOf("", "null", "$click,", "$click,{}", List(9) { click }.joinToString(),
            List(4) { wait }.joinToString(), click.replace("click", "shell"),
            click.replace("\"x\":", "\"x\":1,\"x\":"), click.replace("\"x\"", "\"toX\""),
            click.replace("}", ",\"ms\":300}"), wait.replace("5000", "5001"),
            wait.replace("5000", "99"), wait.replace("5000", "100.0"), swipe.replace("2000", "2001")
        ) + listOf("-1", "1.000001", "01", "NaN", "0e0", "\"0\"", "true", "null", "[0]").map {
            click.replace("0.123456", it)
        }
        invalid.forEach { assertThrows(IllegalArgumentException::class.java) { parse(it) } }
    }

    @Test fun rejectsJunkAndExtensions() {
        val plan = """{"steps":[$click]}"""
        listOf("```json\n$plan\n```", "$plan$plan", " ".repeat(8192) + plan,
            plan.replace("]}", "],\"steps\":[]}"), plan.replace("]}", "],\"next\":true}")
        ).forEach { assertThrows(IllegalArgumentException::class.java) { VisionPlanParser(it).parse() } }
    }
}
