package com.example.personalassistant.feature.timetable.domain.ticktick

import com.example.personalassistant.feature.timetable.domain.model.TimeSlotSchedule
import com.example.personalassistant.feature.timetable.domain.model.WeeksRule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 滴答清单 JSON → 课程草稿的**解析器**
 *
 * ## 它是纯函数
 *
 * 输入一个 JSON 字符串 + 当前课时表 + 学期开始日期，输出一个 [TickTickImportPreview]。
 * 不碰数据库、不碰 Android API —— 所以能被 JVM 单元测试直接覆盖
 * （本文件配套的 `TickTickCourseParserTest` 就是干这个的）。
 *
 * ## 解析策略：**多路兜底**
 *
 * 滴答清单的导出格式没有公开规范，版本之间差异很大。
 * 与其赌某一版格式，不如**每一步都准备好几条路**，谁先命中用谁：
 *
 * | 要解析的东西 | 兜底顺序 |
 * |---|---|
 * | 上课星期 | 顶层 `rrule` 的 BYDAY → `repeatOption` 里的 rrule → `repeatOption` 里的 BYDAY 数组 → `repeatFlag="2"` 时取 `startDate` 的星期 |
 * | 开始 / 结束时间 | `startDate` / `dueDate` 的 `HH:mm`；没有结束时间就按 45 分钟算 |
 * | 第几节 | 用当前课时表（[TimeSlotSchedule]）把分钟数**反查**成节号；查不到就 0（按纯时间存） |
 * | 教师 / 地点 | 从正文（`content`）和描述（`desc`）里按「教室 / 教师」关键词行提取 |
 * | 上课周数 | `repeatTo` 减去学期开始日期 → 第几周到第几周 |
 *
 * ## 时区：不做换算
 *
 * 滴答清单导出时，时间**已经按用户当时的本地时间**写进了字符串里
 * （`2026-09-02T080000+0800` 里的 `080000` 就是用户看到的 8 点）。
 *
 * 所以这里**直接取字符串里的 HH:mm**，不做时区换算 ——
 * 换算反而会因为设备时区跟导出时区不一致而整体偏移几个小时。
 */
object TickTickCourseParser {

    /** 解析用的 Json：容忍未知字段、容忍 null 填默认值 */
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /** rrule 里的 `FREQ=xxx` */
    private val RRULE_FREQ = Regex("""FREQ\s*=\s*(\w+)""", RegexOption.IGNORE_CASE)

    /** rrule 里的 `BYDAY=MO,WE,FR` */
    private val RRULE_BY_DAY = Regex("""BYDAY\s*=\s*([A-Za-z,]+)""", RegexOption.IGNORE_CASE)

    /** 滴答清单的完整时间：`2026-09-02T080000+0800` / `2026-09-02T08:00:00` */
    private val TICKTICK_DATETIME =
        Regex("""^(\d{4})-(\d{2})-(\d{2})[T ](\d{1,2}):?(\d{2}):?(\d{2})?""")

    /** 滴答清单的纯日期：`2026-09-02` */
    private val TICKTICK_DATE = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")

    /** rrule / BYDAY 里的星期缩写 → 项目的星期几（1=周一 … 7=周日） */
    private val DAY_CODE_TO_NUMBER = mapOf(
        "MO" to 1,
        "TU" to 2,
        "WE" to 3,
        "TH" to 4,
        "FR" to 5,
        "SA" to 6,
        "SU" to 7,
    )

    /** 没有结束时间时，假定一节课 45 分钟（跟默认课时表一致） */
    private const val DEFAULT_DURATION_MINUTES = 45

