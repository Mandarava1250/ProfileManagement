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
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 单张备份表的解码契约。
 *
 * @param tableName 表名（与 ZIP 里 `data/<tableName>.json` 的文件名一致）
 * @param serializer 该表 JSON 的序列化器
 * @param assign 把解出来的行塞进 [BackupPayloadBuilder] 的对应字段
 *
 * ## 为什么要「表名 + 序列化器 + 赋值动作」打包在一起
 * 以前解码清单有两份（`BackupImporter` 一份、`BackupPreviewViewModel` 一份），
 * 加表时只改一处就会**静默丢数据** —— P6.1 加 `course_session_exceptions`
 * 就踩过这个坑（预览后导入把课时例外表整个丢了）。
 *
 * 现在三条信息绑成一行：[BackupTableCodecs.TABLE_CODECS] 里加一行，
 * 表名、序列化、赋值就一起到位，**加一张表只改一处**。
 *
 * ## 为什么解码动作放在类里而不是在外面
 * [applyTo] / [decodeRows] 是**成员函数**，所以在 `BackupTableCodec<*>` 这种
 * 星号投影下依然能被调用（成员函数体里的 T 是捕获类型，不是 `Nothing`）。
 * 这样解码器那边一行强制转换都不需要 —— 泛型在这里是「免费」的。
 */
class BackupTableCodec<T : Any>(
    val tableName: String,
    private val serializer: KSerializer<List<T>>,
    private val assign: (BackupPayloadBuilder, List<T>) -> Unit,
) {

    /**
     * 把这张表解出来并塞进 [builder]。
     *
     * 备份里**没有**这张表（老备份）→ 什么都不做，保持空列表。
     * ⚠️「备份里没有这张表」与「备份带了但本来就是空表」要分得清：
     * 前者不能清库里的表（那是 P3 兼容逻辑的事），后者要清 ——
     * 清不清由导入侧按 `tableBytes` 的 key 判断，这里只负责解码。
     */
    fun applyTo(
        builder: BackupPayloadBuilder,
        tableBytes: Map<String, ByteArray>,
        json: Json,
    ) {
        val bytes = tableBytes[tableName] ?: return
        assign(builder, json.decodeFromString(serializer, bytes.toString(Charsets.UTF_8)))
    }

    /**
     * 只解码、不赋值 —— 给守门测试按**表名**断言「这张表解出几行」用。
     */
    fun decodeRows(
        tableBytes: Map<String, ByteArray>,
        json: Json,
    ): List<Any?> {
        val bytes = tableBytes[tableName] ?: return emptyList()
        return json.decodeFromString(serializer, bytes.toString(Charsets.UTF_8))
    }
}

/**
 * Phase 30 P7.1：**备份表清单的唯一真源**。
 *
 * ## 唯一真源意味着什么
 * - [BackupManifest.DEFAULT_TABLES] 由这里派生 → 导出顺序 / 导入插入顺序 / 清表顺序
 *   与解码清单**不可能再漂移**（它们本来就是同一份）。
 * - `BackupImporter` 与 `BackupPreviewViewModel` 都通过
 *   [com.example.personalassistant.core.backup.decode.BackupPayloadDecoder] 解码，
 *   两边共用同一份清单。
 *
 * ## 顺序规则（沿用既有约定）
 * **父表在前、子表在后** —— 这个顺序同时决定三件事：
 * ① 导出顺序 ② 导入插入顺序（父行必须先落库）③ 导入清表顺序（反序，先删子表）。
 *
 * ⚠️ 改这个列表 = 同时改这三件事的顺序，外键依赖要重新核一遍。
 *
 * ## 加一张表要做什么
 * 1. 在 [BackupPayload] 加字段（带 `= emptyList()` 默认值，旧备份兼容）
 * 2. 在 [BackupPayloadBuilder] 加字段 + 在 [build] 里传进 [BackupPayload]
 * 3. 在 [TABLE_CODECS] 加**一行**
 *
 * 第 3 步漏了 → `BackupPayloadDecoderTest` 的守门测试立刻炸
 * （它会断言 codec 清单与 `DEFAULT_TABLES` 完全一致）。
 */
object BackupTableCodecs {

