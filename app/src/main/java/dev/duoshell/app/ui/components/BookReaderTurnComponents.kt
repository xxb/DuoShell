/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.i18n.OverlayStrings

private const val PROMPT_ITEM_KEY = -100
private const val PROGRESS_TOGGLE_ITEM_KEY = -200
private const val EMPTY_TURN_ITEM_KEY = -300
private const val PROMPT_COLLAPSED_MAX_LINES = 3

internal sealed interface BookViewportItem {
    val itemKey: Int

    data class PromptHeader(
        override val itemKey: Int,
        val turnNumber: Int,
        val totalTurns: Int,
        val promptText: String,
        val spans: List<BookTextSpan>
    ) : BookViewportItem

    data class ProgressToggle(
        override val itemKey: Int,
        val segmentCount: Int,
        val expanded: Boolean
    ) : BookViewportItem

    data class BlockItem(
        override val itemKey: Int,
        val blockKey: Int,
        val block: BookBlock,
        val isProgressSegment: Boolean = false
    ) : BookViewportItem

    data class TurnNoBodyNotice(
        override val itemKey: Int,
        val hasRawProcess: Boolean
    ) : BookViewportItem
}

internal data class BookTurnViewportBuildSpec(
    val turn: BookTurn,
    val turnPosition: Int,
    val totalTurns: Int,
    val hideProcess: Boolean,
    val progressExpanded: Boolean
)

internal data class BookTurnRenderPlan(
    val isPerTurnMode: Boolean,
    val safeTurnIndex: Int,
    val turnCount: Int,
    val activeTurn: BookTurn?,
    val progressExpanded: Boolean,
    val promptExpanded: Boolean,
    val viewportItems: List<BookViewportItem>,
    val anchorVisibleIndex: Int,
    val copySourceText: String
)

internal fun resolveBookTurnRenderPlan(
    document: BookDocument,
    hideProcess: Boolean,
    selectedTurnIndex: Int,
    expandedProgressTurns: Set<Int>,
    expandedPromptTurns: Set<Int>
): BookTurnRenderPlan {
    val isPerTurnMode = document.contentKind == BookContentKind.AGENT && document.turns.isNotEmpty()
    val safeTurnIndex = if (isPerTurnMode) {
        selectedTurnIndex.coerceIn(0, document.turns.lastIndex)
    } else {
        0
    }
    val activeTurn = if (isPerTurnMode) document.turns[safeTurnIndex] else null
    val progressExpanded = isPerTurnMode && safeTurnIndex in expandedProgressTurns
    val promptExpanded = isPerTurnMode && safeTurnIndex in expandedPromptTurns
    val flatEntries = if (isPerTurnMode) emptyList() else document.visibleBlockEntries(hideProcess)
    val viewportItems = if (activeTurn != null) {
        buildTurnViewportItems(
            BookTurnViewportBuildSpec(
                turn = activeTurn,
                turnPosition = safeTurnIndex,
                totalTurns = document.turns.size,
                hideProcess = hideProcess,
                progressExpanded = progressExpanded
            )
        )
    } else {
        buildFlatViewportItems(flatEntries)
    }
    val anchorVisibleIndex = if (isPerTurnMode) 0 else document.resolveVisibleAnchorIndex(flatEntries)
    val copySourceText = activeTurn?.toCopyPlainText(
        hideProcess = hideProcess,
        includeProgress = progressExpanded
    ) ?: document.toPlainText(hideProcess = hideProcess)
    return BookTurnRenderPlan(
        isPerTurnMode = isPerTurnMode,
        safeTurnIndex = safeTurnIndex,
        turnCount = document.turns.size,
        activeTurn = activeTurn,
        progressExpanded = progressExpanded,
        promptExpanded = promptExpanded,
        viewportItems = viewportItems,
        anchorVisibleIndex = anchorVisibleIndex,
        copySourceText = copySourceText
    )
}

/**
 * Builds the item list rendered inside the reader viewport for a single [BookTurn], guaranteeing
 * that scrolling, paging, and copying remain strictly isolated within that turn.
 */
