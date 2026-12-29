/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import dev.duoshell.terminal.WcWidth
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine

private val NON_PASSWORD_CHALLENGE_KEYWORDS = listOf(
    "one-time",
    "otp",
    "verification",
    "token",
    "code"
)

internal fun skipAnsiEscapeSequence(text: String, escIndex: Int): Int {
    if (escIndex + 1 >= text.length) return escIndex
    return when (text[escIndex + 1]) {
        '[' -> {
            var j = escIndex + 2
            while (j < text.length && text[j].code !in 0x40..0x7E) {
                j++
            }
            j.coerceAtMost(text.length - 1)
        }
        'O' -> (escIndex + 2).coerceAtMost(text.length - 1)
        else -> (escIndex + 1).coerceAtMost(text.length - 1)
    }
}

internal fun isSingleHiddenPasswordChallenge(prompt: Array<out String>, echo: BooleanArray?): Boolean {
    val firstEcho = echo?.getOrNull(0) ?: false
    val firstPrompt = prompt.getOrNull(0).orEmpty()
    val looksLikePassword = prompt.size == 1 &&
        !firstEcho &&
        firstPrompt.contains("password", ignoreCase = true)
    return looksLikePassword && NON_PASSWORD_CHALLENGE_KEYWORDS.none { keyword ->
        firstPrompt.contains(keyword, ignoreCase = true)
    }
}

internal class InteractivePromptSession(
    val echoInput: Boolean,
    val deferred: CompletableDeferred<String?> = CompletableDeferred()
) {
    val buffer = StringBuilder()
    var finished: Boolean = false
    var cancelledByCtrlC: Boolean = false
    var result: String? = null
}

internal data class PromptInputStepResult(
    val handled: Boolean,
    val nextIndex: Int
)

/**
 * Coordinates in-terminal authentication prompts (including masked password input) and queued
 * `CONNECTING`-phase typeahead under a single lock so multiline pastes never echo secrets into
 * terminal history and bytes are never lost across the `CONNECTING` -> `CONNECTED` handoff.
 */
internal class TerminalPromptCoordinator {
    private val promptLock = Any()
    private var activePrompt: InteractivePromptSession? = null
    private val pendingConnectingInput = StringBuilder()

    private val _hiddenPromptActive = MutableStateFlow(false)
    val hiddenPromptActive: StateFlow<Boolean> = _hiddenPromptActive.asStateFlow()

    val isHiddenPromptActive: Boolean
        get() = synchronized(promptLock) { activePrompt?.echoInput == false }

    fun isIdle(): Boolean = synchronized(promptLock) {
        activePrompt == null && pendingConnectingInput.isEmpty()
    }

    fun clearPendingConnectingInput() {
        synchronized(promptLock) {
            pendingConnectingInput.clear()
        }
    }

    fun cancelActiveAndClearPending() {
        synchronized(promptLock) {
            activePrompt?.deferred?.complete(null)
            setActivePromptLocked(null)
            pendingConnectingInput.clear()
        }
    }

    fun withLockAndDrainPending(onActivate: (queuedConnectingInput: ByteArray) -> Unit) {
        synchronized(promptLock) {
            val queued = if (pendingConnectingInput.isNotEmpty()) {
                val bytes = pendingConnectingInput.toString().toByteArray(Charsets.UTF_8)
                pendingConnectingInput.clear()
                bytes
            } else {
                ByteArray(0)
            }
            onActivate(queued)
        }
    }

    /**
     * Prompts the user directly inside the terminal viewport (masked when `echoInput == false`)
     * and suspends until the user presses Enter (`\r` / `\n`) or cancels with `Ctrl+C`.
     * Consumes any queued `pendingConnectingInput` atomically under `promptLock` so multiline pastes
     * such as `username\npassword\n` never echo the password into the completed username prompt.
     */
    suspend fun promptInTerminal(
        promptText: String,
        echoInput: Boolean,
        isAborted: () -> Boolean,
        onEmitText: (String) -> Unit,
        onAbortRequested: () -> Unit
    ): String? {
        if (isAborted()) return null
        val promptObj = InteractivePromptSession(echoInput = echoInput)
        onEmitText(promptText)

        val termEcho = StringBuilder()
        var abortedBeforeInstall = false
        var completedEarly = false
        var earlyCancelled = false
        var earlyResult: String? = null
        synchronized(promptLock) {
            if (isAborted()) {
                abortedBeforeInstall = true
            } else {
                activePrompt?.deferred?.complete(null)
                setActivePromptLocked(promptObj)
                if (pendingConnectingInput.isNotEmpty()) {
                    val buffered = pendingConnectingInput.toString()
                    pendingConnectingInput.clear()
                    val nextIdx = stepInteractivePromptLocked(promptObj, buffered, 0, termEcho)
                    if (nextIdx < buffered.length) {
                        pendingConnectingInput.append(buffered, nextIdx, buffered.length)
                    }
                    completedEarly = promptObj.finished
                    earlyCancelled = promptObj.cancelledByCtrlC
                    earlyResult = promptObj.result
                }
            }
        }
        if (termEcho.isNotEmpty()) {
            onEmitText(termEcho.toString())
        }
        return when {
            abortedBeforeInstall -> null
            completedEarly -> {
                if (earlyCancelled) {
                    onAbortRequested()
                }
                promptObj.deferred.complete(earlyResult)
                earlyResult
            }
            else -> {
                try {
                    promptObj.deferred.await()
                } finally {
                    synchronized(promptLock) {
                        if (activePrompt === promptObj) setActivePromptLocked(null)
                    }
                }
            }
        }
    }

