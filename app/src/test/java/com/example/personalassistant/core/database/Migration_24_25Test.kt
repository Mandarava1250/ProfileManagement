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
 * Phase 30 记账改造：Migration 24 → 25 的 DDL 断言（固定支出表 `recurring_expenses`）
 *
 * 为什么要测这个：Room 在**运行期**才校验「迁移出来的表」与「Entity 声明的表」是否一致，
 * 编译期看不出来 —— DDL 写错一个字符就是线上用户一升级就崩。
 *
 * ## 三层守卫
 * 1. **DDL 形状**（本文件）：建表语句、列类型、默认值、外键、索引逐条断言
 * 2. **与 Room 生成的 schema 逐字比对**（本文件）：迁移的建表语句 vs Room 自己生成的
 *    `25.json` 里的 `createSql` —— 列名 / 类型 / NOT NULL / DEFAULT / 外键子句全都比到
 * 3. **真跑迁移**（androidTest）：真实 SQLite + Room schema 校验
 *
 * ## ⚠️ 为什么用「Room 生成的 schema 文件」而不是「反射读 `@ColumnInfo`」
 * `@ColumnInfo` 的保留策略是 **CLASS**（不是 RUNTIME）—— 运行期反射读不到。
 * 而 `app/schemas/.../25.json` 是 KSP 从 Entity 生成的，记录的正是
 * 「Room 运行期会拿来校验迁移结果」的那份表结构。
 *
 * ## ⚠️ 比对时**去掉全部空白**
 * Room 生成的 createSql 里，多条外键之间是 `... CASCADE , FOREIGN KEY ...`
 * （逗号前有空格），而迁移里写的是 `... CASCADE, FOREIGN KEY ...`。
 * 两者语义完全一样，但字符串不等 —— 所以比对前把**所有空白**都去掉再比，
 * 只比真正有意义的字符。
 */
class Migration_24_25Test {

    // ===== DDL 形状 =====

    @Test
    fun `建表语句建出 recurring_expenses`() {
        val sql = migration24To25Statements().first { it.contains("CREATE TABLE") }
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS `recurring_expenses`"))
    }

