/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.duoime.core.protocol.ExtensionActionType
import dev.duoime.core.protocol.ExtensionToolbarButton
import dev.duoime.embed.EmbedEditorInfoMapper
import dev.duoshell.app.ime.duo.DuoShellTerminalExtensionSpec
import dev.duoshell.app.ime.duo.TerminalModifierLatch
import dev.duoshell.app.ime.duo.TerminalSystemImeModifiers
import dev.duoshell.app.ime.duo.TerminalSystemImeProcessor
import dev.duoshell.app.input.isGamepadInputSource
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.DeckSurfaceTokens
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalEinkKaleidoAccent
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import dev.duoshell.terminal.SpecialKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

private const val REPEAT_INITIAL_DELAY_MS = 340L
private const val REPEAT_INTERVAL_MS = 55L
private const val MODIFIER_CTRL_ALT_META_MASK =
    KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK or KeyEvent.META_META_MASK

/**
 * Pure-JVM builder for the `dev.duoime.ext.v1` JSON payload injected into
 * [EditorInfo.extras] and [EditorInfo.privateImeOptions] in `SYSTEM_IME` mode.
 */
object DuoImeExtensionProtocolPayload {
    const val EXTRA_KEY: String = EmbedEditorInfoMapper.EXTENSION_EXTRA_KEY
    const val PROTOCOL_VERSION: Int = 1
    const val ACK_PRIVATE_COMMAND: String = "dev.duoime.ext.v1.ack"
    const val CMD_NL_PRIVATE_COMMAND: String = "dev.duoime.cmd.${DuoShellTerminalExtensionSpec.BUTTON_NL_ID}"

    fun buildJson(
        quickInputs: List<String> = AppSettings.DEFAULT_IME_QUICK_INPUTS,
        visualTheme: DeckVisualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
        einkKaleidoAccent: Boolean = false
    ): String {
        val toolbarButtons: JsonArray = buildJsonArray {
            for (button in DuoShellTerminalExtensionSpec.buildToolbarButtons()) {
                add(extensionButtonToJson(button))
            }
        }
        val accessoryButtons: JsonArray = buildJsonArray {
            for (button in DuoShellTerminalExtensionSpec.buildAccessoryButtons(quickInputs = quickInputs)) {
                add(extensionButtonToJson(button))
            }
        }
        val (themePreset, themeSkin) = themeHintFor(visualTheme, einkKaleidoAccent)
        val payload: JsonObject = buildJsonObject {
            put("version", JsonPrimitive(PROTOCOL_VERSION))
            put("hostName", JsonPrimitive(DuoShellTerminalExtensionSpec.HOST_NAME))
            put("fieldKind", JsonPrimitive("terminal"))
            put("preferInline", JsonPrimitive(true))
            put("gamepadPassthrough", JsonPrimitive(true))
            put("defaultSymbolTab", JsonPrimitive("cli"))
            put(
                "theme",
                buildJsonObject {
                    put("preset", JsonPrimitive(themePreset))
                    put("skin", JsonPrimitive(themeSkin))
                }
            )
            put("toolbarButtons", toolbarButtons)
            put("accessoryButtons", accessoryButtons)
        }
        return payload.toString()
    }

    fun buildPrivateImeOptions(
        quickInputs: List<String> = AppSettings.DEFAULT_IME_QUICK_INPUTS,
        visualTheme: DeckVisualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
        einkKaleidoAccent: Boolean = false
    ): String = "$EXTRA_KEY=${buildJson(quickInputs, visualTheme, einkKaleidoAccent)}"

    private fun themeHintFor(visualTheme: DeckVisualTheme, einkKaleidoAccent: Boolean): Pair<String, String> =
        when (visualTheme) {
            DeckVisualTheme.NEON_LIQUID_GLASS -> "dark" to "neon_glass"
            DeckVisualTheme.CLASSIC_CHARCOAL -> "dark" to "charcoal"
            DeckVisualTheme.PAPER_PARCHMENT -> "light" to "parchment"
            DeckVisualTheme.EINK_MONOCHROME -> "eink" to if (einkKaleidoAccent) "eink_kaleido" else "eink_mono"
        }

