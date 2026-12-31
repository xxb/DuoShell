/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

enum class BookTextStyle {
    PLAIN,
    BOLD,
    MUTED,
    CODE
}

enum class BookCalloutKind {
    NONE,
    WARNING,
    ERROR
}

enum class BookDiffLineKind {
    ADD,
    REMOVE,
    HUNK,
    META
}

enum class BookContentKind {
    AGENT,
    TERMINAL
}

enum class BookParagraphRole {
    BODY,
    USER_PROMPT,
    COMMAND
}

data class BookTextSpan(
    val text: String,
    val style: BookTextStyle,
    val isItalic: Boolean = false
)

sealed interface BookBlock {
    val anchorLineIndex: Int

    data class Heading(
        override val anchorLineIndex: Int,
        val level: Int,
        val spans: List<BookTextSpan>,
        val isProcessOnly: Boolean = false,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class Paragraph(
        override val anchorLineIndex: Int,
        val spans: List<BookTextSpan>,
        val isProcessOnly: Boolean = false,
        val role: BookParagraphRole = BookParagraphRole.BODY,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class BulletItem(
        override val anchorLineIndex: Int,
        val marker: String,
        val spans: List<BookTextSpan>,
        val isProcessOnly: Boolean = false,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class Quote(
        override val anchorLineIndex: Int,
        val spans: List<BookTextSpan>,
        val isProcessOnly: Boolean = false,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class CodeBlock(
        override val anchorLineIndex: Int,
        val language: String,
        val lines: List<String>,
        val isProcessOnly: Boolean = false,
        val isToolProcess: Boolean = isProcessOnly
    ) : BookBlock

    data class Divider(
        override val anchorLineIndex: Int
    ) : BookBlock
}

fun BookBlock.isProcessBlock(): Boolean = when (this) {
    is BookBlock.Heading -> isProcessOnly
    is BookBlock.Paragraph -> isProcessOnly
    is BookBlock.BulletItem -> isProcessOnly
    is BookBlock.Quote -> isProcessOnly
    is BookBlock.CodeBlock -> isProcessOnly
    is BookBlock.Divider -> false
}

fun BookBlock.isToolProcessBlock(): Boolean = when (this) {
    is BookBlock.Heading -> isToolProcess
    is BookBlock.Paragraph -> isToolProcess
    is BookBlock.BulletItem -> isToolProcess
    is BookBlock.Quote -> isToolProcess
    is BookBlock.CodeBlock -> isToolProcess
    is BookBlock.Divider -> false
}

fun BookBlock.toPlainCopyText(): String = when (this) {
    is BookBlock.Heading -> "${"#".repeat(level.coerceIn(1, 4))} ${spans.joinToString("") { it.text }}"
    is BookBlock.Paragraph -> spans.joinToString("") { it.text }
    is BookBlock.BulletItem -> "$marker ${spans.joinToString("") { it.text }}"
    is BookBlock.Quote -> "> ${spans.joinToString("") { it.text }}"
    is BookBlock.CodeBlock -> buildString {
        append("```")
        if (language.isNotEmpty()) append(language)
        append('\n')
        lines.forEach { line ->
            append(line)
            append('\n')
        }
        append("```")
    }
    is BookBlock.Divider -> "---"
}

data class BookTurn(
    val turnNumber: Int,
    val promptBlocks: List<BookBlock>,
    val progressSegments: List<List<BookBlock>>,
    val bodyBlocks: List<BookBlock>,
    val rawBlocks: List<BookBlock>
) {
    val hasProgressSegments: Boolean
        get() = progressSegments.isNotEmpty()

    val progressSegmentCount: Int
        get() = progressSegments.size

    fun toCopyPlainText(hideProcess: Boolean, includeProgress: Boolean): String {
        val parts = if (!hideProcess) {
            rawBlocks
        } else {
            buildList {
                addAll(promptBlocks)
                if (includeProgress) {
                    for (seg in progressSegments) {
                        addAll(seg)
                    }
                }
                addAll(bodyBlocks)
            }
        }
        return parts.filterNot { it is BookBlock.Divider }.joinToString("\n\n") { it.toPlainCopyText() }
    }
}

data class BookDocument(
    val title: String,
    val sourceLabel: String,
    val blocks: List<BookBlock>,
    val initialAnchorBlockIndex: Int = 0,
    val contentKind: BookContentKind = BookContentKind.TERMINAL,
    val turns: List<BookTurn> = emptyList()
) {
    val hasProcessBlocks: Boolean
        get() = blocks.any { it.isProcessBlock() }

    val defaultCompactMode: Boolean
        get() = contentKind == BookContentKind.AGENT

    fun visibleBlockEntries(compactMode: Boolean): List<Pair<Int, BookBlock>> {
        val out = ArrayList<Pair<Int, BookBlock>>(blocks.size)
        for (idx in blocks.indices) {
            val block = blocks[idx]
            val skipProcess = compactMode && block.isProcessBlock()
            val skipDivider = block is BookBlock.Divider && (out.isEmpty() || out.last().second is BookBlock.Divider)
            if (!skipProcess && !skipDivider) {
                out.add(idx to block)
            }
        }
        while (out.isNotEmpty() && out.last().second is BookBlock.Divider) {
            out.removeAt(out.lastIndex)
        }
        return out
    }

    fun resolveVisibleAnchorIndex(visibleEntries: List<Pair<Int, BookBlock>>): Int {
        if (visibleEntries.isEmpty()) return 0
        val idx = visibleEntries.indexOfFirst { it.first >= initialAnchorBlockIndex }
        return if (idx >= 0) idx else visibleEntries.lastIndex
    }

    fun toPlainText(hideProcess: Boolean): String {
        val visible = visibleBlockEntries(compactMode = hideProcess)
        return visible.joinToString("\n\n") { it.second.toPlainCopyText() }
    }
}

internal object BookReaderConstants {
    const val MAX_TERMINAL_HISTORY_LINES = 600
    const val MAX_AGENT_HISTORY_LINES = 1200
    const val MAX_COMPACT_AGENT_TURNS = 3
}

internal data class RawReaderLine(
    val inLive: Boolean,
    val runs: List<BookTextSpan>,
    val precededByHorizontalRule: Boolean = false,
    val uniformAccentFgToken: Int? = null,
    val strippedBoxEdge: Boolean = false
) {
    val plainText: String by lazy(LazyThreadSafetyMode.NONE) {
        runs.joinToString("") { it.text }
    }
}

internal data class AgentStructuredResult(
    val blocks: List<BookBlock>,
    val anchorIndex: Int,
    val turns: List<BookTurn>
)

internal data class CapturedRow(
    val inLive: Boolean,
    val wrapped: Boolean,
    val spans: List<BookTextSpan>,
    val touchesRightEdge: Boolean = false,
    val uniformAccentFgToken: Int? = null
) {
    val plainText: String by lazy(LazyThreadSafetyMode.NONE) {
        spans.joinToString("") { it.text }
    }
}

internal data class EmulatorSnapshot(
    val rows: List<CapturedRow>,
    val cols: Int,
    val screenRows: Int,
    val looksLikeHct: Boolean
)

internal enum class ParsedBlockRole {
    NORMAL,
    USER_PROMPT,
    ASSISTANT_MARKER,
    PROCESS,
    SHELL_COMMAND,
    DIVIDER
}

internal data class ParsedBlockEntry(
    val block: BookBlock,
    val role: ParsedBlockRole,
    val turnIndex: Int = 0
)

internal enum class BlankDiffAction {
    RESET_HUNK,
    KEEP_HUNK
}

internal data class BuildDocumentSpec(
    val title: String,
    val sourceLabel: String,
    val anchorLineIndex: Int,
    val contentKind: BookContentKind,
    val hasLiveMarker: Boolean
)

internal data class PromptDetectContext(
    val hasExplicitNonGtPrompts: Boolean,
    val hasStyledGtPrompts: Boolean
)
