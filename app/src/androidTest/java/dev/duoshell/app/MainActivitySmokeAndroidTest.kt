/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ui.DuoShellViewModel
import dev.duoshell.terminal.TerminalEmulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class MainActivitySmokeAndroidTest {

    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val ruleChain: RuleChain = RuleChain
        .outerRule(
            object : ExternalResource() {
                override fun before() {
                    InstrumentationRegistry.getInstrumentation().targetContext
                        .getSharedPreferences("duoshell_settings", Context.MODE_PRIVATE)
                        .edit()
                        .clear()
                        .commit()
                }
            }
        )
        .around(composeRule)

    @Test
    fun launchMainActivity_composesDeckAndTerminalAndReportsNonZeroSizeCommandOutput() {
        lateinit var viewModel: DuoShellViewModel

        composeRule.waitUntil(timeoutMillis = 15_000L) {
            viewModel = ViewModelProvider(composeRule.activity)[DuoShellViewModel::class.java]
            val session = viewModel.activeSession()
            val layoutLoaded = viewModel.deckLayout.value != null
            val hasSshNode = composeRule.onAllNodesWithText("+SSH").fetchSemanticsNodes().isNotEmpty()
            if (!layoutLoaded || !hasSshNode || session == null) {
                false
            } else {
                val dims = session.dimensions.value
                dims.first > 0 &&
                    dims.second > 0 &&
                    dims == (session.emulator.cols to session.emulator.rows)
            }
        }

        val session = requireNotNull(viewModel.activeSession())
        assertEquals(ConnectionState.SANDBOX, session.state.value)

        val initialDims = session.dimensions.value
        composeRule.onNodeWithText("+SSH").assertIsDisplayed()
        assertTrue(
            "Expected bottom status pill to omit redundant geometry badge",
            composeRule.onAllNodesWithText("${initialDims.first}×${initialDims.second}")
                .fetchSemanticsNodes()
                .isEmpty()
        )
        composeRule.onNodeWithText("≡").assertIsDisplayed()

        // Exercise interactive UI unlock/relock toggle via the Quick Menu on MainActivity.
        composeRule.onNodeWithText("≡").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("quick_menu_layout_lock").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("quick_menu_layout_lock").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("🔓").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            val liveDims = session.dimensions.value
            liveDims.first > 0 &&
                liveDims.second > 0 &&
                composeRule.onAllNodes(
                    hasText("PTY ${liveDims.first}×${liveDims.second}", substring = true)
                ).fetchSemanticsNodes().isNotEmpty()
        }
        val unlockedDims = session.dimensions.value
        composeRule.onNode(hasText("STRETCH", substring = true)).assertIsDisplayed()
        composeRule.onNode(
            hasText("PTY ${unlockedDims.first}×${unlockedDims.second}", substring = true)
        ).assertIsDisplayed()
        composeRule.onNodeWithText("🔓").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("🔓").fetchSemanticsNodes().isEmpty()
        }

        // Dispatch `size` + Enter through the ViewModel key dispatcher to the local sandbox shell.
        composeRule.runOnIdle {
            for (ch in listOf('s', 'i', 'z', 'e')) {
                val keySpec = KeySpec(label = ch.uppercase(), action = "CHAR:$ch")
                viewModel.onKeyDown(keySpec)
                viewModel.onKeyUp(keySpec, cancelled = false)
            }
            val enterSpec = KeySpec(label = "⏎", action = "ENTER", style = "enter")
            viewModel.onKeyDown(enterSpec)
            viewModel.onKeyUp(enterSpec, cancelled = false)
        }

        val sizeRegex = Regex("""Active PTY Geometry:\s*(\d+)\s+cols\s+×\s+(\d+)\s+rows""")
        var matchedOutput: MatchResult? = null
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            val screenText = readTerminalPlainText(session.emulator)
            matchedOutput = sizeRegex.find(screenText)
            matchedOutput != null
        }

        val match = matchedOutput
        assertNotNull("Expected local shell `size` output containing cols × rows", match)
        val reportedCols = match!!.groupValues[1].toInt()
        val reportedRows = match.groupValues[2].toInt()
        val finalDims = session.dimensions.value

        assertTrue("Expected positive cols, got $reportedCols", reportedCols > 0)
        assertTrue("Expected positive rows, got $reportedRows", reportedRows > 0)
        assertEquals(finalDims.first, reportedCols)
        assertEquals(finalDims.second, reportedRows)
    }

    private fun readTerminalPlainText(emulator: TerminalEmulator): String = emulator.withLock {
        buildString {
            for (rowIndex in 0 until rows) {
                appendLine(activeBuffer.getVisibleRow(rowIndex, 0).toPlainString())
            }
        }
    }
}
