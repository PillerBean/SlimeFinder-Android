package com.pillerbean.slimefinder

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 正式版 Bedrock 版本标签（源程序 kBedrockBiomeVersions 中排除 26.20 实验版）。 */
val BEDROCK_VERSIONS = listOf(
    "26.60-26.66",
    "26.40-26.50",
    "26.30",
    "1.21.60-26.10",
    "1.21.50",
    "1.20-1.21",
    "1.19",
    "1.18",
    "1.16-1.17.30",
    "1.14",
    "1.7-1.13",
    "1.4-1.6",
    "1.2",
    "1.1",
    "1.0"
)

data class FarmCandidate(
    val rank: Int,
    val averageEfficiency: Int,
    val layersTotal: Int,
    val validLayers: Int,
    val activeLayers: Int,
    val sulfurLayers: Int,
    val afkX: Int,
    val afkY: Int,
    val afkZ: Int,
    val farmCenterChunkX: Int,
    val farmCenterChunkZ: Int,
    val distance: Int
)

data class PatternWindow(
    val rank: Int,
    val minChunkX: Int,
    val maxChunkX: Int,
    val minChunkZ: Int,
    val maxChunkZ: Int,
    val centerBlockX: Int,
    val centerBlockZ: Int,
    val distance: Int,
    val coveragePercent: Int
)

/** 应用内共享状态（模拟数据阶段，全部为内存态）。 */
class AppState {
    var seed: String = ""
    var versionIndex: Int = 0
    var mode: Int = 0                       // 0 = 图案搜索，1 = 单人农场
    var directionLocked: Boolean = true
    var patternRows: Int = 7
    var patternCols: Int = 7
    /** 0 = 忽略，1 = 非史莱姆，2 = 史莱姆 */
    var pattern: Array<IntArray> = defaultPattern(7, 7)
    var patternTarget: Int = 100
    var patternRange: Int = 1024
    var lastSearchMs: Long = 0
    var lastSearchScanned: Long = 0
    var lastSearchSpeed: Double = 0.0
    var farmSortByDistance: Boolean = false
    var startChunkX: Int = 0
    var startChunkZ: Int = 0
    var farmTarget: Int = 10
    var simDistance: Int = 8
    var farmRange: Int = 1024
    var patternResults: List<PatternWindow> = emptyList()
    var farmResults: List<FarmCandidate> = emptyList()
    var selectedFarm: Int = 0
    var selectedPattern: Int = 0
    var lastSearchWasFarm: Boolean = false

    val hasResults: Boolean get() = if (lastSearchWasFarm) farmResults.isNotEmpty() else patternResults.isNotEmpty()

    companion object {
        fun defaultPattern(rows: Int, cols: Int): Array<IntArray> {
            val p = Array(rows) { IntArray(cols) { 0 } }
            // 默认 2x2 全绿
            for (r in 0 until minOf(2, rows)) for (c in 0 until minOf(2, cols)) p[r][c] = 2
            return p
        }
    }
}

object Mock {
    private fun mix(seed: Long, a: Long): Long {
        var x = seed xor (a * -0x61c8864680b583ebL)
        x = (x xor (x ushr 33)) * -0xae502812aa7333L
        x = (x xor (x ushr 29)) * -0x3b314601e57a13adL
        return x xor (x ushr 32)
    }

    private fun hash2(seed: Long, x: Int, z: Int): Long = mix(seed xor (x.toLong() shl 32), z.toLong())

    private fun seedOf(text: String): Long {
        if (text.isBlank()) return 0L
        return text.toLongOrNull() ?: text.hashCode().toLong()
    }

    private fun totalLayers(versionIndex: Int): Int {
        // 1.18 及更新：26 层；旧版：10 层
        val idx = BEDROCK_VERSIONS.indexOf("1.18")
        return if (versionIndex <= idx) 26 else 10
    }

    private fun isModern(versionIndex: Int): Boolean =
        versionIndex <= BEDROCK_VERSIONS.indexOf("1.18")

    private fun spawnOuter(sim: Int): Int = if (sim <= 4) 44 else 128

