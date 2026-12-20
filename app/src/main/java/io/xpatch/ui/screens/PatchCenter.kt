package io.xpatch.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.xpatch.R
import io.xpatch.data.DiagLog
import io.xpatch.data.ManagerServices
import io.xpatch.data.PatchRecord
import io.xpatch.data.ScopeStore
import io.xpatch.data.UserDirectory
import io.xpatch.patch.PatchFingerprint
import io.xpatch.patch.PatchOptions
import io.xpatch.patch.PatchService
import io.xpatch.patch.SilentInstaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class PatchState(
    val busyText: String? = null,
    val running: Boolean = false,
    val progress: Int = 0,
    val failure: String? = null,
    val pageFailure: String? = null,
    val result: PatchService.Outcome? = null,
    val pendingInstall: PatchService.Outcome? = null,
    val pendingInstallUsers: Set<Int> = emptySet(),
    val showPendingUserDialog: Boolean = false,
    val confirmInstall: PatchService.Outcome? = null,
    val pendingUninstall: PatchService.Outcome? = null,
    val uninstallingTarget: PatchService.Outcome? = null,
    val installBlocked: InstallBlock? = null,
    val currentRecordId: String? = null,
    val log: List<String> = emptyList(),
)

internal sealed interface PatchEvent {
    data class Installed(val outcome: PatchService.Outcome, val message: String) : PatchEvent
    data class FallbackInstall(val outcome: PatchService.Outcome, val message: String) : PatchEvent
    data class RecordSaved(val recordId: String) : PatchEvent
}

