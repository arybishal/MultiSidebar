#!/usr/bin/env python3
"""MultiSidebar v3.2.2 spec renders (sample data, not device capture).

Faithful to the app: nav/settings icons are the real glyphs drawn in
Design.kt (HOME / SPACES / BOOK / GEAR; GLOBE / INFO / EYE / BELL /
PALETTE / REFRESH), and there are NO developer-note banners - those
were render-only in the first v3.2.2 renders and never existed in the
app UI. Demo removed state: no Demo chip/card/label anywhere.
"""
import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

W, H = 900, 1600
BG = (250, 250, 248); INK = (23, 24, 28); MUT = (110, 112, 120)
INDIGO = (91, 91, 214); BORDER = (232, 232, 226); WHITE = (255, 255, 255)
SOFT = (235, 235, 251)
OUT = Path.home() / "workspace/multisidebar/screenshots"
B = "/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf"
R = "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"

def font(p, s):
    try: return ImageFont.truetype(p, s)
    except Exception: return ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if p == B else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", s)

def rr(d, box, r, fill=None, outline=None, width=2):
    d.rounded_rectangle(box, r, fill=fill, outline=outline, width=width)

def icon(d, name, cx, cy, size, color, wdt=5):
    """Draw Design.kt glyph (24-unit grid) centred at cx,cy."""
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
    def rect(u, v, w, h, r=0):
        box = [X(u), Y(v), X(u+w), Y(v+h)]
        if r: d.rounded_rectangle(box, r*s, outline=color, width=wdt)
        else: d.rectangle(box, outline=color, width=wdt)
    def arc(u, v, w, h, a0, a1):
        d.arc([X(u), Y(v), X(u+w), Y(v+h)], a0, a1, fill=color, width=wdt)
    if name == "home":
        line([(4,11),(12,4),(20,11)]); line([(6,9.5),(6,20),(18,20),(18,9.5)])
    elif name == "spaces":  # two overlapping circles (Design.kt SPACES)
        circ(8.2, 12, 5.6); circ(15.8, 12, 5.6)
    elif name == "book":
        line([(6,4),(18,4),(18,20),(6,20)], close=True); line([(9.5,8),(15,8)])
    elif name == "gear":  # 8-tooth gear + hub
        pts = []
        for i in range(16):
            ang = math.radians(i * 22.5 - 90)
            r = 9.2 if i % 2 == 0 else 6.8
            pts.append((12 + r*math.cos(ang), 12 + r*math.sin(ang)))
        line(pts, close=True); circ(12, 12, 3.0)
    elif name == "globe":
        circ(12, 12, 8.5); arc(8, 3.5, 8, 17, 90, 270); arc(8, 3.5, 8, 17, 270, 90); line([(3.5,12),(20.5,12)])
    elif name == "info":  # Support Center row icon in app
        circ(12, 12, 8.5); line([(12,11),(12,16)]); circ(12, 8, 1.2, fill=True)
    elif name == "eye":
        arc(3, 6, 18, 12, 15, 165); arc(3, 6, 18, 12, 195, 345); circ(12, 12, 3)
    elif name == "bell":
        line([(6,16),(6,10.5),(12,4.5),(18,10.5),(18,16),(4.5,16),(19.5,16)])
        arc(9.5, 16, 5, 5, 0, 180)
    elif name == "palette":  # Theme row icon in app
        circ(12, 12, 8.5)
        for u, v in [(8.5,10),(12,7.8),(15.5,10)]: circ(u, v, 1.3, fill=True)
        circ(15.8, 15.8, 2.2)
    elif name == "refresh":  # Check for updates row icon in app
        arc(5, 5, 14, 14, -40, 250); line([(19.5,4.5),(19.3,9),(15,8.2)])
    elif name == "search":
        circ(11, 11, 6.5); line([(16,16),(20.5,20.5)])
    elif name == "chevron":
        line([(9.5,5.5),(16,12),(9.5,18.5)])

def header(d, title, sub=None):
    d.text((48, 52), title, font=font(B, 56), fill=INK)
    if sub: d.text((48, 128), sub, font=font(R, 30), fill=MUT)
    rr(d, [742, 56, 852, 112], 28, fill=INDIGO)
    d.text((766, 68), "v3.2.2", font=font(B, 28), fill=WHITE)

