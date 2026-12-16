package com.example.personalassistant.feature.task.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.personalassistant.core.database.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 22.2：搜索命中标签名 / 清单名
 *
 * 跑法：需要设备或模拟器（`./gradlew connectedDebugAndroidTest`）。
 * 纯 JVM 单测跑不了 —— 项目没引 Robolectric，而 Room 查询必须落在真 SQLite 上。
 */
@RunWith(AndroidJUnit4::class)
class TaskSearchDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var taskDao: TaskDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        taskDao = db.taskDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    /**
     * Phase 34：按**最近更新**排序的搜索。
     *
     * 需求是「搜索所有任务并从最新到最久排序」—— 这条守住 DAO 那条 SQL 的排序。
     * JVM 侧跑不了（项目没引 Robolectric，Room 查询必须落在真 SQLite 上）。
     */
    @Test
    fun `搜索结果按最近更新倒序排列`() = runTest {
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        // 三条都命中同一个关键字，updatedAt 递增
        taskDao.insert(TaskEntity(title = "牛奶 1", updatedAt = 1_000L))
        taskDao.insert(TaskEntity(title = "牛奶 2", updatedAt = 3_000L))
        taskDao.insert(TaskEntity(title = "牛奶 3", updatedAt = 2_000L))

        val rows = taskDao.searchTasksByRecency("%牛奶%").first()

        assertEquals(3, rows.size)
        // 新 → 旧：updatedAt 3000 / 2000 / 1000
        assertEquals("牛奶 2", rows[0].task.title)
        assertEquals("牛奶 3", rows[1].task.title)
        assertEquals("牛奶 1", rows[2].task.title)
    }

    /**
     * Phase 34：搜索命中来源（标签名 / 清单名）在新查询里**同样**要带上 ——
     * 少了它们，搜「Work」命中的任务就说不清「为什么命中」。
     */
    @Test
    fun `按最近更新排序的搜索同样带上命中来源`() = runTest {
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        val tagId = db.tagDao().insert(
            TagEntity(nameNormalized = "work", displayName = "Work", colorHex = 0xFFFF69B4L),
        )
        val taskId = taskDao.insert(TaskEntity(title = "写周报"))
        db.taskTagDao().attach(TaskTagCrossRef(taskId = taskId, tagId = tagId))

        val rows = taskDao.searchTasksByRecency("%Work%").first()

        assertEquals(1, rows.size)
        assertEquals("Work", rows.first().matchedTagNames)
    }

    @Test
    fun `标签名能命中清单项`() = runTest {
        // 收集箱（tasks.listId 默认指向它）
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        val tagId = db.tagDao().insert(
            TagEntity(nameNormalized = "work", displayName = "Work", colorHex = 0xFFFF69B4L),
        )
        val taskId = taskDao.insert(TaskEntity(title = "写周报"))
        db.taskTagDao().attach(TaskTagCrossRef(taskId = taskId, tagId = tagId))

        val rows = taskDao.searchTasks("%Work%").first()

        assertEquals(1, rows.size)
        assertEquals("写周报", rows.first().task.title)
        assertEquals("Work", rows.first().matchedTagNames)
    }

    @Test
    fun `清单名能命中清单项`() = runTest {
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        db.taskListDao().insert(
            TaskListEntity(id = 2L, nameNormalized = "gongzuo", displayName = "工作"),
        )
        taskDao.insert(TaskEntity(title = "写周报", listId = 2L))

        val rows = taskDao.searchTasks("%工作%").first()

        assertEquals(1, rows.size)
        assertEquals("工作", rows.first().matchedListName)
    }

    @Test
    fun `标题命中时不带命中来源`() = runTest {
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        taskDao.insert(TaskEntity(title = "写周报"))

        val rows = taskDao.searchTasks("%周报%").first()

        assertEquals(1, rows.size)
        assertEquals(null, rows.first().matchedTagNames)
        assertEquals(null, rows.first().matchedListName)
    }

    @Test
    fun `命中多个标签时只出现一次`() = runTest {
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        val tagA = db.tagDao().insert(
            TagEntity(nameNormalized = "work", displayName = "Work", colorHex = 0xFFFF69B4L),
        )
        val tagB = db.tagDao().insert(
            TagEntity(nameNormalized = "work2", displayName = "Work Two", colorHex = 0xFFFF69B4L),
        )
        val taskId = taskDao.insert(TaskEntity(title = "写周报"))
        db.taskTagDao().attach(TaskTagCrossRef(taskId = taskId, tagId = tagA))
        db.taskTagDao().attach(TaskTagCrossRef(taskId = taskId, tagId = tagB))

        val rows = taskDao.searchTasks("%Work%").first()

        // ⚠️ 关键：EXISTS 而不是 JOIN —— JOIN 会让这个任务出现两次
        assertEquals(1, rows.size)
        assertTrue(rows.first().matchedTagNames!!.contains("Work"))
    }

    // ===== Phase 31：搜索不再过滤子任务 =====

    /**
     * Phase 31：子任务也该搜得到。
     *
     * 以前搜索带 `parentTaskId IS NULL` —— 用户在父任务下写了「买牛奶」，
     * 搜「牛奶」却什么都搜不出来。
     */
    @Test
    fun `子任务也能被搜到`() = runTest {
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        val parentId = taskDao.insert(TaskEntity(title = "买菜"))
        taskDao.insert(TaskEntity(title = "买牛奶", parentTaskId = parentId))

        val rows = taskDao.searchTasks("%牛奶%").first()

        assertEquals(1, rows.size)
        assertEquals("买牛奶", rows.first().task.title)
    }

    /**
     * ⚠️ 反过来这条更关键：**列表**仍然只显示顶层项。
     *
     * 搜索放开子任务 ≠ 列表也放开 —— Phase 16 刻意让子项不作为顶层项显示，
     * 这条钉住它，防止「搜索改了查询」顺手把列表也改了。
     */
    @Test
    fun `列表仍然只显示顶层项`() = runTest {
        db.taskListDao().insert(
            TaskListEntity(id = 1L, nameNormalized = "inbox", displayName = "收集箱", isSystem = true),
        )
        val parentId = taskDao.insert(TaskEntity(title = "买菜"))
        taskDao.insert(TaskEntity(title = "买牛奶", parentTaskId = parentId))

        val topLevel = taskDao.observeAll().first()

        assertEquals("子项不该作为顶层项显示", 1, topLevel.size)
        assertEquals("买菜", topLevel.first().title)
    }
}
