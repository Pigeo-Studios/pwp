"""Шрифт аватарок чата: pwp-core assets/pwp_core_client/font/avatar.json.

Каждый значок — bitmap-глиф из своего PNG (нашивки pwp_cosmetics:textures/patch, роли pwpwarfare:textures/gui/kits):
ванильный чат рисует аватарку сам. Списки и коды — как в pwp-logic AvatarGlyphs (сверка — AvatarGlyphsTest):
  нейтральный U+E000 (kits/none), нашивка i — U+E100+i (CosmeticRules.PATCH_ICONS), роль i — U+E200+i (ROLE_ICONS).
Запуск: py -3 tools/generate_avatar_font.py
"""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RULES = ROOT / "pwp-logic/src/progress/java/com/pwp/api/cosmetics/CosmeticRules.java"
GLYPHS = ROOT / "pwp-logic/src/coreclient/java/com/pwp/coreclient/chat/AvatarGlyphs.java"
OUT = ROOT / "pwp-core/src/main/resources/assets/pwp_core_client/font/avatar.json"


def java_list(path, name):
    src = path.read_text(encoding="utf-8")
    m = re.search(name + r"\s*=\s*List\.of\((.*?)\);", src, re.S)
    if not m:
        raise SystemExit(f"нет списка {name} в {path}")
    return re.findall(r'"([^"]+)"', m.group(1))


def glyph(file, code):
    return {"type": "bitmap", "file": file, "ascent": 7, "height": 8, "chars": [chr(code)]}


def build():
    providers = [glyph("pwpwarfare:gui/kits/none.png", 0xE000)]
    for i, icon in enumerate(java_list(RULES, "PATCH_ICONS")):
        providers.append(glyph(f"pwp_cosmetics:patch/{icon}.png", 0xE100 + i))
    for i, role in enumerate(java_list(GLYPHS, "ROLE_ICONS")):
        providers.append(glyph(f"pwpwarfare:gui/kits/{role}.png", 0xE200 + i))
    return {"providers": providers}


if __name__ == "__main__":
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(build(), ensure_ascii=True, indent=2) + "\n", encoding="utf-8", newline="\n")
    print("ok", OUT.relative_to(ROOT), len(build()["providers"]), "глифов")