    /**
     * 解析滴答清单导出文件
     *
     * @param backupJson 滴答清单导出的 JSON 全文
     * @param schedule 当前课时表 —— 用来把「8:00-9:40」反查成「第 1-2 节」
     * @param semesterStart 当前学期的开始日期；为 null 时算不出周次（周次留空 = 全学期）
     * @param maxWeek 学期周数上限（防止算出离谱的周数）
     * @throws TickTickImportException 文件不是合法 JSON / 里面没有任务
     */
    fun parse(
        backupJson: String,
        schedule: TimeSlotSchedule,
        semesterStart: LocalDate? = null,
        maxWeek: Int = 20,
    ): TickTickImportPreview {
        val backup = try {
            json.decodeFromString<TickTickBackup>(backupJson)
        } catch (e: Exception) {
            throw TickTickImportException(
                "这个文件解析不了，不是滴答清单导出的 JSON（${e.message ?: "格式不对"}）",
            )
        }

        if (backup.tasks.isEmpty()) {
            throw TickTickImportException("文件里没有任务，可能不是滴答清单的备份文件。")
        }

        val skipped = mutableListOf<TickTickSkippedTask>()
        val parsedByTitle = linkedMapOf<String, MutableList<ParsedTask>>()

        backup.tasks.forEach { task ->
            val title = task.title?.trim().orEmpty()
            if (title.isEmpty()) {
                skipped += TickTickSkippedTask("", "这个任务没有标题")
                return@forEach
            }
            if (task.isAllDay == true) {
                skipped += TickTickSkippedTask(title, "全天任务没有上课节次")
                return@forEach
            }
            if (!isWeeklyRepeat(task)) {
                skipped += TickTickSkippedTask(title, "不是每周重复的任务")
                return@forEach
            }
            val parsed = parseTask(task, schedule, semesterStart, maxWeek)
            if (parsed == null) {
                skipped += TickTickSkippedTask(title, "认不出上课时间")
                return@forEach
            }
            parsedByTitle.getOrPut(title) { mutableListOf() }.add(parsed)
        }

        val courses = parsedByTitle.map { (title, parsedList) ->
            TickTickCourseDraft(
                title = title,
                teacher = parsedList.firstOrNull { it.teacher.isNotBlank() }?.teacher.orEmpty(),
                location = parsedList.firstOrNull { it.location.isNotBlank() }?.location.orEmpty(),
                note = parsedList.firstOrNull { it.note.isNotBlank() }?.note.orEmpty(),
                weeks = parsedList.firstOrNull { it.weeks.isNotBlank() }?.weeks.orEmpty(),
                sessions = parsedList
                    .flatMap { it.sessions }
                    .distinctBy { "${it.dayOfWeek}-${it.startMinutes}-${it.endMinutes}" }
                    .sortedWith(compareBy({ it.dayOfWeek }, { it.startMinutes }, { it.endMinutes })),
            )
        }

        return TickTickImportPreview(courses = courses, skipped = skipped)
    }

    // ===== 内部 =====

    /** 一个任务解析出来的中间结果 */
    private data class ParsedTask(
        val sessions: List<TickTickSessionDraft>,
        val teacher: String,
        val location: String,
        val note: String,
        val weeks: String,
    )

    /**
     * 这个任务是不是「每周重复」
     *
     * 判据（任一命中即可）：
     * - `repeatFlag == "2"`（每周）
     * - `repeatFlag` 是 `weekly` / `week` 之类的英文
     * - rrule 里写着 `FREQ=WEEKLY`
     */
    private fun isWeeklyRepeat(task: TickTickTask): Boolean {
        val flag = task.repeatFlag?.trim()?.lowercase()
        if (flag == "2" || flag == "weekly" || flag == "week") return true

        val rruleText = task.rrule ?: extractRruleText(task.repeatOption)
        if (rruleText != null) {
            val freq = RRULE_FREQ.find(rruleText)?.groupValues?.get(1)?.uppercase()
            if (freq == "WEEKLY") return true
        }
        return false
    }

