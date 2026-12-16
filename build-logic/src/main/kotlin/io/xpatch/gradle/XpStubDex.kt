package io.xpatch.gradle

import java.io.File
import java.security.MessageDigest

object XpStubDex {
    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        return hex(digest.digest())
    }

    fun tail(text: String, limit: Int = 1600): String =
        if (text.length <= limit) text else "…" + text.takeLast(limit)
}
