package com.pillerbean.slimefinder

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.Collections
import java.util.concurrent.Executors

/**
 * 地图瓦片缓存（参照桌面 MapPreviewWidget 的双分辨率 + 128×128 分块缓存）：
 *  - 双分辨率：屏幕缩放 >= 4 px/方块用 1:1 群系格，否则 1:4；每瓦片固定 128×128 格；
 *  - 群系色做去饱和（82% 原色 + 18% 灰），使史莱姆区块更显眼；
 *  - 史莱姆区块直接烘焙进瓦片（填充 + 描边），每帧每瓦片仅一次 drawBitmap；
 *  - 瓦片后台生成，主线程零重计算。
 */
class MapTileCache(private val world: SlimeWorld?, seed: Long, versionLabel: String) {
    companion object {
        const val CELLS = 128
        const val MIN_PX_PER_BLOCK_FOR_1TO1 = 4.0

        /** 双精度档 + 远缩放粗档（保证缩小后瓦片数量可控）：4px+ -> 1:1，0.3px+ -> 1:4，更远 -> 1:16。 */
        fun detailForScale(pxPerBlock: Float): Int = when {
            pxPerBlock >= MIN_PX_PER_BLOCK_FOR_1TO1 -> 1
            pxPerBlock >= 0.3f -> 4
            else -> 16
        }
    }

    private val cache = object : LruCache<Long, Bitmap>(256) {
        override fun sizeOf(key: Long, value: Bitmap): Int = 1
    }
    private val pending = Collections.synchronizedSet(HashSet<Long>())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "map-biome-tiles").apply { isDaemon = true }
    }
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    var onTileLoaded: (() -> Unit)? = null

    init {
        if (Native.available) Native.setWorld(seed, versionLabel)
    }

    fun get(detail: Int, tileX: Int, tileZ: Int): Bitmap? {
        val key = keyOf(detail, tileX, tileZ)
        cache.get(key)?.let { return it }
        if (pending.add(key)) {
            executor.execute {
                val bmp = try {
                    build(detail, tileX, tileZ)
                } catch (t: Throwable) {
                    null
                }
                handler.post {
                    if (bmp != null) cache.put(key, bmp)
                    pending.remove(key)
                    onTileLoaded?.invoke()
                }
            }
        }
        return null
    }

    private fun keyOf(detail: Int, tileX: Int, tileZ: Int): Long =
        (detail.toLong() shl 60) xor (tileX.toLong() shl 30) xor (tileZ.toLong() and 0x3FFFFFFFL)

    private fun build(detail: Int, tileX: Int, tileZ: Int): Bitmap? {
        if (!Native.available) return null
        val tileBlocks = CELLS * detail
        val blockX = tileX * tileBlocks
        val blockZ = tileZ * tileBlocks
        val ids = Native.biomeArea(detail, blockX, blockZ, CELLS, CELLS) ?: return null
        if (ids.size != CELLS * CELLS) return null

        val bmp = Bitmap.createBitmap(CELLS, CELLS, Bitmap.Config.ARGB_8888)
        val px = IntArray(CELLS * CELLS) { desaturate(BiomeColors.colorFor(ids[it])) }
        bmp.setPixels(px, 0, CELLS, 0, 0, CELLS, CELLS)

        val w = world ?: return bmp
        val canvas = Canvas(bmp)
        val fill = Paint().apply { color = 0xA82ED678.toInt() }
        val edgeColor = 0xF010964E.toInt()
        val cellsPerChunk = 16 / detail                  // detail4 -> 4, detail1 -> 16
        val chunksPerTile = tileBlocks / 16              // detail4 -> 32, detail1 -> 8
        val chunkCx0 = Math.floorDiv(blockX, 16)
        val chunkCz0 = Math.floorDiv(blockZ, 16)
        val border = Paint().apply {
            style = Paint.Style.STROKE
            color = edgeColor
            strokeWidth = 1f
            isAntiAlias = false
        }
        for (iz in 0 until chunksPerTile) {
            for (ix in 0 until chunksPerTile) {
                val cx = chunkCx0 + ix
                val cz = chunkCz0 + iz
                if (!w.contains(cx, cz) || !w.isSlime(cx, cz)) continue
                val l = (ix * cellsPerChunk).toFloat()
                val t = (iz * cellsPerChunk).toFloat()
                val r = l + cellsPerChunk
                val b = t + cellsPerChunk
                if (cellsPerChunk <= 1) {
                    // 远缩放：1 像素≈1 区块，直接铺满亮色即可
                    canvas.drawRect(l, t, r, b, fill)
                } else {
                    canvas.drawRect(l + 0.5f, t + 0.5f, r - 0.5f, b - 0.5f, border)
                    canvas.drawRect(l + 1f, t + 1f, r - 1f, b - 1f, fill)
                }
            }
        }
        return bmp
    }

    private fun desaturate(rgb: Int): Int {
        val r = (rgb ushr 16) and 0xFF
        val g = (rgb ushr 8) and 0xFF
        val b = rgb and 0xFF
        val gray = (r * 30 + g * 59 + b * 11) / 100
        val nr = (r * 82 + gray * 18) / 100
        val ng = (g * 82 + gray * 18) / 100
        val nb = (b * 82 + gray * 18) / 100
        return (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
    }
}
