package com.pillerbean.slimefinder

import java.util.PriorityQueue
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 图案搜索的只读行位图来源（SlimeWorld 实现；单测可用合成网格实现）。 */
interface SlimeRowSource {
    /** 读取 cz 行、从 cx0 开始的 count 个区块位，按 64 位字打包（bit i = cx0+i）。 */
    fun fillRowWords(cz: Int, cx0: Int, count: Int, out: LongArray)
}

/**
 * 图案搜索加速内核（对齐桌面 v3.17.2 的 CPU 图案路径思路）：
 *  - 对称旋转变体先去重；
 *  - 64 位字级位并行匹配（一次 64 个锚点）；
 *  - 锚点行并行（每线程独立 Top-N 收集后合并）；
 *  - 可选有界 Top-N（按距离保留最近 K 个，供上层过滤后仍保证最近目标）。
 * 匹配语义与旧逐格 matchAt 完全一致。
 */
object PatternEngine {

    data class Result(val hits: List<PatternWindow>, val truncated: Boolean, val scanned: Long)

    private data class Rotation(
        val rows: Int,
        val cols: Int,
        val anchorR: Int,
        val anchorC: Int,
        val enabledCols: Array<IntArray>,
        val greenFlags: Array<BooleanArray>,
        val allIgnore: Boolean,
        val key: String
    )

    private data class Hit(
        val minChunkX: Int,
        val maxChunkX: Int,
        val minChunkZ: Int,
        val maxChunkZ: Int,
        val distance: Int,
        val rotIndex: Int
    )

    private fun orderLess(a: Hit, b: Hit): Boolean = when {
        a.rotIndex != b.rotIndex -> a.rotIndex < b.rotIndex
        a.minChunkZ != b.minChunkZ -> a.minChunkZ < b.minChunkZ
        else -> a.minChunkX < b.minChunkX
    }

    private class Collector(private val limit: Int) {
        var total = 0L
            private set
        private val heap: PriorityQueue<Hit>? = if (limit > 0) PriorityQueue(limit, worstFirst) else null
        private val list = if (limit <= 0) ArrayList<Hit>() else null

        fun add(h: Hit) {
            total++
            if (heap == null) {
                list!!.add(h)
            } else if (heap.size < limit) {
                heap.add(h)
            } else if (better(h, heap.peek()!!)) {
                heap.poll()
                heap.add(h)
            }
        }

        fun drain(): List<Hit> = heap?.toList() ?: list!!
    }

    /** 按“距离、再按窗口坐标”的确定性次序。 */
    private fun better(a: Hit, b: Hit): Boolean = when {
        a.distance != b.distance -> a.distance < b.distance
        a.minChunkX != b.minChunkX -> a.minChunkX < b.minChunkX
        a.minChunkZ != b.minChunkZ -> a.minChunkZ < b.minChunkZ
        a.maxChunkX != b.maxChunkX -> a.maxChunkX < b.maxChunkX
        else -> a.maxChunkZ < b.maxChunkZ
    }

    private val worstFirst = Comparator<Hit> { a, b -> if (better(b, a)) -1 else if (better(a, b)) 1 else 0 }

    private fun rotate(base: Array<IntArray>, rows: Int, cols: Int): Array<IntArray> =
        Array(cols) { r -> IntArray(rows) { c -> base[rows - 1 - c][r] } }

    private fun maskOf(pat: Array<IntArray>, rows: Int, cols: Int): Rotation? {
        var anchorR = -1
        var anchorC = -1
        val enabled = Array(rows) { IntArray(0) }
        val greenFlags = Array(rows) { BooleanArray(0) }
        var allIgnore = true
        for (r in 0 until rows) {
            val colsList = ArrayList<Int>()
            val flags = ArrayList<Boolean>()
            for (c in 0 until cols) {
                val v = pat[r][c]
                if (v == 2 && anchorR < 0) {
                    anchorR = r
                    anchorC = c
                }
                if (v != 0) {
                    allIgnore = false
                    colsList.add(c)
                    flags.add(v == 2)
                }
            }
            enabled[r] = colsList.toIntArray()
            greenFlags[r] = BooleanArray(flags.size) { flags[it] }
        }
        if (anchorR < 0) return null // 与旧实现一致：没有“必须史莱姆”格的旋转不搜索
        val key = buildString {
            append(rows).append('x').append(cols).append('@').append(anchorR).append(',').append(anchorC)
            for (r in 0 until rows) {
                append('|')
                for (i in enabled[r].indices) {
                    append(enabled[r][i]).append(if (greenFlags[r][i]) 'g' else 'w').append(',')
                }
            }
        }
        return Rotation(rows, cols, anchorR, anchorC, enabled, greenFlags, allIgnore, key)
    }

