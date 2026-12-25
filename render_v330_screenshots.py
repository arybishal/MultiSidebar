#!/usr/bin/env python3
"""MultiSidebar v3.3.0 spec renders (sample data, NOT device captures).
Performance release: Settings memory mode row + picker, instant space
switch overlay (identity + snapshot + progress), Home unchanged.
Icons are vector-drawn mirroring Design.kt IconView 24-grid paths
(eye/bolt/memory-chip/bell/home/spaces/book/gear/check/reload/grid/
search) - no letter tiles for app icons. Settings rows auto-height,
16dp padding (x2.5 render scale), subtitle max 2 lines, as in app."""
import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

W, H = 900, 1600
BG = (250, 250, 248); INK = (23, 24, 28); MUT = (100, 103, 110)
INDIGO = (91, 91, 214); BORDER = (236, 236, 232); WHITE = (255, 255, 255)
SOFT = (236, 236, 251); TEAL = (14, 124, 134); GREEN = (34, 181, 115)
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

def wrap(d, s, f, maxw):
    words, lines, cur = s.split(), [], ""
    for w in words:
        t = (cur + " " + w).strip()
        if d.textlength(t, font=f) <= maxw: cur = t
        else: lines.append(cur); cur = w
    if cur: lines.append(cur)
    return lines

def icon(d, name, cx, cy, size, color=INK, width=5):
    u = size / 24.0; ox, oy = cx - size / 2, cy - size / 2
    def P(x, y): return (ox + x * u, oy + y * u)
    def line(x1, y1, x2, y2): d.line([P(x1, y1), P(x2, y2)], fill=color, width=width)
    def path(pts, close=False):
        pp = [P(pts[i], pts[i + 1]) for i in range(0, len(pts), 2)]
        if close: pp.append(pp[0])
        d.line(pp, fill=color, width=width, joint="curve")
    def circle(x, y, r, filled=False):
        box = [ox + (x - r) * u, oy + (y - r) * u, ox + (x + r) * u, oy + (y + r) * u]
        if filled: d.ellipse(box, fill=color)
        else: d.ellipse(box, outline=color, width=width)
    def rect(x, y, w, h, r=2):
        rr(d, [ox + x * u, oy + y * u, ox + (x + w) * u, oy + (y + h) * u],
           r * u, outline=color, width=width)
    def arc(x, y, w, h, start, sweep):
        d.arc([ox + x * u, oy + y * u, ox + (x + w) * u, oy + (y + h) * u],
              start, start + sweep, fill=color, width=width)
    if name == "eye":
        arc(3, 6, 18, 12, 15, 150); arc(3, 6, 18, 12, 195, 150); circle(12, 12, 3)
    elif name == "bolt":
        path([13, 3, 5, 13.5, 11, 13.5, 10, 21, 18.5, 10, 12.5, 10], close=True)
    elif name == "memory":
        rect(7, 7, 10, 10); rect(10, 10, 4, 4, 1)
        for t in (9.5, 12, 14.5):
            line(t, 7, t, 4); line(t, 20, t, 17); line(7, t, 4, t); line(20, t, 17, t)
    elif name == "bell":
        arc(6.5, 4, 11, 11, 180, 180)
        path([6.5, 9.5, 5, 16.5, 19, 16.5, 17.5, 9.5])
        arc(9.8, 16.8, 4.4, 4, 0, 180)
    elif name == "home":
        path([4, 11, 12, 4, 20, 11]); path([6, 9.5, 6, 20, 18, 20, 18, 9.5])
    elif name == "spaces":
        circle(8.5, 12, 4.8); circle(15.5, 12, 4.8)
    elif name == "book":
        path([6, 4, 18, 4, 18, 20, 6, 20], close=True); line(6, 4, 6, 20); line(9.5, 8, 15, 8)
    elif name == "gear":
        pts = []
        for t in range(8):
            a = t * 45.0
            for da, r in [(-16, 6.9), (-9, 9.4), (9, 9.4), (16, 6.9)]:
                rad = math.radians(a + da)
                pts.append(P(12 + r * math.cos(rad), 12 + r * math.sin(rad)))
        d.line(pts + [pts[0]], fill=color, width=width, joint="curve"); circle(12, 12, 3.1)
    elif name == "check":
        path([5, 12.5, 10, 17.5, 19, 6.5])
    elif name == "reload":
        arc(5, 5, 14, 14, -40, 290); path([19.5, 4.5, 19.3, 9, 15, 8.2])
    elif name == "grid":
        for gx in (4, 13):
            for gy in (4, 13): rect(gx, gy, 7, 7)
    elif name == "search":
        circle(11, 11, 6.5); line(16, 16, 20.5, 20.5)
    elif name == "star":
        path([12, 4, 14.5, 9.5, 20, 10, 16, 14, 17.2, 19.5, 12, 16.8,
              6.8, 19.5, 8, 14, 4, 10, 9.5, 9.5], close=True)
    elif name == "back": path([14.5, 5, 8, 12, 14.5, 19])
    elif name == "forward": path([9.5, 5, 16, 12, 9.5, 19])
    elif name == "chevron": path([9.5, 5.5, 16, 12, 9.5, 18.5])
    elif name == "dots":
        for yy in (5.5, 12, 18.5): circle(12, yy, 1.4, filled=True)

