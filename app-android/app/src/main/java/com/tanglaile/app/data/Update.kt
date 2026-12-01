package com.tanglaile.app.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// 更新检查：向 GitHub 公开仓库的 Releases 读版本号，只发 GET，不带任何本机数据。
// 检查失败（断网、被墙）一律静默返回 null，不影响打卡。
object Update {
    private const val REPO = "yunfeihub/tanglaile"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    private const val PREFS = "update"
    private const val KEY_CHECKED_AT = "checked_at"
    private const val KEY_DISMISSED = "dismissed_version"
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

    data class Info(val version: String, val notes: String, val apkUrl: String, val size: Long)

    // 同一版本 6 小时内不重复查，避免每次冷启动都联网
    fun due(context: Context): Boolean {
        val last = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_CHECKED_AT, 0L)
        return System.currentTimeMillis() - last >= CHECK_INTERVAL_MS
    }

    fun markChecked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_CHECKED_AT, System.currentTimeMillis()).apply()
    }

    fun dismissedVersion(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DISMISSED, null)

    fun dismiss(context: Context, version: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_DISMISSED, version).apply()
    }

    suspend fun fetchLatest(): Info? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "tanglaile")
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val tag = json.optString("tag_name").removePrefix("v")
                val assets = json.optJSONArray("assets")
                var url = ""
                var size = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                            url = a.optString("browser_download_url")
                            size = a.optLong("size")
                            break
                        }
                    }
                }
                if (tag.isBlank() || url.isBlank()) null
                else Info(tag, json.optString("body"), url, size)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    // 语义化版本比较：只比数字段，v 前缀和 -demo 之类的后缀不参与
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    // 下载到 cache/update；失败删掉半截文件返回 null
    suspend fun download(
        context: Context,
        url: String,
        onProgress: (done: Long, total: Long) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val out = File(dir, "tanglaile-update.apk")
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                setRequestProperty("User-Agent", "tanglaile")
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            onProgress(done, total)
                        }
                    }
                }
                out
            } finally {
                conn.disconnect()
            }
        }.getOrNull()?.takeIf { it.length() > 0 }
    }

    // 交给系统安装器；用户需在弹窗里确认，这是 Android 的硬规则
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }
}
