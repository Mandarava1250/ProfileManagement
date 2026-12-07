package com.example.personalassistant.feature.finance.data.repository

import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.core.utils.LikeEscape
import com.example.personalassistant.feature.finance.domain.model.AccountBalanceSum
import com.example.personalassistant.feature.finance.domain.model.AccountBudgetSummary
import com.example.personalassistant.feature.finance.domain.model.FinanceCategory
import com.example.personalassistant.feature.finance.domain.model.CategoryBudget
import com.example.personalassistant.feature.finance.domain.model.CoinPool
import com.example.personalassistant.feature.finance.domain.model.CoinPoolSettlement
import com.example.personalassistant.feature.finance.domain.model.DailyPool
import com.example.personalassistant.feature.finance.domain.model.GlobalMonthlySums
import com.example.personalassistant.feature.finance.domain.model.MonthlyBudget
import com.example.personalassistant.feature.finance.domain.model.RecurringExpense
import com.example.personalassistant.feature.finance.domain.model.Transaction
import com.example.personalassistant.feature.finance.domain.model.TransactionType
import com.example.personalassistant.core.category.BuiltInCategoryException
import com.example.personalassistant.feature.finance.domain.repository.CategoryInUseException
import com.example.personalassistant.feature.finance.domain.repository.CategoryMergeNotAllowedException
import com.example.personalassistant.feature.finance.domain.repository.FinanceRepository
import com.example.personalassistant.feature.finance.domain.repository.TransferNotAllowedException
import com.example.personalassistant.feature.finance.domain.util.CoinPoolSettlementCalculator
import com.example.personalassistant.feature.finance.domain.util.RecurringExpenseSchedule
import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Phase 7a：单元测试用的内存版 [FinanceRepository]。
 *
 * ## 设计动机
 * - UseCase 测试要快、要不依赖 Room
 * - 不模拟完整业务算法（refreshDailyPool 只留空实现，复杂逻辑交给 RepositoryImpl 单测）
 * - 只保证接口契约 + 状态变更可见
 *
 * ## 约定
 * - 所有 suspend 写操作同步更新内存 + 触发 flow 重新发射
 * - id 自增（nextId 从 1 开始）
 *
 * ## 金额单位（Phase 31 3.3）
 *
 * 这个 Fake 有**两层**金额口径，各自对应真实的边界：
 *
 * 1. **实现 [FinanceRepository] 的方法 = 整数「分」**
 *    领域层已经全面 Long 化（`Transaction.amount` / `CategoryBudget.amount` …），
 *    Fake 是领域层的替身，签名必须与接口**逐字一致** —— 否则 override 根本不成立。
 *    Fake 内部存的一律是分。
 *
 * 2. **Fake 自带的 seed 辅助方法 = 「元」**
 *    seed 是**测试作者**的入口，对应真实世界里的「用户输入一个金额」。
 *    整个既有测试套件（记账 / 任务 / 日历 / 全局搜索，20+ 个文件）都是用元写金额的
 *    （`seedTransaction(type, 12.0, …)`、`seedDailyPool(dailyBudget = 100.0)`），
 *    改签名会让这批调用点全部要改 —— 而那些文件不在本次改动范围内。
 *    所以这里保留「元」，在 seed 内部用 [yuanToCents] 一次性转成分。
 *
 * 换句话说：**元 ↔ 分的转换收口在 seed 边界**，和真实现里
 * 「UI 输入元 → UseCase 转分」是同一层意思。
 */
class FakeFinanceRepository : FinanceRepository {

    private val categoriesState = MutableStateFlow<List<FinanceCategory>>(emptyList())
    private val transactionsState = MutableStateFlow<List<Transaction>>(emptyList())
    private val budgetsState = MutableStateFlow<List<MonthlyBudget>>(emptyList())
    // Phase 30 记账改造：分类预算
    private val categoryBudgetsState = MutableStateFlow<List<CategoryBudget>>(emptyList())
    private var nextCategoryBudgetId = 1L
    private val dailyPoolsState = MutableStateFlow<List<DailyPool>>(emptyList())
    private val coinPoolsState = MutableStateFlow<List<CoinPool>>(emptyList())
    private var nextCoinPoolId = 1L

    // ===== Phase 30 记账改造：固定支出 =====
    private val recurringExpensesState = MutableStateFlow<List<RecurringExpense>>(emptyList())
    private var nextRecurringExpenseId = 1L

    /**
     * 账期口径（Fake 里可编程）。
     *
     * 真实现从 DataStore 读，Fake 没有那套依赖 → 做成可写的属性，
     * 测试要验证「截止日不为 1 时本月是账期月」时直接改它。
     */
    var cutoffPolicy: MonthCutoffPolicy = MonthCutoffPolicy()

    /**
     * 自动生成的固定支出流水记录（测试断言用）。
     *
     * 为什么需要它：[Transaction] 领域模型**不带 accountId**（账户隔离在仓库层做），
     * 所以 Fake 里没法从流水本身看出它属于哪个账户 —— 这里单独记一份。
     */
    val generatedRecurringTransactions = mutableListOf<GeneratedRecurringTransaction>()

