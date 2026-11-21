package com.example.personalassistant.feature.finance.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Phase 30 P5：分类预算（`category_budgets`）的独立 DAO
 *
 * ## 为什么要从 `FinanceDao` 里拆出来
 *
 * `FinanceDao` 一度长到 1389 行，而它服务的其实是**五张**互不相干的表
 * （transactions / categories / monthly_budgets / daily_pools / coin_pools…）。
 * 分类预算是 Phase 30 新加的表，如果继续往里塞，它就成了唯一一张
 * 「既有独立业务语义、又有独立生命周期」却寄生在别人 DAO 里的表。
 *
 * 拆出来之后：
 * - 这张表的读写只有一个入口（这里），**查分类预算不用再翻 1300 行的 FinanceDao**
 * - 备份链路要拿全量快照时，知道该找哪个 DAO，而不是在 FinanceDao 里猜
 * - `FinanceDao` 瘦回「记账主干」的样子
 *
 * ## ⚠️ 与合并分类事务的关系
 *
 * 合并分类要同时动三张表：`transactions`（改指向）、`categories`（删源）、
 * `category_budgets`（额度转移/累加）。
 *
 * Room 的 `@Transaction` 标注在 DAO 接口的默认方法上，**只能覆盖同一个 DAO 内部的调用**——
 * 跨 DAO 要用 `database.withTransaction { }`（room-ktx）。
 * 所以合并逻辑现在由 `FinanceRepositoryImpl` 在 `withTransaction` 里编排，
 * 本 DAO 只提供单表原语，不自己开事务。
 *
 * 顺序不变：先处理「目标已有预算」的月份（累加 + 删源行），
 * 再处理「目标没有预算」的月份（转移）。反过来做会在
 * `UNIQUE(accountId, categoryId, yearMonth)` 上撞车。
 */
@Dao
interface CategoryBudgetDao {

    /**
     * 写入分类预算（**覆盖**语义）
     *
     * `category_budgets` 上有 `UNIQUE(accountId, categoryId, yearMonth)`，
     * 所以调用方必须把已有行的 id 带过来（见 `FinanceRepositoryImpl.setCategoryBudget`）——
     * 否则 REPLACE 会「删旧行 + 插新行」，id 变了、行数还是 1，看起来能跑，
     * 但依赖 id 的东西（比如备份 diff）会把它当成「删了一行 + 加了一行」。
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setCategoryBudget(budget: CategoryBudgetEntity)

    /** 批量写入（备份导入用） */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategoryBudgets(budgets: List<CategoryBudgetEntity>)

    /** 批量更新（备份导入的 OVERWRITE 策略用） */
    @Update
    suspend fun updateCategoryBudget(budget: CategoryBudgetEntity)

    /** 本账户本月的全部分类预算 */
    @Query(
        """
        SELECT * FROM category_budgets
        WHERE accountId = :accountId AND yearMonth = :yearMonth
        ORDER BY categoryId
        """
    )
    fun observeCategoryBudgets(accountId: Long, yearMonth: String): Flow<List<CategoryBudgetEntity>>

    /** 单个分类的分类预算（写入前查已有行用） */
    @Query(
        """
        SELECT * FROM category_budgets
        WHERE accountId = :accountId AND yearMonth = :yearMonth AND categoryId = :categoryId
        """
    )
    suspend fun getCategoryBudget(
        accountId: Long,
        yearMonth: String,
        categoryId: Long,
    ): CategoryBudgetEntity?

    /** 清除某个分类的分类预算（用户把输入框清空 = 不设这个分类的预算） */
    @Query(
        """
        DELETE FROM category_budgets
        WHERE accountId = :accountId AND yearMonth = :yearMonth AND categoryId = :categoryId
        """
    )
    suspend fun deleteCategoryBudget(accountId: Long, yearMonth: String, categoryId: Long)

    /** 合并用：取源与目标两个分类在该账户下的全部分类预算行 */
    @Query(
        """
        SELECT * FROM category_budgets
        WHERE accountId = :accountId AND categoryId IN (:sourceId, :targetId)
        ORDER BY yearMonth
        """
    )
    suspend fun getCategoryBudgetsForMerge(
        accountId: Long,
        sourceId: Long,
        targetId: Long,
    ): List<CategoryBudgetEntity>

    /** 按主键删一行分类预算（合并时删掉被吸收的源行） */
    @Query("DELETE FROM category_budgets WHERE id = :id")
    suspend fun deleteCategoryBudgetById(id: Long)

    /** 备份快照专用：跨账户全量 */
    @Query("SELECT * FROM category_budgets")
    suspend fun getAllCategoryBudgets(): List<CategoryBudgetEntity>

    /** 备份导入专用：清空全表 */
    @Query("DELETE FROM category_budgets")
    suspend fun clearCategoryBudgets()
}
