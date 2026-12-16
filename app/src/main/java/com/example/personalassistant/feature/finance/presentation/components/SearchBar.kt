package com.example.personalassistant.feature.finance.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.personalassistant.core.ui.components.InlineSearchBar

/**
 * 流水搜索条 —— Phase 26 的**内联底线**样式。
 *
 * ## Phase 34：实现搬到 core 了
 *
 * 任务模块的「搜索全部任务」页要一模一样的搜索条，
 * 而这份实现住在 `feature/finance/` 下 —— 任务模块 import 它就是**跨 feature 依赖**。
 *
 * 所以实现上提到 [com.example.personalassistant.core.ui.components.InlineSearchBar]，
 * 这里保留一个同名薄壳，**调用方一行都不用改**。
 */
@Composable
fun SearchBar(
    keyword: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索备注或分类",
) {
    InlineSearchBar(
        keyword = keyword,
        onValueChange = onValueChange,
        modifier = modifier,
        placeholder = placeholder,
    )
}
