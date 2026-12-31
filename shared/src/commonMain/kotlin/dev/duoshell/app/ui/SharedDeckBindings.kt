/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.dp
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.BandInstrumentConfig
import dev.duoshell.app.feedback.DeckKeyFeedbackPort
import dev.duoshell.app.feedback.KeySoundStyle
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.KeyStrikeAnchorReport
import dev.duoshell.app.ui.components.MultiTouchKeySessionListener
import dev.duoshell.terminal.PlatformTypeface

val DECK_BOTTOM_DOCK_HEIGHT = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP.dp

@Stable
data class DeckCandidateActions(
    val onSaveNormalizedPosition: (Float, Float) -> Unit,
    val onToggleCursorFollow: () -> Unit,
    val onDisableCursorFollowOnDrag: () -> Unit,
    val onSelectCandidate: (Int) -> Unit,
    val onSelectSyllableFilter: (String?) -> Unit,
    val onUnlockSyllablesFrom: (Int) -> Unit,
    val onPrevPage: () -> Unit,
    val onNextPage: () -> Unit,
    val onToggleExpanded: () -> Unit = {},
    val onCollapseExpanded: () -> Unit = {},
    val onBackspacePreEdit: () -> Unit = {},
    val onToggleScheme: () -> Unit,
    val onToggleVariant: () -> Unit,
    val onClearPreEdit: () -> Unit,
    val onUpdateCandidateRowWidthBudget: (Float?, Float?) -> Unit = { _, _ -> }
)

@Stable
data class DeckKeyGridBindings(
    val typeface: PlatformTypeface?,
    val hapticEnabled: Boolean,
    val hapticStrength: Int,
    val soundEnabled: Boolean,
    val soundVolume: Float,
    val swipeUpEnabled: Boolean,
    val invertFlickDirection: Boolean = false,
    val chineseQwertySwipeDownEnglish: Boolean = false,
    val spacebarScrubEnabled: Boolean,
    val feedbackController: DeckKeyFeedbackPort,
    val keySessionListener: MultiTouchKeySessionListener,
    val onStrikeContact: () -> Unit,
    val onKeyStrikeAnchor: (KeyStrikeAnchorReport) -> Unit,
    val onKeyDown: (KeySpec) -> Unit,
    val onKeyUp: (KeySpec, Boolean) -> Unit,
    val onKeyRepeat: (KeySpec) -> Unit,
    val onKeySwipeUpAdjust: (KeySpec) -> Unit,
    val onKeyFlickPreviewChanged: (KeySpec, FlickDirection?) -> Unit = { _, _ -> },
    val onKeyFlick: (KeySpec, FlickDirection) -> Unit = { spec, dir ->
        if (dir == FlickDirection.UP) onKeySwipeUpAdjust(spec)
    },
    val onCancelDeferredKey: (KeySpec) -> Boolean,
    val onHorizontalStep: (Boolean) -> Unit,
    val soundStyle: KeySoundStyle = KeySoundStyle.MECHANICAL,
    val bandConfig: BandInstrumentConfig = BandInstrumentConfig(),
    val onSelectT9SymbolCategory: (T9SymbolCategory) -> Unit = {}
)

@Immutable
data class DeckGridLayoutOptions(
    val rowHeightWeights: List<Float> = emptyList(),
    val hiddenLeftColumnRowCount: Int = 0,
    val occludedActions: Set<String> = emptySet(),
    val occluded: Boolean = false
)

fun resolveSplitKeypadRows(
    layoutConfig: DeckLayoutConfig?,
    streamlined: Boolean,
    isLeft: Boolean,
    fnActive: Boolean
): List<List<KeySpec>> {
    layoutConfig ?: return emptyList()
    val base = when {
        streamlined && isLeft -> layoutConfig.streamlinedLeftBase
        streamlined -> layoutConfig.streamlinedRightBase
        isLeft -> layoutConfig.leftBase
        else -> layoutConfig.rightBase
    }
    val fn = when {
        streamlined && isLeft -> layoutConfig.streamlinedLeftFn
        streamlined -> layoutConfig.streamlinedRightFn
        isLeft -> layoutConfig.resolvedLeftFn
        else -> layoutConfig.resolvedRightFn
    }
    return if (fnActive) fn else base
}

fun resolveSplitAuxRows(layoutConfig: DeckLayoutConfig?, streamlined: Boolean, isLeft: Boolean): List<List<KeySpec>> {
    layoutConfig ?: return emptyList()
    return when {
        streamlined && isLeft -> layoutConfig.streamlinedLeftAux
        streamlined -> layoutConfig.streamlinedRightAux
        isLeft -> layoutConfig.leftAux
        else -> layoutConfig.rightAux
    }
}
