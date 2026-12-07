package com.pillerbean.slimefinder

import android.content.Context

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

typealias Progress = (stage: Int, stagePercent: Int, found: Int, scanned: Long, detail: String) -> Unit

/** 真实数据搜索：图案搜索 + 单人农场（v3.16 多层模型，口径对齐桌面 BedrockFarm）。 */
object RealSearch {

    private data class RingChunk(val cx: Int, val cz: Int, val area: Double)

    private data class FarmLayer(val spawnY: Int, val chunks: ArrayList<Pair<Int, Double>>)

    private data class PrescanSeed(val cx: Int, val cz: Int, val count: Int)
    private data class RefinedSeed(val cx: Int, val cz: Int, val bx: Int, val bz: Int, val blocks: Int)

    private val prescanAssetCache = HashMap<Int, List<PrescanSeed>>()
    private var subKernelKey = -1
    private var subKernel: IntArray? = null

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
                   cancelled: () -> Boolean, context: Context? = null): List<FarmCandidate> {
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

        val poolLimit = min(96, max(48, state.farmTarget * 8))
        val picked = ArrayList<Triple<Int, Int, Int>>()
        var coarseScanned = 0L
        var pickedFromPrescan = false
        if (rangeChunks <= 16384) {
            // 1) 桌面 CachePrescan 同款方形窗口预筛（15×15、覆盖率≥20%、top512/带、max4000、间距16）。
            //    标准档位直接读取宿主预生成的种子表（Bedrock 种子与世界种子无关）；缺失时在设备上现算。
            val tier = prescanTierFor(rangeChunks)
            var seeds: List<PrescanSeed> = if (tier > 0 && context != null) {
                loadPrescanSeeds(context, tier).filter {
                    Math.abs(it.cx) <= rangeChunks && Math.abs(it.cz) <= rangeChunks
                }
            } else emptyList()
            if (seeds.isEmpty() && rangeChunks <= 4096) {
                seeds = squarePrescanSeeds(world, rangeChunks, cancelled) { pct, scanned ->
                    coarseScanned = scanned
                    progress(0, pct, 0, scanned, "方形窗口预筛（15×15，覆盖率≥20%）")
                }
            } else {
                progress(0, 100, 0, seeds.size.toLong(), "方形窗口预筛种子")
            }
            if (seeds.isNotEmpty()) {
                // 2) 每个预筛种子的 chunk 内 1 格精修（桌面 AfkPlanner::refineChunk）：
                //    环带 ∩ 16×16 亚格核，选出该区块内最优 1 格站位与 2D 环带覆盖块数。
                val refined = refineSeeds(world, seeds, inner, outer, cancelled) { pct ->
                    progress(1, pct * 70 / 100, 0, coarseScanned + seeds.size,
                        "预筛种子 1 格内核精修")
                }
                if (refined.isNotEmpty()) {
                    android.util.Log.i("SlimeFinder", "prescan refined=${refined.size}")
                    // 桌面 Bedrock 路径：k3 上界复核只对「最终目标=2D 覆盖」有意义；
                    // Bedrock 最终目标是 26/10 层平均效率，与 2D 覆盖不完全同序，
                    // 因此与桌面源一致：Bedrock 不做 k3 淘汰，直接精修全部预筛种子。
                    val use = refined
                    progress(1, 95, 0, coarseScanned + seeds.size, "预筛种子精修完成")
                    // 4) 按 2D 环带覆盖排序 + 间距挑选候选池（桌面质量档 target>8 时间距 8 格）
                    val sep = if (state.farmTarget > 8) 8 else 24
                    val ranked = use.sortedByDescending { it.blocks }
                    for (sd in ranked) {
                        if (cancelled()) return emptyList()
                        var ok = true
                        for (p in picked) {
                            val dx = (sd.bx - p.first).toLong()
                            val dz = (sd.bz - p.second).toLong()
                            if (dx * dx + dz * dz < sep.toLong() * sep) { ok = false; break }
                        }
                        if (ok) {
                            picked.add(Triple(sd.bx, sd.bz, sd.blocks))
                            if (picked.size >= poolLimit) break
                        }
                    }
                    pickedFromPrescan = picked.isNotEmpty()
                    android.util.Log.i("SlimeFinder", "picked pool=${picked.size}")
                }
                progress(1, 100, 0, coarseScanned + seeds.size, "上界复核与候选精修完成")
            }
        } else {
            // 超大范围（>4096 区块）退化到有界内存的网格粗扫（预筛面积过大）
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
            progress(1, 100, 0, coarseScanned, "粗扫完成")
        }
        if (picked.isEmpty()) return emptyList()

        if (Native.available) {
            Native.setWorld(seed, versionLabel)
        }

        // 2) 固定农场 footprint：逐区块 8×8 采样求环带内面积（与桌面 BedrockFarm 一致）
        // 3) 逐层群系/硫方怪 + 桌面同款 AFK 点粗细搜索（±64/step16 粗搜，再 ±8/±24 精修）
        //    候选之间彼此独立：并行分析（native 群系查询内部有锁，采样串行、AFK 评估并行），
        //    不改变任何候选的评估逻辑/结果，只缩短总耗时。
        val results = java.util.Collections.synchronizedList(ArrayList<FarmCandidate>(picked.size))
        val completed = java.util.concurrent.atomic.AtomicInteger(0)
        val threads = minOf(6, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        if (threads <= 1) {
            picked.forEach { cand ->
                val r = analyzeFarmCandidate(world, cand.first, cand.second, pickedFromPrescan,
                    inner, outer, layersN, worldMin, hasSulfur, state, cancelled)
                val done = completed.incrementAndGet()
                if (r != null) results.add(r)
                progress(2, done * 100 / picked.size, results.size, coarseScanned + done,
                    "逐层群系/挂机点（$done/${picked.size}）")
            }
        } else {
            val pool = java.util.concurrent.Executors.newFixedThreadPool(threads)
            try {
                val futures = picked.map { cand ->
                    pool.submit(java.util.concurrent.Callable {
                        if (cancelled()) return@Callable null
                        val r = analyzeFarmCandidate(world, cand.first, cand.second, pickedFromPrescan,
                            inner, outer, layersN, worldMin, hasSulfur, state, cancelled)
                        val done = completed.incrementAndGet()
                        if (r != null) results.add(r)
                        progress(2, done * 100 / picked.size, results.size, coarseScanned + done,
                            "逐层群系/挂机点（$done/${picked.size}）")
                        r
                    })
                }
                for (f in futures) {
                    try {
                        f.get()
                    } catch (e: java.util.concurrent.ExecutionException) {
                        android.util.Log.e("SlimeFinder", "farm candidate failed", e.cause)
                    }
                }
            } finally {
                pool.shutdown()
            }
        }
        return results.sortedByDescending { it.averageEfficiency }
            .take(state.farmTarget)
            .mapIndexed { i, c -> c.copy(rank = i + 1) }
    }

    private data class FlatFarm(
        val layerSpawnY: IntArray,
        val layerStart: IntArray,
        val layerEnd: IntArray,
        val idx: IntArray,
        val weights: DoubleArray,
        val validLayers: Int,
        val sulfurLayers: Int
    )

    /** 单个候选的完整评估：1 格中心 + 26/10 层群系权重 + 桌面同款 AFK 粗细搜索。 */
    private fun analyzeFarmCandidate(
        world: SlimeWorld, candX: Int, candZ: Int, pickedFromPrescan: Boolean,
        inner: Int, outer: Int, layersN: Int, worldMin: Int, hasSulfur: Boolean,
        state: AppState, cancelled: () -> Boolean
    ): FarmCandidate? {
        if (cancelled()) return null
        val bx: Int
        val bz: Int
        if (pickedFromPrescan) {
            bx = candX
            bz = candZ
        } else {
            val refined = refineFarmCenter(world, candX, candZ, inner, outer)
            bx = refined.first
            bz = refined.second
        }
        val ring = exactRingChunks(world, bx, bz, inner, outer)
        if (ring.isEmpty()) return null
        val n = ring.size
        val rcx = IntArray(n) { ring[it].cx }
        val rcz = IntArray(n) { ring[it].cz }
        val rarea = DoubleArray(n) { ring[it].area }
        val total = layersN * n
        val xs = IntArray(total)
        val ys = IntArray(total)
        val zs = IntArray(total)
        val spawnYs = IntArray(layersN)
        var k = 0
        for (li in 0 until layersN) {
            val spawnY = worldMin + 1 + li * 4
            spawnYs[li] = spawnY
            for (ci in 0 until n) {
                xs[k] = rcx[ci] * 16 + 8
                ys[k] = spawnY
                zs[k] = rcz[ci] * 16 + 8
                k++
            }
        }
        val ids = if (Native.available) Native.biomeBatch(xs, ys, zs) else null
        val layerStart = IntArray(layersN)
        val layerEnd = IntArray(layersN)
        val flatIdx = IntArray(total)
        val flatW = DoubleArray(total)
        var validLayers = 0
        var sulfurLayers = 0
        var off = 0
        var idPos = 0
        for (li in 0 until layersN) {
            if (cancelled()) return null
            layerStart[li] = off
            var sulfurChunks = 0
            for (ci in 0 until n) {
                val id = ids?.getOrNull(idPos) ?: -1
                idPos++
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
                flatIdx[off] = ci
                flatW[off] = rarea[ci] * w * p
                off++
            }
            layerEnd[li] = off
            if (off > layerStart[li]) validLayers++
            if (sulfurChunks > 0) sulfurLayers++
        }
        if (validLayers == 0) return null
        val flat = FlatFarm(spawnYs, layerStart, layerEnd, flatIdx, flatW, validLayers, sulfurLayers)

        val inner2 = inner.toDouble() * inner
        val outer2 = outer.toDouble() * outer
        fun eval(px: Int, py: Int, pz: Int): Pair<Double, Int> {
            val playerCx = Math.floorDiv(px, 16)
            val playerCz = Math.floorDiv(pz, 16)
            var totalW = 0.0
            var active = 0
            for (li in 0 until layersN) {
                val start = flat.layerStart[li]
                val end = flat.layerEnd[li]
                if (start == end) continue
                val spawnY = flat.layerSpawnY[li]
                val dy = (spawnY - py).toDouble()
                val dy2 = dy * dy
                var layerActive = false
                for (q in start until end) {
                    val ci = flat.idx[q]
                    if (!chunkSimulated(playerCx, playerCz, rcx[ci], rcz[ci], state.simDistance)) continue
                    val dx = rcx[ci] * 16.0 + 8.0 - px
                    val dz = rcz[ci] * 16.0 + 8.0 - pz
                    val d2 = dx * dx + dy2 + dz * dz
                    if (d2 < inner2 || d2 > outer2) continue
                    totalW += flat.weights[q]
                    layerActive = true
                }
                if (layerActive) active++
            }
            return totalW to active
        }

        val span = min(64, outer)
        val stepCoarse = 16
        var bestX = bx
        var bestZ = bz
        var bestY = layersN.let { spawnYs[0] }
        var bestActive = 0
        var bestTotal = -1.0
        for (li in 0 until layersN) {
            val py = spawnYs[li]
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
        if (bestTotal < 0.0) return null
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
        return FarmCandidate(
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
        )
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

    // ---------------- 桌面预筛种子表 / 种子精修 ----------------

    /** 选择最接近的标准预筛档位（读取宿主预生成的 prescan_<tier>.bin）。 */
    private fun prescanTierFor(rangeChunks: Int): Int = when {
        rangeChunks <= 1024 -> 1024
        rangeChunks <= 4096 -> 4096
        rangeChunks <= 16384 -> 16384
        else -> 0
    }

    /** 读取 APK assets 中预生成的方形预筛种子（世界种子/版本无关，仅取决于史莱姆位图与范围）。 */
    private fun loadPrescanSeeds(context: Context, tier: Int): List<PrescanSeed> {
        prescanAssetCache[tier]?.let { return it }
        val list = ArrayList<PrescanSeed>()
        try {
            context.assets.open("prescan_$tier.bin").use { input ->
                val all = input.readBytes()
                val bb = java.nio.ByteBuffer.wrap(all).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                val n = bb.int
                if (n in 0..4000) {
                    for (i in 0 until n) {
                        list.add(PrescanSeed(bb.int, bb.int, bb.int))
                    }
                }
            }
        } catch (t: Throwable) {
            android.util.Log.e("SlimeFinder", "load prescan seeds failed: tier=$tier", t)
        }
        prescanAssetCache[tier] = list
        android.util.Log.i("SlimeFinder", "prescan seeds loaded: tier=$tier count=${list.size}")
        return list
    }

    /** 桌面 subOffsetKernels：每个相对区块 × 16×16 亚格 的环带内方块数。 */
    private fun subOffsetKernels(R: Int, inner: Int): IntArray {
        val key = R * 10000 + inner
        synchronized(this) {
            if (subKernelKey == key) return subKernel!!
            val k = (R + 15) / 16
            val side = 2 * k + 1
            val out = IntArray(side * side * 256)
            // 与桌面 subOffsetKernels 完全一致：整数格、中心 = 挂机点方块本身（无 +0.5）。
            val rr = R.toLong() * R
            val ri = inner.toLong() * inner
            for (dj in -k..k) {
                for (di in -k..k) {
                    val base = ((dj + k) * side + (di + k)) * 256
                    for (sz in 0 until 16) {
                        for (sx in 0 until 16) {
                            var cnt = 0
                            for (bz in 0 until 16) {
                                for (bx in 0 until 16) {
                                    val rx = (di * 16 + bx - sx).toLong()
                                    val ry = (dj * 16 + bz - sz).toLong()
                                    val d2 = rx * rx + ry * ry
                                    if (d2 in ri..rr) cnt++
                                }
                            }
                            out[base + sz * 16 + sx] = cnt
                        }
                    }
                }
            }
            subKernelKey = key
            subKernel = out
            return out
        }
    }

    /** 对单个区块（ccx,ccz）做桌面 refineChunk：16×16 亚格精修，返回 2D 环带最优 1 格站位。 */
    private fun refineOneSeed(
        world: SlimeWorld, ccx: Int, ccz: Int, inner: Int, outer: Int
    ): RefinedSeed? {
        val kernels = subOffsetKernels(outer, inner)
        val k = (outer + 15) / 16
        val side = 2 * k + 1
        val idxList = ArrayList<Int>(64)
        for (dj in -k..k) {
            for (di in -k..k) {
                if (world.isSlime(ccx + di, ccz + dj)) {
                    idxList.add((dj + k) * side + (di + k))
                }
            }
        }
        if (idxList.isEmpty()) return null
        val acc = IntArray(256)
        for (idx in idxList) {
            val base = idx * 256
            for (s in 0 until 256) acc[s] += kernels[base + s]
        }
        var best = -1
        var bestSx = 8
        var bestSz = 8
        var bestD = 1000
        for (sz in 0 until 16) {
            for (sx in 0 until 16) {
                val v = acc[sz * 16 + sx]
                val d = Math.abs(sx - 8) + Math.abs(sz - 8)
                if (v > best || (v == best && d < bestD)) {
                    best = v
                    bestD = d
                    bestSx = sx
                    bestSz = sz
                }
            }
        }
        if (best <= 0) return null
        return RefinedSeed(ccx, ccz, ccx * 16 + bestSx, ccz * 16 + bestSz, best)
    }

    /**
     * 桌面 planChunkCoarse 的种子模式：
     *   1) 所有预筛种子逐区块 1 格内核精修；
     *   2) 前 8 名在 3×3 区块窗口内抛光（pickSpread 之前）。
     */
    private fun refineSeeds(
        world: SlimeWorld, seeds: List<PrescanSeed>, inner: Int, outer: Int,
        cancelled: () -> Boolean, onProgress: (Int) -> Unit
    ): List<RefinedSeed> {
        val out = ArrayList<RefinedSeed>(seeds.size)
        seeds.forEachIndexed { si, sd ->
            if (cancelled()) return out
            val r = refineOneSeed(world, sd.cx, sd.cz, inner, outer)
            if (r != null) out.add(r)
            if ((si and 63) == 0) onProgress(si * 70 / seeds.size)
        }
        if (out.isEmpty()) return out
        // 前 8 名 3×3 邻区块抛光（桌面 polishN=8；候选可移动到相邻区块）
        val idxSorted = out.indices.sortedByDescending { out[it].blocks }.take(8)
        for (i in idxSorted) {
            if (cancelled()) return out
            val base = out[i]
            var best = base
            for (dz in -1..1) {
                for (dx in -1..1) {
                    val cand = refineOneSeed(world, base.cx + dx, base.cz + dz, inner, outer) ?: continue
                    if (cand.blocks > best.blocks) best = cand
                }
            }
            if (best.blocks > base.blocks) out[i] = best
        }
        onProgress(100)
        return out
    }

    // ---------------- 桌面 CachePrescan / k3 上界复核 ----------------

    private fun seedKey(cx: Int, cz: Int): Long =
        (cx.toLong() shl 32) xor (cz.toLong() and 0xFFFFFFFFL)

    private fun seedBetter(a: PrescanSeed, b: PrescanSeed): Boolean = when {
        a.count != b.count -> a.count > b.count
        a.cx != b.cx -> a.cx < b.cx
        else -> a.cz < b.cz
    }

    private val seedWorstFirst = Comparator<PrescanSeed> { a, b ->
        when {
            a.count != b.count -> a.count - b.count
            a.cx != b.cx -> a.cx - b.cx
            else -> a.cz - b.cz
        }
    }

    /**
     * 桌面 CachePrescan 的 Kotlin 移植：15×15 方形窗口覆盖率预筛。
     * 参数与桌面 GUI 一致：minCoverage=0.20、bandRows=4096、topPerBand=512、maxSeeds=4000、minSeparation=16 区块。
     */
    private fun squarePrescanSeeds(
        world: SlimeWorld, rangeChunks: Int, cancelled: () -> Boolean,
        onProgress: (Int, Long) -> Unit
    ): List<PrescanSeed> {
        val g = 15
        val minX = -rangeChunks
        val maxX = rangeChunks
        val minZ = -rangeChunks
        val maxZ = rangeChunks
        val axMin = minX
        val axMax = maxX - g + 1
        val azMin = minZ
        val azMax = maxZ - g + 1
        if (axMax < axMin || azMax < azMin) return emptyList()
        val regionW = maxX - minX + 1
        val colSum = IntArray(regionW)
        val ring = Array(g) { ByteArray(regionW) }
        val thr = Math.ceil(0.20 * g * g).toInt().coerceAtLeast(1)
        fun fillRow(z: Int): ByteArray {
            val buf = ring[Math.floorMod(z, g)]
            world.fillRowBits(z, minX, regionW, buf)
            return buf
        }
        fun addRows(buf: ByteArray, delta: Int) {
            for (x in 0 until regionW) colSum[x] += delta * buf[x].toInt()
        }
        val topLeftCols = axMax - axMin + 1
        val bandRows = 4096
        val maxSeeds = 4000
        val bandCount = (azMax - azMin) / bandRows + 1
        val all = ArrayList<PrescanSeed>()
        var scanned = 0L
        for (band in 0 until bandCount) {
            if (cancelled()) return emptyList()
            java.util.Arrays.fill(colSum, 0)
            val az0 = azMin + band * bandRows
            val az1 = minOf(azMax, az0 + bandRows - 1)
            val heap = java.util.PriorityQueue<PrescanSeed>(512, seedWorstFirst)
            for (z in az0 until az0 + g) addRows(fillRow(z), +1)
            for (z in az0..az1) {
                if (z > az0) {
                    // 先减掉离开窗口的行（其槽位随后被新行覆盖）
                    addRows(ring[Math.floorMod(z - 1, g)], -1)
                    addRows(fillRow(z + g - 1), +1)
                }
                var acc = 0
                for (x in 0 until g) acc += colSum[x]
                val cz = z + g / 2
                for (x in 0 until topLeftCols) {
                    if (x > 0) acc += colSum[x + g - 1] - colSum[x - 1]
                    if (acc < thr) continue
                    val sd = PrescanSeed(axMin + x + g / 2, cz, acc)
                    if (heap.size < 512) {
                        heap.add(sd)
                    } else if (seedBetter(sd, heap.peek()!!)) {
                        heap.poll()
                        heap.add(sd)
                    }
                }
                scanned += regionW.toLong()
            }
            all.addAll(heap)
            onProgress(((band + 1) * 100 / bandCount).coerceIn(0, 100), scanned)
        }
        if (all.isEmpty()) return emptyList()
        all.sortWith(Comparator { a, b -> when { seedBetter(a, b) -> -1; seedBetter(b, a) -> 1; else -> 0 } })
        val out = ArrayList<PrescanSeed>()
        val occupied = HashMap<Long, MutableList<Int>>()
        val sep = 16
        for (c in all) {
            if (out.size >= maxSeeds) break
            val gx = Math.floorDiv(c.cx, sep)
            val gz = Math.floorDiv(c.cz, sep)
            var far = true
            loop@ for (dz in -1..1) {
                for (dx in -1..1) {
                    val list = occupied[seedKey(gx + dx, gz + dz)] ?: continue
                    for (idx in list) {
                        val ddx = out[idx].cx - c.cx
                        val ddz = out[idx].cz - c.cz
                        if (ddx * ddx + ddz * ddz < sep * sep) { far = false; break@loop }
                    }
                }
            }
            if (!far) continue
            out.add(c)
            occupied.getOrPut(seedKey(gx, gz)) { ArrayList() }.add(out.size - 1)
        }
        return out
    }

    /**
     * 桌面 AfkPlanner::k3UpperBoundSeeds 的移植：
     * 对每个预筛种子，在 6×6 个 (0,3,6,9,12,15) 亚格偏移上求环带覆盖上界；best + err < lowerBound 才淘汰。
     * 淘汰只可能丢弃「不可能超过当前最优」的种子，不降低最终质量。
     */
    private fun k3UpperBoundSeeds(
        world: SlimeWorld, seeds: List<PrescanSeed>, R: Int, inner: Int,
        lowerBound: Int, cancelled: () -> Boolean, onProgress: (Int) -> Unit
    ): List<PrescanSeed> {
        val d = (R + 15) / 16
        val side = 2 * d + 1
        val offsets = intArrayOf(0, 3, 6, 9, 12, 15)
        val kernel = Array(36) { IntArray(side * side) }
        var off = 0
        for (oy in offsets) {
            for (ox in offsets) {
                val w = kernel[off++]
                for (dj in -d..d) {
                    for (di in -d..d) {
                        var cnt = 0
                        for (bz in 0 until 16) {
                            for (bx in 0 until 16) {
                                val rx = di * 16 + bx - ox
                                val ry = dj * 16 + bz - oy
                                val d2 = rx * rx + ry * ry
                                if (d2 >= inner * inner && d2 <= R * R) cnt++
                            }
                        }
                        w[(dj + d) * side + (di + d)] = cnt
                    }
                }
            }
        }
        val err = Math.ceil(4.0 * (R + inner) * Math.sqrt(2.0)).toInt()
        val out = ArrayList<PrescanSeed>(seeds.size)
        seeds.forEachIndexed { si, sd ->
            if (cancelled()) return out
            val idxList = ArrayList<Int>(64)
            for (dj in -d..d) {
                for (di in -d..d) {
                    if (world.isSlime(sd.cx + di, sd.cz + dj)) {
                        idxList.add((dj + d) * side + (di + d))
                    }
                }
            }
            var best = 0
            for (oi in 0 until 36) {
                val w = kernel[oi]
                var c = 0
                for (idx in idxList) c += w[idx]
                if (c > best) best = c
            }
            if (best + err >= lowerBound) out.add(sd)
            if ((si and 63) == 0) onProgress(si * 100 / seeds.size)
        }
        onProgress(100)
        return out
    }

    private fun exactRingArea(world: SlimeWorld, bx: Int, bz: Int, inner: Int, outer: Int): Int {
        var area = 0.0
        for (c in exactRingChunks(world, bx, bz, inner, outer)) area += c.area
        return area.toInt()
    }


}
