package com.xatune.app.model

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

object LibraryConstants {
    const val HOME_URL = "https://space.xatu.edu.cn/mspace/#/index"
    const val BASE_API_URL = "https://space.xatu.edu.cn/meta-local"
    const val CAS_ENTRY_URL =
        "https://authserver.xatu.edu.cn/authserver/login?service=https%3A%2F%2Fspace.xatu.edu.cn%2Fmeta-local%2Fopac%2Fcas%2Frosetta"
    const val SPACE_HOST = "space.xatu.edu.cn"

    fun webUrl(hashPath: String): String {
        val normalized = if (hashPath.startsWith("/")) hashPath else "/$hashPath"
        return "https://space.xatu.edu.cn/mspace/#$normalized"
    }
}

enum class LibrarySearchField(val code: String, val label: String) {
    ALL("all", "关键词"),
    TITLES("titles", "题名"),
    AUTHORS("authors", "责任者"),
    SUBJECTS("subjects", "主题"),
    ISBN("isbn", "ISBN")
}

data class LibraryUserInfo(
    val uid: String = "",
    val userId: String = "",
    val displayName: String = "",
    val userGroupDesc: String = "",
    val dept: String = "",
    val credit: String = "",
    val idStatus: String = "",
    val idStatusDesc: String = "",
    val email: String = "",
    val mobile: String = ""
)

data class LibraryUserStats(
    val loanCount: Int = 0,
    val unprocessedCount: Int = 0,
    val requestCount: Int = 0,
    val expireCount: Int = 0
)

data class LibrarySearchItem(
    val bibId: String,
    val title: String,
    val author: String,
    val publisher: String,
    val pubYear: String,
    val isbn: String,
    val callNo: String,
    val docTypeDesc: String,
    val abstractText: String,
    val itemCount: Int,
    val circCount: Int
)

data class LibrarySearchPage(
    val total: Int,
    val items: List<LibrarySearchItem>
)

data class LibraryBookDetail(
    val bibId: String,
    val title: String,
    val author: String,
    val publisher: String,
    val pubYear: String,
    val isbn: String,
    val callNo: String,
    val detailEntries: List<Pair<String, String>>
)

data class LibraryHoldingItem(
    val itemId: String,
    val barCode: String,
    val callNo: String,
    val library: String,
    val locationName: String,
    val status: String,
    val itemsAvailable: Int,
    val vol: String
) {
    val isAvailable: Boolean get() = itemsAvailable > 0
}

data class LibraryLoanItem(
    val loanId: String,
    val bibId: String,
    val title: String,
    val author: String,
    val barCode: String,
    val location: String,
    val loanDate: String,
    val dueDate: String,
    val renewTimes: Int,
    val canRenewTimes: Int
)

data class LibraryLoanPage(
    val total: Int,
    val items: List<LibraryLoanItem>
)

data class LibraryHistoryItem(
    val bibId: String,
    val title: String,
    val barCode: String,
    val location: String,
    val loanDate: String,
    val returnDate: String,
    val attachment: String
)

data class LibraryHistoryPage(
    val total: Int,
    val items: List<LibraryHistoryItem>
)

data class LibraryRenewAllResult(
    val successCount: Int,
    val failureCount: Int
)

object LibraryParser {
    private fun JsonObject.str(key: String): String {
        val el = get(key) ?: return ""
        if (el.isJsonNull) return ""
        return runCatching { el.asString }.getOrDefault("")
    }

    private fun JsonObject.intVal(key: String, default: Int = 0): Int {
        val el = get(key) ?: return default
        if (el.isJsonNull) return default
        return runCatching { el.asInt }.getOrElse { el.asString.toIntOrNull() ?: default }
    }

    private fun JsonObject.obj(key: String): JsonObject? {
        val el = get(key) ?: return null
        return if (el.isJsonObject) el.asJsonObject else null
    }

    private fun JsonObject.arr(key: String): JsonArray? {
        val el = get(key) ?: return null
        return if (el.isJsonArray) el.asJsonArray else null
    }

