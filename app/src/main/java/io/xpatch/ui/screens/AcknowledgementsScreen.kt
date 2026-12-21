package io.xpatch.ui.screens

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.font.FontWeight
import io.xpatch.R
import io.xpatch.ui.theme.ControlHeight
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.ShapeTokens
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.xpShape
import io.xpatch.ui.util.LocalTopBarPadding
import io.xpatch.ui.util.rememberListBottomPadding
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AcknowledgementsScreen(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = PagePad.gutter,
            end = PagePad.gutter,
            top = LocalTopBarPadding.current + Space.s,
            bottom = rememberListBottomPadding(false),
        ),
        verticalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        item { AcknowledgementsIntroCard() }
        item {
            MiuixCard(modifier = Modifier.fillMaxWidth()) {
                AcknowledgementsData.entries.forEach { entry ->
                    AcknowledgementLine(entry) {
                        runCatching { uriHandler.openUri(entry.url) }
                    }
                }
            }
        }
        item { AcknowledgementsFooter(uriHandler) }
    }
}

@Composable
private fun AcknowledgementsIntroCard(modifier: Modifier = Modifier) {
    val container = MiuixTheme.colorScheme.primaryContainer
    val content = MiuixTheme.colorScheme.onPrimaryContainer
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ShapeTokens.card)
            .background(container)
            .padding(PagePad.content),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Rounded.Favorite,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(IconSize.large),
        )
        Spacer(Modifier.width(Space.m))
        Text(
            stringResource(R.string.ack_intro),
            style = MiuixTheme.textStyles.footnote1,
            color = content,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AcknowledgementLine(entry: AcknowledgementEntry, onOpen: () -> Unit) {
    val primary = MiuixTheme.colorScheme.primary
    val body = MiuixTheme.colorScheme.onSurface
    val hint = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val linked = entry.url.isNotEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = if (linked) LocalIndication.current else null,
                enabled = linked,
                onClick = onOpen,
            )
            .heightIn(min = RowMetrics.twoLine)
            .padding(horizontal = PagePad.content, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (entry.nameRes != 0) stringResource(entry.nameRes) else entry.name,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Medium,
                color = if (linked) primary else body,
            )
            Spacer(Modifier.height(Space.xxs))
            Text(
                stringResource(entry.metaRes),
                style = MiuixTheme.textStyles.footnote2,
                color = hint,
            )
        }
        if (linked) {
            Spacer(Modifier.width(Space.s))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = hint,
                modifier = Modifier.size(IconSize.small),
            )
        }
    }
}

@Composable
private fun AcknowledgementsFooter(uriHandler: UriHandler) {
    val primary = MiuixTheme.colorScheme.primary
    val hint = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Text(
            stringResource(R.string.ack_contributors_note),
            style = MiuixTheme.textStyles.body2,
            color = primary,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier
                .clip(xpShape(Radius.control))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = LocalIndication.current,
                ) {
                    runCatching { uriHandler.openUri(AcknowledgementsData.FULL_LIST_URL) }
                }
                .heightIn(min = ControlHeight.min)
                .padding(horizontal = Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.ack_full_license_list),
                style = MiuixTheme.textStyles.footnote2,
                color = hint,
            )
        }
    }
}
