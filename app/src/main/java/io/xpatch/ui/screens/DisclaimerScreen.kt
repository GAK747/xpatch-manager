package io.xpatch.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import io.xpatch.R
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.ShapeTokens
import io.xpatch.ui.theme.Space
import io.xpatch.ui.util.LocalTopBarPadding
import io.xpatch.ui.util.rememberListBottomPadding
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val DisclaimerSectionSpacing = Space.xl

@Composable
internal fun DisclaimerScreen(modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = PagePad.gutter,
            end = PagePad.gutter,
            top = LocalTopBarPadding.current + Space.s,
            bottom = rememberListBottomPadding(false),
        ),
    ) {
        item { DisclaimerIntroCard() }
        item { Spacer(Modifier.height(Space.m)) }
        DisclaimerData.sections.forEachIndexed { index, section ->
            item(key = section.titleRes) {
                MiuixCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = Space.m),
                ) {
                    Column(Modifier.padding(PagePad.content)) {
                        DisclaimerSectionHeader(index + 1, stringResource(section.titleRes))
                        Spacer(Modifier.height(Space.m))
                        DisclaimerParagraphs(section)
                    }
                }
            }
        }
        item { DisclaimerFooter() }
    }
}

@Composable
internal fun DisclaimerIntroCard(modifier: Modifier = Modifier) {
    val container = MiuixTheme.colorScheme.surfaceContainer
    val content = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ShapeTokens.card)
            .background(container)
            .padding(PagePad.content),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Rounded.Gavel,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(IconSize.medium),
        )
        Spacer(Modifier.width(Space.m))
        Text(
            stringResource(R.string.disclaimer_intro),
            style = MiuixTheme.textStyles.footnote1,
            color = content,
        )
    }
}

@Composable
internal fun DisclaimerSectionHeader(number: Int, title: String) {
    val container = MiuixTheme.colorScheme.surfaceContainerHigh
    val onContainer = MiuixTheme.colorScheme.onSurface
    val titleColor = MiuixTheme.colorScheme.onSurface
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(IconSize.badge)
                .clip(CircleShape)
                .background(container),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number.toString(),
                style = MiuixTheme.textStyles.body2,
                color = onContainer,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.width(Space.m))
        Text(
            title,
            style = MiuixTheme.textStyles.title3,
            color = titleColor,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun DisclaimerParagraphs(section: DisclaimerSection) {
    val bodyColor = MiuixTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        section.paragraphs.forEachIndexed { index, textRes ->
            val emphasized = section.highlight && index == section.paragraphs.lastIndex
            Text(
                if (section.formatArg != null) stringResource(textRes, section.formatArg) else stringResource(textRes),
                style = MiuixTheme.textStyles.body2,
                color = bodyColor,
                fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

@Composable
internal fun DisclaimerFooter() {
    val hint = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Space.s),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "XPatch " + DisclaimerData.versionLine(context),
            style = MiuixTheme.textStyles.footnote2,
            color = hint,
        )
        Spacer(Modifier.height(Space.xxs))
        Text(
            stringResource(R.string.disclaimer_developer_email, DisclaimerData.CONTACT),
            style = MiuixTheme.textStyles.footnote2,
            color = hint,
        )
    }
}
