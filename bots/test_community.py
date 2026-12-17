"""Тесты сообщества: раскладка Discord, автороли, отсчёт открытия, команды и чат Telegram, оформление новостей.
Без сети и без discord.py/python-telegram-bot: py -3 -m unittest test_community (из папки bots)."""
import asyncio
import copy
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

import community_ids
import community_rules
import discord_setup as ds
import launch_countdown as lc
import news_feed
import tg_chat_guard
import start_sources
import tg_commands

LAYOUT = ds.load_layout()


class FakeRest:
    """Поддельный Discord REST: держит роли и каналы сервера, выдаёт id по порядку."""

    def __init__(self, gid="100"):
        self.gid = gid
        self.n = 1000
        self.roles = [{"id": gid, "name": "@everyone", "permissions": "0", "position": 0}]
        self.channels = []
        self.messages = {}
        self.history = {}  # id канала → сообщения для GET (старые тексты людей)
        self.calls = []

    def _id(self):
        self.n += 1
        return str(self.n)

    def call(self, method, path, body=None):
        self.calls.append((method, path))
        if method == "POST" and path.endswith("/roles"):
            r = dict(body, id=self._id(), position=1, managed=False)
            for x in self.roles:
                if x["id"] != self.gid:
                    x["position"] += 1
            self.roles.append(r)
            return r
        if method == "PATCH" and path.endswith("/roles"):
            for p in body:
                next(r for r in self.roles if r["id"] == p["id"])["position"] = p["position"]
            return None
        if method == "PATCH" and "/roles/" in path:
            next(r for r in self.roles if r["id"] == path.rsplit("/", 1)[1]).update(body)
            return None
        if method == "POST" and path.endswith("/channels"):
            c = dict(body, id=self._id())
            if c.get("type") in (0, 5, 15):
                c["name"] = ds.norm(c["name"], c["type"])
            self.channels.append(c)
            return c
        if method == "PATCH" and path.startswith("/channels/") and "/messages/" not in path:
            next(c for c in self.channels if c["id"] == path.split("/")[2]).update(body)
            return None
        if method == "POST" and path.endswith("/messages"):
            mid = self._id()
            self.messages[mid] = body
            return {"id": mid}
        if method == "PATCH" and "/messages/" in path:
            self.messages[path.rsplit("/", 1)[1]] = body
            return None
        if method == "DELETE" and "/messages/" in path:
            self.messages.pop(path.rsplit("/", 1)[1], None)
            return None
        if method == "GET" and "/messages" in path:
            return list(self.history.get(path.split("/")[2], []))
        if method == "PUT":
            return None
        raise AssertionError(f"неожиданный вызов {method} {path}")

    def guild(self):
        return {"id": self.gid, "roles": copy.deepcopy(self.roles), "channels": copy.deepcopy(self.channels),
                "features": ["COMMUNITY"], "bot_top": 999}


LINKS = {"siteUrl": "https://pwp.example", "launcherUrl": "https://l.example", "botUrl": "https://t.me/pwp_bot",
         "discordUrl": "https://discord.gg/x", "telegramUrl": "https://t.me/pwp"}


class LayoutTest(unittest.TestCase):
    def test_layout_is_valid(self):
        self.assertEqual([], ds.validate(LAYOUT))

    def test_validate_catches_mistakes(self):
        bad = copy.deepcopy(LAYOUT)
        bad["roles"][0]["permissions"].append("fly")
        bad["categories"][0]["channels"][0]["access"] = "nope"
        errs = ds.validate(bad)
        self.assertTrue(any("fly" in e for e in errs))
        self.assertTrue(any("nope" in e for e in errs))

    def test_config_keys_are_ones_bots_read(self):
        keys = {r.get("config_key") for r in LAYOUT["roles"]} | {ch.get("config_key") for _, ch in ds.iter_channels(LAYOUT)}
        self.assertTrue({"DISCORD_NEWS_POST_CHANNEL_ID", "DISCORD_CALL_CHANNEL_ID", "DISCORD_REPORTS_CHANNEL_ID", "DISCORD_SCREENSHOTS_CHANNEL_ID",
                         "DISCORD_LINKED_ROLE_ID", "SCHEDULER_CHANNEL_ID"} <= keys)

    def test_status_names_match_discord_bot(self):
        # discord_bot.ensure_channels ищет ровно эти имена — раскладка не должна плодить дубли
        cat = next(c for c in LAYOUT["categories"] if c["key"] == "cat_status")
        self.assertEqual("📊 PWP Network", cat["name"])
        self.assertTrue({"📊・статус", "⚔・статус-матча"} <= {ch["name"] for ch in cat["channels"]})

    def test_permission_bits(self):
        self.assertEqual(1 << 10 | 1 << 11, ds.bits(["view_channel", "send_messages"]))


class PlanApplyTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.state_path = Path(self.tmp.name) / "state.json"

    def tearDown(self):
        self.tmp.cleanup()

    def _apply(self, rest, state, posts=True):
        return PlanApplyTest._apply_static(rest, state, posts)

    @staticmethod
    def _apply_static(rest, state, posts=True):
        actions, rids, cids = ds.plan(LAYOUT, rest.guild(), state, LINKS, with_posts=posts)
        return ds.apply(rest, rest.gid, LAYOUT, actions, state, rids, cids, log=lambda *_: None, links=LINKS), actions

    def test_empty_guild_then_second_run_is_noop(self):
        rest = FakeRest()
        state, actions = self._apply(rest, {})
        self.assertTrue(any(a["op"] == "role.create" for a in actions))
        self.assertEqual(len(LAYOUT["roles"]), len(rest.roles) - 1)
        self.assertEqual(sum(1 for _ in ds.iter_channels(LAYOUT)) + len(LAYOUT["categories"]), len(rest.channels))
        again, _, _ = ds.plan(LAYOUT, rest.guild(), state, LINKS, with_posts=True)
        self.assertEqual([], [a for a in again if a["op"] not in ("info", "skip")], ds.format_plan(again))

    def test_state_has_ids_for_bots(self):
        rest = FakeRest()
        state, _ = self._apply(rest, {})
        community_ids.save_state(state, self.state_path)
        self.assertTrue(community_ids.role_ids(self.state_path)["notify_seeding"])
        self.assertTrue(community_ids.channel_id("voice_squad_hub", self.state_path))

        class Cfg:
            DISCORD_REPORTS_CHANNEL_ID = 0
            DISCORD_CALL_CHANNEL_ID = 777  # config.py главнее состояния

        self.assertEqual(777, community_ids.cfg_id(Cfg, "DISCORD_CALL_CHANNEL_ID", self.state_path))
        self.assertEqual(int(state["channels"]["reports"]), community_ids.cfg_id(Cfg, "DISCORD_REPORTS_CHANNEL_ID", self.state_path))

    def test_new_channel_overwrites_point_to_created_roles(self):
        rest = FakeRest()
        self._apply(rest, {}, posts=False)
        reports = next(c for c in rest.channels if c["name"] == "🚨・жалобы")
        ids = {o["id"] for o in reports["permission_overwrites"]}
        mod = next(r["id"] for r in rest.roles if r["name"] == "🛡 Модератор")
        self.assertIn(mod, ids)
        self.assertIn(rest.gid, ids)
        self.assertFalse(any(str(i).startswith("new:") for i in ids))

    def test_foreign_overwrites_kept_and_drift_fixed(self):
        rest = FakeRest()
        state, _ = self._apply(rest, {}, posts=False)
        general = next(c for c in rest.channels if c["name"] == "💬・общий")
        general["permission_overwrites"].append({"id": "555", "type": 1, "allow": "0", "deny": "2048"})  # мут участника
        general["topic"] = "кто-то поменял"
        actions, _, _ = ds.plan(LAYOUT, rest.guild(), state)
        upd = [a for a in actions if a["op"] == "channel.update"]
        self.assertEqual(1, len(upd))
        self.assertEqual(["topic"], sorted(upd[0]["payload"]))  # перезаписи совпадают — чужой мут не трогаем

    def test_nothing_deleted_extra_reported(self):
        rest = FakeRest()
        rest.roles.append({"id": "9", "name": "Друзья", "permissions": "0", "position": 3})
        rest.channels.append({"id": "8", "name": "мемы", "type": 0})
        actions, _, _ = ds.plan(LAYOUT, rest.guild(), {})
        infos = [a["desc"] for a in actions if a["op"] == "info"]
        self.assertTrue(any("Друзья" in d for d in infos))
        self.assertTrue(any("мемы" in d for d in infos))
        self.assertFalse(any("delete" in a["op"] for a in actions))

    def test_role_above_bot_is_skipped(self):
        rest = FakeRest()
        rest.roles.append({"id": "9", "name": "🛡 Админ", "permissions": "8", "color": 0, "hoist": False, "position": 50})
        g = rest.guild()
        g["bot_top"] = 10
        actions, _, _ = ds.plan(LAYOUT, g, {})
        self.assertTrue(any(a["op"] == "skip" and "Админ" in a["desc"] for a in actions))
        self.assertFalse(any(a["op"] == "role.update" and a.get("id") == "9" for a in actions))

    def test_announcement_falls_back_without_community(self):
        actions, _, _ = ds.plan(LAYOUT, {"id": "1", "roles": [], "channels": [], "features": []}, {})
        news = next(a for a in actions if a.get("key") == "news")
        self.assertEqual(0, news["payload"]["type"])

    def test_posts_skip_missing_links_and_update_in_place(self):
        rest = FakeRest()
        state, _ = self._apply(rest, {}, posts=False)
        actions, _, _ = ds.plan(LAYOUT, rest.guild(), state, {"siteUrl": "https://pwp.example"}, with_posts=True)
        self.assertTrue(any(a["op"] == "skip" and "welcome" in a["desc"] for a in actions))
        state, _ = self._apply(rest, state)
        mid = state["messages"]["roles/roles"]["id"]
        panel = rest.messages[mid]
        customs = [b["custom_id"] for row in panel["components"] for b in row["components"]]
        self.assertIn("pwp:role:notify_seeding", customs)
        self.assertNotIn("pwp:role:admin", customs)  # админку кнопкой не взять
        links2 = dict(LINKS, botUrl="https://t.me/other_bot")
        actions, _, _ = ds.plan(LAYOUT, rest.guild(), state, links2, with_posts=True)
        ops = {a["key"]: a["op"] for a in actions if a["op"].startswith("post.")}
        self.assertEqual("post.update", ops.get("link/link"))
        self.assertNotIn("squad_search/squad_search", ops)  # текст не менялся — не трогаем

    def test_channel_mentions_in_posts(self):
        text, missing = ds.render_text("welcome", LINKS, lambda k: f"<#{k}>")
        self.assertEqual([], missing)
        self.assertIn("<#link>", text)
        self.assertNotIn("{", text)


