/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.ui.components.FingerStrikeAnchor
import dev.duoshell.app.ui.components.KeyStrikeAnchorReport
import dev.duoshell.terminal.TerminalCursorAnchor
import kotlin.math.roundToInt

/**
 * Holds terminal layout bounds, cursor anchor, finger strike anchor, and floating candidate bounds
 * shared across Android and iOS deck hosts.
 */
@Stable
class DeckOverlayAnchorState(
    private val onMarkInteraction: () -> Unit = {}
) {
    var rootPosInRoot by mutableStateOf(Offset.Zero)
        private set

    var rootWidthPx by mutableIntStateOf(0)
        private set

    var lastStrikeRootXPx by mutableStateOf<Float?>(null)
        private set

    var terminalPaneLeftPx by mutableIntStateOf(0)
        private set

    var terminalPaneTopPx by mutableIntStateOf(0)
        private set

    var terminalPaneWidthPx by mutableIntStateOf(0)
        private set

    internal var terminalCursorAnchorState: MutableState<TerminalCursorAnchor?> = mutableStateOf(null)

    var terminalCursorAnchor: TerminalCursorAnchor?
        get() = terminalCursorAnchorState.value
        private set(value) {
            terminalCursorAnchorState.value = value
        }

    var strikeCounter by mutableLongStateOf(0L)
        private set

    internal var fingerStrikeAnchorState: MutableState<FingerStrikeAnchor?> = mutableStateOf(null)

    var fingerStrikeAnchor: FingerStrikeAnchor?
        get() = fingerStrikeAnchorState.value
        set(value) {
            fingerStrikeAnchorState.value = value
        }

    var floatingBarBounds by mutableStateOf<IntRect?>(null)
        private set

    fun updateRootPosition(posInRoot: Offset, widthPx: Int = rootWidthPx) {
        rootPosInRoot = posInRoot
        rootWidthPx = widthPx
    }

    fun updateTerminalPaneBounds(posInRoot: Offset, widthPx: Int) {
        terminalPaneLeftPx = (posInRoot.x - rootPosInRoot.x).roundToInt()
        terminalPaneTopPx = (posInRoot.y - rootPosInRoot.y).roundToInt()
        terminalPaneWidthPx = widthPx
    }

    fun updateTerminalCursorAnchor(anchor: TerminalCursorAnchor) {
        terminalCursorAnchor = anchor
    }

    fun updateFloatingBarBounds(bounds: IntRect?) {
        floatingBarBounds = bounds
    }

    fun reportKeyStrikeAnchor(report: KeyStrikeAnchorReport) {
        onMarkInteraction()
        val nextSeq = strikeCounter + 1L
        strikeCounter = nextSeq
        lastStrikeRootXPx = report.anchorRootX
        fingerStrikeAnchor = FingerStrikeAnchor(
            anchorXPx = report.anchorRootX - rootPosInRoot.x,
            keyTopYPx = report.keyTopRootY - rootPosInRoot.y,
            keyBottomYPx = report.keyBottomRootY - rootPosInRoot.y,
            strikeSeq = nextSeq
        )
    }

    fun resolveNormalizedStrikeX(handMode: DeckHandMode): Float? {
        val strikeRootX = lastStrikeRootXPx ?: return null
        val localX = strikeRootX - rootPosInRoot.x
        return when (handMode) {
            DeckHandMode.SPLIT -> {
                if (rootWidthPx <= 0) null else (localX / rootWidthPx.toFloat()).coerceIn(0f, 1f)
            }
            DeckHandMode.LEFT_ONE_HANDED -> {
                if (terminalPaneLeftPx <= 0) null else (localX / terminalPaneLeftPx.toFloat()).coerceIn(0f, 1f)
            }
            DeckHandMode.RIGHT_ONE_HANDED -> {
                val deckStart = terminalPaneLeftPx + terminalPaneWidthPx
                val deckWidth = rootWidthPx - deckStart
                if (deckWidth <= 0) null else ((localX - deckStart) / deckWidth.toFloat()).coerceIn(0f, 1f)
            }
        }
    }
}

@Composable
fun rememberDeckOverlayAnchorState(
    activeSessionId: String?,
    handMode: DeckHandMode,
    onMarkInteraction: () -> Unit
): DeckOverlayAnchorState {
    val currentOnMarkInteraction by rememberUpdatedState(onMarkInteraction)
    val state = remember {
        DeckOverlayAnchorState(
            onMarkInteraction = { currentOnMarkInteraction() }
        )
    }
    state.terminalCursorAnchorState = remember(activeSessionId) {
        mutableStateOf<TerminalCursorAnchor?>(null)
    }
    state.fingerStrikeAnchorState = remember(handMode) {
        mutableStateOf<FingerStrikeAnchor?>(null)
    }
    return state
}
