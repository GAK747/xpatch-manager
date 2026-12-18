package io.xpatch.ui.components

import kotlin.math.abs
import kotlin.math.roundToInt

internal object FocusCarousel {
    const val MaxOverscroll: Float = 0.38f
    const val Resistance: Float = 0.55f
    const val AdjacentScale: Float = 0.78f
    const val FarScale: Float = 0.66f
    const val ProjectionSeconds: Float = 0.2f
    const val MinFlingVelocity: Float = 1.5f

    fun rubberBand(
        distance: Float,
        maxOverscroll: Float = MaxOverscroll,
        resistance: Float = Resistance,
    ): Float {
        if (distance <= 0f || maxOverscroll <= 0f || resistance <= 0f) return 0f
        val compressed = resistance * distance
        return maxOverscroll * compressed / (maxOverscroll + compressed)
    }

    fun resistedOffset(
        rawOffset: Float,
        itemCount: Int,
        maxOverscroll: Float = MaxOverscroll,
        resistance: Float = Resistance,
    ): Float {
        val last = (itemCount - 1).coerceAtLeast(0).toFloat()
        return when {
            rawOffset < 0f -> -rubberBand(-rawOffset, maxOverscroll, resistance)
            rawOffset > last -> last + rubberBand(rawOffset - last, maxOverscroll, resistance)
            else -> rawOffset
        }
    }

    fun targetIndex(
        offset: Float,
        velocity: Float,
        itemCount: Int,
        projectionSeconds: Float = ProjectionSeconds,
        minFlingVelocity: Float = MinFlingVelocity,
    ): Int {
        val last = (itemCount - 1).coerceAtLeast(0)
        if (last == 0) return 0
        val clamped = offset.coerceIn(0f, last.toFloat())
        val projected = if (abs(velocity) >= minFlingVelocity) {
            clamped + velocity * projectionSeconds
        } else {
            clamped
        }
        return projected.roundToInt().coerceIn(0, last)
    }

    fun itemScale(
        distanceFromFocus: Float,
        adjacentScale: Float = AdjacentScale,
        farScale: Float = FarScale,
    ): Float {
        val distance = abs(distanceFromFocus)
        return when {
            distance <= 0f -> 1f
            distance < 1f -> 1f + (adjacentScale - 1f) * distance
            distance < 2f -> adjacentScale + (farScale - adjacentScale) * (distance - 1f)
            else -> farScale
        }
    }
}
