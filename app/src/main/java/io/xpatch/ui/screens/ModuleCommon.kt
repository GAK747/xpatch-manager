package io.xpatch.ui.screens

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.xpatch.model.ModuleInfo
import io.xpatch.ui.components.AppIcon
import io.xpatch.ui.components.DialogAction
import io.xpatch.ui.components.GroupHeader
import io.xpatch.ui.components.XPatchDialog
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.xpShape
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun moduleTypeText(module: ModuleInfo): String = when {
    module.modernModule && module.legacyModule -> "新版 + 旧版"
    module.modernModule -> "新版 API"
    module.legacyModule -> "旧版 API"
    else -> "未知"
}

internal fun moduleInfoRows(module: ModuleInfo): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    rows.add("包名" to module.packageName)
    rows.add("版本" to module.versionName.ifBlank { "未设置" })
    rows.add("类型" to moduleTypeText(module))
    rows.add("API 级别" to if (module.apiLevel > 0) module.apiLevel.toString() else "未声明")
    rows.add("自动选择" to "API " + module.autoApiLevel)
    if (module.availableApiLevels.isNotEmpty()) {
        rows.add("可用 API" to module.availableApiLevels.joinToString(" / ") { "API " + it })
    }
    rows.add(
        "推荐应用" to when {
            module.recommendedLabels.isNotEmpty() -> module.recommendedLabels.joinToString("、")
            module.missingRecommended.isNotEmpty() -> "均未安装"
            else -> "无"
        },
    )
    return rows
}

@Composable
internal fun ModuleHeader(module: ModuleInfo, metaLine: String? = null) {
    val hint = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePad.gutter + PagePad.content, vertical = Space.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(module.icon, size = RowMetrics.iconLargeInt)
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text(
                    module.label,
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Space.xxs))
                Text(
                    module.packageName,
                    style = MiuixTheme.textStyles.footnote1,
                    color = hint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!metaLine.isNullOrBlank()) {
            Spacer(Modifier.height(Space.s))
            val annotated = buildAnnotatedString {
                var cursor = 0
                Regex("\\d+").findAll(metaLine).forEach { match ->
                    append(metaLine.substring(cursor, match.range.first))
                    withStyle(SpanStyle(color = primary)) {
                        append(match.value)
                    }
                    cursor = match.range.last + 1
                }
                append(metaLine.substring(cursor))
            }
            Text(annotated, style = MiuixTheme.textStyles.footnote1, color = hint)
        }
    }
}

@Composable
internal fun ModuleInfoCard(module: ModuleInfo, title: String = "模块信息") {
    var missingOpen by remember(module.packageName) { mutableStateOf(false) }
    GroupHeader(title)
    MiuixCard(
        modifier = Modifier
            .padding(horizontal = PagePad.gutter)
            .padding(bottom = Space.m),
        insideMargin = PaddingValues(vertical = Space.xs),
    ) {
        moduleInfoRows(module).forEach { (label, value) ->
            DetailRow(label, value)
        }
        if (module.missingRecommended.isNotEmpty()) {
            MissingEntryRow(
                count = module.missingRecommended.size,
                onClick = { missingOpen = true },
                modifier = Modifier.padding(horizontal = PagePad.content),
            )
        }
    }

    if (missingOpen) {
        MissingRecommendedDialog(
            packages = module.missingRecommended,
            onDismiss = { missingOpen = false },
        )
    }
}

@Composable
private fun MissingEntryRow(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val primary = MiuixTheme.colorScheme.primary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RowMetrics.compact)
            .clip(xpShape(Radius.control))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = LocalIndication.current,
                onClick = onClick,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "查看 " + count + " 个未安装的推荐应用",
            style = MiuixTheme.textStyles.footnote1,
            color = primary,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = primary,
            modifier = Modifier.size(IconSize.medium),
        )
    }
}

@Composable
private fun MissingRecommendedDialog(packages: List<String>, onDismiss: () -> Unit) {
    XPatchDialog(
        onDismiss = onDismiss,
        title = "未安装的推荐应用",
        actions = listOf(DialogAction("知道了", onClick = onDismiss)),
    ) {
        Column(
            Modifier
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            packages.forEach { pkg ->
                Text(
                    pkg,
                    style = MiuixTheme.textStyles.body2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Space.s),
                )
            }
        }
    }
}

@Composable
internal fun ModuleIntro(module: ModuleInfo) {
    if (module.description.isBlank()) return
    GroupHeader("模块简介")
    Text(
        module.description,
        style = MiuixTheme.textStyles.body2,
        modifier = Modifier.padding(horizontal = PagePad.gutter + PagePad.content, vertical = Space.xs),
    )
}

internal fun moduleMetaLine(vararg parts: String?): String =
    parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
