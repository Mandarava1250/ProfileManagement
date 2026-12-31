package com.example.personalassistant.feature.task.presentation

import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.feature.task.presentation.components.formatAttachmentSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 首页描述预览与附件大小文案的纯函数回归。 */
class ChecklistPreviewAndAttachmentFormatTest {

    @Test
    fun previewReturnsNullWhenNoDescriptionAndNoAttachment() {
        assertNull(buildDescriptionPreview(null, emptyList()))
        assertNull(buildDescriptionPreview("   ", emptyList()))
    }

    @Test
    fun previewKeepsPlainDescription() {
        assertEquals("明天记得续租", buildDescriptionPreview("明天记得续租", emptyList()))
    }

    @Test
    fun previewReplacesImageAndFilePlaceholders() {
        val image = StoredAttachment(
            uri = "file:///tmp/a.png",
            displayName = "a.png",
            mimeType = "image/png",
        )
        val file = StoredAttachment(
            uri = "file:///tmp/b.pdf",
            displayName = "b.pdf",
            mimeType = "application/pdf",
        )
        assertEquals(
            "截图 [图片] 资料 [文件]",
            buildDescriptionPreview("截图 \uFFFC 资料 \uFFFC", listOf(image, file)),
        )
        assertEquals("[图片]", buildDescriptionPreview(null, listOf(image)))
    }

    @Test
    fun attachmentSizeUsesReadableUnits() {
        assertEquals("未知大小", formatAttachmentSize(0L))
        assertEquals("1 K", formatAttachmentSize(1024L))
        assertEquals("512 K", formatAttachmentSize(512L * 1024L))
        assertEquals("1.17 M", formatAttachmentSize(1_227_520L))
        assertEquals("100 M", formatAttachmentSize(100L * 1024L * 1024L))
    }
}
