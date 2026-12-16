package com.example.personalassistant.feature.task.domain.model

/**
 * 任务分类。
 *
 * ## Phase 34：分类有了自己的表
 *
 * 之前分类是**自由文本 + 4 个写死预设**（Phase 33）—— 用户能自己起名字，
 * 但自建分类没有颜色、不能改名、不能删除，筛选面板里也选不到。
 *
 * 现在分类落在 `task_categories` 表（见
 * [com.example.personalassistant.feature.task.data.local.TaskCategoryEntity]）：
 * 每个分类有**名字 + 颜色 + 图标 + 排序**，并且可增删改。
 *
 * ⚠️ **`tasks.category` 那一列保留不动**，继续存分类**名字**而不是 id：
 * - 老数据零迁移（老任务的分类按名字兜底进候选列表）
 * - 改名 / 删分类不必级联改 `tasks` 的行
 * - 代价：分类名是软引用 → 改名时同步 UPDATE `tasks.category` 来消除它
 *
 * ## colorHex 的类型变了（Phase 34）
 *
 * 以前是 `"#FFCDD2"` 这样的**文本**，现在改成 **ARGB Long**（如 `0xFFFFCDD2`）——
 * 与 [Tag.colorHex] / [TaskList.colorHex] 统一。Compose 的 `Color` 没有 String 重载，
 * 文本那一版每次都要自己解析，而且这个项目里已经写了两份解析实现。
 */
data class TaskCategory(
    val id: Long,
    /** UI 显示名（保留用户输入的大小写），如 "工作" */
    val name: String,
    /** 小写规范化名（去重键），如 "工作" → "工作" / "work" */
    val nameNormalized: String = name.trim().lowercase(),
    /** ARGB 颜色值（不透明色），如 0xFFFFCDD2 */
    val colorHex: Long,
    /** 图标标识（Material icon key），空串 = 用默认图标 */
    val iconKey: String = "",
    /** 排序权重（升序，值越小越靠前） */
    val sortOrder: Int = 0,
    /** 内置分类不可删除 */
    val isDefault: Boolean = false,
    /** 创建时间（毫秒） */
    val createdAt: Long = 0L,
) {
    companion object {
        /**
         * 内置预设（Phase 34 起是 `task_categories` 表的 seed 数据来源）。
         *
         * 色值沿用 Phase 33 的那一套（`#FFCDD2` / `#C5CAE9` / `#C8E6C9` / `#FFE0B2`），
         * 只是表示形式从文本换成了 ARGB Long —— **视觉不变**。
         */
        val PRESETS: List<TaskCategory> = listOf(
            TaskCategory(
                id = 1L,
                name = "工作",
                colorHex = 0xFFFFCDD2,
                sortOrder = 0,
                isDefault = true,
            ),
            TaskCategory(
                id = 2L,
                name = "学习",
                colorHex = 0xFFC5CAE9,
                sortOrder = 1,
                isDefault = true,
            ),
            TaskCategory(
                id = 3L,
                name = "生活",
                colorHex = 0xFFC8E6C9,
                sortOrder = 2,
                isDefault = true,
            ),
            TaskCategory(
                id = 4L,
                name = "其他",
                colorHex = 0xFFFFE0B2,
                sortOrder = 3,
                isDefault = true,
            ),
        )

        /** 自定义分类的默认色（用户自建时没挑色，用一个中性色） */
        const val CUSTOM_COLOR_HEX: Long = 0xFFE8EAF6

        /** 自定义分类的 id 起点（跟预设的 1..4 隔开，避免撞号） */
        private const val CUSTOM_ID_BASE = 1000L

        /**
         * 候选分类 = 内置预设 + 已经在任务里用过的自定义分类。
         *
         * ## Phase 34：这是**兜底**，不是主路径
         *
         * 主路径是 `task_categories` 表（[com.example.personalassistant.feature.task.domain.usecase.ObserveTaskCategoriesUseCase]）。
         * 这一份保留下来是为了兜住「老任务上的分类名还没进新表」的情况 ——
         * 比如备份恢复的旧数据，或者用户在别的入口手写了分类名。
         *
         * @param usedNames 数据库里已经出现过的分类名（来自 `tasks.category`）
         */
        fun candidates(usedNames: List<String>): List<TaskCategory> {
            val presetNames = PRESETS.map { it.name }.toSet()
            val custom = usedNames
                .map { it.trim() }
                .filter { it.isNotEmpty() && it !in presetNames }
                .distinct()
                .mapIndexed { index, name ->
                    TaskCategory(
                        id = CUSTOM_ID_BASE + index,
                        name = name,
                        colorHex = CUSTOM_COLOR_HEX,
                    )
                }
            return PRESETS + custom
        }
    }
}
