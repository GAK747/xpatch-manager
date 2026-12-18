package io.xpatch.ui.screens

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.xpatch.data.ModuleGuardStore
import io.xpatch.data.RestartCenter
import io.xpatch.data.UserDirectory
import io.xpatch.data.XpUser
import io.xpatch.model.AppInfo
import io.xpatch.ui.components.AppListSkeleton
import io.xpatch.ui.components.DialogAction
import io.xpatch.ui.components.EmptyState
import io.xpatch.ui.components.EntryRow
import io.xpatch.ui.components.GroupHeader
import io.xpatch.ui.components.PullRefreshBox
import io.xpatch.ui.components.SettingItem
import io.xpatch.ui.components.SwipeableNotificationBanner
import io.xpatch.ui.components.UserTabs
import io.xpatch.ui.components.XPatchDialog
import io.xpatch.ui.components.XpCompactButton
import io.xpatch.ui.components.XpTag
import io.xpatch.ui.theme.Alpha
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.xpShape
import io.xpatch.ui.util.rememberListBottomPadding
import io.xpatch.ui.util.rememberPageScrollState
import io.xpatch.ui.util.rememberShowMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowListPopup

@Composable
internal fun HomeScreen(
    apps: List<AppInfo>,
    refreshing: Boolean,
    catalogReady: Boolean,
    onRefresh: () -> Unit,
    onOpen: (AppInfo) -> Unit,
    onOpenGuardLogs: (String, String) -> Unit,
    onReenableGuard: (ModuleGuardStore.Event) -> Unit,
    users: List<XpUser> = emptyList(),
    viewUser: Int = 0,
    onViewUserChange: (Int) -> Unit = {},
    hidden: List<AppInfo> = emptyList(),
    onInstallHidden: (AppInfo) -> Unit = {},
    moduleCountOf: (String) -> Int = { _ -> 0 },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pendingRestarts by RestartCenter.pending.collectAsState()
    val guardEvents by ModuleGuardStore.events.collectAsState()
    var restartTargetKey by remember { mutableStateOf<String?>(null) }
    var restartBusy by remember { mutableStateOf(false) }
    var guardTargetKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { ModuleGuardStore.init(context) }
    val restartTarget = pendingRestarts.firstOrNull { it.key == restartTargetKey }
    val guardTarget = guardEvents.firstOrNull { it.key == guardTargetKey }

    LaunchedEffect(restartTargetKey, restartTarget) {
        if (restartTargetKey != null && restartTarget == null) {
            restartTargetKey = null
            restartBusy = false
        }
    }
    LaunchedEffect(guardTargetKey, guardTarget) {
        if (guardTargetKey != null && guardTarget == null) guardTargetKey = null
    }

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
                pendingRestarts.forEach { request ->
                    item(key = "restart:" + request.key) {
                        SwipeableNotificationBanner(
                            icon = Icons.Rounded.Refresh,
                            title = "需要重启「" + request.label + "」",
                            subtitle = request.reason,
                            onClick = {
                                restartBusy = false
                                restartTargetKey = request.key
                            },
                            onDismiss = { RestartCenter.ignore(context, request.packageName, request.userId) },
                            modifier = Modifier
                                .padding(horizontal = PagePad.gutter)
                                .padding(bottom = Space.m),
                            secondaryActionLabel = "忽略",
                            onSecondaryAction = { RestartCenter.ignore(context, request.packageName, request.userId) },
                            primaryActionLabel = "重启",
                            onPrimaryAction = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        RestartCenter.restartNow(context, request.packageName, request.userId)
                                    }
                                }
                            },
                        )
                    }
                }
                guardEvents.forEach { event ->
                    item(key = "guard:" + event.key) {
                        SwipeableNotificationBanner(
                            icon = Icons.Rounded.Warning,
                            title = "「" + event.appLabel + "」因模块「" + event.moduleLabel + "」频繁闪退",
                            subtitle = if (event.scopeWritten) "已自动移出模块作用域" else "作用域文件写入失败",
                            onClick = { guardTargetKey = event.key },
                            onDismiss = { ModuleGuardStore.dismiss(context, event.appPackage, event.modulePackage) },
                            modifier = Modifier
                                .padding(horizontal = PagePad.gutter)
                                .padding(bottom = Space.m),
                            accent = MiuixTheme.colorScheme.error,
                            accentContainer = MiuixTheme.colorScheme.errorContainer,
                            secondaryActionLabel = "忽略",
                            onSecondaryAction = { ModuleGuardStore.dismiss(context, event.appPackage, event.modulePackage) },
                            primaryActionLabel = "重新启用",
                            onPrimaryAction = { onReenableGuard(event) },
                        )
                    }
                }
                if (apps.isEmpty() && hidden.isEmpty()) {
                    if (!catalogReady || refreshing) {
                        item { GroupHeader("请稍后") }
                        item {
                            MiuixCard(
                                modifier = Modifier
                                    .padding(horizontal = PagePad.gutter)
                                    .padding(bottom = Space.m),
                            ) {
                                AppListSkeleton()
                            }
                        }
                    } else {
                        item {
                            EmptyState("还没有打包过的应用呢", icon = Icons.Rounded.Apps)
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
    }

    if (restartTarget != null) {
        RestartDetailDialog(
            request = restartTarget,
            busy = restartBusy,
            onDismiss = { if (!restartBusy) restartTargetKey = null },
            onIgnore = {
                RestartCenter.ignore(context, restartTarget.packageName, restartTarget.userId)
                restartTargetKey = null
            },
            onRestart = {
                if (!restartBusy) {
                    restartBusy = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            RestartCenter.restartNow(context, restartTarget.packageName, restartTarget.userId)
                        }
                        restartBusy = false
                        if (ok) restartTargetKey = null
                    }
                }
            },
        )
    }

    if (guardTarget != null) {
        GuardDetailDialog(
            event = guardTarget,
            onDismiss = { guardTargetKey = null },
            onIgnore = {
                ModuleGuardStore.dismiss(context, guardTarget.appPackage, guardTarget.modulePackage)
                guardTargetKey = null
            },
            onReenable = {
                onReenableGuard(guardTarget)
                guardTargetKey = null
            },
            onOpenLogs = {
                guardTargetKey = null
                onOpenGuardLogs(guardTarget.appPackage, guardTarget.modulePackage)
            },
        )
    }
}

