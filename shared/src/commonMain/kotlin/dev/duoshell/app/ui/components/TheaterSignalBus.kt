/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.platform.SharedLock
import dev.duoshell.app.platform.sharedSynchronized
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.terminal.AnsiPalette
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.TerminalPaletteRegistry
import dev.duoshell.terminal.TerminalRow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TheaterDeckSide {
    LEFT,
    RIGHT
}

enum class TheaterKeyImpulseKind {
    TAP_STRIKE,
    HEAVY_ENTER,
    INTERRUPT_PARRY,
    LAYER_SHIFT
}

enum class TerminalToneHint {
    NEUTRAL,
    ERROR_SURGE,
    SUCCESS_SURGE
}

data class TheaterKeyImpulse(
    val seq: Long,
    val side: TheaterDeckSide,
    val kind: TheaterKeyImpulseKind
)

private const val RED_DOMINANCE_MIN = 60
private const val GREEN_DOMINANCE_MIN = 50
private const val TONE_MIN_PIXELS = 3

/**
 * Lightweight event bus connecting physical deck strikes and quick-shelf commands
 * to the currently active Cyber Theater cartridge without altering bay signatures.
 */
@Stable
class TheaterSignalBus : TheaterDisplaySignalPort {
    private val _impulses = MutableSharedFlow<TheaterKeyImpulse>(
        replay = 0,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val impulses: SharedFlow<TheaterKeyImpulse> = _impulses.asSharedFlow()

    private val _latestImpulse = MutableStateFlow<TheaterKeyImpulse?>(null)
    val latestImpulse: StateFlow<TheaterKeyImpulse?> = _latestImpulse.asStateFlow()

    private val _displayedMatchup = MutableStateFlow<TheaterMatchup?>(null)
    override val displayedMatchup: StateFlow<TheaterMatchup?> = _displayedMatchup.asStateFlow()
    private val _manualJumpSeq = MutableStateFlow(0L)
    val manualJumpSeq: StateFlow<Long> = _manualJumpSeq.asStateFlow()
    private val lock = SharedLock()
    private val displayedByOwner = LinkedHashMap<Any, TheaterMatchup>()

    private var nextSeq: Long = 0L

    fun reportDisplayedMatchup(owner: Any, matchup: TheaterMatchup) {
        sharedSynchronized(lock) {
            displayedByOwner.remove(owner)
            displayedByOwner[owner] = matchup
            _displayedMatchup.value = matchup
        }
    }

    fun clearDisplayedMatchup(owner: Any) {
        sharedSynchronized(lock) {
            if (displayedByOwner.remove(owner) != null) {
                _displayedMatchup.value = displayedByOwner.values.lastOrNull()
            }
        }
    }

    override fun notifyManualMatchupSelected() {
        sharedSynchronized(lock) {
            _manualJumpSeq.value += 1L
        }
    }

    fun recordKeySpec(spec: KeySpec, normalizedX: Float? = null) {
        val kind = classifyKeySpecImpulse(spec)
        sharedSynchronized(lock) {
            val side = resolveKeySide(spec, normalizedX, nextSeq)
            publishLocked(side = side, kind = kind)
        }
    }

    fun recordAlternatingStrike(kind: TheaterKeyImpulseKind = TheaterKeyImpulseKind.TAP_STRIKE) {
        sharedSynchronized(lock) {
            val side = if (nextSeq % 2L == 0L) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT
            publishLocked(side = side, kind = kind)
        }
    }

    fun recordControlBytes(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        var hasInterrupt = false
        var hasEnter = false
        for (b in bytes) {
            val code = b.toInt() and 0xFF
            if (code == 0x03 || code == 0x1B) {
                hasInterrupt = true
                break
            }
            if (code == 0x0D || code == 0x0A) {
                hasEnter = true
            }
        }
        when {
            hasInterrupt -> emit(TheaterDeckSide.LEFT, TheaterKeyImpulseKind.INTERRUPT_PARRY)
            hasEnter -> emit(TheaterDeckSide.RIGHT, TheaterKeyImpulseKind.HEAVY_ENTER)
            else -> emit(TheaterDeckSide.LEFT, TheaterKeyImpulseKind.TAP_STRIKE)
        }
    }

    fun emit(side: TheaterDeckSide, kind: TheaterKeyImpulseKind) {
        sharedSynchronized(lock) {
            publishLocked(side = side, kind = kind)
        }
    }

    private fun publishLocked(side: TheaterDeckSide, kind: TheaterKeyImpulseKind) {
        nextSeq += 1L
        val impulse = TheaterKeyImpulse(
            seq = nextSeq,
            side = side,
            kind = kind
        )
        _latestImpulse.value = impulse
        _impulses.tryEmit(impulse)
    }
}

private fun classifyKeySpecImpulse(spec: KeySpec): TheaterKeyImpulseKind {
    val act = spec.action
    return when {
        act == "ENTER" || act == "SPECIAL:ENTER" -> TheaterKeyImpulseKind.HEAVY_ENTER
        act == "CTRL_CHAR:c" || act == "SPECIAL:ESCAPE" -> TheaterKeyImpulseKind.INTERRUPT_PARRY
        act == "TOGGLE_FN" -> TheaterKeyImpulseKind.LAYER_SHIFT
        else -> TheaterKeyImpulseKind.TAP_STRIKE
    }
}

private val RIGHT_SIDE_ACTIONS = setOf(
    "ENTER",
    "BACKSPACE",
    "SPACE",
    "SPECIAL:UP",
    "SPECIAL:DOWN",
    "SPECIAL:LEFT",
    "SPECIAL:RIGHT"
)

private val LEFT_SIDE_ACTIONS = setOf(
    "TOGGLE_FN",
    "SPECIAL:ESCAPE",
    "SPECIAL:TAB"
)

private fun resolveKeySide(spec: KeySpec, normalizedX: Float?, seqSeed: Long): TheaterDeckSide {
    if (normalizedX != null && normalizedX.isFinite()) {
        return if (normalizedX < 0.5f) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT
    }
    val act = spec.action
    return when {
        act in RIGHT_SIDE_ACTIONS -> TheaterDeckSide.RIGHT
        act in LEFT_SIDE_ACTIONS || act.startsWith("CTRL_CHAR:") || act.startsWith("MOD_") ->
            TheaterDeckSide.LEFT
        seqSeed % 2L == 0L -> TheaterDeckSide.LEFT
        else -> TheaterDeckSide.RIGHT
    }
}

/**
 * Inspects up to two active cursor rows inside the emulator lock (zero allocation)
 * to detect ANSI error-red or success-green bursts for theater reactivity.
 */
internal fun classifyTerminalRowTone(emulator: TerminalEmulator): TerminalToneHint {
    val packedCounts = emulator.withLock {
        val maxRow = (rows - 1).coerceAtLeast(0)
        val cur = cursorRow.coerceIn(0, maxRow)
        val prev = (cur - 1).coerceAtLeast(0)
        var packed = scanRowToneCounts(activeBuffer.getScreenRow(cur))
        if (prev != cur) {
            packed += scanRowToneCounts(activeBuffer.getScreenRow(prev))
        }
        packed
    }
    val redCount = (packedCounts ushr 32).toInt()
    val greenCount = packedCounts.toInt()
    return when {
        redCount >= TONE_MIN_PIXELS && redCount > greenCount -> TerminalToneHint.ERROR_SURGE
        greenCount >= TONE_MIN_PIXELS && greenCount > redCount -> TerminalToneHint.SUCCESS_SURGE
        else -> TerminalToneHint.NEUTRAL
    }
}

private fun scanRowToneCounts(row: TerminalRow): Long {
    var redCount = 0L
    var greenCount = 0L
    val limit = minOf(row.cols, row.codePoints.size, row.fgColors.size)
    for (c in 0 until limit) {
        val cp = row.codePoints[c]
        if (cp == ' '.code || cp == 0) continue
        // Pin to CYBERDECK_DARK so default-palette changes (e.g. Gruvbox olive green / yellow)
        // never misclassify ANSI red/green/yellow/cyan theater surges.
        val resolvedFg = AnsiPalette.resolveForegroundColor(row.fgColors[c], TerminalPaletteRegistry.CYBERDECK_DARK)
        val delta = classifyFgColorTone(resolvedFg)
        if (delta > 0) {
            redCount += 1L
        } else if (delta < 0) {
            greenCount += 1L
        }
    }
    return (redCount shl 32) or greenCount
}

private fun classifyFgColorTone(fg: Int): Int {
    val r = (fg ushr 16) and 0xFF
    val g = (fg ushr 8) and 0xFF
    val b = fg and 0xFF
    val maxGb = if (g > b) g else b
    val maxRb = if (r > b) r else b
    return when {
        r - maxGb >= RED_DOMINANCE_MIN -> 1
        g - maxRb >= GREEN_DOMINANCE_MIN -> -1
        else -> 0
    }
}

val LocalTheaterSignalBus = compositionLocalOf<TheaterSignalBus?> { null }
val LocalOrbitalTelemetryFeed = compositionLocalOf<() -> OrbitalTelemetryFeed> { { OrbitalTelemetryFeed() } }
