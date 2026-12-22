package io.xpatch.data
import android.content.Context
import io.xpatch.R
import org.json.JSONArray
import org.json.JSONObject
class ConfigBackup(private val context: Context) {

    private val scopeStore = ScopeStore(context)
    private val apiStore = ModuleApiStore(context)
    private val signatureStore = SignatureStore(context)
    private val settingsStore = SettingsStore(context)

    fun exportSettings(): JSONObject {
        val settings = settingsStore.load()
        return JSONObject().apply {
            put("themeMode", settings.themeMode)
            put("themeColor", settings.themeColor.key)
            put("customSeed", settings.customSeed)
            put("useDynamicColor", settings.useDynamicColor)
            put("useMonet", settings.useMonet)
            put("paletteStyle", settings.paletteStyle.key)
            put("colorSpec", settings.colorSpec.key)
            put("colorPickerStyle", settings.colorPickerStyle.key)
            put("oledDark", settings.oledDark)
            put("useBlur", settings.useBlur)
            put("bottomBarStyle", settings.bottomBarStyle)
            put("liquidGlassLevel", settings.liquidGlassLevel.index)
            put("showSystemApps", settings.showSystemApps)
            put("patchLogLevel", settings.patchLogLevel)
            put("logEnabled", settings.logEnabled)
            put("logLevelFilter", settings.logLevelFilter.index)
            put("logFileSizeLimitMb", settings.logFileSizeLimitMb)
            put("logLimitMode", settings.logLimitMode.index)
            put("logTotalSizeLimitMb", settings.logTotalSizeLimitMb)
            put("logEntryLimit", settings.logEntryLimit)
            put("logFileCountLimit", settings.logFileCountLimit)
            put("bypassLevel", settings.signatureBypassLevel)
            put("hookCore", settings.hookCore.index)
            put("injectSignature", settings.injectSignature)
            put("fileProvider", settings.fileProvider)
            put("sigMode", settings.sigMode)
            put("forceOverwrite", settings.forceOverwrite)
            put("injectObfuscate", settings.injectObfuscate)
            put("injectKeepCrashPermission", settings.injectKeepCrashPermission)
            put("receiveBeta", settings.receiveBeta)
            put("patchHistoryLimit", settings.patchHistoryLimit)
            put("deleteArtifactOnRemove", settings.deleteArtifactOnRemove)
            put("skipArtifactDeletePrompt", settings.skipArtifactDeletePrompt)
            put("onboardingDone", settings.onboardingDone)
            put("disclaimerAcceptedAt", settings.disclaimerAcceptedAt)
            put("storageDeniedOnce", settings.storageDeniedOnce)
            put("lastUpdateCheckAt", settings.lastUpdateCheckAt)
            put("updateCheckCache", settings.updateCheckCache)
            put("updateGoodSource", settings.updateGoodSource)
        }
    }

