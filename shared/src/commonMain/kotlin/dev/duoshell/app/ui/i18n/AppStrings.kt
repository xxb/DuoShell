/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.i18n

import androidx.compose.runtime.Immutable
import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.feedback.KeyInstrumentZone
import dev.duoshell.app.feedback.KeySoundStyle
import dev.duoshell.app.settings.AppLanguage
import dev.duoshell.app.settings.BackgroundPowerMode
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckInputScenario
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
import dev.duoshell.app.settings.formatDeckAutoDimOptionLabel
import dev.duoshell.app.settings.formatLongKeepAliveMinutesLabel
import dev.duoshell.app.settings.formatOledScreensaverOptionLabel
import dev.duoshell.app.ssh.ConnectionState
import dev.duoshell.app.ssh.DisconnectReason
import dev.duoshell.app.ssh.EndpointErrorKind
import dev.duoshell.app.ssh.RemoteDownloadErrorKind
import dev.duoshell.app.ui.components.BattleIntensity
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.SketchStatusCode
import dev.duoshell.app.ui.voice.VoiceHintKind
import dev.duoshell.terminal.TerminalPaletteId

@Immutable
interface CommonStrings {
    val close: String
    val cancel: String
    val confirm: String
    val done: String
    val back: String
    val deleteShort: String
    val edit: String
    val connect: String
    val retry: String
    val off: String
    val on: String
    val none: String
    val secondShortSuffix: String
    val minuteUnit: String
    val hourUnit: String
    val secondUnit: String
}

@Immutable
interface SettingsStrings {
    val dialogTitle: String
    val dialogSubtitleVersionPrefix: String
    val resetDefaultsButton: String
    val resetConfirmTitle: String
    val resetConfirmBody: String
    val resetConfirmAction: String

    val categoryGeneralTitle: String
    val categoryAppearanceTitle: String
    val categoryLayoutTitle: String
    val categoryImeTitle: String
    val categoryAudioGesturesTitle: String
    val categoryBayTheaterTitle: String
    val categoryPowerTitle: String

    val languageSectionTitle: String
    val languageSectionDesc: String
    val languageFollowSystemActivePrefix: String
    val resetSectionTitle: String
    val resetSectionDesc: String
    val versionSectionTitle: String
    val versionSummaryPrefix: String
    val privacyPolicyTitle: String
    val privacyPolicySubtitle: String
    val privacyPolicySections: List<Pair<String, String>>

    val visualThemeLabel: String
    val neonGlassIntensityLabel: String
    val terminalPaletteLabel: String
    val terminalPaletteFollowingPrefix: String
    val terminalPaletteOverridePrefix: String
    val terminalPaletteOverrideSuffix: String
    val kaleidoAccentTitle: String
    val kaleidoAccentDesc: String
    val terminalFontSizeLabel: String
    val agentProcessFontScaleLabel: String
    val agentProcessFontScaleOff: String

    val oledSectionTitle: String
    val pixelOrbitTitle: String
    val pixelOrbitDesc: String
    val deckAutoDimTitle: String
    val deckAutoDimDesc: String
    val oledScreensaverTitle: String
    val oledScreensaverDesc: String
    val screensaverVisibilityTitle: String
    val screensaverVisibilityDesc: String

    val screenOrientationLabel: String
    val screenOrientationDesc: String
    val dualScreenModeLabel: String
    val dualScreenModeDesc: String
    val dualScreenRoleLabel: String
    val dualScreenRoleDesc: String
    val dualScreenSecondaryThemeLabel: String
    val dualScreenSecondaryThemeDesc: String
    val dualScreenRowHeightTitle: String
    val dualScreenRowHeightDesc: String
    val dualScreenRowHeightSteps: List<String>
    val gamepadShortcutsTitle: String
    val gamepadShortcutsDesc: String
    val gamepadStickRadarTitle: String
    val gamepadStickRadarDesc: String
    val deckLayoutStyleLabel: String
    val deckLayoutStyleDesc: String
    val handModeLabel: String
    val symmetricStretchLabel: String
    val leftDeckWidthLabel: String
    val rightDeckWidthLabel: String
    val oneHandedWidthLabel: String
    val maxWidthCenterInvariantSuffix: String
    val sideRailTitle: String
    val sideRailDesc: String
    val sideRailStateLabel: String
    val sideRailExpandedPrefix: String
    val sideRailCollapsedLabel: String
    val sideRailWidthLabel: String
    val sideRailNarrowWarning: String
    val keypadHeightLabel: String
    val bottomLiftLabel: String

