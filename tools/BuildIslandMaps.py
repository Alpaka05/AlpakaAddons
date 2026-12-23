# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy", "zstandard"]
# ///
"""Builds src/main/resources/assets/alpaka/minimap/islands/*.map, the ready-made island maps.

They are made from copies of SkyBlock's islands as Polar worlds (hypixel_skyblock_hub.polar ...),
the ones in the world-assets.zip of https://github.com/Swofty-Developments/HypixelRecreation.
Only what a map draws is kept of a block: its vanilla map color and whether it is solid, fluid or a
thin cover, a byte that Voxel gives it. What lies buried in the rock is written as plain stone.

    uv run tools/BuildIslandMaps.py <folder with the .polar files> <table of blocks>

The table of blocks comes out of the game itself: the program VoxelTable.kt in src/test writes it.

An island is checked against its NPCs (npcs.json): where those do not stand on its ground, the
world is an old version of the island, and no map of it is written.

The file format is the one IslandMapFile reads.
"""
import gzip
import io
import json
import math
import os
import re
import struct
import sys

import numpy as np
import zstandard

RESOURCES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src/main/resources/assets/alpaka/minimap")

# World -> the island as the tab list names it (Islands.KNOWN).
ISLANDS = {
    "hub": "Hub",
    "the_park": "The Park",
    "galatea": "Moonglade Marsh",
    "spiders_den": "Spider's Den",
    "the_end": "The End",
    "crimson_isle": "Crimson Isle",
    "gold_mine": "Gold Mine",
    "deep_caverns": "Deep Caverns",
    "dwarven_mines": "Dwarven Mines",
    "backwater_bayou": "Backwater Bayou",
    "jerrys_workshop": "Jerry's Workshop",
    "dungeon_hub": "Dungeon Hub",
}
# This part of an island's NPCs has to stand on the ground for the world to be the island of today.
UP_TO_DATE = 0.75

# As in IslandMapFile and Voxel.
MAGIC = 0x414C494D
VERSION = 1
KIND = 0xC0
FLUID = 0x40
COVER = 0x80
TREASURE = 0xC0
STONE = 11


class Reader:
    """Polar's primitive types, big endian."""

    def __init__(self, data):
        self.data = data
        self.at = 0

    def raw(self, count):
        self.at += count
        return self.data[self.at - count:self.at]

    def byte(self):
        return self.raw(1)[0]

    def number(self, kind):
        return struct.unpack(">" + kind, self.raw(struct.calcsize(">" + kind)))[0]

    def varint(self):
        value = shift = 0
        while True:
            byte = self.byte()
            value |= (byte & 127) << shift
            shift += 7
            if byte < 128:
                return value - (1 << 32) if value >> 31 & 1 else value

    def text(self):
        return self.raw(self.varint()).decode("utf-8")

    def longs(self):
        return np.frombuffer(self.raw(self.varint() * 8), ">u8").astype(np.uint64)

    def nbt(self, kind):
        """Skips a tag without a name."""
        fixed = {1: 1, 2: 2, 3: 4, 4: 8, 5: 4, 6: 8}
        if kind in fixed:
            self.raw(fixed[kind])
        elif kind == 7:
            self.raw(self.number("i"))
        elif kind == 8:
            self.raw(self.number("H"))
        elif kind == 9:
            inner = self.byte()
            for _ in range(self.number("i")):
                self.nbt(inner)
        elif kind == 10:
            while (inner := self.byte()) != 0:
                self.raw(self.number("H"))
                self.nbt(inner)
        elif kind == 11:
            self.raw(4 * self.number("i"))
        elif kind == 12:
            self.raw(8 * self.number("i"))


