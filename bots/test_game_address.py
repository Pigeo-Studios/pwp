"""Тесты адреса сервера в текстах ботов: py -3 -m unittest test_game_address"""
import sys
import types
import unittest
from unittest import mock

import game_address


class GameAddressTest(unittest.TestCase):
    def test_default_when_nothing_set(self):
        self.assertEqual(game_address.game_address(None, {}), game_address.DEFAULT)
        empty = types.SimpleNamespace(GAME_ADDRESS="  ")
        self.assertEqual(game_address.game_address(empty, {}), game_address.DEFAULT)

    def test_config_then_environment(self):
        cfg = types.SimpleNamespace(GAME_ADDRESS=" play.example.com:25565 ")
        self.assertEqual(game_address.game_address(cfg, {}), "play.example.com:25565")
        env = {"PWP_GAME_ADDRESS": "203.0.113.7:25565"}
        self.assertEqual(game_address.game_address(cfg, env), "203.0.113.7:25565")

    def test_current_reads_config_module_and_escapes(self):
        cfg = types.ModuleType("config")
        cfg.GAME_ADDRESS = "<a>.example.com"
        with mock.patch.dict(sys.modules, {"config": cfg}), mock.patch.dict("os.environ", {}, clear=True):
            self.assertEqual(game_address.current_html(), "&lt;a&gt;.example.com")


if __name__ == "__main__":
    unittest.main()
