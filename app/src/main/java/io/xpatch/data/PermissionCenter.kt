package io.xpatch.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import io.xpatch.R

object PermissionCenter {

    enum class Kind { RUNTIME, SETTINGS_PAGE, PRIVILEGED, DECLARED }

    enum class Id { STORAGE, ALL_FILES, INSTALL, APP_LIST, SHIZUKU }

    data class Item(
        val id: Id,
        val title: String,
        val reason: String,
        val granted: Boolean,
        val kind: Kind,
        val shellStatus: ShellStatus? = null,
    )

    fun storageRuntimeNeeded(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

    fun storageAccessName(context: Context): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.getString(R.string.permission_all_files_name) else context.getString(R.string.permission_storage_read_name)

    fun storageAccessGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }

    fun appListVisible(context: Context): Boolean = runCatching {
        context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            0,
        ).isNotEmpty()
    }.getOrDefault(true)

    fun required(
        context: Context,
        shellAvailable: Boolean = false,
        shellGranted: Boolean = false,
        shellStatus: ShellStatus? = null,
    ): List<Item> = buildList {
        if (storageRuntimeNeeded()) {
            add(
                Item(
                    id = Id.STORAGE,
                    title = context.getString(R.string.permission_storage_title),
                    reason = context.getString(R.string.permission_storage_reason),
                    granted = storageAccessGranted(context),
                    kind = Kind.RUNTIME,
                ),
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(
                Item(
                    id = Id.ALL_FILES,
                    title = context.getString(R.string.permission_all_files_title_name),
                    reason = context.getString(R.string.permission_all_files_reason),
                    granted = storageAccessGranted(context),
                    kind = Kind.SETTINGS_PAGE,
                ),
            )
        }
        add(
            Item(
                id = Id.INSTALL,
                title = context.getString(R.string.permission_install_title),
                reason = context.getString(R.string.permission_install_reason),
                granted = context.packageManager.canRequestPackageInstalls(),
                kind = Kind.SETTINGS_PAGE,
            ),
        )
        add(
            Item(
                id = Id.APP_LIST,
                title = context.getString(R.string.permission_app_list_title),
                reason = context.getString(R.string.permission_app_list_reason),
                granted = appListVisible(context),
                kind = Kind.DECLARED,
            ),
        )
        add(
            Item(
                id = Id.SHIZUKU,
                title = "Shizuku",
                reason = when (shellStatus) {
                    ShellStatus.NOT_INSTALLED -> context.getString(R.string.permission_shizuku_not_installed)
                    ShellStatus.NOT_RUNNING -> context.getString(R.string.permission_shizuku_not_running)
                    ShellStatus.NO_PERMISSION -> context.getString(R.string.permission_shizuku_no_permission)
                    else -> context.getString(R.string.permission_shizuku_granted_reason)
                },
                granted = shellAvailable && shellGranted,
                kind = Kind.PRIVILEGED,
                shellStatus = shellStatus,
            ),
        )
    }

    fun storageRuntimePermissions(): Array<String> = when {
        Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )

        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun openSettingsPage(context: Context, id: Id, onResult: (String?) -> Unit) {
        val intents = when (id) {
            Id.ALL_FILES -> listOf(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + context.packageName),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )

            Id.INSTALL -> listOf(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.packageName),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )

            Id.STORAGE -> emptyList()

            else -> listOf(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + context.packageName),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        if (intents.isEmpty()) {
            onResult(context.getString(R.string.permission_storage_grant_hint))
            return
        }
        launchSettings(context, intents) { opened ->
            onResult(if (opened) null else context.getString(R.string.permission_open_settings_failed))
        }
    }

    private fun launchSettings(context: Context, intents: List<Intent>, onResult: (Boolean) -> Unit) {
        val services = ManagerServices.of(context)
        val userId = UserDirectory.currentUserId()
        for (intent in intents) {
            if (userId == UserDirectory.currentUserId() && runCatching { context.startActivity(intent) }.isSuccess) {
                onResult(true)
                return
            }
        }
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        var launched = false
        executor.submit {
            try {
                for (intent in intents) {
                    if (services.commands.openSettingsPage(intent, userId)) {
                        launched = true
                        break
                    }
                }
            } finally {
                android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(launched) }
                executor.shutdown()
            }
        }
    }

    fun openShizuku(context: Context): Boolean {
        val pm = context.packageManager
        SHIZUKU_PACKAGES.forEach { pkg ->
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch == null) return@forEach
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(launch) }.isSuccess) return true
        }
        val market = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=" + SHIZUKU_PACKAGES.first()),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (market.resolveActivity(pm) != null && runCatching { context.startActivity(market) }.isSuccess) {
            return true
        }
        val web = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://shizuku.rikka.app/download/"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(web) }.isSuccess
    }

    val SHIZUKU_PACKAGES = listOf("moe.shizuku.privileged.api", "rikka.shizuku.privileged.api")
}
