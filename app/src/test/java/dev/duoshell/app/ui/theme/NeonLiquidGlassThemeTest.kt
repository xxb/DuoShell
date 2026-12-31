/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.theme

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.components.AuroraDriftPhysics
import dev.duoshell.app.ui.components.KeyStrikePulse
import dev.duoshell.app.ui.components.KeyStrikePulsePhysics
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.resolveKeyDisplayLabel
import dev.duoshell.app.ui.components.resolveKeyHintLabel
import dev.duoshell.app.ui.components.resolveKeycapColors
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeonLiquidGlassThemeTest {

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

    @Test
    fun `AppSettings defaults to NEON_LIQUID_GLASS and preserves explicit CLASSIC_CHARCOAL across JSON roundtrip`() {
        val fresh = AppSettings.freshDefaults()
        assertEquals(DeckVisualTheme.NEON_LIQUID_GLASS, fresh.visualTheme)
        assertEquals(AppSettings.DEFAULT_NEON_GLASS_INTENSITY, fresh.neonGlassIntensity, 0.0001f)

        // Legacy saved settings without visualTheme key upgrade seamlessly to NEON_LIQUID_GLASS
        val legacyJson = """{"leftDeckWidthDp":190.0,"deckRowLayoutVersion":3}"""
        val upgraded = json.decodeFromString<AppSettings>(legacyJson).migratedToCurrentRowLayout()
        assertEquals(DeckVisualTheme.NEON_LIQUID_GLASS, upgraded.visualTheme)
        assertEquals(190f, upgraded.leftDeckWidthDp, 0.01f)

        // Explicit CLASSIC_CHARCOAL choice round-trips intact
        val classicSaved = json.encodeToString(fresh.copy(visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL))
        val classicDecoded = json.decodeFromString<AppSettings>(classicSaved).migratedToCurrentRowLayout()
        assertEquals(DeckVisualTheme.CLASSIC_CHARCOAL, classicDecoded.visualTheme)

        // Sanitizer clamps bounds and recovers non-finite floats
        assertEquals(AppSettings.MIN_NEON_GLASS_INTENSITY, AppSettings.sanitizeNeonGlassIntensity(-2f), 0.0001f)
        assertEquals(AppSettings.MAX_NEON_GLASS_INTENSITY, AppSettings.sanitizeNeonGlassIntensity(5f), 0.0001f)
        assertEquals(
            AppSettings.DEFAULT_NEON_GLASS_INTENSITY,
            AppSettings.sanitizeNeonGlassIntensity(Float.NaN),
            0.0001f
        )
        assertEquals(
            AppSettings.DEFAULT_NEON_GLASS_INTENSITY,
            fresh.copy(neonGlassIntensity = Float.POSITIVE_INFINITY).migratedToCurrentRowLayout().neonGlassIntensity,
            0.0001f
        )
    }

    @Test
    fun `NEON_LIQUID_GLASS keeps idle keys non-selected separates pink-char vs cyan-utility and meets WCAG AA contrast`() {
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
                visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
                neonGlassIntensity = 0.80f
            )
            assertTrue("Key ${spec.label} must use Liquid Glass material", idle.isLiquidGlass)
            assertFalse("Idle key ${spec.label} must NEVER look latched/selected", idle.isSelected)
            assertFalse("Idle key ${spec.label} must not show lock bar", idle.showLockBar)
            assertTrue("Idle glass fill for ${spec.label} must be translucent", idle.fill.alpha < 0.72f)
            assertTrue(
                "Idle key ${spec.label} top-left neon rim (${idle.border.alpha}) must be vivid rootshell-grade (>= 0.78)",
                idle.border.alpha >= 0.78f
            )
            assertTrue(
                "Idle key ${spec.label} bottom-right neon rim (${idle.borderBottomRight.alpha}) must stay luminous (>= 0.72)",
                idle.borderBottomRight.alpha >= 0.72f
            )
            assertTrue(
                "Idle key ${spec.label} neon tube halo (${idle.glowAlpha}) must be visibly lit (>= 0.22)",
                idle.glowAlpha >= 0.22f
            )

            val compositedSurface = compositeOver(idle.fill, NeonGlassColors.NightDeckMid)
            val ratio = contrastRatio(idle.mainText, compositedSurface)
            assertTrue(
                "Idle key ${spec.label} contrast ($ratio) must exceed WCAG AA 4.5:1",
                ratio >= 4.5
            )
        }

        // Verify rootshell dual-neon role separation: Pink glow for character keys, Cyan glow for utility keys
        val letterQ = KeySpec(label = "Q", action = "CHAR:q")
        val escKey = KeySpec(label = "ESC", action = "SPECIAL:ESCAPE", style = "function")
        val enterKey = KeySpec(label = "⏎", action = "ENTER", style = "enter")

        val qIdle = resolveKeycapColors(letterQ, false, ModifierIndicatorState(), DeckVisualTheme.NEON_LIQUID_GLASS)
        val qPressed = resolveKeycapColors(letterQ, true, ModifierIndicatorState(), DeckVisualTheme.NEON_LIQUID_GLASS)
        val escIdle = resolveKeycapColors(escKey, false, ModifierIndicatorState(), DeckVisualTheme.NEON_LIQUID_GLASS)
        val enterIdle =
            resolveKeycapColors(enterKey, false, ModifierIndicatorState(), DeckVisualTheme.NEON_LIQUID_GLASS)

        assertEquals(NeonGlassColors.NeonPink, qIdle.glowColor)
        assertEquals(NeonGlassColors.NeonCyan, escIdle.glowColor)
        assertNotEquals("Character and utility glass fills must have distinct hierarchy", qIdle.fill, escIdle.fill)
        assertNotEquals(
            "Enter key must have distinct prism rim",
            escIdle.borderBottomRight,
            enterIdle.borderBottomRight
        )
        assertTrue(
            "Pressing key must bloom neon glow over bright idle halo",
            qPressed.glowAlpha > qIdle.glowAlpha * 2.2f
        )
        assertTrue("Pressing key must brighten glass sheen", qPressed.topSheenAlpha > qIdle.topSheenAlpha)

        // Verify active/locked modifier & Chinese IME states light up into high-contrast Neon Cyan / Pink plates
        val ctrlSpec = KeySpec(label = "Ctrl", subLabel = "⌃", action = "MOD_CTRL", style = "modifier")
        val langSpec = KeySpec(label = "EN", action = "TOGGLE_LANG", style = "function")

        val ctrlLocked = resolveKeycapColors(
            ctrlSpec,
            isPressed = false,
            modifiers = ModifierIndicatorState(ctrlActive = true, ctrlLocked = true),
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS
        )
        assertTrue(ctrlLocked.isSelected)
        assertTrue(ctrlLocked.showLockBar)
        assertEquals(NeonGlassColors.NeonCyan, ctrlLocked.glowColor)
        val ctrlRatio = contrastRatio(
            ctrlLocked.mainText,
            compositeOver(ctrlLocked.fill, NeonGlassColors.NightDeckMid)
        )
        assertTrue("Active Cyan plate ink contrast ($ctrlRatio) must exceed 7:1", ctrlRatio >= 7.0)

        val chineseActive = resolveKeycapColors(
            langSpec,
            isPressed = false,
            modifiers = ModifierIndicatorState(isChineseMode = true),
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS
        )
        assertTrue(chineseActive.isSelected)
        assertFalse(chineseActive.showLockBar)
        assertEquals(NeonGlassColors.NeonPink, chineseActive.glowColor)
        val langRatio = contrastRatio(
            chineseActive.mainText,
            compositeOver(chineseActive.fill, NeonGlassColors.NightDeckMid)
        )
        assertTrue("Active Pink IME plate ink contrast ($langRatio) must exceed 6.5:1", langRatio >= 6.5)
    }

    @Test
    fun `AuroraDriftPhysics boosts on keypress and coasts down to exact zero idle state`() {
        var vel = AuroraDriftPhysics.strikeVelocity(0f)
        assertTrue(vel > 1f)
        repeat(10) { vel = AuroraDriftPhysics.strikeVelocity(vel) }
        assertEquals(AuroraDriftPhysics.MAX_VELOCITY, vel, 0.0001f)

        var phase = 0.5f
        var frames = 0
        while (vel > 0f && frames < 300) {
            val step = AuroraDriftPhysics.step(phase, vel, 1f / 60f)
            assertTrue(step.phaseRad in 0f..AuroraDriftPhysics.TWO_PI)
            phase = step.phaseRad
            vel = step.velocity
            frames++
        }
        assertEquals("Aurora velocity must snap cleanly to 0f when idle", 0f, vel, 0f)
        assertTrue(
            "Aurora drift should coast to rest smoothly within ~3s at 60fps (took $frames frames)",
            frames in 30..200
        )

        // Non-finite or huge dt spikes must never corrupt phase or velocity
        val spike = AuroraDriftPhysics.step(Float.NaN, Float.POSITIVE_INFINITY, 10f)
        assertTrue(spike.phaseRad.isFinite())
        assertTrue(spike.velocity.isFinite() && spike.velocity <= AuroraDriftPhysics.MAX_VELOCITY)
    }

    @Test
    fun `resolveKeyDisplayLabel shows lowercase letters when unshifted in both English and Chinese including after toggling back to English`() {
        val deck = loadDefaultDeck()
        val letterSpecs = (deck.leftBase.flatten() + deck.rightBase.flatten())
            .filter { it.action.startsWith("CHAR:") && it.label.length == 1 && it.label[0].isLetter() }
        assertEquals("Expected all 26 A-Z letter keys in default deck", 26, letterSpecs.size)

        val enUnshifted = ModifierIndicatorState(isChineseMode = false, shiftActive = false, shiftLocked = false)
        val cnUnshifted = ModifierIndicatorState(isChineseMode = true, shiftActive = false, shiftLocked = false)
        val enBackFromCn = cnUnshifted.copy(isChineseMode = false)
        val enShiftOneShot = ModifierIndicatorState(isChineseMode = false, shiftActive = true, shiftLocked = false)
        val enShiftLocked = ModifierIndicatorState(isChineseMode = false, shiftActive = true, shiftLocked = true)
        val cnShiftOneShot = ModifierIndicatorState(isChineseMode = true, shiftActive = true, shiftLocked = false)

        for (spec in letterSpecs) {
            val expectedLower = spec.label.lowercase()
            val expectedUpper = spec.label.uppercase()

            assertEquals(
                "Initial English unshifted must render lowercase",
                expectedLower,
                resolveKeyDisplayLabel(spec, enUnshifted)
            )
            assertEquals(
                "Chinese unshifted must render lowercase",
                expectedLower,
                resolveKeyDisplayLabel(spec, cnUnshifted)
            )
            assertEquals(
                "Switching Chinese -> English unshifted must stay lowercase",
                expectedLower,
                resolveKeyDisplayLabel(spec, enBackFromCn)
            )
            assertEquals(
                "English one-shot Shift must render uppercase",
                expectedUpper,
                resolveKeyDisplayLabel(spec, enShiftOneShot)
            )
            assertEquals(
                "English locked Shift must render uppercase",
                expectedUpper,
                resolveKeyDisplayLabel(spec, enShiftLocked)
            )
            assertEquals(
                "Chinese Shift must render uppercase",
                expectedUpper,
                resolveKeyDisplayLabel(spec, cnShiftOneShot)
            )

            // Default deck Base letters now carry distinct symbol swipe-up hints (! @ # ' " ( ) ...)
            assertTrue("Default deck letter ${spec.label} must have symbol subLabel", spec.subLabel.isNotEmpty())
            assertEquals(spec.subLabel, resolveKeyHintLabel(spec, enUnshifted, showLockBar = false))
        }

        // Custom letter key with empty subLabel and swipeUpLabel == uppercase letter suppresses redundant corner hints
        val legacyUpperSwipeSpec = KeySpec(
            label = "A",
            subLabel = "",
            action = "CHAR:a",
            swipeUpLabel = "A",
            swipeUpAction = "CHAR:A"
        )
        assertEquals("", resolveKeyHintLabel(legacyUpperSwipeSpec, enUnshifted, showLockBar = false))

        // Verify non-letter keys (swapped :/; and ;/μ punctuation, TOGGLE_LANG, ESC, digits) remain unaffected by Shift casing
        val homeColon =
            KeySpec(label = ":", subLabel = ";", action = "RAW::", swipeUpLabel = ";", swipeUpAction = "RAW:;")
        assertEquals(":", resolveKeyDisplayLabel(homeColon, enUnshifted))
        assertEquals(":", resolveKeyDisplayLabel(homeColon, enShiftOneShot))
        assertEquals(":", resolveKeyDisplayLabel(homeColon, cnShiftOneShot))
        assertEquals(";", resolveKeyHintLabel(homeColon, enUnshifted, showLockBar = false))

        val topSemicolon =
            KeySpec(label = ";", subLabel = "μ", action = "RAW:;", swipeUpLabel = "μ", swipeUpAction = "RAW:μ")
        assertEquals(";", resolveKeyDisplayLabel(topSemicolon, enUnshifted))
        assertEquals(";", resolveKeyDisplayLabel(topSemicolon, enShiftOneShot))
        assertEquals(";", resolveKeyDisplayLabel(topSemicolon, cnShiftOneShot))
        assertEquals("μ", resolveKeyHintLabel(topSemicolon, enUnshifted, showLockBar = false))

        val langKey = KeySpec(label = "中/英", subLabel = "全/雙", action = "TOGGLE_LANG", style = "function")
        assertEquals("EN", resolveKeyDisplayLabel(langKey, enUnshifted))
        assertEquals("中", resolveKeyDisplayLabel(langKey, cnUnshifted))
        assertEquals("EN", resolveKeyDisplayLabel(langKey, enBackFromCn))
    }

    @Test
    fun `pressed keycaps maintain WCAG AA contrast and distinct visual burst across both visual themes`() {
        val deck = loadDefaultDeck()
        val allKeys = deck.leftAux.flatten() +
            deck.rightAux.flatten() +
            deck.leftBase.flatten() +
            deck.rightBase.flatten() +
            deck.mergedBase.flatten()

        for (spec in allKeys) {
            val glassPressed = resolveKeycapColors(
                spec = spec,
                isPressed = true,
                modifiers = ModifierIndicatorState(),
                visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
                neonGlassIntensity = 0.80f
            )
            val glassSurface = compositeOver(glassPressed.fill, NeonGlassColors.NightDeckMid)
            val glassRatio = contrastRatio(glassPressed.mainText, glassSurface)
            assertTrue(
                "NEON_LIQUID_GLASS pressed key ${spec.label} contrast ($glassRatio) must meet WCAG AA >= 4.5:1",
                glassRatio >= 4.5
            )

            val charcoalIdle = resolveKeycapColors(
                spec = spec,
                isPressed = false,
                modifiers = ModifierIndicatorState(),
                visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL
            )
            val charcoalPressed = resolveKeycapColors(
                spec = spec,
                isPressed = true,
                modifiers = ModifierIndicatorState(),
                visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL
            )
            assertFalse("Idle CLASSIC_CHARCOAL key ${spec.label} must not look selected", charcoalIdle.isSelected)
            assertEquals("Idle CLASSIC_CHARCOAL key ${spec.label} has zero idle glow", 0f, charcoalIdle.glowAlpha, 0f)
            assertTrue(
                "Pressed CLASSIC_CHARCOAL key ${spec.label} must emit crisp rim glow",
                charcoalPressed.glowAlpha > 0.45f
            )
            assertTrue(
                "Pressed CLASSIC_CHARCOAL key ${spec.label} must brighten top sheen",
                charcoalPressed.topSheenAlpha > charcoalIdle.topSheenAlpha
            )
            assertNotEquals(
                "Pressed CLASSIC_CHARCOAL key ${spec.label} border must distinctly brighten",
                charcoalIdle.border,
                charcoalPressed.border
            )

            val charcoalIdleRatio = contrastRatio(
                charcoalIdle.mainText,
                compositeOver(charcoalIdle.fill, CyberColors.DeckBg)
            )
            val charcoalPressedRatio = contrastRatio(
                charcoalPressed.mainText,
                compositeOver(charcoalPressed.fill, CyberColors.DeckBg)
            )
            assertTrue(
                "Idle CLASSIC_CHARCOAL key ${spec.label} contrast ($charcoalIdleRatio) must meet WCAG AA >= 4.5:1",
                charcoalIdleRatio >= 4.5
            )
            assertTrue(
                "Pressed CLASSIC_CHARCOAL key ${spec.label} contrast ($charcoalPressedRatio) must meet WCAG AA >= 4.5:1",
                charcoalPressedRatio >= 4.5
            )
        }

        // Verify latched/active pressed modifiers also exceed WCAG AA 4.5:1 in both themes
        val ctrlSpec = KeySpec(label = "Ctrl", subLabel = "⌃", action = "MOD_CTRL", style = "modifier")
        val langSpec = KeySpec(label = "EN", action = "TOGGLE_LANG", style = "function")
        val ctrlGlassPressed = resolveKeycapColors(
            ctrlSpec,
            isPressed = true,
            modifiers = ModifierIndicatorState(ctrlActive = true, ctrlLocked = true),
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS
        )
        assertTrue(
            contrastRatio(
                ctrlGlassPressed.mainText,
                compositeOver(ctrlGlassPressed.fill, NeonGlassColors.NightDeckMid)
            ) >= 4.5
        )
        val langGlassPressed = resolveKeycapColors(
            langSpec,
            isPressed = true,
            modifiers = ModifierIndicatorState(isChineseMode = true),
            visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS
        )
        assertTrue(
            contrastRatio(
                langGlassPressed.mainText,
                compositeOver(langGlassPressed.fill, NeonGlassColors.NightDeckMid)
            ) >= 4.5
        )
        val ctrlCharcoalPressed = resolveKeycapColors(
            ctrlSpec,
            isPressed = true,
            modifiers = ModifierIndicatorState(ctrlActive = true, ctrlLocked = true),
            visualTheme = DeckVisualTheme.CLASSIC_CHARCOAL
        )
        assertTrue(
            contrastRatio(
                ctrlCharcoalPressed.mainText,
                compositeOver(ctrlCharcoalPressed.fill, CyberColors.DeckBg)
            ) >= 4.5
        )
    }

    @Test
    fun `KeyStrikePulsePhysics decays smoothly and clears to exact zero idle frames`() {
        val pulses = mutableMapOf(
            1 to KeyStrikePulse(elapsedNs = 0L, durationNs = KeyStrikePulsePhysics.RELEASE_PULSE_DURATION_NS),
            2 to KeyStrikePulse(
                elapsedNs = 0L,
                durationNs = KeyStrikePulsePhysics.SWIPE_UP_PULSE_DURATION_NS,
                intensityBoost = 1.25f
            )
        )
        assertEquals(0f, pulses.getValue(1).progress, 0.0001f)
        assertEquals(1f, pulses.getValue(1).decay, 0.0001f)

        var prevDecay = 1f
        var frames = 0
        while (KeyStrikePulsePhysics.advancePulses(pulses, 16_000_000L) && frames < 40) {
            pulses[1]?.let { p ->
                assertTrue("Pulse decay must decrease monotonically", p.decay <= prevDecay)
                prevDecay = p.decay
            }
            frames++
        }
        assertTrue("All strike pulses must prune cleanly to empty map (zero idle frames)", pulses.isEmpty())
        assertTrue("Release and swipe pulses should complete within 6..12 frames at 60fps", frames in 6..12)

        // Huge dtNs spikes clamp safely and drain without NaN
        pulses[9] = KeyStrikePulse(elapsedNs = 0L, durationNs = KeyStrikePulsePhysics.STRIKE_PULSE_DURATION_NS)
        assertTrue(KeyStrikePulsePhysics.advancePulses(pulses, Long.MAX_VALUE))
        assertEquals(KeyStrikePulsePhysics.MAX_STEP_NS, pulses.getValue(9).elapsedNs)
        assertFalse(KeyStrikePulsePhysics.advancePulses(mutableMapOf(), 16_000_000L))
    }

    @Test
    fun `KeyStrikePulsePhysics advancePulses never throws ConcurrentModificationException on SnapshotStateMap during rapid typing`() {
        val statePulses = mutableStateMapOf(
            1 to KeyStrikePulse(elapsedNs = 0L, durationNs = KeyStrikePulsePhysics.STRIKE_PULSE_DURATION_NS),
            2 to KeyStrikePulse(
                elapsedNs = KeyStrikePulsePhysics.RELEASE_PULSE_DURATION_NS - 8_000_000L,
                durationNs = KeyStrikePulsePhysics.RELEASE_PULSE_DURATION_NS
            ),
            3 to KeyStrikePulse(
                elapsedNs = 16_000_000L,
                durationNs = KeyStrikePulsePhysics.SWIPE_UP_PULSE_DURATION_NS,
                intensityBoost = 1.25f
            )
        )

        // First step removes cell 2 while updating cells 1 and 3 in the same SnapshotStateMap frame.
        assertTrue(KeyStrikePulsePhysics.advancePulses(statePulses, 16_000_000L))
        assertFalse(statePulses.containsKey(2))
        assertEquals(16_000_000L, statePulses.getValue(1).elapsedNs)
        assertEquals(32_000_000L, statePulses.getValue(3).elapsedNs)

        // Subsequent rapid key burst: inject new strike & release transitions across frames and drain cleanly.
        for (cellId in 10..19) {
            statePulses[cellId] = KeyStrikePulse(
                elapsedNs = 0L,
                durationNs = KeyStrikePulsePhysics.STRIKE_PULSE_DURATION_NS
            )
            assertTrue(KeyStrikePulsePhysics.advancePulses(statePulses, 16_000_000L))
            statePulses[cellId] = KeyStrikePulse(
                elapsedNs = 0L,
                durationNs = KeyStrikePulsePhysics.RELEASE_PULSE_DURATION_NS,
                intensityBoost = 0.92f
            )
            assertTrue(KeyStrikePulsePhysics.advancePulses(statePulses, 16_000_000L))
        }

        var frames = 0
        while (KeyStrikePulsePhysics.advancePulses(statePulses, 16_000_000L) && frames < 60) {
            frames++
        }
        assertTrue("All SnapshotStateMap strike pulses must drain cleanly", statePulses.isEmpty())
    }
}
