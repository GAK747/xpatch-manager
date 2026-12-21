package io.xpatch.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.material.GlassDefaults

internal class GlassMenuHostState {
    var show by mutableStateOf(false)
        private set
    var anchorBounds by mutableStateOf(Rect.Zero)
        private set
    var content by mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null)
        private set

    fun open(bounds: Rect, content: @Composable ColumnScope.() -> Unit) {
        anchorBounds = bounds
        this.content = content
        show = true
    }

    fun dismiss() {
        show = false
    }
}

internal val LocalGlassMenuHost = staticCompositionLocalOf<GlassMenuHostState?> { null }

@Composable
internal fun GlassMenuHost(state: GlassMenuHostState, backdrop: Backdrop?, isDark: Boolean) {
    val content = state.content ?: return
    Box(Modifier.fillMaxSize()) {
        GlassDropdownPopup(
            show = state.show,
            onDismissRequest = { state.dismiss() },
            anchorBounds = state.anchorBounds,
            backdrop = backdrop,
            visuals = GlassPopupDefaults.visuals(style = GlassDefaults.style(isDark)),
        ) {
            content()
        }
    }
}

internal class GlassMenuController(private val host: GlassMenuHostState?) {
    val isOpen: Boolean get() = host?.show == true

    fun show(bounds: Rect, content: @Composable ColumnScope.() -> Unit) {
        host?.open(bounds, content)
    }

    fun dismiss() {
        host?.dismiss()
    }
}

@Composable
internal fun rememberGlassMenuController(): GlassMenuController {
    val host = LocalGlassMenuHost.current
    return remember(host) { GlassMenuController(host) }
}

internal fun Modifier.glassMenuAnchor(onBounds: (Rect) -> Unit): Modifier =
    onGloballyPositioned { onBounds(it.boundsInWindow()) }
