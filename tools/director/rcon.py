"""RCON стенда «Режиссёра» (tools/director/stand.ps1): py -3 rcon.py "list" "pwpbot add 4 red" ...

Пароль — %USERPROFILE%/pwp-director-stand/rcon.txt, порт — 25591 (или PWP_DIRECTOR_RCON_PORT).
Пустой вывод без ошибки — порт закрыт? Сервер ещё грузится.
"""

import os
import socket
import struct
import sys


def main(commands):
    pw_file = os.path.expanduser("~/pwp-director-stand/rcon.txt")
    with open(pw_file, encoding="ascii") as f:
        password = f.read().strip()
    port = int(os.environ.get("PWP_DIRECTOR_RCON_PORT", "25591"))
    s = socket.create_connection(("127.0.0.1", port), timeout=10)

    def packet(req_id, kind, body):
        data = body.encode("utf-8") + b"\x00\x00"
        s.sendall(struct.pack("<iii", len(data) + 8, req_id, kind) + data)
        size = struct.unpack("<i", s.recv(4))[0]
        got = b""
        while len(got) < size:
            got += s.recv(size - len(got))
        return got[8:-2].decode("utf-8", "replace")

    packet(1, 3, password)
    for cmd in commands:
        print(packet(2, 2, cmd))
    s.close()


if __name__ == "__main__":
    main(sys.argv[1:])
