package com.xatune.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.xatune.app.model.ChaoxingAccountSnapshot
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface ChaoxingStateStorage {
    fun load(account: String): ChaoxingAccountSnapshot
    fun save(account: String, snapshot: ChaoxingAccountSnapshot)
    fun clear(account: String)
}

class ChaoxingStore(private val file: File) : ChaoxingStateStorage {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "chaoxing-state.json"))

    private val gson = Gson()
    private val mapType = object : TypeToken<Map<String, ChaoxingAccountSnapshot>>() {}.type

    @Synchronized
    private fun loadAll(): MutableMap<String, ChaoxingAccountSnapshot> {
        if (!file.exists()) return mutableMapOf()
        val parsed = runCatching {
            gson.fromJson<Map<String, ChaoxingAccountSnapshot>>(file.readText(Charsets.UTF_8), mapType)
        }.getOrNull() ?: return mutableMapOf()
        return parsed.mapValues { (_, snap) -> snap.normalized() }.toMutableMap()
    }

    @Synchronized
    private fun saveAll(map: Map<String, ChaoxingAccountSnapshot>) {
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
    override fun load(account: String): ChaoxingAccountSnapshot {
        if (account.isBlank()) return ChaoxingAccountSnapshot()
        return loadAll()[account] ?: ChaoxingAccountSnapshot()
    }

    @Synchronized
    override fun save(account: String, snapshot: ChaoxingAccountSnapshot) {
        if (account.isBlank()) return
        val all = loadAll()
        all[account] = snapshot.normalized()
        saveAll(all)
    }

    @Synchronized
    override fun clear(account: String) {
        if (account.isBlank()) return
        val all = loadAll()
        if (all.remove(account) != null) {
            saveAll(all)
        }
    }
}

class InMemoryChaoxingStore(
    initial: Map<String, ChaoxingAccountSnapshot> = emptyMap()
) : ChaoxingStateStorage {
    private val map = initial.mapValues { (_, v) -> v.normalized() }.toMutableMap()

    @Synchronized
    override fun load(account: String): ChaoxingAccountSnapshot =
        if (account.isBlank()) ChaoxingAccountSnapshot() else map[account] ?: ChaoxingAccountSnapshot()

    @Synchronized
    override fun save(account: String, snapshot: ChaoxingAccountSnapshot) {
        if (account.isBlank()) return
        map[account] = snapshot.normalized()
    }

    @Synchronized
    override fun clear(account: String) {
        if (account.isBlank()) return
        map.remove(account)
    }
}

interface ChaoxingCredentialStorage {
    fun loadCookie(account: String): String?
    fun saveCookie(account: String, cookieHeader: String)
    fun deleteCookie(account: String)
}

internal class EncryptedChaoxingCredentialStore(context: Context) : ChaoxingCredentialStorage {
    private val file = File(context.applicationContext.noBackupFilesDir, "chaoxing_credentials.enc")
    private val gson = Gson()
    private val mapType = object : TypeToken<Map<String, String>>() {}.type

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("xatu.session.v1", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    "xatu.session.v1",
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    private fun storageKey(account: String): String = "chaoxing:$account"

    @Synchronized
    private fun loadAll(): MutableMap<String, String> = runCatching {
        if (!file.exists()) return mutableMapOf()
        val parts = file.readText(Charsets.UTF_8).split(":", limit = 2)
        if (parts.size != 2) return mutableMapOf()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        val plain = String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
        gson.fromJson<Map<String, String>>(plain, mapType)?.toMutableMap() ?: mutableMapOf()
    }.getOrDefault(mutableMapOf())

    @Synchronized
    private fun saveAll(map: Map<String, String>) {
        if (map.isEmpty()) {
            file.delete()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val plain = gson.toJson(map).toByteArray(Charsets.UTF_8)
        val text = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(cipher.doFinal(plain), Base64.NO_WRAP)
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(text.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
    }

    @Synchronized
    override fun loadCookie(account: String): String? {
        if (account.isBlank()) return null
        return loadAll()[storageKey(account)]?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    override fun saveCookie(account: String, cookieHeader: String) {
        if (account.isBlank()) return
        val all = loadAll()
        all[storageKey(account)] = cookieHeader
        saveAll(all)
    }

    @Synchronized
    override fun deleteCookie(account: String) {
        if (account.isBlank()) return
        val all = loadAll()
        if (all.remove(storageKey(account)) != null) {
            saveAll(all)
        }
    }
}

class InMemoryChaoxingCredentialStore(
    initial: Map<String, String> = emptyMap()
) : ChaoxingCredentialStorage {
    private val map = initial.toMutableMap()

    @Synchronized
    override fun loadCookie(account: String): String? =
        if (account.isBlank()) null else map["chaoxing:$account"]?.takeIf { it.isNotBlank() }

    @Synchronized
    override fun saveCookie(account: String, cookieHeader: String) {
        if (account.isBlank()) return
        map["chaoxing:$account"] = cookieHeader
    }

    @Synchronized
    override fun deleteCookie(account: String) {
        if (account.isBlank()) return
        map.remove("chaoxing:$account")
    }
}
