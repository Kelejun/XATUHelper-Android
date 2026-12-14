package com.xatune.app.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.xatune.app.model.*
import java.io.File
import java.time.Instant

interface ScheduleStorage {
    fun load(account: String): List<ScheduleItem>
    fun save(account: String, items: List<ScheduleItem>)
    fun upsert(account: String, item: ScheduleItem): List<ScheduleItem>
    fun delete(account: String, id: String): List<ScheduleItem>
    fun toggleCompleted(account: String, id: String, nowMillis: Long = System.currentTimeMillis()): List<ScheduleItem>
    fun postponeDeadline(account: String, id: String, days: Int = 1, nowMillis: Long = System.currentTimeMillis()): List<ScheduleItem>
}

class ScheduleStore(private val file: File) : ScheduleStorage {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "schedule-items.json"))

    private val gson = Gson()
    private val mapType = object : TypeToken<Map<String, List<ScheduleItem>>>() {}.type

    @Synchronized
    private fun loadAll(): MutableMap<String, List<ScheduleItem>> {
        if (!file.exists()) return mutableMapOf()
        val parsed = runCatching {
            gson.fromJson<Map<String, List<ScheduleItem>>>(file.readText(Charsets.UTF_8), mapType)
        }.getOrNull() ?: return mutableMapOf()
        return parsed.mapValues { (_, list) -> sorted(list.map { it.normalized() }) }.toMutableMap()
    }

    @Synchronized
    private fun saveAll(map: Map<String, List<ScheduleItem>>) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(gson.toJson(map), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText(Charsets.UTF_8), Charsets.UTF_8)
                temp.delete()
            }
        }
    }

    @Synchronized
    override fun load(account: String): List<ScheduleItem> {
        if (account.isBlank()) return emptyList()
        return loadAll()[account].orEmpty()
    }

    @Synchronized
    override fun save(account: String, items: List<ScheduleItem>) {
        if (account.isBlank()) return
        val all = loadAll()
        all[account] = sorted(items.map { it.normalized() })
        saveAll(all)
    }

    @Synchronized
    override fun upsert(account: String, item: ScheduleItem): List<ScheduleItem> {
        if (account.isBlank()) return emptyList()
        val current = load(account).toMutableList()
        val normalized = item.normalized()
        val idx = current.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) current[idx] = normalized else current.add(normalized)
        val sortedItems = sorted(current)
        save(account, sortedItems)
        return sortedItems
    }

    @Synchronized
    override fun delete(account: String, id: String): List<ScheduleItem> {
        if (account.isBlank()) return emptyList()
        val next = load(account).filterNot { it.id == id }
        save(account, next)
        return next
    }

    @Synchronized
    override fun toggleCompleted(account: String, id: String, nowMillis: Long): List<ScheduleItem> {
        if (account.isBlank()) return emptyList()
        val current = load(account).toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return current
        val existing = current[idx]
        val nextDone = !existing.isCompleted
        current[idx] = existing.copy(
            isCompleted = nextDone,
            completedAtMillis = if (nextDone) nowMillis else null,
            manualCompleted = nextDone,
            updatedAtMillis = nowMillis
        )
        val sortedItems = sorted(current)
        save(account, sortedItems)
        return sortedItems
    }

    @Synchronized
    override fun postponeDeadline(account: String, id: String, days: Int, nowMillis: Long): List<ScheduleItem> {
        if (account.isBlank()) return emptyList()
        val current = load(account).toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return current
        val existing = current[idx]
        val baseMillis = existing.resolvedDeadlineMillis ?: nowMillis
        val nextMillis = Instant.ofEpochMilli(baseMillis)
            .atZone(SchoolZone)
            .plusDays(days.toLong())
            .toInstant()
            .toEpochMilli()
        current[idx] = existing.copy(
            deadlineMillis = nextMillis,
            deadlineAnchorMillis = null,
            remainingSecondsAtSync = null,
            manualDeadline = true,
            updatedAtMillis = nowMillis
        )
        val sortedItems = sorted(current)
        save(account, sortedItems)
        return sortedItems
    }

    companion object {
        fun sorted(items: List<ScheduleItem>): List<ScheduleItem> =
            items.map { it.normalized() }.sortedWith(
                compareBy<ScheduleItem> { it.effectiveDeadlineMillis ?: it.createdAtMillis }
                    .thenBy { it.createdAtMillis }
                    .thenBy { it.id }
            )
    }
}

class InMemoryScheduleStore(
    initial: Map<String, List<ScheduleItem>> = emptyMap()
) : ScheduleStorage {
    private val map = initial.mapValues { (_, list) -> ScheduleStore.sorted(list) }.toMutableMap()

    @Synchronized
    override fun load(account: String): List<ScheduleItem> =
        if (account.isBlank()) emptyList() else map[account].orEmpty()

    @Synchronized
    override fun save(account: String, items: List<ScheduleItem>) {
        if (account.isBlank()) return
        map[account] = ScheduleStore.sorted(items)
    }

    @Synchronized
    override fun upsert(account: String, item: ScheduleItem): List<ScheduleItem> {
        if (account.isBlank()) return emptyList()
        val current = load(account).toMutableList()
        val normalized = item.normalized()
        val idx = current.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) current[idx] = normalized else current.add(normalized)
        val sortedItems = ScheduleStore.sorted(current)
        save(account, sortedItems)
        return sortedItems
    }

    @Synchronized
    override fun delete(account: String, id: String): List<ScheduleItem> {
        if (account.isBlank()) return emptyList()
        val next = load(account).filterNot { it.id == id }
        save(account, next)
        return next
    }

    @Synchronized
    override fun toggleCompleted(account: String, id: String, nowMillis: Long): List<ScheduleItem> {
        if (account.isBlank()) return emptyList()
        val current = load(account).toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return current
        val existing = current[idx]
        val nextDone = !existing.isCompleted
        current[idx] = existing.copy(
            isCompleted = nextDone,
            completedAtMillis = if (nextDone) nowMillis else null,
            manualCompleted = nextDone,
            updatedAtMillis = nowMillis
        )
        val sortedItems = ScheduleStore.sorted(current)
        save(account, sortedItems)
        return sortedItems
    }

    @Synchronized
    override fun postponeDeadline(account: String, id: String, days: Int, nowMillis: Long): List<ScheduleItem> {
        if (account.isBlank()) return emptyList()
        val current = load(account).toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return current
        val existing = current[idx]
        val baseMillis = existing.resolvedDeadlineMillis ?: nowMillis
        val nextMillis = Instant.ofEpochMilli(baseMillis)
            .atZone(SchoolZone)
            .plusDays(days.toLong())
            .toInstant()
            .toEpochMilli()
        current[idx] = existing.copy(
            deadlineMillis = nextMillis,
            deadlineAnchorMillis = null,
            remainingSecondsAtSync = null,
            manualDeadline = true,
            updatedAtMillis = nowMillis
        )
        val sortedItems = ScheduleStore.sorted(current)
        save(account, sortedItems)
        return sortedItems
    }
}
