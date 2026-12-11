"""Напоминания об ивентах (reminders.py) и общие тексты /top, /events и разметка Discord (tg_commands.py)."""
import tempfile
import unittest
from pathlib import Path

import reminders
import tg_commands as t

MIN = 60_000
NOW = 1_800_000_000_000


def item(kind="n", i=3, at=NOW + 60 * MIN, title="Ночной штурм"):
    return {"kind": kind, "id": i, "title": title, "at": at}


class RemindersTest(unittest.TestCase):
    def test_start_arg_and_button(self):
        self.assertEqual(("n", 12), reminders.parse_start("remind_n12"))
        self.assertEqual(("t", 5), reminders.parse_start("REMIND_T5"))
        for bad in ("remind_x1", "remind_n", "remind_n1;drop", "register", None, "remind_n1234567890"):
            self.assertIsNone(reminders.parse_start(bad), bad)
        data = reminders.button_data(item())
        self.assertEqual(("n", 3), reminders.parse_button(data))
        self.assertLessEqual(len(data.encode()), 64)  # лимит callback_data Telegram и custom_id Discord ≤ 100

    def test_add_once_past_and_limit(self):
        book = {}
        self.assertEqual("added", reminders.add(book, "tg:1", item(), NOW))
        self.assertEqual("again", reminders.add(book, "tg:1", item(at=NOW + 90 * MIN), NOW))
        self.assertEqual(NOW + 90 * MIN, book["tg:1"][0]["at"])  # перенос времени подхвачен
        self.assertEqual("past", reminders.add(book, "tg:1", item(i=4, at=NOW - MIN), NOW))
        for i in range(10, 10 + reminders.PER_USER):
            reminders.add(book, "tg:2", item(i=i), NOW)
        self.assertEqual("full", reminders.add(book, "tg:2", item(i=999), NOW))

    def test_due_15_minutes_before_and_drops_stale(self):
        book = {}
        reminders.add(book, "tg:1", item(i=1, at=NOW + 60 * MIN), NOW)
        reminders.add(book, "ds:2", item(i=2, at=NOW + 20 * MIN), NOW)
        self.assertEqual([], reminders.due(book, NOW))
        sent = reminders.due(book, NOW + 5 * MIN)  # до второго 15 минут
        self.assertEqual([("ds:2", 2)], [(w, r["id"]) for w, r in sent])
        self.assertNotIn("ds:2", book)
        self.assertEqual([], reminders.due(book, NOW + 5 * MIN))  # второй раз не шлём
        # бот лежал дольше, чем «началось 10 минут назад» — молча выбросить
        self.assertEqual([], reminders.due(book, NOW + 75 * MIN))
        self.assertEqual({}, book)

    def test_due_only_own_prefix(self):
        book = {}
        reminders.add(book, "tg:1", item(i=1, at=NOW + 10 * MIN), NOW)
        reminders.add(book, "ds:2", item(i=2, at=NOW + 10 * MIN), NOW)
        self.assertEqual(["tg:1"], [w for w, _ in reminders.due(book, NOW, "tg:")])
        self.assertIn("ds:2", book)  # запись Discord-бота Telegram не трогает
        self.assertEqual(["ds:2"], [w for w, _ in reminders.due(book, NOW, "ds:")])

    def test_remove_and_reschedule(self):
        book = {}
        reminders.add(book, "tg:1", item(), NOW)
        reminders.reschedule(book, {("n", 3): NOW + 120 * MIN})
        self.assertEqual(NOW + 120 * MIN, book["tg:1"][0]["at"])
        self.assertTrue(reminders.remove(book, "tg:1", "n", 3))
        self.assertFalse(reminders.remove(book, "tg:1", "n", 3))
        self.assertEqual({}, book)

    def test_text_escapes_title(self):
        msg = reminders.text(item(title="<b>x</b>", at=NOW + 15 * MIN), NOW, "https://pwp.example/")
        self.assertIn("&lt;b&gt;x&lt;/b&gt;", msg)
        self.assertIn("через 15 мин", msg)
        self.assertIn('href="https://pwp.example/#news/3"', msg)
        self.assertIn("начинается сейчас", reminders.text(item(at=NOW), NOW))

    def test_file_roundtrip_and_broken(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "r.json"
            p.write_text("{broken", encoding="utf-8")
            self.assertEqual({}, reminders.load(p))
            book = {}
            reminders.add(book, "tg:1", item(), NOW)
            reminders.save(book, p)
            self.assertEqual(book, reminders.load(p))


class TopAndEventsTest(unittest.TestCase):
    def test_top_args_any_order(self):
        self.assertEqual(("score", 7), t.top_args([]))
        self.assertEqual(("kills", 30), t.top_args(["30", "убийства"]))
        self.assertEqual(("kd", 0), t.top_args(["всё", "K/D"]))
        self.assertEqual(("score", 7), t.top_args(["мусор", "999"]))
        self.assertEqual("/api/v1/public/leaders?days=30&by=kills&limit=10", t.top_path("kills", 30))

    def test_format_top(self):
        rows = [{"nickname": "Ivan_Medic", "place": 1, "kills": 12, "deaths": 3, "kd": 4.0, "matches": 5},
                {"nickname": "<x>", "place": 4, "kills": 1, "deaths": 1, "kd": 1.0, "matches": 3}]
        text = t.format_top(rows, "kd", 30, "https://pwp.example")
        self.assertIn("K/D — за месяц", text)
        self.assertIn("🥇 Ivan_Medic — K/D 4.0 (12/3)", text)
        self.assertIn("4. &lt;x&gt;", text)
        self.assertIn('href="https://pwp.example/#top"', text)
        self.assertIn("ещё нет", t.format_top([], "score", 7))
        self.assertEqual(t.DOWN, t.format_top(None))

    def test_upcoming_filters_and_sorts(self):
        news = [{"id": 1, "tag": "event", "title": "Поздний", "startsAt": NOW + 300 * MIN},
                {"id": 2, "tag": "news", "title": "Обычная", "startsAt": NOW + MIN},
                {"id": 3, "tag": "event", "title": "Давний", "startsAt": NOW - 500 * MIN},
                {"id": 4, "tag": "event", "title": "Без времени"}]
        tours = [{"id": 7, "title": "Кубок", "startsAt": NOW + 30 * MIN, "status": "REGISTRATION"},
                 {"id": 8, "title": "Черновик", "startsAt": NOW + 30 * MIN, "status": "DRAFT"}]
        got = t.upcoming(news, tours, NOW)
        self.assertEqual([("t", 7), ("n", 1)], [(i["kind"], i["id"]) for i in got])
        text = t.format_events(got, NOW, "https://pwp.example", "каждый вечер")
        self.assertIn("#tournaments/7", text)
        self.assertIn("Бои по расписанию: каждый вечер", text)
        self.assertIn("пока нет", t.format_events([], NOW))

    def test_when_msk(self):
        # NOW = 2027-01-15 08:00 UTC = 11:00 МСК
        self.assertEqual("сегодня в 11:30 МСК", t.when_msk(NOW + 30 * MIN, NOW))
        self.assertEqual("завтра в 11:00 МСК", t.when_msk(NOW + 24 * 60 * MIN, NOW))

    def test_markdown_for_discord(self):
        md = t.to_markdown('🏆 <b>Лидеры</b>\n1. Bot_1 *x* · <a href="https://s/#p_a?a=1&amp;b=2">на сайте</a> &lt;b&gt;')
        self.assertIn("**Лидеры**", md)
        self.assertIn(r"Bot\_1 \*x\*", md)  # ник с «_» и звёздочки — не разметка
        self.assertIn("[на сайте](<https://s/#p_a?a=1&b=2>)", md)  # адрес не экранируется и без превью
        self.assertIn("<b>", md)  # данные из &lt;b&gt; остаются текстом
        self.assertNotIn("&amp;", md)


if __name__ == "__main__":
    unittest.main()
