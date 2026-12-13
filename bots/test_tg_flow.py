"""Сценарии бота целиком на поддельных Telegram и core: регистрация, свой и придуманный пароль, новый пароль,
кнопки старых панелей, подтверждение IP. Без сети и без config.py (подставляется заглушка).

py -3 -m unittest test_tg_flow
"""
import asyncio
import sys
import tempfile
import types
import unittest
from pathlib import Path
from types import SimpleNamespace as NS

if "config" not in sys.modules:  # config.py с токенами в репозитории нет — заглушка без секретов
    sys.modules["config"] = types.SimpleNamespace(ADMIN_IDS=[], SITE_URL="https://site.example",
                                                  CORE_API_URL="http://127.0.0.1:9", CORE_API_KEY="")

from auth_handlers import bot as B  # noqa: E402
from auth_handlers import cards, subs  # noqa: E402
from auth_handlers import session as sess  # noqa: E402


class FakeCore:
    """Минимум core: аккаунты по Telegram, проверка ника, регистрация, новый пароль, подтверждение IP."""

    def __init__(self):
        self.players = {}  # tg -> {nickname, password}
        self.calls = []

    async def get(self, path, params=None, extra_headers=None):
        self.calls.append(("GET", path, params))
        if path.startswith("/api/v1/auth/profile-by-tg"):
            tg = int(path.split("=")[1])
            p = self.players.get(tg)
            return {"success": True, "data": {"uuid": f"u{tg}", "nickname": p["nickname"], "role": "user",
                                              "privacy_accepted": True}} if p else {"success": False,
                                                                                    "error": "player not found"}
        if path == "/api/v1/auth/check-login":
            taken = any(p["nickname"].lower() == params["login"].lower() for p in self.players.values())
            return {"success": True, "data": {"available": not taken}}
        if path.startswith("/api/v1/quests/"):  # свои задания — по ключу бота, не из публичного профиля
            return {"success": True, "data": {"quests": [{"kind": "kills", "target": 30, "progress": 12,
                                                          "rewardXp": 500, "rewardCoins": 50}]}}
        if path.startswith("/api/v1/public/site"):
            return {"success": True, "data": {"launcherUrl": "https://dl.example/l"}}
        if path.startswith("/api/v1/public/"):
            return {"success": False, "error": "nodata"}
        return {"success": False, "error": "unknown"}

    async def post(self, path, data=None, method="POST", extra_headers=None):
        self.calls.append(("POST", path, data))
        if path == "/api/v1/auth/register":
            if data["telegramId"] in self.players:
                return {"success": False, "error": "telegram account already registered"}
            self.players[data["telegramId"]] = {"nickname": data["login"], "password": data["password"]}
            return {"success": True, "data": {"uuid": "x", "login": data["login"]}}
        if path == "/api/v1/auth/tg/set-password":
            self.players[data["telegramId"]]["password"] = data["newPassword"]
            return {"success": True, "data": {}}
        if path == "/api/v1/auth/confirm-ip":
            return {"success": True, "data": "OK"}
        if path == "/api/v1/auth/tg/link":
            if data["code"] != "a" * 32:
                return {"success": False, "error": "invalid or expired code"}
            self.players[data["telegramId"]] = {"nickname": "SiteNick", "password": "x"}
            return {"success": True, "data": {"nickname": "SiteNick"}}
        return {"success": False, "error": "unknown"}


class FakeBot:
    username = "pwp_studiobot"

    def __init__(self):
        self.sent, self.edits, self.deleted = [], [], []
        self.log = []  # тексты в порядке показа
        self._id = 100

    async def send_message(self, chat_id, text, **kw):
        self._id += 1
        self.sent.append((self._id, text, kw.get("reply_markup")))
        self.log.append(text)
        return NS(message_id=self._id)

    async def edit_message_text(self, text, chat_id=None, message_id=None, **kw):
        self.edits.append((message_id, text, kw.get("reply_markup")))
        self.log.append(text)

    async def delete_message(self, chat_id, message_id):
        self.deleted.append(message_id)


def run(coro):
    return asyncio.run(coro)


class FlowTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        sess._reset_for_tests()
        self._saved = (sess.STATE_FILE, subs.FILE, B.api_get, B.api_call)
        sess.STATE_FILE = Path(self.dir.name) / "s.json"
        subs.FILE = Path(self.dir.name) / "n.json"
        self.core = FakeCore()
        B.api_get, B.api_call = self.core.get, self.core.post
        self.bot = FakeBot()
        self.ctx = NS(bot=self.bot, args=[])

    def tearDown(self):
        sess.STATE_FILE, subs.FILE, B.api_get, B.api_call = self._saved
        sess._reset_for_tests()
        self.dir.cleanup()

    # ── действия игрока ──
    def _user(self, uid):
        return NS(id=uid, username="ivan_medic", first_name="Иван")

    def start(self, uid=1, args=None):
        self.ctx.args = args or []
        upd = NS(effective_user=self._user(uid), effective_message=None)
        run(B.handle_command_start(upd, self.ctx))
        return self.seen()

    def click(self, data, uid=1, message_id=None):
        s = sess.get_session(uid)
        answers = []

        async def answer(*a, **k):
            answers.append(a)

        async def edit(text, **k):
            self.bot.edits.append(("q", text, None))
            self.bot.log.append(text)

        async def delete():
            self.bot.deleted.append("q")

        msg = NS(message_id=message_id or s.panel_id, chat=NS(type="private"), delete=delete)
        q = NS(data=data, message=msg, answer=answer, edit_message_text=edit)
        run(B.handle_callback(NS(effective_user=self._user(uid), callback_query=q), self.ctx))
        return self.seen()

    def type(self, text, uid=1):
        deleted = []

        async def delete():
            deleted.append(text)

        async def reply_text(t, **k):
            self.bot.sent.append((0, t, None))
            self.bot.log.append(t)

        m = NS(text=text, delete=delete, reply_text=reply_text)
        run(B.handle_message(NS(effective_user=self._user(uid), message=m, effective_message=m), self.ctx))
        self.assertEqual([text], deleted, "ввод шага удаляется из чата")
        return self.seen()

    def seen(self):
        """Текст последней показанной карточки или сообщения."""
        return self.bot.log[-1] if self.bot.log else ""

    # ── сценарии ──
    def test_registration_own_password(self):
        t = self.start()
        self.assertIn("Squad в Minecraft", t)
        self.assertIn("Создать аккаунт", str(self.bot.sent[-1][2]))
        t = self.click(cards.CREATE)
        self.assertIn("Шаг 1 из 2", t)
        self.assertIn("reg:take:ivan_medic", str(self.bot.edits[-1][2]))
        self.assertIn("латиница", self.type("Иван"))
        self.assertIn("Шаг 2 из 2", self.type("Ivan_Medic"))
        self.assertIn("Напишите пароль", self.click("reg:own"))
        self.assertIn("от 8", self.type("short"))
        self.assertIn("Повторите", self.type("korova123"))
        self.assertIn("не совпали", self.type("korova124"))
        self.type("korova123")
        t = self.type("korova123")
        self.assertIn("Аккаунт Ivan_Medic создан", t)
        reg = [c for c in self.core.calls if c[1] == "/api/v1/auth/register"][-1][2]
        self.assertEqual({"login": "Ivan_Medic", "password": "korova123", "telegramId": 1, "acceptPrivacy": True}, reg)
        self.assertIn("https://dl.example/l", str(self.bot.edits[-1][2]))  # лаунчер — сразу ссылкой
        self.assertFalse(sess.STATE_FILE.exists() and "korova" in sess.STATE_FILE.read_text(encoding="utf-8"))

    def test_registration_generated_password_and_taken_nick(self):
        self.core.players[99] = {"nickname": "Medic", "password": "x"}
        self.start(uid=2)
        self.click(cards.CREATE, uid=2)
        self.assertIn("уже занят", self.type("medic", uid=2))
        self.click("reg:take:ivan_medic", uid=2)
        self.click("reg:gen", uid=2)
        pw = self.core.players[2]["password"]
        msg = self.bot.sent[-1]
        self.assertIn(f"Пароль: <code>{pw}</code>", msg[1])  # отдельным сообщением, без спойлера
        self.assertIn(pw, str(msg[2]))  # кнопка «📋 Пароль» (copy_text)
        self.assertIn(cards.PW_DELETE, str(msg[2]))
        self.click(cards.PW_DELETE, uid=2, message_id=msg[0])
        self.assertIn("q", self.bot.deleted)

    def test_new_password_without_admin(self):
        self.core.players[3] = {"nickname": "Ivan", "password": "old"}
        self.assertIn("Ivan", self.start(uid=3))  # меню игрока
        self.click(cards.ACCESS, uid=3)
        self.click("acc:stolen", uid=3)
        self.click("acc:gen", uid=3)
        call = [c for c in self.core.calls if c[1] == "/api/v1/auth/tg/set-password"][-1][2]
        self.assertTrue(call["revokeSessions"])
        self.assertNotEqual("old", self.core.players[3]["password"])
        self.assertIn("Все лаунчеры вышли", [t for _, t, _ in self.bot.edits][-1])

    def test_old_panel_button_opens_menu(self):
        self.start(uid=4)
        t = self.click("account:profile", uid=4)  # кнопка панели до переделки
        self.assertIn("Создать аккаунт", str(self.bot.edits[-1][2]))
        self.assertTrue(t)

    def test_text_outside_step_is_a_hint_not_a_panel(self):
        self.start(uid=5)
        before = len(self.bot.sent)
        m_deleted = []

        async def delete():
            m_deleted.append(1)

        async def reply_text(t, **k):
            self.bot.sent.append((0, t, None))

        m = NS(text="привет", delete=delete, reply_text=reply_text)
        run(B.handle_message(NS(effective_user=self._user(5), message=m, effective_message=m), self.ctx))
        self.assertEqual(before + 1, len(self.bot.sent))
        self.assertIn("/start", self.bot.sent[-1][1])
        self.assertEqual([], m_deleted)

    def test_ip_confirm_sends_who_pressed(self):
        self.click("ip_confirm_42_allow", uid=6)
        call = [c for c in self.core.calls if c[1] == "/api/v1/auth/confirm-ip"][-1][2]
        self.assertEqual({"confirmId": 42, "action": "allow", "telegramId": 6}, call)

    def test_deep_link_register(self):
        t = self.start(uid=7, args=["register"])
        self.assertIn("Шаг 1 из 2", t)

    def test_deep_link_links_telegram(self):
        t = self.start(uid=8, args=["link_" + "a" * 32])
        self.assertIn("Telegram привязан к аккаунту SiteNick", t)
        call = [c for c in self.core.calls if c[1] == "/api/v1/auth/tg/link"][-1][2]
        self.assertEqual({"code": "a" * 32, "telegramId": 8}, call)
        t = self.start(uid=9, args=["link_" + "b" * 32])
        self.assertIn("Ссылка устарела", t)

    def test_own_quests_come_from_private_route(self):
        s = NS(uuid="u5", nickname="Ivan")
        t = run(B._quests_text(s))
        self.assertIn("ваш прогресс", t)
        self.assertIn(("GET", "/api/v1/quests/u5", None), self.core.calls)
        self.assertIsNone(run(B._my_quests(NS(uuid="", nickname=""))))


if __name__ == "__main__":
    unittest.main()
