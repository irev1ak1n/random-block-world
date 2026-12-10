"""Region file reader kept independent of the mod's code."""
import gzip
import struct
import zlib
from pathlib import Path

DIMENSION_DIRS = {"minecraft:overworld": "", "minecraft:the_nether": "DIM-1", "minecraft:the_end": "DIM1"}


class _Reader:
    def __init__(self, data):
        self.data = data
        self.pos = 0

    def unpack(self, fmt, size):
        value = struct.unpack_from(fmt, self.data, self.pos)[0]
        self.pos += size
        return value

    def string(self):
        length = self.unpack(">H", 2)
        value = self.data[self.pos:self.pos + length].decode("utf-8", errors="replace")
        self.pos += length
        return value

    def payload(self, tag):
        if tag == 1:
            return self.unpack(">b", 1)
        if tag == 2:
            return self.unpack(">h", 2)
        if tag == 3:
            return self.unpack(">i", 4)
        if tag == 4:
            return self.unpack(">q", 8)
        if tag == 5:
            return self.unpack(">f", 4)
        if tag == 6:
            return self.unpack(">d", 8)
        if tag == 7:
            n = self.unpack(">i", 4)
            value = self.data[self.pos:self.pos + n]
            self.pos += n
            return value
        if tag == 8:
            return self.string()
        if tag == 9:
            child = self.unpack(">b", 1)
            n = self.unpack(">i", 4)
            return [self.payload(child) for _ in range(n)]
        if tag == 10:
            result = {}
            while True:
                child = self.unpack(">b", 1)
                if child == 0:
                    return result
                name = self.string()
                result[name] = self.payload(child)
        if tag == 11:
            n = self.unpack(">i", 4)
            value = list(struct.unpack_from(f">{n}i", self.data, self.pos))
            self.pos += 4 * n
            return value
        if tag == 12:
            n = self.unpack(">i", 4)
            value = list(struct.unpack_from(f">{n}Q", self.data, self.pos))
            self.pos += 8 * n
            return value
        raise ValueError(f"unknown NBT tag {tag}")


def parse_nbt(data):
    reader = _Reader(data)
    tag = reader.unpack(">b", 1)
    reader.string()
    return reader.payload(tag)


def _block_name(entry):
    # 26.4 writes a bare string for default states, wrapped as {"": name} inside a mixed list
    if isinstance(entry, str):
        return entry
    return entry.get("Name") or entry.get("id") or entry[""]


class Chunk:
    def __init__(self, nbt):
        self.nbt = nbt
        self.x = nbt["xPos"]
        self.z = nbt["zPos"]
        self.status = nbt.get("Status") or nbt["status"]
        self.sections = {}
        for section in nbt.get("sections", []):
            states = section.get("block_states")
            if states:
                self.sections[section["Y"]] = self._decode(states)

    @staticmethod
    def _decode(states):
        palette = [_block_name(entry) for entry in states["palette"]]
        data = states.get("data")
        if not data:
            return [palette[0]] * 4096
        bits = max(4, (len(palette) - 1).bit_length())
        per_long = 64 // bits
        mask = (1 << bits) - 1
        blocks = []
        for value in data:
            for i in range(per_long):
                blocks.append(palette[(value >> (i * bits)) & mask])
                if len(blocks) == 4096:
                    return blocks
        return blocks

    def block(self, x, y, z):
        section = self.sections.get(y >> 4)
        if section is None:
            return "minecraft:air"
        return section[((y & 15) << 8) | ((z & 15) << 4) | (x & 15)]

    def blocks(self):
        for section_y, names in self.sections.items():
            for index, name in enumerate(names):
                yield (self.x * 16 + (index & 15), section_y * 16 + (index >> 8), self.z * 16 + ((index >> 4) & 15)), name

    def mark(self):
        return self.nbt.get("fabric:attachments", {}).get("randomblockworld:processed")


def read_world(world_dir, dimension="minecraft:overworld", only_full=True):
    namespace, path = dimension.split(":")
    region_dir = Path(world_dir) / "dimensions" / namespace / path / "region"
    # before 26.1 the three vanilla dimensions had their own folders
    if not region_dir.exists() and dimension in DIMENSION_DIRS:
        region_dir = Path(world_dir) / DIMENSION_DIRS[dimension] / "region"
    chunks = {}
    for region in sorted(region_dir.glob("r.*.mca")):
        data = region.read_bytes()
        if len(data) < 8192:
            continue
        for index in range(1024):
            location = struct.unpack_from(">I", data, index * 4)[0]
            if location == 0:
                continue
            offset = (location >> 8) * 4096
            length, kind = struct.unpack_from(">IB", data, offset)
            raw = data[offset + 5:offset + 4 + length]
            if kind == 1:
                raw = gzip.decompress(raw)
            elif kind == 2:
                raw = zlib.decompress(raw)
            elif kind != 3:
                raise ValueError(f"unsupported chunk compression {kind}")
            chunk = Chunk(parse_nbt(raw))
            if not only_full or chunk.status == "minecraft:full":
                chunks[(chunk.x, chunk.z)] = chunk
    return chunks
