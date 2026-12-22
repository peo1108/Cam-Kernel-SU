#!/usr/bin/env bash
# Boots a GKI kernel in QEMU and works the code its fixes touch (scripts/qemu_gki_stress.c): freeing
# memory from many threads, Android's library loader, binder. A patch taken without the ones it
# needs shows here as a kernel warning: eight missing commits gave 48 on the tablet (row 114 of
# docs/CAM_CHANGES.md). There is no Android, no vendor module and the CPU is emulated: it proves
# nothing about speed, and a new series still goes on the tablet with `fastboot boot` first.
#
#   scripts/qemu_gki_stress.sh IMAGE [TIMEOUT_SECONDS]
#
# IMAGE: cam-gki[fix]-<target>-<version>.img, gki[fix]-*.Image.xz or a bare Image
# Run it in WSL, as root (mknod). Needs qemu-system-arm, gcc-aarch64-linux-gnu, cpio.
# Exit 0 only when every test finished without a wrong result and the kernel log has no complaint.
set -eu

IMAGE=$1
TIMEOUT=${2:-120}
HERE=$(cd "$(dirname "$0")" && pwd)

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
RD=$WORK/rd
mkdir -p "$RD/dev"

python3 -I - "$IMAGE" "$WORK/Image" <<'PY'
import lzma, struct, sys
data = open(sys.argv[1], 'rb').read()
if data[:6] == b'\xfd7zXZ\0':
    data = lzma.decompress(data)
if data[:8] == b'ANDROID!':  # page size 4096, kernel size at byte 8, kernel in the next page
    data = data[4096:4096 + struct.unpack_from('<I', data, 8)[0]]
assert data[56:60] == b'ARM\x64', 'not an arm64 kernel'
open(sys.argv[2], 'wb').write(data)
PY

aarch64-linux-gnu-gcc -static -O2 -pthread -o "$RD/init" "$HERE/qemu_gki_stress.c"
mknod "$RD/dev/console" c 5 1
mknod "$RD/dev/null" c 1 3
(cd "$RD" && find . | cpio -o -H newc --quiet >"$WORK/init.cpio")

LOG=$WORK/boot.log
timeout "$TIMEOUT" qemu-system-aarch64 -M virt,gic-version=3 -cpu max,pauth-impdef=on,sve=off \
    -accel tcg,thread=multi -smp 6 -m 2048 -nographic -no-reboot \
    -kernel "$WORK/Image" -initrd "$WORK/init.cpio" \
    -append "console=ttyAMA0 loglevel=5 panic=-1 rdinit=/init" >"$LOG" 2>&1 </dev/null || echo "qemu exit $?"

COMPLAINTS='Kernel panic|CFI failure|Unable to handle|Internal error|WARNING:|BUG:|rcu:.*stall|blocked for more than|Bad page'
grep -aoE 'GS .*' "$LOG" | tr -d '\r' | sort -u | cut -c1-200
# the same complaint once, with how often it came
grep -aE "$COMPLAINTS" "$LOG" | sed -E 's/^\[[^]]*\](\[[^]]*\])? ?//; s/CPU: [0-9]+ PID: [0-9]+ //' |
    tr -d '\r' | cut -c1-170 | sort | uniq -c | sort -rn | head -n 15

fail=
grep -aqE "$COMPLAINTS" "$LOG" && fail="the kernel complained"
grep -aqE 'GS .*wrong [1-9]' "$LOG" && fail="wrong results"
for part in 'loader done wrong 0' 'mem ops [0-9]+ wrong 0' 'binder ops [0-9]+ wrong 0' DONE; do
    grep -aqE "GS $part" "$LOG" || fail="${fail:-no \"$part\"}"
done
if [ -n "$fail" ]; then
    echo "FAIL: $fail"
    tail -n 15 "$LOG" | tr -d '\r' | cut -c1-160
    exit 1
fi
echo PASS
