package io.xpatch.patch

import android.content.Context
import io.xpatch.R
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

    fun read(context: Context, file: File): ApkZipLayout = RandomAccessFile(file, "r").use { read(context, it) }

    private fun read(context: Context, file: RandomAccessFile): ApkZipLayout {
        val length = file.length()
        check(length >= EOCD_SIZE) { context.getString(R.string.zip_error_too_small) }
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
        check(eocdIndex >= 0) { context.getString(R.string.zip_error_missing_eocd) }
        val eocdOffset = tailStart + eocdIndex
        val eocdSize = (length - eocdOffset).toInt()
        check(eocdSize in EOCD_SIZE..MAX_EOCD_SIZE) { context.getString(R.string.zip_error_eocd_length) }
        val diskNumber = readU16(tail, eocdIndex + 4)
        val directoryDiskNumber = readU16(tail, eocdIndex + 6)
        val entriesOnDisk = readU16(tail, eocdIndex + 8)
        val entryCount = readU16(tail, eocdIndex + 10)
        val directorySize = readU32(tail, eocdIndex + 12)
        val directoryOffset = readU32(tail, eocdIndex + 16)
        check(diskNumber == 0 && directoryDiskNumber == 0 && entriesOnDisk == entryCount) {
            context.getString(R.string.zip_error_multi_volume)
        }
        check(entryCount > 0) { context.getString(R.string.zip_error_no_entries) }
        check(directorySize != U32_MAX && directoryOffset != U32_MAX) { context.getString(R.string.zip_error_zip64_unsupported) }
        check(directoryOffset > 0 && directorySize > 0) { context.getString(R.string.zip_error_central_abnormal) }
        check(directoryOffset <= eocdOffset && directorySize == eocdOffset - directoryOffset) {
            context.getString(R.string.zip_error_central_eocd_mismatch)
        }

        val centralHeader = ByteArray(CENTRAL_SIZE)
        val localHeader = ByteArray(LOCAL_SIZE)
        val entries = ArrayList<String>(entryCount)
        val seenNames = HashSet<String>(entryCount)
        var position = 0L
        var parsed = 0
        while (position < directorySize) {
            check(directorySize - position >= CENTRAL_SIZE) { context.getString(R.string.zip_error_central_record_corrupt) }
            val recordOffset = directoryOffset + position
            file.seek(recordOffset)
            file.readFully(centralHeader)
            check(readInt(centralHeader, 0) == CENTRAL_SIG) { context.getString(R.string.zip_error_central_record_corrupt) }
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
            check(payloadSize <= directorySize - position - CENTRAL_SIZE) { context.getString(R.string.zip_error_central_record_oob) }
            check(nameLength > 0) { context.getString(R.string.zip_error_entry_name_missing) }
            check(flags and FLAG_ENCRYPTED == 0) { context.getString(R.string.zip_error_encrypted_unsupported) }
            check(entryDisk == 0) { context.getString(R.string.zip_error_multi_volume) }
            check(method == STORED || method == DEFLATED) { context.getString(R.string.zip_error_compression_unsupported) }
            check(compressedSize != U32_MAX && uncompressedSize != U32_MAX && localOffset != U32_MAX) {
                context.getString(R.string.zip_error_zip64_unsupported)
            }
            file.seek(recordOffset + CENTRAL_SIZE)
            val nameBytes = ByteArray(nameLength)
            file.readFully(nameBytes)
            val name = String(nameBytes, Charsets.UTF_8)
            check(seenNames.add(name)) { context.getString(R.string.zip_error_duplicate_name, name) }
            verifyLocalEntry(
                context = context,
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
        check(parsed == entryCount) { context.getString(R.string.zip_error_entry_count_mismatch) }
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
        context: Context,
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
        check(localOffset <= directoryOffset - LOCAL_SIZE) { context.getString(R.string.zip_error_entry_offset_oob, name) }
        file.seek(localOffset)
        file.readFully(localHeader)
        check(readInt(localHeader, 0) == LOCAL_SIG) { context.getString(R.string.zip_error_local_header_corrupt, name) }
        val localFlags = readU16(localHeader, 6)
        val localMethod = readU16(localHeader, 8)
        val localCrc = readU32(localHeader, 14)
        val localCompressedSize = readU32(localHeader, 18)
        val localUncompressedSize = readU32(localHeader, 22)
        val localNameLength = readU16(localHeader, 26)
        val localExtraLength = readU16(localHeader, 28)
        check(localFlags == flags) { context.getString(R.string.zip_error_flags_mismatch, name) }
        check(localMethod == method) { context.getString(R.string.zip_error_method_mismatch, name) }
        if (flags and FLAG_DATA_DESCRIPTOR == 0) {
            check(
                localCrc == crc &&
                    localCompressedSize == compressedSize &&
                    localUncompressedSize == uncompressedSize,
            ) { context.getString(R.string.zip_error_length_crc_mismatch, name) }
        } else {
            check(localCrc == 0L || localCrc == crc) { context.getString(R.string.zip_error_entry_crc_mismatch, name) }
            check(localCompressedSize == 0L || localCompressedSize == compressedSize) {
                context.getString(R.string.zip_error_compressed_length_mismatch, name)
            }
            check(localUncompressedSize == 0L || localUncompressedSize == uncompressedSize) {
                context.getString(R.string.zip_error_uncompressed_length_mismatch, name)
            }
        }
        check(localNameLength == nameBytes.size) { context.getString(R.string.zip_error_name_length_mismatch, name) }
        val dataStart = localOffset + LOCAL_SIZE + localNameLength + localExtraLength
        check(dataStart <= directoryOffset) { context.getString(R.string.zip_error_data_oob, name) }
        check(compressedSize <= directoryOffset - dataStart) { context.getString(R.string.zip_error_data_oob, name) }
        file.seek(localOffset + LOCAL_SIZE)
        val localName = ByteArray(localNameLength)
        file.readFully(localName)
        check(localName.contentEquals(nameBytes)) { context.getString(R.string.zip_error_name_mismatch, name) }
        if (method == STORED) {
            check(compressedSize == uncompressedSize) { context.getString(R.string.zip_error_stored_length_mismatch, name) }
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
