package com.pillerbean.slimefinder

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.Collections
import java.util.concurrent.Executors

/**
 * 地图瓦片缓存（异步生成，主线程只负责 drawBitmap）：
 *  - 每瓦片 512×512 方块；
 *  - 群系：4 方块/格（128×128 位图，cubiomes genBiomes，与桌面地图同分辨率口径）；
 *  - 史莱姆：32×32 区块透明覆盖位图；
 *  - 生成放在单线程后台，完成后回调 invalidate，避免拖动时卡顿。
 */
class MapTileCache(private val world: SlimeWorld?, seed: Long, versionLabel: String) {
    companion object {
        const val TILE_BLOCKS = 512
        const val BIOME_SCALE = 4
        const val BIOME_CELLS = TILE_BLOCKS / BIOME_SCALE // 128
        const val SLIME_CELLS = TILE_BLOCKS / 16          // 32
        const val SLIME_COLOR = 0xC83E7A4E.toInt()
    }

    data class Tile(val bitmap: Bitmap)

    private val cache = object : LruCache<Long, Tile>(64) {
        override fun sizeOf(key: Long, value: Tile): Int = 1
    }
    private val pending = Collections.synchronizedSet(HashSet<Long>())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "map-tiles").apply { isDaemon = true }
    }
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    var onTileLoaded: (() -> Unit)? = null

    init {
        if (Native.available) Native.setWorld(seed, versionLabel)
    }

    fun get(tileX: Int, tileZ: Int): Tile? {
        val key = keyOf(tileX, tileZ)
        cache.get(key)?.let { return it }
        if (pending.add(key)) {
            executor.execute {
                val tile = try {
                    build(tileX, tileZ)
                } catch (t: Throwable) {
                    null
                }
                handler.post {
                    if (tile != null) cache.put(key, tile)
                    pending.remove(key)
                    onTileLoaded?.invoke()
                }
            }
        }
        return null
    }

    private fun keyOf(tileX: Int, tileZ: Int): Long =
        (tileX.toLong() shl 32) xor (tileZ.toLong() and 0xFFFFFFFFL)

    private fun build(tileX: Int, tileZ: Int): Tile? {
        if (!Native.available) return null
        val blockX = tileX * TILE_BLOCKS
        val blockZ = tileZ * TILE_BLOCKS
        val ids = Native.biomeArea(BIOME_SCALE, blockX, blockZ, BIOME_CELLS, BIOME_CELLS)
            ?: return null
        if (ids.size != BIOME_CELLS * BIOME_CELLS) return null
        val biome = Bitmap.createBitmap(BIOME_CELLS, BIOME_CELLS, Bitmap.Config.ARGB_8888)
        val biomePx = IntArray(BIOME_CELLS * BIOME_CELLS) { BiomeColors.colorFor(ids[it]) }
        biome.setPixels(biomePx, 0, BIOME_CELLS, 0, 0, BIOME_CELLS, BIOME_CELLS)

        val slime = Bitmap.createBitmap(SLIME_CELLS, SLIME_CELLS, Bitmap.Config.ARGB_8888)
        val slimePx = IntArray(SLIME_CELLS * SLIME_CELLS)
        val w = world
        if (w != null) {
            val cx0 = tileX * SLIME_CELLS
            val cz0 = tileZ * SLIME_CELLS
            for (iz in 0 until SLIME_CELLS) {
                for (ix in 0 until SLIME_CELLS) {
                    val cx = cx0 + ix
                    val cz = cz0 + iz
                    if (w.contains(cx, cz) && w.isSlime(cx, cz)) {
                        slimePx[iz * SLIME_CELLS + ix] = SLIME_COLOR
                    }
                }
            }
        }
        slime.setPixels(slimePx, 0, SLIME_CELLS, 0, 0, SLIME_CELLS, SLIME_CELLS)
        // 合成为单张瓦片位图：每帧每瓦片只需一次 drawBitmap
        val composed = android.graphics.Canvas(biome)
        composed.drawBitmap(slime, null,
            android.graphics.RectF(0f, 0f, BIOME_CELLS.toFloat(), BIOME_CELLS.toFloat()),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return Tile(biome)
    }
}
