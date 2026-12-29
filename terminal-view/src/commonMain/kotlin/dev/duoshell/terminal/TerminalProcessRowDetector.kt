/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

const val DEFAULT_PROCESS_ROW_FONT_SCALE: Float = 0.78f
const val MIN_PROCESS_ROW_FONT_SCALE: Float = 0.55f
const val MAX_PROCESS_ROW_FONT_SCALE: Float = 1.00f
const val PROCESS_ROW_SCALE_ACTIVE_EPSILON: Float = 0.99f
internal const val MIN_COMPACT_ROW_HEIGHT_SCALE: Float = 0.62f

private const val STYLE_MATCH_RATIO_THRESHOLD = 0.75f
private const val CONTINUATION_MUTED_RATIO_THRESHOLD = 0.80f
private const val STATUS_PATH_MUTED_RATIO_THRESHOLD = 0.75f
private const val STATUS_CONT_MUTED_RATIO_THRESHOLD = 0.70f
private const val MAX_BG_FILL_RATIO = 0.30f
private const val MIN_STYLED_PROCESS_CELLS = 2
private const val BOTTOM_STATUSLINE_ZONE_ROWS = 6
private const val MAX_STATUS_PATH_LINE_LEN = 110

private val FENCE_REGEX = Regex("""^\s*(`{3,}|~{3,})""")
private val NUMBERED_CODE_REGEX = Regex("""^\s*\d{1,5}\s*(?:[│|:]|\s{2,})\S""")
private val USER_PROMPT_PREFIXES = setOf('❯', '›', '$', '#')
private val PROCESS_BULLET_PREFIXES = listOf("● ", "• ", "✓ ", "✗ ", "○ ", "▸ ", "‣ ", "⚙ ", "🔧 ")
private val CODE_COMMENT_PREFIXES = listOf("//", "/*", "*/", "-- ")
private val THINKING_PREFIXES = listOf(
    "Thought for ",
    "Thought (",
    "Thinking...",
    "Thinking…",
    "Reasoning...",
    "Reasoning…"
)
private val TOOL_ACTION_VERBS = listOf(
    "Ran ",
    "Explored ",
    "Read ",
    "Edited ",
    "Updated ",
    "Wrote ",
    "Created ",
    "Deleted ",
    "Searched ",
    "Listed ",
    "Checked ",
    "Viewed ",
    "Fetched ",
    "Calling ",
    "Running ",
    "Executed ",
    "Inspected ",
    "Patched "
)
private val TOOL_CALL_PAREN_REGEX = Regex(
    """^(?:Read|Edit|MultiEdit|Write|Bash|Grep|Glob|Search|WebFetch|WebSearch|Task|Agent|Update|List|TodoWrite|Tool)\("""
)
private val COLLAPSED_ACTIONS_REGEX = Regex(
    """^(?:…|\.{3})\s*\d+\s+more\s+(?:action|actions|step|steps|tool|tools|line|lines)\b""",
    RegexOption.IGNORE_CASE
)
private val PLUS_LINES_REGEX = Regex("""^\(\+\d+\s+(?:more\s+)?lines?\)$""", RegexOption.IGNORE_CASE)
private val BOX_FRAME_CHARS = setOf('┌', '┐', '├', '┤', '┬', '┴', '┼', '╔', '╗', '╚', '╝', '═', '─', '━', '╭', '╮', '╯')

