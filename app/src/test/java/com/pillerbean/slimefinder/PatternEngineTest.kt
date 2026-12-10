package com.pillerbean.slimefinder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 图案搜索加速内核的代码级对拍：所有用例在 JVM 上运行，不依赖 Android/模拟器。 */
class PatternEngineTest {

    private fun key(cx: Int, cz: Int): Long = (cx.toLong() shl 32) xor (cz.toLong() and 0xFFFFFFFFL)

    private class GridSource(
        val minCx: Int, val maxCx: Int, val minCz: Int, val maxCz: Int,
        val live: BooleanArray // (maxZ-minZ+1) * width
    ) : SlimeRowSource {
        override fun fillRowWords(cz: Int, cx0: Int, count: Int, out: LongArray) {
            java.util.Arrays.fill(out, 0L)
            if (cz < minCz || cz > maxCz) return
            val width = maxCx - minCx + 1
            val row = cz - minCz
            for (i in 0 until count) {
                val cx = cx0 + i
                if (cx < minCx || cx > maxCx) continue
                if (live[row * width + (cx - minCx)]) {
                    out[i ushr 6] = out[i ushr 6] or (1L shl (i and 63))
                }
            }
        }
    }

    private fun rotate(base: Array<IntArray>): Array<IntArray> {
        val rows = base.size
        val cols = base[0].size
        return Array(cols) { r -> IntArray(rows) { c -> base[rows - 1 - c][r] } }
    }

    private fun rotations(base: Array<IntArray>, locked: Boolean): List<Array<IntArray>> {
        if (locked) return listOf(base)
        val out = ArrayList<Array<IntArray>>(4)
        var cur = base
        out.add(cur)
        repeat(3) {
            cur = rotate(cur)
            out.add(cur)
        }
        return out
    }

    private fun matchAt(source: GridSource, pat: Array<IntArray>, left: Int, top: Int): Boolean {
        for (r in pat.indices) for (c in pat[r].indices) {
            val live = source.isSlime(left + c, top + r)
            when (pat[r][c]) {
                2 -> if (!live) return false
                1 -> if (live) return false
            }
        }
        return true
    }

    private fun GridSource.isSlime(cx: Int, cz: Int): Boolean {
        if (cx < minCx || cx > maxCx || cz < minCz || cz > maxCz) return false
        val width = maxCx - minCx + 1
        return live[(cz - minCz) * width + (cx - minCx)]
    }

    private fun reference(
        source: GridSource, base: Array<IntArray>, locked: Boolean, radius: Int,
        startCx: Int, startCz: Int
    ): List<PatternWindow> {
        val out = ArrayList<PatternWindow>()
        for (pat in rotations(base, locked)) {
            val rows = pat.size
            val cols = pat[0].size
            var ar = -1
            var ac = -1
            for (r in 0 until rows) for (c in 0 until cols) {
                if (ar < 0 && pat[r][c] == 2) { ar = r; ac = c }
            }
            if (ar < 0) continue
            val minCx = max(-radius, source.minCx) - ac
            val maxCx = min(radius, source.maxCx) - ac
            val minCz = max(-radius, source.minCz) - ar
            val maxCz = min(radius, source.maxCz) - ar
            for (cz in minCz..maxCz) for (cx in minCx..maxCx) {
                if (!source.isSlime(cx + ac, cz + ar)) continue
                if (!matchAt(source, pat, cx, cz)) continue
                out.add(PatternWindow(
                    0, cx, cx + cols - 1, cz, cz + rows - 1,
                    (cx + cols / 2) * 16 + 8, (cz + rows / 2) * 16 + 8,
                    hypot((cx + cols / 2).toDouble() - startCx, (cz + rows / 2).toDouble() - startCz).roundToInt(),
                    100
                ))
            }
        }
        // 旧实现最终按窗口去重+按距离排序
        return out.distinctBy { listOf(it.minChunkX, it.maxChunkX, it.minChunkZ, it.maxChunkZ) }.sortedWith(HIT_ORDER)
    }