class PagesTest(unittest.TestCase):
    def test_chunks_fit_and_quote_closes_message(self):
        sec = "━━━\n**{}**\n━━━\n\n" + "строка текста раздела\n" * 30
        tail = "━━━\n**Ц**\n━━━\n\n>>> цитата\n\n━━━\n**ПОСЛЕ**\n━━━\n\nтекст"
        text = "\n\n".join(sec.format(f"РАЗДЕЛ {i}") for i in range(12)) + "\n\n" + tail
        chunks = ds.page_chunks(text)
        self.assertTrue(all(len(c) <= ds.MSG_MAX for c in chunks))
        self.assertGreater(len(chunks), 3)
        quoted = next(c for c in chunks if ">>>" in c)
        self.assertNotIn("ПОСЛЕ", quoted)  # цитата Discord тянется до конца сообщения — следующий раздел отдельно
        self.assertEqual(text.count("строка текста раздела"), "".join(chunks).count("строка текста раздела"))

    def test_long_paragraph_is_split(self):
        chunks = ds.page_chunks("слово " * 1200)
        self.assertTrue(all(len(c) <= ds.MSG_MAX for c in chunks))
        self.assertGreater(len(chunks), 1)

    def test_channel_base_and_refs(self):
        self.assertEqual("пехота", ds.channel_base("⚔・пехота"))
        self.assertEqual("краткий-экскурс", ds.channel_base("🪖-краткий-экскурс"))
        rest = FakeRest()
        state, _ = PlanApplyTest._apply_static(rest, {})
        key = "tour/pages"
        body = "".join(rest.messages[m]["content"] for m in state["messages"][key]["ids"])
        roles = next(c for c in rest.channels if c["name"] == "🎒・роли-и-экипировка")
        self.assertIn(f"<#{roles['id']}>", body)  # `#роли-и-экипировка` из гайда стал ссылкой
        self.assertNotIn("{", body)

    def test_all_pages_published_and_second_run_noop(self):
        rest = FakeRest()
        state, _ = PlanApplyTest._apply_static(rest, {})
        pages = [ch for _, ch in ds.iter_channels(LAYOUT) if ch.get("pages")]
        self.assertTrue(pages)
        for ch in pages:
            for mid in state["messages"][f"{ch['key']}/pages"]["ids"]:
                msg = rest.messages[mid]
                self.assertLessEqual(len(msg["content"]), 2000)
                self.assertEqual(ds.SUPPRESS_EMBEDS, msg["flags"])
        again, _, _ = ds.plan(LAYOUT, rest.guild(), state, LINKS, with_posts=True)
        self.assertEqual([], [a for a in again if a["op"] == "pages.sync"])

    def test_pages_edit_in_place_and_drop_extra(self):
        rest = FakeRest()
        state, _ = PlanApplyTest._apply_static(rest, {})
        key = "rules/pages"
        ids = list(state["messages"][key]["ids"])
        state["messages"][key]["hashes"][0] = "старый"
        extra = rest.call("POST", "/channels/x/messages", {"content": "лишнее"})["id"]
        state["messages"][key]["ids"].append(extra)
        state["messages"][key]["hashes"].append("x")
        actions, rids, cids = ds.plan(LAYOUT, rest.guild(), state, LINKS, with_posts=True)
        sync = next(a for a in actions if a["op"] == "pages.sync" and a["key"] == key)
        self.assertIn("правок 1", sync["desc"])
        self.assertIn("удалить 1", sync["desc"])
        rest.calls.clear()
        state = ds.apply(rest, rest.gid, LAYOUT, actions, state, rids, cids, log=lambda *_: None, links=LINKS)
        self.assertEqual(ids, state["messages"][key]["ids"])
        self.assertNotIn(extra, rest.messages)
        self.assertFalse(any(m == "POST" and "/messages" in p for m, p in rest.calls))

    def test_replace_old_only_flagged_channels_and_not_bot(self):
        rest = FakeRest()
        state, _ = PlanApplyTest._apply_static(rest, {})
        g = rest.guild()
        rules = next(c for c in g["channels"] if c["name"] == "📜・правила")
        general = next(c for c in g["channels"] if c["name"] == "💬・общий")
        mine = state["messages"]["rules/pages"]["ids"][0]
        rest.history[rules["id"]] = [{"id": "h1", "author": {"id": "u1"}}, {"id": "h2", "author": {"id": "bot"}},
                                     {"id": mine, "author": {"id": "u1"}}]
        rest.history[general["id"]] = [{"id": "g1", "author": {"id": "u1"}}]  # общий чат не трогаем никогда
        _, _, cids = ds.plan(LAYOUT, g, state, LINKS, with_posts=True)
        acts = ds.plan_replace_old(LAYOUT, rest, cids, state, "bot")
        self.assertEqual([["h1"]], [a["ids"] for a in acts])