    private var nextCategoryId = 1L
    private var nextTxId = 1L
    private var nextBudgetId = 1L
    private var nextPoolId = 1L

    /** 记录 refreshDailyPool 调用次数（用于 RefreshDailyPoolUseCaseTest 断言） */
    var refreshDailyPoolCallCount: Int = 0
        private set
    /** 记录最近一次 refreshDailyPool 调用的 today 参数 */
    var lastRefreshToday: Long = 0L
        private set

    /**
     * 转账流水 id → pairId（Phase 5）。
     *
     * 为什么不放进领域模型：pairId 只服务「删一条要连带删另一条」，属于存储细节，
     * 放进 [Transaction] 等于让 UI 层多一个永远用不到、还可能误用的字段。
     * 所以真库存在 Entity 列里，Fake 存在这张表里。
     */
    private val pairIdByTxId = mutableMapOf<Long, String>()

    /**
     * 跨账户汇总读的可编程桩（Phase 5）。
     *
     * 这三个**不自己算**：真值是 DAO 聚合 SQL 的结果，在 JVM 里算等于
     * 把 SQL 用 Kotlin 重写一遍再测自己——测试会绿得毫无意义。
     * 所以这里直接让测试喂数据，只用来测上层（UseCase / ViewModel / UI 派生字段）。
     * SQL 本身的正确归 androidTest（真 SQLite）管。
     */
    val budgetSummariesState = MutableStateFlow<List<AccountBudgetSummary>>(emptyList())
    val balanceSumsState = MutableStateFlow<List<AccountBalanceSum>>(emptyList())
    val globalMonthlySumsState = MutableStateFlow<GlobalMonthlySums?>(null)

    // ===== Transactions =====

    override suspend fun addTransaction(
        type: TransactionType,
        amount: Long,
        categoryId: Long,
        note: String?,
        date: Long,
        attachmentUri: String?,
        linkedTaskId: Long?,
    ): Long {
        val id = nextTxId++
        transactionsState.value = transactionsState.value + Transaction(
            id = id,
            amount = amount,
            type = type,
            categoryId = categoryId,
            date = date,
            note = note,
            createdAt = System.currentTimeMillis(),
            source = if (linkedTaskId != null) "清单" else "手动",
            attachmentUri = attachmentUri,
            // Phase 21：来源清单项
            linkedTaskId = linkedTaskId,
        )
        return id
    }

    override suspend fun deleteTransaction(id: Long) {
        // Phase 5 跟真实现一致：转账不得走普通删除。
        // 这条守卫住在 Fake 里是有意义的：上层 UseCase 测试可以验证
        // 「拿到转账流水时它选了正确的仓库方法」而不只是验证并集行为。
        val target = transactionsState.value.firstOrNull { it.id == id }
        if (target != null && target.type.isTransfer) {
            throw TransferNotAllowedException(
                TransferNotAllowedException.Reason.TRANSFER_NEEDS_PAIR_DELETE,
                "转账流水请走 deleteTransfer()",
            )
        }
        transactionsState.value = transactionsState.value.filter { it.id != id }
        pairIdByTxId.remove(id)
    }

    // ===== Phase 5：跨账户转账 =====

    /**
     * 真实成对写入（不像上面三个汇总那样做桩）。
     *
     * 因为「一笔转账 = 两行」就是本轮要测的核心不变量；
     * Fake 若只写一行，那所有关于配对的测试都在测一个假事实。
     *
     * Fake 不区分账户（单账本内存模型），所以这里**不校验余额与账户存在性** ——
     * 那些是 RepositoryImpl 的职责，由它的单测与 androidTest 覆盖。
     */
    override suspend fun transfer(
        toAccountId: Long,
        amount: Long,
        note: String?,
        date: Long,
        allowNegativeBalance: Boolean,
    ): Long {
        if (amount <= 0L) {
            throw TransferNotAllowedException(
                TransferNotAllowedException.Reason.INVALID_AMOUNT,
                "转账金额必须大于 0",
            )
        }
        val pairId = "pair-${nextTxId}"
        val outId = nextTxId++
        val inId = nextTxId++
        val trimmed = note?.trim()?.takeIf { it.isNotEmpty() }
        val base = Transaction(
            id = outId,
            amount = amount,
            type = TransactionType.TRANSFER_OUT,
            categoryId = TRANSFER_CATEGORY_ID,
            date = date,
            note = trimmed,
            createdAt = System.currentTimeMillis(),
            source = "转账",
            transferAccountId = toAccountId,
        )
        pairIdByTxId[outId] = pairId
        pairIdByTxId[inId] = pairId
        transactionsState.value = transactionsState.value +
            base +
            base.copy(
                id = inId,
                type = TransactionType.TRANSFER_IN,
                transferAccountId = CURRENT_ACCOUNT_ID,
            )
        transferCallCount += 1
        lastTransferToAccountId = toAccountId
        return outId
    }

