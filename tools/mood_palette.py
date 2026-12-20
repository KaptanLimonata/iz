# -*- coding: utf-8 -*-
"""Renders candidate mood spectra (valence x arousal -> colour) for the palette decision."""
import math, colorsys
from PIL import Image, ImageDraw, ImageFont

def lerp(a, b, t): return a + (b - a) * t

# Design A: hue follows the circumplex angle, saturation = intensity, value brightens with arousal.
ANCHORS_A = [(90, 15), (45, 40), (0, 80), (-45, 160), (-90, 195), (-135, 235), (-180, 275), (-225, 330), (-270, 375)]
def hue_a(angle_deg):
    a = angle_deg
    while a > 90: a -= 360
    while a <= -270: a += 360
    for (a0, h0), (a1, h1) in zip(ANCHORS_A, ANCHORS_A[1:]):
        if a1 <= a <= a0:
            t = (a0 - a) / (a0 - a1)
            return (h0 + (h1 - h0) * t) % 360
    return 15
def color_a(x, y):
    r = min(1.0, math.hypot(x, y))
    ang = math.degrees(math.atan2(y, x)) if r > 1e-6 else 0
    h = hue_a(ang) / 360.0
    s = 0.12 + 0.88 * r
    v = 0.72 + 0.28 * ((y + 1) / 2)
    return colorsys.hsv_to_rgb(h, s, v)

# Design B: research-led (Valdez & Mehrabian): brightness <- valence, saturation <- arousal, warm/cool <- arousal.
def color_b(x, y):
    v = 0.30 + 0.70 * ((x + 1) / 2)
    s = 0.15 + 0.80 * ((y + 1) / 2)
    h = lerp(215, 32, (y + 1) / 2) / 360.0
    return colorsys.hsv_to_rgb(h, s, v)

# Design C: hue <- valence (red -> amber -> green), value <- arousal.
def color_c(x, y):
    h = lerp(0, 135, (x + 1) / 2) / 360.0
    s = 0.85
    v = 0.40 + 0.60 * ((y + 1) / 2)
    return colorsys.hsv_to_rgb(h, s, v)

def render(fn, size=280):
    im = Image.new("RGB", (size, size))
    px = im.load()
    for j in range(size):
        for i in range(size):
            x = (i / (size - 1)) * 2 - 1
            y = 1 - (j / (size - 1)) * 2
            r, g, b = fn(x, y)
            px[i, j] = (int(r * 255), int(g * 255), int(b * 255))
    return im

def font(sz):
    for f in ["C:/Windows/Fonts/segoeui.ttf", "C:/Windows/Fonts/arial.ttf"]:
        try: return ImageFont.truetype(f, sz)
        except Exception: pass
    return ImageFont.load_default()

W, H = 1180, 520
sheet = Image.new("RGB", (W, H), (12, 15, 21))
d = ImageDraw.Draw(sheet)
F = font(20); Fs = font(15); Fb = font(24)
designs = [("A · Çember", "ton = duygu açısı, doygunluk = şiddet", color_a), ("B · Işık", "parlaklık = valans, doygunluk = uyarılma", color_b), ("C · Trafik", "ton = valans, parlaklık = uyarılma", color_c)]
for k, (name, sub, fn) in enumerate(designs):
    ox = 40 + k * 380; oy = 90
    sheet.paste(render(fn), (ox, oy))
    d.text((ox, 30), name, fill=(232, 234, 240), font=Fb)
    d.text((ox, 60), sub, fill=(138, 145, 163), font=Fs)
    d.text((ox + 140 - 30, oy - 18), "enerjik", fill=(138, 145, 163), font=Fs)
    d.text((ox + 140 - 28, oy + 284), "durgun", fill=(138, 145, 163), font=Fs)
    d.text((ox - 38, oy + 132), "kötü", fill=(138, 145, 163), font=Fs)
    d.text((ox + 286, oy + 132), "iyi", fill=(138, 145, 163), font=Fs)
    # quadrant hints
    hints = [("gergin", 10, 10), ("coşkulu", 200, 10), ("bitkin", 18, 250), ("dingin", 205, 250)]
    for t, hx, hy in hints:
        d.text((ox + hx, oy + hy), t, fill=(12, 15, 21), font=Fs)
    # sample dots: two measurements of a day
    for (x, y, lab, dx) in [(-0.3, 0.55, "sabah", -62), (0.5, -0.4, "akşam", 8)]:
        i = int((x + 1) / 2 * 279); j = int((1 - y) / 2 * 279)
        d.ellipse((ox + i - 7, oy + j - 7, ox + i + 7, oy + j + 7), outline=(255, 255, 255), width=2)
        d.text((ox + i + dx, oy + j - 9), lab, fill=(255, 255, 255), font=Fs)
d.text((40, 420), "Her karede aynı iki örnek nokta işaretli: sabah (−0.3, +0.55) ve akşam (+0.5, −0.4). Eksenler: yatay valans (kötü→iyi), dikey uyarılma (durgun→enerjik).", fill=(138, 145, 163), font=Fs)
d.text((40, 445), "Uygulamada eksen yazıları ve köşe ipuçları görünmez; yalnızca renk alanı ve seçtiğin nokta görünür (sayı veya koordinat gösterilmez).", fill=(138, 145, 163), font=Fs)
d.text((40, 470), "Öneri: A. Dört duygu bölgesi ayrı ton ailesi olduğundan geçmiş şeridi okunaklı kalır; merkez gri = nötr.", fill=(180, 160, 255), font=Fs)
sheet.save("design/mood_palettes.png")
print("ok")
