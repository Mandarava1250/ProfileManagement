package com.example.personalassistant.core.backup.decode

import com.example.personalassistant.core.backup.model.BackupFormatVersion
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 31 3.3：**老备份金额兼容层**的回归测试。
 *
 * ## 这里守的是什么
 *
 * Phase 31 3.3 把备份里的金额键名从 `amount`（元）改成 `amountCents`（分）。
 * 如果没有兼容层，老备份（formatVersion ≤ 7）导入后：
 *
 * - `ignoreUnknownKeys = true` → 老键 `amount` 被跳过；
 * - 新键 `amountCents` 缺失 → 落属性默认值 `0L`；
 * - **9 张表 14 列金额全部归零**，不报错、不崩溃。
 *
 * 那不是「导入失败」，是**静默错账** —— 用户恢复完备份发现账上没钱了，
 * 而且没有任何提示告诉他为什么。
 *
 * ## 为什么「老备份落 0」不能当成既定行为
 *
 * 以前这条测试断言的就是「老备份金额落 0」，理由是「同一个键名没法区分
 * 12.34 元与 12 分」。那个理由本身没错 —— 但结论下错了：
 * **读不出来 ≠ 只能丢**。老备份是用户仅剩的副本，它其实**完全可救**
 * （键名换了、单位换了，仅此而已）。
 *
 * 所以现在的契约是：**老备份的金额必须被正确还原**。
 */
class LegacyMoneyDecoderTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    // -----------------------------------------------------------------------
    // 主线：老备份（formatVersion = 7）的金额要被还原
    // -----------------------------------------------------------------------

    @Test
    fun `formatVersion 7 的老备份 金额被还原成分而不是落 0`() {
        val legacy = "[{\"id\":11,\"amount\":25.5,\"type\":0,\"categoryId\":3,\"date\":1700000000000}]"

        val payload = BackupPayloadDecoder.decode(
            tableBytes = mapOf("transactions" to legacy.toByteArray(Charsets.UTF_8)),
            json = json,
            formatVersion = 7,
        )

        val tx = payload.transactions.single()
        assertEquals("25.5 元必须还原成 2550 分", 2550L, tx.amount)
        assertEquals(11L, tx.id)
        assertEquals(3L, tx.categoryId)
    }

    @Test
    fun `老备份的金额四舍五入到分`() {
        // 0.025 元 → 2.5 分 → HALF_UP → 3 分
        val legacy = "[{\"id\":1,\"amount\":0.025,\"type\":0,\"categoryId\":1,\"date\":1}]"

        val payload = BackupPayloadDecoder.decode(
            tableBytes = mapOf("transactions" to legacy.toByteArray(Charsets.UTF_8)),
            json = json,
            formatVersion = 7,
        )

        assertEquals(3L, payload.transactions.single().amount)
    }

    @Test
    fun `老备份的 9 张表 14 个金额列全部被还原`() {
        val legacyTables = mapOf(
            "transactions" to "[{\"id\":1,\"amount\":10.10,\"type\":0,\"categoryId\":1,\"date\":1}]",
            "tasks" to "[{\"id\":1,\"title\":\"买菜\",\"amount\":19.99}]",
            "category_budgets" to "[{\"id\":1,\"accountId\":1,\"categoryId\":1,\"yearMonth\":\"2026-08\",\"amount\":500.00}]",
            "recurring_expenses" to "[{\"id\":1,\"accountId\":1,\"categoryId\":1,\"name\":\"房租\",\"amount\":2500.00,\"dayOfMonth\":1,\"enabled\":true}]",
            "coin_pool_settlements" to "[{\"id\":1,\"accountId\":1,\"date\":0,\"amount\":7.77,\"ym\":\"2026-08\",\"createdAt\":0}]",
            "coin_pools" to "[{\"id\":1,\"accountId\":1,\"balance\":33.33,\"createdAt\":0,\"updatedAt\":0}]",
            "user_profiles" to "[{\"id\":1,\"name\":\"默认账户\",\"createdAt\":0,\"initialBalance\":10.10}]",
            "monthly_budgets" to "[{\"id\":1,\"accountId\":1,\"yearMonth\":\"2026-08\",\"totalAmount\":3000.50,\"isAutoRefresh\":true,\"carryOverEnabled\":true,\"warningThreshold\":100.25,\"createdAt\":0,\"updatedAt\":0}]",
            "daily_pools" to "[{\"id\":1,\"accountId\":1,\"date\":0,\"dailyBudget\":100.00,\"remainingAmount\":88.88,\"totalSpentToday\":12.34,\"totalIncomeToday\":1.22,\"carryOver\":0.00,\"lastUpdated\":0}]",
        )

        val payload = BackupPayloadDecoder.decode(
            tableBytes = legacyTables.mapValues { it.value.toByteArray(Charsets.UTF_8) },
            json = json,
            formatVersion = 7,
        )

        assertEquals(1010L, payload.transactions.single().amount)
        assertEquals(1999L, payload.tasks.single().amount)
        assertEquals(50000L, payload.categoryBudgets.single().amount)
        assertEquals(250000L, payload.recurringExpenses.single().amount)
        assertEquals(777L, payload.coinPoolSettlements.single().amount)
        assertEquals(3333L, payload.coinPools.single().balance)
        assertEquals(1010L, payload.userProfiles.single().initialBalance)
        assertEquals(300050L, payload.monthlyBudgets.single().totalAmount)
        assertEquals(10025L, payload.monthlyBudgets.single().warningThreshold)
        assertEquals(10000L, payload.dailyPools.single().dailyBudget)
        assertEquals(8888L, payload.dailyPools.single().remainingAmount)
        assertEquals(1234L, payload.dailyPools.single().totalSpentToday)
        assertEquals(122L, payload.dailyPools.single().totalIncomeToday)
        assertEquals(0L, payload.dailyPools.single().carryOver)
    }

    @Test
    fun `老备份的负数金额也正确还原`() {
        val legacy = "[{\"id\":1,\"amount\":-10.10,\"type\":0,\"categoryId\":1,\"date\":1}]"

        val payload = BackupPayloadDecoder.decode(
            tableBytes = mapOf("transactions" to legacy.toByteArray(Charsets.UTF_8)),
            json = json,
            formatVersion = 7,
        )

        assertEquals(-1010L, payload.transactions.single().amount)
    }

    // -----------------------------------------------------------------------
    // 新格式备份必须**完全不受影响**
    // -----------------------------------------------------------------------

    @Test
    fun `新格式备份的 amountCents 原样解出 一个字节都不改`() {
        val modern = "[{\"id\":11,\"amountCents\":2550,\"type\":0,\"categoryId\":3,\"date\":1700000000000}]"
        val bytes = modern.toByteArray(Charsets.UTF_8)

        val payload = BackupPayloadDecoder.decode(
            tableBytes = mapOf("transactions" to bytes),
            json = json,
            formatVersion = BackupFormatVersion.FORMAT_VERSION,
        )

        assertEquals(2550L, payload.transactions.single().amount)
    }

    @Test
    fun `兼容层对新格式备份是恒等操作`() {
        val modern = "[{\"id\":11,\"amountCents\":2550,\"type\":0,\"categoryId\":3,\"date\":1700000000000}]"
        val bytes = modern.toByteArray(Charsets.UTF_8)

        val rewritten = LegacyMoneyDecoder.rewrite(mapOf("transactions" to bytes), json)

        assertEquals(
            "新格式备份一个字节都不该被改",
            String(bytes, Charsets.UTF_8),
            String(rewritten.getValue("transactions"), Charsets.UTF_8),
        )
    }

    @Test
    fun `新键存在时以新键为准 不动老键`() {
        // 混合格式的备份（理论上不会出现）：新键优先，绝不重复换算
        val mixed = "[{\"id\":1,\"amount\":25.5,\"amountCents\":9999,\"type\":0,\"categoryId\":1,\"date\":1}]"

        val payload = BackupPayloadDecoder.decode(
            tableBytes = mapOf("transactions" to mixed.toByteArray(Charsets.UTF_8)),
            json = json,
            formatVersion = 7,
        )

        assertEquals(9999L, payload.transactions.single().amount)
    }

    // -----------------------------------------------------------------------
    // 边界：不该换算的就不换算（不猜）
    // -----------------------------------------------------------------------

    @Test
    fun `老备份里金额为 null 时保持 null`() {
        // `tasks.amount` 可空 —— null 表示「这个清单项没有金额」，
        // 不能被当成 0 元（那会让清单显示出一个「0 元」的假金额）。
        val legacy = "[{\"id\":1,\"title\":\"买菜\",\"amount\":null}]"

        val payload = BackupPayloadDecoder.decode(
            tableBytes = mapOf("tasks" to legacy.toByteArray(Charsets.UTF_8)),
            json = json,
            formatVersion = 7,
        )

        assertNull(payload.tasks.single().amount)
    }

    @Test
    fun `老键缺失时保持默认值 不报错`() {
        val legacy = "[{\"id\":1,\"title\":\"买菜\"}]"

        val payload = BackupPayloadDecoder.decode(
            tableBytes = mapOf("tasks" to legacy.toByteArray(Charsets.UTF_8)),
            json = json,
            formatVersion = 7,
        )

        assertNull(payload.tasks.single().amount)
    }

    @Test
    fun `金额是字符串时不猜 原样留着让解码器按原本的方式报错`() {
        // "25.5"（字符串）不是合法金额 —— 兼容层**不猜**它是不是元，
        // 直接留着，后面的解码器会照常报错（而不是悄悄换成 2550）。
        val legacy = "[{\"id\":1,\"amount\":\"25.5\",\"type\":0,\"categoryId\":1,\"date\":1}]"

        val rewritten = LegacyMoneyDecoder.rewrite(
            mapOf("transactions" to legacy.toByteArray(Charsets.UTF_8)),
            json,
        )

        val text = String(rewritten.getValue("transactions"), Charsets.UTF_8)
        assertTrue(
            "字符串金额不该被换算（也不该被悄悄丢掉）",
            text.contains("\"amount\""),
        )
        assertTrue("不该凭空多出 amountCents", !text.contains("\"amountCents\""))
    }

    @Test
    fun `表 JSON 不是数组时原样保留 交给解码器报错`() {
        val broken = "{\"amount\":25.5}"

        val rewritten = LegacyMoneyDecoder.rewrite(
            mapOf("transactions" to broken.toByteArray(Charsets.UTF_8)),
            json,
        )

        assertEquals(
            broken,
            String(rewritten.getValue("transactions"), Charsets.UTF_8),
        )
    }

    // -----------------------------------------------------------------------
    // 判据
    // -----------------------------------------------------------------------

    @Test
    fun `formatVersion 8 及以上直接跳过改写`() {
        // 判据是**版本号**：v8 起金额键名就是 `xxxCents`，里面根本没有老键名，
        // 探测必然是恒等的 —— 所以直接跳过，连 JSON 都不用解析。
        //
        // ⚠️ 「版本号说 8、内容却是老键名」的备份会被跳过去 ——
        // 但那种备份**过不了 checksum 校验**（校验的是 ZIP 里原始条目的 sha256），
        // 根本走不到解码这一步。
        val legacy = "[{\"id\":1,\"amount\":25.5,\"type\":0,\"categoryId\":1,\"date\":1}]"
        val bytes = legacy.toByteArray(Charsets.UTF_8)

        val rewritten = LegacyMoneyDecoder.rewrite(
            mapOf("transactions" to bytes),
            json,
            formatVersion = BackupFormatVersion.FORMAT_VERSION,
        )

        assertEquals(
            "v8 的备份不该被改写（里面没有老键名）",
            legacy,
            String(rewritten.getValue("transactions"), Charsets.UTF_8),
        )
    }

    @Test
    fun `formatVersion 判定`() {
        assertTrue("v7 及以前是老格式", LegacyMoneyDecoder.isLegacyFormat(7))
        assertTrue("v1 也是老格式", LegacyMoneyDecoder.isLegacyFormat(1))
        assertTrue("拿不到版本号时按老格式处理（靠键名探测）", LegacyMoneyDecoder.isLegacyFormat(null))
        assertTrue(
            "v8 起是分的新格式",
            !LegacyMoneyDecoder.isLegacyFormat(BackupFormatVersion.FORMAT_VERSION),
        )
    }

    @Test
    fun `没有表时原样返回`() {
        val empty = emptyMap<String, ByteArray>()
        assertTrue(LegacyMoneyDecoder.rewrite(empty, json).isEmpty())
    }

    @Test
    fun `非金额表不受影响`() {
        val events = "[{\"id\":1,\"title\":\"例会\",\"date\":0}]"

        val rewritten = LegacyMoneyDecoder.rewrite(
            mapOf("events" to events.toByteArray(Charsets.UTF_8)),
            json,
        )

        assertEquals(
            events,
            String(rewritten.getValue("events"), Charsets.UTF_8),
        )
    }
}
