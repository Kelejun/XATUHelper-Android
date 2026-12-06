package com.xatune.app.model

import com.google.gson.GsonBuilder
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * 离线课表二维码编解码协议：
 * 紧凑 JSON -> Raw Deflate (RFC 1951) -> Base45 (RFC 9285) -> "XATUNE1:" 前缀
 * 所有输出字符均落在 QR Alphanumeric 字符集中，与 iOS 端字节级互通。
 */
object TimetableShareCodec {
    const val PREFIX = "XATUNE1:"
    const val CURRENT_VERSION = 2
    val SUPPORTED_VERSIONS: IntRange = 1..2
    const val RECOMMENDED_QR_MAX_CHARACTERS = 1400
    const val HARD_QR_MAX_CHARACTERS = 2200
    private const val MAX_DECOMPRESSED_BYTES = 256 * 1024

    private val gson = GsonBuilder().disableHtmlEscaping().create()

    data class Payload(
        val version: Int = CURRENT_VERSION,
        val memberId: String,
        val nickname: String,
        val semesterId: String,
        val semesterName: String,
        val mode: PeerShareMode,
        val courses: List<Course>,
        val weekOneMonday: String? = null,
        val schoolName: String? = null,
        val periodSchedule: PeriodScheduleConfig? = null
    )

    data class EncodedResult(
        val text: String,
        val compressedByteCount: Int,
        val blockCount: Int
    ) {
        val characterCount: Int get() = text.length
        val isDenseForQR: Boolean get() = characterCount > RECOMMENDED_QR_MAX_CHARACTERS
        val exceedsQRLimit: Boolean get() = characterCount > HARD_QR_MAX_CHARACTERS
    }

    enum class ShareError(val defaultMessage: String) {
        NOT_XATUNE_CODE("这不是 XATune 课表二维码"),
        UNSUPPORTED_VERSION("暂不支持该课表二维码版本，请更新应用后重试"),
        INVALID_ENCODING("二维码内容格式无效"),
        DECOMPRESSION_FAILED("二维码数据解压失败"),
        CORRUPTED_PAYLOAD("课表数据不完整或已损坏"),
        EMPTY_SCHEDULE("当前学期暂无可分享的课程"),
        PAYLOAD_TOO_LARGE("课表内容较多，请关闭部分共享项后再生成二维码")
    }

    class ShareException(
        val error: ShareError,
        val unsupportedVersion: Int? = null
    ) : Exception(
        if (error == ShareError.UNSUPPORTED_VERSION && unsupportedVersion != null) {
            "暂不支持该课表二维码版本（v$unsupportedVersion），请更新应用后重试"
        } else {
            error.defaultMessage
        }
    )

    data class ShareContentOptions(
        val includeCourseName: Boolean = true,
        val includeRoom: Boolean = true,
        val includeTeacher: Boolean = true
    ) {
        val isBusyOnly: Boolean get() = !includeCourseName && !includeRoom && !includeTeacher
        val isFull: Boolean get() = includeCourseName && includeRoom && includeTeacher

        val summaryLabel: String
            get() {
                if (isBusyOnly) return "仅忙闲"
                if (isFull) return "完整课表"
                val parts = buildList {
                    if (includeCourseName) add("课程名")
                    if (includeRoom) add("教室")
                    if (includeTeacher) add("教师")
                }
                return "含" + parts.joinToString("·")
            }

        companion object {
            val FULL = ShareContentOptions(true, true, true)
            val BUSY_ONLY = ShareContentOptions(false, false, false)
        }
    }

    /** 保留在 model 包下，确保 ProGuard 规则保留所有 JSON 键名 */
    data class WireEnvelope(
        val v: Int? = null,
        val id: String? = null,
        val n: String? = null,
        val sid: String? = null,
        val sn: String? = null,
        val m: Int? = null,
        val c: List<List<String>>? = null,
        val b: List<List<Int>>? = null,
        val w: String? = null,
        val sc: String? = null,
        val ts: List<List<String>>? = null
    )

    private data class CourseMetaKey(val name: String, val teacher: String, val room: String)

