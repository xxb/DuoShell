#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Builds and packages an unsigned arm64 iOS IPA for sideloading
# (SideStore, AltStore, Sideloadly, TrollStore, or user self-signing).
#
# Usage:
#   bash scripts/package_ios_unsigned_ipa.sh \
#     --version-name <X.Y.Z> \
#     --version-code <int> \
#     --output <path/to/out.ipa> \
#     [--skip-gradle]

set -euo pipefail

usage() {
    echo "Usage: $0 --version-name <X.Y.Z> --version-code <int> --output <path/to/out.ipa> [--skip-gradle]" >&2
}

CALLER_PWD="$PWD"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

VERSION_NAME=""
VERSION_CODE=""
OUTPUT_ARG=""
SKIP_GRADLE=0

while (( $# > 0 )); do
    case "$1" in
        --version-name)
            if (( $# < 2 )); then
                echo "ERROR: --version-name requires a value." >&2
                exit 2
            fi
            VERSION_NAME="$2"
            shift 2
            ;;
        --version-code)
            if (( $# < 2 )); then
                echo "ERROR: --version-code requires a value." >&2
                exit 2
            fi
            VERSION_CODE="$2"
            shift 2
            ;;
        --output)
            if (( $# < 2 )); then
                echo "ERROR: --output requires a value." >&2
                exit 2
            fi
            OUTPUT_ARG="$2"
            shift 2
            ;;
        --skip-gradle)
            SKIP_GRADLE=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "ERROR: Unknown argument: $1" >&2
            usage
            exit 2
            ;;
    esac
done

if [[ -z "$VERSION_NAME" || -z "$VERSION_CODE" || -z "$OUTPUT_ARG" ]]; then
    usage
    exit 2
fi

if [[ ! "$VERSION_CODE" =~ ^[1-9][0-9]*$ ]]; then
    echo "ERROR: --version-code must be a positive integer, got '$VERSION_CODE'." >&2
    exit 2
fi

if [[ "$OUTPUT_ARG" == /* ]]; then
    OUTPUT_IPA="$OUTPUT_ARG"
else
    OUTPUT_IPA="${CALLER_PWD}/${OUTPUT_ARG}"
fi

if [[ "$(uname -s)" != "Darwin" ]]; then
    echo "ERROR: Packaging an iOS IPA requires macOS (Darwin)." >&2
    exit 1
fi

for cmd in xcodegen xcodebuild ditto zip python3; do
    if ! command -v "$cmd" >/dev/null 2>&1; then
        echo "ERROR: Required tool not found in PATH: $cmd" >&2
        exit 1
    fi
done

cd "$REPO_ROOT"

if (( SKIP_GRADLE == 0 )); then
    echo "==> Building Release DuoShellShared.framework for iosArm64..."
    ./gradlew :shared:linkReleaseFrameworkIosArm64 \
        --no-daemon \
        --max-workers=1 \
        -Dorg.gradle.jvmargs="-Xmx8192m -XX:+UseG1GC -Dfile.encoding=UTF-8" \
        -Pkotlin.native.jvmArgs="-Xmx8192m -XX:+UseG1GC" \
        -PappVersionName="$VERSION_NAME" \
        -PappVersionCode="$VERSION_CODE"
fi

FRAMEWORK_BIN="shared/build/bin/iosArm64/releaseFramework/DuoShellShared.framework/DuoShellShared"
if [[ ! -f "$FRAMEWORK_BIN" ]]; then
    echo "ERROR: Expected KMP Release framework binary not found: $FRAMEWORK_BIN" >&2
    exit 1
fi

echo "==> Generating iosApp/DuoShellIOS.xcodeproj via XcodeGen..."
(cd iosApp && xcodegen generate)

TMP_WORK="$(mktemp -d "${TMPDIR:-/tmp}/duoshell-ios-ipa.XXXXXX")"
cleanup() {
    rm -rf "$TMP_WORK"
}
trap cleanup EXIT

DERIVED_DATA="${TMP_WORK}/DerivedData"
STAGE_DIR="${TMP_WORK}/stage"

echo "==> Building unsigned Release DuoShell.app (iphoneos / arm64)..."
xcodebuild build \
    -project iosApp/DuoShellIOS.xcodeproj \
    -scheme DuoShellIOS \
    -configuration Release \
    -sdk iphoneos \
    -destination "generic/platform=iOS" \
    -derivedDataPath "$DERIVED_DATA" \
    DUOSHELL_MARKETING_VERSION="$VERSION_NAME" \
    DUOSHELL_BUILD_VERSION="$VERSION_CODE" \
    CODE_SIGNING_ALLOWED=NO \
    CODE_SIGNING_REQUIRED=NO \
    CODE_SIGN_IDENTITY="" \
    DEVELOPMENT_TEAM="" \
    AD_HOC_CODE_SIGNING_ALLOWED=NO

APP_BUNDLE="${DERIVED_DATA}/Build/Products/Release-iphoneos/DuoShell.app"
if [[ ! -d "$APP_BUNDLE" ]]; then
    echo "ERROR: Built app bundle not found at $APP_BUNDLE" >&2
    exit 1
fi

mkdir -p "${STAGE_DIR}/Payload"
ditto "$APP_BUNDLE" "${STAGE_DIR}/Payload/DuoShell.app"

# Ensure no stray signing artifacts remain inside the unsigned IPA payload.
rm -rf \
    "${STAGE_DIR}/Payload/DuoShell.app/_CodeSignature" \
    "${STAGE_DIR}/Payload/DuoShell.app/embedded.mobileprovision"

mkdir -p "$(dirname "$OUTPUT_IPA")"
rm -f "$OUTPUT_IPA"

echo "==> Archiving unsigned IPA to $OUTPUT_IPA..."
(cd "$STAGE_DIR" && zip -qry "$OUTPUT_IPA" Payload)

bash "$REPO_ROOT/scripts/verify_release_ipa.sh" \
    "$OUTPUT_IPA" \
    --expected-version "$VERSION_NAME" \
    --expected-build "$VERSION_CODE"
