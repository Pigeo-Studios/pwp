#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор звуков начала и конца матча PWP (свой синтез, без сэмплов и чужих ассетов).

  match_start   — нарастающий шелест, затем басовый удар (суб-бас со спадом высоты), низкий минорный аккорд
                  и гул; ~3,5 с. Играет на заставке старта боя (MatchIntroOverlay).
  match_victory — удар и мажорный аккорд, уходящий вверх (ре мажор → соль → ре); ~4,5 с. Экран итогов, победа.
  match_defeat  — глухой удар и нисходящий минор (ре минор → си-бемоль → ре ниже); ~4,5 с. Экран итогов, поражение.

Чистый Python (math, wave, random с зерном — результат детерминирован) пишет WAV, ffmpeg кодирует в OGG Vorbis моно.
Выход: pwp-game/src/main/resources/assets/pwpwarfare/sounds/match/<имя>.ogg (+ запись в sounds.json — вручную, один раз).

Запуск: py -3 tools/generate_match_sounds.py   (нужен ffmpeg в PATH)
"""
import math
import os
import random
import shutil
import struct
import subprocess
import tempfile
import wave

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "sounds", "match")
SR = 44100
TAU = 2 * math.pi


def note(name):
    """'D2' → частота (A4 = 440)."""
    names = {"C": -9, "C#": -8, "D": -7, "D#": -6, "E": -5, "F": -4, "F#": -3, "G": -2, "G#": -1, "A": 0,
             "A#": 1, "Bb": 1, "B": 2}
    octave = int(name[-1])
    semis = names[name[:-1]] + (octave - 4) * 12
    return 440.0 * 2 ** (semis / 12)


class Track:
    def __init__(self, seconds):
        self.n = int(seconds * SR)
        self.buf = [0.0] * self.n

    def add(self, start, samples, gain=1.0):
        i0 = int(start * SR)
        for i, v in enumerate(samples):
            j = i0 + i
            if 0 <= j < self.n:
                self.buf[j] += v * gain


def env(t, attack, decay):
    """Атака по прямой, затем экспоненциальный спад с постоянной decay (с)."""
    if t < attack:
        return t / attack
    return math.exp(-(t - attack) / decay)


def boom(seconds, f_hi, f_lo, decay, drive=1.6):
    """Суб-бас: синус, высота падает f_hi → f_lo, мягкий перегруз (tanh) для «мяса»."""
    out = []
    ph = 0.0
    for i in range(int(seconds * SR)):
        t = i / SR
        f = f_lo + (f_hi - f_lo) * math.exp(-t * 9.0)
        ph += TAU * f / SR
        v = math.sin(ph) * env(t, 0.004, decay)
        out.append(math.tanh(v * drive) / math.tanh(drive))
    return out


def noise(seconds, rnd, lp, shape):
    """Шум через однополюсный ФНЧ (lp — коэффициент 0..1, меньше — глуше) с огибающей shape(t)."""
    out = []
    y = 0.0
    for i in range(int(seconds * SR)):
        t = i / SR
        y += lp * (rnd.uniform(-1, 1) - y)
        out.append(y * shape(t))
    return out


def saw(freq, seconds, attack, decay, harmonics=10, lp_from=1.0, lp_to=0.25, detune=0.0):
    """Ограниченная по полосе «пила» (сумма гармоник), фильтр закрывается со временем — «медный» аккорд."""
    out = []
    n = int(seconds * SR)
    for i in range(n):
        t = i / SR
        bright = lp_to + (lp_from - lp_to) * math.exp(-t * 2.5)
        v = 0.0
        for k in range(1, harmonics + 1):
            w = bright ** (k - 1)
            if w < 0.01:
                break
            v += math.sin(TAU * freq * (1 + detune) * k * t) * w / k
        out.append(v * env(t, attack, decay))
    return out


def chord(track, start, names, seconds, gain, attack=0.02, decay=1.2, bright=1.0):
    for idx, nm in enumerate(names):
        f = note(nm)
        for d in (-0.003, 0.003):  # два слегка расстроенных голоса — шире
            track.add(start, saw(f, seconds, attack, decay, lp_from=bright, detune=d), gain / len(names))


def finish(track, peak=0.92, fade=0.25):
    m = max(1e-9, max(abs(v) for v in track.buf))
    k = peak / m
    n = track.n
    f = int(fade * SR)
    out = []
    for i, v in enumerate(track.buf):
        g = k
        if i > n - f:
            g *= (n - i) / f
        out.append(max(-1.0, min(1.0, v * g)))
    return out


def start_sound():
    rnd = random.Random(1)
    tr = Track(3.6)
    hit = 0.55
    # нарастающий шелест до удара
    tr.add(0.0, noise(hit + 0.05, rnd, 0.08, lambda t: (t / hit) ** 3 if t < hit else 0.0), 0.35)
    tr.add(hit, boom(3.0, 95, 34, 0.9), 1.0)
    tr.add(hit, boom(0.25, 160, 60, 0.05, drive=3.0), 0.5)  # щелчок атаки
    tr.add(hit, noise(2.8, rnd, 0.02, lambda t: env(t, 0.01, 0.8)), 0.6)  # гул
    chord(tr, hit + 0.02, ["D2", "A2", "D3", "F3"], 2.9, 0.55, attack=0.03, decay=1.1, bright=0.9)
    return finish(tr)


def victory_sound():
    rnd = random.Random(2)
    tr = Track(4.6)
    tr.add(0.0, boom(2.5, 90, 40, 0.6), 0.9)
    tr.add(0.0, noise(1.5, rnd, 0.05, lambda t: env(t, 0.005, 0.25)), 0.4)
    chord(tr, 0.02, ["D3", "F#3", "A3", "D4"], 1.2, 0.6, decay=0.9)
    chord(tr, 0.75, ["G3", "B3", "D4", "G4"], 1.1, 0.55, decay=0.8)
    chord(tr, 1.45, ["D3", "A3", "D4", "F#4", "A4"], 3.1, 0.7, attack=0.04, decay=1.4)
    tr.add(1.45, boom(2.0, 80, 45, 0.7), 0.6)
    return finish(tr)


def defeat_sound():
    rnd = random.Random(3)
    tr = Track(4.6)
    tr.add(0.0, boom(3.0, 70, 30, 1.1), 1.0)
    tr.add(0.0, noise(3.0, rnd, 0.015, lambda t: env(t, 0.02, 1.2)), 0.5)
    chord(tr, 0.05, ["D3", "F3", "A3"], 1.4, 0.55, attack=0.05, decay=1.0, bright=0.7)
    chord(tr, 1.0, ["Bb2", "D3", "F3"], 1.4, 0.5, attack=0.08, decay=1.0, bright=0.6)
    chord(tr, 1.9, ["D2", "A2", "D3", "F3"], 2.7, 0.6, attack=0.1, decay=1.5, bright=0.5)
    tr.add(1.9, boom(2.5, 55, 28, 1.0), 0.7)
    return finish(tr)


SOUNDS = {"match_start": start_sound, "match_victory": victory_sound, "match_defeat": defeat_sound}


def write_wav(path, samples):
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(b"".join(struct.pack("<h", int(v * 32767)) for v in samples))


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("нужен ffmpeg в PATH (кодирование в OGG Vorbis)")
    os.makedirs(OUT, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        for name, make in SOUNDS.items():
            wav = os.path.join(tmp, name + ".wav")
            write_wav(wav, make())
            ogg = os.path.join(OUT, name + ".ogg")
            subprocess.run(
                [ffmpeg, "-y", "-loglevel", "error", "-i", wav, "-ac", "1", "-c:a", "libvorbis", "-q:a", "5",
                 "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact", ogg],
                check=True,
            )
            print("OK", os.path.relpath(ogg, BASE))


if __name__ == "__main__":
    main()
