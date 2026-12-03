#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Контактный лист значков карты, компаса, меток и ролей — для проверки «до/после» без игры (нужен Pillow).

Каждый значок — в экранном размере (размер в GUI-пикселях × масштаб GUI 3, как рисует код: фон карты,
тёмный контур у техники и меток, перекраска белых значков) и крупно (×4 от экранного), с подписью.

  py -3 tools/icon_contact_sheet.py --src <папка снимка> --out before.png
  py -3 tools/icon_contact_sheet.py --out after.png                       (живые ассеты)
  py -3 tools/icon_contact_sheet.py --src <снимок> --compare --out compare.png   (слева — снимок, справа — живые)

Папка снимка: map_icons/, kits/, warfare_icons.png (атлас WarfareIcon) — как build/ui_rewrite/icons/before_src.
"""
import argparse
import os

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.dirname(HERE)
GUI = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui")
G = 3  # масштаб GUI

MAP_BG = (104, 128, 76)     # трава карты
DARK_BG = (24, 26, 30)      # ячейка/HUD
BLUE, GREEN, RED, MEDIC = (51, 153, 255), (0, 255, 0), (255, 64, 51), (255, 255, 255)

VEH = ["light_veh", "transport", "logistic", "apc", "ifv", "tank", "aaa", "motorbike", "transport_helo",
       "attack_helo"]
MARKS = ["infantry", "mg", "marksman", "lat", "hat", "hmg", "mortar", "mine", "light_veh", "apc", "ifv",
         "tracked_ifv", "tank", "aaa", "drone", "transport_helo", "attack_helo", "fob", "hab", "ammo", "repair",
         "pickup", "logistic", "transport", "rally", "arrow", "player_self"]
KITS = ["officer", "mechanic_officer", "pilot_officer", "rifleman", "medic", "lmg", "assault", "grenadier",
        "marksman", "sniper", "hmg", "lat", "hat", "sapper", "scout", "pilot", "mechanic", "drone_operator",
        "anti_air", "none"]
ATLAS = ["SPAWN_MAIN", "SPAWN_RALLY", "SPAWN_FOB", "LOCK", "CLOCK", "MAP", "SQUAD", "CHAT", "RULES", "TEAM",
         "TICKET", "DEPLOY", "PERSON", "BACKPACK", "COMPASS", "TARGET", "WALL", "WIRE", "SHIELD", "GUN", "CRATE",
         "RADIO", "MARKER", "PATH", "EDIT", "PLUS", "MINUS", "STAR", "GRID", "LAYERS", "TRASH", "VEHICLE",
         "MOUSE_LEFT", "MOUSE_RIGHT", "HAMMER", "AMMO", "SHOVEL", "WRENCH", "FLAG", "EYE", "MORTAR", "ATGM", "REB",
         "REB_MINI", "BUNKER", "EMBRASURE", "WALL_WIRE", "WALL_1X1", "WALL_2X2", "WALL_3X3", "VEHICLE_STATION",
         "UAV", "ARTILLERY", "CAS", "M2", "AGS"]


def sections():
    """(заголовок, размер в GUI px, фон, контур, [(подпись, ключ, перекраска)])."""
    return [
        ("Карта: своя техника (12 px, контур)", 12, MAP_BG, True, [(n, ("map", n + "_g"), None) for n in VEH]),
        ("Карта: чужая техника (наблюдатель)", 12, MAP_BG, True, [(n, ("map", n + "_r"), None) for n in VEH]),
        ("Карта: спавны и постройки", 12, MAP_BG, False, [
            ("main_base", ("map", "main_base"), None), ("main_sel", ("map", "main_base_selected"), None),
            ("hub(ФОБ)", ("map", "hub_icon"), None), ("hub_sel", ("map", "hub_icon_selected"), None),
            ("rally", ("map", "rally_icon"), None), ("rally_sel", ("map", "rally_icon_selected"), None),
            ("station", ("map", "vehicle_station"), None), ("нейтр.точка", ("neutral",), None)]),
        ("Карта: бойцы, раненые, ромб, пинги", 10, MAP_BG, False, [
            ("боец(синий)", ("map", "player_circle"), BLUE), ("отряд", ("map", "player_circle"), GREEN),
            ("враг", ("map", "player_circle"), RED), ("раненый", ("map", "medic_plus"), None),
            ("я", ("map", "player_self_g"), None), ("ромб", ("map", "squad_rhombus"), None),
            ("пинг A", ("map", "ping_eye"), None), ("пинг B", ("map", "ping_eye_bravo"), None),
            ("пинг C", ("map", "ping_eye_charlie"), None)]),
        ("Приказы (12 px; A / B / C)", 12, MAP_BG, False,
         [(k + s.replace("_", " "), ("map", "marker_" + k + s), None)
          for s in ("", "_bravo", "_charlie") for k in ("move", "attack", "defend", "build")]),
        ("Метки отряда _g (карта 20 px, компас 9)", 14, MAP_BG, True, [(n, ("map", n + "_g"), None) for n in MARKS]),
        ("Метки врага _r", 14, MAP_BG, True, [(n, ("map", n + "_r"), None) for n in MARKS]),
        ("Метки команды _y и запросы", 14, MAP_BG, True,
         [(n, ("map", n + "_y"), None) for n in MARKS] +
         [("арт-запрос", ("map", "artillery_request_marker"), None),
          ("запрос снабж.", ("map", "supply_request_marker"), None)]),
        ("Роли (сетка ролей 16 px, белым)", 16, DARK_BG, False, [(n, ("kit", n), (232, 230, 224)) for n in KITS]),
        ("Роли в HUD-списке отряда (9 px)", 9, DARK_BG, False, [(n, ("kit", n), (255, 255, 255)) for n in KITS]),
        ("Атлас WarfareIcon (16 px)", 16, DARK_BG, False,
         [(n.lower(), ("atlas", i), (232, 230, 224)) for i, n in enumerate(ATLAS)]),
    ]


class Source:
    def __init__(self, root):
        self.root = root
        self.cache = {}

    def path(self, *p):
        if self.root is None:
            if p[0] == "warfare_icons.png":
                return os.path.join(GUI, "ui", "icons.png")
            return os.path.join(GUI, *p)
        return os.path.join(self.root, *p)

    def get(self, key):
        if key in self.cache:
            return self.cache[key]
        im = None
        kind = key[0]
        try:
            if kind == "map":
                im = Image.open(self.path("map_icons", key[1] + ".png")).convert("RGBA")
            elif kind == "kit":
                im = Image.open(self.path("kits", key[1] + ".png")).convert("RGBA")
            elif kind == "atlas":
                at = Image.open(self.path("warfare_icons.png")).convert("RGBA")
                c = at.width // 8
                i = key[1]
                if (i // 8 + 1) * c <= at.height:
                    im = at.crop(((i % 8) * c, (i // 8) * c, (i % 8 + 1) * c, (i // 8 + 1) * c))
            elif kind == "neutral":
                im = "neutral"
        except FileNotFoundError:
            im = None
        self.cache[key] = im
        return im


def tinted(im, tint):
    if tint is None:
        return im
    r, g, b, a = im.split()
    r = r.point(lambda v: v * tint[0] // 255)
    g = g.point(lambda v: v * tint[1] // 255)
    b = b.point(lambda v: v * tint[2] // 255)
    return Image.merge("RGBA", (r, g, b, a))


def draw_icon(canvas, im, x, y, px, outline, tint, off):
    """Значок px×px в (x, y); outline — тёмный контур в off px (как SquadMapRenderer.silhouette)."""
    if im is None:
        d = ImageDraw.Draw(canvas)
        d.rectangle((x, y, x + px - 1, y + px - 1), outline=(255, 0, 255), width=2)
        d.line((x, y, x + px, y + px), fill=(255, 0, 255), width=2)
        return
    if im == "neutral":
        draw_neutral(canvas, x, y, px)
        return
    s = tinted(im.resize((px, px), Image.LANCZOS), tint)
    if outline:
        a = s.split()[3].point(lambda v: v * 217 // 255)
        black = Image.new("RGBA", s.size, (0, 0, 0, 255))
        black.putalpha(a)
        for dx, dy in ((-off, 0), (off, 0), (0, -off), (0, off)):
            canvas.alpha_composite(black, (x + dx, y + dy))
    canvas.alpha_composite(s, (x, y))


NEUTRAL_MODE = {"mode": "after"}


def draw_neutral(canvas, x, y, px):
    """Нейтральная точка захвата 16×9 GUI px (как SquadMapRenderer.renderCapturePoints)."""
    d = ImageDraw.Draw(canvas)
    w, h = px * 16 // 12, px * 9 // 12
    cy = y + px // 2
    x0, y0 = x + (px - w) // 2, cy - h // 2
    k = max(1, px // 12)
    d.rectangle((x0 - k, y0 - k, x0 + w + k - 1, y0 + h + k - 1), outline=(28, 30, 33), width=k)
    if NEUTRAL_MODE["mode"] == "before":
        d.rectangle((x0, y0, x0 + w - 1, y0 + h - 1), fill=(158, 163, 168))
    else:
        d.rectangle((x0, y0, x0 + w - 1, y0 + h - 1), fill=(58, 62, 68))
        d.rectangle((x0, y0, x0 + w - 1, y0 + h // 3), fill=(92, 97, 104))
        # белый флажок посередине (WarfareIcon.FLAG, 7 px)
        fs = px * 7 // 12
        fx, fy = x + (px - fs) // 2, cy - fs // 2
        d.rectangle((fx + fs // 6, fy, fx + fs // 6 + max(1, fs // 8), fy + fs), fill=(240, 240, 240))
        d.polygon([(fx + fs // 6 + fs // 8, fy), (fx + fs, fy + fs // 8), (fx + fs, fy + fs // 2),
                   (fx + fs // 6 + fs // 8, fy + fs // 2 + fs // 10)], fill=(240, 240, 240))


def font(sz):
    for f in ("arial.ttf", "segoeui.ttf", "DejaVuSans.ttf"):
        try:
            return ImageFont.truetype(f, sz)
        except OSError:
            continue
    return ImageFont.load_default()


def render(sources, out, title):
    f_t, f_s, f_l = font(22), font(16), font(12)
    secs = sections()
    pad, cols = 10, 10
    blocks = []
    for name, size, bg, outline, items in secs:
        small, big = size * G, size * G * 4
        cell_w = max(big + small + 3 * pad, 120) * len(sources) + pad * (len(sources) - 1)
        cell_h = big + 2 * pad + 16
        rows = (len(items) + cols - 1) // cols
        blocks.append((name, size, bg, outline, items, small, big, cell_w, cell_h, rows))
    width = max(b[7] for b in blocks) * cols + 2 * pad
    height = 50 + sum(b[8] * b[9] + 34 for b in blocks)
    sheet = Image.new("RGBA", (width, height), (40, 42, 46, 255))
    d = ImageDraw.Draw(sheet)
    d.text((pad, 10), title, fill=(255, 255, 255), font=f_t)
    y = 50
    for name, size, bg, outline, items, small, big, cell_w, cell_h, rows in blocks:
        d.text((pad, y + 6), f"{name}   (слева — экранный размер при GUI {G}, справа — ×4)", fill=(255, 220, 120),
               font=f_s)
        y += 30
        for n, (label, key, tint) in enumerate(items):
            cx = pad + (n % cols) * (max(b[7] for b in blocks))
            cy = y + (n // cols) * cell_h
            d.rectangle((cx, cy, cx + cell_w - 4, cy + cell_h - 4), fill=bg + (255,))
            for si, src in enumerate(sources):
                NEUTRAL_MODE["mode"] = src[1]
                ox = cx + si * (cell_w // len(sources))
                im = src[0].get(key)
                draw_icon(sheet, im, ox + pad, cy + pad + (big - small) // 2, small, outline, tint, G)
                draw_icon(sheet, im, ox + 2 * pad + small, cy + pad, big, outline, tint, G * 4)
                if len(sources) > 1:
                    d.text((ox + pad, cy + 2), src[1], fill=(255, 255, 255), font=f_l)
            d.text((cx + pad, cy + cell_h - 20), label, fill=(255, 255, 255), font=f_l)
        y += rows * cell_h + 4
    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    sheet.convert("RGB").save(out)
    print("OK", out, sheet.size)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--src", help="папка снимка (без неё — живые ассеты)")
    ap.add_argument("--out", required=True)
    ap.add_argument("--compare", action="store_true", help="снимок слева, живые справа")
    a = ap.parse_args()
    if a.compare:
        render([(Source(a.src), "before"), (Source(None), "after")], a.out, "Значки PWP: до (слева) / после (справа)")
    elif a.src:
        render([(Source(a.src), "before")], a.out, "Значки PWP — ДО")
    else:
        render([(Source(None), "after")], a.out, "Значки PWP — ПОСЛЕ")


if __name__ == "__main__":
    main()
