"""Генератор карт PWP: план -> мир (region/*.mca) + map_config.json + тактический PNG + превью.

    py -3 tools/mapgen/gen.py zarechye                 # всё: мир в C:/Users/<you>/pwp-local/mapgen-out/zarechye
    py -3 tools/mapgen/gen.py zarechye --plan-only     # только план, превью и map_config (минута)
    py -3 tools/mapgen/gen.py zarechye --out D:/maps   # своя папка для мира

Мир кладётся в <out>/<id>/region; на лобби — в maps/<id>/ рядом с map_config.json (см. README «Карта за 10 минут»).
"""

from __future__ import annotations

import argparse
import collections
import importlib
import json
import os
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)

from mapgen import mapcfg  # noqa: E402
from mapgen.layout import Builder  # noqa: E402
from mapgen.preview import top_view  # noqa: E402
from mapgen.world import Plan  # noqa: E402

DEFAULT_OUT = os.path.join(os.path.expanduser("~"), "pwp-local", "mapgen-out")


def make_plan(map_id: str, seed: int | None = None):
    spec = importlib.import_module(f"mapgen.maps.{map_id}")
    seed = spec.SEED if seed is None else seed
    plan = Plan(spec.EXT, spec.THEME, seed)
    b = Builder(plan, seed)
    spec.build(b)
    return spec, plan, b


def write_lang(spec):
    base = os.path.join(REPO, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "lang")
    key = f"gui.pwpwarfare.map.name.{spec.ID}"
    for loc, name in spec.NAMES.items():
        path = os.path.join(base, f"{loc}.json")
        with open(path, encoding="utf-8") as f:
            text = f.read()
        data = json.loads(text)
        if data.get(key) == name:
            continue
        # вставить рядом с другими именами карт, не переформатируя файл
        anchor = '    "gui.pwpwarfare.map.name.'
        i = text.find(anchor)
        line = f'    "{key}": {json.dumps(name, ensure_ascii=False)},\n'
        if key in data:
            import re
            text = re.sub(r'    "' + re.escape(key) + r'": "[^"]*",?\n', line, text)
        elif i >= 0:
            text = text[:i] + line + text[i:]
        else:
            raise RuntimeError(f"нет якоря имён карт в {path}")
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
        print(f"  lang {loc}: {key} = {name}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("map")
    ap.add_argument("--out", default=DEFAULT_OUT)
    ap.add_argument("--seed", type=int)
    ap.add_argument("--plan-only", action="store_true")
    ap.add_argument("--no-repo", action="store_true", help="не писать map_config/PNG/lang в репозиторий")
    a = ap.parse_args()
    t0 = time.time()
    spec, plan, b = make_plan(a.map, a.seed)
    print(f"план: {time.time() - t0:.1f} с, построек {len(plan.places)}, палитра {len(plan.pal.states)}")
    for line in b.log:
        print("  " + line)
    cnt = collections.Counter(p.name.split(" ")[0] for p in plan.places)
    print("  " + ", ".join(f"{k}: {v}" for k, v in cnt.most_common()))
    out = os.path.join(a.out, spec.ID)
    os.makedirs(out, exist_ok=True)
    # превью и PNG
    fp = mapcfg.footprint_map(plan)
    prev = os.path.join(out, "preview_plan.png")
    mapcfg.tactical_png(spec, plan, prev, footprints=fp)
    print(f"  превью: {prev}")
    cfg = mapcfg.build_config(spec, plan)
    if not a.no_repo:
        mdir = os.path.join(REPO, "maps", spec.ID)
        os.makedirs(mdir, exist_ok=True)
        with open(os.path.join(mdir, "map_config.json"), "w", encoding="utf-8", newline="\n") as f:
            json.dump(cfg, f, ensure_ascii=False, indent=2)
            f.write("\n")
        png = os.path.join(REPO, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui",
                           "maps", f"{spec.ID}.png")
        mapcfg.tactical_png(spec, plan, png, footprints=fp)
        write_lang(spec)
        print(f"  map_config: {mdir}")
    with open(os.path.join(out, "map_config.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(cfg, f, ensure_ascii=False, indent=2)
        f.write("\n")
    if a.plan_only:
        return
    t1 = time.time()
    n = plan.write(out)
    print(f"мир: {n} чанков за {time.time() - t1:.0f} с -> {out}")


if __name__ == "__main__":
    main()
