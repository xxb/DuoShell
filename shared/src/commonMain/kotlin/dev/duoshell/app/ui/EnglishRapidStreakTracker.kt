/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

const val ENGLISH_STREAK_TIMEOUT_MS = 1500L
internal const val MAX_ENGLISH_STREAK_BUFFER_CHARS = 64

/**
 * Tracks a contiguous streak of rapid-typed ASCII letters (`a..z`, `A..Z`) in English mode so the
 * floating cloud bubble can echo the recent letter run for zero-latency typo verification.
 *
 * Any idle pause longer than [ENGLISH_STREAK_TIMEOUT_MS], or any non-letter delimiter (Enter,
 * Space, digits, symbols, modifiers/arrows, language/session switches), immediately resets the streak.
 */
class EnglishRapidStreakTracker {
    private val buffer = StringBuilder()
    private var lastLetterAtMs: Long = 0L
    private var hasTimestamp: Boolean = false
    private var preLastAppendAtMs: Long = 0L
    private var preLastAppendHadTimestamp: Boolean = false

    val currentStreak: String
        get() = buffer.toString()

    fun isAsciiLetter(ch: Char): Boolean = ch in 'a'..'z' || ch in 'A'..'Z'

    fun onLetter(ch: Char, nowMs: Long): String {
        if (!isAsciiLetter(ch)) {
            clear()
            return ""
        }
        val expired = buffer.isNotEmpty() &&
            (!hasTimestamp || nowMs < lastLetterAtMs || nowMs - lastLetterAtMs > ENGLISH_STREAK_TIMEOUT_MS)
        if (expired) {
            buffer.setLength(0)
            hasTimestamp = false
        }
        preLastAppendAtMs = lastLetterAtMs
        preLastAppendHadTimestamp = hasTimestamp
        buffer.append(ch)
        if (buffer.length > MAX_ENGLISH_STREAK_BUFFER_CHARS) {
            buffer.deleteRange(0, buffer.length - MAX_ENGLISH_STREAK_BUFFER_CHARS)
        }
        lastLetterAtMs = nowMs
        hasTimestamp = true
        return buffer.toString()
    }

    fun rollbackLastAppendedLetter() {
        if (buffer.isEmpty()) return
        buffer.deleteAt(buffer.length - 1)
        if (buffer.isEmpty()) {
            clear()
        } else {
            lastLetterAtMs = preLastAppendAtMs
            hasTimestamp = preLastAppendHadTimestamp
            preLastAppendAtMs = 0L
            preLastAppendHadTimestamp = false
        }
    }

    fun onBackspace(nowMs: Long): String {
        val expired = buffer.isEmpty() ||
            !hasTimestamp ||
            nowMs < lastLetterAtMs ||
            nowMs - lastLetterAtMs > ENGLISH_STREAK_TIMEOUT_MS
        if (expired) {
            clear()
            return ""
        }
        buffer.deleteAt(buffer.length - 1)
        if (buffer.isEmpty()) {
            clear()
            return ""
        }
        lastLetterAtMs = nowMs
        preLastAppendAtMs = 0L
        preLastAppendHadTimestamp = false
        return buffer.toString()
    }

    fun clear() {
        buffer.setLength(0)
        lastLetterAtMs = 0L
        hasTimestamp = false
        preLastAppendAtMs = 0L
        preLastAppendHadTimestamp = false
    }
}
