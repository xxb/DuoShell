/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

/**
 * Dynamic layout proportion bounds ensuring the Center Terminal viewport always retains
 * at least 1/3 of total screen width while allowing Left & Right thumb decks to stretch freely
 * up to the remaining 2/3 of the tablet width.
 */
object DeckProportionConstraints {
    const val MIN_DECK_WIDTH_DP = 140f
    const val MIN_ONE_HANDED_DECK_WIDTH_DP = 260f
    const val DEFAULT_ONE_HANDED_DECK_WIDTH_DP = 356f
    const val MIN_SIDE_RAIL_WIDTH_DP = 44f
    const val MAX_SIDE_RAIL_WIDTH_DP = 96f
    const val SIDE_RAIL_EXPANDED_WIDTH_DP = 48f
    const val SIDE_RAIL_COLLAPSED_WIDTH_DP = 16f
    const val MIN_CENTER_WIDTH_RATIO = 1f / 3f
    const val MIN_KEYPAD_HEIGHT_DP = 190f
    const val DEFAULT_KEYPAD_HEIGHT_DP = 336f
    const val LEGACY_5ROW_KEYPAD_HEIGHT_DP = 284f
    const val LEGACY_4ROW_KEYPAD_HEIGHT_DP = 232f
    const val BOTTOM_DOCK_HEIGHT_DP = 92f
    const val MIN_UPPER_AUX_HEIGHT_DP = 146f
    const val MIN_COMPACT_AUX_HEIGHT_DP = 112f
    const val COMPACT_MIN_KEYPAD_HEIGHT_DP = 116f
    const val HORIZONTAL_SPLITTER_ALLOWANCE_DP = 12f
    const val MIN_BOTTOM_PADDING_DP = 6f
    const val MAX_BOTTOM_PADDING_DP = 112f
    const val DEFAULT_BOTTOM_PADDING_DP = 24f

    const val PORTRAIT_ASPECT_THRESHOLD = 1.05f
    const val MIN_PORTRAIT_TERMINAL_HEIGHT_DP = 150f
    const val MIN_PORTRAIT_TERMINAL_RATIO = 0.30f
    const val MIN_INTEGRATED_DUOIME_HEIGHT_DP = 224f

    /**
     * Resolves `(effectiveBayHeightDp, effectiveKeyboardHeightDp)` when DuoShell owns height for
     * an integrated DuoIME panel: protects [MIN_INTEGRATED_DUOIME_HEIGHT_DP] first, shrinking or
     * collapsing the utility bay before compressing the keyboard below comfortable touch height.
     */
    fun resolveIntegratedKeyboardBudget(
        availableHeightDp: Float,
        desiredBayHeightDp: Float,
        minKeyboardHeightDp: Float = MIN_INTEGRATED_DUOIME_HEIGHT_DP
    ): Pair<Float, Float> {
        val safeAvail = if (availableHeightDp.isFinite()) availableHeightDp.coerceAtLeast(0f) else 0f
        val safeDesiredBay = if (desiredBayHeightDp.isFinite()) desiredBayHeightDp.coerceAtLeast(0f) else 0f
        val keyboardFloor = minOf(minKeyboardHeightDp.coerceAtLeast(0f), safeAvail)
        val remainingForBay = (safeAvail - keyboardFloor).coerceAtLeast(0f)
        val effectiveBay = minOf(safeDesiredBay, remainingForBay)
        val effectiveKeyboard = (safeAvail - effectiveBay).coerceAtLeast(keyboardFloor)
        return effectiveBay to effectiveKeyboard
    }
    const val MIN_PORTRAIT_KEYPAD_HEIGHT_DP = 180f
    const val DEFAULT_PORTRAIT_KEYPAD_HEIGHT_DP = 288f
    const val PORTRAIT_BAY_DRAWER_MIN_HEIGHT_DP = 112f
    const val PORTRAIT_BAY_DRAWER_MAX_HEIGHT_DP = 240f
    const val PORTRAIT_BAY_DRAWER_COMPACT_MIN_DP = 72f
    const val PORTRAIT_CONTROL_STRIP_HEIGHT_DP = 48f
    const val PORTRAIT_CANDIDATE_STRIP_HEIGHT_DP = 62f
    const val PORTRAIT_STEPPER_HEIGHT_DP = 32f

