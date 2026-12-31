/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.input.GamepadTerminalAction
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.GamepadFeedbackResolution
import dev.duoshell.app.ui.components.GamepadScrollPillLabels
import dev.duoshell.app.ui.components.KeyStrikeAnchorReport
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.isSideRailPulseMotionAllowed
import dev.duoshell.app.ui.components.resolveGamepadVisualFeedback
import dev.duoshell.app.ui.components.resolveKeycapColors
import dev.duoshell.terminal.SpecialKey
import dev.duoshell.terminal.TerminalEmulator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class RecordingTerminalSink : DeckTerminalSink {
    override val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
    val sent = mutableListOf<ByteArray>()
    var clearedCount = 0

    override fun sendBytes(bytes: ByteArray) {
        sent += bytes.copyOf()
    }

    override fun clearScreenAndScrollback() {
        clearedCount++
    }

    fun sentUtf8(): String = sent.joinToString(separator = "") { it.decodeToString() }
}

class SharedUiPhase2ATest {
    @Test
    fun dispatcherHandlesBasicCharsModifiersDoubleTapLockAndFlickReplace() {
        val sink = RecordingTerminalSink()
        var nowMs = 1_000L
        var lastMods = ModifierIndicatorState()
        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { null },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, mods -> lastMods = mods },
            clockMs = { nowMs }
        )

        val keyA = KeySpec(label = "a", action = "CHAR:a", swipeUpAction = "CHAR:1")
        val shift = KeySpec(label = "⇧", action = "MOD_SHIFT", style = "modifier")
        val ctrl = KeySpec(label = "^", action = "MOD_CTRL", style = "modifier")

        // One-shot Shift uppercases next letter and clears.
        dispatcher.onKeyDown(shift)
        dispatcher.onKeyUp(shift)
        assertTrue(lastMods.shiftActive)
        dispatcher.onKeyDown(keyA)
        dispatcher.onKeyUp(keyA)
        assertFalse(lastMods.shiftActive)

        // Double-tap Shift locks Shift across multiple letters.
        nowMs += 100L
        dispatcher.onKeyDown(shift)
        dispatcher.onKeyUp(shift)
        nowMs += 120L
        dispatcher.onKeyDown(shift)
        dispatcher.onKeyUp(shift)
        assertTrue(lastMods.shiftLocked)
        dispatcher.onKeyDown(keyA)
        dispatcher.onKeyUp(keyA)
        assertTrue(lastMods.shiftLocked)

        // Unlock Shift, then verify flick-up replaces non-deferred emission cleanly.
        dispatcher.onKeyDown(shift)
        dispatcher.onKeyUp(shift)
        assertFalse(lastMods.shiftLocked)
        val keyQ = KeySpec(label = "q", action = "CHAR:q", swipeUpAction = "CHAR:!")
        dispatcher.onKeyDown(keyQ)
        dispatcher.onKeyFlick(keyQ, FlickDirection.UP)
        dispatcher.onKeyUp(keyQ)
        assertEquals("AA!", sink.sentUtf8())

        // Ctrl+C emits 0x03.
        dispatcher.onKeyDown(ctrl)
        dispatcher.onKeyUp(ctrl)
        val keyC = KeySpec(label = "c", action = "CHAR:c")
        dispatcher.onKeyDown(keyC)
        dispatcher.onKeyUp(keyC)
        assertEquals(0x03.toByte(), sink.sent.last().single())
    }

    @Test
    fun shiftUsKeyAndAsciiTokenBypassMatchExpectedRules() {
        assertEquals('A', shiftUsKey('a'))
        assertEquals('!', shiftUsKey('1'))
        assertEquals('?', shiftUsKey('/'))
        assertEquals('~', shiftUsKey('`'))

        assertTrue(
            shouldStartAsciiTokenBypass(
                '/',
                hadPreEdit = false,
                LiteSchemaMode.QUANPIN,
                atLineStart = true,
                afterWhitespace = false
            )
        )
        assertFalse(
            shouldStartAsciiTokenBypass(
                '/',
                hadPreEdit = false,
                LiteSchemaMode.QUANPIN,
                atLineStart = false,
                afterWhitespace = true
            )
        )
        assertTrue(
            shouldStartAsciiTokenBypass(
                '@',
                hadPreEdit = false,
                LiteSchemaMode.QUANPIN,
                atLineStart = false,
                afterWhitespace = true
            )
        )
        assertFalse(
            shouldStartAsciiTokenBypass(
                '@',
                hadPreEdit = true,
                LiteSchemaMode.QUANPIN,
                atLineStart = true,
                afterWhitespace = true
            )
        )
        assertFalse(
            shouldStartAsciiTokenBypass(
                '/',
                hadPreEdit = false,
                LiteSchemaMode.T9_PINYIN,
                atLineStart = true,
                afterWhitespace = true
            )
        )
    }

    @Test
    fun viewportMetricsAndLayoutAdjustmentsClampCorrectly() {
        val base = AppSettings(
            handMode = DeckHandMode.LEFT_ONE_HANDED,
            oneHandedSideRailEnabled = true,
            oneHandedSideRailCollapsed = false,
            layoutUnlocked = true,
            symmetricDeckWidths = false
        )
        val metrics = resolveDeckViewportMetrics(
            settings = base,
            screenWidthDp = 960f,
            screenHeightDp = 640f,
            containerSizePx = IntSize(1920, 1280),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )
        assertFalse(metrics.isPortraitLayout)
        assertTrue(metrics.effectiveLeftWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP)
        assertTrue(metrics.effectiveRightWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP)

        val widerLeft = adjustSplitLeftDeckWidth(base, deltaDp = 40f, screenWidthDp = 960f)
        val widerRight = adjustSplitRightDeckWidth(base, deltaDp = 40f, screenWidthDp = 960f)
        val widerOneHanded = adjustOneHandedDeckWidth(base, deltaDp = 40f, screenWidthDp = 960f)
        val draggedRail = applyOneHandedSideRailSplitterDrag(base, dxDp = -20f, screenWidthDp = 960f)
        val lifted = adjustBottomPadding(base, deltaDp = 24f, screenHeightDp = 640f, bottomDockHeightDp = 58f)
        val tallerKeypad = adjustKeypadHeight(base, deltaDyDp = -30f, screenHeightDp = 640f, bottomDockHeightDp = 58f)
        val tallerPortrait =
            adjustPortraitKeypadHeight(base, deltaDyDp = -30f, screenHeightDp = 900f, bottomDockHeightDp = 58f)

        assertTrue(widerLeft.leftDeckWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP)
        assertTrue(widerRight.rightDeckWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP)
        assertTrue(widerOneHanded.oneHandedDeckWidthDp >= base.oneHandedDeckWidthDp)
        assertTrue(draggedRail.oneHandedSideRailWidthDp >= base.oneHandedSideRailWidthDp)
        assertTrue(lifted.bottomPaddingDp > base.bottomPaddingDp)
        assertTrue(tallerKeypad.keypadHeightDp > base.keypadHeightDp)
        assertTrue(tallerPortrait.portraitKeypadHeightDp > base.portraitKeypadHeightDp)
    }

    @Test
    fun overlayAnchorStateComputesBoundsAndNormalizedStrikeX() {
        val anchors = DeckOverlayAnchorState()
        anchors.updateRootPosition(Offset(20f, 10f), widthPx = 1000)
        anchors.updateTerminalPaneBounds(Offset(320f, 10f), widthPx = 400)
        assertNull(anchors.resolveNormalizedStrikeX(DeckHandMode.SPLIT))

        anchors.reportKeyStrikeAnchor(
            KeyStrikeAnchorReport(anchorRootX = 120f, keyTopRootY = 400f, keyBottomRootY = 450f)
        )
        assertEquals(0.10f, anchors.resolveNormalizedStrikeX(DeckHandMode.SPLIT)!!, 1e-3f)
        assertEquals(100f / 300f, anchors.resolveNormalizedStrikeX(DeckHandMode.LEFT_ONE_HANDED)!!, 1e-3f)

        anchors.reportKeyStrikeAnchor(
            KeyStrikeAnchorReport(anchorRootX = 890f, keyTopRootY = 400f, keyBottomRootY = 450f)
        )
        assertEquals(170f / 300f, anchors.resolveNormalizedStrikeX(DeckHandMode.RIGHT_ONE_HANDED)!!, 1e-3f)
    }

    @Test
    fun keycapColorsGamepadFeedbackAndSideRailPulseWorkAcrossThemes() {
        val spec = KeySpec(label = "a", action = "CHAR:a", style = "alpha")
        val mods = ModifierIndicatorState()
        for (theme in DeckVisualTheme.entries) {
            val colors = resolveKeycapColors(spec = spec, isPressed = false, modifiers = mods, visualTheme = theme)
            assertNotNull(colors.fill)
            assertNotNull(colors.mainText)
        }

        val labels = GamepadScrollPillLabels("Up", "Down", "PgUp", "PgDn")
        val pulse = resolveGamepadVisualFeedback(
            action = GamepadTerminalAction.SendSpecialKey(SpecialKey.UP),
            isActionVisible = { it == "SPECIAL:UP" },
            scrollLabels = labels
        )
        assertEquals(GamepadFeedbackResolution.KeycapPulse("SPECIAL:UP"), pulse)

        val pill = resolveGamepadVisualFeedback(
            action = GamepadTerminalAction.ScrollTerminal(scrollUp = true, fastPage = false),
            isActionVisible = { false },
            scrollLabels = labels
        )
        assertTrue(pill is GamepadFeedbackResolution.CompactPill)

        assertTrue(
            isSideRailPulseMotionAllowed(
                animScale = 1f,
                powerSaveMode = false,
                lifecycleStarted = true,
                motionSuppressed = false
            )
        )
        assertFalse(
            isSideRailPulseMotionAllowed(
                animScale = 0f,
                powerSaveMode = false,
                lifecycleStarted = true,
                motionSuppressed = false
            )
        )
        assertFalse(
            isSideRailPulseMotionAllowed(
                animScale = 1f,
                powerSaveMode = true,
                lifecycleStarted = true,
                motionSuppressed = false
            )
        )
        assertFalse(
            isSideRailPulseMotionAllowed(
                animScale = 1f,
                powerSaveMode = false,
                lifecycleStarted = true,
                motionSuppressed = true
            )
        )
    }
}
