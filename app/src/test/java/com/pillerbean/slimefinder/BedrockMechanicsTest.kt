package com.pillerbean.slimefinder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 基岩版 v3.18.3「棋盘多层式」机制断言的 Host 代码级测试（无需模拟器）。 */
class BedrockMechanicsTest {

    private fun idx(label: String) = BEDROCK_VERSIONS.indexOf(label)

    @Test
    fun modernVersionsUse16CheckerLayers() {
        for (label in listOf("26.60-26.66", "26.40-26.50", "26.30", "1.21.60-26.10", "1.18")) {
            val i = idx(label)
            assertTrue(label, i >= 0)
            assertTrue(label, BedrockMechanics.isModern(i))
            assertEquals(label, 16, BedrockMechanics.layersTotal(i))
            assertEquals(label, -64, BedrockMechanics.worldMinY(i))
            assertArrayEquals(
                label,
                intArrayOf(-64, -60, -56, -52, -48, -44, -40, -36, -32, -28, -24, -20, -16, -12, -8, -4),
                BedrockMechanics.floorYs(i)
            )
            assertArrayEquals(
                label,
                intArrayOf(-63, -59, -55, -51, -47, -43, -39, -35, -31, -27, -23, -19, -15, -11, -7, -3),
                BedrockMechanics.spawnYs(i)
            )
            assertEquals(label, "checker_layered", BedrockMechanics.architectureId(i))
            assertEquals(label, "棋盘多层式", BedrockMechanics.architectureName(i))
            // 最高传送门必须 <= Y0（避免 Y>0 的门刷新僵尸猪灵）
            assertTrue(label, BedrockMechanics.spawnYs(i).maxOrNull()!! <= 0)
        }
    }

    @Test
    fun pre118KeepsLegacy10Layers() {
        for (label in listOf("1.16-1.17.30", "1.14", "1.7-1.13", "1.4-1.6", "1.2", "1.1", "1.0")) {
            val i = idx(label)
            assertTrue(label, i >= 0)
            assertFalse(label, BedrockMechanics.isModern(i))
            assertEquals(label, 10, BedrockMechanics.layersTotal(i))
            assertEquals(label, 0, BedrockMechanics.worldMinY(i))
            assertArrayEquals(label, IntArray(10) { 4 * it }, BedrockMechanics.floorYs(i))
            assertArrayEquals(label, IntArray(10) { 4 * it + 1 }, BedrockMechanics.spawnYs(i))
            assertEquals(label, "classic_layered", BedrockMechanics.architectureId(i))
            assertEquals(label, "旧版多层式", BedrockMechanics.architectureName(i))
            assertEquals(label, 37, BedrockMechanics.spawnYs(i).maxOrNull()!!)
        }
    }

    @Test
    fun checkerParityAnchorsAtWorldOriginIncludingNegatives() {
        assertTrue(BedrockMechanics.checkerPortalAt(0, 0))
        assertFalse(BedrockMechanics.checkerPortalAt(0, 1))
        assertFalse(BedrockMechanics.checkerPortalAt(1, 0))
        assertTrue(BedrockMechanics.checkerPortalAt(1, 1))
        assertTrue(BedrockMechanics.checkerPortalAt(-1, 1))
        assertFalse(BedrockMechanics.checkerPortalAt(-1, 0))
        assertTrue(BedrockMechanics.checkerPortalAt(-2, -2))
        assertFalse(BedrockMechanics.checkerPortalAt(-2, -1))
    }

    @Test
    fun sulfurProfileThresholdUnchanged() {
        assertTrue(BedrockMechanics.hasSulfur(idx("26.30")))
        assertTrue(BedrockMechanics.hasSulfur(idx("26.40-26.50")))
        assertTrue(BedrockMechanics.hasSulfur(idx("26.60-26.66")))
        assertFalse(BedrockMechanics.hasSulfur(idx("1.21.60-26.10")))
        assertFalse(BedrockMechanics.hasSulfur(idx("1.18")))
    }
}
