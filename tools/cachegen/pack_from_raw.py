#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""pack_from_raw.py — 把 cachegen 生成的 raw 位图切成 512x512 区块瓦片并打包。

pack 格式（little endian）：
  header 36B: magic "SLMF", u32 version=1, u32 tileSize=512,
              i32 minCX, i32 minCZ, u32 tilesX, u32 tilesZ,
              u32 tileRawBytes=32768, u32 flags=0
  index: tilesX*tilesZ × 16B: u64 offset, u32 compSize, u32 crc32
  data: zlib 压缩的瓦片（每瓦片 512 行 × 512 bit = 64B/行 = 32768B raw）
"""
import argparse
import io
import os
import struct
import zlib


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--raw", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--min-cx", type=int, required=True)
    ap.add_argument("--min-cz", type=int, required=True)
    ap.add_argument("--size", type=int, required=True, help="每轴区块数量，必须为 512 的倍数")
    ap.add_argument("--level", type=int, default=9)
    args = ap.parse_args()

    size = args.size
    tile = 512
    assert size % tile == 0
    tiles_x = size // tile
    tiles_z = size // tile
    tile_raw = tile * tile // 8  # 32768
    row_bytes = size // 8
    tile_col_bytes = tile // 8   # 64

    total = os.path.getsize(args.raw)
    assert total == size * row_bytes, f"raw 大小不符: {total} != {size*row_bytes}"

    f = io.open(args.raw, "rb")
    index = []
    data_parts = []
    offset = 36 + tiles_x * tiles_z * 16

    out = io.open(args.out, "wb")
    out.write(b"SLMF")
    out.write(struct.pack("<IIiiIIII", 1, tile, args.min_cx, args.min_cz,
                          tiles_x, tiles_z, tile_raw, 0))
    # 先占位索引，最后回填
    out.write(b"\x00" * (tiles_x * tiles_z * 16))

    for tz in range(tiles_z):
        for tx in range(tiles_x):
            rows = []
            for r in range(tile):
                f.seek((tz * tile + r) * row_bytes + tx * tile_col_bytes)
                rows.append(f.read(tile_col_bytes))
            raw = b"".join(rows)
            assert len(raw) == tile_raw
            comp = zlib.compress(raw, args.level)
            crc = zlib.crc32(raw) & 0xFFFFFFFF
            index.append((offset, len(comp), crc))
            out.write(comp)
            offset += len(comp)
        print(f"tile row {tz + 1}/{tiles_z}", flush=True)

    f.close()
    out.seek(36)
    for off, csize, crc in index:
        out.write(struct.pack("<QII", off, csize, crc))
    out.close()
    print(f"pack: {args.out} ({os.path.getsize(args.out)/1024/1024:.1f} MiB), tiles={len(index)}")


if __name__ == "__main__":
    main()
