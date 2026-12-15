package com.xatune.app.data

import android.annotation.SuppressLint
import android.content.Context
import com.google.gson.JsonParser
import com.xatune.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

const val RELEASES_URL = "https://github.com/Kelejun/XATUHelper-Android/releases"
const val GITHUB_RELEASES_API_URL = "https://api.github.com/repos/Kelejun/XATUHelper-Android/releases/tags"
const val API_BASE_URL = "https://api.xatune.cn"
const val API_RELEASE_MANIFEST_URL = "$API_BASE_URL/download/release/release.update.json"
const val API_RELEASE_DOWNLOAD_BASE_URL = "$API_BASE_URL/download/release"
val pushChannel: String = BuildConfig.PUSH_CHANNEL

enum class UpdateChannel(val value: String, val label: String) {
    RELEASE("release", "稳定版"), PRERELEASE("prerelease", "开发版");
    companion object {
        fun fromPushChannel(value: String) = entries.firstOrNull { it.value == value } ?: RELEASE
    }
}
enum class UpdateServer { GITHUB, API, OTHER }
data class UpdateSettings(
    val channel: UpdateChannel = UpdateChannel.fromPushChannel(pushChannel),
    val server: UpdateServer = UpdateServer.GITHUB,
    val repositoryUrl: String = "",
    val automatic: Boolean = false
)
data class UpdateLog(val at: Long, val automatic: Boolean, val channel: UpdateChannel, val success: Boolean, val detail: String)
data class AppRelease(
    val version: String,
    val notes: String,
    val url: String,
    val versionCode: Int = 0,
    val server: UpdateServer = UpdateServer.GITHUB,
    val apiUrl: String? = null,
    val channel: UpdateChannel = UpdateChannel.RELEASE,
    val commit: String? = null
)
data class AppUpdateState(
    val settings: UpdateSettings = UpdateSettings(), val logs: List<UpdateLog> = emptyList(),
    val checking: Boolean = false, val message: String? = null, val offer: AppRelease? = null
)

private val RELEASE_VERSION_HEADER_REGEX = Regex(
    """^XATune\s+\d+\.\d+\.\d+（构建\s*\d+）(?:，基于提交\s*`?[0-9a-fA-F]+`?。?)?$"""
)
private val COMMIT_HASH_REGEX = Regex("^[0-9a-fA-F]{7,40}$")
private val ATTACHMENT_SECTION_REGEX = Regex("""(?m)^\s*(?:#{1,6}\s*)?附件[：:]?\s*$""")
private val MARKDOWN_HEADING_PREFIX_REGEX = Regex("""^#{1,6}\s+""")

internal fun normalizeCommitHash(commit: String?): String? {
    val trimmed = commit?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return if (COMMIT_HASH_REGEX.matches(trimmed)) trimmed.lowercase() else null
}

fun shortCommitHash(commit: String?): String? = normalizeCommitHash(commit)?.take(7)

internal fun commitsDiffer(left: String?, right: String?): Boolean {
    val a = normalizeCommitHash(left) ?: return false
    val b = normalizeCommitHash(right) ?: return false
    val sharedLength = minOf(a.length, b.length)
    return a.take(sharedLength) != b.take(sharedLength)
}

internal fun compareVersionNames(left: String, right: String): Int {
    val leftParts = parseVersionSegments(left) ?: return 0
    val rightParts = parseVersionSegments(right) ?: return 0
    val size = maxOf(leftParts.size, rightParts.size)
    for (index in 0 until size) {
        val a = leftParts.getOrElse(index) { 0 }
        val b = rightParts.getOrElse(index) { 0 }
        if (a != b) return a.compareTo(b)
    }
    return 0
}

private fun parseVersionSegments(version: String): List<Int>? {
    val core = version.trim()
        .removePrefix("v")
        .removePrefix("V")
        .substringBefore('-')
        .substringBefore('+')
        .trim()
    if (core.isEmpty()) return null
    val segments = core.split('.')
    if (segments.isEmpty()) return null
    return segments.map { it.toIntOrNull() ?: return null }
}

internal fun isReleaseNewer(
    candidate: AppRelease,
    currentVersionCode: Int,
    currentVersionName: String,
    currentChannel: UpdateChannel,
    currentCommit: String
): Boolean {
    if (candidate.versionCode < currentVersionCode) return false
    if (candidate.versionCode > currentVersionCode) return true
    val versionCmp = compareVersionNames(candidate.version, currentVersionName)
    if (versionCmp != 0) return versionCmp > 0
    return when (candidate.channel) {
        UpdateChannel.RELEASE -> currentChannel == UpdateChannel.PRERELEASE
        UpdateChannel.PRERELEASE -> commitsDiffer(currentCommit, candidate.commit)
    }
}

