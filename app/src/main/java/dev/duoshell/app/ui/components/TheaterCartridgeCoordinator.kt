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
        TheaterMatchup.CYBER_DUNGEON_ROGUE to dungeonController(),
        TheaterMatchup.NEON_PACHINKO_REACTOR to pachinkoController(),
        TheaterMatchup.ORBITAL_MISSILE_DEFENSE to orbitalController(),
        TheaterMatchup.CYBER_BONGO_CAT to cyberCatController(),
        TheaterMatchup.GHIBLI_MEADOW_TRAIN to ghibliMeadowController(),
        TheaterMatchup.CALCIFER_COZY_HEARTH to calciferHearthController(),
        TheaterMatchup.MAGICAL_STAR_CIRCLE to magicalStarController(),
        TheaterMatchup.LOFI_RAINY_STUDY to lofiStudyController(),
        TheaterMatchup.SKY_SAKURA_ISLAND to skySakuraController(),
        TheaterMatchup.SKETCH_PHYSICS_SANDBOX to sketchPhysicsController(),
        TheaterMatchup.EINK_POETRY_SCROLL to einkPoetryScrollController(),
        TheaterMatchup.EINK_ZEN_BAMBOO to einkZenBambooController(),
        TheaterMatchup.EINK_FLIP_HOURGLASS to einkFlipHourglassController(),
        TheaterMatchup.EINK_BONSAI_GROWTH to einkBonsaiGrowthController()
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
        val controller = controllers[matchup] ?: return current
        if (isDiscreteEink) {
            controller.stepDiscrete(current)?.let { return it }
        }
        return controller.step(deltaSec, snapshot, current)
    }

    private fun dungeonController() = object : CartridgeController {
        override fun recordTerminalUpdate() = dungeonSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = dungeonSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            dungeonSimulator.recordKeyImpulse(impulse)
            return isHeavyOrParry(impulse)
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = dungeonSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(dungeon = dungeonSimulator.step(deltaSec, snapshot))
    }

    private fun pachinkoController() = object : CartridgeController {
        override fun recordTerminalUpdate() = pachinkoSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = pachinkoSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            pachinkoSimulator.recordKeyImpulse(impulse)
            return isHeavyOrParry(impulse)
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = pachinkoSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(pachinko = pachinkoSimulator.step(deltaSec, snapshot))
    }

    private fun orbitalController() = object : CartridgeController {
        override fun recordTerminalUpdate() = orbitalSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = orbitalSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            orbitalSimulator.recordKeyImpulse(impulse)
            return isHeavyOrParry(impulse)
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = orbitalSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(orbital = orbitalSimulator.step(deltaSec, snapshot))
    }

    private fun cyberCatController() = object : CartridgeController {
        override fun recordTerminalUpdate() = cyberCatSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = cyberCatSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            cyberCatSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = cyberCatSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(cyberCat = cyberCatSimulator.step(deltaSec, snapshot))
    }

    private fun ghibliMeadowController() = object : CartridgeController {
        override fun recordTerminalUpdate() = ghibliMeadowSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = ghibliMeadowSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            ghibliMeadowSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = ghibliMeadowSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(ghibliMeadow = ghibliMeadowSimulator.step(deltaSec, snapshot))
    }

    private fun calciferHearthController() = object : CartridgeController {
        override fun recordTerminalUpdate() = calciferHearthSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = calciferHearthSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            calciferHearthSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = calciferHearthSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(calciferHearth = calciferHearthSimulator.step(deltaSec, snapshot))
    }

    private fun magicalStarController() = object : CartridgeController {
        override fun recordTerminalUpdate() = magicalStarSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = magicalStarSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            magicalStarSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = magicalStarSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(magicalStar = magicalStarSimulator.step(deltaSec, snapshot))
    }

    private fun lofiStudyController() = object : CartridgeController {
        override fun recordTerminalUpdate() = lofiStudySimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = lofiStudySimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            lofiStudySimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = lofiStudySimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(lofiStudy = lofiStudySimulator.step(deltaSec, snapshot))
    }

    private fun skySakuraController() = object : CartridgeController {
        override fun recordTerminalUpdate() = skySakuraSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = skySakuraSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            skySakuraSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = skySakuraSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(skySakura = skySakuraSimulator.step(deltaSec, snapshot))
    }

    private fun sketchPhysicsController() = object : CartridgeController {
        override fun recordTerminalUpdate() = sketchPhysicsSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = sketchPhysicsSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            sketchPhysicsSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = sketchPhysicsSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(sketchPhysics = sketchPhysicsSimulator.step(deltaSec, snapshot))
        override fun stepDiscrete(current: TheaterCartridgeState): TheaterCartridgeState =
            current.copy(sketchPhysics = sketchPhysicsSimulator.runDiscreteImpulseStep())
    }

    private fun einkPoetryScrollController() = object : CartridgeController {
        override fun recordTerminalUpdate() = einkPoetryScrollSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = einkPoetryScrollSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            einkPoetryScrollSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = einkPoetryScrollSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(einkPoetryScroll = einkPoetryScrollSimulator.step())
    }

    private fun einkZenBambooController() = object : CartridgeController {
        override fun recordTerminalUpdate() = einkZenBambooSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = einkZenBambooSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            einkZenBambooSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = einkZenBambooSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(einkZenBamboo = einkZenBambooSimulator.step())
    }

    private fun einkFlipHourglassController() = object : CartridgeController {
        override fun recordTerminalUpdate() = einkFlipHourglassSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = einkFlipHourglassSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            einkFlipHourglassSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = einkFlipHourglassSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(einkFlipHourglass = einkFlipHourglassSimulator.step())
    }

    private fun einkBonsaiGrowthController() = object : CartridgeController {
        override fun recordTerminalUpdate() = einkBonsaiGrowthSimulator.recordTerminalUpdate()
        override fun triggerTapBoost() = einkBonsaiGrowthSimulator.triggerTapBoost()
        override fun recordKeyImpulse(impulse: TheaterKeyImpulse): Boolean {
            einkBonsaiGrowthSimulator.recordKeyImpulse(impulse)
            return true
        }
        override fun recordTerminalTone(tone: TerminalToneHint) = einkBonsaiGrowthSimulator.recordTerminalTone(tone)
        override fun step(deltaSec: Float, snapshot: BattleTempoSnapshot, current: TheaterCartridgeState) =
            current.copy(einkBonsaiGrowth = einkBonsaiGrowthSimulator.step())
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