def switch(d, cx, cy, on):
    rr(d, [cx - 52, cy - 30, cx + 52, cy + 30], 30,
       INDIGO if on else (201, 206, 214))
    kx = cx + 22 if on else cx - 22
    d.ellipse([kx - 24, cy - 24, kx + 24, cy + 24], fill=WHITE)

def row(d, x, y, w, title, sub, icon_name=None, icon_bg=SOFT,
        icon_color=INDIGO, kind="chevron", letter=None, letter_bg=TEAL):
    text_x = x + 40 + 92 + 30
    reserve = 200 if kind.startswith("toggle") else 110 if kind == "chevron" else 60
    avail = w - (text_x - x) - reserve
    all_lines = wrap(d, sub, font(R, 27), avail) if sub else []
    lines = all_lines[:2]
    if len(all_lines) > 2:
        lines[1] = lines[1].rstrip(" .") + "..."
    h = 40 + 42 + (len(lines) * 36 + 6 if lines else 0) + 40
    h = max(h, 168)
    rr(d, [x, y, x + w, y + h], 32, WHITE, BORDER)
    if letter:
        d.ellipse([x + 40, y + h / 2 - 46, x + 132, y + h / 2 + 46], fill=letter_bg)
        f = font(B, 38)
        txt(d, (x + 86 - d.textlength(letter, font=f) / 2, y + h / 2 - 26), letter, f, WHITE)
    elif icon_name:
        d.ellipse([x + 40, y + h / 2 - 46, x + 132, y + h / 2 + 46], fill=icon_bg)
        icon(d, icon_name, x + 86, y + h / 2, 56, icon_color)
    ty = y + 40
    txt(d, (text_x, ty), title, font(B, 33)); ty += 48
    for ln in lines:
        txt(d, (text_x, ty), ln, font(R, 27), MUT); ty += 36
    if kind == "chevron":
        icon(d, "chevron", x + w - 52, y + h / 2, 44, MUT)
    elif kind == "toggle_on":
        switch(d, x + w - 92, y + h / 2, True)
    elif kind == "toggle_off":
        switch(d, x + w - 92, y + h / 2, False)
    return y + h + 20

def bottom_nav(d, active):
    rr(d, [28, H - 170, W - 28, H - 36], 64, WHITE, BORDER)
    items = [("Home", "home"), ("Spaces", "spaces"),
             ("Library", "book"), ("Settings", "gear")]
    for i, (lab, ic) in enumerate(items):
        cx = 28 + (W - 56) * (i + 0.5) / 4
        if i == active:
            rr(d, [cx - 92, H - 152, cx + 92, H - 54], 48, SOFT)
        icon(d, ic, cx, H - 122, 46, INK if i == active else MUT)
        f = font(B if i == active else R, 25)
        txt(d, (cx - d.textlength(lab, font=f) / 2, H - 92), lab, f,
            INK if i == active else MUT)

