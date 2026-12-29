#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Automated Semantic Versioning (SemVer) & Android versionCode calculator.
# Supports:
#   1. On-demand `workflow_dispatch` auto bump (`INPUT_RELEASE_AS=auto` or blank, Conventional Commits since latest vX.Y.Z tag)
#   2. Manual `vX.Y.Z` git tag pushes (`GITHUB_REF_TYPE=tag`)
#   3. Manual `workflow_dispatch` overrides (`INPUT_RELEASE_AS=patch|minor|major|X.Y.Z`)

set -euo pipefail

REF_TYPE="${GITHUB_REF_TYPE:-branch}"
REF_NAME="${GITHUB_REF_NAME:-main}"
RELEASE_AS="${INPUT_RELEASE_AS:-}"
BASE_FALLBACK="${BASE_FALLBACK_VERSION:-0.1.0}"

emit_output() {
    local key="$1"
    local val="$2"
    echo "${key}=${val}"
    if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
        echo "${key}=${val}" >> "$GITHUB_OUTPUT"
    fi
}

calc_version_code() {
    local major="$1"
    local minor="$2"
    local patch="$3"
    local offset="${4:-0}"

    if (( major < 0 || major > 20 || minor < 0 || minor > 999 || patch < 0 || patch > 999 )); then
        echo "ERROR: SemVer ${major}.${minor}.${patch} exceeds Android versionCode component bounds (major 0..20, minor 0..999, patch 0..999)." >&2
        exit 1
    fi
    if (( offset < 0 )); then offset=0; fi
    if (( offset > 99 )); then offset=99; fi

    local code=$(( major * 100000000 + minor * 100000 + patch * 100 + offset ))
    if (( code < 1 )); then code=1; fi
    echo "$code"
}

first_strict_tag() {
    # Reads candidate tags from stdin and prints the first strict `vMAJOR.MINOR.PATCH` match without SIGPIPE.
    { grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' || true; } | sed -n '1p'
}

parse_semver() {
    local raw="${1#v}"
    if [[ "$raw" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
        echo "${BASH_REMATCH[1]} ${BASH_REMATCH[2]} ${BASH_REMATCH[3]}"
        return 0
    fi
    return 1
}

classify_commit_bump() {
    local sha="$1"
    local parents_line
    parents_line=$(git rev-list --parents -n 1 "$sha")
    # Count tokens: 1 (sha) + N (parents). >2 tokens means multi-parent merge commit.
    local token_count=0
    for _ in $parents_line; do
        token_count=$((token_count + 1))
    done
    local is_merge=0
    if (( token_count > 2 )); then
        is_merge=1
    fi

    local subject body
    subject=$(git log -1 --format='%s' "$sha")
    body=$(git log -1 --format='%b' "$sha")

    # 1. Breaking change in body/footer
    if grep -Eq '^BREAKING[ -]CHANGE:[[:space:]]*[^[:space:]]' <<< "$body"; then
        echo 3
        return
    fi

    # 2. Conventional Commit header: type(scope)!: description
    local cc_regex='^([a-zA-Z]+)(\([^)]*\))?(!)?:[[:space:]]+.+'
    if [[ "$subject" =~ $cc_regex ]]; then
        local cc_type="${BASH_REMATCH[1],,}"
        local cc_scope="${BASH_REMATCH[2]}"
        local cc_bang="${BASH_REMATCH[3]}"

        if [[ "$cc_bang" == "!" ]]; then
            echo 3
            return
        fi

        case "$cc_type" in
            feat)
                echo 2
                return
                ;;
            fix|perf|refactor|revert)
                echo 1
                return
                ;;
            build)
                if [[ "${cc_scope,,}" == "(deps)" || "${cc_scope,,}" == "(deps-dev)" ]]; then
                    echo 1
                else
                    echo 0
                fi
                return
                ;;
            docs|ci|chore|test|style)
                echo 0
                return
                ;;
            *)
                echo 1
                return
                ;;
        esac
    fi

    # 3. Non-conventional commit header: ignore pure multi-parent merge wrapper commits;
    #    treat direct plain commits as patch so `main` stays zero-touch.
    if (( is_merge == 1 )); then
        echo 0
    else
        echo 1
    fi
}

HIGHEST_REPO_TAG=$(git tag --list 'v*' --sort=-v:refname | first_strict_tag)
MERGED_TAG=$(git tag --merged HEAD --list 'v*' --sort=-v:refname | first_strict_tag)
HEAD_TAG=$(git tag --points-at HEAD --list 'v*' --sort=-v:refname | first_strict_tag)