    fun consumeInputChunk(
        text: String,
        startIndex: Int,
        isConnectingWithoutRemoteOut: () -> Boolean,
        onEmitText: (String) -> Unit,
        onAbortRequested: () -> Unit
    ): PromptInputStepResult {
        var handled = false
        var nextIndex = startIndex
        var promptToComplete: InteractivePromptSession? = null
        var abortConnecting = false
        val termEcho = StringBuilder()

        synchronized(promptLock) {
            val currentPrompt = activePrompt
            if (currentPrompt != null) {
                handled = true
                nextIndex = stepInteractivePromptLocked(currentPrompt, text, startIndex, termEcho)
                if (currentPrompt.finished) {
                    promptToComplete = currentPrompt
                }
            } else if (isConnectingWithoutRemoteOut()) {
                handled = true
                val ctrlCIdx = text.indexOf('\u0003', startIndex)
                if (ctrlCIdx >= 0) {
                    pendingConnectingInput.clear()
                    abortConnecting = true
                    nextIndex = ctrlCIdx + 1
                } else {
                    pendingConnectingInput.append(text, startIndex, text.length)
                    nextIndex = text.length
                }
            }
        }

        if (handled) {
            if (termEcho.isNotEmpty()) {
                onEmitText(termEcho.toString())
            }
            promptToComplete?.let { completed ->
                if (completed.cancelledByCtrlC) {
                    onAbortRequested()
                }
                completed.deferred.complete(completed.result)
            }
            if (abortConnecting) {
                onAbortRequested()
                onEmitText("^C\r\n")
            }
        }

        return PromptInputStepResult(handled = handled, nextIndex = nextIndex)
    }

    private fun setActivePromptLocked(prompt: InteractivePromptSession?) {
        activePrompt = prompt
        _hiddenPromptActive.value = prompt?.echoInput == false
    }

    // Must be called while holding `promptLock`; collects terminal output into `termOut` without blocking I/O.
    private fun stepInteractivePromptLocked(
        prompt: InteractivePromptSession,
        text: String,
        startIndex: Int,
        termOut: StringBuilder
    ): Int {
        var i = startIndex
        while (i < text.length && !prompt.finished) {
            i = processPromptCharLocked(prompt, text, i, termOut)
        }
        return i
    }

    private fun processPromptCharLocked(
        prompt: InteractivePromptSession,
        text: String,
        index: Int,
        termOut: StringBuilder
    ): Int {
        val ch = text[index]
        return when {
            ch == '\u0003' -> {
                completePromptLocked(prompt, cancelled = true, termOut = termOut)
                index + 1
            }
            ch == '\r' || ch == '\n' -> {
                val endIndex = if (ch == '\r' && index + 1 < text.length && text[index + 1] == '\n') {
                    index + 1
                } else {
                    index
                }
                completePromptLocked(prompt, cancelled = false, termOut = termOut)
                endIndex + 1
            }
            ch == '\u007F' || ch == '\b' -> {
                erasePromptCodePoint(prompt, termOut)
                index + 1
            }
            ch == '\u001B' -> skipAnsiEscapeSequence(text, index) + 1
            ch >= ' ' -> {
                prompt.buffer.append(ch)
                if (prompt.echoInput) {
                    termOut.append(ch)
                }
                index + 1
            }
            else -> index + 1
        }
    }