    const val DUAL_SCREEN_SINGLE_ROW_DOCK_HEIGHT_DP = 38f
    const val DUAL_SCREEN_TWO_ROW_DOCK_HEIGHT_DP = 70f
    const val DUAL_SCREEN_SINGLE_ROW_MIN_WIDTH_STREAMLINED_DP = 420f
    const val DUAL_SCREEN_SINGLE_ROW_MIN_WIDTH_CLASSIC_DP = 540f
    const val DUAL_SCREEN_BAY_MIN_HEIGHT_DP = 112f
    const val DUAL_SCREEN_BAY_MAX_HEIGHT_DP = 240f
    const val DUAL_SCREEN_BAY_COMPACT_MIN_DP = 72f
    const val DUAL_SCREEN_BAY_HEIGHT_RATIO = 0.30f
    const val DUAL_SCREEN_MIN_KEYPAD_HEIGHT_DP = 180f
    const val DUAL_SCREEN_MIN_AUX_HEIGHT_DP = 56f
    const val DUAL_SCREEN_TWO_ROW_AUX_MIN_DP = 96f
    const val DUAL_SCREEN_STREAMLINED_AUX_RATIO = 0.175f
    const val DUAL_SCREEN_STREAMLINED_AUX_MIN_DP = 72f
    const val DUAL_SCREEN_STREAMLINED_AUX_MAX_DP = 96f
    const val DUAL_SCREEN_CLASSIC_AUX_RATIO = 0.16f
    const val DUAL_SCREEN_CLASSIC_AUX_MIN_DP = 68f
    const val DUAL_SCREEN_CLASSIC_AUX_MAX_DP = 92f
    const val DUAL_SCREEN_PORTRAIT_KEYPAD_WIDTH_RATIO = 0.95f
    const val DUAL_SCREEN_PORTRAIT_KEYPAD_MIN_CAP_DP = 320f
    const val DUAL_SCREEN_TOP_PAD_DP = 2f
    const val DUAL_SCREEN_SEPARATOR_ALLOWANCE_DP = 2f
    const val SINGLE_SCREEN_OVERLAY_MIN_KEYPAD_DP = 140f
    const val SINGLE_SCREEN_OVERLAY_MIN_WIDTH_SINGLE_DOCK_DP = 420f
    const val SINGLE_SCREEN_OVERLAY_PORTRAIT_MAX_DP = 380f
    const val SINGLE_SCREEN_OVERLAY_LANDSCAPE_MAX_DP = 340f
    const val SINGLE_SCREEN_OVERLAY_FALLBACK_HEIGHT_DP = 320f
    const val SINGLE_SCREEN_OVERLAY_STREAMLINED_AUX_DP = 44f
    const val SINGLE_SCREEN_OVERLAY_CLASSIC_AUX_DP = 72f

    data class DualScreenRowWeights(
        val auxRowWeight: Float,
        val mainRowWeight: Float,
        val spaceRowWeight: Float
    )

    fun resolveDualScreenRowWeights(preset: Int): DualScreenRowWeights = when (preset.coerceIn(1, 5)) {
        1 -> DualScreenRowWeights(auxRowWeight = 0.75f, mainRowWeight = 1.0f, spaceRowWeight = 0.82f)
        2 -> DualScreenRowWeights(auxRowWeight = 0.88f, mainRowWeight = 1.0f, spaceRowWeight = 0.90f)
        3 -> DualScreenRowWeights(auxRowWeight = 1.0f, mainRowWeight = 1.0f, spaceRowWeight = 1.0f)
        4 -> DualScreenRowWeights(auxRowWeight = 1.10f, mainRowWeight = 1.0f, spaceRowWeight = 1.0f)
        else -> DualScreenRowWeights(auxRowWeight = 1.20f, mainRowWeight = 1.0f, spaceRowWeight = 1.0f)
    }

    @Suppress("LongParameterList")
    data class DualScreenDeckBudgetRequest(
        val screenWidthDp: Float,
        val screenHeightDp: Float,
        val isStreamlinedLayout: Boolean,
        val auxCollapsed: Boolean = false,
        val wantBayExpanded: Boolean = false,
        val pinnedDockToolCount: Int = 0,
        val singleRowDockHeightDp: Float = DUAL_SCREEN_SINGLE_ROW_DOCK_HEIGHT_DP,
        val twoRowDockHeightDp: Float = DUAL_SCREEN_TWO_ROW_DOCK_HEIGHT_DP,
        val rowHeightPreset: Int = 3
    )

    data class DualScreenDeckBudget(
        val useSingleRowDock: Boolean,
        val effectiveDockHeightDp: Float,
        val effectiveBayHeightDp: Float,
        val effectiveAuxHeightDp: Float,
        val effectiveKeypadHeightDp: Float,
        val keypadFillsRemaining: Boolean
    )

    data class SingleScreenOverlayBudgetRequest(
        val screenWidthDp: Float,
        val screenHeightDp: Float,
        val isStreamlinedLayout: Boolean,
        val auxCollapsed: Boolean = false,
        val dockHeightDp: Float = DUAL_SCREEN_SINGLE_ROW_DOCK_HEIGHT_DP
    )

    data class SingleScreenOverlayDeckBudget(
        val totalSheetHeightDp: Float,
        val useSingleRowDock: Boolean,
        val effectiveDockHeightDp: Float,
        val effectiveAuxHeightDp: Float,
        val effectiveKeypadHeightDp: Float
    )

