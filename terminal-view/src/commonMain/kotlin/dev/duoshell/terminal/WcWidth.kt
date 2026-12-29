/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

/**
 * Pure Kotlin Unicode East Asian Width & terminal cell width lookup.
 * Explicitly keeps Box Drawing (U+2500..U+257F), Block Elements (U+2580..U+259F),
 * and Braille Patterns (U+2800..U+28FF) at width 1 so TUI frames and AI CLI spinners align cleanly.
 */
object WcWidth {

    fun width(codePoint: Int): Int {
        if (codePoint == 0) return 0
        if (codePoint < 32 || (codePoint in 0x7F..0x9F)) return 0
        if (codePoint < 0x0300) return 1

        // Combining marks, zero-width joiners, variation selectors
        if (codePoint in 0x0300..0x036F ||
            codePoint in 0x0483..0x0489 ||
            codePoint in 0x1AB0..0x1AFF ||
            codePoint in 0x1DC0..0x1DFF ||
            codePoint in 0x200B..0x200F ||
            codePoint in 0x202A..0x202E ||
            codePoint in 0x2060..0x2064 ||
            codePoint in 0x20D0..0x20FF ||
            codePoint in 0xFE00..0xFE0F ||
            codePoint in 0xFE20..0xFE2F ||
            codePoint == 0xFEFF ||
            codePoint in 0xE0100..0xE01EF
        ) {
            return 0
        }

        // Explicitly single-width TUI drawing blocks & spinners
        if (codePoint in 0x2500..0x25FF || codePoint in 0x2800..0x28FF) {
            return 1
        }

        // East Asian Wide / Fullwidth CJK, Hangul, Kana, and common Emoji blocks
        if (codePoint in 0x1100..0x115F ||
            codePoint == 0x2329 || codePoint == 0x232A ||
            codePoint in 0x2E80..0x303E ||
            codePoint in 0x3040..0x3247 ||
            codePoint in 0x3250..0x4DBF ||
            codePoint in 0x4E00..0xA4C6 ||
            codePoint in 0xA960..0xA97C ||
            codePoint in 0xAC00..0xD7A3 ||
            codePoint in 0xF900..0xFAFF ||
            codePoint in 0xFE10..0xFE19 ||
            codePoint in 0xFE30..0xFE6B ||
            codePoint in 0xFF01..0xFF60 ||
            codePoint in 0xFFE0..0xFFE6 ||
            codePoint in 0x1F300..0x1F64F ||
            codePoint in 0x1F680..0x1F6FF ||
            codePoint in 0x1F900..0x1F9FF ||
            codePoint in 0x1FA70..0x1FAFF ||
            codePoint in 0x20000..0x3FFFD
        ) {
            return 2
        }

        return 1
    }
}
