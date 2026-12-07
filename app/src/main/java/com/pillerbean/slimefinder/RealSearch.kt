package com.pillerbean.slimefinder

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

typealias Progress = (percent: Int, stage: String, found: Int) -> Unit

/** 真实数据搜索：图案搜索 + 单人农场（v3.16 多层模型，简化候选/挂机点枚举）。 */
object RealSearch {

    // ---------------- 图案搜索 ----------------

    fun patternSearch(world: SlimeWorld, state: AppState, progress: Progress,
                      cancelled: () -> Boolean): List<PatternWindow> {
        val base = state.pattern
        var rows = state.patternRows
        var cols = state.patternCols
        val rotations = if (state.directionLocked) listOf(base) else rotationsOf(base, rows, cols)
        val radius = state.patternRange.coerceIn(16, 16000)
        val matches = ArrayList<PatternWindow>()
        var doneCells = 0L
        rotations.forEachIndexed { rot, pat ->
            val pr = pat.size
            val pc = pat[0].size
            // 锚点：第一个“必须史莱姆”格
            var anchorR = 0
            var anchorC = 0
            var foundAnchor = false
            for (r in 0 until pr) for (c in 0 until pc) {
                if (!foundAnchor && pat[r][c] == 2) { anchorR = r; anchorC = c; foundAnchor = true }
            }
            if (!foundAnchor) return@forEachIndexed
            val minCx = max(-radius, world.minCx) - anchorC
            val maxCx = min(radius, world.maxCx) - anchorC
            val minCz = max(-radius, world.minCz) - anchorR
            val maxCz = min(radius, world.maxCz) - anchorR
            if (minCx > maxCx || minCz > maxCz) return@forEachIndexed
            for (cz in minCz..maxCz) {
                if (cancelled()) return matches.sortedBy { it.distance }.take(state.patternTarget)
                for (cx in minCx..maxCx) {
                    doneCells++
                    if (!world.isSlime(cx + anchorC, cz + anchorR)) continue
                    if (matchAt(world, pat, cx, cz)) {
                        matches.add(PatternWindow(
                            rank = 0,
                            minChunkX = cx,
                            maxChunkX = cx + pc - 1,
                            minChunkZ = cz,
                            maxChunkZ = cz + pr - 1,
                            centerBlockX = (cx + pc / 2) * 16 + 8,
                            centerBlockZ = (cz + pr / 2) * 16 + 8,
                            distance = hypot((cx + pc / 2).toDouble(), (cz + pr / 2).toDouble()).roundToInt(),
                            coveragePercent = 100
                        ))
                    }
                }
                if ((cz and 63) == 0) {
                    val pct = ((doneCells.toDouble() / (rotations.size.toDouble() *
                        max(1, (maxCx - minCx + 1).toLong() * (maxCz - minCz + 1)))) * 100).toInt()
                    progress(pct.coerceIn(0, 99), if (rot > 0) "阶段 2/3 · 旋转变体 $rot" else "阶段 1/3 · 比对图案",
                        matches.size)
                }
            }
        }
        val sorted = matches.distinctBy { it.minChunkX to it.minChunkZ }.sortedBy { it.distance }
        return sorted.take(state.patternTarget).mapIndexed { i, p -> p.copy(rank = i + 1) }
    }

    private fun matchAt(world: SlimeWorld, pat: Array<IntArray>, left: Int, top: Int): Boolean {
        for (r in pat.indices) {
            val row = pat[r]
            for (c in row.indices) {
                when (row[c]) {
                    2 -> if (!world.isSlime(left + c, top + r)) return false
                    1 -> if (world.isSlime(left + c, top + r)) return false
                    else -> {}
                }
            }
        }
        return true
    }

    private fun rotationsOf(base: Array<IntArray>, rows: Int, cols: Int): List<Array<IntArray>> {
        val r90 = Array(cols) { r -> IntArray(rows) { c -> base[rows - 1 - c][r] } }
        val r180 = Array(rows) { r -> IntArray(cols) { c -> base[rows - 1 - r][cols - 1 - c] } }
        val r270 = Array(cols) { r -> IntArray(rows) { c -> base[c][cols - 1 - r] } }
        return listOf(base, r90, r180, r270)
    }

    // ---------------- 单人农场（v3.16 多层模型） ----------------

