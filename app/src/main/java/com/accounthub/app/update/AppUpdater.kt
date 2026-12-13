package com.accounthub.app.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.accounthub.app.BuildConfig
import com.accounthub.app.util.awaitResponse
import com.accounthub.app.util.isValidHeaderSecret
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

const val GITHUB_RELEASES_API_URL =
    "https://api.github.com/repos/xialia-cheng/account-hub-android/releases/latest"
const val GITHUB_RELEASES_WEB_URL =
    "https://github.com/xialia-cheng/account-hub-android/releases"

enum class UpdateDownloadSource {
    DIRECT,
    CN_PROXY,
    CUSTOM,
}

val DEFAULT_CN_UPDATE_MIRRORS: List<String> = listOf(
    "https://gh-proxy.com/",
    "https://mirror.ghproxy.com/",
    "https://ghproxy.net/",
)

private val VERSION_TAG_REGEX = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)$")

@Immutable
data class UpdateReleaseInfo(
    val tagName: String,
    val versionCode: Int,
    val title: String,
    val notes: String,
    val apkName: String,
    val downloadUrl: String,
    val assetApiUrl: String = "",
    val apkSizeBytes: Long,
    val htmlUrl: String,
    val sha256: String? = null,
)

@Immutable
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAtMs: Long) : UpdateState
    data class Available(val release: UpdateReleaseInfo) : UpdateState
    data class Downloading(
        val release: UpdateReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateState {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }
    data class ReadyToInstall(val release: UpdateReleaseInfo, val apkPath: String) : UpdateState
    data class Error(val message: String, val release: UpdateReleaseInfo? = null) : UpdateState
}

internal fun parseSemverTriple(tagName: String): Triple<Int, Int, Int>? {
    val match = VERSION_TAG_REGEX.matchEntire(tagName.trim()) ?: return null
    val major = match.groupValues[1].toIntOrNull() ?: return null
    val minor = match.groupValues[2].toIntOrNull() ?: return null
    val patch = match.groupValues[3].toIntOrNull() ?: return null
    return Triple(major, minor, patch)
}

internal fun parseReleaseVersionCode(tagName: String): Int? {
    val (major, minor, patch) = parseSemverTriple(tagName) ?: return null
    val code = major.toLong() * 100L + minor.toLong() * 10L + patch.toLong()
    return code.takeIf { it in 0L..Int.MAX_VALUE }?.toInt()
}

internal fun isNewerRelease(
    remoteTag: String,
    currentVersionCode: Int,
    currentVersionName: String,
): Boolean {
    val remoteTriple = parseSemverTriple(remoteTag) ?: return false
    val localTriple = parseSemverTriple(currentVersionName)
    if (localTriple != null) {
        val cmp = compareValuesBy(remoteTriple, localTriple, { it.first }, { it.second }, { it.third })
        if (cmp != 0) return cmp > 0
        val localDerived = parseReleaseVersionCode(currentVersionName)
        val remoteCode = parseReleaseVersionCode(remoteTag) ?: return false
        return localDerived != null && currentVersionCode > localDerived && remoteCode > currentVersionCode
    }
    val remoteCode = parseReleaseVersionCode(remoteTag) ?: return false
    return remoteCode > currentVersionCode
}

