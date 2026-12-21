package io.xpatch.ui.theme
import androidx.compose.ui.graphics.Color
import io.xpatch.data.ThemeColor

internal fun seedOf(color: ThemeColor): Color = Color(color.seed)