    /** 转账调用次数与最近目标账户（供上层断言「真的只调了一次」） */
    var transferCallCount: Int = 0
        private set
    var lastTransferToAccountId: Long? = null
        private set

    override suspend fun deleteTransfer(id: Long): Int {
        val pairId = pairIdByTxId[id] ?: return 0
        val victims = pairIdByTxId.filterValues { it == pairId }.keys
        transactionsState.value = transactionsState.value.filter { it.id !in victims }
        pairIdByTxId.keys.removeAll(victims)
        return victims.size
    }

    override fun observeAccountBudgetSummaries(): Flow<List<AccountBudgetSummary>> =
        budgetSummariesState

    override fun observeBalanceSums(): Flow<List<AccountBalanceSum>> = balanceSumsState

    override fun observeGlobalMonthlySums(): Flow<GlobalMonthlySums?> = globalMonthlySumsState

    /**
     * 7b 新增：编辑流水。
     * 模拟 RepositoryImpl：找出旧 tx，用新字段替换（id 不变）。
     * 不模拟 pool 同步（Fake 不承担算法测试）。
     */
    override suspend fun updateTransaction(
        id: Long,
        type: TransactionType,
        amount: Long,
        categoryId: Long,
        note: String?,
        date: Long,
        attachmentUri: String?,
    ) {
        transactionsState.value = transactionsState.value.map {
            if (it.id == id) it.copy(
                amount = amount,
                type = type,
                categoryId = categoryId,
                note = note,
                date = date,
                attachmentUri = attachmentUri,
            ) else it
        }
    }

    override fun observeAllTransactions(): Flow<List<Transaction>> = transactionsState

    override fun observeTransactionsBetween(start: Long, end: Long): Flow<List<Transaction>> =
        transactionsState.map { list -> list.filter { it.date in start until end } }

    override fun observeByTypeBetween(
        type: TransactionType,
        start: Long,
        end: Long,
    ): Flow<List<Transaction>> = transactionsState.map { list ->
        list.filter { it.type == type && it.date in start until end }
    }

    /** 7b 新增：按关键字搜索（Fake 在内存里做简单子串匹配，不依赖分类名——7a 分类未落库） */
    override fun searchTransactions(keyword: String): Flow<List<Transaction>> =
        transactionsState.map { list ->
            if (keyword.isBlank()) list
            else {
                // 与真 DAO 同语义：已转义 + 已包装的模式串
                val needle = LikeEscape.contains(keyword)
                list.filter { tx ->
                    LikeEscape.matches(needle, tx.note ?: "")
                }
            }
        }

    // ===== Categories =====

    /**
     * 全部分类。
     *
     * ⚠️ Phase 30：这里**按 (type, sortOrder, id) 排序**，与真库 DAO 的
     * `ORDER BY type, sortOrder` 同构 —— 拖拽排序改了 `sortOrder` 之后，
     * 读出来的顺序必须跟着变，否则「重排生效了没有」在 JVM 里根本测不出来。
     *
     * 末尾的 `id` 是稳定兜底：`sortOrder` 相同的行在 SQLite 里相对顺序不保证稳定，
     * 加个 id 兜底让 Fake 的行为可预测（且与「按插入顺序」的老行为一致）。
     */
    override fun observeCategories(): Flow<List<FinanceCategory>> =
        categoriesState.map { list ->
            list.sortedWith(compareBy({ it.type.ordinal }, { it.sortOrder }, { it.id }))
        }

    override fun observeCategoriesByType(type: TransactionType): Flow<List<FinanceCategory>> =
        categoriesState.map { list -> list.filter { it.type == type } }

    /** 全局搜索：按分类名子串匹配（去掉调用方包好的 % 通配符） */
    override fun searchCategories(keyword: String): Flow<List<FinanceCategory>> =
        categoriesState.map { list ->
            val needle = LikeEscape.contains(keyword)
            list.filter { LikeEscape.matches(needle, it.name) }
        }

    /** Fake 是单账本内存模型，不区分账户 —— 指定账户的版本直接转发。 */
    override fun searchCategories(accountId: Long, keyword: String): Flow<List<FinanceCategory>> =
        searchCategories(keyword)

    /** 按名字找同一组里的分类（Phase 32 C3：Fake 是单账本内存模型，不区分账户） */
    override suspend fun findCategoryByName(
        type: TransactionType,
        name: String,
    ): FinanceCategory? = categoriesState.value.firstOrNull { it.type == type && it.name == name }

    override suspend fun upsertCategory(category: FinanceCategory): Long {
        val list = categoriesState.value
        return if (category.id == 0L) {
            val id = nextCategoryId++
            categoriesState.value = list + category.copy(id = id)
            id
        } else {
            categoriesState.value = list.map { if (it.id == category.id) category else it }
            category.id
        }
    }

