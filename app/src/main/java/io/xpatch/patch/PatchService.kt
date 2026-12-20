package io.xpatch.patch

import android.content.Context
import io.xpatch.R
import io.xpatch.data.ExportStore
import io.xpatch.data.HookCore
import io.xpatch.data.PatchRecord
import io.xpatch.data.SettingsStore
import io.xpatch.data.SignatureStore
import io.xpatch.model.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class PatchOptions(
    val hookCore: HookCore = HookCore.XPLANT,
    val bypassLevel: Int = 3,
    val injectSignature: Boolean = true,
    val fileProvider: Boolean = false,
    val signatureProfile: SignatureStore.Profile? = null,
    val versionName: String? = null,
    val versionCode: Int? = null,
    val embedSource: Boolean = false,
    val forceOverwrite: Boolean = false,
    val sigMode: String = "java",
    val obfuscate: Boolean = false,
    val obfuscateKeepCrashPermission: Boolean = false,
    val installUsers: Set<Int> = emptySet(),
)

class PatchService(private val context: Context) {

    data class Outcome(
        val apk: File,
        val packageName: String,
        val label: String,
        val bootDex: String,
        val originalFactory: String?,
        val config: String,

        val forceOverwrite: Boolean = false,
        val installUsers: Set<Int> = emptySet(),
        val restore: Boolean = false,
    )

    data class ExportResult(val path: String, val name: String, val uri: String, val size: Long)

    suspend fun build(
        app: AppInfo,
        options: PatchOptions,
        logLevel: Int,
        onLog: (String) -> Unit = {},
        onProgress: (Int) -> Unit = {},
    ): Outcome = withContext(Dispatchers.IO) {
        onProgress(2)
        onProgress(5)
        buildFrom(copyInstalledApk(app), app.packageName, app.label, options, logLevel, onLog, onProgress)
    }

    private fun copyInstalledApk(app: AppInfo): File {
        val currentPath = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(app.packageName, 0).sourceDir
        }.getOrNull()

        val path = sequenceOf(currentPath, app.apkPath)
            .filterNotNull()
            .firstOrNull { it.isNotBlank() && File(it).exists() }
            ?: error(context.getString(R.string.patch_error_installed_apk_missing, app.label))

