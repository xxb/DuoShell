/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.i18n

import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.KeyInstrumentZone
import dev.duoshell.app.feedback.KeySoundStyle
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.BackgroundPowerMode
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.DualScreenMode
import dev.duoshell.app.settings.DualScreenRole
import dev.duoshell.app.settings.DualScreenSecondaryTheme
import dev.duoshell.app.settings.KeyboardMode
import dev.duoshell.app.settings.OledScreensaverBrightnessPreset
import dev.duoshell.app.settings.ScreenOrientationMode
import dev.duoshell.app.settings.TerminalColorScheme
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.settings.TheaterRotationMode
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.EndpointErrorKind
import dev.duoshell.app.ui.components.BattleIntensity
import dev.duoshell.app.ui.components.SketchStatusCode
import dev.duoshell.terminal.TerminalPaletteId

object AppStringsZhTw : AppStrings {
    override val effectiveLanguage: AppLanguage = AppLanguage.ZH_TW

    override val common: CommonStrings = object : CommonStrings {
        override val close: String = "關閉"
        override val cancel: String = "取消"
        override val confirm: String = "確認"
        override val done: String = "完成"
        override val back: String = "返回"
        override val deleteShort: String = "刪除"
        override val edit: String = "編輯"
        override val connect: String = "連線"
        override val retry: String = "重試"
        override val off: String = "關閉"
        override val on: String = "開啟"
        override val none: String = "無"
        override val secondShortSuffix: String = "秒"
        override val minuteUnit: String = "分鐘"
        override val hourUnit: String = "小時"
        override val secondUnit: String = "秒"
    }

