/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal const val MAX_MAGIC_SPARKLES = 18
internal const val OUTER_RUNE_COUNT = 8
internal const val MAX_SAKURA_BLOSSOMS = 14

private const val DEFAULT_MAGIC_SEED = 0x4C1A8E397502D6F1L
private const val RELEASE_BLOOM_DURATION_SEC = 1.45f
private const val CARD_BLOOM_DURATION_SEC = 2.10f
private const val PRISM_SHIELD_DURATION_SEC = 1.40f
private const val MAGIC_SPARKLE_LIFETIME_SEC = 1.05f
private const val SAKURA_LIFETIME_SEC = 2.20f

internal enum class MagicalStarMood {
    ASTRAL_IDLE,
    RUNE_CHANTING,
    RELEASE_BLOOM,
    CARD_BLESSED,
    SHIELD_WARD
}

internal data class MagicSparklePose(
    val x: Float,
    val y: Float,
    val progress: Float,
    val isHeart: Boolean,
    val hueIndex: Int
)

internal data class MagicSakuraPose(
    val x: Float,
    val y: Float,
    val rotationDeg: Float,
    val alpha: Float
)

internal data class MagicalStarSnapshot(
    val outerRingRad: Float = 0f,
    val innerStarRad: Float = 0f,
    val chargedRunes: Int = 0,
    val litRuneMask: Int = 0,
    val mood: MagicalStarMood = MagicalStarMood.ASTRAL_IDLE,
    val releasePulseProgress: Float = 0f,
    val cardBloomProgress: Float = 0f,
    val prismShieldProgress: Float = 0f,
    val familiarHoverPhase: Float = 0f,
    val familiarWingPhase: Float = 0f,
    val familiarBlinkClosed: Boolean = false,
    val sparkles: List<MagicSparklePose> = emptyList(),
    val blossoms: List<MagicSakuraPose> = emptyList(),
    val releasesCount: Int = 0,
    val runesChargedTotal: Int = 0
)

/**
 * Stateful pure-Kotlin simulation for the Magical Star Circle & Sakuran Familiar cartridge.
 */
internal class MagicalStarSimulator(seed: Long = DEFAULT_MAGIC_SEED) {
    private val rng = SplitMix64Rng(seed)

    private val sparkleActive = BooleanArray(MAX_MAGIC_SPARKLES)
    private val sparkleX = FloatArray(MAX_MAGIC_SPARKLES)
    private val sparkleY = FloatArray(MAX_MAGIC_SPARKLES)
    private val sparkleVx = FloatArray(MAX_MAGIC_SPARKLES)
    private val sparkleVy = FloatArray(MAX_MAGIC_SPARKLES)
    private val sparkleTimer = FloatArray(MAX_MAGIC_SPARKLES)
    private val sparkleHeart = BooleanArray(MAX_MAGIC_SPARKLES)
    private val sparkleHue = IntArray(MAX_MAGIC_SPARKLES)
    private var sparkleCursor = 0

    private val blossomActive = BooleanArray(MAX_SAKURA_BLOSSOMS)
    private val blossomX = FloatArray(MAX_SAKURA_BLOSSOMS)
    private val blossomY = FloatArray(MAX_SAKURA_BLOSSOMS)
    private val blossomVx = FloatArray(MAX_SAKURA_BLOSSOMS)
    private val blossomVy = FloatArray(MAX_SAKURA_BLOSSOMS)
    private val blossomRot = FloatArray(MAX_SAKURA_BLOSSOMS)
    private val blossomTimer = FloatArray(MAX_SAKURA_BLOSSOMS)
    private var blossomCursor = 0

    private var outerRingRad: Float = 0f
    private var innerStarRad: Float = 0f
    private var chargedRunes: Int = 0
    private var litRuneMask: Int = 0
    private var nextRuneSlot: Int = 0
    private var mood: MagicalStarMood = MagicalStarMood.ASTRAL_IDLE
    private var releaseTimerSec: Float = 0f
    private var cardBloomTimerSec: Float = 0f
    private var prismShieldTimerSec: Float = 0f
    private var hoverPhase: Float = 0f
    private var wingPhase: Float = 0f
    private var blinkCycleSec: Float = rng.nextRange(0f, 1.8f)
    private var releasesCount: Int = 0
    private var runesChargedTotal: Int = 0
    private var nextUpdateLeft: Boolean = true

