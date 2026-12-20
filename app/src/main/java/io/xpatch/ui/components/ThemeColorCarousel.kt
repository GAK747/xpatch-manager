package io.xpatch.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.xpatch.R
import io.xpatch.data.ThemeColor
import io.xpatch.ui.theme.AnimationQuality
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.LocalAnimationQuality
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.ShapeTokens
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.StrokeWidth
import io.xpatch.ui.theme.seedOf
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ThemeColorCarousel(
    initialIndex: Int,
    selectedIndex: Int?,
    onFocusSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ThemeColor.entries
    val lastIndex = colors.lastIndex
    val startIndex = initialIndex.coerceIn(0, lastIndex)
    val offset = remember { Animatable(startIndex.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var dragRaw by remember { mutableFloatStateOf(startIndex.toFloat()) }
    var focusIndex by remember { mutableIntStateOf(startIndex) }
    val scope = rememberCoroutineScope()
    val reduced = LocalAnimationQuality.current == AnimationQuality.REDUCED
    val currentOnFocusSelected by rememberUpdatedState(onFocusSelected)
    val itemWidth = 92.dp
    val itemStep = 88.dp
    val stepPx = with(LocalDensity.current) { itemStep.toPx() }

    val displayOffset: () -> Float = {
        val raw = if (dragging) dragRaw else offset.value
        FocusCarousel.resistedOffset(raw, colors.size)
    }

    LaunchedEffect(colors.size) {
        snapshotFlow { displayOffset().roundToInt().coerceIn(0, lastIndex) }
            .distinctUntilChanged()
            .collect { next ->
                if (next != focusIndex) {
                    focusIndex = next
                    currentOnFocusSelected(next)
                }
            }
    }

    fun settle(target: Int, velocity: Float) {
        val from = if (dragging) dragRaw else offset.value
        val wasDragging = dragging
        val clamped = target.coerceIn(0, lastIndex).toFloat()
        scope.launch {
            if (wasDragging) {
                offset.snapTo(from)
                dragging = false
            }
            val spec: AnimationSpec<Float> = if (reduced) {
                tween(durationMillis = 120, easing = FastOutSlowInEasing)
            } else {
                spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
            }
            offset.animateTo(
                targetValue = clamped,
                animationSpec = spec,
                initialVelocity = if (reduced) 0f else velocity,
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(124.dp)
            .clipToBounds()
            .pointerInput(stepPx, lastIndex, reduced) {
                val tracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        tracker.resetTracking()
                        dragRaw = if (dragging) dragRaw else offset.value
                        dragging = true
                        scope.launch { offset.stop() }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        dragRaw -= dragAmount / stepPx
                    },
                    onDragEnd = {
                        val velocityIndex = -tracker.calculateVelocity().x / stepPx
                        settle(
                            FocusCarousel.targetIndex(dragRaw, velocityIndex, colors.size),
                            velocityIndex,
                        )
                    },
                    onDragCancel = {
                        settle(FocusCarousel.targetIndex(dragRaw, 0f, colors.size), 0f)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        colors.forEachIndexed { index, color ->
            val seed = seedOf(color)
            val selected = selectedIndex == index
            val colorLabel = stringResource(color.labelRes)
            Column(
                modifier = Modifier
                    .width(itemWidth)
                    .graphicsLayer {
                        val distance = index - displayOffset()
                        translationX = distance * stepPx
                        val scale = FocusCarousel.itemScale(distance)
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(ShapeTokens.control)
                    .semantics {
                        this.selected = selected
                        contentDescription = colorLabel + " " + ColorHex.format(color.seed)
                    }
                    .clickable {
                        if (index == focusIndex) currentOnFocusSelected(index)
                        settle(index, 0f)
                    }
                    .padding(horizontal = Space.xs, vertical = Space.s),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(RowMetrics.iconLarge)
                        .clip(CircleShape)
                        .border(
                            StrokeWidth.stroke,
                            if (selected) MiuixTheme.colorScheme.primary else Color.Transparent,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(RowMetrics.icon)
                            .clip(CircleShape)
                            .background(seed),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = onSwatchColor(seed),
                                modifier = Modifier.size(IconSize.medium),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Space.s))
                Text(
                    colorLabel,
                    style = MiuixTheme.textStyles.footnote2,
                    color = if (selected) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                )
                Spacer(Modifier.height(Space.xxs))
                Text(
                    ColorHex.format(color.seed),
                    style = MiuixTheme.textStyles.footnote2,
                    color = if (selected) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                )
            }
        }
    }
}

private fun onSwatchColor(color: Color): Color {
    val luminance = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
    return if (luminance > 0.55f) Color.Black else Color.White
}
