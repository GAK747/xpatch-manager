package io.xpatch.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import io.xpatch.R

class ShellCommands(
    context: Context,
    private val registry: ShellRegistry,
) {

    private val appContext = AppLanguage.localizedContext(context.applicationContext)

    val canExec: Boolean get() = registry.canExec

    fun exec(command: String): String? {
        if (!canExec) return null
        return registry.shell.exec(command)
    }

    fun reader(): ((String) -> String?)? =
        if (!canExec) null else { command -> exec(command) }

    fun fileReader(): ((String, Int) -> String?)? =
        if (!canExec) {
            null
        } else {
            { path, maxBytes -> registry.shell.readText(path, maxBytes) }
        }

    fun installedPackages(userId: Int): Set<String>? {
        val output = exec("pm list packages --user $userId") ?: return null
        return output.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").trim() }
            .filter { it.isNotEmpty() }
            .toSet()
            .takeIf { it.isNotEmpty() }
    }

    fun packageInstalledIn(packageName: String, userId: Int): Boolean {
        val listed = exec("pm list packages --user $userId " + ShellQuote.quote(packageName)) ?: return false
        return listed.lineSequence()
            .map { it.trim().removePrefix("package:").trim() }
            .any { it == packageName }
    }

    fun ensurePackageForUser(packageName: String, userId: Int): Boolean {
        if (packageInstalledIn(packageName, userId)) return true
        exec("pm install-existing --user $userId " + ShellQuote.quote(packageName))
        return packageInstalledIn(packageName, userId)
    }

    fun forceStop(packageName: String, userId: Int): Boolean {
        val output = exec("am force-stop --user $userId " + ShellQuote.quote(packageName))
        return output == null || !output.contains("Error", ignoreCase = true)
    }

    fun launch(packageName: String, userId: Int): Boolean {
        if (userId == UserDirectory.currentUserId()) {
            val intent = appContext.packageManager.getLaunchIntentForPackage(packageName)
                ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            return runCatching { appContext.startActivity(intent) }.isSuccess
        }
        val output = exec(
            "monkey -p " + ShellQuote.quote(packageName) +
                " --user $userId -c android.intent.category.LAUNCHER 1",
        )
        return output != null && !output.contains("No activities found")
    }

    fun restart(packageName: String, userId: Int): Boolean {
        val stopped = forceStop(packageName, userId)
        return stopped && launch(packageName, userId)
    }

    fun dexopt(packageName: String): Boolean {
        if (!canExec) return false
        val output = exec("cmd package compile -m speed -f " + ShellQuote.quote(packageName))
        return output == null || !output.contains("Error", ignoreCase = true)
    }

    fun dexoptBlockReason(userId: Int): String? =
        if (userId == UserDirectory.currentUserId()) {
            null
        } else {
            appContext.getString(R.string.shell_dexopt_blocked_multi_user)
        }

    fun openAppDetails(packageName: String): Boolean {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { appContext.startActivity(intent) }.isSuccess
    }

    fun openSettingsPage(intent: Intent, userId: Int): Boolean {
        if (userId == UserDirectory.currentUserId()) {
            if (runCatching { appContext.startActivity(intent) }.isSuccess) return true
        }
        val action = intent.action ?: return false
        val command = buildString {
            append("am start --user ").append(userId)
            append(" -a ").append(ShellQuote.quote(action))
            intent.component?.let { append(" -n ").append(ShellQuote.quote(it.flattenToShortString())) }
            intent.data?.let { append(" -d ").append(ShellQuote.quote(it.toString())) }
            if (intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0) append(" -f 0x10000000")
        }
        val output = exec(command) ?: return false
        return !output.contains("Error", ignoreCase = true) &&
            !output.contains("Exception", ignoreCase = true)
    }
}
