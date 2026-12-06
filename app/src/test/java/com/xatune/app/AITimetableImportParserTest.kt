package com.xatune.app

import com.xatune.app.model.AITimetableImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AITimetableImportParserTest {
    @Test
    fun parsesPrimaryObjectWithMarkdownFenceAndTrailingCommas() {
        val raw = """
            好的，这是识别结果：
            ```json
            {
              "schema": "xatune-ai-v1",
              "school": "示例理工大学",
              "semester": "2026-2027学年第一学期",
              "weekOneMonday": "2026-09-02",
              "timeSlots": [
                {"period": 1, "start": "8:00", "end": "8:45"},
                {"period": 2, "start": "08:55", "end": "09:40"},
                {"period": 3, "start": "10:00", "end": "10:45"},
                {"period": 4, "start": "10:55", "end": "11:40"},
                {"period": 5, "start": "14:00", "end": "14:45"},
                {"period": 6, "start": "14:55", "end": "15:40"},
              ],
              "courses": [
                {"name": "高等数学(上)", "day": 1, "startPeriod": 1, "endPeriod": 2, "weeks": "1-8,10-16", "room": "教A101", "teacher": "张三"},
                {"name": "物理实验", "day": 2, "startPeriod": 5, "endPeriod": 6, "weeks": "1-6单", "room": "实验楼201"},
              ],
            }
            ```
        """.trimIndent()

        val parsed = AITimetableImport.parse(raw)
        assertEquals("示例理工大学", parsed.schoolName)
        assertEquals("2026-2027学年第一学期", parsed.result.semesterName)
        assertEquals("2026-08-31", parsed.result.weekOneMonday)
        assertEquals(6, parsed.result.toPeriodScheduleConfig()?.periodCount)
        assertEquals(2, parsed.result.courses.size)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16), parsed.result.courses[0].weeks)
        assertEquals(listOf(1, 3, 5), parsed.result.courses[1].weeks)
    }

    @Test
    fun parsesCompactArrayFallbackAndRejectsEmptyCourses() {
        val compact = """[{"n":"大学英语","d":3,"s":3,"e":4,"w":"2-6双","l":"B202","t":"李四"}]"""
        val parsed = AITimetableImport.parse(compact)
        assertNull(parsed.schoolName)
        assertEquals(1, parsed.result.courses.size)
        assertEquals(listOf(2, 4, 6), parsed.result.courses[0].weeks)

        val err = runCatching {
            AITimetableImport.parse("""{"schema":"xatune-ai-v1","courses":[]}""")
        }.exceptionOrNull() as? AITimetableImport.ParseException
        assertEquals(AITimetableImport.ParseError.EMPTY_COURSES, err?.error)
    }
}
