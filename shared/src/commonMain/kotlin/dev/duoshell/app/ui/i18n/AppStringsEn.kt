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

object AppStringsEn : AppStrings {
    override val effectiveLanguage: AppLanguage = AppLanguage.EN

    override val common: CommonStrings = object : CommonStrings {
        override val close: String = "Close"
        override val cancel: String = "Cancel"
        override val confirm: String = "Confirm"
        override val done: String = "Done"
        override val back: String = "Back"
        override val deleteShort: String = "Del"
        override val edit: String = "Edit"
        override val connect: String = "Connect"
        override val retry: String = "Retry"
        override val off: String = "Off"
        override val on: String = "On"
        override val none: String = "None"
        override val secondShortSuffix: String = "s"
        override val minuteUnit: String = "m"
        override val hourUnit: String = "h"
        override val secondUnit: String = "s"
    }

    override val settings: SettingsStrings = object : SettingsStrings {
        override val dialogTitle: String = "DuoShell Settings"
        override val dialogSubtitleVersionPrefix: String = "v"
        override val resetDefaultsButton: String = "Reset Defaults"
        override val resetConfirmTitle: String = "Reset Defaults?"
        override val resetConfirmBody: String =
            "Restore theme palette, deck sizing, utility board, IME options, OLED protection, and power policy to " +
                "defaults (your language and saved SSH hosts will be preserved)."
        override val resetConfirmAction: String = "Reset"

        override val categoryGeneralTitle: String = "General & Language"
        override val categoryAppearanceTitle: String = "Appearance & Display"
        override val categoryLayoutTitle: String = "Deck Layout & Sizing"
        override val categoryImeTitle: String = "Input Method (IME)"
        override val categoryAudioGesturesTitle: String = "Audio, Haptics & Gestures"
        override val categoryBayTheaterTitle: String = "Utility Board & Theater"
        override val categoryPowerTitle: String = "Background & Power"

        override val languageSectionTitle: String = "App Language"
        override val languageSectionDesc: String =
            "Choose display language; Follow System matches your device locale across Simplified Chinese, " +
                "Traditional Chinese, and English"
        override val languageFollowSystemActivePrefix: String = "Active: "
        override val resetSectionTitle: String = "Reset Configuration"
        override val resetSectionDesc: String =
            "Restore ergonomic deck sizing, visual palette, utility boards, and IME preferences to recommended defaults"
        override val versionSectionTitle: String = "Version & Build"
        override val versionSummaryPrefix: String = "build "
        override val privacyPolicyTitle: String = "Privacy & Data Policy"
        override val privacyPolicySubtitle: String = "Local-first storage, zero tracking, and permission usage"
        override val privacyPolicySections: List<Pair<String, String>> = listOf(
            "1. Local-First & SSH Vault" to
                "Saved SSH host profiles, passwords, and private keys are encrypted locally via Android Keystore (AES-256-GCM) and never uploaded to developer servers. Connections go strictly to hosts you configure.",
            "2. Zero Ads & Zero Tracking" to
                "DuoShell includes no ad SDKs, third-party analytics, or background telemetry, and never collects or shares keystrokes, terminal output, or host inventories.",
            "3. Microphone & Voice Input" to
                "Microphone access is requested strictly on demand when you tap voice input. Offline mode transcribes locally on-device; online mode sends audio only to the speech service you select.",
            "4. On-Demand Model Downloads" to
                "Optional handwriting OCR and offline speech models are data weights fetched only upon explicit user action in settings; no executable code is downloaded at runtime.",
            "5. Background Keep-Alive & Deletion" to
                "Foreground service and notification permissions are used solely to keep active SSH sessions alive with visible status. You can delete hosts/keys anytime or uninstall to erase all local data."
        )

        override val visualThemeLabel: String = "Visual Theme:"
        override val neonGlassIntensityLabel: String = "Neon & Glass Intensity:"
        override val terminalPaletteLabel: String = "Terminal Palette:"
        override val terminalPaletteFollowingPrefix: String = "Following theme → "
        override val terminalPaletteOverridePrefix: String = "Custom override → "
        override val terminalPaletteOverrideSuffix: String = " (deck theme unchanged)"
        override val kaleidoAccentTitle: String = "Kaleido Color E-Ink Accent Mode"
        override val kaleidoAccentDesc: String =
            "Keeps 95% crisp monochrome paper and body text with deep high-contrast color accents for status markers, diff gutters, headings, callouts, and low-quota alerts"
        override val terminalFontSizeLabel: String = "Terminal Font Size:"
        override val agentProcessFontScaleLabel: String = "Agent Thought/Tool Font:"
        override val agentProcessFontScaleOff: String = "100% (Off)"

        override val oledSectionTitle: String = "OLED Burn-In & Screensaver"
        override val pixelOrbitTitle: String = "Pixel Orbit Protection"
        override val pixelOrbitDesc: String =
            "Subtly shifts thumb decks and side rail across a ±2px 12-point ring every 90s while keeping PTY size steady"
        override val deckAutoDimTitle: String = "Deck Auto-Dim:"
        override val deckAutoDimDesc: String =
            "Dims thumb decks to 15% when idle (terminal stays bright); tap any key to wake instantly"
        override val oledScreensaverTitle: String = "OLED Black Screensaver:"
        override val oledScreensaverDesc: String =
            "Switches to a #000000 burn-in-safe HUD while keeping SSH alive; tap anywhere to wake without misclicks"
        override val screensaverVisibilityTitle: String = "Screensaver Visibility:"
        override val screensaverVisibilityDesc: String =
            "Adjusts HUD border and clock luminance to prevent mistaking it for screen-off while keeping pure-black bg"

        override val screenOrientationLabel: String = "Screen Orientation:"
        override val screenOrientationDesc: String =
            "Follows system rotation by default; manually lock landscape or portrait on tablets or handhelds"
        override val dualScreenModeLabel: String = "Dual-Screen Mode:"
        override val dualScreenModeDesc: String =
            "Split terminal and deck across two displays when a secondary screen is attached."
        override val dualScreenRoleLabel: String = "Dual-Screen Role:"
        override val dualScreenRoleDesc: String =
            "Choose which screen shows the terminal and which hosts the deck. Tap ⇄ anytime to swap."
        override val dualScreenSecondaryThemeLabel: String = "Secondary Display Theme:"
        override val dualScreenSecondaryThemeDesc: String =
            "Auto enables monochrome E-Ink on hybrid E-Ink secondary panels (such as S5 Pro) " +
                "while keeping color displays intact."
        override val dualScreenRowHeightTitle: String = "Dual-Screen Row Heights:"
        override val dualScreenRowHeightDesc: String =
            "Balance top 2 aux rows, 4 main rows, and spacebar row height; center keeps all 7 rows equal."
        override val dualScreenRowHeightSteps: List<String> =
            listOf("Compact", "Snug", "Equal 7", "Tall Aux", "XL Aux")
        override val gamepadShortcutsTitle: String = "Handheld Gamepad Terminal Shortcuts"
        override val gamepadShortcutsDesc: String =
            "Map physical D-Pad, sticks, shoulders, triggers, and ABXY to terminal controls " +
                "(D-Pad arrows, L-Stick scroll & L/R ^b p/n, R-Stick font zoom, L1/LB Ctrl & chords/turbo, " +
                "R1/RB ^b, L2/R2 scroll, A Enter, 2-tap guarded B Esc / L1+B Ctrl+C / L1+A Ctrl+D, " +
                "Start Menu, Select Swap)."
        override val gamepadStickRadarTitle: String = "Analog Stick Zone Guidance Overlay"
        override val gamepadStickRadarDesc: String =
            "Show a compact translucent radar when a stick misses its valid sector, threshold, or cooldown"
        override val deckLayoutStyleLabel: String = "Deck Layout Style:"
        override val deckLayoutStyleDesc: String =
            "Streamlined uses a 5-row keypad, collapsible 1-row quick strip, and decluttered dock; " +
                "switch back to Classic anytime"
        override val handModeLabel: String = "Deck Hand Mode:"
        override val symmetricStretchLabel: String = "Symmetric Left/Right Deck Stretching"
        override val leftDeckWidthLabel: String = "Left Deck Width:"
        override val rightDeckWidthLabel: String = "Right Deck Width:"
        override val oneHandedWidthLabel: String = "One-Handed Deck Width:"
        override val maxWidthCenterInvariantSuffix: String = ", Center ≥ 1/3"
        override val sideRailTitle: String = "Opposite-Edge Adjustable Side Rail"
        override val sideRailDesc: String =
            "Keeps a resizable rail on the opposite edge in one-handed mode (44–96dp, default 48dp; ESC/^C " +
                "with mistouch guard, 1:1 symbol scroll, ^A & Hide)"
        override val sideRailStateLabel: String = "Rail State:"
        override val sideRailExpandedPrefix: String = "Expanded ("
        override val sideRailCollapsedLabel: String = "Collapsed (16dp)"
        override val sideRailWidthLabel: String = "Side Rail Width (1:1 Square Keys):"
        override val sideRailNarrowWarning: String =
            "Window too narrow; side rail auto-collapsed to keep Center Terminal ≥ 1/3 width"
        override val keypadHeightLabel: String = "Thumb Matrix Height:"
        override val bottomLiftLabel: String = "Bottom Dock Lift:"

        override val chineseSchemeLabel: String = "Chinese Scheme:"
        override val chineseSchemeQuanpin: String = "Quanpin"
        override val chineseSchemeXiaohe: String = "Xiaohe"
        override val chineseScriptLabel: String = "Script:"
        override val chineseScriptSimplified: String = "Simplified"
        override val chineseScriptTraditional: String = "Traditional"
        override val oneHandedT9Title: String = "One-Handed Chinese T9 Grid"
        override val oneHandedT9Desc: String =
            "Switches to a 5×4 T9 keypad in Chinese mode (flick up for digits) and restores 10×6 in English mode"
        override val scenarioKeyboardTitle: String = "Parallel 5-Scenario Keyboard Mode:"
        override val scenarioKeyboardDesc: String =
            "Auto-switches across Dual-Screen, Portrait, and Landscape hand modes; every scenario except " +
                "Split allows independent QWERTY or T9"
        override val scenarioSplitRowLabel: String = "Split (Landscape)"
        override val scenarioSplitFixedNote: String = "Fixed 10-col QWERTY"
        override val scenarioOneHandedRowLabel: String = "Left / Right (Shared)"
        override val scenarioPortraitRowLabel: String = "Portrait"
        override val scenarioDualScreenRowLabel: String = "Dual Screen"
        override val scenarioModeQwerty: String = "QWERTY"
        override val scenarioModeT9: String = "T9 Grid"
        override val cursorFollowTitle: String = "Cursor-Follow & Inline Pre-Edit"
        override val cursorFollowDesc: String =
            "Anchors candidate bar near terminal cursor with underlined top match; manual drag switches to fixed position"
        override val cloudBubbleTitle: String = "Finger-Emergence Cloud Bubble"
        override val cloudBubbleDesc: String =
            "Floats compact candidate bubble from your fingertip to the terminal margin without obscuring keys"
        override val floatingOverlayTitle: String = "Floating Candidate Position"
        override val resetFloatingPosition: String = "Reset Position"
        override val englishBubbleSectionTitle: String = "English Streak Bubble & Safe Autocorrect"
        override val englishBubbleTitle: String = "English Rapid-Typing Letter Bubble"
        override val englishBubbleDesc: String =
            "Displays recently typed letters while typing fast in English; clears after 1.5s idle or Enter/Space/Symbol"
        override val englishAutocorrectTitle: String = "Space/Punctuation Autocorrect (Off by Default)"
        override val englishAutocorrectDesc: String =
            "Corrects common lowercase typos on Space or basic punctuation (Backspace reverts); off by default for raw CLI"
        override val englishGuardrailNote: String =
            "Terminal guardrails: pauses during password prompts; skips Ctrl/Alt/Super, arrows/ESC/Tab, " +
                "CLI flags & paths (-rf, ./foo, snake_case, sha256), and alternate-screen TUIs"

        override val keySoundToggleTitle: String = "Mechanical & Instrument Key Sounds"
        override val keySoundVolumeLabel: String = "Key Sound Volume:"
        override val keySoundStyleTitle: String = "Key Sound Style"
        override val previewArpeggio: String = "♪ Preview Arpeggio"
        override val previewBandEnsemble: String = "♪ Preview 4-Zone Band"
        override val bandZoneHeader: String = "4-Zone Band Routing (Letters / Numbers / Symbols / Function)"
        override val hapticToggleTitle: String = "Key Haptic Feedback"
        override val hapticStrengthLabel: String = "Haptic Strength:"
        override val hapticLevelOff: String = "Off"
        override val hapticLevelWhisper: String = "Whisper"
        override val hapticLevelNight: String = "Night"
        override val hapticLevelSoft: String = "Soft"
        override val hapticLevelMedium: String = "Med"
        override val hapticLevelCrisp: String = "Crisp"
        override val hapticLevelStrong: String = "Max"
        override val flickGestureTitle: String = "Bidirectional Up/Down Key Flick"
        override val flickGestureDesc: String =
            "Flick up or down for secondary symbols or shortcuts; slide back to center to cancel"
        override val invertFlickTitle: String = "Invert Flick Direction (Natural Pull-Down)"
        override val invertFlickDesc: String =
            "Pull down to bring the top sub-label into the keycap; push up for the bottom sub-label"
        override val chineseSwipeDownEnglishTitle: String = "Flick Down on Chinese Keys for Literal English"
        override val chineseSwipeDownEnglishDesc: String =
            "In Chinese QWERTY mode, flicking down on a letter key sends that literal English letter directly"
        override val spacebarScrubTitle: String = "Spacebar Horizontal Cursor Scrubbing"

        override val upperBayTitle: String = "Utility Board"
        override val upperBayDesc: String =
            "Switch Telemetry, Whiteboard sketching with SSH upload, Trackpad, AI Quick Shelf, or Theater; " +
                "exclusive 1-of-2 toggle with keyboard in Dual-Screen & Portrait"
        override val primaryBayLabel: String = "Split Primary / One-Handed Board:"
        override val leftSplitBayLabel: String = "Split Left Board:"
        override val dualScreenBoardModuleLabel: String = "Dual-Screen Utility Board:"
        override val portraitBoardModuleLabel: String = "Portrait Utility Board:"
        override val theaterMatchupLabel: String = "Theater Scene:"
        override val theaterRotationLabel: String = "Auto-Rotation:"
        override val theaterRotationIntervalLabel: String = "Rotation Interval:"
        override val settingsSectionDualScreenDisplay: String = "Dual-Screen Display & Theme"
        override val settingsSectionDualScreenDeck: String = "Dual-Screen Deck Style & Sizing"
        override val settingsSectionLandscapeHandMode: String = "Landscape Split / One-Handed Layout"
        override val settingsSectionDualScreenAndGamepad: String = "Dual-Screen & Gamepad Shortcuts"
        override val settingsSectionOtherScenarioIme: String = "Other Scenario Keyboard Modes"
        override val settingsSectionFloatingCandidateFolded: String = "Floating Candidate Bar (Single-Screen Landscape)"
        override val settingsSectionOtherScenarioBoards: String = "Other Scenario Utility Boards"
        override val settingsSectionTheater: String = "Stage Theater"

        override val powerSectionTitle: String = "Background Power & Keep-Alive"
        override val powerSectionDesc: String =
            "Pauses UI animations, telemetry polling, and wake locks in background to save battery"
        override val longKeepAliveCapLabel: String = "Long Keep-Alive WakeLock Cap:"

        override val summaryLanguageManual: String = "Custom"
        override val summarySplitSymmetric: String = "Symmetric"
        override val summarySplitCustom: String = "Custom"
        override val summarySideRailOn: String = "Rail On"
        override val summarySideRailOff: String = "Rail Off"
        override val summaryT9On: String = "T9 On"
        override val summaryT9Off: String = "T9 Off"
        override val summarySoundOff: String = "Muted"
        override val summaryHapticOn: String = "Haptics On"
        override val summaryHapticOff: String = "Haptics Off"
        override val summaryTheaterPrefix: String = "Theater: "
        override val classicOnlyImeCollapsedTitle: String =
            "Classic Deck Only (Inactive in Current Mode)"
        override val classicOnlyImeCollapsedSubtitle: String =
            "Only applies to Classic Deck or Landscape Split fallback; configure Integrated mode in DuoIME settings above."
        override val classicOnlyGesturesCollapsedTitle: String =
            "Classic Deck Gestures (Inactive in Current Mode)"
        override val classicOnlyGesturesCollapsedSubtitle: String =
            "Configure Integrated DuoIME flick & spacebar scrub under IME → DuoIME Keyboard Preferences; these toggles apply only to Classic Deck."
        override val remoteMicForwardingTitle: String =
            "Remote Mic Forwarding (Antigravity /record)"
        override val remoteMicForwardingDesc: String =
            "Automatically forward this device's mic over SSH (127.0.0.1:24713) so remote `agy /record` dictation works out of the box. Mic activates only while recording."
        override val remoteMicAutoExportTitle: String =
            "Auto-export ANTIGRAVITY_MIC on SSH login"
        override val remoteMicAutoExportDesc: String =
            "Automatically export ANTIGRAVITY_MIC when opening an SSH shell so hosts without AcceptEnv work without manual config."
        override val remoteMicRecordingBadge: String = "● MIC"
        override val remoteMicPermissionNeededBadge: String = "MIC PERMISSION"

        override val hardwareKeyboardSectionTitle: String = "Hardware Keyboard"
        override val hardwareKeyboardAutoHideTitle: String =
            "Auto-hide on-screen deck when hardware keyboard attached"
        override val hardwareKeyboardAutoHideDesc: String =
            "You can still summon DuoIME anytime with the keyboard chip for Chinese Pinyin or quick keys."
        override val iosEngineSectionTitle: String = "DuoIME Engine Status"
        override val iosHandwritingLabel: String = "Handwriting"
        override val iosHandwritingReadyValue: String = "Apple Vision (Offline)"
        override val iosWordLearningLabel: String = "Word Learning"
        override val iosWordLearningPersistentValue: String = "Persistent"
        override val iosWordLearningSessionOnlyValue: String = "Session Only"
        override val iosWordLearningErrorValue: String = "Write Error"
    }