    fun encode(
        memberId: String,
        nickname: String,
        semesterId: String,
        semesterName: String,
        courses: List<Course>,
        options: ShareContentOptions = ShareContentOptions.FULL,
        excludeHiddenCourses: Boolean = true,
        weekOneMonday: String? = null,
        schoolName: String? = null,
        periodSchedule: PeriodScheduleConfig? = null
    ): EncodedResult {
        val filtered = courses.filter { item ->
            if (excludeHiddenCourses && (item.isRemote || item.isPlaceholder)) return@filter false
            item.day in 1..7 && item.period in 1..PeriodScheduleConfig.MAX_PERIOD_COUNT
        }
        if (filtered.isEmpty()) throw ShareException(ShareError.EMPTY_SCHEDULE)

        val cleanNickname = sanitizeText(nickname, 24).ifEmpty { "同学" }
        val cleanMemberId = sanitizeMemberId(memberId)
        val cleanSemesterId = sanitizeText(semesterId, 32)
        val cleanSemesterName = sanitizeText(semesterName, 40)
        val normalizedWeekOneMonday = PeerTimetable.normalizeWeekOneMonday(weekOneMonday)
        val cleanSchoolName = schoolName?.let { sanitizeText(it, 24).ifEmpty { null } }
        val encodedTimeSlots = encodePeriodSchedule(periodSchedule)

        val envelope: WireEnvelope = if (options.isBusyOnly) {
            val wireBlocks = mutableListOf<List<Int>>()
            val maxPeriod = PeriodScheduleConfig.MAX_PERIOD_COUNT
            for (day in 1..7) {
                val periodMasks = IntArray(maxPeriod + 1)
                for (item in filtered) {
                    if (item.day == day) {
                        periodMasks[item.period] = periodMasks[item.period] or weeksBitmask(item.weeks)
                    }
                }
                var period = 1
                while (period <= maxPeriod) {
                    val mask = periodMasks[period]
                    if (mask == 0) {
                        period++
                        continue
                    }
                    var end = period
                    while (end + 1 <= maxPeriod && periodMasks[end + 1] == mask) {
                        end++
                    }
                    wireBlocks.add(listOf(day, period, end, mask))
                    period = end + 1
                }
            }
            if (wireBlocks.isEmpty()) throw ShareException(ShareError.EMPTY_SCHEDULE)
            WireEnvelope(
                v = CURRENT_VERSION,
                id = cleanMemberId,
                n = cleanNickname,
                sid = cleanSemesterId,
                sn = cleanSemesterName,
                m = PeerShareMode.BUSY_ONLY.rawValue,
                c = null,
                b = wireBlocks,
                w = normalizedWeekOneMonday,
                sc = cleanSchoolName,
                ts = encodedTimeSlots
            )
        } else {
            val blocks = courseBlocksFrom(filtered)
            val dictIndex = linkedMapOf<CourseMetaKey, Int>()
            val dict = mutableListOf<List<String>>()
            val wireBlocks = ArrayList<List<Int>>(blocks.size)

            for (block in blocks) {
                val mask = weeksBitmask(block.weeks)
                if (mask == 0) continue
                val meta = CourseMetaKey(
                    name = if (options.includeCourseName) sanitizeText(block.name, 40) else "",
                    teacher = if (options.includeTeacher) sanitizeText(block.teacher, 20) else "",
                    room = if (options.includeRoom) sanitizeText(block.shortRoom, 24) else ""
                )
                val index = dictIndex.getOrPut(meta) {
                    dict.add(listOf(meta.name, meta.teacher, meta.room))
                    dict.lastIndex
                }
                wireBlocks.add(listOf(index, block.day, block.start, block.end, mask))
            }
            if (wireBlocks.isEmpty()) throw ShareException(ShareError.EMPTY_SCHEDULE)
            WireEnvelope(
                v = CURRENT_VERSION,
                id = cleanMemberId,
                n = cleanNickname,
                sid = cleanSemesterId,
                sn = cleanSemesterName,
                m = PeerShareMode.FULL.rawValue,
                c = dict,
                b = wireBlocks,
                w = normalizedWeekOneMonday,
                sc = cleanSchoolName,
                ts = encodedTimeSlots
            )
        }

        val jsonBytes = gson.toJson(envelope).toByteArray(Charsets.UTF_8)
        val compressed = rawDeflate(jsonBytes)
        val text = PREFIX + Base45.encode(compressed)
        if (text.length > HARD_QR_MAX_CHARACTERS) {
            throw ShareException(ShareError.PAYLOAD_TOO_LARGE)
        }
        return EncodedResult(
            text = text,
            compressedByteCount = compressed.size,
            blockCount = envelope.b.orEmpty().size
        )
    }

