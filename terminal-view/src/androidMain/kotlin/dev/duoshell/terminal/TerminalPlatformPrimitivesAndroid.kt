/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

internal actual class TerminalLock {
    private val delegate = ReentrantLock()

    actual fun lock() {
        delegate.lock()
    }

    actual fun unlock() {
        delegate.unlock()
    }
}

internal actual class TerminalCacheSlot<T : Any> actual constructor(
    private val factory: () -> T
) {
    private val threadLocal: ThreadLocal<T> = ThreadLocal.withInitial(factory)

    actual fun <R> withCache(block: (T) -> R): R {
        val value = threadLocal.get() ?: factory().also { threadLocal.set(it) }
        return block(value)
    }
}

private val SYNC_TIMEOUT_EXECUTOR: ScheduledExecutorService =
    Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "TerminalSyncTimeout").apply { isDaemon = true }
    }

internal actual fun scheduleTerminalTimeout(delayMs: Long, task: () -> Unit): TerminalCancellableTimer {
    val future = SYNC_TIMEOUT_EXECUTOR.schedule(task, delayMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
    return object : TerminalCancellableTimer {
        override fun cancel() {
            future.cancel(false)
        }
    }
}
