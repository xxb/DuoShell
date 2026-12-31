/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoshell.app.platform.DuoShellPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ssh.EndpointParseResult
import dev.duoshell.app.ssh.SshVaultEntryKind
import dev.duoshell.app.ssh.isDuplicateFallbackEntry
import dev.duoshell.app.ssh.moveFallbackHost
import dev.duoshell.app.ssh.normalizeSavedFallbackHosts
import dev.duoshell.app.ssh.parseEndpointSpec
import dev.duoshell.app.ssh.parseOpenSshConfigPreview
import dev.duoshell.app.ssh.validatePrimaryPort
import dev.duoshell.app.ui.components.formatVaultEntryKindLabel
import dev.duoshell.app.ui.components.resolveSettingsHighlightedMatchup
import dev.duoshell.app.ui.components.resolveSettingsRotationSelection
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.i18n.AppStringsZhCn
import dev.duoshell.app.ui.i18n.AppStringsZhTw
import dev.duoshell.app.ui.settings.SettingsCategory
import dev.duoshell.app.ui.settings.SettingsDialogLayoutMode
import dev.duoshell.app.ui.settings.formatOneDecimal
import dev.duoshell.app.ui.settings.resolveHostManagerSizeFractions
import dev.duoshell.app.ui.settings.resolveSettingsDialogLayoutMode
import dev.duoshell.app.ui.settings.resolveSettingsDialogSizeFractions
import dev.duoshell.app.ui.settings.resolveVaultDialogSizeFractions
import dev.duoshell.app.ui.settings.visibleSettingsCategories
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedPhase3ModalsTest {
    @Test
    fun visibleSettingsCategoriesRespectPlatformCapabilities() {
        assertEquals(
            SettingsCategory.entries.toList(),
            visibleSettingsCategories(DuoShellPlatformCapabilities.AndroidDefault)
        )
        val iosCategories = visibleSettingsCategories(DuoShellPlatformCapabilities.IosDefault)
        assertFalse(SettingsCategory.BAY_THEATER in iosCategories)
        assertFalse(SettingsCategory.POWER in iosCategories)
        assertTrue(SettingsCategory.GENERAL in iosCategories)
        assertTrue(SettingsCategory.APPEARANCE in iosCategories)
        assertTrue(SettingsCategory.LAYOUT in iosCategories)
        assertTrue(SettingsCategory.IME in iosCategories)
        assertTrue(SettingsCategory.AUDIO_GESTURES in iosCategories)
    }

    @Test
    fun formatOneDecimalHandlesFiniteAndNonFiniteValues() {
        assertEquals("14.0", formatOneDecimal(14f))
        assertEquals("14.5", formatOneDecimal(14.5f))
        assertEquals("10.1", formatOneDecimal(10.06f))
        assertEquals("-2.3", formatOneDecimal(-2.34f))
        assertEquals("0.0", formatOneDecimal(Float.NaN))
    }

    @Test
    fun endpointAndFallbackHelpersWorkWithoutJvmLocale() {
        assertEquals(22, validatePrimaryPort(""))
        assertEquals(2222, validatePrimaryPort("2222"))
        assertNull(validatePrimaryPort("70000"))

        val ipv6 = parseEndpointSpec("[::1]:2200") as EndpointParseResult.Valid
        assertEquals("::1", ipv6.host)
        assertEquals(2200, ipv6.explicitPort)
        assertEquals("[::1]:2200", ipv6.normalizedSpec())

        assertTrue(isDuplicateFallbackEntry("Example.COM:22", "example.com", 22, emptyList()))
        assertFalse(isDuplicateFallbackEntry("backup.example.com", "example.com", 22, emptyList()))
        assertEquals(listOf("b", "a"), moveFallbackHost(listOf("a", "b"), 0, 1))
        assertEquals(
            listOf("backup.example.com", "[::1]:2200"),
            normalizeSavedFallbackHosts(listOf("backup.example.com", "", "[::1]:2200"))
        )
    }

    @Test
    fun openSshPreviewAndVaultLabelsCoverAllLanguages() {
        val preview = parseOpenSshConfigPreview(
            """
            Host *
                ServerAliveInterval 60
            Host devbox
                HostName 198.51.100.10
                User alice
                Port 2222
                IdentityFile ~/.ssh/id_ed25519
                ProxyJump bastion
            """.trimIndent()
        )
        assertEquals(1, preview.profiles.size)
        assertEquals("devbox", preview.profiles[0].alias)
        assertTrue(preview.warnings.any { it.contains("ProxyJump") })
        assertTrue(preview.warnings.any { it.contains("IdentityFile") })

        listOf(AppStringsEn, AppStringsZhCn, AppStringsZhTw).forEach { strings ->
            SshVaultEntryKind.entries.forEach { kind ->
                assertTrue(formatVaultEntryKindLabel(kind, strings).isNotBlank())
            }
        }
    }

    @Test
    fun theaterRotationHelpersAndModalBreakpointsMatchContract() {
        val rotating = AppSettings(
            theaterMatchup = TheaterMatchup.GUAN_YU_VS_QIN_QIONG,
            theaterRotationMode = TheaterRotationMode.ALL
        )
        assertEquals(
            TheaterMatchup.CYBER_BONGO_CAT,
            resolveSettingsHighlightedMatchup(rotating, TheaterMatchup.CYBER_BONGO_CAT)
        )
        val pinned = resolveSettingsRotationSelection(rotating, TheaterRotationMode.OFF, TheaterMatchup.CYBER_BONGO_CAT)
        assertEquals(TheaterMatchup.CYBER_BONGO_CAT, pinned.theaterMatchup)
        assertEquals(TheaterRotationMode.OFF, pinned.theaterRotationMode)

        assertEquals(SettingsDialogLayoutMode.NARROW_DRILLDOWN, resolveSettingsDialogLayoutMode(400f))
        assertEquals(SettingsDialogLayoutMode.WIDE_SPLIT, resolveSettingsDialogLayoutMode(800f))
        assertEquals(0.95f to 0.92f, resolveSettingsDialogSizeFractions(SettingsDialogLayoutMode.NARROW_DRILLDOWN))
        assertEquals(0.72f to 0.88f, resolveHostManagerSizeFractions(800f))
        assertEquals(0.95f to 0.90f, resolveVaultDialogSizeFractions(400f, 0.70f, 0.80f))
        assertFalse(resolveHostEditorPairFields(380f))
        assertTrue(resolveHostEditorPairFields(520f))
    }
}
