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

object AppStringsZhCn : AppStrings {
    override val effectiveLanguage: AppLanguage = AppLanguage.ZH_CN

    override val common: CommonStrings = object : CommonStrings {
        override val close: String = "关闭"
        override val cancel: String = "取消"
        override val confirm: String = "确认"
        override val done: String = "完成"
        override val back: String = "返回"
        override val deleteShort: String = "删除"
        override val edit: String = "编辑"
        override val connect: String = "连接"
        override val retry: String = "重试"
        override val off: String = "关闭"
        override val on: String = "开启"
        override val none: String = "无"
        override val secondShortSuffix: String = "秒"
        override val minuteUnit: String = "分钟"
        override val hourUnit: String = "小时"
        override val secondUnit: String = "秒"
    }

    override val settings: SettingsStrings = object : SettingsStrings {
        override val dialogTitle: String = "DuoShell 设置"
        override val dialogSubtitleVersionPrefix: String = "版本 v"
        override val resetDefaultsButton: String = "恢复默认设置"
        override val resetConfirmTitle: String = "恢复默认设置？"
        override val resetConfirmBody: String =
            "将把外观配色、键盘尺寸比例、多功能板、输入法选项、防烧屏与后台策略恢复为默认值（保留当前语言与已保存 SSH 主机）。"
        override val resetConfirmAction: String = "确认恢复"

        override val categoryGeneralTitle: String = "常规与语言"
        override val categoryAppearanceTitle: String = "外观与护眼"
        override val categoryLayoutTitle: String = "键盘布局与尺寸"
        override val categoryImeTitle: String = "输入法"
        override val categoryAudioGesturesTitle: String = "音效、触感与手势"
        override val categoryBayTheaterTitle: String = "多功能板与剧场"
        override val categoryPowerTitle: String = "后台连接与省电"

        override val languageSectionTitle: String = "界面语言"
        override val languageSectionDesc: String = "选择全局界面语言；跟随系统将依据当前系统地区自动匹配简体中文、繁體中文或 English"
        override val languageFollowSystemActivePrefix: String = "当前生效："
        override val resetSectionTitle: String = "重置配置"
        override val resetSectionDesc: String = "一键将键盘人体工学、配色、多功能板及输入法参数恢复为出厂推荐值"
        override val versionSectionTitle: String = "应用版本与构建"
        override val versionSummaryPrefix: String = "构建号 "
        override val privacyPolicyTitle: String = "隐私与数据安全说明"
        override val privacyPolicySubtitle: String = "本地优先架构、零广告追踪与权限使用说明"
        override val privacyPolicySections: List<Pair<String, String>> = listOf(
            "1. 本地优先与 SSH 密钥库" to
                "所有 SSH 主机配置、密码与私钥均通过 Android Keystore（AES-256-GCM）仅在设备本地加密存储，绝不上传任何开发者服务器；网络仅直连您自行配置的目标主机。",
            "2. 零广告与零行为追踪" to
                "DuoShell 不含任何广告 SDK、第三方统计分析或后台遥测，不收集或共享按键内容、终端输出与主机信息。",
            "3. 麦克风与语音输入" to
                "仅当您主动点击语音输入时才按需请求录音权限；离线模式在设备端本地识别，在线模式仅发送至您选择的语音识别服务。",
            "4. 按需下载模型权重" to
                "手写识别与离线语音模型仅为可选数据权重文件，仅在您于输入法设置中主动点击下载时获取，不在运行时下载可执行代码。",
            "5. 后台保活与数据清除" to
                "前台保活服务与通知仅用于按需维持活跃 SSH 连接；您随时可在应用内删除主机与密钥，或通过卸载应用彻底清除全部本地数据。"
        )

        override val visualThemeLabel: String = "整套视觉主题："
        override val neonGlassIntensityLabel: String = "霓虹极光与玻璃折射强度："
        override val terminalPaletteLabel: String = "终端配色方案："
        override val terminalPaletteFollowingPrefix: String = "当前随整套主题 → "
        override val terminalPaletteOverridePrefix: String = "已独立覆盖 → "
        override val terminalPaletteOverrideSuffix: String = "（键盘与外壳主题不变）"
        override val kaleidoAccentTitle: String = "Kaleido 彩墨套印点缀模式"
        override val kaleidoAccentDesc: String =
            "保持 95% 黑白锐利底纸与正文，仅对状态标记、Diff 边线、标题/引用/告警边框及低配额做高对比深彩点缀"
        override val terminalFontSizeLabel: String = "终端字号："
        override val agentProcessFontScaleLabel: String = "Agent 思考/工具字号："
        override val agentProcessFontScaleOff: String = "100%（关闭）"

        override val oledSectionTitle: String = "OLED 防烧屏与伪屏保"
        override val pixelOrbitTitle: String = "像素微位移防烧屏"
        override val pixelOrbitDesc: String = "每 90 秒按 ±2px 12 点环轻微偏移双侧键盘与窄边轨，保持终端 PTY 尺寸稳定"
        override val deckAutoDimTitle: String = "空闲键盘暗化："
        override val deckAutoDimDesc: String = "空闲后将键盘渐暗至 15% 亮度（终端保持常亮），轻触任意键即瞬时唤醒并输入"
        override val oledScreensaverTitle: String = "自动纯黑伪屏保："
        override val oledScreensaverDesc: String =
            "空闲后切换至 #000000 纯黑高辨识度防烧屏界面（SSH 持续保活），轻触屏幕零误触唤醒"
        override val screensaverVisibilityTitle: String = "伪屏保可见亮度："
        override val screensaverVisibilityDesc: String =
            "提升伪屏保时钟与运行状态边框亮度，避免误认已熄屏而误按物理电源键（背景维持纯黑防烧屏）"

        override val screenOrientationLabel: String = "屏幕方向："
        override val screenOrientationDesc: String =
            "默认跟随系统自由旋转；可在平板或掌机上手动锁定横屏或竖屏"
        override val dualScreenModeLabel: String = "双屏模式："
        override val dualScreenModeDesc: String =
            "检测到副屏（如双屏掌机或墨水副屏）时自动分屏显示终端与键盘"
        override val dualScreenRoleLabel: String = "双屏画面分配："
        override val dualScreenRoleDesc: String =
            "决定终端与键盘各自放在主屏还是副屏，也可随时点击 ⇄ 互换"
        override val dualScreenSecondaryThemeLabel: String = "副屏外观主题："
        override val dualScreenSecondaryThemeDesc: String =
            "自动模式会为双屏墨水设备（如 S5 Pro 副屏）启用高对比墨水主题，并保留彩色主屏"
        override val dualScreenRowHeightTitle: String = "双屏 7 行高度分配："
        override val dualScreenRowHeightDesc: String =
            "调节顶部 2 行功能键、4 行主键与底行空格的相对高度；居中为 7 行等高"
        override val dualScreenRowHeightSteps: List<String> =
            listOf("紧凑辅列", "略紧", "7行等高", "略高", "大号辅列")
        override val gamepadShortcutsTitle: String = "掌机手柄终端快捷键"
        override val gamepadShortcutsDesc: String =
            "启用物理方向键、摇杆、肩键、扳机与 ABXY 快捷控制终端（十字键方向、左摇杆上下滚屏/左右 ^b p·n、右摇杆调字号、L1/LB Ctrl 与组合/加速、R1/RB ^b、L2/R2 翻屏、A 回车、B 退出/L1+B 中断/L1+A EOF 双击确认防误触、Start 菜单、Select 切屏）"
        override val gamepadStickRadarTitle: String = "摇杆触发区间指示浮层"
        override val gamepadStickRadarDesc: String =
            "推偏、推幅不足或回弹冷却时在终端角落轻显半透明扇形盘（墨水屏自动降频简画），松手即隐"
        override val deckLayoutStyleLabel: String = "甲板布局风格："
        override val deckLayoutStyleDesc: String =
            "精简甲板采用 5 行主键盘、单行可折叠快捷条与清爽底栏；可随时切回经典旧布局"
        override val handModeLabel: String = "键盘布局模式："
        override val symmetricStretchLabel: String = "左右键盘对称拉伸"
        override val leftDeckWidthLabel: String = "左侧键盘宽度："
        override val rightDeckWidthLabel: String = "右侧键盘宽度："
        override val oneHandedWidthLabel: String = "单手全键盘宽度："
        override val maxWidthCenterInvariantSuffix: String = "，中栏至少 1/3"
        override val sideRailTitle: String = "单手模式对侧混合窄边轨"
        override val sideRailDesc: String =
            "单手模式下在对侧边缘保留可调宽窄轨（44~96dp，默认 48dp；顶部 ESC/^C（二次确认防误触），中部 1:1 符号滚动，底部 ^A 与收起）"
        override val sideRailStateLabel: String = "窄轨状态："
        override val sideRailExpandedPrefix: String = "展开 ("
        override val sideRailCollapsedLabel: String = "收起细条 (16dp)"
        override val sideRailWidthLabel: String = "窄轨宽度（1:1 正方形按键）："
        override val sideRailNarrowWarning: String = "当前窗口过窄，窄轨已自动折叠以保证终端至少占 1/3 屏宽"
        override val keypadHeightLabel: String = "拇指键盘区高度："
        override val bottomLiftLabel: String = "底栏抬升边距："

        override val chineseSchemeLabel: String = "中文输入方案："
        override val chineseSchemeQuanpin: String = "全拼"
        override val chineseSchemeXiaohe: String = "小鹤双拼"
        override val chineseScriptLabel: String = "输出简繁："
        override val chineseScriptSimplified: String = "简体"
        override val chineseScriptTraditional: String = "繁体"
        override val oneHandedT9Title: String = "单手模式中文九宫格智能联动"
        override val oneHandedT9Desc: String =
            "单手模式下切中文自动变身 5×4 大键帽九宫格（上滑输数字），切英文自动恢复 10×6 全键盘"
        override val scenarioKeyboardTitle: String = "5 场景并行键盘模式："
        override val scenarioKeyboardDesc: String =
            "双屏、竖屏与横屏单双手会随设备形态自动切换；除双手固定全键盘外，其余场景均可独立设置全键盘或九宫格"
        override val scenarioSplitRowLabel: String = "双手（横屏）"
        override val scenarioSplitFixedNote: String = "固定 10 列全键盘"
        override val scenarioOneHandedRowLabel: String = "左手 / 右手（共享）"
        override val scenarioPortraitRowLabel: String = "竖屏"
        override val scenarioDualScreenRowLabel: String = "双屏"
        override val scenarioModeQwerty: String = "全键盘"
        override val scenarioModeT9: String = "九宫格"
        override val cursorFollowTitle: String = "光标跟随与行内首选词预览"
        override val cursorFollowDesc: String =
            "候选窗紧贴终端输入光标并在光标处显示下划线首选词预览；手动拖动候选窗自动转为固定位置"
        override val cloudBubbleTitle: String = "灵动浮出云朵候选气泡"
        override val cloudBubbleDesc: String =
            "敲击瞬间从指尖浮出并飘入终端内侧边缘停靠，精简双候选大字可点选且不遮挡键位"
        override val floatingOverlayTitle: String = "中文候选悬浮窗位置"
        override val resetFloatingPosition: String = "重置悬浮位置"
        override val englishBubbleSectionTitle: String = "英文连打回显气泡与终端安全纠错"
        override val englishBubbleTitle: String = "英文快速连打字母气泡"
        override val englishBubbleDesc: String =
            "英文连打时实时显示最近输入的字母串以便核对拼写；停顿 1.5 秒或按回车/空格/符号/数字立即清空，全程零触控遮挡"
        override val englishAutocorrectTitle: String = "空格/标点自动纠错（默认关闭 · 终端安全版）"
        override val englishAutocorrectDesc: String =
            "仅对普通小写英文错拼在按空格或基础标点时自动纠错（紧跟退格可撤回）；默认关闭以保证终端指令原样直通"
        override val englishGuardrailNote: String =
            "终端护栏：密码输入期彻底隐藏并停止采集；Ctrl/Alt/Super、方向键/ESC/Tab、CLI 参数与路径（-rf、./foo、snake_case、sha256）及 Vim/备用屏免疫替换"

        override val keySoundToggleTitle: String = "机械键帽与乐器音效"
        override val keySoundVolumeLabel: String = "按键音量："
        override val keySoundStyleTitle: String = "音效风格"
        override val previewArpeggio: String = "♪ 试听琶音"
        override val previewBandEnsemble: String = "♪ 试听四区合奏"
        override val bandZoneHeader: String = "四区乐队混搭配置（字母 / 数字 / 符号 / 功能键独立音色）"
        override val hapticToggleTitle: String = "按键震动反馈"
        override val hapticStrengthLabel: String = "震动强度："
        override val hapticLevelOff: String = "关闭"
        override val hapticLevelWhisper: String = "极轻"
        override val hapticLevelNight: String = "夜间"
        override val hapticLevelSoft: String = "轻柔"
        override val hapticLevelMedium: String = "适中"
        override val hapticLevelCrisp: String = "清晰"
        override val hapticLevelStrong: String = "强劲"
        override val flickGestureTitle: String = "上下滑动手势输入"
        override val flickGestureDesc: String = "向上或向下滑动触发角标字符或快捷动作，滑回中心可取消；抬手或连打时精确提交"
        override val invertFlickTitle: String = "反转上下滑动方向（自然下拉模式）"
        override val invertFlickDesc: String = "开启后向下拉将顶部角标拉入键帽中心（触发上角标），向上推将底部角标推入中心"
        override val chineseSwipeDownEnglishTitle: String = "中文全键盘字母键下滑直接输入英文"
        override val chineseSwipeDownEnglishDesc: String = "在全拼或双拼模式下，向下轻拨字母键直接输出对应英文字母（不切换中英文状态）"
        override val spacebarScrubTitle: String = "空格键左右滑动移动光标"

        override val upperBayTitle: String = "多功能板"
        override val upperBayDesc: String =
            "提供实时监控、速涂白板（贴图圈画与 SSH 一键传图）、触控板、AI 快捷栏与彩蛋剧场；在双屏与竖屏下可与键盘一键二选一互切"
        override val primaryBayLabel: String = "分体主板 / 单手多功能板："
        override val leftSplitBayLabel: String = "分体左板功能："
        override val dualScreenBoardModuleLabel: String = "双屏多功能板默认功能："
        override val portraitBoardModuleLabel: String = "竖屏多功能板默认功能："
        override val theaterMatchupLabel: String = "剧场对阵剧本："
        override val theaterRotationLabel: String = "剧场自动轮换："
        override val theaterRotationIntervalLabel: String = "轮换间隔："
        override val settingsSectionDualScreenDisplay: String = "双屏显示与主题"
        override val settingsSectionDualScreenDeck: String = "双屏键盘风格与按键尺寸"
        override val settingsSectionLandscapeHandMode: String = "横屏单手 / 双手分体布局"
        override val settingsSectionDualScreenAndGamepad: String = "双屏拓展与手柄快捷键"
        override val settingsSectionOtherScenarioIme: String = "其他场景键盘模式（全键盘 / 九宫格）"
        override val settingsSectionFloatingCandidateFolded: String = "悬浮候选窗位置与云朵气泡（横屏单屏下使用）"
        override val settingsSectionOtherScenarioBoards: String = "其他场景多功能板"
        override val settingsSectionTheater: String = "彩蛋剧场"

        override val powerSectionTitle: String = "后台功耗与保活策略"
        override val powerSectionDesc: String = "应用切至后台或熄屏时自动暂停界面动画、遥测轮询与屏幕唤醒，减少功耗与网络唤醒消耗"
        override val longKeepAliveCapLabel: String = "长连 WakeLock 上限："

        override val summaryLanguageManual: String = "手动指定"
        override val summarySplitSymmetric: String = "对称"
        override val summarySplitCustom: String = "独立"
        override val summarySideRailOn: String = "窄轨开"
        override val summarySideRailOff: String = "窄轨关"
        override val summaryT9On: String = "九宫开"
        override val summaryT9Off: String = "九宫关"
        override val summarySoundOff: String = "静音"
        override val summaryHapticOn: String = "震动开"
        override val summaryHapticOff: String = "震动关"
        override val summaryTheaterPrefix: String = "剧场 "
        override val classicOnlyImeCollapsedTitle: String = "经典键盘专属设置（当前模式未生效）"
        override val classicOnlyImeCollapsedSubtitle: String =
            "仅在切换至经典键盘或单屏横屏分体布局时生效；整合模式请在上方 DuoIME 设置中调整。"
        override val classicOnlyGesturesCollapsedTitle: String = "经典键盘手势开关（当前模式未生效）"
        override val classicOnlyGesturesCollapsedSubtitle: String =
            "整合模式的滑动与空格移光标请在「输入法 → DuoIME 键盘偏好」中设置；此处仅对经典键盘生效。"
        override val remoteMicForwardingTitle: String =
            "远程麦克风转发（Antigravity /record）"
        override val remoteMicForwardingDesc: String =
            "SSH 连接时自动建立反向通道（127.0.0.1:24713），让远程 agy /record 直接使用本机麦克风；仅在录音时开启拾音。"
        override val remoteMicAutoExportTitle: String =
            "登录后自动导出 ANTIGRAVITY_MIC"
        override val remoteMicAutoExportDesc: String =
            "打开 SSH 终端时自动设置环境变量，多台主机无需修改 sshd 配置即可即连即用。"
        override val remoteMicRecordingBadge: String = "● 录音中"
        override val remoteMicPermissionNeededBadge: String = "需麦克风权限"

        override val hardwareKeyboardSectionTitle: String = "外接硬件键盘"
        override val hardwareKeyboardAutoHideTitle: String = "连接硬件键盘时自动隐藏屏幕键盘"
        override val hardwareKeyboardAutoHideDesc: String = "仍可随时点击键盘按钮呼出 DuoIME 进行中文拼音或快捷按键输入。"
        override val iosEngineSectionTitle: String = "DuoIME 引擎状态"
        override val iosHandwritingLabel: String = "手写识别"
        override val iosHandwritingReadyValue: String = "Apple Vision（离线）"
        override val iosWordLearningLabel: String = "词库学习"
        override val iosWordLearningPersistentValue: String = "已持久化"
        override val iosWordLearningSessionOnlyValue: String = "仅本次会话"
        override val iosWordLearningErrorValue: String = "写入异常"
    }

