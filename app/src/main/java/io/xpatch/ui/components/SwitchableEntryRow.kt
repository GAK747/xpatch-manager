package io.xpatch.ui.components
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val SwitchSettleDelayMs = 350L

@Composable
fun SwitchableEntryRow(
    icon: Drawable?,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    badge: (@Composable () -> Unit)? = null,
    endExtra: (@Composable () -> Unit)? = null,
    rowBackground: Color? = null,
    minHeight: Dp = 56.dp,
    onSwitchSettled: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val rowModifier = if (onClick != null) {
        modifier
            .fillMaxWidth()
            .clickable { onClick() }
    } else {
        modifier.fillMaxWidth()
    }
    Row(
        modifier = rowModifier
            .then(
                if (rowBackground != null) {
                    Modifier.background(rowBackground)
                } else {
                    Modifier
                },
            )
            .heightIn(min = minHeight)
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 12.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(icon, size = 40)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {

                    MiuixText(
                        title,
                        fontSize = MiuixTheme.textStyles.headline2.fontSize,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )

                badge?.invoke()
            }
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))

                    MiuixText(
                        subtitle,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

            }
        }
        if (endExtra != null) {
            Spacer(Modifier.width(8.dp))
            endExtra()
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = { value ->
                onCheckedChange(value)
                if (onSwitchSettled != null) {
                    scope.launch {
                        delay(SwitchSettleDelayMs)
                        onSwitchSettled()
                    }
                }
            },
        )
    }
}
