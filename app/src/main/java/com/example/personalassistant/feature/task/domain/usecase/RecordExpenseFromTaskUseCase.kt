package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import com.example.personalassistant.feature.task.domain.model.Task
import javax.inject.Inject

/**
 * Phase 21：从清单项一键记账
 *
 * 滴答的「清单 ↔ 记账」联动：清单项填了金额，就能一键变成一笔支出，
 * 流水再指回清单项（`linkedTaskId`），两边能互相跳转。
 *
 * ## 校验
 *
 * - 清单项必须有金额 —— 没有金额就没什么可记的，**抛错**而不是记一笔 0 元
 * - 金额必须为正 —— 负数金额是数据问题，宁可报错也别写进流水表
 * - 分类由调用方指定（UI 层让用户在记账分类里选）；这里不擅自挑一个
 *
 * ## Phase 31 3.3：金额单位（**元 → 分**）
 *
 * 清单领域模型的金额是**元**（[Task.amount]: Double?），
 * 而记账流水是**分**（[FinanceRepository.addTransaction] 的 `amount: Long`）。
 * 这里是两个模块的交界点 —— 单位换算**必须**在这一层做，且方向是**元 → 分**。
 *
 * 方向反了会差 100 倍：9.9 元写成 9 分 = 0.09 元。数字看着小了两个数量级，
 * 用户只会以为「记账记少了」，不会想到是单位错了 —— 这类错账要等到对账才发现。
 */
open class RecordExpenseFromTaskUseCase @Inject constructor(
    private val financeRepository: FinanceRepository,
) {
    /**
     * @param task 清单项（必须有 amount）
     * @param categoryId 记账分类 id
     * @param date 记账时间（毫秒时间戳）；null = 用清单项的截止时间，再不行用现在
     * @return 新生成的流水 id
     */
    open suspend operator fun invoke(
        task: Task,
        categoryId: Long,
        date: Long? = null,
    ): Long {
        val amount = task.amount
        require(amount != null && amount > 0.0) {
            "清单项「${task.title}」没有有效金额，不能记账"
        }
        // Phase 31 3.3：**元 → 分**（见类注释）。
        //
        // 这里是「清单（元）」与「记账（分）」两个模块的交界点 —— 换算必须在这一层做。
        val cents = yuanToCents(amount)
        // 换算后仍是 0 分（金额不足一分，例如 0.004 元）—— 写进去就是一笔 0 元流水，
        // 正是上面那条守卫要拦的东西。
        //
        // ⚠️ 记账层（[FinanceRepository.addTransaction]）**不**校验金额正负，
        // 所以这个退化情况只能在这里拦。
        require(cents > 0L) {
            "清单项「${task.title}」的金额不足一分，不能记账"
        }
        val txDate = date ?: task.dueDate ?: System.currentTimeMillis()

        return financeRepository.addTransaction(
            type = TransactionType.EXPENSE,
            amount = cents,
            categoryId = categoryId,
            note = task.title,
            date = txDate,
            // 流水指回清单项 —— 弱引用，删任务时流水留下
            linkedTaskId = task.id,
        )
    }
}
