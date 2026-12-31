#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Enforces the unified single-source Compose Multiplatform UI architectural boundary:
#   1. Zero duplicate `*.kt` relative paths between `app/src/main/java` and `shared/src/commonMain/kotlin`.
#   2. Zero JVM/Android API leaks in `shared/src/{commonMain,iosMain,commonTest,iosTest}` and explicit
#      `import kotlin.concurrent.Volatile` wherever `@Volatile` is used.
#   3. Zero SwiftUI sheet/modal/screen regressions in `iosApp/DuoShellIOS/`.
#   4. Single-source theme, i18n, dock, and settings ownership (only `DuoImeSettingsSection.kt` in `:app`).
#   5. Allowlist and 200-line thin-wrapper cap under `app/src/main/java/dev/duoshell/app/ui/components/`.

set -euo pipefail

REPO_ROOT="${REPO_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"
cd "$REPO_ROOT"

FAILED=0

report_failure() {
    echo "ERROR [ui-boundary]: $1" >&2
    FAILED=1
}

# 1. Zero duplicate *.kt relative paths between app/src/main/java and shared/src/commonMain/kotlin
if [[ -d "app/src/main/java" && -d "shared/src/commonMain/kotlin" ]]; then
    DUPLICATE_PATHS="$(
        comm -12 \
            <(cd app/src/main/java && find . -name '*.kt' | sort) \
            <(cd shared/src/commonMain/kotlin && find . -name '*.kt' | sort)
    )"
    if [[ -n "$DUPLICATE_PATHS" ]]; then
        report_failure "Duplicate Kotlin source paths exist in both app/src/main/java and shared/src/commonMain/kotlin:"
        printf '%s\n' "$DUPLICATE_PATHS" >&2
    fi
fi

# 2. Zero JVM/Android API leaks in shared KMP/iOS/test source sets
SHARED_DIRS=(
    "shared/src/commonMain"
    "shared/src/iosMain"
    "shared/src/commonTest"
    "shared/src/iosTest"
)
EXISTING_SHARED_DIRS=()
for d in "${SHARED_DIRS[@]}"; do
    [[ -d "$d" ]] && EXISTING_SHARED_DIRS+=("$d")
done

