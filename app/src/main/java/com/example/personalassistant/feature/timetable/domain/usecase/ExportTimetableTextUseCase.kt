package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.resolvedLocation
import com.example.personalassistant.feature.timetable.domain.model.resolvedTeacher
import com.example.personalassistant.feature.timetable.domain.model.resolvedWeeks
import com.example.personalassistant.feature.timetable.domain.repository.TimetableRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Phase 30 P8：课表 → 纯文本（分享用）
 *
 * ## 为什么渲染在 feature 层，不在 core 层
 *
 * `core` 不依赖 `feature`（见
 * [com.example.personalassistant.core.academic.SemesterDateResolver] 的类注释）。
 * 把「课表 → 文本」放进 `core/share` 就会形成 **core → feature** 的反向依赖，
 * 于是整个模块里多出一条跟项目约定相反的边。故渲染器放课表自己这边，
 * `core/share` 只留不认领域模型的通用件（[com.example.personalassistant.core.share.ShareLauncher]）。
 *
 * ## 数据源：为什么不用 `toCourseSlots` / `GetCoursesByWeekUseCase`
 *
 * - [com.example.personalassistant.feature.timetable.presentation.toCourseSlots] 是**周视图**：
 *   它要 `weekNumber` + `semesterStartDate` + 例外（停课 / 改期），
 *   产出的是「这一周画哪些块」。分享要的是**整个学期**的规则，不是某一周。
 * - [GetCoursesByWeekUseCase] 按 `appliesToWeek` 过滤，只留下「这一周真的上」的课，
 *   同样不是我们要的。
 *
 * 所以这里直接走 [TimetableRepository.observeCoursesWithSessions]：
 * 拿到「某学期全部课程 + 每门课的全部课时」，再用 [Course.effectiveSessions] 摊平。
 */
class ExportTimetableTextUseCase @Inject constructor(
    private val repository: TimetableRepository,
) {
    /**
     * 导出某个学期的课表文本
     *
     * @param semester 学期名
     * @return 可直接分享的纯文本
     */
    suspend operator fun invoke(semester: String): String {
        val courses = repository.observeCoursesWithSessions(semester).first()
        return renderTimetableText(courses, semester)
    }
}

/** 空字段的占位符（教师 / 地点没填时用它，别留空白列） */
private const val EMPTY_FIELD = "-"

/** 周次没设置时的文案（null / 空串 = 全学期都上课） */
private const val ALL_WEEKS = "全学期"

/** 表头 */
private val COLUMN_HEADERS = listOf("时间", "课程", "教师", "地点", "周次")

/** 一行 = 一个课时的全部展示字段 */
private data class Row(
    val dayOfWeek: Int,
    val startTime: Int,
    val cells: List<String>,
)

/**
 * 把课表渲染成纯文本（**顶层纯函数** —— JVM 单测直接调它）
 *
 * 格式：
 * ```
 * 个人助手 · 课表
 * 2024-2025-1
 * 共 2 门课 / 3 个课时
 *
 * 时间        课程        教师   地点      周次
 * 周一
 *   08:00-08:45  高等数学    张三    一教 301    1-16周
 *   10:00-10:45  大学英语    李四    二教 205    全学期
 * 周三
 *   14:00-14:45  高等数学    张三    一教 301    1-16周
 * ```
 *
 * @param courses 某学期的全部课程（含各自课时）
 * @param semesterName 学期名；null = 不显示学期行
 * @return 纯文本
 */
