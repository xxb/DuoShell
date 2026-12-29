/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoshell.app.settings.TheaterMatchup
import kotlin.math.abs

internal enum class ArenaBackdropTheme {
    NEON_ROOFTOP,
    BAMBOO_STORM,
    CLOUD_PALACE,
    MAGMA_FORGE;

    fun next(): ArenaBackdropTheme = entries[(ordinal + 1) % entries.size]
}

internal enum class SignatureSpecialKind {
    NONE,
    GREEN_DRAGON_WAVE,
    GOLDEN_MACE_THUNDER,
    PHANTOM_CLONE_RUSH,
    ORBITAL_HEAT_SWEEP
}

internal enum class RareEasterEggKind {
    NONE,
    PEACH_DROP,
    ORBITAL_SATELLITE,
    RED_HARE_STREAK
}

internal data class ArenaStageState(
    val postureBalance: Float = 0f,
    val roundNumber: Int = 1,
    val backdrop: ArenaBackdropTheme = ArenaBackdropTheme.NEON_ROOFTOP,
    val koFlashProgress: Float = 0f,
    val koWinnerSide: Int = 0,
    val signatureSpecial: SignatureSpecialKind = SignatureSpecialKind.NONE,
    val signatureProgress: Float = 0f,
    val easterEgg: RareEasterEggKind = RareEasterEggKind.NONE,
    val easterEggProgress: Float = 0f,
    val aiWaitCharge: Float = 0f,
    val parryFlashProgress: Float = 0f,
    val terminalTone: TerminalToneHint = TerminalToneHint.NEUTRAL,
    val toneHoldProgress: Float = 0f,
    val lastStrikeSide: TheaterDeckSide? = null
)

private const val DEFAULT_EVOLUTION_SEED = 0x6B4591D37E2A5C0BL
private const val KO_FLASH_DURATION_SEC = 0.55f
private const val KO_SLOW_MO_SCALE = 0.22f
private const val SIGNATURE_DURATION_SEC = 0.85f
private const val SIGNATURE_COOLDOWN_SEC = 2.40f
private const val EASTER_EGG_DURATION_SEC = 2.20f
private const val EASTER_EGG_CHECK_INTERVAL_SEC = 2.50f
private const val EASTER_EGG_PROBABILITY = 0.025f
private const val PARRY_FLASH_DURATION_SEC = 0.40f
private const val TONE_HOLD_DURATION_SEC = 1.40f
private const val HIT_POSTURE_RATE_PER_SEC = 1.35f
private const val CLIMAX_POSTURE_MULTIPLIER = 1.35f

internal fun resolveEffectiveSimDelta(rawDt: Float, stage: ArenaStageState): Float {
    if (!rawDt.isFinite() || rawDt <= 0f) return 0f
    return if (stage.koFlashProgress > 0f) rawDt * KO_SLOW_MO_SCALE else rawDt
}

/**
 * Stateful evolution layer over [EmergentBoutSimulator] managing posture tug-of-war K.O.s,
 * rotating arena backdrops, matchup signature specials, rare easter eggs, and key/ANSI surges.
 */
internal class BattleStageEvolution(seed: Long = DEFAULT_EVOLUTION_SEED) {
    private val rng = SplitMix64Rng(seed)

    private var activeMatchup: TheaterMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG
    private var postureBalance: Float = 0f
    private var roundNumber: Int = 1
    private var backdrop: ArenaBackdropTheme = ArenaBackdropTheme.NEON_ROOFTOP
    private var koTimerSec: Float = 0f
    private var koWinnerSide: Int = 0
    private var signatureSpecial: SignatureSpecialKind = SignatureSpecialKind.NONE
    private var signatureTimerSec: Float = 0f
    private var signatureCooldownSec: Float = 0f
    private var easterEgg: RareEasterEggKind = RareEasterEggKind.NONE
    private var easterEggTimerSec: Float = 0f
    private var easterEggSampleTimerSec: Float = 0f
    private var aiWaitCharge: Float = 0f
    private var parryTimerSec: Float = 0f
    private var terminalTone: TerminalToneHint = TerminalToneHint.NEUTRAL
    private var toneTimerSec: Float = 0f
    private var lastStrikeSide: TheaterDeckSide? = null

