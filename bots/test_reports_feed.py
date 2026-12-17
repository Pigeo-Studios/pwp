"""Тесты ленты «Баг или идея»: длинный текст влезает в лимит Discord/Telegram. Запуск: py -m pytest bots/test_reports_feed.py"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import reports_feed  # noqa: E402


def item(text):
    return {"id": 7, "kind": "idea", "name": "Steve", "server": "match_01", "map": "gorodok", "mode": "aas",
            "pos": "1 64 2 overworld", "versions": "pwpcore 1.0", "text": text, "hasLog": True}


class FormatFeedbackTest(unittest.TestCase):
    def test_short_text_whole(self):
        out = reports_feed.format_feedback(item("Добавить ночной режим карты"))
        self.assertIn("«Добавить ночной режим карты»", out)
        self.assertNotIn("полностью", out)

    def test_contact_and_answer_hint(self):
        out = reports_feed.format_feedback(dict(item("Пропал звук рации"), contact="tg:steve_pwp"))
        self.assertIn("Связь: Telegram @", out)
        self.assertIn("Ответить: в игре F6", out)
        self.assertNotIn("Связь", reports_feed.format_feedback(item("Без связи")))

    def test_long_text_fits_discord(self):
        out = reports_feed.format_feedback(item("я" * 2000))
        self.assertLessEqual(len(out), reports_feed.DISCORD_LIMIT)
        self.assertIn("полностью: /api/v1/admin/feedback/7", out)
        self.assertTrue(out.endswith("/api/v1/admin/feedback/7"))

    def test_long_text_fits_telegram_html(self):
        out = reports_feed.format_feedback(item("<&>" * 700), html=True)
        self.assertLessEqual(len(out), reports_feed.TELEGRAM_LIMIT)
        self.assertNotIn("<&", out)
        # экранирование не разорвано посередине
        body = out.split("«", 1)[1].split("…", 1)[0]
        self.assertTrue(body.endswith("&gt;") or body.endswith("&lt;") or body.endswith("&amp;"))

    def test_2000_fits_telegram_whole(self):
        out = reports_feed.format_feedback(item("я" * 2000), html=True)
        self.assertIn("я" * 2000, out)



class EscapeTest(unittest.TestCase):
    def test_discord_markdown_and_links_literal(self):
        out = reports_feed.discord_escape("[a](http://x) _i_ *b* ~s~ |p| >q #h `c` \\ @everyone")
        self.assertEqual("\\[a\\]\\(http://x\\) \\_i\\_ \\*b\\* \\~s\\~ \\|p\\| \\>q \\#h \\`c\\` \\\\ @\u200beveryone", out)

    def test_html_mode_unchanged(self):
        self.assertEqual("&lt;b&gt; [a](x)", reports_feed._esc("<b> [a](x)", True))


class HelpRequestText(unittest.TestCase):
    def test_help_has_no_target(self):
        r = {"id": 3, "kind": "help", "reporter": "Kate", "server": "lobby", "details": "застряла", "reason": "help"}
        out = reports_feed.format_text(r)
        self.assertIn("Зовут админа #3", out)
        self.assertIn("застряла", out)
        self.assertNotIn("Жалоба", out)

if __name__ == "__main__":
    unittest.main()
