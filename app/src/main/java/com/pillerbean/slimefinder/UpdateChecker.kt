package com.pillerbean.slimefinder

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 版本检查/更新（只使用 GitHub Releases 作为来源）。
 * 检查：GET /repos/PillerBean/SlimeFinder-Android/releases → 取版本号最大的非 draft Release；
 * 下载：对应的 .apk + SHA256SUMS（若存在则校验）；安装时覆盖当前版本。
 */
object UpdateChecker {

    private const val API = "https://api.github.com/repos/PillerBean/SlimeFinder-Android/releases?per_page=20"
    private const val USER_AGENT = "SlimeFinder-Android-UpdateChecker"

    data class Release(
        val tag: String,
        val version: String,
        val pageUrl: String,
        val apkName: String,
        val apkUrl: String,
        val apkSize: Long,
        val sha256: String?
    )

    data class CheckResult(val ok: Boolean, val release: Release?, val error: String = "")

    fun currentVersion(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
        } catch (t: Throwable) {
            "0"
        }
    }

    /** 只从 GitHub Releases 检查（不访问任何第三方源）。 */
    fun check(): CheckResult {
        return try {
            val json = httpText(API)
            val arr = org.json.JSONArray(json)
            var best: Release? = null
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optBoolean("draft", false)) continue
                val tag = o.optString("tag_name", "")
                val version = versionOf(tag)
                if (version.isEmpty()) continue
                val assets = o.optJSONArray("assets") ?: continue
                var apkName = ""
                var apkUrl = ""
                var apkSize = 0L
                var sumsUrl = ""
                for (j in 0 until assets.length()) {
                    val a = assets.getJSONObject(j)
                    val name = a.optString("name", "")
                    val url = a.optString("browser_download_url", "")
                    if (name.endsWith(".apk", true) && name.startsWith("SlimeFinder-Android-", true)) {
                        apkName = name
                        apkUrl = url
                        apkSize = a.optLong("size", 0)
                    } else if (name.startsWith("SHA256SUMS", true)) {
                        sumsUrl = url
                    }
                }
                if (apkUrl.isEmpty()) continue
                var sha: String? = null
                if (sumsUrl.isNotEmpty()) {
                    try {
                        val sums = httpText(sumsUrl)
                        for (line in sums.lineSequence()) {
                            val parts = line.trim().split(Regex("\\s+"))
                            if (parts.size >= 2 && parts[1] == apkName) {
                                sha = parts[0].lowercase()
                                break
                            }
                        }
                    } catch (ignore: Throwable) {
                    }
                }
                val rel = Release(
                    tag = tag,
                    version = version,
                    pageUrl = o.optString("html_url", "https://github.com/PillerBean/SlimeFinder-Android/releases"),
                    apkName = apkName,
                    apkUrl = apkUrl,
                    apkSize = apkSize,
                    sha256 = sha
                )
                if (best == null || compareVersions(rel.version, best!!.version) > 0) best = rel
            }
            if (best == null) CheckResult(false, null, "GitHub 上没有找到可用 Release")
            else CheckResult(true, best)
        } catch (t: Throwable) {
            CheckResult(false, null, t.message ?: "无法连接 GitHub")
        }
    }

    /** 下载 APK；若 Release 带 SHA256SUMS 则校验（不匹配会删除文件并返回 false）。 */
    fun download(context: Context, release: Release, onProgress: (Int) -> Unit): Result<File> {
        return try {
            val dest = File(context.filesDir, "update.apk")
            val tmp = File(context.filesDir, "update.apk.part")
            tmp.delete()
            val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/octet-stream")
            }
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("GitHub 下载失败：HTTP $code")
            val total = if (release.apkSize > 0) release.apkSize else conn.contentLength.toLong()
            tmp.outputStream().use { out ->
                conn.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done * 100 / total).toInt().coerceIn(0, 99))
                    }
                    out.fd.sync()
                }
            }
            conn.disconnect()
            if (release.sha256 != null) {
                val actual = sha256(tmp)
                if (!actual.equals(release.sha256, ignoreCase = true)) {
                    tmp.delete()
                    return Result.failure(IllegalStateException("SHA256 校验失败，已取消安装"))
                }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.delete()
                return Result.failure(IllegalStateException("写入更新文件失败"))
            }
            onProgress(100)
            Result.success(dest)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /** 使用系统安装器覆盖安装（需要同一签名；会保留应用数据）。 */
    fun install(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 26 &&
            !context.packageManager.canRequestPackageInstalls()) {
            try {
                val i = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.packageName))
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i)
            } catch (ignore: Throwable) {
            }
            return false
        }
        return try {
            val uri = Uri.parse("content://" + context.packageName + ".updates/update.apk")
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }

    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    private fun versionOf(tag: String): String {
        val m = Regex("(\\d+)\\.(\\d+)\\.(\\d+)").find(tag) ?: return ""
        return m.value
    }

    private fun httpText(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("GitHub API HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
