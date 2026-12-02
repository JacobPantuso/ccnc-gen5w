#!/usr/bin/env python3
"""Writes a small synthetic MnSoft image pack (the oem_std5_*.npkg layout, see Npkg.java) for the offline tests,
so dev.ccnc.naviskin.Npkg can be tested without firmware: mkpack.py <out> [plain|nochrome|badzlib]."""
import struct, sys, zlib

def image(w, h, bpp, kind, px, stretch=b''):
    z = zlib.compress(bytes(px), 9)
    return struct.pack('<HHBBHI', w, h, kind, bpp, 0, len(z)) + stretch + z

def fill(w, h, bpp, rgba):
    return list(rgba[:bpp]) * (w * h)

def pack(images, scenes=b'RSNM0001' + bytes(range(256)) * 4):
    n = len(images)
    keys = b''.join(struct.pack('<IIIIII', 0x1000 + k, 7, 1, 0, 0, 0x5000 + k) for k in range(n))
    recs, off = b'', 32 + 36 * n
    for k, im in enumerate(images):
        recs += struct.pack('<III', 0x5000 + k, off, len(im)); off += len(im)
    rinm = b'RINM0001' + b'20250807' + bytes(12) + struct.pack('<I', n) + keys + recs + b''.join(images)
    hdr = b'PRNM' + struct.pack('<II', 1000, 2) + b'20250807'.ljust(20, b'\0')
    hdr += struct.pack('<III', 0x4bd448bb, 56, len(rinm)) + struct.pack('<III', 0x4bd47202, 56 + len(rinm), len(scenes))
    assert len(hdr) == 56
    return hdr + rinm + scenes

kind = sys.argv[2] if len(sys.argv) > 2 else 'plain'
grey_button = image(40, 20, 4, 1, fill(40, 20, 4, (0x2c, 0x2c, 0x30, 0xff)), struct.pack('<IIII', 1, 1, 10, 30))
teal_icon = image(16, 16, 4, 0, fill(16, 16, 4, (0x10, 0xb8, 0xb0, 0xff)))
sign = image(24, 24, 3, 0, [c for i in range(24 * 24) for c in ((0xd0, 0x20, 0x20) if i % 2 else (0xf0, 0xf0, 0xf0))])
imgs = [grey_button, sign, teal_icon] if kind != 'nochrome' else [sign]
if kind == 'badzlib':
    b = bytearray(teal_icon); b[-6] ^= 0xff; imgs[2] = bytes(b)
open(sys.argv[1], 'wb').write(pack(imgs))
