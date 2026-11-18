package com.example.personalassistant.feature.timetable.domain.ticktick

import com.example.personalassistant.feature.timetable.domain.model.TimeSlotSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * [TickTickCourseParser] 的单元测试
 *
 * 解析器是纯函数（不碰数据库、不碰 Android API），所以能被 JVM 测试直接覆盖。
 * 覆盖的重点是**各种导出格式的兜底路径** —— 滴答清单没有公开规范，
 * 版本差异才是这个功能最大的风险点。
 */
class TickTickCourseParserTest {

    private val schedule = TimeSlotSchedule.default()

    /** 2026-09-01（学期的第一周开始） */
    private val semesterStart: LocalDate = LocalDate.of(2026, 9, 1)

    // ===== 常规形态 =====

    @Test
    fun `repeatOption 是 JSON 字符串时能解析出星期和时间`() {
        val json = """
            {
              "tasks": [
                {
                  "id": "t1",
                  "title": "离散数学",
                  "content": "教室：泰贤A204\n教师：杨海",
                  "startDate": "2026-09-02T080000+0800",
                  "dueDate": "2026-09-02T094000+0800",
                  "repeatFlag": "2",
                  "repeatOption": "{\"type\":\"rrule\",\"repeatFlag\":2,\"other\":\"FREQ=WEEKLY;BYDAY=MO,WE,FR\"}",
                  "repeatFrom": "2026-09-01T000000+0800",
                  "repeatTo": "2026-12-31T000000+0800"
                }
              ]
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        assertEquals(1, preview.courseCount)
        val course = preview.courses.first()
        assertEquals("离散数学", course.title)
        assertEquals("杨海", course.teacher)
        assertEquals("泰贤A204", course.location)

        // MO=1, WE=3, FR=5
        assertEquals(3, course.sessions.size)
        assertEquals(listOf(1, 3, 5), course.sessions.map { it.dayOfWeek })

        val first = course.sessions.first()
        assertEquals(8 * 60, first.startMinutes)
        assertEquals(9 * 60 + 40, first.endMinutes)
        // 08:00 落在第 1 节，09:40 落在第 2 节的右端
        assertEquals(1, first.startPeriodIndex)
        assertEquals(2, first.endPeriodIndex)

        // 2026-09-01 → 2026-12-31 共 17 周 + 1 = 18 周
        assertEquals("1-18", course.weeks)
    }

    @Test
    fun `repeatOption 是对象且 BYDAY 是数字数组时能解析`() {
        val json = """
            {
              "tasks": [
                {
                  "title": "线性代数",
                  "startDate": "2026-09-07T130000+0800",
                  "dueDate": "2026-09-07T141500+0800",
                  "repeatFlag": "2",
                  "repeatOption": { "type": "rrule", "BYDAY": [1, 4] }
                }
              ]
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        assertEquals(1, preview.courseCount)
        assertEquals(listOf(1, 4), preview.courses.first().sessions.map { it.dayOfWeek })
    }

    @Test
    fun `顶层 rrule 字段也能被识别`() {
        val json = """
            {
              "tasks": [
                {
                  "title": "大学物理",
                  "startDate": "2026-09-08T090000+0800",
                  "dueDate": "2026-09-08T104000+0800",
                  "repeatFlag": "2",
                  "rrule": "FREQ=WEEKLY;BYDAY=TU"
                }
              ]
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        assertEquals(1, preview.courseCount)
        assertEquals(listOf(2), preview.courses.first().sessions.map { it.dayOfWeek })
    }

    @Test
    fun `没有 repeatOption 时用开始日期的星期兜底`() {
        // 2026-09-02 是周三 → dayOfWeek = 3
        val json = """
            {
              "tasks": [
                {
                  "title": "概率论",
                  "startDate": "2026-09-02T080000+0800",
                  "dueDate": "2026-09-02T094000+0800",
                  "repeatFlag": "2"
                }
              ]
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        assertEquals(1, preview.courseCount)
        assertEquals(listOf(3), preview.courses.first().sessions.map { it.dayOfWeek })
    }

    // ===== 边界 =====

    @Test
    fun `没有结束时间时按 45 分钟算`() {
        val json = """
            {
              "tasks": [
                {
                  "title": "体育",
                  "startDate": "2026-09-02T080000+0800",
                  "repeatFlag": "2",
                  "repeatOption": "FREQ=WEEKLY;BYDAY=MO"
                }
              ]
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        val session = preview.courses.first().sessions.first()
        assertEquals(8 * 60, session.startMinutes)
        assertEquals(8 * 60 + 45, session.endMinutes)
        assertEquals(1, session.startPeriodIndex)
        assertEquals(1, session.endPeriodIndex)
    }

    @Test
    fun `时间对不上课时表时节次为 0`() {
        val json = """
            {
              "tasks": [
                {
                  "title": "早八",
                  "startDate": "2026-09-02T070000+0800",
                  "dueDate": "2026-09-02T074500+0800",
                  "repeatFlag": "2",
                  "repeatOption": "FREQ=WEEKLY;BYDAY=MO"
                }
              ]
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        val session = preview.courses.first().sessions.first()
        assertEquals(0, session.startPeriodIndex)
        assertEquals(0, session.endPeriodIndex)
        // 时间本身还是要保留的
        assertEquals(7 * 60, session.startMinutes)
    }

    @Test
    fun `不是每周重复的任务会被跳过并给出原因`() {
        val json = """
            {
              "tasks": [
                {
                  "title": "买牛奶",
                  "repeatFlag": "0",
                  "startDate": "2026-09-02T080000+0800"
                }
              ]
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        assertEquals(0, preview.courseCount)
        assertEquals(1, preview.skipped.size)
        assertEquals("买牛奶", preview.skipped.first().title)
        assertTrue(preview.skipped.first().reason.contains("每周"))
    }

    @Test
    fun `识别不了教师和地点的行会进备注`() {
        val json = """
            {
              "tasks": [
                {
                  "title": "编译原理",
                  "content": "教室：泰贤A204\n教师：杨海\n每周记得带U盘",
                  "startDate": "2026-09-02T080000+0800",
                  "dueDate": "2026-09-02T094000+0800",
                  "repeatFlag": "2",
                  "repeatOption": "FREQ=WEEKLY;BYDAY=MO"
                }
              ]
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        val course = preview.courses.first()
        assertEquals("杨海", course.teacher)
        assertEquals("泰贤A204", course.location)
        assertEquals("每周记得带U盘", course.note)
    }

    @Test
    fun `同名的多个任务会合并成一门课的多个课时`() {
        val json = """
            {
              "tasks": [
                {
                  "title": "高数",
                  "content": "教师：杨海",
                  "startDate": "2026-09-02T080000+0800",
                  "dueDate": "2026-09-02T094000+0800",
                  "repeatFlag": "2",
                  "repeatOption": "FREQ=WEEKLY;BYDAY=MO"
                },
                {
                  "title": "高数",
                  "content": "教师：杨海",
                  "startDate": "2026-09-04T130000+0800",
                  "dueDate": "2026-09-04T144000+0800",
                  "repeatFlag": "2",
                  "repeatOption": "FREQ=WEEKLY;BYDAY=FR"
                }
              ]
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        assertEquals(1, preview.courseCount)
        assertEquals(2, preview.courses.first().sessions.size)
        assertEquals(listOf(1, 5), preview.courses.first().sessions.map { it.dayOfWeek })
    }

    @Test
    fun `文件不是合法 JSON 时抛导入异常`() {
        try {
            TickTickCourseParser.parse("这不是 JSON", schedule, semesterStart)
            throw AssertionError("应该抛 TickTickImportException")
        } catch (e: TickTickImportException) {
            assertTrue(e.message!!.contains("解析不了"))
        }
    }

    @Test
    fun `文件里没有任务时抛导入异常`() {
        try {
            TickTickCourseParser.parse("""{"tasks":[]}""", schedule, semesterStart)
            throw AssertionError("应该抛 TickTickImportException")
        } catch (e: TickTickImportException) {
            assertTrue(e.message!!.contains("没有任务"))
        }
    }

    @Test
    fun `未知字段和 null 字段不会让整份文件解析失败`() {
        val json = """
            {
              "type": "tick",
              "tasks": [
                {
                  "id": null,
                  "title": "算法设计",
                  "content": null,
                  "desc": null,
                  "startDate": "2026-09-02T080000+0800",
                  "dueDate": null,
                  "repeatFlag": "2",
                  "repeatOption": null,
                  "repeatFrom": null,
                  "repeatTo": null,
                  "brandNewFieldWeHaveNeverSeen": 123
                }
              ],
              "project": [],
              "tag": []
            }
        """.trimIndent()

        val preview = TickTickCourseParser.parse(json, schedule, semesterStart)

        assertEquals(1, preview.courseCount)
        assertEquals("算法设计", preview.courses.first().title)
    }
}
