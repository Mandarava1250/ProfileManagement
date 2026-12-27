package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.ui.theme.AppSectionTitle

/**
 * Phase 34: TickTick-style borderless text field (used for the title and description).
 *
 * `BasicTextField` rather than `OutlinedTextField` -- the latter draws its own box,
 * which looks out of place in a flat layout. The placeholder is drawn separately
 * because `BasicTextField` has no placeholder parameter.
 *
 * @param minLines minimum height in lines (for the multi-line description)
 */
@Composable
fun TaskPlainTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    minLines: Int = 1,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        minLines = minLines,
        textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { inner ->
            // 占位文字和输入内容必须叠在同一行：空态时看到「要做什么？」；
            // 输入第一个字符后，输入文字直接占据占位文字的位置，避免上下跳动。
            Box {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = textStyle,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
                inner()
            }
        },
        modifier = modifier,
    )
}

/**
 * Phase 34: TickTick-style section heading (lighter than `SectionLabel` --
 * just a small caption, no bold, no count).
 */
@Composable
fun TaskSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Text(
            text = title,
            style = AppSectionTitle,
            color = MaterialTheme.colorScheme.outline,
        )
        if (trailing != null) {
            Spacer(Modifier.width(AppSpacing.xs))
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}
