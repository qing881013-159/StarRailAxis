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
            // 按顺序匹配：同一轮先判断条件，未命中则走 DirectHit，不把正常跳过当成超时。
            fun candidates(index: Int) = kotlinx.serialization.json.buildJsonArray {
                val step = task.steps.getOrNull(index) ?: return@buildJsonArray
                if (step.condition == null) add(JsonPrimitive(stepNode(index))) else {
                    add(JsonPrimitive("Gate_$index"))
                    add(JsonPrimitive("Skip_$index"))
                }
            }
            put(
                START_NODE,
                buildJsonObject {
                    put("action", "StartApp")
                    put("package", task.packageName)
                    put("next", candidates(0))
                },
            )
            task.steps.forEachIndexed { index, step ->
                step.condition?.let { condition ->
                    val gate = condition.gate
                    val ids = condition.templateIds
                    require(gate.accepts(ids.distinct().size) && ids.distinct().size == ids.size)
                    require(condition.threshold in 0f..1f)
                    val leaves = ids.mapIndexed { n, id ->
                        val name = "Match_${index}_$n"
                        val template = templateById[id] ?: error("步骤 ${index + 1} 缺少条件模板")
                        put(name, buildJsonObject {
                            put("recognition", "TemplateMatch")
                            put("template", template.fileName)
                            put("threshold", condition.threshold.toDouble())
                        })
                        name
                    }
                    put("Gate_$index", buildJsonObject {
                        val or = gate == UserGate.OR || gate == UserGate.NOR
                        put("recognition", if (or) "Or" else "And")
                        putJsonArray(if (or) "any_of" else "all_of") { leaves.forEach { add(JsonPrimitive(it)) } }
                        put("inverse", gate == UserGate.NOT || gate == UserGate.NAND || gate == UserGate.NOR)
                        put("action", "DoNothing")
                        put("pre_delay", 0); put("post_delay", 0)
                        putJsonArray("next") { add(JsonPrimitive(stepNode(index))) }
                    })
                    put("Skip_$index", buildJsonObject {
                        put("recognition", "DirectHit")
                        put("action", "DoNothing")
                        put("pre_delay", 0); put("post_delay", 0)
                        put("next", candidates(index + 1))
                    })
                }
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
                            UserStepType.CLICK_POINT -> {
                                require(step.fromX in 0f..1f && step.fromY in 0f..1f)
                                put("recognition", "DirectHit")
                                put("action", "Click")
                                putJsonArray("target") {
                                    add(JsonPrimitive(scale(step.fromX, resolution.width)))
                                    add(JsonPrimitive(scale(step.fromY, resolution.height)))
                                }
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
                        put("next", candidates(index + 1))
                    },
                )
            }
        }
    }

    private fun stepNode(index: Int) = "Step_$index"

    private fun scale(normalized: Float, max: Int): Int =
        (normalized.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max - 1)
}
