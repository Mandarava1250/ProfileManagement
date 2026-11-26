package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.data.repository.FakeFinanceRepository
import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import com.example.personalassistant.feature.finance.domain.model.RecurringExpense
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Phase 30 记账改造：固定支出的自动生成（幂等 / 跨账户 / 启停 / 改金额）
 *
 * 用 [FakeFinanceRepository]：它按真实现的语义实现了「读水位线 → 写流水 → 推进水位线」，
 * 所以这里测的是**行为**（同一账期月只有一笔、流水落在哪个账户），
 * 而不是「内部怎么算」—— 内部算法归
 * [com.example.personalassistant.feature.finance.domain.util.RecurringExpenseScheduleTest]。
 *
 * ## 金额单位（Phase 31 3.3）
 *
 * seed 入口（`seedRecurringExpense`）收**元**（Fake 内部转分），
 * 而直接构造的领域模型 [RecurringExpense] 与读回来的 [com.example.personalassistant.feature.finance.domain.model.Transaction]
 * 都是**分**（Long）—— 所以这两处写分：2500.0 元 → 250000L。
 */
class GenerateRecurringExpensesUseCaseTest {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val repository = FakeFinanceRepository()
    private val useCase = GenerateRecurringExpensesUseCase(repository)

    private fun millis(date: LocalDate): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    // ===== 幂等 =====

    @Test
    fun `同一账期月跑两次只生成一笔`() = runTest {
        repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "房租",
            amount = 2000.0,
            dayOfMonth = 1,
            createdAt = millis(LocalDate.of(2026, 11, 1)),
        )

        val first = useCase(millis(LocalDate.of(2026, 11, 5)))
        val second = useCase(millis(LocalDate.of(2026, 11, 20)))

