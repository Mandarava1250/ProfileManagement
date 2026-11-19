package com.example.personalassistant.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.personalassistant.core.academic.CourseRecordDefaults
import com.example.personalassistant.core.academic.CourseRecordType
import com.example.personalassistant.core.academic.GpaRule

/**
 * Migration 22 → 23：新建成绩记录表 `course_records`（Phase 30 学业链 · 数据层）
 *
 * ## 目标
 *
 * 1. 新建一张表 `course_records`（一门课的**每一次**成绩）
 * 2. 把存量 `courses` 的成绩搬成一条 `INITIAL` 记录（老数据零损失）
 *
 * ## 为什么要有这张表
 *
 * 改造前：一门课 = 一个成绩（`courses.gradePoint` 一个数字），改一次历史就没了。
 * 改造后：一门课 = N 条成绩记录（期初 / 期中 / 期末 / 补考），
 * 「初学成绩 vs 现有成绩」的对比就建立在这上面。
 *
 * ## ⚠️ 新表形状必须与 Room 生成的 DDL 逐字一致
 *
 * Room 在编译期生成 `23.json`（schema 快照），运行期靠 `TableInfo` 比对
 * 「迁移出来的表」与「Entity 声明的表」—— 不一致就抛
 * `Migration didn't properly handle: course_records`。
 *
 * 要点：
 * - `id` 用 `INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL`（对应 `autoGenerate = true`）
 * - Long → `INTEGER NOT NULL`；Double → `REAL NOT NULL`；String → `TEXT NOT NULL`
 * - ⚠️ **任何一列都不要写 DEFAULT** —— 实体上没有 `@ColumnInfo(defaultValue = ...)`，
 *   Room 生成的 23.json 里就没有 DEFAULT，两边必须一致（Room 2.6 的比对是**双向**的：
 *   数据库有 DEFAULT 而实体没声明，同样算不匹配）
 * - 索引名用 Room 的命名规则 `index_course_records_<cols>`
 * - 外键 `ON UPDATE NO ACTION ON DELETE CASCADE`（删课连带清记录）
 *
 * ## 老数据怎么搬（**最容易做错的一步**）
 *
 * 存量成绩只存在于 `courses.gradePoint` / `courses.credit`。搬运规则：
 *
 * | 老数据 | 搬成什么 | 为什么 |
 * |---|---|---|
 * | `gradePoint` 为 null | **不搬** | 没成绩可搬 |
 * | `credit` 为 null | **不搬** | 没有学分就不参与加权；插一条 credit=0 的记录只会污染加权平均 |
 * | `credit` ≤ 0 | **不搬** | 同上（与 `CalculateGpaUseCase`「学分 ≤ 0 不参与」的既有口径一致） |
 * | `gradePoint` 反查不出分数 | **不搬** | 见下 |
 *
 * ### 反查分数这一步为什么用 Kotlin 而不是 SQL
 *
 * `score = GpaRule.DEFAULT.gradePointToMinScore(gradePoint)` —— 这是**规则驱动的反查**，
 * SQL 写不出来（硬编码成 CASE 表达式的话，规则一改 SQL 就对不上）。
 * 所以迁移把「读老数据 → 算 → 写新表」拆成两步：
 * SQL 只负责读（`SELECT id, semester, gradePoint, credit, updatedAt FROM courses`），
 * 算的部分是**纯函数** [buildCourseRecordSeeds]（JVM 单测直接测），写回用带参数的 INSERT。
 *
 * ### ⚠️ 反查是**近似值**，且**反查不出来就不搬**
 *
 * `gradePointToMinScore(4.0)` 返回 **90** —— 那是「4.0 绩点所在分数段的下界」，
 * 不是用户的真实分数。用户当年考的是 85 还是 92，老库里根本没这个信息，
 * 只能取一个代表值（取该绩点对应分数段里**最高**的下界 = 90）。
 *
 * 好消息是**它能原样还原**：`scoreToGradePoint(90) = 4.0` —— 绩点不变，
 * 所以迁移前后 GPA **完全一致**（前提是规则没改）。
 *
 * 反查不出来的情况（绩点 0.0 = 不及格；绩点 3.5 = 非标准制式）：
 * `gradePointToMinScore` 返回 `null` → **不搬这条**。
 * 这不是数据丢失 —— 这门课还有 `courses.gradePoint` / `courses.credit`，
 * 计算层在「这门课没有成绩记录」时会**回落到 courses**（见
 * [com.example.personalassistant.feature.me.domain.usecase.CalculateGpaUseCase]），
 * GPA 一点不变。反过来说，**硬造一个分数**（比如 0）才会让 GPA 变 —— 那是更糟的错。
 *
 * 搬过去的记录 `note` 里写明了「这是反查出来的近似值，可改成真实分数」。
 *
 * ## 幂等
 *
 * 建表 / 建索引用 `CREATE ... IF NOT EXISTS`；迁移在 SQLite 里只跑一次，不重复执行。
 *
 * ⚠️ 一旦发布不允许删除或修改。
 */
