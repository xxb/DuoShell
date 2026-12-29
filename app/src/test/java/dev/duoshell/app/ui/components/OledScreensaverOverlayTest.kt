/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import android.app.Activity
import android.content.Context
import androidx.lifecycle.Lifecycle
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.IdleProtectionStage
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.HostTelemetrySnapshot
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ui.OledScreensaverState
import dev.duoshell.app.ui.isOledIdleTimerActive
import dev.duoshell.app.ui.isOledLifecycleStarted
import dev.duoshell.app.ui.isOledPixelOrbitLoopActive
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OledScreensaverOverlayTest {

    @Test
    fun `halton produces expected radical inverse values and guards invalid inputs`() {
        assertEquals(0f, halton(0, base = 2), 1e-6f)
        assertEquals(0f, halton(-3, base = 3), 1e-6f)

        assertEquals(0.5f, halton(1, base = 2), 1e-6f)
        assertEquals(0.25f, halton(2, base = 2), 1e-6f)
        assertEquals(0.75f, halton(3, base = 2), 1e-6f)

        assertEquals(1f / 3f, halton(1, base = 3), 1e-5f)
        assertEquals(2f / 3f, halton(2, base = 3), 1e-5f)
        assertEquals(1f / 9f, halton(3, base = 3), 1e-5f)

        val invalidBase = runCatching { halton(1, base = 1) }
        assertTrue(invalidBase.isFailure)
    }

    @Test
    fun `screensaverPillBiasFraction stays strictly within safe bounds and produces 100 unique non-stagnant positions`() {
        val points = (0 until 100).map { step -> screensaverPillBiasFraction(step) }

        points.forEachIndexed { step, (x, y) ->
            assertTrue(
                "x=$x out of [$SCREENSAVER_PILL_MIN_BIAS, $SCREENSAVER_PILL_MAX_BIAS] at step=$step",
                x in SCREENSAVER_PILL_MIN_BIAS..SCREENSAVER_PILL_MAX_BIAS
            )
            assertTrue(
                "y=$y out of [$SCREENSAVER_PILL_MIN_BIAS, $SCREENSAVER_PILL_MAX_BIAS] at step=$step",
                y in SCREENSAVER_PILL_MIN_BIAS..SCREENSAVER_PILL_MAX_BIAS
            )
        }

        // All 100 consecutive Halton points must be distinct (never repeats or stalls)
        assertEquals(100, points.toSet().size)

        // Consecutive steps must meaningfully shift position
        for (i in 0 until points.lastIndex) {
            val (x1, y1) = points[i]
            val (x2, y2) = points[i + 1]
            val manhattan = abs(x1 - x2) + abs(y1 - y2)
            assertTrue("Step $i -> ${i + 1} barely moved (manhattan=$manhattan)", manhattan > 0.01f)
        }

        // Must cover all 4 quadrants around (0.5, 0.5)
        assertTrue(points.any { (x, y) -> x < 0.5f && y < 0.5f })
        assertTrue(points.any { (x, y) -> x > 0.5f && y < 0.5f })
        assertTrue(points.any { (x, y) -> x < 0.5f && y > 0.5f })
        assertTrue(points.any { (x, y) -> x > 0.5f && y > 0.5f })

        // Negative and extreme integer steps remain bounded
        listOf(Int.MIN_VALUE, -50, -1, Int.MAX_VALUE).forEach { extremeStep ->
            val (x, y) = screensaverPillBiasFraction(extremeStep)
            assertTrue(x in SCREENSAVER_PILL_MIN_BIAS..SCREENSAVER_PILL_MAX_BIAS)
            assertTrue(y in SCREENSAVER_PILL_MIN_BIAS..SCREENSAVER_PILL_MAX_BIAS)
        }
    }

    @Test
    fun `formatQuietDuration formats second minute and hour boundaries cleanly`() {
        assertEquals("0s", formatQuietDuration(-5_000L))
        assertEquals("0s", formatQuietDuration(0L))
        assertEquals("0s", formatQuietDuration(999L))
        assertEquals("4s", formatQuietDuration(4_000L))
        assertEquals("59s", formatQuietDuration(59_000L))
        assertEquals("59s", formatQuietDuration(59_999L))

        assertEquals("1m", formatQuietDuration(60_000L))
        assertEquals("1m 1s", formatQuietDuration(61_000L))
        assertEquals("12m 30s", formatQuietDuration(750_000L))
        assertEquals("59m 59s", formatQuietDuration(3_599_000L))

        assertEquals("1h", formatQuietDuration(3_600_000L))
        assertEquals("1h 1m", formatQuietDuration(3_660_000L))
        assertEquals("2h 3m", formatQuietDuration(7_385_000L))
    }

    @Test
    fun `isTerminalOutputActive honors exact activeOutputWindowMs boundaries`() {
        assertFalse(isTerminalOutputActive(lastTerminalOutputRealtimeMs = null, nowRealtimeMs = 10_000L))
        assertFalse(
            isTerminalOutputActive(
                lastTerminalOutputRealtimeMs = 5_000L,
                nowRealtimeMs = 5_000L,
                activeOutputWindowMs = 0L
            )
        )
        assertFalse(
            isTerminalOutputActive(
                lastTerminalOutputRealtimeMs = 5_000L,
                nowRealtimeMs = 5_000L,
                activeOutputWindowMs = -100L
            )
        )

        // Inside [0, 4000)
        assertTrue(
            isTerminalOutputActive(
                lastTerminalOutputRealtimeMs = 10_000L,
                nowRealtimeMs = 10_000L,
                activeOutputWindowMs = 4_000L
            )
        )
        assertTrue(
            isTerminalOutputActive(
                lastTerminalOutputRealtimeMs = 10_000L,
                nowRealtimeMs = 13_999L,
                activeOutputWindowMs = 4_000L
            )
        )

        // Exact upper boundary (4000ms) is no longer active
        assertFalse(
            isTerminalOutputActive(
                lastTerminalOutputRealtimeMs = 10_000L,
                nowRealtimeMs = 14_000L,
                activeOutputWindowMs = 4_000L
            )
        )
        assertFalse(
            isTerminalOutputActive(
                lastTerminalOutputRealtimeMs = 10_000L,
                nowRealtimeMs = 20_000L,
                activeOutputWindowMs = 4_000L
            )
        )

        // Negative elapsed (clock skew / timestamp in future) is treated as inactive
        assertFalse(
            isTerminalOutputActive(
                lastTerminalOutputRealtimeMs = 10_000L,
                nowRealtimeMs = 9_500L,
                activeOutputWindowMs = 4_000L
            )
        )
    }

    @Test
    fun `resolveConnectionStateLabel maps every ConnectionState to a distinct non-blank label`() {
        val labels = ConnectionState.entries.map { resolveConnectionStateLabel(it) }
        assertEquals(ConnectionState.entries.size, labels.toSet().size)
        labels.forEach { assertTrue("Expected non-blank state label", it.isNotBlank()) }

        assertEquals("沙盒", resolveConnectionStateLabel(ConnectionState.SANDBOX))
        assertEquals("连接中", resolveConnectionStateLabel(ConnectionState.CONNECTING))
        assertEquals("已连接", resolveConnectionStateLabel(ConnectionState.CONNECTED))
        assertEquals("已断开", resolveConnectionStateLabel(ConnectionState.DISCONNECTED))
        assertEquals("连接异常", resolveConnectionStateLabel(ConnectionState.ERROR))
    }

    @Test
    fun `formatScreensaverStatusLines formats null session active output and quiet states`() {
        val nullSession = formatScreensaverStatusLines(
            clockText = "03:15",
            sessionTitle = null,
            connectionState = null,
            lastTerminalOutputRealtimeMs = 1_000L,
            nowRealtimeMs = 2_000L
        )
        assertEquals("03:15 · 无活动终端", nullSession.primaryLine)
        assertEquals("○ 暂无活动终端 · 轻触屏幕唤醒", nullSession.secondaryLine)
        assertFalse(nullSession.isOutputActive)

        val streaming = formatScreensaverStatusLines(
            clockText = "03:15",
            sessionTitle = "prod-web-01",
            connectionState = ConnectionState.CONNECTED,
            lastTerminalOutputRealtimeMs = 10_000L,
            nowRealtimeMs = 13_999L,
            activeOutputWindowMs = 4_000L
        )
        assertEquals("03:15 · prod-web-01 (已连接)", streaming.primaryLine)
        assertEquals("⚡ 终端输出滚动中 · 轻触屏幕唤醒", streaming.secondaryLine)
        assertTrue(streaming.isOutputActive)

        val exactBoundaryQuiet = formatScreensaverStatusLines(
            clockText = "03:15",
            sessionTitle = "prod-web-01",
            connectionState = ConnectionState.CONNECTED,
            lastTerminalOutputRealtimeMs = 10_000L,
            nowRealtimeMs = 14_000L,
            activeOutputWindowMs = 4_000L
        )
        assertEquals("03:15 · prod-web-01 (已连接)", exactBoundaryQuiet.primaryLine)
        assertEquals("✓ 终端已静默 4s · 轻触屏幕唤醒", exactBoundaryQuiet.secondaryLine)
        assertFalse(exactBoundaryQuiet.isOutputActive)

        val noTimestampQuiet = formatScreensaverStatusLines(
            clockText = "03:15",
            sessionTitle = "   ",
            connectionState = ConnectionState.SANDBOX,
            lastTerminalOutputRealtimeMs = null,
            nowRealtimeMs = 100_000L
        )
        assertEquals("03:15 · 终端会话 (沙盒)", noTimestampQuiet.primaryLine)
        assertEquals("✓ 终端已静默 · 轻触屏幕唤醒", noTimestampQuiet.secondaryLine)
        assertFalse(noTimestampQuiet.isOutputActive)

        // Works seamlessly with live ShellSession state values
        val session = ShellSession(initialTitle = "gpu-node", isSandbox = false)
        val liveDisconnected = formatScreensaverStatusLines(
            clockText = "22:40",
            sessionTitle = session.titleState.value,
            connectionState = session.state.value,
            lastTerminalOutputRealtimeMs = 1_000L,
            nowRealtimeMs = 62_000L
        )
        assertEquals("22:40 · gpu-node (已断开)", liveDisconnected.primaryLine)
        assertEquals("✓ 终端已静默 1m 1s · 轻触屏幕唤醒", liveDisconnected.secondaryLine)
        assertNotEquals(streaming.secondaryLine, liveDisconnected.secondaryLine)
    }

    @Test
    fun `formatClockHm renders zero-padded 24-hour HH mm across UTC timestamps`() {
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals("00:00", formatClockHm(0L, utc))
        assertEquals("09:05", formatClockHm((9 * 3600L + 5 * 60L) * 1000L, utc))
        assertEquals("23:59", formatClockHm((23 * 3600L + 59 * 60L) * 1000L, utc))
    }

    @Test
    fun `sanitizeScreensaverBrightness clamps to safe minimum and recovers non-finite floats to 0_15f default`() {
        assertEquals(0.15f, DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS, 1e-6f)
        assertTrue(DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS > MIN_SCREENSAVER_WINDOW_BRIGHTNESS)
        assertEquals(0.01f, sanitizeScreensaverBrightness(-1f), 1e-6f)
        assertEquals(0.01f, sanitizeScreensaverBrightness(0f), 1e-6f)
        assertEquals(0.01f, sanitizeScreensaverBrightness(0.005f), 1e-6f)
        assertEquals(0.01f, sanitizeScreensaverBrightness(0.01f), 1e-6f)
        assertEquals(0.15f, sanitizeScreensaverBrightness(0.15f), 1e-6f)
        assertEquals(0.25f, sanitizeScreensaverBrightness(0.25f), 1e-6f)
        assertEquals(1.0f, sanitizeScreensaverBrightness(1.0f), 1e-6f)
        assertEquals(1.0f, sanitizeScreensaverBrightness(2.5f), 1e-6f)
        assertEquals(DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS, sanitizeScreensaverBrightness(Float.NaN), 1e-6f)
        assertEquals(
            DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS,
            sanitizeScreensaverBrightness(Float.POSITIVE_INFINITY),
            1e-6f
        )
        assertEquals(
            DEFAULT_SCREENSAVER_WINDOW_BRIGHTNESS,
            sanitizeScreensaverBrightness(Float.NEGATIVE_INFINITY),
            1e-6f
        )
    }

    @Test
    fun `formatScreensaverHudModel surfaces unlocked status badge, host state, activity, and wake hint`() {
        val streamingLines = formatScreensaverStatusLines(
            clockText = "14:25",
            sessionTitle = "prod-web-01",
            connectionState = ConnectionState.CONNECTED,
            lastTerminalOutputRealtimeMs = 10_000L,
            nowRealtimeMs = 12_500L
        )
        val streamingHud = formatScreensaverHudModel(
            clockText = "14:25",
            sessionTitle = "prod-web-01",
            connectionState = ConnectionState.CONNECTED,
            statusLines = streamingLines
        )
        assertEquals("14:25", streamingHud.clockText)
        assertEquals(SCREENSAVER_HUD_ACTIVE_BADGE, streamingHud.activeBadgeText)
        assertTrue(streamingHud.activeBadgeText.contains("运行中"))
        assertTrue(streamingHud.activeBadgeText.contains("未锁屏"))
        assertEquals("prod-web-01 · 已连接", streamingHud.sessionLine)
        assertEquals("已连接", streamingHud.stateLabel)
        assertEquals("⚡ 终端输出滚动中", streamingHud.activityLine)
        assertEquals(SCREENSAVER_HUD_WAKE_HINT, streamingHud.wakeHintText)
        assertTrue(streamingHud.wakeHintText.contains("轻触"))
        assertTrue(streamingHud.wakeHintText.contains("请勿按电源键"))
        assertTrue(streamingHud.isOutputActive)

        val quietLines = formatScreensaverStatusLines(
            clockText = "14:26",
            sessionTitle = "prod-web-01",
            connectionState = ConnectionState.CONNECTED,
            lastTerminalOutputRealtimeMs = 10_000L,
            nowRealtimeMs = 20_000L
        )
        val quietHud = formatScreensaverHudModel(
            clockText = "14:26",
            sessionTitle = "prod-web-01",
            connectionState = ConnectionState.CONNECTED,
            statusLines = quietLines
        )
        assertEquals("✓ 终端已静默 10s", quietHud.activityLine)
        assertFalse(quietHud.isOutputActive)

        val errorLines = formatScreensaverStatusLines(
            clockText = "14:27",
            sessionTitle = "gpu-node",
            connectionState = ConnectionState.ERROR,
            lastTerminalOutputRealtimeMs = null,
            nowRealtimeMs = 30_000L
        )
        val errorHud = formatScreensaverHudModel(
            clockText = "14:27",
            sessionTitle = "gpu-node",
            connectionState = ConnectionState.ERROR,
            statusLines = errorLines
        )
        assertEquals("gpu-node · 连接异常", errorHud.sessionLine)
        assertEquals("连接异常", errorHud.stateLabel)
        assertEquals("✓ 终端已静默", errorHud.activityLine)

        val nullLines = formatScreensaverStatusLines(
            clockText = "14:28",
            sessionTitle = null,
            connectionState = null,
            lastTerminalOutputRealtimeMs = null,
            nowRealtimeMs = 30_000L
        )
        val nullHud = formatScreensaverHudModel(
            clockText = "14:28",
            sessionTitle = null,
            connectionState = null,
            statusLines = nullLines
        )
        assertEquals("无活动终端", nullHud.sessionLine)
        assertEquals("待命", nullHud.stateLabel)
        assertEquals("○ 暂无活动终端", nullHud.activityLine)
    }

    @Test
    fun `resolveScreensaverHudColors produces distinct high-contrast semantic accents`() {
        val outputColors = resolveScreensaverHudColors(ConnectionState.CONNECTED, isOutputActive = true)
        val connectedQuietColors = resolveScreensaverHudColors(ConnectionState.CONNECTED, isOutputActive = false)
        val connectingColors = resolveScreensaverHudColors(ConnectionState.CONNECTING, isOutputActive = false)
        val sandboxColors = resolveScreensaverHudColors(ConnectionState.SANDBOX, isOutputActive = false)
        val errorColors = resolveScreensaverHudColors(ConnectionState.ERROR, isOutputActive = false)
        val disconnectedColors = resolveScreensaverHudColors(ConnectionState.DISCONNECTED, isOutputActive = false)

        assertNotEquals(outputColors.borderColor, connectedQuietColors.borderColor)
        assertNotEquals(connectedQuietColors.borderColor, errorColors.borderColor)
        assertNotEquals(connectingColors.borderColor, sandboxColors.borderColor)
        assertNotEquals(errorColors.borderColor, disconnectedColors.borderColor)
    }

    @Test
    fun `computeScreensaverCardTopLeftDp keeps larger HUD card inside 16dp safe bounds without edge clipping`() {
        val viewports = listOf(
            // 11.2" landscape tablet
            1280f to 800f,
            // portrait phone
            412f to 915f,
            // landscape phone
            800f to 360f
        )
        val cardWidthDp = 340f
        val cardHeightDp = 184f

        for ((widthDp, heightDp) in viewports) {
            val positions = (0 until 100).map { step ->
                computeScreensaverCardTopLeftDp(
                    containerWidthDp = widthDp,
                    containerHeightDp = heightDp,
                    cardWidthDp = cardWidthDp,
                    cardHeightDp = cardHeightDp,
                    orbitStep = step
                )
            }
            val effectiveW = minOf(cardWidthDp, widthDp - SCREENSAVER_OVERLAY_EDGE_MARGIN_DP * 2f)
            val effectiveH = minOf(cardHeightDp, heightDp - SCREENSAVER_OVERLAY_EDGE_MARGIN_DP * 2f)
            positions.forEachIndexed { step, (left, top) ->
                assertTrue(
                    "left=$left clipped on ${widthDp}x$heightDp step=$step",
                    left >= SCREENSAVER_OVERLAY_EDGE_MARGIN_DP - 0.01f
                )
                assertTrue(
                    "right=${left + effectiveW} clipped on ${widthDp}x$heightDp step=$step",
                    left + effectiveW <= widthDp - SCREENSAVER_OVERLAY_EDGE_MARGIN_DP + 0.01f
                )
                assertTrue(
                    "top=$top clipped on ${widthDp}x$heightDp step=$step",
                    top >= SCREENSAVER_OVERLAY_EDGE_MARGIN_DP - 0.01f
                )
                assertTrue(
                    "bottom=${top + effectiveH} clipped on ${widthDp}x$heightDp step=$step",
                    top + effectiveH <= heightDp - SCREENSAVER_OVERLAY_EDGE_MARGIN_DP + 0.01f
                )
            }
            val midLeft = (widthDp - effectiveW) * 0.5f
            val midTop = (heightDp - effectiveH) * 0.5f
            assertTrue(positions.any { (x, y) -> x < midLeft && y < midTop })
            assertTrue(positions.any { (x, y) -> x > midLeft && y < midTop })
            assertTrue(positions.any { (x, y) -> x < midLeft && y > midTop })
            assertTrue(positions.any { (x, y) -> x > midLeft && y > midTop })
        }
    }

    @Test
    fun `overlay and OLED state loops gate strictly on Lifecycle_State_STARTED`() {
        assertFalse(isScreensaverOverlayLoopActive(active = true, lifecycleState = Lifecycle.State.CREATED))
        assertFalse(isScreensaverOverlayLoopActive(active = false, lifecycleState = Lifecycle.State.STARTED))
        assertTrue(isScreensaverOverlayLoopActive(active = true, lifecycleState = Lifecycle.State.STARTED))
        assertTrue(isScreensaverOverlayLoopActive(active = true, lifecycleState = Lifecycle.State.RESUMED))

        assertFalse(isOledLifecycleStarted(Lifecycle.State.INITIALIZED))
        assertFalse(isOledLifecycleStarted(Lifecycle.State.CREATED))
        assertTrue(isOledLifecycleStarted(Lifecycle.State.STARTED))
        assertTrue(isOledLifecycleStarted(Lifecycle.State.RESUMED))

        val settings = AppSettings.freshDefaults()
        assertFalse(
            isOledIdleTimerActive(
                isUiStarted = false,
                isScreensaverActive = false,
                modalOrVoiceActive = false,
                settings = settings
            )
        )
        assertTrue(
            isOledIdleTimerActive(
                isUiStarted = true,
                isScreensaverActive = false,
                modalOrVoiceActive = false,
                settings = settings
            )
        )
        assertFalse(
            isOledPixelOrbitLoopActive(
                isUiStarted = false,
                isScreensaverActive = false,
                settings = settings
            )
        )
        assertTrue(
            isOledPixelOrbitLoopActive(
                isUiStarted = true,
                isScreensaverActive = false,
                settings = settings
            )
        )
    }

    @Test
    fun `returning from long background re-baselines idle timer without instant screensaver flash`() {
        var nowMs = 1_000L
        val settings = AppSettings.freshDefaults().copy(
            deckAutoDimSeconds = 60,
            oledScreensaverSeconds = 180
        )
        val state = OledScreensaverState(
            clockMs = { nowMs },
            initialSettings = settings
        )

        // Foreground STARTED at t = 1s
        state.onLifecycleStartedChanged(true)
        nowMs = 10_000L
        state.tickIdleCheck()
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)

        // App moves to background (ON_STOP -> CREATED) for 5 minutes (> 180s screensaver threshold)
        state.onLifecycleStartedChanged(false)
        nowMs = 310_000L

        // Returning to foreground (ON_START -> STARTED) must reset idle anchor instead of blacking out
        state.onLifecycleStartedChanged(true)
        assertEquals(310_000L, state.lastInteractionRealtimeMs)
        assertEquals(0L, state.idleElapsedMs)
        assertEquals(IdleProtectionStage.ACTIVE, state.protectionStage)
        assertFalse(state.isScreensaverActive)

        // Subsequent idle ticks count cleanly from foreground return time
        nowMs = 370_000L
        state.tickIdleCheck()
        assertEquals(60_000L, state.idleElapsedMs)
        assertEquals(IdleProtectionStage.DECK_DIMMED, state.protectionStage)

        nowMs = 490_000L
        state.tickIdleCheck()
        assertEquals(180_000L, state.idleElapsedMs)
        assertEquals(IdleProtectionStage.SCREENSAVER, state.protectionStage)
    }

    @Test
    fun `returning from background preserves manual screensaver active state`() {
        var nowMs = 2_000L
        val state = OledScreensaverState(
            clockMs = { nowMs },
            initialSettings = AppSettings.freshDefaults()
        )
        state.onLifecycleStartedChanged(true)
        state.activateManualScreensaver()
        assertTrue(state.isScreensaverActive)

        state.onLifecycleStartedChanged(false)
        nowMs = 250_000L
        state.onLifecycleStartedChanged(true)

        assertTrue(state.manualScreensaverActive)
        assertTrue(state.isScreensaverActive)
        assertEquals(250_000L, state.lastInteractionRealtimeMs)
    }

    @Test
    fun `aurora decay loop settles velocity and energy to zero when lifecycle leaves STARTED`() = runTest {
        assertFalse(isAuroraMotionLifecycleStarted(Lifecycle.State.CREATED))
        assertTrue(isAuroraMotionLifecycleStarted(Lifecycle.State.STARTED))

        val state = AuroraMotionState(initialPhase = 0.5f)
        var continueAllowed = true
        var frames = 0

        runAuroraDecayLoop(
            state = state,
            canContinue = { continueAllowed },
            awaitFrameNanos = { step ->
                frames++
                val stop = step(frames * 16_000_000L)
                if (frames == 2) {
                    continueAllowed = false
                }
                stop
            }
        )

        assertEquals(0f, state.velocity, 1e-6f)
        assertEquals(0f, state.energy, 1e-6f)
        assertTrue("Expected decay loop to stop immediately when continueAllowed flips false", frames <= 3)

        // Also verify coroutine cancellation while suspended settles velocity/energy cleanly
        val suspendedState = AuroraMotionState(initialPhase = 1.0f)
        val frameEntered = CompletableDeferred<Unit>()
        val job = launch {
            runAuroraDecayLoop(
                state = suspendedState,
                canContinue = { true },
                awaitFrameNanos = {
                    frameEntered.complete(Unit)
                    CompletableDeferred<Boolean>().await()
                }
            )
        }
        frameEntered.await()
        assertTrue(suspendedState.energy > 0f)
        assertTrue(suspendedState.velocity > 0f)
        job.cancel()
        job.join()

        assertEquals(0f, suspendedState.velocity, 1e-6f)
        assertEquals(0f, suspendedState.energy, 1e-6f)
    }

    @Test
    fun `aurora applyStrike accumulates momentum across successive keypresses while decay loop runs`() = runTest {
        val state = AuroraMotionState(initialPhase = 0.0f)
        state.applyStrike()
        val firstVelocity = state.velocity
        assertTrue(firstVelocity > 0f)

        var frameCount = 0
        runAuroraDecayLoop(
            state = state,
            canContinue = { true },
            applyInitialStrike = false,
            awaitFrameNanos = { step ->
                frameCount++
                if (frameCount == 2) {
                    // Simulate a second key strike mid-decay without settling existing momentum
                    state.applyStrike()
                    assertTrue(state.velocity > firstVelocity)
                }
                step(frameCount * 16_000_000L)
            }
        )
        assertEquals(0f, state.velocity, 1e-6f)
        assertEquals(0f, state.energy, 1e-6f)
    }

    @Test
    fun `cancelling telemetry polling loop on ON_STOP resets refreshingSessionId without error`() = runTest {
        val telemetryState = HostTelemetryState()
        val probeStarted = CompletableDeferred<Unit>()
        val job = launch {
            runTelemetryPollingLoop(
                telemetryState = telemetryState,
                sessionId = "ssh-1",
                sessionState = ConnectionState.CONNECTED,
                sampleTelemetry = {
                    probeStarted.complete(Unit)
                    CompletableDeferred<Result<HostTelemetrySnapshot>>().await()
                }
            )
        }
        probeStarted.await()
        assertEquals("ssh-1", telemetryState.refreshingSessionId)

        job.cancel()
        job.join()

        assertNull(telemetryState.refreshingSessionId)
        assertNull(telemetryState.errorFor("ssh-1"))
    }

    @Test
    fun `findActivity extension exposes expected Context to Activity signature`() {
        val method = Class
            .forName("dev.duoshell.app.ui.components.OledScreensaverOverlayKt")
            .getDeclaredMethod("findActivity", Context::class.java)
        assertEquals(Activity::class.java, method.returnType)
    }
}
