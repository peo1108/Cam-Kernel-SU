#!/bin/bash
# Build Cam's GKI kernel for one device and ROM (gki/targets.json), in WSL or CI.
#
#   bash gki/build.sh <target> [--fixed] [--no-ksu] [--sync-only] [--image-only]
#
#   --fixed       the second variant: Google's later patches (the target's "fixes" series) applied to
#                 the stock tree; writes gkifix-* and cam-gkifix-* instead of gki-* and cam-gki-*
#   --no-ksu      build the untouched Google tree (checks the toolchain reproduces the stock Image)
#   --sync-only   only sync the tree
#   --image-only  build, check and write the release files (gki[fix]-<target>-<ver>.Image.xz + .json),
#                 do not pack a boot image (CI has no stock boot partition)
#
# Environment:
#   WORK  kernel trees (default ~/gki-build), one per target
#   OUT   results (default <repo>/gki/out); the stock boot partition is read from
#         $OUT/<target>-stock/boot_b.img
#   JOBS  bazel --jobs (default nproc)
#   SKIP_SYNC=1  reuse the synced tree as it is
set -euo pipefail

SRC="$(cd "$(dirname "$0")/.." && pwd)"
TARGETS="$SRC/gki/targets.json"
TARGET="${1:?usage: gki/build.sh <target> [--fixed] [--no-ksu] [--sync-only] [--image-only]}"
shift
NO_KSU=0 SYNC_ONLY=0 IMAGE_ONLY=0 FIXED=0
for arg in "$@"; do
  case "$arg" in
    --no-ksu) NO_KSU=1 ;;
    --sync-only) SYNC_ONLY=1 ;;
    --image-only) IMAGE_ONLY=1 ;;
    --fixed) FIXED=1 ;;
    *) echo "unknown option $arg" >&2; exit 2 ;;
  esac
done

field() {
  python3 - "$TARGETS" "${2:-$TARGET}" "$1" <<'PY'
import json, sys
path, target, key = sys.argv[1:]
for t in json.load(open(path))["targets"]:
    if t["id"] == target:
        print(t.get(key, ""))
        sys.exit(0)
sys.exit(f"unknown target {target}; see gki/targets.json")
PY
}

# A ROM whose kernel is byte for byte another target's (same_kernel_as) gets its files from
# that target's build: the kernel is built once.
BASE_TARGET=$(field same_kernel_as)
if [ -n "$BASE_TARGET" ]; then
  echo "$TARGET has the kernel of $BASE_TARGET: run gki/build.sh $BASE_TARGET, which writes both"
  exit 2
fi
SHARERS=$(python3 - "$TARGETS" "$TARGET" <<'PY'
import json, sys
path, target = sys.argv[1:]
ts = json.load(open(path))["targets"]
base = next(t for t in ts if t["id"] == target)
for t in ts:
    if t.get("same_kernel_as") == target:
        for k in ("model", "release", "version", "stock_kernel_sha256"):
            if t[k] != base[k]:
                sys.exit(f"{t['id']}: {k} differs from {target}, so it cannot share its kernel")
        print(t["id"])
PY
)

VARIANT=standard PREFIX=gki FIXES_DIR="" FIXES_BETA=false
if [ "$FIXED" = 1 ]; then
  [ "$NO_KSU" = 0 ] || { echo "--fixed and --no-ksu do not go together" >&2; exit 2; }
  read -r FIXES_DIR FIXES_BETA < <(python3 - "$TARGETS" "$TARGET" <<'PY'
import json, sys
path, target = sys.argv[1:]
fixes = next(t for t in json.load(open(path))["targets"] if t["id"] == target).get("fixes")
print(f"{fixes['dir']} {json.dumps(fixes['beta'])}" if fixes else "")
PY
) || true
  [ -n "$FIXES_DIR" ] || { echo "$TARGET has no fixes in gki/targets.json" >&2; exit 2; }
  VARIANT=fixed PREFIX=gkifix
fi

WORK="${WORK:-$HOME/gki-build}"
OUT="${OUT:-$SRC/gki/out}"
JOBS="${JOBS:-$(nproc)}"
TREE="$WORK/$TARGET"
MANIFEST_BRANCH=$(field manifest_branch)
VERSION=$(field version)
log() { printf '\n== %s\n' "$*"; }

