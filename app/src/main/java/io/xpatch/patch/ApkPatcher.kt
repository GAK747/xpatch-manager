package io.xpatch.patch

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Build
import io.xpatch.R
import io.xpatch.patch.obfuscate.InjectLayout
import io.xpatch.patch.obfuscate.InjectedEntrySet
import io.xpatch.patch.obfuscate.Logical
import io.xpatch.patch.obfuscate.StubRewriter
import io.xpatch.data.SettingsStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater
import java.util.zip.ZipFile

class ApkPatcher(private val context: Context) {

    private val strippedBootDex = LinkedHashSet<String>()

    data class Options(
        val bypassLevel: Int = 3,
        val hookCore: Int = 0,
        val fileProvider: Boolean = false,
        val injectSignature: Boolean = true,
        val versionName: String? = null,
        val versionCode: Int? = null,
        val embedSource: Boolean = false,
        val sigMode: String = "java",
        val obfuscate: Boolean = false,
        val obfuscateKeepCrashPermission: Boolean = false,
    )

    data class Result(
        val output: File,
        val originalFactory: String?,
        val bootDexName: String,
        val config: String,
        val layout: InjectLayout? = null,
    )

    fun patch(
        sourceApk: File,
        outputApk: File,
        options: Options,
        onProgress: (Int) -> Unit = {},
        onLog: PatchLog,
    ): Result {
        val log = onLog
        log.step(context.getString(R.string.patch_log_parse_apk))
        onProgress(10)

        var effectiveSource = sourceApk
        var entries: List<Entry>
        var manifest: ByteArray
        var originalManifest: ByteArray
        val originalFactory: String?
        val temps = ArrayList<File>()

        val parseStart = System.currentTimeMillis()
        RandomAccessFile(sourceApk, "r").use { source ->
            entries = readCentralDirectory(source, sourceApk.length())
        }
        log.milestone(
            context.getString(
                R.string.patch_log_manifest,
                entries.size,
                PatchLog.secs(System.currentTimeMillis() - parseStart),
            ),
        )

        var strip = discoverLayout(sourceApk, entries, log)
        val outerLayout = strip.layout
        val injectedBefore = entries.any { strip.isInjected(it.name) || strip.isEmbeddedSource(it.name) }
        val beforeBootDex = entries.size
        strippedBootDex.clear()
        RandomAccessFile(sourceApk, "r").use { source ->
            entries = dropStaleBootDex(source, entries, log, strippedBootDex)
        }
        val hadInjected = injectedBefore || entries.size != beforeBootDex
        val ourStubFactories = buildSet {
            addAll(LEGACY_STUB_CLASSES)
            outerLayout?.factoryDashed?.takeIf { it.isNotBlank() }?.let { add(it) }
        }

        val recordedEntry = outerLayout?.entry(Logical.SOURCE_MANIFEST) ?: ORIGINAL_MANIFEST_ENTRY
        val recordedManifest = runCatching {
            RandomAccessFile(sourceApk, "r").use { src ->
                entries.firstOrNull { it.name == recordedEntry }?.let { readEntry(src, it) }
            }
        }.getOrNull()

        var depth = 0
        while (
            depth < MAX_STRIP_DEPTH &&
            (
                entries.any { strip.isInjected(it.name) || strip.isEmbeddedSource(it.name) } ||
                    oversizedNested(entries, effectiveSource.length()).isNotEmpty()
                )
        ) {
            val hasTrace = entries.any { strip.isInjected(it.name) || strip.isEmbeddedSource(it.name) }
            log.step(
                if (depth == 0) {
                    when {
                        strip.layout != null -> context.getString(R.string.patch_log_strip_obfuscated)
                        hasTrace -> context.getString(R.string.patch_log_strip_injected)
                        else -> context.getString(R.string.patch_log_strip_embedded)
                    }
                } else {
                    context.getString(R.string.patch_log_strip_layer_continue, depth + 1)
                },
            )
            val stripped = try {
                stripInjected(effectiveSource, entries, strip, log, strip.sourceEntry)
            } catch (ambiguous: EmbeddedSource.AmbiguousException) {
                throw ambiguous
            }
            val extracted = stripped.file
            if (extracted == null) {
                if (stripped.rejected.isNotEmpty()) {
                    log.step(context.getString(R.string.patch_log_embedded_all_rejected, stripped.candidates.size))
                }
                if (stripped.unproven.isNotEmpty() && options.embedSource) {
                    error(
                        context.getString(
                            R.string.patch_error_embedded_unproven,
                            stripped.unproven.take(3).joinToString(context.getString(R.string.list_sep)),
                        ),
                    )
                }
                log.step(context.getString(R.string.patch_log_embedded_not_extracted, depth + 1))
                entries = dropOverlappingNested(
                    effectiveSource,
                    entries.filter { !strip.isInjected(it.name) },
                )
                break
            }
            temps += extracted
            effectiveSource = extracted
            RandomAccessFile(effectiveSource, "r").use { source ->
                entries = readCentralDirectory(source, effectiveSource.length())
            }
            depth++
            if (depth < MAX_STRIP_DEPTH) {
                strip = discoverLayout(effectiveSource, entries, log)
            }
        }

        if (effectiveSource != sourceApk) {
            log.milestone(
                context.getString(R.string.patch_log_stripped, depth, PatchLog.mb(effectiveSource.length())),
            )
        }
        RandomAccessFile(effectiveSource, "r").use { source ->
            entries = dropStaleBootDex(source, entries, log, strippedBootDex)
        }

        val inputManifest: ByteArray
        val inputFactory: String?
        RandomAccessFile(effectiveSource, "r").use { source ->
            val manifestEntry = entries.firstOrNull { it.name == MANIFEST }
                ?: error(context.getString(R.string.patch_error_missing_manifest))
            inputManifest = readEntry(source, manifestEntry)
            val editor = AxmlEditor(inputManifest, context)
            val manifestPackage = editor.readAttribute("manifest", "package").orEmpty()
            originalManifest = pickOriginalManifest(
                recorded = if (effectiveSource == sourceApk) recordedManifest else null,
                input = inputManifest,
                expectedPackage = manifestPackage,
                log = log,
                ourStubs = ourStubFactories,
            )
            inputFactory = sanitizeFactory(
                editor.readApplicationAttribute(ATTR_FACTORY_NAME),
                log,
                ourStubFactories,
            )
        }

        val signedSource = effectiveSource
        val rebuilt = options.embedSource && hadInjected && effectiveSource == sourceApk
        if (rebuilt) {
            error(
                context.getString(R.string.patch_error_rebuilt_signing),
            )
        }
        assertClean(entries, effectiveSource, log, strip, options.embedSource)
        val embeddedSourceLength = effectiveSource.length()

        if (entries.none { isBootDexName(it.name) }) {
            error(
                context.getString(R.string.patch_error_host_code_lost),
            )
        }

        val bootDexIndex = nextBootDexIndex(entries)
        val bootDexName = if (bootDexIndex <= 1) "classes.dex" else "classes$bootDexIndex.dex"

        val obfuscationSeed = if (options.obfuscate) SecureRandom().nextLong() else 0L
        val stubAsset = asset("xp/stub.dex")
        var stub = if (options.obfuscate) {
            StubRewriter.rewrite(
                context = context,
                dex = stubAsset,
                seed = obfuscationSeed,
                preferredFactory = outerLayout?.factoryDashed,
            )
        } else {
            StubRewriter.skipped(stubAsset, null)
        }
        val layout = if (!options.obfuscate) {
            null
        } else {
            runCatching {
                InjectLayout.generate(
                    context = context,
                    entries = entries.map { it.name to it.uncompressedSize },
                    bootDex = bootDexName,
                    includeSource = options.embedSource,
                    factoryDashed = stub.factoryDashed,
                    seed = obfuscationSeed,
                )
            }.mapCatching { generated ->
                if (hasAsset("xp/hook_core_x86_64.so") || generated.entry(Logical.HOOK_SO_X86_64) == null) {
                    generated
                } else {
                    generated.copy(entries = generated.entries - Logical.HOOK_SO_X86_64)
                }
            }.onFailure {
                log.warn(context.getString(R.string.patch_warn_layout_failed, it.message.orEmpty()))
            }.getOrNull()
        }
        if (options.obfuscate && layout == null) {
            stub = StubRewriter.skipped(stubAsset, context.getString(R.string.patch_stub_layout_failed))
        }
        if (layout != null) {
            log.step(context.getString(R.string.patch_log_obfuscated_layout, layout.dir, layout.factoryDashed))
            if (!stub.renamed) {
                log.warn(
                    context.getString(
                        R.string.patch_warn_obfuscation_degraded,
                        stub.factoryDashed,
                        stub.reason.orEmpty(),
                    ),
                )
            } else if (outerLayout != null) {
                log.debug(context.getString(R.string.patch_log_reuse_class_name, layout.factoryDashed))
            }
        } else if (options.obfuscate) {
            log.warn(context.getString(R.string.patch_warn_layout_fallback))
        }

        val manifestBase = inputManifest
        val editor = AxmlEditor(manifestBase, context)
        val manifestPackage = editor.readAttribute("manifest", "package").orEmpty()
        originalFactory = inputFactory ?: recoverFactory(originalManifest, log, ourStubFactories)

        val factoryName = layout?.factoryDashed ?: STUB_CLASS
        var patched = stripStaleManifestComponents(
            manifest = manifestBase,
            keepFactory = factoryName,
            log = log,
        )
        patched = AxmlEditor(patched, context).setApplicationAttribute(ATTR_FACTORY_NAME, factoryName)
        val providerDeclared = AxmlEditor(patched, context).hasProvider(
            MT_PROVIDER_CLASS,
            "$manifestPackage.XpFilesProvider",
        )
        if (!options.fileProvider && providerDeclared) {
            log.step(context.getString(R.string.patch_log_provider_declared_kept))
        }
        if (options.fileProvider) {
            if (manifestPackage.isBlank()) {
                log.step(context.getString(R.string.patch_log_provider_skip_no_package))
            } else {
                log.step(context.getString(R.string.patch_log_provider_injecting))
                val authority = "$manifestPackage.XpFilesProvider"
                val editorNow = AxmlEditor(patched, context)
                if (editorNow.hasProvider(MT_PROVIDER_CLASS, authority)) {
                    log.debug(context.getString(R.string.patch_log_provider_reuse, authority))
                } else {
                    patched = editorNow.addDocumentsProvider(
                        MT_PROVIDER_CLASS,
                        authority,
                        MT_WAKEUP_CLASS,
                        "$manifestPackage.XpFilesWakeUp",
                    )
                    log.debug(context.getString(R.string.patch_log_provider_injected, authority))
                }
            }
        }
        options.versionName?.takeIf { it.isNotBlank() }?.let { name ->
            patched = AxmlEditor(patched, context).setStringAttribute("manifest", "versionName", name)
        }
        options.versionCode?.let { code ->
            patched = AxmlEditor(patched, context).setIntAttribute("manifest", "versionCode", code)
        }
        manifest = patched
        assertManifestClean(manifest, factoryName, options, log)
        log.debug(context.getString(R.string.patch_log_factory_written))
        manifest = if (options.obfuscate && !options.obfuscateKeepCrashPermission) {
            log.debug(context.getString(R.string.patch_log_skip_crash_permission, MODULE_CRASH_PERMISSION))
            manifest
        } else {
            injectModuleCrashPermission(manifest, log)
        }
        if (options.versionName?.isNotBlank() == true || options.versionCode != null) {
            log.debug(
                context.getString(
                    R.string.patch_log_custom_version,
                    listOfNotNull(
                        options.versionName?.takeIf { it.isNotBlank() }?.let { "versionName=$it" },
                        options.versionCode?.let { "versionCode=$it" },
                    ).joinToString(context.getString(R.string.list_sep)),
                ),
            )
        }
        onProgress(25)

        val packageInfo = packageInfoOf(signedSource)
        val recorded = if (hadInjected || sourceApk != effectiveSource) {
            readRecordedSigning(sourceApk, log, outerLayout?.configEntry)
        } else {
            null
        }
        assertSigningOrigin(signedSource, recorded, hadInjected, options.embedSource, options, log)
        val config = buildConfig(
            packageInfo,
            originalFactory,
            options,
            signedSource,
            layout,
            recordedSign = recorded?.first,
            recordedSigningDetails = recorded?.second,
        )

        val embeddedCrc = AtomicLong()
        val embeddedFailure = AtomicReference<Throwable?>()
        val embeddedReady = CountDownLatch(1)
        val crcWorker = if (options.embedSource) {
            Thread {
                try {
                    embeddedCrc.set(crcFile(effectiveSource))
                } catch (error: Throwable) {
                    embeddedFailure.set(error)
                } finally {
                    embeddedReady.countDown()
                }
            }.apply {
                isDaemon = true
                name = "xpatch-crc"
                start()
            }
        } else {
            null
        }

        try {
            writeArchive(
                sourceApk = effectiveSource,
                outputApk = outputApk,
                entries = entries,
                manifest = manifest,
                originalManifest = originalManifest,
                bootDexName = bootDexName,
                injectFileProvider = options.fileProvider,
                stubDex = stub.bytes,
                config = config,
                packageName = packageInfo?.packageName.orEmpty(),
                embeddedCrc = embeddedCrc,
                embeddedFailure = embeddedFailure,
                embeddedReady = embeddedReady,
                onProgress = onProgress,
                log = log,
                embedSource = options.embedSource,
                layout = layout,
            )
        } finally {
            embeddedReady.countDown()
            crcWorker?.let { runCatching { it.join(2000) } }
            temps.forEach { temp -> runCatching { temp.delete() } }
        }
        if (options.embedSource) {
            val overhead = outputApk.length() - embeddedSourceLength
            check(overhead <= MAX_EMBED_OVERHEAD) {
                context.getString(R.string.patch_error_output_bloated, overhead, MAX_EMBED_OVERHEAD)
            }
            log.debug(
                context.getString(R.string.patch_log_embed_overhead, overhead, PatchLog.mb(outputApk.length())),
            )
        }

        return Result(
            output = outputApk,
            originalFactory = originalFactory,
            bootDexName = bootDexName,
            config = config,
            layout = layout,
        )
    }

