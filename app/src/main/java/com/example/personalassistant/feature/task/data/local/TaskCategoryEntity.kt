package com.example.personalassistant.feature.task.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * Phase 34：任务分类实体（分类的「注册表」）
 *
 * ## 为什么要有这张表
 *
 * Phase 33 之前，任务分类是**自由文本**（`tasks.category` 一列）+ 4 个写死的预设
 * （工作 / 学习 / 生活 / 其他）。用户能自己起分类名，但：
 * - 自建分类**没有颜色**（一律 `#E8EAF6`），跟预设长得一样 → 分类等于白分
 * - 分类**不能改名、不能删除**（用不上了也只能留着）
 * - 筛选面板 / 清单项编辑弹窗 / 分类色条 三处都只读 `TaskCategory.PRESETS`
 *   → 自建分类在那些地方**根本选不到、也筛不出来**
 *
 * 这张表补的就是「分类有名字 + 有颜色 + 可管理」这三件事。
 *
 * ## 与 `tasks.category` 列的关系（重要）
 *
 * **`tasks.category` 这一列保留不动，继续存分类「名字」而不是 id。**
 *
 * - 这样老数据**零迁移**：老任务的「学习」分类按名字兜底进候选列表
 * - 改名 / 删分类时不必级联改 `tasks` 的行
 * - 代价：分类名是「软引用」—— 改名后老任务上挂的是旧名
 *   → **缓解**：[RenameTaskCategoryUseCase] 改名时**同步 UPDATE** `tasks.category`，不留软引用
 *
 * ## 字段（照 [TagEntity] 的样子）
 *
 * - nameNormalized：小写规范化名 + UNIQUE 索引，保证大小写不敏感去重
 * - displayName：原始大小写名（UI 显示用）
 * - colorHex：ARGB 颜色值（不透明色），与 [TagEntity.colorHex] / [TaskListEntity.colorHex] 同款约定
 * - iconKey：图标标识（Material icon 的 key，缺省用默认图标）
 * - sortOrder：排序权重（升序；值越小越靠前）
 * - isDefault：内置分类标记。内置分类**不可删除**（与记账 / 日历侧同一口径）
 */
@Entity(
    tableName = "task_categories",
    indices = [
        Index(value = ["nameNormalized"], unique = true),
        Index("sortOrder"),
    ]
)
@Serializable
data class TaskCategoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    /** 小写规范化名（DB UNIQUE 去重键），如 "work" */
    @ColumnInfo(name = "nameNormalized")
    val nameNormalized: String,

    /** UI 显示用的原始名（保留用户输入的大小写），如 "工作" */
    @ColumnInfo(name = "displayName")
    val displayName: String,

    /** ARGB 颜色值（不透明色），如 0xFFFFCDD2 */
    @ColumnInfo(name = "colorHex")
    val colorHex: Long,

    /** 图标标识（Material icon key），空串 = 用默认图标 */
    @ColumnInfo(name = "iconKey", defaultValue = "''")
    val iconKey: String = "",

    /** 排序权重（升序，值越小越靠前） */
    @ColumnInfo(name = "sortOrder", defaultValue = "0")
    val sortOrder: Int = 0,

    /** 内置分类标记。内置分类不可删除 —— 与记账 / 日历侧同一口径。 */
    @ColumnInfo(name = "isDefault", defaultValue = "0")
    val isDefault: Boolean = false,

    /** 创建时间（毫秒） */
    @ColumnInfo(name = "createdAt", defaultValue = "0")
    val createdAt: Long = 0L,
)