internal class PatchCenter(
    private val services: ManagerServices,
    private val settings: SettingsCenter,
) : ViewModel() {

    private val _state = MutableStateFlow(PatchState())
    val state: StateFlow<PatchState> = _state.asStateFlow()

    private val _events = Channel<PatchEvent>(Channel.BUFFERED)
    val events: Flow<PatchEvent> = _events.receiveAsFlow()

    fun appendLog(line: String) {
        _state.update { it.copy(log = it.log + line) }
    }

    fun clearLog() {
        _state.update { it.copy(log = emptyList()) }
    }

    fun setBusy(text: String?) {
        _state.update { it.copy(busyText = text) }
    }

    fun setProgress(value: Int) {
        _state.update { it.copy(progress = value) }
    }

    fun setRunning(running: Boolean) {
        _state.update { it.copy(running = running) }
    }

    fun setFailure(text: String?) {
        _state.update { it.copy(failure = text) }
    }

    fun setPageFailure(text: String?) {
        _state.update { it.copy(pageFailure = text) }
    }

    fun setResult(outcome: PatchService.Outcome?) {
        _state.update { it.copy(result = outcome) }
    }

    fun setPendingInstall(outcome: PatchService.Outcome?) {
        _state.update { it.copy(pendingInstall = outcome) }
    }

    fun setPendingInstallUsers(users: Set<Int>) {
        _state.update { it.copy(pendingInstallUsers = users) }
    }

    fun setShowPendingUserDialog(show: Boolean) {
        _state.update { it.copy(showPendingUserDialog = show) }
    }

    fun setConfirmInstall(outcome: PatchService.Outcome?) {
        _state.update { it.copy(confirmInstall = outcome) }
    }

    fun setPendingUninstall(outcome: PatchService.Outcome?) {
        _state.update { it.copy(pendingUninstall = outcome) }
    }

    fun setUninstallingTarget(outcome: PatchService.Outcome?) {
        _state.update { it.copy(uninstallingTarget = outcome) }
    }

    fun setInstallBlocked(block: InstallBlock?) {
        _state.update { it.copy(installBlocked = block) }
    }

    fun setCurrentRecordId(id: String?) {
        _state.update { it.copy(currentRecordId = id) }
    }

    fun startPatch(target: PatchTarget, options: PatchOptions) {
        viewModelScope.launch {
            services.settingsStore.setHookCore(options.hookCore)
            services.settingsStore.setSignatureBypassLevel(options.bypassLevel)
            services.settingsStore.setInjectSignature(options.injectSignature)
            services.settingsStore.setFileProvider(options.fileProvider)
            services.settingsStore.setForceOverwrite(options.forceOverwrite)
            services.settingsStore.setSigMode(options.sigMode)
            services.settingsStore.setInjectObfuscate(options.obfuscate)
            services.settingsStore.setInjectKeepCrashPermission(options.obfuscateKeepCrashPermission)
            settings.update {
                it.copy(
                    hookCore = options.hookCore,
                    signatureBypassLevel = options.bypassLevel,
                    injectSignature = options.injectSignature,
                    fileProvider = options.fileProvider,
                    forceOverwrite = options.forceOverwrite,
                    sigMode = options.sigMode,
                    injectObfuscate = options.obfuscate,
                    injectKeepCrashPermission = options.obfuscateKeepCrashPermission,
                )
            }

            val sourceKey = patchSourceKey(target)
            val fingerprint = PatchFingerprint.of(sourceKey, options)
            val summary = PatchFingerprint.summary(services.context, options)
            val recordVersionName = options.versionName ?: patchVersionName(target)
            val recordVersionCode = options.versionCode?.toLong() ?: patchVersionCode(target)

            _state.update {
                it.copy(
                    busyText = null,
                    log = emptyList(),
                    progress = 0,
                    failure = null,
                    running = true,
                )
            }

            val logLevel = services.settingsStore.load().patchLogLevel
            runCatching {
                when (target) {
                    is PatchTarget.Installed -> services.patchService.build(
                        target.app,
                        options,
                        logLevel,
                        onLog = ::appendLog,
                        onProgress = { value -> _state.update { it.copy(progress = value) } },
                    )

                    is PatchTarget.FromFile -> services.patchService.buildFromFile(
                        target.file,
                        target.label,
                        options,
                        logLevel,
                        onLog = ::appendLog,
                        onProgress = { value -> _state.update { it.copy(progress = value) } },
                    )
                }
            }.onSuccess { outcome ->
                DiagLog.add(1, 3)
                _state.update { it.copy(progress = 100, result = outcome) }
                val record = PatchRecord(
                    id = services.historyStore.newId(),
                    time = System.currentTimeMillis(),
                    packageName = outcome.packageName,
                    label = outcome.label,
                    versionName = recordVersionName,
                    versionCode = recordVersionCode,
                    sourceKey = sourceKey,
                    fingerprint = fingerprint,
                    optionSummary = summary,
                    apkPath = outcome.apk.absolutePath,
                    apkSize = outcome.apk.length(),
                    apkModified = outcome.apk.lastModified(),
                    bootDex = outcome.bootDex,
                    originalFactory = outcome.originalFactory,
                    config = outcome.config,
                    forceOverwrite = outcome.forceOverwrite,
                )
                withContext(Dispatchers.IO) { services.historyStore.record(record) }
                _state.update { it.copy(currentRecordId = record.id) }
                _events.send(PatchEvent.RecordSaved(record.id))
            }.onFailure { error ->
                if (error is CancellationException) throw error
                DiagLog.add(3, 3)
                _state.update { it.copy(failure = error.message ?: services.context.getString(R.string.error_unknown)) }
            }
            _state.update { it.copy(running = false) }
        }
    }

    fun install(outcome: PatchService.Outcome) {
        viewModelScope.launch {
            val currentUser = UserDirectory.currentUserId()
            val targets = outcome.installUsers.ifEmpty { setOf(currentUser) }.toSortedSet()
            val others = targets.filter { it != currentUser }
            _state.update {
                it.copy(
                    busyText = if (services.registry.state.value.available) {
                        services.context.getString(R.string.patch_busy_install_shizuku)
                    } else {
                        null
                    },
                )
            }
            try {
                val step = if (outcome.forceOverwrite) {
                    _state.update { it.copy(busyText = services.context.getString(R.string.patch_busy_force_overwrite)) }
                    services.installer.installForceOverwrite(outcome.apk, outcome.packageName)
                } else {
                    services.installer.install(outcome.apk, outcome.packageName, targets)
                }
                when (step) {
                    is SilentInstaller.Result.Success -> {
                        _state.update { it.copy(busyText = null) }
                        if (outcome.restore) {
                            services.userPackages.invalidate()
                        } else {
                            withContext(Dispatchers.IO) { syncInstalledScope(outcome.packageName, targets) }
                        }
                        _events.send(PatchEvent.Installed(outcome, step.message))
                    }
                    is SilentInstaller.Result.Failure -> {
                        if (outcome.forceOverwrite) {
                            _state.update {
                                it.copy(
                                    busyText = null,
                                    failure = step.message + services.context.getString(R.string.patch_force_overwrite_failed_hint),
                                )
                            }
                        } else {
                            _state.update { it.copy(busyText = null) }
                            _events.send(PatchEvent.FallbackInstall(outcome, step.message))
                        }
                    }
                    SilentInstaller.Result.Unavailable -> {
                        if (outcome.forceOverwrite || others.isNotEmpty()) {
                            _state.update {
                                it.copy(
                                    busyText = null,
                                    failure = services.context.getString(R.string.patch_other_user_needs_shizuku),
                                )
                            }
                        } else {
                            _state.update { it.copy(busyText = null) }
                            _events.send(PatchEvent.FallbackInstall(outcome, ""))
                        }
                    }
                }
            } finally {
                _state.update { it.copy(busyText = null) }
            }
        }
    }

    private suspend fun syncInstalledScope(appPackage: String, userIds: Collection<Int>) {
        val currentUser = UserDirectory.currentUserId()
        val sourceModules = services.scopeStoreOf(currentUser).modulesOf(appPackage)
        userIds.distinct().forEach { userId ->
            if (userId != currentUser && sourceModules.isNotEmpty()) {
                runCatching {
                    ScopeStore(services.context, userId).copyAppScope(
                        ScopeStore(services.context, currentUser),
                        appPackage,
                    )
                }
            }
            val result = runCatching {
                services.scopeWriter.sync(appPackage, userId)
            }.getOrNull()
            if (result != null && !result.ok) {
                DiagLog.add(3, 6)
            }
        }
        services.userPackages.invalidate()
    }
}