    fun currentSnapshot(): MagicalStarSnapshot = MagicalStarSnapshot(
        outerRingRad = outerRingRad,
        innerStarRad = innerStarRad,
        chargedRunes = chargedRunes,
        litRuneMask = litRuneMask,
        mood = mood,
        releasePulseProgress = (releaseTimerSec / RELEASE_BLOOM_DURATION_SEC).coerceIn(0f, 1f),
        cardBloomProgress = (cardBloomTimerSec / CARD_BLOOM_DURATION_SEC).coerceIn(0f, 1f),
        prismShieldProgress = (prismShieldTimerSec / PRISM_SHIELD_DURATION_SEC).coerceIn(0f, 1f),
        familiarHoverPhase = hoverPhase,
        familiarWingPhase = wingPhase,
        familiarBlinkClosed = blinkCycleSec > 3.55f && prismShieldTimerSec <= 0f,
        sparkles = buildSparklePoses(),
        blossoms = buildBlossomPoses(),
        releasesCount = releasesCount,
        runesChargedTotal = runesChargedTotal
    )

    fun recordTerminalUpdate() {
        val side = if (nextUpdateLeft) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT
        nextUpdateLeft = !nextUpdateLeft
        outerRingRad = (outerRingRad + 0.08f) % (PI * 2.0).toFloat()
        if (rng.chance(0.45f)) {
            spawnSideSparkle(side, isHeart = false)
        }
        mood = resolvePreservedMood(MagicalStarMood.RUNE_CHANTING)
    }