    private fun completePromptLocked(prompt: InteractivePromptSession, cancelled: Boolean, termOut: StringBuilder) {
        if (activePrompt === prompt) setActivePromptLocked(null)
        prompt.finished = true
        if (cancelled) {
            pendingConnectingInput.clear()
            prompt.cancelledByCtrlC = true
            prompt.result = null
            termOut.append("^C\r\n")
        } else {
            prompt.result = prompt.buffer.toString()
            termOut.append("\r\n")
        }
    }
}

private fun erasePromptCodePoint(prompt: InteractivePromptSession, termOut: StringBuilder) {
    if (prompt.buffer.isEmpty()) return
    val lastCp = Character.codePointBefore(prompt.buffer, prompt.buffer.length)
    val charCount = Character.charCount(lastCp)
    prompt.buffer.delete(prompt.buffer.length - charCount, prompt.buffer.length)
    if (prompt.echoInput) {
        val width = WcWidth.width(lastCp).coerceAtLeast(1)
        repeat(width) { termOut.append("\b \b") }
    }
}

/**
 * Bridges JSch password, key-passphrase, and PAM `keyboard-interactive` authentication prompts
 * directly to `ShellSession.promptInTerminal(...)` so typing `ssh user@host` prompts inside the terminal.
 */
internal class TerminalJschUserInfo(
    private val sessionObj: ShellSession,
    private val userAtHost: String,
    initialPassword: String = "",
    initialPassphrase: String = "",
    private val allowInteractivePrompts: Boolean = true
) : UserInfo, UIKeyboardInteractive {

    private var currentPassword: String = initialPassword
    private var currentPassphrase: String = initialPassphrase
    private var presetPasswordTried: Boolean = false
    private var presetPassphraseTried: Boolean = false

    @Volatile internal var authAttempted: Boolean = false

    internal fun markAuthAttempted() {
        authAttempted = true
    }

    override fun getPassword(): String = if (sessionObj.connectingAbortedByUser) "" else currentPassword
    override fun getPassphrase(): String = if (sessionObj.connectingAbortedByUser) "" else currentPassphrase

    override fun promptPassword(message: String?): Boolean {
        if (sessionObj.connectingAbortedByUser) return false
        authAttempted = true
        val accepted = when {
            currentPassword.isNotEmpty() && !presetPasswordTried -> {
                presetPasswordTried = true
                true
            }
            !allowInteractivePrompts -> false
            else -> {
                val entered = runBlocking {
                    sessionObj.promptInTerminal("$userAtHost's password: ", echoInput = false)
                }
                if (entered != null && !sessionObj.connectingAbortedByUser) {
                    currentPassword = entered
                    true
                } else {
                    false
                }
            }
        }
        return accepted
    }

    override fun promptPassphrase(message: String?): Boolean {
        if (sessionObj.connectingAbortedByUser) return false
        authAttempted = true
        val accepted = when {
            currentPassphrase.isNotEmpty() && !presetPassphraseTried -> {
                presetPassphraseTried = true
                true
            }
            !allowInteractivePrompts -> false
            else -> {
                val entered = runBlocking {
                    sessionObj.promptInTerminal("Enter passphrase for key: ", echoInput = false)
                }
                if (entered != null && !sessionObj.connectingAbortedByUser) {
                    currentPassphrase = entered
                    true
                } else {
                    false
                }
            }
        }
        return accepted
    }

    override fun promptKeyboardInteractive(
        destination: String?,
        name: String?,
        instruction: String?,
        prompt: Array<out String>?,
        echo: BooleanArray?
    ): Array<String>? {
        val outcome: Array<String>? = when {
            sessionObj.connectingAbortedByUser -> null
            prompt == null -> emptyArray()
            else -> {
                authAttempted = true
                val canReusePreset = isSingleHiddenPasswordChallenge(prompt, echo) &&
                    currentPassword.isNotEmpty() &&
                    !presetPasswordTried
                when {
                    canReusePreset -> {
                        presetPasswordTried = true
                        arrayOf(currentPassword)
                    }
                    !allowInteractivePrompts -> null
                    else -> collectKeyboardInteractiveAnswers(instruction, prompt, echo)
                }
            }
        }
        return outcome
    }

    override fun promptYesNo(message: String?): Boolean {
        if (sessionObj.connectingAbortedByUser || !allowInteractivePrompts) return false
        val text = message?.trim().orEmpty()
        if (text.isNotEmpty()) {
            sessionObj.emulator.processText("${text.replace("\r\n", "\n").replace("\n", "\r\n")}\r\n")
        }
        val ans = runBlocking {
            sessionObj.promptInTerminal("Continue connecting (yes/no)? ", echoInput = true)
        }?.trim()?.lowercase()
        return !sessionObj.connectingAbortedByUser && (ans == "yes" || ans == "y")
    }

    override fun showMessage(message: String?) {
        if (!allowInteractivePrompts) return
        if (!message.isNullOrBlank()) {
            sessionObj.emulator.processText("${message.trim()}\r\n")
        }
    }

    private fun collectKeyboardInteractiveAnswers(
        instruction: String?,
        prompt: Array<out String>,
        echo: BooleanArray?
    ): Array<String>? {
        if (!instruction.isNullOrBlank()) {
            sessionObj.emulator.processText("${instruction.trim()}\r\n")
        }
        val answers = Array(prompt.size) { "" }
        var aborted = false
        var idx = 0
        while (idx < prompt.size && !aborted) {
            val rawLabel = prompt[idx].ifBlank { "$userAtHost's password: " }
            val label = if (rawLabel.endsWith(" ")) rawLabel else "$rawLabel "
            val shouldEcho = echo?.getOrNull(idx) ?: false
            val ans = if (sessionObj.connectingAbortedByUser) {
                null
            } else {
                runBlocking {
                    sessionObj.promptInTerminal(label, echoInput = shouldEcho)
                }
            }
            if (ans == null || sessionObj.connectingAbortedByUser) {
                aborted = true
            } else {
                answers[idx] = ans
                idx++
            }
        }
        return if (aborted) null else answers
    }
}

