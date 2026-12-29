/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.ssh.BidirectionalExecChannel
import dev.duoshell.app.ssh.HERDR_READER_DEFAULT_LINES
import dev.duoshell.app.ssh.HERDR_READER_MAX_OUTPUT_BYTES
import dev.duoshell.app.ssh.HERDR_READER_SSH_TIMEOUT_MS
import dev.duoshell.app.ssh.HerdrStyledFetchOptions
import dev.duoshell.app.ssh.HerdrStyledHistoryPayload
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.fetchHerdrReaderPayload
import dev.duoshell.app.ssh.fetchHerdrStyledHistory
import dev.duoshell.terminal.TerminalPaletteSpec
import kotlinx.coroutines.CancellationException

/**
 * Target focus exported by a remote `hc` / `herdr-core` pane via `OSC 1337;SetUserVar`.
 */
internal data class HerdrReaderFocus(
    val terminal: String,
    val session: String? = null
)

internal data class BookReaderRemoteHandlers(
    val execRemote: (suspend (String) -> Result<String>)?,
    val runInteractive: (
        suspend (
            command: String,
            timeoutMs: Long,
            block: suspend (BidirectionalExecChannel) -> Result<HerdrStyledHistoryPayload>
        ) -> Result<HerdrStyledHistoryPayload>
    )? = null,
    val parseStyledStream: (
        payload: HerdrStyledHistoryPayload,
        title: String
    ) -> BookDocument? = { payload, docTitle ->
        BookReaderParser.parseStyledAnsiStream(
            ansiBytes = payload.ansiBytes,
            cols = payload.cols,
            rows = payload.rows,
            title = docTitle,
            contentKindHint = payload.isAgent?.let {
                if (it) BookContentKind.AGENT else BookContentKind.TERMINAL
            }
        )
    },
    val parseRemoteText: (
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
)

/**
 * Loads a [BookDocument] from remote `herdr-core` (`hc connect` styled read-only observe stream
 * first, falling back to `hc get`/`hc read` plain scrollback and finally local buffer extraction).
 */
internal object BookReaderLoader {

    suspend fun loadForSession(session: ShellSession, palette: TerminalPaletteSpec): BookDocument {
        val fallbackTitle = session.oscTitle.ifBlank { session.title }
        val focus = session.herdrTerminal?.let { terminal ->
            HerdrReaderFocus(
                terminal = terminal,
                session = session.herdrSession
            )
        }
        val canExecPlain = !session.isSandbox && session.canRunOutOfBandExec
        val canExecInteractive = !session.isSandbox && session.canRunInteractiveOutOfBandExec
        val handlers = if (canExecPlain || canExecInteractive) {
            BookReaderRemoteHandlers(
                execRemote = if (canExecPlain) {
                    { command ->
                        session.execOutOfBand(
                            command = command,
                            timeoutMs = HERDR_READER_SSH_TIMEOUT_MS,
                            maxOutputBytes = HERDR_READER_MAX_OUTPUT_BYTES
                        )
                    }
                } else {
                    null
                },
                runInteractive = if (canExecInteractive) {
                    { command, timeoutMs, block ->
                        session.runOutOfBandInteractiveExec(
                            command = command,
                            timeoutMs = timeoutMs,
                            block = block
                        )
                    }
                } else {
                    null
                }
            )
        } else {
            null
        }
        return loadWithStyledFallback(
            focus = focus,
            fallbackTitle = fallbackTitle,
            handlers = handlers,
            extractLocalFallback = {
                BookReaderParser.extractFromEmulator(
                    emulator = session.emulator,
                    sessionTitle = fallbackTitle,
                    palette = palette
                )
            }
        )
    }

    suspend fun load(
        focus: HerdrReaderFocus?,
        fallbackTitle: String,
        execRemote: (suspend (String) -> Result<String>)?,
        parseRemoteText: (
            rawText: String,
            title: String,
            sourceLabel: String,
            isAgent: Boolean?
        ) -> BookDocument,
        extractLocalFallback: () -> BookDocument
    ): BookDocument = loadWithStyledFallback(
        focus = focus,
        fallbackTitle = fallbackTitle,
        handlers = execRemote?.let { exec ->
            BookReaderRemoteHandlers(
                execRemote = exec,
                runInteractive = null,
                parseRemoteText = parseRemoteText
            )
        },
        extractLocalFallback = extractLocalFallback
    )

    suspend fun loadWithStyledFallback(
        focus: HerdrReaderFocus?,
        fallbackTitle: String,
        handlers: BookReaderRemoteHandlers?,
        extractLocalFallback: () -> BookDocument
    ): BookDocument {
        if (focus != null && focus.terminal.isNotBlank() && handlers != null) {
            tryLoadStyledRemote(focus, fallbackTitle, handlers)?.let { return it }
            tryLoadPlainRemote(focus, fallbackTitle, handlers)?.let { return it }
        }
        return extractLocalFallback()
    }

    private suspend fun tryLoadStyledRemote(
        focus: HerdrReaderFocus,
        fallbackTitle: String,
        handlers: BookReaderRemoteHandlers
    ): BookDocument? {
        val runInteractive = handlers.runInteractive ?: return null
        return try {
            val payload = fetchHerdrStyledHistory(
                target = focus.terminal,
                session = focus.session,
                options = HerdrStyledFetchOptions(lines = HERDR_READER_DEFAULT_LINES),
                runInteractive = runInteractive
            ).getOrNull() ?: return null
            handlers.parseStyledStream(payload, payload.title.ifBlank { fallbackTitle })
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun tryLoadPlainRemote(
        focus: HerdrReaderFocus,
        fallbackTitle: String,
        handlers: BookReaderRemoteHandlers
    ): BookDocument? {
        val execRemote = handlers.execRemote ?: return null
        return try {
            fetchHerdrReaderPayload(
                target = focus.terminal,
                session = focus.session,
                lines = HERDR_READER_DEFAULT_LINES,
                execCommand = execRemote
            ).getOrNull()?.takeIf { it.rawText.isNotBlank() }?.let { payload ->
                handlers.parseRemoteText(
                    payload.rawText,
                    payload.title.ifBlank { fallbackTitle },
                    "herdr-core",
                    payload.isAgent
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }
}
