#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Enforces lockstep version parity between DuoShell's pinned DuoIME SDK version
# (`gradle/libs.versions.toml`) and standalone DuoIME (`dev.duoime.app`) installed on a
# target Android device (pass --device <serial>, set ADB_SERIAL, or attach a single device).
#
# Usage:
#   bash scripts/sync_device_duoime.sh [--check|--install] [--device <serial>]
#                                      [--variant auto|offline|online] [--dry-run]
#                                      [--catalog <path>]
#
# Safety invariants:
#   - Never stores downloaded APKs inside the Git repository or worktrees (defaults to
#     /tmp/duoime-release).
#   - Never runs `adb uninstall` (always upgrades in place with `adb install -r`).
#   - Verifies SHA-256 against the upstream release's `SHA256SUMS.txt` before installing.
#   - Wraps every external `adb` and `gh` invocation with `timeout -k 5`.

set -euo pipefail

MODE="check"
DEVICE="${ADB_SERIAL:-}"
DEVICE_FLAG_SET=0
VARIANT="auto"
DRY_RUN=0
CATALOG_PATH=""
UPSTREAM_REPO="${DUOIME_GITHUB_REPO:-xxb/DuoIME}"
DOWNLOAD_DIR="${DUOIME_RELEASE_DOWNLOAD_DIR:-/tmp/duoime-release}"
ADB_BIN="${ADB_BIN:-adb}"
GH_BIN="${GH_BIN:-gh}"

usage() {
    cat >&2 <<'EOF'
Usage: sync_device_duoime.sh [--check|--install] [--device <serial>] [--variant auto|offline|online] [--dry-run] [--catalog <path>]
EOF
    exit 2
}

while (( $# > 0 )); do
    case "$1" in
        --check)
            MODE="check"
            ;;
        --install)
            MODE="install"
            ;;
        --device)
            shift
            if (( $# == 0 )); then usage; fi
            DEVICE="$1"
            DEVICE_FLAG_SET=1
            ;;
        --device=*)
            DEVICE="${1#*=}"
            DEVICE_FLAG_SET=1
            ;;
        --variant)
            shift
            if (( $# == 0 )); then usage; fi
            VARIANT="$1"
            ;;
        --variant=*)
            VARIANT="${1#*=}"
            ;;
        --dry-run)
            DRY_RUN=1
            ;;
        --catalog)
            shift
            if (( $# == 0 )); then usage; fi
            CATALOG_PATH="$1"
            ;;
        --catalog=*)
            CATALOG_PATH="${1#*=}"
            ;;
        -h|--help)
            usage
            ;;
        *)
            usage
            ;;
    esac
    shift
done

if [[ "$VARIANT" != "auto" && "$VARIANT" != "offline" && "$VARIANT" != "online" ]]; then
    echo "ERROR: Invalid --variant '$VARIANT' (expected auto, offline, or online)." >&2
    exit 2
fi

if [[ -z "$DEVICE" ]]; then
    if (( DEVICE_FLAG_SET == 1 )); then
        echo "ERROR: --device serial must not be empty." >&2
        exit 2
    fi
    CONNECTED_DEVICES="$(timeout -k 5 5 "$ADB_BIN" devices 2>/dev/null | awk 'NR > 1 && $2 == "device" { print $1 }' || true)"
    CONNECTED_COUNT="$(printf '%s\n' "$CONNECTED_DEVICES" | sed '/^$/d' | wc -l | tr -d '[:space:]')"
    if [[ "$CONNECTED_COUNT" -eq 1 ]]; then
        DEVICE="$(printf '%s\n' "$CONNECTED_DEVICES" | sed '/^$/d' | head -n 1)"
    else
        echo "ERROR: No unique ADB device detected (found ${CONNECTED_COUNT}). Pass --device <adb-serial> or set ADB_SERIAL." >&2
        exit 2
    fi
fi

