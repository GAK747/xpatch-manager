package io.xpatch.patch

import android.content.Context
import com.android.apksig.ApkVerifier
import io.xpatch.R
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32
import java.util.zip.ZipFile

object PatchArtifactVerifier {
    fun verify(context: Context, apk: File, signed: Boolean) {
        val layout = ApkZipStructure.read(context, apk)
        if (signed) verifySignature(context, apk) else verifyUnsignedEntries(context, apk, layout)
    }

    fun moveAtomically(staging: File, target: File) {
        Files.move(
            staging.toPath(),
            target.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    private fun verifyUnsignedEntries(context: Context, apk: File, layout: ApkZipLayout) {
        try {
            ZipFile(apk).use { zip ->
                val entries = zip.entries()
                val buffer = ByteArray(256 * 1024)
                var count = 0
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    count++
                    val crc = CRC32()
                    var size = 0L
                    zip.getInputStream(entry).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            crc.update(buffer, 0, read)
                            size += read
                        }
                    }
                    check(entry.crc < 0 || entry.crc == crc.value) {
                        context.getString(R.string.verify_error_crc_mismatch, entry.name)
                    }
                    check(entry.size < 0 || entry.size == size) {
                        context.getString(R.string.verify_error_size_mismatch, entry.name)
                    }
                }
                check(count == layout.entryCount) { context.getString(R.string.verify_error_entry_count) }
            }
        } catch (error: IOException) {
            throw IllegalStateException(context.getString(R.string.verify_error_corrupt, error.message.orEmpty()), error)
        }
    }

    private fun verifySignature(context: Context, apk: File) {
        val result = ApkVerifier.Builder(apk)
            .setMinCheckedPlatformVersion(24)
            .build()
            .verify()
        check(
            result.isVerified &&
                result.isVerifiedUsingV2Scheme &&
                result.isVerifiedUsingV3Scheme,
        ) {
            context.getString(R.string.verify_error_signature, result.errors.take(3).joinToString())
        }
    }
}