def nav(d, selected):
    rr(d, [36, 1418, 864, 1548], 48, fill=WHITE, outline=BORDER)
    items = [("Home", "home"), ("Spaces", "spaces"), ("Library", "book"), ("Settings", "gear")]
    for i, (label, ic) in enumerate(items):
        cx = 36 + 207 * i + 103
        sel = label == selected
        if sel: rr(d, [cx-92, 1432, cx+92, 1534], 40, fill=SOFT)
        icon(d, ic, cx, 1470, 60, INDIGO if sel else (140, 142, 150), 5)
        f = font(B if sel else R, 27)
        tw = d.textlength(label, font=f)
        d.text((cx - tw/2, 1502), label, font=f, fill=INDIGO if sel else MUT)
    d.text((48, 1562), "Spec render · sample data", font=font(R, 24), fill=MUT)

def card(d, y, h=132):
    rr(d, [48, y, 852, y+h], 32, fill=WHITE, outline=BORDER)

def tile(d, x, y, letter, color):
    rr(d, [x, y, x+84, y+84], 24, fill=color)
    f = font(B, 42); tw = d.textlength(letter, font=f)
    d.text((x + 42 - tw/2, y + 16), letter, font=f, fill=WHITE)

def home():
    img = Image.new("RGB", (W, H), BG); d = ImageDraw.Draw(img)
    header(d, "Home", "2 spaces · 2 categories")
    rr(d, [48, 196, 852, 292], 48, fill=WHITE, outline=BORDER)
    icon(d, "search", 108, 244, 44, MUT, 5)
    d.text((150, 226), "Search spaces, categories...", font=font(R, 31), fill=MUT)
    # category chips: All / ChatGPT / Facebook - no Demo chip
    x = 48
    for label, sel in [("All", True), ("ChatGPT · 1", False), ("Facebook · 1", False)]:
        f = font(B if sel else R, 30); tw = d.textlength(label, font=f) + 64
        rr(d, [x, 336, x+tw, 420], 42, fill=INK if sel else WHITE, outline=None if sel else BORDER)
        d.text((x+32, 360), label, font=f, fill=WHITE if sel else INK)
        x += tw + 24
    d.text((48, 470), "Recently used", font=font(B, 38), fill=INK)
    y = 536
    for name, sub, letter, color in [("ChatGPT", "chatgpt.com · just now", "C", (16,150,120)),
                                     ("Facebook", "facebook.com · 1h ago", "F", (24,110,240))]:
        card(d, y); tile(d, 84, y+24, letter, color)
        d.text((196, y+24), name, font=font(B, 38), fill=INK)
        d.text((196, y+76), sub, font=font(R, 29), fill=MUT)
        d.ellipse([786, y+52, 814, y+80], fill=(34,181,115))  # last-used dot
        y += 156
    d.text((48, y+16), "Categories", font=font(B, 38), fill=INK)
    y += 82
    for name, sub, letter, color in [("ChatGPT", "chatgpt.com · 1 space", "C", (16,150,120)),
                                     ("Facebook", "facebook.com · 1 space", "F", (24,110,240))]:
        card(d, y); tile(d, 84, y+24, letter, color)
        d.text((196, y+24), name, font=font(B, 38), fill=INK)
        d.text((196, y+76), sub, font=font(R, 29), fill=MUT)
        icon(d, "chevron", 800, y+66, 40, MUT, 5)
        y += 156
    nav(d, "Home")
    img.save(OUT / "v322-home-no-demo-spec.png")

def settings():
    img = Image.new("RGB", (W, H), BG); d = ImageDraw.Draw(img)
    header(d, "Settings")
    card(d, 176, 140)
    d.ellipse([84, 202, 172, 290], fill=(13,120,130))
    icon(d, "spaces", 128, 246, 54, WHITE, 6)
    d.text((200, 204), "MultiSidebar", font=font(B, 40), fill=INK)
    d.text((200, 258), "2 spaces · 2 categories · v3.2.2", font=font(R, 29), fill=MUT)
    rows = [("Language", "English", "globe"),
            ("Support Center", "Help, FAQ and safety", "info"),
            ("Background watch", "On", "eye"),
            ("Notifications", "On", "bell"),
            ("Theme: White", "Warm white / Black / Auto", "palette"),
            ("Check for updates", "Current v3.2.2", "refresh")]
    y = 348
    for name, sub, ic in rows:
        card(d, y, 140)
        d.ellipse([84, y+28, 168, y+112], fill=SOFT)
        icon(d, ic, 126, y+70, 52, INDIGO, 5)
        d.text((196, y+28), name, font=font(B, 37), fill=INK)
        d.text((196, y+82), sub, font=font(R, 29), fill=MUT)
        y += 164
    nav(d, "Settings")
    img.save(OUT / "v322-settings-stable-spec.png")

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    home(); settings()
    print("renders written to", OUT)
