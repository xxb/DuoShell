/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import dev.duoshell.app.settings.DeckProportionConstraints

/**
 * Single-source viewport layout modes shared by Android `:app` and Apple/iOS `DuoShellShared`.
 */
enum class DuoShellViewportMode {
    PORTRAIT_SINGLE_SCREEN,
    LANDSCAPE_SPLIT_DECK,
    SINGLE_SCREEN_OVERLAY
}

/**
 * Resolves the active [DuoShellViewportMode] from logical viewport dimensions using
 * [DeckProportionConstraints.MIN_SPLIT_LAYOUT_WIDTH_DP] (`MIN_SPLIT_LAYOUT_WIDTH_DP = 464.dp`).
 *
 * Examples:
 * - iPhone mini (`375×812`) & iPad Slide Over (`320×1024`) -> [DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN]
 * - iPhone Duo inner portrait (`688×840`) & iPad mini portrait (`744×1133`) -> [DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN]
 * - iPhone Duo inner landscape (`840×688`) & iPad mini landscape (`1133×744`) -> [DuoShellViewportMode.LANDSCAPE_SPLIT_DECK]
 */
fun resolveDuoShellViewportMode(widthDp: Float, heightDp: Float, preferOverlay: Boolean = false): DuoShellViewportMode =
    when {
        preferOverlay -> DuoShellViewportMode.SINGLE_SCREEN_OVERLAY
        (heightDp > widthDp || widthDp < DeckProportionConstraints.MIN_SPLIT_LAYOUT_WIDTH_DP) ->
            DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN
        else -> DuoShellViewportMode.LANDSCAPE_SPLIT_DECK
    }

/**
 * Single-source portrait integrated DuoIME height resolver honoring
 * [DeckProportionConstraints.minPortraitTerminalHeightDp] and
 * [DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP].
 */
fun resolvePortraitIntegratedDuoImeHeightDp(
    screenHeightDp: Float,
    lowerContentHeightDp: Float,
    effectiveBottomPaddingDp: Float,
    effectiveBottomDockHeightDp: Float
): Float {
    val maxIntegratedHeightDp = (
        screenHeightDp -
            DeckProportionConstraints.minPortraitTerminalHeightDp(screenHeightDp) -
            effectiveBottomPaddingDp -
            effectiveBottomDockHeightDp -
            DeckProportionConstraints.PORTRAIT_CONTROL_STRIP_HEIGHT_DP -
            DeckProportionConstraints.HORIZONTAL_SPLITTER_ALLOWANCE_DP
        ).coerceAtLeast(DeckProportionConstraints.COMPACT_MIN_KEYPAD_HEIGHT_DP)
    return maxOf(
        lowerContentHeightDp,
        minOf(DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP, maxIntegratedHeightDp)
    ).coerceAtMost(maxIntegratedHeightDp)
}

/**
 * Single-source Portrait Single-Screen layout shell shared by Android (`PortraitDeckLayout`) and
 * Apple/iOS (`DuoShellIosRootComposable`):
 * - Top safe-area terminal viewport (`weight(1f)`)
 * - Draggable horizontal splitter slot
 * - Bottom keyboard / IME / dock column
 */
@Composable
fun SharedPortraitDeckLayout(
    modifier: Modifier = Modifier,
    bottomDeckModifier: Modifier = Modifier,
    terminalContent: @Composable BoxScope.() -> Unit,
    splitterContent: @Composable ColumnScope.() -> Unit = {},
    bottomDeckContent: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
            content = terminalContent
        )

        splitterContent()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(bottomDeckModifier),
            content = bottomDeckContent
        )
    }
}

/**
 * Single-source Landscape Split-Deck layout shell shared by Android (`TwoHandedSplitDeckLayout`)
 * and Apple/iOS (`DuoShellIosRootComposable`):
 * - Left deck/sidebar column + left splitter
 * - Center terminal viewport (`weight(1f)`)
 * - Right splitter + right deck/sidebar column
 */
@Suppress("LongParameterList")
@Composable
fun SharedLandscapeSplitLayout(
    modifier: Modifier = Modifier,
    leftDeckContent: @Composable RowScope.() -> Unit,
    leftSplitterContent: @Composable RowScope.() -> Unit = {},
    centerTerminalContent: @Composable RowScope.(Modifier) -> Unit,
    rightSplitterContent: @Composable RowScope.() -> Unit = {},
    rightDeckContent: @Composable RowScope.() -> Unit
) {
    Row(modifier = modifier.fillMaxSize()) {
        leftDeckContent()
        leftSplitterContent()
        centerTerminalContent(
            Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        rightSplitterContent()
        rightDeckContent()
    }
}

/**
 * Single-source Fullscreen Overlay Deck layout shell shared by Android (`SingleScreenOverlayHost`)
 * and Apple/iOS (`DuoShellIosRootComposable`):
 * - Full-bleed top-safe-area clipped terminal viewport
 * - Top-end floating overlay controls
 * - Bottom-anchored overlay keyboard/IME sheet when [overlayVisible] is `true`
 */
@Suppress("LongParameterList")
@Composable
fun SharedOverlayDeckLayout(
    overlayVisible: Boolean,
    modifier: Modifier = Modifier,
    terminalViewportModifier: Modifier = Modifier,
    terminalContent: @Composable BoxScope.() -> Unit,
    overlayControlsContent: @Composable BoxScope.() -> Unit = {},
    bottomOverlayContent: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .clipToBounds()
                .then(terminalViewportModifier),
            content = terminalContent
        )

        overlayControlsContent()

        if (overlayVisible) {
            Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                bottomOverlayContent()
            }
        }
    }
}