    override suspend fun deleteCategory(id: Long) {
        val target = categoriesState.value.firstOrNull { it.id == id } ?: return
        // Phase 30：内置分类不可删除（与真实现同款守卫 —— 否则 JVM 单测测不出这个洞）
        if (target.isDefault) {
            throw BuiltInCategoryException(categoryId = id, categoryName = target.name)
        }
        val used = transactionsState.value.any { it.categoryId == id }
        if (used) throw CategoryInUseException(id, transactionsState.value.count { it.categoryId == id })
        categoriesState.value = categoriesState.value.filter { it.id != id }
        categoryAccountById.remove(id)
    }

    // ===== Phase 30 记账改造：分类合并 + 拖拽排序 =====

    /**
     * 分类 id → 所属账户 id（Phase 30）。
     *
     * Fake 一直是「单账本内存模型」，但**账户隔离是本仓库反复强调的铁律**
     * （`categories.id` 跨账户会重复，只按 id 查会拿错账户的分类）。
     * 要在 JVM 里测「跨账户合并被拒」，Fake 就必须能表达「这个分类属于别的账户」。
     *
     * 做法：单独记一份 `分类 id → 账户 id` 的映射（领域模型 [FinanceCategory] 不带 accountId）。
     */
    private val categoryAccountById = mutableMapOf<Long, Long>()

    /** Fake 里的「当前账户」id（默认 1，与真库默认账户一致） */
    var currentAccountId: Long = 1L

    /** 造一个分类并指定它属于哪个账户（测跨账户拒绝用） */
    suspend fun seedCategoryWithAccount(
        name: String,
        type: TransactionType,
        accountId: Long,
        isDefault: Boolean = false,
        sortOrder: Int = 0,
    ): Long {
        val id = nextCategoryId++
        categoriesState.value = categoriesState.value + FinanceCategory(
            id = id,
            name = name,
            type = type,
            iconName = "Restaurant",
            color = 0xFFE91E63.toInt(),
            isDefault = isDefault,
            sortOrder = sortOrder,
        )
        categoryAccountById[id] = accountId
        return id
    }

    override suspend fun mergeCategory(
        sourceId: Long,
        targetId: Long,
        renameTargetToSource: Boolean,
    ) {
        // 1. 源 = 目标
        if (sourceId == targetId) {
            throw CategoryMergeNotAllowedException(
                CategoryMergeNotAllowedException.Reason.SAME_CATEGORY,
                "不能把分类合并到它自己",
            )
        }
        // 2/3. 源与目标必须存在于当前账户
        val source = requireMergeCategory(sourceId, CategoryMergeNotAllowedException.Reason.SOURCE_NOT_FOUND)
        val target = requireMergeCategory(targetId, CategoryMergeNotAllowedException.Reason.TARGET_NOT_FOUND)
        // 4. 内置分类不能被合并掉
        if (source.isDefault) {
            throw CategoryMergeNotAllowedException(
                CategoryMergeNotAllowedException.Reason.SOURCE_IS_DEFAULT,
                "内置分类「${source.name}」不能被合并掉",
            )
        }
        // 5. 类型必须一致
        if (source.type != target.type) {
            throw CategoryMergeNotAllowedException(
                CategoryMergeNotAllowedException.Reason.TYPE_MISMATCH,
                "支出分类不能与收入分类合并",
            )
        }

        // ===== 6. 计算新状态（**先算后写**）=====
        // 真库这一步在 Room 事务里（`FinanceDao.mergeCategoryAtomically`），
        // 任一步失败就整体回滚。Fake 里用同样的形状：**先把新状态算出来，
        // 最后一次性写进去** —— 中间抛异常时库里什么都没变。

        // 6.1 分类预算：目标该月没有预算行 → 整行转移；有 → 额度累加 + 删源行
        var newBudgets = categoryBudgetsState.value
        val sourceBudgets = newBudgets.filter { it.categoryId == sourceId }
        for (row in sourceBudgets) {
            val existing = newBudgets.firstOrNull {
                it.categoryId == targetId && it.yearMonth == row.yearMonth
            }
            if (existing == null) {
                newBudgets = newBudgets.map {
                    if (it.id == row.id) it.copy(categoryId = targetId) else it
                }
            } else {
                newBudgets = newBudgets.map {
                    when {
                        it.id == existing.id -> it.copy(amount = it.amount + row.amount)
                        it.id == row.id -> null
                        else -> it
                    }
                }.filterNotNull()
            }
        }

        // 6.2 流水改指向（测试钩子可以在这里抛，模拟真库的 FK 违约）
        if (failOnRepointTransactions) {
            throw IllegalStateException("模拟：流水改指向失败")
        }
        val newTransactions = transactionsState.value.map {
            if (it.categoryId == sourceId) it.copy(categoryId = targetId) else it
        }

        // 6.3 可选：目标改名成源的名字
        val newCategories = categoriesState.value
            .let { list ->
                if (renameTargetToSource && target.name != source.name) {
                    list.map { if (it.id == targetId) it.copy(name = source.name) else it }
                } else {
                    list
                }
            }
            // 6.4 删源分类
            .filter { it.id != sourceId }

        // ===== 7. 一次性写入 =====
        categoryBudgetsState.value = newBudgets
        transactionsState.value = newTransactions
        categoriesState.value = newCategories
        categoryAccountById.remove(sourceId)
    }