class RulesTest(unittest.TestCase):
    def test_self_assign_only_notify(self):
        keys = community_rules.self_assign_keys(LAYOUT)
        self.assertIn("notify_news", keys)
        self.assertFalse(keys & {"admin", "moderator", "player", "creator", "founder"})

    def test_level_tier_highest_only_and_founder(self):
        self.assertEqual({"level_veteran", "founder"}, community_rules.earned_keys(LAYOUT, {"level": 20, "founder": True}))
        self.assertEqual(set(), community_rules.earned_keys(LAYOUT, {"level": 2}))
        add, remove = community_rules.role_changes(LAYOUT, {"level": 31}, {"level_veteran", "notify_news"})
        self.assertEqual({"level_legend"}, add)
        self.assertEqual({"level_veteran"}, remove)  # подписки не трогаем

    def test_squad_names(self):
        self.assertEqual("Отряд 1", community_rules.next_squad_name(["🔊 Лобби"]))
        self.assertEqual("Отряд 2", community_rules.next_squad_name(["Отряд 1", "Отряд 3"]))
        self.assertTrue(community_rules.is_squad_room("Отряд 12"))
        self.assertFalse(community_rules.is_squad_room("Отряд Альфа"))


class CountdownTest(unittest.TestCase):
    AT = datetime(2027, 1, 20, 19, 0, tzinfo=lc.MSK)

    def test_parse(self):
        self.assertEqual(self.AT, lc.parse_at("2027-01-20T19:00"))
        self.assertEqual(self.AT, lc.parse_at("2027-01-20T16:00+00:00"))
        self.assertIsNone(lc.parse_at(""))
        self.assertIsNone(lc.parse_at("завтра"))

    def test_all_milestones_have_texts(self):
        self.assertEqual(set(lc.MILESTONES), set(lc.load_posts()))

    def test_due_only_latest_fresh(self):
        self.assertEqual((None, []), lc.due(self.AT, self.AT - timedelta(days=20), set()))
        key, skipped = lc.due(self.AT, self.AT - timedelta(days=3) + timedelta(hours=1), set())
        self.assertEqual("d3", key)
        self.assertEqual(["d14", "d7"], skipped)  # проспали — старое не шлём
        key, skipped = lc.due(self.AT, self.AT - timedelta(days=3) + timedelta(hours=20), {"d14", "d7"})
        self.assertIsNone(key)  # d3 протухла
        self.assertEqual(["d3"], skipped)

    def test_fill_drops_lines_without_links(self):
        post = lc.fill(lc.load_posts()["d7"], self.AT, {"launcherUrl": "https://l.example"})
        self.assertIn("20 января", post["body"])
        self.assertIn("https://l.example", post["body"])
        self.assertNotIn("{botUrl}", post["body"])
        self.assertNotIn("Telegram-боте:", post["body"])

    def test_tick_once_and_reset_on_new_date(self):
        with tempfile.TemporaryDirectory() as d:
            st = Path(d) / "s.json"
            sent = []

            async def send(p):
                sent.append(p["title"])

            now = self.AT - timedelta(minutes=30)
            run = lambda at, n: asyncio.run(lc.tick("tg", at, send, links=LINKS, now=n, state_path=st))
            self.assertEqual("h1", run(self.AT, now))
            self.assertIsNone(run(self.AT, now + timedelta(minutes=1)))
            self.assertEqual(1, len(sent))
            later = self.AT + timedelta(days=7)
            self.assertIsNone(run(later, now))  # перенесли на неделю — до новой вехи ещё далеко
            self.assertEqual("d7", run(later, later - timedelta(days=7) + timedelta(minutes=5)))


