#!/usr/bin/env python3
"""MultiSidebar v3.2.4 spec renders (sample data, not device capture).
Browser tab strip: + icon adds a tab, X on each tab closes that space
without logout; back goes page-back then Home. Top is tab bar
only (X/+); back/forward/reload/switch/menu once in bottom toolbar. Closed spaces show
"Closed · login kept" in Switch space and reopen still logged in."""
import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

W, H = 900, 1600
BG = (250, 250, 248); INK = (23, 24, 28); MUT = (110, 112, 120)
INDIGO = (91, 91, 214); BORDER = (232, 232, 226); WHITE = (255, 255, 255)
SOFT = (235, 235, 251); FB = (24, 119, 242); TEAL = (14, 124, 134)
GREEN = (34, 181, 115)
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
    if name == "plus":
        line([(12,5),(12,19)]); line([(5,12),(19,12)])
    elif name == "close":
        line([(6,6),(18,18)]); line([(18,6),(6,18)])
    elif name == "back":
        line([(15,5),(8,12),(15,19)])
    elif name == "forward":
        line([(9,5),(16,12),(9,19)])
    elif name == "reload":
        d.arc([X(5),Y(5),X(19),Y(19)], 60, 340, fill=color, width=wdt)
        line([(19,4),(19,9),(14,9)])
    elif name == "home":
        line([(4,11),(12,4),(20,11)]); line([(6,9.5),(6,20),(18,20),(18,9.5)])
    elif name == "grid":
        for u in (5.5, 13.5):
            for v in (5.5, 13.5):
                rr(d, [X(u),Y(v),X(u+5),Y(v+5)], 3, outline=color, width=wdt)
    elif name == "dots":
        for v in (6, 12, 18): circ(12, v, 1.5, fill=True)
    elif name == "lock":
        rr(d, [X(6), Y(11), X(18), Y(20)], int(2*s), outline=color, width=wdt)
        d.arc([X(8.5), Y(4.5), X(15.5), Y(13.5)], 180, 360, fill=color, width=wdt)
        circ(12, 15.5, 1.4, fill=True)
    elif name == "search":
        circ(10.5, 10.5, 6); line([(15,15),(20,20)])

def tile(d, x, y, size, letter, color):
    rr(d, [x, y, x+size, y+size], int(size*0.28), fill=color)
    f = font(B, int(size*0.5)); tw = d.textlength(letter, font=f)
    txt(d, (x+size/2-tw/2, y+size*0.2), letter, f, WHITE)

def browser():
    img = Image.new("RGB", (W, H), BG); d = ImageDraw.Draw(img)
    # top = tab bar only: tabs with X close (login kept) + plus.
    # Back/forward/reload/switch/menu live once in bottom toolbar.
    rr(d, [36, 52, 430, 132], 40, fill=INDIGO)
    tile(d, 50, 66, 52, "F", WHITE)
    f = font(B, 30); tw = d.textlength("F", font=f)
    txt(d, (76-tw/2, 74), "F", f, FB)
    txt(d, (116, 76), "Facebook 1", font(B, 29), WHITE)
    icon(d, "close", 392, 92, 38, WHITE, 6)
    rr(d, [448, 52, 726, 132], 40, fill=WHITE, outline=BORDER)
    tile(d, 462, 66, 52, "W", FB)
    txt(d, (528, 76), "Work", font(B, 29))
    icon(d, "close", 688, 92, 38, MUT, 6)
    d.ellipse([752, 54, 828, 130], fill=INDIGO)
    icon(d, "plus", 790, 92, 48, WHITE, 7)
    # verified domain bar
    rr(d, [36, 156, 864, 236], 28, fill=INK)
    icon(d, "lock", 84, 196, 40, WHITE, 5)
    txt(d, (122, 174), "Facebook \u00b7 Facebook 1  \u00b7  facebook.com",
        font(B, 30), WHITE)
    # page area (sample)
    rr(d, [36, 268, 864, 1270], 32, fill=WHITE, outline=BORDER)
    tile(d, 84, 320, 92, "F", FB)
    txt(d, (204, 334), "Facebook", font(B, 42))
    txt(d, (204, 390), "Logged in as Facebook 1", font(R, 30), MUT)
    for i, wdt in enumerate((700, 640, 700, 520)):
        rr(d, [84, 512+i*120, 84+wdt, 558+i*120], 18, fill=(238,238,234))
    # bottom toolbar (only one): back forward reload switch menu
    rr(d, [36, 1310, 864, 1436], 56, fill=WHITE, outline=BORDER)
    for i, ic in enumerate(["back","forward","reload","grid","dots"]):
        icon(d, ic, 140+i*155, 1373, 56,
             (190,192,198) if ic == "forward" else INK, 6)
    txt(d, (48, 1522), "Spec render \u00b7 sample data", font(R, 25), MUT)
    img.save(OUT / "v324-browser-tabs-x-plus-spec.png")

def switch():
    img = Image.new("RGB", (W, H), BG); d = ImageDraw.Draw(img)
    txt(d, (48, 56), "Switch space", font(B, 46))
    txt(d, (48, 120), "Isolated login in every space. Dot = recently opened.",
        font(R, 28), MUT)
    icon(d, "close", 820, 88, 52, INK, 6)
    rr(d, [48, 186, 852, 282], 48, fill=WHITE, outline=BORDER)
    icon(d, "search", 104, 234, 46, MUT, 5)
    txt(d, (148, 212), "Search spaces...", font(R, 32), MUT)
    cards = [("Facebook 1", "Facebook · Open now", True, True),
             ("Work Page", "Closed · login kept", False, False),
             ("Muse 1", "Muse · 2h ago", False, True),
             ("ChatGPT 1", "Closed · login kept", False, False)]
    for i, (name, sub, active, dot) in enumerate(cards):
        x = 48 + (i % 2) * 412; y = 330 + (i // 2) * 330
        rr(d, [x, y, x+392, y+302], 32,
           fill=SOFT if active else WHITE,
           outline=INDIGO if active else BORDER, width=3 if active else 2)
        tile(d, x+32, y+32, 92, name[0], FB if "Facebook" in sub or "Work" in name else INDIGO)
        d.ellipse([x+330, y+40, x+358, y+68],
                  fill=GREEN if dot else (200,200,200))
        txt(d, (x+32, y+156), name, font(B, 36))
        txt(d, (x+32, y+214), sub, font(R, 26), MUT)
    # add space row with +
    rr(d, [48, 1170, 852, 1296], 36, fill=INDIGO)
    icon(d, "plus", 120, 1233, 54, WHITE, 7)
    txt(d, (168, 1206), "Add space", font(B, 36), WHITE)
    txt(d, (48, 1350), "Spec render · sample data", font(R, 25), MUT)
    img.save(OUT / "v324-switch-closed-login-kept-spec.png")

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    browser(); switch()
    print("renders written to", OUT)
