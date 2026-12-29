#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Anonymously checks the public DuoIME static Maven repository for newer releases,
# verifies all 11 dev.duoime:* artifacts publish that version, and optionally bumps
# gradle/libs.versions.toml.
#
# Usage:
#   bash .github/scripts/sync_duoime.sh [--check|--apply] [--target-version <X.Y.Z>]

set -euo pipefail

MODE="check"
TARGET_VERSION=""
EXPLICIT_TARGET=0
MAVEN_BASE_URL="${DUOIME_MAVEN_URL:-https://xxb.github.io/duoime-maven}"
CATALOG_PATH="gradle/libs.versions.toml"

ARTIFACTS=(
    "core"
    "model-download"
    "engine-lite"
    "engine-rime"
    "engine-handwriting"
    "engine-voice-offline"
    "engine-voice-online"
    "keyboard-ui"
    "duoime-embed"
    "duoime-runtime"
    "duoime-settings"
)

usage() {
    echo "Usage: $0 [--check|--apply] [--target-version <X.Y.Z>]" >&2
    exit 2
}

while (( $# > 0 )); do
    case "$1" in
        --check)
            MODE="check"
            ;;
        --apply)
            MODE="apply"
            ;;
        --target-version)
            shift
            if (( $# == 0 )); then usage; fi
            TARGET_VERSION="$1"
            EXPLICIT_TARGET=1
            ;;
        --target-version=*)
            TARGET_VERSION="${1#*=}"
            EXPLICIT_TARGET=1
            ;;
        *)
            usage
            ;;
    esac
    shift
done

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

if [[ ! -f "$CATALOG_PATH" ]]; then
    echo "ERROR: Version catalog not found at $CATALOG_PATH" >&2
    exit 1
fi

fetch_metadata() {
    local artifact="$1"
    local url="${MAVEN_BASE_URL%/}/dev/duoime/${artifact}/maven-metadata.xml"
    curl --fail --silent --show-error --location --connect-timeout 15 --max-time 30 "$url"
}

if [[ -z "$TARGET_VERSION" ]]; then
    CORE_XML="$(fetch_metadata "core")"
    TARGET_VERSION="$(
        METADATA_XML="$CORE_XML" python3 - <<'PY'
import os
import sys
import xml.etree.ElementTree as ET

root = ET.fromstring(os.environ["METADATA_XML"])
release = root.findtext("./versioning/release")
if release and release.strip():
    print(release.strip())
    sys.exit(0)
versions = [el.text.strip() for el in root.findall("./versioning/versions/version") if el.text and el.text.strip()]
if not versions:
    sys.exit("ERROR: No versions found in core maven-metadata.xml")
print(versions[-1])
PY
    )"
fi

if [[ ! "$TARGET_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "ERROR: Invalid DuoIME SemVer version '$TARGET_VERSION' (expected X.Y.Z)" >&2
    exit 1
fi

echo "==> Verifying all ${#ARTIFACTS[@]} dev.duoime:* artifacts publish version ${TARGET_VERSION}..."
for artifact in "${ARTIFACTS[@]}"; do
    XML="$(fetch_metadata "$artifact")"
    METADATA_XML="$XML" EXPECTED_VER="$TARGET_VERSION" ARTIFACT_NAME="$artifact" python3 - <<'PY'
import os
import sys
import xml.etree.ElementTree as ET

expected = os.environ["EXPECTED_VER"]
artifact = os.environ["ARTIFACT_NAME"]
root = ET.fromstring(os.environ["METADATA_XML"])
versions = {el.text.strip() for el in root.findall("./versioning/versions/version") if el.text and el.text.strip()}
release = (root.findtext("./versioning/release") or "").strip()
if expected not in versions and release != expected:
    sys.exit(f"ERROR: dev.duoime:{artifact} does not publish version {expected} (available: {sorted(versions)})")
PY
done
echo "==> Verified ${#ARTIFACTS[@]}/${#ARTIFACTS[@]} artifacts at v${TARGET_VERSION}."

CURRENT_VERSION="$(
    python3 - "$CATALOG_PATH" <<'PY'
import re
import sys

with open(sys.argv[1], "r", encoding="utf-8") as fh:
    content = fh.read()
matches = re.findall(r'^duoime\s*=\s*"([^"]+)"\s*$', content, flags=re.MULTILINE)
if len(matches) != 1:
    sys.exit(f"ERROR: Expected exactly 1 duoime version entry in {sys.argv[1]}, found {len(matches)}")
print(matches[0])
PY
)"

if [[ ! "$CURRENT_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "ERROR: Invalid current duoime version '$CURRENT_VERSION' in $CATALOG_PATH" >&2
    exit 1
fi

NEEDS_UPDATE="$(
    python3 - "$CURRENT_VERSION" "$TARGET_VERSION" "$EXPLICIT_TARGET" <<'PY'
import sys

cur = tuple(int(p) for p in sys.argv[1].split("."))
tgt = tuple(int(p) for p in sys.argv[2].split("."))
explicit = sys.argv[3] == "1"

if cur == tgt:
    print("false")
elif explicit or tgt > cur:
    print("true")
else:
    print("false")
PY
)"

echo "==> Current duoime version: ${CURRENT_VERSION}; upstream target: ${TARGET_VERSION}; needs_update=${NEEDS_UPDATE}"

if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
    {
        echo "current_version=${CURRENT_VERSION}"
        echo "target_version=${TARGET_VERSION}"
        echo "needs_update=${NEEDS_UPDATE}"
    } >> "$GITHUB_OUTPUT"
fi

if [[ "$MODE" == "apply" && "$NEEDS_UPDATE" == "true" ]]; then
    python3 - "$CATALOG_PATH" "$TARGET_VERSION" <<'PY'
import re
import sys

path, target = sys.argv[1], sys.argv[2]
with open(path, "r", encoding="utf-8") as fh:
    content = fh.read()
updated, count = re.subn(
    r'^(duoime\s*=\s*")[^"]+("\s*)$',
    rf'\g<1>{target}\g<2>',
    content,
    flags=re.MULTILINE,
)
if count != 1:
    sys.exit(f"ERROR: Expected to update exactly 1 duoime version entry in {path}, updated {count}")
with open(path, "w", encoding="utf-8") as fh:
    fh.write(updated)
PY
    echo "==> Updated $CATALOG_PATH to duoime = \"${TARGET_VERSION}\"."
fi