sealed interface SshComposeAuthPrompt {
    data class Password(val userAtHost: String, val message: String) : SshComposeAuthPrompt
    data class Passphrase(val userAtHost: String, val message: String) : SshComposeAuthPrompt
    data class KeyboardInteractive(
        val destination: String,
        val instruction: String,
        val prompts: List<Pair<String, Boolean>>
    ) : SshComposeAuthPrompt
    data class ConfirmHostKey(val message: String) : SshComposeAuthPrompt
}

sealed interface SshComposeAuthResponse {
    data class SecretText(val value: String) : SshComposeAuthResponse
    data class MultiAnswers(val answers: List<String>) : SshComposeAuthResponse
    data class YesNo(val accepted: Boolean) : SshComposeAuthResponse
    data object Cancelled : SshComposeAuthResponse
}

internal suspend fun <T> runCancellableBlockingWithBridge(
    onPrompt: suspend (SshComposeAuthPrompt) -> SshComposeAuthResponse,
    block: (CancellableComposePromptBridge) -> T
): T = suspendCancellableCoroutine { cont ->
    val bridge = CancellableComposePromptBridge(onPrompt = onPrompt)
    cont.invokeOnCancellation {
        bridge.abortAll()
    }
    SessionIoPool.scope.launch {
        val outcome = runCatching { block(bridge) }
        bridge.close()
        if (cont.isActive) {
            cont.resumeWith(outcome)
        }
    }
}

internal class CancellableComposePromptBridge(
    private val onPrompt: suspend (SshComposeAuthPrompt) -> SshComposeAuthResponse
) {
    private val aborted = AtomicBoolean(false)
    private val activeGate = AtomicReference<CompletableDeferred<SshComposeAuthResponse>?>(null)
    private val activeProbe = AtomicReference<Pair<Socket?, (() -> Unit)?>?>(null)
    private val activeSession = AtomicReference<Session?>(null)

    fun isAborted(): Boolean = aborted.get()

    fun registerProbe(socket: Socket?, canceller: (() -> Unit)?) {
        activeProbe.set(socket to canceller)
        if (isAborted()) {
            runCatching { canceller?.invoke() }
            runCatching { socket?.close() }
        }
    }

    fun clearProbe() {
        activeProbe.set(null)
    }

    fun attachSession(session: Session?) {
        activeSession.set(session)
        if (session != null && isAborted()) {
            runCatching { session.disconnect() }
        }
    }

    fun abortAll() {
        aborted.set(true)
        activeGate.getAndSet(null)?.complete(SshComposeAuthResponse.Cancelled)
        activeProbe.getAndSet(null)?.let { (sock, cb) ->
            runCatching { cb?.invoke() }
            runCatching { sock?.close() }
        }
        activeSession.get()?.let { sess -> runCatching { sess.disconnect() } }
    }

    fun promptBlocking(prompt: SshComposeAuthPrompt): SshComposeAuthResponse {
        if (isAborted()) return SshComposeAuthResponse.Cancelled
        val gate = CompletableDeferred<SshComposeAuthResponse>()
        activeGate.set(gate)
        return if (isAborted()) {
            activeGate.compareAndSet(gate, null)
            SshComposeAuthResponse.Cancelled
        } else {
            awaitPromptOrAbort(prompt, gate)
        }
    }

    fun close() {
        activeGate.getAndSet(null)?.complete(SshComposeAuthResponse.Cancelled)
    }

    private fun awaitPromptOrAbort(
        prompt: SshComposeAuthPrompt,
        gate: CompletableDeferred<SshComposeAuthResponse>
    ): SshComposeAuthResponse = runBlocking {
        val promptScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val promptTask = promptScope.async { onPrompt(prompt) }
        val gateTask = async { gate.await() }
        try {
            select<SshComposeAuthResponse> {
                promptTask.onAwait { it }
                gateTask.onAwait { it }
            }
        } catch (_: CancellationException) {
            SshComposeAuthResponse.Cancelled
        } finally {
            activeGate.compareAndSet(gate, null)
            promptTask.cancel()
            promptScope.cancel()
            gateTask.cancel()
        }
    }
}