    /**
     * 测试钩子：让合并在「流水改指向」那一步抛异常。
     *
     * 用来验证**原子性**：失败时分类不能被删、流水不能被改指向。
     * 真库那条链由 androidTest（`CategoryMergeDaoTest`）用真 FK 违约验证。
     */
    var failOnRepointTransactions: Boolean = false

    /**
     * 取合并要用的分类，并顺带把「不存在」与「属于别的账户」区分开。
     */
    private fun requireMergeCategory(
        id: Long,
        notFoundReason: CategoryMergeNotAllowedException.Reason,
    ): FinanceCategory {
        val category = categoriesState.value.firstOrNull { it.id == id }
            ?: throw CategoryMergeNotAllowedException(notFoundReason, "分类 $id 不存在")
        val owner = categoryAccountById[id] ?: currentAccountId
        if (owner != currentAccountId) {
            throw CategoryMergeNotAllowedException(
                CategoryMergeNotAllowedException.Reason.DIFFERENT_ACCOUNT,
                "分类 $id 属于别的账户，不能参与合并",
            )
        }
        return category
    }

    override suspend fun reorderCategories(type: TransactionType, orderedIds: List<Long>) {
        val group = categoriesState.value.filter { it.type == type }
        if (group.isEmpty()) return
        val groupIds = group.map { it.id }
        val groupIdSet = groupIds.toSet()
        val known = orderedIds.filter { it in groupIdSet }
        val knownSet = known.toSet()
        val missing = groupIds.filter { it !in knownSet }
        val finalOrder = known + missing
        val orderById = finalOrder.withIndex().associate { (index, id) -> id to index }
        categoriesState.value = categoriesState.value.map { category ->
            val newOrder = orderById[category.id]
            if (newOrder == null) category else category.copy(sortOrder = newOrder)
        }
    }

    // ===== Monthly Budget =====

    override fun observeCurrentMonthBudget(): Flow<MonthlyBudget?> {
        val currentYm = currentYearMonth()
        return budgetsState.map { list -> list.firstOrNull { it.yearMonth == currentYm } }
    }

    override fun observeAllBudgets(): Flow<List<MonthlyBudget>> = budgetsState

    override suspend fun setMonthlyBudget(
        yearMonth: String,
        totalAmount: Long,
        isAutoRefresh: Boolean,
        carryOverEnabled: Boolean,
        warningThreshold: Long?,
    ): Long {
        // null 落 0 分（与 Impl 一致；详见 SetMonthlyBudgetUseCase.invoke 的 nullable 重载）
        val stored = warningThreshold ?: 0L
        val list = budgetsState.value
        val existing = list.firstOrNull { it.yearMonth == yearMonth }
        val now = System.currentTimeMillis()
        return if (existing == null) {
            val id = nextBudgetId++
            budgetsState.value = list + MonthlyBudget(
                id = id,
                yearMonth = yearMonth,
                totalAmount = totalAmount,
                isAutoRefresh = isAutoRefresh,
                carryOverEnabled = carryOverEnabled,
                warningThreshold = stored,
                createdAt = now,
                updatedAt = now,
            )
            id
        } else {
            budgetsState.value = list.map {
                if (it.id == existing.id) it.copy(
                    totalAmount = totalAmount,
                    isAutoRefresh = isAutoRefresh,
                    carryOverEnabled = carryOverEnabled,
                    warningThreshold = stored,
                    updatedAt = now,
                ) else it
            }
            existing.id
        }
    }

    // ===== Phase 30 记账改造：分类预算 =====

    override fun observeCategoryBudgets(yearMonth: String): Flow<List<CategoryBudget>> =
        categoryBudgetsState.map { list -> list.filter { it.yearMonth == yearMonth } }

    /**
     * 按分类的支出合计（**只算支出**），单位：**分**
     *
     * ⚠️ Fake 用**自然月**区间（真库按记账账期，见 `FinanceRepositoryImpl`）。
     * 默认截止日 = 1 号时两者一致；只有测试专门改了截止日才会差 ——
     * 而那种测试本来就不走 Fake（走真库的 RepositoryImpl）。
     *
     * ## 为什么这里不用换算
     *
     * 累加的源是 [Transaction.amount] —— **领域模型已经是「分」**（Phase 31 3.3），
     * 不是 Entity、也不是「元」。所以 `sumOf` 直接就是分，不需要 [yuanToCents]。
     * 真要是哪天源变回「元」，这里必须显式转 —— 分与元差 100 倍，
     * 而这种错误在断言里往往看不出来（12 元会变成 12 分，量级差 100 倍）。
     */
    override fun observeExpenseByCategory(yearMonth: String): Flow<Map<Long, Long>> =
        transactionsState.map { list ->
            list.asSequence()
                .filter { it.type == TransactionType.EXPENSE }
                .filter { yearMonthOf(it.date) == yearMonth }
                .groupBy { it.categoryId }
                .mapValues { (_, tx) -> tx.sumOf { it.amount } }
        }

