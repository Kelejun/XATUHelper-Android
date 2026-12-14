package com.xatune.app.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import com.google.gson.reflect.TypeToken
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.ScheduleItemSource
import java.io.File
import java.lang.reflect.Type
import java.util.UUID

/** 日程条目存储接口，便于 ViewModel 单元测试使用内存实现。 */
interface ScheduleStorage {
    fun items(account: String): List<ScheduleItem>
    fun upsert(account: String, item: ScheduleItem, now: Long = System.currentTimeMillis()): List<ScheduleItem>
    fun delete(account: String, id: String): List<ScheduleItem>
    fun toggleCompleted(account: String, id: String, now: Long = System.currentTimeMillis()): List<ScheduleItem>
    fun replaceItems(account: String, items: List<ScheduleItem>): List<ScheduleItem>
}

/**
 * 日程、作业、自定义/线上考试与线上学习的本地持久化存储。
 * 按「账号 Key -> 条目数组」归档在 filesDir/schedule-items.json，退出登录保留本地归档。
 */
class ScheduleStore(private val file: File) : ScheduleStorage {
    constructor(context: Context) : this(File(context.filesDir, "schedule-items.json"))

    private val gson: Gson = GsonBuilder()
        .registerTypeAdapter(ScheduleItem::class.java, ScheduleItemAdapter())
        .create()

    private val accountsType: Type = object : TypeToken<MutableMap<String, MutableList<ScheduleItem>>>() {}.type

    @Synchronized
    private fun loadAll(): MutableMap<String, MutableList<ScheduleItem>> {
        if (!file.exists()) return mutableMapOf()
        return runCatching {
            val parsed: MutableMap<String, MutableList<ScheduleItem>>? =
                gson.fromJson(file.readText(Charsets.UTF_8), accountsType)
            parsed ?: mutableMapOf()
        }.getOrElse { mutableMapOf() }
    }

    @Synchronized
    private fun saveAll(accounts: Map<String, List<ScheduleItem>>) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(gson.toJson(accounts, accountsType), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText(Charsets.UTF_8), Charsets.UTF_8)
                temp.delete()
            }
        }
    }

    @Synchronized
    override fun items(account: String): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        return sorted(loadAll()[account] ?: emptyList())
    }

    @Synchronized
    override fun upsert(account: String, item: ScheduleItem, now: Long): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        val accounts = loadAll()
        val list = accounts[account]?.toMutableList() ?: mutableListOf()
        val next = item.copy(updatedAt = now)
        val index = list.indexOfFirst { it.id == next.id }
        if (index >= 0) {
            list[index] = next
        } else {
            list.add(next)
        }
        val sorted = sorted(list)
        accounts[account] = sorted.toMutableList()
        saveAll(accounts)
        return sorted
    }

    @Synchronized
    override fun delete(account: String, id: String): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        val accounts = loadAll()
        val list = accounts[account]?.filter { it.id != id } ?: emptyList()
        val sorted = sorted(list)
        if (sorted.isEmpty()) {
            accounts.remove(account)
        } else {
            accounts[account] = sorted.toMutableList()
        }
        saveAll(accounts)
        return sorted
    }

    @Synchronized
    override fun toggleCompleted(account: String, id: String, now: Long): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        val accounts = loadAll()
        val list = accounts[account]?.toMutableList() ?: mutableListOf()
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) {
            val current = list[index]
            val nextState = !current.isCompleted
            list[index] = current.copy(
                isCompleted = nextState,
                completedAt = if (nextState) now else null,
                manualCompleted = nextState,
                updatedAt = now
            )
        }
        val sorted = sorted(list)
        accounts[account] = sorted.toMutableList()
        saveAll(accounts)
        return sorted
    }

    @Synchronized
    override fun replaceItems(account: String, items: List<ScheduleItem>): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        val accounts = loadAll()
        val sorted = sorted(items)
        if (sorted.isEmpty()) {
            accounts.remove(account)
        } else {
            accounts[account] = sorted.toMutableList()
        }
        saveAll(accounts)
        return sorted
    }

    /** 保存某账号全部条目（空列表移除账号 key），语义同 replaceItems。 */
    @Synchronized
    fun saveAccountItems(account: String, items: List<ScheduleItem>): List<ScheduleItem> =
        replaceItems(account, items)

    companion object {
        fun sorted(items: List<ScheduleItem>): List<ScheduleItem> = items.sortedWith(Comparator { lhs, rhs ->
            val lTime = lhs.effectiveDeadline ?: lhs.createdAt
            val rTime = rhs.effectiveDeadline ?: rhs.createdAt
            if (lTime != rTime) return@Comparator lTime.compareTo(rTime)
            if (lhs.createdAt != rhs.createdAt) return@Comparator lhs.createdAt.compareTo(rhs.createdAt)
            lhs.id.compareTo(rhs.id)
        })
    }
}

