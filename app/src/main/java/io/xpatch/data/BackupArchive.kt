package io.xpatch.data

import android.content.Context
import android.os.Environment
import io.xpatch.BuildConfig
import io.xpatch.R
import io.xpatch.patch.PatchService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupArchive(private val context: Context) {

    enum class Scope(val key: String, val titleRes: Int, val detailRes: Int) {
        SETTINGS("settings", R.string.backup_category_settings_title, R.string.backup_category_settings_summary),
        SCOPE("scope", R.string.backup_category_scope_title, R.string.backup_category_scope_summary),
        SIGNATURES("signatures", R.string.backup_category_signatures_title, R.string.backup_category_signatures_summary),
        HISTORY("history", R.string.backup_category_history_title, R.string.backup_category_history_summary),
        ARTIFACTS("artifacts", R.string.backup_category_artifacts_title, R.string.backup_category_artifacts_summary),
        LOGS("logs", R.string.backup_category_logs_title, R.string.backup_category_logs_summary),
        RUNTIME("runtime", R.string.backup_category_runtime_title, R.string.backup_category_runtime_summary),
        CACHE("cache", R.string.backup_category_cache_title, R.string.backup_category_cache_summary),
        ;

        companion object {
            fun of(key: String): Scope? = entries.firstOrNull { it.key == key }

            fun ofKeys(keys: Collection<String>): Set<Scope> =
                entries.filterTo(LinkedHashSet()) { it.key in keys }

            val default: Set<Scope>
                get() = linkedSetOf(SETTINGS, SCOPE, SIGNATURES, HISTORY, LOGS, CACHE)
        }
    }

    data class Usage(val bytes: Long, val files: Int)

    data class Result(val bytes: Long, val entries: Int, val skipped: List<String>)

    data class Preview(
        val createdAt: Long,
        val versionName: String,
        val scopes: List<Scope>,
        val counts: Map<String, Int>,
    )

    data class RestoreResult(
        val ok: Boolean,
        val summary: String,
        val warnings: List<String>,
    )

    fun usage(scopes: Set<Scope>): Map<Scope, Usage> = plan(scopes).usage()

    fun defaultFileName(): String =
        "xpatch-backup-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
            .format(java.util.Date()) + ".zip"

    suspend fun inspect(file: File): Preview? = withContext(Dispatchers.IO) {
        manifestOf(file)
    }

    suspend fun write(
        sink: OutputStream,
        scopes: Set<Scope>,
        onProgress: (String) -> Unit = {},
    ): Result = withContext(Dispatchers.IO) {
        require(scopes.isNotEmpty()) { context.getString(R.string.backup_require_one) }
        val planned = plan(scopes)
        val skipped = ArrayList<String>()
        skipped += planned.failures
        val used = HashSet<String>()
        var bytes = 0L
        var entries = 0
        val zip = ZipOutputStream(BufferedOutputStream(sink, BUFFER))

        fun uniqueEntry(name: String): String {
            if (used.add(name)) return name
            val dot = name.lastIndexOf('.')
            val stem = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var index = 1
            var candidate = "$stem($index)$ext"
            while (!used.add(candidate)) {
                index++
                candidate = "$stem($index)$ext"
            }
            return candidate
        }

        fun putText(name: String, text: String) {
            val data = text.toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry(uniqueEntry(name)))
            zip.write(data)
            zip.closeEntry()
            bytes += data.size
            entries++
        }

        fun putFile(name: String, file: File) {
            if (!file.isFile || !file.canRead()) {
                skipped += name
                return
            }
            val readable = runCatching { file.inputStream().use { it.read() } }.isSuccess
            if (!readable) {
                skipped += name
                return
            }
            zip.putNextEntry(ZipEntry(uniqueEntry(name)))
            try {
                file.inputStream().buffered(BUFFER).use { input -> input.copyTo(zip) }
                zip.closeEntry()
                bytes += file.length()
                entries++
            } catch (error: Throwable) {
                skipped += name
                runCatching { zip.closeEntry() }
            }
        }

        try {
            onProgress(context.getString(R.string.backup_writing_manifest))
            putText(MANIFEST, manifest(scopes, planned.counts()).toString(2))
            planned.settings?.let {
                onProgress(context.getString(R.string.backup_writing_settings))
                putText(SETTINGS_DOC, it)
            }
            planned.scopeDoc?.let {
                onProgress(context.getString(R.string.backup_writing_scope_module))
                putText(SCOPE_DOC, it)
            }
            planned.signatures?.let {
                onProgress(context.getString(R.string.backup_writing_signatures))
                putText(SIGNATURES_DOC, it)
            }
            planned.signatureBins.forEach { file ->
                putFile(SIGNATURES_PREFIX + safeName(file.name), file)
            }
            planned.history?.let {
                onProgress(context.getString(R.string.backup_writing_history))
                putText(HISTORY_DOC, it)
            }
            if (planned.artifacts.isNotEmpty()) {
                onProgress(context.getString(R.string.backup_writing_artifacts, planned.artifacts.size))
                planned.artifacts.forEach { artifact ->
                    putFile(ARTIFACTS_PREFIX + artifact.recordId + "/" + safeName(artifact.file.name), artifact.file)
                }
            }
            planned.crashes.forEach { (entry, file) ->
                putFile(CRASH_PREFIX + entry, file)
            }
            if (planned.runtime.isNotEmpty()) {
                onProgress(context.getString(R.string.backup_writing_runtime, planned.runtime.size))
                planned.runtime.forEach { entry -> putFile(entry.relative, entry.file) }
            }
            planned.cacheIndex?.let {
                onProgress(context.getString(R.string.backup_writing_cache))
                putText(CACHE_INDEX_DOC, it)
            }
            planned.readmes.forEach { file ->
                putFile(README_PREFIX + safeName(file.name), file)
            }
            zip.finish()
            zip.flush()
        } finally {
            runCatching { zip.close() }
        }
        Result(bytes = bytes, entries = entries, skipped = skipped)
    }

    suspend fun restore(file: File, onProgress: (String) -> Unit = {}): RestoreResult =
        withContext(Dispatchers.IO) {
            if (manifestOf(file) == null) {
                return@withContext RestoreResult(false, context.getString(R.string.backup_not_xpatch), emptyList())
            }
            val temp = File(context.cacheDir, "backup-restore").apply {
                deleteRecursively()
                mkdirs()
            }
            val warnings = ArrayList<String>()
            val summary = ArrayList<String>()
            try {
                onProgress(context.getString(R.string.backup_unpacking))
                val extracted = extract(file, temp)
                val missingDocs = extracted.missing.count { !it.startsWith(RUNTIME_PREFIX) }
                if (missingDocs > 0) {
                    warnings += context.getString(R.string.backup_unpack_failed, missingDocs)
                }
                val config = ConfigBackup(context)

                fun textOf(entry: String): String? =
                    extracted.files[entry]?.let { runCatching { it.readText() }.getOrNull() }

                textOf(SETTINGS_DOC)?.let { text ->
                    onProgress(context.getString(R.string.backup_restoring_settings))
                    runCatching { JSONObject(text) }
                        .onSuccess { summary += context.getString(R.string.backup_summary_settings, config.importSettings(it)) }
                        .onFailure { warnings += context.getString(R.string.backup_warning_settings, it.message ?: context.getString(R.string.backup_format_invalid)) }
                }

                textOf(SCOPE_DOC)?.let { text ->
                    onProgress(context.getString(R.string.backup_restoring_scope))
                    runCatching { config.importScope(JSONObject(text)) }
                        .onSuccess { summary += it }
                        .onFailure { warnings += context.getString(R.string.backup_warning_scope, it.message ?: context.getString(R.string.backup_format_invalid)) }
                }

                textOf(SIGNATURES_DOC)?.let { text ->
                    onProgress(context.getString(R.string.backup_restoring_signatures))
                    val bins = HashMap<String, ByteArray>()
                    extracted.files.forEach { (entry, staged) ->
                        if (!entry.startsWith(SIGNATURES_PREFIX) || !entry.endsWith(BIN_SUFFIX)) return@forEach
                        val id = entry.removePrefix(SIGNATURES_PREFIX).removeSuffix(BIN_SUFFIX)
                        runCatching { staged.readBytes() }.getOrNull()?.let { bins[id] = it }
                    }
                    val document = runCatching { JSONObject(text) }.getOrNull()
                    if (document == null) {
                        warnings += context.getString(R.string.backup_warning_signatures_invalid)
                    } else {
                        val requested = document.optJSONArray("profiles")?.length() ?: 0
                        runCatching { config.importSignatures(document, bins) }
                            .onSuccess { restored ->
                                summary += context.getString(R.string.backup_summary_signatures, restored)
                                if (restored < requested) {
                                    warnings += context.getString(R.string.backup_warning_signatures_missing, requested - restored)
                                }
                            }
                            .onFailure { warnings += context.getString(R.string.backup_warning_signatures, it.message ?: context.getString(R.string.backup_unable_restore)) }
                    }
                }

                val historyText = textOf(HISTORY_DOC)
                if (historyText != null) {
                    onProgress(context.getString(R.string.backup_restoring_history))
                    val artifacts = extracted.artifacts
                    runCatching {
                        val count = PatchHistoryStore(context).restoreFrom(historyText) { record ->
                            restoreArtifact(record, artifacts[record.id], warnings)
                        }
                        summary += context.getString(R.string.backup_summary_history, count)
                    }.onFailure {
                        warnings += context.getString(R.string.backup_warning_history, it.message ?: context.getString(R.string.backup_format_invalid))
                        artifacts.values.forEach { staged -> runCatching { staged.delete() } }
                    }
                } else if (extracted.artifacts.isNotEmpty()) {
                    extracted.artifacts.values.forEach { runCatching { it.delete() } }
                    warnings += context.getString(R.string.backup_artifacts_without_history)
                }

                val crashes = HashMap<String, ByteArray>()
                extracted.files.forEach { (entry, staged) ->
                    if (!entry.startsWith(CRASH_PREFIX)) return@forEach
                    val name = entry.removePrefix(CRASH_PREFIX)
                    if (name.isBlank()) return@forEach
                    runCatching { staged.readBytes() }.getOrNull()?.let { crashes[name] = it }
                }
                if (crashes.isNotEmpty()) {
                    summary += context.getString(R.string.backup_summary_crash, CrashStore.restore(context, crashes))
                }

                textOf(CACHE_INDEX_DOC)?.let { text ->
                    onProgress(context.getString(R.string.backup_restoring_cache))
                    val repo = RepoStore(context)
                    var failed = 0
                    if (!runCatching { repo.restoreIndex(text) }.getOrDefault(false)) failed++
                    runCatching { repo.readmeDirectory().mkdirs() }
                    extracted.files.forEach { (entry, staged) ->
                        if (!entry.startsWith(README_PREFIX)) return@forEach
                        val name = entry.removePrefix(README_PREFIX)
                        if (name.isBlank() || name.contains('/')) return@forEach
                        val ok = runCatching {
                            File(repo.readmeDirectory(), name).writeBytes(staged.readBytes())
                        }.isSuccess
                        if (!ok) failed++
                    }
                    if (failed > 0) warnings += context.getString(R.string.backup_warning_cache_written, failed)
                    summary += context.getString(R.string.backup_summary_cache)
                }

                if (extracted.hasRuntime) {
                    summary += context.getString(R.string.backup_summary_runtime_only)
                }

                onProgress(context.getString(R.string.backup_finalizing))
                RestoreResult(
                    ok = warnings.isEmpty(),
                    summary = if (summary.isEmpty()) context.getString(R.string.backup_nothing_to_restore) else summary.joinToString(" · "),
                    warnings = warnings,
                )
            } catch (error: Throwable) {
                RestoreResult(
                    ok = false,
                    summary = context.getString(R.string.failure_restore_failed, error.message ?: context.getString(R.string.backup_read_file_failed)),
                    warnings = warnings,
                )
            } finally {
                runCatching { temp.deleteRecursively() }
            }
        }

    private fun restoreArtifact(
        record: PatchRecord,
        source: File?,
        warnings: MutableList<String>,
    ): PatchRecord {
        if (source == null || !source.isFile) return record
        if (record.apkSize > 0 && source.length() != record.apkSize) {
            warnings += context.getString(R.string.backup_warning_artifact_size, record.label.ifBlank { record.packageName })
            runCatching { source.delete() }
            return record
        }
        return record.copy(
            apkPath = source.absolutePath,
            apkSize = source.length(),
            apkModified = source.lastModified(),
        )
    }

    private class Extracted(
        val files: Map<String, File>,
        val artifacts: Map<String, File>,
        val missing: List<String>,
        val hasRuntime: Boolean,
    )

    private class BackupLimitException(message: String) : Exception(message)

    private fun extract(file: File, root: File): Extracted {
        val files = LinkedHashMap<String, File>()
        val artifacts = HashMap<String, File>()
        val missing = ArrayList<String>()
        var hasRuntime = false
        var total = 0L
        var count = 0
        try {
            ZipInputStream(file.inputStream().buffered(BUFFER)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.name.startsWith(RUNTIME_PREFIX)) {
                        count++
                        if (count > MAX_ENTRIES) error(context.getString(R.string.backup_too_many_entries, MAX_ENTRIES))
                    }
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }
                    val name = entryTargetName(entry.name)
                    if (name == null) {
                        zip.closeEntry()
                        continue
                    }
                    if (name.startsWith(RUNTIME_PREFIX)) {
                        hasRuntime = true
                        zip.closeEntry()
                        continue
                    }
                    val budget = MAX_BYTES - total
                    val isArtifact = name.startsWith(ARTIFACTS_PREFIX)
                    val recordId: String
                    val target: File
                    if (isArtifact) {
                        val rest = name.removePrefix(ARTIFACTS_PREFIX)
                        recordId = rest.substringBefore('/', "")
                        val fileName = rest.substringAfter('/', "").substringAfterLast('/')
                        if (recordId.isBlank() || fileName.isBlank()) {
                            zip.closeEntry()
                            continue
                        }
                        val dir = PatchService(context).outputDir().apply { mkdirs() }
                        target = uniqueTarget(dir, fileName)
                    } else {
                        recordId = ""
                        target = File(root, name)
                        target.parentFile?.mkdirs()
                    }
                    val written = runCatching { copyEntry(zip, target, budget) }.getOrElse { error ->
                        runCatching { target.delete() }
                        missing += name
                        if (error is BackupLimitException) throw error
                        -1L
                    }
                    if (written >= 0) {
                        total += written
                        if (isArtifact) artifacts[recordId] = target else files[name] = target
                    }
                    zip.closeEntry()
                }
            }
        } catch (error: Throwable) {
            artifacts.values.forEach { runCatching { it.delete() } }
            throw error
        }
        return Extracted(files, artifacts, missing, hasRuntime)
    }

    private fun copyEntry(zip: ZipInputStream, target: File, budget: Long): Long {
        var written = 0L
        target.outputStream().buffered(BUFFER).use { out ->
            val buffer = ByteArray(BUFFER)
            var read = zip.read(buffer)
            while (read > 0) {
                written += read
                if (written > budget) {
                    throw BackupLimitException(context.getString(R.string.backup_too_large, MAX_BYTES / 1024 / 1024))
                }
                out.write(buffer, 0, read)
                read = zip.read(buffer)
            }
        }
        return written
    }

    private fun readEntryText(zip: ZipInputStream, limit: Int): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (out.size() < limit) {
            val read = zip.read(buffer, 0, buffer.size.coerceAtMost(limit - out.size()))
            if (read <= 0) break
            out.write(buffer, 0, read)
        }
        return out.toString("UTF-8")
    }

    private fun manifestOf(file: File): Preview? = runCatching {
        ZipInputStream(file.inputStream().buffered(BUFFER)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == MANIFEST) {
                    return@use previewOf(JSONObject(readEntryText(zip, MAX_MANIFEST)))
                }
                zip.closeEntry()
            }
            null
        }
    }.getOrNull()

    private fun previewOf(json: JSONObject): Preview {
        val array = json.optJSONArray("scopes") ?: JSONArray()
        val keys = buildList { for (index in 0 until array.length()) add(array.optString(index)) }
        val counts = HashMap<String, Int>()
        json.optJSONObject("counts")?.let { source ->
            source.keys().forEach { key -> counts[key] = source.optInt(key) }
        }
        return Preview(
            createdAt = json.optLong("createdAt"),
            versionName = json.optString("appVersion"),
            scopes = Scope.ofKeys(keys).toList(),
            counts = counts,
        )
    }

    private fun manifest(scopes: Set<Scope>, counts: Map<String, Int>): JSONObject =
        JSONObject().apply {
            put("format", FORMAT)
            put("version", FORMAT_VERSION)
            put("app", "XPatch")
            put("appVersion", BuildConfig.VERSION_NAME)
            put("createdAt", System.currentTimeMillis())
            put("scopes", JSONArray(scopes.map { it.key }))
            put("counts", JSONObject(HashMap<String, Any>(counts)))
        }

    private fun entryTargetName(name: String): String? {
        val clean = name.replace('\\', '/').trimStart('/')
        if (clean.isBlank()) return null
        if (clean.split('/').any { it == ".." || it.isBlank() }) return null
        return clean
    }

    private fun uniqueTarget(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "$stem($index)$ext")
            index++
        }
        return candidate
    }

    private fun safeName(name: String): String {
        val clean = name.replace(UNSAFE_NAME, "_").trim()
        return clean.ifBlank { "file" }
    }

    private class RuntimeLog(val relative: String, val file: File)

    private data class Artifact(val recordId: String, val file: File)

    private data class Planned(
        val settings: String?,
        val scopeDoc: String?,
        val signatures: String?,
        val signatureBins: List<File>,
        val history: String?,
        val artifacts: List<Artifact>,
        val crashes: List<Pair<String, File>>,
        val runtime: List<RuntimeLog>,
        val failures: List<String>,
        val cacheIndex: String?,
        val readmes: List<File>,
    ) {
        fun counts(): Map<String, Int> = buildMap {
            put(Scope.SETTINGS.key, if (settings == null) 0 else 1)
            put(Scope.SCOPE.key, if (scopeDoc == null) 0 else 1)
            put(Scope.SIGNATURES.key, signatureBins.size + if (signatures == null) 0 else 1)
            put(Scope.HISTORY.key, if (history == null) 0 else 1)
            put(Scope.ARTIFACTS.key, artifacts.size)
            put(Scope.LOGS.key, crashes.size)
            put(Scope.RUNTIME.key, runtime.size)
            put(Scope.CACHE.key, readmes.size + (if (cacheIndex == null) 0 else 1))
        }

        fun usage(): Map<Scope, Usage> = buildMap {
            put(Scope.SETTINGS, Usage(settings?.toByteArray()?.size?.toLong() ?: 0L, if (settings == null) 0 else 1))
            put(Scope.SCOPE, Usage(scopeDoc?.toByteArray()?.size?.toLong() ?: 0L, if (scopeDoc == null) 0 else 1))
            put(
                Scope.SIGNATURES,
                Usage(
                    signatureBins.sumOf { it.length() } + (signatures?.toByteArray()?.size?.toLong() ?: 0L),
                    signatureBins.size + if (signatures == null) 0 else 1,
                ),
            )
            put(Scope.HISTORY, Usage(history?.toByteArray()?.size?.toLong() ?: 0L, if (history == null) 0 else 1))
            put(Scope.ARTIFACTS, Usage(artifacts.sumOf { it.file.length() }, artifacts.size))
            put(
                Scope.LOGS,
                Usage(crashes.sumOf { it.second.length() }, crashes.size),
            )
            put(Scope.RUNTIME, Usage(runtime.sumOf { it.file.length() }, runtime.size))
            put(
                Scope.CACHE,
                Usage(
                    readmes.sumOf { it.length() } + (cacheIndex?.toByteArray()?.size?.toLong() ?: 0L),
                    readmes.size + if (cacheIndex == null) 0 else 1,
                ),
            )
        }
    }

    private fun plan(scopes: Set<Scope>): Planned {
        val config = ConfigBackup(context)
        val signatureStore = SignatureStore(context)
        val historyStore = PatchHistoryStore(context)
        val repo = RepoStore(context)
        val wantsArtifacts = Scope.ARTIFACTS in scopes
        val failures = ArrayList<String>()
        return Planned(
            settings = if (Scope.SETTINGS in scopes) config.exportSettings().toString(2) else null,
            scopeDoc = if (Scope.SCOPE in scopes) config.exportScope().toString(2) else null,
            signatures = if (Scope.SIGNATURES in scopes) config.exportSignatures().toString(2) else null,
            signatureBins = if (Scope.SIGNATURES in scopes) {
                signatureStore.customBinFiles().values.toList()
            } else {
                emptyList()
            },
            history = if (Scope.HISTORY in scopes) historyStore.snapshot() else null,
            artifacts = if (wantsArtifacts) existingArtifacts(historyStore) else emptyList(),
            crashes = if (Scope.LOGS in scopes) crashEntries() else emptyList(),
            runtime = if (Scope.RUNTIME in scopes) runtimeLogs(failures) else emptyList(),
            failures = failures,
            cacheIndex = if (Scope.CACHE in scopes) repo.snapshotIndex() else null,
            readmes = if (Scope.CACHE in scopes) {
                repo.readmeDirectory().listFiles { file -> file.isFile }?.sortedBy { it.name } ?: emptyList()
            } else {
                emptyList()
            },
        )
    }

    private fun existingArtifacts(historyStore: PatchHistoryStore): List<Artifact> {
        val records = runCatching { historyStore.list() }.getOrDefault(emptyList())
        val out = ArrayList<Artifact>()
        records.forEach { record ->
            if (record.hasArtifact()) out += Artifact(record.id, record.artifactFile())
        }
        return out
    }

    private fun crashEntries(): List<Pair<String, File>> {
        val root = File(context.noBackupFilesDir, "crash")
        val out = ArrayList<Pair<String, File>>()
        listOf("own", "host").forEach { branch ->
            val dir = File(root, branch)
            dir.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = file.relativeTo(root).path.replace('\\', '/')
                out += relative to file
            }
        }
        return out.sortedBy { it.first }
    }

    private fun runtimeLogs(failures: MutableList<String>): List<RuntimeLog> {
        val root = File(Environment.getExternalStorageDirectory(), "Android/data")
        val out = ArrayList<RuntimeLog>()
        val apps = listOrReport(root, failures) ?: return emptyList()
        apps.forEach { app ->
            val logs = File(app, ".logs")
            if (!logs.isDirectory) return@forEach
            val modules = listOrReport(logs, failures) ?: return@forEach
            modules.forEach { module ->
                if (!module.isDirectory) return@forEach
                val found = listOrReport(module, failures) { file ->
                    file.isFile && file.name.endsWith(LOG_SUFFIX)
                } ?: return@forEach
                found.forEach { file ->
                    out += RuntimeLog(
                        relative = RUNTIME_PREFIX + safeName(app.name) + "/" +
                            safeName(module.name) + "/" + safeName(file.name),
                        file = file,
                    )
                }
            }
        }
        return out.sortedBy { it.relative }
    }

    private fun listOrReport(
        dir: File,
        failures: MutableList<String>,
        predicate: ((File) -> Boolean)? = null,
    ): Array<File>? {
        val children = runCatching {
            if (predicate == null) dir.listFiles() else dir.listFiles { file -> predicate(file) }
        }.getOrElse { error ->
            failures += context.getString(R.string.backup_list_failed, dir.absolutePath, error.message ?: context.getString(R.string.backup_list_dir_unavailable))
            return null
        }
        if (children == null) {
            failures += context.getString(R.string.backup_list_failed, dir.absolutePath, context.getString(R.string.backup_list_dir_unavailable))
            return null
        }
        return children
    }

    private companion object {
        const val FORMAT = "xpatch-backup"
        const val FORMAT_VERSION = 1

        const val MANIFEST = "manifest.json"
        const val SETTINGS_DOC = "settings.json"
        const val SCOPE_DOC = "scope.json"
        const val SIGNATURES_DOC = "signatures.json"
        const val HISTORY_DOC = "history/patch-history.json"
        const val CACHE_INDEX_DOC = "cache/repo-cache.json"

        const val SIGNATURES_PREFIX = "signatures/"
        const val ARTIFACTS_PREFIX = "artifacts/"
        const val CRASH_PREFIX = "logs/crash/"
        const val RUNTIME_PREFIX = "logs/runtime/"
        const val README_PREFIX = "cache/readmes/"

        const val BIN_SUFFIX = ".bin"
        const val LOG_SUFFIX = ".log"

        const val BUFFER = 64 * 1024

        const val MAX_ENTRIES = 4096

        const val MAX_BYTES = 3L * 1024 * 1024 * 1024

        const val MAX_MANIFEST = 256 * 1024

        val UNSAFE_NAME = Regex("[\\\\/:*?\"<>|]")
    }
}
