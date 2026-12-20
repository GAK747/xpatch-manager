package io.xpatch.data

import android.content.Context
import io.xpatch.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.CRC32

object CrashCatalog {

    private const val ROOT_DIR = "crash"
    private const val OWN_DIR = "own"
    private const val HOST_DIR = "host"
    private const val XCR_SUFFIX = ".xcr"
    private const val TIME_PATTERN = "MM-dd HH:mm:ss"
    private const val MAX_RECORD_BYTES = 256 * 1024
    private val VALID_KINDS = setOf("java", "native", "anr", "exit", "startup")

    private val MILLIS_PREFIX = Regex("^(\\d{13})-")
    private val STAMP_PREFIX = Regex("^(\\d{8}-\\d{6}-\\d{3})-")

    data class Usage(
        val ownCount: Int,
        val ownBytes: Long,
        val hostCount: Int,
        val hostBytes: Long,
    ) {
        val count: Int get() = ownCount + hostCount
        val bytes: Long get() = ownBytes + hostBytes
        val empty: Boolean get() = count == 0
    }

    fun root(context: Context): File = File(context.noBackupFilesDir, ROOT_DIR)

    fun ownRoot(context: Context): File = File(root(context), OWN_DIR)

    fun hostRoot(context: Context): File = File(root(context), HOST_DIR)

    fun load(context: Context): List<CrashReport> {
        val autoRemoved = CrashStore.autoRemovedNames(context)
        return CrashStore.crashFiles(context)
            .map { file -> marked(read(context, file), file.name, autoRemoved) }
            .sortedByDescending { timeOf(it) }
    }

    private fun marked(report: CrashReport, name: String, autoRemoved: Set<String>): CrashReport =
        if (autoRemoved.contains(name)) report.copy(autoRemoved = true) else report

    fun read(context: Context, file: File): CrashReport = read(file) { context.getString(it) }

    fun read(file: File, strings: (Int) -> String): CrashReport {
        val path = file.path
        if (file.length() > MAX_RECORD_BYTES) {
            return CrashReport(path, timeOfPath(path), "unreadable", strings(R.string.crash_kind_unreadable), emptyList(), "",
                false, "record too large")
        }
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrElse { error ->
            return CrashReport(path, timeOfPath(path), "unreadable", strings(R.string.crash_title_unreadable_file), emptyList(), "",
                false, format(strings, R.string.crash_read_failed, error.message ?: strings(R.string.error_unknown)))
        }
        if (!file.name.endsWith(XCR_SUFFIX)) {
            return CrashReport(path, timeOfPath(path), "text", strings(R.string.crash_kind_text), emptyList(), text, true)
        }
        return parseXcr(strings, text, path)
    }

