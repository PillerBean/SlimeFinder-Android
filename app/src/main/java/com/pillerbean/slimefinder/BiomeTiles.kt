package com.pillerbean.slimefinder

import android.graphics.Bitmap
import android.util.LruCache

/**
 * 地图群系瓦片缓存：
 *  - 每瓦片 512×512 方块，按 16 方块/格（32×32 格）批量生成群系；
 *  - 渲染时把 32×32 的小位图放大绘制（生物群系本身是大区域，观感足够）；
 *  - 生成走 JNI biomeArea（cubiomes-bedrock genBiomes 批量），比逐点查询快得多。
 */
class BiomeTileCache(seed: Long, versionLabel: String) {
    companion object {
        const val TILE_BLOCKS = 512
        const val CELL_BLOCKS = 16
        const val CELLS = TILE_BLOCKS / CELL_BLOCKS
    }

    private val tiles = object : LruCache<Long, Bitmap>(96) {
        override fun sizeOf(key: Long, value: Bitmap): Int = 1
    }

    init {
        if (Native.available) Native.setWorld(seed, versionLabel)
    }

    fun tile(tileX: Int, tileZ: Int): Bitmap? {
        val key = (tileX.toLong() shl 32) xor (tileZ.toLong() and 0xFFFFFFFFL)
        tiles.get(key)?.let { return it }
        if (!Native.available) return null
        val ids = try {
            Native.biomeArea(CELL_BLOCKS, tileX * TILE_BLOCKS, tileZ * TILE_BLOCKS, CELLS, CELLS)
        } catch (t: Throwable) {
            null
        } ?: return null
        if (ids.size != CELLS * CELLS) return null
        val bmp = Bitmap.createBitmap(CELLS, CELLS, Bitmap.Config.ARGB_8888)
        val px = IntArray(CELLS * CELLS) { i -> BiomeColors.colorFor(ids[i]) }
        bmp.setPixels(px, 0, CELLS, 0, 0, CELLS, CELLS)
        tiles.put(key, bmp)
        return bmp
    }
}