    val chineseSchemeLabel: String
    val chineseSchemeQuanpin: String
    val chineseSchemeXiaohe: String
    val chineseScriptLabel: String
    val chineseScriptSimplified: String
    val chineseScriptTraditional: String
    val oneHandedT9Title: String
    val oneHandedT9Desc: String
    val scenarioKeyboardTitle: String
    val scenarioKeyboardDesc: String
    val scenarioSplitRowLabel: String
    val scenarioSplitFixedNote: String
    val scenarioOneHandedRowLabel: String
    val scenarioPortraitRowLabel: String
    val scenarioDualScreenRowLabel: String
    val scenarioModeQwerty: String
    val scenarioModeT9: String
    val cursorFollowTitle: String
    val cursorFollowDesc: String
    val cloudBubbleTitle: String
    val cloudBubbleDesc: String
    val floatingOverlayTitle: String
    val resetFloatingPosition: String
    val englishBubbleSectionTitle: String
    val englishBubbleTitle: String
    val englishBubbleDesc: String
    val englishAutocorrectTitle: String
    val englishAutocorrectDesc: String
    val englishGuardrailNote: String

    val keySoundToggleTitle: String
    val keySoundVolumeLabel: String
    val keySoundStyleTitle: String
    val previewArpeggio: String
    val previewBandEnsemble: String
    val bandZoneHeader: String
    val hapticToggleTitle: String
    val hapticStrengthLabel: String
    val hapticLevelOff: String
    val hapticLevelWhisper: String
    val hapticLevelNight: String
    val hapticLevelSoft: String
    val hapticLevelMedium: String
    val hapticLevelCrisp: String
    val hapticLevelStrong: String
    val flickGestureTitle: String
    val flickGestureDesc: String
    val invertFlickTitle: String
    val invertFlickDesc: String
    val chineseSwipeDownEnglishTitle: String
    val chineseSwipeDownEnglishDesc: String
    val spacebarScrubTitle: String

    val upperBayTitle: String
    val upperBayDesc: String
    val primaryBayLabel: String
    val leftSplitBayLabel: String
    val dualScreenBoardModuleLabel: String
    val portraitBoardModuleLabel: String
    val theaterMatchupLabel: String
    val theaterRotationLabel: String
    val theaterRotationIntervalLabel: String
    val settingsSectionDualScreenDisplay: String
    val settingsSectionDualScreenDeck: String
    val settingsSectionLandscapeHandMode: String
    val settingsSectionDualScreenAndGamepad: String
    val settingsSectionOtherScenarioIme: String
    val settingsSectionFloatingCandidateFolded: String
    val settingsSectionOtherScenarioBoards: String
    val settingsSectionTheater: String

    val powerSectionTitle: String
    val powerSectionDesc: String
    val longKeepAliveCapLabel: String

    val summaryLanguageManual: String
    val summarySplitSymmetric: String
    val summarySplitCustom: String
    val summarySideRailOn: String
    val summarySideRailOff: String
    val summaryT9On: String
    val summaryT9Off: String
    val summarySoundOff: String
    val summaryHapticOn: String
    val summaryHapticOff: String
    val summaryTheaterPrefix: String
    val classicOnlyImeCollapsedTitle: String
    val classicOnlyImeCollapsedSubtitle: String
    val classicOnlyGesturesCollapsedTitle: String
    val classicOnlyGesturesCollapsedSubtitle: String
    val remoteMicForwardingTitle: String
    val remoteMicForwardingDesc: String
    val remoteMicAutoExportTitle: String
    val remoteMicAutoExportDesc: String
    val remoteMicRecordingBadge: String
    val remoteMicPermissionNeededBadge: String

    val hardwareKeyboardSectionTitle: String
    val hardwareKeyboardAutoHideTitle: String
    val hardwareKeyboardAutoHideDesc: String
    val iosEngineSectionTitle: String
    val iosHandwritingLabel: String
    val iosHandwritingReadyValue: String
    val iosWordLearningLabel: String
    val iosWordLearningPersistentValue: String
    val iosWordLearningSessionOnlyValue: String
    val iosWordLearningErrorValue: String
}

@Immutable
interface SshStrings {
    val savedHostsTitle: String
    val newHostButton: String
    val hostsListNavButton: String
    val noSavedHostsHint: String
    val newConnectionTitle: String
    val editHostTitle: String
    val aliasLabel: String
    val usernameLabel: String
    val hostnameLabel: String
    val hostnamePlaceholder: String
    val portLabel: String
    val portErrorHint: String
    val startupCmdLabel: String
    val authLabel: String
    val authPasswordChip: String
    val authPrivateKeyChip: String
    val authPasswordBadge: String
    val authKeyBadge: String
    val sshPasswordLabel: String
    val saveOnlyButton: String
    val saveAndConnectButton: String

    val fallbackCountSuffix: String
    val fallbackSectionTitle: String
    val fallbackAddButton: String
    val fallbackEmptyHintPrefix: String
    val fallbackDuplicateHint: String
    val fallbackInheritPortPrefix: String
    val fallbackRowPlaceholder: String

    val keyImportFailedPrefix: String
    val saveFailedConnectHint: String
    val saveFailedKeepDraftHint: String
    val keyGeneratedNoticePrefix: String
    val keyGenerateFailedPrefix: String
    val pubKeyCopiedNotice: String
    val keyImportedNoticePrefix: String
    val keyImportErrorPrefix: String
    val vaultUnavailableError: String

