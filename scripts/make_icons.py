#!/usr/bin/env python3
"""Generates every Métrologie icon from one geometry (assets/icon/README.md). Axis-aligned rectangles on a 108 x 108 grid
(Android adaptive-icon grid; the 66 x 66 centre is the safe zone). Run from the repo root: python3 scripts/make_icons.py"""
import struct, zlib, os

BG = "#0B3C5D"       # deep blue
INK = "#FFFFFF"
ACCENT = "#E69F00"   # Okabe-Ito amber, same as the in-app 'next' colour
# (x, y, w, h, colour, opacity)
SHAPES = [
    (28, 28, 52, 10, INK, 1.0),       # beam
    (28, 28, 10, 52, INK, 1.0),       # fixed jaw
    (60, 28, 10, 52, ACCENT, 1.0),    # sliding jaw
    (56, 28, 18, 14, ACCENT, 1.0),    # slider block
    (42, 56, 14, 24, INK, 0.45),      # the part being measured
    (42, 38, 1.6, 5, INK, 1.0), (47, 38, 1.6, 5, INK, 1.0), (52, 38, 1.6, 5, INK, 1.0),  # scale ticks
]
def num(v): return ("%g" % v)

def svg(full, mono=False):
    s = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="512" height="512">']
    s.append('<title>Métrologie</title>')
    if full: s.append(f'<rect width="108" height="108" rx="24" fill="{BG}"/>')
    for x, y, w, h, c, o in SHAPES:
        fill = "#000000" if mono else c
        op = "" if o == 1.0 else f' fill-opacity="{o}"'
        s.append(f'<rect x="{num(x)}" y="{num(y)}" width="{num(w)}" height="{num(h)}" fill="{fill}"{op}/>')
    s.append('</svg>')
    return "\n".join(s) + "\n"

def vector(mono):
    out = ['<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">']
    for x, y, w, h, c, o in SHAPES:
        col = "#FF000000" if mono else "#FF" + c[1:]
        a = f'\n        android:fillAlpha="{o}"' if o != 1.0 else ""
        out.append(f'    <path android:fillColor="{col}"{a}\n        android:pathData="M{num(x)},{num(y)}h{num(w)}v{num(h)}h-{num(w)}z"/>')
    out.append('</vector>')
    return "\n".join(out) + "\n"

def hexrgb(c): return tuple(int(c[i:i+2], 16) for i in (1, 3, 5))

def png(size, rounded=True, ss=4):
    k = size / 108.0
    rows = []
    for py in range(size):
        row = bytearray([0])
        for px in range(size):
            r = g = b = a = 0.0
            for sy in range(ss):
                for sx in range(ss):
                    x = (px + (sx + .5) / ss) / k; y = (py + (sy + .5) / ss) / k
                    inside = True
                    if rounded:
                        cx = min(max(x, 24), 84); cy = min(max(y, 24), 84)
                        inside = (x - cx) ** 2 + (y - cy) ** 2 <= 24 ** 2
                    if not inside: continue
                    cr, cg, cb = hexrgb(BG)
                    for sx0, sy0, w, h, c, o in SHAPES:
                        if sx0 <= x < sx0 + w and sy0 <= y < sy0 + h:
                            tr, tg, tb = hexrgb(c); cr = cr * (1 - o) + tr * o; cg = cg * (1 - o) + tg * o; cb = cb * (1 - o) + tb * o
                    r += cr; g += cg; b += cb; a += 1
            n = ss * ss
            row += bytes([round(r / a) if a else 0, round(g / a) if a else 0, round(b / a) if a else 0, round(255 * a / n)])
        rows.append(bytes(row))
    def chunk(t, d): c = struct.pack(">I", len(d)) + t + d; return c + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(b"".join(rows), 9)) + chunk(b"IEND", b"")

def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "wb" if isinstance(data, bytes) else "w").write(data)

write("assets/icon/metrologie-icon.svg", svg(True))
write("assets/icon/metrologie-icon-foreground.svg", svg(False))
write("assets/icon/metrologie-icon-mono.svg", svg(False, mono=True))
for s in (512, 192, 48): write(f"assets/icon/png/metrologie-icon-{s}.png", png(s))
res = "app/src/main/res"
write(f"{res}/drawable/ic_launcher_foreground.xml", vector(False))
write(f"{res}/drawable/ic_launcher_monochrome.xml", vector(True))
write(f"{res}/drawable/ic_launcher_background.xml", f'<?xml version="1.0" encoding="utf-8"?>\n<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">\n    <solid android:color="#FF{BG[1:]}"/>\n</shape>\n')
adaptive = '<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n    <background android:drawable="@drawable/ic_launcher_background"/>\n    <foreground android:drawable="@drawable/ic_launcher_foreground"/>\n    <monochrome android:drawable="@drawable/ic_launcher_monochrome"/>\n</adaptive-icon>\n'
write(f"{res}/mipmap-anydpi/ic_launcher.xml", adaptive)
write(f"{res}/mipmap-anydpi/ic_launcher_round.xml", adaptive)
