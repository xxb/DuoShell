/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import android.view.InputDevice
import android.view.KeyEvent
import dev.duoime.core.model.CandidateNavAction
import dev.duoime.core.model.FieldKind
import dev.duoime.core.model.SymbolTabId
import dev.duoime.core.protocol.ExtensionActionType
import dev.duoime.core.protocol.ExtensionConfigParser
import dev.duoshell.app.input.GamepadLeftStickScrollState
import dev.duoshell.app.input.GamepadTerminalAction
import dev.duoshell.app.input.LeftStickCandidateAction
import dev.duoshell.app.input.LeftStickSample
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.resolveEffectiveKeyboardMode
import dev.duoshell.app.ui.components.AccessoryBarAckTracker
import dev.duoshell.app.ui.components.DuoImeExtensionProtocolPayload
import dev.duoshell.app.ui.components.shouldInterceptSystemImePreImeKey
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.AppStringsZhTw
import dev.duoshell.terminal.SpecialKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuoImeGamepadAndSystemImeTest {
    @Test
    fun keyboardModeDefaultsToIntegratedDuoImeAndEnforces11InchSplitInvariant() {
        val defaults = AppSettings()
        assertEquals(KeyboardMode.INTEGRATED_DUOIME, defaults.keyboardMode)
        val fresh = AppSettings.freshDefaults()
        assertEquals(KeyboardMode.INTEGRATED_DUOIME, fresh.keyboardMode)
        assertTrue(fresh.integratedDuoImeDefaultMigrated)
        assertFalse(fresh.showIntegratedDuoImeRolloutHint)

        // 11" landscape split always stays Classic
        assertEquals(
            KeyboardMode.CLASSIC,
            resolveEffectiveKeyboardMode(
                requested = KeyboardMode.INTEGRATED_DUOIME,
                isDualScreen = false,
                isPortraitLayout = false,
                isSingleScreenOverlay = false,
                handMode = DeckHandMode.SPLIT
            )
        )
        assertEquals(
            KeyboardMode.CLASSIC,
            resolveEffectiveKeyboardMode(
                requested = KeyboardMode.SYSTEM_IME,
                isDualScreen = false,
                isPortraitLayout = false,
                isSingleScreenOverlay = false,
                handMode = DeckHandMode.SPLIT
            )
        )

        // All 4 integrated scenarios honor INTEGRATED_DUOIME / SYSTEM_IME
        assertEquals(
            KeyboardMode.INTEGRATED_DUOIME,
            resolveEffectiveKeyboardMode(
                requested = KeyboardMode.INTEGRATED_DUOIME,
                isDualScreen = true,
                isPortraitLayout = false,
                isSingleScreenOverlay = false,
                handMode = DeckHandMode.SPLIT
            )
        )
        assertEquals(
            KeyboardMode.INTEGRATED_DUOIME,
            resolveEffectiveKeyboardMode(
                requested = KeyboardMode.INTEGRATED_DUOIME,
                isDualScreen = false,
                isPortraitLayout = true,
                isSingleScreenOverlay = false,
                handMode = DeckHandMode.SPLIT
            )
        )
        assertEquals(
            KeyboardMode.INTEGRATED_DUOIME,
            resolveEffectiveKeyboardMode(
                requested = KeyboardMode.INTEGRATED_DUOIME,
                isDualScreen = false,
                isPortraitLayout = false,
                isSingleScreenOverlay = false,
                handMode = DeckHandMode.RIGHT_ONE_HANDED
            )
        )
        assertEquals(
            KeyboardMode.SYSTEM_IME,
            resolveEffectiveKeyboardMode(
                requested = KeyboardMode.SYSTEM_IME,
                isDualScreen = false,
                isPortraitLayout = false,
                isSingleScreenOverlay = true,
                handMode = DeckHandMode.SPLIT
            )
        )
    }

    @Test
    fun integratedHeightBudgetPrioritizesKeyboardMinHeightAndDegradesBayFirst() {
        val (bayTight, kbTight) = DeckProportionConstraints.resolveIntegratedKeyboardBudget(
            availableHeightDp = 280f,
            desiredBayHeightDp = 160f,
            minKeyboardHeightDp = DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP
        )
        assertEquals(56f, bayTight, 0.01f)
        assertEquals(224f, kbTight, 0.01f)

        val (bayCramped, kbCramped) = DeckProportionConstraints.resolveIntegratedKeyboardBudget(
            availableHeightDp = 200f,
            desiredBayHeightDp = 120f,
            minKeyboardHeightDp = DeckProportionConstraints.MIN_INTEGRATED_DUOIME_HEIGHT_DP
        )
        assertEquals(0f, bayCramped, 0.01f)
        assertEquals(200f, kbCramped, 0.01f)
    }

    @Test
    fun gamepadBridgeRoutesCandidateNavActionsAndBypassesDirectControls() {
        assertEquals(
            CandidateNavAction.MoveLeft,
            DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.SendSpecialKey(SpecialKey.LEFT))
        )
        assertEquals(
            CandidateNavAction.PagePrev,
            DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.SendSpecialKey(SpecialKey.PAGE_UP))
        )
        assertEquals(
            CandidateNavAction.PageNext,
            DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.SendSpecialKey(SpecialKey.END))
        )
        assertEquals(
            CandidateNavAction.CommitHighlighted,
            DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.SendSequence(" "))
        )
        assertEquals(
            CandidateNavAction.Cancel,
            DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE))
        )
        assertEquals(
            CandidateNavAction.Backspace,
            DuoImeGamepadBridge.mapGamepadActionToCandidateNav(
                GamepadTerminalAction.SendSpecialKey(SpecialKey.BACKSPACE)
            )
        )

        // Direct terminal/gamepad actions must bypass dispatchNav
        assertNull(DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.SetHardwareCtrl(true)))
        assertNull(DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.SendSequence("\u0002")))
        assertNull(DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.SendSequence("\u0003")))
        assertNull(DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.SendSequence("\u0004")))
        assertNull(DuoImeGamepadBridge.mapGamepadActionToCandidateNav(GamepadTerminalAction.ToggleQuickMenu))
        assertNull(
            DuoImeGamepadBridge.mapGamepadActionToCandidateNav(
                GamepadTerminalAction.ScrollTerminal(scrollUp = true, fastPage = false)
            )
        )
    }

    @Test
    fun gamepadBridgePreservesDangerGuardWhenIdleAndConsumesWhenActive() {
        var selectionFeedbackCount = 0
        var passThroughCount = 0
        var deferredPassThrough: (() -> Unit)? = null

        // Idle ESC: must NOT fire selection feedback prematurely before async passThrough
        DuoImeGamepadBridge.dispatchAction(
            action = GamepadTerminalAction.SendSpecialKey(SpecialKey.ESCAPE),
            selectionActiveHint = false,
            dispatchNav = { _, onPassThrough -> deferredPassThrough = onPassThrough },
            onSelectionActiveFeedback = { selectionFeedbackCount++ },
            onTerminalPassThrough = { passThroughCount++ }
        )
        assertEquals(0, selectionFeedbackCount)
        assertEquals(0, passThroughCount)
        deferredPassThrough!!.invoke()
        assertEquals(1, passThroughCount)

        // Selection active: feedback fires, passThrough NOT invoked
        DuoImeGamepadBridge.dispatchAction(
            action = GamepadTerminalAction.SendSpecialKey(SpecialKey.RIGHT),
            selectionActiveHint = true,
            dispatchNav = { _, _ -> Unit },
            onSelectionActiveFeedback = { selectionFeedbackCount++ },
            onTerminalPassThrough = { passThroughCount++ }
        )
        assertEquals(1, selectionFeedbackCount)
        assertEquals(1, passThroughCount)
    }

    @Test
    fun leftStickHorizontalCandidateNavWorksInIntegratedModeWithoutBreakingClassic() {
        val integratedStick = GamepadLeftStickScrollState()
        val rightRes = integratedStick.onSample(
            sample = LeftStickSample(axisX = 0.9f, axisY = 0f),
            enabled = true,
            nowMs = 100L,
            imeCandidateMode = true,
            horizontalCandidateNav = true
        )
        assertEquals(LeftStickCandidateAction.MOVE_RIGHT, rightRes.candidateAction)
        assertNull(integratedStick.advanceHorizontalTmux(0.5f))

        // Recenter then push left
        integratedStick.onSample(
            sample = LeftStickSample(axisX = 0f, axisY = 0f),
            enabled = true,
            nowMs = 200L,
            imeCandidateMode = true,
            horizontalCandidateNav = true
        )
        val leftRes = integratedStick.onSample(
            sample = LeftStickSample(axisX = -0.9f, axisY = 0f),
            enabled = true,
            nowMs = 300L,
            imeCandidateMode = true,
            horizontalCandidateNav = true
        )
        assertEquals(LeftStickCandidateAction.MOVE_LEFT, leftRes.candidateAction)

        // Classic mode (horizontalCandidateNav = false) does NOT emit horizontal candidate nav
        val classicStick = GamepadLeftStickScrollState()
        val classicRes = classicStick.onSample(
            sample = LeftStickSample(axisX = 0.9f, axisY = 0f),
            enabled = true,
            nowMs = 100L,
            imeCandidateMode = true,
            horizontalCandidateNav = false
        )
        assertNull(classicRes.candidateAction)
    }

    @Test
    fun systemImeExtensionPayloadRoundTripsThroughExtensionConfigParser() {
        val rawJson = DuoImeExtensionProtocolPayload.buildJson()
        val parsed = ExtensionConfigParser.parse(rawJson)
        assertNotNull(parsed)
        val config = parsed!!
        assertEquals(1, config.schemaVersion)
        assertEquals("DuoShell", config.hostName)
        assertEquals(FieldKind.TERMINAL, config.fieldKind)
        assertTrue(config.preferInline)
        assertEquals(true, config.gamepadPassthrough)
        assertEquals(SymbolTabId.CLI, config.defaultSymbolTab)
        assertEquals(listOf("left", "up", "down", "right"), config.toolbarButtons.map { it.id })
        assertTrue(config.toolbarButtons.all { it.actionType == ExtensionActionType.SEND_KEY && it.repeatable })
        assertTrue(config.toolbarButtons.all { it.value.toIntOrNull() != null })
        assertEquals(13, config.accessoryButtons.size)
        assertFalse(config.accessoryButtons.any { it.id == "nl" })
        assertFalse(config.accessoryButtons.any { it.id in setOf("left", "up", "down", "right") })
        val ctrl = config.accessoryButtons.first { it.id == "ctrl" }
        assertEquals(ExtensionActionType.MODIFIER, ctrl.actionType)
        assertEquals("ctrl", ctrl.value)
        val alt = config.accessoryButtons.first { it.id == "alt" }
        assertEquals(ExtensionActionType.MODIFIER, alt.actionType)
        assertEquals("alt", alt.value)
        val ctrlB = config.accessoryButtons.first { it.id == "ctrl_b" }
        assertEquals(ExtensionActionType.SEND_KEY, ctrlB.actionType)
        assertEquals("ctrl+b", ctrlB.value)
        val tab = config.accessoryButtons.first { it.id == "tab" }
        assertEquals(ExtensionActionType.SEND_KEY, tab.actionType)
        assertEquals(ExtensionActionType.SEND_KEY, tab.longPressActionType)
        assertEquals("shift+tab", tab.longPressValue)
        assertEquals("⇧", tab.longPressLabel)
        val usage = config.accessoryButtons.first { it.value == "/usage" }
        assertEquals(ExtensionActionType.SEND_TEXT, usage.actionType)
        assertTrue(usage.longPressSubmit)
    }

    @Test
    fun systemImeProtocolPayloadEmitsMatchingThemeHintsForAllDeckVisualThemes() {
        val cases = listOf(
            Triple(DeckVisualTheme.NEON_LIQUID_GLASS, false, "dark" to "neon_glass"),
            Triple(DeckVisualTheme.CLASSIC_CHARCOAL, false, "dark" to "charcoal"),
            Triple(DeckVisualTheme.PAPER_PARCHMENT, false, "light" to "parchment"),
            Triple(DeckVisualTheme.EINK_MONOCHROME, false, "eink" to "eink_mono"),
            Triple(DeckVisualTheme.EINK_MONOCHROME, true, "eink" to "eink_kaleido")
        )
        for ((visualTheme, kaleido, expected) in cases) {
            val json = DuoImeExtensionProtocolPayload.buildJson(
                visualTheme = visualTheme,
                einkKaleidoAccent = kaleido
            )
            val parsed = ExtensionConfigParser.parse(json)
            assertNotNull("Expected valid protocol JSON for $visualTheme (kaleido=$kaleido)", parsed)
            val theme = parsed!!.theme
            assertNotNull("Expected theme hint for $visualTheme", theme)
            assertEquals(expected.first, theme!!.preset)
            assertEquals(expected.second, theme.skinId)
        }
    }

    @Test
    fun systemImePreImePolicyInterceptsGamepadKeysExceptBackAndPassesPhysicalKeyboard() {
        assertTrue(shouldInterceptSystemImePreImeKey(InputDevice.SOURCE_GAMEPAD, KeyEvent.KEYCODE_BUTTON_A))
        assertTrue(shouldInterceptSystemImePreImeKey(InputDevice.SOURCE_JOYSTICK, KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(shouldInterceptSystemImePreImeKey(InputDevice.SOURCE_DPAD, KeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse(shouldInterceptSystemImePreImeKey(InputDevice.SOURCE_GAMEPAD, KeyEvent.KEYCODE_BACK))
        assertFalse(shouldInterceptSystemImePreImeKey(InputDevice.SOURCE_KEYBOARD, KeyEvent.KEYCODE_A))
        assertFalse(shouldInterceptSystemImePreImeKey(InputDevice.SOURCE_KEYBOARD, KeyEvent.KEYCODE_ENTER))
    }

    @Test
    fun allThreeLocalesProvideCompleteKeyboardModeAndOpenSourceNoticeStrings() {
        val locales = listOf(AppStringsEn, AppStringsZhCn, AppStringsZhTw)
        for (strings in locales) {
            for (mode in KeyboardMode.entries) {
                assertTrue(strings.keyboardModeLabel(mode).isNotBlank())
                assertTrue(strings.keyboardModeDescription(mode).isNotBlank())
            }
            assertTrue(strings.systemIme.openSourceNoticesTitle.isNotBlank())
            assertEquals(10, strings.systemIme.openSourceNoticeEntries.size)
            assertTrue(
                strings.systemIme.openSourceNoticeEntries.all { it.first.isNotBlank() && it.second.isNotBlank() }
            )
            val componentNames = strings.systemIme.openSourceNoticeEntries.map { it.first }
            assertTrue(componentNames.any { it.contains("JSch") })
            assertTrue(componentNames.any { it.contains("BouncyCastle") })
            assertTrue(componentNames.any { it.contains("Maple Mono") })
            assertTrue(componentNames.any { it.contains("AndroidX") })

            assertTrue(strings.settings.privacyPolicyTitle.isNotBlank())
            assertTrue(strings.settings.privacyPolicySubtitle.isNotBlank())
            assertEquals(5, strings.settings.privacyPolicySections.size)
            assertTrue(
                strings.settings.privacyPolicySections.all { it.first.isNotBlank() && it.second.isNotBlank() }
            )
            assertTrue(strings.systemIme.integratedDuoImeRolloutTitle.isNotBlank())
            assertTrue(strings.systemIme.integratedDuoImeRolloutMessage.isNotBlank())
            assertTrue(strings.systemIme.integratedDuoImeRolloutSwitchClassic.isNotBlank())
            assertTrue(strings.systemIme.integratedDuoImeRolloutDismiss.isNotBlank())
            val duoLabel = strings.keyboardModeLabel(KeyboardMode.INTEGRATED_DUOIME)
            val classicLabel = strings.keyboardModeLabel(KeyboardMode.CLASSIC)
            assertTrue(duoLabel.contains("默认") || duoLabel.contains("預設") || duoLabel.contains("Default"))
            assertFalse(classicLabel.contains("默认") || classicLabel.contains("預設") || classicLabel.contains("Default"))
        }
    }

    @Test
    fun migratedIntegratedDuoImeDefaultCoversLegacyOptInSystemImePreV82AndRepeatLoad() {
        // 1. Legacy v0.84.x JSON that defaulted to CLASSIC -> flips once & shows rollout banner
        val legacyClassicJson = """{"keyboardMode":"CLASSIC"}"""
        val legacyClassicMigrated = SettingsJson.decodeFromString<AppSettings>(legacyClassicJson)
            .migratedIntegratedDuoImeDefault(legacyClassicJson)
        assertEquals(KeyboardMode.INTEGRATED_DUOIME, legacyClassicMigrated.keyboardMode)
        assertTrue(legacyClassicMigrated.integratedDuoImeDefaultMigrated)
        assertTrue(legacyClassicMigrated.showIntegratedDuoImeRolloutHint)

        // 2. Pre-v0.82 JSON without keyboardMode key -> flips & shows rollout banner
        val preV82Json = """{"handMode":"LEFT_ONE_HANDED"}"""
        val preV82Migrated = SettingsJson.decodeFromString<AppSettings>(preV82Json)
            .migratedIntegratedDuoImeDefault(preV82Json)
        assertEquals(KeyboardMode.INTEGRATED_DUOIME, preV82Migrated.keyboardMode)
        assertTrue(preV82Migrated.integratedDuoImeDefaultMigrated)
        assertTrue(preV82Migrated.showIntegratedDuoImeRolloutHint)

        // 3. Explicit INTEGRATED_DUOIME opt-in -> preserves quietly without rollout banner
        val optInJson = """{"keyboardMode":"INTEGRATED_DUOIME"}"""
        val optInMigrated = SettingsJson.decodeFromString<AppSettings>(optInJson)
            .migratedIntegratedDuoImeDefault(optInJson)
        assertEquals(KeyboardMode.INTEGRATED_DUOIME, optInMigrated.keyboardMode)
        assertTrue(optInMigrated.integratedDuoImeDefaultMigrated)
        assertFalse(optInMigrated.showIntegratedDuoImeRolloutHint)

        // 4. Explicit SYSTEM_IME choice -> preserves SYSTEM_IME & marks migrated silently
        val systemImeJson = """{"keyboardMode":"SYSTEM_IME"}"""
        val systemImeMigrated = SettingsJson.decodeFromString<AppSettings>(systemImeJson)
            .migratedIntegratedDuoImeDefault(systemImeJson)
        assertEquals(KeyboardMode.SYSTEM_IME, systemImeMigrated.keyboardMode)
        assertTrue(systemImeMigrated.integratedDuoImeDefaultMigrated)
        assertFalse(systemImeMigrated.showIntegratedDuoImeRolloutHint)

        // 5. Post-migration explicit switch back to CLASSIC -> never overridden on reload
        val postMigrationClassicJson = """{"keyboardMode":"CLASSIC","integratedDuoImeDefaultMigrated":true}"""
        val postMigrationClassic = SettingsJson.decodeFromString<AppSettings>(postMigrationClassicJson)
            .migratedIntegratedDuoImeDefault(postMigrationClassicJson)
        assertEquals(KeyboardMode.CLASSIC, postMigrationClassic.keyboardMode)
        assertTrue(postMigrationClassic.integratedDuoImeDefaultMigrated)
        assertFalse(postMigrationClassic.showIntegratedDuoImeRolloutHint)
    }

    @Test
    fun theaterLabelsAvoidProtectedIpNamesWhilePreservingLegacyJsonCompatibility() {
        val bannedTerms = listOf("superman", "calcifer", "ghibli", "超人", "卡西法", "吉卜力", "魔卡")
        val allVisibleLabels = buildList {
            addAll(TheaterMatchup.entries.map { it.badgeLabel })
            for (strings in listOf(AppStringsEn, AppStringsZhCn, AppStringsZhTw)) {
                addAll(strings.enums.theaterMatchups.values)
            }
        }
        for (label in allVisibleLabels) {
            val lower = label.lowercase()
            for (banned in bannedTerms) {
                assertFalse("Found banned IP term '$banned' in '$label'", lower.contains(banned))
            }
        }

        val legacyMappings = listOf(
            "WUKONG_VS_SUPERMAN" to TheaterMatchup.WUKONG_VS_SUPERMAN,
            "CALCIFER_COZY_HEARTH" to TheaterMatchup.CALCIFER_COZY_HEARTH,
            "GHIBLI_MEADOW_TRAIN" to TheaterMatchup.GHIBLI_MEADOW_TRAIN,
            "MAGICAL_STAR_CIRCLE" to TheaterMatchup.MAGICAL_STAR_CIRCLE
        )
        for ((rawName, expected) in legacyMappings) {
            val decoded = SettingsJson.decodeFromString<AppSettings>("""{"theaterMatchup":"$rawName"}""")
            assertEquals(expected, decoded.theaterMatchup)
        }
    }

    @Test
    fun accessoryBarAckTrackerAvoidsFalseFlashAcrossRestartsAndFallsBackOnTimeout() {
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
        val cancelled = mutableListOf<Int>()
        val emitted = mutableListOf<Boolean>()
        val tracker = AccessoryBarAckTracker(
            fallbackDelayMs = 180L,
            scheduleDelayed = { delayMs, action ->
                val id = scheduled.size
                scheduled.add(delayMs to action)
                val cancel: () -> Unit = { cancelled.add(id) }
                cancel
            },
            onStateChanged = { emitted.add(it) }
        )

        // Initial InputConnection before any ack asserts false immediately (clearing any stale host state)
        tracker.onInputConnectionCreated()
        assertFalse(tracker.isAckedActive)
        assertTrue(scheduled.isEmpty())
        assertEquals(listOf(false), emitted)

        // External IME acks ownership
        tracker.onAckReceived(true)
        assertTrue(tracker.isAckedActive)
        assertEquals(listOf(false, true), emitted)

        // Switching SSH tabs triggers restartInput -> onCreateInputConnection;
        // must NOT synchronously emit false, and fast re-ack cancels the fallback timer.
        tracker.onInputConnectionCreated()
        assertTrue(tracker.isAckedActive)
        assertEquals(listOf(false, true), emitted)
        assertEquals(1, scheduled.size)
        assertEquals(180L, scheduled[0].first)

        tracker.onAckReceived(true)
        assertEquals(listOf(0), cancelled)
        assertEquals(listOf(false, true, true), emitted)
        // Stale timer firing after cancel must be ignored
        scheduled[0].second.invoke()
        assertTrue(tracker.isAckedActive)
        assertEquals(listOf(false, true, true), emitted)

        // Switching to a non-protocol IME: timeout fires and restores built-in fallback bar
        tracker.onInputConnectionCreated()
        assertEquals(2, scheduled.size)
        scheduled[1].second.invoke()
        assertFalse(tracker.isAckedActive)
        assertEquals(listOf(false, true, true, false), emitted)

        // Explicit negative ack and dispose cancellation
        tracker.onAckReceived(true)
        tracker.onInputConnectionCreated()
        tracker.dispose()
        assertTrue(cancelled.contains(2))
        scheduled[2].second.invoke()
        assertTrue(tracker.isAckedActive)

        tracker.onAckReceived(false)
        assertFalse(tracker.isAckedActive)
        assertEquals(false, emitted.last())
    }
}
