/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal enum class DungeonEncounterKind {
    PATROL_STRIDE,
    BUG_SWARM,
    DAEMON_SENTINEL,
    LOOT_CACHE,
    BOSS_CORE,
    AMBUSH_ALERT
}

internal data class DungeonRogueSnapshot(
    val depthFloor: Int = 1,
    val corridorScroll: Float = 0f,
    val rogueX: Float = 0.24f,
    val rogueHopY: Float = 0f,
    val dashSlashProgress: Float = 0f,
    val shieldReflectProgress: Float = 0f,
    val encounterKind: DungeonEncounterKind = DungeonEncounterKind.PATROL_STRIDE,
    val encounterX: Float = 0.76f,
    val encounterHpRatio: Float = 1f,
    val lootSparkProgress: Float = 0f,
    val ambushFlash: Float = 0f,
    val slainCount: Int = 0
)

private const val DEFAULT_DUNGEON_SEED = 0x3D91A7C4E2085B1FL
private const val DASH_DURATION_SEC = 0.42f
private const val SHIELD_DURATION_SEC = 0.48f
private const val LOOT_DURATION_SEC = 0.90f
private const val AMBUSH_DURATION_SEC = 1.20f
private const val PATROL_DURATION_SEC = 0.65f
private const val AUTO_SWING_INTERVAL_SEC = 0.48f

/**
 * Stateful deterministic simulation for the Cyber Dungeon Rogue theater cartridge.
 * Evolves dungeon floors, hostile bug/daemon/boss encounters, and loot vaults on granted frames.
 */
internal class DungeonRogueSimulator(seed: Long = DEFAULT_DUNGEON_SEED) {
    private val rng = SplitMix64Rng(seed)

    private var depthFloor: Int = 1
    private var corridorScroll: Float = 0f
    private var rogueX: Float = 0.24f
    private var rogueHopY: Float = 0f
    private var dashTimerSec: Float = 0f
    private var shieldTimerSec: Float = 0f
    private var lootTimerSec: Float = 0f
    private var ambushTimerSec: Float = 0f
    private var statePhaseSec: Float = 0f
    private var swingTimerSec: Float = 0f
    private var encounterKind: DungeonEncounterKind = DungeonEncounterKind.PATROL_STRIDE
    private var encounterX: Float = 0.76f
    private var encounterHpRatio: Float = 1f
    private var encountersCleared: Int = 0
    private var slainCount: Int = 0

    fun currentSnapshot(): DungeonRogueSnapshot = DungeonRogueSnapshot(
        depthFloor = depthFloor,
        corridorScroll = corridorScroll,
        rogueX = rogueX,
        rogueHopY = rogueHopY,
        dashSlashProgress = (dashTimerSec / DASH_DURATION_SEC).coerceIn(0f, 1f),
        shieldReflectProgress = (shieldTimerSec / SHIELD_DURATION_SEC).coerceIn(0f, 1f),
        encounterKind = encounterKind,
        encounterX = encounterX,
        encounterHpRatio = encounterHpRatio,
        lootSparkProgress = (lootTimerSec / LOOT_DURATION_SEC).coerceIn(0f, 1f),
        ambushFlash = (ambushTimerSec / AMBUSH_DURATION_SEC).coerceIn(0f, 1f),
        slainCount = slainCount
    )

    fun recordTerminalUpdate() {
        if (isHostileEncounter(encounterKind)) {
            applyEncounterDamage(0.08f)
        } else if (encounterKind == DungeonEncounterKind.PATROL_STRIDE) {
            statePhaseSec += 0.14f
        }
    }

    fun triggerTapBoost() {
        dashTimerSec = DASH_DURATION_SEC
        if (isHostileEncounter(encounterKind)) {
            applyEncounterDamage(0.42f)
        } else {
            spawnNextHostileEncounter()
        }
    }

    fun recordKeyImpulse(impulse: TheaterKeyImpulse) {
        when (impulse.kind) {
            TheaterKeyImpulseKind.HEAVY_ENTER -> {
                dashTimerSec = DASH_DURATION_SEC
                if (isHostileEncounter(encounterKind)) {
                    applyEncounterDamage(0.55f)
                } else {
                    lootTimerSec = LOOT_DURATION_SEC
                    spawnNextHostileEncounter()
                }
            }
            TheaterKeyImpulseKind.INTERRUPT_PARRY -> {
                shieldTimerSec = SHIELD_DURATION_SEC
                ambushTimerSec = 0f
                if (encounterKind == DungeonEncounterKind.AMBUSH_ALERT) {
                    applyEncounterDamage(0.40f)
                }
            }
            TheaterKeyImpulseKind.TAP_STRIKE,
            TheaterKeyImpulseKind.LAYER_SHIFT -> {
                if (isHostileEncounter(encounterKind)) {
                    applyEncounterDamage(0.12f)
                } else {
                    statePhaseSec += 0.08f
                }
            }
        }
    }