if (( ${#EXISTING_SHARED_DIRS[@]} > 0 )); then
    JVM_LEAK_REGEX='(^|[[:space:]])(import[[:space:]]+(java|javax|android)\.|@Jvm|@Synchronized|Charsets\.|\.toByteArray\(|decorFitsSystemWindows|Locale\.US|String\.format\(|Character\.(isValidCodePoint|toChars))'
    JVM_LEAKS="$(
        git grep --untracked -n -E "$JVM_LEAK_REGEX" -- "${EXISTING_SHARED_DIRS[@]}" 2>/dev/null \
            | grep -Ev '^[^:]+:[0-9]+:[[:space:]]*(//|\*([[:space:]]|$))' \
            || true
    )"
    if [[ -n "$JVM_LEAKS" ]]; then
        report_failure "Found JVM/Android-only symbols inside shared KMP/iOS source sets:"
        printf '%s\n' "$JVM_LEAKS" >&2
    fi

    MISSING_VOLATILE_IMPORTS=()
    while IFS= read -r file_path; do
        [[ -z "$file_path" ]] && continue
        if ! grep -Eq '^import[[:space:]]+kotlin\.concurrent\.Volatile$' "$file_path"; then
            MISSING_VOLATILE_IMPORTS+=("$file_path")
        fi
    done < <(git grep --untracked -l '@Volatile' -- "${EXISTING_SHARED_DIRS[@]}" 2>/dev/null || true)

    if (( ${#MISSING_VOLATILE_IMPORTS[@]} > 0 )); then
        report_failure "Shared files using @Volatile must explicitly import kotlin.concurrent.Volatile:"
        printf '%s\n' "${MISSING_VOLATILE_IMPORTS[@]}" >&2
    fi
fi

# 3. Zero SwiftUI sheet/modal/screen regressions in iosApp/DuoShellIOS/
if [[ -d "iosApp/DuoShellIOS" ]]; then
    SWIFTUI_REGRESSIONS="$(
        git grep --untracked -n -E 'NavigationStack|NavigationView|\.sheet\(|\.fullScreenCover\(|TabView|Form[[:space:]]*\{|List[[:space:]]*\{' -- ':(glob)iosApp/DuoShellIOS/**/*.swift' 2>/dev/null \
            | grep -Ev '^[^:]+:[0-9]+:[[:space:]]*(//|\*([[:space:]]|$))' \
            || true
    )"
    if [[ -n "$SWIFTUI_REGRESSIONS" ]]; then
        report_failure "iosApp/DuoShellIOS/ must remain a thin Compose host without SwiftUI sheets/screens:"
        printf '%s\n' "$SWIFTUI_REGRESSIONS" >&2
    fi
fi

# 4. Single-source theme, i18n, dock, and settings ownership
FORBIDDEN_APP_UI_FILES="$(
    git ls-files --cached --others --exclude-standard -- \
        'app/src/main/java/dev/duoshell/app/ui/theme/*.kt' \
        'app/src/main/java/dev/duoshell/app/ui/i18n/*.kt' \
        'app/src/main/java/dev/duoshell/app/ui/dock/*.kt'
)"
if [[ -n "$FORBIDDEN_APP_UI_FILES" ]]; then
    report_failure "Theme, i18n, and dock files belong exclusively in shared/src/commonMain:"
    printf '%s\n' "$FORBIDDEN_APP_UI_FILES" >&2
fi

DISALLOWED_SETTINGS_FILES="$(
    git ls-files --cached --others --exclude-standard -- 'app/src/main/java/dev/duoshell/app/ui/settings/*.kt' \
        | grep -Ev '^app/src/main/java/dev/duoshell/app/ui/settings/DuoImeSettingsSection\.kt$' \
        || true
)"
if [[ -n "$DISALLOWED_SETTINGS_FILES" ]]; then
    report_failure "Only DuoImeSettingsSection.kt is allowed under app/src/main/java/dev/duoshell/app/ui/settings/:"
    printf '%s\n' "$DISALLOWED_SETTINGS_FILES" >&2
fi

# 5. Android ui/components allowlist and thin-wrapper line cap
THIN_WRAPPERS=(
    "CyberTheaterPanel.kt"
    "DeckModuleBay.kt"
    "EinkBookReaderOverlay.kt"
    "HerdrBoardPanel.kt"
    "HostTelemetryPanel.kt"
    "OledScreensaverOverlay.kt"
)
PLATFORM_ONLY_COMPONENTS=(
    "BookReaderLoader.kt"
    "BookReaderSpanComponents.kt"
    "RemoteFileDownloadDialog.kt"
    "SshVaultDialogs.kt"
    "SystemImeCommandBar.kt"
)
MAX_THIN_WRAPPER_LINES=200

is_in_list() {
    local needle="$1"
    shift
    local item
    for item in "$@"; do
        [[ "$item" == "$needle" ]] && return 0
    done
    return 1
}

while IFS= read -r rel_file; do
    [[ -z "$rel_file" ]] && continue
    [[ ! -f "$rel_file" ]] && continue
    base="$(basename "$rel_file")"
    if is_in_list "$base" "${THIN_WRAPPERS[@]}"; then
        line_count="$(wc -l < "$rel_file" | tr -d '[:space:]')"
        if (( line_count > MAX_THIN_WRAPPER_LINES )); then
            report_failure "Thin Android wrapper $rel_file has $line_count lines (max $MAX_THIN_WRAPPER_LINES)."
        fi
    elif ! is_in_list "$base" "${PLATFORM_ONLY_COMPONENTS[@]}"; then
        report_failure "Unexpected file under app/src/main/java/dev/duoshell/app/ui/components/: $rel_file (add shared UI to shared/src/commonMain/kotlin/dev/duoshell/app/ui/components/)."
    fi
done < <(git ls-files --cached --others --exclude-standard -- 'app/src/main/java/dev/duoshell/app/ui/components/*.kt')

if [[ "$FAILED" -ne 0 ]]; then
    exit 1
fi

echo "==> Unified UI single-source boundary checks passed."