    override val settings: SettingsStrings = object : SettingsStrings {
        override val dialogTitle: String = "DuoShell 設定"
        override val dialogSubtitleVersionPrefix: String = "版本 v"
        override val resetDefaultsButton: String = "恢復預設設定"
        override val resetConfirmTitle: String = "恢復預設設定？"
        override val resetConfirmBody: String =
            "將把外觀配色、鍵盤尺寸比例、多功能板、輸入法選項、防烙印與背景策略恢復為預設值（保留目前語言與已儲存 SSH 主機）。"
        override val resetConfirmAction: String = "確認恢復"

        override val categoryGeneralTitle: String = "一般與語言"
        override val categoryAppearanceTitle: String = "外觀與護眼"
        override val categoryLayoutTitle: String = "鍵盤佈局與尺寸"
        override val categoryImeTitle: String = "輸入法"
        override val categoryAudioGesturesTitle: String = "音效、觸感與手勢"
        override val categoryBayTheaterTitle: String = "多功能板與劇場"
        override val categoryPowerTitle: String = "背景連線與省電"

        override val languageSectionTitle: String = "介面語言"
        override val languageSectionDesc: String = "選擇全域介面語言；跟隨系統將依目前系統地區自動匹配简体中文、繁體中文或 English"
        override val languageFollowSystemActivePrefix: String = "目前生效："
        override val resetSectionTitle: String = "重設設定"
        override val resetSectionDesc: String = "一鍵將鍵盤人體工學、配色、多功能板與輸入法參數恢復為出廠建議值"
        override val versionSectionTitle: String = "應用程式版本與建置"
        override val versionSummaryPrefix: String = "建置編號 "
        override val privacyPolicyTitle: String = "隱私與資料安全說明"
        override val privacyPolicySubtitle: String = "本機優先架構、零廣告追蹤與權限使用說明"
        override val privacyPolicySections: List<Pair<String, String>> = listOf(
            "1. 本機優先與 SSH 金鑰庫" to
                "所有 SSH 主機設定、密碼與私鑰皆透過 Android Keystore（AES-256-GCM）僅於裝置本機加密儲存，絕不上傳任何開發者伺服器；網路僅直連您自行設定的目標主機。",
            "2. 零廣告與零行為追蹤" to
                "DuoShell 不含任何廣告 SDK、第三方統計分析或背景遙測，不蒐集或分享按鍵內容、終端輸出與主機資訊。",
            "3. 麥克風與語音輸入" to
                "僅於您主動點擊語音輸入時才依需求請求錄音權限；離線模式於裝置端本機辨識，線上模式僅傳送至您選用的語音辨識服務。",
            "4. 按需下載模型權重" to
                "手寫辨識與離線語音模型僅為可選資料權重檔，僅於您在輸入法設定中主動點擊下載時取得，不在執行階段下載可執行程式碼。",
            "5. 背景保活與資料清除" to
                "前景保活服務與通知僅用於依需求維持活躍 SSH 連線；您隨時可在應用程式內刪除主機與金鑰，或透過解除安裝徹底清除全部本機資料。"
        )

        override val visualThemeLabel: String = "整套視覺主題："
        override val neonGlassIntensityLabel: String = "霓虹極光與玻璃折射強度："
        override val terminalPaletteLabel: String = "終端配色方案："
        override val terminalPaletteFollowingPrefix: String = "目前隨整套主題 → "
        override val terminalPaletteOverridePrefix: String = "已獨立覆寫 → "
        override val terminalPaletteOverrideSuffix: String = "（鍵盤與外殼主題不變）"
        override val kaleidoAccentTitle: String = "Kaleido 彩墨套印點綴模式"
        override val kaleidoAccentDesc: String =
            "維持 95% 黑白銳利底紙與內文，僅對狀態標記、Diff 邊線、標題/引用/告警邊框及低配額做高對比深彩點綴"
        override val terminalFontSizeLabel: String = "終端字級："
        override val agentProcessFontScaleLabel: String = "Agent 思考/工具字級："
        override val agentProcessFontScaleOff: String = "100%（關閉）"

        override val oledSectionTitle: String = "OLED 防烙印與偽螢幕保護"
        override val pixelOrbitTitle: String = "像素微位移防烙印"
        override val pixelOrbitDesc: String = "每 90 秒依 ±2px 12 點環微幅偏移雙側鍵盤與窄邊軌，維持終端 PTY 尺寸穩定"
        override val deckAutoDimTitle: String = "閒置鍵盤調暗："
        override val deckAutoDimDesc: String = "閒置後將鍵盤漸暗至 15% 亮度（終端維持常亮），輕觸任一鍵即瞬時喚醒並輸入"
        override val oledScreensaverTitle: String = "自動純黑偽螢幕保護："
        override val oledScreensaverDesc: String =
            "閒置後切換至 #000000 純黑高辨識度防烙印介面（SSH 持續保活），輕觸螢幕零誤觸喚醒"
        override val screensaverVisibilityTitle: String = "偽螢幕保護可見亮度："
        override val screensaverVisibilityDesc: String =
            "提升偽螢幕保護時鐘與運作狀態邊框亮度，避免誤認已關屏而誤按實體電源鍵（背景維持純黑防烙印）"

        override val screenOrientationLabel: String = "螢幕方向："
        override val screenOrientationDesc: String =
            "預設跟隨系統自由旋轉；可在平板或掌機上手動鎖定橫向或直向"
        override val dualScreenModeLabel: String = "雙螢幕模式："
        override val dualScreenModeDesc: String =
            "偵測到副螢幕（如雙螢幕掌機或墨水副螢幕）時自動分屏呈現終端與鍵盤"
        override val dualScreenRoleLabel: String = "雙螢幕畫面配置："
        override val dualScreenRoleDesc: String =
            "決定終端與鍵盤各自位於主螢幕或副螢幕，亦可隨時點擊 ⇄ 互換"
        override val dualScreenSecondaryThemeLabel: String = "副螢幕外觀主題："
        override val dualScreenSecondaryThemeDesc: String =
            "自動模式會為雙螢幕墨水裝置（如 S5 Pro 副螢幕）啟用高對比墨水主題，並保留彩色主螢幕"
        override val dualScreenRowHeightTitle: String = "雙螢幕 7 行高度分配："
        override val dualScreenRowHeightDesc: String =
            "調整頂部 2 行功能鍵、4 行主鍵與底列空白鍵的相對高度；置中為 7 行等高"
        override val dualScreenRowHeightSteps: List<String> =
            listOf("緊湊輔列", "略緊", "7行等高", "略高", "大號輔列")
        override val gamepadShortcutsTitle: String = "掌機手把終端快捷鍵"
        override val gamepadShortcutsDesc: String =
            "啟用實體方向鍵、搖桿、肩鍵、扳機與 ABXY 快捷控制終端（十字鍵方向、左搖桿上下捲動/左右 ^b p·n、右搖桿調字級、L1/LB Ctrl 與組合/加速、R1/RB ^b、L2/R2 翻頁捲動、A 送出、B 退出/L1+B 中斷/L1+A EOF 雙擊確認防誤觸、Start 選單、Select 切屏）"
        override val gamepadStickRadarTitle: String = "搖桿觸發區間指示浮層"
        override val gamepadStickRadarDesc: String =
            "推偏、推幅不足或回彈冷卻時在終端角落輕顯半透明扇形盤（墨水屏自動降頻簡畫），鬆手即隱"
        override val deckLayoutStyleLabel: String = "甲板佈局風格："
        override val deckLayoutStyleDesc: String =
            "精簡甲板採用 5 行主鍵盤、單行可摺疊快捷列與清爽底欄；可隨時切回經典舊佈局"
        override val handModeLabel: String = "鍵盤佈局模式："
        override val symmetricStretchLabel: String = "左右鍵盤對稱拉伸"
        override val leftDeckWidthLabel: String = "左側鍵盤寬度："
        override val rightDeckWidthLabel: String = "右側鍵盤寬度："
        override val oneHandedWidthLabel: String = "單手全鍵盤寬度："
        override val maxWidthCenterInvariantSuffix: String = "，中欄至少 1/3"
        override val sideRailTitle: String = "單手模式對側混合窄邊軌"
        override val sideRailDesc: String =
            "單手模式下於對側邊緣保留可調寬窄軌（44~96dp，預設 48dp；頂部 ESC/^C（二次確認防誤觸），中部 1:1 符號捲動，底部 ^A 與收合）"
        override val sideRailStateLabel: String = "窄軌狀態："
        override val sideRailExpandedPrefix: String = "展開 ("
        override val sideRailCollapsedLabel: String = "收合細條 (16dp)"
        override val sideRailWidthLabel: String = "窄軌寬度（1:1 正方形按鍵）："
        override val sideRailNarrowWarning: String = "目前視窗過窄，窄軌已自動摺疊以確保終端至少佔 1/3 螢幕寬度"
        override val keypadHeightLabel: String = "拇指鍵盤區高度："
        override val bottomLiftLabel: String = "底欄抬升邊距："

        override val chineseSchemeLabel: String = "中文輸入方案："
        override val chineseSchemeQuanpin: String = "全拼"
        override val chineseSchemeXiaohe: String = "小鶴雙拼"
        override val chineseScriptLabel: String = "輸出簡繁："
        override val chineseScriptSimplified: String = "簡體"
        override val chineseScriptTraditional: String = "繁體"
        override val oneHandedT9Title: String = "單手模式中文九宮格智慧聯動"
        override val oneHandedT9Desc: String =
            "單手模式下切中文自動變身為 5×4 大鍵帽九宮格（上滑輸數字），切英文自動恢復 10×6 全鍵盤"
        override val scenarioKeyboardTitle: String = "5 場景並行鍵盤模式："
        override val scenarioKeyboardDesc: String =
            "雙螢幕、直向與橫向單雙手依裝置型態自動切換；除雙手固定全鍵盤外，其餘場景皆可獨立設定全鍵盤或九宮格"
        override val scenarioSplitRowLabel: String = "雙手（橫向）"
        override val scenarioSplitFixedNote: String = "固定 10 欄全鍵盤"
        override val scenarioOneHandedRowLabel: String = "左手 / 右手（共享）"
        override val scenarioPortraitRowLabel: String = "直向"
        override val scenarioDualScreenRowLabel: String = "雙螢幕"
        override val scenarioModeQwerty: String = "全鍵盤"
        override val scenarioModeT9: String = "九宮格"
        override val cursorFollowTitle: String = "游標跟隨與行內首選詞預覽"
        override val cursorFollowDesc: String =
            "候選窗緊貼終端輸入游標並於游標處顯示底線首選詞預覽；手動拖曳候選窗自動轉為固定位置"
        override val cloudBubbleTitle: String = "靈動浮出雲朵候選氣泡"
        override val cloudBubbleDesc: String =
            "敲擊瞬間自指尖浮出並飄入終端內側邊緣停靠，精簡雙候選大字可點選且不遮擋鍵位"
        override val floatingOverlayTitle: String = "中文候選懸浮窗位置"
        override val resetFloatingPosition: String = "重設懸浮位置"
        override val englishBubbleSectionTitle: String = "英文連打回顯氣泡與終端安全校正"
        override val englishBubbleTitle: String = "英文快速連打字母氣泡"
        override val englishBubbleDesc: String =
            "英文連打時即時顯示最近輸入的字母串以便核對拼寫；停頓 1.5 秒或按 Enter/空白/符號/數字立即清空，全程零觸控遮擋"
        override val englishAutocorrectTitle: String = "空白/標點自動校正（預設關閉 · 終端安全版）"
        override val englishAutocorrectDesc: String =
            "僅對一般小寫英文錯拼於按空白或基礎標點時自動校正（緊接退格可復原）；預設關閉以確保終端指令原樣直通"
        override val englishGuardrailNote: String =
            "終端護欄：密碼輸入期間徹底隱藏並停止採集；Ctrl/Alt/Super、方向鍵/ESC/Tab、CLI 參數與路徑（-rf、./foo、snake_case、sha256）及 Vim/備用屏免疫替換"

        override val keySoundToggleTitle: String = "機械鍵帽與樂器音效"
        override val keySoundVolumeLabel: String = "按鍵音量："
        override val keySoundStyleTitle: String = "音效風格"
        override val previewArpeggio: String = "♪ 試聽琶音"
        override val previewBandEnsemble: String = "♪ 試聽四區合奏"
        override val bandZoneHeader: String = "四區樂隊混搭設定（字母 / 數字 / 符號 / 功能鍵獨立音色）"
        override val hapticToggleTitle: String = "按鍵震動回饋"
        override val hapticStrengthLabel: String = "震動強度："
        override val hapticLevelOff: String = "關閉"
        override val hapticLevelWhisper: String = "極輕"
        override val hapticLevelNight: String = "夜間"
        override val hapticLevelSoft: String = "輕柔"
        override val hapticLevelMedium: String = "適中"
        override val hapticLevelCrisp: String = "清晰"
        override val hapticLevelStrong: String = "強勁"
        override val flickGestureTitle: String = "上下滑動手勢輸入"
        override val flickGestureDesc: String = "向上或向下滑動觸發角標字元或快捷動作，滑回中心可取消；放開或連打時精確送出"
        override val invertFlickTitle: String = "反轉上下滑動方向（自然下拉模式）"
        override val invertFlickDesc: String = "開啟後向下拉將頂部角標拉入鍵帽中心（觸發上角標），向上推將底部角標推入中心"
        override val chineseSwipeDownEnglishTitle: String = "中文全鍵盤字母鍵下滑直接輸入英文"
        override val chineseSwipeDownEnglishDesc: String = "在全拼或雙拼模式下，向下輕撥字母鍵直接輸出對應英文字母（不切換中英文狀態）"
        override val spacebarScrubTitle: String = "空白鍵左右滑動移動游標"

        override val upperBayTitle: String = "多功能板"
        override val upperBayDesc: String =
            "提供即時監控、速塗白板（貼圖圈畫與 SSH 一鍵傳圖）、觸控板、AI 快捷欄與彩蛋劇場；在雙螢幕與直向下可與鍵盤一鍵二選一互切"
        override val primaryBayLabel: String = "分體主板 / 單手多功能板："
        override val leftSplitBayLabel: String = "分體左板功能："
        override val dualScreenBoardModuleLabel: String = "雙螢幕多功能板預設功能："
        override val portraitBoardModuleLabel: String = "直向多功能板預設功能："
        override val theaterMatchupLabel: String = "劇場對陣劇本："
        override val theaterRotationLabel: String = "劇場自動輪替："
        override val theaterRotationIntervalLabel: String = "輪替間隔："
        override val settingsSectionDualScreenDisplay: String = "雙螢幕顯示與主題"
        override val settingsSectionDualScreenDeck: String = "雙螢幕鍵盤風格與按鍵尺寸"
        override val settingsSectionLandscapeHandMode: String = "橫向單手 / 雙手分體佈局"
        override val settingsSectionDualScreenAndGamepad: String = "雙螢幕延伸與手把快速鍵"
        override val settingsSectionOtherScenarioIme: String = "其他場景鍵盤模式（全鍵盤 / 九宮格）"
        override val settingsSectionFloatingCandidateFolded: String = "懸浮候選視窗位置與雲朵氣泡（橫向單螢幕下使用）"
        override val settingsSectionOtherScenarioBoards: String = "其他場景多功能板"
        override val settingsSectionTheater: String = "彩蛋劇場"

        override val powerSectionTitle: String = "背景功耗與保活策略"
        override val powerSectionDesc: String = "應用程式切至背景或休眠時自動暫停介面動畫、遙測輪詢與螢幕喚醒，降低功耗與網路喚醒消耗"
        override val longKeepAliveCapLabel: String = "長連 WakeLock 上限："

        override val summaryLanguageManual: String = "手動指定"
        override val summarySplitSymmetric: String = "對稱"
        override val summarySplitCustom: String = "獨立"
        override val summarySideRailOn: String = "窄軌開"
        override val summarySideRailOff: String = "窄軌關"
        override val summaryT9On: String = "九宮開"
        override val summaryT9Off: String = "九宮關"
        override val summarySoundOff: String = "靜音"
        override val summaryHapticOn: String = "震動開"
        override val summaryHapticOff: String = "震動關"
        override val summaryTheaterPrefix: String = "劇場 "
        override val classicOnlyImeCollapsedTitle: String = "經典鍵盤專屬設定（目前模式未生效）"
        override val classicOnlyImeCollapsedSubtitle: String =
            "僅於切換至經典鍵盤或單螢幕橫向分體佈局時生效；整合模式請於上方 DuoIME 設定調整。"
        override val classicOnlyGesturesCollapsedTitle: String = "經典鍵盤手勢開關（目前模式未生效）"
        override val classicOnlyGesturesCollapsedSubtitle: String =
            "整合模式的滑動與空白鍵移游標請至「輸入法 → DuoIME 鍵盤偏好」設定；此處僅對經典鍵盤生效。"
        override val remoteMicForwardingTitle: String =
            "遠端麥克風轉傳（Antigravity /record）"
        override val remoteMicForwardingDesc: String =
            "SSH 連線時自動建立反向通道（127.0.0.1:24713），讓遠端 agy /record 直接使用本機麥克風；僅在錄音時開啟收音。"
        override val remoteMicAutoExportTitle: String =
            "登入後自動匯出 ANTIGRAVITY_MIC"
        override val remoteMicAutoExportDesc: String =
            "開啟 SSH 終端時自動設定環境變數，多台主機不需修改 sshd 設定就能即連即用。"
        override val remoteMicRecordingBadge: String = "● 錄音中"
        override val remoteMicPermissionNeededBadge: String = "需麥克風權限"

        override val hardwareKeyboardSectionTitle: String = "外接硬體鍵盤"
        override val hardwareKeyboardAutoHideTitle: String = "連上硬體鍵盤時自動隱藏螢幕鍵盤"
        override val hardwareKeyboardAutoHideDesc: String = "仍可隨時點擊鍵盤按鈕叫出 DuoIME 進行中文拼音或快捷按鍵輸入。"
        override val iosEngineSectionTitle: String = "DuoIME 引擎狀態"
        override val iosHandwritingLabel: String = "手寫辨識"
        override val iosHandwritingReadyValue: String = "Apple Vision（離線）"
        override val iosWordLearningLabel: String = "詞庫學習"
        override val iosWordLearningPersistentValue: String = "已持久儲存"
        override val iosWordLearningSessionOnlyValue: String = "僅本次工作階段"
        override val iosWordLearningErrorValue: String = "寫入異常"
    }

