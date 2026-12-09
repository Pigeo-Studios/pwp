"""Запись мира Minecraft 1.20.1 (Anvil, DataVersion 3465) из объёмов numpy.

Мир пишется регионами 512x512: объём (H, Z, X) uint16 — индексы глобальной палитры блоков, ниже
STORE_Y0 — сплошной камень. Свет не считаем: isLightOn=0, сервер пересчитает его при загрузке чанка;
карты высот тоже строит сам сервер. Блок-сущности (сундуки, кровати, таблички...) дописываются по
палитре — без них клиент не рисует такие блоки.
"""

from __future__ import annotations

import os
import struct
import zlib

import numpy as np

from . import nbt

DATA_VERSION = 3465  # 1.20.1
WORLD_MIN_Y = -64
STORE_Y0 = 32  # ниже — сплошной камень
STORE_H = 176  # хранимые слои: 32..207

# блок -> id блок-сущности (по имени без свойств)
BLOCK_ENTITIES = {
    "chest": "chest",
    "trapped_chest": "trapped_chest",
    "barrel": "barrel",
    "furnace": "furnace",
    "smoker": "smoker",
    "blast_furnace": "blast_furnace",
    "bell": "bell",
    "lectern": "lectern",
    "campfire": "campfire",
    "brewing_stand": "brewing_stand",
    "enchanting_table": "enchanting_table",
    "jukebox": "jukebox",
    "flower_pot": None,
}
for _w in ("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "crimson", "warped", "bamboo"):
    BLOCK_ENTITIES[f"{_w}_sign"] = "sign"
    BLOCK_ENTITIES[f"{_w}_wall_sign"] = "sign"
for _c in ("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan",
           "purple", "blue", "brown", "green", "red", "black"):
    BLOCK_ENTITIES[f"{_c}_bed"] = "bed"
    BLOCK_ENTITIES[f"{_c}_banner"] = "banner"
    BLOCK_ENTITIES[f"{_c}_wall_banner"] = "banner"


def parse_state(s: str) -> tuple[str, dict]:
    """'oak_stairs[facing=east]' -> ('minecraft:oak_stairs', {'facing': 'east'})."""
    if "[" in s:
        name, rest = s.split("[", 1)
        props = dict(p.split("=", 1) for p in rest.rstrip("]").split(",") if p)
    else:
        name, props = s, {}
    if ":" not in name:
        name = "minecraft:" + name
    return name, props


def state_str(name: str, props: dict) -> str:
    n = name if ":" in name else "minecraft:" + name
    if not props:
        return n
    return n + "[" + ",".join(f"{k}={v}" for k, v in sorted(props.items())) + "]"


class Palette:
    """Глобальная палитра: строка состояния -> uint16. 0 — воздух."""

    def __init__(self):
        self.states: list[str] = []
        self.index: dict[str, int] = {}
        self.parsed: list[tuple[str, dict]] = []
        self.id("air")

    def id(self, s: str) -> int:
        i = self.index.get(s)
        if i is not None:
            return i
        name, props = parse_state(s)
        canon = state_str(name, props)
        i = self.index.get(canon)
        if i is None:
            i = len(self.states)
            self.states.append(canon)
            self.parsed.append((name, props))
            self.index[canon] = i
        self.index[s] = i
        return i

    def name(self, i: int) -> str:
        return self.parsed[i][0]

    def short(self, i: int) -> str:
        return self.parsed[i][0].split(":", 1)[1]

    def props(self, i: int) -> dict:
        return self.parsed[i][1]

    def ids_where(self, pred) -> np.ndarray:
        return np.array([i for i in range(len(self.states)) if pred(self.short(i), self.props(i))], dtype=np.uint16)

    def be_ids(self) -> dict[int, str]:
        out = {}
        for i in range(len(self.states)):
            short = self.short(i)
            be = BLOCK_ENTITIES.get(short)
            if be:
                if be == "bed" and self.props(i).get("part") != "head":
                    # у кровати блок-сущность в обеих половинах
                    pass
                out[i] = be
        return out


def _pack(indices: np.ndarray, bits: int) -> np.ndarray:
    """4096 индексов -> long[] без переноса значений через границу long (формат 1.16+)."""
    per = 64 // bits
    n_longs = (4096 + per - 1) // per
    pad = n_longs * per - 4096
    v = indices.astype(np.uint64)
    if pad:
        v = np.concatenate([v, np.zeros(pad, dtype=np.uint64)])
    v = v.reshape(n_longs, per)
    shifts = (np.arange(per, dtype=np.uint64) * np.uint64(bits))
    packed = np.bitwise_or.reduce(v << shifts, axis=1)
    return packed.view(np.int64)


def unpack(data: np.ndarray, bits: int) -> np.ndarray:
    per = 64 // bits
    u = data.view(np.uint64)
    shifts = (np.arange(per, dtype=np.uint64) * np.uint64(bits))
    mask = np.uint64((1 << bits) - 1)
    v = (u[:, None] >> shifts) & mask
    return v.reshape(-1)[:4096].astype(np.int64)


def encode_section(sec: np.ndarray, pal: Palette) -> dict:
    """sec — (16,16,16) [y,z,x] глобальных id -> compound block_states."""
    flat = sec.reshape(-1)
    uniq, inv = np.unique(flat, return_inverse=True)
    palette = [_state_nbt(pal, int(u)) for u in uniq]
    if len(uniq) == 1:
        return {"palette": palette}
    bits = max(4, int(np.ceil(np.log2(len(uniq)))))
    return {"palette": palette, "data": nbt.LongArray(_pack(inv, bits))}


_STATE_CACHE: dict[tuple[int, int], dict] = {}


def _state_nbt(pal: Palette, i: int) -> dict:
    key = (id(pal), i)
    c = _STATE_CACHE.get(key)
    if c is None:
        name, props = pal.parsed[i]
        c = {"Name": name}
        if props:
            c["Properties"] = dict(props)
        _STATE_CACHE[key] = c
    return c


def chunk_nbt(cx: int, cz: int, column: np.ndarray, pal: Palette, biome: str, be_ids: dict[int, str]) -> dict:
    """column — (STORE_H,16,16) [y,z,x] для чанка cx,cz."""
    stone = pal.id("stone")
    sections = []
    biomes = {"palette": [biome if ":" in biome else "minecraft:" + biome]}
    for sy in range(WORLD_MIN_Y // 16, (STORE_Y0 + STORE_H) // 16):
        y = sy * 16
        if y < STORE_Y0:
            if sy == WORLD_MIN_Y // 16:
                sec = np.full((16, 16, 16), stone, dtype=np.uint16)
                sec[0] = pal.id("bedrock")
                bs = encode_section(sec, pal)
            else:
                bs = {"palette": [_state_nbt(pal, stone)]}
        else:
            sec = column[y - STORE_Y0 : y - STORE_Y0 + 16]
            if not sec.any():
                bs = {"palette": [{"Name": "minecraft:air"}]}
            else:
                bs = encode_section(sec, pal)
        sections.append({"Y": nbt.Byte(sy), "block_states": bs, "biomes": biomes})

    bes = []
    if be_ids:
        keys = np.fromiter(be_ids.keys(), dtype=np.uint16)
        mask = np.isin(column, keys)
        if mask.any():
            ys, zs, xs = np.nonzero(mask)
            for y, z, x in zip(ys, zs, xs):
                bid = int(column[y, z, x])
                bes.append({
                    "id": "minecraft:" + be_ids[bid],
                    "x": int(cx * 16 + x),
                    "y": int(y + STORE_Y0),
                    "z": int(cz * 16 + z),
                    "keepPacked": nbt.Byte(0),
                })

    return {
        "DataVersion": DATA_VERSION,
        "xPos": cx,
        "zPos": cz,
        "yPos": WORLD_MIN_Y // 16,
        "Status": "minecraft:full",
        "LastUpdate": nbt.Long(0),
        "InhabitedTime": nbt.Long(0),
        "isLightOn": nbt.Byte(0),
        "sections": nbt.List(nbt.COMPOUND, sections),
        "block_entities": nbt.List(nbt.COMPOUND, bes),
        "block_ticks": nbt.List(nbt.COMPOUND, []),
        "fluid_ticks": nbt.List(nbt.COMPOUND, []),
        "PostProcessing": nbt.List(nbt.LIST, []),
        "structures": {"References": {}, "starts": {}},
    }


class RegionFile:
    """Пишет r.X.Z.mca: заголовок локаций + сжатые zlib чанки, выравнивание по 4 КиБ."""

    def __init__(self, path: str):
        self.path = path
        self.chunks: dict[tuple[int, int], bytes] = {}

    def put(self, cx: int, cz: int, root: dict):
        self.chunks[(cx & 31, cz & 31)] = zlib.compress(nbt.dumps(root), 6)

    def write(self):
        loc = bytearray(4096)
        ts = bytearray(4096)
        body = bytearray()
        sector = 2
        for (lx, lz), data in sorted(self.chunks.items(), key=lambda kv: (kv[0][1], kv[0][0])):
            payload = struct.pack(">IB", len(data) + 1, 2) + data
            n = (len(payload) + 4095) // 4096
            payload += b"\x00" * (n * 4096 - len(payload))
            idx = 4 * (lx + lz * 32)
            loc[idx : idx + 4] = struct.pack(">I", (sector << 8) | n)
            body += payload
            sector += n
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        with open(self.path, "wb") as f:
            f.write(loc)
            f.write(ts)
            f.write(body)


def read_chunk(path: str, cx: int, cz: int) -> dict | None:
    """Чтение одного чанка из .mca (для тестов)."""
    with open(path, "rb") as f:
        head = f.read(4096)
        idx = 4 * ((cx & 31) + (cz & 31) * 32)
        v = struct.unpack(">I", head[idx : idx + 4])[0]
        off, n = v >> 8, v & 0xFF
        if off == 0:
            return None
        f.seek(off * 4096)
        length, comp = struct.unpack(">IB", f.read(5))
        data = f.read(length - 1)
    assert comp == 2
    return nbt.loads(zlib.decompress(data))


def decode_section_blocks(sec: dict) -> tuple[list, np.ndarray]:
    bs = sec["block_states"]
    palette = bs["palette"]
    if "data" not in bs:
        return palette, np.zeros(4096, dtype=np.int64)
    bits = max(4, int(np.ceil(np.log2(len(palette)))))
    return palette, unpack(bs["data"], bits)
