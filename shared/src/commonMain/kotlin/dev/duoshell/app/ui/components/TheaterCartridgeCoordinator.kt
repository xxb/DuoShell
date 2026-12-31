/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.duoshell.app.settings.TheaterMatchup

internal data class TheaterCartridgeState(
    val dungeon: DungeonRogueSnapshot = DungeonRogueSnapshot(),
    val pachinko: PachinkoReactorSnapshot = PachinkoReactorSnapshot(),
    val orbital: OrbitalDefenseSnapshot = OrbitalDefenseSnapshot(),
    val cyberCat: CyberCatSnapshot = CyberCatSnapshot(),
    val ghibliMeadow: GhibliMeadowSnapshot = GhibliMeadowSnapshot(),
    val calciferHearth: CalciferHearthSnapshot = CalciferHearthSnapshot(),
    val magicalStar: MagicalStarSnapshot = MagicalStarSnapshot(),
    val lofiStudy: LofiStudySnapshot = LofiStudySnapshot(),
    val skySakura: SkySakuraSnapshot = SkySakuraSnapshot(),
    val sketchPhysics: SketchPhysicsSnapshot = SketchPhysicsSnapshot(),
    val einkPoetryScroll: EinkPoetryScrollSnapshot = EinkPoetryScrollSnapshot(),
    val einkZenBamboo: EinkZenBambooSnapshot = EinkZenBambooSnapshot(),
    val einkFlipHourglass: EinkFlipHourglassSnapshot = EinkFlipHourglassSnapshot(),
    val einkBonsaiGrowth: EinkBonsaiSnapshot = EinkBonsaiSnapshot()
)

private const val DEFAULT_HUB_SEED_SALT = 0x7A2C94E18B03D56FL
private const val DEFAULT_ORBITAL_HUB_SALT = 0x3E5A8F12B649C07DL
private const val DEFAULT_CAT_HUB_SALT = 0x1D73C58A49E26F0BL
private const val DEFAULT_GHIBLI_HUB_SALT = 0x4B91C27E3508D6F3L
private const val DEFAULT_CALCIFER_HUB_SALT = 0x29E6A418F73B502DL
private const val DEFAULT_MAGIC_HUB_SALT = 0x5D184E2C9A07F31BL
private const val DEFAULT_LOFI_HUB_SALT = 0x37A9C1E46B208D55L
private const val DEFAULT_SKY_SAKURA_HUB_SALT = 0x41B9D37E206F5A83L
private const val DEFAULT_SKETCH_PHYSICS_HUB_SALT = 0x62C84E91A50B7D3FL

private interface CartridgeController {
    fun recordTerminalUpdate()
    fun triggerTapBoost()
    fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean
    fun recordTerminalTone(tone: TerminalToneHint)
    fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState): TheaterCartridgeState
    fun stepDiscrete(current: TheaterCartridgeState): TheaterCartridgeState? = null
}

private class SimCartridgeController(
    private val onTerminalUpdate: () -> Unit,
    private val onTapBoost: () -> Unit,
    private val onKeyImpulse: (TheaterKeyImpulse) -> Boolean,
    private val onTerminalTone: (TerminalToneHint) -> Unit,
    private val onStep: (Float, BattleTempoSnapshot, TheaterCartridgeState) -> TheaterCartridgeState,
    private val onStepDiscrete: ((TheaterCartridgeState) -> TheaterCartridgeState)? = null
) : CartridgeController {
    override fun recordTerminalUpdate() = onTerminalUpdate()
    override fun triggerTapBoost() = onTapBoost()
    override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean = onKeyImpulse(impulse)
    override fun recordTerminalTone(tone: TerminalToneHint) = onTerminalTone(tone)
    override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
        onStep(deltaSec, snapshot, current)
    override fun stepDiscrete(current: TheaterCartridgeState): TheaterCartridgeState? = onStepDiscrete?.invoke(current)
}

private fun isHeavyOrParry(impulse: TheaterKeyImpulse): Boolean = impulse.kind == TheaterKeyImpulseKind.HEAVY_ENTER ||
    impulse.kind == TheaterKeyImpulseKind.INTERRUPT_PARRY

/**
 * Coordinates non-fighter Cyber Theater cartridges so strictly the active matchup runs
 * per granted frame while inactive cartridges consume zero CPU cycles.
 */
