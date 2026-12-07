// prescan_seedgen.cpp — 宿主端生成「方形窗口预筛种子」缓存（算法与桌面 CachePrescan 一致）
// 用法：prescan_seedgen <raw.raw> <radiusChunks> <out.bin>
// 输出：int32 count; 每个种子 int32 cx,cz,count（区块坐标；窗口 15×15、覆盖率 0.20、
//       每带 512、最多 4000、种子间距 16 区块）。
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <queue>
#include <unordered_map>
#include <vector>
#include <vector>

struct Cand { int count; int cx; int cz; };
static bool better(const Cand &a, const Cand &b) {
    if (a.count != b.count) return a.count > b.count;
    if (a.cx != b.cx) return a.cx < b.cx;
    return a.cz < b.cz;
}
static bool worse(const Cand &a, const Cand &b) { return better(a, b); }

int main(int argc, char **argv) {
    if (argc < 4) { std::fprintf(stderr, "usage: prescan_seedgen <raw> <radius> <out.bin>\n"); return 2; }
    const int radius = std::atoi(argv[2]);
    const int size = radius * 2;
    const int rowBytes = size / 8;
    FILE *f = std::fopen(argv[1], "rb");
    if (!f) { std::perror("open raw"); return 1; }
    std::fseek(f, 0, SEEK_END);
    const long total = std::ftell(f);
    std::fseek(f, 0, SEEK_SET);
    if (total != static_cast<long>(size) * rowBytes) { std::fprintf(stderr, "raw size mismatch\n"); return 1; }
    std::vector<uint8_t> raw(static_cast<size_t>(total));
    if (std::fread(raw.data(), 1, raw.size(), f) != raw.size()) { std::fprintf(stderr, "read failed\n"); return 1; }
    std::fclose(f);

    const int g = 15;
    const int minX = -radius, maxX = radius - 1;   // 与 cache pack 的 2*radius 区块对齐
    const int minZ = -radius, maxZ = radius - 1;
    const int axMin = minX, axMax = maxX - g + 1;
    const int azMin = minZ, azMax = maxZ - g + 1;
    const int regionW = maxX - minX + 1;
    const int thr = static_cast<int>(std::ceil(0.20 * g * g));
    const int bandRows = 4096;

    auto rowBit = [&](int z, int x) -> int {
        const int col = x - minX;
        const int row = z - minZ;
        return (raw[static_cast<size_t>(row) * rowBytes + (col >> 3)] >> (col & 7)) & 1;
    };

    std::vector<Cand> all;
    std::vector<int> colSum(regionW, 0);
    std::vector<double> dummy;
    const int bands = (azMax - azMin) / bandRows + 1;
    for (int band = 0; band < bands; ++band) {
        const int az0 = azMin + band * bandRows;
        const int az1 = std::min(azMax, az0 + bandRows - 1);
        std::fill(colSum.begin(), colSum.end(), 0);
        auto accumulate = [&](int z, int delta) {
            for (int x = 0; x < regionW; ++x) colSum[x] += delta * rowBit(z, minX + x);
        };
        for (int z = az0; z < az0 + g; ++z) accumulate(z, +1);
        std::priority_queue<Cand, std::vector<Cand>, decltype(&worse)> heap(&worse);
        const int topLeftCols = axMax - axMin + 1;
        for (int z = az0; z <= az1; ++z) {
            if (z > az0) {
                accumulate(z - 1, -1);
                accumulate(z + g - 1, +1);
            }
            int acc = 0;
            for (int x = 0; x < g; ++x) acc += colSum[x];
            const int cz = z + g / 2;
            for (int x = 0; x < topLeftCols; ++x) {
                if (x > 0) acc += colSum[x + g - 1] - colSum[x - 1];
                if (acc < thr) continue;
                Cand c{acc, axMin + x + g / 2, cz};
                if (static_cast<int>(heap.size()) < 512) heap.push(c);
                else if (better(c, heap.top())) { heap.pop(); heap.push(c); }
            }
        }
        while (!heap.empty()) { all.push_back(heap.top()); heap.pop(); }
    }
    std::sort(all.begin(), all.end(), better);
    std::vector<Cand> out;
    const int sep = 16;
    std::unordered_map<int64_t, std::vector<int>> occupied;
    for (const Cand &c : all) {
        if (out.size() >= 4000) break;
        const int gx = static_cast<int>(std::floor(static_cast<double>(c.cx) / sep));
        const int gz = static_cast<int>(std::floor(static_cast<double>(c.cz) / sep));
        bool far = true;
        for (int dz = -1; dz <= 1 && far; ++dz)
            for (int dx = -1; dx <= 1 && far; ++dx) {
                const int64_t key = (static_cast<int64_t>(gx + dx) << 32) ^ static_cast<uint32_t>(gz + dz);
                auto it = occupied.find(key);
                if (it == occupied.end()) continue;
                for (int idx : it->second) {
                    const int ddx = out[idx].cx - c.cx;
                    const int ddz = out[idx].cz - c.cz;
                    if (ddx * ddx + ddz * ddz < sep * sep) { far = false; break; }
                }
            }
        if (!far) continue;
        out.push_back(c);
        occupied[(static_cast<int64_t>(gx) << 32) ^ static_cast<uint32_t>(gz)].push_back(static_cast<int>(out.size() - 1));
    }
    FILE *o = std::fopen(argv[3], "wb");
    if (!o) { std::perror("open out"); return 1; }
    const int32_t n = static_cast<int32_t>(out.size());
    std::fwrite(&n, 4, 1, o);
    for (const Cand &c : out) {
        int32_t v[3] = {c.cx, c.cz, c.count};
        std::fwrite(v, 4, 3, o);
    }
    std::fclose(o);
    std::printf("radius=%d seeds=%d first=(%d,%d,count=%d)\n", radius, n,
                out.empty() ? 0 : out[0].cx, out.empty() ? 0 : out[0].cz,
                out.empty() ? 0 : out[0].count);
    return 0;
}