private val STATUS_CONTEXT_PCT_REGEX = Regex(
    """\b\d+(?:\.\d+)?%\s*(?:/\s*\d+(?:\.\d+)?[km]|\bleft\b|\bcontext\b|\bctx\b)""",
    RegexOption.IGNORE_CASE
)
private val STATUS_TOKEN_RATIO_REGEX = Regex(
    """\b\d+(?:\.\d+)?[km]\s*/\s*\d+(?:\.\d+)?[km]\b""",
    RegexOption.IGNORE_CASE
)
private val STATUS_PATH_BRANCH_REGEX = Regex("""^(?:~/[^\s]*|/[^\s/]+(?:/[^\s]+)*)\s+\([^)\s]+\)(?:\s.*)?$""")
private val STATUS_SHORTCUT_MARKERS = listOf(
    "? for shortcuts",
    "shift+tab",
    "ctrl+c to exit",
    "ctrl+d to exit",
    "/help for commands",
    "esc to interrupt",
    "esc to cancel",
    "ctrl+o to expand",
    "ctrl+r to expand",
    "alt+s board",
    "alt+x dismiss",
    "accept edits",
    "bypass permissions",
    "plan mode",
    "auto ·",
    "full-auto"
)
private val STATUS_MODEL_OR_AGENT_TOKENS = listOf(
    "gemini",
    "claude",
    "opus",
    "sonnet",
    "haiku",
    "gpt-",
    "codex",
    "antigravity",
    "orchestrator",
    "deepseek",
    "qwen",
    "o3-",
    "o4-mini"
)
private val STATUS_STRUCTURE_MARKERS = listOf("·", "•", "|", "~/", "(", "%", "$", "ctx ", "left", "tokens")
private val STATUS_CONT_TOKENS = listOf(
    "·",
    "•",
    "|",
    "~/",
    "%",
    "$",
    "ctx",
    "left",
    "(",
    ")",
    "/",
    "auto",
    "high",
    "medium",
    "low",
    "xhigh",
    "minimal",
    "ctrl+",
    "shift+",
    "alt+",
    "esc",
    "tab",
    "branch",
    "main",
    "master"
)
private val STATUS_QUOTA_MARKERS = listOf("会话 ", "會話 ", "剩余 ", "剩餘 ")
private val STATUS_PROSE_ENDINGS = setOf('.', '。', '!', '！', '?', '？')
private val STATUS_LIST_PREFIX_REGEX = Regex("""^(?:[-*]\s+|\d+\.\s+)""")

fun sanitizeProcessRowFontScale(scale: Float): Float {
    if (!scale.isFinite()) return DEFAULT_PROCESS_ROW_FONT_SCALE
    return scale.coerceIn(MIN_PROCESS_ROW_FONT_SCALE, MAX_PROCESS_ROW_FONT_SCALE)
}

internal data class CompactProcessRowLayout(
    val indentCol: Int,
    val fontScale: Float,
    val advanceScale: Float,
    val preserveFullRowBackground: Boolean = false,
    val heightScale: Float = fontScale.coerceIn(MIN_COMPACT_ROW_HEIGHT_SCALE, 1f)
) {
    fun colLeftX(originX: Float, cellWidth: Float, col: Int): Float = if (col <= indentCol) {
        originX + col * cellWidth
    } else {
        originX + indentCol * cellWidth + (col - indentCol) * cellWidth * advanceScale
    }

    fun spanWidth(cellWidth: Float, col: Int, spanCols: Int): Float =
        colLeftX(0f, cellWidth, col + spanCols) - colLeftX(0f, cellWidth, col)
}

internal data class ProcessRowDetectionRequest(
    val emulator: TerminalEmulator,
    val palette: TerminalPaletteSpec,
    val diffRows: Array<EinkDiffRowHighlight?>?,
    val fontScale: Float,
    val advanceScale: Float,
    val isAgentSessionHint: Boolean? = null
)

private data class RowCellStats(
    val plainText: String,
    val indentCol: Int,
    val nonSpaceCells: Int,
    val italicCells: Int,
    val mutedCells: Int,
    val boldCells: Int,
    val inverseCells: Int,
    val customBgCells: Int
)

private data class RowEligibilityInput(
    val rowIndex: Int,
    val rowsCount: Int,
    val offset: Int,
    val cursorRow: Int,
    val looksLikeHct: Boolean,
    val hasDiffHighlight: Boolean,
    val inCodeFence: Boolean,
    val isFence: Boolean,
    val stats: RowCellStats,
    val trimmed: String
)

private data class StatusContinuationState(
    val prevWasStatusLine: Boolean = false,
    val prevStatusHasCustomBg: Boolean = false,
    val prevRowWrapped: Boolean = false
)

/**
 * Classifies visible terminal rows that represent intermediate AI Agent thinking/tool-chain
 * activity or bottom Agent statuslines (e.g., Antigravity, Pi, Codex, Claude) so
 * [drawTerminalBufferCells] can render them in a smaller, horizontally compact font without
 * disturbing PTY grid dimensions, scrollback, or plain shell / full-screen editor output.
 */
internal object TerminalProcessRowDetector {

