package io.xpatch.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.xpatch.ui.theme.AnimationQuality
import io.xpatch.ui.theme.ControlHeight
import io.xpatch.ui.theme.LocalAnimationQuality
import io.xpatch.ui.theme.Motion
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.xpShape
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val shape = xpShape(Radius.card)
    val track = MiuixTheme.colorScheme.surfaceContainerHigh
    val reduced = LocalAnimationQuality.current == AnimationQuality.REDUCED
    Row(
        modifier
            .clip(shape)
            .background(track)
            .padding(Space.xs)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val interaction = remember { MutableInteractionSource() }
            val targetFill = if (selected) MiuixTheme.colorScheme.primary else track
            val targetText = if (selected) {
                MiuixTheme.colorScheme.onPrimary
            } else {
                MiuixTheme.colorScheme.onSurfaceVariantSummary
            }
            val spec: AnimationSpec<Color> = if (reduced) snap<Color>() else Motion.controlColor
            val fill by animateColorAsState(targetFill, animationSpec = spec, label = "segmentFill")
            val textColor by animateColorAsState(targetText, animationSpec = spec, label = "segmentText")
            Box(
                Modifier
                    .weight(1f)
                    .selectable(
                        selected = selected,
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .controlSurface(interaction, fill)
                    .heightIn(min = ControlHeight.min)
                    .padding(horizontal = Space.s, vertical = Space.s),
                contentAlignment = Alignment.Center,
            ) {
                MiuixText(
                    label,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
