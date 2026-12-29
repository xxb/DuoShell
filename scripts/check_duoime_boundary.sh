#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Enforces the DuoIME single-source architectural boundary in DuoShell:
#   1. No re-introduced local IME modules (:ime-core, :duoime-*, :engine-*, :keyboard-ui).
#   2. No package shadowing under `package dev.duoime.*`.
#   3. No committed `local.properties` or `useLocalDuoIme=true` redirect in `gradle.properties`.
#   4. Single unified `duoime` SemVer entry in `gradle/libs.versions.toml` with no pinned duplicates.
#   5. No vendored DuoIME or Rime `.jar`/`.aar`/`.so` artifacts tracked in Git.
#   6. Single-entry controller wiring via `DuoImeRuntime.createKeyboardController(...)`
#      (no direct `KeyboardController(...)` or `KeyboardControllerConfig(...)` in app sources).

set -euo pipefail

REPO_ROOT="${REPO_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"
cd "$REPO_ROOT"

FAILED=0

report_failure() {
    echo "ERROR [duoime-boundary]: $1" >&2
    FAILED=1
}

# 1. No local IME modules
TRACKED_IME_CORE="$(git ls-files -- ime-core)"
if [[ -n "$TRACKED_IME_CORE" ]]; then
    report_failure "Found tracked files under removed ime-core/ module:"
    printf '%s\n' "$TRACKED_IME_CORE" >&2
fi

if [[ -f "settings.gradle.kts" ]]; then
    INCLUDED_LOCAL_IME="$(grep -En '^[[:space:]]*include[[:space:]]*\(.*:(ime-core|duoime-|engine-|keyboard-ui)' settings.gradle.kts || true)"
    if [[ -n "$INCLUDED_LOCAL_IME" ]]; then
        report_failure "settings.gradle.kts must not include local IME modules (use DuoIME artifacts via libs.versions.toml):"
        printf '%s\n' "$INCLUDED_LOCAL_IME" >&2
    fi
fi

# 2. No dev.duoime package shadowing in DuoShell sources
SHADOW_PACKAGES="$(git grep --untracked -n -E '^[[:space:]]*package[[:space:]]+dev\.duoime(\.|[[:space:]]|;|$)' -- '*.kt' '*.java' || true)"
if [[ -n "$SHADOW_PACKAGES" ]]; then
    report_failure "DuoShell sources must not declare files under package dev.duoime.* (implement upstream in DuoIME):"
    printf '%s\n' "$SHADOW_PACKAGES" >&2
fi

# 3. No committed local-dev DuoIME redirect
if git ls-files --error-unmatch local.properties >/dev/null 2>&1; then
    report_failure "local.properties must never be committed or tracked in Git."
fi

if [[ -f "gradle.properties" ]]; then
    if grep -iEq '^[[:space:]]*useLocalDuoIme[[:space:]]*=[[:space:]]*true([[:space:]]|$)' gradle.properties; then
        report_failure "gradle.properties must not commit useLocalDuoIme=true (pass -PuseLocalDuoIme=true or use untracked local.properties)."
    fi
fi

# 4. Single unified duoime version in version catalog & no literal coordinates in Gradle scripts
CATALOG="gradle/libs.versions.toml"
if [[ ! -f "$CATALOG" ]]; then
    report_failure "Missing version catalog: $CATALOG"
else
    DUOIME_VER_COUNT="$(grep -Ec '^[[:space:]]*duoime[[:space:]]*=[[:space:]]*"[0-9]+\.[0-9]+\.[0-9]+"[[:space:]]*$' "$CATALOG" || true)"
    if [[ "$DUOIME_VER_COUNT" -ne 1 ]]; then
        report_failure "$CATALOG must define exactly one unified \`duoime = \"X.Y.Z\"\` entry (found $DUOIME_VER_COUNT)."
    fi

    BAD_DUOIME_ENTRIES="$(
        awk '
            /group[[:space:]]*=[[:space:]]*"dev\.duoime"/ {
                if ($0 !~ /version\.ref[[:space:]]*=[[:space:]]*"duoime"/ || $0 ~ /(^|[[:space:],{])version[[:space:]]*=/) {
                    printf "%d:%s\n", NR, $0
                }
            }
        ' "$CATALOG"
    )"
    if [[ -n "$BAD_DUOIME_ENTRIES" ]]; then
        report_failure "Every dev.duoime:* entry in $CATALOG must use version.ref = \"duoime\" (no split versions):"
        printf '%s\n' "$BAD_DUOIME_ENTRIES" >&2
    fi
fi

LITERAL_COORDS="$(git grep --untracked -n -E 'dev\.duoime:[a-z0-9-]+:[0-9]' -- '*build.gradle*' || true)"
if [[ -n "$LITERAL_COORDS" ]]; then
    report_failure "Build scripts must reference libs.duoime.* rather than hardcoding dev.duoime:*:<version>:"
    printf '%s\n' "$LITERAL_COORDS" >&2
fi

# 5. No vendored DuoIME/Rime binary artifacts tracked in Git
VENDORED_BINS="$(git ls-files | grep -iE '(duoime|rime).*\.(jar|aar|so)$' || true)"
if [[ -n "$VENDORED_BINS" ]]; then
    report_failure "Do not vendor DuoIME/Rime binary artifacts (.jar/.aar/.so) in Git:"
    printf '%s\n' "$VENDORED_BINS" >&2
fi

# 6. Single-entry DuoIME runtime controller wiring in production and androidTest sources
DIRECT_CONTROLLER_CALLS="$(
    git grep --untracked -n -E '(^|[^[:alnum:]_])KeyboardController(Config)?[[:space:]]*\(' -- \
        ':(glob)**/src/main/**/*.kt' \
        ':(glob)**/src/main/**/*.java' \
        ':(glob)**/src/commonMain/**/*.kt' \
        ':(glob)**/src/androidMain/**/*.kt' \
        ':(glob)**/src/iosMain/**/*.kt' \
        ':(exclude)shared/src/iosMain/kotlin/dev/duoshell/app/ime/duo/IosDuoImeRuntime.kt' \
        ':(glob)**/src/androidTest/**/*.kt' \
        ':(glob)**/src/androidTest/**/*.java' \
        2>/dev/null \
        | grep -Ev '^[^:]+:[0-9]+:[[:space:]]*(//|\*([[:space:]]|$))' \
        || true
)"
if [[ -n "$DIRECT_CONTROLLER_CALLS" ]]; then
    report_failure "DuoShell sources must construct KeyboardController exclusively via DuoImeRuntime.createKeyboardController(...) (do not instantiate KeyboardController(...) or KeyboardControllerConfig(...) directly):"
    printf '%s\n' "$DIRECT_CONTROLLER_CALLS" >&2
fi

if [[ "$FAILED" -ne 0 ]]; then
    exit 1
fi

echo "==> DuoIME single-source boundary checks passed."
