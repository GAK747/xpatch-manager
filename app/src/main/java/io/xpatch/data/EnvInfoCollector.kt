package io.xpatch.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import io.xpatch.BuildConfig
import io.xpatch.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object EnvInfoCollector {

    fun collect(context: Context, extras: Map<String, String> = emptyMap()): String = buildString {
        appendLine(context.getString(R.string.env_info_title))
        appendLine(
            context.getString(
                R.string.env_info_generated_at,
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
            ),
        )
        appendLine()
        appendLine(context.getString(R.string.env_info_section_app))
        appendLine(context.getString(R.string.env_info_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
        appendLine(context.getString(R.string.env_info_package, context.packageName))
        appendLine()
        appendLine(context.getString(R.string.env_info_section_device))
        appendLine(context.getString(R.string.env_info_brand, Build.BRAND))
        appendLine(context.getString(R.string.env_info_manufacturer, Build.MANUFACTURER))
        appendLine(context.getString(R.string.env_info_model, Build.MODEL))
        appendLine(context.getString(R.string.env_info_device, Build.DEVICE, Build.PRODUCT))
        appendLine()
        appendLine(context.getString(R.string.env_info_section_system))
        appendLine(context.getString(R.string.env_info_android, Build.VERSION.RELEASE, Build.VERSION.SDK_INT))
        appendLine(context.getString(R.string.env_info_security_patch, Build.VERSION.SECURITY_PATCH))
        appendLine(context.getString(R.string.env_info_fingerprint, Build.FINGERPRINT))
        appendLine(
            context.getString(
                R.string.env_info_kernel,
                System.getProperty("os.version") ?: context.getString(R.string.env_info_unknown),
            ),
        )
        appendLine(
            context.getString(
                R.string.env_info_vm,
                System.getProperty("java.vm.name").orEmpty(),
                System.getProperty("java.vm.version").orEmpty(),
            ),
        )
        appendLine(context.getString(R.string.env_info_abi, Build.SUPPORTED_ABIS.joinToString(", ")))
        appendLine()
        appendLine(context.getString(R.string.env_info_section_display))
        val metrics = context.resources.displayMetrics
        appendLine(context.getString(R.string.env_info_resolution, metrics.widthPixels, metrics.heightPixels))
        appendLine(context.getString(R.string.env_info_density, metrics.densityDpi, metrics.density.toString()))
        appendLine()
        appendLine(context.getString(R.string.env_info_section_permissions))
        appendLine(
            context.getString(
                R.string.env_info_all_files_access,
                context.getString(
                    if (
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
                    ) {
                        R.string.env_info_granted
                    } else {
                        R.string.env_info_not_granted
                    },
                ),
            ),
        )
        appendLine(
            context.getString(
                R.string.env_info_install_unknown_apps,
                context.getString(
                    if (context.packageManager.canRequestPackageInstalls()) {
                        R.string.env_info_granted
                    } else {
                        R.string.env_info_not_granted
                    },
                ),
            ),
        )
        if (PermissionCenter.storageRuntimeNeeded()) {
            val read = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            appendLine(
                context.getString(
                    R.string.env_info_storage_read_runtime,
                    context.getString(if (read) R.string.env_info_granted else R.string.env_info_not_granted),
                ),
            )
        }
        appendLine()
        appendLine(context.getString(R.string.env_info_section_settings))
        val settings = SettingsStore(context).load()
        appendLine(context.getString(R.string.env_info_hook_core, settings.hookCore.label))
        appendLine(context.getString(R.string.env_info_signature_bypass_level, settings.signatureBypassLevel))
        appendLine(context.getString(R.string.env_info_sig_mode, describeSigMode(context, settings)))
        appendLine(context.getString(R.string.env_info_force_overwrite, onOff(context, settings.forceOverwrite)))
        appendLine(context.getString(R.string.env_info_inject_signature, onOff(context, settings.injectSignature)))
        appendLine(context.getString(R.string.env_info_file_provider, onOff(context, settings.fileProvider)))
        appendLine()
        if (extras.isNotEmpty()) {
            appendLine(context.getString(R.string.env_info_section_runtime))
            extras.forEach { (key, value) -> appendLine(key + ": " + value) }
            appendLine()
        }
        appendLine(context.getString(R.string.env_info_section_crash))
        val crash = CrashStore.lastCrashSummary(context)
        if (crash == null) {
            appendLine(context.getString(R.string.env_info_no_crash))
        } else {
            appendLine(crash)
        }
    }

    private fun onOff(context: Context, value: Boolean): String =
        context.getString(if (value) R.string.env_info_on else R.string.env_info_off)

    private fun describeSigMode(context: Context, settings: ManagerSettings): String =
        context.getString(
            R.string.env_info_sig_mode_detail,
            context.getString(SettingsStore.sigModeLabelRes(settings.sigMode)),
            settings.sigMode,
            settings.signatureBypassLevel,
        )
}
