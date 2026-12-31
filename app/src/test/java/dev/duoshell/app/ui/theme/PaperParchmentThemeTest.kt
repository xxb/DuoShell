/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import androidx.compose.ui.graphics.Color
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.components.CandidateBarThemeStyle
import dev.duoshell.app.ui.components.HeaderControlPillStyle
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.resolveCandidateBarCardPalette
import dev.duoshell.app.ui.components.resolveCandidateCellVisuals
import dev.duoshell.app.ui.components.resolveCandidateEmptySlotColor
import dev.duoshell.app.ui.components.resolveCloudBubbleChromePalette
import dev.duoshell.app.ui.components.resolveCloudChipPalette
import dev.duoshell.app.ui.components.resolveControlPillPalette
import dev.duoshell.app.ui.components.resolveKeycapColors
import dev.duoshell.app.ui.components.resolveSyllableChipPalette
import dev.duoshell.app.ui.components.resolveT9SymbolPanelPalette
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperParchmentThemeTest {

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

    private fun assertWcagAa(label: String, fg: Color, bg: Color) {
        val opaqueBg = if (bg.alpha < 1f) compositeOver(bg, ParchmentColors.PanelBg) else bg
        val opaqueFg = if (fg.alpha < 1f) compositeOver(fg, opaqueBg) else fg
        val ratio = contrastRatio(opaqueFg, opaqueBg)
        assertTrue("$label contrast ($ratio) must meet WCAG AA >= 4.5:1", ratio >= 4.5)
    }

    @Test
    fun `PAPER_PARCHMENT all deck keycaps idle and pressed meet WCAG AA contrast with zero neon glow`() {
        val deck = loadDefaultDeck()
        val allKeys = deck.leftAux.flatten() +
            deck.rightAux.flatten() +
            deck.leftBase.flatten() +
            deck.rightBase.flatten() +
            deck.mergedBase.flatten()

        for (spec in allKeys) {
            val idle = resolveKeycapColors(
                spec = spec,
                isPressed = false,
                modifiers = ModifierIndicatorState(),
                visualTheme = DeckVisualTheme.PAPER_PARCHMENT
            )
            assertFalse("Idle key ${spec.label} must not use liquid glass", idle.isLiquidGlass)
            assertFalse("Idle key ${spec.label} must not appear selected", idle.isSelected)
            assertFalse("Idle key ${spec.label} must not show lock bar", idle.showLockBar)
            assertEquals("Idle key ${spec.label} must have zero glow", 0f, idle.glowAlpha, 0f)
            assertEquals(Color.Transparent, idle.glowColor)
            assertTrue(
                "Idle key ${spec.label} fill must be light warm paper",
                relativeLuminance(idle.fill) > 0.50
            )
            assertWcagAa("Parchment idle mainText (${spec.label})", idle.mainText, idle.fill)
            assertWcagAa("Parchment idle subText (${spec.label})", idle.subText, idle.fill)

            val pressed = resolveKeycapColors(
                spec = spec,
                isPressed = true,
                modifiers = ModifierIndicatorState(),
                visualTheme = DeckVisualTheme.PAPER_PARCHMENT
            )
            assertFalse("Pressed key ${spec.label} must not use liquid glass", pressed.isLiquidGlass)
            assertEquals("Pressed key ${spec.label} must have zero neon glow", 0f, pressed.glowAlpha, 0f)
            assertNotEquals("Pressed fill must differ from idle (${spec.label})", idle.fill, pressed.fill)
            assertNotEquals("Pressed border must differ from idle (${spec.label})", idle.border, pressed.border)
            assertWcagAa("Parchment pressed mainText (${spec.label})", pressed.mainText, pressed.fill)
            assertWcagAa("Parchment pressed subText (${spec.label})", pressed.subText, pressed.fill)
        }
    }

    @Test
    fun `PAPER_PARCHMENT keycap roles distinguish alpha utility enter active modifiers and IME toggle`() {
        val alphaKey = KeySpec(label = "Q", subLabel = "1", action = "CHAR:q")
        val fnKey = KeySpec(label = "ESC", subLabel = "~", action = "SPECIAL:ESCAPE", style = "function")
        val enterKey = KeySpec(label = "⏎", action = "ENTER", style = "enter")
        val ctrlKey = KeySpec(label = "Ctrl", subLabel = "⌃", action = "MOD_CTRL", style = "modifier")
        val shiftKey = KeySpec(label = "Shift", subLabel = "⇧", action = "MOD_SHIFT", style = "modifier")
        val altKey = KeySpec(label = "Alt", subLabel = "⌥", action = "MOD_ALT", style = "modifier")
        val langKey = KeySpec(label = "中/英", subLabel = "全/雙", action = "TOGGLE_LANG", style = "function")

        val alphaIdle = resolveKeycapColors(alphaKey, false, ModifierIndicatorState(), DeckVisualTheme.PAPER_PARCHMENT)
        val fnIdle = resolveKeycapColors(fnKey, false, ModifierIndicatorState(), DeckVisualTheme.PAPER_PARCHMENT)
        val enterIdle = resolveKeycapColors(enterKey, false, ModifierIndicatorState(), DeckVisualTheme.PAPER_PARCHMENT)

        assertNotEquals("Alpha and utility keys must use distinct paper tones", alphaIdle.fill, fnIdle.fill)
        assertNotEquals("Enter key must have distinct sage paper tint", fnIdle.fill, enterIdle.fill)
        assertEquals(ParchmentColors.KeyBase, alphaIdle.fill)
        assertEquals(ParchmentColors.KeyFn, fnIdle.fill)
        assertEquals(ParchmentColors.KeyEnter, enterIdle.fill)

        val ctrlOneShot = resolveKeycapColors(
            ctrlKey,
            isPressed = false,
            modifiers = ModifierIndicatorState(ctrlActive = true, ctrlLocked = false),
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT
        )
        assertTrue(ctrlOneShot.isSelected)
        assertFalse(ctrlOneShot.showLockBar)
        assertEquals(ParchmentColors.ActiveAccent, ctrlOneShot.fill)
        assertWcagAa("Parchment active Ctrl mainText", ctrlOneShot.mainText, ctrlOneShot.fill)

        val shiftLockedPressed = resolveKeycapColors(
            shiftKey,
            isPressed = true,
            modifiers = ModifierIndicatorState(shiftActive = true, shiftLocked = true),
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT
        )
        assertTrue(shiftLockedPressed.isSelected)
        assertTrue(shiftLockedPressed.showLockBar)
        assertEquals(ParchmentColors.ActiveAccentPressed, shiftLockedPressed.fill)
        assertWcagAa("Parchment locked pressed Shift mainText", shiftLockedPressed.mainText, shiftLockedPressed.fill)
        assertWcagAa("Parchment locked pressed Shift subText", shiftLockedPressed.subText, shiftLockedPressed.fill)

        val altLocked = resolveKeycapColors(
            altKey,
            isPressed = false,
            modifiers = ModifierIndicatorState(altActive = true, altLocked = true),
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT
        )
        assertTrue(altLocked.isSelected)
        assertTrue(altLocked.showLockBar)
        assertWcagAa("Parchment locked Alt mainText", altLocked.mainText, altLocked.fill)

        val langEnglish = resolveKeycapColors(
            langKey,
            isPressed = false,
            modifiers = ModifierIndicatorState(isChineseMode = false),
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT
        )
        assertFalse("English mode toggle must look idle", langEnglish.isSelected)
        assertEquals(ParchmentColors.KeyFn, langEnglish.fill)

        val langChinese = resolveKeycapColors(
            langKey,
            isPressed = false,
            modifiers = ModifierIndicatorState(isChineseMode = true),
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT
        )
        assertTrue("Chinese mode toggle must light up with terracotta accent", langChinese.isSelected)
        assertFalse(langChinese.showLockBar)
        assertEquals(ParchmentColors.ImeAccent, langChinese.fill)
        assertWcagAa("Parchment Chinese mode toggle mainText", langChinese.mainText, langChinese.fill)

        val langChinesePressed = resolveKeycapColors(
            langKey,
            isPressed = true,
            modifiers = ModifierIndicatorState(isChineseMode = true),
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT
        )
        assertEquals(ParchmentColors.ImeAccentPressed, langChinesePressed.fill)
        assertWcagAa("Parchment Chinese pressed toggle mainText", langChinesePressed.mainText, langChinesePressed.fill)
    }

    @Test
    fun `CandidateBarThemeStyle and FloatingCandidateBar palettes support 3 themes with crisp parchment contrast`() {
        val parchmentStyle = CandidateBarThemeStyle(
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT,
            intensity = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
        )
        val charcoalStyle = CandidateBarThemeStyle(
            visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
            intensity = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
        )
        val glassStyle = CandidateBarThemeStyle(
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
            intensity = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
        )

        assertTrue(parchmentStyle.isParchment)
        assertFalse(parchmentStyle.isGlass)
        assertFalse(charcoalStyle.isParchment)
        assertFalse(charcoalStyle.isGlass)
        assertTrue(glassStyle.isGlass)

        val cardIdle = resolveCandidateBarCardPalette(parchmentStyle, isDragging = false)
        val cardDrag = resolveCandidateBarCardPalette(parchmentStyle, isDragging = true)
        val charcoalCard = resolveCandidateBarCardPalette(charcoalStyle, isDragging = false)
        assertNotEquals(charcoalCard.classicFill, cardIdle.classicFill)
        assertTrue("Parchment candidate bar card must be light paper", relativeLuminance(cardIdle.classicFill) > 0.70)
        assertNotEquals("Dragging must highlight parchment border", cardIdle.classicBorder, cardDrag.classicBorder)
        assertWcagAa("Candidate bar preEdit text", cardIdle.preEditColor, cardIdle.classicFill)
        assertWcagAa("Candidate bar page label", cardIdle.pageLabelColor, cardIdle.classicFill)
        assertWcagAa("Candidate bar drag grip idle", cardIdle.gripInkColor, cardIdle.handleClassicFill)
        assertWcagAa("Candidate bar drag grip active", cardDrag.gripInkColor, cardDrag.handleClassicFill)

        val highlightedPill = resolveControlPillPalette(parchmentStyle, HeaderControlPillStyle(highlighted = true))
        val subtlePill = resolveControlPillPalette(parchmentStyle, HeaderControlPillStyle(subtleHighlight = true))
        val enabledPill = resolveControlPillPalette(parchmentStyle, HeaderControlPillStyle(enabled = true))
        val clearPill = resolveControlPillPalette(
            parchmentStyle,
            HeaderControlPillStyle(textColorOverride = cardIdle.clearButtonColor)
        )
        val disabledPill = resolveControlPillPalette(parchmentStyle, HeaderControlPillStyle(enabled = false))
        assertWcagAa("Header highlighted pill", highlightedPill.textColor, highlightedPill.classicFill)
        assertWcagAa("Header subtleHighlight pill", subtlePill.textColor, subtlePill.classicFill)
        assertWcagAa("Header enabled pill", enabledPill.textColor, enabledPill.classicFill)
        assertWcagAa("Header clear (X) pill", clearPill.textColor, clearPill.classicFill)
        assertNotEquals(enabledPill.textColor, disabledPill.textColor)
        assertNotEquals(enabledPill.classicFill, subtlePill.classicFill)
        assertNotEquals(highlightedPill.classicFill, subtlePill.classicFill)

        val charcoalSubtle = resolveControlPillPalette(charcoalStyle, HeaderControlPillStyle(subtleHighlight = true))
        val charcoalEnabled = resolveControlPillPalette(charcoalStyle, HeaderControlPillStyle(enabled = true))
        val charcoalHighlighted = resolveControlPillPalette(charcoalStyle, HeaderControlPillStyle(highlighted = true))
        assertWcagAa("Charcoal subtleHighlight pill", charcoalSubtle.textColor, charcoalSubtle.classicFill)
        assertNotEquals(charcoalEnabled.classicFill, charcoalSubtle.classicFill)
        assertNotEquals(charcoalHighlighted.classicFill, charcoalSubtle.classicFill)

        val glassSubtle = resolveControlPillPalette(glassStyle, HeaderControlPillStyle(subtleHighlight = true))
        val glassEnabled = resolveControlPillPalette(glassStyle, HeaderControlPillStyle(enabled = true))
        val glassHighlighted = resolveControlPillPalette(glassStyle, HeaderControlPillStyle(highlighted = true))
        assertNotEquals(glassEnabled.glassFill, glassSubtle.glassFill)
        assertNotEquals(glassHighlighted.glassFill, glassSubtle.glassFill)
        assertNotEquals(glassEnabled.textColor, glassSubtle.textColor)

        val lockedSyllable = resolveSyllableChipPalette(isSelected = true, themeStyle = parchmentStyle)
        val nextSyllable = resolveSyllableChipPalette(isSelected = false, themeStyle = parchmentStyle)
        assertEquals(ParchmentColors.ImeAccent, lockedSyllable.classicFill)
        assertEquals(ParchmentColors.KeyBase, nextSyllable.classicFill)
        assertWcagAa("Locked T9 syllable chip", lockedSyllable.textColor, lockedSyllable.classicFill)
        assertWcagAa("Next T9 syllable chip", nextSyllable.textColor, nextSyllable.classicFill)

        val primaryCell = resolveCandidateCellVisuals(textLength = 2, isPrimary = true, themeStyle = parchmentStyle)
        val secondaryCell = resolveCandidateCellVisuals(textLength = 4, isPrimary = false, themeStyle = parchmentStyle)
        assertEquals(ParchmentColors.ActiveAccent, primaryCell.classicFill)
        assertEquals(ParchmentColors.KeyBase, secondaryCell.classicFill)
        assertWcagAa("Primary candidate word", primaryCell.wordColor, primaryCell.classicFill)
        assertWcagAa("Primary candidate badge", primaryCell.badgeColor, primaryCell.classicFill)
        assertWcagAa("Secondary candidate word", secondaryCell.wordColor, secondaryCell.classicFill)
        assertWcagAa("Secondary candidate badge", secondaryCell.badgeColor, secondaryCell.classicFill)

        val parchmentEmpty = resolveCandidateEmptySlotColor(DeckVisualTheme.PAPER_PARCHMENT)
        val charcoalEmpty = resolveCandidateEmptySlotColor(DeckVisualTheme.CLASSIC_CHARCOAL)
        val glassEmpty = resolveCandidateEmptySlotColor(DeckVisualTheme.NEON_LIQUID_GLASS)
        assertNotEquals(charcoalEmpty, parchmentEmpty)
        assertNotEquals(glassEmpty, parchmentEmpty)
    }

    @Test
    fun `FingerCloudCandidateBubble parchment palette stays legible over both light paper and dark terminal`() {
        val parchmentStyle = CandidateBarThemeStyle(
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT,
            intensity = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
        )
        val charcoalStyle = CandidateBarThemeStyle(
            visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL,
            intensity = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
        )
        val glassStyle = CandidateBarThemeStyle(
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
            intensity = AppSettings.DEFAULT_NEON_GLASS_INTENSITY
        )

        val chrome = resolveCloudBubbleChromePalette(parchmentStyle)
        val charcoalChrome = resolveCloudBubbleChromePalette(charcoalStyle)
        val glassChrome = resolveCloudBubbleChromePalette(glassStyle)

        assertFalse("Parchment cloud bubble must not emit neon aura", chrome.hasNeonAura)
        assertTrue("Glass cloud bubble retains neon aura", glassChrome.hasNeonAura)
        assertNotEquals(charcoalChrome.bodyGradientTop, chrome.bodyGradientTop)
        assertTrue("Parchment cloud body fill must be near-opaque (>= 0.96)", chrome.bodyGradientTop.alpha >= 0.96f)

        val backgrounds = listOf(ParchmentColors.VoidBg, CyberColors.VoidBg, NeonGlassColors.NightDeckMid)
        for (backdrop in backgrounds) {
            val topBody = compositeOver(chrome.bodyGradientTop, backdrop)
            val botBody = compositeOver(chrome.bodyGradientBottom, backdrop)
            assertTrue("Cloud body must remain bright paper over $backdrop", relativeLuminance(topBody) > 0.72)
            assertWcagAa("Cloud star over $backdrop (top)", chrome.starColor, topBody)
            assertWcagAa("Cloud header over $backdrop (top)", chrome.headerTextColor, topBody)
            assertWcagAa("Cloud header over $backdrop (bottom)", chrome.headerTextColor, botBody)
        }

        assertWcagAa("Cloud keycap preview text", chrome.keycapPreviewText, chrome.keycapPreviewBg)
        assertNotEquals("Cloud contour must separate from light body", chrome.bodyGradientTop, chrome.contourColors[0])
        assertNotEquals("Cloud droplet rim must separate from droplet fill", chrome.dropletFill, chrome.dropletRim)

        val primaryChip = resolveCloudChipPalette(isPrimary = true, visualTheme = DeckVisualTheme.PAPER_PARCHMENT)
        val secondaryChip = resolveCloudChipPalette(isPrimary = false, visualTheme = DeckVisualTheme.PAPER_PARCHMENT)
        val charcoalPrimary = resolveCloudChipPalette(isPrimary = true, visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL)
        assertNotEquals(charcoalPrimary.backgroundColor, primaryChip.backgroundColor)
        assertEquals(ParchmentColors.ActiveAccent, primaryChip.backgroundColor)
        assertEquals(ParchmentColors.KeyFn, secondaryChip.backgroundColor)
        assertWcagAa("Cloud primary chip text", primaryChip.textColor, primaryChip.backgroundColor)
        assertWcagAa("Cloud primary chip badge", primaryChip.badgeColor, primaryChip.backgroundColor)
        assertWcagAa("Cloud secondary chip text", secondaryChip.textColor, secondaryChip.backgroundColor)
        assertWcagAa("Cloud secondary chip badge", secondaryChip.badgeColor, secondaryChip.backgroundColor)
    }

    @Test
    fun `Parchment surface tokens and Material3 lightColorScheme satisfy WCAG AA across shell panels`() {
        val tokens = themeSurfaceTokens(DeckVisualTheme.PAPER_PARCHMENT)
        assertTrue(tokens.isLight)
        assertWcagAa(
            "Material3 onBackground",
            PaperParchmentColorScheme.onBackground,
            PaperParchmentColorScheme.background
        )
        assertWcagAa("Material3 onSurface", PaperParchmentColorScheme.onSurface, PaperParchmentColorScheme.surface)
        assertWcagAa(
            "Material3 onSurfaceVariant",
            PaperParchmentColorScheme.onSurfaceVariant,
            PaperParchmentColorScheme.surfaceVariant
        )
        assertWcagAa("Material3 onPrimary", PaperParchmentColorScheme.onPrimary, PaperParchmentColorScheme.primary)
        assertWcagAa(
            "Material3 onSecondary",
            PaperParchmentColorScheme.onSecondary,
            PaperParchmentColorScheme.secondary
        )
        assertWcagAa("Material3 onError", PaperParchmentColorScheme.onError, PaperParchmentColorScheme.error)

        assertWcagAa("Surface textPrimary on voidBg", tokens.textPrimary, tokens.voidBg)
        assertWcagAa("Surface textSecondary on panelBg", tokens.textSecondary, tokens.panelBg)
        assertWcagAa("Surface textMuted on cardBg", tokens.textMuted, tokens.cardBg)
        assertWcagAa("Session tab selected text on keyBase", tokens.textPrimary, tokens.keyBase)
        assertWcagAa("Session tab unselected text on keyFn", tokens.textSecondary, tokens.keyFn)
        assertWcagAa("Quick tool utility text on keyFn", tokens.textUtility, tokens.keyFn)
        assertWcagAa("Surface selected text", tokens.selectedText, tokens.selectedBg)
        assertWcagAa("Surface info badge", tokens.infoAccent, tokens.infoBg)
        assertWcagAa("Surface success badge", tokens.successAccent, tokens.successBg)
        assertWcagAa("Surface warning badge", tokens.warningAccent, tokens.warningBg)
        assertWcagAa("Surface danger badge", tokens.dangerAccent, tokens.dangerBg)

        val charcoal = themeSurfaceTokens(DeckVisualTheme.CLASSIC_CHARCOAL)
        val glass = themeSurfaceTokens(DeckVisualTheme.NEON_LIQUID_GLASS)
        assertFalse(charcoal.isLight)
        assertFalse(glass.isLight)
        assertNotEquals(charcoal.keyFn, tokens.keyFn)
        assertNotEquals(glass.keyFn, tokens.keyFn)
        assertNotEquals(charcoal.selectedBg, tokens.selectedBg)
        assertNotEquals(glass.selectedBg, tokens.selectedBg)
    }

    @Test
    fun `5x4 T9 grid 123 number grid and T9SymbolPanel satisfy WCAG AA contrast across all 3 visual themes`() {
        val allT9Keys = DeckLayoutConfig.buildOneHandedChineseT9Grid().flatten() +
            DeckLayoutConfig.buildOneHandedT9NumberGrid().flatten()
        val themeBackdrops = mapOf(
            DeckVisualTheme.NEON_LIQUID_GLASS to NeonGlassColors.NightDeckMid,
            DeckVisualTheme.CLASSIC_CHARCOAL to CyberColors.DeckBg,
            DeckVisualTheme.PAPER_PARCHMENT to ParchmentColors.PanelBg
        )

        for ((theme, backdrop) in themeBackdrops) {
            for (spec in allT9Keys) {
                for (pressed in listOf(false, true)) {
                    val resolved = resolveKeycapColors(
                        spec = spec,
                        isPressed = pressed,
                        modifiers = ModifierIndicatorState(isChineseMode = true),
                        visualTheme = theme
                    )
                    val bg = compositeOver(resolved.fill, backdrop)
                    val ratio = contrastRatio(compositeOver(resolved.mainText, bg), bg)
                    assertTrue(
                        "$theme key ${spec.label} (pressed=$pressed) contrast ($ratio) must be >= 4.5:1",
                        ratio >= 4.5
                    )
                }
            }

            val p = resolveT9SymbolPanelPalette(theme)
            val pairs = listOf(
                "categoryIdle" to (p.categoryIdleText to p.categoryIdleFill),
                "categoryActive" to (p.categoryActiveText to p.categoryActiveFill),
                "symbolIdle" to (p.symbolIdleText to p.symbolIdleFill),
                "symbolPressed" to (p.symbolPressedText to p.symbolPressedFill),
                "back" to (p.backText to p.backFill),
                "backPressed" to (p.backPressedText to p.backPressedFill),
                "utility" to (p.utilityText to p.utilityFill),
                "utilityPressed" to (p.utilityPressedText to p.utilityPressedFill)
            )
            for ((name, colors) in pairs) {
                val bg = compositeOver(colors.second, backdrop)
                val fg = compositeOver(colors.first, bg)
                val ratio = contrastRatio(fg, bg)
                assertTrue(
                    "$theme T9SymbolPanel $name contrast ($ratio) must be >= 4.5:1",
                    ratio >= 4.5
                )
            }
        }
    }
}
