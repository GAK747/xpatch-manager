package io.xpatch.ui.screens

import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.xpatch.data.ModuleApiStore
import io.xpatch.data.UserDirectory
import io.xpatch.data.XpUser
import io.xpatch.model.AppInfo
import io.xpatch.model.ModuleInfo
import io.xpatch.ui.components.AppIcon
import io.xpatch.ui.components.EmptyState
import io.xpatch.ui.components.GroupHeader
import io.xpatch.ui.components.JellySwitch
import io.xpatch.ui.components.SearchField
import io.xpatch.ui.components.SortMenu
import io.xpatch.ui.components.SortOption
import io.xpatch.ui.components.SwitchableEntryRow
import io.xpatch.ui.components.UserTabs
import io.xpatch.ui.components.XpChip
import io.xpatch.ui.components.XpTag
import io.xpatch.ui.theme.Alpha
import io.xpatch.ui.theme.ControlHeight
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.xpShape
import io.xpatch.ui.util.rememberShowMessage
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowListPopup

@Composable
internal fun ModuleScopeScreen(
    module: ModuleInfo,
    apps: List<AppInfo>,
    scopeOf: () -> Set<String>,
    onToggle: (AppInfo, Boolean) -> Unit,
    users: List<XpUser> = emptyList(),
    viewUser: Int = 0,
    onViewUserChange: (Int) -> Unit = {},
) {
    val scope = scopeOf()
    val selectedCount = apps.count { it.packageName in scope }
    val ordered = remember(apps, module.recommendedApps) {
        apps.sortedWith(
            compareByDescending<AppInfo> { it.packageName in module.recommendedApps }
                .thenBy { it.label },
        )
    }
    LazyColumn(contentPadding = PaddingValues(top = Space.s, bottom = Space.xl)) {
        item {
            ModuleHeader(
                module = module,
                metaLine = moduleMetaLine(
                    "v" + module.versionName,
                    "API " + module.apiLevel,
                    "已选择 $selectedCount 个应用",
                ),
            )
        }
        item { GroupHeader("应用") }
        if (users.size > 1) {
            item {
                UserTabs(
                    users = users,
                    selected = viewUser,
                    onSelect = onViewUserChange,
                    modifier = Modifier
                        .padding(horizontal = PagePad.gutter)
                        .padding(bottom = Space.m),
                )
            }
        }
        if (apps.isEmpty()) {
            item { EmptyState("暂无已打包应用") }
        } else {
            item {
                MiuixCard(
                    modifier = Modifier
                        .padding(horizontal = PagePad.gutter)
                        .padding(bottom = Space.m),
                ) {
                    ordered.forEach { app ->
                        ScopeAppRow(
                            app = app,
                            checked = app.packageName in scope,
                            onToggle = onToggle,
                        )
                    }
                }
            }
        }
        item { ModuleInfoCard(module) }
        if (module.description.isNotBlank()) {
            item { ModuleIntro(module) }
        }
    }
}

@Composable
private fun ScopeAppRow(
    app: AppInfo,
    checked: Boolean,
    onToggle: (AppInfo, Boolean) -> Unit,
) {
    SwitchableEntryRow(
        icon = app.icon,
        title = app.label,
        subtitle = app.packageName,
        checked = checked,
        onCheckedChange = { onToggle(app, it) },
    )
}

