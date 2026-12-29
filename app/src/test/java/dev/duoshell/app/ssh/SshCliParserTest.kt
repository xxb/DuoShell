/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshCliParserTest {

    @Test
    fun `parses standard ssh user at host and port flag variants`() {
        val r1 = SshCliParser.parse("ssh dev@192.0.2.42")
        assertTrue(r1 is SshCliParseResult.Success)
        val req1 = (r1 as SshCliParseResult.Success).request
        assertEquals("dev", req1.username)
        assertEquals("192.0.2.42", req1.host)
        assertEquals(22, req1.port)
        assertEquals("", req1.remoteCommand)

        val r2 = SshCliParser.parse("ssh -p 2222 admin@example.org tmux attach")
        val req2 = (r2 as SshCliParseResult.Success).request
        assertEquals("admin", req2.username)
        assertEquals("example.org", req2.host)
        assertEquals(2222, req2.port)
        assertEquals("tmux attach", req2.remoteCommand)

        val r3 = SshCliParser.parse("ssh devbox.local -l operator -p2200")
        val req3 = (r3 as SshCliParseResult.Success).request
        assertEquals("operator", req3.username)
        assertEquals("devbox.local", req3.host)
        assertEquals(2200, req3.port)

        val r4 = SshCliParser.parse("ssh root@[fe80::1]:2022")
        val req4 = (r4 as SshCliParseResult.Success).request
        assertEquals("root", req4.username)
        assertEquals("fe80::1", req4.host)
        assertEquals(2022, req4.port)

        // POSIX double-quote backslash rules: preserve `\n` while unescaping `\"` and `\\`
        val r5 = SshCliParser.parse("""ssh user@example.org "printf '%s\n' \"hi\\there\""""")
        val req5 = (r5 as SshCliParseResult.Success).request
        assertEquals("""printf '%s\n' "hi\there"""", req5.remoteCommand)
    }

    @Test
    fun `parses identity files and config path flags cleanly`() {
        val r1 = SshCliParser.parse("ssh -i ~/.ssh/id_ed25519 alias")
        assertTrue(r1 is SshCliParseResult.Success)
        val req1 = (r1 as SshCliParseResult.Success).request
        assertEquals("alias", req1.host)
        assertEquals("~/.ssh/id_ed25519", req1.identityPath)
        assertEquals(listOf("~/.ssh/id_ed25519"), req1.identityFiles)
        assertNull(req1.configPath)
        assertFalse(req1.hasExplicitPort)

        val rExplicitDefaultPort = SshCliParser.parse("ssh -p 22 alias")
        val reqExplicit = (rExplicitDefaultPort as SshCliParseResult.Success).request
        assertEquals(22, reqExplicit.port)
        assertTrue(reqExplicit.hasExplicitPort)

        val rColonPort = SshCliParser.parse("ssh alias:2222")
        val reqColon = (rColonPort as SshCliParseResult.Success).request
        assertEquals(2222, reqColon.port)
        assertTrue(reqColon.hasExplicitPort)

        val r2 = SshCliParser.parse("ssh -F ~/.ssh/my_config -i ~/.ssh/work_key -i ~/.ssh/id_rsa deploy@prod")
        val req2 = (r2 as SshCliParseResult.Success).request
        assertEquals("prod", req2.host)
        assertEquals("deploy", req2.username)
        assertEquals("~/.ssh/my_config", req2.configPath)
        assertEquals(listOf("~/.ssh/work_key", "~/.ssh/id_rsa"), req2.identityFiles)
        assertEquals("~/.ssh/work_key", req2.identityPath)

        // Attached flag forms & post-destination flags before remote command
        val r3 = SshCliParser.parse("ssh -oStrictHostKeyChecking=no -i~/.ssh/k1 prod -F~/.ssh/c2 -l ops uname -a")
        val req3 = (r3 as SshCliParseResult.Success).request
        assertEquals("prod", req3.host)
        assertEquals("ops", req3.username)
        assertEquals("~/.ssh/k1", req3.identityPath)
        assertEquals("~/.ssh/c2", req3.configPath)
        assertEquals("uname -a", req3.remoteCommand)

        // Remote command flags after command starts must not be hijacked as SSH flags
        val r4 = SshCliParser.parse("ssh prod ls -i -F")
        val req4 = (r4 as SshCliParseResult.Success).request
        assertEquals(emptyList<String>(), req4.identityFiles)
        assertNull(req4.configPath)
        assertEquals("ls -i -F", req4.remoteCommand)
    }

    @Test
    fun `returns usage error on bare ssh or invalid port`() {
        assertTrue(SshCliParser.parse("ssh") is SshCliParseResult.Error)
        assertTrue(SshCliParser.parse("ssh -p 99999 user@example.com") is SshCliParseResult.Error)
        assertTrue(SshCliParser.parse("ssh -p") is SshCliParseResult.Error)
        assertTrue(SshCliParser.parse("ssh -i") is SshCliParseResult.Error)
        assertTrue(SshCliParser.parse("ssh -F") is SshCliParseResult.Error)
    }

    @Test
    fun `in-terminal masked password prompt captures secret without echoing characters`() = runTest {
        val session = ShellSession(initialTitle = "local", isSandbox = true)

        val deferredSecret = async {
            session.promptInTerminal("dev@example.org's password: ", echoInput = false)
        }
        testScheduler.runCurrent()

        // Type secret + typo + backspace + Enter (\r)
        session.sendText("s3cr3tx\u007F!\r")
        val secret = deferredSecret.await()
        assertEquals("s3cr3t!", secret)

        // Secret characters must never appear in terminal screen buffer
        val visible = session.emulator.activeBuffer.dumpVisibleText()
        assertTrue(visible.contains("dev@example.org's password:"))
        assertFalse("Masked password must not echo to terminal screen", visible.contains("s3cr3t"))

        // Verify Ctrl+C cancels prompt cleanly
        val cancelled = async {
            session.promptInTerminal("login as: ", echoInput = true)
        }
        testScheduler.runCurrent()
        session.sendText("ab\u0003")
        assertNull(cancelled.await())

        // Verify remote bracketed-paste / alt-screen modes reset cleanly when returning to local shell
        session.emulator.processText("\u001B[?1049h\u001B[?2004h")
        assertTrue(session.emulator.bracketedPasteMode)
        session.emulator.resetSessionModes()
        assertFalse(session.emulator.bracketedPasteMode)
        assertEquals("help", String(session.emulator.encodePaste("help"), Charsets.UTF_8))
    }

    @Test
    fun `local shell preserves multiline paste stdin order and terminates process group on Ctrl-C`() {
        val session = ShellSession(initialTitle = "local", isSandbox = true)

        // 1. Multiline paste into `cat` + Ctrl+D must preserve exact FIFO line order
        session.sendText("cat\nline-one\nline-two\nline-three\n\u0004")
        val deadline1 = System.currentTimeMillis() + 3000L
        while (session.localProcess != null && System.currentTimeMillis() < deadline1) {
            Thread.sleep(25)
        }
        assertNull("cat should exit cleanly after ordered EOF", session.localProcess)
        val screen1 = session.emulator.activeBuffer.dumpVisibleText()
        val idx1 = screen1.lastIndexOf("line-one")
        val idx2 = screen1.lastIndexOf("line-two")
        val idx3 = screen1.lastIndexOf("line-three")
        assertTrue("Expected ordered lines in output, got:\n$screen1", idx1 >= 0 && idx2 > idx1 && idx3 > idx2)

        // 2. Compound command `sleep 30; printf ...` must terminate whole process group immediately on Ctrl+C
        session.sendText("sleep 30; printf '%s%s\\n' AFTER_ SLEEP\n")
        val deadlineStart = System.currentTimeMillis() + 1500L
        while (session.localProcess == null && System.currentTimeMillis() < deadlineStart) {
            Thread.sleep(15)
        }
        Thread.sleep(80) // allow `sh` to fork `sleep 30`
        session.sendText("\u0003")
        val deadlineKill = System.currentTimeMillis() + 2000L
        while (session.localProcess != null && System.currentTimeMillis() < deadlineKill) {
            Thread.sleep(25)
        }
        assertNull("Foreground process group must exit promptly after Ctrl+C", session.localProcess)
        assertFalse(session.emulator.activeBuffer.dumpVisibleText().contains("AFTER_SLEEP"))
    }

    @Test
    fun `background child exit does not clobber newer foreground process stdin or Ctrl-C ownership`() {
        val session = ShellSession(initialTitle = "local", isSandbox = true)

        // Start a wrapper shell whose background child retains stdout for ~250ms while wrapper exits immediately
        session.sendText("sleep 0.25 &\n")
        val waitWrapperExit = System.currentTimeMillis() + 1500L
        while (session.localProcess?.isAlive != false && System.currentTimeMillis() < waitWrapperExit) {
            Thread.sleep(15)
        }

        // Launch an unbuffered line-reading foreground shell loop and buffer partial line BEFORE `sleep 0.25` exits
        session.sendText("while IFS= read -r l; do printf 'OUT:%s\\n' \"\$l\"; done\n")
        val waitReaderStart = System.currentTimeMillis() + 1500L
        while (session.localProcess?.isAlive != true && System.currentTimeMillis() < waitReaderStart) {
            Thread.sleep(15)
        }
        session.sendText("keep-")

        // Wait past `sleep 0.25` completion so the old reader's `finally` runs
        Thread.sleep(350)

        // Foreground loop must still own `localProcess` and preserve partial `stdinLineBuf` ("keep-")
        assertNotNull("Background reader cleanup must not clear newer foreground process", session.localProcess)
        assertTrue(session.localProcess!!.isAlive)

        session.sendText("alive\n")
        val waitOut = System.currentTimeMillis() + 1500L
        while (!session.emulator.activeBuffer.dumpVisibleText().contains("OUT:keep-alive") &&
            System.currentTimeMillis() < waitOut
        ) {
            Thread.sleep(20)
        }
        assertTrue(session.emulator.activeBuffer.dumpVisibleText().contains("OUT:keep-alive"))

        // Ctrl+C must still terminate the foreground loop cleanly
        session.sendText("\u0003")
        val waitKill = System.currentTimeMillis() + 2000L
        while (session.localProcess != null && System.currentTimeMillis() < waitKill) {
            Thread.sleep(20)
        }
        assertNull(session.localProcess)
    }

    @Test
    fun `multiline paste across echoing username and masked password prompts never echoes password`() = runTest {
        val session = ShellSession(initialTitle = "local", isSandbox = true)
        session.updateState(ConnectionState.CONNECTING)

        val authFlow = async {
            val username = session.promptInTerminal("login as: ", echoInput = true)
            val password = session.promptInTerminal("$username@example.org's password: ", echoInput = false)
            username to password
        }
        testScheduler.runCurrent()

        // Single paste containing BOTH username and secret while `login as:` is active
        // (before coroutine resumes to install `password:`!)
        session.sendText("alice\nTopSecretPass!\n")

        val (resolvedUser, resolvedPass) = authFlow.await()
        assertEquals("alice", resolvedUser)
        assertEquals("TopSecretPass!", resolvedPass)

        val visible = session.emulator.activeBuffer.dumpVisibleText()
        assertTrue(visible.contains("login as: alice"))
        assertTrue(visible.contains("alice@example.org's password:"))
        assertFalse(
            "Password pasted after echoing username prompt must never echo into terminal history",
            visible.contains("TopSecretPass")
        )
    }

    @Test
    fun `ctrl-c at keyboard-interactive prompt aborts connection job and blocks fallback password auth`() {
        val session = ShellSession(initialTitle = "local", isSandbox = true)
        session.updateState(ConnectionState.CONNECTING)
        val fakeConnectJob = kotlinx.coroutines.Job()
        session.readerJob = fakeConnectJob

        val userInfo = TerminalJschUserInfo(
            sessionObj = session,
            userAtHost = "dev@example.org",
            initialPassword = "saved-vault-password"
        )

        val resultRef = java.util.concurrent.atomic.AtomicReference<Array<String>?>(arrayOf("sentinel"))
        val authThread = Thread {
            val res = userInfo.promptKeyboardInteractive(
                destination = "dev@example.org",
                name = "",
                instruction = "Two-factor challenge",
                prompt = arrayOf("Verification code:"),
                echo = booleanArrayOf(false)
            )
            resultRef.set(res)
        }.apply { start() }

        val waitPrompt = System.currentTimeMillis() + 1500L
        while (!session.emulator.activeBuffer.dumpVisibleText().contains("Verification code:") &&
            System.currentTimeMillis() < waitPrompt
        ) {
            Thread.sleep(15)
        }

        // User cancels authentication with Ctrl+C
        session.sendText("\u0003")
        authThread.join(2000L)

        assertNull("Keyboard-interactive prompt must return null on Ctrl+C", resultRef.get())
        assertTrue("Active SSH connection job must be cancelled on prompt Ctrl+C", fakeConnectJob.isCancelled)
        assertTrue(session.connectingAbortedByUser)
        assertFalse(
            "Fallback password auth must not proceed or auto-submit saved password after Ctrl+C",
            userInfo.promptPassword("Password:")
        )
        assertEquals("", userInfo.password)
    }

    @Test
    fun `large multiline paste of thousands of lines executes iteratively without StackOverflowError`() {
        val session = ShellSession(initialTitle = "local", isSandbox = true)
        val hugePaste = "\n".repeat(8000) + "size\n"
        session.sendText(hugePaste)
        assertTrue(session.emulator.activeBuffer.dumpVisibleText().contains("Active PTY Geometry:"))
    }

    @Test
    fun `destroyLocalProcessWithDescendants terminates child processes when setsid is unavailable`() {
        val shBin = System.getenv("PATH")
            ?.split(':')
            ?.map { java.io.File(it, "sh") }
            ?.firstOrNull { it.isFile && it.canExecute() }
            ?.absolutePath
            ?: "/bin/sh"
        val proc = ProcessBuilder(shBin, "-c", "sleep 30; printf '%s%s\\n' AFTER_ SLEEP")
            .redirectErrorStream(true)
            .start()
        val output = StringBuilder()
        val eofReached = java.util.concurrent.atomic.AtomicBoolean(false)
        val readerThread = Thread {
            runCatching {
                proc.inputStream.bufferedReader().use { reader ->
                    output.append(reader.readText())
                }
            }
            eofReached.set(true)
        }.apply { start() }

        Thread.sleep(80)
        destroyLocalProcessWithDescendants(proc)

        assertTrue(
            "Wrapper shell must exit promptly after descendant cleanup",
            proc.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
        )
        readerThread.join(2000L)
        assertTrue("Child sleep process must be killed so stdout reaches EOF", eofReached.get())
        assertFalse(output.toString().contains("AFTER_SLEEP"))
    }
}
