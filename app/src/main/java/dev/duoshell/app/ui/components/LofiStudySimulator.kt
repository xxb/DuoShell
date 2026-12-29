/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.PI

internal const val MAX_RAIN_STREAKS = 24
internal const val MAX_MUSIC_NOTES = 8

private const val DEFAULT_LOFI_SEED = 0x59B3E2074A81C63DL
private const val PAGE_FLIP_DURATION_SEC = 0.55f
private const val TEA_SIP_DURATION_SEC = 1.15f
private const val MOON_CLEAR_DURATION_SEC = 2.30f
private const val AHOGE_ALERT_DURATION_SEC = 1.40f
private const val MUSIC_NOTE_LIFETIME_SEC = 1.35f

internal enum class LofiStudyMood {
    QUIET_FOCUS,
    LOFI_JAMMING,
    TEA_SIPPING,
    STARRY_STRETCH,
    QUIZZICAL_AHOGE
}

internal data class RainStreakPose(
    val x: Float,
    val y: Float,
    val length: Float
)

internal data class MusicNotePose(
    val x: Float,
    val y: Float,
    val progress: Float,
    val isDouble: Boolean,
    val hueIndex: Int
)

internal data class LofiStudySnapshot(
    val mood: LofiStudyMood = LofiStudyMood.QUIET_FOCUS,
    val penProgress: Float = 0.2f,
    val pageFlipProgress: Float = 0f,
    val teaSipProgress: Float = 0f,
    val moonClearProgress: Float = 0f,
    val ahogeAlertProgress: Float = 0f,
    val ahogeSwayPhase: Float = 0f,
    val catTailPhase: Float = 0f,
    val steamPhase: Float = 0f,
    val eqPhase: Float = 0f,
    val blinkClosed: Boolean = false,
    val rainIntensity: Float = 0.5f,
    val rainStreaks: List<RainStreakPose> = emptyList(),
    val musicNotes: List<MusicNotePose> = emptyList(),
    val pagesTurned: Int = 0,
    val teaSips: Int = 0,
    val notesFloated: Int = 0
)

/**
 * Stateful pure-Kotlin simulation for the Lo-Fi Rainy Window Study Girl theater cartridge.
 */
internal class LofiStudySimulator(seed: Long = DEFAULT_LOFI_SEED) {
    private val rng = SplitMix64Rng(seed)

    private val rainX = FloatArray(MAX_RAIN_STREAKS) { rng.nextRange(0.06f, 0.44f) }
    private val rainY = FloatArray(MAX_RAIN_STREAKS) { rng.nextRange(0.14f, 0.72f) }
    private val rainSpeed = FloatArray(MAX_RAIN_STREAKS) { rng.nextRange(0.45f, 0.85f) }
    private val rainLen = FloatArray(MAX_RAIN_STREAKS) { rng.nextRange(0.04f, 0.09f) }

    private val noteActive = BooleanArray(MAX_MUSIC_NOTES)
    private val noteX = FloatArray(MAX_MUSIC_NOTES)
    private val noteY = FloatArray(MAX_MUSIC_NOTES)
    private val noteVx = FloatArray(MAX_MUSIC_NOTES)
    private val noteVy = FloatArray(MAX_MUSIC_NOTES)
    private val noteTimer = FloatArray(MAX_MUSIC_NOTES)
    private val noteDouble = BooleanArray(MAX_MUSIC_NOTES)
    private val noteHue = IntArray(MAX_MUSIC_NOTES)
    private var noteCursor = 0

    private var mood: LofiStudyMood = LofiStudyMood.QUIET_FOCUS
    private var penProgress: Float = 0.2f
    private var pageFlipTimerSec: Float = 0f
    private var teaSipTimerSec: Float = 0f
    private var moonClearTimerSec: Float = 0f
    private var ahogeAlertTimerSec: Float = 0f
    private var ahogeSwayPhase: Float = 0f
    private var catTailPhase: Float = 0f
    private var steamPhase: Float = 0f
    private var eqPhase: Float = 0f
    private var blinkCycleSec: Float = rng.nextRange(0f, 1.8f)
    private var rainIntensity: Float = 0.5f
    private var pagesTurned: Int = 0
    private var teaSips: Int = 0
    private var notesFloated: Int = 0

