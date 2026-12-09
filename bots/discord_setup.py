r"""Настройка Discord-сервера PWP из одного конфига (bots/discord_layout.json): роли, категории, каналы, права, закрепы.

По умолчанию — СУХОЙ ПРОГОН: читает сервер (если есть токен) и печатает план, ничего не меняя.

  py discord_setup.py --check                  проверить раскладку (без сети; есть в тестах)
  py discord_setup.py --invite <APP_ID>        ссылка «пригласить бота» с нужными правами (APP_ID — Developer Portal)
  py discord_setup.py                          план против пустого сервера (без токена) или живого (с токеном)
  py discord_setup.py --guild <id>             план против сервера <id> (токен — из окружения или config.py)
  py discord_setup.py --guild <id> --apply     применить план (создать/поправить; ничего не удаляет)
  py discord_setup.py --guild <id> --apply --posts   и опубликовать/обновить закрепы (тексты bots/community_texts)

Правила:
- идемпотентно: роли — по имени, категории — по имени, каналы — по имени внутри категории (aliases — старые имена);
  второй запуск даёт пустой план;
- ничего не удаляет: лишние роли/каналы сервера только перечисляются;
- права канала: перезаписи ролей раскладки и @everyone приводятся к пресету, чужие роли и участники не трогаются;
- закрепы: сообщение запоминается в discord_layout_state.json и правится на месте при изменении текста;
- страницы ("pages": "guide/<файл>.md" — гайды и правила): длинный текст серией обычных сообщений ≤ 2000 знаков,
  `#имя-канала` → ссылка на канал; правятся на месте, лишние сообщения бота удаляются;
- --replace-old: в каналах с "replace_old": true удалить сообщения не от бота (старые тексты, которые заменили
  страницы и закрепы); без флага чужие сообщения не трогаются никогда;
- роли выше роли бота не трогаются (Discord не даст) — в плане они помечены.

Токен — только из окружения (PWP_DISCORD_TOKEN, DISCORD_TOKEN) или bots/config.py (DISCORD_TOKEN); он не печатается.
Сервер — --guild, иначе DISCORD_GUILD_ID из окружения или config.py. Состояние (ID созданного) — discord_layout_state.json
(в .gitignore), по нему боты находят каналы и роли без ручного config.py (community_ids.py).
"""
import argparse
import hashlib
import json
import os
import re
import sys
import time
from pathlib import Path

import community_ids
import theme

BASE = Path(__file__).parent.resolve()
LAYOUT = BASE / "discord_layout.json"
TEXTS = BASE / "community_texts"
ROOT = BASE.parent  # пути страниц ("pages") — от корня репозитория
API = "https://discord.com/api/v10"
MSG_MAX = 1900  # Discord режет сообщение на 2000 знаков; запас на подстановку ссылок <#id>
SUPPRESS_EMBEDS = 1 << 2  # превью ссылок в страницах не нужны

# права Discord (битовые флаги, https://discord.com/developers/docs/topics/permissions)
PERMS = {
    "create_instant_invite": 0, "kick_members": 1, "ban_members": 2, "administrator": 3, "manage_channels": 4,
    "manage_guild": 5, "add_reactions": 6, "view_audit_log": 7, "priority_speaker": 8, "stream": 9,
    "view_channel": 10, "send_messages": 11, "send_tts_messages": 12, "manage_messages": 13, "embed_links": 14,
    "attach_files": 15, "read_message_history": 16, "mention_everyone": 17, "use_external_emojis": 18,
    "connect": 20, "speak": 21, "mute_members": 22, "deafen_members": 23, "move_members": 24, "use_vad": 25,
    "change_nickname": 26, "manage_nicknames": 27, "manage_roles": 28, "manage_webhooks": 29,
    "manage_guild_expressions": 30, "use_application_commands": 31, "request_to_speak": 32, "manage_events": 33,
    "manage_threads": 34, "create_public_threads": 35, "create_private_threads": 36, "use_external_stickers": 37,
    "send_messages_in_threads": 38, "use_embedded_activities": 39, "moderate_members": 40,
    "send_voice_messages": 46, "send_polls": 49,
}
TYPES = {"text": 0, "voice": 2, "category": 4, "announcement": 5, "forum": 15}
TEXT_LIKE = {0, 5, 15}
POST_COLOR = theme.embed_color("post")
PLACEHOLDER = re.compile(r"\{(ch:[a-z_]+|[A-Za-z]+)\}")
LINK_KEYS = ("siteUrl", "launcherUrl", "discordUrl", "telegramUrl", "botUrl")
# права, которые бот должен иметь при приглашении (ссылка печатается в конце)
BOT_PERMS = ["view_channel", "send_messages", "embed_links", "attach_files", "read_message_history", "manage_channels",
             "manage_roles", "manage_messages", "mention_everyone", "move_members", "connect", "use_application_commands"]


def bits(names):
    v = 0
    for n in names or []:
        v |= 1 << PERMS[n]
    return v


