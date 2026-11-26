package com.example.personalassistant.feature.finance.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.personalassistant.feature.profile.data.local.AccountIds
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 月度预算实体
 *
 * - accountId: 所属账户（Phase 3）
 * - yearMonth 格式 "yyyy-MM"，每账户每月一条记录
 * - isAutoRefresh: 是否每天自动刷新零钱池
 * - carryOverEnabled: 昨日剩余是否结转
 */
@Entity(
    tableName = "monthly_budgets",
    indices = [
        // Phase 3：唯一约束从 yearMonth 升级为 (accountId, yearMonth) ——
        // 只加列不改索引的话，第二个账户写同一个月会撞 UNIQUE 失败
        Index(value = ["accountId", "yearMonth"], unique = true)
    ]
)
@Serializable
data class MonthlyBudgetEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    /** 所属账户 id（Phase 3） */
    @ColumnInfo(name = "accountId", defaultValue = "1")
    val accountId: Long = AccountIds.DEFAULT_ACCOUNT_ID,

    /** 格式 "yyyy-MM" */
    @ColumnInfo(name = "yearMonth")
    val yearMonth: String,

    /**
     * 月可支配总金额（**单位：分**）—— Phase 31 3.3。
     *
     * Room 列名保持 `totalAmount`，备份 JSON 键改成 `totalAmountCents`，
     * 理由见 [TransactionEntity.amount]。
     */
    @ColumnInfo(name = "totalAmount")
    @SerialName("totalAmountCents")
    val totalAmount: Long = 0L,

    /** 是否启用动态日预算刷新 */
    @ColumnInfo(name = "isAutoRefresh")
    val isAutoRefresh: Boolean = true,

    /** 是否启用昨日结转 */
    @ColumnInfo(name = "carryOverEnabled")
    val carryOverEnabled: Boolean = true,

    /**
     * 超支警告阈值，剩余金额低于此值时提示（**单位：分**）—— Phase 31 3.3。
     *
     * ⚠️ 这一列**计划清单里没列**，但它同样是「金额」（与剩余金额同量纲），
     * 必须跟着一起转 —— 否则它还是 `REAL`，而「剩余金额」已经是 `INTEGER`，
     * 两边比较时 SQLite 会做隐式类型转换，浮点那侧的精度误差又漏了回来。
     */
    @ColumnInfo(name = "warningThreshold")
    @SerialName("warningThresholdCents")
    val warningThreshold: Long = 0L,

    @ColumnInfo(name = "createdAt")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "updatedAt")
    val updatedAt: Long = System.currentTimeMillis()
)
