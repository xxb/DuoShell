/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.feedback.BandInstrumentConfig
import dev.duoshell.app.feedback.KeySoundStyle
import dev.duoshell.app.feedback.sanitizeBandZoneInstrument
import dev.duoshell.app.platform.SettingsKeyValueStore
import dev.duoshell.app.platform.asciiLowercase
import dev.duoshell.app.platform.asciiUppercase
import dev.duoshell.app.platform.currentHostDeviceFingerprint
import dev.duoshell.app.platform.utf16CodePointCount
import dev.duoshell.app.platform.utf16OffsetByCodePoints
import dev.duoshell.terminal.DEFAULT_PROCESS_ROW_FONT_SCALE
import dev.duoshell.terminal.TerminalPaletteId
import dev.duoshell.terminal.sanitizeProcessRowFontScale
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class AppLanguage {
    FOLLOW_SYSTEM,
    ZH_CN,
    ZH_TW,
    EN
}

private val TRADITIONAL_CHINESE_REGIONS: Set<String> = setOf("TW", "HK", "MO")

/**
 * Resolves [appLanguage] against [locale] into a concrete display language
 * ([AppLanguage.ZH_CN], [AppLanguage.ZH_TW], or [AppLanguage.EN]).
 */
fun resolveEffectiveLanguageForTag(appLanguage: AppLanguage, languageTag: String): AppLanguage =
    if (appLanguage != AppLanguage.FOLLOW_SYSTEM) {
        appLanguage
    } else {
        val parts = asciiLowercase(languageTag.trim().replace('_', '-'))
            .split('-')
            .filter { it.isNotEmpty() }
        val lang = parts.firstOrNull().orEmpty()
        when {
            lang != "zh" -> AppLanguage.EN
            parts.any { it == "hant" } -> AppLanguage.ZH_TW
            parts.any { it == "hans" } -> AppLanguage.ZH_CN
            parts.drop(1).firstOrNull { it.length == 2 }?.let(::asciiUppercase) in TRADITIONAL_CHINESE_REGIONS ->
                AppLanguage.ZH_TW
            else -> AppLanguage.ZH_CN
        }
    }

@Serializable
enum class ScreenOrientationMode {
    FOLLOW_SYSTEM,
    LOCK_LANDSCAPE,
    LOCK_PORTRAIT
}

@Serializable
enum class DeckLayoutStyle {
    STREAMLINED,
    CLASSIC
}

@Serializable
enum class DockToolAction {
    HAND_MODE,
    LAYOUT_LOCK,
    SCREENSAVER,
    SSH_SYNC,
    SETTINGS
}

@Serializable
enum class DualScreenMode {
    AUTO,
    ON,
    OFF
}

@Serializable
enum class DualScreenRole {
    TERMINAL_ON_SECONDARY,
    TERMINAL_ON_PRIMARY;

    fun toggled(): DualScreenRole = when (this) {
        TERMINAL_ON_SECONDARY -> TERMINAL_ON_PRIMARY
        TERMINAL_ON_PRIMARY -> TERMINAL_ON_SECONDARY
    }
}

@Serializable
enum class DualScreenSecondaryTheme {
    AUTO,
    FOLLOW_MAIN,
    EINK_MONOCHROME
}

@Serializable
enum class DeckHandMode {
    SPLIT,
    LEFT_ONE_HANDED,
    RIGHT_ONE_HANDED;

    fun nextCycle(): DeckHandMode = when (this) {
        SPLIT -> LEFT_ONE_HANDED
        LEFT_ONE_HANDED -> RIGHT_ONE_HANDED
        RIGHT_ONE_HANDED -> SPLIT
    }
}

/**
 * Keyboard input mode across non-split scenarios.
 *
 * Defaults to [INTEGRATED_DUOIME]; 11" landscape Split thumb keyboard always stays on
 * [CLASSIC] (`engine-lite`), and modal dialogs always use the Android system IME.
 */
@Serializable
enum class KeyboardMode {
    INTEGRATED_DUOIME,
    CLASSIC,
    SYSTEM_IME;

    fun nextCycle(): KeyboardMode = when (this) {
        INTEGRATED_DUOIME -> CLASSIC
        CLASSIC -> SYSTEM_IME
        SYSTEM_IME -> INTEGRATED_DUOIME
    }
}

/**
 * Resolves the effective [KeyboardMode] for the active layout scenario.
 *
 * 11" landscape Split (`!isDualScreen && !isPortraitLayout && !isSingleScreenOverlay &&
 * handMode == DeckHandMode.SPLIT`) always resolves to [KeyboardMode.CLASSIC].
 */
fun resolveEffectiveKeyboardMode(
    requested: KeyboardMode,
    isDualScreen: Boolean,
    isPortraitLayout: Boolean,
    isSingleScreenOverlay: Boolean,
    handMode: DeckHandMode
): KeyboardMode {
    val isLandscapeSplit = !isDualScreen &&
        !isPortraitLayout &&
        !isSingleScreenOverlay &&
        handMode == DeckHandMode.SPLIT
    return if (isLandscapeSplit) KeyboardMode.CLASSIC else requested
}

@Serializable
enum class DeckVisualTheme {
    NEON_LIQUID_GLASS,
    CLASSIC_CHARCOAL,
    PAPER_PARCHMENT,
    EINK_MONOCHROME
}

@Serializable
enum class TerminalColorScheme(
    val settingsLabel: String
) {
    FOLLOW_VISUAL_THEME("跟随整套主题"),
    CYBERDECK_DARK("Cyberdeck Dark"),
    BOOK_PAPER_WARM("米黄道林纸"),
    BOOK_PAPER_IVORY("羊皮地图"),
    GRUVBOX_LIGHT("Gruvbox Light"),
    SOLARIZED_LIGHT("Solarized Light"),
    EVERFOREST_LIGHT("Everforest Light"),
    CATPPUCCIN_LATTE("Catppuccin Latte"),
    ROSE_PINE_DAWN("Rosé Pine Dawn"),
    GITHUB_LIGHT("GitHub Light"),
    EINK_MONOCHROME("墨水屏纯白高对比"),
    NORD_FROST("Nord"),
    GRUVBOX_DARK("Gruvbox Dark"),
    TOKYO_NIGHT("Tokyo Night"),
    AMBER_PHOSPHOR("Amber")
}