    override val ssh: SshStrings = object : SshStrings {
        override val savedHostsTitle: String = "已儲存 SSH 主機"
        override val newHostButton: String = "+ 新增"
        override val hostsListNavButton: String = "主機列表"
        override val noSavedHostsHint: String = "尚無已儲存主機。\n請於表單中填寫連線資訊以連入工作站或雲端主機。"
        override val newConnectionTitle: String = "新增 SSH 連線"
        override val editHostTitle: String = "編輯 SSH 主機"
        override val aliasLabel: String = "別名（可選）"
        override val usernameLabel: String = "使用者名稱 *"
        override val hostnameLabel: String = "主機名稱 / IP *"
        override val hostnamePlaceholder: String = "例如 devbox.local"
        override val portLabel: String = "連接埠"
        override val portErrorHint: String = "連接埠 1-65535"
        override val startupCmdLabel: String = "登入後自動指令（如 tmux attach || tmux）"
        override val authLabel: String = "驗證方式："
        override val authPasswordChip: String = "密碼驗證"
        override val authPrivateKeyChip: String = "Ed25519 / RSA 私鑰"
        override val authPasswordBadge: String = "密碼"
        override val authKeyBadge: String = "私鑰"
        override val sshPasswordLabel: String = "SSH 密碼（經 Android Keystore 加密）"
        override val saveOnlyButton: String = "僅儲存"
        override val saveAndConnectButton: String = "儲存並連線 SSH"

        override val fallbackCountSuffix: String = " 備用"
        override val fallbackSectionTitle: String = "備用 IP / 網域列表（依序嘗試，支援 host:port）"
        override val fallbackAddButton: String = "+ 新增備用"
        override val fallbackEmptyHintPrefix: String = "可選：如 100.64.0.12 或 home.example.com:2222（省略埠號時繼承主連接埠 :"
        override val fallbackDuplicateHint: String = "與主位址或前序項目重複，連線時將自動略過"
        override val fallbackInheritPortPrefix: String = "未填埠號，將繼承主連接埠 :"
        override val fallbackRowPlaceholder: String = "100.64.0.12 或 home.example.com:2222"

        override val keyImportFailedPrefix: String = "金鑰匯入加密庫失敗："
        override val saveFailedConnectHint: String = "儲存失敗：Android Keystore 加密無法使用，已保留目前草稿且未發起連線"
        override val saveFailedKeepDraftHint: String = "儲存失敗：Android Keystore 加密無法使用，已保留目前草稿與原有憑證"
        override val keyGeneratedNoticePrefix: String = "已產生 Ed25519 金鑰並加密存入加密庫："
        override val keyGenerateFailedPrefix: String = "產生金鑰儲存失敗："
        override val pubKeyCopiedNotice: String = "已複製公鑰，可貼上至遠端 ~/.ssh/authorized_keys"
        override val keyImportedNoticePrefix: String = "已匯入並加密綁定金鑰："
        override val keyImportErrorPrefix: String = "匯入金鑰失敗："
        override val vaultUnavailableError: String = "SSH 加密庫目前無法使用"

        override val syncSshButton: String = "⇅ 從電腦同步 .ssh"
        override val vaultBrowserButton: String = "管理金鑰"

        override val syncDialogTitle: String = "從電腦同步 .ssh"
        override val syncDialogTitlePrefix: String = "同步 .ssh · "
        override val syncSourcePickerDesc: String =
            "單向唯讀拉取電腦的 .ssh，自動加密保存並同步主機列表；不會修改電腦端任何檔案。"
        override val syncSourceEmptyHint: String =
            "尚未連線或儲存任何主機。\n請先新增並連上存有 .ssh 的電腦，再回來同步，即可自動加密匯入所有金鑰與主機。"
        override val syncActiveSessionLabelPrefix: String = "目前連線："
        override val syncSavedHostsHeader: String = "或從已儲存主機同步"
        override val syncActionLabel: String = "同步"
        override val syncInProgressTitle: String = "正在同步 .ssh 並自動加密..."
        override val syncInProgressDesc: String =
            "只從電腦讀取，不會改動遠端檔案；完成後將自動更新主機列表並保留手機端設定。"
        override val syncFailedPrefix: String = "同步失敗："
        override val syncFailedRollbackHint: String = "現有金鑰與主機列表未受影響。"
        override val syncRetryButton: String = "重試"
        override val syncDoneTitle: String = "✓ 同步完成"
        override val syncAlreadyUpToDateTitle: String = "✓ 已是最新"
        override val syncSummaryFilesUpdatedPrefix: String = "已加密同步 "
        override val syncSummaryFilesUnit: String = " 個 .ssh 檔案"
        override val syncSummaryFilesUpToDatePrefix: String = ".ssh 檔案已是最新（共 "
        override val syncSummaryFilesUpToDateSuffix: String = " 個）"
        override val syncSummaryNoRemoteFiles: String = "電腦端 .ssh 目錄中未找到可同步的檔案"
        override val syncSummaryKnownHostsAddedPrefix: String = "已合併 "
        override val syncSummaryKnownHostsAddedSuffix: String = " 筆信任主機記錄"
        override val syncSummaryHostsPrefix: String = "主機列表："
        override val syncSummaryHostsAddedPrefix: String = "新增 "
        override val syncSummaryHostsUpdatedPrefix: String = "更新 "
        override val syncSummaryHostsUnit: String = " 台"
        override val syncSummaryHostsUpToDatePrefix: String = "主機列表已是最新（"
        override val syncSummaryHostsUpToDateSuffix: String = " 台）"
        override val syncSummaryNoConfigFile: String = "電腦端沒有 .ssh/config，僅同步金鑰與信任記錄"
        override val syncSummaryNoConfigHosts: String = "設定檔中未包含具體主機，主機列表未變更"
        override val syncSummaryUnsupportedJumpPrefix: String = "⚠ 以下主機含跳板參數，手機端目前將以直連方式連線："
        override val syncSummaryFilteredPrefix: String = "已自動略過 "
        override val syncSummaryFilteredSuffix: String = " 個不適用項目"

        override val authPromptPasswordTitlePrefix: String = "SSH 密碼驗證 · "
        override val authPromptPasswordField: String = "密碼"
        override val authPromptPassphraseTitlePrefix: String = "私鑰密碼語 · "
        override val authPromptPassphraseField: String = "私鑰密碼語"
        override val authPromptHostKeyTitle: String = "首次核對主機指紋"
        override val authPromptHostKeyReject: String = "拒絕並中止"
        override val authPromptHostKeyTrust: String = "信任並寫入加密 known_hosts"
        override val authPromptConfirmContinue: String = "確認繼續"
        override val authPromptKeyboardInteractivePrefix: String = "互動式驗證 · "
        override val authPromptDefaultLabel: String = "回應"
        override val authPromptSubmit: String = "送出"

        override val vaultBrowserTitle: String = "已儲存的金鑰與 .ssh 檔案"
        override val vaultBrowserSubtitle: String = "所有檔案均已自動加密保存；此處僅顯示名稱與大小，可隨時刪除。"
        override val vaultReadFailedPrefix: String = "讀取失敗："
        override val vaultEmptyNotice: String = "尚無已儲存的金鑰或 .ssh 檔案。"
        override val vaultKindPrivateKey: String = "私鑰"
        override val vaultKindPublicKey: String = "公鑰"
        override val vaultKindConfig: String = "設定檔"
        override val vaultKindKnownHosts: String = "信任主機"
        override val vaultKindAuthorizedKeys: String = "授權金鑰"
        override val vaultKindOther: String = "檔案"

        override val keyGenerateButton: String = "⚡ 產生 Ed25519 金鑰對"
        override val keyCopyPublicButton: String = "複製公鑰"
        override val keyHideImportField: String = "收合匯入框"
        override val keyShowImportField: String = "📥 匯入 / 貼上新私鑰"
        override val keyPassphraseLabel: String = "私鑰密碼語（可選）"
        override val keyBoundMissingSuffix: String = "（加密庫中未找到）"
        override val keyBoundLegacyNotice: String = "🔒 已綁定舊版金鑰（儲存時自動轉入加密庫，絕不顯示明文）"
        override val keyBoundStorageHint: String = "位元組 • 已加密儲存於 Android Keystore 加密庫（可多主機共用）"
        override val keyUnbindButton: String = "解除綁定"
        override val keyPickerHeader: String = "選擇加密庫已有私鑰（允許多台主機綁定同一把金鑰）"
        override val keyPickerEmptyHint: String =
            "尚無已存私鑰；可點擊下方產生新金鑰對、貼上匯入，或透過「從電腦同步 .ssh」一鍵同步。"
        override val keyNameFieldLabel: String = "金鑰名稱（可選，如 id_work）"
        override val keyPemFieldLabel: String = "貼上新 PEM / OpenSSH 私鑰（遮罩輸入，直存加密庫）"
        override val keyImportPrivacyHint: String = "依 SHA-256 自動去重存入加密庫，儲存後立即清空輸入記憶體。"
        override val keyImportBindButton: String = "匯入並綁定"
        override val vaultToolsSectionTitle: String = "同步 .ssh 與金鑰"
        override val advancedOptionsTitle: String = "進階選項（備用位址 / 啟動指令）"

        override val downloadConfirmTitle: String = "確認下載遠端檔案"
        override val downloadProgressTitle: String = "正在下載檔案"
        override val downloadDoneTitle: String = "✓ 下載完成"
        override val downloadFailedTitle: String = "下載失敗"
        override val downloadConfirmNotice: String = "收到遠端終端下載請求，請在確認後選擇儲存位置。"
        override val downloadHostLabel: String = "主機"
        override val downloadRemotePathLabel: String = "遠端路徑"
        override val downloadSizeLabel: String = "大小"
        override val downloadCheckingInfo: String = "正在檢查檔案資訊..."
        override val downloadSymlinkBadge: String = "符號連結目標"
        override val downloadSaveButton: String = "另存到本機..."
        override val downloadOpenNowButton: String = "立即開啟"
        override val downloadRetryCheckButton: String = "重新檢查"
        override val downloadSuppressedPrefix: String = "已略過額外 "
        override val downloadSuppressedSuffix: String = " 次連續請求"
        override val downloadSavedPrefix: String = "已儲存 "
        override val downloadOpenFailedNotice: String = "找不到可開啟此檔案的應用程式，檔案已妥善儲存。"
        override val downloadErrorNotConnected: String = "目前 SSH 工作階段未連線，無法拉取檔案。"
        override val downloadErrorInvalidPath: String = "遠端檔案路徑無效或包含不安全字元。"
        override val downloadErrorNotFound: String = "遠端檔案不存在。"
        override val downloadErrorPermissionDenied: String = "沒有權限讀取該遠端檔案。"
        override val downloadErrorNotRegularFile: String = "遠端路徑不是一般檔案，已拒絕下載。"
        override val downloadErrorSftpUnavailable: String = "目前主機未開啟或無法開啟 SFTP 通道。"
        override val downloadErrorTooLarge: String = "遠端檔案大小超出限制，無法下載。"
        override val downloadErrorTimeout: String = "檔案傳輸逾時或連線無回應，已清理未完成檔案。"
        override val downloadErrorWriteFailed: String = "無法寫入目標儲存位置，請重試或更換目錄。"
        override val downloadErrorTransferFailed: String = "檔案傳輸中斷，未完成檔案已清理。"

        override val disconnectButton: String = "中斷連線"
        override val connectedBadge: String = "已連線"
        override val connectingBadge: String = "連線中"
        override val sshPasswordKeychainLabel: String = "SSH 密碼（儲存於 Apple 鑰匙圈）"
        override val authPrivateKeyEd25519Chip: String = "Ed25519 金鑰"
        override val importSshConfigButton: String = "匯入 ~/.ssh/config"
        override val importSshConfigTitle: String = "匯入 ~/.ssh/config"
        override val importChooseFileButton: String = "選擇 ~/.ssh/config 檔案"
        override val importPasteHint: String = "或在下方貼上 OpenSSH 設定內容（上限 256 KiB）："
        override val importParsePreviewButton: String = "解析並預覽主機"
        override val importParserNotesTitle: String = "解析提示"
        override val importPreviewSelectedLabel: String = "項已選"
        override val importSelectedButton: String = "匯入所選主機"
        override val importAllDuplicatesNotice: String = "所選主機皆已存在，未重複匯入。"
        override val importConfigTooLargeError: String = "SSH 設定檔超過 256 KiB 安全上限。"
        override val tofuSectionTitle: String = "受信任主機指紋（TOFU）"
        override val tofuResetButton: String = "重設"
        override val keyDirectPemHint: String = "請貼上 OpenSSH Ed25519 私鑰，或點擊產生新金鑰對。"
        override val keyDirectPemLabel: String = "OpenSSH Ed25519 私鑰（存入鑰匙圈）"
        override val passwordRequiredError: String = "密碼驗證模式下請輸入密碼。"
        override val showPasswordLabel: String = "顯示"
        override val hidePasswordLabel: String = "隱藏"
        override val keyGeneratedKeychainNotice: String = "已產生新的 Ed25519 金鑰對（儲存後存入鑰匙圈）。"
        override val publicKeySectionHint: String = "公鑰（加入遠端 ~/.ssh/authorized_keys）"
    }

