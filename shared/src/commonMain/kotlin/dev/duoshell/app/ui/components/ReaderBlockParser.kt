/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

internal object ReaderBlockParser {
    fun buildBookDocument(rawLines: List<RawReaderLine>, spec: BuildDocumentSpec): BookDocument {
        val collapsed = collapseBlankLines(rawLines)
        val parsedEntries = parseLogicalLinesToEntries(collapsed, spec.contentKind)
        return if (spec.contentKind == BookContentKind.AGENT) {
            val structured = ReaderTurnSegmenter.structureAgentEntries(parsedEntries)
            BookDocument(
                title = spec.title,
                sourceLabel = spec.sourceLabel,
                blocks = structured.blocks,
                initialAnchorBlockIndex = structured.anchorIndex,
                contentKind = spec.contentKind,
                turns = structured.turns
            )
        } else {
            val (blocks, targetBlock) = ReaderTurnSegmenter.structureTerminalEntries(
                entries = parsedEntries,
                anchorLineIndex = spec.anchorLineIndex,
                hasLiveMarker = spec.hasLiveMarker
            )
            BookDocument(
                title = spec.title,
                sourceLabel = spec.sourceLabel,
                blocks = blocks,
                initialAnchorBlockIndex = targetBlock,
                contentKind = spec.contentKind
            )
        }
    }

    private fun collapseBlankLines(lines: List<RawReaderLine>): List<Pair<Int, RawReaderLine>> {
        val out = ArrayList<Pair<Int, RawReaderLine>>(lines.size)
        var prevBlank = true
        for ((idx, line) in lines.withIndex()) {
            val blank = line.plainText.isBlank()
            if (!blank || !prevBlank) {
                prevBlank = blank
                out.add(idx to line)
            }
        }
        while (out.lastOrNull()?.second?.plainText?.isBlank() == true) {
            out.removeAt(out.lastIndex)
        }
        return out
    }

    private fun parseLogicalLinesToEntries(
        lines: List<Pair<Int, RawReaderLine>>,
        contentKind: BookContentKind
    ): List<ParsedBlockEntry> {
        val entries = mutableListOf<ParsedBlockEntry>()
        val isAgent = contentKind == BookContentKind.AGENT
        val promptCtx = if (isAgent) {
            ReaderPromptClassifier.buildPromptDetectContext(lines)
        } else {
            PromptDetectContext(hasExplicitNonGtPrompts = false, hasStyledGtPrompts = false)
        }
        val firstNonBlankPos = lines.indexOfFirst { it.second.plainText.isNotBlank() }
        var idx = 0
        var inProcessContinuation = false

        while (idx < lines.size) {
            val (lineIdx, line) = lines[idx]
            val text = line.plainText
            val trimmed = text.trim()
            val codeOrTable = if (trimmed.isNotEmpty()) {
                ProtectedBlockParser.tryParseProtectedBlock(
                    lines,
                    idx
                )
            } else {
                null
            }
            when {
                trimmed.isEmpty() -> {
                    inProcessContinuation = false
                    idx++
                }
                codeOrTable != null -> {
                    entries.add(ParsedBlockEntry(block = codeOrTable.first, role = ParsedBlockRole.NORMAL))
                    inProcessContinuation = false
                    idx = codeOrTable.second
                }
                BookReaderPatterns.DIVIDER_REGEX.matches(text) -> {
                    entries.add(ParsedBlockEntry(block = BookBlock.Divider(lineIdx), role = ParsedBlockRole.DIVIDER))
                    inProcessContinuation = false
                    idx++
                }
                else -> {
                    val scanCtx = BlockScanContext(isAgent, inProcessContinuation, promptCtx, firstNonBlankPos)
                    val parsed = tryParseStructuredOrBulletEntry(lines, idx, scanCtx)
                        ?: consumeParagraphEntry(lines, idx, scanCtx)
                    entries.add(parsed.first)
                    inProcessContinuation = parsed.first.role == ParsedBlockRole.PROCESS
                    idx = parsed.second
                }
            }
        }
        return entries
    }

    private fun tryParseStructuredOrBulletEntry(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        scanCtx: BlockScanContext
    ): Pair<ParsedBlockEntry, Int>? {
        val (lineIdx, line) = lines[startIdx]
        val text = line.plainText
        val trimmed = text.trim()
        val role = BookReaderLineRoleClassifier.classifyLineRole(
            line = line,
            trimmed = trimmed,
            scanCtx = scanCtx,
            isFirstLine = startIdx == scanCtx.firstNonBlankPos
        )
        val isProcess = role == ParsedBlockRole.PROCESS
        val headingMatch = BookReaderPatterns.HEADING_REGEX.matchEntire(trimmed)
        val listMatch = BookReaderPatterns.UNORDERED_LIST_REGEX.matchEntire(text)
            ?: BookReaderPatterns.ORDERED_LIST_REGEX.matchEntire(text)
        return when {
            role == ParsedBlockRole.USER_PROMPT -> consumeUserPromptEntry(lines, startIdx, scanCtx)
            role == ParsedBlockRole.SHELL_COMMAND -> ParsedBlockEntry(
                block = BookBlock.Paragraph(
                    anchorLineIndex = lineIdx,
                    spans = expandInlineMarkdown(line.runs, null),
                    isProcessOnly = false,
                    role = BookParagraphRole.COMMAND
                ),
                role = role
            ) to (startIdx + 1)
            headingMatch != null -> buildHeadingEntry(lineIdx, text, line.runs, headingMatch.groupValues[1].length, role) to
                (startIdx + 1)
            trimmed.startsWith("> ") -> {
                val stripped = dropPrefixChars(line.runs, text.indexOf('>') + 2)
                    .toMutableList()
                    .also { trimLeadingWhitespace(it) }
                ParsedBlockEntry(
                    block = BookBlock.Quote(lineIdx, expandInlineMarkdown(stripped, null), isProcessOnly = isProcess),
                    role = role
                ) to (startIdx + 1)
            }
            listMatch != null -> consumeBulletEntry(lines, startIdx, listMatch.groupValues[1], role, scanCtx)
            ReaderStylePredicates.isStandaloneBoldHeading(line.runs, trimmed, isProcess) -> {
                val clean = line.runs.toMutableList().also { trimLeadingWhitespace(it) }
                ParsedBlockEntry(
                    BookBlock.Heading(lineIdx, 3, expandInlineMarkdown(clean, BookTextStyle.BOLD), isProcessOnly = false),
                    role = role
                ) to (startIdx + 1)
            }
            else -> null
        }
    }

