"""map_config.json карты и тактический PNG из плана генератора."""

from __future__ import annotations

import json
import math

import numpy as np
from PIL import Image, ImageDraw, ImageFont

from .world import BUILD, FIELD, FOREST, MAIN, PLOT, RIVER, ROAD, SPECIAL, YARD

FACTIONS = ["ukraine", "russia", "usa", "nato", "insurgency", "pmc", "germany", "militia"]


def _cyl(x, z, r, ylo=-64, yhi=200):
    return {"shape": "cylinder", "pos1": {"x": int(x - r), "y": ylo, "z": int(z - r)},
            "pos2": {"x": int(x + r), "y": yhi, "z": int(z + r)}}


def _point(name, x, z, r, bp, rp):
    d = {"name": name}
    d.update(_cyl(x, z, r, -64, 200))
    d.update({"bluePriority": bp, "redPriority": rp, "captureTimeMinutes": 2, "ticketPenalty": 60,
              "captureDeduction": 0, "lockDurationMinutes": 0})
    return d


# Площадки техники: одна машина на площадку (DivisionPlan). Наземные GROUND/AIR — универсальные: дивизия ставит
# на них свои машины по кругу ролей. Самая большая дивизия — 14 наземных и 7 воздушных, берём с запасом.
MAIN_ROLES = ["GROUND"] * 16 + ["AIR"] * 8
# «Плацдарм» берёт лёгкую дивизию (DivisionPlan.sizeFor): до 14 наземных и 2 воздушных; снабжение — своим слотом
MICRO_ROLES = ["SUPPLY"] + ["GROUND"] * 13 + ["AIR"] * 2
# «Разминка» — 2 MRAP и транспорт (AGENTS.md)
WARM_ROLES = ["MRAP", "MRAP", "TRANSPORT"]


PAD_LEN, PAD_WID = 13, 7  # площадка машины: длина вдоль выезда (к врагу), ширина поперёк
PAD_PITCH = 9  # шаг площадок в ряду (2 блока между)
LANE = 11  # проезд к воротам посередине рядов площадок
ROW_PITCH = 25  # шаг рядов: площадка 13 + проезд 12
HELI_PITCH = 16


def pad_layout(n_ground, n_air):
    """Раскладка площадок базы в её осях: u — к врагу (выезд), v — поперёк. Наземные — рядами поперёк выезда
    (между рядами проезд 12 блоков, первый в списке — в центре переднего ряда, у выезда: туда дивизия ставит
    снабжение), вертолётные — отдельным полем позади места появления. [(u, v)] в порядке ролей."""
    per_row = n_ground if n_ground <= 4 else (n_ground + 1) // 2
    rows = (n_ground + per_row - 1) // per_row if n_ground else 0
    out = []
    for i in range(n_ground):
        row, k = divmod(i, per_row)
        in_row = min(per_row, n_ground - row * per_row)
        # от центра к краям: 0, +1, -1, +2, -2 ...
        # посередине ряда — проезд к воротам шириной LANE (машина заднего ряда едет прямо, не упираясь
        # в передний): площадки по обе стороны от него, первые — у проезда, дальше — к краям
        left = in_row // 2
        side = 1 if k % 2 == 0 else -1
        n = k // 2
        if side < 0 and n >= left or side > 0 and n >= in_row - left:
            side, n = -side, k - min(left, in_row - left) * 1  # одна сторона кончилась — дальше по другой
        v = side * (LANE / 2 + PAD_WID / 2 + n * PAD_PITCH)
        u = 14 + ROW_PITCH * (rows - 1 - row)
        out.append((u, v))
    for i in range(n_air):
        row, k = divmod(i, 4)
        in_row = min(4, n_air - row * 4)
        out.append((-28 - HELI_PITCH * row, (k - (in_row - 1) / 2) * HELI_PITCH))
    return out


def _pads(plan, cx, cz, roles, toward_x, spacing=13):
    """Площадки базы в мировых координатах (toward_x: +1 — враг на востоке); машины смотрят к выезду."""
    yaw = 270 if toward_x > 0 else 90
    ground = [r for r in roles if r != "AIR"]
    air = [r for r in roles if r == "AIR"]
    lay = pad_layout(len(ground), len(air))
    out = []
    for role, (u, v) in zip(ground + air, lay):
        x, z = int(round(cx + toward_x * u)), int(round(cz + v))
        out.append({"role": role, "x": x, "y": plan.height_at(x, z) + 1, "z": z, "yaw": yaw, "surface": True})
    return out