private val SCHEME_TO_PALETTE_ID: Map<TerminalColorScheme, TerminalPaletteId> = mapOf(
    TerminalColorScheme.CYBERDECK_DARK to TerminalPaletteId.CYBERDECK_DARK,
    TerminalColorScheme.BOOK_PAPER_WARM to TerminalPaletteId.BOOK_PAPER_WARM,
    TerminalColorScheme.BOOK_PAPER_IVORY to TerminalPaletteId.BOOK_PAPER_IVORY,
    TerminalColorScheme.GRUVBOX_LIGHT to TerminalPaletteId.GRUVBOX_LIGHT,
    TerminalColorScheme.SOLARIZED_LIGHT to TerminalPaletteId.SOLARIZED_LIGHT,
    TerminalColorScheme.EVERFOREST_LIGHT to TerminalPaletteId.EVERFOREST_LIGHT,
    TerminalColorScheme.CATPPUCCIN_LATTE to TerminalPaletteId.CATPPUCCIN_LATTE,
    TerminalColorScheme.ROSE_PINE_DAWN to TerminalPaletteId.ROSE_PINE_DAWN,
    TerminalColorScheme.GITHUB_LIGHT to TerminalPaletteId.GITHUB_LIGHT,
    TerminalColorScheme.EINK_MONOCHROME to TerminalPaletteId.EINK_MONOCHROME,
    TerminalColorScheme.NORD_FROST to TerminalPaletteId.NORD_FROST,
    TerminalColorScheme.GRUVBOX_DARK to TerminalPaletteId.GRUVBOX_DARK,
    TerminalColorScheme.TOKYO_NIGHT to TerminalPaletteId.TOKYO_NIGHT,
    TerminalColorScheme.AMBER_PHOSPHOR to TerminalPaletteId.AMBER_PHOSPHOR
)

@Serializable
enum class OledScreensaverBrightnessPreset(
    val windowBrightness: Float,
    val settingsLabel: String
) {
    NIGHT_DIM(
        windowBrightness = 0.05f,
        settingsLabel = "夜视极暗 5%"
    ),
    STANDARD(
        windowBrightness = 0.15f,
        settingsLabel = "标准护眼 15%（默认）"
    ),
    BRIGHT_CLEAR(
        windowBrightness = 0.30f,
        settingsLabel = "明亮防误认 30%"
    )
}

@Serializable
enum class BackgroundPowerMode(
    val settingsLabel: String,
    val description: String
) {
    BALANCED(
        settingsLabel = "智能平衡（默认）",
        description = "退后台后挂起前端保活通知并放宽 SSH 心跳至 60s（不长持 WakeLock）；若系统休眠断开连接，回前台自动静默重连"
    ),
    POWER_SAVER(
        settingsLabel = "极速省电",
        description = "退后台立即释放 WakeLock 并暂停后台主动心跳以最大化省电；切回前台时自动静默重连已中断的 SSH 会话"
    ),
    LONG_KEEPALIVE(
        settingsLabel = "长连保活",
        description = "退后台按所选上限持有有限时长 WakeLock 与高频心跳维持长任务（受 Android 15 dataSync 前台服务 ~6h 上限约束）"
    )
}

const val DEFAULT_LONG_KEEP_ALIVE_MINUTES = 60
const val MIN_LONG_KEEP_ALIVE_MINUTES = 30
const val MAX_LONG_KEEP_ALIVE_MINUTES = 240
val LONG_KEEP_ALIVE_OPTIONS_MINUTES: List<Int> = listOf(30, 60, 240)

const val MIN_TERMINAL_FONT_SIZE_SP = 10f
const val MAX_TERMINAL_FONT_SIZE_SP = 24f

private val QUICK_INPUT_CONTROL_CHAR_REGEX = Regex("[\\p{Cc}\\p{Cf}]")

fun sanitizeHerdrBoardLockedFontSizeSp(rawSp: Float): Float = if (rawSp.isFinite() && rawSp > 0f) {
    rawSp.coerceIn(MIN_TERMINAL_FONT_SIZE_SP, MAX_TERMINAL_FONT_SIZE_SP)
} else {
    0f
}

fun sanitizeLongKeepAliveMinutes(minutes: Int): Int = if (minutes <= 0) {
    DEFAULT_LONG_KEEP_ALIVE_MINUTES
} else {
    minutes.coerceIn(MIN_LONG_KEEP_ALIVE_MINUTES, MAX_LONG_KEEP_ALIVE_MINUTES)
}

fun formatLongKeepAliveMinutesLabel(minutes: Int, hourUnit: String = "小时", minuteUnit: String = "分钟"): String {
    val clean = sanitizeLongKeepAliveMinutes(minutes)
    return if (clean >= 60 && clean % 60 == 0) {
        "${clean / 60}$hourUnit"
    } else {
        "$clean$minuteUnit"
    }
}

