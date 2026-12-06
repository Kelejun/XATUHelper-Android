package com.xatune.app

import com.google.gson.JsonParser
import com.xatune.app.model.LibraryParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryServiceTest {

    @Test
    fun parseSearchPage_extractsBooksAndCounts() {
        val json = """
            {
              "total": 2,
              "dataList": [
                {
                  "bibId": "b1",
                  "title": "<span class=highlight>Python</span>数据科学",
                  "author": "吴喜之",
                  "publisher": "人大出版社",
                  "pub_year": "2021",
                  "isbn": "978-7-300-28675-4",
                  "callno": ["TP311.561/74"],
                  "itemCount": 3,
                  "circCount": 2
                }
              ]
            }
        """.trimIndent()
        val page = LibraryParser.parseSearchPage(JsonParser.parseString(json).asJsonObject)
        assertEquals(2, page.total)
        assertEquals(1, page.items.size)
        val item = page.items[0]
        assertEquals("b1", item.bibId)
        assertEquals("Python数据科学", item.title)
        assertEquals("TP311.561/74", item.callNo)
        assertEquals(3, item.itemCount)
        assertEquals(2, item.circCount)
    }

    @Test
    fun parseHoldings_parsesJsonStringArray() {
        val json = """
            {
              "holdings": "[{\"itemId\":1,\"barCode\":\"CN1\",\"callNo\":\"TP311/1\",\"library\":\"总馆\",\"locationName\":\"未央校区-504\",\"status\":\"可借\",\"itemsAvailable\":1},{\"itemId\":2,\"barCode\":\"CN2\",\"callNo\":\"TP311/1\",\"library\":\"总馆\",\"locationName\":\"内阅\",\"status\":\"阅览(不外借)\",\"itemsAvailable\":0}]"
            }
        """.trimIndent()
        val items = LibraryParser.parseHoldings(JsonParser.parseString(json).asJsonObject)
        assertEquals(2, items.size)
        assertTrue(items[0].isAvailable)
        assertEquals("未央校区-504", items[0].locationName)
        assertFalse(items[1].isAvailable)
    }

    @Test
    fun parseLoanPage_mergesMaxRenewTimes() {
        val loansJson = """
            {
              "total": 1,
              "items": [
                {
                  "loanId": "L100",
                  "renewTimes": 1,
                  "loanDate": "2026-11-01 10:00:00",
                  "dueDate": "2026-12-01 23:59:59",
                  "bibAttrs": {"bibId": "b1", "title": "深入理解计算机系统", "author": "Randal"},
                  "item": {"barCode": "CN888", "locationName": "未央校区-504"}
                }
              ]
            }
        """.trimIndent()
        val maxJson = """
            {
              "items": [
                {"barCode": "CN888", "maxRenewTimes": 3}
              ]
            }
        """.trimIndent()
        val maxMap = LibraryParser.parseMaxRenewMap(JsonParser.parseString(maxJson).asJsonObject)
        val page = LibraryParser.parseLoanPage(JsonParser.parseString(loansJson).asJsonObject, maxMap)
        assertEquals(1, page.items.size)
        val loan = page.items[0]
        assertEquals("L100", loan.loanId)
        assertEquals("b1", loan.bibId)
        assertEquals("2026-11-01", loan.loanDate)
        assertEquals("2026-12-01", loan.dueDate)
        assertEquals(2, loan.canRenewTimes)
    }
}
