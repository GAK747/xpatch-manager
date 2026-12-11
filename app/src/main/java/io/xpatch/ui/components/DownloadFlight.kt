package io.xpatch.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import io.xpatch.ui.theme.Motion
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.StrokeWidth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun LayoutCoordinates.centerInRoot(): Offset = localToRoot(Offset(size.width / 2f, size.height / 2f))

@Composable
internal fun rememberDownloadFlight(): DownloadFlight {
    val scope = rememberCoroutineScope()
    val colors = MiuixTheme.colorScheme
    return remember(scope, colors.primary, colors.surface) { DownloadFlight(scope, colors.primary, colors.surface) }
}

internal class DownloadFlight(private val scope: CoroutineScope, color: Color, surface: Color) {
    private class Dot(val start: Offset) {
        val progress = Animatable(0f)
    }

    private val dots = mutableStateListOf<Dot>()
    private val pulse = Animatable(0f)
    private var origin by mutableStateOf(Offset.Unspecified)
    private var target by mutableStateOf(Offset.Unspecified)

    val overlay = Modifier
        .onGloballyPositioned { origin = it.positionInRoot() }
        .drawWithContent {
            drawContent()
            if (dots.isEmpty()) return@drawWithContent
            val end = target - origin
            val direction = if (end.x > size.width / 2f) -1f else 1f
            for (dot in dots) {
                val start = dot.start - origin
                val t = dot.progress.value
                val arc = 4f * t * (1f - t)
                val bend = minOf((start - end).getDistance() * 0.22f, size.width * 0.16f)
                val center = lerp(start, end, t) + Offset(direction * bend * arc, 0f)
                val radius = Space.xs.toPx() * (1f + 0.4f * arc)
                drawCircle(surface, radius + StrokeWidth.hairline.toPx(), center)
                drawCircle(color, radius, center)
            }
        }

    val receiver = Modifier
        .onGloballyPositioned { target = it.centerInRoot() }
        .graphicsLayer {
            scaleX = 1f + pulse.value * 0.12f
            scaleY = scaleX
        }
        .drawBehind {
            if (pulse.value > 0f) drawCircle(color, alpha = pulse.value * 0.16f)
        }

    fun launchFrom(start: Offset): Boolean {
        if (!start.isSpecified || !target.isSpecified || !origin.isSpecified || !ValueAnimator.areAnimatorsEnabled()) {
            return false
        }
        scope.launch {
            val dot = Dot(start)
            dots.add(dot)
            try {
                dot.progress.animateTo(1f, tween(Motion.containerMs + Motion.normalMs, easing = FlightEasing))
            } finally {
                dots.remove(dot)
            }
            pulse.animateTo(1f, tween(Motion.quickMs / 2))
            pulse.animateTo(0f, Motion.control)
        }
        return true
    }
}

private val FlightEasing = CubicBezierEasing(0.3f, 0f, 0.55f, 1f)