    private fun resolveSingleScreenOverlayMaxSheetDp(screenWidthDp: Float, screenHeightDp: Float): Float {
        if (!screenHeightDp.isFinite() || screenHeightDp <= 0f) {
            return SINGLE_SCREEN_OVERLAY_FALLBACK_HEIGHT_DP
        }
        val isPortrait = screenWidthDp.isFinite() &&
            screenWidthDp > 0f &&
            screenHeightDp > screenWidthDp * PORTRAIT_ASPECT_THRESHOLD
        return if (isPortrait) {
            minOf(screenHeightDp * 0.50f, SINGLE_SCREEN_OVERLAY_PORTRAIT_MAX_DP)
        } else {
            minOf(screenHeightDp * 0.56f, SINGLE_SCREEN_OVERLAY_LANDSCAPE_MAX_DP)
        }
    }

    private fun resolveSingleScreenOverlayDockDp(
        screenWidthDp: Float,
        singleRowDockHeightDp: Float
    ): Pair<Boolean, Float> {
        val useSingleRow = !screenWidthDp.isFinite() ||
            screenWidthDp <= 0f ||
            screenWidthDp >= SINGLE_SCREEN_OVERLAY_MIN_WIDTH_SINGLE_DOCK_DP
        val dockDp = if (useSingleRow) singleRowDockHeightDp else DUAL_SCREEN_TWO_ROW_DOCK_HEIGHT_DP
        return useSingleRow to dockDp
    }

    fun resolveSingleScreenOverlayDeckBudget(request: SingleScreenOverlayBudgetRequest): SingleScreenOverlayDeckBudget {
        val maxSheetDp = resolveSingleScreenOverlayMaxSheetDp(
            screenWidthDp = request.screenWidthDp,
            screenHeightDp = request.screenHeightDp
        )
        val (useSingleRowDock, dockDp) = resolveSingleScreenOverlayDockDp(
            screenWidthDp = request.screenWidthDp,
            singleRowDockHeightDp = request.dockHeightDp
        )
        val desiredAuxDp = when {
            !request.isStreamlinedLayout -> SINGLE_SCREEN_OVERLAY_CLASSIC_AUX_DP
            request.auxCollapsed -> 0f
            else -> SINGLE_SCREEN_OVERLAY_STREAMLINED_AUX_DP
        }
        val chromeDp = dockDp + DUAL_SCREEN_TOP_PAD_DP + DUAL_SCREEN_SEPARATOR_ALLOWANCE_DP
        val availableForKeysDp = (maxSheetDp - chromeDp).coerceAtLeast(SINGLE_SCREEN_OVERLAY_MIN_KEYPAD_DP)
        val fitsAux = desiredAuxDp > 0f &&
            availableForKeysDp - desiredAuxDp >= SINGLE_SCREEN_OVERLAY_MIN_KEYPAD_DP
        val effectiveAuxDp = if (fitsAux) desiredAuxDp else 0f
        val effectiveKeypadDp = (availableForKeysDp - effectiveAuxDp)
            .coerceAtLeast(SINGLE_SCREEN_OVERLAY_MIN_KEYPAD_DP)
        return SingleScreenOverlayDeckBudget(
            totalSheetHeightDp = chromeDp + effectiveAuxDp + effectiveKeypadDp,
            useSingleRowDock = useSingleRowDock,
            effectiveDockHeightDp = dockDp,
            effectiveAuxHeightDp = effectiveAuxDp,
            effectiveKeypadHeightDp = effectiveKeypadDp
        )
    }

    data class PortraitBudgetRequest(
        val screenHeightDp: Float,
        val bottomPaddingDp: Float,
        val bottomDockHeightDp: Float = BOTTOM_DOCK_HEIGHT_DP,
        val desiredAuxGridHeightDp: Float = 0f,
        val wantBayExpanded: Boolean = false,
        val layoutUnlocked: Boolean = false
    )

    data class PortraitVerticalBudget(
        val effectiveBayHeightDp: Float,
        val effectiveAuxGridHeightDp: Float,
        val showStepper: Boolean,
        val maxKeypadHeightDp: Float
    )

    fun minPortraitTerminalHeightDp(screenHeightDp: Float): Float = if (screenHeightDp <= 0f) {
        MIN_PORTRAIT_TERMINAL_HEIGHT_DP
    } else {
        maxOf(MIN_PORTRAIT_TERMINAL_HEIGHT_DP, screenHeightDp * MIN_PORTRAIT_TERMINAL_RATIO)
    }

    fun resolvePortraitBayDrawerHeightDp(screenHeightDp: Float, expanded: Boolean): Float {
        if (!expanded || !screenHeightDp.isFinite() || screenHeightDp <= 0f) return 0f
        return (screenHeightDp * 0.24f)
            .coerceIn(PORTRAIT_BAY_DRAWER_MIN_HEIGHT_DP, PORTRAIT_BAY_DRAWER_MAX_HEIGHT_DP)
    }

