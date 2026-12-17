"""Тесты рассылки событий турниров — на заглушках, без сети: py -3 -m unittest test_tournament_feed (из папки bots)."""
import asyncio
import tempfile
import unittest
from pathlib import Path

import news_feed
import tournament_feed


def ev(eid, kind, text=""):
    return {"id": eid, "tournamentId": 7, "title": "Кубок", "kind": kind, "text": text, "at": 0}


class FakeApi:
    def __init__(self, events):
        self.events = events
        self.fail = False

    async def __call__(self, path):
        if self.fail:
            return None
        after = int(path.split("after=")[1])
        return {"success": True, "data": [e for e in self.events if e["id"] > after][: tournament_feed.PAGE]}


class TickTest(unittest.TestCase):
    def run_tick(self, api, state_path):
        sent = []

        async def send(e):
            sent.append(e["id"])

        n = asyncio.run(tournament_feed.tick("tg", api, send, state_path))
        return n, sent

    def test_first_run_remembers_then_sends_new_important(self):
        with tempfile.TemporaryDirectory() as d:
            st = Path(d) / "s.json"
            api = FakeApi([ev(1, "created"), ev(2, "registration")])
            self.assertEqual((0, []), self.run_tick(api, st))
            api.events += [ev(3, "team", "WOLF"), ev(4, "live", "WOLF — RAVN"), ev(5, "finished", "WOLF")]
            self.assertEqual((2, [4, 5]), self.run_tick(api, st))
            self.assertEqual((0, []), self.run_tick(api, st))

    def test_stuck_event_skipped_after_max_fails(self):
        with tempfile.TemporaryDirectory() as d:
            st = Path(d) / "s.json"
            api = FakeApi([ev(1, "registration")])
            self.run_tick(api, st)
            api.events += [ev(2, "running"), ev(3, "finished", "WOLF")]
            sent = []

            async def send(e):
                if e["id"] == 2:
                    raise RuntimeError("отвергнуто")
                sent.append(e["id"])

            old = news_feed.MIN_FAIL_SECONDS
            news_feed.MIN_FAIL_SECONDS = 0
            try:
                for _ in range(news_feed.MAX_SEND_FAILS - 1):
                    with self.assertRaises(RuntimeError):
                        asyncio.run(tournament_feed.tick("tg", api, send, st))
                self.assertEqual(1, asyncio.run(tournament_feed.tick("tg", api, send, st)))
                self.assertEqual([3], sent)
            finally:
                news_feed.MIN_FAIL_SECONDS = old

    def test_core_down_keeps_state(self):
        with tempfile.TemporaryDirectory() as d:
            st = Path(d) / "s.json"
            api = FakeApi([ev(1, "registration")])
            self.run_tick(api, st)
            api.events.append(ev(2, "running"))
            api.fail = True
            self.assertEqual((0, []), self.run_tick(api, st))
            api.fail = False
            self.assertEqual((1, [2]), self.run_tick(api, st))


class FormatTest(unittest.TestCase):
    def test_text_and_link(self):
        t = tournament_feed.format_telegram(ev(1, "result", "WOLF > <RAVN>"), "https://pwp.example/")
        self.assertIn("WOLF &gt; &lt;RAVN&gt;", t)
        self.assertIn("https://pwp.example/#tournaments/7", t)
        self.assertIsNone(tournament_feed.line(ev(1, "team", "x")))
        d = tournament_feed.format_discord(ev(1, "finished", "WOLF"), "")
        self.assertIn("WOLF", d["description"])
        self.assertNotIn("url", d)


if __name__ == "__main__":
    unittest.main()