command -v repo >/dev/null || {
  mkdir -p "$HOME/bin"
  curl -sSL https://storage.googleapis.com/git-repo-downloads/repo > "$HOME/bin/repo"
  chmod +x "$HOME/bin/repo"
  export PATH="$HOME/bin:$PATH"
}

log "sync $TARGET ($MANIFEST_BRANCH, pinned manifest) -> $TREE"
mkdir -p "$TREE"
cd "$TREE"
if [ ! -d .repo/manifests ]; then
  repo init -q --depth=1 -u https://android.googlesource.com/kernel/manifest -b "$MANIFEST_BRANCH" </dev/null
fi
cp "$SRC/$(field manifest)" ".repo/manifests/cam-$TARGET.xml"
repo init -q -m "cam-$TARGET.xml" </dev/null
for i in 1 2 3 4; do
  [ "${SKIP_SYNC:-0}" = 1 ] && break
  repo sync -q -c -j8 --no-tags --force-sync && break
  [ "$i" = 4 ] && { echo "repo sync failed"; exit 1; }
  echo "repo sync failed, retry $i"; sleep 20
done
# undo what an earlier build changed, so --no-ksu really builds Google's tree
# show again what the build before hid (drivers/Makefile, the files a fixes series touches)
git -C common ls-files -v | sed -n 's/^h //p' | git -C common update-index --no-assume-unchanged --stdin
git -C common checkout -q -- . && git -C common clean -qfd
echo "common at $(git -C common rev-parse --short=12 HEAD)"
[ "$SYNC_ONLY" = 1 ] && exit 0

if [ "$NO_KSU" = 0 ]; then
  log "Cam kernel sources"
  # Build what is committed: the version and source id describe HEAD, like the LKM build.
  # A bare clone keeps WSL git away from the Windows checkout's line endings and junctions.
  BARE="$WORK/cam-src.git"
  rm -rf "$BARE"
  git clone -q --bare --no-local "$SRC" "$BARE"
  KSU_GIT_VERSION=$(git -C "$BARE" rev-list --count HEAD)
  KSU_SOURCE_ID=$(git -C "$BARE" ls-tree --full-tree -r HEAD -- kernel uapi | grep -v 'kernel/tests/' | git -C "$BARE" hash-object --stdin)
  if [ "$FIXED" = 1 ]; then
    # "+<6 hex>" tells the fixed kernel from the plain one (camd gki status) and one series from
    # the next; the field holds 47 characters (uapi/supercall.h)
    PATCH_ID=$(git -C "$BARE" ls-tree HEAD "$FIXES_DIR/" | grep '\.patch$' | git -C "$BARE" hash-object --stdin | cut -c1-6)
    KSU_SOURCE_ID="$KSU_SOURCE_ID+$PATCH_ID"
  fi
  KSU_DIR=common/drivers/kernelsu
  rm -rf "$KSU_DIR"
  mkdir -p "$KSU_DIR"
  git -C "$BARE" archive HEAD kernel uapi | tar -x -C "$KSU_DIR" --strip-components=0
  # flatten: kernel/* -> kernelsu/, uapi/ -> kernelsu/include/uapi (a symlink in git)
  (cd "$KSU_DIR" && cp -R kernel/. . && rm -rf kernel tests include/uapi && mv uapi include/uapi)
  cat > "$KSU_DIR/gki_version.mk" <<EOF
# written by gki/build.sh: Bazel's sandbox has no .git
CONFIG_KSU := y
KSU_GIT_VERSION := $KSU_GIT_VERSION
KSU_GIT_VERSION_VALID := 1
KSU_SOURCE_ID := $KSU_SOURCE_ID
EOF
  # obj-y and no Kconfig entry: the kernel's config (/proc/config.gz) stays the stock one
  printf '\nobj-y += kernelsu/\n' >> common/drivers/Makefile
  # Kleaf appends -dirty when tracked files differ from HEAD (git status -uno): hide the edit
  # from git so the release string stays the stock one (kernelsu/ is untracked)
  git -C common update-index --assume-unchanged drivers/Makefile
  echo "Cam version $((30000 + KSU_GIT_VERSION)), source id $KSU_SOURCE_ID"
fi

