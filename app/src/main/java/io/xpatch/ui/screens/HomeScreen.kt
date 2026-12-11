package io.xpatch.ui.screens

import android.content.ClipData
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import io.xpatch.data.ModuleGuardStore
import io.xpatch.data.RestartCenter
import io.xpatch.data.UserDirectory
import io.xpatch.data.XpUser
import io.xpatch.model.AppInfo
import io.xpatch.ui.components.DialogAction
import io.xpatch.ui.components.EmptyState
import io.xpatch.ui.components.EntryRow
import io.xpatch.ui.components.GroupHeader
import io.xpatch.ui.components.PullRefreshBox
import io.xpatch.ui.components.RestartListRows
import io.xpatch.ui.components.SettingItem
import io.xpatch.ui.components.UserTabs
import io.xpatch.ui.components.XPatchDialog
import io.xpatch.ui.components.XpBanner
import io.xpatch.ui.components.XpCompactButton
import io.xpatch.ui.components.XpPrimaryButton
import io.xpatch.ui.components.XpTag
import io.xpatch.ui.theme.Alpha
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Space
import io.xpatch.ui.util.rememberListBottomPadding
import io.xpatch.ui.util.rememberPageScrollState
import io.xpatch.ui.util.rememberShowMessage
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowListPopup

@Composable
internal fun HomeScreen(
    apps: List<AppInfo>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (AppInfo) -> Unit,
    onOpenGuardLogs: (String, String) -> Unit,
    users: List<XpUser> = emptyList(),
    viewUser: Int = 0,
    onViewUserChange: (Int) -> Unit = {},
    hidden: List<AppInfo> = emptyList(),
    onInstallHidden: (AppInfo) -> Unit = {},
    moduleCountOf: (String) -> Int = { _ -> 0 },
) {
    val context = LocalContext.current
    val pendingRestarts by RestartCenter.pending.collectAsState()
    val bannerHidden by RestartCenter.bannerHidden.collectAsState()
    var showRestartList by remember { mutableStateOf(false) }
    val guardEvents by ModuleGuardStore.events.collectAsState()
    LaunchedEffect(Unit) { ModuleGuardStore.init(context) }

    Column(Modifier.fillMaxSize()) {
        PullRefreshBox(
            refreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = rememberPageScrollState(),
                contentPadding = PaddingValues(
                    top = Space.s,
                    bottom = rememberListBottomPadding(true),
                ),
            ) {
                if (pendingRestarts.isNotEmpty() && !bannerHidden) {
                    item {
                        val title = when {
                            pendingRestarts.size == 1 -> pendingRestarts.first().label + " 未重启"
                            pendingRestarts.size == 2 -> pendingRestarts.joinToString("、") { it.label } + " 未重启"
                            else -> pendingRestarts.take(2).joinToString("、") { it.label } + " 等 " + pendingRestarts.size + " 个应用未重启"
                        }
                        val subtitle = if (pendingRestarts.size == 1) {
                            pendingRestarts.first().reason
                        } else {
                            ""
                        }
                        XpBanner(
                            icon = Icons.Rounded.Refresh,
                            title = title,
                            subtitle = subtitle,
                            onClick = {
                                if (pendingRestarts.size > 1) {
                                    showRestartList = true
                                } else {
                                    RestartCenter.restartNow(
                                        context,
                                        pendingRestarts.first().packageName,
                                        pendingRestarts.first().userId,
                                    )
                                }
                            },
                            modifier = Modifier
                                .padding(horizontal = PagePad.gutter)
                                .padding(bottom = Space.m),
                            primaryActionLabel = if (pendingRestarts.size > 1) "全部重启" else "重启",
                            onPrimaryAction = {
                                if (pendingRestarts.size == 1) {
                                    RestartCenter.restartNow(
                                        context,
                                        pendingRestarts.first().packageName,
                                        pendingRestarts.first().userId,
                                    )
                                } else {
                                    RestartCenter.restartAll(context)
                                }
                            },
                            onDismiss = { RestartCenter.hideBanner() },
                        )
                    }
                }
                if (guardEvents.isNotEmpty()) {
                    item {
                        val first = guardEvents.first()
                        val title = if (guardEvents.size == 1) {
                            "「${first.appLabel}」因模块「${first.moduleLabel}」频繁闪退"
                        } else {
                            "「${first.appLabel}」等 ${guardEvents.size} 个应用因模块频繁闪退"
                        }
                        val writeFailed = guardEvents.any { !it.scopeWritten }
                        val subtitle = if (writeFailed) "作用域文件写入失败" else "已自动移除异常模块"
                        XpBanner(
                            icon = Icons.Rounded.Warning,
                            title = title,
                            subtitle = subtitle,
                            onClick = { onOpenGuardLogs(first.appPackage, first.modulePackage) },
                            modifier = Modifier
                                .padding(horizontal = PagePad.gutter)
                                .padding(bottom = Space.m),
                            accent = MiuixTheme.colorScheme.error,
                            accentContainer = MiuixTheme.colorScheme.errorContainer,
                            primaryActionLabel = "查看日志",
                            onPrimaryAction = { onOpenGuardLogs(first.appPackage, first.modulePackage) },
                            secondaryActionLabel = "忽略全部",
                            onSecondaryAction = { ModuleGuardStore.clear(context) },
                        )
                    }
                }
                if (apps.isEmpty() && hidden.isEmpty()) {
                    item {
                        EmptyState("暂无已打包应用", icon = Icons.Rounded.Apps) {
                            XpPrimaryButton(text = "添加应用", onClick = onAdd)
                        }
                    }
                } else {
                    if (users.size > 1) {
                        item {
                            UserTabs(
                                users = users,
                                selected = viewUser,
                                onSelect = onViewUserChange,
                                modifier = Modifier.padding(horizontal = PagePad.gutter),
                            )
                        }
                    }
                    item {
                        GroupHeader("已打包 ${apps.size} 个应用 · ${UserDirectory.labelOf(viewUser)}")
                    }
                    if (apps.isNotEmpty()) {
                        item {
                            MiuixCard(
                                modifier = Modifier
                                    .padding(horizontal = PagePad.gutter)
                                    .padding(bottom = Space.m),
                            ) {
                                apps.forEach { app ->
                                    AppEntry(
                                        app = app,
                                        moduleCount = moduleCountOf(app.packageName),
                                        onOpen = onOpen,
                                        onOpenLogs = { onOpenGuardLogs(app.packageName, "") },
                                    )
                                }
                            }
                        }
                    }
                    if (hidden.isNotEmpty()) {
                        item { GroupHeader("未在此用户安装 ${hidden.size} 个") }
                        item {
                            MiuixCard(
                                modifier = Modifier
                                    .padding(horizontal = PagePad.gutter)
                                    .padding(bottom = Space.m),
                            ) {
                                hidden.forEach { app ->
                                    HiddenAppEntry(app, onInstallHidden)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showRestartList) {
            XPatchDialog(
                onDismiss = { showRestartList = false },
                title = "待重启应用",
                actions = listOf(
                    DialogAction("关闭") { showRestartList = false },
                    DialogAction("全部重启") {
                        RestartCenter.restartAll(context)
                        showRestartList = false
                    },
                ),
            ) {
                RestartListRows(pendingRestarts) { request ->
                    RestartCenter.restartNow(context, request.packageName, request.userId)
                }
            }
        }
    }
}

@Composable
private fun HiddenAppEntry(app: AppInfo, onInstall: (AppInfo) -> Unit) {
    EntryRow(
        icon = app.icon,
        title = app.label,
        subtitle = app.packageName,
        trailing = {
            XpCompactButton(
                text = "安装",
                onClick = { onInstall(app) },
            )
        },
    )
}

@Composable
internal fun ShellSettingsRows(
    status: io.xpatch.data.ShellStatus,
    onRequest: () -> Unit,
    onRecheck: () -> Unit,
) {
    SettingItem(
        title = "Shizuku 服务",
        value = when (status) {
            io.xpatch.data.ShellStatus.READY -> "可用"
            io.xpatch.data.ShellStatus.NO_PERMISSION -> "未授权"
            io.xpatch.data.ShellStatus.NOT_RUNNING -> "未启动"
            io.xpatch.data.ShellStatus.NOT_INSTALLED -> "不可用"
        },
        arrow = true,
        onClick = when (status) {
            io.xpatch.data.ShellStatus.READY,
            io.xpatch.data.ShellStatus.NO_PERMISSION -> onRecheck
            else -> onRequest
        },
    )
}

@Composable
private fun AppEntry(
    app: AppInfo,
    moduleCount: Int,
    onOpen: (AppInfo) -> Unit,
    onOpenLogs: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val showMessage = rememberShowMessage()
    var menuOpen by remember { mutableStateOf(false) }

    val versionLine = if (app.versionCode > 0) {
        "${app.versionName} (${app.versionCode}) · $moduleCount 个模块"
    } else {
        "${app.versionName} · $moduleCount 个模块"
    }

    Box {
        EntryRow(
            icon = app.icon,
            title = app.label,
            subtitle = versionLine,
            caption = app.packageName,
            captionMaxLines = Int.MAX_VALUE,
            badge = {
                Spacer(Modifier.width(Space.s))
                XpTag(
                    text = "${app.hookCore ?: "未知"} · v${app.runtimeVersion}",
                    color = MiuixTheme.colorScheme.onPrimaryContainer,
                    container = MiuixTheme.colorScheme.primaryContainer.copy(alpha = Alpha.containerSoft),
                )
            },
            onClick = { onOpen(app) },
            onLongClick = { menuOpen = true },
        )
        WindowListPopup(
            show = menuOpen,
            onDismissRequest = { menuOpen = false },
        ) {
            ListPopupColumn {
                val options = listOf("模块与详情", "查看运行日志", "复制包名")
                options.forEachIndexed { index, label ->
                    DropdownImpl(
                        text = label,
                        optionSize = options.size,
                        isSelected = false,
                        index = index,
                        onSelectedIndexChange = {
                            menuOpen = false
                            when (index) {
                                0 -> onOpen(app)
                                1 -> onOpenLogs()
                                2 -> {
                                    scope.launch {
                                        clipboard.setClipEntry(
                                            ClipEntry(ClipData.newPlainText("XPatch", app.packageName)),
                                        )
                                    }
                                    showMessage("已复制 " + app.packageName)
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}
