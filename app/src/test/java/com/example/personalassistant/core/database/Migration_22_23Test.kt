package com.example.personalassistant.core.database

import com.example.personalassistant.core.academic.CourseRecordDefaults
import com.example.personalassistant.core.academic.CourseRecordType
import com.example.personalassistant.core.academic.GpaRule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 30：Migration 22 → 23 的 DDL 断言
 *
 * 为什么要测这个：Room 在**运行期**才校验「迁移出来的表」与「Entity 声明的表」是否一致，
 * 编译期看不出来 —— DDL 写错一个字符就是线上用户一升级就崩。
 * 所以把关键片段断言在 JVM 单测里。
 *
 * ## 三层守卫
 *
 * 1. **DDL 形状**（本文件）：建表语句、索引、外键逐条断言
 * 2. **与 Room 生成的 schema 逐字比对**（本文件）：迁移的建表语句 vs Room 自己生成的
 *    `23.json` 里的 `createSql` —— 这比单比 `defaultValue` **更强**：
 *    列名 / 类型 / NOT NULL / DEFAULT / 外键子句全都比到了
 * 3. **真跑迁移**（androidTest 的 `Migration_22_23Test`）：真实 SQLite + Room schema 校验
 *
 * ## ⚠️ 为什么用「Room 生成的 schema 文件」而不是「反射读 `@ColumnInfo`」
 *
 * `@ColumnInfo` 的保留策略是 **CLASS**（不是 RUNTIME）—— 字节码里是
 * `RuntimeInvisibleAnnotations`，**运行期反射根本读不到它**（`getAnnotation` 恒为 null）。
 * 这条路走不通，别再试了。
 *
 * 而 `app/schemas/.../23.json` 是 **KSP 从 Entity 生成**的 ——
 * 它记录的正是「Room 运行期会拿来校验迁移结果」的那份表结构。
 * 拿它当基准，既避开了反射的坑，又比手写 defaultValue 清单更难漂移。
 *
 * ## 老数据搬迁为什么能在 JVM 测
 *
 * 搬迁的判定逻辑抽成了**纯函数** [buildCourseRecordSeeds]（输入老课程行，输出待写的记录行），
 * 所以「有 gradePoint 的课 → 生成 INITIAL 记录」「credit 为 null 的课 → 不生成记录」
 * 这些规则不需要真数据库就能测 —— 真跑的部分留给 androidTest。
 */
class Migration_22_23Test {

    // ===== DDL 形状 =====

    @Test
    fun `建表语句建出 course_records`() {
        val sql = migration22To23Statements().first { it.contains("CREATE TABLE") }
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS `course_records`"))
    }

