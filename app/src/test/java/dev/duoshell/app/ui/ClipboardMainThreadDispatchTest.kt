/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.components.QuickShelfEntry
import dev.duoshell.app.ui.components.QuickShelfEntryKind
import dev.duoshell.app.ui.components.QuickShelfLogic
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardMainThreadDispatchTest {

    @Test
    fun `background IO thread copy dispatches system clipboard and shelf updates onto main thread`() {
        val mainExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-main-looper")
        }
        try {
            val mainThreadId = mainExecutor.submit<Long> { Thread.currentThread().id }.get(5, TimeUnit.SECONDS)
            val recentClipboardItems = MutableStateFlow<List<String>>(emptyList())
            val quickShelfEntries = MutableStateFlow<List<QuickShelfEntry>>(emptyList())
            val clipWrites = CopyOnWriteArrayList<Pair<String, Long>>()
            val warnings = CopyOnWriteArrayList<String>()
            val completedLatch = CountDownLatch(1)

            val coordinator = ClipboardCopyCoordinator(
                dispatchOnMain = { block ->
                    if (Thread.currentThread().id == mainThreadId) {
                        block()
                    } else {
                        mainExecutor.execute(block)
                    }
                },
                writeSystemClipboard = { text ->
                    clipWrites.add(text to Thread.currentThread().id)
                    completedLatch.countDown()
                },
                isHiddenPromptActive = { false },
                onRecordInShelf = { text, isHiddenPrompt ->
                    recordClipboardAndShelfFlows(
                        recentClipboardItems = recentClipboardItems,
                        quickShelfEntries = quickShelfEntries,
                        text = text,
                        isHiddenPrompt = isHiddenPrompt
                    )
                },
                onWarn = { msg, _ -> warnings.add(msg) }
            )

            val session = ShellSession(
                initialTitle = "prod-host",
                isSandbox = false,
                onClipboardCopy = { text -> coordinator.copy(text, recordInShelf = true) }
            )
            val payload = "你好，Helix剪贴板\nline 2"
            val b64 = Base64.getEncoder().encodeToString(payload.toByteArray(Charsets.UTF_8))

            val callerThreadId = runBlocking {
                withContext(Dispatchers.IO) {
                    session.emulator.processText("\u001B]52;c;$b64\u0007")
                    Thread.currentThread().id
                }
            }

            assertTrue("Clipboard write did not reach main thread", completedLatch.await(5, TimeUnit.SECONDS))
            // Drain one more task on mainExecutor to guarantee onRecordInShelf finished too
            mainExecutor.submit {}.get(5, TimeUnit.SECONDS)

            assertTrue(warnings.isEmpty())
            assertEquals(1, clipWrites.size)
            assertEquals(payload, clipWrites[0].first)
            assertEquals(mainThreadId, clipWrites[0].second)
            assertTrue(callerThreadId != mainThreadId)
            assertEquals(listOf(payload), recentClipboardItems.value)
            assertEquals(listOf(QuickShelfEntry(payload, QuickShelfEntryKind.CLIPBOARD)), quickShelfEntries.value)
        } finally {
            mainExecutor.shutdownNow()
        }
    }

    @Test
    fun `main thread hop is fire and forget and never deadlocks with emulator lock`() {
        val mainExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-main-render")
        }
        try {
            val mainThreadId = mainExecutor.submit<Long> { Thread.currentThread().id }.get(5, TimeUnit.SECONDS)
            val mainRenderStarted = CountDownLatch(1)
            val ioInsideEmulatorCallback = CountDownLatch(1)
            val clipApplied = CountDownLatch(1)
            val written = AtomicReference<String?>(null)

            lateinit var session: ShellSession
            val coordinator = ClipboardCopyCoordinator(
                dispatchOnMain = { block ->
                    if (Thread.currentThread().id == mainThreadId) {
                        block()
                    } else {
                        mainExecutor.execute(block)
                    }
                },
                writeSystemClipboard = { text ->
                    written.set(text)
                    clipApplied.countDown()
                },
                isHiddenPromptActive = { session.isHiddenPromptActive },
                onRecordInShelf = { _, _ -> },
                onWarn = { _, _ -> }
            )
            session = ShellSession(
                initialTitle = "tmux-box",
                isSandbox = false,
                onClipboardCopy = { text ->
                    // Runs while IO thread holds TerminalEmulator's internal lock inside processBytes(...)
                    ioInsideEmulatorCallback.countDown()
                    Thread.sleep(20)
                    coordinator.copy(text, recordInShelf = true)
                }
            )

            // Main thread starts a render frame that waits to acquire emulator.withLock
            // while IO thread is inside processText -> onClipboardCopy.
            // If coordinator.copy blocked on mainExecutor, IO & main would AB-BA deadlock.
            val mainRenderFuture = mainExecutor.submit {
                mainRenderStarted.countDown()
                assertTrue(ioInsideEmulatorCallback.await(3, TimeUnit.SECONDS))
                session.emulator.withLock {
                    activeBuffer.dumpVisibleText()
                }
            }

            assertTrue(mainRenderStarted.await(5, TimeUnit.SECONDS))

            val ioThread = Thread({
                val b64 = Base64.getEncoder().encodeToString("no-deadlock".toByteArray(Charsets.UTF_8))
                session.emulator.processText("\u001BPtmux;\u001B\u001B]52;c;$b64\u0007\u001B\\")
            }, "test-ssh-io")
            ioThread.start()
            ioThread.join(5_000)

            assertFalse("IO thread hung waiting on main", ioThread.isAlive)
            mainRenderFuture.get(5, TimeUnit.SECONDS)
            assertTrue(clipApplied.await(5, TimeUnit.SECONDS))
            assertEquals("no-deadlock", written.get())
        } finally {
            mainExecutor.shutdownNow()
        }
    }

    @Test
    fun `hidden prompt gates block password leakage at both session and main thread stages`() = runBlocking {
        val pendingMainTasks = mutableListOf<() -> Unit>()
        val recentClipboardItems = MutableStateFlow<List<String>>(emptyList())
        val quickShelfEntries = MutableStateFlow<List<QuickShelfEntry>>(emptyList())
        val clipWrites = mutableListOf<String>()
        val hiddenFlag = AtomicBoolean(false)

        val coordinator = ClipboardCopyCoordinator(
            dispatchOnMain = { block -> pendingMainTasks.add(block) },
            writeSystemClipboard = { clipWrites.add(it) },
            isHiddenPromptActive = { hiddenFlag.get() },
            onRecordInShelf = { text, isHiddenPrompt ->
                recordClipboardAndShelfFlows(
                    recentClipboardItems = recentClipboardItems,
                    quickShelfEntries = quickShelfEntries,
                    text = text,
                    isHiddenPrompt = isHiddenPrompt
                )
            },
            onWarn = { _, _ -> }
        )

        // 1. Gate 1 in ShellSession blocks OSC 52 while masked password prompt is active
        val session = ShellSession(
            initialTitle = "ssh-prod",
            isSandbox = false,
            onClipboardCopy = { text -> coordinator.copy(text, recordInShelf = true) }
        )
        val promptDeferred = async {
            session.promptInTerminal("Password: ", echoInput = false)
        }
        yield()
        assertTrue(session.isHiddenPromptActive)

        val secretB64 = Base64.getEncoder().encodeToString("hunter2".toByteArray(Charsets.UTF_8))
        session.emulator.processText("\u001B]52;c;$secretB64\u0007")
        assertTrue(pendingMainTasks.isEmpty())
        assertTrue(clipWrites.isEmpty())

        // Finish prompt
        session.sendText("hunter2\r")
        assertEquals("hunter2", promptDeferred.await())
        assertFalse(session.isHiddenPromptActive)

        // 2. Gate 2a: hidden at call time, becomes false before main task runs -> STILL blocked from shelf
        hiddenFlag.set(true)
        coordinator.copy("captured-secret-1", recordInShelf = true)
        hiddenFlag.set(false)
        pendingMainTasks.removeFirst().invoke()
        assertTrue(recentClipboardItems.value.isEmpty())
        assertTrue(quickShelfEntries.value.isEmpty())

        // 3. Gate 2b: not hidden at call time, turns hidden before main task runs -> STILL blocked from shelf
        hiddenFlag.set(false)
        coordinator.copy("captured-secret-2", recordInShelf = true)
        hiddenFlag.set(true)
        pendingMainTasks.removeFirst().invoke()
        assertTrue(recentClipboardItems.value.isEmpty())
        assertTrue(quickShelfEntries.value.isEmpty())

        // 4. Normal copy when hiddenFlag == false updates clipboard & shelf cleanly
        hiddenFlag.set(false)
        coordinator.copy("safe-snippet", recordInShelf = true)
        pendingMainTasks.removeFirst().invoke()
        assertEquals(listOf("safe-snippet"), recentClipboardItems.value)
        assertEquals(listOf(QuickShelfEntry("safe-snippet", QuickShelfEntryKind.CLIPBOARD)), quickShelfEntries.value)
    }

    @Test
    fun `clipboard write exception logs warning without crashing IO caller or losing QuickShelf state`() {
        val recentClipboardItems = MutableStateFlow<List<String>>(emptyList())
        val quickShelfEntries = MutableStateFlow<List<QuickShelfEntry>>(emptyList())
        val warnings = mutableListOf<Pair<String, Throwable?>>()
        val clipAttempts = mutableListOf<String>()

        val coordinator = ClipboardCopyCoordinator(
            dispatchOnMain = { block -> block() },
            writeSystemClipboard = { text ->
                clipAttempts.add(text)
                throw SecurityException("OEM background clipboard restriction")
            },
            isHiddenPromptActive = { false },
            onRecordInShelf = { text, isHiddenPrompt ->
                recordClipboardAndShelfFlows(
                    recentClipboardItems = recentClipboardItems,
                    quickShelfEntries = quickShelfEntries,
                    text = text,
                    isHiddenPrompt = isHiddenPrompt
                )
            },
            onWarn = { msg, err -> warnings.add(msg to err) }
        )

        val session = ShellSession(
            initialTitle = "local",
            isSandbox = true,
            onClipboardCopy = { text -> coordinator.copy(text, recordInShelf = true) }
        )

        val b64 = Base64.getEncoder().encodeToString("important-command".toByteArray(Charsets.UTF_8))
        session.emulator.processText("\u001B]52;c;$b64\u0007")

        assertEquals(listOf("important-command"), clipAttempts)
        assertEquals(1, warnings.size)
        assertTrue(warnings[0].second is SecurityException)
        assertEquals(listOf("important-command"), recentClipboardItems.value)
        assertEquals(
            listOf(QuickShelfEntry("important-command", QuickShelfEntryKind.CLIPBOARD)),
            quickShelfEntries.value
        )

        // Dispatch failure is also caught and logged without escaping
        val dispatchFailWarnings = mutableListOf<String>()
        val failingDispatchCoordinator = ClipboardCopyCoordinator(
            dispatchOnMain = { throw IllegalStateException("Handler unavailable") },
            writeSystemClipboard = {},
            isHiddenPromptActive = { false },
            onRecordInShelf = { _, _ -> },
            onWarn = { msg, _ -> dispatchFailWarnings.add(msg) }
        )
        failingDispatchCoordinator.copy("test", recordInShelf = true)
        assertEquals(1, dispatchFailWarnings.size)
    }

    @Test
    fun `preserves QuickShelfLogic deduplication cap empty clear and recordInShelf false semantics`() {
        val recentClipboardItems = MutableStateFlow<List<String>>(emptyList())
        val quickShelfEntries = MutableStateFlow<List<QuickShelfEntry>>(emptyList())
        val clipWrites = mutableListOf<String>()

        val coordinator = ClipboardCopyCoordinator(
            dispatchOnMain = { block -> block() },
            writeSystemClipboard = { clipWrites.add(it) },
            isHiddenPromptActive = { false },
            onRecordInShelf = { text, isHiddenPrompt ->
                recordClipboardAndShelfFlows(
                    recentClipboardItems = recentClipboardItems,
                    quickShelfEntries = quickShelfEntries,
                    text = text,
                    isHiddenPrompt = isHiddenPrompt
                )
            },
            onWarn = { _, _ -> }
        )

        // Empty clear (`52;c;`) writes "" to system clipboard but does NOT pollute QuickShelf
        coordinator.copy("", recordInShelf = true)
        assertEquals(listOf(""), clipWrites)
        assertTrue(recentClipboardItems.value.isEmpty())
        assertTrue(quickShelfEntries.value.isEmpty())

        // recordInShelf = false (e.g. sketch upload path copy) writes system clipboard only
        coordinator.copy("/tmp/sketch.png", recordInShelf = false)
        assertEquals(listOf("", "/tmp/sketch.png"), clipWrites)
        assertTrue(recentClipboardItems.value.isEmpty())
        assertTrue(quickShelfEntries.value.isEmpty())

        // Respects QuickShelfLogic max-5 cap and newest-first deduplication
        for (idx in 1..6) {
            coordinator.copy("clip-$idx", recordInShelf = true)
        }
        assertEquals(QuickShelfLogic.MAX_SHELF_ENTRIES, recentClipboardItems.value.size)
        assertEquals(listOf("clip-6", "clip-5", "clip-4", "clip-3", "clip-2"), recentClipboardItems.value)

        coordinator.copy("clip-3", recordInShelf = true)
        assertEquals(listOf("clip-3", "clip-6", "clip-5", "clip-4", "clip-2"), recentClipboardItems.value)
        assertEquals(
            listOf("clip-3", "clip-6", "clip-5", "clip-4", "clip-2").map {
                QuickShelfEntry(it, QuickShelfEntryKind.CLIPBOARD)
            },
            quickShelfEntries.value
        )
    }
}
