package io.xpatch.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.xpatch.R
import io.xpatch.data.UserDirectory
import io.xpatch.data.XpUser
import io.xpatch.ui.components.SettingGroup
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.Space
import io.xpatch.ui.util.LocalTopBarPadding
import io.xpatch.ui.util.rememberListBottomPadding
import io.xpatch.ui.util.rememberPageScrollState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun UsersScreen(
    users: List<XpUser>,
    installedIn: Set<Int>,
    channelLabel: String,
    onInstallManager: (Int) -> Unit,
) {
    val current = remember { UserDirectory.currentUserId() }
    LazyColumn(
        state = rememberPageScrollState(),
        contentPadding = PaddingValues(
            top = LocalTopBarPadding.current + Space.s,
            bottom = rememberListBottomPadding(true),
        ),
    ) {
        item {
            SettingGroup(stringResource(R.string.users_group_title, users.size)) {
                users.forEach { user ->
                    val hasManager = user.id in installedIn
                    UserRow(
                        user = user,
                        isCurrent = user.id == current,
                        hasManager = hasManager,
                        onClick = if (hasManager) null else ({ onInstallManager(user.id) }),
                    )
                }
            }
        }
        item {
            Text(
                channelLabel,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = PagePad.gutter + PagePad.content),
            )
        }
    }
}

@Composable
private fun UserRow(
    user: XpUser,
    isCurrent: Boolean,
    hasManager: Boolean,
    onClick: (() -> Unit)?,
) {
    val context = LocalContext.current
    val label = user.label(context)
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = RowMetrics.twoLine)
            .padding(horizontal = PagePad.content, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(RowMetrics.icon)
                .clip(CircleShape)
                .background(if (isCurrent) MiuixTheme.colorScheme.primaryContainer
                else MiuixTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                avatarOf(label),
                style = MiuixTheme.textStyles.headline2,
                fontWeight = FontWeight.SemiBold,
                color = if (isCurrent) MiuixTheme.colorScheme.onPrimaryContainer
                else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                label,
                style = MiuixTheme.textStyles.headline2,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Space.xxs))
            Text(
                user.subtitle(context),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Space.m))
        when {
            !hasManager -> Text(
                stringResource(R.string.users_install_to_this_user),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.primary,
            )

            isCurrent -> Text(
                stringResource(R.string.settings_current),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.primary,
            )

            else -> Text(
                stringResource(R.string.repo_state_installed),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

private fun avatarOf(label: String): String {
    val name = label.trim()
    if (name.isEmpty()) return "#"
    val first = name.first()
    return if (first.isLetterOrDigit()) first.uppercase() else "#"
}
