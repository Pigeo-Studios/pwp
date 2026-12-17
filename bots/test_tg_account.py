"""Тесты аккаунта в Telegram-боте (вариант A, docs/TG_BOT_UX.md) — без сети и без живого бота.

py -3 -m unittest test_tg_account
"""
import json
import tempfile
import unittest
from pathlib import Path

import tg_commands
import tg_profile
from auth_handlers import cards, rules, subs
from auth_handlers import session as sess
from auth_handlers.screens.base import as_rows, markup


def all_buttons(card):
    return [b for row in card[1] for b in row]


def callbacks(card):
    return [d for _, d in all_buttons(card) if not d.startswith(("http", cards.COPY))]


class RulesTest(unittest.TestCase):
    def test_nick_like_core(self):
        self.assertIsNone(rules.nick_error("Ivan_Medic"))
        self.assertIsNone(rules.nick_error("a234567890123456"))
        self.assertEqual("nick_length", rules.nick_error("ab"))
        self.assertEqual("nick_length", rules.nick_error("a2345678901234567"))  # 17 — Minecraft не примет
        self.assertEqual("nick_chars", rules.nick_error("Иван"))
        self.assertEqual("nick_chars", rules.nick_error("ivan medic"))
        self.assertEqual("nick_required", rules.nick_error(""))

    def test_password(self):
        self.assertIsNone(rules.password_error("korova123", "Ivan"))
        self.assertEqual("password_short", rules.password_error("1234567", "Ivan"))
        self.assertEqual("password_short", rules.password_error("        ", "Ivan"))
        self.assertEqual("password_is_nick", rules.password_error("IVAN_MEDIC", "Ivan_Medic"))
        self.assertEqual("password_long", rules.password_error("x" * 65))

    def test_generated_password(self):
        seen = set()
        for _ in range(50):
            pw = rules.generate_password()
            seen.add(pw)
            self.assertEqual(12, len(pw))
            self.assertIsNone(rules.password_error(pw, "nick"))
            self.assertFalse(set(pw) & set("0O1lI"), pw)  # без похожих символов
        self.assertEqual(50, len(seen))

    def test_suggest_nick(self):
        self.assertEqual("ivan_medic", rules.suggest_nick("@ivan_medic"))
        self.assertIsNone(rules.suggest_nick("a_very_long_telegram_name"))
        self.assertIsNone(rules.suggest_nick(None))

    def test_errors_in_russian(self):
        self.assertIn("занят", rules.translate_error("login already taken"))
        self.assertIn("Неверный", rules.translate_error("invalid login or password"))
        self.assertIn("подождите", rules.translate_error("Rate limit exceeded"))
        self.assertIn("не отвечает", rules.translate_error("unavailable: ConnectError"))
        unknown = rules.translate_error("NullPointerException in foo")
        self.assertNotIn("Null", unknown)
        for code in ("nick_length", "nick_chars", "password_short", "password_is_nick", "password_mismatch"):
            self.assertNotEqual(unknown, rules.translate_error(code), code)


