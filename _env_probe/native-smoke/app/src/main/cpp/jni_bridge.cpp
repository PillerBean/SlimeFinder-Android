// jni_bridge.cpp - NDK/JNI 冒烟验证桥：cubiomes-bedrock 群系 + 基岩版史莱姆判定
#include <jni.h>
#include <cstdint>
#include <cstdio>

#include "generator.h"
#include "biomes.h"

namespace {

// 基岩版史莱姆区块：seed = low32(cx * 0x1F1F1F1F) ^ uint32(cz)
// 以 seed 作为 mt[0] 做 624 步 MT19937 初始化 -> twist -> 首次加扰输出 v
// 史莱姆 <=> v % 10 == 0
uint32_t bedrockSlimeSeed(int32_t cx, uint32_t czu)
{
    return static_cast<uint32_t>(static_cast<uint32_t>(cx) * 0x1F1F1F1Fu) ^ czu;
}

uint32_t mtFirstDraw(uint32_t seed)
{
    constexpr uint32_t N = 624;
    constexpr uint32_t M = 397;
    constexpr uint32_t MATRIX_A = 0x9908b0dfu;
    constexpr uint32_t UPPER = 0x80000000u;
    constexpr uint32_t LOWER = 0x7fffffffu;

    uint32_t mt[N];
    mt[0] = seed;
    for (uint32_t i = 1; i < N; ++i) {
        mt[i] = 1812433253u * (mt[i - 1] ^ (mt[i - 1] >> 30)) + i;
    }

    // 完整 twist 一次（第一块）
    for (uint32_t i = 0; i < N; ++i) {
        const uint32_t y = (mt[i] & UPPER) | (mt[(i + 1) % N] & LOWER);
        mt[i] = mt[(i + M) % N] ^ (y >> 1) ^ ((y & 1u) ? MATRIX_A : 0u);
    }

    uint32_t y = mt[0];
    y ^= y >> 11;
    y ^= (y << 7) & 0x9d2c5680u;
    y ^= (y << 15) & 0xefc60000u;
    y ^= y >> 18;
    return y;
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_example_nativesmoke_NativeBridge_biomeAt(JNIEnv*, jclass,
                                                  jlong seed, jint x, jint y, jint z, jint mcVersion)
{
    Generator g;
    setupGenerator(&g, static_cast<int>(mcVersion), 0);
    applySeed(&g, DIM_OVERWORLD, static_cast<uint64_t>(seed));
    return getBiomeAt(&g, 1, static_cast<int>(x), static_cast<int>(y), static_cast<int>(z));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_nativesmoke_NativeBridge_slimeAt(JNIEnv*, jclass, jint cx, jint cz)
{
    const uint32_t seed = bedrockSlimeSeed(cx, static_cast<uint32_t>(cz));
    return (mtFirstDraw(seed) % 10u == 0u) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_nativesmoke_NativeBridge_buildInfo(JNIEnv* env, jclass)
{
    char buf[256];
    std::snprintf(buf, sizeof(buf),
                  "%s %s / NDK %d / MC 1.21.60=%d / DIM_OVERWORLD=%d",
                  __VERSION__, __DATE__, __NDK_MAJOR__, MC_1_21_60, DIM_OVERWORLD);
    return env->NewStringUTF(buf);
}
