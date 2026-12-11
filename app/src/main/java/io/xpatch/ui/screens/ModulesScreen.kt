package io.xpatch.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.xpatch.model.ModuleInfo
import io.xpatch.ui.components.EmptyState
import io.xpatch.ui.components.EntryRow
import io.xpatch.ui.components.GroupHeader
import io.xpatch.ui.components.PullRefreshBox
import io.xpatch.ui.components.SearchField
import io.xpatch.ui.components.XpCompactButton
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Space
import io.xpatch.ui.util.rememberListBottomPadding
import io.xpatch.ui.util.rememberPageScrollState
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.preference.ArrowPreference

@Composable
internal fun ModulesScreen(
    modules: List<ModuleInfo>,
    query: String,
    onQueryChange: (String) -> Unit,
    onOpen: (ModuleInfo) -> Unit,
    onOpenRepo: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    val filtered = remember(modules, query) {
        if (query.isBlank()) modules else modules.filter {
            it.label.contains(query, true) || it.packageName.contains(query, true)
        }
    }
    PullRefreshBox(
        refreshing = refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = rememberPageScrollState(),
            contentPadding = PaddingValues(bottom = rememberListBottomPadding(true)),
        ) {
            item {
                SearchField(
                    query, onQueryChange, "搜索模块 / 包名",
                    outsidePadding = PaddingValues(horizontal = PagePad.gutter, vertical = Space.m),
                )
            }
            item {
                MiuixCard(
                    modifier = Modifier
                        .padding(horizontal = PagePad.gutter)
                        .padding(bottom = Space.m),
                ) {
                    ArrowPreference(
                        title = "模块仓库",
                        summary = "浏览并下载在线模块",
                        onClick = onOpenRepo,
                    )
                }
            }
            item {
                GroupHeader(
                    if (query.isBlank()) {
                        "全部模块 ${filtered.size} 个"
                    } else {
                        "${filtered.size} 个匹配模块"
                    },
                )
            }
            if (filtered.isEmpty()) {
                item {
                    if (modules.isEmpty()) {
                        EmptyState("暂无已安装模块", icon = Icons.Rounded.Extension) {
                            XpCompactButton(text = "前往模块仓库", onClick = onOpenRepo)
                        }
                    } else {
                        EmptyState("无匹配模块", icon = Icons.Rounded.Extension)
                    }
                }
            }
            if (filtered.isNotEmpty()) {
                item {
                    MiuixCard(
                        modifier = Modifier
                            .padding(horizontal = PagePad.gutter)
                            .padding(bottom = Space.m),
                    ) {
                        filtered.forEach { module ->
                            ModuleRow(module, onOpen)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ModuleRow(
    module: ModuleInfo,
    onOpen: (ModuleInfo) -> Unit,
) {
    EntryRow(
        icon = module.icon,
        title = module.label,
        subtitle = moduleSubtitle(module),
        caption = module.packageName,
        onClick = { onOpen(module) },
    )
}

internal fun moduleSubtitle(module: ModuleInfo): String {
    val parts = mutableListOf<String>()
    if (module.versionName.isNotBlank()) parts.add(module.versionName)
    parts.add("已启用 ${module.enabledApps} 个应用")
    return parts.joinToString(" · ")
}
