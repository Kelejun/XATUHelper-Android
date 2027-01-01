package com.xatune.app.model

object CampusPinnedConfig {
    const val MAX_PINNED_COUNT = 4
    const val NONE_PINNED_TOKEN = "__none__"
    const val STORAGE_KEY = "campus_pinned_entries_v1"

    fun defaultPinnedKeys(isGraduate: Boolean): List<String> = if (isGraduate) {
        listOf("electricity", "exams", "grades", "library")
    } else {
        listOf("electricity", "freeClassroom", "exams", "grades")
    }

    fun resolvePinned(
        raw: String?,
        availableKeys: Collection<String>,
        isGraduate: Boolean
    ): List<String> {
        val availableSet = availableKeys.toSet()
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return defaultPinnedKeys(isGraduate)
                .filter { it in availableSet }
                .take(MAX_PINNED_COUNT)
        }
        if (trimmed == NONE_PINNED_TOKEN) {
            return emptyList()
        }
        val result = mutableListOf<String>()
        for (token in trimmed.split(",")) {
            val key = token.trim()
            if (key in availableSet && key !in result) {
                result.add(key)
                if (result.size >= MAX_PINNED_COUNT) break
            }
        }
        return result
    }

    fun encodePinned(keys: List<String>): String {
        val normalized = keys.distinct().take(MAX_PINNED_COUNT)
        return if (normalized.isEmpty()) NONE_PINNED_TOKEN else normalized.joinToString(",")
    }

    fun togglePinned(current: List<String>, key: String): List<String> = when {
        key in current -> current.filterNot { it == key }
        current.size < MAX_PINNED_COUNT -> current + key
        else -> current
    }

    fun movePinnedToFront(current: List<String>, key: String): List<String> {
        val index = current.indexOf(key)
        if (index <= 0) return current
        return listOf(key) + current.filterNot { it == key }
    }

    fun matchesSearch(
        query: String,
        title: String,
        shortTitle: String,
        subtitle: String,
        keywords: String
    ): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        return title.lowercase().contains(q) ||
            shortTitle.lowercase().contains(q) ||
            subtitle.lowercase().contains(q) ||
            keywords.lowercase().contains(q)
    }
}
