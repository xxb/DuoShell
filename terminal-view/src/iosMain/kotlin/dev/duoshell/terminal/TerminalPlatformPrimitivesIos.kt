/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.concurrent.AtomicInt
import platform.Foundation.NSRecursiveLock
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_time

internal actual class TerminalLock {
    private val nativeLock = NSRecursiveLock()

    actual fun lock() {
        nativeLock.lock()
    }

    actual fun unlock() {
        nativeLock.unlock()
    }
}

internal actual class TerminalCacheSlot<T : Any> actual constructor(
    factory: () -> T
) {
    private val lock = TerminalLock()
    private val value: T = factory()

    actual fun <R> withCache(block: (T) -> R): R = terminalSynchronized(lock) { block(value) }
}

private val syncTimeoutQueue = dispatch_queue_create("dev.duoshell.terminal.sync-timeout", null)

internal actual fun scheduleTerminalTimeout(delayMs: Long, task: () -> Unit): TerminalCancellableTimer {
    val cancelled = AtomicInt(0)
    val clampedDelayNs = delayMs.coerceIn(1L, Long.MAX_VALUE / 1_000_000L) * 1_000_000L
    val fireTime = dispatch_time(DISPATCH_TIME_NOW, clampedDelayNs)
    dispatch_after(fireTime, syncTimeoutQueue) {
        if (cancelled.value == 0) {
            task()
        }
    }
    return object : TerminalCancellableTimer {
        override fun cancel() {
            cancelled.value = 1
        }
    }
}
