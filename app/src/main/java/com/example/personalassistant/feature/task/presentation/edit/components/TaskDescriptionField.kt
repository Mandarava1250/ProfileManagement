package com.example.personalassistant.feature.task.presentation.edit.components

import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Editable
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ReplacementSpan
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.EditText
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.core.storage.ATTACHMENT_PLACEHOLDER
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.storage.normalizeDescriptionAttachments
import com.example.personalassistant.core.storage.removedDescriptionAttachmentOrdinals
import com.example.personalassistant.feature.task.presentation.components.isImageAttachment
import com.example.personalassistant.feature.task.presentation.components.localFile
import kotlin.math.max
import kotlin.math.roundToInt

/** 描述输入：一个 U+FFFC 是一个原子附件，退格会自然删除一个完整节点。 */
@Composable
internal fun TaskDescriptionField(
    description: String,
    attachments: List<StoredAttachment>,
    onValueChange: (String, List<Int>) -> Unit,
    onAttachmentClick: (StoredAttachment) -> Unit,
    textColor: Color,
    hintColor: Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnAttachmentClick by rememberUpdatedState(onAttachmentClick)
    val normalized = normalizeDescriptionAttachments(description, attachments.size)

    AndroidView(
        factory = { context ->
            AttachmentEditText(context).apply {
                onTextEdited = { text, removedOrdinals ->
                    currentOnValueChange(text, removedOrdinals)
                }
                onAttachmentTapped = { attachment -> currentOnAttachmentClick(attachment) }
            }
        },
        update = { view ->
            view.onTextEdited = { text, removedOrdinals ->
                currentOnValueChange(text, removedOrdinals)
            }
            view.onAttachmentTapped = { attachment -> currentOnAttachmentClick(attachment) }
            view.updateContent(
                description = normalized,
                attachments = attachments,
                textColor = textColor.toArgb(),
                hintColor = hintColor.toArgb(),
                imageWidthPx = with(density) { 68.dp.roundToPx() },
                chipHeightPx = with(density) { 28.dp.roundToPx() },
                labelTextSizePx = with(density) { 13.sp.toPx() },
            )
        },
        modifier = modifier
            .defaultMinSize(minHeight = 76.dp)
            .semantics {
                contentDescription = if (attachments.isEmpty()) {
                    "描述"
                } else {
                    "描述，包含附件：${attachments.joinToString("、") { it.displayName }}"
                }
                if (normalized.isEmpty()) {
                    text = AnnotatedString("描述")
                }
            },
    )
}

private class AttachmentEditText(context: android.content.Context) : EditText(context) {
    private var internalChange = false
    private var previousText = ""
    private var pendingRemovedOrdinals: List<Int> = emptyList()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    var onTextEdited: (String, List<Int>) -> Unit = { _, _ -> }
    var onAttachmentTapped: (StoredAttachment) -> Unit = {}

