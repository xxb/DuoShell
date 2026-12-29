/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshInteractiveAuthTest {

    @Test
    fun `isSingleHiddenPasswordChallenge accepts plain hidden password and rejects OTP or echoing prompts`() {
        assertTrue(isSingleHiddenPasswordChallenge(arrayOf("Password:"), booleanArrayOf(false)))
        assertTrue(isSingleHiddenPasswordChallenge(arrayOf("dev@host's password: "), null))

        assertFalse(isSingleHiddenPasswordChallenge(arrayOf("Password:"), booleanArrayOf(true)))
        assertFalse(isSingleHiddenPasswordChallenge(arrayOf("Password:", "Code:"), booleanArrayOf(false, false)))
        assertFalse(isSingleHiddenPasswordChallenge(emptyArray(), booleanArrayOf()))
        assertFalse(isSingleHiddenPasswordChallenge(arrayOf("Username:"), booleanArrayOf(false)))
        assertFalse(isSingleHiddenPasswordChallenge(arrayOf("One-time password:"), booleanArrayOf(false)))
        assertFalse(isSingleHiddenPasswordChallenge(arrayOf("OTP password:"), booleanArrayOf(false)))
        assertFalse(isSingleHiddenPasswordChallenge(arrayOf("Verification password:"), booleanArrayOf(false)))
        assertFalse(isSingleHiddenPasswordChallenge(arrayOf("Token password:"), booleanArrayOf(false)))
        assertFalse(isSingleHiddenPasswordChallenge(arrayOf("Security code password:"), booleanArrayOf(false)))
    }

    @Test
    fun `TerminalPromptCoordinator tracks hidden state handles ANSI escapes wide backspace and CRLF`() = runTest {
        val coordinator = TerminalPromptCoordinator()
        val emitted = StringBuilder()
        var abortedCount = 0

        assertTrue(coordinator.isIdle())
        assertFalse(coordinator.isHiddenPromptActive)
        assertFalse(coordinator.hiddenPromptActive.value)

        // Echoing prompt with CJK char + ANSI arrow escape + backspace + CRLF
        val echoDeferred = async {
            coordinator.promptInTerminal(
                promptText = "login as: ",
                echoInput = true,
                isAborted = { false },
                onEmitText = { emitted.append(it) },
                onAbortRequested = { abortedCount++ }
            )
        }
        testScheduler.runCurrent()
        assertFalse(coordinator.isHiddenPromptActive)
        assertFalse(coordinator.isIdle())

        val step1 = coordinator.consumeInputChunk(
            text = "a\u001B[A中\u007Fb\r\nNEXT",
            startIndex = 0,
            isConnectingWithoutRemoteOut = { false },
            onEmitText = { emitted.append(it) },
            onAbortRequested = { abortedCount++ }
        )
        assertTrue(step1.handled)
        assertEquals("a\u001B[A中\u007Fb\r\n".length, step1.nextIndex)
        assertEquals("ab", echoDeferred.await())
        assertEquals(0, abortedCount)
        assertTrue(emitted.toString().contains("login as: a中\b \b\b \bb\r\n"))

        // Hidden prompt sets hiddenPromptActive=true and never echoes characters or backspaces
        emitted.clear()
        val secretDeferred = async {
            coordinator.promptInTerminal(
                promptText = "Password: ",
                echoInput = false,
                isAborted = { false },
                onEmitText = { emitted.append(it) },
                onAbortRequested = { abortedCount++ }
            )
        }
        testScheduler.runCurrent()
        assertTrue(coordinator.isHiddenPromptActive)
        assertTrue(coordinator.hiddenPromptActive.value)

        coordinator.consumeInputChunk(
            text = "p@ssx\u007F!\n",
            startIndex = 0,
            isConnectingWithoutRemoteOut = { false },
            onEmitText = { emitted.append(it) },
            onAbortRequested = { abortedCount++ }
        )
        assertEquals("p@ss!", secretDeferred.await())
        assertFalse(coordinator.isHiddenPromptActive)
        assertFalse(coordinator.hiddenPromptActive.value)
        assertEquals("Password: \r\n", emitted.toString())
    }

    @Test
    fun `TerminalPromptCoordinator buffers connecting typeahead drains atomically and handles Ctrl-C`() = runTest {
        val coordinator = TerminalPromptCoordinator()
        val emitted = StringBuilder()
        var abortCount = 0

        // Queue typeahead during CONNECTING
        val queuedStep = coordinator.consumeInputChunk(
            text = "ls -la\n",
            startIndex = 0,
            isConnectingWithoutRemoteOut = { true },
            onEmitText = { emitted.append(it) },
            onAbortRequested = { abortCount++ }
        )
        assertTrue(queuedStep.handled)
        assertFalse(coordinator.isIdle())

        var drainedBytes = ByteArray(0)
        coordinator.withLockAndDrainPending { drainedBytes = it }
        assertEquals("ls -la\n", String(drainedBytes, Charsets.UTF_8))
        assertTrue(coordinator.isIdle())

        // Ctrl+C during CONNECTING clears queued input and invokes abort callback
        coordinator.consumeInputChunk(
            text = "partial",
            startIndex = 0,
            isConnectingWithoutRemoteOut = { true },
            onEmitText = { emitted.append(it) },
            onAbortRequested = { abortCount++ }
        )
        val ctrlCStep = coordinator.consumeInputChunk(
            text = "ignored\u0003tail",
            startIndex = 0,
            isConnectingWithoutRemoteOut = { true },
            onEmitText = { emitted.append(it) },
            onAbortRequested = { abortCount++ }
        )
        assertTrue(ctrlCStep.handled)
        assertEquals("ignored\u0003".length, ctrlCStep.nextIndex)
        assertEquals(1, abortCount)
        assertTrue(emitted.toString().endsWith("^C\r\n"))
        assertTrue(coordinator.isIdle())
    }

    @Test
    fun `TerminalPromptCoordinator cleans up hiddenPromptActive on coroutine cancel and pre-aborted prompt`() =
        runTest {
            val coordinator = TerminalPromptCoordinator()
            val emitted = StringBuilder()

            // Pre-aborted prompt returns null without emitting text or enabling hidden flag
            val abortedResult = coordinator.promptInTerminal(
                promptText = "Password: ",
                echoInput = false,
                isAborted = { true },
                onEmitText = { emitted.append(it) },
                onAbortRequested = {}
            )
            assertNull(abortedResult)
            assertEquals("", emitted.toString())
            assertFalse(coordinator.isHiddenPromptActive)

            // Coroutine cancellation while waiting clears activePrompt and hidden flag
            val promptJob = launch {
                coordinator.promptInTerminal(
                    promptText = "Password: ",
                    echoInput = false,
                    isAborted = { false },
                    onEmitText = { emitted.append(it) },
                    onAbortRequested = {}
                )
            }
            testScheduler.runCurrent()
            assertTrue(coordinator.isHiddenPromptActive)
            promptJob.cancel()
            testScheduler.runCurrent()
            assertFalse(coordinator.isHiddenPromptActive)
            assertFalse(coordinator.hiddenPromptActive.value)
            assertTrue(coordinator.isIdle())
        }

    @Test
    fun `TerminalJschUserInfo reuses preset password once and enforces yes-no host key confirmation`() {
        val session = ShellSession(initialTitle = "local", isSandbox = true)
        val userInfo = TerminalJschUserInfo(
            sessionObj = session,
            userAtHost = "ops@example.com",
            initialPassword = "preset-password",
            initialPassphrase = "preset-passphrase",
            allowInteractivePrompts = false
        )

        // First password/passphrase attempt uses preset; second attempt refuses when non-interactive
        assertTrue(userInfo.promptPassword("Password:"))
        assertEquals("preset-password", userInfo.password)
        assertTrue(userInfo.authAttempted)
        assertFalse(userInfo.promptPassword("Password:"))

        assertTrue(userInfo.promptPassphrase("Passphrase:"))
        assertEquals("preset-passphrase", userInfo.passphrase)
        assertFalse(userInfo.promptPassphrase("Passphrase:"))

        // Interactive yes/no prompt accepts "y" and rejects "no"
        val interactiveInfo = TerminalJschUserInfo(
            sessionObj = session,
            userAtHost = "ops@example.com",
            allowInteractivePrompts = true
        )
        val acceptedRef = AtomicReference<Boolean?>()
        val thread = Thread {
            acceptedRef.set(interactiveInfo.promptYesNo("The authenticity of host cannot be established."))
        }.apply { start() }

        val deadline = System.currentTimeMillis() + 1_500L
        while (!session.emulator.activeBuffer.dumpVisibleText().contains("Continue connecting (yes/no)?") &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(15)
        }
        session.sendText("y\n")
        thread.join(2_000L)
        assertEquals(true, acceptedRef.get())
    }

    @Test
    fun `ComposePromptJschUserInfo rejects preset password for OTP prompts clears secrets and aborts probes`() {
        val promptCount = AtomicInteger(0)
        val seenPrompt = AtomicReference<SshComposeAuthPrompt?>()
        val bridge = CancellableComposePromptBridge { prompt ->
            promptCount.incrementAndGet()
            seenPrompt.set(prompt)
            when (prompt) {
                is SshComposeAuthPrompt.KeyboardInteractive ->
                    SshComposeAuthResponse.MultiAnswers(listOf("123456"))
                is SshComposeAuthPrompt.ConfirmHostKey ->
                    SshComposeAuthResponse.YesNo(true)
                else -> SshComposeAuthResponse.Cancelled
            }
        }
        val userInfo = ComposePromptJschUserInfo(
            userAtHost = "ops@example.com",
            initialPassword = "saved-password",
            initialPassphrase = "saved-passphrase",
            bridge = bridge
        )

        // OTP challenge must NOT auto-submit saved-password; must prompt Compose callback instead
        val otpAnswers = userInfo.promptKeyboardInteractive(
            destination = "ops@example.com",
            name = "2fa",
            instruction = "Enter OTP",
            prompt = arrayOf("One-time password:"),
            echo = booleanArrayOf(false)
        )
        assertArrayEquals(arrayOf("123456"), otpAnswers)
        assertEquals(1, promptCount.get())
        assertTrue(seenPrompt.get() is SshComposeAuthPrompt.KeyboardInteractive)

        // Plain hidden password challenge still reuses preset password once
        val plainAnswers = userInfo.promptKeyboardInteractive(
            destination = "ops@example.com",
            name = "",
            instruction = "",
            prompt = arrayOf("Password:"),
            echo = booleanArrayOf(false)
        )
        assertArrayEquals(arrayOf("saved-password"), plainAnswers)
        assertEquals(1, promptCount.get())

        assertTrue(userInfo.promptYesNo("Accept host key?"))
        assertEquals(2, promptCount.get())

        userInfo.clearSecrets()
        assertEquals("", userInfo.password)
        assertEquals("", userInfo.passphrase)

        // abortAll invokes registered probe canceller and short-circuits subsequent prompts
        val cancellerCalled = AtomicBoolean(false)
        val dummySocket = Socket()
        bridge.registerProbe(dummySocket) { cancellerCalled.set(true) }
        bridge.abortAll()
        assertTrue(bridge.isAborted())
        assertTrue(cancellerCalled.get())
        assertEquals(
            SshComposeAuthResponse.Cancelled,
            bridge.promptBlocking(SshComposeAuthPrompt.Password("ops@example.com", "Password:"))
        )

        // Late probe registration after abort cancels immediately
        val lateCancellerCalled = AtomicBoolean(false)
        bridge.registerProbe(null) { lateCancellerCalled.set(true) }
        assertTrue(lateCancellerCalled.get())

        // Waitable prompt unblocks cleanly if close() is invoked
        val neverPrompt = CompletableDeferred<SshComposeAuthResponse>()
        val closeBridge = CancellableComposePromptBridge { neverPrompt.await() }
        closeBridge.close()
        assertFalse(closeBridge.isAborted())
    }

    @Test
    fun `TerminalPromptCoordinator does not deadlock when abort occurs during prompt emission`() = runTest {
        val coordinator = TerminalPromptCoordinator()
        val aborted = AtomicBoolean(false)

        val result = coordinator.promptInTerminal(
            promptText = "Password: ",
            echoInput = false,
            isAborted = { aborted.get() },
            onEmitText = {
                // Simulate abortConnectingSshSession() running between initial check and promptLock acquisition
                aborted.set(true)
                coordinator.cancelActiveAndClearPending()
            },
            onAbortRequested = {}
        )

        assertNull(result)
        assertFalse(coordinator.isHiddenPromptActive)
        assertFalse(coordinator.hiddenPromptActive.value)
        assertTrue(coordinator.isIdle())
    }
}