    fun importSettings(json: JSONObject): Int {
        var applied = 0
        if (json.has("themeMode")) {
            settingsStore.setThemeMode(json.optInt("themeMode", SettingsStore.THEME_SYSTEM))
            applied++
        }
        if (json.has("themeColor")) {
            settingsStore.setThemeColor(ThemeColor.of(json.optString("themeColor", "")))
            applied++
        }
        if (json.has("customSeed")) {
            settingsStore.setCustomSeed(json.optLong("customSeed", 0L))
            applied++
        }
        if (json.has("useDynamicColor")) {
            settingsStore.setUseDynamicColor(json.optBoolean("useDynamicColor", true))
            applied++
        }
        if (json.has("useMonet")) {
            settingsStore.setUseMonet(json.optBoolean("useMonet", true))
            applied++
        }
        if (json.has("paletteStyle")) {
            settingsStore.setPaletteStyle(PaletteStyle.of(json.optString("paletteStyle", "")))
            applied++
        }
        if (json.has("colorSpec")) {
            settingsStore.setColorSpec(ThemeColorSpec.of(json.optString("colorSpec", "")))
            applied++
        }
        if (json.has("colorPickerStyle")) {
            settingsStore.setColorPickerStyle(ColorPickerStyle.of(json.optString("colorPickerStyle", "")))
            applied++
        }
        if (json.has("oledDark")) {
            settingsStore.setOledDark(json.optBoolean("oledDark", false))
            applied++
        }
        if (json.has("useBlur")) {
            settingsStore.setUseBlur(json.optBoolean("useBlur", true))
            applied++
        }
        if (json.has("bottomBarStyle")) {
            settingsStore.setBottomBarStyle(
                json.optInt("bottomBarStyle", SettingsStore.BOTTOM_BAR_STANDARD),
            )
            applied++
        }
        if (json.has("liquidGlassLevel")) {
            settingsStore.setLiquidGlassLevel(
                LiquidGlassLevel.of(json.optInt("liquidGlassLevel", SettingsStore.LIQUID_GLASS_ENHANCED)),
            )
            applied++
        }
        if (json.has("showSystemApps")) {
            settingsStore.setShowSystemApps(json.optBoolean("showSystemApps", false))
            applied++
        }
        if (json.has("patchLogLevel")) {
            settingsStore.setPatchLogLevel(json.optInt("patchLogLevel", SettingsStore.LOG_LEVEL_DEFAULT))
            applied++
        }
        if (json.has("logEnabled")) {
            settingsStore.setLogEnabled(json.optBoolean("logEnabled", true))
            applied++
        }
        if (json.has("logLevelFilter")) {
            settingsStore.setLogLevelFilter(LogFilterLevel.of(json.optInt("logLevelFilter", 0)))
            applied++
        }
        if (json.has("logFileSizeLimitMb")) {
            settingsStore.setLogFileSizeLimitMb(json.optInt("logFileSizeLimitMb", SettingsStore.LOG_FILE_SIZE_DEFAULT))
            applied++
        }
        if (json.has("logLimitMode")) {
            settingsStore.setLogLimitMode(LogLimitMode.of(json.optInt("logLimitMode", 0)))
            applied++
        }
        if (json.has("logTotalSizeLimitMb")) {
            settingsStore.setLogTotalSizeLimitMb(json.optInt("logTotalSizeLimitMb", SettingsStore.LOG_TOTAL_SIZE_DEFAULT))
            applied++
        }
        if (json.has("logEntryLimit")) {
            settingsStore.setLogEntryLimit(json.optInt("logEntryLimit", SettingsStore.LOG_ENTRY_LIMIT_DEFAULT))
            applied++
        }
        if (json.has("logFileCountLimit")) {
            settingsStore.setLogFileCountLimit(json.optInt("logFileCountLimit", SettingsStore.LOG_FILE_COUNT_DEFAULT))
            applied++
        }
        if (json.has("bypassLevel")) {
            settingsStore.setSignatureBypassLevel(json.optInt("bypassLevel", DEFAULT_BYPASS_LEVEL))
            applied++
        }
        if (json.has("hookCore")) {
            HookCore.entries.getOrNull(json.optInt("hookCore", 0))?.let {
                settingsStore.setHookCore(it)
                applied++
            }
        }
        if (json.has("injectSignature")) {
            settingsStore.setInjectSignature(json.optBoolean("injectSignature", true))
            applied++
        }
        if (json.has("fileProvider")) {
            settingsStore.setFileProvider(json.optBoolean("fileProvider", false))
            applied++
        }
        if (json.has("sigMode")) {
            settingsStore.setSigMode(json.optString("sigMode", SettingsStore.SIG_MODE_DEFAULT))
            applied++
        }
        if (json.has("forceOverwrite")) {
            settingsStore.setForceOverwrite(json.optBoolean("forceOverwrite", false))
            applied++
        }
        if (json.has("injectObfuscate")) {
            settingsStore.setInjectObfuscate(json.optBoolean("injectObfuscate", false))
            applied++
        }
        if (json.has("injectKeepCrashPermission")) {
            settingsStore.setInjectKeepCrashPermission(
                json.optBoolean("injectKeepCrashPermission", false),
            )
            applied++
        }
        if (json.has("receiveBeta")) {
            settingsStore.setReceiveBeta(json.optBoolean("receiveBeta", false))
            applied++
        }
        if (json.has("patchHistoryLimit")) {
            settingsStore.setPatchHistoryLimit(
                json.optInt("patchHistoryLimit", SettingsStore.HISTORY_LIMIT_DEFAULT),
            )
            applied++
        }
        if (json.has("deleteArtifactOnRemove")) {
            settingsStore.setDeleteArtifactOnRemove(json.optBoolean("deleteArtifactOnRemove", true))
            applied++
        }
        if (json.has("skipArtifactDeletePrompt")) {
            settingsStore.setSkipArtifactDeletePrompt(json.optBoolean("skipArtifactDeletePrompt", false))
            applied++
        }
        if (json.has("onboardingDone")) {
            settingsStore.setOnboardingDone(json.optBoolean("onboardingDone", false))
            applied++
        }
        if (json.has("disclaimerAcceptedAt")) {
            settingsStore.setDisclaimerAcceptedAt(json.optLong("disclaimerAcceptedAt", 0))
            applied++
        }
        if (json.has("storageDeniedOnce")) {
            settingsStore.setStorageDeniedOnce(json.optBoolean("storageDeniedOnce", false))
            applied++
        }
        if (json.has("lastUpdateCheckAt") || json.has("updateCheckCache")) {
            settingsStore.setUpdateCheckCache(
                json.optLong("lastUpdateCheckAt", 0),
                json.optString("updateCheckCache", ""),
            )
            applied++
        }
        if (json.has("updateGoodSource")) {
            settingsStore.setUpdateGoodSource(json.optString("updateGoodSource", ""))
            applied++
        }
        return applied
    }

