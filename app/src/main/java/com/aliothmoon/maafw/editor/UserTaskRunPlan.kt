package com.aliothmoon.maafw.editor

import com.aliothmoon.maafw.constant.DisplayMode
import com.aliothmoon.maafw.domain.ControllerDefinition
import com.aliothmoon.maafw.domain.ResourceDefinition
import com.aliothmoon.maafw.domain.RunConfigurationId
import com.aliothmoon.maafw.runner.RunPlan
import com.aliothmoon.maafw.runner.RunPlanPayload
import com.aliothmoon.maafw.runner.RuntimeTask
import com.aliothmoon.maafw.runner.RuntimeTaskPayload
import java.io.File

/** 把已生成的用户任务资源包装成特权进程可执行的 RunPlan。 */
object UserTaskRunPlan {
    /** RunnerPort 使用的运行计划；资源路径为绝对路径，由 RunnerPort 原样交给特权进程。 */
    fun runPlan(
        resourceDir: File,
        taskName: String,
    ): RunPlan = RunPlan(
        projectName = "用户任务",
        projectVersion = null,
        controller = ControllerDefinition(),
        resource = ResourceDefinition(
            name = "user_task",
            paths = listOf(resourceDir.absolutePath),
        ),
        runConfigurationId = RunConfigurationId("user_task"),
        tasks = listOf(
            RuntimeTask(
                taskName = taskName,
                entry = UserTaskPipeline.ENTRY,
                pipelineOverrides = emptyList(),
            ),
        ),
        agents = emptyList(),
        piEnv = emptyMap(),
    )

    fun build(
        resourceDir: File,
        taskName: String,
        screenWidth: Int = 1280,
        screenHeight: Int = 720,
    ): RunPlanPayload = RunPlanPayload(
        resourcePaths = listOf(resourceDir.absolutePath),
        screenWidth = screenWidth,
        screenHeight = screenHeight,
        displayMode = DisplayMode.BACKGROUND,
        tasks = listOf(
            RuntimeTaskPayload(
                taskName = taskName,
                entry = UserTaskPipeline.ENTRY,
                pipelineOverrides = emptyList(),
            ),
        ),
    )
}
