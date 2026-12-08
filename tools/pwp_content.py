"""PWP content: киты, техника и дивизии фракций — исходники в TOML (content/), сборка в maps/ (этап 16c ROADMAP).

Раскладка content/:
  content/content.toml                         — порядок фракций в собранных файлах
  content/factions/<ф>/faction.toml            — порядок китов и дивизий фракции
  content/factions/<ф>/kits/<кит>.toml         — один кит: role = "<шаблон>" + отличия (см. «шаблоны ролей»)
                                                 или полный (поля как у KitDefinition, items — [[items]])
  content/roles/<роль>.toml                    — шаблон роли: поля кита + [[items]] с "$переменными"
  content/factions/<ф>/gear.toml               — снаряжение фракции для шаблонов (гранаты, нож, броня, прицелы)
  content/guns.toml                            — каталог стволов TaCZ (id, имя, патрон, магазин, режим)
  content/factions/<ф>/vehicles.toml           — пул техники фракции ([[vehicle]])
  content/factions/<ф>/divisions/<id>.toml     — одна дивизия

Собранное (то, что импортирует core): maps/kits/<ф>.json, maps/kits/import.sql, maps/vehicles/import.sql,
maps/vehicles/divisions.sql. Сборка детерминирована: тот же TOML → те же байты.

Команды:
  py -3 tools/pwp_content.py export   — maps/ → content/ (разовый переезд или после старых генераторов)
  py -3 tools/pwp_content.py build    — content/ → maps/
  py -3 tools/pwp_content.py check    — собрать в память и сравнить с maps/ побайтно (код 1 при расхождении)
  py -3 tools/pwp_content.py compact  — полные киты → «кит в 5 строк» по шаблонам content/roles (где совпадает)
  py -3 tools/pwp_content.py push [--apply] [--prune] [--faction F]
                                      — content/ → core: без --apply только показывает разницу
  py -3 tools/pwp_content.py pull [--prune] [--faction F]
                                      — core → content/ (+ build): переписывает только изменённое

push/pull: адрес core — PWP_CORE_URL (по умолчанию http://127.0.0.1:8080), API-ключ — переменная окружения
PWP_CORE_KEY (в репо и в вывод ключ не попадает). Сравнение — по смыслу (MySQL JSON переставляет ключи):
одинаковое не отправляется и не переписывается. Удаление лишнего (в core при push, в content/ при pull) — только
с --prune. pull переписывает vehicles.toml фракции целиком, если в пуле что-то поменялось (комментарии в нём
пропадут).

Кит/дивизия без строки в faction.toml попадает в конец, по имени файла. Правило: правишь content/, потом build.
"""

import json
import os
import re
import sys
import time
import tomllib
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CONTENT = ROOT / "content"
MAPS = ROOT / "maps"
OUT_KITS_SQL = MAPS / "kits" / "import.sql"
OUT_VEH_SQL = MAPS / "vehicles" / "import.sql"
OUT_DIV_SQL = MAPS / "vehicles" / "divisions.sql"

KIT_FIELDS = ("kitName", "category", "description", "leaderOnly", "maxPerTeam", "maxPerSquad", "minSquadPlayers")
VEH_FIELDS = ("name", "display", "vehicle_id", "yaw", "respawn", "initial", "category", "inventory")
# Необязательные поля машины: skin — SkinId скина SBW/FCP (data/fcp/sbw/vehicle_skins/<машина>.json), "" — по умолчанию.
VEH_OPTIONAL = {"skin": ""}
DIV_FIELDS = ("name", "modes", "map_sizes", "vehicles")
# Необязательные параметры дивизии (фича 8 AAS), 0 — по умолчанию: лимит ФОБов, прибавка к сбросу, стартовые тикеты.
DIV_OPTIONAL = {"max_fobs": 0, "supply_bonus": 0, "start_tickets": 0}
# лимиты ролей дивизии: ключ TOML → поле API
DIV_LIMIT_KEYS = {"per_team": "perTeam", "per_squad": "perSquad", "min_squad": "minSquad"}
VEH_HEADER = [
    "SET NAMES utf8mb4;",
    "-- PWP: пулы техники фракций (Squad-стиль, одна машина на роль)",
    "-- В каждой машине: маркер + заряженная батарея + БК из паттерна (без мусора).",
    "-- Колонки category и skin добавляет core при старте (или core-service/sql/migration_add_vehicle_*.sql).",
    "",
    "INSERT INTO faction_vehicles (faction, vehicle_name, display_name, vehicle_id, yaw, respawn_time, initial_time, "
    "category, skin, inventory) VALUES",
]
VEH_FOOTER = (
    "\nON DUPLICATE KEY UPDATE\n"
    "display_name=VALUES(display_name), vehicle_id=VALUES(vehicle_id), yaw=VALUES(yaw),\n"
    "respawn_time=VALUES(respawn_time), initial_time=VALUES(initial_time),\n"
    "category=VALUES(category), skin=VALUES(skin), inventory=VALUES(inventory);"
)
DIV_HEADER = [
    "SET NAMES utf8mb4;",
    "-- PWP: стартовые дивизии фракций (content/, tools/pwp_content.py). Повторный импорт обновляет записи.",
    "USE pwp_core;",
    "-- Колонки параметров, лимитов и китов дивизии добавляет core при старте (или sql/migration_add_division_*.sql).",
    "INSERT INTO faction_divisions (faction, division_id, display_name, modes, map_sizes, vehicles, updated_at, "
    "max_fobs, supply_bonus, start_tickets, role_limits, kits) VALUES",
]
DIV_FOOTER = [
    "ON DUPLICATE KEY UPDATE display_name=VALUES(display_name), modes=VALUES(modes),",
    "map_sizes=VALUES(map_sizes), vehicles=VALUES(vehicles), updated_at=VALUES(updated_at),",
    "max_fobs=VALUES(max_fobs), supply_bonus=VALUES(supply_bonus), start_tickets=VALUES(start_tickets),",
    "role_limits=VALUES(role_limits), kits=VALUES(kits);",
]
KITS_SQL_HEADER = [
    "SET NAMES utf8mb4;",
    "INSERT INTO kit_definitions (faction, kit_name, category, description, leader_only, max_per_team, max_per_squad, "
    "min_squad_players, items, slot_skins) VALUES",
]
KITS_SQL_FOOTER = (
    "ON DUPLICATE KEY UPDATE category=VALUES(category), description=VALUES(description), "
    "leader_only=VALUES(leader_only), max_per_team=VALUES(max_per_team), "
    "max_per_squad=VALUES(max_per_squad), min_squad_players=VALUES(min_squad_players), "
    "items=VALUES(items), slot_skins=VALUES(slot_skins);"
)


class ContentError(Exception):
    pass


def rel(p: Path) -> str:
    return p.relative_to(ROOT).as_posix()