    /**
     * 解析出这个任务在哪些天上课
     *
     * @return 星期几集合（1=周一 … 7=周日）；认不出来返回 null
     */
    private fun resolveDays(task: TickTickTask): Set<Int>? {
        // 1) 顶层 rrule
        task.rrule?.let { raw -> parseRruleDays(raw)?.let { return it } }
        // 2) repeatOption 里的各种形态
        parseRepeatOptionDays(task.repeatOption)?.let { return it }
        // 3) 最后一招：repeatFlag=2 时，用开始日期的星期几
        val flag = task.repeatFlag?.trim()?.lowercase()
        if (flag == "2" || flag == "weekly" || flag == "week") {
            val date = parseTickTickDateTime(task.startDate.orEmpty()).date
            if (date != null) return setOf(date.dayOfWeek.value)
        }
        return null
    }

    /** 解析单个任务；返回 null 表示「认不出来」 */
    private fun parseTask(
        task: TickTickTask,
        schedule: TimeSlotSchedule,
        semesterStart: LocalDate?,
        maxWeek: Int,
    ): ParsedTask? {
        val days = resolveDays(task) ?: return null

        val startDateTime = parseTickTickDateTime(task.startDate.orEmpty())
        val dueDateTime = parseTickTickDateTime(task.dueDate.orEmpty())
        val startMinutes = startDateTime.minuteOfDay ?: return null
        val endMinutes = dueDateTime.minuteOfDay
            ?: (startMinutes + DEFAULT_DURATION_MINUTES).coerceAtMost(1439)
        if (endMinutes <= startMinutes) return null

        val (startPeriod, endPeriod) = matchPeriods(schedule, startMinutes, endMinutes)

        val sessions = days.sorted().map { day ->
            TickTickSessionDraft(
                dayOfWeek = day,
                startMinutes = startMinutes,
                endMinutes = endMinutes,
                startPeriodIndex = startPeriod,
                endPeriodIndex = endPeriod,
            )
        }

        val meta = extractMeta(task)
        return ParsedTask(
            sessions = sessions,
            teacher = meta.teacher,
            location = meta.location,
            note = meta.note,
            weeks = resolveWeeks(task, semesterStart, maxWeek),
        )
    }

    /**
     * 把分钟数反查成「第几节」
     *
     * - 开始时刻命中某一节 → 该节的 index
     * - 结束时刻命中某一节 → 该节的 index（用 `end - 1`，因为时间是**左闭右开**的）
     * - 查不到 → 0（表示「没命中」，调用方按纯时间处理）
     */
    private fun matchPeriods(
        schedule: TimeSlotSchedule,
        startMinutes: Int,
        endMinutes: Int,
    ): Pair<Int, Int> {
        val startPeriod = schedule.periods.firstOrNull { it.contains(startMinutes) }
        val endPeriod = schedule.periods.firstOrNull { it.contains(endMinutes - 1) }
        return when {
            startPeriod == null || endPeriod == null -> 0 to 0
            endPeriod.index < startPeriod.index -> startPeriod.index to startPeriod.index
            else -> startPeriod.index to endPeriod.index
        }
    }

    /** 从正文 / 描述里挖出教师和地点 */
    private fun extractMeta(task: TickTickTask): TaskMeta {
        var teacher = ""
        var location = ""
        val rest = mutableListOf<String>()

        val lines = (task.content.orEmpty() + "\n" + task.desc.orEmpty())
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        for (line in lines) {
            val teacherMatch = TEACHER_PATTERN.find(line)
            val locationMatch = LOCATION_PATTERN.find(line)
            when {
                teacherMatch != null && teacher.isBlank() -> {
                    val value = teacherMatch.groupValues.getOrNull(1)?.trim().orEmpty()
                    if (value.isNotEmpty()) teacher = value else rest += line
                }
                locationMatch != null && location.isBlank() -> {
                    val value = locationMatch.groupValues.getOrNull(1)?.trim().orEmpty()
                    if (value.isNotEmpty()) location = value else rest += line
                }
                else -> rest += line
            }
        }

        return TaskMeta(teacher = teacher, location = location, note = rest.joinToString("\n"))
    }

