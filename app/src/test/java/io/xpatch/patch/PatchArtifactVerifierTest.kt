package io.xpatch.patch

import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PatchArtifactVerifierTest {

    @Test
    fun acceptsAlignedStoredEntries() {
        val apk = File.createTempFile("xpatch-verifier-", ".apk")
        try {
            val soName = "a".repeat(16354 - ".so".length) + ".so"
            writeStoredZip(apk, soName to byteArrayOf(1, 2, 3))
            PatchArtifactVerifier.verify(apk, false)
        } finally {
            apk.delete()
        }
    }

    @Test
    fun rejectsMisalignedStoredSo() {
        val apk = File.createTempFile("xpatch-verifier-", ".apk")
        try {
            writeStoredZip(apk, "libx.so" to byteArrayOf(1, 2, 3))
            assertThrows(IllegalStateException::class.java) {
                PatchArtifactVerifier.verify(apk, false)
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun verifiesSignedReleaseApk() {
        val apk = sequenceOf(
            File("../build-app/outputs/apk/release/app-release.apk"),
            File("build-app/outputs/apk/release/app-release.apk"),
        ).firstOrNull { it.isFile }
        assumeTrue("release apk not built", apk != null)
        PatchArtifactVerifier.verify(apk!!, true)
    }

    @Test
    fun verifiesPatchedV2V3Sample() {
        val apk = sequenceOf(
            File("../../work/apk/aweme-lite-patched-v4.apk"),
            File("../work/apk/aweme-lite-patched-v4.apk"),
        ).firstOrNull { it.isFile }
        assumeTrue("patched sample not available", apk != null)
        PatchArtifactVerifier.verify(apk!!, true)
    }

    private fun writeStoredZip(apk: File, vararg entries: Pair<String, ByteArray>) {
        ZipOutputStream(apk.outputStream().buffered()).use { zip ->
            for ((name, data) in entries) {
                val crc = CRC32().apply { update(data) }
                val entry = ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = data.size.toLong()
                    compressedSize = data.size.toLong()
                    this.crc = crc.value
                }
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
        }
    }
}
