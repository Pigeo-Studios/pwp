#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурные звуки UI-кита PWP (свой синтез, без сэмплов): мягкие и глухие, чтобы не утомляли при каждом
движении мыши (решение владельца 05.12: «щелчки глухие, приятные, даже когда просто водишь мышкой»).

  ui_hover — наведение на кнопку/карточку: короткий приглушённый «тик» (~0,04 с), почти без верхов.
  ui_click — нажатие: плотный глухой «ток» (тело с падающим тоном + мягкий щелчок), ~0,09 с.
  ui_open  — открытие «Меню PWP»: тихий низкий «вжух» шума с закрывающимся фильтром, ~0,28 с.

Разброс высоты на каждом проигрывании даёт клиент (UISound), здесь — один детерминированный вариант.
Примитивы — из tools/generate_match_sounds.py. ffmpeg кодирует в OGG Vorbis моно.
Выход: pwp-core/src/main/resources/assets/pwp_core_client/sounds/ui/<имя>.ogg; события — в sounds.json того же
неймспейса (клиент играет их по ResourceLocation, реестр звуков не нужен).

Запуск: py -3 tools/generate_ui_sounds.py   (нужен ffmpeg в PATH)
"""
import math
import os
import random
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import generate_match_sounds as m  # noqa: E402

BASE = m.BASE
OUT = os.path.join(BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_core_client", "sounds", "ui")


def lowpass(samples, k):
    """Однополюсный ФНЧ поверх готового сигнала (k меньше — глуше)."""
    out = []
    y = 0.0
    for v in samples:
        y += k * (v - y)
        out.append(y)
    return out


def drop_tone(seconds, f_hi, f_lo, fall, decay, attack=0.0006):
    """Синус, тон падает f_hi → f_lo с постоянной fall — «тело» деревянного щелчка."""
    out = []
    ph = 0.0
    for i in range(int(seconds * m.SR)):
        t = i / m.SR
        f = f_lo + (f_hi - f_lo) * math.exp(-t / fall)
        ph += m.TAU * f / m.SR
        out.append(math.sin(ph) * m.env(t, attack, decay))
    return out


def ui_hover():
    rnd = random.Random(31)
    tr = m.Track(0.045)
    tr.add(0.0, drop_tone(0.04, 760, 520, 0.006, 0.0055), 0.8)
    tr.add(0.0, m.noise(0.02, rnd, 0.12, lambda t: m.env(t, 0.0004, 0.0025)), 0.45)
    out = lowpass(m.finish(tr, peak=1.0, fade=0.012), 0.35)
    peak = max(abs(v) for v in out)
    return [v / peak * 0.42 for v in out]


def ui_click():
    rnd = random.Random(32)
    tr = m.Track(0.095)
    tr.add(0.0, drop_tone(0.09, 480, 230, 0.012, 0.018), 0.9)
    tr.add(0.0, drop_tone(0.07, 170, 120, 0.02, 0.022, attack=0.002), 0.5)
    tr.add(0.0, m.noise(0.03, rnd, 0.22, lambda t: m.env(t, 0.0003, 0.004)), 0.55)
    out = lowpass(m.finish(tr, peak=1.0, fade=0.02), 0.4)
    peak = max(abs(v) for v in out)
    return [v / peak * 0.7 for v in out]


def ui_open():
    rnd = random.Random(33)
    tr = m.Track(0.28)
    tr.add(0.0, m.sweep_noise(0.26, rnd, 0.16, 0.03, lambda t: m.env(t, 0.03, 0.07)), 0.9)
    tr.add(0.01, drop_tone(0.22, 150, 70, 0.05, 0.06, attack=0.01), 0.45)
    return m.finish(tr, peak=0.5, fade=0.08)


SOUNDS = {"ui_hover": ui_hover, "ui_click": ui_click, "ui_open": ui_open}


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("нужен ffmpeg в PATH (кодирование в OGG Vorbis)")
    os.makedirs(OUT, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for name, make in SOUNDS.items():
            wav = os.path.join(tmp, name + ".wav")
            m.write_wav(wav, make())
            ogg = os.path.join(OUT, name + ".ogg")
            subprocess.run(
                [ffmpeg, "-y", "-loglevel", "error", "-i", wav, "-ac", "1", "-c:a", "libvorbis", "-q:a", "5",
                 "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact", ogg],
                check=True,
            )
            print("OK", os.path.relpath(ogg, BASE))


if __name__ == "__main__":
    main()
