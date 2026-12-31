package com.example.personalassistant.feature.finance.data.repository

import com.example.personalassistant.core.category.CategoryReorder
import androidx.room.withTransaction
import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.utils.LikeEscape
import com.example.personalassistant.core.database.AppDatabase
import com.example.personalassistant.core.di.IoDispatcher
import com.example.personalassistant.feature.finance.data.local.CoinPoolSettlementPlan
import com.example.personalassistant.feature.finance.data.local.CategoryBudgetDao
import com.example.personalassistant.feature.finance.data.local.CategoryBudgetEntity
import com.example.personalassistant.feature.finance.data.local.CategorySortOrder
import com.example.personalassistant.feature.finance.data.local.DailyPoolEntity
import com.example.personalassistant.feature.finance.data.local.FinanceDao
import com.example.personalassistant.feature.finance.data.local.MonthlyBudgetEntity
import com.example.personalassistant.feature.finance.data.local.TransactionEntity
import com.example.personalassistant.feature.finance.data.mapper.toDomain
import com.example.personalassistant.feature.finance.data.mapper.toEntity
import com.example.personalassistant.feature.finance.data.seed.DefaultCategories
import com.example.personalassistant.feature.finance.domain.BillingCycle
import com.example.personalassistant.feature.finance.domain.MonthCutoffPolicy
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
import com.example.personalassistant.feature.finance.domain.util.CoinPoolDayRow
import com.example.personalassistant.feature.finance.domain.util.RecurringExpenseSchedule
import com.example.personalassistant.feature.profile.data.AccountRepository
import com.example.personalassistant.feature.profile.data.CurrentAccountRepository
import com.example.personalassistant.feature.settings.FinanceCutoffSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 7a：记账仓库实现
 *
 * ## 设计要点
 * - 所有 IO 走 [dispatcher]（IoDispatcher）
 * - 写入流水走 FinanceDao 的事务方法（recordExpense / recordIncome / deleteTransactionAndRollbackPool），
 *   保证 transactions + daily_pools 的原子性
 * - refreshDailyPool 完整实现说明书 5.3.2 零钱池算法（涟宝解读版）：
 *   1. 取当月预算；不存在 → no-op
 *   2. 取当月已支出
 *   3. dailyBudget = (totalAmount - 已支出) / 当月剩余天数（含今日，最少 1 天）
 *   4. carryOver = carryOverEnabled ? max(0, 昨日 pool.remainingAmount) : 0
 *   5. 幂等：当日 pool 已存在 → no-op
 *   6. 不存在 → 新建 pool（remainingAmount = dailyBudget + carryOver）
 *
 * ## Phase 3：账户隔离怎么落在这里（接口签名一个都没改）
 * - **写路径**（suspend）：先 `awaitAccountId()` 取快照，再 `entity.copy(accountId = ...)`；
 *   DAO 的事务方法一律从 entity 的 accountId 派生零钱池归属。
 * - **读路径**（Flow）：统一走 `observeForCurrentAccount { dao.query(it, ...) }`。
 *   切账户 → DataStore 发新值 → 整条读流重订阅 → 记账页/预算/零钱池/搜索结果自动换新账本，
 *   UI 侧不需要任何手动 refresh。
 *
 * ⚠️ 读路径**只能**走 [accountIdFlow]。历史教训：这版初稿曾用
 * `flowOf(常量)` 包一层「快照」，结果读路径永远停在默认账户 —— 编译和现有单测都发现不了，
 * 表现为静默错账。新增任何 observe/search 方法时，务必 flatMapLatest 到 [accountIdFlow]。
 *
 * ## Phase 5：转账与跨账户汇总
 * - **转账不走 [addTransaction]**：那个方法的签名里没有账户参数（写死当前账户），
 *   而转账天生需要两个账户。把它硬塞进 enum 分支还会让记账页的类型分段按钮
 *   从 2 项变 4 项、其中 2 项非法，所以走独立的 [transfer]。
 * - [addTransaction] 里的 `when (type)` 对转账类型**显式抛错**而不是默默处理：
 *   这个 when 走的是 enum（穷尽），新增枚举值编译器会强制这里表态 ——
 *   这正是选「新增 enum 值」而不是「复用支出/收入」时指望得到的保护。
 * - 三个汇总读（预算行 / 余额分量 / 全局月度）**故意不 flatMapLatest 到当前账户**，
 *   与上面那条铁律不矛盾：它们要的语义就是「所有账户」。
 * - [observeCategories] 过滤掉内置「转账」分类：分类管理页走的是不过滤 type 的
 *   全量查询，不挡就会多出一个用户从未创建、且删掉后第一次转账就撞外键的分类行。
 *
 * ## Phase 5：依赖 [AccountRepository] 会不会成 Hilt 环
 * 不会。[AccountRepository] 的实现只依赖 UserProfileDao / FinanceDao /
 * CurrentAccountRepository / AvatarStorage，**不**依赖 FinanceRepository。
 * 方向是 FinanceRepositoryImpl → AccountRepository，单向。
 */
