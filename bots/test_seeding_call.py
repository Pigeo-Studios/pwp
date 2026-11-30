"""Тесты призыва (этап 9) — на заглушках, без сети и без настоящих каналов: py -3 -m unittest test_seeding_call
(из папки bots)."""
import asyncio
import tempfile
import unittest
from pathlib import Path

import seeding_call


def data(online, target=6, half=3, available=True, kind="MICRO"):
    return {
        "available": available,
        "online": online,
        "goal": {"kind": kind, "need": max(0, target - online), "target": target},
        "battle": {"target": target, "half": half, "halfway": half <= online < target},
    }


class DecideTest(unittest.TestCase):
    def test_calls_once_then_waits_for_drop(self):
        st = {"armed": True, "last": 0}
        self.assertIsNone(seeding_call.decide(data(2), st, 10_000, 1800))
        text = seeding_call.decide(data(3), st, 10_000, 1800)
        self.assertIn("3 из 6", text)
        self.assertIn("не хватает 3 игрока", text)
        # тот же сбор, интервал прошёл — не повторяем, пока не разошлись
        self.assertIsNone(seeding_call.decide(data(4), st, 20_000, 1800))
        # дошли до боя и просели обратно в половину — молчим
        self.assertIsNone(seeding_call.decide(data(6), st, 21_000, 1800))
        self.assertIsNone(seeding_call.decide(data(5), st, 22_000, 1800))
        # разошлись ниже половины — снова взведён
        self.assertIsNone(seeding_call.decide(data(1), st, 23_000, 1800))
        self.assertTrue(st["armed"])
        self.assertIsNotNone(seeding_call.decide(data(3), st, 23_000 + 1800, 1800))

    def test_interval_blocks_fast_repeat(self):
        st = {"armed": True, "last": 0}
        self.assertIsNotNone(seeding_call.decide(data(3), st, 10_000, 1800))
        seeding_call.decide(data(1), st, 10_100, 1800)  # разошлись
        # снова половина через 5 мин — рано
        self.assertIsNone(seeding_call.decide(data(3), st, 10_300, 1800))
        self.assertTrue(st["armed"])
        self.assertIsNotNone(seeding_call.decide(data(3), st, 10_000 + 1800, 1800))

    def test_closed_or_broken_does_nothing(self):
        st = {"armed": False, "last": 5}
        self.assertIsNone(seeding_call.decide(None, st, 10_000, 60))
        self.assertIsNone(seeding_call.decide(data(1, available=False), st, 10_000, 60))
        self.assertIsNone(seeding_call.decide({"available": True, "online": "x", "battle": {}}, st, 10_000, 60))
        self.assertEqual({"armed": False, "last": 5}, st)

    def test_plural(self):
        self.assertEqual("1 игрок", seeding_call._players(1))
        self.assertEqual("3 игрока", seeding_call._players(3))
        self.assertEqual("5 игроков", seeding_call._players(5))
        self.assertEqual("12 игроков", seeding_call._players(12))
        self.assertEqual("22 игрока", seeding_call._players(22))

    def test_start_goal_text(self):
        text = seeding_call.format_text(data(2, target=4, half=2, kind="START"), html=True)
        self.assertIn("<b>2 из 4</b>", text)
        self.assertIn("до боя не хватает 2 игрока", text)


class TickTest(unittest.TestCase):
    def test_tick_sends_to_stub_and_persists(self):
        sent = []

        async def send(t):
            sent.append(t)

        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "state.json"
            feed = iter([data(3), data(4), data(1), data(3)])

            async def fetch():
                return next(feed)

            async def run():
                r = [await seeding_call.tick("stub", fetch, send, now=t, minutes=30, state_path=path)
                     for t in (1_000, 5_000, 6_000, 1_000 + 1800)]
                return r

            self.assertEqual([True, False, False, True], asyncio.run(run()))
            self.assertEqual(2, len(sent))
            # после «рестарта» состояние читается из файла: тот же сбор — без повтора
            feed2 = iter([data(4)])

            async def fetch2():
                return next(feed2)

            self.assertFalse(asyncio.run(seeding_call.tick("stub", fetch2, send, now=9_999, state_path=path)))
            self.assertEqual(2, len(sent))


if __name__ == "__main__":
    unittest.main()