# ------------------------------------------------------------------ модель
# Модель контента — то, что лежит в content/, уже прочитанное:
#   {"meta": {kit_factions, vehicle_factions, division_factions},
#    "factions": {ф: {"kits": [(файл, кит)], "vehicles": [машина], "divisions": [(id, дивизия)]}}}
# кит — поля KIT_FIELDS + slotSkins (dict) + items (list); машина — VEH_FIELDS; дивизия — DIV_FIELDS.
def empty_faction() -> dict:
    return {"kits": [], "vehicles": [], "divisions": []}


def faction_names(model) -> list[str]:
    m = model["meta"]
    return list(dict.fromkeys([*m["kit_factions"], *m["vehicle_factions"], *m["division_factions"], *model["factions"]]))


# ------------------------------------------------------------------ TOML (запись)
_BARE = re.compile(r"^[A-Za-z0-9_-]+$")


def t_key(k: str) -> str:
    return k if _BARE.match(k) else t_str(k)


def t_str(s: str) -> str:
    # экранирование JSON-строки совместимо с базовой строкой TOML (\" \\ \n \t \uXXXX)
    return json.dumps(s, ensure_ascii=False)


def t_val(v) -> str:
    if isinstance(v, bool):
        return "true" if v else "false"
    if isinstance(v, int):
        return str(v)
    if isinstance(v, float):
        return repr(v) if v != int(v) else str(int(v))
    if isinstance(v, str):
        return t_str(v)
    if isinstance(v, list):
        return "[" + ", ".join(t_val(x) for x in v) + "]"
    if isinstance(v, dict):
        if not v:
            return "{}"
        return "{ " + ", ".join(f"{t_key(k)} = {t_val(x)}" for k, x in v.items()) + " }"
    raise ContentError(f"тип {type(v).__name__} не поддерживается в content: {v!r}")


def t_inline_list(name: str, items) -> list[str]:
    if not items:
        return [f"{name} = []"]
    return [f"{name} = ["] + [f"  {t_val(x)}," for x in items] + ["]"]


def write(path: Path, lines: list[str]):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")


def kit_lines(k: dict) -> list[str]:
    lines = [f"{key} = {t_val(k[key])}" for key in KIT_FIELDS]
    lines.append(f"slotSkins = {t_val(k['slotSkins'])}")
    for it in k["items"]:
        lines += ["", "[[items]]"] + [f"{t_key(key)} = {t_val(v)}" for key, v in it.items()]
    return lines


def vehicles_lines(vehicles: list[dict]) -> list[str]:
    lines = ["# Пул техники фракции: одна запись = одна машина роли (vehicle_name — роль в нижнем регистре)."]
    for v in vehicles:
        lines += ["", "[[vehicle]]"] + [f"{key} = {t_val(v[key])}" for key in VEH_FIELDS if key != "inventory"]
        lines += [f"{key} = {t_val(v[key])}" for key, d in VEH_OPTIONAL.items() if v.get(key, d) != d]
        lines += t_inline_list("inventory", v["inventory"])
    return lines


def division_lines(d: dict) -> list[str]:
    return [f"name = {t_str(d['name'])}",
            "# режимы и размеры карт через запятую; пусто — любые",
            f"modes = {t_str(d['modes'])}", f"map_sizes = {t_str(d['map_sizes'])}",
            *(f"{k} = {t_val(d.get(k, v))}" for k, v in DIV_OPTIONAL.items() if d.get(k, v) != v),
            *t_inline_list("vehicles", d["vehicles"]),
            *(t_inline_list("limits", [limit_to_toml(x) for x in d["limits"]]) if d.get("limits") else []),
            *(t_inline_list("kits", d["kits_src"]) if d.get("kits_src") else [])]


def limit_to_toml(x: dict) -> dict:
    return {"role": x["role"], **{k: x[a] for k, a in DIV_LIMIT_KEYS.items() if a in x}}


def limit_from_toml(x: dict, where: str) -> dict:
    extra = set(x) - {"role", *DIV_LIMIT_KEYS}
    if "role" not in x or extra:
        raise ContentError(f"{where}: limits — {{ role = …, per_team, per_squad, min_squad }}, лишнее: {sorted(extra)}")
    out = {"role": x["role"]}
    for k, a in DIV_LIMIT_KEYS.items():
        if k in x:
            if not isinstance(x[k], int) or x[k] < (0 if k == "min_squad" else -1):
                raise ContentError(f"{where}: limits.{k} — целое число")
            out[a] = x[k]
    return out


def division_kit(f: str, fdir: Path, o: dict, roles: dict, gear: dict, guns: dict, stacks: dict, where: str) -> dict:
    """Свой кит дивизии: кит фракции base + отличия (primary, slots, переменные) → полный кит в форме API."""
    base = o.get("base")
    path = fdir / "kits" / f"{base}.toml"
    if not base or not path.exists():
        raise ContentError(f"{where}: kits — base = имя файла кита фракции, а {base!r} нет")
    d = load(path)
    over = {k: v for k, v in o.items() if k != "base"}
    slots = {**(d.get("slots") or {}), **(over.get("slots") or {})}
    d = {**d, **over}
    if slots:
        d["slots"] = slots
    if "role" not in d or d["role"] not in roles:
        raise ContentError(f"{where}: кит {base} без шаблона role — свой кит дивизии из него не собрать")
    return kit_to_api(f, expand_kit(d, roles[d["role"]], gear, guns, where, stacks))


def write_meta(meta: dict):
    write(CONTENT / "content.toml", [
        "# Порядок фракций в собранных файлах maps/ (tools/pwp_content.py build). Новая фракция — добавить сюда.",
        *(f"{k} = {t_val(meta[k])}" for k in ("kit_factions", "vehicle_factions", "division_factions")),
    ])


def write_faction_order(f: str, fac: dict):
    write(CONTENT / "factions" / f / "faction.toml", [
        "# Порядок китов и дивизий в собранных файлах (имена файлов без .toml).",
        *t_inline_list("kits", [s for s, _ in fac["kits"]]),
        *t_inline_list("divisions", [s for s, _ in fac["divisions"]]),
    ])


def write_all(model):
    write_meta(model["meta"])
    for f, fac in model["factions"].items():
        fdir = CONTENT / "factions" / f
        for stem, k in fac["kits"]:
            write(fdir / "kits" / f"{stem}.toml", kit_file_lines(f, stem, k))
        if fac["vehicles"]:
            write(fdir / "vehicles.toml", vehicles_lines(fac["vehicles"]))
        for stem, d in fac["divisions"]:
            write(fdir / "divisions" / f"{stem}.toml", division_lines(d))
        write_faction_order(f, fac)


# ------------------------------------------------------------------ SQL
def sql_esc(s: str) -> str:
    return s.replace("\\", "\\\\").replace("'", "''")


def sql_str(s: str) -> str:
    return "'" + sql_esc(s) + "'"


def sql_rows(path: Path):
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    from pwp_doctor import sql_rows as rows  # один парсер на оба инструмента

    return rows(path)


