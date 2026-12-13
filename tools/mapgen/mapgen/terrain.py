"""Рельеф: шум, холмы, река с поймой, выравнивание площадок, расстояние до ломаных (дороги, реки)."""

from __future__ import annotations

import numpy as np


def value_noise(n: int, scale: float, rng: np.random.Generator) -> np.ndarray:
    """Гладкий шум [-1, 1] размера n x n с характерным размером scale (smoothstep-интерполяция)."""
    g = int(n / scale) + 3
    grid = rng.uniform(-1, 1, size=(g, g)).astype(np.float32)
    c = np.arange(n, dtype=np.float32) / scale
    i0 = np.floor(c).astype(np.int32)
    f = c - i0
    f = f * f * (3 - 2 * f)
    a = grid[np.ix_(i0, i0)]
    b = grid[np.ix_(i0, i0 + 1)]
    cc = grid[np.ix_(i0 + 1, i0)]
    d = grid[np.ix_(i0 + 1, i0 + 1)]
    fx = f[None, :]
    fz = f[:, None]
    top = a + (b - a) * fx
    bot = cc + (d - cc) * fx
    return top + (bot - top) * fz


def fbm(n: int, scale: float, rng: np.random.Generator, octaves: int = 4, gain: float = 0.5) -> np.ndarray:
    out = np.zeros((n, n), dtype=np.float32)
    amp, total = 1.0, 0.0
    s = scale
    for _ in range(octaves):
        out += amp * value_noise(n, max(s, 2.0), rng)
        total += amp
        amp *= gain
        s /= 2.0
    return out / total


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3 - 2 * t)


def chaikin(pts, iters: int = 3):
    """Сглаживание ломаной (концы сохраняются)."""
    p = [tuple(map(float, q)) for q in pts]
    for _ in range(iters):
        out = [p[0]]
        for a, b in zip(p[:-1], p[1:]):
            out.append((0.75 * a[0] + 0.25 * b[0], 0.75 * a[1] + 0.25 * b[1]))
            out.append((0.25 * a[0] + 0.75 * b[0], 0.25 * a[1] + 0.75 * b[1]))
        out.append(p[-1])
        p = out
    return p


def resample(pts, step: float = 1.0):
    """Точки ломаной через ~step блоков + длина дуги каждой."""
    out, arc = [pts[0]], [0.0]
    acc = 0.0
    for a, b in zip(pts[:-1], pts[1:]):
        dx, dz = b[0] - a[0], b[1] - a[1]
        L = (dx * dx + dz * dz) ** 0.5
        if L == 0:
            continue
        n = max(1, int(L / step))
        for i in range(1, n + 1):
            t = i / n
            out.append((a[0] + dx * t, a[1] + dz * t))
            acc += L / n
            arc.append(acc)
    return np.array(out, dtype=np.float32), np.array(arc, dtype=np.float32)


class Grid:
    """Мировая сетка: индекс [z, x] = мир (x - x0, z - z0)."""

    def __init__(self, x0: int, z0: int, n: int):
        self.x0, self.z0, self.n = x0, z0, n

    def ix(self, x):
        return int(round(x)) - self.x0

    def iz(self, z):
        return int(round(z)) - self.z0

    def coords(self):
        xs = np.arange(self.n, dtype=np.float32) + self.x0
        zs = np.arange(self.n, dtype=np.float32) + self.z0
        return xs, zs


def polyline_field(grid: Grid, pts: np.ndarray, maxd: float):
    """Расстояние до ломаной (pts: N x 2 мировые точки) и длина дуги ближайшей точки, в пределах maxd.

    Возвращает (dist, arc) — массивы n x n, вне maxd — inf и -1.
    """
    n = grid.n
    dist = np.full((n, n), np.inf, dtype=np.float32)
    arcf = np.full((n, n), -1.0, dtype=np.float32)
    seg_arc = np.concatenate([[0.0], np.cumsum(np.hypot(np.diff(pts[:, 0]), np.diff(pts[:, 1])))])
    for i in range(len(pts) - 1):
        ax, az = pts[i]
        bx, bz = pts[i + 1]
        x0 = int(np.floor(min(ax, bx) - maxd)) - grid.x0
        x1 = int(np.ceil(max(ax, bx) + maxd)) - grid.x0
        z0 = int(np.floor(min(az, bz) - maxd)) - grid.z0
        z1 = int(np.ceil(max(az, bz) + maxd)) - grid.z0
        x0, z0 = max(x0, 0), max(z0, 0)
        x1, z1 = min(x1, n - 1), min(z1, n - 1)
        if x0 > x1 or z0 > z1:
            continue
        xs = np.arange(x0, x1 + 1, dtype=np.float32) + grid.x0
        zs = np.arange(z0, z1 + 1, dtype=np.float32) + grid.z0
        X, Z = np.meshgrid(xs, zs)
        dx, dz = bx - ax, bz - az
        L2 = dx * dx + dz * dz
        t = np.clip(((X - ax) * dx + (Z - az) * dz) / L2, 0, 1) if L2 > 0 else np.zeros_like(X)
        px, pz = ax + t * dx, az + t * dz
        d = np.hypot(X - px, Z - pz)
        sub = dist[z0 : z1 + 1, x0 : x1 + 1]
        m = d < sub
        sub[m] = d[m]
        arc_here = seg_arc[i] + t * np.sqrt(L2)
        arcf[z0 : z1 + 1, x0 : x1 + 1][m] = arc_here[m]
    return dist, arcf


def blend_flat(h: np.ndarray, grid: Grid, x0, z0, x1, z1, target: float, blend: float):
    """Выровнять прямоугольник до target с плавным краем шириной blend."""
    xs, zs = grid.coords()
    dx = np.maximum(np.maximum(x0 - xs, xs - x1), 0)[None, :]
    dz = np.maximum(np.maximum(z0 - zs, zs - z1), 0)[:, None]
    d = np.hypot(dx, dz)
    w = 1.0 - smoothstep(0.0, blend, d)
    h[:] = h * (1 - w) + target * w
    return w


def gauss_bump(grid: Grid, cx, cz, radius, height):
    xs, zs = grid.coords()
    d2 = ((xs[None, :] - cx) ** 2 + (zs[:, None] - cz) ** 2) / (radius * radius)
    return height * np.exp(-d2 * 2.0)


def box_blur(a: np.ndarray, r: int) -> np.ndarray:
    """Размытие окном (2r+1)^2 через интегральное изображение."""
    if r <= 0:
        return a.copy()
    p = np.pad(a, r + 1, mode="edge").astype(np.float64)
    c = p.cumsum(0).cumsum(1)
    k = 2 * r + 1
    s = c[k:, k:] - c[:-k, k:] - c[k:, :-k] + c[:-k, :-k]
    out = s / (k * k)
    return out[: a.shape[0], : a.shape[1]].astype(np.float32)
