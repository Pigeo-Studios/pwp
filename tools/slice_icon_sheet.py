#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Нарезка листа значков от генератора картинок (ChatGPT и т.п.) в чистые маски для tools/generate_map_icons.py.

Сгенерированная картинка всегда «грязная»: JPEG-шум, полутона по краям, пылинки, чуть разный чёрный. Поэтому
цвет и ободок из неё не берём — только форму. Каждый пиксель относится к ближайшему из трёх цветов листа:

  белый   #FFFFFF — фон; замкнутые белые области внутри фигуры — тёмные детали (роль D: «дырки» значка);
  чёрный  #000000 — корпус (роль B: цвет стороны или приказа);
  красный #FF0000 — светлые детали поверх корпуса (роль W: белые башни, стволы, знаки).

Дальше: пылинки и одиночные пиксели убираются (связные области меньше --speck долей ячейки), фигура
вписывается по центру в поле 16x16 дизайн-сетки с полем --pad, маска сохраняется в tools/icon_src/<имя>.pgm
(256x256, значения 0 — пусто, 85 — корпус, 170 — тёмная деталь, 255 — белая деталь). Генератор кладёт на
маску цвет стороны и тёмный ободок сам — как у процедурных значков.

  py -3 tools/slice_icon_sheet.py <лист.png> --grid 4x4 --names move,attack,defend,build,...
  py -3 tools/slice_icon_sheet.py <лист.png> --grid 4x3 --names-file names.txt --preview preview.png
  py -3 tools/slice_icon_sheet.py <лист.png> --auto --index idx.png          (лист без сетки: номера значков)
  py -3 tools/slice_icon_sheet.py <лист.png> --auto --pick o_move=0,o_attack=1 --preview preview.png
  … --pick m_mg=24+6        (номер+N — утолщить фигуру на N px маски 256: тонкие стволы читаются в 12 px)