internal fun buildTurnViewportItems(spec: BookTurnViewportBuildSpec): List<BookViewportItem> {
    val turn = spec.turn
    if (!spec.hideProcess) {
        return turn.rawBlocks.mapIndexed { idx, block ->
            BookViewportItem.BlockItem(
                itemKey = idx,
                blockKey = idx,
                block = block,
                isProgressSegment = false
            )
        }
    }

    val out = mutableListOf<BookViewportItem>()
    var nextKey = 0

    buildCombinedPromptSpans(turn.promptBlocks)?.let { (promptText, promptSpans) ->
        out.add(
            BookViewportItem.PromptHeader(
                itemKey = PROMPT_ITEM_KEY,
                turnNumber = spec.turnPosition + 1,
                totalTurns = spec.totalTurns,
                promptText = promptText,
                spans = promptSpans
            )
        )
    }

    if (turn.hasProgressSegments) {
        out.add(
            BookViewportItem.ProgressToggle(
                itemKey = PROGRESS_TOGGLE_ITEM_KEY,
                segmentCount = turn.progressSegmentCount,
                expanded = spec.progressExpanded
            )
        )
        if (spec.progressExpanded) {
            nextKey = appendExpandedProgressSegments(out, turn, nextKey)
        }
    }

    for (block in turn.bodyBlocks) {
        out.add(
            BookViewportItem.BlockItem(
                itemKey = nextKey,
                blockKey = nextKey,
                block = block,
                isProgressSegment = false
            )
        )
        nextKey++
    }

    if (turn.bodyBlocks.isEmpty() && !turn.hasProgressSegments) {
        out.add(
            BookViewportItem.TurnNoBodyNotice(
                itemKey = EMPTY_TURN_ITEM_KEY,
                hasRawProcess = turn.rawBlocks.any { it.isProcessBlock() }
            )
        )
    }
    return out
}

internal fun buildFlatViewportItems(entries: List<Pair<Int, BookBlock>>): List<BookViewportItem> =
    entries.map { (blockKey, block) ->
        BookViewportItem.BlockItem(
            itemKey = blockKey,
            blockKey = blockKey,
            block = block,
            isProgressSegment = false
        )
    }

private fun appendExpandedProgressSegments(out: MutableList<BookViewportItem>, turn: BookTurn, startKey: Int): Int {
    var nextKey = startKey
    turn.progressSegments.forEachIndexed { segIdx, segment ->
        if (segIdx > 0) {
            out.add(
                BookViewportItem.BlockItem(
                    itemKey = nextKey,
                    blockKey = nextKey,
                    block = BookBlock.Divider(nextKey),
                    isProgressSegment = true
                )
            )
            nextKey++
        }
        for (block in segment) {
            out.add(
                BookViewportItem.BlockItem(
                    itemKey = nextKey,
                    blockKey = nextKey,
                    block = block,
                    isProgressSegment = true
                )
            )
            nextKey++
        }
    }
    if (turn.bodyBlocks.isNotEmpty()) {
        out.add(
            BookViewportItem.BlockItem(
                itemKey = nextKey,
                blockKey = nextKey,
                block = BookBlock.Divider(nextKey),
                isProgressSegment = false
            )
        )
        nextKey++
    }
    return nextKey
}

private fun buildCombinedPromptSpans(promptBlocks: List<BookBlock>): Pair<String, List<BookTextSpan>>? {
    if (promptBlocks.isEmpty()) return null
    val merged = mutableListOf<BookTextSpan>()
    promptBlocks.forEachIndexed { index, block ->
        val rawSpans = when (block) {
            is BookBlock.Paragraph -> block.spans
            else -> listOf(BookTextSpan(block.toPlainCopyText(), BookTextStyle.PLAIN))
        }
        val cleanSpans = stripUserPromptDisplayPrefix(rawSpans).ifEmpty { rawSpans }
        if (index > 0 && merged.isNotEmpty()) {
            merged.add(BookTextSpan("\n", BookTextStyle.PLAIN))
        }
        merged.addAll(cleanSpans)
    }
    val plain = merged.joinToString("") { it.text }.trim()
    if (plain.isEmpty()) return null
    return plain to merged
}

internal fun resolveBookTurnChipLabel(
    turnIndex: Int,
    turnCount: Int,
    overlays: OverlayStrings,
    compact: Boolean = false
): String {
    val distanceFromLatest = (turnCount - 1 - turnIndex).coerceAtLeast(0)
    return when (distanceFromLatest) {
        0 -> overlays.readerTurnLatest
        1 -> if (compact) "-1" else overlays.readerTurnPrevious
        2 -> if (compact) "-2" else overlays.readerTurnEarlier
        else -> "-$distanceFromLatest"
    }
}

internal fun resolveBookTurnStepIndex(currentIndex: Int, delta: Int, turnCount: Int): Int {
    if (turnCount <= 0) return 0
    return (currentIndex + delta).coerceIn(0, turnCount - 1)
}