# ------------------------------------------------------------------ export: maps/ → content/
def slug(name: str) -> str:
    s = re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")
    if not s:
        raise ContentError(f"имя «{name}» не даёт имени файла")
    return s


def kit_from_api(k: dict) -> dict:
    """Кит в форме KitDefinition (items/slotSkins — JSON-строки) → кит модели."""
    return {**{key: k[key] for key in KIT_FIELDS},
            "slotSkins": json.loads(k.get("slotSkins") or "{}"),
            "items": json.loads(k.get("items") or "[]")}


def parse_maps() -> dict:
    veh_rows = sql_rows(OUT_VEH_SQL)
    div_rows = sql_rows(OUT_DIV_SQL) if OUT_DIV_SQL.exists() else []
    meta = {
        "kit_factions": list(dict.fromkeys(r[0] for r in sql_rows(OUT_KITS_SQL))),
        "vehicle_factions": list(dict.fromkeys(r[0] for r in veh_rows)),
        "division_factions": list(dict.fromkeys(r[0] for r in div_rows)),
    }
    model = {"meta": meta, "factions": {}}
    for f in faction_names(model):
        fac = model["factions"].setdefault(f, empty_faction())
        kits_json = MAPS / "kits" / f"{f}.json"
        if kits_json.exists():
            for k in json.loads(kits_json.read_text(encoding="utf-8")):
                if k["faction"] != f:
                    raise ContentError(f"{kits_json.name}: кит {k['kitName']} фракции {k['faction']}")
                fac["kits"].append((slug(k["kitName"]), kit_from_api(k)))
        for r in veh_rows:
            if r[0] == f:
                if len(r) == 10:
                    _, name, display, veh_id, yaw, respawn, initial, category, skin, inv = r
                else:
                    (_, name, display, veh_id, yaw, respawn, initial, category, inv), skin = r, ""
                fac["vehicles"].append({"name": name, "display": display, "vehicle_id": veh_id, "yaw": int(yaw),
                                        "respawn": int(respawn), "initial": int(initial), "category": category,
                                        "inventory": json.loads(inv), "skin": skin})
        for r in div_rows:
            if r[0] == f:
                _, div_id, display, modes, sizes, vehicles_json, updated, *params = r
                extra = params[len(DIV_OPTIONAL):]
                params = params[:len(DIV_OPTIONAL)]
                if updated != "UNIX_TIMESTAMP() * 1000":
                    raise ContentError(f"дивизия {f}/{div_id}: updated_at «{updated}» — ожидалось UNIX_TIMESTAMP() * 1000")
                d = {"name": display, "modes": modes, "map_sizes": sizes, "vehicles": json.loads(vehicles_json)}
                d.update({k: int(v) for k, v in zip(DIV_OPTIONAL, params)})
                d["limits"], d["kits"] = (json.loads(extra[0]), json.loads(extra[1])) if extra else ([], [])
                fac["divisions"].append((div_id, d))
    return model


def export():
    model = parse_maps()
    write_all(model)
    print(f"OK export: {len(model['factions'])} фракций -> {rel(CONTENT)}")


# ------------------------------------------------------------------ чтение content/
def load(path: Path) -> dict:
    try:
        return tomllib.loads(path.read_text(encoding="utf-8"))
    except tomllib.TOMLDecodeError as e:
        raise ContentError(f"{rel(path)}: {e}") from e


def ordered(folder: Path, order: list[str], what: str) -> list[Path]:
    files = {p.stem: p for p in folder.glob("*.toml")} if folder.is_dir() else {}
    missing = [n for n in order if n not in files]
    if missing:
        raise ContentError(f"{rel(folder)}: в faction.toml есть {what} без файла: {missing}")
    if len(set(order)) != len(order):
        raise ContentError(f"{rel(folder)}: {what} повторяются в faction.toml")
    return [files[n] for n in order] + [files[n] for n in sorted(files) if n not in order]


def require(d: dict, keys, where: str):
    miss = [k for k in keys if k not in d]
    if miss:
        raise ContentError(f"{where}: нет полей {miss}")


# ------------------------------------------------------------------ шаблоны ролей («кит в 5 строк»)
# Кит с полем role разворачивается из content/roles/<role>.toml. Имена "$x" ищутся в ките, потом в
# content/factions/<ф>/gear.toml. Формы значений в items:
#   "$x"                                   — значение переменной x
#   { use = "x", Count = 1 }               — копия x с заменой полей
#   { gun = "ak74m", scope = "$reddot", muzzle, grip, stock, label = "Red Dot", title, mag, mode }
#                                          — ствол TaCZ из content/guns.toml (label → «АК-74М (Red Dot)»)
#   { ammo = "$primary", Count = 60 }      — патроны ствола (или ammo = "tacz:9mm")
#   { ammo = "$primary", mags = 8 }        — 8 запасных магазинов ствола (Count = mags × mag ствола)
# Патроны сверх стопки TaCZ (content/ammo.toml) раскладываются в следующие слоты: слот 10 с 8 магазинами .308
# по 20 = 160 → 10: 48, 11: 48, 12: 48, 13: 16. Занятый следующий слот — ошибка сборки.
# label из латиницы и «_» (reddot, optic, suppressed…) — ключ lang pwpwarfare.kit.alt.<label> («%s (коллиматор)»).
# В описании и имени кита {x} — подпись переменной (у ствола — его name). [slots] в ките: "14" = false убирает
# слот шаблона, "14" = { item = … } заменяет (resupply/saveNbt — из шаблона, если не заданы).
KIT_RESERVED = {"role", "slots", "slotSkins", *KIT_FIELDS}
# laser — слот лазера/фонаря TaCZ (PEQ-15, Nightstick…; луча света нет: TACZ Open Lights убран 07.12, docs/LAYERS_PLAN.md п. 6.1)
ATTACH = (("scope", "AttachmentSCOPE"), ("muzzle", "AttachmentMUZZLE"), ("grip", "AttachmentGRIP"),
          ("stock", "AttachmentSTOCK"), ("laser", "AttachmentLASER"))
GUN_KEYS = {"gun", "mag", "mode", "label", "title", *(k for k, _ in ATTACH)}
_LABEL_KEY = re.compile(r"[a-z][a-z0-9_]*")
ALT_LANG = "pwpwarfare.kit.alt."
_PLACE = re.compile(r"\{([A-Za-z_][A-Za-z0-9_]*)\}")


