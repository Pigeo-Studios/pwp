import json
import tempfile
import unittest
from pathlib import Path

import state_file


class StateFileTest(unittest.TestCase):
    def test_missing_broken_and_non_dict_are_empty(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "s.json"
            self.assertEqual(state_file.load(p), {})
            p.write_text("{oops", encoding="utf-8")
            self.assertEqual(state_file.load(p), {})
            p.write_text("[1, 2]", encoding="utf-8")
            self.assertEqual(state_file.load(p), {})

    def test_save_roundtrip_without_tmp_left(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "s.json"
            state_file.save(p, {"sent": [1, 2], "ник": "Пилот"}, pretty=True)
            self.assertEqual(state_file.load(p), {"sent": [1, 2], "ник": "Пилот"})
            self.assertFalse((Path(d) / "s.tmp").exists())
            self.assertIn("Пилот", p.read_text(encoding="utf-8"))
            state_file.save(str(p), {"a": 1})
            self.assertEqual(json.loads(p.read_text(encoding="utf-8")), {"a": 1})


if __name__ == "__main__":
    unittest.main()