def color(c):
    return int(str(c).lstrip("#"), 16) if c else 0


def norm(name, ctype=0):
    """Discord сам приводит имя текстового канала: нижний регистр, пробелы → «-»."""
    name = str(name).strip()
    return re.sub(r"\s+", "-", name.lower()) if ctype in TEXT_LIKE else name


# ───────────────────────────── раскладка

def load_layout(path=LAYOUT):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def iter_channels(layout):
    for cat in layout.get("categories") or []:
        for ch in cat.get("channels") or []:
            yield cat, ch


def validate(layout, texts_dir=TEXTS):
    """Список ошибок раскладки (пусто — всё хорошо)."""
    errors = []
    keys = set()
    role_keys = {"everyone"}
    for p in (layout.get("everyone") or {}).get("permissions") or []:
        if p not in PERMS:
            errors.append(f"everyone: неизвестное право {p}")
    for r in layout.get("roles") or []:
        k = r.get("key")
        if not k or k in keys:
            errors.append(f"роль: пустой или повторный ключ {k!r}")
        keys.add(k)
        role_keys.add(k)
        if not r.get("name"):
            errors.append(f"роль {k}: нет name")
        for p in r.get("permissions") or []:
            if p not in PERMS:
                errors.append(f"роль {k}: неизвестное право {p}")
    presets = layout.get("presets") or {}
    for pname, pr in presets.items():
        if pname.startswith("_"):
            continue
        for rk, ow in pr.items():
            if rk not in role_keys:
                errors.append(f"пресет {pname}: нет роли {rk}")
            for side in ("allow", "deny"):
                for p in ow.get(side) or []:
                    if p not in PERMS:
                        errors.append(f"пресет {pname}/{rk}: неизвестное право {p}")
    names = set()
    for cat in layout.get("categories") or []:
        if not cat.get("key") or cat["key"] in keys:
            errors.append(f"категория: пустой или повторный ключ {cat.get('key')!r}")
        keys.add(cat.get("key"))
        for ch in cat.get("channels") or []:
            k = ch.get("key")
            if not k or k in keys:
                errors.append(f"канал: пустой или повторный ключ {k!r}")
            keys.add(k)
            if ch.get("type", "text") not in TYPES or ch.get("type") == "category":
                errors.append(f"канал {k}: тип {ch.get('type')!r}")
            if ch.get("access", "public") not in presets:
                errors.append(f"канал {k}: нет пресета {ch.get('access')!r}")
            nk = (cat.get("name"), norm(ch.get("name", ""), TYPES.get(ch.get("type", "text"), 0)))
            if nk in names:
                errors.append(f"канал {k}: повтор имени в категории")
            names.add(nk)
            for t in (ch.get("posts") or []) + ([ch["guidelines"]] if ch.get("guidelines") else []):
                if not (Path(texts_dir) / f"{t}.md").exists():
                    errors.append(f"канал {k}: нет текста community_texts/{t}.md")
            if ch.get("pages") and not (ROOT / ch["pages"]).is_file():
                errors.append(f"канал {k}: нет страниц {ch['pages']}")
            if ch.get("pages") and TYPES.get(ch.get("type", "text")) not in (0, 5):
                errors.append(f"канал {k}: страницы — только в текстовом канале")
    chan_keys = {ch["key"] for _, ch in iter_channels(layout) if ch.get("key")}
    for f in Path(texts_dir).glob("*.md"):
        for m in PLACEHOLDER.finditer(f.read_text(encoding="utf-8")):
            ph = m.group(1)
            if ph.startswith("ch:") and ph[3:] not in chan_keys:
                errors.append(f"{f.name}: {{{ph}}} — нет такого канала")
            elif not ph.startswith("ch:") and ph not in LINK_KEYS and ph not in ("name", "date", "time"):
                errors.append(f"{f.name}: {{{ph}}} — неизвестная подстановка")
    return errors


def role_payload(r):
    return {"name": r["name"], "color": color(r.get("color")), "hoist": bool(r.get("hoist")),
            "mentionable": False, "permissions": str(bits(r.get("permissions")))}


def desired_overwrites(layout, ch, role_id_of):
    """{id роли: (allow, deny)} по пресету канала; role_id_of(ключ) -> id (или "new:<ключ>" в плане)."""
    preset = (layout.get("presets") or {}).get(ch.get("access", "public")) or {}
    out = {}
    for rk, ow in preset.items():
        out[str(role_id_of(rk))] = (bits(ow.get("allow")), bits(ow.get("deny")))
    return out


# ───────────────────────────── тексты закрепов

def render_text(name, links, channel_ref, texts_dir=TEXTS):
    """Текст закрепа с подстановками. Возвращает (текст, [чего не хватает])."""
    raw = (Path(texts_dir) / f"{name}.md").read_text(encoding="utf-8").strip()
    missing = []

    def sub(m):
        ph = m.group(1)
        if ph.startswith("ch:"):
            return channel_ref(ph[3:])
        val = str((links or {}).get(ph) or "").strip().rstrip("/")
        if not val.startswith(("http://", "https://")):
            missing.append(ph)
            return "{" + ph + "}"
        return val

    return PLACEHOLDER.sub(sub, raw), missing


