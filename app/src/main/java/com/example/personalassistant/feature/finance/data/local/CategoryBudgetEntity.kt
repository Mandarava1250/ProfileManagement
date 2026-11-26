package com.example.personalassistant.feature.finance.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.personalassistant.feature.profile.data.local.AccountIds
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 分类预算实体（某账户某月给某个分类设的额度）
 *
 * ## 它补的是总预算的哪一块
 *
 * 改造前的预算只有**总额度**：`monthly_budgets` 表按 `(accountId, yearMonth)` 一条，
 * 记录「这个月可支配多少钱」。它答不了「餐饮花了多少、餐饮超了没」。
 *
 * 这张表补的就是「**按分类**的额度」：餐饮 500 / 交通 200 / …，
 * 于是「餐饮超支 80」才有话说。
 *
 * ## ⚠️ 为什么外键是**复合**的
 *
 * `categories` 的唯一索引是 `(accountId, id)`（见 [CategoryEntity]）——
 * 一个分类要靠「账户 + id」才能唯一定位。
 *
 * 单列外键 `categoryId → categories.id` 技术上可行（id 是自增主键），
 * 但它允许写出「accountId=2 / categoryId=账户 1 的分类」这种**跨账户脏数据** ——
 * 那正是本仓库反复强调的「静默串账」，比崩溃更难发现。
 *
 * 复合外键额外挡住这种脏数据，与 `transactions.categoryId` 同款写法。
 * 父侧前提已具备：`categories` 有 `Index(value = ["accountId", "id"], unique = true)`
 * —— 这条索引当初就是为 `transactions` 的复合外键建的（SQLite 硬性要求）。
 *
 * `ON DELETE CASCADE`：分类被删 → 它的分类预算一起没（预算额度依附于分类存在）。
 */
@Entity(
    tableName = "category_budgets",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            // 复合外键：父侧 (accountId, id) —— 单列 id 跨账户重复，不能只用 id
            parentColumns = ["accountId", "id"],
            childColumns = ["accountId", "categoryId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [
        // 同一分类同一月只能一条预算
        Index(value = ["accountId", "categoryId", "yearMonth"], unique = true),
        // 取「某账户某月的全部分类预算」—— 预算页渲染走它
        Index(value = ["accountId", "yearMonth"]),
        // 删分类时连带找它的预算
        Index(value = ["categoryId"]),
    ]
)
@Serializable
data class CategoryBudgetEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    /** 所属账户 id（与分类同账户 —— 复合外键的一部分） */
    @ColumnInfo(name = "accountId", defaultValue = "1")
    val accountId: Long = AccountIds.DEFAULT_ACCOUNT_ID,

    /** 分类 id（与 accountId 一起构成复合外键） */
    @ColumnInfo(name = "categoryId")
    val categoryId: Long,

    /** 格式 "yyyy-MM" */
    @ColumnInfo(name = "yearMonth")
    val yearMonth: String,

    /**
     * 该分类该月的预算额度（**单位：分**）—— Phase 31 3.3。
     *
     * Room 列名保持 `amount`（只改类型），备份 JSON 键改成 `amountCents`，
     * 理由见 [TransactionEntity.amount]。
     */
    @ColumnInfo(name = "amount")
    @SerialName("amountCents")
    val amount: Long = 0L,
)
