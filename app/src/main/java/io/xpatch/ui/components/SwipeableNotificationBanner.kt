package io.xpatch.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import io.xpatch.ui.theme.AnimationQuality
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.LocalAnimationQuality
import io.xpatch.ui.theme.Motion
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.xpShape
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val REVEAL_FRACTION = 0.48f

private data class BannerAction(
    val label: String,
    val container: Color,
    val content: Color,
    val onClick: () -> Unit,
)

@Composable
internal fun SwipeableNotificationBanner(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = MiuixTheme.colorScheme.primary,
    accentContainer: Color = MiuixTheme.colorScheme.primaryContainer,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val reduced = LocalAnimationQuality.current == AnimationQuality.REDUCED
    val scope = rememberCoroutineScope()
    var cardWidth by remember { mutableIntStateOf(0) }
    var offset by remember { mutableFloatStateOf(0f) }
    var motion by remember { mutableStateOf<Job?>(null) }
    val revealWidth = cardWidth * REVEAL_FRACTION

    fun settle(target: Float) {
        motion?.cancel()
        motion = scope.launch {
            if (reduced || offset == target) {
                offset = target
            } else {
                animate(
                    initialValue = offset,
                    targetValue = target,
                    animationSpec = tween(durationMillis = Motion.normalMs, easing = FastOutSlowInEasing),
                ) { value, _ -> offset = value }
            }
        }
    }

    val actions = buildList {
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            add(
                BannerAction(
                    label = secondaryActionLabel,
                    container = MiuixTheme.colorScheme.surfaceContainerHigh,
                    content = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    onClick = onSecondaryAction,
                ),
            )
        }
        if (primaryActionLabel != null && onPrimaryAction != null) {
            add(
                BannerAction(
                    label = primaryActionLabel,
                    container = accentContainer,
                    content = accent,
                    onClick = onPrimaryAction,
                ),
            )
        }
    }

    val dragState = rememberDraggableState { delta ->
        motion?.cancel()
        if (cardWidth > 0) {
            offset = (offset + delta).coerceIn(-cardWidth.toFloat(), 0f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { cardWidth = it.width },
    ) {
        Box(
            modifier = Modifier.matchParentSize(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (offset < 0f && revealWidth > 0f && actions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .width(with(density) { revealWidth.toDp() })
                        .fillMaxHeight()
                        .padding(Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions.forEach { action ->
                        BannerActionButton(
                            action = action,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = {
                                action.onClick()
                                settle(0f)
                            },
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offset.roundToInt(), 0) }
                .clip(xpShape(Radius.card))
                .background(MiuixTheme.colorScheme.surface)
                .draggable(
                    state = dragState,
                    orientation = Orientation.Horizontal,
                    onDragStopped = {
                        when {
                            cardWidth == 0 -> Unit
                            -offset > cardWidth / 2f -> {
                                motion?.cancel()
                                offset = 0f
                                onDismiss()
                            }

                            -offset >= revealWidth / 2f -> settle(-revealWidth)
                            else -> settle(0f)
                        }
                    },
                )
                .clickable(onClick = onClick)
                .semantics {
                    customActions = actions.map { action ->
                        CustomAccessibilityAction(action.label) {
                            action.onClick()
                            true
                        }
                    }
                }
                .padding(start = PagePad.content, end = PagePad.content, top = Space.m, bottom = Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(IconSize.badge)
                    .clip(xpShape(Radius.tag))
                    .background(accentContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(IconSize.small),
                )
            }
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                MiuixText(
                    text = title,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(Space.xxs))
                    MiuixText(
                        text = subtitle,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BannerActionButton(
    action: BannerAction,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .controlSurface(interaction, action.container, xpShape(Radius.control))
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        MiuixText(
            text = action.label,
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = FontWeight.SemiBold,
            color = action.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = Space.xxs),
        )
    }
}
