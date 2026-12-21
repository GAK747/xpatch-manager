package io.xpatch.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import io.xpatch.R
import io.xpatch.model.ModuleInfo
import io.xpatch.ui.components.GroupHeader
import io.xpatch.ui.components.SwitchableEntryRow
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Space
import io.xpatch.ui.util.LocalTopBarPadding
import top.yukonga.miuix.kmp.basic.Card as MiuixCard

@Composable
internal fun ModuleDetailScreen(
    module: ModuleInfo,
    appLabel: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    scopeCount: Int,
) {
    LazyColumn(contentPadding = PaddingValues(top = LocalTopBarPadding.current, bottom = Space.xl)) {
        item { ModuleHeader(module) }
        item { GroupHeader(stringResource(R.string.module_detail_group_for_app)) }
        item {
            MiuixCard(
                modifier = Modifier
                    .padding(horizontal = PagePad.gutter)
                    .padding(bottom = Space.m),
                insideMargin = PaddingValues(bottom = Space.xs),
            ) {
                SwitchableEntryRow(
                    icon = module.icon,
                    title = stringResource(R.string.module_detail_enable_module),
                    subtitle = stringResource(R.string.module_detail_applies_to, appLabel),
                    checked = checked,
                    onCheckedChange = onToggle,
                )
                DetailRow(stringResource(R.string.module_detail_scoped_count), stringResource(R.string.logs_count_suffix_n, countText(scopeCount)))
            }
        }
        item { ModuleInfoCard(module) }
        if (module.description.isNotBlank()) {
            item { ModuleIntro(module) }
        }
    }
}