class Expander:
    def __init__(self, guns: dict, scopes: list[dict], where: str, stacks: dict | None = None):
        self.guns, self.scopes, self.where = guns, scopes, where
        self.stacks = stacks or {}

    def var(self, name: str, seen=()):
        if name in seen:
            raise ContentError(f"{self.where}: переменная ${name} ссылается сама на себя")
        for s in self.scopes:
            if name in s:
                return self.resolve(s[name], (*seen, name))
        raise ContentError(f"{self.where}: нет переменной ${name} (ни в ките, ни в gear.toml фракции)")

    def resolve(self, v, seen=()):
        """Подставить $x и use — без разворота стволов (спека ствола остаётся спекой)."""
        if isinstance(v, str) and v.startswith("$"):
            return self.var(v[1:], seen)
        if isinstance(v, dict):
            if "use" in v:
                base = self.var(v["use"], seen)
                if not isinstance(base, dict):
                    raise ContentError(f"{self.where}: use = \"{v['use']}\" — не таблица")
                return {**base, **{k: self.resolve(x, seen) for k, x in v.items() if k != "use"}}
            return {k: self.resolve(x, seen) for k, x in v.items()}
        if isinstance(v, list):
            return [self.resolve(x, seen) for x in v]
        return v

    def gun(self, key: str) -> dict:
        if key not in self.guns:
            raise ContentError(f"{self.where}: ствола «{key}» нет в content/guns.toml")
        return self.guns[key]

    def item(self, v):
        """Значение → предмет (dict id/Count/tag), стволы и патроны развёрнуты."""
        v = self.resolve(v)
        if isinstance(v, dict) and "gun" in v:
            extra = set(v) - GUN_KEYS
            if extra:
                raise ContentError(f"{self.where}: у ствола лишние поля {sorted(extra)}")
            g = self.gun(v["gun"])
            tag = {"HasBulletInBarrel": 1, "GunId": g["id"], "GunFireMode": v.get("mode", g["mode"]),
                   "GunCurrentAmmoCount": v.get("mag", g["mag"])}
            label = v.get("label")
            if not v.get("title") and label and _LABEL_KEY.fullmatch(label):
                tag["display"] = {"Name": json.dumps({"translate": ALT_LANG + label, "with": [g["name"]]},
                                                     ensure_ascii=False, separators=(",", ":"))}
            else:
                title = v.get("title") or (f"{g['name']} ({label})" if label else None)
                if title:
                    tag["display"] = {"Name": '{"text":"%s"}' % title}
            for k, nbt in ATTACH:
                if v.get(k):
                    tag[nbt] = {"id": "tacz:attachment", "Count": 1, "tag": {"AttachmentId": v[k]}}
            return {"id": "tacz:modern_kinetic_gun", "Count": 1, "tag": tag}
        if isinstance(v, dict) and "ammo" in v:
            a = v["ammo"]
            ammo_id = self.gun(a["gun"])["ammo"] if isinstance(a, dict) else a
            count = v.get("Count", 1)
            if "mags" in v:
                if not isinstance(a, dict):
                    raise ContentError(f"{self.where}: mags — только у патронов ствола (ammo = \"$primary\")")
                if "Count" in v:
                    raise ContentError(f"{self.where}: у патронов и mags, и Count — оставь одно")
                count = int(v["mags"]) * int(a.get("mag", self.gun(a["gun"])["mag"]))
            return {"id": "tacz:ammo", "Count": count, "tag": {"AmmoId": ammo_id}}
        return v

    def text(self, s):
        if not isinstance(s, str):
            return s

        def sub(m):
            x = self.var(m.group(1))
            return self.gun(x["gun"])["name"] if isinstance(x, dict) and "gun" in x else str(x)

        return _PLACE.sub(sub, s)


def load_stacks() -> dict:
    """Размер стопки патронов TaCZ по AmmoId (content/ammo.toml; сверяет с ганпаками pwp_doctor)."""
    p = CONTENT / "ammo.toml"
    return dict(load(p).get("stack", {})) if p.exists() else {}


def split_stacks(items: dict, stacks: dict, where: str) -> dict:
    """Патроны TaCZ сверх стопки — в следующие слоты подряд (слоты 0–35, броню и альты не трогает)."""
    out = dict(items)
    for s in sorted(items):
        it = out.get(s)
        if not it or not isinstance(it["item"], dict) or it["item"].get("id") != "tacz:ammo":
            continue
        ammo = it["item"]["tag"]["AmmoId"]
        size, count = stacks.get(ammo), it["item"]["Count"]
        if not size or count <= size:
            continue
        nxt = s
        while count > 0:
            if nxt != s:
                if nxt > 35 or nxt in out:
                    raise ContentError(f"{where}: патронам {ammo} ({it['item']['Count']}) не хватает слотов "
                                       f"после {s} — слот {nxt} занят")
            out[nxt] = {**it, "slot": nxt, "item": {**it["item"], "Count": min(size, count),
                                                     "tag": dict(it["item"]["tag"])}}
            count -= size
            nxt += 1
    return out


def load_guns() -> dict:
    p = CONTENT / "guns.toml"
    guns = load(p) if p.exists() else {}
    for k, g in guns.items():
        require(g, ("id", "name", "ammo", "mag", "mode"), f"{rel(p)} [{k}]")
    return guns


def load_roles() -> dict:
    roles = {}
    for p in sorted((CONTENT / "roles").glob("*.toml")):
        d = load(p)
        require(d, (*KIT_FIELDS, "slotSkins", "items"), rel(p))
        roles[p.stem] = d
    return roles


def expand_kit(d: dict, role: dict, gear: dict, guns: dict, where: str, stacks: dict | None = None) -> dict:
    """Компактный кит (role + переменные + [slots]) → полный кит модели."""
    kvars = {k: v for k, v in d.items() if k not in KIT_RESERVED}
    ex = Expander(guns, [kvars, gear], where, stacks)
    items = {it["slot"]: dict(it) for it in role["items"]}
    for s, o in (d.get("slots") or {}).items():
        if not str(s).isdigit():
            raise ContentError(f"{where}: [slots] ключ «{s}» — не номер слота")
        s = int(s)
        if o is False:
            items.pop(s, None)
        elif isinstance(o, dict) and "item" in o:
            base = items.get(s, {})
            items[s] = {"slot": s, "resupply": o.get("resupply", base.get("resupply", False)),
                        "saveNbt": o.get("saveNbt", base.get("saveNbt", False)), "item": o["item"]}
        else:
            raise ContentError(f"{where}: [slots] {s} — false или {{ item = … }}")
    out = {k: ex.text(d.get(k, role[k])) for k in KIT_FIELDS}
    out["slotSkins"] = d.get("slotSkins", role["slotSkins"])
    built = {s: {"slot": s, "resupply": it["resupply"], "saveNbt": it["saveNbt"], "item": ex.item(it["item"])}
             for s, it in items.items()}
    out["items"] = [it for _, it in sorted(split_stacks(built, ex.stacks, where).items())]
    return out


