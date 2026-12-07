package com.pillerbean.slimefinder

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * 缓存档位管理：内置 1024/4096 pack 直接复制构建；更大的档位（16384/65536）由设备端
 * native MT19937 生成 pack，耗时与存储随档位增大。启动必须校验通过后才能进入应用。
 */
class CacheManager(private val context: Context) {

    data class Tier(
        val radius: Int,
        val assetName: String,
        val assetBytes: Long,
        val hasAsset: Boolean,
        val estimatedBytes: Long,
        val estimatedMinutes: Int
    ) {
        val label: String get() = "±$radius 区块"
        val sizeText: String
            get() = when {
                hasAsset && assetBytes >= 1024L * 1024L -> String.format("%.1f MB 内置包", assetBytes / 1048576.0)
                hasAsset -> String.format("%.0f KB 内置包", assetBytes / 1024.0)
                estimatedBytes >= 1024L * 1024L * 1024L ->
                    String.format("%.2f GB 需本地生成", estimatedBytes / 1073741824.0)
                else -> String.format("%.0f MB 需本地生成", estimatedBytes / 1048576.0)
            }
        val note: String
            get() = when {
                hasAsset -> "即时构建"
                radius >= 65536 -> "约 1.5–2.5 小时"
                radius >= 16384 -> "约 5–10 分钟"
                else -> "约 1 分钟"
            }
    }

    companion object {
        const val TIER_1024 = 1024
        const val TIER_4096 = 4096
        const val TIER_16384 = 16384
        const val TIER_65536 = 65536
        val RADII = intArrayOf(TIER_1024, TIER_4096, TIER_16384, TIER_65536)
        const val MAX_RADIUS = TIER_65536
        private const val TILE = 512
        private const val TILE_RAW = 32768

        fun assetName(radius: Int): String = when (radius) {
            TIER_1024 -> "slimecache.pack"
            else -> "slimecache_$radius.pack"
        }

        /** 生成后的 pack 预估大小（raw 位图 × 压缩率 0.55，实测 16384 为 72.1MB/134.2MB≈0.537）。 */
        fun estimatedPackBytes(radius: Int): Long {
            val raw = radius.toLong() * radius.toLong() / 2L // (2r)^2/8
            return (raw * 0.55).toLong()
        }
    }

    private val prefs = context.getSharedPreferences("cache", Context.MODE_PRIVATE)
    val cacheDir: File = File(context.filesDir, "cache").apply { mkdirs() }

    fun activeTier(): Int = prefs.getInt("activeTier", 0)

    fun setActiveTier(radius: Int) {
        prefs.edit().putInt("activeTier", radius).apply()
    }

    fun packFile(radius: Int): File = File(cacheDir, "slimecache_$radius.pack")

    fun tiers(): List<Tier> = RADII.map { r ->
        val asset = assetName(r)
        val bytes = assetBytes(asset)
        val hasAsset = bytes > 0
        Tier(
            radius = r,
            assetName = asset,
            assetBytes = bytes,
            hasAsset = hasAsset,
            estimatedBytes = if (hasAsset) bytes else estimatedPackBytes(r),
            estimatedMinutes = when (r) {
                TIER_16384 -> 8
                TIER_65536 -> 140
                else -> 1
            }
        )
    }

    fun tier(radius: Int): Tier = tiers().first { it.radius == radius }

    fun maxAvailableRadius(): Int = RADII.maxOf { it }

    private fun assetBytes(asset: String): Long {
        return try {
            context.assets.openFd(asset).use { it.length }
        } catch (t: Throwable) {
            0L
        }
    }

    /** 构建所需临时空间（pack 之外再留生成临时文件的余量）。 */
    fun requiredBytes(radius: Int): Long {
        val t = tier(radius)
        return (t.estimatedBytes * 3 / 2) + 32L * 1024 * 1024
    }

    fun canBuild(radius: Int): Boolean {
        if (!Native.available) return false
        return try {
            cacheDir.usableSpace >= requiredBytes(radius)
        } catch (t: Throwable) {
            true
        }
    }

    /** 校验内部存储中的某个档位缓存文件。 */
    fun verify(file: File, onProgress: ((Int) -> Unit)? = null): Boolean {
        if (!file.isFile || file.length() <= 0) return false
        return try {
            FileInputStream(file).use { fis ->
                SlimeWorld.verifyPack(fis.fd, 0L, onProgress)
            }
        } catch (t: Throwable) {
            android.util.Log.e("SlimeFinder", "verify cache failed: ${file.name}", t)
            false
        }
    }

    fun verifyActive(onProgress: ((Int) -> Unit)? = null): Boolean {
        val tier = activeTier()
        if (tier <= 0) return false
        return verify(packFile(tier), onProgress)
    }

    fun openActive(): SlimeWorld? {
        val tier = activeTier()
        if (tier <= 0) return null
        return SlimeWorld.openFile(packFile(tier))
    }

    @Volatile var lastError: String = ""

