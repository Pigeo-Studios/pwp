"""PWP content: киты, техника и дивизии фракций — исходники в TOML (content/), сборка в maps/ (этап 16c ROADMAP).

Раскладка content/:
  content/content.toml                         — порядок фракций в собранных файлах
  content/factions/<ф>/faction.toml            — порядок китов и дивизий фракции
  content/factions/<ф>/kits/<кит>.toml         — один кит (поля как у KitDefinition, items — [[items]])
  content/factions/<ф>/vehicles.toml           — пул техники фракции ([[vehicle]])
  content/factions/<ф>/divisions/<id>.toml     — одна дивизия

Собранное (то, что импортирует core): maps/kits/<ф>.json, maps/kits/import.sql, maps/vehicles/import.sql,
maps/vehicles/divisions.sql. Сборка детерминирована: тот же TOML → те же байты.

Команды:
  py -3 tools/pwp_content.py export   — maps/ → content/ (разовый переезд или после старых генераторов)
  py -3 tools/pwp_content.py build    — content/ → maps/
  py -3 tools/pwp_content.py check    — собрать в память и сравнить с maps/ побайтно (код 1 при расхождении)

Кит/дивизия без строки в faction.toml попадает в конец, по имени файла. Правило: правишь content/, потом build.
"""

import json
import re
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CONTENT = ROOT / "content"
MAPS = ROOT / "maps"
OUT_KITS_SQL = MAPS / "kits" / "import.sql"
OUT_VEH_SQL = MAPS / "vehicles" / "import.sql"
OUT_DIV_SQL = MAPS / "vehicles" / "divisions.sql"

