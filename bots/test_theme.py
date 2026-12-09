"""Цвета ботов совпадают с темой игры (bots/theme.py ↔ PWPTheme.java / TeamPalette.java)."""
import re
import unittest
from pathlib import Path

import theme

ROOT = Path(__file__).resolve().parent.parent
PWP_THEME = ROOT / "pwp-core/src/main/java/com/pwp/coreclient/gui/theme/PWPTheme.java"
PALETTE = next(ROOT.glob("pwp-logic/src/**/TeamPalette.java"))


def java_const(path, name):
    m = re.search(r"\b" + name + r"\s*=\s*0x[0-9A-Fa-f]{2}([0-9A-Fa-f]{6})", path.read_text(encoding="utf-8"))
    assert m, f"{name} не найден в {path.name}"
    return int(m.group(1), 16)


class ThemeTest(unittest.TestCase):
    def test_matches_game_theme(self):
        self.assertEqual(theme.ACCENT, java_const(PWP_THEME, "ACCENT"))
        self.assertEqual(theme.INFO, java_const(PWP_THEME, "INFO"))
        self.assertEqual(theme.NEUTRAL, java_const(PWP_THEME, "TEXT_DIM"))
        palette = PALETTE.read_text(encoding="utf-8")
        normal = palette[palette.index("NORMAL ="):palette.index(");", palette.index("NORMAL ="))]
        values = [int(v, 16) & 0xFFFFFF for v in re.findall(r"0x([0-9A-Fa-f]{8})", normal)]
        self.assertIn(theme.SUCCESS, values)
        self.assertIn(theme.DANGER, values)

    def test_no_raw_colors_in_bots(self):
        """embed-ы берут цвет из theme, а не литерал (дефолты Discord 0x3498db и т. п. — мимо стиля игры)."""
        here = Path(__file__).resolve().parent
        bad = []
        for f in here.glob("*.py"):
            if f.name in ("theme.py",) or f.name.startswith("test_"):
                continue
            for i, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
                if re.search(r"colou?r\s*=\s*0x[0-9A-Fa-f]{6}|_COLOR\s*=\s*0x|COLOR\s*=\s*0x|,\s*0x[0-9A-Fa-f]{6}\)", line):
                    bad.append(f"{f.name}:{i}: {line.strip()}")
        self.assertEqual(bad, [], "литералы цвета вне theme.py:\n" + "\n".join(bad))


if __name__ == "__main__":
    unittest.main()
