package com.xatune.app.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.xatune.app.model.PeerTimetable
import java.io.File
import java.util.UUID

/**
 * 好友课表独立本地存储，按「账号 -> 学期 -> 好友列表」归档在 peer_timetables.json，
 * 教务刷新与退出登录均不会覆盖或混入个人课表数据。
 */
interface PeerTimetableStorage {
    fun peers(account: String, semesterId: String): List<PeerTimetable>
    fun upsert(peer: PeerTimetable, account: String): List<PeerTimetable>
    fun delete(peerId: String, account: String, semesterId: String): List<PeerTimetable>
    fun memberId(account: String): String
    fun nickname(account: String): String
    fun saveNickname(account: String, nickname: String)
}

class PeerTimetableStore(
    private val file: File,
    private val identityStore: IdentityStore
) : PeerTimetableStorage {
    interface IdentityStore {
        fun getString(key: String): String?
        fun putString(key: String, value: String)
    }

    private class PrefsIdentityStore(private val prefs: SharedPreferences) : IdentityStore {
        override fun getString(key: String): String? = prefs.getString(key, null)
        override fun putString(key: String, value: String) {
            prefs.edit().putString(key, value).apply()
        }
    }

    constructor(context: Context) : this(
        file = File(context.filesDir, "peer_timetables.json"),
        identityStore = PrefsIdentityStore(
            context.getSharedPreferences("peer_share_identity", Context.MODE_PRIVATE)
        )
    )

    private val gson = Gson()
    private val accountsType = object : TypeToken<MutableMap<String, MutableMap<String, MutableList<PeerTimetable>>>>() {}.type

    @Synchronized
    private fun load(): MutableMap<String, MutableMap<String, MutableList<PeerTimetable>>> {
        if (!file.exists()) return linkedMapOf()
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            gson.fromJson<MutableMap<String, MutableMap<String, MutableList<PeerTimetable>>>>(raw, accountsType)
                ?: linkedMapOf()
        }.getOrElse { linkedMapOf() }
    }

    @Synchronized
    private fun save(accounts: Map<String, Map<String, List<PeerTimetable>>>) {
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

    @Synchronized
    override fun peers(account: String, semesterId: String): List<PeerTimetable> {
        if (account.isEmpty() || semesterId.isEmpty()) return emptyList()
        return load()[account]?.get(semesterId)?.toList().orEmpty()
    }

    @Synchronized
    override fun upsert(peer: PeerTimetable, account: String): List<PeerTimetable> {
        if (account.isEmpty() || peer.semesterId.isEmpty()) return emptyList()
        val accounts = load()
        val bySemester = accounts.getOrPut(account) { linkedMapOf() }
        val list = bySemester.getOrPut(peer.semesterId) { mutableListOf() }
        val index = list.indexOfFirst { it.id == peer.id }
        if (index >= 0) {
            list[index] = peer
        } else {
            list.add(peer)
        }
        save(accounts)
        return list.toList()
    }

    @Synchronized
    override fun delete(peerId: String, account: String, semesterId: String): List<PeerTimetable> {
        if (account.isEmpty() || semesterId.isEmpty()) return emptyList()
        val accounts = load()
        val bySemester = accounts[account] ?: return emptyList()
        val list = bySemester[semesterId] ?: return emptyList()
        list.removeAll { it.id == peerId }
        if (list.isEmpty()) {
            bySemester.remove(semesterId)
        }
        if (bySemester.isEmpty()) {
            accounts.remove(account)
        }
        save(accounts)
        return list.toList()
    }

    @Synchronized
    override fun memberId(account: String): String {
        val normalized = account.ifEmpty { "default" }
        val key = "peerShare.memberID.$normalized"
        val existing = identityStore.getString(key)
        if (!existing.isNullOrEmpty()) return existing
        val generated = UUID.randomUUID().toString().replace("-", "").take(8).lowercase()
        identityStore.putString(key, generated)
        return generated
    }

    @Synchronized
    override fun nickname(account: String): String {
        val normalized = account.ifEmpty { "default" }
        return identityStore.getString("peerShare.nickname.$normalized").orEmpty()
    }

    @Synchronized
    override fun saveNickname(account: String, nickname: String) {
        val normalized = account.ifEmpty { "default" }
        identityStore.putString("peerShare.nickname.$normalized", nickname.trim())
    }
}

class InMemoryPeerTimetableStore : PeerTimetableStorage {
    private val accounts = linkedMapOf<String, MutableMap<String, MutableList<PeerTimetable>>>()
    private val strings = linkedMapOf<String, String>()

    override fun peers(account: String, semesterId: String): List<PeerTimetable> =
        if (account.isEmpty() || semesterId.isEmpty()) emptyList()
        else accounts[account]?.get(semesterId)?.toList().orEmpty()

    override fun upsert(peer: PeerTimetable, account: String): List<PeerTimetable> {
        if (account.isEmpty() || peer.semesterId.isEmpty()) return emptyList()
        val bySemester = accounts.getOrPut(account) { linkedMapOf() }
        val list = bySemester.getOrPut(peer.semesterId) { mutableListOf() }
        val index = list.indexOfFirst { it.id == peer.id }
        if (index >= 0) list[index] = peer else list.add(peer)
        return list.toList()
    }

    override fun delete(peerId: String, account: String, semesterId: String): List<PeerTimetable> {
        if (account.isEmpty() || semesterId.isEmpty()) return emptyList()
        val bySemester = accounts[account] ?: return emptyList()
        val list = bySemester[semesterId] ?: return emptyList()
        list.removeAll { it.id == peerId }
        if (list.isEmpty()) bySemester.remove(semesterId)
        if (bySemester.isEmpty()) accounts.remove(account)
        return list.toList()
    }

    override fun memberId(account: String): String {
        val key = "id:${account.ifEmpty { "default" }}"
        return strings.getOrPut(key) { UUID.randomUUID().toString().replace("-", "").take(8).lowercase() }
    }

    override fun nickname(account: String): String = strings["nick:${account.ifEmpty { "default" }}"].orEmpty()

    override fun saveNickname(account: String, nickname: String) {
        strings["nick:${account.ifEmpty { "default" }}"] = nickname.trim()
    }
}