KIT_FIELDS = ("kitName", "category", "description", "leaderOnly", "maxPerTeam", "maxPerSquad", "minSquadPlayers")
VEH_HEADER = [
    "SET NAMES utf8mb4;",
    "-- PWP: пулы техники фракций (Squad-стиль, одна машина на роль)",
    "-- В каждой машине: маркер + заряженная батарея + БК из паттерна (без мусора).",
    "-- Требует миграцию core-service/sql/migration_add_vehicle_category.sql (колонка category).",
    "",
    "INSERT INTO faction_vehicles (faction, vehicle_name, display_name, vehicle_id, yaw, respawn_time, initial_time, "
    "category, inventory) VALUES",
]
VEH_FOOTER = (
    "\nON DUPLICATE KEY UPDATE\n"
    "display_name=VALUES(display_name), vehicle_id=VALUES(vehicle_id), yaw=VALUES(yaw),\n"
    "respawn_time=VALUES(respawn_time), initial_time=VALUES(initial_time),\n"
    "category=VALUES(category), inventory=VALUES(inventory);"
)
DIV_HEADER = [
    "SET NAMES utf8mb4;",
    "-- PWP: стартовые дивизии фракций (tools/generate_divisions.py). Повторный импорт обновляет записи.",
    "USE pwp_core;",
    "INSERT INTO faction_divisions (faction, division_id, display_name, modes, map_sizes, vehicles, updated_at) VALUES",
]
DIV_FOOTER = [
    "ON DUPLICATE KEY UPDATE display_name=VALUES(display_name), modes=VALUES(modes),",
    "map_sizes=VALUES(map_sizes), vehicles=VALUES(vehicles), updated_at=VALUES(updated_at);",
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


def write(path: Path, lines: list[str]):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")


def export():
    kit_factions = [r[0] for r in sql_rows(OUT_KITS_SQL)]
    kit_factions = list(dict.fromkeys(kit_factions))
    veh_rows = sql_rows(OUT_VEH_SQL)
    div_rows = sql_rows(OUT_DIV_SQL) if OUT_DIV_SQL.exists() else []
    veh_factions = list(dict.fromkeys(r[0] for r in veh_rows))
    div_factions = list(dict.fromkeys(r[0] for r in div_rows))
    factions = list(dict.fromkeys(kit_factions + veh_factions + div_factions))

    write(CONTENT / "content.toml", [
        "# Порядок фракций в собранных файлах maps/ (tools/pwp_content.py build). Новая фракция — добавить сюда.",
        f"kit_factions = {t_val(kit_factions)}",
        f"vehicle_factions = {t_val(veh_factions)}",
        f"division_factions = {t_val(div_factions)}",
    ])

    for f in factions:
        fdir = CONTENT / "factions" / f
        kit_order, div_order = [], []
        kits_json = MAPS / "kits" / f"{f}.json"
        if kits_json.exists():
            for k in json.loads(kits_json.read_text(encoding="utf-8")):
                if k["faction"] != f:
                    raise ContentError(f"{kits_json.name}: кит {k['kitName']} фракции {k['faction']}")
                file = slug(k["kitName"])
                kit_order.append(file)
                lines = [f"{key} = {t_val(k[key])}" for key in KIT_FIELDS]
                lines.append(f"slotSkins = {t_val(json.loads(k['slotSkins']))}")
                for it in json.loads(k["items"]):
                    lines.append("")
                    lines.append("[[items]]")
                    lines += [f"{t_key(key)} = {t_val(v)}" for key, v in it.items()]
                write(fdir / "kits" / f"{file}.toml", lines)

        vehicles = [r for r in veh_rows if r[0] == f]
        if vehicles:
            lines = ["# Пул техники фракции: одна запись = одна машина роли (vehicle_name — роль в нижнем регистре)."]
            for r in vehicles:
                _, name, display, veh_id, yaw, respawn, initial, category, inv = r
                lines += ["", "[[vehicle]]", f"name = {t_str(name)}", f"display = {t_str(display)}",
                          f"vehicle_id = {t_str(veh_id)}", f"yaw = {int(yaw)}", f"respawn = {int(respawn)}",
                          f"initial = {int(initial)}", f"category = {t_str(category)}"]
                lines += t_inline_list("inventory", json.loads(inv))
            write(fdir / "vehicles.toml", lines)

        for r in (r for r in div_rows if r[0] == f):
            _, div_id, display, modes, sizes, vehicles_json, updated = r
            if updated != "UNIX_TIMESTAMP() * 1000":
                raise ContentError(f"дивизия {f}/{div_id}: updated_at «{updated}» — ожидалось UNIX_TIMESTAMP() * 1000")
            div_order.append(div_id)
            lines = [f"name = {t_str(display)}",
                     "# режимы и размеры карт через запятую; пусто — любые",
                     f"modes = {t_str(modes)}", f"map_sizes = {t_str(sizes)}"]
            lines += t_inline_list("vehicles", json.loads(vehicles_json))
            write(fdir / "divisions" / f"{div_id}.toml", lines)

        write(fdir / "faction.toml", [
            "# Порядок китов и дивизий в собранных файлах (имена файлов без .toml).",
            *t_inline_list("kits", kit_order),
            *t_inline_list("divisions", div_order),
        ])
    print(f"OK export: {len(factions)} фракций -> {CONTENT.relative_to(ROOT)}")


# ------------------------------------------------------------------ build: content/ → байты
def load(path: Path) -> dict:
    try:
        return tomllib.loads(path.read_text(encoding="utf-8"))
    except tomllib.TOMLDecodeError as e:
        raise ContentError(f"{path.relative_to(ROOT)}: {e}") from e


def ordered(folder: Path, order: list[str], what: str) -> list[Path]:
    files = {p.stem: p for p in folder.glob("*.toml")} if folder.is_dir() else {}
    missing = [n for n in order if n not in files]
    if missing:
        raise ContentError(f"{folder.relative_to(ROOT)}: в faction.toml есть {what} без файла: {missing}")
    if len(set(order)) != len(order):
        raise ContentError(f"{folder.relative_to(ROOT)}: {what} повторяются в faction.toml")
    return [files[n] for n in order] + [files[n] for n in sorted(files) if n not in order]


def require(d: dict, keys, where: str):
    miss = [k for k in keys if k not in d]
    if miss:
        raise ContentError(f"{where}: нет полей {miss}")


def build() -> dict[Path, bytes]:
    meta = load(CONTENT / "content.toml")
    out: dict[Path, bytes] = {}

    def faction_meta(f):
        p = CONTENT / "factions" / f / "faction.toml"
        return load(p) if p.exists() else {}

    kit_values = []
    for f in meta.get("kit_factions", []):
        fdir = CONTENT / "factions" / f
        kits = []
        for p in ordered(fdir / "kits", faction_meta(f).get("kits", []), "киты"):
            d = load(p)
            where = str(p.relative_to(ROOT))
            require(d, (*KIT_FIELDS, "slotSkins"), where)
            kits.append({
                "faction": f,
                **{k: d[k] for k in KIT_FIELDS},
                "items": json.dumps(d.get("items", []), ensure_ascii=False),
                "slotSkins": json.dumps(d["slotSkins"]),
            })
        names = [k["kitName"] for k in kits]
        if len(set(names)) != len(names):
            raise ContentError(f"{f}: имена китов повторяются")
        out[MAPS / "kits" / f"{f}.json"] = json.dumps(kits, ensure_ascii=False, indent=2).encode("utf-8")
        for k in kits:
            kit_values.append(
                f"({sql_str(k['faction'])}, {sql_str(k['kitName'])}, {sql_str(k['category'])}, "
                f"{sql_str(k['description'])}, {1 if k['leaderOnly'] else 0}, {k['maxPerTeam']}, {k['maxPerSquad']}, "
                f"{k['minSquadPlayers']}, {sql_str(k['items'])}, {sql_str(k['slotSkins'])})"
            )
    out[OUT_KITS_SQL] = "\n".join([*KITS_SQL_HEADER, ",\n".join(kit_values), KITS_SQL_FOOTER]).encode("utf-8")

    veh_values = []
    for f in meta.get("vehicle_factions", []):
        p = CONTENT / "factions" / f / "vehicles.toml"
        if not p.exists():
            raise ContentError(f"фракция {f} в vehicle_factions, а {p.relative_to(ROOT)} нет")
        seen = set()
        for i, v in enumerate(load(p).get("vehicle", [])):
            where = f"{p.relative_to(ROOT)} [[vehicle]] #{i + 1}"
            require(v, ("name", "display", "vehicle_id", "yaw", "respawn", "initial", "category", "inventory"), where)
            if v["name"] in seen:
                raise ContentError(f"{where}: name «{v['name']}» повторяется")
            seen.add(v["name"])
            inv = json.dumps(v["inventory"], ensure_ascii=False)
            veh_values.append(
                f"({sql_str(f)}, {sql_str(v['name'])}, {sql_str(v['display'])}, {sql_str(v['vehicle_id'])}, "
                f"{v['yaw']}, {v['respawn']}, {v['initial']}, {sql_str(v['category'])}, {sql_str(inv)})"
            )
    out[OUT_VEH_SQL] = ("\n".join([*VEH_HEADER, ",\n".join(veh_values) + VEH_FOOTER]) + "\n").encode("utf-8")

    div_values = []
    for f in meta.get("division_factions", []):
        fdir = CONTENT / "factions" / f
        for p in ordered(fdir / "divisions", faction_meta(f).get("divisions", []), "дивизии"):
            d = load(p)
            require(d, ("name", "modes", "map_sizes", "vehicles"), str(p.relative_to(ROOT)))
            div_values.append("(" + ", ".join([
                sql_str(f), sql_str(p.stem), sql_str(d["name"]), sql_str(d["modes"]), sql_str(d["map_sizes"]),
                sql_str(json.dumps(d["vehicles"], ensure_ascii=False)), "UNIX_TIMESTAMP() * 1000",
            ]) + ")")
    if div_values:
        out[OUT_DIV_SQL] = ("\n".join([*DIV_HEADER, ",\n".join(div_values), *DIV_FOOTER]) + "\n").encode("utf-8")
    return out


def check() -> list[str]:
    """Пусто — maps/ совпадает со сборкой content/ байт в байт."""
    problems = []
    files = build()
    for path, data in files.items():
        rel = path.relative_to(ROOT).as_posix()
        if not path.exists():
            problems.append(f"{rel}: нет файла (py -3 tools/pwp_content.py build)")
        elif path.read_bytes().replace(b"\r\n", b"\n") != data:  # CRLF — git autocrlf на Windows, в репо LF
            problems.append(f"{rel}: отличается от сборки content/ (правка мимо content/? build или export)")
    for path in sorted((MAPS / "kits").glob("*.json")):
        if path not in files:
            problems.append(f"{path.relative_to(ROOT).as_posix()}: фракции нет в content/content.toml kit_factions")
    return problems


def main(argv) -> int:
    cmd = argv[1] if len(argv) > 1 else ""
    try:
        if cmd == "export":
            export()
            problems = check()
            for p in problems:
                print("ERROR", p)
            return 1 if problems else 0
        if cmd == "build":
            files = build()
            for path, data in files.items():
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(data)
            print(f"OK build: {len(files)} файлов в maps/")
            return 0
        if cmd == "check":
            problems = check()
            for p in problems:
                print("ERROR", p)
            print("OK content/ == maps/" if not problems else f"Итог: расхождений {len(problems)}")
            return 1 if problems else 0
    except ContentError as e:
        print("ERROR", e)
        return 1
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main(sys.argv))