def gun_spec(item: dict, guns: dict, by_id: dict):
    """Предмет-ствол → спека { gun = … }, если она разворачивается ровно в него; иначе None."""
    tag = item.get("tag") or {}
    if item.get("id") != "tacz:modern_kinetic_gun" or tag.get("GunId") not in by_id:
        return None
    key = by_id[tag["GunId"]]
    g = guns[key]
    spec = {"gun": key}
    if tag.get("GunFireMode") != g["mode"]:
        spec["mode"] = tag.get("GunFireMode")
    if tag.get("GunCurrentAmmoCount") != g["mag"]:
        spec["mag"] = tag.get("GunCurrentAmmoCount")
    name = (tag.get("display") or {}).get("Name")
    if name:
        m = re.fullmatch(r'\{"text":"(.*)"\}', name)
        if not m:
            return None
        t = m.group(1)
        lm = re.fullmatch(re.escape(g["name"]) + r" \((.+)\)", t)
        spec.update({"label": lm.group(1)} if lm else {"title": t})
    for k, nbt in ATTACH:
        if nbt in tag:
            spec[k] = ((tag[nbt] or {}).get("tag") or {}).get("AttachmentId")
    ex = Expander(guns, [], "")
    try:
        return spec if json.dumps(ex.item(spec), ensure_ascii=False) == json.dumps(item, ensure_ascii=False) else None
    except ContentError:
        return None


def compact_kit(kit: dict, role_name: str, role: dict, gear: dict, guns: dict, where: str):
    """Полный кит → компактный (dict для kit_compact_lines), если развёртка совпадает байт в байт; иначе None."""
    by_id = {g["id"]: k for k, g in guns.items()}
    tmpl_vars = []

    def walk(v):
        if isinstance(v, str) and v.startswith("$"):
            tmpl_vars.append(v[1:])
        elif isinstance(v, dict):
            if "use" in v:
                tmpl_vars.append(v["use"])
            for x in v.values():
                walk(x)
        elif isinstance(v, list):
            for x in v:
                walk(x)

    for it in role["items"]:
        walk(it["item"])
    have = {it["slot"]: it for it in kit["items"]}
    kvars = {}
    for name in dict.fromkeys(tmpl_vars):
        if name in gear:
            continue
        src = next((it for it in role["items"] if it["item"] == f"${name}" and it["slot"] in have), None)
        if src is None:
            continue  # не выводится из кита: слоты с ней уйдут в [slots], проверка ниже это подтвердит
        got = have[src["slot"]]["item"]
        kvars[name] = gun_spec(got, guns, by_id) or got
    ex = Expander(guns, [kvars, gear], where)
    out = {"role": role_name}
    for k in KIT_FIELDS:
        try:
            same_text = ex.text(role[k]) == kit[k]
        except ContentError:
            same_text = False
        if not same_text:
            out[k] = kit[k]
    if kit["slotSkins"] != role["slotSkins"]:
        out["slotSkins"] = kit["slotSkins"]
    out.update(kvars)
    slots = {}
    tmpl = {it["slot"]: it for it in role["items"]}
    for s, it in tmpl.items():
        if s not in have:
            slots[str(s)] = False
            continue
        mine = have[s]
        try:
            same_item = json.dumps(ex.item(it["item"]), ensure_ascii=False) == json.dumps(mine["item"], ensure_ascii=False)
        except ContentError:
            same_item = False
        if not (same_item and mine["resupply"] == it["resupply"] and mine["saveNbt"] == it["saveNbt"]):
            slots[str(s)] = slot_override(mine, it, ex, gear, guns, by_id)
    for s, mine in have.items():
        if s not in tmpl:
            slots[str(s)] = slot_override(mine, None, ex, gear, guns, by_id)
    if slots:
        out["slots"] = dict(sorted(slots.items(), key=lambda kv: int(kv[0])))
    try:
        back = expand_kit(out, role, gear, guns, where, load_stacks())
    except ContentError:
        return None
    if json.dumps(back, ensure_ascii=False) != json.dumps(kit, ensure_ascii=False):
        return None
    return out


def slot_override(mine: dict, tmpl, ex: Expander, gear: dict, guns, by_id) -> dict:
    o = {}
    if tmpl is None or mine["resupply"] != tmpl["resupply"]:
        o["resupply"] = mine["resupply"]
    if tmpl is None or mine["saveNbt"] != tmpl["saveNbt"]:
        o["saveNbt"] = mine["saveNbt"]
    o["item"] = short_item(mine["item"], ex, gear, guns, by_id)
    return o


def short_item(item: dict, ex: Expander, gear: dict, guns, by_id):
    """Самая короткая запись предмета: "$x" из gear, патроны ствола, спека ствола — или как есть."""
    want = json.dumps(item, ensure_ascii=False)
    cands = [f"${k}" for k in gear]
    if item.get("id") == "tacz:ammo":
        cands += [{"ammo": f"${k}", "Count": item.get("Count")} for k in ("primary", *gear)]
    for c in cands:
        try:
            if json.dumps(ex.item(c), ensure_ascii=False) == want:
                return c
        except (ContentError, KeyError, TypeError):
            continue
    if item.get("id") == "tacz:modern_kinetic_gun":
        tag = item.get("tag") or {}
        base = ex.resolve("$primary") if any(s is not None and "primary" in s for s in ex.scopes) else None
        if isinstance(base, dict) and base.get("gun") and tag.get("GunId") == guns[base["gun"]]["id"]:
            spec = gun_spec(item, guns, by_id)
            if spec:
                alt = {"use": "primary", **{k: v for k, v in spec.items() if base.get(k) != v}}
                alt.update({k: "" for k in base if k not in spec})
                try:
                    if json.dumps(ex.item(alt), ensure_ascii=False) == want:
                        return alt
                except ContentError:
                    pass
    return gun_spec(item, guns, by_id) or item


def kit_compact_lines(c: dict) -> list[str]:
    lines = [f"role = {t_str(c['role'])}"]
    lines += [f"{t_key(k)} = {t_val(v)}" for k, v in c.items() if k not in ("role", "slots")]
    if c.get("slots"):
        lines += ["", "[slots]"] + [f"{k} = {t_val(v)}" for k, v in c["slots"].items()]
    return lines


