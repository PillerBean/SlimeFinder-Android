// farm_pipeline.cpp — 桌面算法对照：预筛种子 → AfkPlanner 精修 → BedrockFarm 分层评估
// 用法：farm_pipeline <seed> <prescan.bin> <rangeHalf> [topN=32] [minSep=8] [sim=8] [versionLabel=26.60-26.66]
#include "core/AfkPlanner.h"
#include "core/BedrockFarm.h"
#include "core/BiomeMap.h"
#include "core/SlimeEngine.h"

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <string>
#include <vector>

int main(int argc, char **argv) {
    if (argc < 4) {
        std::fprintf(stderr, "usage: farm_pipeline <seed> <prescan.bin> <rangeHalf> [topN] [minSep] [sim] [label]\n");
        return 2;
    }
    const int64_t seed = std::strtoll(argv[1], nullptr, 10);
    const int range = std::atoi(argv[3]);
    const int topN = argc >= 5 ? std::atoi(argv[4]) : 32;
    const int minSep = argc >= 6 ? std::atoi(argv[5]) : 8;
    const int sim = argc >= 7 ? std::atoi(argv[6]) : 8;
    const std::string label = argc >= 8 ? argv[7] : "26.60-26.66";

    std::vector<slime::PrescanSeed> seeds;
    {
        std::ifstream in(argv[2], std::ios::binary);
        if (!in) { std::fprintf(stderr, "cannot open seeds\n"); return 1; }
        int32_t n = 0;
        in.read(reinterpret_cast<char *>(&n), 4);
        for (int i = 0; i < n; ++i) {
            int32_t v[3];
            in.read(reinterpret_cast<char *>(v), 12);
            if (std::abs(v[0]) <= range && std::abs(v[1]) <= range)
                seeds.push_back(slime::PrescanSeed{v[0], v[1], v[2]});
        }
    }
    std::fprintf(stderr, "seeds in range=%zu\n", seeds.size());

    const auto pred = [seed](int x, int z) {
        return slime::SlimeEngine::isSlimeChunk(slime::Version::Bedrock, seed, x, z);
    };
    slime::AfkPlanOptions o;
    o.area = slime::Rect{-range, range, -range, range};
    o.radius = 128;
    o.innerRadius = 24;
    o.topN = topN;
    o.minSeparation = minSep;
    o.minCoverage = 0.0;
    o.scanStride = 0;
    if (!seeds.empty()) {
        o.seedCandidates.clear();
        for (const auto &s : seeds) o.seedCandidates.emplace_back(s.cx, s.cz);
    }
    const auto cands = slime::AfkPlanner::plan(o, pred);
    std::fprintf(stderr, "plan candidates=%zu\n", cands.size());
    for (size_t i = 0; i < cands.size() && i < 20; ++i) {
        std::fprintf(stderr, "PLANCAND %zu center=(%d,%d) blocks=%lld\n", i + 1,
                     cands[i].x, cands[i].z, static_cast<long long>(cands[i].coveredBlocks));
    }

    const int versionId = slime::defaultJavaVersionId();
    slime::BiomeMap biome;
    if (!biome.init(versionId, seed)) { std::fprintf(stderr, "biome init failed\n"); return 1; }
    slime::BedrockFarmOptions fo;
    fo.innerRadius = 24;
    fo.outerRadius = 128;
    fo.simDistance = sim;
    fo.biomeVersionId = versionId;
    fo.seed = seed;
    fo.versionLabel = label;
    struct Row { double avg; int cx, cz; int afkX, afkY, afkZ; int sulfur; int blocks; };
    std::vector<Row> rows;
    for (const auto &c : cands) {
        fo.centerX = c.x;
        fo.centerZ = c.z;
        const auto r = slime::BedrockFarmAnalyzer::analyze(fo, biome, pred);
        if (!r.valid) continue;
        rows.push_back(Row{r.averageEfficiency, c.x, c.z, r.afkX, r.afkY, r.afkZ, r.sulfurLayers,
                           static_cast<int>(c.coveredBlocks)});
    }
    std::sort(rows.begin(), rows.end(), [](const Row &a, const Row &b) { return a.avg > b.avg; });
    for (size_t i = 0; i < rows.size() && i < 12; ++i) {
        std::printf("RANK %zu avg=%.6f center=(%d,%d) afk=(%d,%d,%d) sulfur=%d blocks2d=%d\n",
                    i + 1, rows[i].avg, rows[i].cx, rows[i].cz, rows[i].afkX, rows[i].afkY,
                    rows[i].afkZ, rows[i].sulfur, rows[i].blocks);
    }
    if (!rows.empty()) {
        std::printf("BEST avg=%.6f center=(%d,%d) afk=(%d,%d,%d)\n", rows[0].avg, rows[0].cx,
                    rows[0].cz, rows[0].afkX, rows[0].afkY, rows[0].afkZ);
    }
    return 0;
}