class TelegramTest(unittest.TestCase):
    def test_menu_commands_valid(self):
        for c, d in tg_commands.COMMANDS:
            self.assertRegex(c, r"^[a-z0-9_]{1,32}$")
            self.assertTrue(3 <= len(d) <= 256)

    def test_seeding_texts(self):
        self.assertIn("не хватает <b>2 игрока</b>", tg_commands.format_seeding(
            {"available": True, "online": 4, "goal": {"kind": "MICRO", "need": 2, "target": 6}}))
        self.assertIn("выключено", tg_commands.format_seeding({"available": False}))
        self.assertIn("Идёт бой", tg_commands.format_seeding({"available": True, "online": 9,
                                                              "match": {"map": "gorod", "mode": "micro", "players": 8}}))
        self.assertEqual(tg_commands.DOWN, tg_commands.format_seeding(None))

    def test_online_escapes_and_modes(self):
        t = tg_commands.format_online({"online": 3, "servers": [{"name": "<lobby>", "online": 1},
                                                                {"name": "match_01", "online": 2, "map": "m", "mode": "aas"}]})
        self.assertIn("&lt;lobby&gt;", t)
        self.assertIn("Наступление", t)
        self.assertIn("1 игрок", t)

    def test_profile_and_quests(self):
        p = tg_commands.format_profile({"nickname": "Ivan", "level": 7, "levelProgress": 0.5, "founder": True,
                                        "matches": 3, "quests": [{"kind": "revives", "target": 10, "progress": 4}]})
        self.assertIn("Уровень 7 (50%", p)
        self.assertIn("Основатель", p)
        self.assertIn("4/10", p)
        self.assertIn("Игрок не найден", tg_commands.format_profile(None))
        hidden = tg_commands.format_profile({"nickname": "Ivan", "level": 7, "hidden": True})
        self.assertIn("скрыл", hidden)
        self.assertNotIn("Боёв", hidden)
        q = tg_commands.format_quests({"quests": [{"kind": "kills", "target": 30, "rewardXp": 500, "rewardCoins": 50}]})
        self.assertIn("Убить 30 врагов", q)

    def test_links_only_http(self):
        t = tg_commands.format_links({"launcherUrl": "https://l", "botUrl": "", "discordUrl": "javascript:x"}, "https://s")
        self.assertIn("https://l", t)
        self.assertNotIn("javascript", t)
        self.assertNotIn("Регистрация", t)

    def test_nick_arg(self):
        self.assertIsNone(tg_commands.nick_arg([]))
        self.assertEqual("Ivan_1", tg_commands.nick_arg(["@Ivan_1"]))
        self.assertEqual("", tg_commands.nick_arg(["../admin"]))


