/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckProportionConstraints
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ui.OneHandedWidthMetrics
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.resolveIsPortraitLayout
import dev.duoshell.app.ui.resolveOneHandedWidthMetrics
import dev.duoshell.app.ui.resolvePortraitRenderedKeypadBounds
import dev.duoshell.app.ui.resolveRenderedKeypadBounds
import kotlin.math.abs
import kotlin.math.roundToInt

const val SETTINGS_WIDE_BREAKPOINT_DP = 640f
const val HOST_MANAGER_WIDE_BREAKPOINT_DP = 680f
const val VAULT_DIALOG_WIDE_BREAKPOINT_DP = 680f

enum class SettingsCategory(val icon: String) {
    GENERAL("⚙"),
    APPEARANCE("🎨"),
    LAYOUT("📐"),
    IME("💬"),
    AUDIO_GESTURES("🔊"),
    BAY_THEATER("🧩"),
    POWER("🔋")
}

enum class SettingsDialogLayoutMode {
    WIDE_SPLIT,
    NARROW_DRILLDOWN
}

@Immutable
data class SettingsDisplayEnv(
    val dualScreenActive: Boolean = false,
    val dualScreenAvailable: Boolean = false
)

@Immutable
data class SettingsViewportConfig(
    val screenWidthDp: Float = 1506f,
    val screenHeightDp: Float = 904f,
    val dualScreenActive: Boolean = false,
    val dualScreenAvailable: Boolean = false
)

@Stable
data class SettingsPlatformHooks(
    val appVersionName: String = "0.1.0",
    val appVersionCode: String = "1",
    val hardwareKeyboardAutoHide: Boolean? = null,
    val onToggleHardwareKeyboardAutoHide: ((Boolean) -> Unit)? = null,
    val onRequestRemoteMicPermission: (() -> Unit)? = null,
    val integratedDuoImeSection: (@Composable () -> Unit)? = null
)

data class SettingsLayoutBounds(
    val screenWidthDp: Float,
    val screenHeightDp: Float,
    val effectiveLeftDp: Float,
    val effectiveRightDp: Float,
    val maxLeftDp: Float,
    val maxRightDp: Float,
    val oneHandedBounds: OneHandedWidthMetrics,
    val effectiveDockHeightDp: Float,
    val maxBottomLiftDp: Float,
    val effectiveBottomLiftDp: Float,
    val maxKeypadDp: Float,
    val minKeypadDp: Float,
    val isPortraitLayout: Boolean = false,
    val dualScreenActive: Boolean = false,
    val dualScreenAvailable: Boolean = false
)

fun visibleSettingsCategories(capabilities: DuoShellPlatformCapabilities): List<SettingsCategory> =
    SettingsCategory.entries.filter { category ->
        when (category) {
            SettingsCategory.BAY_THEATER -> capabilities.supportsModuleBay
            SettingsCategory.POWER -> capabilities.supportsAndroidForegroundKeepAlive
            else -> true
        }
    }

fun resolveSettingsDialogLayoutMode(maxWidthDp: Float): SettingsDialogLayoutMode =
    if (maxWidthDp.isFinite() && maxWidthDp < SETTINGS_WIDE_BREAKPOINT_DP) {
        SettingsDialogLayoutMode.NARROW_DRILLDOWN
    } else {
        SettingsDialogLayoutMode.WIDE_SPLIT
    }

fun resolveSettingsDialogSizeFractions(mode: SettingsDialogLayoutMode): Pair<Float, Float> = when (mode) {
    SettingsDialogLayoutMode.WIDE_SPLIT -> 0.86f to 0.88f
    SettingsDialogLayoutMode.NARROW_DRILLDOWN -> 0.95f to 0.92f
}

fun resolveHostManagerSizeFractions(maxWidthDp: Float): Pair<Float, Float> =
    if (maxWidthDp.isFinite() && maxWidthDp < HOST_MANAGER_WIDE_BREAKPOINT_DP) {
        0.95f to 0.92f
    } else {
        0.72f to 0.88f
    }

fun resolveVaultDialogSizeFractions(
    maxWidthDp: Float,
    wideWidthFraction: Float,
    wideHeightFraction: Float
): Pair<Float, Float> = if (maxWidthDp.isFinite() && maxWidthDp < VAULT_DIALOG_WIDE_BREAKPOINT_DP) {
    maxOf(wideWidthFraction, 0.95f) to maxOf(wideHeightFraction, 0.90f)
} else {
    wideWidthFraction to wideHeightFraction
}

