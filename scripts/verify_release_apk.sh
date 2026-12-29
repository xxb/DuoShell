#!/usr/bin/env bash
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Release APK hygiene gate verifying ABI convergence, 16 KB page alignment,
# zero bundled ONNX model weights, and bounded APK size.
#
# Uses POSIX tools + JDK (already required for Gradle builds) so it runs
# identically on minimal self-hosted runners without python3.
#
# Size budget rationale:
#   - PR-1 baseline (arm64-v8a only): ~36.30 MiB
#     (MapleMono font ~11.5 MiB compressed + ORT 18.45 MiB + Rime 4.00 MiB + DEX/assets ~2.3 MiB)
#   - Hard ceiling: 42 MiB (44,040,192 bytes) — leaves headroom for Phase 3 UI/runtime
#     wiring while catching accidental multi-ABI packaging or bundled model weights.
#
# Usage:
#   bash scripts/verify_release_apk.sh [path/to/app-release.apk]

set -euo pipefail

MAX_APK_BYTES=44040192
MAX_APK_MIB="42.00"

CALLER_PWD="$PWD"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

if (( $# > 1 )); then
    echo "Usage: $0 [path/to/app-release.apk]" >&2
    exit 2
fi

if (( $# == 1 )); then
    if [[ "$1" = /* ]]; then
        APK_PATH="$1"
    elif [[ -f "$CALLER_PWD/$1" ]]; then
        APK_PATH="$CALLER_PWD/$1"
    else
        APK_PATH="$REPO_ROOT/$1"
    fi
else
    if [[ -f "app/build/outputs/apk/release/app-release.apk" ]]; then
        APK_PATH="app/build/outputs/apk/release/app-release.apk"
    elif [[ -f "app/build/outputs/apk/release/app-release-unsigned.apk" ]]; then
        APK_PATH="app/build/outputs/apk/release/app-release-unsigned.apk"
    else
        echo "ERROR: Release APK not found under app/build/outputs/apk/release/" >&2
        exit 1
    fi
fi

if [[ ! -f "$APK_PATH" ]]; then
    echo "ERROR: Release APK not found at $APK_PATH" >&2
    exit 1
fi

APK_BYTES="$(wc -c < "$APK_PATH" | tr -d '[:space:]')"
APK_MIB="$(awk -v b="$APK_BYTES" 'BEGIN { printf "%.2f\n", b / (1024 * 1024) }')"
echo "==> Verifying Release APK: $APK_PATH (${APK_BYTES} bytes / ${APK_MIB} MiB; limit ${MAX_APK_MIB} MiB)"

if (( APK_BYTES > MAX_APK_BYTES )); then
    echo "ERROR: Release APK size ${APK_BYTES} bytes (${APK_MIB} MiB) exceeds ${MAX_APK_MIB} MiB ceiling (${MAX_APK_BYTES} bytes)" >&2
    exit 1
fi

if command -v java >/dev/null 2>&1; then
    JAVA_BIN="$(command -v java)"
elif [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
    JAVA_BIN="${JAVA_HOME}/bin/java"
else
    echo "ERROR: java runtime not found in PATH or JAVA_HOME" >&2
    exit 1
fi

TMP_JAVA="$(mktemp "${TMPDIR:-/tmp}/VerifyReleaseApkXXXXXX.java")"
cleanup() {
    rm -f "$TMP_JAVA"
}
trap cleanup EXIT

cat > "$TMP_JAVA" <<'JAVA'
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class VerifyReleaseApk {
    private static final Pattern ALLOWED_SO = Pattern.compile("^lib/arm64-v8a/[^/]+\\.so$");
    private static final String[] REQUIRED_SOS = {
        "lib/arm64-v8a/libduoime_rime.so",
        "lib/arm64-v8a/libonnxruntime.so",
        "lib/arm64-v8a/libonnxruntime4j_jni.so"
    };
    private static final long PAGE_16KB = 16384L;

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            fail("Expected single APK path argument");
        }
        String apkPath = args[0];
        Map<String, Long> foundSos = new HashMap<>();

        try (ZipFile zf = new ZipFile(apkPath)) {
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.endsWith("/")) {
                    continue;
                }
                if (name.toLowerCase(Locale.ROOT).endsWith(".onnx")) {
                    fail("Forbidden bundled ONNX weight found in Release APK: " + name);
                }
                if (name.startsWith("assets/duoime/handwriting/") || name.startsWith("assets/duoime/voice/")) {
                    fail("Forbidden bundled DuoIME model asset found in Release APK: " + name);
                }
                if (name.startsWith("lib/") || name.endsWith(".so")) {
                    if (!ALLOWED_SO.matcher(name).matches()) {
                        fail("Native library outside lib/arm64-v8a/ found in Release APK: " + name);
                    }
                    if (entry.getMethod() != ZipEntry.STORED) {
                        fail("Native library " + name + " must be stored uncompressed (ZIP_STORED) for 16 KB alignment");
                    }
                    byte[] raw;
                    try (InputStream is = zf.getInputStream(entry)) {
                        raw = is.readAllBytes();
                    }
                    verifyElf16Kb(raw, name);
                    foundSos.put(name, entry.getSize() >= 0 ? entry.getSize() : (long) raw.length);
                }
            }
        }

        verifyZip16KbOffsets(apkPath, foundSos.keySet());

        for (String req : REQUIRED_SOS) {
            if (!foundSos.containsKey(req)) {
                fail("Expected arm64-v8a native library missing from Release APK: " + req);
            }
        }

        List<Map.Entry<String, Long>> sorted = new ArrayList<>(foundSos.entrySet());
        sorted.sort(Comparator.comparing(Map.Entry::getKey));
        System.out.printf(
            Locale.ROOT,
            "==> Packaged arm64-v8a native libraries (%d, all 16 KB ELF + ZIP aligned):%n",
            sorted.size()
        );
        for (Map.Entry<String, Long> item : sorted) {
            double mib = item.getValue() / (1024.0 * 1024.0);
            System.out.printf(Locale.ROOT, "    - %s (%d bytes / %.2f MiB)%n", item.getKey(), item.getValue(), mib);
        }
        System.out.println("==> Release APK hygiene verification PASSED (arm64-v8a only, 0 bundled .onnx weights, 16 KB aligned).");
    }

    private static void verifyElf16Kb(byte[] raw, String label) {
        if (raw.length < 64 || raw[0] != 0x7f || raw[1] != 'E' || raw[2] != 'L' || raw[3] != 'F') {
            fail(label + " is not a valid ELF shared object");
        }
        int eiClass = raw[4] & 0xff;
        int eiData = raw[5] & 0xff;
        ByteOrder order = (eiData == 1) ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
        ByteBuffer buf = ByteBuffer.wrap(raw).order(order);

        int loadCount = 0;
        if (eiClass == 2) {
            long ePhoff = buf.getLong(32);
            int ePhentsize = buf.getShort(54) & 0xffff;
            int ePhnum = buf.getShort(56) & 0xffff;
            for (int i = 0; i < ePhnum; i++) {
                int off = Math.toIntExact(ePhoff + (long) i * ePhentsize);
                int pType = buf.getInt(off);
                if (pType == 1) { // PT_LOAD
                    long pOffset = buf.getLong(off + 8);
                    long pVaddr = buf.getLong(off + 16);
                    long pAlign = buf.getLong(off + 48);
                    checkLoadSegment(label, loadCount++, pOffset, pVaddr, pAlign);
                }
            }
        } else if (eiClass == 1) {
            long ePhoff = Integer.toUnsignedLong(buf.getInt(28));
            int ePhentsize = buf.getShort(42) & 0xffff;
            int ePhnum = buf.getShort(44) & 0xffff;
            for (int i = 0; i < ePhnum; i++) {
                int off = Math.toIntExact(ePhoff + (long) i * ePhentsize);
                int pType = buf.getInt(off);
                if (pType == 1) { // PT_LOAD
                    long pOffset = Integer.toUnsignedLong(buf.getInt(off + 4));
                    long pVaddr = Integer.toUnsignedLong(buf.getInt(off + 8));
                    long pAlign = Integer.toUnsignedLong(buf.getInt(off + 28));
                    checkLoadSegment(label, loadCount++, pOffset, pVaddr, pAlign);
                }
            }
        } else {
            fail(label + " has unsupported ELF class " + eiClass);
        }

        if (loadCount == 0) {
            fail(label + " has no PT_LOAD segments");
        }
    }

    private static void checkLoadSegment(String label, int idx, long pOffset, long pVaddr, long pAlign) {
        if (Long.compareUnsigned(pAlign, PAGE_16KB) < 0 || Long.remainderUnsigned(pAlign, PAGE_16KB) != 0L) {
            fail(label + " PT_LOAD[" + idx + "] p_align=0x" + Long.toHexString(pAlign) + " < 0x4000 (16 KB)");
        }
        if (Long.remainderUnsigned(pOffset, PAGE_16KB) != Long.remainderUnsigned(pVaddr, PAGE_16KB)
            || Long.remainderUnsigned(pOffset, pAlign) != Long.remainderUnsigned(pVaddr, pAlign)) {
            fail(
                label + " PT_LOAD[" + idx + "] incongruent offset/vaddr "
                    + "(p_offset=0x" + Long.toHexString(pOffset)
                    + ", p_vaddr=0x" + Long.toHexString(pVaddr)
                    + ", p_align=0x" + Long.toHexString(pAlign) + ")"
            );
        }
    }

    private static void verifyZip16KbOffsets(String apkPath, Set<String> soNames) throws IOException {
        if (soNames.isEmpty()) {
            return;
        }
        try (RandomAccessFile raf = new RandomAccessFile(apkPath, "r")) {
            long fileLen = raf.length();
            int scanSize = (int) Math.min(fileLen, 65557L);
            byte[] tail = new byte[scanSize];
            raf.seek(fileLen - scanSize);
            raf.readFully(tail);

            int eocdPos = -1;
            for (int i = scanSize - 22; i >= 0; i--) {
                if (tail[i] == 0x50 && tail[i + 1] == 0x4b && tail[i + 2] == 0x05 && tail[i + 3] == 0x06) {
                    int commentLen = (tail[i + 20] & 0xff) | ((tail[i + 21] & 0xff) << 8);
                    if (i + 22 + commentLen == scanSize) {
                        eocdPos = i;
                        break;
                    }
                }
            }
            if (eocdPos < 0) {
                fail("Invalid APK ZIP: End of Central Directory record not found");
            }

            ByteBuffer eocd = ByteBuffer.wrap(tail, eocdPos, 22).slice().order(ByteOrder.LITTLE_ENDIAN);
            long cdSize = Integer.toUnsignedLong(eocd.getInt(12));
            long cdOffset = Integer.toUnsignedLong(eocd.getInt(16));

            byte[] cdBytes = new byte[Math.toIntExact(cdSize)];
            raf.seek(cdOffset);
            raf.readFully(cdBytes);
            ByteBuffer cd = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN);

            Set<String> verified = new HashSet<>();
            int pos = 0;
            byte[] localHdr = new byte[30];
            while (pos < cdBytes.length) {
                if (cd.getInt(pos) != 0x02014b50) {
                    fail("Invalid ZIP Central Directory header at offset " + pos);
                }
                int fnameLen = cd.getShort(pos + 28) & 0xffff;
                int extraLen = cd.getShort(pos + 30) & 0xffff;
                int commentLen = cd.getShort(pos + 32) & 0xffff;
                long localHeaderOffset = Integer.toUnsignedLong(cd.getInt(pos + 42));
                String name = new String(cdBytes, pos + 46, fnameLen, StandardCharsets.UTF_8);

                if (soNames.contains(name)) {
                    raf.seek(localHeaderOffset);
                    raf.readFully(localHdr);
                    ByteBuffer lh = ByteBuffer.wrap(localHdr).order(ByteOrder.LITTLE_ENDIAN);
                    if (lh.getInt(0) != 0x04034b50) {
                        fail("Invalid ZIP local file header for " + name);
                    }
                    int localFnameLen = lh.getShort(26) & 0xffff;
                    int localExtraLen = lh.getShort(28) & 0xffff;
                    long dataOffset = localHeaderOffset + 30L + localFnameLen + localExtraLen;
                    if (dataOffset % PAGE_16KB != 0L) {
                        fail(
                            "Native library " + name + " data offset " + dataOffset
                                + " (mod 16384 = " + (dataOffset % PAGE_16KB) + ") is not 16 KB aligned"
                        );
                    }
                    verified.add(name);
                }
                pos += 46 + fnameLen + extraLen + commentLen;
            }

            if (verified.size() != soNames.size()) {
                fail("Failed to verify ZIP data offsets for all native libraries");
            }
        }
    }

    private static void fail(String message) {
        System.err.println("ERROR: " + message);
        System.exit(1);
    }
}
JAVA

"$JAVA_BIN" --source 17 "$TMP_JAVA" "$APK_PATH"
