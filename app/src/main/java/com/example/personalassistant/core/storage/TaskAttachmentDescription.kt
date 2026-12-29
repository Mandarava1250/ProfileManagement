package com.example.personalassistant.core.storage

/**
 * 描述里的附件节点。
 *
 * 每个节点只占一个 U+FFFC（Object Replacement Character），顺序与
 * `attachmentsJson` 一一对应。这样软键盘删一个字符就删掉一个完整节点，
 * 不需要猜测 token 内部的字符边界。
 */
internal const val ATTACHMENT_PLACEHOLDER: Char = '\uFFFC'

/** 老任务没有节点时，把已有附件作为描述末尾的节点补齐；多余节点会被规范化掉。 */
internal fun normalizeDescriptionAttachments(description: String, attachmentCount: Int): String {
    require(attachmentCount >= 0)
    val builder = StringBuilder(description.length + attachmentCount)
    var kept = 0
    description.forEach { ch ->
        if (ch != ATTACHMENT_PLACEHOLDER) {
            builder.append(ch)
        } else if (kept < attachmentCount) {
            builder.append(ch)
            kept += 1
        }
    }
    repeat(attachmentCount - kept) {
        builder.append(ATTACHMENT_PLACEHOLDER)
    }
    return builder.toString()
}

/** 新附件按选择顺序追加到描述末尾。 */
internal fun appendDescriptionAttachments(description: String, count: Int): String =
    description + ATTACHMENT_PLACEHOLDER.toString().repeat(count.coerceAtLeast(0))

/** 移除描述里的第 [ordinal] 个附件节点；找不到时保持原样。 */
internal fun removeDescriptionAttachmentAt(description: String, ordinal: Int): String {
    if (ordinal < 0) return description
    var seen = 0
    return buildString(description.length) {
        description.forEach { ch ->
            if (ch == ATTACHMENT_PLACEHOLDER && seen == ordinal) {
                seen += 1
            } else {
                if (ch == ATTACHMENT_PLACEHOLDER) seen += 1
                append(ch)
            }
        }
    }
}

/** 模板不带附件字段时，描述里也不应留下看不见的附件节点。 */
internal fun stripDescriptionAttachments(description: String): String =
    description.filterNot { it == ATTACHMENT_PLACEHOLDER }

/** 根据一次文本替换的范围，算出被删掉的附件节点在旧序列里的下标。 */
internal fun removedDescriptionAttachmentOrdinals(
    previousText: String,
    changedStart: Int,
    removedLength: Int,
): List<Int> {
    if (removedLength <= 0) return emptyList()
    val safeStart = changedStart.coerceIn(0, previousText.length)
    val safeEnd = (safeStart + removedLength).coerceAtMost(previousText.length)
    if (safeStart >= safeEnd) return emptyList()
    val firstOrdinal = previousText.substring(0, safeStart).count { it == ATTACHMENT_PLACEHOLDER }
    val removed = previousText.substring(safeStart, safeEnd).count { it == ATTACHMENT_PLACEHOLDER }
    return List(removed) { firstOrdinal + it }
}
