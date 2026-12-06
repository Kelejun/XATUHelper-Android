package com.xatune.app.model

import com.google.gson.annotations.SerializedName

enum class CampusNoticeCategory(val rawValue: String, val title: String) {
    @SerializedName("department")
    DEPARTMENT("department", "校级部门"),

    @SerializedName("college")
    COLLEGE("college", "二级学院与研究院")
}

data class CampusNoticeSource(
    val id: String,
    val name: String,
    val shortName: String,
    val category: CampusNoticeCategory,
    val listURL: String,
    val defaultSubscribed: Boolean = false,
    val sortPriority: Int = 0
)

data class CampusNoticeItem(
    val id: String,
    val sourceID: String,
    val sourceName: String,
    val sourceShortName: String,
    val sourcePriority: Int,
    val originalOrder: Int,
    val title: String,
    val publishedDate: String,
    val publishedTimestamp: Double,
    val urlString: String
)

sealed class CampusNoticeBlock {
    data class Paragraph(val text: String) : CampusNoticeBlock()
    data class Image(val urlString: String, val alt: String? = null) : CampusNoticeBlock()
    data class Table(val rows: List<List<String>>) : CampusNoticeBlock()
    data class Attachment(
        val title: String,
        val urlString: String,
        val fileExtension: String? = null
    ) : CampusNoticeBlock()
}

data class CampusNoticeDetail(
    val id: String,
    val title: String,
    val sourceName: String,
    val publishedDate: String,
    val originalURLString: String,
    val blocks: List<CampusNoticeBlock>,
    val fetchedAtMillis: Long,
    val isAccessRestricted: Boolean = false
)

data class CampusNoticeSourceFailure(
    val id: String,
    val sourceName: String,
    val message: String
)

data class CampusNoticeListPage(
    val items: List<CampusNoticeItem>,
    val nextPageURL: String?
)

data class StoredCampusNoticeBlock(
    val type: String,
    val text: String? = null,
    val urlString: String? = null,
    val alt: String? = null,
    val rows: List<List<String>>? = null,
    val title: String? = null,
    val fileExtension: String? = null
) {
    fun toBlock(): CampusNoticeBlock? = when (type) {
        "paragraph" -> text?.let { CampusNoticeBlock.Paragraph(it) }
        "image" -> urlString?.let { CampusNoticeBlock.Image(it, alt) }
        "table" -> rows?.let { CampusNoticeBlock.Table(it) }
        "attachment" -> if (title != null && urlString != null) {
            CampusNoticeBlock.Attachment(title, urlString, fileExtension)
        } else null
        else -> null
    }

    companion object {
        fun from(block: CampusNoticeBlock): StoredCampusNoticeBlock = when (block) {
            is CampusNoticeBlock.Paragraph -> StoredCampusNoticeBlock(type = "paragraph", text = block.text)
            is CampusNoticeBlock.Image -> StoredCampusNoticeBlock(type = "image", urlString = block.urlString, alt = block.alt)
            is CampusNoticeBlock.Table -> StoredCampusNoticeBlock(type = "table", rows = block.rows)
            is CampusNoticeBlock.Attachment -> StoredCampusNoticeBlock(
                type = "attachment",
                title = block.title,
                urlString = block.urlString,
                fileExtension = block.fileExtension
            )
        }
    }
}

data class StoredCampusNoticeDetail(
    val id: String,
    val title: String,
    val sourceName: String,
    val publishedDate: String,
    val originalURLString: String,
    val blocks: List<StoredCampusNoticeBlock>,
    val fetchedAtMillis: Long
) {
    fun toDetail(): CampusNoticeDetail = CampusNoticeDetail(
        id = id,
        title = title,
        sourceName = sourceName,
        publishedDate = publishedDate,
        originalURLString = originalURLString,
        blocks = blocks.mapNotNull { it.toBlock() },
        fetchedAtMillis = fetchedAtMillis
    )

    companion object {
        fun from(detail: CampusNoticeDetail): StoredCampusNoticeDetail = StoredCampusNoticeDetail(
            id = detail.id,
            title = detail.title,
            sourceName = detail.sourceName,
            publishedDate = detail.publishedDate,
            originalURLString = detail.originalURLString,
            blocks = detail.blocks.map { StoredCampusNoticeBlock.from(it) },
            fetchedAtMillis = detail.fetchedAtMillis
        )
    }
}
