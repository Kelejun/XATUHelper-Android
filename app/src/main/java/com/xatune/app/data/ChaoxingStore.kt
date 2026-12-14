package com.xatune.app.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xatune.app.model.ChaoxingAccountSnapshot
import com.xatune.app.model.ChaoxingCourseProgress
import com.xatune.app.model.ChaoxingTaskPointLeaf
import java.io.File

/**
 * 按账号归档存储学习通课程任务点快照与同步元数据（`chaoxing-state.json`）。
 * 约定与 StandaloneTimetableStore 一致：synchronized + 临时文件原子替换 + Gson。
 * 时间字段为 epoch millis。
 */
class ChaoxingStore(private val file: File) {
    constructor(context: Context) : this(File(context.filesDir, "chaoxing-state.json"))

    private val gson = Gson()

    @Synchronized
    fun loadAll(): Map<String, ChaoxingAccountSnapshot> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            val root = JsonParser.parseString(file.readText(Charsets.UTF_8))
            decodeAccounts(root)
        }.getOrDefault(emptyMap())
    }

    /** 读取某账号快照；账号为空或不存在返回 null。 */
    @Synchronized
    fun snapshot(account: String): ChaoxingAccountSnapshot? {
        if (account.isEmpty()) return null
        return loadAll()[account]
    }

    @Synchronized
    fun save(account: String, snapshot: ChaoxingAccountSnapshot) {
        if (account.isEmpty()) return
        val accounts = loadAll().toMutableMap()
        accounts[account] = snapshot
        saveAll(accounts)
    }

    @Synchronized
    fun clear(account: String) {
        if (account.isEmpty()) return
        val accounts = loadAll().toMutableMap()
        accounts.remove(account)
        saveAll(accounts)
    }

    private fun saveAll(accounts: Map<String, ChaoxingAccountSnapshot>) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(gson.toJson(accounts), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText(Charsets.UTF_8), Charsets.UTF_8)
                temp.delete()
            }
        }
    }

    // Gson 反序列化会绕过 Kotlin 默认值（缺失字段变成 null/0），因此手动逐字段解码并补齐默认值。
    private fun decodeAccounts(root: JsonElement): Map<String, ChaoxingAccountSnapshot> {
        if (!root.isJsonObject) return emptyMap()
        val result = LinkedHashMap<String, ChaoxingAccountSnapshot>()
        for ((account, value) in root.asJsonObject.entrySet()) {
            if (!value.isJsonObject) continue
            result[account] = decodeSnapshot(value.asJsonObject)
        }
        return result
    }

    private fun decodeSnapshot(obj: JsonObject): ChaoxingAccountSnapshot {
        val syncedAt = obj.get("syncedAt")?.takeIf { it.isJsonPrimitive && !it.asJsonPrimitive.isJsonNull }
            ?.let { parseLong(it) }
        val courses = mutableListOf<ChaoxingCourseProgress>()
        val coursesEl = obj.get("courses")
        if (coursesEl != null && coursesEl.isJsonArray) {
            for (el in coursesEl.asJsonArray) {
                if (!el.isJsonObject) continue
                runCatching { decodeCourse(el.asJsonObject) }.getOrNull()?.let { courses.add(it) }
            }
        }
        val warnings = mutableListOf<String>()
        val warningsEl = obj.get("warnings")
        if (warningsEl != null && warningsEl.isJsonArray) {
            for (el in warningsEl.asJsonArray) {
                if (el.isJsonPrimitive && el.asJsonPrimitive.isString) {
                    warnings.add(el.asString)
                }
            }
        }
        val accountHintEl = obj.get("accountHint")
        val accountHint = accountHintEl?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString
        return ChaoxingAccountSnapshot(
            syncedAt = syncedAt,
            courses = courses,
            warnings = warnings,
            accountHint = accountHint
        )
    }

    private fun decodeCourse(obj: JsonObject): ChaoxingCourseProgress {
        val leaves = mutableListOf<ChaoxingTaskPointLeaf>()
        val leavesEl = obj.get("leaves")
        if (leavesEl != null && leavesEl.isJsonArray) {
            for (el in leavesEl.asJsonArray) {
                if (!el.isJsonObject) continue
                val leafObj = el.asJsonObject
                leaves.add(
                    ChaoxingTaskPointLeaf(
                        chapterNumber = stringOf(leafObj.get("chapterNumber")),
                        name = stringOf(leafObj.get("name")),
                        pendingCount = longOf(leafObj.get("pendingCount")).toInt()
                    )
                )
            }
        }
        return ChaoxingCourseProgress(
            courseID = longOf(obj.get("courseID")),
            clazzID = longOf(obj.get("clazzID")),
            personID = longOf(obj.get("personID")),
            courseName = stringOf(obj.get("courseName")),
            clazzName = stringOf(obj.get("clazzName")),
            isRetired = boolOf(obj.get("isRetired")),
            pendingTaskPoints = longOf(obj.get("pendingTaskPoints")).toInt(),
            leaves = leaves
        )
    }

    private fun parseLong(el: JsonElement): Long? = when {
        !el.isJsonPrimitive -> null
        el.asJsonPrimitive.isNumber -> runCatching { el.asLong }.getOrNull()
        el.asJsonPrimitive.isString -> el.asString.trim().toLongOrNull()
        else -> null
    }

    private fun longOf(el: JsonElement?): Long {
        if (el == null || !el.isJsonPrimitive) return 0L
        val primitive = el.asJsonPrimitive
        return when {
            primitive.isNumber -> runCatching { primitive.asLong }.getOrDefault(0L)
            primitive.isString -> primitive.asString.trim().toLongOrNull() ?: 0L
            primitive.isBoolean -> if (primitive.asBoolean) 1L else 0L
            else -> 0L
        }
    }

    private fun stringOf(el: JsonElement?): String {
        if (el == null || !el.isJsonPrimitive || !el.asJsonPrimitive.isString) return ""
        return el.asString
    }

    private fun boolOf(el: JsonElement?): Boolean {
        if (el == null || !el.isJsonPrimitive) return false
        val primitive = el.asJsonPrimitive
        return when {
            primitive.isBoolean -> primitive.asBoolean
            primitive.isNumber -> runCatching { primitive.asLong != 0L }.getOrDefault(false)
            primitive.isString -> primitive.asString.trim().lowercase() in setOf("true", "1")
            else -> false
        }
    }
}