def load_content() -> dict:
    meta = load(CONTENT / "content.toml")
    meta = {k: list(meta.get(k, [])) for k in ("kit_factions", "vehicle_factions", "division_factions")}
    model = {"meta": meta, "factions": {}, "compact": set()}
    guns, roles, stacks = load_guns(), load_roles(), load_stacks()
    for f in faction_names(model):
        fdir = CONTENT / "factions" / f
        order = load(fdir / "faction.toml") if (fdir / "faction.toml").exists() else {}
        gear = load(fdir / "gear.toml") if (fdir / "gear.toml").exists() else {}
        fac = model["factions"].setdefault(f, empty_faction())
        for p in ordered(fdir / "kits", order.get("kits", []), "киты"):
            d = load(p)
            if "role" in d:
                if "items" in d:
                    raise ContentError(f"{rel(p)}: role и [[items]] вместе — либо шаблон, либо полный кит")
                if d["role"] not in roles:
                    raise ContentError(f"{rel(p)}: шаблона content/roles/{d['role']}.toml нет")
                fac["kits"].append((p.stem, expand_kit(d, roles[d["role"]], gear, guns, rel(p), stacks)))
                model["compact"].add((f, p.stem))
                continue
            require(d, (*KIT_FIELDS, "slotSkins"), rel(p))
            fac["kits"].append((p.stem, {**{k: d[k] for k in KIT_FIELDS}, "slotSkins": d["slotSkins"],
                                         "items": d.get("items", [])}))
        names = [k["kitName"] for _, k in fac["kits"]]
        if len(set(names)) != len(names):
            raise ContentError(f"{f}: имена китов повторяются")
        vp = fdir / "vehicles.toml"
        if vp.exists():
            for i, v in enumerate(load(vp).get("vehicle", [])):
                require(v, VEH_FIELDS, f"{rel(vp)} [[vehicle]] #{i + 1}")
                fac["vehicles"].append({**{k: v[k] for k in VEH_FIELDS},
                                        **{k: v.get(k, d) for k, d in VEH_OPTIONAL.items()}})
            vnames = [v["name"] for v in fac["vehicles"]]
            if len(set(vnames)) != len(vnames):
                raise ContentError(f"{rel(vp)}: name машин повторяются")
        elif f in meta["vehicle_factions"]:
            raise ContentError(f"фракция {f} в vehicle_factions, а {rel(vp)} нет")
        for p in ordered(fdir / "divisions", order.get("divisions", []), "дивизии"):
            d = load(p)
            require(d, DIV_FIELDS, rel(p))
            for k in DIV_OPTIONAL:
                if not isinstance(d.get(k, 0), int) or d.get(k, 0) < 0:
                    raise ContentError(f"{rel(p)}: {k} — целое число от 0")
            limits = [limit_from_toml(x, rel(p)) for x in d.get("limits", [])]
            unknown = sorted({x["role"] for x in limits} - set(names))
            if unknown:
                raise ContentError(f"{rel(p)}: limits для ролей, которых у фракции нет: {unknown}")
            kits_src = d.get("kits", [])
            div_kits = [division_kit(f, fdir, o, roles, gear, guns, stacks, rel(p)) for o in kits_src]
            fac["divisions"].append((p.stem, {**{k: d[k] for k in DIV_FIELDS},
                                              **{k: d.get(k, v) for k, v in DIV_OPTIONAL.items()},
                                              "limits": limits, "kits": div_kits,
                                              **({"kits_src": kits_src} if kits_src else {})}))
    return model


# ------------------------------------------------------------------ build: модель → байты maps/
def kit_to_api(f: str, k: dict) -> dict:
    return {"faction": f, **{key: k[key] for key in KIT_FIELDS},
            "items": json.dumps(k["items"], ensure_ascii=False), "slotSkins": json.dumps(k["slotSkins"])}


def render(model) -> dict[Path, bytes]:
    meta, facs = model["meta"], model["factions"]
    out: dict[Path, bytes] = {}

    kit_values = []
    for f in meta["kit_factions"]:
        kits = [kit_to_api(f, k) for _, k in facs[f]["kits"]]
        out[MAPS / "kits" / f"{f}.json"] = json.dumps(kits, ensure_ascii=False, indent=2).encode("utf-8")
        for k in kits:
            kit_values.append(
                f"({sql_str(k['faction'])}, {sql_str(k['kitName'])}, {sql_str(k['category'])}, "
                f"{sql_str(k['description'])}, {1 if k['leaderOnly'] else 0}, {k['maxPerTeam']}, {k['maxPerSquad']}, "
                f"{k['minSquadPlayers']}, {sql_str(k['items'])}, {sql_str(k['slotSkins'])})"
            )
    out[OUT_KITS_SQL] = "\n".join([*KITS_SQL_HEADER, ",\n".join(kit_values), KITS_SQL_FOOTER]).encode("utf-8")

    veh_values = []
    for f in meta["vehicle_factions"]:
        for v in facs[f]["vehicles"]:
            inv = json.dumps(v["inventory"], ensure_ascii=False)
            veh_values.append(
                f"({sql_str(f)}, {sql_str(v['name'])}, {sql_str(v['display'])}, {sql_str(v['vehicle_id'])}, "
                f"{t_val(v['yaw'])}, {v['respawn']}, {v['initial']}, {sql_str(v['category'])}, "
                f"{sql_str(v.get('skin', ''))}, {sql_str(inv)})"
            )
    out[OUT_VEH_SQL] = ("\n".join([*VEH_HEADER, ",\n".join(veh_values) + VEH_FOOTER]) + "\n").encode("utf-8")

    div_values = []
    for f in meta["division_factions"]:
        for div_id, d in facs[f]["divisions"]:
            div_values.append("(" + ", ".join([
                sql_str(f), sql_str(div_id), sql_str(d["name"]), sql_str(d["modes"]), sql_str(d["map_sizes"]),
                sql_str(json.dumps(d["vehicles"], ensure_ascii=False)), "UNIX_TIMESTAMP() * 1000",
                *(str(d.get(k, v)) for k, v in DIV_OPTIONAL.items()),
                sql_str(json.dumps(d.get("limits", []), ensure_ascii=False)),
                sql_str(json.dumps(d.get("kits", []), ensure_ascii=False)),
            ]) + ")")
    if div_values:
        out[OUT_DIV_SQL] = ("\n".join([*DIV_HEADER, ",\n".join(div_values), *DIV_FOOTER]) + "\n").encode("utf-8")
    return out


def build() -> dict[Path, bytes]:
    return render(load_content())


def write_maps(files: dict[Path, bytes]):
    for path, data in files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)


def check() -> list[str]:
    """Пусто — maps/ совпадает со сборкой content/ байт в байт."""
    problems = []
    files = build()
    for path, data in files.items():
        if not path.exists():
            problems.append(f"{rel(path)}: нет файла (py -3 tools/pwp_content.py build)")
        elif path.read_bytes().replace(b"\r\n", b"\n") != data:  # CRLF — git autocrlf на Windows, в репо LF
            problems.append(f"{rel(path)}: отличается от сборки content/ (правка мимо content/? build или export)")
    for path in sorted((MAPS / "kits").glob("*.json")):
        if path not in files:
            problems.append(f"{rel(path)}: фракции нет в content/content.toml kit_factions")
    return problems


