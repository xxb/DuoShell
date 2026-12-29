/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.display

import dev.duoshell.app.platform.asciiLowercase
import dev.duoshell.app.platform.currentHostDeviceFingerprint
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DualScreenMode
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.settings.DualScreenSecondaryTheme
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.terminal.TerminalPaletteId

private const val S5_PRO_SECONDARY_WIDTH_PX = 1872
private const val S5_PRO_SECONDARY_HEIGHT_PX = 1404
private const val S5_PRO_SWAPPED_ROTATION_DEGREES = 180f

private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

private val EINK_DISPLAY_TOKENS = setOf(
    "eink",
    "epaper",
    "dasung",
    "paperlike",
    "bigme",
    "boox"
)

private val EINK_DISPLAY_PHRASES = listOf(
    "e ink",
    "e paper",
    "boox mira",
    "onyx mira"
)

private val WIRELESS_DISPLAY_TOKENS = setOf(
    "miracast",
    "chromecast",
    "wireless",
    "wifi",
    "widi",
    "airplay",
    "scrcpy",
    "virtual",
    "screenrecord"
)

private val WIRELESS_DISPLAY_PHRASES = listOf(
    "wi fi",
    "screen cast",
    "cast display"
)

private val S5_PRO_HOST_TOKENS = listOf(
    "em_dk8932",
    "s5 pro",
    "s5pro"
)

private fun normalizedDisplayTokens(name: String): List<String> =
    asciiLowercase(name).split(NON_ALNUM_REGEX).filter { it.isNotEmpty() }

/**
 * Pure JVM descriptor for an attached Android display, decoupled from framework [android.view.Display]
 * handles so selection and hybrid-E-Ink detection policies remain directly unit-testable.
 */
data class DisplayDescriptor(
    val displayId: Int,
    val name: String,
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
    val flags: Int,
    val isPresentationCapable: Boolean,
    val xdpi: Float = 0f
)

/**
 * Returns whether [display] appears to be a wireless screen-cast or virtual sink (such as Miracast
 * or Chromecast) rather than a wired HDMI or integrated dual-screen panel.
 */
fun isWirelessOrVirtualSecondaryDisplay(display: DisplayDescriptor): Boolean {
    val tokens = normalizedDisplayTokens(display.name)
    if (tokens.any { it in WIRELESS_DISPLAY_TOKENS }) return true
    val phrase = tokens.joinToString(" ")
    return WIRELESS_DISPLAY_PHRASES.any { phrase.contains(it) }
}

/**
 * Resolved dual-screen topology for the host Activity's current display alongside attached screens.
 *
 * When an OEM extended desktop mode launches the host Activity directly onto a presentation-capable
 * external display while `Display.DEFAULT_DISPLAY` is active, Android forbids hosting a
 * `Presentation` window in reverse onto `Display.DEFAULT_DISPLAY`. In that inverted topology,
 * [requiresHostRelocationToDefault] is `true` while [secondaryDescriptor] still exposes the
 * external display so Dual-Screen controls remain available and enabling Dual-Screen Mode relocates
 * the host Activity back to `Display.DEFAULT_DISPLAY`.
 */
data class DualScreenTopology(
    val primaryDisplayId: Int,
    val secondaryDescriptor: DisplayDescriptor? = null,
    val requiresHostRelocationToDefault: Boolean = false
)

/**
 * Selects the best secondary presentation-capable display that is distinct from [primaryDisplayId],
 * preferring integrated or wired displays over wireless/virtual sinks.
 */
fun selectSecondaryDisplay(displays: List<DisplayDescriptor>, primaryDisplayId: Int): DisplayDescriptor? = displays
    .filter { display ->
        display.displayId != primaryDisplayId &&
            display.isPresentationCapable &&
            display.widthPx > 0 &&
            display.heightPx > 0
    }
    .minWithOrNull(
        compareBy<DisplayDescriptor> { isWirelessOrVirtualSecondaryDisplay(it) }
            .thenBy { it.displayId }
    )

/**
 * Resolves the dual-screen display topology, handling both normal hosting on [defaultDisplayId] and
 * inverted hosting where an OEM extended desktop launched the Activity on a presentation-capable
 * external display.
 */