    fun encode(
        memberId: String,
        nickname: String,
        semesterId: String,
        semesterName: String,
        courses: List<Course>,
        mode: PeerShareMode,
        includeTeachers: Boolean = true,
        excludeHiddenCourses: Boolean = true,
        weekOneMonday: String? = null,
        schoolName: String? = null,
        periodSchedule: PeriodScheduleConfig? = null
    ): EncodedResult {
        val options = if (mode == PeerShareMode.BUSY_ONLY) {
            ShareContentOptions.BUSY_ONLY
        } else {
            ShareContentOptions(includeCourseName = true, includeRoom = true, includeTeacher = includeTeachers)
        }
        return encode(
            memberId = memberId,
            nickname = nickname,
            semesterId = semesterId,
            semesterName = semesterName,
            courses = courses,
            options = options,
            excludeHiddenCourses = excludeHiddenCourses,
            weekOneMonday = weekOneMonday,
            schoolName = schoolName,
            periodSchedule = periodSchedule
        )
    }

    fun decode(rawString: String): Payload {
        val trimmed = rawString.trim()
        if (!trimmed.startsWith(PREFIX)) throw ShareException(ShareError.NOT_XATUNE_CODE)
        val body = trimmed.removePrefix(PREFIX)
        if (body.isEmpty()) throw ShareException(ShareError.INVALID_ENCODING)
        val compressed = Base45.decode(body) ?: throw ShareException(ShareError.INVALID_ENCODING)
        val jsonBytes = rawInflate(compressed) ?: throw ShareException(ShareError.DECOMPRESSION_FAILED)
        val envelope = runCatching {
            gson.fromJson(String(jsonBytes, Charsets.UTF_8), WireEnvelope::class.java)
        }.getOrNull() ?: throw ShareException(ShareError.CORRUPTED_PAYLOAD)

        val version = envelope.v ?: throw ShareException(ShareError.CORRUPTED_PAYLOAD)
        if (version !in SUPPORTED_VERSIONS) throw ShareException(ShareError.UNSUPPORTED_VERSION, unsupportedVersion = version)
        val rawMode = envelope.m ?: throw ShareException(ShareError.CORRUPTED_PAYLOAD)
        val mode = PeerShareMode.fromRaw(rawMode) ?: throw ShareException(ShareError.CORRUPTED_PAYLOAD)
        val wireBlocks = envelope.b ?: throw ShareException(ShareError.CORRUPTED_PAYLOAD)

        val cleanMemberId = sanitizeMemberId(envelope.id.orEmpty())
        val cleanNickname = sanitizeText(envelope.n.orEmpty(), 24)
        val cleanSemesterId = sanitizeText(envelope.sid.orEmpty(), 32)
        val cleanSemesterName = sanitizeText(envelope.sn.orEmpty(), 40)
        if (cleanSemesterId.isEmpty()) throw ShareException(ShareError.CORRUPTED_PAYLOAD)

        val courses = mutableListOf<Course>()
        when (mode) {
            PeerShareMode.FULL -> {
                val dict = envelope.c
                if (dict.isNullOrEmpty()) throw ShareException(ShareError.CORRUPTED_PAYLOAD)
                wireBlocks.forEachIndexed { blockIndex, row ->
                    if (row.size != 5) throw ShareException(ShareError.CORRUPTED_PAYLOAD)
                    val courseIdx = row[0]
                    val day = row[1]
                    val start = row[2]
                    val end = row[3]
                    val rawMask = row[4]
                    if (courseIdx !in dict.indices || day !in 1..7 || start !in 1..PeriodScheduleConfig.MAX_PERIOD_COUNT || end !in start..PeriodScheduleConfig.MAX_PERIOD_COUNT || rawMask <= 0) {
                        throw ShareException(ShareError.CORRUPTED_PAYLOAD)
                    }
                    val meta = dict[courseIdx]
                    if (meta.isEmpty()) throw ShareException(ShareError.CORRUPTED_PAYLOAD)
                    val name = sanitizeText(meta[0], 40)
                    val teacher = if (meta.size > 1) sanitizeText(meta[1], 20) else ""
                    val room = if (meta.size > 2) sanitizeText(meta[2], 24) else ""
                    val weeks = weeksList(rawMask)
                    if (weeks.isEmpty()) return@forEachIndexed
                    val courseKey = "peer-$cleanMemberId-c$courseIdx"
                    for (period in start..end) {
                        courses.add(
                            Course(
                                key = courseKey,
                                name = name.ifEmpty { "有课" },
                                teacher = teacher,
                                room = room,
                                day = day,
                                period = period,
                                weeks = weeks,
                                localId = "peer-$cleanMemberId-$blockIndex-$period",
                                isRemote = false,
                                isPlaceholder = false
                            )
                        )
                    }
                }
            }
            PeerShareMode.BUSY_ONLY -> {
                wireBlocks.forEachIndexed { blockIndex, row ->
                    if (row.size != 4) throw ShareException(ShareError.CORRUPTED_PAYLOAD)
                    val day = row[0]
                    val start = row[1]
                    val end = row[2]
                    val rawMask = row[3]
                    if (day !in 1..7 || start !in 1..PeriodScheduleConfig.MAX_PERIOD_COUNT || end !in start..PeriodScheduleConfig.MAX_PERIOD_COUNT || rawMask <= 0) {
                        throw ShareException(ShareError.CORRUPTED_PAYLOAD)
                    }
                    val weeks = weeksList(rawMask)
                    if (weeks.isEmpty()) return@forEachIndexed
                    val courseKey = "peer-$cleanMemberId-busy-$blockIndex"
                    for (period in start..end) {
                        courses.add(
                            Course(
                                key = courseKey,
                                name = "有课",
                                teacher = "",
                                room = "",
                                day = day,
                                period = period,
                                weeks = weeks,
                                localId = "peer-$cleanMemberId-b$blockIndex-$period",
                                isRemote = false,
                                isPlaceholder = false
                            )
                        )
                    }
                }
            }
        }

        if (courses.isEmpty()) throw ShareException(ShareError.EMPTY_SCHEDULE)
        val decodedWeekOneMonday = PeerTimetable.normalizeWeekOneMonday(envelope.w)
        val decodedSchoolName = envelope.sc?.let { sanitizeText(it, 24).ifEmpty { null } }
        val decodedPeriodSchedule = decodePeriodSchedule(envelope.ts, decodedSchoolName)
        return Payload(
            version = version,
            memberId = cleanMemberId,
            nickname = cleanNickname.ifEmpty { "同学" },
            semesterId = cleanSemesterId,
            semesterName = cleanSemesterName.ifEmpty { cleanSemesterId },
            mode = mode,
            courses = courses,
            weekOneMonday = decodedWeekOneMonday,
            schoolName = decodedSchoolName,
            periodSchedule = decodedPeriodSchedule
        )
    }

