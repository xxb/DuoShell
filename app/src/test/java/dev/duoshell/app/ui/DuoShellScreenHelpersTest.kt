/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.duoime.engine.lite.LiteCandidate
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.ui.components.FingerStrikeAnchor
import dev.duoshell.app.ui.components.KeyStrikeAnchorReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuoShellScreenHelpersTest {

    @Test
    fun `resolveDeckViewportMetrics clamps widths side rail and keypad height consistently`() {
        val settings = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.LEFT_ONE_HANDED,
            layoutUnlocked = true,
            leftDeckWidthDp = 900f,
            rightDeckWidthDp = 900f,
            symmetricDeckWidths = true,
            oneHandedDeckWidthDp = 1_200f,
            oneHandedSideRailEnabled = true,
            oneHandedSideRailCollapsed = false,
            bottomPaddingDp = 160f,
            keypadHeightDp = 700f
        )

        val metrics = resolveDeckViewportMetrics(
            settings = settings,
            screenWidthDp = 1506f,
            screenHeightDp = 360f,
            containerSizePx = IntSize(3012, 720),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )

        assertEquals(24f, metrics.splitterTotalDp, 0.01f)
        assertEquals(12f, metrics.singleSplitterDp, 0.01f)
        assertEquals(490f, metrics.effectiveLeftWidthDp, 0.5f)
        assertEquals(490f, metrics.effectiveRightWidthDp, 0.5f)
        assertEquals(DeckProportionConstraints.SIDE_RAIL_EXPANDED_WIDTH_DP, metrics.effectiveSideRailWidthDp, 0.01f)
        assertTrue(metrics.canExpandSideRail)
        assertTrue(metrics.isSideRailExpanded)
        assertEquals(24f, metrics.oneHandedSplitterTotalDp, 0.01f)
        assertEquals(932f, metrics.effectiveOneHandedWidthDp, 0.5f)
        assertEquals(6f, metrics.effectiveBottomPaddingDp, 0.01f)
        assertTrue(metrics.effectiveKeypadHeightDp <= DeckProportionConstraints.MIN_KEYPAD_HEIGHT_DP)
    }

    @Test
    fun `resolveDeckStretchSummary formats split and one-handed modes including T9 and rail`() {
        val splitSettings = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.SPLIT,
            leftDeckWidthDp = 320f,
            rightDeckWidthDp = 340f,
            symmetricDeckWidths = false
        )
        val splitMetrics = resolveDeckViewportMetrics(
            settings = splitSettings,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        assertEquals(
            "Deck 320/340dp",
            resolveDeckStretchSummary(
                settings = splitSettings,
                imeMode = LiteSchemaMode.QUANPIN,
                fnActive = false,
                metrics = splitMetrics
            )
        )

        val leftT9Settings = splitSettings.copy(
            handMode = DeckHandMode.LEFT_ONE_HANDED,
            oneHandedDeckWidthDp = 360f,
            oneHandedChineseT9Enabled = true,
            oneHandedSideRailEnabled = true,
            oneHandedSideRailCollapsed = false
        )
        val leftMetrics = resolveDeckViewportMetrics(
            settings = leftT9Settings,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        assertEquals(
            "Left T9 5×4 360dp + Rail 48dp",
            resolveDeckStretchSummary(
                settings = leftT9Settings,
                imeMode = LiteSchemaMode.T9_PINYIN,
                fnActive = false,
                metrics = leftMetrics
            )
        )
        assertEquals(
            "Left 10×5 360dp + Rail 48dp",
            resolveDeckStretchSummary(
                settings = leftT9Settings,
                imeMode = LiteSchemaMode.T9_PINYIN,
                fnActive = true,
                metrics = leftMetrics
            )
        )

        val classicLeftSettings = leftT9Settings.copy(deckLayoutStyle = DeckLayoutStyle.CLASSIC)
        val classicLeftMetrics = resolveDeckViewportMetrics(
            settings = classicLeftSettings,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        assertTrue(leftMetrics.effectiveKeypadHeightDp < classicLeftMetrics.effectiveKeypadHeightDp)
        assertEquals(
            "Left 10×6 360dp + Rail 48dp",
            resolveDeckStretchSummary(
                settings = classicLeftSettings,
                imeMode = LiteSchemaMode.T9_PINYIN,
                fnActive = true,
                metrics = classicLeftMetrics
            )
        )

        val rightNoRailSettings = leftT9Settings.copy(
            handMode = DeckHandMode.RIGHT_ONE_HANDED,
            oneHandedSideRailEnabled = false
        )
        val rightMetrics = resolveDeckViewportMetrics(
            settings = rightNoRailSettings,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        assertEquals(
            "Right 10×5 360dp",
            resolveDeckStretchSummary(
                settings = rightNoRailSettings,
                imeMode = LiteSchemaMode.QUANPIN,
                fnActive = false,
                metrics = rightMetrics
            )
        )
        val classicRightSettings = rightNoRailSettings.copy(deckLayoutStyle = DeckLayoutStyle.CLASSIC)
        assertEquals(
            "Right 10×6 360dp",
            resolveDeckStretchSummary(
                settings = classicRightSettings,
                imeMode = LiteSchemaMode.QUANPIN,
                fnActive = false,
                metrics = rightMetrics
            )
        )
    }

    @Test
    fun `resolveInlinePreEdit obeys cursor follow flag and pre-edit presence`() {
        val candidate = LiteCandidate(
            text = "你好",
            simplifiedText = "你好",
            consumedRawLength = 5,
            matchedSyllables = 2,
            score = 100L,
            isFullSentence = true
        )
        val activeSnapshot = LiteEngineSnapshot(
            mode = LiteSchemaMode.QUANPIN,
            rawBuffer = "nihao",
            formattedPreEdit = "ni'hao",
            candidates = listOf(candidate),
            highlightedIndex = 0
        )

        assertNull(resolveInlinePreEdit(candidateCursorFollow = false, imeSnapshot = activeSnapshot))
        assertNull(resolveInlinePreEdit(candidateCursorFollow = true, imeSnapshot = LiteEngineSnapshot()))

        val resolved = resolveInlinePreEdit(candidateCursorFollow = true, imeSnapshot = activeSnapshot)
        assertNotNull(resolved)
        assertEquals("你好", resolved!!.primaryText)
        assertEquals("ni'hao", resolved.formattedPinyin)
    }

    @Test
    fun `splitter and lift adjustment helpers respect proportion bounds`() {
        val symSettings = AppSettings.freshDefaults().copy(
            layoutUnlocked = true,
            symmetricDeckWidths = true,
            leftDeckWidthDp = 300f,
            rightDeckWidthDp = 300f
        )
        val widenedSym = adjustSplitLeftDeckWidth(symSettings, deltaDp = 500f, screenWidthDp = 1506f)
        assertEquals(490f, widenedSym.leftDeckWidthDp, 0.5f)
        assertEquals(490f, widenedSym.rightDeckWidthDp, 0.5f)

        val asymSettings = symSettings.copy(symmetricDeckWidths = false, rightDeckWidthDp = 200f)
        val narrowedRight = adjustSplitRightDeckWidth(asymSettings, deltaDp = -150f, screenWidthDp = 1506f)
        assertEquals(DeckProportionConstraints.MIN_DECK_WIDTH_DP, narrowedRight.rightDeckWidthDp, 0.01f)
        assertEquals(300f, narrowedRight.leftDeckWidthDp, 0.01f)

        val oneHanded = asymSettings.copy(
            oneHandedDeckWidthDp = 356f,
            oneHandedSideRailEnabled = true,
            oneHandedSideRailCollapsed = false
        )
        val stretchedOneHanded = adjustOneHandedDeckWidth(oneHanded, deltaDp = 1000f, screenWidthDp = 1506f)
        assertEquals(932f, stretchedOneHanded.oneHandedDeckWidthDp, 0.5f)
        val shrunkOneHanded = adjustOneHandedDeckWidth(oneHanded, deltaDp = -500f, screenWidthDp = 1506f)
        assertEquals(
            DeckProportionConstraints.MIN_ONE_HANDED_DECK_WIDTH_DP,
            shrunkOneHanded.oneHandedDeckWidthDp,
            0.01f
        )

        val stretchedRail = adjustOneHandedSideRailWidth(oneHanded, deltaDp = 40f, screenWidthDp = 1506f)
        assertEquals(88f, stretchedRail.oneHandedSideRailWidthDp, 0.01f)
        val maxedRail = adjustOneHandedSideRailWidth(oneHanded, deltaDp = 200f, screenWidthDp = 1506f)
        assertEquals(DeckProportionConstraints.MAX_SIDE_RAIL_WIDTH_DP, maxedRail.oneHandedSideRailWidthDp, 0.01f)
        val minRail = adjustOneHandedSideRailWidth(oneHanded, deltaDp = -200f, screenWidthDp = 1506f)
        assertEquals(DeckProportionConstraints.MIN_SIDE_RAIL_WIDTH_DP, minRail.oneHandedSideRailWidthDp, 0.01f)

        // When one-handed deck already uses 900dp, stretching rail must stop at 80dp to preserve >= 1/3 center
        val wideDeckOneHanded = oneHanded.copy(oneHandedDeckWidthDp = 900f)
        val cappedRail = adjustOneHandedSideRailWidth(wideDeckOneHanded, deltaDp = 80f, screenWidthDp = 1506f)
        assertEquals(80f, cappedRail.oneHandedSideRailWidthDp, 0.01f)
        assertEquals(900f, cappedRail.oneHandedDeckWidthDp, 0.01f)

        // Collapsed or disabled rail ignores drag adjustments so hidden width isn't mutated silently
        val collapsedRail = oneHanded.copy(oneHandedSideRailCollapsed = true, oneHandedSideRailWidthDp = 72f)
        assertEquals(
            72f,
            adjustOneHandedSideRailWidth(collapsedRail, deltaDp = 20f, screenWidthDp = 1506f).oneHandedSideRailWidthDp,
            0.01f
        )
        val disabledRail = oneHanded.copy(oneHandedSideRailEnabled = false, oneHandedSideRailWidthDp = 72f)
        assertEquals(
            72f,
            adjustOneHandedSideRailWidth(disabledRail, deltaDp = 20f, screenWidthDp = 1506f).oneHandedSideRailWidthDp,
            0.01f
        )

        // Splitter drag signs: LEFT_ONE_HANDED (-dx widens), RIGHT_ONE_HANDED (+dx widens)
        val leftMode = oneHanded.copy(handMode = DeckHandMode.LEFT_ONE_HANDED, oneHandedSideRailWidthDp = 48f)
        assertEquals(
            68f,
            applyOneHandedSideRailSplitterDrag(leftMode, dxDp = -20f, screenWidthDp = 1506f).oneHandedSideRailWidthDp,
            0.01f
        )
        assertEquals(
            44f,
            applyOneHandedSideRailSplitterDrag(leftMode, dxDp = 20f, screenWidthDp = 1506f).oneHandedSideRailWidthDp,
            0.01f
        )
        val rightMode = oneHanded.copy(handMode = DeckHandMode.RIGHT_ONE_HANDED, oneHandedSideRailWidthDp = 48f)
        assertEquals(
            68f,
            applyOneHandedSideRailSplitterDrag(rightMode, dxDp = 20f, screenWidthDp = 1506f).oneHandedSideRailWidthDp,
            0.01f
        )
        assertEquals(
            44f,
            applyOneHandedSideRailSplitterDrag(rightMode, dxDp = -20f, screenWidthDp = 1506f).oneHandedSideRailWidthDp,
            0.01f
        )
        val splitMode = oneHanded.copy(handMode = DeckHandMode.SPLIT, oneHandedSideRailWidthDp = 48f)
        assertEquals(
            48f,
            applyOneHandedSideRailSplitterDrag(splitMode, dxDp = 20f, screenWidthDp = 1506f).oneHandedSideRailWidthDp,
            0.01f
        )

        val lifted = adjustBottomPadding(symSettings, deltaDp = 8f, screenHeightDp = 904f, bottomDockHeightDp = 92f)
        assertEquals(symSettings.bottomPaddingDp + 8f, lifted.bottomPaddingDp, 0.01f)

        val tallerClassicKeypad = adjustKeypadHeight(
            symSettings.copy(deckLayoutStyle = DeckLayoutStyle.CLASSIC),
            deltaDyDp = -40f,
            screenHeightDp = 904f,
            bottomDockHeightDp = 92f
        )
        assertEquals(symSettings.keypadHeightDp + 40f, tallerClassicKeypad.keypadHeightDp, 0.01f)

        val tallerStreamlinedKeypad = adjustKeypadHeight(
            symSettings,
            deltaDyDp = -40f,
            screenHeightDp = 904f,
            bottomDockHeightDp = 92f
        )
        val initialStreamlinedMetrics = resolveDeckViewportMetrics(
            settings = symSettings,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        val tallerStreamlinedMetrics = resolveDeckViewportMetrics(
            settings = tallerStreamlinedKeypad,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        assertEquals(
            initialStreamlinedMetrics.effectiveKeypadHeightDp + 40f,
            tallerStreamlinedMetrics.effectiveKeypadHeightDp,
            0.05f
        )
        assertEquals(symSettings.keypadHeightDp + 48f, tallerStreamlinedKeypad.keypadHeightDp, 0.05f)
    }

    @Test
    fun `streamlined adjustKeypadHeight scales drag delta and reaches full viewport max on 600dp screens`() {
        val settings = AppSettings.freshDefaults().copy(
            deckLayoutStyle = DeckLayoutStyle.STREAMLINED,
            bottomPaddingDp = 24f,
            keypadHeightDp = 336f
        )
        val initialMetrics = resolveDeckViewportMetrics(
            settings = settings,
            screenWidthDp = 1000f,
            screenHeightDp = 600f,
            containerSizePx = IntSize(2000, 1200),
            bottomDockHeightDp = 92f
        )
        assertEquals(280f, initialMetrics.effectiveKeypadHeightDp, 0.05f)

        // Small upward drag must grow rendered height rather than inverting due to unscaled clamping
        val draggedUp1dp = adjustKeypadHeight(
            current = settings,
            deltaDyDp = -1f,
            screenHeightDp = 600f,
            bottomDockHeightDp = 92f
        )
        val after1dpMetrics = resolveDeckViewportMetrics(
            settings = draggedUp1dp,
            screenWidthDp = 1000f,
            screenHeightDp = 600f,
            containerSizePx = IntSize(2000, 1200),
            bottomDockHeightDp = 92f
        )
        assertEquals(281f, after1dpMetrics.effectiveKeypadHeightDp, 0.05f)

        // Large upward drag reaches exact viewport max (326dp) rather than stopping prematurely
        val draggedMax = adjustKeypadHeight(
            current = settings,
            deltaDyDp = -200f,
            screenHeightDp = 600f,
            bottomDockHeightDp = 92f
        )
        val maxMetrics = resolveDeckViewportMetrics(
            settings = draggedMax,
            screenWidthDp = 1000f,
            screenHeightDp = 600f,
            containerSizePx = IntSize(2000, 1200),
            bottomDockHeightDp = 92f
        )
        assertEquals(326f, maxMetrics.effectiveKeypadHeightDp, 0.05f)
    }

    @Test
    fun `resolveFingerCloudGeometry uses recorded anchors when present and falls back deterministically`() {
        val density = Density(2f)
        val settings = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.SPLIT,
            leftDeckWidthDp = 300f,
            rightDeckWidthDp = 300f,
            keypadHeightDp = 336f,
            bottomPaddingDp = 24f
        )
        val metrics = resolveDeckViewportMetrics(
            settings = settings,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        val anchors = DeckOverlayAnchorState()

        val fallback = resolveFingerCloudGeometry(
            settings = settings,
            anchors = anchors,
            metrics = metrics,
            density = density
        )
        assertEquals(((300f + 1f) * 2f).toInt(), fallback.terminalPaneLeftPx)
        assertEquals(((1506f - 300f - 300f - 2f) * 2f).toInt(), fallback.terminalPaneWidthPx)
        assertEquals((300f * 0.55f) * 2f, fallback.anchor.anchorXPx, 0.1f)
        assertFalse(fallback.maxBubbleWidthDp < 156f)

        anchors.updateRootPosition(Offset(10f, 20f))
        anchors.updateTerminalPaneBounds(Offset(620f, 20f), widthPx = 1200)
        anchors.reportKeyStrikeAnchor(
            KeyStrikeAnchorReport(
                anchorRootX = 210f,
                keyTopRootY = 920f,
                keyBottomRootY = 1020f
            )
        )

        val measured = resolveFingerCloudGeometry(
            settings = settings,
            anchors = anchors,
            metrics = metrics,
            density = density
        )
        assertEquals(610, measured.terminalPaneLeftPx)
        assertEquals(1200, measured.terminalPaneWidthPx)
        assertEquals(
            FingerStrikeAnchor(
                anchorXPx = 200f,
                keyTopYPx = 900f,
                keyBottomYPx = 1000f,
                strikeSeq = 1L
            ),
            measured.anchor
        )
    }

    @Test
    fun `resolveFingerCloudGeometry accounts for dual splitters in left and right one-handed modes`() {
        val density = Density(2f)
        val anchors = DeckOverlayAnchorState()

        val leftExpanded = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.LEFT_ONE_HANDED,
            layoutUnlocked = true,
            oneHandedDeckWidthDp = 400f,
            oneHandedSideRailEnabled = true,
            oneHandedSideRailCollapsed = false,
            oneHandedSideRailWidthDp = 84f
        )
        val leftMetrics = resolveDeckViewportMetrics(
            settings = leftExpanded,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        assertEquals(
            "Left 10×5 400dp + Rail 84dp",
            resolveDeckStretchSummary(leftExpanded, LiteSchemaMode.QUANPIN, fnActive = false, metrics = leftMetrics)
        )
        val leftCloud = resolveFingerCloudGeometry(leftExpanded, anchors, leftMetrics, density)
        assertEquals(((400f + 12f) * 2f).toInt(), leftCloud.terminalPaneLeftPx)
        assertEquals(((1506f - 400f - 24f - 84f) * 2f).toInt(), leftCloud.terminalPaneWidthPx)

        val rightExpanded = leftExpanded.copy(handMode = DeckHandMode.RIGHT_ONE_HANDED)
        val rightMetrics = resolveDeckViewportMetrics(
            settings = rightExpanded,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        val rightCloud = resolveFingerCloudGeometry(rightExpanded, anchors, rightMetrics, density)
        assertEquals(((84f + 12f) * 2f).toInt(), rightCloud.terminalPaneLeftPx)
        assertEquals(((1506f - 400f - 24f - 84f) * 2f).toInt(), rightCloud.terminalPaneWidthPx)

        val rightCollapsed = rightExpanded.copy(oneHandedSideRailCollapsed = true)
        val collapsedMetrics = resolveDeckViewportMetrics(
            settings = rightCollapsed,
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerSizePx = IntSize(3012, 1808),
            bottomDockHeightDp = 92f
        )
        assertFalse(collapsedMetrics.isSideRailExpanded)
        assertEquals(12f, collapsedMetrics.oneHandedSplitterTotalDp, 0.01f)
        val collapsedCloud = resolveFingerCloudGeometry(rightCollapsed, anchors, collapsedMetrics, density)
        assertEquals((16f * 2f).toInt(), collapsedCloud.terminalPaneLeftPx)
        assertEquals(((1506f - 400f - 12f - 16f) * 2f).toInt(), collapsedCloud.terminalPaneWidthPx)
    }
}