    val syncSshButton: String
    val vaultBrowserButton: String
    val vaultToolsSectionTitle: String
    val advancedOptionsTitle: String

    val syncDialogTitle: String
    val syncDialogTitlePrefix: String
    val syncSourcePickerDesc: String
    val syncSourceEmptyHint: String
    val syncActiveSessionLabelPrefix: String
    val syncSavedHostsHeader: String
    val syncActionLabel: String
    val syncInProgressTitle: String
    val syncInProgressDesc: String
    val syncFailedPrefix: String
    val syncFailedRollbackHint: String
    val syncRetryButton: String
    val syncDoneTitle: String
    val syncAlreadyUpToDateTitle: String
    val syncSummaryFilesUpdatedPrefix: String
    val syncSummaryFilesUnit: String
    val syncSummaryFilesUpToDatePrefix: String
    val syncSummaryFilesUpToDateSuffix: String
    val syncSummaryNoRemoteFiles: String
    val syncSummaryKnownHostsAddedPrefix: String
    val syncSummaryKnownHostsAddedSuffix: String
    val syncSummaryHostsPrefix: String
    val syncSummaryHostsAddedPrefix: String
    val syncSummaryHostsUpdatedPrefix: String
    val syncSummaryHostsUnit: String
    val syncSummaryHostsUpToDatePrefix: String
    val syncSummaryHostsUpToDateSuffix: String
    val syncSummaryNoConfigFile: String
    val syncSummaryNoConfigHosts: String
    val syncSummaryUnsupportedJumpPrefix: String
    val syncSummaryFilteredPrefix: String
    val syncSummaryFilteredSuffix: String

    val authPromptPasswordTitlePrefix: String
    val authPromptPasswordField: String
    val authPromptPassphraseTitlePrefix: String
    val authPromptPassphraseField: String
    val authPromptHostKeyTitle: String
    val authPromptHostKeyReject: String
    val authPromptHostKeyTrust: String
    val authPromptConfirmContinue: String
    val authPromptKeyboardInteractivePrefix: String
    val authPromptDefaultLabel: String
    val authPromptSubmit: String

    val vaultBrowserTitle: String
    val vaultBrowserSubtitle: String
    val vaultReadFailedPrefix: String
    val vaultEmptyNotice: String
    val vaultKindPrivateKey: String
    val vaultKindPublicKey: String
    val vaultKindConfig: String
    val vaultKindKnownHosts: String
    val vaultKindAuthorizedKeys: String
    val vaultKindOther: String

    val keyGenerateButton: String
    val keyCopyPublicButton: String
    val keyHideImportField: String
    val keyShowImportField: String
    val keyPassphraseLabel: String
    val keyBoundMissingSuffix: String
    val keyBoundLegacyNotice: String
    val keyBoundStorageHint: String
    val keyUnbindButton: String
    val keyPickerHeader: String
    val keyPickerEmptyHint: String
    val keyNameFieldLabel: String
    val keyPemFieldLabel: String
    val keyImportPrivacyHint: String
    val keyImportBindButton: String

    val downloadConfirmTitle: String
    val downloadProgressTitle: String
    val downloadDoneTitle: String
    val downloadFailedTitle: String
    val downloadConfirmNotice: String
    val downloadHostLabel: String
    val downloadRemotePathLabel: String
    val downloadSizeLabel: String
    val downloadCheckingInfo: String
    val downloadSymlinkBadge: String
    val downloadSaveButton: String
    val downloadOpenNowButton: String
    val downloadRetryCheckButton: String
    val downloadSuppressedPrefix: String
    val downloadSuppressedSuffix: String
    val downloadSavedPrefix: String
    val downloadOpenFailedNotice: String
    val downloadErrorNotConnected: String
    val downloadErrorInvalidPath: String
    val downloadErrorNotFound: String
    val downloadErrorPermissionDenied: String
    val downloadErrorNotRegularFile: String
    val downloadErrorSftpUnavailable: String
    val downloadErrorTooLarge: String
    val downloadErrorTimeout: String
    val downloadErrorWriteFailed: String
    val downloadErrorTransferFailed: String

    val disconnectButton: String
    val connectedBadge: String
    val connectingBadge: String
    val sshPasswordKeychainLabel: String
    val authPrivateKeyEd25519Chip: String
    val importSshConfigButton: String
    val importSshConfigTitle: String
    val importChooseFileButton: String
    val importPasteHint: String
    val importParsePreviewButton: String
    val importParserNotesTitle: String
    val importPreviewSelectedLabel: String
    val importSelectedButton: String
    val importAllDuplicatesNotice: String
    val importConfigTooLargeError: String
    val tofuSectionTitle: String
    val tofuResetButton: String
    val keyDirectPemHint: String
    val keyDirectPemLabel: String
    val passwordRequiredError: String
    val showPasswordLabel: String
    val hidePasswordLabel: String
    val keyGeneratedKeychainNotice: String
    val publicKeySectionHint: String
}

