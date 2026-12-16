package com.example.personalassistant.core.ui.components

import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces

/**
 * Phase 34: 1px hairline separator (the TickTick-style divider).
 *
 * Material's `HorizontalDivider` defaults to `outlineVariant`, which is a cool grey --
 * this app's separators are warm (`LocalAppSurfaces.divider`). Thin layouts built out of
 * hairlines need the warm one, otherwise the page looks like a different app inside it.
 */
@Composable
fun AppDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = LocalAppSurfaces.current.divider,
    )
}
