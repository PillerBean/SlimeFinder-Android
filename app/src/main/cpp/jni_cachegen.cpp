// jni_cachegen.cpp — 设备端史莱姆缓存生成（不依赖内置 pack，用于构建 ±16384/±65536 等更大档位）
//
// 判定公式（与桌面 SlimeEngine/FastMt 逐位一致）：
//   seed = low32(cx * 0x1F1F1F1F) ^ uint32(cz)
//   以 seed 为 mt[0] 初始化 MT19937，取首次加扰输出 v，v % 10 == 0 即史莱姆区块
// 采用 FastMt 的代数捷径：只需 init 链上的 mt[0]/mt[1]/mt[397]（396 步递推），
// 再按 twist 第一迭代公式得到首次输出；8 条链交替以隐藏乘法依赖延迟。

#include <jni.h>

#include <atomic>
#include <cstdint>
#include <thread>
#include <vector>

namespace {

constexpr uint32_t kSeedMul = 0x1F1F1F1FU;
constexpr uint32_t kMtInitMul = 1812433253U;
constexpr uint32_t kTwistMagic = 0x9908B0DFU;
constexpr uint32_t kMtIndex397 = 397;
constexpr int kLanes = 8;

inline uint32_t umul32Lo(uint32_t a, uint32_t b) noexcept
{
    return static_cast<uint32_t>(static_cast<uint64_t>(a) * b);
}

inline uint32_t temper32(uint32_t v) noexcept
{
    v ^= (v >> 11);
    v ^= (v << 7) & 0x9D2C5680U;
    v ^= (v << 15) & 0xEFC60000U;
    v ^= (v >> 18);
    return v;
}

inline uint8_t slimeFromSeed(uint32_t seed) noexcept
{
    const uint32_t m0 = seed;
    const uint32_t m1 = kMtInitMul * (m0 ^ (m0 >> 30)) + 1U;
    uint32_t cur = m1;
    for (uint32_t i = 2; i <= kMtIndex397; ++i) {
        cur = kMtInitMul * (cur ^ (cur >> 30)) + i;
    }
    const uint32_t y = (m0 & 0x80000000U) | (m1 & 0x7FFFFFFFU);
    const uint32_t v = cur ^ (y >> 1) ^
        (kTwistMagic & static_cast<uint32_t>(-static_cast<int32_t>(y & 1U)));
    return (temper32(v) % 10U) == 0U ? 1 : 0;
}

// 生成一行 count 个区块的 0/1 位图（out 长度 = count）
inline void scanRow(int32_t cx0, uint32_t czu, int32_t count, uint8_t *out) noexcept
{
    int32_t i = 0;
    while (i + kLanes <= count) {
        uint32_t m0[kLanes], m1[kLanes], cur[kLanes];
        for (int j = 0; j < kLanes; ++j) {
            m0[j] = umul32Lo(static_cast<uint32_t>(cx0 + i + j), kSeedMul) ^ czu;
            m1[j] = kMtInitMul * (m0[j] ^ (m0[j] >> 30)) + 1U;
            cur[j] = m1[j];
        }
        for (uint32_t it = 2; it <= kMtIndex397; ++it) {
            for (int j = 0; j < kLanes; ++j) {
                cur[j] = kMtInitMul * (cur[j] ^ (cur[j] >> 30)) + it;
            }
        }
        for (int j = 0; j < kLanes; ++j) {
            const uint32_t y = (m0[j] & 0x80000000U) | (m1[j] & 0x7FFFFFFFU);
            const uint32_t v = cur[j] ^ (y >> 1) ^
                (kTwistMagic & static_cast<uint32_t>(-static_cast<int32_t>(y & 1U)));
            out[i + j] = (temper32(v) % 10U) == 0U ? 1 : 0;
        }
        i += kLanes;
    }
    for (; i < count; ++i) {
        out[i] = slimeFromSeed(umul32Lo(static_cast<uint32_t>(cx0 + i), kSeedMul) ^ czu);
    }
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pillerbean_slimefinder_Native_generateSlimeTile(
    JNIEnv *env, jobject, jint minCx, jint minCz, jint tileChunks, jbyteArray outArray)
{
    if (!outArray || tileChunks <= 0 || tileChunks > 4096) return JNI_FALSE;
    const int rowBytes = tileChunks / 8;
    const jsize outSize = env->GetArrayLength(outArray);
    if (outSize != tileChunks * rowBytes) return JNI_FALSE;

    jbyte *out = env->GetByteArrayElements(outArray, nullptr);
    if (!out) return JNI_FALSE;
    auto *dst = reinterpret_cast<uint8_t *>(out);

    unsigned hw = std::thread::hardware_concurrency();
    if (hw == 0) hw = 4;
    int nThreads = static_cast<int>(hw);
    if (nThreads > 8) nThreads = 8;
    if (nThreads < 1) nThreads = 1;

    std::atomic<int> next{0};
    auto worker = [&]() {
        std::vector<uint8_t> row(static_cast<size_t>(tileChunks));
        while (true) {
            const int z = next.fetch_add(1, std::memory_order_relaxed);
            if (z >= tileChunks) break;
            const uint32_t czu = static_cast<uint32_t>(minCz + z);
            scanRow(minCx, czu, tileChunks, row.data());
            uint8_t *dstRow = dst + static_cast<size_t>(z) * rowBytes;
            for (int b = 0; b < rowBytes; ++b) {
                uint8_t v = 0;
                const int base = b * 8;
                for (int k = 0; k < 8; ++k) {
                    v |= static_cast<uint8_t>(row[base + k] << k);
                }
                dstRow[b] = static_cast<uint8_t>(v);
            }
        }
    };

    std::vector<std::thread> threads;
    threads.reserve(static_cast<size_t>(nThreads));
    for (int t = 1; t < nThreads; ++t) threads.emplace_back(worker);
    worker();
    for (auto &th : threads) th.join();

    env->ReleaseByteArrayElements(outArray, out, 0);
    return JNI_TRUE;
}