    fun extractEmbedded(sourceApk: File, workDir: File, log: PatchLog): File {
        require(sourceApk.isFile) { context.getString(R.string.patch_error_installed_apk_path, sourceApk.absolutePath) }
        workDir.mkdirs()
        var current = sourceApk
        var entries: List<Entry>
        RandomAccessFile(current, "r").use { source ->
            entries = readCentralDirectory(source, current.length())
        }
        var strip = discoverLayout(current, entries, log)
        strippedBootDex.clear()
        RandomAccessFile(current, "r").use { source ->
            entries = dropStaleBootDex(source, entries, log, strippedBootDex)
        }
        var extracted: File? = null
        var depth = 0
        while (true) {
            val stripped = stripInjected(current, entries, strip, log, strip.sourceEntry, workDir)
            val next = stripped.file
            if (next == null) {
                val result = extracted
                if (result != null) return result
                val rejected = stripped.rejected
                error(
                    if (rejected.isEmpty()) {
                        context.getString(R.string.patch_error_embedded_not_found)
                    } else {
                        context.getString(
                            R.string.patch_error_embedded_unverified,
                            rejected.take(3).joinToString(context.getString(R.string.list_sep_semicolon)),
                        )
                    },
                )
            }
            if (depth >= MAX_STRIP_DEPTH) {
                next.delete()
                error(context.getString(R.string.patch_error_embedded_too_deep, MAX_STRIP_DEPTH))
            }
            extracted?.delete()
            extracted = next
            current = next
            depth++
            RandomAccessFile(current, "r").use { source ->
                entries = readCentralDirectory(source, current.length())
            }
            strip = discoverLayout(current, entries, log)
            strippedBootDex.clear()
            RandomAccessFile(current, "r").use { source ->
                entries = dropStaleBootDex(source, entries, log, strippedBootDex)
            }
        }
    }

    private fun discoverLayout(
        sourceApk: File,
        entries: List<Entry>,
        log: PatchLog,
    ): InjectedEntrySet {
        val found = runCatching {
            RandomAccessFile(sourceApk, "r").use { source ->
                InjectLayout.discoverConfigEntry(entries.map { it.name to it.uncompressedSize }) { name ->
                    val entry = entries.firstOrNull { it.name == name } ?: return@discoverConfigEntry null
                    runCatching { readRawEntry(source, entry) }.getOrNull()
                }
            }
        }.getOrNull()
        var layout: InjectLayout? = null
        if (found != null) {
            val entry = entries.firstOrNull { it.name == found }
            val bytes = entry?.let { target ->
                runCatching { RandomAccessFile(sourceApk, "r").use { readRawEntry(it, target) } }.getOrNull()
            }
            if (bytes != null) {
                layout = InjectLayout.fromConfig(String(bytes, Charsets.UTF_8))
                if (layout == null && found != InjectLayout.LEGACY_CONFIG_ENTRY) {
                    log.debug(context.getString(R.string.patch_log_config_no_res, found))
                }
            }
        }
        if (layout != null) {
            log.debug(context.getString(R.string.patch_log_layout_found, layout.dir, found.orEmpty()))
        }
        return InjectedEntrySet(
            layout = layout,
            legacyInjected = { name -> isInjectedEntry(name) },
            legacyEmbeddedSource = { name -> embeddedSourceOf(name) },
        )
    }