internal class TheaterCartridgeHub(seed: Long = 0x7A2C94E18B03D56FL) {
    private val dungeonSimulator = DungeonRogueSimulator(seed)
    private val pachinkoSimulator = PachinkoReactorSimulator(seed xor DEFAULT_HUB_SEED_SALT)
    private val orbitalSimulator = OrbitalDefenseSimulator(seed xor DEFAULT_ORBITAL_HUB_SALT)
    private val cyberCatSimulator = CyberCatSimulator(seed xor DEFAULT_CAT_HUB_SALT)
    private val ghibliMeadowSimulator = GhibliMeadowSimulator(seed xor DEFAULT_GHIBLI_HUB_SALT)
    private val calciferHearthSimulator = CalciferHearthSimulator(seed xor DEFAULT_CALCIFER_HUB_SALT)
    private val magicalStarSimulator = MagicalStarSimulator(seed xor DEFAULT_MAGIC_HUB_SALT)
    private val lofiStudySimulator = LofiStudySimulator(seed xor DEFAULT_LOFI_HUB_SALT)
    private val skySakuraSimulator = SkySakuraSimulator(seed xor DEFAULT_SKY_SAKURA_HUB_SALT)
    private val sketchPhysicsSimulator = SketchPhysicsSimulator(seed xor DEFAULT_SKETCH_PHYSICS_HUB_SALT)
    private val einkPoetryScrollSimulator = EinkPoetryScrollSimulator()
    private val einkZenBambooSimulator = EinkZenBambooSimulator()
    private val einkFlipHourglassSimulator = EinkFlipHourglassSimulator()
    private val einkBonsaiGrowthSimulator = EinkBonsaiGrowthSimulator()