    private fun actionTypeToWireName(actionType: ExtensionActionType): String = when (actionType) {
        ExtensionActionType.SEND_TEXT -> "send_text"
        ExtensionActionType.SEND_KEY -> "send_key"
        ExtensionActionType.HOST_COMMAND -> "host_command"
        ExtensionActionType.MODIFIER -> "modifier"
    }

    private fun extensionButtonToJson(button: ExtensionToolbarButton): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(button.id))
        put("label", JsonPrimitive(button.label))
        put("action", JsonPrimitive(actionTypeToWireName(button.actionType)))
        put("value", JsonPrimitive(button.value))
        if (button.repeatable) {
            put("repeatable", JsonPrimitive(true))
        }
        button.longPressActionType?.let { lpAction ->
            put("longPressAction", JsonPrimitive(actionTypeToWireName(lpAction)))
            if (button.longPressValue.isNotEmpty()) {
                put("longPressValue", JsonPrimitive(button.longPressValue))
            }
        }
        button.longPressLabel?.takeIf { it.isNotBlank() }?.let { lpLabel ->
            put("longPressLabel", JsonPrimitive(lpLabel))
        }
        if (button.longPressSubmit) {
            put("longPressSubmit", JsonPrimitive(true))
        }
    }
}

/**
 * Pure-JVM predicate deciding whether [TerminalImeInputView.onKeyPreIme] intercepts a hardware
 * key before the active system IME sees it.
 *
 * Intercepts ALL gamepad & joystick-sourced keys (including joystick D-Pad) except `KEYCODE_BACK`,
 * while allowing `BACK` (to dismiss the IME cleanly) and physical keyboards to pass through.
 */
fun shouldInterceptSystemImePreImeKey(inputSource: Int, keyCode: Int): Boolean =
    keyCode != KeyEvent.KEYCODE_BACK && isGamepadInputSource(inputSource)

private class DirectInputCallbacks(
    val onCommitText: (String) -> Unit,
    val onDeleteBackward: (Int) -> Unit,
    val onSendEnter: () -> Unit,
    val onSoftNewline: () -> Unit,
    val onAccessoryBarAck: (Boolean) -> Unit,
    val onNotifyComposing: () -> Unit
)

private class TerminalDirectInputConnection(
    private val hostView: View,
    private val backingEditable: Editable,
    private val callbacks: DirectInputCallbacks
) : BaseInputConnection(hostView, true) {

    override fun getEditable(): Editable = backingEditable

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        val ok = super.commitText(text, newCursorPosition)
        flushEditable()
        return ok
    }

    override fun finishComposingText(): Boolean {
        val ok = super.finishComposingText()
        flushEditable()
        return ok
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        val ok = super.setComposingText(text, newCursorPosition)
        callbacks.onNotifyComposing()
        return ok
    }

    override fun setComposingRegion(start: Int, end: Int): Boolean {
        val ok = super.setComposingRegion(start, end)
        callbacks.onNotifyComposing()
        return ok
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        if (beforeLength <= 0) {
            return super.deleteSurroundingText(beforeLength, afterLength)
        }
        val currentLen = backingEditable.length
        val fromEditable = beforeLength.coerceAtMost(currentLen)
        if (fromEditable > 0) {
            backingEditable.delete(currentLen - fromEditable, currentLen)
            Selection.setSelection(backingEditable, backingEditable.length)
        }
        callbacks.onNotifyComposing()
        val remaining = beforeLength - fromEditable
        if (remaining > 0) {
            callbacks.onDeleteBackward(remaining)
        }
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        if (beforeLength <= 0) {
            return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
        }
        var index = backingEditable.length
        var removedCodePoints = 0
        while (index > 0 && removedCodePoints < beforeLength) {
            val cp = Character.codePointBefore(backingEditable, index)
            index -= Character.charCount(cp)
            removedCodePoints++
        }
        if (index < backingEditable.length) {
            backingEditable.delete(index, backingEditable.length)
            Selection.setSelection(backingEditable, backingEditable.length)
        }
        callbacks.onNotifyComposing()
        val remaining = beforeLength - removedCodePoints
        if (remaining > 0) {
            callbacks.onDeleteBackward(remaining)
        }
        return true
    }

    override fun performEditorAction(actionCode: Int): Boolean {
        flushEditable()
        callbacks.onSendEnter()
        return true
    }

    override fun performPrivateCommand(action: String?, data: Bundle?): Boolean = when (action) {
        DuoImeExtensionProtocolPayload.ACK_PRIVATE_COMMAND -> {
            val active = data?.getBoolean("accessoryBarActive", false) == true
            hostView.post { callbacks.onAccessoryBarAck(active) }
            true
        }
        DuoImeExtensionProtocolPayload.CMD_NL_PRIVATE_COMMAND -> {
            flushEditable()
            callbacks.onSoftNewline()
            true
        }
        else -> super.performPrivateCommand(action, data)
    }

    fun flushEditable() {
        val committed = backingEditable.toString()
        backingEditable.clear()
        removeComposingSpans(backingEditable)
        Selection.setSelection(backingEditable, 0)
        callbacks.onNotifyComposing()
        if (committed.isNotEmpty()) {
            callbacks.onCommitText(committed)
        }
    }
}

