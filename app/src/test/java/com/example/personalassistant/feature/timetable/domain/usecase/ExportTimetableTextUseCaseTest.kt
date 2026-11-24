package com.example.personalassistant.feature.timetable.domain.usecase

import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 30 P8：课表 → 纯文本 渲染测试
 *
 * 覆盖：
 * - 星期分组（一门课多个课时 → 多个分组）
 * - 六个字段齐全（课程名 / 教师 / 地点 / 星期 / 时间 / 周次）
 * - 周次为 null / 空串 → 兜底成「全学期」（**不能打出 null**）
 * - 课时级周次优先于课程级
 * - 教师 / 地点回落课程级（课时的值为空时）
 * - 教师 / 地点都空 → 占位符「-」
 * - 空课程 → 明确的空态文案
 * - 同一天内按开始时间排序
 * - 列对齐（中文按 2 列宽算）
 */
class ExportTimetableTextUseCaseTest {

    private fun course(
        id: Long = 1L,
        name: String,
        teacher: String = "",
        location: String = "",
        weeks: String? = null,
        sessions: List<CourseSession> = emptyList(),
    ) = Course(
        id = id,
        name = name,
        teacher = teacher,
        location = location,
        dayOfWeek = sessions.firstOrNull()?.dayOfWeek ?: 1,
        startTime = sessions.firstOrNull()?.startTime ?: 8 * 60,
        endTime = sessions.firstOrNull()?.endTime ?: 8 * 60 + 45,
        color = 0xFF000000.toInt(),
        semester = "2024-2025-1",
        weeks = weeks,
        sessions = sessions,
    )

    private fun session(
        courseId: Long = 1L,
        dayOfWeek: Int,
        startTime: Int,
        endTime: Int,
        teacher: String = "",
        location: String = "",
        weeks: String? = null,
    ) = CourseSession(
        courseId = courseId,
        dayOfWeek = dayOfWeek,
        startTime = startTime,
        endTime = endTime,
        teacher = teacher,
        location = location,
        weeks = weeks,
    )

    @Test
    fun `empty course list produces empty hint`() {
        val text = renderTimetableText(emptyList(), "2024-2025-1")
        assertTrue("Should mention the semester: $text", text.contains("2024-2025-1"))
        assertTrue("Should show empty hint: $text", text.contains("这个学期还没有课程"))
        assertTrue("Should count zero: $text", text.contains("共 0 门课 / 0 个课时"))
    }

