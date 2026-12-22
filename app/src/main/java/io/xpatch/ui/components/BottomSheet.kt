package io.xpatch.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.xpatch.R
import io.xpatch.ui.theme.LocalOs4Backdrop
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Space
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalSheetDismiss = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun BottomSheet(
    onDismiss: () -> Unit,
    title: String,
    onReset: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var visible by remember { mutableStateOf(true) }
    val closeSheet: () -> Unit = { visible = false }
    GlassBottomSheet(
        onDismissRequest = closeSheet,
        show = visible,
        backdrop = LocalOs4Backdrop.current,
        progressiveBlur = true,
        title = title,
        endAction = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onReset != null) {
                    MiuixTextButton(
                        text = stringResource(R.string.sheet_reset),
                        onClick = {
                            onReset()
                            closeSheet()
                        },
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = MiuixTheme.colorScheme.primary,
                        ),
                        textStyle = MiuixTheme.textStyles.footnote1,
                        insideMargin = PaddingValues(horizontal = Space.m, vertical = Space.xs),
                    )
                }
                MiuixTextButton(
                    text = stringResource(R.string.sheet_done),
                    onClick = closeSheet,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    ),
                    textStyle = MiuixTheme.textStyles.footnote1,
                    insideMargin = PaddingValues(horizontal = Space.m, vertical = Space.xs),
                )
            }
        },
        insideMargin = DpSize(PagePad.content, 0.dp),
        onDismissFinished = {
            if (!visible) onDismiss()
        },
    ) { padding ->
        CompositionLocalProvider(LocalSheetDismiss provides closeSheet) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .navigationBarsPadding()
                    .padding(bottom = Space.m),
            ) {
                content()
            }
        }
    }
}
