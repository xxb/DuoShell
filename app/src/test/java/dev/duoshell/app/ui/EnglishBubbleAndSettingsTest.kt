/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.ChineseConverter
import dev.duoime.engine.lite.LiteBundledResources
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoime.engine.lite.LocalChineseInputEngine
import dev.duoime.engine.lite.PinyinDictionary
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.ui.components.CloudBubbleDisplayMode
import dev.duoshell.app.ui.components.ENGLISH_KEYCAP_AUTO_HIDE_MS
import dev.duoshell.app.ui.components.ENGLISH_STREAK_MAX_VISIBLE_CHARS
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.FloatingCandidatePlacement
import dev.duoshell.app.ui.components.buildCloudActivityKeyUnified
import dev.duoshell.app.ui.components.formatEnglishStreakPreview
import dev.duoshell.app.ui.components.resolveCloudAutoHideTimeoutMs
import dev.duoshell.app.ui.components.resolveCloudBubbleDisplayMode
import dev.duoshell.terminal.TerminalEmulator
import java.io.ByteArrayOutputStream
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishBubbleAndSettingsTest {

    private class EchoSink : DeckTerminalSink {
        override val emulator = TerminalEmulator(initialCols = 80, initialRows = 24)
        private val out = ByteArrayOutputStream()

        override fun sendBytes(bytes: ByteArray) {
            out.write(bytes)
            val decoded = String(bytes, Charsets.UTF_8)
            for (ch in decoded) {
                if (ch == '\u007F') {
                    emulator.processText("\b \b")
                } else {
                    emulator.processText(ch.toString())
                }
            }
        }

        override fun clearScreenAndScrollback() = Unit

        fun takeString(): String {
            val s = String(out.toByteArray(), Charsets.UTF_8)
            out.reset()
            return s
        }
    }

    @Test
    fun `app settings default english bubble on and english autocorrect off with safe migration and reset`() {
        val fresh = AppSettings.freshDefaults()
        assertTrue(fresh.englishKeyBubbleEnabled)
        assertFalse(fresh.englishAutocorrectEnabled)

        val legacyJson = """{"deckRowLayoutVersion": 3}"""
        val migratedLegacy = SettingsJson.decodeFromString<AppSettings>(legacyJson).migratedToCurrentRowLayout()
        assertTrue(migratedLegacy.englishKeyBubbleEnabled)
        assertFalse(migratedLegacy.englishAutocorrectEnabled)

        val customized = fresh.copy(
            englishKeyBubbleEnabled = false,
            englishAutocorrectEnabled = true
        )
        val roundTripped = SettingsJson.decodeFromString<AppSettings>(SettingsJson.encodeToString(customized))
            .migratedToCurrentRowLayout()
        assertFalse(roundTripped.englishKeyBubbleEnabled)
        assertTrue(roundTripped.englishAutocorrectEnabled)

        val reset = roundTripped.resetDialogDefaults()
        assertTrue(reset.englishKeyBubbleEnabled)
        assertFalse(reset.englishAutocorrectEnabled)
    }

    @Test
    fun `dual mode english cloud bubble resolves preview suggestions timeouts and non-blocking placement`() {
        val chinesePreEdit = LiteEngineSnapshot(
            mode = LiteSchemaMode.QUANPIN,
            rawBuffer = "ni",
            formattedPreEdit = "ni"
        )
        val englishIdle = LiteEngineSnapshot(mode = LiteSchemaMode.ENGLISH)

        val keycapOnlyState = EnglishBubbleUiState(
            keycapPreview = "t",
            shadowWord = "t",
            previewSeq = 1L
        )
        val wordSuggestionState = EnglishBubbleUiState(
            keycapPreview = "teh",
            shadowWord = "teh",
            previewSeq = 3L
        )

        // Mode priority: Chinese pre-edit > English letter-streak preview > Hidden
        assertEquals(
            CloudBubbleDisplayMode.CHINESE_CANDIDATES,
            resolveCloudBubbleDisplayMode(chinesePreEdit, wordSuggestionState, englishBubbleEnabled = true)
        )
        assertEquals(
            CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW,
            resolveCloudBubbleDisplayMode(englishIdle, wordSuggestionState, englishBubbleEnabled = true)
        )
        assertEquals(
            CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW,
            resolveCloudBubbleDisplayMode(englishIdle, keycapOnlyState, englishBubbleEnabled = true)
        )
        assertEquals(
            CloudBubbleDisplayMode.HIDDEN,
            resolveCloudBubbleDisplayMode(englishIdle, wordSuggestionState, englishBubbleEnabled = false)
        )
        assertEquals(
            CloudBubbleDisplayMode.HIDDEN,
            resolveCloudBubbleDisplayMode(englishIdle, EnglishBubbleUiState(), englishBubbleEnabled = true)
        )
        assertEquals(
            CloudBubbleDisplayMode.HIDDEN,
            resolveCloudBubbleDisplayMode(
                englishIdle,
                EnglishBubbleUiState(keycapPreview = "", shadowWord = "the"),
                englishBubbleEnabled = true
            )
        )

        // Rapid-typing streak bubble uses 1500ms auto-hide matching inter-key streak timeout
        assertEquals(ENGLISH_STREAK_TIMEOUT_MS, ENGLISH_KEYCAP_AUTO_HIDE_MS)
        assertEquals(
            ENGLISH_KEYCAP_AUTO_HIDE_MS,
            resolveCloudAutoHideTimeoutMs(CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW)
        )

        // Streak formatter preserves up to 16 chars and elides older prefix with leading ellipsis
        assertEquals(16, ENGLISH_STREAK_MAX_VISIBLE_CHARS)
        assertEquals("claude", formatEnglishStreakPreview("claude"))
        assertEquals("abcdefghijklmnop", formatEnglishStreakPreview("abcdefghijklmnop"))
        assertEquals("…cdefghijklmnopq", formatEnglishStreakPreview("abcdefghijklmnopq"))

        // Activity key changes on swipe-up preview update even when strikeSeq is unchanged
        val beforeSwipe = buildCloudActivityKeyUnified(
            displayMode = CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW,
            imeSnapshot = englishIdle,
            englishBubbleState = keycapOnlyState,
            strikeSeq = 7L,
            cloudInteractionSeq = 0L
        )
        val afterSwipe = buildCloudActivityKeyUnified(
            displayMode = CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW,
            imeSnapshot = englishIdle,
            englishBubbleState = keycapOnlyState.copy(keycapPreview = "!", previewSeq = 2L),
            strikeSeq = 7L,
            cloudInteractionSeq = 0L
        )
        assertNotEquals(beforeSwipe, afterSwipe)

        // Non-blocking emergence over keypad -> safe inner terminal dock
        val spawnPlacement = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 240f,
            originKeyTopYPx = 640f,
            originKeyBottomYPx = 720f,
            currentAnchorXPx = 240f,
            currentKeyTopYPx = 640f,
            currentKeyBottomYPx = 720f,
            dockSideFraction = 0f,
            emergeProgress = 0f,
            terminalPaneLeftPx = 720,
            terminalPaneWidthPx = 960,
            keypadTopYPx = 340,
            bottomClearancePx = 110,
            containerWidthPx = 2400,
            containerHeightPx = 1080,
            bubbleWidthPx = 280,
            bubbleHeightPx = 140,
            marginPx = 16,
            dockGapPx = 24,
            dockLiftPx = 42,
            arcPeakPx = 28,
            sproutOverlapPx = 16,
            tailEdgeInsetPx = 24f,
            tailBaseInsetPx = 48f
        )
        assertTrue(spawnPlacement.overlapsKeypad)

        val dockedPlacement = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 240f,
            originKeyTopYPx = 640f,
            originKeyBottomYPx = 720f,
            currentAnchorXPx = 240f,
            currentKeyTopYPx = 640f,
            currentKeyBottomYPx = 720f,
            dockSideFraction = 0f,
            emergeProgress = 1f,
            terminalPaneLeftPx = 720,
            terminalPaneWidthPx = 960,
            keypadTopYPx = 340,
            bottomClearancePx = 110,
            containerWidthPx = 2400,
            containerHeightPx = 1080,
            bubbleWidthPx = 280,
            bubbleHeightPx = 140,
            marginPx = 16,
            dockGapPx = 24,
            dockLiftPx = 42,
            arcPeakPx = 28,
            sproutOverlapPx = 16,
            tailEdgeInsetPx = 24f,
            tailBaseInsetPx = 48f
        )
        assertFalse(dockedPlacement.overlapsKeypad)
        assertTrue(dockedPlacement.leftPx >= 720)
        assertTrue(dockedPlacement.leftPx + 280 <= 1680)
    }

    @Test
    fun `bundled en_words asset integrates with dispatcher across tui modes direct input and lang toggle`() {
        val lexicon = LiteBundledResources.defaultBundle().englishLexicon
        assertTrue(lexicon.entryCount >= 3000)

        val sink = EchoSink()
        sink.emulator.processText("$ ")
        val cnDict = PinyinDictionary.fromStream("ni\t你\t1000\n".byteInputStream(Charsets.UTF_8))
        val engine = LocalChineseInputEngine(cnDict, ChineseConverter(), initialMode = LiteSchemaMode.ENGLISH)
        var latestBubble = EnglishBubbleUiState()

        val dispatcher = DeckKeyActionDispatcher(
            activeSinkProvider = { sink },
            inputEngineProvider = { engine },
            preferredChineseSchemeProvider = { LiteSchemaMode.QUANPIN },
            swipeUpEnabledProvider = { true },
            onToggleChineseScheme = {},
            onPasteClipboard = {},
            onStatePublished = { _, _ -> }
        ).apply {
            englishLexiconProvider = { lexicon }
            englishKeyBubbleEnabledProvider = { true }
            englishAutocorrectEnabledProvider = { true }
            isHiddenPromptActiveProvider = { false }
            onEnglishBubbleStateChanged = { latestBubble = it }
        }

        fun tap(spec: KeySpec) {
            dispatcher.onKeyDown(spec)
            dispatcher.onKeyUp(spec)
        }
        fun key(ch: Char) = KeySpec(label = ch.uppercase(), action = "CHAR:$ch")

        // Valid words stay unchanged while known typos autocorrect when explicitly enabled
        for (c in "dock") tap(key(c))
        assertEquals("dock", sink.takeString())
        assertEquals("dock", latestBubble.keycapPreview)
        tap(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals(" ", sink.takeString())

        for (c in "teh") tap(key(c))
        assertEquals("teh", sink.takeString())
        tap(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals("\u007F\u007F\u007Fthe ", sink.takeString())

        // Direct terminal input clears shadow & streak state cleanly
        for (c in "dock") tap(key(c))
        sink.takeString()
        dispatcher.onTerminalDirectInput(sink, " ".toByteArray(Charsets.UTF_8))
        sink.takeString()
        assertEquals("", latestBubble.shadowWord)
        assertEquals("", latestBubble.keycapPreview)

        // Application cursor keys (?1h) & mouse tracking (?1000h) block word capture and autocorrect
        sink.emulator.processText("\u001B[?1h")
        for (c in "teh") tap(key(c))
        sink.takeString()
        assertEquals("", latestBubble.shadowWord)
        tap(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals(" ", sink.takeString())
        sink.emulator.processText("\u001B[?1l")

        sink.emulator.processText("\u001B[?1000h")
        for (c in "teh") tap(key(c))
        sink.takeString()
        assertEquals("", latestBubble.shadowWord)
        tap(KeySpec(label = "SPACE", action = "SPACE"))
        assertEquals(" ", sink.takeString())
        sink.emulator.processText("\u001B[?1000l")

        // Switching to Chinese clears English streak & bubble state immediately
        for (c in "teh") tap(key(c))
        assertTrue(latestBubble.isVisible)
        assertEquals("teh", latestBubble.keycapPreview)
        tap(KeySpec(label = "中/英", action = "TOGGLE_LANG"))
        assertFalse(latestBubble.isVisible)
        assertEquals("", latestBubble.keycapPreview)
        assertEquals("", latestBubble.shadowWord)
    }
}