if [ "$FIXED" = 1 ]; then
  log "patches of $FIXES_DIR"
  FIXES="$WORK/fixes-$TARGET"
  rm -rf "$FIXES"
  mkdir -p "$FIXES"
  git -C "$BARE" archive HEAD "$FIXES_DIR" | tar -x -C "$FIXES"
  for p in "$FIXES/$FIXES_DIR"/*.patch; do
    git -C common apply "$p" || { echo "does not apply: ${p##*/}"; exit 1; }
  done
  # hidden from git like drivers/Makefile: the release string must not end in -dirty
  git -C common diff --name-only | (cd common && xargs git update-index --assume-unchanged --)
  echo "$(find "$FIXES/$FIXES_DIR" -name '*.patch' | wc -l) patches applied"
fi

log "build (jobs $JOBS)"
rm -rf dist
# BUILD_NUMBER gives the -ab<bid> of the release string; the timestamp is the stock build's
export BUILD_NUMBER
BUILD_NUMBER=$(field google_bid)
SOURCE_DATE_EPOCH=$(date -d "$(field build_timestamp)" +%s)
export SOURCE_DATE_EPOCH
# --config=stamp like Google's CI (android_ci); LTO and the rest come from gki_defconfig
tools/bazel run --config=stamp --jobs="$JOBS" //common:kernel_aarch64_dist -- --destdir="$TREE/dist"

log "module signing certificate"
# The build signs with a key it makes up; the stock GKI modules in system_dlkm are signed with
# Google's. Put Google's certificate (public, taken from the stock Image) where the build's
# sits, so they verify as on the stock kernel and module protection works unchanged.
python3 - dist/Image dist/System.map \
  bazel-out/k8-fastbuild/bin/common/kernel_aarch64/certs/signing_key.x509 \
  "$SRC/$(dirname "$(field manifest)")/module_cert.der" <<'PY'
import sys
image_path, map_path, ours_path, google_path = sys.argv[1:]
syms = {}
for line in open(map_path):
    addr, _, name = line.split()[:3]
    syms[name] = int(addr, 16)
off = syms["system_certificate_list"] - syms["_text"]
image = bytearray(open(image_path, "rb").read())
ours = open(ours_path, "rb").read()
google = open(google_path, "rb").read()
if len(ours) != len(google):
    sys.exit(f"certificate sizes differ: build {len(ours)}, Google {len(google)}")
if image[off:off + len(ours)] != ours:
    sys.exit("the build's certificate is not at system_certificate_list")
image[off:off + len(google)] = google
open(image_path, "wb").write(image)
print(f"Google's certificate at Image offset {off:#x}")
PY

log "check"
BANNER=$(grep -aoE 'Linux version [[:print:]]+UTC [0-9]{4}' dist/Image | head -1)
if [ "$BANNER" != "$VERSION" ]; then
  printf 'kernel version differs from the stock ROM\n  want: %s\n  got:  %s\n' "$VERSION" "$BANNER"
  exit 1
fi
echo "version matches the stock ROM"
# The ROM's kernel is Google's build (stock_kernel_sha256): its Image and vmlinux.symvers from
# ci.android.com are the reference, here and in CI, which has no copy of the device.
GOOGLE="$OUT/google-$(field google_bid)"
mkdir -p "$GOOGLE"
for f in Image vmlinux.symvers; do
  [ -s "$GOOGLE/$f" ] || curl -fsSL --retry 3 -o "$GOOGLE/$f" \
    "https://ci.android.com/builds/submitted/$(field google_bid)/kernel_aarch64/latest/raw/$f"
done
[ "$(sha256sum "$GOOGLE/Image" | cut -d' ' -f1)" = "$(field stock_kernel_sha256)" ] ||
  { echo "$GOOGLE/Image is not the ROM's kernel"; exit 1; }
common/scripts/extract-ikconfig "$GOOGLE/Image" > dist/ikconfig.stock
common/scripts/extract-ikconfig dist/Image > dist/ikconfig
diff -u dist/ikconfig.stock dist/ikconfig || { echo "kernel config differs from the stock ROM"; exit 1; }
echo "config matches the stock ROM"
cmp "$GOOGLE/vmlinux.symvers" dist/vmlinux.symvers || { echo "module CRCs differ from Google's build"; exit 1; }
echo "vmlinux.symvers matches Google's build"
if [ "$NO_KSU" = 1 ]; then
  if [ -f "$GOOGLE/Image" ]; then
    # only the 20-byte GNU build-id may differ: it hashes the build's own signing key
    DIFF=$( (cmp -l "$GOOGLE/Image" dist/Image || true) | wc -l)
    echo "Image differs from Google's in $DIFF bytes"
    [ "$DIFF" -le 20 ] || { echo "more than the build-id differs"; exit 1; }
  fi
  exit 0
