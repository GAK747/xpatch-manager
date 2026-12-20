package io.xpatch.patch

import android.content.Context
import io.xpatch.R
import io.xpatch.data.ManagerServices
import io.xpatch.data.ShellQuote
import io.xpatch.data.UserDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

class SilentInstaller(
    private val context: Context,
    private val services: ManagerServices = ManagerServices.of(context),
) {

    sealed interface Result {
        data class Success(val message: String) : Result
        data class Failure(val message: String) : Result
        data object Unavailable : Result
    }

    suspend fun install(
        apk: File,
        packageName: String,
        users: Collection<Int> = emptyList(),
    ): Result = withContext(Dispatchers.IO) {
        services.registry.refresh()
        if (!services.registry.state.value.available) return@withContext Result.Unavailable
        if (!services.registry.canExec) {
            val granted = requestPermission()
            if (!granted) return@withContext Result.Failure(context.getString(R.string.silent_error_not_granted_fallback))
        }
        val targets = resolveTargets(users)
        val source = readableByShell(apk)
            ?: return@withContext Result.Failure(context.getString(R.string.silent_error_unreadable_fallback))
        val failures = ArrayList<String>()
        val installed = ArrayList<Int>()
        targets.forEach { userId ->
            val output = services.commands.exec(
                "pm install -r -t -d --user $userId " + ShellQuote.quote(source.absolutePath),
            )
            if (output != null && output.contains("Success")) {
                installed += userId
            } else {
                failures += context.getString(R.string.text_pair_colon, describeUser(userId), failureDetail(output))
            }
        }
        cleanupStaged(source)
        when {
            failures.isEmpty() -> Result.Success(successMessage(packageName, installed))
            installed.isEmpty() -> Result.Failure(failures.joinToString("\n"))
            else -> Result.Success(
                successMessage(packageName, installed) + context.getString(R.string.silent_partial_failed, failures.joinToString("\n")),
            )
        }
    }

    suspend fun installForceOverwrite(
        apk: File,
        packageName: String,
    ): Result = withContext(Dispatchers.IO) {
        services.registry.refresh()
        if (!services.registry.state.value.available) return@withContext Result.Unavailable
        if (!services.registry.canExec) {
            val granted = requestPermission()
            if (!granted) return@withContext Result.Failure(context.getString(R.string.silent_error_not_granted_overwrite))
        }
        val source = readableByShell(apk)
            ?: return@withContext Result.Failure(context.getString(R.string.silent_error_unreadable))

        try {
            val wasInstalled = installedForCurrentUser(packageName)
            if (wasInstalled == null) {
                return@withContext Result.Failure(
                    context.getString(R.string.silent_error_install_state_unknown, packageName),
                )
            }
            if (wasInstalled) {
                val uninstallOutput = services.commands.exec(
                    "pm uninstall -k --user " + UserDirectory.currentUserId() + " " + ShellQuote.quote(packageName),
                )
                if (installedForCurrentUser(packageName) == true) {
                    return@withContext Result.Failure(
                        context.getString(R.string.silent_error_uninstall_failed, packageName, failureDetail(uninstallOutput)),
                    )
                }
            }

            val output = services.commands.exec(
                "pm install -r -t -d --user " + UserDirectory.currentUserId() + " " +
                    ShellQuote.quote(source.absolutePath),
            )
            when {
                output == null -> Result.Failure(context.getString(R.string.silent_error_overwrite_no_response))
                output.contains("Success") ->
                    Result.Success(context.getString(R.string.silent_success_overwrite, packageName))

                else -> Result.Failure(
                    if (wasInstalled) {
                        context.getString(R.string.silent_error_reinstall_failed, failureDetail(output))
                    } else {
                        context.getString(R.string.silent_error_overwrite_failed, failureDetail(output))
                    },
                )
            }
        } finally {
            cleanupStaged(source)
        }
    }

    fun installExisting(packageName: String, userId: Int): Boolean = runCatching {
        val output = services.commands.exec(
            "pm install-existing --user $userId " + ShellQuote.quote(packageName),
        )
        output != null && (output.contains("installed for user") || output.contains("Success"))
    }.getOrDefault(false)

    fun blockReason(): String {
        val state = services.registry.state.value
        return when {
            !state.available -> context.getString(R.string.silent_block_not_detected)
            !state.granted -> context.getString(R.string.silent_block_not_granted)
            else -> ""
        }
    }

    private suspend fun requestPermission(): Boolean = suspendCancellableCoroutine { cont ->
        services.registry.requestPermission { granted -> cont.resume(granted) }
    }

    private fun resolveTargets(users: Collection<Int>): List<Int> {
        val requested = users.filter { it >= 0 }.toSortedSet()
        return if (requested.isEmpty()) listOf(UserDirectory.currentUserId()) else requested.toList()
    }

    private fun describeUser(userId: Int): String = UserDirectory.labelOf(context, userId)

    private fun successMessage(packageName: String, users: List<Int>): String =
        if (users.size == 1 && users.first() == UserDirectory.currentUserId()) {
            context.getString(R.string.silent_success, packageName)
        } else {
            context.getString(R.string.silent_success_users, packageName, users.joinToString(context.getString(R.string.list_sep)) { describeUser(it) })
        }

    private fun readableByShell(apk: File): File? {
        if (!apk.isFile) return null
        val dir = File(context.getExternalFilesDir(null), "install-staging").apply { mkdirs() }
        val staged = File(dir, PREFIX + System.currentTimeMillis() + ".apk")
        runCatching { apk.copyTo(staged, overwrite = true) }.getOrNull() ?: return null

        val tmpPath = "/data/local/tmp/" + staged.name
        services.commands.exec("cp " + ShellQuote.quote(staged.absolutePath) + " " + ShellQuote.quote(tmpPath))
        val verified = services.commands.exec("test -f " + ShellQuote.quote(tmpPath) + " && echo OK")
        staged.delete()
        return if (verified?.contains("OK") == true) File(tmpPath) else null
    }

    private fun cleanupStaged(source: File) {
        val path = source.absolutePath
        if (!path.startsWith("/data/local/tmp/")) return
        services.commands.exec("rm -f " + ShellQuote.quote(path))
    }

    private fun installedForCurrentUser(packageName: String): Boolean? {
        val listed = services.commands.exec(
            "pm list packages --user " + UserDirectory.currentUserId() + " " + ShellQuote.quote(packageName),
        )
            ?: return null
        return listed.lineSequence()
            .map { it.trim().removePrefix("package:").trim() }
            .any { it == packageName }
    }

    private fun failureDetail(output: String?): String {
        val lines = output.orEmpty()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        return lines.firstOrNull { it.startsWith("Failure") }
            ?: lines.firstOrNull { it.contains("Exception", true) || it.contains("Error", true) }
            ?: lines.firstOrNull()
            ?: context.getString(R.string.error_unknown)
    }

    private companion object {
        const val PREFIX = "xpinstall-"
    }
}