    private fun parseXcr(strings: (Int) -> String, text: String, path: String): CrashReport {
        val all = text.trimEnd('\n').split("\n")
        if (all.size < 3 || all[all.size - 1] != "XCR1-END") {
            return CrashReport(path, timeOfPath(path), "unreadable", strings(R.string.crash_kind_unreadable), emptyList(), "",
                false, "missing end marker")
        }
        val lengthLine = all[all.size - 2]
        val crcLine = all[all.size - 3]
        if (!lengthLine.startsWith("bytes=") || !crcLine.startsWith("crc32=")) {
            return CrashReport(path, timeOfPath(path), "unreadable", strings(R.string.crash_kind_unreadable), emptyList(), "",
                false, "bad footer")
        }
        val lines = all.subList(0, all.size - 3)
        val prefix = lines.joinToString("\n") + "\n"
        val prefixBytes = prefix.toByteArray(Charsets.UTF_8)
        val expectedLength = lengthLine.substringAfter("=").toLongOrNull()
        if (expectedLength == null || expectedLength != prefixBytes.size.toLong()) {
            return CrashReport(path, timeOfPath(path), "unreadable", strings(R.string.crash_kind_unreadable), emptyList(), "",
                false, "length mismatch")
        }
        val checksum = CRC32()
        checksum.update(prefixBytes)
        val expectedCrc = crcLine.substringAfter("=").toLongOrNull(16)
        if (expectedCrc == null || expectedCrc != checksum.value) {
            return CrashReport(path, timeOfPath(path), "unreadable", strings(R.string.crash_kind_unreadable), emptyList(), "",
                false, "crc mismatch")
        }
        if (lines.isEmpty() || !lines[0].startsWith("XCR1 ")) {
            return CrashReport(path, timeOfPath(path), "unreadable", strings(R.string.crash_kind_unreadable), emptyList(), "",
                false, "bad magic")
        }
        val kind = lines[0].substring(5).trim()
        if (kind !in VALID_KINDS) {
            return CrashReport(path, timeOfPath(path), "unreadable", strings(R.string.crash_kind_unreadable), emptyList(), "",
                false, "unknown kind")
        }
        val values = LinkedHashMap<String, String>()
        var index = 1
        while (index < lines.size && lines[index] != "---") {
            val line = lines[index]
            val eq = line.indexOf('=')
            if (eq > 0) values[line.substring(0, eq)] = line.substring(eq + 1)
            index++
        }
        if (index >= lines.size) {
            return CrashReport(path, timeOfPath(path), "unreadable", strings(R.string.crash_kind_unreadable), emptyList(), "",
                false, "missing separator")
        }
        val body = lines.subList(index + 1, lines.size).joinToString("\n")
        val time = values["time"]?.toLongOrNull() ?: timeOfPath(path)
        return CrashReport(
            path = path,
            timeMillis = time,
            kind = kind,
            title = titleOf(strings, kind, values),
            fields = values.map { CrashField(it.key, fieldLabel(strings, it.key), it.value) },
            body = body,
            readable = true,
        )
    }

    private fun format(strings: (Int) -> String, id: Int, vararg args: Any): String =
        String.format(strings(id), *args)

    private fun titleOf(strings: (Int) -> String, kind: String, values: Map<String, String>): String = when (kind) {
        "java" -> format(
            strings,
            R.string.crash_title_java,
            values["exception"]?.substringAfterLast('.') ?: "Throwable",
        )
        "native" -> format(
            strings,
            R.string.crash_title_native,
            signalName(strings, values["signal"]?.toLongOrNull() ?: 0L),
        )
        "anr" -> strings(R.string.crash_title_anr)
        "exit" -> format(
            strings,
            R.string.crash_title_exit,
            reasonName(strings, values["reason"]?.toIntOrNull() ?: 0),
        )
        "startup" -> format(
            strings,
            R.string.crash_title_startup,
            values["lastStage"] ?: strings(R.string.crash_stage_unknown),
        )
        else -> kindName(strings, kind)
    }

    fun kindName(context: Context, kind: String): String = kindName({ context.getString(it) }, kind)

    private fun kindName(strings: (Int) -> String, kind: String): String = strings(
        when (kind) {
            "java" -> R.string.crash_kind_java
            "native" -> R.string.crash_kind_native
            "anr" -> R.string.crash_kind_anr
            "exit" -> R.string.crash_kind_exit
            "startup" -> R.string.crash_kind_startup
            "text" -> R.string.crash_kind_text
            else -> R.string.crash_kind_unreadable
        },
    )

    fun fieldLabel(context: Context, key: String): String = fieldLabel({ context.getString(it) }, key)

    private fun fieldLabel(strings: (Int) -> String, key: String): String {
        val res = when (key) {
            "time" -> R.string.crash_field_time
            "pid" -> R.string.crash_field_pid
            "tid" -> R.string.crash_field_tid
            "process" -> R.string.crash_field_process
            "thread" -> R.string.crash_field_thread
            "sdk" -> R.string.crash_field_sdk
            "abi" -> R.string.crash_field_abi
            "exception" -> R.string.crash_field_exception
            "message" -> R.string.crash_field_message
            "signal" -> R.string.crash_field_signal
            "sigcode" -> R.string.crash_field_sigcode
            "fault" -> R.string.crash_field_fault
            "pc" -> R.string.crash_field_pc
            "sp" -> R.string.crash_field_sp
            "fp" -> R.string.crash_field_fp
            "lr" -> R.string.crash_field_lr
            "elapsedMs" -> R.string.crash_field_elapsed_ms
            "reason" -> R.string.crash_field_reason
            "description" -> R.string.crash_field_description
            "importance" -> R.string.crash_field_importance
            "timestamp" -> R.string.crash_field_timestamp
            "lastStage" -> R.string.crash_field_last_stage
            "sinceMs" -> R.string.crash_field_since_ms
            else -> return key
        }
        return strings(res)
    }

