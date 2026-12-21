package io.xpatch
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.xpatch.R
import io.xpatch.data.AppLanguage
import io.xpatch.data.CrashStore
import io.xpatch.data.DiagLog
import io.xpatch.data.PermissionCenter
import io.xpatch.data.ScopeFileWriter
import io.xpatch.data.SettingsStore
import io.xpatch.ui.components.DialogAction
import io.xpatch.ui.components.XPatchDialog
import io.xpatch.ui.screens.MainScaffold
import io.xpatch.ui.theme.XPatchTheme
import io.xpatch.ui.util.showMessage
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme
class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.localizedContext(newBase))
    }

    private var storageGranted by mutableStateOf(true)
    private var onboardingDone by mutableStateOf(false)
    private var onlineTaskRequest by mutableIntStateOf(-1)

    private var scopeSyncThread: Thread? = null

    private fun handleIntent(intent: Intent?) {
        val taskId = intent?.getLongExtra(
            io.xpatch.notify.AppNotifications.EXTRA_ONLINE_TASK,
            -1L,
        ) ?: -1L
        if (taskId > 0L) {
            onlineTaskRequest = taskId.toInt()
            intent?.removeExtra(io.xpatch.notify.AppNotifications.EXTRA_ONLINE_TASK)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashStore.migrateLegacy(this)
        CrashStore.install(this)
        DiagLog.install(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        io.xpatch.notify.AppNotifications.ensureChannels(this)
        io.xpatch.data.RestartCenter.init(this)
        requestNotificationPermissionIfNeeded()
        val settingsStore = SettingsStore(this)
        val initialSettings = settingsStore.load()
        onboardingDone = initialSettings.onboardingDone
        setContent {
            var themeMode by remember { mutableIntStateOf(initialSettings.themeMode) }
            var themeColor by remember { mutableStateOf(initialSettings.themeColor) }
            var customSeed by remember { mutableLongStateOf(initialSettings.customSeed) }
            var useDynamicColor by remember { mutableStateOf(initialSettings.useDynamicColor) }
            var useMonet by remember { mutableStateOf(initialSettings.useMonet) }
            var paletteStyle by remember { mutableStateOf(initialSettings.paletteStyle) }
            var colorSpec by remember { mutableStateOf(initialSettings.colorSpec) }
            var oledDark by remember { mutableStateOf(initialSettings.oledDark) }
            XPatchTheme(
                themeMode = themeMode,
                themeColor = themeColor,
                customSeed = customSeed,
                useDynamicColor = useDynamicColor,
                useMonet = useMonet,
                paletteStyle = paletteStyle,
                colorSpec = colorSpec,
                oledDark = oledDark,
            ) {
                MainScaffold(
                    onlineTaskRequest = onlineTaskRequest,
                    onOnlineTaskHandled = { onlineTaskRequest = -1 },
                    onThemeModeChange = { mode ->
                        settingsStore.setThemeMode(mode)
                        themeMode = mode
                    },
                    onThemeColorChange = { color ->
                        themeColor = color
                    },
                    onCustomSeedChange = { seed ->
                        customSeed = seed
                    },
                    onUseDynamicColorChange = { enabled ->
                        useDynamicColor = enabled
                    },
                    onUseMonetChange = { enabled ->
                        useMonet = enabled
                    },
                    onPaletteStyleChange = { style ->
                        paletteStyle = style
                    },
                    onColorSpecChange = { spec ->
                        colorSpec = spec
                    },
                    onOledDarkChange = { enabled ->
                        oledDark = enabled
                    },
                    onOnboardingDone = { onboardingDone = true },
                )
                if (onboardingDone) {
                    StorageAccessGate(
                        granted = { storageGranted },
                        onOpenSettings = { openAllFilesSettings() },
                        onDismiss = { storageGranted = true },
                    )
                }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
        storageGranted = granted
        if (granted) {
            val running = scopeSyncThread
            if (running == null || !running.isAlive) {
                scopeSyncThread = Thread {
                    runCatching {
                        Thread.sleep(3000)
                        ScopeFileWriter(AppLanguage.localizedContext(applicationContext)).syncAll { message ->
                            DiagLog.add(1, 27)
                        }
                    }
                }.also { it.start() }
            }
        }
    }

    private fun openAllFilesSettings() {
        PermissionCenter.openSettingsPage(this, PermissionCenter.Id.ALL_FILES) { message ->
            if (message != null) showMessage(message)
        }
    }
}

@Composable
private fun StorageAccessGate(
    granted: () -> Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!granted()) {
        AllFilesAccessDialog(onOpenSettings = onOpenSettings, onDismiss = onDismiss)
    }
}

@Composable
private fun AllFilesAccessDialog(onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    XPatchDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.perm_all_files_title),
        actions = listOf(
            DialogAction(stringResource(R.string.perm_all_files_later), onClick = onDismiss),
            DialogAction(stringResource(R.string.perm_all_files_grant), onClick = onOpenSettings),
        ),
    ) {
        MiuixText(
            stringResource(R.string.permission_all_files_reason),
            style = MiuixTheme.textStyles.body2,
        )
    }
}
