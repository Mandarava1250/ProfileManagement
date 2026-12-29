package com.example.personalassistant.feature.task.presentation.edit.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.runtime.produceState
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
import com.example.personalassistant.core.storage.ATTACHMENT_PLACEHOLDER
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.storage.normalizeDescriptionAttachments
import com.example.personalassistant.core.storage.removedDescriptionAttachmentOrdinals
import com.example.personalassistant.feature.task.presentation.components.isImageAttachment
import com.example.personalassistant.feature.task.presentation.components.localFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val bitmaps by produceState<Map<String, Bitmap>>(
        initialValue = emptyMap(),
        key1 = attachments,
    ) {
        val loaded = withContext(Dispatchers.IO) {
            attachments
                .filter { it.isImageAttachment }
                .mapNotNull { attachment ->
                    loadThumbnail(attachment)?.let { attachment.uri to it }
                }
                .toMap()
        }
        this.value = loaded
    }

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
                bitmaps = bitmaps,
                textColor = textColor.toArgb(),
                hintColor = hintColor.toArgb(),
                imageWidthPx = with(density) { 64.dp.roundToPx() },
                imageHeightPx = with(density) { 30.dp.roundToPx() },
                fileHeightPx = with(density) { 28.dp.roundToPx() },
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
    private val bitmaps = mutableMapOf<String, Bitmap>()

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
        bitmaps: Map<String, Bitmap>,
        textColor: Int,
        hintColor: Int,
        imageWidthPx: Int,
        imageHeightPx: Int,
        fileHeightPx: Int,
    ) {
        setTextColor(textColor)
        setHintTextColor(hintColor)
        hint = "描述"
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
        this.bitmaps.clear()
        this.bitmaps.putAll(bitmaps)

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
                    bitmap = this.bitmaps[attachment.uri],
                    textColor = textColor,
                    imageWidthPx = imageWidthPx,
                    imageHeightPx = imageHeightPx,
                    fileHeightPx = fileHeightPx,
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
    private val bitmap: Bitmap?,
    textColor: Int,
    private val imageWidthPx: Int,
    private val imageHeightPx: Int,
    private val fileHeightPx: Int,
) : ReplacementSpan() {
    private val fileLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textSize = 34f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = (textColor and 0x00FFFFFF) or 0x1F000000
    }

    override fun getSize(
        paint: Paint,
        text: CharSequence?,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?,
    ): Int = if (attachment.isImageAttachment) {
        imageWidthPx
    } else {
        (fileLabelPaint.measureText(attachment.displayName) + 52f)
            .roundToInt()
            .coerceIn(120, 520)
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
        if (attachment.isImageAttachment) {
            val imageTop = ((top + bottom - imageHeightPx) / 2f).coerceAtLeast(top + 1f)
            val imageBottom = (imageTop + imageHeightPx).coerceAtMost(bottom - 1f)
            val rect = RectF(x, imageTop, right, max(imageTop + 1f, imageBottom))
            canvas.drawRoundRect(rect, 10f, 10f, backgroundPaint)
            bitmap?.let { image ->
                canvas.save()
                val clip = android.graphics.Path().apply {
                    addRoundRect(rect, 10f, 10f, android.graphics.Path.Direction.CW)
                }
                canvas.clipPath(clip)
                val scale = max(rect.width() / image.width, rect.height() / image.height)
                val cropWidth = rect.width() / scale
                val cropHeight = rect.height() / scale
                val source = Rect(
                    ((image.width - cropWidth) / 2f).roundToInt(),
                    ((image.height - cropHeight) / 2f).roundToInt(),
                    ((image.width + cropWidth) / 2f).roundToInt(),
                    ((image.height + cropHeight) / 2f).roundToInt(),
                )
                canvas.drawBitmap(image, source, rect, null)
                canvas.restore()
            }
        } else {
            val chipTop = top.toFloat() + 1f
            val chipBottom = minOf(bottom.toFloat() - 1f, chipTop + fileHeightPx)
            val rect = RectF(x, chipTop, right, chipBottom)
            canvas.drawRoundRect(rect, 12f, 12f, backgroundPaint)
            val baseline = rect.centerY() - (fileLabelPaint.ascent() + fileLabelPaint.descent()) / 2f
            val name = attachment.displayName
            val available = (rect.width() - 24f).coerceAtLeast(0f)
            val count = fileLabelPaint.breakText(name, true, available, null)
            val shown = if (count >= name.length) name else name.take(count.coerceAtLeast(1)).dropLast(1) + "…"
            canvas.drawText(shown, x + 12f, baseline, fileLabelPaint)
        }
    }
}

private fun loadThumbnail(attachment: StoredAttachment): Bitmap? {
    val file = attachment.localFile()?.takeIf { it.isFile } ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 480 || bounds.outHeight / sample > 480) sample *= 2
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        },
    )
}
