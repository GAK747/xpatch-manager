package io.xpatch.ui.screens

import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import io.xpatch.BuildConfig
import io.xpatch.data.DownloadCenter
import io.xpatch.data.SettingsStore
import io.xpatch.data.UpdateChecker
import io.xpatch.patch.InstallHelper
import io.xpatch.ui.components.AppIcon
import io.xpatch.ui.components.DialogAction
import io.xpatch.ui.components.MarkdownView
import io.xpatch.ui.components.SettingGroup
import io.xpatch.ui.components.SettingItem
import io.xpatch.ui.components.SettingSwitchItem
import io.xpatch.ui.components.XPatchDialog
import io.xpatch.ui.components.XpTag
import io.xpatch.ui.components.rememberMarkdownBlocks
import io.xpatch.ui.format.readableSize
import io.xpatch.ui.theme.Alpha
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.adaptiveDialogListHeight
import io.xpatch.ui.util.rememberListBottomPadding
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AboutScreen(
    onOpenDisclaimer: () -> Unit,
    onOpenAcknowledgements: () -> Unit,
    onOpenReleases: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val settingsStore = remember { SettingsStore(context) }
    var receiveBeta by remember { mutableStateOf(settingsStore.load().receiveBeta) }
    var checking by remember { mutableStateOf(false) }
    var updateState by remember { mutableStateOf<UpdateChecker.CheckResult?>(null) }
    var downloadTaskId by remember { mutableStateOf<Long?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var showBetaConfirm by remember { mutableStateOf(false) }
    val downloadTasks by DownloadCenter.tasks.collectAsState()
    val downloadTask = downloadTaskId?.let { downloadTasks[it] }
    val downloading = downloadTask != null && !downloadTask.done && downloadTask.failed == null
    val downloadPercent = downloadTask?.percent ?: 0

    val appIcon = remember {
        runCatching { context.packageManager.getApplicationIcon(context.packageName) }.getOrNull()
    }
    val status = updateShortStatus(checking, updateState)

    fun applyReceiveBeta(enabled: Boolean) {
        receiveBeta = enabled
        settingsStore.setReceiveBeta(enabled)
        updateState = null
    }

    fun checkUpdate() {
        if (checking || downloading) return
        checking = true
        updateState = null
        scope.launch {
            val result = runCatching {
                withTimeoutOrNull(25_000) { UpdateChecker.check(context, force = true) }
            }.getOrNull()
            checking = false
            updateState = result ?: UpdateChecker.CheckResult.Failed("检查超时")
            if (result is UpdateChecker.CheckResult.UpToDate) {
                Toast.makeText(context, "已是最新版本", Toast.LENGTH_SHORT).show()
            } else if (result is UpdateChecker.CheckResult.Failed) {
                Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun startDownload(release: UpdateChecker.ReleaseInfo) {
        if (downloading) return
        if (!InstallHelper.canInstall(context)) {
            Toast.makeText(context, "请先授予「安装未知应用」权限", Toast.LENGTH_SHORT).show()
            InstallHelper.openInstallPermission(context)
            return
        }
        downloadTaskId = DownloadCenter.startUpdate(context, release)
        Toast.makeText(context, "已开始后台下载", Toast.LENGTH_SHORT).show()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = Space.s,
            bottom = rememberListBottomPadding(false),
        ),
    ) {
        item { AboutHeader(appIcon) }
        item {
            SettingGroup("版本") {
                SettingItem(
                    title = "检查更新",
                    value = status,
                    arrow = !checking,
                    onClick = { checkUpdate() },
                )
                SettingItem(
                    title = "更新日志",
                    arrow = true,
                    onClick = onOpenReleases,
                )
                SettingSwitchItem(
                    title = "接收测试版更新",
                    checked = receiveBeta,
                    onCheckedChange = { enabled ->
                        if (enabled && !receiveBeta) {
                            showBetaConfirm = true
                        } else {
                            applyReceiveBeta(enabled)
                        }
                    },
                )
                (updateState as? UpdateChecker.CheckResult.Available)?.let { available ->
                    SettingItem(
                        title = "下载并安装 v" + available.release.version,
                        subtitle = if (downloading) {
                            "正在下载 " + downloadPercent + "%"
                        } else {
                            readableSize(available.release.apkSize) + " · GitHub Releases"
                        },
                        arrow = !downloading,
                        onClick = { startDownload(available.release) },
                    )
                }
            }
        }
        item {
            SettingGroup("更多") {
                SettingItem(
                    "免责声明",
                    arrow = true,
                    onClick = { onOpenDisclaimer() },
                )
                SettingItem(
                    "项目主页",
                    "github.com/xunyyds/xpatch-manager",
                    arrow = true,
                    onClick = { runCatching { uriHandler.openUri(UpdateChecker.REPO_URL) } },
                )
                SettingItem(
                    "特别鸣谢",
                    "致谢项目",
                    arrow = true,
                    onClick = { onOpenAcknowledgements() },
                )
                SettingItem(
                    "开源许可",
                    "GPL-3.0 与第三方许可",
                    arrow = true,
                    onClick = { runCatching { uriHandler.openUri(UpdateChecker.REPO_URL + "/blob/main/LICENSE") } },
                )
            }
        }
        item {
            SettingGroup {
                SettingItem(
                    "用户交流群",
                    "卡拉彼丘交流群",
                    arrow = true,
                    onClick = { runCatching { uriHandler.openUri("https://qm.qq.com/q/fLiqpUojq8") } },
                )
                SettingItem(
                    "反馈邮箱",
                    DisclaimerData.CONTACT,
                    arrow = true,
                    onClick = { runCatching { uriHandler.openUri("mailto:" + DisclaimerData.CONTACT) } },
                )
            }
        }
    }

    val available = updateState as? UpdateChecker.CheckResult.Available
    if (available != null && !downloading && updateError == null) {
        XPatchDialog(
            onDismiss = { updateState = null },
            title = "发现新版本 v" + available.release.version,
            actions = listOf(
                DialogAction("稍后", onClick = { updateState = null }),
                DialogAction("下载安装") { startDownload(available.release) },
            ),
        ) {
            Text(
                "当前 v" + BuildConfig.VERSION_NAME + " → 最新 v" + available.release.version,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.SemiBold,
            )
            if (available.release.notes.isNotBlank()) {
                Spacer(Modifier.height(Space.s))
                val blocks = rememberMarkdownBlocks(available.release.notes)
                if (blocks.isNotEmpty()) {
                    Column(
                        Modifier
                            .heightIn(max = adaptiveDialogListHeight())
                            .verticalScroll(rememberScrollState()),
                    ) {
                        MarkdownView(blocks = blocks)
                    }
                }
            }
        }
    }

    updateError?.let { message ->
        XPatchDialog(
            onDismiss = { updateError = null },
            title = "更新失败",
            actions = listOf(DialogAction("知道了", onClick = { updateError = null })),
        ) {
            Text(message, style = MiuixTheme.textStyles.body2)
        }
    }

    if (showBetaConfirm) {
        XPatchDialog(
            onDismiss = { showBetaConfirm = false },
            title = "接收测试版更新",
            actions = listOf(
                DialogAction("取消", onClick = { showBetaConfirm = false }),
                DialogAction("启用") {
                    showBetaConfirm = false
                    applyReceiveBeta(true)
                },
            ),
        ) {
            Text("测试版可能存在不稳定问题。", style = MiuixTheme.textStyles.body2)
        }
    }
}

private fun updateShortStatus(
    checking: Boolean,
    state: UpdateChecker.CheckResult?,
): String? = when {
    checking -> "检查中"
    state is UpdateChecker.CheckResult.Available -> "v" + state.release.version
    state is UpdateChecker.CheckResult.UpToDate -> "已是最新"
    state is UpdateChecker.CheckResult.Failed -> "失败"
    else -> null
}

@Composable
private fun AboutHeader(appIcon: Drawable?) {
    val primary = MiuixTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Space.m),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(appIcon, size = RowMetrics.iconHero.value.toInt())
        Spacer(Modifier.height(Space.l))
        Text(
            "XPatch",
            style = MiuixTheme.textStyles.headline1,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(Space.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            AboutPill("v" + BuildConfig.VERSION_NAME, primary)
            AboutPill("GPL-3.0", primary)
        }
    }
}

@Composable
private fun AboutPill(text: String, color: Color) {
    XpTag(
        text = text,
        color = color,
        container = color.copy(alpha = Alpha.subtleSurface),
    )
}