@Immutable
interface DeckUiStrings {
    val sessionLocalFallback: String
    val dockSshCompact: String
    val dockSshFull: String
    val dockVoiceActive: String
    val dockOneHandedToggle: String
    val dockLeftOneHandedToggle: String
    val dockRightOneHandedToggle: String
    val stretchBannerPrefix: String
    val stretchSplitPrefix: String
    val stretchLeftPrefix: String
    val stretchRightPrefix: String
    val stretchRailPrefix: String
    val bottomLiftPrefix: String
    val bannerAutoReconnecting: String
    val bannerConnectionLost: String
    val bannerSessionDisconnected: String

    val bayRestoreModule: String
    val trackpadTitle: String
    val trackpadHint: String
    val trackpadSelectingHint: String
    val trackpadLeftClickButton: String
    val trackpadSelectLockButton: String
    val trackpadSelectFinishButton: String
    val terminalSelectionCopiedBadge: String

    val candidatePinyinPrefix: String
    val candidateExpandContentDesc: String
    val candidateCollapseContentDesc: String
    val candidateBackspaceContentDesc: String
    val variantSimplifiedChip: String
    val variantTraditionalChip: String
    val chineseBadgeQuanpin: String
    val chineseBadgeXiaohe: String
    val chineseBadgeT9: String
    val chineseBadgeTraditionalSuffix: String

    val keyToggleLangChinese: String
    val keyToggleLangEnglish: String
    val keyT9Segment: String
    val keySymbolPanel: String
    val keyBack: String
    val keyPaste: String
    val keyFlickScheme: String
    val keyFlickVariant: String
    val keyFlickClear: String
    val keySubFnSymbol: String
    val keySubPageUp: String
    val keySubPageDown: String
    val sideRailExpandRight: String
    val sideRailExpandLeft: String
    val sideRailCollapseRight: String
    val sideRailCollapseLeft: String

    val theaterComboPrefix: String

    val auxStripCollapse: String
    val auxStripRestore: String
    val dockQuickMenuTitle: String
    val dockQuickMenuLayoutSection: String
    val dockQuickMenuAuxToggle: String
    val dockQuickMenuToolsSection: String
    val dockQuickMenuPinLabel: String
    val dockQuickMenuPinnedLabel: String
    val dockQuickMenuUnlockLayoutActive: String
    val dockQuickMenuSshUnavailable: String
    val bayPickerTitle: String
    val bayReturnToKeyboardPill: String
    val stretchPortraitPrefix: String
    val portraitBayExpandPrefix: String
    val portraitBayCollapsePrefix: String
    val portraitBoardReturnKeyboard: String
    val dockQuickMenuDualScreenToggle: String
    val dockQuickMenuSwapScreens: String
    val dualScreenSwapAction: String
    val dualScreenMenuAction: String
    val einkFullRefreshAction: String
    val hideKeyboardAction: String
    val showKeyboardAction: String
    val dockKeyboardAction: String
    val deckHiddenTitle: String
    val deckHiddenHint: String
    val dockQuickMenuScenarioPrefix: String
    val gamepadArmEscHint: String
    val gamepadArmCtrlCHint: String
    val gamepadArmCtrlDHint: String
    val gamepadFontSizeHudPrefix: String
    val gamepadPillScrollUp: String
    val gamepadPillScrollDown: String
    val gamepadPillPageUp: String
    val gamepadPillPageDown: String
    val gamepadPillCandidateExpand: String
    val gamepadPillCandidateCollapse: String
    val stickRadarOutOfZone: String
    val stickRadarLockedAxis: String
    val stickRadarCooldown: String
}

@Immutable
interface OverlayStrings {
    val shelfTitle: String
    val shelfModeDirectSend: String
    val shelfModeFill: String
    val shelfStagingHeaderPrefix: String
    val shelfEmptyHint: String
    val shelfBadgePath: String
    val shelfBadgeClip: String
    val shelfCapsuleHistory: String
    val shelfCapsuleClearScreen: String

    val whiteboardExpandOpen: String
    val whiteboardPaste: String
    val whiteboardPickPhoto: String
    val whiteboardPick: String
    val whiteboardUpload: String
    val whiteboardUploadingCompact: String
    val whiteboardEmptyGlassHint: String
    val whiteboardEmptyPlainHint: String
    val whiteboardModalTitle: String
    val whiteboardToolPen: String
    val whiteboardToolArrow: String
    val whiteboardToolEraser: String
    val whiteboardToolLasso: String
    val whiteboardUndo: String
    val whiteboardClear: String
    val whiteboardRemoveBg: String
    val whiteboardUploadingFull: String
    val whiteboardUploadAndInsert: String
    val whiteboardSendToTheater: String
    val whiteboardCollapse: String