def build_config(spec, plan) -> dict:
    pts = {n: (x, z, r) for (n, x, z, r) in spec.POINTS}
    order = sorted(spec.POINTS, key=lambda q: q[1])  # запад -> восток: синие с запада
    N = len(order)
    cps = []
    for i, (n, x, z, r) in enumerate(order):
        cps.append(_point(n, x, z, r, i + 1, N - i))
    mains = []
    teams = {}
    pads = {}
    for team, (x, z, r) in spec.MAINS.items():
        mz = {"team": team}
        mz.update(_cyl(x, z, r))
        mains.append(mz)
        toward = 1 if x < 0 else -1
        teams[team] = {"faction": "ukraine" if team == "BLUE" else "russia", "tickets": 800,
                       "spawn": {"dimension": "minecraft:overworld", "x": x, "y": plan.height_at(x, z) + 1, "z": z}}
        pads[team] = _pads(plan, x, z, MAIN_ROLES, toward)
    # линии AAS / «Вторжения» (свободные паттерны: лобби берёт случайную, слой может закрепить свою)
    lanes = []
    for lname, names in spec.LANES.items():
        lp = sorted([(n,) + pts[n] for n in names], key=lambda q: q[1])
        lanes.append({"name": lname, "points": [_point(n, x, z, r, i + 1, len(lp) - i)
                                                for i, (n, x, z, r) in enumerate(lp)]})
    # «Плацдарм»
    micro_names = spec.MICRO["points"]
    mp = sorted([(n,) + pts[n] for n in micro_names], key=lambda q: q[1])
    micro_pts = [_point(n, x, z, r, i + 1, len(mp) - i) for i, (n, x, z, r) in enumerate(mp)]
    micro = {"pattern": "micro", "mainZones": [], "spawns": {}, "vehicleSpawners": {}}
    for team in ("BLUE", "RED"):
        x, z, r = spec.MICRO[team]
        mz = {"team": team}
        mz.update(_cyl(x, z, max(40, r + 6)))
        micro["mainZones"].append(mz)
        micro["spawns"][team] = {"dimension": "minecraft:overworld", "x": x, "z": z}
        toward = 1 if x < 0 else -1
        micro["vehicleSpawners"][team] = _pads(plan, x, z, MICRO_ROLES, toward, spacing=12)
    # «Разминка»
    wp = spec.WARMUP
    n = wp["point"]
    x, z, r = pts[n]
    warm_pts = [_point(n, x, z, r, 1, 1)]
    warm = {"pattern": "warmup", "mainZones": [], "spawns": {}, "vehicleSpawners": {}}
    for team in ("BLUE", "RED"):
        x, z, r = wp[team]
        mz = {"team": team}
        mz.update(_cyl(x, z, 40))
        warm["mainZones"].append(mz)
        warm["spawns"][team] = {"dimension": "minecraft:overworld", "x": x, "z": z}
        toward = 1 if x < 0 else -1
        warm["vehicleSpawners"][team] = _pads(plan, x, z, WARM_ROLES, toward, spacing=12)
    bx = (wp["BLUE"][0] + wp["RED"][0]) // 2
    bz = (wp["BLUE"][1] + wp["RED"][1]) // 2
    warm["mapBounds"] = {"centerX": bx, "centerZ": bz, "sizeBlocks": wp["size"]}
    mid = spec.ID
    layers = []
    for i, lname in enumerate(spec.LANES):
        tag = ["center", "north", "south", "river", "extra"][i]
        layers.append({"id": f"{mid}_aas_{tag}", "mode": "aas", "pattern": lname})
    layers += [
        {"id": f"{mid}_aas_dusk", "mode": "aas", "time": "dusk", "weather": "rain", "weight": 6},
        {"id": f"{mid}_raas_v1", "mode": "raas"},
        {"id": f"{mid}_raas_dawn", "mode": "raas", "time": "dawn", "weather": "fog", "fog": 160, "weight": 6},
        {"id": f"{mid}_invasion_v1", "mode": "invasion"},
        {"id": f"{mid}_invasion_south", "mode": "invasion", "pattern": "Юг", "weight": 6},
        {"id": f"{mid}_micro_v1", "mode": "micro"},
        {"id": f"{mid}_micro_fog", "mode": "micro", "weather": "fog", "fog": 96, "weight": 6},
        {"id": f"{mid}_warmup", "mode": "warmup"},
    ]
    cfg = {
        "name": mid,
        "displayName": spec.NAMES["en_us"],
        "description": spec.DESCRIPTION,
        "maxPlayers": 80,
        "minPlayers": 2,
        "image": mid,
        "version": "1.0",
        "mode": "aas",
        "modeDisplayName": "Наступление и оборона",
        "availableFactions": FACTIONS,
        "modes": {
            "invasion": {"attackerTickets": 300, "defenderTickets": 1400, "captureBonus": 100,
                         "setupPhaseSeconds": 300},
            "raas": {"pattern": "raas"},
            "micro": micro,
            "warmup": warm,
        },
        "layers": layers,
        "teams": teams,
        "settings": {"respawnTimer": 15, "deathTicketCost": 2},
        "mainZones": mains,
        "capturePoints": cps,
        "capturePointPatterns": lanes + [
            {"name": "raas", "points": cps},
            {"name": "micro", "points": micro_pts},
            {"name": "warmup", "points": warm_pts},
        ],
        "vehicleSpawners": pads,
        "mapBounds": {"centerX": 0, "centerZ": 0, "sizeBlocks": spec.PLAY},
    }
    return cfg


