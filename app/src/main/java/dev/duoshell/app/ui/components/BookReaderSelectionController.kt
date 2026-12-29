/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL = 900L
internal const val BOOK_SELECTION_AUTOCOPY_DELAY_MS_EINK = 1_200L

internal enum class BookCopyFlashKind {
    ALL,
    SELECTION
}

internal fun resolveBookSelectionDebounceMs(isEink: Boolean): Long =
    if (isEink) BOOK_SELECTION_AUTOCOPY_DELAY_MS_EINK else BOOK_SELECTION_AUTOCOPY_DELAY_MS_NORMAL

internal fun resolveBookReaderSelectionColors(palette: BookReaderPalette): TextSelectionColors = TextSelectionColors(
    handleColor = if (palette.isEink && !palette.kaleidoAccent) palette.ink else palette.accent,
    backgroundColor = palette.selectionBg
)

internal fun handleBookReaderDismissRequest(
    isSelectionActive: Boolean,
    onClearSelection: () -> Unit,
    onDismiss: () -> Unit
) {
    if (isSelectionActive) {
        onClearSelection()
    } else {
        onDismiss()
    }
}

@Immutable
internal data class BookSelectionUiSnapshot(
    val isActive: Boolean = false,
    val canCopy: Boolean = false
)

internal class BookReaderAutoCopyTextToolbar(
    private val scope: CoroutineScope,
    private val debounceDelayMsProvider: () -> Long,
    private val isScrollingProvider: () -> Boolean,
    private val onStateChanged: (BookSelectionUiSnapshot) -> Unit = {}
) : TextToolbar {
    override var status: TextToolbarStatus = TextToolbarStatus.Hidden
        private set

    private var pendingCopyAction: (() -> Unit)? = null
    private var lastRect: Rect? = null
    private var autoCopyJob: Job? = null
    private var generation: Long = 0L

    val isSelectionActive: Boolean
        get() = status == TextToolbarStatus.Shown

    val canCopySelection: Boolean
        get() = status == TextToolbarStatus.Shown && pendingCopyAction != null

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        val wasShown = status == TextToolbarStatus.Shown
        val rectChanged = lastRect != rect
        status = TextToolbarStatus.Shown
        lastRect = rect
        pendingCopyAction = onCopyRequested
        onStateChanged(BookSelectionUiSnapshot(isActive = true, canCopy = onCopyRequested != null))

        if (onCopyRequested == null || isScrollingProvider()) {
            cancelPendingAutoCopy()
            return
        }
        // Keep an active debounce timer running when Compose re-emits showMenu with an unchanged rect.
        if (!wasShown || rectChanged || autoCopyJob == null) {
            scheduleAutoCopy()
        }
    }

    override fun hide() {
        if (status == TextToolbarStatus.Hidden && pendingCopyAction == null && autoCopyJob == null) return
        generation++
        autoCopyJob?.cancel()
        autoCopyJob = null
        pendingCopyAction = null
        lastRect = null
        status = TextToolbarStatus.Hidden
        onStateChanged(BookSelectionUiSnapshot(isActive = false, canCopy = false))
    }

    fun triggerPendingCopy(): Boolean {
        val action = takePendingCopyAction() ?: return false
        action()
        return true
    }

    fun consumePendingAutoCopy() {
        takePendingCopyAction()
    }

    fun cancelPendingAutoCopy() {
        generation++
        autoCopyJob?.cancel()
        autoCopyJob = null
    }

    private fun takePendingCopyAction(): (() -> Unit)? {
        if (pendingCopyAction == null && autoCopyJob == null) return null
        val action = pendingCopyAction
        generation++
        autoCopyJob?.cancel()
        autoCopyJob = null
        pendingCopyAction = null
        onStateChanged(BookSelectionUiSnapshot(isActive = isSelectionActive, canCopy = false))
        return action
    }

    private fun scheduleAutoCopy() {
        val scheduledGen = ++generation
        autoCopyJob?.cancel()
        autoCopyJob = scope.launch {
            delay(debounceDelayMsProvider().coerceAtLeast(0L))
            if (generation != scheduledGen || status != TextToolbarStatus.Shown || isScrollingProvider()) {
                if (generation == scheduledGen) {
                    autoCopyJob = null
                }
                return@launch
            }
            autoCopyJob = null
            triggerPendingCopy()
        }
    }
}

internal class BookReaderSelectionClipboardManager(
    private val delegate: ClipboardManager,
    private val onCopySelectedText: (String) -> Unit
) : ClipboardManager {
    // Route directly through onCopySelectedText (ClipboardCopyCoordinator) so system clipboard is written once.
    override fun setText(annotatedString: AnnotatedString) {
        if (annotatedString.text.isEmpty()) return
        onCopySelectedText(annotatedString.text)
    }

    override fun getText(): AnnotatedString? = delegate.getText()

    override fun hasText(): Boolean = delegate.hasText()

    override fun getClip(): ClipEntry? = delegate.getClip()

    override fun setClip(clipEntry: ClipEntry?) {
        delegate.setClip(clipEntry)
    }

    override val nativeClipboard: NativeClipboard
        get() = delegate.nativeClipboard
}
