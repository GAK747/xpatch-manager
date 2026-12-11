package io.xpatch.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.xpatch.data.CrashCatalog
import io.xpatch.data.CrashReport
import io.xpatch.data.RuntimeLogStore
import io.xpatch.ui.components.BottomSheet
import io.xpatch.ui.components.DialogAction
import io.xpatch.ui.components.LocalSheetDismiss
import io.xpatch.ui.components.SegmentedControl
import io.xpatch.ui.components.SheetHeader
import io.xpatch.ui.components.XPatchDialog
import io.xpatch.ui.components.XpCompactButton
import io.xpatch.ui.format.readableSize
import io.xpatch.ui.format.tabularNumbers
import io.xpatch.ui.theme.Alpha
import io.xpatch.ui.theme.ControlHeight
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.ShapeTokens
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.xpShape
import java.io.File
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val LOG_LAYER_LABELS = LogLayer.entries.map { it.label }
private val LOG_VIEW_LABELS = LogViewMode.entries.map { it.label }
private val GROUP_ORDER_SHORTS = GroupOrder.entries.map { it.short }
private val TIME_ORDER_LABELS = TimeOrder.entries.map { it.label }

@Composable
internal fun FilterPanel(
    state: LogsState,
    apps: List<LogAppFilter>,
    onDismiss: () -> Unit,
    onReset: () -> Unit,
) {
    var appPickerOpen by remember { mutableStateOf(false) }
    BottomSheet(
        onDismiss = onDismiss,
        header = { SheetHeader(title = "筛选与排序", onReset = onReset, onDismiss = onDismiss) },
    ) {
        PanelRow("层级") {
            SegmentedControl(
                options = LOG_LAYER_LABELS,
                selectedIndex = LogLayer.entries.indexOf(state.layer),
                modifier = Modifier.fillMaxWidth(),
            ) { index -> state.layer = LogLayer.entries[index] }
        }
        PanelRow("视图") {
            SegmentedControl(
                options = LOG_VIEW_LABELS,
                selectedIndex = LogViewMode.entries.indexOf(state.view),
                modifier = Modifier.fillMaxWidth(),
            ) { index -> state.view = LogViewMode.entries[index] }
        }
        PanelRow("模块先后") {
            SegmentedControl(
                options = GROUP_ORDER_SHORTS,
                selectedIndex = GroupOrder.entries.indexOf(state.groupOrder),
                modifier = Modifier.fillMaxWidth(),
            ) { index -> state.groupOrder = GroupOrder.entries[index] }
        }
        PanelRow("时间顺序") {
            SegmentedControl(
                options = TIME_ORDER_LABELS,
                selectedIndex = TimeOrder.entries.indexOf(state.timeOrder),
                modifier = Modifier.fillMaxWidth(),
            ) { index -> state.timeOrder = TimeOrder.entries[index] }
        }
        PanelRow("应用") {
            Row(
                Modifier.heightIn(min = ControlHeight.min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    appChipText(state.apps, apps),
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Space.s))
                XpCompactButton(
                    text = "选择",
                    onClick = { appPickerOpen = true },
                )
            }
        }
    }
    if (appPickerOpen) {
        AppFilterDialog(
            apps = apps,
            selected = state.apps,
            onConfirm = {
                state.apps = it
                appPickerOpen = false
            },
            onDismiss = { appPickerOpen = false },
        )
    }
}

@Composable
private fun PanelRow(label: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(vertical = Space.s)) {
        Text(
            label,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(bottom = Space.s),
        )
        content()
    }
}