    @Test
    fun `建表语句包含全部八列且类型正确`() {
        val sql = createCourseRecordsTableSql()
        // Long → INTEGER；Double → REAL；String → TEXT
        assertTrue(sql.contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"))
        assertTrue(sql.contains("`courseId` INTEGER NOT NULL"))
        assertTrue(sql.contains("`semester` TEXT NOT NULL"))
        assertTrue(sql.contains("`score` REAL NOT NULL"))
        assertTrue(sql.contains("`credit` REAL NOT NULL"))
        assertTrue(sql.contains("`type` TEXT NOT NULL"))
        assertTrue(sql.contains("`recordedAt` INTEGER NOT NULL"))
        assertTrue(sql.contains("`note` TEXT"))
    }

    @Test
    fun `表里没有 gradePoint 列`() {
        // 绩点实时换算，不落库（存了快照就与「改制式后按新规则重算」的语义打架）
        assertTrue(
            "成绩记录表不得有 gradePoint 列",
            !createCourseRecordsTableSql().contains("gradePoint"),
        )
    }

    @Test
    fun `外键指向 courses 且删课连带删`() {
        val sql = createCourseRecordsTableSql()
        assertTrue(sql.contains("FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`)"))
        assertTrue(sql.contains("ON UPDATE NO ACTION ON DELETE CASCADE"))
    }

    @Test
    fun `建出 courseId 单列索引`() {
        val sql = migration22To23Statements().first { it.contains("index_course_records_courseId`") }
        assertTrue(sql.contains("CREATE INDEX IF NOT EXISTS `index_course_records_courseId`"))
        assertTrue(sql.contains("ON `course_records` (`courseId`)"))
    }

    @Test
    fun `建出 courseId 与 recordedAt 复合索引`() {
        val sql = migration22To23Statements()
            .first { it.contains("index_course_records_courseId_recordedAt`") }
        assertTrue(sql.contains("CREATE INDEX IF NOT EXISTS `index_course_records_courseId_recordedAt`"))
        assertTrue(sql.contains("ON `course_records` (`courseId`, `recordedAt`)"))
    }

    @Test
    fun `恰好三条语句——建表加两条索引`() {
        assertEquals(3, migration22To23Statements().size)
    }

    @Test
    fun `不删表`() {
        migration22To23Statements().forEach {
            assertTrue("本次迁移不得删表：$it", !it.contains("DROP TABLE"))
        }
    }

    @Test
    fun `不删数据`() {
        migration22To23Statements().forEach {
            assertTrue("本次迁移不得删数据：$it", !it.contains("DELETE FROM"))
        }
    }

    @Test
    fun `不动 courses 表结构`() {
        // 本次迁移只新建一张表，courses 表一行都不碰
        migration22To23Statements().forEach {
            assertTrue("本次迁移不得 ALTER courses 表：$it", !it.contains("ALTER TABLE `courses`"))
        }
    }

    @Test
    fun `搬迁用带参数绑定的 INSERT 而不是字符串拼接`() {
        // 学期名里带单引号时，字符串拼接会直接把 SQL 拼炸
        val sql = insertCourseRecordSql()
        assertTrue(sql.contains("INSERT INTO `course_records`"))
        assertTrue(sql.contains("VALUES (?, ?, ?, ?, ?, ?, ?)"))
        assertTrue("INSERT 不得内联字面量", !sql.contains("'"))
    }

    // ===== 与 Room 生成的 schema 逐字比对 =====

    @Test
    fun `迁移的建表语句与 Room 生成的 DDL 完全一致`() {
        // Room 运行期就是拿这个 createSql 跟迁移出来的表比 —— 这里提前把它比掉
        val expected = roomSchemaCreateSql().replace("\${TABLE_NAME}", COURSE_RECORDS_TABLE)
        assertEquals(
            "迁移的建表语句必须与 Room 生成的 DDL 完全一致（列名 / 类型 / NOT NULL / DEFAULT / 外键）",
            normalizeSql(expected),
            normalizeSql(createCourseRecordsTableSql()),
        )
    }

    @Test
    fun `defaultValue 双向比对——Room schema 与迁移 SQL 必须逐字一致`() {
        val roomDefaults = roomSchemaFieldDefaults()
        val sqlDefaults = parseColumnDefaults(createCourseRecordsTableSql())

        // ① 列集合必须完全一致（多一列 / 少一列都算漂移）
        assertEquals(
            "Room schema 的列与迁移 SQL 的列必须完全一致",
            roomDefaults.keys.sorted(),
            sqlDefaults.keys.sorted(),
        )

        // ② 每一列的 defaultValue 必须逐字一致（**双向**：
        //    数据库有 DEFAULT 而实体没声明 / 实体声明了而数据库没有，Room 2.6 都判不匹配）
        roomDefaults.forEach { (column, roomDefault) ->
            assertEquals(
                "列 $column 的 defaultValue 两侧必须逐字一致",
                roomDefault,
                sqlDefaults[column],
            )
        }
    }

    @Test
    fun `迁移 SQL 不得给任何一列写 DEFAULT`() {
        // 实体上没有 @ColumnInfo(defaultValue = ...)，Room 生成的 schema 里也没有 DEFAULT。
        // 多写一个 DEFAULT 就是运行期 `Migration didn't properly handle: course_records`。
        val defaults = parseColumnDefaults(createCourseRecordsTableSql())
        assertTrue(
            "迁移 SQL 里不应出现任何 DEFAULT，实际：$defaults",
            defaults.values.none { it != null },
        )
        assertTrue(
            "建表语句里不应出现 DEFAULT 关键字",
            !createCourseRecordsTableSql().contains("DEFAULT"),
        )
    }

    @Test
    fun `Room schema 的列名与迁移 SQL 一一对应`() {
        assertEquals(
            listOf(
                "courseId", "credit", "id", "note", "recordedAt", "score", "semester", "type",
            ),
            roomSchemaFieldDefaults().keys.sorted(),
        )
    }

    @Test
    fun `Room schema 的索引与迁移 SQL 一一对应`() {
        val roomIndices = roomSchemaElement()["indices"]!!.jsonArray
            .map { it.jsonObject["name"]!!.jsonPrimitive.content }
            .sorted()
        assertEquals(
            listOf(
                "index_course_records_courseId",
                "index_course_records_courseId_recordedAt",
            ),
            roomIndices,
        )
    }

    // ===== 老数据搬迁（纯函数层） =====

    @Test
    fun `有 gradePoint 的课生成 INITIAL 记录`() {
        val seeds = buildCourseRecordSeeds(
            listOf(
                LegacyCourseGrade(
                    courseId = 1L,
                    semester = "2025-2026-1",
                    gradePoint = 4.0,
                    credit = 4.0,
                    updatedAt = 1000L,
                ),
            ),
        )

        assertEquals(1, seeds.size)
        val seed = seeds.first()
        assertEquals(1L, seed.courseId)
        assertEquals("2025-2026-1", seed.semester)
        assertEquals(90.0, seed.score, 0.0001)   // 4.0 绩点反查 = 90（该段下界）
        assertEquals(4.0, seed.credit, 0.0001)
        assertEquals(CourseRecordType.INITIAL.storageValue, seed.type)
        assertEquals(1000L, seed.recordedAt)
    }

    @Test
    fun `credit 为 null 的课不生成记录`() {
        // 没有学分就不参与加权；插一条 credit=0 的记录只会污染加权平均
        val seeds = buildCourseRecordSeeds(
            listOf(
                LegacyCourseGrade(
                    courseId = 1L,
                    semester = "2025-2026-1",
                    gradePoint = 4.0,
                    credit = null,
                    updatedAt = 1000L,
                ),
            ),
        )
        assertTrue("credit 为 null 的课不应生成记录", seeds.isEmpty())
    }

    @Test
    fun `gradePoint 为 null 的课不生成记录`() {
        val seeds = buildCourseRecordSeeds(
            listOf(
                LegacyCourseGrade(
                    courseId = 1L,
                    semester = "2025-2026-1",
                    gradePoint = null,
                    credit = 4.0,
                    updatedAt = 1000L,
                ),
            ),
        )
        assertTrue("没有成绩的课不应生成记录", seeds.isEmpty())
    }

    @Test
    fun `credit 小于等于 0 的课不生成记录`() {
        val seeds = buildCourseRecordSeeds(
            listOf(
                LegacyCourseGrade(2L, "2025-2026-1", 4.0, 0.0, 1000L),
                LegacyCourseGrade(3L, "2025-2026-1", 4.0, -1.0, 1000L),
            ),
        )
        assertTrue("学分 ≤ 0 的课不应生成记录", seeds.isEmpty())
    }

    @Test
    fun `绩点反查不出分数时不生成记录`() {
        // 绩点 0.0（不及格）在默认 4.0 制里没有对应分数段 → 反查返回 null
        // 绩点 3.5（非标准制式）同样反查不出
        val seeds = buildCourseRecordSeeds(
            listOf(
                LegacyCourseGrade(1L, "2025-2026-1", 0.0, 4.0, 1000L),
                LegacyCourseGrade(2L, "2025-2026-1", 3.5, 4.0, 1000L),
            ),
        )
        assertTrue("反查不出分数的课不应生成记录", seeds.isEmpty())
    }

    @Test
    fun `学期为 null 时填占位学期名`() {
        val seeds = buildCourseRecordSeeds(
            listOf(LegacyCourseGrade(1L, null, 4.0, 4.0, 1000L)),
        )
        assertEquals(1, seeds.size)
        assertEquals(CourseRecordDefaults.UNKNOWN_SEMESTER, seeds.first().semester)
    }

    @Test
    fun `迁移出的记录带近似值说明`() {
        val seeds = buildCourseRecordSeeds(
            listOf(LegacyCourseGrade(1L, "2025-2026-1", 4.0, 4.0, 1000L)),
        )
        val note = seeds.first().note
        assertNotNull(note)
        assertTrue("备注必须说明分数是近似值", note!!.contains("近似值"))
    }

    @Test
    fun `搬迁后的绩点能原样还原——GPA 不变`() {
        // 反查取的是「分数段下界」，但换算回去必须得到原来的绩点，
        // 否则迁移前后的 GPA 就对不上了
        listOf(4.0, 3.0, 2.0, 1.0).forEach { gradePoint ->
            val seed = buildCourseRecordSeeds(
                listOf(LegacyCourseGrade(1L, "2025-2026-1", gradePoint, 4.0, 1000L)),
            ).first()
            assertEquals(
                "绩点 $gradePoint 反查再换算必须回到 $gradePoint",
                gradePoint,
                GpaRule.DEFAULT.scoreToGradePoint(seed.score),
                0.0001,
            )
        }
    }

    @Test
    fun `多条老课程各搬各的`() {
        val seeds = buildCourseRecordSeeds(
            listOf(
                LegacyCourseGrade(1L, "2025-2026-1", 4.0, 4.0, 1000L),
                LegacyCourseGrade(2L, "2025-2026-2", 3.0, 2.0, 2000L),
                LegacyCourseGrade(3L, "2025-2026-2", null, 2.0, 3000L),
            ),
        )
        assertEquals(2, seeds.size)
        assertEquals(1L, seeds[0].courseId)
        assertEquals(2L, seeds[1].courseId)
        assertEquals(80.0, seeds[1].score, 0.0001) // 3.0 绩点反查 = 80
        assertEquals(2.0, seeds[1].credit, 0.0001)
    }

    // ===== 版本 =====

    @Test
    fun `迁移版本号是 22 到 23`() {
        assertEquals(22, MIGRATION_22_23.startVersion)
        assertEquals(23, MIGRATION_22_23.endVersion)
    }

    @Test
    fun `App 数据库版本已经升到 23`() {
        // Phase 30 记账改造又升到了 v24 —— 这里只保证「不低于 23」，
        // 精确的当前版本由最新那个迁移的测试守（Migration_23_24Test）。
        assertTrue(APP_DATABASE_VERSION >= 23)
    }

    @Test
    fun `新迁移已注册进 ALL_MIGRATIONS`() {
        assertTrue(
            "MIGRATION_22_23 必须注册进 ALL_MIGRATIONS，否则老用户升级时 Room 找不到迁移",
            AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_22_23 },
        )
    }

