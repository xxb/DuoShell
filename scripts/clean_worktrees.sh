#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Safely inspect and clean merged Git worktrees and cache-only orphan directories
# under `.worktrees/`. Defaults to `--dry-run`; pass `--apply` to delete.

set -euo pipefail

export LC_MESSAGES=C

usage() {
    cat <<'EOF'
Usage: clean_worktrees.sh [--dry-run | --apply] [--root <dir>] [--base <branch>] [-h|--help]

Options:
  --dry-run       Report planned cleanups without deleting anything (default).
  --apply         Delete clean merged worktrees and cache-only orphan directories.
  --root <dir>    Repository root directory (defaults to $REPO_ROOT or `git rev-parse --show-toplevel`).
  --base <ref>    Base ref to check merge ancestry against (default: main).
  -h, --help      Show this help message and exit.
EOF
}

MODE="dry-run"
RAW_ROOT=""
BASE_REF="main"
BASE_REF_EXPLICIT=0

while (( $# > 0 )); do
    case "$1" in
        --dry-run)
            MODE="dry-run"
            shift
            ;;
        --apply)
            MODE="apply"
            shift
            ;;
        --root)
            if (( $# < 2 )) || [[ -z "$2" ]]; then
                echo "ERROR: --root requires a directory argument." >&2
                exit 2
            fi
            RAW_ROOT="$2"
            shift 2
            ;;
        --root=*)
            RAW_ROOT="${1#--root=}"
            if [[ -z "$RAW_ROOT" ]]; then
                echo "ERROR: --root requires a non-empty directory argument." >&2
                exit 2
            fi
            shift
            ;;
        --base)
            if (( $# < 2 )) || [[ -z "$2" ]]; then
                echo "ERROR: --base requires a ref argument." >&2
                exit 2
            fi
            BASE_REF="$2"
            BASE_REF_EXPLICIT=1
            shift 2
            ;;
        --base=*)
            BASE_REF="${1#--base=}"
            if [[ -z "$BASE_REF" ]]; then
                echo "ERROR: --base requires a non-empty ref argument." >&2
                exit 2
            fi
            BASE_REF_EXPLICIT=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "ERROR: Unknown option '$1'." >&2
            usage >&2
            exit 2
            ;;
    esac
done

FIND_TMP=""
cleanup() {
    if [[ -n "$FIND_TMP" && -f "$FIND_TMP" ]]; then
        rm -f "$FIND_TMP"
    fi
}
trap cleanup EXIT

if [[ -z "$RAW_ROOT" && -n "${REPO_ROOT:-}" ]]; then
    RAW_ROOT="$REPO_ROOT"
fi

if [[ -z "$RAW_ROOT" ]]; then
    if ! RAW_ROOT="$(git rev-parse --show-toplevel 2>/dev/null)"; then
        echo "ERROR: Not inside a Git repository and neither --root nor REPO_ROOT was provided." >&2
        exit 1
    fi
fi

if [[ ! -d "$RAW_ROOT" ]]; then
    echo "ERROR: Repository root does not exist or is not a directory: $RAW_ROOT" >&2
    exit 1
fi

REPO_ROOT_CANON="$(cd "$RAW_ROOT" && pwd -P)"
if ! git -C "$REPO_ROOT_CANON" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
    echo "ERROR: Not a Git worktree: $REPO_ROOT_CANON" >&2
    exit 1
fi

if ! git -C "$REPO_ROOT_CANON" rev-parse --verify "${BASE_REF}^{commit}" >/dev/null 2>&1; then
    if (( BASE_REF_EXPLICIT == 0 )) && git -C "$REPO_ROOT_CANON" rev-parse --verify "origin/main^{commit}" >/dev/null 2>&1; then
        BASE_REF="origin/main"
    else
        echo "ERROR: Base ref '$BASE_REF' does not resolve to a commit in $REPO_ROOT_CANON." >&2
        exit 1
    fi
fi

is_cache_relpath() {
    local rel="$1"
    case "$rel" in
        .git|.git/*|*/.git|*/.git/*)
            return 1
            ;;
        .gradle/*|*/.gradle/*|build/*|*/build/*|.kotlin/*|*/.kotlin/*)
            return 0
            ;;
        *)
            return 1
            ;;
    esac
}

handled_registered_paths=()

is_handled_registered_path() {
    local target="$1"
    local p
    if (( ${#handled_registered_paths[@]} == 0 )); then
        return 1
    fi
    for p in "${handled_registered_paths[@]}"; do
        if [[ "$p" == "$target" ]]; then
            return 0
        fi
    done
    return 1
}

removed_worktrees=0
kept_worktrees=0
removed_orphans=0
preserved_orphans=0

# --- Pass 1: Registered worktrees (`git worktree list --porcelain`) ---
wt_paths=()
wt_heads=()
wt_locked=()
wt_prunable=()
wt_bare=()

cur_path=""
cur_head=""
cur_locked=0
cur_prunable=0
cur_bare=0

flush_worktree_stanza() {
    if [[ -n "$cur_path" ]]; then
        wt_paths+=("$cur_path")
        wt_heads+=("$cur_head")
        wt_locked+=("$cur_locked")
        wt_prunable+=("$cur_prunable")
        wt_bare+=("$cur_bare")
    fi
    cur_path=""
    cur_head=""
    cur_locked=0
    cur_prunable=0
    cur_bare=0
}

if ! porcelain_out="$(git -C "$REPO_ROOT_CANON" worktree list --porcelain)"; then
    echo "ERROR: Failed to list git worktrees for $REPO_ROOT_CANON." >&2
    exit 1
fi

while IFS= read -r line; do
    if [[ -z "$line" ]]; then
        flush_worktree_stanza
        continue
    fi
    case "$line" in
        worktree\ *)
            cur_path="${line#worktree }"
            ;;
        HEAD\ *)
            cur_head="${line#HEAD }"
            ;;
        locked|locked\ *)
            cur_locked=1
            ;;
        prunable|prunable\ *)
            cur_prunable=1
            ;;
        bare)
            cur_bare=1
            ;;
    esac
done <<< "$porcelain_out"
flush_worktree_stanza

wt_canons=()
for (( i = 0; i < ${#wt_paths[@]}; i++ )); do
    wt_raw="${wt_paths[$i]}"
    if [[ -d "$wt_raw" ]]; then
        wt_canon="$(cd "$wt_raw" && pwd -P)"
    else
        wt_canon="$wt_raw"
    fi
    wt_canons+=("$wt_canon")

    # Record active, non-prunable worktrees that still have a .git pointer so Pass 2 won't treat them as orphans.
    if (( ${wt_prunable[$i]} == 0 )) && [[ -d "$wt_canon" && -e "$wt_canon/.git" ]]; then
        handled_registered_paths+=("$wt_canon")
    fi
done

FIND_TMP="$(mktemp)"

for (( i = 0; i < ${#wt_paths[@]}; i++ )); do
    wt_canon="${wt_canons[$i]}"
    wt_head="${wt_heads[$i]}"
    is_locked="${wt_locked[$i]}"
    is_prunable="${wt_prunable[$i]}"
    is_bare="${wt_bare[$i]}"

    if (( i == 0 )) || [[ "$wt_canon" == "$REPO_ROOT_CANON" ]] || (( is_bare == 1 )); then
        echo "SKIP [main]: $wt_canon"
        continue
    fi

    if (( is_locked == 1 )); then
        kept_worktrees=$((kept_worktrees + 1))
        echo "KEEP [locked]: $wt_canon"
        continue
    fi

    if (( is_prunable == 1 )) || [[ ! -d "$wt_canon" || ! -e "$wt_canon/.git" ]]; then
        kept_worktrees=$((kept_worktrees + 1))
        echo "KEEP [prunable]: $wt_canon"
        continue
    fi

    has_nested_worktree=0
    for (( j = 0; j < ${#wt_canons[@]}; j++ )); do
        if (( j == i )); then
            continue
        fi
        other_wt="${wt_canons[$j]}"
        if [[ "$wt_canon" != "/" && "$other_wt" == "$wt_canon/"* ]]; then
            has_nested_worktree=1
            break
        fi
    done
    if (( has_nested_worktree == 1 )); then
        kept_worktrees=$((kept_worktrees + 1))
        echo "KEEP [contains-nested-worktree]: $wt_canon"
        continue
    fi

    if ! find "$wt_canon" -mindepth 2 -name '.git' -print0 > "$FIND_TMP" 2>/dev/null; then
        kept_worktrees=$((kept_worktrees + 1))
        echo "WARNING [KEEP]: unable to inspect '$wt_canon' for nested repositories; preserving." >&2
        continue
    fi
    if [[ -s "$FIND_TMP" ]]; then
        kept_worktrees=$((kept_worktrees + 1))
        echo "KEEP [contains-nested-git]: $wt_canon"
        continue
    fi

    wt_parent="$(dirname "$wt_canon")"
    if ! wt_status="$(GIT_CEILING_DIRECTORIES="$wt_parent" git -C "$wt_canon" status --porcelain --untracked-files=all 2>&1)"; then
        kept_worktrees=$((kept_worktrees + 1))
        echo "WARNING [KEEP]: failed to check git status for worktree '$wt_canon': $wt_status" >&2
        continue
    fi

    if [[ -n "$wt_status" ]]; then
        kept_worktrees=$((kept_worktrees + 1))
        echo "KEEP [dirty]: $wt_canon"
        continue
    fi

    if [[ -z "$wt_head" || "$wt_head" == "0000000000000000000000000000000000000000" ]]; then
        kept_worktrees=$((kept_worktrees + 1))
        echo "KEEP [no-head]: $wt_canon"
        continue
    fi

    merge_rc=0
    git -C "$REPO_ROOT_CANON" merge-base --is-ancestor "$wt_head" "$BASE_REF" || merge_rc=$?

    if (( merge_rc == 1 )); then
        kept_worktrees=$((kept_worktrees + 1))
        echo "KEEP [unmerged]: $wt_canon"
        continue
    elif (( merge_rc != 0 )); then
        kept_worktrees=$((kept_worktrees + 1))
        echo "WARNING [KEEP]: failed merge-base check for worktree '$wt_canon' (exit $merge_rc)." >&2
        continue
    fi

    if [[ "$MODE" == "dry-run" ]]; then
        echo "DRY-RUN [worktree]: would remove clean merged worktree $wt_canon"
    else
        if git -C "$REPO_ROOT_CANON" worktree remove "$wt_canon"; then
            removed_worktrees=$((removed_worktrees + 1))
            echo "REMOVED [worktree]: $wt_canon"
        else
            kept_worktrees=$((kept_worktrees + 1))
            echo "WARNING [KEEP]: 'git worktree remove' refused to remove '$wt_canon'." >&2
        fi
    fi
done

# --- Pass 2: Unregistered/orphan subdirectories under `.worktrees/` ---
RAW_WORKTREES_DIR="$REPO_ROOT_CANON/.worktrees"
if [[ -L "$RAW_WORKTREES_DIR" ]]; then
    preserved_orphans=$((preserved_orphans + 1))
    echo "WARNING [PRESERVED ORPHAN]: '.worktrees' is a symlink; refusing to inspect or delete: $RAW_WORKTREES_DIR" >&2
elif [[ -d "$RAW_WORKTREES_DIR" ]]; then
    WORKTREES_DIR="$(cd "$RAW_WORKTREES_DIR" && pwd -P)"

    orphan_entries=()
    while IFS= read -r -d '' entry; do
        orphan_entries+=("$entry")
    done < <(find "$WORKTREES_DIR" -mindepth 1 -maxdepth 1 -print0 | LC_ALL=C sort -z)

    if (( ${#orphan_entries[@]} > 0 )); then
        for entry in "${orphan_entries[@]}"; do
            if [[ -z "$entry" ]]; then
                continue
            fi

            if is_handled_registered_path "$entry"; then
                continue
            fi

            if [[ -L "$entry" ]]; then
                preserved_orphans=$((preserved_orphans + 1))
                echo "WARNING [PRESERVED ORPHAN]: refusing to remove symlink under .worktrees: $entry" >&2
                continue
            fi

            if [[ ! -d "$entry" ]]; then
                preserved_orphans=$((preserved_orphans + 1))
                echo "WARNING [PRESERVED ORPHAN]: refusing to remove file under .worktrees: $entry" >&2
                continue
            fi

            if [[ -e "$entry/.git" ]]; then
                preserved_orphans=$((preserved_orphans + 1))
                echo "WARNING [PRESERVED ORPHAN]: refusing to remove unregistered directory containing .git: $entry" >&2
                continue
            fi

            # Prevent Git from climbing out of .worktrees into the parent repository's .git.
            if GIT_CEILING_DIRECTORIES="$WORKTREES_DIR" git -C "$entry" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
                preserved_orphans=$((preserved_orphans + 1))
                echo "WARNING [PRESERVED ORPHAN]: refusing to remove directory recognized as a Git repository: $entry" >&2
                continue
            fi

            if ! find "$entry" \( -not -type d -o -name '.git' \) -print0 > "$FIND_TMP" 2>/dev/null; then
                preserved_orphans=$((preserved_orphans + 1))
                echo "WARNING [PRESERVED ORPHAN]: unable to inspect '$entry' completely; refusing to delete." >&2
                continue
            fi

            non_cache_files=()
            while IFS= read -r -d '' f; do
                rel="${f#"$entry"/}"
                if ! is_cache_relpath "$rel"; then
                    non_cache_files+=("$rel")
                fi
            done < "$FIND_TMP"

            if (( ${#non_cache_files[@]} > 0 )); then
                preserved_orphans=$((preserved_orphans + 1))
                sample_list=""
                limit=${#non_cache_files[@]}
                if (( limit > 5 )); then
                    limit=5
                fi
                for (( k = 0; k < limit; k++ )); do
                    if [[ -n "$sample_list" ]]; then
                        sample_list+=", "
                    fi
                    sample_list+="${non_cache_files[$k]}"
                done
                if (( ${#non_cache_files[@]} > 5 )); then
                    sample_list+=", ... (+$(( ${#non_cache_files[@]} - 5 )) more)"
                fi
                echo "WARNING [PRESERVED ORPHAN]: refusing to delete '$entry' — contains non-cache file(s): ${sample_list}" >&2
                continue
            fi

            if [[ "$MODE" == "dry-run" ]]; then
                echo "DRY-RUN [orphan]: would remove cache-only orphan directory $entry"
            else
                if [[ "$entry" == "$WORKTREES_DIR/"* && -n "${entry#"$WORKTREES_DIR"/}" ]]; then
                    rm -rf -- "$entry"
                    removed_orphans=$((removed_orphans + 1))
                    echo "REMOVED [orphan]: $entry"
                else
                    preserved_orphans=$((preserved_orphans + 1))
                    echo "WARNING [PRESERVED ORPHAN]: unexpected path outside '$WORKTREES_DIR': $entry" >&2
                fi
            fi
        done
    fi
fi

echo "Summary (mode=${MODE}): removed_worktrees=${removed_worktrees} kept_worktrees=${kept_worktrees} removed_orphans=${removed_orphans} preserved_orphans=${preserved_orphans}"

if (( preserved_orphans > 0 )); then
    echo "WARNING: ${preserved_orphans} orphan directory/directories under .worktrees/ were preserved due to non-cache or protected contents." >&2
    exit 1
fi
