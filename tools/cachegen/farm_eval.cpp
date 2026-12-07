// farm_eval.cpp — 桌面 BedrockFarm 分层模型单点评估（用于与安卓结果对拍）
// 用法：farm_eval <seed> <centerX> <centerZ> [simDistance=8] [versionLabel=26.60-26.66]
#include "core/BedrockFarm.h"
#include "core/BiomeMap.h"
#include "core/SlimeEngine.h"

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>

int main(int argc, char **argv) {
    if (argc < 4) { std::fprintf(stderr, "usage: farm_eval <seed> <cx> <cz> [sim] [versionLabel]\n"); return 2; }
    const int64_t seed = std::strtoll(argv[1], nullptr, 10);
    const int cx = std::atoi(argv[2]);
    const int cz = std::atoi(argv[3]);
    const int sim = argc >= 5 ? std::atoi(argv[4]) : 8;
    const std::string versionLabel = argc >= 6 ? argv[5] : "26.60-26.66";
    const int versionId = slime::defaultJavaVersionId();
    slime::BiomeMap biome;
    if (!biome.init(versionId, seed)) { std::fprintf(stderr, "biome init failed\n"); return 1; }
    slime::BedrockFarmOptions fo;
    fo.centerX = cx;
    fo.centerZ = cz;
    fo.innerRadius = 24;
    fo.outerRadius = 128;
    fo.simDistance = sim;
    fo.biomeVersionId = versionId;
    fo.seed = seed;
    fo.versionLabel = versionLabel;
    const auto pred = [seed](int x, int z) {
        return slime::SlimeEngine::isSlimeChunk(slime::Version::Bedrock, seed, x, z);
    };
    const auto r = slime::BedrockFarmAnalyzer::analyze(fo, biome, pred);
    std::printf("valid=%d center=(%d,%d) afk=(%d,%d,%d) layers=%d validLayers=%d active=%d sulfur=%d avg=%.6f total=%.6f\n",
                r.valid ? 1 : 0, cx, cz, r.afkX, r.afkY, r.afkZ, r.layers, r.validLayers,
                r.activeLayers, r.sulfurLayers, r.averageEfficiency, r.totalEfficiency);
    return 0;
}