def channel_base(name):
    """Имя канала без значка и разделителя: «⚔・пехота» → «пехота», «🪖-краткий-экскурс» → «краткий-экскурс»."""
    return re.sub(r"^[^0-9a-zа-яё]+", "", norm(name).lower())


CHANNEL_REF = re.compile(r"`?#([0-9a-zа-яё][0-9a-zа-яё-]*)`?")


def page_chunks(text, limit=MSG_MAX):
    """Длинный текст → сообщения ≤ limit. Режем по разделам (строка «━━», заголовок, «━━»), раздел, который
    не влез, — по абзацам, абзац — по строкам. После раздела с «>>>» сообщение закрывается: цитата Discord
    тянется до конца сообщения и захватила бы следующий раздел."""
    lines = text.strip().split("\n")
    blocks, cur = [], []
    for i, ln in enumerate(lines):
        if (cur and ln.startswith("━") and i + 2 < len(lines) and lines[i + 2].startswith("━")
                and not lines[i + 1].startswith("━")):
            blocks.append("\n".join(cur).strip())
            cur = []
        cur.append(ln)
    if cur:
        blocks.append("\n".join(cur).strip())

    def split(block, seps):
        if len(block) <= limit or not seps:
            return [block[i:i + limit] for i in range(0, len(block), limit)] if len(block) > limit else [block]
        out, buf = [], ""
        for part in block.split(seps[0]):
            for piece in split(part, seps[1:]):
                if buf and len(buf) + len(seps[0]) + len(piece) > limit:
                    out.append(buf)
                    buf = piece
                else:
                    buf = piece if not buf else buf + seps[0] + piece
        if buf:
            out.append(buf)
        return out

    chunks, buf = [], ""
    for b in blocks:
        for piece in split(b, ["\n\n", "\n"]):
            if buf and (len(buf) + 2 + len(piece) > limit or ">>>" in buf):
                chunks.append(buf)
                buf = piece
            else:
                buf = piece if not buf else buf + "\n\n" + piece
    if buf:
        chunks.append(buf)
    return [c for c in (c.strip() for c in chunks) if c]


def render_pages(path, links, chan_ids, layout):
    """Страницы канала: (список сообщений, [чего не хватает]). {ссылки} и {ch:ключ} — как в закрепах,
    `#имя-канала` → <#id>, если такой канал есть в раскладке (по имени без значка или старому имени)."""
    raw = (ROOT / path).read_text(encoding="utf-8")
    missing = []
    by_base = {}
    for _, ch in iter_channels(layout):
        cid = str(chan_ids.get(ch["key"], ""))
        if cid and not cid.startswith("new:"):
            for nm in list(ch.get("aliases") or []) + [ch["name"]]:
                by_base[channel_base(nm)] = cid

    def sub(m):
        ph = m.group(1)
        if ph.startswith("ch:"):
            cid = str(chan_ids.get(ph[3:], ""))
            return f"<#{cid}>" if cid and not cid.startswith("new:") else "#" + ph[3:]
        val = str((links or {}).get(ph) or "").strip().rstrip("/")
        if not val.startswith(("http://", "https://")):
            missing.append(ph)
            return "{" + ph + "}"
        return val

    text = PLACEHOLDER.sub(sub, raw)
    text = CHANNEL_REF.sub(lambda m: f"<#{by_base[m.group(1)]}>" if m.group(1) in by_base else m.group(0), text)
    return page_chunks(text), missing


def text_hash(*parts):
    return hashlib.sha256("\x00".join(parts).encode("utf-8")).hexdigest()[:16]


def role_panel_components(layout, role_ids):
    """Кнопки панели ролей-подписок: custom_id pwp:role:<ключ> — их обрабатывает discord_bot (on_interaction)."""
    rows, row = [], []
    for r in layout.get("roles") or []:
        if not r.get("self_assign"):
            continue
        row.append({"type": 2, "style": 2, "label": r["name"], "custom_id": f"pwp:role:{r['key']}"})
        if len(row) == 5:
            rows.append({"type": 1, "components": row})
            row = []
    if row:
        rows.append({"type": 1, "components": row})
    return rows


# ───────────────────────────── план

