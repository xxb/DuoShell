/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.ssh.OutOfBandExecSession
import dev.duoshell.app.ui.components.BOOK_READER_DEFAULT_FONT_SP
import dev.duoshell.app.ui.components.BOOK_READER_MAX_FONT_SP
import dev.duoshell.app.ui.components.BOOK_READER_MIN_FONT_SP
import dev.duoshell.app.ui.components.BookDocument
import dev.duoshell.app.ui.components.BookReaderLoadCoordinator
import dev.duoshell.app.ui.components.EinkBookReaderDisplayState
import dev.duoshell.app.ui.components.EinkBookReaderModalCallbacks
import dev.duoshell.app.ui.components.HerdrReaderFocus
import dev.duoshell.app.ui.components.SharedBookReaderLoader
import dev.duoshell.app.ui.components.SharedEinkBookReaderModal
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteRegistry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal data class IosBookReaderSource(
    val tabId: String,
    val title: String,
    val emulator: TerminalEmulator,
    val oobSession: OutOfBandExecSession?,
    val herdrFocus: HerdrReaderFocus?
)

/**
 * Window-scoped iOS Book Reader state host mirroring Android's `DuoShellRuntime` fresh-open and
 * refresh sequencing while routing remote fetches through [SharedBookReaderLoader].
 */
internal class IosBookReaderHostState(
    private val sessionController: IosDuoShellSessionController,
    private val settingsRepo: AppSettingsRepository,
    private val scope: CoroutineScope,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    workerDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private val lock = SharedLock()
    private var opSeq = 0L
    private var pendingFreshOpenSeq = 0L
    private var pendingRefreshSeq = 0L

    var document by mutableStateOf<BookDocument?>(null)
        private set

    var fontSizeSp by mutableFloatStateOf(BOOK_READER_DEFAULT_FONT_SP)
        private set

    var hideProcess by mutableStateOf(false)
        private set

    var isRefreshing by mutableStateOf(false)
        private set

    var openGeneration by mutableLongStateOf(0L)
        private set

    val isOpen: Boolean
        get() = document != null

    private val coordinator = BookReaderLoadCoordinator(
        scope = scope,
        mainDispatcher = mainDispatcher,
        workerDispatcher = workerDispatcher,
        onPublish = ::publishDocument
    )

    fun open() {
        submitLoad(isFreshOpen = true)
    }

    fun refresh() {
        submitLoad(isFreshOpen = false)
    }

    fun dismiss() {
        sharedSynchronized(lock) {
            ++opSeq
            pendingFreshOpenSeq = 0L
            pendingRefreshSeq = 0L
        }
        isRefreshing = false
        coordinator.dismiss()
    }

    fun setFontSizeSp(sizeSp: Float) {
        fontSizeSp = sizeSp.coerceIn(BOOK_READER_MIN_FONT_SP, BOOK_READER_MAX_FONT_SP)
    }

    fun toggleHideProcess() {
        hideProcess = !hideProcess
    }

    private fun submitLoad(isFreshOpen: Boolean) {
        val source = sessionController.activeBookReaderSource()
        val palette = TerminalPaletteRegistry.specFor(settingsRepo.settings.value.effectiveTerminalPaletteId())
        val seq = sharedSynchronized(lock) {
            val next = ++opSeq
            if (isFreshOpen) {
                pendingFreshOpenSeq = next
                pendingRefreshSeq = 0L
            } else {
                pendingFreshOpenSeq = 0L
                pendingRefreshSeq = next
            }
            next
        }
        isRefreshing = !isFreshOpen
        coordinator.submit(
            loader = {
                runCatching {
                    SharedBookReaderLoader.loadForOutOfBandSession(
                        oobSession = source.oobSession,
                        emulator = source.emulator,
                        focus = source.herdrFocus,
                        fallbackTitle = source.title,
                        palette = palette
                    )
                }.onFailure {
                    clearPendingRefreshIfMatches(seq)
                }.getOrThrow()
            },
            canPublish = {
                val allowed = sessionController.activeTabId.value == source.tabId
                if (!allowed) {
                    clearPendingRefreshIfMatches(seq)
                }
                allowed
            }
        )
    }

    private fun publishDocument(doc: BookDocument?) {
        if (doc != null) {
            val shouldInitCompact = sharedSynchronized(lock) {
                val isFresh = pendingFreshOpenSeq != 0L && pendingFreshOpenSeq == opSeq
                pendingFreshOpenSeq = 0L
                pendingRefreshSeq = 0L
                isFresh
            }
            if (shouldInitCompact) {
                hideProcess = doc.defaultCompactMode
                openGeneration += 1L
            }
        } else {
            sharedSynchronized(lock) {
                pendingFreshOpenSeq = 0L
                pendingRefreshSeq = 0L
            }
        }
        isRefreshing = false
        document = doc
    }

    private fun clearPendingRefreshIfMatches(seq: Long) {
        scope.launch(mainDispatcher) {
            val cleared = sharedSynchronized(lock) {
                if (pendingRefreshSeq == seq) {
                    pendingRefreshSeq = 0L
                    true
                } else {
                    false
                }
            }
            if (cleared) {
                isRefreshing = false
            }
        }
    }
}

