package com.aliothmoon.maafw.ui.editor

import com.aliothmoon.maafw.domain.RunMode
import com.aliothmoon.maafw.editor.UserStep
import com.aliothmoon.maafw.editor.UserStepType
import com.aliothmoon.maafw.privileged.PrivilegedServicePort
import com.aliothmoon.maafw.runner.DisplayResolution
import com.aliothmoon.maafw.runner.RunnerPhase
import com.aliothmoon.maafw.runner.RunnerPort
import com.aliothmoon.maafw.settings.AppSettingsGateway
import kotlinx.coroutines.*
import kotlin.math.roundToInt

/** Bind a proposal to the exact editor execution, binder and virtual display that produced it. */
internal class EditorVisionSession(
    private val executionId: String,
    private val target: String,
    private val resolution: DisplayResolution,
    private val runner: RunnerPort,
    private val settings: AppSettingsGateway,
    private val port: PrivilegedServicePort,
) {
    private val service = checkNotNull(port.serviceOrNull())
    private var display = -1

    private suspend fun validate() {
        currentCoroutineContext().ensureActive()
        val state = runner.state.value
        check(state.phase == RunnerPhase.Running && state.activeExecution?.executionId == executionId)
        check(settings.runMode.value == RunMode.BACKGROUND && settings.resolutionPreset.value.resolution == resolution)
        check(port.serviceOrNull() === service && display > 0 && service.editorDisplay(target) == display)
    }

    suspend fun verifyBinding() = withContext(Dispatchers.IO) { validate() }

    suspend fun bind(displayId: Int) = withContext(Dispatchers.IO) {
        check(display == -1 && displayId > 0)
        display = displayId
        validate()
    }

    suspend fun capture() = withContext(Dispatchers.IO) {
        display = service.editorDisplay(target)
        validate()
        val jpeg = service.captureFrameJpeg(82)
        validate()
        jpeg
    }

    suspend fun execute(step: UserStep) = withContext(Dispatchers.IO) {
        validate()
        if (step.type == UserStepType.WAIT) {
            require(step.waitMs in 100L..5000L)
            delay(step.waitMs)
            return@withContext
        }
        val swipe = step.type == UserStepType.SWIPE
        require(swipe || step.type == UserStepType.CLICK_POINT)
        fun pixel(value: Float, size: Int): Int {
            require(value in 0f..1f)
            return (value * size).roundToInt().coerceAtMost(size - 1)
        }
        val x = pixel(step.fromX, resolution.width)
        val y = pixel(step.fromY, resolution.height)
        val endX = if (swipe) pixel(step.toX, resolution.width) else x
        val endY = if (swipe) pixel(step.toY, resolution.height) else y
        val ms = if (swipe) step.durationMs.also { require(it in 100L..2000L) } else 60L
        val count = if (swipe) (ms / 40).toInt() else 1
        var released = false
        try {
            check(service.editorTouch(target, display, 0, x, y))
            for (i in 1..count) {
                delay(ms / count)
                validate()
                check(service.editorTouch(target, display, if (i == count) 1 else 2,
                    x + (endX - x) * i / count, y + (endY - y) * i / count))
            }
            released = true
        } finally {
            if (!released) runCatching { service.editorTouch(target, display, 3, 0, 0) }
        }
        delay(250)
    }
}
