package com.xatune.app

import com.google.gson.Gson
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.xatune.app.data.PeerTimetableStore
import com.xatune.app.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

class PeerTimetableTest {
    private fun makeCourse(
        id: String,
        key: String,
        name: String,
        teacher: String = "张老师",
        room: String = "教1-201(120人)",
        day: Int,
        periods: List<Int>,
        weeks: List<Int>,
        isRemote: Boolean = false,
        isPlaceholder: Boolean = false
    ): List<Course> = periods.map { period ->
        Course(
            key = key,
            name = name,
            teacher = teacher,
            room = room,
            day = day,
            period = period,
            weeks = weeks,
            localId = "$id-$period",
            isRemote = isRemote,
            isPlaceholder = isPlaceholder
        )
    }

    @Test
    fun base45MatchesRfc9285VectorsAndRejectsInvalidInputs() {
        assertEquals("BB8", Base45.encode("AB".toByteArray(Charsets.UTF_8)))
        assertEquals("%69 VD92EX0", Base45.encode("Hello!!".toByteArray(Charsets.UTF_8)))
        assertEquals("UJCLQE7W581", Base45.encode("base-45".toByteArray(Charsets.UTF_8)))
        assertEquals("ietf!", String(Base45.decode("QED8WEX0")!!, Charsets.UTF_8))
        assertNull(Base45.decode("A"))
        assertNull(Base45.decode("ZZZ"))
        assertNull(Base45.decode("abc"))
    }

    @Test
    fun shareCodecRoundTripsAllModesAndMatchesQrAlphanumericSet() {
        val courses =
            makeCourse("c1", "k1", "高等数学", "张老师", "教1-201(120人)", 1, listOf(1, 2), (1..16).toList()) +
                makeCourse("c2", "k1", "高等数学", "张老师", "教1-201(120人)", 3, listOf(3, 4), (1..16).toList()) +
                makeCourse("c3", "k2", "数据结构", "李老师", "教3-109", 2, listOf(5, 6), listOf(1, 3, 5, 7, 9)) +
                makeCourse("c4", "k3", "线上选修", "网课", "线上教室", 5, listOf(9, 10), listOf(1, 2), isRemote = true) +
                makeCourse("c5", "k4", "实践占位", "", "供选课参考", 6, listOf(1, 2), listOf(1), isPlaceholder = true)

        val encodedFull = TimetableShareCodec.encode(
            memberId = "ab12cd34",
            nickname = "小明",
            semesterId = "2026-2027-1",
            semesterName = "2026-2027学年1学期",
            courses = courses,
            mode = PeerShareMode.FULL,
            includeTeachers = true
        )

        val qrAlphanumeric = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:".toSet()
        assertTrue(encodedFull.text.startsWith(TimetableShareCodec.PREFIX))
        assertTrue(encodedFull.text.all { it in qrAlphanumeric })
        assertFalse(encodedFull.isDenseForQR)

        val decodedFull = TimetableShareCodec.decode(encodedFull.text)
        assertEquals("ab12cd34", decodedFull.memberId)
        assertEquals("小明", decodedFull.nickname)
        assertEquals("2026-2027-1", decodedFull.semesterId)
        assertEquals(PeerShareMode.FULL, decodedFull.mode)
        val decodedBlocks = courseBlocksFrom(decodedFull.courses)
        assertEquals(3, decodedBlocks.size)
        val mathBlock = decodedBlocks.first { it.day == 1 && it.start == 1 }
        assertEquals("教1-201", mathBlock.room)
        assertEquals("张老师", mathBlock.teacher)
        assertEquals((1..16).toList(), mathBlock.weeks)

        // 仅共享教室
        val encodedRoomOnly = TimetableShareCodec.encode(
            memberId = "ab12cd34",
            nickname = "小明",
            semesterId = "2026-2027-1",
            semesterName = "2026-2027学年1学期",
            courses = courses,
            options = TimetableShareCodec.ShareContentOptions(includeCourseName = false, includeRoom = true, includeTeacher = false)
        )
        val decodedRoomOnly = TimetableShareCodec.decode(encodedRoomOnly.text)
        assertEquals(PeerShareMode.FULL, decodedRoomOnly.mode)
        assertTrue(decodedRoomOnly.courses.all { it.name == "有课" && it.teacher.isEmpty() && it.room.isNotEmpty() })
        assertEquals("含教室", PeerTimetable.describeContent(decodedRoomOnly.mode, decodedRoomOnly.courses))

        // 仅共享课程名和教室
        val encodedNoTeacher = TimetableShareCodec.encode(
            memberId = "ab12cd34",
            nickname = "小明",
            semesterId = "2026-2027-1",
            semesterName = "2026-2027学年1学期",
            courses = courses,
            options = TimetableShareCodec.ShareContentOptions(includeCourseName = true, includeRoom = true, includeTeacher = false)
        )
        val decodedNoTeacher = TimetableShareCodec.decode(encodedNoTeacher.text)
        assertTrue(decodedNoTeacher.courses.all { it.teacher.isEmpty() && it.room.isNotEmpty() && it.name != "有课" })

        // 三项全关自动切仅忙闲
        val encodedBusy = TimetableShareCodec.encode(
            memberId = "ab12cd34",
            nickname = "小明",
            semesterId = "2026-2027-1",
            semesterName = "2026-2027学年1学期",
            courses = courses,
            options = TimetableShareCodec.ShareContentOptions.BUSY_ONLY
        )
        assertTrue(encodedBusy.characterCount < encodedFull.characterCount)
        val decodedBusy = TimetableShareCodec.decode(encodedBusy.text)
        assertEquals(PeerShareMode.BUSY_ONLY, decodedBusy.mode)
        assertTrue(decodedBusy.courses.all { it.name == "有课" && it.room.isEmpty() && it.teacher.isEmpty() })
    }