def settings():
    img = Image.new("RGB", (W, H), BG); d = ImageDraw.Draw(img)
    txt(d, (44, 56), "Settings", font(B, 52))
    y = 170
    rr(d, [44, y, W - 44, y + 140], 32, WHITE, BORDER)
    rr(d, [72, y + 28, 156, y + 112], 42, INDIGO)
    txt(d, (100, y + 46), "M", font(B, 44), WHITE)
    txt(d, (184, y + 34), "MultiSidebar", font(B, 36))
    txt(d, (184, y + 84), "6 spaces - 3 categories - v3.3.0", font(R, 28), MUT)
    y += 180
    txt(d, (52, y), "BACKGROUND & NOTIFICATIONS", font(B, 24), MUT); y += 48
    y = row(d, 44, y, W - 88, "Background watch",
            "Keeps account spaces ready with a status notification. It "
            "cannot detect new Muse messages - the web version has no "
            "official push.",
            "eye", (224, 242, 243), TEAL, kind="toggle_off")
    y = row(d, 44, y, W - 88, "Fast preload",
            "Warms account browsers when the app opens",
            "bolt", SOFT, INDIGO, kind="toggle_on")
    y = row(d, 44, y, W - 88, "Memory mode: Balanced",
            "Low: open only - Balanced: +1 warm - Performance: +2 warm",
            "memory", (255, 243, 214), (180, 120, 10), kind="chevron")
    y = row(d, 44, y, W - 88, "Notifications",
            "Reminders and watch status",
            "bell", (255, 232, 240), (200, 60, 110), kind="toggle_on")
    bottom_nav(d, 3)
    img.save(OUT / "v330-settings-memory-mode.png")

