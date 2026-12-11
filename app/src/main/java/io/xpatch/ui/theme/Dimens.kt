package io.xpatch.ui.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

object Space {
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val s: Dp = 8.dp
    val m: Dp = 12.dp
    val l: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
}

object PagePad {
    val gutter: Dp = 12.dp
    val content: Dp = 16.dp
}

object RowMetrics {
    val icon: Dp = 40.dp
    val iconLarge: Dp = 48.dp
    val iconHero: Dp = 96.dp
    const val iconInt: Int = 40
    const val iconLargeInt: Int = 48
    val compact: Dp = 48.dp
    val singleLine: Dp = 56.dp
    val control: Dp = 64.dp
    val twoLine: Dp = 72.dp
}

object ControlHeight {
    val tag: Dp = 24.dp
    val compact: Dp = 28.dp
    val chip: Dp = 32.dp
    val min: Dp = 40.dp
    val search: Dp = 44.dp
    val primary: Dp = 48.dp
}

object IconSize {
    val small: Dp = 16.dp
    val medium: Dp = 20.dp
    val large: Dp = 24.dp
    val badge: Dp = 32.dp
    val emptyBox: Dp = 56.dp
    val emptyIcon: Dp = 28.dp
    val stroke: Dp = 2.dp
}

object StrokeWidth {
    val hairline: Dp = 1.dp
    val stroke: Dp = 2.dp
    val indicator: Dp = 4.dp
}

object Radius {
    val tag: Dp = 8.dp
    val control: Dp = 12.dp
    val card: Dp = 16.dp
    val dialog: Dp = 28.dp
}

object Alpha {
    const val disabled: Float = 0.45f
    const val subtleSurface: Float = 0.08f
    const val containerSoft: Float = 0.65f
    const val track: Float = 0.2f
    const val handle: Float = 0.35f
    const val scrim: Float = 0.34f
}

object SheetMetrics {
    val handleWidth: Dp = 36.dp
    val handleHeight: Dp = 4.dp
    val handleHitHeight: Dp = ControlHeight.min
    const val maxHeightFraction: Float = 0.5f
    const val dismissFraction: Float = 0.22f
}

object ListMetrics {
    val emptyVerticalPad: Dp = 64.dp
    val busyDotSize: Dp = 8.dp
    val progressBarHeight: Dp = 4.dp
    val logMinHeight: Dp = 140.dp
    const val logMaxHeightFraction: Float = 0.4f
    val labelWidth: Dp = 52.dp
}

object DialogMetrics {
    const val WIDTH_FRACTION: Float = 0.92f
    const val WIDTH_MAX: Int = 480
    const val CONTENT_FRACTION: Float = 0.6f
    const val MIUIX_FRACTION: Float = 0.5f
    const val MIUIX_MIN: Int = 240
    const val LIST_FRACTION: Float = 0.62f
    const val LOADING_FRACTION: Float = 0.18f
}

@Composable
fun adaptiveDialogWidth(): Dp {
    val width = LocalConfiguration.current.screenWidthDp
    return (width * DialogMetrics.WIDTH_FRACTION).toInt()
        .coerceAtMost(DialogMetrics.WIDTH_MAX)
        .dp
}

@Composable
fun adaptiveDialogContentHeight(fraction: Float = DialogMetrics.CONTENT_FRACTION): Dp {
    val height = LocalConfiguration.current.screenHeightDp
    return (height * fraction).toInt().dp
}

@Composable
fun adaptiveDialogListHeight(): Dp = adaptiveDialogContentHeight(DialogMetrics.LIST_FRACTION)

@Composable
fun adaptiveLoadingHeight(): Dp = adaptiveDialogContentHeight(DialogMetrics.LOADING_FRACTION)

object Motion {
    const val quickMs: Int = 120
    const val normalMs: Int = 160
    const val containerMs: Int = 220
    const val containerExitMs: Int = 180

    val fadeIn = tween<Float>(durationMillis = normalMs, easing = FastOutSlowInEasing)
    val fadeOut = tween<Float>(durationMillis = quickMs, easing = FastOutSlowInEasing)
    val control = tween<Float>(durationMillis = normalMs, easing = FastOutSlowInEasing)
    val controlColor: AnimationSpec<Color> =
        tween(durationMillis = normalMs, easing = FastOutSlowInEasing)
    val spatialEnter = tween<IntOffset>(durationMillis = containerMs, easing = FastOutSlowInEasing)
    val spatialExit = tween<IntOffset>(durationMillis = containerExitMs, easing = FastOutSlowInEasing)
}
