package de.easybolus.data.update

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object AppUpdateChecker {

    const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/EnnoGrensemann/easyBolus-Android/releases/latest"
    private const val UPDATES_SUBDIR = "updates"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 60_000

    fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        return trimmed.substringBefore('-').substringBefore('+').trim()
    }

    fun parseSemVer(raw: String): Triple<Int, Int, Int>? {
        val normalized = normalizeVersion(raw)
        if (normalized.isEmpty()) return null
        val parts = normalized.split('.')
        if (parts.isEmpty() || parts.size > 3) return null
        val major = parts[0].toIntOrNull() ?: return null
        val minor = if (parts.size >= 2) parts[1].toIntOrNull() ?: return null else 0
        val patch = if (parts.size >= 3) parts[2].toIntOrNull() ?: return null else 0
        if (major < 0 || minor < 0 || patch < 0) return null
        return Triple(major, minor, patch)
    }

    fun compareVersions(first: String, second: String): Int? {
        val a = parseSemVer(first) ?: return null
        val b = parseSemVer(second) ?: return null
        if (a.first != b.first) return a.first.compareTo(b.first)
        if (a.second != b.second) return a.second.compareTo(b.second)
        return a.third.compareTo(b.third)
    }

    fun isRemoteNewer(currentVersion: String, remoteVersion: String): Boolean {
        val cmp = compareVersions(remoteVersion, currentVersion) ?: return false
        return cmp > 0
    }

    fun getCurrentVersionName(context: Context): String {
        return runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: "0.0.0"
        }.getOrDefault("0.0.0")
    }

    fun parseLatestReleaseJson(jsonText: String): AppUpdateRelease? {
        val obj = JSONObject(jsonText)
        if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) {
            return null
        }
        val tagName = obj.optString("tag_name", "").trim()
        val versionName = normalizeVersion(tagName)
        if (versionName.isBlank()) return null

        val assets = obj.optJSONArray("assets") ?: return null
        var bestApkUrl: String? = null
        var bestApkSize = 0L
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val url = asset.optString("browser_download_url", "")
            if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                bestApkUrl = url
                bestApkSize = asset.optLong("size", 0L)
                if (name.contains("release", ignoreCase = true) ||
                    name.contains("easyBOLUS", ignoreCase = true)
                ) {
                    break
                }
            }
        }
        val apkUrl = bestApkUrl ?: return null
        val releaseNotes = if (obj.isNull("body")) "" else obj.optString("body", "").trim()
        val publishedAt = if (obj.isNull("published_at")) "" else obj.optString("published_at", "").trim()
        return AppUpdateRelease(
            versionName = versionName,
            tagName = tagName,
            apkUrl = apkUrl,
            apkSizeBytes = bestApkSize,
            releaseNotes = releaseNotes,
            publishedAt = publishedAt
        )
    }

    fun checkLatestRelease(currentVersionName: String): UpdateCheckResult {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(LATEST_RELEASE_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "easyBOLUS-Android/$currentVersionName")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return UpdateCheckResult.Error("HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val release = parseLatestReleaseJson(body)
                ?: return UpdateCheckResult.Error("Kein APK-Release gefunden")
            if (isRemoteNewer(currentVersionName, release.versionName)) {
                UpdateCheckResult.UpdateAvailable(release)
            } else {
                UpdateCheckResult.UpToDate
            }
        } catch (t: Throwable) {
            UpdateCheckResult.Error(t.localizedMessage ?: "Netzwerkfehler")
        } finally {
            conn?.disconnect()
        }
    }

    fun getDownloadedApkFile(context: Context, release: AppUpdateRelease): File {
        val dir = File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        val safeVersion = release.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(dir, "easyBOLUS-$safeVersion.apk")
    }

    fun isApkAlreadyDownloaded(context: Context, release: AppUpdateRelease): Boolean {
        val file = getDownloadedApkFile(context, release)
        if (!file.exists() || file.length() <= 0L) return false
        return release.apkSizeBytes <= 0L || file.length() == release.apkSizeBytes
    }

    fun downloadApk(
        context: Context,
        release: AppUpdateRelease,
        onProgress: (Float?) -> Unit
    ): File {
        val dir = File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        val targetFile = getDownloadedApkFile(context, release)
        dir.listFiles()?.forEach { existing ->
            if (existing.name != targetFile.name) {
                existing.delete()
            }
        }
        val tempFile = File(dir, "${targetFile.name}.part")
        if (tempFile.exists()) tempFile.delete()

        var conn: HttpURLConnection? = null
        try {
            val url = URL(release.apkUrl)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "easyBOLUS-Android")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                error("Download fehlgeschlagen (HTTP $code)")
            }
            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        } else {
                            onProgress(null)
                        }
                    }
                    output.flush()
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            return targetFile
        } finally {
            conn?.disconnect()
        }
    }
}