    private fun buildHeadingEntry(
        lineIdx: Int,
        text: String,
        runs: List<BookTextSpan>,
        level: Int,
        role: ParsedBlockRole
    ): ParsedBlockEntry {
        val stripped = dropPrefixChars(runs, text.indexOf('#') + level + 1)
            .toMutableList()
            .also { trimLeadingWhitespace(it) }
        return ParsedBlockEntry(
            block = BookBlock.Heading(
                anchorLineIndex = lineIdx,
                level = level,
                spans = expandInlineMarkdown(stripped, BookTextStyle.BOLD),
                isProcessOnly = role == ParsedBlockRole.PROCESS
            ),
            role = role
        )
    }

    private fun consumeUserPromptEntry(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        scanCtx: BlockScanContext
    ): Pair<ParsedBlockEntry, Int> {
        val anchorIdx = lines[startIdx].first
        val mergedRuns = lines[startIdx].second.runs.toMutableList()
        if (scanCtx.isAgent) {
            trimLeadingWhitespace(mergedRuns)
        }
        val nextIdx = BookReaderProseMerger.mergeUserPromptContinuationLines(lines, startIdx, mergedRuns, scanCtx)
        val entry = ParsedBlockEntry(
            block = BookBlock.Paragraph(
                anchorLineIndex = anchorIdx,
                spans = expandInlineMarkdown(mergedRuns, null),
                isProcessOnly = false,
                role = BookParagraphRole.USER_PROMPT
            ),
            role = ParsedBlockRole.USER_PROMPT
        )
        return entry to nextIdx
    }

    private fun consumeBulletEntry(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        markerRaw: String,
        role: ParsedBlockRole,
        scanCtx: BlockScanContext
    ): Pair<ParsedBlockEntry, Int> {
        val (anchorIdx, firstLine) = lines[startIdx]
        val text = firstLine.plainText
        val isProcess = role == ParsedBlockRole.PROCESS
        val bodyStart = text.indexOf(markerRaw) + markerRaw.length + 1
        val mergedRuns = dropPrefixChars(firstLine.runs, bodyStart).toMutableList().also { trimLeadingWhitespace(it) }
        val marker = if (markerRaw in listOf("-", "*", "+")) "•" else markerRaw
        val markerLeadIndent = text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val rule = ProseMergeRule(
            isAgent = scanCtx.isAgent,
            firstRole = role,
            promptCtx = scanCtx.promptCtx,
            minContinuationIndent = markerLeadIndent + 2
        )
        val nextIdx = BookReaderProseMerger.mergeContinuationLines(lines, startIdx, mergedRuns, rule, isProcess)
        val entry = ParsedBlockEntry(
            block = BookBlock.BulletItem(
                anchorLineIndex = anchorIdx,
                marker = marker,
                spans = expandInlineMarkdown(mergedRuns, null),
                isProcessOnly = isProcess
            ),
            role = role
        )
        return entry to nextIdx
    }

    private fun consumeParagraphEntry(
        lines: List<Pair<Int, RawReaderLine>>,
        startIdx: Int,
        scanCtx: BlockScanContext
    ): Pair<ParsedBlockEntry, Int> {
        val anchorIdx = lines[startIdx].first
        val firstLine = lines[startIdx].second
        val firstRole = BookReaderLineRoleClassifier.classifyLineRole(
            line = firstLine,
            trimmed = firstLine.plainText.trim(),
            scanCtx = scanCtx,
            isFirstLine = startIdx == scanCtx.firstNonBlankPos
        )
        val firstProcess = firstRole == ParsedBlockRole.PROCESS
        val mergedRuns = mutableListOf<BookTextSpan>()
        appendRuns(mergedRuns, firstLine.runs)
        val rule = ProseMergeRule(scanCtx.isAgent, firstRole, scanCtx.promptCtx)
        val cursor = BookReaderProseMerger.mergeContinuationLines(lines, startIdx, mergedRuns, rule, firstProcess)
        if (firstRole == ParsedBlockRole.ASSISTANT_MARKER) {
            stripLeadingAssistantMarker(mergedRuns)
        } else if (scanCtx.isAgent && !firstProcess) {
            trimLeadingWhitespace(mergedRuns)
        }
        return ParsedBlockEntry(
            block = BookBlock.Paragraph(
                anchorLineIndex = anchorIdx,
                spans = expandInlineMarkdown(mergedRuns, null),
                isProcessOnly = firstProcess
            ),
            role = firstRole
        ) to cursor
    }
}