@Serializable
data class AppSettings(
    val visualTheme: DeckVisualTheme = DeckVisualTheme.NEON_LIQUID_GLASS,
    val terminalColorScheme: TerminalColorScheme = TerminalColorScheme.FOLLOW_VISUAL_THEME,
    val neonGlassIntensity: Float = DEFAULT_NEON_GLASS_INTENSITY,
    val handMode: DeckHandMode = DeckHandMode.SPLIT,
    val leftDeckWidthDp: Float = 180f,
    val rightDeckWidthDp: Float = 180f,
    val oneHandedDeckWidthDp: Float = DeckProportionConstraints.DEFAULT_ONE_HANDED_DECK_WIDTH_DP,
    val oneHandedSideRailEnabled: Boolean = true,
    val oneHandedSideRailCollapsed: Boolean = false,
    val oneHandedSideRailWidthDp: Float = DeckProportionConstraints.SIDE_RAIL_EXPANDED_WIDTH_DP,
    val symmetricDeckWidths: Boolean = true,
    val keypadHeightDp: Float = DeckProportionConstraints.DEFAULT_KEYPAD_HEIGHT_DP,
    val bottomPaddingDp: Float = 24f,
    val layoutUnlocked: Boolean = false,
    val trackpadEnabled: Boolean = true,
    val primaryBayModule: DeckBayModule = DeckBayModule.WHITEBOARD,
    val leftSplitBayModule: DeckBayModule = DeckBayModule.NONE,
    val theaterMatchup: TheaterMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
    val theaterRotationMode: TheaterRotationMode = TheaterRotationMode.OFF,
    val theaterRotationSeconds: Int = DEFAULT_THEATER_ROTATION_SECONDS,
    val sketchTheaterSceneJson: String = "",
    val herdrBoardTarget: String = "",
    val herdrBoardHint: String = "",
    val herdrBoardLockedFontSizeSp: Float = 0f,
    val deckBayMigrated: Boolean = false,
    val telemetryDefaultApplied: Boolean = false,
    val terminalFontSizeSp: Float = 14f,
    val agentProcessFontScale: Float = DEFAULT_PROCESS_ROW_FONT_SCALE,
    val hapticEnabled: Boolean = true,
    val hapticStrength: Int = DEFAULT_HAPTIC_STRENGTH,
    val lastActiveHapticStrength: Int = DEFAULT_HAPTIC_STRENGTH,
    val hapticScaleV2Migrated: Boolean = false,
    val hapticScaleV3Migrated: Boolean = false,
    val soundEnabled: Boolean = true,
    val soundVolume: Float = 0.55f,
    val soundStyle: KeySoundStyle = KeySoundStyle.MECHANICAL,
    val bandLetterInstrument: KeySoundStyle = KeySoundStyle.GRAND_PIANO,
    val bandNumberInstrument: KeySoundStyle = KeySoundStyle.KALIMBA_MUSIC_BOX,
    val bandSymbolInstrument: KeySoundStyle = KeySoundStyle.GUZHENG,
    val bandFunctionInstrument: KeySoundStyle = KeySoundStyle.ACOUSTIC_DRUM_KIT,
    val swipeUpEnabled: Boolean = true,
    val invertFlickDirection: Boolean = false,
    val spacebarCursorScrubEnabled: Boolean = true,
    val preferredChineseScheme: LiteSchemaMode = LiteSchemaMode.QUANPIN,
    val oneHandedChineseT9Enabled: Boolean = true,
    val portraitChineseT9Enabled: Boolean = true,
    val dualScreenChineseT9Enabled: Boolean = false,
    val scenarioT9Migrated: Boolean = false,
    val chineseVariant: ChineseVariant = ChineseVariant.SIMPLIFIED,
    val candidateCursorFollow: Boolean = true,
    val candidateCompactSingleRow: Boolean = false,
    val thumbCandidateStripEnabled: Boolean = true,
    val englishKeyBubbleEnabled: Boolean = true,
    val englishAutocorrectEnabled: Boolean = false,
    val candidateOverlayNormX: Float = 0.50f,
    val candidateOverlayNormY: Float = 0.80f,
    val pixelOrbitEnabled: Boolean = DEFAULT_PIXEL_ORBIT_ENABLED,
    val deckAutoDimSeconds: Int = DEFAULT_DECK_AUTO_DIM_SECONDS,
    val oledScreensaverSeconds: Int = DEFAULT_OLED_SCREENSAVER_SECONDS,
    val oledScreensaverBrightnessPreset: OledScreensaverBrightnessPreset =
        OledScreensaverBrightnessPreset.STANDARD,
    val backgroundPowerMode: BackgroundPowerMode = BackgroundPowerMode.BALANCED,
    val longKeepAliveMinutes: Int = DEFAULT_LONG_KEEP_ALIVE_MINUTES,
    val einkDefaultApplied: Boolean = false,
    val einkColorAccentEnabled: Boolean = false,
    val deckRowLayoutVersion: Int = 1,
    val appLanguage: AppLanguage = AppLanguage.FOLLOW_SYSTEM,
    val screenOrientationMode: ScreenOrientationMode = ScreenOrientationMode.FOLLOW_SYSTEM,
    val deckLayoutStyle: DeckLayoutStyle = DeckLayoutStyle.STREAMLINED,
    val streamlinedAuxCollapsed: Boolean = false,
    val streamlinedDualBayEnabled: Boolean = false,
    val pinnedDockTools: List<DockToolAction> = emptyList(),
    val portraitKeypadHeightDp: Float = DeckProportionConstraints.DEFAULT_PORTRAIT_KEYPAD_HEIGHT_DP,
    val portraitBayExpanded: Boolean = false,
    val dualScreenMode: DualScreenMode = DualScreenMode.AUTO,
    val dualScreenRole: DualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
    val dualScreenSecondaryTheme: DualScreenSecondaryTheme = DualScreenSecondaryTheme.AUTO,
    val dualScreenBayExpanded: Boolean = false,
    val dualScreenBayModule: DeckBayModule = DeckBayModule.WHITEBOARD,
    val portraitBayModule: DeckBayModule = DeckBayModule.WHITEBOARD,
    val boardModuleMigrated: Boolean = false,
    val dualScreenRowHeightPreset: Int = DEFAULT_DUAL_SCREEN_ROW_HEIGHT_PRESET,
    val gamepadTerminalShortcutsEnabled: Boolean = true,
    val gamepadStickRadarEnabled: Boolean = true,
    val chineseQwertySwipeDownEnglish: Boolean = true,
    val bookReaderDualScreenSpan: Boolean = true,
    val keyboardMode: KeyboardMode = KeyboardMode.INTEGRATED_DUOIME,
    val integratedDuoImeDefaultMigrated: Boolean = false,
    val showIntegratedDuoImeRolloutHint: Boolean = false,
    val imeQuickInputs: List<String> = DEFAULT_IME_QUICK_INPUTS,
    val remoteMicForwardingEnabled: Boolean = true,
    val remoteMicAutoExportEnv: Boolean = true
) {
    val isStreamlinedLayout: Boolean
        get() = deckLayoutStyle == DeckLayoutStyle.STREAMLINED

    fun effectiveLeftSplitBayModule(): DeckBayModule = if (isStreamlinedLayout && !streamlinedDualBayEnabled) {
        DeckBayModule.NONE
    } else {
        leftSplitBayModule
    }

    fun togglePinnedDockTool(tool: DockToolAction): AppSettings {
        val clean = pinnedDockTools.distinct()
        val next = if (tool in clean) clean - tool else clean + tool
        return copy(pinnedDockTools = next)
    }

    val screensaverWindowBrightness: Float
        get() = oledScreensaverBrightnessPreset.windowBrightness

    fun resolveScreensaverWindowBrightness(): Float = oledScreensaverBrightnessPreset.windowBrightness

    fun resolveLongKeepAliveTimeoutMs(): Long = sanitizeLongKeepAliveMinutes(longKeepAliveMinutes).toLong() * 60_000L

    fun resolveBandInstrumentConfig(): BandInstrumentConfig = BandInstrumentConfig(
        letterInstrument = bandLetterInstrument,
        numberInstrument = bandNumberInstrument,
        symbolInstrument = bandSymbolInstrument,
        functionInstrument = bandFunctionInstrument
    ).sanitized()

    fun resolveTerminalColorScheme(): TerminalColorScheme = when (terminalColorScheme) {
        TerminalColorScheme.FOLLOW_VISUAL_THEME -> when (visualTheme) {
            DeckVisualTheme.EINK_MONOCHROME -> TerminalColorScheme.EINK_MONOCHROME
            DeckVisualTheme.PAPER_PARCHMENT -> TerminalColorScheme.BOOK_PAPER_WARM
            else -> TerminalColorScheme.GRUVBOX_DARK
        }
        else -> terminalColorScheme
    }

    /** Applies pure 300 PPI monochrome & zero-motion E-Ink presets for passive e-paper displays. */
    fun withEinkOptimizations(): AppSettings = copy(
        visualTheme = DeckVisualTheme.EINK_MONOCHROME,
        terminalColorScheme = TerminalColorScheme.FOLLOW_VISUAL_THEME,
        pixelOrbitEnabled = false,
        deckAutoDimSeconds = 0,
        oledScreensaverSeconds = 0,
        hapticEnabled = false,
        hapticStrength = 0,
        lastActiveHapticStrength = hapticStrength.takeIf { it > 0 }?.coerceIn(1, MAX_HAPTIC_STRENGTH)
            ?: lastActiveHapticStrength.takeIf { it > 0 }?.coerceIn(1, MAX_HAPTIC_STRENGTH)
            ?: DEFAULT_HAPTIC_STRENGTH,
        primaryBayModule = DeckBayModule.NONE,
        leftSplitBayModule = DeckBayModule.NONE,
        trackpadEnabled = false,
        terminalFontSizeSp = maxOf(terminalFontSizeSp, 15f),
        einkDefaultApplied = true
    )

    /**
     * Updates the shell visual theme from the Settings chip row without mutating stored OLED
     * burn-in preferences (which OledScreensaverState suppresses at runtime while E-Ink is active),
     * while resetting [terminalColorScheme] to [TerminalColorScheme.FOLLOW_VISUAL_THEME] when
     * entering [DeckVisualTheme.EINK_MONOCHROME] so manual E-Ink selection immediately renders a
     * monochrome terminal.
     */
    fun withSelectedVisualTheme(theme: DeckVisualTheme): AppSettings = if (theme == DeckVisualTheme.EINK_MONOCHROME) {
        copy(
            visualTheme = theme,
            terminalColorScheme = TerminalColorScheme.FOLLOW_VISUAL_THEME
        )
    } else {
        copy(visualTheme = theme)
    }

    fun isEinkTerminalActive(): Boolean = resolveTerminalColorScheme() == TerminalColorScheme.EINK_MONOCHROME

    fun isKaleidoAccentActive(): Boolean = isEinkTerminalActive() && einkColorAccentEnabled

    fun effectiveTerminalPaletteId(): TerminalPaletteId = if (isKaleidoAccentActive()) {
        TerminalPaletteId.EINK_KALEIDO
    } else {
        SCHEME_TO_PALETTE_ID[resolveTerminalColorScheme()] ?: TerminalPaletteId.GRUVBOX_DARK
    }

    fun isT9EnabledForScenario(scenario: DeckInputScenario): Boolean = when (scenario) {
        DeckInputScenario.SPLIT -> false
        DeckInputScenario.LEFT_ONE_HANDED,
        DeckInputScenario.RIGHT_ONE_HANDED -> oneHandedChineseT9Enabled
        DeckInputScenario.PORTRAIT -> portraitChineseT9Enabled
        DeckInputScenario.DUAL_SCREEN -> dualScreenChineseT9Enabled
    }

    fun withT9EnabledForScenario(scenario: DeckInputScenario, enabled: Boolean): AppSettings = when (scenario) {
        DeckInputScenario.SPLIT -> this
        DeckInputScenario.LEFT_ONE_HANDED,
        DeckInputScenario.RIGHT_ONE_HANDED -> copy(oneHandedChineseT9Enabled = enabled, scenarioT9Migrated = true)
        DeckInputScenario.PORTRAIT -> copy(portraitChineseT9Enabled = enabled, scenarioT9Migrated = true)
        DeckInputScenario.DUAL_SCREEN -> copy(dualScreenChineseT9Enabled = enabled, scenarioT9Migrated = true)
    }

    fun effectiveChineseInputMode(
        scenario: DeckInputScenario = resolveActiveInputScenario(
            isDualScreenDeck = false,
            isPortraitLayout = false,
            handMode = handMode
        )
    ): LiteSchemaMode = when {
        isT9EnabledForScenario(scenario) -> LiteSchemaMode.T9_PINYIN
        preferredChineseScheme == LiteSchemaMode.XIAOHE_SHUANGPIN -> LiteSchemaMode.XIAOHE_SHUANGPIN
        else -> LiteSchemaMode.QUANPIN
    }

    /**
     * Migrates legacy single one-handed T9 flag once into parallel per-scenario flags so
     * Portrait and Dual-Screen retain the user's prior active preference without surprising existing setups.
     */
    fun migratedScenarioT9(): AppSettings {
        if (scenarioT9Migrated) return this
        val legacyT9Active = handMode != DeckHandMode.SPLIT && oneHandedChineseT9Enabled
        return copy(
            portraitChineseT9Enabled = legacyT9Active,
            dualScreenChineseT9Enabled = legacyT9Active,
            scenarioT9Migrated = true
        )
    }

    /**
     * Migrates legacy shared [primaryBayModule] into independent non-NONE [dualScreenBayModule]
     * and [portraitBayModule] defaults for the exclusive 1-of-2 Utility Board toggle.
     */
    fun migratedBoardModules(): AppSettings {
        val cleanDual = sanitizeNonNoneBoardModule(dualScreenBayModule)
        val cleanPortrait = sanitizeNonNoneBoardModule(portraitBayModule)
        if (boardModuleMigrated) {
            return if (cleanDual == dualScreenBayModule && cleanPortrait == portraitBayModule) {
                this
            } else {
                copy(dualScreenBayModule = cleanDual, portraitBayModule = cleanPortrait)
            }
        }
        val legacyModule = primaryBayModule.takeIf { it != DeckBayModule.NONE } ?: DeckBayModule.WHITEBOARD
        return copy(
            dualScreenBayModule = legacyModule,
            portraitBayModule = legacyModule,
            boardModuleMigrated = true
        )
    }

    /**
     * One-time rollout migration flipping legacy default [CLASSIC] (or pre-v0.82 JSON missing
     * `keyboardMode`) to [INTEGRATED_DUOIME] while showing the one-time rollout banner. Preserves
     * explicit [SYSTEM_IME] or post-opt-in [INTEGRATED_DUOIME] selections silently.
     */
    fun migratedIntegratedDuoImeDefault(rawSettingsJson: String? = null): AppSettings {
        if (integratedDuoImeDefaultMigrated) return this
        val hadExplicitKeyboardMode =
            rawSettingsJson != null && KEYBOARD_MODE_JSON_KEY_REGEX.containsMatchIn(rawSettingsJson)
        if (keyboardMode == KeyboardMode.SYSTEM_IME ||
            (keyboardMode == KeyboardMode.INTEGRATED_DUOIME && hadExplicitKeyboardMode)
        ) {
            return copy(
                integratedDuoImeDefaultMigrated = true,
                showIntegratedDuoImeRolloutHint = false
            )
        }
        return copy(
            keyboardMode = KeyboardMode.INTEGRATED_DUOIME,
            integratedDuoImeDefaultMigrated = true,
            showIntegratedDuoImeRolloutHint = true
        )
    }

    fun migratedToCurrentRowLayout(): AppSettings {
        val cleanIntensity = sanitizeNeonGlassIntensity(neonGlassIntensity)
        val cleanBottom = DeckProportionConstraints.resolveBottomPaddingDp(bottomPaddingDp)
        val cleanSideRailWidthDp = DeckProportionConstraints.sanitizeSideRailWidthDp(oneHandedSideRailWidthDp)
        val cleanScheme = if (preferredChineseScheme == LiteSchemaMode.XIAOHE_SHUANGPIN) {
            LiteSchemaMode.XIAOHE_SHUANGPIN
        } else {
            LiteSchemaMode.QUANPIN
        }
        val cleanAutoDimSeconds = sanitizeIdleTimeoutSeconds(deckAutoDimSeconds)
        val cleanScreensaverSeconds = sanitizeIdleTimeoutSeconds(oledScreensaverSeconds)
        val cleanKeepAliveMinutes = sanitizeLongKeepAliveMinutes(longKeepAliveMinutes)
        val cleanBandLetter = sanitizeBandZoneInstrument(bandLetterInstrument, KeySoundStyle.GRAND_PIANO)
        val cleanBandNumber = sanitizeBandZoneInstrument(bandNumberInstrument, KeySoundStyle.KALIMBA_MUSIC_BOX)
        val cleanBandSymbol = sanitizeBandZoneInstrument(bandSymbolInstrument, KeySoundStyle.GUZHENG)
        val cleanBandFunction = sanitizeBandZoneInstrument(bandFunctionInstrument, KeySoundStyle.ACOUSTIC_DRUM_KIT)
        val migratedPrimaryBay = if (!deckBayMigrated) {
            if (trackpadEnabled) DeckBayModule.WHITEBOARD else DeckBayModule.NONE
        } else {
            primaryBayModule
        }
        val migratedLeftSplitBay = if (!telemetryDefaultApplied && leftSplitBayModule == DeckBayModule.NONE) {
            DeckBayModule.TELEMETRY
        } else {
            leftSplitBayModule
        }
        val syncedTrackpadEnabled = migratedPrimaryBay != DeckBayModule.NONE
        if (deckRowLayoutVersion >= CURRENT_DECK_ROW_LAYOUT_VERSION) {
            return if (cleanIntensity == neonGlassIntensity &&
                cleanBottom == bottomPaddingDp &&
                cleanSideRailWidthDp == oneHandedSideRailWidthDp &&
                cleanScheme == preferredChineseScheme &&
                !candidateCompactSingleRow &&
                cleanAutoDimSeconds == deckAutoDimSeconds &&
                cleanScreensaverSeconds == oledScreensaverSeconds &&
                cleanKeepAliveMinutes == longKeepAliveMinutes &&
                cleanBandLetter == bandLetterInstrument &&
                cleanBandNumber == bandNumberInstrument &&
                cleanBandSymbol == bandSymbolInstrument &&
                cleanBandFunction == bandFunctionInstrument &&
                deckBayMigrated &&
                telemetryDefaultApplied &&
                migratedPrimaryBay == primaryBayModule &&
                migratedLeftSplitBay == leftSplitBayModule &&
                syncedTrackpadEnabled == trackpadEnabled
            ) {
                this
            } else {
                copy(
                    neonGlassIntensity = cleanIntensity,
                    bottomPaddingDp = cleanBottom,
                    oneHandedSideRailWidthDp = cleanSideRailWidthDp,
                    preferredChineseScheme = cleanScheme,
                    candidateCompactSingleRow = false,
                    deckAutoDimSeconds = cleanAutoDimSeconds,
                    oledScreensaverSeconds = cleanScreensaverSeconds,
                    longKeepAliveMinutes = cleanKeepAliveMinutes,
                    bandLetterInstrument = cleanBandLetter,
                    bandNumberInstrument = cleanBandNumber,
                    bandSymbolInstrument = cleanBandSymbol,
                    bandFunctionInstrument = cleanBandFunction,
                    trackpadEnabled = syncedTrackpadEnabled,
                    primaryBayModule = migratedPrimaryBay,
                    leftSplitBayModule = migratedLeftSplitBay,
                    deckBayMigrated = true,
                    telemetryDefaultApplied = true
                )
            }
        }
        val isLegacyDefault =
            abs(keypadHeightDp - DeckProportionConstraints.LEGACY_4ROW_KEYPAD_HEIGHT_DP) < 1f ||
                abs(keypadHeightDp - DeckProportionConstraints.LEGACY_5ROW_KEYPAD_HEIGHT_DP) < 1f
        val migratedHeight = if (isLegacyDefault) {
            DeckProportionConstraints.DEFAULT_KEYPAD_HEIGHT_DP
        } else {
            keypadHeightDp.coerceAtLeast(DeckProportionConstraints.MIN_KEYPAD_HEIGHT_DP)
        }
        return copy(
            neonGlassIntensity = cleanIntensity,
            keypadHeightDp = migratedHeight,
            bottomPaddingDp = cleanBottom,
            oneHandedSideRailWidthDp = cleanSideRailWidthDp,
            preferredChineseScheme = cleanScheme,
            candidateCompactSingleRow = false,
            deckAutoDimSeconds = cleanAutoDimSeconds,
            oledScreensaverSeconds = cleanScreensaverSeconds,
            longKeepAliveMinutes = cleanKeepAliveMinutes,
            bandLetterInstrument = cleanBandLetter,
            bandNumberInstrument = cleanBandNumber,
            bandSymbolInstrument = cleanBandSymbol,
            bandFunctionInstrument = cleanBandFunction,
            trackpadEnabled = syncedTrackpadEnabled,
            primaryBayModule = migratedPrimaryBay,
            leftSplitBayModule = migratedLeftSplitBay,
            deckBayMigrated = true,
            telemetryDefaultApplied = true,
            deckRowLayoutVersion = CURRENT_DECK_ROW_LAYOUT_VERSION
        )
    }

    /**
     * Migrates legacy discrete haptic settings (V1 `1..3` and V2 `0..5`) once into the
     * stepless `0..100` scale while keeping `hapticEnabled` synchronized.
     */
    fun migratedHapticScaleV3(): AppSettings {
        val targetStrength = when {
            hapticScaleV3Migrated -> if (!hapticEnabled) 0 else hapticStrength.coerceIn(0, MAX_HAPTIC_STRENGTH)
            !hapticEnabled || hapticStrength <= 0 -> 0
            hapticScaleV2Migrated -> mapLegacyV2HapticStrength(hapticStrength)
            else -> mapLegacyV1HapticStrength(hapticStrength)
        }
        val syncedEnabled = targetStrength > 0
        val targetLastActiveStrength = if (targetStrength > 0) {
            targetStrength
        } else {
            lastActiveHapticStrength.takeIf { it > 0 }?.coerceIn(1, MAX_HAPTIC_STRENGTH)
                ?: DEFAULT_HAPTIC_STRENGTH
        }
        val alreadyMigrated = hapticScaleV3Migrated && hapticScaleV2Migrated
        val alreadySynced = hapticStrength == targetStrength &&
            lastActiveHapticStrength == targetLastActiveStrength &&
            hapticEnabled == syncedEnabled
        return if (alreadyMigrated && alreadySynced) {
            this
        } else {
            copy(
                hapticStrength = targetStrength,
                lastActiveHapticStrength = targetLastActiveStrength,
                hapticEnabled = syncedEnabled,
                hapticScaleV2Migrated = true,
                hapticScaleV3Migrated = true
            )
        }
    }

    private fun mapLegacyV2HapticStrength(raw: Int): Int = when (raw) {
        1 -> HAPTIC_V3_FROM_V2_NIGHT
        2 -> HAPTIC_V3_FROM_V2_SOFT
        3 -> HAPTIC_V3_FROM_V2_MEDIUM
        4 -> HAPTIC_V3_FROM_V2_CRISP
        LEGACY_V2_MAX_HAPTIC_STRENGTH -> MAX_HAPTIC_STRENGTH
        else -> raw.coerceIn(1, MAX_HAPTIC_STRENGTH)
    }

    private fun mapLegacyV1HapticStrength(raw: Int): Int = when (raw) {
        1 -> HAPTIC_V3_FROM_V2_SOFT
        2 -> HAPTIC_V3_FROM_V2_MEDIUM
        LEGACY_V1_MAX_HAPTIC_STRENGTH -> MAX_HAPTIC_STRENGTH
        else -> raw.coerceIn(1, MAX_HAPTIC_STRENGTH)
    }

    /** Restores ergonomic, bay, IME, OLED burn-in, and background power settings to defaults. */
    fun resetDialogDefaults(): AppSettings = copy(
        terminalColorScheme = TerminalColorScheme.FOLLOW_VISUAL_THEME,
        neonGlassIntensity = DEFAULT_NEON_GLASS_INTENSITY,
        leftDeckWidthDp = 180f,
        rightDeckWidthDp = 180f,
        oneHandedDeckWidthDp = DeckProportionConstraints.DEFAULT_ONE_HANDED_DECK_WIDTH_DP,
        oneHandedSideRailEnabled = true,
        oneHandedSideRailCollapsed = false,
        oneHandedSideRailWidthDp = DeckProportionConstraints.SIDE_RAIL_EXPANDED_WIDTH_DP,
        keypadHeightDp = DeckProportionConstraints.DEFAULT_KEYPAD_HEIGHT_DP,
        bottomPaddingDp = 24f,
        trackpadEnabled = true,
        primaryBayModule = DeckBayModule.WHITEBOARD,
        leftSplitBayModule = DeckBayModule.TELEMETRY,
        theaterMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
        theaterRotationMode = TheaterRotationMode.OFF,
        theaterRotationSeconds = DEFAULT_THEATER_ROTATION_SECONDS,
        herdrBoardTarget = "",
        herdrBoardHint = "",
        herdrBoardLockedFontSizeSp = 0f,
        deckBayMigrated = true,
        telemetryDefaultApplied = true,
        terminalFontSizeSp = 14f,
        agentProcessFontScale = DEFAULT_PROCESS_ROW_FONT_SCALE,
        bandLetterInstrument = KeySoundStyle.GRAND_PIANO,
        bandNumberInstrument = KeySoundStyle.KALIMBA_MUSIC_BOX,
        bandSymbolInstrument = KeySoundStyle.GUZHENG,
        bandFunctionInstrument = KeySoundStyle.ACOUSTIC_DRUM_KIT,
        oneHandedChineseT9Enabled = true,
        portraitChineseT9Enabled = true,
        dualScreenChineseT9Enabled = false,
        scenarioT9Migrated = true,
        candidateCursorFollow = true,
        candidateCompactSingleRow = false,
        thumbCandidateStripEnabled = true,
        englishKeyBubbleEnabled = true,
        englishAutocorrectEnabled = false,
        candidateOverlayNormX = 0.50f,
        candidateOverlayNormY = 0.80f,
        pixelOrbitEnabled = if (visualTheme == DeckVisualTheme.EINK_MONOCHROME && einkDefaultApplied) {
            false
        } else {
            DEFAULT_PIXEL_ORBIT_ENABLED
        },
        deckAutoDimSeconds = if (visualTheme == DeckVisualTheme.EINK_MONOCHROME && einkDefaultApplied) {
            0
        } else {
            DEFAULT_DECK_AUTO_DIM_SECONDS
        },
        oledScreensaverSeconds = if (visualTheme == DeckVisualTheme.EINK_MONOCHROME && einkDefaultApplied) {
            0
        } else {
            DEFAULT_OLED_SCREENSAVER_SECONDS
        },
        oledScreensaverBrightnessPreset = OledScreensaverBrightnessPreset.STANDARD,
        backgroundPowerMode = BackgroundPowerMode.BALANCED,
        longKeepAliveMinutes = DEFAULT_LONG_KEEP_ALIVE_MINUTES,
        invertFlickDirection = false,
        spacebarCursorScrubEnabled = true,
        streamlinedAuxCollapsed = false,
        streamlinedDualBayEnabled = false,
        pinnedDockTools = emptyList(),
        portraitKeypadHeightDp = DeckProportionConstraints.DEFAULT_PORTRAIT_KEYPAD_HEIGHT_DP,
        portraitBayExpanded = false,
        dualScreenMode = DualScreenMode.AUTO,
        dualScreenRole = DualScreenRole.TERMINAL_ON_SECONDARY,
        dualScreenSecondaryTheme = DualScreenSecondaryTheme.AUTO,
        dualScreenBayExpanded = false,
        dualScreenBayModule = DeckBayModule.WHITEBOARD,
        portraitBayModule = DeckBayModule.WHITEBOARD,
        boardModuleMigrated = true,
        dualScreenRowHeightPreset = DEFAULT_DUAL_SCREEN_ROW_HEIGHT_PRESET,
        gamepadTerminalShortcutsEnabled = true,
        gamepadStickRadarEnabled = true,
        chineseQwertySwipeDownEnglish = true,
        bookReaderDualScreenSpan = true,
        integratedDuoImeDefaultMigrated = true,
        showIntegratedDuoImeRolloutHint = false
    )

    companion object {
        const val MAX_IME_QUICK_INPUTS: Int = 10
        const val MAX_IME_QUICK_INPUT_LENGTH: Int = 64
        val DEFAULT_IME_QUICK_INPUTS: List<String> = listOf(
            "/usage",
            "/compact",
            "/clear",
            "git status"
        )

        fun sanitizeImeQuickInputs(raw: List<String>): List<String> = raw.asSequence()
            .map { QUICK_INPUT_CONTROL_CHAR_REGEX.replace(it, "").trim() }
            .filter { it.isNotEmpty() }
            .map { cleaned ->
                if (utf16CodePointCount(cleaned) <= MAX_IME_QUICK_INPUT_LENGTH) {
                    cleaned
                } else {
                    cleaned.substring(0, utf16OffsetByCodePoints(cleaned, 0, MAX_IME_QUICK_INPUT_LENGTH))
                }
            }
            .distinct()
            .take(MAX_IME_QUICK_INPUTS)
            .toList()
        const val CURRENT_DECK_ROW_LAYOUT_VERSION = 3
        const val DEFAULT_HAPTIC_STRENGTH = 50
        const val MAX_HAPTIC_STRENGTH = 100
        private const val LEGACY_V1_MAX_HAPTIC_STRENGTH = 3
        private const val LEGACY_V2_MAX_HAPTIC_STRENGTH = 5
        private const val HAPTIC_V3_FROM_V2_NIGHT = 15
        private const val HAPTIC_V3_FROM_V2_SOFT = 35
        private const val HAPTIC_V3_FROM_V2_MEDIUM = 55
        private const val HAPTIC_V3_FROM_V2_CRISP = 78
        const val DEFAULT_DUAL_SCREEN_ROW_HEIGHT_PRESET = 3
        const val MIN_DUAL_SCREEN_ROW_HEIGHT_PRESET = 1
        const val MAX_DUAL_SCREEN_ROW_HEIGHT_PRESET = 5
        const val MIN_NEON_GLASS_INTENSITY = 0.25f
        const val MAX_NEON_GLASS_INTENSITY = 1.00f
        const val DEFAULT_NEON_GLASS_INTENSITY = 0.80f

        fun sanitizeNonNoneBoardModule(module: DeckBayModule): DeckBayModule =
            if (module == DeckBayModule.NONE) DeckBayModule.WHITEBOARD else module

        fun sanitizeNeonGlassIntensity(value: Float): Float = if (value.isFinite()) {
            value.coerceIn(MIN_NEON_GLASS_INTENSITY, MAX_NEON_GLASS_INTENSITY)
        } else {
            DEFAULT_NEON_GLASS_INTENSITY
        }

        fun freshDefaults(isEinkDevice: Boolean = false): AppSettings {
            val base = AppSettings(
                trackpadEnabled = true,
                primaryBayModule = DeckBayModule.WHITEBOARD,
                leftSplitBayModule = DeckBayModule.TELEMETRY,
                deckBayMigrated = true,
                telemetryDefaultApplied = true,
                hapticEnabled = true,
                hapticStrength = DEFAULT_HAPTIC_STRENGTH,
                lastActiveHapticStrength = DEFAULT_HAPTIC_STRENGTH,
                hapticScaleV2Migrated = true,
                hapticScaleV3Migrated = true,
                scenarioT9Migrated = true,
                dualScreenBayModule = DeckBayModule.WHITEBOARD,
                portraitBayModule = DeckBayModule.WHITEBOARD,
                boardModuleMigrated = true,
                deckRowLayoutVersion = CURRENT_DECK_ROW_LAYOUT_VERSION,
                keyboardMode = KeyboardMode.INTEGRATED_DUOIME,
                integratedDuoImeDefaultMigrated = true,
                showIntegratedDuoImeRolloutHint = false
            )
            return if (isEinkDevice) base.withEinkOptimizations() else base
        }
    }
}