def unpack(longs, bits):
    per = 64 // bits
    index = np.arange(4096)
    shift = (index % per).astype(np.uint64) * np.uint64(bits)
    return ((longs[index // per] >> shift) & np.uint64((1 << bits) - 1)).astype(np.int64)


def read_polar(path, voxel):
    """The world's lowest height and its chunks: (x, z) -> voxels as [y][z][x], those with any block."""
    with open(path, "rb") as file:
        head = Reader(file.read())
    if head.number("i") != 0x506F6C72:
        sys.exit(f"{path} is no Polar world")
    version = head.number("h")
    if version != 7:
        sys.exit(f"{path} is Polar version {version}, this reads version 7")
    head.varint()  # the game's data version
    compressed = head.byte()
    size = head.varint()
    rest = head.data[head.at:]
    world = Reader(zstandard.ZstdDecompressor().decompress(rest, max_output_size=size) if compressed else rest)
    low, high = world.number("b"), world.number("b")
    world.raw(world.varint())
    chunks = {}
    for _ in range(world.varint()):
        where = world.varint(), world.varint()
        blocks = np.zeros(((high - low + 1) * 16, 16, 16), np.uint8)
        for section in range(high - low + 1):
            if world.byte():
                continue
            palette = np.array([voxel(world.text()) for _ in range(world.varint())], np.uint8)
            part = np.s_[section * 16:section * 16 + 16]
            if len(palette) > 1:
                blocks[part] = palette[unpack(world.longs(), math.ceil(math.log2(len(palette))))].reshape(16, 16, 16)
            else:
                blocks[part] = palette[0]
            biomes = world.varint()
            for _ in range(biomes):
                world.text()
            if biomes > 1:
                world.longs()
            for _ in range(2):  # block light, sky light
                if world.byte() == 3:
                    world.raw(2048)
        for _ in range(world.varint()):  # block entities
            world.number("i")
            if world.byte():
                world.text()
            if world.byte():
                world.nbt(world.byte())
        heightmaps = world.number("I")
        for bit in range(32):
            if heightmaps >> bit & 1:
                world.longs()
        world.raw(world.varint())
        if blocks.any():
            chunks[where] = blocks
    if world.at != len(world.data):
        sys.exit(f"{path}: {len(world.data) - world.at} bytes left over")
    return low * 16, chunks


def block_table(path):
    """Block state as text -> its voxel, for any order of the properties and with some left out."""
    def split(state):
        name, _, rest = state.partition("[")
        return name if ":" in name else "minecraft:" + name, dict(p.split("=") for p in rest.rstrip("]").split(",") if p)

    known, defaults = {}, {}
    with open(path, encoding="utf-8") as file:
        for line in file:
            state, voxel, default = line.rstrip("\n").split("\t")
            name, properties = split(state)
            known[name, frozenset(properties.items())] = int(voxel)
            if default == "1":
                defaults[name] = properties

    def voxel(state):
        name, properties = split(state)
        if name not in defaults:
            sys.exit(f"unknown block {state}")
        return known[name, frozenset((defaults[name] | properties).items())]

    return voxel


def bury(blocks):
    """Writes rock with rock on all six sides as stone, as IslandMapFile does; a chunk's edge counts as open."""
    kind = blocks & KIND
    closed = np.pad((blocks != 0) & (kind != COVER) & (kind != TREASURE), 1)
    inner = np.s_[1:-1]
    around = (closed[:-2, inner, inner] & closed[2:, inner, inner] & closed[inner, :-2, inner] & closed[inner, 2:, inner]
              & closed[inner, inner, :-2] & closed[inner, inner, 2:])
    out = blocks.copy()
    out[around & (blocks != 0) & (kind != FLUID) & (kind != COVER)] = STONE
    return out


def pack_chunk(low, blocks):
    """A chunk's 256 columns from the bottom up, as runs of the same voxel."""
    layers = np.nonzero(blocks.any((1, 2)))[0]
    bottom, top = layers[0], layers[-1] + 1
    out = bytearray(struct.pack(">h", low + bottom))
    columns = bury(blocks)[bottom:top].reshape(top - bottom, 256).T
    for column in columns:
        filled = np.nonzero(column)[0]
        if not len(filled):
            out.append(0)
            continue
        column = column[:filled[-1] + 1]
        starts = np.concatenate(([0], np.nonzero(np.diff(column))[0] + 1, [len(column)]))
        runs = []
        for start, end in zip(starts[:-1], starts[1:]):
            while start < end:
                length = min(256, end - start)
                runs.append((length - 1, column[start]))
                start += length
        count = len(runs)
        while count > 127:
            out.append(count & 127 | 128)
            count >>= 7
        out.append(count)
        for length, value in runs:
            out += bytes((int(length), int(value)))
    return bytes(out)


def file_name(island):
    """As KnownMaps names the island's file: "Spider's Den" is spiders_den.map."""
    return re.sub("[^a-z0-9]+", "_", island.lower().replace("'", "")) + ".map"


def write_map(path, low, chunks):
    # Around the island a ring of chunks known to be empty, so its edge is not taken for the end of what is known.
    around = {(x + dx, z + dz) for x, z in chunks for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
    out = io.BytesIO()
    out.write(struct.pack(">iii", MAGIC, VERSION, 0))
    out.write(struct.pack(">i", len(around)))
    for x, z in sorted(around, key=lambda at: (at[1], at[0])):
        data = pack_chunk(low, chunks[x, z]) if (x, z) in chunks else b""
        out.write(struct.pack(">hhi", x, z, len(data)) + data)
    packed = gzip.compress(out.getvalue(), 9, mtime=0)
    with open(path, "wb") as file:
        file.write(packed)
    return len(out.getvalue()), len(packed)


def standing(npcs, low, chunks):
    """How many of the NPCs have ground at or just under their feet and room for their head."""
    count = 0
    for _, x, y, z in npcs:
        blocks = chunks.get((x >> 4, z >> 4))
        if blocks is None:
            continue
        column = blocks[:, z & 15, x & 15]
        feet = y - low
        count += bool(column[max(0, feet - 2):feet + 1].any() and not (column[feet + 1] and column[feet + 2]))
    return count


def main():
    worlds, table = sys.argv[1:3]
    voxel = block_table(table)
    with open(os.path.join(RESOURCES, "npcs.json"), encoding="utf-8") as file:
        npcs = json.load(file)
    folder = os.path.join(RESOURCES, "islands")
    os.makedirs(folder, exist_ok=True)
    for world, island in ISLANDS.items():
        low, chunks = read_polar(os.path.join(worlds, f"hypixel_skyblock_{world}.polar"), voxel)
        there = standing(npcs[island], low, chunks)
        line = f"{island}: {len(chunks)} chunks, {there} of {len(npcs[island])} NPCs on its ground"
        path = os.path.join(folder, file_name(island))
        if there < UP_TO_DATE * len(npcs[island]):
            print(line + " -> outdated, left out")
            if os.path.exists(path):
                os.remove(path)
            continue
        raw, packed = write_map(path, low, chunks)
        print(f"{line}, {raw >> 10} KB, {packed >> 10} KB packed", flush=True)


main()