    override val ssh: SshStrings = object : SshStrings {
        override val savedHostsTitle: String = "已保存 SSH 主机"
        override val newHostButton: String = "+ 新建"
        override val hostsListNavButton: String = "主机列表"
        override val noSavedHostsHint: String = "暂无已保存主机。\n请在表单中填写连接信息以接入工作站或云服务器。"
        override val newConnectionTitle: String = "新建 SSH 连接"
        override val editHostTitle: String = "编辑 SSH 主机"
        override val aliasLabel: String = "别名（可选）"
        override val usernameLabel: String = "用户名 *"
        override val hostnameLabel: String = "主机名 / IP *"
        override val hostnamePlaceholder: String = "例如 devbox.local"
        override val portLabel: String = "端口"
        override val portErrorHint: String = "端口 1-65535"
        override val startupCmdLabel: String = "登录后自动命令（如 tmux attach || tmux）"
        override val authLabel: String = "认证方式："
        override val authPasswordChip: String = "密码认证"
        override val authPrivateKeyChip: String = "Ed25519 / RSA 私钥"
        override val authPasswordBadge: String = "密码"
        override val authKeyBadge: String = "私钥"
        override val sshPasswordLabel: String = "SSH 密码（经 Android Keystore 加密）"
        override val saveOnlyButton: String = "仅保存"
        override val saveAndConnectButton: String = "保存并连接 SSH"

        override val fallbackCountSuffix: String = " 备用"
        override val fallbackSectionTitle: String = "备用 IP / 域名列表（按顺序尝试，支持 host:port）"
        override val fallbackAddButton: String = "+ 添加备用"
        override val fallbackEmptyHintPrefix: String = "可选：如 100.64.0.12 或 home.example.com:2222（省略端口时继承主端口 :"
        override val fallbackDuplicateHint: String = "与主地址或前序条目重复，连接时将自动跳过"
        override val fallbackInheritPortPrefix: String = "未填端口，将继承主端口 :"
        override val fallbackRowPlaceholder: String = "100.64.0.12 或 home.example.com:2222"

        override val keyImportFailedPrefix: String = "密钥导入加密库失败："
        override val saveFailedConnectHint: String = "保存失败：Android Keystore 加密不可用，已保留当前草稿且未发起连接"
        override val saveFailedKeepDraftHint: String = "保存失败：Android Keystore 加密不可用，已保留当前草稿与原有凭据"
        override val keyGeneratedNoticePrefix: String = "已生成 Ed25519 密钥并加密存入加密库："
        override val keyGenerateFailedPrefix: String = "生成密钥保存失败："
        override val pubKeyCopiedNotice: String = "已复制公钥，可粘贴至远端 ~/.ssh/authorized_keys"
        override val keyImportedNoticePrefix: String = "已导入并加密绑定密钥："
        override val keyImportErrorPrefix: String = "导入密钥失败："
        override val vaultUnavailableError: String = "SSH 加密库当前不可用"

        override val syncSshButton: String = "⇅ 从电脑同步 .ssh"
        override val vaultBrowserButton: String = "管理密钥"

        override val syncDialogTitle: String = "从电脑同步 .ssh"
        override val syncDialogTitlePrefix: String = "同步 .ssh · "
        override val syncSourcePickerDesc: String =
            "单向只读拉取电脑的 .ssh，自动加密保存并同步主机列表；不会修改电脑端任何文件。"
        override val syncSourceEmptyHint: String =
            "尚未连接或保存任何主机。\n请先新建并连上存有 .ssh 的电脑，再回来同步，即可自动加密导入所有密钥与主机。"
        override val syncActiveSessionLabelPrefix: String = "当前连接："
        override val syncSavedHostsHeader: String = "或从已保存主机同步"
        override val syncActionLabel: String = "同步"
        override val syncInProgressTitle: String = "正在同步 .ssh 并自动加密..."
        override val syncInProgressDesc: String =
            "只从电脑读取，不会改动远端文件；完成后将自动更新主机列表并保留手机端设置。"
        override val syncFailedPrefix: String = "同步失败："
        override val syncFailedRollbackHint: String = "现有密钥与主机列表未受影响。"
        override val syncRetryButton: String = "重试"
        override val syncDoneTitle: String = "✓ 同步完成"
        override val syncAlreadyUpToDateTitle: String = "✓ 已是最新"
        override val syncSummaryFilesUpdatedPrefix: String = "已加密同步 "
        override val syncSummaryFilesUnit: String = " 个 .ssh 文件"
        override val syncSummaryFilesUpToDatePrefix: String = ".ssh 文件已是最新（共 "
        override val syncSummaryFilesUpToDateSuffix: String = " 个）"
        override val syncSummaryNoRemoteFiles: String = "电脑端 .ssh 目录中未找到可同步的文件"
        override val syncSummaryKnownHostsAddedPrefix: String = "已合并 "
        override val syncSummaryKnownHostsAddedSuffix: String = " 条信任主机记录"
        override val syncSummaryHostsPrefix: String = "主机列表："
        override val syncSummaryHostsAddedPrefix: String = "新增 "
        override val syncSummaryHostsUpdatedPrefix: String = "更新 "
        override val syncSummaryHostsUnit: String = " 台"
        override val syncSummaryHostsUpToDatePrefix: String = "主机列表已是最新（"
        override val syncSummaryHostsUpToDateSuffix: String = " 台）"
        override val syncSummaryNoConfigFile: String = "电脑端没有 .ssh/config，仅同步密钥与信任记录"
        override val syncSummaryNoConfigHosts: String = "配置文件中未包含具体主机，主机列表未变更"
        override val syncSummaryUnsupportedJumpPrefix: String = "⚠ 以下主机含跳板参数，手机端目前将以直连方式连接："
        override val syncSummaryFilteredPrefix: String = "已自动跳过 "
        override val syncSummaryFilteredSuffix: String = " 个不适用项目"

        override val authPromptPasswordTitlePrefix: String = "SSH 密码验证 · "
        override val authPromptPasswordField: String = "密码"
        override val authPromptPassphraseTitlePrefix: String = "私钥口令 · "
        override val authPromptPassphraseField: String = "私钥口令"
        override val authPromptHostKeyTitle: String = "首次核验主机指纹"
        override val authPromptHostKeyReject: String = "拒绝并中止"
        override val authPromptHostKeyTrust: String = "信任并写入加密 known_hosts"
        override val authPromptConfirmContinue: String = "确认继续"
        override val authPromptKeyboardInteractivePrefix: String = "交互式认证 · "
        override val authPromptDefaultLabel: String = "响应"
        override val authPromptSubmit: String = "提交"

        override val vaultBrowserTitle: String = "已保存的密钥与 .ssh 文件"
        override val vaultBrowserSubtitle: String = "所有文件均已自动加密保存；此处仅显示名称与大小，可随时删除。"
        override val vaultReadFailedPrefix: String = "读取失败："
        override val vaultEmptyNotice: String = "暂无已保存的密钥或 .ssh 文件。"
        override val vaultKindPrivateKey: String = "私钥"
        override val vaultKindPublicKey: String = "公钥"
        override val vaultKindConfig: String = "配置文件"
        override val vaultKindKnownHosts: String = "信任主机"
        override val vaultKindAuthorizedKeys: String = "授权密钥"
        override val vaultKindOther: String = "文件"

        override val keyGenerateButton: String = "⚡ 生成 Ed25519 密钥对"
        override val keyCopyPublicButton: String = "复制公钥"
        override val keyHideImportField: String = "收起导入框"
        override val keyShowImportField: String = "📥 导入 / 粘贴新私钥"
        override val keyPassphraseLabel: String = "私钥口令（可选）"
        override val keyBoundMissingSuffix: String = "（加密库中未找到）"
        override val keyBoundLegacyNotice: String = "🔒 已绑定旧版密钥（保存时自动转入加密库，绝不展示明文）"
        override val keyBoundStorageHint: String = "字节 • 已加密存储于 Android Keystore 加密库（可多主机共享）"
        override val keyUnbindButton: String = "解绑"
        override val keyPickerHeader: String = "选择加密库已有私钥（允许多个主机绑定同一把密钥）"
        override val keyPickerEmptyHint: String =
            "暂无已存私钥；可点击下方生成新密钥对、粘贴导入，或通过「从电脑同步 .ssh」一键同步。"
        override val keyNameFieldLabel: String = "密钥名称（可选，如 id_work）"
        override val keyPemFieldLabel: String = "粘贴新 PEM / OpenSSH 私钥（遮罩输入，直存加密库）"
        override val keyImportPrivacyHint: String = "按 SHA-256 自动去重存入加密库，保存后立即清空输入内存。"
        override val keyImportBindButton: String = "导入并绑定"
        override val vaultToolsSectionTitle: String = "同步 .ssh 与密钥"
        override val advancedOptionsTitle: String = "高级选项（备用地址 / 启动命令）"

        override val downloadConfirmTitle: String = "确认下载远程文件"
        override val downloadProgressTitle: String = "正在下载文件"
        override val downloadDoneTitle: String = "✓ 下载完成"
        override val downloadFailedTitle: String = "下载失败"
        override val downloadConfirmNotice: String = "收到远程终端下载请求，请在确认后选择保存位置。"
        override val downloadHostLabel: String = "主机"
        override val downloadRemotePathLabel: String = "远程路径"
        override val downloadSizeLabel: String = "大小"
        override val downloadCheckingInfo: String = "正在检查文件信息..."
        override val downloadSymlinkBadge: String = "符号链接目标"
        override val downloadSaveButton: String = "另存到本机..."
        override val downloadOpenNowButton: String = "立即打开"
        override val downloadRetryCheckButton: String = "重新检查"
        override val downloadSuppressedPrefix: String = "已忽略额外 "
        override val downloadSuppressedSuffix: String = " 次连续请求"
        override val downloadSavedPrefix: String = "已保存 "
        override val downloadOpenFailedNotice: String = "未找到可打开此文件的应用，文件已妥善保存。"
        override val downloadErrorNotConnected: String = "当前 SSH 会话未连接，无法拉取文件。"
        override val downloadErrorInvalidPath: String = "远程文件路径无效或包含不安全字符。"
        override val downloadErrorNotFound: String = "远程文件不存在。"
        override val downloadErrorPermissionDenied: String = "没有权限读取该远程文件。"
        override val downloadErrorNotRegularFile: String = "远程路径不是普通文件，已拒绝下载。"
        override val downloadErrorSftpUnavailable: String = "当前主机未开启或无法打开 SFTP 通道。"
        override val downloadErrorTooLarge: String = "远程文件大小超出限制，无法下载。"
        override val downloadErrorTimeout: String = "文件传输超时或连接无响应，已清理未完成文件。"
        override val downloadErrorWriteFailed: String = "无法写入目标保存位置，请重试或更换目录。"
        override val downloadErrorTransferFailed: String = "文件传输中断，未完成文件已清理。"

        override val disconnectButton: String = "断开"
        override val connectedBadge: String = "已连接"
        override val connectingBadge: String = "连接中"
        override val sshPasswordKeychainLabel: String = "SSH 密码（保存于 Apple 钥匙串）"
        override val authPrivateKeyEd25519Chip: String = "Ed25519 密钥"
        override val importSshConfigButton: String = "导入 ~/.ssh/config"
        override val importSshConfigTitle: String = "导入 ~/.ssh/config"
        override val importChooseFileButton: String = "选择 ~/.ssh/config 文件"
        override val importPasteHint: String = "或在下方粘贴 OpenSSH 配置内容（上限 256 KiB）："
        override val importParsePreviewButton: String = "解析并预览主机"
        override val importParserNotesTitle: String = "解析提示"
        override val importPreviewSelectedLabel: String = "项已选"
        override val importSelectedButton: String = "导入所选主机"
        override val importAllDuplicatesNotice: String = "所选主机均已存在，未重复导入。"
        override val importConfigTooLargeError: String = "SSH 配置文件超过 256 KiB 安全上限。"
        override val tofuSectionTitle: String = "受信任主机指纹（TOFU）"
        override val tofuResetButton: String = "重置"
        override val keyDirectPemHint: String = "请粘贴 OpenSSH Ed25519 私钥，或点击生成新密钥对。"
        override val keyDirectPemLabel: String = "OpenSSH Ed25519 私钥（存入钥匙串）"
        override val passwordRequiredError: String = "密码认证模式下请输入密码。"
        override val showPasswordLabel: String = "显示"
        override val hidePasswordLabel: String = "隐藏"
        override val keyGeneratedKeychainNotice: String = "已生成新的 Ed25519 密钥对（保存后存入钥匙串）。"
        override val publicKeySectionHint: String = "公钥（添加到远端 ~/.ssh/authorized_keys）"
    }

