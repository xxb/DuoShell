/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.core.model.QuickPin
import dev.duoime.embed.platformLocaleForTag
import dev.duoime.ui.theme.DuoThemePreset
import dev.duoshell.app.ime.duo.DuoShellDuoThemeMapper
import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ui.components.DeckQuickMenuCallbacks
import dev.duoshell.app.ui.components.buildQuickMenuToolEntries
import dev.duoshell.app.ui.components.resolveTerminalConnectionBannerSpec
import dev.duoshell.app.ui.dock.DockButtonStyleEnv
import dev.duoshell.app.ui.dock.SharedDockToolCallbacks
import dev.duoshell.app.ui.dock.SharedDockToolState
import dev.duoshell.app.ui.dock.buildStreamlinedDockButtonSpecs
import dev.duoshell.app.ui.dock.resolveNextCloseArmedSessionId
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.AppStringsZhTw
import dev.duoshell.app.ui.i18n.resolveAppStringsForTag
import dev.duoshell.app.ui.i18n.resolveEffectiveLocaleTag
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedUiPhase1Test {
    @Test
    fun themeSurfaceTokensCoverAllFourThemes() {
        val neon = themeSurfaceTokens(DeckVisualTheme.NEON_LIQUID_GLASS)
        val charcoal = themeSurfaceTokens(DeckVisualTheme.CLASSIC_CHARCOAL)
        val parchment = themeSurfaceTokens(DeckVisualTheme.PAPER_PARCHMENT)
        val eink = themeSurfaceTokens(DeckVisualTheme.EINK_MONOCHROME)

        assertFalse(neon.isLight)
        assertEquals(NeonGlassColors.NeonCyan, neon.primaryAccent)
        assertFalse(charcoal.isLight)
        assertTrue(parchment.isLight)
        assertTrue(eink.isLight)
        assertEquals(EinkMonochromeColors.PureWhite, eink.voidBg)
        assertEquals(EinkMonochromeColors.PureBlack, eink.primaryAccent)
    }

    @Test
    fun duoThemeMapperBuildsChromePolicyWithLocaleAndCustomPins() {
        val locale = platformLocaleForTag("zh-TW")
        val customPins = listOf(QuickPin.SKETCH, QuickPin.SCHEME_SWITCH)
        val einkPolicy = DuoShellDuoThemeMapper.buildChromePolicy(
            visualTheme = DeckVisualTheme.EINK_MONOCHROME,
            einkKaleidoAccent = false,
            uiLocale = locale,
            pins = customPins
        )
        assertEquals(DuoThemePreset.EINK, einkPolicy.themePreset)
        assertEquals(locale, einkPolicy.uiLocale)
        assertEquals(customPins, einkPolicy.pins)
        assertNotNull(einkPolicy.candidatePaging)

        val parchmentPolicy = DuoShellDuoThemeMapper.buildChromePolicy(
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT,
            uiLocale = platformLocaleForTag("en")
        )
        assertEquals(DuoThemePreset.LIGHT, parchmentPolicy.themePreset)
        assertEquals(DuoShellDuoThemeMapper.INTEGRATED_TOOLBAR_PINS, parchmentPolicy.pins)

        val neonPolicy = DuoShellDuoThemeMapper.buildChromePolicy(visualTheme = DeckVisualTheme.NEON_LIQUID_GLASS)
        assertEquals(DuoThemePreset.DARK, neonPolicy.themePreset)
        assertEquals(0f, assertNotNull(neonPolicy.colors).keyboardBackground.alpha)
    }

    @Test
    fun appStringsAndLocaleTagResolveCorrectly() {
        assertEquals(AppStringsZhCn, resolveAppStringsForTag(AppLanguage.FOLLOW_SYSTEM, "zh-Hans-CN"))
        assertEquals(AppStringsZhTw, resolveAppStringsForTag(AppLanguage.FOLLOW_SYSTEM, "zh-Hant-HK"))
        assertEquals(AppStringsZhTw, resolveAppStringsForTag(AppLanguage.FOLLOW_SYSTEM, "zh-TW"))
        assertEquals(AppStringsEn, resolveAppStringsForTag(AppLanguage.FOLLOW_SYSTEM, "en-US"))
        assertEquals(AppStringsEn, resolveAppStringsForTag(AppLanguage.FOLLOW_SYSTEM, "ja-JP"))

        assertEquals("zh-CN", resolveEffectiveLocaleTag(AppLanguage.ZH_CN, "en-US"))
        assertEquals("zh-TW", resolveEffectiveLocaleTag(AppLanguage.ZH_TW, "zh-CN"))
        assertEquals("en", resolveEffectiveLocaleTag(AppLanguage.EN, "zh-TW"))
    }

    @Test
    fun closeArmAndConnectionBannerStateTransitions() {
        assertNull(resolveNextCloseArmedSessionId(null, "sandbox", isSandbox = true, isLongPress = true))
        assertEquals("tab-1", resolveNextCloseArmedSessionId(null, "tab-1", isSandbox = false, isLongPress = true))
        assertNull(resolveNextCloseArmedSessionId("tab-1", "tab-1", isSandbox = false, isLongPress = true))
        assertNull(resolveNextCloseArmedSessionId("tab-1", "tab-2", isSandbox = false, isLongPress = false))

        assertNull(
            resolveTerminalConnectionBannerSpec(
                isSandbox = true,
                connectionState = ConnectionState.ERROR,
                disconnectReason = DisconnectReason.ABNORMAL_DROP,
                bannerMessage = "err",
                bannerDismissed = false,
                strings = AppStringsEn
            )
        )
        assertNull(
            resolveTerminalConnectionBannerSpec(
                isSandbox = false,
                connectionState = ConnectionState.CONNECTED,
                disconnectReason = DisconnectReason.NONE,
                bannerMessage = null,
                bannerDismissed = false,
                strings = AppStringsEn
            )
        )
        assertNull(
            resolveTerminalConnectionBannerSpec(
                isSandbox = false,
                connectionState = ConnectionState.ERROR,
                disconnectReason = DisconnectReason.ABNORMAL_DROP,
                bannerMessage = "boom",
                bannerDismissed = true,
                strings = AppStringsEn
            )
        )

        val errorBanner = resolveTerminalConnectionBannerSpec(
            isSandbox = false,
            connectionState = ConnectionState.ERROR,
            disconnectReason = DisconnectReason.ABNORMAL_DROP,
            bannerMessage = "Auth failed",
            bannerDismissed = false,
            strings = AppStringsEn
        )
        assertNotNull(errorBanner)
        assertTrue(errorBanner.showRetry)
        assertFalse(errorBanner.isReconnecting)
        assertEquals("Auth failed", errorBanner.message)

        val reconnectBanner = resolveTerminalConnectionBannerSpec(
            isSandbox = false,
            connectionState = ConnectionState.CONNECTING,
            disconnectReason = DisconnectReason.ABNORMAL_DROP,
            bannerMessage = null,
            bannerDismissed = false,
            strings = AppStringsEn
        )
        assertNotNull(reconnectBanner)
        assertFalse(reconnectBanner.showRetry)
        assertTrue(reconnectBanner.isReconnecting)
    }

    @Test
    fun dockAndQuickMenuGateByPlatformCapabilities() {
        val tokens = themeSurfaceTokens(DeckVisualTheme.NEON_LIQUID_GLASS)
        val callbacks = SharedDockToolCallbacks(
            onOpenHosts = {},
            onOpenSettings = {},
            onHideKeyboard = {}
        )
        val toolState = SharedDockToolState(layoutUnlocked = false)

        val androidButtons = buildStreamlinedDockButtonSpecs(
            isCompactWidth = false,
            dockState = toolState,
            callbacks = callbacks,
            env = DockButtonStyleEnv(tokens, AppStringsEn, capabilities = DuoShellPlatformCapabilities.AndroidDefault)
        ).map { it.label }
        assertTrue("📖" in androidButtons)
        assertTrue("🎙" in androidButtons)
        assertTrue("⌄" in androidButtons)
        assertTrue("≡" in androidButtons)

        val iosButtons = buildStreamlinedDockButtonSpecs(
            isCompactWidth = false,
            dockState = toolState,
            callbacks = callbacks,
            env = DockButtonStyleEnv(tokens, AppStringsEn, capabilities = DuoShellPlatformCapabilities.IosDefault)
        ).map { it.label }
        assertFalse("📖" in iosButtons)
        assertFalse("🎙" in iosButtons)
        assertTrue("⌄" in iosButtons)
        assertTrue("⚙" in iosButtons)
        assertTrue("≡" in iosButtons)

        val quickMenuCallbacks = DeckQuickMenuCallbacks(
            onSelectLayoutStyle = {},
            onToggleAuxCollapsed = {},
            onTogglePinTool = {},
            onToggleLayoutLock = {},
            onCycleHandMode = {},
            onEnterScreensaver = {},
            onOpenSshSync = {},
            onOpenSettings = {},
            onDismiss = {}
        )
        val androidEntries = buildQuickMenuToolEntries(
            settings = AppSettings(),
            sshSyncAvailable = false,
            strings = AppStringsEn,
            callbacks = quickMenuCallbacks,
            capabilities = DuoShellPlatformCapabilities.AndroidDefault
        )
        assertTrue(androidEntries.size >= 4)

        val iosEntries = buildQuickMenuToolEntries(
            settings = AppSettings(),
            sshSyncAvailable = false,
            strings = AppStringsEn,
            callbacks = quickMenuCallbacks,
            capabilities = DuoShellPlatformCapabilities.IosDefault
        )
        assertEquals(
            listOf(
                DockToolAction.LAYOUT_LOCK,
                DockToolAction.HAND_MODE,
                DockToolAction.SCREENSAVER,
                DockToolAction.SETTINGS
            ),
            iosEntries.map { it.action }
        )

        val androidCaps = DuoShellPlatformCapabilities.AndroidDefault
        assertTrue(androidCaps.supportsScreenOrientationLock)
        assertTrue(androidCaps.supportsRemoteMicForwarding)
        assertTrue(androidCaps.supportsCustomKeySoundSynthesis)
        assertTrue(androidCaps.supportsModuleBay)
        assertTrue(androidCaps.supportsGamepadStickRadar)
        assertEquals(dev.duoshell.app.settings.DeckBayModule.entries.toSet(), androidCaps.supportedBayModules)

        val iosCaps = DuoShellPlatformCapabilities.IosDefault
        assertFalse(iosCaps.supportsScreenOrientationLock)
        assertFalse(iosCaps.supportsRemoteMicForwarding)
        assertFalse(iosCaps.supportsCustomKeySoundSynthesis)
        assertTrue(iosCaps.supportsModuleBay)
        assertTrue(iosCaps.supportsOledScreensaver)
        assertFalse(iosCaps.supportsGamepadStickRadar)
        assertTrue(iosCaps.supportsHardwareKeyboardAutoHide)
        assertEquals(
            setOf(
                dev.duoshell.app.settings.DeckBayModule.NONE,
                dev.duoshell.app.settings.DeckBayModule.WHITEBOARD,
                dev.duoshell.app.settings.DeckBayModule.TRACKPAD,
                dev.duoshell.app.settings.DeckBayModule.QUICK_SHELF,
                dev.duoshell.app.settings.DeckBayModule.THEATER
            ),
            iosCaps.supportedBayModules
        )
    }
}
