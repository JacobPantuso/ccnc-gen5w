#!/usr/bin/env python3
"""Writes a small synthetic MnSoft image pack (the oem_std5_*.npkg layout, see Npkg.java) for the offline tests,
so dev.ccnc.naviskin.Npkg can be tested without firmware (image 0: a plain 9-patch button, 1: a sign, 2: a teal
icon, 3: a 9-patch button with a glyph): mkpack.py <out> [plain|nochrome|badzlib]."""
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
# 9-patch stretch data: u16 nx, u16 ny, then segment lengths (0x8000 = stretches): 12 | 16 stretch | 12, 9 | 2 | 9
stretch = struct.pack('<HHHHHHHH', 3, 3, 12, 0x8000 | 16, 12, 9, 0x8000 | 2, 9)
def bevel(w, h):  # a stock-looking button: dark vertical gradient, 6 px rounded corners, a soft shadow outside
    px = []
    for y in range(h):
        for x in range(w):
            dx = max(6 - x, x - (w - 7), 0); dy = max(6 - y, y - (h - 7), 0)
            inside = (dx * dx + dy * dy) <= 36 and 1 <= x < w - 1 and 1 <= y < h - 1
            g = 0x30 - y // 4
            px += [g, g, g + 3, 0xff] if inside else [0, 0, 0, 0x30]
    return px
grey_button = image(40, 20, 4, 1, bevel(40, 20), stretch)
glyph = bevel(40, 20)
for y in range(7, 13):
    for x in range(17, 23): glyph[(y * 40 + x) * 4: (y * 40 + x) * 4 + 3] = [0x60, 0x60, 0x64]
glyph_button = image(40, 20, 4, 1, glyph, stretch)
teal_icon = image(16, 16, 4, 0, fill(16, 16, 4, (0x10, 0xb8, 0xb0, 0xff)))
sign = image(24, 24, 3, 0, [c for i in range(24 * 24) for c in ((0xd0, 0x20, 0x20) if i % 2 else (0xf0, 0xf0, 0xf0))])
imgs = [grey_button, sign, teal_icon, glyph_button] if kind != 'nochrome' else [sign]
if kind == 'badzlib':
    b = bytearray(teal_icon); b[-6] ^= 0xff; imgs[2] = bytes(b)
open(sys.argv[1], 'wb').write(pack(imgs))
