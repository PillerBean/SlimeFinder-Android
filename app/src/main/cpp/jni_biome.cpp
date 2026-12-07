// jni_biome.cpp — 安卓 JNI 桥：cubiomes-bedrock 群系 + 基岩群系刷怪权重
//
// 提供：
//   setWorld(seed, versionLabel)  初始化/切换群系生成器（1.18+ 支持三维 Y 采样）
//   biomeAt(x, y, z)              单点群系 id
//   biomeBatch(xs, ys, zs)        批量群系 id（一次 JNI 调用，后台线程用）
//   bedrockWeight(biomeId, hasSulfurCube)
//   buildInfo()
//
// 线程安全：生成器有状态，所有访问都加互斥锁；搜索在后台线程、地图在主线程共用。

#include <jni.h>

#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <cstdlib>
#include <string>
#include <vector>

#include "generator.h"
#include "biomes.h"

namespace {

struct WorldState {
    Generator g;
    bool valid = false;
    int mcVersion = 0;
    uint64_t seed = 0;
    std::mutex mutex;
};

WorldState &world()
{
    static WorldState w;
    return w;
}

int mapVersion(const std::string &label)
{
    // 与桌面 kBedrockBiomeVersions.queryLabel 对齐（26.20 实验版不入正式列表，但保留映射）
    if (label == "1.0") return MC_1_0;
    if (label == "1.1") return MC_1_1;
    if (label == "1.2") return MC_1_2;
    if (label == "1.4" || label == "1.4-1.6") return MC_1_4;
    if (label == "1.7" || label == "1.7-1.13") return MC_1_7;
    if (label == "1.14") return MC_1_14;
    if (label == "1.16" || label == "1.16-1.17.30") return MC_1_16;
    if (label == "1.18") return MC_1_18;
    if (label == "1.19") return MC_1_19;
    if (label == "1.20" || label == "1.20-1.21") return MC_1_20;
    if (label == "1.21.50") return MC_1_21_50;
    if (label == "1.21.60" || label == "1.21.60-26.10") return MC_1_21_60;
    if (label == "26.20") return MC_26_20;
    if (label == "26.30") return MC_26_30;
    if (label == "26.40" || label == "26.40-26.50") return MC_26_40;
    if (label == "26.50") return MC_26_50;
    if (label == "26.60" || label == "26.60-26.66") return MC_26_60;
    return MC_UNDEF;
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pillerbean_slimefinder_Native_setWorld(JNIEnv *env, jobject, jlong seed,
                                                jstring versionLabel)
{
    if (!versionLabel) return JNI_FALSE;
    const char *chars = env->GetStringUTFChars(versionLabel, nullptr);
    std::string label(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(versionLabel, chars);

    const int mc = mapVersion(label);
    if (mc == MC_UNDEF) return JNI_FALSE;

    WorldState &w = world();
    std::lock_guard<std::mutex> lock(w.mutex);
    setupGenerator(&w.g, mc, 0);
    applySeed(&w.g, DIM_OVERWORLD, static_cast<uint64_t>(seed));
    w.valid = true;
    w.mcVersion = mc;
    w.seed = static_cast<uint64_t>(seed);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pillerbean_slimefinder_Native_biomeAt(JNIEnv *, jobject, jint x, jint y, jint z)
{
    WorldState &w = world();
    std::lock_guard<std::mutex> lock(w.mutex);
    if (!w.valid) return -1;
    return getBiomeAt(&w.g, 1, static_cast<int>(x), static_cast<int>(y), static_cast<int>(z));
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_pillerbean_slimefinder_Native_biomeBatch(JNIEnv *env, jobject, jintArray xs,
                                                  jintArray ys, jintArray zs)
{
    WorldState &w = world();
    std::lock_guard<std::mutex> lock(w.mutex);
    if (!w.valid || !xs || !ys || !zs) return nullptr;
    const jsize n = env->GetArrayLength(xs);
    if (env->GetArrayLength(ys) != n || env->GetArrayLength(zs) != n) return nullptr;

    std::vector<jint> xbuf(n), ybuf(n), zbuf(n), out(n);
    env->GetIntArrayRegion(xs, 0, n, xbuf.data());
    env->GetIntArrayRegion(ys, 0, n, ybuf.data());
    env->GetIntArrayRegion(zs, 0, n, zbuf.data());
    for (jsize i = 0; i < n; ++i) {
        out[i] = getBiomeAt(&w.g, 1, xbuf[i], ybuf[i], zbuf[i]);
    }
    jintArray result = env->NewIntArray(n);
    if (result) env->SetIntArrayRegion(result, 0, n, out.data());
    return result;
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_pillerbean_slimefinder_Native_bedrockWeight(JNIEnv *, jobject, jint biomeId,
                                                     jboolean hasSulfurCube)
{
    switch (biomeId) {
    case river:
    case mushroom_fields:
    case mushroom_field_shore:
    case deep_dark:
        return 0.0;
    case sulfur_caves:
        // 基岩版权重表：硫磺洞穴本身仍是 1.0（不刷群系除外）；
        // 26.30+ 的硫方怪竞争系数 P=0.4 由 BedrockFarm 层叠加，不能在这里重复乘。
        return 1.0;
    default:
        return 1.0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_pillerbean_slimefinder_Native_buildInfo(JNIEnv *env, jobject)
{
    char buf[256];
    std::snprintf(buf, sizeof(buf), "cubiomes-bedrock %s / NDK %d / MC newest=%d",
                  __VERSION__, __NDK_MAJOR__, static_cast<int>(MC_NEWEST));
    return env->NewStringUTF(buf);
}
// 批量生成群系区域（地图瓦片用）：scale=16（16 方块/格）或 4，y/sy 取地表近似。
// 返回 sx*sz 个群系 id（行优先 z*sx+x）。
extern "C" JNIEXPORT jintArray JNICALL
Java_com_pillerbean_slimefinder_Native_biomeArea(JNIEnv *env, jobject, jint scale,
                                                 jint x, jint z, jint sx, jint sz)
{
    WorldState &w = world();
    std::lock_guard<std::mutex> lock(w.mutex);
    if (!w.valid || sx <= 0 || sz <= 0 || sx > 4096 || sz > 4096) return nullptr;
    // 注意：cubiomes 的 Range.x/z 是「缩放后坐标」，不是方块坐标。
    // 桌面 BiomeMap::genAreaAtY 同样用 cellCoord(blockX, scale) = floorDiv(blockX, scale)。
    const int s = (scale == 1 || scale == 4 || scale == 16 || scale == 64) ? scale : 4;
    auto cellCoord = [](int v, int sc) {
        return v >= 0 ? v / sc : -(((-v) + sc - 1) / sc);
    };
    Range r = {};
    r.scale = s;
    r.x = cellCoord(static_cast<int>(x), s);
    r.z = cellCoord(static_cast<int>(z), s);
    r.sx = static_cast<int>(sx);
    r.sz = static_cast<int>(sz);
    r.y = (s == 1) ? 63 : 15; // 非 1:1 比例时 y 按 1:4 解释（15 ≈ 地表附近）
    r.sy = 1;
    int *cache = allocCache(&w.g, r);
    if (!cache) return nullptr;
    const int rc = genBiomes(&w.g, cache, r);
    jintArray out = nullptr;
    if (rc == 0) {
        out = env->NewIntArray(static_cast<jsize>(sx) * sz);
        if (out) env->SetIntArrayRegion(out, 0, static_cast<jsize>(sx) * sz, cache);
    }
    std::free(cache);
    return out;
}