        assertEquals("第一次应生成一笔", 1, first)
        assertEquals("同一账期月再跑一次不应再生成", 0, second)
        assertEquals(
            "账本里只能有一笔固定支出流水",
            1,
            repository.observeAllTransactions().first().size,
        )
    }

    @Test
    fun `同一天连续跑三次也只生成一笔`() = runTest {
        repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "会员费",
            amount = 25.0,
            dayOfMonth = 1,
            createdAt = millis(LocalDate.of(2026, 11, 1)),
        )

        // 第一次生成，后面两次都必须被幂等挡掉
        assertEquals(1, useCase(millis(LocalDate.of(2026, 11, 3))))
        assertEquals(0, useCase(millis(LocalDate.of(2026, 11, 3))))
        assertEquals(0, useCase(millis(LocalDate.of(2026, 11, 3))))
        assertEquals(1, repository.observeAllTransactions().first().size)
    }

    // ===== 账期月口径 =====

    @Test
    fun `截止日不为 1 时本月是账期月`() = runTest {
        // 截止日 15 号：2026-11-10 属于账期 2026-10
        repository.cutoffPolicy = MonthCutoffPolicy(cutoffDay = 15, effectiveFromYm = "1970-01")
        repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "话费",
            amount = 50.0,
            dayOfMonth = 5,
            createdAt = millis(LocalDate.of(2026, 10, 20)),
        )

        val generated = useCase(millis(LocalDate.of(2026, 11, 10)))

        assertEquals(1, generated)
        val record = repository.generatedRecurringTransactions.single()
        assertEquals(
            "11-05 落在账期 2026-10（不是自然月 2026-11）",
            "2026-10",
            record.cycleYearMonth,
        )
        assertEquals(LocalDate.of(2026, 11, 5), record.dueDate)
    }

    @Test
    fun `截止日不为 1 时同一账期月再跑一次不重复生成`() = runTest {
        repository.cutoffPolicy = MonthCutoffPolicy(cutoffDay = 15, effectiveFromYm = "1970-01")
        repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "话费",
            amount = 50.0,
            dayOfMonth = 5,
            createdAt = millis(LocalDate.of(2026, 10, 20)),
        )

        assertEquals(1, useCase(millis(LocalDate.of(2026, 11, 10))))
        assertEquals(0, useCase(millis(LocalDate.of(2026, 11, 14))))
        assertEquals(1, repository.observeAllTransactions().first().size)
    }

    // ===== dayOfMonth 边界 =====

    @Test
    fun `31 号在 2 月生成到月末`() = runTest {
        // 水位线停在 2026-01 → 本次只看 2 月那个账期
        repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "宽带",
            amount = 100.0,
            dayOfMonth = 31,
            createdAt = millis(LocalDate.of(2026, 1, 1)),
            lastGeneratedYearMonth = "2026-01",
        )

        val generated = useCase(millis(LocalDate.of(2026, 2, 28)))

        assertEquals(1, generated)
        assertEquals(
            "2 月只有 28 天 → 到期日落到月末",
            LocalDate.of(2026, 2, 28),
            repository.generatedRecurringTransactions.single().dueDate,
        )
    }

    @Test
    fun `30 号在 2 月生成到月末`() = runTest {
        repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "宽带",
            amount = 100.0,
            dayOfMonth = 30,
            createdAt = millis(LocalDate.of(2026, 1, 1)),
            lastGeneratedYearMonth = "2026-01",
        )

        val generated = useCase(millis(LocalDate.of(2026, 2, 28)))

        assertEquals(1, generated)
        assertEquals(
            LocalDate.of(2026, 2, 28),
            repository.generatedRecurringTransactions.single().dueDate,
        )
    }

    // ===== 跨账户 =====

    @Test
    fun `A 账户的固定支出不会在 B 账户生成`() = runTest {
        repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "房租",
            amount = 2000.0,
            dayOfMonth = 1,
            createdAt = millis(LocalDate.of(2026, 11, 1)),
        )

        val generated = useCase(millis(LocalDate.of(2026, 11, 5)))

        assertEquals(1, generated)
        val record = repository.generatedRecurringTransactions.single()
        assertEquals("流水必须落在登记它的账户", 1L, record.accountId)
        assertTrue(
            "不该在别的账户产生流水",
            repository.generatedRecurringTransactions.none { it.accountId == 2L },
        )
    }

    @Test
    fun `两个账户各自的固定支出各自生成一笔`() = runTest {
        repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "房租",
            amount = 2000.0,
            dayOfMonth = 1,
            createdAt = millis(LocalDate.of(2026, 11, 1)),
        )
        repository.seedRecurringExpense(
            accountId = 2L,
            categoryId = 2L,
            name = "房贷",
            amount = 3000.0,
            dayOfMonth = 1,
            createdAt = millis(LocalDate.of(2026, 11, 1)),
        )

        val generated = useCase(millis(LocalDate.of(2026, 11, 5)))

        assertEquals(2, generated)
        assertEquals(
            setOf(1L, 2L),
            repository.generatedRecurringTransactions.map { it.accountId }.toSet(),
        )
    }

    // ===== 启停 =====

    @Test
    fun `停用后不再生成`() = runTest {
        repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "会员费",
            amount = 25.0,
            dayOfMonth = 1,
            enabled = false,
            createdAt = millis(LocalDate.of(2026, 11, 1)),
        )

        val generated = useCase(millis(LocalDate.of(2026, 11, 5)))

        assertEquals("停用的固定支出不生成", 0, generated)
        assertEquals(0, repository.observeAllTransactions().first().size)
    }

    @Test
    fun `生成过之后停用则下一个账期不再生成`() = runTest {
        val expenseId = repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "会员费",
            amount = 25.0,
            dayOfMonth = 1,
            createdAt = millis(LocalDate.of(2026, 11, 1)),
        )

        assertEquals(1, useCase(millis(LocalDate.of(2026, 11, 5))))
        repository.setRecurringExpenseEnabled(expenseId, false)

        assertEquals("停用后下一个账期不再生成", 0, useCase(millis(LocalDate.of(2026, 12, 5))))
        assertEquals("已生成的那笔不动", 1, repository.observeAllTransactions().first().size)
    }

    // ===== 改金额 =====

    @Test
    fun `改金额后下月用新金额当月已生成的流水不动`() = runTest {
        val expenseId = repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "房租",
            amount = 2000.0,
            dayOfMonth = 1,
            createdAt = millis(LocalDate.of(2026, 11, 1)),
        )

        assertEquals(1, useCase(millis(LocalDate.of(2026, 11, 5))))
        val firstTx = repository.observeAllTransactions().first().single()
        assertEquals(200000L, firstTx.amount)

        // 改成 2500（保留 id）
        repository.upsertRecurringExpense(
            RecurringExpense(
                id = expenseId,
                categoryId = 1L,
                name = "房租",
                amount = 250000L,
                dayOfMonth = 1,
                enabled = true,
            ),
        )

        // 当月再跑：不应重复生成，已生成的那笔金额也不该变
        assertEquals(0, useCase(millis(LocalDate.of(2026, 11, 20))))
        val txs = repository.observeAllTransactions().first()
        assertEquals(1, txs.size)
        assertEquals("当月已生成的流水金额不能变", 200000L, txs.single().amount)

        // 下个账期：用新金额
        assertEquals(1, useCase(millis(LocalDate.of(2026, 12, 5))))
        val all = repository.observeAllTransactions().first()
        assertEquals(2, all.size)
        assertEquals(
            "下月用新金额 2500",
            250000L,
            all.last { it.date > firstTx.date }.amount,
        )
    }

    @Test
    fun `改金额不会清掉幂等水位线`() = runTest {
        val expenseId = repository.seedRecurringExpense(
            accountId = 1L,
            categoryId = 1L,
            name = "房租",
            amount = 2000.0,
            dayOfMonth = 1,
            createdAt = millis(LocalDate.of(2026, 11, 1)),
        )
        assertEquals(1, useCase(millis(LocalDate.of(2026, 11, 5))))

        repository.upsertRecurringExpense(
            RecurringExpense(
                id = expenseId,
                categoryId = 1L,
                name = "房租",
                amount = 250000L,
                dayOfMonth = 1,
                enabled = true,
            ),
        )

        assertEquals(
            "水位线必须保留，否则同一账期月会重复生成",
            0,
            useCase(millis(LocalDate.of(2026, 11, 25))),
        )
    }
}