    val telemetryLocalTitle: String
    val telemetryTargetRemote: String
    val telemetryTargetLocal: String
    val telemetryConnectingSsh: String
    val telemetryNotConnected: String
    val telemetryCollecting: String
    val telemetryTimeout: String
    val telemetrySampleFailed: String
    val telemetryDisconnected: String

    val herdrBoardModalTitle: String
    val herdrBoardPickerFallback: String
    val herdrBoardSshNotConnected: String
    val herdrBoardSshConnecting: String
    val herdrBoardHcMissingTitle: String
    val herdrBoardHcMissingHint: String
    val herdrBoardNoLiveTitle: String
    val herdrBoardNoLiveHint: String
    val herdrBoardCollecting: String
    val herdrBoardTimeout: String
    val herdrBoardReadFailed: String
    val herdrBoardClose: String
    val herdrBoardModeLive: String
    val herdrBoardModeSummary: String
    val herdrBoardZoomReset: String

    val readerKaleidoActiveLabel: String
    val readerKaleidoIdleLabel: String
    val readerCopied: String
    val readerPrevPage: String
    val readerNextPage: String
    val readerPageProgressFullPrefix: String
    val readerPageProgressFullMid: String
    val readerEmptyHiddenProcess: String
    val readerEmptyNoText: String
    val readerShowProcess: String
    val readerDefaultTitle: String
    val readerSourceHctJson: String
    val readerSourceHctScreen: String
    val readerSourceTerminal: String
    val readerSourceHerdr: String
    val readerRefresh: String
    val readerRefreshing: String
    val readerJumpLatest: String
    val readerCompactLabel: String
    val readerRawLabel: String
    val readerTopLabel: String
    val readerMoreSettings: String
    val readerFontSizeLabel: String
    val readerCopyAll: String
    val readerCopySelection: String
    val readerSelectionCopied: String
    val readerSourcePrefix: String
    val readerKaleidoLabel: String
    val readerToggleOn: String
    val readerToggleOff: String
    val readerTurnLatest: String
    val readerTurnPrevious: String
    val readerTurnEarlier: String
    val readerPrevTurn: String
    val readerNextTurn: String
    val readerExpandProgressPrefix: String
    val readerCollapseProgressPrefix: String
    val readerProgressCountSuffix: String
    val readerTurnNoBodyYet: String
    val readerCopyTurn: String
    val readerPromptExpand: String
    val readerPromptCollapse: String
    val readerSpanDualScreen: String
    val readerSingleScreen: String

    val screensaverActiveBadge: String
    val screensaverWakeHint: String
    val screensaverNoSession: String
    val screensaverNoSessionWake: String
    val screensaverDefaultSession: String
    val screensaverOutputActive: String
    val screensaverQuiet: String
    val screensaverQuietDurationPrefix: String
    val screensaverIdleLabel: String
    val screensaverWakeSuffix: String

    val voiceListening: String
    val voiceSpeakNow: String
    val voiceServiceUnavailable: String
}

@Immutable
interface EnumLabelStrings {
    val appLanguages: Map<AppLanguage, String>
    val visualThemes: Map<DeckVisualTheme, String>
    val terminalSchemes: Map<TerminalColorScheme, String>
    val terminalPaletteNames: Map<TerminalPaletteId, String>
    val screenOrientationModes: Map<ScreenOrientationMode, String>
    val dualScreenModes: Map<DualScreenMode, String>
    val dualScreenRoles: Map<DualScreenRole, String>
    val dualScreenSecondaryThemes: Map<DualScreenSecondaryTheme, String>
    val deckLayoutStyles: Map<DeckLayoutStyle, String>
    val dockToolActions: Map<DockToolAction, String>
    val handModes: Map<DeckHandMode, String>
    val inputScenarios: Map<DeckInputScenario, String>
    val soundStyles: Map<KeySoundStyle, String>
    val keyZones: Map<KeyInstrumentZone, String>
    val bayModuleShort: Map<DeckBayModule, String>
    val bayModuleSettings: Map<DeckBayModule, String>
    val theaterMatchups: Map<TheaterMatchup, String>
    val rotationModeChip: Map<TheaterRotationMode, String>
    val rotationModeSettings: Map<TheaterRotationMode, String>
    val theaterIntensities: Map<BattleIntensity, String>
    val oledBrightnessPresets: Map<OledScreensaverBrightnessPreset, String>
    val powerModeLabels: Map<BackgroundPowerMode, String>
    val powerModeDescriptions: Map<BackgroundPowerMode, String>
    val t9Categories: Map<T9SymbolCategory, String>
    val connectionStates: Map<ConnectionState, String>
    val connectionDropped: String
    val connectionReconnecting: String
    val screensaverStates: Map<ConnectionState, String>
    val endpointErrors: Map<EndpointErrorKind, String>
    val sketchStatusMessages: Map<SketchStatusCode, String>
}

