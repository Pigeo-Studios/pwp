#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Генератор макетов построек-установок Frontline Combat Pack (АГС-17, «Корнет», ДШК).

Макет — зелёный/красный полупрозрачный куб-силуэт в форме модели установки, как у РЭБ
(tools/generate_reb_blueprint.py): геометрия берётся из .geo.json пака FCP (jar в Pwpfiles/mods),
текстура однотонная, UV не нужны. Отличия от РЭБ:

- Полная цепочка поворотов Bedrock -> Java как в GeckoLib: у кубов есть свои rotation/pivot, а у костей —
  rotation/pivot и родители (ножки ДШК, ствол). Точка идёт через поворот куба, затем через кости вверх по родителям.
  Ось X зеркалится (x -> -x, pivot тоже), углы (-rx, -ry, rz), порядок X -> Y -> Z.
- Начало координат модели (позиция сущности) = центр блока, поэтому макет совпадает с готовой установкой
  (блок-стейт facing=north — это сущность с yaw 180, поворот блоком идёт вокруг центра, как у сущности).
  Масштаб 1:1; уменьшается, только если не влезает в предел Java-блокмодели (-16..32 px по каждой оси).
- Наклонные длинные кубы (ствол, ножки) режутся на ступеньки вдоль длинной оси, иначе AABB наклонного куба толстый.
- Повёрнутые плоские кубы (нулевая толщина — ленты, кожухи) пропускаются.

Модели: <имя>_construction(.json/_invalid.json), текстуры — однотонные 64x64 (зелёная / красная, alpha 140).

