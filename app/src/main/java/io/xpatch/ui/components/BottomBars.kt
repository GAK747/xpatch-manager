package io.xpatch.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import io.xpatch.ui.screens.Tab
import io.xpatch.ui.theme.LocalXpDark
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val LabelLineBreaks = Regex("[\\r\\n\\u0085\\u2028\\u2029]")

@Composable
internal fun GlassBottomBar(
    current: Tab,
    onSelect: (Tab) -> Unit,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
) {
    val tabs = Tab.entries
    val selectedIndex = tabs.indexOf(current).coerceAtLeast(0)
    val isDark = LocalXpDark.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val textMeasurer = rememberTextMeasurer()
    val labels = tabs.map { stringResource(it.labelRes) }
    val labelSize = with(density) {
        if (fontScale >= 1.6f) GlassNavigationBarDefaults.LargeLabelSize.toSp() else GlassNavigationBarDefaults.LabelSize.toSp()
    }
    val labelStyle = MiuixTheme.textStyles.footnote2.copy(fontSize = labelSize)
    val bottomMargin = maxOf(
        24.dp,
        WindowInsets.systemBars.union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom)
            .asPaddingValues()
            .calculateBottomPadding() + 8.dp,
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(start = 24.dp, end = 24.dp, bottom = bottomMargin),
        contentAlignment = Alignment.BottomCenter,
    ) {
        BoxWithConstraints(
            modifier = Modifier.layout { measurable, constraints ->
                val barConstraints = if (constraints.hasBoundedWidth) {
                    val available = constraints.maxWidth + (10.dp * (tabs.size - 1) - 6.dp).roundToPx()
                    val width = if (available > 400.dp.roundToPx()) {
                        constraints.constrainWidth(344.dp.roundToPx())
                    } else {
                        constraints.maxWidth
                    }
                    constraints.copy(minWidth = width, maxWidth = width)
                } else {
                    constraints
                }
                val placeable = measurable.measure(barConstraints)
                layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
            },
        ) {
            val labelWidth = if (constraints.hasBoundedWidth) {
                with(density) {
                    val contentWidth = constraints.maxWidth - GlassNavigationBarDefaults.ContentPaddingHorizontal.roundToPx() * 2
                    (contentWidth / tabs.size - GlassNavigationBarDefaults.IndicatorOverhang.roundToPx() * 2 - 1)
                        .coerceAtLeast(0)
                }
            } else {
                Constraints.Infinity
            }
            val items = remember(labels, labelWidth, labelStyle, textMeasurer, layoutDirection) {
                tabs.mapIndexed { index, tab ->
                    val rawLabel = labels[index]
                    val label = rawLabel.replace(LabelLineBreaks, " ")
                    fun measure(text: String, overflow: TextOverflow) = textMeasurer.measure(
                        text = text,
                        style = labelStyle,
                        overflow = overflow,
                        softWrap = false,
                        maxLines = 1,
                        constraints = Constraints(maxWidth = labelWidth),
                        layoutDirection = layoutDirection,
                    )
                    val fittedLabel = when (labelWidth) {
                        0 -> ""
                        Constraints.Infinity -> label
                        else -> {
                            val textLayout = measure(label, TextOverflow.Ellipsis)
                            if (textLayout.isLineEllipsized(0)) {
                                var prefix = label.take(textLayout.getLineEnd(0, visibleEnd = true)).trimEnd()
                                while (prefix.isNotEmpty() && measure("$prefix…", TextOverflow.Clip).hasVisualOverflow) {
                                    prefix = prefix.substring(0, prefix.offsetByCodePoints(prefix.length, -1)).trimEnd()
                                }
                                if (measure("$prefix…", TextOverflow.Clip).hasVisualOverflow) "" else "$prefix…"
                            } else {
                                label
                            }
                        }
                    }
                    GlassNavigationItem(
                        icon = tab.icon,
                        label = fittedLabel,
                        contentDescription = rawLabel,
                    )
                }
            }
            GlassNavigationBar(
                items = items,
                selectedIndex = selectedIndex,
                onSelect = { index -> tabs.getOrNull(index)?.let(onSelect) },
                backdrop = backdrop,
                defaultWindowInsetsPadding = false,
                style = GlassDefaults.style(isDark),
            )
        }
    }
}
