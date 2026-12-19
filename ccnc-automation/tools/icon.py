"""Draws ccNC Automation's 90 x 90 launcher icon (our own line art, in ccNC's icon grey): a trigger (a ring with a
bolt) feeding two steps. Writes src/main/res/drawable-nodpi/ic_launcher.png. Standard library only.
Run: python3 -I tools/icon.py"""
import math, os, struct, zlib

W = H = 90
SS = 4                     # supersampling per axis
RGB = (209, 209, 209)
SW = 3.2                   # stroke width

def seg(px, py, ax, ay, bx, by):
    dx, dy = bx - ax, by - ay
    t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)))
    return math.hypot(px - ax - t * dx, py - ay - t * dy)

def rrect(px, py, x0, y0, x1, y1, r):
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    hx, hy = (x1 - x0) / 2 - r, (y1 - y0) / 2 - r
    qx, qy = abs(px - cx) - hx, abs(py - cy) - hy
    out = math.hypot(max(qx, 0), max(qy, 0)) + min(max(qx, qy), 0) - r
    return abs(out)

def covered(px, py):
    d = []
    d.append(abs(math.hypot(px - 24, py - 27) - 13))                 # trigger ring
    for a, b in (((27, 18), (20, 28)), ((20, 28), (28, 27)), ((28, 27), (21, 36))):   # bolt
        d.append(seg(px, py, *a, *b))
    d.append(rrect(px, py, 46, 16, 78, 38, 7))                        # step 1
    d.append(rrect(px, py, 46, 52, 78, 74, 7))                        # step 2
    d.append(seg(px, py, 37, 27, 46, 27))                             # ring -> step 1
    d.append(seg(px, py, 24, 40, 24, 63))                             # ring down
    d.append(seg(px, py, 24, 63, 46, 63))                             # -> step 2
    for y in (27, 63):                                                # step lines
        d.append(seg(px, py, 54, y, 70, y))
    return min(d) <= SW / 2

rows = []
for y in range(H):
    line = bytearray([0])
    for x in range(W):
        n = sum(covered(x + (i + .5) / SS, y + (j + .5) / SS) for i in range(SS) for j in range(SS))
        a = round(255 * n / (SS * SS))
        line += bytes(RGB) + bytes([a])
    rows.append(bytes(line))

def chunk(t, d): return struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
png = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', W, H, 8, 6, 0, 0, 0)) \
    + chunk(b'IDAT', zlib.compress(b''.join(rows), 9)) + chunk(b'IEND', b'')
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'res', 'drawable-nodpi', 'ic_launcher.png')
os.makedirs(os.path.dirname(out), exist_ok=True)
open(out, 'wb').write(png)
print(out)