def picker():
    img = Image.new("RGB", (W, H), (90, 90, 96)); d = ImageDraw.Draw(img)
    rr(d, [0, 520, W, H], 52, WHITE)
    rr(d, [W // 2 - 44, 552, W // 2 + 44, 564], 6, BORDER)
    txt(d, (48, 600), "Memory mode", font(B, 42))
    sub = ("Closed spaces always free their memory. Logins are never "
           "cleared by freeing a space.")
    yy = 666
    for line in wrap(d, sub, font(R, 29), W - 96):
        txt(d, (48, yy), line, font(R, 29), MUT); yy += 40
    yy += 24
    modes = [
        ("Low", "Only the open space stays alive. Least memory, spaces "
                "reload when reopened (login kept).", "bolt", False),
        ("Balanced", "Open space + 1 warm space. Recommended.", "grid", True),
        ("Performance", "Open space + 2 warm spaces. Fastest switching, "
                        "uses more memory.", "star", False)]
    for name, desc, ic, checked in modes:
        all_lines = wrap(d, desc, font(R, 28), W - 320)
        lines = all_lines[:2]
        if len(all_lines) > 2: lines[1] = lines[1].rstrip(" .") + "..."
        rh = max(120, 52 + len(lines) * 38 + 24)
        d.ellipse([48, yy + 6, 140, yy + 98], fill=SOFT)
        icon(d, ic, 94, yy + 52, 52, INDIGO)
        txt(d, (168, yy), name, font(B, 36))
        ly = yy + 52
        for ln in lines:
            txt(d, (168, ly), ln, font(R, 28), MUT); ly += 38
        if checked:
            icon(d, "check", W - 84, yy + 52, 52, INDIGO, width=7)
        yy += rh + 16
        d.line([48, yy, W - 48, yy], fill=BORDER, width=2); yy += 30
    rr(d, [48, H - 170, W - 48, H - 64], 32, WHITE, BORDER)
    f = font(B, 32)
    txt(d, (W / 2 - d.textlength("Cancel", font=f) / 2, H - 140), "Cancel", f)
    img.save(OUT / "v330-memory-mode-picker.png")

def switch_overlay():
    img = Image.new("RGB", (W, H), BG); d = ImageDraw.Draw(img)
    rr(d, [32, 40, 430, 124], 42, INDIGO)
    txt(d, (64, 62), "Work 1", font(B, 32), WHITE)
    txt(d, (372, 60), "x", font(B, 38), WHITE)
    rr(d, [452, 40, 740, 124], 42, WHITE, BORDER)
    txt(d, (484, 62), "Personal", font(B, 32))
    txt(d, (682, 60), "x", font(B, 38), MUT)
    d.ellipse([766, 40, 850, 124], fill=INDIGO)
    txt(d, (792, 56), "+", font(B, 48), WHITE)
    rr(d, [32, 146, W - 32, 214], 32, INK)
    txt(d, (64, 162), "Muse - Work 1 - muse.ai", font(B, 28), WHITE)
    rr(d, [W // 2 - 70, 330, W // 2 + 70, 470], 40, TEAL)
    f = font(B, 72)
    txt(d, (W / 2 - d.textlength("M", font=f) / 2, 362), "M", f, WHITE)
    f = font(B, 48)
    txt(d, (W / 2 - d.textlength("Work 1", font=f) / 2, 510), "Work 1", f)
    f = font(R, 32); s = "Muse - muse.ai"
    txt(d, (W / 2 - d.textlength(s, font=f) / 2, 578), s, f, MUT)
    rr(d, [W // 2 - 180, 652, W // 2 + 180, 664], 6, BORDER)
    rr(d, [W // 2 - 180, 652, W // 2 + 40, 664], 6, INDIGO)
    f = font(R, 29); s = "Opening Work 1..."
    txt(d, (W / 2 - d.textlength(s, font=f) / 2, 692), s, f, MUT)
    rr(d, [120, 780, W - 120, 1330], 36, WHITE, BORDER)
    for i, wln in enumerate([420, 560, 500, 300, 540, 460]):
        rr(d, [170, 850 + i * 72, 170 + wln, 882 + i * 72], 16, SOFT)
    txt(d, (170, 1270), "Last page preview", font(R, 26), MUT)
    rr(d, [32, H - 150, W - 32, H - 40], 55, WHITE, BORDER)
    for i, ic in enumerate(["back", "forward", "reload", "grid", "dots"]):
        cx = 32 + (W - 64) * (i + 0.5) / 5
        icon(d, ic, cx, H - 95, 56, INK, width=6)
    img.save(OUT / "v330-space-switch-overlay.png")

def home():
    img = Image.new("RGB", (W, H), BG); d = ImageDraw.Draw(img)
    d.ellipse([44, 52, 132, 140], fill=INDIGO)
    txt(d, (72, 74), "M", font(B, 42), WHITE)
    txt(d, (160, 58), "Good evening", font(B, 44))
    txt(d, (160, 114), "6 spaces - 3 categories", font(R, 29), MUT)
    rr(d, [W - 190, 64, W - 44, 128], 32, INDIGO)
    txt(d, (W - 158, 80), "v3.3.0", font(B, 30), WHITE)
    rr(d, [44, 190, W - 44, 286], 48, WHITE, BORDER)
    icon(d, "search", 104, 238, 48, MUT, width=6)
    txt(d, (150, 218), "Search spaces, categories...", font(R, 32), MUT)
    y = 340
    txt(d, (48, y), "Recently used", font(B, 36)); y += 66
    y = row(d, 44, y, W - 88, "Muse", "Work 1 - Just now",
            kind="none", letter="M", letter_bg=TEAL)
    y = row(d, 44, y, W - 88, "Muse", "Personal - 2h ago",
            kind="none", letter="M", letter_bg=TEAL)
    txt(d, (48, y + 6), "Recently opened (last used, not sign-in status)",
        font(R, 26), MUT); y += 74
    txt(d, (48, y), "Categories", font(B, 36)); y += 66
    y = row(d, 44, y, W - 88, "Muse", "muse.ai - 3 spaces",
            letter="M", letter_bg=TEAL)
    y = row(d, 44, y, W - 88, "ChatGPT", "chatgpt.com - 2 spaces",
            letter="C", letter_bg=GREEN)
    bottom_nav(d, 0)
    img.save(OUT / "v330-home.png")

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    settings(); picker(); switch_overlay(); home()
    print("spec renders (not device captures) ->", OUT)
