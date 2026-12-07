package com.example.personalassistant.feature.finance.domain.usecase

import com.example.personalassistant.feature.finance.domain.repository.CategoryMergeNotAllowedException
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import javax.inject.Inject

/**
 * Phase 30 记账改造：合并分类 UseCase。
 *
 * 返回 [Result]：
 * - Success：合并成功（源分类的流水与预算已并入目标分类，源分类已删）
 * - Failure([CategoryMergeNotAllowedException])：前置校验不通过，**未写入任何数据**
 *
 * ## 为什么校验放在 Repository 而不是这里
 *
 * 「目标分类与源分类是否同账户」这个判断需要 `accountId`，
 * 而领域模型 [com.example.personalassistant.feature.finance.domain.model.FinanceCategory]
 * **刻意不带** `accountId`（对 UI 透明，见 `FinanceRepositoryImpl` 的类注释）。
 * 所以账户隔离相关的校验只能落在能拿到 `accountId` 的那一层 —— Data 层。
 * UseCase 这里只做「把异常包成 Result」这一件事。
 */
class MergeCategoryUseCase @Inject constructor(
    private val repository: FinanceRepository,
) {
    suspend operator fun invoke(
        sourceId: Long,
        targetId: Long,
        renameTargetToSource: Boolean = false,
    ): Result<Unit> = runCatching {
        repository.mergeCategory(sourceId, targetId, renameTargetToSource)
    }
}