fun renderTimetableText(courses: List<Course>, semesterName: String?): String {
    // 一个课时一行 —— 课表上一格就是一个课时
    val rows = courses.flatMap { course ->
        course.effectiveSessions.map { session ->
            Row(
                dayOfWeek = session.dayOfWeek,
                startTime = session.startTime,
                cells = listOf(
                    "${DateUtils.formatMinutesOfDay(session.startTime)}-${DateUtils.formatMinutesOfDay(session.endTime)}",
                    course.name,
                    // ⚠️ 必须用 resolved* —— 课时的教师 / 地点可能是空的，
                    // 那时要回落课程级的值（同一门课不同课时可能换老师、换教室）
                    session.resolvedTeacher(course.teacher).ifBlank { EMPTY_FIELD },
                    session.resolvedLocation(course.location).ifBlank { EMPTY_FIELD },
                    // ⚠️ resolvedWeeks 可能是 null（= 全学期都上课），别直接打 null
                    session.resolvedWeeks(course.weeks)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "${it}周" }
                        ?: ALL_WEEKS,
                ),
            )
        }
    }

    val sb = StringBuilder()
    sb.append("个人助手 · 课表\n")
    if (!semesterName.isNullOrBlank()) {
        sb.append(semesterName).append('\n')
    }
    sb.append("共 ${courses.size} 门课 / ${rows.size} 个课时\n")

    if (rows.isEmpty()) {
        sb.append("\n（这个学期还没有课程）")
        return sb.toString()
    }

    // 列宽按**全部行**算 —— 跨星期分组也要对齐，
    // 不然「周一」那组和「周三」那组的列会错开，看着像两套表。
    val widths = COLUMN_HEADERS.indices.map { column ->
        maxOf(
            displayWidth(COLUMN_HEADERS[column]),
            rows.maxOf { displayWidth(it.cells[column]) },
        )
    }

    sb.append('\n')
    sb.append(renderRow(COLUMN_HEADERS, widths, indent = "  ")).append('\n')

    // 按星期分组，组内按开始时间排序
    for (day in 1..7) {
        val dayRows = rows.filter { it.dayOfWeek == day }.sortedBy { it.startTime }
        if (dayRows.isEmpty()) continue
        sb.append(DateUtils.weekdayLabel(day)).append('\n')
        for (row in dayRows) {
            sb.append(renderRow(row.cells, widths, indent = "  ")).append('\n')
        }
    }
    return sb.toString().trimEnd('\n')
}

/**
 * 渲染一行（按列宽补空格对齐）
 *
 * @param cells 这一行的各列内容
 * @param widths 各列的显示宽度
 * @param indent 行首缩进
 */
private fun renderRow(cells: List<String>, widths: List<Int>, indent: String): String {
    val sb = StringBuilder(indent)
    cells.forEachIndexed { index, cell ->
        sb.append(cell)
        // 最后一列后面不补空格 —— 行尾多出来的空格在复制粘贴时很显眼
        if (index < cells.lastIndex) {
            sb.append(" ".repeat(widths[index] - displayWidth(cell) + COLUMN_GAP))
        }
    }
    return sb.toString()
}

/** 列与列之间的间隔空格数 */
private const val COLUMN_GAP = 2

/**
 * 字符串的**显示宽度**
 *
 * ⚠️ 中日韩字符在等宽字体里占 **2 列**，ASCII 占 1 列。
 * 直接用 `String.length` 补空格的话，中文那一列永远对不齐
 * （看起来「差一点」，实际上每行差得还不一样多）。
 *
 * @param text 待测字符串
 * @return 显示宽度（列数）
 */
internal fun displayWidth(text: String): Int {
    var width = 0
    for (ch in text) {
        width += if (ch.isWideChar()) 2 else 1
    }
    return width
}

/**
 * 判断字符是不是「宽字符」（占 2 列）
 *
 * 覆盖 CJK 汉字、假名、韩文、全角标点这些实际会出现在课表里的字符。
 * 不追求覆盖全部 Unicode East Asian Width —— 课表里没有的字符，宽度算错也看不出来。
 */
private fun Char.isWideChar(): Boolean {
    val c = code
    return c in 0x1100..0x115F ||   // 韩文字母
        c in 0x2E80..0x303E ||       // CJK 部首 / 中日韩符号与标点
        c in 0x3041..0x33FF ||       // 假名 / 汉字 / CJK 兼容
        c in 0x3400..0x4DBF ||       // CJK 扩展 A
        c in 0x4E00..0x9FFF ||       // CJK 基本区
        c in 0xA000..0xA4CF ||       // 彝文
        c in 0xAC00..0xD7A3 ||       // 韩文音节
        c in 0xF900..0xFAFF ||       // CJK 兼容汉字
        c in 0xFE30..0xFE4F ||       // CJK 兼容形式
        c in 0xFF00..0xFF60 ||       // 全角 ASCII
        c in 0xFFE0..0xFFE6         // 全角符号
}