    private val controllers: Map<TheaterMatchup, CartridgeController> = mapOf(
        TheaterMatchup.CYBER_DUNGEON_ROGUE to SimCartridgeController(
            onTerminalUpdate = dungeonSimulator::recordTerminalUpdate,
            onTapBoost = dungeonSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                dungeonSimulator.recordKeyImpulse(imp)
                isHeavyOrParry(imp)
            },
            onTerminalTone = dungeonSimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(dungeon = dungeonSimulator.step(dt, snap)) }
        ),
        TheaterMatchup.NEON_PACHINKO_REACTOR to SimCartridgeController(
            onTerminalUpdate = pachinkoSimulator::recordTerminalUpdate,
            onTapBoost = pachinkoSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                pachinkoSimulator.recordKeyImpulse(imp)
                isHeavyOrParry(imp)
            },
            onTerminalTone = pachinkoSimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(pachinko = pachinkoSimulator.step(dt, snap)) }
        ),
        TheaterMatchup.ORBITAL_MISSILE_DEFENSE to SimCartridgeController(
            onTerminalUpdate = orbitalSimulator::recordTerminalUpdate,
            onTapBoost = orbitalSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                orbitalSimulator.recordKeyImpulse(imp)
                isHeavyOrParry(imp)
            },
            onTerminalTone = orbitalSimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(orbital = orbitalSimulator.step(dt, snap)) }
        ),
        TheaterMatchup.CYBER_BONGO_CAT to SimCartridgeController(
            onTerminalUpdate = cyberCatSimulator::recordTerminalUpdate,
            onTapBoost = cyberCatSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                cyberCatSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = cyberCatSimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(cyberCat = cyberCatSimulator.step(dt, snap)) }
        ),
        TheaterMatchup.GHIBLI_MEADOW_TRAIN to SimCartridgeController(
            onTerminalUpdate = ghibliMeadowSimulator::recordTerminalUpdate,
            onTapBoost = ghibliMeadowSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                ghibliMeadowSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = ghibliMeadowSimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(ghibliMeadow = ghibliMeadowSimulator.step(dt, snap)) }
        ),
        TheaterMatchup.CALCIFER_COZY_HEARTH to SimCartridgeController(
            onTerminalUpdate = calciferHearthSimulator::recordTerminalUpdate,
            onTapBoost = calciferHearthSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                calciferHearthSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = calciferHearthSimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(calciferHearth = calciferHearthSimulator.step(dt, snap)) }
        ),
        TheaterMatchup.MAGICAL_STAR_CIRCLE to SimCartridgeController(
            onTerminalUpdate = magicalStarSimulator::recordTerminalUpdate,
            onTapBoost = magicalStarSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                magicalStarSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = magicalStarSimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(magicalStar = magicalStarSimulator.step(dt, snap)) }
        ),
        TheaterMatchup.LOFI_RAINY_STUDY to SimCartridgeController(
            onTerminalUpdate = lofiStudySimulator::recordTerminalUpdate,
            onTapBoost = lofiStudySimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                lofiStudySimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = lofiStudySimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(lofiStudy = lofiStudySimulator.step(dt, snap)) }
        ),
        TheaterMatchup.SKY_SAKURA_ISLAND to SimCartridgeController(
            onTerminalUpdate = skySakuraSimulator::recordTerminalUpdate,
            onTapBoost = skySakuraSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                skySakuraSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = skySakuraSimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(skySakura = skySakuraSimulator.step(dt, snap)) }
        ),
        TheaterMatchup.SKETCH_PHYSICS_SANDBOX to SimCartridgeController(
            onTerminalUpdate = sketchPhysicsSimulator::recordTerminalUpdate,
            onTapBoost = sketchPhysicsSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                sketchPhysicsSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = sketchPhysicsSimulator::recordTerminalTone,
            onStep = { dt, snap, cur -> cur.copy(sketchPhysics = sketchPhysicsSimulator.step(dt, snap)) },
            onStepDiscrete = { cur -> cur.copy(sketchPhysics = sketchPhysicsSimulator.runDiscreteImpulseStep()) }
        ),
        TheaterMatchup.EINK_POETRY_SCROLL to SimCartridgeController(
            onTerminalUpdate = einkPoetryScrollSimulator::recordTerminalUpdate,
            onTapBoost = einkPoetryScrollSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                einkPoetryScrollSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = einkPoetryScrollSimulator::recordTerminalTone,
            onStep = { _, _, cur -> cur.copy(einkPoetryScroll = einkPoetryScrollSimulator.step()) }
        ),
        TheaterMatchup.EINK_ZEN_BAMBOO to SimCartridgeController(
            onTerminalUpdate = einkZenBambooSimulator::recordTerminalUpdate,
            onTapBoost = einkZenBambooSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                einkZenBambooSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = einkZenBambooSimulator::recordTerminalTone,
            onStep = { _, _, cur -> cur.copy(einkZenBamboo = einkZenBambooSimulator.step()) }
        ),
        TheaterMatchup.EINK_FLIP_HOURGLASS to SimCartridgeController(
            onTerminalUpdate = einkFlipHourglassSimulator::recordTerminalUpdate,
            onTapBoost = einkFlipHourglassSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                einkFlipHourglassSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = einkFlipHourglassSimulator::recordTerminalTone,
            onStep = { _, _, cur -> cur.copy(einkFlipHourglass = einkFlipHourglassSimulator.step()) }
        ),
        TheaterMatchup.EINK_BONSAI_GROWTH to SimCartridgeController(
            onTerminalUpdate = einkBonsaiGrowthSimulator::recordTerminalUpdate,
            onTapBoost = einkBonsaiGrowthSimulator::triggerTapBoost,
            onKeyImpulse = { imp ->
                einkBonsaiGrowthSimulator.recordKeyImpulse(imp)
                true
            },
            onTerminalTone = einkBonsaiGrowthSimulator::recordTerminalTone,
            onStep = { _, _, cur -> cur.copy(einkBonsaiGrowth = einkBonsaiGrowthSimulator.step()) }
        )
    )

    fun initialState(): TheaterCartridgeState = TheaterCartridgeState(
        dungeon = dungeonSimulator.currentSnapshot(),
        pachinko = pachinkoSimulator.currentSnapshot(),
        orbital = orbitalSimulator.currentSnapshot(),
        cyberCat = cyberCatSimulator.currentSnapshot(),
        ghibliMeadow = ghibliMeadowSimulator.currentSnapshot(),
        calciferHearth = calciferHearthSimulator.currentSnapshot(),
        magicalStar = magicalStarSimulator.currentSnapshot(),
        lofiStudy = lofiStudySimulator.currentSnapshot(),
        skySakura = skySakuraSimulator.currentSnapshot(),
        sketchPhysics = sketchPhysicsSimulator.currentSnapshot(),
        einkPoetryScroll = einkPoetryScrollSimulator.currentSnapshot(),
        einkZenBamboo = einkZenBambooSimulator.currentSnapshot(),
        einkFlipHourglass = einkFlipHourglassSimulator.currentSnapshot(),
        einkBonsaiGrowth = einkBonsaiGrowthSimulator.currentSnapshot()
    )

    fun syncEinkWallClock(hour: Int, minute: Int): Boolean = einkFlipHourglassSimulator.syncWallClock(hour, minute)

    fun updateSketchPhysicsScene(sceneJson: String) {
        sketchPhysicsSimulator.loadSceneJson(sceneJson)
    }

    fun currentSketchPhysicsSnapshot(): SketchPhysicsSnapshot = sketchPhysicsSimulator.currentSnapshot()

    fun updateOrbitalTelemetry(feed: OrbitalTelemetryFeed) {
        orbitalSimulator.updateTelemetryFeed(feed)
        skySakuraSimulator.updateTelemetryFeed(feed)
    }

    fun recordTerminalUpdate(matchup: TheaterMatchup) {
        controllers[matchup]?.recordTerminalUpdate()
    }

    fun triggerTapBoost(matchup: TheaterMatchup) {
        controllers[matchup]?.triggerTapBoost()
    }

    fun recordKeyImpulse(matchup: TheaterMatchup, impulse: TheaterKeyImpulse): Boolean =
        controllers[matchup]?.recordKeyImpulse(impulse) ?: false

    fun recordTerminalTone(matchup: TheaterMatchup, tone: TerminalToneHint) {
        controllers[matchup]?.recordTerminalTone(tone)
    }

    fun stepActive(
        matchup: TheaterMatchup,
        deltaSec: Float,
        snapshot: BattleTempoSnapshot,
        current: TheaterCartridgeState,
        isDiscreteEink: Boolean = false
    ): TheaterCartridgeState {
        val controller = controllers[matchup]
        return when {
            controller == null -> current
            isDiscreteEink -> controller.stepDiscrete(current) ?: controller.step(deltaSec, snapshot, current)
            else -> controller.step(deltaSec, snapshot, current)
        }
    }
}