    init {
        setBackgroundColor(AndroidColor.TRANSPARENT)
        includeFontPadding = false
        gravity = android.view.Gravity.TOP or android.view.Gravity.START
        inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        minLines = 2
        setPadding(0, 0, 0, 0)
        setLineSpacing(6f, 1f)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!internalChange) {
                    pendingRemovedOrdinals = removedDescriptionAttachmentOrdinals(
                        previousText = previousText,
                        changedStart = start,
                        removedLength = before,
                    )
                }
            }

            override fun afterTextChanged(s: Editable?) {
                if (internalChange) return
                val text = s?.toString().orEmpty()
                val removed = pendingRemovedOrdinals
                pendingRemovedOrdinals = emptyList()
                previousText = text
                onTextEdited(text, removed)
            }
        })
    }

    fun updateContent(
        description: String,
        attachments: List<StoredAttachment>,
        textColor: Int,
        hintColor: Int,
        imageWidthPx: Int,
        chipHeightPx: Int,
        labelTextSizePx: Float,
    ) {
        setTextColor(textColor)
        setHintTextColor(hintColor)
        hint = "描述"
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
        if (previousText != description) {
            val oldSelection = selectionStart.coerceAtLeast(0)
            val appendedOnly = description.startsWith(previousText) && description.length >= previousText.length
            internalChange = true
            setText(description)
            val newSelection = if (appendedOnly) oldSelection.coerceAtMost(description.length) else description.length
            setSelection(newSelection)
            previousText = description
            internalChange = false
        }

        val editable = text ?: return
        editable.getSpans(0, editable.length, AttachmentNodeSpan::class.java)
            .forEach { editable.removeSpan(it) }
        var attachmentIndex = 0
        for (index in 0 until editable.length) {
            if (editable[index] != ATTACHMENT_PLACEHOLDER) continue
            val attachment = attachments.getOrNull(attachmentIndex++) ?: continue
            editable.setSpan(
                AttachmentNodeSpan(
                    attachment = attachment,
                    textColor = textColor,
                    imageWidthPx = imageWidthPx,
                    chipHeightPx = chipHeightPx,
                    labelTextSizePx = labelTextSizePx,
                ),
                index,
                index + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = event.x
            downY = event.y
        }
        if (event.actionMasked == MotionEvent.ACTION_UP &&
            kotlin.math.abs(event.x - downX) <= touchSlop &&
            kotlin.math.abs(event.y - downY) <= touchSlop
        ) {
            attachmentAt(event.x, event.y)?.let {
                onAttachmentTapped(it)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun attachmentAt(x: Float, y: Float): StoredAttachment? {
        val editable = text ?: return null
        val layout = layout ?: return null
        if (editable.isEmpty()) return null
        val localY = y - totalPaddingTop
        return editable.getSpans(0, editable.length, AttachmentNodeSpan::class.java)
            .firstOrNull { span ->
                val start = editable.getSpanStart(span)
                val end = editable.getSpanEnd(span)
                if (start < 0 || end <= start) return@firstOrNull false
                val line = layout.getLineForOffset(start)
                val top = layout.getLineTop(line).toFloat()
                val bottom = layout.getLineBottom(line).toFloat()
                val left = layout.getPrimaryHorizontal(start) + totalPaddingLeft
                val right = layout.getPrimaryHorizontal(end) + totalPaddingLeft
                localY in top..bottom && x in minOf(left, right)..maxOf(left, right)
            }
            ?.attachment
    }
}

private class AttachmentNodeSpan(
    val attachment: StoredAttachment,
    textColor: Int,
    private val imageWidthPx: Int,
    private val chipHeightPx: Int,
    labelTextSizePx: Float,
) : ReplacementSpan() {
    private val fileLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textSize = labelTextSizePx
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // 15% 不透明前景色：在浅色/深色主题下都能看清附件节点。
        color = (textColor and 0x00FFFFFF) or 0x28000000.toInt()
    }

    private fun label(): String = if (attachment.isImageAttachment) "图片" else attachment.displayName

    override fun getSize(
        paint: Paint,
        text: CharSequence?,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?,
    ): Int = if (attachment.isImageAttachment) {
        imageWidthPx
    } else {
        (fileLabelPaint.measureText(label()) + 28f)
            .roundToInt()
            .coerceIn(imageWidthPx, 560)
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        val right = x + getSize(paint, text, start, end, null)
        val chipTop = top.toFloat() + 1f
        val chipBottom = minOf(bottom.toFloat() - 1f, chipTop + chipHeightPx)
        val rect = RectF(x, chipTop, right, max(chipTop + 1f, chipBottom))
        canvas.drawRoundRect(rect, 12f, 12f, backgroundPaint)
        val baseline = rect.centerY() - (fileLabelPaint.ascent() + fileLabelPaint.descent()) / 2f
        val name = label()
        val available = (rect.width() - 24f).coerceAtLeast(0f)
        val count = fileLabelPaint.breakText(name, true, available, null)
        val shown = if (count >= name.length) name else name.take(count.coerceAtLeast(1)).dropLast(1) + "…"
        canvas.drawText(shown, x + 12f, baseline, fileLabelPaint)
    }
}
