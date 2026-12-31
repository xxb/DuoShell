/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.i18n

import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.KeyInstrumentZone
import dev.duoshell.app.feedback.KeySoundStyle
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.BackgroundPowerMode
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.DualScreenMode
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.settings.DualScreenSecondaryTheme
import dev.duoshell.app.settings.OledScreensaverBrightnessPreset
import dev.duoshell.app.settings.ScreenOrientationMode
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.settings.TerminalColorScheme
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.settings.resolveEffectiveLanguage
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ssh.EndpointErrorKind
import dev.duoshell.app.ssh.SshVaultEntryKind
import dev.duoshell.app.ui.DeckViewportMetrics
import dev.duoshell.app.ui.components.BattleIntensity
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.ScreensaverStatusInput
import dev.duoshell.app.ui.components.SketchStatusCode
import dev.duoshell.app.ui.components.buildScreensaverStatusLines
import dev.duoshell.app.ui.components.formatScreensaverHudModel
import dev.duoshell.app.ui.components.formatTelemetryErrorMessage
import dev.duoshell.app.ui.components.formatVaultEntryKindLabel
import dev.duoshell.app.ui.components.resolveConnectionStateLabel
import dev.duoshell.app.ui.components.resolveKeyDisplayLabel
import dev.duoshell.app.ui.components.resolveKeyHintLabel
import dev.duoshell.app.ui.resolveConnectionStatusLabel
import dev.duoshell.app.ui.resolveDeckStretchSummary
import dev.duoshell.app.ui.resolveTerminalConnectionBannerSpec
import dev.duoshell.app.ui.voice.VoiceHintKind
import dev.duoshell.terminal.TerminalPaletteId
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeoutException
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStringsAndSettingsLocalizationTest {

    @Test
    fun `resolveEffectiveLanguage resolves FOLLOW_SYSTEM across CN TW HK MO Hant Hans and fallback locales`() {
        val simplifiedLocales = listOf(
            Locale.forLanguageTag("zh-CN"),
            Locale.forLanguageTag("zh-SG"),
            Locale.forLanguageTag("zh-Hans"),
            Locale.forLanguageTag("zh-Hans-HK"),
            Locale.forLanguageTag("zh")
        )
        simplifiedLocales.forEach { loc ->
            assertEquals(
                "Expected ZH_CN for ${loc.toLanguageTag()}",
                AppLanguage.ZH_CN,
                resolveEffectiveLanguage(AppLanguage.FOLLOW_SYSTEM, loc)
            )
        }

        val traditionalLocales = listOf(
            Locale.forLanguageTag("zh-TW"),
            Locale.forLanguageTag("zh-HK"),
            Locale.forLanguageTag("zh-MO"),
            Locale.forLanguageTag("zh-Hant"),
            Locale.forLanguageTag("zh-Hant-CN")
        )
        traditionalLocales.forEach { loc ->
            assertEquals(
                "Expected ZH_TW for ${loc.toLanguageTag()}",
                AppLanguage.ZH_TW,
                resolveEffectiveLanguage(AppLanguage.FOLLOW_SYSTEM, loc)
            )
        }

        val otherLocales = listOf(
            Locale.US,
            Locale.UK,
            Locale.JAPAN,
            Locale.forLanguageTag("ko-KR"),
            Locale.ROOT
        )
        otherLocales.forEach { loc ->
            assertEquals(
                "Expected EN for ${loc.toLanguageTag()}",
                AppLanguage.EN,
                resolveEffectiveLanguage(AppLanguage.FOLLOW_SYSTEM, loc)
            )
        }
    }

    @Test
    fun `explicit AppLanguage overrides system locale and AppStrings resolution matches`() {
        val twLocale = Locale.forLanguageTag("zh-TW")
        val enLocale = Locale.US
        assertEquals(AppLanguage.ZH_CN, resolveEffectiveLanguage(AppLanguage.ZH_CN, twLocale))
        assertEquals(AppLanguage.ZH_TW, resolveEffectiveLanguage(AppLanguage.ZH_TW, enLocale))
        assertEquals(AppLanguage.EN, resolveEffectiveLanguage(AppLanguage.EN, Locale.SIMPLIFIED_CHINESE))

        assertEquals(AppLanguage.ZH_CN, resolveAppStrings(AppLanguage.ZH_CN, enLocale).effectiveLanguage)
        assertEquals(AppLanguage.ZH_TW, resolveAppStrings(AppLanguage.ZH_TW, enLocale).effectiveLanguage)
        assertEquals(AppLanguage.EN, resolveAppStrings(AppLanguage.EN, Locale.SIMPLIFIED_CHINESE).effectiveLanguage)
        assertEquals(AppLanguage.ZH_TW, resolveAppStrings(AppLanguage.FOLLOW_SYSTEM, twLocale).effectiveLanguage)
    }

    @Test
    fun `AppSettings preserves appLanguage across serialization legacy decode and resetDialogDefaults`() {
        val legacyJson = """{"visualTheme":"EINK_MONOCHROME","handMode":"RIGHT_ONE_HANDED"}"""
        val decodedLegacy = SettingsJson.decodeFromString<AppSettings>(legacyJson)
        assertEquals(AppLanguage.FOLLOW_SYSTEM, decodedLegacy.appLanguage)

        val custom = AppSettings(
            appLanguage = AppLanguage.ZH_TW,
            visualTheme = DeckVisualTheme.PAPER_PARCHMENT,
            terminalFontSizeSp = 22f
        )
        val encoded = SettingsJson.encodeToString(custom)
        val roundTripped = SettingsJson.decodeFromString<AppSettings>(encoded)
        assertEquals(AppLanguage.ZH_TW, roundTripped.appLanguage)

        val reset = custom.resetDialogDefaults()
        assertEquals(AppLanguage.ZH_TW, reset.appLanguage)
        assertEquals(AppSettings().terminalFontSizeSp, reset.terminalFontSizeSp, 0.01f)
    }

    @Test
    fun `all three AppStrings tables cover every enum entry and string property with non-blank text`() {
        val tables = listOf(AppStringsZhCn, AppStringsZhTw, AppStringsEn)
        tables.forEach { table ->
            val tag = table.effectiveLanguage.name
            assertStringGettersNonBlank(tag, "common", CommonStrings::class.java, table.common)
            assertStringGettersNonBlank(tag, "settings", SettingsStrings::class.java, table.settings)
            assertStringGettersNonBlank(tag, "ssh", SshStrings::class.java, table.ssh)
            assertStringGettersNonBlank(tag, "deck", DeckUiStrings::class.java, table.deck)
            assertStringGettersNonBlank(tag, "overlays", OverlayStrings::class.java, table.overlays)
            assertEnumMapsComplete(tag, table.enums)
        }
    }

    @Test
    fun `english string table contains zero CJK Han characters across UI text and enums`() {
        val hanRegex = Regex("[\\u4e00-\\u9fff]")
        val getters = listOf(
            "common" to collectStringGetters(CommonStrings::class.java, AppStringsEn.common),
            "settings" to collectStringGetters(SettingsStrings::class.java, AppStringsEn.settings),
            "ssh" to collectStringGetters(SshStrings::class.java, AppStringsEn.ssh),
            "deck" to collectStringGetters(DeckUiStrings::class.java, AppStringsEn.deck),
            "overlays" to collectStringGetters(OverlayStrings::class.java, AppStringsEn.overlays)
        )
        getters.forEach { (group, entries) ->
            entries.forEach { (prop, value) ->
                assertFalse(
                    "Unexpected CJK char in AppStringsEn.$group.$prop = '$value'",
                    hanRegex.containsMatchIn(value)
                )
            }
        }
        collectAllEnumMapValues(AppStringsEn.enums)
            .filterNot { (key, _) -> key.startsWith("appLanguages[ZH_") }
            .forEach { (key, value) ->
                assertFalse(
                    "Unexpected CJK char in AppStringsEn.enums.$key = '$value'",
                    hanRegex.containsMatchIn(value)
                )
            }
        assertEquals("简体中文", AppStringsEn.appLanguageLabel(AppLanguage.ZH_CN))
        assertEquals("繁體中文", AppStringsEn.appLanguageLabel(AppLanguage.ZH_TW))
    }

    @Test
    fun `simplified and traditional tables remain script-pure on core UI vocabulary`() {
        val zhCnSample = (
            collectStringGetters(SettingsStrings::class.java, AppStringsZhCn.settings)
                .filterKeys { it != "LanguageSectionDesc" }.values +
                collectStringGetters(SshStrings::class.java, AppStringsZhCn.ssh).values +
                collectStringGetters(OverlayStrings::class.java, AppStringsZhCn.overlays).values
            ).joinToString("\n")
        val traditionalOnlyMarkers = listOf("語言", "繁體", "預設", "設定", "恢復", "連線", "金鑰", "密碼", "關閉", "顯示")
        traditionalOnlyMarkers.forEach { marker ->
            assertFalse("Unexpected Traditional marker '$marker' in ZH_CN", zhCnSample.contains(marker))
        }

        val zhTwSample = (
            collectStringGetters(SettingsStrings::class.java, AppStringsZhTw.settings)
                .filterKeys { it != "LanguageSectionDesc" }.values +
                collectStringGetters(SshStrings::class.java, AppStringsZhTw.ssh).values +
                collectStringGetters(OverlayStrings::class.java, AppStringsZhTw.overlays).values
            ).joinToString("\n")
        val simplifiedOnlyMarkers = listOf("语言", "简体", "默认", "设置", "恢复", "连接", "密钥", "关闭", "显示", "编辑")
        simplifiedOnlyMarkers.forEach { marker ->
            assertFalse("Unexpected Simplified marker '$marker' in ZH_TW", zhTwSample.contains(marker))
        }
    }

    @Test
    fun `localized formatting helpers and key labels behave consistently across languages`() {
        val cn = AppStringsZhCn
        val tw = AppStringsZhTw
        val en = AppStringsEn

        assertEquals("全拼·繁", cn.localizeChineseBadge("全拼·繁"))
        assertEquals("九宮·繁", tw.localizeChineseBadge("九宫·繁"))
        assertEquals("QP·T", en.localizeChineseBadge("全拼·繁"))
        assertEquals("/@", en.localizeChineseBadge("/@"))

        assertEquals(
            "Seg",
            en.localizeKeyDisplayLabel(
                KeySpec(label = "/", action = "T9_KEY_1"),
                ModifierIndicatorState(isChineseMode = true, hasChinesePreEdit = true),
                false
            )
        )
        assertEquals(
            "Paste",
            en.localizeKeyDisplayLabel(
                KeySpec(label = "粘贴", action = "PASTE_CLIPBOARD"),
                ModifierIndicatorState(),
                false
            )
        )
        assertEquals(
            "Sym",
            en.localizeKeyDisplayLabel(
                KeySpec(label = "符号", action = "OPEN_T9_SYMBOL_PANEL"),
                ModifierIndicatorState(),
                false
            )
        )
        assertEquals(
            "Back",
            en.localizeKeyDisplayLabel(
                KeySpec(label = "返回", action = "CLOSE_T9_SUBPANEL"),
                ModifierIndicatorState(),
                false
            )
        )
        assertEquals("QP/XH", en.localizeKeyFlickLabel("全/雙"))
        assertEquals("S/T", en.localizeKeyFlickLabel("简/繁"))
        assertEquals("Clr", en.localizeKeyFlickLabel("重输"))
        assertEquals(
            "F/Sym",
            en.localizeKeySubLabel(KeySpec(label = "Fn", subLabel = "F/符", action = "TOGGLE_FN"))
        )
        assertEquals(
            "上翻",
            cn.localizeKeySubLabel(KeySpec(label = "PgUp", subLabel = "上翻", action = "SPECIAL:PAGE_UP"))
        )
        assertEquals(
            "上翻",
            tw.localizeKeySubLabel(KeySpec(label = "PgUp", subLabel = "上翻", action = "SPECIAL:PAGE_UP"))
        )
        assertEquals(
            "Up",
            en.localizeKeySubLabel(KeySpec(label = "PgUp", subLabel = "上翻", action = "SPECIAL:PAGE_UP"))
        )
        assertEquals(
            "下翻",
            cn.localizeKeySubLabel(KeySpec(label = "PgDn", subLabel = "下翻", action = "SPECIAL:PAGE_DOWN"))
        )
        assertEquals(
            "下翻",
            tw.localizeKeySubLabel(KeySpec(label = "PgDn", subLabel = "下翻", action = "SPECIAL:PAGE_DOWN"))
        )
        assertEquals(
            "Down",
            en.localizeKeySubLabel(KeySpec(label = "PgDn", subLabel = "下翻", action = "SPECIAL:PAGE_DOWN"))
        )

        assertEquals("1/5 · 20%", en.formatReaderPageProgress(1, 5, 20, isCompact = true))
        assertTrue(en.formatReaderPageProgress(1, 5, 20, isCompact = false).contains("Page 1 / 5"))
        assertTrue(cn.formatReaderPageProgress(1, 5, 20, isCompact = false).contains("第 1 / 5 页"))
        assertTrue(tw.formatReaderPageProgress(1, 5, 20, isCompact = false).contains("第 1 / 5 頁"))

        assertEquals("^R Hist", en.quickShelfCapsuleLabel("ctrl_r_history", "x"))
        assertEquals("", en.voiceHintMessage(VoiceHintKind.NONE))
        assertTrue(en.voiceHintMessage(VoiceHintKind.LISTENING).isNotBlank())
        assertTrue(en.voiceHintMessage(VoiceHintKind.SPEAK_NOW).isNotBlank())
        assertTrue(en.voiceHintMessage(VoiceHintKind.SERVICE_UNAVAILABLE).isNotBlank())
    }

    @Test
    fun `pane and overlay pure helpers format localized strings when AppStrings passed while preserving defaults`() {
        val metrics = DeckViewportMetrics(
            screenWidthDp = 1506f,
            screenHeightDp = 904f,
            containerWidthPx = 3012,
            containerHeightPx = 1808,
            splitterTotalDp = 2f,
            singleSplitterDp = 1f,
            effectiveLeftWidthDp = 240f,
            effectiveRightWidthDp = 240f,
            effectiveSideRailWidthDp = 44f,
            canExpandSideRail = true,
            effectiveOneHandedWidthDp = 260f,
            effectiveBottomDockHeightDp = 104f,
            effectiveBottomPaddingDp = 0f,
            effectiveKeypadHeightDp = 300f,
            isSideRailExpanded = true,
            oneHandedSplitterTotalDp = 1f
        )
        val splitSummaryEn = resolveDeckStretchSummary(
            settings = AppSettings(handMode = DeckHandMode.SPLIT),
            imeMode = LiteSchemaMode.QUANPIN,
            fnActive = false,
            metrics = metrics,
            strings = AppStringsEn
        )
        assertEquals("Deck 240/240dp", splitSummaryEn)
        assertTrue(
            resolveDeckStretchSummary(
                settings = AppSettings(handMode = DeckHandMode.LEFT_ONE_HANDED, oneHandedChineseT9Enabled = true),
                imeMode = LiteSchemaMode.T9_PINYIN,
                fnActive = false,
                metrics = metrics,
                strings = AppStringsZhTw
            ).contains("九宮 5×4")
        )

        assertEquals(
            "SANDBOX",
            resolveConnectionStatusLabel(ConnectionState.SANDBOX, DisconnectReason.NONE, AppStringsEn)
        )
        assertEquals(
            "沙盒",
            resolveConnectionStatusLabel(ConnectionState.SANDBOX, DisconnectReason.NONE, AppStringsZhCn)
        )

        val enBanner = resolveTerminalConnectionBannerSpec(
            isSandbox = false,
            connectionState = ConnectionState.CONNECTING,
            disconnectReason = DisconnectReason.ABNORMAL_DROP,
            bannerMessage = null,
            bannerDismissed = false,
            strings = AppStringsEn
        )
        assertEquals("Auto-reconnecting...", enBanner?.message)

        assertEquals(
            "Timed out",
            formatTelemetryErrorMessage(TimeoutException(), ConnectionState.CONNECTED, AppStringsEn)
        )
        assertEquals("Connected", resolveConnectionStateLabel(ConnectionState.CONNECTED, AppStringsEn))

        val enStatus = buildScreensaverStatusLines(
            ScreensaverStatusInput("12:00", "prod", ConnectionState.CONNECTED, 5_000L, 10_000L),
            AppStringsEn
        )
        val enHud = formatScreensaverHudModel("12:00", "prod", ConnectionState.CONNECTED, enStatus, AppStringsEn)
        assertEquals("12:00 · prod (Connected)", enStatus.primaryLine)
        assertEquals("✓ Terminal idle 5s", enHud.activityLine)

        val cnKeyLabel =
            resolveKeyDisplayLabel(
                KeySpec(label = "中/英", action = "TOGGLE_LANG"),
                ModifierIndicatorState(isChineseMode = true),
                false,
                AppStringsEn
            )
        assertEquals("CN", cnKeyLabel)
        assertEquals(
            "QP",
            resolveKeyHintLabel(
                KeySpec(label = "中/英", action = "TOGGLE_LANG"),
                ModifierIndicatorState(chineseBadge = "全拼"),
                false,
                AppStringsEn
            )
        )
        assertEquals(
            "QP",
            resolveKeyHintLabel(
                KeySpec(label = "中/英", action = "TOGGLE_LANG"),
                ModifierIndicatorState(chineseBadge = "全拼·繁", isTraditionalChinese = true),
                false,
                AppStringsEn
            )
        )
        assertEquals(
            "全拼",
            resolveKeyHintLabel(
                KeySpec(label = "中/英", action = "TOGGLE_LANG"),
                ModifierIndicatorState(chineseBadge = "全拼·繁", isTraditionalChinese = true),
                false,
                AppStringsZhCn
            )
        )
        assertEquals(
            "小鶴",
            resolveKeyHintLabel(
                KeySpec(label = "中/英", action = "TOGGLE_LANG"),
                ModifierIndicatorState(chineseBadge = "小鶴·繁", isTraditionalChinese = true),
                false,
                AppStringsZhTw
            )
        )
        assertEquals(
            "/@",
            resolveKeyHintLabel(
                KeySpec(label = "中/英", action = "TOGGLE_LANG"),
                ModifierIndicatorState(chineseBadge = "/@", isTraditionalChinese = true),
                false,
                AppStringsEn
            )
        )
        assertEquals("再按一次发送 ESC", AppStringsZhCn.deck.gamepadArmEscHint)
        assertEquals("再按一次发送 Ctrl+C", AppStringsZhCn.deck.gamepadArmCtrlCHint)
        assertEquals("再按一次发送 Ctrl+D", AppStringsZhCn.deck.gamepadArmCtrlDHint)
        assertEquals("再按一次送出 ESC", AppStringsZhTw.deck.gamepadArmEscHint)
        assertEquals("再按一次送出 Ctrl+C", AppStringsZhTw.deck.gamepadArmCtrlCHint)
        assertEquals("再按一次送出 Ctrl+D", AppStringsZhTw.deck.gamepadArmCtrlDHint)
        assertEquals("Press again to send ESC", AppStringsEn.deck.gamepadArmEscHint)
        assertEquals("Press again to send Ctrl+C", AppStringsEn.deck.gamepadArmCtrlCHint)
        assertEquals("Press again to send Ctrl+D", AppStringsEn.deck.gamepadArmCtrlDHint)
    }

    @Test
    fun `kaleido color accent labels and palette names are localized across all three languages`() {
        assertEquals("墨水屏 Kaleido 彩墨点缀", AppStringsZhCn.terminalPaletteDisplayName(TerminalPaletteId.EINK_KALEIDO))
        assertEquals("墨水屏 Kaleido 彩墨點綴", AppStringsZhTw.terminalPaletteDisplayName(TerminalPaletteId.EINK_KALEIDO))
        assertEquals("E-Ink Kaleido Accent", AppStringsEn.terminalPaletteDisplayName(TerminalPaletteId.EINK_KALEIDO))

        assertEquals("◈ 彩墨", AppStringsZhCn.overlays.readerKaleidoActiveLabel)
        assertEquals("彩墨", AppStringsZhTw.overlays.readerKaleidoIdleLabel)
        assertEquals("◈ Kaleido", AppStringsEn.overlays.readerKaleidoActiveLabel)
        assertEquals("Kaleido", AppStringsEn.overlays.readerKaleidoIdleLabel)

        assertTrue(AppStringsZhCn.settings.kaleidoAccentTitle.contains("彩墨"))
        assertTrue(AppStringsZhTw.settings.kaleidoAccentTitle.contains("點綴"))
        assertTrue(AppStringsEn.settings.kaleidoAccentTitle.contains("Kaleido"))

        assertEquals("跟随系统", AppStringsZhCn.screenOrientationModeLabel(ScreenOrientationMode.FOLLOW_SYSTEM))
        assertEquals("锁定横屏", AppStringsZhCn.screenOrientationModeLabel(ScreenOrientationMode.LOCK_LANDSCAPE))
        assertEquals("锁定竖屏", AppStringsZhCn.screenOrientationModeLabel(ScreenOrientationMode.LOCK_PORTRAIT))

        assertEquals("跟隨系統", AppStringsZhTw.screenOrientationModeLabel(ScreenOrientationMode.FOLLOW_SYSTEM))
        assertEquals("鎖定橫向", AppStringsZhTw.screenOrientationModeLabel(ScreenOrientationMode.LOCK_LANDSCAPE))
        assertEquals("鎖定直向", AppStringsZhTw.screenOrientationModeLabel(ScreenOrientationMode.LOCK_PORTRAIT))

        assertEquals("Follow System", AppStringsEn.screenOrientationModeLabel(ScreenOrientationMode.FOLLOW_SYSTEM))
        assertEquals("Lock Landscape", AppStringsEn.screenOrientationModeLabel(ScreenOrientationMode.LOCK_LANDSCAPE))
        assertEquals("Lock Portrait", AppStringsEn.screenOrientationModeLabel(ScreenOrientationMode.LOCK_PORTRAIT))
    }

    @Test
    fun `no 11_2 device-specific copy remains in app main sources or assets`() {
        val projectRoot = resolveProjectRoot()
        val sourceDirs = listOf(
            File(projectRoot, "app/src/main"),
            File(projectRoot, "shared/src/commonMain")
        )
        sourceDirs.forEach { dir ->
            assertTrue("Expected ${dir.relativeTo(projectRoot)} directory to exist", dir.isDirectory)
        }

        val matches = sourceDirs.flatMap { dir ->
            dir.walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "json" || it.extension == "xml") }
                .filter { it.readText(Charsets.UTF_8).contains("11.2") }
                .map { it.relativeTo(projectRoot).path }
                .toList()
        }
        assertEquals("Found disallowed 11.2 device copy in main/shared sources: $matches", emptyList<String>(), matches)

        val deckJson = File(projectRoot, "shared/src/commonMain/assets/layouts/default_deck.json")
            .readText(Charsets.UTF_8)
        val deckConfig = SettingsJson.decodeFromString<DeckLayoutConfig>(deckJson)
        assertFalse(deckConfig.name.contains("11.2"))
    }

    private fun resolveProjectRoot(): File = sequenceOf(File("."), File(".."))
        .map { it.canonicalFile }
        .first { File(it, "shared/src/commonMain/assets/layouts/default_deck.json").exists() }

    private fun <T : Any> collectStringGetters(clazz: Class<T>, instance: T): Map<String, String> = clazz.methods
        .filter { it.parameterCount == 0 && it.name.startsWith("get") && it.returnType == String::class.java }
        .sortedBy { it.name }
        .associate { m -> m.name.removePrefix("get") to (m.invoke(instance) as String) }

    private fun <T : Any> assertStringGettersNonBlank(langTag: String, group: String, clazz: Class<T>, instance: T) {
        val optionalEmptyEnProps = setOf("ReaderPageProgressFullMid")
        val values = collectStringGetters(clazz, instance)
        assertTrue("Expected non-empty property list for $group", values.isNotEmpty())
        values.forEach { (prop, text) ->
            if (!(langTag == "EN" && prop in optionalEmptyEnProps)) {
                assertTrue("Expected non-blank $langTag.$group.$prop", text.isNotBlank())
            }
        }
    }

    private fun assertEnumMapsComplete(langTag: String, enums: EnumLabelStrings) {
        assertEquals("$langTag.appLanguages", AppLanguage.entries.toSet(), enums.appLanguages.keys)
        assertEquals("$langTag.visualThemes", DeckVisualTheme.entries.toSet(), enums.visualThemes.keys)
        assertEquals("$langTag.terminalSchemes", TerminalColorScheme.entries.toSet(), enums.terminalSchemes.keys)
        assertEquals(
            "$langTag.terminalPaletteNames",
            TerminalPaletteId.entries.toSet(),
            enums.terminalPaletteNames.keys
        )
        assertEquals(
            "$langTag.screenOrientationModes",
            ScreenOrientationMode.entries.toSet(),
            enums.screenOrientationModes.keys
        )
        assertEquals(
            "$langTag.dualScreenModes",
            DualScreenMode.entries.toSet(),
            enums.dualScreenModes.keys
        )
        assertEquals(
            "$langTag.dualScreenRoles",
            DualScreenRole.entries.toSet(),
            enums.dualScreenRoles.keys
        )
        assertEquals(
            "$langTag.dualScreenSecondaryThemes",
            DualScreenSecondaryTheme.entries.toSet(),
            enums.dualScreenSecondaryThemes.keys
        )
        assertEquals(
            "$langTag.deckLayoutStyles",
            DeckLayoutStyle.entries.toSet(),
            enums.deckLayoutStyles.keys
        )
        assertEquals(
            "$langTag.dockToolActions",
            DockToolAction.entries.toSet(),
            enums.dockToolActions.keys
        )
        assertEquals("$langTag.handModes", DeckHandMode.entries.toSet(), enums.handModes.keys)
        assertEquals(
            "$langTag.inputScenarios",
            dev.duoshell.app.settings.DeckInputScenario.entries.toSet(),
            enums.inputScenarios.keys
        )
        assertEquals("$langTag.soundStyles", KeySoundStyle.entries.toSet(), enums.soundStyles.keys)
        assertEquals("$langTag.keyZones", KeyInstrumentZone.entries.toSet(), enums.keyZones.keys)
        assertEquals("$langTag.bayModuleShort", DeckBayModule.entries.toSet(), enums.bayModuleShort.keys)
        assertEquals("$langTag.bayModuleSettings", DeckBayModule.entries.toSet(), enums.bayModuleSettings.keys)
        assertEquals("$langTag.theaterMatchups", TheaterMatchup.entries.toSet(), enums.theaterMatchups.keys)
        assertEquals("$langTag.rotationModeChip", TheaterRotationMode.entries.toSet(), enums.rotationModeChip.keys)
        assertEquals(
            "$langTag.rotationModeSettings",
            TheaterRotationMode.entries.toSet(),
            enums.rotationModeSettings.keys
        )
        assertEquals("$langTag.theaterIntensities", BattleIntensity.entries.toSet(), enums.theaterIntensities.keys)
        assertEquals(
            "$langTag.oledBrightnessPresets",
            OledScreensaverBrightnessPreset.entries.toSet(),
            enums.oledBrightnessPresets.keys
        )
        assertEquals("$langTag.powerModeLabels", BackgroundPowerMode.entries.toSet(), enums.powerModeLabels.keys)
        assertEquals(
            "$langTag.powerModeDescriptions",
            BackgroundPowerMode.entries.toSet(),
            enums.powerModeDescriptions.keys
        )
        assertEquals("$langTag.t9Categories", T9SymbolCategory.entries.toSet(), enums.t9Categories.keys)
        assertEquals("$langTag.connectionStates", ConnectionState.entries.toSet(), enums.connectionStates.keys)
        assertEquals("$langTag.screensaverStates", ConnectionState.entries.toSet(), enums.screensaverStates.keys)
        assertEquals("$langTag.endpointErrors", EndpointErrorKind.entries.toSet(), enums.endpointErrors.keys)
        assertEquals("$langTag.sketchStatusMessages", SketchStatusCode.entries.toSet(), enums.sketchStatusMessages.keys)

        collectAllEnumMapValues(enums).forEach { (key, value) ->
            assertNotNull("$langTag.$key", value)
            assertTrue("Expected non-blank $langTag.enums.$key", value.isNotBlank())
        }
    }

    @Test
    fun `utility board terminology replaces module bay across all three locales`() {
        assertTrue(AppStringsZhCn.settings.categoryBayTheaterTitle.contains("多功能板"))
        assertTrue(AppStringsZhTw.settings.categoryBayTheaterTitle.contains("多功能板"))
        assertTrue(AppStringsEn.settings.categoryBayTheaterTitle.contains("Utility Board"))
        listOf(AppStringsZhCn, AppStringsZhTw, AppStringsEn).forEach { strings ->
            assertTrue(strings.deck.bayReturnToKeyboardPill.isNotBlank())
            assertTrue(strings.deck.portraitBoardReturnKeyboard.isNotBlank())
            assertTrue(strings.settings.dualScreenBoardModuleLabel.isNotBlank())
            assertTrue(strings.settings.portraitBoardModuleLabel.isNotBlank())
        }
    }

    @Test
    fun `telemetry target toggle and stick candidate pill labels are localized across all three languages`() {
        assertEquals("远端", AppStringsZhCn.overlays.telemetryTargetRemote)
        assertEquals("本机", AppStringsZhCn.overlays.telemetryTargetLocal)
        assertEquals("展開候選", AppStringsZhTw.deck.gamepadPillCandidateExpand)
        assertEquals("收起候選", AppStringsZhTw.deck.gamepadPillCandidateCollapse)
        assertEquals("遠端", AppStringsZhTw.overlays.telemetryTargetRemote)
        assertEquals("本機", AppStringsZhTw.overlays.telemetryTargetLocal)
        assertEquals("SSH", AppStringsEn.overlays.telemetryTargetRemote)
        assertEquals("Local", AppStringsEn.overlays.telemetryTargetLocal)
        assertEquals("Expand", AppStringsEn.deck.gamepadPillCandidateExpand)
        assertEquals("Collapse", AppStringsEn.deck.gamepadPillCandidateCollapse)
        listOf(AppStringsZhCn, AppStringsZhTw, AppStringsEn).forEach { strings ->
            assertTrue(strings.deck.trackpadHint.isNotBlank())
            assertTrue(strings.deck.trackpadSelectingHint.isNotBlank())
            assertTrue(strings.deck.trackpadLeftClickButton.isNotBlank())
            assertTrue(strings.deck.trackpadSelectLockButton.isNotBlank())
            assertTrue(strings.deck.trackpadSelectFinishButton.isNotBlank())
            assertTrue(strings.deck.terminalSelectionCopiedBadge.isNotBlank())
            assertTrue(strings.ssh.syncSshButton.isNotBlank())
            assertTrue(strings.ssh.vaultBrowserButton.isNotBlank())
            assertTrue(strings.ssh.vaultToolsSectionTitle.isNotBlank())
            SshVaultEntryKind.entries.forEach { kind ->
                assertTrue(formatVaultEntryKindLabel(kind, strings).isNotBlank())
            }
        }
    }

    private fun collectAllEnumMapValues(enums: EnumLabelStrings): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        result.add("connectionDropped" to enums.connectionDropped)
        result.add("connectionReconnecting" to enums.connectionReconnecting)
        val maps: List<Pair<String, Map<*, String>>> = listOf(
            "appLanguages" to enums.appLanguages,
            "visualThemes" to enums.visualThemes,
            "terminalSchemes" to enums.terminalSchemes,
            "terminalPaletteNames" to enums.terminalPaletteNames,
            "screenOrientationModes" to enums.screenOrientationModes,
            "dualScreenModes" to enums.dualScreenModes,
            "dualScreenRoles" to enums.dualScreenRoles,
            "dualScreenSecondaryThemes" to enums.dualScreenSecondaryThemes,
            "deckLayoutStyles" to enums.deckLayoutStyles,
            "dockToolActions" to enums.dockToolActions,
            "handModes" to enums.handModes,
            "soundStyles" to enums.soundStyles,
            "keyZones" to enums.keyZones,
            "bayModuleShort" to enums.bayModuleShort,
            "bayModuleSettings" to enums.bayModuleSettings,
            "theaterMatchups" to enums.theaterMatchups,
            "rotationModeChip" to enums.rotationModeChip,
            "rotationModeSettings" to enums.rotationModeSettings,
            "theaterIntensities" to enums.theaterIntensities,
            "oledBrightnessPresets" to enums.oledBrightnessPresets,
            "powerModeLabels" to enums.powerModeLabels,
            "powerModeDescriptions" to enums.powerModeDescriptions,
            "t9Categories" to enums.t9Categories,
            "connectionStates" to enums.connectionStates,
            "screensaverStates" to enums.screensaverStates,
            "endpointErrors" to enums.endpointErrors,
            "sketchStatusMessages" to enums.sketchStatusMessages
        )
        maps.forEach { (name, map) ->
            map.forEach { (k, v) -> result.add("$name[$k]" to v) }
        }
        return result
    }
}