    fun resolvePortraitVerticalBudget(request: PortraitBudgetRequest): PortraitVerticalBudget {
        val screenHeightDp = request.screenHeightDp
        val cleanDesiredAux = request.desiredAuxGridHeightDp.coerceAtLeast(0f)
        if (!screenHeightDp.isFinite() || screenHeightDp <= 0f) {
            return PortraitVerticalBudget(
                effectiveBayHeightDp = 0f,
                effectiveAuxGridHeightDp = cleanDesiredAux,
                showStepper = request.layoutUnlocked,
                maxKeypadHeightDp = 480f
            )
        }
        val cleanBottom = resolveEffectiveBottomPaddingDp(
            bottomPaddingDp = request.bottomPaddingDp,
            screenHeightDp = screenHeightDp,
            bottomDockHeightDp = request.bottomDockHeightDp
        )
        val minTerminalDp = minPortraitTerminalHeightDp(screenHeightDp)
        val fixedChromeDp = cleanBottom +
            request.bottomDockHeightDp +
            PORTRAIT_CONTROL_STRIP_HEIGHT_DP +
            HORIZONTAL_SPLITTER_ALLOWANCE_DP
        val flexBudgetDp = (screenHeightDp - minTerminalDp - fixedChromeDp).coerceAtLeast(0f)
        val minKeypadFloorDp = minOf(COMPACT_MIN_KEYPAD_HEIGHT_DP, flexBudgetDp)
        var remainingForExtras = (flexBudgetDp - minKeypadFloorDp).coerceAtLeast(0f)

        val showStepper = request.layoutUnlocked && remainingForExtras >= PORTRAIT_STEPPER_HEIGHT_DP
        if (showStepper) {
            remainingForExtras -= PORTRAIT_STEPPER_HEIGHT_DP
        }

        val effectiveAuxGridDp = if (cleanDesiredAux > 0f && remainingForExtras >= cleanDesiredAux) {
            remainingForExtras -= cleanDesiredAux
            cleanDesiredAux
        } else {
            0f
        }

        val effectiveBayDp = 0f

        val maxKeypadHeightDp = (minKeypadFloorDp + remainingForExtras).coerceAtLeast(0f)
        return PortraitVerticalBudget(
            effectiveBayHeightDp = effectiveBayDp,
            effectiveAuxGridHeightDp = effectiveAuxGridDp,
            showStepper = showStepper,
            maxKeypadHeightDp = maxKeypadHeightDp
        )
    }

    private fun resolveDesiredDualScreenAuxDp(
        request: DualScreenDeckBudgetRequest,
        availableForDeckDp: Float,
        initialExtras: Float
    ): Float {
        if (request.isStreamlinedLayout && request.auxCollapsed) return 0f
        if (!availableForDeckDp.isFinite() || availableForDeckDp <= 0f) {
            return DUAL_SCREEN_TWO_ROW_AUX_MIN_DP
        }
        val weights = resolveDualScreenRowWeights(request.rowHeightPreset)
        val mainRows = if (request.isStreamlinedLayout) 4f else 5f
        val keypadWeight = mainRows * weights.mainRowWeight + weights.spaceRowWeight
        val auxWeight = 2f * weights.auxRowWeight
        val totalWeight = (auxWeight + keypadWeight).coerceAtLeast(1f)
        val isPortraitAspect = request.screenWidthDp.isFinite() &&
            request.screenWidthDp > 0f &&
            request.screenHeightDp > request.screenWidthDp * PORTRAIT_ASPECT_THRESHOLD
        val effectiveBudgetDp = if (isPortraitAspect) {
            val portraitKeypadCapDp = maxOf(
                request.screenWidthDp * DUAL_SCREEN_PORTRAIT_KEYPAD_WIDTH_RATIO,
                DUAL_SCREEN_PORTRAIT_KEYPAD_MIN_CAP_DP
            )
            minOf(availableForDeckDp, portraitKeypadCapDp * (totalWeight / keypadWeight))
        } else {
            availableForDeckDp
        }
        val rawDesired = effectiveBudgetDp * (auxWeight / totalWeight)
        return if (initialExtras >= DUAL_SCREEN_TWO_ROW_AUX_MIN_DP) {
            maxOf(rawDesired, DUAL_SCREEN_TWO_ROW_AUX_MIN_DP).coerceAtMost(initialExtras)
        } else {
            rawDesired
        }
    }

    private fun resolveDualScreenUseSingleRowDock(request: DualScreenDeckBudgetRequest): Boolean {
        if (!request.screenWidthDp.isFinite() || request.screenWidthDp <= 0f) return true
        val extraPinnedWidthDp = (request.pinnedDockToolCount.coerceAtLeast(0) - 2).coerceAtLeast(0) * 38f
        val minSingleRowWidth = if (request.isStreamlinedLayout) {
            DUAL_SCREEN_SINGLE_ROW_MIN_WIDTH_STREAMLINED_DP + extraPinnedWidthDp
        } else {
            DUAL_SCREEN_SINGLE_ROW_MIN_WIDTH_CLASSIC_DP
        }
        return request.screenWidthDp >= minSingleRowWidth
    }

