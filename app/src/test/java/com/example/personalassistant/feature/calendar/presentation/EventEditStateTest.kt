package com.example.personalassistant.feature.calendar.presentation

import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

/**
 * [EventEditState] 的纯逻辑测试
 *
 * ## 为什么要有它
 *
 * Phase 31 修掉的最严重的一个 bug：**编辑重复事件的某一次 occurrence，
 * 会把原事件的锚点改成 occurrence 日期** —— 整条序列从那天重新起算，
 * 之前的几次凭空消失、之后整体平移。
 *
 * 根因是表单状态只留了一个 `date`，而 occurrence 的 `date` 是 occurrence 日期、
 * 锚点日期在别处。修法就是让表单状态**同时**记住两个日期：
 * - [EventEditState.date] —— 表单显示 / 编辑的那天
 * - [EventEditState.anchorDate] —— 落库时写回的那天
 */
class EventEditStateTest {

    private val zone: ZoneId = ZoneId.systemDefault()

    /**
     * 锚点：2025-09-07（周日），在 Asia/Shanghai 下是**上午 10:40**。
     *
     * ⚠️ 它**不是**任何时区的零点 —— 所以断言里不能假设「anchor 的本地时刻是 00:00」，
     * 也不能假设「anchor + 10 小时 = 10:00」。
     */
    private val anchor = 1_757_212_800_000L

    /** occurrence：比锚点晚约 62 周（同样是硬编码 epoch） */
    private val occurrence = 1_794_499_200_000L

    private fun weeklyRule(): RecurrenceRule =
        RecurrenceRule.fromRfcString("FREQ=WEEKLY;BYDAY=MO")!!

    // ===== Bug 1：锚点 ≠ occurrence 日期时，两者必须分开 =====

    @Test
    fun `fromEvent 把 occurrence 日期和锚点日期分开记`() {
        val occurrenceEvent = Event(
            id = 7L,
            title = "周会",
            date = occurrence,
            anchorDate = anchor,
            recurrence = weeklyRule(),
        )

        val state = EventEditState.fromEvent(occurrenceEvent, zone)

        // 表单显示的是 occurrence 日期
        assertEquals(occurrence, state.date)
        // 落库用的是锚点日期
        assertEquals(anchor, state.anchorDate)
    }

    @Test
    fun `toEvent 写回锚点日期而不是 occurrence 日期`() {
        val occurrenceEvent = Event(
            id = 7L,
            title = "周会",
            date = occurrence,
            anchorDate = anchor,
            recurrence = weeklyRule(),
        )

        val saved = EventEditState.fromEvent(occurrenceEvent, zone).toEvent(0L, 0L, zone)

        assertEquals("落库必须写回锚点日期", anchor, saved.date)
        assertEquals(7L, saved.id)
    }

    @Test
    fun `toEventForDisplay 保留 occurrence 日期（冲突检测按用户在看的那天判）`() {
        val occurrenceEvent = Event(
            id = 7L,
            title = "周会",
            date = occurrence,
            anchorDate = anchor,
            recurrence = weeklyRule(),
        )

        val state = EventEditState.fromEvent(occurrenceEvent, zone)
        assertEquals(occurrence, state.toEventForDisplay(0L, 0L, zone).date)
        assertEquals(anchor, state.toEvent(0L, 0L, zone).date)
    }

    @Test
    fun `非重复事件：锚点日期就是事件日期（行为不变）`() {
        val plain = Event(id = 3L, title = "体检", date = anchor)

        val state = EventEditState.fromEvent(plain, zone)

        assertEquals(anchor, state.date)
        assertEquals(anchor, state.anchorDate)
        assertEquals(anchor, state.toEvent(0L, 0L, zone).date)
    }

