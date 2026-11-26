package com.example.personalassistant.feature.finance.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.personalassistant.feature.profile.data.local.AccountIds
import com.example.personalassistant.feature.profile.data.local.UserProfileEntity
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 固定支出实体（房租 / 会员费 / 话费这类**每月自动发生**的支出）
 *
 * ## 它解决什么
 *
 * 改造前，用户每月都要手动把房租再记一遍 —— 金额一样、日期一样、分类一样，
 * 纯粹是重复劳动。这张表把「每月固定要花的那笔钱」登记一次，
 * 之后每个账期到日子自动生成一笔流水。
 *
 * ## 列的语义
 *
 * - [accountId]：所属账户（→ `user_profiles.id`，删账户连带删）
 * - [categoryId]：生成流水时使用的分类（复合外键 → `categories(accountId, id)`）
 * - [dayOfMonth]：每月几号到期（1-31；**超出当月天数时取当月最后一天**）
 * - [enabled]：停用后不再生成（已生成的流水不动）
 * - [lastGeneratedYearMonth]：幂等水位线（见下）
 *
 * ## ⚠️ 幂等为什么靠 [lastGeneratedYearMonth] 这一列
 *
 * 硬要求是「同一条固定支出在**同一账期月**只能生成一笔」。
 * 本仓库的候选方案与取舍：
 *
 * - (a) `transactions` 加一列标记来源 → 要**连升两级**（v25 建表 + v26 加列），
 *   与「本次只升到 v25」冲突；而且标记挂在流水上，
 *   用户把那笔自动流水删掉之后标记一起没了 → 下次运行又生成一笔 → **删了会复活**。
 * - (b) 靠 `note` 之类的文本标记 → 脆弱（用户改备注就失效），本仓库明令不用。
 * - (c) 另建一张「生成记录表」 → 多一张表、多一轮备份接入（漏一处 = 静默丢数据），
 *   而这张表唯一的作用就是记「哪个账期生成过」，放在**自己身上**就够了。
 *
 * 所以选**把水位线记在自己身上**：[lastGeneratedYearMonth] 存「已经生成到哪个账期月」。
 * 生成时在**同一个 Room 事务**里做「读水位线 → 写流水 → 推进水位线」，
 * Room 的 `@Transaction` 是排他事务，两个并发运行不可能都通过检查 → 幂等成立。
 *
 * 附带好处：用户手动删掉那笔自动生成的流水后，水位线仍在 → 不会复活。
 *
 * ## ⚠️ 为什么外键是**复合**的
 *
 * `categories.id` 跨账户重复（每个账户各有一套内置分类），
 * 单列外键 `categoryId → categories.id` 允许写出「A 账户的固定支出挂在 B 账户的分类上」
 * 这种**跨账户脏数据** —— 那正是本仓库反复强调的「静默串账」。
 * 复合外键 `(accountId, categoryId) → categories(accountId, id)` 与 `transactions` 同款，
 * 把账户隔离交给数据库兜底。
 *
 * `ON DELETE RESTRICT`：分类下面还挂着固定支出时不允许删分类
 * （与 `transactions` 一致；应用层另有引用计数检查，会先给出友好提示）。
 */
@Entity(
    tableName = "recurring_expenses",
    foreignKeys = [
        ForeignKey(
            entity = UserProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.NO_ACTION,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            // 复合外键：父侧 (accountId, id) —— 单列 id 跨账户重复，不能只用 id
            parentColumns = ["accountId", "id"],
            childColumns = ["accountId", "categoryId"],
            onDelete = ForeignKey.RESTRICT,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        // 取「某账户的固定支出」—— 管理页与生成任务都走它
        Index(value = ["accountId"]),
        // 删分类前的引用计数（分类被固定支出引用时不允许删）
        Index(value = ["categoryId"]),
    ],
)
@Serializable
data class RecurringExpenseEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    /** 所属账户 id（→ user_profiles.id，删账户连带删本行） */
    @ColumnInfo(name = "accountId", defaultValue = "1")
    val accountId: Long = AccountIds.DEFAULT_ACCOUNT_ID,

    /** 生成流水时使用的分类 id（与 accountId 一起构成复合外键） */
    @ColumnInfo(name = "categoryId")
    val categoryId: Long,

    /** 名称（如「房租」），生成流水时写进备注 */
    @ColumnInfo(name = "name")
    val name: String,

    /**
     * 每月金额（**单位：分**）—— Phase 31 3.3。
     *
     * Room 列名保持 `amount`，备份 JSON 键改成 `amountCents`，
     * 理由见 [TransactionEntity.amount]。
     */
    @ColumnInfo(name = "amount")
    @SerialName("amountCents")
    val amount: Long = 0L,

    /** 每月几号到期（1-31；超出当月天数取当月最后一天） */
    @ColumnInfo(name = "dayOfMonth")
    val dayOfMonth: Int,

    /** 是否启用（停用后不再生成新的流水） */
    @ColumnInfo(name = "enabled")
    val enabled: Boolean = true,

    /**
     * 幂等水位线：已经生成到哪个账期月（"yyyy-MM"）。
     *
     * - `null` = 一次都还没生成过
     * - 生成成功后写成该笔流水所属的**账期月**
     *
     * ⚠️ 可空且**不声明 defaultValue** —— SQLite 的 `dflt_value` 必须是 NULL，
     * 声明 `defaultValue = "NULL"` 会让 Room 的 schema 双向比对直接判不匹配。
     */
    @ColumnInfo(name = "lastGeneratedYearMonth")
    val lastGeneratedYearMonth: String? = null,

    /** 登记时间（毫秒时间戳） */
    @ColumnInfo(name = "createdAt")
    val createdAt: Long = System.currentTimeMillis(),

    /** 最后修改时间（毫秒时间戳） */
    @ColumnInfo(name = "updatedAt")
    val updatedAt: Long = System.currentTimeMillis(),
)
