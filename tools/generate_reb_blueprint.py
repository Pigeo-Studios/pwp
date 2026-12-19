#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Генератор моделей строительных макетов uncomplicated-fpv (reb / reb_mini).

Дизайн (с 06.08.2026): макеты РЭБ — ЗЕЛЁНЫЕ/КРАСНЫЕ кубы БЕЗ текстур в форме
модели: геометрия кубов берётся из .geo.json (origin/size/rotation), текстура
однотонная (как wall_ghost/wall_invalid). Никакой UV-развёртки — текстура на
макете не нужна (решение юзера).

Обработка геометрии:
- перевод Bedrock -> Java как в GeckoLib (так модель рисует сам мод): ось X
  зеркалится (x -> -x, pivot тоже), углы поворота (-rx, -ry, rz), порядок
  X -> Y -> Z. Раньше знаки были «как в математике», и наклонные ноги треноги
  расходились наружу вместо схождения к корпусу;
- кубы с rotation/pivot бейкаются в AABB (Java-блокмодели не умеют
  многокоординатные повороты); длинные наклонные кубы (ноги, антенны) перед
  этим режутся на ступеньки вдоль длинной оси — иначе AABB наклонной ноги
  превращается в толстый куб;
- модель ставится в центр блока по габариту (не в угол), в плане — в блок с
  полем 1 px, по высоте — до 2 блоков (32 px), ось Y — от земли;
- тонкие кубы с поворотом (пропеллеры) пропускаются целиком;
- нулевая толщина без поворота -> 0.02 (Java-модель не умеет from == to);
- у всех кубов эмитятся все 6 граней с [0,0,16,16] (текстура однотонная).

Модели: reb_construction(.json/_invalid.json) — куб-форма большого РЭБ,
reb_mini_construction(.json/_invalid.json) — куб-форма мини-РЭБ,
drone_relay_construction(.json/_invalid.json) — ретранслятор дронов (geo из
tools/generate_drone_relay_model.py; растяжки и кабель не берутся — слишком широкий след;
поворот кости по Y учитывается — ноги треноги стоят на костях с поворотом).
Текстуры: однотонные 64x64 RGBA (зелёный (87,182,7) / красный (237,0,0),
alpha 140 — как у wall_ghost/wall_invalid), генерируются чистым Python
(zlib + struct), pythonnet НЕ нужен.