    private fun sanitizeFactory(
        factory: String?,
        log: PatchLog,
        ourStubs: Set<String> = LEGACY_STUB_CLASSES,
    ): String? {
        if (factory.isNullOrBlank()) return null
        if (factory in ourStubs) {
            log.debug(context.getString(R.string.patch_log_ignore_stub_factory, factory))
            return null
        }
        return factory
    }

    private fun pickOriginalManifest(
        recorded: ByteArray?,
        input: ByteArray,
        expectedPackage: String,
        log: PatchLog,
        ourStubs: Set<String> = LEGACY_STUB_CLASSES,
    ): ByteArray {
        if (recorded == null) return input
        val parsed = runCatching { AxmlEditor(recorded, context) }.getOrNull()
        val packageName = parsed?.let { runCatching { it.readAttribute("manifest", "package") }.getOrNull() }
        if (parsed == null || packageName == null) {
            log.debug(context.getString(R.string.patch_log_source_manifest_parse_failed))
            return input
        }
        if (expectedPackage.isNotBlank() && packageName != expectedPackage) {
            log.debug(context.getString(R.string.patch_log_source_manifest_pkg_mismatch, packageName))
            return input
        }
        val factory = runCatching { parsed.readApplicationAttribute(ATTR_FACTORY_NAME) }.getOrNull()
        if (factory != null && factory in ourStubs) {
            log.debug(context.getString(R.string.patch_log_source_manifest_stub))
        } else {
            log.debug(context.getString(R.string.patch_log_source_manifest_reuse))
        }
        return recorded
    }

    private fun assertManifestClean(
        manifest: ByteArray,
        factoryName: String,
        options: Options,
        log: PatchLog,
    ) {
        val editor = AxmlEditor(manifest, context)
        val factory = runCatching { editor.readApplicationAttribute(ATTR_FACTORY_NAME) }.getOrNull()
        check(factory == factoryName) {
            context.getString(R.string.patch_error_manifest_factory_mismatch, factory.orEmpty(), factoryName)
        }
        check(runCatching { editor.hasResolvedAttribute("application", ATTR_FACTORY_NAME) }.getOrDefault(false)) {
            context.getString(R.string.patch_error_manifest_factory_no_res)
        }
        val activities = runCatching {
            editor.childAttributeValues("application", "activity", ATTR_NAME)
        }.getOrDefault(emptyList())
        if (options.fileProvider && activities.none { it == MT_WAKEUP_CLASS }) {
            log.debug(context.getString(R.string.patch_log_manifest_no_wakeup, MT_WAKEUP_CLASS))
        }
    }

    private fun stripStaleManifestComponents(
        manifest: ByteArray,
        keepFactory: String,
        log: PatchLog,
    ): ByteArray {
        var result = manifest
        val activityCandidates = buildList {
            add(MT_WAKEUP_CLASS)
            add(LEGACY_WAKEUP_CLASS)
        }
        for (candidate in activityCandidates) {
            val tried = runCatching {
                AxmlEditor(result, context).removeChildElement(
                    "application",
                    "activity",
                    ATTR_NAME,
                    candidate,
                )
            }.getOrElse { error ->
                log.warn(context.getString(R.string.patch_warn_clean_activity_failed, candidate, error.message.orEmpty()))
                result
            }
            if (!tried.contentEquals(result)) {
                log.step(context.getString(R.string.patch_log_activity_removed, candidate))
                result = tried
            }
        }
        val currentFactory = runCatching {
            AxmlEditor(result, context).readApplicationAttribute(ATTR_FACTORY_NAME)
        }.getOrNull()
        if (currentFactory != null && currentFactory != keepFactory &&
            currentFactory in LEGACY_STUB_CLASSES
        ) {
            val cleared = runCatching {
                AxmlEditor(result, context).removeAttribute("application", ATTR_FACTORY_NAME)
            }.getOrElse { error ->
                log.warn(context.getString(R.string.patch_warn_clean_factory_failed, error.message.orEmpty()))
                result
            }
            if (!cleared.contentEquals(result)) {
                log.step(context.getString(R.string.patch_log_factory_removed, currentFactory))
                result = cleared
            }
        }
        return result
    }

    private fun recoverFactory(
        originalManifest: ByteArray,
        log: PatchLog,
        ourStubs: Set<String> = LEGACY_STUB_CLASSES,
    ): String? {
        val factory = runCatching {
            AxmlEditor(originalManifest, context).readApplicationAttribute(ATTR_FACTORY_NAME)
        }.getOrNull()
        if (factory.isNullOrBlank() || factory in ourStubs) return null
        log.debug(context.getString(R.string.patch_log_factory_restored, factory))
        return factory
    }

    private fun injectModuleCrashPermission(manifest: ByteArray, log: PatchLog): ByteArray {
        val editor = AxmlEditor(manifest, context)
        return try {
            if (editor.hasUsesPermission(MODULE_CRASH_PERMISSION)) {
                log.debug(context.getString(R.string.patch_log_permission_present, MODULE_CRASH_PERMISSION))
                manifest
            } else {
                val patched = editor.addUsesPermission(MODULE_CRASH_PERMISSION)
                log.debug(context.getString(R.string.patch_log_permission_written, MODULE_CRASH_PERMISSION))
                patched
            }
        } catch (error: Exception) {
            log.warn(
                context.getString(
                    R.string.patch_warn_permission_inject_failed,
                    error.javaClass.simpleName,
                    error.message.orEmpty(),
                ),
            )
            manifest
        }
    }

    private fun readRawEntry(source: RandomAccessFile, entry: Entry): ByteArray {
        require(entry.uncompressedSize in 1..MAX_BOOTDEX) { context.getString(R.string.patch_error_entry_size_abnormal) }
        val raw = ByteArray(entry.compressedSize.toInt())
        source.seek(entry.dataStart)
        source.readFully(raw)
        return when (entry.method) {
            STORED -> raw
            DEFLATED -> {
                val inflater = Inflater(true)
                try {
                    inflater.setInput(raw)
                    val out = ByteArray(entry.uncompressedSize.toInt())
                    var offset = 0
                    while (!inflater.finished() && offset < out.size) {
                        val produced = inflater.inflate(out, offset, out.size - offset)
                        if (produced <= 0) break
                        offset += produced
                    }
                    if (offset == out.size) out else out.copyOf(offset)
                } finally {
                    inflater.end()
                }
            }

            else -> error(context.getString(R.string.patch_error_unsupported_compression))
        }
    }

    private fun dropStaleBootDex(
        source: RandomAccessFile,
        entries: List<Entry>,
        log: PatchLog,
        removed: MutableSet<String>?,
    ): List<Entry> {
        val stale = entries.filter { entry ->
            if (!isBootDexName(entry.name)) return@filter false
            if (entry.compressedSize !in 1..MAX_BOOTDEX) return@filter false
            val body = runCatching { readRawEntry(source, entry) }.getOrNull() ?: return@filter false
            val verdict = classifyBootDex(body)
            if (verdict == BootDexVerdict.NOT_STALE) return@filter false
            log.debug(context.getString(R.string.patch_log_stale_stub, entry.name))
            true
        }
        if (stale.isEmpty()) return entries
        stale.forEach { log.step(context.getString(R.string.patch_log_remove_stale_stub, it.name)) }
        val names = stale.mapTo(HashSet()) { it.name }
        removed?.addAll(names)
        return entries.filter { it.name !in names }
    }

    private fun classifyBootDex(body: ByteArray): BootDexVerdict {
        val defined = runCatching { dexDefinedClassDescriptors(body) }.getOrNull().orEmpty()
        return if (defined.any { it in STUB_CLASS_DESCRIPTORS }) {
            BootDexVerdict.STALE
        } else {
            BootDexVerdict.NOT_STALE
        }
    }

    private fun dexDefinedClassDescriptors(dex: ByteArray): List<String> {
        if (dex.size < 0x70) return emptyList()
        if (dex[0] != 0x64.toByte() || dex[1] != 0x65.toByte() ||
            dex[2] != 0x78.toByte() || dex[3] != 0x0A.toByte()
        ) {
            return emptyList()
        }
        val stringIdsSize = readLe32(dex, 0x38)
        val stringIdsOff = readLe32(dex, 0x3C)
        val typeIdsSize = readLe32(dex, 0x40)
        val typeIdsOff = readLe32(dex, 0x44)
        val classDefsSize = readLe32(dex, 0x60)
        val classDefsOff = readLe32(dex, 0x64)
        if (classDefsSize <= 0 || classDefsOff <= 0) return emptyList()
        if (classDefsOff.toLong() + classDefsSize.toLong() * 32L > dex.size) return emptyList()
        val result = ArrayList<String>(classDefsSize)
        for (index in 0 until classDefsSize) {
            val defOff = classDefsOff + index * 32
            if (defOff + 32 > dex.size) break
            val classIdx = readLe32(dex, defOff)
            if (classIdx < 0 || classIdx >= typeIdsSize) continue
            val typeOff = typeIdsOff + classIdx * 4
            if (typeOff + 4 > dex.size) continue
            val descriptorIdx = readLe32(dex, typeOff)
            if (descriptorIdx < 0 || descriptorIdx >= stringIdsSize) continue
            val stringOff = stringIdsOff + descriptorIdx * 4
            if (stringOff + 4 > dex.size) continue
            val offset = readLe32(dex, stringOff)
            if (offset <= 0 || offset >= dex.size) continue
            val descriptor = readMutf8String(dex, offset)
            if (descriptor != null) result.add(descriptor)
        }
        return result
    }

