/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import dev.duoshell.app.display.DisplayDescriptor
import dev.duoshell.app.display.isWirelessOrVirtualSecondaryDisplay
import dev.duoshell.app.display.selectSecondaryDisplay
import dev.duoshell.app.feedback.HapticCapabilityProbe
import dev.duoshell.app.feedback.HapticEffectPlanner
import dev.duoshell.app.feedback.HapticMotorTier
import dev.duoshell.app.feedback.KeyFeedbackProfile
import dev.duoshell.app.ime.duo.DuoShellTerminalInputSink
import dev.duoshell.app.ime.duo.TerminalKeyCodeMap
import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettingsRepository
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.resolveEffectiveLanguageForTag
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.OpenSshConfigParser
import dev.duoshell.app.ssh.SshCliParseResult
import dev.duoshell.app.ssh.SshCliParser
import dev.duoshell.app.ui.DuoShellViewportMode
import dev.duoshell.app.ui.resolveDuoShellViewportMode
import dev.duoshell.app.ui.resolvePortraitIntegratedDuoImeHeightDp
import dev.duoshell.terminal.TerminalEmulator
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SharedKmpCoreTest {

    @Test
    fun viewportModeParityAcrossIpadIphoneAndSlideOverMatchesConstraints() {
        // Portrait & narrow Slide Over viewports -> PORTRAIT_SINGLE_SCREEN
        assertEquals(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN, resolveDuoShellViewportMode(375f, 812f))
        assertEquals(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN, resolveDuoShellViewportMode(320f, 1024f))
        assertEquals(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN, resolveDuoShellViewportMode(688f, 840f))
        assertEquals(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN, resolveDuoShellViewportMode(744f, 1133f))
        assertEquals(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN, resolveDuoShellViewportMode(820f, 1180f))
        assertEquals(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN, resolveDuoShellViewportMode(1032f, 1376f))
        // Even landscape below MIN_SPLIT_LAYOUT_WIDTH_DP (464dp) stays portrait single-screen
        assertEquals(DuoShellViewportMode.PORTRAIT_SINGLE_SCREEN, resolveDuoShellViewportMode(440f, 360f))

        // Wide landscape viewports (>= 464dp and width >= height) -> LANDSCAPE_SPLIT_DECK
        assertEquals(DuoShellViewportMode.LANDSCAPE_SPLIT_DECK, resolveDuoShellViewportMode(812f, 375f))
        assertEquals(DuoShellViewportMode.LANDSCAPE_SPLIT_DECK, resolveDuoShellViewportMode(840f, 688f))
        assertEquals(DuoShellViewportMode.LANDSCAPE_SPLIT_DECK, resolveDuoShellViewportMode(1133f, 744f))
        assertEquals(DuoShellViewportMode.LANDSCAPE_SPLIT_DECK, resolveDuoShellViewportMode(1180f, 820f))
        assertEquals(DuoShellViewportMode.LANDSCAPE_SPLIT_DECK, resolveDuoShellViewportMode(1376f, 1032f))

        // Overlay preference overrides both portrait and landscape
        assertEquals(
            DuoShellViewportMode.SINGLE_SCREEN_OVERLAY,
            resolveDuoShellViewportMode(1133f, 744f, preferOverlay = true)
        )

        val compactImeHeight = resolvePortraitIntegratedDuoImeHeightDp(
            screenHeightDp = 640f,
            lowerContentHeightDp = 240f,
            effectiveBottomPaddingDp = 0f,
            effectiveBottomDockHeightDp = 48f
        )
        assertTrue(compactImeHeight >= DeckProportionConstraints.COMPACT_MIN_KEYPAD_HEIGHT_DP)
        assertTrue(compactImeHeight < 640f - DeckProportionConstraints.minPortraitTerminalHeightDp(640f))
    }

    @Test
    fun displayPolicyOpenSshCliParserSettingsAndLanguageTagWorkCrossPlatform() {
        val wired = DisplayDescriptor(
            displayId = 2,
            name = "HDMI External",
            widthPx = 1920,
            heightPx = 1080,
            densityDpi = 320,
            flags = 0,
            isPresentationCapable = true
        )
        val cast = wired.copy(displayId = 3, name = "Miracast Wireless Display")
        assertFalse(isWirelessOrVirtualSecondaryDisplay(wired))
        assertTrue(isWirelessOrVirtualSecondaryDisplay(cast))
        assertEquals(wired, selectSecondaryDisplay(listOf(cast, wired), primaryDisplayId = 0))

        val parsedSsh = assertIs<SshCliParseResult.Success>(
            SshCliParser.parse("ssh -p 2222 alice@devbox.example.com")
        )
        assertEquals("alice", parsedSsh.request.username)
        assertEquals("devbox.example.com", parsedSsh.request.host)
        assertEquals(2222, parsedSsh.request.port)

        val doc = OpenSshConfigParser.parse(
            """
            Host prod
                HostName 10.0.0.5
                User ubuntu
                Port 2200
            """.trimIndent()
        )
        val resolved = doc.resolve("prod")
        assertEquals("10.0.0.5", resolved.hostName)
        assertEquals("ubuntu", resolved.user)
        assertEquals(2200, resolved.port)

        val overlongInclude = "a".repeat(520)
        val deepInclude = (1..17).joinToString("/") { "d$it" }
        val docWithLongIncludes = OpenSshConfigParser.parse(
            """
            Include $overlongInclude $deepInclude "~/.ssh/ config"
            Host safe
                HostName 10.0.0.9
            """.trimIndent()
        )
        assertEquals("10.0.0.9", docWithLongIncludes.resolve("safe").hostName)

        val p1 = HostProfile(alias = "a", host = "h1", username = "u")
        val p2 = HostProfile(alias = "b", host = "h2", username = "u")
        assertNotEquals(p1.id, p2.id)

        assertEquals(AppLanguage.ZH_TW, resolveEffectiveLanguageForTag(AppLanguage.FOLLOW_SYSTEM, "zh-Hant-TW"))
        assertEquals(AppLanguage.ZH_CN, resolveEffectiveLanguageForTag(AppLanguage.FOLLOW_SYSTEM, "zh-CN"))
        assertEquals(AppLanguage.EN, resolveEffectiveLanguageForTag(AppLanguage.FOLLOW_SYSTEM, "en-US"))

        val store = InMemorySettingsKeyValueStore()
        val repo = AppSettingsRepository(store = store, isEinkDevice = false)
        repo.update { it.copy(terminalFontSizeSp = 16f) }
        val reloaded = AppSettingsRepository(store = store, isEinkDevice = false)
        assertEquals(16f, reloaded.settings.value.terminalFontSizeSp)
    }

    @Test
    fun terminalInputSinkAndHapticPlannerRunCrossPlatform() {
        val emulator = TerminalEmulator(initialCols = 40, initialRows = 10)
        val emitted = mutableListOf<ByteArray>()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { emitted += it }
        )

        sink.commitText("你好")
        assertEquals("你好", emitted.last().decodeToString())

        sink.sendKey(TerminalKeyCodeMap.KEYCODE_C, TerminalKeyCodeMap.META_CTRL_ON)
        assertContentEquals(byteArrayOf(0x03), emitted.last())

        sink.sendKey(TerminalKeyCodeMap.KEYCODE_DPAD_UP, 0)
        assertContentEquals("\u001B[A".encodeToByteArray(), emitted.last())

        val tier = HapticEffectPlanner.resolveMotorTier(
            HapticCapabilityProbe(
                sdkInt = 34,
                supportsTickAndClickPrimitives = true,
                supportsLowTickPrimitive = true,
                minPrimitiveDurationMs = 8,
                hasAmplitudeControl = true
            )
        )
        assertEquals(HapticMotorTier.PRIMITIVES_API31, tier)
        val oneShot = HapticEffectPlanner.resolveAmplitudeOneShotSpec(
            profile = KeyFeedbackProfile.ALPHA,
            strength = 60
        )
        assertTrue(oneShot.durationMs > 0L)
        assertTrue(oneShot.amplitude > 0)
    }

    @Test
    fun duoImeLiteEngineChineseTypingRoutesThroughTerminalInputSink() = kotlinx.coroutines.test.runTest {
        val emulator = TerminalEmulator(initialCols = 40, initialRows = 10)
        val emitted = mutableListOf<ByteArray>()
        val sink = DuoShellTerminalInputSink(
            emulatorProvider = { emulator },
            sendBytes = { bytes ->
                emitted += bytes
                emulator.processBytes(bytes)
            }
        )
        val engine = dev.duoime.engine.lite.LiteInputEngine.createDefault()
        try {
            engine.selectSchema(dev.duoime.engine.lite.LiteInputEngine.SCHEMA_PINYIN_26)
            for (ch in "nihao") {
                engine.onKey(dev.duoime.core.engine.EngineKeyEvent.fromChar(ch))
            }
            val snapshot = engine.state.value
            assertTrue(snapshot.candidates.isNotEmpty(), "Expected bundled Pinyin candidates for 'nihao'")
            val target = snapshot.candidates.firstOrNull { it.text == "你好" } ?: snapshot.candidates.first()
            val committed = assertIs<dev.duoime.core.model.KeyProcessResult.CommitText>(
                engine.selectCandidate(target.indexOnPage)
            ).text
            assertEquals("你好", committed)
            sink.commitText(committed)
            assertEquals("你好", emitted.last().decodeToString())
            assertTrue(emulator.activeBuffer.dumpVisibleText().contains("你好"))
        } finally {
            engine.close()
        }
    }
}
