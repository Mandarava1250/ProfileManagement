package com.example.personalassistant.core.database

/**
 * Phase 34: built-in seed SQL -- the single source of truth.
 *
 * ## Why this exists
 *
 * Built-in data has to be seeded along **two** different paths, and both are needed:
 *
 * | Scenario | Which path runs | Who does it |
 * |---|---|---|
 * | **Fresh install** | DB is created straight at the current version, **migrations never run** | `DatabaseCallback.onCreate` |
 * | **Upgrade from an older version** | migrations run one by one | `Migration_29_30` |
 *
 * Previously the two paths were separate, and **one of them was missing**: the built-in
 * inbox (`task_lists` id=1) only lived in `Migration_14_15`, and migrations only run on
 * upgrade. A fresh install creates the DB at the current version, so `task_lists` stayed
 * **empty** -- while `tasks.listId` defaults to `1` and has a foreign key to
 * `task_lists.id`. The very first task insert then hit:
 * `FOREIGN KEY constraint failed (code 787)`.
 *
 * Now both places share the SQL defined here -- change it once, both paths follow,
 * no more drift.
 */

/** Fixed id of the built-in inbox (same as `TaskListEntity.INBOX_ID`) */
internal const val INBOX_TASK_LIST_ID = 1L

/** Normalized name of the built-in inbox */
internal const val INBOX_TASK_LIST_NAME = "inbox"

/** Display name of the built-in inbox */
internal const val INBOX_TASK_LIST_DISPLAY_NAME = "收集箱"

/** Color of the built-in inbox (ARGB, sakura pink -- same as the default tag color) */
internal const val INBOX_TASK_LIST_COLOR = 4294931508L // 0xFFFF69B4

/**
 * Seeds the built-in inbox (`task_lists` id=1).
 *
 * `INSERT OR IGNORE` -- running it twice is safe (on the upgrade path the migration
 * already seeded one).
 *
 * The column list must match
 * [com.example.personalassistant.feature.task.data.local.TaskListEntity] verbatim --
 * leaving one out is a NOT NULL constraint failure.
 */
internal fun seedInboxTaskListSql(): String = """
    INSERT OR IGNORE INTO `task_lists`
        (`id`, `nameNormalized`, `displayName`, `colorHex`, `iconKey`,
         `sortOrder`, `isSystem`, `isArchived`, `createdAt`)
    VALUES
        ($INBOX_TASK_LIST_ID, '$INBOX_TASK_LIST_NAME', '$INBOX_TASK_LIST_DISPLAY_NAME',
         $INBOX_TASK_LIST_COLOR, '', 0, 1, 0, 0)
""".trimIndent()

/** 三个默认用户清单：学习 / 生活 / 工作。按规范化名去重，重复执行安全。 */
internal fun seedDefaultTaskListsSql(): List<String> = listOf(
    seedDefaultTaskListSql("学习", 0xFF7B8CC4L, 1),
    seedDefaultTaskListSql("生活", 0xFF5B9E6BL, 2),
    seedDefaultTaskListSql("工作", 0xFFB07070L, 3),
)

private fun seedDefaultTaskListSql(displayName: String, colorHex: Long, sortOrder: Int): String =
    """
        INSERT OR IGNORE INTO `task_lists`
            (`nameNormalized`, `displayName`, `colorHex`, `iconKey`,
             `sortOrder`, `isSystem`, `isArchived`, `createdAt`)
        SELECT '$displayName', '$displayName', $colorHex, '', $sortOrder, 0, 0, 0
        WHERE NOT EXISTS (
            SELECT 1 FROM `task_lists` WHERE `nameNormalized` = '$displayName'
        )
    """.trimIndent()

/**
 * Phase 34: seed SQL for the built-in task categories (工作 / 学习 / 生活 / 其他).
 *
 * One-to-one with
 * [com.example.personalassistant.feature.task.domain.model.TaskCategory.PRESETS] --
 * names, colors and order all have to match, otherwise the rows in the table and the
 * ones hardcoded in code become two different sets.
 *
 * `isDefault = 1` -> built-in categories **cannot be deleted** (same rule as the
 * finance / calendar side). `createdAt = 0` -> built-ins have no "created at" concept;
 * their order comes from `sortOrder`.
 */
internal fun seedTaskCategoriesSql(): List<String> = listOf(
    seedTaskCategorySql(displayName = "工作", colorHex = 0xFFFFCDD2L, sortOrder = 0),
    seedTaskCategorySql(displayName = "学习", colorHex = 0xFFC5CAE9L, sortOrder = 1),
    seedTaskCategorySql(displayName = "生活", colorHex = 0xFFC8E6C9L, sortOrder = 2),
    seedTaskCategorySql(displayName = "其他", colorHex = 0xFFFFE0B2L, sortOrder = 3),
)

/** Seeds one built-in task category. */
internal fun seedTaskCategorySql(
    displayName: String,
    colorHex: Long,
    sortOrder: Int,
): String = """
    INSERT OR IGNORE INTO `task_categories`
        (`nameNormalized`, `displayName`, `colorHex`, `iconKey`, `sortOrder`, `isDefault`, `createdAt`)
    VALUES
        ('${displayName.lowercase()}', '$displayName', $colorHex, '', $sortOrder, 1, 0)
""".trimIndent()