private val EINK_DEVICE_TOKENS: Set<String> = setOf(
    "onyx",
    "boox",
    "bigme",
    "dasung",
    "ratta",
    "supernote",
    "boyue",
    "likebook",
    "meebook",
    "moaan",
    "inkpalm",
    "ireader",
    "hanvon",
    "viwoods",
    "pocketbook",
    "kobo",
    "tolino",
    "remarkable",
    "jdread",
    "hyread",
    "pubook",
    "hireader"
)

@Suppress("LongParameterList")
fun isKnownEinkDevice(
    manufacturer: String = currentHostDeviceFingerprint().manufacturer,
    brand: String = currentHostDeviceFingerprint().brand,
    model: String = currentHostDeviceFingerprint().model,
    device: String = currentHostDeviceFingerprint().device,
    hardware: String = currentHostDeviceFingerprint().hardware,
    product: String = currentHostDeviceFingerprint().product
): Boolean {
    val combined = listOf(manufacturer, brand, model, device, hardware, product)
        .joinToString(" ")
        .lowercase()
    if (combined.isBlank()) return false
    return EINK_DEVICE_TOKENS.any { token -> token in combined }
}

private fun <T> migrateIfDefault(current: T, standardDefault: T, einkDefault: T): T =
    if (current == standardDefault) einkDefault else current

