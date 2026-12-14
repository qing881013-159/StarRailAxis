package com.aliothmoon.maafw.service

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 运行期 CPU 部分唤醒锁。
 *
 * 前台服务只保证进程/Uid 的优先级，不能阻止屏幕关闭后 CPU 进入深睡；息屏挂机必须再叠一把
 * PARTIAL_WAKE_LOCK。分段续租，避免 Android 的 wake lock 超时策略和异常退出后永久持锁。
 */
class RunWakeLock(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var held = false
    private var generation = 0L
    private var acquiredAt = 0L
    private var renewJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private fun getOrCreate(): PowerManager.WakeLock? {
        wakeLock?.let { return it }
        val pm = appContext.getSystemService(PowerManager::class.java) ?: return null
        return pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG).apply {
            setReferenceCounted(false)
        }.also { wakeLock = it }
    }

    fun acquire() {
        synchronized(lock) {
            renewJob?.cancel()
            val gen = ++generation
            acquiredAt = SystemClock.elapsedRealtime()
            held = true
            acquireSliceSafe(SLICE_MS)
            renewJob = scope.launch { renewLoop(gen) }
        }
    }

    fun release() {
        synchronized(lock) {
            generation++
            renewJob?.cancel()
            renewJob = null
            if (!held) return
            held = false
            runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
                .onFailure { Timber.w(it, "RunWakeLock release failed") }
        }
    }

    private suspend fun renewLoop(gen: Long) {
        while (true) {
            delay(RENEW_INTERVAL_MS)
            val keepGoing = synchronized(lock) {
                if (!held || generation != gen) return@synchronized false
                val elapsed = SystemClock.elapsedRealtime() - acquiredAt
                if (elapsed >= MAX_HOLD_MS) {
                    Timber.w("RunWakeLock reached max hold (%d ms), releasing", MAX_HOLD_MS)
                    held = false
                    renewJob = null
                    runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
                    return@synchronized false
                }
                acquireSliceSafe((MAX_HOLD_MS - elapsed).coerceAtMost(SLICE_MS))
                true
            }
            if (!keepGoing) break
        }
    }

    private fun acquireSliceSafe(timeoutMs: Long) {
        runCatching { getOrCreate()?.acquire(timeoutMs) }
            .onFailure { Timber.w(it, "RunWakeLock acquire failed") }
    }

    private companion object {
        private const val TAG = "StarRailAxis:run"
        private const val SLICE_MS = 30 * 60_000L
        private const val RENEW_INTERVAL_MS = 20 * 60_000L
        private const val MAX_HOLD_MS = 12 * 60 * 60_000L
    }
}