fi
grep -aq "camd" dist/Image || { echo "Cam is missing from the Image"; exit 1; }
# the variant the kernel says it is has to be the one built
BUILT_ID=$(grep -aoE "${KSU_SOURCE_ID%%+*}(\+[0-9a-f]{6})?" dist/Image | sort -u) || true
[ "$BUILT_ID" = "$KSU_SOURCE_ID" ] || { echo "source id in the Image: $BUILT_ID, expected $KSU_SOURCE_ID"; exit 1; }
echo "source id $BUILT_ID ($VARIANT)"

log "release files"
# what the Manager downloads (camd gki install-kernel): the kernel and what it was built for,
# once per ROM that runs this kernel
KSU_VERSION=$((30000 + KSU_GIT_VERSION))
mkdir -p "$OUT"
xz -T0 -9 -c dist/Image > "$OUT/$PREFIX-$TARGET-$KSU_VERSION.Image.xz"
for T in $TARGET $SHARERS; do
  BASE="$OUT/$PREFIX-$T-$KSU_VERSION"
  [ "$T" = "$TARGET" ] || cp "$OUT/$PREFIX-$TARGET-$KSU_VERSION.Image.xz" "$BASE.Image.xz"
  python3 - "$TARGETS" "$T" dist/Image "$BASE.json" "$KSU_VERSION" "$KSU_SOURCE_ID" \
    "$VARIANT" "$FIXES_BETA" <<'PY'
import hashlib, json, sys
targets, target, image, out, ksu, source_id, variant, beta = sys.argv[1:]
t = next(t for t in json.load(open(targets))["targets"] if t["id"] == target)
# stock_kernel_sha256 lets other ROMs with this stock kernel take it (camd checks their boot)
info = {k: t[k] for k in ("model", "rom", "release", "version", "stock_boot_sha256", "stock_kernel_sha256")}
info.update(target=target, cam_version=int(ksu), source_id=source_id,
            kernel_sha256=hashlib.sha256(open(image, "rb").read()).hexdigest())
if variant != "standard":
    info.update(variant=variant, beta=json.loads(beta))
json.dump(info, open(out, "w"), indent=2)
PY
  ls -la "$BASE.Image.xz" "$BASE.json"
done
[ "$IMAGE_ONLY" = 1 ] && exit 0

log "pack"
# boot images for fastboot boot / camd gki flash, for each ROM whose stock boot is here
for T in $TARGET $SHARERS; do
  STOCK_BOOT="$OUT/$T-stock/boot_b.img"
  WANT=$(field stock_boot_sha256 "$T")
  if [ ! -f "$STOCK_BOOT" ]; then
    [ "$T" = "$TARGET" ] && { echo "missing $STOCK_BOOT (dd of the stock boot partition)"; exit 1; }
    echo "$T: no $STOCK_BOOT, not packed"
    continue
  fi
  [ "$(sha256sum "$STOCK_BOOT" | cut -d' ' -f1)" = "$WANT" ] ||
    { echo "$STOCK_BOOT is not the stock boot partition"; exit 1; }
  IMG="$OUT/cam-$PREFIX-$T-$KSU_VERSION.img"
  python3 "$SRC/gki/pack_boot.py" --stock "$STOCK_BOOT" --kernel dist/Image --out "$IMG"
  python3 - "$TARGETS" "$T" "$IMG" "$KSU_VERSION" "$KSU_SOURCE_ID" "$VARIANT" <<'PY'
import hashlib, json, sys
targets, target, img, ksu, source_id, variant = sys.argv[1:]
t = next(t for t in json.load(open(targets))["targets"] if t["id"] == target)
info = {k: t[k] for k in ("model", "rom", "release", "version", "stock_boot_sha256")}
info.update(target=target, cam_version=int(ksu), source_id=source_id, variant=variant,
            sha256=hashlib.sha256(open(img, "rb").read()).hexdigest())
json.dump(info, open(img + ".json", "w"), indent=2)
print(f"{img}\nsha256 {info['sha256']}")
PY
done