@Immutable
interface SystemImeStrings {
    val toggleImeLabel: String
    val switchModeChip: String
    val keyboardModeSectionTitle: String
    val keyboardModeSectionDesc: String
    val keyboardModeSplitInvariantNote: String
    val keyboardModeQuickSwitchPrefix: String
    val keyboardModeLabels: Map<KeyboardMode, String>
    val keyboardModeDescriptions: Map<KeyboardMode, String>
    val integratedDuoImeRolloutTitle: String
    val integratedDuoImeRolloutMessage: String
    val integratedDuoImeRolloutSwitchClassic: String
    val integratedDuoImeRolloutDismiss: String
    val duoImeSdkSectionTitle: String
    val duoImeSdkSectionDesc: String
    val quickInputsSectionTitle: String
    val quickInputsSectionDesc: String
    val quickInputsPlaceholder: String
    val quickInputsAddAction: String
    val quickInputsResetDefaults: String
    val quickInputsEmptyHint: String
    val quickInputsMoveUpDesc: String
    val quickInputsMoveDownDesc: String
    val quickInputsDeleteDesc: String
    val openSourceNoticesTitle: String
    val openSourceNoticesDesc: String
    val openSourceNoticeEntries: List<Pair<String, String>>
}

@Immutable
@Suppress("TooManyFunctions")
interface AppStrings {
    val effectiveLanguage: AppLanguage
    val common: CommonStrings
    val settings: SettingsStrings
    val ssh: SshStrings
    val deck: DeckUiStrings
    val overlays: OverlayStrings
    val enums: EnumLabelStrings
    val systemIme: SystemImeStrings

    fun keyboardModeLabel(mode: KeyboardMode): String = systemIme.keyboardModeLabels[mode] ?: mode.name

    fun keyboardModeDescription(mode: KeyboardMode): String = systemIme.keyboardModeDescriptions[mode] ?: ""

    fun appLanguageLabel(lang: AppLanguage): String = enums.appLanguages[lang] ?: lang.name

    fun visualThemeLabel(theme: DeckVisualTheme): String = enums.visualThemes[theme] ?: theme.name

    fun terminalColorSchemeLabel(scheme: TerminalColorScheme): String =
        enums.terminalSchemes[scheme] ?: scheme.settingsLabel

    fun terminalPaletteDisplayName(paletteId: TerminalPaletteId): String =
        enums.terminalPaletteNames[paletteId] ?: paletteId.name

    fun screenOrientationModeLabel(mode: ScreenOrientationMode): String =
        enums.screenOrientationModes[mode] ?: mode.name

    fun dualScreenModeLabel(mode: DualScreenMode): String = enums.dualScreenModes[mode] ?: mode.name

    fun dualScreenRoleLabel(role: DualScreenRole): String = enums.dualScreenRoles[role] ?: role.name

    fun dualScreenSecondaryThemeLabel(theme: DualScreenSecondaryTheme): String =
        enums.dualScreenSecondaryThemes[theme] ?: theme.name

    fun deckLayoutStyleLabel(style: DeckLayoutStyle): String = enums.deckLayoutStyles[style] ?: style.name

    fun dockToolActionLabel(action: DockToolAction): String = enums.dockToolActions[action] ?: action.name

    fun handModeLabel(mode: DeckHandMode): String = enums.handModes[mode] ?: mode.name

    fun inputScenarioLabel(scenario: DeckInputScenario): String = enums.inputScenarios[scenario] ?: scenario.name

    fun keySoundStyleLabel(style: KeySoundStyle): String = enums.soundStyles[style] ?: style.displayLabel

    fun keyInstrumentZoneLabel(zone: KeyInstrumentZone): String = enums.keyZones[zone] ?: zone.displayLabel

    fun deckBayModuleShortLabel(module: DeckBayModule): String = enums.bayModuleShort[module] ?: module.shortLabel

    fun deckBayModuleSwitcherChipLabel(module: DeckBayModule): String =
        if (module == DeckBayModule.NONE) module.icon else "${module.icon} ${deckBayModuleShortLabel(module)}"

    fun deckBayModuleSettingsLabel(module: DeckBayModule): String =
        enums.bayModuleSettings[module] ?: module.settingsLabel

    fun theaterMatchupLabel(matchup: TheaterMatchup): String = enums.theaterMatchups[matchup] ?: matchup.badgeLabel

    fun theaterRotationModeChipLabel(mode: TheaterRotationMode): String = enums.rotationModeChip[mode] ?: mode.chipLabel

    fun theaterRotationModeSettingsLabel(mode: TheaterRotationMode): String =
        enums.rotationModeSettings[mode] ?: mode.settingsLabel

    fun theaterIntensityLabel(intensity: BattleIntensity): String =
        enums.theaterIntensities[intensity] ?: intensity.name

    fun oledBrightnessLabel(preset: OledScreensaverBrightnessPreset): String =
        enums.oledBrightnessPresets[preset] ?: preset.settingsLabel