internal data class AppScopeMeta(val installTime: String, val apkSize: String)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppScopeScreen(
    app: AppInfo,
    meta: AppScopeMeta?,
    modules: List<ModuleInfo>,
    apiOf: (ModuleInfo) -> Int,
    onApiChange: (ModuleInfo, Int) -> Unit,
    onLaunch: () -> Unit,
    onForceStop: () -> Unit,
    onRestart: () -> Unit,
    onDexopt: () -> Unit,
    onAppInfo: () -> Unit,
    onViewLogs: () -> Unit,
    onUpdateCore: () -> Unit,
    onRestore: () -> Unit,
    inScope: (ModuleInfo) -> Boolean,
    onToggle: (ModuleInfo, Boolean) -> Unit,
    onOpenModule: (ModuleInfo) -> Unit,
    listState: LazyListState,
    query: String,
    onQueryChange: (String) -> Unit,
    sort: Int,
    onSortChange: (Int) -> Unit,
    reversed: Boolean,
    onReversedChange: (Boolean) -> Unit,
    users: List<XpUser> = emptyList(),
    viewUser: Int = 0,
    scopeReady: Boolean = true,
    dexoptBlockReason: String? = null,
) {
    val background = MiuixTheme.colorScheme.background
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val showMessage = rememberShowMessage()
    val sortOptions = remember {
        listOf(
            SortOption("0", "默认"),
            SortOption("1", "名称"),
            SortOption("2", "首字母"),
        )
    }
    val collator = remember { Collator.getInstance(Locale.CHINA) }
    val enabledFlags = modules.associate { it.packageName to inScope(it) }
    val recommendedFlags = modules.associate { it.packageName to (app.packageName in it.recommendedApps) }

    val modulePackages = remember(modules) { modules.map { it.packageName }.toSet() }
    val settledState = remember(app.packageName, viewUser, modulePackages) { mutableStateOf(enabledFlags) }
    val settlingPackages = remember(app.packageName, modulePackages) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    var pendingPackage by remember { mutableStateOf<String?>(null) }
    var scopeFilter by remember { mutableIntStateOf(0) }
    var detailsExpanded by remember { mutableStateOf(false) }
    val settledEnabled = settledState.value

    val onModuleToggle: (ModuleInfo, Boolean) -> Unit = { module, enabled ->
        settlingPackages[module.packageName] = enabled
        onToggle(module, enabled)
    }
    val onSwitchSettled: (String) -> Unit = { pkg ->
        pendingPackage = pkg
    }
    LaunchedEffect(enabledFlags) {
        settledState.value = enabledFlags.mapValues { (pkg, enabled) ->
            if (pkg in settlingPackages) settledState.value[pkg] ?: enabled else enabled
        }
    }
    LaunchedEffect(pendingPackage) {
        val pkg = pendingPackage ?: return@LaunchedEffect
        pendingPackage = null
        settlingPackages.remove(pkg)
        if (settledState.value[pkg] == enabledFlags[pkg]) return@LaunchedEffect
        settledState.value = settledState.value + (pkg to (enabledFlags[pkg] == true))
    }

    val listed = modules
        .filter { module ->
            query.isBlank() ||
                module.label.contains(query, ignoreCase = true) ||
                module.packageName.contains(query, ignoreCase = true)
        }
        .filter { module ->
            when (scopeFilter) {
                1 -> settledEnabled[module.packageName] == true
                2 -> recommendedFlags[module.packageName] == true
                else -> true
            }
        }
        .let { source ->
            when (sort) {
                1 -> source.sortedBy { it.label.lowercase() }
                2 -> source.sortedWith(compareBy(collator) { it.label })
                else -> source
            }
        }
        .let { if (reversed) it.asReversed() else it }
        .sortedWith(
            compareByDescending<ModuleInfo> { settledEnabled[it.packageName] == true }
                .thenByDescending { recommendedFlags[it.packageName] == true },
        )

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = Space.s, bottom = Space.xl),
    ) {
        item(key = "app-overview") {
            MiuixCard(
                modifier = Modifier
                    .padding(horizontal = PagePad.gutter)
                    .padding(bottom = Space.m),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PagePad.content, vertical = Space.m),
                    verticalAlignment = Alignment.Top,
                ) {
                    AppIcon(app.icon, size = RowMetrics.iconLargeInt)
                    Spacer(Modifier.width(Space.m))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                app.label,
                                style = MiuixTheme.textStyles.title3,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(Space.s))
                            XpTag(
                                text = runtimeLabel(app),
                                color = MiuixTheme.colorScheme.onPrimaryContainer,
                                container = MiuixTheme.colorScheme.primaryContainer.copy(alpha = Alpha.containerSoft),
                            )
                        }
                        Spacer(Modifier.height(Space.xxs))
                        Text(
                            app.versionName.ifBlank { "未声明" } + " (${app.versionCode})" +
                                if (meta?.apkSize != null) " · ${meta.apkSize}" else "",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(Space.xxs))
                        Text(
                            app.packageName,
                            style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.clickable {
                                scope.launch {
                                    clipboard.setClipEntry(
                                        ClipEntry(ClipData.newPlainText("XPatch", app.packageName)),
                                    )
                                }
                                showMessage("已复制 " + app.packageName)
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PagePad.content)
                        .padding(bottom = Space.s),
                    horizontalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    QuickActionTile(
                        icon = Icons.Rounded.PlayArrow,
                        label = "启动",
                        onClick = onLaunch,
                        modifier = Modifier.weight(1f),
                    )
                    QuickActionTile(
                        icon = Icons.Rounded.Stop,
                        label = "停止",
                        onClick = onForceStop,
                        modifier = Modifier.weight(1f),
                    )
                    QuickActionTile(
                        icon = Icons.Rounded.Refresh,
                        label = "重启",
                        onClick = onRestart,
                        modifier = Modifier.weight(1f),
                    )
                    QuickActionTile(
                        icon = Icons.Rounded.BugReport,
                        label = "日志",
                        onClick = onViewLogs,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = RowMetrics.compact)
                        .clickable { detailsExpanded = !detailsExpanded }
                        .padding(horizontal = PagePad.content, vertical = Space.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "应用详情与维护 · ${app.enabledModules} 个模块生效",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = if (detailsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (detailsExpanded) "收起" else "展开",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(IconSize.medium),
                    )
                }

                AnimatedVisibility(visible = detailsExpanded) {
                    Column(Modifier.fillMaxWidth()) {
                        DetailRow("版本号", app.versionName.ifBlank { "未声明" } + "(${app.versionCode})")
                        DetailRow("安装时间", meta?.installTime ?: "未知")
                        DetailRow("大小", meta?.apkSize ?: "未知")
                        DetailRow("内核", runtimeLabel(app))
                        DetailRow("模块", "${app.enabledModules} 个生效")
                        if (users.size > 1) {
                            DetailRow("用户", UserDirectory.labelOf(viewUser))
                        }
                        if (app.apkPath.isNotBlank()) {
                            DetailRow("安装路径", app.apkPath)
                        }
                        Spacer(Modifier.height(Space.s))
                        ActionRow("优化启动速度", onDexopt, dexoptBlockReason, enabled = dexoptBlockReason == null)
                        ActionRow("应用信息", onAppInfo)
                        ActionRow("更新内核", onUpdateCore)
                        ActionRow("还原应用", onRestore)
                    }
                }
            }
        }

        stickyHeader(key = "modules-header") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(background)
                    .padding(bottom = Space.xs),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(end = PagePad.gutter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        SearchField(
                            query, onQueryChange, "搜索模块 / 包名",
                            outsidePadding = PaddingValues(horizontal = PagePad.gutter),
                        )
                    }
                    SortMenu(
                        options = sortOptions,
                        selectedId = sort.toString(),
                        reversed = reversed,
                        onSelect = { onSortChange(it.toInt()) },
                        onReverse = { onReversedChange(!reversed) },
                        trigger = { open ->
                            IconButton(
                                onClick = open,
                                backgroundColor = MiuixTheme.colorScheme.surfaceContainerHighest,
                                cornerRadius = Radius.control,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = "排序",
                                    modifier = Modifier.size(IconSize.medium),
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            }
                        },
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(end = PagePad.content),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        GroupHeader(
                            if (query.isNotBlank() || scopeFilter != 0) {
                                "${listed.size} 个匹配模块"
                            } else {
                                "全部模块 ${listed.size} 个"
                            },
                        )
                    }
                    Text(
                        sortOptions[sort].label + if (reversed) " ↓" else " ↑",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                ScopeFilterRow(
                    selected = scopeFilter,
                    total = modules.size,
                    enabled = if (scopeReady) settledEnabled.count { it.value } else 0,
                    recommended = recommendedFlags.count { it.value },
                    onSelect = { scopeFilter = it },
                )
            }
        }

        if (modules.isEmpty()) {
            item { EmptyState("暂无已安装模块", icon = Icons.Rounded.Extension) }
        } else if (listed.isEmpty()) {
            item { EmptyState("无匹配模块", icon = Icons.Rounded.Extension) }
        } else if (sort == 2) {
            val groups = listed.groupBy { letterOf(it.label) }
                .toList()
                .sortedWith(compareBy({ if (it.first == "#") 1 else 0 }, { it.first }))
                .let { if (reversed) it.reversed() else it }
            groups.forEach { (letter, group) ->
                stickyHeader(key = "letter-$letter") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(background),
                    ) {
                        GroupHeader(letter)
                    }
                }
                item(key = "card-$letter") {
                    MiuixCard(
                        modifier = Modifier
                            .padding(horizontal = PagePad.gutter)
                            .padding(bottom = Space.m),
                    ) {
                        group.forEach { module ->
                            ScopeModuleRow(
                                module = module,
                                checked = inScope(module),
                                recommended = recommendedFlags[module.packageName] == true,
                                api = apiOf(module) to { api -> onApiChange(module, api) },
                                onOpen = { onOpenModule(module) },
                                onSwitchSettled = { onSwitchSettled(module.packageName) },
                                onToggle = { onModuleToggle(module, it) },
                            )
                        }
                    }
                }
            }
        } else {
            item {
                MiuixCard(
                    modifier = Modifier
                        .padding(horizontal = PagePad.gutter)
                        .padding(bottom = Space.m),
                ) {
                    listed.forEach { module ->
                        ScopeModuleRow(
                            module = module,
                            checked = inScope(module),
                            recommended = recommendedFlags[module.packageName] == true,
                            api = apiOf(module) to { api -> onApiChange(module, api) },
                            onOpen = { onOpenModule(module) },
                            onSwitchSettled = { onSwitchSettled(module.packageName) },
                            onToggle = { onModuleToggle(module, it) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(xpShape(Radius.control))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(vertical = Space.s),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MiuixTheme.colorScheme.primary,
            modifier = Modifier.size(IconSize.medium),
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun ScopeModuleRow(
    module: ModuleInfo,
    checked: Boolean,
    recommended: Boolean,
    api: Pair<Int, (Int) -> Unit>,
    onOpen: () -> Unit,
    onSwitchSettled: () -> Unit = {},
    onToggle: (Boolean) -> Unit,
) {
    val levels = ModuleApiStore.supportedLevels(module.availableApiLevels)
    val selectedApi = ModuleApiStore.resolveApi(api.first, module.availableApiLevels, module.autoApiLevel)
    var apiMenuOpen by remember(module.packageName) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = RowMetrics.twoLine)
            .clickable { onOpen() }
            .padding(horizontal = PagePad.content, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(module.icon, size = RowMetrics.iconInt)
        Spacer(Modifier.width(Space.l))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    module.label,
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (recommended) {
                    Spacer(Modifier.width(Space.s))
                    XpTag(
                        text = "推荐",
                        color = MiuixTheme.colorScheme.onTertiaryContainer,
                        container = MiuixTheme.colorScheme.tertiaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(Space.xxs))
            Text(
                buildString {
                    append(module.packageName)
                    if (module.versionName.isNotBlank()) {
                        append(" · ")
                        append(module.versionName)
                    }
                },
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (levels.isEmpty()) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    "API 未识别",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = Space.s, vertical = Space.s),
                )
            } else {
                Spacer(Modifier.height(Space.s))
                Box {
                    Row(
                        modifier = Modifier
                            .height(ControlHeight.tag)
                            .clip(xpShape(Radius.tag))
                            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                            .clickable { apiMenuOpen = true }
                            .padding(horizontal = Space.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "API $selectedApi",
                            style = MiuixTheme.textStyles.footnote2,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(Space.xxs))
                        Icon(
                            Icons.Rounded.ExpandMore,
                            contentDescription = "选择 API",
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(IconSize.small),
                        )
                    }
                    WindowListPopup(
                        show = apiMenuOpen,
                        onDismissRequest = { apiMenuOpen = false },
                    ) {
                        ListPopupColumn {
                            levels.forEachIndexed { index, level ->
                                DropdownImpl(
                                    text = if (level == levels.firstOrNull()) {
                                        "API $level · 最高"
                                    } else {
                                        "API $level"
                                    },
                                    optionSize = levels.size,
                                    isSelected = level == selectedApi,
                                    index = index,
                                    onSelectedIndexChange = {
                                        apiMenuOpen = false
                                        api.second(level)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(Space.m))
        JellySwitch(
            checked = checked,
            onCheckedChange = onToggle,
            onSettled = onSwitchSettled,
        )
    }
}

private const val LATEST_RUNTIME_VERSION = 43

internal fun runtimeLabel(app: AppInfo): String {
    if (app.runtimeVersion <= 0) return "未打包"
    val core = app.hookCore ?: "未知"
    val version = "v" + app.runtimeVersion
    return if (app.runtimeVersion < LATEST_RUNTIME_VERSION) "$core $version（旧）" else "$core $version"
}

@Composable
internal fun DetailRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePad.content, vertical = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.m),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = MiuixTheme.textStyles.footnote1,
            modifier = Modifier.weight(2f),
        )
    }
}

@Composable
internal fun ActionRow(
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    ArrowPreference(
        title = title,
        summary = subtitle,
        onClick = if (enabled) onClick else null,
        enabled = enabled,
    )
}

@Composable
private fun ScopeFilterRow(
    selected: Int,
    total: Int,
    enabled: Int,
    recommended: Int,
    onSelect: (Int) -> Unit,
) {
    val labels = listOf("全部 $total", "已启用 $enabled", "推荐 $recommended")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePad.gutter, vertical = Space.xs),
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        labels.forEachIndexed { index, label ->
            val on = index == selected
            val recommendedChip = index == 2
            XpChip(
                text = label,
                selected = on,
                onClick = { onSelect(index) },
                selectedContainer = if (recommendedChip) {
                    MiuixTheme.colorScheme.surfaceContainerHighest
                } else {
                    MiuixTheme.colorScheme.primary
                },
                selectedContent = if (recommendedChip) {
                    MiuixTheme.colorScheme.onSurface
                } else {
                    MiuixTheme.colorScheme.onPrimary
                },
                textStyle = MiuixTheme.textStyles.footnote1,
            )
        }
    }
}
