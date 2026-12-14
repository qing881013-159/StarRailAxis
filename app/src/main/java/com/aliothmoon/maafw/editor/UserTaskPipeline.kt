package com.aliothmoon.maafw.editor

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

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

    fun build(task: UserTask, templates: List<UserTemplate>): JsonObject {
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
}
