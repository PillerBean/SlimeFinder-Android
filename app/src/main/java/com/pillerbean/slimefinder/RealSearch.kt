package com.pillerbean.slimefinder

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

typealias Progress = (stage: Int, stagePercent: Int, found: Int, scanned: Long, detail: String) -> Unit

/** 真实数据搜索：图案搜索 + 单人农场（v3.16 多层模型，口径对齐桌面 BedrockFarm）。 */
object RealSearch {

    private data class RingChunk(val cx: Int, val cz: Int, val area: Double)

    private data class FarmLayer(val spawnY: Int, val chunks: ArrayList<Pair<Int, Double>>)

    // ---------------- 图案搜索 ----------------

    fun patternSearch(world: SlimeWorld, state: AppState, progress: Progress,
                      cancelled: () -> Boolean): List<PatternWindow> {
        val base = state.pattern
        val rows = state.patternRows
        val cols = state.patternCols
        val rotations = if (state.directionLocked) listOf(base) else rotationsOf(base, rows, cols)
        val radius = state.patternRange.coerceIn(16, 65536)
        val matches = ArrayList<PatternWindow>()
        var doneCells = 0L
        var totalScanned = 0L
        rotations.forEachIndexed { rot, pat ->
            val pr = pat.size
            val pc = pat[0].size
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
            val rotSpan = max(1L, (maxCx - minCx + 1).toLong() * (maxCz - minCz + 1))
            doneCells = 0L
            for (cz in minCz..maxCz) {
                if (cancelled()) return finishPattern(matches, state, world, progress, totalScanned)
                for (cx in minCx..maxCx) {
                    doneCells++
                    totalScanned++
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
                            distance = hypot(
                                (cx + pc / 2).toDouble() - state.startChunkX,
                                (cz + pr / 2).toDouble() - state.startChunkZ
                            ).roundToInt(),
                            coveragePercent = 100
                        ))
                    }
                }
                if ((cz and 63) == 0) {
                    val local = (doneCells * 100 / rotSpan).toInt().coerceIn(0, 100)
                    val pct = ((rot * 100 + local) / rotations.size).coerceIn(0, 99)
                    progress(0, pct, matches.size, totalScanned, "比对图案 / 旋转变体 $rot")
                }
            }
        }
        progress(0, 100, matches.size, totalScanned, "比对图案")
        return finishPattern(matches, state, world, progress, totalScanned)
    }

    /** 桌面 BedrockRiverFilter 同口径：窗口中心 (x,z) 在 Y=38 处 river / 权重 0 群系剔除，frozen_river 保留。 */
    private fun finishPattern(matches: List<PatternWindow>, state: AppState,
                              world: SlimeWorld, progress: Progress,
                              scanned: Long): List<PatternWindow> {
        val (_, hasSulfur, _) = versionInfo(state.versionIndex)
        var kept: List<PatternWindow> = matches
        progress(1, 0, matches.size, scanned, "过滤河流/不可刷群系")
        if (Native.available && matches.isNotEmpty()) {
            val seed = state.seed.toLongOrNull()
            if (seed != null) {
                Native.setWorld(seed, BEDROCK_VERSIONS[state.versionIndex])
                val filtered = ArrayList<PatternWindow>(matches.size)
                matches.forEachIndexed { mi, m ->
                    if ((mi and 31) == 0) {
                        progress(1, mi * 100 / matches.size, matches.size, scanned,
                            "过滤河流/不可刷群系 $mi/${matches.size}")
                    }
                    val id = try {
                        Native.biomeAt(m.centerBlockX, 38, m.centerBlockZ)
                    } catch (t: Throwable) {
                        -1
                    }
                    if (id < 0) {
                        filtered.add(m)
                        return@forEachIndexed
                    }
                    val w = try {
                        Native.bedrockWeight(id, hasSulfur)
                    } catch (t: Throwable) {
                        1.0
                    }
                    if (id == 7 || w <= 0.0) return@forEachIndexed // river 或 蘑菇岛/深暗等 0 权重
                    filtered.add(m)
                }
                kept = filtered
                android.util.Log.i("SlimeFinder", "pattern river/biome filter: " +
                    (matches.size - filtered.size) + " removed")
            }
        }
        progress(1, 100, matches.size, scanned, "过滤河流/不可刷群系完成")
        val out = kept.distinctBy { it.minChunkX to it.minChunkZ }
            .sortedBy { it.distance }
            .take(state.patternTarget)
            .mapIndexed { i, p -> p.copy(rank = i + 1) }
        progress(2, 100, out.size, scanned, "排序并输出结果")
        return out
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

    // ---------------- 单人农场（v3.16 多层模型，对齐桌面 BedrockFarm） ----------------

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
        val (modern, hasSulfur, layersN) = versionInfo(state.versionIndex)
        val worldMin = if (modern) -64 else 0
        val inner = 24
        val outer = if (state.simDistance <= 4) 44 else 128
        val cacheRadius = world.radiusChunks
        val maxFarmChunks = ((cacheRadius * 16 - outer) / 16).coerceAtLeast(64)
        val rangeChunks = state.farmRange.coerceIn(64, min(65536, maxFarmChunks))
        val rangeBlocks = rangeChunks * 16

        val poolLimit = min(48, max(24, state.farmTarget * 3))
        val picked = ArrayList<Triple<Int, Int, Int>>()
        var coarseScanned = 0L
        if (rangeChunks <= 2048) {
            // 1) 区块级卷积粗扫（参照桌面 AfkPlanner::planChunkCoarse）：
            //    环带核 × 4 个子偏移 + 区块占用图，粗扫后对候选做多子偏移评估，再做 1 格局部精修。
            val k = (outer + 15) / 16
            val kk = 2 * k + 1
            val occOriginX = -rangeChunks - k
            val occOriginZ = -rangeChunks - k
            val occW = 2 * rangeChunks + 2 * k + 1
            val occ = ByteArray(occW * occW)
            val totalOcc = occW.toLong() * occW
            var occDone = 0L
            for (cz in occOriginZ until occOriginZ + occW) {
                if (cancelled()) return emptyList()
                val row = (cz - occOriginZ) * occW
                for (cx in occOriginX until occOriginX + occW) {
                    if (world.contains(cx, cz) && world.isSlime(cx, cz)) {
                        occ[row + (cx - occOriginX)] = 1
                    }
                }
                occDone += occW
                coarseScanned += occW
                if ((cz and 127) == 0) {
                    progress(0, (occDone * 100 / totalOcc).toInt().coerceIn(0, 100),
                        0, coarseScanned, "构建区块占用图")
                }
            }

            val kernSum = IntArray(kk * kk)
            val subOffsets = arrayOf(intArrayOf(0, 0), intArrayOf(8, 0), intArrayOf(0, 8), intArrayOf(8, 8))
            val outer2 = outer.toDouble() * outer
            val inner2 = inner.toDouble() * inner
            for (so in subOffsets) {
                val sx = so[0]
                val sz = so[1]
                for (dj in -k..k) {
                    for (di in -k..k) {
                        var cnt = 0
                        for (bz in 0 until 16) {
                            for (bx in 0 until 16) {
                                val dx = di * 16.0 + bx - sx + 0.5
                                val dz = dj * 16.0 + bz - sz + 0.5
                                val d2 = dx * dx + dz * dz
                                if (d2 <= outer2 && d2 >= inner2) cnt++
                            }
                        }
                        kernSum[(dj + k) * kk + (di + k)] += cnt
                    }
                }
            }

            var stride = 1
            while (true) {
                val side = 2 * rangeChunks / stride + 1
                if (side.toLong() * side <= 120000L) break
                stride++
            }
            val hits = ArrayList<Triple<Int, Int, Int>>()
            var cz = -rangeChunks
            var scannedRows = 0L
            val totalRows = (2L * rangeChunks / stride + 1)
            while (cz <= rangeChunks) {
                if (cancelled()) return emptyList()
                var cx = -rangeChunks
                while (cx <= rangeChunks) {
                    var score = 0
                    for (dj in -k..k) {
                        val occRow = (cz + dj - occOriginZ) * occW + (cx - k - occOriginX)
                        val krow = (dj + k) * kk
                        var di = -k
                        while (di <= k) {
                            if (occ[occRow + di + k] != 0.toByte()) score += kernSum[krow + di + k]
                            di++
                        }
                    }
                    if (score > 0) hits.add(Triple(score, cx, cz))
                    coarseScanned++
                    cx += stride
                }
                scannedRows++
                if ((scannedRows and 7L) == 0L) {
                    progress(0, (scannedRows * 100 / max(1L, totalRows)).toInt().coerceIn(0, 100),
                        hits.size, coarseScanned, "区块级卷积粗扫")
                }
                cz += stride
            }
            if (hits.isEmpty()) return emptyList()
            hits.sortByDescending { it.first }

            val seedLimit = min(hits.size, max(400, poolLimit * 24))
            val seedCands = ArrayList<Triple<Int, Int, Int>>(seedLimit)
            for (i in 0 until seedLimit) {
                val h = hits[i]
                var bestCov = -1
                var bestBx = h.second * 16
                var bestBz = h.third * 16
                for (so in subOffsets) {
                    val bx = h.second * 16 + so[0]
                    val bz = h.third * 16 + so[1]
                    val cov = ringCoverage(world, bx, bz, inner, outer)
                    if (cov > bestCov) {
                        bestCov = cov
                        bestBx = bx
                        bestBz = bz
                    }
                }
                seedCands.add(Triple(bestBx, bestBz, bestCov))
            }
            seedCands.sortByDescending { it.third }
            for (c in seedCands) {
                var ok = true
                for (p in picked) {
                    val dx = (c.first - p.first).toLong()
                    val dz = (c.second - p.second).toLong()
                    if (dx * dx + dz * dz < 24L * 24L) { ok = false; break }
                }
                if (ok) {
                    picked.add(c)
                    if (picked.size >= poolLimit) break
                }
            }
        } else {
            // 大范围（>2048 区块）退化到有界内存的网格粗扫（占用图会 O(n²) 过大）
            var step = max(256, 2 * rangeBlocks / 64)
            step = (step / 16) * 16
            var gridN = (2L * rangeBlocks / step + 1)
            while (gridN * gridN > 4000L) {
                step += 256
                gridN = (2L * rangeBlocks / step + 1)
            }
            val coarse = ArrayList<Triple<Int, Int, Int>>()
            val totalRows = (2 * rangeBlocks / step + 1).toLong()
            var rows = 0L
            var bz = -rangeBlocks
            while (bz <= rangeBlocks) {
                if (cancelled()) return emptyList()
                var bx = -rangeBlocks
                while (bx <= rangeBlocks) {
                    val cov = ringCoverage(world, bx, bz, inner, outer)
                    if (cov > 0) coarse.add(Triple(bx, bz, cov))
                    coarseScanned++
                    bx += step
                }
                rows++
                if ((rows and 3L) == 0L) {
                    progress(0, (rows * 100 / max(1L, totalRows)).toInt().coerceIn(0, 100),
                        coarse.size, coarseScanned, "大范围网格粗扫")
                }
                bz += step
            }
            coarse.sortByDescending { it.third }
            for (c in coarse) {
                var ok = true
                for (p in picked) {
                    val dx = (c.first - p.first).toLong()
                    val dz = (c.second - p.second).toLong()
                    if (dx * dx + dz * dz < 24L * 24L) { ok = false; break }
                }
                if (ok) {
                    picked.add(c)
                    if (picked.size >= poolLimit) break
                }
            }
        }
        if (picked.isEmpty()) return emptyList()

        if (Native.available) {
            Native.setWorld(seed, versionLabel)
        }

        // 2) 固定农场 footprint：逐区块 8×8 采样求环带内面积（与桌面 BedrockFarm 一致）
        // 3) 逐层群系/硫方怪 + 桌面同款 AFK 点粗细搜索（±64/step16 粗搜，再 ±8/±24 精修）
        val results = ArrayList<FarmCandidate>(picked.size)
        picked.forEachIndexed { idx, cand ->
            if (cancelled()) return results.sortedByDescending { it.averageEfficiency }
                .mapIndexed { i, c -> c.copy(rank = i + 1) }
            // 候选中心局部精修（1 格精度）：参照桌面 AfkPlanner 的粗扫+精修思路
            val refined = refineFarmCenter(world, cand.first, cand.second, inner, outer)
            val bx = refined.first
            val bz = refined.second
            val ring = exactRingChunks(world, bx, bz, inner, outer)
            if (ring.isEmpty()) {
                val sp = (idx + 1) * 100 / picked.size
                progress(1, sp, results.size, coarseScanned + (idx + 1), "逐层群系与权重")
                progress(2, sp, results.size, coarseScanned + (idx + 1), "枚举最佳挂机点")
                return@forEachIndexed
            }
            val layers = ArrayList<FarmLayer>(layersN)
            var validLayers = 0
            var sulfurLayers = 0
            for (li in 0 until layersN) {
                val spawnY = worldMin + 1 + li * 4
                val xs = IntArray(ring.size) { ring[it].cx * 16 + 8 }
                val ys = IntArray(ring.size) { spawnY }
                val zs = IntArray(ring.size) { ring[it].cz * 16 + 8 }
                val ids = if (Native.available) Native.biomeBatch(xs, ys, zs) else null
                val chunks = ArrayList<Pair<Int, Double>>(ring.size)
                var sulfurChunks = 0
                for (ci in ring.indices) {
                    val id = ids?.getOrNull(ci) ?: -1
                    var w = 1.0
                    if (Native.available && id >= 0) {
                        w = Native.bedrockWeight(id, hasSulfur)
                        if (w <= 0.0) continue
                    }
                    var p = 1.0
                    if (hasSulfur && id == 187) {
                        p = 0.4
                        sulfurChunks++
                    }
                    chunks.add(ci to ring[ci].area * w * p)
                }
                if (chunks.isNotEmpty()) validLayers++
                if (sulfurChunks > 0) sulfurLayers++
                layers.add(FarmLayer(spawnY, chunks))
                if (cancelled()) return@forEachIndexed
            }
            if (validLayers == 0) {
                val sp = (idx + 1) * 100 / picked.size
                progress(1, sp, results.size, coarseScanned + (idx + 1), "逐层群系与权重")
                progress(2, sp, results.size, coarseScanned + (idx + 1), "枚举最佳挂机点")
                return@forEachIndexed
            }
            progress(1, (idx + 1) * 100 / picked.size, results.size, coarseScanned + (idx + 1),
                "逐层群系与权重（候选 ${idx + 1}/${picked.size}）")

            val inner2 = inner.toDouble() * inner
            val outer2 = outer.toDouble() * outer
            fun eval(px: Int, py: Int, pz: Int): Pair<Double, Int> {
                val playerCx = Math.floorDiv(px, 16)
                val playerCz = Math.floorDiv(pz, 16)
                var total = 0.0
                var active = 0
                for (layer in layers) {
                    if (layer.chunks.isEmpty()) continue
                    var layerActive = false
                    val spawnY = layer.spawnY
                    for ((ci, weightedArea) in layer.chunks) {
                        val fc = ring[ci]
                        if (!chunkSimulated(playerCx, playerCz, fc.cx, fc.cz, state.simDistance)) continue
                        val dx = fc.cx * 16.0 + 8.0 - px
                        val dz = fc.cz * 16.0 + 8.0 - pz
                        val dy = (spawnY - py).toDouble()
                        val d2 = dx * dx + dy * dy + dz * dz
                        if (d2 < inner2 || d2 > outer2) continue
                        total += weightedArea
                        layerActive = true
                    }
                    if (layerActive) active++
                }
                return total to active
            }

            val span = min(64, outer)
            val stepCoarse = 16
            var bestX = bx
            var bestZ = bz
            var bestY = layers.first().spawnY
            var bestActive = 0
            var bestTotal = -1.0
            for (layer in layers) {
                val py = layer.spawnY
                var dz = -span
                while (dz <= span) {
                    var dx = -span
                    while (dx <= span) {
                        val (t, a) = eval(bx + dx, py, bz + dz)
                        if (t > bestTotal + 1e-9) {
                            bestTotal = t
                            bestActive = a
                            bestX = bx + dx
                            bestY = py
                            bestZ = bz + dz
                        }
                        dx += stepCoarse
                    }
                    dz += stepCoarse
                }
            }
            if (bestTotal < 0.0) {
                progress(2, (idx + 1) * 100 / picked.size, results.size, coarseScanned + (idx + 1),
                    "枚举最佳挂机点（候选 ${idx + 1}/${picked.size}）")
                return@forEachIndexed
            }
            val fine = 8
            var sy = -24
            while (sy <= 24) {
                val py = bestY + sy
                var sz = -fine
                while (sz <= fine) {
                    var sx = -fine
                    while (sx <= fine) {
                        val (t, a) = eval(bestX + sx, py, bestZ + sz)
                        if (t > bestTotal + 1e-9) {
                            bestTotal = t
                            bestActive = a
                            bestX += sx
                            bestY = py
                            bestZ += sz
                        }
                        sx += 2
                    }
                    sz += 2
                }
                sy += 4
            }

            results.add(FarmCandidate(
                rank = 0,
                averageEfficiency = (bestTotal / layersN).roundToInt(),
                layersTotal = layersN,
                validLayers = validLayers,
                activeLayers = bestActive,
                sulfurLayers = sulfurLayers,
                afkX = bestX,
                afkY = bestY,
                afkZ = bestZ,
                farmCenterChunkX = Math.floorDiv(bx, 16),
                farmCenterChunkZ = Math.floorDiv(bz, 16),
                distance = hypot(
                    bx / 16.0 - state.startChunkX,
                    bz / 16.0 - state.startChunkZ
                ).roundToInt()
            ))
            progress(2, (idx + 1) * 100 / picked.size, results.size, coarseScanned + (idx + 1),
                "枚举最佳挂机点（候选 ${idx + 1}/${picked.size}）")
        }
        return results.sortedByDescending { it.averageEfficiency }
            .take(state.farmTarget)
            .mapIndexed { i, c -> c.copy(rank = i + 1) }
    }

    /** 候选中心局部精修：64/16 → 8/2 → 2/1 逐级逼近，保证落点接近区块角点（1 格精度）。 */
    private fun refineFarmCenter(world: SlimeWorld, startX: Int, startZ: Int,
                                 inner: Int, outer: Int): Pair<Int, Int> {
        var px = startX
        var pz = startZ
        var best = ringCoverage(world, px, pz, inner, outer)
        val passes = arrayOf(64 to 16, 8 to 2, 2 to 1)
        for ((span, step) in passes) {
            var localX = px
            var localZ = pz
            var localBest = best
            var dz = -span
            while (dz <= span) {
                var dx = -span
                while (dx <= span) {
                    val cov = ringCoverage(world, px + dx, pz + dz, inner, outer)
                    if (cov > localBest) {
                        localBest = cov
                        localX = px + dx
                        localZ = pz + dz
                    }
                    dx += step
                }
                dz += step
            }
            px = localX
            pz = localZ
            best = localBest
        }
        return px to pz
    }

    /** 环带内与 annulus 相交的史莱姆区块：每区块 8×8 采样求实际覆盖面积（桌面 BedrockFarm 同口径）。 */
    private fun exactRingChunks(world: SlimeWorld, bx: Int, bz: Int, inner: Int, outer: Int):
        List<RingChunk> {
        val out = ArrayList<RingChunk>(32)
        val cx0 = Math.floorDiv(bx - outer, 16)
        val cx1 = Math.floorDiv(bx + outer, 16)
        val cz0 = Math.floorDiv(bz - outer, 16)
        val cz1 = Math.floorDiv(bz + outer, 16)
        val inner2 = inner.toDouble() * inner
        val outer2 = outer.toDouble() * outer
        for (cz in cz0..cz1) {
            for (cx in cx0..cx1) {
                if (!world.contains(cx, cz) || !world.isSlime(cx, cz)) continue
                var inside = 0
                for (sz in 0 until 8) {
                    for (sx in 0 until 8) {
                        val bxx = cx * 16 + sx * 2 + 1
                        val bzz = cz * 16 + sz * 2 + 1
                        val dx = (bxx - bx).toDouble()
                        val dz = (bzz - bz).toDouble()
                        val d2 = dx * dx + dz * dz
                        if (d2 >= inner2 && d2 <= outer2) inside++
                    }
                }
                if (inside > 0) out.add(RingChunk(cx, cz, inside * 4.0))
            }
        }
        return out
    }

    /** 环带内史莱姆区块的覆盖面积近似（每区块 256 格，仅用于候选初筛）。 */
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

    /** 桌面 BedrockFarm::chunkSimulated 同口径。 */
    private fun chunkSimulated(playerCx: Int, playerCz: Int, cx: Int, cz: Int, sim: Int): Boolean {
        if (sim <= 0) return true
        return Math.abs(cx - playerCx) + Math.abs(cz - playerCz) <= sim - 1
    }
}