    // ===== helpers =====

    /**
     * 解析建表语句里每一列的 DEFAULT 字面量（没有 DEFAULT 的列 → null）
     *
     * 只认「列定义」那一行，`FOREIGN KEY(...)` 子句整段剔除
     * （它内部也有逗号，直接按逗号切会切碎）。
     */
    private fun parseColumnDefaults(createSql: String): Map<String, String?> {
        val body = createSql.substringAfter("(", "").substringBeforeLast(")")
            .substringBefore("FOREIGN KEY")
        return body.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .associate { definition ->
                val columnName = definition.substringBefore(" ").trim().trim('`')
                val defaultMatch = Regex(
                    """\bDEFAULT\s+(.+)$""",
                    RegexOption.IGNORE_CASE,
                ).find(definition)
                columnName to defaultMatch?.groupValues?.get(1)?.trim()
            }
    }

    /**
     * 折叠所有连续空白，让多行 SQL 与单行 SQL 能直接比
     *
     * 额外把括号内侧的空白也去掉 —— Room 的 createSql 是单行的
     * （`course_records` 后面直接跟 `(`），而迁移的建表语句是缩进多行的。
     */
    private fun normalizeSql(sql: String): String = sql
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\s*\\(\\s*"), "(")
        .replace(Regex("\\s*\\)\\s*"), ")")
        .trim()

    /** Room 导出的 schema 快照里 `course_records` 那一段 */
    private fun roomSchemaElement(): kotlinx.serialization.json.JsonObject {
        val root = Json.parseToJsonElement(roomSchemaFile().readText()).jsonObject
        val database = root["database"]!!.jsonObject
        return database["entities"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["tableName"]!!.jsonPrimitive.content == COURSE_RECORDS_TABLE }
    }

    /** Room 生成的 `course_records` 建表语句 */
    private fun roomSchemaCreateSql(): String =
        roomSchemaElement()["createSql"]!!.jsonPrimitive.content

    /** Room 生成的每一列的 defaultValue（没有默认值的列 → null） */
    private fun roomSchemaFieldDefaults(): Map<String, String?> =
        roomSchemaElement()["fields"]!!.jsonArray
            .associate { field ->
                val obj = field.jsonObject
                obj["columnName"]!!.jsonPrimitive.content to
                    obj["defaultValue"]?.jsonPrimitive?.content
            }

    /**
     * 定位 Room 导出的 schema 文件
     *
     * Gradle 单元测试的工作目录默认是**模块目录**（`app/`），
     * 但不同 IDE / 运行方式可能不同，所以多试几个位置。
     */
    private fun roomSchemaFile(): File {
        val relative = "schemas/$SCHEMA_DIR/$SCHEMA_VERSION.json"
        val candidates = listOf(
            File(relative),                 // 工作目录 = app/
            File("app/$relative"),          // 工作目录 = 仓库根
            File("../$relative"),           // 工作目录 = app 的子目录
        )
        return candidates.firstOrNull { it.isFile }
            ?: error(
                "找不到 Room schema 文件 $relative，已尝试：" +
                    candidates.joinToString("；") { it.absolutePath },
            )
    }

    private companion object {
        const val SCHEMA_DIR = "com.example.personalassistant.core.database.AppDatabase"
        const val SCHEMA_VERSION = "23"
    }
}