    private fun allocateDualScreenAuxDp(desiredAuxDp: Float, remainingBudgetDp: Float): Pair<Float, Float> = when {
        desiredAuxDp <= 0f -> 0f to remainingBudgetDp
        remainingBudgetDp >= desiredAuxDp -> desiredAuxDp to (remainingBudgetDp - desiredAuxDp)
        remainingBudgetDp >= DUAL_SCREEN_MIN_AUX_HEIGHT_DP -> remainingBudgetDp to 0f
        else -> 0f to remainingBudgetDp
    }

    private fun resolveDualScreenKeypadHeight(
        screenWidthDp: Float,
        screenHeightDp: Float,
        unconstrainedKeypadDp: Float
    ): Pair<Float, Boolean> {
        val isPortraitAspect = screenWidthDp.isFinite() &&
            screenWidthDp > 0f &&
            screenHeightDp > screenWidthDp * PORTRAIT_ASPECT_THRESHOLD
        if (!isPortraitAspect) {
            return unconstrainedKeypadDp to true
        }
        val portraitCapDp = maxOf(
            screenWidthDp * DUAL_SCREEN_PORTRAIT_KEYPAD_WIDTH_RATIO,
            DUAL_SCREEN_PORTRAIT_KEYPAD_MIN_CAP_DP
        )
        val effectiveKeypadDp = minOf(unconstrainedKeypadDp, portraitCapDp)
        val fillsRemaining = effectiveKeypadDp >= unconstrainedKeypadDp - 0.5f
        return effectiveKeypadDp to fillsRemaining
    }

    fun resolveDualScreenDeckBudget(request: DualScreenDeckBudgetRequest): DualScreenDeckBudget {
        val useSingleRowDock = resolveDualScreenUseSingleRowDock(request)
        val effectiveDockHeightDp = if (useSingleRowDock) {
            request.singleRowDockHeightDp
        } else {
            request.twoRowDockHeightDp
        }
        val screenHeightDp = request.screenHeightDp
        if (!screenHeightDp.isFinite() || screenHeightDp <= 0f) {
            val desiredAuxDp = resolveDesiredDualScreenAuxDp(
                request = request,
                availableForDeckDp = 0f,
                initialExtras = 0f
            )
            return DualScreenDeckBudget(
                useSingleRowDock = useSingleRowDock,
                effectiveDockHeightDp = effectiveDockHeightDp,
                effectiveBayHeightDp = 0f,
                effectiveAuxHeightDp = desiredAuxDp,
                effectiveKeypadHeightDp = 360f,
                keypadFillsRemaining = true
            )
        }
        val fixedChromeDp = effectiveDockHeightDp + DUAL_SCREEN_TOP_PAD_DP + DUAL_SCREEN_SEPARATOR_ALLOWANCE_DP
        val availableForDeckDp = (screenHeightDp - fixedChromeDp).coerceAtLeast(0f)
        val minKeypadFloorDp = minOf(DUAL_SCREEN_MIN_KEYPAD_HEIGHT_DP, availableForDeckDp)
        val initialExtras = (availableForDeckDp - minKeypadFloorDp).coerceAtLeast(0f)
        val desiredAuxDp = resolveDesiredDualScreenAuxDp(
            request = request,
            availableForDeckDp = availableForDeckDp,
            initialExtras = initialExtras
        )

        val (effectiveAuxDp, afterAuxExtras) = allocateDualScreenAuxDp(desiredAuxDp, initialExtras)
        val unconstrainedKeypadDp = (minKeypadFloorDp + afterAuxExtras).coerceAtLeast(0f)
        val (effectiveKeypadDp, keypadFillsRemaining) = resolveDualScreenKeypadHeight(
            screenWidthDp = request.screenWidthDp,
            screenHeightDp = screenHeightDp,
            unconstrainedKeypadDp = unconstrainedKeypadDp
        )

        return DualScreenDeckBudget(
            useSingleRowDock = useSingleRowDock,
            effectiveDockHeightDp = effectiveDockHeightDp,
            effectiveBayHeightDp = 0f,
            effectiveAuxHeightDp = effectiveAuxDp,
            effectiveKeypadHeightDp = effectiveKeypadDp,
            keypadFillsRemaining = keypadFillsRemaining
        )
    }