    fun stripHtml(html: String?): String {
        if (html.isNullOrBlank()) return ""
        return html
            .replace(Regex("<br[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .trim()
    }

    fun parseUserInfo(obj: JsonObject): LibraryUserInfo = LibraryUserInfo(
        uid = obj.str("uid"),
        userId = obj.str("userId"),
        displayName = obj.str("displayName").ifBlank { obj.str("name") },
        userGroupDesc = obj.str("userGroupDesc"),
        dept = obj.str("dept").ifBlank { obj.str("deptDesc") },
        credit = obj.str("credit"),
        idStatus = obj.str("idStatus"),
        idStatusDesc = obj.str("idStatusDesc"),
        email = obj.str("email"),
        mobile = obj.str("mobile")
    )

    fun parseStats(obj: JsonObject): LibraryUserStats = LibraryUserStats(
        loanCount = obj.intVal("loanCount", 0),
        unprocessedCount = obj.intVal("unprocessedCount", 0),
        requestCount = obj.intVal("requestCount", 0),
        expireCount = obj.intVal("expireCount", 0)
    )

    fun parseSearchPage(obj: JsonObject): LibrarySearchPage {
        val total = obj.intVal("total", 0)
        val arr = obj.arr("dataList") ?: JsonArray()
        val items = buildList {
            for (el in arr) {
                val item = if (el.isJsonObject) el.asJsonObject else continue
                val callNoArr = item.arr("callno")
                val callNo = if (callNoArr != null && callNoArr.size() > 0) {
                    callNoArr.get(0).asString
                } else {
                    item.str("callno").ifBlank { item.str("callNo") }
                }
                add(
                    LibrarySearchItem(
                        bibId = item.str("bibId"),
                        title = stripHtml(item.str("title")).ifBlank { "未命名书目" },
                        author = stripHtml(item.str("author")),
                        publisher = stripHtml(item.str("publisher")),
                        pubYear = item.str("pub_year").ifBlank { item.str("pubYear") },
                        isbn = item.str("isbn"),
                        callNo = callNo,
                        docTypeDesc = item.str("docTypeDesc"),
                        abstractText = stripHtml(item.str("abstract")),
                        itemCount = item.intVal("itemCount", 0),
                        circCount = item.intVal("circCount", 0)
                    )
                )
            }
        }
        return LibrarySearchPage(total = total, items = items)
    }

    fun parseBookDetail(bibId: String, dataObj: JsonObject): LibraryBookDetail {
        val mapObj = dataObj.obj("map") ?: JsonObject()
        val baseMap = mapObj.obj("baseInfo")?.obj("map") ?: JsonObject()
        val detailMap = mapObj.obj("detailInfo")?.obj("map") ?: JsonObject()

        val callNoArr = baseMap.arr("callno")
        val callNo = if (callNoArr != null && callNoArr.size() > 0) {
            callNoArr.get(0).asString
        } else {
            baseMap.str("callno")
        }

        val preferredOrder = listOf(
            "题名/责任者", "其它题名", "版本说明", "出版发行项",
            "ISBN及定价", "载体形态项", "丛编项", "个人责任者",
            "学科主题", "中图法分类号", "提要文摘附注", "一般附注"
        )
        val entries = mutableListOf<Pair<String, String>>()
        val visited = mutableSetOf<String>()
        for (key in preferredOrder) {
            val clean = stripHtml(detailMap.str(key))
            if (clean.isNotEmpty()) {
                entries.add(key to clean)
                visited.add(key)
            }
        }
        for (key in detailMap.keySet().sorted()) {
            if (key in visited) continue
            val clean = stripHtml(detailMap.str(key))
            if (clean.isNotEmpty()) entries.add(key to clean)
        }

        return LibraryBookDetail(
            bibId = bibId,
            title = stripHtml(baseMap.str("title")).ifBlank { "书目详情" },
            author = stripHtml(baseMap.str("author")),
            publisher = stripHtml(baseMap.str("publisher")),
            pubYear = baseMap.str("pubYear"),
            isbn = baseMap.str("isbn"),
            callNo = callNo,
            detailEntries = entries
        )
    }

    fun parseHoldings(dataObj: JsonObject): List<LibraryHoldingItem> {
        val raw: JsonElement? = dataObj.get("holdings")
        val arr = when {
            raw == null || raw.isJsonNull -> JsonArray()
            raw.isJsonArray -> raw.asJsonArray
            raw.isJsonPrimitive && raw.asJsonPrimitive.isString -> {
                runCatching { JsonParser.parseString(raw.asString).asJsonArray }.getOrDefault(JsonArray())
            }
            else -> JsonArray()
        }
        return buildList {
            for (el in arr) {
                val obj = if (el.isJsonObject) el.asJsonObject else continue
                add(
                    LibraryHoldingItem(
                        itemId = obj.str("itemId"),
                        barCode = obj.str("barCode"),
                        callNo = obj.str("callNo"),
                        library = obj.str("library"),
                        locationName = obj.str("locationName")
                            .ifBlank { obj.str("location") }
                            .ifBlank { obj.str("tempLocation") },
                        status = obj.str("status"),
                        itemsAvailable = obj.intVal("itemsAvailable", 0),
                        vol = obj.str("vol").trim()
                    )
                )
            }
        }
    }

    fun parseLoanPage(dataObj: JsonObject, maxRenewByBarcode: Map<String, Int> = emptyMap()): LibraryLoanPage {
        val total = dataObj.intVal("total", 0)
        val arr = dataObj.arr("items") ?: JsonArray()
        val items = buildList {
            for (el in arr) {
                val obj = if (el.isJsonObject) el.asJsonObject else continue
                val bibAttrs = obj.obj("bibAttrs")
                val itemObj = obj.obj("item")
                val barCode = itemObj?.str("barCode").orEmpty().ifBlank { obj.str("barCode") }
                val renewTimes = obj.intVal("renewTimes", 0)
                val maxTimes = maxRenewByBarcode[barCode]
                val canRenew = if (maxTimes != null) maxOf(0, maxTimes - renewTimes) else obj.intVal("canRenewTimes", 0)
                add(
                    LibraryLoanItem(
                        loanId = obj.str("loanId"),
                        bibId = obj.str("bibId").ifBlank { bibAttrs?.str("bibId").orEmpty() },
                        title = stripHtml(bibAttrs?.str("title").orEmpty().ifBlank { obj.str("title") }),
                        author = stripHtml(bibAttrs?.str("author").orEmpty().ifBlank { obj.str("author") }),
                        barCode = barCode,
                        location = itemObj?.str("locationName").orEmpty()
                            .ifBlank { itemObj?.str("location").orEmpty() }
                            .ifBlank { obj.str("location") },
                        loanDate = obj.str("loanDate").take(10),
                        dueDate = obj.str("dueDate").take(10),
                        renewTimes = renewTimes,
                        canRenewTimes = canRenew
                    )
                )
            }
        }
        return LibraryLoanPage(total = total, items = items)
    }

    fun parseMaxRenewMap(dataObj: JsonObject): Map<String, Int> {
        val arr = dataObj.arr("items") ?: return emptyMap()
        val map = mutableMapOf<String, Int>()
        for (el in arr) {
            val obj = if (el.isJsonObject) el.asJsonObject else continue
            val code = obj.str("barCode")
            if (code.isNotBlank()) map[code] = obj.intVal("maxRenewTimes", 0)
        }
        return map
    }

    fun parseHistoryPage(dataObj: JsonObject): LibraryHistoryPage {
        val total = dataObj.intVal("total", 0)
        val arr = dataObj.arr("items") ?: JsonArray()
        val items = buildList {
            for (el in arr) {
                val obj = if (el.isJsonObject) el.asJsonObject else continue
                add(
                    LibraryHistoryItem(
                        bibId = obj.str("bibId"),
                        title = stripHtml(obj.str("title")),
                        barCode = obj.str("barCode"),
                        location = obj.str("location"),
                        loanDate = obj.str("loanDate").take(10),
                        returnDate = obj.str("returnDate").take(10),
                        attachment = obj.str("attachment")
                    )
                )
            }
        }
        return LibraryHistoryPage(total = total, items = items)
    }
}