fun applyFirstRunEinkMigration(settings: AppSettings, isEinkDevice: Boolean): AppSettings {
    if (!isEinkDevice || settings.einkDefaultApplied) return settings
    val defaults = AppSettings.freshDefaults(isEinkDevice = false)
    if (settings.visualTheme != defaults.visualTheme) {
        return settings.copy(einkDefaultApplied = true)
    }
    val einkDefaults = defaults.withEinkOptimizations()
    val nextPrimaryBay = migrateIfDefault(
        settings.primaryBayModule,
        defaults.primaryBayModule,
        einkDefaults.primaryBayModule
    )
    val nextFontSizeSp = if (abs(settings.terminalFontSizeSp - defaults.terminalFontSizeSp) < 0.01f) {
        einkDefaults.terminalFontSizeSp
    } else {
        settings.terminalFontSizeSp
    }
    val nextHapticEnabled = migrateIfDefault(
        settings.hapticEnabled,
        defaults.hapticEnabled,
        einkDefaults.hapticEnabled
    )
    val nextHapticStrength = if (!nextHapticEnabled) {
        0
    } else {
        migrateIfDefault(
            settings.hapticStrength,
            defaults.hapticStrength,
            einkDefaults.hapticStrength
        )
    }
    return settings.copy(
        visualTheme = einkDefaults.visualTheme,
        terminalColorScheme = migrateIfDefault(
            settings.terminalColorScheme,
            defaults.terminalColorScheme,
            einkDefaults.terminalColorScheme
        ),
        pixelOrbitEnabled = migrateIfDefault(
            settings.pixelOrbitEnabled,
            defaults.pixelOrbitEnabled,
            einkDefaults.pixelOrbitEnabled
        ),
        deckAutoDimSeconds = migrateIfDefault(
            settings.deckAutoDimSeconds,
            defaults.deckAutoDimSeconds,
            einkDefaults.deckAutoDimSeconds
        ),
        oledScreensaverSeconds = migrateIfDefault(
            settings.oledScreensaverSeconds,
            defaults.oledScreensaverSeconds,
            einkDefaults.oledScreensaverSeconds
        ),
        hapticEnabled = nextHapticEnabled,
        hapticStrength = nextHapticStrength,
        primaryBayModule = nextPrimaryBay,
        leftSplitBayModule = migrateIfDefault(
            settings.leftSplitBayModule,
            defaults.leftSplitBayModule,
            einkDefaults.leftSplitBayModule
        ),
        trackpadEnabled = nextPrimaryBay != DeckBayModule.NONE,
        terminalFontSizeSp = nextFontSizeSp,
        einkDefaultApplied = true
    )
}