    override val ssh: SshStrings = object : SshStrings {
        override val savedHostsTitle: String = "SAVED SSH HOSTS"
        override val newHostButton: String = "+ New"
        override val hostsListNavButton: String = "Hosts"
        override val noSavedHostsHint: String =
            "No saved hosts yet.\nFill out the host form to connect to your workstation or cloud VM."
        override val newConnectionTitle: String = "NEW SSH CONNECTION"
        override val editHostTitle: String = "EDIT HOST"
        override val aliasLabel: String = "Alias (optional)"
        override val usernameLabel: String = "Username *"
        override val hostnameLabel: String = "Hostname / IP *"
        override val hostnamePlaceholder: String = "e.g. devbox.local"
        override val portLabel: String = "Port"
        override val portErrorHint: String = "Port 1-65535"
        override val startupCmdLabel: String = "Startup Command (e.g. tmux attach || tmux)"
        override val authLabel: String = "Auth:"
        override val authPasswordChip: String = "Password"
        override val authPrivateKeyChip: String = "Ed25519 / RSA Key"
        override val authPasswordBadge: String = "PASSWORD"
        override val authKeyBadge: String = "KEY"
        override val sshPasswordLabel: String = "SSH Password (encrypted via Android Keystore)"
        override val saveOnlyButton: String = "Save Only"
        override val saveAndConnectButton: String = "Save & Connect SSH"

        override val fallbackCountSuffix: String = " fallback"
        override val fallbackSectionTitle: String = "Fallback Hosts / IPs (tried in order, supports host:port)"
        override val fallbackAddButton: String = "+ Add Fallback"
        override val fallbackEmptyHintPrefix: String =
            "Optional: e.g. 100.64.0.12 or home.example.com:2222 (inherits primary port :"
        override val fallbackDuplicateHint: String = "Duplicate of primary or earlier entry; skipped on connect"
        override val fallbackInheritPortPrefix: String = "No port specified; inherits primary :"
        override val fallbackRowPlaceholder: String = "100.64.0.12 or home.example.com:2222"

        override val keyImportFailedPrefix: String = "Failed to import key into Vault: "
        override val saveFailedConnectHint: String =
            "Save failed: Android Keystore encryption unavailable; draft preserved without connecting"
        override val saveFailedKeepDraftHint: String =
            "Save failed: Android Keystore encryption unavailable; draft and existing credentials preserved"
        override val keyGeneratedNoticePrefix: String = "Generated Ed25519 key and stored encrypted in Vault: "
        override val keyGenerateFailedPrefix: String = "Failed to generate and store key: "
        override val pubKeyCopiedNotice: String = "Copied public key! Paste into ~/.ssh/authorized_keys"
        override val keyImportedNoticePrefix: String = "Imported and encrypted key in Vault: "
        override val keyImportErrorPrefix: String = "Key import failed: "
        override val vaultUnavailableError: String = "Encrypted SSH vault unavailable"

        override val syncSshButton: String = "⇅ Sync .ssh from Computer"
        override val vaultBrowserButton: String = "Manage Keys"

        override val syncDialogTitle: String = "Sync .ssh from Computer"
        override val syncDialogTitlePrefix: String = "Sync .ssh · "
        override val syncSourcePickerDesc: String =
            "Read-only pull of your computer's .ssh folder. Automatically encrypts keys and updates your host list " +
                "without modifying the remote computer."
        override val syncSourceEmptyHint: String =
            "No connected or saved host yet.\nAdd and connect to the computer that holds your .ssh folder first, " +
                "then come back to sync all keys and hosts automatically."
        override val syncActiveSessionLabelPrefix: String = "Active session: "
        override val syncSavedHostsHeader: String = "Or sync from a saved host"
        override val syncActionLabel: String = "Sync"
        override val syncInProgressTitle: String = "Syncing and encrypting .ssh..."
        override val syncInProgressDesc: String =
            "Read-only sync — remote files are never modified. Hosts will be updated automatically while " +
                "preserving phone-side settings."
        override val syncFailedPrefix: String = "Sync failed: "
        override val syncFailedRollbackHint: String = "Your existing keys and saved hosts were not changed."
        override val syncRetryButton: String = "Retry"
        override val syncDoneTitle: String = "✓ Sync Complete"
        override val syncAlreadyUpToDateTitle: String = "✓ Already Up to Date"
        override val syncSummaryFilesUpdatedPrefix: String = "Encrypted & synced "
        override val syncSummaryFilesUnit: String = " .ssh file(s)"
        override val syncSummaryFilesUpToDatePrefix: String = ".ssh files up to date ("
        override val syncSummaryFilesUpToDateSuffix: String = ")"
        override val syncSummaryNoRemoteFiles: String = "No syncable files found in remote ~/.ssh"
        override val syncSummaryKnownHostsAddedPrefix: String = "Merged "
        override val syncSummaryKnownHostsAddedSuffix: String = " trusted host record(s)"
        override val syncSummaryHostsPrefix: String = "Host list: "
        override val syncSummaryHostsAddedPrefix: String = "added "
        override val syncSummaryHostsUpdatedPrefix: String = "updated "
        override val syncSummaryHostsUnit: String = " host(s)"
        override val syncSummaryHostsUpToDatePrefix: String = "Host list up to date ("
        override val syncSummaryHostsUpToDateSuffix: String = " host(s))"
        override val syncSummaryNoConfigFile: String =
            "No .ssh/config on computer; synced keys & known_hosts only"
        override val syncSummaryNoConfigHosts: String = "No concrete hosts in config; host list unchanged"
        override val syncSummaryUnsupportedJumpPrefix: String =
            "⚠ Jump-host options unsupported on phone (will connect directly): "
        override val syncSummaryFilteredPrefix: String = "Automatically skipped "
        override val syncSummaryFilteredSuffix: String = " unsupported item(s)"

        override val authPromptPasswordTitlePrefix: String = "SSH Password · "
        override val authPromptPasswordField: String = "Password"
        override val authPromptPassphraseTitlePrefix: String = "Key Passphrase · "
        override val authPromptPassphraseField: String = "Passphrase"
        override val authPromptHostKeyTitle: String = "Verify Host Fingerprint"
        override val authPromptHostKeyReject: String = "Reject & Abort"
        override val authPromptHostKeyTrust: String = "Trust & Save to known_hosts"
        override val authPromptConfirmContinue: String = "Continue"
        override val authPromptKeyboardInteractivePrefix: String = "Interactive Auth · "
        override val authPromptDefaultLabel: String = "Response"
        override val authPromptSubmit: String = "Submit"

        override val vaultBrowserTitle: String = "Saved Keys & .ssh Files"
        override val vaultBrowserSubtitle: String =
            "All files are stored encrypted via Android Keystore. Only names and sizes are shown here; you can " +
                "remove entries anytime."
        override val vaultReadFailedPrefix: String = "Failed to read keys: "
        override val vaultEmptyNotice: String = "No saved keys or .ssh files yet."
        override val vaultKindPrivateKey: String = "Private Key"
        override val vaultKindPublicKey: String = "Public Key"
        override val vaultKindConfig: String = "Config"
        override val vaultKindKnownHosts: String = "Known Hosts"
        override val vaultKindAuthorizedKeys: String = "Authorized Keys"
        override val vaultKindOther: String = "File"

        override val keyGenerateButton: String = "⚡ Generate Ed25519 Keypair"
        override val keyCopyPublicButton: String = "Copy Public Key"
        override val keyHideImportField: String = "Hide Import"
        override val keyShowImportField: String = "📥 Import / Paste Key"
        override val keyPassphraseLabel: String = "Key Passphrase (optional)"
        override val keyBoundMissingSuffix: String = " (missing in Vault)"
        override val keyBoundLegacyNotice: String =
            "🔒 Legacy key bound (auto-migrates into encrypted Vault on save; plaintext never shown)"
        override val keyBoundStorageHint: String = "B • Stored encrypted in Android Keystore Vault (shareable)"
        override val keyUnbindButton: String = "Unbind"
        override val keyPickerHeader: String = "Select an existing Vault private key (shareable across hosts)"
        override val keyPickerEmptyHint: String =
            "No private keys saved yet. Generate a keypair, paste/import below, or use \"Sync .ssh from Computer\"."
        override val keyNameFieldLabel: String = "Key Name (optional, e.g. id_work)"
        override val keyPemFieldLabel: String = "Paste PEM / OpenSSH Private Key (masked, saved to Vault)"
        override val keyImportPrivacyHint: String =
            "Deduplicated by SHA-256 in Vault; input buffer is cleared immediately on save."
        override val keyImportBindButton: String = "Import & Bind"
        override val vaultToolsSectionTitle: String = ".ssh Sync & Keys"
        override val advancedOptionsTitle: String = "Advanced (Fallback / Startup)"

        override val downloadConfirmTitle: String = "Confirm File Download"
        override val downloadProgressTitle: String = "Downloading File"
        override val downloadDoneTitle: String = "✓ Download Complete"
        override val downloadFailedTitle: String = "Download Failed"
        override val downloadConfirmNotice: String = "Review the remote path before saving from this SSH session."
        override val downloadHostLabel: String = "Host"
        override val downloadRemotePathLabel: String = "Remote Path"
        override val downloadSizeLabel: String = "Size"
        override val downloadCheckingInfo: String = "Checking remote file info..."
        override val downloadSymlinkBadge: String = "Symlink target"
        override val downloadSaveButton: String = "Save to Device..."
        override val downloadOpenNowButton: String = "Open Now"
        override val downloadRetryCheckButton: String = "Retry Check"
        override val downloadSuppressedPrefix: String = "Ignored "
        override val downloadSuppressedSuffix: String = " extra burst request(s)"
        override val downloadSavedPrefix: String = "Saved "
        override val downloadOpenFailedNotice: String = "No app found to open this file; it has been saved."
        override val downloadErrorNotConnected: String = "SSH session is not connected."
        override val downloadErrorInvalidPath: String = "Remote file path is invalid or unsafe."
        override val downloadErrorNotFound: String = "Remote file not found."
        override val downloadErrorPermissionDenied: String = "Permission denied for this remote file."
        override val downloadErrorNotRegularFile: String = "Remote path is not a regular file."
        override val downloadErrorSftpUnavailable: String = "SFTP subsystem is unavailable on this host."
        override val downloadErrorTooLarge: String = "Remote file exceeds the maximum allowed size."
        override val downloadErrorTimeout: String = "Transfer timed out; partial file was cleaned up."
        override val downloadErrorWriteFailed: String = "Unable to write to the selected destination."
        override val downloadErrorTransferFailed: String = "Download interrupted; partial file was cleaned up."

        override val disconnectButton: String = "Disconnect"
        override val connectedBadge: String = "Connected"
        override val connectingBadge: String = "Connecting"
        override val sshPasswordKeychainLabel: String = "SSH Password (stored in Apple Keychain)"
        override val authPrivateKeyEd25519Chip: String = "Ed25519 Key"
        override val importSshConfigButton: String = "Import ~/.ssh/config"
        override val importSshConfigTitle: String = "Import ~/.ssh/config"
        override val importChooseFileButton: String = "Choose ~/.ssh/config File"
        override val importPasteHint: String = "Or paste OpenSSH config text below (up to 256 KiB):"
        override val importParsePreviewButton: String = "Parse & Preview Hosts"
        override val importParserNotesTitle: String = "Parser Notes"
        override val importPreviewSelectedLabel: String = "selected"
        override val importSelectedButton: String = "Import Selected"
        override val importAllDuplicatesNotice: String = "All selected hosts already exist."
        override val importConfigTooLargeError: String = "SSH config exceeds the 256 KiB safety limit."
        override val tofuSectionTitle: String = "Trusted SSH Host Keys (TOFU)"
        override val tofuResetButton: String = "Reset"
        override val keyDirectPemHint: String = "Paste an OpenSSH Ed25519 private key or generate a new keypair."
        override val keyDirectPemLabel: String = "OpenSSH Ed25519 Private Key (Apple Keychain)"
        override val passwordRequiredError: String = "Password is required for password authentication."
        override val showPasswordLabel: String = "Show"
        override val hidePasswordLabel: String = "Hide"
        override val keyGeneratedKeychainNotice: String = "Generated new Ed25519 keypair (saved to Keychain on Save)."
        override val publicKeySectionHint: String = "Public Key (add to ~/.ssh/authorized_keys)"
    }