    fun recordTerminalTone(tone: TerminalToneHint) {
        when (tone) {
            TerminalToneHint.ERROR_SURGE -> {
                encounterKind = DungeonEncounterKind.AMBUSH_ALERT
                encounterHpRatio = 1f
                encounterX = 0.78f
                ambushTimerSec = AMBUSH_DURATION_SEC
                statePhaseSec = 0f
            }
            TerminalToneHint.SUCCESS_SURGE -> {
                lootTimerSec = LOOT_DURATION_SEC
                if (encounterKind == DungeonEncounterKind.PATROL_STRIDE) {
                    encounterKind = DungeonEncounterKind.LOOT_CACHE
                    encounterHpRatio = 1f
                    statePhaseSec = 0f
                }
            }
            TerminalToneHint.NEUTRAL -> Unit
        }
    }

    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot): DungeonRogueSnapshot {
        if (!deltaSec.isFinite() || deltaSec <= 0f) return currentSnapshot()
        val dt = deltaSec.coerceIn(0f, 0.25f)

        dashTimerSec = (dashTimerSec - dt).coerceAtLeast(0f)
        shieldTimerSec = (shieldTimerSec - dt).coerceAtLeast(0f)
        lootTimerSec = (lootTimerSec - dt).coerceAtLeast(0f)
        ambushTimerSec = (ambushTimerSec - dt).coerceAtLeast(0f)

        val scrollSpeed = resolveScrollSpeed(snapshot.intensity)
        corridorScroll = (corridorScroll + scrollSpeed * dt) % 1f
        statePhaseSec += dt

        stepEncounterState(dt, snapshot.intensity)
        updateRogueMotion()
        return currentSnapshot()
    }

    private fun resolveScrollSpeed(intensity: BattleIntensity): Float = when (intensity) {
        BattleIntensity.STANDOFF -> 0.16f
        BattleIntensity.SKIRMISH -> 0.42f
        BattleIntensity.CLIMAX -> 0.78f
        BattleIntensity.FINISHER -> 0.28f
    }

    private fun stepEncounterState(dt: Float, intensity: BattleIntensity) {
        when (encounterKind) {
            DungeonEncounterKind.PATROL_STRIDE -> {
                encounterX = 0.85f
                if (statePhaseSec >= PATROL_DURATION_SEC) {
                    spawnNextHostileEncounter()
                }
            }
            DungeonEncounterKind.LOOT_CACHE -> {
                encounterX = 0.70f
                if (lootTimerSec <= 0f) {
                    encounterKind = DungeonEncounterKind.PATROL_STRIDE
                    statePhaseSec = 0f
                }
            }
            DungeonEncounterKind.BUG_SWARM,
            DungeonEncounterKind.DAEMON_SENTINEL,
            DungeonEncounterKind.BOSS_CORE,
            DungeonEncounterKind.AMBUSH_ALERT -> {
                val targetX = 0.72f + 0.04f * sin(statePhaseSec * 3.8f)
                encounterX = encounterX + (targetX - encounterX) * (dt * 6f).coerceIn(0f, 1f)
                val cadenceMul = if (intensity == BattleIntensity.CLIMAX) 1.85f else 1f
                swingTimerSec += dt * cadenceMul
                if (swingTimerSec >= AUTO_SWING_INTERVAL_SEC) {
                    swingTimerSec -= AUTO_SWING_INTERVAL_SEC
                    val baseDmg = if (intensity == BattleIntensity.STANDOFF) 0.16f else 0.28f
                    applyEncounterDamage(baseDmg)
                }
            }
        }
    }

    private fun updateRogueMotion() {
        val dashBias = (dashTimerSec / DASH_DURATION_SEC).coerceIn(0f, 1f) * 0.24f
        rogueX = (0.24f + sin(statePhaseSec * 2.6f) * 0.04f + dashBias).coerceIn(0.14f, 0.56f)
        val stridePhase = (corridorScroll * 2f * PI).toFloat()
        rogueHopY = abs(sin(stridePhase)) * 0.06f + dashBias * 0.18f
    }

    private fun spawnNextHostileEncounter() {
        statePhaseSec = 0f
        swingTimerSec = 0f
        encounterHpRatio = 1f
        encounterX = 0.82f
        val nextIndex = encountersCleared + 1
        encounterKind = when {
            nextIndex % 5 == 0 -> DungeonEncounterKind.BOSS_CORE
            rng.nextFloat() < 0.55f -> DungeonEncounterKind.BUG_SWARM
            else -> DungeonEncounterKind.DAEMON_SENTINEL
        }
    }

    private fun applyEncounterDamage(amount: Float) {
        if (!isHostileEncounter(encounterKind)) return
        encounterHpRatio = (encounterHpRatio - amount).coerceAtLeast(0f)
        if (encounterHpRatio <= 0f) {
            val wasBoss = encounterKind == DungeonEncounterKind.BOSS_CORE
            encountersCleared += 1
            slainCount += 1
            if (wasBoss) {
                depthFloor += 1
            }
            encounterKind = DungeonEncounterKind.LOOT_CACHE
            lootTimerSec = LOOT_DURATION_SEC
            statePhaseSec = 0f
        }
    }

    private fun isHostileEncounter(kind: DungeonEncounterKind): Boolean =
        kind != DungeonEncounterKind.PATROL_STRIDE && kind != DungeonEncounterKind.LOOT_CACHE
}