    @Test
    fun `新建事件：锚点日期默认等于表单日期`() {
        // Phase 33：`EventEditState.newOnDate()` 随「新建事件」一起删掉了 ——
        // 这里直接构造等价的编辑态（当天 9:00-10:00）。
        val state = EventEditState(
            date = anchor,
            isAllDay = false,
            hasTime = true,
            startHour = 9,
            startMinute = 0,
            endHour = 10,
            endMinute = 0,
        )

        assertEquals(anchor, state.date)
        assertEquals(anchor, state.anchorDate)
        // ⚠️ 必须给标题 —— [Event] 的既有契约是「标题不能为空」，
        // 这条用例要验的是锚点日期，不是标题校验。
        assertEquals(anchor, state.copy(title = "新事件").toEvent(0L, 0L, zone).date)
    }

    // ===== Bug 2：保留「打开编辑器时的原始 Event」快照 =====

    @Test
    fun `fromEvent 保留原始快照（旧规则 + 旧锚点）`() {
        val oldRule = weeklyRule()
        val occurrenceEvent = Event(
            id = 7L,
            title = "周会",
            date = occurrence,
            anchorDate = anchor,
            recurrence = oldRule,
        )

        val state = EventEditState.fromEvent(occurrenceEvent, zone)

        val snapshot = state.originalEvent
        assertNotNull("必须保留原始快照（取消旧 occurrence 闹钟要用）", snapshot)
        assertEquals(oldRule, snapshot!!.recurrence)
        assertEquals(anchor, snapshot.anchorDate)
    }

    @Test
    fun `新建状态没有原始快照`() {
        assertNull(EventEditState(date = anchor).originalEvent)
    }

    @Test
    fun `改了重复规则后 原始快照仍是旧规则`() {
        val oldRule = weeklyRule()
        val newRule = RecurrenceRule.fromRfcString("FREQ=WEEKLY;BYDAY=TU")!!
        val occurrenceEvent = Event(
            id = 7L,
            title = "周会",
            date = occurrence,
            anchorDate = anchor,
            recurrence = oldRule,
        )

        val state = EventEditState.fromEvent(occurrenceEvent, zone)
            .copy(recurrence = newRule)

        assertEquals(newRule, state.recurrence)
        // 旧规则只能从快照里拿到 —— 取消旧 occurrence 闹钟就靠它
        assertEquals(oldRule, state.originalEvent!!.recurrence)
    }

    // ===== 时刻：occurrence 的时刻-of-day 与锚点一致 =====

    @Test
    fun `有具体时刻时 occurrence 与锚点得到同一时刻`() {
        val occurrenceEvent = Event(
            id = 7L,
            title = "周会",
            date = occurrence,
            anchorDate = anchor,
            isAllDay = false,
            startTime = anchor + 10 * 3_600_000L,
            endTime = anchor + 11 * 3_600_000L,
        )

        val state = EventEditState.fromEvent(occurrenceEvent, zone)
        val saved = state.toEvent(0L, 0L, zone)

        // 落库日期 = 锚点日期
        assertEquals(anchor, saved.date)
        // 时刻-of-day 不变，只是搬到了锚点那天。
        //
        // ⚠️ 不能写死「10:00」—— anchor 只是一个 epoch，在 Asia/Shanghai 下它的
        // 本地时刻是 10:40，所以 startTime = anchor + 10h 的时刻-of-day 是 20:40。
        // 断言「时刻-of-day 不变 + 落在锚点那天」才是与时区无关的真语义。
        val originLocal = java.time.LocalDateTime
            .ofInstant(java.time.Instant.ofEpochMilli(occurrenceEvent.startTime!!), zone)
        val savedLocal = java.time.LocalDateTime
            .ofInstant(java.time.Instant.ofEpochMilli(saved.startTime!!), zone)
        assertEquals(originLocal.toLocalTime(), savedLocal.toLocalTime())
        assertEquals(
            java.time.LocalDate.ofInstant(java.time.Instant.ofEpochMilli(anchor), zone),
            savedLocal.toLocalDate(),
        )
        // 结束时刻同样搬过来，仍是开始后 1 小时
        val savedEndLocal = java.time.LocalDateTime
            .ofInstant(java.time.Instant.ofEpochMilli(saved.endTime!!), zone)
        assertEquals(originLocal.toLocalTime().plusHours(1), savedEndLocal.toLocalTime())
    }
}
