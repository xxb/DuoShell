// MIT License
// Copyright (c) 2026 DuoShell Contributors

import DuoShellShared
import SwiftUI

/// Native SwiftUI Settings sheet backed directly by `:shared`'s single-source
/// `AppSettingsRepository`, keeping Terminal Palette, DuoIME theme preset, Font Size
/// (pinch-to-zoom synced), Haptics/Audio feedback, and Custom DuoIME Quick Inputs live
/// across all open iPadOS/iOS windows.
struct IosSettingsSheet: View {
    let settingsRepo: AppSettingsRepository
    let settingsStore: SettingsKeyValueStore
    let onDismiss: () -> Void

    @State private var selectedVisualTheme: DeckVisualTheme = .neonLiquidGlass
    @State private var selectedLanguage: AppLanguage = .followSystem
    @State private var selectedScheme: TerminalColorScheme = .followVisualTheme
    @State private var fontSizeSp: Double = 14.0
    @State private var hapticEnabled: Bool = true
    @State private var soundEnabled: Bool = false
    @State private var autoHideWithHardwareKeyboard: Bool = true
    @State private var quickInputs: [String] = []
    @State private var newQuickInputText: String = ""
    @State private var subscription: (any IosBridgeSubscription)?
    @State private var hwKbSubscription: (any IosBridgeSubscription)?

    private var visualThemeOptions: [IosVisualThemeOption] {
        IosSettingsBridgeKt.allIosVisualThemesForLanguage(
            appLanguage: selectedLanguage,
            systemLanguageTag: Locale.preferredLanguages.first ?? "en"
        )
    }
    private let languageOptions: [AppLanguage] = IosSettingsBridgeKt.allIosAppLanguages()
    private let paletteOptions: [IosTerminalPaletteOption] = IosSettingsBridgeKt.allIosTerminalPalettes()
    private let bounds: IosSettingsBounds = IosSettingsBridgeKt.iosSettingsBounds()
    private var minFontSp: Double { Double(bounds.minFontSizeSp) }
    private var maxFontSp: Double { Double(bounds.maxFontSizeSp) }

