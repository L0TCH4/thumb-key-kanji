#!/usr/bin/env python3
"""Builds app/src/main/assets/ja/*.bin from the Mozc OSS dictionary.

usage: tools/build_ja_dict.py <path to mozc/src/data/dictionary_oss> [max_cost]
"""
import struct
import sys
from pathlib import Path

src = Path(sys.argv[1])
max_cost = int(sys.argv[2]) if len(sys.argv) > 2 else 32767
out = Path(__file__).resolve().parent.parent / "app/src/main/assets/ja"
out.mkdir(parents=True, exist_ok=True)


def units(s):
    return len(s.encode("utf-16-be")) // 2


words = {}
for f in sorted(src.glob("dictionary0*.txt")):
    for line in f.read_text(encoding="utf-8").splitlines():
        reading, lid, rid, cost, surface = line.split("\t")[:5]
        if units(reading) <= 32 and units(surface) <= 255 and int(cost) <= max_cost:
            words.setdefault(reading, []).append((int(cost), int(lid), int(rid), surface))

# Sorted by UTF-16 code units, the order the app's binary search compares in
keys = sorted(words, key=lambda k: k.encode("utf-16-be"))
records, offsets = bytearray(), []
base = 4 + 4 * len(keys)
for key in keys:
    offsets.append(base + len(records))
    entries = sorted(words[key])[:200]
    records += struct.pack(">B", units(key)) + key.encode("utf-16-be") + struct.pack(">H", len(entries))
    for cost, lid, rid, surface in entries:
        records += struct.pack(">HHhB", lid, rid, cost, units(surface)) + surface.encode("utf-16-be")
(out / "dict.bin").write_bytes(struct.pack(f">i{len(keys)}i", len(keys), *offsets) + records)

values = (src / "connection_single_column.txt").read_text().split()
size = int(values[0])
assert len(values) == size * size + 1
functional = bytearray(size)
for line in (src / "id.def").read_text(encoding="utf-8").splitlines():
    i, pos = line.split(" ", 1)
    p = pos.split(",")
    # Words that belong to the phrase before them, such as particles and suffixes
    functional[int(i)] = p[0] in ("助詞", "助動詞") or p[1] in ("接尾", "非自立")
(out / "connection.bin").write_bytes(
    struct.pack(">H", size) + functional + struct.pack(f">{size * size}h", *map(int, values[1:]))
)
print(len(keys), "readings", sum(len(v) for v in words.values()), "words")
