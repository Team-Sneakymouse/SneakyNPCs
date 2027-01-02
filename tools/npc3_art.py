"""Art and fonts for NPC Screens 3 (/sneakynpcs opengui3) into a craftengine-resources checkout.

    uv run --no-project --with pillow python tools/npc3_art.py <craftengine-resources> [preview.png] [--dragoncoins <SneakyDragonCoins/src/main/resources/npc3_list.txt>]

Same technique as SneakyRoamin's /roamin menu: each screen's art is two title glyphs at 4x (font `lom:npc3/art`), the
chest part (176x128 GUI px) and the player's inventory part below it (176x100), so the whole window is drawn smooth
and the items sit in real sockets. On the hub the plugin hides the player's inventory with packets (Npc3Mask) and a
ledger panel shows there; on the shop the player's own items show in the drawn sockets, so they can sell.

Live text goes on top through `lom:npc3/line_<y>` (8 px, Liberation Sans Narrow Bold with a baked shadow) and
`lom:npc3/name` (11 px, the header). The line fonts also draw SneakyEconomy's money symbols, from the PNGs in its plugin
folder beside this one. Their advances go to src/main/resources/npc3_font.txt.

Layout numbers are GUI px and live here and in screens3/Npc3Layout.kt; change them together.
Slot (col c, row r) holds its item at x = 8 + 18c, y = 18 + 18r; the hidden inventory's rows at y = 139 + 18r, hotbar 197.
"""
import json
import math
import random
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont, ImageOps

sys.path.insert(0, str(Path(__file__).resolve().parent))
from npc2_render import portrait_from_skin  # noqa: E402

ROOT = Path(__file__).resolve().parent
ART = ROOT / "npc2_art"
# NPC skins from the knowledge base (lom-knowledge world/reference/npc-skins, pulled from Citizens saves.yml)
# the workspace folder with knowledge/ and skins/: two up from a checkout in repos/, further from a worktree
WORKSPACE = next((p for p in ROOT.parents if (p / "knowledge").is_dir()), ROOT.parents[2])
SKINS = WORKSPACE / "knowledge/world/reference/npc-skins"
UR_SKINS = WORKSPACE / "skins/out/npc"  # UR beach NPC skins + mineskin.json (slim/classic)
WIDTHS = ROOT.parent / "src/main/resources/npc3_font.txt"
TEXT_TTF = "C:/Windows/Fonts/LiberationSansNarrow-Bold.ttf"
S = 4  # texels per GUI px

# ------------------------------------------------------------------ palette (Goat Town: pine green and brass)
GOATTOWN = dict(
    cloth_dark=(9, 20, 15), cloth=(28, 58, 41), panel=(13, 30, 22), panel_top=(22, 46, 34), row=(17, 38, 28),
    row_top=(26, 54, 39), socket=(6, 14, 10), shadow=(2, 6, 4), rule=(64, 84, 46),
    metal=(226, 178, 78), metal_light=(255, 230, 156), metal_dark=(128, 86, 30),
    close=(128, 30, 24), close_light=(196, 64, 48), sell=(70, 140, 70),
)
GOLD = (246, 200, 90)
CREAM = (245, 236, 215)
MUTED = (169, 191, 160)

# ------------------------------------------------------------------ layout (GUI px; keep in step with Npc3Layout.kt)
TOP_H, BOTTOM_H, W = 128, 100, 176
PORTRAIT = (6, 20)             # 52 x 52 portrait glyph
OPTION_X = (60, 171)           # option plaques, rows 0-3
LEDGER = (5, 138, 171, 192)    # purse / till / memory over the hidden inventory
REP_TRACK = (9, 106, 167, 111.5)       # under the 52-segment reputation bar (text line 104)
WALLET_TRACK = (92, 155, 166, 160.5)   # under the NPC's 24-segment wallet bar (text line 153)
# talk screen (Npc3Talk): speech beside the portrait, then full width; options on the hidden inventory
TALK_LINE_Y0, TALK_LINE_STEP, TALK_LINES = 21, 10, 10   # speech lines y 21, 31 .. 111
TALK_NARROW = 6                # the first 6 lines sit beside the portrait
TALK_NARROW_X, TALK_WIDE_X, TALK_RIGHT = 64, 10, 168
TALK_ROWS = (139, 157, 175)    # the hidden inventory's main rows: option bars
TALK_CARDS = ((7, 79), (97, 169))   # two options: cards over columns 0-3 and 5-8, rows 0-2
# quest log (Npc3QuestLog): rows 0-4 one quest each (icon col 0, text from x 28, item sockets cols 6-8), nav row 5;
# the selected quest's details over the hidden inventory.
QUEST_ROWS = 5
QUEST_ITEM_COLS = (6, 7, 8)


def slot_xy(c, r):
    return 8 + 18 * c, 18 + 18 * r


def bottom_xy(c, r):
    """The hidden/real inventory slot: main rows 0-2, hotbar row 3."""
    return 8 + 18 * c, (139 + 18 * r) if r < 3 else 197


# ------------------------------------------------------------------ drawing helpers (all boxes in GUI px)
def g(box):
    return [int(round(v * S)) for v in box]


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def cloth(size, pal, seed):
    """Brushed cloth: a soft light from the top centre, a faint diagonal weave and fine grain."""
    w, h = size
    im = Image.new("RGBA", size)
    px = im.load()
    rnd = random.Random(seed)
    dark, mid = pal["cloth_dark"], pal["cloth"]
    for y in range(h):
        for x in range(w):
            dx, dy = (x - w / 2) / (w / 2), (y - h * 0.25) / h
            t = max(0.0, 1 - math.sqrt(dx * dx * 0.55 + dy * dy * 1.6))
            weave = 4 if ((x + y) // 12 + (x - y) // 12) % 2 == 0 else 0
            n = rnd.randint(-3, 3)
            c = lerp(dark, mid, t)
            px[x, y] = (c[0] + n, c[1] + weave + n, c[2] + n, 255)
    return im


def shadow(im, box, radius, blur=10, alpha=170, pal=GOATTOWN):
    sh = Image.new("RGBA", im.size, pal["shadow"] + (0,))
    m = Image.new("L", im.size, 0)
    x0, y0, x1, y1 = g(box)
    ImageDraw.Draw(m).rounded_rectangle([x0 + 3, y0 + 6, x1 + 3, y1 + 6], radius * S, fill=alpha)
    sh.putalpha(m.filter(ImageFilter.GaussianBlur(blur)))
    im.alpha_composite(sh)


def gradient_fill(im, box, radius, top, bottom):
    x0, y0, x1, y1 = g(box)
    fill = Image.new("RGBA", (x1 - x0, y1 - y0))
    d = ImageDraw.Draw(fill)
    for y in range(y1 - y0):
        d.line([(0, y), (x1 - x0, y)], fill=lerp(top, bottom, y / max(1, y1 - y0 - 1)) + (255,))
    m = Image.new("L", fill.size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, fill.width - 1, fill.height - 1], radius * S, fill=255)
    im.paste(fill, (x0, y0), m)


