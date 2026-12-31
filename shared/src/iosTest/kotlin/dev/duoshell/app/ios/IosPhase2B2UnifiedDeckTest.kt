/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import androidx.compose.ui.unit.IntSize
import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.LiteBundledResources
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoime.engine.lite.LocalChineseInputEngine
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.platform.DeckAssetTextReader
import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.ui.SingleScreenDeckMode
import dev.duoshell.app.ui.adjustKeypadHeight
import dev.duoshell.app.ui.adjustOneHandedDeckWidth
import dev.duoshell.app.ui.adjustPortraitKeypadHeight
import dev.duoshell.app.ui.adjustSplitLeftDeckWidth
import dev.duoshell.app.ui.adjustSplitRightDeckWidth
import dev.duoshell.app.ui.applyOneHandedSideRailSplitterDrag
import dev.duoshell.app.ui.resolveDeckViewportMetrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class IosPhase2B2UnifiedDeckTest {
    @Test
    fun visibilityHostHandlesHardwareKeyboardAutoHideManualOverrideAndWake() {
        val host = IosDeckVisibilityHost()
        assertTrue(host.isDeckVisible())
        assertFalse(host.isSingleScreenOverlayActive())

        // Hardware keyboard collapses deck into overlay and restores when detached.
        host.applyHardwareKeyboardAutoHide(true)
        assertTrue(host.isSingleScreenOverlayActive())
        assertFalse(host.isDeckVisible())

        host.applyHardwareKeyboardAutoHide(false)
        assertFalse(host.isSingleScreenOverlayActive())
        assertTrue(host.isDeckVisible())

        // Manual override while hardware keyboard is attached clears restore snapshot.
        host.applyHardwareKeyboardAutoHide(true)
        host.dockSingleScreenDeck(hwKeyboardAutoHide = true)
        assertFalse(host.isSingleScreenOverlayActive())
        host.applyHardwareKeyboardAutoHide(false)
        assertFalse(host.isSingleScreenOverlayActive())

        // Tap wakes hidden overlay only when hardware keyboard auto-hide is off.
        host.hideDeck(hwKeyboardAutoHide = false)
        assertEquals(SingleScreenDeckMode.OVERLAY, host.state.singleScreenMode)
        assertFalse(host.isDeckVisible())
        host.onTerminalTap(hwKeyboardAutoHide = true)
        assertFalse(host.isDeckVisible())
        host.onTerminalTap(hwKeyboardAutoHide = false)
        assertTrue(host.isDeckVisible())
    }

    @Test
    fun inputRuntimeDispatchesKeysChinesePreEditSchemeVariantT9AndClipboard() {
        val store = InMemorySettingsKeyValueStore()
        val settingsRepo = AppSettingsRepository(store = store, isEinkDevice = false)
        val controller = IosDuoShellSessionController(profileStore = store)
        var clipboardText: String? = "hello-ios"
        val runtime = IosDeckInputRuntime(
            sessionController = controller,
            settingsRepo = settingsRepo,
            feedbackBridge = DefaultIosHostFeedbackBridge(),
            config = IosDeckInputRuntimeConfig(
                clipboardTextProvider = { clipboardText },
                engineFactory = { settings, scenario ->
                    val bundle = LiteBundledResources.defaultBundle()
                    LocalChineseInputEngine(
                        dictionary = bundle.pinyinDictionary,
                        converter = bundle.chineseConverter,
                        initialMode = LiteSchemaMode.ENGLISH,
                        initialVariant = settings.chineseVariant,
                        defaultChineseMode = settings.effectiveChineseInputMode(scenario),
                        englishLexicon = bundle.englishLexicon
                    ) to bundle.englishLexicon
                }
            )
        )
        try {
            // Test pure ASCII + Shift dispatch before engine finishes async load.
            val shift = KeySpec("⇧", action = "MOD_SHIFT", style = "modifier")
            val keyA = KeySpec("a", action = "CHAR:a")
            runtime.keySessionListener.onKeyDown(shift, "s1")
            runtime.keySessionListener.onKeyUp(shift, cancelled = false, pressToken = "s1")
            assertTrue(runtime.modifierState.value.shiftActive)
            runtime.keySessionListener.onKeyDown(keyA, "a1")
            runtime.keySessionListener.onKeyUp(keyA, cancelled = false, pressToken = "a1")
            assertFalse(runtime.modifierState.value.shiftActive)

            runtime.updateActiveInputScenario(DeckInputScenario.LEFT_ONE_HANDED)
            val prevT9 = settingsRepo.settings.value.isT9EnabledForScenario(DeckInputScenario.LEFT_ONE_HANDED)
            runtime.toggleScenarioT9(DeckInputScenario.LEFT_ONE_HANDED)
            assertEquals(!prevT9, settingsRepo.settings.value.isT9EnabledForScenario(DeckInputScenario.LEFT_ONE_HANDED))

            // Paste executes cleanly through session controller without throwing.
            runtime.pasteFromClipboard()
            clipboardText = null
            runtime.pasteFromClipboard()

            // Verify keyboard mode normalization removes SYSTEM_IME on iOS.
            assertEquals(KeyboardMode.INTEGRATED_DUOIME, normalizeIosKeyboardMode(KeyboardMode.SYSTEM_IME))
            assertEquals(KeyboardMode.CLASSIC, normalizeIosKeyboardMode(KeyboardMode.CLASSIC))

            // Direct Chinese engine smoke test inside iosTest.
            val engine = createDefaultIosLocalEngine(settingsRepo.settings.value, DeckInputScenario.SPLIT).first
            engine.setMode(LiteSchemaMode.QUANPIN)
            engine.onCharacter('n')
            engine.onCharacter('i')
            assertTrue(engine.snapshot.hasPreEdit)
            assertEquals(ChineseVariant.TRADITIONAL, engine.toggleChineseVariant())
        } finally {
            runtime.dispose()
            controller.dispose()
        }
    }

    @Test
    fun deckAssetLoaderSplitsPathsAndParsesMinimalDeckJson() = runTest {
        assertEquals(Triple("layouts", "default_deck", "json"), splitAssetPath("layouts/default_deck.json"))
        assertEquals(Triple(null, "default_deck", "json"), splitAssetPath("default_deck.json"))

        val minimalJson = """
            {
              "name": "test-deck",
              "leftBase": [[{"label": "q", "action": "CHAR:q"}]],
              "rightBase": [[{"label": "p", "action": "CHAR:p"}]]
            }
        """.trimIndent()
        val parsed = DeckLayoutConfig.load(DeckAssetTextReader { minimalJson })
        assertEquals("test-deck", parsed.name)
        assertEquals("CHAR:q", parsed.leftBase.single().single().action)
        assertEquals("CHAR:p", parsed.rightBase.single().single().action)

        assertFailsWith<IllegalStateException> {
            IosBundleDeckAssetTextReader().readText("layouts/nonexistent_deck_asset_xyz.json")
        }
    }

    @Test
    fun viewportMetricsAndAdjustmentsMatchIpadAndIphoneDimensions() {
        val ipadSettings = AppSettings(
            handMode = DeckHandMode.SPLIT,
            layoutUnlocked = true,
            symmetricDeckWidths = false
        )
        val ipadMetrics = resolveDeckViewportMetrics(
            settings = ipadSettings,
            screenWidthDp = 1133f,
            screenHeightDp = 744f,
            containerSizePx = IntSize(2266, 1488),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )
        assertFalse(ipadMetrics.isPortraitLayout)
        assertTrue(ipadMetrics.effectiveLeftWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP)
        assertTrue(ipadMetrics.effectiveRightWidthDp >= DeckProportionConstraints.MIN_DECK_WIDTH_DP)

        val duoInnerMetrics = resolveDeckViewportMetrics(
            settings = ipadSettings.copy(handMode = DeckHandMode.LEFT_ONE_HANDED, oneHandedSideRailCollapsed = false),
            screenWidthDp = 840f,
            screenHeightDp = 688f,
            containerSizePx = IntSize(1680, 1376),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )
        assertFalse(duoInnerMetrics.isPortraitLayout)

        val iphoneMetrics = resolveDeckViewportMetrics(
            settings = ipadSettings,
            screenWidthDp = 375f,
            screenHeightDp = 812f,
            containerSizePx = IntSize(1125, 2436),
            bottomDockHeightDp = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP
        )
        assertTrue(iphoneMetrics.isPortraitLayout)

        assertTrue(adjustSplitLeftDeckWidth(ipadSettings, 24f, 1133f).leftDeckWidthDp > ipadSettings.leftDeckWidthDp)
        assertTrue(adjustSplitRightDeckWidth(ipadSettings, 24f, 1133f).rightDeckWidthDp > ipadSettings.rightDeckWidthDp)
        assertTrue(
            adjustOneHandedDeckWidth(ipadSettings, 24f, 840f).oneHandedDeckWidthDp > ipadSettings.oneHandedDeckWidthDp
        )
        val railBase = ipadSettings.copy(
            handMode = DeckHandMode.LEFT_ONE_HANDED,
            oneHandedSideRailEnabled = true,
            oneHandedSideRailCollapsed = false
        )
        assertTrue(
            applyOneHandedSideRailSplitterDrag(railBase, -20f, 840f).oneHandedSideRailWidthDp >=
                railBase.oneHandedSideRailWidthDp
        )
        assertTrue(adjustKeypadHeight(ipadSettings, -20f, 744f, 58f).keypadHeightDp > ipadSettings.keypadHeightDp)
        assertTrue(
            adjustPortraitKeypadHeight(ipadSettings, -20f, 812f, 58f).portraitKeypadHeightDp >
                ipadSettings.portraitKeypadHeightDp
        )
    }
}