    private fun readLe32(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun readMutf8String(data: ByteArray, offset: Int): String? {
        var pos = offset
        var utf16Size = 0L
        var shift = 0
        while (pos < data.size && shift <= 28) {
            val byte = data[pos].toInt() and 0xFF
            pos++
            utf16Size = utf16Size or ((byte and 0x7F).toLong() shl shift)
            if (byte and 0x80 == 0) break
            shift += 7
        }
        if (utf16Size <= 0L || utf16Size > 65535L) return null
        val builder = StringBuilder()
        var guard = 0
        while (pos < data.size && guard < 4096) {
            val byte = data[pos].toInt() and 0xFF
            pos++
            if (byte == 0) break
            when {
                byte < 0x80 -> builder.append(byte.toChar())
                byte and 0xE0 == 0xC0 -> {
                    if (pos >= data.size) return null
                    val next = data[pos].toInt() and 0xFF
                    pos++
                    builder.append((((byte and 0x1F) shl 6) or (next and 0x3F)).toChar())
                }

                byte and 0xF0 == 0xE0 -> {
                    if (pos + 1 >= data.size) return null
                    val b2 = data[pos].toInt() and 0xFF
                    val b3 = data[pos + 1].toInt() and 0xFF
                    pos += 2
                    builder.append((((byte and 0x0F) shl 12) or ((b2 and 0x3F) shl 6) or (b3 and 0x3F)).toChar())
                }

                else -> return null
            }
            guard++
        }
        return builder.toString()
    }

    private enum class BootDexVerdict { STALE, NOT_STALE }

    private fun oversizedNested(entries: List<Entry>, outerSize: Long): List<Entry> {
        if (outerSize <= 0) return emptyList()
        return entries.filter {
            it.name.endsWith(APK_SUFFIX, ignoreCase = true) &&
                it.uncompressedSize >= MIN_EMBEDDED &&
                it.compressedSize.toDouble() / outerSize >= NESTED_APK_COST_LIMIT
        }
    }

    private fun dropOverlappingNested(
        sourceApk: File,
        entries: List<Entry>,
    ): List<Entry> {
        val oversized = oversizedNested(entries, sourceApk.length())
        if (oversized.isEmpty()) return entries
        error(
            context.getString(
                R.string.patch_error_oversized_assets,
                oversized.take(3).joinToString(context.getString(R.string.list_sep)) { it.name },
            ),
        )
    }

    private fun assertClean(
        entries: List<Entry>,
        sourceApk: File,
        log: PatchLog,
        strip: InjectedEntrySet,
        embed: Boolean,
    ) {
        val leaked = entries.filter { strip.isInjected(it.name) }
        require(leaked.isEmpty()) {
            context.getString(
                R.string.patch_error_leaked_entries,
                leaked.take(5).joinToString(context.getString(R.string.list_sep)) { it.name },
            )
        }
        val physical = if (embed) {
            runCatching {
                RandomAccessFile(sourceApk, "r").use { source ->
                    readCentralDirectory(source, sourceApk.length())
                }
            }.getOrNull()
        } else {
            null
        }
        val scope = physical ?: entries
        val remaining = scope.filter { strip.isInjected(it.name) }
        require(remaining.isEmpty()) {
            context.getString(
                R.string.patch_error_leaked_xpatch_entries,
                remaining.take(5).joinToString(context.getString(R.string.list_sep)) { it.name },
            )
        }
        if (embed) {
            val stale = scope.filter { strip.isEmbeddedSource(it.name) || it.name == SOURCE_ENTRY }
            require(stale.isEmpty()) {
                context.getString(
                    R.string.patch_error_stale_embedded,
                    stale.take(3).joinToString(context.getString(R.string.list_sep)) { it.name },
                )
            }
        }
        val leftover = stripInjected(sourceApk, scope, strip, log, null)
        val found = leftover.file
        if (found != null) {
            val name = leftover.entry
            found.delete()
            error(context.getString(R.string.patch_error_strip_incomplete, name))
        }
        val outerSize = sourceApk.length()
        if (outerSize <= 0) return
        val heavy = oversizedNested(entries, outerSize)
        if (heavy.isNotEmpty()) {
            val detail = heavy.take(3).joinToString(context.getString(R.string.list_sep)) {
                "${it.name} ${it.compressedSize} B"
            }
            log.step(context.getString(R.string.patch_log_oversized_apk, detail))
            error(context.getString(R.string.patch_error_oversized_apk, detail))
        }
    }

    private fun stripInjected(
        sourceApk: File,
        entries: List<Entry>,
        strip: InjectedEntrySet,
        log: PatchLog,
        preferredName: String? = null,
        outDir: File = File(context.cacheDir, "patch"),
    ): EmbeddedSource.Outcome {
        val outerPackage = packageInfoOf(sourceApk)?.packageName.orEmpty()
        return RandomAccessFile(sourceApk, "r").use { source ->
            EmbeddedSource(
                context = context,
                source = source,
                entries = entries.map {
                    EmbeddedSource.Entry(
                        name = it.name,
                        method = it.method,
                        crc = it.crc,
                        compressedSize = it.compressedSize,
                        uncompressedSize = it.uncompressedSize,
                        dataStart = it.dataStart,
                    )
                },
                outerPackage = outerPackage,
                injected = { name -> strip.isInjected(name) },
                preferred = preferredSourceNames(preferredName),
                packageNameOf = { file -> packageInfoOf(file)?.packageName },
                outDir = outDir,
                score = { entry -> scoreEmbedded(entry.name, entry.uncompressedSize, sourceApk.length()) },
                strippedBootDex = strippedBootDex.toSet(),
                onLog = log.asDebugSink(),
            ).locate()
        }
    }

    private fun scoreEmbedded(
        name: String,
        uncompressedSize: Long,
        outerSize: Long,
    ): Int {
        var score = 0
        if (name in KNOWN_LAYOUTS) {
            score += 60
        } else if (INJECTED_PREFIXES.any { name.startsWith(it) }) {
            score += 25
        }
        val lowered = name.lowercase()
        if (SOURCE_HINTS.any { lowered.contains(it) }) score += 20

        if (outerSize > 0) {
            val ratio = uncompressedSize.toDouble() / outerSize
            score += when {
                ratio in 0.45..1.02 -> 25
                ratio < 0.1 -> -40
                ratio > 1.1 -> -60
                else -> 0
            }
        }
        return score
    }

    private fun writeArchive(
        sourceApk: File,
        outputApk: File,
        entries: List<Entry>,
        manifest: ByteArray,
        originalManifest: ByteArray,
        bootDexName: String,
        injectFileProvider: Boolean,
        stubDex: ByteArray,
        config: String,
        packageName: String,
        embeddedCrc: AtomicLong,
        embeddedFailure: AtomicReference<Throwable?>,
        embeddedReady: CountDownLatch,
        onProgress: (Int) -> Unit,
        log: PatchLog,
        embedSource: Boolean,
        layout: InjectLayout?,
    ) {
        fun nameOf(logical: Logical, legacy: String): String = layout?.entry(logical) ?: legacy
        val sourceEntryName = nameOf(Logical.SOURCE, SOURCE_ENTRY)
        if (layout != null) {
            val leaked = Logical.values()
                .map { nameOf(it, it.key) }
                .filter { it.startsWith(LEGACY_DIR) }
            check(leaked.isEmpty()) {
                context.getString(R.string.patch_error_obfuscated_entry_names, leaked.joinToString(context.getString(R.string.list_sep)))
            }
        }

        val added = buildList {
            add(Added(nameOf(Logical.SOURCE_MANIFEST, ORIGINAL_MANIFEST_ENTRY), DEFLATED) { originalManifest })
            add(Added(bootDexName, DEFLATED) { stubDex })
            add(Added(nameOf(Logical.CORE, CORE_ENTRY), DEFLATED) { asset("xp/runtime.dex") })
            add(Added(nameOf(Logical.HOOK_DEX, HOOK_DEX_ENTRY), DEFLATED) { asset("xp/hook_core.dex") })
            add(Added(nameOf(Logical.HOOK_SO, HOOK_SO_ENTRY), STORED) { asset("xp/hook_core.so") })
            if (hasAsset("xp/hook_core_x86_64.so") &&
                (layout == null || layout.entry(Logical.HOOK_SO_X86_64) != null)
            ) {
                add(
                    Added(nameOf(Logical.HOOK_SO_X86_64, "xp/hook_core_x86_64.so"), STORED) {
                        asset("xp/hook_core_x86_64.so")
                    },
                )
            }
            add(Added(nameOf(Logical.DEX89, "xp/xp89.dex"), DEFLATED) { asset("xp/xp89.dex") })
            add(Added(nameOf(Logical.DEX100, "xp/xp100.dex"), DEFLATED) { asset("xp/xp100.dex") })
            add(Added(nameOf(Logical.DEX101, "xp/xp101.dex"), DEFLATED) { asset("xp/xp101.dex") })
            add(Added(nameOf(Logical.DEX102, "xp/xp102.dex"), DEFLATED) { asset("xp/xp102.dex") })
            add(Added(nameOf(Logical.CFG, CONFIG_ENTRY), DEFLATED) { config.toByteArray() })
            add(Added(nameOf(Logical.PKG, "xp/pkg"), DEFLATED) { packageName.toByteArray() })
            if (injectFileProvider) {
                val providerDex = nextBootDexName(entries, bootDexName)
                add(Added(providerDex, DEFLATED) { asset("xp/file_provider.dex") })
            }
        }

        val addedNames = added.mapTo(HashSet()) { it.name }
        val droppedSignatureEntries = entries.count { isLegacySignatureEntry(it.name) }
        if (droppedSignatureEntries > 0) {
            log.debug(context.getString(R.string.patch_log_drop_signature_entries, droppedSignatureEntries))
        }
        val carried = entries.filter { entry ->
            when {
                entry.name == MANIFEST -> true
                entry.name in addedNames -> false
                isInjectedEntry(entry.name) -> false
                isLegacySignatureEntry(entry.name) -> false
                else -> true
            }
        }

        if (layout != null) {
            val stamp = modeTimestamp(carried)
            added.forEach {
                it.dosTime = stamp.first
                it.dosDate = stamp.second
            }
            log.step(context.getString(R.string.patch_log_timestamp_followed, timestampText(stamp)))
        }
        val plan = carried.map { Plan.Carried(it) } + added.map { Plan.Injected(it) }

        val hostStamp = if (layout != null) modeTimestamp(carried) else 0 to DOS_DATE_EPOCH
        val total = plan.size + if (embedSource) 1 else 0
        log.step(
            context.getString(
                R.string.patch_log_writing_archive,
                total,
                carried.size,
                added.size,
                if (embedSource) context.getString(R.string.patch_log_embed_suffix) else "",
            ),
        )
        val writeStart = System.currentTimeMillis()
        var done = 0
        var reported = 25

        fun advance() {
            done++
            val percent = 25 + done * (DONE_PROGRESS - 25) / total
            if (percent != reported) {
                reported = percent
                onProgress(percent)
            }
        }

        outputApk.delete()
        val records = ArrayList<Record>(total)
        var finalPosition = -1L

        try {
            FileOutputStream(outputApk, false).buffered(BUFFER_SIZE).use { out ->
                var position = 0L

                RandomAccessFile(sourceApk, "r").use { source ->
                    log.step(context.getString(R.string.patch_log_kernel_stub, bootDexName))

                    var hostDataOffset = -1L
                    if (embedSource) {
                        embeddedReady.await()
                        embeddedFailure.get()?.let { throw it }
                        val length = sourceApk.length()
                        val crc = embeddedCrc.get()
                        val hostEntry = addedEntry(sourceEntryName, STORED, hostStamp.first, hostStamp.second)
                        val headerOffset = position
                        val header = localHeader(hostEntry, headerOffset, crc, length, length, PAGE_ALIGNMENT)
                        out.write(header)
                        position += header.size
                        hostDataOffset = position
                        source.seek(0)
                        position += copyRange(source, length, out)
                        records += Record(hostEntry, headerOffset, crc, length, length)
                        log.step(context.getString(R.string.patch_log_embed_size, PatchLog.mb(length)))
                        advance()
                    }

                    for (step in plan) {
                        when (step) {
                            is Plan.Carried -> {
                                val entry = step.entry
                                if (embedSource && entry.name != MANIFEST) {
                                    records += Record(
                                        entry,
                                        hostDataOffset + entry.headerOffset,
                                        entry.crc,
                                        entry.compressedSize,
                                        entry.uncompressedSize,
                                        virtual = true,
                                    )
                                    advance()
                                    continue
                                }
                                val written = writeCarried(source, entry, manifest, out, position)
                                position += written.first
                                records += written.second
                                advance()
                            }

                            is Plan.Injected -> {
                                val item = step.added
                                val entry = addedEntry(item.name, item.method, item.dosTime, item.dosDate)
                                val data = requireNotNull(item.data).invoke()
                                val payload = compress(data, item.method)
                                val crc = crc32(data)
                                val headerOffset = position
                                val header = localHeader(
                                    entry = entry,
                                    headerOffset = headerOffset,
                                    crc = crc,
                                    compressed = payload.size.toLong(),
                                    uncompressed = data.size.toLong(),
                                )
                                out.write(header)
                                position += header.size
                                out.write(payload)
                                position += payload.size
                                records += Record(entry, headerOffset, crc, payload.size.toLong(), data.size.toLong())
                                advance()
                            }
                        }
                    }
                }

                val centralOffset = position
                var centralSize = 0L
                for (record in records) {
                    val bytes = centralRecord(record)
                    out.write(bytes)
                    centralSize += bytes.size
                }
                endOfCentralDirectory(out, records.size, centralOffset, centralSize)
                finalPosition = centralOffset + centralSize + END_OF_CENTRAL_SIZE
            }
        } catch (error: Throwable) {
            outputApk.delete()
            log.step(context.getString(R.string.patch_log_write_failed, outputApk.name, error.message.orEmpty()))
            throw error
        }
        log.milestone(
            context.getString(
                R.string.patch_log_archive_written,
                PatchLog.mb(outputApk.length()),
                PatchLog.secs(System.currentTimeMillis() - writeStart),
            ),
        )
        log.debug(
            context.getString(R.string.patch_log_archive_position, finalPosition, outputApk.length(), carried.size),
        )
    }

    private fun writeCarried(
        source: RandomAccessFile,
        entry: Entry,
        manifest: ByteArray,
        out: OutputStream,
        headerOffset: Long,
    ): Pair<Long, Record> {
        val data = if (entry.name == MANIFEST) manifest else null
        val payload = if (data != null) compress(data, entry.method) else null
        val crc = if (data != null) crc32(data) else entry.crc
        val compressed = payload?.size?.toLong() ?: entry.compressedSize
        val uncompressed = data?.size?.toLong() ?: entry.uncompressedSize
        val header = localHeader(entry, headerOffset, crc, compressed, uncompressed)
        out.write(header)
        var written = header.size.toLong()
        if (payload != null) {
            out.write(payload)
            written += payload.size
        } else {
            source.seek(entry.dataStart)
            written += copyRange(source, entry.compressedSize, out)
        }
        return written to Record(entry, headerOffset, crc, compressed, uncompressed)
    }

    private fun nextBootDexName(entries: List<Entry>, occupied: String): String {
        val taken = entries.mapTo(HashSet()) { it.name }
        taken.add(occupied)
        for (index in 2..99) {
            val candidate = "classes$index.dex"
            if (candidate !in taken) return candidate
        }
        error(context.getString(R.string.patch_error_dex_slots_full))
    }
    private fun isLegacySignatureEntry(name: String): Boolean {
        if (!name.startsWith("META-INF/", ignoreCase = true)) return false
        if (name.count { it == '/' } != 1) return false
        val lowered = name.lowercase()
        return lowered.endsWith(".sf") ||
            lowered.endsWith(".mf") ||
            lowered.endsWith(".rsa") ||
            lowered.endsWith(".dsa") ||
            lowered.endsWith(".ec") ||
            lowered.endsWith(".sig")
    }
    private fun modeTimestamp(carried: List<Entry>): Pair<Int, Int> {
        if (carried.isEmpty()) return 0 to DOS_DATE_EPOCH
        val counts = HashMap<Long, Int>()
        for (entry in carried) {
            val key = (entry.dosDate.toLong() shl 16) or entry.dosTime.toLong()
            counts[key] = (counts[key] ?: 0) + 1
        }
        var bestKey = -1L
        var bestCount = 0
        for (entry in carried) {
            val key = (entry.dosDate.toLong() shl 16) or entry.dosTime.toLong()
            val count = counts.getValue(key)
            if (count > bestCount) {
                bestCount = count
                bestKey = key
            }
        }
        return (bestKey and 0xFFFF).toInt() to (bestKey shr 16).toInt()
    }

    private fun timestampText(stamp: Pair<Int, Int>): String {
        val date = stamp.second
        val time = stamp.first
        val year = 1980 + ((date shr 9) and 0x7F)
        val month = (date shr 5) and 0x0F
        val day = date and 0x1F
        val hour = (time shr 11) and 0x1F
        val minute = (time shr 5) and 0x3F
        val second = (time and 0x1F) * 2
        return "%04d-%02d-%02d %02d:%02d:%02d".format(year, month, day, hour, minute, second)
    }

    private fun addedEntry(name: String, method: Int, dosTime: Int = 0, dosDate: Int = DOS_DATE_EPOCH): Entry = Entry(
        name = name,
        nameBytes = name.toByteArray(Charsets.UTF_8),
        extra = EMPTY,
        comment = EMPTY,
        versionMadeBy = HOST_SYSTEM,
        versionNeeded = VERSION_NEEDED,
        flags = FLAG_UTF8,
        method = method,
        dosTime = dosTime,
        dosDate = dosDate,
        crc = 0L,
        compressedSize = 0L,
        uncompressedSize = 0L,
        internalAttrs = 0,
        externalAttrs = 0L,
        dataStart = 0L,
    )

    private fun localHeader(
        entry: Entry,
        headerOffset: Long,
        crc: Long,
        compressed: Long,
        uncompressed: Long,
        alignmentOverride: Int = 0,
    ): ByteArray {
        require(compressed in 0..UINT32_MAX && uncompressed in 0..UINT32_MAX) { context.getString(R.string.patch_error_entry_exceeds_zip) }
        val extra = alignedExtra(entry, headerOffset, alignmentOverride)
        val buffer = ByteBuffer.allocate(LOCAL_HEADER_SIZE + entry.nameBytes.size + extra.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(LOCAL_HEADER_SIG)
        buffer.putShort(entry.versionNeeded.toShort())
        buffer.putShort((entry.flags and FLAG_DATA_DESCRIPTOR.inv()).toShort())
        buffer.putShort(entry.method.toShort())
        buffer.putShort(entry.dosTime.toShort())
        buffer.putShort(entry.dosDate.toShort())
        buffer.putInt(crc.toInt())
        buffer.putInt(compressed.toInt())
        buffer.putInt(uncompressed.toInt())
        buffer.putShort(entry.nameBytes.size.toShort())
        buffer.putShort(extra.size.toShort())
        buffer.put(entry.nameBytes)
        buffer.put(extra)
        return buffer.array()
    }

    private fun alignedExtra(entry: Entry, headerOffset: Long, alignmentOverride: Int = 0): ByteArray {
        val multiple = (if (alignmentOverride > 0) alignmentOverride else alignmentOf(entry)).toLong()
        if (multiple <= 1L) return entry.extra
        val prefix = headerOffset + LOCAL_HEADER_SIZE + entry.nameBytes.size
        if ((prefix + entry.extra.size) % multiple == 0L) return entry.extra
        var total = entry.extra.size.toLong() + ALIGN_FIELD_OVERHEAD
        while ((prefix + total) % multiple != 0L) total++
        if (total - entry.extra.size - 4 > MAX_EXTRA_FIELD) return entry.extra
        val fieldSize = (total - entry.extra.size - 4).toInt()
        val extra = ByteArray(total.toInt())
        System.arraycopy(entry.extra, 0, extra, 0, entry.extra.size)
        var index = entry.extra.size
        extra[index++] = (ALIGN_ID and 0xFF).toByte()
        extra[index++] = ((ALIGN_ID shr 8) and 0xFF).toByte()
        extra[index++] = (fieldSize and 0xFF).toByte()
        extra[index++] = ((fieldSize shr 8) and 0xFF).toByte()
        extra[index++] = (multiple.toInt() and 0xFF).toByte()
        extra[index++] = ((multiple.toInt() shr 8) and 0xFF).toByte()
        return extra
    }

    private fun alignmentOf(entry: Entry): Int = when {
        entry.method != STORED -> 1
        entry.name.endsWith(".so") -> PAGE_ALIGNMENT
        else -> DATA_ALIGNMENT
    }

    private fun centralRecord(record: Record): ByteArray {
        val entry = record.entry
        val buffer = ByteBuffer
            .allocate(CENTRAL_HEADER_SIZE + entry.nameBytes.size + entry.extra.size + entry.comment.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(CENTRAL_HEADER_SIG)
        buffer.putShort(entry.versionMadeBy.toShort())
        buffer.putShort(entry.versionNeeded.toShort())
        val flags = if (record.virtual) entry.flags else entry.flags and FLAG_DATA_DESCRIPTOR.inv()
        buffer.putShort(flags.toShort())
        buffer.putShort(entry.method.toShort())
        buffer.putShort(entry.dosTime.toShort())
        buffer.putShort(entry.dosDate.toShort())
        buffer.putInt(record.crc.toInt())
        buffer.putInt(record.compressed.toInt())
        buffer.putInt(record.uncompressed.toInt())
        buffer.putShort(entry.nameBytes.size.toShort())
        buffer.putShort(entry.extra.size.toShort())
        buffer.putShort(entry.comment.size.toShort())
        buffer.putShort(0)
        buffer.putShort(entry.internalAttrs.toShort())
        buffer.putInt(entry.externalAttrs.toInt())
        buffer.putInt(record.offset.toInt())
        buffer.put(entry.nameBytes)
        buffer.put(entry.extra)
        buffer.put(entry.comment)
        return buffer.array()
    }

    private fun endOfCentralDirectory(out: OutputStream, count: Int, centralOffset: Long, centralSize: Long) {
        require(count in 0..UINT16_MAX && centralOffset in 0..UINT32_MAX && centralSize in 0..UINT32_MAX) {
            context.getString(R.string.patch_error_apk_exceeds_zip)
        }
        val buffer = ByteBuffer.allocate(END_OF_CENTRAL_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(END_OF_CENTRAL_SIG)
        buffer.putShort(0)
        buffer.putShort(0)
        buffer.putShort(count.toShort())
        buffer.putShort(count.toShort())
        buffer.putInt(centralSize.toInt())
        buffer.putInt(centralOffset.toInt())
        buffer.putShort(0)
        out.write(buffer.array())
    }

    private fun readCentralDirectory(source: RandomAccessFile, length: Long): List<Entry> {
        require(length >= END_OF_CENTRAL_SIZE) { context.getString(R.string.patch_error_invalid_apk) }
        val endOffset = findEndOfCentralDirectory(source, length)
        val end = ByteArray(END_OF_CENTRAL_SIZE)
        source.seek(endOffset)
        source.readFully(end)
        val centralSize = readUInt32(end, 12)
        val centralOffset = readUInt32(end, 16)
        require(centralSize != UINT32_MAX && centralOffset != UINT32_MAX) { context.getString(R.string.patch_error_zip64_apk) }
        require(centralSize in 1..MAX_CENTRAL_SIZE) { context.getString(R.string.patch_error_central_size) }
        require(centralOffset + centralSize <= length) { context.getString(R.string.patch_error_central_offset) }

        val directory = ByteArray(centralSize.toInt())
        source.seek(centralOffset)
        source.readFully(directory)
        val buffer = ByteBuffer.wrap(directory).order(ByteOrder.LITTLE_ENDIAN)

        val entries = ArrayList<Entry>()
        while (buffer.remaining() >= CENTRAL_HEADER_SIZE && buffer.int == CENTRAL_HEADER_SIG) {
            val versionMadeBy = buffer.short.toInt() and 0xFFFF
            val versionNeeded = buffer.short.toInt() and 0xFFFF
            val flags = buffer.short.toInt() and 0xFFFF
            val method = buffer.short.toInt() and 0xFFFF
            val dosTime = buffer.short.toInt() and 0xFFFF
            val dosDate = buffer.short.toInt() and 0xFFFF
            val crc = buffer.int.toLong() and UINT32_MAX
            val compressed = buffer.int.toLong() and UINT32_MAX
            val uncompressed = buffer.int.toLong() and UINT32_MAX
            val nameLength = buffer.short.toInt() and 0xFFFF
            val extraLength = buffer.short.toInt() and 0xFFFF
            val commentLength = buffer.short.toInt() and 0xFFFF
            buffer.short
            val internalAttrs = buffer.short.toInt() and 0xFFFF
            val externalAttrs = buffer.int.toLong() and UINT32_MAX
            val localOffset = buffer.int.toLong() and UINT32_MAX
            require(buffer.remaining() >= nameLength + extraLength + commentLength) { context.getString(R.string.patch_error_central_structure) }
            val nameBytes = ByteArray(nameLength).also { buffer.get(it) }
            val extra = ByteArray(extraLength).also { buffer.get(it) }
            val comment = ByteArray(commentLength).also { buffer.get(it) }
            val name = String(nameBytes, if (flags and FLAG_UTF8 != 0) Charsets.UTF_8 else Charsets.ISO_8859_1)
            require(localOffset + LOCAL_HEADER_SIZE <= length) { context.getString(R.string.patch_error_entry_offset) }
            source.seek(localOffset)
            val header = ByteArray(LOCAL_HEADER_SIZE)
            source.readFully(header)
            require(readInt(header, 0) == LOCAL_HEADER_SIG) { context.getString(R.string.patch_error_entry_header) }
            val dataStart = localOffset + LOCAL_HEADER_SIZE +
                (readShort(header, 26).toLong()) + (readShort(header, 28).toLong())
            entries += Entry(
                name = name,
                nameBytes = nameBytes,
                extra = extra,
                comment = comment,
                versionMadeBy = versionMadeBy,
                versionNeeded = versionNeeded,
                flags = flags,
                method = method,
                dosTime = dosTime,
                dosDate = dosDate,
                crc = crc,
                compressedSize = compressed,
                uncompressedSize = uncompressed,
                internalAttrs = internalAttrs,
                externalAttrs = externalAttrs,
                dataStart = dataStart,
                headerOffset = localOffset,
            )
        }
        require(entries.isNotEmpty()) { context.getString(R.string.patch_error_no_entries) }
        return entries
    }

    private fun findEndOfCentralDirectory(source: RandomAccessFile, length: Long): Long {
        val window = minOf(length, SEARCH_WINDOW.toLong()).toInt()
        val buffer = ByteArray(window)
        source.seek(length - window)
        source.readFully(buffer)
        for (index in window - END_OF_CENTRAL_SIZE downTo 0) {
            if (readInt(buffer, index) != END_OF_CENTRAL_SIG) continue
            val comment = (buffer[index + 20].toInt() and 0xFF) or
                ((buffer[index + 21].toInt() and 0xFF) shl 8)
            if (index + END_OF_CENTRAL_SIZE + comment == window) return length - window + index
        }
        error(context.getString(R.string.patch_error_invalid_apk))
    }

    private fun readEntry(source: RandomAccessFile, entry: Entry): ByteArray {
        require(entry.compressedSize in 0..MAX_MANIFEST) { context.getString(R.string.patch_error_manifest_size) }
        val raw = ByteArray(entry.compressedSize.toInt())
        source.seek(entry.dataStart)
        source.readFully(raw)
        return when (entry.method) {
            STORED -> raw
            DEFLATED -> inflate(raw, entry.uncompressedSize)
            else -> error(context.getString(R.string.patch_error_unsupported_compression))
        }
    }

    private fun inflate(raw: ByteArray, size: Long): ByteArray {
        require(size in 0..MAX_MANIFEST) { context.getString(R.string.patch_error_manifest_size) }
        val inflater = Inflater(true)
        try {
            inflater.setInput(raw)
            val out = ByteArray(size.toInt())
            var offset = 0
            while (!inflater.finished() && offset < out.size) {
                val produced = inflater.inflate(out, offset, out.size - offset)
                if (produced <= 0) break
                offset += produced
            }
            return if (offset == out.size) out else out.copyOf(offset)
        } finally {
            inflater.end()
        }
    }

    private fun compress(data: ByteArray, method: Int): ByteArray = when (method) {
        STORED -> data
        DEFLATED -> deflate(data)
        else -> error(context.getString(R.string.patch_error_unsupported_compression))
    }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED, true)
        try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream(data.size.coerceAtLeast(DEFLATE_CHUNK))
            val buffer = ByteArray(DEFLATE_CHUNK)
            while (!deflater.finished()) {
                val produced = deflater.deflate(buffer)
                if (produced <= 0) break
                out.write(buffer, 0, produced)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun copyRange(source: RandomAccessFile, length: Long, out: OutputStream): Long {
        if (length <= 0L) return 0L
        val buffer = ByteArray(BUFFER_SIZE)
        var remaining = length
        while (remaining > 0L) {
            val read = source.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
            if (read <= 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
        require(remaining == 0L) { context.getString(R.string.patch_error_apk_data_incomplete) }
        return length
    }

    private fun crcFile(file: File): Long {
        val crc = CRC32()
        val buffer = ByteArray(CRC_BUFFER)
        file.inputStream().buffered(CRC_BUFFER).use { input ->
            var read = input.read(buffer)
            while (read > 0) {
                crc.update(buffer, 0, read)
                read = input.read(buffer)
            }
        }
        return crc.value
    }

    private fun asset(name: String): ByteArray = context.assets.open(name).use { it.readBytes() }

    private fun hasAsset(name: String): Boolean = try {
        context.assets.open(name).use { }
        true
    } catch (ignored: Throwable) {
        false
    }

    private fun nextBootDexIndex(entries: List<Entry>): Int {
        var max = 0
        var found = false
        for (entry in entries) {
            val name = entry.name
            if (name == "classes.dex") {
                found = true
                max = maxOf(max, 1)
            } else if (name.startsWith("classes") && name.endsWith(".dex")) {
                val index = name.removePrefix("classes").removeSuffix(".dex").toIntOrNull() ?: continue
                found = true
                max = maxOf(max, index)
            }
        }
        return if (!found) 1 else max + 1
    }

    private fun readRecordedSigning(apk: File, log: PatchLog, preferred: String? = null): Pair<String, String>? {
        val names = buildList {
            preferred?.takeIf { it.isNotBlank() }?.let { add(it) }
            add(CONFIG_ENTRY)
            add(LEGACY_DIR + "config.json")
        }.distinct()
        return runCatching {
            ZipFile(apk).use { zip ->
                for (name in names) {
                    val entry = zip.getEntry(name) ?: continue
                    if (entry.size <= 0 || entry.size > MAX_RECORDED_CONFIG) continue
                    val text = zip.getInputStream(entry).use { String(it.readBytes(), Charsets.UTF_8) }
                    val json = JSONObject(text)
                    val sign = json.optString("sign", "")
                    val details = json.optString("signing_details", "")
                    if (sign.isBlank() && details.isBlank()) continue
                    log.debug(
                        context.getString(
                            R.string.patch_log_read_recorded_sign,
                            name,
                            sign.length,
                            details.length,
                        ),
                    )
                    return@use sign to details
                }
                null
            }
        }.onFailure {
            log.debug(context.getString(R.string.patch_log_read_recorded_sign_failed, it.message.orEmpty()))
        }.getOrNull()
    }

    private fun assertSigningOrigin(
        source: File,
        recorded: Pair<String, String>?,
        hadInjected: Boolean,
        embedSource: Boolean,
        options: Options,
        log: PatchLog,
    ) {
        if (!hadInjected || embedSource) return
        if (recorded != null) return
        val own = runCatching { signaturesJson(packageInfoOf(source)) }.getOrNull()
        if (own.isNullOrBlank() || own == "[]") return
        log.step(
            context.getString(R.string.patch_log_legacy_signing_risk),
        )
        error(
            context.getString(R.string.patch_error_unknown_original_signature),
        )
    }

    private fun buildConfig(
        info: PackageInfo?,
        originalFactory: String?,
        options: Options,
        apk: File,
        layout: InjectLayout?,
        recordedSign: String? = null,
        recordedSigningDetails: String? = null,
    ): String {
        val json = JSONObject()
        json.put("hook_core", options.hookCore)
        json.put("app_component_name", originalFactory.orEmpty())
        json.put("sign", recordedSign ?: signaturesJson(info))
        json.put("sig_mode", SettingsStore.normalizedSigMode(options.sigMode))
        json.put("signing_details", signingDetailsPayload(recordedSigningDetails, apk))
        json.put("ver", RUNTIME_VERSION)
        json.put("build_nonce", nonce())
        json.put("bypass_sign_type", options.bypassLevel)
        json.put("manager_package", context.packageName)
        json.put("real_version_code", info?.longVersionCode ?: 0L)
        json.put("module_paths", JSONArray())
        layout?.intoJson(json)
        return json.toString().replace("\\/", "/")
    }

    @Suppress("DEPRECATION")
    private fun signaturesJson(info: PackageInfo?): String {
        val array = JSONArray()
        val signs = info?.signatures ?: return array.toString()
        for (sign in signs) {
            array.put(sign.toByteArray().toHex())
        }
        return array.toString()
    }

    private fun signingDetailsPayload(recorded: String?, apk: File): Any {
        val raw = recorded ?: signingDetailsJson(apk)
        return runCatching { JSONObject(raw) }.getOrDefault(raw)
    }
    fun signingDetailsJson(apk: File): String {
        val json = JSONObject()
        @Suppress("NewApi")
        val signing = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfoOf(apk, PackageManager.GET_SIGNING_CERTIFICATES)?.signingInfo
            } else {
                null
            }
        }.getOrNull()
        if (signing != null) {
            @Suppress("NewApi")
            val apkCerts = runCatching { signing.apkContentsSigners }.getOrNull()
            val current = if (apkCerts.isNullOrEmpty()) legacySignatures(apk) else apkCerts
            json.put("scheme", signingSchemeVersion(signing))
            json.put("apk", certificatesJson(current))
            json.put("history", certificatesJson(current))
            json.put("oldest", certificatesJson(current))
            return json.toString()
        }
        val legacy = legacySignatures(apk)
        json.put("scheme", 1)
        json.put("apk", certificatesJson(legacy))
        json.put("history", certificatesJson(legacy))
        json.put("oldest", certificatesJson(legacy))
        return json.toString()
    }

    @Suppress("NewApi")
    private fun signingSchemeVersion(info: SigningInfo): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return 1
        val value = runCatching { info.schemeVersion }.getOrDefault(0)
        return if (value > 0) value else 3
    }

    @Suppress("DEPRECATION")
    private fun legacySignatures(apk: File): Array<Signature>? =
        runCatching { packageInfoOf(apk)?.signatures }.getOrNull()

    private fun certificatesJson(signatures: Array<Signature>?): String {
        val array = JSONArray()
        signatures?.forEach { array.put(it.toByteArray().toHex()) }
        return array.toString()
    }

    private fun packageInfoOf(apk: File): PackageInfo? {
        @Suppress("DEPRECATION")
        val flags = PackageManager.GET_SIGNATURES
        return packageInfoOf(apk, flags)
    }

    private fun packageInfoOf(apk: File, flags: Int): PackageInfo? = runCatching {
        context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
    }.getOrNull()

    private fun nonce(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.toHex()
    }

    private fun ByteArray.toHex(): String {
        val text = StringBuilder(size * 2)
        for (byte in this) {
            text.append(HEX[(byte.toInt() shr 4) and 0x0F])
            text.append(HEX[byte.toInt() and 0x0F])
        }
        return text.toString()
    }

    private fun crc32(data: ByteArray): Long {
        val crc = CRC32()
        crc.update(data)
        return crc.value
    }

    private fun readInt(buffer: ByteArray, offset: Int): Int =
        (buffer[offset].toInt() and 0xFF) or
            ((buffer[offset + 1].toInt() and 0xFF) shl 8) or
            ((buffer[offset + 2].toInt() and 0xFF) shl 16) or
            ((buffer[offset + 3].toInt() and 0xFF) shl 24)

    private fun readUInt32(buffer: ByteArray, offset: Int): Long = readInt(buffer, offset).toLong() and UINT32_MAX

    private fun readShort(buffer: ByteArray, offset: Int): Int =
        (buffer[offset].toInt() and 0xFF) or ((buffer[offset + 1].toInt() and 0xFF) shl 8)

    private class Entry(
        val name: String,
        val nameBytes: ByteArray,
        val extra: ByteArray,
        val comment: ByteArray,
        val versionMadeBy: Int,
        val versionNeeded: Int,
        val flags: Int,
        val method: Int,
        val dosTime: Int,
        val dosDate: Int,
        val crc: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val internalAttrs: Int,
        val externalAttrs: Long,
        val dataStart: Long,
        val headerOffset: Long = 0L,
    )

    private class Record(
        val entry: Entry,
        val offset: Long,
        val crc: Long,
        val compressed: Long,
        val uncompressed: Long,
        val virtual: Boolean = false,
    )

    private sealed class Plan {
        class Carried(val entry: Entry) : Plan()
        class Injected(val added: Added) : Plan()
    }

    private class Added(
        val name: String,
        val method: Int,
        val data: (() -> ByteArray)?,
    ) {
        var dosTime: Int = 0
        var dosDate: Int = DOS_DATE_EPOCH
    }

    private companion object {
        const val MANIFEST = "AndroidManifest.xml"
        const val SOURCE_ENTRY = "xp/source.apk"
        const val ORIGINAL_MANIFEST_ENTRY = "xp/source.manifest"
        const val CORE_ENTRY = "xp/core.dex"
        const val CONFIG_ENTRY = "xp/config.json"
        const val HOOK_DEX_ENTRY = "xp/hook_core.dex"
        const val HOOK_SO_ENTRY = "xp/hook_core.so"
        const val STUB_CLASS = "io.xpatch.stub.AppEntry"
        const val MT_PROVIDER_CLASS = "io.xpatch.fileprovider.XpFilesProvider"
        const val MT_WAKEUP_CLASS = "io.xpatch.fileprovider.XpFilesActivity"

        const val MODULE_CRASH_PERMISSION = "io.xpatch.permission.MODULE_CRASH"
        const val ATTR_FACTORY_NAME = "appComponentFactory"
        const val ATTR_NAME = "name"
        const val RUNTIME_VERSION = 43


        
        val LEGACY_STUB_CLASSES = setOf(
            "xpt.stub.AppEntry",
            "io.xpatch.stub.AppEntry",
        )

        val STUB_CLASS_DESCRIPTORS = setOf(
            "Lxpt/stub/AppEntry;",
            "Lio/xpatch/stub/AppEntry;",
        )

        const val LEGACY_WAKEUP_CLASS = "bin.mt.file.content.MTDataFilesWakeUpActivity"

        val INJECTED_NAMES = setOf(
            "xp/core.dex",
            "xp/hook_core.dex",
            "xp/hook_core.so",
            "xp/hook_core_x86_64.so",
            "xp/xp89.dex",
            "xp/xp100.dex",
            "xp/xp101.dex",
            "xp/xp102.dex",
            "xp/source.apk",
            "xp/o_app.apk",
            ORIGINAL_MANIFEST_ENTRY,
            "xp/config.json",
            "xp/pkg",
            "xp/fp",
            "xp/file_provider",
            LEGACY_DIR + "config.json",
            LEGACY_DIR + "core.dex",
        )

        const val LEGACY_DIR = "xpt/"

        val LEGACY_PREFIXES = listOf(
            LEGACY_DIR,
        )

        val LEGACY_NAMES = setOf(
            "assets/xposed_init",
            "META-INF/xposed/module.prop",
            "META-INF/xposed/java_init.list",
        )

        val INJECTED_PREFIXES = listOf(
            "xp/",
            LEGACY_DIR,
        )

        val SOURCE_NAMES = listOf(
            "xp/source.apk",
            "xp/o_app.apk",
        )

        val KNOWN_LAYOUTS = SOURCE_NAMES.toSet()

        val SOURCE_HINTS = listOf("source", "origin", "original", "base", "raw")

        const val APK_SUFFIX = ".apk"
        const val MIN_EMBEDDED = 100L * 1024
        const val MAX_EMBED_OVERHEAD = 32L * 1024 * 1024
        const val MAX_STRIP_DEPTH = 5
        const val NESTED_APK_COST_LIMIT = 0.25
        const val MAX_BOOTDEX = 2L * 1024 * 1024
        const val MAX_RECORDED_CONFIG = 256L * 1024

        fun isInjectedEntry(name: String): Boolean =
            name in INJECTED_NAMES ||
                LEGACY_PREFIXES.any { name.startsWith(it) } ||
                name in LEGACY_NAMES


        fun isBootDexName(name: String): Boolean =
            name == "classes.dex" ||
                (name.startsWith("classes") && name.endsWith(".dex") &&
                    name.removePrefix("classes").removeSuffix(".dex").toIntOrNull() != null)

        fun preferredSourceNames(preferred: String?): List<String> {
            val names = LinkedHashSet<String>()
            preferred?.trim()?.takeIf { it.isNotEmpty() }?.let { names += it }
            names += SOURCE_NAMES
            return names.toList()
        }

        fun embeddedSourceOf(name: String): Boolean = name in SOURCE_NAMES

        const val STORED = 0
        const val DEFLATED = 8

        const val LOCAL_HEADER_SIG = 0x04034b50
        const val CENTRAL_HEADER_SIG = 0x02014b50
        const val END_OF_CENTRAL_SIG = 0x06054b50

        const val LOCAL_HEADER_SIZE = 30
        const val CENTRAL_HEADER_SIZE = 46
        const val END_OF_CENTRAL_SIZE = 22

        const val FLAG_DATA_DESCRIPTOR = 0x0008
        const val FLAG_UTF8 = 0x0800
        const val HOST_SYSTEM = 20
        const val VERSION_NEEDED = 20
        const val DOS_DATE_EPOCH = 0x0021

        const val ALIGN_ID = 0xd935
        const val ALIGN_FIELD_OVERHEAD = 6
        const val DATA_ALIGNMENT = 4
        const val PAGE_ALIGNMENT = 16 * 1024
        const val MAX_EXTRA_FIELD = 0xFFFF

        const val UINT32_MAX = 0xFFFFFFFFL
        const val UINT16_MAX = 0xFFFFL

        const val BUFFER_SIZE = 256 * 1024
        const val CRC_BUFFER = 256 * 1024
        const val DEFLATE_CHUNK = 16 * 1024
        const val SEARCH_WINDOW = 0xFFFF + END_OF_CENTRAL_SIZE
        const val MAX_CENTRAL_SIZE = 64L * 1024 * 1024
        const val MAX_MANIFEST = 32L * 1024 * 1024
        const val DONE_PROGRESS = 55

        val EMPTY = ByteArray(0)
        val HEX = "0123456789abcdef".toCharArray()
    }
}