    var body: some View {
        NavigationStack {
            Form {
                Section("Terminal Font Size") {
                    HStack {
                        Text("Font Size")
                        Spacer()
                        Text("\(Int(fontSizeSp.rounded())) pt")
                            .font(.body.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                    Slider(
                        value: Binding(
                            get: { fontSizeSp },
                            set: { next in
                                let rounded = next.rounded()
                                fontSizeSp = rounded
                                IosSettingsBridgeKt.setIosTerminalFontSizeSp(
                                    repo: settingsRepo,
                                    fontSizeSp: Float(rounded)
                                )
                            }
                        ),
                        in: minFontSp...maxFontSp,
                        step: 1.0
                    )
                    Stepper("Adjust Size", value: Binding(
                        get: { fontSizeSp },
                        set: { next in
                            fontSizeSp = next
                            IosSettingsBridgeKt.setIosTerminalFontSizeSp(
                                repo: settingsRepo,
                                fontSizeSp: Float(next)
                            )
                        }
                    ), in: minFontSp...maxFontSp, step: 1.0)
                    Text("Pinch-to-zoom on the terminal viewport stays synchronized with this setting.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Section("Hardware Keyboard") {
                    Toggle("Auto-hide on-screen deck when hardware keyboard attached", isOn: Binding(
                        get: { autoHideWithHardwareKeyboard },
                        set: { next in
                            autoHideWithHardwareKeyboard = next
                            IosSettingsBridgeKt.setIosAutoHideHardwareKeyboard(store: settingsStore, enabled: next)
                        }
                    ))
                    Text("You can still summon DuoIME anytime with the ⌨ chip for Chinese Pinyin or quick keys.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Section("Visual Theme") {
                    ForEach(visualThemeOptions, id: \.theme) { option in
                        Button {
                            selectedVisualTheme = option.theme
                            IosSettingsBridgeKt.setIosVisualTheme(repo: settingsRepo, theme: option.theme)
                        } label: {
                            HStack(spacing: 12) {
                                visualThemeSwatch(option)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(option.displayName)
                                        .foregroundStyle(.primary)
                                    Text(option.isLight ? "Light" : "Dark")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                if selectedVisualTheme == option.theme {
                                    Image(systemName: "checkmark")
                                        .foregroundStyle(Color.accentColor)
                                        .fontWeight(.semibold)
                                }
                            }
                        }
                    }
                }

                Section("App Language") {
                    Picker("Language", selection: Binding(
                        get: { selectedLanguage },
                        set: { next in
                            selectedLanguage = next
                            IosSettingsBridgeKt.setIosAppLanguage(repo: settingsRepo, language: next)
                        }
                    )) {
                        ForEach(languageOptions, id: \.self) { lang in
                            Text(languageDisplayName(lang)).tag(lang)
                        }
                    }
                }

                Section("Terminal & DuoIME Theme Palette") {
                    Button {
                        selectedScheme = .followVisualTheme
                        IosSettingsBridgeKt.setIosTerminalColorScheme(repo: settingsRepo, scheme: .followVisualTheme)
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "paintpalette")
                                .frame(width: 34, height: 24)
                                .foregroundStyle(.secondary)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Follow Visual Theme")
                                    .foregroundStyle(.primary)
                                Text("Matches the active deck visual theme automatically")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            if selectedScheme == .followVisualTheme {
                                Image(systemName: "checkmark")
                                    .foregroundStyle(Color.accentColor)
                                    .fontWeight(.semibold)
                            }
                        }
                    }
                    ForEach(paletteOptions, id: \.scheme) { option in
                        Button {
                            selectedScheme = option.scheme
                            IosSettingsBridgeKt.setIosTerminalColorScheme(repo: settingsRepo, scheme: option.scheme)
                        } label: {
                            HStack(spacing: 12) {
                                paletteSwatch(option)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(option.displayName)
                                        .foregroundStyle(.primary)
                                    Text(option.isMonochrome ? "E-Ink Monochrome" : (option.isLight ? "Light" : "Dark"))
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                if selectedScheme == option.scheme {
                                    Image(systemName: "checkmark")
                                        .foregroundStyle(Color.accentColor)
                                        .fontWeight(.semibold)
                                }
                            }
                        }
                    }
                }

                Section("Tactile & Audio Feedback") {
                    Toggle("Haptic Feedback", isOn: Binding(
                        get: { hapticEnabled },
                        set: { next in
                            hapticEnabled = next
                            IosSettingsBridgeKt.setIosHapticEnabled(repo: settingsRepo, enabled: next)
                        }
                    ))
                    Toggle("Key-Click Audio", isOn: Binding(
                        get: { soundEnabled },
                        set: { next in
                            soundEnabled = next
                            IosSettingsBridgeKt.setIosSoundEnabled(repo: settingsRepo, enabled: next)
                        }
                    ))
                }

                Section("DuoIME Quick-Input Chips") {
                    HStack {
                        TextField("Add chip (e.g. git status)", text: $newQuickInputText)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        Button("Add") {
                            addQuickInput()
                        }
                        .disabled(newQuickInputText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }

                    ForEach(Array(quickInputs.enumerated()), id: \.offset) { _, chip in
                        Text(chip)
                            .font(.footnote.monospaced())
                    }
                    .onDelete(perform: deleteQuickInputs)

                    Button("Reset Default Quick Inputs") {
                        IosSettingsBridgeKt.setIosImeQuickInputs(repo: settingsRepo, inputs: bounds.defaultQuickInputs)
                        applySettings(IosSettingsBridgeKt.currentAppSettings(repo: settingsRepo))
                    }
                    .foregroundStyle(.secondary)
                }

                Section("DuoIME Engine") {
                    let hwStatus = IosUserLearningStorageKt.iosHandwritingEngineStatusName()
                    LabeledContent(
                        "Handwriting",
                        value: hwStatus == "READY" ? "Apple Vision (Offline)" : hwStatus
                    )
                    LabeledContent(
                        "Word Learning",
                        value: IosUserLearningStorageKt.iosLearningStorageStatusLabel()
                    )
                }
            }
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done", action: onDismiss)
                }
            }
            .onAppear {
                applySettings(IosSettingsBridgeKt.currentAppSettings(repo: settingsRepo))
                autoHideWithHardwareKeyboard = IosSettingsBridgeKt.getIosAutoHideHardwareKeyboard(store: settingsStore)
                subscription?.cancel()
                subscription = IosSettingsBridgeKt.observeSettings(repo: settingsRepo) { updated in
                    applySettings(updated)
                }
                hwKbSubscription?.cancel()
                hwKbSubscription = IosSettingsBridgeKt.observeIosAutoHideHardwareKeyboard {
                    autoHideWithHardwareKeyboard = IosSettingsBridgeKt.getIosAutoHideHardwareKeyboard(store: settingsStore)
                }
            }
            .onDisappear {
                subscription?.cancel()
                subscription = nil
                hwKbSubscription?.cancel()
                hwKbSubscription = nil
            }
        }
    }

    private func visualThemeSwatch(_ option: IosVisualThemeOption) -> some View {
        let bg = colorFromArgb(option.previewBgArgb)
        let accent = colorFromArgb(option.previewAccentArgb)
        return ZStack {
            RoundedRectangle(cornerRadius: 6)
                .fill(bg)
                .overlay(
                    RoundedRectangle(cornerRadius: 6)
                        .stroke(accent.opacity(0.75), lineWidth: 1.5)
                )
            Circle()
                .fill(accent)
                .frame(width: 8, height: 8)
        }
        .frame(width: 34, height: 24)
    }

    private func languageDisplayName(_ lang: AppLanguage) -> String {
        switch lang {
        case .followSystem: return "Follow System"
        case .zhCn: return "简体中文"
        case .zhTw: return "繁體中文"
        case .en: return "English"
        default: return lang.name
        }
    }

    private func paletteSwatch(_ option: IosTerminalPaletteOption) -> some View {
        let bg = colorFromArgb(option.backgroundArgb)
        let fg = colorFromArgb(option.foregroundArgb)
        return ZStack {
            RoundedRectangle(cornerRadius: 6)
                .fill(bg)
                .overlay(
                    RoundedRectangle(cornerRadius: 6)
                        .stroke(Color.secondary.opacity(0.4), lineWidth: 1)
                )
            Text(">_")
                .font(.caption2.monospaced().bold())
                .foregroundStyle(fg)
        }
        .frame(width: 34, height: 24)
    }

    private func colorFromArgb(_ argb: Int64) -> Color {
        let r = Double((argb >> 16) & 0xFF) / 255.0
        let g = Double((argb >> 8) & 0xFF) / 255.0
        let b = Double(argb & 0xFF) / 255.0
        return Color(red: r, green: g, blue: b)
    }

    private func applySettings(_ settings: AppSettings) {
        selectedVisualTheme = settings.visualTheme
        selectedLanguage = settings.appLanguage
        selectedScheme = settings.terminalColorScheme
        fontSizeSp = Double(settings.terminalFontSizeSp)
        hapticEnabled = settings.hapticEnabled
        soundEnabled = settings.soundEnabled
        quickInputs = settings.imeQuickInputs
    }

    private func addQuickInput() {
        let trimmed = newQuickInputText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        var updated = quickInputs
        if !updated.contains(trimmed) {
            updated.append(trimmed)
        }
        newQuickInputText = ""
        IosSettingsBridgeKt.setIosImeQuickInputs(repo: settingsRepo, inputs: updated)
    }

    private func deleteQuickInputs(at offsets: IndexSet) {
        var updated = quickInputs
        updated.remove(atOffsets: offsets)
        IosSettingsBridgeKt.setIosImeQuickInputs(repo: settingsRepo, inputs: updated)
    }
}
