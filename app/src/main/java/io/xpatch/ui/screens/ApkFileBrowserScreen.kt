package io.xpatch.ui.screens

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.xpatch.data.ApkFileCatalog
import io.xpatch.data.PermissionCenter
import io.xpatch.ui.components.BusyRow
import io.xpatch.ui.components.EmptyState
import io.xpatch.ui.components.GroupHeader
import io.xpatch.ui.components.SearchField
import io.xpatch.ui.components.XpBanner
import io.xpatch.ui.components.XpChip
import io.xpatch.ui.components.XpCompactButton
import io.xpatch.ui.format.formatDateTime
import io.xpatch.ui.format.readableSize
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.xpShape
import io.xpatch.ui.util.rememberListBottomPadding
import java.io.File
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ApkFileBrowserScreen(
    onPick: (File) -> Unit,
) {
    val context = LocalContext.current
    val defaultDir = remember { ApkFileCatalog.startDir(context) }

    var current by remember { mutableStateOf(defaultDir) }
    var bookmarks by remember { mutableStateOf(loadBookmarks(context)) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var granted by remember { mutableStateOf(ApkFileCatalog.storageGranted(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        granted = ApkFileCatalog.storageGranted(context)
        reload++
    }
    val requestStorageAccess: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            PermissionCenter.openSettingsPage(context, PermissionCenter.Id.ALL_FILES) { message ->
                if (message != null) {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            permissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = ApkFileCatalog.storageGranted(context)
                reload++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val listing by produceState<ApkFileCatalog.Listing?>(initialValue = null, current, reload) {
        value = null
        value = ApkFileCatalog.list(current)
    }

    val snapshot = listing
    val keyword = query.trim()

    Column(Modifier.fillMaxSize()) {
        PathCard(
            path = ApkFileCatalog.displayPath(current),
            canGoUp = current.parentFile != null,
            bookmarked = bookmarks.any { it.absolutePath == current.absolutePath },
            onToggleBookmark = {
                val path = current.absolutePath
                bookmarks = if (bookmarks.any { it.absolutePath == path }) {
                    bookmarks.filterNot { it.absolutePath == path }
                } else {
                    bookmarks + current
                }
                saveBookmarks(context, bookmarks)
            },
            onUp = { current.parentFile?.let { current = it } },
            onRefresh = {
                granted = ApkFileCatalog.storageGranted(context)
                reload++
            },
        )

        if (bookmarks.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = PagePad.gutter, vertical = Space.xs),
                horizontalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                bookmarks.forEach { dir ->
                    XpChip(
                        text = bookmarkLabel(dir),
                        selected = current.absolutePath == dir.absolutePath,
                        onClick = { current = dir },
                        selectedContainer = MiuixTheme.colorScheme.tertiaryContainer,
                        selectedContent = MiuixTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }

        SearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索目录中的 APK",
        )

        if (!granted) {
            XpBanner(
                icon = Icons.Rounded.Key,
                title = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    "缺少「所有文件访问」"
                } else {
                    "缺少存储权限"
                },
                subtitle = "授权后可浏览内部存储目录",
                onClick = requestStorageAccess,
                modifier = Modifier
                    .padding(horizontal = PagePad.gutter)
                    .padding(top = Space.xs, bottom = Space.s),
                accent = MiuixTheme.colorScheme.onSecondaryContainer,
                accentContainer = MiuixTheme.colorScheme.secondaryContainer,
                primaryActionLabel = "去授权",
                onPrimaryAction = requestStorageAccess,
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = rememberListBottomPadding(false)),
        ) {
            val data = snapshot
            if (data == null) {
                item { BusyRow("正在读取目录…") }
                return@LazyColumn
            }

            if (!data.readable) {
                item {
                    EmptyState("无法读取该目录", icon = Icons.Rounded.Folder) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                            XpCompactButton(text = "去授权", onClick = requestStorageAccess)
                            XpCompactButton(
                                text = "默认目录",
                                onClick = { current = defaultDir },
                                container = MiuixTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                return@LazyColumn
            }

            val dirs = data.dirs.filter {
                keyword.isEmpty() || it.file.name.contains(keyword, ignoreCase = true)
            }
            val apks = data.apks.filter {
                keyword.isEmpty() || it.file.name.contains(keyword, ignoreCase = true)
            }

            if (dirs.isNotEmpty()) {
                item { GroupHeader("文件夹") }
                item {
                    MiuixCard(
                        modifier = Modifier
                            .padding(horizontal = PagePad.gutter)
                            .padding(bottom = Space.m),
                    ) {
                        dirs.forEach { entry ->
                            BrowserRow(
                                title = entry.file.name,
                                subtitle = "文件夹",
                                isDir = true,
                                onClick = { current = entry.file },
                            )
                        }
                    }
                }
            }

            if (apks.isNotEmpty()) {
                item { GroupHeader("APK 文件") }
                item {
                    MiuixCard(
                        modifier = Modifier
                            .padding(horizontal = PagePad.gutter)
                            .padding(bottom = Space.m),
                    ) {
                        apks.forEach { entry ->
                            BrowserRow(
                                title = entry.file.name,
                                subtitle = readableSize(entry.size),
                                caption = if (entry.modified > 0L) formatDateTime(entry.modified) else null,
                                isDir = false,
                                onClick = { onPick(entry.file) },
                            )
                        }
                    }
                }
            }

            if (dirs.isEmpty() && apks.isEmpty()) {
                item {
                    EmptyState(
                        text = if (keyword.isEmpty()) "无子文件夹或 APK 文件" else "无匹配「$keyword」的文件",
                        icon = Icons.Rounded.Folder,
                    )
                }
            }
        }
    }
}

@Composable
private fun PathCard(
    path: String,
    canGoUp: Boolean,
    bookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    onUp: () -> Unit,
    onRefresh: () -> Unit,
) {
    MiuixCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePad.gutter)
            .padding(top = Space.s, bottom = Space.xs),
    ) {
        Row(
            Modifier.padding(start = PagePad.content, end = Space.xs, top = Space.s, bottom = Space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "当前目录",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(Space.xxs))
                Text(
                    path,
                    style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.width(Space.s))
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    if (bookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = if (bookmarked) "取消书签" else "添加书签",
                    tint = if (bookmarked) MiuixTheme.colorScheme.primary
                    else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(IconSize.medium),
                )
            }
            if (canGoUp) {
                IconButton(onClick = onUp) {
                    Icon(
                        Icons.Rounded.ArrowUpward,
                        contentDescription = "上级目录",
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(IconSize.medium),
                    )
                }
            }
            IconButton(onClick = onRefresh) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    tint = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.size(IconSize.medium),
                )
            }
        }
    }
}

@Composable
private fun BrowserRow(
    title: String,
    subtitle: String,
    isDir: Boolean,
    caption: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = RowMetrics.singleLine)
            .clickable { onClick() }
            .padding(horizontal = PagePad.content, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(RowMetrics.icon)
                .clip(xpShape(Radius.control))
                .background(
                    if (isDir) MiuixTheme.colorScheme.surfaceContainerHigh
                    else MiuixTheme.colorScheme.primaryContainer,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (isDir) Icons.Rounded.Folder else Icons.Rounded.Android,
                contentDescription = null,
                tint = if (isDir) {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                } else {
                    MiuixTheme.colorScheme.onPrimaryContainer
                },
                modifier = Modifier.size(IconSize.medium),
            )
        }
        Spacer(Modifier.width(Space.l))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Space.xxs))
            Text(
                if (caption.isNullOrBlank()) subtitle else subtitle + " · " + caption,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isDir) {
            Spacer(Modifier.width(Space.s))
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(IconSize.medium),
            )
        }
    }
}

private const val BOOKMARK_PREFS = "xp_apk_bookmarks"
private const val BOOKMARK_KEY = "paths"

private fun loadBookmarks(context: Context): List<File> =
    context.getSharedPreferences(BOOKMARK_PREFS, Context.MODE_PRIVATE)
        .getString(BOOKMARK_KEY, "")
        .orEmpty()
        .split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { File(it) }
        .distinctBy { it.absolutePath }

private fun saveBookmarks(context: Context, bookmarks: List<File>) {
    context.getSharedPreferences(BOOKMARK_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(BOOKMARK_KEY, bookmarks.joinToString("\n") { it.absolutePath })
        .apply()
}

private fun bookmarkLabel(dir: File): String {
    @Suppress("DEPRECATION")
    val root = Environment.getExternalStorageDirectory()
    if (dir.absolutePath == root.absolutePath) return "内部存储"
    return dir.name.ifBlank { ApkFileCatalog.displayPath(dir) }
}