canonicalize_path() {
    local target="$1"
    if command -v realpath >/dev/null 2>&1 && realpath -m / >/dev/null 2>&1; then
        realpath -m -- "$target"
        return 0
    fi
    local abs_path="$target"
    if [[ "$abs_path" != /* ]]; then
        abs_path="${PWD}/${abs_path}"
    fi
    local probe="$abs_path"
    local suffix=""
    while [[ ! -d "$probe" ]]; do
        local base
        base="$(basename -- "$probe")"
        if [[ -z "$suffix" ]]; then
            suffix="$base"
        else
            suffix="${base}/${suffix}"
        fi
        local parent
        parent="$(dirname -- "$probe")"
        if [[ "$parent" == "$probe" ]]; then
            break
        fi
        probe="$parent"
    done
    local resolved_base
    resolved_base="$(cd -P -- "$probe" && pwd -P)"
    if [[ -n "$suffix" ]]; then
        if [[ "$resolved_base" == "/" ]]; then
            printf '/%s\n' "$suffix"
        else
            printf '%s/%s\n' "$resolved_base" "$suffix"
        fi
    else
        printf '%s\n' "$resolved_base"
    fi
}

REPO_ROOT="${REPO_ROOT:-$(cd -P -- "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)}"
CANONICAL_REPO_ROOT="$(canonicalize_path "$REPO_ROOT")"
if [[ -z "$CATALOG_PATH" ]]; then
    CATALOG_PATH="${REPO_ROOT}/gradle/libs.versions.toml"
fi

if [[ ! -f "$CATALOG_PATH" ]]; then
    echo "ERROR: Version catalog not found at $CATALOG_PATH" >&2
    exit 1
fi

read_pinned_duoime_version() {
    local file="$1"
    local matches
    matches="$(sed -nE 's/^[[:space:]]*duoime[[:space:]]*=[[:space:]]*"([0-9]+\.[0-9]+\.[0-9]+)"[[:space:]]*$/\1/p' "$file")"
    local count
    count="$(printf '%s\n' "$matches" | sed '/^$/d' | wc -l | tr -d '[:space:]')"
    if [[ "$count" -ne 1 ]]; then
        echo "ERROR: Expected exactly 1 duoime = \"X.Y.Z\" entry in $file (found $count)." >&2
        exit 1
    fi
    printf '%s\n' "$matches" | head -n 1
}

ensure_device_connected() {
    if [[ "$DEVICE" == *:* ]]; then
        timeout -k 5 15 "$ADB_BIN" connect "$DEVICE" >/dev/null 2>&1 || true
    fi
}

query_device_package_dump() {
    local out
    if ! out="$(timeout -k 5 15 "$ADB_BIN" -s "$DEVICE" shell dumpsys package dev.duoime.app 2>&1)"; then
        echo "ERROR: Failed to query dev.duoime.app on device $DEVICE: $out" >&2
        exit 1
    fi
    printf '%s\n' "$out"
}

extract_installed_version() {
    local dump="$1"
    printf '%s\n' "$dump" | sed -nE 's/^[[:space:]]*versionName=([^[:space:]]+).*$/\1/p' | head -n 1
}

detect_installed_variant() {
    local dump="$1"
    if grep -q 'android\.permission\.INTERNET' <<< "$dump"; then
        printf 'online\n'
    else
        printf 'offline\n'
    fi
}

PINNED_VERSION="$(read_pinned_duoime_version "$CATALOG_PATH")"
RELEASE_TAG="v${PINNED_VERSION}"

ensure_device_connected
PKG_DUMP="$(query_device_package_dump)"
INSTALLED_VERSION="$(extract_installed_version "$PKG_DUMP")"

RESOLVED_VARIANT="$VARIANT"
if [[ "$RESOLVED_VARIANT" == "auto" ]]; then
    if [[ -n "$INSTALLED_VERSION" ]]; then
        RESOLVED_VARIANT="$(detect_installed_variant "$PKG_DUMP")"
    else
        RESOLVED_VARIANT="offline"
    fi
fi

if [[ "$INSTALLED_VERSION" == "$PINNED_VERSION" ]]; then
    echo "==> DuoIME lockstep OK on ${DEVICE}: dev.duoime.app is v${INSTALLED_VERSION} (${RESOLVED_VARIANT}), matching pinned duoime=${PINNED_VERSION}."
    exit 0
fi

if [[ -z "$INSTALLED_VERSION" ]]; then
    echo "==> DuoIME lockstep mismatch on ${DEVICE}: dev.duoime.app is not installed (expected v${PINNED_VERSION})." >&2
else
    echo "==> DuoIME lockstep mismatch on ${DEVICE}: dev.duoime.app is v${INSTALLED_VERSION}, expected v${PINNED_VERSION} (variant=${RESOLVED_VARIANT})." >&2
fi

if [[ "$MODE" == "check" ]]; then
    echo "Run: bash scripts/sync_device_duoime.sh --device ${DEVICE} --variant ${RESOLVED_VARIANT} --install" >&2
    exit 1
fi

CANONICAL_DOWNLOAD_DIR="$(canonicalize_path "$DOWNLOAD_DIR")"
case "$CANONICAL_DOWNLOAD_DIR" in
    "$CANONICAL_REPO_ROOT"|"$CANONICAL_REPO_ROOT"/*)
        echo "ERROR: Refusing to download APKs inside Git repository (${DOWNLOAD_DIR} -> ${CANONICAL_DOWNLOAD_DIR})." >&2
        exit 1
        ;;
esac
DOWNLOAD_DIR="$CANONICAL_DOWNLOAD_DIR"

ASSET_NAME="DuoIME-${RELEASE_TAG}-${RESOLVED_VARIANT}-arm64-v8a.apk"
APK_PATH="${DOWNLOAD_DIR}/${ASSET_NAME}"
SUMS_PATH="${DOWNLOAD_DIR}/SHA256SUMS.txt"

if (( DRY_RUN == 1 )); then
    echo "[DRY-RUN] Would download ${UPSTREAM_REPO} release ${RELEASE_TAG} asset ${ASSET_NAME} into ${DOWNLOAD_DIR}"
    echo "[DRY-RUN] Would verify SHA-256 against ${SUMS_PATH}"
    echo "[DRY-RUN] Would run: timeout -k 5 60 ${ADB_BIN} -s ${DEVICE} install -r ${APK_PATH}"
    exit 0
fi

mkdir -p "$DOWNLOAD_DIR"
rm -f "$APK_PATH" "$SUMS_PATH"

echo "==> Downloading ${UPSTREAM_REPO} ${RELEASE_TAG} (${ASSET_NAME}) into ${DOWNLOAD_DIR}..."
timeout -k 5 120 "$GH_BIN" release download "$RELEASE_TAG" \
    -R "$UPSTREAM_REPO" \
    --pattern "$ASSET_NAME" \
    --pattern "SHA256SUMS.txt" \
    --dir "$DOWNLOAD_DIR" \
    --clobber

if [[ ! -f "$APK_PATH" || ! -f "$SUMS_PATH" ]]; then
    echo "ERROR: Expected downloaded assets missing in ${DOWNLOAD_DIR} (${ASSET_NAME} and SHA256SUMS.txt)." >&2
    exit 1
fi

EXPECTED_SHA="$(awk -v file="$ASSET_NAME" '$2 == file { print $1 }' "$SUMS_PATH" | head -n 1)"
if [[ -z "$EXPECTED_SHA" ]]; then
    echo "ERROR: ${ASSET_NAME} not listed in ${SUMS_PATH}." >&2
    exit 1
fi

ACTUAL_SHA="$(sha256sum "$APK_PATH" | awk '{ print $1 }')"
if [[ "$ACTUAL_SHA" != "$EXPECTED_SHA" ]]; then
    echo "ERROR: SHA-256 mismatch for ${ASSET_NAME} (expected ${EXPECTED_SHA}, got ${ACTUAL_SHA})." >&2
    exit 1
fi
echo "==> Verified SHA-256 (${ACTUAL_SHA}) for ${ASSET_NAME}."

echo "==> Installing ${ASSET_NAME} in place onto ${DEVICE}..."
timeout -k 5 60 "$ADB_BIN" -s "$DEVICE" install -r "$APK_PATH"

POST_DUMP="$(query_device_package_dump)"
POST_VERSION="$(extract_installed_version "$POST_DUMP")"
if [[ "$POST_VERSION" != "$PINNED_VERSION" ]]; then
    echo "ERROR: Post-install version mismatch on ${DEVICE}: got '${POST_VERSION:-unknown}', expected '${PINNED_VERSION}'." >&2
    exit 1
fi

echo "==> DuoIME lockstep upgrade complete on ${DEVICE}: dev.duoime.app is now v${POST_VERSION} (${RESOLVED_VARIANT})."
