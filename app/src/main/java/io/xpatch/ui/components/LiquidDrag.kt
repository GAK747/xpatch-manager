package io.xpatch.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastFirstOrNull
import com.kyant.backdrop.RuntimeShader
import com.kyant.backdrop.asComposeShader
import com.kyant.backdrop.isRuntimeShaderSupported
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal class LiquidDragState(
    private val animationScope: CoroutineScope,
    initialValue: Float,
    private val valueRange: ClosedRange<Float>,
    visibilityThreshold: Float,
    private val reduced: Boolean,
    private val onDragStopped: LiquidDragState.() -> Unit,
    private val onDragCancelled: LiquidDragState.() -> Unit,
    private val onDrag: LiquidDragState.(dragAmount: Offset) -> Unit,
) {

    private val valueSpec: AnimationSpec<Float> = if (reduced) snap() else spring(1f, 1000f, visibilityThreshold)
    private val pressSpec = spring<Float>(1f, 1000f, 0.001f)
    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val pressAnimation = Animatable(0f, 0.001f)
    private var settleJob: Job? = null

    val value: Float get() = valueAnimation.value
    var targetValue = initialValue
        private set
    val pressProgress: Float get() = pressAnimation.value
    val velocity: Float get() = valueAnimation.velocity

    fun gestures(glow: PressGlow, tabWidth: Float, isLtr: Boolean): Modifier =
        Modifier.pointerInput(this@LiquidDragState, glow, tabWidth, isLtr) {
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                val start = value
                val x = if (isLtr) down.position.x else size.width - down.position.x
                if (x < start * tabWidth || x >= (start + 1f) * tabWidth) return@awaitEachGesture

                glow.press(down.position)
                val pressAtRest = !reduced && start == targetValue
                if (pressAtRest) animationScope.launch { pressAnimation.animateTo(1f, pressSpec) }
                var pointer = down.id
                var pendingX = 0f
                var dragging = false
                var released = false
                try {
                    while (true) {
                        val change = awaitDragOrUp(pointer) ?: break
                        if (change.isConsumed) break
                        if (change.changedToUpIgnoreConsumed()) {
                            if (dragging) change.consume()
                            released = true
                            break
                        }
                        pointer = change.id
                        glow.move(change.position)
                        pendingX += change.positionChange().x
                        if (!dragging) {
                            if (abs(pendingX) <= viewConfiguration.touchSlop) continue
                            dragging = true
                            settleJob?.cancel()
                            targetValue = start
                            if (!reduced && !pressAtRest) animationScope.launch { pressAnimation.animateTo(1f, pressSpec) }
                        }
                        change.consume()
                        onDrag(Offset(pendingX, 0f))
                        pendingX = 0f
                    }
                } finally {
                    glow.release()
                    if (dragging) {
                        if (released) onDragStopped() else onDragCancelled()
                    } else if (pressAtRest) {
                        animationScope.launch { pressAnimation.animateTo(0f, pressSpec) }
                    }
                }
            }
        }

    fun updateValue(value: Float) {
        val target = value.coerceIn(valueRange)
        targetValue = target
        animationScope.launch { valueAnimation.animateTo(target, valueSpec) }
    }

    fun animateToValue(value: Float) {
        val target = value.coerceIn(valueRange)
        targetValue = target
        settleJob?.cancel()
        settleJob = animationScope.launch {
            if (!reduced && target != this@LiquidDragState.value) launch { pressAnimation.animateTo(1f, pressSpec) }
            valueAnimation.animateTo(target, valueSpec)
            if (!reduced) pressAnimation.animateTo(0f, pressSpec)
        }
    }
}

internal class PressGlow(
    private val animationScope: CoroutineScope,
    private val reduced: Boolean,
    private val position: (size: Size, offset: Offset) -> Offset = { _, offset -> offset },
) {

    private val pressSpec: AnimationSpec<Float> = if (reduced) snap() else spring(1f, 900f, 0.001f)
    private val positionSpec: AnimationSpec<Offset> =
        if (reduced) snap() else spring(1f, 900f, Offset.VisibilityThreshold)

    private val pressAnimation = Animatable(0f, 0.001f)
    private val positionAnimation =
        Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)

    private var startPosition = Offset.Zero

    private val shader = if (!reduced && isRuntimeShaderSupported()) {
        RuntimeShader(
            """
layout(color) uniform half4 color;
uniform float radius;
uniform float2 position;

half4 main(float2 coord) {
    float dist = distance(coord, position);
    float intensity = 1.0 - smoothstep(0.0, radius, dist);
    return color * intensity;
}""",
        )
    } else {
        null
    }

    val modifier: Modifier = Modifier.drawWithContent {
        val progress = pressAnimation.value
        if (progress > 0f) {
            if (shader != null) {
                shader.apply {
                    val center = position(size, positionAnimation.value)
                    setColorUniform("color", Color.White.copy(0.1f * progress))
                    setFloatUniform("radius", size.minDimension)
                    setFloatUniform(
                        "position",
                        center.x.fastCoerceIn(0f, size.width),
                        center.y.fastCoerceIn(0f, size.height),
                    )
                }
                drawRect(
                    ShaderBrush(shader.asComposeShader()),
                    blendMode = BlendMode.Plus,
                )
            } else {
                drawRect(
                    Color.White.copy(0.04f * progress),
                    blendMode = BlendMode.Plus,
                )
            }
        }
        drawContent()
    }

    fun press(position: Offset) {
        startPosition = position
        animationScope.launch {
            launch { pressAnimation.animateTo(1f, pressSpec) }
            launch { positionAnimation.snapTo(position) }
        }
    }

    fun move(position: Offset) {
        animationScope.launch { positionAnimation.snapTo(position) }
    }

    fun release() {
        animationScope.launch {
            launch { pressAnimation.animateTo(0f, pressSpec) }
            launch { positionAnimation.animateTo(startPosition, positionSpec) }
        }
    }
}

private suspend inline fun AwaitPointerEventScope.awaitDragOrUp(
    pointerId: PointerId,
): PointerInputChange? {
    var pointer = pointerId
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val dragEvent = event.changes.fastFirstOrNull { it.id == pointer } ?: return null
        if (dragEvent.changedToUpIgnoreConsumed()) {
            val otherDown = event.changes.fastFirstOrNull { it.pressed }
            if (otherDown == null) {
                return dragEvent
            } else {
                pointer = otherDown.id
            }
        } else if (dragEvent.previousPosition != dragEvent.position) {
            return dragEvent
        }
    }
}
