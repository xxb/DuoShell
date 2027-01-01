#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Generates the AltStore/SideStore source JSON and landing page from GitHub
# Releases and publishes them to an orphan GitHub Pages branch (default: gh-pages).
#
# Usage:
#   bash .github/scripts/publish_altstore_pages.sh \
#     [--repo <owner/repo>] \
#     [--branch gh-pages] \
#     [--source-base-url <url>] \
#     [--releases-json <local-file>] \
#     [--dry-run]

set -euo pipefail

usage() {
    echo "Usage: $0 [--repo <owner/repo>] [--branch <branch>] [--source-base-url <url>] [--releases-json <file>] [--dry-run]" >&2
}

CALLER_PWD="$PWD"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

REPO="${GITHUB_REPOSITORY:-}"
PAGES_BRANCH="gh-pages"
SOURCE_BASE_URL=""
RELEASES_JSON_ARG=""
DRY_RUN=0

while (( $# > 0 )); do
    case "$1" in
        --repo)
            if (( $# < 2 )); then
                echo "ERROR: --repo requires a value." >&2
                exit 2
            fi
            REPO="$2"
            shift 2
            ;;
        --branch)
            if (( $# < 2 )); then
                echo "ERROR: --branch requires a value." >&2
                exit 2
            fi
            PAGES_BRANCH="$2"
            shift 2
            ;;
        --source-base-url)
            if (( $# < 2 )); then
                echo "ERROR: --source-base-url requires a value." >&2
                exit 2
            fi
            SOURCE_BASE_URL="$2"
            shift 2
            ;;
        --releases-json)
            if (( $# < 2 )); then
                echo "ERROR: --releases-json requires a value." >&2
                exit 2
            fi
            RELEASES_JSON_ARG="$2"
            shift 2
            ;;
        --dry-run)
            DRY_RUN=1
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

if [[ -z "$REPO" ]]; then
    ORIGIN_URL="$(git -C "$REPO_ROOT" remote get-url origin 2>/dev/null || true)"
    if [[ "$ORIGIN_URL" =~ ^https?://github\.com/([^/]+/[^/.]+)(\.git)?$ ]]; then
        REPO="${BASH_REMATCH[1]}"
    elif [[ "$ORIGIN_URL" =~ ^git@github\.com:([^/]+/[^/.]+)(\.git)?$ ]]; then
        REPO="${BASH_REMATCH[1]}"
    fi
fi

if [[ ! "$REPO" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]]; then
    echo "ERROR: Unable to determine valid owner/repo (got '${REPO}'). Pass --repo <owner/repo>." >&2
    exit 1
fi

if ! command -v python3 >/dev/null 2>&1; then
    echo "ERROR: python3 is required to generate AltStore/SideStore source assets." >&2
    exit 1
fi

TMP_WORK="$(mktemp -d "${TMPDIR:-/tmp}/duoshell-altstore-pages.XXXXXX")"
PAGES_WT="${TMP_WORK}/pages-wt"
SITE_DIR="${TMP_WORK}/site"

cleanup() {
    if [[ -d "$PAGES_WT" ]]; then
        git -C "$REPO_ROOT" worktree remove --force "$PAGES_WT" >/dev/null 2>&1 || true
    fi
    rm -rf "$TMP_WORK"
}
trap cleanup EXIT

if [[ -n "$RELEASES_JSON_ARG" ]]; then
    if [[ "$RELEASES_JSON_ARG" == /* ]]; then
        RELEASES_FILE="$RELEASES_JSON_ARG"
    else
        RELEASES_FILE="${CALLER_PWD}/${RELEASES_JSON_ARG}"
    fi
    if [[ ! -f "$RELEASES_FILE" ]]; then
        echo "ERROR: Releases JSON file not found: $RELEASES_FILE" >&2
        exit 1
    fi
else
    if ! command -v gh >/dev/null 2>&1; then
        echo "ERROR: gh CLI is required to fetch releases from GitHub API (or pass --releases-json)." >&2
        exit 1
    fi
    RELEASES_FILE="${TMP_WORK}/releases.json"
    echo "==> Fetching GitHub Releases for ${REPO}..."
    gh api --paginate --slurp "repos/${REPO}/releases?per_page=100" > "$RELEASES_FILE"
fi

GEN_ARGS=(
    --repo "$REPO"
    --releases-json "$RELEASES_FILE"
    --output-dir "$SITE_DIR"
    --info-plist "$REPO_ROOT/iosApp/DuoShellIOS/Info.plist"
    --project-yml "$REPO_ROOT/iosApp/project.yml"
    --icon-path "$REPO_ROOT/iosApp/DuoShellIOS/Assets.xcassets/AppIcon.appiconset/AppIcon-1024.png"
)
if [[ -n "$SOURCE_BASE_URL" ]]; then
    GEN_ARGS+=(--source-base-url "$SOURCE_BASE_URL")
fi

python3 "$REPO_ROOT/scripts/generate_altstore_source.py" "${GEN_ARGS[@]}"

for required_file in altstore-source.json icon.png index.html .nojekyll; do
    if [[ ! -f "${SITE_DIR}/${required_file}" ]]; then
        echo "ERROR: Expected generated file missing: ${SITE_DIR}/${required_file}" >&2
        exit 1
    fi
done

python3 - "${SITE_DIR}/altstore-source.json" <<'PY'
import json
import sys

source_path = sys.argv[1]
with open(source_path, "r", encoding="utf-8") as fh:
    data = json.load(fh)

apps = data.get("apps")
if not isinstance(apps, list) or not apps:
    raise SystemExit("ERROR: altstore-source.json must contain a non-empty apps array.")

app = apps[0]
bundle_id = app.get("bundleIdentifier")
if bundle_id != "dev.duoshell.ios":
    raise SystemExit(f"ERROR: Unexpected bundleIdentifier '{bundle_id}' (expected 'dev.duoshell.ios').")

perms = app.get("appPermissions")
privacy = perms.get("privacy") if isinstance(perms, dict) else None
if not isinstance(privacy, dict) or not privacy:
    raise SystemExit("ERROR: altstore-source.json must contain non-empty appPermissions.privacy.")

versions = app.get("versions")
if not isinstance(versions, list):
    raise SystemExit("ERROR: altstore-source.json apps[0].versions must be an array.")

latest = versions[0]["version"] if versions else "none"
print(f"==> Validated source: url={data.get('sourceURL')} versions={len(versions)} latest={latest}")
PY

if (( DRY_RUN == 1 )); then
    echo "==> Dry run complete; skipping push to branch '${PAGES_BRANCH}'."
    exit 0
fi

echo "==> Publishing generated source assets to orphan branch '${PAGES_BRANCH}'..."
if git -C "$REPO_ROOT" ls-remote --exit-code --heads origin "$PAGES_BRANCH" >/dev/null 2>&1; then
    git -C "$REPO_ROOT" fetch --depth 1 origin "${PAGES_BRANCH}:refs/remotes/origin/${PAGES_BRANCH}"
    git -C "$REPO_ROOT" worktree add --detach "$PAGES_WT" "origin/${PAGES_BRANCH}"
    git -C "$PAGES_WT" checkout -B "$PAGES_BRANCH" "origin/${PAGES_BRANCH}"
else
    git -C "$REPO_ROOT" worktree add --detach "$PAGES_WT" HEAD
    git -C "$PAGES_WT" checkout --orphan "$PAGES_BRANCH"
    git -C "$PAGES_WT" rm -rf --ignore-unmatch .
fi

find "$PAGES_WT" -mindepth 1 -maxdepth 1 ! -name '.git' -exec rm -rf {} +
cp -a "${SITE_DIR}/." "${PAGES_WT}/"

if [[ -z "$(git -C "$PAGES_WT" status --porcelain)" ]]; then
    echo "==> AltStore/SideStore source on '${PAGES_BRANCH}' is already up to date."
    exit 0
fi

git -C "$PAGES_WT" add -A
git -C "$PAGES_WT" \
    -c user.name="github-actions[bot]" \
    -c user.email="41898282+github-actions[bot]@users.noreply.github.com" \
    commit -m "chore(pages): update AltStore/SideStore source"
git -C "$PAGES_WT" push origin "HEAD:refs/heads/${PAGES_BRANCH}"
echo "==> Published AltStore/SideStore source to origin/${PAGES_BRANCH}."
