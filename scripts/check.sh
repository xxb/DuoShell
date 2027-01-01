#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Adaptive pre-push and CI static/unit verification script.
# Usage:
#   bash scripts/check.sh            # --local mode (default)
#   bash scripts/check.sh --local    # shellcheck + adaptive ktlint/detekt/unit tests/Android Lint
#   bash scripts/check.sh --ci-fast  # shellcheck + ktlintCheck + detekt (fail-fast gate)

set -euo pipefail

MODE="${1:---local}"
if [[ "$MODE" != "--local" && "$MODE" != "--ci-fast" ]]; then
    echo "Usage: $0 [--local|--ci-fast]" >&2
    exit 2
fi

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

if command -v shellcheck >/dev/null 2>&1; then
    echo "==> Running shellcheck..."
    shellcheck .github/scripts/*.sh scripts/*.sh scripts/ds-get
else
    echo "==> Notice: shellcheck not found; skipping shell script lint."
fi

echo "==> Running DuoIME single-source boundary checks..."
bash "$REPO_ROOT/scripts/check_duoime_boundary.sh"

echo "==> Running Unified UI single-source boundary checks..."
bash "$REPO_ROOT/scripts/check_ui_boundary.sh"

if command -v python3 >/dev/null 2>&1 && [[ -f "$REPO_ROOT/scripts/test_generate_altstore_source.py" ]]; then
    echo "==> Running AltStore/SideStore source generator unit tests..."
    python3 -m unittest scripts/test_generate_altstore_source.py
fi

SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK_DIR" && -f "$REPO_ROOT/local.properties" ]]; then
    SDK_DIR=$(sed -nE 's/^[[:space:]]*sdk\.dir[[:space:]]*=[[:space:]]*(.+)$/\1/p' "$REPO_ROOT/local.properties" | head -n 1 | tr -d '\r')
fi
if [[ -n "$SDK_DIR" && -z "${ANDROID_HOME:-}" ]]; then
    export ANDROID_HOME="$SDK_DIR"
fi

GRADLE_ARGS=(-PappVersionName=0.0.0-ci -PappVersionCode=1)
if [[ -n "$SDK_DIR" && "$SDK_DIR" == /nix/store/* && -x "$SDK_DIR/build-tools/34.0.0/aapt2" ]]; then
    GRADLE_ARGS+=("-Pandroid.aapt2FromMavenOverride=$SDK_DIR/build-tools/34.0.0/aapt2")
fi

HAS_JAVA=0
if command -v java >/dev/null 2>&1; then
    HAS_JAVA=1
fi

HAS_ANDROID_SDK=0
if [[ -n "$SDK_DIR" && -d "$SDK_DIR" ]]; then
    HAS_ANDROID_SDK=1
fi

if [[ "$MODE" == "--ci-fast" ]]; then
    echo "==> Running fast static checks (ktlintCheck detekt)..."
    ./gradlew ktlintCheck detekt "${GRADLE_ARGS[@]}"
    exit 0
fi

if (( HAS_JAVA == 1 && HAS_ANDROID_SDK == 1 )); then
    echo "==> Running local verification (ktlintCheck detekt testDebugUnitTest)..."
    ./gradlew ktlintCheck detekt testDebugUnitTest "${GRADLE_ARGS[@]}"
    echo "==> Running Android Lint (:app:lintDebug)..."
    ./gradlew :app:lintDebug --max-workers=1 "${GRADLE_ARGS[@]}"
elif (( HAS_JAVA == 1 )); then
    echo "==> Notice: Android SDK not found locally; running SDK-independent static checks (ktlintCheck detekt)..."
    ./gradlew ktlintCheck detekt "${GRADLE_ARGS[@]}"
else
    echo "==> Notice: Neither JDK nor Android SDK is installed in this environment; skipping Gradle checks."
fi