    override val deck: DeckUiStrings = object : DeckUiStrings {
        override val sessionLocalFallback: String = "本机"
        override val dockSshCompact: String = "SSH"
        override val dockSshFull: String = "+SSH"
        override val dockVoiceActive: String = "●麦"
        override val dockOneHandedToggle: String = "⇄单"
        override val dockLeftOneHandedToggle: String = "左单⇄"
        override val dockRightOneHandedToggle: String = "右单⇄"
        override val stretchBannerPrefix: String = "🔓 自由拉伸 (中栏 ≥ 1/3)"
        override val stretchSplitPrefix: String = "双侧"
        override val stretchLeftPrefix: String = "左手"
        override val stretchRightPrefix: String = "右手"
        override val stretchRailPrefix: String = "窄轨"
        override val bottomLiftPrefix: String = "抬升 +"
        override val bannerAutoReconnecting: String = "正在自动重连..."
        override val bannerConnectionLost: String = "连接已中断，已保留最后画面"
        override val bannerSessionDisconnected: String = "会话已断开，已保留最后画面"

        override val bayRestoreModule: String = "+ 多功能板"
        override val trackpadTitle: String = "⇅ 触控板"
        override val trackpadHint: String = "单指光标 · 双指滚动"
        override val trackpadSelectingHint: String = "框选中 · 滑动定位终点"
        override val trackpadLeftClickButton: String = "左键 / 按住拖选"
        override val trackpadSelectLockButton: String = "框选锁定"
        override val trackpadSelectFinishButton: String = "✓ 完成复制"
        override val terminalSelectionCopiedBadge: String = "✓ 已复制"

        override val candidatePinyinPrefix: String = "拼音:"
        override val candidateExpandContentDesc: String = "展开四行候选词"
        override val candidateCollapseContentDesc: String = "收起候选词面板"
        override val candidateBackspaceContentDesc: String = "删除一个拼音字母"
        override val variantSimplifiedChip: String = "简"
        override val variantTraditionalChip: String = "繁"
        override val chineseBadgeQuanpin: String = "全拼"
        override val chineseBadgeXiaohe: String = "小鹤"
        override val chineseBadgeT9: String = "九宫"
        override val chineseBadgeTraditionalSuffix: String = "·繁"

        override val keyToggleLangChinese: String = "中"
        override val keyToggleLangEnglish: String = "EN"
        override val keyT9Segment: String = "分词"
        override val keySymbolPanel: String = "符号"
        override val keyBack: String = "返回"
        override val keyPaste: String = "粘贴"
        override val keyFlickScheme: String = "全/双"
        override val keyFlickVariant: String = "简/繁"
        override val keyFlickClear: String = "重输"
        override val keySubFnSymbol: String = "F/符"
        override val keySubPageUp: String = "上翻"
        override val keySubPageDown: String = "下翻"
        override val sideRailExpandRight: String = "‹展开"
        override val sideRailExpandLeft: String = "展开›"
        override val sideRailCollapseRight: String = "收起›"
        override val sideRailCollapseLeft: String = "‹收起"

        override val theaterComboPrefix: String = "连击 ×"

        override val auxStripCollapse: String = "▾ 收起"
        override val auxStripRestore: String = "▴ 快捷条"
        override val dockQuickMenuTitle: String = "快捷菜单"
        override val dockQuickMenuLayoutSection: String = "布局风格"
        override val dockQuickMenuAuxToggle: String = "快捷辅键条"
        override val dockQuickMenuToolsSection: String = "工具与底栏图钉"
        override val dockQuickMenuPinLabel: String = "钉到底栏"
        override val dockQuickMenuPinnedLabel: String = "已钉选"
        override val dockQuickMenuUnlockLayoutActive: String = "布局已解锁（点此锁定）"
        override val dockQuickMenuSshUnavailable: String = "未连 SSH"
        override val bayPickerTitle: String = "切换多功能板"
        override val bayReturnToKeyboardPill: String = "⌨ 键盘"
        override val stretchPortraitPrefix: String = "竖屏"
        override val portraitBayExpandPrefix: String = "⊞ 多功能板"
        override val portraitBayCollapsePrefix: String = "⌨ 返回键盘"
        override val portraitBoardReturnKeyboard: String = "⌨ 返回键盘"
        override val dockQuickMenuDualScreenToggle: String = "双屏模式"
        override val dockQuickMenuSwapScreens: String = "互换主副屏"
        override val dualScreenSwapAction: String = "互换主副屏内容"
        override val dualScreenMenuAction: String = "打开快捷菜单"
        override val einkFullRefreshAction: String = "墨水消残影刷新"
        override val hideKeyboardAction: String = "隐藏键盘"
        override val showKeyboardAction: String = "呼出键盘"
        override val dockKeyboardAction: String = "固定键盘"
        override val deckHiddenTitle: String = "键盘已隐藏"
        override val deckHiddenHint: String = "副屏终端持续运行 · 点此随时呼出"
        override val dockQuickMenuScenarioPrefix: String = "当前场景"
        override val gamepadArmEscHint: String = "再按一次发送 ESC"
        override val gamepadArmCtrlCHint: String = "再按一次发送 Ctrl+C"
        override val gamepadArmCtrlDHint: String = "再按一次发送 Ctrl+D"
        override val gamepadFontSizeHudPrefix: String = "终端字号 "
        override val gamepadPillScrollUp: String = "↑ 滚屏"
        override val gamepadPillScrollDown: String = "↓ 滚屏"
        override val gamepadPillPageUp: String = "↑ 翻页"
        override val gamepadPillPageDown: String = "↓ 翻页"
        override val gamepadPillCandidateExpand: String = "展开候选"
        override val gamepadPillCandidateCollapse: String = "收起候选"
        override val stickRadarOutOfZone: String = "推入亮区"
        override val stickRadarLockedAxis: String = "回中解锁"
        override val stickRadarCooldown: String = "防弹冷却"
    }