@Composable
internal fun AppFilterDialog(
    apps: List<LogAppFilter>,
    selected: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(selected) }
    XPatchDialog(
        onDismiss = onDismiss,
        title = "按应用筛选",
        actions = listOf(
            DialogAction("取消", onClick = onDismiss),
            DialogAction("应用", onClick = { onConfirm(draft) }),
        ),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            MiuixTextButton(
                text = "全部应用",
                onClick = { draft = emptySet() },
                textStyle = MiuixTheme.textStyles.footnote1,
                insideMargin = PaddingValues(horizontal = Space.m, vertical = Space.xs),
            )
            MiuixTextButton(
                text = "全选",
                onClick = { draft = apps.map { it.target }.toSet() },
                enabled = apps.isNotEmpty(),
                textStyle = MiuixTheme.textStyles.footnote1,
                insideMargin = PaddingValues(horizontal = Space.m, vertical = Space.xs),
            )
        }
        Spacer(Modifier.height(Space.xs))
        apps.forEach { app ->
            val checked = draft.isEmpty() || app.target in draft
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = ControlHeight.min)
                    .clip(ShapeTokens.control)
                    .background(
                        if (checked) {
                            MiuixTheme.colorScheme.primaryContainer.copy(alpha = Alpha.containerSoft)
                        } else {
                            Color.Transparent
                        },
                    )
                    .toggleable(
                        value = checked,
                        onValueChange = {
                            val base = if (draft.isEmpty()) apps.map { it.target }.toSet() else draft
                            draft = if (checked) base - app.target else base + app.target
                        },
                    )
                    .padding(vertical = Space.s, horizontal = Space.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(IconSize.medium)
                        .clip(ShapeTokens.tag)
                        .background(
                            if (checked) MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.surfaceContainerHighest,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(IconSize.small),
                            tint = MiuixTheme.colorScheme.onPrimary,
                        )
                    }
                }
                Spacer(Modifier.width(Space.s))
                Column(Modifier.weight(1f)) {
                    Text(
                        app.label,
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        app.target,
                        style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Spacer(Modifier.width(Space.s))
                Text(
                    countText(app.count),
                    style = MiuixTheme.textStyles.footnote2.tabularNumbers(),
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        if (apps.isEmpty()) {
            Text(
                "暂无应用日志",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(vertical = Space.m),
            )
        }
    }
}

@Composable
internal fun ClearConfirmDialog(
    scope: ClearScope,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    XPatchDialog(
        onDismiss = onDismiss,
        title = "清理崩溃记录",
        actions = listOf(
            DialogAction("取消", onClick = onDismiss),
            DialogAction("清理", destructive = true, onClick = onConfirm),
        ),
    ) {
        scope.lines.forEachIndexed { index, line ->
            val warning = index == scope.lines.lastIndex
            if (warning) {
                Text(
                    line,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Space.xs)
                        .clip(xpShape(Radius.control))
                        .background(MiuixTheme.colorScheme.errorContainer.copy(alpha = Alpha.containerSoft))
                        .padding(horizontal = Space.m, vertical = Space.s),
                )
            } else {
                Text(
                    "· " + line,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(bottom = Space.s),
                )
            }
        }
    }
}

@Composable
internal fun ClearResultDialog(result: ClearOutcome, onDismiss: () -> Unit) {
    XPatchDialog(
        onDismiss = onDismiss,
        title = result.title,
        actions = listOf(DialogAction("知道了", onClick = onDismiss)),
    ) {
        Text(
            result.message,
            style = MiuixTheme.textStyles.footnote1,
            color = if (result.ok) MiuixTheme.colorScheme.onSurface
            else MiuixTheme.colorScheme.error,
        )
    }
}

internal fun buildExportOptions(
    tab: LogsTab,
    matched: Int,
    ordered: List<RuntimeLogStore.Entry>,
    totalLoaded: Int,
    loadedEntries: List<RuntimeLogStore.Entry>,
    filteredCrashes: List<CrashReport>,
    allCrashes: List<CrashReport>,
    store: RuntimeLogStore,
    crashArchive: suspend (List<CrashReport>, String) -> File,
    fullExport: (suspend (write: (String) -> Unit) -> Unit)? = null,
): List<LogExportOption> {
    val stamp = System.currentTimeMillis()
    return if (tab == LogsTab.Runtime) {
        listOfNotNull(
            LogExportOption(
                label = "导出当前筛选",
                fileName = "xpatch-runtime-filtered-$stamp.zip",
                stream = { write -> store.exportTo(ordered) { write(it) } },
                hasContent = matched > 0,
            ),
            LogExportOption(
                label = "导出已加载日志",
                fileName = "xpatch-runtime-loaded-$stamp.zip",
                stream = { write -> store.exportTo(loadedEntries) { write(it) } },
                hasContent = totalLoaded > 0,
            ),
            fullExport?.let { stream ->
                LogExportOption(
                    label = "导出全部日志",
                    fileName = "xpatch-runtime-all-$stamp.zip",
                    hasContent = true,
                    stream = stream,
                )
            },
        )
    } else {
        val filteredName = "xpatch-crash-filtered-$stamp.zip"
        val allName = "xpatch-crash-all-$stamp.zip"
        listOf(
            LogExportOption(
                label = "导出当前筛选",
                fileName = filteredName,
                hasContent = filteredCrashes.isNotEmpty(),
                archive = { crashArchive(filteredCrashes, filteredName) },
            ),
            LogExportOption(
                label = "导出全部崩溃",
                fileName = allName,
                hasContent = allCrashes.isNotEmpty(),
                archive = { crashArchive(allCrashes, allName) },
            ),
        )
    }
}

