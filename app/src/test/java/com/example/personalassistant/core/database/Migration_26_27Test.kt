package com.example.personalassistant.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 31 3.2：Migration 26 → 27 的语句断言（JVM 单测，不跑真库）
 *
 * 为什么要有这条：Room 在运行期靠 `TableInfo` 比对「迁移出来的表」与
 * 「Entity 声明的表」，不一致会抛
 * `Migration didn't properly handle: event_exdates`。
 * 那条比对只有跑真机（androidTest）才会发生 —— 所以这里先把
 * **DDL 文本**钉住，形状写错了至少在 JVM 单测里就红。
 */
class Migration_26_27Test {

    @Test
    fun `migration creates the event_exdates table`() {
        val sql = createEventExDatesTableSql()
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS `event_exdates`"))
        assertTrue(sql.contains("`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL"))
        assertTrue(sql.contains("`eventId` INTEGER NOT NULL"))
        assertTrue(sql.contains("`exDate` INTEGER NOT NULL"))
        // 外键 → events.id，删事件连带删排除日
        assertTrue(sql.contains("FOREIGN KEY(`eventId`) REFERENCES `events`(`id`)"))
        assertTrue(sql.contains("ON DELETE CASCADE"))
    }

    @Test
    fun `migration creates the unique index on eventId and exDate`() {
        val sql = createEventExDatesEventIdExDateIndexSql()
        assertTrue(sql.contains("CREATE UNIQUE INDEX IF NOT EXISTS `index_event_exdates_eventId_exDate`"))
        assertTrue(sql.contains("(`eventId`, `exDate`)"))
    }

    @Test
    fun `migration statements are table first then index`() {
        val statements = migration26To27Statements()
        assertEquals(2, statements.size)
        assertTrue(statements[0].contains("CREATE TABLE"))
        assertTrue(statements[1].contains("CREATE UNIQUE INDEX"))
    }

    @Test
    fun `table has no nullable column so no DEFAULT clause`() {
        // 可空列写 `DEFAULT NULL` 会让 Room 的 schema 比对判不匹配（见 Migration_9_10 的注释）
        assertTrue(!createEventExDatesTableSql().contains("DEFAULT"))
    }

    @Test
    fun `table name constant matches the entity table name`() {
        assertEquals("event_exdates", EVENT_EXDATES_TABLE)
    }
}