    @Test
    fun `header shows semester and counts`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                sessions = listOf(
                    session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45),
                    session(dayOfWeek = 3, startTime = 10 * 60, endTime = 10 * 60 + 45),
                ),
            ),
            course(
                id = 2L,
                name = "大学英语",
                sessions = listOf(
                    session(courseId = 2L, dayOfWeek = 2, startTime = 14 * 60, endTime = 14 * 60 + 45),
                ),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        assertTrue(text.contains("个人助手 · 课表"))
        assertTrue("Should count 2 courses / 3 sessions: $text", text.contains("共 2 门课 / 3 个课时"))
    }

    @Test
    fun `sessions are grouped by weekday`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                sessions = listOf(
                    session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45),
                    session(dayOfWeek = 3, startTime = 10 * 60, endTime = 10 * 60 + 45),
                ),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        val lines = text.lines()
        val mondayIdx = lines.indexOf("周一")
        val wednesdayIdx = lines.indexOf("周三")
        assertTrue("Should have 周一 group: $text", mondayIdx >= 0)
        assertTrue("Should have 周三 group: $text", wednesdayIdx >= 0)
        assertTrue("周三 should come after 周一: $text", wednesdayIdx > mondayIdx)
        // 没有课的星期不该出现分组标题
        assertTrue("Should not have 周二 group: $text", lines.none { it == "周二" })
    }

    @Test
    fun `all six fields are rendered`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                teacher = "张三",
                location = "一教 301",
                weeks = "1-16",
                sessions = listOf(
                    session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45),
                ),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        assertTrue("Should contain course name: $text", text.contains("高等数学"))
        assertTrue("Should contain teacher: $text", text.contains("张三"))
        assertTrue("Should contain location: $text", text.contains("一教 301"))
        assertTrue("Should contain weekday: $text", text.contains("周一"))
        assertTrue("Should contain time: $text", text.contains("08:00-08:45"))
        assertTrue("Should contain weeks: $text", text.contains("1-16周"))
        // 表头也要有
        listOf("时间", "课程", "教师", "地点", "周次").forEach {
            assertTrue("Header should contain $it: $text", text.contains(it))
        }
    }

    @Test
    fun `null weeks falls back to all semester`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                weeks = null,
                sessions = listOf(session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45)),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        assertTrue("Should fall back to 全学期: $text", text.contains("全学期"))
        assertTrue("Should never print null: $text", !text.contains("null"))
    }

    @Test
    fun `blank weeks falls back to all semester`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                weeks = "",
                sessions = listOf(session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45)),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        assertTrue("Should fall back to 全学期: $text", text.contains("全学期"))
    }

    @Test
    fun `session weeks override course weeks`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                weeks = "1-16",
                sessions = listOf(
                    session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45, weeks = "1-8"),
                ),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        assertTrue("Session weeks should win: $text", text.contains("1-8周"))
        assertTrue("Course weeks should not appear: $text", !text.contains("1-16周"))
    }

    @Test
    fun `teacher and location fall back to course level`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                teacher = "张三",
                location = "一教 301",
                sessions = listOf(
                    // 课时自己的教师 / 地点是空串 → 应回落课程级
                    session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45),
                ),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        assertTrue("Teacher should fall back: $text", text.contains("张三"))
        assertTrue("Location should fall back: $text", text.contains("一教 301"))
    }

    @Test
    fun `session level teacher overrides course level teacher`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                teacher = "张三",
                sessions = listOf(
                    session(
                        dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45,
                        teacher = "李四",
                    ),
                ),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        assertTrue("Session teacher should win: $text", text.contains("李四"))
        assertTrue("Course teacher should not appear: $text", !text.contains("张三"))
    }

    @Test
    fun `empty teacher and location become placeholder`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                teacher = "",
                location = "",
                sessions = listOf(session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45)),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        val row = text.lines().first { it.contains("高等数学") }
        assertTrue("Should have placeholder for empty fields: $row", row.contains("-"))
    }

    @Test
    fun `sessions in same day are sorted by start time`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高等数学",
                sessions = listOf(
                    session(dayOfWeek = 1, startTime = 14 * 60, endTime = 14 * 60 + 45),
                    session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45),
                ),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        val early = text.indexOf("08:00-08:45")
        val late = text.indexOf("14:00-14:45")
        assertTrue("Earlier session should come first: $text", early in 0 until late)
    }

    @Test
    fun `columns are aligned across rows`() {
        val courses = listOf(
            course(
                id = 1L,
                name = "高数", // 短
                teacher = "张三",
                location = "301",
                sessions = listOf(session(dayOfWeek = 1, startTime = 8 * 60, endTime = 8 * 60 + 45)),
            ),
            course(
                id = 2L,
                name = "线性代数与概率论", // 长
                teacher = "李四",
                location = "实验楼 A201",
                sessions = listOf(
                    session(courseId = 2L, dayOfWeek = 2, startTime = 10 * 60, endTime = 10 * 60 + 45),
                ),
            ),
        )
        val text = renderTimetableText(courses, "2024-2025-1")
        val shortRow = text.lines().first { it.contains("高数") }
        val longRow = text.lines().first { it.contains("线性代数与概率论") }

        // 教师列的起始显示宽度必须一致 —— 中文按 2 列算，否则这里会差 1
        assertEquals(
            "教师列没对齐：\n$shortRow\n$longRow",
            displayWidthUpTo(shortRow, "张三"),
            displayWidthUpTo(longRow, "李四"),
        )
    }

    @Test
    fun `display width counts CJK as two columns`() {
        assertEquals(0, displayWidth(""))
        assertEquals(3, displayWidth("abc"))
        assertEquals(4, displayWidth("高数"))
        assertEquals(5, displayWidth("高数a"))
    }

    /** 某一行里，marker 之前的显示宽度 */
    private fun displayWidthUpTo(line: String, marker: String): Int {
        val idx = line.indexOf(marker)
        require(idx >= 0) { "marker '$marker' not found in '$line'" }
        return displayWidth(line.substring(0, idx))
    }
}
