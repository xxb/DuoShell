/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

/**
 * Allocation-free primitive-array terminal row.
 */
class TerminalRow(var cols: Int) {
    var codePoints = IntArray(cols) { ' '.code }
    var fgColors = IntArray(cols) { AnsiPalette.SEMANTIC_DEFAULT_FG }
    var bgColors = IntArray(cols) { AnsiPalette.SEMANTIC_DEFAULT_BG }
    var underlineColors = IntArray(cols) { AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE }
    var flags = ShortArray(cols)
    var wrapped: Boolean = false

    fun clear(fg: Int = AnsiPalette.SEMANTIC_DEFAULT_FG, bg: Int = AnsiPalette.SEMANTIC_DEFAULT_BG) {
        codePoints.fill(' '.code)
        fgColors.fill(fg)
        bgColors.fill(bg)
        underlineColors.fill(AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE)
        flags.fill(0)
        wrapped = false
    }

    fun clearRange(startCol: Int, endColExclusive: Int, fg: Int, bg: Int) {
        val s = startCol.coerceIn(0, cols)
        val e = endColExclusive.coerceIn(s, cols)
        if (s >= e) return
        // Clean orphaned wide character halves at boundaries
        if (s < cols && (flags[s].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0 && s > 0) {
            codePoints[s - 1] = ' '.code
            underlineColors[s - 1] = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
            flags[s - 1] = (flags[s - 1].toInt() and AnsiPalette.FLAG_WIDE_CONT.inv()).toShort()
        }
        if (e < cols && (flags[e].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0 && e > 0) {
            codePoints[e] = ' '.code
            underlineColors[e] = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
            flags[e] = 0
        }
        for (c in s until e) {
            codePoints[c] = ' '.code
            fgColors[c] = fg
            bgColors[c] = bg
            underlineColors[c] = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
            flags[c] = 0
        }
    }

    fun resize(newCols: Int) {
        if (newCols == cols) return
        val nextCp = IntArray(newCols) { ' '.code }
        val nextFg = IntArray(newCols) { AnsiPalette.SEMANTIC_DEFAULT_FG }
        val nextBg = IntArray(newCols) { AnsiPalette.SEMANTIC_DEFAULT_BG }
        val nextUl = IntArray(newCols) { AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE }
        val nextFlags = ShortArray(newCols)
        val copyLen = minOf(cols, newCols)
        codePoints.copyInto(nextCp, destinationOffset = 0, startIndex = 0, endIndex = (0) + (copyLen))
        fgColors.copyInto(nextFg, destinationOffset = 0, startIndex = 0, endIndex = (0) + (copyLen))
        bgColors.copyInto(nextBg, destinationOffset = 0, startIndex = 0, endIndex = (0) + (copyLen))
        underlineColors.copyInto(nextUl, destinationOffset = 0, startIndex = 0, endIndex = (0) + (copyLen))
        flags.copyInto(nextFlags, destinationOffset = 0, startIndex = 0, endIndex = (0) + (copyLen))
        // Prevent split wide character at right edge when shrinking width
        if (newCols < cols && newCols > 0) {
            val lastCp = nextCp[newCols - 1]
            if (WcWidth.width(lastCp) == 2) {
                nextCp[newCols - 1] = ' '.code
                nextUl[newCols - 1] = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
                nextFlags[newCols - 1] = 0
            }
        }
        codePoints = nextCp
        fgColors = nextFg
        bgColors = nextBg
        underlineColors = nextUl
        flags = nextFlags
        cols = newCols
    }

    fun copyFrom(other: TerminalRow) {
        val copyLen = minOf(cols, other.cols)
        clear()
        other.codePoints.copyInto(codePoints, destinationOffset = 0, startIndex = 0, endIndex = (0) + (copyLen))
        other.fgColors.copyInto(fgColors, destinationOffset = 0, startIndex = 0, endIndex = (0) + (copyLen))
        other.bgColors.copyInto(bgColors, destinationOffset = 0, startIndex = 0, endIndex = (0) + (copyLen))
        other.underlineColors.copyInto(
            underlineColors,
            destinationOffset = 0,
            startIndex = 0,
            endIndex = (0) + (copyLen)
        )
        other.flags.copyInto(flags, destinationOffset = 0, startIndex = 0, endIndex = (0) + (copyLen))
        wrapped = other.wrapped
    }

    fun toPlainString(): String {
        val sb = StringBuilder(cols)
        var lastNonSpace = -1
        for (c in 0 until cols) {
            if ((flags[c].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) continue
            val cp = codePoints[c]
            if (cp != ' '.code && cp != 0) lastNonSpace = sb.length
            val safeCp = when {
                cp == 0 -> ' '.code
                isValidUnicodeCodePoint(cp) && cp !in 0xD800..0xDFFF -> cp
                else -> 0xFFFD
            }
            sb.appendUnicodeCodePoint(safeCp)
        }
        return if (lastNonSpace < 0) "" else sb.substring(0, (lastNonSpace + 1).coerceAtMost(sb.length))
    }
}

/**
 * Manages active screen rows plus optional scrollback history buffer.
 */
class TerminalScreenBuffer(
    cols: Int,
    rows: Int,
    private val maxScrollback: Int
) {
    var cols: Int = cols
        private set
    var rows: Int = rows
        private set

    private val screenRows = ArrayList<TerminalRow>(rows).apply {
        repeat(rows) { add(TerminalRow(cols)) }
    }
    private val scrollback = ArrayDeque<TerminalRow>()

    val scrollbackSize: Int get() = scrollback.size
    var scrollbackEvictedLines: Long = 0L
        private set

    fun getScreenRow(row: Int): TerminalRow = screenRows[row.coerceIn(0, rows - 1)]

    /**
     * Converts a viewport-relative row index into a monotonic logical row index across scrollback + screen.
     */
    fun viewportRowToLogicalRow(screenRow: Int, scrollOffset: Int): Long {
        val clampedOffset = scrollOffset.coerceIn(0, scrollback.size)
        return scrollbackEvictedLines + (scrollback.size - clampedOffset) + screenRow
    }

    /**
     * Translates a monotonic logical row index back to the current viewport-relative row index.
     */
    fun logicalRowToViewportRow(logicalRow: Long, scrollOffset: Int): Int {
        val clampedOffset = scrollOffset.coerceIn(0, scrollback.size)
        val topLogicalRow = scrollbackEvictedLines + (scrollback.size - clampedOffset)
        return (logicalRow - topLogicalRow).toInt()
    }

    /**
     * Returns the row at a signed offset from the top of the current viewport, or null if out of buffer bounds.
     */
    fun getRowByViewportDelta(viewportRow: Int, scrollOffset: Int): TerminalRow? {
        val clampedOffset = scrollOffset.coerceIn(0, scrollback.size)
        val combinedIndex = scrollback.size - clampedOffset + viewportRow
        return when {
            combinedIndex < 0 -> null
            combinedIndex < scrollback.size -> scrollback[combinedIndex]
            combinedIndex - scrollback.size < rows -> screenRows[combinedIndex - scrollback.size]
            else -> null
        }
    }

    /**
     * Access combined history + active screen row:
     * offset 0 = current live bottom screen, offset > 0 = scrolled up by `offset` lines.
     */
    fun getVisibleRow(screenRow: Int, scrollOffset: Int): TerminalRow {
        val clampedOffset = scrollOffset.coerceIn(0, scrollback.size)
        if (clampedOffset == 0) return screenRows[screenRow]
        val combinedIndex = scrollback.size - clampedOffset + screenRow
        return if (combinedIndex < scrollback.size) {
            scrollback[combinedIndex]
        } else {
            screenRows[(combinedIndex - scrollback.size).coerceIn(0, rows - 1)]
        }
    }

    fun setCell(row: Int, col: Int, codePoint: Int, width: Int, fg: Int, bg: Int, styleFlags: Int) {
        setCell(row, col, codePoint, width, fg, bg, styleFlags, AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE)
    }

    @Suppress("LongParameterList")
    fun setCell(
        row: Int,
        col: Int,
        codePoint: Int,
        width: Int,
        fg: Int,
        bg: Int,
        styleFlags: Int,
        underlineColor: Int
    ) {
        if (row !in 0 until rows || col !in 0 until cols) return
        val r = screenRows[row]

        // If overwriting continuation cell of a previous wide char, erase its lead cell
        if ((r.flags[col].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0 && col > 0) {
            r.codePoints[col - 1] = ' '.code
            r.underlineColors[col - 1] = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
            r.flags[col - 1] = 0
        }
        // If overwriting lead cell of a previous wide char, erase its continuation cell
        if (col + 1 < cols && (r.flags[col + 1].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) {
            r.codePoints[col + 1] = ' '.code
            r.underlineColors[col + 1] = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
            r.flags[col + 1] = 0
        }

        if (width == 2) {
            if (col + 1 >= cols) {
                // Not enough room at right edge: mark synthetic wrap padding
                r.codePoints[col] = ' '.code
                r.fgColors[col] = fg
                r.bgColors[col] = bg
                r.underlineColors[col] = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
                r.flags[col] = (styleFlags or AnsiPalette.FLAG_WIDE_WRAP_PAD).toShort()
                return
            }
            // Also clean any wide char whose lead was at col + 1
            if (col + 2 < cols && (r.flags[col + 2].toInt() and AnsiPalette.FLAG_WIDE_CONT) != 0) {
                r.codePoints[col + 2] = ' '.code
                r.underlineColors[col + 2] = AnsiPalette.SEMANTIC_DEFAULT_UNDERLINE
                r.flags[col + 2] = 0
            }
            r.codePoints[col] = codePoint
            r.fgColors[col] = fg
            r.bgColors[col] = bg
            r.underlineColors[col] = underlineColor
            r.flags[col] = styleFlags.toShort()

            r.codePoints[col + 1] = ' '.code
            r.fgColors[col + 1] = fg
            r.bgColors[col + 1] = bg
            r.underlineColors[col + 1] = underlineColor
            r.flags[col + 1] = (styleFlags or AnsiPalette.FLAG_WIDE_CONT).toShort()
        } else {
            r.codePoints[col] = codePoint
            r.fgColors[col] = fg
            r.bgColors[col] = bg
            r.underlineColors[col] = underlineColor
            r.flags[col] = styleFlags.toShort()
        }
    }

    fun scrollUp(topMargin: Int, bottomMargin: Int, count: Int, fg: Int, bg: Int, recordScrollback: Boolean) {
        val top = topMargin.coerceIn(0, rows - 1)
        val bot = bottomMargin.coerceIn(top, rows - 1)
        val lines = count.coerceAtMost(bot - top + 1)
        repeat(lines) {
            val evicted = screenRows.removeAt(top)
            if (recordScrollback && top == 0 && maxScrollback > 0) {
                if (scrollback.size >= maxScrollback) {
                    val recycled = scrollback.removeFirst()
                    scrollbackEvictedLines++
                    recycled.resize(cols)
                    recycled.copyFrom(evicted)
                    scrollback.addLast(recycled)
                } else {
                    val copy = TerminalRow(cols).also { it.copyFrom(evicted) }
                    scrollback.addLast(copy)
                }
            }
            evicted.clear(fg, bg)
            screenRows.add(bot, evicted)
        }
    }

    fun scrollDown(topMargin: Int, bottomMargin: Int, count: Int, fg: Int, bg: Int) {
        val top = topMargin.coerceIn(0, rows - 1)
        val bot = bottomMargin.coerceIn(top, rows - 1)
        val lines = count.coerceAtMost(bot - top + 1)
        repeat(lines) {
            val evicted = screenRows.removeAt(bot)
            evicted.clear(fg, bg)
            screenRows.add(top, evicted)
        }
    }

    fun insertChars(row: Int, col: Int, count: Int, fg: Int, bg: Int) {
        if (row !in 0 until rows || col !in 0 until cols) return
        val r = screenRows[row]
        val shift = count.coerceIn(1, cols - col)
        for (c in cols - 1 downTo col + shift) {
            r.codePoints[c] = r.codePoints[c - shift]
            r.fgColors[c] = r.fgColors[c - shift]
            r.bgColors[c] = r.bgColors[c - shift]
            r.underlineColors[c] = r.underlineColors[c - shift]
            r.flags[c] = r.flags[c - shift]
        }
        r.clearRange(col, col + shift, fg, bg)
    }

    fun deleteChars(row: Int, col: Int, count: Int, fg: Int, bg: Int) {
        if (row !in 0 until rows || col !in 0 until cols) return
        val r = screenRows[row]
        val shift = count.coerceIn(1, cols - col)
        for (c in col until cols - shift) {
            r.codePoints[c] = r.codePoints[c + shift]
            r.fgColors[c] = r.fgColors[c + shift]
            r.bgColors[c] = r.bgColors[c + shift]
            r.underlineColors[c] = r.underlineColors[c + shift]
            r.flags[c] = r.flags[c + shift]
        }
        r.clearRange(cols - shift, cols, fg, bg)
    }

    fun clearScreen(fg: Int = AnsiPalette.SEMANTIC_DEFAULT_FG, bg: Int = AnsiPalette.SEMANTIC_DEFAULT_BG) {
        for (r in screenRows) r.clear(fg, bg)
    }

    fun clearScrollback() {
        scrollbackEvictedLines += scrollback.size
        scrollback.clear()
    }

    /**
     * Resize terminal grid preserving visible history around cursorRow cleanly.
     * Returns updated cursorRow in `[0, newRows - 1]`.
     */
    fun resize(newCols: Int, newRows: Int, cursorRow: Int): Int {
        val targetCols = newCols.coerceAtLeast(10)
        val targetRows = newRows.coerceAtLeast(4)

        for (r in scrollback) r.resize(targetCols)
        for (r in screenRows) r.resize(targetCols)
        cols = targetCols

        var newCursorRow = cursorRow.coerceIn(0, rows - 1)
        if (targetRows < rows) {
            var toRemove = rows - targetRows
            // Trim blank bottom rows below cursor first
            while (toRemove > 0 && screenRows.size - 1 > newCursorRow && screenRows.last().toPlainString().isEmpty()) {
                screenRows.removeAt(screenRows.lastIndex)
                toRemove--
            }
            // Push top rows into scrollback for remaining delta
            while (toRemove > 0 && screenRows.size > targetRows) {
                val top = screenRows.removeAt(0)
                if (maxScrollback > 0) {
                    if (scrollback.size >= maxScrollback) {
                        scrollback.removeFirst()
                        scrollbackEvictedLines++
                    }
                    scrollback.addLast(top)
                }
                newCursorRow = (newCursorRow - 1).coerceAtLeast(0)
                toRemove--
            }
        } else if (targetRows > rows) {
            var toAdd = targetRows - rows
            // Pull back from scrollback if available so lines reappear naturally!
            while (toAdd > 0 && scrollback.isNotEmpty() && maxScrollback > 0) {
                val pulled = scrollback.removeLast()
                pulled.resize(targetCols)
                screenRows.add(0, pulled)
                newCursorRow++
                toAdd--
            }
            while (toAdd > 0) {
                screenRows.add(TerminalRow(targetCols))
                toAdd--
            }
        }

        rows = targetRows
        return newCursorRow.coerceIn(0, rows - 1)
    }

    /**
     * Resize a scrollback-free alternate screen anchored at row 0: rows are added or trimmed
     * strictly at the bottom so top status/tab bars never scroll off during transient shrinks.
     */
    fun resizeTopAnchored(newCols: Int, newRows: Int, cursorRow: Int): Int {
        val targetCols = newCols.coerceAtLeast(10)
        val targetRows = newRows.coerceAtLeast(4)

        for (r in screenRows) r.resize(targetCols)
        cols = targetCols

        while (screenRows.size > targetRows) {
            screenRows.removeAt(screenRows.lastIndex)
        }
        while (screenRows.size < targetRows) {
            screenRows.add(TerminalRow(targetCols))
        }

        rows = targetRows
        return cursorRow.coerceIn(0, rows - 1)
    }

    fun dumpVisibleText(): String = (0 until rows).joinToString("\n") { screenRows[it].toPlainString() }.trimEnd()
}
