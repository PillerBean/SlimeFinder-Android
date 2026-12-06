#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""slime_bitmap_probe.py — numpy 向量化生成基岩版史莱姆位图样本，用于：
1) 与桌面参考 SlimeChecker.exe 对拍坐标；
2) 测量位图压缩率（zlib/lzma/zstd），为内置缓存规划提供数据。

基岩版史莱姆判定（与 SlimeFinder 的 FastMt 语义一致）：
  seed = low32(cx * 0x1F1F1F1F) ^ uint32(cz)
  以 seed 为 mt[0] 做 624 步 MT19937 init → twist → 首输出 temper 后 v，v % 10 == 0 即史莱姆。
"""
import argparse
import sys
import time

import numpy as np

MATRIX_A = np.uint32(0x9908B0DF)
UPPER = np.uint32(0x80000000)
LOWER = np.uint32(0x7FFFFFFF)


def bedrock_slime_block(cx0: int, cz0: int, w: int, h: int) -> np.ndarray:
    """返回 (h, w) bool：区块坐标 cx0..cx0+w-1 / cz0..cz0+h-1 的史莱姆判定。"""
    n = w * h
    cx = (np.arange(cx0, cx0 + w, dtype=np.int64)[None, :] + np.zeros((h, 1), dtype=np.int64))
    cz = (np.arange(cz0, cz0 + h, dtype=np.int64)[:, None] + np.zeros((1, w), dtype=np.int64))
    cx = cx.reshape(-1).astype(np.uint32)
    cz = cz.reshape(-1).astype(np.uint32)
    seeds = (cx * np.uint32(0x1F1F1F1F)) ^ cz

    mt = np.empty((n, 624), dtype=np.uint32)
    mt[:, 0] = seeds
    k = np.uint32(1812433253)
    for i in range(1, 624):
        prev = mt[:, i - 1]
        mt[:, i] = k * (prev ^ (prev >> np.uint32(30))) + np.uint32(i)

    for i in range(624):
        y = (mt[:, i] & UPPER) | (mt[:, (i + 1) % 624] & LOWER)
        val = mt[:, (i + 397) % 624] ^ (y >> np.uint32(1))
        val = val ^ ((y & np.uint32(1)) * MATRIX_A)
        mt[:, i] = val

    v = mt[:, 0].copy()
    v ^= v >> np.uint32(11)
    v ^= (v << np.uint32(7)) & np.uint32(0x9D2C5680)
    v ^= (v << np.uint32(15)) & np.uint32(0xEFC60000)
    v ^= v >> np.uint32(18)
    return ((v % np.uint32(10)) == 0).reshape(h, w)


def gen_bitmap(min_cx: int, min_cz: int, w: int, h: int, block_rows: int = 32) -> np.ndarray:
    wpr = (w + 7) // 8
    out = np.zeros((h, wpr), dtype=np.uint8)
    for r0 in range(0, h, block_rows):
        rows = min(block_rows, h - r0)
        slime = bedrock_slime_block(min_cx, min_cz + r0, w, rows)
        out[r0:r0 + rows, :wpr] = np.packbits(slime.astype(np.uint8), axis=1, bitorder="little")
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--cx", type=int, default=0)
    ap.add_argument("--cz", type=int, default=0)
    ap.add_argument("--w", type=int, default=2048)
    ap.add_argument("--h", type=int, default=2048)
    ap.add_argument("--out", default="")
    ap.add_argument("--compress", action="store_true")
    args = ap.parse_args()

    t0 = time.time()
    if args.check:
        slime = bedrock_slime_block(args.cx, args.cz, args.w, args.h)
        ys, xs = np.nonzero(slime)
        for y, x in zip(ys, xs):
            print(args.cx + int(x), args.cz + int(y))
        print(f"# coords={len(xs)} elapsed={time.time()-t0:.2f}s", file=sys.stderr)
        return

    bmp = gen_bitmap(args.cx, args.cz, args.w, args.h)
    gen_s = time.time() - t0
    raw = bmp.tobytes()
    print(f"bitmap {args.w}x{args.h} chunks = {len(raw)/1024/1024:.2f} MiB, gen={gen_s:.2f}s")
    if args.out:
        with open(args.out, "wb") as f:
            f.write(raw)
    if args.compress:
        import zlib
        import lzma
        import zstandard as zstd

        t = time.time(); c1 = zlib.compress(raw, 9); t1 = time.time() - t
        t = time.time(); c2 = lzma.compress(raw, preset=6); t2 = time.time() - t
        t = time.time(); c3 = zstd.ZstdCompressor(level=19).compress(raw); t3 = time.time() - t
        t = time.time(); c4 = zstd.ZstdCompressor(level=9).compress(raw); t4 = time.time() - t
        print(f"raw={len(raw)/1024/1024:.2f}MiB")
        print(f"zlib9 : {len(c1)/1024/1024:.2f}MiB  ratio={len(c1)/len(raw):.3f}  {t1:.2f}s")
        print(f"lzma6 : {len(c2)/1024/1024:.2f}MiB  ratio={len(c2)/len(raw):.3f}  {t2:.2f}s")
        print(f"zstd19: {len(c3)/1024/1024:.2f}MiB  ratio={len(c3)/len(raw):.3f}  {t3:.2f}s")
        print(f"zstd9 : {len(c4)/1024/1024:.2f}MiB  ratio={len(c4)/len(raw):.3f}  {t4:.2f}s")
        if args.w % 512 == 0 and args.h % 512 == 0:
            total = 0
            t = time.time()
            for ty in range(args.h // 512):
                for tx in range(args.w // 512):
                    tile = bmp[ty * 512:(ty + 1) * 512, tx * 64:(tx + 1) * 64].tobytes()
                    total += len(zstd.ZstdCompressor(level=19).compress(tile))
            print(f"tile zstd19: {total/1024/1024:.2f}MiB ratio={total/len(raw):.3f} "
                  f"tiles={args.w//512*args.h//512} {time.time()-t:.2f}s")


if __name__ == "__main__":
    main()