Запуск: py -3 tools/generate_emplacement_blueprints.py [fcp_ags_construction|fcp_atgm_construction|fcp_mg_construction]
"""
import json
import math
import os
import struct
import sys
import zipfile
import zlib

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare")
OUT_MODELS = os.path.join(ASSETS, "models", "block")
OUT_TEXTURES = os.path.join(ASSETS, "textures", "block")

# Pwpfiles лежит рядом с репозиторием (в worktree — на три уровня выше: .claude/worktrees/<имя>)
PWPFILES_CANDIDATES = [
    os.environ.get("PWPFILES_DIR", ""),
    os.path.join(BASE, "..", "Pwpfiles"),
    os.path.join(BASE, "..", "..", "..", "..", "Pwpfiles"),
]
FCP_JAR_NAME = "fcp-2.0.0.jar"

GREEN = (87, 182, 7, 140)
RED = (237, 0, 0, 140)

MIN_THICKNESS = 0.02
LIMIT_LO = -16.0  # предел Java-блокмодели: координаты элементов от -16 до 32
LIMIT_HI = 32.0
MAX_SLICES = 8

# (geo в паке, имя модели/текстуры блока)
VARIANTS = [
    ("empl_ags17", "fcp_ags_construction"),
    ("empl_kornet", "fcp_atgm_construction"),
    ("empl_dshk", "fcp_mg_construction"),
]


def find_fcp_jar():
    for d in PWPFILES_CANDIDATES:
        if not d:
            continue
        p = os.path.join(d, "mods", FCP_JAR_NAME)
        if os.path.exists(p):
            return p
    return None


def read_geo(jar, name):
    with zipfile.ZipFile(jar) as z:
        with z.open(f"assets/fcp/geo/{name}.geo.json") as f:
            return json.load(f)["minecraft:geometry"][0]


def rot_vec(v, deg):
    """Поворот вокруг осей X, Y, Z по очереди (порядок X -> Y -> Z, градусы, математические знаки)."""
    x, y, z = v
    rx, ry, rz = (math.radians(a) for a in deg)
    cosx, sinx = math.cos(rx), math.sin(rx)
    y, z = y * cosx - z * sinx, y * sinx + z * cosx
    cosy, siny = math.cos(ry), math.sin(ry)
    x, z = x * cosy + z * siny, -x * siny + z * cosy
    cosz, sinz = math.cos(rz), math.sin(rz)
    x, y = x * cosz - y * sinz, x * sinz + y * cosz
    return x, y, z


def to_java_rot(rot):
    """Bedrock -> Java (GeckoLib): углы (-rx, -ry, rz)."""
    return [-rot[0], -rot[1], rot[2]]


def to_java_pivot(p):
    """Ось X зеркалится."""
    return [-p[0], p[1], p[2]]


def rotate_about(pt, pivot, rot):
    r = rot_vec([pt[i] - pivot[i] for i in range(3)], rot)
    return [pivot[i] + r[i] for i in range(3)]


def is_zero(rot):
    return all(abs(a) < 0.001 for a in rot)


def bone_chain(bones, name):
    """Кости от самой кости вверх до корня: [(pivot_java, rot_java), ...]."""
    by_name = {b["name"]: b for b in bones}
    chain = []
    cur = by_name.get(name)
    guard = 0
    while cur is not None and guard < 32:
        rot = [float(a) for a in cur.get("rotation", [0, 0, 0])]
        pivot = [float(a) for a in cur.get("pivot", [0, 0, 0])]
        chain.append((to_java_pivot(pivot), to_java_rot(rot)))
        cur = by_name.get(cur.get("parent"))
        guard += 1
    return chain


def split_long_axis(origin, size, thin):
    """Режет куб на ступеньки вдоль длинной локальной оси (иначе AABB наклонного куба толстый)."""
    axis = max(range(3), key=lambda i: size[i])
    others = [size[i] for i in range(3) if i != axis]
    thick = max(max(others), thin)
    n = max(1, min(MAX_SLICES, int(math.ceil(size[axis] / (1.5 * thick)))))
    step = size[axis] / n
    for k in range(n):
        o = list(origin)
        sz = list(size)
        o[axis] = origin[axis] + step * k
        sz[axis] = step
        yield o, sz


def corners(origin, size):
    for c in ((0, 0, 0), (1, 0, 0), (0, 1, 0), (0, 0, 1), (1, 1, 0), (1, 0, 1), (0, 1, 1), (1, 1, 1)):
        yield [origin[i] + size[i] * c[i] for i in range(3)]


def bake(origin, size, cube_pivot, cube_rot, chain):
    """AABB куба после поворота куба и всех костей цепочки (всё в осях Java)."""
    lo = [float("inf")] * 3
    hi = [-float("inf")] * 3
    for pt in corners(origin, size):
        if not is_zero(cube_rot):
            pt = rotate_about(pt, cube_pivot, cube_rot)
        for pivot, rot in chain:
            if not is_zero(rot):
                pt = rotate_about(pt, pivot, rot)
        for i in range(3):
            lo[i] = min(lo[i], pt[i])
            hi[i] = max(hi[i], pt[i])
    return lo, hi


def load_cubes(geom):
    """Кубы геометрии как AABB в осях Java: [(origin, size)], число пропущенных плоских повёрнутых."""
    bones = geom["bones"]
    out = []
    dropped = 0
    for bone in bones:
        chain = bone_chain(bones, bone["name"])
        chain_rotated = any(not is_zero(r) for _, r in chain)
        for cube in bone.get("cubes", []):
            o = [float(a) for a in cube["origin"]]
            sz = [float(a) for a in cube["size"]]
            if all(abs(s) < 0.001 for s in sz):
                continue
            crot = [float(a) for a in cube.get("rotation", [0, 0, 0])]
            piv = [float(a) for a in cube.get("pivot", [])] or [o[i] + sz[i] / 2.0 for i in range(3)]
            # Bedrock -> Java: x зеркалится
            o = [-(o[0] + sz[0]), o[1], o[2]]
            piv = to_java_pivot(piv)
            crot = to_java_rot(crot)
            rotated = chain_rotated or not is_zero(crot)
            flat = [i for i, s in enumerate(sz) if abs(s) < 0.001]
            if flat and rotated:
                dropped += 1
                continue
            for i in flat:
                sz[i] = MIN_THICKNESS
            if not rotated:
                out.append((tuple(o), tuple(sz)))
                continue
            for po, ps in split_long_axis(o, sz, 0.7):
                lo, hi = bake(po, ps, piv, crot, chain)
                out.append((tuple(lo), tuple(hi[i] - lo[i] for i in range(3))))
    return out, dropped


def fit(cubes):
    """Масштаб 1:1 вокруг начала координат (центр блока 8,8); меньше — только если не влезает в предел модели."""
    lo = [min(c[0][i] for c in cubes) for i in range(3)]
    hi = [max(c[0][i] + c[1][i] for c in cubes) for i in range(3)]
    scale = 1.0
    # x/z относительно центра блока (8), y от земли (0)
    for i in (0, 2):
        if 8.0 + hi[i] > LIMIT_HI:
            scale = min(scale, (LIMIT_HI - 8.0) / hi[i])
        if 8.0 + lo[i] < LIMIT_LO:
            scale = min(scale, (8.0 - LIMIT_LO) / -lo[i])
    if hi[1] > LIMIT_HI:
        scale = min(scale, LIMIT_HI / hi[1])
    if lo[1] < LIMIT_LO:
        scale = min(scale, LIMIT_LO / lo[1])
    out = []
    for (ox, oy, oz), (sx, sy, sz) in cubes:
        out.append((
            (8.0 + ox * scale, oy * scale, 8.0 + oz * scale),
            (sx * scale, sy * scale, sz * scale),
        ))
    print(f"  масштаб {scale:.3f}, габарит x {lo[0]:.1f}..{hi[0]:.1f}, y {lo[1]:.1f}..{hi[1]:.1f}, z {lo[2]:.1f}..{hi[2]:.1f}")
    return out


def build_model(cubes, texture):
    elements = []
    for i, (origin, size) in enumerate(cubes):
        x, y, z = origin
        sx, sy, sz = size
        faces = {face: {"uv": [0, 0, 16, 16], "texture": "#all"}
                 for face in ("down", "up", "north", "south", "west", "east")}
        elements.append({
            "name": f"part{i}",
            "from": [round(v, 4) for v in (x, y, z)],
            "to": [round(v, 4) for v in (x + sx, y + sy, z + sz)],
            "faces": faces,
        })
    return {
        "parent": "block/block",
        "render_type": "minecraft:translucent",
        "textures": {"all": texture, "particle": texture},
        "elements": elements,
    }


def write_png(path, size, rgba):
    """Однотонная PNG (прозрачность из альфа-канала), без внешних библиотек."""
    w = h = size
    raw = (b"\x00" + bytes(rgba) * w) * h

    def chunk(tag, data):
        c = tag + data
        return struct.pack(">I", len(data)) + c + struct.pack(">I", zlib.crc32(c) & 0xFFFFFFFF)

    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(raw, 9))
           + chunk(b"IEND", b""))
    with open(path, "wb") as f:
        f.write(png)


def main():
    jar = find_fcp_jar()
    if jar is None:
        print(f"Останавливаюсь: {FCP_JAR_NAME} не найден в Pwpfiles/mods")
        return 1
    os.makedirs(OUT_MODELS, exist_ok=True)
    os.makedirs(OUT_TEXTURES, exist_ok=True)
    only = set(sys.argv[1:])
    for geo_name, out_name in VARIANTS:
        if only and out_name not in only:
            continue
        print(out_name, "<-", geo_name)
        cubes, dropped = load_cubes(read_geo(jar, geo_name))
        if dropped:
            print(f"  пропущено плоских повёрнутых кубов: {dropped}")
        cubes = fit(cubes)
        for suffix, color in (("", GREEN), ("_invalid", RED)):
            tex = f"pwpwarfare:block/{out_name}{suffix}"
            with open(os.path.join(OUT_MODELS, f"{out_name}{suffix}.json"), "w", encoding="utf-8") as f:
                json.dump(build_model(cubes, tex), f, ensure_ascii=False, indent=2)
            write_png(os.path.join(OUT_TEXTURES, f"{out_name}{suffix}.png"), 64, color)
        print(f"  модели {out_name}(.json/_invalid.json): {len(cubes)} кубов")
    return 0


if __name__ == "__main__":
    sys.exit(main())