Запуск: py -3 tools/generate_reb_blueprint.py [reb_construction|reb_mini_construction|drone_relay_construction]
"""
import json
import math
import os
import shutil
import struct
import sys
import zlib
import zipfile

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TMP = os.path.join(os.environ.get("TEMP", "/tmp"), "opencode")
ASSETS = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare")
OUT_MODELS = os.path.join(ASSETS, "models", "block")
OUT_TEXTURES = os.path.join(ASSETS, "textures", "block")

UFPV_JAR = os.path.join(BASE, "..", "Pwpfiles", "mods", "uncomplicated-fpv-1.0.0.jar")
# геометрия берётся из форка (pwp-fpv), жарник — запасной путь
GEO_DIR = os.path.join(BASE, "pwp-fpv", "src", "main", "resources", "assets", "uncomplicatedfpv", "geo")

GREEN = (87, 182, 7, 140)
RED = (237, 0, 0, 140)

MIN_THICKNESS = 0.02
MAX_HEIGHT = 32.0  # предел Java-блокмодели по высоте (2 блока)


def extract_from_jar():
    """Возвращает папку с geo.json РЭБ: форк pwp-fpv, иначе распаковка из жарника UFPV."""
    wanted = {"reb_max.geo.json", "reb_mini.geo.json", "drone_relay.geo.json"}
    if all(os.path.exists(os.path.join(GEO_DIR, n)) for n in wanted):
        return GEO_DIR
    if not os.path.exists(UFPV_JAR):
        print(f"WARN: UFPV jar не найден: {UFPV_JAR}")
        return None
    os.makedirs(TMP, exist_ok=True)
    found = set()
    with zipfile.ZipFile(UFPV_JAR) as z:
        for name in z.namelist():
            base = os.path.basename(name)
            if base in wanted and base not in found:
                with z.open(name) as src, open(os.path.join(TMP, base), "wb") as dst:
                    shutil.copyfileobj(src, dst)
                found.add(base)
    for missing in wanted - found:
        print(f"WARN: {missing} не найден в жарнике")
    return TMP if found else None


def rot_vec(v, deg):
    """Поворот вектора вокруг осей X, Y, Z (порядок X -> Y -> Z, углы в градусах, математические знаки)."""
    x, y, z = v
    rx, ry, rz = (math.radians(a) for a in deg)
    cosx, sinx = math.cos(rx), math.sin(rx)
    y, z = y * cosx - z * sinx, y * sinx + z * cosx
    cosy, siny = math.cos(ry), math.sin(ry)
    x, z = x * cosy + z * siny, -x * siny + z * cosy
    cosz, sinz = math.cos(rz), math.sin(rz)
    x, y = x * cosz - y * sinz, x * sinz + y * cosz
    return x, y, z


def bake_box(origin, size, pivot, rotation, bone=None):
    """AABB куба (min, max) после поворота вокруг pivot (и затем кости — bone = (pivot, rotation));
    всё уже в осях Java (x зеркален, углы GeckoLib)."""
    mins = [float("inf")] * 3
    maxs = [-float("inf")] * 3
    for corner in ((0, 0, 0), (1, 0, 0), (0, 1, 0), (0, 0, 1), (1, 1, 0), (1, 0, 1), (0, 1, 1), (1, 1, 1)):
        pt = [origin[i] + size[i] * corner[i] for i in range(3)]
        r = rot_vec([pt[i] - pivot[i] for i in range(3)], rotation)
        w = [pivot[i] + r[i] for i in range(3)]
        if bone is not None:
            bp, br = bone
            r = rot_vec([w[i] - bp[i] for i in range(3)], br)
            w = [bp[i] + r[i] for i in range(3)]
        for i in range(3):
            mins[i] = min(mins[i], w[i])
            maxs[i] = max(maxs[i], w[i])
    return tuple(mins), tuple(maxs)


def load_cubes(geo_path, skip_bones=()):
    """Читает кубы из geo.json (origin/size/rotation/pivot) в осях Java, как их строит GeckoLib.
    skip_bones — кости (и их потомки), которых на макете нет."""
    with open(geo_path, "r", encoding="utf-8") as f:
        data = json.load(f)
    geom = data["minecraft:geometry"][0]
    parents = {b["name"]: b.get("parent") for b in geom.get("bones", [])}

    def skipped(name):
        while name:
            if name in skip_bones:
                return True
            name = parents.get(name)
        return False

    cubes = []
    for bone in geom.get("bones", []):
        if skipped(bone["name"]):
            continue
        bone_rot = [float(a) for a in bone.get("rotation", [0, 0, 0])]
        bone_tf = None
        if any(abs(a) > 0.001 for a in bone_rot):
            bp = [float(p) for p in bone.get("pivot", [0, 0, 0])]
            bone_tf = ([-bp[0], bp[1], bp[2]], [-bone_rot[0], -bone_rot[1], bone_rot[2]])
        for cube in bone.get("cubes", []):
            origin = [float(x) for x in cube["origin"]]
            size = [float(x) for x in cube["size"]]
            if all(abs(s) < 0.001 for s in size):
                continue
            rotation = [float(a) for a in cube.get("rotation", [0, 0, 0])]
            pivot = [float(p) for p in cube.get("pivot", [])] or [
                origin[0] + size[0] / 2.0,
                origin[1] + size[1] / 2.0,
                origin[2] + size[2] / 2.0,
            ]
            # Bedrock -> Java (GeckoLib): x зеркалится, углы (-rx, -ry, rz)
            origin[0] = -(origin[0] + size[0])
            pivot[0] = -pivot[0]
            rotation = [-rotation[0], -rotation[1], rotation[2]]
            cubes.append({"origin": origin, "size": size, "rotation": rotation, "pivot": pivot, "bone": bone_tf})
    return cubes


def split_long_axis(origin, size, thin):
    """Режет повёрнутый куб на ступеньки вдоль длинной локальной оси (иначе AABB толстый)."""
    axis = max(range(3), key=lambda i: size[i])
    others = [size[i] for i in range(3) if i != axis]
    thick = max(max(others), thin)
    n = max(1, min(8, int(math.ceil(size[axis] / (1.5 * thick)))))
    step = size[axis] / n
    for k in range(n):
        o = list(origin)
        sz = list(size)
        o[axis] = origin[axis] + step * k
        sz[axis] = step
        yield o, sz


def prepare_cubes(raw_cubes):
    """Толщина для нулевых осей, бейк поворотов в AABB, пропуск тонких повёрнутых."""
    prepared = []
    dropped = 0
    for cube in raw_cubes:
        origin = cube["origin"]
        size = cube["size"]
        rotation = cube["rotation"]
        pivot = cube["pivot"]
        bone = cube.get("bone")
        rotated = any(abs(a) > 0.001 for a in rotation) or bone is not None
        thin_axis = [i for i, s in enumerate(size) if abs(s) < 0.001]
        if thin_axis and rotated:
            dropped += 1
            continue
        if thin_axis:
            size = list(size)
            for i in thin_axis:
                size[i] = MIN_THICKNESS
        if rotated:
            for o, sz in split_long_axis(origin, size, 0.7):
                lo, hi = bake_box(o, sz, pivot, rotation, bone)
                prepared.append((lo, tuple(hi[i] - lo[i] for i in range(3))))
        else:
            prepared.append((tuple(origin), tuple(size)))
    return prepared, dropped


def fit_into_block(cubes):
    """Центр блока по габариту модели, равномерный масштаб с полем 1 px, Y — от земли."""
    min_x = min(c[0][0] for c in cubes)
    max_x = max(c[0][0] + c[1][0] for c in cubes)
    min_y = min(c[0][1] for c in cubes)
    max_y = max(c[0][1] + c[1][1] for c in cubes)
    min_z = min(c[0][2] for c in cubes)
    max_z = max(c[0][2] + c[1][2] for c in cubes)
    cx = (min_x + max_x) / 2.0
    cz = (min_z + max_z) / 2.0
    # высота — до 2 блоков (потолок Java-модели 32 px; настоящий РЭБ ~2,2 блока), в плане — в пределах блока
    scale = min(MAX_HEIGHT / (max_y - min_y), 14.0 / (max_x - min_x), 14.0 / (max_z - min_z), 1.0)
    out = []
    for (ox, oy, oz), (sx, sy, sz) in cubes:
        out.append((
            (8.0 + (ox - cx) * scale, (oy - min_y) * scale, 8.0 + (oz - cz) * scale),
            (sx * scale, sy * scale, sz * scale),
        ))
    print(f"масштаб {scale:.3f}, габарит {max_x - min_x:.1f}x{max_y - min_y:.1f}x{max_z - min_z:.1f}")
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
        "textures": {
            "all": texture,
            "particle": texture,
        },
        "elements": elements,
    }


def write_png(path, size, rgba):
    """Однотонная PNG (прозрачность из альфа-канала), без внешних библиотек."""
    w = h = size
    row = b"\x00" + bytes(rgba) * w
    raw = row * h

    def chunk(tag, data):
        c = tag + data
        return struct.pack(">I", len(data)) + c + struct.pack(">I", zlib.crc32(c) & 0xFFFFFFFF)

    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(raw, 9))
        + chunk(b"IEND", b"")
    )
    with open(path, "wb") as f:
        f.write(png)


def main():
    os.makedirs(OUT_MODELS, exist_ok=True)
    os.makedirs(OUT_TEXTURES, exist_ok=True)

    geo_dir = extract_from_jar()
    if geo_dir is None:
        print("Останавливаюсь: geo.json РЭБ не найдены ни в pwp-fpv, ни в жарнике")
        return
    only = set(sys.argv[1:])  # например: reb_construction — без аргументов обе модели

    variants = [
        # (имя geo, имя модели/текстуры, цвет ghost/invalid, кости, которых на макете нет)
        ("reb_max", "reb_construction", GREEN, RED, ()),
        ("reb_mini", "reb_mini_construction", GREEN, RED, ()),
        ("drone_relay", "drone_relay_construction", GREEN, RED, ("guys", "cable", "lamp_top")),
    ]
    for geo_name, out_name, ghost_color, invalid_color, skip in variants:
        if only and out_name not in only:
            continue
        geo_path = os.path.join(geo_dir, f"{geo_name}.geo.json")
        if not os.path.exists(geo_path):
            print(f"SKIP {geo_name}: {geo_path} not found")
            continue

        cubes, dropped = prepare_cubes(load_cubes(geo_path, skip))
        cubes = fit_into_block(cubes)
        if dropped:
            print(f"{geo_name}: пропущено повёрнутых тонких кубов: {dropped}")

        for suffix, texture, color in (("", f"pwpwarfare:block/{out_name}", ghost_color),
                                       ("_invalid", f"pwpwarfare:block/{out_name}_invalid", invalid_color)):
            model_path = os.path.join(OUT_MODELS, f"{out_name}{suffix}.json")
            with open(model_path, "w", encoding="utf-8") as f:
                json.dump(build_model(cubes, texture), f, ensure_ascii=False, indent=2)
            write_png(os.path.join(OUT_TEXTURES, f"{out_name}{suffix}.png"), 64, color)
        print(f"models {out_name}.json / {out_name}_invalid.json ({len(cubes)} cubes из geo.json, однотонные текстуры)")


if __name__ == "__main__":
    main()