    fun detectVisibleProcessRows(request: ProcessRowDetectionRequest): Array<CompactProcessRowLayout?>? {
        val safeScale = sanitizeProcessRowFontScale(request.fontScale)
        val emulator = request.emulator
        val rowsCount = emulator.rows
        val colsCount = emulator.cols
        val canScan = safeScale < PROCESS_ROW_SCALE_ACTIVE_EPSILON &&
            rowsCount > 0 &&
            colsCount > 0 &&
            request.isAgentSessionHint != false
        if (!canScan) return null

        val buf = emulator.activeBuffer
        val offset = emulator.scrollOffset
        val firstRowText = ProcessRowScanner.extractPlainText(buf.getVisibleRow(0, offset), colsCount)
        val looksLikeHct = emulator.isAlternateScreenActive && ProcessRowScanner.looksLikeHctTopBar(firstRowText)
        val blockedByAltScreen = emulator.isAlternateScreenActive && !looksLikeHct && request.isAgentSessionHint != true
        return if (blockedByAltScreen) {
            null
        } else {
            scanVisibleRows(
                request = request,
                safeScale = safeScale,
                looksLikeHct = looksLikeHct
            )
        }
    }

    private fun scanVisibleRows(
        request: ProcessRowDetectionRequest,
        safeScale: Float,
        looksLikeHct: Boolean
    ): Array<CompactProcessRowLayout?>? {
        val emulator = request.emulator
        val buf = emulator.activeBuffer
        val rowsCount = emulator.rows
        val colsCount = emulator.cols
        val offset = emulator.scrollOffset
        val safeAdvance = request.advanceScale.coerceIn(safeScale, 1f)
        val result = arrayOfNulls<CompactProcessRowLayout>(rowsCount)
        var inCodeFence = false
        var prevWasProcess = false
        var prevBlankAfterProcess = false
        var prevStatusState = StatusContinuationState()
        var prevCustomBgCandidate: Pair<Int, Int>? = null
        var anyMatched = false

        for (r in 0 until rowsCount) {
            val rowObj = buf.getVisibleRow(r, offset)
            val stats = ProcessRowScanner.scanRowStats(rowObj, colsCount, request.palette)
            val trimmed = stats.plainText.trim()
            val isFence = FENCE_REGEX.containsMatchIn(trimmed)
            val input = RowEligibilityInput(
                rowIndex = r,
                rowsCount = rowsCount,
                offset = offset,
                cursorRow = emulator.cursorRow,
                looksLikeHct = looksLikeHct,
                hasDiffHighlight = request.diffRows?.getOrNull(r) != null,
                inCodeFence = inCodeFence,
                isFence = isFence,
                stats = stats,
                trimmed = trimmed
            )
            val rowLayout = resolveCompactRowLayout(
                input = input,
                safeScale = safeScale,
                safeAdvance = safeAdvance,
                prevWasProcess = prevWasProcess,
                prevBlankAfterProcess = prevBlankAfterProcess,
                statusState = prevStatusState
            )
            if (rowLayout != null) {
                result[r] = rowLayout
                anyMatched = true
                BottomStatusLineMatcher.maybeBackfillPrevCustomBgHeader(
                    result = result,
                    rowIndex = r,
                    rowLayout = rowLayout,
                    hasCustomBg = stats.customBgCells > 0,
                    prevCandidate = prevCustomBgCandidate
                )
            }
            if (isFence) {
                inCodeFence = !inCodeFence
            }
            val isStatus = rowLayout?.preserveFullRowBackground == true
            val isProcess = rowLayout != null && !isStatus
            prevBlankAfterProcess = trimmed.isEmpty() && prevWasProcess
            prevWasProcess = isProcess
            prevStatusState = StatusContinuationState(
                prevWasStatusLine = isStatus,
                prevStatusHasCustomBg = isStatus && stats.customBgCells > 0,
                prevRowWrapped = rowObj.wrapped
            )
            prevCustomBgCandidate = BottomStatusLineMatcher.nextCustomBgCandidate(input, rowLayout)
        }
        return if (anyMatched) result else null
    }

