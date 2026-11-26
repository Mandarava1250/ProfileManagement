package com.example.personalassistant.feature.finance.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.personalassistant.feature.profile.data.local.AccountIds
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 每日零钱池实体（核心特色功能）
 *
 * - accountId: 所属账户（Phase 3）
 * - date: 当天 00:00 时间戳（按账户唯一，每条记录代表「该账户的那一天」）
 * - dailyBudget: 当日预算
 * - remainingAmount: 当前剩余（可为负数）
 * - totalSpentToday: 今日累计支出
 * - totalIncomeToday: 今日累计收入
 * - carryOver: 从昨日结转过来的金额
 *
 * 写入策略：消费 transaction 与 daily_pools 必须在同一 Room 事务中更新
 * （参考说明书 6.7 零钱池专项注意点）
 */
@Entity(
    tableName = "daily_pools",
    indices = [
        // Phase 3：唯一约束从 date 升级为 (accountId, date) ——
        // 否则 A/B 两账户的同一天撞 UNIQUE，零钱池直接写不进去
        Index(value = ["accountId", "date"], unique = true)
    ]
)
@Serializable
data class DailyPoolEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    /** 所属账户 id（Phase 3） */
    @ColumnInfo(name = "accountId", defaultValue = "1")
    val accountId: Long = AccountIds.DEFAULT_ACCOUNT_ID,

    /** 当天 00:00 时间戳 */
    @ColumnInfo(name = "date")
    val date: Long,

    /**
     * 当日预算（**单位：分**）—— Phase 31 3.3。
     *
     * Room 列名保持 `dailyBudget`，备份 JSON 键改成 `dailyBudgetCents`，
     * 理由见 [TransactionEntity.amount]。
     */
    @ColumnInfo(name = "dailyBudget")
    @SerialName("dailyBudgetCents")
    val dailyBudget: Long = 0L,

    /**
     * 当前剩余金额（**单位：分**，可为负数 = 超支）—— Phase 31 3.3。
     */
    @ColumnInfo(name = "remainingAmount")
    @SerialName("remainingAmountCents")
    val remainingAmount: Long = 0L,

    /** 今日累计支出（**单位：分**）—— Phase 31 3.3 */
    @ColumnInfo(name = "totalSpentToday")
    @SerialName("totalSpentTodayCents")
    val totalSpentToday: Long = 0L,

    /** 今日累计收入（**单位：分**）—— Phase 31 3.3 */
    @ColumnInfo(name = "totalIncomeToday")
    @SerialName("totalIncomeTodayCents")
    val totalIncomeToday: Long = 0L,

    /** 昨日结转金额（**单位：分**）—— Phase 31 3.3 */
    @ColumnInfo(name = "carryOver")
    @SerialName("carryOverCents")
    val carryOver: Long = 0L,

    /** 最后更新时间 */
    @ColumnInfo(name = "lastUpdated")
    val lastUpdated: Long = System.currentTimeMillis()
)
