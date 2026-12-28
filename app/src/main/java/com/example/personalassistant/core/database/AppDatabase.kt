package com.example.personalassistant.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import com.example.personalassistant.core.holiday.data.HolidayDao
import com.example.personalassistant.core.holiday.model.HolidayEntity
import com.example.personalassistant.feature.calendar.data.local.EventCategoryDao
import com.example.personalassistant.feature.calendar.data.local.EventCategoryEntity
import com.example.personalassistant.feature.calendar.data.local.EventDao
import com.example.personalassistant.feature.calendar.data.local.EventEntity
import com.example.personalassistant.feature.calendar.data.local.EventExDateDao
import com.example.personalassistant.feature.calendar.data.local.EventExDateEntity
import com.example.personalassistant.feature.finance.data.local.CategoryBudgetDao
import com.example.personalassistant.feature.finance.data.local.CategoryBudgetEntity
import com.example.personalassistant.feature.finance.data.local.CategoryEntity
import com.example.personalassistant.feature.finance.data.local.CoinPoolEntity
import com.example.personalassistant.feature.finance.data.local.CoinPoolSettlementEntity
import com.example.personalassistant.feature.finance.data.local.DailyPoolEntity
import com.example.personalassistant.feature.finance.data.local.FinanceDao
import com.example.personalassistant.feature.finance.data.local.MonthlyBudgetEntity
import com.example.personalassistant.feature.finance.data.local.RecurringExpenseEntity
import com.example.personalassistant.feature.finance.data.local.TransactionEntity
import com.example.personalassistant.feature.habit.data.local.HabitCheckInDao
import com.example.personalassistant.feature.habit.data.local.HabitCheckInEntity
import com.example.personalassistant.feature.habit.data.local.HabitDao
import com.example.personalassistant.feature.habit.data.local.HabitEntity
import com.example.personalassistant.feature.me.data.local.StudentProfileDao
import com.example.personalassistant.feature.me.data.local.StudentProfileEntity
import com.example.personalassistant.feature.profile.data.local.UserProfileDao
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import com.example.personalassistant.feature.task.data.local.TagDao
import com.example.personalassistant.feature.task.data.local.TagEntity
import com.example.personalassistant.feature.task.data.local.TaskCategoryDao
import com.example.personalassistant.feature.task.data.local.TaskCategoryEntity
import com.example.personalassistant.feature.task.data.local.TaskDao
import com.example.personalassistant.feature.task.data.local.TaskEntity
import com.example.personalassistant.feature.task.data.local.TaskListDao
import com.example.personalassistant.feature.task.data.local.TaskListEntity
import com.example.personalassistant.feature.task.data.local.TaskTagDao
import com.example.personalassistant.feature.task.data.local.TaskTagCrossRef
import com.example.personalassistant.feature.timetable.data.local.CourseDao
import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseRecordDao
import com.example.personalassistant.feature.timetable.data.local.CourseRecordEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionDao
import com.example.personalassistant.feature.timetable.data.local.CourseSessionEntity
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionDao
import com.example.personalassistant.feature.timetable.data.local.CourseSessionExceptionEntity
import com.example.personalassistant.feature.timetable.data.local.SemesterDao
import com.example.personalassistant.feature.timetable.data.local.SemesterEntity

/**
 * App 数据库 schema version（Phase 5：v10）。
 *
 * ## 为什么抽成常量而不是直接写在注解里
 * 备份模块的 `BackupFormatVersion.DB_VERSION` 必须与它同步，而之前的写法是
 * 两边各摆一个字面量、靠一条「assertEquals(9, DB_VERSION)」的测试提醒——
 * 那条测试**根本不读 AppDatabase.version**，改注解不会让它红。
 * 实测证据：v8 时 DB_VERSION 长期停在 7、升 v9 时也没人改它，都是它“应该报错”却没报的现场。
 * 现在注解引用本常量，测试拿 DB_VERSION 比本常量，才是真正的交叉引用。
 *
 * ⚠️ 升版时必须同步：本常量 + 新 Migration + `BackupFormatVersion.DB_VERSION`。
 */