    fun exportScope(): JSONObject = JSONObject().apply {
        put("enabledModules", JSONArray(scopeStore.enabledModules().toList()))
        val scope = JSONObject()
        scopeStore.exportAll().forEach { (module, apps) -> scope.put(module, JSONArray(apps.toList())) }
        put("scope", scope)
        val api = JSONObject()
        apiStore.exportAll().forEach { (key, level) -> api.put(key, level) }
        put("moduleApi", api)
        put("guard", ModuleGuardStore.exportJson(context))
    }

    fun importScope(json: JSONObject): String {
        val enabled = buildList {
            json.optJSONArray("enabledModules")?.let { array ->
                for (index in 0 until array.length()) {
                    array.optString(index).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }
        val scopePairs = ArrayList<Pair<String, String>>()
        json.optJSONObject("scope")?.let { scope ->
            scope.keys().forEach { module ->
                val apps = scope.optJSONArray(module) ?: return@forEach
                for (index in 0 until apps.length()) {
                    apps.optString(index).takeIf { it.isNotBlank() }?.let { scopePairs += module to it }
                }
            }
        }
        val apis = ArrayList<Pair<String, Int>>()
        json.optJSONObject("moduleApi")?.let { api ->
            api.keys().forEach { key ->
                val parts = key.split(":")
                if (parts.size == 3 && parts[0].startsWith("u")) {
                    apis += (parts[1] + ":" + parts[2]) to api.optInt(key, 0)
                }
            }
        }
        scopeStore.clearAll()
        apiStore.clearAll()
        try {
            enabled.forEach { scopeStore.setModuleEnabled(it, true) }
            scopePairs.forEach { (module, app) -> scopeStore.setInScope(module, app, true) }
            apis.forEach { (pair, level) ->
                val parts = pair.split(":")
                if (parts.size == 2) apiStore.setApi(parts[0], parts[1], level)
            }
            json.optJSONArray("guard")?.let { ModuleGuardStore.restoreJson(context, it) }
        } finally {
            scopeStore.invalidate()
        }
        return context.getString(R.string.backup_scope_restored, scopePairs.size, apis.size)
    }

    fun exportSignatures(): JSONObject = JSONObject().apply {
        put("default", signatureStore.defaultProfileId())
        put("profiles", signatureStore.exportCustomProfiles())
    }

    fun importSignatures(json: JSONObject, bins: Map<String, ByteArray>): Int {
        val profiles = json.optJSONArray("profiles") ?: JSONArray()
        val restored = signatureStore.restoreCustom(profiles, bins)
        val defaultId = json.optString("default")
        if (defaultId.isNotBlank() && signatureStore.allProfiles().any { it.id == defaultId }) {
            signatureStore.setDefaultProfile(defaultId)
        } else if (signatureStore.allProfiles().none { it.id == signatureStore.defaultProfileId() }) {
            signatureStore.setDefaultProfile(SignatureStore.BUILTIN_XPATCH)
        }
        return restored
    }

    private companion object {
        const val DEFAULT_BYPASS_LEVEL = 3
    }
}