    override val overlays: OverlayStrings = object : OverlayStrings {
        override val shelfTitle: String = "⚡ AI 快捷栏"
        override val shelfModeDirectSend: String = "⏎ 直发"
        override val shelfModeFill: String = "✏️ 填入"
        override val shelfStagingHeaderPrefix: String = "暂存 · 路径与剪贴"
        override val shelfEmptyHint: String = "上传文件/白板路径或终端复制后将自动暂存于此"
        override val shelfBadgePath: String = "路径"
        override val shelfBadgeClip: String = "剪贴"
        override val shelfCapsuleHistory: String = "^R 历史"
        override val shelfCapsuleClearScreen: String = "清屏"

        override val whiteboardExpandOpen: String = "⛶ 打开白板"
        override val whiteboardPaste: String = "📋 贴图"
        override val whiteboardPickPhoto: String = "🖼 底图"
        override val whiteboardPick: String = "📎 传文件"
        override val whiteboardUpload: String = "🚀 传图"
        override val whiteboardUploadingCompact: String = "⏳..."
        override val whiteboardEmptyGlassHint: String = "🎨 涂鸦 / 传文件填路径"
        override val whiteboardEmptyPlainHint: String = "涂鸦或贴图"
        override val whiteboardModalTitle: String = "🎨 速涂白板"
        override val whiteboardToolPen: String = "✎ 画笔"
        override val whiteboardToolArrow: String = "↗ 箭头"
        override val whiteboardToolEraser: String = "⌫ 橡皮"
        override val whiteboardToolLasso: String = "◯ 圈擦"
        override val whiteboardUndo: String = "↺ 撤销"
        override val whiteboardClear: String = "🗑 清空"
        override val whiteboardRemoveBg: String = "✕ 去底图"
        override val whiteboardUploadingFull: String = "⏳ 上传中..."
        override val whiteboardUploadAndInsert: String = "🚀 传图填路径"
        override val whiteboardSendToTheater: String = "🎭 入戏"
        override val whiteboardCollapse: String = "✕ 收起"

        override val telemetryLocalTitle: String = "本机"
        override val telemetryTargetRemote: String = "远端"
        override val telemetryTargetLocal: String = "本机"
        override val telemetryConnectingSsh: String = "正在连接 SSH..."
        override val telemetryNotConnected: String = "会话未连接"
        override val telemetryCollecting: String = "📊 采集监控数据..."
        override val telemetryTimeout: String = "采样超时"
        override val telemetrySampleFailed: String = "采样失败"
        override val telemetryDisconnected: String = "未连接"

        override val herdrBoardModalTitle: String = "📡 实时看板"
        override val herdrBoardPickerFallback: String = "hc 会话"
        override val herdrBoardSshNotConnected: String = "会话未连接"
        override val herdrBoardSshConnecting: String = "正在连接 SSH..."
        override val herdrBoardHcMissingTitle: String = "远端未安装 hc"
        override val herdrBoardHcMissingHint: String = "需先安装 herdr-core (hc) 并加入 PATH"
        override val herdrBoardNoLiveTitle: String = "暂无活跃 hc 会话"
        override val herdrBoardNoLiveHint: String = "在远端启动 hc run 后点 ↻ 刷新"
        override val herdrBoardCollecting: String = "📡 正在订阅 hc 会话..."
        override val herdrBoardTimeout: String = "采样超时"
        override val herdrBoardReadFailed: String = "读取失败"
        override val herdrBoardClose: String = "✕ 收起"
        override val herdrBoardModeLive: String = "实况"
        override val herdrBoardModeSummary: String = "摘要"
        override val herdrBoardZoomReset: String = "复原"

        override val readerKaleidoActiveLabel: String = "◈ 彩墨"
        override val readerKaleidoIdleLabel: String = "彩墨"
        override val readerCopied: String = "✓ 已复制"
        override val readerPrevPage: String = "上页"
        override val readerNextPage: String = "下页"
        override val readerPageProgressFullPrefix: String = "第 "
        override val readerPageProgressFullMid: String = " 页"
        override val readerEmptyHiddenProcess: String = "当前已隐藏过程输出，暂无正文内容"
        override val readerEmptyNoText: String = "当前终端暂无可阅读的文本输出"
        override val readerShowProcess: String = "显示含过程内容"
        override val readerDefaultTitle: String = "终端阅读"
        override val readerSourceHctJson: String = "hct 语义提取"
        override val readerSourceHctScreen: String = "终端屏幕提取（已去框）"
        override val readerSourceTerminal: String = "终端输出提取"
        override val readerSourceHerdr: String = "herdr-core"
        override val readerRefresh: String = "刷新"
        override val readerRefreshing: String = "正在刷新"
        override val readerJumpLatest: String = "最新 ⤓"
        override val readerCompactLabel: String = "精简"
        override val readerRawLabel: String = "原文"
        override val readerTopLabel: String = "⤒ 顶部"
        override val readerMoreSettings: String = "更多设置"
        override val readerFontSizeLabel: String = "字号"
        override val readerCopyAll: String = "复制全文"
        override val readerCopySelection: String = "复制选中"
        override val readerSelectionCopied: String = "✓ 已复制选中"
        override val readerSourcePrefix: String = "来源："
        override val readerKaleidoLabel: String = "彩墨点缀"
        override val readerToggleOn: String = "开启"
        override val readerToggleOff: String = "关闭"
        override val readerTurnLatest: String = "最新"
        override val readerTurnPrevious: String = "上一条"
        override val readerTurnEarlier: String = "更早"
        override val readerPrevTurn: String = "上一条"
        override val readerNextTurn: String = "下一条"
        override val readerExpandProgressPrefix: String = "展开过程回复 ("
        override val readerCollapseProgressPrefix: String = "收起过程回复 ("
        override val readerProgressCountSuffix: String = " 段)"
        override val readerTurnNoBodyYet: String = "此对话暂无正文回复"
        override val readerCopyTurn: String = "复制本条"
        override val readerPromptExpand: String = "展开提问"
        override val readerPromptCollapse: String = "收起提问"
        override val readerSpanDualScreen: String = "串屏"
        override val readerSingleScreen: String = "单屏"

        override val screensaverActiveBadge: String = "DuoShell 运行中 · 未锁屏"
        override val screensaverWakeHint: String = "轻触屏幕任意位置唤醒 · 请勿按电源键"
        override val screensaverNoSession: String = "无活动终端"
        override val screensaverNoSessionWake: String = "○ 暂无活动终端 · 轻触屏幕唤醒"
        override val screensaverDefaultSession: String = "终端会话"
        override val screensaverOutputActive: String = "⚡ 终端输出滚动中 · 轻触屏幕唤醒"
        override val screensaverQuiet: String = "✓ 终端已静默 · 轻触屏幕唤醒"
        override val screensaverQuietDurationPrefix: String = "✓ 终端已静默 "
        override val screensaverIdleLabel: String = "待命"
        override val screensaverWakeSuffix: String = " · 轻触屏幕唤醒"

        override val voiceListening: String = "正在聆听..."
        override val voiceSpeakNow: String = "请开始说话..."
        override val voiceServiceUnavailable: String = "语音识别服务不可用"
    }

