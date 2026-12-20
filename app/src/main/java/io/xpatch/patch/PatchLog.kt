package io.xpatch.patch

import io.xpatch.R
import java.util.Locale

class PatchLog private constructor(
    private val sink: (String) -> Unit,
    private val level: Int,
) {
    fun milestone(msg: String) = emit(LEVEL_MINIMAL, msg)

    fun step(msg: String) = emit(LEVEL_NORMAL, msg)

    fun debug(msg: String) = emit(LEVEL_VERBOSE, msg)

    fun warn(msg: String) = sink(msg)

    fun asDebugSink(): (String) -> Unit = { debug(it) }

    private fun emit(msgLevel: Int, msg: String) {
        if (msgLevel <= level) sink(msg)
    }

    companion object {
        const val LEVEL_MINIMAL = 0
        const val LEVEL_NORMAL = 1
        const val LEVEL_VERBOSE = 2

        val LEVEL_OPTIONS = listOf(
            LEVEL_MINIMAL to R.string.patch_log_level_minimal,
            LEVEL_NORMAL to R.string.patch_log_level_normal,
            LEVEL_VERBOSE to R.string.patch_log_level_verbose,
        )

        fun normalize(level: Int): Int = level.coerceIn(LEVEL_MINIMAL, LEVEL_VERBOSE)

        fun of(sink: (String) -> Unit, level: Int): PatchLog = PatchLog(sink, normalize(level))

        fun mb(bytes: Long): String {
            val kb = bytes / 1024
            return if (kb < 1024) "$kb KB" else "${kb / 1024} MB"
        }

        fun secs(ms: Long): String = "%.1fs".format(Locale.US, ms / 1000.0)
    }
}