def plan(layout, guild, state=None, links=None, with_posts=False):
    """Список действий, чтобы сервер совпал с раскладкой. guild — {"id", "roles", "channels", "features",
    "bot_top": позиция верхней роли бота | None}; пустой guild — новый сервер."""
    state = state or {}
    gid = str(guild.get("id") or "guild")
    actions = []
    roles_by_name = {r["name"]: r for r in guild.get("roles") or [] if not r.get("managed")}
    bot_top = guild.get("bot_top")
    role_ids = {"everyone": gid}

    everyone = next((r for r in guild.get("roles") or [] if str(r.get("id")) == gid), None)
    want = bits((layout.get("everyone") or {}).get("permissions"))
    if everyone is None and not guild.get("roles"):
        actions.append({"op": "everyone.update", "id": gid, "payload": {"permissions": str(want)},
                        "desc": "@everyone: базовые права"})
    elif everyone is not None and int(everyone.get("permissions") or 0) != want:
        actions.append({"op": "everyone.update", "id": gid, "payload": {"permissions": str(want)},
                        "desc": "@everyone: базовые права"})

    for r in layout.get("roles") or []:
        ex = None
        for nm in [r["name"]] + list(r.get("aliases") or []):
            ex = roles_by_name.get(nm)
            if ex:
                break
        payload = role_payload(r)
        if ex is None:
            role_ids[r["key"]] = f"new:{r['key']}"
            actions.append({"op": "role.create", "key": r["key"], "payload": payload, "desc": f"роль «{r['name']}»"})
            continue
        role_ids[r["key"]] = str(ex["id"])
        diff = {k: v for k, v in payload.items() if str(ex.get(k)) != str(v) and not (k == "mentionable")}
        if not diff:
            continue
        if bot_top is not None and int(ex.get("position") or 0) >= bot_top:
            actions.append({"op": "skip", "desc": f"роль «{r['name']}» выше роли бота — поправьте руками: {sorted(diff)}"})
            continue
        actions.append({"op": "role.update", "key": r["key"], "id": str(ex["id"]), "payload": diff,
                        "desc": f"роль «{r['name']}»: {', '.join(sorted(diff))}"})

    # порядок ролей: как в раскладке (сверху вниз), ниже роли бота
    existing = [(r["key"], roles_by_name.get(r["name"])) for r in layout.get("roles") or []]
    placed = [(k, ex) for k, ex in existing if ex]
    if len(placed) > 1:
        pos = [int(ex.get("position") or 0) for _, ex in placed]
        if pos != sorted(pos, reverse=True) and (bot_top is None or max(pos) < bot_top):
            actions.append({"op": "roles.order", "keys": [r["key"] for r in layout["roles"]],
                            "desc": "порядок ролей как в раскладке"})

    chans = guild.get("channels") or []
    cats = {c["name"]: c for c in chans if c.get("type") == 4}
    community = "COMMUNITY" in (guild.get("features") or [])
    chan_ids = {}

    def find_channel(ch, ctype, parent_id):
        names = [norm(n, ctype) for n in [ch["name"]] + list(ch.get("aliases") or [])]
        same = [c for c in chans if c.get("type") != 4 and norm(c.get("name", ""), c.get("type", 0)) in names]
        inside = [c for c in same if str(c.get("parent_id")) == str(parent_id)]
        return (inside or same or [None])[0]

    def overwrites_list(desired, existing_ow):
        managed = {str(v) for v in role_ids.values()}
        keep = [o for o in existing_ow or [] if not (int(o.get("type", 0)) == 0 and str(o.get("id")) in managed)]
        return keep + [{"id": i, "type": 0, "allow": str(a), "deny": str(d)} for i, (a, d) in sorted(desired.items())]

    def ow_differs(desired, existing_ow):
        managed = {str(v) for v in role_ids.values()}
        have = {str(o["id"]): (int(o.get("allow") or 0), int(o.get("deny") or 0))
                for o in existing_ow or [] if int(o.get("type", 0)) == 0 and str(o["id"]) in managed}
        return have != desired

    for cat in layout.get("categories") or []:
        ex_cat = None
        for nm in [cat["name"]] + list(cat.get("aliases") or []):
            ex_cat = cats.get(nm)
            if ex_cat:
                break
        if ex_cat is None:
            cid = f"new:{cat['key']}"
            actions.append({"op": "category.create", "key": cat["key"], "payload": {"name": cat["name"], "type": 4},
                            "desc": f"категория «{cat['name']}»"})
        else:
            cid = str(ex_cat["id"])
            if ex_cat["name"] != cat["name"]:
                actions.append({"op": "channel.update", "key": cat["key"], "id": cid, "payload": {"name": cat["name"]},
                                "desc": f"категория «{ex_cat['name']}» → «{cat['name']}»"})
        chan_ids[cat["key"]] = cid

        for ch in cat.get("channels") or []:
            kind = ch.get("type", "text")
            ctype = TYPES[kind]
            if ctype == 5 and not community:
                ctype = 0  # объявления — только у серверов-сообществ; до включения — обычный текстовый
            desired = desired_overwrites(layout, ch, lambda k: role_ids.get(k, f"new:{k}"))
            payload = {"name": ch["name"], "type": ctype, "parent_id": cid}
            if ctype in TEXT_LIKE:
                topic = ch.get("topic") or ""
                if ctype == 15 and ch.get("guidelines"):
                    topic, _ = render_text(ch["guidelines"], links, lambda k: "#" + k)
                payload["topic"] = topic[: 4096 if ctype == 15 else 1024]
                payload["rate_limit_per_user"] = int(ch.get("slowmode") or 0)
            if ctype == 2 and ch.get("user_limit"):
                payload["user_limit"] = int(ch["user_limit"])
            if ctype == 15 and ch.get("tags"):
                payload["available_tags"] = [{"name": t["name"], "emoji_name": t.get("emoji"),
                                              "moderated": bool(t.get("moderated"))} for t in ch["tags"]]
            ex = find_channel(ch, ctype, cid)
            note = " (объявления — после включения «Сообщества»)" if TYPES[kind] == 5 and not community else ""
            if ex is None:
                chan_ids[ch["key"]] = f"new:{ch['key']}"
                payload["permission_overwrites"] = overwrites_list(desired, [])
                actions.append({"op": "channel.create", "key": ch["key"], "payload": payload,
                                "desc": f"канал «{ch['name']}» в «{cat['name']}»{note}"})
                continue
            chan_ids[ch["key"]] = str(ex["id"])
            diff = {}
            for k in ("name", "topic", "rate_limit_per_user", "user_limit"):
                if k in payload and str(ex.get(k) or "") != str(payload[k] or "") and not (
                        k == "name" and norm(ex.get("name", ""), ctype) == norm(payload["name"], ctype)):
                    diff[k] = payload[k]
            if str(ex.get("parent_id")) != str(cid):
                diff["parent_id"] = cid
            if TYPES[kind] == 5 and community and ex.get("type") == 0:
                diff["type"] = 5  # сервер стал сообществом — текстовый канал становится каналом объявлений
            if ctype == 15 and ch.get("tags"):
                have = {t.get("name") for t in ex.get("available_tags") or []}
                miss = [t for t in payload["available_tags"] if t["name"] not in have]
                if miss:
                    diff["available_tags"] = list(ex.get("available_tags") or []) + miss
            if ow_differs(desired, ex.get("permission_overwrites")):
                diff["permission_overwrites"] = overwrites_list(desired, ex.get("permission_overwrites"))
            if diff:
                actions.append({"op": "channel.update", "key": ch["key"], "id": str(ex["id"]), "payload": diff,
                                "desc": f"канал «{ch['name']}»: {', '.join(sorted(diff))}"})

    if with_posts:
        actions += plan_posts(layout, state, links, chan_ids, role_ids)

    # лишнее на сервере — только сообщаем
    known_roles = {r["name"] for r in layout.get("roles") or []} | {a for r in layout.get("roles") or [] for a in r.get("aliases") or []}
    for r in guild.get("roles") or []:
        if str(r.get("id")) != gid and not r.get("managed") and r["name"] not in known_roles:
            actions.append({"op": "info", "desc": f"роль «{r['name']}» не из раскладки — оставлена"})
    known_ch = {norm(ch["name"], TYPES.get(ch.get("type", "text"), 0)) for _, ch in iter_channels(layout)}
    known_ch |= {c["name"] for c in layout.get("categories") or []}
    for c in chans:
        if norm(c.get("name", ""), c.get("type", 0)) not in known_ch and c.get("name") not in known_ch:
            actions.append({"op": "info", "desc": f"канал «{c.get('name')}» не из раскладки — оставлен"})
    return actions, role_ids, chan_ids