    fun maxPortraitKeypadHeightDp(
        screenHeightDp: Float,
        bottomPaddingDp: Float,
        bottomDockHeightDp: Float = BOTTOM_DOCK_HEIGHT_DP,
        auxClusterHeightDp: Float = 0f,
        bayDrawerHeightDp: Float = 0f
    ): Float {
        if (screenHeightDp <= 0f) return 480f
        val cleanBottom = resolveEffectiveBottomPaddingDp(
            bottomPaddingDp = bottomPaddingDp,
            screenHeightDp = screenHeightDp,
            bottomDockHeightDp = bottomDockHeightDp
        )
        val cleanAux = auxClusterHeightDp.coerceAtLeast(0f)
        val cleanBay = bayDrawerHeightDp.coerceAtLeast(0f)
        val available = screenHeightDp -
            minPortraitTerminalHeightDp(screenHeightDp) -
            cleanBottom -
            bottomDockHeightDp -
            cleanAux -
            cleanBay -
            HORIZONTAL_SPLITTER_ALLOWANCE_DP
        return available.coerceAtLeast(0f)
    }

    fun resolveBottomPaddingDp(bottomPaddingDp: Float): Float = if (bottomPaddingDp.isFinite()) {
        bottomPaddingDp.coerceIn(MIN_BOTTOM_PADDING_DP, MAX_BOTTOM_PADDING_DP)
    } else {
        DEFAULT_BOTTOM_PADDING_DP
    }

    fun maxBottomPaddingDp(screenHeightDp: Float, bottomDockHeightDp: Float = BOTTOM_DOCK_HEIGHT_DP): Float {
        if (screenHeightDp <= 0f) return MAX_BOTTOM_PADDING_DP
        val availableForLift = screenHeightDp -
            MIN_KEYPAD_HEIGHT_DP -
            bottomDockHeightDp -
            MIN_COMPACT_AUX_HEIGHT_DP -
            HORIZONTAL_SPLITTER_ALLOWANCE_DP
        return availableForLift.coerceIn(MIN_BOTTOM_PADDING_DP, MAX_BOTTOM_PADDING_DP)
    }

    fun resolveEffectiveBottomPaddingDp(
        bottomPaddingDp: Float,
        screenHeightDp: Float,
        bottomDockHeightDp: Float = BOTTOM_DOCK_HEIGHT_DP
    ): Float {
        val sanitized = resolveBottomPaddingDp(bottomPaddingDp)
        if (screenHeightDp <= 0f) return sanitized
        return sanitized.coerceIn(
            MIN_BOTTOM_PADDING_DP,
            maxBottomPaddingDp(screenHeightDp, bottomDockHeightDp)
        )
    }

    const val MIN_CENTER_WIDTH_FLOOR_DP = 160f

    /**
     * Minimum horizontal viewport width required to fit Left thumb deck (140dp) + Center terminal
     * floor (160dp) + Right thumb deck (140dp) + unlocked dual splitters (24dp) = 464dp.
     * Narrower single-screen windows (such as iPad Slide Over / compact Stage Manager panes or
     * sub-464dp square panes) automatically route to stacked single-column [PortraitDeckLayout].
     *
     * Intentionally pinned to the unlocked splitter budget (24dp) rather than the locked width
     * (2dp) so toggling layout lock on `442..463dp` windows never flips topology between Split
     * and Portrait mid-session (avoiding PTY `SIGWINCH` terminal reflow).
     */
    const val MIN_SPLIT_LAYOUT_WIDTH_DP = MIN_DECK_WIDTH_DP * 2f + MIN_CENTER_WIDTH_FLOOR_DP + 24f

    fun minCenterWidthDp(screenWidthDp: Float): Float =
        (screenWidthDp * MIN_CENTER_WIDTH_RATIO).coerceAtLeast(MIN_CENTER_WIDTH_FLOOR_DP)

    fun sanitizeSideRailWidthDp(desiredWidthDp: Float): Float = if (desiredWidthDp.isFinite()) {
        desiredWidthDp.coerceIn(MIN_SIDE_RAIL_WIDTH_DP, MAX_SIDE_RAIL_WIDTH_DP)
    } else {
        SIDE_RAIL_EXPANDED_WIDTH_DP
    }

    fun oneHandedSplitterTotalDp(layoutUnlocked: Boolean, sideRailExpanded: Boolean): Float {
        val single = if (layoutUnlocked) 12f else 1f
        return if (sideRailExpanded) single * 2f else single
    }

    fun canExpandOneHandedSideRail(
        screenWidthDp: Float,
        splitterWidthDp: Float = 24f,
        desiredWidthDp: Float = SIDE_RAIL_EXPANDED_WIDTH_DP
    ): Boolean {
        if (!screenWidthDp.isFinite() || screenWidthDp <= 0f) return true
        val minExpandedRailDp = MIN_SIDE_RAIL_WIDTH_DP.coerceAtMost(sanitizeSideRailWidthDp(desiredWidthDp))
        val minNeededForExpanded =
            MIN_ONE_HANDED_DECK_WIDTH_DP + splitterWidthDp + minExpandedRailDp + minCenterWidthDp(screenWidthDp)
        return screenWidthDp >= minNeededForExpanded
    }

