package com.pillerbean.slimefinder

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * 缓存档位管理：内置各档位 pack 作为“构建源”，玩家首次使用/修复时选择档位构建到内部存储；
 * 同一时间只保留一个档位缓存文件（节省存储），启动必须校验通过后才能进入应用。
 */
class CacheManager(private val context: Context) {

    data class Tier(val radius: Int, val assetName: String, val bytes: Long, val available: Boolean) {
        val label: String get() = "±$radius 区块"
        val sizeText: String
            get() = if (bytes <= 0) "未内置" else
                if (bytes >= 1024L * 1024L) String.format("%.1f MB", bytes / 1048576.0)
                else String.format("%.0f KB", bytes / 1024.0)
    }

    companion object {
        const val TIER_1024 = 1024
        const val TIER_4096 = 4096
        const val TIER_16384 = 16384
        const val TIER_65536 = 65536
        val RADII = intArrayOf(TIER_1024, TIER_4096, TIER_16384, TIER_65536)
        fun assetName(radius: Int): String = when (radius) {
            TIER_1024 -> "slimecache.pack"
            else -> "slimecache_$radius.pack"
        }
        const val MAX_RADIUS = TIER_65536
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
        Tier(r, asset, bytes, bytes > 0)
    }

    fun tier(radius: Int): Tier = tiers().first { it.radius == radius }

    fun maxAvailableRadius(): Int = tiers().filter { it.available }.maxOfOrNull { it.radius } ?: 0

    private fun assetBytes(asset: String): Long {
        return try {
            context.assets.openFd(asset).use { it.length }
        } catch (t: Throwable) {
            0L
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

    /**
     * 构建/修补指定档位：从 APK 内置 pack 复制到内部存储 → 全量 CRC 校验 → 原子替换 → 记录为当前档位。
     * 必须在后台线程调用。成功返回打开的 world（失败返回 null，错误通过 lastError 读取）。
     */
    @Volatile var lastError: String = ""

    fun build(radius: Int, onProgress: (Int) -> Unit): SlimeWorld? {
        lastError = ""
        val t = tiers().firstOrNull { it.radius == radius }
        if (t == null || !t.available) {
            lastError = "当前版本未内置 ±$radius 缓存包"
            return null
        }
        val tmp = File(cacheDir, "build_${radius}.tmp")
        try {
            val total = maxOf(1L, t.bytes)
            var copied = 0L
            context.assets.open(t.assetName).use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        copied += n
                        onProgress((copied * 70 / total).toInt().coerceIn(0, 70))
                    }
                    output.fd.sync()
                }
            }
            onProgress(72)
            if (!verify(tmp) { p -> onProgress(72 + p * 24 / 100) }) {
                lastError = "缓存校验失败（文件不完整），请重试"
                tmp.delete()
                return null
            }
            // 同一时间只保留一个档位缓存
            cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("slimecache_") && f.absolutePath != tmp.absolutePath) {
                    f.delete()
                }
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
            android.util.Log.i("SlimeFinder", "cache built: tier=$radius bytes=${dest.length()}")
            return world
        } catch (t2: Throwable) {
            android.util.Log.e("SlimeFinder", "cache build failed", t2)
            lastError = t2.message ?: "缓存构建失败"
            tmp.delete()
            return null
        }
    }

    fun clearBuilt() {
        cacheDir.listFiles()?.forEach { it.delete() }
        setActiveTier(0)
    }
}