# ------------------------------------------------------------------ core: push / pull
class Core:
    def __init__(self):
        self.url = (os.environ.get("PWP_CORE_URL") or "http://127.0.0.1:8080").rstrip("/")
        self.key = os.environ.get("PWP_CORE_KEY") or ""
        if not self.key:
            raise ContentError("нет API-ключа: задайте переменную окружения PWP_CORE_KEY")

    def call(self, method: str, path: str, body=None):
        data = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
        for attempt in range(12):
            req = urllib.request.Request(self.url + path, data=data, method=method, headers={
                "Authorization": "Bearer " + self.key, "Content-Type": "application/json; charset=utf-8"})
            try:
                with urllib.request.urlopen(req, timeout=30) as r:
                    resp = json.loads(r.read().decode("utf-8"))
            except urllib.error.HTTPError as e:
                if e.code == 429 and attempt < 11:  # лимит запросов ключа в минуту — ждём окно
                    time.sleep(5)
                    continue
                raise ContentError(f"{method} {path}: HTTP {e.code} {e.read().decode('utf-8', 'replace')[:200]}") from e
            except urllib.error.URLError as e:
                raise ContentError(f"core недоступен ({self.url}): {e.reason}") from e
            if not resp.get("success"):
                raise ContentError(f"{method} {path}: {resp.get('error')}")
            return resp.get("data")
        raise ContentError(f"{method} {path}: лимит запросов")


def q(s: str) -> str:
    return urllib.parse.quote(s, safe="")


def fetch_remote(core: Core, factions: list[str]) -> dict:
    """Содержимое core в форме модели (порядок — как отдаёт core, по имени)."""
    factions = list(dict.fromkeys([*factions, *(core.call("GET", "/api/v1/kits/factions") or [])]))
    model = {"meta": {"kit_factions": [], "vehicle_factions": [], "division_factions": []}, "factions": {}}
    for f in factions:
        fac = model["factions"].setdefault(f, empty_faction())
        for k in core.call("GET", f"/api/v1/kits/faction/{q(f)}") or []:
            fac["kits"].append((slug(k["kitName"]), kit_from_api(k)))
        for v in core.call("GET", f"/api/v1/factions/{q(f)}/vehicles") or []:
            inv = v.get("inventory")
            yaw = v.get("yaw") or 0
            fac["vehicles"].append({
                "name": v["vehicleName"], "display": v.get("displayName") or "", "vehicle_id": v.get("vehicleId") or "",
                "yaw": int(yaw) if float(yaw) == int(yaw) else float(yaw), "respawn": v.get("respawnTime", 0),
                "initial": v.get("initialTime", 0), "category": v.get("category") or "",
                "inventory": json.loads(inv) if isinstance(inv, str) else (inv or []), "skin": v.get("skin") or ""})
        for d in core.call("GET", f"/api/v1/factions/{q(f)}/divisions") or []:
            fac["divisions"].append((d["divisionId"], {"name": d.get("displayName") or "", "modes": d.get("modes") or "",
                                                       "map_sizes": d.get("mapSizes") or "",
                                                       "vehicles": d.get("vehicles") or [],
                                                       "max_fobs": int(d.get("maxFobs") or 0),
                                                       "supply_bonus": int(d.get("supplyBonus") or 0),
                                                       "start_tickets": int(d.get("startTickets") or 0),
                                                       "limits": d.get("roleLimits") or [],
                                                       "kits": d.get("kits") or []}))
        for kind, key in (("kit_factions", "kits"), ("vehicle_factions", "vehicles"), ("division_factions", "divisions")):
            if fac[key]:
                model["meta"][kind].append(f)
    return model


def entries(fac: dict) -> dict[tuple[str, str], object]:
    """(вид, имя) → запись; имя — kitName / name машины / id дивизии."""
    out = {("kit", k["kitName"]): k for _, k in fac["kits"]}
    out.update({("vehicle", v["name"]): v for v in fac["vehicles"]})
    # kits_src — только местная короткая запись, core её не знает: в сравнении не участвует
    out.update({("division", s): {k: v for k, v in d.items() if k != "kits_src"} for s, d in fac["divisions"]})
    return out


def same(a, b) -> bool:
    # dict == dict не зависит от порядка ключей; yaw 0 == 0.0
    return a == b


def diff(src: dict, dst: dict, only: str | None):
    """[(знак, фракция, вид, имя)] — что поменять в dst, чтобы он совпал с src. + новое, ~ изменённое, - лишнее."""
    out = []
    for f in sorted(set(src["factions"]) | set(dst["factions"])):
        if only and f != only:
            continue
        a = entries(src["factions"].get(f, empty_faction()))
        b = entries(dst["factions"].get(f, empty_faction()))
        for key in a:
            if key not in b:
                out.append(("+", f, *key))
            elif not same(a[key], b[key]):
                out.append(("~", f, *key))
        out += [("-", f, *key) for key in b if key not in a]
    return out


def print_diff(changes, prune: bool, where: str):
    for sign, f, kind, name in changes:
        tail = "" if sign != "-" or prune else f"  (в {where} останется: удаление только с --prune)"
        print(f"{sign} {kind} {f}/{name}{tail}")
    if not changes:
        print(f"Нет разницы: {where} совпадает с content/")


def push(apply: bool, prune: bool, only: str | None) -> int:
    local = load_content()
    if only and only not in local["factions"]:
        raise ContentError(f"фракции {only} нет в content/")
    core = Core()
    remote = fetch_remote(core, list(local["factions"]))
    changes = diff(local, remote, only)
    print_diff(changes, prune, "core")
    if not apply:
        if changes:
            print("Это план. Отправить: push --apply" + (" --prune" if any(c[0] == "-" for c in changes) else ""))
        return 0
    sent = 0
    for f in sorted({c[1] for c in changes}):
        fac = local["factions"].get(f, empty_faction())
        mine = [c for c in changes if c[1] == f]
        kits = {k["kitName"]: k for _, k in fac["kits"]}
        vehs = {v["name"]: v for v in fac["vehicles"]}
        divs = dict(fac["divisions"])
        bulk = [kit_to_api(f, kits[n]) for s, _, kind, n in mine if kind == "kit" and s != "-"]
        if bulk:
            core.call("POST", f"/api/v1/kits/faction/{q(f)}/bulk", bulk)
            sent += len(bulk)
        for s, _, kind, n in mine:
            if s == "-":
                if prune:
                    path = {"kit": f"/api/v1/kits/faction/{q(f)}/{q(n)}",
                            "vehicle": f"/api/v1/factions/{q(f)}/vehicles/{q(n)}",
                            "division": f"/api/v1/factions/{q(f)}/divisions/{q(n)}"}[kind]
                    core.call("DELETE", path)
                    sent += 1
            elif kind == "vehicle":
                v = vehs[n]
                core.call("PUT", f"/api/v1/factions/{q(f)}/vehicles/{q(n)}", {
                    "displayName": v["display"], "vehicleId": v["vehicle_id"], "yaw": v["yaw"],
                    "respawnTime": v["respawn"], "initialTime": v["initial"], "category": v["category"],
                    "skin": v.get("skin", ""), "inventory": json.dumps(v["inventory"], ensure_ascii=False)})
                sent += 1
            elif kind == "division":
                d = divs[n]
                core.call("PUT", f"/api/v1/factions/{q(f)}/divisions/{q(n)}", {
                    "displayName": d["name"], "modes": d["modes"], "mapSizes": d["map_sizes"], "vehicles": d["vehicles"],
                    "maxFobs": d.get("max_fobs", 0), "supplyBonus": d.get("supply_bonus", 0),
                    "startTickets": d.get("start_tickets", 0),
                    "roleLimits": d.get("limits", []), "kits": d.get("kits", [])})
                sent += 1
    print(f"OK push: записей отправлено {sent}")
    return 0