def plan_posts(layout, state, links, chan_ids, role_ids):
    """Закрепы каналов: новые — создать, изменённые — поправить на месте, без изменений — ничего."""
    out = []
    msgs = (state or {}).get("messages") or {}

    def ref(k):
        cid = chan_ids.get(k, "")
        return f"<#{cid}>" if cid and not str(cid).startswith("new:") else f"#{k}"

    for cat, ch in iter_channels(layout):
        for name in ch.get("posts") or []:
            text, missing = render_text(name, links, ref)
            key = f"{ch['key']}/{name}"
            comps = role_panel_components(layout, role_ids) if ch.get("role_panel") else []
            h = text_hash(text, json.dumps(comps, sort_keys=True))
            if missing:
                out.append({"op": "skip", "desc": f"закреп {key}: нет ссылок {', '.join(sorted(set(missing)))} "
                                                  "(впишите site.* в config.json core или --site)"})
                continue
            have = msgs.get(key) or {}
            payload = {"embeds": [{"description": text[:4096], "color": POST_COLOR}], "components": comps}
            if have.get("id") and have.get("hash") == h:
                continue
            op = "post.update" if have.get("id") else "post.create"
            out.append({"op": op, "key": key, "channel": ch["key"], "id": have.get("id"), "hash": h, "payload": payload,
                        "desc": f"закреп {key} — {'обновить' if have.get('id') else 'опубликовать'}"})
        if ch.get("pages"):
            out += plan_pages(layout, ch, msgs, links, chan_ids)
    return out


