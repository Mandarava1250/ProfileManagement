package com.example.personalassistant.core.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppSectionTitle
import com.example.personalassistant.core.ui.theme.AppSpacing

/**
 * 无底色的小分组标题 —— 对应 v3 的 .sec2（我的 / 设置页）。
 *
 * 与 [SectionLabel]（浅灰底条 .grp，用于清单 / 记账日期分组 / 今日待办）区分开：
 * 这里只是白色页面上的一行小字，12.5sp / 600 / t3 灰。
 */
@Composable
fun SectionCaption(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = AppSpacing.md, end = AppSpacing.md, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = AppSectionTitle,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) trailing()
    }
}
