#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурные звуки связи PWP (свой синтез, без сэмплов).

  radio_click_on   — тангента нажата: щелчок и короткий восходящий тон (~0,12 с);
  radio_click_off  — тангента отпущена: щелчок и хвост шума эфира (~0,2 с);
  squad_mark       — командир отряда поставил метку: два коротких тона вверх (~0,28 с).

Примитивы — из tools/generate_match_sounds.py. ffmpeg кодирует в OGG Vorbis моно.
Выход: pwp-game/src/main/resources/assets/pwpwarfare/sounds/radio/<имя>.ogg (события — в sounds.json).

Запуск: py -3 tools/generate_radio_sounds.py   (нужен ffmpeg в PATH)
"""
import os
import random
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import generate_match_sounds as m  # noqa: E402

OUT = os.path.join(m.BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "sounds", "radio")


def radio_click_on():
    rnd = random.Random(31)
    tr = m.Track(0.13)
    tr.add(0.0, m.noise(0.015, rnd, 0.9, lambda t: m.env(t, 0.0004, 0.004)), 0.9)
    tr.add(0.012, m.sine_ping(1150, 0.06, 0.018, h2=0.35, attack=0.002), 0.45)
    tr.add(0.045, m.sine_ping(1550, 0.07, 0.02, h2=0.35, attack=0.002), 0.4)
    return m.finish(tr, peak=0.5, fade=0.02)


def radio_click_off():
    rnd = random.Random(32)
    tr = m.Track(0.22)
    tr.add(0.0, m.noise(0.012, rnd, 0.9, lambda t: m.env(t, 0.0004, 0.003)), 0.8)
    tr.add(0.01, m.noise(0.16, rnd, 0.35, lambda t: m.env(t, 0.004, 0.05)), 0.4)
    tr.add(0.15, m.noise(0.02, rnd, 0.8, lambda t: m.env(t, 0.0004, 0.004)), 0.5)
    return m.finish(tr, peak=0.45, fade=0.02)


def squad_mark():
    tr = m.Track(0.3)
    tr.add(0.0, m.sine_ping(m.note("A5"), 0.14, 0.04, h2=0.25, attack=0.003), 0.7)
    tr.add(0.085, m.sine_ping(m.note("E6"), 0.2, 0.06, h2=0.25, attack=0.003), 0.7)
    return m.finish(tr, peak=0.6, fade=0.04)


SOUNDS = {"click_on": radio_click_on, "click_off": radio_click_off, "squad_mark": squad_mark}


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("нужен ffmpeg в PATH (кодирование в OGG Vorbis)")
    os.makedirs(OUT, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for name, build in SOUNDS.items():
            wav = os.path.join(tmp, name + ".wav")
            m.write_wav(wav, build())
            ogg = os.path.join(OUT, name + ".ogg")
            subprocess.run([ffmpeg, "-y", "-loglevel", "error", "-i", wav, "-ac", "1", "-c:a", "libvorbis", "-q:a", "5",
                            ogg], check=True)
            print(os.path.relpath(ogg, m.BASE), os.path.getsize(ogg))


if __name__ == "__main__":
    main()