    override val deck: DeckUiStrings = object : DeckUiStrings {
        override val sessionLocalFallback: String = "本機"
        override val dockSshCompact: String = "SSH"
        override val dockSshFull: String = "+SSH"
        override val dockVoiceActive: String = "●麥"
        override val dockOneHandedToggle: String = "⇄單"
        override val dockLeftOneHandedToggle: String = "左單⇄"
        override val dockRightOneHandedToggle: String = "右單⇄"
        override val stretchBannerPrefix: String = "🔓 自由拉伸 (中欄 ≥ 1/3)"
        override val stretchSplitPrefix: String = "雙側"
        override val stretchLeftPrefix: String = "左手"
        override val stretchRightPrefix: String = "右手"
        override val stretchRailPrefix: String = "窄軌"
        override val bottomLiftPrefix: String = "抬升 +"
        override val bannerAutoReconnecting: String = "正在自動重連..."
        override val bannerConnectionLost: String = "連線已中斷，已保留最後畫面"
        override val bannerSessionDisconnected: String = "工作階段已斷線，已保留最後畫面"

        override val bayRestoreModule: String = "+ 多功能板"
        override val trackpadTitle: String = "⇅ 觸控板"
        override val trackpadHint: String = "單指游標 · 雙指捲動"
        override val trackpadSelectingHint: String = "框選中 · 滑動定位終點"
        override val trackpadLeftClickButton: String = "左鍵 / 按住拖選"
        override val trackpadSelectLockButton: String = "框選鎖定"
        override val trackpadSelectFinishButton: String = "✓ 完成複製"
        override val terminalSelectionCopiedBadge: String = "✓ 已複製"

        override val candidatePinyinPrefix: String = "拼音:"
        override val candidateExpandContentDesc: String = "展開四行候選詞"
        override val candidateCollapseContentDesc: String = "收起候選詞面板"
        override val candidateBackspaceContentDesc: String = "刪除一個拼音字母"
        override val variantSimplifiedChip: String = "簡"
        override val variantTraditionalChip: String = "繁"
        override val chineseBadgeQuanpin: String = "全拼"
        override val chineseBadgeXiaohe: String = "小鶴"
        override val chineseBadgeT9: String = "九宮"
        override val chineseBadgeTraditionalSuffix: String = "·繁"

        override val keyToggleLangChinese: String = "中"
        override val keyToggleLangEnglish: String = "EN"
        override val keyT9Segment: String = "分詞"
        override val keySymbolPanel: String = "符號"
        override val keyBack: String = "返回"
        override val keyPaste: String = "貼上"
        override val keyFlickScheme: String = "全/雙"
        override val keyFlickVariant: String = "簡/繁"
        override val keyFlickClear: String = "重輸"
        override val keySubFnSymbol: String = "F/符"
        override val keySubPageUp: String = "上翻"
        override val keySubPageDown: String = "下翻"
        override val sideRailExpandRight: String = "‹展開"
        override val sideRailExpandLeft: String = "展開›"
        override val sideRailCollapseRight: String = "收合›"
        override val sideRailCollapseLeft: String = "‹收合"

        override val theaterComboPrefix: String = "連擊 ×"

        override val auxStripCollapse: String = "▾ 收合"
        override val auxStripRestore: String = "▴ 快捷列"
        override val dockQuickMenuTitle: String = "快捷選單"
        override val dockQuickMenuLayoutSection: String = "佈局風格"
        override val dockQuickMenuAuxToggle: String = "快捷輔鍵列"
        override val dockQuickMenuToolsSection: String = "工具與底欄釘選"
        override val dockQuickMenuPinLabel: String = "釘選到底欄"
        override val dockQuickMenuPinnedLabel: String = "已釘選"
        override val dockQuickMenuUnlockLayoutActive: String = "佈局已解鎖（點擊鎖定）"
        override val dockQuickMenuSshUnavailable: String = "未連 SSH"
        override val bayPickerTitle: String = "切換多功能板"
        override val bayReturnToKeyboardPill: String = "⌨ 鍵盤"
        override val stretchPortraitPrefix: String = "直向"
        override val portraitBayExpandPrefix: String = "⊞ 多功能板"
        override val portraitBayCollapsePrefix: String = "⌨ 返回鍵盤"
        override val portraitBoardReturnKeyboard: String = "⌨ 返回鍵盤"
        override val dockQuickMenuDualScreenToggle: String = "雙螢幕模式"
        override val dockQuickMenuSwapScreens: String = "互換主副螢幕"
        override val dualScreenSwapAction: String = "互換主副螢幕內容"
        override val dualScreenMenuAction: String = "開啟快捷選單"
        override val einkFullRefreshAction: String = "墨水消殘影更新"
        override val hideKeyboardAction: String = "隱藏鍵盤"
        override val showKeyboardAction: String = "呼出鍵盤"
        override val dockKeyboardAction: String = "固定鍵盤"
        override val deckHiddenTitle: String = "鍵盤已隱藏"
        override val deckHiddenHint: String = "副螢幕終端持續運行 · 點此隨時呼出"
        override val dockQuickMenuScenarioPrefix: String = "目前場景"
        override val gamepadArmEscHint: String = "再按一次送出 ESC"
        override val gamepadArmCtrlCHint: String = "再按一次送出 Ctrl+C"
        override val gamepadArmCtrlDHint: String = "再按一次送出 Ctrl+D"
        override val gamepadFontSizeHudPrefix: String = "終端字級 "
        override val gamepadPillScrollUp: String = "↑ 捲動"
        override val gamepadPillScrollDown: String = "↓ 捲動"
        override val gamepadPillPageUp: String = "↑ 翻頁"
        override val gamepadPillPageDown: String = "↓ 翻頁"
        override val gamepadPillCandidateExpand: String = "展開候選"
        override val gamepadPillCandidateCollapse: String = "收起候選"
        override val stickRadarOutOfZone: String = "推入亮區"
        override val stickRadarLockedAxis: String = "回中解鎖"
        override val stickRadarCooldown: String = "防彈冷卻"
    }

