package io.github.xhr666.openclashlink.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * GitHub Releases updater for OpenClash Link.
 * Parsing and semver comparison are pure JVM so unit tests verify pre-release/stable rules directly.
 */
object AppUpdater {
    const val REPO_SLUG = "XHR666/openclash-link-android"
    const val DEFAULT_BRANCH = "master"
    const val REPO_URL = "https://github.com/$REPO_SLUG/blob/$DEFAULT_BRANCH/README.md"
    const val RELEASES_API = "https://api.github.com/repos/$REPO_SLUG/releases?per_page=40"
    const val DEPLOY_DOC_URL = "https://github.com/$REPO_SLUG/blob/$DEFAULT_BRANCH/docs/ROUTER-DEPLOY.md"
    const val CONTROL_API_URL = "https://github.com/$REPO_SLUG/blob/$DEFAULT_BRANCH/docs/CONTROL-API.md"
    const val CHANGELOG_URL = "https://github.com/$REPO_SLUG/blob/$DEFAULT_BRANCH/CHANGELOG.md"
    const val LICENSE_URL = "https://github.com/$REPO_SLUG/blob/$DEFAULT_BRANCH/LICENSE"
    const val ROUTER_INSTALL_CMD =
        "rm -rf /tmp/oclink && mkdir -p /tmp/oclink && wget -qO- https://codeload.github.com/$REPO_SLUG/tar.gz/refs/heads/$DEFAULT_BRANCH | tar -xz -C /tmp/oclink && sh /tmp/oclink/*/router/install.sh"
    const val LATEST_COMPANION_MIN = "3.1.0"

    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                val url = chain.request().url()
                if (!isAllowedHttpsUrl(url.toString())) {
                    throw java.io.IOException("拒绝跳转到非官方域名：${url.host()}")
                }
                chain.proceed(chain.request())
            }
            .build()
    }

    data class ParsedVersion(
        val core: List<Int>,
        val preRelease: List<String>
    ) : Comparable<ParsedVersion> {
        override fun compareTo(other: ParsedVersion): Int {
            val maxCore = maxOf(core.size, other.core.size)
            for (i in 0 until maxCore) {
                val a = core.getOrElse(i) { 0 }
                val b = other.core.getOrElse(i) { 0 }
                if (a != b) return a.compareTo(b)
            }
            if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
            if (preRelease.isEmpty()) return 1
            if (other.preRelease.isEmpty()) return -1

            val maxPre = maxOf(preRelease.size, other.preRelease.size)
            for (i in 0 until maxPre) {
                val a = preRelease.getOrNull(i) ?: return -1
                val b = other.preRelease.getOrNull(i) ?: return 1
                val aParts = splitAlphaNum(a)
                val bParts = splitAlphaNum(b)
                val n = maxOf(aParts.size, bParts.size)
                for (j in 0 until n) {
                    val pa = aParts.getOrNull(j) ?: return -1
                    val pb = bParts.getOrNull(j) ?: return 1
                    val na = pa.toIntOrNull()
                    val nb = pb.toIntOrNull()
                    val cmp = when {
                        na != null && nb != null -> na.compareTo(nb)
                        na != null -> -1
                        nb != null -> 1
                        else -> pa.lowercase(Locale.ROOT).compareTo(pb.lowercase(Locale.ROOT))
                    }
                    if (cmp != 0) return cmp
                }
            }
            return 0
        }

        private fun splitAlphaNum(s: String): List<String> {
            val out = mutableListOf<String>()
            val regex = Regex("[0-9]+|[^0-9]+")
            regex.findAll(s).forEach { out.add(it.value) }
            return out
        }
    }

    fun parseVersion(raw: String): ParsedVersion {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val corePart = cleaned.substringBefore('-')
        val prePart = if (cleaned.contains('-')) cleaned.substringAfter('-') else ""
        val core = corePart.split('.').map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pre = if (prePart.isBlank()) emptyList() else prePart.split('.').filter { it.isNotBlank() }
        return ParsedVersion(core, pre)
    }

    fun compareVersions(a: String, b: String): Int = parseVersion(a).compareTo(parseVersion(b))

    fun isNewer(candidateTag: String, currentVersion: String): Boolean =
        compareVersions(candidateTag, currentVersion) > 0

    fun selectLatestRelease(jsonBody: String, channel: UpdateChannel): AppReleaseInfo? {
        val arr = JSONArray(jsonBody)
        val candidates = mutableListOf<AppReleaseInfo>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            val isPre = obj.optBoolean("prerelease", false)
            if (channel == UpdateChannel.STABLE && isPre) continue

            val assets = obj.optJSONArray("assets") ?: JSONArray()
            var apkName = ""
            var apkUrl = ""
            var apkSize = 0L
            var shaUrl = ""
            for (j in 0 until assets.length()) {
                val a = assets.optJSONObject(j) ?: continue
                val n = a.optString("name", "")
                val u = a.optString("browser_download_url", "")
                val sz = a.optLong("size", 0L)
                when {
                    n.endsWith(".apk", ignoreCase = true) -> {
                        if (apkUrl.isBlank() || n.contains("release", ignoreCase = true)) {
                            apkName = n
                            apkUrl = u
                            apkSize = sz
                        }
                    }
                    n.contains("sha256", ignoreCase = true) && u.startsWith("https://") -> {
                        shaUrl = u
                    }
                }
            }
            if (apkUrl.isBlank()) continue
            val tag = obj.optString("tag_name", "").trim()
            if (tag.isBlank()) continue
            candidates.add(
                AppReleaseInfo(
                    tagName = tag,
                    name = obj.optString("name", tag).ifBlank { tag },
                    body = obj.optString("body", "").trim(),
                    preRelease = isPre,
                    publishedAt = obj.optString("published_at", "").take(10),
                    htmlUrl = obj.optString("html_url", REPO_URL),
                    apkName = apkName,
                    apkUrl = apkUrl,
                    apkSize = apkSize,
                    sha256Url = shaUrl
                )
            )
        }
        return candidates.maxWithOrNull { x, y -> compareVersions(x.tagName, y.tagName) }
    }

    fun isAllowedHttpsUrl(url: String): Boolean {
        return runCatching {
            val uri = java.net.URI(url)
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.userInfo == null &&
                (uri.host?.lowercase(Locale.ROOT) in ALLOWED_HOSTS)
        }.getOrDefault(false)
    }

    fun parseExpectedSha256(content: String, targetFileName: String): String {
        val hexRe = Regex("^[0-9a-fA-F]{64}$")
        val target = targetFileName.trim()
        if (target.isEmpty()) return ""
        val nonEmptyLines = content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (nonEmptyLines.size == 1 && hexRe.matches(nonEmptyLines[0])) {
            return nonEmptyLines[0].lowercase(Locale.ROOT)
        }
        for (line in nonEmptyLines) {
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size == 2 && hexRe.matches(parts[0])) {
                val fname = parts[1].trim().removePrefix("*").substringAfterLast('/')
                if (fname.equals(target, ignoreCase = true)) {
                    return parts[0].lowercase(Locale.ROOT)
                }
            }
        }
        return ""
    }

    fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun checkLatest(channel: UpdateChannel): AppReleaseInfo? {
        val req = Request.Builder()
            .url(RELEASES_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "OpenClashLink-Android")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw ApiError("GitHub 接口返回 HTTP ${resp.code()}", code = "GITHUB_${resp.code()}")
            }
            val body = resp.body()?.string().orEmpty()
            return selectLatestRelease(body, channel)
        }
    }

    data class DownloadResult(val file: File, val sha256Verified: Boolean?)

    fun downloadApk(ctx: Context, release: AppReleaseInfo, onProgress: (Int) -> Unit): DownloadResult {
        if (!isAllowedHttpsUrl(release.apkUrl)) {
            throw ApiError("拒绝从非官方 HTTPS 地址下载安装包", code = "INSECURE_URL")
        }
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        // Clean older cached APKs and partial downloads first
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".apk") || f.name.endsWith(".part")) f.delete()
        }
        val safeName = release.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "update.apk" }
        val finalName = if (safeName.endsWith(".apk", ignoreCase = true)) safeName else "$safeName.apk"
        val dest = File(dir, finalName)
        val tmp = File(dir, "$finalName.part")

        val req = Request.Builder()
            .url(release.apkUrl)
            .header("User-Agent", "OpenClashLink-Android")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw ApiError("下载安装包失败：HTTP ${resp.code()}", code = "DL_${resp.code()}")
            val body = resp.body() ?: throw ApiError("下载响应体为空", code = "DL_EMPTY")
            val total = body.contentLength().takeIf { it > 0 } ?: release.apkSize
            var downloaded = 0L
            var lastPct = -1
            body.byteStream().use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        if (total > 0) {
                            val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
        }
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }

        var verified: Boolean? = null
        if (release.sha256Url.isNotBlank()) {
            if (!isAllowedHttpsUrl(release.sha256Url)) {
                dest.delete()
                throw ApiError("校验文件地址不受信任，已取消安装", code = "SHA_UNTRUSTED")
            }
            val sReq = Request.Builder().url(release.sha256Url).header("User-Agent", "OpenClashLink-Android").build()
            val expected = try {
                http.newCall(sReq).execute().use { r ->
                    if (!r.isSuccessful) throw ApiError("获取 SHA-256 校验文件失败：HTTP ${r.code()}", code = "SHA_HTTP")
                    parseExpectedSha256(r.body()?.string().orEmpty(), release.apkName)
                }
            } catch (e: ApiError) {
                dest.delete()
                throw e
            } catch (e: Exception) {
                dest.delete()
                throw ApiError("获取 SHA-256 校验文件失败，已取消安装", code = "SHA_FETCH")
            }
            if (expected.length != 64) {
                dest.delete()
                throw ApiError("校验文件中未找到匹配 ${release.apkName} 的 SHA-256，已取消安装", code = "SHA_MISSING_ENTRY")
            }
            val actual = sha256File(dest)
            if (!actual.equals(expected, ignoreCase = true)) {
                dest.delete()
                throw ApiError("安装包 SHA-256 校验失败，已自动删除", code = "SHA_MISMATCH")
            }
            verified = true
        }
        val pkgInfo = ctx.packageManager.getPackageArchiveInfo(dest.absolutePath, 0)
        if (pkgInfo == null || pkgInfo.packageName != ctx.packageName) {
            dest.delete()
            throw ApiError("安装包校验失败：包名不匹配或文件损坏", code = "BAD_PACKAGE")
        }
        onProgress(100)
        return DownloadResult(dest, verified)
    }

    fun canInstallPackages(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        }
    }

    fun launchInstaller(ctx: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(i)
    }

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "—"
        bytes >= 1024L * 1024L -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