fun resolveDualScreenTopology(
    displays: List<DisplayDescriptor>,
    primaryDisplayId: Int,
    defaultDisplayId: Int = 0
): DualScreenTopology {
    val directSecondary = selectSecondaryDisplay(displays, primaryDisplayId)
    val currentHost = if (directSecondary == null && primaryDisplayId != defaultDisplayId) {
        displays.firstOrNull { it.displayId == primaryDisplayId }
    } else {
        null
    }
    val defaultDisplay = if (currentHost != null) {
        displays.firstOrNull { it.displayId == defaultDisplayId }
    } else {
        null
    }
    val validInvertedPair = currentHost != null &&
        currentHost.isPresentationCapable &&
        currentHost.widthPx > 0 &&
        currentHost.heightPx > 0 &&
        defaultDisplay != null &&
        defaultDisplay.widthPx > 0 &&
        defaultDisplay.heightPx > 0
    return when {
        directSecondary != null -> DualScreenTopology(
            primaryDisplayId = primaryDisplayId,
            secondaryDescriptor = directSecondary,
            requiresHostRelocationToDefault = false
        )
        validInvertedPair -> DualScreenTopology(
            primaryDisplayId = primaryDisplayId,
            secondaryDescriptor = currentHost,
            requiresHostRelocationToDefault = true
        )
        else -> DualScreenTopology(primaryDisplayId = primaryDisplayId)
    }
}

/**
 * Returns whether [secondary] is the built-in 7.8" E-Ink secondary panel on an OKAY S5 Pro
 * (`EM_DK8932`), whose hardware orientation stays fixed while the primary LCD rotates via gravity.
 */
fun isS5ProSecondaryDisplay(
    secondary: DisplayDescriptor,
    manufacturer: String = currentHostDeviceFingerprint().manufacturer,
    model: String = currentHostDeviceFingerprint().model,
    device: String = currentHostDeviceFingerprint().device,
    product: String = currentHostDeviceFingerprint().product
): Boolean {
    val hostFingerprint = listOf(manufacturer, model, device, product)
        .joinToString(" ")
        .let(::asciiLowercase)
    if (S5_PRO_HOST_TOKENS.none { token -> hostFingerprint.contains(token) }) {
        return false
    }
    val tokenSet = normalizedDisplayTokens(secondary.name).toSet()
    val matchesS5ProSecondaryDimensions =
        (
            secondary.widthPx == S5_PRO_SECONDARY_WIDTH_PX &&
                secondary.heightPx == S5_PRO_SECONDARY_HEIGHT_PX
            ) ||
            (
                secondary.widthPx == S5_PRO_SECONDARY_HEIGHT_PX &&
                    secondary.heightPx == S5_PRO_SECONDARY_WIDTH_PX
                )
    return matchesS5ProSecondaryDimensions || "hdmi" in tokenSet
}

/**
 * Detects whether a secondary display in a dual-screen setup is an E-Ink panel (such as the OKAY S5 Pro's
 * secondary 1872x1404 HDMI E-Ink display or an external E-Ink monitor), while keeping single-screen LCD/AMOLED
 * hosts unaffected.
 */
fun isKnownHybridEinkSecondaryDisplay(
    secondary: DisplayDescriptor,
    manufacturer: String = currentHostDeviceFingerprint().manufacturer,
    model: String = currentHostDeviceFingerprint().model,
    device: String = currentHostDeviceFingerprint().device,
    product: String = currentHostDeviceFingerprint().product
): Boolean {
    val tokens = normalizedDisplayTokens(secondary.name)
    val phrase = tokens.joinToString(" ")
    if (tokens.any { it in EINK_DISPLAY_TOKENS } || EINK_DISPLAY_PHRASES.any { phrase.contains(it) }) {
        return true
    }

    return isS5ProSecondaryDisplay(
        secondary = secondary,
        manufacturer = manufacturer,
        model = model,
        device = device,
        product = product
    )
}

/**
 * Resolves the clockwise rotation in degrees applied to the secondary [android.app.Presentation]
 * root view.
 *
 * On OKAY S5 Pro, the primary LCD sits on the upper lid with gravity auto-rotation while the
 * secondary 7.8" E-Ink panel sits on the lower base at a fixed orientation:
 * - [DualScreenRole.TERMINAL_ON_PRIMARY]: normal posture (LCD terminal on top, E-Ink keyboard on
 *   bottom) -> `0f`.
 * - [DualScreenRole.TERMINAL_ON_SECONDARY]: swapped/flipped posture (E-Ink terminal on top, LCD
 *   keyboard on bottom auto-rotated 180° by gravity) -> `180f`.
 *
 * All other dual-screen devices remain at `0f`.
 */
