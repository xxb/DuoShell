/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.feedback.IosDeckKeyFeedbackPort
import dev.duoshell.app.ui.components.createIosKeycapTextRendererForTest
import dev.duoshell.terminal.defaultMonospaceTypeface
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class RecordingIosFeedbackBridge : IosHostFeedbackBridge {
    val keyHaptics = mutableListOf<Boolean>()
    var longPressCount = 0

    override fun performKeyHaptic(strong: Boolean) {
        keyHaptics += strong
    }

    override fun performLongPressHaptic() {
        longPressCount++
    }
}

class IosPhase2AKeycapAndFeedbackTest {
    @Test
    fun iosKeycapTextRendererMeasuresAsciiAndCjkAndClosesIdempotently() {
        val renderer = createIosKeycapTextRendererForTest(defaultMonospaceTypeface())
        renderer.configureFrame(isEinkTheme = false)
        val asciiWidth = renderer.measureTextWidth("A", 16f, bold = false)
        assertTrue(asciiWidth > 0f)

        val ctrlWidth = renderer.measureTextWidth("CTRL", 16f, bold = false)
        assertTrue(
            abs(ctrlWidth - asciiWidth * 4f) <= 0.5f,
            "Expected multi-char keycap 'CTRL' width ($ctrlWidth) ≈ 4 * 'A' ($asciiWidth)"
        )

        val cjkSamples = listOf("中", "文", "终", "端", "挤", "，")
        val cjkWidths = cjkSamples.map { ch -> renderer.measureTextWidth(ch, 16f, bold = false) }
        val firstCjkWidth = cjkWidths.first()
        cjkSamples.zip(cjkWidths).forEach { (ch, width) ->
            assertTrue(width > asciiWidth * 1.3f, "Expected wide CJK '$ch' width ($width) > 1.3x ASCII ($asciiWidth)")
            assertTrue(
                abs(width - firstCjkWidth) <= 0.1f,
                "Expected uniform CJK '$ch' width ($width) matching '中' ($firstCjkWidth)"
            )
        }

        val mixedSample = "中文测试abc"
        val expectedMixed = mixedSample.map { ch ->
            renderer.measureTextWidth(ch.toString(), 16f, bold = false)
        }.sum()
        val measuredMixed = renderer.measureTextWidth(mixedSample, 16f, bold = false)
        assertTrue(
            abs(measuredMixed - expectedMixed) <= 0.5f,
            "Expected keycap '$mixedSample' width ($measuredMixed) ≈ $expectedMixed"
        )

        val emojiWidth = renderer.measureTextWidth("🚀", 16f, bold = false)
        assertTrue(emojiWidth > asciiWidth, "Expected emoji width ($emojiWidth) > ASCII ($asciiWidth)")
        val cjkEmojiWidth = renderer.measureTextWidth("中🚀", 16f, bold = false)
        assertTrue(
            abs(cjkEmojiWidth - (firstCjkWidth + emojiWidth)) <= 0.5f,
            "Expected '中🚀' width ($cjkEmojiWidth) ≈ ${firstCjkWidth + emojiWidth}"
        )

        assertTrue(renderer.baselineCenterOffset(16f, bold = false).isFinite())

        renderer.configureFrame(isEinkTheme = true)
        assertTrue(renderer.measureTextWidth("A", 16f, bold = true) > 0f)

        renderer.close()
        renderer.close()
        assertEquals(0f, renderer.measureTextWidth("A", 16f, bold = false))
        assertEquals(0f, renderer.baselineCenterOffset(16f, bold = false))
    }

    @Test
    fun iosDeckKeyFeedbackPortRoutesProfilesSuppressesAndDebounces() {
        var nowNs = 1_000_000_000L
        val bridge = RecordingIosFeedbackBridge()
        val port = IosDeckKeyFeedbackPort(bridge = bridge, nanoClockNs = { nowNs })
        val alphaKey = KeySpec(label = "a", action = "CHAR:a")
        val spaceKey = KeySpec(label = "␣", action = "SPACE")
        val shiftKey = KeySpec(label = "⇧", action = "MOD_SHIFT")

        // Suppressed when disabled or zero strength.
        port.onKeyPress(alphaKey, hapticEnabled = false, hapticStrength = 2, soundEnabled = false, soundVolume = 0f)
        port.onKeyPress(alphaKey, hapticEnabled = true, hapticStrength = 0, soundEnabled = false, soundVolume = 0f)
        assertTrue(bridge.keyHaptics.isEmpty())

        // Alpha -> strong = false; debounced within 8ms.
        port.onKeyPress(alphaKey, hapticEnabled = true, hapticStrength = 2, soundEnabled = false, soundVolume = 0f)
        nowNs += 5_000_000L
        port.onKeyPress(alphaKey, hapticEnabled = true, hapticStrength = 2, soundEnabled = false, soundVolume = 0f)
        assertEquals(listOf(false), bridge.keyHaptics)

        // Stabilized key after 8ms -> strong = true.
        nowNs += 4_000_000L
        port.onKeyPress(spaceKey, hapticEnabled = true, hapticStrength = 2, soundEnabled = false, soundVolume = 0f)
        assertEquals(listOf(false, true), bridge.keyHaptics)

        // Flick debounced within 12ms.
        nowNs += 12_000_000L
        port.onFlickOrSelect(hapticEnabled = true, hapticStrength = 2, soundEnabled = false, soundVolume = 0f)
        nowNs += 3_000_000L
        port.onFlickOrSelect(hapticEnabled = true, hapticStrength = 2, soundEnabled = false, soundVolume = 0f)
        assertEquals(listOf(false, true, true), bridge.keyHaptics)

        // Modifier -> strong = true after repeat/trackpad debounce gaps.
        nowNs += 27_000_000L
        port.onKeyRepeat(shiftKey, hapticEnabled = true, hapticStrength = 2, soundEnabled = false, soundVolume = 0f)
        nowNs += 1_000_000L
        port.onKeyRepeat(shiftKey, hapticEnabled = true, hapticStrength = 2, soundEnabled = false, soundVolume = 0f)
        nowNs += 21_000_000L
        port.onTrackpadTick(hapticEnabled = true, hapticStrength = 2)
        nowNs += 2_000_000L
        port.onTrackpadTick(hapticEnabled = true, hapticStrength = 2)
        nowNs += 10_000_000L
        port.onKeyPress(shiftKey, hapticEnabled = true, hapticStrength = 2, soundEnabled = false, soundVolume = 0f)
        assertEquals(listOf(false, true, true, false, false, true), bridge.keyHaptics)
    }
}
