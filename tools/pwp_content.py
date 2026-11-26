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
DIV_FIELDS = ("name", "modes", "map_sizes", "vehicles")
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
        lines += t_inline_list("inventory", v["inventory"])
    return lines


def division_lines(d: dict) -> list[str]:
    return [f"name = {t_str(d['name'])}",
            "# режимы и размеры карт через запятую; пусто — любые",
            f"modes = {t_str(d['modes'])}", f"map_sizes = {t_str(d['map_sizes'])}",
            *t_inline_list("vehicles", d["vehicles"])]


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
            write(fdir / "kits" / f"{stem}.toml", kit_lines(k))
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
                _, name, display, veh_id, yaw, respawn, initial, category, inv = r
                fac["vehicles"].append({"name": name, "display": display, "vehicle_id": veh_id, "yaw": int(yaw),
                                        "respawn": int(respawn), "initial": int(initial), "category": category,
                                        "inventory": json.loads(inv)})
        for r in div_rows:
            if r[0] == f:
                _, div_id, display, modes, sizes, vehicles_json, updated = r
                if updated != "UNIX_TIMESTAMP() * 1000":
                    raise ContentError(f"дивизия {f}/{div_id}: updated_at «{updated}» — ожидалось UNIX_TIMESTAMP() * 1000")
                fac["divisions"].append((div_id, {"name": display, "modes": modes, "map_sizes": sizes,
                                                  "vehicles": json.loads(vehicles_json)}))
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


def load_content() -> dict:
    meta = load(CONTENT / "content.toml")
    meta = {k: list(meta.get(k, [])) for k in ("kit_factions", "vehicle_factions", "division_factions")}
    model = {"meta": meta, "factions": {}}
    for f in faction_names(model):
        fdir = CONTENT / "factions" / f
        order = load(fdir / "faction.toml") if (fdir / "faction.toml").exists() else {}
        fac = model["factions"].setdefault(f, empty_faction())
        for p in ordered(fdir / "kits", order.get("kits", []), "киты"):
            d = load(p)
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
                fac["vehicles"].append({k: v[k] for k in VEH_FIELDS})
            vnames = [v["name"] for v in fac["vehicles"]]
            if len(set(vnames)) != len(vnames):
                raise ContentError(f"{rel(vp)}: name машин повторяются")
        elif f in meta["vehicle_factions"]:
            raise ContentError(f"фракция {f} в vehicle_factions, а {rel(vp)} нет")
        for p in ordered(fdir / "divisions", order.get("divisions", []), "дивизии"):
            d = load(p)
            require(d, DIV_FIELDS, rel(p))
            fac["divisions"].append((p.stem, {k: d[k] for k in DIV_FIELDS}))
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
                f"{t_val(v['yaw'])}, {v['respawn']}, {v['initial']}, {sql_str(v['category'])}, {sql_str(inv)})"
            )
    out[OUT_VEH_SQL] = ("\n".join([*VEH_HEADER, ",\n".join(veh_values) + VEH_FOOTER]) + "\n").encode("utf-8")

    div_values = []
    for f in meta["division_factions"]:
        for div_id, d in facs[f]["divisions"]:
            div_values.append("(" + ", ".join([
                sql_str(f), sql_str(div_id), sql_str(d["name"]), sql_str(d["modes"]), sql_str(d["map_sizes"]),
                sql_str(json.dumps(d["vehicles"], ensure_ascii=False)), "UNIX_TIMESTAMP() * 1000",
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
                "inventory": json.loads(inv) if isinstance(inv, str) else (inv or [])})
        for d in core.call("GET", f"/api/v1/factions/{q(f)}/divisions") or []:
            fac["divisions"].append((d["divisionId"], {"name": d.get("displayName") or "", "modes": d.get("modes") or "",
                                                       "map_sizes": d.get("mapSizes") or "",
                                                       "vehicles": d.get("vehicles") or []}))
        for kind, key in (("kit_factions", "kits"), ("vehicle_factions", "vehicles"), ("division_factions", "divisions")):
            if fac[key]:
                model["meta"][kind].append(f)
    return model


def entries(fac: dict) -> dict[tuple[str, str], object]:
    """(вид, имя) → запись; имя — kitName / name машины / id дивизии."""
    out = {("kit", k["kitName"]): k for _, k in fac["kits"]}
    out.update({("vehicle", v["name"]): v for v in fac["vehicles"]})
    out.update({("division", s): d for s, d in fac["divisions"]})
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
                    "inventory": json.dumps(v["inventory"], ensure_ascii=False)})
                sent += 1
            elif kind == "division":
                d = divs[n]
                core.call("PUT", f"/api/v1/factions/{q(f)}/divisions/{q(n)}", {
                    "displayName": d["name"], "modes": d["modes"], "mapSizes": d["map_sizes"], "vehicles": d["vehicles"]})
                sent += 1
    print(f"OK push: записей отправлено {sent}")
    return 0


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
                write(fdir / "kits" / f"{stem}.toml", kit_lines(k))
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
                    fac["divisions"].append((n, rdivs[n]))
                    order_changed = True
                else:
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