/**
 * Pure-JVM tracker for `dev.duoime.ext.v1.ack` accessory-bar ownership across `InputConnection`
 * restarts. When an external IME has already acknowledged accessory-bar ownership, subsequent
 * `onCreateInputConnection` calls (such as SSH tab switches or `restartInput`) defer the `false`
 * fallback by [fallbackDelayMs] so the same IME can re-ack without flashing the built-in extra
 * keys bar and bouncing the terminal viewport height, while still restoring the fallback bar if
 * the user switches to an IME that does not speak `dev.duoime.ext.v1`.
 */
internal class AccessoryBarAckTracker(
    private val fallbackDelayMs: Long = DEFAULT_FALLBACK_DELAY_MS,
    private val scheduleDelayed: (delayMs: Long, action: () -> Unit) -> (() -> Unit),
    private val onStateChanged: (Boolean) -> Unit
) {
    var isAckedActive: Boolean = false
        private set

    private var generation: Long = 0L
    private var cancelPending: (() -> Unit)? = null

    fun onInputConnectionCreated() {
        cancelPendingReset()
        if (!isAckedActive) {
            onStateChanged(false)
            return
        }
        val expectedGen = ++generation
        cancelPending = scheduleDelayed(fallbackDelayMs) {
            if (generation == expectedGen && isAckedActive) {
                cancelPending = null
                isAckedActive = false
                onStateChanged(false)
            }
        }
    }

    fun onAckReceived(active: Boolean) {
        generation++
        cancelPendingReset()
        isAckedActive = active
        onStateChanged(active)
    }

    fun dispose() {
        generation++
        cancelPendingReset()
    }

    private fun cancelPendingReset() {
        cancelPending?.invoke()
        cancelPending = null
    }

    companion object {
        const val DEFAULT_FALLBACK_DELAY_MS: Long = 180L
    }
}

/**
 * Termux-style invisible direct-stream text-editor target for `KeyboardMode.SYSTEM_IME`.
 *
 * Uses `InputType.TYPE_NULL` with a backing `BaseInputConnection` so characters, Enter, Backspace,
 * Tab, Escape, Ctrl/Alt chords, and committed CJK strings stream directly to the PTY instead of
 * buffering in a line-oriented text field.
 */
internal class TerminalImeInputView(context: Context) : View(context) {
    private val backingEditable: Editable = Editable.Factory.getInstance().newEditable("")
    private val consumedKeyDowns = HashSet<Int>()
    private var activeConnection: TerminalDirectInputConnection? = null
    private val ackTracker = AccessoryBarAckTracker(
        scheduleDelayed = { delayMs, action ->
            val runnable = Runnable { action() }
            postDelayed(runnable, delayMs)
            val cancel: () -> Unit = { removeCallbacks(runnable) }
            cancel
        },
        onStateChanged = { active -> onAccessoryBarAck?.invoke(active) }
    )

