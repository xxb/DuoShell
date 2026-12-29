/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.platform

import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract
import kotlin.time.TimeSource

private const val MONOTONIC_BASE_OFFSET_MS = 1_000_000L
private const val MONOTONIC_BASE_OFFSET_NS = 1_000_000_000_000L
private const val ASCII_CASE_DELTA = 'a'.code - 'A'.code

internal expect class SharedLock() {
    fun lock()
    fun unlock()
}

@OptIn(ExperimentalContracts::class)
internal inline fun <T> sharedSynchronized(lock: SharedLock, block: () -> T): T {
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

/** Pure-Kotlin ASCII-only lowercasing (preserves non-ASCII characters unchanged). */
internal fun asciiLowercase(text: String): String {
    var firstUpper = -1
    for (i in text.indices) {
        if (text[i] in 'A'..'Z') {
            firstUpper = i
            break
        }
    }
    if (firstUpper < 0) return text
    val chars = CharArray(text.length)
    for (i in 0 until firstUpper) chars[i] = text[i]
    for (i in firstUpper until text.length) {
        val ch = text[i]
        chars[i] = if (ch in 'A'..'Z') (ch.code + ASCII_CASE_DELTA).toChar() else ch
    }
    return chars.concatToString()
}

/** Pure-Kotlin ASCII-only uppercasing (preserves non-ASCII characters unchanged). */
internal fun asciiUppercase(text: String): String {
    var firstLower = -1
    for (i in text.indices) {
        if (text[i] in 'a'..'z') {
            firstLower = i
            break
        }
    }
    if (firstLower < 0) return text
    val chars = CharArray(text.length)
    for (i in 0 until firstLower) chars[i] = text[i]
    for (i in firstLower until text.length) {
        val ch = text[i]
        chars[i] = if (ch in 'a'..'z') (ch.code - ASCII_CASE_DELTA).toChar() else ch
    }
    return chars.concatToString()
}

/**
 * Generates a platform RFC 4122 v4 UUID string (`java.util.UUID` on Android, `NSUUID` on Apple/iOS).
 */
expect fun randomUuidString(): String

/**
 * Pure-Kotlin monotonic clock for self-contained relative durations, debounces, and seeds.
 * Positive offsets keep timestamps strictly `> 0L` from startup.
 */
object MonotonicClock {
    private val origin = TimeSource.Monotonic.markNow()

    fun nowMs(): Long = MONOTONIC_BASE_OFFSET_MS + origin.elapsedNow().inWholeMilliseconds

    fun nowNanos(): Long = MONOTONIC_BASE_OFFSET_NS + origin.elapsedNow().inWholeNanoseconds
}

/**
 * Cross-platform key-value string persistence contract for settings repositories.
 */
interface SettingsKeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

/**
 * Thread-safe in-memory [SettingsKeyValueStore] for unit tests and non-persistent hosts.
 */
class InMemorySettingsKeyValueStore(
    initial: Map<String, String> = emptyMap()
) : SettingsKeyValueStore {
    private val lock = SharedLock()
    private val map = initial.toMutableMap()

    override fun getString(key: String): String? = sharedSynchronized(lock) { map[key] }

    override fun putString(key: String, value: String) {
        sharedSynchronized(lock) {
            map[key] = value
        }
    }

    fun snapshot(): Map<String, String> = sharedSynchronized(lock) { map.toMap() }
}

/**
 * Cross-platform reader for bundled UTF-8 deck layout assets.
 */
fun interface DeckAssetTextReader {
    fun readText(assetPath: String): String
}

/**
 * Platform-independent host hardware identity snapshot used by E-Ink and dual-screen policies.
 */
data class HostDeviceFingerprint(
    val manufacturer: String = "",
    val brand: String = "",
    val model: String = "",
    val device: String = "",
    val hardware: String = "",
    val product: String = ""
)

/**
 * Reads the current platform device identity fields as a cached [HostDeviceFingerprint].
 */
expect fun currentHostDeviceFingerprint(): HostDeviceFingerprint

/** Pure-Kotlin equivalent of `String.codePointCount(beginIndex, endIndex)`. */
internal fun utf16CodePointCount(text: CharSequence, beginIndex: Int = 0, endIndex: Int = text.length): Int {
    var count = 0
    var i = beginIndex
    while (i < endIndex) {
        if (text[i].isHighSurrogate() && i + 1 < endIndex && text[i + 1].isLowSurrogate()) {
            i += 2
        } else {
            i += 1
        }
        count++
    }
    return count
}

/** Pure-Kotlin equivalent of `String.offsetByCodePoints(index, codePointOffset)` for non-negative offsets. */
internal fun utf16OffsetByCodePoints(text: CharSequence, index: Int, codePointOffset: Int): Int {
    var i = index
    var remaining = codePointOffset
    while (remaining > 0 && i < text.length) {
        if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
            i += 2
        } else {
            i += 1
        }
        remaining--
    }
    return i
}