    fun triggerTapBoost() {
        prismShieldTimerSec = 0f
        triggerAstralRelease()
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                prismShieldTimerSec = 0f
                triggerAstralRelease()
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                activatePrismShield()
            }
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                chargeNextRune(impulse.side)
                mood = resolvePreservedMood(MagicalStarMood.RUNE_CHANTING)
            }
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.SUCCESS_SURGE -> {
                prismShieldTimerSec = 0f
                cardBloomTimerSec = CARD_BLOOM_DURATION_SEC
                mood = MagicalStarMood.CARD_BLESSED
                repeat(8) { spawnSakuraBlossom() }
            }
            TerminalToneHint.ERROR_SURGE -> {
                cardBloomTimerSec = 0f
                activatePrismShield()
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): MagicalStarSnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        val dt = deltaSec.coerceIn(0f, 0.25f)

        releaseTimerSec = (releaseTimerSec - dt).coerceAtLeast(0f)
        cardBloomTimerSec = (cardBloomTimerSec - dt).coerceAtLeast(0f)
        prismShieldTimerSec = (prismShieldTimerSec - dt).coerceAtLeast(0f)

        val pace = when (snapshot.intensity) {
            BattleIntensity.STANDOFF -> 0.85f
            BattleIntensity.SKIRMISH -> 1.45f
            BattleIntensity.CLIMAX -> 2.35f
            BattleIntensity.FINISHER -> 1.20f
        }
        val twoPi = (PI * 2.0).toFloat()
        outerRingRad = (outerRingRad + dt * 0.42f * pace) % twoPi
        innerStarRad = (innerStarRad - dt * 0.72f * pace).let { if (it < 0f) it + twoPi else it }
        hoverPhase = (hoverPhase + dt * 2.5f * pace) % twoPi
        wingPhase = (wingPhase + dt * 7.8f * pace) % twoPi
        blinkCycleSec = (blinkCycleSec + dt) % 3.75f

        stepSparkles(dt)
        stepSakuraBlossoms(dt)
        settleMoodAfterTimers(snapshot.intensity)
        return currentSnapshot()
    }

    private fun resolvePreservedMood(fallback: MagicalStarMood): MagicalStarMood = when {
        prismShieldTimerSec > 0f -> MagicalStarMood.SHIELD_WARD
        cardBloomTimerSec > 0f -> MagicalStarMood.CARD_BLESSED
        releaseTimerSec > 0f -> MagicalStarMood.RELEASE_BLOOM
        else -> fallback
    }

    private fun settleMoodAfterTimers(intensity: BattleIntensity) {
        mood = when {
            prismShieldTimerSec > 0f -> MagicalStarMood.SHIELD_WARD
            cardBloomTimerSec > 0f -> MagicalStarMood.CARD_BLESSED
            releaseTimerSec > 0f -> MagicalStarMood.RELEASE_BLOOM
            chargedRunes > 0 || intensity != BattleIntensity.STANDOFF -> MagicalStarMood.RUNE_CHANTING
            else -> MagicalStarMood.ASTRAL_IDLE
        }
    }

    private fun chargeNextRune(side: TheaterDeckSide) {
        val bit = 1 shl nextRuneSlot
        if ((litRuneMask and bit) == 0) {
            litRuneMask = litRuneMask or bit
            chargedRunes += 1
        }
        nextRuneSlot = (nextRuneSlot + 1) % OUTER_RUNE_COUNT
        runesChargedTotal += 1
        spawnSideSparkle(side, isHeart = runesChargedTotal % 3 == 0)
        if (chargedRunes >= OUTER_RUNE_COUNT) {
            triggerAstralRelease()
            litRuneMask = 0
            chargedRunes = 0
        }
    }

    private fun triggerAstralRelease() {
        releaseTimerSec = RELEASE_BLOOM_DURATION_SEC
        releasesCount += 1
        mood = resolvePreservedMood(MagicalStarMood.RELEASE_BLOOM)
        repeat(6) {
            spawnSideSparkle(if (it % 2 == 0) TheaterDeckSide.LEFT else TheaterDeckSide.RIGHT, isHeart = true)
            spawnSakuraBlossom()
        }
    }

    private fun activatePrismShield() {
        prismShieldTimerSec = PRISM_SHIELD_DURATION_SEC
        mood = MagicalStarMood.SHIELD_WARD
        repeat(4) { i ->
            val angle = (i * PI / 2.0).toFloat()
            spawnSparkleAt(0.50f + cos(angle) * 0.16f, 0.50f + sin(angle) * 0.14f, isHeart = false)
        }
    }

    private fun spawnSideSparkle(side: TheaterDeckSide, isHeart: Boolean) {
        val x = if (side == TheaterDeckSide.LEFT) rng.nextRange(0.16f, 0.42f) else rng.nextRange(0.58f, 0.84f)
        val y = rng.nextRange(0.28f, 0.72f)
        spawnSparkleAt(x, y, isHeart)
    }

    private fun spawnSparkleAt(x: Float, y: Float, isHeart: Boolean) {
        val idx = sparkleCursor
        sparkleCursor = (sparkleCursor + 1) % MAX_MAGIC_SPARKLES
        sparkleActive[idx] = true
        sparkleX[idx] = x
        sparkleY[idx] = y
        sparkleVx[idx] = rng.nextRange(-0.08f, 0.08f)
        sparkleVy[idx] = -rng.nextRange(0.14f, 0.30f)
        sparkleTimer[idx] = MAGIC_SPARKLE_LIFETIME_SEC
        sparkleHeart[idx] = isHeart
        sparkleHue[idx] = (sparkleHue[idx] + idx + 1) % 4
    }

    private fun spawnSakuraBlossom() {
        val idx = blossomCursor
        blossomCursor = (blossomCursor + 1) % MAX_SAKURA_BLOSSOMS
        blossomActive[idx] = true
        blossomX[idx] = rng.nextRange(0.10f, 0.90f)
        blossomY[idx] = rng.nextRange(0.08f, 0.34f)
        blossomVx[idx] = rng.nextRange(0.04f, 0.14f)
        blossomVy[idx] = rng.nextRange(0.16f, 0.30f)
        blossomRot[idx] = rng.nextRange(0f, 360f)
        blossomTimer[idx] = SAKURA_LIFETIME_SEC
    }

    private fun stepSparkles(dt: Float) {
        for (i in 0 until MAX_MAGIC_SPARKLES) {
            if (!sparkleActive[i]) continue
            sparkleTimer[i] = (sparkleTimer[i] - dt).coerceAtLeast(0f)
            if (sparkleTimer[i] <= 0f) {
                sparkleActive[i] = false
                continue
            }
            sparkleX[i] = (sparkleX[i] + sparkleVx[i] * dt).coerceIn(0.04f, 0.96f)
            sparkleY[i] = (sparkleY[i] + sparkleVy[i] * dt).coerceIn(0.04f, 0.96f)
        }
    }

    private fun stepSakuraBlossoms(dt: Float) {
        for (i in 0 until MAX_SAKURA_BLOSSOMS) {
            if (!blossomActive[i]) continue
            blossomTimer[i] = (blossomTimer[i] - dt).coerceAtLeast(0f)
            if (blossomTimer[i] <= 0f) {
                blossomActive[i] = false
                continue
            }
            blossomX[i] = (blossomX[i] + blossomVx[i] * dt).coerceIn(0.02f, 0.98f)
            blossomY[i] = (blossomY[i] + blossomVy[i] * dt).coerceIn(0.02f, 0.98f)
            blossomRot[i] = (blossomRot[i] + dt * 90f) % 360f
        }
    }

    private fun buildSparklePoses(): List<MagicSparklePose> = buildList(MAX_MAGIC_SPARKLES) {
        for (i in 0 until MAX_MAGIC_SPARKLES) {
            if (!sparkleActive[i]) continue
            val p = (1f - sparkleTimer[i] / MAGIC_SPARKLE_LIFETIME_SEC).coerceIn(0f, 1f)
            add(MagicSparklePose(sparkleX[i], sparkleY[i], p, sparkleHeart[i], sparkleHue[i]))
        }
    }

    private fun buildBlossomPoses(): List<MagicSakuraPose> = buildList(MAX_SAKURA_BLOSSOMS) {
        for (i in 0 until MAX_SAKURA_BLOSSOMS) {
            if (!blossomActive[i]) continue
            val alpha = (blossomTimer[i] / SAKURA_LIFETIME_SEC).coerceIn(0f, 1f)
            add(MagicSakuraPose(blossomX[i], blossomY[i], blossomRot[i], alpha))
        }
    }
}
