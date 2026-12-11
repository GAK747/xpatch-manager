package io.xpatch.ui.screens

import android.content.ClipData
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.xpatch.data.PatchExportRef
import io.xpatch.data.PatchRecord
import io.xpatch.ui.components.DialogAction
import io.xpatch.ui.components.EmptyState
import io.xpatch.ui.components.PullRefreshBox
import io.xpatch.ui.components.SegmentedControl
import io.xpatch.ui.components.XPatchDialog
import io.xpatch.ui.components.XpCompactButton
import io.xpatch.ui.components.XpTag
import io.xpatch.ui.format.formatDateTime
import io.xpatch.ui.format.readableSize
import io.xpatch.ui.format.tabularNumbers
import io.xpatch.ui.theme.Alpha
import io.xpatch.ui.theme.ControlHeight
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.xpShape
import io.xpatch.ui.util.rememberListBottomPadding
import io.xpatch.ui.util.rememberPageScrollState
import io.xpatch.ui.util.rememberShowMessage
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowListPopup

@Composable
internal fun PatchHistoryScreen(
    records: List<PatchRecord>,
    totalSize: Long,
    limit: Int,
    refreshing: Boolean,
    deletePromptRequired: Boolean,
    defaultDeleteArtifact: Boolean,
    onRefresh: () -> Unit,
    onInstall: (PatchRecord) -> Unit,
    onShare: (PatchRecord) -> Unit,
    onExport: (PatchRecord) -> Unit,
    onDeleteExport: (PatchRecord, PatchExportRef) -> Unit,
    onDelete: (PatchRecord, Boolean, Boolean) -> Unit,
    onClearMissing: () -> Unit,
    onOpenSettings: () -> Unit,
    tabIndex: Int = 0,
    onTabChange: (Int) -> Unit = {},
    originalsBadge: Int = 0,
    originalsContent: (@Composable () -> Unit)? = null,
) {
    val tabs = buildList {
        add("打包历史")
        if (originalsContent != null) add("原包" + if (originalsBadge > 0) " " + originalsBadge else "")
    }
    Column(Modifier.fillMaxSize()) {
        if (originalsContent != null) {
            SegmentedControl(
                options = tabs,
                selectedIndex = tabIndex,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PagePad.gutter, vertical = Space.s),
                onSelect = onTabChange,
            )
        }
        if (tabIndex == 1 && originalsContent != null) {
            originalsContent()
        } else {
            PatchHistoryPanel(
                records = records,
                totalSize = totalSize,
                limit = limit,
                refreshing = refreshing,
                deletePromptRequired = deletePromptRequired,
                defaultDeleteArtifact = defaultDeleteArtifact,
                onRefresh = onRefresh,
                onInstall = onInstall,
                onShare = onShare,
                onExport = onExport,
                onDeleteExport = onDeleteExport,
                onDelete = onDelete,
                onClearMissing = onClearMissing,
                onOpenSettings = onOpenSettings,
            )
        }
    }
}