def plan_pages(layout, ch, msgs, links, chan_ids):
    """Страницы канала: одно действие pages.sync (новые, правки на месте, лишние — удалить) или ничего."""
    key = f"{ch['key']}/pages"
    chunks, missing = render_pages(ch["pages"], links, chan_ids, layout)
    if missing:
        return [{"op": "skip", "desc": f"страницы {key}: нет ссылок {', '.join(sorted(set(missing)))} "
                                       "(впишите site.* в config.json core или --site)"}]
    have = msgs.get(key) or {}
    ids, hashes = list(have.get("ids") or []), list(have.get("hashes") or [])
    new_hashes = [text_hash(c) for c in chunks]
    if ids and len(ids) == len(chunks) and hashes == new_hashes:
        return []
    edits = sum(1 for i, h in enumerate(new_hashes) if i < len(ids) and (i >= len(hashes) or hashes[i] != h))
    adds, drops = max(0, len(chunks) - len(ids)), max(0, len(ids) - len(chunks))
    parts = [f"новых {adds}" if adds else "", f"правок {edits}" if edits else "", f"удалить {drops}" if drops else ""]
    return [{"op": "pages.sync", "key": key, "channel": ch["key"], "chunks": chunks, "hashes": new_hashes,
             "ids": ids, "old_hashes": hashes,
             "desc": f"страницы {key} ({ch['pages']}): {len(chunks)} сообщ. — {', '.join(p for p in parts if p)}"}]


def plan_replace_old(layout, rest, chan_ids, state, bot_id):
    """--replace-old: сообщения не от бота в каналах с "replace_old": true (их заменили страницы/закрепы)."""
    out = []
    keep = set()
    for v in ((state or {}).get("messages") or {}).values():
        keep |= {str(x) for x in (v.get("ids") or [])} | ({str(v["id"])} if v.get("id") else set())
    for _, ch in iter_channels(layout):
        cid = str(chan_ids.get(ch["key"], ""))
        if not ch.get("replace_old") or not cid or cid.startswith("new:"):
            continue
        old = [m for m in rest.call("GET", f"/channels/{cid}/messages?limit=100") or []
               if str(m["author"]["id"]) != str(bot_id) and str(m["id"]) not in keep]
        if old:
            out.append({"op": "messages.delete", "channel": ch["key"], "ids": [str(m["id"]) for m in old],
                        "desc": f"канал «{ch['name']}»: удалить старых сообщений (не бота) — {len(old)}"})
    return out


def format_plan(actions):
    marks = {"skip": "!", "info": "·", "messages.delete": "−"}
    lines = []
    for a in actions:
        lines.append(f"  {marks.get(a['op'], '+' if a['op'].endswith('create') else '~')} {a['desc']}")
    changes = sum(1 for a in actions if a["op"] not in ("skip", "info"))
    lines.append(f"Итого изменений: {changes}" + (" — сервер совпадает с раскладкой" if not changes else ""))
    return "\n".join(lines)


def config_lines(layout, role_ids, chan_ids):
    """{ИМЯ_В_CONFIG: id} для каналов и ролей с config_key — боты берут их из состояния (community_ids.cfg_id)."""
    out = {}
    for r in layout.get("roles") or []:
        if r.get("config_key") and not str(role_ids.get(r["key"], "new:")).startswith("new:"):
            out[r["config_key"]] = int(role_ids[r["key"]])
    for _, ch in iter_channels(layout):
        if ch.get("config_key") and not str(chan_ids.get(ch["key"], "new:")).startswith("new:"):
            out[ch["config_key"]] = int(chan_ids[ch["key"]])
    return out


# ───────────────────────────── сеть (только с --guild)

class Rest:
    def __init__(self, token):
        import httpx  # только для живого прогона
        self._c = httpx.Client(timeout=20, headers={"Authorization": f"Bot {token}",
                                                     "User-Agent": "DiscordBot (pwp-setup, 1.0)"})

    def call(self, method, path, body=None):
        for _ in range(5):
            r = self._c.request(method, API + path, json=body)
            if r.status_code == 429:
                time.sleep(float((r.json() or {}).get("retry_after", 1)) + 0.2)
                continue
            if r.status_code >= 400:
                raise RuntimeError(f"Discord {method} {path}: {r.status_code} {r.text[:300]}")
            return r.json() if r.content else None
        raise RuntimeError(f"Discord {method} {path}: лимит запросов")


def read_guild(rest, gid):
    g = rest.call("GET", f"/guilds/{gid}")
    me = rest.call("GET", "/users/@me")
    member = rest.call("GET", f"/guilds/{gid}/members/{me['id']}")
    pos = {str(r["id"]): int(r.get("position") or 0) for r in g.get("roles") or []}
    top = max([pos.get(str(rid), 0) for rid in member.get("roles") or []] or [0])
    return {"id": str(gid), "name": g.get("name"), "roles": g.get("roles") or [], "features": g.get("features") or [],
            "channels": rest.call("GET", f"/guilds/{gid}/channels") or [], "bot_top": top, "bot_id": str(me["id"])}


