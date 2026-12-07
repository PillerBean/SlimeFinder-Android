package com.pillerbean.slimefinder

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.system.Os
import android.util.LruCache
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Inflater

/**
 * 内置史莱姆缓存读取器（pack 格式见 tools/cachegen/pack_from_raw.py）：
 *   - assets/slimecache.pack 以 stored 方式入 APK，通过 AssetFileDescriptor + Os.pread 随机读；
 *   - 512×512 区块瓦片 zlib 解压，LruCache 缓存；
 *   - 区块判定与种子/版本无关（全局位图）。
 */
class SlimeWorld private constructor(
    private val afd: AssetFileDescriptor,
    private val fd: FileDescriptor,
    val minCx: Int,
    val minCz: Int,
    val tilesX: Int,
    val tilesZ: Int,
    val tileSize: Int,
    private val tileRawBytes: Int,
    private val offsets: LongArray,
    private val compSizes: IntArray
) {
    companion object {
        private const val MAGIC = 0x534C4D46 // "SLMF"
        private const val PACK_ASSET = "slimecache.pack"

        fun open(context: Context): SlimeWorld? {
            return try {
                val afd = context.assets.openFd(PACK_ASSET)
                val fd = afd.fileDescriptor
                val base = afd.startOffset
                val header = ByteArray(36)
                readFully(fd, base, header, 0, header.size)
                val magic = String(header, 0, 4, Charsets.US_ASCII)
                if (magic != "SLMF") {
                    android.util.Log.e("SlimeFinder", "cache pack bad magic: $magic")
                    afd.close(); return null
                }
                val bb = ByteBuffer.wrap(header, 4, header.size - 4).order(ByteOrder.LITTLE_ENDIAN)
                val version = bb.int
                if (version != 1) {
                    android.util.Log.e("SlimeFinder", "cache pack bad version: $version")
                    afd.close(); return null
                }
                val tileSize = bb.int
                val minCx = bb.int
                val minCz = bb.int
                val tilesX = bb.int
                val tilesZ = bb.int
                val tileRaw = bb.int
                bb.int // flags
                val count = tilesX * tilesZ
                val indexBytes = ByteArray(count * 16)
                readFully(fd, base + 36, indexBytes, 0, indexBytes.size)
                val ib = ByteBuffer.wrap(indexBytes).order(ByteOrder.LITTLE_ENDIAN)
                val offsets = LongArray(count)
                val compSizes = IntArray(count)
                for (i in 0 until count) {
                    offsets[i] = ib.long
                    compSizes[i] = ib.int
                    ib.int // crc32（运行期不做全量校验）
                }
                val world = SlimeWorld(afd, fd, minCx, minCz, tilesX, tilesZ, tileSize, tileRaw,
                    offsets, compSizes)
                android.util.Log.i("SlimeFinder", "cache pack loaded: cx " + minCx + ".." +
                    (minCx + tilesX * tileSize - 1) + ", tiles=" + (tilesX * tilesZ))
                // 自检：25 个已知史莱姆坐标 + 64×64 区域密度
                val known = intArrayOf(7,-8, -6,-7, 4,-6, 0,-5, -8,-4, 6,-4, 7,-3, -3,-2, 0,-2,
                    1,-2, -8,-1, -4,-1, -3,-1, -6,0, -1,0, 3,0, 3,1, -4,2, -7,3, -8,4, -6,8, 4,7, 6,5, 8,-1, 0,6)
                var okCount = 0
                var i = 0
                while (i < known.size) {
                    if (world.isSlime(known[i], known[i + 1])) okCount++
                    i += 2
                }
                var density = 0
                for (cz in 0 until 64) for (cx in 0 until 64) if (world.isSlime(cx, cz)) density++
                android.util.Log.i("SlimeFinder", "cache self-check: known=$okCount/" + (known.size / 2) +
                    ", density64=" + density)
                world
            } catch (t: Throwable) {
                android.util.Log.e("SlimeFinder", "cache pack open failed", t)
                null
            }
        }

        private fun readFully(fd: FileDescriptor, offset: Long, dst: ByteArray, dstOff: Int, len: Int) {
            var done = 0
            val tmp = ByteArray(len)
            while (done < len) {
                val n = Os.pread(fd, tmp, done, len - done, offset + done)
                if (n <= 0) throw IllegalStateException("pread EOF")
                System.arraycopy(tmp, done, dst, dstOff + done, n)
                done += n
            }
        }
    }

    private val base = afd.startOffset
    private val tileCache = object : LruCache<Int, ByteArray>(96) {
        override fun sizeOf(key: Int, value: ByteArray): Int = 1
    }

    val maxCx: Int get() = minCx + tilesX * tileSize - 1
    val maxCz: Int get() = minCz + tilesZ * tileSize - 1

    /** 内置缓存覆盖半径（区块，按对称范围显示，例如 ±1024）。 */
    val radiusChunks: Int get() = minOf(-minCx, maxCx + 1)

    fun contains(cx: Int, cz: Int): Boolean =
        cx in minCx..maxCx && cz in minCz..maxCz

    fun isSlime(cx: Int, cz: Int): Boolean {
        if (!contains(cx, cz)) return false
        val txi = (cx - minCx) / tileSize
        val tzi = (cz - minCz) / tileSize
        val tile = tile(tzi * tilesX + txi) ?: return false
        val row = (cz - minCz) % tileSize
        val col = (cx - minCx) % tileSize
        val rowBytes = tileSize / 8
        val b = tile[row * rowBytes + (col shr 3)].toInt()
        return (b ushr (col and 7)) and 1 == 1
    }

    private fun tile(index: Int): ByteArray? {
        tileCache.get(index)?.let { return it }
        val off = offsets[index]
        val size = compSizes[index]
        if (off < 0 || size <= 0) return null
        return try {
            val comp = ByteArray(size)
            readAt(base + off, comp)
            val out = ByteArray(tileRawBytes)
            val inflater = Inflater()
            inflater.setInput(comp)
            var total = 0
            while (!inflater.finished() && total < out.size) {
                val n = inflater.inflate(out, total, out.size - total)
                if (n == 0 && inflater.needsInput()) break
                total += n
            }
            inflater.end()
            if (total != tileRawBytes) return null
            tileCache.put(index, out)
            out
        } catch (t: Throwable) {
            null
        }
    }

    private fun readAt(offset: Long, dst: ByteArray) {
        readFully(fd, offset, dst, 0, dst.size)
    }

    /** 统计区域内的史莱姆区块数量（用于农场候选初筛）。 */
    fun slimeCount(cx0: Int, cz0: Int, w: Int, h: Int): Int {
        var n = 0
        for (cz in cz0 until cz0 + h) for (cx in cx0 until cx0 + w) {
            if (isSlime(cx, cz)) n++
        }
        return n
    }
}