    var processor: TerminalSystemImeProcessor? = null
    var onGamepadPreImeKey: ((KeyEvent) -> Boolean)? = null
    var onComposingChanged: ((String) -> Unit)? = null
    var onAccessoryBarAck: ((Boolean) -> Unit)? = null
    var quickInputs: List<String> = AppSettings.DEFAULT_IME_QUICK_INPUTS
    var visualTheme: DeckVisualTheme = DeckVisualTheme.NEON_LIQUID_GLASS
    var einkKaleidoAccent: Boolean = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setWillNotDraw(true)
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_NULL
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        outAttrs.privateImeOptions = DuoImeExtensionProtocolPayload.buildPrivateImeOptions(
            quickInputs = quickInputs,
            visualTheme = visualTheme,
            einkKaleidoAccent = einkKaleidoAccent
        )
        val extras = outAttrs.extras ?: Bundle().also { outAttrs.extras = it }
        extras.putString(
            DuoImeExtensionProtocolPayload.EXTRA_KEY,
            DuoImeExtensionProtocolPayload.buildJson(
                quickInputs = quickInputs,
                visualTheme = visualTheme,
                einkKaleidoAccent = einkKaleidoAccent
            )
        )
        ackTracker.onInputConnectionCreated()

        return TerminalDirectInputConnection(
            hostView = this,
            backingEditable = backingEditable,
            callbacks = DirectInputCallbacks(
                onCommitText = { text -> processor?.onCommitText(text) },
                onDeleteBackward = { count -> processor?.onDeleteBackward(count) },
                onSendEnter = { processor?.onSpecialKey(SpecialKey.ENTER) },
                onSoftNewline = { processor?.onSoftNewline() },
                onAccessoryBarAck = { active -> ackTracker.onAckReceived(active) },
                onNotifyComposing = ::notifyComposingText
            )
        ).also { activeConnection = it }
    }

    override fun onDetachedFromWindow() {
        ackTracker.dispose()
        super.onDetachedFromWindow()
    }

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && shouldInterceptSystemImePreImeKey(event.source, keyCode)) {
            if (onGamepadPreImeKey?.invoke(event) == true) {
                return true
            }
        }
        return super.onKeyPreIme(keyCode, event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event == null) return super.onKeyDown(keyCode, null)
        if (keyCode == KeyEvent.KEYCODE_DEL && deleteEditableTailCodePoint()) {
            consumedKeyDowns.add(keyCode)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && backingEditable.isNotEmpty()) {
            clearComposing(restartIme = true)
            processor?.onSpecialKey(SpecialKey.ESCAPE)
            consumedKeyDowns.add(keyCode)
            return true
        }
        if ((keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
            backingEditable.isNotEmpty()
        ) {
            flushComposing()
        }

        val unicode = resolveKeyUnicode(event)
        val handled = processor?.onAndroidKeyDown(keyCode, unicode, event.metaState) == true
        if (handled) {
            consumedKeyDowns.add(keyCode)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (consumedKeyDowns.remove(keyCode)) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    @Suppress("DEPRECATION")
    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent?): Boolean {
        if (event != null && keyCode == KeyEvent.KEYCODE_UNKNOWN && !event.characters.isNullOrEmpty()) {
            flushComposing()
            processor?.onCommitText(event.characters)
            return true
        }
        return super.onKeyMultiple(keyCode, repeatCount, event)
    }

    fun syncPayloadConfig(
        nextQuickInputs: List<String>,
        nextVisualTheme: DeckVisualTheme,
        nextEinkKaleidoAccent: Boolean
    ) {
        if (quickInputs == nextQuickInputs &&
            visualTheme == nextVisualTheme &&
            einkKaleidoAccent == nextEinkKaleidoAccent
        ) {
            return
        }
        quickInputs = nextQuickInputs
        visualTheme = nextVisualTheme
        einkKaleidoAccent = nextEinkKaleidoAccent
        if (hasFocus()) {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.restartInput(this)
        }
    }

    fun requestShowIme() {
        post {
            if (!hasFocus()) {
                requestFocus()
            }
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun hideIme() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(windowToken, 0)
    }

    fun clearComposing(restartIme: Boolean = false) {
        if (backingEditable.isNotEmpty()) {
            backingEditable.clear()
        }
        BaseInputConnection.removeComposingSpans(backingEditable)
        Selection.setSelection(backingEditable, 0)
        notifyComposingText()
        if (restartIme) {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.restartInput(this)
        }
    }

    internal fun flushComposing() {
        val conn = activeConnection
        if (conn != null) {
            conn.flushEditable()
            return
        }
        val text = backingEditable.toString()
        backingEditable.clear()
        BaseInputConnection.removeComposingSpans(backingEditable)
        Selection.setSelection(backingEditable, 0)
        notifyComposingText()
        if (text.isNotEmpty()) {
            processor?.onCommitText(text)
        }
    }

    private fun deleteEditableTailCodePoint(): Boolean {
        if (backingEditable.isEmpty()) return false
        val len = backingEditable.length
        val cp = Character.codePointBefore(backingEditable, len)
        backingEditable.delete(len - Character.charCount(cp), len)
        Selection.setSelection(backingEditable, backingEditable.length)
        notifyComposingText()
        return true
    }

    private fun resolveKeyUnicode(event: KeyEvent): Int {
        val hasChordMods = (event.metaState and MODIFIER_CTRL_ALT_META_MASK) != 0
        return if (hasChordMods) {
            event.getUnicodeChar(event.metaState and MODIFIER_CTRL_ALT_META_MASK.inv())
        } else {
            event.unicodeChar
        }
    }

    private fun notifyComposingText() {
        onComposingChanged?.invoke(backingEditable.toString())
    }
}

/**
 * Callbacks and reactive triggers wired into [SystemImeCommandBar] when `KeyboardMode.SYSTEM_IME`
 * is active.
 */
data class SystemImeCommandBarCallbacks(
    val processor: TerminalSystemImeProcessor,
    val modifiers: TerminalSystemImeModifiers,
    val onGamepadPreImeKey: (KeyEvent) -> Boolean,
    val onComposingChanged: (String) -> Unit,
    val onCycleKeyboardMode: () -> Unit,
    val composingText: String = "",
    val showComposingPill: Boolean = false,
    val requestShowImeTrigger: Int = 0,
    val clearComposingSessionId: String? = null,
    val externalImeHandlesAccessoryBar: Boolean = false,
    val onAccessoryBarAck: (Boolean) -> Unit = {},
    val quickInputs: List<String> = AppSettings.DEFAULT_IME_QUICK_INPUTS
)

/**
 * Sleek 1-row Termux-grade extra-keys bar + invisible `TYPE_NULL` [TerminalImeInputView] target
 * for `KeyboardMode.SYSTEM_IME`.
 */
@Composable
fun SystemImeCommandBar(callbacks: SystemImeCommandBarCallbacks, modifier: Modifier = Modifier) {
    val visualTheme = LocalDeckVisualTheme.current
    val einkKaleidoAccent = LocalEinkKaleidoAccent.current
    val tokens = themeSurfaceTokens(visualTheme)
    val strings = LocalAppStrings.current
    val latestCallbacks by rememberUpdatedState(callbacks)
    var inputViewRef by remember { mutableStateOf<TerminalImeInputView?>(null) }
    var lastSessionId by remember { mutableStateOf(callbacks.clearComposingSessionId) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    LaunchedEffect(inputViewRef) {
        inputViewRef?.requestShowIme()
    }

    LaunchedEffect(callbacks.requestShowImeTrigger) {
        if (callbacks.requestShowImeTrigger > 0) {
            inputViewRef?.requestShowIme()
        }
    }

    LaunchedEffect(callbacks.clearComposingSessionId) {
        if (lastSessionId != callbacks.clearComposingSessionId) {
            lastSessionId = callbacks.clearComposingSessionId
            inputViewRef?.clearComposing(restartIme = true)
        }
    }

    val showComposingBanner = callbacks.showComposingPill && callbacks.composingText.isNotEmpty()
    val showExtraKeys = !callbacks.externalImeHandlesAccessoryBar

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        AndroidView(
            modifier = Modifier.size(1.dp),
            factory = { ctx ->
                TerminalImeInputView(ctx).apply {
                    processor = latestCallbacks.processor
                    onGamepadPreImeKey = { ev -> latestCallbacks.onGamepadPreImeKey(ev) }
                    onComposingChanged = { text -> latestCallbacks.onComposingChanged(text) }
                    onAccessoryBarAck = { active -> latestCallbacks.onAccessoryBarAck(active) }
                    quickInputs = latestCallbacks.quickInputs
                    this.visualTheme = visualTheme
                    this.einkKaleidoAccent = einkKaleidoAccent
                }.also { inputViewRef = it }
            },
            update = { view ->
                view.processor = latestCallbacks.processor
                view.onGamepadPreImeKey = { ev -> latestCallbacks.onGamepadPreImeKey(ev) }
                view.onComposingChanged = { text -> latestCallbacks.onComposingChanged(text) }
                view.onAccessoryBarAck = { active -> latestCallbacks.onAccessoryBarAck(active) }
                view.syncPayloadConfig(
                    nextQuickInputs = latestCallbacks.quickInputs,
                    nextVisualTheme = visualTheme,
                    nextEinkKaleidoAccent = einkKaleidoAccent
                )
            }
        )
        if (showComposingBanner || showExtraKeys) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = tokens.panelBg,
                border = BorderStroke(1.dp, tokens.borderStrong)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (showComposingBanner) {
                        SystemImeComposingBanner(composingText = callbacks.composingText, tokens = tokens)
                    }
                    if (showExtraKeys) {
                        SystemImeExtraKeysRow(
                            tokens = tokens,
                            modifiers = callbacks.modifiers,
                            imeVisible = imeVisible,
                            modeChipLabel = strings.systemIme.switchModeChip,
                            toggleImeContentDesc = strings.systemIme.toggleImeLabel,
                            actions = ExtraKeysActions(
                                processor = { latestCallbacks.processor },
                                onClearComposing = { inputViewRef?.clearComposing(restartIme = true) },
                                onFlushComposing = { inputViewRef?.flushComposing() },
                                onToggleIme = {
                                    val view = inputViewRef
                                    if (imeVisible) {
                                        view?.hideIme()
                                    } else {
                                        view?.requestShowIme()
                                    }
                                },
                                onCycleKeyboardMode = { latestCallbacks.onCycleKeyboardMode() }
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemImeComposingBanner(composingText: String, tokens: DeckSurfaceTokens) {
    Surface(
        color = tokens.cardBg,
        border = BorderStroke(1.dp, tokens.border),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = composingText,
            color = tokens.primaryAccent,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontFamily = LocalCyberMonoFont.current,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

private class ExtraKeysActions(
    val processor: () -> TerminalSystemImeProcessor,
    val onClearComposing: () -> Unit,
    val onFlushComposing: () -> Unit,
    val onToggleIme: () -> Unit,
    val onCycleKeyboardMode: () -> Unit
)

private val EXTRA_BAR_ARROWS = listOf(
    "←" to SpecialKey.LEFT,
    "↓" to SpecialKey.DOWN,
    "↑" to SpecialKey.UP,
    "→" to SpecialKey.RIGHT
)

private val EXTRA_BAR_CHARS = listOf("/", "-", "|", "~", ":")

private val EXTRA_BAR_NAV = listOf(
    "Home" to SpecialKey.HOME,
    "End" to SpecialKey.END,
    "PgUp" to SpecialKey.PAGE_UP,
    "PgDn" to SpecialKey.PAGE_DOWN
)

@Suppress("LongParameterList")
@Composable
private fun SystemImeExtraKeysRow(
    tokens: DeckSurfaceTokens,
    modifiers: TerminalSystemImeModifiers,
    imeVisible: Boolean,
    modeChipLabel: String,
    toggleImeContentDesc: String,
    actions: ExtraKeysActions
) {
    val processor = actions.processor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ExtraKeyChip("ESC", tokens) {
            actions.onClearComposing()
            processor().onSpecialKey(SpecialKey.ESCAPE)
        }
        ExtraKeyChip("Tab", tokens) {
            actions.onFlushComposing()
            processor().onSpecialKey(SpecialKey.TAB)
        }
        ExtraKeyChip("NL", tokens) {
            actions.onFlushComposing()
            processor().onSoftNewline()
        }
        ModifierToggleChip(
            spec = ModifierChipSpec(
                label = when {
                    modifiers.hardwareCtrlHeld -> "L1^"
                    modifiers.ctrlLatch == TerminalModifierLatch.LOCKED -> "CTRL*"
                    else -> "CTRL"
                },
                active = modifiers.isCtrlEffective,
                locked = modifiers.ctrlLatch == TerminalModifierLatch.LOCKED || modifiers.hardwareCtrlHeld
            ),
            tokens = tokens,
            onTap = { processor().tapCtrl() },
            onLongPress = { processor().lockCtrl() }
        )
        ModifierToggleChip(
            spec = ModifierChipSpec(
                label = if (modifiers.altLatch == TerminalModifierLatch.LOCKED) "ALT*" else "ALT",
                active = modifiers.isAltEffective,
                locked = modifiers.altLatch == TerminalModifierLatch.LOCKED
            ),
            tokens = tokens,
            onTap = { processor().tapAlt() },
            onLongPress = { processor().lockAlt() }
        )
        for ((arrowLabel, specialKey) in EXTRA_BAR_ARROWS) {
            RepeatableExtraKeyChip(arrowLabel, tokens) {
                actions.onFlushComposing()
                processor().onSpecialKey(specialKey)
            }
        }
        for (ch in EXTRA_BAR_CHARS) {
            ExtraKeyChip(ch, tokens) {
                actions.onFlushComposing()
                processor().onCommitText(ch)
            }
        }
        for ((navLabel, navKey) in EXTRA_BAR_NAV) {
            ExtraKeyChip(navLabel, tokens) {
                actions.onFlushComposing()
                processor().onSpecialKey(navKey)
            }
        }
        ExtraKeyChip(
            if (imeVisible) "⌨▼" else "⌨▲",
            tokens,
            contentDesc = toggleImeContentDesc,
            onClick = actions.onToggleIme
        )
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = tokens.infoBg,
            border = BorderStroke(1.dp, tokens.infoAccent.copy(alpha = 0.6f)),
            modifier = Modifier
                .height(30.dp)
                .clickable(onClick = actions.onCycleKeyboardMode)
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = modeChipLabel,
                    color = tokens.infoAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun ExtraKeyChip(label: String, tokens: DeckSurfaceTokens, contentDesc: String? = null, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tokens.keyFn,
        border = BorderStroke(1.dp, tokens.border),
        modifier = Modifier
            .height(30.dp)
            .clickable(onClickLabel = contentDesc, onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = tokens.textUtility,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = LocalCyberMonoFont.current
            )
        }
    }
}

@Composable
private fun RepeatableExtraKeyChip(label: String, tokens: DeckSurfaceTokens, onFire: () -> Unit) {
    val latestOnFire by rememberUpdatedState(onFire)
    val scope = rememberCoroutineScope()
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tokens.keyFn,
        border = BorderStroke(1.dp, tokens.border),
        modifier = Modifier
            .height(30.dp)
            .pointerInput(label) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    latestOnFire()
                    val repeatJob = scope.launch {
                        delay(REPEAT_INITIAL_DELAY_MS)
                        while (true) {
                            latestOnFire()
                            delay(REPEAT_INTERVAL_MS)
                        }
                    }
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        repeatJob.cancel()
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = tokens.textUtility,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = LocalCyberMonoFont.current
            )
        }
    }
}

private data class ModifierChipSpec(
    val label: String,
    val active: Boolean,
    val locked: Boolean
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModifierToggleChip(
    spec: ModifierChipSpec,
    tokens: DeckSurfaceTokens,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val bgColor = when {
        spec.locked -> tokens.primaryAccent
        spec.active -> tokens.selectedBg
        else -> tokens.keyFn
    }
    val borderColor = if (spec.active || spec.locked) tokens.primaryAccent else tokens.border
    val textColor = when {
        spec.locked -> tokens.onPrimaryAccent
        spec.active -> tokens.selectedText
        else -> tokens.textUtility
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .height(30.dp)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = spec.label,
                color = textColor,
                fontSize = 11.sp,
                fontWeight = if (spec.active || spec.locked) FontWeight.Bold else FontWeight.Medium,
                fontFamily = LocalCyberMonoFont.current
            )
        }
    }
}