    fun currentSnapshot(): LofiStudySnapshot = LofiStudySnapshot(
        mood = mood,
        penProgress = penProgress,
        pageFlipProgress = (pageFlipTimerSec / PAGE_FLIP_DURATION_SEC).coerceIn(0f, 1f),
        teaSipProgress = (teaSipTimerSec / TEA_SIP_DURATION_SEC).coerceIn(0f, 1f),
        moonClearProgress = (moonClearTimerSec / MOON_CLEAR_DURATION_SEC).coerceIn(0f, 1f),
        ahogeAlertProgress = (ahogeAlertTimerSec / AHOGE_ALERT_DURATION_SEC).coerceIn(0f, 1f),
        ahogeSwayPhase = ahogeSwayPhase,
        catTailPhase = catTailPhase,
        steamPhase = steamPhase,
        eqPhase = eqPhase,
        blinkClosed = blinkCycleSec > 3.70f && ahogeAlertTimerSec <= 0f,
        rainIntensity = rainIntensity,
        rainStreaks = buildRainPoses(),
        musicNotes = buildNotePoses(),
        pagesTurned = pagesTurned,
        teaSips = teaSips,
        notesFloated = notesFloated
    )

    fun recordTerminalUpdate() {
        penProgress = (penProgress + 0.14f) % 1f
        if (rng.chance(0.40f)) {
            spawnMusicNote()
        }
        mood = resolvePreservedMood(LofiStudyMood.LOFI_JAMMING)
    }