# ---------------- тактический PNG ----------------
ZONE_RGB = {
    0: (106, 132, 82),  # поле/луг
    ROAD: (196, 186, 160),
    RIVER: (70, 118, 160),
    PLOT: (150, 140, 112),
    BUILD: (120, 110, 100),
    MAIN: (120, 140, 96),
    FIELD: (150, 156, 92),
    SPECIAL: (126, 144, 96),
    FOREST: (62, 92, 56),
    YARD: (118, 138, 90),
}


def tactical_png(spec, plan, path, footprints=None):
    """1 пиксель = 1 блок на квадрате mapBounds: рельеф тенью, зоны цветом, постройки — тёмные пятна."""
    ext = plan.ext
    half = spec.PLAY // 2
    a, b = ext - half, ext + half
    zone = plan.zone[a:b, a:b]
    h = plan.h[a:b, a:b].astype(np.float32)
    rgb = np.zeros(zone.shape + (3,), dtype=np.float32)
    for z, c in ZONE_RGB.items():
        rgb[zone == z] = c
    # поля — по цвету посева
    wat = plan.water[a:b, a:b] > plan.h[a:b, a:b]
    rgb[wat] = (70, 118, 160)
    # высотная окраска: низины темнее и зеленее, бугры светлее (как гипсометрия на картах Squad)
    lo, hi = np.percentile(h, 3), np.percentile(h, 97)
    t = np.clip((h - lo) / max(hi - lo, 1.0), 0, 1)[:, :, None]
    land = ~wat
    rgb[land] = (rgb * (0.82 + 0.30 * t) + np.array([18, 10, -6]) * t)[land]
    # тень рельефа: свет с северо-запада, градиент по 3 блокам
    from .terrain import box_blur
    hs = box_blur(h, 2)
    gx = np.zeros_like(hs)
    gz = np.zeros_like(hs)
    gx[:, 3:] = (hs[:, 3:] - hs[:, :-3]) / 3
    gz[3:, :] = (hs[3:, :] - hs[:-3, :]) / 3
    shade = np.clip(1.0 - (gx + gz) * 0.55, 0.6, 1.35)
    rgb *= shade[:, :, None]
    # горизонтали через 4 блока
    cont = (np.floor(h / 4) != np.floor(np.roll(h, 1, 0) / 4)) | (np.floor(h / 4) != np.floor(np.roll(h, 1, 1) / 4))
    rgb[cont & ~wat] *= 0.84
    # постройки: пятна из плана
    if footprints is not None:
        fp = footprints[a:b, a:b]
        rgb[fp == 1] = (88, 78, 70)
        rgb[fp == 2] = (60, 92, 54)
    img = Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8))
    img.save(path)
    return img


def footprint_map(plan):
    """Маска: 1 — крыша/стена постройки (не мягкой), 2 — крона дерева."""
    n = plan.n
    fp = np.zeros((n, n), dtype=np.uint8)
    for pl in plan.places:
        s = pl.s
        if pl.soft:
            if s.h >= 5:
                x0, z0 = pl.x + plan.ext, pl.z + plan.ext
                top = (s.a > 0).any(axis=0)
                sub = fp[max(z0, 0) : z0 + s.d, max(x0, 0) : x0 + s.w]
                t = top[: sub.shape[0], : sub.shape[1]]
                sub[(t) & (sub == 0)] = 2
            continue
        if s.h < 3 or "bridge" in s.meta.tags:
            continue
        x0, z0 = pl.x + plan.ext, pl.z + plan.ext
        ys = slice(max(0 - s.ylo + 2, 0), s.h)
        solid = (s.a[ys] > 0).sum(axis=0) >= 2
        sub = fp[max(z0, 0) : z0 + s.d, max(x0, 0) : x0 + s.w]
        t = solid[: sub.shape[0], : sub.shape[1]]
        sub[t] = 1
    return fp
