/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.ssh.HERDR_READER_DEFAULT_LINES
import dev.duoshell.app.ssh.HERDR_READER_MAX_OUTPUT_BYTES
import dev.duoshell.app.ssh.HERDR_READER_SSH_TIMEOUT_MS
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ssh.fetchHerdrReaderPayload
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteSpec
import kotlinx.coroutines.CancellationException

/**
 * Target focus exported by a remote `hc` / `herdr-core` pane via `OSC 1337;SetUserVar`.
 */
data class HerdrReaderFocus(
    val terminal: String,
    val session: String? = null
)

/**
 * Pure-KMP loader fetching plain `herdr-core` scrollback over [OutOfBandExecSession] with
 * local [TerminalEmulator] extraction fallback.
 */
object SharedBookReaderLoader {
    suspend fun tryLoadPlainRemote(
        focus: HerdrReaderFocus,
        fallbackTitle: String,
        execRemote: suspend (String) -> Result<String>,
        parseRemoteText: (
            rawText: String,
            title: String,
            sourceLabel: String,
            isAgent: Boolean?
        ) -> BookDocument = { rawText, docTitle, sourceLabel, isAgent ->
            BookReaderParser.parsePlainText(
                rawText = rawText,
                title = docTitle,
                sourceLabel = sourceLabel,
                contentKindHint = isAgent?.let {
                    if (it) BookContentKind.AGENT else BookContentKind.TERMINAL
                }
            )
        }
    ): BookDocument? = runCatching {
        fetchHerdrReaderPayload(
            target = focus.terminal,
            session = focus.session,
            lines = HERDR_READER_DEFAULT_LINES,
            execCommand = execRemote
        ).getOrNull()?.takeIf { it.rawText.isNotBlank() }?.let { payload ->
            parseRemoteText(
                payload.rawText,
                payload.title.ifBlank { fallbackTitle },
                "herdr-core",
                payload.isAgent
            )
        }
    }.onFailure { err ->
        if (err is CancellationException) throw err
    }.getOrNull()

    suspend fun loadForOutOfBandSession(
        oobSession: OutOfBandExecSession?,
        emulator: TerminalEmulator,
        focus: HerdrReaderFocus?,
        fallbackTitle: String,
        palette: TerminalPaletteSpec
    ): BookDocument {
        val sessionReady = oobSession != null && oobSession.canRunOutOfBandExec
        val focusReady = focus != null && focus.terminal.isNotBlank()
        val remoteDoc = if (sessionReady && focusReady) {
            tryLoadPlainRemote(
                focus = focus,
                fallbackTitle = fallbackTitle,
                execRemote = { command ->
                    oobSession.execOutOfBand(
                        command = command,
                        timeoutMs = HERDR_READER_SSH_TIMEOUT_MS,
                        maxOutputBytes = HERDR_READER_MAX_OUTPUT_BYTES
                    )
                }
            )
        } else {
            null
        }
        return remoteDoc ?: BookReaderParser.extractFromEmulator(
            emulator = emulator,
            sessionTitle = fallbackTitle,
            palette = palette
        )
    }
}
