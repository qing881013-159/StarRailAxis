package com.aliothmoon.maafw.editor

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class UserTaskData(
    val tasks: List<UserTask> = emptyList(),
    val templates: List<UserTemplate> = emptyList(),
)

@Serializable
data class UserTask(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "新任务",
    val packageName: String = "com.miHoYo.hkrpg",
    val steps: List<UserStep> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class UserStep(
    val id: String = UUID.randomUUID().toString(),
    val type: UserStepType = UserStepType.CLICK_TEMPLATE,
    val templateId: String? = null,
    val threshold: Float = 0.8f,
    val waitMs: Long = 1000L,
    /** 录制滑动：0..1 归一化坐标，运行时按当前虚拟屏分辨率换算 */
    val fromX: Float = 0f,
    val fromY: Float = 0f,
    val toX: Float = 0f,
    val toY: Float = 0f,
    val durationMs: Long = 300L,
    val label: String = "",
)

@Serializable
enum class UserStepType {
    CLICK_TEMPLATE,
    WAIT,
    SWIPE,
}

@Serializable
data class UserTemplate(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val fileName: String,
    val createdAt: Long = System.currentTimeMillis(),
)