    /** 正文里识别出来的教师 / 地点 / 剩余备注 */
    private data class TaskMeta(val teacher: String, val location: String, val note: String)

    /**
     * 推算「第几周到第几周」
     *
     * 依据：`repeatTo`（重复结束日期）减去学期开始日期 = 总共上了多少周。
     *
     * 算不出来（没有 `repeatTo`、没有学期开始日期、结束日期早于开始日期）就返回空串
     * —— 空串 = 全学期上课，是安全的兜底。
     */
    private fun resolveWeeks(
        task: TickTickTask,
        semesterStart: LocalDate?,
        maxWeek: Int,
    ): String {
        if (semesterStart == null) return ""
        val repeatTo = parseTickTickDateTime(task.repeatTo.orEmpty()).date ?: return ""
        val repeatFrom = parseTickTickDateTime(task.repeatFrom.orEmpty()).date
        val effectiveStart = if (repeatFrom != null && repeatFrom.isAfter(semesterStart)) {
            repeatFrom
        } else {
            semesterStart
        }
        if (repeatTo.isBefore(effectiveStart)) return ""
        val weeks = ChronoUnit.WEEKS.between(effectiveStart, repeatTo).toInt() + 1
        if (weeks <= 1) return ""
        return WeeksRule.encode((1..weeks.coerceAtMost(maxWeek)).toSet())
    }

    // ===== 重复规则解析 =====

    /**
     * 从 `repeatOption` 里挖出星期几
     *
     * 兼容三种形态：
     * 1. rrule 串：`"FREQ=WEEKLY;BYDAY=MO,WE,FR"`
     * 2. JSON 字符串：`"{\"type\":\"rrule\",\"other\":\"FREQ=WEEKLY;BYDAY=MO\"}"`
     * 3. JSON 对象：`{"BYDAY":[1,3,5]}`
     */
    private fun parseRepeatOptionDays(option: JsonElement?): Set<Int>? {
        if (option == null) return null
        if (option is JsonNull) return null

        if (option is JsonPrimitive) {
            if (!option.isString) return null
            val raw = option.content
            parseRruleDays(raw)?.let { return it }
            // 内容本身是一段 JSON
            val inner = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return null
            return parseRepeatOptionDays(inner)
        }

        if (option is JsonObject) {
            val other = option["other"]
            if (other is JsonPrimitive && other.isString) {
                parseRruleDays(other.content)?.let { return it }
            }
            option["BYDAY"]?.let { byDay -> parseByDay(byDay)?.let { return it } }
            option["byDay"]?.let { byDay -> parseByDay(byDay)?.let { return it } }
            option["rrule"]?.let { rrule ->
                if (rrule is JsonPrimitive && rrule.isString) {
                    parseRruleDays(rrule.content)?.let { return it }
                }
            }
            option["repeatOption"]?.let { return parseRepeatOptionDays(it) }
            return null
        }

        if (option is JsonArray) {
            return parseByDay(option)
        }

        return null
    }

    /** 从 `repeatOption` 里原样抠出 rrule 串（用于判 FREQ） */
    private fun extractRruleText(option: JsonElement?): String? {
        if (option == null || option is JsonNull) return null
        if (option is JsonPrimitive) {
            if (!option.isString) return null
            val raw = option.content
            if (raw.contains("FREQ=", ignoreCase = true)) return raw
            val inner = runCatching { json.parseToJsonElement(raw) }.getOrNull()
            return extractRruleText(inner)
        }
        if (option is JsonObject) {
            val other = option["other"]
            if (other is JsonPrimitive && other.isString && other.content.contains("FREQ=", true)) {
                return other.content
            }
            val rrule = option["rrule"]
            if (rrule is JsonPrimitive && rrule.isString && rrule.content.contains("FREQ=", true)) {
                return rrule.content
            }
            option["repeatOption"]?.let { return extractRruleText(it) }
        }
        return null
    }

