// cachegen.cpp — 宿主 PC 生成基岩版史莱姆位图（AVX2，复用桌面 FastMt.cpp），输出 raw 位图。
// 用法：cachegen <out.raw> <minCx> <minCz> <sizeChunks>
// raw 格式：按 cz 逐行，每行 sizeChunks 个 bit，LSB-first（bit i = cx0+i）。

#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <vector>

#include "core/FastMt.h"

int main(int argc, char **argv)
{
    if (argc < 5) {
        std::fprintf(stderr, "usage: cachegen <out.raw> <minCx> <minCz> <sizeChunks>\n");
        return 2;
    }
    const char *outPath = argv[1];
    const int32_t minCx = static_cast<int32_t>(std::atoi(argv[2]));
    const int32_t minCz = static_cast<int32_t>(std::atoi(argv[3]));
    const int32_t size = static_cast<int32_t>(std::atoi(argv[4]));
    if (size <= 0 || (size & 511) != 0) {
        std::fprintf(stderr, "size must be a positive multiple of 512\n");
        return 2;
    }

    FILE *f = std::fopen(outPath, "wb");
    if (!f) {
        std::fprintf(stderr, "cannot open %s\n", outPath);
        return 1;
    }

    const size_t rowBytes = static_cast<size_t>(size + 7) / 8;
    std::vector<uint8_t> bits(static_cast<size_t>(size));
    std::vector<uint8_t> packed(rowBytes);

    const bool aligned = (minCx & 3) == 0;
    for (int32_t z = 0; z < size; ++z) {
        const int32_t cz = minCz + z;
        slime::fastmt::bedrockSlimeScan(minCx, cz, size, bits.data(), aligned);
        std::memset(packed.data(), 0, rowBytes);
        for (int32_t i = 0; i < size; ++i) {
            if (bits[static_cast<size_t>(i)]) packed[static_cast<size_t>(i) >> 3] |= static_cast<uint8_t>(1u << (i & 7));
        }
        if (std::fwrite(packed.data(), 1, rowBytes, f) != rowBytes) {
            std::fprintf(stderr, "write failed at row %d\n", z);
            std::fclose(f);
            return 1;
        }
        if ((z & 1023) == 0) std::fprintf(stderr, "row %d/%d\n", z, size);
    }
    std::fclose(f);
    std::fprintf(stderr, "done: %s (minCx=%d minCz=%d size=%d)\n", outPath, minCx, minCz, size);
    return 0;
}