    @Test
    fun shareCodecInteropsWithIosWireJsonAndZxingQrMatrix() {
        val iosJson = """{"v":1,"id":"ios12345","n":"小红","sid":"2026-2027-1","sn":"2026-2027学年1学期","m":0,"c":[["高等数学","王老师","教2-101"]],"b":[[0,1,1,2,3]]}"""
        val rawDeflated = TimetableShareCodec.rawDeflate(iosJson.toByteArray(Charsets.UTF_8))
        val wireText = TimetableShareCodec.PREFIX + Base45.encode(rawDeflated)

        // 通过 ZXing 编码为 QR 矩阵并反解，校验纯 Java 二维码编解码闭环
        val matrix = QRCodeWriter().encode(
            wireText,
            BarcodeFormat.QR_CODE,
            400,
            400,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 4)
        )
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val source = com.google.zxing.RGBLuminanceSource(w, h, pixels)
        val hardHints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true
        )
        val qrDecoded = com.google.zxing.multi.qrcode.QRCodeMultiReader()
            .decodeMultiple(BinaryBitmap(HybridBinarizer(source)), hardHints)
            .first().text
        assertEquals(wireText, qrDecoded)

        // 模拟 1080x1360 分享卡片（灰底 + 白卡 + 780x780 二维码）验证相册识图
        val cardW = 1080
        val cardH = 1360
        val cardPixels = IntArray(cardW * cardH) { 0xFFF5F7FA.toInt() }
        for (y in 64 until cardH - 64) {
            for (x in 64 until cardW - 64) {
                cardPixels[y * cardW + x] = 0xFFFFFFFF.toInt()
            }
        }
        val qrMatrix = QRCodeWriter().encode(
            wireText,
            BarcodeFormat.QR_CODE,
            780,
            780,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 4)
        )
        val qrLeft = (cardW - qrMatrix.width) / 2
        val qrTop = 278
        for (y in 0 until qrMatrix.height) {
            for (x in 0 until qrMatrix.width) {
                if (qrMatrix.get(x, y)) {
                    cardPixels[(qrTop + y) * cardW + (qrLeft + x)] = 0xFF000000.toInt()
                }
            }
        }
        val cardSource = com.google.zxing.RGBLuminanceSource(cardW, cardH, cardPixels)
        val cardDecoded = com.google.zxing.multi.qrcode.QRCodeMultiReader()
            .decodeMultiple(BinaryBitmap(HybridBinarizer(cardSource)), hardHints)
            .first().text
        assertEquals(wireText, cardDecoded)

        val payload = TimetableShareCodec.decode(qrDecoded)
        assertEquals("ios12345", payload.memberId)
        assertEquals("小红", payload.nickname)
        val block = courseBlocksFrom(payload.courses).single()
        assertEquals("高等数学", block.name)
        assertEquals("王老师", block.teacher)
        assertEquals("教2-101", block.room)
        assertEquals(listOf(1, 2), block.weeks)
    }

    @Test
    fun shareCodecRejectsMalformedCodes() {
        val notXatune = assertThrows(TimetableShareCodec.ShareException::class.java) {
            TimetableShareCodec.decode("https://example.com/qr")
        }
        assertEquals(TimetableShareCodec.ShareError.NOT_XATUNE_CODE, notXatune.error)

        val invalidBase45 = assertThrows(TimetableShareCodec.ShareException::class.java) {
            TimetableShareCodec.decode("XATUNE1:!!!")
        }
        assertEquals(TimetableShareCodec.ShareError.INVALID_ENCODING, invalidBase45.error)

        val futureJson = """{"v":99,"id":"a","n":"b","sid":"s","sn":"s","m":1,"b":[[1,1,2,1]]}"""
        val futureCode = TimetableShareCodec.PREFIX + Base45.encode(TimetableShareCodec.rawDeflate(futureJson.toByteArray()))
        val unsupported = assertThrows(TimetableShareCodec.ShareException::class.java) {
            TimetableShareCodec.decode(futureCode)
        }
        assertEquals(TimetableShareCodec.ShareError.UNSUPPORTED_VERSION, unsupported.error)
        assertEquals(99, unsupported.unsupportedVersion)
    }

    @Test
    fun dualLayoutSplitsOverlappingClustersAndKeepsDisjointFullWidth() {
        val p1 = TimetableParticipant(
            id = TimetableMemberID.SELF_ID,
            name = "我",
            badge = "我",
            colorIndex = 0,
            isSelf = true,
            mode = PeerShareMode.FULL,
            blocks = courseBlocksFrom(
                makeCourse("a1", "k1", "高数", day = 1, periods = listOf(1, 2), weeks = listOf(1)) +
                    makeCourse("a2", "k2", "英语", day = 2, periods = listOf(3, 4), weeks = listOf(1))
            )
        )
        val p2 = TimetableParticipant(
            id = "peer-1",
            name = "小明",
            badge = "明",
            colorIndex = 1,
            isSelf = false,
            mode = PeerShareMode.FULL,
            blocks = courseBlocksFrom(
                makeCourse("b1", "k3", "物理", day = 1, periods = listOf(2, 3), weeks = listOf(1)) +
                    makeCourse("b2", "k4", "体育", day = 2, periods = listOf(5, 6), weeks = listOf(1))
            )
        )

        val items = MultiTimetablePlanner.dualLayoutItems(p1, p2, dayCount = 5)
        val mon1 = items.first { it.day == 1 && it.participant.id == TimetableMemberID.SELF_ID }
        val mon2 = items.first { it.day == 1 && it.participant.id == "peer-1" }
        assertEquals(2, mon1.columnCount)
        assertEquals(0, mon1.columnIndex)
        assertEquals(2, mon2.columnCount)
        assertEquals(1, mon2.columnIndex)

        val tue1 = items.first { it.day == 2 && it.participant.id == TimetableMemberID.SELF_ID }
        val tue2 = items.first { it.day == 2 && it.participant.id == "peer-1" }
        assertEquals(1, tue1.columnCount)
        assertEquals(1, tue2.columnCount)
    }

    @Test
    fun groupRunsAndCommonFreeSlotsMergeContiguousPeriods() {
        val p1 = TimetableParticipant(
            TimetableMemberID.SELF_ID, "我", "我", 0, true, PeerShareMode.FULL,
            courseBlocksFrom(makeCourse("g1", "k1", "高数", day = 1, periods = listOf(1, 2), weeks = listOf(1)))
        )
        val p2 = TimetableParticipant(
            "p2", "小明", "明", 1, false, PeerShareMode.FULL,
            courseBlocksFrom(makeCourse("g2", "k2", "大物", day = 1, periods = listOf(1, 2), weeks = listOf(1)))
        )
        val p3 = TimetableParticipant(
            "p3", "小红", "红", 2, false, PeerShareMode.BUSY_ONLY,
            courseBlocksFrom(makeCourse("g3", "k3", "有课", day = 1, periods = listOf(5, 6), weeks = listOf(1)))
        )

        val runs = MultiTimetablePlanner.groupGridRuns(listOf(p1, p2, p3), dayCount = 1, periodCount = 8)
        assertEquals(4, runs.size)
        assertEquals(1 to 2, runs[0].startPeriod to runs[0].endPeriod)
        assertEquals(2, runs[0].busyEntries.size)
        assertTrue(runs[1].isAllFree)
        assertEquals(3 to 4, runs[1].startPeriod to runs[1].endPeriod)
        assertEquals(1, runs[2].busyEntries.size)
        assertTrue(runs[3].isAllFree)

        val freeSlots = MultiTimetablePlanner.commonFreeSlots(listOf(p1, p2, p3), dayCount = 1, periodCount = 8)
        assertEquals(2, freeSlots.size)
        assertEquals("第 3-4 节", freeSlots[0].periodText)
        assertEquals("第 7-8 节", freeSlots[1].periodText)

        val summary = MultiTimetablePlanner.formatCommonFreeSummary(
            week = 5,
            semesterName = "2026-2027学年1学期",
            participantNames = listOf("我", "小明", "小红"),
            slots = freeSlots
        )
        assertTrue(summary.contains("周一：第 3-4 节、第 7-8 节"))
    }

    @Test
    fun manualExternalPeerCrudWeekOffsetAndConflictDetection() {
        var external = PeerTimetable(
            id = "manual-11223344",
            nickname = "小李",
            semesterId = "2026-2027-1",
            semesterName = "2026-2027学年1学期",
            mode = PeerShareMode.FULL,
            colorIndex = 3,
            importedAt = 1000L,
            courses = emptyList(),
            isManual = true,
            schoolName = "外校大学",
            weekOffset = 1
        )
        assertTrue(external.isManualPeer)
        external = external.withAddedManualCourse("线性代数", "赵老师", "A楼-301", 1, 1, 2, listOf(2, 3, 4))
        external = external.withAddedManualCourse("线性代数", "赵老师", "A楼-301", 3, 3, 4, listOf(2, 3, 4))
        assertEquals(2, external.allCourseBlocks.size)
        assertEquals(1, external.courses.map { it.key }.toSet().size)

        // 外校早开学 1 周（weekOffset = +1）：查看本校第 1 周应展示对方第 2 周课程
        assertEquals(2, external.blocksInWeek(1).size)
        assertTrue(external.blocksInWeek(4).isEmpty())

        // 冲突检测
        val conflicts = external.conflictingBlocks(day = 1, startPeriod = 2, endPeriod = 3, weeks = listOf(3))
        assertEquals(1, conflicts.size)
        assertEquals("线性代数", conflicts.first().name)

        // 更新替换
        val monBlock = external.allCourseBlocks.first { it.day == 1 }
        external = external.withUpdatedManualCourse(monBlock.occurrenceIds, "概率论", "孙老师", "B楼-102", 2, 5, 6, listOf(5, 6))
        val week4Blocks = external.blocksInWeek(4)
        assertEquals(1, week4Blocks.size)
        assertEquals("概率论", week4Blocks.first().name)

        // 删除
        val updatedBlock = external.allCourseBlocks.first { it.name == "概率论" }
        external = external.withRemovedManualCourse(updatedBlock.occurrenceIds)
        assertEquals(1, external.allCourseBlocks.size)
        assertEquals(3, external.allCourseBlocks.first().day)
    }

    @Test
    fun peerStoreIsolatesByAccountAndSemesterAndPersistsIdentity() {
        val dir = Files.createTempDirectory("peer-store-test").toFile()
        try {
            val map = linkedMapOf<String, String>()
            val store = PeerTimetableStore(
                file = File(dir, "peer_timetables.json"),
                identityStore = object : PeerTimetableStore.IdentityStore {
                    override fun getString(key: String): String? = map[key]
                    override fun putString(key: String, value: String) { map[key] = value }
                }
            )

            val p1 = PeerTimetable("id1", "小明", "2026-1", "2026-1", PeerShareMode.FULL, 1, 100L, emptyList())
            val p2 = PeerTimetable("id2", "小红", "2026-2", "2026-2", PeerShareMode.BUSY_ONLY, 2, 200L, emptyList())
            store.upsert(p1, "accA")
            store.upsert(p2, "accA")

            assertEquals(listOf("小明"), store.peers("accA", "2026-1").map { it.nickname })
            assertEquals(listOf("小红"), store.peers("accA", "2026-2").map { it.nickname })
            assertTrue(store.peers("accB", "2026-1").isEmpty())

            // 同 ID 覆盖更新
            store.upsert(p1.copy(nickname = "大明"), "accA")
            assertEquals(listOf("大明"), store.peers("accA", "2026-1").map { it.nickname })

            // 删除
            store.delete("id1", "accA", "2026-1")
            assertTrue(store.peers("accA", "2026-1").isEmpty())
            assertEquals(1, store.peers("accA", "2026-2").size)

            // 稳定 8 位随机分享 ID
            val m1 = store.memberId("accA")
            assertEquals(8, m1.length)
            assertEquals(m1, store.memberId("accA"))
            assertNotEquals(m1, store.memberId("accB"))
            store.saveNickname("accA", "  阿哲  ")
            assertEquals("阿哲", store.nickname("accA"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun manualCourseSupportsDiscreteWeekListAndLegacyJson() {
        val monday = LocalDate.of(2026, 9, 7)
        val base = Timetable("a", Semester("s", "学期"), TableKind.STUDENT, emptyList(), 12, monday.toString(), 1L)
        val discrete = ManualCourse("离散实验", "刘老师", "实验楼", listOf(2), 5, 6, firstWeek = 1, lastWeek = 15, weekList = listOf(1, 3, 5, 10, 15))
        val edit = TimetableEdit(kind = EditKind.ADD, added = discrete)
        val encoded = Gson().toJson(edit)
        val decoded = Gson().fromJson(encoded, TimetableEdit::class.java)
        val result = editTimetable(base, listOf(decoded)).table
        assertEquals(listOf(1, 3, 5, 10, 15), result.courses.first().weeks)

        val legacy = Gson().fromJson("""{"name":"旧课","teacher":"","room":"","days":[1],"start":1,"end":2,"firstWeek":2,"lastWeek":4}""", ManualCourse::class.java)
        assertNull(legacy.weekList)
        assertEquals(listOf(2, 3, 4), legacy.weeks(1, monday))
    }

    @Test
    fun shareCodecEncodesWeekOneMondaySchoolNameAndInteropsWithIos() {
        val extCourses = makeCourse("p15", "kp15", "晚间实验", "陈老师", "实验楼402", 4, listOf(13, 14, 15, 16), listOf(1, 2, 3))
        val customSchedule = PeriodScheduleConfig.standaloneDefault.resized(16)
        val encoded = TimetableShareCodec.encode(
            memberId = "ext12345",
            nickname = "松田同学",
            semesterId = "2026-2027-1",
            semesterName = "2026-2027-1",
            courses = extCourses,
            options = TimetableShareCodec.ShareContentOptions.FULL,
            weekOneMonday = "2026-09-02",
            schoolName = "  广州松田职业学院  ",
            periodSchedule = customSchedule
        )
        val decoded = TimetableShareCodec.decode(encoded.text)
        assertEquals(2, decoded.version)
        assertEquals("2026-08-31", decoded.weekOneMonday)
        assertEquals("广州松田职业学院", decoded.schoolName)
        assertEquals(16, decoded.periodSchedule?.periodCount)
        assertEquals("08:00", decoded.periodSchedule?.slots?.firstOrNull()?.start)
        assertEquals(false, decoded.periodSchedule?.allowsJiaoSanEarly)
        val block = courseBlocksFrom(decoded.courses).single()
        assertEquals(13, block.start)
        assertEquals(16, block.end)

        // 本校也统一生成 v2 且携带校名、开学周一与作息时间
        val xatuEncoded = TimetableShareCodec.encode(
            memberId = "xatu0001",
            nickname = "本校同学",
            semesterId = "2026-2027-1",
            semesterName = "2026-2027-1",
            courses = makeCourse("x1", "kx1", "高等数学", "张老师", "教3-201", 1, listOf(1, 2), listOf(1, 2, 3)),
            options = TimetableShareCodec.ShareContentOptions.FULL,
            weekOneMonday = "2026-08-31",
            schoolName = "西安工业大学",
            periodSchedule = PeriodScheduleConfig.xatuDefault
        )
        val xatuDecoded = TimetableShareCodec.decode(xatuEncoded.text)
        assertEquals(2, xatuDecoded.version)
        assertEquals("西安工业大学", xatuDecoded.schoolName)
        assertEquals("2026-08-31", xatuDecoded.weekOneMonday)
        assertEquals(12, xatuDecoded.periodSchedule?.periodCount)
        assertEquals(true, xatuDecoded.periodSchedule?.allowsJiaoSanEarly)

        // iOS 导出的含 w / sc / ts 字段 v2 二维码 JSON 互通
        val iosWireJson = """{"v":2,"id":"ios999","n":"iOS同学","sid":"2026-2027-1","sn":"2026秋","m":0,"c":[["编译原理","张老师","A101"]],"b":[[0,2,13,16,7]],"w":"2026-08-31","sc":"广州松田职业学院","ts":[["08:00","08:45"],["08:55","09:40"],["10:00","10:45"],["10:55","11:40"],["14:00","14:45"],["14:55","15:40"]]}"""
        val iosCode = TimetableShareCodec.PREFIX + Base45.encode(TimetableShareCodec.rawDeflate(iosWireJson.toByteArray(Charsets.UTF_8)))
        val decodedIos = TimetableShareCodec.decode(iosCode)
        assertEquals(2, decodedIos.version)
        assertEquals("2026-08-31", decodedIos.weekOneMonday)
        assertEquals("广州松田职业学院", decodedIos.schoolName)
        assertEquals(6, decodedIos.periodSchedule?.periodCount)
        assertEquals(16, courseBlocksFrom(decodedIos.courses).single().end)

        // 旧版 v1 二维码不含 w / sc / ts 兼容
        val legacyJson = """{"v":1,"id":"legacy01","n":"旧版同学","sid":"2026-2027-1","sn":"2026秋","m":1,"b":[[1,1,2,3]]}"""
        val legacyCode = TimetableShareCodec.PREFIX + Base45.encode(TimetableShareCodec.rawDeflate(legacyJson.toByteArray(Charsets.UTF_8)))
        val decodedLegacy = TimetableShareCodec.decode(legacyCode)
        assertEquals(1, decodedLegacy.version)
        assertNull(decodedLegacy.weekOneMonday)
        assertNull(decodedLegacy.schoolName)
        assertNull(decodedLegacy.periodSchedule)

        // 未知更高版本 v3 拒绝并提示更新
        val futureJson = """{"v":3,"id":"future01","n":"未来同学","sid":"2026-2027-1","sn":"2026秋","m":1,"b":[[1,1,2,3]]}"""
        val futureCode = TimetableShareCodec.PREFIX + Base45.encode(TimetableShareCodec.rawDeflate(futureJson.toByteArray(Charsets.UTF_8)))
        val err = runCatching { TimetableShareCodec.decode(futureCode) }.exceptionOrNull() as? TimetableShareCodec.ShareException
        assertEquals(TimetableShareCodec.ShareError.UNSUPPORTED_VERSION, err?.error)
        assertEquals(3, err?.unsupportedVersion)

        // 周次自动对齐计算与边界
        assertEquals(0, PeerTimetable.alignedWeekOffset("2026-09-07", "2026-09-07"))
        assertEquals(1, PeerTimetable.alignedWeekOffset("2026-09-07", "2026-08-31"))
        assertEquals(-2, PeerTimetable.alignedWeekOffset("2026-09-07", "2026-09-21"))
        assertEquals(6, PeerTimetable.alignedWeekOffset("2026-09-07", "2026-07-27"))
        assertEquals(-6, PeerTimetable.alignedWeekOffset("2026-09-07", "2026-10-19"))
        assertNull(PeerTimetable.alignedWeekOffset("2026-09-07", "2026-07-20"))
        assertNull(PeerTimetable.alignedWeekOffset("2026-09-07", "invalid-date"))
    }
}