    /**
     * Lightweight stateless single-row classifier for extra scrollback rows pulled above row 0
     * when variable-height compression frees vertical pixels in normal-screen mode.
     *
     * Because scrollback history above the pull window may be arbitrarily evicted, this classifier
     * intentionally does not track multi-line Markdown code-fence parity across pulled rows; lines
     * inside historical fenced blocks that still match styled/heuristic rules may compress while
     * in the pull window.
     */
    fun classifyScrollbackRow(
        rowObj: TerminalRow,
        colsCount: Int,
        palette: TerminalPaletteSpec,
        fontScale: Float,
        advanceScale: Float
    ): CompactProcessRowLayout? {
        val safeScale = sanitizeProcessRowFontScale(fontScale)
        if (safeScale >= PROCESS_ROW_SCALE_ACTIVE_EPSILON || colsCount <= 0) return null
        val stats = ProcessRowScanner.scanRowStats(rowObj, colsCount, palette)
        val trimmed = stats.plainText.trim()
        val hasBanner = stats.nonSpaceCells == 0 ||
            stats.inverseCells > 0 ||
            stats.customBgCells.toFloat() / stats.nonSpaceCells >= MAX_BG_FILL_RATIO
        val eligible = trimmed.isNotEmpty() &&
            !FENCE_REGEX.containsMatchIn(trimmed) &&
            !hasBanner &&
            !ProcessRowScanner.isExcludedContentLine(trimmed)
        val matched = eligible && (matchesStyledProcessRow(stats, trimmed) || matchesHeuristicProcessPrefix(trimmed))
        return if (matched) {
            CompactProcessRowLayout(
                indentCol = stats.indentCol,
                fontScale = safeScale,
                advanceScale = advanceScale.coerceIn(safeScale, 1f),
                preserveFullRowBackground = false
            )
        } else {
            null
        }
    }

    @Suppress("LongParameterList")
    private fun resolveCompactRowLayout(
        input: RowEligibilityInput,
        safeScale: Float,
        safeAdvance: Float,
        prevWasProcess: Boolean,
        prevBlankAfterProcess: Boolean,
        statusState: StatusContinuationState
    ): CompactProcessRowLayout? {
        val isProcess = isProcessRowEligible(input) &&
            classifyRowAsProcess(
                stats = input.stats,
                trimmed = input.trimmed,
                prevWasProcess = prevWasProcess,
                prevBlankAfterProcess = prevBlankAfterProcess,
                prevRowWrapped = statusState.prevRowWrapped
            )
        val isBottomStatus = !isProcess && BottomStatusLineMatcher.matches(input, statusState)
        return when {
            isProcess -> CompactProcessRowLayout(
                indentCol = input.stats.indentCol,
                fontScale = safeScale,
                advanceScale = safeAdvance,
                preserveFullRowBackground = false
            )
            isBottomStatus -> CompactProcessRowLayout(
                indentCol = input.stats.indentCol,
                fontScale = safeScale,
                advanceScale = safeAdvance,
                preserveFullRowBackground = true
            )
            else -> null
        }
    }

    private fun isProcessRowEligible(input: RowEligibilityInput): Boolean {
        val isChromeOrCursor = (input.looksLikeHct && (input.rowIndex == 0 || input.rowIndex == input.rowsCount - 1)) ||
            (input.offset == 0 && input.rowIndex == input.cursorRow)
        val isCodeOrDiff = input.hasDiffHighlight || input.inCodeFence || input.isFence
        val hasBannerStyle = input.stats.nonSpaceCells == 0 ||
            input.stats.inverseCells > 0 ||
            input.stats.customBgCells.toFloat() / input.stats.nonSpaceCells >= MAX_BG_FILL_RATIO
        return input.trimmed.isNotEmpty() &&
            !isChromeOrCursor &&
            !isCodeOrDiff &&
            !hasBannerStyle &&
            !ProcessRowScanner.isExcludedContentLine(input.trimmed)
    }

    private fun classifyRowAsProcess(
        stats: RowCellStats,
        trimmed: String,
        prevWasProcess: Boolean,
        prevBlankAfterProcess: Boolean,
        prevRowWrapped: Boolean
    ): Boolean = when {
        matchesStyledProcessRow(stats, trimmed) -> true
        matchesHeuristicProcessPrefix(trimmed) -> true
        prevWasProcess && prevRowWrapped -> true
        prevWasProcess && isIndentedProcessContinuation(stats) -> true
        prevBlankAfterProcess && isMutedBlankBridgedContinuation(stats, trimmed) -> true
        else -> false
    }

    private fun isMutedBlankBridgedContinuation(stats: RowCellStats, trimmed: String): Boolean {
        val validShape = stats.nonSpaceCells >= MIN_STYLED_PROCESS_CELLS &&
            stats.boldCells == 0 &&
            CODE_COMMENT_PREFIXES.none { trimmed.startsWith(it) }
        val mutedRatio = if (validShape) stats.mutedCells.toFloat() / stats.nonSpaceCells else 0f
        return mutedRatio >= CONTINUATION_MUTED_RATIO_THRESHOLD
    }