    override val deck: DeckUiStrings = object : DeckUiStrings {
        override val sessionLocalFallback: String = "local"
        override val dockSshCompact: String = "SSH"
        override val dockSshFull: String = "+SSH"
        override val dockVoiceActive: String = "●Mic"
        override val dockOneHandedToggle: String = "⇄1H"
        override val dockLeftOneHandedToggle: String = "L1H⇄"
        override val dockRightOneHandedToggle: String = "R1H⇄"
        override val stretchBannerPrefix: String = "🔓 STRETCH (Center ≥ 1/3)"
        override val stretchSplitPrefix: String = "Deck"
        override val stretchLeftPrefix: String = "Left"
        override val stretchRightPrefix: String = "Right"
        override val stretchRailPrefix: String = "Rail"
        override val bottomLiftPrefix: String = "Lift +"
        override val bannerAutoReconnecting: String = "Auto-reconnecting..."
        override val bannerConnectionLost: String = "Connection lost; last screen preserved"
        override val bannerSessionDisconnected: String = "Session disconnected; last screen preserved"

        override val bayRestoreModule: String = "+ Utility Board"
        override val trackpadTitle: String = "⇅ TRACKPAD"
        override val trackpadHint: String = "1F Cursor · 2F Scroll"
        override val trackpadSelectingHint: String = "Selecting · Glide to end"
        override val trackpadLeftClickButton: String = "Left / Hold Drag"
        override val trackpadSelectLockButton: String = "Select Lock"
        override val trackpadSelectFinishButton: String = "✓ Finish Copy"
        override val terminalSelectionCopiedBadge: String = "✓ Copied"

        override val candidatePinyinPrefix: String = "Pinyin:"
        override val candidateExpandContentDesc: String = "Expand 4-row candidates"
        override val candidateCollapseContentDesc: String = "Collapse candidates"
        override val candidateBackspaceContentDesc: String = "Delete pre-edit character"
        override val variantSimplifiedChip: String = "S"
        override val variantTraditionalChip: String = "T"
        override val chineseBadgeQuanpin: String = "QP"
        override val chineseBadgeXiaohe: String = "XH"
        override val chineseBadgeT9: String = "T9"
        override val chineseBadgeTraditionalSuffix: String = "·T"

        override val keyToggleLangChinese: String = "CN"
        override val keyToggleLangEnglish: String = "EN"
        override val keyT9Segment: String = "Seg"
        override val keySymbolPanel: String = "Sym"
        override val keyBack: String = "Back"
        override val keyPaste: String = "Paste"
        override val keyFlickScheme: String = "QP/XH"
        override val keyFlickVariant: String = "S/T"
        override val keyFlickClear: String = "Clr"
        override val keySubFnSymbol: String = "F/Sym"
        override val keySubPageUp: String = "Up"
        override val keySubPageDown: String = "Down"
        override val sideRailExpandRight: String = "‹Open"
        override val sideRailExpandLeft: String = "Open›"
        override val sideRailCollapseRight: String = "Hide›"
        override val sideRailCollapseLeft: String = "‹Hide"

        override val theaterComboPrefix: String = "COMBO ×"

        override val auxStripCollapse: String = "▾ Hide"
        override val auxStripRestore: String = "▴ Quick Keys"
        override val dockQuickMenuTitle: String = "Quick Menu"
        override val dockQuickMenuLayoutSection: String = "Layout Style"
        override val dockQuickMenuAuxToggle: String = "Quick Aux Strip"
        override val dockQuickMenuToolsSection: String = "Tools & Dock Pins"
        override val dockQuickMenuPinLabel: String = "Pin"
        override val dockQuickMenuPinnedLabel: String = "Pinned"
        override val dockQuickMenuUnlockLayoutActive: String = "Layout Unlocked (Tap to Lock)"
        override val dockQuickMenuSshUnavailable: String = "No SSH"
        override val bayPickerTitle: String = "Switch Board"
        override val bayReturnToKeyboardPill: String = "⌨ Keys"
        override val stretchPortraitPrefix: String = "Portrait"
        override val portraitBayExpandPrefix: String = "⊞ Utility Board"
        override val portraitBayCollapsePrefix: String = "⌨ Keyboard"
        override val portraitBoardReturnKeyboard: String = "⌨ Keyboard"
        override val dockQuickMenuDualScreenToggle: String = "Dual Screen"
        override val dockQuickMenuSwapScreens: String = "Swap Screens"
        override val dualScreenSwapAction: String = "Swap primary and secondary screens"
        override val dualScreenMenuAction: String = "Open quick menu"
        override val einkFullRefreshAction: String = "E-Ink Full Refresh"
        override val hideKeyboardAction: String = "Hide Keyboard"
        override val showKeyboardAction: String = "Show Keyboard"
        override val dockKeyboardAction: String = "Dock Keyboard"
        override val deckHiddenTitle: String = "Keyboard Hidden"
        override val deckHiddenHint: String = "Secondary terminal active · Tap to summon"
        override val dockQuickMenuScenarioPrefix: String = "Scenario"
        override val gamepadArmEscHint: String = "Press again to send ESC"
        override val gamepadArmCtrlCHint: String = "Press again to send Ctrl+C"
        override val gamepadArmCtrlDHint: String = "Press again to send Ctrl+D"
        override val gamepadFontSizeHudPrefix: String = "Font "
        override val gamepadPillScrollUp: String = "Scroll ↑"
        override val gamepadPillScrollDown: String = "Scroll ↓"
        override val gamepadPillPageUp: String = "Page ↑"
        override val gamepadPillPageDown: String = "Page ↓"
        override val gamepadPillCandidateExpand: String = "Expand"
        override val gamepadPillCandidateCollapse: String = "Collapse"
        override val stickRadarOutOfZone: String = "Aim Sector"
        override val stickRadarLockedAxis: String = "Center Lock"
        override val stickRadarCooldown: String = "Cooldown"
    }

