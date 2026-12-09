package com.example.personalassistant.feature.task.domain.model

/**
 * 任务分类。
 *
 * colorHex 例如 "#FFCDD2"（粉红）。
 *
 * ## 分类可以自建（Phase 33）
 *
 * 分类是**自由文本** —— 落在 `tasks.category` 这一列上，没有独立的分类表。
 * 用户在新建任务页可以直接输入一个新分类名；[candidates] 会把「已经在任务里
 * 用过的分类」并进候选列表，下次就不用重新手打一遍。
 *
 * ## 为什么不建 `task_categories` 表
 *
 * `tasks.category` 已经被筛选、色块、备份这几条链路用成了自由文本列。
 * 改成 id 引用要动整条读写路径，收益（几个自定义分类）远小于代价
 * （迁移 + 全链路改造）。等任务分类真要跟记账/日历的分类打通时再统一处理。
 */
data class TaskCategory(
    val id: Long,
    val name: String,
    val colorHex: String
) {
    companion object {
        /** 内置预设 */
        val PRESETS: List<TaskCategory> = listOf(
            TaskCategory(1L, "工作", "#FFCDD2"),
            TaskCategory(2L, "学习", "#C5CAE9"),
            TaskCategory(3L, "生活", "#C8E6C9"),
            TaskCategory(4L, "其他", "#FFE0B2")
        )

        /** 自定义分类的默认色（用户自建的分类没有专属色，用一个中性色） */
        const val CUSTOM_COLOR_HEX = "#E8EAF6"

        /** 自定义分类的 id 起点（跟预设的 1..4 隔开，避免撞号） */
        private const val CUSTOM_ID_BASE = 1000L

        /**
         * 候选分类 = 内置预设 + 已经在任务里用过的自定义分类。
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