fun resolveSettingsCategoryTitle(category: SettingsCategory, strings: AppStrings): String = when (category) {
    SettingsCategory.GENERAL -> strings.settings.categoryGeneralTitle
    SettingsCategory.APPEARANCE -> strings.settings.categoryAppearanceTitle
    SettingsCategory.LAYOUT -> strings.settings.categoryLayoutTitle
    SettingsCategory.IME -> strings.settings.categoryImeTitle
    SettingsCategory.AUDIO_GESTURES -> strings.settings.categoryAudioGesturesTitle
    SettingsCategory.BAY_THEATER -> strings.settings.categoryBayTheaterTitle
    SettingsCategory.POWER -> strings.settings.categoryPowerTitle
}

fun formatOneDecimal(value: Float): String {
    if (!value.isFinite()) return "0.0"
    val tenths = (value * 10f).roundToInt()
    val sign = if (tenths < 0) "-" else ""
    val absTenths = abs(tenths)
    return "$sign${absTenths / 10}.${absTenths % 10}"
}

fun resolveSettingsLayoutBounds(
    settings: AppSettings,
    screenWidthDp: Float,
    screenHeightDp: Float,
    effectiveDockHeightDp: Float,
    displayEnv: SettingsDisplayEnv = SettingsDisplayEnv()
): SettingsLayoutBounds {
    val splitterAllowance = if (settings.layoutUnlocked) 24f else 2f
    val (effectiveLeftDp, effectiveRightDp) = DeckProportionConstraints.resolveEffectiveWidths(
        leftWidthDp = settings.leftDeckWidthDp,
        rightWidthDp = settings.rightDeckWidthDp,
        symmetric = settings.symmetricDeckWidths,
        screenWidthDp = screenWidthDp,
        splitterTotalWidthDp = splitterAllowance
    )
    val oneHandedBounds = resolveOneHandedWidthMetrics(settings, screenWidthDp)
    val maxLeftDp = DeckProportionConstraints.maxLeftDeckWidthDp(
        screenWidthDp = screenWidthDp,
        currentRightWidthDp = effectiveRightDp,
        symmetric = settings.symmetricDeckWidths,
        splitterTotalWidthDp = splitterAllowance
    )
    val maxRightDp = DeckProportionConstraints.maxRightDeckWidthDp(
        screenWidthDp = screenWidthDp,
        currentLeftWidthDp = effectiveLeftDp,
        symmetric = settings.symmetricDeckWidths,
        splitterTotalWidthDp = splitterAllowance
    )
    val maxBottomLiftDp = DeckProportionConstraints.maxBottomPaddingDp(
        screenHeightDp = screenHeightDp,
        bottomDockHeightDp = effectiveDockHeightDp
    )
    val effectiveBottomLiftDp = DeckProportionConstraints.resolveEffectiveBottomPaddingDp(
        bottomPaddingDp = settings.bottomPaddingDp,
        screenHeightDp = screenHeightDp,
        bottomDockHeightDp = effectiveDockHeightDp
    )
    val isPortrait = resolveIsPortraitLayout(screenWidthDp, screenHeightDp)
    val (minKeypadDp, maxKeypadDp) = if (isPortrait) {
        resolvePortraitRenderedKeypadBounds(
            settings = settings,
            screenHeightDp = screenHeightDp,
            effectiveBottomPaddingDp = effectiveBottomLiftDp,
            bottomDockHeightDp = effectiveDockHeightDp
        )
    } else {
        resolveRenderedKeypadBounds(
            settings = settings,
            screenHeightDp = screenHeightDp,
            effectiveBottomPaddingDp = effectiveBottomLiftDp,
            bottomDockHeightDp = effectiveDockHeightDp
        )
    }
    return SettingsLayoutBounds(
        screenWidthDp = screenWidthDp,
        screenHeightDp = screenHeightDp,
        effectiveLeftDp = effectiveLeftDp,
        effectiveRightDp = effectiveRightDp,
        maxLeftDp = maxLeftDp,
        maxRightDp = maxRightDp,
        oneHandedBounds = oneHandedBounds,
        effectiveDockHeightDp = effectiveDockHeightDp,
        maxBottomLiftDp = maxBottomLiftDp,
        effectiveBottomLiftDp = effectiveBottomLiftDp,
        maxKeypadDp = maxKeypadDp,
        minKeypadDp = minKeypadDp,
        isPortraitLayout = isPortrait,
        dualScreenActive = displayEnv.dualScreenActive,
        dualScreenAvailable = displayEnv.dualScreenAvailable
    )
}

fun resolveEffectiveSettingsVisualTheme(settings: AppSettings): DeckVisualTheme = settings.visualTheme
