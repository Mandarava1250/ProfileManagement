package com.example.personalassistant.feature.task.domain.model

/**
 * 任务排序方式（首页用）。
 *
 * Phase 4a：内存排序（Repository 层 .sortedWith()），未推到 SQL。
 * Phase 4b：可下沉到 DAO `@RawQuery` 以减少数据量。
 *
 * Phase 6a：新增 [MANUAL_ORDER] —— 用户拖拽后的手动顺序。
 * 落库字段为 [Task.manualOrder]，null 时兜底按 id 升序，避免未拖动过的任务乱跳。
 *
 * 设计动机（扩展位）：
 * - "枚举即策略"模式，新增排序维度仅追加枚举值 + toComparator 分支
 * - 未来加「按标签分组」「按优先级」等同类追加即可
 */
enum class TaskSort {
    /** 优先级高 → 低，再按 dueDate 早 → 晚 */
    PRIORITY_DUE_ASC,

    /** 截止日期早 → 晚 */
    DUE_DATE_ASC,

    /** 截止日期晚 → 早 */
    DUE_DATE_DESC,

    /** 创建时间晚 → 早（默认） */
    CREATED_DESC,

    /** 按标题 A → Z */
    TITLE_ASC,

    /**
     * Phase 34：按**最后更新时间**新 → 旧。
     *
     * 与 [CREATED_DESC] 的区别：`createdAt` 是「建的时间」，`updatedAt` 是「最后改的时间」。
     * 搜索场景里用户找的是「我刚弄过的那条」→ 后者更有用。
     */
    UPDATED_DESC,

    /**
     * Phase 6a：用户拖拽手动顺序。
     *
     * - manualOrder 非 null：按 manualOrder 升序
     * - manualOrder 为 null：兜底按 id 升序，保证未拖动过的任务也有稳定顺序
     */
    MANUAL_ORDER;

    companion object {
        val DEFAULT: TaskSort = PRIORITY_DUE_ASC
    }
}

/**
 * Phase 6a：把 toComparator 提到 domain 包顶层（internal）——
 * RepositoryImpl 与同包测试都可以直接复用，**确保测试和生产代码用的是同一份逻辑**。
 *
 * ## Phase 24：置顶优先
 *
 * 所有排序方式的第一关键字都是 `isPinned`（置顶的排最前）。
 * 不加这一条的话，用户点了「置顶」界面纹丝不动 —— 那一列从 v15 就有了，
 * 但排序里一直没有它。
 */
internal fun TaskSort.toComparator(): Comparator<Task> = when (this) {
    // Phase 8 Sub-step 2：5 档权重 URGENT(9) > HIGH(7) > MEDIUM(5) > NORMAL(3) > LOW(1)
    TaskSort.PRIORITY_DUE_ASC -> compareByDescending<Task> { it.isPinned }
        .thenByDescending { it.priority.rank }
        .thenBy { it.dueDate ?: Long.MAX_VALUE }
    TaskSort.DUE_DATE_ASC -> compareByDescending<Task> { it.isPinned }
        .thenBy { it.dueDate ?: Long.MAX_VALUE }
    TaskSort.DUE_DATE_DESC -> compareByDescending<Task> { it.isPinned }
        .thenByDescending { it.dueDate ?: Long.MIN_VALUE }
    TaskSort.CREATED_DESC -> compareByDescending<Task> { it.isPinned }
        .thenByDescending { it.createdAt }
    TaskSort.TITLE_ASC -> compareByDescending<Task> { it.isPinned }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
    // Phase 34：最近更新（新 → 旧）
    TaskSort.UPDATED_DESC -> compareByDescending<Task> { it.isPinned }
        .thenByDescending { it.updatedAt }
    TaskSort.MANUAL_ORDER -> compareByDescending<Task> { it.isPinned }
        .thenBy { it.manualOrder ?: Long.MAX_VALUE }
        .thenBy { it.id }
}