    private fun matchesStyledProcessRow(stats: RowCellStats, trimmed: String): Boolean {
        val validShape = stats.nonSpaceCells >= MIN_STYLED_PROCESS_CELLS &&
            stats.boldCells == 0 &&
            CODE_COMMENT_PREFIXES.none { trimmed.startsWith(it) }
        val italicRatio = if (validShape) stats.italicCells.toFloat() / stats.nonSpaceCells else 0f
        val mutedRatio = if (validShape) stats.mutedCells.toFloat() / stats.nonSpaceCells else 0f
        return italicRatio >= STYLE_MATCH_RATIO_THRESHOLD && mutedRatio >= STYLE_MATCH_RATIO_THRESHOLD
    }

    private fun isIndentedProcessContinuation(stats: RowCellStats): Boolean {
        val validShape = stats.indentCol >= 2 && stats.boldCells == 0 && stats.nonSpaceCells > 0
        val mutedRatio = if (validShape) stats.mutedCells.toFloat() / stats.nonSpaceCells else 0f
        val italicRatio = if (validShape) stats.italicCells.toFloat() / stats.nonSpaceCells else 0f
        return mutedRatio >= CONTINUATION_MUTED_RATIO_THRESHOLD || italicRatio >= CONTINUATION_MUTED_RATIO_THRESHOLD
    }

    private fun matchesHeuristicProcessPrefix(trimmed: String): Boolean {
        val withoutGutter = ProcessRowScanner.stripLeadingGutter(trimmed)
        val body = ProcessRowScanner.stripLeadingProcessBullet(withoutGutter)
        return when {
            withoutGutter.isEmpty() -> false
            withoutGutter.startsWith("└ ") || withoutGutter.startsWith("⎿ ") -> true
            ProcessRowScanner.isBrailleSpinnerLine(withoutGutter) -> true
            COLLAPSED_ACTIONS_REGEX.containsMatchIn(withoutGutter) || PLUS_LINES_REGEX.matches(withoutGutter) -> true
            else ->
                body == "Thought" ||
                    THINKING_PREFIXES.any { body.startsWith(it) } ||
                    TOOL_ACTION_VERBS.any { body.startsWith(it) } ||
                    TOOL_CALL_PAREN_REGEX.containsMatchIn(body)
        }
    }
}

private object BottomStatusLineMatcher {

    fun matches(input: RowEligibilityInput, statusState: StatusContinuationState): Boolean {
        if (!isInEligibleBottomZone(input)) return false
        val trimmed = input.trimmed
        val lower = trimmed.lowercase()
        val hasInteractiveBadge = trimmed.contains("▼ BOT") || trimmed.contains("✓ Copied")
        val looksLikeProse = isNonStatusProseLine(trimmed, lower)
        val matched = when {
            hasInteractiveBadge || looksLikeProse -> false
            matchesStatusContent(trimmed, lower, input.stats) -> true
            statusState.prevWasStatusLine -> matchesWrappedContinuation(trimmed, lower, input.stats, statusState)
            else -> false
        }
        return matched
    }

    fun maybeBackfillPrevCustomBgHeader(
        result: Array<CompactProcessRowLayout?>,
        rowIndex: Int,
        rowLayout: CompactProcessRowLayout,
        hasCustomBg: Boolean,
        prevCandidate: Pair<Int, Int>?
    ) {
        if (prevCandidate == null) return
        val shouldBackfill = rowLayout.preserveFullRowBackground &&
            hasCustomBg &&
            prevCandidate.first == rowIndex - 1 &&
            result[prevCandidate.first] == null
        if (shouldBackfill) {
            result[prevCandidate.first] = rowLayout.copy(indentCol = prevCandidate.second)
        }
    }

    fun nextCustomBgCandidate(input: RowEligibilityInput, rowLayout: CompactProcessRowLayout?): Pair<Int, Int>? =
        if (rowLayout == null && input.stats.customBgCells > 0 && isEligibleCustomBgHeader(input)) {
            input.rowIndex to input.stats.indentCol
        } else {
            null
        }

    fun isEligibleCustomBgHeader(input: RowEligibilityInput): Boolean {
        if (!isInEligibleBottomZone(input)) return false
        val trimmed = input.trimmed
        val lower = trimmed.lowercase()
        return !trimmed.contains("▼ BOT") &&
            !trimmed.contains("✓ Copied") &&
            !isNonStatusProseLine(trimmed, lower)
    }

