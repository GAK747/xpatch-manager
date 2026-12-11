package io.xpatch.ui.screens

import io.xpatch.data.CrashReport
import io.xpatch.data.RuntimeLogStore
import io.xpatch.data.RuntimeLogStore.Entry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LogsUiTest {

    private val first = Entry(
        id = "a",
        timeMillis = 1L,
        day = "2026-01-01",
        timeText = "08:00:00",
        module = "storage",
        target = "test.app",
        message = "read started",
        detail = "",
        sourcePath = "storage.log",
        byteOffset = 0,
    )
    private val second = first.copy(id = "b", timeMillis = 2L, day = "2026-01-02", message = "idle")
    private val third = second.copy(id = "c", timeMillis = 3L, message = "read failed", detail = "timeout")
    private val loaded = listOf(second, first, third)

    @Test
    fun runtimeExportsKeepFilteredLoadedAndFullStreamsSeparate() = runBlocking {
        val options = runtimeOptions(loaded, "read") { write -> write("older records") }
        assertEquals(listOf(true, true, true), options.map { it.hasContent })
        val streams = options.map { option ->
            val lines = mutableListOf<String>()
            requireNotNull(option.stream) { "Missing runtime stream" }.invoke { lines += it }
            lines
        }
        assertEquals(listOf(third.fullText, first.fullText), streams[0])
        assertEquals(loaded.map { it.fullText }, streams[1])
        assertEquals(listOf("older records"), streams[2])
    }

    @Test
    fun runtimeOptionsReflectMatchesLoadedEntriesAndFullExportAvailability() {
        assertEquals(listOf(true, true), runtimeOptions(loaded).map { it.hasContent })
        assertEquals(listOf(false, true), runtimeOptions(loaded, "missing").map { it.hasContent })
        val fullOnly = runtimeOptions(emptyList()) { write -> write("older records") }
        assertEquals(listOf(false, false, true), fullOnly.map { it.hasContent })
    }

    @Test
    fun crashExportsArchiveOnlyReportsInTheirScope() = runBlocking {
        val selected = listOf(CrashReport.OwnText("app.txt", 1L, "timeout"))
        val reports = selected + CrashReport.Unreadable("host.xpcr", "truncated")
        val archived = mutableListOf<List<CrashReport>>()
        fun options(filtered: List<CrashReport>, all: List<CrashReport>) = buildExportOptions(
            tab = LogsTab.Crashes,
            matched = 0,
            ordered = emptyList(),
            totalLoaded = 0,
            loadedEntries = emptyList(),
            filteredCrashes = filtered,
            allCrashes = all,
            store = RuntimeLogStore(userId = 0),
            crashArchive = { scope, name ->
                archived += scope
                File(name)
            },
        )

        assertEquals(listOf(false, false), options(emptyList(), emptyList()).map { it.hasContent })
        assertEquals(listOf(false, true), options(emptyList(), reports).map { it.hasContent })
        val exports = options(selected, reports)
        assertEquals(listOf(true, true), exports.map { it.hasContent })
        exports.forEach { assertEquals(File(it.fileName), requireNotNull(it.archive).invoke()) }
        assertEquals(listOf(selected, reports), archived)
    }

    @Test
    fun timelineShowsOneHeadingPerConsecutiveDayInTimeOrder() {
        val rows = buildRows(logs(loaded), LogViewMode.Timeline)
        assertEquals(
            listOf(
                LogRow.Day(third.day, ""),
                LogRow.EntryRow(third, "", false),
                LogRow.EntryRow(second, "", false),
                LogRow.Day(first.day, ""),
                LogRow.EntryRow(first, "", false),
            ),
            rows,
        )
    }

    @Test
    fun missingLogFailureKeepsTheEntireLongFileName() = runBlocking {
        val path = "x".repeat(128) + "-missing.log"
        val file = RuntimeLogStore.FileCursor(path, first.target, first.module, cursor = 1L)
        val cursor = RuntimeLogStore.LogCursor(listOf(file), mutableListOf())
        val failure = RuntimeLogStore(userId = 0).loadNextPage(cursor).failures.single()
        assertTrue(failure.reason, failure.reason.contains(path))
    }

    private fun logs(entries: List<Entry>, query: String = "") = filterLogs(
        entries, emptyMap(), query, LogLayer.All, emptySet(), GroupOrder.LayerFirst, TimeOrder.NewestFirst,
    )

    private fun runtimeOptions(
        entries: List<Entry>,
        query: String = "",
        fullExport: (suspend ((String) -> Unit) -> Unit)? = null,
    ): List<LogExportOption> {
        val base = logs(entries, query)
        return buildExportOptions(
            tab = LogsTab.Runtime,
            matched = base.matched,
            ordered = base.ordered,
            totalLoaded = entries.size,
            loadedEntries = entries,
            filteredCrashes = emptyList(),
            allCrashes = emptyList(),
            store = RuntimeLogStore(userId = 0),
            crashArchive = { _, _ -> error("Unexpected crash archive") },
            fullExport = fullExport,
        )
    }
}
