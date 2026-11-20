package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import javax.inject.Inject

/**
 * Phase 30 记账改造：生成到期的固定支出流水
 *
 * ## 挂在哪儿
 *
 * 由「定时路径」调用 —— [RefreshDailyPoolUseCase.invoke]（每日 00:01 的
 * `DailyPoolRefreshWorker` 与冷启动都走它）。
 *
 * 为什么不新起一个 Worker：`service/reminder/` 是本轮的禁区，
 * 而每日 Worker 的调度链路已经现成（00:01 触发 + 冷启动兜底 + 开机重排），
 * 复用它就不用再维护第二套调度；而 Worker 那一行代码**一行都不用改**
 * （它调的就是定时路径）。
 *
 * ## 幂等
 *
 * 同一个账期月只会生成一笔 —— 幂等键是账期月，
 * 由 Repository 层的 Room 事务保证（读水位线 → 写流水 → 推进水位线）。
 *
 * @return 本次实际生成的笔数（0 = 今天没有到期的固定支出）
 */
class GenerateRecurringExpensesUseCase @Inject constructor(
    private val repository: FinanceRepository,
) {
    suspend operator fun invoke(today: Long = System.currentTimeMillis()): Int =
        repository.generateRecurringExpenses(today)
}
