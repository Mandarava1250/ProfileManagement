package com.example.personalassistant.feature.task.domain.model

/**
 * 任务分类。
 *
 * colorHex 例如 "#FFCDD2"（粉红）。Phase 4a 由代码内置几组预设分类。
 *
 * ## ⚠️ 当前的限制（Phase 32 C6 记录在案）
 *
 * **任务分类只有这 4 个写死的预设，用户还不能自建分类。**
 *
 * KDoc 里原来写的是「Phase 5 接入用户自定义」，但那件事并没有做完 ——
 * [PRESETS] 到今天仍是这份写死的列表，没有对应的数据库表、没有增删改入口。
 * 写「Phase 5 接入」会让人以为已经能用，其实是句空话，所以改成把现状说清楚。
 *
 * 这次 Phase 32 把记账、日历、任务的分类公共部分收进了 `core/category/`
 * （色板、图标注册表、内置分类保护、排序算法），但**任务侧仍然保持 UI 预设**：
 * - 任务分类是**跟任务绑死**的（一个任务一个分类 id），没有独立的分类表
 * - 记账和日历的分类都存在自己的表里，改成可自建要动 schema；任务这边动不了同样的成本
 * - 现在把任务分类改成数据库表，收益（用户多几个自定义分类）远小于代价（迁移 + 改任务读写路径）
 *
 * 什么时候该做：用户开始频繁抱怨「任务分类不够用」，或者「任务分类」要跟
 * 记账/日历的分类打通（那才是真正的统一分类管理，属于 C3/C4 那一层的更大重构）。
 */
data class TaskCategory(
    val id: Long,
    val name: String,
    val colorHex: String
) {
    companion object {
        /** 内置预设（Phase 4a 写死） */
        val PRESETS: List<TaskCategory> = listOf(
            TaskCategory(1L, "工作", "#FFCDD2"),
            TaskCategory(2L, "学习", "#C5CAE9"),
            TaskCategory(3L, "生活", "#C8E6C9"),
            TaskCategory(4L, "其他", "#FFE0B2")
        )
    }
}