    private fun isNonStatusProseLine(trimmed: String, lower: String): Boolean =
        STATUS_LIST_PREFIX_REGEX.containsMatchIn(trimmed) ||
            (trimmed.last() in STATUS_PROSE_ENDINGS && !lower.contains("? for shortcuts"))

    private fun matchesWrappedContinuation(
        trimmed: String,
        lower: String,
        stats: RowCellStats,
        statusState: StatusContinuationState
    ): Boolean {
        val sameBgBar = statusState.prevStatusHasCustomBg && stats.customBgCells > 0
        val nonSpace = stats.nonSpaceCells.coerceAtLeast(1)
        val mutedOrItalic = stats.mutedCells.toFloat() / nonSpace >= STATUS_CONT_MUTED_RATIO_THRESHOLD ||
            stats.italicCells.toFloat() / nonSpace >= STATUS_CONT_MUTED_RATIO_THRESHOLD
        val hasStatusToken = STATUS_CONT_TOKENS.any { lower.contains(it) } || trimmed.contains("·")
        return statusState.prevRowWrapped || sameBgBar || mutedOrItalic || hasStatusToken
    }

    private fun isInEligibleBottomZone(input: RowEligibilityInput): Boolean {
        val minRow = (input.rowsCount - BOTTOM_STATUSLINE_ZONE_ROWS)
            .coerceAtLeast(if (input.looksLikeHct) 1 else 0)
        val inBottomZone = input.offset == 0 && input.rowIndex in minRow until input.rowsCount
        val isCursor = input.offset == 0 && input.rowIndex == input.cursorRow
        val isTopBar = input.looksLikeHct && input.rowIndex == 0
        val blocked = isCursor ||
            isTopBar ||
            input.hasDiffHighlight ||
            input.inCodeFence ||
            input.isFence ||
            input.stats.inverseCells > 0
        return inBottomZone &&
            !blocked &&
            input.trimmed.isNotEmpty() &&
            !ProcessRowScanner.isExcludedContentLine(input.trimmed)
    }

    private fun matchesStatusContent(trimmed: String, lower: String, stats: RowCellStats): Boolean {
        val isModelStatus = STATUS_MODEL_OR_AGENT_TOKENS.any { lower.contains(it) } &&
            STATUS_STRUCTURE_MARKERS.any { lower.contains(it) }
        val isSwarmOrQuota = (lower.startsWith("swarm(") && (trimmed.contains('·') || lower.contains("alt+"))) ||
            (STATUS_QUOTA_MARKERS.any { trimmed.contains(it) } && trimmed.any { it.isDigit() })
        return when {
            matchesTelemetryTokens(trimmed, lower) -> true
            STATUS_SHORTCUT_MARKERS.any { lower.contains(it) } -> true
            isModelStatus -> true
            matchesPathFooterLine(trimmed, stats) -> true
            isSwarmOrQuota -> true
            else -> false
        }
    }

    private fun matchesTelemetryTokens(trimmed: String, lower: String): Boolean {
        val hasArrowCounters = trimmed.contains('↑') && trimmed.contains('↓')
        val hasTokenCount = lower.contains("tokens") &&
            (trimmed.contains('·') || trimmed.contains('|') || trimmed.contains('•') || trimmed.contains('/'))
        return hasArrowCounters ||
            hasTokenCount ||
            STATUS_CONTEXT_PCT_REGEX.containsMatchIn(trimmed) ||
            STATUS_TOKEN_RATIO_REGEX.containsMatchIn(trimmed)
    }

    private fun matchesPathFooterLine(trimmed: String, stats: RowCellStats): Boolean {
        if (trimmed.length > MAX_STATUS_PATH_LINE_LEN) return false
        val isPathStart = trimmed.startsWith("~/") || trimmed.startsWith("/")
        val mutedRatio = if (stats.nonSpaceCells > 0) stats.mutedCells.toFloat() / stats.nonSpaceCells else 0f
        val hasSepOrMuted = trimmed.contains('·') ||
            trimmed.contains('•') ||
            mutedRatio >= STATUS_PATH_MUTED_RATIO_THRESHOLD
        return STATUS_PATH_BRANCH_REGEX.matches(trimmed) || (isPathStart && hasSepOrMuted)
    }
}

private object ProcessRowScanner {