    override suspend fun setCategoryBudget(
        categoryId: Long,
        yearMonth: String,
        amount: Long,
    ): Long {
        val list = categoryBudgetsState.value
        val existing = list.firstOrNull { it.categoryId == categoryId && it.yearMonth == yearMonth }
        return if (existing == null) {
            val id = nextCategoryBudgetId++
            categoryBudgetsState.value = list + CategoryBudget(
                id = id,
                accountId = CURRENT_ACCOUNT_ID,
                categoryId = categoryId,
                yearMonth = yearMonth,
                amount = amount,
            )
            id
        } else {
            // 覆盖：id 不变（与真库 RepositoryImpl 一致 —— 备份 diff 靠 id 判等）
            categoryBudgetsState.value = list.map {
                if (it.id == existing.id) it.copy(amount = amount) else it
            }
            existing.id
        }
    }

    override suspend fun clearCategoryBudget(categoryId: Long, yearMonth: String) {
        categoryBudgetsState.value = categoryBudgetsState.value.filter {
            !(it.categoryId == categoryId && it.yearMonth == yearMonth)
        }
    }

    /** 造一条分类预算（测试直接塞行用）；金额单位：**元**（见类注释的「两层口径」） */
    suspend fun seedCategoryBudget(
        categoryId: Long,
        yearMonth: String,
        amount: Double,
    ): Long = setCategoryBudget(categoryId, yearMonth, yuanToCents(amount))

    // ===== Daily Pool =====

    override fun observeTodayPool(): Flow<DailyPool?> {
        val todayStart = todayStartMillis()
        return dailyPoolsState.map { list -> list.firstOrNull { it.date == todayStart } }
    }

    override suspend fun refreshDailyPool(today: Long) {
        refreshDailyPoolCallCount += 1
        lastRefreshToday = today
        // Fake 简单实现：当日 pool 不存在则创建占位记录（确保 flow 可观察）。
        val dayStart = startOfDay(today)
        val exists = dailyPoolsState.value.any { it.date == dayStart }
        if (!exists) {
            val id = nextPoolId++
            dailyPoolsState.value = dailyPoolsState.value + DailyPool(
                id = id,
                date = dayStart,
                dailyBudget = 0L,
                remainingAmount = 0L,
                lastUpdated = System.currentTimeMillis(),
            )
        }
    }

    /**
     * 批次 D：塞一条指定日期的 `daily_pools` 行（结算测试用）
     *
     * 真库里这行是 `refreshDailyPool` / `recordExpense` 写的；
     * Fake 里 `refreshDailyPool` 只建今天那一行、额度恒为 0，测不出结算额，
     * 所以给测试一个直接塞行的口子。
     *
     * 金额入参单位是**元**（见类注释的「两层口径」），落进 [DailyPool] 前转成分。
     */
    fun seedDailyPool(
        date: Long,
        dailyBudget: Double = 0.0,
        totalIncomeToday: Double = 0.0,
        totalSpentToday: Double = 0.0,
    ) {
        val id = nextPoolId++
        val budget = yuanToCents(dailyBudget)
        val income = yuanToCents(totalIncomeToday)
        val spent = yuanToCents(totalSpentToday)
        dailyPoolsState.value = dailyPoolsState.value + DailyPool(
            id = id,
            date = date,
            dailyBudget = budget,
            remainingAmount = budget + income - spent,
            totalSpentToday = spent,
            totalIncomeToday = income,
            carryOver = 0L,
            lastUpdated = System.currentTimeMillis(),
        )
    }

    // ===== 批次 D：零钱池日切结算 =====

    override fun observeCoinPool(): Flow<CoinPool?> =
        coinPoolsState.map { list -> list.firstOrNull() }

    /**
     * Fake 版日切结算（结算到 [settledDate] 那一天，含）
     *
     * 语义与真库一致：
     * - 结算额 = 当日净结余（`dailyBudget + totalIncomeToday - totalSpentToday`）
     * - 那天没有 `daily_pools` 行 → 不产生结转（但水位线照样推进）
     * - 已结算到这一天 → **不重复累加**（幂等）
     */
    override suspend fun settleCoinPool(settledDate: LocalDate): CoinPoolSettlement {
        val zone = ZoneId.systemDefault()
        val dayStart = settledDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val existing = coinPoolsState.value.firstOrNull()
        val balance = existing?.balance ?: 0L

        // 幂等：水位线已经到这一天 → 不再重复累加
        if ((existing?.lastSettledDate ?: 0L) >= dayStart) {
            return CoinPoolSettlement(
                settledDate = dayStart,
                settledDays = 0,
                settledAmount = 0L,
                balance = balance,
            )
        }

        val row = dailyPoolsState.value.firstOrNull { it.date == dayStart }
        val amount = if (row == null) {
            0L
        } else {
            CoinPoolSettlementCalculator.settleAmount(
                dailyBudget = row.dailyBudget,
                totalIncomeToday = row.totalIncomeToday,
                totalSpentToday = row.totalSpentToday,
            )
        }
        val newBalance = balance + amount
        val now = System.currentTimeMillis()
        coinPoolsState.value = listOf(
            if (existing == null) {
                CoinPool(
                    id = nextCoinPoolId++,
                    accountId = CURRENT_ACCOUNT_ID,
                    balance = newBalance,
                    note = null,
                    createdAt = now,
                    updatedAt = now,
                    lastSettledDate = dayStart,
                )
            } else {
                existing.copy(
                    balance = newBalance,
                    updatedAt = now,
                    lastSettledDate = dayStart,
                )
            },
        )
        return CoinPoolSettlement(
            settledDate = dayStart,
            settledDays = if (row == null) 0 else 1,
            settledAmount = amount,
            balance = newBalance,
        )
    }

