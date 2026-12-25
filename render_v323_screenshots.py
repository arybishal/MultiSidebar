#!/usr/bin/env python3
"""MultiSidebar v3.2.3 spec renders (sample data, not device capture).
Category name+URL entered once; inside a category, + asks only the
tab name, website locked to the category URL, separate login."""
import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

W, H = 900, 1600
BG = (250, 250, 248); INK = (23, 24, 28); MUT = (110, 112, 120)
INDIGO = (91, 91, 214); BORDER = (232, 232, 226); WHITE = (255, 255, 255)
SOFT = (235, 235, 251); FB = (24, 119, 242); TEAL = (14, 124, 134)
OUT = Path.home() / "workspace/multisidebar/screenshots"
B = "/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf"
R = "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"

def font(p, s):
    try: return ImageFont.truetype(p, s)
    except Exception:
        return ImageFont.truetype(
            "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if p == B
            else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", s)

def rr(d, box, r, fill=None, outline=None, width=2):
    d.rounded_rectangle(box, r, fill=fill, outline=outline, width=width)

def txt(d, xy, s, f, fill=INK):
    d.text(xy, s, font=f, fill=fill)

def icon(d, name, cx, cy, size, color, wdt=5):
    s = size / 24.0
    def X(u): return cx + (u - 12) * s
    def Y(u): return cy + (u - 12) * s
    def line(pts, close=False):
        p = [(X(a), Y(b)) for a, b in pts]
        if close: p.append(p[0])
        d.line(p, fill=color, width=wdt, joint="curve")
        for x, y in p: d.ellipse([x-wdt/2, y-wdt/2, x+wdt/2, y+wdt/2], fill=color)
    def circ(u, v, r, fill=False):
        box = [X(u-r), Y(v-r), X(u+r), Y(v+r)]
        if fill: d.ellipse(box, fill=color)
        else: d.ellipse(box, outline=color, width=wdt)
    if name == "home":
        line([(4,11),(12,4),(20,11)]); line([(6,9.5),(6,20),(18,20),(18,9.5)])
    elif name == "spaces":
        circ(8.2, 12, 5.6); circ(15.8, 12, 5.6)
    elif name == "book":
        line([(6,4),(18,4),(18,20),(6,20)], close=True); line([(9.5,8),(15,8)])
    elif name == "gear":
        pts = []
        for i in range(16):
            ang = math.radians(i * 22.5 - 90)
            r = 9.2 if i % 2 == 0 else 6.8
            pts.append((12 + r*math.cos(ang), 12 + r*math.sin(ang)))
        line(pts, close=True); circ(12, 12, 3.0)
    elif name == "plus":
        line([(12,5),(12,19)]); line([(5,12),(19,12)])
    elif name == "lock":
        rr(d, [X(6), Y(11), X(18), Y(20)], int(2*s), outline=color, width=wdt)
        d.arc([X(8.5), Y(4.5), X(15.5), Y(13.5)], 180, 360, fill=color, width=wdt)
        circ(12, 15.5, 1.4, fill=True)
    elif name == "back":
        line([(15,5),(8,12),(15,19)])
    elif name == "dots":
        for v in (6, 12, 18): circ(12, v, 1.5, fill=True)
    elif name == "check":
        line([(5,13),(10,18),(19,6)])
    elif name == "edit":
        line([(5,19),(6,15),(16,5),(19,8),(9,18)], close=True)

def nav(d, selected="Spaces"):
    rr(d, [36, 1418, 864, 1548], 48, fill=WHITE, outline=BORDER)
    for i, (label, ic) in enumerate(
            [("Home","home"),("Spaces","spaces"),("Library","book"),("Settings","gear")]):
        cx = 36 + 207 * i + 103; sel = label == selected
        if sel: rr(d, [cx-92, 1432, cx+92, 1534], 40, fill=SOFT)
        icon(d, ic, cx, 1470, 60, INDIGO if sel else (140,142,150))
        f = font(B if sel else R, 27); tw = d.textlength(label, font=f)
        txt(d, (cx-tw/2, 1502), label, f, INDIGO if sel else MUT)
    txt(d, (48, 1562), "Spec render · sample data", font(R, 24), MUT)

def tile(d, x, y, size, letter, color):
    rr(d, [x, y, x+size, y+size], int(size*0.28), fill=color)
    f = font(B, int(size*0.5)); tw = d.textlength(letter, font=f)
    txt(d, (x+size/2-tw/2, y+size*0.2), letter, f, WHITE)

def category():
    img = Image.new("RGB", (W, H), BG); d = ImageDraw.Draw(img)
    # colour header band, as in app
    rr(d, [48, 48, 852, 330], 40, fill=FB)
    icon(d, "back", 104, 140, 52, WHITE, 6)
    rr(d, [150,92,246,188], 27, fill=WHITE)
    txt(d, (182, 112), "F", font(B, 52), FB)
    txt(d, (274, 100), "Facebook", font(B, 46), WHITE)
    txt(d, (274, 158), "facebook.com · 2 spaces", font(R, 30), (220,232,255))
    icon(d, "dots", 800, 140, 48, WHITE, 6)
    rr(d, [84, 238, 330, 298], 30, fill=WHITE)
    txt(d, (112, 252), "Login-friendly", font(B, 28), FB)
    # space grid: two tabs, then Add space (locked host), then max card
    cells = [("Facebook 1", "2h ago", False), ("Work Page", "Not opened yet", False),
             ("Add space", "facebook.com only\nseparate login", True),
             ("12 max", "isolated spaces\n3 used", False)]
    for i, (name, sub, add) in enumerate(cells):
        x = 48 + (i % 2) * 412; y = 372 + (i // 2) * 316
        rr(d, [x, y, x+392, y+292], 32, fill=WHITE,
           outline=MUT if add else BORDER, width=3 if add else 2)
        if add:
            icon(d, "plus", x+196, y+86, 64, TEAL, 7)
            f = font(B, 36); tw = d.textlength(name, font=f)
            txt(d, (x+196-tw/2, y+140), name, f, TEAL)
            for j, ln in enumerate(sub.split("\n")):
                f2 = font(R, 25); tw2 = d.textlength(ln, font=f2)
                txt(d, (x+196-tw2/2, y+192+j*34), ln, f2, MUT)
        elif name == "12 max":
            f = font(B, 40); tw = d.textlength(name, font=f)
            txt(d, (x+196-tw/2, y+86), name, f)
            for j, ln in enumerate(sub.split("\n")):
                f2 = font(R, 28); tw2 = d.textlength(ln, font=f2)
                txt(d, (x+196-tw2/2, y+150+j*40), ln, f2, MUT)
        else:
            tile(d, x+32, y+32, 92, "F", FB)
            d.ellipse([x+330, y+40, x+358, y+68],
                      fill=(34,181,115) if i == 0 else (200,200,200))
            txt(d, (x+32, y+152), name, font(B, 36))
            txt(d, (x+32, y+206), sub, font(R, 28), MUT)
            icon(d, "edit", x+338, y+238, 40, INDIGO, 5)  # rename tab pencil
    d.ellipse([48,1048,68,1068], fill=(34,181,115))
    txt(d, (80, 1040), "Recently opened (last used, not sign-in status)",
        font(R, 26), MUT)
    txt(d, (48, 1092), "Tap + : new tab opens facebook.com only,",
        font(R, 30), MUT)
    txt(d, (48, 1136), "with its own separate login. No URL typed again.",
        font(R, 30), MUT)
    nav(d)
    img.save(OUT / "v323-category-add-space-spec.png")

def sheet():
    img = Image.new("RGB", (W, H), (210, 210, 208)); d = ImageDraw.Draw(img)
    # dimmed category behind
    rr(d, [48, 48, 852, 300], 40, fill=(150,175,220))
    txt(d, (84, 90), "Facebook", font(B, 46), WHITE)
    txt(d, (84, 152), "facebook.com · 2 spaces", font(R, 30), WHITE)
    # bottom sheet
    d.rounded_rectangle([0, 360, 900, 1600], 48, fill=WHITE)
    d.rectangle([0, 1500, 900, 1600], fill=WHITE)
    txt(d, (64, 420), "New space in Facebook", font(B, 42))
    txt(d, (64, 482), "Opens facebook.com only — the URL is set once",
        font(R, 29), MUT)
    txt(d, (64, 524), "on the category, so it is not asked again.",
        font(R, 29), MUT)
    txt(d, (64, 566), "This tab has its own separate login.", font(R, 29), MUT)
    txt(d, (64, 640), "Website (from category)", font(B, 30))
    rr(d, [64, 692, 836, 820], 32, fill=SOFT)
    tile(d, 92, 716, 80, "F", FB)
    txt(d, (200, 716), "Facebook", font(B, 36))
    txt(d, (200, 762), "https://facebook.com", font(R, 28), MUT)
    icon(d, "lock", 788, 756, 48, MUT, 5)
    txt(d, (64, 862), "Tab name", font(B, 30))
    rr(d, [64, 914, 836, 1018], 32, fill=BG, outline=BORDER)
    txt(d, (96, 944), "Facebook 3", font(R, 34))
    txt(d, (64, 1060), "View for this tab", font(B, 30))
    rr(d, [64, 1112, 330, 1196], 42, fill=INDIGO)
    txt(d, (104, 1136), "Mobile view", font(B, 30), WHITE)
    rr(d, [354, 1112, 560, 1196], 42, fill=SOFT)
    txt(d, (404, 1136), "PC view", font(R, 30), MUT)
    rr(d, [64, 1260, 360, 1372], 32, fill=(240,239,234))
    txt(d, (150, 1296), "Cancel", font(B, 34))
    rr(d, [384, 1260, 836, 1372], 32, fill=INDIGO)
    icon(d, "check", 500, 1316, 44, WHITE, 6)
    txt(d, (540, 1296), "Create space", font(B, 34), WHITE)
    txt(d, (64, 1420), "No URL field here — rename the tab any time",
        font(R, 28), MUT)
    txt(d, (64, 1462), "with the pencil. Spec render · sample data",
        font(R, 28), MUT)
    img.save(OUT / "v323-new-space-sheet-spec.png")

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    category(); sheet()
    print("renders written to", OUT)