private val KEYBOARD_MODE_JSON_KEY_REGEX = Regex(""""keyboardMode"\s*:""")

val SettingsJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
}

fun migrateLegacySettingsJson(rawJson: String): String = rawJson.replace("\"EINK_PIXEL_CAT\"", "\"EINK_ZEN_BAMBOO\"")

class AppSettingsRepository(
    private val store: SettingsKeyValueStore,
    private val isEinkDevice: Boolean = isKnownEinkDevice()
) {
    private val json = SettingsJson

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings {
        val raw = store.getString(KEY_SETTINGS_JSON)
        if (raw == null) {
            val defaults = AppSettings.freshDefaults(isEinkDevice = isEinkDevice)
            if (isEinkDevice) {
                store.putString(KEY_SETTINGS_JSON, json.encodeToString(defaults))
            }
            return defaults
        }
        val migratedRaw = migrateLegacySettingsJson(raw)
        val decoded = runCatching { json.decodeFromString<AppSettings>(migratedRaw) }
            .getOrElse { return AppSettings.freshDefaults(isEinkDevice = isEinkDevice) }
        val migrated = decoded.migratedToCurrentRowLayout()
            .migratedHapticScaleV3()
            .migratedScenarioT9()
            .migratedBoardModules()
            .migratedIntegratedDuoImeDefault(migratedRaw)
        val cleanRot = sanitizeTheaterRotationSeconds(migrated.theaterRotationSeconds)
        val rotSynced = if (cleanRot == migrated.theaterRotationSeconds) {
            migrated
        } else {
            migrated.copy(theaterRotationSeconds = cleanRot)
        }
        val normalized = applyFirstRunEinkMigration(rotSynced, isEinkDevice).let { s ->
            val cleanQuickInputs = AppSettings.sanitizeImeQuickInputs(s.imeQuickInputs)
            if (cleanQuickInputs == s.imeQuickInputs) s else s.copy(imeQuickInputs = cleanQuickInputs)
        }
        if (normalized != decoded || migratedRaw != raw) {
            store.putString(KEY_SETTINGS_JSON, json.encodeToString(normalized))
        }
        return normalized
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val prev = _settings.value
        val next = transform(prev).let { s ->
            val safePortraitKeypadH = if (s.portraitKeypadHeightDp.isFinite()) {
                s.portraitKeypadHeightDp
            } else {
                DeckProportionConstraints.DEFAULT_PORTRAIT_KEYPAD_HEIGHT_DP
            }
            val (cleanHapticStrength, cleanLastActiveHapticStrength) = normalizeHapticUpdate(prev, s)
            s.copy(
                neonGlassIntensity = AppSettings.sanitizeNeonGlassIntensity(s.neonGlassIntensity),
                leftDeckWidthDp = s.leftDeckWidthDp.coerceIn(DeckProportionConstraints.MIN_DECK_WIDTH_DP, 960f),
                rightDeckWidthDp = s.rightDeckWidthDp.coerceIn(DeckProportionConstraints.MIN_DECK_WIDTH_DP, 960f),
                oneHandedDeckWidthDp = s.oneHandedDeckWidthDp.coerceIn(
                    DeckProportionConstraints.MIN_ONE_HANDED_DECK_WIDTH_DP,
                    1100f
                ),
                oneHandedSideRailWidthDp = DeckProportionConstraints.sanitizeSideRailWidthDp(
                    s.oneHandedSideRailWidthDp
                ),
                keypadHeightDp = s.keypadHeightDp.coerceIn(DeckProportionConstraints.MIN_KEYPAD_HEIGHT_DP, 820f),
                portraitKeypadHeightDp = safePortraitKeypadH.coerceIn(
                    DeckProportionConstraints.MIN_PORTRAIT_KEYPAD_HEIGHT_DP,
                    820f
                ),
                bottomPaddingDp = DeckProportionConstraints.resolveBottomPaddingDp(s.bottomPaddingDp),
                trackpadEnabled = s.primaryBayModule != DeckBayModule.NONE,
                deckBayMigrated = true,
                telemetryDefaultApplied = true,
                dualScreenBayModule = AppSettings.sanitizeNonNoneBoardModule(s.dualScreenBayModule),
                portraitBayModule = AppSettings.sanitizeNonNoneBoardModule(s.portraitBayModule),
                boardModuleMigrated = true,
                theaterRotationSeconds = sanitizeTheaterRotationSeconds(s.theaterRotationSeconds),
                terminalFontSizeSp = s.terminalFontSizeSp.coerceIn(
                    MIN_TERMINAL_FONT_SIZE_SP,
                    MAX_TERMINAL_FONT_SIZE_SP
                ),
                agentProcessFontScale = sanitizeProcessRowFontScale(s.agentProcessFontScale),
                herdrBoardLockedFontSizeSp = sanitizeHerdrBoardLockedFontSizeSp(s.herdrBoardLockedFontSizeSp),
                hapticStrength = cleanHapticStrength,
                lastActiveHapticStrength = cleanLastActiveHapticStrength,
                hapticEnabled = cleanHapticStrength > 0,
                hapticScaleV2Migrated = true,
                hapticScaleV3Migrated = true,
                soundVolume = s.soundVolume.coerceIn(0.05f, 1.0f),
                bandLetterInstrument = sanitizeBandZoneInstrument(
                    s.bandLetterInstrument,
                    KeySoundStyle.GRAND_PIANO
                ),
                bandNumberInstrument = sanitizeBandZoneInstrument(
                    s.bandNumberInstrument,
                    KeySoundStyle.KALIMBA_MUSIC_BOX
                ),
                bandSymbolInstrument = sanitizeBandZoneInstrument(
                    s.bandSymbolInstrument,
                    KeySoundStyle.GUZHENG
                ),
                bandFunctionInstrument = sanitizeBandZoneInstrument(
                    s.bandFunctionInstrument,
                    KeySoundStyle.ACOUSTIC_DRUM_KIT
                ),
                preferredChineseScheme = if (s.preferredChineseScheme == LiteSchemaMode.XIAOHE_SHUANGPIN) {
                    LiteSchemaMode.XIAOHE_SHUANGPIN
                } else {
                    LiteSchemaMode.QUANPIN
                },
                candidateCompactSingleRow = false,
                scenarioT9Migrated = true,
                candidateOverlayNormX = s.candidateOverlayNormX.coerceIn(0f, 1f),
                candidateOverlayNormY = s.candidateOverlayNormY.coerceIn(0f, 1f),
                deckAutoDimSeconds = sanitizeIdleTimeoutSeconds(s.deckAutoDimSeconds),
                oledScreensaverSeconds = sanitizeIdleTimeoutSeconds(s.oledScreensaverSeconds),
                longKeepAliveMinutes = sanitizeLongKeepAliveMinutes(s.longKeepAliveMinutes),
                pinnedDockTools = s.pinnedDockTools.distinct(),
                dualScreenRowHeightPreset = s.dualScreenRowHeightPreset.coerceIn(
                    AppSettings.MIN_DUAL_SCREEN_ROW_HEIGHT_PRESET,
                    AppSettings.MAX_DUAL_SCREEN_ROW_HEIGHT_PRESET
                ),
                integratedDuoImeDefaultMigrated = true,
                showIntegratedDuoImeRolloutHint = if (s.keyboardMode != prev.keyboardMode) {
                    false
                } else {
                    s.showIntegratedDuoImeRolloutHint
                },
                imeQuickInputs = AppSettings.sanitizeImeQuickInputs(s.imeQuickInputs)
            )
        }
        _settings.value = next
        store.putString(KEY_SETTINGS_JSON, json.encodeToString(next))
    }

    companion object {
        const val SETTINGS_PREFS_NAME: String = "duoshell_settings"
        const val KEY_SETTINGS_JSON: String = "settings_json"

        internal fun normalizeHapticUpdate(prev: AppSettings, candidate: AppSettings): Pair<Int, Int> {
            val restoredHapticStrength = candidate.lastActiveHapticStrength.takeIf { it > 0 }
                ?: prev.lastActiveHapticStrength.takeIf { it > 0 }
                ?: AppSettings.DEFAULT_HAPTIC_STRENGTH
            val cleanHapticStrength = when {
                !candidate.hapticEnabled && prev.hapticEnabled && candidate.hapticStrength == prev.hapticStrength -> 0
                candidate.hapticEnabled && !prev.hapticEnabled && candidate.hapticStrength == 0 ->
                    restoredHapticStrength.coerceIn(1, AppSettings.MAX_HAPTIC_STRENGTH)
                else -> candidate.hapticStrength.coerceIn(0, AppSettings.MAX_HAPTIC_STRENGTH)
            }
            val cleanLastActiveHapticStrength = when {
                cleanHapticStrength > 0 -> cleanHapticStrength
                prev.hapticStrength > 0 -> prev.hapticStrength.coerceIn(1, AppSettings.MAX_HAPTIC_STRENGTH)
                else -> restoredHapticStrength.coerceIn(1, AppSettings.MAX_HAPTIC_STRENGTH)
            }
            return cleanHapticStrength to cleanLastActiveHapticStrength
        }
    }
}
