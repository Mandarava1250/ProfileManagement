package com.example.personalassistant.feature.task.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.core.database.seedInboxTaskListSql
import com.example.personalassistant.core.database.seedTaskCategoriesSql
import com.example.personalassistant.feature.task.data.local.TaskEntity
import com.example.personalassistant.feature.task.domain.model.Task
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 34: the built-in inbox and the built-in task categories must exist on a
 * **fresh install**, not only after a migration.
 *
 * ## The bug this guards
 *
 * `tasks.listId` defaults to `1` and has a foreign key to `task_lists.id`.
 * The built-in inbox (id=1) used to be seeded **only** by `Migration_14_15` -- and
 * migrations only run on *upgrade*. A fresh install creates the database straight at
 * the current version, so `task_lists` stayed empty and the very first task insert
 * blew up with:
 *
 * ```
 * FOREIGN KEY constraint failed (code 787 SQLITE_CONSTRAINT_FOREIGNKEY)
 * ```
 *
 * ## Why this is an androidTest
 *
 * The failure is SQLite's foreign key enforcement -- it needs a real SQLite engine.
 * The project does not use Robolectric, so this has to run on a device.
 */
@RunWith(AndroidJUnit4::class)
class TaskListSeedTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        // ⚠️ **不挂 DatabaseCallback** —— 这一条是刻意的：
        // 「全新安装时 task_lists 是空的」正是要复现的场景。
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    /** A fresh database has no `task_lists` row -- that is the bug's root cause. */
    @Test
    fun freshDatabaseHasNoInboxUntilSeeded() = runTest {
        assertNull(
            "前提：这台设备上的空库本来就没有收集箱（否则这个测试测不出东西）",
            db.taskListDao().getById(1L),
        )
    }

    /** After seeding the inbox, inserting a task with the default listId works. */
    @Test
    fun insertingTaskWorksAfterInboxIsSeeded() = runTest {
        // 建库时同步种下的内置收集箱（DatabaseCallback.onCreate 走的就是这条 SQL）
        db.openHelper.writableDatabase.execSQL(seedInboxTaskListSql())

        val taskId = db.taskDao().insert(TaskEntity(title = "买牛奶"))

        assertTrue("任务应当插得进去（外键不再失败）", taskId > 0L)
        assertNotNull("收集箱应当在那儿", db.taskListDao().getById(1L))
    }

    /** The four built-in categories are seeded too (they used to live only in the migration). */
    @Test
    fun builtInCategoriesAreSeeded() = runTest {
        db.openHelper.writableDatabase.execSQL(seedInboxTaskListSql())
        seedTaskCategoriesSql().forEach { db.openHelper.writableDatabase.execSQL(it) }

        val categories = db.taskCategoryDao().getAll()

        assertEquals(4, categories.size)
        assertEquals(
            listOf("工作", "学习", "生活", "其他"),
            categories.map { it.displayName },
        )
        // 内置分类不可删 -> isDefault = 1
        assertTrue(categories.all { it.isDefault })
    }

    /**
     * The write-path guard: even with **no** inbox row at all, writing a task must
 * not blow up -- the repository creates the built-in inbox on the spot.
     */
    @Test
    fun repositoryCreatesInboxWhenMissing() = runTest {
        val repository = TaskRepositoryImpl(
            dao = db.taskDao(),
            taskTagDao = db.taskTagDao(),
            database = db,
            dispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
            computationDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
            generateNextOccurrence = com.example.personalassistant.feature.task.domain.usecase.GenerateNextOccurrenceUseCase(),
            reminderScheduler = com.example.personalassistant.feature.task.data.reminder.FakeReminderScheduler(),
        )

        val id = repository.upsertTask(Task(title = "买牛奶", listId = 1L), emptyList())

        assertTrue("任务应当插得进去（护栏补上了收集箱）", id > 0L)
        assertNotNull("收集箱被补上了", db.taskListDao().getById(1L))
    }

    private fun assertNull(message: String, value: Any?) {
        if (value != null) throw AssertionError("$message (实际=$value)")
    }
}
