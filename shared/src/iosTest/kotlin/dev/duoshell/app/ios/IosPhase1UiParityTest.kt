/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ios

import dev.duoshell.app.platform.InMemorySettingsKeyValueStore
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.AppStringsZhTw
import dev.duoshell.app.ui.theme.IosCyberFonts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class IosPhase1UiParityTest {
    @Test
    fun mapIosConnectionStateHandlesAllStatesAndSandbox() {
        assertEquals(
            ConnectionState.CONNECTED to DisconnectReason.NONE,
            mapIosConnectionState(IosSshConnectionState.CONNECTED, hasProfile = true)
        )
        assertEquals(
            ConnectionState.CONNECTING to DisconnectReason.NONE,
            mapIosConnectionState(IosSshConnectionState.CONNECTING, hasProfile = true)
        )
        assertEquals(
            ConnectionState.ERROR to DisconnectReason.ABNORMAL_DROP,
            mapIosConnectionState(IosSshConnectionState.ERROR, hasProfile = false)
        )
        assertEquals(
            ConnectionState.DISCONNECTED to DisconnectReason.USER_EOF_EXIT,
            mapIosConnectionState(IosSshConnectionState.DISCONNECTED, hasProfile = true)
        )
        assertEquals(
            ConnectionState.SANDBOX to DisconnectReason.NONE,
            mapIosConnectionState(IosSshConnectionState.DISCONNECTED, hasProfile = false)
        )
    }

    @Test
    fun mapIosTabsToSessionItemsSetsSandboxOnlyForSingleLocalIdleTab() {
        val singleLocal = mapIosTabsToSessionItems(
            listOf(IosSessionTabSnapshot("t1", "Local Sandbox", null, IosSshConnectionState.DISCONNECTED, true, false))
        )
        assertTrue(singleLocal.single().isSandbox)
        assertEquals(ConnectionState.SANDBOX, singleLocal.single().connectionState)

        val multiLocal = mapIosTabsToSessionItems(
            listOf(
                IosSessionTabSnapshot("t1", "Local Sandbox", null, IosSshConnectionState.DISCONNECTED, true, false),
                IosSessionTabSnapshot("t2", "Local 1", null, IosSshConnectionState.DISCONNECTED, false, true)
            )
        )
        assertFalse(multiLocal[0].isSandbox)
        assertFalse(multiLocal[1].isSandbox)
        assertTrue(multiLocal[1].hasUnreadOutput)

        val erroredSingle = mapIosTabsToSessionItems(
            listOf(IosSessionTabSnapshot("t1", "host", null, IosSshConnectionState.ERROR, true, false))
        )
        assertFalse(erroredSingle.single().isSandbox)
        assertEquals(ConnectionState.ERROR, erroredSingle.single().connectionState)
    }

    @Test
    fun iosSettingsBridgeLocalizesThemesAndRoundTripsThemeAndLanguage() {
        val store = InMemorySettingsKeyValueStore()
        val repo = createIosAppSettingsRepository(store)

        val defaultThemes = allIosVisualThemes()
        assertEquals(4, defaultThemes.size)
        assertEquals(
            AppStringsEn.visualThemeLabel(DeckVisualTheme.NEON_LIQUID_GLASS),
            defaultThemes.first { it.theme == DeckVisualTheme.NEON_LIQUID_GLASS }.displayName
        )

        val zhCnThemes = allIosVisualThemesForLanguage(AppLanguage.ZH_CN, "en-US")
        assertEquals(
            AppStringsZhCn.visualThemeLabel(DeckVisualTheme.PAPER_PARCHMENT),
            zhCnThemes.first { it.theme == DeckVisualTheme.PAPER_PARCHMENT }.displayName
        )

        val zhTwThemes = allIosVisualThemesForLanguage(AppLanguage.FOLLOW_SYSTEM, "zh-Hant-HK")
        assertEquals(
            AppStringsZhTw.visualThemeLabel(DeckVisualTheme.EINK_MONOCHROME),
            zhTwThemes.first { it.theme == DeckVisualTheme.EINK_MONOCHROME }.displayName
        )

        setIosVisualTheme(repo, DeckVisualTheme.PAPER_PARCHMENT)
        assertEquals(DeckVisualTheme.PAPER_PARCHMENT, currentAppSettings(repo).visualTheme)
        assertTrue(isIosVisualThemeLight(DeckVisualTheme.PAPER_PARCHMENT))
        assertTrue(isIosVisualThemeLight(DeckVisualTheme.EINK_MONOCHROME))
        assertFalse(isIosVisualThemeLight(DeckVisualTheme.NEON_LIQUID_GLASS))
        assertNotEquals(
            iosThemeVoidBgArgb(DeckVisualTheme.EINK_MONOCHROME),
            iosThemeVoidBgArgb(DeckVisualTheme.NEON_LIQUID_GLASS)
        )

        setIosAppLanguage(repo, AppLanguage.ZH_TW)
        assertEquals(AppLanguage.ZH_TW, currentAppSettings(repo).appLanguage)
    }

    @Test
    fun iosCyberFontsEnsureLoadedIsIdempotentWithoutBundledFontCrash() = runTest {
        IosCyberFonts.ensureLoaded()
        val first = IosCyberFonts.fonts.value
        IosCyberFonts.ensureLoaded()
        val second = IosCyberFonts.fonts.value
        assertEquals(first, second)
    }
}