const val APP_DATABASE_VERSION = 38

/**
 * App 主数据库
 *
 * 24 张表：
 * 1. courses          - 课程
 * 2. semesters        - 学期
 * 3. tasks            - 任务（Phase 16：加清单归属 / 父任务 / 金额 / 时间段 / 完成时间 / 置顶 7 列）
 * 4. task_lists       - 清单（Phase 16 新增：任务归属地，内置「收集箱」id=1）
 * 5. tags             - 标签（Phase 6c 新增）
 * 6. task_tag_cross_ref - 任务↔标签关联（Phase 6c 新增；Phase 16 吸收了原 sub_task_tag_cross_ref）
 * 7. events           - 日历事件
 * 8. event_categories - 日历事件分类（Phase 8 Sub-step 9 新增）
 * 9. transactions     - 记账流水
 * 10. categories       - 记账分类
 * 11. monthly_budgets  - 月度预算
 * 12. daily_pools      - 每日零钱池
 * 13. holidays        - 节假日（Phase 8 Sub-step 7 新增）
 * 14. user_profiles    - 账户（Phase 3 多账户新增，记账域 4 表靠 accountId 指向它）
 * 15. student_profile  - 「我」档案（Phase 12 新增）
 * 16. habits          - 习惯（Phase 23 新增：名称 / 图标 / 颜色 / 目标类型 / 目标次数 / 单位 / 顺序 / 归档）
 * 17. habit_checkins  - 习惯打卡记录（Phase 23 新增：习惯 + 日期 + 次数 + 备注）
 * 18. coin_pools      - 零钱池（批次 C：账户零用钱余额，可负；accountId 唯一 + 外键 → user_profiles）
 * 19. coin_pool_settlements - 零钱池日切结算流水（批次 D：每天一行；accountId+date 唯一 + 外键 → user_profiles）
 * 20. course_sessions - 课时（Phase 28 P1：一门课的多个上课时段；courseId 外键 → courses，删课连带删）
 * 21. course_records  - 成绩记录（Phase 30：一门课的多次成绩；courseId 外键 → courses，删课连带删）
 * 22. category_budgets - 分类预算（Phase 30 记账改造：某分类某月的额度；复合外键 → categories，删分类连带删）
 * 23. recurring_expenses - 固定支出（Phase 30 记账改造：每月自动发生的支出；复合外键 → categories）
 * 24. course_session_exceptions - 课时例外（Phase 30 P6：某门课某天的停课 / 改期；courseId 外键 → courses，(courseId, date) 唯一）
 * 25. event_exdates          - 重复事件排除日（Phase 31 3.2：某个重复事件在哪些天不发生；eventId 外键 → events，CASCADE，(eventId, exDate) 唯一）
 *
 * ⚠️ schema 变更必须按以下流程：
 *   1. 修改对应 Entity
 *   2. version + 1
 *   3. 编写 Migration 对象并在 DatabaseModule.addMigrations(...) 注册
 *   4. 不要随意改动 exportSchema = false，否则丢失 schema 版本历史
 */