internal data class ClearScope(
    val lines: List<String>,
)

internal fun clearScope(usage: CrashCatalog.Usage): ClearScope = ClearScope(
    listOf(
        "共 " + countText(usage.count) + " 条（管理器 " +
            countText(usage.ownCount) + " 条，宿主 " + countText(usage.hostCount) + " 条）",
        "宿主私有目录原始文件需 Shizuku 权限",
        "清理后不可恢复",
    ),
)

internal fun appChipText(selected: Set<String>, apps: List<LogAppFilter>): String = when {
    selected.isEmpty() -> "全部应用"
    selected.size == 1 -> {
        val target = selected.first()
        apps.firstOrNull { it.target == target }?.label ?: target
    }

    else -> countText(selected.size) + " 个应用"
}

internal data class ClearRuntimeGroup(
    val target: String,
    val label: String,
    val files: List<RuntimeLogStore.LogFileInfo>,
) {
    val bytes: Long get() = files.sumOf { it.size }
    val moduleCount: Int get() = files.map { it.module }.distinct().size
}

@Composable
internal fun ClearLogsSheet(
    groups: List<ClearRuntimeGroup>,
    ownCrashCount: Int,
    ownCrashBytes: Long,
    hostCrashCount: Int,
    hostCrashBytes: Long,
    onDismiss: () -> Unit,
    onConfirm: (targets: Set<String>, clearOwn: Boolean, clearHost: Boolean) -> Unit,
) {
    var selectedTargets by remember { mutableStateOf(setOf<String>()) }
    var clearOwn by remember { mutableStateOf(false) }
    var clearHost by remember { mutableStateOf(false) }
    var expandedRuntime by remember { mutableStateOf(true) }
    var expandedOwn by remember { mutableStateOf(false) }
    var expandedHost by remember { mutableStateOf(false) }

    val totalBytes = groups.filter { it.target in selectedTargets }.sumOf { it.bytes } +
        (if (clearOwn) ownCrashBytes else 0L) +
        (if (clearHost) hostCrashBytes else 0L)
    val selectedCount = selectedTargets.size +
        (if (clearOwn) 1 else 0) +
        (if (clearHost) 1 else 0)

    BottomSheet(
        onDismiss = onDismiss,
        header = { SheetHeader(title = "清理日志", onDismiss = onDismiss) },
    ) {
        val close = LocalSheetDismiss.current ?: onDismiss
        Column(Modifier.fillMaxWidth()) {
            ClearSection(
                title = "运行日志",
                summary = countText(groups.size) + " 个应用 · " + readableSize(groups.sumOf { it.bytes }),
                checked = selectedTargets.size == groups.size && groups.isNotEmpty(),
                enabled = groups.isNotEmpty(),
                expanded = expandedRuntime,
                onToggleCheck = {
                    selectedTargets = if (selectedTargets.size == groups.size) emptySet()
                    else groups.map { it.target }.toSet()
                },
                onToggleExpand = { expandedRuntime = !expandedRuntime },
            ) {
                if (groups.isEmpty()) {
                    Text(
                        "暂无运行日志",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = PagePad.content, vertical = Space.m),
                    )
                } else {
                    groups.forEach { group ->
                        val checked = group.target in selectedTargets
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = ControlHeight.min)
                                .clip(ShapeTokens.control)
                                .background(
                                    if (checked) {
                                        MiuixTheme.colorScheme.primaryContainer.copy(alpha = Alpha.containerSoft)
                                    } else {
                                        Color.Transparent
                                    },
                                )
                                .toggleable(
                                    value = checked,
                                    onValueChange = { isChecked ->
                                        selectedTargets = if (isChecked) {
                                            selectedTargets + group.target
                                        } else {
                                            selectedTargets - group.target
                                        }
                                    },
                                )
                                .padding(start = RowMetrics.iconLarge, end = Space.m, top = Space.s, bottom = Space.s),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                state = if (checked) ToggleableState.On else ToggleableState.Off,
                                onClick = null,
                            )
                            Spacer(Modifier.width(Space.s))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    group.label,
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
                                )
                                Text(
                                    countText(group.moduleCount) + " 个模块 · " + readableSize(group.bytes),
                                    style = MiuixTheme.textStyles.footnote2.tabularNumbers(),
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }
            }

            ClearSection(
                title = "管理器崩溃",
                summary = countText(ownCrashCount) + " 个文件 · " + readableSize(ownCrashBytes),
                checked = clearOwn,
                enabled = ownCrashCount > 0,
                expanded = expandedOwn,
                onToggleCheck = { clearOwn = !clearOwn },
                onToggleExpand = { expandedOwn = !expandedOwn },
            ) {
                Text(
                    "本机崩溃记录",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = PagePad.content, vertical = Space.s),
                )
            }

            ClearSection(
                title = "宿主崩溃",
                summary = countText(hostCrashCount) + " 个文件 · " + readableSize(hostCrashBytes),
                checked = clearHost,
                enabled = hostCrashCount > 0,
                expanded = expandedHost,
                onToggleCheck = { clearHost = !clearHost },
                onToggleExpand = { expandedHost = !expandedHost },
            ) {
                Text(
                    "同步清理设备侧宿主崩溃原文件",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = PagePad.content, vertical = Space.s),
                )
            }

            Spacer(Modifier.height(Space.m))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (selectedCount == 0) "未选择"
                    else "已选 " + countText(selectedCount) + " 项 · " + readableSize(totalBytes),
                    style = MiuixTheme.textStyles.footnote1.tabularNumbers(),
                    fontWeight = if (selectedCount > 0) FontWeight.Medium else FontWeight.Normal,
                    color = if (selectedCount > 0) {
                        MiuixTheme.colorScheme.onSurface
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                    modifier = Modifier.weight(1f),
                )
                MiuixTextButton(
                    text = "取消",
                    onClick = close,
                    textStyle = MiuixTheme.textStyles.footnote1,
                    insideMargin = PaddingValues(horizontal = Space.m, vertical = Space.xs),
                )
                Spacer(Modifier.width(Space.xs))
                XpCompactButton(
                    text = "清理",
                    onClick = { onConfirm(selectedTargets, clearOwn, clearHost) },
                    enabled = selectedCount > 0,
                    container = MiuixTheme.colorScheme.errorContainer,
                    contentColor = MiuixTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ClearSection(
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean,
    expanded: Boolean,
    onToggleCheck: () -> Unit,
    onToggleExpand: () -> Unit,
    content: @Composable () -> Unit,
) {
    MiuixCard(
        modifier = Modifier.fillMaxWidth().padding(top = Space.s),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                state = if (checked) ToggleableState.On else ToggleableState.Off,
                onClick = { onToggleCheck() },
                enabled = enabled,
            )
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = ControlHeight.min)
                    .clickable(enabled = enabled) { onToggleExpand() }
                    .padding(vertical = Space.m),
            ) {
                Text(title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Medium)
                Text(
                    summary,
                    style = MiuixTheme.textStyles.footnote2.tabularNumbers(),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            IconButton(
                onClick = onToggleExpand,
                enabled = enabled,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = if (expanded) "收起" else "展开",
                    modifier = Modifier.rotate(if (expanded) 90f else 0f),
                )
            }
        }
        if (expanded && enabled) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.s).padding(bottom = Space.s),
                verticalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                content()
            }
        }
    }
}
