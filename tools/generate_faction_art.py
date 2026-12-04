#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Свои флаги и скины фракций «Германия» и «Ополчение» (без чужих текстур): процедурный камуфляж и снаряжение.

  textures/gui/flags/<фракция>.png          — 64×36;
  textures/skins/<фракция>/<роль>.png       — 64×64, по файлу на роль (имена — как у других фракций).

Детерминирован. Запуск: py -3 tools/generate_faction_art.py
"""
import os
import random
import struct
import zlib

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TEX = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures")

ROLES = ["anti_air", "assault", "base", "drone_operator", "grenadier", "hat", "hmg", "lat", "lmg", "marksman",
         "mechanic", "mechanic_officer", "medic", "officer", "pilot", "pilot_officer", "rifleman", "sapper",
         "scout", "sniper"]


def png(path, w, h, px):
    raw = b"".join(b"\0" + b"".join(bytes(px[y][x]) for x in range(w)) for y in range(h))

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def rgb(c, a=255):
    return (c[0], c[1], c[2], a)


# ---------------------------------------------------------------- флаги

def flag_germany():
    bands = [(24, 24, 24), (190, 34, 38), (232, 186, 40)]
    return [[rgb(bands[min(2, y // 12)]) for _ in range(64)] for y in range(36)]


def flag_militia():  # свой: тёмно-оливковое полотнище, косая песочная полоса и звезда
    star = [(14, 5), (16, 11), (22, 11), (17, 15), (19, 21), (14, 17), (9, 21), (11, 15), (6, 11), (12, 11)]

    def inside(x, y):
        hit = False
        for i in range(len(star)):
            ax, ay = star[i]
            bx, by = star[(i + 1) % len(star)]
            if (ay > y) != (by > y) and x < (bx - ax) * (y - ay) / (by - ay) + ax:
                hit = not hit
        return hit

    px = []
    for y in range(36):
        row = []
        for x in range(64):
            c = (70, 78, 46)
            if 0 <= x - (62 - y * 1.2) <= 12:
                c = (196, 170, 112)
            if inside(x + 0.5, y + 0.5):
                c = (224, 214, 180)
            row.append(rgb(c))
        px.append(row)
    return px


# ---------------------------------------------------------------- скины

PALETTES = {
    # пятнистый «лесной» камуфляж: много мелких пятен
    "germany": {"camo": [(92, 104, 62), (60, 72, 44), (118, 100, 66), (34, 40, 30), (140, 138, 98)], "spot": 2,
                "helmet": (74, 86, 54), "vest": (58, 66, 42), "boots": (36, 30, 24), "skin": (198, 150, 118)},
    # сборное обмундирование: крупные пятна хаки и песка
    "militia": {"camo": [(122, 112, 74), (96, 88, 60), (146, 130, 92), (74, 66, 46)], "spot": 3,
                "helmet": (84, 76, 52), "vest": (62, 56, 40), "boots": (46, 34, 24), "skin": (186, 136, 104)},
}


def camo(rnd, pal):
    """Поле 64×64 пятен камуфляжа."""
    field = [[pal["camo"][0]] * 64 for _ in range(64)]
    s = pal["spot"]
    for _ in range(int(900 / s)):
        cx, cy, c = rnd.randrange(64), rnd.randrange(64), rnd.choice(pal["camo"][1:])
        for _ in range(rnd.randint(s, s * 4)):
            field[cy % 64][cx % 64] = c
            cx += rnd.choice((-1, 0, 1))
            cy += rnd.choice((-1, 0, 1))
    return field


def skin(faction, role):
    pal = PALETTES[faction]
    rnd = random.Random(f"{faction}/{role}")
    field = camo(rnd, pal)
    px = [[(0, 0, 0, 0)] * 64 for _ in range(64)]

    def fill(x, y, w, h, color):
        for j in range(y, y + h):
            for i in range(x, x + w):
                px[j][i] = rgb(color)

    def cloth(x, y, w, h):
        for j in range(y, y + h):
            for i in range(x, x + w):
                px[j][i] = rgb(field[j][i])

    # голова: лицо, каска сверху и по бокам
    fill(8, 0, 16, 8, pal["helmet"])          # верх и низ
    fill(0, 8, 32, 8, pal["skin"])            # бока
    fill(0, 8, 32, 3, pal["helmet"])
    fill(24, 11, 8, 3, pal["helmet"])         # затылок
    fill(9, 12, 2, 1, (240, 240, 240))
    fill(13, 12, 2, 1, (240, 240, 240))
    fill(10, 12, 1, 1, (52, 60, 70))
    fill(13, 12, 1, 1, (52, 60, 70))
    fill(11, 14, 2, 1, (150, 100, 82))
    # корпус, руки, ноги
    cloth(16, 16, 24, 16)
    for x, y in ((40, 16), (32, 48)):
        cloth(x, y, 16, 16)
        fill(x, y + 14, 16, 2, pal["skin"])   # кисти
        fill(x + 8, y, 4, 4, pal["skin"])     # низ руки
    for x, y in ((0, 16), (16, 48)):
        cloth(x, y, 16, 16)
        fill(x, y + 13, 16, 3, pal["boots"])
        fill(x + 8, y, 4, 4, pal["boots"])    # подошва
    # разгрузка: перед и спина, ремень, подсумки
    for x in (20, 32):
        fill(x, 22, 8, 6, pal["vest"])
        fill(x + 1, 20, 1, 2, pal["vest"])
        fill(x + 6, 20, 1, 2, pal["vest"])
    fill(16, 29, 24, 1, pal["boots"])
    for x in (21, 24, 26):
        fill(x, 25, 1, 2, pal["boots"])
    # приметы роли
    if role == "medic":
        for x, y in ((44, 22), (36, 54)):
            fill(x, y, 4, 2, (232, 232, 232))  # белая повязка на плече
    elif role.endswith("officer"):
        fill(20, 21, 2, 1, (214, 178, 70))
        fill(8, 9, 8, 1, (214, 178, 70))
    elif role.startswith("pilot"):
        fill(8, 10, 8, 2, (40, 46, 56))        # визор поднят
    elif role.startswith("mechanic"):
        fill(8, 9, 8, 1, (40, 40, 40))         # шлемофон
        fill(0, 10, 8, 4, (40, 40, 40))
        fill(16, 10, 8, 4, (40, 40, 40))
    elif role in ("sniper", "scout", "marksman"):
        for _ in range(60):
            x, y = rnd.randrange(32), rnd.randrange(8, 12)
            px[y][x] = rgb(rnd.choice(pal["camo"]))
    elif role in ("hat", "lat", "anti_air"):
        fill(34, 21, 2, 8, pal["boots"])       # тубус за спиной
    elif role == "sapper":
        fill(33, 24, 6, 4, (110, 92, 52))      # ранец
    elif role == "drone_operator":
        fill(34, 22, 4, 3, (30, 34, 40))
    return px


def main():
    for faction, flag in (("germany", flag_germany), ("militia", flag_militia)):
        png(os.path.join(TEX, "gui", "flags", faction + ".png"), 64, 36, flag())
        for role in ROLES:
            png(os.path.join(TEX, "skins", faction, role + ".png"), 64, 64, skin(faction, role))
        print(faction, "флаг и", len(ROLES), "скинов")


if __name__ == "__main__":
    main()