private data class DownloadedManifest(val body: String, val lastModifiedMillis: Long?)
private data class ParsedManifest(val release: AppRelease, val lastModifiedMillis: Long?)

private fun isStableAtLeastAsNewAsPrerelease(stable: ParsedManifest, prerelease: ParsedManifest): Boolean {
    if (stable.release.versionCode != prerelease.release.versionCode) {
        return stable.release.versionCode > prerelease.release.versionCode
    }
    val versionCmp = compareVersionNames(stable.release.version, prerelease.release.version)
    if (versionCmp != 0) return versionCmp > 0
    if (!commitsDiffer(stable.release.commit, prerelease.release.commit)) return true
    val stableModified = stable.lastModifiedMillis
    val prereleaseModified = prerelease.lastModifiedMillis
    if (stableModified != null && prereleaseModified != null) {
        return stableModified >= prereleaseModified
    }
    return false
}

private fun stripAttachmentSection(notes: String): String {
    val withoutInline = notes.substringBefore("附件：").substringBefore("附件:")
    val match = ATTACHMENT_SECTION_REGEX.find(withoutInline)
    return (if (match != null) withoutInline.substring(0, match.range.first) else withoutInline).trim()
}

private fun isReleaseBoilerplateLine(line: String): Boolean {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return false
    return trimmed.contains("国内服务器下载：") ||
        trimmed.contains("对于大多数用户，如果你不知道该下哪个") ||
        trimmed.contains("此处提供的是开发版的自动构建") ||
        trimmed.startsWith("Commit:", ignoreCase = true) ||
        RELEASE_VERSION_HEADER_REGEX.matches(trimmed)
}

private fun extractMeaningfulChangelog(notes: String): String {
    val base = stripAttachmentSection(notes)
    if (base.isEmpty()) return ""
    val kept = buildList {
        var lastBlank = true
        for (rawLine in base.lines()) {
            if (isReleaseBoilerplateLine(rawLine)) continue
            val normalized = rawLine.trimEnd().let { line ->
                val trimmedStart = line.trimStart()
                if (trimmedStart.startsWith("#")) MARKDOWN_HEADING_PREFIX_REGEX.replace(trimmedStart, "") else line
            }
            if (normalized.isBlank()) {
                if (!lastBlank) {
                    add("")
                    lastBlank = true
                }
            } else {
                add(normalized)
                lastBlank = false
            }
        }
    }
    return kept.joinToString("\n").trim()
}

fun hasDetailedUpdateNotes(notes: String): Boolean = extractMeaningfulChangelog(notes).isNotBlank()

fun updateNotesForDisplay(notes: String): String {
    val cleaned = extractMeaningfulChangelog(notes)
    return if (cleaned.isNotBlank()) cleaned else stripAttachmentSection(notes)
}

fun githubReleaseApiUrl(channel: UpdateChannel, version: String): String {
    val tag = if (channel == UpdateChannel.PRERELEASE) "Prerelease" else "v$version"
    return "$GITHUB_RELEASES_API_URL/$tag"
}
fun updateManifestUrl(channel: UpdateChannel): String = when (channel) {
    UpdateChannel.RELEASE -> "$RELEASES_URL/latest/download/release.update.json"
    UpdateChannel.PRERELEASE -> "$RELEASES_URL/download/Prerelease/prerelease.update.json"
}
fun updateManifestUrl(channel: UpdateChannel, server: UpdateServer): String = when (server) {
    UpdateServer.GITHUB -> updateManifestUrl(channel)
    UpdateServer.API -> when (channel) {
        UpdateChannel.RELEASE -> API_RELEASE_MANIFEST_URL
        UpdateChannel.PRERELEASE -> throw IOException("国内服务器仅支持稳定版更新，请切换至稳定版或选择 GitHub")
    }
    UpdateServer.OTHER -> throw IOException("其他服务器暂未接入，请选择 GitHub 或国内服务器")
}
fun apiReleaseArch(supportedAbis: List<String> = android.os.Build.SUPPORTED_ABIS?.toList().orEmpty()): String {
    for (abi in supportedAbis) {
        when (abi) {
            "arm64-v8a" -> return "arm64"
            "armeabi-v7a" -> return "arm"
            "x86_64" -> return "x64"
            "x86" -> return "x86"
        }
    }
    return "arm64"
}
fun apiReleaseDownloadUrl(supportedAbis: List<String> = android.os.Build.SUPPORTED_ABIS?.toList().orEmpty()): String =
    "$API_RELEASE_DOWNLOAD_BASE_URL/${apiReleaseArch(supportedAbis)}"

