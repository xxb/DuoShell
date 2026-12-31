/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object AgentTranscriptCleaner {
    fun stripAgentChromeAndBanners(lines: List<RawReaderLine>): List<RawReaderLine> {
        if (lines.isEmpty()) return lines
        val fencedMask = computeFencedMask(lines)
        val withoutBanners = lines.filterIndexed { i, line ->
            fencedMask[i] || !isInBodyNonContentBanner(line.plainText.trim())
        }
        val trimmedMask = computeFencedMask(withoutBanners)
        var end = withoutBanners.size
        while (end > 0 && !trimmedMask[end - 1] && isTrailingAgentChrome(withoutBanners[end - 1].plainText.trim())) {
            end--
        }
        return if (end == withoutBanners.size) withoutBanners else withoutBanners.subList(0, end)
    }

    private fun computeFencedMask(lines: List<RawReaderLine>): BooleanArray {
        val mask = BooleanArray(lines.size)
        var inFence = false
        for (i in lines.indices) {
            val text = lines[i].plainText
            val trimmed = text.trim()
            if (inFence) {
                mask[i] = true
                if (trimmed.length >= 3 && trimmed.all { it == '`' }) {
                    inFence = false
                }
            } else if (BookReaderPatterns.FENCE_REGEX.matches(text)) {
                mask[i] = true
                inFence = true
            }
        }
        return mask
    }

    private fun isInBodyNonContentBanner(trimmed: String): Boolean =
        BookReaderPatterns.COMPACTED_BANNER_REGEX.matches(trimmed) ||
            BookReaderPatterns.COMPACTED_NOTICE_REGEX.matches(trimmed) ||
            trimmed.equals("Resume with -c (or command below):", ignoreCase = true) ||
            trimmed.equals("Resume with -c:", ignoreCase = true) ||
            BookReaderPatterns.RESUME_CMD_REGEX.matches(trimmed)

    private fun isTrailingAgentChrome(trimmed: String): Boolean = when {
        trimmed.isEmpty() || trimmed in setOf(">", "❯", "›") -> true
        trimmed.startsWith("? for shortcuts", ignoreCase = true) -> true
        isAgentModeFooterHint(trimmed) -> true
        ReaderClassifierHelper.isAgentChromeStatusLine(trimmed) -> true
        else -> BookReaderPatterns.TRAILING_OHMYZSH_PROMPT_REGEX.matches(trimmed) ||
            isTrailingExitShellPrompt(trimmed)
    }

    private fun isAgentModeFooterHint(trimmed: String): Boolean {
        val containsHints = listOf("shift+tab", "esc to cancel", "esc to interrupt")
        val prefixHints = listOf("accept edits on", "bypass permissions", "plan mode on")
        return containsHints.any { trimmed.contains(it, ignoreCase = true) } ||
            prefixHints.any { trimmed.startsWith(it, ignoreCase = true) }
    }

    private fun isTrailingExitShellPrompt(trimmed: String): Boolean {
        val isPrompt = trimmed.startsWith("❯ ") || trimmed.startsWith("› ")
        return !isPrompt && (
            BookReaderPatterns.USER_HOST_PROMPT_REGEX.matches(trimmed) ||
                BookReaderPatterns.PATH_PROMPT_REGEX.matches(trimmed) ||
                BookReaderPatterns.BRACKET_PROMPT_REGEX.matches(trimmed)
            )
    }
}
