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
import androidx.compose.ui.res.stringResource
import io.xpatch.R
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

@Composable
internal fun moduleTypeText(module: ModuleInfo): String = when {
    module.modernModule && module.legacyModule -> stringResource(R.string.module_type_both)
    module.modernModule -> stringResource(R.string.module_type_modern)
    module.legacyModule -> stringResource(R.string.module_type_legacy)
    else -> stringResource(R.string.scope_unknown)
}

@Composable
internal fun moduleInfoRows(module: ModuleInfo): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    rows.add(stringResource(R.string.module_row_package) to module.packageName)
    rows.add(stringResource(R.string.module_row_version) to module.versionName.ifBlank { stringResource(R.string.settings_not_set) })
    rows.add(stringResource(R.string.module_row_type) to moduleTypeText(module))
    rows.add(stringResource(R.string.module_row_api_level) to if (module.apiLevel > 0) module.apiLevel.toString() else stringResource(R.string.scope_version_undeclared))
    rows.add(stringResource(R.string.module_row_auto_select) to "API " + module.autoApiLevel)
    if (module.availableApiLevels.isNotEmpty()) {
        rows.add(stringResource(R.string.module_row_available_api) to module.availableApiLevels.joinToString(" / ") { "API " + it })
    }
    rows.add(
        stringResource(R.string.module_row_recommended_apps) to when {
            module.recommendedLabels.isNotEmpty() -> module.recommendedLabels.joinToString(stringResource(R.string.list_sep))
            module.missingRecommended.isNotEmpty() -> stringResource(R.string.module_recommended_none_installed)
            else -> stringResource(R.string.module_recommended_none)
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
internal fun ModuleInfoCard(module: ModuleInfo, title: String = stringResource(R.string.module_info_title)) {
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
            stringResource(R.string.module_missing_entry, count),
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
        title = stringResource(R.string.module_missing_title),
        actions = listOf(DialogAction(stringResource(R.string.dialog_know_it), onClick = onDismiss)),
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
    GroupHeader(stringResource(R.string.module_intro_title))
    Text(
        module.description,
        style = MiuixTheme.textStyles.body2,
        modifier = Modifier.padding(horizontal = PagePad.gutter + PagePad.content, vertical = Space.xs),
    )
}

internal fun moduleMetaLine(vararg parts: String?): String =
    parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
