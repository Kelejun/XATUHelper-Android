package com.xatune.app.data

import android.content.Context
import com.google.gson.Gson
import com.xatune.app.model.*
import java.io.ByteArrayOutputStream
import java.net.URI
import java.text.Collator
import java.util.Locale
import java.util.zip.DataFormatException
import java.util.zip.Inflater

object UniversalImportCatalog {
    private const val INDEX_ASSET_PATH = "universal/school-index.json.zlib"
    private const val ENGINES_ASSET_PATH = "universal/universal-engines.json.zlib"
    private const val LICENSE_ASSET_PATH = "universal/shiguang-warehouse-LICENSE.txt"
    private const val MAX_DECOMPRESSED_BYTES = 8 * 1024 * 1024

    private val gson = Gson()
    private val maintainerSeparators = Regex("[、,，;；]+")

    @Volatile
    private var cachedIndex: SchoolIndexDocument? = null

    @Volatile
    private var cachedEngines: UniversalEngineBundle? = null

    @Volatile
    private var cachedLicense: String? = null

    fun decompressRawDeflate(compressed: ByteArray): ByteArray {
        val inflater = Inflater(true)
        try {
            inflater.setInput(compressed)
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) {
                        throw DataFormatException("Incomplete raw deflate stream")
                    }
                    break
                }
                total += count
                if (total > MAX_DECOMPRESSED_BYTES) {
                    throw IllegalStateException("Decompressed asset exceeds safety limit")
                }
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        } finally {
            inflater.end()
        }
    }

    fun loadIndex(compressed: ByteArray): SchoolIndexDocument {
        val raw = String(decompressRawDeflate(compressed), Charsets.UTF_8)
        return gson.fromJson(raw, SchoolIndexDocument::class.java)
    }

    fun loadBundledIndex(context: Context): SchoolIndexDocument {
        cachedIndex?.let { return it }
        val bytes = context.assets.open(INDEX_ASSET_PATH).use { it.readBytes() }
        return loadIndex(bytes).also { cachedIndex = it }
    }

    fun loadEngines(compressed: ByteArray): UniversalEngineBundle {
        val raw = String(decompressRawDeflate(compressed), Charsets.UTF_8)
        return gson.fromJson(raw, UniversalEngineBundle::class.java)
    }

    fun loadBundledEngines(context: Context): UniversalEngineBundle {
        cachedEngines?.let { return it }
        val bytes = context.assets.open(ENGINES_ASSET_PATH).use { it.readBytes() }
        return loadEngines(bytes).also { cachedEngines = it }
    }

    fun loadBundledUpstreamLicense(context: Context): String {
        cachedLicense?.let { return it }
        return context.assets.open(LICENSE_ASSET_PATH)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
            .also { cachedLicense = it }
    }

    fun normalizePortalUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val candidate = when {
            "://" in trimmed -> trimmed
            ":" in trimmed && "/" !in trimmed -> {
                val prefix = trimmed.substringBefore(':').lowercase(Locale.ROOT)
                if (prefix in setOf("javascript", "file", "data", "about", "tel", "mailto")) {
                    return null
                }
                "https://$trimmed"
            }
            else -> "https://$trimmed"
        }
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (host.contains(' ')) return null
        return uri.toASCIIString()
    }

    fun resolveLastUsedSchool(
        schools: List<SchoolEntry>,
        lastSchoolId: String?,
        fallbackSchoolName: String?
    ): SchoolEntry? {
        val cleanId = lastSchoolId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanId != null) {
            schools.firstOrNull { it.id == cleanId }?.let { return it }
        }
        val cleanName = fallbackSchoolName?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanName != null) {
            schools.firstOrNull { it.name == cleanName }?.let { return it }
        }
        return null
    }

    fun searchSchools(schools: List<SchoolEntry>, query: String): List<SchoolEntry> {
        val needle = query.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty()) return schools
        val compact = needle.replace(" ", "")
        return schools.filter { school ->
            needle in school.name.lowercase(Locale.ROOT) ||
                compact in school.pinyin.lowercase(Locale.ROOT) ||
                compact in school.initials.lowercase(Locale.ROOT) ||
                compact in school.id.lowercase(Locale.ROOT) ||
                school.initial.lowercase(Locale.ROOT) == compact
        }
    }

    fun aggregatedContributors(document: SchoolIndexDocument): List<ContributorAttribution> {
        val buckets = linkedMapOf<String, Pair<MutableSet<String>, Int>>()
        fun record(rawMaintainer: String, schoolName: String) {
            rawMaintainer
                .split(maintainerSeparators)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { person ->
                    val existing = buckets[person]
                    if (existing == null) {
                        buckets[person] = mutableSetOf(schoolName) to 1
                    } else {
                        existing.first.add(schoolName)
                        buckets[person] = existing.first to (existing.second + 1)
                    }
                }
        }

        document.genericTemplates.forEach { tpl ->
            record(tpl.maintainer, tpl.name)
        }
        document.schools.forEach { school ->
            school.adapters.forEach { adapter ->
                record(adapter.maintainer, school.name)
            }
        }

        val collator = Collator.getInstance(Locale.CHINA)
        return buckets.map { (name, pair) ->
            ContributorAttribution(
                name = name,
                schools = pair.first.sortedWith(collator),
                adapterCount = pair.second
            )
        }.sortedWith(
            Comparator { a, b ->
                if (a.adapterCount != b.adapterCount) {
                    b.adapterCount.compareTo(a.adapterCount)
                } else {
                    collator.compare(a.name, b.name)
                }
            }
        )
    }

    fun buildAsyncExtractionScript(
        bundle: UniversalEngineBundle,
        engine: TimetableEngineID,
        token: String,
        termId: String? = null
    ): String? {
        val target = bundle.engines.firstOrNull { it.id == engine } ?: return null
        val optionsMap = if (termId != null) mapOf("termId" to termId) else emptyMap()
        val optionsJson = gson.toJson(optionsMap)
        val tokenJson = gson.toJson(token)
        return """
            (function() {
                window.__XATUNE_RESULTS__ = window.__XATUNE_RESULTS__ || {};
                window.__XATUNE_RESULTS__[$tokenJson] = { __pending: true };
                (async function() {
                    try {
                        ${bundle.common}
                        ${target.script}
                        const result = await window.__XATUNE_EXTRACT__($optionsJson);
                        window.__XATUNE_RESULTS__[$tokenJson] = { __pending: false, json: JSON.stringify(result) };
                    } catch (e) {
                        const msg = (e && e.message) ? String(e.message) : String(e || "提取失败");
                        window.__XATUNE_RESULTS__[$tokenJson] = {
                            __pending: false,
                            json: JSON.stringify({ status: "error", message: msg, terms: [], courses: [], timeSlots: [] })
                        };
                    }
                })();
                return "started";
            })();
        """.trimIndent()
    }

    fun buildPollResultScript(token: String): String {
        val tokenJson = gson.toJson(token)
        return """
            (function() {
                const map = window.__XATUNE_RESULTS__;
                if (!map || !map[$tokenJson]) return "MISSING";
                const entry = map[$tokenJson];
                if (entry.__pending) return "PENDING";
                delete map[$tokenJson];
                return entry.json || "";
            })();
        """.trimIndent()
    }
}
