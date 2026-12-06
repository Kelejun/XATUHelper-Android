package com.xatune.app.data

import com.xatune.app.model.CampusNoticeBlock
import com.xatune.app.model.CampusNoticeDetail
import com.xatune.app.model.CampusNoticeItem
import com.xatune.app.model.CampusNoticeListPage
import com.xatune.app.model.CampusNoticeSource
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

object CampusNoticeParser {
    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")

    private val dateRegex = Regex("""(20\d{2})[-/.年](\d{1,2})[-/.月](\d{1,2})日?""")
    private val liRegex = Regex(
        """<li\b[^>]*>(.*?)</li>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val anchorRegex = Regex(
        """<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val titleAttrRegex = Regex(
        """\btitle\s*=\s*["']([^"']+)["']""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val nextClassRegex = Regex("""\b(?:Next|p_next)\b""")
    private val tagStripRegex = Regex("""<[^>]+>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val whitespaceRegex = Regex("""\s+""")
    private val scriptRegex = Regex(
        """<script\b[^>]*>.*?</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val styleRegex = Regex(
        """<style\b[^>]*>.*?</style>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val tableRegex = Regex(
        """<table\b[^>]*>.*?</table>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val proseTokenRegex = Regex(
        """<img\b[^>]*>|<(?:p|div|li|h[1-6]|blockquote)\b[^>]*>.*?</(?:p|div|li|h[1-6]|blockquote)>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val imgTagRegex = Regex("""<img\b[^>]*>""", setOf(RegexOption.IGNORE_CASE))
    private val srcAttrRegex = Regex("""\bsrc\s*=\s*["']([^"']+)["']""", setOf(RegexOption.IGNORE_CASE))
    private val trRegex = Regex(
        """<tr\b[^>]*>(.*?)</tr>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val cellRegex = Regex(
        """<t[dh]\b[^>]*>(.*?)</t[dh]>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val divTagRegex = Regex("""</?div\b[^>]*>""", setOf(RegexOption.IGNORE_CASE))
    private val brRegex = Regex("""<br\s*/?>""", setOf(RegexOption.IGNORE_CASE))
    private val numericEntityRegex = Regex("""&#(x?[0-9a-fA-F]+);""")

    private val vsbContentMarkers = listOf(
        Regex("""<div\b[^>]*class\s*=\s*["'][^"']*v_news_content[^"']*["'][^>]*>""", setOf(RegexOption.IGNORE_CASE)),
        Regex("""<div\b[^>]*id\s*=\s*["']vsb_content[^"']*["'][^>]*>""", setOf(RegexOption.IGNORE_CASE))
    )

    private val attachmentExtensions = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "zip", "rar", "7z", "txt", "csv"
    )

    // MARK: - List Parsing

    fun parseList(
        html: String,
        baseURL: String,
        source: CampusNoticeSource
    ): List<CampusNoticeItem> = parseListPage(html, baseURL, source).items

    fun parseListPage(
        html: String,
        baseURL: String,
        source: CampusNoticeSource
    ): CampusNoticeListPage {
        var items = extractItems(
            blocks = liBlocks(html),
            baseURL = baseURL,
            source = source
        )
        if (items.isEmpty()) {
            items = extractDivFallbackItems(html, baseURL, source)
        }
        val seen = HashSet<String>()
        val uniqueItems = items.filter { seen.add(it.id) }
        val nextURL = extractNextPageURL(html, baseURL)
        return CampusNoticeListPage(items = uniqueItems, nextPageURL = nextURL)
    }

    fun extractNextPageURL(html: String, baseURL: String): String? {
        val canonicalBase = baseURL.toHttpUrlOrNull()?.toString() ?: baseURL
        for (match in anchorRegex.findAll(html)) {
            val fullTag = match.value
            val href = match.groupValues[1].trim()
            if (href.isEmpty() || href.startsWith("javascript:", ignoreCase = true) || href.startsWith("#")) {
                continue
            }
            val label = normalizeText(match.groupValues[2])
            val isNextText = label == "下页" || label == "下一页" || label.equals("Next", ignoreCase = true)
            val isNextClass = nextClassRegex.containsMatchIn(fullTag)
            if (!isNextText && !isNextClass) continue

            val resolved = resolveUrl(baseURL, href) ?: continue
            if (resolved != canonicalBase && resolved != baseURL) {
                return resolved
            }
        }
        return null
    }

    private fun liBlocks(html: String): List<String> =
        liRegex.findAll(html).map { it.groupValues[1] }.toList()

    private fun extractItems(
        blocks: List<String>,
        baseURL: String,
        source: CampusNoticeSource
    ): List<CampusNoticeItem> {
        val result = ArrayList<CampusNoticeItem>()
        blocks.forEachIndexed { index, block ->
            val date = firstNormalizedDate(block) ?: return@forEachIndexed
            val link = firstArticleAnchor(block, baseURL) ?: return@forEachIndexed
            result.add(
                makeItem(
                    source = source,
                    order = index,
                    title = link.first,
                    date = date,
                    urlString = link.second
                )
            )
        }
        return result
    }

    private fun extractDivFallbackItems(
        html: String,
        baseURL: String,
        source: CampusNoticeSource
    ): List<CampusNoticeItem> {
        val result = ArrayList<CampusNoticeItem>()
        anchorRegex.findAll(html).forEachIndexed { index, match ->
            val href = match.groupValues[1].trim()
            if (!href.contains("/info/") && !href.contains("content.jsp")) return@forEachIndexed
            val resolved = resolveUrl(baseURL, href) ?: return@forEachIndexed

            val anchorTag = match.value
            val inner = match.groupValues[2]
            val title = cleanTitle(preferredAttrSource = anchorTag, fallbackHTML = inner)
            if (title.length < 4) return@forEachIndexed

            val contextStart = (match.range.first - 180).coerceAtLeast(0)
            val contextEnd = (match.range.last + 1 + 240).coerceAtMost(html.length)
            val context = html.substring(contextStart, contextEnd)
            val date = firstNormalizedDate(context) ?: return@forEachIndexed

            result.add(
                makeItem(
                    source = source,
                    order = index,
                    title = title,
                    date = date,
                    urlString = resolved
                )
            )
        }
        return result
    }

    private fun firstArticleAnchor(html: String, baseURL: String): Pair<String, String>? {
        for (match in anchorRegex.findAll(html)) {
            val href = match.groupValues[1].trim()
            if (href.isEmpty() || href.startsWith("javascript:", ignoreCase = true) || href.startsWith("#")) {
                continue
            }
            val resolved = resolveUrl(baseURL, href) ?: continue
            val fullTag = match.value
            val inner = match.groupValues[2]
            val title = cleanTitle(preferredAttrSource = fullTag, fallbackHTML = inner)
            if (title.length >= 4) {
                return title to resolved
            }
        }
        return null
    }

    private fun cleanTitle(preferredAttrSource: String, fallbackHTML: String): String {
        val innerText = normalizeText(fallbackHTML)
        val attrMatch = titleAttrRegex.find(preferredAttrSource)
        if (attrMatch != null) {
            val attrTitle = normalizeText(attrMatch.groupValues[1])
            if (attrTitle.length >= innerText.length && attrTitle.isNotEmpty()) {
                return attrTitle
            }
        }
        return innerText
    }

    private fun makeItem(
        source: CampusNoticeSource,
        order: Int,
        title: String,
        date: Pair<String, Double>,
        urlString: String
    ): CampusNoticeItem = CampusNoticeItem(
        id = urlString,
        sourceID = source.id,
        sourceName = source.name,
        sourceShortName = source.shortName,
        sourcePriority = source.sortPriority,
        originalOrder = order,
        title = title,
        publishedDate = date.first,
        publishedTimestamp = date.second,
        urlString = urlString
    )

    // MARK: - Detail Parsing

    fun parseDetail(
        html: String,
        pageURL: String,
        fallbackTitle: String,
        fallbackDate: String,
        sourceName: String
    ): CampusNoticeDetail {
        val contentHTML = extractVSBContentHTML(html).orEmpty()
        val blocks = parseContentBlocks(contentHTML, pageURL, fallbackTitle).toMutableList()

        val attachments = extractAttachments(html, pageURL)
        val existingAttachmentURLs = blocks
            .filterIsInstance<CampusNoticeBlock.Attachment>()
            .mapTo(HashSet()) { it.urlString }
        for ((attTitle, attUrl, attExt) in attachments) {
            if (existingAttachmentURLs.add(attUrl)) {
                blocks.add(CampusNoticeBlock.Attachment(attTitle, attUrl, attExt))
            }
        }

        val isAccessRestricted = isAccessRestrictedHTML(html, blocks)
        return CampusNoticeDetail(
            id = pageURL,
            title = fallbackTitle,
            sourceName = sourceName,
            publishedDate = fallbackDate,
            originalURLString = pageURL,
            blocks = if (isAccessRestricted) emptyList() else blocks,
            fetchedAtMillis = System.currentTimeMillis(),
            isAccessRestricted = isAccessRestricted
        )
    }

    fun isAccessRestrictedHTML(html: String, blocks: List<CampusNoticeBlock> = emptyList()): Boolean {
        if (!html.contains("无权访问此页面")) return false
        if (blocks.isEmpty()) return true
        val hasRichBlock = blocks.any {
            it is CampusNoticeBlock.Image || it is CampusNoticeBlock.Table || it is CampusNoticeBlock.Attachment
        }
        if (hasRichBlock) return false
        val combinedText = blocks
            .filterIsInstance<CampusNoticeBlock.Paragraph>()
            .joinToString(" ") { it.text }
            .trim()
        return combinedText.isEmpty() || (combinedText.contains("无权访问此页面") && combinedText.length <= 120)
    }

    fun extractVSBContentHTML(html: String): String? {
        for (marker in vsbContentMarkers) {
            val match = marker.find(html) ?: continue
            val startIndex = match.range.last + 1
            var depth = 1
            for (divMatch in divTagRegex.findAll(html, startIndex)) {
                val tag = divMatch.value.lowercase(Locale.ROOT)
                if (tag.startsWith("</div")) {
                    depth -= 1
                    if (depth == 0) {
                        return html.substring(startIndex, divMatch.range.first)
                    }
                } else {
                    depth += 1
                }
            }
        }
        return null
    }

    private fun parseContentBlocks(
        contentHTML: String,
        baseURL: String,
        title: String
    ): List<CampusNoticeBlock> {
        if (contentHTML.isEmpty()) return emptyList()
        var cleaned = scriptRegex.replace(contentHTML, "")
        cleaned = styleRegex.replace(cleaned, "")

        val blocks = ArrayList<CampusNoticeBlock>()
        var cursor = 0
        for (tm in tableRegex.findAll(cleaned)) {
            if (tm.range.first > cursor) {
                val segment = cleaned.substring(cursor, tm.range.first)
                blocks.addAll(parseProseSegment(segment, baseURL, title))
            }
            blocks.addAll(parseTable(tm.value, baseURL, title))
            cursor = tm.range.last + 1
        }
        if (cursor < cleaned.length) {
            blocks.addAll(parseProseSegment(cleaned.substring(cursor), baseURL, title))
        }
        return blocks
    }

    private fun parseProseSegment(
        html: String,
        baseURL: String,
        title: String
    ): List<CampusNoticeBlock> {
        val matches = proseTokenRegex.findAll(html).toList()
        val blocks = ArrayList<CampusNoticeBlock>()
        if (matches.isEmpty()) {
            val text = normalizeText(html)
            if (text.isNotEmpty() && text != title) {
                blocks.add(CampusNoticeBlock.Paragraph(text))
            }
            return blocks
        }

        for (match in matches) {
            val chunk = match.value
            if (chunk.lowercase(Locale.ROOT).startsWith("<img")) {
                parseImageTag(chunk, baseURL)?.let { blocks.add(it) }
                continue
            }
            for (imgMatch in imgTagRegex.findAll(chunk)) {
                parseImageTag(imgMatch.value, baseURL)?.let { blocks.add(it) }
            }
            val text = normalizeText(chunk)
            if (text.isNotEmpty() && text != title) {
                blocks.add(CampusNoticeBlock.Paragraph(text))
            }
        }
        return blocks
    }

    private fun parseTable(
        tableHTML: String,
        baseURL: String,
        title: String
    ): List<CampusNoticeBlock> {
        val allRows = ArrayList<List<String>>()
        for (tr in trRegex.findAll(tableHTML)) {
            val rowHTML = tr.groupValues[1]
            val cells = cellRegex.findAll(rowHTML).map { normalizeText(it.groupValues[1]) }.toList()
            if (cells.isNotEmpty() && cells.any { it.isNotEmpty() }) {
                allRows.add(cells)
            }
        }

        val maxCols = allRows.maxOfOrNull { it.size } ?: 0
        val blocks = ArrayList<CampusNoticeBlock>()
        val tableRows = ArrayList<List<String>>()

        for (row in allRows) {
            if (maxCols >= 2 && row.size == 1 && tableRows.isEmpty()) {
                val text = row[0]
                if (text.isNotEmpty() && text != title) {
                    blocks.add(CampusNoticeBlock.Paragraph(text))
                }
            } else {
                tableRows.add(row)
            }
        }

        if (tableRows.isNotEmpty()) {
            if (maxCols <= 1) {
                for (row in tableRows) {
                    val text = row.joinToString(" ")
                    if (text.isNotEmpty() && text != title) {
                        blocks.add(CampusNoticeBlock.Paragraph(text))
                    }
                }
            } else {
                blocks.add(CampusNoticeBlock.Table(tableRows))
            }
        }

        for (m in imgTagRegex.findAll(tableHTML)) {
            parseImageTag(m.value, baseURL)?.let { blocks.add(it) }
        }
        return blocks
    }

    private fun parseImageTag(tag: String, baseURL: String): CampusNoticeBlock.Image? {
        val match = srcAttrRegex.find(tag) ?: return null
        val src = match.groupValues[1].trim()
        if (src.isEmpty() || src.startsWith("data:", ignoreCase = true)) return null
        val lower = src.lowercase(Locale.ROOT)
        if (lower.contains("spacer") || lower.contains("icon")) return null
        val resolved = resolveUrl(baseURL, src) ?: return null
        return CampusNoticeBlock.Image(urlString = resolved, alt = null)
    }

    private fun extractAttachments(
        html: String,
        baseURL: String
    ): List<Triple<String, String, String?>> {
        val results = ArrayList<Triple<String, String, String?>>()
        val seen = HashSet<String>()

        for (match in anchorRegex.findAll(html)) {
            val href = match.groupValues[1].trim()
            if (href.isEmpty() || href.startsWith("javascript:", ignoreCase = true) || href.startsWith("#")) {
                continue
            }
            val lowerHref = href.lowercase(Locale.ROOT)
            val resolved = resolveUrl(baseURL, href) ?: continue
            val ext = extractFileExtension(resolved)
            val isVSBDownload = lowerHref.contains("downloadattachurl") ||
                lowerHref.contains("system/_content/download")
            val isDocFile = ext != null && ext in attachmentExtensions
            if (!isVSBDownload && !isDocFile) continue
            if (!seen.add(resolved)) continue

            val label = normalizeText(match.groupValues[2])
            val title = label.ifEmpty { "查看附件" }
            results.add(Triple(title, resolved, ext?.takeIf { it.isNotEmpty() }))
        }
        return results
    }

    // MARK: - Helpers

    fun firstNormalizedDate(text: String): Pair<String, Double>? {
        val match = dateRegex.find(text) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        val epochSeconds = runCatching {
            LocalDate.of(year, month, day)
                .atStartOfDay(shanghaiZone)
                .toEpochSecond()
                .toDouble()
        }.getOrNull() ?: return null
        val formatted = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        return formatted to epochSeconds
    }

    fun normalizeText(html: String): String {
        var text = brRegex.replace(html, "\n")
        text = tagStripRegex.replace(text, "")
        text = decodeHTMLEntities(text)
        text = text.replace("\u200B", "")
        text = text.replace("\u00A0", " ")
        text = whitespaceRegex.replace(text, " ")
        return text.trim()
    }

    private fun decodeHTMLEntities(text: String): String {
        var result = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
            .replace("&lsquo;", "‘")
            .replace("&rsquo;", "’")
            .replace("&mdash;", "—")
            .replace("&hellip;", "…")

        result = numericEntityRegex.replace(result) { m ->
            val token = m.groupValues[1]
            val code = if (token.startsWith("x", ignoreCase = true)) {
                token.substring(1).toIntOrNull(16)
            } else {
                token.toIntOrNull(10)
            }
            if (code != null && Character.isValidCodePoint(code)) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
        return result
    }

    internal fun resolveUrl(baseURL: String, relative: String): String? {
        val base = baseURL.toHttpUrlOrNull() ?: return null
        return base.resolve(relative)?.toString()
    }

    private fun extractFileExtension(urlString: String): String? {
        val pathSegment = urlString.toHttpUrlOrNull()?.pathSegments?.lastOrNull() ?: return null
        val dot = pathSegment.lastIndexOf('.')
        if (dot < 0 || dot == pathSegment.lastIndex) return null
        return pathSegment.substring(dot + 1).lowercase(Locale.ROOT)
    }
}