Имя «-» в списке — пропустить ячейку. --preview — контактный лист: исходная ячейка, маска, значок в цветах.
Нужен Pillow.
"""
import argparse
import os
import sys
from collections import deque

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
OUT_DIR = os.path.join(HERE, "icon_src")
MASK = 256                       # сторона маски
PALETTE = {0: (255, 255, 255), 1: (0, 0, 0), 3: (255, 0, 0)}   # 0 фон, 1 корпус, 3 белая деталь
LEVEL = {0: 0, 1: 85, 2: 170, 3: 255}


def classify(img):
    """Каждый пиксель — к ближайшему цвету листа (0 фон, 1 корпус, 3 белая деталь)."""
    w, h = img.size
    px = img.load()
    out = [[0] * w for _ in range(h)]
    for y in range(h):
        row = out[y]
        for x in range(w):
            r, g, b = px[x, y][:3]
            best, bd = 0, 1e9
            for k, (pr, pg, pb) in PALETTE.items():
                d = (r - pr) ** 2 + (g - pg) ** 2 + (b - pb) ** 2
                if d < bd:
                    best, bd = k, d
            row[x] = best
    return out


def components(grid, pred):
    """Связные области (4-связность) клеток, где pred(значение) истинно: список списков (x, y)."""
    h, w = len(grid), len(grid[0])
    seen = [[False] * w for _ in range(h)]
    res = []
    for y in range(h):
        for x in range(w):
            if seen[y][x] or not pred(grid[y][x]):
                continue
            q = deque([(x, y)])
            seen[y][x] = True
            comp = []
            while q:
                cx, cy = q.popleft()
                comp.append((cx, cy))
                for nx, ny in ((cx + 1, cy), (cx - 1, cy), (cx, cy + 1), (cx, cy - 1)):
                    if 0 <= nx < w and 0 <= ny < h and not seen[ny][nx] and pred(grid[ny][nx]):
                        seen[ny][nx] = True
                        q.append((nx, ny))
            res.append(comp)
    return res


def clean(grid, speck):
    """Убрать пылинки: мелкие области фигуры — в фон, мелкие дырки и мелкие красные пятна — в окружение."""
    h, w = len(grid), len(grid[0])
    min_px = max(4, int(w * h * speck))
    # мелкие куски фигуры (корпус + красное вместе) — фон
    for comp in components(grid, lambda v: v != 0):
        if len(comp) < min_px:
            for x, y in comp:
                grid[y][x] = 0
    # мелкие красные пятна (полутон на краю чёрного) — корпус
    for comp in components(grid, lambda v: v == 3):
        if len(comp) < min_px:
            for x, y in comp:
                grid[y][x] = 1
    # белые области: касается края — фон; замкнутая крупная — тёмная деталь; замкнутая мелкая — корпус
    for comp in components(grid, lambda v: v == 0):
        edge = any(x == 0 or y == 0 or x == w - 1 or y == h - 1 for x, y in comp)
        if edge:
            continue
        val = 2 if len(comp) >= min_px else 1
        for x, y in comp:
            grid[y][x] = val
    return grid


def bbox(grid):
    ys = [y for y, row in enumerate(grid) if any(row)]
    xs = [x for x in range(len(grid[0])) if any(grid[y][x] for y in range(len(grid)))]
    if not ys:
        return None
    return min(xs), min(ys), max(xs) + 1, max(ys) + 1


def fit(grid, pad):
    """Вписать фигуру в квадрат MASK x MASK с полем pad (доли стороны), по центру, без искажения пропорций."""
    bb = bbox(grid)
    if bb is None:
        return None
    x0, y0, x1, y1 = bb
    side = max(x1 - x0, y1 - y0)
    inner = MASK * (1 - 2 * pad)
    k = side / inner
    ox = (x0 + x1) / 2 - MASK / 2 * k
    oy = (y0 + y1) / 2 - MASK / 2 * k
    h, w = len(grid), len(grid[0])
    out = [[0] * MASK for _ in range(MASK)]
    for j in range(MASK):
        sy = int(oy + (j + 0.5) * k)
        if not 0 <= sy < h:
            continue
        src = grid[sy]
        row = out[j]
        for i in range(MASK):
            sx = int(ox + (i + 0.5) * k)
            if 0 <= sx < w:
                row[i] = src[sx]
    return out


def touches_border(grid):
    h, w = len(grid), len(grid[0])
    return any(grid[0][x] or grid[h - 1][x] for x in range(w)) or any(grid[y][0] or grid[y][w - 1] for y in range(h))


def write_pgm(path, mask):
    with open(path, "wb") as f:
        f.write(b"P5\n%d %d\n255\n" % (MASK, MASK))
        f.write(bytes(LEVEL[v] for row in mask for v in row))


def preview_tile(mask, body=(242, 182, 48)):
    cols = {0: None, 1: body, 2: (12, 14, 16), 3: (255, 255, 255)}
    im = Image.new("RGBA", (MASK, MASK), (104, 128, 76, 255))
    px = im.load()
    for j in range(MASK):
        for i in range(MASK):
            c = cols[mask[j][i]]
            if c:
                px[i, j] = c + (255,)
    return im


def find_icons(sheet, gap, min_frac=0.0004):
    """Значки на листе без сетки: пятна «чернил» (не белое), склеенные в пределах gap px (винт вертолёта, рамка
    дрона — несколько кусков одного значка). Результат — рамки (x0, y0, x1, y1) по строкам сверху вниз."""
    import numpy as np

    a = np.asarray(sheet.convert("RGB"), dtype=np.int32)
    ink = ((255 - a).sum(axis=2) > 180)  # заметно не белое: чёрное или красное
    k = 4  # разбор на уменьшенной сетке — склейка и поиск областей в разы быстрее
    h, w = ink.shape[0] // k, ink.shape[1] // k
    small = ink[: h * k, : w * k].reshape(h, k, w, k).any(axis=(1, 3))
    r = max(1, gap // k)
    grown = small.copy()
    for dy in range(-r, r + 1):  # квадратная дилатация на r клеток
        for dx in range(-r, r + 1):
            sh = np.zeros_like(small)
            ys, yd = (slice(dy, None), slice(0, h - dy)) if dy >= 0 else (slice(0, h + dy), slice(-dy, None))
            xs, xd = (slice(dx, None), slice(0, w - dx)) if dx >= 0 else (slice(0, w + dx), slice(-dx, None))
            sh[ys, xs] = small[yd, xd]
            grown |= sh
    grid = grown.tolist()
    boxes = []
    for comp in components(grid, lambda v: v):
        sub = [(x, y) for x, y in comp if small[y][x]]
        if len(sub) < min_frac * h * w:
            continue
        xs = [x for x, _ in sub]
        ys = [y for _, y in sub]
        boxes.append((min(xs) * k, min(ys) * k, (max(xs) + 1) * k, (max(ys) + 1) * k))
    # деталь внутри значка (точка в кольце прицела, ромб в ромбе) — часть того значка, не отдельный
    def inside(a, b):
        ix = max(0, min(a[2], b[2]) - max(a[0], b[0]))
        iy = max(0, min(a[3], b[3]) - max(a[1], b[1]))
        return ix * iy >= 0.8 * (a[2] - a[0]) * (a[3] - a[1])

    merged = True
    while merged:
        merged = False
        for i, a_ in enumerate(boxes):
            for j, b_ in enumerate(boxes):
                if i != j and inside(a_, b_):
                    boxes[j] = (min(a_[0], b_[0]), min(a_[1], b_[1]), max(a_[2], b_[2]), max(a_[3], b_[3]))
                    boxes.pop(i)
                    merged = True
                    break
            if merged:
                break
    # по строкам: значки с близким центром по высоте — одна строка, внутри слева направо
    boxes.sort(key=lambda b: (b[1] + b[3]) / 2)
    rows, cur = [], []
    for b in boxes:
        cy = (b[1] + b[3]) / 2
        if cur and cy - (cur[-1][1] + cur[-1][3]) / 2 > (cur[-1][3] - cur[-1][1]) * 0.5:
            rows.append(cur)
            cur = []
        cur.append(b)
    if cur:
        rows.append(cur)
    return [b for row in rows for b in sorted(row, key=lambda b: b[0])]


def square_crop(sheet, box, margin=0.12):
    """Квадратная вырезка вокруг рамки значка с белым полем: берётся только сама рамка (+2 px), соседние значки
    в квадрат не попадают, и фигура не касается края."""
    x0, y0, x1, y1 = box
    x0, y0 = max(0, x0 - 2), max(0, y0 - 2)
    x1, y1 = min(sheet.width, x1 + 2), min(sheet.height, y1 + 2)
    side = int(max(x1 - x0, y1 - y0) * (1 + 2 * margin)) + 2
    out = Image.new("RGB", (side, side), (255, 255, 255))
    out.paste(sheet.crop((x0, y0, x1, y1)), ((side - (x1 - x0)) // 2, (side - (y1 - y0)) // 2))
    return out


def index_preview(sheet, boxes, path):
    im = sheet.convert("RGB").copy()
    d = ImageDraw.Draw(im)
    for i, (x0, y0, x1, y1) in enumerate(boxes):
        d.rectangle((x0 - 2, y0 - 2, x1 + 2, y1 + 2), outline=(0, 160, 255), width=2)
        d.rectangle((x0 - 2, y0 - 16, x0 + 26, y0 - 2), fill=(0, 160, 255))
        d.text((x0 + 1, y0 - 15), str(i), fill="white")
    im.save(path)


def bold(mask, r):
    """Утолщить фигуру на r пикселей маски (тонкий ствол в 12 px пропадает): новый край — корпус."""
    if r <= 0:
        return mask
    n = len(mask)
    src = [row[:] for row in mask]
    out = [row[:] for row in mask]
    for j in range(n):
        for i in range(n):
            if src[j][i]:
                continue
            for dj in range(-r, r + 1):
                jj = j + dj
                if not 0 <= jj < n:
                    continue
                row = src[jj]
                if any(0 <= i + di < n and row[i + di] and di * di + dj * dj <= r * r for di in range(-r, r + 1)):
                    out[j][i] = 1
                    break
    return out


def slice_one(cell, name, a, out_dir, problems, thick=0):
    cell = cell.resize((a.work, round(a.work * cell.height / cell.width)), Image.LANCZOS)
    grid = clean(classify(cell), a.speck)
    if touches_border(grid):
        problems.append(f"{name}: фигура касается края ячейки — сетка листа съехала или значок крупный")
    mask = fit(grid, a.pad)
    if mask is not None:
        mask = bold(mask, thick)
    if mask is None:
        problems.append(f"{name}: пустая ячейка")
        return None
    write_pgm(os.path.join(out_dir, name + ".pgm"), mask)
    print(f"OK {name}")
    return cell, mask


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("sheet")
    ap.add_argument("--grid", default="4x4", help="столбцы x строки")
    ap.add_argument("--names", help="имена через запятую, по строкам слева направо; «-» — пропуск")
    ap.add_argument("--names-file")
    ap.add_argument("--auto", action="store_true",
                    help="лист без сетки: найти значки по пятнам; без --pick — только превью с номерами")
    ap.add_argument("--pick", help="с --auto: имя=номер через запятую (номера — из превью --index)")
    ap.add_argument("--index", help="с --auto: картинка листа с рамками и номерами найденных значков")
    ap.add_argument("--gap", type=int, default=14, help="с --auto: куски ближе стольких px — один значок")
    ap.add_argument("--pad", type=float, default=0.06, help="поле вокруг фигуры, доли стороны маски")
    ap.add_argument("--speck", type=float, default=0.0015, help="пылинка — область меньше этой доли ячейки")
    ap.add_argument("--work", type=int, default=320, help="сторона ячейки при разборе, px")
    ap.add_argument("--out", default=OUT_DIR)
    ap.add_argument("--preview")
    a = ap.parse_args()

    sheet = Image.open(a.sheet).convert("RGB")
    jobs = []  # (имя, вырезка)
    if a.auto:
        boxes = find_icons(sheet, a.gap)
        print(f"найдено значков: {len(boxes)}")
        if a.index:
            index_preview(sheet, boxes, a.index)
            print("номера:", a.index)
        for item in (a.pick or "").split(","):
            if not item.strip():
                continue
            name, num = item.split("=")
            thick = 0
            if "+" in num:  # имя=номер+утолщение: o_x=5+6 — утолщить на 6 px маски
                num, t = num.split("+")
                thick = int(t)
            n = int(num)
            if not 0 <= n < len(boxes):
                sys.exit(f"{name}: нет значка с номером {n}")
            jobs.append((name.strip(), square_crop(sheet, boxes[n]), thick))
    else:
        if a.names_file:
            with open(a.names_file, encoding="utf-8") as f:
                names = [s.strip() for s in f.read().replace("\n", ",").split(",") if s.strip()]
        else:
            names = [s.strip() for s in (a.names or "").split(",") if s.strip()]
        cols, rows = (int(v) for v in a.grid.lower().split("x"))
        if len(names) > cols * rows:
            sys.exit(f"имён {len(names)} больше ячеек {cols * rows}")
        cw, ch = sheet.width / cols, sheet.height / rows
        for n, name in enumerate(names):
            if name == "-":
                continue
            c, r = n % cols, n // cols
            jobs.append((name, sheet.crop((round(c * cw), round(r * ch), round((c + 1) * cw), round((r + 1) * ch))), 0))

    os.makedirs(a.out, exist_ok=True)
    tiles, problems = [], []
    for name, cell, thick in jobs:
        res = slice_one(cell, name, a, a.out, problems, thick)
        if res:
            tiles.append((name,) + res)

    if a.preview and tiles:
        t = 128
        im = Image.new("RGBA", (3 * t + 20, len(tiles) * (t + 18)), (24, 26, 30, 255))
        d = ImageDraw.Draw(im)
        for i, (name, cell, mask) in enumerate(tiles):
            y = i * (t + 18)
            d.text((4, y + 2), name, fill="white")
            im.paste(cell.resize((t, t)), (0, y + 16))
            m = Image.new("L", (MASK, MASK))
            m.putdata([LEVEL[v] for row in mask for v in row])
            im.paste(m.resize((t, t)).convert("RGBA"), (t + 10, y + 16))
            im.paste(preview_tile(mask).resize((t, t), Image.LANCZOS), (2 * t + 20, y + 16))
        im.save(a.preview)
        print("превью:", a.preview)
    for p in problems:
        print("ВНИМАНИЕ:", p)


if __name__ == "__main__":
    main()