@Composable
internal fun BookTurnSwitcherBar(
    turnCount: Int,
    selectedTurnIndex: Int,
    palette: BookReaderPalette,
    onSelectTurn: (Int) -> Unit
) {
    if (turnCount <= 1) return
    val strings = LocalAppStrings.current
    val iconColor = if (palette.isEink) palette.ink else palette.mutedInk
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.toolbarBackground)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        BookTurnStepArrowButton(
            pointingRight = false,
            enabled = selectedTurnIndex > 0,
            contentDescription = strings.overlays.readerPrevTurn,
            palette = palette,
            onClick = { onSelectTurn(resolveBookTurnStepIndex(selectedTurnIndex, -1, turnCount)) }
        )

        DisableSelection {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookChatBubbleIcon(
                    color = iconColor,
                    modifier = Modifier.size(16.dp)
                )
                BookTurnDotTrack(
                    turnCount = turnCount,
                    selectedTurnIndex = selectedTurnIndex,
                    palette = palette,
                    onSelectTurn = onSelectTurn
                )
            }
        }

        BookTurnStepArrowButton(
            pointingRight = true,
            enabled = selectedTurnIndex < turnCount - 1,
            contentDescription = strings.overlays.readerNextTurn,
            palette = palette,
            onClick = { onSelectTurn(resolveBookTurnStepIndex(selectedTurnIndex, 1, turnCount)) }
        )
    }
}

/** Crisp monochrome vector chat bubble used to mark the turn pager without text clutter. */
@Composable
internal fun BookChatBubbleIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = 1.6.dp.toPx()
        val bubblePath = Path().apply {
            moveTo(0.24f * w, 0.14f * h)
            lineTo(0.76f * w, 0.14f * h)
            quadraticTo(0.90f * w, 0.14f * h, 0.90f * w, 0.28f * h)
            lineTo(0.90f * w, 0.56f * h)
            quadraticTo(0.90f * w, 0.70f * h, 0.76f * w, 0.70f * h)
            lineTo(0.38f * w, 0.70f * h)
            lineTo(0.16f * w, 0.86f * h)
            lineTo(0.20f * w, 0.68f * h)
            quadraticTo(0.10f * w, 0.65f * h, 0.10f * w, 0.54f * h)
            lineTo(0.10f * w, 0.28f * h)
            quadraticTo(0.10f * w, 0.14f * h, 0.24f * w, 0.14f * h)
            close()
        }
        drawPath(
            path = bubblePath,
            color = color,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(
            color = color,
            start = Offset(0.30f * w, 0.35f * h),
            end = Offset(0.70f * w, 0.35f * h),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(0.30f * w, 0.50f * h),
            end = Offset(0.58f * w, 0.50f * h),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

/** Crisp vector triangle arrow preventing platform emoji substitution or font baseline drift. */
@Composable
internal fun BookTurnArrowIcon(pointingRight: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            if (pointingRight) {
                moveTo(0.24f * w, 0.14f * h)
                lineTo(0.80f * w, 0.50f * h)
                lineTo(0.24f * w, 0.86f * h)
            } else {
                moveTo(0.76f * w, 0.14f * h)
                lineTo(0.20f * w, 0.50f * h)
                lineTo(0.76f * w, 0.86f * h)
            }
            close()
        }
        drawPath(path = path, color = color)
    }
}

/** Crisp vertical triangle arrow for up/down page controls across E-Ink and OLED/LCD themes. */
@Composable
internal fun BookPageArrowIcon(pointingDown: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            if (pointingDown) {
                moveTo(0.14f * w, 0.24f * h)
                lineTo(0.86f * w, 0.24f * h)
                lineTo(0.50f * w, 0.80f * h)
            } else {
                moveTo(0.14f * w, 0.76f * h)
                lineTo(0.86f * w, 0.76f * h)
                lineTo(0.50f * w, 0.20f * h)
            }
            close()
        }
        drawPath(path = path, color = color)
    }
}

internal fun shouldShowFloatingPageControls(canScrollBackward: Boolean, canScrollForward: Boolean): Boolean =
    canScrollBackward || canScrollForward

internal data class BookFloatingPagePillColors(
    val containerBg: Color,
    val pressedBg: Color,
    val borderColor: Color,
    val dividerColor: Color,
    val enabledIconColor: Color,
    val pressedIconColor: Color,
    val disabledIconColor: Color
)

