package io.xpatch.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.xpatch.ui.theme.Alpha
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.Space
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.WindowSpinnerPreference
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
    WindowSpinnerPreference(
        title = title,
        summary = subtitle,
        modifier = Modifier.settingRowHeight(subtitle),
        insideMargin = PaddingValues(horizontal = PagePad.content, vertical = Space.m),
        items = options.map { DropdownItem(text = it) },
        selectedIndex = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0)),
        enabled = enabled,
        onSelectedIndexChange = { index -> if (index != selectedIndex) onSelect(index) },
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
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else Alpha.disabled)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .settingRowHeight(subtitle)
            .padding(horizontal = PagePad.content, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) { SettingTitles(title, subtitle) }
        Spacer(Modifier.width(Space.m))
        JellySwitch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingTitles(title: String, subtitle: String?) {
    Text(title, style = MiuixTheme.textStyles.body1)
    if (!subtitle.isNullOrBlank()) {
        Spacer(Modifier.height(Space.xxs))
        Text(
            subtitle,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}