    private fun assertHitsEqual(tag: String, expected: List<PatternWindow>, got: List<PatternWindow>) {
        val em = expected.associateBy { windowKey(it) }
        val gm = got.associateBy { windowKey(it) }
        if (em.keys != gm.keys) {
            val missing = em.keys - gm.keys
            val extra = gm.keys - em.keys
            org.junit.Assert.fail("$tag missing=$missing extra=$extra")
        }
        for ((k, e) in em) {
            val g = gm.getValue(k)
            if (e != g) org.junit.Assert.fail("$tag diff at $k expected=$e got=$g")
        }
        // 允许同距离的排序并列差异，但距离多重集必须一致
        val ed = expected.map { it.distance }.sorted()
        val gd = got.map { it.distance }.sorted()
        if (ed != gd) org.junit.Assert.fail("$tag distances expected=$ed got=$gd")
    }

    private val HIT_ORDER = Comparator<PatternWindow> { a, b ->
        when {
            a.distance != b.distance -> a.distance - b.distance
            a.minChunkX != b.minChunkX -> a.minChunkX - b.minChunkX
            else -> a.minChunkZ - b.minChunkZ
        }
    }

    private fun engine(source: GridSource, base: Array<IntArray>, locked: Boolean, radius: Int,
                       startCx: Int, startCz: Int, limit: Int = 0): PatternEngine.Result {
        return PatternEngine.search(
            source, base, base.size, base[0].size, locked, radius,
            source.minCx, source.maxCx, source.minCz, source.maxCz,
            startCx, startCz, limit, { false }
        ) { _, _, _, _ -> }
    }

    private fun windowKey(w: PatternWindow) = listOf(w.minChunkX, w.maxChunkX, w.minChunkZ, w.maxChunkZ)
    private fun uniqueSorted(hits: List<PatternWindow>): List<PatternWindow> =
        hits.distinctBy { windowKey(it) }.sortedWith(HIT_ORDER)

    private fun makeGrid(rnd: Random, minC: Int, maxC: Int, density: Double): GridSource {
        val w = maxC - minC + 1
        val h = w
        val live = BooleanArray(w * h) { rnd.nextDouble() < density }
        return GridSource(minC, maxC, minC, maxC, live)
    }

    private fun makePattern(rnd: Random, rows: Int, cols: Int): Array<IntArray> {
        val p = Array(rows) { IntArray(cols) { rnd.nextInt(3) } }
        var hasGreen = false
        for (r in 0 until rows) for (c in 0 until cols) if (p[r][c] == 2) hasGreen = true
        if (!hasGreen) p[0][0] = 2
        return p
    }

    @Test
    fun randomPatternsMatchReference() {
        val rnd = Random(20261210)
        val radius = 24
        var cases = 0
        repeat(250) { t ->
            val grid = makeGrid(rnd, -40, 40, 0.08 + rnd.nextDouble() * 0.55)
            val rows = 1 + rnd.nextInt(6)
            val cols = 1 + rnd.nextInt(6)
            val pat = makePattern(rnd, rows, cols)
            val locked = rnd.nextBoolean()
            val expected = reference(grid, pat, locked, radius, 3, -2)
            val got = uniqueSorted(engine(grid, pat, locked, radius, 3, -2).hits)
            assertHitsEqual("case $t pattern ${pat.contentDeepToString()}", expected, got)
            cases++
        }
        assertTrue(cases == 250)
    }

    @Test
    fun wordBoundaryWidthsMatchReference() {
        val rnd = Random(7)
        // 宽度故意不按 64 对齐（-33..33 共 67 个位置）
        repeat(60) {
            val grid = makeGrid(rnd, -33, 33, 0.2)
            val pat = makePattern(rnd, 1 + rnd.nextInt(7), 1 + rnd.nextInt(7))
            for (locked in listOf(false, true)) {
                val expected = reference(grid, pat, locked, 28, 0, 0)
                val got = uniqueSorted(engine(grid, pat, locked, 28, 0, 0).hits)
                assertHitsEqual("boundary locked=$locked pattern=${pat.contentDeepToString()}", expected, got)
            }
        }
    }