    /** 版本机制 profile：1.18+ 负 Y/26 层，26.30+ 硫方怪竞争。 */
    fun versionInfo(versionIndex: Int): Triple<Boolean, Boolean, Int> {
        val modern = versionIndex <= BEDROCK_VERSIONS.indexOf("1.18")
        val sulfur = versionIndex <= BEDROCK_VERSIONS.indexOf("26.30")
        val layers = if (modern) 26 else 10
        return Triple(modern, sulfur, layers)
    }

    fun farmSearch(world: SlimeWorld, state: AppState, progress: Progress,
                   cancelled: () -> Boolean): List<FarmCandidate> {
        val seed = state.seed.toLongOrNull() ?: 0L
        val versionLabel = BEDROCK_VERSIONS[state.versionIndex]
        val (modern, hasSulfur, layers) = versionInfo(state.versionIndex)
        val floorStart = if (modern) -64 else 0
        val inner = 24
        val outer = if (state.simDistance <= 4) 44 else 128
        val cacheRadius = world.radiusChunks
        val maxFarmChunks = ((cacheRadius * 16 - outer) / 16).coerceAtLeast(64)
        val rangeChunks = state.farmRange.coerceIn(64, maxFarmChunks)
        val rangeBlocks = rangeChunks * 16

        // 1) 候选初筛：网格扫描 + 环带史莱姆覆盖
        var step = max(64, 2 * rangeBlocks / 64)
        step = (step / 16) * 16
        var gridN = (2 * rangeBlocks / step + 1).toLong()
        while (gridN * gridN > 20000) {
            step += 64
            gridN = (2 * rangeBlocks / step + 1).toLong()
        }
        val coarse = ArrayList<Triple<Int, Int, Int>>() // bx, bz, coverage
        val totalCells = (gridN * gridN).toDouble()
        var scanned = 0L
        var bz = -rangeBlocks
        while (bz <= rangeBlocks) {
            if (cancelled()) return emptyList()
            var bx = -rangeBlocks
            while (bx <= rangeBlocks) {
                val cov = ringCoverage(world, bx, bz, inner, outer)
                if (cov > 0) coarse.add(Triple(bx, bz, cov))
                scanned++
                bx += step
            }
            progress(((scanned / totalCells) * 15).toInt().coerceIn(0, 15),
                "阶段 1/3 · 环带覆盖初筛", coarse.size)
            bz += step
        }
        android.util.Log.i("SlimeFinder", "farm coarse=" + coarse.size + " step=" + step +
            " rangeBlocks=" + rangeBlocks + " ring=" + inner + ".." + outer)
        if (coarse.isEmpty()) return emptyList()
        coarse.sortByDescending { it.third }
        // 最小间距 24 方块
        val picked = ArrayList<Triple<Int, Int, Int>>()
        for (c in coarse) {
            var ok = true
            for (p in picked) {
                val dx = (c.first - p.first).toLong()
                val dz = (c.second - p.second).toLong()
                if (dx * dx + dz * dz < 24L * 24L) { ok = false; break }
            }
            if (ok) { picked.add(c); if (picked.size >= 24) break }
        }

        if (Native.available) {
            android.util.Log.i("SlimeFinder", "native setWorld=" +
                Native.setWorld(seed, versionLabel))
        }

        // 2) 逐层群系/硫方怪 + 挂机点枚举
        val results = ArrayList<FarmCandidate>(picked.size)
        picked.forEachIndexed { idx, cand ->
            if (cancelled()) return results.sortedByDescending { it.averageEfficiency }
                .mapIndexed { i, c -> c.copy(rank = i + 1) }
            val bx = cand.first
            val bz = cand.second
            val ringSlime = ringSlimeChunks(world, bx, bz, inner, outer)
            if (ringSlime.isEmpty()) {
                progress(15 + (idx + 1) * 85 / picked.size, "阶段 2/3 · 逐层群系与权重", results.size)
                return@forEachIndexed
            }
            val layerArea = DoubleArray(layers)
            val layerWeights = Array(layers) { DoubleArray(ringSlime.size) }
            var sulfurLayers = 0
            for (li in 0 until layers) {
                val spawnY = floorStart + 1 + li * 4
                val xs = IntArray(ringSlime.size) { ringSlime[it].first * 16 + 8 }
                val ys = IntArray(ringSlime.size) { spawnY }
                val zs = IntArray(ringSlime.size) { ringSlime[it].second * 16 + 8 }
                val ids = if (Native.available) Native.biomeBatch(xs, ys, zs) else null
                var sulfurHere = false
                for (ci in ringSlime.indices) {
                    val id = ids?.getOrNull(ci) ?: -1
                    val w = if (Native.available && id >= 0) {
                        Native.bedrockWeight(id, hasSulfur)
                    } else 1.0
                    if (hasSulfur && id == 187) sulfurHere = true
                    layerWeights[li][ci] = w
                    layerArea[li] += w * 256.0
                }
                if (sulfurHere) sulfurLayers++
                if (cancelled()) return@forEachIndexed
            }
            // 挂机点 Y：枚举各层 spawnY（简化：X/Z 固定在候选中心）
            var bestTotal = 0.0
            var bestAfkY = floorStart + 1
            var bestActive = 0
            for (afkLayer in 0 until layers) {
                val afkY = floorStart + 1 + afkLayer * 4
                var total = 0.0
                var active = 0
                for (li in 0 until layers) {
                    val dy = (floorStart + 1 + li * 4 - afkY).toDouble()
                    var layerSum = 0.0
                    for (ci in ringSlime.indices) {
                        val dx = (ringSlime[ci].first * 16 + 8 - bx).toDouble()
                        val dz = (ringSlime[ci].second * 16 + 8 - bz).toDouble()
                        val d2 = dx * dx + dy * dy + dz * dz
                        if (d2 >= inner.toDouble() * inner && d2 <= outer.toDouble() * outer) {
                            layerSum += layerWeights[li][ci] * 256.0
                        }
                    }
                    if (layerSum > 0) active++
                    total += layerSum
                }
                if (total > bestTotal + 1e-9) {
                    bestTotal = total
                    bestAfkY = afkY
                    bestActive = active
                }
            }
            val validLayers = layerArea.count { it > 0.0 }
            if (bestTotal <= 0.0) {
                // 兜底：用最接近中心层的覆盖
                bestTotal = layerArea.sum()
                bestActive = validLayers
                bestAfkY = floorStart + 1 + (layers / 2) * 4
            }
            results.add(FarmCandidate(
                rank = 0,
                averageEfficiency = (bestTotal / layers).roundToInt(),
                layersTotal = layers,
                validLayers = validLayers,
                activeLayers = bestActive,
                sulfurLayers = sulfurLayers,
                afkX = bx,
                afkY = bestAfkY,
                afkZ = bz,
                farmCenterChunkX = Math.floorDiv(bx, 16),
                farmCenterChunkZ = Math.floorDiv(bz, 16),
                distance = hypot(bx.toDouble(), bz.toDouble()).roundToInt()
            ))
            progress(15 + (idx + 1) * 85 / picked.size,
                "阶段 3/3 · 枚举最佳挂机点", results.size)
        }
        return results.sortedByDescending { it.averageEfficiency }
            .take(state.farmTarget)
            .mapIndexed { i, c -> c.copy(rank = i + 1) }
    }

