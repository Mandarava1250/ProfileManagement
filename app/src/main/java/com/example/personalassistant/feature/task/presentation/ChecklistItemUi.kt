package com.example.personalassistant.feature.task.presentation

import com.example.personalassistant.core.storage.ATTACHMENT_PLACEHOLDER
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.storage.normalizeDescriptionAttachments
import com.example.personalassistant.feature.task.domain.model.ChecklistItem
import com.example.personalassistant.feature.task.domain.model.ChecklistSection
import com.example.personalassistant.feature.task.domain.model.Tag
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.presentation.components.isImageAttachment

/**
 * Phase 15：清单项的 UI 模型（把 Domain 的组合模型摊平，方便直接渲染）
 *
 * 与 [ChecklistItem] 的区别：这里没有 `subTask` 这一层嵌套，
 * 直接就是 UI 要用的字段（标题 / 完成态 / 分类 / 截止 / 优先级 / 金额 / 标签 / 子项）。
 */
data class ChecklistItemUi(
    val id: Long,
    val title: String,
    val isCompleted: Boolean,
    val order: Int,
    /** 首页预览：描述正文与附件占位摘要（如「[图片]」），null = 没有可预览内容。 */
    val descriptionPreview: String? = null,
    /** 附件数量；首页用回形针图标提示，不必点进详情才能发现。 */
    val attachmentCount: Int = 0,
    /** Phase 24：置顶（恒在列表最前）。 */
    val isPinned: Boolean = false,
    /** 分类名。null = 未分类 */
    val category: String? = null,
    /** 截止时间（毫秒时间戳）。null = 无截止 */
    val dueDate: Long? = null,
    val priority: TaskPriority = TaskPriority.NONE,
    /** 金额。null = 无金额 */
    val amount: Double? = null,
    /** 父清单项 id。null = 顶层项 */
    val parentSubTaskId: Long? = null,
    /** 当前所属清单；移动面板据此标记已经所在的清单。 */
    val listId: Long = com.example.personalassistant.feature.task.domain.model.TaskList.INBOX_ID,
    /** 关联标签 */
    val tags: List<Tag> = emptyList(),
    /** 嵌套子清单项 */
    val children: List<ChecklistItemUi> = emptyList(),
)

/**
 * Phase 15：清单分组的一节（UI 模型）
 *
 * @param key 分组标识（稳定值，可用作 lazy key / 折叠状态 key）
 * @param title 分组展示标题
 * @param items 该组内的清单项
 */
data class ChecklistSectionUi(
    val key: String,
    val title: String,
    val items: List<ChecklistItemUi>,
)

/** Domain 清单项 → UI 模型 */
internal fun ChecklistItem.toUi(): ChecklistItemUi = ChecklistItemUi(
    id = task.id,
    title = task.title,
    isCompleted = task.isCompleted,
    descriptionPreview = buildDescriptionPreview(task.description, task.attachments),
    attachmentCount = task.attachments.size,
    // Phase 16：排序权重从 `sub_tasks.order`（Int）迁到 `tasks.manualOrder`（Long?）
    order = task.manualOrder?.toInt() ?: 0,
    // Phase 24：置顶状态（右滑「置顶 / 取消置顶」要用）
    isPinned = task.isPinned,
    category = task.category,
    dueDate = task.dueDate,
    priority = task.priority,
    amount = task.amount,
    parentSubTaskId = task.parentTaskId,
    listId = task.listId,
    tags = tags,
    children = children.map { it.toUi() },
)

/** Domain 分组 → UI 模型 */
internal fun ChecklistSection.toUi(): ChecklistSectionUi = ChecklistSectionUi(
    key = key,
    title = title,
    items = items.map { it.toUi() },
)

/** 把描述里的附件占位符换成可读的「[图片] / [文件]」，供首页列表直接展示。 */
internal fun buildDescriptionPreview(
    description: String?,
    attachments: List<StoredAttachment>,
): String? {
    val raw = description.orEmpty()
    if (raw.isBlank() && attachments.isEmpty()) return null
    val normalized = normalizeDescriptionAttachments(raw, attachments.size)
    val parts = normalized.split(ATTACHMENT_PLACEHOLDER)
    val builder = StringBuilder()
    parts.forEachIndexed { index, part ->
        val text = part.trim()
        if (text.isNotEmpty()) {
            if (builder.isNotEmpty()) builder.append(' ')
            builder.append(text)
        }
        if (index < parts.lastIndex) {
            if (builder.isNotEmpty()) builder.append(' ')
            builder.append(
                if (attachments.getOrNull(index)?.isImageAttachment == true) "[图片]" else "[文件]"
            )
        }
    }
    val text = builder.toString().trim()
    if (text.isEmpty()) return null
    return if (text.length > 160) text.take(159) + "…" else text
}
