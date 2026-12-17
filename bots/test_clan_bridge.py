"""Тесты моста чата кланов — на заглушках, без сети: py -3 -m unittest test_clan_bridge (из папки bots)."""
import asyncio
import tempfile
import unittest
from pathlib import Path

import clan_bridge


class FakeApi:
    def __init__(self):
        self.chat = []
        self.history = []
        self.last_chat = 10
        self.last_hist = 5

    async def __call__(self, path):
        q = dict(p.split("=") for p in path.split("?")[1].split("&"))
        ac, ah = int(q["afterChat"]), int(q["afterHistory"])
        if ac < 0 or ah < 0:
            return {"success": True, "data": {"lastChat": self.last_chat, "lastHistory": self.last_hist,
                                              "chat": [], "history": []}}
        chat = [m for m in self.chat if m["id"] > ac]
        hist = [h for h in self.history if h["id"] > ah]
        return {"success": True, "data": {
            "lastChat": chat[-1]["id"] if chat else max(ac, self.last_chat),
            "lastHistory": hist[-1]["id"] if hist else ah,
            "chat": chat, "history": hist}}


class TickTest(unittest.TestCase):
    def run_tick(self, api, channels, st):
        sent = []

        async def send(ch, text):
            sent.append((ch, text))

        asyncio.run(clan_bridge.tick(api, send, channels, st))
        return sent

    def test_first_run_remembers_then_sends_only_linked_clans(self):
        with tempfile.TemporaryDirectory() as d:
            st = Path(d) / "s.json"
            api = FakeApi()
            channels = {1: (111, "ВДВ")}
            self.assertEqual([], self.run_tick(api, channels, st))
            api.chat = [{"id": 11, "clanId": 1, "name": "PIGEO", "text": "го @everyone"},
                        {"id": 12, "clanId": 2, "name": "X", "text": "чужой клан"}]
            api.history = [{"id": 6, "clanId": 1, "kind": "level_up", "actor": "", "target": "", "detail": "3"},
                           {"id": 7, "clanId": 1, "kind": "rename_denied", "actor": "", "target": "", "detail": ""}]
            sent = self.run_tick(api, channels, st)
            self.assertEqual(2, len(sent))
            self.assertEqual(111, sent[0][0])
            self.assertIn("[ВДВ] PIGEO", sent[0][1])
            self.assertNotIn("@everyone", sent[0][1])
            self.assertIn("уровня 3", sent[1][1])
            # повтор — ничего нового
            self.assertEqual([], self.run_tick(api, channels, st))

    def test_send_failure_does_not_block_others(self):
        with tempfile.TemporaryDirectory() as d:
            st = Path(d) / "s.json"
            api = FakeApi()
            channels = {1: (111, "ВДВ"), 2: (222, "RU1")}
            self.run_tick(api, channels, st)
            api.chat = [{"id": 11, "clanId": 1, "name": "A", "text": "раз"},
                        {"id": 12, "clanId": 2, "name": "B", "text": "два"}]
            sent = []

            async def send(ch, text):
                if ch == 111:
                    raise RuntimeError("403 Forbidden")
                sent.append((ch, text))

            self.assertEqual(1, asyncio.run(clan_bridge.tick(api, send, channels, st)))
            self.assertEqual(222, sent[0][0])
            sent.clear()
            # курсор сдвинулся: повтор не шлёт ту же пачку
            self.assertEqual(0, asyncio.run(clan_bridge.tick(api, send, channels, st)))
            self.assertEqual([], sent)

    def test_api_down_keeps_state(self):
        with tempfile.TemporaryDirectory() as d:
            st = Path(d) / "s.json"

            async def down(path):
                return None

            async def send(ch, text):
                raise AssertionError("не должно слать")

            self.assertEqual(0, asyncio.run(clan_bridge.tick(down, send, {}, st)))
            self.assertFalse(st.exists())


class TextTest(unittest.TestCase):
    def test_from_discord_skips_commands_and_empty(self):
        self.assertIsNone(clan_bridge.from_discord("  "))
        self.assertIsNone(clan_bridge.from_discord("/pwp-clan link"))
        self.assertEqual("привет всем", clan_bridge.from_discord("привет\nвсем"))
        self.assertEqual(clan_bridge.MAX_TEXT, len(clan_bridge.from_discord("а" * 500)))

    def test_parse_channels(self):
        by_clan, by_channel = clan_bridge.parse_channels(
            {"success": True, "data": [{"clanId": 3, "tag": "RU1", "channelId": "123456789012"},
                                       {"clanId": "x", "channelId": "1"}]})
        self.assertEqual({3: (123456789012, "RU1")}, by_clan)
        self.assertEqual({123456789012: 3}, by_channel)

    def test_unknown_event_not_sent(self):
        self.assertIsNone(clan_bridge.event_line({"kind": "rename"}))
        self.assertIn("[SPN]", clan_bridge.event_line({"kind": "challenge_won", "target": "SPN", "detail": "+16"}))

    def test_contract_events(self):
        self.assertIn("Подъёмы (PIGEO)", clan_bridge.event_line({"kind": "contract_chosen", "actor": "PIGEO", "detail": "revives"}))
        self.assertIn("сам", clan_bridge.event_line({"kind": "contract_chosen", "detail": "fobs"}))
        self.assertIn("Захваты · золото", clan_bridge.event_line({"kind": "contract_tier", "detail": "captures:gold"}))
        self.assertIn("2 из 5", clan_bridge.event_line({"kind": "prestige_star", "detail": "2"}))

    def test_safe_escapes_markdown_and_links(self):
        t = clan_bridge.safe("[жми](https://evil.example) **b** ~~s~~ ||x|| > q # h @here <@123>")
        self.assertNotIn("[жми](", t)
        self.assertIn("\\[жми\\]\\(https://evil.example\\)", t)
        for raw in ("**", "~~", "||"):
            self.assertNotIn(raw, t)
        self.assertNotIn("@here", t)
        self.assertNotIn("<@123", t)
        # режем по исходному тексту: экранирование не оставляет «\\» без своего знака
        cut = clan_bridge.safe("а" * (clan_bridge.MAX_TEXT - 1) + "*хвост")
        self.assertTrue(cut.endswith("\\*"))

    def test_card(self):
        t = clan_bridge.card_text({"tag": "ВДВ", "name": "Голуби", "level": 3, "elo": 1032, "points": 40,
                                   "memberCount": 12, "online": 4, "recruiting": True})
        self.assertIn("Уровень 3", t)
        self.assertIn("в сети: 4", t)


if __name__ == "__main__":
    unittest.main()
