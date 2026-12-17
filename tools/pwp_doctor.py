"""PWP doctor: проверка контента без запуска игры.

Что проверяет (ошибка = в игре сломается, предупреждение = стоит посмотреть):
  * lang  — ключи Component.translatable("...pwp...") из кода есть в en_us/ru_ru/uk_ua своего jar;
            ru/uk не отстают от en.
  * kits  — maps/kits/<фракция>.json: читается, у фракции есть роли, слоты кита не повторяются,
            свои предметы (pwpwarfare:/pwp_medicine:) реально зарегистрированы, оружие tacz есть в справочнике.
  * vehicles — maps/vehicles/import.sql: у каждой фракции есть пул, сущность техники есть в справочнике,
            маркеры/предметы в багажнике зарегистрированы.
  * divisions — maps/vehicles/divisions.sql: каждая машина дивизии есть в пуле фракции (иначе DivisionPlan
            молча её пропускает), роль совпадает.
  * content — content/ (TOML) собирается в maps/ байт в байт (tools/pwp_content.py check): правка мимо content/ — ошибка.
  * maps  — maps/<карта>/map_config.json: фракции карты имеют киты и пул, роли слотов техники покрыты пулом.
  * layers — map_config.layers (docs/LAYERS_PLAN.md): id уникальны по всем картам, время/погода/ПНВ из списка,
            фракции слоя имеют киты, снег — только на зимней карте (предупреждение). Полный разбор — Layers.parse
            (pwp-logic, тест LayersTest на настоящих картах).

Запуск: py -3 tools/pwp_doctor.py   (код выхода 1, если есть ошибки)
        py -3 tools/pwp_doctor.py --balance — основной ствол кита по ролям и фракциям: урон, темп, DPS из ганпаков;
        «!» — DPS дальше 30 % от медианы роли (сверка при замене ствола).
"""

import json
import re
import sys
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LANGS = ("en_us", "ru_ru", "uk_ua")
JARS = {"pwp-core": ROOT / "pwp-core", "pwp-game": ROOT / "pwp-game"}
KNOWN_NS = {
    "minecraft", "pwpwarfare", "pwp_medicine", "tacz", "superbwarfare", "pointblank", "lrtactical",
    "warbornrenewed", "uncomplicatedfpv", "maxstuff", "gucci_attachments", "curios", "fcp", "vvp",
    "dragonrise", "sbw_ew_addon", "superb_extras", "ea", "taczaddon", "taczadditions", "survival_instinct", "cib",
    "rfp", "endlessammo", "cs2_wt",
}
PWPFILES = Path(__import__("os").environ.get("PWPFILES_DIR") or ROOT.parent / "Pwpfiles")

errors: dict[str, list[str]] = {}
warns: dict[str, list[str]] = {}


def _add(bucket, area, msg, where):
    bucket.setdefault(f"[{area}] {msg}", []).append(where)


def err(area, msg, where=""):
    _add(errors, area, msg, where)


def warn(area, msg, where=""):
    _add(warns, area, msg, where)