@Composable
private fun PatchHistoryPanel(
    records: List<PatchRecord>,
    totalSize: Long,
    limit: Int,
    refreshing: Boolean,
    deletePromptRequired: Boolean,
    defaultDeleteArtifact: Boolean,
    onRefresh: () -> Unit,
    onInstall: (PatchRecord) -> Unit,
    onShare: (PatchRecord) -> Unit,
    onExport: (PatchRecord) -> Unit,
    onDeleteExport: (PatchRecord, PatchExportRef) -> Unit,
    onDelete: (PatchRecord, Boolean, Boolean) -> Unit,
    onClearMissing: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var pending by remember { mutableStateOf<PatchRecord?>(null) }
    val requestDelete: (PatchRecord) -> Unit = { record ->
        if (deletePromptRequired) {
            pending = record
        } else {
            onDelete(record, defaultDeleteArtifact, false)
        }
    }
    pending?.let { record ->
        DeleteRecordDialog(
            record = record,
            defaultDeleteArtifact = defaultDeleteArtifact,
            onDismiss = { pending = null },
            onConfirm = { deleteArtifact, rememberChoice ->
                pending = null
                onDelete(record, deleteArtifact, rememberChoice)
            },
        )
    }
    Column(Modifier.fillMaxSize()) {
        HistoryHeader(
            count = records.size,
            limit = limit,
            totalSize = totalSize,
            canClear = records.any { !it.hasArtifact() },
            onClearMissing = onClearMissing,
        )
        PullRefreshBox(
            refreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = rememberPageScrollState(),
                contentPadding = PaddingValues(bottom = rememberListBottomPadding(false)),
            ) {
                if (records.isEmpty()) {
                    item(key = "history-empty") {
                        EmptyState(
                            text = "暂无打包记录",
                            icon = Icons.Rounded.History,
                        )
                    }
                } else {
                    items(records, key = { it.id }) { record ->
                        HistoryEntry(
                            record = record,
                            onInstall = onInstall,
                            onShare = onShare,
                            onExport = onExport,
                            onDeleteExport = onDeleteExport,
                            onDelete = requestDelete,
                        )
                    }
                    if (limit > 0 && records.size >= limit) {
                        item(key = "history-settings") {
                            HistorySettingsHint(
                                limit = limit,
                                onOpenSettings = onOpenSettings,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryHeader(
    count: Int,
    limit: Int,
    totalSize: Long,
    canClear: Boolean,
    onClearMissing: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = PagePad.content, end = Space.s, top = Space.xs, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "共 $count 条 · 上限 $limit 条 · ${readableSize(totalSize)}",
            style = MiuixTheme.textStyles.footnote1.tabularNumbers(),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        MiuixTextButton(
            text = "清理失效",
            onClick = onClearMissing,
            enabled = canClear,
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = MiuixTheme.colorScheme.primary,
            ),
            textStyle = MiuixTheme.textStyles.footnote1,
            insideMargin = PaddingValues(horizontal = Space.m, vertical = Space.xs),
        )
    }
}

@Composable
private fun HistoryEntry(
    record: PatchRecord,
    onInstall: (PatchRecord) -> Unit,
    onShare: (PatchRecord) -> Unit,
    onExport: (PatchRecord) -> Unit,
    onDeleteExport: (PatchRecord, PatchExportRef) -> Unit,
    onDelete: (PatchRecord) -> Unit,
) {
    MiuixCard(
        modifier = Modifier
            .padding(horizontal = PagePad.gutter)
            .padding(bottom = Space.m),
    ) {
        HistoryEntryBody(record, onInstall, onShare, onExport, onDeleteExport, onDelete)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryEntryBody(
    record: PatchRecord,
    onInstall: (PatchRecord) -> Unit,
    onShare: (PatchRecord) -> Unit,
    onExport: (PatchRecord) -> Unit,
    onDeleteExport: (PatchRecord, PatchExportRef) -> Unit,
    onDelete: (PatchRecord) -> Unit,
) {
    val primary = MiuixTheme.colorScheme.primary
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val artifact = record.hasArtifact()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val showMessage = rememberShowMessage()
    var exportsOpen by remember(record.id) { mutableStateOf(false) }
    var menuOpen by remember(record.id) { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePad.content, vertical = Space.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        record.label.ifBlank { record.packageName },
                        style = MiuixTheme.textStyles.body1,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(Space.s))
                    XpTag(
                        text = if (artifact) "可复用" else "仅记录",
                        color = if (artifact) primary else secondary,
                        container = if (artifact) {
                            MiuixTheme.colorScheme.primaryContainer.copy(alpha = Alpha.containerSoft)
                        } else {
                            MiuixTheme.colorScheme.surfaceContainerHigh
                        },
                    )
                }
                Spacer(Modifier.height(Space.xxs))
                Text(
                    record.packageName,
                    style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                    color = secondary,
                )
                Spacer(Modifier.height(Space.xxs))
                Text(
                    historySummary(record),
                    style = MiuixTheme.textStyles.footnote1.tabularNumbers(),
                    color = secondary,
                )
            }
            Spacer(Modifier.width(Space.s))
            if (artifact) {
                XpCompactButton(
                    text = "安装",
                    onClick = { onInstall(record) },
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "更多操作",
                        tint = secondary,
                        modifier = Modifier.size(IconSize.medium),
                    )
                }
                WindowListPopup(
                    show = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    ListPopupColumn {
                        val items = buildList {
                            if (artifact) {
                                add(DropdownItem("分享安装包"))
                                add(DropdownItem("导出"))
                                add(DropdownItem("复制产物路径"))
                            }
                            add(DropdownItem("删除记录"))
                        }
                        items.forEachIndexed { index, item ->
                            DropdownImpl(
                                item = item,
                                optionSize = items.size,
                                isSelected = false,
                                index = index,
                                onSelectedIndexChange = {
                                    menuOpen = false
                                    if (artifact) {
                                        when (index) {
                                            0 -> onShare(record)
                                            1 -> onExport(record)
                                            2 -> {
                                                scope.launch {
                                                    clipboard.setClipEntry(
                                                        ClipEntry(ClipData.newPlainText("XPatch", record.apkPath)),
                                                    )
                                                }
                                                showMessage("已复制产物路径")
                                            }
                                            else -> onDelete(record)
                                        }
                                    } else {
                                        onDelete(record)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        if (record.optionSummary.isNotBlank()) {
            val parts = remember(record.optionSummary) {
                record.optionSummary.split(" · ", " / ", "|")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }
            Spacer(Modifier.height(Space.s))
            if (parts.size > 1) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    parts.forEach { token ->
                        XpTag(
                            text = token,
                            color = secondary,
                            container = MiuixTheme.colorScheme.surfaceContainerHigh,
                        )
                    }
                }
            } else {
                Text(
                    record.optionSummary,
                    style = MiuixTheme.textStyles.footnote2,
                    color = secondary,
                )
            }
        }

        if (record.exports.isNotEmpty()) {
            Spacer(Modifier.height(Space.s))
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = ControlHeight.min)
                    .clip(xpShape(Radius.tag))
                    .clickable { exportsOpen = !exportsOpen }
                    .padding(vertical = Space.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "已导出 " + record.exports.size + " 份",
                    style = MiuixTheme.textStyles.footnote2,
                    fontWeight = FontWeight.Medium,
                    color = primary,
                )
                Icon(
                    imageVector = if (exportsOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (exportsOpen) "收起" else "展开",
                    tint = primary,
                    modifier = Modifier
                        .padding(start = Space.xxs)
                        .size(IconSize.small),
                )
            }
            if (exportsOpen) {
                record.exports.forEach { ref ->
                    ExportLine(
                        ref = ref,
                        exists = record.exportExists(ref),
                        secondary = secondary,
                        onRemove = { onDeleteExport(record, ref) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportLine(
    ref: PatchExportRef,
    exists: Boolean,
    secondary: Color,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Space.s, top = Space.xs, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                ref.name,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Space.xxs))
            Text(
                if (exists) {
                    formatDateTime(ref.time)
                } else {
                    formatDateTime(ref.time) + " · 文件已丢失"
                },
                style = MiuixTheme.textStyles.footnote2,
                color = if (exists) secondary else MiuixTheme.colorScheme.error,
            )
        }
        MiuixTextButton(
            text = "删除",
            onClick = onRemove,
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = MiuixTheme.colorScheme.error,
            ),
            textStyle = MiuixTheme.textStyles.footnote1,
            insideMargin = PaddingValues(horizontal = Space.s, vertical = Space.xs),
        )
    }
}

@Composable
private fun HistorySettingsHint(
    limit: Int,
    onOpenSettings: () -> Unit,
) {
    MiuixCard(
        modifier = Modifier
            .padding(horizontal = PagePad.gutter)
            .padding(bottom = Space.m),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable { onOpenSettings() }
                .padding(horizontal = PagePad.content, vertical = Space.m),
        ) {
            Text(
                "已达记录上限 $limit 条 · 点按调整上限",
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun DeleteRecordDialog(
    record: PatchRecord,
    defaultDeleteArtifact: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, Boolean) -> Unit,
) {
    var deleteArtifact by remember(record.id) { mutableStateOf(defaultDeleteArtifact) }
    var rememberChoice by remember(record.id) { mutableStateOf(false) }
    XPatchDialog(
        onDismiss = onDismiss,
        title = "删除打包记录",
        actions = listOf(
            DialogAction("取消", onClick = onDismiss),
            DialogAction("删除", destructive = true) { onConfirm(deleteArtifact, rememberChoice) },
        ),
    ) {
        Text(
            record.label.ifBlank { record.packageName } + " · " + readableSize(record.apkSize),
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(Space.xxs))
        Text(
            record.packageName,
            style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(Space.s))
        CheckLine("同时删除产物文件", deleteArtifact) { deleteArtifact = it }
        CheckLine("不再询问", rememberChoice) { rememberChoice = it }
    }
}

@Composable
private fun CheckLine(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(xpShape(Radius.control))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = Space.xs, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            state = if (checked) ToggleableState.On else ToggleableState.Off,
            onClick = { onCheckedChange(!checked) },
        )
        Spacer(Modifier.width(Space.xs))
        Text(
            title,
            style = MiuixTheme.textStyles.body2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun historySummary(record: PatchRecord): String {
    val version = record.versionName.ifBlank { "未知版本" } + "（" + record.versionCode + "）"
    return listOf(
        version,
        formatDateTime(record.time),
        readableSize(record.apkSize),
    ).filter { it.isNotBlank() }.joinToString(" · ")
}