    override val enums: EnumLabelStrings = object : EnumLabelStrings {
        override val appLanguages: Map<AppLanguage, String> = mapOf(
            AppLanguage.FOLLOW_SYSTEM to "跟随系统",
            AppLanguage.ZH_CN to "简体中文",
            AppLanguage.ZH_TW to "繁體中文",
            AppLanguage.EN to "English"
        )
        override val visualThemes: Map<DeckVisualTheme, String> = mapOf(
            DeckVisualTheme.NEON_LIQUID_GLASS to "霓虹液态玻璃",
            DeckVisualTheme.CLASSIC_CHARCOAL to "经典暗灰",
            DeckVisualTheme.PAPER_PARCHMENT to "书本护眼浅色",
            DeckVisualTheme.EINK_MONOCHROME to "墨水屏黑白"
        )
        override val terminalSchemes: Map<TerminalColorScheme, String> = mapOf(
            TerminalColorScheme.FOLLOW_VISUAL_THEME to "跟随整套主题",
            TerminalColorScheme.CYBERDECK_DARK to "赛博深空",
            TerminalColorScheme.BOOK_PAPER_WARM to "米黄道林纸",
            TerminalColorScheme.BOOK_PAPER_IVORY to "羊皮地图",
            TerminalColorScheme.GRUVBOX_LIGHT to "Gruvbox 浅色",
            TerminalColorScheme.SOLARIZED_LIGHT to "Solarized 浅色",
            TerminalColorScheme.EVERFOREST_LIGHT to "Everforest 浅色",
            TerminalColorScheme.CATPPUCCIN_LATTE to "Catppuccin 拿铁",
            TerminalColorScheme.ROSE_PINE_DAWN to "Rosé Pine 晨曦",
            TerminalColorScheme.GITHUB_LIGHT to "GitHub 浅色",
            TerminalColorScheme.EINK_MONOCHROME to "墨水屏纯白高对比",
            TerminalColorScheme.NORD_FROST to "Nord 极霜",
            TerminalColorScheme.GRUVBOX_DARK to "Gruvbox 深色",
            TerminalColorScheme.TOKYO_NIGHT to "Tokyo Night",
            TerminalColorScheme.AMBER_PHOSPHOR to "琥珀荧光"
        )
        override val terminalPaletteNames: Map<TerminalPaletteId, String> = mapOf(
            TerminalPaletteId.CYBERDECK_DARK to "赛博深空",
            TerminalPaletteId.BOOK_PAPER_WARM to "米黄道林纸",
            TerminalPaletteId.BOOK_PAPER_IVORY to "羊皮地图",
            TerminalPaletteId.GRUVBOX_LIGHT to "Gruvbox 浅色",
            TerminalPaletteId.SOLARIZED_LIGHT to "Solarized 浅色",
            TerminalPaletteId.EVERFOREST_LIGHT to "Everforest 浅色",
            TerminalPaletteId.CATPPUCCIN_LATTE to "Catppuccin 拿铁",
            TerminalPaletteId.ROSE_PINE_DAWN to "Rosé Pine 晨曦",
            TerminalPaletteId.GITHUB_LIGHT to "GitHub 浅色",
            TerminalPaletteId.NORD_FROST to "Nord 极霜",
            TerminalPaletteId.GRUVBOX_DARK to "Gruvbox 深色",
            TerminalPaletteId.TOKYO_NIGHT to "Tokyo Night",
            TerminalPaletteId.AMBER_PHOSPHOR to "琥珀荧光",
            TerminalPaletteId.EINK_MONOCHROME to "墨水屏纯白高对比",
            TerminalPaletteId.EINK_KALEIDO to "墨水屏 Kaleido 彩墨点缀"
        )
        override val screenOrientationModes: Map<ScreenOrientationMode, String> = mapOf(
            ScreenOrientationMode.FOLLOW_SYSTEM to "跟随系统",
            ScreenOrientationMode.LOCK_LANDSCAPE to "锁定横屏",
            ScreenOrientationMode.LOCK_PORTRAIT to "锁定竖屏"
        )
        override val dualScreenModes: Map<DualScreenMode, String> = mapOf(
            DualScreenMode.AUTO to "自动",
            DualScreenMode.ON to "开启",
            DualScreenMode.OFF to "关闭"
        )
        override val dualScreenRoles: Map<DualScreenRole, String> = mapOf(
            DualScreenRole.TERMINAL_ON_SECONDARY to "副屏终端 / 主屏键盘",
            DualScreenRole.TERMINAL_ON_PRIMARY to "主屏终端 / 副屏键盘"
        )
        override val dualScreenSecondaryThemes: Map<DualScreenSecondaryTheme, String> = mapOf(
            DualScreenSecondaryTheme.AUTO to "自动（墨水副屏优化）",
            DualScreenSecondaryTheme.FOLLOW_MAIN to "跟随主屏",
            DualScreenSecondaryTheme.EINK_MONOCHROME to "墨水纯白高对比"
        )
        override val deckLayoutStyles: Map<DeckLayoutStyle, String> = mapOf(
            DeckLayoutStyle.STREAMLINED to "精简甲板（推荐）",
            DeckLayoutStyle.CLASSIC to "经典旧布局"
        )
        override val dockToolActions: Map<DockToolAction, String> = mapOf(
            DockToolAction.HAND_MODE to "单双手切换",
            DockToolAction.LAYOUT_LOCK to "解锁 / 锁定布局",
            DockToolAction.SCREENSAVER to "手动息屏保护",
            DockToolAction.SSH_SYNC to "单向同步 .ssh",
            DockToolAction.SETTINGS to "应用设置"
        )
        override val handModes: Map<DeckHandMode, String> = mapOf(
            DeckHandMode.SPLIT to "双侧分体",
            DeckHandMode.LEFT_ONE_HANDED to "左侧单手",
            DeckHandMode.RIGHT_ONE_HANDED to "右侧单手"
        )
        override val inputScenarios: Map<dev.duoshell.app.settings.DeckInputScenario, String> = mapOf(
            dev.duoshell.app.settings.DeckInputScenario.SPLIT to "双手",
            dev.duoshell.app.settings.DeckInputScenario.LEFT_ONE_HANDED to "左手",
            dev.duoshell.app.settings.DeckInputScenario.RIGHT_ONE_HANDED to "右手",
            dev.duoshell.app.settings.DeckInputScenario.PORTRAIT to "竖屏",
            dev.duoshell.app.settings.DeckInputScenario.DUAL_SCREEN to "双屏"
        )
        override val soundStyles: Map<KeySoundStyle, String> = mapOf(
            KeySoundStyle.MECHANICAL to "经典机械轴",
            KeySoundStyle.ARCADE_COMBO to "街机连击",
            KeySoundStyle.RETRO_8BIT to "8-Bit 复古",
            KeySoundStyle.SCIFI_SYNTH to "科幻合成",
            KeySoundStyle.GRAND_PIANO to "三角钢琴",
            KeySoundStyle.GUZHENG to "国风古筝",
            KeySoundStyle.KALIMBA_MUSIC_BOX to "八音盒·拇指琴",
            KeySoundStyle.MARIMBA_HANDPAN to "马林巴·空灵鼓",
            KeySoundStyle.JAZZ_RHODES to "爵士电钢",
            KeySoundStyle.HARP_NYLON to "竖琴·古典吉他",
            KeySoundStyle.BRONZE_CHIME_JADE to "编钟·玉磬",
            KeySoundStyle.ACOUSTIC_DRUM_KIT to "原声架子鼓",
            KeySoundStyle.BAND_ENSEMBLE to "乐队混搭"
        )
        override val keyZones: Map<KeyInstrumentZone, String> = mapOf(
            KeyInstrumentZone.LETTER to "字母 / 拼音",
            KeyInstrumentZone.NUMBER to "数字键",
            KeyInstrumentZone.SYMBOL to "标点 / 符号",
            KeyInstrumentZone.FUNCTION to "功能 / 大键"
        )
        override val bayModuleShort: Map<DeckBayModule, String> = mapOf(
            DeckBayModule.WHITEBOARD to "白板",
            DeckBayModule.TELEMETRY to "监控",
            DeckBayModule.LIVE_BOARD to "看板",
            DeckBayModule.TRACKPAD to "触控",
            DeckBayModule.QUICK_SHELF to "快捷",
            DeckBayModule.THEATER to "剧场",
            DeckBayModule.NONE to "关闭"
        )
        override val bayModuleSettings: Map<DeckBayModule, String> = mapOf(
            DeckBayModule.WHITEBOARD to "🎨 白板",
            DeckBayModule.TELEMETRY to "📊 监控",
            DeckBayModule.LIVE_BOARD to "📡 看板",
            DeckBayModule.TRACKPAD to "⇅ 触控板",
            DeckBayModule.QUICK_SHELF to "⚡ 快捷栏",
            DeckBayModule.THEATER to "🎭 剧场",
            DeckBayModule.NONE to "✕ 关闭"
        )
        override val theaterMatchups: Map<TheaterMatchup, String> = mapOf(
            TheaterMatchup.GUAN_YU_VS_QIN_QIONG to "⚔️ 关公战秦琼",
            TheaterMatchup.WUKONG_VS_SUPERMAN to "⚡ 齐天战星侠",
            TheaterMatchup.CYBER_DUNGEON_ROGUE to "🗡️ 赛博地牢",
            TheaterMatchup.NEON_PACHINKO_REACTOR to "🫧 弹珠反应堆",
            TheaterMatchup.ORBITAL_MISSILE_DEFENSE to "🚀 轨道防空阵",
            TheaterMatchup.CYBER_BONGO_CAT to "🐈 赛博黑客猫",
            TheaterMatchup.GHIBLI_MEADOW_TRAIN to "🌿 风之丘列车",
            TheaterMatchup.CALCIFER_COZY_HEARTH to "🔥 暖炉小火灵",
            TheaterMatchup.MAGICAL_STAR_CIRCLE to "🪄 星月法阵",
            TheaterMatchup.LOFI_RAINY_STUDY to "🍵 雨夜读书少女",
            TheaterMatchup.SKY_SAKURA_ISLAND to "🌸 云海樱花岛",
            TheaterMatchup.SKETCH_PHYSICS_SANDBOX to "🫧 物理涂鸦箱",
            TheaterMatchup.EINK_POETRY_SCROLL to "🛶 寒江诗卷",
            TheaterMatchup.EINK_ZEN_BAMBOO to "🎋 水墨枯山水",
            TheaterMatchup.EINK_FLIP_HOURGLASS to "⏳ 翻页钟沙漏",
            TheaterMatchup.EINK_BONSAI_GROWTH to "🌱 像素盆栽"
        )
        override val rotationModeChip: Map<TheaterRotationMode, String> = mapOf(
            TheaterRotationMode.OFF to "📌 固定",
            TheaterRotationMode.ALL to "🔁 全部",
            TheaterRotationMode.COZY_ANIME to "🌸 治愈",
            TheaterRotationMode.CYBER_ARCADE to "⚔️ 街机",
            TheaterRotationMode.EINK_INK to "🖋️ 墨水"
        )
        override val rotationModeSettings: Map<TheaterRotationMode, String> = mapOf(
            TheaterRotationMode.OFF to "📌 固定当前",
            TheaterRotationMode.ALL to "🔁 全部轮换",
            TheaterRotationMode.COZY_ANIME to "🌸 治愈二次元轮换",
            TheaterRotationMode.CYBER_ARCADE to "⚔️ 赛博街机轮换",
            TheaterRotationMode.EINK_INK to "🖋️ 墨水极简轮换"
        )
        override val theaterIntensities: Map<BattleIntensity, String> = mapOf(
            BattleIntensity.STANDOFF to "对峙",
            BattleIntensity.SKIRMISH to "交锋",
            BattleIntensity.CLIMAX to "高潮",
            BattleIntensity.FINISHER to "终结"
        )
        override val oledBrightnessPresets: Map<OledScreensaverBrightnessPreset, String> = mapOf(
            OledScreensaverBrightnessPreset.NIGHT_DIM to "夜视极暗 5%",
            OledScreensaverBrightnessPreset.STANDARD to "标准护眼 15%（默认）",
            OledScreensaverBrightnessPreset.BRIGHT_CLEAR to "明亮防误认 30%"
        )
        override val powerModeLabels: Map<BackgroundPowerMode, String> = mapOf(
            BackgroundPowerMode.BALANCED to "智能平衡（默认）",
            BackgroundPowerMode.POWER_SAVER to "极速省电",
            BackgroundPowerMode.LONG_KEEPALIVE to "长连保活"
        )
        override val powerModeDescriptions: Map<BackgroundPowerMode, String> = mapOf(
            BackgroundPowerMode.BALANCED to
                "退后台后挂起前端保活通知并放宽 SSH 心跳至 60 秒（不长持 WakeLock）；若系统休眠断开连接，回前台自动静默重连",
            BackgroundPowerMode.POWER_SAVER to
                "退后台立即释放 WakeLock 并暂停后台主动心跳以最大化省电；切回前台时自动静默重连已中断的 SSH 会话",
            BackgroundPowerMode.LONG_KEEPALIVE to
                "退后台按所选上限持有有限时长 WakeLock 与高频心跳维持长任务（受 Android 15 dataSync 前台服务约 6 小时上限约束）"
        )
        override val t9Categories: Map<T9SymbolCategory, String> = mapOf(
            T9SymbolCategory.COMMON to "常用",
            T9SymbolCategory.CHINESE to "中文",
            T9SymbolCategory.ENGLISH_CLI to "CLI",
            T9SymbolCategory.ENGLISH to "英文",
            T9SymbolCategory.PAIR to "成对",
            T9SymbolCategory.MATH_UNIT to "数学/单位",
            T9SymbolCategory.SEQUENCE to "序号",
            T9SymbolCategory.ARROW_SPECIAL to "箭头/特殊",
            T9SymbolCategory.GREEK_PHONETIC to "希腊/注音"
        )
        override val connectionStates: Map<ConnectionState, String> = mapOf(
            ConnectionState.CONNECTED to "已连接",
            ConnectionState.CONNECTING to "连接中",
            ConnectionState.SANDBOX to "沙盒",
            ConnectionState.ERROR to "连接异常",
            ConnectionState.DISCONNECTED to "未连接"
        )
        override val connectionDropped: String = "已掉线"
        override val connectionReconnecting: String = "重连中"
        override val screensaverStates: Map<ConnectionState, String> = mapOf(
            ConnectionState.SANDBOX to "沙盒",
            ConnectionState.CONNECTING to "连接中",
            ConnectionState.CONNECTED to "已连接",
            ConnectionState.DISCONNECTED to "已断开",
            ConnectionState.ERROR to "连接异常"
        )
        override val endpointErrors: Map<EndpointErrorKind, String> = mapOf(
            EndpointErrorKind.EMPTY to "备用地址不能为空",
            EndpointErrorKind.WHITESPACE to "地址不能包含空白字符",
            EndpointErrorKind.CONTAINS_USER to "请仅填写主机名或 IP，无需包含 user@",
            EndpointErrorKind.INVALID_HOST_CHARS to "主机名或 IP 格式无效",
            EndpointErrorKind.IPV6_BRACKET_FORMAT to "IPv6 方括号格式无效",
            EndpointErrorKind.IPV6_INVALID_INNER to "方括号内必须是有效的 IPv6 地址",
            EndpointErrorKind.IPV6_PORT_FORMAT to "IPv6 后仅支持 :port 端口格式",
            EndpointErrorKind.INVALID_PORT_RANGE to "端口必须在 1-65535 之间",
            EndpointErrorKind.IPV6_BRACKET_POSITION to "IPv6 括号位置无效",
            EndpointErrorKind.EMPTY_HOST to "主机名或 IP 不能为空",
            EndpointErrorKind.MISSING_PORT_AFTER_COLON to "冒号后缺少端口号",
            EndpointErrorKind.GENERIC to "地址格式无效"
        )
        override val sketchStatusMessages: Map<SketchStatusCode, String> = mapOf(
            SketchStatusCode.CLEARED_BACKGROUND to "已清除底图",
            SketchStatusCode.BACKGROUND_LOADED to "✓ 已加载底图",
            SketchStatusCode.NO_ACTIVE_SESSION to "当前会话未连接，无法上传",
            SketchStatusCode.PATH_INSERTED to "✓ 已填入路径",
            SketchStatusCode.CLIPBOARD_NO_IMAGE to "剪贴板中无可用图片",
            SketchStatusCode.IMAGE_DECODE_FAILED to "图片解码失败",
            SketchStatusCode.UPLOAD_FAILED to "上传失败",
            SketchStatusCode.FILE_UPLOADING to "⏳ 正在传输文件...",
            SketchStatusCode.FILE_READ_FAILED to "无法读取所选文件",
            SketchStatusCode.FILE_NO_PERMISSION to "缺少文件读取权限",
            SketchStatusCode.FILE_TOO_LARGE to "文件过大（上限 100 MiB）",
            SketchStatusCode.FILE_PICKER_UNAVAILABLE to "无法打开系统文件选择器",
            SketchStatusCode.THEATER_SCENE_EMPTY to "请先绘制笔迹再入戏",
            SketchStatusCode.THEATER_SCENE_APPLIED to "🎭 涂鸦已导入物理剧场",
            SketchStatusCode.CLIPBOARD_PNG_COPIED to "✓ 已复制 PNG 到剪贴板"
        )
    }

