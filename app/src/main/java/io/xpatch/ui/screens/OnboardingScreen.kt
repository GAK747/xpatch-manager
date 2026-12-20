package io.xpatch.ui.screens
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.xpatch.R
import io.xpatch.data.ManagerServices
import io.xpatch.data.PermissionCenter
import io.xpatch.data.ShellStatus
import io.xpatch.ui.components.XpPrimaryButton
import io.xpatch.ui.components.XpTag
import io.xpatch.ui.util.rememberShowMessage
import top.yukonga.miuix.kmp.basic.Text
import io.xpatch.ui.theme.ControlHeight
import io.xpatch.ui.theme.ShapeTokens
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
@Composable
internal fun OnboardingScreen(
    onAcceptDisclaimer: () -> Unit,
    onComplete: () -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val showMessage = rememberShowMessage()
    var step by remember { mutableIntStateOf(0) }
    var deniedRuntime by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val items = remember(refreshTick) {
        val channel = ManagerServices.of(context).registry.refresh()
        PermissionCenter.required(
            context,
            shellAvailable = channel.available,
            shellGranted = channel.granted,
            shellStatus = channel.status,
        )
    }
    val runtimeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.any { granted -> !granted }) deniedRuntime = true
        refreshTick++
    }

    fun handleItem(item: PermissionCenter.Item) {
        when (item.kind) {
            PermissionCenter.Kind.RUNTIME ->
                runtimeLauncher.launch(PermissionCenter.storageRuntimePermissions())

            PermissionCenter.Kind.PRIVILEGED -> {
                val registry = ManagerServices.of(context).registry
                registry.requestPermission { granted ->
                    if (!granted) {
                        val state = registry.state.value
                        when {
                            state.status == ShellStatus.NOT_INSTALLED -> {
                                if (!PermissionCenter.openShizuku(context)) {
                                    showMessage(context.getString(R.string.msg_shizuku_store_not_found))
                                }
                            }

                            !registry.managerInstalled -> showMessage(context.getString(R.string.shell_not_installed_current_user))

                            state.available -> showMessage(context.getString(R.string.shell_no_permission))

                            else -> showMessage(context.getString(R.string.shell_not_running))
                        }
                    }
                    refreshTick++
                }
            }

            else -> {
                PermissionCenter.openSettingsPage(context, item.id) { message ->
                    if (message != null) {
                        showMessage(message)
                    }
                }
            }
        }
    }

    val background = MiuixTheme.colorScheme.background
    Column(
        Modifier
            .fillMaxSize()
            .background(background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (step == 0) R.string.page_disclaimer_title else R.string.onboarding_permission_title),
                style = MiuixTheme.textStyles.headline1,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Text(
                (step + 1).toString() + "/2",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            if (step == 0) {
                stringResource(R.string.onboarding_disclaimer_sub)
            } else {
                stringResource(R.string.onboarding_permission_sub)
            },
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(16.dp))
        Box(Modifier.weight(1f)) {
            if (step == 0) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    DisclaimerIntroCard()
                    Spacer(Modifier.height(DisclaimerSectionSpacing))
                    DisclaimerData.sections.forEachIndexed { index, section ->
                        DisclaimerSectionHeader(index + 1, stringResource(section.titleRes))
                        Spacer(Modifier.height(DisclaimerSectionSpacing))
                        DisclaimerParagraphs(section)
                        Spacer(Modifier.height(DisclaimerSectionSpacing))
                    }
                    DisclaimerFooter()
                    Spacer(Modifier.height(12.dp))
                }
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items.forEach { item ->
                        PermissionRow(
                            item = item,
                            onAction = { handleItem(item) },
                        )
                    }
                    if (deniedRuntime) {
                        Text(
                            stringResource(R.string.onboarding_denied_note),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step == 0) {
                OnboardingButton(stringResource(R.string.onboarding_disagree_exit), primary = false, Modifier.weight(1f), onClick = onExit)
                OnboardingButton(stringResource(R.string.onboarding_agree_continue), primary = true, Modifier.weight(1f)) {
                    onAcceptDisclaimer()
                    step = 1
                }
            } else {
                OnboardingButton(stringResource(R.string.action_back), primary = false, Modifier.weight(1f)) {
                    step = 0
                }
                OnboardingButton(stringResource(R.string.onboarding_get_started), primary = true, Modifier.weight(1f), onClick = onComplete)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PermissionRow(
    item: PermissionCenter.Item,
    onAction: () -> Unit,
) {
    val card = MiuixTheme.colorScheme.surfaceContainer
    val granted = item.granted
    val grantedColor = MiuixTheme.colorScheme.tertiaryContainer
    val grantedOn = MiuixTheme.colorScheme.onTertiaryContainer
    val hintColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier
            .fillMaxWidth()
            .clip(ShapeTokens.card)
            .background(card)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                item.reason,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Spacer(Modifier.width(12.dp))
        XpTag(
            text = stringResource(if (granted) R.string.settings_permission_granted else R.string.onboarding_not_granted),
            color = if (granted) grantedOn else hintColor,
            container = if (granted) grantedColor else Color.Transparent,
        )
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.width(64.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!granted) {
                OnboardingTextAction(
                    label = when (item.kind) {
                        PermissionCenter.Kind.RUNTIME -> stringResource(R.string.settings_permission_request)
                        PermissionCenter.Kind.PRIVILEGED -> stringResource(R.string.action_go_authorize)
                        else -> stringResource(R.string.onboarding_action_go_settings)
                    },
                    onClick = onAction,
                )
            }
        }
    }
}

@Composable
private fun OnboardingTextAction(label: String, onClick: () -> Unit) {
    MiuixTextButton(
        text = label,
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(
            color = Color.Transparent,
            textColor = MiuixTheme.colorScheme.primary,
        ),
    )
}

@Composable
private fun OnboardingButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    if (primary) {
        XpPrimaryButton(text = label, onClick = onClick, modifier = modifier)
    } else {
        MiuixTextButton(
            text = label,
            onClick = onClick,
            modifier = modifier.height(ControlHeight.primary),
        )
    }
}