    @Test
    fun symmetricPatternRotationDedupHasSameResult() {
        val rnd = Random(99)
        val grid = makeGrid(rnd, -30, 30, 0.15)
        val pat = arrayOf(intArrayOf(2))
        val expected = reference(grid, pat, false, 20, 0, 0)
        val got = uniqueSorted(engine(grid, pat, false, 20, 0, 0).hits)
        assertHitsEqual("symmetric", expected, got)
        assertEquals(expected.size, got.size)
    }

    @Test
    fun boundedTopNKeepsNearestMatchingWindows() {
        val rnd = Random(123)
        val grid = makeGrid(rnd, -50, 50, 0.45)
        val pat = arrayOf(intArrayOf(2)) // 命中很多，强制触发截断
        val limit = 12
        val all = reference(grid, pat, true, 40, 0, 0)
        val res = engine(grid, pat, true, 40, 0, 0, limit)
        assertTrue("should truncate", res.truncated)
        assertEquals(limit, res.hits.size)
        val allKeys = all.map { windowKey(it) }.toSet()
        assertTrue(res.hits.all { windowKey(it) in allKeys })
        assertEquals(all.take(limit).map { it.distance }.sorted(), res.hits.map { it.distance }.sorted())
    }

    @Test
    fun noGreenPatternIsSkippedLikeBefore() {
        val grid = makeGrid(Random(1), -10, 10, 0.5)
        val pat = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0))
        assertEquals(emptyList<PatternWindow>(), reference(grid, pat, false, 8, 0, 0))
        assertEquals(0, engine(grid, pat, false, 8, 0, 0).hits.size)
    }

    @Test
    fun whiteConstraintsAreExact() {
        val rnd = Random(5)
        repeat(40) {
            val grid = makeGrid(rnd, -20, 20, 0.5)
            val pat = Array(3) { IntArray(3) { if (rnd.nextBoolean()) 2 else 1 } }
            pat[0][0] = 2
            val expected = reference(grid, pat, false, 15, 2, -1)
            val got = uniqueSorted(engine(grid, pat, false, 15, 2, -1).hits)
            assertHitsEqual("white", expected, got)
        }
    }
    @Test
    fun sevenBySevenRandomCasesMatchReference() {
        val rnd = Random(424242)
        repeat(80) {
            val grid = makeGrid(rnd, -45, 45, 0.1 + rnd.nextDouble() * 0.5)
            val pat = makePattern(rnd, 7, 7)
            for (locked in listOf(false, true)) {
                val expected = reference(grid, pat, locked, 30, 1, 2)
                val got = uniqueSorted(engine(grid, pat, locked, 30, 1, 2).hits)
                assertHitsEqual("7x7 locked=$locked", expected, got)
            }
        }
    }

    @Test
    fun asymmetricWorldAndStartOffsetMatchReference() {
        val rnd = Random(777)
        repeat(60) {
            val w = 63
            val h = 51
            val live = BooleanArray(w * h) { rnd.nextDouble() < 0.25 }
            val grid = GridSource(-21, -21 + w - 1, -17, -17 + h - 1, live)
            val pat = makePattern(rnd, 1 + rnd.nextInt(7), 1 + rnd.nextInt(7))
            for (locked in listOf(false, true)) {
                val expected = reference(grid, pat, locked, 33, 17, -9)
                val got = uniqueSorted(engine(grid, pat, locked, 33, 17, -9).hits)
                assertHitsEqual("asymmetric locked=$locked", expected, got)
            }
        }
    }

    @Test
    fun boundedTopNWithoutTruncationWhenHitsBelowLimit() {
        val rnd = Random(55)
        val grid = makeGrid(rnd, -20, 20, 0.02)
        val pat = arrayOf(intArrayOf(2))
        val res = engine(grid, pat, false, 12, 0, 0, 1000)
        assertTrue(!res.truncated)
        assertEquals(uniqueSorted(reference(grid, pat, false, 12, 0, 0)), uniqueSorted(res.hits))
    }

}
