package com.pillerbean.slimefinder

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.system.Os
import android.util.LruCache
import java.io.Closeable
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Inflater

/**
 * 内置/已构建史莱姆缓存读取器（pack 格式见 tools/cachegen/pack_from_raw.py）：
 *   - assets/slimecache*.pack 以 stored 方式入 APK，或 filesDir/cache/slimecache_N.pack；
 *   - 512×512 区块瓦片 zlib 解压，LruCache 缓存；
 *   - 区块判定与种子/版本无关（全局位图）。
 */
class SlimeWorld private constructor(
    private val closeable: Closeable,
    private val fd: FileDescriptor,
    private val base: Long,
    val minCx: Int,
    val minCz: Int,
    val tilesX: Int,
    val tilesZ: Int,
    val tileSize: Int,
    private val tileRawBytes: Int,
    private val offsets: LongArray,
    private val compSizes: IntArray
) : Closeable, SlimeRowSource {

    companion object {
        private const val PACK_ASSET = "slimecache.pack"

        private val KNOWN = intArrayOf(
            7, -8, -6, -7, 4, -6, 0, -5, -8, -4, 6, -4, 7, -3, -3, -2, 0, -2,
            1, -2, -8, -1, -4, -1, -3, -1, -6, 0, -1, 0, 3, 0, 3, 1, -4, 2,
            -7, 3, -8, 4, -6, 8, 4, 7, 6, 5, 8, -1, 0, 6
        )

        fun open(context: Context): SlimeWorld? {
            return try {
                openFromAsset(context, PACK_ASSET)
            } catch (t: Throwable) {
                android.util.Log.e("SlimeFinder", "asset cache open failed", t)
                null
            }
        }

        fun openAsset(context: Context, assetName: String): SlimeWorld? {
            return try {
                openFromAsset(context, assetName)
            } catch (t: Throwable) {
                android.util.Log.e("SlimeFinder", "asset cache open failed: $assetName", t)
                null
            }
        }

        fun openFile(file: File): SlimeWorld? {
            return try {
                val fis = FileInputStream(file)
                openFrom(null, fis.fd, 0L, fis)
            } catch (t: Throwable) {
                android.util.Log.e("SlimeFinder", "file cache open failed: ${file.name}", t)
                null
            }
        }

        private fun openFromAsset(context: Context, assetName: String): SlimeWorld? {
            val afd = context.assets.openFd(assetName)
            return try {
                openFrom(null, afd.fileDescriptor, afd.startOffset, afd)
            } catch (t: Throwable) {
                afd.close()
                throw t
            }
        }

        private fun openFrom(context: Context?, fd: FileDescriptor, base: Long,
                             closeable: Closeable): SlimeWorld? {
            val header = ByteArray(36)
            readFully(fd, base, header, 0, header.size)
            val magic = String(header, 0, 4, Charsets.US_ASCII)
            require(magic == "SLMF") { "cache pack bad magic: $magic" }
            val bb = ByteBuffer.wrap(header, 4, header.size - 4).order(ByteOrder.LITTLE_ENDIAN)
            val version = bb.int
            require(version == 1) { "cache pack bad version: $version" }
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
                ib.int // crc32 由 CacheManager 全量校验
            }
            val world = SlimeWorld(closeable, fd, base, minCx, minCz, tilesX, tilesZ, tileSize,
                tileRaw, offsets, compSizes)
            android.util.Log.i("SlimeFinder", "cache pack loaded: cx " + minCx + ".." +
                (minCx + tilesX * tileSize - 1) + ", tiles=" + count +
                (if (context != null) "" else " (file)"))
            var okCount = 0
            var i = 0
            while (i < KNOWN.size) {
                if (world.isSlime(KNOWN[i], KNOWN[i + 1])) okCount++
                i += 2
            }
            var density = 0
            for (cz in 0 until 64) for (cx in 0 until 64) if (world.isSlime(cx, cz)) density++
            android.util.Log.i("SlimeFinder", "cache self-check: known=$okCount/" + (KNOWN.size / 2) +
                ", density64=" + density)
            return world
        }

        /** 全量校验 pack：魔数/版本/索引/每个瓦片 crc32。用于启动强制检查与构建后校验。 */
        fun verifyPack(fd: FileDescriptor, base: Long, onProgress: ((Int) -> Unit)? = null): Boolean {
            return try {
                val header = ByteArray(36)
                readFully(fd, base, header, 0, header.size)
                if (String(header, 0, 4, Charsets.US_ASCII) != "SLMF") return false
                val bb = ByteBuffer.wrap(header, 4, header.size - 4).order(ByteOrder.LITTLE_ENDIAN)
                if (bb.int != 1) return false
                val tileSize = bb.int
                val minCx = bb.int
                val minCz = bb.int
                val tilesX = bb.int
                val tilesZ = bb.int
                val tileRaw = bb.int
                bb.int
                if (tileSize <= 0 || tileRaw != tileSize * tileSize / 8) return false
                val count = tilesX * tilesZ
                if (count <= 0 || count > 262144) return false
                val indexBytes = ByteArray(count * 16)
                readFully(fd, base + 36, indexBytes, 0, indexBytes.size)
                val ib = ByteBuffer.wrap(indexBytes).order(ByteOrder.LITTLE_ENDIAN)
                val inflater = Inflater()
                val out = ByteArray(tileRaw)
                try {
                    for (i in 0 until count) {
                        val off = ib.long
                        val compSize = ib.int
                        val crc = ib.int
                        if (off < 0 || compSize <= 0 || compSize > 1 shl 20) return false
                        val comp = ByteArray(compSize)
                        readFully(fd, base + off, comp, 0, comp.size)
                        inflater.reset()
                        inflater.setInput(comp)
                        var total = 0
                        while (!inflater.finished() && total < out.size) {
                            val n = inflater.inflate(out, total, out.size - total)
                            if (n == 0 && inflater.needsInput()) break
                            total += n
                        }
                        if (total != tileRaw) return false
                        val actual = CRC32().apply { update(out) }.value.toInt()
                        if (actual != crc) return false
                        if (onProgress != null && (i and 31) == 0) {
                            onProgress((i * 100 / count).coerceIn(0, 99))
                        }
                    }
                } finally {
                    inflater.end()
                }
                onProgress?.invoke(100)
                true
            } catch (t: Throwable) {
                android.util.Log.e("SlimeFinder", "verifyPack failed", t)
                false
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

    private val tileCache = object : LruCache<Int, ByteArray>(96) {
        override fun sizeOf(key: Int, value: ByteArray): Int = 1
    }

    val maxCx: Int get() = minCx + tilesX * tileSize - 1
    val maxCz: Int get() = minCz + tilesZ * tileSize - 1

    /** 缓存覆盖半径（区块，按对称范围显示，例如 ±1024）。 */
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

    /** 读取一行区块位图并按 64 位字打包（bit i = cx0+i），供图案字级并行匹配使用。 */
    override fun fillRowWords(cz: Int, cx0: Int, count: Int, out: LongArray) {
        java.util.Arrays.fill(out, 0L)
        if (count <= 0 || out.isEmpty()) return
        if (cz < minCz || cz > maxCz) return
        val row = (cz - minCz) % tileSize
        val tzi = (cz - minCz) / tileSize
        var i = 0
        while (i < count) {
            val cx = cx0 + i
            if (cx < minCx || cx > maxCx) {
                i++
                continue
            }
            val txi = (cx - minCx) / tileSize
            val tile = tile(tzi * tilesX + txi)
            val col0 = (cx - minCx) % tileSize
            val n = minOf(count - i, tileSize - col0)
            if (tile != null) {
                val rowBase = row * (tileSize / 8)
                for (k in 0 until n) {
                    val col = col0 + k
                    if (((tile[rowBase + (col shr 3)].toInt() ushr (col and 7)) and 1) == 1) {
                        val rel = i + k
                        out[rel ushr 6] = out[rel ushr 6] or (1L shl (rel and 63))
                    }
                }
            }
            i += n
        }
    }

    /**
     * 快速读取一行区块位图（0/1，每区块 1 字节），用于方形预筛/环带上界复核。
     * out.size 必须 >= count；越界区块填 0。
     */
    fun fillRowBits(cz: Int, cx0: Int, count: Int, out: ByteArray) {
        if (count <= 0) return
        if (cz < minCz || cz > maxCz) {
            java.util.Arrays.fill(out, 0, minOf(count, out.size), 0)
            return
        }
        val row = (cz - minCz) % tileSize
        val tzi = (cz - minCz) / tileSize
        var i = 0
        while (i < count) {
            val cx = cx0 + i
            if (cx < minCx || cx > maxCx) {
                out[i] = 0
                i++
                continue
            }
            val txi = (cx - minCx) / tileSize
            val tile = tile(tzi * tilesX + txi)
            val col0 = (cx - minCx) % tileSize
            val n = minOf(count - i, tileSize - col0)
            if (tile == null) {
                java.util.Arrays.fill(out, i, i + n, 0)
            } else {
                val rowBase = row * (tileSize / 8)
                for (k in 0 until n) {
                    val col = col0 + k
                    val b = tile[rowBase + (col shr 3)].toInt()
                    out[i + k] = ((b ushr (col and 7)) and 1).toByte()
                }
            }
            i += n
        }
    }

    /** 统计区域内的史莱姆区块数量（用于农场候选初筛）。 */
    fun slimeCount(cx0: Int, cz0: Int, w: Int, h: Int): Int {
        var n = 0
        for (cz in cz0 until cz0 + h) for (cx in cx0 until cx0 + w) {
            if (isSlime(cx, cz)) n++
        }
        return n
    }

    override fun close() {
        try {
            closeable.close()
        } catch (ignore: Throwable) {
        }
    }
}