    /** 解析 rrule 串里的 BYDAY；不是每周重复返回 null */
    private fun parseRruleDays(raw: String): Set<Int>? {
        val freq = RRULE_FREQ.find(raw)?.groupValues?.get(1)?.uppercase()
        if (freq != null && freq != "WEEKLY") return null
        val match = RRULE_BY_DAY.find(raw) ?: return null
        val days = match.groupValues[1]
            .split(',')
            .mapNotNull { DAY_CODE_TO_NUMBER[it.trim().uppercase()] }
            .toSet()
        return days.ifEmpty { null }
    }

    /**
     * 解析 BYDAY
     *
     * 两种写法都认：
     * - 数字数组 `[1,3,5]`（1=周一，与项目口径一致）
     * - 缩写 `["MO","WE"]` 或字符串 `"MO,WE"`
     */
    private fun parseByDay(element: JsonElement): Set<Int>? {
        if (element is JsonArray) {
            val days = element.mapNotNull { item ->
                if (item !is JsonPrimitive) return@mapNotNull null
                val content = item.content.trim()
                content.toIntOrNull()?.takeIf { it in 1..7 }
                    ?: DAY_CODE_TO_NUMBER[content.uppercase()]
            }.toSet()
            return days.ifEmpty { null }
        }
        if (element is JsonPrimitive && element.isString) {
            val raw = element.content
            val byCode = raw.split(',')
                .mapNotNull { DAY_CODE_TO_NUMBER[it.trim().uppercase()] }
                .toSet()
            if (byCode.isNotEmpty()) return byCode
            val byNumber = raw.split(',')
                .mapNotNull { it.trim().toIntOrNull() }
                .filter { it in 1..7 }
                .toSet()
            return byNumber.ifEmpty { null }
        }
        return null
    }

    // ===== 时间解析 =====

    /** 滴答清单的日期时间 → 日期 + 当天分钟数 */
    private data class TickTickDateTime(val date: LocalDate?, val minuteOfDay: Int?)

    /**
     * 解析滴答清单的时间串
     *
     * 认这几种写法：
     * - `2026-09-02T080000+0800`
     * - `2026-09-02T08:00:00`
     * - `2026-09-02 08:00`
     * - `2026-09-02`（只有日期，没有时间）
     *
     * 时区偏移**直接忽略** —— 导出时写进去的就是用户看到的本地时间。
     */
    private fun parseTickTickDateTime(raw: String): TickTickDateTime {
        val text = raw.trim()
        if (text.isEmpty()) return TickTickDateTime(null, null)

        TICKTICK_DATETIME.find(text)?.let { match ->
            val date = buildDate(
                match.groupValues[1],
                match.groupValues[2],
                match.groupValues[3],
            )
            val hour = match.groupValues[4].toIntOrNull() ?: 0
            val minute = match.groupValues[5].toIntOrNull() ?: 0
            if (hour !in 0..23 || minute !in 0..59) {
                return TickTickDateTime(date, null)
            }
            return TickTickDateTime(date, hour * 60 + minute)
        }

        TICKTICK_DATE.find(text)?.let { match ->
            return TickTickDateTime(
                buildDate(match.groupValues[1], match.groupValues[2], match.groupValues[3]),
                null,
            )
        }

        return TickTickDateTime(null, null)
    }

    /** 构造日期；日期非法（比如 2 月 30 号）返回 null 而不是抛异常 */
    private fun buildDate(year: String, month: String, day: String): LocalDate? = try {
        LocalDate.of(year.toInt(), month.toInt(), day.toInt())
    } catch (e: Exception) {
        null
    }

    /** 正文里识别教师的那一行 */
    private val TEACHER_PATTERN =
        Regex("""(?:授课教师|任课教师|教师|老师|主讲|授课)\s*[:：]?\s*(.+)""")

    /** 正文里识别地点的那一行 */
    private val LOCATION_PATTERN =
        Regex("""(?:上课地点|教室|地点|场地|地址|校区)\s*[:：]?\s*(.+)""")
}