    @Test
    fun `建表语句包含全部十列且类型正确`() {
        val sql = createRecurringExpensesTableSql()
        // Long → INTEGER；Double → REAL；String → TEXT；Boolean → INTEGER
        assertTrue(sql.contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"))
        assertTrue(sql.contains("`accountId` INTEGER NOT NULL DEFAULT 1"))
        assertTrue(sql.contains("`categoryId` INTEGER NOT NULL"))
        assertTrue(sql.contains("`name` TEXT NOT NULL"))
        assertTrue(sql.contains("`amount` REAL NOT NULL"))
        assertTrue(sql.contains("`dayOfMonth` INTEGER NOT NULL"))
        assertTrue(sql.contains("`enabled` INTEGER NOT NULL"))
        assertTrue(sql.contains("`lastGeneratedYearMonth` TEXT"))
        assertTrue(sql.contains("`createdAt` INTEGER NOT NULL"))
        assertTrue(sql.contains("`updatedAt` INTEGER NOT NULL"))
    }

    @Test
    fun `只有 accountId 带 DEFAULT`() {
        val sql = createRecurringExpensesTableSql()
        assertTrue(sql.contains("`accountId` INTEGER NOT NULL DEFAULT 1"))
        // 其余列都**不得**带 DEFAULT —— 实体上没声明 defaultValue，
        // Room 生成的 25.json 里就没有；迁移这边多写一个 DEFAULT，两边对不上 → 运行期闪退。
        assertTrue(!sql.contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`categoryId` INTEGER NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`name` TEXT NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`amount` REAL NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`dayOfMonth` INTEGER NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`enabled` INTEGER NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`createdAt` INTEGER NOT NULL DEFAULT"))
        assertTrue(!sql.contains("`updatedAt` INTEGER NOT NULL DEFAULT"))
        // 水位线列可空 → 也不能带 DEFAULT（SQLite 的 dflt_value 必须是 NULL）
        assertTrue(!sql.contains("`lastGeneratedYearMonth` TEXT DEFAULT"))
    }

    @Test
    fun `外键一条指向 user_profiles 一条指向 categories 的复合键`() {
        val sql = createRecurringExpensesTableSql()
        // ① accountId → user_profiles.id（删账户连带删固定支出）
        assertTrue(
            sql.contains(
                "FOREIGN KEY(`accountId`) REFERENCES `user_profiles`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE",
            ),
        )
        // ② 复合外键：recurring_expenses.(accountId, categoryId) → categories.(accountId, id)
        //    与 transactions 同款 —— 挡住「A 账户的固定支出挂到 B 账户的分类上」这种串账
        assertTrue(
            sql.contains(
                "FOREIGN KEY(`accountId`, `categoryId`) REFERENCES `categories`(`accountId`, `id`) " +
                    "ON UPDATE CASCADE ON DELETE RESTRICT",
            ),
        )
    }

    @Test
    fun `建出 accountId 与 categoryId 两个索引`() {
        val statements = migration24To25Statements()
        val accountIndex = statements.first { it.contains("index_recurring_expenses_accountId`") }
        assertTrue(accountIndex.contains("CREATE INDEX IF NOT EXISTS `index_recurring_expenses_accountId`"))
        assertTrue(accountIndex.contains("ON `recurring_expenses` (`accountId`)"))

        val categoryIndex = statements.first { it.contains("index_recurring_expenses_categoryId`") }
        assertTrue(categoryIndex.contains("CREATE INDEX IF NOT EXISTS `index_recurring_expenses_categoryId`"))
        assertTrue(categoryIndex.contains("ON `recurring_expenses` (`categoryId`)"))
    }

    @Test
    fun `恰好三条语句——建表加两条索引`() {
        assertEquals(3, migration24To25Statements().size)
    }

    @Test
    fun `不删表`() {
        migration24To25Statements().forEach {
            assertTrue("本次迁移不得删表：$it", !it.contains("DROP TABLE"))
        }
    }

    @Test
    fun `不删数据`() {
        migration24To25Statements().forEach {
            assertTrue("本次迁移不得删数据：$it", !it.contains("DELETE FROM"))
        }
    }

    @Test
    fun `不搬老数据`() {
        migration24To25Statements().forEach {
            assertTrue("本次迁移不得搬数据：$it", !it.contains("INSERT INTO"))
        }
    }

    @Test
    fun `不动既有表结构`() {
        migration24To25Statements().forEach {
            assertTrue("本次迁移不得 ALTER 既有表：$it", !it.contains("ALTER TABLE"))
        }
    }

    @Test
    fun `建表与索引都带 IF NOT EXISTS`() {
        migration24To25Statements().forEach {
            assertTrue("语句必须幂等：$it", it.contains("IF NOT EXISTS"))
        }
    }

    // ===== 与 Room 生成的 schema 逐字比对 =====

    @Test
    fun `迁移的建表语句与 Room 生成的 DDL 完全一致`() {
        val expected = roomSchemaCreateSql().replace("\${TABLE_NAME}", RECURRING_EXPENSES_TABLE)
        assertEquals(
            "迁移的建表语句必须与 Room 生成的 DDL 完全一致（列名 / 类型 / NOT NULL / DEFAULT / 外键）",
            normalizeSql(expected),
            normalizeSql(createRecurringExpensesTableSql()),
        )
    }

    @Test
    fun `defaultValue 双向比对——Room schema 与迁移 SQL 必须逐字一致`() {
        val roomDefaults = roomSchemaFieldDefaults()
        val sqlDefaults = parseColumnDefaults(createRecurringExpensesTableSql())

        // ① 列集合必须完全一致（多一列 / 少一列都算漂移）
        assertEquals(
            "Room schema 的列与迁移 SQL 的列必须完全一致",
            roomDefaults.keys.sorted(),
            sqlDefaults.keys.sorted(),
        )

        // ② 每一列的 defaultValue 必须逐字一致（**双向**）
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
            listOf(
                "accountId",
                "amount",
                "categoryId",
                "createdAt",
                "dayOfMonth",
                "enabled",
                "id",
                "lastGeneratedYearMonth",
                "name",
                "updatedAt",
            ),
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
        assertEquals("TEXT", affinities["name"])
        assertEquals("REAL", affinities["amount"])
        assertEquals("INTEGER", affinities["dayOfMonth"])
        assertEquals("INTEGER", affinities["enabled"])
        assertEquals("TEXT", affinities["lastGeneratedYearMonth"])
        assertEquals("INTEGER", affinities["createdAt"])
        assertEquals("INTEGER", affinities["updatedAt"])
    }

    @Test
    fun `Room schema 里只有水位线列可空`() {
        roomSchemaElement()["fields"]!!.jsonArray.forEach { field ->
            val obj = field.jsonObject
            val column = obj["columnName"]!!.jsonPrimitive.content
            val notNull = obj["notNull"]!!.jsonPrimitive.content.toBoolean()
            if (column == "lastGeneratedYearMonth") {
                assertEquals("水位线列必须可空（没生成过时是 null）", false, notNull)
            } else {
                assertEquals("列 $column 必须 NOT NULL", true, notNull)
            }
        }
    }

    @Test
    fun `Room schema 的索引与迁移 SQL 一一对应`() {
        val roomIndices = roomSchemaElement()["indices"]!!.jsonArray
            .map { it.jsonObject["name"]!!.jsonPrimitive.content }
            .sorted()
        assertEquals(
            listOf(
                "index_recurring_expenses_accountId",
                "index_recurring_expenses_categoryId",
            ),
            roomIndices,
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
        val fks = roomSchemaElement()["foreignKeys"]!!.jsonArray.map { it.jsonObject }
        assertEquals(2, fks.size)

        val userProfileFk = fks.first { it["table"]!!.jsonPrimitive.content == "user_profiles" }
        assertEquals(
            listOf("id"),
            userProfileFk["referencedColumns"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("accountId"),
            userProfileFk["columns"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("CASCADE", userProfileFk["onDelete"]!!.jsonPrimitive.content)
        assertEquals("NO ACTION", userProfileFk["onUpdate"]!!.jsonPrimitive.content)

        val categoryFk = fks.first { it["table"]!!.jsonPrimitive.content == "categories" }
        assertEquals(
            listOf("accountId", "id"),
            categoryFk["referencedColumns"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("accountId", "categoryId"),
            categoryFk["columns"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("RESTRICT", categoryFk["onDelete"]!!.jsonPrimitive.content)
        assertEquals("CASCADE", categoryFk["onUpdate"]!!.jsonPrimitive.content)
    }

    // ===== 版本 =====

    @Test
    fun `迁移版本号是 24 到 25`() {
        assertEquals(24, MIGRATION_24_25.startVersion)
        assertEquals(25, MIGRATION_24_25.endVersion)
    }

    @Test
    fun `新迁移已注册进 ALL_MIGRATIONS`() {
        assertTrue(
            "MIGRATION_24_25 必须注册进 ALL_MIGRATIONS，否则老用户升级时 Room 找不到迁移",
            AppDatabase.ALL_MIGRATIONS.any { it === MIGRATION_24_25 },
        )
    }

    @Test
    fun `表名常量与实际建表语句一致`() {
        assertEquals("recurring_expenses", RECURRING_EXPENSES_TABLE)
        assertTrue(createRecurringExpensesTableSql().contains("`$RECURRING_EXPENSES_TABLE`"))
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

    /** 去掉**所有**空白，让多行 SQL 与单行 SQL 能直接比 */
    private fun normalizeSql(sql: String): String = sql.replace(Regex("\\s+"), "").trim()

    /** Room 导出的 schema 快照里 `recurring_expenses` 那一段 */
    private fun roomSchemaElement(): kotlinx.serialization.json.JsonObject {
        val root = Json.parseToJsonElement(roomSchemaFile().readText()).jsonObject
        val database = root["database"]!!.jsonObject
        return database["entities"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["tableName"]!!.jsonPrimitive.content == RECURRING_EXPENSES_TABLE }
    }

    /** Room 生成的 `recurring_expenses` 建表语句 */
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
        const val SCHEMA_VERSION = "25"
    }
}