    // ===== 测试辅助 =====

    fun reset() {
        categoriesState.value = emptyList()
        transactionsState.value = emptyList()
        budgetsState.value = emptyList()
        categoryBudgetsState.value = emptyList()
        nextCategoryBudgetId = 1L
        dailyPoolsState.value = emptyList()
        coinPoolsState.value = emptyList()
        nextCoinPoolId = 1L
        budgetSummariesState.value = emptyList()
        balanceSumsState.value = emptyList()
        globalMonthlySumsState.value = null
        pairIdByTxId.clear()
        categoryAccountById.clear()
        recurringExpensesState.value = emptyList()
        generatedRecurringTransactions.clear()
        nextRecurringExpenseId = 1L
        currentAccountId = 1L
        nextCategoryId = 1L
        nextTxId = 1L
        nextBudgetId = 1L
        nextPoolId = 1L
        refreshDailyPoolCallCount = 0
        transferCallCount = 0
        lastTransferToAccountId = null
        lastRefreshToday = 0L
    }

    private fun currentYearMonth(): String =
        java.time.LocalDate.now().let { "%04d-%02d".format(it.year, it.monthValue) }

    /** 时间戳 → 自然月 "yyyy-MM"（Fake 的账期区间用自然月，见 observeExpenseByCategory） */
    private fun yearMonthOf(epochMillis: Long): String {
        val zone = java.time.ZoneId.systemDefault()
        val date = java.time.Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        return "%04d-%02d".format(date.year, date.monthValue)
    }

    private fun todayStartMillis(): Long = startOfDay(System.currentTimeMillis())

    private fun startOfDay(epochMillis: Long): Long {
        val zone = java.time.ZoneId.systemDefault()
        return java.time.Instant.ofEpochMilli(epochMillis)
            .atZone(zone)
            .toLocalDate()
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
    }

    // ===== 测试辅助 helpers（7b 加） =====

    /** 快速建一个支出分类，返回 id */
    suspend fun seedExpenseCategory(
        name: String,
        sortOrder: Int = 0,
        isDefault: Boolean = false,
    ): Long {
        val id = nextCategoryId++
        categoriesState.value = categoriesState.value + FinanceCategory(
            id = id,
            name = name,
            type = TransactionType.EXPENSE,
            iconName = "Restaurant",
            color = 0xFFE91E63.toInt(),
            isDefault = isDefault,
            sortOrder = sortOrder,
        )
        categoryAccountById[id] = currentAccountId
        return id
    }

    /** 快速建一个收入分类，返回 id（测「组内排序互不影响」用） */
    suspend fun seedIncomeCategory(
        name: String,
        sortOrder: Int = 0,
    ): Long {
        val id = nextCategoryId++
        categoriesState.value = categoriesState.value + FinanceCategory(
            id = id,
            name = name,
            type = TransactionType.INCOME,
            iconName = "AccountBalanceWallet",
            color = 0xFF4DB6AC.toInt(),
            sortOrder = sortOrder,
        )
        categoryAccountById[id] = currentAccountId
        return id
    }

    /**
     * 快速建一笔交易（走 Repository 接口等价路径），返回 id
     *
     * ⚠️ Phase 5：本方法**不能**传转账类型。转账必须成对写入，
     * 单传一行会让下游测试跑在一个真库永远不会出现的数据形状上。
     *
     * 金额入参单位是**元**（见类注释的「两层口径」），落库前转成分。
     */
    suspend fun seedTransaction(
        type: TransactionType,
        amount: Double,
        categoryId: Long,
        note: String?,
        date: Long,
    ): Long {
        require(!type.isTransfer) {
            "seedTransaction 不支持转账类型：请改用 transfer()，它会成对写入"
        }
        return addTransaction(type, yuanToCents(amount), categoryId, note, date, attachmentUri = null)
    }

    // ===== Phase 30 记账改造：固定支出 =====

    override fun observeRecurringExpenses(): Flow<List<RecurringExpense>> =
        recurringExpensesState

