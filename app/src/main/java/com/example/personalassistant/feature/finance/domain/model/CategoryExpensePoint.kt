package com.example.personalassistant.feature.finance.domain.model

/**
 * 分类支出明细点（Phase 30 P5：分类趋势的输入）
 *
 * ## 为什么要单独一个领域模型
 *
 * Room 的查询结果 POJO（`data.local.CategoryExpenseRow`）住在数据层，
 * 而趋势计算是**纯计算**（无 IO、无 Android 依赖），按仓库约定应该待在 domain 层。
 *
 * 所以这里定义一个中立的领域模型，由 UseCase 负责把 POJO 映射过来。
 * 代价是多一次映射，换来的是：趋势算法能被**纯 JVM 单测**直接覆盖，
 * 不需要 Room、不需要设备、不需要 Android。
 */
data class CategoryExpensePoint(
    val categoryId: Long,
    /** 流水日期（毫秒） */
    val date: Long,
    val amount: Double,
)