    private fun encodePeriodSchedule(config: PeriodScheduleConfig?): List<List<String>>? {
        if (config == null) return null
        val sorted = config.slots.sortedBy { it.period }
        if (sorted.size !in PeriodScheduleConfig.MIN_PERIOD_COUNT..PeriodScheduleConfig.MAX_PERIOD_COUNT) {
            return null
        }
        val rows = ArrayList<List<String>>(sorted.size)
        for (slot in sorted) {
            val startMin = PeriodScheduleConfig.parseMinutes(slot.start) ?: return null
            val endMin = PeriodScheduleConfig.parseMinutes(slot.end) ?: return null
            if (endMin <= startMin) return null
            rows.add(
                listOf(
                    PeriodScheduleConfig.formatMinutes(startMin),
                    PeriodScheduleConfig.formatMinutes(endMin)
                )
            )
        }
        return rows
    }

    private fun decodePeriodSchedule(raw: List<List<String>>?, schoolName: String?): PeriodScheduleConfig? {
        if (raw == null || raw.size !in PeriodScheduleConfig.MIN_PERIOD_COUNT..PeriodScheduleConfig.MAX_PERIOD_COUNT) {
            return null
        }
        val slots = ArrayList<PeriodSlot>(raw.size)
        raw.forEachIndexed { index, row ->
            if (row.size != 2) return null
            val startMin = PeriodScheduleConfig.parseMinutes(row[0]) ?: return null
            val endMin = PeriodScheduleConfig.parseMinutes(row[1]) ?: return null
            if (endMin <= startMin) return null
            slots.add(
                PeriodSlot(
                    period = index + 1,
                    start = PeriodScheduleConfig.formatMinutes(startMin),
                    end = PeriodScheduleConfig.formatMinutes(endMin)
                )
            )
        }
        return PeriodScheduleConfig(
            slots = slots,
            allowsJiaoSanEarly = schoolName == "西安工业大学"
        )
    }