@Composable
private fun RestartDetailDialog(
    request: RestartCenter.Request,
    busy: Boolean,
    onDismiss: () -> Unit,
    onIgnore: () -> Unit,
    onRestart: () -> Unit,
) {
    val name = if (request.userId == UserDirectory.currentUserId()) {
        request.label
    } else {
        request.label + " · " + UserDirectory.labelOf(request.userId)
    }
    XPatchDialog(
        onDismiss = onDismiss,
        title = "需要重启「" + name + "」",
        actions = listOf(
            DialogAction("忽略", enabled = !busy, onClick = onIgnore),
            DialogAction("重启", enabled = !busy, onClick = onRestart),
        ),
        dismissible = !busy,
    ) {
        Text(
            text = request.reason,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun GuardDetailDialog(
    event: ModuleGuardStore.Event,
    onDismiss: () -> Unit,
    onIgnore: () -> Unit,
    onReenable: () -> Unit,
    onOpenLogs: () -> Unit,
) {
    val hasCrash = event.crashSignal.isNotBlank() ||
        event.crashFaultAddr.isNotBlank() ||
        event.crashTopFrame.isNotBlank() ||
        event.crashTopModule.isNotBlank()
    val reason = if (event.scopeWritten) {
        "模块「" + event.moduleLabel + "」连续 3 次导致「" + event.appLabel + "」启动崩溃，已自动移出作用域"
    } else {
        "模块「" + event.moduleLabel + "」连续 3 次导致「" + event.appLabel +
            "」启动崩溃，但作用域文件写入失败，下次启动仍可能加载该模块"
    }
    XPatchDialog(
        onDismiss = onDismiss,
        title = "「" + event.appLabel + "」频繁闪退",
        actions = listOf(
            DialogAction("忽略", onClick = onIgnore),
            DialogAction("重新启用", onClick = onReenable),
        ),
    ) {
        Text(
            text = "最后一次捕获的报错",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(Space.xs))
        if (hasCrash) {
            if (event.crashSignal.isNotBlank()) {
                Text(
                    text = event.crashSignal,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.error,
                )
            }
            if (event.crashFaultAddr.isNotBlank()) {
                Text(
                    text = "故障地址 " + event.crashFaultAddr,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (event.crashTopFrame.isNotBlank()) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    text = "#0  " + event.crashTopFrame,
                    style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(xpShape(Radius.tag))
                        .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = Space.s, vertical = Space.xs),
                )
            } else if (event.crashTopModule.isNotBlank()) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    text = "顶部帧归因 " + event.crashTopModule,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        } else {
            Text(
                text = "未捕获到崩溃记录",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Spacer(Modifier.height(Space.m))
        Text(
            text = "原因",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = reason,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Space.s))
        Text(
            text = "查看完整日志",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.primary,
            modifier = Modifier
                .clip(xpShape(Radius.tag))
                .clickable(onClick = onOpenLogs)
                .padding(vertical = Space.xs),
        )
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