    override val overlays: OverlayStrings = object : OverlayStrings {
        override val shelfTitle: String = "⚡ AI Shelf"
        override val shelfModeDirectSend: String = "⏎ Send"
        override val shelfModeFill: String = "✏️ Fill"
        override val shelfStagingHeaderPrefix: String = "Staging · Paths & Clips"
        override val shelfEmptyHint: String = "Uploaded file/sketch paths & terminal copies appear here"
        override val shelfBadgePath: String = "PATH"
        override val shelfBadgeClip: String = "CLIP"
        override val shelfCapsuleHistory: String = "^R Hist"
        override val shelfCapsuleClearScreen: String = "Clear"

        override val whiteboardExpandOpen: String = "⛶ Open Board"
        override val whiteboardPaste: String = "📋 Paste"
        override val whiteboardPickPhoto: String = "🖼 Photo"
        override val whiteboardPick: String = "📎 File"
        override val whiteboardUpload: String = "🚀 Send"
        override val whiteboardUploadingCompact: String = "⏳..."
        override val whiteboardEmptyGlassHint: String = "🎨 Sketch / Send File"
        override val whiteboardEmptyPlainHint: String = "Sketch or paste"
        override val whiteboardModalTitle: String = "🎨 Whiteboard"
        override val whiteboardToolPen: String = "✎ Pen"
        override val whiteboardToolArrow: String = "↗ Arrow"
        override val whiteboardToolEraser: String = "⌫ Erase"
        override val whiteboardToolLasso: String = "◯ Lasso"
        override val whiteboardUndo: String = "↺ Undo"
        override val whiteboardClear: String = "🗑 Clear"
        override val whiteboardRemoveBg: String = "✕ No Img"
        override val whiteboardUploadingFull: String = "⏳ Sending..."
        override val whiteboardUploadAndInsert: String = "🚀 Send & Insert"
        override val whiteboardSendToTheater: String = "🎭 Stage"
        override val whiteboardCollapse: String = "✕ Close"

        override val telemetryLocalTitle: String = "LOCAL"
        override val telemetryTargetRemote: String = "SSH"
        override val telemetryTargetLocal: String = "Local"
        override val telemetryConnectingSsh: String = "Connecting SSH..."
        override val telemetryNotConnected: String = "Not connected"
        override val telemetryCollecting: String = "📊 Collecting..."
        override val telemetryTimeout: String = "Timed out"
        override val telemetrySampleFailed: String = "Sample failed"
        override val telemetryDisconnected: String = "Disconnected"

        override val herdrBoardModalTitle: String = "📡 Live Board"
        override val herdrBoardPickerFallback: String = "hc session"
        override val herdrBoardSshNotConnected: String = "Not connected"
        override val herdrBoardSshConnecting: String = "Connecting SSH..."
        override val herdrBoardHcMissingTitle: String = "hc not installed"
        override val herdrBoardHcMissingHint: String = "Install herdr-core (hc) in PATH on host"
        override val herdrBoardNoLiveTitle: String = "No live hc sessions"
        override val herdrBoardNoLiveHint: String = "Run hc on host then tap ↻"
        override val herdrBoardCollecting: String = "📡 Subscribing hc..."
        override val herdrBoardTimeout: String = "Timed out"
        override val herdrBoardReadFailed: String = "Read failed"
        override val herdrBoardClose: String = "✕ Close"
        override val herdrBoardModeLive: String = "Live"
        override val herdrBoardModeSummary: String = "Text"
        override val herdrBoardZoomReset: String = "Fit"

        override val readerKaleidoActiveLabel: String = "◈ Kaleido"
        override val readerKaleidoIdleLabel: String = "Kaleido"
        override val readerCopied: String = "✓ Copied"
        override val readerPrevPage: String = "Page up"
        override val readerNextPage: String = "Page down"
        override val readerPageProgressFullPrefix: String = "Page "
        override val readerPageProgressFullMid: String = ""
        override val readerEmptyHiddenProcess: String = "Process output is hidden; no main body content yet"
        override val readerEmptyNoText: String = "No readable terminal output available yet"
        override val readerShowProcess: String = "Show Process Output"
        override val readerDefaultTitle: String = "Reader View"
        override val readerSourceHctJson: String = "hct semantic extract"
        override val readerSourceHctScreen: String = "Terminal extract (deframed)"
        override val readerSourceTerminal: String = "Terminal extract"
        override val readerSourceHerdr: String = "herdr-core"
        override val readerRefresh: String = "Refresh"
        override val readerRefreshing: String = "Refreshing"
        override val readerJumpLatest: String = "Latest ⤓"
        override val readerCompactLabel: String = "Compact"
        override val readerRawLabel: String = "Raw"
        override val readerTopLabel: String = "⤒ Top"
        override val readerMoreSettings: String = "More options"
        override val readerFontSizeLabel: String = "Font size"
        override val readerCopyAll: String = "Copy all"
        override val readerCopySelection: String = "Copy"
        override val readerSelectionCopied: String = "✓ Copied text"
        override val readerSourcePrefix: String = "Source: "
        override val readerKaleidoLabel: String = "Kaleido accent"
        override val readerToggleOn: String = "On"
        override val readerToggleOff: String = "Off"
        override val readerTurnLatest: String = "Latest"
        override val readerTurnPrevious: String = "Prev"
        override val readerTurnEarlier: String = "Earlier"
        override val readerPrevTurn: String = "Previous reply"
        override val readerNextTurn: String = "Next reply"
        override val readerExpandProgressPrefix: String = "Show progress updates ("
        override val readerCollapseProgressPrefix: String = "Hide progress updates ("
        override val readerProgressCountSuffix: String = ")"
        override val readerTurnNoBodyYet: String = "No reply body yet"
        override val readerCopyTurn: String = "Copy reply"
        override val readerPromptExpand: String = "Expand prompt"
        override val readerPromptCollapse: String = "Collapse prompt"
        override val readerSpanDualScreen: String = "Span"
        override val readerSingleScreen: String = "Single"

        override val screensaverActiveBadge: String = "DuoShell Active · Unlocked"
        override val screensaverWakeHint: String = "Tap anywhere to wake · Do not press power button"
        override val screensaverNoSession: String = "No active terminal"
        override val screensaverNoSessionWake: String = "○ No active terminal · Tap anywhere to wake"
        override val screensaverDefaultSession: String = "Terminal Session"
        override val screensaverOutputActive: String = "⚡ Output streaming · Tap anywhere to wake"
        override val screensaverQuiet: String = "✓ Terminal idle · Tap anywhere to wake"
        override val screensaverQuietDurationPrefix: String = "✓ Terminal idle "
        override val screensaverIdleLabel: String = "Idle"
        override val screensaverWakeSuffix: String = " · Tap anywhere to wake"

        override val voiceListening: String = "Listening..."
        override val voiceSpeakNow: String = "Speak now..."
        override val voiceServiceUnavailable: String = "Speech service unavailable"
    }

