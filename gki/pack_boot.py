#!/usr/bin/env python3
"""Put a new kernel into a stock boot partition image (boot header v4, no ramdisk).

Everything else stays byte for byte: the header but for kernel_size, the GKI signature blob
that follows the kernel, the vbmeta blob and the AVB footer. The signature and vbmeta move
behind the new kernel and the footer's original_image_size / vbmeta_offset follow them, as
magiskboot does. Their hashes no longer match; the Y700's bootloader is unlocked, so libavb
allows the error and loads the whole partition.

    pack_boot.py --stock boot_b.img --kernel Image --out cam-gki.img
"""

import argparse
import struct
import sys

PAGE = 4096
FOOTER_SIZE = 64


class PackError(Exception):
    pass


def _pad(n):
    return (n + PAGE - 1) // PAGE * PAGE


def pack(stock: bytes, kernel: bytes) -> bytes:
    if stock[:8] != b"ANDROID!":
        raise PackError("not an Android boot image")
    kernel_size, ramdisk_size = struct.unpack_from("<II", stock, 8)
    (header_version,) = struct.unpack_from("<I", stock, 40)
    if header_version != 4:
        raise PackError(f"boot header v{header_version}, expected v4")
    if ramdisk_size != 0:
        raise PackError("boot has a ramdisk; expected a kernel-only GKI boot")

    footer = stock[-FOOTER_SIZE:]
    if footer[:4] != b"AVBf":
        raise PackError("no AVB footer at the end of the partition")
    major, minor, image_size, vbmeta_off, vbmeta_size = struct.unpack(">IIQQQ", footer[4:36])

    old_end = PAGE + _pad(kernel_size)
    if image_size < old_end:
        raise PackError("AVB footer image size is smaller than header + kernel")
    trailer = stock[old_end:image_size]
    vbmeta = stock[vbmeta_off : vbmeta_off + vbmeta_size]

    header = bytearray(stock[:PAGE])
    struct.pack_into("<I", header, 8, len(kernel))
    body = bytes(header) + kernel + b"\0" * (_pad(len(kernel)) - len(kernel)) + trailer
    new_vbmeta_off = len(body) + (vbmeta_off - image_size)
    if new_vbmeta_off + vbmeta_size > len(stock) - FOOTER_SIZE:
        raise PackError(
            f"kernel of {len(kernel)} bytes does not fit in a {len(stock)} byte partition"
        )

    out = bytearray(len(stock))
    out[: len(body)] = body
    out[new_vbmeta_off : new_vbmeta_off + vbmeta_size] = vbmeta
    new_footer = bytearray(footer)
    struct.pack_into(">IIQQQ", new_footer, 4, major, minor, len(body), new_vbmeta_off, vbmeta_size)
    out[-FOOTER_SIZE:] = new_footer
    return bytes(out)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--stock", required=True)
    p.add_argument("--kernel", required=True)
    p.add_argument("--out", required=True)
    a = p.parse_args(argv)
    with open(a.stock, "rb") as f:
        stock = f.read()
    with open(a.kernel, "rb") as f:
        kernel = f.read()
    try:
        out = pack(stock, kernel)
    except PackError as e:
        sys.exit(f"pack_boot: {e}")
    with open(a.out, "wb") as f:
        f.write(out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