    /**
     * 全部备份表的解码契约（顺序即外键依赖顺序）。
     *
     * ⚠️ 每张表**恰好一行**，行内包含表名 + 序列化器 + 赋值动作。
     */
    val TABLE_CODECS: List<BackupTableCodec<*>> = listOf(
        // Phase 3：账户表 —— 记账域 4 表的归属根表，必须排最前
        BackupTableCodec("user_profiles", ListSerializer(UserProfileEntity.serializer())) { b, v ->
            b.userProfiles = v
        },
        BackupTableCodec("semesters", ListSerializer(SemesterEntity.serializer())) { b, v ->
            b.semesters = v
        },
        BackupTableCodec("courses", ListSerializer(CourseEntity.serializer())) { b, v ->
            b.courses = v
        },
        // Phase 28 P2：课时表 —— course_sessions.courseId → courses.id（CASCADE）
        BackupTableCodec("course_sessions", ListSerializer(CourseSessionEntity.serializer())) { b, v ->
            b.courseSessions = v
        },
        // Phase 30：成绩记录表 —— course_records.courseId → courses.id（CASCADE）
        BackupTableCodec("course_records", ListSerializer(CourseRecordEntity.serializer())) { b, v ->
            b.courseRecords = v
        },
        // Phase 30 P6：课时例外表 —— course_session_exceptions.courseId → courses.id（CASCADE）
        BackupTableCodec("course_session_exceptions", ListSerializer(CourseSessionExceptionEntity.serializer())) { b, v ->
            b.courseSessionExceptions = v
        },
        BackupTableCodec("tags", ListSerializer(TagEntity.serializer())) { b, v ->
            b.tags = v
        },
        // Phase 16：清单表 —— tasks.listId → task_lists.id（CASCADE），必须排在 tasks 前
        BackupTableCodec("task_lists", ListSerializer(TaskListEntity.serializer())) { b, v ->
            b.taskLists = v
        },
        // Phase 34: task category registry. Placed before tasks because
        // tasks.category holds a category *name* whose meaning comes from this table.
        BackupTableCodec("task_categories", ListSerializer(TaskCategoryEntity.serializer())) { b, v ->
            b.taskCategories = v
        },
        BackupTableCodec("tasks", ListSerializer(TaskEntity.serializer())) { b, v ->
            b.tasks = v
        },
        BackupTableCodec("task_tag_cross_ref", ListSerializer(TaskTagCrossRef.serializer())) { b, v ->
            b.taskTagCrossRefs = v
        },
        BackupTableCodec("events", ListSerializer(EventEntity.serializer())) { b, v ->
            b.events = v
        },
        // Phase 16：日历事件分类 —— events.categoryId → event_categories.id
        BackupTableCodec("event_categories", ListSerializer(EventCategoryEntity.serializer())) { b, v ->
            b.eventCategories = v
        },
        BackupTableCodec("categories", ListSerializer(CategoryEntity.serializer())) { b, v ->
            b.categories = v
        },
        // Phase 30 记账改造：分类预算 —— categories 的子表（复合外键），排在 categories 后
        BackupTableCodec("category_budgets", ListSerializer(CategoryBudgetEntity.serializer())) { b, v ->
            b.categoryBudgets = v
        },
        // Phase 30 记账改造：固定支出 —— categories 的子表（复合外键），排在 categories 后
        BackupTableCodec("recurring_expenses", ListSerializer(RecurringExpenseEntity.serializer())) { b, v ->
            b.recurringExpenses = v
        },
        BackupTableCodec("monthly_budgets", ListSerializer(MonthlyBudgetEntity.serializer())) { b, v ->
            b.monthlyBudgets = v
        },
        BackupTableCodec("daily_pools", ListSerializer(DailyPoolEntity.serializer())) { b, v ->
            b.dailyPools = v
        },
        BackupTableCodec("transactions", ListSerializer(TransactionEntity.serializer())) { b, v ->
            b.transactions = v
        },
        // Phase 8 Sub-step 7：节假日表
        BackupTableCodec("holidays", ListSerializer(HolidayEntity.serializer())) { b, v ->
            b.holidays = v
        },
        // Phase 16：「我」档案 —— 一账户一行，accountId → user_profiles.id
        BackupTableCodec("student_profile", ListSerializer(StudentProfileEntity.serializer())) { b, v ->
            b.studentProfile = v
        },
        // Phase 23：习惯本体 —— habit_checkins.habitId → habits.id（CASCADE）
        BackupTableCodec("habits", ListSerializer(HabitEntity.serializer())) { b, v ->
            b.habits = v
        },
        BackupTableCodec("habit_checkins", ListSerializer(HabitCheckInEntity.serializer())) { b, v ->
            b.habitCheckIns = v
        },
        // 批次 C：零钱池 —— accountId → user_profiles.id（CASCADE）
        BackupTableCodec("coin_pools", ListSerializer(CoinPoolEntity.serializer())) { b, v ->
            b.coinPools = v
        },
        // 批次 D：零钱池结算流水 —— accountId → user_profiles.id（CASCADE）
        BackupTableCodec("coin_pool_settlements", ListSerializer(CoinPoolSettlementEntity.serializer())) { b, v ->
            b.coinPoolSettlements = v
        },
    )

    /** 表名清单（顺序 = [TABLE_CODECS] 的顺序） */
    val TABLE_NAMES: List<String> = TABLE_CODECS.map { it.tableName }
}