    fun farmResults(state: AppState): List<FarmCandidate> {
        val seed = seedOf(state.seed)
        val n = state.farmTarget.coerceIn(1, 50)
        val layers = totalLayers(state.versionIndex)
        val outer = spawnOuter(state.simDistance)
        val baseEff = if (isModern(state.versionIndex)) 2600.0 else 1200.0
        val list = ArrayList<FarmCandidate>(n)
        val centerX = (abs(hash2(seed, 7, 11)) % 20000).toInt() - 10000
        val centerZ = (abs(hash2(seed, 13, 17)) % 20000).toInt() - 10000
        for (i in 0 until n) {
            val h = hash2(seed, i * 31 + 5, i * 17 + 3)
            val ang = (h % 360) * Math.PI / 180.0
            val dist = 120 + (abs(hash2(seed, i * 7 + 1, i * 3 + 2)) % 3000).toInt()
            val cx = centerX + (Math.cos(ang) * dist).roundToInt()
            val cz = centerZ + (Math.sin(ang) * dist).roundToInt()
            val eff = (baseEff * (0.72 + (abs(h) % 1000) / 1000.0 * 0.28)).roundToInt()
            val valid = layers - (abs(hash2(seed, i + 9, 21)) % 4).toInt()
            val active = valid - (abs(hash2(seed, i + 19, 23)) % 3).toInt()
            val sulfur = if (isModern(state.versionIndex) && state.versionIndex == 0)
                (abs(hash2(seed, i + 29, 31)) % 5).toInt() else 0
            val afkY = if (isModern(state.versionIndex)) -64 + (abs(hash2(seed, i + 3, 4)) % 100).toInt()
            else 0 + (abs(hash2(seed, i + 3, 4)) % 40).toInt()
            list.add(
                FarmCandidate(
                    rank = i + 1,
                    averageEfficiency = eff,
                    layersTotal = layers,
                    validLayers = valid,
                    activeLayers = active,
                    sulfurLayers = sulfur,
                    afkX = cx,
                    afkY = afkY,
                    afkZ = cz,
                    farmCenterChunkX = floorDiv16(cx),
                    farmCenterChunkZ = floorDiv16(cz),
                    distance = hypot((i * 37).toDouble(), (i * 53).toDouble()).roundToInt()
                )
            )
        }
        return list.sortedByDescending { it.averageEfficiency }
            .mapIndexed { i, c -> c.copy(rank = i + 1) }
    }

    fun patternResults(state: AppState): List<PatternWindow> {
        val seed = seedOf(state.seed)
        val n = state.patternTarget.coerceIn(1, 200)
        val list = ArrayList<PatternWindow>(n)
        val centerCX = (abs(hash2(seed, 2, 3)) % 2000).toInt() - 1000
        val centerCZ = (abs(hash2(seed, 5, 7)) % 2000).toInt() - 1000
        for (i in 0 until n) {
            val h = hash2(seed, i + 11, i * 13 + 1)
            val cx = centerCX + (abs(h) % 400).toInt() - 200
            val cz = centerCZ + (abs(hash2(seed, i + 3, i + 5)) % 400).toInt() - 200
            val w = 1 + (abs(hash2(seed, i, 99)) % 3).toInt()
            val hh = 1 + (abs(hash2(seed, i + 7, 98)) % 3).toInt()
            list.add(
                PatternWindow(
                    rank = i + 1,
                    minChunkX = cx,
                    maxChunkX = cx + w,
                    minChunkZ = cz,
                    maxChunkZ = cz + hh,
                    centerBlockX = (cx + w) * 16 + 8,
                    centerBlockZ = (cz + hh) * 16 + 8,
                    distance = hypot((cx - centerCX).toDouble(), (cz - centerCZ).toDouble()).roundToInt(),
                    coveragePercent = 50 + (abs(h) % 50).toInt()
                )
            )
        }
        return list.sortedBy { it.distance }
            .mapIndexed { i, c -> c.copy(rank = i + 1) }
    }

    /** 地图群系底色（按 128 方块格生成，确定性）。 */
    fun biomeColor(seed: Long, blockX: Int, blockZ: Int): Int {
        val gx = floorDiv(blockX, 128)
        val gz = floorDiv(blockZ, 128)
        return when ((abs(hash2(seed, gx, gz)) % 7).toInt()) {
            0 -> 0xFFB8CFE0.toInt()
            1 -> 0xFFCFE0B4.toInt()
            2 -> 0xFFB7D49B.toInt()
            3 -> 0xFFBFDCCB.toInt()
            4 -> 0xFFE6DDBB.toInt()
            5 -> 0xFFCFE0B4.toInt()
            else -> 0xFFC3DBA3.toInt()
        }
    }

    fun slimeAt(blockChunkX: Int, blockChunkZ: Int): Boolean =
        (abs(mix(blockChunkX.toLong() shl 32 or (blockChunkZ.toLong() and 0xFFFFFFFFL), 0x1F1F1F1FL)) % 10L) == 0L

    fun isSlimeChunk(cx: Int, cz: Int): Boolean {
        val seed = (cx.toLong() * 0x1F1F1F1FL) xor (cz.toLong() and 0xFFFFFFFFL)
        return (abs(mix(seed, -0x61C8864680B583EBL)) % 10L) == 0L
    }

    fun floorDiv(a: Int, b: Int): Int = if (a >= 0) a / b else -((-a + b - 1) / b)
    fun floorDiv16(a: Int): Int = floorDiv(a, 16)
}
