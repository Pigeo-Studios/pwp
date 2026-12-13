"""Минимальный NBT (Java Edition, big-endian): запись и чтение для чанков и тестов.

Типы задаются обёртками (Byte, Short, Int, Long, ...). Голые значения: int -> Int, str -> String,
dict -> Compound, list -> List (тип по первому элементу), numpy int64 -> LongArray.
"""

from __future__ import annotations

import io
import struct

import numpy as np

END, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, BYTE_ARRAY, STRING, LIST, COMPOUND, INT_ARRAY, LONG_ARRAY = range(13)


class _Num:
    tag = -1
    __slots__ = ("v",)

    def __init__(self, v):
        self.v = v

    def __eq__(self, other):
        return type(self) is type(other) and self.v == other.v

    def __repr__(self):
        return f"{type(self).__name__}({self.v!r})"


class Byte(_Num):
    tag = BYTE


class Short(_Num):
    tag = SHORT


class Int(_Num):
    tag = INT


class Long(_Num):
    tag = LONG


class Float(_Num):
    tag = FLOAT


class Double(_Num):
    tag = DOUBLE


class LongArray:
    tag = LONG_ARRAY
    __slots__ = ("v",)

    def __init__(self, v):
        self.v = np.asarray(v, dtype=np.int64)


class IntArray:
    tag = INT_ARRAY
    __slots__ = ("v",)

    def __init__(self, v):
        self.v = np.asarray(v, dtype=np.int32)


class List:
    tag = LIST
    __slots__ = ("elem", "items")

    def __init__(self, elem: int, items):
        self.elem = elem
        self.items = list(items)


def _tag_of(v) -> int:
    if isinstance(v, (_Num, LongArray, IntArray, List)):
        return v.tag
    if isinstance(v, bool):
        return BYTE
    if isinstance(v, int):
        return INT
    if isinstance(v, str):
        return STRING
    if isinstance(v, dict):
        return COMPOUND
    if isinstance(v, list):
        return LIST
    raise TypeError(f"не NBT: {type(v)}")


def _w_str(out: io.BytesIO, s: str):
    b = s.encode("utf-8")
    out.write(struct.pack(">H", len(b)))
    out.write(b)


def _w_payload(out: io.BytesIO, tag: int, v):
    if tag == BYTE:
        out.write(struct.pack(">b", int(v.v if isinstance(v, _Num) else v)))
    elif tag == SHORT:
        out.write(struct.pack(">h", v.v))
    elif tag == INT:
        out.write(struct.pack(">i", v.v if isinstance(v, _Num) else v))
    elif tag == LONG:
        out.write(struct.pack(">q", v.v))
    elif tag == FLOAT:
        out.write(struct.pack(">f", v.v))
    elif tag == DOUBLE:
        out.write(struct.pack(">d", v.v))
    elif tag == STRING:
        _w_str(out, v)
    elif tag == LONG_ARRAY:
        a = v.v
        out.write(struct.pack(">i", len(a)))
        out.write(a.astype(">i8").tobytes())
    elif tag == INT_ARRAY:
        a = v.v
        out.write(struct.pack(">i", len(a)))
        out.write(a.astype(">i4").tobytes())
    elif tag == LIST:
        if isinstance(v, List):
            elem, items = v.elem, v.items
        else:
            items = v
            elem = _tag_of(items[0]) if items else END
        out.write(struct.pack(">bi", elem, len(items)))
        for it in items:
            _w_payload(out, elem, it)
    elif tag == COMPOUND:
        for k, x in v.items():
            t = _tag_of(x)
            out.write(struct.pack(">b", t))
            _w_str(out, k)
            _w_payload(out, t, x)
        out.write(b"\x00")
    else:
        raise ValueError(tag)


def dumps(root: dict, name: str = "") -> bytes:
    out = io.BytesIO()
    out.write(struct.pack(">b", COMPOUND))
    _w_str(out, name)
    _w_payload(out, COMPOUND, root)
    return out.getvalue()


# ---------- чтение (для тестов и проверки записанного) ----------


class _R:
    def __init__(self, b: bytes):
        self.b = b
        self.i = 0

    def take(self, n):
        s = self.b[self.i : self.i + n]
        self.i += n
        return s

    def u(self, fmt):
        n = struct.calcsize(fmt)
        return struct.unpack(fmt, self.take(n))[0]


def _r_payload(r: _R, tag: int):
    if tag == BYTE:
        return r.u(">b")
    if tag == SHORT:
        return r.u(">h")
    if tag == INT:
        return r.u(">i")
    if tag == LONG:
        return r.u(">q")
    if tag == FLOAT:
        return r.u(">f")
    if tag == DOUBLE:
        return r.u(">d")
    if tag == BYTE_ARRAY:
        n = r.u(">i")
        return r.take(n)
    if tag == STRING:
        n = r.u(">H")
        return r.take(n).decode("utf-8")
    if tag == LIST:
        elem = r.u(">b")
        n = r.u(">i")
        return [_r_payload(r, elem) for _ in range(n)]
    if tag == COMPOUND:
        d = {}
        while True:
            t = r.u(">b")
            if t == END:
                return d
            n = r.u(">H")
            k = r.take(n).decode("utf-8")
            d[k] = _r_payload(r, t)
    if tag == INT_ARRAY:
        n = r.u(">i")
        return np.frombuffer(r.take(4 * n), dtype=">i4").astype(np.int32)
    if tag == LONG_ARRAY:
        n = r.u(">i")
        return np.frombuffer(r.take(8 * n), dtype=">i8").astype(np.int64)
    raise ValueError(tag)


def loads(b: bytes) -> dict:
    r = _R(b)
    t = r.u(">b")
    assert t == COMPOUND
    n = r.u(">H")
    r.take(n)
    return _r_payload(r, COMPOUND)
