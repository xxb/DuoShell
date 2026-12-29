/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteRegistry
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookReaderParserAndPaginationTest {

    @Test
    fun `extractFromEmulator strips hct chrome joins scrollback wraps and keeps semantic tiers`() {
        val term = TerminalEmulator(initialCols = 48, initialRows = 8, maxScrollback = 100)
        // Enter alternate screen simulating hct UI wrapper
        term.processText("\u001B[?1049h\u001B[H")
        term.processText("[ ⏏ ] [ ▾ main ] ╱ [ 1:agy ] [ + ]        [ ? ]\r\n")
        term.processText("\u001B[38;2;102;102;102mReading src/ui.rs...\u001B[0m\r\n")
        term.processText("\u001B[1m## 最终方案\u001B[0m\r\n")
        term.processText("‹ 完成优化并保留对比度。\u001B[4;48H\r\n")
        term.processText("│ 关键代码路径已验证 │\r\n")
        term.processText("\u001B[8;1HCodex 5h ███████░ 88%                  ▼ BOT")

        val hctDoc = BookReaderParser.extractFromEmulator(term, "tab-1")
        val textWithProcess = hctDoc.toPlainText(hideProcess = false)
        assertFalse("Top tab bar must be stripped", textWithProcess.contains("[ ⏏ ]"))
        assertFalse("Bottom status bar must be stripped", textWithProcess.contains("Codex 5h"))
        assertFalse("Left bookmark chevron must be stripped", textWithProcess.startsWith("‹"))
        assertTrue(textWithProcess.contains("Reading src/ui.rs..."))
        assertTrue(textWithProcess.contains("## 最终方案"))
        assertTrue(textWithProcess.contains("完成优化并保留对比度。"))
        assertTrue(textWithProcess.contains("关键代码路径已验证"))

        val bodyOnly = hctDoc.toPlainText(hideProcess = true)
        assertFalse(bodyOnly.contains("Reading src/ui.rs..."))
        assertTrue(bodyOnly.contains("## 最终方案"))

        // Primary buffer scrollback + live rows extraction preserves earlier turns
        term.processText("\u001B[?1049l")
        for (i in 1..12) {
            term.processText("Line $i of earlier context.\r\n")
        }
        val primaryDoc = BookReaderParser.extractFromEmulator(term, "ssh-main")
        assertEquals(BookContentKind.TERMINAL, primaryDoc.contentKind)
        assertFalse(primaryDoc.defaultCompactMode)
        val full = primaryDoc.toPlainText(hideProcess = false)
        assertTrue(full.contains("Line 1 of earlier context."))
        assertTrue(full.contains("Line 12 of earlier context."))
    }

    @Test
    fun `extractFromEmulator preserves truecolor white and colored headings merges cjk wraps and strips flush hct tabs`() {
        val term = TerminalEmulator(initialCols = 42, initialRows = 8, maxScrollback = 100)
        // Enter hct alt screen on compact 42-col width
        term.processText("\u001B[?1049h\u001B[H")
        term.processText("  ⏏   ▾ main ╱ 1:agy   +               ? \r\n")
        term.processText("\u001B[38;2;148;163;184mThinking step...\u001B[0m\r\n")
        term.processText("\u001B[1;38;2;88;166;255m# 最终输出\u001B[0m\r\n")
        // Mid-row edge chevrons flush against text without spaces
        term.processText("\u001B[4;1H‹\u001B[38;2;255;255;255m这是在手机窄屏下显示的正文第一行内容，共\u001B[4;42H›\r\n")
        term.processText("\u001B[38;2;229;231;235m二十字左右仍应自动合并成完整段落。\u001B[0m\r\n")
        // Bold sentence ending in period should stay Paragraph, not Heading; Markdown table rows become table CodeBlock
        term.processText("\u001B[1mAll 42 tests passed cleanly.\u001B[0m\r\n")
        term.processText("| ColA | ColB |\r\n")
        term.processText("\u001B[8;1H Agy 5h 82%                          ✓ ")

        val doc = BookReaderParser.extractFromEmulator(term, "mobile-agy")
        val bodyOnly = doc.toPlainText(hideProcess = true)
        assertFalse("Top bar must be stripped", bodyOnly.contains("⏏"))
        assertFalse("Narrow Agy/Copied footer must be stripped", bodyOnly.contains("Agy"))
        assertFalse("Slate muted step must be hidden in body-only", bodyOnly.contains("Thinking step..."))
        assertTrue("Blue bold TrueColor heading must survive body-only", bodyOnly.contains("# 最终输出"))
        assertFalse("Flush left ‹ chevron must be stripped", bodyOnly.contains("‹这是"))
        assertFalse("Flush right › chevron must be stripped", bodyOnly.contains("共›"))
        assertTrue(
            "42-col wrapped CJK lines (~20 chars) must merge cleanly",
            bodyOnly.contains("这是在手机窄屏下显示的正文第一行内容，共二十字左右仍应自动合并成完整段落。")
        )
        assertTrue(
            "Short bold sentence ending with period must remain Paragraph",
            doc.blocks.any { it is BookBlock.Paragraph && it.toPlainCopyText() == "All 42 tests passed cleanly." }
        )
        assertTrue(
            "Pipe table preserved as CodeBlock(table)",
            doc.blocks.any { it is BookBlock.CodeBlock && it.language == "table" && it.lines.contains("| ColA | ColB |") }
        )
        assertTrue("Table line preserved in plain text", bodyOnly.contains("| ColA | ColB |"))
    }

    @Test
    fun `book reader coordinator isolates IO triggers from main dismiss stale loads and suspending delays`() {
        val mainExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-book-main") }
        val mainDispatcher = mainExecutor.asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
        try {
            val mainThreadId = mainExecutor.submit<Long> { Thread.currentThread().id }.get(5, TimeUnit.SECONDS)
            val published = CopyOnWriteArrayList<Pair<String?, Long>>()
            val coordinator = BookReaderLoadCoordinator(
                scope = scope,
                mainDispatcher = mainDispatcher,
                workerDispatcher = Dispatchers.Default,
                onPublish = { doc -> published += (doc?.title to Thread.currentThread().id) }
            )

            // 1. Slow IO-triggered load followed by dismiss() before completion never resurrects modal
            val loaderStarted = CountDownLatch(1)
            val releaseLoader = CountDownLatch(1)
            val loaderFinished = CountDownLatch(1)
            runBlocking {
                withContext(Dispatchers.IO) {
                    coordinator.submit(
                        loader = {
                            loaderStarted.countDown()
                            releaseLoader.await(5, TimeUnit.SECONDS)
                            loaderFinished.countDown()
                            BookDocument(title = "stale-remote", sourceLabel = "herdr-core", blocks = emptyList())
                        }
                    )
                }
            }
            assertTrue(loaderStarted.await(5, TimeUnit.SECONDS))
            mainExecutor.submit { coordinator.dismiss() }.get(5, TimeUnit.SECONDS)
            releaseLoader.countDown()
            assertTrue(loaderFinished.await(5, TimeUnit.SECONDS))
            mainExecutor.submit {}.get(5, TimeUnit.SECONDS)
            assertEquals(listOf<String?>(null), published.map { it.first })
            assertTrue(published.all { it.second == mainThreadId })

            // 2. Rapid consecutive submits only publish the latest suspending document on the main thread
            published.clear()
            val firstStarted = CountDownLatch(1)
            val releaseFirst = CountDownLatch(1)
            val secondPublished = CountDownLatch(1)
            val secondCoordinator = BookReaderLoadCoordinator(
                scope = scope,
                mainDispatcher = mainDispatcher,
                workerDispatcher = Dispatchers.Default,
                onPublish = { doc ->
                    published += (doc?.title to Thread.currentThread().id)
                    if (doc?.title == "latest-doc") {
                        secondPublished.countDown()
                    }
                }
            )
            runBlocking {
                withContext(Dispatchers.IO) {
                    secondCoordinator.submit(
                        loader = {
                            firstStarted.countDown()
                            releaseFirst.await(5, TimeUnit.SECONDS)
                            BookDocument(title = "older-doc", sourceLabel = "herdr-core", blocks = emptyList())
                        }
                    )
                }
            }
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
            mainExecutor.submit {
                secondCoordinator.submit(
                    loader = {
                        delay(15)
                        BookDocument(title = "latest-doc", sourceLabel = "ui", blocks = emptyList())
                    }
                )
            }.get(5, TimeUnit.SECONDS)
            releaseFirst.countDown()
            assertTrue(secondPublished.await(5, TimeUnit.SECONDS))
            mainExecutor.submit {}.get(5, TimeUnit.SECONDS)
            assertEquals(listOf<String?>("latest-doc"), published.map { it.first })
            assertTrue(published.all { it.second == mainThreadId })
        } finally {
            scope.cancel()
            mainExecutor.shutdownNow()
        }
    }

    @Test
    fun `extractFromEmulator keeps bold slate headings out of muted tier while bold dim stays muted`() {
        val term = TerminalEmulator(initialCols = 60, initialRows = 6, maxScrollback = 20)
        term.processText("\u001B[38;2;148;163;184mslate_step\u001B[0m\r\n")
        term.processText("\u001B[1;38;2;148;163;184m# Bold Slate Heading\u001B[0m\r\n")
        term.processText("\u001B[1;2;38;2;148;163;184mdim_bold_step\u001B[0m\r\n")

        val doc = BookReaderParser.extractFromEmulator(term, "slate-check")
        val bodyOnly = doc.toPlainText(hideProcess = true)
        assertFalse(bodyOnly.contains("slate_step"))
        assertFalse(bodyOnly.contains("dim_bold_step"))
        assertTrue(bodyOnly.contains("# Bold Slate Heading"))

        // Palette-aware classification: ANSI 7 (#4D4D4D) is muted in EINK_MONOCHROME but body in CYBERDECK_DARK
        val ansi7Term = TerminalEmulator(initialCols = 60, initialRows = 6, maxScrollback = 20)
        ansi7Term.processText("\u001B[37mansi7_muted_in_eink\u001B[0m\r\n")
        ansi7Term.processText("\u001B[1;37m# Bold Ansi7 Heading\u001B[0m\r\n")
        val monoDoc = BookReaderParser.extractFromEmulator(
            ansi7Term,
            "mono-check",
            TerminalPaletteRegistry.EINK_MONOCHROME
        )
        val monoBody = monoDoc.toPlainText(hideProcess = true)
        assertFalse(monoBody.contains("ansi7_muted_in_eink"))
        assertTrue(monoBody.contains("# Bold Ansi7 Heading"))

        val darkDoc = BookReaderParser.extractFromEmulator(
            ansi7Term,
            "dark-check",
            TerminalPaletteRegistry.CYBERDECK_DARK
        )
        val darkBody = darkDoc.toPlainText(hideProcess = true)
        assertTrue(darkBody.contains("ansi7_muted_in_eink"))
        assertTrue(darkBody.contains("# Bold Ansi7 Heading"))
    }

    @Test
    fun `book reader coordinator handles loader exceptions and off-main dismiss races on main thread`() {
        val mainExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-book-main-2") }
        val mainDispatcher = mainExecutor.asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
        try {
            val mainThreadId = mainExecutor.submit<Long> { Thread.currentThread().id }.get(5, TimeUnit.SECONDS)
            val published = CopyOnWriteArrayList<Pair<String?, Long>>()
            val dismissPublished = CountDownLatch(1)
            val coordinator = BookReaderLoadCoordinator(
                scope = scope,
                mainDispatcher = mainDispatcher,
                workerDispatcher = Dispatchers.Default,
                onPublish = { doc ->
                    published += (doc?.title to Thread.currentThread().id)
                    if (doc == null) {
                        dismissPublished.countDown()
                    }
                }
            )

            // 1. Throwing loader never crashes coordinator and leaves it usable
            val recoveredLatch = CountDownLatch(1)
            val recoveringCoordinator = BookReaderLoadCoordinator(
                scope = scope,
                mainDispatcher = mainDispatcher,
                workerDispatcher = Dispatchers.Default,
                onPublish = { doc ->
                    published += (doc?.title to Thread.currentThread().id)
                    if (doc?.title == "recovered") {
                        recoveredLatch.countDown()
                    }
                }
            )
            recoveringCoordinator.submit(loader = { throw IllegalStateException("malformed payload boom") })
            mainExecutor.submit {}.get(5, TimeUnit.SECONDS)
            recoveringCoordinator.submit(
                loader = { BookDocument(title = "recovered", sourceLabel = "herdr-core", blocks = emptyList()) }
            )
            assertTrue(recoveredLatch.await(5, TimeUnit.SECONDS))
            assertEquals(listOf<String?>("recovered"), published.map { it.first })
            assertTrue(published.all { it.second == mainThreadId })

            // 2. Off-main dismiss() vs in-flight submit() always dispatches null on mainDispatcher
            published.clear()
            val loaderStarted = CountDownLatch(1)
            val releaseLoader = CountDownLatch(1)
            runBlocking {
                withContext(Dispatchers.IO) {
                    coordinator.submit(
                        loader = {
                            loaderStarted.countDown()
                            releaseLoader.await(5, TimeUnit.SECONDS)
                            BookDocument(title = "resurrected", sourceLabel = "herdr-core", blocks = emptyList())
                        }
                    )
                }
            }
            assertTrue(loaderStarted.await(5, TimeUnit.SECONDS))
            runBlocking {
                withContext(Dispatchers.IO) {
                    coordinator.dismiss()
                }
            }
            releaseLoader.countDown()
            assertTrue(dismissPublished.await(5, TimeUnit.SECONDS))
            mainExecutor.submit {}.get(5, TimeUnit.SECONDS)
            assertEquals(listOf<String?>(null), published.map { it.first })
            assertTrue(published.all { it.second == mainThreadId })

            // 3. Queued off-main dismiss() followed immediately by submit("fresh") never wipes out "fresh"
            published.clear()
            val gateMain = CountDownLatch(1)
            val mainBlocked = CountDownLatch(1)
            val freshPublished = CountDownLatch(1)
            val queuedCoordinator = BookReaderLoadCoordinator(
                scope = scope,
                mainDispatcher = mainDispatcher,
                workerDispatcher = Dispatchers.Default,
                onPublish = { doc ->
                    published += (doc?.title to Thread.currentThread().id)
                    if (doc?.title == "fresh") {
                        freshPublished.countDown()
                    }
                }
            )
            mainExecutor.submit {
                mainBlocked.countDown()
                gateMain.await(5, TimeUnit.SECONDS)
            }
            assertTrue(mainBlocked.await(5, TimeUnit.SECONDS))
            runBlocking {
                withContext(Dispatchers.IO) {
                    queuedCoordinator.dismiss()
                    queuedCoordinator.submit(
                        loader = { BookDocument(title = "fresh", sourceLabel = "ui", blocks = emptyList()) }
                    )
                }
            }
            gateMain.countDown()
            assertTrue(freshPublished.await(5, TimeUnit.SECONDS))
            mainExecutor.submit {}.get(5, TimeUnit.SECONDS)
            assertEquals(listOf<String?>("fresh"), published.map { it.first })
            assertTrue(published.all { it.second == mainThreadId })
        } finally {
            scope.cancel()
            mainExecutor.shutdownNow()
        }
    }

    @Test
    fun `parser preserves unfenced diffs as code blocks and keeps markdown bullet lists`() {
        val raw = listOf(
            "# Patch Review",
            "---",
            "Summary of changes:",
            "diff --git a/src/app.kt b/src/app.kt",
            "--- a/src/app.kt",
            "+++ b/src/app.kt",
            "@@ -1,3 +1,4 @@ fun main() {",
            "     println(\"hi\")",
            "-    val old = 1",
            "+    val added = 2",
            "",
            "- Keep this markdown bullet",
            "+ Keep this plus bullet"
        ).joinToString("\n")

        val doc = BookReaderParser.parsePlainText(raw, title = "Patch")
        assertTrue(doc.blocks[0] is BookBlock.Heading)
        assertTrue(doc.blocks[1] is BookBlock.Divider)
        assertTrue(doc.blocks[2] is BookBlock.Paragraph)

        val diffBlock = doc.blocks[3] as BookBlock.CodeBlock
        assertEquals("diff", diffBlock.language)
        assertTrue(isDiffCodeBlock(diffBlock.language, diffBlock.lines))
        assertEquals(BookDiffLineKind.META, classifyDiffLineKind(diffBlock.lines[0]))
        assertEquals(BookDiffLineKind.REMOVE, classifyDiffLineKind(diffBlock.lines[1]))
        assertEquals(BookDiffLineKind.ADD, classifyDiffLineKind(diffBlock.lines[2]))
        assertEquals(BookDiffLineKind.HUNK, classifyDiffLineKind(diffBlock.lines[3]))
        assertNull(classifyDiffLineKind(diffBlock.lines[4]))
        assertEquals(BookDiffLineKind.REMOVE, classifyDiffLineKind(diffBlock.lines[5]))
        assertEquals(BookDiffLineKind.ADD, classifyDiffLineKind(diffBlock.lines[6]))

        // Markdown bullets after the blank line outside diff remain BulletItems
        assertTrue(doc.blocks[4] is BookBlock.BulletItem)
        assertTrue(doc.blocks[5] is BookBlock.BulletItem)
    }

    @Test
    fun `callout classifier recognizes warning and error markers without prose false positives`() {
        fun paragraph(text: String) = BookBlock.Paragraph(
            anchorLineIndex = 0,
            spans = listOf(BookTextSpan(text, BookTextStyle.PLAIN))
        )

        assertEquals(BookCalloutKind.WARNING, classifyBookCalloutKind(paragraph("[!WARNING] Low disk quota")))
        assertEquals(BookCalloutKind.WARNING, classifyBookCalloutKind(paragraph("⚠ Caution: retry after backoff")))
        assertEquals(BookCalloutKind.WARNING, classifyBookCalloutKind(paragraph("Warning: 5h quota below 15%")))
        assertEquals(BookCalloutKind.ERROR, classifyBookCalloutKind(paragraph("[!ERROR] Socket handshake failed")))
        assertEquals(BookCalloutKind.ERROR, classifyBookCalloutKind(paragraph("❌ Build exited with status 1")))
        assertEquals(BookCalloutKind.ERROR, classifyBookCalloutKind(paragraph("Error: failed to bind port")))
        assertEquals(
            BookCalloutKind.NONE,
            classifyBookCalloutKind(paragraph("Error handling is clean in this module."))
        )
        assertEquals(BookCalloutKind.NONE, classifyBookCalloutKind(paragraph("Warning signs can be checked later.")))
    }

    @Test
    fun `parser keeps blank unchanged lines inside unfenced diff hunk while isolating trailing bullets`() {
        val raw = listOf(
            "--- old.kt",
            "+++ new.kt",
            "@@ -1,5 +1,6 @@ fun demo() {",
            "-val a = 1",
            "",
            "+val b = 2",
            "",
            " topLevelContext()",
            "",
            "  contextLine()",
            "+addedAfterContext()",
            "",
            "- Trailing markdown bullet"
        ).joinToString("\n")

        val doc = BookReaderParser.parsePlainText(raw, title = "PatchBlank")
        assertEquals(2, doc.blocks.size)
        val diffBlock = doc.blocks[0] as BookBlock.CodeBlock
        assertEquals("diff", diffBlock.language)
        assertEquals(11, diffBlock.lines.size)
        assertEquals("+val b = 2", diffBlock.lines[5])
        assertEquals(" topLevelContext()", diffBlock.lines[7])
        assertEquals("+addedAfterContext()", diffBlock.lines[10])
        assertTrue(doc.blocks[1] is BookBlock.BulletItem)
        assertTrue(isDiffCodeBlock("", listOf("--- a/x.kt", "+++ b/x.kt", "-old", "+new")))
    }

    @Test
    fun `agent compact mode hides thinking tools spinners substeps and collapsed action summaries`() {
        val transcript = """
            ❯ Fix the reader parser
            Thought
            Thinking
            ▸ Thought for 3s
              Inspecting existing parser state
            ▾ Thought
            ○ Thought
            ● Thought
            ◇ Thought
            💭 Checking call sites
            Reading app/BookReaderParser.kt
            Searching for references
            Running unit tests
            Editing parser.kt
            Writing test.kt
            Updating docs.md
            Listing directory
            ● Bash(git status)
            Read(src/main.kt)
            Edit(src/main.kt)
            Write(src/new.kt)
            Glob(**/*.kt)
            Grep(BookDocument)
            Tool execute
            Calling search_api
            Ran ./gradlew test
            Explored 4 files
            Executed verification
            ⠋ Loading symbols
            Working…
            Thinking…
            Generating…
            ↳ sub-step detail
            └ Read src/a.kt
            ├ Grep foo
            ⎿  Read 120 lines
            … 3 more actions …
            ... 5 more actions ...
            … +14 lines
            (+8 more lines)

            ● Fixed **BookReaderParser** cleanly with `visibleBlockEntries`.
            - Verified all unit tests pass.
        """.trimIndent()

        val doc = BookReaderParser.parsePlainText(
            rawText = transcript,
            title = "agent-pane",
            contentKindHint = BookContentKind.AGENT
        )
        assertEquals(BookContentKind.AGENT, doc.contentKind)
        assertTrue(doc.defaultCompactMode)
        assertTrue(doc.hasProcessBlocks)

        val compact = doc.toPlainText(hideProcess = true)
        val raw = doc.toPlainText(hideProcess = false)

        val expectedHidden = listOf(
            "Inspecting existing parser state",
            "Checking call sites",
            "Reading app/BookReaderParser.kt",
            "Searching for references",
            "Running unit tests",
            "Editing parser.kt",
            "Writing test.kt",
            "Updating docs.md",
            "Listing directory",
            "Bash(git status)",
            "Read(src/main.kt)",
            "Edit(src/main.kt)",
            "Write(src/new.kt)",
            "Glob(",
            "Grep(BookDocument)",
            "Tool execute",
            "Calling search_api",
            "Ran ./gradlew test",
            "Explored 4 files",
            "Executed verification",
            "Loading symbols",
            "Working…",
            "Thinking…",
            "Generating…",
            "sub-step detail",
            "Read src/a.kt",
            "Grep foo",
            "Read 120 lines",
            "3 more actions",
            "5 more actions",
            "+14 lines",
            "+8 more lines"
        )
        for (noise in expectedHidden) {
            assertFalse("Compact must hide process noise '$noise'", compact.contains(noise))
            assertTrue("Raw must preserve '$noise'", raw.contains(noise))
        }

        assertTrue(compact.contains("❯ Fix the reader parser"))
        assertTrue(compact.contains("Fixed BookReaderParser cleanly with visibleBlockEntries."))
        assertTrue(compact.contains("• Verified all unit tests pass."))
    }

    @Test
    fun `fenced code unfenced diffs and line-numbered code never hide noise-like lines`() {
        val transcript = """
            ❯ Show parser examples
            Thought for 2s
            ● Here are the code samples:

            ```kotlin
            // Thought inside fenced code
            val a = Reading("file.kt")
            Bash("echo hi")
            // … 3 more actions …
            $ ls -la
            ❯ nested prompt
            ```

            ```diff
            --- a/foo.kt
            +++ b/foo.kt
            @@ -1,2 +1,2 @@
            -Reading old
            +Thought new
            ```

            diff --git a/demo.kt b/demo.kt
            --- a/demo.kt
            +++ b/demo.kt
            @@ -1,2 +1,2 @@
            -Bash("old")
            +Thought("new")

              1 | // Thought in pipe-numbered listing
              2 | Reading("something")
              3 | Bash("ls")
              4 | // … 3 more actions …

            10: Thinking("colon")
            11: Generating…
            12	Working…
        """.trimIndent()

        val doc = BookReaderParser.parsePlainText(
            rawText = transcript,
            title = "code-protect",
            contentKindHint = BookContentKind.AGENT
        )
        val compact = doc.toPlainText(hideProcess = true)
        assertFalse("Top-level process Thought outside code must be hidden", compact.contains("Thought for 2s"))

        assertTrue(compact.contains("// Thought inside fenced code"))
        assertTrue(compact.contains("val a = Reading(\"file.kt\")"))
        assertTrue(compact.contains("Bash(\"echo hi\")"))
        assertTrue(compact.contains("… 3 more actions …"))
        assertTrue(compact.contains("$ ls -la"))
        assertTrue(compact.contains("❯ nested prompt"))
        assertTrue(compact.contains("-Reading old"))
        assertTrue(compact.contains("+Thought new"))
        assertTrue(compact.contains("-Bash(\"old\")"))
        assertTrue(compact.contains("+Thought(\"new\")"))
        assertTrue(compact.contains("1 | // Thought in pipe-numbered listing"))
        assertTrue(compact.contains("2 | Reading(\"something\")"))
        assertTrue(compact.contains("4 | // … 3 more actions …"))
        assertTrue(compact.contains("10: Thinking(\"colon\")"))
        assertTrue(compact.contains("12\tWorking…"))

        val codeBlocks = doc.blocks.filterIsInstance<BookBlock.CodeBlock>()
        assertTrue("Protected code blocks must not be processOnly", codeBlocks.none { it.isProcessOnly })
        assertTrue(codeBlocks.size >= 5)
    }

    @Test
    fun `agent mode retains latest 3 turns inserts dividers anchors latest reply and toggles compact raw`() {
        val transcript = """
            ❯ Turn 1 question
            Thought for 1s
            ● Reply 1 body

            ❯ Turn 2 question
            Reading old.kt
            ● Reply 2 body

            ❯ Turn 3 question
            Thinking...
            ● Reply 3 body

            ❯ Turn 4 question
            Bash(ls)
            ● Reply 4 body

            ❯ Turn 5 question
            Thought for 4s
            Read(BookReaderParser.kt)
            ● Reply 5 summary
            More details for turn 5.
        """.trimIndent()

        val doc = BookReaderParser.parsePlainText(transcript, title = "five-turns")
        assertEquals(BookContentKind.AGENT, doc.contentKind)
        assertTrue(doc.defaultCompactMode)

        // Compact mode retains latest 3 turns (Turns 3, 4, 5) and hides Turns 1 & 2
        val compactEntries = doc.visibleBlockEntries(compactMode = true)
        val compactText = doc.toPlainText(hideProcess = true)
        assertFalse(compactText.contains("Turn 1 question"))
        assertFalse(compactText.contains("Reply 1 body"))
        assertFalse(compactText.contains("Turn 2 question"))
        assertFalse(compactText.contains("Reply 2 body"))
        assertTrue(compactText.contains("Turn 3 question"))
        assertTrue(compactText.contains("Reply 3 body"))
        assertTrue(compactText.contains("Turn 4 question"))
        assertTrue(compactText.contains("Reply 4 body"))
        assertTrue(compactText.contains("Turn 5 question"))
        assertTrue(compactText.contains("Reply 5 summary"))
        assertTrue(compactText.contains("More details for turn 5."))

        // Compact entries have no leading, trailing, or consecutive dividers
        assertFalse(compactEntries.first().second is BookBlock.Divider)
        assertFalse(compactEntries.last().second is BookBlock.Divider)
        for (i in 0 until compactEntries.lastIndex) {
            assertFalse(
                "No consecutive dividers allowed",
                compactEntries[i].second is BookBlock.Divider && compactEntries[i + 1].second is BookBlock.Divider
            )
        }
        assertEquals(2, compactEntries.count { it.second is BookBlock.Divider })

        // Raw mode keeps all 5 turns and process lines
        val rawEntries = doc.visibleBlockEntries(compactMode = false)
        val rawText = doc.toPlainText(hideProcess = false)
        assertTrue(rawText.contains("Turn 1 question"))
        assertTrue(rawText.contains("Reply 1 body"))
        assertTrue(rawText.contains("Thought for 1s"))
        assertTrue(rawText.contains("Bash(ls)"))
        assertTrue(rawText.contains("Read(BookReaderParser.kt)"))
        assertEquals(4, rawEntries.count { it.second is BookBlock.Divider })

        // Initial anchor points to start of latest reply ("● Reply 5 summary")
        val anchorBlock = doc.blocks[doc.initialAnchorBlockIndex]
        assertTrue(anchorBlock.toPlainCopyText().contains("Reply 5 summary"))

        val visibleCompactAnchor = doc.resolveVisibleAnchorIndex(compactEntries)
        assertTrue(compactEntries[visibleCompactAnchor].second.toPlainCopyText().contains("Reply 5 summary"))

        val visibleRawAnchor = doc.resolveVisibleAnchorIndex(rawEntries)
        assertTrue(rawEntries[visibleRawAnchor].second.toPlainCopyText().contains("Reply 5 summary"))

        // Pending latest turn with only process lines falls back to latest turn start ("❯ Pending question")
        val pendingDoc = BookReaderParser.parsePlainText(
            """
            ❯ Earlier turn
            ● Earlier answer

            ❯ Pending question
            Thought for 2s
            Working…
            """.trimIndent(),
            title = "pending"
        )
        assertTrue(
            pendingDoc.blocks[pendingDoc.initialAnchorBlockIndex].toPlainCopyText().contains("Pending question")
        )

        // Alternative User/You + Assistant markers work cleanly
        val chatDoc = BookReaderParser.parsePlainText(
            """
            User: Question one
            Thinking...
            Assistant: Answer one

            You: Question two
            ✦ Answer two
            """.trimIndent(),
            title = "chat"
        )
        assertEquals(BookContentKind.AGENT, chatDoc.contentKind)
        assertTrue(chatDoc.blocks[chatDoc.initialAnchorBlockIndex].toPlainCopyText().contains("Answer two"))
    }

    @Test
    fun `visibleBlockEntries and resolveVisibleAnchorIndex handle edge cases cleanly`() {
        val blocks = listOf(
            BookBlock.Divider(0),
            BookBlock.Paragraph(1, listOf(BookTextSpan("proc1", BookTextStyle.MUTED)), isProcessOnly = true),
            BookBlock.Divider(2),
            BookBlock.Paragraph(3, listOf(BookTextSpan("body", BookTextStyle.PLAIN)), isProcessOnly = false),
            BookBlock.Divider(4),
            BookBlock.Divider(5),
            BookBlock.Paragraph(6, listOf(BookTextSpan("proc2", BookTextStyle.MUTED)), isProcessOnly = true),
            BookBlock.Divider(7)
        )
        val doc = BookDocument(
            title = "edge",
            sourceLabel = "test",
            blocks = blocks,
            initialAnchorBlockIndex = 6,
            contentKind = BookContentKind.AGENT
        )
        val compact = doc.visibleBlockEntries(compactMode = true)
        assertEquals(1, compact.size)
        assertEquals(3, compact[0].first)
        assertEquals("body", compact[0].second.toPlainCopyText())
        // Anchor index 6 was filtered out -> falls back to last visible entry (0)
        assertEquals(0, doc.resolveVisibleAnchorIndex(compact))

        // Empty visible entries
        assertEquals(0, doc.resolveVisibleAnchorIndex(emptyList()))
    }

    @Test
    fun `terminal mode segments shell prompts avoids markdown heading confusion preserves tables and caps history`() {
        val raw = """
            user@host:~/repo$ ls -la
            # Not a shell prompt
            ~/proj % pwd
            /tmp/proj
            [dev]$ git status
            On branch main
            λ echo ok
            ok

            NAME            STATUS     AGE
            api-server      Running    12d
            worker-node     Idle       4h

            | Metric | Value |
            | ------ | ----- |
            | CPU    | 18%   |
        """.trimIndent()

        val doc = BookReaderParser.parsePlainText(raw, title = "shell-pane")
        assertEquals(BookContentKind.TERMINAL, doc.contentKind)
        assertFalse(doc.defaultCompactMode)

        // Markdown "# Not a shell prompt" stays Heading, NOT treated as a shell prompt
        assertTrue(doc.blocks.any { it is BookBlock.Heading && it.toPlainCopyText() == "# Not a shell prompt" })

        // Dividers inserted between command+output segments (4 commands -> 3 dividers)
        val dividers = doc.blocks.count { it is BookBlock.Divider }
        assertEquals(3, dividers)

        // Latest command block ("λ echo ok") is the anchor for plain text without live screen marker
        assertEquals("λ echo ok", doc.blocks[doc.initialAnchorBlockIndex].toPlainCopyText())

        // Wide aligned table & Markdown pipe table preserved as CodeBlock(language = "table")
        val tableBlocks = doc.blocks.filterIsInstance<BookBlock.CodeBlock>().filter { it.language == "table" }
        assertEquals(2, tableBlocks.size)
        assertTrue(tableBlocks[0].lines.any { it.contains("api-server") })
        assertTrue(tableBlocks[1].lines.any { it.contains("| CPU    | 18%   |") })

        // Starship prompt + cargo test output stays TERMINAL
        val starshipDoc = BookReaderParser.parsePlainText(
            """
            ❯ git status
            On branch main
            ❯ cargo test
            Running unittests src/lib.rs
            test result: ok. 5 passed
            """.trimIndent(),
            title = "starship"
        )
        assertEquals(BookContentKind.TERMINAL, starshipDoc.contentKind)
        assertFalse(starshipDoc.defaultCompactMode)
        assertTrue(starshipDoc.blocks[starshipDoc.initialAnchorBlockIndex].toPlainCopyText().contains("cargo test"))

        // ANSI stripping, \r\n / \r normalization, and maxHistoryLines truncation
        val manyLines = (1..750).joinToString("\r\n", postfix = "\r\n") { idx ->
            "\u001B[32mline-$idx\u001B[0m\u001B]0;title\u0007"
        }
        val cappedDefault = BookReaderParser.parsePlainText(manyLines, title = "capped")
        val cappedText = cappedDefault.toPlainText(hideProcess = false)
        assertFalse("Oldest lines beyond 600 must be truncated", cappedText.contains("line-100"))
        assertTrue("Line 151 (within latest 600) must remain", cappedText.contains("line-151"))
        assertTrue("Latest line 750 must remain", cappedText.contains("line-750"))
        assertFalse("ANSI sequences must be stripped", cappedText.contains("\u001B"))

        val cappedCustom = BookReaderParser.parsePlainText(manyLines, title = "custom-cap", maxHistoryLines = 20)
        val customText = cappedCustom.toPlainText(hideProcess = false)
        assertFalse(customText.contains("line-730"))
        assertTrue(customText.contains("line-731"))
        assertTrue(customText.contains("line-750"))
    }

    @Test
    fun `agent plain text allows 1200 history lines by default`() {
        val agentLines = (1..900).joinToString("\n") { idx ->
            when (idx) {
                1 -> "❯ First prompt"
                895 -> "❯ Latest prompt"
                896 -> "Thought for 1s"
                897 -> "● Final reply line"
                else -> "Context line $idx"
            }
        }
        val doc = BookReaderParser.parsePlainText(
            rawText = agentLines,
            title = "long-agent",
            contentKindHint = BookContentKind.AGENT
        )
        val raw = doc.toPlainText(hideProcess = false)
        assertTrue("Agent mode default cap allows 900 lines (<= 1200)", raw.contains("Context line 10"))
        assertTrue(raw.contains("Final reply line"))
    }

    @Test
    fun `parsePlainText and extractFromEmulator share structuring parity`() {
        val agentLines = listOf(
            "❯ Summarize changes",
            "Thought for 2s",
            "Reading app/Parser.kt",
            "● Updated parser pipeline.",
            "```kotlin",
            "val thought = Reading(\"safe\")",
            "```",
            "❯ Next question",
            "Working…",
            "● Done cleanly."
        )
        val plainAgent = BookReaderParser.parsePlainText(
            rawText = agentLines.joinToString("\n"),
            title = "parity-agent"
        )
        val termAgent = TerminalEmulator(initialCols = 80, initialRows = 20, maxScrollback = 100)
        agentLines.forEach { termAgent.processText("$it\r\n") }
        val emuAgent = BookReaderParser.extractFromEmulator(termAgent, "parity-agent")

        assertEquals(plainAgent.contentKind, emuAgent.contentKind)
        assertEquals(plainAgent.toPlainText(hideProcess = true), emuAgent.toPlainText(hideProcess = true))
        assertEquals(
            plainAgent.blocks[plainAgent.initialAnchorBlockIndex].toPlainCopyText(),
            emuAgent.blocks[emuAgent.initialAnchorBlockIndex].toPlainCopyText()
        )

        val terminalLines = listOf(
            "$ echo alpha",
            "alpha",
            "$ echo beta",
            "beta"
        )
        val plainTerm = BookReaderParser.parsePlainText(
            rawText = terminalLines.joinToString("\n"),
            title = "parity-term"
        )
        val termEmu = TerminalEmulator(initialCols = 80, initialRows = 20, maxScrollback = 100)
        terminalLines.forEach { termEmu.processText("$it\r\n") }
        val emuTerm = BookReaderParser.extractFromEmulator(termEmu, "parity-term")

        assertEquals(plainTerm.contentKind, emuTerm.contentKind)
        assertEquals(plainTerm.toPlainText(hideProcess = false), emuTerm.toPlainText(hideProcess = false))
    }

    @Test
    fun `parser classifies USER_PROMPT COMMAND and strips assistant markers while preserving bullets`() {
        val agentTranscript = """
            ❯ Turn 1 question
            ● Reply 1

            › Turn 2 question
            ✦ Reply 2

            You: Turn 3 question
            ●   Fixed **parser** cleanly.
            • Bullet item stays bullet
            - Dash item stays bullet

            User: Turn 4 question
              ✦   Answer with leading whitespace
            Assistant: Keeps explicit word prefix
        """.trimIndent()

        val agentDoc = BookReaderParser.parsePlainText(
            rawText = agentTranscript,
            title = "role-check",
            contentKindHint = BookContentKind.AGENT
        )
        val paragraphs = agentDoc.blocks.filterIsInstance<BookBlock.Paragraph>()
        val userPrompts = paragraphs.filter { it.role == BookParagraphRole.USER_PROMPT }
        assertEquals(4, userPrompts.size)
        // Oldest turn gets marked isProcessOnly = true (retains latest 3 turns) while preserving USER_PROMPT role
        assertTrue(userPrompts[0].isProcessOnly)
        assertEquals("❯ Turn 1 question", userPrompts[0].toPlainCopyText())
        assertEquals("› Turn 2 question", userPrompts[1].toPlainCopyText())
        assertEquals("You: Turn 3 question", userPrompts[2].toPlainCopyText())
        assertEquals("User: Turn 4 question", userPrompts[3].toPlainCopyText())

        // Assistant markers "● " and "✦ " (with leading whitespace) are stripped while preserving inline formatting
        val bodyParagraphs = paragraphs.filter { it.role == BookParagraphRole.BODY }
        assertTrue(bodyParagraphs.any { it.toPlainCopyText() == "Reply 1" })
        assertTrue(bodyParagraphs.any { it.toPlainCopyText() == "Reply 2" })
        val boldParagraph = bodyParagraphs.first { it.toPlainCopyText() == "Fixed parser cleanly." }
        assertEquals(
            listOf(
                BookTextSpan("Fixed ", BookTextStyle.PLAIN),
                BookTextSpan("parser", BookTextStyle.BOLD),
                BookTextSpan(" cleanly.", BookTextStyle.PLAIN)
            ),
            boldParagraph.spans
        )
        assertTrue(bodyParagraphs.any { it.toPlainCopyText() == "Answer with leading whitespace" })
        assertTrue(bodyParagraphs.any { it.toPlainCopyText() == "Assistant: Keeps explicit word prefix" })

        // Bullet markers "•" and "-" remain BulletItem blocks with "•" marker intact
        val bullets = agentDoc.blocks.filterIsInstance<BookBlock.BulletItem>()
        assertEquals(2, bullets.size)
        assertEquals("•", bullets[0].marker)
        assertEquals("Bullet item stays bullet", bullets[0].spans.joinToString("") { it.text })
        assertEquals("•", bullets[1].marker)
        assertEquals("Dash item stays bullet", bullets[1].spans.joinToString("") { it.text })

        // Multi-span assistant marker from TerminalEmulator (bold "●" + plain body) is stripped cleanly
        val term = TerminalEmulator(initialCols = 80, initialRows = 10, maxScrollback = 50)
        term.processText("❯ Check spans\r\n")
        term.processText("\u001B[1m●\u001B[0m Multi-span body\r\n")
        term.processText("• Preserved bullet\r\n")
        val emuDoc = BookReaderParser.extractFromEmulator(term, "emu-roles")
        val emuParagraphs = emuDoc.blocks.filterIsInstance<BookBlock.Paragraph>()
        assertTrue(
            emuParagraphs.any {
                it.role == BookParagraphRole.USER_PROMPT && it.toPlainCopyText() == "❯ Check spans"
            }
        )
        assertTrue(
            emuParagraphs.any {
                it.role == BookParagraphRole.BODY && it.toPlainCopyText() == "Multi-span body"
            }
        )
        assertTrue(emuDoc.blocks.any { it is BookBlock.BulletItem && it.marker == "•" })

        // Terminal mode classifies shell prompts as COMMAND and preserves prompt text for copy
        val termLog = """
            $ git status
            On branch main
            ~/repo % cargo test
            test result: ok
        """.trimIndent()
        val termDoc = BookReaderParser.parsePlainText(
            rawText = termLog,
            title = "shell-roles",
            contentKindHint = BookContentKind.TERMINAL
        )
        val cmdParagraphs = termDoc.blocks.filterIsInstance<BookBlock.Paragraph>()
            .filter { it.role == BookParagraphRole.COMMAND }
        assertEquals(2, cmdParagraphs.size)
        assertEquals("$ git status", cmdParagraphs[0].toPlainCopyText())
        assertEquals("~/repo % cargo test", cmdParagraphs[1].toPlainCopyText())
        val outputPara = termDoc.blocks.filterIsInstance<BookBlock.Paragraph>()
            .first { it.toPlainCopyText() == "On branch main" }
        assertEquals(BookParagraphRole.BODY, outputPara.role)
    }

    @Test
    fun `parser detects collapsed tool summaries safely and separates isToolProcess from archived turns`() {
        val transcript = """
            ❯ Turn 1
            Ran 2 commands
            ● Reply 1

            ❯ Turn 2
            ✦ Scheduled 1 timer (270s: poll build)
            # Archived Heading
            - Archived bullet
            > Archived quote
            ```kotlin
            val archivedCode = true
            ```
            ● Reply 2

            ❯ Turn 3
            Read 3 files
            ● Reply 3

            ❯ Turn 4
            Checking extra step...
            ● Reply 4

            ❯ Turn 5
            Scheduled 1 timer (270s: check status) (ctrl+o to expand)
            Scheduled 1 timer (270s: Check (run 1) and new rel...
            Scheduled 1 timer (270s: Check (nested) and new rel...)
            Read 3 files (ctrl+o to expand)
            ● Read 2 files and found the bug.
            Updated the config cleanly.
            ● Scheduled 2 tasks for tomorrow; both will run after the backup completes.
            ● Cancelled 3 tasks because the config changed.
            Ran 2 commands (see below) to verify the build.
        """.trimIndent()

        val doc = BookReaderParser.parsePlainText(rawText = transcript, title = "layered-agent")
        assertEquals(BookContentKind.AGENT, doc.contentKind)
        assertTrue(doc.defaultCompactMode)

        val compactBlocks = doc.visibleBlockEntries(compactMode = true).map { it.second }
        val rawBlocks = doc.visibleBlockEntries(compactMode = false).map { it.second }

        val expectedToolLines = listOf(
            "Ran 2 commands",
            "Scheduled 1 timer (270s: poll build)",
            "Read 3 files",
            "Scheduled 1 timer (270s: check status) (ctrl+o to expand)",
            "Scheduled 1 timer (270s: Check (run 1) and new rel...",
            "Scheduled 1 timer (270s: Check (nested) and new rel...)",
            "Read 3 files (ctrl+o to expand)"
        )
        for (toolLine in expectedToolLines) {
            val matched = doc.blocks.first { it.toPlainCopyText().removePrefix("✦ ") == toolLine }
            assertTrue("Tool '$toolLine' must have isProcessOnly=true", matched.isProcessBlock())
            assertTrue("Tool '$toolLine' must have isToolProcess=true", matched.isToolProcessBlock())
            assertFalse(
                "Compact mode must hide tool '$toolLine'",
                compactBlocks.any { it.toPlainCopyText().removePrefix("✦ ") == toolLine }
            )
            assertTrue(
                "Raw mode must show tool '$toolLine'",
                rawBlocks.any { it.toPlainCopyText().removePrefix("✦ ") == toolLine }
            )
        }

        val normalProseLines = listOf(
            "Read 2 files and found the bug.",
            "Updated the config cleanly.",
            "Scheduled 2 tasks for tomorrow; both will run after the backup completes.",
            "Cancelled 3 tasks because the config changed.",
            "Ran 2 commands (see below) to verify the build."
        )
        for (prose in normalProseLines) {
            val matched = doc.blocks.first { it.toPlainCopyText() == prose }
            assertFalse("Prose '$prose' must have isProcessOnly=false", matched.isProcessBlock())
            assertFalse("Prose '$prose' must have isToolProcess=false", matched.isToolProcessBlock())
            assertTrue(
                "Compact mode must retain prose '$prose'",
                compactBlocks.any { it.toPlainCopyText() == prose }
            )
        }

        // Archived turn blocks (Turn 1) are hidden in Compact yet keep isToolProcess=false for crisp Raw typography
        val archivedTurn1Items = listOf(
            doc.blocks.first { it.toPlainCopyText() == "❯ Turn 1" },
            doc.blocks.first { it.toPlainCopyText() == "Reply 1" },
            doc.blocks.first { it is BookBlock.Heading && it.toPlainCopyText() == "# Archived Heading" },
            doc.blocks.first { it is BookBlock.BulletItem && it.toPlainCopyText().contains("Archived bullet") },
            doc.blocks.first { it is BookBlock.Quote && it.toPlainCopyText().contains("Archived quote") },
            doc.blocks.first { it is BookBlock.CodeBlock && it.lines.contains("val archivedCode = true") },
            doc.blocks.first { it.toPlainCopyText() == "Reply 2" }
        )
        for (archived in archivedTurn1Items) {
            assertTrue(
                "Archived block '${archived.toPlainCopyText()}' must have isProcessOnly=true",
                archived.isProcessBlock()
            )
            assertFalse(
                "Archived normal block '${archived.toPlainCopyText()}' must have isToolProcess=false",
                archived.isToolProcessBlock()
            )
            assertFalse(
                "Compact mode must hide archived block '${archived.toPlainCopyText()}'",
                compactBlocks.contains(archived)
            )
            assertTrue(
                "Raw mode must show archived block '${archived.toPlainCopyText()}'",
                rawBlocks.contains(archived)
            )
        }

        assertFalse(BookBlock.Divider(0).isToolProcessBlock())

        val terminalWithExpandHint = BookReaderParser.parsePlainText(
            rawText = """
                $ git status
                On branch main
                Hint line (press tab to view)
            """.trimIndent(),
            title = "shell-with-hint"
        )
        assertEquals(BookContentKind.TERMINAL, terminalWithExpandHint.contentKind)
        assertFalse(terminalWithExpandHint.defaultCompactMode)
    }

    @Test
    fun `parser aligns collapsed summaries spinners gutter bars and call boundaries independently`() {
        val transcript = """
            ❯ Inspect project
            ● Working on checks.
            … 31 more actions (12 reads, 18 edits, 1 tool)
            … 5 more tools
            ... 4 more edits (ctrl+o to expand)
            ✻ Brewing…
            ◐ Running tests
            ∴ Thinking…
            ∴ Thought for 3s
            ◜ Reading files
            Thought (3.2s)
            Reasoning...
            Reasoning: why we chose X
            Reasoning... checking the cache
            Reasoning for 4s
            └ Tip: press ctrl+o
            Scheduling…
            Used 3 tools
            (ctrl+o to show all)
            (esc to interrupt)
            Run "foo" (ctrl+o to expand)
            ▎ ✻ Brewing…
            ┃ ● Read 3 files
            ▎ Thought for 2s
            ● run_command(git status)
            ○ mcp__github__get_pr(166)
            ... 3 more items to check before release

            The hint "(ctrl+o to expand)" is shown

            The hint '(ctrl+o to expand)' is shown

            Example: '(ctrl+o to expand)

            Reasoning about concurrency is hard

            Reasoning for this choice is simple

            ∴ x = y

            Used this pattern before

            ● foo(bar) returns 42
            12 | Running tests
            ● Read 3 files
              # Summary Heading
            ● Final answer ready.
        """.trimIndent()

        val doc = BookReaderParser.parsePlainText(rawText = transcript, title = "standalone-rules")
        assertEquals(BookContentKind.AGENT, doc.contentKind)
        assertTrue(doc.defaultCompactMode)

        val compactBlocks = doc.visibleBlockEntries(compactMode = true).map { it.second }
        val expectedProcessLines = listOf(
            "… 31 more actions (12 reads, 18 edits, 1 tool)",
            "… 5 more tools",
            "... 4 more edits (ctrl+o to expand)",
            "✻ Brewing…",
            "◐ Running tests",
            "∴ Thinking…",
            "∴ Thought for 3s",
            "◜ Reading files",
            "Thought (3.2s)",
            "Reasoning...",
            "Reasoning: why we chose X",
            "Reasoning... checking the cache",
            "Reasoning for 4s",
            "└ Tip: press ctrl+o",
            "Scheduling…",
            "Used 3 tools",
            "(ctrl+o to show all)",
            "(esc to interrupt)",
            "Run \"foo\" (ctrl+o to expand)",
            "▎ ✻ Brewing…",
            "● Read 3 files",
            "▎ Thought for 2s",
            "● run_command(git status)",
            "○ mcp__github__get_pr(166)"
        )
        for (line in expectedProcessLines) {
            val matched = doc.blocks.first { it.toPlainCopyText() == line }
            assertTrue("Process line '$line' must have isProcessOnly=true", matched.isProcessBlock())
            assertTrue("Process line '$line' must have isToolProcess=true", matched.isToolProcessBlock())
            assertFalse(
                "Compact mode must hide process line '$line'",
                compactBlocks.any { it.toPlainCopyText() == line }
            )
        }

        val expectedNormalLines = listOf(
            "... 3 more items to check before release",
            "The hint \"(ctrl+o to expand)\" is shown",
            "The hint '(ctrl+o to expand)' is shown",
            "Example: '(ctrl+o to expand)",
            "Reasoning about concurrency is hard",
            "Reasoning for this choice is simple",
            "∴ x = y",
            "Used this pattern before",
            "foo(bar) returns 42",
            "12 | Running tests"
        )
        for (line in expectedNormalLines) {
            val matched = doc.blocks.first { it.toPlainCopyText() == line }
            assertFalse("Prose line '$line' must have isProcessOnly=false", matched.isProcessBlock())
            assertFalse("Prose line '$line' must have isToolProcess=false", matched.isToolProcessBlock())
            assertTrue(
                "Compact mode must retain prose line '$line'",
                compactBlocks.any { it.toPlainCopyText() == line }
            )
        }

        val summaryHeading = doc.blocks.filterIsInstance<BookBlock.Heading>()
            .first { it.toPlainCopyText() == "# Summary Heading" }
        assertFalse("Indented heading after process line must stay non-process", summaryHeading.isProcessBlock())
        assertFalse(
            "Indented heading after process line must have isToolProcess=false",
            summaryHeading.isToolProcessBlock()
        )

        val shellWithCollapsedFiles = BookReaderParser.parsePlainText(
            rawText = "$ ls\nfileA\n... 5 more files",
            title = "shell-files"
        )
        assertEquals(BookContentKind.TERMINAL, shellWithCollapsedFiles.contentKind)

        val shellWithMath = BookReaderParser.parsePlainText(
            rawText = "$ python calc.py\n∴ x = y",
            title = "shell-math"
        )
        assertEquals(BookContentKind.TERMINAL, shellWithMath.contentKind)
    }

    @Test
    fun `extractFromEmulator preserves SGR italic and detects styled process hints without external deps`() {
        val term = TerminalEmulator(initialCols = 100, initialRows = 24, maxScrollback = 100)
        term.processText("❯ Inspect repo\r\n")
        term.processText("\u001B[3mImportant caveat.\u001B[0m\r\n")
        term.processText("● FetchMetrics \u001B[2m(230ms, 4 files)\u001B[0m\r\n")
        term.processText("● FetchMetrics (see section 2)\r\n")
        term.processText("\u001B[3m• Updated src/main.rs\u001B[0m\r\n")
        term.processText("• Updated src/main.rs\r\n")
        term.processText("\u001B[3m• Thoughtful design note.\u001B[0m\r\n")
        term.processText("• Architecture \u001B[2m(see doc)\u001B[0m\r\n")
        term.processText("• Ran cargo test \u001B[2m(3.1s)\u001B[0m\r\n")
        term.processText("● Done.\r\n")

        val agentDoc = BookReaderParser.extractFromEmulator(term, "sgr-agent")
        assertEquals(BookContentKind.AGENT, agentDoc.contentKind)

        val italicProse = agentDoc.blocks.filterIsInstance<BookBlock.Paragraph>()
            .first { it.toPlainCopyText() == "Important caveat." }
        assertFalse(italicProse.isProcessBlock())
        assertFalse(italicProse.isToolProcessBlock())
        assertTrue("Normal SGR italic text must preserve isItalic", italicProse.spans.any { it.isItalic })

        val mutedTailProc = agentDoc.blocks.filterIsInstance<BookBlock.Paragraph>()
            .first { it.toPlainCopyText() == "● FetchMetrics (230ms, 4 files)" }
        assertTrue(mutedTailProc.isProcessBlock())
        assertTrue(mutedTailProc.isToolProcessBlock())

        val unmutedTailProse = agentDoc.blocks.filterIsInstance<BookBlock.Paragraph>()
            .first { it.toPlainCopyText() == "FetchMetrics (see section 2)" }
        assertFalse(unmutedTailProse.isProcessBlock())
        assertFalse(unmutedTailProse.isToolProcessBlock())

        val bullets = agentDoc.blocks.filterIsInstance<BookBlock.BulletItem>()
            .filter { it.toPlainCopyText() == "• Updated src/main.rs" }
        assertEquals(2, bullets.size)
        assertTrue("SGR italic bullet verb must be marked process", bullets[0].isProcessBlock())
        assertTrue("SGR italic bullet verb must have isToolProcess=true", bullets[0].isToolProcessBlock())
        assertFalse("Upright bullet verb must stay normal prose", bullets[1].isProcessBlock())
        assertFalse("Upright bullet verb must have isToolProcess=false", bullets[1].isToolProcessBlock())

        val thoughtfulBullet = agentDoc.blocks.filterIsInstance<BookBlock.BulletItem>()
            .first { it.toPlainCopyText() == "• Thoughtful design note." }
        assertFalse("Italic bullet starting with Thoughtful must stay non-process", thoughtfulBullet.isProcessBlock())
        assertFalse(
            "Italic bullet starting with Thoughtful must have isToolProcess=false",
            thoughtfulBullet.isToolProcessBlock()
        )
        assertTrue("Italic bullet note must preserve isItalic", thoughtfulBullet.spans.any { it.isItalic })

        val archBullet = agentDoc.blocks.filterIsInstance<BookBlock.BulletItem>()
            .first { it.toPlainCopyText() == "• Architecture (see doc)" }
        assertFalse("Standard bullet with dim note must stay non-process", archBullet.isProcessBlock())
        assertFalse("Standard bullet with dim note must have isToolProcess=false", archBullet.isToolProcessBlock())

        val ranBullet = agentDoc.blocks.filterIsInstance<BookBlock.BulletItem>()
            .first { it.toPlainCopyText() == "• Ran cargo test (3.1s)" }
        assertTrue("Verb bullet with dim timing tail must be marked process", ranBullet.isProcessBlock())
        assertTrue("Verb bullet with dim timing tail must have isToolProcess=true", ranBullet.isToolProcessBlock())

        val plainTerm = TerminalEmulator(initialCols = 80, initialRows = 12, maxScrollback = 50)
        plainTerm.processText("$ echo hi\r\n")
        plainTerm.processText("\u001B[3mItalic shell note.\u001B[0m\r\n")
        val plainDoc = BookReaderParser.extractFromEmulator(plainTerm, "sgr-shell")
        assertEquals(BookContentKind.TERMINAL, plainDoc.contentKind)
        val notePara = plainDoc.blocks.filterIsInstance<BookBlock.Paragraph>()
            .first { it.toPlainCopyText() == "Italic shell note." }
        assertFalse(notePara.isProcessBlock())
        assertFalse(notePara.isToolProcessBlock())
        assertTrue(notePara.spans.any { it.isItalic })
    }

    @Test
    fun `parseStyledAnsiStream handles real agy prompts bold headings inline code wrapped bullets mid-turn progress and chrome`() {
        val ansi = buildString {
            append("\u001B[38;5;8m────────────────────────────────────────────────────────────\u001B[0m\r\n")
            append("\u001B[1m\u001B[38;5;4m> Turn 1 archived\u001B[0m\r\n\r\n")
            append("\u001B[38;5;7m▸ Thought for 2s\u001B[0m\r\n")
            append("  Reply 1 body.\r\n\r\n")

            append("\u001B[38;5;8m────────────────────────────────────────────────────────────\u001B[0m\r\n")
            append("\u001B[1m\u001B[38;5;4m> Turn 2 retained\u001B[0m\r\n")
            append("──── Conversation compacted ────\r\n")
            append("  Reply 2 body.\r\n\r\n")

            append("\u001B[38;5;8m────────────────────────────────────────────────────────────\u001B[0m\r\n")
            append("\u001B[1m\u001B[38;5;4m> 請整理排查結果並發給我\u001B[0m\r\n\r\n")
            append("\u001B[38;5;7m▸ Thought for 4s\u001B[0m\r\n")
            append(
                "\u001B[38;5;2m● \u001B[1m\u001B[38;5;3mEdited \u001B[0m\u001B[38;5;7mapp/Parser.kt\u001B[0m\r\n\r\n"
            )
            append("  正在編譯並驗證本次修改...\r\n\r\n")
            append(
                "\u001B[38;5;2m● \u001B[1m\u001B[38;5;3mRan \u001B[0m\u001B[38;5;7mbash scripts/check.sh\u001B[0m\r\n\r\n"
            )
            append("  雲端審核已通過，正在合併...\r\n\r\n")
            append("\u001B[38;5;7m▸ Thought for 5s, 359 tokens\u001B[0m\r\n\r\n")
            append("  \u001B[1m那次排查與修復的結論摘要\u001B[0m\r\n\r\n")
            append("  在 \u001B[38;5;12mPocket Duo\u001B[0m 上\u001B[1m沒有造成任何亂掉\u001B[0m。\r\n\r\n")
            append("  • \u001B[1m後面怎麼接最順手\u001B[0m：之後回去 \u001B[4mconversation://5c0255a5-6f74-4a7a-\u001B[0m\r\n")
            append("  \u001B[4m998f-9c2df183d9ac\u001B[0m\r\n")
            append("  聊完全沒問題。\r\n\r\n")
            append("  \u001B[1m怎麼回去看？\u001B[0m\r\n")
            append("  直接切換過去即可。\r\n\r\n")

            append("\u001B[38;5;8m────────────────────────────────────────────────────────────\u001B[0m\r\n")
            append("\u001B[1m\u001B[38;5;4m> Turn 4 pending check\u001B[0m\r\n")
            append("  Latest active status before trailing tool.\r\n")
            append(
                "\u001B[38;5;2m● \u001B[1m\u001B[38;5;3mRan \u001B[0m\u001B[38;5;7mgh pr checks --watch\u001B[0m\r\n"
            )

            append("\u001B[38;5;8m────────────────────────────────────────────────────────────\u001B[0m\r\n")
            append("\u001B[38;5;12m>\u001B[0m\r\n")
            append("\u001B[38;5;8m────────────────────────────────────────────────────────────\u001B[0m\r\n")
            append("? for shortcuts    auto · Orchestrator · Gemini 4 Neon · xhigh\r\n")
            append("Resume with -c (or command below):\r\n")
            append("agy --conversation=3dfe8f5f-4a77-43d9-a48c-85a86eb8d20c\r\n")
            append("➜  DUO git:(main)\r\n")
        }.toByteArray(Charsets.UTF_8)

        val doc = BookReaderParser.parseStyledAnsiStream(
            ansiBytes = ansi,
            cols = 126,
            rows = 40,
            title = "agy-t7h"
        )!!
        assertEquals(BookContentKind.AGENT, doc.contentKind)
        assertEquals("herdr-core", doc.sourceLabel)
        // Retains latest 3 turns (Turns 2, 3, 4)
        assertEquals(3, doc.turns.size)
        val turn2 = doc.turns[0]
        val turn3 = doc.turns[1]
        val turn4 = doc.turns[2]

        assertTrue(turn2.bodyBlocks.any { it.toPlainCopyText().contains("Reply 2 body.") })
        // Compaction & resume banners stripped everywhere
        val allRaw = doc.toPlainText(hideProcess = false)
        assertFalse(allRaw.contains("Conversation compacted"))
        assertFalse(allRaw.contains("Resume with -c"))
        assertFalse(allRaw.contains("agy --conversation="))
        assertFalse(allRaw.contains("? for shortcuts"))
        assertFalse(allRaw.contains("DUO git:(main)"))

        // Turn 3 prompt, collapsed progress segments, and final body verification
        assertEquals(1, turn3.promptBlocks.size)
        assertTrue(turn3.promptBlocks[0].toPlainCopyText().contains("請整理排查結果並發給我"))
        assertEquals(2, turn3.progressSegments.size)
        assertEquals("正在編譯並驗證本次修改...", turn3.progressSegments[0].first().toPlainCopyText())
        assertEquals("雲端審核已通過，正在合併...", turn3.progressSegments[1].first().toPlainCopyText())

        // Turn 3 final body has ONLY final reply (zero thought/tools and zero progress chatter)
        val turn3BodyCopy = turn3.toCopyPlainText(hideProcess = true, includeProgress = false)
        assertFalse(turn3BodyCopy.contains("Thought for"))
        assertFalse(turn3BodyCopy.contains("Edited "))
        assertFalse(turn3BodyCopy.contains("正在編譯"))
        assertFalse(turn3BodyCopy.contains("雲端審核"))
        assertTrue(turn3BodyCopy.contains("### 那次排查與修復的結論摘要"))
        assertTrue(turn3BodyCopy.contains("### 怎麼回去看？"))

        val headings = turn3.bodyBlocks.filterIsInstance<BookBlock.Heading>()
        assertTrue(headings.any { it.level == 3 && it.toPlainCopyText() == "### 那次排查與修復的結論摘要" })
        assertTrue(headings.any { it.level == 3 && it.toPlainCopyText() == "### 怎麼回去看？" })

        val codePara = turn3.bodyBlocks.filterIsInstance<BookBlock.Paragraph>()
            .first { it.toPlainCopyText().contains("Pocket Duo") }
        assertTrue(codePara.spans.any { it.style == BookTextStyle.CODE && it.text == "Pocket Duo" })
        assertTrue(codePara.spans.any { it.style == BookTextStyle.BOLD && it.text == "沒有造成任何亂掉" })

        // Wrapped multi-line CJK/UUID bullet stays ONE BulletItem without space inside UUID
        val bullets = turn3.bodyBlocks.filterIsInstance<BookBlock.BulletItem>()
        assertEquals(1, bullets.size)
        val bulletText = bullets[0].toPlainCopyText()
        assertTrue(bulletText.contains("conversation://5c0255a5-6f74-4a7a-998f-9c2df183d9ac"))
        assertTrue(bulletText.contains("聊完全沒問題。"))

        // Turn 4: prose followed by trailing tool call stays visible in bodyBlocks
        assertTrue(turn4.bodyBlocks.any { it.toPlainCopyText() == "Latest active status before trailing tool." })

        // Pending prompt-only turn at the end is NOT stripped by trailing chrome filter
        val pendingDoc = BookReaderParser.parsePlainText(
            rawText = "────\n> Earlier prompt\n● Earlier reply\n\n❯ Pending prompt at bottom\n",
            title = "pending-bottom",
            contentKindHint = BookContentKind.AGENT
        )
        assertEquals(2, pendingDoc.turns.size)
        assertTrue(pendingDoc.turns[1].promptBlocks[0].toPlainCopyText().contains("Pending prompt at bottom"))
    }

    @Test
    fun `agent reader filters compact and non dialogue slash command turns without losing real turns`() {
        val hr = "────────────────"
        val raw = buildString {
            appendLine(hr)
            appendLine("> Question one")
            appendLine("● Reply one")
            appendLine(hr)
            appendLine("> Question two")
            appendLine("● Reply two")
            appendLine(hr)
            appendLine("> /compact")
            appendLine("──────────── Conversation compacted ────────────")
            appendLine("Compacted conversation summary note")
            appendLine(hr)
            appendLine("> Question three")
            appendLine("● Reply three")
            appendLine(hr)
            appendLine("> /status")
            appendLine("Session active on GPT-5")
            appendLine(hr)
            appendLine("> /clear")
            appendLine(hr)
            appendLine("> /plan Design a clean dual-screen reader layout")
            appendLine("● Here is the three-step architectural plan.")
        }

        val doc = BookReaderParser.parsePlainText(
            rawText = raw,
            title = "slash-filter",
            contentKindHint = BookContentKind.AGENT
        )!!
        assertEquals(BookContentKind.AGENT, doc.contentKind)
        assertEquals(3, doc.turns.size)
        val prompts = doc.turns.map { it.promptBlocks.joinToString(" ") { b -> b.toPlainCopyText() } }
        assertTrue(prompts[0].contains("Question two"))
        assertTrue(prompts[1].contains("Question three"))
        assertTrue(prompts[2].contains("/plan Design a clean dual-screen reader layout"))
        assertFalse(prompts.any { it.contains("/compact") || it.contains("/status") || it.contains("/clear") })
        assertEquals(1, doc.turns[0].turnNumber)
        assertEquals(2, doc.turns[1].turnNumber)
        assertEquals(3, doc.turns[2].turnNumber)

        val unknownEmptySlash = BookReaderParser.parsePlainText(
            rawText = "$hr\n> Real question\n● Real answer\n$hr\n> /unknowncmd\n",
            title = "unknown-empty-slash",
            contentKindHint = BookContentKind.AGENT
        )!!
        assertEquals(1, unknownEmptySlash.turns.size)
        assertTrue(unknownEmptySlash.turns[0].promptBlocks[0].toPlainCopyText().contains("Real question"))

        val onlySlashDoc = BookReaderParser.parsePlainText(
            rawText = "$hr\n> /help\nAvailable commands: /compact, /clear\n",
            title = "only-slash",
            contentKindHint = BookContentKind.AGENT
        )!!
        assertEquals(1, onlySlashDoc.turns.size)
        assertTrue(onlySlashDoc.turns[0].promptBlocks[0].toPlainCopyText().contains("/help"))
    }

    @Test
    fun `agy green multiline prompt stays intact deduplicates pty redraws prevents false quotes and strips agy footer`() {
        val green = "\u001B[32m"
        val reset = "\u001B[0m"
        val dim = "\u001B[2m"
        val hr = "────────────────────────────────────────────────────────"
        val ansi = buildString {
            append("$hr\r\n")
            append("$green> 第一個問題：設定好了嗎？${reset}\r\n\r\n")
            append("已完成設定與匯入。\r\n\r\n")

            append("$hr\r\n")
            append("$green> 兩個屏幕PPI不一致嗎？爲何串屏時沒對齊？${reset}\r\n")
            append("${green}另外，三輪對話的\"我的發言\"識別錯了${reset}\r\n\r\n")
            append("$dim○ Thought for 2s${reset}\r\n")
            append("$dim> Task :app:compileKotlin${reset}\r\n\r\n")
            append("是的，兩屏實體 PPI 不同。\r\n")
            append("> (例如引用區塊、指令日誌) 不該切斷回覆\r\n")
            append("$hr\r\n")
            append("> [!NOTE] 分隔線後的無樣式引用也不該算我的發言\r\n")
            append("  › 縮排子項目也不是用戶發言\r\n")
            append("  User: 回覆裡的示範文字\r\n\r\n")

            // Simulated PTY resize/redraw echoing the same prompt before work starts
            append("$hr\r\n")
            append("$green> 打字太累了，你可以自己adb連上來看${reset}\r\n")
            append("$hr\r\n")
            append("$green> 打字太累了，你可以自己adb連上來看${reset}\r\n\r\n")
            append("$dim○ Thought for 13.2s${reset}\r\n")
            append("● Ran (adb connect ...)\r\n")

            append("$hr\r\n")
            append("$green> ${reset}\r\n")
            append("$hr\r\n")
            append("esc to cancel                auto · Orchestrator · Gemini 4 Neon · xhigh\r\n")
            append("Agy 会话 6.4M (489步) · 5h 5.1M (710步) · 今日 17.7M (1628步)\r\n")
        }.toByteArray(Charsets.UTF_8)

        val doc = BookReaderParser.parseStyledAnsiStream(
            ansiBytes = ansi,
            cols = 100,
            rows = 40,
            title = "agy-live"
        )!!
        assertEquals(BookContentKind.AGENT, doc.contentKind)
        assertEquals(3, doc.turns.size)

        val turn1Prompt = doc.turns[0].promptBlocks.joinToString("\n") { it.toPlainCopyText() }
        val turn2 = doc.turns[1]
        val turn2Prompt = turn2.promptBlocks.joinToString("\n") { it.toPlainCopyText() }
        val turn3Prompt = doc.turns[2].promptBlocks.joinToString("\n") { it.toPlainCopyText() }

        assertTrue(turn1Prompt.contains("第一個問題：設定好了嗎？"))
        assertTrue(turn2Prompt.contains("兩個屏幕PPI不一致嗎？爲何串屏時沒對齊？"))
        assertTrue(turn2Prompt.contains("另外，三輪對話的\"我的發言\"識別錯了"))
        assertEquals(0, turn2.progressSegments.size)

        val turn2Body = turn2.bodyBlocks.joinToString("\n") { it.toPlainCopyText() }
        assertTrue(turn2Body.contains("是的，兩屏實體 PPI 不同。"))
        assertTrue(turn2Body.contains("不該切斷回覆"))
        assertTrue(turn2Body.contains("分隔線後的無樣式引用也不該算我的發言"))
        assertTrue(turn2Body.contains("縮排子項目也不是用戶發言"))
        assertTrue(turn2Body.contains("回覆裡的示範文字"))
        assertFalse(turn2Body.contains("Task :app:compileKotlin"))

        assertTrue(turn3Prompt.contains("打字太累了，你可以自己adb連上來看"))
        assertEquals(1, doc.turns.count { it.promptBlocks.any { b -> b.toPlainCopyText().contains("打字太累了") } })

        val allRaw = doc.toPlainText(hideProcess = false)
        assertFalse(allRaw.contains("Agy 会话"))
        assertFalse(allRaw.contains("esc to cancel"))

        // Antigravity status variant is also stripped as trailing chrome
        val antigravityDoc = BookReaderParser.parseStyledAnsiStream(
            ansiBytes = (
                "$hr\r\n$green> Hello${reset}\r\nHi there.\r\n" +
                    "$hr\r\n>\r\n$hr\r\n" +
                    "Antigravity 会话 6.4M · 5h 5.1M · 今日 17.7M\r\n"
                ).toByteArray(Charsets.UTF_8),
            cols = 100,
            rows = 30,
            title = "antigravity-footer"
        )!!
        assertEquals(1, antigravityDoc.turns.size)
        assertFalse(antigravityDoc.toPlainText(hideProcess = false).contains("Antigravity 会话"))
    }
}