def metal_ring(im, box, radius, width=1.0, pal=GOATTOWN):
    """A brass rim: dark outer line, the metal, a bright inner highlight along the top."""
    x0, y0, x1, y1 = g(box)
    d = ImageDraw.Draw(im)
    w = int(width * S)
    r = radius * S
    d.rounded_rectangle([x0, y0, x1, y1], r, outline=pal["metal_dark"], width=w + 2)
    d.rounded_rectangle([x0 + 1, y0 + 1, x1 - 1, y1 - 1], r, outline=pal["metal"], width=w)
    hl = Image.new("RGBA", im.size, (0, 0, 0, 0))
    hd = ImageDraw.Draw(hl)
    hd.rounded_rectangle([x0 + 1, y0 + 1, x1 - 1, y1 - 1], r, outline=pal["metal_light"] + (255,), width=max(2, w // 2))
    fade = Image.new("L", im.size, 0)
    fd = ImageDraw.Draw(fade)
    for y in range(y0, y1 + 1):
        fd.line([(x0, y), (x1, y)], fill=int(220 * max(0.0, 1 - (y - y0) / max(1, (y1 - y0) * 0.5))))
    hl.putalpha(ImageChops.multiply(hl.getchannel("A"), fade))
    im.alpha_composite(hl)



def socket(im, x, y, pal=GOATTOWN, kind="plain"):
    """The box an item sits in: (x, y) is the item's top-left GUI px; the rim is 1 px around it."""
    box = (x - 1, y - 1, x + 17, y + 17)
    x0, y0, x1, y1 = g(box)
    d = ImageDraw.Draw(im)
    fill = {"close": pal["close"], "sell": (16, 40, 22)}.get(kind, pal["socket"])
    d.rounded_rectangle([x0, y0, x1, y1], 2 * S, fill=fill)
    # inner shadow along the top and left
    inner = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ImageDraw.Draw(inner).rounded_rectangle([x0 + 2, y0 + 2, x1 + 6, y1 + 6], 2 * S, outline=(0, 0, 0, 150), width=6)
    m = Image.new("L", im.size, 0)
    ImageDraw.Draw(m).rounded_rectangle([x0, y0, x1, y1], 2 * S, fill=255)
    inner.putalpha(ImageChops.multiply(inner.getchannel("A"), m.filter(ImageFilter.GaussianBlur(0))))
    im.alpha_composite(inner.filter(ImageFilter.GaussianBlur(2)))
    if kind == "sell":
        glow = Image.new("RGBA", im.size, (120, 220, 120, 0))
        gm = Image.new("L", im.size, 0)
        ImageDraw.Draw(gm).rounded_rectangle([x0 - 6, y0 - 6, x1 + 6, y1 + 6], 3 * S, outline=150, width=8)
        glow.putalpha(gm.filter(ImageFilter.GaussianBlur(6)))
        im.alpha_composite(glow)
    metal_ring(im, box, 2, 0.75, pal)


def chevron(im, x, y, left, pal=GOATTOWN, shaft=False):
    """An arrow drawn in the socket at item (x, y); with a shaft it's the back arrow."""
    d = ImageDraw.Draw(im)
    cx, cy = (x + 8) * S, (y + 8) * S
    k = -1 if left else 1
    if shaft:
        cx += 6 * k
        d.line([(cx - 32 * k, cy), (cx + 8 * k, cy)], fill=pal["metal_dark"], width=12)
    pts = [(cx - 10 * k, cy - 18), (cx + 10 * k, cy), (cx - 10 * k, cy + 18)]
    d.line(pts, fill=pal["metal_dark"], width=12, joint="curve")
    if shaft:
        d.line([(cx - 30 * k, cy), (cx + 8 * k, cy)], fill=pal["metal"], width=7)
    d.line(pts, fill=pal["metal"], width=7, joint="curve")


def cross(im, x, y):
    d = ImageDraw.Draw(im)
    cx, cy = (x + 8) * S, (y + 8) * S
    for a, b in (((-14, -14), (14, 14)), ((-14, 14), (14, -14))):
        d.line([(cx + a[0], cy + a[1]), (cx + b[0], cy + b[1])], fill=(80, 10, 8), width=13)
        d.line([(cx + a[0], cy + a[1]), (cx + b[0], cy + b[1])], fill=(255, 238, 220), width=8)


def coin_mark(im, x, y, pal=GOATTOWN):
    """A faint coin in the sell box, so it reads as 'put things here'."""
    d = ImageDraw.Draw(im)
    cx, cy = (x + 8) * S, (y + 8) * S
    d.ellipse([cx - 20, cy - 20, cx + 20, cy + 20], outline=(70, 120, 70), width=5)
    d.ellipse([cx - 11, cy - 11, cx + 11, cy + 11], outline=(54, 96, 56), width=3)


def stud(im, cx, cy, r=2.2, pal=GOATTOWN):
    """A brass diamond stud."""
    d = ImageDraw.Draw(im)
    x, y, rr = cx * S, cy * S, r * S
    d.polygon([(x, y - rr - 2), (x + rr + 2, y), (x, y + rr + 2), (x - rr - 2, y)], fill=pal["metal_dark"])
    d.polygon([(x, y - rr), (x + rr, y), (x, y + rr), (x - rr, y)], fill=pal["metal"])
    d.polygon([(x, y - rr), (x + rr * 0.2, y - rr * 0.2), (x - rr * 0.5, y)], fill=pal["metal_light"])


def rule(im, x0, x1, y, pal=GOATTOWN):
    """A thin brass rule with a stud in the middle."""
    d = ImageDraw.Draw(im)
    d.line([(x0 * S, y * S + 1), (x1 * S, y * S + 1)], fill=pal["metal_dark"], width=4)
    d.line([(x0 * S, y * S), (x1 * S, y * S)], fill=pal["metal"], width=2)
    stud(im, (x0 + x1) / 2, y + 0.25, 1.6, pal)


def window(pal, seed):
    """The window's base, drawn once at full height and cut at TOP_H, so the top and bottom art are one board."""
    w, hh = W * S, (TOP_H + BOTTOM_H) * S
    im = cloth((w, hh), pal, seed)
    d = ImageDraw.Draw(im)
    box = [0, 0, w - 1, hh - 1]
    d.rounded_rectangle(box, 16, outline=pal["metal_dark"], width=10)
    d.rounded_rectangle([box[0] + 3, box[1] + 3, box[2] - 3, box[3] - 3], 14, outline=pal["metal"], width=4)
    d.rounded_rectangle([box[0] + 7, box[1] + 7, box[2] - 7, box[3] - 7], 10, outline=pal["metal_light"] + (90,), width=1)
    return im


def split(im):
    return im.crop((0, 0, W * S, TOP_H * S)), im.crop((0, TOP_H * S, W * S, (TOP_H + BOTTOM_H) * S))


LABEL_GREY = (64, 64, 64)  # the client's 0x404040 "Inventory" label at x 8, y 128


def strap(im, pal):
    """An iron strap across the board at the seam. Its face is the label's own grey, so the client's
    "Inventory" label (drawn over the title, no shadow) disappears into it."""
    d = ImageDraw.Draw(im)
    x0, x1 = int(3.5 * S), int((W - 3.5) * S)  # inside the brass frame, which runs on unbroken
    d.rectangle([x0, int(126.5 * S), x1, 138 * S - 1], fill=pal["shadow"])
    d.rectangle([x0, 127 * S, x1, int(137.5 * S) - 1], fill=LABEL_GREY)
    d.line([(x0, 127 * S), (x1, 127 * S)], fill=(98, 98, 94), width=2)
    d.line([(x0, int(137.5 * S) - 2), (x1, int(137.5 * S) - 2)], fill=(40, 40, 40), width=2)
    for x in (66, 110, 154):
        stud(im, x, 132.5, 1.4, pal)


def track(im, box, pal):
    """The recessed groove a segment bar sits in, with a thin brass rim."""
    x0, y0, x1, y1 = g(box)
    ImageDraw.Draw(im).rounded_rectangle([x0, y0, x1, y1], 4, fill=pal["socket"])
    metal_ring(im, box, 1, 0.5, pal)


def header(im, pal):
    """Name band at the top: a darker strip and a rule under it."""
    sh = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ImageDraw.Draw(sh).rectangle([12, 10, W * S - 12, 15 * S], fill=pal["shadow"] + (110,))
    im.alpha_composite(sh.filter(ImageFilter.GaussianBlur(6)))
    rule(im, 6, W - 6, 16, pal)
    for x in (4.5, W - 4.5):
        stud(im, x, 5, 1.8, pal)


# ------------------------------------------------------------------ screens
def hub(pal=GOATTOWN):
    """Everything sits straight on the board: sockets and text, no panels inside panels (Rob, 2026-11-02)."""
    im = window(pal, 11)
    header(im, pal)
    # portrait: one brass frame, the standing under it
    px, py = PORTRAIT
    shadow(im, (px - 1, py - 1, px + 53, py + 53), 2, pal=pal)
    metal_ring(im, (px - 1.5, py - 1.5, px + 53.5, py + 53.5), 2, 0.75, pal)
    # options, rows 0-3: an icon socket in column 3, label and hint beside it
    for r in range(4):
        socket(im, *slot_xy(3, r), pal)
    rule(im, 6, W - 6, 90, pal)
    track(im, REP_TRACK, pal)
    strap(im, pal)
    track(im, WALLET_TRACK, pal)
    # ledger over the hidden inventory: purse | wallet, memory line under them
    d = ImageDraw.Draw(im)
    mid = (LEDGER[0] + LEDGER[2]) / 2
    d.line([(mid * S, (LEDGER[1] + 4) * S), (mid * S, (LEDGER[1] + 37) * S)], fill=pal["rule"], width=2)
    x, y = bottom_xy(4, 3)
    socket(im, x, y, pal, kind="close")
    cross(im, x, y)
    for c in (1, 7):
        stud(im, 8 + 18 * c + 8, y + 8, 2.4, pal)
    return split(im)


def shop(pal=GOATTOWN):
    im = window(pal, 13)
    header(im, pal)
    for r in range(4):
        for c in range(9):
            socket(im, *slot_xy(c, r), pal)
    for c, kind in ((0, "back"), (2, "prev"), (4, "next")):
        x, y = slot_xy(c, 5)
        socket(im, x, y, pal)
        chevron(im, x, y, kind != "next", pal, shaft=kind == "back")
    x, y = slot_xy(8, 5)
    socket(im, x, y, pal, kind="sell")
    coin_mark(im, x, y, pal)
    strap(im, pal)
    for r in range(4):
        for c in range(9):
            socket(im, *bottom_xy(c, r), pal)
    return split(im)


def nav_row(im, pal):
    """Row 5: back, previous, next (the page number sits between them)."""
    for c, kind in ((0, "back"), (2, "prev"), (4, "next")):
        x, y = slot_xy(c, 5)
        socket(im, x, y, pal)
        chevron(im, x, y, kind != "next", pal, shaft=kind == "back")


def close_box(im, pal, studs=(1, 7)):
    x, y = bottom_xy(4, 3)
    socket(im, x, y, pal, kind="close")
    cross(im, x, y)
    for c in studs:
        stud(im, 8 + 18 * c + 8, y + 8, 2.4, pal)


def questlog(pal=GOATTOWN):
    """The quest log: a quest per row (status icon, title and giver, what it asks for), the details below."""
    im = window(pal, 19)
    header(im, pal)
    d = ImageDraw.Draw(im)
    for r in range(QUEST_ROWS):
        socket(im, *slot_xy(0, r), pal)
        for c in QUEST_ITEM_COLS:
            socket(im, *slot_xy(c, r), pal)
        if r < QUEST_ROWS - 1:
            y = (18 + 18 * r + 17) * S
            d.line([(27 * S, y), (113 * S, y)], fill=pal["rule"], width=1)
    nav_row(im, pal)
    strap(im, pal)
    close_box(im, pal, studs=())  # how many are tracked and the Track button are beside it
    return split(im)


# the quest log's Track button over the hotbar's last four slots, and the ribbon on the row of a quest that's tracked
TRACK_BOX = (99, 195, 71, 20)
RIBBON_X = 105


def track_button(on, pal=GOATTOWN):
    """The button's plaque without its word; [on] lit, for a quest that is tracked."""
    im = Image.new("RGBA", (TRACK_BOX[2] * S, TRACK_BOX[3] * S), (0, 0, 0, 0))
    plaque(im, (1, 1, TRACK_BOX[2] - 1.5, TRACK_BOX[3] - 1.5), dict(pal, row_top=(86, 122, 58), row=(48, 82, 42)) if on else pal)
    return im


def track_ribbon(pal=GOATTOWN):
    """A small brass bookmark, 7 x 9 GUI px."""
    im = Image.new("RGBA", (7 * S, 9 * S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.polygon([(2, 0), (25, 0), (25, 34), (13, 24), (2, 34)], fill=pal["metal_dark"])
    d.polygon([(5, 3), (22, 3), (22, 28), (13, 20), (5, 28)], fill=pal["metal"])
    d.line([(7, 4), (7, 23)], fill=pal["metal_light"], width=3)
    return im


# Questing Journal (Npc3Journal): an open book. Leather cover showing as a frame round two parchment pages, page
# stacks at the outer edges, a soft gutter (x 88, slot column 4, which holds nothing), the house strap across the
# seam as the book's binding strap (it hides the client's "Inventory" label).
# Left page: quests in rows 0-4 (cols 0-3), previous page at row 5 col 0. Right page (cols 5-8): the chosen quest,
# next page at row 5 col 8. Below the strap: what it asks for (bottom col 0, rows 0-2) on the left, the status on
# the right, and a wax seal that closes the book on the hotbar's last slot.
BOOK = dict(GOATTOWN, cloth_dark=(44, 22, 13), cloth=(92, 50, 29), shadow=(18, 8, 4), rule=(120, 84, 50))
PARCHMENT = (240, 228, 196)
PARCHMENT_EDGE = (212, 192, 150)
INK = (74, 46, 26)
INK_FADED = (140, 108, 74)
RIBBON = (168, 32, 38)
JOURNAL_PAGES = ((6, 86.5), (89.5, 170))   # x ranges of the two pages
JOURNAL_PAGE_Y = (5, TOP_H + BOTTOM_H - 6)
JOURNAL_NEED_ROWS = 3
JOURNAL_CLOSE = (8, 3)                    # bottom slot (col, row): the hotbar's last slot


def parchment_page(im, x0, x1, gutter_left):
    """One page: parchment, shaded into the gutter and a little at the outer edge, with the page stack under it."""
    y0, y1 = JOURNAL_PAGE_Y
    d = ImageDraw.Draw(im)
    out = -1 if not gutter_left else 1     # direction of the outer edge
    for k in (3, 2, 1):                     # the stack: each sheet a little further out and down
        bx0 = x0 + (k * 0.9 * out if out < 0 else 0)
        bx1 = x1 + (k * 0.9 * out if out > 0 else 0)
        d.rounded_rectangle(g((bx0, y0 + 0.3 * k, bx1, y1 + 0.9 * k)), 5, fill=lerp(PARCHMENT_EDGE, PARCHMENT, 0.25 * (3 - k)),
                            outline=lerp(INK_FADED, PARCHMENT_EDGE, 0.4), width=1)
    w, h = int((x1 - x0) * S), int((y1 - y0) * S)
    page = Image.new("RGBA", (w, h))
    pd = page.load()
    rnd = random.Random(int(x0 * 7 + 3))
    for x in range(w):
        gx = (w - 1 - x) if not gutter_left else x            # texels from the gutter
        ox = x if not gutter_left else (w - 1 - x)            # texels from the outer edge
        s = 0.22 * math.exp(-gx / 22.0) + 0.06 * math.exp(-ox / 10.0)
        col = [int(c * (1 - s * f)) for c, f in zip(PARCHMENT, (1.0, 1.1, 1.35))]
        for y in range(h):
            e = 0.05 * math.exp(-y / 10.0) + 0.06 * math.exp(-(h - 1 - y) / 12.0)
            n = rnd.randint(-1, 1)
            pd[x, y] = (int(col[0] * (1 - e)) + n, int(col[1] * (1 - e * 1.1)) + n, int(col[2] * (1 - e * 1.3)) + n, 255)
    m = Image.new("L", page.size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, w - 1, h - 1], 5, fill=255)
    im.paste(page, g((x0, y0))[:2], m)


def ink_box(im, x, y):
    """A faint inked square under an item at (x, y); 17 px, so neighbours 18 px apart keep a 1 px gap."""
    x0, y0, x1, y1 = g((x - 0.5, y - 0.5, x + 16.5, y + 16.5))
    lay = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ld = ImageDraw.Draw(lay)
    ld.rounded_rectangle([x0, y0, x1, y1], 5, fill=INK_FADED + (36,), outline=INK_FADED + (230,), width=2)
    im.alpha_composite(lay)


def ink_rule(im, x0, x1, y):
    """A thin inked rule with a small diamond in the middle."""
    d = ImageDraw.Draw(im)
    d.line([(x0 * S, y * S), (x1 * S, y * S)], fill=INK_FADED, width=2)
    cx, cy = (x0 + x1) / 2 * S, y * S
    d.polygon([(cx, cy - 6), (cx + 6, cy), (cx, cy + 6), (cx - 6, cy)], fill=INK)


def page_arrow(im, x, y, left):
    """Previous/next page: an inked ring with an arrow, centred on the slot at item (x, y)."""
    lay = Image.new("RGBA", im.size, (0, 0, 0, 0))
    cx, cy = (x + 8) * S, (y + 8) * S
    ImageDraw.Draw(lay).ellipse([cx - 30, cy - 30, cx + 30, cy + 30], fill=INK_FADED + (40,), outline=INK + (255,), width=3)
    im.alpha_composite(lay)
    d = ImageDraw.Draw(im)
    k = -1 if left else 1
    d.line([(cx - 14 * k, cy), (cx + 12 * k, cy)], fill=INK, width=6)
    d.line([(cx + 1 * k, cy - 12), (cx + 14 * k, cy), (cx + 1 * k, cy + 12)], fill=INK, width=6, joint="curve")


def wax_seal(im, x, y):
    """A red wax seal with an embossed X: closes the book. (x, y) is the slot's item corner."""
    lay = Image.new("RGBA", im.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(lay)
    cx, cy = (x + 8) * S, (y + 8) * S
    rnd = random.Random(5)
    pts = []
    for i in range(28):  # a blobby rim
        a = i / 28 * 2 * math.pi
        r = 34 + rnd.uniform(-2.5, 2.5)
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    d.polygon([(px + 3, py + 4) for px, py in pts], fill=(40, 6, 4, 140))
    d.polygon(pts, fill=(150, 28, 30, 255))
    d.ellipse([cx - 25, cy - 25, cx + 25, cy + 25], outline=(110, 16, 18, 255), width=4)
    d.ellipse([cx - 25, cy - 25, cx + 25, cy + 25], fill=(170, 40, 40, 255))
    d.arc([cx - 22, cy - 22, cx + 22, cy + 22], 200, 290, fill=(214, 92, 84, 255), width=3)
    for a, b in (((-11, -11), (11, 11)), ((-11, 11), (11, -11))):
        d.line([(cx + a[0] + 1, cy + a[1] + 2), (cx + b[0] + 1, cy + b[1] + 2)], fill=(96, 12, 14, 255), width=7)
        d.line([(cx + a[0], cy + a[1]), (cx + b[0], cy + b[1])], fill=(232, 150, 130, 255), width=5)
    im.alpha_composite(lay)


def ribbon(im, x, y0, y1):
    d = ImageDraw.Draw(im)
    xa, xb = x * S, (x + 4) * S
    sh = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ImageDraw.Draw(sh).rectangle([xa + 4, y0 * S, xb + 4, y1 * S + 8], fill=(40, 10, 6, 90))
    im.alpha_composite(sh.filter(ImageFilter.GaussianBlur(3)))
    d.rectangle([xa, y0 * S, xb, y1 * S], fill=RIBBON)
    d.line([(xa + 3, y0 * S), (xa + 3, y1 * S)], fill=(206, 70, 70), width=3)
    d.polygon([(xa, y1 * S), (xb, y1 * S), (xb, (y1 + 5) * S), ((xa + xb) / 2, (y1 + 2) * S), (xa, (y1 + 5) * S)], fill=RIBBON)


def brass_corner(im, cx, cy, sx, sy, pal):
    """A brass cap over a cover corner; (sx, sy) point into the book."""
    d = ImageDraw.Draw(im)
    p = lambda a, b: ((cx + a * sx) * S, (cy + b * sy) * S)
    d.polygon([p(0, 0), p(11, 0), p(0, 11)], fill=pal["metal_dark"])
    d.polygon([p(0.8, 0.8), p(9, 0.8), p(0.8, 9)], fill=pal["metal"])
    d.line([p(0.8, 0.8), p(9, 0.8)], fill=pal["metal_light"], width=3)
    stud(im, cx + 3.2 * sx, cy + 3.2 * sy, 1.0, pal)


def journal(pal=BOOK):
    w, hh = W * S, (TOP_H + BOTTOM_H) * S
    im = cloth((w, hh), pal, 23)
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([0, 0, w - 1, hh - 1], 16, outline=pal["shadow"], width=8)
    d.rounded_rectangle([10, 10, w - 11, hh - 11], 12, outline=(122, 72, 42), width=2)   # a tooled line in the leather
    # shadow the pages cast on the cover
    sh = Image.new("RGBA", im.size, (0, 0, 0, 0))
    y0, y1 = JOURNAL_PAGE_Y
    ImageDraw.Draw(sh).rounded_rectangle(g((4, y0 + 1, W - 4, y1 + 4)), 8, fill=(12, 5, 2, 170))
    im.alpha_composite(sh.filter(ImageFilter.GaussianBlur(10)))
    (lx0, lx1), (rx0, rx1) = JOURNAL_PAGES
    parchment_page(im, lx0, lx1, gutter_left=False)
    parchment_page(im, rx0, rx1, gutter_left=True)
    # the crease: a soft dark valley between the pages
    crease = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ImageDraw.Draw(crease).rectangle(g((86.5, y0, 89.5, y1)), fill=(70, 44, 24, 255))
    im.alpha_composite(crease.filter(ImageFilter.GaussianBlur(3)))
    for x, sx in ((0.5, 1), (W - 0.5, -1)):
        for y, sy in ((0.5, 1), (TOP_H + BOTTOM_H - 0.5, -1)):
            brass_corner(im, x, y, sx, sy, pal)
    ink_rule(im, 10, 83, 16)
    ink_rule(im, 93, 166, 16)
    ink_rule(im, 112, 147, 40)
    page_arrow(im, *slot_xy(0, 5), left=True)
    page_arrow(im, *slot_xy(8, 5), left=False)
    ribbon(im, 86, 0, 56)
    strap(im, pal)
    for r in range(JOURNAL_NEED_ROWS):
        ink_box(im, *bottom_xy(0, r))
    wax_seal(im, *bottom_xy(*JOURNAL_CLOSE))
    return split(im)


# Money screens (Npc3Money), laid out on the slot grid: the balances over row 0 (bank page: bank, the arrow's socket and
# wallet, the arrow itself is an item that turns, icon_arrow; wallet page: only the wallet, full width), pennies, silver and gold over rows 1-3 (label over cols 0-3, the coin
# and its notes in cols 4-8), the value headings and the text under them, and a socket for every slot of the player's own
# inventory below. The wallet page has one more socket, in the corner of row 5: money dropped there goes in.
MONEY_BOXES = ((7.5, 18, 78.5, 33.5), (97.5, 18, 168.5, 33.5))   # bank page, cols 0-3: the bank; cols 5-8: the wallet
WALLET_BOX = (7.5, 18, 168.5, 33.5)
MONEY_FIRST_ROW, MONEY_FIRST_COL = 1, 4
MONEY_DROP = (0, 5)
# The wallet's pages (Npc3Money): a tab for each in row 5, cols 3-8, first the coins and then the kinds of special notes.
# A page of special notes has a picture of its note over cols 0-3, its notes' sockets in row 1 from col 4 with their
# values under them, and the "Put in" button over cols 4-8 of row 3.
WALLET_TABS = (3, 4, 5, 6, 7, 8)
NOTE_FRAME = (7.5, 36, 77.5, 88)
# The list (pick_list): two columns of five, the item in a socket and its name in the columns after it.
LIST_ROWS, LIST_COLS, LIST_SPLIT = 5, (0, 5), 93.5
NOTE_AT = (12, 48)              # the 60 x 28 note picture in the frame
NOTES_ROW, PUT_ALL_ROW = 1, 3
# kind -> (picture on its page and tab, its notes' values), in SneakyEconomy's order (Lom.NOTE_KINDS)
NOTE_KINDS = {
    "spacevegas": ("Space Vegas", "special_note/casino_", ("1k", "10k", "100k", "1m"), "1k"),
    "lacka": ("Lacka", "special_note/lacka_", ("100", "1k", "10k", "100k", "1m"), "1k"),
    "princess": ("Princess", "special_note/princess_", ("10k", "100k", "1m", "100m"), "100k"),
    "micebucks": ("Mice Bucks", "cash_note/cash_", ("1", "5", "10", "25", "100"), "100"),
    "radical": ("Radical", "special_note/radical_", ("5k", "50k", "500k", "5m"), "5m"),
}


def money_box(im, box, pal=GOATTOWN):
    """A box an amount sits in: darker than a button, with a brass rim."""
    shadow(im, box, 3, blur=6, alpha=120, pal=pal)
    gradient_fill(im, box, 3, pal["panel"], pal["socket"])
    metal_ring(im, box, 3, 0.75, pal)


def money(wallet, pal=GOATTOWN, tabs=False, notes=0):
    """The bank page, or the [wallet]: with [tabs] as its pages are now, the page of a kind with that many [notes]."""
    im = window(pal, 29)
    header(im, pal)
    for box in (WALLET_BOX,) if wallet else MONEY_BOXES:
        money_box(im, box, pal)
    if wallet:
        socket(im, *slot_xy(*MONEY_DROP), pal)
    else:
        socket(im, *slot_xy(4, 0), pal)
    if tabs:
        for c in WALLET_TABS:
            socket(im, *slot_xy(c, MONEY_DROP[1]), pal)
    if notes:
        money_box(im, NOTE_FRAME, pal)
        for c in range(MONEY_FIRST_COL, MONEY_FIRST_COL + notes):
            socket(im, *slot_xy(c, NOTES_ROW), pal)
        x, y = slot_xy(MONEY_FIRST_COL, PUT_ALL_ROW)
        plaque(im, (x - 0.5, y - 0.5, x + 88.5, y + 16.5), pal)
    for r in range(MONEY_FIRST_ROW, MONEY_FIRST_ROW + (0 if notes else 3)):
        x, y = slot_xy(0, r)
        plaque(im, (x - 0.5, y - 0.5, x + 69.5, y + 16.5), pal)
        for c in range(MONEY_FIRST_COL, 9):
            socket(im, *slot_xy(c, r), pal)
    # the same board runs on into the inventory: only a rule between. The client's own "Inventory" label isn't drawn:
    # the pack blanks `container.inventory` (resources/base .../minecraft/lang/en_*.json)
    rule(im, 6, W - 6, 132.5, pal)
    for r in range(4):
        for c in range(9):
            socket(im, *bottom_xy(c, r), pal)
    # solid to the last texel: the frame's highlight is drawn see-through, and the game's own window would tint it
    solid = Image.new("RGBA", im.size, pal["metal"] + (255,))
    solid.alpha_composite(im)
    return split(solid)


def pick_list(pal=GOATTOWN):
    """A page of up to ten things by name (the wrapping papers, and SneakyDragonCoins' /dcitems): a socket in cols 0 and 5
    of rows 0-4 with the name beside it, back and the pages in row 5. Only the top: the bottom is the money screens'."""
    im = window(pal, 29)
    header(im, pal)
    for r in range(LIST_ROWS):
        for c in LIST_COLS:
            socket(im, *slot_xy(c, r), pal)
    ImageDraw.Draw(im).line([(LIST_SPLIT * S, 22 * S), (LIST_SPLIT * S, 104 * S)], fill=pal["rule"], width=2)
    nav_row(im, pal)
    solid = Image.new("RGBA", im.size, pal["metal"] + (255,))   # see money()
    solid.alpha_composite(im)
    return split(solid)[0]


def list_rim():
    """A rim around a socket of the list, 18 x 18 GUI px, in greys: the plugin's text colour tints it."""
    im = Image.new("RGBA", (18 * S, 18 * S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([0, 0, 18 * S - 1, 18 * S - 1], 2 * S, outline=(110, 110, 110), width=7)
    d.rounded_rectangle([1, 1, 18 * S - 2, 18 * S - 2], 2 * S, outline=(255, 255, 255), width=5)
    return im


def list_close(pal=GOATTOWN):
    """The red close box, to lie over the list's back socket where there is nothing to go back to."""
    im = Image.new("RGBA", (18 * S + 1, 18 * S + 1), (0, 0, 0, 0))
    socket(im, 1, 1, pal, kind="close")
    cross(im, 1, 1)
    return im.crop((0, 0, 18 * S, 18 * S))


def tab_on(pal=GOATTOWN):
    """The bright rim around the tab of the page that is open: 20 x 20 GUI px over its slot and 2 px around."""
    im = Image.new("RGBA", (20 * S, 20 * S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([0, 0, 20 * S - 1, 20 * S - 1], 8, outline=pal["metal_dark"], width=8)
    d.rounded_rectangle([2, 2, 20 * S - 3, 20 * S - 3], 7, outline=pal["metal_light"], width=5)
    return im


def note_picture(assets: Path, kind, size=None):
    """The front of a kind's note, 120 x 56 texels as its item has it."""
    _, texture, _, shown = NOTE_KINDS[kind]
    plugin = "sneakywishes" if kind == "micebucks" else "sneakyeconomy"
    folder = assets.parents[3] / f"{plugin}/resourcepack/assets/lom/textures/item"
    return Image.open(folder / f"{texture}{size or shown}.png").convert("RGBA").crop((0, 0, 120, 56))


def plaque(im, box, pal=GOATTOWN):
    """An option button: a recessed strip with a soft top light and a thin brass rim."""
    shadow(im, box, 2, blur=6, alpha=120, pal=pal)
    gradient_fill(im, box, 2, pal["row_top"], pal["row"])
    metal_ring(im, box, 2, 0.6, pal)


def badge(im, cx, cy, pal=GOATTOWN, r=5.5, number=None):
    """A round brass coin with the option's number struck into it (drawn here, centred, so it lines up)."""
    d = ImageDraw.Draw(im)
    x, y, rr = cx * S, cy * S, r * S
    d.ellipse([x - rr - 2, y - rr - 1, x + rr + 2, y + rr + 3], fill=pal["shadow"])
    d.ellipse([x - rr, y - rr, x + rr, y + rr], fill=pal["metal_dark"])
    d.ellipse([x - rr + 3, y - rr + 3, x + rr - 3, y + rr - 3], fill=pal["metal"])
    d.arc([x - rr + 5, y - rr + 5, x + rr - 5, y + rr - 5], 200, 300, fill=pal["metal_light"], width=3)
    if number is not None:
        f = ImageFont.truetype(TEXT_TTF, 34)
        d.text((x + 2, y + 3), str(number), font=f, fill=pal["metal_dark"], anchor="mm")
        d.text((x, y + 1), str(number), font=f, fill=(48, 30, 8), anchor="mm")


def talk_base(pal=GOATTOWN):
    """The talk window without its options: header, portrait frame, a speech tail toward the text, strap, close."""
    im = window(pal, 17)
    header(im, pal)
    px, py = PORTRAIT
    shadow(im, (px - 1, py - 1, px + 53, py + 53), 2, pal=pal)
    metal_ring(im, (px - 1.5, py - 1.5, px + 53.5, py + 53.5), 2, 0.75, pal)
    # a little brass tail from the portrait toward the speech
    d = ImageDraw.Draw(im)
    tx, ty = (px + 55) * S, (py + 10) * S
    d.polygon([(tx, ty - 10), (tx + 14, ty), (tx, ty + 10)], fill=pal["metal_dark"])
    d.polygon([(tx, ty - 6), (tx + 9, ty), (tx, ty + 6)], fill=pal["metal"])
    strap(im, pal)
    x, y = bottom_xy(4, 3)
    socket(im, x, y, pal, kind="close")
    cross(im, x, y)
    for c in (1, 7):
        stud(im, 8 + 18 * c + 8, y + 8, 2.4, pal)
    return im


def talk(pal=GOATTOWN):
    """[top, bottom while typing, bottom with 1 / 2 / 3 options]; the top is the same for all of them."""
    base = talk_base(pal)
    top, typing = split(base)
    bottoms = [typing]
    for n in (1, 2, 3):
        im = base.copy()
        if n == 1:
            plaque(im, (7, TALK_ROWS[1] - 0.5, 169, TALK_ROWS[1] + 16.5), pal)
        elif n == 2:
            for x0, x1 in TALK_CARDS:
                plaque(im, (x0, TALK_ROWS[0] - 0.5, x1, TALK_ROWS[2] + 16.5), pal)
            mid = (TALK_CARDS[0][1] + TALK_CARDS[1][0]) / 2
            dd = ImageDraw.Draw(im)
            dd.line([(mid * S, (TALK_ROWS[0] + 4) * S), (mid * S, (TALK_ROWS[2] + 12) * S)], fill=pal["rule"], width=2)
            stud(im, mid, (TALK_ROWS[0] + TALK_ROWS[2] + 16) / 2, 2.0, pal)
        else:
            for i, y in enumerate(TALK_ROWS):
                plaque(im, (7, y - 0.5, 169, y + 16.5), pal)
                badge(im, 14, y + 8, pal, number=i + 1)
        bottoms.append(split(im)[1])
    return [top] + bottoms


def portrait_bg(size=208, pal=GOATTOWN):
    """Behind the portrait: a warm lamp glow fading to the alcove's dark green."""
    im = Image.new("RGBA", (size, size))
    px = im.load()
    for y in range(size):
        for x in range(size):
            dx, dy = (x - size * 0.45) / size, (y - size * 0.38) / size
            t = max(0.0, 1 - math.sqrt(dx * dx + dy * dy) * 1.7)
            c = lerp((10, 22, 16), (112, 92, 52), t * t)
            px[x, y] = c + (255,)
    return im


def portrait_default(pal=GOATTOWN):
    im = portrait_bg(208, pal)
    d = ImageDraw.Draw(im)
    d.ellipse([64, 40, 144, 124], fill=(18, 28, 22))
    d.rounded_rectangle([34, 120, 174, 260], 60, fill=(18, 28, 22))
    return im


def portraits(tex):
    """Every portrait, rendered from its skin; without the skin sources (another checkout, a worktree) the portrait
    already in the pack at tex is kept."""
    # mirrored so the NPC faces right, toward the option plaques (Rob, 2026-11-02)
    npcs_json = SKINS / "npcs.json"
    npcs = {n["id"]: n for n in json.loads(npcs_json.read_text(encoding="utf-8"))} if npcs_json.exists() else {}
    out = {}
    for name, npc_id in PORTRAITS.items():
        if npc_id is None:
            out[name] = portrait_default()
            continue
        if isinstance(npc_id, str) and npc_id.startswith("pic:"):  # a drawn picture, see-through, already facing right
            bg = portrait_bg().convert("RGBA")
            bg.alpha_composite(Image.open(ROOT / "npc3_art" / f"{npc_id[4:]}.png").convert("RGBA").resize(bg.size, Image.NEAREST))
            out[name] = bg
            continue
        source = UR_SKINS / f"{npc_id[3:]}.png" if isinstance(npc_id, str) and npc_id.startswith("ur:") else (
            SKINS / npcs[npc_id]["file"] if npc_id in npcs else None)
        if source is None or not source.exists():
            out[name] = Image.open(tex / f"portrait_{name}.png").convert("RGBA")
            continue
        if isinstance(npc_id, str) and npc_id.startswith("ur:"):
            slug = npc_id[3:]
            slim = json.loads((UR_SKINS / "mineskin.json").read_text(encoding="utf-8")).get(slug, {}).get("variant")
            # not on MineSkin: slim skins leave the arm's fourth column empty
            slim = slim == "slim" if slim else Image.open(source).convert("RGBA").getpixel((55, 25))[3] == 0
            out[name] = ImageOps.mirror(portrait_from_skin(UR_SKINS / f"{slug}.png", background=portrait_bg(), slim=slim))
            continue
        npc = npcs[npc_id]
        out[name] = ImageOps.mirror(portrait_from_skin(SKINS / npc["file"], background=portrait_bg(), slim=npc["slim"]))
    return out


# ------------------------------------------------------------------ fonts
LINE_CELL, LINE_H, LINE_BASE, LINE_SIZE = 32, 8, 26, 30
NAME_CELL, NAME_H, NAME_BASE, NAME_SIZE = 44, 11, 36, 42
NAME_Y = 4
LINES = range(5, 223)  # one font per container y; below 5 the ascent would exceed the glyph height
COLUMNS = 16
BAR_FULL, BAR_EMPTY = 0xE101, 0xE102
SHIFT_BASE = 0xE110  # E110-E117: -1 .. -128, E118-E11F: +1 .. +128
SPACE = 3
KERN = 0xE120        # -1: the plugin puts it after every glyph, undoing the client's +1, so letters sit at their own spacing
ART_BASE = 0xE200    # hub top, hub bottom, shop top, shop bottom, talk top, talk bottom (typing, 1, 2, 3 options), quest, journal, bank top, bank/wallet bottom, wallet top (full: E210 is taken)
# the wallet's pages: names for their tops (only keys of the tile lines, never drawn), and the pictures that are one glyph
# each: the open tab's rim and each kind's note
WALLET_ART_BASE = 0xE3F0
TAB_ON = 0xE500
NOTE_BASE = 0xE501
# the list, in codes of their own that stay put whatever is added elsewhere (SneakyDragonCoins draws it too): the name of
# its top in the tile lines, its tiles, then the rim of each row and the close box
LIST_ART = 0xE3F3
LIST_TILE_BASE = 0xE600
LIST_RIM, LIST_CLOSE = 0xE640, 0xE645
PORTRAIT_BASE = 0xE400  # one glyph per PORTRAITS entry, after the window tiles
# Each window half is cut into TILE x TILE texel glyphs from TILE_BASE on: the vanilla font atlas is 256x256 per page, so a
# whole 704 px half only rendered while ImmediatelyFast's atlas resizing was on (it turns off for packs with text shaders).
TILE = 128
TILE_BASE = 0xE220
# portrait name -> the Citizens NPC id whose skin it renders (SKINS/npcs.json). Order is the glyph order: append only,
# and keep Npc3Layout.portraits in step. Jimmy is the orange-armour one (Citizens 23).
PORTRAITS = {
    "default": None, "carl": 16, "mrchapeau": 10, "rina": 11, "valerian": 14, "lyra": 12, "willow": 13, "nadiya": 15,
    "cindilyn": 17, "valeree": 18, "lionel": 19, "cynthia": 20, "talon": 21, "john": 22, "jimmy": 23, "vivian": 69,
    "darrius": 5, "minotaur": 7,
    # UR beach NPCs (Citizens 420-439): skins from skins/out/npc/<slug>.png in the workspace, not the knowledge base
    "ur_sallazhar_sintour": "ur:sallazhar_sintour",
    "ur_gwyneth_sunsword": "ur:gwyneth_sunsword",
    "ur_kallark_gandolin": "ur:kallark_gandolin",
    "ur_trusty_neconni": "ur:trusty_neconni",
    "ur_davey_dave_davidson": "ur:davey_dave_davidson",
    "ur_xavius_barringster": "ur:xavius_barringster",
    "ur_galen_sunsword": "ur:galen_sunsword",
    "ur_lann_mcroberts": "ur:lann_mcroberts",
    "ur_johnny_feo": "ur:johnny_feo",
    "ur_nisovin": "ur:nisovin",
    "ur_friar_veseran": "ur:friar_veseran",
    "ur_coober": "ur:coober",
    "ur_trandon_barringster": "ur:trandon_barringster",
    "ur_phinease_barringster": "ur:phinease_barringster",
    "ur_ca_rell": "ur:ca_rell",
    "ur_templeton_barringster_vii": "ur:templeton_barringster_vii",
    "ur_virgo_sunsword": "ur:virgo_sunsword",
    "ur_jenathorn_barringster": "ur:jenathorn_barringster",
    "ur_cecilia_briggs": "ur:cecilia_briggs",
    "ur_fox_sunsword": "ur:fox_sunsword",
    "jessebelle": "ur:jessebelle_bellini",  # the Grove's florist (slim; not on MineSkin)
    "ursa": "pic:ursa",  # Ursa Arkadios is a ModelEngine bear, so his picture is npc3_art/ursa.png (workspace models/ursa_arkadios)
    "professoroakley": "pic:professoroakley",  # a SneakySneakymon mannequin, not a Citizens NPC (workspace reference/jimmy/professor_oakley)
}
PORTRAIT_ORDER = list(PORTRAITS)  # Npc3Portraits


def text_cell(code, cell, base, size):
    f = ImageFont.truetype(TEXT_TTF, size)
    im = Image.new("RGBA", (cell, cell), (0, 0, 0, 0))
    if code in (BAR_FULL, BAR_EMPTY):
        d = ImageDraw.Draw(im)
        d.rectangle([0, 11, 9, 25], fill=(255, 255, 255, 255))  # full and empty differ only by the plugin's colour
        return im
    glyph = Image.new("L", (cell, cell), 0)
    left = max(0, -f.getbbox(chr(code), anchor="ls")[0])  # keep the left bearing: with KERN that's the letter gap
    ImageDraw.Draw(glyph).text((left, base), chr(code), font=f, fill=255, anchor="ls")
    glyph = glyph.point(lambda v: 255 if v >= 110 else 0)
    # a dark drop shadow half a pixel down-right, tinted with the text (texture grey x text colour)
    # shifted without wrapping (ImageChops.offset wrapped descenders round to the cell's top: stray dots over letters)
    sh = Image.new("L", (cell, cell), 0)
    sh.paste(glyph.crop((0, 0, cell - 2, cell - 2)), (2, 2))
    # a soft half-transparent grey, not black (Rob, 2026-12-03)
    dark = Image.new("RGBA", (cell, cell), (48, 48, 48, 255))
    dark.putalpha(sh.point(lambda v: v * 128 // 255))
    im.alpha_composite(dark)
    white = Image.new("RGBA", (cell, cell), (255, 255, 255, 255))
    white.putalpha(glyph)
    im.alpha_composite(white)
    return im


def advance(im, height):
    a = im.getchannel("A")
    bbox = a.getbbox()
    width = bbox[2] if bbox else 0
    return int(0.5 + width * height / im.height) + 1


def sheet(codes, cell, base, size):
    rows = (len(codes) + COLUMNS - 1) // COLUMNS
    im = Image.new("RGBA", (cell * COLUMNS, cell * rows), (0, 0, 0, 0))
    cells = {}
    for i, code in enumerate(codes):
        c = text_cell(code, cell, base, size)
        cells[code] = c
        im.alpha_composite(c, ((i % COLUMNS) * cell, (i // COLUMNS) * cell))
    return im, cells


def sheet_rows(codes):
    out = []
    for r in range((len(codes) + COLUMNS - 1) // COLUMNS):
        row = "".join(chr(c) for c in codes[r * COLUMNS:(r + 1) * COLUMNS])
        out.append(row + "\u0000" * (COLUMNS - len(row)))
    return out


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=True, indent=1) + "\n", encoding="utf-8")


def build(assets: Path):
    tex = assets / "textures/font/npc3"
    tex.mkdir(parents=True, exist_ok=True)
    (hub_top, hub_bottom), (shop_top, shop_bottom) = hub(), shop()
    talk_top, *talk_bottoms = talk()
    arts = [("hub_top", hub_top, 0), ("hub_bottom", hub_bottom, TOP_H), ("shop_top", shop_top, 0), ("shop_bottom", shop_bottom, TOP_H),
            ("talk_top", talk_top, 0)] + [(f"talk_bottom_{n}", im, TOP_H) for n, im in enumerate(talk_bottoms)]
    # appended after the talk art (E209-E20A), so the older glyphs keep their codes
    quest_top, quest_bottom = questlog()
    arts += [("quest_top", quest_top, 0), ("quest_bottom", quest_bottom, TOP_H)]
    # the Questing Journal book (E20B-E20C), appended after the quest log
    journal_top, journal_bottom = journal()
    arts += [("journal_top", journal_top, 0), ("journal_bottom", journal_bottom, TOP_H)]
    # the money screens (E20D-E20F), appended after the journal: the bank page's top, the bottom both share, the wallet's top
    bank_top, money_bottom = money(wallet=False)
    arts += [("bank_top", bank_top, 0), ("bank_bottom", money_bottom, TOP_H), ("wallet_top", money(wallet=True)[0], 0)]
    # wallet_top is for jars from before the wallet had pages; drop it once live has this build
    keys = [ART_BASE + i for i in range(len(arts))]
    pages = [("wallet_coins_top", money(True, tabs=True)[0], 0)] + [(f"wallet_notes_{n}_top", money(True, tabs=True, notes=n)[0], 0) for n in (4, 5)]
    keys += [WALLET_ART_BASE + i for i in range(len(pages))]
    arts += pages
    keys.append(LIST_ART)
    arts.append(("list_top", pick_list(), 0))
    providers, widths, art_images, tiles = [], {}, {}, []
    code = TILE_BASE
    for key, (name, im, y) in zip(keys, arts):
        art_images[name] = im
        if key == LIST_ART:
            assert code <= WALLET_ART_BASE, "the window tiles run into the codes after them"
            code = LIST_TILE_BASE
        for ty in range(0, im.height, TILE):
            for tx in range(0, im.width, TILE):
                tile = im.crop((tx, ty, min(tx + TILE, im.width), min(ty + TILE, im.height)))
                if not tile.getchannel("A").getbbox():
                    continue
                tile.save(tex / f"{name}_{tx // TILE}_{ty // TILE}.png", optimize=True)
                providers.append({"type": "bitmap", "file": f"lom:font/npc3/{name}_{tx // TILE}_{ty // TILE}.png",
                                  "height": tile.height // S, "ascent": 13 - y - ty // S, "chars": [chr(code)]})
                widths[code] = advance(tile, tile.height // S)
                tiles.append((key, code, tx // S))
                code += 1
    assert code <= LIST_RIM, "the list's tiles run into its rims"
    rim, close = list_rim(), list_close()
    art_images.update(list_rim=rim, list_close=close)
    rim.save(tex / "list_rim.png", optimize=True)
    close.save(tex / "list_close.png", optimize=True)
    for char, name, row in [(LIST_RIM + r, "list_rim", r) for r in range(LIST_ROWS)] + [(LIST_CLOSE, "list_close", 5)]:
        providers.append({"type": "bitmap", "file": f"lom:font/npc3/{name}.png", "height": 18, "ascent": 13 - (slot_xy(0, row)[1] - 1), "chars": [chr(char)]})
        widths[char] = 19
    single = [("wallet_tab_on", tab_on(), slot_xy(0, MONEY_DROP[1])[1] - 2)]
    single += [(f"note_{kind}", note_picture(assets, kind).resize((240, 112), Image.NEAREST), NOTE_AT[1]) for kind in NOTE_KINDS]
    single += [(name, track_button(on), TRACK_BOX[1]) for name, on in (("track_button", False), ("track_button_on", True))]
    single += [("track_ribbon", track_ribbon(), slot_xy(0, r)[1] - 1) for r in range(QUEST_ROWS)]
    for i, (name, im, y) in enumerate(single):
        art_images[name] = im
        im.save(tex / f"{name}.png", optimize=True)
        providers.append({"type": "bitmap", "file": f"lom:font/npc3/{name}.png", "height": im.height // S, "ascent": 13 - y, "chars": [chr(TAB_ON + i)]})
        widths[TAB_ON + i] = advance(im, im.height // S)
    pics = portraits(tex)
    for i, name in enumerate(PORTRAIT_ORDER):
        pics[name].save(tex / f"portrait_{name}.png", optimize=True)
        providers.append({"type": "bitmap", "file": f"lom:font/npc3/portrait_{name}.png", "height": 52, "ascent": 13 - PORTRAIT[1], "chars": [chr(PORTRAIT_BASE + i)]})
        widths[PORTRAIT_BASE + i] = 53
    # jars from before 2026-11-27 put default and carl at E210/E211; keep those chars working until live has this build
    for i, name in enumerate(["default", "carl"]):
        providers.append({"type": "bitmap", "file": f"lom:font/npc3/portrait_{name}.png", "height": 52, "ascent": 13 - PORTRAIT[1], "chars": [chr(0xE210 + i)]})
        widths[0xE210 + i] = 53
    write_json(assets / "font/npc3/art.json", {"providers": providers})

    shifts = {chr(SHIFT_BASE + i): -(1 << i) for i in range(8)}
    shifts.update({chr(SHIFT_BASE + 8 + i): 1 << i for i in range(8)})
    shifts[chr(KERN)] = -1
    space = {"type": "space", "advances": {" ": SPACE, **shifts}}

    codes = list(range(33, 127)) + [BAR_FULL, BAR_EMPTY]
    line_sheet, line_cells = sheet(codes, LINE_CELL, LINE_BASE, LINE_SIZE)
    line_sheet.save(tex / "text.png", optimize=True)
    money_pics = money_symbols(assets)
    for y in LINES:
        write_json(assets / f"font/npc3/line_{y}.json", {"providers": [
            space, {"type": "bitmap", "file": "lom:font/npc3/text.png", "height": LINE_H, "ascent": 13 - y, "chars": sheet_rows(codes)}]
            + money_providers(y)})
    name_codes = list(range(33, 127))
    name_sheet, name_cells = sheet(name_codes, NAME_CELL, NAME_BASE, NAME_SIZE)
    name_sheet.save(tex / "name.png", optimize=True)
    write_json(assets / "font/npc3/name.json", {"providers": [
        space, {"type": "bitmap", "file": "lom:font/npc3/name.png", "height": NAME_H, "ascent": 13 - NAME_Y, "chars": sheet_rows(name_codes)}]})

    widths[32] = SPACE
    for code, c in line_cells.items():
        widths[code] = advance(c, LINE_H) - 1
    for code, pic in money_pics.items():
        widths[code] = advance(pic, MONEY_H) - 1
    name_widths = {32: SPACE, **{code: advance(c, NAME_H) - 1 for code, c in name_cells.items()}}
    WIDTHS.write_text(
        "# Generated by tools/npc3_art.py: codepoint and advance (GUI px) of each lom:npc3 glyph (text glyphs net of their KERN); 'name' lines are the header font.\n"
        + "".join(f"{c} {w}\n" for c, w in sorted(widths.items()))
        + "".join(f"name {c} {w}\n" for c, w in sorted(name_widths.items()))
        + "".join(f"tile {art} {c} {dx}\n" for art, c, dx in tiles),
        encoding="utf-8",
    )
    return art_images, pics, widths, line_cells, name_widths, name_cells


# SneakyEconomy's money symbols (MoneyText writes them after counts): one 8x8 PNG each in its font lom:money
# (craftengine-resources plugins/sneakyeconomy, written by its tools/money_glyphs.py). The line fonts reference those
# PNGs, not copies. Each symbol's bottom row sits on the row the line font's digits end in, so it reaches a pixel above
# the text's top (ascent 14 - y): from y 6 down, since an ascent can't be more than the glyph's height.
MONEY_SYMBOLS = {0xED60: "gold", 0xED61: "silver", 0xED62: "penny", 0xED63: "dragon_coin", 0xED64: "street_cred"}
MONEY_H = 8
MONEY_RISE = 1          # GUI px the symbol starts above the text's top
MONEY_FIRST_LINE = 6


def money_symbols(assets: Path):
    """code -> the economy's symbol PNG, read from the sneakyeconomy plugin folder beside this one."""
    folder = assets.parents[3] / "sneakyeconomy/resourcepack/assets/lom/textures/font/money"
    return {code: Image.open(folder / f"{name}.png").convert("RGBA") for code, name in MONEY_SYMBOLS.items()}


def money_providers(y):
    if y < MONEY_FIRST_LINE:
        return []
    return [{"type": "bitmap", "file": f"lom:font/money/{name}.png", "height": MONEY_H, "ascent": 13 - y + MONEY_RISE,
             "chars": [chr(code)]} for code, name in MONEY_SYMBOLS.items()]


# ------------------------------------------------------------------ preview (sample text placed like Npc3Screen)
def draw(canvas, cells, widths, x, y, text, color, height=LINE_H, cell=LINE_CELL):
    for ch in text:
        code = ord(ch)
        if code in MONEY_SYMBOLS and code in cells:  # a money symbol keeps its own colours (the plugin draws it white)
            canvas.alpha_composite(cells[code], (int(x * S), int((y - MONEY_RISE) * S)))
        elif code in cells:
            c = cells[code]
            tinted = Image.new("RGBA", c.size)
            r, gg, b, a = c.split()
            tinted = Image.merge("RGBA", (
                r.point(lambda v: v * color[0] // 255), gg.point(lambda v: v * color[1] // 255), b.point(lambda v: v * color[2] // 255), a))
            canvas.alpha_composite(tinted, (int(x * S), int(y * S) + (0 if height == LINE_H else 0)))
        x += widths.get(code, 0)
    return x


def width_of(widths, text):
    return sum(widths.get(ord(c), 0) for c in text)


def bar(out, cells, widths, ox, x, y, segments, fraction, colour):
    for k in range(segments):
        full = k < int(segments * fraction)
        x = draw(out, cells, widths, ox + x, 8 + y, chr(BAR_FULL if full else BAR_EMPTY), colour if full else (52, 74, 50)) - ox


def talk_wrap(widths, text):
    """Speech -> pages of lines, the way Npc3Talk and the Dashboard's dialogue editor wrap it (keep the three in step)."""
    def room(i):
        return TALK_RIGHT - (TALK_NARROW_X if i < TALK_NARROW else TALK_WIDE_X)
    pages, lines = [], []
    def push(line):
        nonlocal lines
        lines.append(line)
        if len(lines) == TALK_LINES:
            pages.append(lines)
            lines = []
    for para in text.split(chr(10)):
        line = ""
        for word in para.split(" "):
            cand = word if not line else line + " " + word
            if width_of(widths, cand) <= room(len(lines)):
                line = cand
                continue
            if line:
                push(line)
            line = word
            while width_of(widths, line) > room(len(lines)):
                cut = line
                while len(cut) > 1 and width_of(widths, cut) > room(len(lines)):
                    cut = cut[:-1]
                push(cut)
                line = line[len(cut):]
        push(line)
    if lines:
        pages.append(lines)
    return pages


def talk_line_x(i):
    return TALK_NARROW_X if i < TALK_NARROW else TALK_WIDE_X


def preview(path, built):
    art, pics, widths, cells, nwidths, ncells = built
    pad = 8
    out = Image.new("RGBA", ((W * 4 + pad * 5) * S, (TOP_H + BOTTOM_H + pad * 2) * S), (24, 24, 28, 255))
    items = Image.new("RGBA", (16 * S, 16 * S), (0, 0, 0, 0))
    ImageDraw.Draw(items).rounded_rectangle([8, 8, 56, 56], 10, fill=(150, 110, 60, 255))

    def T(ox, x, y, s, col):
        return draw(out, cells, widths, ox + x, pad + y, s, col)

    def R(ox, x, y, s, col):
        return T(ox, x - width_of(widths, s), y, s, col)

    def C(ox, x, y, s, col):
        return T(ox, x - width_of(widths, s) // 2, y, s, col)

    for i, page in enumerate(("hub", "shop")):
        ox = pad + i * (W + pad)
        out.alpha_composite(art[f"{page}_top"], (ox * S, pad * S))
        out.alpha_composite(art[f"{page}_bottom"], (ox * S, (pad + TOP_H) * S))
        draw(out, ncells, nwidths, ox + 9, pad + NAME_Y, "Carl the Kobold", GOLD, NAME_H, NAME_CELL)
        T(ox, 8, 128, "Inventory", LABEL_GREY)  # stand-in for the client's label; it should vanish into the strap
        if page == "hub":
            if 9 + width_of(nwidths, "Carl the Kobold") + 8 + width_of(widths, "Goat Town Merchant") <= 167:
                R(ox, 167, 6, "Goat Town Merchant", MUTED)
            out.alpha_composite(pics["carl"], ((ox + PORTRAIT[0]) * S, (pad + PORTRAIT[1]) * S))
            C(ox, 32, 77, "Stranger", GOLD)
            for r, (label, hint) in enumerate((("Browse wares", "See what's for sale"), ("Sell goods", "Trade goods for coin"), ("Farewell", "Be on your way"))):
                x, y = slot_xy(3, r)
                out.alpha_composite(items, ((ox + x) * S, (pad + y) * S))
                T(ox, 83, y, label, CREAM)
                T(ox, 83, y + 8, hint, MUTED)
            T(ox, 10, 94, "Reputation", GOLD)
            R(ox, 166, 94, "0 / 100", CREAM)
            bar(out, cells, widths, ox, 10, 104, 52, 0.06, GOLD)
            T(ox, 10, 114, "10 more to become Familiar", MUTED)
            T(ox, 10, 141, "Your Wallet", GOLD)
            for k, (line, col) in enumerate((("Silver: 13,164", (210, 214, 218)), ("Gold: 1,288", (255, 201, 60)), ("Dragon Coins: 417", (255, 138, 128)))):
                T(ox, 10, 151 + 9 * k, line, col)
            T(ox, 93, 141, "Carl's Wallet", GOLD)
            bar(out, cells, widths, ox, 93, 153, 24, 0.7, (95, 211, 95))
            C(ox, 88, 181, "You last bought Bread here", MUTED)
        else:
            R(ox, 167, 6, "Wares", MUTED)
            for k in range(13):
                x, y = slot_xy(k % 9, k // 9)
                out.alpha_composite(items, ((ox + x) * S, (pad + y) * S))
            T(ox, 10, 94, "Wallet", GOLD)
            T(ox, 10 + width_of(widths, "Wallet") + 4, 94, "1,288 Gold", CREAM)
            R(ox, 166, 94, "1,000 Gold", CREAM)
            R(ox, 166 - width_of(widths, "1,000 Gold") - 4, 94, "Till", GOLD)
            C(ox, 70, 112, "1 / 2", CREAM)
            R(ox, 147, 112, "Sell", GOLD)
    speech = ("Oi, you again! Every week the same face at my counter. Fine, fine. Carl has a soft spot for regulars, "
              "and an even softer spot for regulars with coin. What'll it be?")
    for i, opts in enumerate(([("What do you sell?"), ("Got anything for free?"), ("Goodbye, Carl.")],
                              [("Tell me about the sewers under Goat Town."), ("Never mind, I'll be off.")])):
        ox = pad + (2 + i) * (W + pad)
        out.alpha_composite(art["talk_top"], (ox * S, pad * S))
        out.alpha_composite(art[f"talk_bottom_{len(opts)}"], (ox * S, (pad + TOP_H) * S))
        draw(out, ncells, nwidths, ox + 9, pad + NAME_Y, "Carl the Kobold", GOLD, NAME_H, NAME_CELL)
        out.alpha_composite(pics["carl"], ((ox + PORTRAIT[0]) * S, (pad + PORTRAIT[1]) * S))
        for k, line in enumerate(talk_wrap(widths, speech)[0]):
            T(ox, talk_line_x(k), TALK_LINE_Y0 + TALK_LINE_STEP * k, line, CREAM)
        if len(opts) == 3:
            for k, o in enumerate(opts):
                C(ox, 15, TALK_ROWS[k] + 4, str(k + 1), (60, 40, 12))
                T(ox, 24, TALK_ROWS[k] + 4, o, CREAM)
        else:
            for (x0, x1), o in zip(TALK_CARDS, opts):
                lines = card_wrap(widths, o, x1 - x0 - 8)
                y0 = TALK_ROWS[0] + (54 - (len(lines) * 10 - 2)) // 2
                for k, line in enumerate(lines):
                    C(ox, (x0 + x1) // 2, y0 + 10 * k, line, CREAM)
    out.save(path)


def quest_preview(path, built):
    """The quest log with sample text, placed like Npc3QuestLog."""
    art, pics, widths, cells, nwidths, ncells = built
    pad = 8
    out = Image.new("RGBA", ((W + pad * 2) * S, (TOP_H + BOTTOM_H + pad * 2) * S), (24, 24, 28, 255))
    items = Image.new("RGBA", (16 * S, 16 * S), (0, 0, 0, 0))
    ImageDraw.Draw(items).rounded_rectangle([8, 8, 56, 56], 10, fill=(150, 110, 60, 255))

    def T(ox, x, y, s, col):
        return draw(out, cells, widths, ox + x, pad + y, s, col)

    def R(ox, x, y, s, col):
        return T(ox, x - width_of(widths, s), y, s, col)

    def C(ox, x, y, s, col):
        return T(ox, x - width_of(widths, s) // 2, y, s, col)

    def item(ox, x, y):
        out.alpha_composite(items, ((ox + x) * S, (pad + y) * S))

    ox = pad
    out.alpha_composite(art["quest_top"], (ox * S, pad * S))
    out.alpha_composite(art["quest_bottom"], (ox * S, (pad + TOP_H) * S))
    draw(out, ncells, nwidths, ox + 9, pad + NAME_Y, "Quest Log", GOLD, NAME_H, NAME_CELL)
    R(ox, 167, 6, "6 on the go", MUTED)
    rows = (("Jimmy's Lunch", "Jimmy Brickton", GOLD, 2), ("Five Rats", "Jimmy Brickton", (140, 214, 120), 1),
            ("The Mixtape", "Jimmy Slums", (140, 214, 120), 1),
            ("The Long Way Home", "Royal Jimmy", (140, 214, 120), 0), ("Goat Census", "Goat Town Jimmy", (140, 214, 120), 3))
    for r, (title, sub, col, n) in enumerate(rows):
        x, y = slot_xy(0, r)
        item(ox, x, y)
        T(ox, 28, y, title, col)
        T(ox, 28, y + 8, sub, CREAM if r == 0 else MUTED)
        for c in QUEST_ITEM_COLS[:n]:
            item(ox, *slot_xy(c, r))
    C(ox, 70, 112, "1 / 2", CREAM)
    T(ox, 8, 128, "Inventory", LABEL_GREY)
    T(ox, 10, 141, "Jimmy's Lunch", GOLD)
    R(ox, 166, 141, "Jimmy Brickton", MUTED)
    for k, line in enumerate(("Jimmy's starving and the pizza place won't", "deliver to his alley. Bring him a boxed pizza", "and a cola before he eats a brick.")):
        T(ox, 10, 152 + 10 * k, line, CREAM)
    C(ox, 88, 185, "Take it to Jimmy Brickton", (140, 214, 120))
    for r in (0, 2):
        out.alpha_composite(art["track_ribbon"], ((ox + RIBBON_X) * S, (pad + slot_xy(0, r)[1] - 1) * S))
    out.alpha_composite(art["track_button_on"], ((ox + TRACK_BOX[0]) * S, (pad + TRACK_BOX[1]) * S))
    C(ox, TRACK_BOX[0] + 35, 201, "Untrack", CREAM)
    T(ox, 10, 201, "Tracked 2/5", MUTED)
    out.save(path)

    # the window again with a quest that isn't tracked chosen, and five tracked already
    both = Image.new("RGBA", (out.width * 2, out.height), (24, 24, 28, 255))
    both.alpha_composite(out)
    for r in (0, 1):  # the chosen row's NPC is the light one
        T(ox, 28, slot_xy(0, r)[1] + 8, rows[r][1], CREAM if r == 1 else MUTED)
    for r in (3, 4):
        out.alpha_composite(art["track_ribbon"], ((ox + RIBBON_X) * S, (pad + slot_xy(0, r)[1] - 1) * S))
    out.alpha_composite(art["quest_bottom"], (ox * S, (pad + TOP_H) * S))
    T(ox, 8, 128, "Inventory", LABEL_GREY)
    T(ox, 10, 141, "Five Rats", (140, 214, 120))
    R(ox, 166, 141, "Jimmy Brickton", MUTED)
    T(ox, 10, 152, "Jimmy wants five rats. Don't ask.", CREAM)
    C(ox, 88, 185, "Five tracked already. Untrack one first.", (224, 71, 60))
    out.alpha_composite(art["track_button"], ((ox + TRACK_BOX[0]) * S, (pad + TRACK_BOX[1]) * S))
    C(ox, TRACK_BOX[0] + 35, 201, "Track", GOLD)
    T(ox, 10, 201, "Tracked 5/5", MUTED)
    both.alpha_composite(out, (out.width, 0))
    both.save(path)


MONEY_LABELS = ("1", "1k", "10k", "100k", "1m")
MONEY_ROWS = (("penny", "Penny"), ("silver", "Silver"), ("gold", "Gold"))


def money_pictures(assets: Path):
    """(coin, column) -> the coin's or note's inventory picture, for the previews only: the game draws the items' own models."""
    root = assets.parents[4] / "resources/items/resourcepack/assets/lom/textures/item"
    out = {}
    for coin, _ in MONEY_ROWS:
        flat = Image.open(root / f"items/{'copper' if coin == 'penny' else coin}_coin.png").convert("RGBA").resize((16 * S, 16 * S), Image.LANCZOS)
        out[coin, 0] = flat
        for c, size in enumerate(MONEY_LABELS[1:], 1):
            sheet = Image.open(root / f"monica_note/engraved_{coin}_{size}.png").convert("RGBA")
            note = sheet.crop((0, 0, 120, 56)).resize((60, 28), Image.LANCZOS)
            im = Image.new("RGBA", (16 * S, 16 * S), (0, 0, 0, 0))
            for k in range({"1k": 1, "10k": 1, "100k": 4, "1m": 7}[size] - 1, -1, -1):   # a wad is a stack of notes
                im.alpha_composite(note, (2, 18 + k))
            out[coin, c] = im.rotate(6, Image.BICUBIC)
    return out


def wallet_preview(path, built, assets, page=None, said=None):
    """A page of the wallet, the coins' or a kind's, with example amounts and some notes carried, placed like Npc3Money."""
    art, pics, widths, cells, nwidths, ncells = built
    cells = {**cells, **{code: pic.resize((MONEY_H * S, MONEY_H * S), Image.NEAREST) for code, pic in money_symbols(assets).items()}}
    pad = 8
    out = Image.new("RGBA", ((W + pad * 2) * S, (TOP_H + BOTTOM_H + pad * 2) * S), (24, 24, 28, 255))
    T = lambda x, y, s, col: draw(out, cells, widths, pad + x, pad + y, s, col)
    R = lambda x, y, s, col: T(x - width_of(widths, s), y, s, col)
    C = lambda x, y, s, col: T(x - width_of(widths, s) // 2, y, s, col)
    put = lambda pic, xy: out.alpha_composite(pic, (int((pad + xy[0]) * S), int((pad + xy[1]) * S)))
    coins, amounts = money_pictures(assets), {"spacevegas": 131_000, "lacka": 2_450_700, "princess": 100_120_000, "micebucks": 1_386, "radical": 55_000}

    def note(kind, size=None):
        im = Image.new("RGBA", (16 * S, 16 * S), (0, 0, 0, 0))
        im.alpha_composite(note_picture(assets, kind, size).resize((60, 28), Image.LANCZOS), (2, 18))
        return im.rotate(6, Image.BICUBIC)

    sizes = NOTE_KINDS[page][2] if page else ()
    put(art[f"wallet_notes_{len(sizes)}_top" if page else "wallet_coins_top"], (0, 0))
    put(art["bank_bottom"], (0, TOP_H))
    x, y = slot_xy(WALLET_TABS[list(NOTE_KINDS).index(page) + 1 if page else 0], MONEY_DROP[1])
    put(art["wallet_tab_on"], (x - 2, y - 2))
    draw(out, ncells, nwidths, pad + 9, pad + NAME_Y, "Wallet", GOLD, NAME_H, NAME_CELL)
    R(167, 6, "Lionel", MUTED)
    T(12, 22, NOTE_KINDS[page][0] if page else "Coins", GOLD)
    R(164, 22, f"{amounts[page]:,}" if page else f"1,284{chr(0xED60)} 12{chr(0xED61)} 5{chr(0xED62)}", CREAM)
    if page:
        put(art[f"note_{page}"], NOTE_AT)
        for c, size in enumerate(sizes, MONEY_FIRST_COL):
            put(note(page, size), slot_xy(c, NOTES_ROW))
            C(slot_xy(c, 0)[0] + 8, 56, size, MUTED)
        C(124, 76, "Put in all you carry", GOLD)
    else:
        for c, label in enumerate(MONEY_LABELS, MONEY_FIRST_COL):
            C(slot_xy(c, 0)[0] + 8, 90, label, MUTED)
        for r, (coin, label) in enumerate(MONEY_ROWS, MONEY_FIRST_ROW):
            T(slot_xy(0, r)[0] + 3, slot_xy(0, r)[1] + 4, label, GOLD)
            for c in range(len(MONEY_LABELS)):
                put(coins[coin, c], slot_xy(MONEY_FIRST_COL + c, r))
    if said:
        C(88, 93 if page else 98, said, (140, 214, 120))
    else:
        C(88, 93 if page else 98, f"Shift-click your {'notes' if page else 'money'} to put {'them' if page else 'it'} in.", MUTED)
    T(29, 112, "Drop", MUTED)
    put(coins["gold", 0], slot_xy(WALLET_TABS[0], 5))
    for c, kind in zip(WALLET_TABS[1:], NOTE_KINDS):
        put(note(kind), slot_xy(c, 5))
    for i, kind in enumerate(NOTE_KINDS):
        put(note(kind, NOTE_KINDS[kind][2][0]), bottom_xy(i, 0))
        R(bottom_xy(i, 0)[0] + 17, bottom_xy(i, 0)[1] + 9, str(3 + 7 * i), (255, 255, 255))
    put(coins["gold", 0], bottom_xy(0, 3))
    out.save(path)


def money_preview(path, built, assets, wallet, message=None, arrow_left=False):
    """The bank page or ([wallet]) the wallet page with example amounts and some items carried, placed like Npc3Money."""
    art, pics, widths, cells, nwidths, ncells = built
    cells = {**cells, **{code: pic.resize((MONEY_H * S, MONEY_H * S), Image.NEAREST) for code, pic in money_symbols(assets).items()}}
    pad = 8
    out = Image.new("RGBA", ((W + pad * 2) * S, (TOP_H + BOTTOM_H + pad * 2) * S), (24, 24, 28, 255))
    T = lambda x, y, s, col: draw(out, cells, widths, pad + x, pad + y, s, col)
    R = lambda x, y, s, col: T(x - width_of(widths, s), y, s, col)
    C = lambda x, y, s, col: T(x - width_of(widths, s) // 2, y, s, col)
    gold = chr(0xED60)
    out.alpha_composite(art["wallet_top" if wallet else "bank_top"], (pad * S, pad * S))
    out.alpha_composite(art["bank_bottom"], (pad * S, (pad + TOP_H) * S))
    draw(out, ncells, nwidths, pad + 9, pad + NAME_Y, "Wallet" if wallet else "Bank", GOLD, NAME_H, NAME_CELL)
    R(167, 6, "Lionel", MUTED)
    silver, penny = chr(0xED61), chr(0xED62)
    boxes = [(WALLET_BOX, "Wallet", f"1,284{gold} 12{silver} 5{penny}", GOLD)] if wallet else [
        (MONEY_BOXES[0], "Bank", "13.1k" + gold, GOLD), (MONEY_BOXES[1], "Wallet", "1.28k" + gold, MUTED)]
    for (x0, _, x1, _), label, amount, colour in boxes:
        T(int(x0) + 5, 22, label, colour)
        R(int(x1) - 4, 22, amount, CREAM)
    for c, label in enumerate(MONEY_LABELS, MONEY_FIRST_COL):
        C(slot_xy(c, 0)[0] + 8, 91, label, MUTED)
    said, colour = message or ("", CREAM)
    if wallet:
        T(30, 106, said, colour)
        T(30, 117 if said else 112, "Drop money here to put it in.", MUTED)
    else:
        C(88, 105, said, colour)
        C(88, 116 if said else 110, "Shift-click your money to put it in.", MUTED)
        arrow = icon_arrow(arrow_left).resize((16 * S, 16 * S), Image.LANCZOS)
        x, y = slot_xy(4, 0)
        out.alpha_composite(arrow, ((pad + x) * S, (pad + y) * S))
    pictures = money_pictures(assets)
    put = lambda pic, xy: out.alpha_composite(pic, ((pad + xy[0]) * S, (pad + xy[1]) * S))
    for r, (coin, label) in enumerate(MONEY_ROWS, MONEY_FIRST_ROW):
        x, y = slot_xy(0, r)
        T(x + 3, y + 4, label, GOLD)
        for c in range(len(MONEY_LABELS)):
            put(pictures[coin, c], slot_xy(MONEY_FIRST_COL + c, r))
    for (c, r), pic, count in (((0, 3), ("gold", 0), 42), ((1, 3), ("silver", 0), 17), ((0, 0), ("gold", 1), 3), ((1, 0), ("penny", 3), 1),
                               ((4, 1), ("silver", 2), 2)):
        x, y = bottom_xy(c, r)
        put(pictures[pic], (x, y))
        if count > 1:
            R(x + 17, y + 9, str(count), (255, 255, 255))
    out.save(path)


INK_RED = (150, 36, 30)
INK_GREEN = (46, 104, 40)


QUEST_GREEN = (78, 150, 60)
QUEST_GOLD = (196, 140, 30)


def journal_preview(path, built):
    """The Questing Journal with sample text, placed like Npc3Journal."""
    art, pics, widths, cells, nwidths, ncells = built
    pad = 8
    out = Image.new("RGBA", ((W + pad * 2) * S, (TOP_H + BOTTOM_H + pad * 2) * S), (24, 24, 28, 255))
    items = Image.new("RGBA", (16 * S, 16 * S), (0, 0, 0, 0))
    ImageDraw.Draw(items).rounded_rectangle([8, 8, 56, 56], 10, fill=(150, 110, 60, 255))
    T = lambda x, y, s, col: draw(out, cells, widths, pad + x, pad + y, s, col)
    R = lambda x, y, s, col: T(x - width_of(widths, s), y, s, col)
    C = lambda x, y, s, col: T(x - width_of(widths, s) // 2, y, s, col)
    out.alpha_composite(art["journal_top"], (pad * S, pad * S))
    out.alpha_composite(art["journal_bottom"], (pad * S, (pad + TOP_H) * S))
    draw(out, ncells, nwidths, pad + 13, pad + NAME_Y, "Quests", INK, NAME_H, NAME_CELL)
    R(84, 6, "3 on the go", INK_FADED)
    rows = (("Jimmy's Lunch", "Brickton Jimmy", QUEST_GOLD), ("Five Rats", "Brickton Jimmy", QUEST_GREEN),
            ("Bat Ears Mixtape", "Darkvale Jimmy", QUEST_GREEN))
    for r, (title, sub, col) in enumerate(rows):
        y = 18 + 18 * r
        if r == 0:
            T(8, y + 1, ">", INK)
        T(13, y + 1, title, col)
        T(13, y + 9, sub, INK if r == 0 else INK_FADED)
    C(50, 112, "1 / 1", INK)
    C(130, 6, "Brickton Jimmy", INK_FADED)
    T(92, 20, "Jimmy's Lunch", QUEST_GOLD)
    for k, line in enumerate(("Jimmy's starving and", "the pizza place won't", "deliver to his alley.", "Bring him a boxed", "pizza and a cola.")):
        T(92, 44 + 9 * k, line, INK)
    T(8, 128, "Inventory", LABEL_GREY)
    for r, (name, have) in enumerate((("Boxed Pizza", "1 / 1"), ("Cola", "1 / 1"))):
        x, y = bottom_xy(0, r)
        out.alpha_composite(items, ((pad + x) * S, (pad + y) * S))
        T(28, y + 1, name, INK)
        T(28, y + 9, have, INK_GREEN)
    for k, line in enumerate(("Take it to Brickton", "Jimmy.")):
        T(92, 141 + 9 * k, line, INK_GREEN)
    for k, line in enumerate(("Hand quests in at the", "NPC who gave them.")):
        T(92, 175 + 9 * k, line, INK_FADED)
    T(92, 201, "[ Track ]", INK)
    out.save(path)


# ------------------------------------------------------------------ hub row icons (item models on PAPER, Npc3Config *_ICON)
def _icon_canvas():
    return Image.new("RGBA", (64, 64), (0, 0, 0, 0))


def _outlined(draw_fn):
    """Draws a shape twice: a dark rim 2 px out, then the shape, like the window's brass work."""
    im = _icon_canvas()
    rim = _icon_canvas()
    draw_fn(ImageDraw.Draw(rim), True)
    rim = rim.filter(ImageFilter.MaxFilter(5))
    dark = Image.new("RGBA", im.size, (40, 26, 10, 255))
    dark.putalpha(rim.getchannel("A"))
    im.alpha_composite(dark)
    draw_fn(ImageDraw.Draw(im), False)
    return im


def icon_talk(pal=GOATTOWN):
    def shape(d, rim):
        d.rounded_rectangle([6, 8, 58, 44], 12, fill=CREAM if not rim else (0, 0, 0, 255))
        d.polygon([(16, 40), (14, 58), (30, 42)], fill=CREAM if not rim else (0, 0, 0, 255))
    im = _outlined(shape)
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([6, 8, 58, 44], 12, outline=pal["metal"], width=3)
    d.line([(16, 41), (14, 56), (28, 43)], fill=pal["metal"], width=3, joint="curve")
    d.rounded_rectangle([12, 12, 52, 20], 4, fill=(255, 250, 238))  # top light
    for x in (20, 32, 44):
        d.ellipse([x - 5, 22, x + 5, 32], fill=pal["metal_dark"])
        d.ellipse([x - 4, 22, x + 3, 29], fill=pal["metal"])
    return im


def icon_quests(pal=GOATTOWN):
    paper, shade = (236, 222, 186), (204, 184, 140)
    def shape(d, rim):
        k = (0, 0, 0, 255)
        d.rectangle([12, 8, 52, 56], fill=paper if not rim else k)
        for y in (6, 54):
            d.rounded_rectangle([6, y, 58, y + 6], 3, fill=pal["metal"] if not rim else k)
    im = _outlined(shape)
    d = ImageDraw.Draw(im)
    d.rectangle([12, 12, 16, 54], fill=shade)
    for y in (18, 26, 34, 42):
        d.line([(20, y), (40 if y != 26 else 34, y)], fill=(120, 96, 60), width=3)
    for y in (6, 54):
        d.rounded_rectangle([6, y, 58, y + 6], 3, outline=pal["metal_dark"], width=2)
        d.line([(9, y + 2), (55, y + 2)], fill=pal["metal_light"], width=1)
    # a gold "!" seal
    d.ellipse([38, 30, 58, 50], fill=pal["metal_dark"])
    d.ellipse([40, 31, 57, 48], fill=pal["metal"])
    d.rectangle([46, 34, 50, 42], fill=(70, 30, 10))
    d.rectangle([46, 44, 50, 46], fill=(70, 30, 10))
    return im


def icon_wares(pal=GOATTOWN):
    leather, dark = (150, 98, 52), (104, 64, 30)
    def shape(d, rim):
        k = (0, 0, 0, 255)
        d.ellipse([8, 22, 56, 60], fill=leather if not rim else k)
        d.polygon([(20, 26), (44, 26), (50, 8), (14, 8)], fill=leather if not rim else k)
    im = _outlined(shape)
    d = ImageDraw.Draw(im)
    d.ellipse([12, 40, 52, 60], fill=dark)
    d.ellipse([8, 22, 56, 56], fill=leather)
    d.ellipse([16, 28, 34, 40], fill=(186, 132, 80))  # sheen
    d.polygon([(20, 26), (44, 26), (50, 8), (14, 8)], fill=leather)
    d.line([(16, 10), (48, 10)], fill=dark, width=3)
    d.rounded_rectangle([16, 22, 48, 28], 3, fill=pal["metal"], outline=pal["metal_dark"], width=2)  # brass tie
    # a gold coin in front
    d.ellipse([34, 36, 58, 60], fill=pal["metal_dark"])
    d.ellipse([36, 37, 57, 58], fill=(255, 201, 60))
    d.ellipse([41, 42, 52, 53], outline=pal["metal_dark"], width=2)
    return im


def icon_arrow(left, pal=GOATTOWN):
    """The bank page's arrow between bank and wallet (Npc3Money)."""
    def shape(d, rim):
        k = (0, 0, 0, 255) if rim else pal["metal"]
        pts = [(5, 32), (29, 9), (29, 23), (59, 23), (59, 41), (29, 41), (29, 55)]
        d.polygon(pts if left else [(63 - x, y) for x, y in pts], fill=k)
    im = _outlined(shape)
    pts = [(9, 31), (29, 12), (29, 25), (57, 25)]
    ImageDraw.Draw(im).line(pts if left else [(63 - x, y) for x, y in pts], fill=pal["metal_light"], width=3)
    return im


HUB_ICONS = {"talk": icon_talk, "quests": icon_quests, "wares": icon_wares,
             "arrow_left": lambda: icon_arrow(True), "arrow_right": lambda: icon_arrow(False)}


def hub_icons(assets: Path):
    """lom:npc3_icon_<name>: flat item models, 64 px textures in the window's brass-and-cream style."""
    out = {}
    for name, fn in HUB_ICONS.items():
        im = fn()
        tex = assets / "textures/item/npc3" / f"icon_{name}.png"
        tex.parent.mkdir(parents=True, exist_ok=True)
        im.save(tex, optimize=True)
        write_json(assets / "models/item/npc3" / f"icon_{name}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"lom:item/npc3/icon_{name}"}})
        write_json(assets / "items" / f"npc3_icon_{name}.json", {"model": {"type": "minecraft:model", "model": f"lom:item/npc3/icon_{name}"}})
        out[name] = im
    return out


def card_wrap(widths, text, room, most=5):
    lines, line = [], ""
    for word in text.split(" "):
        cand = word if not line else line + " " + word
        if width_of(widths, cand) <= room or not line:
            line = cand
        else:
            lines.append(line)
            line = word
    lines.append(line)
    return lines[:most]


def list_lines(widths, name, room):
    """A name on one line, or two when it's longer; what still doesn't fit ends in ".." (Npc3Text.lines)."""
    if width_of(widths, name) <= room:
        return [name]
    words, first = name.split(" "), ""
    while words and width_of(widths, f"{first} {words[0]}".strip()) <= room:
        first = f"{first} {words.pop(0)}".strip()
    first = first or words.pop(0)
    rest = " ".join(words)
    out = []
    for line in filter(None, (first, rest)):
        if width_of(widths, line) > room:
            while width_of(widths, line + "..") > room:
                line = line[:-1]
            line = line.rstrip() + ".."
        out.append(line)
    return out


LIST_TEXT = {0: (28, 91), 5: (118, 169)}   # from, to: the names beside each column of sockets
STATE_HERE, STATE_OUT = (140, 214, 120), (240, 128, 96)


def list_preview(path, built, title, right, entries, page, legend=(), close=False):
    """The list with [entries] (name, picture file or None, state colour or None), placed like Npc3Gift and /dcitems."""
    art, _, widths, cells, nwidths, ncells = built
    pad = 8
    out = Image.new("RGBA", ((W + pad * 2) * S, (TOP_H + BOTTOM_H + pad * 2) * S), (24, 24, 28, 255))
    T = lambda x, y, s, col: draw(out, cells, widths, pad + x, pad + y, s, col)
    put = lambda pic, xy: out.alpha_composite(pic, (int((pad + xy[0]) * S), int((pad + xy[1]) * S)))
    put(art["list_top"], (0, 0))
    put(art["bank_bottom"], (0, TOP_H))
    draw(out, ncells, nwidths, pad + 9, pad + NAME_Y, title, GOLD, NAME_H, NAME_CELL)
    T(167 - width_of(widths, right), 6, right, MUTED)
    for i, (name, file, state) in enumerate(entries):
        c, r = LIST_COLS[i // LIST_ROWS], i % LIST_ROWS
        x, y = slot_xy(c, r)
        if state:
            rim = Image.merge("RGBA", [ch.point(lambda v, k=k: v * k // 255) for ch, k in zip(art["list_rim"].split()[:3], state)] + [art["list_rim"].getchannel("A")])
            put(rim, (x - 1, y - 1))
        if file:
            pic = Image.open(file).convert("RGBA")
            pic = pic.crop(pic.getchannel("A").getbbox())
            pic.thumbnail((15 * S, 15 * S), Image.LANCZOS)
            put(pic, (x + 8 - pic.width / S / 2, y + 8 - pic.height / S / 2))
        x0, x1 = LIST_TEXT[c]
        lines = list_lines(widths, name, x1 - x0)
        for k, line in enumerate(lines):
            T(x0, y + (4 if len(lines) == 1 else 8 * k), line, state or CREAM)
    if close:
        put(art["list_close"], (slot_xy(0, 5)[0] - 1, slot_xy(0, 5)[1] - 1))
    T(70 - width_of(widths, page) // 2, 112, page, CREAM)
    for k, (text, colour) in enumerate(legend):
        T(102, 108 + 9 * k, text, colour)
    out.save(path)


def list_font(path, built_widths_file=WIDTHS):
    """What SneakyDragonCoins needs to draw the list with this font: the text, the header, the list's art."""
    keep = {LIST_ART, 0xE20E}
    lines = built_widths_file.read_text(encoding="utf-8").splitlines()
    tiles = [ln for ln in lines if ln.startswith("tile ") and int(ln.split()[1]) in keep]
    codes = {int(ln.split()[2]) for ln in tiles} | set(range(32, 127)) | set(range(LIST_RIM, LIST_CLOSE + 1))
    rows = [ln for ln in lines if ln[:1].isdigit() and int(ln.split()[0]) in codes] + [ln for ln in lines if ln.startswith("name ")] + tiles
    Path(path).write_text("# Generated by SneakyNPCs' tools/npc3_art.py (--dragoncoins): the lom:npc3 glyphs the Dragon Coin inventory uses.\n"
                          + "\n".join(rows) + "\n", encoding="utf-8", newline="\n")


def editor_assets(path, built):
    """Everything the Dashboard's dialogue editor needs to draw the talk screen exactly like the game: art, portraits, fonts."""
    import base64, io
    art, pics, widths, cells, nwidths, ncells = built
    def uri(im):
        buf = io.BytesIO()
        im.save(buf, "PNG", optimize=True)
        return "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode()
    def font(cellmap, wmap, cell):
        codes = list(cellmap)
        rows = (len(codes) + COLUMNS - 1) // COLUMNS
        im = Image.new("RGBA", (cell * COLUMNS, cell * rows), (0, 0, 0, 0))
        for i, code in enumerate(codes):
            im.alpha_composite(cellmap[code], ((i % COLUMNS) * cell, (i // COLUMNS) * cell))
        return {"sheet": uri(im), "cell": cell, "cols": COLUMNS, "codes": codes, "widths": {str(k): v for k, v in wmap.items() if k < 0xE000 or k in cellmap}}
    data = {
        "S": S, "W": W, "TOP_H": TOP_H, "BOTTOM_H": BOTTOM_H,
        "layout": {"portrait": PORTRAIT, "nameY": NAME_Y, "nameX": 9, "lineY0": TALK_LINE_Y0, "lineStep": TALK_LINE_STEP,
                   "lines": TALK_LINES, "narrow": TALK_NARROW, "narrowX": TALK_NARROW_X, "wideX": TALK_WIDE_X,
                   "right": TALK_RIGHT, "rows": TALK_ROWS, "cards": TALK_CARDS},
        "colours": {"gold": GOLD, "cream": CREAM, "muted": MUTED},
        "art": {k: uri(v) for k, v in art.items() if k.startswith("talk_")},
        "portraits": {k: uri(v) for k, v in pics.items()},
        "text": font(cells, widths, LINE_CELL),
        "name": font(ncells, nwidths, NAME_CELL),
    }
    head = "// Generated by tools/npc3_art.py: talk screen art, portraits and fonts for the Dashboard's dialogue editor." + chr(10)
    Path(path).write_text(head + "window.NPC3 = " + json.dumps(data, separators=(",", ":")) + ";" + chr(10), encoding="utf-8")


if __name__ == "__main__":
    dragoncoins = sys.argv.pop(sys.argv.index("--dragoncoins") + 1) if "--dragoncoins" in sys.argv else None
    if dragoncoins:
        sys.argv.remove("--dragoncoins")
    assets = Path(sys.argv[1]) / "plugins/sneakynpcs/resourcepack/assets/lom"
    built = build(assets)
    if dragoncoins:
        list_font(dragoncoins)
    icons = hub_icons(assets)
    if len(sys.argv) > 2:
        preview(sys.argv[2], built)
        quest_preview(str(Path(sys.argv[2]).with_name("npc3_quests_preview.png")), built)
        journal_preview(str(Path(sys.argv[2]).with_name("npc3_journal_preview.png")), built)
        money_preview(str(Path(sys.argv[2]).with_name("npc3_bank_preview.png")), built, assets, wallet=False)
        wallet_preview(str(Path(sys.argv[2]).with_name("npc3_wallet_preview.png")), built, assets)
        for kind in NOTE_KINDS:
            wallet_preview(str(Path(sys.argv[2]).with_name(f"npc3_wallet_{kind}_preview.png")), built, assets, kind)
        sheet_im = Image.new("RGBA", (72 * len(icons) + 8, 96), (24, 24, 28, 255))
        for i, im in enumerate(icons.values()):
            sheet_im.alpha_composite(im, (8 + i * 72, 16))
        sheet_im.save(Path(sys.argv[2]).with_name("npc3_hub_icons.png"))
    editor_assets(ROOT / "dialogue-editor/npc3-assets.js", built)