        return File(path)
    }

    private fun rejectIfNoArm64(source: File, log: PatchLog) {
        val abis = runCatching {
            java.util.zip.ZipFile(source).use { zip ->
                val found = LinkedHashSet<String>()
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (!name.startsWith("lib/")) continue
                    val rest = name.substring(4)
                    val slash = rest.indexOf('/')
                    if (slash <= 0) continue
                    found.add(rest.substring(0, slash))
                }
                found
            }
        }.getOrNull() ?: return
        if (abis.isEmpty()) return
        if (abis.any { it == "arm64-v8a" || it == "x86_64" }) return
        log.step(context.getString(R.string.patch_log_abi_32, abis.joinToString(context.getString(R.string.list_sep))))
        error(
            context.getString(R.string.patch_error_32bit_unsupported),
        )
    }

    private fun rejectSplit(source: File, packageName: String, log: PatchLog) {
        val info = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(packageName, 0)
        }.getOrNull() ?: return
        val sourcePath = runCatching { info.sourceDir }.getOrNull()
        if (sourcePath == null || File(sourcePath).canonicalPath != source.canonicalFile.path) {
            return
        }
        val splits = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 21) info.splitSourceDirs else null
        }.getOrNull()
        if (splits.isNullOrEmpty()) return
        log.step(
            context.getString(
                R.string.patch_log_split_detected,
                splits.size + 1,
                splits.take(3).joinToString(context.getString(R.string.list_sep)),
            ),
        )
        error(
            context.getString(R.string.patch_error_split_unsupported),
        )
    }

    suspend fun buildFromFile(
        apk: File,
        label: String,
        options: PatchOptions,
        logLevel: Int,
        onLog: (String) -> Unit = {},
        onProgress: (Int) -> Unit = {},
    ): Outcome {
        val packageName = context.packageManager
            .getPackageArchiveInfo(apk.absolutePath, 0)
            ?.packageName
            ?: error(context.getString(R.string.patch_error_apk_info_unreadable))
        onProgress(5)
        return buildFrom(apk, packageName, label, options, logLevel, onLog, onProgress)
    }

    private suspend fun buildFrom(
        source: File,
        packageName: String,
        label: String,
        options: PatchOptions,
        logLevel: Int,
        onLog: (String) -> Unit = {},
        onProgress: (Int) -> Unit = {},
    ): Outcome = withContext(Dispatchers.IO) {
        val log = PatchLog.of(onLog, logLevel)
        require(source.exists()) { context.getString(R.string.patch_error_source_missing, source.absolutePath) }
        log.debug("apk path: ${source.absolutePath}")
        log.debug(
            context.getString(
                R.string.patch_log_sig_digest,
                context.getString(SettingsStore.sigModeLabelRes(options.sigMode)),
                context.getString(BypassTier.of(options.sigMode, options.bypassLevel).labelRes),
            ),
        )
        rejectSplit(source, packageName, log)
        rejectIfNoArm64(source, log)
        log.milestone(context.getString(R.string.patch_log_source, source.name, PatchLog.mb(source.length())))

        val workDir = File(context.cacheDir, "patch").apply { mkdirs() }
        val unsigned = File(workDir, "$packageName-unsigned.apk")
        unsigned.delete()
        File(workDir, "$packageName-xpatch.apk").delete()
        val tier = BypassTier.of(options.sigMode, options.bypassLevel)
        val embedSource = options.embedSource || tier.needsSource
        val effectiveEmbed = embedSource
        if (effectiveEmbed) {
            log.milestone(context.getString(R.string.patch_log_embed_source))
        }
        val result = try {
            ApkPatcher(context).patch(
                source,
                unsigned,
                ApkPatcher.Options(
                    bypassLevel = options.bypassLevel,
                    hookCore = options.hookCore.index,
                    fileProvider = options.fileProvider,
                    injectSignature = options.injectSignature,
                    versionName = options.versionName,
                    versionCode = options.versionCode,
                    embedSource = effectiveEmbed,
                    sigMode = options.sigMode,
                    obfuscate = options.obfuscate,
                    obfuscateKeepCrashPermission = options.obfuscateKeepCrashPermission,
                ),
                onProgress = onProgress,
                onLog = log,
            )
        } catch (error: Throwable) {
            unsigned.delete()
            throw error
        }
        result.layout?.let { layout -> log.step(context.getString(R.string.patch_log_layout, layout.dir, layout.configEntry)) }
        log.debug(context.getString(R.string.patch_log_unsigned_size, unsigned.length()))

        val profile = if (options.injectSignature) {
            options.signatureProfile ?: SignatureStore(context).defaultProfile()
        } else {
            null
        }
        if (profile != null && profile.kind != SignatureStore.Kind.BUILTIN) {
            log.warn(context.getString(R.string.patch_warn_custom_signature))
        }
        val sourceKey = source.absolutePath + "|" + source.length() + "|" + source.lastModified()
        val fingerprint = PatchFingerprint.of(sourceKey, options).take(8)
        val outDir = outputDir().apply { mkdirs() }
        val delivered = File(
            outDir,
            "${safeFileName(label)}-$packageName-$fingerprint.apk",
        )
        val staging = ApkStaging.prepare(context, outDir, delivered)
        try {
            if (profile != null) {
                onProgress(85)
                val signStart = System.currentTimeMillis()
                ApkSigner(context).sign(unsigned, staging, profile)
                log.milestone(
                    context.getString(
                        R.string.patch_log_signed,
                        profile.name,
                        PatchLog.secs(System.currentTimeMillis() - signStart),
                    ),
                )
                log.debug(context.getString(R.string.patch_log_signed_size, staging.length()))
                onProgress(92)
            } else {
                log.debug(context.getString(R.string.patch_log_unsigned_note))
                onProgress(92)
                unsigned.copyTo(staging, overwrite = true)
            }
            onProgress(95)
            PatchArtifactVerifier.verify(context, staging, profile != null)
            PatchArtifactVerifier.moveAtomically(staging, delivered)
            log.milestone(context.getString(R.string.patch_log_done, delivered.name))
        } catch (error: Throwable) {
            staging.delete()
            log.step(context.getString(R.string.patch_log_delivery_failed, error.message.orEmpty()))
            throw error
        } finally {
            unsigned.delete()
        }

        Outcome(
            apk = delivered,
            packageName = packageName,
            label = label,
            bootDex = result.bootDexName,
            originalFactory = result.originalFactory,
            config = result.config,
            forceOverwrite = options.forceOverwrite,
            installUsers = options.installUsers,
        )
    }

    private fun safeFileName(value: String): String {
        val cleaned = value.map { char ->
            if (char in "\\/:*?\"<>|" || char.isISOControl()) '_' else char
        }.joinToString("").trim().trimEnd('.')
        return cleaned.ifBlank { "app" }.take(64)
    }

    suspend fun extractEmbedded(app: AppInfo): Outcome = withContext(Dispatchers.IO) {
        val source = copyInstalledApk(app)
        val dir = File(context.cacheDir, "restore").apply { mkdirs() }
        val workDir = File(dir, "tmp")
        val target = File(dir, app.packageName + ".apk")
        workDir.deleteRecursively()
        target.delete()
        val extracted = try {
            ApkPatcher(context).extractEmbedded(source, workDir, PatchLog.of({}, PatchLog.LEVEL_NORMAL))
        } catch (error: Throwable) {
            workDir.deleteRecursively()
            throw error
        }
        try {
            if (!extracted.renameTo(target)) {
                extracted.copyTo(target, overwrite = true)
            }
        } catch (error: Throwable) {
            target.delete()
            throw error
        } finally {
            extracted.delete()
            workDir.deleteRecursively()
        }
        Outcome(
            apk = target,
            packageName = app.packageName,
            label = app.label,
            bootDex = "",
            originalFactory = null,
            config = "",
            forceOverwrite = false,
            installUsers = emptySet(),
            restore = true,
        )
    }

    fun install(outcome: Outcome): Int =
        PatchInstaller(context).install(outcome.apk, outcome.packageName)

    fun installFromFile(apk: File, packageName: String): Int =
        PatchInstaller(context).install(apk, packageName)

    suspend fun export(outcome: Outcome): ExportResult = withContext(Dispatchers.IO) {
        val fileName = "${outcome.label}-${outcome.packageName}.apk"
        val chosen = ExportStore(context).savedTarget()
        if (chosen != null) {
            val saved = runCatching {
                ExportStore(context).save(outcome.apk, fileName, chosen.uri)
            }.getOrNull()
            if (saved != null) {
                return@withContext ExportResult(
                    path = saved.path + "/" + saved.name,
                    name = saved.name,
                    uri = saved.uri,
                    size = saved.size,
                )
            }
        }
        val dir = outputDir().apply { mkdirs() }
        val target = uniqueTarget(dir, fileName)
        if (target.absolutePath != outcome.apk.absolutePath) {
            outcome.apk.copyTo(target, overwrite = false)
        }
        ExportResult(path = target.absolutePath, name = target.name, uri = "", size = target.length())
    }


    fun outcomeOf(record: PatchRecord): Outcome = Outcome(
        apk = File(record.apkPath),
        packageName = record.packageName,
        label = record.label,
        bootDex = record.bootDex,
        originalFactory = record.originalFactory,
        config = record.config,
        forceOverwrite = record.forceOverwrite,
    )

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

    fun outputDir(): File {
        val preferred = File(
            android.os.Environment.getExternalStorageDirectory(),
            "Android/data/${context.packageName}/files/$OUTPUT_DIR_NAME",
        )
        if (runCatching { preferred.mkdirs(); preferred.isDirectory && preferred.canWrite() }.getOrDefault(false)) {
            return preferred
        }
        return File(context.getExternalFilesDir(null), OUTPUT_DIR_NAME)
    }

    private companion object {
        private const val OUTPUT_DIR_NAME = "输出"
    }
}