    /**
     * 构建/修补指定档位（后台线程）：
     *  - 内置 pack 档位：复制 → CRC 校验 → 原子替换；
     *  - 未内置档位：native 逐瓦片生成 → 写 pack → CRC 校验 → 原子替换。
     * 同一时间只保留一个档位缓存。成功返回打开的 world。
     */
    fun build(radius: Int, onProgress: (Int) -> Unit): SlimeWorld? {
        lastError = ""
        val t = tiers().firstOrNull { it.radius == radius }
        if (t == null) {
            lastError = "未知缓存档位"
            return null
        }
        if (!Native.available) {
            lastError = "native 核心不可用，无法构建缓存"
            return null
        }
        if (!canBuild(radius)) {
            lastError = "存储空间不足（约需 ${t.estimatedBytes / 1048576} MB）"
            return null
        }
        val tmp = File(cacheDir, "build_${radius}.tmp")
        try {
            if (t.hasAsset) {
                copyAsset(t, tmp, onProgress)
            } else {
                generate(t, tmp, onProgress)
            }
            onProgress(94)
            if (!verify(tmp) { p -> onProgress(94 + p * 4 / 100) }) {
                lastError = "缓存校验失败（文件不完整），请重试"
                tmp.delete()
                return null
            }
            // 同一时间只保留一个档位缓存
            cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("slimecache_")) f.delete()
            }
            val dest = packFile(radius)
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                lastError = "缓存写入失败（存储空间不足？）"
                tmp.delete()
                return null
            }
            setActiveTier(radius)
            onProgress(99)
            val world = SlimeWorld.openFile(dest)
            if (world == null) {
                lastError = "缓存打开失败"
                dest.delete()
                return null
            }
            onProgress(100)
            android.util.Log.i("SlimeFinder", "cache built: tier=$radius bytes=${dest.length()} generated=${!t.hasAsset}")
            return world
        } catch (t2: Throwable) {
            android.util.Log.e("SlimeFinder", "cache build failed", t2)
            lastError = t2.message ?: "缓存构建失败"
            tmp.delete()
            return null
        }
    }

    private fun copyAsset(t: Tier, tmp: File, onProgress: (Int) -> Unit) {
        val total = maxOf(1L, t.assetBytes)
        var copied = 0L
        context.assets.open(t.assetName).use { input ->
            FileOutputStream(tmp).use { output ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    copied += n
                    onProgress((copied * 92 / total).toInt().coerceIn(0, 92))
                }
                output.fd.sync()
            }
        }
    }

    /** 设备端生成 pack（格式与 tools/cachegen/pack_from_raw.py 完全一致）。 */
    private fun generate(t: Tier, tmp: File, onProgress: (Int) -> Unit) {
        val tiles = t.radius * 2 / TILE
        val count = tiles * tiles
        val index = ByteArray(count * 16)
        val ib = ByteBuffer.wrap(index).order(ByteOrder.LITTLE_ENDIAN)
        val minCx = -t.radius
        val minCz = -t.radius
        val raw = ByteArray(TILE_RAW)
        val deflater = Deflater(9)
        val defBuf = ByteArray(64 * 1024)
        var offset = 36L + count.toLong() * 16L

        FileOutputStream(tmp).use { out ->
            // 头部（36B）
            val header = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN)
            header.put("SLMF".toByteArray(Charsets.US_ASCII))
            header.putInt(1)
            header.putInt(TILE)
            header.putInt(minCx)
            header.putInt(minCz)
            header.putInt(tiles)
            header.putInt(tiles)
            header.putInt(TILE_RAW)
            header.putInt(0)
            out.write(header.array())
            // 索引占位，最后回填
            out.write(ByteArray(count * 16))

            var tileIndex = 0
            for (tz in 0 until tiles) {
                for (tx in 0 until tiles) {
                    val cx = minCx + tx * TILE
                    val cz = minCz + tz * TILE
                    if (!Native.generateSlimeTile(cx, cz, TILE, raw)) {
                        throw IllegalStateException("生成缓存瓦片失败 ($tx,$tz)")
                    }
                    val crc = CRC32().apply { update(raw) }.value
                    deflater.reset()
                    deflater.setInput(raw)
                    deflater.finish()
                    var compLen = 0
                    while (!deflater.finished()) {
                        val n = deflater.deflate(defBuf)
                        if (n <= 0) break
                        out.write(defBuf, 0, n)
                        compLen += n
                    }
                    ib.putLong(offset)
                    ib.putInt(compLen)
                    ib.putInt(crc.toInt())
                    offset += compLen
                    tileIndex++
                    onProgress((tileIndex * 92 / count).coerceIn(0, 92))
                }
            }
            out.fd.sync()
            deflater.end()
        }
        // 回填索引
        RandomAccessFile(tmp, "rw").use { raf ->
            raf.seek(36)
            raf.write(index)
        }
        onProgress(93)
    }

    fun clearBuilt() {
        cacheDir.listFiles()?.forEach { it.delete() }
        setActiveTier(0)
    }
}