    fun timeOf(report: CrashReport): Long =
        if (report.timeMillis > 0L) report.timeMillis else timeOfPath(report.path)

    fun timeOfPath(path: String): Long {
        val name = path.replace('\\', '/').substringAfterLast('/')
        MILLIS_PREFIX.find(name)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { return it }
        STAMP_PREFIX.find(name)?.groupValues?.getOrNull(1)?.let { stamp ->
            runCatching { SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).parse(stamp)?.time }
                .getOrNull()?.let { return it }
        }
        return runCatching { File(path).lastModified() }.getOrDefault(0L)
    }

    fun timeText(context: Context, millis: Long): String = if (millis <= 0L) {
        context.getString(R.string.crash_time_unknown)
    } else {
        SimpleDateFormat(TIME_PATTERN, Locale.US).format(Date(millis))
    }

    fun hostPackageOf(path: String): String? {
        val marker = "/" + ROOT_DIR + "/" + HOST_DIR + "/"
        val normalized = path.replace('\\', '/')
        val index = normalized.indexOf(marker)
        if (index < 0) return null
        return normalized.substring(index + marker.length).substringBefore('/').takeIf { it.isNotBlank() }
    }

    fun isOwn(path: String): Boolean = hostPackageOf(path) == null

    fun usage(context: Context): Usage {
        var ownCount = 0
        var ownBytes = 0L
        var hostCount = 0
        var hostBytes = 0L
        CrashStore.crashFiles(context).forEach { file ->
            val size = runCatching { file.length() }.getOrDefault(0L)
            if (isOwn(file.path)) {
                ownCount++
                ownBytes += size
            } else {
                hostCount++
                hostBytes += size
            }
        }
        return Usage(ownCount, ownBytes, hostCount, hostBytes)
    }

    fun signalName(context: Context, signal: Long): String = signalName({ context.getString(it) }, signal)

    private fun signalName(strings: (Int) -> String, signal: Long): String {
        val res = when (signal) {
            4L -> R.string.crash_signal_sigill
            5L -> R.string.crash_signal_sigtrap
            6L -> R.string.crash_signal_sigabrt
            7L -> R.string.crash_signal_sigbus
            8L -> R.string.crash_signal_sigfpe
            11L -> R.string.crash_signal_sigsegv
            16L -> R.string.crash_signal_sigstkflt
            31L -> R.string.crash_signal_sigsys
            else -> return format(strings, R.string.crash_signal_fallback, signal)
        }
        return strings(res)
    }

    fun reasonName(context: Context, reason: Int): String = reasonName({ context.getString(it) }, reason)

    private fun reasonName(strings: (Int) -> String, reason: Int): String {
        val res = when (reason) {
            1 -> R.string.crash_reason_exit_self
            2 -> R.string.crash_reason_signaled
            3 -> R.string.crash_reason_low_memory
            4 -> R.string.crash_reason_crash
            5 -> R.string.crash_reason_crash_native
            6 -> R.string.crash_reason_anr
            7 -> R.string.crash_reason_initialization_failure
            8 -> R.string.crash_reason_permission_change
            9 -> R.string.crash_reason_excessive_resource_usage
            10 -> R.string.crash_reason_user_requested
            11 -> R.string.crash_reason_user_stopped
            12 -> R.string.crash_reason_dependent_died
            13 -> R.string.crash_reason_other
            14 -> R.string.crash_reason_freezer
            15 -> R.string.crash_reason_package_state_change
            16 -> R.string.crash_reason_package_updated
            else -> return format(strings, R.string.crash_reason_fallback, reason)
        }
        return strings(res)
    }

    fun hex(value: Long): String = "0x" + java.lang.Long.toHexString(value)
}
