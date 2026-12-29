package com.example.personalassistant.core.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskAttachmentDescriptionTest {
    @Test
    fun normalize_appendsLegacyAttachmentsAndDropsExtraPlaceholders() {
        val token = ATTACHMENT_PLACEHOLDER.toString()
        assertEquals("旧描述$token$token", normalizeDescriptionAttachments("旧描述", 2))
        assertEquals("${token}文字", normalizeDescriptionAttachments("${token}${token}文字", 1))
    }

    @Test
    fun removeAt_removesOnlyTheRequestedNode() {
        val token = ATTACHMENT_PLACEHOLDER.toString()
        assertEquals("A${token}BC", removeDescriptionAttachmentAt("A${token}B${token}C", 1))
        assertEquals("AB${token}C", removeDescriptionAttachmentAt("A${token}B${token}C", 0))
        assertEquals("ABC", stripDescriptionAttachments("A${token}B${token}C"))
    }

    @Test
    fun removedOrdinals_useTheOldSequenceOrder() {
        val token = ATTACHMENT_PLACEHOLDER.toString()
        val old = "A${token}B${token}C${token}"

        assertEquals(listOf(1), removedDescriptionAttachmentOrdinals(old, 3, 2))
        assertEquals(listOf(0, 1), removedDescriptionAttachmentOrdinals(old, 1, 4))
        assertEquals(emptyList<Int>(), removedDescriptionAttachmentOrdinals(old, 2, 1))
    }
}
