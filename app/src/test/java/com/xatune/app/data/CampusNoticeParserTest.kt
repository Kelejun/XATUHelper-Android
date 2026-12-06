package com.xatune.app.data

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.xatune.app.model.CampusNoticeBlock
import com.xatune.app.model.CampusNoticeCategory
import com.xatune.app.model.CampusNoticeItem
import com.xatune.app.model.CampusNoticeSource
import com.xatune.app.model.StoredCampusNoticeDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.Charset

class CampusNoticeParserTest {

    @Test
    fun parseListPageHandlesDateVariantsTitlePriorityAndPagination() {
        val source = CampusNoticeSource(
            id = "cs_xygg",
            name = "计算机学院 · 学院公告",
            shortName = "计算机学院",
            category = CampusNoticeCategory.COLLEGE,
            listURL = "https://cs.xatu.edu.cn/index/xygg.htm",
            defaultSubscribed = false,
            sortPriority = 50
        )
        val html = """
            <ul>
              <li><span class="fr">2026/12/03</span><a href="../info/13885/196251.htm" title="2026年度筑梦奖学金建议获奖名单公示">2026年度筑梦奖学金</a></li>
              <li><p>2026年10月21日</p><a href="../info/15251/194683.htm">校园网维护通知</a></li>
              <li><span>2026-11-28</span><a href="../../news/content.jsp?urltype=news.NewsContentUrl&wbtreeid=15491&wbnewsid=200260">关于大学体育线上考试的通知</a></li>
            </ul>
            <a href="xygg/16.htm">下页</a>
        """.trimIndent()

        val page = CampusNoticeParser.parseListPage(html, source.listURL, source)
        assertEquals("https://cs.xatu.edu.cn/index/xygg/16.htm", page.nextPageURL)
        assertEquals(3, page.items.size)
        assertEquals("2026-12-03", page.items[0].publishedDate)
        assertEquals("2026年度筑梦奖学金建议获奖名单公示", page.items[0].title)
        assertEquals("https://cs.xatu.edu.cn/info/13885/196251.htm", page.items[0].urlString)
        assertEquals("2026-10-21", page.items[1].publishedDate)
        assertEquals("2026-11-28", page.items[2].publishedDate)
        assertEquals(
            "https://cs.xatu.edu.cn/news/content.jsp?urltype=news.NewsContentUrl&wbtreeid=15491&wbnewsid=200260",
            page.items[2].urlString
        )
    }

    @Test
    fun parseListFallsBackToDivAnchorsWithNearbyDates() {
        val source = CampusNoticeSource(
            id = "dwxsgzb_tzgg",
            name = "学工部 · 通知公告",
            shortName = "学工部",
            category = CampusNoticeCategory.DEPARTMENT,
            listURL = "https://dwxsgzb.xatu.edu.cn/tzgg/tzgg.htm",
            defaultSubscribed = false,
            sortPriority = 88
        )
        val html = """
            <div class="gonggao-con">
              <div class="gonggao-a tver"><a href="../info/1065/4664.htm">关于开展2026年度“筑梦奖学金”评选工作的通知</a></div>
              <div class="gonggao-time">2026-12-01</div>
            </div>
        """.trimIndent()

        val items = CampusNoticeParser.parseList(html, source.listURL, source)
        assertEquals(1, items.size)
        assertEquals("2026-12-01", items[0].publishedDate)
        assertEquals("https://dwxsgzb.xatu.edu.cn/info/1065/4664.htm", items[0].urlString)
    }

    @Test
    fun parseDetailExtractsExcelHeadingTableImagesAndAttachments() {
        val html = """
            <html><body>
            <div id="vsb_content_2"><div class="v_news_content">
              <table>
                <tbody>
                  <tr><td colspan="3"><p>2026年度筑梦奖学金建议获奖名单公示</p></td></tr>
                  <tr><td colspan="3"><p>计算机学院2025-2026学年筑梦奖学金名单公示如下。</p></td></tr>
                  <tr><td>序号</td><td>姓名</td><td>专业</td></tr>
                  <tr><td>1</td><td>张三</td><td>计算机科学与技术</td></tr>
                </tbody>
              </table>
              <p>请各位同学核对信息。</p>
              <p><img src="/__local/A/B/test.png" /></p>
              <p><img src="/images/icon_new.gif" /></p>
            </div></div>
            <ul><li>附件：<a href="/system/_content/download.jsp?urltype=news.DownloadAttachUrl&owner=1&wbfileid=2">名单明细.xlsx</a></li></ul>
            </body></html>
        """.trimIndent()
        val pageURL = "https://cs.xatu.edu.cn/info/13885/196251.htm"

        val detail = CampusNoticeParser.parseDetail(
            html = html,
            pageURL = pageURL,
            fallbackTitle = "2026年度筑梦奖学金建议获奖名单公示",
            fallbackDate = "2026-12-03",
            sourceName = "计算机学院 · 学院公告"
        )

        assertTrue(
            detail.blocks.any { it is CampusNoticeBlock.Paragraph && it.text.contains("名单公示如下") }
        )
        assertTrue(
            detail.blocks.any { it is CampusNoticeBlock.Table && it.rows.size == 2 && it.rows[1][1] == "张三" }
        )
        assertTrue(
            detail.blocks.any { it is CampusNoticeBlock.Image && it.urlString == "https://cs.xatu.edu.cn/__local/A/B/test.png" }
        )
        assertTrue(
            detail.blocks.none { it is CampusNoticeBlock.Image && it.urlString.contains("icon_new") }
        )
        assertTrue(
            detail.blocks.any {
                it is CampusNoticeBlock.Attachment &&
                    it.title == "名单明细.xlsx" &&
                    it.urlString.contains("DownloadAttachUrl")
            }
        )

        // Verify persistence round-trip
        val roundTripped = StoredCampusNoticeDetail.from(detail).toDetail()
        assertEquals(detail.blocks, roundTripped.blocks)
    }

