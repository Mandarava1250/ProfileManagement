package com.example.personalassistant.feature.finance.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.core.money.centsToYuan
import com.example.personalassistant.core.money.yuanToCents
import com.example.personalassistant.core.ui.components.ThinProgressBar
import com.example.personalassistant.core.ui.theme.AppRadii
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.feature.finance.domain.model.TodayRemainingResult
import com.example.personalassistant.feature.finance.presentation.util.MoneyFormat

/**
 * 「今日剩余」主卡 —— 按 v3 确认稿：浅灰底 + 左侧 3dp 品牌蓝竖条 + 1dp 细描边，
 * 32sp 细字重金额、3dp 进度条、三列小计（本月预算 / 本月已用 / 零钱池）。
 */
@Composable
fun DailyPoolCard(
    result: TodayRemainingResult,
    monthBudget: Double?,
    monthExpense: Double?,
    warningThreshold: Double = 0.0,
    coinPoolAmount: Double? = null,
    onToggleMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val surfaces = LocalAppSurfaces.current
    val brand = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(AppRadii.card14)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(surfaces.paper)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = result.mode.cardTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(modifier = Modifier.weight(1f))
                Text(
                    text = "${result.mode.displayName} ⌄",
                    style = MaterialTheme.typography.bodySmall,
                    color = brand,
                    modifier = if (onToggleMode != null) {
                        Modifier.clickable { onToggleMode() }
                    } else {
                        Modifier
                    },
                )
            }

            val remaining = result.amount
            val thresholdCents = if (warningThreshold > 0.0 && warningThreshold.isFinite()) {
                yuanToCents(warningThreshold)
            } else {
                0L
            }
            val amountColor = when {
                remaining == null -> MaterialTheme.colorScheme.onSurfaceVariant
                remaining < 0 -> appColors.expenseInk
                thresholdCents > 0L && remaining < thresholdCents -> appColors.budgetInk
                else -> MaterialTheme.colorScheme.onSurface
            }
            Text(
                text = if (remaining == null) {
                    "未设置预算"
                } else {
                    MoneyFormat.format(centsToYuan(remaining))
                },
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = 32.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Light,
                ),
                color = amountColor,
                modifier = Modifier.padding(top = 4.dp),
            )

            val ratio = if (monthBudget != null && monthBudget > 0.0) {
                (monthExpense ?: 0.0) / monthBudget
            } else {
                null
            }
            ThinProgressBar(
                progress = (ratio ?: 0.0).coerceIn(0.0, 1.0).toFloat(),
                height = 3.dp,
                trackColor = surfaces.barTrack,
                progressColor = if (ratio != null && ratio > 1.0) {
                    appColors.expenseInk
                } else {
                    brand
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
            ) {
                PoolStat(
                    label = "本月预算",
                    value = monthBudget?.let { MoneyFormat.format(it) } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                PoolStat(
                    label = "本月已用",
                    value = ratio?.let { MoneyFormat.formatPercent(it) } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                PoolStat(
                    label = "零钱池",
                    value = coinPoolAmount?.let { MoneyFormat.format(it) } ?: "—",
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = "此前结余可额外调用 · 跨截止日自动归零",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Box(modifier = Modifier.matchParentSize()) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(brand),
            )
        }
    }
}

@Composable
private fun PoolStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.outline,
        )
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