val MIGRATION_22_23 = object : Migration(22, 23) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // ① 先建表建索引
        migration22To23Statements().forEach { database.execSQL(it) }
        // ② 再搬老数据（表必须先存在）
        backfillCourseRecordsFromCourses(database)
    }
}

/** 成绩记录表名 */
internal const val COURSE_RECORDS_TABLE = "course_records"

/**
 * 迁移写下的那条记录的备注
 *
 * 明说「这是反查出来的近似值，用户可以改成真实分数」——
 * 不说的话，用户会以为这就是当年的真实考分。
 */
internal const val MIGRATED_RECORD_NOTE: String =
    "由 v22 迁移自动生成：分数是按默认 4.0 制从绩点反查的近似值，请改成真实分数"

/**
 * 迁移语句序列（抽成函数供 JVM 单测逐条断言 —— 沿用 [MIGRATION_21_22] 的做法）。
 *
 * ⚠️ 这里只放**建表建索引**的 DDL。老数据搬运不在这里 ——
 * 它需要「读 → 算 → 写」三步，算的那步是 Kotlin（[buildCourseRecordSeeds]）。
 */
internal fun migration22To23Statements(): List<String> = buildList {
    add(createCourseRecordsTableSql())
    add(createCourseRecordsIndexCourseIdSql())
    add(createCourseRecordsIndexCourseIdRecordedAtSql())
}

/**
 * v23 的 `course_records` 目标表结构（**必须与 Room 生成的形状逐字一致**）。
 *
 * ⚠️ 任何一列都**不要**加 DEFAULT —— 实体上没有 `@ColumnInfo(defaultValue = ...)`，
 * Room 生成的 23.json 里也没有 DEFAULT。多写一个 DEFAULT 就是运行期闪退。
 */
internal fun createCourseRecordsTableSql(): String = """
    CREATE TABLE IF NOT EXISTS `$COURSE_RECORDS_TABLE` (
        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        `courseId` INTEGER NOT NULL,
        `semester` TEXT NOT NULL,
        `score` REAL NOT NULL,
        `credit` REAL NOT NULL,
        `type` TEXT NOT NULL,
        `recordedAt` INTEGER NOT NULL,
        `note` TEXT,
        FOREIGN KEY(`courseId`) REFERENCES `$COURSES_TABLE`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
    )
""".trimIndent()

/** 单列索引：按 courseId 查（删课连带删、某门课的全部记录） */
internal fun createCourseRecordsIndexCourseIdSql(): String =
    "CREATE INDEX IF NOT EXISTS `index_course_records_courseId` " +
        "ON `$COURSE_RECORDS_TABLE` (`courseId`)"

/**
 * 复合索引：`(courseId, recordedAt)`
 *
 * 「取某门课按时间排的记录」是最高频的查询 —— 对比「初学 vs 现有」、
 * 算加权统计、渲染成绩列表都走它。
 */
internal fun createCourseRecordsIndexCourseIdRecordedAtSql(): String =
    "CREATE INDEX IF NOT EXISTS `index_course_records_courseId_recordedAt` " +
        "ON `$COURSE_RECORDS_TABLE` (`courseId`, `recordedAt`)"

/** 搬迁用的 INSERT（带参数绑定，不用字符串拼接 —— 学期名里有引号也不会炸） */
internal fun insertCourseRecordSql(): String =
    "INSERT INTO `$COURSE_RECORDS_TABLE` " +
        "(`courseId`, `semester`, `score`, `credit`, `type`, `recordedAt`, `note`) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?)"

