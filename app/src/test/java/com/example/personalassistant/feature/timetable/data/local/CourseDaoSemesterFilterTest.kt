package com.example.personalassistant.feature.timetable.data.local

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 30 P6.3：`CourseDao.observeBySessionDay` 的**学期过滤 SQL 形状**守卫。
 *
 * ## 为什么要有这个文件
 *
 * `observeBySessionDay` 以前只有 `WHERE s.dayOfWeek = :dayOfWeek` —— **没有学期过滤**，
 * 用户有多个学期时，「周三第 3 节有哪些课」会把所有学期周三第 3 节的课全查出来。
 * 本轮在 SQL 层补上了学期过滤（修 P1 遗留 R6）。
 *
 * 真 SQL 的行为由 androidTest
 * （`com.example.personalassistant.feature.timetable.data.local.CourseDaoTest`）在
 * **真实 SQLite** 上验 —— 但那需要设备，没有设备的 CI 跑不了。
 * 所以这里补一层 **JVM 形状守卫**：只要有人把学期谓词删掉，JVM 单测就会红。
 *
 * ## ⚠️ 为什么读**源码文件**而不是反射读 `@Query` 注解
 *
 * `androidx.room.Query` 的保留策略是 **CLASS**（不是 RUNTIME）——
 * 字节码里是 `RuntimeInvisibleAnnotations`，**运行期反射根本读不到它**
 * （跟 `@ColumnInfo` 同款坑，见
 * [com.example.personalassistant.core.database.Migration_23_24Test] 的说明）。
 * 所以只能读源文件。同款做法见 `Migration_23_24Test.roomSchemaFile()`
 * （从磁盘读 Room 导出的 schema JSON）。
 *
 * 这类断言只守**形状**（谓词在不在），守不住「SQL 算得对不对」——
 * 后者归 androidTest 管。两者合起来才是完整的守卫。
 */
class CourseDaoSemesterFilterTest {

    // ===== 形状：学期谓词必须在 =====
    @Test
    fun `observeBySessionDay 的查询带学期过滤`() {
        val query = observeBySessionDayQuery()
        assertTrue(
            "observeBySessionDay 必须有学期过滤，实际 SQL：\n$query",
            query.contains("(:semester IS NULL OR c.semester = :semester)"),
        )
    }

    @Test
    fun `observeBySessionDay 的签名带可空学期参数`() {
        val source = courseDaoSource().readText()
        assertTrue(
            "observeBySessionDay 的签名必须带 semester 参数",
            source.contains("fun observeBySessionDay(semester: String?, dayOfWeek: Int)"),
        )
    }

    // ===== 口径：严格相等，不放行「没归学期」的课 =====

    @Test
    fun `observeBySessionDay 不放行没归学期的课`() {
        // ⚠️ 刻意**不用** `OR c.semester IS NULL` —— 那会让本方法与日历页
        // （observeBySessionDays + 内存层 isInCurrentSemester）口径分叉。
        // 理由见 CourseDao.observeBySessionDay 的 KDoc。
        val query = observeBySessionDayQuery()
        assertTrue(
            "不能用「OR c.semester IS NULL」——没归学期的课不该混进某个学期，实际 SQL：\n$query",
            !query.contains("c.semester IS NULL"),
        )
    }

    // ===== 回归：星期过滤不能被顺手弄丢 =====

    @Test
    fun `observeBySessionDay 仍然按星期几过滤`() {
        val query = observeBySessionDayQuery()
        assertTrue(
            "星期过滤必须保留，实际 SQL：\n$query",
            query.contains("WHERE s.dayOfWeek = :dayOfWeek"),
        )
    }

    // ===== helpers =====

    /** `observeBySessionDay` 那条 `@Query` 的 SQL 文本（空白已折叠） */
    private fun observeBySessionDayQuery(): String {
        val source = courseDaoSource().readText()
        // 用带括号的签名定位，避免撞上 observeBySessionDays
        val fnIndex = source.indexOf(FN_SIGNATURE)
        check(fnIndex >= 0) { "CourseDao.kt 里找不到「$FN_SIGNATURE」" }
        val queryIndex = source.lastIndexOf("@Query(", fnIndex)
        check(queryIndex >= 0) { "「$FN_SIGNATURE」上方找不到 @Query" }
        return source.substring(queryIndex, fnIndex).replace(Regex("\\s+"), " ").trim()
    }

    /**
     * 定位 `CourseDao.kt` 源文件。
     *
     * Gradle 单元测试的工作目录默认是**模块目录**（`app/`），
     * 但不同 IDE / 运行方式可能不同，所以多试几个位置。
     */
    private fun courseDaoSource(): File {
        val candidates = listOf(
            File(SOURCE_PATH),        // 工作目录 = app/
            File("app/$SOURCE_PATH"), // 工作目录 = 仓库根
            File("../$SOURCE_PATH"),  // 工作目录 = app 的子目录
        )
        return candidates.firstOrNull { it.isFile }
            ?: error(
                "找不到 CourseDao.kt（$SOURCE_PATH），已尝试：" +
                    candidates.joinToString("；") { it.absolutePath },
            )
    }

    private companion object {
        const val FN_SIGNATURE = "fun observeBySessionDay("
        const val SOURCE_PATH =
            "src/main/java/com/example/personalassistant/feature/timetable/data/local/CourseDao.kt"
    }
}
