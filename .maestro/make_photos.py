"""Draws small, different PNG pictures without any extra package:  python make_photos.py <folder> <count>"""
import struct
import sys
import zlib
from pathlib import Path

SIZE = 64


def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


def picture(number):
    """A plain colour with as many white bars as the last digit of its number, so no two files are equal."""
    colour = bytes((number * 37 % 256, number * 91 % 256, number * 151 % 256))
    rows = b""
    for y in range(SIZE):
        row = b"\xff\xff\xff" * (number % 10) + colour * (SIZE - number % 10)
        rows += b"\0" + row
    header = struct.pack(">IIBBBBB", SIZE, SIZE, 8, 2, 0, 0, 0)
    text = chunk(b"tEXt", b"Comment\0Pagoda test picture " + str(number).encode())
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + text + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")


if __name__ == "__main__":
    folder, count = Path(sys.argv[1]), int(sys.argv[2])
    folder.mkdir(parents=True, exist_ok=True)
    for n in range(1, count + 1):
        (folder / f"orbit-{n:03}.png").write_bytes(picture(n))