class ChatGuardTest(unittest.TestCase):
    def test_newbie_links_deleted(self):
        now = 1_000_000
        self.assertTrue(tg_chat_guard.should_delete("заходи t.me/spam", [], now - 60, now))
        self.assertTrue(tg_chat_guard.should_delete("смотри", ["text_link"], now - 60, now))
        self.assertFalse(tg_chat_guard.should_delete("привет", [], now - 60, now))
        self.assertFalse(tg_chat_guard.should_delete("https://x", [], now - 25 * 3600, now))  # уже не новичок
        self.assertFalse(tg_chat_guard.should_delete("https://x", [], None, now))  # был до бота
        self.assertFalse(tg_chat_guard.should_delete("https://x", [], now - 60, now, is_admin=True))

    def test_join_state_and_welcome(self):
        with tempfile.TemporaryDirectory() as d:
            st = Path(d) / "c.json"
            tg_chat_guard.remember_join(-100, 42, now=1000, path=st)
            self.assertEqual(1000, tg_chat_guard.joined_at(-100, 42, path=st))
            tg_chat_guard.remember_join(-100, 43, now=1000 + 3 * 86400, path=st)
            self.assertIsNone(tg_chat_guard.joined_at(-100, 42, path=st))  # старое чистится
        self.assertIn("https://t.me/pwp_bot", tg_chat_guard.welcome_text("Аня", LINKS))
        self.assertNotIn("{botUrl}", tg_chat_guard.welcome_text("Аня", {}))