class CardsTest(unittest.TestCase):
    LINKS = {"launcherUrl": "https://dl.example/launcher", "discordUrl": "https://discord.gg/x",
             "telegramUrl": "https://t.me/chan", "botUrl": ""}

    def test_callback_data_fits_telegram(self):
        """callback_data в Telegram — до 64 байт; у каждой карточки."""
        cs = [cards.welcome("🟢 x"), cards.reg_nick("a234567890123456"), cards.reg_password("n"),
              cards.own_password(), cards.reg_done("Nick", self.LINKS, "https://site"), cards.menu("n", is_admin=True),
              cards.play("n", self.LINKS), cards.access(True), cards.access(False), cards.new_password(True),
              cards.password_changed(True, True), cards.notify({"seeding": True}), cards.legacy_login("x"),
              cards.password_message("n", "p"), cards.profile("t", "n", "https://s")]
        for c in cs:
            for d in callbacks(c):
                self.assertLessEqual(len(d.encode()), 64, d)

    def test_welcome_is_not_a_privacy_wall(self):
        text, rows = cards.welcome("🟢 Сейчас в игре: 3")
        self.assertIn("Squad в Minecraft", text)
        self.assertIn("Сейчас в игре: 3", text)
        self.assertEqual(("📝 Создать аккаунт", cards.CREATE), rows[0][0])
        self.assertIn(cards.PRIVACY, callbacks((text, rows)))
        self.assertIn(cards.LINKS, callbacks((text, rows)))

    def test_nick_step(self):
        text, rows = cards.reg_nick("ivan_medic")
        self.assertIn("16", text)
        self.assertIn("reg:take:ivan_medic", callbacks((text, rows)))
        text, _ = cards.reg_nick(error="Ник <b>", nick="x")
        self.assertIn("Ник &lt;b&gt;", text)  # ввод игрока экранирован

    def test_done_card_links_directly(self):
        card = cards.reg_done("Ivan", self.LINKS, "https://site", notify_on=False, generated=True)
        self.assertEqual(("📥 Скачать лаунчер", "https://dl.example/launcher"), card[1][0][0])
        self.assertIn("ниже", card[0])  # пароль — отдельным сообщением
        self.assertNotIn("‖", card[0])
        urls = [d for _, d in all_buttons(card) if d.startswith("http")]
        self.assertIn("https://discord.gg/x", urls)
        self.assertIn("https://site", urls)
        # без ссылок core — лаунчер всё равно есть (последний релиз)
        self.assertEqual(cards.REPO_LATEST, cards.reg_done("Ivan", None)[1][0][0][1])

    def test_password_message_copy_and_delete(self):
        text, rows = cards.password_message("Ivan", "Ab3<x")
        self.assertIn("<code>Ab3&lt;x</code>", text)
        self.assertNotIn("tg-spoiler", text)  # спойлер съедает тап — код не копируется
        self.assertEqual([("📋 Логин", "copy:Ivan"), ("📋 Пароль", "copy:Ab3<x")], rows[0])
        self.assertEqual(cards.PW_DELETE, rows[1][0][1])
        buttons = as_rows(rows)
        self.assertEqual("Ab3<x", buttons[0][1].copy_text.text)
        self.assertIsNone(buttons[0][1].callback_data)

    def test_menu_admin_row(self):
        self.assertNotIn(cards.ADMIN, callbacks(cards.menu("n")))
        self.assertIn(cards.ADMIN, callbacks(cards.menu("n", is_admin=True)))

    def test_menu_switch_row_only_with_several_accounts(self):
        # альты владельца/админа на одном Telegram (core TelegramShare): кнопка смены — только когда есть на что
        self.assertNotIn(cards.SWITCH, callbacks(cards.menu("Pigeo")))
        self.assertIn(cards.SWITCH, callbacks(cards.menu("Pigeo", switch_to="AnquineNFT")))

    def test_next_account_cycles(self):
        from auth_handlers import bot
        s = sess.UserSession(1)
        s.uuid = "a"
        self.assertIsNone(bot.next_account(s))
        s.accounts = [{"uuid": "a", "nickname": "Pigeo"}, {"uuid": "b", "nickname": "AnquineNFT"}]
        self.assertEqual("b", bot.next_account(s)["uuid"])
        s.uuid = "b"
        self.assertEqual("a", bot.next_account(s)["uuid"])

    def test_picked_account_survives_restart(self):
        s = sess.UserSession(1)
        s.picked_uuid = "b"
        r = sess.UserSession(1)
        r.restore(s.to_json())
        self.assertEqual("b", r.picked_uuid)

    def test_access_has_no_logout(self):
        cb = callbacks(cards.access(False))
        self.assertIn("acc:newpass", cb)
        self.assertIn("acc:stolen", cb)
        self.assertFalse([c for c in cb if "logout" in c or "unlink" in c])

    def test_profile_summary(self):
        p = {"level": 7, "levelProgress": 0.4, "quests": [{"done": True}, {"done": False}, {"done": True}]}
        self.assertEqual("⭐ 7 ур. (40%) · 🎯 задания 2 из 3", cards.profile_summary(p))
        self.assertEqual("", cards.profile_summary(None))

    def test_online_line(self):
        self.assertIsNone(cards.online_line(None))
        self.assertIn("выключены", cards.online_line({"online": 0, "servers": []}))
        line = cards.online_line({"online": 12, "servers": [{"name": "lobby"}, {"map": "Кавказ", "mode": "aas"}]})
        self.assertIn("12", line)
        self.assertIn("Наступление", line)

    def test_private_only_deep_link(self):
        _, rows = cards.private_only("pwp_studiobot", "register")
        self.assertEqual("https://t.me/pwp_studiobot?start=register", rows[0][0][1])

    def test_notify_marks(self):
        text, rows = cards.notify({"seeding": True, "session": False})
        self.assertIn("✅ <b>Сбор на бой", text)
        self.assertIn("notify:toggle:session", callbacks((text, rows)))
        for kind in subs.KINDS:  # у каждого вида подписки — своя кнопка
            self.assertIn(f"notify:toggle:{kind}", callbacks((text, rows)))


class MarkupTest(unittest.TestCase):
    def test_tuples_to_buttons(self):
        rows = as_rows([[("Сайт", "https://x"), ("Меню", "go:home")]])
        self.assertEqual("https://x", rows[0][0].url)
        self.assertEqual("go:home", rows[0][1].callback_data)
        self.assertIsNone(markup([]))
        single = as_rows([("Меню", "go:home")])  # один ряд без обёртки
        self.assertEqual("go:home", single[0][0].callback_data)