def apply(rest, gid, layout, actions, state, role_ids, chan_ids, log=print, links=None):
    """Выполнить план. new:<ключ> в полезной нагрузке заменяются настоящими id по мере создания. Закрепы
    перестраиваются после создания каналов: упоминания <#канал> в тексте — уже с настоящими id."""
    ids = {}

    def fix(v):
        if isinstance(v, str) and v.startswith("new:"):
            return ids.get(v[4:], v)
        if isinstance(v, list):
            return [fix(x) for x in v]
        if isinstance(v, dict):
            return {k: fix(x) for k, x in v.items()}
        return v

    state.setdefault("roles", {})
    state.setdefault("channels", {})
    state.setdefault("messages", {})
    posts = [a for a in actions if a["op"].startswith(("post.", "pages."))]
    actions = [a for a in actions if not a["op"].startswith(("post.", "pages."))]
    if posts:
        actions = actions + [{"op": "posts.rebuild"}]
    for a in actions:
        op = a["op"]
        if op == "posts.rebuild":
            actions_posts = plan_posts(layout, state, links, {k: fix(v) for k, v in chan_ids.items()},
                                       {k: fix(v) for k, v in role_ids.items()})
            for pa in actions_posts:
                if pa["op"] == "skip":
                    log(f"  ! {pa['desc']}")
                    continue
                if pa["op"] == "pages.sync":
                    _pages(rest, pa, fix(chan_ids.get(pa["channel"])), state, log)
                    continue
                _post(rest, pa, fix(chan_ids.get(pa["channel"])), state, log)
            continue
        if op in ("skip", "info"):
            continue
        if op == "messages.delete":
            cid = fix(chan_ids.get(a["channel"]))
            for mid in a["ids"]:
                rest.call("DELETE", f"/channels/{cid}/messages/{mid}")
            log(f"  ✓ {a['desc']}")
            continue
        p = fix(a.get("payload"))
        if op == "everyone.update":
            rest.call("PATCH", f"/guilds/{gid}/roles/{gid}", p)
        elif op == "role.create":
            ids[a["key"]] = str(rest.call("POST", f"/guilds/{gid}/roles", p)["id"])
        elif op == "role.update":
            rest.call("PATCH", f"/guilds/{gid}/roles/{a['id']}", p)
        elif op == "roles.order":
            rid = [fix(role_ids.get(k)) for k in a["keys"]]
            rest.call("PATCH", f"/guilds/{gid}/roles",
                      [{"id": r, "position": len(rid) - i} for i, r in enumerate(rid) if r and not str(r).startswith("new:")])
        elif op in ("category.create", "channel.create"):
            ids[a["key"]] = str(rest.call("POST", f"/guilds/{gid}/channels", p)["id"])
        elif op == "channel.update":
            rest.call("PATCH", f"/channels/{a['id']}", p)
        log(f"  ✓ {a['desc']}")
    for k, v in role_ids.items():
        v = fix(v)
        if k != "everyone" and not str(v).startswith("new:"):
            state["roles"][k] = str(v)
    for k, v in chan_ids.items():
        v = fix(v)
        if not str(v).startswith("new:"):
            state["channels"][k] = str(v)
    state["guild"] = str(gid)
    state["config"] = config_lines(layout, {k: fix(v) for k, v in role_ids.items()}, {k: fix(v) for k, v in chan_ids.items()})
    return state


def _post(rest, a, cid, state, log):
    if a["op"] == "post.update":
        rest.call("PATCH", f"/channels/{cid}/messages/{a['id']}", a["payload"])
        mid = a["id"]
    else:
        mid = str(rest.call("POST", f"/channels/{cid}/messages", a["payload"])["id"])
        try:
            rest.call("PUT", f"/channels/{cid}/pins/{mid}")
        except RuntimeError as e:
            log(f"  ! не закрепилось {a['key']}: {e}")
    state["messages"][a["key"]] = {"channel": str(cid), "id": str(mid), "hash": a["hash"]}
    log(f"  ✓ {a['desc']}")


def _pages(rest, a, cid, state, log):
    """Страницы: сообщение i — всегда кусок i (правка на месте), новые — в конец, лишние — удалить."""
    ids, old = list(a["ids"]), list(a["old_hashes"])
    out_ids = []
    for i, (text, h) in enumerate(zip(a["chunks"], a["hashes"])):
        body = {"content": text, "flags": SUPPRESS_EMBEDS, "allowed_mentions": {"parse": []}}
        if i < len(ids):
            if i >= len(old) or old[i] != h:
                rest.call("PATCH", f"/channels/{cid}/messages/{ids[i]}", body)
            out_ids.append(ids[i])
        else:
            out_ids.append(str(rest.call("POST", f"/channels/{cid}/messages", body)["id"]))
        state["messages"][a["key"]] = {"channel": str(cid), "ids": out_ids, "hashes": a["hashes"][:len(out_ids)]}
    for mid in ids[len(a["chunks"]):]:
        rest.call("DELETE", f"/channels/{cid}/messages/{mid}")
    log(f"  ✓ {a['desc']}")


# ───────────────────────────── CLI

