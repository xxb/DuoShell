/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.asOutOfBandExecSession
import dev.duoshell.app.ui.i18n.LocalAppStrings

/**
 * Android lifecycle overload delegating to shared [isHerdrBoardPollingEnabled].
 */
internal fun isHerdrBoardPollingEnabled(
    isLiveBoardVisible: Boolean,
    protectionStage: IdleProtectionStage,
    lifecycleState: Lifecycle.State
): Boolean = isHerdrBoardPollingEnabled(
    isLiveBoardVisible = isLiveBoardVisible,
    protectionStage = protectionStage,
    isUiStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
)

@Composable
fun HerdrBoardPollingEffect(
    boardState: HerdrBoardState,
    activeSession: ShellSession?,
    activeSessionIds: Set<String>,
    config: HerdrBoardPollingConfig
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val oobSession = remember(activeSession) { activeSession?.asOutOfBandExecSession() }
    SharedHerdrBoardPollingEffect(
        boardState = boardState,
        activeSession = oobSession,
        activeSessionIds = activeSessionIds,
        config = config.copy(isUiStarted = lifecycleState.isAtLeast(Lifecycle.State.STARTED))
    )
}

@Composable
fun HerdrBoardPanel(
    boardState: HerdrBoardState,
    activeSession: ShellSession?,
    callbacks: HerdrBoardPanelCallbacks,
    modifier: Modifier = Modifier,
    strings: HerdrBoardStrings = LocalAppStrings.current.overlays.toHerdrBoardStrings()
) {
    val oobSession = remember(activeSession) { activeSession?.asOutOfBandExecSession() }
    SharedHerdrBoardPanel(
        boardState = boardState,
        activeSession = oobSession,
        callbacks = callbacks,
        modifier = modifier,
        strings = strings
    )
}

@Composable
fun ExpandedHerdrBoardModal(
    boardState: HerdrBoardState,
    activeSession: ShellSession?,
    callbacks: HerdrBoardModalCallbacks,
    strings: HerdrBoardStrings = LocalAppStrings.current.overlays.toHerdrBoardStrings()
) {
    val oobSession = remember(activeSession) { activeSession?.asOutOfBandExecSession() }
    SharedExpandedHerdrBoardModal(
        boardState = boardState,
        activeSession = oobSession,
        callbacks = callbacks,
        strings = strings
    )
}