def kit_file_lines(f: str, stem: str, k: dict) -> list[str]:
    """Строки файла кита: компактно по шаблону роли (content/roles/<stem>.toml), если развёртка совпадает, иначе полностью."""
    roles = load_roles()
    if stem in roles:
        gear_p = CONTENT / "factions" / f / "gear.toml"
        gear = load(gear_p) if gear_p.exists() else {}
        c = compact_kit(k, stem, roles[stem], gear, load_guns(), f"{f}/{stem}")
        if c is not None:
            return kit_compact_lines(c)
    return kit_lines(k)


def compact_all() -> int:
    """Переписать полные киты в компактные там, где есть шаблон роли и развёртка совпадает байт в байт."""
    model = load_content()
    done = kept = 0
    for f, fac in model["factions"].items():
        for stem, k in fac["kits"]:
            if (f, stem) in model["compact"]:
                continue
            lines = kit_file_lines(f, stem, k)
            if lines[0].startswith("role = "):
                write(CONTENT / "factions" / f / "kits" / f"{stem}.toml", lines)
                done += 1
            else:
                kept += 1
                print(f"  полный: {f}/{stem}")
    problems = check()
    for p in problems:
        print("ERROR", p)
    print(f"OK compact: по шаблону {done}, осталось полными {kept}")
    return 1 if problems else 0


def pull(prune: bool, only: str | None) -> int:
    local = load_content()
    core = Core()
    remote = fetch_remote(core, list(local["factions"]))
    changes = diff(remote, local, only)
    print_diff(changes, prune, "content/")
    if not changes:
        return 0
    meta = local["meta"]
    for f in sorted({c[1] for c in changes}):
        fdir = CONTENT / "factions" / f
        fac = local["factions"].setdefault(f, empty_faction())
        rfac = remote["factions"].get(f, empty_faction())
        rkits = {k["kitName"]: (s, k) for s, k in rfac["kits"]}
        rvehs = {v["name"]: v for v in rfac["vehicles"]}
        rdivs = dict(rfac["divisions"])
        vehicles_changed = order_changed = False
        for sign, _, kind, n in (c for c in changes if c[1] == f):
            if kind == "kit":
                idx = next((i for i, (_, k) in enumerate(fac["kits"]) if k["kitName"] == n), None)
                if sign == "-":
                    if prune:
                        (fdir / "kits" / f"{fac['kits'][idx][0]}.toml").unlink()
                        del fac["kits"][idx]
                        order_changed = True
                    continue
                stem, k = rkits[n]
                if idx is None:
                    if any(s == stem for s, _ in fac["kits"]):
                        raise ContentError(f"{f}: кит «{n}» даёт файл {stem}.toml, а он уже занят другим китом")
                    fac["kits"].append((stem, k))
                    order_changed = True
                else:
                    stem = fac["kits"][idx][0]
                    fac["kits"][idx] = (stem, k)
                write(fdir / "kits" / f"{stem}.toml", kit_file_lines(f, stem, k))
            elif kind == "vehicle":
                idx = next((i for i, v in enumerate(fac["vehicles"]) if v["name"] == n), None)
                if sign == "-":
                    if prune:
                        del fac["vehicles"][idx]
                        vehicles_changed = True
                elif idx is None:
                    fac["vehicles"].append(rvehs[n])
                    vehicles_changed = True
                else:
                    fac["vehicles"][idx] = rvehs[n]
                    vehicles_changed = True
            else:
                idx = next((i for i, (s, _) in enumerate(fac["divisions"]) if s == n), None)
                if sign == "-":
                    if prune:
                        (fdir / "divisions" / f"{n}.toml").unlink()
                        del fac["divisions"][idx]
                        order_changed = True
                    continue
                if idx is None:
                    if rdivs[n].get("kits"):
                        print(f"!! {f}/{n}: свои киты дивизии есть только в core — в TOML они не записаны")
                    fac["divisions"].append((n, rdivs[n]))
                    order_changed = True
                else:
                    old = fac["divisions"][idx][1]
                    if old.get("kits") != rdivs[n].get("kits"):
                        print(f"!! {f}/{n}: киты дивизии в core отличаются — в TOML оставлены местные")
                    if old.get("kits_src"):
                        rdivs[n] = {**rdivs[n], "kits_src": old["kits_src"]}
                    fac["divisions"][idx] = (n, rdivs[n])
                write(fdir / "divisions" / f"{n}.toml", division_lines(rdivs[n]))
        if vehicles_changed:
            if fac["vehicles"]:
                write(fdir / "vehicles.toml", vehicles_lines(fac["vehicles"]))
            elif (fdir / "vehicles.toml").exists():
                (fdir / "vehicles.toml").unlink()
        if order_changed or not (fdir / "faction.toml").exists():
            write_faction_order(f, fac)
        for kind, key in (("kit_factions", "kits"), ("vehicle_factions", "vehicles"), ("division_factions", "divisions")):
            if fac[key] and f not in meta[kind]:
                meta[kind].append(f)
            elif not fac[key] and f in meta[kind]:
                meta[kind].remove(f)
    write_meta(meta)
    write_maps(build())
    print("OK pull: content/ обновлён, maps/ пересобран — проверьте git diff и закоммитьте")
    return 0


# ------------------------------------------------------------------ CLI
def main(argv) -> int:
    args = argv[1:]
    cmd = args[0] if args else ""
    flags = set(a for a in args[1:] if a.startswith("--"))
    only = None
    if "--faction" in args:
        i = args.index("--faction")
        if i + 1 >= len(args):
            print("ERROR --faction без имени")
            return 2
        only = args[i + 1].lower()
        flags.discard("--faction")
    unknown = flags - {"--apply", "--prune"}
    try:
        if unknown:
            raise ContentError(f"неизвестные флаги: {sorted(unknown)}")
        if cmd == "export":
            export()
            problems = check()
            for p in problems:
                print("ERROR", p)
            return 1 if problems else 0
        if cmd == "build":
            files = build()
            write_maps(files)
            print(f"OK build: {len(files)} файлов в maps/")
            return 0
        if cmd == "check":
            problems = check()
            for p in problems:
                print("ERROR", p)
            print("OK content/ == maps/" if not problems else f"Итог: расхождений {len(problems)}")
            return 1 if problems else 0
        if cmd == "compact":
            return compact_all()
        if cmd == "push":
            return push("--apply" in flags, "--prune" in flags, only)
        if cmd == "pull":
            return pull("--prune" in flags, only)
    except ContentError as e:
        print("ERROR", e)
        return 1
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main(sys.argv))