    override val systemIme: SystemImeStrings = object : SystemImeStrings {
        override val toggleImeLabel: String = "展开或收起系统键盘"
        override val switchModeChip: String = "切模式"
        override val keyboardModeSectionTitle: String = "键盘输入模式"
        override val keyboardModeSectionDesc: String =
            "在集成 DuoIME（默认，Rime / 手写 / 语音）、经典内置键盘与直连系统输入法之间一键切换"
        override val keyboardModeSplitInvariantNote: String =
            "11 寸横屏双手分裂键盘始终保持经典模式（engine-lite）；弹窗输入始终使用系统输入法。"
        override val keyboardModeQuickSwitchPrefix: String = "键盘模式"
        override val keyboardModeLabels: Map<KeyboardMode, String> = mapOf(
            KeyboardMode.INTEGRATED_DUOIME to "集成 DuoIME（默认）",
            KeyboardMode.CLASSIC to "经典键盘",
            KeyboardMode.SYSTEM_IME to "系统输入法"
        )
        override val keyboardModeDescriptions: Map<KeyboardMode, String> = mapOf(
            KeyboardMode.INTEGRATED_DUOIME to
                "内嵌完整 DuoIME 键盘，支持 Rime（自动回退 Lite）、手写 OCR、离线/在线语音与终端快捷栏",
            KeyboardMode.CLASSIC to "DuoShell 原生终端键盘与轻量拼音引擎，保持原有手感与布局",
            KeyboardMode.SYSTEM_IME to
                "逐键直传终端输入流，接入任意系统输入法并配备 Vim/CLI 扩展键栏与手柄兼容"
        )
        override val integratedDuoImeRolloutTitle: String = "默认键盘已切换为集成 DuoIME"
        override val integratedDuoImeRolloutMessage: String =
            "已启用 Rime / 手写 / 语音一体化键盘，随时可在快捷菜单或设置中一键切回经典键盘。"
        override val integratedDuoImeRolloutSwitchClassic: String = "切回经典键盘"
        override val integratedDuoImeRolloutDismiss: String = "知道了"
        override val duoImeSdkSectionTitle: String = "DuoIME 引擎、手写与语音设置"
        override val duoImeSdkSectionDesc: String =
            "主题、高度、双屏分配与按键音振由 DuoShell 统一托管；引擎后端、Rime 方案、手写与语音模型在此管理。"
        override val quickInputsSectionTitle: String = "快捷条常用输入"
        override val quickInputsSectionDesc: String =
            "短按填入文字，长按直接回车发送（最多 10 项），显示在 DuoIME 顶部快捷条中。"
        override val quickInputsPlaceholder: String = "例如 /usage"
        override val quickInputsAddAction: String = "添加"
        override val quickInputsResetDefaults: String = "恢复默认"
        override val quickInputsEmptyHint: String = "暂未配置常用输入"
        override val quickInputsMoveUpDesc: String = "上移"
        override val quickInputsMoveDownDesc: String = "下移"
        override val quickInputsDeleteDesc: String = "删除"
        override val openSourceNoticesTitle: String = "第三方开源许可声明"
        override val openSourceNoticesDesc: String =
            "DuoShell 内嵌或按需加载的终端通信、密码学、字体、UI 框架与输入/语音组件许可信息"
        override val openSourceNoticeEntries: List<Pair<String, String>> = listOf(
            "DuoIME SDK" to "BSD-3-Clause — 嵌入式键盘界面、运行时与 Rime/Lite/手写/语音模块",
            "librime" to "BSD-3-Clause — Rime 中州韵输入法核心引擎库",
            "OpenCC" to "Apache-2.0 — 简繁中文转换词库与引擎",
            "ONNX Runtime" to "MIT — 本地端侧神经网络推理运行时（手写与离线语音）",
            "PaddleOCR PP-OCRv5" to "Apache-2.0 — 按需下载的离线手写 OCR 模型",
            "FunASR SenseVoice / Paraformer" to "Apache-2.0 / FunASR 模型许可 — 按需下载的离线语音识别模型",
            "JSch (mwiede fork)" to "BSD-3-Clause — SSH2 与 SFTP 客户端协议栈",
            "BouncyCastle" to "MIT — Ed25519、ECDSA 与 RSA 密码学基础库",
            "Maple Mono NF CN" to "SIL OFL 1.1 — 内置终端等宽与中日韩 Nerd Font 字体",
            "AndroidX, Jetpack Compose & Kotlin" to "Apache-2.0 — Android UI 工具包、协程与序列化运行时"
        )
    }
}