internal fun resolveBookFloatingPagePillColors(palette: BookReaderPalette): BookFloatingPagePillColors =
    if (palette.isEink) {
        BookFloatingPagePillColors(
            containerBg = palette.background,
            pressedBg = palette.activePillBg,
            borderColor = palette.border,
            dividerColor = palette.divider,
            enabledIconColor = palette.ink,
            pressedIconColor = palette.activePillText,
            disabledIconColor = palette.disabledInk
        )
    } else {
        BookFloatingPagePillColors(
            containerBg = palette.surface.copy(alpha = 0.62f),
            pressedBg = palette.surface.copy(alpha = 0.86f),
            borderColor = palette.border.copy(alpha = 0.55f),
            dividerColor = palette.divider.copy(alpha = 0.45f),
            enabledIconColor = palette.ink.copy(alpha = 0.78f),
            pressedIconColor = palette.ink,
            disabledIconColor = palette.disabledInk.copy(alpha = 0.38f)
        )
    }

internal data class BookFloatingPageControlsState(
    val canScrollBackward: Boolean,
    val canScrollForward: Boolean,
    val palette: BookReaderPalette,
    val onPrevPage: () -> Unit,
    val onNextPage: () -> Unit
)

/** Mirrored bottom-corner ▲/▼ paging pills that auto-hide on non-scrollable turns. */
@Composable
internal fun BookFloatingPageArrowsOverlay(state: BookFloatingPageControlsState, modifier: Modifier = Modifier) {
    if (!shouldShowFloatingPageControls(state.canScrollBackward, state.canScrollForward)) return
    val colors = remember(state.palette) { resolveBookFloatingPagePillColors(state.palette) }
    Box(modifier = modifier.fillMaxSize()) {
        BookFloatingPagePill(
            state = state,
            colors = colors,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 12.dp)
        )
        BookFloatingPagePill(
            state = state,
            colors = colors,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 8.dp, bottom = 12.dp)
        )
    }
}

@Composable
private fun BookFloatingPagePill(
    state: BookFloatingPageControlsState,
    colors: BookFloatingPagePillColors,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val palette = state.palette
    val borderWidth = if (palette.isEink) 1.dp else 0.75.dp
    val dividerThickness = if (palette.isEink) 1.dp else 0.5.dp
    DisableSelection {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(12.dp),
            color = colors.containerBg,
            border = BorderStroke(borderWidth, colors.borderColor),
            shadowElevation = 0.dp
        ) {
            Column(modifier = Modifier.width(44.dp)) {
                BookFloatingPageHalfButton(
                    pointingDown = false,
                    enabled = state.canScrollBackward,
                    contentDescription = strings.overlays.readerPrevPage,
                    colors = colors,
                    onClick = state.onPrevPage
                )
                HorizontalDivider(thickness = dividerThickness, color = colors.dividerColor)
                BookFloatingPageHalfButton(
                    pointingDown = true,
                    enabled = state.canScrollForward,
                    contentDescription = strings.overlays.readerNextPage,
                    colors = colors,
                    onClick = state.onNextPage
                )
            }
        }
    }
}

@Composable
private fun BookFloatingPageHalfButton(
    pointingDown: Boolean,
    enabled: Boolean,
    contentDescription: String,
    colors: BookFloatingPagePillColors,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val activePressed = isPressed && enabled
    val bgColor = if (activePressed) colors.pressedBg else Color.Transparent
    val iconColor = when {
        !enabled -> colors.disabledIconColor
        activePressed -> colors.pressedIconColor
        else -> colors.enabledIconColor
    }
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 46.dp)
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        BookPageArrowIcon(
            pointingDown = pointingDown,
            color = iconColor,
            modifier = Modifier.size(13.dp)
        )
    }
}

