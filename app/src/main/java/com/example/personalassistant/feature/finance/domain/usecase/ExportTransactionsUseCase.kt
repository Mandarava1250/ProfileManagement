package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.share.CsvEscape
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.Transaction
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/**
 * Phase 7b：导出全部流水为 CSV 字符串 UseCase
 *
 * CSV 格式：
 * ```
 * date,type,amount,categoryId,categoryName,note,source
 * 2026-09-06T12:34:56Z,0,25.5,1,午餐,午饭,手动
 * ...
 * ```
 *
 * - date 用 ISO 8601（UTC）便于跨时区导入
 * - type：0=支出, 1=收入
 * - 字段含逗号 / 引号 / 换行时按 RFC 4180 quote（双引号包裹 + 内部 " 转义为 ""）
 * - 表头固定
 * - **无 BOM**：CSV 字符串是给导入端解析的，两边口径一致最重要。
 *   要发给别人的**文件**才需要 BOM —— 见
 *   [com.example.personalassistant.core.share.CsvFileWriter]。
 *
 * ## Phase 31 3.3：CSV 的 amount 列仍然是**元**
 *
 * 领域层内部的金额已经全是整数「分」，但 **CSV 保持元**：
 *
 * - CSV 是**要发给别人**的文件（也可能被 Excel / 别的记账软件打开），
 *   格式不能因为内部改成整数分就悄悄变了 —— 别人拿到「2500」会以为是 2500 元。
 * - 还要能被**旧 CSV 导入**：老版本导出的文件里 amount 就是元。
 *
 * 所以这条边界上做一次单位转换：领域层「分」→ CSV「元」（[centsToYuan]）。
 * 导入侧对称地用 [com.example.personalassistant.core.money.yuanToCents] 转回去。
 *
 * Phase 30 P8：转义规则抽到 [CsvEscape]（`core/share`），
 * 「导出」与「分享」两条路共用同一份，不会各自漂移。
 */
class ExportTransactionsUseCase @Inject constructor(
    private val repository: FinanceRepository,
) {
    suspend operator fun invoke(): String {
        val txList = repository.observeAllTransactions().first()
        val categoryMap = repository.observeCategories().first().associateBy { it.id }
        return toCsv(txList, categoryMap)
    }

    private fun toCsv(
        transactions: List<Transaction>,
        categories: Map<Long, FinanceCategory>,
    ): String {
        val header = "date,type,amount,categoryId,categoryName,note,source"
        val rows = transactions.map { tx ->
            val catName = categories[tx.categoryId]?.name ?: ""
            val isoDate = ISO_FORMATTER.format(
                Instant.ofEpochMilli(tx.date).atZone(ZoneId.systemDefault()).toInstant()
            )
            CsvEscape.joinRow(
                listOf(
                    isoDate,
                    tx.type.storageValue.toString(),
                    // Phase 31 3.3：CSV 的 amount 列是**元** —— 领域层是分，这里转回去
                    centsToYuan(tx.amount).toString(),
                    tx.categoryId.toString(),
                    catName,
                    tx.note ?: "",
                    tx.source,
                )
            )
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    companion object {
        private val ISO_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT
    }
}