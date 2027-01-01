#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Release IPA hygiene gate verifying archive structure, unsigned state,
# Info.plist metadata & dynamic versions, arm64 physical-device Mach-O slice
# (rejecting x86_64 / iOS Simulator builds), bundled shared assets, and size budget.
#
# Uses POSIX tools + python3 stdlib so it runs identically on Linux and macOS.
#
# Usage:
#   bash scripts/verify_release_ipa.sh <path/to/app.ipa> \
#     [--expected-version <X.Y.Z>] \
#     [--expected-build <int>] \
#     [--allow-signed]

set -euo pipefail

MAX_IPA_BYTES=134217728
MAX_IPA_MIB="128.00"

usage() {
    echo "Usage: $0 <path/to/app.ipa> [--expected-version <X.Y.Z>] [--expected-build <int>] [--allow-signed]" >&2
}

if (( $# < 1 )); then
    usage
    exit 2
fi

CALLER_PWD="$PWD"
IPA_ARG=""
EXPECTED_VERSION=""
EXPECTED_BUILD=""
ALLOW_SIGNED=0

while (( $# > 0 )); do
    case "$1" in
        --expected-version)
            if (( $# < 2 )); then
                echo "ERROR: --expected-version requires a value." >&2
                exit 2
            fi
            EXPECTED_VERSION="$2"
            shift 2
            ;;
        --expected-build)
            if (( $# < 2 )); then
                echo "ERROR: --expected-build requires a value." >&2
                exit 2
            fi
            EXPECTED_BUILD="$2"
            shift 2
            ;;
        --allow-signed)
            ALLOW_SIGNED=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        -*)
            echo "ERROR: Unknown option: $1" >&2
            usage
            exit 2
            ;;
        *)
            if [[ -n "$IPA_ARG" ]]; then
                echo "ERROR: Unexpected extra positional argument: $1" >&2
                usage
                exit 2
            fi
            IPA_ARG="$1"
            shift
            ;;
    esac
done

if [[ -z "$IPA_ARG" ]]; then
    usage
    exit 2
fi

if [[ "$IPA_ARG" == /* ]]; then
    IPA_PATH="$IPA_ARG"
else
    IPA_PATH="${CALLER_PWD}/${IPA_ARG}"
fi

if [[ ! -f "$IPA_PATH" ]]; then
    echo "ERROR: Release IPA not found at $IPA_PATH" >&2
    exit 1
fi

if [[ -n "$EXPECTED_BUILD" && ! "$EXPECTED_BUILD" =~ ^[1-9][0-9]*$ ]]; then
    echo "ERROR: --expected-build must be a positive integer, got '$EXPECTED_BUILD'." >&2
    exit 2
fi

if ! command -v python3 >/dev/null 2>&1; then
    echo "ERROR: python3 is required to verify release IPA archives." >&2
    exit 1
fi

IPA_BYTES="$(wc -c < "$IPA_PATH" | tr -d '[:space:]')"
IPA_MIB="$(awk -v b="$IPA_BYTES" 'BEGIN { printf "%.2f\n", b / (1024 * 1024) }')"
echo "==> Verifying Release IPA: $IPA_PATH (${IPA_BYTES} bytes / ${IPA_MIB} MiB; limit ${MAX_IPA_MIB} MiB)"

if (( IPA_BYTES <= 0 )); then
    echo "ERROR: Release IPA is empty: $IPA_PATH" >&2
    exit 1
fi

if (( IPA_BYTES > MAX_IPA_BYTES )); then
    echo "ERROR: Release IPA size ${IPA_BYTES} bytes (${IPA_MIB} MiB) exceeds ${MAX_IPA_MIB} MiB ceiling (${MAX_IPA_BYTES} bytes)" >&2
    exit 1
fi

python3 - "$IPA_PATH" "$EXPECTED_VERSION" "$EXPECTED_BUILD" "$ALLOW_SIGNED" <<'PY'
import plistlib
import struct
import sys
import zipfile

ipa_path = sys.argv[1]
expected_version = sys.argv[2]
expected_build = sys.argv[3]
allow_signed = sys.argv[4] == "1"

APP_PREFIX = "Payload/DuoShell.app/"
INFO_PLIST_PATH = APP_PREFIX + "Info.plist"
EXEC_PATH = APP_PREFIX + "DuoShell"

MH_MAGIC_64 = 0xFEEDFACF
FAT_MAGIC = 0xCAFEBABE
FAT_CIGAM = 0xBEBAFECA
FAT_MAGIC_64 = 0xCAFEBABF
FAT_CIGAM_64 = 0xBFBAFECA

CPU_TYPE_X86_64 = 0x01000007
CPU_TYPE_ARM64 = 0x0100000C
LC_BUILD_VERSION = 0x32
PLATFORM_IOS = 2
PLATFORM_IOSSIMULATOR = 7

def fail(msg):
    print(f"ERROR: {msg}", file=sys.stderr)
    sys.exit(1)

def inspect_arm64_slice(data, offset, size):
    if offset < 0 or size < 32 or offset + size > len(data):
        fail(f"ARM64 Mach-O slice out of bounds (offset={offset}, size={size}, total={len(data)}).")

    magic, cputype, _cpusubtype, _filetype, ncmds, sizeofcmds, _flags, _reserved = struct.unpack_from(
        "<IIIIIIII", data, offset
    )
    if magic != MH_MAGIC_64:
        fail(f"ARM64 Mach-O slice has unexpected magic 0x{magic:08X} (expected 0x{MH_MAGIC_64:08X}).")
    if cputype != CPU_TYPE_ARM64:
        fail(f"ARM64 Mach-O slice has unexpected cputype 0x{cputype:08X}.")

    cmd_pos = offset + 32
    cmd_end = min(offset + size, cmd_pos + sizeofcmds)
    found_build_version = False

    for idx in range(ncmds):
        if cmd_pos + 8 > cmd_end:
            fail(f"Mach-O load command {idx} extends past header command area.")
        cmd, cmdsize = struct.unpack_from("<II", data, cmd_pos)
        if cmdsize < 8 or cmd_pos + cmdsize > cmd_end:
            fail(f"Mach-O load command {idx} has invalid cmdsize={cmdsize}.")
        if cmd == LC_BUILD_VERSION:
            if cmdsize < 24:
                fail(f"LC_BUILD_VERSION command too small: {cmdsize} bytes.")
            _cmd, _cmdsize, platform, _minos, _sdk, _ntools = struct.unpack_from(
                "<IIIIII", data, cmd_pos
            )
            found_build_version = True
            if platform == PLATFORM_IOSSIMULATOR:
                fail("ARM64 binary targets PLATFORM_IOSSIMULATOR (7); expected physical device PLATFORM_IOS (2).")
            if platform != PLATFORM_IOS:
                fail(f"ARM64 binary targets unexpected Mach-O platform {platform}; expected PLATFORM_IOS (2).")
        cmd_pos += cmdsize

    return found_build_version

def verify_macho(data):
    if len(data) < 32:
        fail(f"Mach-O binary {EXEC_PATH} is too small ({len(data)} bytes).")

    magic_be = struct.unpack_from(">I", data, 0)[0]
    magic_le = struct.unpack_from("<I", data, 0)[0]

    slices = []
    if magic_le == MH_MAGIC_64:
        cputype = struct.unpack_from("<I", data, 4)[0]
        slices.append((cputype, 0, len(data)))
    elif magic_be in (FAT_MAGIC, FAT_CIGAM):
        endian = ">" if magic_be == FAT_MAGIC else "<"
        nfat_arch = struct.unpack_from(f"{endian}I", data, 4)[0]
        if nfat_arch == 0 or nfat_arch > 32:
            fail(f"Invalid fat Mach-O arch count: {nfat_arch}.")
        pos = 8
        for _ in range(nfat_arch):
            if pos + 20 > len(data):
                fail("Truncated fat Mach-O arch header.")
            cputype, _cpusubtype, offset, size, _align = struct.unpack_from(
                f"{endian}IIIII", data, pos
            )
            slices.append((cputype, offset, size))
            pos += 20
    elif magic_be in (FAT_MAGIC_64, FAT_CIGAM_64):
        endian = ">" if magic_be == FAT_MAGIC_64 else "<"
        nfat_arch = struct.unpack_from(f"{endian}I", data, 4)[0]
        if nfat_arch == 0 or nfat_arch > 32:
            fail(f"Invalid fat64 Mach-O arch count: {nfat_arch}.")
        pos = 8
        for _ in range(nfat_arch):
            if pos + 32 > len(data):
                fail("Truncated fat64 Mach-O arch header.")
            cputype, _cpusubtype, offset, size, _align, _reserved = struct.unpack_from(
                f"{endian}IIQQII", data, pos
            )
            slices.append((cputype, offset, size))
            pos += 32
    else:
        fail(f"Unsupported or invalid Mach-O header magic: 0x{magic_le:08X} (LE) / 0x{magic_be:08X} (BE).")

    cputypes = [s[0] for s in slices]
    if CPU_TYPE_X86_64 in cputypes:
        fail("Binary contains an x86_64 simulator slice; release IPA must be arm64 device-only.")

    arm64_slices = [s for s in slices if s[0] == CPU_TYPE_ARM64]
    if not arm64_slices:
        formatted = ", ".join(f"0x{ct:08X}" for ct in cputypes)
        fail(f"Binary is missing CPU_TYPE_ARM64 slice (found: {formatted}).")

    checked_build_version = False
    for _ct, offset, size in arm64_slices:
        if inspect_arm64_slice(data, offset, size):
            checked_build_version = True

    return len(arm64_slices), checked_build_version

try:
    zf = zipfile.ZipFile(ipa_path, "r")
except zipfile.BadZipFile as exc:
    fail(f"Invalid ZIP/IPA archive: {exc}")

with zf:
    names = zf.namelist()
    name_set = set(names)

    for required in (INFO_PLIST_PATH, EXEC_PATH):
        if required not in name_set:
            fail(f"IPA is missing required entry: {required}")

    # Reject debug symbols accidentally archived inside Payload/
    dsym_entries = [
        n for n in names
        if n.startswith("Payload/") and any(part.endswith(".dSYM") for part in n.split("/"))
    ]
    if dsym_entries:
        fail(f"IPA contains unexpected dSYM bundle entries (first: {dsym_entries[0]}).")

    # Enforce unsigned state unless --allow-signed is passed
    if not allow_signed:
        sig_entries = [
            n for n in names
            if n == APP_PREFIX + "_CodeSignature"
            or n.startswith(APP_PREFIX + "_CodeSignature/")
            or n == APP_PREFIX + "embedded.mobileprovision"
        ]
        if sig_entries:
            fail(
                "Expected unsigned IPA, but found signing artifacts "
                f"(first: {sig_entries[0]}). Pass --allow-signed to permit signed IPAs."
            )

    # Verify Info.plist metadata and resolved version fields
    try:
        plist = plistlib.loads(zf.read(INFO_PLIST_PATH))
    except Exception as exc:
        fail(f"Failed to parse {INFO_PLIST_PATH}: {exc}")

    if not isinstance(plist, dict):
        fail(f"{INFO_PLIST_PATH} root object must be a dictionary.")

    bundle_id = plist.get("CFBundleIdentifier")
    if bundle_id != "dev.duoshell.ios":
        fail(f"CFBundleIdentifier mismatch: expected 'dev.duoshell.ios', got {bundle_id!r}.")

    executable = plist.get("CFBundleExecutable")
    if executable != "DuoShell":
        fail(f"CFBundleExecutable mismatch: expected 'DuoShell', got {executable!r}.")

    short_version = plist.get("CFBundleShortVersionString")
    if not isinstance(short_version, str) or not short_version.strip():
        fail(f"CFBundleShortVersionString must be a non-empty string, got {short_version!r}.")
    if "$(" in short_version:
        fail(f"CFBundleShortVersionString contains unresolved build variable: {short_version!r}.")
    if expected_version and short_version != expected_version:
        fail(f"CFBundleShortVersionString mismatch: expected {expected_version!r}, got {short_version!r}.")

    build_version = plist.get("CFBundleVersion")
    if not isinstance(build_version, str) or not build_version.isdigit() or int(build_version) <= 0:
        fail(f"CFBundleVersion must be a positive integer string, got {build_version!r}.")
    if expected_build and build_version != expected_build:
        fail(f"CFBundleVersion mismatch: expected {expected_build!r}, got {build_version!r}.")

    if plist.get("CADisableMinimumFrameDurationOnPhone") is not True:
        fail("Info.plist must declare CADisableMinimumFrameDurationOnPhone = true.")

    local_net_desc = plist.get("NSLocalNetworkUsageDescription")
    if not isinstance(local_net_desc, str) or not local_net_desc.strip():
        fail("Info.plist must declare a non-empty NSLocalNetworkUsageDescription.")

    direct_icon = plist.get("CFBundleIconName")
    bundle_icons = plist.get("CFBundleIcons")
    primary_icon = bundle_icons.get("CFBundlePrimaryIcon") if isinstance(bundle_icons, dict) else None
    primary_icon_name = primary_icon.get("CFBundleIconName") if isinstance(primary_icon, dict) else None
    if direct_icon != "AppIcon" and primary_icon_name != "AppIcon":
        fail(
            "Info.plist must declare AppIcon via CFBundleIconName or "
            "CFBundleIcons.CFBundlePrimaryIcon.CFBundleIconName."
        )

    # Verify bundled shared assets & compiled asset catalog
    has_font = (
        APP_PREFIX + "MapleMono-NF-CN-Regular.ttf" in name_set
        or APP_PREFIX + "fonts/MapleMono-NF-CN-Regular.ttf" in name_set
    )
    if not has_font:
        fail("IPA is missing bundled MapleMono-NF-CN-Regular.ttf.")

    has_deck = (
        APP_PREFIX + "default_deck.json" in name_set
        or APP_PREFIX + "layouts/default_deck.json" in name_set
    )
    if not has_deck:
        fail("IPA is missing bundled default_deck.json.")

    if APP_PREFIX + "Assets.car" not in name_set:
        fail("IPA is missing compiled Assets.car (AppIcon asset catalog).")

    # Verify Mach-O architecture and platform
    macho_data = zf.read(EXEC_PATH)
    arm64_count, checked_bv = verify_macho(macho_data)

    bv_note = "PLATFORM_IOS verified" if checked_bv else "no LC_BUILD_VERSION present"
    sig_note = "signed allowed" if allow_signed else "unsigned verified"
    print(
        f"==> IPA verification passed: {bundle_id} {short_version} ({build_version}), "
        f"arm64 slices={arm64_count} ({bv_note}), {sig_note}."
    )
PY
