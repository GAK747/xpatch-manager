package io.xpatch.ui.theme

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRenderEffectSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalOs4Backdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

@Composable
internal fun rememberOs4Backdrop(enabled: Boolean): LayerBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isRenderEffectSupported()) return null
    return rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
}

internal fun Modifier.os4Backdrop(backdrop: LayerBackdrop?): Modifier =
    if (backdrop != null) this then Modifier.layerBackdrop(backdrop) else this
