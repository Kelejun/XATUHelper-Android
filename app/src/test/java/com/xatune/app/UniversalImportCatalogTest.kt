package com.xatune.app

import com.google.gson.Gson
import com.xatune.app.data.UniversalImportCatalog
import com.xatune.app.model.*
import com.xatune.app.platform.UniversalImportWebActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class UniversalImportCatalogTest {
    private fun assetFile(name: String): File {
        val candidates = listOf(
            File("src/main/assets/universal/$name"),
            File("app/src/main/assets/universal/$name")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate asset $name from ${File(".").absolutePath}")
    }

    @Test
    fun bundledIndexEnginesScriptsAndLicenseDecodeAndMatchContract() {
        val index = UniversalImportCatalog.loadIndex(assetFile("school-index.json.zlib").readBytes())
        assertEquals(2, index.metadata.schemaVersion)
        assertEquals("https://github.com/ShiGuangSchedule/shiguang_warehouse", index.metadata.sourceRepository)
        assertEquals("MIT", index.metadata.sourceLicense)
        assertEquals(283, index.metadata.schoolCount)
        assertEquals(311, index.metadata.adapterCount)
        assertEquals(283, index.schools.size)
        assertEquals(311, index.schools.sumOf { it.adapters.size })
        assertEquals(4, index.genericTemplates.size)

        val bundle = UniversalImportCatalog.loadEngines(assetFile("universal-engines.json.zlib").readBytes())
        assertEquals(2, bundle.schemaVersion)
        assertEquals(TimetableEngineID.entries.size, bundle.engines.size)
        assertEquals(TimetableEngineID.entries.toSet(), bundle.engines.map { it.id }.toSet())
        assertTrue(bundle.shiguangShim.orEmpty().contains("__XATUNE_SHIGUANG_RUN__"))
        val universalScripts = listOf(bundle.common) + bundle.engines.map { it.script }
        universalScripts.forEach { script ->
            assertFalse(script.contains("AndroidBridge"))
            assertFalse(script.contains("eval("))
            assertFalse(script.contains("new Function"))
        }

        val scriptsBundle = UniversalImportCatalog.loadScripts(assetFile("school-scripts.json.zlib").readBytes())
        assertEquals(1, scriptsBundle.schemaVersion)
        assertEquals(300, scriptsBundle.scripts.size)
        index.schools.flatMap { it.adapters }.forEach { adapter ->
            if (adapter.hasDedicatedAdapter) {
                assertNotNull("Missing script for ${adapter.sourcePath}", scriptsBundle.scripts[adapter.sourcePath])
            } else {
                assertNotNull("Universal adapter ${adapter.adapterId} must specify engine", adapter.engine)
            }
        }
        val zcst = index.schools.firstOrNull { it.id == "ZCST" }
        assertNotNull("ZCST should be included in school index", zcst)
        assertEquals("珠海科技学院", zcst!!.name)
        val zcstAdapter = zcst.adapters.single()
        assertEquals(TimetableEngineID.ZF_NEW, zcstAdapter.engine)
        assertTrue(zcstAdapter.hasDedicatedAdapter)
        assertEquals("resources/ZCST/zcst.js", zcstAdapter.sourcePath)
        val zcstScript = scriptsBundle.scripts[zcstAdapter.sourcePath]
        assertNotNull("Dedicated ZCST script must be bundled", zcstScript)
        assertFalse(zcstScript!!.contains("AndroidBridge"))
        assertFalse(zcstScript.contains("eval("))
        assertFalse(zcstScript.contains("new Function"))
        assertNotNull(UniversalImportCatalog.buildDedicatedAsyncExtractionScript(bundle, zcstScript, "tok-zcst"))

        val licenseText = assetFile("shiguang-warehouse-LICENSE.txt").readText(Charsets.UTF_8)
        assertTrue(licenseText.contains("MIT License"))
        assertTrue(licenseText.contains("星河欲转"))
    }

    @Test
    fun searchResolveUrlNormalizationAndContributorAggregationWork() {
        val index = UniversalImportCatalog.loadIndex(assetFile("school-index.json.zlib").readBytes())

        val byName = UniversalImportCatalog.searchSchools(index.schools, "北京邮电")
        assertTrue(byName.isNotEmpty())
        val first = byName.first()
        val byPinyin = UniversalImportCatalog.searchSchools(index.schools, first.pinyin)
        assertTrue(byPinyin.any { it.id == first.id })
        val byInitials = UniversalImportCatalog.searchSchools(index.schools, first.initials)
        assertTrue(byInitials.any { it.id == first.id })

        assertSame(
            first,
            UniversalImportCatalog.resolveLastUsedSchool(index.schools, first.id, null)
        )
        assertSame(
            first,
            UniversalImportCatalog.resolveLastUsedSchool(index.schools, null, first.name)
        )

        assertEquals("https://jw.example.edu.cn", UniversalImportCatalog.normalizePortalUrl("jw.example.edu.cn"))
        assertEquals("http://jw.example.edu.cn/login", UniversalImportCatalog.normalizePortalUrl("http://jw.example.edu.cn/login"))
        assertNull(UniversalImportCatalog.normalizePortalUrl("javascript:alert(1)"))
        assertNull(UniversalImportCatalog.normalizePortalUrl("file:///etc/passwd"))
        assertNull(UniversalImportCatalog.normalizePortalUrl("   "))

        val contributors = UniversalImportCatalog.aggregatedContributors(index)
        assertTrue(contributors.isNotEmpty())
        assertTrue(contributors.zipWithNext().all { (a, b) -> a.adapterCount >= b.adapterCount })
    }

    @Test
    fun importResultConversionAndAsyncScriptGenerationWork() {
        val rawJson = """
            {
              "status": "need_term",
              "message": "请选择学期",
              "semesterName": "2026-2027学年 第1学期",
              "weekOneMonday": "2026-09-09",
              "terms": [
                { "id": "2026-1", "name": "2026-2027-1", "isCurrent": true }
              ],
              "courses": [
                { "name": "数据结构", "teacher": "王老师", "room": "线上教学", "day": 2, "startPeriod": 3, "endPeriod": 4, "weeks": [1, 2, 3] },
                { "name": "数据结构", "teacher": "王老师", "room": "线上教学", "day": 2, "startPeriod": 3, "endPeriod": 4, "weeks": [1, 2, 3] }
              ],
              "timeSlots": [
                { "period": 1, "start": "08:00", "end": "08:45" },
                { "period": 2, "start": "08:55", "end": "09:40" },
                { "period": 3, "start": "10:00", "end": "10:45" },
                { "period": 4, "start": "10:55", "end": "11:40" },
                { "period": 5, "start": "14:00", "end": "14:45" },
                { "period": 6, "start": "14:55", "end": "15:40" }
              ]
            }
        """.trimIndent()
        val parsed = Gson().fromJson(rawJson, UniversalImportResult::class.java)
        assertEquals(UniversalImportStatus.NEED_TERM, parsed.status)
        assertEquals(LocalDate.of(2026, 9, 7), parsed.parsedWeekOneMonday())

        val courses = parsed.toCourses()
        assertEquals(2, courses.size)
        assertTrue(courses.all { it.isRemote && it.period in 3..4 })

        val schedule = parsed.toPeriodScheduleConfig()
        assertNotNull(schedule)
        assertFalse(schedule!!.allowsJiaoSanEarly)
        assertEquals(6, schedule.periodCount)

        val bundle = UniversalImportCatalog.loadEngines(assetFile("universal-engines.json.zlib").readBytes())
        val script = UniversalImportCatalog.buildAsyncExtractionScript(bundle, TimetableEngineID.ZF_NEW, "tok-1", "2026-1")
        assertNotNull(script)
        assertTrue(script!!.contains("__XATUNE_EXTRACT__"))
        assertTrue(script.contains("\"termId\":\"2026-1\""))
        assertTrue(UniversalImportCatalog.buildPollResultScript("tok-1").contains("__XATUNE_RESULTS__"))

        val sampleSchoolScript = """
            function validateYear(v) { return false; }
            async function run() {
                await window.shiguangBridgePromise.showPrompt("学年", "提示", "", "validateYear");
            }
            run();
        """.trimIndent()
        assertEquals(listOf("validateYear"), UniversalImportCatalog.extractPromptValidatorNames(sampleSchoolScript))
        val dedicated = UniversalImportCatalog.buildDedicatedAsyncExtractionScript(bundle, sampleSchoolScript, "tok-2")
        assertNotNull(dedicated)
        assertTrue(dedicated!!.contains("__XATUNE_SHIGUANG_RUN__"))
        assertTrue(dedicated.contains("__XATUNE_ANDROID_UI__"))
        assertTrue(dedicated.contains("window.__xatuneValidators['validateYear']"))
    }

    @Test
    fun pollExtractionResultStopsImmediatelyAfterResultAndHandlesMissingAndTimeout() = runBlocking {
        val sequence = listOf("PENDING", "{\"status\":\"ok\"}", "MISSING")
        var calls = 0
        val res = UniversalImportWebActivity.pollExtractionResult(maxAttempts = 10, pollDelayMs = 0L) {
            sequence.getOrNull(calls++)
        }
        assertEquals("{\"status\":\"ok\"}", res)
        assertEquals(2, calls)

        val missingSeq = listOf("PENDING", "MISSING")
        var missingCalls = 0
        val missingError = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                UniversalImportWebActivity.pollExtractionResult(maxAttempts = 10, pollDelayMs = 0L) {
                    missingSeq.getOrNull(missingCalls++)
                }
            }
        }
        assertTrue(missingError.message.orEmpty().contains("页面已跳转或刷新"))

        val timeoutError = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                UniversalImportWebActivity.pollExtractionResult(maxAttempts = 3, pollDelayMs = 0L) {
                    "PENDING"
                }
            }
        }
        assertTrue(timeoutError.message.orEmpty().contains("课表识别超时"))

        var pausedChecks = 0
        val pausedRes = UniversalImportWebActivity.pollExtractionResult(
            maxAttempts = 2,
            pollDelayMs = 0L,
            isPaused = { pausedChecks < 4 }
        ) {
            pausedChecks++
            if (pausedChecks >= 5) "{\"status\":\"ok\"}" else "PENDING"
        }
        assertEquals("{\"status\":\"ok\"}", pausedRes)
        assertEquals(5, pausedChecks)
    }
}