prev_tag_before_head() {
    local exclude_tag="$1"
    if git rev-parse --verify HEAD~1 >/dev/null 2>&1; then
        git tag --merged HEAD~1 --list 'v*' --sort=-v:refname \
            | { grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' || true; } \
            | { grep -Fxv "$exclude_tag" || true; } \
            | sed -n '1p'
    else
        echo ""
    fi
}

# Determine baseline SemVer from highest existing tag (or fallback 0.1.0)
if [[ -n "$HIGHEST_REPO_TAG" ]]; then
    read -r base_major base_minor base_patch < <(parse_semver "$HIGHEST_REPO_TAG")
    base_major=$((10#$base_major))
    base_minor=$((10#$base_minor))
    base_patch=$((10#$base_patch))
    base_code=$(calc_version_code "$base_major" "$base_minor" "$base_patch" 0)
else
    read -r base_major base_minor base_patch < <(parse_semver "$BASE_FALLBACK")
    base_major=$((10#$base_major))
    base_minor=$((10#$base_minor))
    base_patch=$((10#$base_patch))
    base_code=0
fi

# ---------------------------------------------------------------------------
# Mode 1: Triggered directly by pushing a tag (`GITHUB_REF_TYPE=tag`)
# ---------------------------------------------------------------------------
if [[ "$REF_TYPE" == "tag" ]]; then
    if [[ "$REF_NAME" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
        major=$((10#${BASH_REMATCH[1]}))
        minor=$((10#${BASH_REMATCH[2]}))
        patch=$((10#${BASH_REMATCH[3]}))
    else
        echo "Tag '$REF_NAME' is not a strict release tag (vMAJOR.MINOR.PATCH); skipping release." >&2
        emit_output "should_release" "false"
        exit 0
    fi
    version_name="${major}.${minor}.${patch}"
    tag_name="v${version_name}"
    version_code=$(calc_version_code "$major" "$minor" "$patch" 0)
    prev_tag=$(prev_tag_before_head "$tag_name")
    is_latest="true"
    if (( version_code < base_code )); then
        is_latest="false"
    fi

    emit_output "should_release" "true"
    emit_output "tag_already_exists" "true"
    emit_output "is_latest" "$is_latest"
    emit_output "bump_type" "tag"
    emit_output "version_name" "$version_name"
    emit_output "tag_name" "$tag_name"
    emit_output "version_code" "$version_code"
    emit_output "prev_tag" "$prev_tag"
    exit 0
fi

# ---------------------------------------------------------------------------
# Mode 2: Manual `workflow_dispatch` override (`INPUT_RELEASE_AS`)
# ---------------------------------------------------------------------------
if [[ -n "$RELEASE_AS" && "$RELEASE_AS" != "auto" ]]; then
    if [[ -n "$HIGHEST_REPO_TAG" && "$HIGHEST_REPO_TAG" != "$MERGED_TAG" ]]; then
        echo "ERROR: Current HEAD does not contain the latest release tag ${HIGHEST_REPO_TAG} (merged tag: ${MERGED_TAG:-none}). Refusing to cut a newer release from an older/diverged commit." >&2
        exit 1
    fi

    case "$RELEASE_AS" in
        major)
            major=$((base_major + 1))
            minor=0
            patch=0
            bump_label="major"
            ;;
        minor)
            major=$base_major
            minor=$((base_minor + 1))
            patch=0
            bump_label="minor"
            ;;
        patch)
            major=$base_major
            minor=$base_minor
            patch=$((base_patch + 1))
            bump_label="patch"
            ;;
        *)
            if parsed=$(parse_semver "$RELEASE_AS"); then
                read -r major minor patch <<< "$parsed"
                major=$((10#$major))
                minor=$((10#$minor))
                patch=$((10#$patch))
                bump_label="explicit"
            else
                echo "ERROR: Invalid release_as='$RELEASE_AS'. Expected patch, minor, major, or X.Y.Z." >&2
                exit 1
            fi
            ;;
    esac

    version_name="${major}.${minor}.${patch}"
    tag_name="v${version_name}"
    version_code=$(calc_version_code "$major" "$minor" "$patch" 0)

    tag_exists="false"
    if git rev-parse -q --verify "refs/tags/${tag_name}" >/dev/null 2>&1; then
        head_sha=$(git rev-parse HEAD)
        tag_commit_sha=$(git rev-list -n 1 "$tag_name")
        if [[ "$head_sha" == "$tag_commit_sha" ]]; then
            tag_exists="true"
        else
            echo "ERROR: Tag ${tag_name} already exists on a different commit (${tag_commit_sha})." >&2
            exit 1
        fi
    elif [[ -n "$HIGHEST_REPO_TAG" ]] && (( version_code <= base_code )); then
        echo "ERROR: Requested version ${tag_name} (code ${version_code}) must be strictly greater than existing ${HIGHEST_REPO_TAG} (code ${base_code})." >&2
        exit 1
    fi

    prev_tag="$MERGED_TAG"
    if [[ "$prev_tag" == "$tag_name" ]]; then
        prev_tag=$(prev_tag_before_head "$tag_name")
    fi

    is_latest="true"
    if (( version_code < base_code )); then
        is_latest="false"
    fi

    emit_output "should_release" "true"
    emit_output "tag_already_exists" "$tag_exists"
    emit_output "is_latest" "$is_latest"
    emit_output "bump_type" "$bump_label"
    emit_output "version_name" "$version_name"
    emit_output "tag_name" "$tag_name"
    emit_output "version_code" "$version_code"
    emit_output "prev_tag" "$prev_tag"
    exit 0
fi

# ---------------------------------------------------------------------------
# Mode 3: Zero-touch automatic branch push (`main`)
# ---------------------------------------------------------------------------
if [[ -n "$HIGHEST_REPO_TAG" && "$HIGHEST_REPO_TAG" != "$MERGED_TAG" ]]; then
    echo "HEAD does not contain the latest release tag ${HIGHEST_REPO_TAG} (merged tag: ${MERGED_TAG:-none}); skipping stale branch commit." >&2
    emit_output "should_release" "false"
    exit 0
fi

if [[ -n "$HEAD_TAG" ]]; then
    read -r major minor patch < <(parse_semver "$HEAD_TAG")
    major=$((10#$major))
    minor=$((10#$minor))
    patch=$((10#$patch))
    version_name="${major}.${minor}.${patch}"
    version_code=$(calc_version_code "$major" "$minor" "$patch" 0)
    prev_tag=$(prev_tag_before_head "$HEAD_TAG")
    is_latest="true"
    if (( version_code < base_code )); then
        is_latest="false"
    fi

    emit_output "should_release" "true"
    emit_output "tag_already_exists" "true"
    emit_output "is_latest" "$is_latest"
    emit_output "bump_type" "existing_head_tag"
    emit_output "version_name" "$version_name"
    emit_output "tag_name" "$HEAD_TAG"
    emit_output "version_code" "$version_code"
    emit_output "prev_tag" "$prev_tag"
    exit 0
fi

if [[ -n "$MERGED_TAG" ]]; then
    COMMIT_RANGE="${MERGED_TAG}..HEAD"
else
    COMMIT_RANGE="HEAD"
fi

max_bump=0
while IFS= read -r sha; do
    [[ -z "$sha" ]] && continue
    b=$(classify_commit_bump "$sha")
    if (( b > max_bump )); then
        max_bump=$b
    fi
    if (( max_bump == 3 )); then
        break
    fi
done < <(git rev-list "$COMMIT_RANGE")

if (( max_bump == 0 )); then
    echo "No user-facing changes in ${COMMIT_RANGE} (only docs/ci/chore/test/style); skipping release." >&2
    emit_output "should_release" "false"
    exit 0
fi

case "$max_bump" in
    3)
        major=$((base_major + 1))
        minor=0
        patch=0
        bump_label="major"
        ;;
    2)
        major=$base_major
        minor=$((base_minor + 1))
        patch=0
        bump_label="minor"
        ;;
    *)
        major=$base_major
        minor=$base_minor
        patch=$((base_patch + 1))
        bump_label="patch"
        ;;
esac

version_name="${major}.${minor}.${patch}"
tag_name="v${version_name}"
version_code=$(calc_version_code "$major" "$minor" "$patch" 0)

emit_output "should_release" "true"
emit_output "tag_already_exists" "false"
emit_output "is_latest" "true"
emit_output "bump_type" "$bump_label"
emit_output "version_name" "$version_name"
emit_output "tag_name" "$tag_name"
emit_output "version_code" "$version_code"
emit_output "prev_tag" "$MERGED_TAG"