/** 内存实现，供 ViewModel / 单元测试使用。 */
class InMemoryScheduleStorage(
    initial: Map<String, List<ScheduleItem>> = emptyMap()
) : ScheduleStorage {
    private val accounts: MutableMap<String, MutableList<ScheduleItem>> =
        initial.mapValues { it.value.toMutableList() }.toMutableMap()

    @Synchronized
    override fun items(account: String): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        return ScheduleStore.sorted(accounts[account] ?: emptyList())
    }

    @Synchronized
    override fun upsert(account: String, item: ScheduleItem, now: Long): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        val list = accounts.getOrPut(account) { mutableListOf() }
        val next = item.copy(updatedAt = now)
        val index = list.indexOfFirst { it.id == next.id }
        if (index >= 0) list[index] = next else list.add(next)
        val sorted = ScheduleStore.sorted(list)
        accounts[account] = sorted.toMutableList()
        return sorted
    }

    @Synchronized
    override fun delete(account: String, id: String): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        val list = accounts[account]?.filter { it.id != id } ?: emptyList()
        val sorted = ScheduleStore.sorted(list)
        if (sorted.isEmpty()) accounts.remove(account) else accounts[account] = sorted.toMutableList()
        return sorted
    }

    @Synchronized
    override fun toggleCompleted(account: String, id: String, now: Long): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        val list = accounts[account] ?: return emptyList()
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) {
            val current = list[index]
            val nextState = !current.isCompleted
            list[index] = current.copy(
                isCompleted = nextState,
                completedAt = if (nextState) now else null,
                manualCompleted = nextState,
                updatedAt = now
            )
        }
        val sorted = ScheduleStore.sorted(list)
        if (sorted.isNotEmpty()) accounts[account] = sorted.toMutableList()
        return sorted
    }

    @Synchronized
    override fun replaceItems(account: String, items: List<ScheduleItem>): List<ScheduleItem> {
        if (account.isEmpty()) return emptyList()
        val sorted = ScheduleStore.sorted(items)
        if (sorted.isEmpty()) accounts.remove(account) else accounts[account] = sorted.toMutableList()
        return sorted
    }
}

/**
 * 手工序列化 ScheduleItem：JSON 字段名与 iOS 一致，枚举写为字符串，
 * 缺失字段回退默认值，避免 Gson 通过 Unsafe 构造导致非空字段为 null。
 */