class SessionTest(unittest.TestCase):
    def setUp(self):
        sess._reset_for_tests()
        self.dir = tempfile.TemporaryDirectory()
        self.path = Path(self.dir.name) / "s.json"

    def tearDown(self):
        sess._reset_for_tests()
        self.dir.cleanup()

    def test_password_never_saved_and_step_survives_restart(self):
        s = sess.get_session(1, self.path)
        s.state, s.reg_nick, s.pass_first, s.panel_id = sess.State.REG_REPEAT, "Ivan", "secret123", 77
        sess.touch(s)
        sess.save(self.path)
        raw = self.path.read_text(encoding="utf-8")
        self.assertNotIn("secret123", raw)
        sess._reset_for_tests()
        s2 = sess.get_session(1, self.path)
        self.assertEqual(sess.State.REG_OWN, s2.state)  # «повторите» без первого ввода — назад к «напишите»
        self.assertEqual("Ivan", s2.reg_nick)
        self.assertEqual(77, s2.panel_id)

    def test_lost_nick_restarts_registration(self):
        s = sess.UserSession(2)
        s.restore({"state": "reg_pass", "reg_nick": ""})
        self.assertEqual(sess.State.REG_NICK, s.state)
        s.restore({"state": "нет такого"})
        self.assertEqual(sess.State.MAIN, s.state)

    def test_old_steps_forgotten(self):
        self.path.write_text(json.dumps({"3": {"state": "reg_nick", "updated": 1}}), encoding="utf-8")
        self.assertEqual(sess.State.MAIN, sess.get_session(3, self.path).state)


class SubsTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.path = Path(self.dir.name) / "n.json"

    def tearDown(self):
        self.dir.cleanup()

    def test_old_list_format_is_session(self):
        self.path.write_text("[5, 6]", encoding="utf-8")
        self.assertEqual([5, 6], subs.subscribers("session", self.path))
        self.assertEqual({"seeding": False, "session": True, "news": False, "match": False}, subs.of(5, self.path))

    def test_toggle_and_unsubscribe(self):
        self.assertTrue(subs.toggle(7, "seeding", self.path))
        self.assertTrue(subs.toggle(7, "session", self.path))
        self.assertFalse(subs.toggle(7, "session", self.path))
        subs.unsubscribe(7, self.path)
        self.assertFalse(any(subs.of(7, self.path).values()))

    def test_seeding_not_more_than_every_3h(self):
        subs.toggle(8, "seeding", self.path)
        self.assertEqual([8], subs.seeding_due(1000, self.path))
        self.assertEqual([], subs.seeding_due(1000 + 3600, self.path))
        self.assertEqual([8], subs.seeding_due(1000 + subs.SEEDING_GAP_S, self.path))

    def test_match_started_and_gap(self):
        self.assertTrue(subs.match_started({"match": None}, {"match": {"map": "Такмачка"}}))
        self.assertFalse(subs.match_started({"match": {"map": "A"}}, {"match": {"map": "A"}}))
        self.assertFalse(subs.match_started(None, {"match": {}}))
        self.assertEqual([], subs.match_due(10_000, self.path))  # подписчиков нет — отметку не ставим
        subs.toggle(9, "match", self.path)
        self.assertEqual([9], subs.match_due(10_000, self.path))
        self.assertEqual([], subs.match_due(10_000 + 60, self.path))
        self.assertEqual([9], subs.match_due(10_000 + subs.MATCH_GAP_S, self.path))

    def test_quiet_hours_msk(self):
        # 20:00 UTC = 23:00 МСК — тихо; 07:00 UTC = 10:00 МСК — уже со звуком; 06:59 UTC — тихо
        day = 86400 * 20000
        self.assertTrue(subs.quiet(day + 20 * 3600))
        self.assertFalse(subs.quiet(day + 7 * 3600))
        self.assertTrue(subs.quiet(day + 7 * 3600 - 60))
        self.assertFalse(subs.quiet(day + 12 * 3600))


class ProfileAndHelpTest(unittest.TestCase):
    def test_plan_valid(self):
        calls, errors = tg_profile.plan()
        self.assertEqual([], errors)
        methods = [m for m, _ in calls]
        self.assertIn("setMyDescription", methods)
        self.assertIn("setMyShortDescription", methods)
        scopes = [p.get("scope", {}).get("type") for m, p in calls if m == "setMyCommands"]
        self.assertEqual(["all_private_chats", "all_group_chats", None], scopes)

    def test_plan_catches_long_text(self):
        _, errors = tg_profile.plan({"description": "x" * 600, "short": "ok"})
        self.assertTrue(any("512" in e for e in errors))

    def test_group_menu_has_no_account(self):
        group = {c for c, _ in tg_commands.GROUP_COMMANDS}
        self.assertFalse(group & {"start", "password", "notify", "register", "login"})
        self.assertIn("/password", tg_commands.help_text(True))
        self.assertNotIn("/password", tg_commands.help_text(False))


if __name__ == "__main__":
    unittest.main()
