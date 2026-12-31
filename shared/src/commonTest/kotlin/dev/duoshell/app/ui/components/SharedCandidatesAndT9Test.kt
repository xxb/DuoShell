/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.unit.IntRect
import dev.duoime.engine.lite.LiteCandidate
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.terminal.TerminalCursorAnchor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SharedCandidatesAndT9Test {
    private fun sampleCandidates(): List<LiteCandidate> = listOf(
        "你好",
        "世界",
        "测试",
        "终端",
        "键盘",
        "输入",
        "代码"
    ).mapIndexed { i, w ->
        LiteCandidate(
            text = w,
            simplifiedText = w,
            consumedRawLength = w.length * 3,
            matchedSyllables = w.length,
            score = (1000 - i).toLong(),
            isFullSentence = i == 0
        )
    }

    private fun sampleChineseSnapshot(
        mode: LiteSchemaMode = LiteSchemaMode.QUANPIN,
        locked: List<String> = emptyList(),
        options: List<String> = emptyList()
    ): LiteEngineSnapshot = LiteEngineSnapshot(
        mode = mode,
        rawBuffer = "nihao",
        formattedPreEdit = "ni'hao",
        candidates = sampleCandidates(),
        highlightedIndex = 0,
        windowRows = 1,
        pageSize = 5,
        lockedT9Syllables = locked,
        t9SyllableOptions = options
    )

    @Test
    fun candidatePageGridBuildsRowsBubbleSlotsAndCompactsPreEdit() {
        val snap = sampleChineseSnapshot()
        val fixedRow = CandidatePageGrid.buildSingleRowSlots(snap)
        assertEquals(5, fixedRow.size)
        assertEquals(listOf("1", "2", "3", "4", "5"), fixedRow.map { it.badge })
        assertTrue(fixedRow[0].isPagePrimary)

        val expanded = CandidatePageGrid.buildExpandedFourRowSlots(snap)
        assertEquals(CandidatePageGrid.EXPANDED_WINDOW_ROWS, expanded.size)
        assertEquals(5, expanded[0].size)

        val dynamicRow = CandidatePageGrid.buildSingleRowSlots(snap, availableWidthDp = 320f)
        assertTrue(dynamicRow.isNotEmpty())

        val bubbleSlots = CandidatePageGrid.selectBubbleSlots(snap, maxCount = 2)
        assertEquals(2, bubbleSlots.size)
        assertEquals("你好", bubbleSlots[0].candidate?.text)

        assertEquals("ni'hao", CandidatePageGrid.compactTailPreEdit("ni'hao", maxChars = 12))
        val compacted = CandidatePageGrid.compactTailPreEdit("qing'bang'wo'xiu'fu", maxChars = 10)
        assertTrue(compacted.startsWith("…"))
        assertTrue(compacted.length <= 10)
    }

    @Test
    fun floatingCandidatePlacementClampsNormalizesAnchorsAndAvoidsCollision() {
        val offset = FloatingCandidatePlacement.resolveOffsetPx(
            normX = 1.5f,
            normY = -0.2f,
            containerWidthPx = 1000,
            containerHeightPx = 600,
            pillWidthPx = 300,
            pillHeightPx = 100,
            marginPx = 10
        )
        assertEquals(690, offset.x)
        assertEquals(10, offset.y)

        val (nx, ny) = FloatingCandidatePlacement.normalizeOffset(690f, 10f, 1000, 600, 300, 100, 10)
        assertEquals(1f, nx, 0.001f)
        assertEquals(0f, ny, 0.001f)
        assertTrue(FloatingCandidatePlacement.shouldPinOnManualDrag(cursorFollowEnabled = true))

        val anchored = FloatingCandidatePlacement.resolveCursorAnchoredOffsetPx(
            paneLeftPx = 200,
            paneTopPx = 0,
            paneWidthPx = 600,
            cursorLeftPx = 50f,
            cursorTopPx = 520f,
            cursorBottomPx = 540f,
            containerWidthPx = 1000,
            containerHeightPx = 600,
            pillWidthPx = 300,
            pillHeightPx = 100,
            marginPx = 10,
            verticalGapPx = 6
        )
        assertTrue(anchored.y < 520)

        val docked = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 120f,
            originKeyTopYPx = 450f,
            originKeyBottomYPx = 500f,
            currentAnchorXPx = 120f,
            currentKeyTopYPx = 450f,
            currentKeyBottomYPx = 500f,
            dockSideFraction = 0f,
            emergeProgress = 1f,
            terminalPaneLeftPx = 250,
            terminalPaneWidthPx = 500,
            keypadTopYPx = 300,
            bottomClearancePx = 20,
            containerWidthPx = 1000,
            containerHeightPx = 600,
            bubbleWidthPx = 160,
            bubbleHeightPx = 60,
            marginPx = 10,
            dockGapPx = 10,
            dockLiftPx = 18,
            arcPeakPx = 12,
            sproutOverlapPx = 8,
            tailEdgeInsetPx = 12f,
            tailBaseInsetPx = 24f,
            avoidBounds = IntRect(250, 360, 520, 460)
        )
        val avoided = docked.topPx + 60 <= 360 || docked.topPx >= 460 || docked.leftPx >= 520
        assertTrue(avoided)

        val metrics = FloatingCandidatePlacement.resolveCandidateBarLayoutMetrics(
            containerHeightPx = 720,
            density = 2f,
            activeCursorAnchor = TerminalCursorAnchor(
                cursorLeftPx = 40f,
                cursorTopPx = 100f,
                cursorBottomPx = 120f,
                viewportWidthPx = 800,
                viewportHeightPx = 720,
                cursorCol = 4,
                cursorRow = 5,
                cols = 80,
                rows = 24,
                cursorVisible = true,
                scrolledUp = false
            ),
            paneTopPx = 0,
            marginPx = 10,
            verticalGapPx = 6,
            hasT9Syllables = true,
            rowCount = 1
        )
        assertTrue(metrics.rowHeightDp >= FloatingCandidatePlacement.MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP)
        assertFalse(FloatingCandidatePlacement.shouldAutoHideCloud(true, isInteractingWithCloud = true, 5000L))
        assertTrue(FloatingCandidatePlacement.shouldAutoHideCloud(true, isInteractingWithCloud = false, 2200L))
        assertEquals(0, FloatingCandidatePlacement.resolveEnsureVisibleScrollPx(0, 0, 10, 40))
    }

    @Test
    fun candidateCellWeightsLayoutAndDockedHitPadsAreConsistent() {
        val layout = resolveCandidateCellLayoutSpec(
            text = "这是一段比较长的候选词文本",
            isPrimary = true,
            showBadge = true,
            typographyScale = 1f,
            cellWidthDp = 96f,
            fontScale = 1f
        )
        assertTrue(layout.fontSizeSp > 0f)
        assertEquals(2, layout.maxLines)

        val weights = resolveCandidateSlotHitWeights(
            slotWeights = listOf(1f, 1f, 1f),
            visualWidthDp = 300f,
            startEdgeHitPadDp = 12f,
            endEdgeHitPadDp = 12f
        )
        assertEquals(weights.first(), weights.last(), 0.001f)
        assertTrue(weights.first() > weights[1])

        val (topPad, bottomPad) = resolveDockedCandidateVerticalHitPadsDp(
            availableHeightDp = 48f,
            visualRowHeightDp = 32f,
            baseBottomInsetDp = 4f,
            extraBottomOverhangDp = 2f
        )
        assertEquals(16f, topPad + bottomPad, 0.001f)
        assertEquals(0f to 0f, resolveDockedCandidateVerticalHitPadsDp(28f, 32f))
    }

    @Test
    fun t9GeometryAndSymbolPanelHelpersMatchSpec() {
        assertEquals(0.75f, resolveT9TopThreeRowsFraction(listOf(1f, 1f, 1f, 1f)), 0.001f)
        assertEquals(0.75f, resolveT9TopThreeRowsFraction(emptyList()), 0.001f)

        val slot = resolveT9LeftColumnSlotDp(totalWidthDp = 320f, totalHeightDp = 220f, coverRowCount = 3)
        assertTrue(slot.widthDp > 0f)
        assertTrue(slot.heightDp > 0f)
        assertEquals(0f, resolveT9LeftColumnSlotDp(totalWidthDp = 5f, totalHeightDp = 220f).widthDp)

        assertEquals(0, resolveT9HiddenLeftColumnRowCount(t9ModeActive = false, sampleChineseSnapshot()))
        assertEquals(
            3,
            resolveT9HiddenLeftColumnRowCount(t9ModeActive = true, sampleChineseSnapshot(LiteSchemaMode.T9_PINYIN))
        )
        assertEquals(
            4,
            resolveT9HiddenLeftColumnRowCount(
                t9ModeActive = true,
                sampleChineseSnapshot(LiteSchemaMode.T9_PINYIN, options = listOf("ni", "mi"))
            )
        )

        val upper = resolveT9CategorySymbols(T9SymbolCategory.ENGLISH, englishUppercase = true)
        val lower = resolveT9CategorySymbols(T9SymbolCategory.ENGLISH, englishUppercase = false)
        assertNotEquals(lower, upper)
        assertEquals("ASCII_SYMBOL:!", buildT9PanelSymbolKeySpec("!").action)
        assertEquals(44f, resolveExpandedSyllableChipHeightDp(250f))
        assertEquals(40f, resolveExpandedSyllableChipHeightDp(200f))
        assertEquals(36f, resolveExpandedSyllableChipHeightDp(150f))
    }

    @Test
    fun cloudDisplayModeActivityKeyAndAllFourThemePalettesWork() {
        val enSnap = LiteEngineSnapshot(mode = LiteSchemaMode.ENGLISH)
        val preview = EnglishBubbleUiState(keycapPreview = "hello", previewSeq = 3L)
        assertEquals(
            CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW,
            resolveCloudBubbleDisplayMode(enSnap, preview, englishBubbleEnabled = true)
        )
        assertEquals(
            CloudBubbleDisplayMode.HIDDEN,
            resolveCloudBubbleDisplayMode(enSnap, preview, englishBubbleEnabled = false)
        )
        assertEquals(
            ENGLISH_KEYCAP_AUTO_HIDE_MS,
            resolveCloudAutoHideTimeoutMs(CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW)
        )
        assertTrue(formatEnglishStreakPreview("abcdefghijklmnopqrstuvwxyz").startsWith("…"))

        val cnKey = buildCloudActivityKeyUnified(
            displayMode = CloudBubbleDisplayMode.CHINESE_CANDIDATES,
            imeSnapshot = sampleChineseSnapshot(),
            englishBubbleState = preview,
            strikeSeq = 7L,
            cloudInteractionSeq = 1L
        )
        assertEquals(CloudBubbleDisplayMode.CHINESE_CANDIDATES, cnKey.displayMode)
        assertEquals(7L, cnKey.chineseKey?.strikeSeq)

        for (theme in DeckVisualTheme.entries) {
            val style = CandidateBarThemeStyle(visualTheme = theme, intensity = 0.7f)
            assertTrue(resolveCandidateBarCardPalette(style, isDragging = false).cardCorner.value >= 12f)
            assertTrue(resolveCandidateCellVisuals(2, isPrimary = true, style).wordFontSize.value > 0f)
            assertEquals(resolveControlPillPalette(style, HeaderControlPillStyle()).classicFill.alpha, 1f, 0.2f)
            assertTrue(resolveSyllableChipPalette(isSelected = true, style).textColor.alpha > 0f)
            assertTrue(resolveCloudChipPalette(isPrimary = true, theme).textColor.alpha > 0f)
            assertTrue(resolveCloudBubbleChromePalette(style).contourColors.isNotEmpty())
            assertTrue(resolveT9SymbolPanelPalette(theme).containerFill.alpha > 0f)
            assertTrue(resolveT9SyllableRailVisuals(style).optionInk.alpha > 0f)
        }
    }
}