internal class ScheduleItemAdapter : JsonSerializer<ScheduleItem>, JsonDeserializer<ScheduleItem> {
    override fun serialize(src: ScheduleItem, typeOfSrc: Type, context: JsonSerializationContext): JsonElement {
        val obj = JsonObject()
        obj.addProperty("id", src.id)
        obj.addProperty("kind", src.kind.name)
        obj.addProperty("title", src.title)
        obj.addProperty("courseName", src.courseName)
        src.startDate?.let { obj.addProperty("startDate", it) }
        src.endDate?.let { obj.addProperty("endDate", it) }
        src.deadline?.let { obj.addProperty("deadline", it) }
        src.deadlineAnchor?.let { obj.addProperty("deadlineAnchor", it) }
        src.remainingSecondsAtSync?.let { obj.addProperty("remainingSecondsAtSync", it) }
        src.remoteStatusText?.let { obj.addProperty("remoteStatusText", it) }
        obj.addProperty("isAllDay", src.isAllDay)
        obj.addProperty("location", src.location)
        obj.addProperty("seat", src.seat)
        src.durationMinutes?.let { obj.addProperty("durationMinutes", it) }
        src.remainingTaskCount?.let { obj.addProperty("remainingTaskCount", it) }
        obj.addProperty("note", src.note)
        obj.addProperty("isCompleted", src.isCompleted)
        src.completedAt?.let { obj.addProperty("completedAt", it) }
        obj.addProperty("manualCompleted", src.manualCompleted)
        obj.addProperty("manualDeadline", src.manualDeadline)
        obj.addProperty("source", src.source.name)
        src.externalID?.let { obj.addProperty("externalID", it) }
        src.sourceURL?.let { obj.addProperty("sourceURL", it) }
        obj.addProperty("createdAt", src.createdAt)
        obj.addProperty("updatedAt", src.updatedAt)
        return obj
    }

    override fun deserialize(json: JsonElement, typeOfT: Type, context: JsonDeserializationContext): ScheduleItem {
        if (!json.isJsonObject) throw JsonParseException("ScheduleItem must be a JSON object")
        val obj = json.asJsonObject
        val now = System.currentTimeMillis()
        return ScheduleItem(
            id = obj.stringOrNull("id") ?: UUID.randomUUID().toString(),
            kind = ScheduleItemKind.fromWire(obj.stringOrNull("kind")),
            title = obj.stringOrNull("title") ?: "",
            courseName = obj.stringOrNull("courseName") ?: "",
            startDate = obj.longOrNull("startDate"),
            endDate = obj.longOrNull("endDate"),
            deadline = obj.longOrNull("deadline"),
            deadlineAnchor = obj.longOrNull("deadlineAnchor"),
            remainingSecondsAtSync = obj.longOrNull("remainingSecondsAtSync"),
            remoteStatusText = obj.stringOrNull("remoteStatusText"),
            isAllDay = obj.boolOrNull("isAllDay") ?: false,
            location = obj.stringOrNull("location") ?: "",
            seat = obj.stringOrNull("seat") ?: "",
            durationMinutes = obj.intOrNull("durationMinutes"),
            remainingTaskCount = obj.intOrNull("remainingTaskCount"),
            note = obj.stringOrNull("note") ?: "",
            isCompleted = obj.boolOrNull("isCompleted") ?: false,
            completedAt = obj.longOrNull("completedAt"),
            manualCompleted = obj.boolOrNull("manualCompleted") ?: false,
            manualDeadline = obj.boolOrNull("manualDeadline") ?: false,
            source = ScheduleItemSource.fromWire(obj.stringOrNull("source")),
            externalID = obj.stringOrNull("externalID"),
            sourceURL = obj.stringOrNull("sourceURL"),
            createdAt = obj.longOrNull("createdAt") ?: now,
            updatedAt = obj.longOrNull("updatedAt") ?: now
        )
    }

    private fun JsonObject.present(key: String): JsonElement? {
        val value = get(key) ?: return null
        if (value is JsonNull || !value.isJsonPrimitive) return null
        return value
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        present(key)?.let { runCatching { it.asString }.getOrNull() }

    private fun JsonObject.longOrNull(key: String): Long? =
        present(key)?.let { runCatching { it.asLong }.getOrNull() }

    private fun JsonObject.intOrNull(key: String): Int? =
        present(key)?.let { runCatching { it.asInt }.getOrNull() }

    private fun JsonObject.boolOrNull(key: String): Boolean? =
        present(key)?.let { runCatching { it.asBoolean }.getOrNull() }
}
