package io.xpatch.patch

import java.io.File
import java.io.RandomAccessFile

internal data class ApkZipLayout(
    val eocdOffset: Long,
    val eocdSize: Int,
    val centralDirectoryOffset: Long,
    val centralDirectorySize: Long,
    val entryCount: Int,
    val entryNames: List<String>,
)

internal object ApkZipStructure {
    private const val EOCD_SIG = 0x06054b50
    private const val CENTRAL_SIG = 0x02014b50
    private const val LOCAL_SIG = 0x04034b50
    private const val EOCD_SIZE = 22
    private const val CENTRAL_SIZE = 46
    private const val LOCAL_SIZE = 30
    private const val MAX_EOCD_SIZE = EOCD_SIZE + 0xFFFF
    private const val U32_MAX = 0xFFFFFFFFL
    private const val FLAG_ENCRYPTED = 0x0001
    private const val FLAG_DATA_DESCRIPTOR = 0x0008
    private const val STORED = 0
    private const val DEFLATED = 8
    private const val DATA_ALIGNMENT = 4L
    private const val PAGE_ALIGNMENT = 16L * 1024L

    fun read(file: File): ApkZipLayout = RandomAccessFile(file, "r").use { read(it) }

    private fun read(file: RandomAccessFile): ApkZipLayout {
        val length = file.length()
        check(length >= EOCD_SIZE) { "APK 过小" }
        val tailLength = minOf(length, MAX_EOCD_SIZE.toLong()).toInt()
        val tailStart = length - tailLength
        val tail = ByteArray(tailLength)
        file.seek(tailStart)
        file.readFully(tail)
        var eocdIndex = -1
        for (index in tailLength - EOCD_SIZE downTo 0) {
            if (readInt(tail, index) != EOCD_SIG) continue
            val commentLength = readU16(tail, index + 20)
            if (index + EOCD_SIZE + commentLength == tailLength) {
                eocdIndex = index
                break
            }
        }
        check(eocdIndex >= 0) { "APK 缺少 EOCD" }
        val eocdOffset = tailStart + eocdIndex
        val eocdSize = (length - eocdOffset).toInt()
        check(eocdSize in EOCD_SIZE..MAX_EOCD_SIZE) { "EOCD 长度异常" }
        val diskNumber = readU16(tail, eocdIndex + 4)
        val directoryDiskNumber = readU16(tail, eocdIndex + 6)
        val entriesOnDisk = readU16(tail, eocdIndex + 8)
        val entryCount = readU16(tail, eocdIndex + 10)
        val directorySize = readU32(tail, eocdIndex + 12)
        val directoryOffset = readU32(tail, eocdIndex + 16)
        check(diskNumber == 0 && directoryDiskNumber == 0 && entriesOnDisk == entryCount) {
            "不支持分卷 ZIP"
        }
        check(entryCount > 0) { "APK 没有任何条目" }
        check(directorySize != U32_MAX && directoryOffset != U32_MAX) { "不支持 ZIP64" }
        check(directoryOffset > 0 && directorySize > 0) { "中央目录异常" }
        check(directoryOffset <= eocdOffset && directorySize == eocdOffset - directoryOffset) {
            "中央目录与 EOCD 不一致"
        }

        val centralHeader = ByteArray(CENTRAL_SIZE)
        val localHeader = ByteArray(LOCAL_SIZE)
        val entries = ArrayList<String>(entryCount)
        val seenNames = HashSet<String>(entryCount)
        var position = 0L
        var parsed = 0
        while (position < directorySize) {
            check(directorySize - position >= CENTRAL_SIZE) { "中央目录记录损坏" }
            val recordOffset = directoryOffset + position
            file.seek(recordOffset)
            file.readFully(centralHeader)
            check(readInt(centralHeader, 0) == CENTRAL_SIG) { "中央目录记录损坏" }
            val flags = readU16(centralHeader, 8)
            val method = readU16(centralHeader, 10)
            val crc = readU32(centralHeader, 16)
            val compressedSize = readU32(centralHeader, 20)
            val uncompressedSize = readU32(centralHeader, 24)
            val nameLength = readU16(centralHeader, 28)
            val extraLength = readU16(centralHeader, 30)
            val commentLength = readU16(centralHeader, 32)
            val entryDisk = readU16(centralHeader, 34)
            val localOffset = readU32(centralHeader, 42)
            val payloadSize = nameLength.toLong() + extraLength + commentLength
            check(payloadSize <= directorySize - position - CENTRAL_SIZE) { "中央目录记录越界" }
            check(nameLength > 0) { "ZIP 条目缺少名称" }
            check(flags and FLAG_ENCRYPTED == 0) { "不支持加密的 ZIP 条目" }
            check(entryDisk == 0) { "不支持分卷 ZIP" }
            check(method == STORED || method == DEFLATED) { "不支持的 ZIP 压缩方式" }
            check(compressedSize != U32_MAX && uncompressedSize != U32_MAX && localOffset != U32_MAX) {
                "不支持 ZIP64"
            }
            file.seek(recordOffset + CENTRAL_SIZE)
            val nameBytes = ByteArray(nameLength)
            file.readFully(nameBytes)
            val name = String(nameBytes, Charsets.UTF_8)
            check(seenNames.add(name)) { "ZIP 条目名称重复：$name" }
            verifyLocalEntry(
                file = file,
                localHeader = localHeader,
                nameBytes = nameBytes,
                name = name,
                flags = flags,
                method = method,
                crc = crc,
                compressedSize = compressedSize,
                uncompressedSize = uncompressedSize,
                localOffset = localOffset,
                directoryOffset = directoryOffset,
            )
            entries += name
            position += CENTRAL_SIZE + payloadSize
            parsed++
        }
        check(parsed == entryCount) { "中央目录条目数不一致" }
        return ApkZipLayout(
            eocdOffset = eocdOffset,
            eocdSize = eocdSize,
            centralDirectoryOffset = directoryOffset,
            centralDirectorySize = directorySize,
            entryCount = entryCount,
            entryNames = entries,
        )
    }

