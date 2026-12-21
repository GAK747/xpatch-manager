package io.xpatch.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import io.xpatch.ui.theme.Alpha
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.LocalOs4Backdrop
import io.xpatch.ui.theme.LocalXpDark
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.Space
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SettingGroup(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    title?.let { SmallTitle(it) }
    MiuixCard(
        modifier = Modifier.padding(start = PagePad.gutter, end = PagePad.gutter, bottom = Space.m),
        content = content,
    )
}

private fun Modifier.settingRowHeight(subtitle: String?): Modifier =
    if (subtitle.isNullOrBlank()) this else heightIn(min = RowMetrics.twoLine)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SettingItem(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    arrow: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val modifier = when {
        onClick != null && onLongClick != null -> Modifier.combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick,
        )

        onClick != null -> Modifier.clickable(enabled = enabled, onClick = onClick)
        else -> Modifier
    }
    BasicComponent(
        title = title,
        summary = subtitle?.takeIf { it.isNotBlank() },
        enabled = enabled,
        insideMargin = PaddingValues(horizontal = PagePad.content, vertical = Space.m),
        endActions = {
            if (value != null) {
                Text(
                    value,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alpha(if (enabled) 1f else Alpha.disabled),
                )
                if (arrow) Spacer(Modifier.width(Space.s))
            }
            if (arrow) {
                MiuixIcon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier
                        .size(IconSize.medium)
                        .alpha(if (enabled) 1f else Alpha.disabled),
                )
            }
        },
        interactionSource = remember { MutableInteractionSource() },
        modifier = modifier.settingRowHeight(subtitle),
    )
}

@Composable
internal fun SettingSelectRow(
    title: String,
    subtitle: String? = null,
    options: List<String>,
    selectedIndex: Int,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    val backdrop = LocalOs4Backdrop.current
    val isDark = LocalXpDark.current
    GlassDropdownPreference(
        onSelectedIndexChange = { index -> if (index != selectedIndex) onSelect(index) },
        items = options,
        selectedIndex = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0)),
        title = title,
        backdrop = backdrop,
        modifier = Modifier.settingRowHeight(subtitle),
        enabled = enabled,
        summary = subtitle,
        insideMargin = PaddingValues(horizontal = PagePad.content, vertical = Space.m),
        visuals = GlassPopupDefaults.visuals(style = GlassDefaults.style(isDark)),
    )
}

@Composable
internal fun SettingSwitchItem(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    BasicComponent(
        title = title,
        summary = subtitle?.takeIf { it.isNotBlank() },
        enabled = enabled,
        insideMargin = PaddingValues(horizontal = PagePad.content, vertical = Space.m),
        onClick = { if (enabled) onCheckedChange(!checked) },
        endActions = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        },
        modifier = Modifier.settingRowHeight(subtitle),
    )
}
