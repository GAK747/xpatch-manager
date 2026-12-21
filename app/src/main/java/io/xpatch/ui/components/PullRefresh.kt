package io.xpatch.ui.components
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.PaddingValues
import io.xpatch.R
import io.xpatch.ui.util.LocalTopBarPadding
import top.yukonga.miuix.kmp.basic.PullToRefresh
@Composable
internal fun PullRefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    topPadding: Dp = LocalTopBarPadding.current,
    content: @Composable () -> Unit,
) {
    PullToRefresh(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        contentPadding = PaddingValues(top = topPadding),
        refreshTexts = listOf(
            stringResource(R.string.pull_refresh_pull),
            stringResource(R.string.pull_refresh_release),
            stringResource(R.string.pull_refresh_refreshing),
            stringResource(R.string.pull_refresh_complete),
        ),
        content = content,
    )
}
