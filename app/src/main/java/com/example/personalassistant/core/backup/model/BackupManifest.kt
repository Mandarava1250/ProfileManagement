package com.example.personalassistant.core.backup.model

import kotlinx.serialization.Serializable

/**
 * Phase 8 Sub-step 4：备份清单（manifest）
 *
 * 写入 ZIP 顶层 manifest.json。包含：
 * - 应用包名（防止跨应用误读）
 * - 备份格式版本（解析侧校验）
 * - 数据库 schema version（导入侧记录"备份源 schema 版本"）
 * - 创建时间（毫秒时间戳）
 * - 包含的表清单
 *
 * 增量式扩展规则：
 * - 新增表：往 [tables] 加一项，FORMAT_VERSION 不必升
 * - 字段变更：FORMAT_VERSION + 1，旧版本解析兼容（忽略未知字段）
 * - 删除字段：FORMAT_VERSION + 1，旧版本解析容错（缺失字段用默认值）
 */
@Serializable
data class BackupManifest(
    val application: String,
    val formatVersion: Int,
    val dbVersion: Int,
    val createdAt: Long,
    val tables: List<String>,
) {
    companion object {
        /**
         * manifest 的固定顺序表清单（导入侧按此顺序清理+插入以保证外键依赖）
         *
         * Phase 16：**15 张表**（原 13 张 - `sub_tasks` + `task_lists` + `event_categories` + `student_profile`）
         *
         * - 删 `sub_tasks`：Phase 16 把「清单项」并进 `tasks`，子项改由 `tasks.parentTaskId` 自引用表达
         * - 加 `task_lists`：任务的归属清单（`tasks.listId` → `task_lists.id`）
         * - 加 `event_categories`：日历事件分类（`events.categoryId` 指向它）
         * - 加 `student_profile`：「我」档案（一账户一行，主键 accountId）
         *
         * Phase 23：**17 张表**（+ `habits` + `habit_checkins`）
         * - 加 `habits`：习惯本体
         * - 加 `habit_checkins`：习惯打卡记录（`habitId` → `habits.id`，CASCADE）
         *
         * 批次 C：**18 张表**（+ `coin_pools`）
         * - 加 `coin_pools`：零钱池（`accountId` → `user_profiles.id`，**真外键** CASCADE）
         *
         * 批次 D：**19 张表**（+ `coin_pool_settlements`）
         * - 加 `coin_pool_settlements`：零钱池日切结算流水（`accountId` → `user_profiles.id`，**真外键** CASCADE；
         *   UNIQUE(accountId, date)）
         *
         * Phase 28 P2：**20 张表**（+ `course_sessions`）
         * - 加 `course_sessions`：课时（一门课的多个上课时段，`courseId` → `courses.id`，CASCADE）
         * - 排在 `courses` **后面** —— 它是 `courses` 的子表，导入时父行必须先落库
         *
         * Phase 30：**21 张表**（+ `course_records`）
         * - 加 `course_records`：成绩记录（一门课的多次成绩，`courseId` → `courses.id`，CASCADE）
         * - 排在 `course_sessions` **之后**（第 5 位）—— 同样是 `courses` 的子表，
         *   父行 `courses` 必须先落库；排在课时表之后是为了与「先课程、再课时、最后成绩」
         *   的阅读顺序一致
         *
         * Phase 30 记账改造：**23 张表**（+ `category_budgets` + `recurring_expenses`）
         * - 加 `category_budgets`：分类预算（某分类某月的额度，
         *   复合外键 → `categories(accountId, id)`，CASCADE）
         * - 排在 `categories` **之后** —— 它是 `categories` 的子表，导入时父行必须先落库
         * - 加 `recurring_expenses`：固定支出（每月自动发生的支出，
         *   复合外键 → `categories(accountId, id)` + `accountId` → `user_profiles.id`）
         * - 同样排在 `categories` **之后** —— 它也是 `categories` 的子表
         *
         * 排序规则：**父表在前、子表在后** —— 本顺序同时决定三件事：
         * ① **导出顺序** —— [com.example.personalassistant.core.backup.exporter.BackupExporter]
         *    按本顺序逐张写 ZIP，父表先写，读回来时顺序才对得上；
         * ② **导入插入顺序** —— 按本顺序**正序**插入，被依赖的父行必须先落库；
         * ③ **导入清表顺序** —— 按本顺序的**反序**执行（先删子表、再删父表）。
         *
         * ⚠️ 改这个列表 = 同时改了上面三件事的顺序，外键依赖顺序要重新核一遍。
         *
         * - `user_profiles` 排最前 —— 记账 4 表与 `student_profile` 的 accountId 指向它
         * - `task_lists` 排在 `tasks` 前 —— `tasks.listId` → `task_lists.id`（CASCADE）
         * - `task_tag_cross_ref` 排在 `tasks` / `tags` 后 —— (taskId, tagId) 联合外键
         * - `habits` 排在 `habit_checkins` 前 —— `habit_checkins.habitId` → `habits.id`（CASCADE）
         * - `course_sessions` 排在 `courses` 后 —— `course_sessions.courseId` → `courses.id`（CASCADE）
         * - `course_records` 排在 `course_sessions` 后 —— `course_records.courseId` → `courses.id`（CASCADE）
         * - `student_profile` / `habits` / `habit_checkins` / `coin_pools` / `coin_pool_settlements` 都是叶子表，排在最后
         */
        val DEFAULT_TABLES: List<String> = listOf(
            // Phase 3：账户表排最前 —— 记账 4 表的 accountId 指向它，必须先就位
            "user_profiles",
            "semesters",
            "courses",
            // Phase 28 P2：课时表 —— courseId → courses.id（真外键 CASCADE），
            // 必须排在 courses 之后（导入时父行先落库）。
            "course_sessions",
            // Phase 30：成绩记录表 —— courseId → courses.id（真外键 CASCADE），
            // 同样必须排在 courses 之后；放在 course_sessions 之后保持
            // 「先课程、再课时、最后成绩」的阅读顺序。
            "course_records",
            // Phase 30 P6：课时例外（调课 / 请假）—— courseId → courses.id（CASCADE），
            // 同样必须排在 courses 之后；放在 course_records 之后保持「课表相关的表聚在一起」。
            "course_session_exceptions",
            "tags",
            // Phase 16：清单表 —— tasks.listId 指向它，必须排在 tasks 前
            "task_lists",
            "tasks",
            "task_tag_cross_ref",
            "events",
            // Phase 16：日历事件分类 —— events.categoryId 指向它
            "event_categories",
            "categories",
            // Phase 30 记账改造：分类预算 —— category_budgets.categoryId → categories.id（CASCADE）
            // 排在 `categories` **之后** —— 它是 `categories` 的子表，导入时父行必须先落库；
            // 清表时按反序（先清子表、再清父表）才不会出现外键冲突。
            "category_budgets",
            // Phase 30 记账改造：固定支出 —— recurring_expenses.(accountId, categoryId) →
            // categories.(accountId, id)。同样排在 `categories` **之后**（导入时父行必须先落库）。
            "recurring_expenses",
            "monthly_budgets",
            "daily_pools",
            "transactions",
            // Phase 8 Sub-step 7：节假日表（v6 新增）
            "holidays",
            // Phase 16：「我」档案 —— accountId → user_profiles，叶子表
            "student_profile",
            // Phase 23：习惯本体 —— habit_checkins.habitId 指向它，必须排在 habit_checkins 前
            "habits",
            // Phase 23：习惯打卡记录 —— 叶子表，排最后
            "habit_checkins",
            // 批次 C：零钱池 —— accountId → user_profiles.id（真外键），
            // 必须排在 user_profiles 之后。放在最后：它是叶子表，
            // 不被任何表引用，插在哪儿都不影响外键顺序。
            "coin_pools",
            // 批次 D：零钱池结算流水 —— accountId → user_profiles.id（真外键），
            // 必须排在 user_profiles 之后。它是 coin_pools 的「明细表」，
            // 放在 coin_pools 之后保持「先余额后流水」的阅读顺序。
            "coin_pool_settlements",
        )
    }
}
