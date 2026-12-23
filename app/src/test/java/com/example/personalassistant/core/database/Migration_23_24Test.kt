package com.example.personalassistant.core.database

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 30 记账改造：Migration 23 → 24 的 DDL 断言
 *
 * 为什么要测这个：Room 在**运行期**才校验「迁移出来的表」与「Entity 声明的表」是否一致，
 * 编译期看不出来 —— DDL 写错一个字符就是线上用户一升级就崩。
 * 所以把关键片段断言在 JVM 单测里。
 *
 * ## 三层守卫
 *
 * 1. **DDL 形状**（本文件）：建表语句、列类型、唯一索引、索引、外键逐条断言
 * 2. **与 Room 生成的 schema 逐字比对**（本文件）：迁移的建表语句 vs Room 自己生成的
 *    `24.json` 里的 `createSql` —— 这比单比 `defaultValue` **更强**：
 *    列名 / 类型 / NOT NULL / DEFAULT / 外键子句全都比到了
 * 3. **真跑迁移**（androidTest）：真实 SQLite + Room schema 校验
 *
 * ## ⚠️ 为什么用「Room 生成的 schema 文件」而不是「反射读 `@ColumnInfo`」
 *
 * `@ColumnInfo` 的保留策略是 **CLASS**（不是 RUNTIME）—— 字节码里是
 * `RuntimeInvisibleAnnotations`，**运行期反射根本读不到它**（`getAnnotation` 恒为 null）。
 * 这条路走不通，别再试了。
 *
 * 而 `app/schemas/.../24.json` 是 **KSP 从 Entity 生成**的 ——
 * 它记录的正是「Room 运行期会拿来校验迁移结果」的那份表结构。
 * 拿它当基准，既避开了反射的坑，又比手写 defaultValue 清单更难漂移。
 *
 * ## ⚠️ `accountId` 的 DEFAULT 是**唯一一个**
 *
 * 实体上声明了 `@ColumnInfo(defaultValue = "1")`（与 `categories` / `monthly_budgets` 一致），
 * 所以 Room 生成的 DDL 里 `accountId` 带 `DEFAULT 1`；
 * 其余四列实体上没声明 → DDL 里**一个 DEFAULT 都不能有**。
 * Room 2.6 的 defaultValue 比对是**双向**的：多写一个 DEFAULT 就报
 * `Migration didn't properly handle: category_budgets`。
 */
class Migration_23_24Test {

    // ===== DDL 形状 =====

    @Test
    fun `建表语句建出 category_budgets`() {
        val sql = migration23To24Statements().first { it.contains("CREATE TABLE") }
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS `category_budgets`"))
    }

