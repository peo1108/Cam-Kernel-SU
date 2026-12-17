"""Tests for gki/pack_boot.py: python -X utf8 -m unittest discover -s gki -p 'test_*.py'"""

import struct
import unittest

import pack_boot

PAGE = 4096


def pad(n):
    return (n + PAGE - 1) // PAGE * PAGE


def make_boot(kernel, trailer=b"AVB0" + b"\x11" * (16384 - 4), part_size=1 << 20,
              vbmeta=b"VBMETA" + b"\x22" * 250, version=4):
    """A boot partition laid out like the Y700's boot_b: v4 header, kernel, GKI signature
    blob, vbmeta, zero padding, AVB footer in the last 64 bytes."""
    header = bytearray(PAGE)
    header[0:8] = b"ANDROID!"
    struct.pack_into("<II", header, 8, len(kernel), 0)
    struct.pack_into("<I", header, 20, 1584)
    struct.pack_into("<I", header, 40, version)
    body = bytes(header) + kernel + b"\0" * (pad(len(kernel)) - len(kernel)) + trailer
    image_size = len(body)
    vbmeta_off = image_size
    footer = b"AVBf" + struct.pack(">IIQQQ", 1, 0, image_size, vbmeta_off, len(vbmeta))
    footer += b"\0" * (64 - len(footer))
    out = bytearray(part_size)
    out[: len(body)] = body
    out[vbmeta_off : vbmeta_off + len(vbmeta)] = vbmeta
    out[-64:] = footer
    return bytes(out)


def read_footer(img):
    f = img[-64:]
    assert f[:4] == b"AVBf"
    return struct.unpack(">IIQQQ", f[4:36])


class PackBootTest(unittest.TestCase):
    def test_same_kernel_gives_same_image(self):
        stock = make_boot(b"K" * 10000)
        self.assertEqual(pack_boot.pack(stock, b"K" * 10000), stock)

    def test_replaces_kernel_and_size(self):
        stock = make_boot(b"K" * 10000)
        new = pack_boot.pack(stock, b"N" * 20000)
        self.assertEqual(len(new), len(stock))
        self.assertEqual(struct.unpack_from("<I", new, 8)[0], 20000)
        self.assertEqual(new[PAGE : PAGE + 20000], b"N" * 20000)
        self.assertEqual(new[:8], stock[:8])
        self.assertEqual(new[12:PAGE], stock[12:PAGE])

    def test_signature_moves_after_new_kernel(self):
        trailer = b"AVB0" + b"\x11" * (16384 - 4)
        stock = make_boot(b"K" * 10000, trailer=trailer)
        new = pack_boot.pack(stock, b"N" * 20000)
        start = PAGE + pad(20000)
        self.assertEqual(new[start : start + len(trailer)], trailer)

    def test_footer_and_vbmeta_follow_the_image(self):
        vbmeta = b"VBMETA" + b"\x22" * 250
        stock = make_boot(b"K" * 10000, vbmeta=vbmeta)
        new = pack_boot.pack(stock, b"N" * 20000)
        _, _, image_size, vbmeta_off, vbmeta_size = read_footer(new)
        self.assertEqual(image_size, PAGE + pad(20000) + 16384)
        self.assertEqual(vbmeta_off, image_size)
        self.assertEqual(vbmeta_size, len(vbmeta))
        self.assertEqual(new[vbmeta_off : vbmeta_off + vbmeta_size], vbmeta)
        self.assertEqual(new[-64:][:8], stock[-64:][:8])

    def test_refuses_kernel_overlapping_footer(self):
        stock = make_boot(b"K" * 10000, part_size=64 * 1024)
        with self.assertRaises(pack_boot.PackError):
            pack_boot.pack(stock, b"N" * (60 * 1024))

    def test_refuses_non_v4_header(self):
        stock = make_boot(b"K" * 10000, version=3)
        with self.assertRaises(pack_boot.PackError):
            pack_boot.pack(stock, b"N" * 100)

    def test_refuses_ramdisk_in_boot(self):
        stock = bytearray(make_boot(b"K" * 10000))
        struct.pack_into("<I", stock, 12, 4096)
        with self.assertRaises(pack_boot.PackError):
            pack_boot.pack(bytes(stock), b"N" * 100)

    def test_refuses_missing_footer(self):
        stock = bytearray(make_boot(b"K" * 10000))
        stock[-64:] = b"\0" * 64
        with self.assertRaises(pack_boot.PackError):
            pack_boot.pack(bytes(stock), b"N" * 100)


if __name__ == "__main__":
    unittest.main()