    fun isExcludedContentLine(trimmed: String): Boolean =
        isUserPromptLine(trimmed) || isBoxFrameOrTableLine(trimmed) || NUMBERED_CODE_REGEX.containsMatchIn(trimmed)

    private fun isUserPromptLine(trimmed: String): Boolean {
        val first = trimmed[0]
        val isSingleOrSpaced = trimmed.length == 1 || trimmed[1] == ' '
        return (first in USER_PROMPT_PREFIXES && isSingleOrSpaced) || trimmed.startsWith("> ")
    }

    private fun isBoxFrameOrTableLine(trimmed: String): Boolean {
        val first = trimmed[0]
        val isBoxCorner = first in BOX_FRAME_CHARS ||
            trimmed.startsWith("└─") ||
            trimmed.startsWith("╰─") ||
            trimmed.startsWith("├─")
        val isTableRow = first == '│' && trimmed.last() == '│' && trimmed.length >= 3
        return isBoxCorner || isTableRow
    }

    fun stripLeadingGutter(trimmed: String): String {
        val startsWithGutter = trimmed.length >= 2 && (trimmed[0] == '│' || trimmed[0] == '┃')
        return if (startsWithGutter && trimmed[1] == ' ') {
            trimmed.substring(2).trimStart()
        } else {
            trimmed
        }
    }

    fun stripLeadingProcessBullet(text: String): String {
        val matched = PROCESS_BULLET_PREFIXES.firstOrNull { text.startsWith(it) }
        return if (matched != null) text.substring(matched.length).trimStart() else text
    }

    fun isBrailleSpinnerLine(text: String): Boolean =
        text.length >= 3 && text[0].code in 0x2800..0x28FF && text[1] == ' '

    fun looksLikeHctTopBar(firstRowText: String): Boolean = firstRowText.contains('⏏') &&
        (
            firstRowText.contains("[ ? ]") ||
                firstRowText.contains('▾') ||
                firstRowText.contains('▴') ||
                firstRowText.contains('╱') ||
                firstRowText.contains('?')
            )

    fun extractPlainText(row: TerminalRow, cols: Int): String {
        val safeCols = minOf(cols, row.codePoints.size)
        val sb = StringBuilder(safeCols)
        for (c in 0 until safeCols) {
            if ((row.flags[c].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) continue
            val cp = row.codePoints[c]
            if (cp == 0) {
                sb.append(' ')
            } else if (isValidUnicodeCodePoint(cp) && cp !in 0xD800..0xDFFF) {
                sb.appendUnicodeCodePoint(cp)
            }
        }
        return sb.toString().trimEnd()
    }

    fun scanRowStats(row: TerminalRow, cols: Int, palette: TerminalPaletteSpec): RowCellStats {
        val safeCols = minOf(cols, row.codePoints.size)
        val sb = StringBuilder(safeCols)
        var indentCol = -1
        var nonSpace = 0
        var italic = 0
        var muted = 0
        var bold = 0
        var inverse = 0
        var customBg = 0

        for (c in 0 until safeCols) {
            val flag = row.flags[c].toInt()
            if ((flag and AnsiPalette.FLAG_WIDE_CONT) != 0) continue
            val cp = row.codePoints[c]
            if (cp == 0 || cp == ' '.code) {
                sb.append(' ')
            } else {
                if (indentCol < 0) indentCol = c
                appendSafeCodePoint(sb, cp)
                nonSpace++
                if ((flag and AnsiPalette.FLAG_ITALIC) != 0) italic++
                if ((flag and AnsiPalette.FLAG_BOLD) != 0) bold++
                if ((flag and AnsiPalette.FLAG_INVERSE) != 0) inverse++
                if (AnsiPalette.isEinkMutedForeground(row.fgColors[c], flag, palette)) muted++
                if (!AnsiPalette.isDefaultBgToken(row.bgColors[c])) customBg++
            }
        }
        return RowCellStats(
            plainText = sb.toString().trimEnd(),
            indentCol = indentCol.coerceAtLeast(0),
            nonSpaceCells = nonSpace,
            italicCells = italic,
            mutedCells = muted,
            boldCells = bold,
            inverseCells = inverse,
            customBgCells = customBg
        )
    }

    private fun appendSafeCodePoint(sb: StringBuilder, cp: Int) {
        if (isValidUnicodeCodePoint(cp) && cp !in 0xD800..0xDFFF) {
            sb.appendUnicodeCodePoint(cp)
        }
    }
}
