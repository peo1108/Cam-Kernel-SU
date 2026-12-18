"""Writes userspace/camd/src/stock_init_boot/<target>.txt from a stock init_boot image.

    python -X utf8 gki/ramdisk_recipe.py <target id> <stock init_boot.img>

A Cam patched init_boot still holds every file of the stock ramdisk, but not the order and the
inode numbers of its cpio. The recipe is what is missing: the cpio headers of the stock ramdisk,
without file contents. With it camd rebuilds the stock image byte for byte from the patched one
(stock_init_boot.rs) and checks it against stock_init_boot_sha256.
"""
import hashlib
import json
import os
import struct
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "userspace", "camd", "src", "stock_init_boot")
LZ4_LEGACY = 0x184C2102
HEADER = 110


def ramdisk(image):
    """The unpacked ramdisk of a v4 init_boot (LZ4 legacy, as the ROMs ship it)."""
    import lz4.block  # only this tool needs it

    assert image[:8] == b"ANDROID!", "not an Android boot image"
    packed = image[4096:4096 + struct.unpack_from("<I", image, 12)[0]]
    assert struct.unpack_from("<I", packed)[0] == LZ4_LEGACY, "ramdisk is not LZ4 legacy"
    out, at = b"", 4
    while at < len(packed):
        size = struct.unpack_from("<I", packed, at)[0]
        out += lz4.block.decompress(packed[at + 4:at + 4 + size], uncompressed_size=8 << 20)
        at += 4 + size
    return out


def align(n):
    return (n + 3) & ~3


def recipe_lines(cpio):
    lines, at = [], 0
    while at < len(cpio):
        if cpio[at:at + 6] != b"070701":
            end = cpio.find(b"070701", at)
            end = len(cpio) if end < 0 else end
            assert not any(cpio[at:end]), "data between cpio entries"
            lines.append(f"pad {end - at}")
            at = end
            continue
        header = cpio[at:at + HEADER].decode()
        size, name_len = int(header[54:62], 16), int(header[94:102], 16)
        name = cpio[at + HEADER:at + HEADER + name_len - 1].decode()
        lines.append(f"{header} {name}")
        at = align(align(at + HEADER + name_len) + size)
    return lines


def main():
    target_id, path = sys.argv[1:]
    targets = json.load(open(os.path.join(HERE, "targets.json"), encoding="utf-8"))["targets"]
    target = next(t for t in targets if t["id"] == target_id)
    image = open(path, "rb").read()
    sha256 = hashlib.sha256(image).hexdigest()
    if sha256 != target["stock_init_boot_sha256"]:
        sys.exit(f"{path} is not the stock init_boot of {target_id} (sha256 {sha256})")
    head = [f"model {target['model']}", f"rom {target['rom']}", f"sha256 {sha256}"]
    out = os.path.join(OUT, f"{target_id}.txt")
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(head + recipe_lines(ramdisk(image))) + "\n")
    print(os.path.normpath(out))


if __name__ == "__main__":
    main()