/** 按账号存取学习通 Cookie 的凭据仓库接口。 */
interface ChaoxingCredentialVault {
    fun cookie(account: String): String?
    fun saveCookie(account: String, value: String)
    fun clearCookie(account: String)
}

/**
 * 基于 [SecretVault] 的默认实现：把学习通 Cookie 头存入 `Secrets.cookies`，
 * 使用 `chaoxing://credential/<account>` 作为 CookieRecord.url 加以区分。
 * 注意：与其他直接读写 `Secrets.cookies` 的调用方共用列表，写入前会重新 load，避免覆盖。
 */
class VaultChaoxingCredentials(
    private val secrets: SecretVault,
    private val keyPrefix: String = "chaoxing://credential/"
) : ChaoxingCredentialVault {

    private fun keyFor(account: String): String = keyPrefix + account.trim()

    @Synchronized
    override fun cookie(account: String): String? {
        if (account.trim().isEmpty()) return null
        val key = keyFor(account)
        return secrets.load().cookies.firstOrNull { it.url == key && it.value.isNotEmpty() }?.value
    }

    @Synchronized
    override fun saveCookie(account: String, value: String) {
        if (account.trim().isEmpty()) return
        if (value.isEmpty()) {
            clearCookie(account)
            return
        }
        val key = keyFor(account)
        val current = secrets.load()
        val rest = current.cookies.filterNot { it.url == key }
        secrets.save(
            current.copy(cookies = rest + CookieRecord(url = key, value = value, hostOnly = true))
        )
    }

    @Synchronized
    override fun clearCookie(account: String) {
        if (account.trim().isEmpty()) return
        val key = keyFor(account)
        val current = secrets.load()
        val rest = current.cookies.filterNot { it.url == key }
        if (rest.size != current.cookies.size) {
            secrets.save(current.copy(cookies = rest))
        }
    }
}

/** 内存实现，供单元测试与临时会话使用。 */
class InMemoryChaoxingCredentialVault : ChaoxingCredentialVault {
    private val values = mutableMapOf<String, String>()

    @Synchronized
    override fun cookie(account: String): String? = values[account]?.takeIf { it.isNotEmpty() }

    @Synchronized
    override fun saveCookie(account: String, value: String) {
        if (value.isEmpty()) {
            values.remove(account)
        } else {
            values[account] = value
        }
    }

    @Synchronized
    override fun clearCookie(account: String) {
        values.remove(account)
    }
}