class StartSourcesTest(unittest.TestCase):
    def test_first_tag_counts_once(self):
        with tempfile.TemporaryDirectory() as d:
            st = Path(d) / "s.json"
            self.assertTrue(start_sources.record(1, "tiktok", path=st))
            self.assertFalse(start_sources.record(1, "yt", path=st))  # уже пришёл — первая метка остаётся
            self.assertTrue(start_sources.record(2, "TikTok", path=st))
            self.assertFalse(start_sources.record(3, "../x", path=st))
            self.assertFalse(start_sources.record(4, "", path=st))
            self.assertEqual({"tiktok": 2}, start_sources.summary(st))


class NewsLookTest(unittest.TestCase):
    N = {"id": 1, "title": "Обновление 2.5", "tag": "update", "createdAt": 1,
         "body": "Главное — новая карта.\n\nЧто нового:\n- карта\n- броня\nИсправлено:\n- вылет\n\nОбычная строка: с текстом дальше"}

    def test_headings_same_rule_as_site(self):
        kinds = [k for k, _ in news_feed.body_blocks(self.N["body"])]
        self.assertEqual(["p", "", "h", "li", "li", "h", "li", "", "p"], kinds)

    def test_telegram_bold_headings_and_photo(self):
        t = news_feed.format_telegram(self.N)
        self.assertIn("<b>Что нового:</b>", t)
        self.assertIn("• карта", t)
        n = dict(self.N, imageUrl="https://x/i.png")
        url, caption = news_feed.telegram_photo(n)
        self.assertEqual("https://x/i.png", url)
        self.assertNotIn("Читать на сайте", caption)
        self.assertIsNone(news_feed.telegram_photo(dict(n, body="я" * 2000)))  # длинная — обычным сообщением
        self.assertIsNone(news_feed.telegram_photo(self.N))

    def test_cut_never_breaks_tags(self):
        n = dict(self.N, body=("Что нового:\n- " + "a & b " * 50 + "\n") * 40)
        t = news_feed.format_telegram(n)
        self.assertLessEqual(len(t), news_feed.TG_LIMIT)
        self.assertEqual(t.count("<b>"), t.count("</b>"))
        self.assertNotRegex(t, r"&[a-z]*…")

    def test_discord_bold_heading(self):
        self.assertIn("**Исправлено:**", news_feed.format_discord(self.N)["description"])

    def test_buttons_and_ping(self):
        self.assertEqual([("📰 Читать на сайте", "https://s/#news"), ("🎮 Играть", "https://l")],
                         news_feed.buttons("https://s/", {"launcherUrl": "https://l"}))
        self.assertEqual([], news_feed.buttons("", {"launcherUrl": "ftp://x"}))
        self.assertEqual("<@&5>", news_feed.discord_ping("update", {"notify_updates": 5}))
        self.assertEqual("<@&4>", news_feed.discord_ping("maintenance", {"notify_news": 4}))
        self.assertEqual("", news_feed.discord_ping("event", {}))

    def test_ping_keys_exist_in_layout(self):
        keys = {r["key"] for r in LAYOUT["roles"]}
        self.assertTrue(set(news_feed.PING_ROLE_KEYS.values()) <= keys)


class DiscordLinkTest(unittest.TestCase):
    def test_pasted_command_and_text(self):
        import discord_link as dl
        for t in ("/link 123456", "link 123456", "!link 123456", " Линк: 123456 ", "привязать 123456", "/ link 123456"):
            self.assertEqual("123456", dl.parse_code(t), t)

    def test_bare_code_only_in_dm(self):
        import discord_link as dl
        self.assertEqual("654321", dl.parse_code("654321", direct=True))
        self.assertIsNone(dl.parse_code("654321"))  # в общем канале цифры — обычный разговор

    def test_not_a_link(self):
        import discord_link as dl
        for t in ("", None, "link 12345", "link 1234567", "кинь link 123456", "ссылка на link pls"):
            self.assertIsNone(dl.parse_code(t), t)
        self.assertTrue(dl.looks_like_link("/link abc"))
        self.assertFalse(dl.looks_like_link("линкор потонул"))
        self.assertFalse(dl.looks_like_link("привет"))


if __name__ == "__main__":
    unittest.main()