    fun resolveOneHandedSideRailWidthDp(
        enabled: Boolean,
        collapsed: Boolean,
        screenWidthDp: Float = 0f,
        splitterWidthDp: Float = 24f,
        desiredWidthDp: Float = SIDE_RAIL_EXPANDED_WIDTH_DP
    ): Float {
        if (!enabled) return 0f
        val cleanDesired = sanitizeSideRailWidthDp(desiredWidthDp)
        if (!screenWidthDp.isFinite() || screenWidthDp <= 0f) {
            return if (collapsed) SIDE_RAIL_COLLAPSED_WIDTH_DP else cleanDesired
        }
        val minCenter = minCenterWidthDp(screenWidthDp)
        val collapsedSplitterWidthDp = splitterWidthDp * 0.5f
        val minNeededForCollapsed =
            MIN_ONE_HANDED_DECK_WIDTH_DP + collapsedSplitterWidthDp + SIDE_RAIL_COLLAPSED_WIDTH_DP + minCenter
        if (collapsed) {
            return if (screenWidthDp < minNeededForCollapsed) 0f else SIDE_RAIL_COLLAPSED_WIDTH_DP
        }
        val availableForExpanded =
            screenWidthDp - MIN_ONE_HANDED_DECK_WIDTH_DP - splitterWidthDp - minCenter
        if (availableForExpanded < MIN_SIDE_RAIL_WIDTH_DP) {
            return if (screenWidthDp < minNeededForCollapsed) 0f else SIDE_RAIL_COLLAPSED_WIDTH_DP
        }
        return cleanDesired.coerceIn(
            MIN_SIDE_RAIL_WIDTH_DP,
            availableForExpanded.coerceAtMost(MAX_SIDE_RAIL_WIDTH_DP)
        )
    }

    fun maxOneHandedSideRailWidthDp(
        screenWidthDp: Float,
        splitterWidthDp: Float = 24f,
        currentOneHandedDeckWidthDp: Float = MIN_ONE_HANDED_DECK_WIDTH_DP
    ): Float {
        if (!screenWidthDp.isFinite() || screenWidthDp <= 0f) return MAX_SIDE_RAIL_WIDTH_DP
        val cleanDeck = if (currentOneHandedDeckWidthDp.isFinite()) {
            currentOneHandedDeckWidthDp.coerceAtLeast(MIN_ONE_HANDED_DECK_WIDTH_DP)
        } else {
            MIN_ONE_HANDED_DECK_WIDTH_DP
        }
        val available = screenWidthDp - minCenterWidthDp(screenWidthDp) - splitterWidthDp - cleanDeck
        return available.coerceIn(MIN_SIDE_RAIL_WIDTH_DP, MAX_SIDE_RAIL_WIDTH_DP)
    }

    fun adjustOneHandedSideRailWidth(
        currentWidthDp: Float,
        deltaDp: Float,
        screenWidthDp: Float,
        splitterWidthDp: Float = 24f,
        currentOneHandedDeckWidthDp: Float = MIN_ONE_HANDED_DECK_WIDTH_DP
    ): Float {
        val cleanCurrent = sanitizeSideRailWidthDp(currentWidthDp)
        val maxRail = maxOneHandedSideRailWidthDp(
            screenWidthDp = screenWidthDp,
            splitterWidthDp = splitterWidthDp,
            currentOneHandedDeckWidthDp = currentOneHandedDeckWidthDp
        )
        val boundedCurrent = cleanCurrent.coerceIn(MIN_SIDE_RAIL_WIDTH_DP, maxRail)
        if (!deltaDp.isFinite()) return boundedCurrent
        return (boundedCurrent + deltaDp).coerceIn(MIN_SIDE_RAIL_WIDTH_DP, maxRail)
    }

    fun maxOneHandedDeckWidthDp(
        screenWidthDp: Float,
        splitterWidthDp: Float = 12f,
        sideRailWidthDp: Float = 0f
    ): Float {
        if (screenWidthDp <= 0f) return 1000f
        val cleanRail = sideRailWidthDp.coerceAtLeast(0f)
        val available = screenWidthDp - minCenterWidthDp(screenWidthDp) - splitterWidthDp - cleanRail
        return available.coerceAtLeast(MIN_ONE_HANDED_DECK_WIDTH_DP)
    }

    fun resolveOneHandedWidth(
        widthDp: Float,
        screenWidthDp: Float,
        splitterWidthDp: Float = 12f,
        sideRailWidthDp: Float = 0f
    ): Float {
        if (screenWidthDp <= 0f) {
            return widthDp.coerceAtLeast(MIN_ONE_HANDED_DECK_WIDTH_DP)
        }
        return widthDp.coerceIn(
            MIN_ONE_HANDED_DECK_WIDTH_DP,
            maxOneHandedDeckWidthDp(screenWidthDp, splitterWidthDp, sideRailWidthDp)
        )
    }

