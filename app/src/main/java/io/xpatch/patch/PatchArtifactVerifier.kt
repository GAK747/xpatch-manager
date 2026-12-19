package io.xpatch.patch

import com.android.apksig.ApkVerifier
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32
import java.util.zip.ZipFile

object PatchArtifactVerifier {
    fun verify(apk: File, signed: Boolean) {
        val layout = ApkZipStructure.read(apk)
        if (signed) verifySignature(apk) else verifyUnsignedEntries(apk, layout)
    }

    fun moveAtomically(staging: File, target: File) {
        Files.move(
            staging.toPath(),
            target.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    private fun verifyUnsignedEntries(apk: File, layout: ApkZipLayout) {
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
                        "ZIP 条目 CRC 不一致：${entry.name}"
                    }
                    check(entry.size < 0 || entry.size == size) {
                        "ZIP 条目长度不一致：${entry.name}"
                    }
                }
                check(count == layout.entryCount) { "ZIP 条目数不一致" }
            }
        } catch (error: IOException) {
            throw IllegalStateException("APK 条目内容损坏：${error.message}", error)
        }
    }

    private fun verifySignature(apk: File) {
        val result = ApkVerifier.Builder(apk)
            .setMinCheckedPlatformVersion(24)
            .build()
            .verify()
        check(
            result.isVerified &&
                result.isVerifiedUsingV2Scheme &&
                result.isVerifiedUsingV3Scheme,
        ) {
            "APK V2+V3 签名验证失败：${result.errors.take(3).joinToString()}"
        }
    }
}
