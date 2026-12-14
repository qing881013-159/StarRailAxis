package com.aliothmoon.maafw.editor

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import com.aliothmoon.maafw.runner.DisplayResolution
import kotlin.math.roundToInt

/**
 * 把用户编排的步骤转换成 MaaFramework pipeline。
 *
 * 资源目录结构：
 *   pipeline/task.json  本文件生成
 *   image/<fileName>   模板截图
 *
 * 任务入口固定为 Start：先启动目标应用，再按顺序执行用户步骤。
 */
object UserTaskPipeline {
    const val ENTRY = "Start"
    const val START_NODE = "Start"

    fun build(
        task: UserTask,
        templates: List<UserTemplate>,
        resolution: DisplayResolution = DisplayResolution(1280, 720),
    ): JsonObject {
        val templateById = templates.associateBy { it.id }
        return buildJsonObject {
            val firstNode = if (task.steps.isEmpty()) null else stepNode(0)
            put(
                START_NODE,
                buildJsonObject {
                    put("action", "StartApp")
                    put("package", task.packageName)
                    putJsonArray("next") {
                        if (firstNode != null) add(JsonPrimitive(firstNode))
                    }
                },
            )
            task.steps.forEachIndexed { index, step ->
                val nextNode = if (index + 1 < task.steps.size) stepNode(index + 1) else null
                put(
                    stepNode(index),
                    buildJsonObject {
                        when (step.type) {
                            UserStepType.CLICK_TEMPLATE -> {
                                val template = templateById[step.templateId]
                                    ?: error("步骤 ${index + 1} 缺少模板")
                                put("recognition", "TemplateMatch")
                                put("template", template.fileName)
                                put("threshold", step.threshold.toDouble())
                                put("action", "Click")
                            }
                            UserStepType.WAIT -> {
                                put("recognition", "DirectHit")
                                put("action", "DoNothing")
                                put("post_delay", step.waitMs)
                            }
                            UserStepType.SWIPE -> {
                                put("recognition", "DirectHit")
                                put("action", "Swipe")
                                putJsonArray("begin") {
                                    add(JsonPrimitive(scale(step.fromX, resolution.width)))
                                    add(JsonPrimitive(scale(step.fromY, resolution.height)))
                                }
                                putJsonArray("end") {
                                    add(JsonPrimitive(scale(step.toX, resolution.width)))
                                    add(JsonPrimitive(scale(step.toY, resolution.height)))
                                }
                                put("duration", step.durationMs)
                            }
                        }
                        putJsonArray("next") {
                            if (nextNode != null) add(JsonPrimitive(nextNode))
                        }
                    },
                )
            }
        }
    }

    private fun stepNode(index: Int) = "Step_$index"

    private fun scale(normalized: Float, max: Int): Int =
        (normalized.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max - 1)
}
