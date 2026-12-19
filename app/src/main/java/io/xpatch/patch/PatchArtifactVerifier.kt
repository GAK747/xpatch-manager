package io.xpatch.patch

import com.android.apksig.ApkVerifier
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32
import java.util.zip.ZipFile

object PatchArtifactVerifier {
    private const val EOCD_SIG = 0x06054b50
    private const val CENTRAL_SIG = 0x02014b50
    private const val LOCAL_SIG = 0x04034b50
    private const val EOCD_SIZE = 22
    private const val CENTRAL_SIZE = 46
    private const val LOCAL_SIZE = 30

    fun verify(apk: File, signed: Boolean) {
        verifyZip(apk)
        verifyStoredAlignment(apk)
        if (signed) verifySignature(apk)
    }

    fun moveAtomically(staging: File, target: File) {
        Files.move(
            staging.toPath(),
            target.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    private fun verifyZip(apk: File) {
        ZipFile(apk).use { zip ->
            val entries = zip.entries()
            val buffer = ByteArray(256 * 1024)
            var count = 0
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                count++
                if (entry.isDirectory) continue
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
                check(entry.crc < 0 || entry.crc == crc.value) { "ZIP 条目 CRC 不一致：${entry.name}" }
                check(entry.size < 0 || entry.size == size) { "ZIP 条目长度不一致：${entry.name}" }
            }
            check(count > 0) { "APK 没有任何条目" }
        }
    }

    private fun verifyStoredAlignment(apk: File) {
        val length = apk.length()
        check(length >= EOCD_SIZE) { "APK 过小" }
        val window = minOf(length, 0xFFFFL + EOCD_SIZE).toInt()
        val tail = ByteArray(window)
        RandomAccessFile(apk, "r").use { file ->
            file.seek(length - window)
            file.readFully(tail)
            var eocd = -1
            for (index in window - EOCD_SIZE downTo 0) {
                if (readI32(tail, index) != EOCD_SIG) continue
                val comment = readU16(tail, index + 20)
                if (index + EOCD_SIZE + comment == window) {
                    eocd = index
                    break
                }
            }
            check(eocd >= 0) { "APK 缺少 EOCD" }
            val count = readU16(tail, eocd + 10)
            val directorySize = readU32(tail, eocd + 12)
            val directoryOffset = readU32(tail, eocd + 16)
            check(directorySize > 0 && directoryOffset + directorySize <= length) { "中央目录异常" }
            val directory = ByteArray(directorySize.toInt())
            file.seek(directoryOffset)
            file.readFully(directory)
            val header = ByteArray(LOCAL_SIZE)
            var position = 0
            var parsed = 0
            while (position + CENTRAL_SIZE <= directory.size) {
                check(readI32(directory, position) == CENTRAL_SIG) { "中央目录记录损坏" }
                val method = readU16(directory, position + 10)
                val nameLength = readU16(directory, position + 28)
                val extraLength = readU16(directory, position + 30)
                val commentLength = readU16(directory, position + 32)
                val localOffset = readU32(directory, position + 42)
                val name = String(directory, position + CENTRAL_SIZE, nameLength, Charsets.UTF_8)
                if (method == 0) {
                    file.seek(localOffset)
                    file.readFully(header)
                    check(readI32(header, 0) == LOCAL_SIG) { "本地文件头损坏：$name" }
                    val dataOffset = localOffset + LOCAL_SIZE + readU16(header, 26) + readU16(header, 28)
                    val alignment = if (name.endsWith(".so")) 16 * 1024 else 4
                    check(dataOffset % alignment == 0L) { "未对齐：$name" }
                }
                position += CENTRAL_SIZE + nameLength + extraLength + commentLength
                parsed++
            }
            check(position == directory.size) { "中央目录尾部存在多余数据" }
            check(parsed == count) { "中央目录条目数不一致" }
        }
    }

    private fun verifySignature(apk: File) {
        val v2 = ApkVerifier.Builder(apk)
            .setMinCheckedPlatformVersion(24)
            .setMaxCheckedPlatformVersion(27)
            .build()
            .verify()
        check(v2.isVerified && v2.isVerifiedUsingV2Scheme) {
            "APK V2 签名验证失败：${v2.errors.take(3).joinToString()}"
        }
        val v3 = ApkVerifier.Builder(apk)
            .setMinCheckedPlatformVersion(28)
            .build()
            .verify()
        check(v3.isVerified && v3.isVerifiedUsingV3Scheme) {
            "APK V3 签名验证失败：${v3.errors.take(3).joinToString()}"
        }
    }

    private fun readI32(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun readU32(data: ByteArray, offset: Int): Long = readI32(data, offset).toLong() and 0xFFFFFFFFL

    private fun readU16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
}