    /** 环带内史莱姆区块的覆盖面积（每区块 256 格）。 */
    private fun ringCoverage(world: SlimeWorld, bx: Int, bz: Int, inner: Int, outer: Int): Int {
        var n = 0
        val cx0 = Math.floorDiv(bx - outer, 16)
        val cx1 = Math.floorDiv(bx + outer, 16)
        val cz0 = Math.floorDiv(bz - outer, 16)
        val cz1 = Math.floorDiv(bz + outer, 16)
        val inner2 = inner.toLong() * inner
        val outer2 = outer.toLong() * outer
        for (cz in cz0..cz1) for (cx in cx0..cx1) {
            val dx = (cx * 16 + 8 - bx).toLong()
            val dz = (cz * 16 + 8 - bz).toLong()
            val d2 = dx * dx + dz * dz
            if (d2 < inner2 || d2 > outer2) continue
            if (world.isSlime(cx, cz)) n++
        }
        return n * 256
    }

    private fun ringSlimeChunks(world: SlimeWorld, bx: Int, bz: Int, inner: Int, outer: Int):
        List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>(32)
        val cx0 = Math.floorDiv(bx - outer, 16)
        val cx1 = Math.floorDiv(bx + outer, 16)
        val cz0 = Math.floorDiv(bz - outer, 16)
        val cz1 = Math.floorDiv(bz + outer, 16)
        val inner2 = inner.toLong() * inner
        val outer2 = outer.toLong() * outer
        for (cz in cz0..cz1) for (cx in cx0..cx1) {
            val dx = (cx * 16 + 8 - bx).toLong()
            val dz = (cz * 16 + 8 - bz).toLong()
            val d2 = dx * dx + dz * dz
            if (d2 < inner2 || d2 > outer2) continue
            if (world.isSlime(cx, cz)) out.add(cx to cz)
        }
        return out
    }
}
