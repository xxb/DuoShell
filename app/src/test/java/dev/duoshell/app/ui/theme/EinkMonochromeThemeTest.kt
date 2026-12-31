/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import android.content.ContextWrapper
import androidx.compose.ui.graphics.Color
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ui.OledScreensaverState
import dev.duoshell.app.ui.components.CandidateBarThemeStyle
import dev.duoshell.app.ui.components.EINK_KEY_HOLD_DURATION_MS
import dev.duoshell.app.ui.components.EINK_PRESSED_OUTER_EXPANSION_DP
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.HeaderControlPillStyle
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.beginEinkHoldToken
import dev.duoshell.app.ui.components.finishEinkHoldToken
import dev.duoshell.app.ui.components.isEinkKeyFeedbackAllowed
import dev.duoshell.app.ui.components.isKeyPulseMotionAllowed
import dev.duoshell.app.ui.components.resolveBinaryEinkFlickDirection
import dev.duoshell.app.ui.components.resolveCandidateBarCardPalette
import dev.duoshell.app.ui.components.resolveCandidateCellVisuals
import dev.duoshell.app.ui.components.resolveCandidateEmptySlotColor
import dev.duoshell.app.ui.components.resolveCellPressedState
import dev.duoshell.app.ui.components.resolveCloudBubbleChromePalette
import dev.duoshell.app.ui.components.resolveCloudChipPalette
import dev.duoshell.app.ui.components.resolveControlPillPalette
import dev.duoshell.app.ui.components.resolveInterKeyGapDp
import dev.duoshell.app.ui.components.resolveKeycapColors
import dev.duoshell.app.ui.components.resolveKeycapFlickVisualState
import dev.duoshell.app.ui.components.resolveSyllableChipPalette
import dev.duoshell.app.ui.components.resolveT9SymbolPanelPalette
import dev.duoshell.app.ui.components.resolveToggleLangSplitDownHintSegments
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EinkMonochromeThemeTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun loadDefaultDeck(): DeckLayoutConfig {
        val projectRoot = sequenceOf(File("."), File(".."))
            .map { it.canonicalFile }
            .first { File(it, "shared/src/commonMain/assets/layouts/default_deck.json").exists() }
        val raw = File(projectRoot, "shared/src/commonMain/assets/layouts/default_deck.json").readText(Charsets.UTF_8)
        return json.decodeFromString(raw)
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
        if (c == Color.Transparent) return
        assertEquals("$label must be opaque", 1f, c.alpha, 1e-4f)
        assertTrue("$label R (${c.red}) != G (${c.green})", abs(c.red - c.green) < 1e-4f)
        assertTrue("$label G (${c.green}) != B (${c.blue})", abs(c.green - c.blue) < 1e-4f)
    }

    private fun assertContrast(label: String, fg: Color, bg: Color, minRatio: Double) {
        assertStrictGray("$label fg", fg)
        assertStrictGray("$label bg", bg)
        val ratio = contrastRatio(fg, bg)
        assertTrue("$label contrast ($ratio) must be >= $minRatio", ratio >= minRatio)
    }

    @Test
    fun `EINK_MONOCHROME keycaps use strict opaque grayscale and AAA contrast`() {
        val deck = loadDefaultDeck()
        val allKeys = deck.leftAux.flatten() +
            deck.rightAux.flatten() +
            deck.leftBase.flatten() +
            deck.rightBase.flatten() +
            deck.mergedBase.flatten() +
            DeckLayoutConfig.buildOneHandedChineseT9Grid().flatten() +
            DeckLayoutConfig.buildOneHandedT9NumberGrid().flatten()

        for (spec in allKeys) {
            val idle = resolveKeycapColors(
                spec = spec,
                isPressed = false,
                modifiers = ModifierIndicatorState(),
                visualTheme = DeckVisualTheme.EINK_MONOCHROME
            )
            assertFalse(idle.isLiquidGlass)
            assertFalse(idle.isSelected)
            assertEquals(0f, idle.glowAlpha, 0f)
            assertEquals(Color.Transparent, idle.glowColor)
            assertStrictGray("idle border (${spec.label})", idle.border)
            val minMainRatio = if (spec.style == "char") 15.0 else 7.0
            assertContrast("idle main (${spec.label})", idle.mainText, idle.fill, minMainRatio)
            assertContrast("idle sub (${spec.label})", idle.subText, idle.fill, 7.0)

            val pressed = resolveKeycapColors(
                spec = spec,
                isPressed = true,
                modifiers = ModifierIndicatorState(),
                visualTheme = DeckVisualTheme.EINK_MONOCHROME
            )
            assertFalse(pressed.isLiquidGlass)
            assertEquals(0f, pressed.glowAlpha, 0f)
            assertNotEquals("Pressed fill must invert from idle (${spec.label})", idle.fill, pressed.fill)
            assertContrast("pressed main (${spec.label})", pressed.mainText, pressed.fill, 7.0)
            assertContrast("pressed sub (${spec.label})", pressed.subText, pressed.fill, 7.0)
        }

        val shiftLocked = resolveKeycapColors(
            KeySpec(label = "Shift", action = "MOD_SHIFT", style = "modifier"),
            isPressed = false,
            modifiers = ModifierIndicatorState(shiftActive = true, shiftLocked = true),
            visualTheme = DeckVisualTheme.EINK_MONOCHROME
        )
        assertTrue(shiftLocked.isSelected)
        assertTrue(shiftLocked.showLockBar)
        assertEquals(EinkMonochromeColors.PureBlack, shiftLocked.fill)
        assertContrast("locked shift", shiftLocked.mainText, shiftLocked.fill, 15.0)

        // Pressing an active black key must invert fully to pure white + pure black ink (21:1)
        val shiftLockedPressed = resolveKeycapColors(
            KeySpec(label = "Shift", action = "MOD_SHIFT", style = "modifier"),
            isPressed = true,
            modifiers = ModifierIndicatorState(shiftActive = true, shiftLocked = true),
            visualTheme = DeckVisualTheme.EINK_MONOCHROME
        )
        assertEquals(EinkMonochromeColors.PureWhite, shiftLockedPressed.fill)
        assertEquals(EinkMonochromeColors.PureBlack, shiftLockedPressed.mainText)
        assertContrast("pressed active shift", shiftLockedPressed.mainText, shiftLockedPressed.fill, 15.0)

        // Pressed normal keys use solid 100% pure black for crisp A2/DU E-Ink inversion
        assertEquals(EinkMonochromeColors.PureBlack, EinkMonochromeColors.KeyPressed)
        assertEquals(EinkMonochromeColors.PureBlack, EinkMonochromeColors.PressedBorder)
        assertTrue(
            "Expanded E-Ink stamp must stay inside half inter-key gap so adjacent keys never overlap",
            EINK_PRESSED_OUTER_EXPANSION_DP < resolveInterKeyGapDp(DeckVisualTheme.EINK_MONOCHROME) * 0.5f
        )
    }

    @Test
    fun `EINK_MONOCHROME candidate bar, cloud bubble, symbol panel, and tokens satisfy strict gray and contrast`() {
        val style = CandidateBarThemeStyle(
            visualTheme = DeckVisualTheme.EINK_MONOCHROME,
            intensity = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
        )
        assertTrue(style.isEink)

        val card = resolveCandidateBarCardPalette(style, isDragging = false)
        assertEquals(0f, card.shadowElevation.value, 0f)
        assertContrast("candidate preEdit", card.preEditColor, card.classicFill, 7.0)
        assertContrast("candidate pageLabel", card.pageLabelColor, card.classicFill, 7.0)

        val highlightedPill = resolveControlPillPalette(style, HeaderControlPillStyle(highlighted = true))
        val subtlePill = resolveControlPillPalette(style, HeaderControlPillStyle(subtleHighlight = true))
        val enabledPill = resolveControlPillPalette(style, HeaderControlPillStyle(enabled = true))
        val disabledPill = resolveControlPillPalette(style, HeaderControlPillStyle(enabled = false))
        assertEquals(EinkMonochromeColors.KeyEnter, subtlePill.classicFill)
        assertEquals(EinkMonochromeColors.PureBlack, subtlePill.classicBorder)
        assertEquals(EinkMonochromeColors.PureBlack, subtlePill.textColor)
        assertContrast("highlighted pill", highlightedPill.textColor, highlightedPill.classicFill, 7.0)
        assertContrast("subtle pill", subtlePill.textColor, subtlePill.classicFill, 15.0)
        assertContrast("enabled pill", enabledPill.textColor, enabledPill.classicFill, 7.0)
        assertContrast("disabled pill", disabledPill.textColor, disabledPill.classicFill, 7.0)

        val primaryCell = resolveCandidateCellVisuals(2, isPrimary = true, themeStyle = style)
        val secondaryCell = resolveCandidateCellVisuals(4, isPrimary = false, themeStyle = style)
        assertContrast("primary candidate", primaryCell.wordColor, primaryCell.classicFill, 15.0)
        assertContrast("secondary candidate", secondaryCell.wordColor, secondaryCell.classicFill, 15.0)
        assertStrictGray("empty slot", resolveCandidateEmptySlotColor(DeckVisualTheme.EINK_MONOCHROME))

        val lockedSyl = resolveSyllableChipPalette(isSelected = true, themeStyle = style)
        val nextSyl = resolveSyllableChipPalette(isSelected = false, themeStyle = style)
        assertContrast("locked syllable", lockedSyl.textColor, lockedSyl.classicFill, 15.0)
        assertContrast("next syllable", nextSyl.textColor, nextSyl.classicFill, 15.0)

        val chrome = resolveCloudBubbleChromePalette(style)
        assertFalse(chrome.hasNeonAura)
        assertEquals(Color.Transparent, chrome.shadowColor)
        assertContrast("cloud header", chrome.headerTextColor, chrome.bodyGradientTop, 15.0)
        assertContrast("cloud preview", chrome.keycapPreviewText, chrome.keycapPreviewBg, 7.0)

        val primaryChip = resolveCloudChipPalette(isPrimary = true, visualTheme = DeckVisualTheme.EINK_MONOCHROME)
        val secondaryChip = resolveCloudChipPalette(isPrimary = false, visualTheme = DeckVisualTheme.EINK_MONOCHROME)
        assertContrast("cloud primary chip", primaryChip.textColor, primaryChip.backgroundColor, 15.0)
        assertContrast("cloud secondary chip", secondaryChip.textColor, secondaryChip.backgroundColor, 7.0)

        val sym = resolveT9SymbolPanelPalette(DeckVisualTheme.EINK_MONOCHROME)
        assertContrast("t9 symbol idle", sym.symbolIdleText, sym.symbolIdleFill, 15.0)
        assertContrast("t9 symbol pressed", sym.symbolPressedText, sym.symbolPressedFill, 7.0)
        assertContrast("t9 category active", sym.categoryActiveText, sym.categoryActiveFill, 15.0)
        assertContrast("t9 category idle", sym.categoryIdleText, sym.categoryIdleFill, 7.0)

        val tokens = themeSurfaceTokens(DeckVisualTheme.EINK_MONOCHROME)
        assertContrast("tokens primary", tokens.textPrimary, tokens.voidBg, 15.0)
        assertContrast("tokens secondary", tokens.textSecondary, tokens.panelBg, 7.0)
        assertContrast("tokens muted", tokens.textMuted, tokens.cardBg, 7.0)
        assertContrast("m3 surface", EinkMonochromeColorScheme.onSurface, EinkMonochromeColorScheme.surface, 15.0)
    }

    @Test
    fun `EINK_MONOCHROME suppresses automatic OLED idle dimming and pixel orbit`() {
        var nowMs = 1_000L
        val einkSettings = AppSettings.freshDefaults().copy(
            visualTheme = DeckVisualTheme.EINK_MONOCHROME,
            pixelOrbitEnabled = true,
            deckAutoDimSeconds = 30,
            oledScreensaverSeconds = 60
        )
        val state = OledScreensaverState(
            clockMs = { nowMs },
            initialSettings = einkSettings
        )
        nowMs += 600_000L
        state.tickIdleCheck()
        state.advancePixelOrbitStep()
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)
        assertEquals(0f to 0f, state.orbitOffsetPx)
    }

    @Test
    fun `EINK_MONOCHROME keeps pulse motion off while providing binary 260ms hold and threshold flick preview`() {
        val fakeCtx = object : ContextWrapper(null) {
            override fun getSystemService(name: String): Any? = null
        }
        assertFalse(isKeyPulseMotionAllowed(fakeCtx, motionSuppressed = true))
        assertEquals(260L, EINK_KEY_HOLD_DURATION_MS)
        assertTrue(isEinkKeyFeedbackAllowed(isEinkTheme = true, isUiStarted = true, occluded = false))
        assertFalse(isEinkKeyFeedbackAllowed(isEinkTheme = false, isUiStarted = true, occluded = false))
        assertFalse(isEinkKeyFeedbackAllowed(isEinkTheme = true, isUiStarted = false, occluded = false))
        assertFalse(isEinkKeyFeedbackAllowed(isEinkTheme = true, isUiStarted = true, occluded = true))

        val holdTokens = mutableMapOf<Int, Int>()
        val lockedFlicks = mutableMapOf<Int, FlickDirection>()
        val token1 = beginEinkHoldToken(holdTokens, cellId = 7, nextToken = 1)
        lockedFlicks[7] = FlickDirection.UP
        assertTrue(
            resolveCellPressedState(
                cellId = 7,
                pressedCellIds = emptyList(),
                gamepadPressedCellIds = emptyList(),
                einkHoldTokens = holdTokens,
                einkFeedbackAllowed = true
            )
        )
        assertFalse(
            resolveCellPressedState(
                cellId = 7,
                pressedCellIds = emptyList(),
                gamepadPressedCellIds = emptyList(),
                einkHoldTokens = holdTokens,
                einkFeedbackAllowed = false
            )
        )
        // Rapid second tap overwrites token; stale first-tap expiry must not cancel the newer hold or flick
        val token2 = beginEinkHoldToken(holdTokens, cellId = 7, nextToken = 2)
        assertFalse(finishEinkHoldToken(holdTokens, cellId = 7, expectedToken = token1, lockedFlicks = lockedFlicks))
        assertTrue(holdTokens.containsKey(7))
        assertEquals(FlickDirection.UP, lockedFlicks[7])
        assertTrue(finishEinkHoldToken(holdTokens, cellId = 7, expectedToken = token2, lockedFlicks = lockedFlicks))
        assertFalse(holdTokens.containsKey(7))
        assertFalse(lockedFlicks.containsKey(7))

        // Binary flick preview ignores sub-threshold drag and snaps cleanly at lock/threshold
        assertEquals(null, resolveBinaryEinkFlickDirection(lockedDirection = null, visualProgress = 0.65f))
        assertEquals(
            FlickDirection.UP,
            resolveBinaryEinkFlickDirection(lockedDirection = FlickDirection.UP, visualProgress = 1f)
        )
        assertEquals(
            FlickDirection.DOWN,
            resolveBinaryEinkFlickDirection(lockedDirection = null, visualProgress = -0.995f)
        )
        val idleFlick = resolveKeycapFlickVisualState(
            pulseMotionAllowed = false,
            animatedFlickProgress = 0.45f,
            einkFeedbackAllowed = true,
            einkLockedFlick = null
        )
        assertEquals(0f, idleFlick.flickProgress, 0f)
        assertFalse(idleFlick.isBinaryEink)
        val lockedUpFlick = resolveKeycapFlickVisualState(
            pulseMotionAllowed = false,
            animatedFlickProgress = 0f,
            einkFeedbackAllowed = true,
            einkLockedFlick = FlickDirection.UP
        )
        assertEquals(1f, lockedUpFlick.flickProgress, 0f)
        assertTrue(lockedUpFlick.isBinaryEink)
    }

    @Test
    fun `EINK_MONOCHROME TOGGLE_LANG split down-hint keeps strict grayscale on idle and selected states`() {
        val langSpec = KeySpec(label = "中/英", subLabel = "全/雙", swipeDownLabel = "简/繁", action = "TOGGLE_LANG")
        val enIdle = resolveKeycapColors(
            langSpec,
            isPressed = false,
            modifiers = ModifierIndicatorState(isChineseMode = false),
            visualTheme = DeckVisualTheme.EINK_MONOCHROME
        )
        val idleSimpSegs = resolveToggleLangSplitDownHintSegments(
            downHint = "简/繁",
            isTraditionalChinese = false,
            visualTheme = DeckVisualTheme.EINK_MONOCHROME,
            isPressed = false,
            colors = enIdle
        )!!
        assertEquals(listOf("简", "/", "繁"), idleSimpSegs.map { it.text })
        assertTrue(idleSimpSegs[0].isBold)
        assertFalse(idleSimpSegs[1].isBold)
        assertFalse(idleSimpSegs[2].isBold)
        assertEquals(enIdle.mainText, idleSimpSegs[0].color)
        assertEquals(EinkMonochromeColors.DisabledBorder, idleSimpSegs[1].color)
        assertEquals(EinkMonochromeColors.DisabledBorder, idleSimpSegs[2].color)
        idleSimpSegs.forEach { assertStrictGray("eink idle split ${it.text}", it.color) }

        val cnSelected = resolveKeycapColors(
            langSpec,
            isPressed = false,
            modifiers = ModifierIndicatorState(isChineseMode = true, isTraditionalChinese = true),
            visualTheme = DeckVisualTheme.EINK_MONOCHROME
        )
        val selTradSegs = resolveToggleLangSplitDownHintSegments(
            downHint = "簡/繁",
            isTraditionalChinese = true,
            visualTheme = DeckVisualTheme.EINK_MONOCHROME,
            isPressed = false,
            colors = cnSelected
        )!!
        assertFalse(selTradSegs[0].isBold)
        assertTrue(selTradSegs[2].isBold)
        assertEquals(EinkMonochromeColors.PureWhite, selTradSegs[2].color)
        assertNotEquals(selTradSegs[2].color, selTradSegs[0].color)
        selTradSegs.forEach { assertStrictGray("eink selected split ${it.text}", it.color) }
    }
}