    fun triggerTapBoost() {
        ahogeAlertTimerSec = 0f
        teaSipTimerSec = TEA_SIP_DURATION_SEC
        teaSips += 1
        mood = resolvePreservedMood(LofiStudyMood.TEA_SIPPING)
        repeat(2) { spawnMusicNote() }
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                ahogeAlertTimerSec = 0f
                teaSipTimerSec = TEA_SIP_DURATION_SEC
                teaSips += 1
                mood = resolvePreservedMood(LofiStudyMood.TEA_SIPPING)
                spawnMusicNote()
            }
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                pageFlipTimerSec = PAGE_FLIP_DURATION_SEC
                pagesTurned += 1
                penProgress = 0.08f
                mood = resolvePreservedMood(LofiStudyMood.LOFI_JAMMING)
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                ahogeAlertTimerSec = 0f
                mood = resolvePreservedMood(LofiStudyMood.QUIET_FOCUS)
            }
            TheaterKeyImpulseKind.TAP_STRIKE -> {
                penProgress = (penProgress + 0.16f) % 1f
                spawnMusicNote()
                mood = resolvePreservedMood(LofiStudyMood.LOFI_JAMMING)
            }
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.SUCCESS_SURGE -> {
                ahogeAlertTimerSec = 0f
                moonClearTimerSec = MOON_CLEAR_DURATION_SEC
                mood = LofiStudyMood.STARRY_STRETCH
                repeat(2) { spawnMusicNote() }
            }
            TerminalToneHint.ERROR_SURGE -> {
                moonClearTimerSec = 0f
                ahogeAlertTimerSec = AHOGE_ALERT_DURATION_SEC
                mood = LofiStudyMood.QUIZZICAL_AHOGE
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): LofiStudySnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        val dt = deltaSec.coerceIn(0f, 0.25f)

        pageFlipTimerSec = (pageFlipTimerSec - dt).coerceAtLeast(0f)
        teaSipTimerSec = (teaSipTimerSec - dt).coerceAtLeast(0f)
        moonClearTimerSec = (moonClearTimerSec - dt).coerceAtLeast(0f)
        ahogeAlertTimerSec = (ahogeAlertTimerSec - dt).coerceAtLeast(0f)

        val (pace, targetRain) = when (snapshot.intensity) {
            BattleIntensity.STANDOFF -> 0.80f to 0.42f
            BattleIntensity.SKIRMISH -> 1.25f to 0.68f
            BattleIntensity.CLIMAX -> 1.85f to 0.95f
            BattleIntensity.FINISHER -> 1.00f to 0.35f
        }
        val effectiveRain = if (moonClearTimerSec > 0f) 0.12f else targetRain
        rainIntensity += (effectiveRain - rainIntensity) * (dt * 3.5f).coerceIn(0f, 1f)

        val twoPi = (PI * 2.0).toFloat()
        ahogeSwayPhase = (ahogeSwayPhase + dt * 2.8f * pace) % twoPi
        catTailPhase = (catTailPhase + dt * 2.1f * pace) % twoPi
        steamPhase = (steamPhase + dt * 1.9f) % twoPi
        eqPhase = (eqPhase + dt * 6.5f * pace) % twoPi
        blinkCycleSec = (blinkCycleSec + dt) % 3.90f

        stepRain(dt, pace)
        stepMusicNotes(dt)
        settleMoodAfterTimers(snapshot.intensity)
        return currentSnapshot()
    }

    private fun resolvePreservedMood(fallback: LofiStudyMood): LofiStudyMood = when {
        ahogeAlertTimerSec > 0f -> LofiStudyMood.QUIZZICAL_AHOGE
        moonClearTimerSec > 0f -> LofiStudyMood.STARRY_STRETCH
        teaSipTimerSec > 0f -> LofiStudyMood.TEA_SIPPING
        else -> fallback
    }

    private fun settleMoodAfterTimers(intensity: BattleIntensity) {
        mood = when {
            ahogeAlertTimerSec > 0f -> LofiStudyMood.QUIZZICAL_AHOGE
            moonClearTimerSec > 0f -> LofiStudyMood.STARRY_STRETCH
            teaSipTimerSec > 0f -> LofiStudyMood.TEA_SIPPING
            intensity != BattleIntensity.STANDOFF -> LofiStudyMood.LOFI_JAMMING
            else -> LofiStudyMood.QUIET_FOCUS
        }
    }

    private fun spawnMusicNote() {
        val idx = noteCursor
        noteCursor = (noteCursor + 1) % MAX_MUSIC_NOTES
        noteActive[idx] = true
        noteX[idx] = rng.nextRange(0.58f, 0.72f)
        noteY[idx] = rng.nextRange(0.32f, 0.42f)
        noteVx[idx] = rng.nextRange(-0.04f, 0.06f)
        noteVy[idx] = -rng.nextRange(0.14f, 0.24f)
        noteTimer[idx] = MUSIC_NOTE_LIFETIME_SEC
        noteDouble[idx] = notesFloated % 2 == 1
        noteHue[idx] = notesFloated % 3
        notesFloated += 1
    }

    private fun stepRain(dt: Float, pace: Float) {
        val speedScale = (0.55f + rainIntensity * 0.85f) * pace
        for (i in 0 until MAX_RAIN_STREAKS) {
            rainX[i] -= dt * 0.08f * speedScale
            rainY[i] += rainSpeed[i] * dt * speedScale
            if (rainY[i] > 0.72f || rainX[i] < 0.06f) {
                rainX[i] = rng.nextRange(0.08f, 0.44f)
                rainY[i] = rng.nextRange(0.12f, 0.22f)
            }
        }
    }

    private fun stepMusicNotes(dt: Float) {
        for (i in 0 until MAX_MUSIC_NOTES) {
            if (!noteActive[i]) continue
            noteTimer[i] = (noteTimer[i] - dt).coerceAtLeast(0f)
            if (noteTimer[i] <= 0f) {
                noteActive[i] = false
                continue
            }
            noteX[i] = (noteX[i] + noteVx[i] * dt).coerceIn(0.45f, 0.94f)
            noteY[i] = (noteY[i] + noteVy[i] * dt).coerceIn(0.06f, 0.85f)
        }
    }

    private fun buildRainPoses(): List<RainStreakPose> {
        val activeCount = (rainIntensity * MAX_RAIN_STREAKS).toInt().coerceIn(4, MAX_RAIN_STREAKS)
        return List(activeCount) { i ->
            RainStreakPose(rainX[i], rainY[i], rainLen[i])
        }
    }

    private fun buildNotePoses(): List<MusicNotePose> = buildList(MAX_MUSIC_NOTES) {
        for (i in 0 until MAX_MUSIC_NOTES) {
            if (!noteActive[i]) continue
            val p = (1f - noteTimer[i] / MUSIC_NOTE_LIFETIME_SEC).coerceIn(0f, 1f)
            add(MusicNotePose(noteX[i], noteY[i], p, noteDouble[i], noteHue[i]))
        }
    }
}
