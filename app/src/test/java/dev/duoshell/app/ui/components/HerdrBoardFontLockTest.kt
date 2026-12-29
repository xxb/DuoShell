/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ssh.HerdrBoardSnapshot
import dev.duoshell.app.ssh.HerdrTerminalEntry
import dev.duoshell.app.ssh.ShellSession
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HerdrBoardFontLockTest {

    private fun osc1337SetUserVar(key: String, value: String): String {
        val b64 = Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
        return "\u001B]1337;SetUserVar=$key=$b64\u0007"
    }

    private fun terminalEntry(address: String, name: String = "", title: String = ""): HerdrTerminalEntry =
        HerdrTerminalEntry(
            address = address,
            name = name,
            title = title,
            cwd = "/home/xxb",
            agent = "zsh",
            state = "live",
            status = null,
            fgName = title
        )

    private fun sampleSnapshot(
        targetAddress: String,
        terminals: List<HerdrTerminalEntry> = listOf(
            terminalEntry(address = "t5m", name = "btop-pane", title = "btop"),
            terminalEntry(address = "t5n", name = "watcher", title = "watch-progress")
        )
    ): HerdrBoardSnapshot = HerdrBoardSnapshot(
        sessionId = "s-1",
        targetAddress = targetAddress,
        targetHint = titleHintFor(targetAddress, terminals),
        targetLabel = targetAddress,
        terminals = terminals,
        rawText = "",
        compactLines = emptyList(),
        dedupKey = "",
        sampledAtMs = 1_000L
    )

    private fun titleHintFor(targetAddress: String, terminals: List<HerdrTerminalEntry>): String =
        terminals.firstOrNull { it.address == targetAddress }?.let { it.name.ifBlank { it.title } }.orEmpty()

    @Test
    fun shellSessionTracksHerdrTerminalAndSessionReactivelyAcrossSetAndClear() {
        val session = ShellSession(id = "s-reactive", initialTitle = "ssh", isSandbox = false)
        assertNull(session.herdrTerminalState.value)
        assertNull(session.herdrSessionState.value)

        session.emulator.processText(osc1337SetUserVar("herdr_terminal", "  t5m "))
        session.emulator.processText(osc1337SetUserVar("herdr_session", " dev-work "))
        assertEquals("t5m", session.herdrTerminalState.value)
        assertEquals("t5m", session.herdrTerminal)
        assertEquals("dev-work", session.herdrSessionState.value)

        // Switching inside herdr updates active pane ID immediately
        session.emulator.processText(osc1337SetUserVar("herdr_terminal", "t5n"))
        assertEquals("t5n", session.herdrTerminalState.value)

        // Exiting herdr clears user vars to null
        session.clearRemoteUserVars()
        assertNull(session.herdrTerminalState.value)
        assertNull(session.herdrSessionState.value)
    }

    @Test
    fun flow1ShrinkBtopBeforePinningKeepsBtopSmallWhenEnlargingOtherTabs() {
        val btopSnapshot = sampleSnapshot("t5m")
        // 1. User shrinks font to 10sp on btop tab t5m
        var settings = AppSettings.freshDefaults().copy(terminalFontSizeSp = 10f)
        // 2. User pins t5m to Live Board -> silently locks 10sp
        settings = applySelectHerdrBoardTargetSettings(
            current = settings,
            targetAddress = "t5m",
            targetHint = "btop",
            focusedHerdrTerminal = "t5m",
            currentBoardSnapshot = btopSnapshot
        )
        assertEquals("t5m", settings.herdrBoardTarget)
        assertEquals(10f, settings.herdrBoardLockedFontSizeSp, 0.001f)

        // 3. Switch to claude tab t5x and zoom up to 15sp -> only global terminalFontSizeSp changes
        val (enlarged, claudeResolved) = applyActiveTerminalFontSizeUpdate(
            current = settings,
            nextSp = 15f,
            focusedHerdrTerminal = "t5x",
            boardSnapshot = btopSnapshot
        )
        settings = enlarged
        assertFalse(claudeResolved.isBoardLocked)
        assertEquals(15f, settings.terminalFontSizeSp, 0.001f)
        assertEquals(10f, settings.herdrBoardLockedFontSizeSp, 0.001f)

        // 4. Switch back to btop t5m -> auto-restores locked 10sp
        val backOnBtop = resolveEffectiveTerminalFontSize(settings, "t5m", btopSnapshot)
        assertTrue(backOnBtop.isBoardLocked)
        assertEquals(10f, backOnBtop.fontSizeSp, 0.001f)

        // 5. Switch away to shell (null or other tab) -> auto-restores 15sp
        assertEquals(15f, resolveEffectiveTerminalFontSize(settings, "t5x", btopSnapshot).fontSizeSp, 0.001f)
        assertEquals(15f, resolveEffectiveTerminalFontSize(settings, null, btopSnapshot).fontSizeSp, 0.001f)
    }

    @Test
    fun flow2PinFirstThenShrinkOnBoardTabLeavesGlobalUnchanged() {
        val btopSnapshot = sampleSnapshot("t5m")
        var settings = AppSettings.freshDefaults().copy(terminalFontSizeSp = 15f)
        settings = applySelectHerdrBoardTargetSettings(
            current = settings,
            targetAddress = "t5m",
            targetHint = "btop",
            focusedHerdrTerminal = "t5m",
            currentBoardSnapshot = btopSnapshot
        )
        assertEquals(15f, settings.herdrBoardLockedFontSizeSp, 0.001f)

        // Adjust down while standing on btop -> updates only locked size
        val (updated, resolved) = applyActiveTerminalFontSizeUpdate(
            current = settings,
            nextSp = 10f,
            focusedHerdrTerminal = "t5m",
            boardSnapshot = btopSnapshot
        )
        assertTrue(resolved.isBoardLocked)
        assertEquals(10f, updated.herdrBoardLockedFontSizeSp, 0.001f)
        assertEquals(15f, updated.terminalFontSizeSp, 0.001f)
        assertEquals(15f, resolveEffectiveTerminalFontSize(updated, "t5x", btopSnapshot).fontSizeSp, 0.001f)
    }

    @Test
    fun flow3RightStickStepUpdatesLockedOrGlobalDependingOnFocusedTarget() {
        val snap = sampleSnapshot("t5m")
        val settings = AppSettings.freshDefaults().copy(
            terminalFontSizeSp = 16f,
            herdrBoardTarget = "t5m",
            herdrBoardLockedFontSizeSp = 11f
        )

        // Standing on btop t5m: -1sp updates 11 -> 10sp locked, leaves 16sp global alone
        val (afterBtopStep, btopStepRes) = stepActiveTerminalFontSize(settings, -1f, "t5m", snap)
        assertTrue(btopStepRes.isBoardLocked)
        assertEquals(10f, btopStepRes.fontSizeSp, 0.001f)
        assertEquals(10f, afterBtopStep.herdrBoardLockedFontSizeSp, 0.001f)
        assertEquals(16f, afterBtopStep.terminalFontSizeSp, 0.001f)

        // Standing on claude t5x: +2sp updates 16 -> 18sp global, leaves 10sp locked alone
        val (afterClaudeStep, claudeStepRes) = stepActiveTerminalFontSize(afterBtopStep, +2f, "t5x", snap)
        assertFalse(claudeStepRes.isBoardLocked)
        assertEquals(18f, claudeStepRes.fontSizeSp, 0.001f)
        assertEquals(18f, afterClaudeStep.terminalFontSizeSp, 0.001f)
        assertEquals(10f, afterClaudeStep.herdrBoardLockedFontSizeSp, 0.001f)
    }

    @Test
    fun flow4ChangingOrClearingBoardTargetRestoresOldTargetAndDoesNotLeakOldLockedFont() {
        val snap = sampleSnapshot("t5m")
        val pinnedBtop = AppSettings.freshDefaults().copy(
            terminalFontSizeSp = 15f,
            herdrBoardTarget = "t5m",
            herdrBoardHint = "btop",
            herdrBoardLockedFontSizeSp = 10f
        )

        // Switch board target to t5n WHILE still standing on old btop tab t5m
        val switchedWhileOnOld = applySelectHerdrBoardTargetSettings(
            current = pinnedBtop,
            targetAddress = "t5n",
            targetHint = "watcher",
            focusedHerdrTerminal = "t5m",
            currentBoardSnapshot = snap
        )
        assertEquals("t5n", switchedWhileOnOld.herdrBoardTarget)
        // Must lock global 15sp (NOT old btop's 10sp) for t5n
        assertEquals(15f, switchedWhileOnOld.herdrBoardLockedFontSizeSp, 0.001f)
        // Old btop tab t5m immediately returns to global 15sp
        val btopNow = resolveEffectiveTerminalFontSize(switchedWhileOnOld, "t5m", sampleSnapshot("t5n"))
        assertFalse(btopNow.isBoardLocked)
        assertEquals(15f, btopNow.fontSizeSp, 0.001f)

        // Re-tapping already-pinned target from another tab preserves its locked size
        val retappedSame = applySelectHerdrBoardTargetSettings(
            current = pinnedBtop,
            targetAddress = "t5m",
            targetHint = "btop-pane",
            focusedHerdrTerminal = "t5x",
            currentBoardSnapshot = snap
        )
        assertEquals(10f, retappedSame.herdrBoardLockedFontSizeSp, 0.001f)

        // Clearing target resets locked size to 0
        val cleared = applySelectHerdrBoardTargetSettings(
            current = pinnedBtop,
            targetAddress = "",
            targetHint = "",
            focusedHerdrTerminal = "t5m",
            currentBoardSnapshot = snap
        )
        assertEquals(0f, cleared.herdrBoardLockedFontSizeSp, 0.001f)
        assertFalse(resolveEffectiveTerminalFontSize(cleared, "t5m", snap).isBoardLocked)
    }

    @Test
    fun handlesReboundTargetNamesCollapsedBayAndBlankConfiguration() {
        val snap = sampleSnapshot("t6r")
        // Configured target was name "btop-pane" -> snapshot entry maps name<->address
        val settingsByName = AppSettings.freshDefaults().copy(
            terminalFontSizeSp = 15f,
            herdrBoardTarget = "btop-pane",
            herdrBoardLockedFontSizeSp = 10.5f
        )
        val snapWithNewTarget = snap.copy(targetAddress = "t5m")
        val resolvedViaName = resolveEffectiveTerminalFontSize(settingsByName, "t5m", snapWithNewTarget)
        assertTrue(resolvedViaName.isBoardLocked)
        assertEquals(10.5f, resolvedViaName.fontSizeSp, 0.001f)

        // Restarted target: configuredTarget = old address t5m, snapshot rebound to t6r
        val settingsRebound = AppSettings.freshDefaults().copy(
            terminalFontSizeSp = 15f,
            herdrBoardTarget = "t5m",
            herdrBoardLockedFontSizeSp = 10.5f
        )
        val resolvedRebound = resolveEffectiveTerminalFontSize(settingsRebound, "t6r", snap)
        assertTrue(resolvedRebound.isBoardLocked)
        assertEquals(10.5f, resolvedRebound.fontSizeSp, 0.001f)

        // Works even when Live Board bay is collapsed (boardSnapshot == null)
        val resolvedCollapsed = resolveEffectiveTerminalFontSize(settingsRebound, "t5m", null)
        assertTrue(resolvedCollapsed.isBoardLocked)
        assertEquals(10.5f, resolvedCollapsed.fontSizeSp, 0.001f)

        // Blank configuredTarget never locks any pane even if lockedFontSize > 0
        val blankTargetSettings = AppSettings.freshDefaults().copy(
            terminalFontSizeSp = 15f,
            herdrBoardTarget = "",
            herdrBoardLockedFontSizeSp = 10f
        )
        assertFalse(resolveEffectiveTerminalFontSize(blankTargetSettings, "t5m", snap).isBoardLocked)
        assertEquals(15f, resolveEffectiveTerminalFontSize(blankTargetSettings, "t5m", snap).fontSizeSp, 0.001f)
    }
}
