package com.xatune.app

import com.xatune.app.data.UniversalImportCatalog
import com.xatune.app.model.*
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.net.URI
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory

class UniversalImportFlowTest {
    private fun locateFile(relativeFromApp: String): File {
        val candidates = listOf(
            File(relativeFromApp),
            File("app/$relativeFromApp")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate $relativeFromApp from ${File(".").absolutePath}")
    }

    @Test
    fun networkSecurityConfigCoversBuiltinHttpPortalsWhileKeepingXatuAndBaseRestricted() {
        val xmlFile = locateFile("src/main/res/xml/network_security_config.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        doc.documentElement.normalize()

        val baseConfigs = doc.getElementsByTagName("base-config")
        assertEquals(1, baseConfigs.length)
        val base = baseConfigs.item(0) as Element
        assertEquals("false", base.getAttribute("cleartextTrafficPermitted"))

        val permittedDomains = mutableListOf<Pair<String, Boolean>>()
        val deniedDomains = mutableListOf<Pair<String, Boolean>>()
        val configs = doc.getElementsByTagName("domain-config")
        for (i in 0 until configs.length) {
            val cfg = configs.item(i) as Element
            val permitted = cfg.getAttribute("cleartextTrafficPermitted") == "true"
            val domains = cfg.getElementsByTagName("domain")
            for (j in 0 until domains.length) {
                val d = domains.item(j) as Element
                val host = d.textContent.trim()
                val includeSub = d.getAttribute("includeSubdomains") == "true"
                if (permitted) permittedDomains += host to includeSub
                else deniedDomains += host to includeSub
            }
        }

        // XATU subdomains remain restricted except exact allowed hosts
        assertTrue(deniedDomains.any { it.first == "xatu.edu.cn" && it.second })
        assertTrue(permittedDomains.any { it.first == "jwgl2018.xatu.edu.cn" && !it.second })
        assertTrue(permittedDomains.any { it.first == "self.xatu.edu.cn" && !it.second })
        assertTrue(permittedDomains.any { it.first == "jfpay.xatu.edu.cn" && !it.second })
        assertFalse(permittedDomains.any { it.first == "authserver.xatu.edu.cn" })
        assertFalse(permittedDomains.any { it.first == "example.com" })

        // Every bundled HTTP university portal host is covered
        val index = UniversalImportCatalog.loadIndex(locateFile("src/main/assets/universal/school-index.json.zlib").readBytes())
        val httpHosts = index.schools
            .flatMap { it.adapters }
            .mapNotNull { adapter ->
                if (adapter.url.startsWith("http://", ignoreCase = true)) {
                    runCatching { URI(adapter.url).host?.lowercase() }.getOrNull()
                } else null
            }
            .distinct()

        assertTrue(httpHosts.isNotEmpty())
        httpHosts.forEach { host ->
            val covered = permittedDomains.any { (domain, includeSub) ->
                host == domain || (includeSub && host.endsWith(".$domain"))
            }
            assertTrue("HTTP host $host must be covered in network_security_config.xml", covered)
        }
    }

    @Test
    fun importFlowHandlesOverwriteNewSemesterAndLastUsedSchoolPinning() {
        val index = UniversalImportCatalog.loadIndex(locateFile("src/main/assets/universal/school-index.json.zlib").readBytes())
        val sampleSchool = index.schools.first()
        val pinned = UniversalImportCatalog.resolveLastUsedSchool(
            schools = index.schools,
            lastSchoolId = sampleSchool.id,
            fallbackSchoolName = null
        )
        assertEquals(sampleSchool.id, pinned?.id)

        val initial = StandaloneWorkspace.initial(LocalDate.of(2026, 9, 7))
        val firstSemId = initial.selectedSemesterId
        val importedCourses = listOf(Course("imp-1", "编译原理", "陈教授", "B302", 3, 1, listOf(1, 2, 3, 4)))
        val (overwritten, overwrittenId) = initial.withImport(
            schoolName = sampleSchool.name,
            semesterName = "2026秋",
            mode = StandaloneImportMode.OVERWRITE_CURRENT,
            weekOneMonday = LocalDate.of(2026, 9, 9),
            courses = importedCourses,
            periodSchedule = PeriodScheduleConfig.generated(10, 8 * 60 + 30, 45, 10)
        )
        assertEquals(firstSemId, overwrittenId)
        assertEquals(1, overwritten.semesters.size)
        assertEquals(sampleSchool.name, overwritten.schoolName)
        assertEquals(10, overwritten.periodSchedule.periodCount)
        assertFalse(overwritten.periodSchedule.allowsJiaoSanEarly)
        assertEquals("2026-09-07", overwritten.selectedSemester.weekOneMonday)

        val (added, secondId) = overwritten.withImport(
            schoolName = sampleSchool.name,
            semesterName = "2027春",
            mode = StandaloneImportMode.NEW_SEMESTER,
            weekOneMonday = LocalDate.of(2027, 2, 24),
            courses = importedCourses,
            periodSchedule = null
        )
        assertNotEquals(firstSemId, secondId)
        assertEquals(2, added.semesters.size)
        assertEquals(secondId, added.selectedSemesterId)
    }
}