fun resolveSecondaryDisplayRotationDegrees(
    secondary: DisplayDescriptor?,
    dualScreenRole: DualScreenRole,
    isS5ProSecondary: Boolean = secondary != null && isS5ProSecondaryDisplay(secondary)
): Float = if (secondary != null && isS5ProSecondary && dualScreenRole == DualScreenRole.TERMINAL_ON_SECONDARY) {
    S5_PRO_SWAPPED_ROTATION_DEGREES
} else {
    0f
}

/**
 * Returns whether dual-screen mode should be active given user settings and hardware display availability.
 * [DualScreenMode.AUTO] activates automatically on integrated/wired secondary panels while requiring
 * explicit opt-in ([DualScreenMode.ON]) for wireless or virtual displays.
 */
fun resolveDualScreenActive(settings: AppSettings, secondaryDisplay: DisplayDescriptor?): Boolean {
    if (secondaryDisplay == null) return false
    return when (settings.dualScreenMode) {
        DualScreenMode.AUTO -> !isWirelessOrVirtualSecondaryDisplay(secondaryDisplay)
        DualScreenMode.ON -> true
        DualScreenMode.OFF -> false
    }
}

/**
 * Resolves the shell visual theme used on the secondary presentation display.
 */
fun resolveSecondaryDisplayVisualTheme(settings: AppSettings, isHybridEinkSecondary: Boolean): DeckVisualTheme =
    when (settings.dualScreenSecondaryTheme) {
        DualScreenSecondaryTheme.FOLLOW_MAIN -> settings.visualTheme
        DualScreenSecondaryTheme.EINK_MONOCHROME -> DeckVisualTheme.EINK_MONOCHROME
        DualScreenSecondaryTheme.AUTO ->
            if (isHybridEinkSecondary) DeckVisualTheme.EINK_MONOCHROME else settings.visualTheme
    }

/**
 * Resolves the terminal palette used when rendering a terminal on the secondary presentation display.
 */
fun resolveSecondaryTerminalPaletteId(settings: AppSettings, isHybridEinkSecondary: Boolean): TerminalPaletteId {
    val secondaryTheme = resolveSecondaryDisplayVisualTheme(settings, isHybridEinkSecondary)
    return if (secondaryTheme == DeckVisualTheme.EINK_MONOCHROME) {
        if (settings.einkColorAccentEnabled) {
            TerminalPaletteId.EINK_KALEIDO
        } else {
            TerminalPaletteId.EINK_MONOCHROME
        }
    } else {
        settings.effectiveTerminalPaletteId()
    }
}

/**
 * Returns whether the secondary presentation should render a burn-in-protection OLED blackout
 * overlay when the host screensaver is active (suppressed on E-Ink secondary panels).
 */
fun resolveSecondaryScreensaverActive(secondaryVisualTheme: DeckVisualTheme, isScreensaverActive: Boolean): Boolean =
    !secondaryVisualTheme.isEink && isScreensaverActive

/**
 * Resolves the effective `(isEink, isKaleidoAccent)` terminal environment flags for shell sessions
 * so hybrid dual-screen E-Ink devices (like OKAY S5 Pro with terminal on Display 1) export
 * `DUOSHELL_EINK` / `LC_TERMINAL_PROFILE` without turning the primary color LCD monochrome.
 */
fun resolveEffectiveTerminalEinkProfile(
    settings: AppSettings,
    dualScreenActive: Boolean,
    isHybridEinkSecondary: Boolean
): Pair<Boolean, Boolean> {
    val terminalOnSecondary = dualScreenActive &&
        settings.dualScreenRole == DualScreenRole.TERMINAL_ON_SECONDARY
    if (!terminalOnSecondary) {
        return settings.isEinkTerminalActive() to settings.isKaleidoAccentActive()
    }
    val paletteId = resolveSecondaryTerminalPaletteId(settings, isHybridEinkSecondary)
    val isEink = paletteId == TerminalPaletteId.EINK_MONOCHROME ||
        paletteId == TerminalPaletteId.EINK_KALEIDO
    val isKaleido = paletteId == TerminalPaletteId.EINK_KALEIDO
    return isEink to isKaleido
}
