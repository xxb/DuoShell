/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

internal expect class TerminalLock() {
    fun lock()
    fun unlock()
}

@OptIn(ExperimentalContracts::class)
internal inline fun <T> terminalSynchronized(lock: TerminalLock, block: () -> T): T {
    contract {
        callsInPlace(block, InvocationKind.EXACTLY_ONCE)
    }
    lock.lock()
    try {
        return block()
    } finally {
        lock.unlock()
    }
}

/**
 * Cross-platform reusable scratch cache container.
 *
 * - On Android, backed by a lazy per-thread `ThreadLocal<T>`.
 * - On Apple/iOS, backed by an eagerly initialized instance synchronized via [TerminalLock].
 *
 * Callers MUST only access the cached instance inside [withCache] and MUST NOT leak references
 * to the cached instance outside the [withCache] lambda.
 */
internal expect class TerminalCacheSlot<T : Any>(factory: () -> T) {
    fun <R> withCache(block: (T) -> R): R
}

internal interface TerminalCancellableTimer {
    fun cancel()
}

internal expect fun scheduleTerminalTimeout(delayMs: Long, task: () -> Unit): TerminalCancellableTimer
