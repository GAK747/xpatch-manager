package io.xpatch.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import io.xpatch.data.LiquidGlassLevel
import io.xpatch.ui.screens.Tab
import io.xpatch.ui.theme.AnimationQuality
import io.xpatch.ui.theme.LocalAnimationQuality
import io.xpatch.ui.theme.Space
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.sign

private val TabInset = Space.xs

private val BarSidePadding = 20.dp

private val BarShadow = Shadow(radius = 8.dp, alpha = 0.55f)

private val BarBlurRadius = 8.dp

private val BarRefraction = 24.dp

private val DropletRefractionHeight = 10.dp

private val DropletRefractionAmount = 14.dp

private val DropletInnerShadowRadius = 8.dp

private val PanelShift = 4.dp

private const val DropletPressScale = 78f / 56f

private fun containerAlphaOf(level: LiquidGlassLevel): Float = when (level) {
    LiquidGlassLevel.STANDARD -> 0.55f
    LiquidGlassLevel.ENHANCED -> 0.4f
    LiquidGlassLevel.HIGH_TRANSPARENCY -> 0.22f
}

@Composable
internal fun LiquidBottomTabs(
    current: Tab,
    backdrop: Backdrop,
    glassLevel: LiquidGlassLevel,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = Tab.entries
    val count = tabs.size
    val containerColor = MiuixTheme.colorScheme.surfaceContainer.copy(alpha = containerAlphaOf(glassLevel))
    val indicatorColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    val reduced = LocalAnimationQuality.current == AnimationQuality.REDUCED
    val tabsLayer = rememberLayerBackdrop()
    val scope = rememberCoroutineScope()
    val select = rememberUpdatedState(onSelect)
    val dropletBackdrop = if (reduced) backdrop else rememberCombinedBackdrop(backdrop, tabsLayer)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = BarSidePadding, top = Space.xs, end = BarSidePadding, bottom = Space.m),
        contentAlignment = Alignment.CenterStart,
    ) {
        val density = LocalDensity.current
        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val tabWidth = with(density) { (constraints.maxWidth.toFloat() - (TabInset * 2).toPx()) / count }
        val lastIndex = (count - 1).toFloat()

        val offsetAnimation = remember(tabWidth, reduced) { Animatable(0f) }
        val panelOffset = {
            val fraction = (offsetAnimation.value / constraints.maxWidth).fastCoerceIn(-1f, 1f)
            with(density) { PanelShift.toPx() * fraction.sign * EaseOut.transform(abs(fraction)) }
        }

        val initialIndex = current.ordinal.coerceIn(0, count - 1)
        var currentIndex by remember { mutableIntStateOf(initialIndex) }

        val drag = remember(scope, count, tabWidth, isLtr, reduced) {
            LiquidDragState(
                animationScope = scope,
                initialValue = initialIndex.toFloat(),
                valueRange = 0f..lastIndex,
                visibilityThreshold = 0.001f,
                reduced = reduced,
                onDragStopped = {
                    val target = targetValue.fastRoundToInt().coerceIn(0, count - 1)
                    animateToValue(target.toFloat())
                    if (target != currentIndex) {
                        currentIndex = target
                        select.value(tabs[target])
                    }
                    if (!reduced) scope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
                },
                onDragCancelled = {
                    animateToValue(currentIndex.toFloat())
                    if (!reduced) scope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
                },
                onDrag = { dragAmount ->
                    updateValue(
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, lastIndex),
                    )
                    if (!reduced) scope.launch { offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x) }
                },
            )
        }

        LaunchedEffect(initialIndex, count) {
            if (currentIndex != initialIndex) {
                currentIndex = initialIndex
                drag.animateToValue(initialIndex.toFloat())
            }
        }

        val tabInsetPx = with(density) { TabInset.toPx() }
        val glow = remember(scope, tabInsetPx, reduced) {
            PressGlow(
                animationScope = scope,
                reduced = reduced,
                position = { size, touch -> Offset(tabInsetPx + touch.x, size.height / 2f) },
            )
        }

        Row(
            Modifier
                .graphicsLayer { translationX = panelOffset() }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { Capsule() },
                    effects = {
                        vibrancy()
                        if (!reduced) {
                            blur(BarBlurRadius.toPx())
                            lens(BarRefraction.toPx(), BarRefraction.toPx())
                        }
                    },
                    highlight = null,
                    shadow = { BarShadow },
                    onDrawSurface = { drawRect(containerColor) },
                )
                .then(glow.modifier)
                .fillMaxWidth()
                .padding(TabInset)
                .then(drag.gestures(glow, tabWidth, isLtr))
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BottomBarItems(current, onSelect)
        }

        if (!reduced) {
            Row(
                Modifier
                    .matchParentSize()
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(tabsLayer)
                    .graphicsLayer { translationX = panelOffset() }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { Capsule() },
                        effects = {
                            val progress = drag.pressProgress
                            vibrancy()
                            blur(BarBlurRadius.toPx())
                            lens(BarRefraction.toPx() * progress, BarRefraction.toPx() * progress)
                        },
                        highlight = null,
                        shadow = null,
                        onDrawSurface = { drawRect(containerColor) },
                    )
                    .then(glow.modifier)
                    .padding(TabInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BottomBarItems(current, onSelect = null)
            }
        }

        val indicator = if (reduced) {
            Modifier.background(indicatorColor, Capsule())
        } else {
            Modifier.drawBackdrop(
                backdrop = dropletBackdrop,
                shape = { Capsule() },
                effects = {
                    val progress = drag.pressProgress
                    lens(
                        DropletRefractionHeight.toPx() * progress,
                        DropletRefractionAmount.toPx() * progress,
                        chromaticAberration = true,
                    )
                },
                highlight = { Highlight.Default.copy(alpha = drag.pressProgress * 0.2f) },
                shadow = { Shadow(radius = 4.dp, alpha = drag.pressProgress * 0.25f) },
                innerShadow = {
                    InnerShadow(
                        radius = DropletInnerShadowRadius * drag.pressProgress,
                        alpha = drag.pressProgress * 0.25f,
                    )
                },
                layerBlock = {
                    val scale = lerp(1f, DropletPressScale, drag.pressProgress)
                    val velocity = (drag.velocity / 10f).fastCoerceIn(-0.2f, 0.2f)
                    scaleX = scale / (1f - velocity * 0.75f)
                    scaleY = scale * (1f - velocity * 0.25f)
                },
                onDrawSurface = {
                    drawRect(indicatorColor, alpha = lerp(1f, 0.6f, drag.pressProgress))
                },
            )
        }
        Spacer(
            Modifier
                .matchParentSize()
                .padding(TabInset)
                .wrapContentWidth(Alignment.Start)
                .fillMaxWidth(1f / count)
                .graphicsLayer {
                    translationX = drag.value * tabWidth * (if (isLtr) 1f else -1f) + panelOffset()
                }
                .then(indicator),
        )
    }
}
