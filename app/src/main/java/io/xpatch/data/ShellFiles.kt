package io.xpatch.data

import android.content.Context
import android.os.Environment
import io.xpatch.R
import java.io.File
import java.io.RandomAccessFile

class ShellFiles(
    context: Context,
    private val registry: ShellRegistry,
) {

    private val appContext = AppLanguage.localizedContext(context.applicationContext)

    fun readText(path: String, maxBytes: Int): String? {
        val file = File(path)
        if (file.isFile) {
            return try {
                tailText(file, maxBytes)
            } catch (e: java.io.IOException) {
                throw java.io.IOException(appContext.getString(R.string.shell_file_read_failed, path), e)
            }
        }
        if (!registry.canExec) return null
        return registry.shell.readText(path, maxBytes)?.takeIf { it.isNotEmpty() }
    }

    fun writeText(path: String, content: String): Boolean {
        val file = File(path)
        if (file.isFile && runCatching { file.readText() }.getOrNull() == content) {
            return true
        }
        return try {
            writeAtomic(file, content)
            true
        } catch (e: java.io.IOException) {
            if (!registry.canExec) throw e
            writeViaShell(file, content)
        }
    }

    private fun writeAtomic(file: File, content: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.absolutePath + ".tmp")
        try {
            tmp.writeText(content)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } finally {
            if (tmp.isFile) tmp.delete()
        }
    }

    fun externalRoot(userId: Int): File =
        if (userId == UserDirectory.currentUserId()) {
            Environment.getExternalStorageDirectory()
        } else {
            File("/storage/emulated/$userId")
        }

    private fun writeViaShell(target: File, content: String): Boolean {
        val dir = target.parentFile?.absolutePath ?: return false
        val tmp = target.absolutePath + ".tmp"
        var marker = XPATCH_EOF + System.nanoTime().toString(36)
        while (content.contains(marker)) {
            marker = XPATCH_EOF + System.nanoTime().toString(36)
        }
        val command = buildString {
            append("mkdir -p ").append(ShellQuote.quote(dir))
            append(" && cat > ").append(ShellQuote.quote(tmp)).append(" <<'").append(marker).append("'\n")
            append(content).append("\n").append(marker)
            append(" && mv -f ").append(ShellQuote.quote(tmp)).append(' ').append(ShellQuote.quote(target.absolutePath))
            append(" && echo XPATCH_OK")
        }
        val output = registry.shell.exec(command)
        return output != null && output.contains(XPATCH_OK)
    }

    private companion object {
        const val XPATCH_OK = "XPATCH_OK"
        const val XPATCH_EOF = "XPATCH_EOF"

    }
}

internal fun tailText(file: File, maxBytes: Int): String? {
    RandomAccessFile(file, "r").use { raf ->
        val length = raf.length()
        if (length <= 0L) return null
        val start = (length - maxBytes).coerceAtLeast(0L)
        val size = (length - start).toInt()
        if (size <= 0) return null
        val bytes = ByteArray(size)
        raf.seek(start)
        raf.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }
}