internal class ComposePromptJschUserInfo(
    private val userAtHost: String,
    initialPassword: String,
    initialPassphrase: String,
    private val bridge: CancellableComposePromptBridge
) : UserInfo, UIKeyboardInteractive {
    private var currentPassword: String = initialPassword
    private var currentPassphrase: String = initialPassphrase
    private var presetPasswordTried = false
    private var presetPassphraseTried = false

    @Volatile
    var authAttempted: Boolean = false
        private set

    fun markAuthAttempted() {
        authAttempted = true
    }

    fun clearSecrets() {
        currentPassword = ""
        currentPassphrase = ""
    }

    override fun getPassword(): String = if (bridge.isAborted()) "" else currentPassword
    override fun getPassphrase(): String = if (bridge.isAborted()) "" else currentPassphrase

    override fun promptPassword(message: String?): Boolean {
        if (bridge.isAborted()) return false
        authAttempted = true
        return if (currentPassword.isNotEmpty() && !presetPasswordTried) {
            presetPasswordTried = true
            true
        } else {
            val resp = bridge.promptBlocking(SshComposeAuthPrompt.Password(userAtHost, message.orEmpty()))
            if (!bridge.isAborted() && resp is SshComposeAuthResponse.SecretText) {
                currentPassword = resp.value
                true
            } else {
                false
            }
        }
    }

    override fun promptPassphrase(message: String?): Boolean {
        if (bridge.isAborted()) return false
        authAttempted = true
        return if (currentPassphrase.isNotEmpty() && !presetPassphraseTried) {
            presetPassphraseTried = true
            true
        } else {
            val resp = bridge.promptBlocking(SshComposeAuthPrompt.Passphrase(userAtHost, message.orEmpty()))
            if (!bridge.isAborted() && resp is SshComposeAuthResponse.SecretText) {
                currentPassphrase = resp.value
                true
            } else {
                false
            }
        }
    }

    override fun promptYesNo(message: String?): Boolean {
        if (bridge.isAborted()) return false
        val resp = bridge.promptBlocking(SshComposeAuthPrompt.ConfirmHostKey(message.orEmpty()))
        return !bridge.isAborted() && resp is SshComposeAuthResponse.YesNo && resp.accepted
    }

    override fun showMessage(message: String?) = Unit

    override fun promptKeyboardInteractive(
        destination: String?,
        name: String?,
        instruction: String?,
        prompt: Array<out String>?,
        echo: BooleanArray?
    ): Array<String>? {
        val outcome: Array<String>? = when {
            bridge.isAborted() -> null
            prompt == null -> {
                authAttempted = true
                emptyArray()
            }
            else -> {
                authAttempted = true
                val canReusePreset = isSingleHiddenPasswordChallenge(prompt, echo) &&
                    currentPassword.isNotEmpty() &&
                    !presetPasswordTried
                if (canReusePreset) {
                    presetPasswordTried = true
                    arrayOf(currentPassword)
                } else {
                    val items = prompt.indices.map { idx ->
                        prompt[idx] to (echo?.getOrNull(idx) ?: false)
                    }
                    val resp = bridge.promptBlocking(
                        SshComposeAuthPrompt.KeyboardInteractive(
                            destination = destination ?: userAtHost,
                            instruction = instruction.orEmpty(),
                            prompts = items
                        )
                    )
                    if (!bridge.isAborted() &&
                        resp is SshComposeAuthResponse.MultiAnswers &&
                        resp.answers.size == prompt.size
                    ) {
                        resp.answers.toTypedArray()
                    } else {
                        null
                    }
                }
            }
        }
        return outcome
    }
}