@Composable
internal fun rememberIosBookReaderHostState(
    sessionController: IosDuoShellSessionController,
    settingsRepo: AppSettingsRepository
): IosBookReaderHostState {
    val scope = rememberCoroutineScope()
    val hostState = remember(sessionController, settingsRepo, scope) {
        IosBookReaderHostState(
            sessionController = sessionController,
            settingsRepo = settingsRepo,
            scope = scope
        )
    }
    DisposableEffect(hostState) {
        onDispose { hostState.dismiss() }
    }
    return hostState
}

@Suppress("LongParameterList")
@Composable
internal fun IosBookReaderModalSlot(
    bookReaderHost: IosBookReaderHostState,
    settings: AppSettings,
    settingsRepo: AppSettingsRepository,
    modalController: IosModalHostController,
    onCopyText: (String) -> Unit,
    onMarkInteraction: () -> Unit
) {
    LaunchedEffect(bookReaderHost.isOpen, modalController) {
        modalController.bookReaderOpen = bookReaderHost.isOpen
    }
    DisposableEffect(modalController) {
        onDispose { modalController.bookReaderOpen = false }
    }
    val doc = bookReaderHost.document ?: return
    SharedEinkBookReaderModal(
        document = doc,
        display = EinkBookReaderDisplayState(
            fontSizeSp = bookReaderHost.fontSizeSp,
            hideProcess = bookReaderHost.hideProcess,
            kaleidoAccent = settings.isKaleidoAccentActive(),
            kaleidoToggleVisible = settings.isEinkTerminalActive(),
            visualTheme = settings.visualTheme,
            isRefreshing = bookReaderHost.isRefreshing,
            openGeneration = bookReaderHost.openGeneration,
            dualScreenSpanAvailable = false,
            dualScreenSpanEnabled = false
        ),
        callbacks = EinkBookReaderModalCallbacks(
            onChangeFontSize = bookReaderHost::setFontSizeSp,
            onToggleHideProcess = bookReaderHost::toggleHideProcess,
            onToggleKaleidoAccent = {
                onMarkInteraction()
                settingsRepo.update { current ->
                    if (current.isEinkTerminalActive()) {
                        current.copy(einkColorAccentEnabled = !current.einkColorAccentEnabled)
                    } else {
                        current
                    }
                }
            },
            onToggleDualScreenSpan = {},
            onCopyText = onCopyText,
            onMarkInteraction = onMarkInteraction,
            onDismiss = bookReaderHost::dismiss,
            onRefresh = bookReaderHost::refresh
        )
    )
}
