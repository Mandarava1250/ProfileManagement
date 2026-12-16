package com.example.personalassistant.core.backup.model

import com.example.personalassistant.core.holiday.model.HolidayEntity
import com.example.personalassistant.feature.calendar.data.local.EventCategoryEntity
import com.example.personalassistant.feature.calendar.data.local.EventEntity
import com.example.personalassistant.feature.finance.data.local.CategoryBudgetEntity
import com.example.personalassistant.feature.finance.data.local.CategoryEntity
import com.example.personalassistant.feature.finance.data.local.CoinPoolEntity
import com.example.personalassistant.feature.finance.data.local.CoinPoolSettlementEntity
import com.example.personalassistant.feature.finance.data.local.DailyPoolEntity
import com.example.personalassistant.feature.finance.data.local.MonthlyBudgetEntity
import com.example.personalassistant.feature.finance.data.local.RecurringExpenseEntity
import com.example.personalassistant.feature.finance.data.local.TransactionEntity
import com.example.personalassistant.feature.habit.data.local.HabitCheckInEntity
import com.example.personalassistant.feature.habit.data.local.HabitEntity
import com.example.personalassistant.feature.me.data.local.StudentProfileEntity
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import com.example.personalassistant.feature.task.data.local.TagEntity
import com.example.personalassistant.feature.task.data.local.TaskCategoryEntity
import com.example.personalassistant.feature.task.data.local.TaskEntity
import com.example.personalassistant.feature.task.data.local.TaskListEntity
import com.example.personalassistant.feature.task.data.local.TaskTagCrossRef
import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseRecordEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionEntity
import com.example.personalassistant.feature.timetable.data.local.SemesterEntity

/**
 * Phase 30 P7.1：[BackupPayload] 的可变装配器。
 *
 * ## 为什么要有它
 * [BackupPayload] 是不可变 data class（它的字段被 `@Serializable` 到处用），
 * 但解码是「逐表往里塞」的。直接写 `BackupPayload(a = ..., b = ...)` 需要
 * 24 个命名参数，而且**加一张表要改两处**（codec 清单 + 这个构造调用）。
 *
 * 有了 builder，codec 清单里那一行 lambda 直接往 builder 的字段上赋值，
 * [build] 再一次性组装成不可变的 [BackupPayload] ——
 * **加一张表只改一处**（[BackupTableCodecs.TABLE_CODECS]）。
 *
 * ## 编译期守门
 * [build] 用**命名参数**调 [BackupPayload] 的构造：
 * 给 [BackupPayload] 加了字段却忘了在 [build] 里传 → **编译不过**。
 */
class BackupPayloadBuilder {

    var userProfiles: List<UserProfileEntity> = emptyList()
    var semesters: List<SemesterEntity> = emptyList()
    var courses: List<CourseEntity> = emptyList()
    var courseSessions: List<CourseSessionEntity> = emptyList()
    var courseRecords: List<CourseRecordEntity> = emptyList()
    var courseSessionExceptions: List<CourseSessionExceptionEntity> = emptyList()
    var tags: List<TagEntity> = emptyList()
    var taskLists: List<TaskListEntity> = emptyList()
    var taskCategories: List<TaskCategoryEntity> = emptyList()
    var tasks: List<TaskEntity> = emptyList()
    var taskTagCrossRefs: List<TaskTagCrossRef> = emptyList()
    var events: List<EventEntity> = emptyList()
    var eventCategories: List<EventCategoryEntity> = emptyList()
    var categories: List<CategoryEntity> = emptyList()
    var categoryBudgets: List<CategoryBudgetEntity> = emptyList()
    var recurringExpenses: List<RecurringExpenseEntity> = emptyList()
    var monthlyBudgets: List<MonthlyBudgetEntity> = emptyList()
    var dailyPools: List<DailyPoolEntity> = emptyList()
    var transactions: List<TransactionEntity> = emptyList()
    var holidays: List<HolidayEntity> = emptyList()
    var studentProfile: List<StudentProfileEntity> = emptyList()
    var habits: List<HabitEntity> = emptyList()
    var habitCheckIns: List<HabitCheckInEntity> = emptyList()
    var coinPools: List<CoinPoolEntity> = emptyList()
    var coinPoolSettlements: List<CoinPoolSettlementEntity> = emptyList()

    /** 组装成不可变的 [BackupPayload] */
    fun build(): BackupPayload = BackupPayload(
        userProfiles = userProfiles,
        semesters = semesters,
        courses = courses,
        courseSessions = courseSessions,
        courseRecords = courseRecords,
        courseSessionExceptions = courseSessionExceptions,
        tags = tags,
        taskLists = taskLists,
        taskCategories = taskCategories,
        tasks = tasks,
        taskTagCrossRefs = taskTagCrossRefs,
        events = events,
        eventCategories = eventCategories,
        categories = categories,
        categoryBudgets = categoryBudgets,
        recurringExpenses = recurringExpenses,
        monthlyBudgets = monthlyBudgets,
        dailyPools = dailyPools,
        transactions = transactions,
        holidays = holidays,
        studentProfile = studentProfile,
        habits = habits,
        habitCheckIns = habitCheckIns,
        coinPools = coinPools,
        coinPoolSettlements = coinPoolSettlements,
    )
}