    fun weeksBitmask(weeks: List<Int>): Int {
        var mask = 0
        for (week in weeks) {
            if (week in 1..30) {
                mask = mask or (1 shl (week - 1))
            }
        }
        return mask
    }

    fun weeksList(mask: Int): List<Int> {
        val result = mutableListOf<Int>()
        for (week in 1..30) {
            if ((mask and (1 shl (week - 1))) != 0) {
                result.add(week)
            }
        }
        return result
    }

    private fun sanitizeText(text: String, maxLength: Int): String {
        val trimmed = text.trim()
        return if (trimmed.length <= maxLength) trimmed else trimmed.take(maxLength)
    }

    private fun sanitizeMemberId(raw: String): String {
        val cleaned = raw.filter { it.code < 128 && (it.isLetterOrDigit() || it == '-' || it == '_') }.take(16)
        return cleaned.ifEmpty { UUID.randomUUID().toString().replace("-", "").take(8).lowercase() }
    }

    /** Raw Deflate (RFC 1951)，与 iOS COMPRESSION_ZLIB raw deflate 字节级兼容 */
    fun rawDeflate(input: ByteArray): ByteArray {
        if (input.isEmpty()) return ByteArray(0)
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(maxOf(input.size, 64))
            val buffer = ByteArray(4096)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                if (count > 0) {
                    out.write(buffer, 0, count)
                } else if (deflater.needsInput()) {
                    break
                }
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    /** Raw Inflate (RFC 1951)，与 iOS COMPRESSION_ZLIB raw inflate 字节级兼容 */
    fun rawInflate(input: ByteArray): ByteArray? {
        if (input.isEmpty()) return null
        val inflater = Inflater(true)
        return try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream(minOf(input.size * 3, 4096))
            val buffer = ByteArray(4096)
            var total = 0
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count > 0) {
                    total += count
                    if (total > MAX_DECOMPRESSED_BYTES) return null
                    out.write(buffer, 0, count)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    return null
                }
            }
            out.toByteArray()
        } catch (_: DataFormatException) {
            null
        } finally {
            inflater.end()
        }
    }
}

/** RFC 9285 Base45 编解码，全部字符属于 QR Alphanumeric 集 */
object Base45 {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"
    private val decodeTable = IntArray(128) { -1 }.apply {
        for (index in ALPHABET.indices) {
            this[ALPHABET[index].code] = index
        }
    }

    fun encode(data: ByteArray): String {
        val out = StringBuilder((data.size / 2) * 3 + (data.size % 2) * 2)
        var index = 0
        while (index + 1 < data.size) {
            val value = ((data[index].toInt() and 0xFF) shl 8) or (data[index + 1].toInt() and 0xFF)
            val c = value % 45
            val rest = value / 45
            val d = rest % 45
            val e = rest / 45
            out.append(ALPHABET[c])
            out.append(ALPHABET[d])
            out.append(ALPHABET[e])
            index += 2
        }
        if (index < data.size) {
            val value = data[index].toInt() and 0xFF
            val c = value % 45
            val d = value / 45
            out.append(ALPHABET[c])
            out.append(ALPHABET[d])
        }
        return out.toString()
    }

    fun decode(string: String): ByteArray? {
        if (string.length % 3 == 1) return null
        val out = ByteArrayOutputStream((string.length / 3) * 2 + if (string.length % 3 == 2) 1 else 0)

        fun valueOf(ch: Char): Int {
            val code = ch.code
            if (code >= 128) return -1
            return decodeTable[code]
        }

        var index = 0
        while (index + 2 < string.length) {
            val c = valueOf(string[index])
            val d = valueOf(string[index + 1])
            val e = valueOf(string[index + 2])
            if (c < 0 || d < 0 || e < 0) return null
            val combined = c + d * 45 + e * 45 * 45
            if (combined > 0xFFFF) return null
            out.write((combined ushr 8) and 0xFF)
            out.write(combined and 0xFF)
            index += 3
        }
        if (index + 1 < string.length) {
            val c = valueOf(string[index])
            val d = valueOf(string[index + 1])
            if (c < 0 || d < 0) return null
            val combined = c + d * 45
            if (combined > 0xFF) return null
            out.write(combined)
        }
        return out.toByteArray()
    }
}