    override val overlays: OverlayStrings = object : OverlayStrings {
        override val shelfTitle: String = "⚡ AI 快捷欄"
        override val shelfModeDirectSend: String = "⏎ 直送"
        override val shelfModeFill: String = "✏️ 填入"
        override val shelfStagingHeaderPrefix: String = "暫存 · 路徑與剪貼"
        override val shelfEmptyHint: String = "上傳檔案/白板路徑或終端複製後將自動暫存於此"
        override val shelfBadgePath: String = "路徑"
        override val shelfBadgeClip: String = "剪貼"
        override val shelfCapsuleHistory: String = "^R 歷史"
        override val shelfCapsuleClearScreen: String = "清屏"

        override val whiteboardExpandOpen: String = "⛶ 開啟白板"
        override val whiteboardPaste: String = "📋 貼圖"
        override val whiteboardPickPhoto: String = "🖼 底圖"
        override val whiteboardPick: String = "📎 傳檔案"
        override val whiteboardUpload: String = "🚀 傳圖"
        override val whiteboardUploadingCompact: String = "⏳..."
        override val whiteboardEmptyGlassHint: String = "🎨 塗鴉 / 傳檔案填路徑"
        override val whiteboardEmptyPlainHint: String = "塗鴉或貼圖"
        override val whiteboardModalTitle: String = "🎨 速塗白板"
        override val whiteboardToolPen: String = "✎ 畫筆"
        override val whiteboardToolArrow: String = "↗ 箭頭"
        override val whiteboardToolEraser: String = "⌫ 橡皮"
        override val whiteboardToolLasso: String = "◯ 圈擦"
        override val whiteboardUndo: String = "↺ 復原"
        override val whiteboardClear: String = "🗑 清空"
        override val whiteboardRemoveBg: String = "✕ 去底圖"
        override val whiteboardUploadingFull: String = "⏳ 上傳中..."
        override val whiteboardUploadAndInsert: String = "🚀 傳圖填路徑"
        override val whiteboardSendToTheater: String = "🎭 入戲"
        override val whiteboardCollapse: String = "✕ 收合"

        override val telemetryLocalTitle: String = "本機"
        override val telemetryTargetRemote: String = "遠端"
        override val telemetryTargetLocal: String = "本機"
        override val telemetryConnectingSsh: String = "正在連線 SSH..."
        override val telemetryNotConnected: String = "工作階段未連線"
        override val telemetryCollecting: String = "📊 擷取監控資料..."
        override val telemetryTimeout: String = "採樣逾時"
        override val telemetrySampleFailed: String = "採樣失敗"
        override val telemetryDisconnected: String = "未連線"

        override val herdrBoardModalTitle: String = "📡 即時看板"
        override val herdrBoardPickerFallback: String = "hc 工作階段"
        override val herdrBoardSshNotConnected: String = "工作階段未連線"
        override val herdrBoardSshConnecting: String = "正在連線 SSH..."
        override val herdrBoardHcMissingTitle: String = "遠端未安裝 hc"
        override val herdrBoardHcMissingHint: String = "需先安裝 herdr-core (hc) 並加入 PATH"
        override val herdrBoardNoLiveTitle: String = "尚無作用中 hc 工作階段"
        override val herdrBoardNoLiveHint: String = "在遠端啟動 hc run 後點 ↻ 重新整理"
        override val herdrBoardCollecting: String = "📡 正在訂閱 hc 工作階段..."
        override val herdrBoardTimeout: String = "採樣逾時"
        override val herdrBoardReadFailed: String = "讀取失敗"
        override val herdrBoardClose: String = "✕ 收合"
        override val herdrBoardModeLive: String = "實況"
        override val herdrBoardModeSummary: String = "摘要"
        override val herdrBoardZoomReset: String = "復原"

        override val readerKaleidoActiveLabel: String = "◈ 彩墨"
        override val readerKaleidoIdleLabel: String = "彩墨"
        override val readerCopied: String = "✓ 已複製"
        override val readerPrevPage: String = "上頁"
        override val readerNextPage: String = "下頁"
        override val readerPageProgressFullPrefix: String = "第 "
        override val readerPageProgressFullMid: String = " 頁"
        override val readerEmptyHiddenProcess: String = "目前已隱藏過程輸出，尚無內文內容"
        override val readerEmptyNoText: String = "目前終端尚無可閱讀的文字輸出"
        override val readerShowProcess: String = "顯示含過程內容"
        override val readerDefaultTitle: String = "終端閱讀"
        override val readerSourceHctJson: String = "hct 語意擷取"
        override val readerSourceHctScreen: String = "終端螢幕擷取（已去框）"
        override val readerSourceTerminal: String = "終端輸出擷取"
        override val readerSourceHerdr: String = "herdr-core"
        override val readerRefresh: String = "重新整理"
        override val readerRefreshing: String = "正在重新整理"
        override val readerJumpLatest: String = "最新 ⤓"
        override val readerCompactLabel: String = "精簡"
        override val readerRawLabel: String = "原文"
        override val readerTopLabel: String = "⤒ 頂部"
        override val readerMoreSettings: String = "更多設定"
        override val readerFontSizeLabel: String = "字號"
        override val readerCopyAll: String = "複製全文"
        override val readerCopySelection: String = "複製選取"
        override val readerSelectionCopied: String = "✓ 已複製選取"
        override val readerSourcePrefix: String = "來源："
        override val readerKaleidoLabel: String = "彩墨點綴"
        override val readerToggleOn: String = "開啟"
        override val readerToggleOff: String = "關閉"
        override val readerTurnLatest: String = "最新"
        override val readerTurnPrevious: String = "上一則"
        override val readerTurnEarlier: String = "更早"
        override val readerPrevTurn: String = "上一則"
        override val readerNextTurn: String = "下一則"
        override val readerExpandProgressPrefix: String = "展開過程回覆 ("
        override val readerCollapseProgressPrefix: String = "收起過程回覆 ("
        override val readerProgressCountSuffix: String = " 段)"
        override val readerTurnNoBodyYet: String = "此對話尚無正文回覆"
        override val readerCopyTurn: String = "複製本則"
        override val readerPromptExpand: String = "展開提問"
        override val readerPromptCollapse: String = "收起提問"
        override val readerSpanDualScreen: String = "串屏"
        override val readerSingleScreen: String = "單屏"

        override val screensaverActiveBadge: String = "DuoShell 運作中 · 未鎖屏"
        override val screensaverWakeHint: String = "輕觸螢幕任意位置喚醒 · 請勿按電源鍵"
        override val screensaverNoSession: String = "無作用中終端"
        override val screensaverNoSessionWake: String = "○ 尚無作用中終端 · 輕觸螢幕喚醒"
        override val screensaverDefaultSession: String = "終端工作階段"
        override val screensaverOutputActive: String = "⚡ 終端輸出捲動中 · 輕觸螢幕喚醒"
        override val screensaverQuiet: String = "✓ 終端已靜默 · 輕觸螢幕喚醒"
        override val screensaverQuietDurationPrefix: String = "✓ 終端已靜默 "
        override val screensaverIdleLabel: String = "待命"
        override val screensaverWakeSuffix: String = " · 輕觸螢幕喚醒"

        override val voiceListening: String = "正在聆聽..."
        override val voiceSpeakNow: String = "請開始說話..."
        override val voiceServiceUnavailable: String = "語音辨識服務無法使用"
    }

