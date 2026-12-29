/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.AppStringsZhTw
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BookReaderOverlayTest {

    private fun compositeOver(fg: Color, bg: Color): Color {
        val a = fg.alpha.coerceIn(0f, 1f)
        return Color(
            red = fg.red * a + bg.red * (1f - a),
            green = fg.green * a + bg.green * (1f - a),
            blue = fg.blue * a + bg.blue * (1f - a),
            alpha = 1f
        )
    }

    private fun relativeLuminance(c: Color): Double {
        fun channel(v: Float): Double {
            val s = v.coerceIn(0f, 1f).toDouble()
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun assertStrictGray(label: String, c: Color) {
        assertEquals("$label must be opaque", 1f, c.alpha, 1e-4f)
        assertTrue("$label R (${c.red}) != G (${c.green})", abs(c.red - c.green) < 1e-4f)
        assertTrue("$label G (${c.green}) != B (${c.blue})", abs(c.green - c.blue) < 1e-4f)
    }

    private fun assertContrastAtLeast(label: String, fg: Color, bg: Color, minRatio: Double) {
        val opaqueBg = if (bg.alpha < 1f) compositeOver(bg, Color.Black) else bg
        val opaqueFg = if (fg.alpha < 1f) compositeOver(fg, opaqueBg) else fg
        val ratio = contrastRatio(opaqueFg, opaqueBg)
        assertTrue("$label contrast ($ratio) must be >= $minRatio", ratio >= minRatio)
    }

    @Test
    fun `resolveBookReaderPalette handles EINK_MONOCHROME grayscale and Kaleido accents with animations disabled`() {
        val mono = resolveBookReaderPalette(DeckVisualTheme.EINK_MONOCHROME, kaleidoAccent = false)
        assertTrue(mono.isEink)
        assertFalse(mono.useAnimations)
        assertFalse(mono.kaleidoAccent)
        assertEquals(Color(0xFFFFFFFF), mono.background)
        assertEquals(mono.background, mono.toolbarBackground)
        assertEquals(Color(0xFFEBEBEB), mono.surface)
        assertEquals(Color(0xFF000000), mono.ink)
        assertEquals(Color(0xFF000000), mono.headingInk)
        assertEquals(Color(0xFF666666), mono.mutedInk)
        assertEquals(Color(0xFF666666), mono.processInk)
        assertEquals(Color(0xFFCCCCCC), mono.border)
        assertEquals(Color(0xFFCCCCCC), mono.divider)
        assertEquals(Color(0xFF000000), mono.toolbarBorder)
        assertEquals(Color(0xFF000000), mono.activePillBg)
        assertEquals(Color(0xFFFFFFFF), mono.activePillText)

        listOf(
            "background" to mono.background,
            "toolbarBackground" to mono.toolbarBackground,
            "surface" to mono.surface,
            "ink" to mono.ink,
            "headingInk" to mono.headingInk,
            "secondaryInk" to mono.secondaryInk,
            "mutedInk" to mono.mutedInk,
            "processInk" to mono.processInk,
            "disabledInk" to mono.disabledInk,
            "border" to mono.border,
            "divider" to mono.divider,
            "toolbarBorder" to mono.toolbarBorder,
            "activePillBg" to mono.activePillBg,
            "activePillText" to mono.activePillText,
            "accent" to mono.accent,
            "warningAccent" to mono.warningAccent,
            "errorAccent" to mono.errorAccent,
            "diffAddBg" to mono.diffAddBg,
            "diffRemoveBg" to mono.diffRemoveBg,
            "diffAddInk" to mono.diffAddInk,
            "diffRemoveInk" to mono.diffRemoveInk,
            "diffHunkInk" to mono.diffHunkInk,
            "selectionBg" to mono.selectionBg
        ).forEach { (name, color) ->
            assertStrictGray("E-Ink mono $name", color)
        }
        assertEquals(Color(0xFFC8C8C8), mono.selectionBg)
        assertNotEquals("E-Ink mono selectionBg must differ from background", mono.background, mono.selectionBg)
        assertNotEquals("E-Ink mono selectionBg must differ from surface", mono.surface, mono.selectionBg)
        assertContrastAtLeast("E-Ink mono ink/bg", mono.ink, mono.background, 20.0)
        assertContrastAtLeast("E-Ink mono muted/bg", mono.mutedInk, mono.background, 4.5)
        assertContrastAtLeast("E-Ink mono processInk/bg", mono.processInk, mono.background, 4.5)
        assertContrastAtLeast("E-Ink mono ink/surface", mono.ink, mono.surface, 15.0)
        assertContrastAtLeast("E-Ink mono active pill", mono.activePillText, mono.activePillBg, 20.0)

        val kaleido = resolveBookReaderPalette(DeckVisualTheme.EINK_MONOCHROME, kaleidoAccent = true)
        assertTrue(kaleido.isEink)
        assertFalse(kaleido.useAnimations)
        assertTrue(kaleido.kaleidoAccent)
        assertEquals(Color(0xFFFFFFFF), kaleido.background)
        assertEquals(kaleido.background, kaleido.toolbarBackground)
        assertEquals(Color(0xFF000000), kaleido.ink)
        assertEquals(Color(0xFF666666), kaleido.processInk)
        assertContrastAtLeast("E-Ink kaleido processInk/bg", kaleido.processInk, kaleido.background, 4.5)
        assertEquals(BookKaleidoColors.Vermilion, kaleido.headingInk)
        assertEquals(BookKaleidoColors.Vermilion, kaleido.warningAccent)
        assertEquals(BookKaleidoColors.Vermilion, kaleido.errorAccent)
        assertEquals(BookKaleidoColors.Navy, kaleido.accent)
        assertEquals(BookKaleidoColors.Navy, kaleido.diffHunkInk)
        assertEquals(BookKaleidoColors.Forest, kaleido.diffAddInk)
        assertEquals(BookKaleidoColors.Vermilion, kaleido.diffRemoveInk)
        assertEquals(Color(0xFFC8C8C8), kaleido.selectionBg)
        assertNotEquals(
            "E-Ink kaleido selectionBg must differ from background",
            kaleido.background,
            kaleido.selectionBg
        )
        assertNotEquals("E-Ink kaleido selectionBg must differ from surface", kaleido.surface, kaleido.selectionBg)
    }

    @Test
    fun `resolveBookReaderPalette adapts all non-EInk themes from DuoShell tokens with animations enabled`() {
        val nonEinkThemes = listOf(
            DeckVisualTheme.NEON_LIQUID_GLASS,
            DeckVisualTheme.CLASSIC_CHARCOAL,
            DeckVisualTheme.PAPER_PARCHMENT
        )

        for (theme in nonEinkThemes) {
            val tokens = themeSurfaceTokens(theme)
            val palette = resolveBookReaderPalette(theme, kaleidoAccent = true)
            val isParchment = theme == DeckVisualTheme.PAPER_PARCHMENT

            assertFalse("$theme must not be flagged isEink", palette.isEink)
            assertTrue("$theme must enable animations", palette.useAnimations)
            assertFalse("$theme must ignore E-Ink Kaleido flag", palette.kaleidoAccent)
            assertEquals(palette.background, palette.toolbarBackground)
            assertEquals(tokens.textPrimary, palette.headingInk)
            assertEquals(tokens.divider, palette.toolbarBorder)
            if (isParchment) {
                assertEquals(Color(0xFFE4DBC8), palette.surface)
                assertEquals(tokens.textPrimary, palette.ink)
            } else {
                assertEquals(tokens.textPrimary.copy(alpha = 0.87f), palette.ink)
            }
            assertEquals(tokens.textSecondary, palette.secondaryInk)
            val expectedMuted = if (theme == DeckVisualTheme.CLASSIC_CHARCOAL) {
                tokens.textSecondary
            } else {
                tokens.textMuted
            }
            assertEquals(expectedMuted, palette.mutedInk)
            assertEquals(tokens.border, palette.border)
            assertEquals(tokens.divider, palette.divider)
            assertEquals(tokens.selectedBg, palette.activePillBg)
            assertEquals(tokens.selectedText, palette.activePillText)
            assertEquals(tokens.primaryAccent, palette.accent)
            assertEquals(tokens.warningAccent, palette.warningAccent)
            assertEquals(tokens.dangerAccent, palette.errorAccent)
            assertEquals(tokens.successBg, palette.diffAddBg)
            assertEquals(tokens.dangerBg, palette.diffRemoveBg)
            assertEquals(tokens.successAccent, palette.diffAddInk)
            assertEquals(tokens.dangerAccent, palette.diffRemoveInk)
            assertEquals(tokens.infoAccent, palette.diffHunkInk)
            assertNotEquals("$theme surface must differ from background", palette.background, palette.surface)
            assertEquals("$theme selectionBg must be opaque", 1f, palette.selectionBg.alpha, 1e-4f)
            assertNotEquals("$theme selectionBg must differ from background", palette.background, palette.selectionBg)
            assertNotEquals("$theme selectionBg must differ from surface", palette.surface, palette.selectionBg)

            assertContrastAtLeast("$theme ink/bg", palette.ink, palette.background, 7.0)
            assertContrastAtLeast("$theme headingInk/bg", palette.headingInk, palette.background, 7.0)
            assertContrastAtLeast("$theme ink/surface", palette.ink, palette.surface, 7.0)
            assertContrastAtLeast("$theme ink/toolbar", palette.ink, palette.toolbarBackground, 7.0)
            assertContrastAtLeast("$theme muted/bg", palette.mutedInk, palette.background, 4.5)
            assertContrastAtLeast("$theme processInk/bg", palette.processInk, palette.background, 4.5)
            assertContrastAtLeast("$theme active pill", palette.activePillText, palette.activePillBg, 7.0)
            assertContrastAtLeast("$theme diffAdd", palette.diffAddInk, palette.diffAddBg, 4.5)
            assertContrastAtLeast("$theme diffRemove", palette.diffRemoveInk, palette.diffRemoveBg, 4.5)
        }

        val glass = resolveBookReaderPalette(DeckVisualTheme.NEON_LIQUID_GLASS, false)
        val charcoal = resolveBookReaderPalette(DeckVisualTheme.CLASSIC_CHARCOAL, false)
        val parchment = resolveBookReaderPalette(DeckVisualTheme.PAPER_PARCHMENT, false)
        assertEquals(glass.background, glass.toolbarBackground)
        assertEquals(charcoal.background, charcoal.toolbarBackground)
        assertNotEquals(charcoal.background, parchment.background)
        assertTrue(relativeLuminance(parchment.background) > 0.70)
        assertTrue(relativeLuminance(charcoal.background) < 0.05)
        assertTrue(relativeLuminance(glass.background) < 0.05)
    }

    @Test
    fun `unified page step key actions and horizontal turn swipe with fling guard work across all themes`() {
        assertEquals(120f, computeReaderPageStepPx(0), 0.01f)
        assertEquals(120f, computeReaderPageStepPx(100), 0.01f)
        assertEquals(880f, computeReaderPageStepPx(1000), 0.01f)

        assertEquals(48f, computeReaderVerticalScrollStepPx(0), 0.01f)
        assertEquals(48f, computeReaderVerticalScrollStepPx(100), 0.01f)
        assertEquals(144f, computeReaderVerticalScrollStepPx(800), 0.01f)
        assertEquals(180f, computeReaderVerticalScrollStepPx(1000), 0.01f)
        assertEquals(180f, computeReaderVerticalScrollStepPx(2000), 0.01f)
        assertTrue(computeReaderVerticalScrollStepPx(1000) < computeReaderPageStepPx(1000))

        assertEquals(64f, computeReaderHorizontalScrollStepPx(0), 0.01f)
        assertEquals(64f, computeReaderHorizontalScrollStepPx(200), 0.01f)
        assertEquals(200f, computeReaderHorizontalScrollStepPx(800), 0.01f)
        assertEquals(240f, computeReaderHorizontalScrollStepPx(1000), 0.01f)
        assertEquals(240f, computeReaderHorizontalScrollStepPx(2000), 0.01f)

        assertEquals(BookReaderKeyAction.PAGE_UP, resolveBookReaderKeyAction(Key.PageUp))
        assertEquals(BookReaderKeyAction.PAGE_DOWN, resolveBookReaderKeyAction(Key.PageDown))
        assertEquals(BookReaderKeyAction.PAGE_DOWN, resolveBookReaderKeyAction(Key.Spacebar))
        assertEquals(BookReaderKeyAction.SCROLL_UP, resolveBookReaderKeyAction(Key.DirectionUp))
        assertEquals(BookReaderKeyAction.SCROLL_DOWN, resolveBookReaderKeyAction(Key.DirectionDown))
        assertEquals(BookReaderKeyAction.SCROLL_LEFT, resolveBookReaderKeyAction(Key.DirectionLeft))
        assertEquals(BookReaderKeyAction.SCROLL_RIGHT, resolveBookReaderKeyAction(Key.DirectionRight))
        assertEquals(BookReaderKeyAction.JUMP_TOP, resolveBookReaderKeyAction(Key.MoveHome))
        assertEquals(BookReaderKeyAction.JUMP_LATEST, resolveBookReaderKeyAction(Key.MoveEnd))
        assertEquals(BookReaderKeyAction.DISMISS, resolveBookReaderKeyAction(Key.Escape))
        assertEquals(BookReaderKeyAction.DISMISS, resolveBookReaderKeyAction(Key.Back))
        assertNull(resolveBookReaderKeyAction(Key.A))

        // Horizontal swipe switches turns: right drag -> PREV_TURN (older), left drag -> NEXT_TURN (newer)
        assertEquals(
            BookReaderKeyAction.PREV_TURN,
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = 160f,
                    deltaY = 20f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = false,
                    childConsumed = false
                )
            )
        )
        assertEquals(
            BookReaderKeyAction.NEXT_TURN,
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = -160f,
                    deltaY = 20f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = false,
                    childConsumed = false
                )
            )
        )

        // Short taps/swipes, diagonal/vertical drags, disabled turn-switching, scroll/child/selection conflicts -> null
        assertNull(
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = 80f,
                    deltaY = 5f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = false,
                    childConsumed = false
                )
            )
        )
        assertNull(
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = 180f,
                    deltaY = 140f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = false,
                    childConsumed = false
                )
            )
        )
        assertNull(
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = -180f,
                    deltaY = 10f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = false,
                    wasScrollingOnDown = false,
                    childConsumed = false
                )
            )
        )
        assertNull(
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = 180f,
                    deltaY = 10f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = true,
                    childConsumed = false
                )
            )
        )
        assertNull(
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = -180f,
                    deltaY = 10f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = false,
                    childConsumed = true
                )
            )
        )

        // Programmatic page animations must NOT suppress consecutive swipes, while user flings must
        assertFalse(isUserFlingScrolling(isScrollInProgress = false, isProgrammaticScrolling = false))
        assertFalse(isUserFlingScrolling(isScrollInProgress = false, isProgrammaticScrolling = true))
        assertFalse(isUserFlingScrolling(isScrollInProgress = true, isProgrammaticScrolling = true))
        assertTrue(isUserFlingScrolling(isScrollInProgress = true, isProgrammaticScrolling = false))
        assertEquals(
            BookReaderKeyAction.NEXT_TURN,
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = -160f,
                    deltaY = 10f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = isUserFlingScrolling(
                        isScrollInProgress = true,
                        isProgrammaticScrolling = true
                    ),
                    childConsumed = false
                )
            )
        )
        assertNull(
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = -160f,
                    deltaY = 10f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = isUserFlingScrolling(
                        isScrollInProgress = true,
                        isProgrammaticScrolling = false
                    ),
                    childConsumed = false
                )
            )
        )

        // Interaction helpers are theme-agnostic; only animation preference differs between E-Ink and normal themes
        val einkPalette = resolveBookReaderPalette(DeckVisualTheme.EINK_MONOCHROME, kaleidoAccent = false)
        val glassPalette = resolveBookReaderPalette(DeckVisualTheme.NEON_LIQUID_GLASS, kaleidoAccent = false)
        assertFalse(einkPalette.useAnimations)
        assertTrue(glassPalette.useAnimations)
    }

    @Test
    fun `computeReaderScrollPercent tracks top intermediate bottom and single-screen states accurately`() {
        assertEquals(0, computeReaderScrollPercent(0, 0, 0, canScrollForward = false, canScrollBackward = false))
        assertEquals(100, computeReaderScrollPercent(0, 0, 5, canScrollForward = false, canScrollBackward = false))
        assertEquals(0, computeReaderScrollPercent(0, 0, 20, canScrollForward = true, canScrollBackward = false))
        assertEquals(100, computeReaderScrollPercent(15, 80, 20, canScrollForward = false, canScrollBackward = true))

        val early = computeReaderScrollPercent(0, 120, 20, canScrollForward = true, canScrollBackward = true)
        val mid = computeReaderScrollPercent(10, 0, 20, canScrollForward = true, canScrollBackward = true)
        val nearEnd = computeReaderScrollPercent(19, 250, 20, canScrollForward = true, canScrollBackward = true)
        assertTrue("Early scroll ($early) should be in 1..49", early in 1..49)
        assertEquals(50, mid)
        assertTrue("Near-end scroll ($nearEnd) should be < 100 while canScrollForward", nearEnd in 51..99)
        assertTrue("Progress must increase monotonically", early < mid && mid < nearEnd)
    }

    @Test
    fun `BookDocument visibleBlockEntries cleans orphan dividers and resolves anchor index cleanly`() {
        val processPara = BookBlock.Paragraph(
            anchorLineIndex = 0,
            spans = listOf(BookTextSpan("Thinking...", BookTextStyle.MUTED)),
            isProcessOnly = true
        )
        val bodyHeading = BookBlock.Heading(
            anchorLineIndex = 2,
            level = 1,
            spans = listOf(BookTextSpan("Final Answer", BookTextStyle.BOLD)),
            isProcessOnly = false
        )
        val bodyPara = BookBlock.Paragraph(
            anchorLineIndex = 4,
            spans = listOf(BookTextSpan("All checks passed.", BookTextStyle.PLAIN)),
            isProcessOnly = false
        )
        val blocks = listOf(
            BookBlock.Divider(0),
            processPara,
            BookBlock.Divider(1),
            BookBlock.Divider(2),
            bodyHeading,
            bodyPara,
            BookBlock.Divider(5)
        )

        val compact = BookDocument(
            title = "Test",
            sourceLabel = "herdr-core",
            blocks = blocks,
            initialAnchorBlockIndex = 1
        ).visibleBlockEntries(compactMode = true)
        assertEquals(2, compact.size)
        assertEquals(4, compact[0].first)
        assertEquals(5, compact[1].first)
        assertEquals(
            0,
            BookDocument(
                title = "Test",
                sourceLabel = "herdr-core",
                blocks = blocks,
                initialAnchorBlockIndex = 1
            ).resolveVisibleAnchorIndex(compact)
        )
        assertEquals(
            1,
            BookDocument(
                title = "Test",
                sourceLabel = "herdr-core",
                blocks = blocks,
                initialAnchorBlockIndex = 5
            ).resolveVisibleAnchorIndex(compact)
        )
        assertEquals(
            1,
            BookDocument(
                title = "Test",
                sourceLabel = "herdr-core",
                blocks = blocks,
                initialAnchorBlockIndex = 99
            ).resolveVisibleAnchorIndex(compact)
        )

        val rawDoc = BookDocument(
            title = "Test",
            sourceLabel = "herdr-core",
            blocks = blocks,
            initialAnchorBlockIndex = 4
        )
        val raw = rawDoc.visibleBlockEntries(compactMode = false)
        assertEquals(4, raw.size)
        assertEquals(processPara, raw[0].second)
        assertTrue(raw[1].second is BookBlock.Divider)
        assertEquals(bodyHeading, raw[2].second)
        assertEquals(bodyPara, raw[3].second)
        assertEquals(2, rawDoc.resolveVisibleAnchorIndex(raw))
    }

    @Test
    fun `display state and modal callbacks keep backwards-compatible defaults`() {
        val display = EinkBookReaderDisplayState(
            fontSizeSp = BOOK_READER_DEFAULT_FONT_SP,
            hideProcess = true
        )
        assertNull(display.visualTheme)
        assertFalse(display.isRefreshing)
        assertFalse(display.kaleidoAccent)
        assertTrue(display.kaleidoToggleVisible)
        assertEquals(0L, display.openGeneration)

        val callbacks = EinkBookReaderModalCallbacks(
            onChangeFontSize = {},
            onToggleHideProcess = {},
            onCopyText = {},
            onMarkInteraction = {},
            onDismiss = {}
        )
        callbacks.onRefresh()
        callbacks.onToggleKaleidoAccent()
    }

    @Test
    fun `resolveBookReaderDisplayTitle localizes blank and default sentinels across EN ZH-CN and ZH-TW`() {
        val parsedDefaultTitle = BookReaderParser.parsePlainText("● Output\n", title = "").title
        assertEquals("终端阅读", parsedDefaultTitle)

        val locales = listOf(AppStringsEn, AppStringsZhCn, AppStringsZhTw)
        for (strings in locales) {
            val expected = strings.overlays.readerDefaultTitle
            assertEquals(expected, resolveBookReaderDisplayTitle("", expected))
            assertEquals(expected, resolveBookReaderDisplayTitle("   ", expected))
            assertEquals(expected, resolveBookReaderDisplayTitle("终端阅读", expected))
            assertEquals(expected, resolveBookReaderDisplayTitle("阅读视图", expected))
            assertEquals(expected, resolveBookReaderDisplayTitle(parsedDefaultTitle, expected))
            assertEquals("codex-pane", resolveBookReaderDisplayTitle("codex-pane", expected))
        }
    }

    @Test
    fun `canReaderJumpLatest requires non-empty entries and forward scrollability`() {
        assertFalse(canReaderJumpLatest(totalItems = 0, canScrollForward = false))
        assertFalse(canReaderJumpLatest(totalItems = 0, canScrollForward = true))
        assertFalse(canReaderJumpLatest(totalItems = 5, canScrollForward = false))
        assertTrue(canReaderJumpLatest(totalItems = 1, canScrollForward = true))
        assertTrue(canReaderJumpLatest(totalItems = 20, canScrollForward = true))
    }

    @Test
    fun `selectHorizontalScrollTargetKey prefers active visible overflow and falls back cleanly`() {
        // Preferred key wins when both visible and overflowing
        assertEquals(
            7,
            selectHorizontalScrollTargetKey(
                visibleKeys = listOf(2, 5, 7, 9),
                overflowKeys = setOf(2, 7),
                preferredKey = 7
            )
        )
        // Falls back to first visible overflowing key when preferred is off-screen
        assertEquals(
            5,
            selectHorizontalScrollTargetKey(
                visibleKeys = listOf(3, 5, 8),
                overflowKeys = setOf(1, 5, 8),
                preferredKey = 1
            )
        )
        // Falls back to first visible overflowing key when preferred is no longer overflowing
        assertEquals(
            8,
            selectHorizontalScrollTargetKey(
                visibleKeys = listOf(3, 5, 8),
                overflowKeys = setOf(8),
                preferredKey = 5
            )
        )
        // Returns null when no visible block overflows horizontally
        assertNull(
            selectHorizontalScrollTargetKey(
                visibleKeys = listOf(3, 5, 8),
                overflowKeys = setOf(1, 9),
                preferredKey = 1
            )
        )
        assertNull(
            selectHorizontalScrollTargetKey(
                visibleKeys = emptyList(),
                overflowKeys = setOf(1),
                preferredKey = 1
            )
        )
    }

    @Test
    fun `font bounds computeReaderSidePaddingDp and resolveBulletMarkerWidthDp follow book measure rules`() {
        assertEquals(14f, BOOK_READER_MIN_FONT_SP, 0.01f)
        assertEquals(18f, BOOK_READER_DEFAULT_FONT_SP, 0.01f)
        assertEquals(36f, BOOK_READER_MAX_FONT_SP, 0.01f)

        // Phone (< 420dp) and medium (< 600dp) ignore font size for side padding
        for (fontSp in listOf(18f, 26f, 36f)) {
            assertEquals(16f, computeReaderSidePaddingDp(availableDp = 360f, fontSizeSp = fontSp), 0.01f)
            assertEquals(20f, computeReaderSidePaddingDp(availableDp = 500f, fontSizeSp = fontSp), 0.01f)
        }

        // Tablet 640dp & 800dp: minPad 24dp (centered measure 48em exceeds available width)
        for (fontSp in listOf(18f, 26f, 36f)) {
            assertEquals(24f, computeReaderSidePaddingDp(availableDp = 640f, fontSizeSp = fontSp), 0.01f)
            assertEquals(24f, computeReaderSidePaddingDp(availableDp = 800f, fontSizeSp = fontSp), 0.01f)
        }

        // Wide tablet widths (1000..1280dp): 48em measure capped by min(72dp, 6%) -> >= 85% width utilization
        val expectedWidePads = mapOf(
            1000f to listOf(18f to 60f, 26f to 24f, 36f to 24f),
            1150f to listOf(18f to 69f, 26f to 24f, 36f to 24f),
            1280f to listOf(18f to 72f, 26f to 24f, 36f to 24f)
        )
        for ((widthDp, cases) in expectedWidePads) {
            for ((fontSp, expectedPad) in cases) {
                val pad = computeReaderSidePaddingDp(availableDp = widthDp, fontSizeSp = fontSp)
                assertEquals("width=$widthDp font=$fontSp", expectedPad, pad, 0.01f)
                val utilization = (widthDp - 2f * pad) / widthDp
                assertTrue(
                    "Tablet width=$widthDp font=$fontSp utilization=$utilization must be >= 0.85",
                    utilization >= 0.85f
                )
            }
        }

        // Body line-height multiplier tapers smoothly from 1.7f (<=24sp) to 1.55f (36sp)
        assertEquals(1.7f, resolveBookBodyLineHeightMult(14f), 0.001f)
        assertEquals(1.7f, resolveBookBodyLineHeightMult(18f), 0.001f)
        assertEquals(1.7f, resolveBookBodyLineHeightMult(24f), 0.001f)
        assertEquals(1.625f, resolveBookBodyLineHeightMult(30f), 0.001f)
        assertEquals(1.55f, resolveBookBodyLineHeightMult(36f), 0.001f)
        assertEquals(1.55f, resolveBookBodyLineHeightMult(42f), 0.001f)

        // Tool process font size scales to 0.84x with 12sp floor
        assertEquals(12f, resolveBookToolProcessFontSp(14f), 0.01f)
        assertEquals(18f * 0.84f, resolveBookToolProcessFontSp(18f), 0.01f)
        assertEquals(26f * 0.84f, resolveBookToolProcessFontSp(26f), 0.01f)
        assertEquals(36f * 0.84f, resolveBookToolProcessFontSp(36f), 0.01f)

        // Fixed consistent bullet marker slot widths
        assertEquals(20.dp, resolveBulletMarkerWidthDp(isOrdered = false, fontSizeSp = 14f))
        assertEquals((18f * 1.2f).dp, resolveBulletMarkerWidthDp(isOrdered = false, fontSizeSp = 18f))
        assertEquals(32.dp, resolveBulletMarkerWidthDp(isOrdered = true, fontSizeSp = 14f))
        assertEquals((18f * 2.1f).dp, resolveBulletMarkerWidthDp(isOrdered = true, fontSizeSp = 18f))
        assertTrue(
            resolveBulletMarkerWidthDp(isOrdered = true, fontSizeSp = 18f) >
                resolveBulletMarkerWidthDp(isOrdered = false, fontSizeSp = 18f)
        )
    }

    @Test
    fun `stripUserPromptDisplayPrefix strips prompt markers for display while preserving inline spans and raw copy`() {
        assertEquals(
            listOf(BookTextSpan("Fix the parser", BookTextStyle.PLAIN)),
            stripUserPromptDisplayPrefix(listOf(BookTextSpan("❯ Fix the parser", BookTextStyle.PLAIN)))
        )
        assertEquals(
            listOf(BookTextSpan("Explain diff", BookTextStyle.PLAIN)),
            stripUserPromptDisplayPrefix(listOf(BookTextSpan("  ›   Explain diff", BookTextStyle.PLAIN)))
        )
        assertEquals(
            listOf(BookTextSpan("Check tests", BookTextStyle.BOLD)),
            stripUserPromptDisplayPrefix(
                listOf(
                    BookTextSpan("you: ", BookTextStyle.PLAIN),
                    BookTextSpan("Check tests", BookTextStyle.BOLD)
                )
            )
        )
        assertEquals(
            listOf(BookTextSpan("Verify parity", BookTextStyle.PLAIN)),
            stripUserPromptDisplayPrefix(listOf(BookTextSpan("USER: Verify parity", BookTextStyle.PLAIN)))
        )
        assertEquals(
            listOf(BookTextSpan("run tests", BookTextStyle.PLAIN)),
            stripUserPromptDisplayPrefix(
                listOf(
                    BookTextSpan("❯", BookTextStyle.BOLD),
                    BookTextSpan(" ", BookTextStyle.PLAIN),
                    BookTextSpan("run tests", BookTextStyle.PLAIN)
                )
            )
        )
        // Non-matching prose and shell commands remain intact
        val nonPrompt = listOf(BookTextSpan("YouTube: tutorial", BookTextStyle.PLAIN))
        assertEquals(nonPrompt, stripUserPromptDisplayPrefix(nonPrompt))
        val shellCmd = listOf(BookTextSpan("$ git status", BookTextStyle.PLAIN))
        assertEquals(shellCmd, stripUserPromptDisplayPrefix(shellCmd))

        // Display stripping leaves BookBlock.Paragraph.toPlainCopyText() raw
        val promptBlock = BookBlock.Paragraph(
            anchorLineIndex = 0,
            spans = listOf(BookTextSpan("❯ Fix the parser", BookTextStyle.PLAIN)),
            role = BookParagraphRole.USER_PROMPT
        )
        assertEquals("❯ Fix the parser", promptBlock.toPlainCopyText())
    }

    @Test
    fun `resolveBookSelectionDebounceMs returns 900ms normal and 1200ms eink`() {
        assertEquals(900L, BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL)
        assertEquals(1_200L, BOOK_SELECTION_AUTOCOPY_DELAY_MS_EINK)
        assertEquals(900L, resolveBookSelectionDebounceMs(isEink = false))
        assertEquals(1_200L, resolveBookSelectionDebounceMs(isEink = true))
    }

    @Test
    fun `resolveBookReaderSelectionColors uses opaque grayscale on eink and high-contrast highlight elsewhere`() {
        val mono = resolveBookReaderPalette(DeckVisualTheme.EINK_MONOCHROME, kaleidoAccent = false)
        val monoColors = resolveBookReaderSelectionColors(mono)
        assertStrictGray("E-Ink mono selection background", monoColors.backgroundColor)
        assertEquals(Color(0xFFC8C8C8), monoColors.backgroundColor)
        assertEquals(mono.ink, monoColors.handleColor)
        assertNotEquals("E-Ink mono selection bg != background", mono.background, monoColors.backgroundColor)
        assertNotEquals("E-Ink mono selection bg != surface", mono.surface, monoColors.backgroundColor)
        assertContrastAtLeast("E-Ink mono ink over selection bg", mono.ink, monoColors.backgroundColor, 12.0)
        assertContrastAtLeast(
            "E-Ink mono secondaryInk over selection bg",
            mono.secondaryInk,
            monoColors.backgroundColor,
            9.0
        )
        assertContrastAtLeast("E-Ink mono mutedInk over selection bg", mono.mutedInk, monoColors.backgroundColor, 3.0)
        assertContrastAtLeast(
            "E-Ink mono processInk over selection bg",
            mono.processInk,
            monoColors.backgroundColor,
            3.0
        )

        val kaleido = resolveBookReaderPalette(DeckVisualTheme.EINK_MONOCHROME, kaleidoAccent = true)
        val kaleidoColors = resolveBookReaderSelectionColors(kaleido)
        assertStrictGray("E-Ink kaleido selection background", kaleidoColors.backgroundColor)
        assertEquals(Color(0xFFC8C8C8), kaleidoColors.backgroundColor)
        assertEquals(BookKaleidoColors.Navy, kaleidoColors.handleColor)
        assertNotEquals("E-Ink kaleido selection bg != background", kaleido.background, kaleidoColors.backgroundColor)
        assertNotEquals("E-Ink kaleido selection bg != surface", kaleido.surface, kaleidoColors.backgroundColor)
        assertContrastAtLeast("E-Ink kaleido ink over selection bg", kaleido.ink, kaleidoColors.backgroundColor, 12.0)
        assertContrastAtLeast(
            "E-Ink kaleido headingInk over selection bg",
            kaleido.headingInk,
            kaleidoColors.backgroundColor,
            4.5
        )
        assertContrastAtLeast(
            "E-Ink kaleido secondaryInk over selection bg",
            kaleido.secondaryInk,
            kaleidoColors.backgroundColor,
            9.0
        )
        assertContrastAtLeast(
            "E-Ink kaleido mutedInk over selection bg",
            kaleido.mutedInk,
            kaleidoColors.backgroundColor,
            3.0
        )
        assertContrastAtLeast(
            "E-Ink kaleido processInk over selection bg",
            kaleido.processInk,
            kaleidoColors.backgroundColor,
            3.0
        )
        assertContrastAtLeast(
            "E-Ink kaleido diffAddInk over selection bg",
            kaleido.diffAddInk,
            kaleidoColors.backgroundColor,
            4.5
        )
        assertContrastAtLeast(
            "E-Ink kaleido diffRemoveInk over selection bg",
            kaleido.diffRemoveInk,
            kaleidoColors.backgroundColor,
            4.5
        )
        assertContrastAtLeast(
            "E-Ink kaleido diffHunkInk over selection bg",
            kaleido.diffHunkInk,
            kaleidoColors.backgroundColor,
            4.5
        )

        val curatedSelectionBgs = mapOf(
            DeckVisualTheme.NEON_LIQUID_GLASS to Color(0xFF123E56),
            DeckVisualTheme.CLASSIC_CHARCOAL to Color(0xFF10372C),
            DeckVisualTheme.PAPER_PARCHMENT to Color(0xFFD2E5DC)
        )
        for ((theme, expectedBg) in curatedSelectionBgs) {
            val palette = resolveBookReaderPalette(theme, kaleidoAccent = false)
            val colors = resolveBookReaderSelectionColors(palette)
            assertEquals(palette.accent, colors.handleColor)
            assertEquals(expectedBg, palette.selectionBg)
            assertEquals(expectedBg, colors.backgroundColor)
            assertEquals("$theme selection bg must be opaque", 1f, colors.backgroundColor.alpha, 1e-4f)
            assertNotEquals("$theme selection bg != background", palette.background, colors.backgroundColor)
            assertNotEquals("$theme selection bg != surface", palette.surface, colors.backgroundColor)
            assertContrastAtLeast(
                "$theme headingInk over selection bg",
                palette.headingInk,
                colors.backgroundColor,
                7.0
            )
            assertContrastAtLeast("$theme ink over selection bg", palette.ink, colors.backgroundColor, 7.0)
            assertContrastAtLeast(
                "$theme secondaryInk over selection bg",
                palette.secondaryInk,
                colors.backgroundColor,
                4.5
            )
            assertContrastAtLeast("$theme mutedInk over selection bg", palette.mutedInk, colors.backgroundColor, 4.5)
            assertContrastAtLeast(
                "$theme processInk over selection bg",
                palette.processInk,
                colors.backgroundColor,
                3.0
            )
        }
    }

    @Test
    fun `processInk maintains accessible contrast on background and selectionBg across all 4 visual themes`() {
        for (theme in DeckVisualTheme.entries) {
            val palette = resolveBookReaderPalette(theme, kaleidoAccent = false)
            assertContrastAtLeast("$theme processInk/bg", palette.processInk, palette.background, 4.5)
            assertContrastAtLeast("$theme processInk/selectionBg", palette.processInk, palette.selectionBg, 3.0)
        }
    }

    @Test
    fun `resolveBookReaderHorizontalSwipeAction suppresses swipes when hadActiveSelection is true`() {
        for (dx in listOf(180f, -180f)) {
            assertNull(
                resolveBookReaderHorizontalSwipeAction(
                    BookHorizontalSwipeInput(
                        deltaX = dx,
                        deltaY = 5f,
                        minSwipeDistancePx = 120f,
                        canSwitchTurns = true,
                        wasScrollingOnDown = false,
                        childConsumed = false,
                        hadActiveSelection = true
                    )
                )
            )
        }
        assertEquals(
            BookReaderKeyAction.PREV_TURN,
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = 180f,
                    deltaY = 5f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = false,
                    childConsumed = false,
                    hadActiveSelection = false
                )
            )
        )
        assertEquals(
            BookReaderKeyAction.NEXT_TURN,
            resolveBookReaderHorizontalSwipeAction(
                BookHorizontalSwipeInput(
                    deltaX = -180f,
                    deltaY = 5f,
                    minSwipeDistancePx = 120f,
                    canSwitchTurns = true,
                    wasScrollingOnDown = false,
                    childConsumed = false,
                    hadActiveSelection = false
                )
            )
        )
    }

    @Test
    fun `BookReaderAutoCopyTextToolbar debounces normal and eink auto-copy idempotently`() = runTest {
        var isEink = false
        val snapshots = mutableListOf<BookSelectionUiSnapshot>()
        val toolbar = BookReaderAutoCopyTextToolbar(
            scope = this,
            debounceDelayMsProvider = { resolveBookSelectionDebounceMs(isEink) },
            isScrollingProvider = { false },
            onStateChanged = { snapshots.add(it) }
        )

        var normalCopies = 0
        toolbar.showMenu(
            rect = Rect(0f, 0f, 100f, 40f),
            onCopyRequested = { normalCopies++ }
        )
        assertTrue(toolbar.isSelectionActive)
        assertTrue(toolbar.canCopySelection)
        assertEquals(TextToolbarStatus.Shown, toolbar.status)
        assertEquals(BookSelectionUiSnapshot(isActive = true, canCopy = true), snapshots.last())

        testScheduler.advanceTimeBy(899L)
        testScheduler.runCurrent()
        assertEquals(0, normalCopies)

        testScheduler.advanceTimeBy(1L)
        testScheduler.runCurrent()
        assertEquals(1, normalCopies)
        assertFalse(toolbar.canCopySelection)
        assertFalse(toolbar.triggerPendingCopy())
        testScheduler.advanceTimeBy(2_000L)
        testScheduler.runCurrent()
        assertEquals(1, normalCopies)

        toolbar.hide()
        isEink = true
        var einkCopies = 0
        toolbar.showMenu(
            rect = Rect(0f, 50f, 120f, 90f),
            onCopyRequested = { einkCopies++ }
        )
        testScheduler.advanceTimeBy(1_199L)
        testScheduler.runCurrent()
        assertEquals(0, einkCopies)

        testScheduler.advanceTimeBy(1L)
        testScheduler.runCurrent()
        assertEquals(1, einkCopies)
        toolbar.hide()
    }

    @Test
    fun `BookReaderAutoCopyTextToolbar hide cancels handle-drag and tap-outside timers and re-arms on showMenu`() =
        runTest {
            val snapshots = mutableListOf<BookSelectionUiSnapshot>()
            val toolbar = BookReaderAutoCopyTextToolbar(
                scope = this,
                debounceDelayMsProvider = { BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL },
                isScrollingProvider = { false },
                onStateChanged = { snapshots.add(it) }
            )
            val rect = Rect(10f, 20f, 140f, 60f)
            var firstCopies = 0
            var secondCopies = 0

            toolbar.showMenu(rect = rect, onCopyRequested = { firstCopies++ })
            testScheduler.advanceTimeBy(500L)
            testScheduler.runCurrent()
            toolbar.hide()

            assertFalse(toolbar.isSelectionActive)
            assertFalse(toolbar.canCopySelection)
            assertEquals(TextToolbarStatus.Hidden, toolbar.status)
            assertEquals(BookSelectionUiSnapshot(isActive = false, canCopy = false), snapshots.last())

            testScheduler.advanceTimeBy(2_000L)
            testScheduler.runCurrent()
            assertEquals(0, firstCopies)

            // Re-arm on handle drag completion even if the selection rect matches the previous one
            toolbar.showMenu(rect = rect, onCopyRequested = { secondCopies++ })
            assertTrue(toolbar.isSelectionActive)
            assertTrue(toolbar.canCopySelection)
            testScheduler.advanceTimeBy(899L)
            testScheduler.runCurrent()
            assertEquals(0, secondCopies)
            testScheduler.advanceTimeBy(1L)
            testScheduler.runCurrent()
            assertEquals(1, secondCopies)
            toolbar.hide()
        }

    @Test
    fun `BookReaderAutoCopyTextToolbar keeps timer on same-rect showMenu while updating callback and resets on rect change`() =
        runTest {
            val toolbar = BookReaderAutoCopyTextToolbar(
                scope = this,
                debounceDelayMsProvider = { BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL },
                isScrollingProvider = { false }
            )
            val rectA = Rect(0f, 0f, 100f, 30f)
            val rectB = Rect(0f, 40f, 120f, 70f)

            var staleCallbackCount = 0
            var refreshedCallbackCount = 0
            toolbar.showMenu(rect = rectA, onCopyRequested = { staleCallbackCount++ })
            testScheduler.advanceTimeBy(600L)
            testScheduler.runCurrent()

            // Duplicate showMenu with identical rect must NOT reset/starve timer, but refreshes pendingCopyAction
            toolbar.showMenu(rect = rectA, onCopyRequested = { refreshedCallbackCount++ })
            testScheduler.advanceTimeBy(300L)
            testScheduler.runCurrent()
            assertEquals(0, staleCallbackCount)
            assertEquals(1, refreshedCallbackCount)

            toolbar.hide()
            var thirdCount = 0
            var fourthCount = 0
            toolbar.showMenu(rect = rectA, onCopyRequested = { thirdCount++ })
            testScheduler.advanceTimeBy(600L)
            testScheduler.runCurrent()

            // Changed rect resets the debounce timer from t=600ms
            toolbar.showMenu(rect = rectB, onCopyRequested = { fourthCount++ })
            testScheduler.advanceTimeBy(300L)
            testScheduler.runCurrent()
            assertEquals(0, thirdCount)
            assertEquals(0, fourthCount)

            testScheduler.advanceTimeBy(600L)
            testScheduler.runCurrent()
            assertEquals(0, thirdCount)
            assertEquals(1, fourthCount)
            toolbar.hide()
        }

    @Test
    fun `BookReaderAutoCopyTextToolbar suppresses auto-copy while scrolling and handles null copy callback`() =
        runTest {
            var scrolling = true
            val snapshots = mutableListOf<BookSelectionUiSnapshot>()
            val toolbar = BookReaderAutoCopyTextToolbar(
                scope = this,
                debounceDelayMsProvider = { BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL },
                isScrollingProvider = { scrolling },
                onStateChanged = { snapshots.add(it) }
            )
            val rect = Rect(5f, 5f, 80f, 35f)
            var copies = 0

            // Scroll in progress on showMenu suppresses auto-copy scheduling
            toolbar.showMenu(rect = rect, onCopyRequested = { copies++ })
            assertTrue(toolbar.isSelectionActive)
            assertTrue(toolbar.canCopySelection)
            testScheduler.advanceTimeBy(2_000L)
            testScheduler.runCurrent()
            assertEquals(0, copies)

            // Scroll starts after showMenu but before timer elapses: timer aborts without firing
            scrolling = false
            toolbar.showMenu(rect = rect, onCopyRequested = { copies++ })
            testScheduler.advanceTimeBy(400L)
            testScheduler.runCurrent()
            scrolling = true
            testScheduler.advanceTimeBy(600L)
            testScheduler.runCurrent()
            assertEquals(0, copies)

            // Once scrolling stops and showMenu repeats, auto-copy schedules and fires cleanly
            scrolling = false
            toolbar.showMenu(rect = rect, onCopyRequested = { copies++ })
            testScheduler.advanceTimeBy(900L)
            testScheduler.runCurrent()
            assertEquals(1, copies)

            // Null copy callback cancels pending auto-copy and exposes canCopy=false
            toolbar.showMenu(rect = rect, onCopyRequested = { copies++ })
            toolbar.showMenu(rect = rect, onCopyRequested = null)
            assertTrue(toolbar.isSelectionActive)
            assertFalse(toolbar.canCopySelection)
            assertEquals(BookSelectionUiSnapshot(isActive = true, canCopy = false), snapshots.last())
            assertFalse(toolbar.triggerPendingCopy())
            testScheduler.advanceTimeBy(2_000L)
            testScheduler.runCurrent()
            assertEquals(1, copies)
            toolbar.hide()
        }

    @Test
    fun `BookReaderAutoCopyTextToolbar manual triggerPendingCopy and cancelPendingAutoCopy behave cleanly`() = runTest {
        val toolbar = BookReaderAutoCopyTextToolbar(
            scope = this,
            debounceDelayMsProvider = { BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL },
            isScrollingProvider = { false }
        )
        val rect = Rect(0f, 0f, 90f, 30f)
        var manualCopies = 0

        toolbar.showMenu(rect = rect, onCopyRequested = { manualCopies++ })
        testScheduler.advanceTimeBy(300L)
        testScheduler.runCurrent()
        assertTrue(toolbar.triggerPendingCopy())
        assertEquals(1, manualCopies)
        assertFalse(toolbar.canCopySelection)
        assertFalse(toolbar.triggerPendingCopy())
        testScheduler.advanceTimeBy(2_000L)
        testScheduler.runCurrent()
        assertEquals(1, manualCopies)

        toolbar.hide()
        var canceledAutoCopies = 0
        toolbar.showMenu(rect = rect, onCopyRequested = { canceledAutoCopies++ })
        toolbar.cancelPendingAutoCopy()
        testScheduler.advanceTimeBy(2_000L)
        testScheduler.runCurrent()
        assertEquals(0, canceledAutoCopies)
        assertTrue(toolbar.canCopySelection)
        assertTrue(toolbar.triggerPendingCopy())
        assertEquals(1, canceledAutoCopies)
        toolbar.hide()
    }

    @Test
    fun `BookReaderAutoCopyTextToolbar consumePendingAutoCopy prevents duplicate Ctrl+C copy and re-arms`() = runTest {
        val snapshots = mutableListOf<BookSelectionUiSnapshot>()
        val toolbar = BookReaderAutoCopyTextToolbar(
            scope = this,
            debounceDelayMsProvider = { BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL },
            isScrollingProvider = { false },
            onStateChanged = { snapshots.add(it) }
        )
        val delegate = FakeClipboardManager()
        val copied = mutableListOf<String>()
        val clipboardManager = BookReaderSelectionClipboardManager(
            delegate = delegate,
            onCopySelectedText = { text ->
                toolbar.consumePendingAutoCopy()
                copied.add(text)
            }
        )
        val rect = Rect(0f, 0f, 100f, 36f)

        toolbar.showMenu(
            rect = rect,
            onCopyRequested = { clipboardManager.setText(AnnotatedString("auto-copy")) }
        )
        testScheduler.advanceTimeBy(400L)
        testScheduler.runCurrent()

        // Simulate hardware Ctrl+C calling ClipboardManager.setText directly while timer is armed
        clipboardManager.setText(AnnotatedString("ctrl-c text"))
        assertEquals(listOf("ctrl-c text"), copied)
        assertTrue(delegate.setTextCalls.isEmpty())
        assertTrue(toolbar.isSelectionActive)
        assertFalse(toolbar.canCopySelection)
        assertEquals(BookSelectionUiSnapshot(isActive = true, canCopy = false), snapshots.last())
        assertFalse(toolbar.triggerPendingCopy())

        val snapshotCountAfterConsume = snapshots.size
        toolbar.consumePendingAutoCopy()
        assertEquals(snapshotCountAfterConsume, snapshots.size)

        testScheduler.advanceTimeBy(2_000L)
        testScheduler.runCurrent()
        assertEquals(listOf("ctrl-c text"), copied)

        // Hide and re-select re-arms debounced auto-copy cleanly
        toolbar.hide()
        toolbar.showMenu(
            rect = rect,
            onCopyRequested = { clipboardManager.setText(AnnotatedString("second selection")) }
        )
        testScheduler.advanceTimeBy(900L)
        testScheduler.runCurrent()
        assertEquals(listOf("ctrl-c text", "second selection"), copied)
        toolbar.hide()
    }

    @Test
    fun `BookReaderAutoCopyTextToolbar hide is idempotent when already hidden`() = runTest {
        val snapshots = mutableListOf<BookSelectionUiSnapshot>()
        val toolbar = BookReaderAutoCopyTextToolbar(
            scope = this,
            debounceDelayMsProvider = { BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL },
            isScrollingProvider = { false },
            onStateChanged = { snapshots.add(it) }
        )

        // Calling hide() while already Hidden emits nothing
        toolbar.hide()
        assertTrue(snapshots.isEmpty())
        assertEquals(TextToolbarStatus.Hidden, toolbar.status)
        assertFalse(toolbar.isSelectionActive)
        assertFalse(toolbar.canCopySelection)

        var copies = 0
        toolbar.showMenu(
            rect = Rect(0f, 0f, 100f, 32f),
            onCopyRequested = { copies++ }
        )
        assertEquals(1, snapshots.size)

        toolbar.hide()
        assertEquals(2, snapshots.size)
        assertEquals(BookSelectionUiSnapshot(isActive = false, canCopy = false), snapshots.last())
        assertFalse(toolbar.isSelectionActive)
        assertFalse(toolbar.canCopySelection)
        assertEquals(TextToolbarStatus.Hidden, toolbar.status)

        // Second and third hide() while already Hidden must be idempotent no-ops
        toolbar.hide()
        toolbar.hide()
        assertEquals(2, snapshots.size)
        testScheduler.advanceTimeBy(2_000L)
        testScheduler.runCurrent()
        assertEquals(0, copies)
    }

    @Test
    fun `handleBookReaderDismissRequest paired with toolbar hide prevents dismiss lockout without focus callback`() =
        runTest {
            val snapshots = mutableListOf<BookSelectionUiSnapshot>()
            val toolbar = BookReaderAutoCopyTextToolbar(
                scope = this,
                debounceDelayMsProvider = { BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL },
                isScrollingProvider = { false },
                onStateChanged = { snapshots.add(it) }
            )
            var copies = 0
            var clearCount = 0
            var dismissCount = 0
            val clearSelectionWithoutFocusCallback = {
                clearCount++
                toolbar.hide()
            }
            val onDismiss = {
                dismissCount++
                Unit
            }

            // Active selection: first Esc/Back clears selection even if focus onRelease() never fires
            toolbar.showMenu(
                rect = Rect(0f, 0f, 120f, 36f),
                onCopyRequested = { copies++ }
            )
            assertTrue(toolbar.isSelectionActive)
            handleBookReaderDismissRequest(
                isSelectionActive = toolbar.isSelectionActive,
                onClearSelection = clearSelectionWithoutFocusCallback,
                onDismiss = onDismiss
            )
            assertEquals(1, clearCount)
            assertEquals(0, dismissCount)
            assertFalse(toolbar.isSelectionActive)
            assertFalse(toolbar.canCopySelection)
            assertEquals(TextToolbarStatus.Hidden, toolbar.status)
            assertEquals(BookSelectionUiSnapshot(isActive = false, canCopy = false), snapshots.last())

            testScheduler.advanceTimeBy(2_000L)
            testScheduler.runCurrent()
            assertEquals(0, copies)

            // If Compose focus onRelease() later calls hide(), it is an idempotent no-op
            val countAfterClear = snapshots.size
            toolbar.hide()
            assertEquals(countAfterClear, snapshots.size)

            // Second Esc/Back dismisses immediately with zero lockout
            handleBookReaderDismissRequest(
                isSelectionActive = toolbar.isSelectionActive,
                onClearSelection = clearSelectionWithoutFocusCallback,
                onDismiss = onDismiss
            )
            assertEquals(1, clearCount)
            assertEquals(1, dismissCount)
        }

    @Test
    fun `BookReaderSelectionClipboardManager routes non-empty selections once and delegates reads`() {
        val delegate = FakeClipboardManager(
            storedText = AnnotatedString("existing"),
            storedHasText = true
        )
        val copied = mutableListOf<String>()
        val manager = BookReaderSelectionClipboardManager(
            delegate = delegate,
            onCopySelectedText = { copied.add(it) }
        )

        manager.setText(AnnotatedString(""))
        assertTrue(copied.isEmpty())
        assertTrue(delegate.setTextCalls.isEmpty())

        manager.setText(AnnotatedString("selected lines"))
        assertEquals(listOf("selected lines"), copied)
        assertTrue(delegate.setTextCalls.isEmpty())

        assertEquals(AnnotatedString("existing"), manager.getText())
        assertTrue(manager.hasText())
        assertEquals(1, delegate.getTextCalls)
        assertEquals(1, delegate.hasTextCalls)
        assertNull(manager.getClip())
        manager.setClip(null)
    }

    @Test
    fun `readerCopySelection and readerSelectionCopied are localized across EN ZH-CN and ZH-TW`() {
        assertEquals("Copy", AppStringsEn.overlays.readerCopySelection)
        assertEquals("✓ Copied text", AppStringsEn.overlays.readerSelectionCopied)

        assertEquals("复制选中", AppStringsZhCn.overlays.readerCopySelection)
        assertEquals("✓ 已复制选中", AppStringsZhCn.overlays.readerSelectionCopied)

        assertEquals("複製選取", AppStringsZhTw.overlays.readerCopySelection)
        assertEquals("✓ 已複製選取", AppStringsZhTw.overlays.readerSelectionCopied)
    }

    @Test
    fun `resolveBookSpanStyle honors span isItalic in normal blocks and forces italic in process blocks`() {
        val palette = resolveBookReaderPalette(DeckVisualTheme.EINK_MONOCHROME, kaleidoAccent = false)
        val normalConfig = BookSpanRenderConfig(
            monoFont = FontFamily.Monospace,
            baseColor = palette.ink,
            baseWeight = FontWeight.Normal,
            boldWeight = FontWeight.SemiBold,
            fontStyle = FontStyle.Normal,
            isProcess = false
        )
        val italicNormalStyle = resolveBookSpanStyle(
            span = BookTextSpan("caveat", BookTextStyle.PLAIN, isItalic = true),
            palette = palette,
            config = normalConfig
        )
        assertEquals(FontStyle.Italic, italicNormalStyle.fontStyle)
        assertEquals(palette.ink, italicNormalStyle.color)

        val uprightNormalStyle = resolveBookSpanStyle(
            span = BookTextSpan("plain", BookTextStyle.PLAIN, isItalic = false),
            palette = palette,
            config = normalConfig
        )
        assertEquals(FontStyle.Normal, uprightNormalStyle.fontStyle)

        val processConfig = normalConfig.copy(fontStyle = FontStyle.Italic, isProcess = true)
        val processStyle = resolveBookSpanStyle(
            span = BookTextSpan("proc", BookTextStyle.PLAIN, isItalic = false),
            palette = palette,
            config = processConfig
        )
        assertEquals(FontStyle.Italic, processStyle.fontStyle)
        assertEquals(palette.processInk, processStyle.color)
    }

    @Test
    fun `per-turn viewport items isolate turns collapse mid-turn progress and honor prompt and key localization`() {
        val turn = BookTurn(
            turnNumber = 2,
            promptBlocks = listOf(
                BookBlock.Paragraph(
                    anchorLineIndex = 10,
                    spans = listOf(BookTextSpan("> Summarize the fix", BookTextStyle.PLAIN)),
                    role = BookParagraphRole.USER_PROMPT
                )
            ),
            progressSegments = listOf(
                listOf(BookBlock.Paragraph(12, listOf(BookTextSpan("Running check...", BookTextStyle.PLAIN)))),
                listOf(BookBlock.Paragraph(14, listOf(BookTextSpan("CI passed.", BookTextStyle.PLAIN))))
            ),
            bodyBlocks = listOf(
                BookBlock.Heading(16, 3, listOf(BookTextSpan("Final Summary", BookTextStyle.BOLD))),
                BookBlock.Paragraph(17, listOf(BookTextSpan("All done cleanly.", BookTextStyle.PLAIN)))
            ),
            rawBlocks = listOf(
                BookBlock.Paragraph(
                    10,
                    listOf(BookTextSpan("> Summarize the fix", BookTextStyle.PLAIN)),
                    role = BookParagraphRole.USER_PROMPT
                ),
                BookBlock.Paragraph(
                    11,
                    listOf(BookTextSpan("Thought for 2s", BookTextStyle.MUTED)),
                    isProcessOnly = true
                ),
                BookBlock.Paragraph(12, listOf(BookTextSpan("Running check...", BookTextStyle.PLAIN))),
                BookBlock.Paragraph(16, listOf(BookTextSpan("All done cleanly.", BookTextStyle.PLAIN)))
            )
        )

        val collapsedItems = buildTurnViewportItems(
            BookTurnViewportBuildSpec(
                turn = turn,
                turnPosition = 1,
                totalTurns = 3,
                hideProcess = true,
                progressExpanded = false
            )
        )
        assertTrue(collapsedItems[0] is BookViewportItem.PromptHeader)
        assertEquals("Summarize the fix", (collapsedItems[0] as BookViewportItem.PromptHeader).promptText)
        val toggleItem = collapsedItems[1] as BookViewportItem.ProgressToggle
        assertEquals(2, toggleItem.segmentCount)
        assertFalse(toggleItem.expanded)
        val collapsedTexts = collapsedItems.filterIsInstance<BookViewportItem.BlockItem>().map {
            it.block.toPlainCopyText()
        }
        assertEquals(listOf("### Final Summary", "All done cleanly."), collapsedTexts)

        val expandedItems = buildTurnViewportItems(
            BookTurnViewportBuildSpec(
                turn = turn,
                turnPosition = 1,
                totalTurns = 3,
                hideProcess = true,
                progressExpanded = true
            )
        )
        val expandedBlockItems = expandedItems.filterIsInstance<BookViewportItem.BlockItem>()
        assertTrue(expandedBlockItems.any { it.isProgressSegment && it.block.toPlainCopyText() == "Running check..." })
        assertTrue(expandedBlockItems.any { it.isProgressSegment && it.block.toPlainCopyText() == "CI passed." })
        assertTrue(
            expandedBlockItems.any { !it.isProgressSegment && it.block.toPlainCopyText() == "All done cleanly." }
        )

        val rawItems = buildTurnViewportItems(
            BookTurnViewportBuildSpec(
                turn = turn,
                turnPosition = 1,
                totalTurns = 3,
                hideProcess = false,
                progressExpanded = false
            )
        ).filterIsInstance<BookViewportItem.BlockItem>()
        assertEquals(4, rawItems.size)
        assertTrue(rawItems.any { it.block.toPlainCopyText() == "Thought for 2s" })

        val pendingTurn = BookTurn(
            turnNumber = 3,
            promptBlocks = turn.promptBlocks,
            progressSegments = emptyList(),
            bodyBlocks = emptyList(),
            rawBlocks = listOf(BookBlock.Paragraph(20, listOf(BookTextSpan("Thinking...", BookTextStyle.MUTED)), true))
        )
        val pendingItems = buildTurnViewportItems(
            BookTurnViewportBuildSpec(
                turn = pendingTurn,
                turnPosition = 2,
                totalTurns = 3,
                hideProcess = true,
                progressExpanded = false
            )
        )
        assertTrue(pendingItems.any { it is BookViewportItem.TurnNoBodyNotice && it.hasRawProcess })

        assertEquals(
            "body",
            stripUserPromptDisplayPrefix(listOf(BookTextSpan("> body", BookTextStyle.PLAIN)))
                .joinToString("") { it.text }
        )
        assertEquals(BookReaderKeyAction.PREV_TURN, resolveBookReaderKeyAction(Key.LeftBracket))
        assertEquals(BookReaderKeyAction.NEXT_TURN, resolveBookReaderKeyAction(Key.RightBracket))
        assertEquals("展開過程回覆 (", AppStringsZhTw.overlays.readerExpandProgressPrefix)
        assertEquals("展开过程回复 (", AppStringsZhCn.overlays.readerExpandProgressPrefix)
        assertEquals("Show progress updates (", AppStringsEn.overlays.readerExpandProgressPrefix)
        assertEquals("複製本則", AppStringsZhTw.overlays.readerCopyTurn)
        assertEquals("复制本条", AppStringsZhCn.overlays.readerCopyTurn)
        assertEquals("Copy reply", AppStringsEn.overlays.readerCopyTurn)
    }

    @Test
    fun `natural recency turn chip labels avoid ordinal turn wording across locales`() {
        assertEquals("更早", resolveBookTurnChipLabel(0, 3, AppStringsZhTw.overlays, compact = false))
        assertEquals("上一則", resolveBookTurnChipLabel(1, 3, AppStringsZhTw.overlays, compact = false))
        assertEquals("最新", resolveBookTurnChipLabel(2, 3, AppStringsZhTw.overlays, compact = false))

        assertEquals("上一則", resolveBookTurnChipLabel(0, 2, AppStringsZhTw.overlays, compact = false))
        assertEquals("最新", resolveBookTurnChipLabel(1, 2, AppStringsZhTw.overlays, compact = false))

        assertEquals("上一条", resolveBookTurnChipLabel(0, 2, AppStringsZhCn.overlays, compact = false))
        assertEquals("最新", resolveBookTurnChipLabel(1, 2, AppStringsZhCn.overlays, compact = false))

        assertEquals("Earlier", resolveBookTurnChipLabel(0, 3, AppStringsEn.overlays, compact = false))
        assertEquals("Prev", resolveBookTurnChipLabel(1, 3, AppStringsEn.overlays, compact = false))
        assertEquals("Latest", resolveBookTurnChipLabel(2, 3, AppStringsEn.overlays, compact = false))

        assertEquals("-2", resolveBookTurnChipLabel(0, 3, AppStringsZhTw.overlays, compact = true))
        assertEquals("-1", resolveBookTurnChipLabel(1, 3, AppStringsZhTw.overlays, compact = true))
        assertEquals("最新", resolveBookTurnChipLabel(2, 3, AppStringsZhTw.overlays, compact = true))
    }

    @Test
    fun `turn pager step helper clamps within available turn bounds`() {
        assertEquals(0, resolveBookTurnStepIndex(currentIndex = 0, delta = -1, turnCount = 3))
        assertEquals(1, resolveBookTurnStepIndex(currentIndex = 0, delta = 1, turnCount = 3))
        assertEquals(2, resolveBookTurnStepIndex(currentIndex = 1, delta = 1, turnCount = 3))
        assertEquals(2, resolveBookTurnStepIndex(currentIndex = 2, delta = 1, turnCount = 3))

        assertEquals(0, resolveBookTurnStepIndex(currentIndex = 1, delta = -1, turnCount = 2))
        assertEquals(1, resolveBookTurnStepIndex(currentIndex = 0, delta = 1, turnCount = 2))

        assertEquals(0, resolveBookTurnStepIndex(currentIndex = 0, delta = 1, turnCount = 1))
        assertEquals(0, resolveBookTurnStepIndex(currentIndex = 2, delta = -1, turnCount = 0))
    }

    @Test
    fun `floating page controls hide on non-scrollable turns and adapt opaque E-Ink vs translucent themes`() {
        assertFalse(shouldShowFloatingPageControls(canScrollBackward = false, canScrollForward = false))
        assertTrue(shouldShowFloatingPageControls(canScrollBackward = true, canScrollForward = false))
        assertTrue(shouldShowFloatingPageControls(canScrollBackward = false, canScrollForward = true))
        assertTrue(shouldShowFloatingPageControls(canScrollBackward = true, canScrollForward = true))

        val einkColors = resolveBookFloatingPagePillColors(
            resolveBookReaderPalette(DeckVisualTheme.EINK_MONOCHROME, kaleidoAccent = false)
        )
        assertStrictGray("E-Ink floating containerBg", einkColors.containerBg)
        assertStrictGray("E-Ink floating pressedBg", einkColors.pressedBg)
        assertStrictGray("E-Ink floating borderColor", einkColors.borderColor)
        assertStrictGray("E-Ink floating enabledIconColor", einkColors.enabledIconColor)

        val nonEinkThemes = listOf(
            DeckVisualTheme.NEON_LIQUID_GLASS,
            DeckVisualTheme.CLASSIC_CHARCOAL,
            DeckVisualTheme.PAPER_PARCHMENT
        )
        for (theme in nonEinkThemes) {
            val colors = resolveBookFloatingPagePillColors(resolveBookReaderPalette(theme, kaleidoAccent = false))
            assertTrue("$theme floating containerBg must be translucent", colors.containerBg.alpha in 0.4f..0.8f)
            assertTrue("$theme floating borderColor must be translucent", colors.borderColor.alpha in 0.3f..0.8f)
        }
    }

    @Test
    fun `readerPrevPage and readerNextPage avoid horizontal chevrons across EN ZH-CN and ZH-TW`() {
        val locales = listOf(AppStringsEn, AppStringsZhCn, AppStringsZhTw)
        for (strings in locales) {
            val prev = strings.overlays.readerPrevPage
            val next = strings.overlays.readerNextPage
            assertTrue("readerPrevPage must be non-blank", prev.isNotBlank())
            assertTrue("readerNextPage must be non-blank", next.isNotBlank())
            assertFalse("readerPrevPage '$prev' must not contain horizontal chevrons", '‹' in prev || '›' in prev)
            assertFalse("readerNextPage '$next' must not contain horizontal chevrons", '‹' in next || '›' in next)
        }
    }

    private class FakeClipboardManager(
        private val storedText: AnnotatedString? = null,
        private val storedHasText: Boolean = false
    ) : ClipboardManager {
        val setTextCalls = mutableListOf<AnnotatedString>()
        var getTextCalls = 0
        var hasTextCalls = 0

        override fun setText(annotatedString: AnnotatedString) {
            setTextCalls.add(annotatedString)
        }

        override fun getText(): AnnotatedString? {
            getTextCalls++
            return storedText
        }

        override fun hasText(): Boolean {
            hasTextCalls++
            return storedHasText
        }

        override fun getClip(): ClipEntry? = null

        override fun setClip(clipEntry: ClipEntry?) = Unit

        override val nativeClipboard: NativeClipboard
            get() = throw UnsupportedOperationException("Not used in JVM unit tests")
    }
}