    override suspend fun upsertRecurringExpense(expense: RecurringExpense): Long {
        val id = if (expense.id > 0L) expense.id else nextRecurringExpenseId++
        val existing = recurringExpensesState.value.firstOrNull { it.id == id }
        val now = System.currentTimeMillis()
        // 与真实现一致：水位线与 createdAt 以**库里那份**为准，
        // 调用方手里那份对象多半没有水位线（UI 改完就交回来）。
        val stored = expense.copy(
            id = id,
            accountId = currentAccountId,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            lastGeneratedYearMonth = existing?.lastGeneratedYearMonth
                ?: expense.lastGeneratedYearMonth,
        )
        recurringExpensesState.value =
            recurringExpensesState.value.filterNot { it.id == id } + stored
        return id
    }

    override suspend fun deleteRecurringExpense(id: Long) {
        recurringExpensesState.value = recurringExpensesState.value.filterNot { it.id == id }
    }

    override suspend fun setRecurringExpenseEnabled(id: Long, enabled: Boolean) {
        recurringExpensesState.value = recurringExpensesState.value.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
    }

    override suspend fun generateRecurringExpenses(today: Long): Int {
        val zone = ZoneId.systemDefault()
        val todayDate = Instant.ofEpochMilli(today).atZone(zone).toLocalDate()
        var generated = 0
        for (expense in recurringExpensesState.value) {
            if (!expense.enabled) continue
            val plans = RecurringExpenseSchedule.plansFor(
                expense = expense,
                policy = cutoffPolicy,
                today = todayDate,
                zone = zone,
            )
            for (plan in plans) {
                // 幂等：水位线已经是这个账期月 → 不再生成
                val current = recurringExpensesState.value.firstOrNull { it.id == expense.id }
                    ?: continue
                if (current.lastGeneratedYearMonth == plan.cycleYearMonth) continue
                val txId = nextTxId++
                transactionsState.value = transactionsState.value + Transaction(
                    id = txId,
                    amount = expense.amount,
                    type = TransactionType.EXPENSE,
                    categoryId = expense.categoryId,
                    date = plan.dueDate.atStartOfDay(zone).toInstant().toEpochMilli(),
                    note = expense.name,
                    createdAt = System.currentTimeMillis(),
                    source = "固定支出",
                )
                recurringExpensesState.value = recurringExpensesState.value.map {
                    if (it.id == expense.id) {
                        it.copy(lastGeneratedYearMonth = plan.cycleYearMonth)
                    } else {
                        it
                    }
                }
                generatedRecurringTransactions += GeneratedRecurringTransaction(
                    expenseId = expense.id,
                    accountId = expense.accountId,
                    cycleYearMonth = plan.cycleYearMonth,
                    dueDate = plan.dueDate,
                    amount = expense.amount,
                    transactionId = txId,
                )
                generated++
            }
        }
        return generated
    }

    /**
     * 造一条固定支出登记（可指定所属账户，测跨账户用）
     *
     * 走 [upsertRecurringExpense] 等价路径，但允许指定 accountId ——
     * 真实现里账户由「当前账户」决定，而跨账户场景需要一个非当前账户的登记。
     *
     * 金额入参单位是**元**（见类注释的「两层口径」），落进 [RecurringExpense] 前转成分。
     */
    suspend fun seedRecurringExpense(
        accountId: Long,
        categoryId: Long,
        name: String,
        amount: Double,
        dayOfMonth: Int,
        enabled: Boolean = true,
        createdAt: Long = System.currentTimeMillis(),
        lastGeneratedYearMonth: String? = null,
    ): Long {
        val id = nextRecurringExpenseId++
        recurringExpensesState.value = recurringExpensesState.value + RecurringExpense(
            id = id,
            accountId = accountId,
            categoryId = categoryId,
            name = name,
            amount = yuanToCents(amount),
            dayOfMonth = dayOfMonth,
            enabled = enabled,
            lastGeneratedYearMonth = lastGeneratedYearMonth,
            createdAt = createdAt,
            updatedAt = createdAt,
        )
        return id
    }

    private companion object {
        /** Fake 里的转账分类占位 id（真库靠查表拿，Fake 不需要外键） */
        const val TRANSFER_CATEGORY_ID = -2L

        /** Fake 单账本模型下「当前账户」的固定 id，仅用于填 transferAccountId */
        const val CURRENT_ACCOUNT_ID = 1L
    }
}

/**
 * Phase 30 记账改造：Fake 里「自动生成的固定支出流水」记录
 *
 * 单独记一份的原因：[Transaction] 领域模型**不带 accountId**，
 * 跨账户断言（「A 的固定支出不在 B 生成」）需要知道每笔流水属于哪个账户。
 *
 * 金额单位：**分**（Phase 31 3.3）—— 它记的就是那笔生成的流水的金额，
 * 而流水的金额已经是分。
 */
data class GeneratedRecurringTransaction(
    val expenseId: Long,
    val accountId: Long,
    val cycleYearMonth: String,
    val dueDate: LocalDate,
    val amount: Long,
    val transactionId: Long,
)