    fun backgroundPowerModeLabel(mode: BackgroundPowerMode): String = enums.powerModeLabels[mode] ?: mode.settingsLabel

    fun backgroundPowerModeDescription(mode: BackgroundPowerMode): String =
        enums.powerModeDescriptions[mode] ?: mode.description

    fun t9CategoryLabel(category: T9SymbolCategory): String = enums.t9Categories[category] ?: category.label

    fun connectionStatusPillLabel(connState: ConnectionState, disconnectReason: DisconnectReason): String = when {
        connState == ConnectionState.CONNECTING && disconnectReason == DisconnectReason.ABNORMAL_DROP ->
            enums.connectionReconnecting
        (connState == ConnectionState.ERROR || connState == ConnectionState.DISCONNECTED) &&
            disconnectReason == DisconnectReason.ABNORMAL_DROP ->
            enums.connectionDropped
        else -> enums.connectionStates[connState] ?: connState.name
    }

    fun screensaverConnectionStateLabel(state: ConnectionState): String = enums.screensaverStates[state] ?: state.name

    fun endpointErrorMessage(kind: EndpointErrorKind, fallback: String): String = enums.endpointErrors[kind] ?: fallback

    fun downloadErrorMessage(kind: RemoteDownloadErrorKind): String = when (kind) {
        RemoteDownloadErrorKind.NOT_CONNECTED -> ssh.downloadErrorNotConnected
        RemoteDownloadErrorKind.INVALID_PATH -> ssh.downloadErrorInvalidPath
        RemoteDownloadErrorKind.FILE_NOT_FOUND -> ssh.downloadErrorNotFound
        RemoteDownloadErrorKind.PERMISSION_DENIED -> ssh.downloadErrorPermissionDenied
        RemoteDownloadErrorKind.NOT_REGULAR_FILE -> ssh.downloadErrorNotRegularFile
        RemoteDownloadErrorKind.SFTP_UNAVAILABLE -> ssh.downloadErrorSftpUnavailable
        RemoteDownloadErrorKind.FILE_TOO_LARGE -> ssh.downloadErrorTooLarge
        RemoteDownloadErrorKind.TIMEOUT -> ssh.downloadErrorTimeout
        RemoteDownloadErrorKind.WRITE_FAILED -> ssh.downloadErrorWriteFailed
        RemoteDownloadErrorKind.TRANSFER_FAILED -> ssh.downloadErrorTransferFailed
    }

    fun sketchStatusMessage(code: SketchStatusCode): String = enums.sketchStatusMessages[code] ?: ""

    fun voiceHintMessage(kind: VoiceHintKind): String = when (kind) {
        VoiceHintKind.NONE -> ""
        VoiceHintKind.LISTENING -> overlays.voiceListening
        VoiceHintKind.SPEAK_NOW -> overlays.voiceSpeakNow
        VoiceHintKind.SERVICE_UNAVAILABLE -> overlays.voiceServiceUnavailable
    }

    fun formatLongKeepAliveMinutes(minutes: Int): String =
        formatLongKeepAliveMinutesLabel(minutes, common.hourUnit, common.minuteUnit)

    fun formatAutoDimOption(seconds: Int): String = formatDeckAutoDimOptionLabel(seconds, common.off)

    fun formatScreensaverOption(seconds: Int): String = formatOledScreensaverOptionLabel(seconds, common.off)

    fun formatRotationIntervalSeconds(seconds: Int): String = if (seconds >= 60 && seconds % 60 == 0) {
        "${seconds / 60}${common.minuteUnit}"
    } else {
        "$seconds${common.secondUnit}"
    }

    fun formatReaderPageProgress(pageOneBased: Int, totalPages: Int, percent: Int, isCompact: Boolean): String =
        if (isCompact) {
            "$pageOneBased/$totalPages · $percent%"
        } else {
            "${overlays.readerPageProgressFullPrefix}$pageOneBased / $totalPages" +
                "${overlays.readerPageProgressFullMid} · $percent%"
        }

    fun quickShelfCapsuleLabel(capsuleId: String, fallback: String): String = when (capsuleId) {
        "ctrl_r_history" -> overlays.shelfCapsuleHistory
        "ctrl_clear_screen" -> overlays.shelfCapsuleClearScreen
        else -> fallback
    }

    fun variantChipLabel(variant: ChineseVariant): String = when (variant) {
        ChineseVariant.SIMPLIFIED -> deck.variantSimplifiedChip
        ChineseVariant.TRADITIONAL -> deck.variantTraditionalChip
    }

    fun hapticStrengthBandLabel(strength: Int): String = when {
        strength <= 0 -> settings.hapticLevelOff
        strength <= HAPTIC_BAND_WHISPER_MAX -> settings.hapticLevelWhisper
        strength <= HAPTIC_BAND_NIGHT_MAX -> settings.hapticLevelNight
        strength <= HAPTIC_BAND_SOFT_MAX -> settings.hapticLevelSoft
        strength <= HAPTIC_BAND_MEDIUM_MAX -> settings.hapticLevelMedium
        strength <= HAPTIC_BAND_CRISP_MAX -> settings.hapticLevelCrisp
        else -> settings.hapticLevelStrong
    }