@Database(
    entities = [
        // 课表
        CourseEntity::class,
        SemesterEntity::class,
        // 课表 · 课时（Phase 28 P1：一门课多课时）
        CourseSessionEntity::class,
        // 课表 · 成绩记录（Phase 30：一门课多成绩）
        CourseRecordEntity::class,
        // 任务（Phase 16：sub_tasks 已并入 tasks）
        TaskEntity::class,
        TaskListEntity::class,
        TagEntity::class,
        TaskTagCrossRef::class,
        // Phase 34：任务分类表（分类的名字 + 颜色 + 可管理）
        TaskCategoryEntity::class,
        // 日历（Phase 8 Sub-step 9 加 event_categories）
        EventEntity::class,
        EventCategoryEntity::class,
        // 日历 · 重复事件排除日（Phase 31 3.2：EXDATE）
        EventExDateEntity::class,
        // 记账
        TransactionEntity::class,
        CategoryEntity::class,
        MonthlyBudgetEntity::class,
        DailyPoolEntity::class,
        // 节假日（Phase 8 Sub-step 7）
        HolidayEntity::class,
        // 账户（Phase 3）
        UserProfileEntity::class,
        // 「我」档案（Phase 12）
        StudentProfileEntity::class,
        // 习惯打卡（Phase 23）
        HabitEntity::class,
        HabitCheckInEntity::class,
        // 记账（批次 C：零钱池）
        CoinPoolEntity::class,
        // 记账（批次 D：零钱池日切结算流水）
        CoinPoolSettlementEntity::class,
        // 记账（Phase 30 记账改造：分类预算）
        CategoryBudgetEntity::class,
        // 记账（Phase 30 记账改造：固定支出）
        RecurringExpenseEntity::class,
        // 课表（Phase 30 P6：调课 / 请假）
        CourseSessionExceptionEntity::class,
    ],
    // v10（Phase 5）：transactions.transferAccountId + user_profiles.initialBalance
    // v11（Phase 12）：courses.credit + courses.gradePoint + student_profile 表
    // v12（Phase 12 GPA 规则）：student_profile.gpaRuleJson
    // v13（Phase 15 清单扩展）：sub_tasks 加 5 列 + sub_task_tag_cross_ref 新表
    // v14（性能）：补 4 条索引 —— transactions ×2（transferPairId / accountId+categoryId）、
    // tasks ×1（isCompleted+priority+dueDate）、sub_tasks ×1（category）。零行为变更。
    // v15（Phase 16 清单体系）：新建 task_lists + tasks 加 7 列 + **sub_tasks 整表并入 tasks**
    // + sub_task_tag_cross_ref 并入 task_tag_cross_ref。数据搬迁用恒定 id 偏移。
    // v16（Phase 21 清单↔记账）：transactions 加 linkedTaskId 列 + 索引（弱引用，不加外键）。
    // v17（Phase 23 习惯打卡）：新建 habits + habit_checkins 两张表（见 Migration_16_17）。
    // v18（批次 C 零钱池）：新建 coin_pools（账户零用钱余额，可负；accountId 唯一 + 外键 → user_profiles）。
    // v19（批次 D 零钱池日切结算）：coin_pools 加 lastSettledDate（水位线）
    // + 新建 coin_pool_settlements（每日结算流水，accountId+date 唯一）。
    // v20（Phase 28 P1 课表一课多课时）：新建 course_sessions（课时表，courseId 外键 → courses）。
    // courses 表**结构不动** —— 它的 dayOfWeek/startTime/endTime 变成「主时段镜像」。
    // v21（Phase 28 P10 教师/地点下沉到课时）：course_sessions 加 teacher / location 两列
    // （空串 = 沿用课程级），并把课程级的值回填进存量课时。
    // v22（Phase 29 周次下沉到课时）：course_sessions 加 weeks 一列（**可空**，null = 沿用课程级）。
    // 刻意不设 NOT NULL：存量行天然是 NULL = 沿用课程级，**不需要回填**，渲染结果与迁移前一致。
    // v23（Phase 30 学业链数据层）：新建 course_records（成绩记录，一门课多成绩；
    // courseId 外键 → courses，删课连带删）。并把存量 courses 的成绩搬成 INITIAL 记录。
    // v24（Phase 30 记账改造）：新建 category_budgets（分类预算，某分类某月的额度；
    // 复合外键 → categories(accountId, id)，删分类连带删）。不搬老数据（新表 + 开关默认关）。
    // v25（Phase 30 记账改造）：新建 recurring_expenses（固定支出，每月自动发生的支出；
    // 复合外键 → categories(accountId, id) + accountId → user_profiles）。
    // 不搬老数据（新表 + 新功能）。
    // v26（Phase 30 P6 课表三件）：新建 course_session_exceptions（调课 / 请假，某课某天的例外；
    // courseId 外键 → courses，删课连带删；**刻意不外键 course_sessions** ——
    // 那张表每次保存课程都「全删再全插」，外键过去必成静默的孤儿）。
    // 同时 events 加 linkedCourseId / linkedCourseDate 两列（可空）——「课程 → 日历事件」的幂等键。
    // v29（Phase 32 B1）：user_profiles 加 categoryBudgetEnabled 一列 —— 分类预算总开关从 DataStore 迁进 Room
    // （DataStore 的内容不进备份，开关会静默丢失；挪进 Room 后它跟着备份走）。
    version = APP_DATABASE_VERSION,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun courseDao(): CourseDao
    abstract fun courseSessionDao(): CourseSessionDao
    abstract fun courseRecordDao(): CourseRecordDao
    // Phase 30 P6：课时例外（调课 / 请假）
    abstract fun courseSessionExceptionDao(): CourseSessionExceptionDao
    abstract fun semesterDao(): SemesterDao
    abstract fun taskDao(): TaskDao
    abstract fun taskListDao(): TaskListDao
    abstract fun tagDao(): TagDao
    abstract fun taskTagDao(): TaskTagDao
    abstract fun eventDao(): EventDao
    abstract fun eventCategoryDao(): EventCategoryDao
    // Phase 31 3.2：重复事件排除日（EXDATE）
    abstract fun eventExDateDao(): EventExDateDao
    abstract fun financeDao(): FinanceDao
    // Phase 30 P5：分类预算拆成独立 DAO（合并分类的跨表事务由 Repository 用 withTransaction 编排）
    abstract fun categoryBudgetDao(): CategoryBudgetDao
    abstract fun holidayDao(): HolidayDao
    abstract fun userProfileDao(): UserProfileDao
    abstract fun studentProfileDao(): StudentProfileDao
    abstract fun habitDao(): HabitDao
    abstract fun habitCheckInDao(): HabitCheckInDao

    /** Phase 34：任务分类 DAO */
    abstract fun taskCategoryDao(): TaskCategoryDao

    companion object {
        const val DATABASE_NAME = "personal_assistant.db"

        /**
         * 全部 Migration 列表（v1 → v2+）
         *
         * 在 CoreModule.provideAppDatabase() 里通过 addMigrations(...) 注册。
         * ⚠️ 不允许删除任何已发布的 Migration，否则线上用户数据库会崩。
         */
        val ALL_MIGRATIONS: Array<Migration>
            get() = arrayOf(
                Migration_1_2,
                Migration_2_3,
                Migration_3_4,
                Migration_4_5,
                Migration_5_6,
                Migration_6_7,
                Migration_7_8,
                Migration_8_9,
                Migration_9_10,
                Migration_10_11,
                Migration_11_12,
                Migration_12_13,
                Migration_13_14,
                Migration_14_15,
                MIGRATION_15_16,
                MIGRATION_16_17,
                MIGRATION_17_18,
                MIGRATION_18_19,
                MIGRATION_19_20,
                MIGRATION_20_21,
                MIGRATION_21_22,
                MIGRATION_22_23,
                MIGRATION_23_24,
                MIGRATION_24_25,
                MIGRATION_25_26,
                MIGRATION_26_27,
                MIGRATION_27_28,
                MIGRATION_28_29,
                MIGRATION_29_30,
                MIGRATION_30_31,
                MIGRATION_31_32,
                MIGRATION_32_33,
                  MIGRATION_33_34,
                  MIGRATION_34_35,
                  MIGRATION_35_36,
                  MIGRATION_36_37,
                  MIGRATION_37_38,
            )
    }
}
