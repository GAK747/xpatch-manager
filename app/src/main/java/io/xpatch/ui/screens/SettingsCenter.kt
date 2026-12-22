package io.xpatch.ui.screens
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.xpatch.data.ColorPickerStyle
import io.xpatch.data.LiquidGlassLevel
import io.xpatch.data.LogLimitCleaner
import io.xpatch.data.ManagerServices
import io.xpatch.data.ManagerSettings
import io.xpatch.data.PaletteStyle
import io.xpatch.data.SignatureStore
import io.xpatch.data.SoftwareSource
import io.xpatch.data.ThemeColor
import io.xpatch.data.ThemeColorSpec
import io.xpatch.patch.PatchLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
internal class SettingsCenter(
    private val services: ManagerServices,
) : ViewModel() {

    private val store = services.settingsStore

    private val _settings = MutableStateFlow(store.load())
    val settings: StateFlow<ManagerSettings> = _settings.asStateFlow()

    private val _signatures = MutableStateFlow(emptyList<SignatureStore.Profile>())
    val signatures: StateFlow<List<SignatureStore.Profile>> = _signatures.asStateFlow()

    private val _defaultSignatureId = MutableStateFlow(SignatureStore.BUILTIN_XPATCH)
    val defaultSignatureId: StateFlow<String> = _defaultSignatureId.asStateFlow()

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                services.signatureStore.allProfiles() to services.signatureStore.defaultProfileId()
            }
            _signatures.value = loaded.first
            _defaultSignatureId.value = loaded.second
        }
    }

    fun reload() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { store.load() }
            _settings.value = loaded
        }
    }

    fun reloadSignatures() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                services.signatureStore.allProfiles() to services.signatureStore.defaultProfileId()
            }
            _signatures.value = loaded.first
            _defaultSignatureId.value = loaded.second
        }
    }

    fun update(transform: (ManagerSettings) -> ManagerSettings) {
        _settings.update { transform(it) }
    }

    fun setThemeMode(mode: Int) {
        store.setThemeMode(mode)
        update { it.copy(themeMode = mode) }
    }

    fun setThemeColor(color: ThemeColor) {
        store.setThemeColor(color)
        update { it.copy(themeColor = color) }
    }

    fun setCustomSeed(seed: Long) {
        store.setCustomSeed(seed)
        update { it.copy(customSeed = seed) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        store.setUseDynamicColor(enabled)
        update { it.copy(useDynamicColor = enabled) }
    }

    fun setUseMonet(enabled: Boolean) {
        store.setUseMonet(enabled)
        update { it.copy(useMonet = enabled) }
    }

    fun setPaletteStyle(style: PaletteStyle) {
        store.setPaletteStyle(style)
        update { it.copy(paletteStyle = style) }
    }

    fun setColorSpec(spec: ThemeColorSpec) {
        store.setColorSpec(spec)
        update { it.copy(colorSpec = spec) }
    }

    fun setColorPickerStyle(style: ColorPickerStyle) {
        store.setColorPickerStyle(style)
        update { it.copy(colorPickerStyle = style) }
    }

    fun setOledDark(enabled: Boolean) {
        store.setOledDark(enabled)
        update { it.copy(oledDark = enabled) }
    }

    fun setUseBlur(enabled: Boolean) {
        store.setUseBlur(enabled)
        update { it.copy(useBlur = enabled) }
    }

    fun setBottomBarStyle(style: Int) {
        store.setBottomBarStyle(style)
        update { it.copy(bottomBarStyle = style) }
    }

    fun setLiquidGlassLevel(level: LiquidGlassLevel) {
        store.setLiquidGlassLevel(level)
        update { it.copy(liquidGlassLevel = level) }
    }

    fun setShowSystemApps(show: Boolean) {
        store.setShowSystemApps(show)
        update { it.copy(showSystemApps = show) }
    }

    fun setInstallerPackage(packageName: String) {
        store.setInstallerPackage(packageName)
        update { it.copy(installerPackage = packageName) }
    }

    fun setInstallUsers(users: Set<Int>) {
        store.setInstallUsers(users)
        update { it.copy(installUsers = users) }
    }

    fun setPatchLogLevel(level: Int) {
        val normalized = PatchLog.normalize(level)
        store.setPatchLogLevel(normalized)
        update { it.copy(patchLogLevel = normalized) }
    }

    fun setLogSettings(settings: ManagerSettings) {
        store.setLogEnabled(settings.logEnabled)
        store.setLogLevelFilter(settings.logLevelFilter)
        store.setLogFileSizeLimitMb(settings.logFileSizeLimitMb)
        store.setLogLimitMode(settings.logLimitMode)
        store.setLogTotalSizeLimitMb(settings.logTotalSizeLimitMb)
        store.setLogEntryLimit(settings.logEntryLimit)
        store.setLogFileCountLimit(settings.logFileCountLimit)
        update {
            it.copy(
                logEnabled = settings.logEnabled,
                logLevelFilter = settings.logLevelFilter,
                logFileSizeLimitMb = settings.logFileSizeLimitMb,
                logLimitMode = settings.logLimitMode,
                logTotalSizeLimitMb = settings.logTotalSizeLimitMb,
                logEntryLimit = settings.logEntryLimit,
                logFileCountLimit = settings.logFileCountLimit,
            )
        }
        viewModelScope.launch(Dispatchers.IO) { LogLimitCleaner.enforce(services.context) }
    }

    fun setSoftwareSource(source: SoftwareSource) {
        store.setSoftwareSource(source)
        update { it.copy(softwareSource = source) }
    }

    fun setPatchHistoryLimit(limit: Int) {
        store.setPatchHistoryLimit(limit)
        update { it.copy(patchHistoryLimit = limit) }
    }

    fun setDeleteArtifactOnRemove(delete: Boolean) {
        store.setDeleteArtifactOnRemove(delete)
        update { it.copy(deleteArtifactOnRemove = delete) }
    }

    fun setSkipArtifactDeletePrompt(skip: Boolean) {
        store.setSkipArtifactDeletePrompt(skip)
        update { it.copy(skipArtifactDeletePrompt = skip) }
    }

    fun setFilePickerMode(mode: String) {
        store.setFilePickerMode(mode)
        update { it.copy(filePickerMode = mode) }
    }

    fun setLanguage(code: String) {
        store.setLanguage(code)
        update { it.copy(languageCode = code) }
    }

    fun clearExportTree() {
        store.clearExportTree()
        update { it.copy(exportTreeUri = "", exportTreeLabel = "") }
    }

    fun setForceOverwrite(on: Boolean) {
        store.setForceOverwrite(on)
        update { it.copy(forceOverwrite = on) }
    }

    fun setSigMode(mode: String) {
        store.setSigMode(mode)
        update { it.copy(sigMode = mode) }
    }

    fun setSignatureBypassLevel(level: Int) {
        store.setSignatureBypassLevel(level)
        update { it.copy(signatureBypassLevel = level) }
    }

    fun setInjectObfuscate(enabled: Boolean) {
        store.setInjectObfuscate(enabled)
        update { it.copy(injectObfuscate = enabled) }
    }

    fun setInjectKeepCrashPermission(enabled: Boolean) {
        store.setInjectKeepCrashPermission(enabled)
        update { it.copy(injectKeepCrashPermission = enabled) }
    }

    fun setOnboardingDone(done: Boolean) {
        store.setOnboardingDone(done)
        update { it.copy(onboardingDone = done) }
    }

    fun setDisclaimerAcceptedAt(at: Long) {
        store.setDisclaimerAcceptedAt(at)
        update { it.copy(disclaimerAcceptedAt = at) }
    }

    fun setDefaultSignature(id: String) {
        services.signatureStore.setDefaultProfile(id)
        _defaultSignatureId.value = id
    }
}