    fun hapticStrengthSummary(strength: Int): String {
        val clean = strength.coerceIn(0, HAPTIC_STRENGTH_MAX)
        return if (clean <= 0) {
            settings.hapticLevelOff
        } else {
            "${hapticStrengthBandLabel(clean)} $clean%"
        }
    }

    private companion object {
        private const val HAPTIC_BAND_WHISPER_MAX = 10
        private const val HAPTIC_BAND_NIGHT_MAX = 25
        private const val HAPTIC_BAND_SOFT_MAX = 45
        private const val HAPTIC_BAND_MEDIUM_MAX = 68
        private const val HAPTIC_BAND_CRISP_MAX = 88
        private const val HAPTIC_STRENGTH_MAX = 100
    }

    fun localizeChineseBadge(rawBadge: String): String {
        if (rawBadge == "/@") return rawBadge
        val hasTradSuffix = rawBadge.endsWith("·繁")
        val base = rawBadge.removeSuffix("·繁")
        val localizedBase = when (base) {
            "全拼" -> deck.chineseBadgeQuanpin
            "小鶴", "小鹤" -> deck.chineseBadgeXiaohe
            "九宫", "九宮" -> deck.chineseBadgeT9
            else -> base
        }
        return if (hasTradSuffix) "$localizedBase${deck.chineseBadgeTraditionalSuffix}" else localizedBase
    }

    fun localizeChineseModeLabel(mode: LiteSchemaMode): String = when (mode) {
        LiteSchemaMode.T9_PINYIN -> deck.chineseBadgeT9
        LiteSchemaMode.XIAOHE_SHUANGPIN -> deck.chineseBadgeXiaohe
        else -> deck.chineseBadgeQuanpin
    }

    private fun localizeLetterKeyLabel(spec: KeySpec, modifiers: ModifierIndicatorState): String? {
        if (!spec.action.startsWith("CHAR:") || spec.label.length != 1 || !spec.label[0].isLetter()) return null
        return if (modifiers.shiftActive || modifiers.shiftLocked) spec.label.uppercase() else spec.label.lowercase()
    }

    private fun localizePasteKeyLabel(rawLabel: String, useFallbackPasteEmoji: Boolean): String = when {
        useFallbackPasteEmoji -> "📋"
        rawLabel == "粘贴" -> deck.keyPaste
        else -> rawLabel
    }

    fun localizeKeyDisplayLabel(
        spec: KeySpec,
        modifiers: ModifierIndicatorState,
        useFallbackPasteEmoji: Boolean
    ): String {
        localizeLetterKeyLabel(spec, modifiers)?.let { return it }
        return when (spec.action) {
            "TOGGLE_LANG" -> if (modifiers.isChineseMode) deck.keyToggleLangChinese else deck.keyToggleLangEnglish
            "T9_KEY_1" -> if (modifiers.hasChinesePreEdit) deck.keyT9Segment else "/"
            "OPEN_T9_SYMBOL_PANEL" -> deck.keySymbolPanel
            "CLOSE_T9_SUBPANEL" -> deck.keyBack
            "PASTE_CLIPBOARD" -> localizePasteKeyLabel(spec.label, useFallbackPasteEmoji)
            else -> spec.label
        }
    }

    fun localizeKeySubLabel(spec: KeySpec): String = when (spec.subLabel) {
        "F/符" -> deck.keySubFnSymbol
        "全/雙", "全/双" -> deck.keyFlickScheme
        "上翻" -> deck.keySubPageUp
        "下翻" -> deck.keySubPageDown
        else -> spec.subLabel
    }

    fun localizeKeyFlickLabel(rawLabel: String): String = when (rawLabel) {
        "全/雙", "全/双" -> deck.keyFlickScheme
        "简/繁", "簡/繁" -> deck.keyFlickVariant
        "重输", "重輸" -> deck.keyFlickClear
        else -> rawLabel
    }

    fun sideRailCollapseLabel(dockOnRightEdge: Boolean): String =
        if (dockOnRightEdge) deck.sideRailCollapseRight else deck.sideRailCollapseLeft

    fun sideRailExpandLabel(dockOnRightEdge: Boolean): String =
        if (dockOnRightEdge) deck.sideRailExpandRight else deck.sideRailExpandLeft

    fun dockMergedHandToggleLabel(handMode: DeckHandMode): String =
        if (handMode == DeckHandMode.LEFT_ONE_HANDED) deck.dockLeftOneHandedToggle else deck.dockRightOneHandedToggle

    fun formatStretchBanner(cols: Int, rows: Int, stretchSummary: String): String =
        "${deck.stretchBannerPrefix} • PTY $cols×$rows • $stretchSummary"
}