    fun maxCombinedDeckWidthDp(screenWidthDp: Float, splitterTotalWidthDp: Float = 24f): Float {
        if (screenWidthDp <= 0f) return 1000f
        val available = screenWidthDp - minCenterWidthDp(screenWidthDp) - splitterTotalWidthDp
        return available.coerceAtLeast(MIN_DECK_WIDTH_DP * 2f)
    }

    fun maxSymmetricDeckWidthDp(screenWidthDp: Float, splitterTotalWidthDp: Float = 24f): Float =
        (maxCombinedDeckWidthDp(screenWidthDp, splitterTotalWidthDp) / 2f).coerceAtLeast(MIN_DECK_WIDTH_DP)

    fun maxLeftDeckWidthDp(
        screenWidthDp: Float,
        currentRightWidthDp: Float,
        symmetric: Boolean,
        splitterTotalWidthDp: Float = 24f
    ): Float = if (symmetric) {
        maxSymmetricDeckWidthDp(screenWidthDp, splitterTotalWidthDp)
    } else {
        (maxCombinedDeckWidthDp(screenWidthDp, splitterTotalWidthDp) - currentRightWidthDp)
            .coerceAtLeast(MIN_DECK_WIDTH_DP)
    }

    fun maxRightDeckWidthDp(
        screenWidthDp: Float,
        currentLeftWidthDp: Float,
        symmetric: Boolean,
        splitterTotalWidthDp: Float = 24f
    ): Float = if (symmetric) {
        maxSymmetricDeckWidthDp(screenWidthDp, splitterTotalWidthDp)
    } else {
        (maxCombinedDeckWidthDp(screenWidthDp, splitterTotalWidthDp) - currentLeftWidthDp)
            .coerceAtLeast(MIN_DECK_WIDTH_DP)
    }

    fun maxKeypadHeightDp(
        screenHeightDp: Float,
        bottomPaddingDp: Float,
        bottomDockHeightDp: Float = BOTTOM_DOCK_HEIGHT_DP
    ): Float {
        if (screenHeightDp <= 0f) return 680f
        val cleanBottom = resolveEffectiveBottomPaddingDp(
            bottomPaddingDp = bottomPaddingDp,
            screenHeightDp = screenHeightDp,
            bottomDockHeightDp = bottomDockHeightDp
        )
        val standardMax = screenHeightDp -
            cleanBottom -
            bottomDockHeightDp -
            MIN_UPPER_AUX_HEIGHT_DP -
            HORIZONTAL_SPLITTER_ALLOWANCE_DP
        if (standardMax >= MIN_KEYPAD_HEIGHT_DP) {
            return standardMax
        }
        val compactMaxPreservingAux = screenHeightDp -
            cleanBottom -
            bottomDockHeightDp -
            MIN_COMPACT_AUX_HEIGHT_DP -
            HORIZONTAL_SPLITTER_ALLOWANCE_DP
        return minOf(MIN_KEYPAD_HEIGHT_DP, compactMaxPreservingAux)
            .coerceAtLeast(COMPACT_MIN_KEYPAD_HEIGHT_DP)
    }

    fun resolveEffectiveWidths(
        leftWidthDp: Float,
        rightWidthDp: Float,
        symmetric: Boolean,
        screenWidthDp: Float,
        splitterTotalWidthDp: Float
    ): Pair<Float, Float> {
        if (screenWidthDp <= 0f) {
            val l = leftWidthDp.coerceAtLeast(MIN_DECK_WIDTH_DP)
            val r = (if (symmetric) l else rightWidthDp).coerceAtLeast(MIN_DECK_WIDTH_DP)
            return l to r
        }
        if (symmetric) {
            val maxEach = maxSymmetricDeckWidthDp(screenWidthDp, splitterTotalWidthDp)
            val clamped = leftWidthDp.coerceIn(MIN_DECK_WIDTH_DP, maxEach)
            return clamped to clamped
        }
        val maxCombined = maxCombinedDeckWidthDp(screenWidthDp, splitterTotalWidthDp)
        var l = leftWidthDp.coerceIn(
            MIN_DECK_WIDTH_DP,
            (maxCombined - MIN_DECK_WIDTH_DP).coerceAtLeast(MIN_DECK_WIDTH_DP)
        )
        var r = rightWidthDp.coerceIn(
            MIN_DECK_WIDTH_DP,
            (maxCombined - MIN_DECK_WIDTH_DP).coerceAtLeast(MIN_DECK_WIDTH_DP)
        )
        if (l + r > maxCombined) {
            // Scale down proportionally to preserve user's chosen ratio while honoring 1/3 center minimum
            val scale = maxCombined / (l + r)
            l = (l * scale).coerceAtLeast(MIN_DECK_WIDTH_DP)
            r = (maxCombined - l).coerceAtLeast(MIN_DECK_WIDTH_DP)
        }
        return l to r
    }
}