    @Test
    fun `建表语句包含全部五列且类型正确`() {
        val sql = createCategoryBudgetsTableSql()
        // Long → INTEGER；Double → REAL；String → TEXT
        assertTrue(sql.contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"))
        assertTrue(sql.contains("`accountId` INTEGER NOT NULL DEFAULT 1"))
        assertTrue(sql.contains("`categoryId` INTEGER NOT NULL"))
        assertTrue(sql.contains("`yearMonth` TEXT NOT NULL"))
        assertTrue(sql.contains("`amount` REAL NOT NULL"))
    }

    @Test
    fun `只有 accountId 带 DEFAULT`() {
        val sql = createCategoryBudgetsTableSql()
        assertTrue(sql.contains("`accountId` INTEGER NOT NULL DEFAULT 1"))
        // 其余四列都**不得**带 DEFAULT ——
        // 实体上没声明 defaultValue，Room 生成的 24.json 里就没有；
        // 迁移这边多写一个 DEFAULT，两边对不上 → 运行期闪退。
        assertTrue(!sql.contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`categoryId` INTEGER NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`yearMonth` TEXT NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`amount` REAL NOT NULL DEFAULT"))
    }

    @Test
    fun `外键指向 categories 的复合键且删分类连带删`() {
        val sql = createCategoryBudgetsTableSql()
        // 复合外键：category_budgets.(accountId, categoryId) → categories.(accountId, id)
        //
        // 为什么用**复合**外键而不是单列 `categoryId → categories.id`：
        // `categories.id` 虽是自增主键（全局唯一），但复合外键把**账户**一起带上，
        // 这样「别的账户的分类 id」在数据库层面就插不进来 ——
        // 与 `transactions` 的既有写法保持一致，也让账户隔离由数据库兜底。
        assertTrue(sql.contains("FOREIGN KEY(`accountId`, `categoryId`) REFERENCES `categories`(`accountId`, `id`)"))
        // 外键动作必须与 Entity 声明一致：Entity 没写 onUpdate → Room 默认 NO ACTION
        // （写 CASCADE 的话，迁移出来的表与 Room 生成的 24.json 对不上 → 运行期崩）
        assertTrue(sql.contains("ON UPDATE NO ACTION ON DELETE CASCADE"))
    }

    @Test
    fun `建出 accountId categoryId yearMonth 唯一索引`() {
        val sql = migration23To24Statements()
            .first { it.contains("index_category_budgets_accountId_categoryId_yearMonth`") }
        assertTrue(sql.contains("CREATE UNIQUE INDEX IF NOT EXISTS `index_category_budgets_accountId_categoryId_yearMonth`"))
        assertTrue(sql.contains("ON `category_budgets` (`accountId`, `categoryId`, `yearMonth`)"))
    }

    @Test
    fun `建出 categoryId 单列索引`() {
        val sql = migration23To24Statements().first { it.contains("index_category_budgets_categoryId`") }
        assertTrue(sql.contains("CREATE INDEX IF NOT EXISTS `index_category_budgets_categoryId`"))
        assertTrue(sql.contains("ON `category_budgets` (`categoryId`)"))
    }

    @Test
    fun `建出 accountId yearMonth 复合索引`() {
        val sql = migration23To24Statements()
            .first { it.contains("index_category_budgets_accountId_yearMonth`") }
        assertTrue(sql.contains("CREATE INDEX IF NOT EXISTS `index_category_budgets_accountId_yearMonth`"))
        assertTrue(sql.contains("ON `category_budgets` (`accountId`, `yearMonth`)"))
    }

    @Test
    fun `恰好四条语句——建表加三条索引`() {
        assertEquals(4, migration23To24Statements().size)
    }

    @Test
    fun `不删表`() {
        migration23To24Statements().forEach {
            assertTrue("本次迁移不得删表：$it", !it.contains("DROP TABLE"))
        }
    }

    @Test
    fun `不删数据`() {
        migration23To24Statements().forEach {
            assertTrue("本次迁移不得删数据：$it", !it.contains("DELETE FROM"))
        }
    }

    @Test
    fun `不动 categories 表结构`() {
        // 本次迁移只新建一张表，categories 表一行都不碰
        migration23To24Statements().forEach {
            assertTrue("本次迁移不得 ALTER categories 表：$it", !it.contains("ALTER TABLE `categories`"))
        }
    }

    @Test
    fun `不搬老数据`() {
        // 老库里没有「分类预算」这个概念（功能是新的），没什么可搬的
        migration23To24Statements().forEach {
            assertTrue("本次迁移不得搬数据：$it", !it.contains("INSERT INTO"))
        }
    }

    @Test
    fun `建表与索引都带 IF NOT EXISTS`() {
        migration23To24Statements().forEach {
            assertTrue("语句必须幂等：$it", it.contains("IF NOT EXISTS"))
        }
    }

    // ===== 与 Room 生成的 schema 逐字比对 =====

    @Test
    fun `迁移的建表语句与 Room 生成的 DDL 完全一致`() {
        // Room 运行期就是拿这个 createSql 跟迁移出来的表比 —— 这里提前把它比掉
        val expected = roomSchemaCreateSql().replace("\${TABLE_NAME}", CATEGORY_BUDGETS_TABLE)
        assertEquals(
            "迁移的建表语句必须与 Room 生成的 DDL 完全一致（列名 / 类型 / NOT NULL / DEFAULT / 外键）",
            normalizeSql(expected),
            normalizeSql(createCategoryBudgetsTableSql()),
        )
    }

    @Test
    fun `defaultValue 双向比对——Room schema 与迁移 SQL 必须逐字一致`() {
        val roomDefaults = roomSchemaFieldDefaults()
        val sqlDefaults = parseColumnDefaults(createCategoryBudgetsTableSql())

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
    fun `Room schema 的列名与迁移 SQL 一一对应`() {
        assertEquals(
            listOf("accountId", "amount", "categoryId", "id", "yearMonth"),
            roomSchemaFieldDefaults().keys.sorted(),
        )
    }

    @Test
    fun `Room schema 的列类型与迁移 SQL 一一对应`() {
        val affinities = roomSchemaElement()["fields"]!!.jsonArray
            .associate { field ->
                val obj = field.jsonObject
                obj["columnName"]!!.jsonPrimitive.content to obj["affinity"]!!.jsonPrimitive.content
            }
        assertEquals("INTEGER", affinities["id"])
        assertEquals("INTEGER", affinities["accountId"])
        assertEquals("INTEGER", affinities["categoryId"])
        assertEquals("TEXT", affinities["yearMonth"])
        assertEquals("REAL", affinities["amount"])
    }

    @Test
    fun `Room schema 的列都 NOT NULL`() {
        roomSchemaElement()["fields"]!!.jsonArray.forEach { field ->
            val obj = field.jsonObject
            assertEquals(
                "列 ${obj["columnName"]!!.jsonPrimitive.content} 必须 NOT NULL",
                true,
                obj["notNull"]!!.jsonPrimitive.content.toBoolean(),
            )
        }
    }

    @Test
    fun `Room schema 的索引与迁移 SQL 一一对应`() {
        val roomIndices = roomSchemaElement()["indices"]!!.jsonArray
            .map { it.jsonObject["name"]!!.jsonPrimitive.content }
            .sorted()
        assertEquals(
            listOf(
                "index_category_budgets_accountId_categoryId_yearMonth",
                "index_category_budgets_accountId_yearMonth",
                "index_category_budgets_categoryId",
            ),
            roomIndices,
        )
    }

    @Test
    fun `Room schema 里唯一索引只有一个且是三元组`() {
        val unique = roomSchemaElement()["indices"]!!.jsonArray
            .map { it.jsonObject }
            .filter { it["unique"]!!.jsonPrimitive.content.toBoolean() }
        assertEquals(1, unique.size)
        assertEquals(
            listOf("accountId", "categoryId", "yearMonth"),
            unique.first()["columnNames"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `Room schema 的主键是 id`() {
        assertEquals(
            listOf("id"),
            roomSchemaElement()["primaryKey"]!!.jsonObject["columnNames"]!!.jsonArray
                .map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `Room schema 的外键与迁移 SQL 一致`() {
        val fks = roomSchemaElement()["foreignKeys"]!!.jsonArray
        assertEquals(1, fks.size)
        val fk = fks.first().jsonObject
        // Room 生成的 schema JSON 里，父侧列名键是 `referencedColumns`、子侧是 `columns`
        assertEquals(
            listOf("accountId", "id"),
            fk["referencedColumns"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("accountId", "categoryId"),
            fk["columns"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("categories", fk["table"]!!.jsonPrimitive.content)
        assertEquals("CASCADE", fk["onDelete"]!!.jsonPrimitive.content)
        // Entity 没声明 onUpdate → Room 默认 NO ACTION（迁移 SQL 必须跟着它）
        assertEquals("NO ACTION", fk["onUpdate"]!!.jsonPrimitive.content)
    }

    // ===== 版本 =====

    @Test
    fun `迁移版本号是 23 到 24`() {
        assertEquals(23, MIGRATION_23_24.startVersion)
        assertEquals(24, MIGRATION_23_24.endVersion)
    }

    @Test
    fun `App 数据库版本已经升到 28`() {
        // v26（Phase 30 P6 课表：调课 / 请假）→ v27（Phase 31 3.2：event_exdates 排除日）
        // → v28（Phase 31 3.3：记账金额改整数分）
        // → v29（Phase 32 B1：分类预算开关从 DataStore 迁进 Room）
        // Phase 34 又加了 v30（任务分类表）
        assertEquals(35, APP_DATABASE_VERSION)
    }

    @Test
    fun `新迁移已注册进 ALL_MIGRATIONS`() {
        assertTrue(
            "MIGRATION_23_24 必须注册进 ALL_MIGRATIONS，否则老用户升级时 Room 找不到迁移",
            AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_23_24 },
        )
    }

    @Test
    fun `表名常量与实际建表语句一致`() {
        assertEquals("category_budgets", CATEGORY_BUDGETS_TABLE)
        assertTrue(createCategoryBudgetsTableSql().contains("`$CATEGORY_BUDGETS_TABLE`"))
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
     * （`category_budgets` 后面直接跟 `(`），而迁移的建表语句是缩进多行的。
     */
    private fun normalizeSql(sql: String): String = sql
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\s*\\(\\s*"), "(")
        .replace(Regex("\\s*\\)\\s*"), ")")
        .trim()

    /** Room 导出的 schema 快照里 `category_budgets` 那一段 */
    private fun roomSchemaElement(): kotlinx.serialization.json.JsonObject {
        val root = Json.parseToJsonElement(roomSchemaFile().readText()).jsonObject
        val database = root["database"]!!.jsonObject
        return database["entities"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["tableName"]!!.jsonPrimitive.content == CATEGORY_BUDGETS_TABLE }
    }

    /** Room 生成的 `category_budgets` 建表语句 */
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
        const val SCHEMA_VERSION = "24"
    }
}