    fun setMatchup(matchup: TheaterMatchup) {
        activeMatchup = matchup
        if (!isSpecialValidForMatchup(signatureSpecial, matchup)) {
            signatureSpecial = SignatureSpecialKind.NONE
            signatureTimerSec = 0f
        }
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        lastStrikeSide = impulse.side
        when (impulse.kind) {
            TheaterKeyImpulseKind.TAP_STRIKE -> {
                val delta = if (impulse.side == TheaterDeckSide.LEFT) 0.045f else -0.045f
                postureBalance = (postureBalance + delta).coerceIn(-1f, 1f)
            }
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                val pushSign = if (postureBalance >= 0f) 1f else -1f
                postureBalance = (postureBalance + pushSign * 0.18f).coerceIn(-1f, 1f)
                aiWaitCharge = (aiWaitCharge + 0.55f).coerceAtMost(1f)
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                parryTimerSec = PARRY_FLASH_DURATION_SEC
                postureBalance *= 0.35f
            }
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                aiWaitCharge = (aiWaitCharge + 0.20f).coerceAtMost(1f)
            }
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        if (tone == TerminalToneHint.NEUTRAL) return
        terminalTone = tone
        toneTimerSec = TONE_HOLD_DURATION_SEC
        val delta = if (tone == TerminalToneHint.ERROR_SURGE) -0.08f else 0.08f
        postureBalance = (postureBalance + delta).coerceIn(-1f, 1f)
    }

    fun currentStageState(): ArenaStageState = ArenaStageState(
        postureBalance = postureBalance,
        roundNumber = roundNumber,
        backdrop = backdrop,
        koFlashProgress = (koTimerSec / KO_FLASH_DURATION_SEC).coerceIn(0f, 1f),
        koWinnerSide = koWinnerSide,
        signatureSpecial = signatureSpecial,
        signatureProgress = (signatureTimerSec / SIGNATURE_DURATION_SEC).coerceIn(0f, 1f),
        easterEgg = easterEgg,
        easterEggProgress = (easterEggTimerSec / EASTER_EGG_DURATION_SEC).coerceIn(0f, 1f),
        aiWaitCharge = aiWaitCharge,
        parryFlashProgress = (parryTimerSec / PARRY_FLASH_DURATION_SEC).coerceIn(0f, 1f),
        terminalTone = terminalTone,
        toneHoldProgress = (toneTimerSec / TONE_HOLD_DURATION_SEC).coerceIn(0f, 1f),
        lastStrikeSide = lastStrikeSide
    )

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, bout: EmergentBoutSnapshot): ArenaStageState {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentStageState()
        val dt = deltaSec.coerceIn(0f, 1.0f)

        advanceShortTimers(dt, snapshot.intensity)
        if (advanceKoWindow(dt)) {
            return currentStageState()
        }
        evaluatePostureAndKo(dt, snapshot.intensity, bout)
        evaluateSignatureSpecial(dt, snapshot.intensity, bout)
        evaluateEasterEgg(dt)
        return currentStageState()
    }

    private fun advanceShortTimers(dt: Float, intensity: BattleIntensity) {
        parryTimerSec = (parryTimerSec - dt).coerceAtLeast(0f)
        if (toneTimerSec > 0f) {
            toneTimerSec = (toneTimerSec - dt).coerceAtLeast(0f)
            if (toneTimerSec == 0f) {
                terminalTone = TerminalToneHint.NEUTRAL
            }
        }
        val waitDecayRate = if (intensity == BattleIntensity.STANDOFF) 0.08f else 0.75f
        aiWaitCharge = (aiWaitCharge - dt * waitDecayRate).coerceAtLeast(0f)
    }

    private fun advanceKoWindow(dt: Float): Boolean {
        if (koTimerSec <= 0f) return false
        koTimerSec = (koTimerSec - dt).coerceAtLeast(0f)
        if (koTimerSec == 0f) {
            roundNumber += 1
            backdrop = backdrop.next()
            postureBalance = 0f
            koWinnerSide = 0
        }
        return true
    }

    private fun evaluatePostureAndKo(dt: Float, intensity: BattleIntensity, bout: EmergentBoutSnapshot) {
        if (abs(postureBalance) >= 1f) {
            koTimerSec = KO_FLASH_DURATION_SEC
            koWinnerSide = if (postureBalance > 0f) 1 else -1
            return
        }
        val heroBHurt = isHitAction(bout.heroB.action)
        val heroAHurt = isHitAction(bout.heroA.action)
        val scale = if (intensity == BattleIntensity.CLIMAX || intensity == BattleIntensity.FINISHER) {
            CLIMAX_POSTURE_MULTIPLIER
        } else {
            1f
        }
        val swing = when {
            heroBHurt && !heroAHurt -> HIT_POSTURE_RATE_PER_SEC * scale * dt
            heroAHurt && !heroBHurt -> -HIT_POSTURE_RATE_PER_SEC * scale * dt
            else -> -postureBalance * 0.04f * dt
        }
        postureBalance = (postureBalance + swing).coerceIn(-1f, 1f)
        if (abs(postureBalance) >= 1f) {
            koTimerSec = KO_FLASH_DURATION_SEC
            koWinnerSide = if (postureBalance > 0f) 1 else -1
        }
    }

    private fun evaluateSignatureSpecial(dt: Float, intensity: BattleIntensity, bout: EmergentBoutSnapshot) {
        if (signatureTimerSec > 0f) {
            signatureTimerSec = (signatureTimerSec - dt).coerceAtLeast(0f)
            if (signatureTimerSec == 0f) {
                signatureSpecial = SignatureSpecialKind.NONE
            }
            return
        }
        signatureCooldownSec = (signatureCooldownSec - dt).coerceAtLeast(0f)
        if (signatureCooldownSec > 0f || koTimerSec > 0f) return

        val superActive = isSuperAction(bout.heroA.action) || isSuperAction(bout.heroB.action)
        val waitBurst = aiWaitCharge >= 0.45f && intensity == BattleIntensity.SKIRMISH
        val highIntensity = intensity == BattleIntensity.CLIMAX || intensity == BattleIntensity.FINISHER
        if (!superActive && !waitBurst && !highIntensity) return

        signatureSpecial = pickSignatureForMatchup(activeMatchup)
        if (signatureSpecial != SignatureSpecialKind.NONE) {
            signatureTimerSec = SIGNATURE_DURATION_SEC
            signatureCooldownSec = SIGNATURE_COOLDOWN_SEC
            aiWaitCharge = (aiWaitCharge - 0.45f).coerceAtLeast(0f)
        }
    }

    private fun evaluateEasterEgg(dt: Float) {
        if (easterEggTimerSec > 0f) {
            easterEggTimerSec = (easterEggTimerSec - dt).coerceAtLeast(0f)
            if (easterEggTimerSec == 0f) {
                easterEgg = RareEasterEggKind.NONE
            }
            return
        }
        easterEggSampleTimerSec += dt
        while (easterEggSampleTimerSec >= EASTER_EGG_CHECK_INTERVAL_SEC) {
            easterEggSampleTimerSec -= EASTER_EGG_CHECK_INTERVAL_SEC
            if (rng.chance(EASTER_EGG_PROBABILITY)) {
                val roll = rng.nextFloat()
                easterEgg = when {
                    roll < 0.34f -> RareEasterEggKind.PEACH_DROP
                    roll < 0.67f -> RareEasterEggKind.ORBITAL_SATELLITE
                    else -> RareEasterEggKind.RED_HARE_STREAK
                }
                easterEggTimerSec = EASTER_EGG_DURATION_SEC
                break
            }
        }
    }

    private fun pickSignatureForMatchup(matchup: TheaterMatchup): SignatureSpecialKind {
        val preferHeroA = postureBalance >= 0f
        return when (matchup) {
            TheaterMatchup.GUAN_YU_VS_QIN_QIONG ->
                if (preferHeroA) SignatureSpecialKind.GREEN_DRAGON_WAVE else SignatureSpecialKind.GOLDEN_MACE_THUNDER
            TheaterMatchup.WUKONG_VS_SUPERMAN ->
                if (preferHeroA) SignatureSpecialKind.PHANTOM_CLONE_RUSH else SignatureSpecialKind.ORBITAL_HEAT_SWEEP
            else -> SignatureSpecialKind.NONE
        }
    }

    private fun isSpecialValidForMatchup(special: SignatureSpecialKind, matchup: TheaterMatchup): Boolean {
        if (special == SignatureSpecialKind.NONE) return true
        return when (matchup) {
            TheaterMatchup.GUAN_YU_VS_QIN_QIONG ->
                special == SignatureSpecialKind.GREEN_DRAGON_WAVE ||
                    special == SignatureSpecialKind.GOLDEN_MACE_THUNDER
            TheaterMatchup.WUKONG_VS_SUPERMAN ->
                special == SignatureSpecialKind.PHANTOM_CLONE_RUSH ||
                    special == SignatureSpecialKind.ORBITAL_HEAT_SWEEP
            else -> false
        }
    }

    private fun isHitAction(action: EmergentActionKind): Boolean =
        action == EmergentActionKind.HIT_STAGGER || action == EmergentActionKind.HIT_LAUNCHED

    private fun isSuperAction(action: EmergentActionKind): Boolean =
        action == EmergentActionKind.SUPER_BLITZ || action == EmergentActionKind.SUPER_BEAM_CLASH
}