internal fun parseLatestReleaseJson(rawJson: String): UpdateReleaseInfo? {
    val root = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return null
    val tagName = (root["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val versionCode = parseReleaseVersionCode(tagName) ?: return null
    val title = (root["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().ifBlank { tagName }
    val notes = (root["body"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val rawHtmlUrl = (root["html_url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val htmlUrl = rawHtmlUrl.takeIf { it.startsWith("https://") } ?: GITHUB_RELEASES_WEB_URL
    val assets = root["assets"] as? JsonArray ?: return null
    val apkAsset = assets.asSequence()
        .mapNotNull { it as? JsonObject }
        .firstOrNull { asset ->
            val name = (asset["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val url = (asset["browser_download_url"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")
        } ?: return null

    val apkName = (apkAsset["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val downloadUrl = (apkAsset["browser_download_url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val assetApiUrl = (apkAsset["url"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val apkSize = (apkAsset["size"] as? JsonPrimitive)?.longOrNull ?: 0L
    if (apkName.isBlank() || downloadUrl.isBlank()) return null

    val digest = (apkAsset["digest"] as? JsonPrimitive)?.contentOrNull
    if (digest != null && !Regex("sha256:[0-9a-fA-F]{64}").matches(digest)) return null
    return UpdateReleaseInfo(
        sha256 = digest?.substringAfter(':'),
        tagName = tagName,
        versionCode = versionCode,
        title = title,
        notes = notes,
        apkName = apkName,
        downloadUrl = downloadUrl,
        assetApiUrl = assetApiUrl,
        apkSizeBytes = apkSize,
        htmlUrl = htmlUrl,
    )
}

object AppUpdater {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noRedirectClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun fetchLatestRelease(
        apiUrl: String = GITHUB_RELEASES_API_URL,
        githubToken: String? = null,
    ): UpdateReleaseInfo = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AccountHub-Android/${BuildConfig.VERSION_NAME}")
        val token = githubToken?.trim().orEmpty()
        if (token.isNotEmpty()) {
            require(isValidHeaderSecret(token)) { "GitHub Token 包含非法字符或换行，请重新粘贴" }
            builder.header("Authorization", "Bearer $token")
        }
        httpClient.newCall(builder.build()).awaitResponse().use { response ->
            if (!response.isSuccessful) {
                val hint = when {
                    response.code == 404 && token.isEmpty() ->
                        "当前仓库为私有仓库（HTTP 404），请在下方填入只读 GitHub Token，或在 GitHub 将仓库设为公开"
                    response.code == 401 ->
                        "GitHub Token 无效或已过期（HTTP 401），请重新填入"
                    response.code == 403 ->
                        "GitHub API 访问受限（HTTP 403，可能触发匿名限流），建议填入只读 GitHub Token"
                    else -> "检查更新失败（HTTP ${response.code}）"
                }
                error(hint)
            }
            val body = response.body?.string().orEmpty()
            parseLatestReleaseJson(body) ?: error("未在最新 Release 中找到可安装的 APK")
        }
    }

    fun buildMirroredDownloadUrl(originalUrl: String, mirrorPrefix: String): String {
        val cleaned = mirrorPrefix.trim()
        val parsed = cleaned.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("镜像地址格式无效，请填写完整的 https:// 地址")
        require(parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty() && parsed.fragment == null) {
            "镜像地址必须使用安全的 https:// 协议且不能包含认证信息"
        }
        val normalizedPrefix = if (cleaned.endsWith("/")) cleaned else "$cleaned/"
        val trimmedOriginal = originalUrl.trim()
        return if (trimmedOriginal.startsWith("https://github.com/", ignoreCase = true)) {
            normalizedPrefix + trimmedOriginal
        } else {
            trimmedOriginal
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: UpdateReleaseInfo,
        githubToken: String? = null,
        downloadSource: UpdateDownloadSource = UpdateDownloadSource.DIRECT,
        customMirror: String = "",
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeName = release.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val targetFile = File(updatesDir, safeName)
        if (targetFile.isFile && release.apkSizeBytes > 0L && targetFile.length() == release.apkSizeBytes) {
            if (verifyApkPackage(context, targetFile, release)) {
                onProgress(release.apkSizeBytes, release.apkSizeBytes)
                return@withContext targetFile
            }
            targetFile.delete()
        }
        val staleThresholdMs = System.currentTimeMillis() - 24L * 3600_000L
        updatesDir.listFiles()?.forEach { existing ->
            val isStalePart = existing.name.endsWith(".part") && existing.lastModified() < staleThresholdMs
            if ((existing.name != safeName && !existing.name.endsWith(".part")) || isStalePart) {
                existing.delete()
            }
        }

        val partFile = File.createTempFile("$safeName.", ".part", updatesDir)
        val token = githubToken?.trim().orEmpty()
        if (token.isNotEmpty() && downloadSource == UpdateDownloadSource.DIRECT) {
            require(isValidHeaderSecret(token)) { "GitHub Token 包含非法字符或换行，请重新粘贴" }
        }

        try {
            when (downloadSource) {
                UpdateDownloadSource.DIRECT -> {
                    val apiHttpUrl = release.assetApiUrl.toHttpUrlOrNull()
                    val canUseAssetApi = token.isNotEmpty() &&
                        apiHttpUrl != null &&
                        apiHttpUrl.isHttps &&
                        apiHttpUrl.host.equals("api.github.com", ignoreCase = true)

                    if (canUseAssetApi) {
                        val authReq = Request.Builder()
                            .url(apiHttpUrl!!)
                            .header("Accept", "application/octet-stream")
                            .header("Authorization", "Bearer $token")
                            .header("User-Agent", "AccountHub-Android/${BuildConfig.VERSION_NAME}")
                            .build()
                        noRedirectClient.newCall(authReq).awaitResponse().use { resp ->
                            when {
                                resp.isRedirect -> {
                                    val location = resp.header("Location")?.takeIf { it.startsWith("https://") }
                                        ?: error("GitHub 未返回有效的签名下载地址")
                                    streamUrlToFile(location, release, partFile, onProgress)
                                }
                                resp.isSuccessful -> {
                                    streamResponseToFile(resp, release, partFile, onProgress)
                                }
                                else -> error("获取私有安装包下载地址失败（HTTP ${resp.code}）")
                            }
                        }
                    } else {
                        streamUrlToFile(release.downloadUrl, release, partFile, onProgress)
                    }
                }
                UpdateDownloadSource.CN_PROXY -> {
                    // 安全边界：绝不向任何第三方镜像转发 GitHub Token。
                    val candidates = DEFAULT_CN_UPDATE_MIRRORS.map { prefix ->
                        buildMirroredDownloadUrl(release.downloadUrl, prefix)
                    } + release.downloadUrl
                    var lastError: Exception? = null
                    var succeeded = false
                    for (candidateUrl in candidates) {
                        coroutineContext.ensureActive()
                        try {
                            partFile.outputStream().use { }
                            streamUrlToFile(candidateUrl, release, partFile, onProgress)
                            succeeded = true
                            break
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (err: Exception) {
                            lastError = err
                        }
                    }
                    if (!succeeded) {
                        throw lastError ?: IllegalStateException("所有国内加速节点均下载失败")
                    }
                }
                UpdateDownloadSource.CUSTOM -> {
                    // 安全边界：绝不向自定义镜像转发 GitHub Token。
                    val mirrorUrl = buildMirroredDownloadUrl(release.downloadUrl, customMirror)
                    streamUrlToFile(mirrorUrl, release, partFile, onProgress)
                }
            }

            if (release.apkSizeBytes > 0L && partFile.length() != release.apkSizeBytes) {
                error("下载的安装包不完整（${partFile.length()} / ${release.apkSizeBytes} 字节）")
            }
            check(partFile.length() > 0L) { "下载的安装包为空文件" }
            check(verifyApkPackage(context, partFile, release)) { "安装包校验失败（请检查版本、包名、签名及文件完整性）" }

            if (!partFile.renameTo(targetFile)) {
                try {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                } catch (copyErr: Exception) {
                    targetFile.delete()
                    throw copyErr
                }
            }
            targetFile
        } catch (cancelled: CancellationException) {
            partFile.delete()
            throw cancelled
        } catch (err: Exception) {
            partFile.delete()
            throw err
        }
    }

    private suspend fun streamUrlToFile(
        url: String,
        release: UpdateReleaseInfo,
        partFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "AccountHub-Android/${BuildConfig.VERSION_NAME}")
            .build()
        val call = httpClient.newCall(request)
        val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
            if (cause is CancellationException) call.cancel()
        }
        try {
            call.awaitResponse().use { response ->
                if (!response.isSuccessful) {
                    error("下载失败（HTTP ${response.code}）")
                }
                streamResponseToFile(response, release, partFile, onProgress)
            }
        } finally {
            cancelHandle.dispose()
        }
    }

    private suspend fun streamResponseToFile(
        response: Response,
        release: UpdateReleaseInfo,
        partFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ) {
        val body = response.body ?: error("安装包响应体为空")
        val contentLen = body.contentLength().takeIf { it > 0L }
        val totalBytes = contentLen ?: release.apkSizeBytes
        var downloaded = 0L
        var lastReportMs = 0L

        body.byteStream().use { input ->
            partFile.outputStream().use { output ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    if (now - lastReportMs >= 60L || (totalBytes > 0L && downloaded >= totalBytes)) {
                        lastReportMs = now
                        onProgress(downloaded, totalBytes)
                    }
                }
                output.flush()
            }
        }
        if (contentLen != null && downloaded != contentLen) {
            error("安装包下载不完整（$downloaded / $contentLen 字节）")
        }
        onProgress(downloaded, if (totalBytes > 0L) totalBytes else downloaded)
    }

    private fun verifyApkPackage(context: Context, apkFile: File, release: UpdateReleaseInfo): Boolean = runCatching {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        }
        if (archiveInfo?.packageName != context.packageName) return@runCatching false
        if (androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(archiveInfo) != release.versionCode.toLong()) return@runCatching false
        release.sha256?.let { expected ->
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            apkFile.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    digest.update(buffer, 0, size)
                }
            }
            if (!digest.digest().joinToString("") { "%02x".format(it) }.equals(expected, true)) return@runCatching false
        }

        val installedInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, flags)
        }
        val installedDigests = extractCertSha256(installedInfo)
        val archiveDigests = extractCertSha256(archiveInfo)
        if (installedDigests.isEmpty() || archiveDigests.isEmpty()) return@runCatching false
        installedDigests.any { it in archiveDigests }
    }.getOrDefault(false)

    private fun extractCertSha256(info: android.content.pm.PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { signing ->
                if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptySet()
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        return signatures.map { sig ->
            digest.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun buildInstallPermissionIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildInstallApkIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