    @Test
    fun bundledSourcesCatalogIsValidAndComplete() {
        val assetFile = listOf(
            File("src/main/assets/campus-notice-sources.json"),
            File("app/src/main/assets/campus-notice-sources.json")
        ).firstOrNull { it.exists() }
        assertNotNull("campus-notice-sources.json should exist in assets", assetFile)

        val type = object : TypeToken<List<CampusNoticeSource>>() {}.type
        val sources: List<CampusNoticeSource> = Gson().fromJson(assetFile!!.readText(Charsets.UTF_8), type)
        assertEquals(43, sources.size)
        assertEquals(sources.size, sources.map { it.id }.toSet().size)
        assertTrue(sources.any { it.defaultSubscribed })
        assertTrue(sources.all { it.listURL.startsWith("https://") })
    }

    @Test
    fun sortItemsUsesDateThenPriorityThenOriginalOrder() {
        val items = listOf(
            CampusNoticeItem("a", "s1", "S1", "S1", sourcePriority = 50, originalOrder = 1, title = "A", publishedDate = "2026-12-03", publishedTimestamp = 100.0, urlString = "https://a"),
            CampusNoticeItem("b", "s2", "S2", "S2", sourcePriority = 100, originalOrder = 2, title = "B", publishedDate = "2026-12-03", publishedTimestamp = 100.0, urlString = "https://b"),
            CampusNoticeItem("c", "s2", "S2", "S2", sourcePriority = 100, originalOrder = 0, title = "C", publishedDate = "2026-12-03", publishedTimestamp = 100.0, urlString = "https://c"),
            CampusNoticeItem("d", "s1", "S1", "S1", sourcePriority = 10, originalOrder = 0, title = "D", publishedDate = "2026-12-04", publishedTimestamp = 200.0, urlString = "https://d")
        )
        val sorted = CampusNoticeService.sortItems(items)
        assertEquals(listOf("d", "c", "b", "a"), sorted.map { it.id })
    }

    @Test
    fun decodeHtmlBytesFallsBackToGb18030AndFriendlyErrorMessagesMatch() {
        val text = "西安工业大学通知公告"
        val gbBytes = text.toByteArray(Charset.forName("GB18030"))
        assertEquals(text, CampusNoticeService.decodeHtmlBytes(gbBytes))
        assertEquals(text, CampusNoticeService.decodeHtmlBytes(text.toByteArray(Charsets.UTF_8)))

        assertEquals("需校园网访问", CampusNoticeService.friendlyErrorMessage(UnknownHostException("sam.xatu.edu.cn")))
        assertEquals("请求超时", CampusNoticeService.friendlyErrorMessage(SocketTimeoutException("timeout")))
        assertEquals("需校园网或无权访问", CampusNoticeService.friendlyErrorMessage(CampusNoticeAccessRestrictedException()))
    }

    @Test
    fun parseDetailDetectsAccessRestrictedPage() {
        val pageURL = "https://office.xatu.edu.cn/info/1001/1234.htm"
        val bareHtml = "<html><body><div>无权访问此页面</div></body></html>"
        val bareDetail = CampusNoticeParser.parseDetail(
            html = bareHtml,
            pageURL = pageURL,
            fallbackTitle = "校内通知",
            fallbackDate = "2026-12-06",
            sourceName = "党政办公室"
        )
        assertTrue(bareDetail.isAccessRestricted)
        assertTrue(bareDetail.blocks.isEmpty())

        val wrappedHtml = """<html><body><div class="v_news_content"><p>无权访问此页面</p></div></body></html>"""
        val wrappedDetail = CampusNoticeParser.parseDetail(
            html = wrappedHtml,
            pageURL = pageURL,
            fallbackTitle = "校内通知",
            fallbackDate = "2026-12-06",
            sourceName = "党政办公室"
        )
        assertTrue(wrappedDetail.isAccessRestricted)
        assertTrue(wrappedDetail.blocks.isEmpty())
    }
}