    private fun verifyLocalEntry(
        file: RandomAccessFile,
        localHeader: ByteArray,
        nameBytes: ByteArray,
        name: String,
        flags: Int,
        method: Int,
        crc: Long,
        compressedSize: Long,
        uncompressedSize: Long,
        localOffset: Long,
        directoryOffset: Long,
    ) {
        check(localOffset <= directoryOffset - LOCAL_SIZE) { "条目偏移越界：$name" }
        file.seek(localOffset)
        file.readFully(localHeader)
        check(readInt(localHeader, 0) == LOCAL_SIG) { "本地文件头损坏：$name" }
        val localFlags = readU16(localHeader, 6)
        val localMethod = readU16(localHeader, 8)
        val localCrc = readU32(localHeader, 14)
        val localCompressedSize = readU32(localHeader, 18)
        val localUncompressedSize = readU32(localHeader, 22)
        val localNameLength = readU16(localHeader, 26)
        val localExtraLength = readU16(localHeader, 28)
        check(localFlags == flags) { "条目标志不一致：$name" }
        check(localMethod == method) { "条目压缩方式不一致：$name" }
        if (flags and FLAG_DATA_DESCRIPTOR == 0) {
            check(
                localCrc == crc &&
                    localCompressedSize == compressedSize &&
                    localUncompressedSize == uncompressedSize,
            ) { "条目长度或校验值不一致：$name" }
        } else {
            check(localCrc == 0L || localCrc == crc) { "条目 CRC 不一致：$name" }
            check(localCompressedSize == 0L || localCompressedSize == compressedSize) {
                "条目压缩长度不一致：$name"
            }
            check(localUncompressedSize == 0L || localUncompressedSize == uncompressedSize) {
                "条目原始长度不一致：$name"
            }
        }
        check(localNameLength == nameBytes.size) { "条目名称长度不一致：$name" }
        val dataStart = localOffset + LOCAL_SIZE + localNameLength + localExtraLength
        check(dataStart <= directoryOffset) { "条目数据越界：$name" }
        check(compressedSize <= directoryOffset - dataStart) { "条目数据越界：$name" }
        file.seek(localOffset + LOCAL_SIZE)
        val localName = ByteArray(localNameLength)
        file.readFully(localName)
        check(localName.contentEquals(nameBytes)) { "条目名称不一致：$name" }
        if (method == STORED) {
            check(compressedSize == uncompressedSize) { "存储条目长度不一致：$name" }
            val alignment = if (name.endsWith(".so")) PAGE_ALIGNMENT else DATA_ALIGNMENT
            check(dataStart % alignment == 0L) { "未对齐：$name" }
        }
    }

    private fun readInt(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun readU32(data: ByteArray, offset: Int): Long = readInt(data, offset).toLong() and 0xFFFFFFFFL

    private fun readU16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
}