    private fun buildRotations(base: Array<IntArray>, rows: Int, cols: Int,
                               directionLocked: Boolean): List<Rotation> {
        val arrays = ArrayList<Array<IntArray>>(4)
        arrays.add(base)
        if (!directionLocked) {
            var cur = base
            var r = rows
            var c = cols
            repeat(3) {
                val next = rotate(cur, r, c)
                arrays.add(next)
                cur = next
                val nr = c
                c = r
                r = nr
            }
        }
        val out = ArrayList<Rotation>(arrays.size)
        val seen = HashSet<String>()
        for (a in arrays) {
            val m = maskOf(a, a.size, a[0].size) ?: continue
            if (seen.add(m.key)) out.add(m)
        }
        return out
    }

    private fun segment(buf: LongArray, bitPos: Int): Long {
        val wi = bitPos ushr 6
        val sh = bitPos and 63
        var v = if (wi < buf.size) buf[wi] ushr sh else 0L
        if (sh != 0 && wi + 1 < buf.size) v = v or (buf[wi + 1] shl (64 - sh))
        return v
    }

    /**
     * @param limit >0：只保留按距离最近的 limit 个命中（截断标志由 total 判断）；
     *              0：不限制。
     */
    fun search(
        source: SlimeRowSource,
        base: Array<IntArray>,
        rows: Int,
        cols: Int,
        directionLocked: Boolean,
        radius: Int,
        worldMinCx: Int,
        worldMaxCx: Int,
        worldMinCz: Int,
        worldMaxCz: Int,
        startChunkX: Int,
        startChunkZ: Int,
        limit: Int,
        cancelled: () -> Boolean,
        progress: (percent: Int, found: Int, scanned: Long, detail: String) -> Unit
    ): Result {
        val rotations = buildRotations(base, rows, cols, directionLocked)
        if (rotations.isEmpty()) return Result(emptyList(), false, 0)
        data class Job(val rot: Rotation, val rotIndex: Int, val z0: Int, val z1: Int, val minLeft: Int, val maxLeft: Int)
        val jobs = ArrayList<Job>()
        val totalCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val threads = min(6, totalCores)
        rotations.forEachIndexed { rotIndex, rot ->
            val minLeft = max(-radius, worldMinCx) - rot.anchorC
            val maxLeft = min(radius, worldMaxCx) - rot.anchorC
            val minTop = max(-radius, worldMinCz) - rot.anchorR
            val maxTop = min(radius, worldMaxCz) - rot.anchorR
            if (minLeft > maxLeft || minTop > maxTop) return@forEachIndexed
            val topCount = maxTop - minTop + 1
            val chunks = max(1, min(threads, (topCount + 1023) / 1024))
            for (i in 0 until chunks) {
                val a = minTop + (topCount.toLong() * i / chunks).toInt()
                val b = minTop + (topCount.toLong() * (i + 1) / chunks).toInt() - 1
                if (a <= b) jobs.add(Job(rot, rotIndex, a, b, minLeft, maxLeft))
            }
        }
        if (jobs.isEmpty()) return Result(emptyList(), false, 0)
        val totalRows = jobs.sumOf { (it.z1 - it.z0 + 1).toLong() }
        val rowsDone = AtomicLong(0)
        val scanned = AtomicLong(0)
        val found = AtomicLong(0)
        fun jobRun(job: Job): List<Hit> {
            val rot = job.rot
            val width = job.maxLeft - job.minLeft + 1
            if (width <= 0) return emptyList()
            val bitCount = width + rot.cols - 1
            val words = (bitCount + 63) / 64 + 1
            val ring = Array(rot.rows) { LongArray(words) }
            val collector = Collector(limit)
            for (r in 0 until rot.rows) {
                val rowZ = job.z0 + r
                source.fillRowWords(rowZ, job.minLeft, bitCount, ring[Math.floorMod(rowZ, rot.rows)])
            }
            var localRows = 0L
            for (z in job.z0..job.z1) {
                if (cancelled()) break
                val lastWord = (width - 1) ushr 6
                for (w in 0..lastWord) {
                    var ok = -1L
                    for (r in 0 until rot.rows) {
                        val enabled = rot.enabledCols[r]
                        if (enabled.isEmpty()) continue
                        val buf = ring[Math.floorMod(z + r, rot.rows)]
                        val green = rot.greenFlags[r]
                        var rowOk = -1L
                        for (i in enabled.indices) {
                            val seg = segment(buf, w * 64 + enabled[i])
                            rowOk = if (green[i]) rowOk and seg else rowOk and seg.inv()
                        }
                        ok = ok and rowOk
                        if (ok == 0L) break
                    }
                    if (ok == 0L) continue
                    val valid = min(64, width - w * 64)
                    if (valid < 64) ok = ok and ((1L shl valid) - 1L)
                    while (ok != 0L) {
                        val b = java.lang.Long.numberOfTrailingZeros(ok)
                        val left = job.minLeft + w * 64 + b
                        val pc = rot.cols
                        val pr = rot.rows
                        val dist = hypot(
                            (left + pc / 2).toDouble() - startChunkX,
                            (z + pr / 2).toDouble() - startChunkZ
                        ).roundToInt()
                        collector.add(Hit(left, left + pc - 1, z, z + pr - 1, dist, job.rotIndex))
                        ok = ok and (ok - 1L)
                    }
                }
                localRows++
                // 下一行窗口：加载 z+rows 行，覆盖已离开 ring 的最旧行
                val nextRow = z + rot.rows
                if (nextRow <= job.z1 + rot.rows) {
                    val slot = Math.floorMod(nextRow, rot.rows)
                    source.fillRowWords(nextRow, job.minLeft, bitCount, ring[slot])
                }
                rowsDone.addAndGet(1)
                scanned.addAndGet(width.toLong())
                if ((localRows and 63L) == 0L) {
                    progress(
                        if (totalRows <= 0) 100 else (rowsDone.get() * 100 / totalRows).toInt(),
                        found.get().toInt(), scanned.get(), "字级并行匹配"
                    )
                }
            }
            found.addAndGet(collector.total)
            return collector.drain()
        }

        val all = ArrayList<Hit>()
        if (threads <= 1 || jobs.size <= 1) {
            for (j in jobs) all.addAll(jobRun(j))
        } else {
            val pool = Executors.newFixedThreadPool(min(threads, jobs.size))
            try {
                val futures = jobs.map { job -> pool.submit(Callable { jobRun(job) }) }
                for (f in futures) {
                    try {
                        all.addAll(f.get())
                    } catch (e: Exception) {
                        System.err.println("pattern job failed: " + e.message)
                    }
                }
            } finally {
                pool.shutdown()
            }
        }
        val totalFound = found.get()
        val truncated = limit > 0 && totalFound > limit
        val selected: Collection<Hit> = if (truncated) {
            val h = Collector(limit)
            for (x in all) h.add(x)
            h.drain()
        } else {
            all
        }
        // 返回「旋转次序 → z → x」的扫描次序，与旧实现一致；
        // 河流过滤/窗口去重/距离排序仍由 RealSearch.finishPattern 按原顺序完成。
        val finalHits = selected.sortedWith(Comparator { a, b -> if (orderLess(a, b)) -1 else if (orderLess(b, a)) 1 else 0 })
        val out = finalHits.map { h ->
                val pc = h.maxChunkX - h.minChunkX + 1
                val pr = h.maxChunkZ - h.minChunkZ + 1
                PatternWindow(
                    rank = 0,
                    minChunkX = h.minChunkX,
                    maxChunkX = h.maxChunkX,
                    minChunkZ = h.minChunkZ,
                    maxChunkZ = h.maxChunkZ,
                    centerBlockX = (h.minChunkX + pc / 2) * 16 + 8,
                    centerBlockZ = (h.minChunkZ + pr / 2) * 16 + 8,
                    distance = h.distance,
                    coveragePercent = 100
                )
            }
        progress(100, out.size, scanned.get(), "字级并行匹配完成")
        return Result(out, truncated, scanned.get())
    }
}