    override val enums: EnumLabelStrings = object : EnumLabelStrings {
        override val appLanguages: Map<AppLanguage, String> = mapOf(
            AppLanguage.FOLLOW_SYSTEM to "跟隨系統",
            AppLanguage.ZH_CN to "简体中文",
            AppLanguage.ZH_TW to "繁體中文",
            AppLanguage.EN to "English"
        )
        override val visualThemes: Map<DeckVisualTheme, String> = mapOf(
            DeckVisualTheme.NEON_LIQUID_GLASS to "霓虹液態玻璃",
            DeckVisualTheme.CLASSIC_CHARCOAL to "經典暗灰",
            DeckVisualTheme.PAPER_PARCHMENT to "書本護眼淺色",
            DeckVisualTheme.EINK_MONOCHROME to "墨水屏黑白"
        )
        override val terminalSchemes: Map<TerminalColorScheme, String> = mapOf(
            TerminalColorScheme.FOLLOW_VISUAL_THEME to "跟隨整套主題",
            TerminalColorScheme.CYBERDECK_DARK to "賽博深空",
            TerminalColorScheme.BOOK_PAPER_WARM to "米黃道林紙",
            TerminalColorScheme.BOOK_PAPER_IVORY to "羊皮地圖",
            TerminalColorScheme.GRUVBOX_LIGHT to "Gruvbox 淺色",
            TerminalColorScheme.SOLARIZED_LIGHT to "Solarized 淺色",
            TerminalColorScheme.EVERFOREST_LIGHT to "Everforest 淺色",
            TerminalColorScheme.CATPPUCCIN_LATTE to "Catppuccin 拿鐵",
            TerminalColorScheme.ROSE_PINE_DAWN to "Rosé Pine 晨曦",
            TerminalColorScheme.GITHUB_LIGHT to "GitHub 淺色",
            TerminalColorScheme.EINK_MONOCHROME to "墨水屏純白高對比",
            TerminalColorScheme.NORD_FROST to "Nord 極霜",
            TerminalColorScheme.GRUVBOX_DARK to "Gruvbox 深色",
            TerminalColorScheme.TOKYO_NIGHT to "Tokyo Night",
            TerminalColorScheme.AMBER_PHOSPHOR to "琥珀螢光"
        )
        override val terminalPaletteNames: Map<TerminalPaletteId, String> = mapOf(
            TerminalPaletteId.CYBERDECK_DARK to "賽博深空",
            TerminalPaletteId.BOOK_PAPER_WARM to "米黃道林紙",
            TerminalPaletteId.BOOK_PAPER_IVORY to "羊皮地圖",
            TerminalPaletteId.GRUVBOX_LIGHT to "Gruvbox 淺色",
            TerminalPaletteId.SOLARIZED_LIGHT to "Solarized 淺色",
            TerminalPaletteId.EVERFOREST_LIGHT to "Everforest 淺色",
            TerminalPaletteId.CATPPUCCIN_LATTE to "Catppuccin 拿鐵",
            TerminalPaletteId.ROSE_PINE_DAWN to "Rosé Pine 晨曦",
            TerminalPaletteId.GITHUB_LIGHT to "GitHub 淺色",
            TerminalPaletteId.NORD_FROST to "Nord 極霜",
            TerminalPaletteId.GRUVBOX_DARK to "Gruvbox 深色",
            TerminalPaletteId.TOKYO_NIGHT to "Tokyo Night",
            TerminalPaletteId.AMBER_PHOSPHOR to "琥珀螢光",
            TerminalPaletteId.EINK_MONOCHROME to "墨水屏純白高對比",
            TerminalPaletteId.EINK_KALEIDO to "墨水屏 Kaleido 彩墨點綴"
        )
        override val screenOrientationModes: Map<ScreenOrientationMode, String> = mapOf(
            ScreenOrientationMode.FOLLOW_SYSTEM to "跟隨系統",
            ScreenOrientationMode.LOCK_LANDSCAPE to "鎖定橫向",
            ScreenOrientationMode.LOCK_PORTRAIT to "鎖定直向"
        )
        override val dualScreenModes: Map<DualScreenMode, String> = mapOf(
            DualScreenMode.AUTO to "自動",
            DualScreenMode.ON to "開啟",
            DualScreenMode.OFF to "關閉"
        )
        override val dualScreenRoles: Map<DualScreenRole, String> = mapOf(
            DualScreenRole.TERMINAL_ON_SECONDARY to "副螢幕終端 / 主螢幕鍵盤",
            DualScreenRole.TERMINAL_ON_PRIMARY to "主螢幕終端 / 副螢幕鍵盤"
        )
        override val dualScreenSecondaryThemes: Map<DualScreenSecondaryTheme, String> = mapOf(
            DualScreenSecondaryTheme.AUTO to "自動（墨水副螢幕最佳化）",
            DualScreenSecondaryTheme.FOLLOW_MAIN to "跟隨主螢幕",
            DualScreenSecondaryTheme.EINK_MONOCHROME to "墨水純白高對比"
        )
        override val deckLayoutStyles: Map<DeckLayoutStyle, String> = mapOf(
            DeckLayoutStyle.STREAMLINED to "精簡甲板（推薦）",
            DeckLayoutStyle.CLASSIC to "經典舊佈局"
        )
        override val dockToolActions: Map<DockToolAction, String> = mapOf(
            DockToolAction.HAND_MODE to "單雙手切換",
            DockToolAction.LAYOUT_LOCK to "解鎖 / 鎖定佈局",
            DockToolAction.SCREENSAVER to "手動息屏保護",
            DockToolAction.SSH_SYNC to "單向同步 .ssh",
            DockToolAction.SETTINGS to "系統設定"
        )
        override val handModes: Map<DeckHandMode, String> = mapOf(
            DeckHandMode.SPLIT to "雙側分體",
            DeckHandMode.LEFT_ONE_HANDED to "左側單手",
            DeckHandMode.RIGHT_ONE_HANDED to "右側單手"
        )
        override val inputScenarios: Map<dev.duoshell.app.settings.DeckInputScenario, String> = mapOf(
            dev.duoshell.app.settings.DeckInputScenario.SPLIT to "雙手",
            dev.duoshell.app.settings.DeckInputScenario.LEFT_ONE_HANDED to "左手",
            dev.duoshell.app.settings.DeckInputScenario.RIGHT_ONE_HANDED to "右手",
            dev.duoshell.app.settings.DeckInputScenario.PORTRAIT to "直向",
            dev.duoshell.app.settings.DeckInputScenario.DUAL_SCREEN to "雙螢幕"
        )
        override val soundStyles: Map<KeySoundStyle, String> = mapOf(
            KeySoundStyle.MECHANICAL to "經典機械軸",
            KeySoundStyle.ARCADE_COMBO to "街機連擊",
            KeySoundStyle.RETRO_8BIT to "8-Bit 復古",
            KeySoundStyle.SCIFI_SYNTH to "科幻合成",
            KeySoundStyle.GRAND_PIANO to "三角鋼琴",
            KeySoundStyle.GUZHENG to "國風古箏",
            KeySoundStyle.KALIMBA_MUSIC_BOX to "八音盒·拇指琴",
            KeySoundStyle.MARIMBA_HANDPAN to "馬林巴·空靈鼓",
            KeySoundStyle.JAZZ_RHODES to "爵士電鋼",
            KeySoundStyle.HARP_NYLON to "豎琴·古典吉他",
            KeySoundStyle.BRONZE_CHIME_JADE to "編鐘·玉磬",
            KeySoundStyle.ACOUSTIC_DRUM_KIT to "原聲架子鼓",
            KeySoundStyle.BAND_ENSEMBLE to "樂隊混搭"
        )
        override val keyZones: Map<KeyInstrumentZone, String> = mapOf(
            KeyInstrumentZone.LETTER to "字母 / 拼音",
            KeyInstrumentZone.NUMBER to "數字鍵",
            KeyInstrumentZone.SYMBOL to "標點 / 符號",
            KeyInstrumentZone.FUNCTION to "功能 / 大鍵"
        )
        override val bayModuleShort: Map<DeckBayModule, String> = mapOf(
            DeckBayModule.WHITEBOARD to "白板",
            DeckBayModule.TELEMETRY to "監控",
            DeckBayModule.LIVE_BOARD to "看板",
            DeckBayModule.TRACKPAD to "觸控",
            DeckBayModule.QUICK_SHELF to "快捷",
            DeckBayModule.THEATER to "劇場",
            DeckBayModule.NONE to "關閉"
        )
        override val bayModuleSettings: Map<DeckBayModule, String> = mapOf(
            DeckBayModule.WHITEBOARD to "🎨 白板",
            DeckBayModule.TELEMETRY to "📊 監控",
            DeckBayModule.LIVE_BOARD to "📡 看板",
            DeckBayModule.TRACKPAD to "⇅ 觸控板",
            DeckBayModule.QUICK_SHELF to "⚡ 快捷欄",
            DeckBayModule.THEATER to "🎭 劇場",
            DeckBayModule.NONE to "✕ 關閉"
        )
        override val theaterMatchups: Map<TheaterMatchup, String> = mapOf(
            TheaterMatchup.GUAN_YU_VS_QIN_QIONG to "⚔️ 關公戰秦瓊",
            TheaterMatchup.WUKONG_VS_SUPERMAN to "⚡ 齊天戰星俠",
            TheaterMatchup.CYBER_DUNGEON_ROGUE to "🗡️ 賽博地牢",
            TheaterMatchup.NEON_PACHINKO_REACTOR to "🫧 彈珠反應堆",
            TheaterMatchup.ORBITAL_MISSILE_DEFENSE to "🚀 軌道防空陣",
            TheaterMatchup.CYBER_BONGO_CAT to "🐈 賽博駭客貓",
            TheaterMatchup.GHIBLI_MEADOW_TRAIN to "🌿 風之丘列車",
            TheaterMatchup.CALCIFER_COZY_HEARTH to "🔥 暖爐小火靈",
            TheaterMatchup.MAGICAL_STAR_CIRCLE to "🪄 星月法陣",
            TheaterMatchup.LOFI_RAINY_STUDY to "🍵 雨夜讀書少女",
            TheaterMatchup.SKY_SAKURA_ISLAND to "🌸 雲海櫻花島",
            TheaterMatchup.SKETCH_PHYSICS_SANDBOX to "🫧 物理塗鴉箱",
            TheaterMatchup.EINK_POETRY_SCROLL to "🛶 寒江詩卷",
            TheaterMatchup.EINK_ZEN_BAMBOO to "🎋 水墨枯山水",
            TheaterMatchup.EINK_FLIP_HOURGLASS to "⏳ 翻頁鐘沙漏",
            TheaterMatchup.EINK_BONSAI_GROWTH to "🌱 像素盆栽"
        )
        override val rotationModeChip: Map<TheaterRotationMode, String> = mapOf(
            TheaterRotationMode.OFF to "📌 固定",
            TheaterRotationMode.ALL to "🔁 全部",
            TheaterRotationMode.COZY_ANIME to "🌸 治癒",
            TheaterRotationMode.CYBER_ARCADE to "⚔️ 街機",
            TheaterRotationMode.EINK_INK to "🖋️ 墨水"
        )
        override val rotationModeSettings: Map<TheaterRotationMode, String> = mapOf(
            TheaterRotationMode.OFF to "📌 固定目前",
            TheaterRotationMode.ALL to "🔁 全部輪替",
            TheaterRotationMode.COZY_ANIME to "🌸 治癒二次元輪替",
            TheaterRotationMode.CYBER_ARCADE to "⚔️ 賽博街機輪替",
            TheaterRotationMode.EINK_INK to "🖋️ 墨水極簡輪替"
        )
        override val theaterIntensities: Map<BattleIntensity, String> = mapOf(
            BattleIntensity.STANDOFF to "對峙",
            BattleIntensity.SKIRMISH to "交鋒",
            BattleIntensity.CLIMAX to "高潮",
            BattleIntensity.FINISHER to "終結"
        )
        override val oledBrightnessPresets: Map<OledScreensaverBrightnessPreset, String> = mapOf(
            OledScreensaverBrightnessPreset.NIGHT_DIM to "夜視極暗 5%",
            OledScreensaverBrightnessPreset.STANDARD to "標準護眼 15%（預設）",
            OledScreensaverBrightnessPreset.BRIGHT_CLEAR to "明亮防誤認 30%"
        )
        override val powerModeLabels: Map<BackgroundPowerMode, String> = mapOf(
            BackgroundPowerMode.BALANCED to "智慧平衡（預設）",
            BackgroundPowerMode.POWER_SAVER to "極速省電",
            BackgroundPowerMode.LONG_KEEPALIVE to "長連保活"
        )
        override val powerModeDescriptions: Map<BackgroundPowerMode, String> = mapOf(
            BackgroundPowerMode.BALANCED to
                "退至背景後掛起前景保活通知並放寬 SSH 心跳至 60 秒（不長持 WakeLock）；若系統休眠斷線，回前景自動靜默重連",
            BackgroundPowerMode.POWER_SAVER to
                "退至背景立即釋放 WakeLock 並暫停背景主動心跳以最大化省電；切回前景時自動靜默重連已中斷的 SSH 工作階段",
            BackgroundPowerMode.LONG_KEEPALIVE to
                "退至背景依所選上限持有有限時長 WakeLock 與高頻心跳維持長任務（受 Android 15 dataSync 前景服務約 6 小時上限約束）"
        )
        override val t9Categories: Map<T9SymbolCategory, String> = mapOf(
            T9SymbolCategory.COMMON to "常用",
            T9SymbolCategory.CHINESE to "中文",
            T9SymbolCategory.ENGLISH_CLI to "CLI",
            T9SymbolCategory.ENGLISH to "英文",
            T9SymbolCategory.PAIR to "成對",
            T9SymbolCategory.MATH_UNIT to "數學/單位",
            T9SymbolCategory.SEQUENCE to "序號",
            T9SymbolCategory.ARROW_SPECIAL to "箭頭/特殊",
            T9SymbolCategory.GREEK_PHONETIC to "希臘/注音"
        )
        override val connectionStates: Map<ConnectionState, String> = mapOf(
            ConnectionState.CONNECTED to "已連線",
            ConnectionState.CONNECTING to "連線中",
            ConnectionState.SANDBOX to "沙盒",
            ConnectionState.ERROR to "連線異常",
            ConnectionState.DISCONNECTED to "未連線"
        )
        override val connectionDropped: String = "已斷線"
        override val connectionReconnecting: String = "重連中"
        override val screensaverStates: Map<ConnectionState, String> = mapOf(
            ConnectionState.SANDBOX to "沙盒",
            ConnectionState.CONNECTING to "連線中",
            ConnectionState.CONNECTED to "已連線",
            ConnectionState.DISCONNECTED to "已斷線",
            ConnectionState.ERROR to "連線異常"
        )
        override val endpointErrors: Map<EndpointErrorKind, String> = mapOf(
            EndpointErrorKind.EMPTY to "備用位址不可為空",
            EndpointErrorKind.WHITESPACE to "位址不可包含空白字元",
            EndpointErrorKind.CONTAINS_USER to "請僅填寫主機名稱或 IP，無需包含 user@",
            EndpointErrorKind.INVALID_HOST_CHARS to "主機名稱或 IP 格式無效",
            EndpointErrorKind.IPV6_BRACKET_FORMAT to "IPv6 方括號格式無效",
            EndpointErrorKind.IPV6_INVALID_INNER to "方括號內必須是有效的 IPv6 位址",
            EndpointErrorKind.IPV6_PORT_FORMAT to "IPv6 後僅支援 :port 連接埠格式",
            EndpointErrorKind.INVALID_PORT_RANGE to "連接埠必須在 1-65535 之間",
            EndpointErrorKind.IPV6_BRACKET_POSITION to "IPv6 括號位置無效",
            EndpointErrorKind.EMPTY_HOST to "主機名稱或 IP 不可為空",
            EndpointErrorKind.MISSING_PORT_AFTER_COLON to "冒號後缺少連接埠號",
            EndpointErrorKind.GENERIC to "位址格式無效"
        )
        override val sketchStatusMessages: Map<SketchStatusCode, String> = mapOf(
            SketchStatusCode.CLEARED_BACKGROUND to "已清除底圖",
            SketchStatusCode.BACKGROUND_LOADED to "✓ 已載入底圖",
            SketchStatusCode.NO_ACTIVE_SESSION to "目前工作階段未連線，無法上傳",
            SketchStatusCode.PATH_INSERTED to "✓ 已填入路徑",
            SketchStatusCode.CLIPBOARD_NO_IMAGE to "剪貼簿中無可用圖片",
            SketchStatusCode.IMAGE_DECODE_FAILED to "圖片解碼失敗",
            SketchStatusCode.UPLOAD_FAILED to "上傳失敗",
            SketchStatusCode.FILE_UPLOADING to "⏳ 正在傳輸檔案...",
            SketchStatusCode.FILE_READ_FAILED to "無法讀取所選檔案",
            SketchStatusCode.FILE_NO_PERMISSION to "缺少檔案讀取權限",
            SketchStatusCode.FILE_TOO_LARGE to "檔案過大（上限 100 MiB）",
            SketchStatusCode.FILE_PICKER_UNAVAILABLE to "無法開啟系統檔案選擇器",
            SketchStatusCode.THEATER_SCENE_EMPTY to "請先繪製筆跡再入戲",
            SketchStatusCode.THEATER_SCENE_APPLIED to "🎭 塗鴉已匯入物理劇場",
            SketchStatusCode.CLIPBOARD_PNG_COPIED to "✓ 已複製 PNG 到剪貼簿"
        )
    }