interface UpdateStorage {
    suspend fun read(): AppUpdateState
    suspend fun write(state: AppUpdateState)
}

/** Kept outside school-account storage so logout does not erase update preferences or logs. */
class UpdatePreferences(context: Context) : UpdateStorage {
    private val preferences = context.getSharedPreferences("app_updates_v2", Context.MODE_PRIVATE)
    override suspend fun read(): AppUpdateState = withContext(Dispatchers.IO) {
        UpdateStateCodec.decode(preferences.getString("state", null))
    }
    @SuppressLint("ApplySharedPref")
    override suspend fun write(state: AppUpdateState): Unit = withContext(Dispatchers.IO) {
        if (!preferences.edit().putString("state", UpdateStateCodec.encode(state)).commit()) throw IOException("无法保存更新设置与日志")
    }
}

class AppUpdateRepository(
    private val storage: UpdateStorage,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS).retryOnConnectionFailure(false).build(),
    private val endpoint: (UpdateChannel, UpdateServer) -> String = ::updateManifestUrl,
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val clock: () -> Long = System::currentTimeMillis,
    private val apiDownloadUrl: () -> String = { apiReleaseDownloadUrl() },
    private val releaseNotesUrl: (UpdateChannel, String) -> String = ::githubReleaseApiUrl,
    private val currentVersionName: String = BuildConfig.VERSION_NAME,
    private val currentCommit: String = BuildConfig.GIT_COMMIT,
    private val currentChannel: UpdateChannel = UpdateChannel.fromPushChannel(pushChannel)
) {
    private val stateMutex = Mutex()
    private val checkMutex = Mutex()
    private var loaded = false
    private val mutable = MutableStateFlow(AppUpdateState())
    val state = mutable.asStateFlow()

    suspend fun initialize() = stateMutex.withLock { load() }
    private suspend fun load() {
        if (!loaded) {
            val saved = storage.read()
            mutable.value = saved.copy(logs = saved.logs.take(2), checking = false, message = null, offer = null)
            loaded = true
        }
    }
    suspend fun configure(change: (UpdateSettings) -> UpdateSettings) = stateMutex.withLock {
        load()
        val next = mutable.value.copy(settings = change(mutable.value.settings), message = null, offer = null)
        storage.write(next)
        mutable.value = next
    }
    fun dismissOffer() { mutable.update { it.copy(offer = null) } }

    /** Every request reaches the server. There is no interval, cached response or failure backoff. */
    suspend fun check(manual: Boolean = false) = checkMutex.withLock check@{
        val settings = stateMutex.withLock settings@{
            load()
            if (!manual && !mutable.value.settings.automatic) return@settings null
            mutable.value = mutable.value.copy(checking = true, message = null, offer = null)
            mutable.value.settings
        } ?: return@check
        try {
            val (release, newer) = withContext(Dispatchers.IO) {
                if (settings.server == UpdateServer.OTHER) throw IOException("其他服务器暂未接入，请选择 GitHub 或国内服务器")
                if (settings.server == UpdateServer.API && settings.channel != UpdateChannel.RELEASE) {
                    throw IOException("国内服务器仅支持稳定版更新，请切换至稳定版或选择 GitHub")
                }
                val primary = fetchManifest(settings.channel, settings.server)
                val stable = if (settings.channel == UpdateChannel.PRERELEASE) {
                    try {
                        fetchManifest(UpdateChannel.RELEASE, settings.server)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                } else null
                val selected = if (stable != null && isStableAtLeastAsNewAsPrerelease(stable, primary)) stable else primary
                val isNewer = isReleaseNewer(
                    candidate = selected.release,
                    currentVersionCode = currentVersionCode,
                    currentVersionName = currentVersionName,
                    currentChannel = currentChannel,
                    currentCommit = currentCommit
                )
                val resolvedRelease = if (isNewer && !hasDetailedUpdateNotes(selected.release.notes)) {
                    val fetchedNotes = fetchReleaseNotes(selected.release.channel, selected.release.version)
                    if (!fetchedNotes.isNullOrBlank() && hasDetailedUpdateNotes(fetchedNotes)) {
                        selected.release.copy(notes = fetchedNotes.take(8000))
                    } else selected.release
                } else selected.release
                resolvedRelease to isNewer
            }
            val detail = when {
                !newer -> "当前已是最新版本"
                release.channel == UpdateChannel.PRERELEASE -> {
                    val commitPart = shortCommitHash(release.commit)?.let { "，$it" }.orEmpty()
                    "发现新开发版 ${release.version}（${release.versionCode}$commitPart）"
                }
                currentChannel == UpdateChannel.PRERELEASE -> "发现正式版 ${release.version}（${release.versionCode}）"
                else -> "发现新版本 ${release.version}（${release.versionCode}）"
            }
            record(settings, !manual, true, detail, release.takeIf { newer })
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val serverName = if (settings.server == UpdateServer.API) "国内服务器" else "GitHub"
            val reason = when (e) {
                is java.net.UnknownHostException -> "无法解析${serverName}地址，请检查网络"
                is java.net.SocketTimeoutException -> "连接${serverName}超时"
                else -> e.message?.take(200) ?: "无法读取更新清单"
            }
            record(settings, !manual, false, reason, null)
        } finally {
            withContext(NonCancellable) { stateMutex.withLock { mutable.value = mutable.value.copy(checking = false) } }
        }
    }

    private fun fetchManifest(channel: UpdateChannel, server: UpdateServer): ParsedManifest {
        val downloaded = downloadManifest(channel, server)
        val json = JsonParser.parseString(downloaded.body).asJsonObject
        if (json.get("schemaVersion")?.asInt != 1 || json.get("applicationId")?.asString != "com.xatune.app")
            throw IOException("更新清单格式不正确")
        val expected = if (channel == UpdateChannel.RELEASE) "stable" else "prerelease"
        if (json.get("channel")?.asString != expected) throw IOException("更新清单渠道不匹配")
        val code = json.get("versionCode")?.asInt?.takeIf { it > 0 } ?: throw IOException("清单缺少有效版本代码")
        val version = json.get("versionName")?.asString?.takeIf { it.isNotBlank() } ?: throw IOException("清单缺少版本名称")
        val commit = json.get("commit")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString?.let(::normalizeCommitHash)
        val githubUrl = if (channel == UpdateChannel.PRERELEASE) "$RELEASES_URL/tag/Prerelease" else "$RELEASES_URL/tag/v$version"
        val apiUrl = if (channel == UpdateChannel.RELEASE) apiDownloadUrl() else null
        val manifestNotes = json.get("notes")?.takeUnless { it.isJsonNull }?.asString.orEmpty().take(8000)
        return ParsedManifest(
            release = AppRelease(
                version = version,
                notes = manifestNotes,
                url = githubUrl,
                versionCode = code,
                server = server,
                apiUrl = apiUrl,
                channel = channel,
                commit = commit
            ),
            lastModifiedMillis = downloaded.lastModifiedMillis
        )
    }

    private fun downloadManifest(channel: UpdateChannel, server: UpdateServer): DownloadedManifest {
        val serverName = if (server == UpdateServer.API) "国内服务器" else "GitHub"
        val primary = endpoint(channel, server).toHttpUrl()
        // Older GitHub Releases still use update.json. Only a missing new filename may fall back,
        // and both requests stay under the selected channel's original download path.
        val urls = if (server == UpdateServer.GITHUB) listOf(primary, requireNotNull(primary.resolve("update.json"))) else listOf(primary)
        for (url in urls) {
            val request = Request.Builder().url(url)
                .header("Accept", "application/json").header("User-Agent", "XATune-Android").build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: throw IOException("清单响应为空")
                    return DownloadedManifest(body, response.headers.getInstant("Last-Modified")?.toEpochMilli())
                }
                if (response.code != 404) throw IOException("$serverName HTTP ${response.code}")
            }
        }
        throw IOException("$serverName ${channel.label}更新清单尚未发布（HTTP 404）")
    }

    private fun fetchReleaseNotes(channel: UpdateChannel, version: String): String? = try {
        val url = releaseNotesUrl(channel, version).toHttpUrl()
        val notesClient = client.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "XATune-Android")
            .build()
        notesClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string()?.takeIf { it.isNotBlank() } ?: return null
            val json = JsonParser.parseString(body).asJsonObject
            json.get("body")?.takeUnless { it.isJsonNull }?.asString?.take(8000)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun record(settings: UpdateSettings, automatic: Boolean, success: Boolean, detail: String, release: AppRelease?) = stateMutex.withLock {
        val previous = mutable.value
        val log = UpdateLog(clock(), automatic = automatic, channel = settings.channel, success = success, detail = detail)
        val next = previous.copy(logs = (listOf(log) + previous.logs).take(2), message = detail,
            offer = release.takeIf { previous.settings == settings })
        storage.write(next)
        mutable.value = next
    }
}
