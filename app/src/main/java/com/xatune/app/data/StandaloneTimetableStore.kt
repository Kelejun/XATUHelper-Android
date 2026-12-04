package com.xatune.app.data

import android.content.Context
import com.google.gson.Gson
import com.xatune.app.model.StandaloneWorkspace
import java.io.File

interface StandaloneTimetableStorage {
    fun load(): StandaloneWorkspace?
    fun save(workspace: StandaloneWorkspace)
}

class StandaloneTimetableStore(private val file: File) : StandaloneTimetableStorage {
    constructor(context: Context) : this(File(context.filesDir, "standalone-timetable.json"))

    private val gson = Gson()

    @Synchronized
    override fun load(): StandaloneWorkspace? {
        if (!file.exists()) return null
        return runCatching {
            gson.fromJson(file.readText(Charsets.UTF_8), StandaloneWorkspace::class.java)
        }.getOrNull()
    }

    @Synchronized
    override fun save(workspace: StandaloneWorkspace) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(gson.toJson(workspace), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText(Charsets.UTF_8), Charsets.UTF_8)
                temp.delete()
            }
        }
    }
}

class InMemoryStandaloneTimetableStore(
    initial: StandaloneWorkspace? = null
) : StandaloneTimetableStorage {
    private var current: StandaloneWorkspace? = initial

    @Synchronized
    override fun load(): StandaloneWorkspace? = current

    @Synchronized
    override fun save(workspace: StandaloneWorkspace) {
        current = workspace
    }
}