/** Clickable dot-and-capsule pager representing available conversation turns (oldest -> latest). */
@Composable
internal fun BookTurnDotTrack(
    turnCount: Int,
    selectedTurnIndex: Int,
    palette: BookReaderPalette,
    onSelectTurn: (Int) -> Unit,
    dotHitSize: DpSize = DpSize(36.dp, 48.dp)
) {
    val strings = LocalAppStrings.current
    val inactiveStrokeColor = if (palette.isEink) palette.ink else palette.mutedInk
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (idx in 0 until turnCount) {
            val isSelected = idx == selectedTurnIndex
            val dotLabel = resolveBookTurnChipLabel(
                turnIndex = idx,
                turnCount = turnCount,
                overlays = strings.overlays,
                compact = false
            )
            Box(
                modifier = Modifier
                    .size(dotHitSize)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelectTurn(idx) }
                    )
                    .semantics {
                        contentDescription = dotLabel
                        selected = isSelected
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(width = 22.dp, height = 8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.activePillBg)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .border(width = 1.6.dp, color = inactiveStrokeColor, shape = CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun BookTurnStepArrowButton(
    pointingRight: Boolean,
    enabled: Boolean,
    contentDescription: String,
    palette: BookReaderPalette,
    onClick: () -> Unit
) {
    DisableSelection {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = enabled,
                    onClick = onClick
                )
                .semantics { this.contentDescription = contentDescription },
            contentAlignment = Alignment.Center
        ) {
            BookTurnArrowIcon(
                pointingRight = pointingRight,
                color = if (enabled) palette.ink else palette.disabledInk,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

internal class BookPromptExpandOverride(
    val expanded: Boolean,
    val onToggle: () -> Unit
)

@Composable
internal fun BookTurnPromptHeaderCard(
    item: BookViewportItem.PromptHeader,
    fontSizeSp: Float,
    monoFont: FontFamily,
    palette: BookReaderPalette,
    expandOverride: BookPromptExpandOverride? = null
) {
    val strings = LocalAppStrings.current
    var localExpanded by remember(item.promptText) { mutableStateOf(false) }
    val expanded = expandOverride?.expanded ?: localExpanded
    val toggleExpanded: () -> Unit = expandOverride?.onToggle ?: { localExpanded = !localExpanded }
    var hasOverflow by remember(item.promptText) { mutableStateOf(false) }
    val promptFontSp = (fontSizeSp * 0.90f).coerceIn(13f, 22f)
    val accentBar = if (palette.isEink) palette.ink else palette.accent
    val cardColor = if (palette.isEink) Color(0xFFF6F6F6) else palette.surface
    val spanConfig = remember(monoFont, palette) {
        BookSpanRenderConfig(
            monoFont = monoFont,
            baseColor = palette.secondaryInk,
            baseWeight = FontWeight.Medium,
            boldWeight = FontWeight.Bold,
            fontStyle = FontStyle.Normal,
            isProcess = false
        )
    }
    val annotated = remember(item.spans, palette, spanConfig) {
        spansToAnnotatedString(item.spans, palette, spanConfig)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        shape = RoundedCornerShape(6.dp),
        color = cardColor,
        border = BorderStroke(if (palette.isEink) 1.dp else 0.5.dp, palette.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(accentBar)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicText(
                    text = annotated,
                    style = TextStyle(
                        color = palette.secondaryInk,
                        fontSize = promptFontSp.sp,
                        lineHeight = (promptFontSp * 1.48f).sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.SansSerif
                    ),
                    maxLines = if (expanded) Int.MAX_VALUE else PROMPT_COLLAPSED_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { layout ->
                        if (!expanded && layout.hasVisualOverflow) {
                            hasOverflow = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (hasOverflow || expanded) {
                    DisableSelection {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (expanded) {
                                "▴ ${strings.overlays.readerPromptCollapse}"
                            } else {
                                "▾ ${strings.overlays.readerPromptExpand}"
                            },
                            color = palette.mutedInk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = toggleExpanded
                                )
                                .padding(vertical = 2.dp, horizontal = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BookTurnProgressToggleRow(
    item: BookViewportItem.ProgressToggle,
    palette: BookReaderPalette,
    onToggle: () -> Unit
) {
    val strings = LocalAppStrings.current
    val label = if (item.expanded) {
        "▾ ${strings.overlays.readerCollapseProgressPrefix}${item.segmentCount}${strings.overlays.readerProgressCountSuffix}"
    } else {
        "▸ ${strings.overlays.readerExpandProgressPrefix}${item.segmentCount}${strings.overlays.readerProgressCountSuffix}"
    }
    DisableSelection {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .defaultMinSize(minHeight = 44.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onToggle),
            shape = RoundedCornerShape(6.dp),
            color = if (item.expanded) Color.Transparent else palette.surface,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    color = palette.secondaryInk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun BookTurnProgressBlockWrapper(palette: BookReaderPalette, content: @Composable () -> Unit) {
    val barColor = if (palette.isEink) palette.border else palette.divider
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp)
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(1.5.dp)
                .fillMaxHeight()
                .background(barColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
internal fun BookTurnNoBodyCard(hasRawProcess: Boolean, palette: BookReaderPalette, onShowRaw: () -> Unit) {
    val strings = LocalAppStrings.current
    DisableSelection {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = strings.overlays.readerTurnNoBodyYet,
                color = palette.mutedInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            if (hasRawProcess) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onShowRaw),
                    shape = RoundedCornerShape(6.dp),
                    color = palette.activePillBg
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = strings.overlays.readerShowProcess,
                            color = palette.activePillText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