    override val enums: EnumLabelStrings = object : EnumLabelStrings {
        override val appLanguages: Map<AppLanguage, String> = mapOf(
            AppLanguage.FOLLOW_SYSTEM to "Follow System",
            AppLanguage.ZH_CN to "简体中文",
            AppLanguage.ZH_TW to "繁體中文",
            AppLanguage.EN to "English"
        )
        override val visualThemes: Map<DeckVisualTheme, String> = mapOf(
            DeckVisualTheme.NEON_LIQUID_GLASS to "Neon Liquid Glass",
            DeckVisualTheme.CLASSIC_CHARCOAL to "Classic Charcoal",
            DeckVisualTheme.PAPER_PARCHMENT to "Paper Parchment",
            DeckVisualTheme.EINK_MONOCHROME to "E-Ink Monochrome"
        )
        override val terminalSchemes: Map<TerminalColorScheme, String> = mapOf(
            TerminalColorScheme.FOLLOW_VISUAL_THEME to "Follow Theme",
            TerminalColorScheme.CYBERDECK_DARK to "Cyberdeck Dark",
            TerminalColorScheme.BOOK_PAPER_WARM to "Daolin Cream Paper",
            TerminalColorScheme.BOOK_PAPER_IVORY to "Aged Parchment Map",
            TerminalColorScheme.GRUVBOX_LIGHT to "Gruvbox Light",
            TerminalColorScheme.SOLARIZED_LIGHT to "Solarized Light",
            TerminalColorScheme.EVERFOREST_LIGHT to "Everforest Light",
            TerminalColorScheme.CATPPUCCIN_LATTE to "Catppuccin Latte",
            TerminalColorScheme.ROSE_PINE_DAWN to "Rosé Pine Dawn",
            TerminalColorScheme.GITHUB_LIGHT to "GitHub Light",
            TerminalColorScheme.EINK_MONOCHROME to "E-Ink High Contrast",
            TerminalColorScheme.NORD_FROST to "Nord Frost",
            TerminalColorScheme.GRUVBOX_DARK to "Gruvbox Dark",
            TerminalColorScheme.TOKYO_NIGHT to "Tokyo Night",
            TerminalColorScheme.AMBER_PHOSPHOR to "Amber Phosphor"
        )
        override val terminalPaletteNames: Map<TerminalPaletteId, String> = mapOf(
            TerminalPaletteId.CYBERDECK_DARK to "Cyberdeck Dark",
            TerminalPaletteId.BOOK_PAPER_WARM to "Daolin Cream Paper",
            TerminalPaletteId.BOOK_PAPER_IVORY to "Aged Parchment Map",
            TerminalPaletteId.GRUVBOX_LIGHT to "Gruvbox Light",
            TerminalPaletteId.SOLARIZED_LIGHT to "Solarized Light",
            TerminalPaletteId.EVERFOREST_LIGHT to "Everforest Light",
            TerminalPaletteId.CATPPUCCIN_LATTE to "Catppuccin Latte",
            TerminalPaletteId.ROSE_PINE_DAWN to "Rosé Pine Dawn",
            TerminalPaletteId.GITHUB_LIGHT to "GitHub Light",
            TerminalPaletteId.NORD_FROST to "Nord Frost",
            TerminalPaletteId.GRUVBOX_DARK to "Gruvbox Dark",
            TerminalPaletteId.TOKYO_NIGHT to "Tokyo Night",
            TerminalPaletteId.AMBER_PHOSPHOR to "Amber Phosphor",
            TerminalPaletteId.EINK_MONOCHROME to "E-Ink Crisp Monochrome",
            TerminalPaletteId.EINK_KALEIDO to "E-Ink Kaleido Accent"
        )
        override val screenOrientationModes: Map<ScreenOrientationMode, String> = mapOf(
            ScreenOrientationMode.FOLLOW_SYSTEM to "Follow System",
            ScreenOrientationMode.LOCK_LANDSCAPE to "Lock Landscape",
            ScreenOrientationMode.LOCK_PORTRAIT to "Lock Portrait"
        )
        override val dualScreenModes: Map<DualScreenMode, String> = mapOf(
            DualScreenMode.AUTO to "Auto",
            DualScreenMode.ON to "On",
            DualScreenMode.OFF to "Off"
        )
        override val dualScreenRoles: Map<DualScreenRole, String> = mapOf(
            DualScreenRole.TERMINAL_ON_SECONDARY to "Terminal on Secondary",
            DualScreenRole.TERMINAL_ON_PRIMARY to "Terminal on Primary"
        )
        override val dualScreenSecondaryThemes: Map<DualScreenSecondaryTheme, String> = mapOf(
            DualScreenSecondaryTheme.AUTO to "Auto (Hybrid E-Ink)",
            DualScreenSecondaryTheme.FOLLOW_MAIN to "Follow Main",
            DualScreenSecondaryTheme.EINK_MONOCHROME to "E-Ink Monochrome"
        )
        override val deckLayoutStyles: Map<DeckLayoutStyle, String> = mapOf(
            DeckLayoutStyle.STREAMLINED to "Streamlined (Recommended)",
            DeckLayoutStyle.CLASSIC to "Classic"
        )
        override val dockToolActions: Map<DockToolAction, String> = mapOf(
            DockToolAction.HAND_MODE to "Switch Hand Mode",
            DockToolAction.LAYOUT_LOCK to "Unlock / Lock Layout",
            DockToolAction.SCREENSAVER to "Screensaver",
            DockToolAction.SSH_SYNC to "Sync .ssh",
            DockToolAction.SETTINGS to "Settings"
        )
        override val handModes: Map<DeckHandMode, String> = mapOf(
            DeckHandMode.SPLIT to "Split",
            DeckHandMode.LEFT_ONE_HANDED to "Left One-Handed",
            DeckHandMode.RIGHT_ONE_HANDED to "Right One-Handed"
        )
        override val inputScenarios: Map<dev.duoshell.app.settings.DeckInputScenario, String> = mapOf(
            dev.duoshell.app.settings.DeckInputScenario.SPLIT to "Split",
            dev.duoshell.app.settings.DeckInputScenario.LEFT_ONE_HANDED to "Left",
            dev.duoshell.app.settings.DeckInputScenario.RIGHT_ONE_HANDED to "Right",
            dev.duoshell.app.settings.DeckInputScenario.PORTRAIT to "Portrait",
            dev.duoshell.app.settings.DeckInputScenario.DUAL_SCREEN to "Dual Screen"
        )
        override val soundStyles: Map<KeySoundStyle, String> = mapOf(
            KeySoundStyle.MECHANICAL to "Mechanical",
            KeySoundStyle.ARCADE_COMBO to "Arcade Combo",
            KeySoundStyle.RETRO_8BIT to "8-Bit Retro",
            KeySoundStyle.SCIFI_SYNTH to "Sci-Fi Synth",
            KeySoundStyle.GRAND_PIANO to "Grand Piano",
            KeySoundStyle.GUZHENG to "Guzheng",
            KeySoundStyle.KALIMBA_MUSIC_BOX to "Kalimba Music Box",
            KeySoundStyle.MARIMBA_HANDPAN to "Marimba Handpan",
            KeySoundStyle.JAZZ_RHODES to "Jazz Rhodes",
            KeySoundStyle.HARP_NYLON to "Harp & Nylon",
            KeySoundStyle.BRONZE_CHIME_JADE to "Bronze Chime",
            KeySoundStyle.ACOUSTIC_DRUM_KIT to "Drum Kit",
            KeySoundStyle.BAND_ENSEMBLE to "4-Zone Band"
        )
        override val keyZones: Map<KeyInstrumentZone, String> = mapOf(
            KeyInstrumentZone.LETTER to "Letters / Pinyin",
            KeyInstrumentZone.NUMBER to "Numbers",
            KeyInstrumentZone.SYMBOL to "Symbols",
            KeyInstrumentZone.FUNCTION to "Function Keys"
        )
        override val bayModuleShort: Map<DeckBayModule, String> = mapOf(
            DeckBayModule.WHITEBOARD to "Board",
            DeckBayModule.TELEMETRY to "Stats",
            DeckBayModule.LIVE_BOARD to "Live",
            DeckBayModule.TRACKPAD to "Pad",
            DeckBayModule.QUICK_SHELF to "Shelf",
            DeckBayModule.THEATER to "Stage",
            DeckBayModule.NONE to "Off"
        )
        override val bayModuleSettings: Map<DeckBayModule, String> = mapOf(
            DeckBayModule.WHITEBOARD to "🎨 Whiteboard",
            DeckBayModule.TELEMETRY to "📊 Telemetry",
            DeckBayModule.LIVE_BOARD to "📡 Live Board",
            DeckBayModule.TRACKPAD to "⇅ Trackpad",
            DeckBayModule.QUICK_SHELF to "⚡ Quick Shelf",
            DeckBayModule.THEATER to "🎭 Theater",
            DeckBayModule.NONE to "✕ None"
        )
        override val theaterMatchups: Map<TheaterMatchup, String> = mapOf(
            TheaterMatchup.GUAN_YU_VS_QIN_QIONG to "⚔️ Guan Yu vs Qin Qiong",
            TheaterMatchup.WUKONG_VS_SUPERMAN to "⚡ Monkey King vs Star Hero",
            TheaterMatchup.CYBER_DUNGEON_ROGUE to "🗡️ Cyber Dungeon",
            TheaterMatchup.NEON_PACHINKO_REACTOR to "🫧 Pachinko Reactor",
            TheaterMatchup.ORBITAL_MISSILE_DEFENSE to "🚀 Orbital Defense",
            TheaterMatchup.CYBER_BONGO_CAT to "🐈 Cyber Hacker Cat",
            TheaterMatchup.GHIBLI_MEADOW_TRAIN to "🌿 Meadow Train",
            TheaterMatchup.CALCIFER_COZY_HEARTH to "🔥 Cozy Ember Hearth",
            TheaterMatchup.MAGICAL_STAR_CIRCLE to "🪄 Astral Star Circle",
            TheaterMatchup.LOFI_RAINY_STUDY to "🍵 Lo-Fi Rainy Study",
            TheaterMatchup.SKY_SAKURA_ISLAND to "🌸 Sky Sakura Island",
            TheaterMatchup.SKETCH_PHYSICS_SANDBOX to "🫧 Physics Sketch",
            TheaterMatchup.EINK_POETRY_SCROLL to "🛶 River Poetry",
            TheaterMatchup.EINK_ZEN_BAMBOO to "🎋 Zen Bamboo",
            TheaterMatchup.EINK_FLIP_HOURGLASS to "⏳ Flip Hourglass",
            TheaterMatchup.EINK_BONSAI_GROWTH to "🌱 Pixel Bonsai"
        )
        override val rotationModeChip: Map<TheaterRotationMode, String> = mapOf(
            TheaterRotationMode.OFF to "📌 Fixed",
            TheaterRotationMode.ALL to "🔁 All",
            TheaterRotationMode.COZY_ANIME to "🌸 Cozy",
            TheaterRotationMode.CYBER_ARCADE to "⚔️ Arcade",
            TheaterRotationMode.EINK_INK to "🖋️ E-Ink"
        )
        override val rotationModeSettings: Map<TheaterRotationMode, String> = mapOf(
            TheaterRotationMode.OFF to "📌 Fixed Scene",
            TheaterRotationMode.ALL to "🔁 Rotate All",
            TheaterRotationMode.COZY_ANIME to "🌸 Cozy & Anime",
            TheaterRotationMode.CYBER_ARCADE to "⚔️ Cyber & Arcade",
            TheaterRotationMode.EINK_INK to "🖋️ E-Ink Minimal"
        )
        override val theaterIntensities: Map<BattleIntensity, String> = mapOf(
            BattleIntensity.STANDOFF to "STANDOFF",
            BattleIntensity.SKIRMISH to "SKIRMISH",
            BattleIntensity.CLIMAX to "CLIMAX",
            BattleIntensity.FINISHER to "FINISHER"
        )
        override val oledBrightnessPresets: Map<OledScreensaverBrightnessPreset, String> = mapOf(
            OledScreensaverBrightnessPreset.NIGHT_DIM to "Night Dim 5%",
            OledScreensaverBrightnessPreset.STANDARD to "Standard 15% (Default)",
            OledScreensaverBrightnessPreset.BRIGHT_CLEAR to "Bright Clear 30%"
        )
        override val powerModeLabels: Map<BackgroundPowerMode, String> = mapOf(
            BackgroundPowerMode.BALANCED to "Balanced (Default)",
            BackgroundPowerMode.POWER_SAVER to "Power Saver",
            BackgroundPowerMode.LONG_KEEPALIVE to "Long Keep-Alive"
        )
        override val powerModeDescriptions: Map<BackgroundPowerMode, String> = mapOf(
            BackgroundPowerMode.BALANCED to
                "Suspends foreground keep-alive notification in background and relaxes SSH heartbeat to 60s " +
                "(no long WakeLock); auto-reconnects silently on foreground wake",
            BackgroundPowerMode.POWER_SAVER to
                "Releases WakeLock immediately and pauses background heartbeats to maximize battery; " +
                "auto-reconnects dropped SSH sessions on foreground wake",
            BackgroundPowerMode.LONG_KEEPALIVE to
                "Holds a bounded WakeLock and frequent heartbeats for long background tasks " +
                "(subject to Android 15 dataSync ~6h foreground service cap)"
        )
        override val t9Categories: Map<T9SymbolCategory, String> = mapOf(
            T9SymbolCategory.COMMON to "Common",
            T9SymbolCategory.CHINESE to "CN Punct",
            T9SymbolCategory.ENGLISH_CLI to "CLI",
            T9SymbolCategory.ENGLISH to "ABC",
            T9SymbolCategory.PAIR to "Pairs",
            T9SymbolCategory.MATH_UNIT to "Math",
            T9SymbolCategory.SEQUENCE to "Index",
            T9SymbolCategory.ARROW_SPECIAL to "Arrows",
            T9SymbolCategory.GREEK_PHONETIC to "Greek"
        )
        override val connectionStates: Map<ConnectionState, String> = mapOf(
            ConnectionState.CONNECTED to "CONNECTED",
            ConnectionState.CONNECTING to "CONNECTING",
            ConnectionState.SANDBOX to "SANDBOX",
            ConnectionState.ERROR to "ERROR",
            ConnectionState.DISCONNECTED to "DISCONNECTED"
        )
        override val connectionDropped: String = "DROPPED"
        override val connectionReconnecting: String = "RECONNECTING"
        override val screensaverStates: Map<ConnectionState, String> = mapOf(
            ConnectionState.SANDBOX to "Sandbox",
            ConnectionState.CONNECTING to "Connecting",
            ConnectionState.CONNECTED to "Connected",
            ConnectionState.DISCONNECTED to "Disconnected",
            ConnectionState.ERROR to "Error"
        )
        override val endpointErrors: Map<EndpointErrorKind, String> = mapOf(
            EndpointErrorKind.EMPTY to "Fallback host cannot be empty",
            EndpointErrorKind.WHITESPACE to "Address cannot contain whitespace",
            EndpointErrorKind.CONTAINS_USER to "Enter hostname or IP only without user@",
            EndpointErrorKind.INVALID_HOST_CHARS to "Invalid hostname or IP characters",
            EndpointErrorKind.IPV6_BRACKET_FORMAT to "Invalid IPv6 bracket format",
            EndpointErrorKind.IPV6_INVALID_INNER to "Brackets must enclose a valid IPv6 address",
            EndpointErrorKind.IPV6_PORT_FORMAT to "Only :port is allowed after IPv6 brackets",
            EndpointErrorKind.INVALID_PORT_RANGE to "Port must be between 1 and 65535",
            EndpointErrorKind.IPV6_BRACKET_POSITION to "Invalid IPv6 bracket placement",
            EndpointErrorKind.EMPTY_HOST to "Hostname or IP cannot be empty",
            EndpointErrorKind.MISSING_PORT_AFTER_COLON to "Missing port number after colon",
            EndpointErrorKind.GENERIC to "Invalid endpoint format"
        )
        override val sketchStatusMessages: Map<SketchStatusCode, String> = mapOf(
            SketchStatusCode.CLEARED_BACKGROUND to "Cleared background",
            SketchStatusCode.BACKGROUND_LOADED to "✓ Loaded background",
            SketchStatusCode.NO_ACTIVE_SESSION to "No active session to upload",
            SketchStatusCode.PATH_INSERTED to "✓ Inserted path",
            SketchStatusCode.CLIPBOARD_NO_IMAGE to "No image in clipboard",
            SketchStatusCode.IMAGE_DECODE_FAILED to "Failed to decode image",
            SketchStatusCode.UPLOAD_FAILED to "Upload failed",
            SketchStatusCode.FILE_UPLOADING to "⏳ Uploading file...",
            SketchStatusCode.FILE_READ_FAILED to "Unable to read selected file",
            SketchStatusCode.FILE_NO_PERMISSION to "Missing file read permission",
            SketchStatusCode.FILE_TOO_LARGE to "File too large (max 100 MiB)",
            SketchStatusCode.FILE_PICKER_UNAVAILABLE to "System file picker unavailable",
            SketchStatusCode.THEATER_SCENE_EMPTY to "Draw strokes before staging",
            SketchStatusCode.THEATER_SCENE_APPLIED to "Sent sketch to physics stage",
            SketchStatusCode.CLIPBOARD_PNG_COPIED to "✓ Copied PNG to clipboard"
        )
    }

