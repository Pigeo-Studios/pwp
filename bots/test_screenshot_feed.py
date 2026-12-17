"""Тесты ленты кадров экрана → Discord. Запуск из bots/: py -3 -m unittest test_screenshot_feed"""
import asyncio
import os
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import screenshot_feed  # noqa: E402


def shot(i, **kw):
    return dict({"id": i, "player_uuid": "u-1", "nickname": "Steve_x", "width": 1920, "height": 1080,
                 "created_at": "2026-12-13 12:00:00.0", "requested_by": "Admin", "reason": "модератор: проверка"}, **kw)


class PollTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.old = screenshot_feed.STATE
        screenshot_feed.STATE = Path(self.tmp.name) / "state.json"

    def tearDown(self):
        screenshot_feed.STATE = self.old
        self.tmp.cleanup()

    def poll(self, items, ok=True):
        async def api_get(path):
            self.assertTrue(path.startswith("/api/v1/admin/anticheat/screenshots"))
            return {"success": ok, "data": items}
        return asyncio.run(screenshot_feed.poll_new("discord", api_get))

    def test_first_run_remembers_only(self):
        self.assertEqual([], self.poll([shot(5), shot(4)]))
        self.assertEqual([], self.poll([shot(5), shot(4)]))

    def test_new_ones_oldest_first(self):
        self.poll([shot(3)])
        got = self.poll([shot(6), shot(5), shot(4), shot(3)])
        self.assertEqual([4, 5, 6], [r["id"] for r in got])
        self.assertEqual([], self.poll([shot(6), shot(5)]))

    def test_empty_first_run_starts_from_zero(self):
        self.assertEqual([], self.poll([]))
        self.assertEqual([1], [r["id"] for r in self.poll([shot(1)])])

    def test_core_error_keeps_cursor(self):
        self.poll([shot(2)])
        self.assertEqual([], self.poll([], ok=False))
        self.assertEqual([3], [r["id"] for r in self.poll([shot(3), shot(2)])])


class FormatTest(unittest.TestCase):
    def test_moderator_request(self):
        out = screenshot_feed.format_text(shot(7), "https://pwp.example")
        self.assertIn("Кадр #7", out)
        self.assertIn("Steve\\_x", out)  # Markdown экранирован
        self.assertIn("Запросил: Admin", out)
        self.assertIn("Причина: модератор: проверка", out)
        self.assertIn("<https://pwp.example/admin/moderation#player/u-1>", out)

    def test_rule_request(self):
        out = screenshot_feed.format_text(shot(8, requested_by="rule:inject.dll", reason="кик: dll"), "")
        self.assertIn("правило античита (inject.dll)", out)
        self.assertNotIn("moderation", out)

    def test_no_mass_ping(self):
        out = screenshot_feed.format_text(shot(9, nickname="@everyone", reason="@here"))
        self.assertNotIn("@everyone", out)
        self.assertNotIn("@here", out)


if __name__ == "__main__":
    unittest.main()
