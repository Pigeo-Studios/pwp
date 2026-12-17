"""Тесты рассылки новостей ботами — на заглушках, без сети: py -3 -m unittest test_news_feed (из папки bots)."""
import asyncio
import tempfile
import unittest
from pathlib import Path

import news_feed


def item(nid, created, **kw):
    return {"id": nid, "title": f"Новость {nid}", "body": "Текст", "tag": "news", "createdAt": created, **kw}


class PendingTest(unittest.TestCase):
    def test_first_run_sends_nothing_and_remembers(self):
        st = {"since": None, "sent": []}
        self.assertEqual([], news_feed.pending([item(1, 100), item(2, 200)], st, "notifyTg", 1000))
        self.assertEqual(1000, st["since"])
        self.assertEqual({1, 2}, set(st["sent"]))

    def test_new_items_in_order_and_once(self):
        st = {"since": 1000, "sent": [1]}
        todo = news_feed.pending([item(3, 3000), item(2, 2000), item(1, 1500)], st, "notifyTg", 5000)
        self.assertEqual([2, 3], [n["id"] for n in todo])
        news_feed.mark_sent(st, 2)
        self.assertEqual([3], [n["id"] for n in news_feed.pending([item(3, 3000), item(2, 2000)], st, "notifyTg", 5000)])

    def test_old_and_opted_out_skipped(self):
        st = {"since": 1000, "sent": []}
        todo = news_feed.pending([item(1, 500), item(2, 2000, notifyDiscord=False), item(3, 2000)], st, "notifyDiscord", 5000)
        self.assertEqual([3], [n["id"] for n in todo])


class FormatTest(unittest.TestCase):
    def test_body_bullets_and_blank_lines(self):
        self.assertEqual(["Что нового:", "• радио", "• лопата", "", "Конец"],
                         news_feed.body_lines("Что нового:\n- радио\n* лопата\n\n\n\nКонец\n\n"))

    def test_telegram_escapes_and_links(self):
        t = news_feed.format_telegram(item(1, 1, title="<b>патч</b>", body="a & b", imageUrl="https://x/i.png", tag="update"),
                                      "https://pwp.example/")
        self.assertIn("&lt;b&gt;патч&lt;/b&gt;", t)
        self.assertIn("a &amp; b", t)
        self.assertIn('<a href="https://x/i.png">', t)
        self.assertIn("🛠", t)
        self.assertIn('href="https://pwp.example/#news"', t)
        self.assertLessEqual(len(news_feed.format_telegram(item(1, 1, body="я" * 9000))), news_feed.TG_LIMIT)

    def test_telegram_ignores_bad_image(self):
        self.assertNotIn("javascript", news_feed.format_telegram(item(1, 1, imageUrl="javascript:alert(1)")))

    def test_discord_embed(self):
        e = news_feed.format_discord(item(1, 1_700_000_000_000, tag="maintenance", imageUrl="https://x/i.png", body="- раз"))
        self.assertEqual(0xE2594A, e["color"])
        self.assertEqual("• раз", e["description"])
        self.assertEqual("https://x/i.png", e["image"]["url"])
        self.assertTrue(e["timestamp"].startswith("2023-11-14"))
        self.assertNotIn("url", e)


class TickTest(unittest.TestCase):
    def test_send_failure_retries_next_time(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "s.json"
            items = [item(1, 100)]

            async def fetch():
                return items

            asyncio.run(news_feed.tick("tg", fetch, lambda n: None, "notifyTg", now_ms=1000, state_path=path))
            items.append(item(2, 2000))
            fails = {"n": 0}

            async def bad(n):
                fails["n"] += 1
                raise RuntimeError("сеть")

            with self.assertRaises(RuntimeError):
                asyncio.run(news_feed.tick("tg", fetch, bad, "notifyTg", now_ms=3000, state_path=path))
            got = []

            async def ok(n):
                got.append(n["id"])

            self.assertEqual(1, asyncio.run(news_feed.tick("tg", fetch, ok, "notifyTg", now_ms=4000, state_path=path)))
            self.assertEqual([2], got)
            self.assertEqual(0, asyncio.run(news_feed.tick("tg", fetch, ok, "notifyTg", now_ms=5000, state_path=path)))

    def test_stuck_item_skipped_after_max_fails(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "s.json"
            items = []

            async def fetch():
                return items

            asyncio.run(news_feed.tick("ds", fetch, None, "notifyDiscord", now_ms=1000, state_path=path))
            items += [item(2, 2000), item(3, 3000)]
            got = []

            async def send(n):
                if n["id"] == 2:
                    raise RuntimeError("embed отвергнут")
                got.append(n["id"])

            old = news_feed.MIN_FAIL_SECONDS
            news_feed.MIN_FAIL_SECONDS = 0
            try:
                for _ in range(news_feed.MAX_SEND_FAILS - 1):
                    with self.assertRaises(RuntimeError):
                        asyncio.run(news_feed.tick("ds", fetch, send, "notifyDiscord", state_path=path))
                self.assertEqual([], got)  # пока не сдались — очередь стоит, порядок не нарушен
                self.assertEqual(1, asyncio.run(news_feed.tick("ds", fetch, send, "notifyDiscord", state_path=path)))
                self.assertEqual([3], got)
                self.assertEqual(0, asyncio.run(news_feed.tick("ds", fetch, send, "notifyDiscord", state_path=path)))
            finally:
                news_feed.MIN_FAIL_SECONDS = old

    def test_short_outage_does_not_skip(self):
        st = {}
        for _ in range(news_feed.MAX_SEND_FAILS + 2):
            self.assertFalse(news_feed.send_failed(st, 7, "сеть", "новость", now=1000.0))
        self.assertTrue(news_feed.send_failed(st, 7, "сеть", "новость", now=1000.0 + news_feed.MIN_FAIL_SECONDS))
        self.assertNotIn("fails", st)

    def test_core_down_keeps_state(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "s.json"

            async def none():
                return None

            self.assertEqual(0, asyncio.run(news_feed.tick("ds", none, None, "notifyDiscord", state_path=path)))
            self.assertFalse(path.exists())


if __name__ == "__main__":
    unittest.main()