def _cfg(name):
    v = os.environ.get(name, "").strip()
    if v:
        return v
    try:
        import config  # bots/config.py — значение не печатаем
        return str(getattr(config, name, "") or "").strip()
    except ImportError:
        return ""


def _links(site_override):
    """Ссылки для закрепов: GET /api/v1/public/site core + SITE_URL (config.py), --site главнее."""
    links = {}
    core = _cfg("CORE_API_URL") or "http://127.0.0.1:8080"
    try:
        import httpx
        r = httpx.get(core.rstrip("/") + "/api/v1/public/site", timeout=5).json()
        if r.get("success"):
            links.update({k: v for k, v in (r.get("data") or {}).items() if isinstance(v, str)})
    except Exception as e:  # core выключен — закрепы с недостающими ссылками будут пропущены
        print(f"(core недоступен: {e.__class__.__name__} — ссылки сайта не подставлены)")
    links["siteUrl"] = site_override or _cfg("SITE_URL")
    # core ещё без ссылки (site.* пустое) — берём из config.py: BOT_URL, LAUNCHER_URL, DISCORD_URL, TELEGRAM_URL
    for key, name in (("botUrl", "BOT_URL"), ("launcherUrl", "LAUNCHER_URL"), ("discordUrl", "DISCORD_URL"),
                      ("telegramUrl", "TELEGRAM_URL")):
        if not str(links.get(key) or "").strip():
            links[key] = _cfg(name)
    return links


def invite_url(app_id):
    return (f"https://discord.com/oauth2/authorize?client_id={app_id}&scope=bot%20applications.commands"
            f"&permissions={bits(BOT_PERMS)}")


def main(argv=None):
    ap = argparse.ArgumentParser(description="Раскладка Discord-сервера PWP (по умолчанию — сухой прогон)")
    ap.add_argument("--guild", help="id сервера (иначе DISCORD_GUILD_ID)")
    ap.add_argument("--apply", action="store_true", help="применить план (без флага — только печать)")
    ap.add_argument("--posts", action="store_true", help="и закрепы из community_texts, и страницы (pages)")
    ap.add_argument("--replace-old", action="store_true",
                    help="удалить сообщения не от бота в каналах с replace_old (старые тексты; только с --posts)")
    ap.add_argument("--check", action="store_true", help="только проверить раскладку")
    ap.add_argument("--site", help="адрес сайта для ссылок в закрепах")
    ap.add_argument("--layout", default=str(LAYOUT))
    ap.add_argument("--invite", metavar="APP_ID", help="напечатать ссылку приглашения бота с нужными правами")
    a = ap.parse_args(argv)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    if a.invite:
        print(invite_url(a.invite))
        return 0

    layout = load_layout(a.layout)
    errors = validate(layout)
    if errors:
        print("Ошибки раскладки:\n  " + "\n  ".join(errors))
        return 1
    if a.check:
        print(f"Раскладка в порядке: ролей {len(layout['roles'])}, каналов {sum(1 for _ in iter_channels(layout))}")
        return 0

    gid = a.guild or _cfg("DISCORD_GUILD_ID")
    token = os.environ.get("PWP_DISCORD_TOKEN") or os.environ.get("DISCORD_TOKEN") or _cfg("DISCORD_TOKEN")
    links = _links(a.site) if a.posts else {}
    state = community_ids.load_state()
    if not (gid and token):
        if a.apply:
            print("Для --apply нужны id сервера (--guild / DISCORD_GUILD_ID) и токен бота (PWP_DISCORD_TOKEN).")
            return 2
        print("Сухой прогон против ПУСТОГО сервера (нет --guild или токена):")
        actions, _, _ = plan(layout, {}, state, links, with_posts=a.posts)
        print(format_plan(actions))
        return 0

    rest = Rest(token)
    guild = read_guild(rest, gid)
    if state.get("guild") and state["guild"] != str(gid):
        state = {}  # состояние от другого сервера
    actions, role_ids, chan_ids = plan(layout, guild, state, links, with_posts=a.posts)
    if a.replace_old and a.posts:
        actions += plan_replace_old(layout, rest, chan_ids, state, guild.get("bot_id"))
    print(f"Сервер «{guild.get('name')}» — {'ПРИМЕНЯЮ' if a.apply else 'сухой прогон'}:")
    print(format_plan(actions))
    if "COMMUNITY" not in guild["features"]:
        print("Подсказка: включите «Сообщество» (Настройки сервера → Включить сообщество) — тогда «новости» и "
              "«ивенты» станут каналами объявлений, появятся приветствие и онбординг.")
    if not a.apply:
        print("Ничего не изменено. Применить: --apply" + ("" if a.posts else " (закрепы — ещё --posts)"))
        return 0
    state = apply(rest, gid, layout, actions, state, role_ids, chan_ids, links=links)
    community_ids.save_state(state)
    print(f"Готово. ID записаны в {community_ids.STATE.name}; боты возьмут их сами. Для config.py (необязательно):")
    for k, v in sorted(state.get("config", {}).items()):
        print(f"  {k} = {v}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
