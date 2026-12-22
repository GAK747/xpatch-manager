package io.xpatch.data

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.FileReader

object LogLimitCleaner {

    private const val TAG = "XPatchLogLimit"

    private class Item(
        val path: String,
        val size: Long,
        val modified: Long,
        val viaShell: Boolean,
    )

    fun enforce(context: Context) {
        val settings = SettingsStore(context).load()
        if (settings.logLimitMode == LogLimitMode.UNLIMITED) return
        try {
            val services = ManagerServices.of(context)
            val store = RuntimeLogStore(context = context)
            val files = LinkedHashMap<String, Item>()
            store.listLocalFiles(emptyList()).first.forEach { info ->
                val file = File(info.path)
                files[info.path] = Item(info.path, info.size, file.lastModified(), false)
            }
            if (services.registry.canExec) {
                val shell = services.registry.shell
                val reader = RuntimeLogStore.ShellReader { command -> shell.exec(command) }
                store.listShellFiles(reader, emptyList()).forEach { info ->
                    if (!files.containsKey(info.path)) {
                        val modified = shell.exec("stat -c %Y " + ShellQuote.quote(info.path))
                            ?.trim()?.toLongOrNull()?.times(1000L) ?: 0L
                        files[info.path] = Item(info.path, info.size, modified, true)
                    }
                }
            }
            val ordered = files.values.sortedWith(compareBy<Item> { it.modified }.thenBy { it.path })
            when (settings.logLimitMode) {
                LogLimitMode.TOTAL_SIZE -> {
                    val limit = settings.logTotalSizeLimitMb * 1024L * 1024L
                    var total = ordered.sumOf { it.size }
                    for (item in ordered) {
                        if (total <= limit) break
                        if (delete(item, services)) total -= item.size
                    }
                }

                LogLimitMode.ENTRY_COUNT -> {
                    val counts = ordered.associateWith { lineCount(it, services) }
                    var total = counts.values.sum()
                    for (item in ordered) {
                        if (total <= settings.logEntryLimit) break
                        if (delete(item, services)) total -= counts[item] ?: 0L
                    }
                }

                LogLimitMode.FILE_COUNT -> {
                    var count = ordered.size
                    for (item in ordered) {
                        if (count <= settings.logFileCountLimit) break
                        if (delete(item, services)) count--
                    }
                }

                LogLimitMode.UNLIMITED -> Unit
            }
        } catch (error: Throwable) {
            Log.w(TAG, "enforce log limits failed", error)
        }
    }

    private fun lineCount(item: Item, services: ManagerServices): Long {
        try {
            val file = File(item.path)
            if (file.canRead()) {
                BufferedReader(FileReader(file)).use { reader ->
                    var count = 0L
                    while (reader.readLine() != null) count++
                    return count
                }
            }
            if (item.viaShell) {
                val output = services.registry.shell.exec(
                    "wc -l < " + ShellQuote.quote(item.path),
                )
                return output?.trim()?.toLongOrNull() ?: 0L
            }
        } catch (error: Throwable) {
            Log.w(TAG, "count log lines failed", error)
        }
        return 0L
    }

    private fun delete(item: Item, services: ManagerServices): Boolean {
        return try {
            if (item.viaShell) {
                val output = services.registry.shell.exec(
                    "rm -f " + ShellQuote.quote(item.path) + " && echo __ok__",
                )
                output?.contains("__ok__") == true
            } else {
                File(item.path).delete()
            }
        } catch (error: Throwable) {
            Log.w(TAG, "delete log file failed", error)
            false
        }
    }
}
