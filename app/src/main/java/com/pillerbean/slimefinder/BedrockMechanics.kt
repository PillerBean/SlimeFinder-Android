package com.pillerbean.slimefinder

/**
 * 基岩版「棋盘多层式」农场机制（桌面 v3.18.3.0 / v3.19.0.0 起）。
 *
 * - 1.18+（F=-64 起，4 格层高 / 3 格空气）：平台层 -64,-60,…, -4，共 16 层；
 *   传送门在平台上方 1 格（-63…-3）；世界坐标 (x+z) 偶数铺单格门，奇数为刷怪面。
 *   最高门 Y=-3（≤Y0，避免 Y>0 的门随机刷僵尸猪灵）。
 * - 1.18 前：保留旧版 10 层（F=0..36，门 Y=1..37）。
 * - 效率面积口径不变：整层面积全部计入（棋盘只改门布局，不改变面积权重）。
 */
object BedrockMechanics {
    const val LAYER_PITCH = 4
    const val CHECKER_LAYER_COUNT = 16
    const val CLASSIC_LAYER_COUNT = 10

    fun isModern(versionIndex: Int): Boolean =
        versionIndex <= BEDROCK_VERSIONS.indexOf("1.18")

    fun hasSulfur(versionIndex: Int): Boolean =
        versionIndex <= BEDROCK_VERSIONS.indexOf("26.30")

    fun layersTotal(versionIndex: Int): Int =
        if (isModern(versionIndex)) CHECKER_LAYER_COUNT else CLASSIC_LAYER_COUNT

    fun worldMinY(versionIndex: Int): Int = if (isModern(versionIndex)) -64 else 0

    /** 平台层 floorY。1.18+：-64..-4（16 层）；1.18 前：0..36（10 层）。 */
    fun floorYs(versionIndex: Int): IntArray =
        if (isModern(versionIndex)) IntArray(CHECKER_LAYER_COUNT) { worldMinY(versionIndex) + it * LAYER_PITCH }
        else IntArray(CLASSIC_LAYER_COUNT) { it * LAYER_PITCH }

    /** 传送门/刷怪生效 Y = floorY + 1。1.18+：-63..-3；1.18 前：1..37。 */
    fun spawnYs(versionIndex: Int): IntArray = floorYs(versionIndex).let { a -> IntArray(a.size) { a[it] + 1 } }

    fun architectureId(versionIndex: Int): String =
        if (isModern(versionIndex)) "checker_layered" else "classic_layered"

    fun architectureName(versionIndex: Int): String =
        if (isModern(versionIndex)) "棋盘多层式" else "旧版多层式"

    /** 1.18+ 棋盘门：世界 (x+z) 偶数处为传送门；负数坐标同样按位奇偶判断。 */
    fun checkerPortalAt(worldX: Int, worldZ: Int): Boolean =
        ((worldX + worldZ) and 1) == 0
}