internal data class ScopeState(
    val syncTick: Int = 0,
    val lastFailure: String? = null,
)

internal class ScopeCenter(
    private val services: ManagerServices,
) : ViewModel() {

    private val _state = MutableStateFlow(ScopeState())
    val state: StateFlow<ScopeState> = _state.asStateFlow()

    private val syncLocks = HashMap<String, Mutex>()

    fun setScopeFor(modulePackage: String, appPackage: String, inScope: Boolean, userId: Int) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ScopeStore(services.context, userId)
                    .setInScope(modulePackage, appPackage, inScope)
            }
            syncScopeFile(appPackage, userId)
            if (userId == UserDirectory.currentUserId()) {
                services.repository.invalidate()
            }
            _state.update { it.copy(syncTick = it.syncTick + 1) }
        }
    }

    fun syncScopeFile(appPackage: String, userId: Int) {
        viewModelScope.launch {
            val lock = synchronized(syncLocks) {
                syncLocks.getOrPut("$userId:$appPackage") { Mutex() }
            }
            lock.withLock {
                val result = withContext(Dispatchers.IO) {
                    services.scopeWriter.sync(appPackage, userId)
                }
                if (!result.ok) {
                    DiagLog.add(3, 6)
                    _state.update { it.copy(lastFailure = result.failureText(services.context)) }
                } else if (userId == UserDirectory.currentUserId()) {
                    val version = services.repository.scopeSyncVersion(appPackage)
                    services.repository.acknowledgeScopeSync(appPackage, version)
                }
            }
        }
    }
}
