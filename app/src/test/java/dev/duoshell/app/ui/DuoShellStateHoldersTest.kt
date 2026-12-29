/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.settings.resolvePixelOrbitOffsetPx
import dev.duoshell.app.ui.components.AuroraMotionState
import dev.duoshell.app.ui.components.KeyStrikeAnchorReport
import dev.duoshell.app.ui.voice.VoiceUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuoShellStateHoldersTest {
    @Test
    fun `oled screensaver toggles manually and dismisses on interaction`() {
        var nowMs = 1_000L
        val state = OledScreensaverState(
            clockMs = { nowMs },
            initialSettings = AppSettings.freshDefaults()
        )

        assertFalse(state.isScreensaverActive)
        assertFalse(state.isDeckDimmed)
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)

        state.toggleManualScreensaver()
        assertTrue(state.manualScreensaverActive)
        assertTrue(state.isScreensaverActive)
        assertEquals(IdleProtectionStage.SCREENSAVER, state.protectionStage)

        nowMs = 8_500L
        state.toggleManualScreensaver()
        assertFalse(state.manualScreensaverActive)
        assertFalse(state.isScreensaverActive)
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)
        assertEquals(8_500L, state.lastInteractionRealtimeMs)
        assertEquals(0L, state.idleElapsedMs)

        state.activateManualScreensaver()
        assertTrue(state.isScreensaverActive)
        nowMs = 12_000L
        state.dismissScreensaver()
        assertFalse(state.manualScreensaverActive)
        assertFalse(state.isScreensaverActive)
        assertEquals(12_000L, state.lastInteractionRealtimeMs)
    }

    @Test
    fun `oled screensaver advances through auto dim and screensaver on idle ticks`() {
        var nowMs = 10_000L
        val settings = AppSettings.freshDefaults().copy(
            deckAutoDimSeconds = 30,
            oledScreensaverSeconds = 60,
            pixelOrbitEnabled = true,
            layoutUnlocked = false
        )
        val state = OledScreensaverState(
            clockMs = { nowMs },
            initialSettings = settings
        )

        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)

        nowMs = 40_000L
        state.tickIdleCheck()
        assertEquals(30_000L, state.idleElapsedMs)
        assertTrue(state.isDeckDimmed)
        assertFalse(state.isScreensaverActive)
        assertEquals(IdleProtectionStage.DECK_DIMMED, state.protectionStage)

        nowMs = 70_000L
        state.tickIdleCheck()
        assertEquals(60_000L, state.idleElapsedMs)
        assertFalse(state.isDeckDimmed)
        assertTrue(state.isScreensaverActive)
        assertEquals(IdleProtectionStage.SCREENSAVER, state.protectionStage)

        nowMs = 71_000L
        state.recordUserInteraction()
        assertEquals(0L, state.idleElapsedMs)
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)
    }

    @Test
    fun `oled screensaver clears manual mode on modal and resets idle timer on modal dismiss`() {
        var nowMs = 1_000L
        val settings = AppSettings.freshDefaults().copy(
            deckAutoDimSeconds = 30,
            oledScreensaverSeconds = 60
        )
        val state = OledScreensaverState(
            clockMs = { nowMs },
            initialSettings = settings
        )

        state.activateManualScreensaver()
        assertTrue(state.isScreensaverActive)

        nowMs = 45_000L
        state.onModalOrVoiceActiveChanged(active = true)
        state.syncSettings(settings, modalOrVoiceActive = true)
        assertFalse(state.manualScreensaverActive)
        assertFalse(state.isScreensaverActive)
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)

        nowMs = 90_000L
        state.syncSettings(settings, modalOrVoiceActive = false)
        state.onModalOrVoiceActiveChanged(active = false)
        assertEquals(90_000L, state.lastInteractionRealtimeMs)
        assertEquals(0L, state.idleElapsedMs)
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)
    }

    @Test
    fun `oled pixel orbit wraps across cycle and suppresses when locked off or screensaver active`() {
        var nowMs = 5_000L
        val settings = AppSettings.freshDefaults().copy(
            pixelOrbitEnabled = true,
            layoutUnlocked = false
        )
        val state = OledScreensaverState(
            clockMs = { nowMs },
            initialSettings = settings
        )

        assertEquals(
            resolvePixelOrbitOffsetPx(
                enabled = true,
                layoutUnlocked = false,
                screensaverActive = false,
                step = 0
            ),
            state.orbitOffsetPx
        )

        repeat(12) { idx ->
            state.advancePixelOrbitStep()
            assertEquals((idx + 1) % 12, state.pixelOrbitStep)
        }
        assertEquals(0, state.pixelOrbitStep)

        state.advancePixelOrbitStep()
        assertEquals(1, state.pixelOrbitStep)
        assertEquals(
            resolvePixelOrbitOffsetPx(
                enabled = true,
                layoutUnlocked = false,
                screensaverActive = false,
                step = 1
            ),
            state.orbitOffsetPx
        )

        state.activateManualScreensaver()
        assertEquals(0f to 0f, state.orbitOffsetPx)

        state.dismissScreensaver()
        assertNotEquals(0f to 0f, state.orbitOffsetPx)

        state.syncSettings(settings.copy(layoutUnlocked = true), modalOrVoiceActive = false)
        assertEquals(0f to 0f, state.orbitOffsetPx)

        state.syncSettings(
            settings.copy(pixelOrbitEnabled = false, layoutUnlocked = false),
            modalOrVoiceActive = false
        )
        assertEquals(0f to 0f, state.orbitOffsetPx)
    }

    @Test
    fun `dialog state tracks modal flags and dismissAll resets all`() {
        val dialogState = DuoShellDialogState()

        assertFalse(dialogState.hasOpenModal)

        dialogState.openHostDialog()
        assertTrue(dialogState.showHostDialog)
        assertTrue(dialogState.hasOpenModal)

        dialogState.dismissHostDialog()
        assertFalse(dialogState.showHostDialog)
        assertFalse(dialogState.hasOpenModal)

        dialogState.openSettingsDialog()
        dialogState.openExpandedWhiteboard()
        dialogState.openExpandedHerdrBoard()
        assertTrue(dialogState.showSettingsDialog)
        assertTrue(dialogState.showExpandedWhiteboard)
        assertTrue(dialogState.showExpandedHerdrBoard)
        assertTrue(dialogState.hasOpenModal)

        dialogState.dismissExpandedHerdrBoard()
        assertFalse(dialogState.showExpandedHerdrBoard)
        assertTrue(dialogState.hasOpenModal)

        dialogState.openExpandedHerdrBoard()
        dialogState.dismissAllDialogs()
        assertFalse(dialogState.showHostDialog)
        assertFalse(dialogState.showSettingsDialog)
        assertFalse(dialogState.showExpandedWhiteboard)
        assertFalse(dialogState.showExpandedHerdrBoard)
        assertFalse(dialogState.hasOpenModal)
    }

    @Test
    fun `dialog state manages session close arming and pruning`() {
        val dialogState = DuoShellDialogState()

        dialogState.resolveCloseArmedSession(
            targetSessionId = "sandbox-1",
            isSandbox = true,
            isLongPress = true
        )
        assertNull(dialogState.closeArmedSessionId)

        dialogState.resolveCloseArmedSession(
            targetSessionId = "ssh-1",
            isSandbox = false,
            isLongPress = true
        )
        assertEquals("ssh-1", dialogState.closeArmedSessionId)

        dialogState.resolveCloseArmedSession(
            targetSessionId = "ssh-2",
            isSandbox = false,
            isLongPress = true
        )
        assertEquals("ssh-2", dialogState.closeArmedSessionId)

        dialogState.pruneCloseArmedSession(setOf("ssh-1", "ssh-2"))
        assertEquals("ssh-2", dialogState.closeArmedSessionId)

        dialogState.pruneCloseArmedSession(setOf("ssh-1"))
        assertNull(dialogState.closeArmedSessionId)

        dialogState.resolveCloseArmedSession(
            targetSessionId = "ssh-1",
            isSandbox = false,
            isLongPress = true
        )
        assertEquals("ssh-1", dialogState.closeArmedSessionId)

        dialogState.clearCloseArmedSession()
        assertNull(dialogState.closeArmedSessionId)
    }

    @Test
    fun `voice input ui state handles permission and listening transitions`() {
        val backingState = mutableStateOf(VoiceUiState())
        var permitted = false
        var startCount = 0
        var stopCount = 0
        var requestCount = 0

        val voiceState = VoiceInputUiState(
            voiceUiState = backingState,
            hasAudioPermission = { permitted },
            onStartListening = { startCount++ },
            onStopListening = { stopCount++ },
            onRequestPermission = { requestCount++ }
        )

        voiceState.toggleOrRequestPermission()
        assertEquals(1, requestCount)
        assertEquals(0, startCount)

        voiceState.startOrRequestPermission()
        assertEquals(2, requestCount)

        voiceState.onPermissionResult(granted = false)
        assertEquals(0, startCount)

        voiceState.onPermissionResult(granted = true)
        assertEquals(1, startCount)

        permitted = true
        voiceState.toggleOrRequestPermission()
        assertEquals(2, startCount)

        backingState.value = VoiceUiState(isListening = true, partialText = "ls", errorHint = "")
        assertTrue(voiceState.isListening)
        assertEquals("ls", voiceState.partialText)

        voiceState.toggleOrRequestPermission()
        assertEquals(1, stopCount)

        voiceState.stopListening()
        assertEquals(2, stopCount)

        backingState.value = VoiceUiState(isListening = false, partialText = "", errorHint = "err")
        voiceState.stopListening()
        assertEquals(2, stopCount)
        assertEquals("err", voiceState.errorHint)
    }

    @Test
    fun `aurora strike state increments sequence marks interaction and suppresses energy`() {
        var marked = 0
        val motion = AuroraMotionState(initialPhase = 1.25f).apply {
            energy = 0.8f
        }
        val aurora = AuroraStrikeState(
            initialMotionState = motion,
            onMarkInteraction = { marked++ }
        )

        assertEquals(0, aurora.strikeSeq)
        assertEquals(1.25f, aurora.phaseRad, 0.0001f)
        assertEquals(0.8f, aurora.effectiveEnergy(suppressed = false), 0.0001f)
        assertEquals(0f, aurora.effectiveEnergy(suppressed = true), 0.0001f)

        aurora.strike()
        assertEquals(1, marked)
        assertEquals(1, aurora.strikeSeq)
    }

    @Test
    fun `overlay anchor state translates root coordinates and marks key strike`() {
        var marked = 0
        val anchorState = DeckOverlayAnchorState(
            onMarkInteraction = { marked++ }
        )

        anchorState.updateRootPosition(Offset(20f, 50f))
        anchorState.updateTerminalPaneBounds(Offset(120f, 90f), widthPx = 640)
        assertEquals(100, anchorState.terminalPaneLeftPx)
        assertEquals(40, anchorState.terminalPaneTopPx)
        assertEquals(640, anchorState.terminalPaneWidthPx)

        anchorState.reportKeyStrikeAnchor(
            KeyStrikeAnchorReport(
                anchorRootX = 220f,
                keyTopRootY = 450f,
                keyBottomRootY = 510f
            )
        )
        assertEquals(1, marked)
        assertEquals(1L, anchorState.strikeCounter)
        val strikeAnchor = anchorState.fingerStrikeAnchor
        assertNotNull(strikeAnchor)
        assertEquals(200f, strikeAnchor!!.anchorXPx, 0.0001f)
        assertEquals(400f, strikeAnchor.keyTopYPx, 0.0001f)
        assertEquals(460f, strikeAnchor.keyBottomYPx, 0.0001f)
        assertEquals(1L, strikeAnchor.strikeSeq)
    }

    @Test
    fun `telemetry slot visibility reflects hand mode and bay settings`() {
        val base = AppSettings.freshDefaults()

        assertFalse(
            isTelemetrySlotVisible(
                base.copy(
                    handMode = DeckHandMode.SPLIT,
                    leftSplitBayModule = DeckBayModule.TELEMETRY,
                    primaryBayModule = DeckBayModule.WHITEBOARD,
                    streamlinedDualBayEnabled = false
                )
            )
        )
        assertTrue(
            isTelemetrySlotVisible(
                base.copy(
                    handMode = DeckHandMode.SPLIT,
                    leftSplitBayModule = DeckBayModule.TELEMETRY,
                    primaryBayModule = DeckBayModule.WHITEBOARD,
                    streamlinedDualBayEnabled = true
                )
            )
        )
        assertTrue(
            isTelemetrySlotVisible(
                base.copy(
                    handMode = DeckHandMode.SPLIT,
                    deckLayoutStyle = DeckLayoutStyle.CLASSIC,
                    leftSplitBayModule = DeckBayModule.TELEMETRY,
                    primaryBayModule = DeckBayModule.WHITEBOARD
                )
            )
        )
        assertFalse(
            isTelemetrySlotVisible(
                base.copy(
                    handMode = DeckHandMode.SPLIT,
                    leftSplitBayModule = DeckBayModule.NONE,
                    primaryBayModule = DeckBayModule.WHITEBOARD,
                    streamlinedDualBayEnabled = true
                )
            )
        )
        assertFalse(
            isTelemetrySlotVisible(
                base.copy(
                    handMode = DeckHandMode.RIGHT_ONE_HANDED,
                    leftSplitBayModule = DeckBayModule.TELEMETRY,
                    primaryBayModule = DeckBayModule.WHITEBOARD,
                    streamlinedDualBayEnabled = true
                )
            )
        )
        assertTrue(
            isTelemetrySlotVisible(
                base.copy(
                    handMode = DeckHandMode.LEFT_ONE_HANDED,
                    primaryBayModule = DeckBayModule.TELEMETRY
                )
            )
        )
    }

    @Test
    fun `live board slot visibility reflects hand mode and bay settings`() {
        val base = AppSettings.freshDefaults()

        assertFalse(
            isLiveBoardSlotVisible(
                base.copy(
                    handMode = DeckHandMode.SPLIT,
                    leftSplitBayModule = DeckBayModule.LIVE_BOARD,
                    primaryBayModule = DeckBayModule.WHITEBOARD,
                    streamlinedDualBayEnabled = false
                )
            )
        )
        assertTrue(
            isLiveBoardSlotVisible(
                base.copy(
                    handMode = DeckHandMode.SPLIT,
                    leftSplitBayModule = DeckBayModule.LIVE_BOARD,
                    primaryBayModule = DeckBayModule.WHITEBOARD,
                    streamlinedDualBayEnabled = true
                )
            )
        )
        assertTrue(
            isLiveBoardSlotVisible(
                base.copy(
                    handMode = DeckHandMode.SPLIT,
                    deckLayoutStyle = DeckLayoutStyle.CLASSIC,
                    leftSplitBayModule = DeckBayModule.LIVE_BOARD,
                    primaryBayModule = DeckBayModule.WHITEBOARD
                )
            )
        )
        assertTrue(
            isLiveBoardSlotVisible(
                base.copy(
                    handMode = DeckHandMode.SPLIT,
                    leftSplitBayModule = DeckBayModule.TELEMETRY,
                    primaryBayModule = DeckBayModule.LIVE_BOARD
                )
            )
        )
        assertFalse(
            isLiveBoardSlotVisible(
                base.copy(
                    handMode = DeckHandMode.RIGHT_ONE_HANDED,
                    leftSplitBayModule = DeckBayModule.LIVE_BOARD,
                    primaryBayModule = DeckBayModule.WHITEBOARD,
                    streamlinedDualBayEnabled = true
                )
            )
        )
        assertTrue(
            isLiveBoardSlotVisible(
                base.copy(
                    handMode = DeckHandMode.RIGHT_ONE_HANDED,
                    primaryBayModule = DeckBayModule.LIVE_BOARD
                )
            )
        )
    }

    @Test
    fun `anchor state resolves normalized strike x across split and one-handed modes`() {
        val anchors = DeckOverlayAnchorState()
        anchors.updateRootPosition(Offset(20f, 10f), widthPx = 1000)
        anchors.updateTerminalPaneBounds(Offset(320f, 10f), widthPx = 400)

        assertNull(anchors.resolveNormalizedStrikeX(DeckHandMode.SPLIT))

        // Strike at root x=120 -> localX=100 -> 0.1f in split, 0.333f in left one-handed
        anchors.reportKeyStrikeAnchor(
            KeyStrikeAnchorReport(anchorRootX = 120f, keyTopRootY = 200f, keyBottomRootY = 260f)
        )
        assertEquals(0.10f, anchors.resolveNormalizedStrikeX(DeckHandMode.SPLIT)!!, 1e-3f)
        assertEquals(100f / 300f, anchors.resolveNormalizedStrikeX(DeckHandMode.LEFT_ONE_HANDED)!!, 1e-3f)

        // Strike on right deck (start = 300 + 400 = 700, width = 300): localX = 870 -> (870 - 700)/300
        anchors.reportKeyStrikeAnchor(
            KeyStrikeAnchorReport(anchorRootX = 890f, keyTopRootY = 200f, keyBottomRootY = 260f)
        )
        assertEquals(170f / 300f, anchors.resolveNormalizedStrikeX(DeckHandMode.RIGHT_ONE_HANDED)!!, 1e-3f)

        // Unmeasured dimensions degrade safely to null
        anchors.updateRootPosition(Offset.Zero, widthPx = 0)
        anchors.updateTerminalPaneBounds(Offset.Zero, widthPx = 0)
        assertNull(anchors.resolveNormalizedStrikeX(DeckHandMode.SPLIT))
        assertNull(anchors.resolveNormalizedStrikeX(DeckHandMode.LEFT_ONE_HANDED))
        assertNull(anchors.resolveNormalizedStrikeX(DeckHandMode.RIGHT_ONE_HANDED))
    }
}