private typealias CartridgeDrawFn = DrawScope.(TheaterCartridgeState, BattleIntensity, Float, Path) -> Unit

private val CARTRIDGE_DRAWERS: Map<TheaterMatchup, CartridgeDrawFn> = mapOf(
    TheaterMatchup.CYBER_DUNGEON_ROGUE to { cartridge, intensity, phaseSec, scratchPath ->
        drawDungeonRogueStage(cartridge.dungeon, intensity, phaseSec, scratchPath)
    },
    TheaterMatchup.NEON_PACHINKO_REACTOR to { cartridge, intensity, phaseSec, scratchPath ->
        drawPachinkoReactorStage(cartridge.pachinko, intensity, phaseSec, scratchPath)
    },
    TheaterMatchup.ORBITAL_MISSILE_DEFENSE to { cartridge, intensity, phaseSec, scratchPath ->
        drawOrbitalDefenseStage(cartridge.orbital, intensity, phaseSec, scratchPath)
    },
    TheaterMatchup.CYBER_BONGO_CAT to { cartridge, intensity, phaseSec, scratchPath ->
        drawCyberCatStage(cartridge.cyberCat, intensity, phaseSec, scratchPath)
    },
    TheaterMatchup.GHIBLI_MEADOW_TRAIN to { cartridge, intensity, phaseSec, scratchPath ->
        drawGhibliMeadowStage(cartridge.ghibliMeadow, intensity, phaseSec, scratchPath)
    },
    TheaterMatchup.CALCIFER_COZY_HEARTH to { cartridge, intensity, phaseSec, scratchPath ->
        drawCalciferHearthStage(cartridge.calciferHearth, intensity, phaseSec, scratchPath)
    },
    TheaterMatchup.MAGICAL_STAR_CIRCLE to { cartridge, intensity, phaseSec, scratchPath ->
        drawMagicalStarStage(cartridge.magicalStar, intensity, phaseSec, scratchPath)
    },
    TheaterMatchup.LOFI_RAINY_STUDY to { cartridge, intensity, phaseSec, scratchPath ->
        drawLofiStudyStage(cartridge.lofiStudy, intensity, phaseSec, scratchPath)
    },
    TheaterMatchup.SKY_SAKURA_ISLAND to { cartridge, intensity, phaseSec, scratchPath ->
        drawSkySakuraStage(cartridge.skySakura, intensity, phaseSec, scratchPath)
    },
    TheaterMatchup.SKETCH_PHYSICS_SANDBOX to { cartridge, _, phaseSec, scratchPath ->
        drawSketchPhysicsStage(cartridge.sketchPhysics, isEinkStyle = false, phaseSec = phaseSec, scratchPath = scratchPath)
    },
    TheaterMatchup.EINK_POETRY_SCROLL to { cartridge, _, _, scratchPath ->
        drawEinkPoetryScrollStage(cartridge.einkPoetryScroll, scratchPath)
    },
    TheaterMatchup.EINK_ZEN_BAMBOO to { cartridge, _, _, scratchPath ->
        drawEinkZenBambooStage(cartridge.einkZenBamboo, scratchPath)
    },
    TheaterMatchup.EINK_FLIP_HOURGLASS to { cartridge, _, _, scratchPath ->
        drawEinkFlipHourglassStage(cartridge.einkFlipHourglass, scratchPath)
    },
    TheaterMatchup.EINK_BONSAI_GROWTH to { cartridge, _, _, scratchPath ->
        drawEinkBonsaiGrowthStage(cartridge.einkBonsaiGrowth, scratchPath)
    }
)

internal fun DrawScope.drawCartridgeArenaStage(
    matchup: TheaterMatchup,
    cartridge: TheaterCartridgeState,
    intensity: BattleIntensity,
    phaseSec: Float,
    scratchPath: Path
) {
    CARTRIDGE_DRAWERS[matchup]?.invoke(this, cartridge, intensity, phaseSec, scratchPath)
}