    override val systemIme: SystemImeStrings = object : SystemImeStrings {
        override val toggleImeLabel: String = "Toggle System Keyboard"
        override val switchModeChip: String = "Mode"
        override val keyboardModeSectionTitle: String = "Keyboard Engine Mode"
        override val keyboardModeSectionDesc: String =
            "Switch between Integrated DuoIME (default: Rime, handwriting & voice), " +
                "Classic keyboard, or direct System IME"
        override val keyboardModeSplitInvariantNote: String =
            "11\" landscape Split thumb keyboard always stays on Classic (engine-lite); modal dialogs always use System IME."
        override val keyboardModeQuickSwitchPrefix: String = "Keyboard Mode"
        override val keyboardModeLabels: Map<KeyboardMode, String> = mapOf(
            KeyboardMode.INTEGRATED_DUOIME to "Integrated DuoIME (Default)",
            KeyboardMode.CLASSIC to "Classic",
            KeyboardMode.SYSTEM_IME to "System IME"
        )
        override val keyboardModeDescriptions: Map<KeyboardMode, String> = mapOf(
            KeyboardMode.INTEGRATED_DUOIME to
                "Full DuoIME surface with Rime + automatic Lite fallback, handwriting OCR, offline/online voice, and terminal shortcuts",
            KeyboardMode.CLASSIC to "DuoShell native terminal deck on engine-lite (100% classic layout & ergonomics)",
            KeyboardMode.SYSTEM_IME to
                "Direct Termux-style raw terminal stream for any Android system IME with Vim/CLI extra keys and gamepad passthrough"
        )
        override val integratedDuoImeRolloutTitle: String = "Default keyboard updated to Integrated DuoIME"
        override val integratedDuoImeRolloutMessage: String =
            "Rime, handwriting & voice are now built in. " +
                "Switch back to Classic anytime from Quick Menu or IME Settings."
        override val integratedDuoImeRolloutSwitchClassic: String = "Use Classic"
        override val integratedDuoImeRolloutDismiss: String = "Got it"
        override val duoImeSdkSectionTitle: String = "DuoIME Engine, Handwriting & Voice"
        override val duoImeSdkSectionDesc: String =
            "Theme, height, dual-screen role, and key sound/haptics stay managed by DuoShell; engine backend, Rime schemas, handwriting OCR, and voice models are configured below."
        override val quickInputsSectionTitle: String = "Shortcut Bar Quick Inputs"
        override val quickInputsSectionDesc: String =
            "Tap to insert text, long-press to send with Enter (up to 10 items). Shown in the DuoIME shortcut bar."
        override val quickInputsPlaceholder: String = "e.g. /usage"
        override val quickInputsAddAction: String = "Add"
        override val quickInputsResetDefaults: String = "Reset Defaults"
        override val quickInputsEmptyHint: String = "No quick inputs configured"
        override val quickInputsMoveUpDesc: String = "Move up"
        override val quickInputsMoveDownDesc: String = "Move down"
        override val quickInputsDeleteDesc: String = "Delete"
        override val openSourceNoticesTitle: String = "Third-Party Open-Source Notices"
        override val openSourceNoticesDesc: String =
            "Bundled and on-demand terminal networking, cryptography, font, UI, input, and speech components"
        override val openSourceNoticeEntries: List<Pair<String, String>> = listOf(
            "DuoIME SDK" to "BSD-3-Clause — Embedded keyboard UI, runtime, Rime/Lite/Handwriting/Voice modules",
            "librime" to "BSD-3-Clause — Rime Input Method Engine native library",
            "OpenCC" to "Apache-2.0 — Simplified/Traditional Chinese conversion tables & engine",
            "ONNX Runtime" to "MIT — On-device neural inference runtime for handwriting & offline ASR",
            "PaddleOCR PP-OCRv5" to "Apache-2.0 — Optional downloadable offline handwriting OCR model",
            "FunASR SenseVoice / Paraformer" to "Apache-2.0 / FunASR Model License — Optional downloadable offline ASR models",
            "JSch (mwiede fork)" to "BSD-3-Clause — SSH2 & SFTP client protocol stack",
            "BouncyCastle" to "MIT — Ed25519, ECDSA, and RSA cryptographic primitives",
            "Maple Mono NF CN" to "SIL OFL 1.1 — Bundled monospace terminal & CJK Nerd Font",
            "AndroidX, Jetpack Compose & Kotlin" to "Apache-2.0 — Android UI toolkit, coroutines, and serialization runtime"
        )
    }
}