    override val systemIme: SystemImeStrings = object : SystemImeStrings {
        override val toggleImeLabel: String = "展開或收合系統鍵盤"
        override val switchModeChip: String = "切模式"
        override val keyboardModeSectionTitle: String = "鍵盤輸入模式"
        override val keyboardModeSectionDesc: String =
            "在整合 DuoIME（預設，Rime / 手寫 / 語音）、經典內建鍵盤與直連系統輸入法之間一鍵切換"
        override val keyboardModeSplitInvariantNote: String =
            "11 吋橫向雙手分裂鍵盤始終維持經典模式（engine-lite）；彈窗輸入始終使用系統輸入法。"
        override val keyboardModeQuickSwitchPrefix: String = "鍵盤模式"
        override val keyboardModeLabels: Map<KeyboardMode, String> = mapOf(
            KeyboardMode.INTEGRATED_DUOIME to "整合 DuoIME（預設）",
            KeyboardMode.CLASSIC to "經典鍵盤",
            KeyboardMode.SYSTEM_IME to "系統輸入法"
        )
        override val keyboardModeDescriptions: Map<KeyboardMode, String> = mapOf(
            KeyboardMode.INTEGRATED_DUOIME to
                "內嵌完整 DuoIME 鍵盤，支援 Rime（自動退回 Lite）、手寫 OCR、離線/線上語音與終端快捷列",
            KeyboardMode.CLASSIC to "DuoShell 原生終端鍵盤與輕量拼音引擎，維持原有手感與版面",
            KeyboardMode.SYSTEM_IME to
                "逐鍵直傳終端輸入流，接入任意系統輸入法並配備 Vim/CLI 擴展鍵列與手把相容"
        )
        override val integratedDuoImeRolloutTitle: String = "預設鍵盤已切換為整合 DuoIME"
        override val integratedDuoImeRolloutMessage: String =
            "已啟用 Rime / 手寫 / 語音一體化鍵盤，隨時可在快捷選單或設定中一鍵切回經典鍵盤。"
        override val integratedDuoImeRolloutSwitchClassic: String = "切回經典鍵盤"
        override val integratedDuoImeRolloutDismiss: String = "知道了"
        override val duoImeSdkSectionTitle: String = "DuoIME 引擎、手寫與語音設定"
        override val duoImeSdkSectionDesc: String =
            "主題、高度、雙螢幕配置與按鍵音振由 DuoShell 統一管理；引擎後端、Rime 方案、手寫與語音模型於此設定。"
        override val quickInputsSectionTitle: String = "快捷條常用輸入"
        override val quickInputsSectionDesc: String =
            "短按填入文字，長按直接回車發送（最多 10 項），顯示於 DuoIME 頂部快捷條中。"
        override val quickInputsPlaceholder: String = "例如 /usage"
        override val quickInputsAddAction: String = "新增"
        override val quickInputsResetDefaults: String = "恢復預設"
        override val quickInputsEmptyHint: String = "暫未配置常用輸入"
        override val quickInputsMoveUpDesc: String = "上移"
        override val quickInputsMoveDownDesc: String = "下移"
        override val quickInputsDeleteDesc: String = "刪除"
        override val openSourceNoticesTitle: String = "第三方開源授權聲明"
        override val openSourceNoticesDesc: String =
            "DuoShell 內嵌或按需載入的終端通訊、密碼學、字型、UI 框架與輸入/語音元件授權資訊"
        override val openSourceNoticeEntries: List<Pair<String, String>> = listOf(
            "DuoIME SDK" to "BSD-3-Clause — 嵌入式鍵盤介面、執行環境與 Rime/Lite/手寫/語音模組",
            "librime" to "BSD-3-Clause — Rime 中州韻輸入法核心引擎庫",
            "OpenCC" to "Apache-2.0 — 簡繁中文轉換詞庫與引擎",
            "ONNX Runtime" to "MIT — 本機端側神經網路推論引擎（手寫與離線語音）",
            "PaddleOCR PP-OCRv5" to "Apache-2.0 — 按需下載的離線手寫 OCR 模型",
            "FunASR SenseVoice / Paraformer" to "Apache-2.0 / FunASR 模型授權 — 按需下載的離線語音辨識模型",
            "JSch (mwiede fork)" to "BSD-3-Clause — SSH2 與 SFTP 用戶端協定堆疊",
            "BouncyCastle" to "MIT — Ed25519、ECDSA 與 RSA 密碼學基礎函式庫",
            "Maple Mono NF CN" to "SIL OFL 1.1 — 內建終端等寬與中日韓 Nerd Font 字型",
            "AndroidX, Jetpack Compose & Kotlin" to "Apache-2.0 — Android UI 工具組、協程與序列化執行環境"
        )
    }
}