def read_json(path: Path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


# ------------------------------------------------------------------ lang
def check_lang():
    key_re = re.compile(r'translatable(?:WithFallback)?\(\s*"([^"]+)"')
    # на клиенте оба jar: ресурсы сливаются, ключ pwp_core.* из pwp-game найдётся
    union = {l: set() for l in LANGS}
    for base in JARS.values():
        for f in (base / "src/main/resources/assets").glob("*/lang/*.json"):
            if f.stem in union:
                try:
                    union[f.stem].update(read_json(f))
                except ValueError:
                    pass
    for jar, base in JARS.items():
        langs = {l: {} for l in LANGS}
        for f in (base / "src/main/resources/assets").glob("*/lang/*.json"):
            if f.stem in langs:
                try:
                    langs[f.stem].update(read_json(f))
                    # дубль ключа: молча побеждает последний — правка первого не видна в игре
                    seen = []
                    json.loads(f.read_text(encoding="utf-8-sig"), object_pairs_hook=lambda p: seen.extend(k for k, _ in p) or dict(p))
                    dups = sorted({k for k in seen if seen.count(k) > 1})
                    if dups:
                        err("lang", f"{f.relative_to(ROOT)}: ключ задан дважды — {', '.join(dups[:5])}")
                except ValueError as e:
                    err("lang", f"{f.relative_to(ROOT)}: битый JSON ({e})")
        used = {}
        for src in (base / "src/main/java").rglob("*.java"):
            for m in key_re.finditer(src.read_text(encoding="utf-8", errors="replace")):
                used.setdefault(m.group(1), src)
        # pwp-logic (srcDir в этих jar) тоже отдаёт ключи — причины отказов и т.п.
        logic = ROOT / "pwp-logic/src" / ("warfare" if jar == "pwp-game" else "")
        for src in (logic.rglob("*.java") if jar == "pwp-game" else []):
            for m in re.finditer(r'"((?:pwpwarfare|gui\.pwpwarfare)\.[a-z0-9_.]+)"', src.read_text(encoding="utf-8")):
                used.setdefault(m.group(1), src)
        for key, src in sorted(used.items()):
            if "pwp" not in key or key.endswith("."):
                continue
            missing = [l for l in LANGS if key not in union[l]]
            if len(missing) == len(LANGS):
                err("lang", f"ключа «{key}» нет ни в одном языке (игрок увидит сам ключ)", str(src.relative_to(ROOT)))
            elif missing:
                warn("lang", f"«{key}» нет в {', '.join(missing)}", jar)
        en = set(langs["en_us"])
        for l in ("ru_ru", "uk_ua"):
            lag = sorted(en - set(langs[l]))
            if lag:
                warn("lang", f"в {l} нет {len(lag)} ключей en_us (напр. {', '.join(lag[:3])})", jar)


# Глоссарий (docs/GLOSSARY.md): слова, которые игроку не пишем, и «тикет» вне смысла «очки команды».
GLOSSARY_BANNED = [
    (re.compile(r"(?i)\bрепорт"), "«репорт» — пишем «жалоба» / «обращение»"),
    (re.compile(r"(?i)\bсквад"), "«сквад» — пишем «отряд»"),
    (re.compile(r"\bГМ\b"), "«ГМ» — пишем «модератор» / «админ»"),
]
GLOSSARY_TICKET_AREA = re.compile(
    r"^(pwp_core\.(ticket|admin\.tickets|report|feedback|community\.(ticket|my))|.*\.(report|feedback|inbox)\.)")


def check_glossary():
    for base in JARS.values():
        for f in (base / "src/main/resources/assets").glob("*/lang/*.json"):
            if f.stem not in ("ru_ru", "uk_ua"):
                continue
            try:
                d = read_json(f)
            except ValueError:
                continue  # битый JSON уже отметил check_lang
            for k, v in d.items():
                if not isinstance(v, str):
                    continue
                for pat, why in GLOSSARY_BANNED:
                    if pat.search(v):
                        err("glossary", f"{k}: {why}", str(f.relative_to(ROOT)))
                if GLOSSARY_TICKET_AREA.match(k) and re.search(r"(?i)тикет|тікет", v):
                    err("glossary", f"{k}: «тикет» — это очки команды; обращение к админам — «обращение»",
                        str(f.relative_to(ROOT)))


# ------------------------------------------------------------------ реестры и справочники
def registered_names() -> set[str]:
    names = set()
    for src in (ROOT / "pwp-game/src/main/java").rglob("*.java"):
        text = src.read_text(encoding="utf-8", errors="replace")
        if "DeferredRegister" not in text and ".register(\"" not in text:
            continue
        names.update(re.findall(r'\.register\(\s*"([a-z0-9_/]+)"', text))
    return names


def reference_text(*names) -> str:
    out = []
    for n in names:
        p = ROOT / "docs" / n
        if p.exists():
            out.append(p.read_text(encoding="utf-8", errors="replace"))
    return "\n".join(out)


def gunpack_ids() -> set[str]:
    """Id оружия из настоящих ганпаков: Pwpfiles/tacz (zip и папки) + jar модов-паков в Pwpfiles/mods."""
    import zipfile
    rx = re.compile(r"(?:assets|data)/([a-z0-9_]+)/(?:index/|display/|data/)?guns/([a-z0-9_]+?)(?:_display|_data)?\.json$")
    ids = set()
    def take(name):
        m = rx.search(name.replace("\\", "/"))
        if m:
            ids.add(f"{m.group(1)}:{m.group(2)}")
    for d in (PWPFILES / "tacz", PWPFILES / "mods"):
        if not d.exists():
            continue
        for f in d.iterdir():
            if f.suffix in (".zip", ".jar"):
                try:
                    with zipfile.ZipFile(f) as z:
                        for n in z.namelist():
                            take(n)
                except (OSError, zipfile.BadZipFile) as e:
                    warn("kits", f"не читается ганпак {f.name} ({e})")
            elif f.is_dir():
                for p in f.rglob("*.json"):
                    take(str(p.relative_to(f)))
    return ids


def walk_items(node, cb):
    """Обходит дерево NBT предметов: вызывает cb(id, tag) на каждом {"id":..}."""
    if isinstance(node, dict):
        if isinstance(node.get("id"), str):
            cb(node["id"], node.get("tag") or {})
        for v in node.values():
            walk_items(v, cb)
    elif isinstance(node, list):
        for v in node:
            walk_items(v, cb)


def check_item(area, where, item_id, tag, regs, guns_ref):
    ns, _, path = item_id.partition(":")
    if not path:
        err(area, f"предмет без неймспейса «{item_id}»", where)
        return
    if ns in ("pwpwarfare", "pwp_medicine") and path not in regs:
        err(area, f"предмет {item_id} не зарегистрирован в pwp-game", where)
    elif ns not in KNOWN_NS:
        warn(area, f"неизвестный мод «{ns}» ({item_id})", where)
    gun = tag.get("GunId") if isinstance(tag, dict) else None
    if gun and guns_ref and gun not in guns_ref:
        err(area, f"оружия {gun} нет ни в одном ганпаке Pwpfiles — игрок получит пустой ствол", where)


# ------------------------------------------------------------------ content
def check_content():
    import pwp_content

    try:
        for p in pwp_content.check():
            err("content", p)
    except pwp_content.ContentError as e:
        err("content", str(e))


# ------------------------------------------------------------------ kits
def check_kits(regs) -> dict[str, int]:
    guns_ref = gunpack_ids()
    if not guns_ref:
        warn("kits", f"ганпаки не найдены ({PWPFILES}) — оружие китов не проверено")
    roles = {}
    for f in sorted((ROOT / "maps/kits").glob("*.json")):
        try:
            kits = read_json(f)
        except ValueError as e:
            err("kits", f"{f.name}: битый JSON ({e})")
            continue
        roles[f.stem] = len(kits)
        names = set()
        for k in kits:
            name = k.get("kitName", "?")
            where = f"{f.stem}/{name}"
            if name in names:
                err("kits", f"роль повторяется", where)
            names.add(name)
            try:
                items = json.loads(k.get("items") or "[]")
            except ValueError as e:
                err("kits", f"items не JSON ({e})", where)
                continue
            slots = [i.get("slot") for i in items]
            dup = {s for s in slots if slots.count(s) > 1}
            if dup:
                err("kits", f"слоты {sorted(dup)} заняты дважды", where)
            if not any(i.get("slot") == 0 for i in items) and k.get("category") != "SUPPORT":
                warn("kits", f"нет предмета в слоте 0 (СТВОЛ)", where)
            walk_items([i.get("item") for i in items], lambda iid, tag: check_item("kits", where, iid, tag, regs, guns_ref))
    return roles


def gunpack_data():
    """Из ганпаков: GunId → (патрон, магазин), AmmoId → размер стопки. Пусто — ганпаков нет."""
    import zipfile
    rx_i = re.compile(r"data/([a-z0-9_]+)/index/(guns|ammo)/([a-z0-9_]+)\.json$")
    rx_d = re.compile(r"data/([a-z0-9_]+)/data/guns/([a-z0-9_]+)\.json$")
    index, data, stacks = {}, {}, {}

    def js(raw):
        try:
            return json.loads(re.sub(r"(?m)^\s*//.*$", "", raw.decode("utf-8", "replace")))
        except ValueError:
            return {}

    def take(name, read):
        name = name.replace("\\", "/")
        m = rx_i.search(name)
        if m:
            key = f"{m.group(1)}:{m.group(3)}"
            if m.group(2) == "ammo":
                stacks[key] = js(read()).get("stack_size")
            else:
                index[key] = js(read()).get("data", key)
            return
        m = rx_d.search(name)
        if m:
            data[f"{m.group(1)}:{m.group(2)}"] = read()

    tacz = PWPFILES / "tacz"
    if tacz.exists():
        for f in tacz.iterdir():
            if f.suffix == ".zip" and "1.1.7" not in f.name:  # дубль CIBR для старого TaCZ
                with zipfile.ZipFile(f) as z:
                    for n in z.namelist():
                        take(n, lambda n=n, z=z: z.read(n))
            elif f.is_dir():
                for q in f.rglob("*.json"):
                    take(str(q.relative_to(f)), q.read_bytes)
    guns = {}
    for gid, d in index.items():
        d = d if ":" in str(d) else gid
        j = js(data[d]) if d in data else {}
        if j.get("ammo"):
            guns[gid] = (j["ammo"], j.get("ammo_amount"))
    return guns, stacks


def check_ammo():
    """guns.toml и патроны китов против ганпаков: патрон и магазин ствола, стопки, патрон без своего ствола."""
    import tomllib
    pack_guns, pack_stacks = gunpack_data()
    if not pack_guns:
        return
    cat = tomllib.loads((ROOT / "content/guns.toml").read_text(encoding="utf-8"))
    for key, g in cat.items():
        pg = pack_guns.get(g["id"])
        if pg is None:
            continue  # данных ствола нет (data лежит иначе) — существование проверяет check_kits
        if pg[0] != g["ammo"]:
            err("guns", f"[{key}] патрон {g['ammo']}, а ствол {g['id']} берёт {pg[0]}", "content/guns.toml")
        if pg[1] and pg[1] != g["mag"]:
            warn("guns", f"[{key}] магазин {g['mag']}, в ганпаке {pg[1]}", "content/guns.toml")
    stacks_p = ROOT / "content/ammo.toml"
    mine = tomllib.loads(stacks_p.read_text(encoding="utf-8")).get("stack", {}) if stacks_p.exists() else {}
    for a, n in mine.items():
        if pack_stacks.get(a) not in (None, n):
            err("guns", f"стопка {a} = {n}, в ганпаке {pack_stacks[a]}", "content/ammo.toml")
    gun_ammo = {g["id"]: g["ammo"] for g in cat.values()}
    for f in sorted((ROOT / "maps/kits").glob("*.json")):
        for k in read_json(f):
            where = f"{f.stem}/{k.get('kitName')}"
            items = json.loads(k.get("items") or "[]")
            calibers = set()
            walk_items([i.get("item") for i in items], lambda iid, tag: calibers.add(
                gun_ammo.get(tag.get("GunId"), (pack_guns.get(tag.get("GunId")) or ("",))[0]))
                if isinstance(tag, dict) and tag.get("GunId") else None)
            for i in items:
                it = i.get("item") or {}
                iid = it.get("id", "")
                if iid.startswith("pointblank:"):
                    err("kits", f"предмет PointBlank {iid} в слоте {i.get('slot')} — трубы только SBW/vvp", where)
                if iid != "tacz:ammo":
                    continue
                a, n = (it.get("tag") or {}).get("AmmoId"), it.get("Count", 1)
                if a not in calibers:
                    err("kits", f"патрон {a} (слот {i.get('slot')}) не подходит ни к одному стволу кита", where)
                lim = pack_stacks.get(a) or mine.get(a)
                if lim and n > lim:
                    err("kits", f"патронов {a} {n} в слоте {i.get('slot')} — больше стопки {lim}", where)


# ------------------------------------------------------------------ SQL
def sql_rows(path: Path):
    """Кортежи VALUES (...) из INSERT: строки '...' (с '' и \\'), числа, выражения как текст."""
    text = path.read_text(encoding="utf-8-sig")
    rows, i, n = [], 0, len(text)
    while True:
        # «VALUES <пробел>» — начало списка; «VALUES(col)» в ON DUPLICATE KEY UPDATE — не он
        m = re.compile(r"\bVALUES\s").search(text, i)
        if not m:
            return rows
        i = m.end()
        while i < n:
            while i < n and text[i] in " \r\n\t,":
                i += 1
            if i >= n or text[i] != "(":
                break
            i += 1
            row, cur, depth = [], [], 0
            while i < n:
                c = text[i]
                if c == "'":
                    i += 1
                    s = []
                    while i < n:
                        if text[i] == "\\" and i + 1 < n:
                            s.append(text[i + 1]); i += 2; continue
                        if text[i] == "'" and i + 1 < n and text[i + 1] == "'":
                            s.append("'"); i += 2; continue
                        if text[i] == "'":
                            break
                        s.append(text[i]); i += 1
                    cur.append("".join(s))
                elif c == "(":
                    depth += 1; cur.append(c)
                elif c == ")" and depth:
                    depth -= 1; cur.append(c)
                elif c == "," and not depth:
                    row.append("".join(cur).strip()); cur = []
                elif c == ")":
                    row.append("".join(cur).strip()); i += 1
                    break
                else:
                    cur.append(c)
                i += 1
            rows.append(row)
            while i < n and text[i] in " \r\n\t":
                i += 1
            if i < n and text[i] == ";":
                break


def vehicle_skins() -> dict[str, set[str]]:
    """SkinId скинов машин из jar модов (data/<мод>/sbw/vehicle_skins/<машина>.json): id машины → набор скинов."""
    import zipfile
    out = {}
    mods = PWPFILES / "mods"
    if not mods.exists():
        return out
    rx = re.compile(r"data/([a-z0-9_]+)/sbw/vehicle_skins/([a-z0-9_]+)\.json$")
    for f in mods.glob("*.jar"):
        try:
            with zipfile.ZipFile(f) as z:
                for n in z.namelist():
                    m = rx.search(n)
                    if m:
                        try:
                            data = json.loads(z.read(n))
                        except ValueError:
                            continue
                        out[f"{m.group(1)}:{m.group(2)}"] = {x.get("Id") for x in data.get("Skins", [])}
        except (OSError, zipfile.BadZipFile) as e:
            warn("vehicles", f"не читается {f.name} ({e})")
    return out


def check_vehicles(regs):
    veh_ref = reference_text("VEHICLES_REFERENCE.md")
    pools = defaultdict(dict)  # faction -> vehicle_name -> category
    skins = vehicle_skins()
    path = ROOT / "maps/vehicles/import.sql"
    for r in sql_rows(path):
        if len(r) < 9:
            err("vehicles", f"строка пула с {len(r)} полями: {r[:3]}")
            continue
        faction, vname, _disp, vid, *_rest = r
        category, inv = r[7], r[-1]
        skin = r[8] if len(r) >= 10 else ""
        where = f"{faction}/{vname}"
        if skin and vid in skins and skin not in skins[vid]:
            err("vehicles", f"скина «{skin}» нет у {vid} (есть: {', '.join(sorted(skins[vid]))})", where)
        if vname in pools[faction]:
            err("vehicles", f"имя машины повторяется в пуле", where)
        pools[faction][vname] = category.upper()
        if veh_ref and vid not in veh_ref:
            warn("vehicles", f"сущности {vid} нет в docs/VEHICLES_REFERENCE.md", where)
        try:
            walk_items(json.loads(inv or "[]"), lambda iid, tag: check_item("vehicles", where, iid, tag, regs, ""))
        except ValueError as e:
            err("vehicles", f"inventory не JSON ({e})", where)
    return pools


def check_divisions(pools):
    path = ROOT / "maps/vehicles/divisions.sql"
    if not path.exists():
        warn("divisions", "maps/vehicles/divisions.sql нет — техника пойдёт из общего пула")
        return
    seen = defaultdict(set)
    for r in sql_rows(path):
        faction, div_id, _disp, _modes, _sizes, vehicles = r[:6]
        seen[faction].add(div_id)
        where = f"{faction}/{div_id}"
        if faction not in pools:
            err("divisions", f"у фракции нет пула техники", where)
            continue
        try:
            entries = json.loads(vehicles)
        except ValueError as e:
            err("divisions", f"vehicles не JSON ({e})", where)
            continue
        for e in entries:
            vn, role = e.get("vehicleName", ""), str(e.get("role", "")).upper()
            if vn not in pools[faction]:
                err("divisions", f"машины «{vn}» нет в пуле {faction} — DivisionPlan её пропустит", where)
            elif pools[faction][vn] != role:
                warn("divisions", f"«{vn}» в пуле {pools[faction][vn]}, в дивизии {role}", where)
    for f in pools:
        if f not in seen:
            warn("divisions", f"у фракции {f} нет дивизий — техника из общего пула")


# ------------------------------------------------------------------ maps
def check_maps(kit_roles, pools):
    for cfg in sorted((ROOT / "maps").glob("*/map_config.json")):
        name = cfg.parent.name
        try:
            m = read_json(cfg)
        except ValueError as e:
            err("maps", f"{name}: битый map_config.json ({e})")
            continue
        factions = set(m.get("availableFactions") or [])
        for t in (m.get("teams") or {}).values():
            if isinstance(t, dict) and t.get("faction"):
                factions.add(t["faction"])
        for f in sorted(factions):
            if f not in kit_roles:
                err("maps", f"{name}: у фракции {f} нет китов (maps/kits/{f}.json)")
            if f not in pools:
                warn("maps", f"{name}: у фракции {f} нет пула техники")
        slot_roles = set()
        for side in (m.get("vehicleSpawners") or {}).values():
            for s in side if isinstance(side, list) else []:
                if isinstance(s, dict) and s.get("role"):
                    slot_roles.add(str(s["role"]).upper())
        air = {"HELI_TRANSPORT", "HELI_ATTACK", "CAS_FIGHTER"}
        for f in sorted(factions & set(pools)):
            have = set(pools[f].values())
            # универсальные площадки: GROUND — любая наземная машина пула, AIR — любая авиация
            if "GROUND" in have or "AIR" in have:
                err("maps", f"{name}: в пуле {f} категория GROUND/AIR — это площадки карты, не машины")
            if "GROUND" in slot_roles and not (have - air):
                warn("maps", f"{name}: у {f} нет наземной техники для площадок GROUND")
            if "AIR" in slot_roles and not (have & air):
                warn("maps", f"{name}: у {f} нет авиации для площадок AIR (будут пустыми)")
            miss = slot_roles - have - {"GROUND", "AIR"}
            if miss:
                warn("maps", f"{name}: у {f} нет техники для слотов {sorted(miss)} (слоты будут пустыми)")


LAYER_TIMES = {"dawn", "day", "dusk", "night"}
LAYER_WEATHERS = {"clear", "rain", "storm", "fog", "snow"}
LAYER_NVG = {"none", "leaders", "all"}
LAYER_ID = re.compile(r"^[a-z0-9_]{1,48}$")


def check_layers(kit_roles):
    """Слои карт: то, что видно только по всем картам сразу (уникальность id, киты фракций), и опечатки значений."""
    seen: dict[str, str] = {}
    for cfg in sorted((ROOT / "maps").glob("*/map_config.json")):
        name = cfg.parent.name
        try:
            m = read_json(cfg)
        except ValueError:
            continue  # битый файл уже отметил check_maps
        layers = m.get("layers")
        if layers is None:
            continue  # старая карта: слои по умолчанию (день, ясно) на каждый режим
        if not isinstance(layers, list):
            err("layers", f"{name}: layers должен быть массивом")
            continue
        winter = bool(m.get("winter"))
        for i, l in enumerate(layers):
            at = f"{name}.layers[{i}]"
            if not isinstance(l, dict):
                err("layers", f"{at}: должен быть объект")
                continue
            lid = str(l.get("id") or "")
            if not LAYER_ID.match(lid):
                err("layers", f"{at}.id: нужно [a-z0-9_]{{1,48}}")
            elif lid in seen:
                err("layers", f"id слоя «{lid}» повторяется: {seen[lid]} и {name}")
            else:
                seen[lid] = name
            if str(l.get("time", "day")).lower() not in LAYER_TIMES:
                err("layers", f"{at}.time: {' | '.join(sorted(LAYER_TIMES))}")
            weather = str(l.get("weather", "clear")).lower()
            if weather not in LAYER_WEATHERS:
                err("layers", f"{at}.weather: {' | '.join(sorted(LAYER_WEATHERS))}")
            elif weather == "snow" and not winter:
                warn("layers", f"{at}: снег на карте без \"winter\": true — проверьте, что карта зимняя")
            if "nvg" in l and str(l["nvg"]).lower() not in LAYER_NVG:
                err("layers", f"{at}.nvg: {' | '.join(sorted(LAYER_NVG))}")
            for f in l.get("factions") or []:
                if f not in kit_roles:
                    err("layers", f"{at}.factions: у фракции {f} нет китов (maps/kits/{f}.json)")
    if seen:
        print(f"Слои: {len(seen)}")


def list_displays():
    """Все display стволов из ганпаков Pwpfiles — id для скинов стволов (modelPath = display:<id>)."""
    import zipfile
    rx = re.compile(r"assets/([a-z0-9_]+)/display/guns/([a-z0-9_]+)\.json$")
    found = set()
    for d in (PWPFILES / "tacz", PWPFILES / "mods"):
        if not d.exists():
            continue
        for f in d.iterdir():
            names = []
            if f.suffix in (".zip", ".jar"):
                try:
                    with zipfile.ZipFile(f) as z:
                        names = z.namelist()
                except (OSError, zipfile.BadZipFile):
                    continue
            elif f.is_dir():
                names = [str(p.relative_to(f)).replace("\\", "/") for p in f.rglob("*.json")]
            for n in names:
                m = rx.search(n)
                if m:
                    found.add(f"{m.group(1)}:{m.group(2)}")
    for x in sorted(found):
        print(x)
    print(f"Итого display: {len(found)}. Скин ствола: slotType=WEAPON, weaponTag=<GunId>, modelPath=display:<id>")
    return 0


def gun_stats() -> dict:
    """GunId → (урон пули, темп, магазин) из ганпаков: Pwpfiles/tacz, jar модов, встроенный пак TaCZ."""
    import zipfile
    rx_i = re.compile(r"data/([a-z0-9_]+)/index/guns/([a-z0-9_]+)\.json$")
    rx_d = re.compile(r"data/([a-z0-9_]+)/data/guns/([a-z0-9_]+)\.json$")
    index, data = {}, {}

    def num(raw, key):
        m = re.search(rf'"{key}"\s*:\s*([\d.]+)', raw)
        return float(m.group(1)) if m else 0

    def take(name, read):
        name = name.replace("\\", "/")
        m = rx_i.search(name)
        if m:
            raw = read().decode("utf-8", "replace")
            dm = re.search(r'"data"\s*:\s*"([^"]+)"', raw)
            index[f"{m.group(1)}:{m.group(2)}"] = dm.group(1) if dm else f"{m.group(1)}:{m.group(2)}"
            return
        m = rx_d.search(name)
        if m:
            data[f"{m.group(1)}:{m.group(2)}"] = read().decode("utf-8", "replace")

    def from_zip(z):
        for n in z.namelist():
            if "/guns/" in n and n.endswith(".json"):
                take(n, lambda n=n: z.read(n))

    tacz = PWPFILES / "tacz"
    if tacz.exists():
        for f in tacz.iterdir():
            if f.suffix == ".zip" and "1.1.7" not in f.name:
                with zipfile.ZipFile(f) as z:
                    from_zip(z)
            elif f.is_dir():
                for q in f.rglob("*.json"):
                    take(str(q.relative_to(f)), q.read_bytes)
    for f in (PWPFILES / "mods").glob("*.jar") if (PWPFILES / "mods").exists() else []:
        try:
            with zipfile.ZipFile(f) as z:
                from_zip(z)
        except (zipfile.BadZipFile, OSError) as e:
            warn("balance", f"jar не читается: {f.name} ({e})")
    out = {}
    for gid, dk in index.items():
        raw = data.get(dk)
        if raw:
            bullet = raw[raw.find('"bullet"'):] if '"bullet"' in raw else raw
            out[gid] = (num(bullet, "damage"), num(raw, "rpm"), int(num(raw, "ammo_amount")))
    return out


def balance_table() -> int:
    """Роль × фракция: основной ствол кита, урон × темп = DPS; «!» — DPS дальше 30 % от медианы роли."""
    import statistics
    stats = gun_stats()
    if not stats:
        print("Ганпаков нет (Pwpfiles/tacz, Pwpfiles/mods) — таблицу не из чего строить")
        return 1
    meta = __import__("tomllib").loads((ROOT / "content" / "content.toml").read_text(encoding="utf-8"))
    table = {}  # роль → фракция → (ствол, урон, темп, dps)
    for f in meta["kit_factions"]:
        kits = json.loads((ROOT / "maps" / "kits" / f"{f}.json").read_text(encoding="utf-8"))
        for k in kits.get("data", kits) if isinstance(kits, dict) else kits:
            items = k["items"] if isinstance(k["items"], list) else json.loads(k["items"])
            main_gun = next((it["item"] for it in items if it["slot"] == 0), None)
            if isinstance(main_gun, str):
                main_gun = json.loads(main_gun)
            gid = ((main_gun or {}).get("tag") or {}).get("GunId")
            if not gid:
                continue
            dmg, rpm, _ = stats.get(gid, (0, 0, 0))
            table.setdefault(k["kitName"], {})[f] = (gid.split(":")[1], dmg, rpm, dmg * rpm / 60)
    facs = meta["kit_factions"]
    print("Роль".ljust(17) + "".join(f.ljust(26) for f in facs))
    for role, row in table.items():
        dps = [v[3] for v in row.values() if v[3]]
        med = statistics.median(dps) if dps else 0
        cells = []
        for f in facs:
            if f not in row:
                cells.append("—".ljust(26))
                continue
            g, dmg, rpm, d = row[f]
            mark = "!" if med and abs(d - med) > 0.3 * med else " "
            cells.append(f"{mark}{g[:11]} {dmg:g}×{rpm:g}={d:.0f}".ljust(26))
        print(role[:16].ljust(17) + "".join(cells))
    print("Урон × выстрелов в минуту / 60 = DPS. «!» — дальше 30 % от медианы роли (для снайпера и марксмана "
          "смотреть урон выстрела, не DPS).")
    return 0


def check_leaks():
    """Утечки: секреты, логи, Files-потоки, широковещание, статики (tools/check_leaks.py)."""
    sys.path.insert(0, str(ROOT / "tools"))
    import check_leaks as cl

    cl.run_for_doctor(err, warn)


def main():
    if "--displays" in sys.argv:
        return list_displays()
    if "--balance" in sys.argv:
        return balance_table()
    regs = registered_names()
    check_lang()
    check_glossary()
    check_content()
    kit_roles = check_kits(regs)
    check_ammo()
    pools = check_vehicles(regs)
    check_divisions(pools)
    check_maps(kit_roles, pools)
    check_layers(kit_roles)
    check_leaks()

    print(f"Фракции: киты {dict(kit_roles)}; пулы техники {{{', '.join(f'{k}: {len(v)}' for k, v in sorted(pools.items()))}}}")
    def show(tag, bucket):
        for msg, where in bucket.items():
            w = [x for x in where if x]
            tail = f" — {', '.join(w[:4])}{f' и ещё {len(w) - 4}' if len(w) > 4 else ''}" if w else ""
            print(f"{tag} {msg}{tail}")
    show("WARN ", warns)
    show("ERROR", errors)
    print(f"Итог: ошибок {len(errors)}, предупреждений {len(warns)}")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
