#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурные звуки открытия кейса PWP (свой синтез, без сэмплов): лента как в CS, но своим звуком.

  case_tick  — щелчок плитки под стрелкой (~0,05 с); клиент играет на каждой плитке, тон растёт к концу ленты.
  case_land  — лента встала: глухой удар и короткий «пинг» (~0,6 с); обычные ступени.
  case_rare  — «Засекреченное»/«Тайное»: удар, мажорный аккорд и искры (~1,6 с).
  case_gold  — ★ редкий нож: подъём, мощный удар, широкий аккорд и золотой звон (~2,8 с).

Примитивы — из tools/generate_match_sounds.py (тот же синтез, детерминирован). ffmpeg кодирует в OGG Vorbis моно.
Выход: pwp-core/src/main/resources/assets/pwp_cosmetics/sounds/case/<имя>.ogg; события — в sounds.json того же
неймспейса (клиент играет их по ResourceLocation, реестр звуков pwp-core не нужен).

Запуск: py -3 tools/generate_case_sounds.py   (нужен ffmpeg в PATH)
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
OUT = os.path.join(BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_cosmetics", "sounds", "case")


def case_tick():
    rnd = random.Random(21)
    tr = m.Track(0.06)
    tr.add(0.0, m.sine_ping(1480, 0.05, 0.008, h2=0.3, attack=0.0008), 0.8)
    tr.add(0.0, m.noise(0.02, rnd, 0.8, lambda t: m.env(t, 0.0005, 0.004)), 0.5)
    return m.finish(tr, peak=0.55, fade=0.01)


def case_land():
    rnd = random.Random(22)
    tr = m.Track(0.62)
    tr.add(0.0, m.boom(0.45, 170, 60, 0.09, drive=2.4), 0.9)
    tr.add(0.0, m.noise(0.06, rnd, 0.55, lambda t: m.env(t, 0.001, 0.012)), 0.4)
    tr.add(0.005, m.sine_ping(m.note("D5"), 0.55, 0.16, h2=0.3), 0.5)
    tr.add(0.06, m.sine_ping(m.note("A5"), 0.5, 0.13), 0.3)
    return m.finish(tr, peak=0.85, fade=0.06)


def case_rare():
    rnd = random.Random(23)
    tr = m.Track(1.6)
    tr.add(0.0, m.boom(1.0, 140, 45, 0.3, drive=2.2), 0.9)
    tr.add(0.0, m.noise(0.6, rnd, 0.45, lambda t: m.env(t, 0.002, 0.18)), 0.35)
    m.chord(tr, 0.01, ["E4", "G#4", "B4", "E5"], 1.4, 0.7, attack=0.01, decay=0.6, bright=1.0)
    for k in range(6):
        at = 0.05 + k * 0.1 + rnd.uniform(0, 0.03)
        tr.add(at, m.sine_ping(rnd.choice([1976, 2349, 2637, 3136]), 0.3, 0.08), 0.16 * (1 - k / 9))
    return m.finish(tr, peak=0.92, fade=0.25)


def case_gold():
    rnd = random.Random(24)
    tr = m.Track(2.8)
    hit = 0.5
    tr.add(0.0, m.sweep_noise(hit, rnd, 0.02, 0.55, lambda t: (t / hit) ** 2.4), 0.45)
    rise = []
    ph = 0.0
    for i in range(int(hit * m.SR)):
        t = i / m.SR
        f = 220 + 900 * (t / hit) ** 2
        ph += m.TAU * f / m.SR
        rise.append(math.sin(ph) * (t / hit) ** 3)
    tr.add(0.0, rise, 0.25)
    tr.add(hit, m.boom(1.8, 130, 34, 0.6, drive=2.3), 1.0)
    tr.add(hit, m.noise(1.5, rnd, 0.45, lambda t: m.env(t, 0.002, 0.4)), 0.4)
    m.chord(tr, hit + 0.01, ["D4", "F#4", "A4", "D5", "F#5"], 2.2, 0.8, attack=0.01, decay=1.0, bright=1.0)
    for k in range(14):
        at = hit + 0.04 + k * 0.08 + rnd.uniform(0, 0.03)
        tr.add(at, m.sine_ping(rnd.choice([2093, 2349, 2637, 2960, 3136, 3520]), 0.4, 0.1), 0.2 * (1 - k / 18))
    return m.finish(tr, peak=0.95, fade=0.35)


SOUNDS = {"case_tick": case_tick, "case_land": case_land, "case_rare": case_rare, "case_gold": case_gold}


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