/**
 * 一条老课程的成绩（`courses` 表里的相关列）
 *
 * @param semester 老课程的学期名；`null` = 这门课没归任何学期
 * @param gradePoint 老课程的绩点；`null` = 没填成绩
 * @param credit 老课程的学分；`null` = 没填学分
 */
internal data class LegacyCourseGrade(
    val courseId: Long,
    val semester: String?,
    val gradePoint: Double?,
    val credit: Double?,
    val updatedAt: Long,
)

/**
 * 一条待写入的成绩记录（[buildCourseRecordSeeds] 的产物）
 *
 * @param type 记录类型的**存储字符串**（`INITIAL` 等），不是枚举 —— 写入层只认字符串
 */
internal data class CourseRecordSeed(
    val courseId: Long,
    val semester: String,
    val score: Double,
    val credit: Double,
    val type: String,
    val recordedAt: Long,
    val note: String?,
)

/**
 * 把老课程的成绩换算成待写入的成绩记录（**纯函数** —— JVM 单测直接测它）
 *
 * ## 搬运规则（逐条都有理由）
 *
 * 1. `gradePoint` 为 null → **不搬**（没成绩）
 * 2. `credit` 为 null → **不搬**（没有学分就不参与加权，插 credit=0 的记录会污染加权平均）
 * 3. `credit` ≤ 0 → **不搬**（同上；与 `CalculateGpaUseCase`「学分 ≤ 0 不参与」的既有口径一致）
 * 4. `gradePoint` 反查不出分数 → **不搬**（绩点 0.0 = 不及格、3.5 = 非标准制式；
 *    不搬则该课回落到 `courses.gradePoint` 参与 GPA，GPA 不变；硬造分数反而会改掉 GPA）
 * 5. `semester` 为 null → 填占位值 [CourseRecordDefaults.UNKNOWN_SEMESTER]
 * 6. `recordedAt` = 老课程的 `updatedAt`（迁移时刻的课程更新时间 —— 至少是个确定值）
 * 7. `type` 一律 `INITIAL`（老库里只有一个成绩，它就是「初学」）
 *
 * @param legacyCourses 老课程的成绩行
 * @param rule 反查用的规则；默认 4.0 制（与 `GpaRule.DEFAULT` 一致）
 */
internal fun buildCourseRecordSeeds(
    legacyCourses: List<LegacyCourseGrade>,
    rule: GpaRule = GpaRule.DEFAULT,
): List<CourseRecordSeed> = legacyCourses.mapNotNull { legacy ->
    val gradePoint = legacy.gradePoint ?: return@mapNotNull null
    val credit = legacy.credit ?: return@mapNotNull null
    if (credit <= 0.0) return@mapNotNull null
    // 反查不出分数就不搬（理由见本函数的 KDoc 第 4 条）
    val score = rule.gradePointToMinScore(gradePoint) ?: return@mapNotNull null
    CourseRecordSeed(
        courseId = legacy.courseId,
        semester = legacy.semester ?: CourseRecordDefaults.UNKNOWN_SEMESTER,
        score = score.toDouble(),
        credit = credit,
        type = CourseRecordType.INITIAL.storageValue,
        recordedAt = legacy.updatedAt,
        note = MIGRATED_RECORD_NOTE,
    )
}

/**
 * 把老课程的成绩搬进 `course_records`
 *
 * 三步：**读**（一条 SQL 取全部课程）→ **算**（[buildCourseRecordSeeds] 纯函数）→ **写**（带参数 INSERT）。
 */
internal fun backfillCourseRecordsFromCourses(database: SupportSQLiteDatabase) {
    val legacyCourses = database.query(
        "SELECT id, semester, gradePoint, credit, updatedAt FROM courses",
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(
                    LegacyCourseGrade(
                        courseId = cursor.getLong(0),
                        semester = if (cursor.isNull(1)) null else cursor.getString(1),
                        gradePoint = if (cursor.isNull(2)) null else cursor.getDouble(2),
                        credit = if (cursor.isNull(3)) null else cursor.getDouble(3),
                        updatedAt = cursor.getLong(4),
                    ),
                )
            }
        }
    }

    buildCourseRecordSeeds(legacyCourses).forEach { seed ->
        database.execSQL(
            insertCourseRecordSql(),
            arrayOf(
                seed.courseId,
                seed.semester,
                seed.score,
                seed.credit,
                seed.type,
                seed.recordedAt,
                seed.note,
            ),
        )
    }
}
