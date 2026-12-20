package io.xpatch.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import io.xpatch.ui.screens.Tab
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.Space
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun StandardBottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    NavigationBar(showDivider = false) {
        BottomBarItems(current, onSelect, minHeight = NavigationBarDefaults.ItemHeight)
    }
}

private val Tab.iconScale: Float
    get() = when (this) {
        Tab.Home -> 1.125f
        Tab.Modules -> 0.8f
        Tab.Logs -> 1f
        Tab.Settings -> 0.88f
    }

@Composable
internal fun TabContent(tab: Tab, tint: Color, selected: Boolean) {
    Icon(
        imageVector = tab.icon,
        contentDescription = null,
        modifier = Modifier.size(IconSize.large).scale(tab.iconScale),
        tint = tint,
    )
    Text(
        text = stringResource(tab.labelRes),
        color = tint,
        textAlign = TextAlign.Center,
        fontSize = NavigationBarDefaults.LabelFontSize,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
    )
}

@Composable
internal fun RowScope.BottomBarItems(
    current: Tab,
    onSelect: (Tab) -> Unit,
    minHeight: Dp = RowMetrics.compact,
) {
    val scheme = MiuixTheme.colorScheme
    Tab.entries.forEach { tab ->
        val selected = tab == current
        val tint = if (selected) scheme.primary else scheme.onSurface
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(CircleShape)
                .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(tab) })
                .heightIn(min = minHeight)
                .padding(vertical = Space.xs),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TabContent(tab = tab, tint = tint, selected = selected)
        }
    }
}
