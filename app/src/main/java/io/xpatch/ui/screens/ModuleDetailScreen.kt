package io.xpatch.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.xpatch.model.ModuleInfo
import io.xpatch.ui.components.GroupHeader
import io.xpatch.ui.components.SwitchableEntryRow
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Space
import top.yukonga.miuix.kmp.basic.Card as MiuixCard

@Composable
internal fun ModuleDetailScreen(
    module: ModuleInfo,
    appLabel: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    scopeCount: Int,
) {
    LazyColumn(contentPadding = PaddingValues(bottom = Space.xl)) {
        item { ModuleHeader(module) }
        item { GroupHeader("对本应用") }
        item {
            MiuixCard(
                modifier = Modifier
                    .padding(horizontal = PagePad.gutter)
                    .padding(bottom = Space.m),
                insideMargin = PaddingValues(bottom = Space.xs),
            ) {
                SwitchableEntryRow(
                    icon = module.icon,
                    title = "启用模块",
                    subtitle = "作用于 $appLabel",
                    checked = checked,
                    onCheckedChange = onToggle,
                )
                DetailRow("已作用应用数", "$scopeCount 个")
            }
        }
        item { ModuleInfoCard(module) }
        if (module.description.isNotBlank()) {
            item { ModuleIntro(module) }
        }
    }
}
