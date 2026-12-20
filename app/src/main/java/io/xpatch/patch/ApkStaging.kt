package io.xpatch.patch

import android.content.Context
import io.xpatch.R
import java.io.File
import java.util.UUID

internal object ApkStaging {
    const val DIRECTORY_NAME = ".xpatch-staging"
    const val STALE_AFTER_MS = 24L * 60L * 60L * 1000L
    private const val STAGING_SUFFIX = ".staging"

    fun prepare(context: Context, outputDir: File, target: File, now: Long = System.currentTimeMillis()): File {
        val directory = directory(outputDir)
        check(directory.isDirectory || directory.mkdirs() || directory.isDirectory) {
            context.getString(R.string.staging_error_create_dir, directory.absolutePath)
        }
        cleanupDirectory(directory, now, STALE_AFTER_MS)
        return File(directory, ".${target.name}.${UUID.randomUUID()}$STAGING_SUFFIX")
    }

    fun cleanup(
        context: Context,
        outputDir: File,
        now: Long = System.currentTimeMillis(),
        staleAfterMs: Long = STALE_AFTER_MS,
    ): Int {
        require(staleAfterMs >= 0) { context.getString(R.string.staging_error_negative_retention) }
        return cleanupDirectory(directory(outputDir), now, staleAfterMs)
    }

    private fun cleanupDirectory(directory: File, now: Long, staleAfterMs: Long): Int {
        if (!directory.isDirectory) return 0
        val files = directory.listFiles() ?: return 0
        var removed = 0
        for (file in files) {
            if (!file.isFile || !file.name.endsWith(STAGING_SUFFIX)) continue
            val modified = file.lastModified()
            if (modified == 0L || now < modified || now - modified < staleAfterMs) continue
            val claimed = File(directory, ".cleanup-${UUID.randomUUID()}$STAGING_SUFFIX")
            if (!file.renameTo(claimed)) continue
            if (claimed.delete()) removed++
        }
        return removed
    }

    private fun directory(outputDir: File): File = File(outputDir, DIRECTORY_NAME)
}
