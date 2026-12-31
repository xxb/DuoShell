/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.MAX_TERMINAL_FONT_SIZE_SP
import dev.duoshell.app.settings.MIN_TERMINAL_FONT_SIZE_SP
import dev.duoshell.app.settings.sanitizeHerdrBoardLockedFontSizeSp
import dev.duoshell.app.ssh.HerdrBoardSnapshot

data class ResolvedTerminalFontSize(
    val fontSizeSp: Float,
    val isBoardLocked: Boolean
)

private fun matchesSnapshotEntry(
    cleanFocused: String,
    effectiveTarget: String,
    boardSnapshot: HerdrBoardSnapshot?
): Boolean {
    if (boardSnapshot == null) return false
    val resolvedAddr = boardSnapshot.targetAddress.trim()
    val lookupKey = resolvedAddr.ifEmpty { effectiveTarget }
    val entry = boardSnapshot.terminals.firstOrNull {
        it.address == lookupKey || (it.name.isNotBlank() && it.name == lookupKey)
    }
    return (resolvedAddr.isNotEmpty() && cleanFocused == resolvedAddr) ||
        (entry != null && (cleanFocused == entry.address || (entry.name.isNotBlank() && cleanFocused == entry.name)))
}

fun isFocusedHerdrTerminalBoardTarget(
    focusedHerdrTerminal: String?,
    configuredTarget: String,
    boardSnapshot: HerdrBoardSnapshot?
): Boolean {
    val cleanFocused = focusedHerdrTerminal?.trim().orEmpty()
    val cleanConfigured = configuredTarget.trim()
    if (cleanFocused.isEmpty() || cleanConfigured.isEmpty()) return false
    return cleanFocused == cleanConfigured || matchesSnapshotEntry(cleanFocused, cleanConfigured, boardSnapshot)
}

fun resolveEffectiveTerminalFontSize(
    settings: AppSettings,
    focusedHerdrTerminal: String?,
    boardSnapshot: HerdrBoardSnapshot?
): ResolvedTerminalFontSize {
    val lockedSp = sanitizeHerdrBoardLockedFontSizeSp(settings.herdrBoardLockedFontSizeSp)
    return if (lockedSp > 0f &&
        isFocusedHerdrTerminalBoardTarget(focusedHerdrTerminal, settings.herdrBoardTarget, boardSnapshot)
    ) {
        ResolvedTerminalFontSize(fontSizeSp = lockedSp, isBoardLocked = true)
    } else {
        val globalSp = settings.terminalFontSizeSp.coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
        ResolvedTerminalFontSize(fontSizeSp = globalSp, isBoardLocked = false)
    }
}

private fun matchesSelectedBoardTarget(
    focusedHerdrTerminal: String?,
    cleanTarget: String,
    boardSnapshot: HerdrBoardSnapshot?
): Boolean {
    val cleanFocused = focusedHerdrTerminal?.trim().orEmpty()
    if (cleanFocused.isEmpty() || cleanTarget.isEmpty()) return false
    val entry = boardSnapshot?.terminals?.firstOrNull {
        it.address == cleanTarget || (it.name.isNotBlank() && it.name == cleanTarget)
    }
    return cleanFocused == cleanTarget ||
        (entry != null && (cleanFocused == entry.address || (entry.name.isNotBlank() && cleanFocused == entry.name)))
}

fun applySelectHerdrBoardTargetSettings(
    current: AppSettings,
    targetAddress: String,
    targetHint: String,
    focusedHerdrTerminal: String?,
    currentBoardSnapshot: HerdrBoardSnapshot?
): AppSettings {
    val cleanTarget = targetAddress.trim()
    val cleanHint = targetHint.trim()
    val existingLocked = sanitizeHerdrBoardLockedFontSizeSp(current.herdrBoardLockedFontSizeSp)
    return when {
        cleanTarget.isEmpty() -> current.copy(
            herdrBoardTarget = "",
            herdrBoardHint = "",
            herdrBoardLockedFontSizeSp = 0f
        )
        cleanTarget == current.herdrBoardTarget.trim() && existingLocked > 0f ->
            current.copy(herdrBoardTarget = cleanTarget, herdrBoardHint = cleanHint)
        else -> {
            val focusedMatchesNew = matchesSelectedBoardTarget(focusedHerdrTerminal, cleanTarget, currentBoardSnapshot)
            val lockedSp = if (focusedMatchesNew) {
                resolveEffectiveTerminalFontSize(current, focusedHerdrTerminal, currentBoardSnapshot).fontSizeSp
            } else {
                current.terminalFontSizeSp.coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
            }
            current.copy(
                herdrBoardTarget = cleanTarget,
                herdrBoardHint = cleanHint,
                herdrBoardLockedFontSizeSp = sanitizeHerdrBoardLockedFontSizeSp(lockedSp)
            )
        }
    }
}

fun applyActiveTerminalFontSizeUpdate(
    current: AppSettings,
    nextSp: Float,
    focusedHerdrTerminal: String?,
    boardSnapshot: HerdrBoardSnapshot?
): Pair<AppSettings, ResolvedTerminalFontSize> {
    val safeNext = if (nextSp.isFinite()) {
        nextSp.coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
    } else {
        current.terminalFontSizeSp.coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
    }
    return if (isFocusedHerdrTerminalBoardTarget(focusedHerdrTerminal, current.herdrBoardTarget, boardSnapshot)) {
        current.copy(herdrBoardLockedFontSizeSp = safeNext) to
            ResolvedTerminalFontSize(fontSizeSp = safeNext, isBoardLocked = true)
    } else {
        current.copy(terminalFontSizeSp = safeNext) to
            ResolvedTerminalFontSize(fontSizeSp = safeNext, isBoardLocked = false)
    }
}

fun stepActiveTerminalFontSize(
    current: AppSettings,
    deltaSp: Float,
    focusedHerdrTerminal: String?,
    boardSnapshot: HerdrBoardSnapshot?
): Pair<AppSettings, ResolvedTerminalFontSize> {
    val currentResolved = resolveEffectiveTerminalFontSize(current, focusedHerdrTerminal, boardSnapshot)
    return applyActiveTerminalFontSizeUpdate(
        current = current,
        nextSp = currentResolved.fontSizeSp + deltaSp,
        focusedHerdrTerminal = focusedHerdrTerminal,
        boardSnapshot = boardSnapshot
    )
}