@Singleton
class FinanceRepositoryImpl @Inject constructor(
    private val financeDao: FinanceDao,
    private val categoryBudgetDao: CategoryBudgetDao,
    private val database: AppDatabase,
    private val currentAccountRepository: CurrentAccountRepository,
    private val accountRepository: AccountRepository,
    private val settingsRepository: FinanceCutoffSettings,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
) : FinanceRepository {

    /** 当前账户 id 的读源头：订阅即建立，切账户即重发 */
    private val accountIdFlow: Flow<Long> = currentAccountRepository.currentAccountIdFlow()

    /** 当前账户的只读查询统一入口，防止各读路径各自拼 flatMapLatest 时漏掉账户切换。 */
    private fun <T> observeForCurrentAccount(
        query: (accountId: Long) -> Flow<T>,
    ): Flow<T> = accountIdFlow.flatMapLatest(query)

    /**
     * 记账账期的月截止日策略
     *
     * 默认 1 号 = 自然月，与本设置上线前行为完全一致。
     * 用户改了之后，所有按月聚合的读路径都跟着改用新账期。
     */
    private val cutoffPolicyFlow: Flow<MonthCutoffPolicy> = combine(
        settingsRepository.financeMonthCutoffDay,
        settingsRepository.financeMonthCutoffFallbackDay,
        settingsRepository.financeMonthCutoffEffectiveFrom,
    ) { day, fallbackDay, effectiveFrom ->
        MonthCutoffPolicy(cutoffDay = day, fallbackDay = fallbackDay, effectiveFromYm = effectiveFrom)
    }

    // ===================== 流水 =====================

    override suspend fun addTransaction(
        type: TransactionType,
        amount: Long,
        categoryId: Long,
        note: String?,
        date: Long,
        attachmentUri: String?,
        linkedTaskId: Long?,
    ): Long = withContext(dispatcher) {
        val accountId = awaitAccountId()
        val poolDate = startOfDayMillis(date)
        val txEntity = TransactionEntity(
            id = 0L,
            accountId = accountId,
            amount = amount,
            type = type.storageValue,
            categoryId = categoryId,
            date = date,
            note = note,
            createdAt = System.currentTimeMillis(),
            source = if (linkedTaskId != null) "清单" else "手动",
            attachmentUri = attachmentUri,
            linkedTaskId = linkedTaskId,
        )
        when (type) {
            TransactionType.EXPENSE ->
                financeDao.recordExpense(txEntity, poolDate, amount)
            TransactionType.INCOME ->
                financeDao.recordIncome(txEntity, poolDate, amount)
            // Phase 5：转账必须走 [transfer]（同时写两个账户的两行）。
            // 到这里只可能有一条路径：调用方绕过 UI 直接拿 TRANSFER_* 调本方法。
            // 抛错而不是「归到支出处理」：后者会静默记一笔假支出且错扣零钱池。
            TransactionType.TRANSFER_OUT, TransactionType.TRANSFER_IN ->
                throw IllegalArgumentException(
                    "转账流水请走 FinanceRepository.transfer()，" +
                        "addTransaction 不处理 ${type.name}（会漏写配对行）",
                )
        }
    }

    override suspend fun deleteTransaction(id: Long) = withContext(dispatcher) {
        val accountId = awaitAccountId()
        val tx = financeDao.getTransactionById(accountId, id) ?: return@withContext
        // Phase 5 守卫：转账必须成对删，走这里会留下半对（对方白得钱）。
        // 不默默改成 deleteTransfer 而是报错：调用方明确选了哪个方法，
        // 替他换语义会让「删的到底是什么」变成猜谜。
        requireNotTransfer(tx.type, "删除")
        val poolDate = startOfDayMillis(tx.date)
        financeDao.deleteTransactionAndRollbackPool(tx, poolDate)
    }

    override suspend fun updateTransaction(
        id: Long,
        type: TransactionType,
        amount: Long,
        categoryId: Long,
        note: String?,
        date: Long,
        attachmentUri: String?,
    ): Unit = withContext(dispatcher) {
        val accountId = awaitAccountId()
        // 1. 取旧 tx（带 accountId 守卫：别的账户的同 id 流水改不到）；不存在 → no-op
        val oldTx = financeDao.getTransactionById(accountId, id) ?: return@withContext
        // Phase 5：转账不支持原地编辑。除了「UI 不提供入口」以外，还要在数据层拦住：
        // 否则 CSV 导入、备份恢复、日后新增的任何调用方都能触发
        // DAO 里那个 Int when 的不匹配分支，结果是旧行被删、新行不插入（转账静默消失）。
        requireNotTransfer(oldTx.type, "编辑")
        require(type != TransactionType.TRANSFER_OUT && type != TransactionType.TRANSFER_IN) {
            "不能把一笔普通流水改成转账：转账必须同时写两个账户的两行"
        }
        // 2. 构造新 tx（保留 createdAt / source / accountId，便于审计与归属）
        val newTx = oldTx.copy(
            amount = amount,
            type = type.storageValue,
            categoryId = categoryId,
            date = date,
            note = note,
            attachmentUri = attachmentUri,
        )
        // 3. 走 DAO 事务方法：退旧 pool + 应用新 pool
        financeDao.transactionalUpdateTransaction(oldTx, newTx)
    }

    // ===================== Phase 5：跨账户转账 =====================

    /**
     * 一笔转账 = 两条配对流水。所有校验都在写入之前，写入走 DAO 的 @Transaction。
     *
     * 校验顺序（先便宜后贵，任一不过就**不写任何数据**）：
     * 金额 → 不转给自己 → 目标存在 → 双方都有转账分类 → 余额充足
     */
    override suspend fun transfer(
        toAccountId: Long,
        amount: Long,
        note: String?,
        date: Long,
        allowNegativeBalance: Boolean,
    ): Long = withContext(dispatcher) {
        val fromAccountId = awaitAccountId()

        if (amount <= 0L) {
            throw TransferNotAllowedException(
                TransferNotAllowedException.Reason.INVALID_AMOUNT,
                "转账金额必须大于 0",
            )
        }
        if (fromAccountId == toAccountId) {
            throw TransferNotAllowedException(
                TransferNotAllowedException.Reason.SELF_TRANSFER,
                "不能向当前账户自己转账",
            )
        }
        val target = accountRepository.findAccount(toAccountId)
            ?: throw TransferNotAllowedException(
                TransferNotAllowedException.Reason.TARGET_NOT_FOUND,
                "目标账户不存在（可能已被删除）",
            )

        // 两个账户各自的转账分类都必须存在：categoryId 是 NOT NULL + 复合外键，
        // 缺任何一个都会让写入在事务里撞外键 —— 那时报的是 SQLite 错误码，
        // 用户完全看不懂。提前拦成可读文案，且**不静默补插分类行**。
        val fromCategory = requireTransferCategory(fromAccountId, "当前账户")
        val toCategory = requireTransferCategory(toAccountId, "「${target.name}」")

        if (!allowNegativeBalance) {
            val balance = currentBalance(fromAccountId)
            if (balance < amount) {
                throw TransferNotAllowedException(
                    TransferNotAllowedException.Reason.INSUFFICIENT_BALANCE,
                    "余额不足：当前 %.2f，需转 %.2f".format(centsToYuan(balance), centsToYuan(amount)),
                )
            }
        }

        val pairId = java.util.UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val trimmedNote = note?.trim()?.takeIf { it.isNotEmpty() }

        val outTx = TransactionEntity(
            id = 0L,
            accountId = fromAccountId,
            amount = amount,
            type = TransactionType.TRANSFER_OUT.storageValue,
            categoryId = fromCategory.id,
            date = date,
            note = trimmedNote,
            createdAt = now,
            source = SOURCE_TRANSFER,
            transferAccountId = toAccountId,
            transferPairId = pairId,
        )
        // 用 copy 而不是另写一个构造：两条流水除了账户/类型/分类/transferAccountId
        // 这四个字段外必须完全一致（金额、日期、备注、createdAt、pairId）。
        // 手写两遍迟早会漏一个字段，而那种不一致在 UI 上只是「两条时间差了几毫秒」，根本看不出来。
        val inTx = outTx.copy(
            id = 0L, // 必须重置：否则两条抢同一个主键，REPLACE 会把刚插入的那条顶掉
            accountId = toAccountId,
            type = TransactionType.TRANSFER_IN.storageValue,
            categoryId = toCategory.id,
            transferAccountId = fromAccountId,
        )
        financeDao.recordTransferPair(outTx, inTx)
    }

    override suspend fun deleteTransfer(id: Long): Int = withContext(dispatcher) {
        val accountId = awaitAccountId()
        financeDao.deleteTransferPair(accountId, id)
    }

    // ===================== Phase 5：跨账户汇总读 =====================
    // ⚠️ 以下三个**不**包 accountIdFlow：它们的语义就是「所有账户加起来」。
    // 若哪天给它们加了 flatMapLatest，汇总会静默变成「只剩当前账户」，
    // 而账面看起来完全正常 —— 这是本轮最容易被无意破坏的地方。

    override fun observeAccountBudgetSummaries(): Flow<List<AccountBudgetSummary>> =
        cutoffPolicyFlow.flatMapLatest { policy ->
            val zone = ZoneId.systemDefault()
            val ym = BillingCycle.yearMonthOf(LocalDate.now(zone), policy, zone)
            // 账期区间：左闭右开，与 getMonthlyExpense 用同一套口径，不拿 BETWEEN
            val (monthStart, monthEnd) = BillingCycle.rangeOf(ym, policy, zone)
            financeDao.observeAccountBudgetSummaries(ym, monthStart, monthEnd)
        }

    override fun observeBalanceSums(): Flow<List<AccountBalanceSum>> =
        financeDao.getBalanceSums()

    override fun observeGlobalMonthlySums(): Flow<GlobalMonthlySums?> =
        cutoffPolicyFlow.flatMapLatest { policy ->
            val zone = ZoneId.systemDefault()
            val ym = BillingCycle.yearMonthOf(LocalDate.now(zone), policy, zone)
            val (monthStart, monthEnd) = BillingCycle.rangeOf(ym, policy, zone)
            financeDao.getGlobalMonthlySums(monthStart, monthEnd)
        }

    override fun observeAllTransactions(): Flow<List<Transaction>> =
        observeForCurrentAccount { accountId ->
            financeDao.observeAllTransactions(accountId)
        }.map { list -> list.map { it.toDomain() } }

    override fun observeTransactionsBetween(start: Long, end: Long): Flow<List<Transaction>> =
        observeForCurrentAccount { accountId ->
            financeDao.observeBetween(accountId, start, end)
        }.map { list -> list.map { it.toDomain() } }

    override fun observeByTypeBetween(
        type: TransactionType,
        start: Long,
        end: Long,
    ): Flow<List<Transaction>> =
        observeForCurrentAccount { accountId ->
            financeDao.observeByTypeBetween(accountId, type.storageValue, start, end)
        }.map { list -> list.map { it.toDomain() } }

    override fun searchTransactions(keyword: String): Flow<List<Transaction>> =
        observeForCurrentAccount { accountId ->
            financeDao.searchTransactions(accountId, LikeEscape.contains(keyword))
        }.map { list -> list.map { it.toDomain() } }

    // ===================== 分类 =====================

    override fun observeCategories(): Flow<List<FinanceCategory>> =
        observeForCurrentAccount { accountId ->
            financeDao.observeAllCategories(accountId)
        }.map { list ->
            // 过滤内置「转账」分类（type=2）。分类管理页走的是本方法（不过滤 type 的全量查询），
            // 不挡就会多出一个用户从未创建、也看不懂的分类，而且它能被删掉 ——
            // 删完第一次转账就撞外键。
            // 按 storageValue 原始值判而不走 toDomain：toDomain 会把 2 映射成 TRANSFER_OUT，
            // 用领域值判会漏。且不过度过滤（不用「只留 0/1」的白名单），
            // 以免把用户自己建的其它分类一并误杀。
            list.filter { it.type != DefaultCategories.CATEGORY_TYPE_TRANSFER }
                .map { it.toDomain() }
        }

    override fun observeCategoriesByType(type: TransactionType): Flow<List<FinanceCategory>> =
        observeForCurrentAccount { accountId ->
            financeDao.observeCategoriesByType(accountId, type.storageValue)
        }.map { list -> list.map { it.toDomain() } }

    override fun searchCategories(keyword: String): Flow<List<FinanceCategory>> =
        observeForCurrentAccount { accountId ->
            financeDao.searchCategories(accountId, LikeEscape.contains(keyword))
        }.map { list -> list.map { it.toDomain() } }

    // 指定账户的版本：不走 accountIdFlow —— 调用方已经点名了账户，
    // 再套一层「跟随当前账户」会把语义搅乱（指定 A 账却搜出 B 账的分类）。
    override fun searchCategories(accountId: Long, keyword: String): Flow<List<FinanceCategory>> =
        financeDao.searchCategories(accountId, LikeEscape.contains(keyword))
            .map { list -> list.map { it.toDomain() } }

    override suspend fun upsertCategory(category: FinanceCategory): Long = withContext(dispatcher) {
        val accountId = awaitAccountId()
        // domain FinanceCategory 不带 accountId（对 UI 透明），归属在这里注入
        financeDao.insertCategory(category.toEntity().copy(accountId = accountId))
    }

    override suspend fun findCategoryByName(
        type: TransactionType,
        name: String,
    ): FinanceCategory? = withContext(dispatcher) {
        val accountId = awaitAccountId()
        financeDao.getCategoryByName(accountId, type.storageValue, name)?.toDomain()
    }

    override suspend fun deleteCategory(id: Long): Unit = withContext(dispatcher) {
        val accountId = awaitAccountId()
        // 1. 检查引用数（按账户统计：别的账户引用同一 categoryId 不该挡住本账户删分类）
        val count = financeDao.countTransactionsByCategory(accountId, id)
        // Phase 30 记账改造：固定支出也引用分类（外键 RESTRICT），
        // 一起挡掉 —— 否则数据库层会抛 SQLiteConstraintException，用户只看到「崩了」。
        val recurringCount = financeDao.countRecurringExpensesByCategory(accountId, id)
        if (count > 0 || recurringCount > 0) {
            throw CategoryInUseException(
                categoryId = id,
                transactionCount = count,
                recurringExpenseCount = recurringCount,
            )
        }
        // 2. 删除（带 accountId 守卫）
        val entity = financeDao.getCategoryById(accountId, id) ?: return@withContext
        // Phase 30：内置分类不可删除 —— 数据层兜底
        //
        // 这条规则以前只活在 UI 层（分类管理页对内置分类不显示删除按钮）。
        // UI 不是防线：备份导入、将来的自动化都能绕过它删掉内置分类，
        // 而内置分类只在建库/新建账户时 seed，删掉就没有任何路径会补回来。
        if (entity.isDefault) {
            throw BuiltInCategoryException(categoryId = id, categoryName = entity.name)
        }
        financeDao.deleteCategory(entity)
    }

    // ===================== Phase 30 记账改造：分类合并 =====================

    /**
     * 合并分类（原子）。
     *
     * ## 校验顺序（顺序即优先级：先挡掉最荒谬的）
     *
     * 1. 源 = 目标 → 自己合自己毫无意义，先挡
     * 2. 源必须存在于**当前账户** → 不存在 / 属于别的账户（两者给不同提示）
     * 3. 目标必须存在于**当前账户**
     * 4. 源不能是内置分类 → 见下方「内置分类为什么不能被合并掉」
     * 5. 源与目标类型必须一致（支出 vs 收入）
     *
     * ## 内置分类为什么不能被合并掉（**没有**放宽「内置分类不可删除」的规则）
     *
     * 现有规则是「内置分类（`isDefault = true`）不可删除，仅可改名」。
     * 合并会把源分类**删掉**，那等于**放宽**了这条规则。
     * 结论是**不放宽**，理由：
     *
     * - **不可恢复**：内置分类只在「首次建库」与「新建账户」时 seed
     *   （见 [DefaultCategories]），用户合并掉一次「餐饮」之后，
     *   分类选择器里就永远没有「餐饮」了，且没有任何路径会把它补回来。
     *   用户只能手工新建一个同名分类 —— 图标、颜色、`isDefault` 全都不等价。
     * - **反方向已经覆盖了真实需求**：用户最常见的合并方向是
     *   「自定义分类 → 内置分类」（奶茶 → 餐饮），那个方向**不受限制**。
     *   被限制的只有「内置 → 别的」，而那个方向很少是用户真正想要的。
     *
     * ⚠️ 顺带发现的既有缺陷：普通「删除分类」路径（[deleteCategory]）**没有** `isDefault` 守卫，
     * 「内置分类不可删除」目前**只在 UI 层**生效（[com.example.personalassistant.feature.finance.presentation.category.CategoryRow]
     * 不给内置分类显示删除按钮）。本轮**不改**那条路径（超出本任务范围，且会改变既有行为），
     * 但合并路径自己带了守卫。
     */
    override suspend fun mergeCategory(
        sourceId: Long,
        targetId: Long,
        renameTargetToSource: Boolean,
    ): Unit = withContext(dispatcher) {
        val accountId = awaitAccountId()

        // 1. 源 = 目标
        if (sourceId == targetId) {
            throw CategoryMergeNotAllowedException(
                CategoryMergeNotAllowedException.Reason.SAME_CATEGORY,
                "不能把分类合并到它自己",
            )
        }

        // 2. 源必须存在于当前账户
        val source = financeDao.getCategoryById(accountId, sourceId)
            ?: throw awaitMergeRejection(
                id = sourceId,
                notFoundReason = CategoryMergeNotAllowedException.Reason.SOURCE_NOT_FOUND,
                role = "源",
            )

        // 3. 目标必须存在于当前账户
        val target = financeDao.getCategoryById(accountId, targetId)
            ?: throw awaitMergeRejection(
                id = targetId,
                notFoundReason = CategoryMergeNotAllowedException.Reason.TARGET_NOT_FOUND,
                role = "目标",
            )

        // 4. 内置分类不能被合并掉（见本方法 KDoc）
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

        // 6. 真正的写入（跨表事务：流水改指向 + 预算合并 + 改名 + 删源，全成功或全回滚）
        //
        // ⚠️ 事务为什么在这一层而不是某个 DAO 的默认方法里：
        // 合并要同时动三张表（transactions / categories / category_budgets），
        // 而分类预算在 Phase 30 P5 已经拆去了独立的 [CategoryBudgetDao]。
        // Room 的 `@Transaction` 默认方法**只覆盖同一个 DAO 内部**的调用，
        // 跨 DAO 的原子性要用 `database.withTransaction { }`（room-ktx）。
        //
        // 事务语义没有变：流水改指向与删分类仍然同生共死 ——
        // 中途失败会整体回滚，不会留下「流水指向不存在的分类」的孤儿行。
        database.withTransaction {
            // ===== 1. 分类预算 =====
            // 按**月**处理：
            // - 目标该月**没有**预算行 → 把源的那行**转移**过去（改 categoryId，额度不变）
            // - 目标该月**已有**预算行 → 额度**累加**到目标，然后把源行删掉
            //
            // 理由：用户合并分类的动机通常是「以前的『餐饮』其实该算『日用』」，
            // 那预算也该并过去，而不是凭空消失。
            //
            // ⚠️ 顺序很关键：先处理「目标已有预算」的月份（累加 + 删源行），
            // 再处理「目标没有预算」的月份（转移）。反过来做会在
            // `UNIQUE(accountId, categoryId, yearMonth)` 上撞车。
            val budgets = categoryBudgetDao.getCategoryBudgetsForMerge(
                accountId = accountId,
                sourceId = source.id,
                targetId = target.id,
            )
            val targetByMonth = budgets
                .filter { it.categoryId == target.id }
                .associateBy { it.yearMonth }
            for (row in budgets.filter { it.categoryId == source.id }) {
                val existing = targetByMonth[row.yearMonth]
                if (existing == null) {
                    // 目标该月没有预算行 → 整行转移过去（额度不变，id 不变）
                    categoryBudgetDao.updateCategoryBudget(row.copy(categoryId = target.id))
                } else {
                    // 目标该月已有预算 → 额度累加，源行删掉
                    categoryBudgetDao.updateCategoryBudget(
                        existing.copy(amount = existing.amount + row.amount)
                    )
                    categoryBudgetDao.deleteCategoryBudgetById(row.id)
                }
            }

            // ===== 2. 流水改指向（此时目标行已存在，外键不会断）=====
            financeDao.repointTransactionsToCategory(accountId, source.id, target.id)

            // ===== 2.5 固定支出改指向（Phase 31）=====
            //
            // `recurring_expenses.categoryId` 的外键是 `ON DELETE RESTRICT` →
            // 源分类上还挂着固定支出时，下面第 4 步的 `deleteCategory(source)` 会撞外键
            // → 整个 withTransaction 回滚 → 用户只看到「合并失败：<SQLite 错误码>」。
            //
            // 修复前这个合并事务只处理三张表（category_budgets / transactions / categories），
            // **recurring_expenses 完全没被处理** —— 属于「功能写到一半」。
            // 对照：普通删除分类的路径有 [FinanceDao.countRecurringExpensesByCategory] 守卫，
            // 说明守卫是设计意图，只是合并路径漏了。
            //
            // 语义：固定支出跟着分类走 —— 用户的动机是「这两个分类其实是同一类」，
            // 固定支出属于哪一类，就该挂到合并后的目标分类上。
            val repointed = financeDao.repointRecurringExpensesToCategory(
                accountId = accountId,
                sourceId = source.id,
                targetId = target.id,
            )
            if (repointed > 0) {
                android.util.Log.i(
                    "FinanceRepository",
                    "合并分类：$repointed 条固定支出已改指目标分类",
                )
            }

            // ===== 3. 可选：把目标改名成源的名字 =====
            if (renameTargetToSource && target.name != source.name) {
                financeDao.updateCategory(target.copy(name = source.name))
            }

            // ===== 4. 删源分类 =====
            // 此时已没有任何行指向 source：流水改完了，预算也搬走了，固定支出也改指了。
            // `transactions` 的 RESTRICT 外键在这里不会拦（没有引用了），
            // `category_budgets` 的 CASCADE 也不会带走任何东西（源预算行已处理完），
            // `recurring_expenses` 的 RESTRICT 同理（已改指目标）。
            financeDao.deleteCategory(source)
        }
    }

    /**
     * 分类查不到时的拒绝原因判定：**不存在** vs **属于别的账户**。
     *
     * 这两种情况的 UI 处置完全不同：
     * - 不存在 → 「这个分类已经不在了」（刷新一下就好）
     * - 属于别的账户 → 「切换到那个账户再合并」（**必须换上下文**，重选目标没用）
     *
     * 所以要多查一次不带账户过滤的 [FinanceDao.getCategoryByIdAnyAccount] 才能区分。
     */
    private suspend fun awaitMergeRejection(
        id: Long,
        notFoundReason: CategoryMergeNotAllowedException.Reason,
        role: String,
    ): CategoryMergeNotAllowedException {
        val elsewhere = financeDao.getCategoryByIdAnyAccount(id)
        return if (elsewhere != null) {
            CategoryMergeNotAllowedException(
                CategoryMergeNotAllowedException.Reason.DIFFERENT_ACCOUNT,
                "${role}分类属于别的账户，不能参与合并",
            )
        } else {
            CategoryMergeNotAllowedException(notFoundReason, "${role}分类不存在")
        }
    }

    // ===================== Phase 30 记账改造：拖拽排序 =====================

    /**
     * 组内拖拽排序：把 [type] 分组的分类按 [orderedIds] 排序，并重新编号 `sortOrder`。
     *
     * ## 为什么要重新编号成 0,1,2,…
     *
     * 拖拽只会改「谁在前谁在后」，但 `sortOrder` 的原始值可能是任意整数
     * （内置分类是 0-7，用户新建的默认 99，还有历史遗留的重复值）。
     * 若只做相对交换，重复的 `sortOrder` 会一直在 ——
     * 而 `ORDER BY sortOrder` 对相同值的行**不保证稳定**，
     * 分类列表就会「每次进页面顺序都不一样」。
     * 重新编号顺手把这个坑填了。
     *
     * ## 为什么只动被拖的那一组
     *
     * 「不同组之间互不影响」：`sortOrder` 的值域是按 type 分段的，
     * 支出组重排不应该动收入组的值。反过来说，收入组的重复 `sortOrder`
     * 要等用户拖收入组时才会被修好 —— 这是刻意的：
     * 一次拖拽只改它该改的那一组，不做「顺手清理」。
     */
    override suspend fun reorderCategories(
        type: TransactionType,
        orderedIds: List<Long>,
    ): Unit = withContext(dispatcher) {
        val accountId = awaitAccountId()
        val group = financeDao.getCategoriesByType(accountId, type.storageValue)
        if (group.isEmpty()) return@withContext

        // Phase 32 C2：排序规则抽到 core/category/CategoryReorder（纯函数，可脱离 DB 验证）
        val finalOrder = CategoryReorder.resolveFinalOrder(
            groupIds = group.map { it.id },
            orderedIds = orderedIds,
        )
        if (finalOrder.isEmpty()) return@withContext

        val orders = finalOrder.mapIndexed { index, id -> CategorySortOrder(id = id, sortOrder = index) }
        financeDao.updateCategorySortOrders(accountId, orders)
    }

    // ===================== 月度预算 =====================

    override fun observeCurrentMonthBudget(): Flow<MonthlyBudget?> =
        combine(accountIdFlow, cutoffPolicyFlow) { accountId, policy -> accountId to policy }
            .flatMapLatest { (accountId, policy) ->
                val zone = ZoneId.systemDefault()
                val ym = BillingCycle.yearMonthOf(LocalDate.now(zone), policy, zone)
                financeDao.observeMonthlyBudget(accountId, ym)
            }.map { it?.toDomain() }

    override fun observeAllBudgets(): Flow<List<MonthlyBudget>> =
        observeForCurrentAccount { accountId ->
            financeDao.observeAllBudgets(accountId)
        }.map { list -> list.map { it.toDomain() } }

    override suspend fun setMonthlyBudget(
        yearMonth: String,
        totalAmount: Long,
        isAutoRefresh: Boolean,
        carryOverEnabled: Boolean,
        warningThreshold: Long?,
    ): Long = withContext(dispatcher) {
        val accountId = awaitAccountId()
        val now = System.currentTimeMillis()
        val existing = financeDao.getMonthlyBudget(accountId, yearMonth)
        val entity = MonthlyBudgetEntity(
            id = existing?.id ?: 0L,
            accountId = accountId,
            yearMonth = yearMonth,
            totalAmount = totalAmount,
            isAutoRefresh = isAutoRefresh,
            carryOverEnabled = carryOverEnabled,
            // null = 未设置，落 0.0；语义与"关闭警告"等价
            warningThreshold = warningThreshold ?: 0L,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        financeDao.setMonthlyBudget(entity)
        // 如果修改的是当月账期的预算，触发立即刷新（不等 Worker）
        val policy = cutoffPolicyFlow.first()
        val zone = ZoneId.systemDefault()
        val currentCycleYm = BillingCycle.yearMonthOf(LocalDate.now(zone), policy, zone)
        if (yearMonth == currentCycleYm) {
            refreshDailyPool(System.currentTimeMillis())
        }
        entity.id.takeIf { it > 0 } ?: now  // insert 后 id 不会变（Room 用 rowId）
    }

    // ===================== 分类预算（Phase 30 记账改造）====================

    override fun observeCategoryBudgets(yearMonth: String): Flow<List<CategoryBudget>> =
        observeForCurrentAccount { accountId ->
            categoryBudgetDao.observeCategoryBudgets(accountId, yearMonth)
        }.map { list -> list.map { it.toDomain() } }

    /**
     * 按分类的支出合计（**只算支出**）
     *
     * 区间用**记账账期**（[BillingCycle.rangeOf]），与 [MonthlyBudget.yearMonth] 同口径 ——
     * 截止日不是 1 号时，自然月区间会让「预算的月」和「花钱的月」错位半个月。
     *
     * 口径由 SQL 保证：`FinanceDao.getExpenseByCategory` 写死了 `type = 0`，
     * 所以收入（type=1）与转账（type=2/3）天然不进来。
     */
    override fun observeExpenseByCategory(yearMonth: String): Flow<Map<Long, Long>> =
        cutoffPolicyFlow.flatMapLatest { policy ->
            val (monthStart, monthEndExclusive) = BillingCycle.rangeOf(yearMonth, policy)
            observeForCurrentAccount { accountId ->
                financeDao.getExpenseByCategory(accountId, monthStart, monthEndExclusive)
            }
        }.map { list ->
            // ===== Phase 31 3.3：Map<Long, Long>（分）=====
            // [CategorySum.total] 现在也是 `Long`（投影类与 `transactions.amount`
            // 的整数分列一一对应），所以这里**直接用** —— 不再需要任何换算或舍入。
            //
            // ⚠️ 这里**不能**写 `yuanToCents(it.total)`：那会把 1234 分变成 123400 分（×100）。
            // 以前之所以要 `roundToLong()`，是因为投影类还是 `Double`，
            // 而 SQLite 的整数求和经 `getDouble()` 读回来在大额时可能有 1ulp 误差 ——
            // 现在类型本身就是整数，误差的来源整个消失了。
            list.associate { it.categoryId to it.total }
        }

    /**
     * 设置分类预算（**覆盖**语义）
     *
     * 「覆盖」怎么实现的：先查同 `(accountId, categoryId, yearMonth)` 的已有行，
     * 有就把它的 **id** 带过去写 —— Room 的 REPLACE 于是变成「原地更新」，
     * 行数恒为 1、id 也不变。
     *
     * ⚠️ 不这么做的话（直接 id=0 插新行），REPLACE 会「删旧行 + 插新行」：
     * 行数看着还是 1，但 id 变了 —— 备份 diff 会把它当成「删了一行 + 加了一行」，
     * 用户在预览屏上会看到一条莫名其妙的「删除」。
     */
    override suspend fun setCategoryBudget(
        categoryId: Long,
        yearMonth: String,
        amount: Long,
    ): Long = withContext(dispatcher) {
        val accountId = awaitAccountId()
        val existing = categoryBudgetDao.getCategoryBudget(accountId, yearMonth, categoryId)
        val entity = CategoryBudgetEntity(
            id = existing?.id ?: 0L,
            accountId = accountId,
            categoryId = categoryId,
            yearMonth = yearMonth,
            amount = amount,
        )
        categoryBudgetDao.setCategoryBudget(entity)
        entity.id
    }

    override suspend fun clearCategoryBudget(categoryId: Long, yearMonth: String) =
        withContext(dispatcher) {
            val accountId = awaitAccountId()
            categoryBudgetDao.deleteCategoryBudget(accountId, yearMonth, categoryId)
        }

    // ===================== 零钱池 =====================

    override fun observeTodayPool(): Flow<DailyPool?> =
        observeForCurrentAccount { accountId ->
            todayStartMillisFlow().flatMapLatest { todayStart ->
                financeDao.observeDailyPool(accountId, todayStart)
            }
        }.map { it?.toDomain() }

    /**
     * Phase 3：算法的 3 处数据读取全部按当前账户 ——
     * 预算读取、当月支出统计、昨日 pool 结转。
     * 漏任一处都会让 A 账户的支出吃掉 B 账户的日预算（静默错账，比崩溃更难发现）。
     *
     * ## 批次 C：改成「更新已存在的当天行」（修「改了预算今日剩余不动」的根因）
     *
     * 原来第 5 步是「当日 pool 已存在 → 幂等跳过」，于是：
     * 用户改本月可用余额 → 重算结果算出来了 → 被那行 `return` 丢掉 → 界面上纹丝不动。
     * 而且当天那行往往是「记账时兜底建的」（`dailyBudget = 0.0`），于是日预算恒为 0。
     *
     * 现在的语义：
     * - 当天行**不存在** → 新建（`remainingAmount = dailyBudget + carryOver`）
     * - 当天行**存在** → **更新** `dailyBudget` / `carryOver` / `remainingAmount`，
     *   其中 `remainingAmount` 按下面的不变量重算，**已花掉的部分原样保留**：
     *
     *   ```
     *   remainingAmount = dailyBudget + carryOver + totalIncomeToday - totalSpentToday
     *   ```
     *
     * 这条不变量跟 [FinanceDao.deductFromPool] / [FinanceDao.addIncomeToPool] 的写法对齐，
     * 所以「改了预算」和「记了一笔」两条路径不会互相打架。
     *
     * ⚠️ 第 3 步算 `dailyBudget` 时那个 `coerceAtLeast(0.0)` **保留** ——
     * 那是「日额度」的算法（本月已超支 → 今天不再发额度），
     * 和「今日剩余（可负）」是两个概念，别混。
     */
    override suspend fun refreshDailyPool(today: Long) = withContext(dispatcher) {
        val accountId = awaitAccountId()
        val todayPoolDate = startOfDayMillis(today)
        val zone = ZoneId.systemDefault()
        val policy = cutoffPolicyFlow.first()
        val todayDate = Instant.ofEpochMilli(today).atZone(zone).toLocalDate()
        // 当前所在账期（标签 = 段起始所在自然月）
        val ym = BillingCycle.yearMonthOf(todayDate, policy, zone)

        // 1. 取当月账期预算；不存在 → no-op
        val budget = financeDao.getMonthlyBudget(accountId, ym) ?: return@withContext

        // 2. 取当月账期已支出（含今日）
        val (monthStart, monthEndExclusive) = BillingCycle.rangeOf(ym, policy, zone)

        // 性能优化：下面这 3 个查询互不依赖（都只读，只依赖 accountId / 账期 / 日期），
        // 原来是 3 次串行 DB 往返，现在并发 → 墙钟时间按最慢的那次算。
        // 语义完全一致：
        // - 昨日 pool 依然只在 budget.carryOverEnabled 时才查（关掉结转 = 不查）
        // - 「今日 pool 已存在 → 幂等跳过」的判断用的是同一个值，只是提前读了
        val (monthExpense, yesterdayPool, todayPool) = coroutineScope {
            val expense = async {
                financeDao.getMonthlyExpense(
                    accountId = accountId,
                    monthStart = monthStart,
                    monthEnd = monthEndExclusive,
                ) ?: 0L
            }
            val yesterday = async {
                if (!budget.carryOverEnabled) {
                    null
                } else {
                    val yesterdayPoolDate = todayPoolDate - ONE_DAY_MS
                    financeDao.getDailyPool(accountId, yesterdayPoolDate)
                }
            }
            val todayExisting = async {
                financeDao.getDailyPool(accountId, todayPoolDate)
            }
            Triple(expense.await(), yesterday.await(), todayExisting.await())
        }

        // 3. dailyBudget = (totalAmount - 已支出) / 账期剩余天数（含今日，最少 1 天）
        val remainingDays = BillingCycle.remainingDays(todayDate, policy, zone)
        val remainingAmount = (budget.totalAmount - monthExpense).coerceAtLeast(0L)
        // 日额度是「月剩余 ÷ 剩余天数」—— 分除必然除不尽，这里**向下取整到分**。
        // 整数分下取整保证「分出去的额度 ≤ 月剩余」，不会凭空多发钱。
        val dailyBudget = remainingAmount / remainingDays

        // 4. carryOver：取昨日 pool.remainingAmount（>=0 才结转）
        //    （yesterdayPool 在 carryOverEnabled=false 时为 null → 0.0，与原来一致）
        val carryOver = yesterdayPool?.remainingAmount?.coerceAtLeast(0L) ?: 0L

        // 5. 写入（批次 C 修根因）：不存在 → 新建；存在 → **更新**（不丢弃重算结果）
        if (todayPool == null) {
            financeDao.insertDailyPool(
                DailyPoolEntity(
                    id = 0L,
                    accountId = accountId,
                    date = todayPoolDate,
                    dailyBudget = dailyBudget,
                    remainingAmount = dailyBudget + carryOver,
                    totalSpentToday = 0L,
                    totalIncomeToday = 0L,
                    carryOver = carryOver,
                    lastUpdated = System.currentTimeMillis(),
                )
            )
        } else {
            // 已花掉 / 已赚到的部分原样带过去，只把「今天发多少额度」换掉
            val newRemaining = dailyBudget + carryOver +
                todayPool.totalIncomeToday - todayPool.totalSpentToday
            financeDao.updateDailyPoolBudget(
                accountId = accountId,
                date = todayPoolDate,
                dailyBudget = dailyBudget,
                remainingAmount = newRemaining,
                carryOver = carryOver,
                now = System.currentTimeMillis(),
            )
        }
    }

    // ===================== 内部工具 =====================

    /** 写路径取当前账户快照（读路径请用 [accountIdFlow]，不要用这个方法） */
    private suspend fun awaitAccountId(): Long =
        currentAccountRepository.currentAccountId()

    /**
     * 当前余额 = 期初 + 流水侧净额。
     *
     * 单独抽出来是因为 [transfer] 的余额校验和 UI 显示必须用**同一个公式**，
     * 否则会出现「界面显示够用，点确认却说余额不足」这种对不上账的提示。
     */
    private suspend fun currentBalance(accountId: Long): Long {
        // ===== Phase 31 3.3：期初余额**已经是分**（Long）=====
        // [com.example.personalassistant.feature.profile.data.local.UserProfileEntity.initialBalance]
        // 是整数分列，所以这里**不需要**再 `yuanToCents(...)`。
        // 以前那层转换会把 3000 分变成 300000 分 —— 余额凭空 ×100，
        // 表现为「明明够用却说余额不足」。
        val initial = accountRepository.findAccount(accountId)?.initialBalance ?: 0L
        val flowNet = financeDao.getBalanceFlowNet(accountId) ?: 0L
        return initial + flowNet
    }

    /** 取该账户的内置转账分类；缺失即拒转（错误文案带上是哪个账户） */
    private suspend fun requireTransferCategory(
        accountId: Long,
        accountLabel: String,
    ) = financeDao.getTransferCategory(
        accountId = accountId,
        transferCategoryType = DefaultCategories.CATEGORY_TYPE_TRANSFER,
    ) ?: throw TransferNotAllowedException(
        TransferNotAllowedException.Reason.TRANSFER_CATEGORY_MISSING,
        "$accountLabel 缺少内置「转账」分类，无法记账",
    )

    /**
     * 拦住「对转账流水走普通收支的删除/编辑」。
     *
     * 为什么用抛错而不是静默改走配对删除：调用方（含未来的 CSV 导入、备份恢复）
     * 明确选了这个方法，替他换语义会让「实际删了什么」变成需要读实现才能知道的秘密。
     */
    private fun requireNotTransfer(storageType: Int, action: String) {
        if (TransactionType.fromStorageValue(storageType).isTransfer) {
            throw TransferNotAllowedException(
                TransferNotAllowedException.Reason.TRANSFER_NEEDS_PAIR_DELETE,
                "转账流水不能直接$action：请使用转账专用的成对操作，否则会留下半对转账",
            )
        }
    }

    /**
     * 当前账期标签
     *
     * 账期由 [BillingCycle] 统一计算（受「月截止日」设置影响），
     * 这里的 [policy] 决定用哪个截止日。
     */
    private suspend fun currentCycleYearMonth(
        policy: MonthCutoffPolicy,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = BillingCycle.yearMonthOf(LocalDate.now(zone), policy, zone)

    /** 把任意毫秒时间戳归到当天 00:00（用于 pool.date / 月份区间起算） */
    private fun startOfDayMillis(epochMillis: Long): Long {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        return date.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /**
     * 「今天 00:00」的时间戳流：跨零点自动发新值
     *
     * ## 为什么用本地日期算下一个零点，而不是 `todayStart + ONE_DAY_MS`
     *
     * 夏令时切换那天本地日长 23 / 25 小时，用固定毫秒数会算错一天，
     * 而且错的那天会一直错到下一次切换。
     *
     * ## 为什么多睡 1 秒
     *
     * 避开「正好卡在 00:00:00.000」那一毫秒的边界 ——
     * 那时 `nextMidnight - now` 可能是 0，循环会立刻重发同一个值。
     */
    private fun todayStartMillisFlow(): Flow<Long> = flow {
        val zone = ZoneId.systemDefault()
        while (true) {
            val now = System.currentTimeMillis()
            emit(startOfDayMillis(now))
            val nextMidnight = LocalDate.now(zone)
                .plusDays(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
            delay((nextMidnight - now).coerceAtLeast(1L) + 1_000L)
        }
    }

    // ===================== 批次 D：零钱池 =====================

    /**
     * 零钱池 = 当前账期内「今天之前」每天的净结余之和：
     * `dailyBudget + totalIncomeToday - totalSpentToday`。
     *
     * 直接订阅 `daily_pools` 实时计算，而不是读 `coin_pools` 的旧结算余额：
     * - 补记 / 删除过去某天的流水会更新那天的 `daily_pools` 行，Flow 立即重算；
     * - 每天只累计**今天之前**的日子，今天额度仍由今日剩余卡展示；
     * - 账期范围来自当前月截止日，跨过截止日进入新账期后旧账期行不在范围内，
     *   零钱池自动从 0 开始。
     */
    override fun observeCoinPool(): Flow<CoinPool?> =
        cutoffPolicyFlow.flatMapLatest { policy ->
            todayStartMillisFlow().flatMapLatest { todayStart ->
                val zone = ZoneId.systemDefault()
                val todayDate = Instant.ofEpochMilli(todayStart).atZone(zone).toLocalDate()
                val ym = BillingCycle.yearMonthOf(todayDate, policy, zone)
                val (cycleStart, _) = BillingCycle.rangeOf(ym, policy, zone)
                observeForCurrentAccount { accountId ->
                    financeDao.observeDailyPoolsBetween(accountId, cycleStart, todayStart)
                        .map { rows ->
                            val balance = CoinPoolSettlementCalculator.liveBalance(
                                rows.map { row ->
                                    CoinPoolDayRow(
                                        dailyBudget = row.dailyBudget,
                                        totalIncomeToday = row.totalIncomeToday,
                                        totalSpentToday = row.totalSpentToday,
                                    )
                                },
                            )
                            CoinPool(
                                accountId = accountId,
                                balance = balance,
                                lastSettledDate = todayStart,
                            )
                        }
                }
            }
        }.distinctUntilChanged()

    /**
     * 批次 D：零钱池日切结算
     *
     * ## 结算到哪一天
     *
     * 传进来的 [settledDate] 就是「结算到哪天」（含）。调用方
     * （[com.example.personalassistant.feature.finance.domain.usecase.SettleCoinPoolUseCase]）
     * 传的是**昨天** —— 00:01 触发时「今天」才刚开始、还没过完，
     * 拿「今天」去结算等于把还没发生的一天也结掉了。
     *
     * ## 补算起点
     *
     * - 水位线 > 0 → 从「水位线 + 1 天」开始（上次结到哪天，接着往下结）
     * - 水位线 = 0（从没结算过）→ 从**最早一条 `daily_pools` 的日期**开始
     *   （没参与过预算执行的日子没有可结算的东西）
     *
     * ## 补算时那些天怎么办
     *
     * 区间内**没有 `daily_pools` 行**的日子 → 当天没参与预算执行 → 不产生结转，
     * 直接跳过；但**水位线照样推进**（那些天永久跳过，不会反复扫）。
     *
     * ⚠️ 已知限制：用户事后补记一笔**历史日期**的流水时，
     * `recordExpense` 会给那天补建一行 `daily_pools`（额度为 0）——
     * 但那天若已被水位线跳过，就不会再回头结算它。这是「历史不追溯」的有意取舍：
     * 结算额是**当时**的决定，事后补账不该改写它。
     */
    override suspend fun settleCoinPool(settledDate: LocalDate): CoinPoolSettlement =
        withContext(dispatcher) {
            val accountId = awaitAccountId()
            val zone = ZoneId.systemDefault()
            val policy = cutoffPolicyFlow.first()
            val now = System.currentTimeMillis()

            // 1. 读水位线（已结算到哪天）
            val pool = financeDao.getCoinPool(accountId)
            val watermark = pool?.lastSettledDate ?: 0L

            val noop = CoinPoolSettlement(
                settledDate = settledDate.atStartOfDay(zone).toInstant().toEpochMilli(),
                settledDays = 0,
                // ===== Phase 31 3.3：结算额与余额都是**分**（Long）=====
                // [CoinPoolEntity.balance] 已是整数分列；这里用 `0L` 而不是 `0.0`，
                // 否则 elvis 的两支类型不一致（Long? / Double）→ 推断成 Any，编译不过。
                settledAmount = 0L,
                balance = pool?.balance ?: 0L,
            )

            // 2. 算补算起点
            val fromDate: LocalDate = if (watermark > 0L) {
                Instant.ofEpochMilli(watermark).atZone(zone).toLocalDate().plusDays(1)
            } else {
                val earliest = financeDao.getEarliestDailyPoolDate(accountId) ?: return@withContext noop
                Instant.ofEpochMilli(earliest).atZone(zone).toLocalDate()
            }
            if (fromDate.isAfter(settledDate)) return@withContext noop

            // 3. 生成结算计划（每一天 + 所属账期）
            //    ⚠️ 用 LocalDate 逐日推进（不是 +86400000 毫秒）—— 夏令时那天本地日长 23/25 小时，
            //    固定毫秒数会算错一天，而且会一直错到下一次切换。
            val plans = buildList {
                var d = fromDate
                while (!d.isAfter(settledDate)) {
                    add(
                        CoinPoolSettlementPlan(
                            date = d.atStartOfDay(zone).toInstant().toEpochMilli(),
                            ym = BillingCycle.yearMonthOf(d, policy, zone),
                        ),
                    )
                    d = d.plusDays(1)
                }
            }

            // 4. 事务内结算（落结算流水 + 累加余额 + 推进水位线）
            val outcome = financeDao.settleCoinPool(accountId, plans, now)
            CoinPoolSettlement(
                settledDate = settledDate.atStartOfDay(zone).toInstant().toEpochMilli(),
                settledDays = outcome.settledDays,
                settledAmount = outcome.settledAmount,
                balance = outcome.balance,
            )
        }

    // ===================== Phase 30 记账改造：固定支出 =====================

    override fun observeRecurringExpenses(): Flow<List<RecurringExpense>> =
        observeForCurrentAccount { accountId ->
            financeDao.observeRecurringExpenses(accountId)
        }.map { list -> list.map { it.toDomain() } }

    /**
     * 新增 / 更新固定支出
     *
     * ## 为什么更新时**要**把水位线从库里捞回来
     *
     * UI 手里那份对象通常没有水位线（它是从列表里挑出来改的，改完再交回来）。
     * 整行覆盖的话水位线会被写成 null → 「已经生成到哪个账期」的信息丢了
     * → 下一次运行会把已经生成过的账期**再生成一遍**。
     * 所以这里以库里的那份为准（水位线 + createdAt 都不许被调用方覆盖）。
     */
    override suspend fun upsertRecurringExpense(expense: RecurringExpense): Long =
        withContext(dispatcher) {
            val accountId = awaitAccountId()
            val now = System.currentTimeMillis()
            val existing = if (expense.id > 0L) {
                financeDao.getRecurringExpenseByIdAndAccount(accountId, expense.id)
            } else {
                null
            }
            val entity = expense.copy(
                id = existing?.id ?: 0L,
                accountId = accountId,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                lastGeneratedYearMonth = existing?.lastGeneratedYearMonth
                    ?: expense.lastGeneratedYearMonth,
            ).toEntity()
            if (existing == null) {
                financeDao.insertRecurringExpense(entity)
            } else {
                financeDao.updateRecurringExpense(entity)
                entity.id
            }
        }

    override suspend fun deleteRecurringExpense(id: Long) = withContext(dispatcher) {
        val accountId = awaitAccountId()
        financeDao.deleteRecurringExpense(accountId, id)
    }

    override suspend fun setRecurringExpenseEnabled(id: Long, enabled: Boolean) =
        withContext(dispatcher) {
            val accountId = awaitAccountId()
            financeDao.setRecurringExpenseEnabled(
                accountId = accountId,
                id = id,
                enabled = enabled,
                updatedAt = System.currentTimeMillis(),
            )
        }

    /**
     * 生成到期的固定支出流水（幂等）
     *
     * ## 幂等怎么做
     *
     * 幂等键 = **账期月**。到期日按账期口径算（[RecurringExpenseSchedule]），
     * 每条固定支出在每个账期月只会有一笔 —— 真正的「只写一次」由
     * [com.example.personalassistant.feature.finance.data.local.FinanceDao.generateRecurringExpenseTransaction]
     * 在**同一个 Room 事务**里保证（读水位线 → 写流水 → 推进水位线）。
     *
     * ## 为什么跨账户
     *
     * 每日任务没有「当前账户」的概念 —— 用户可能好几天没打开 App，
     * 只处理当前账户会让其它账户的固定支出**永远生成不出来**。
     * 每条固定支出自带 accountId，流水写回它自己的账户账本，不会串账。
     *
     * ## ⚠️ 生成的流水**不扣**当日零钱池
     *
     * 零钱池是「今天还能花多少」的日常额度；房租这种固定支出已经被月度预算覆盖，
     * 再扣一次会把「今日剩余」打成负数，还会顺手改写历史那天的池子余额。
     * 月度报表是直接汇总流水的，固定支出照样算进去。
     */
    override suspend fun generateRecurringExpenses(today: Long): Int = withContext(dispatcher) {
        val zone = ZoneId.systemDefault()
        val policy = cutoffPolicyFlow.first()
        val todayDate = Instant.ofEpochMilli(today).atZone(zone).toLocalDate()
        val now = System.currentTimeMillis()

        var generated = 0
        for (entity in financeDao.getAllRecurringExpenses()) {
            if (!entity.enabled) continue
            val plans = RecurringExpenseSchedule.plansFor(
                expense = entity.toDomain(),
                policy = policy,
                today = todayDate,
                zone = zone,
            )
            for (plan in plans) {
                val tx = TransactionEntity(
                    accountId = entity.accountId,
                    amount = entity.amount,
                    type = TransactionType.EXPENSE.storageValue,
                    categoryId = entity.categoryId,
                    // 流水记在**到期日**当天（00:00），流水列表按天分组时才对得上
                    date = plan.dueDate.atStartOfDay(zone).toInstant().toEpochMilli(),
                    note = entity.name,
                    createdAt = now,
                    source = SOURCE_RECURRING,
                )
                if (financeDao.generateRecurringExpenseTransaction(
                        expenseId = entity.id,
                        cycleYearMonth = plan.cycleYearMonth,
                        transaction = tx,
                        now = now,
                    )
                ) {
                    generated++
                }
            }
        }
        generated
    }

    companion object {
        private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L

        /** 转账流水的 source 值（与「手动」「零钱池扣除」同一命名空间） */
        private const val SOURCE_TRANSFER = "转账"

        /** 固定支出自动生成的流水 source 值 */
        private const val SOURCE_RECURRING = "固定支出"
    }
}
