package io.xpatch.patch

import io.xpatch.R
import io.xpatch.data.SettingsStore

enum class BypassTier(
    val key: String,
    val level: Int,
    val labelRes: Int,
    val needsSource: Boolean,
) {
    NONE("none", 3, R.string.bypass_tier_none, false),
    NO_SOURCE("nosource", 0, R.string.bypass_tier_no_source, false),
    BASIC("basic", 3, R.string.bypass_tier_basic, false),
    STRICT("strict", 2, R.string.bypass_tier_strict, false),
    FILE("file", 2, R.string.bypass_tier_file, true),
    SECCOMP("seccomp", 1, R.string.bypass_tier_seccomp, true),
    PLT("plt", 4, R.string.bypass_tier_plt, true),
    EXTREME("extreme", 3, R.string.bypass_tier_extreme, true),
    ;

    companion object {
        fun of(sigMode: String, bypassLevel: Int): BypassTier {
            val mode = SettingsStore.normalizedSigMode(sigMode)
            if (mode == SettingsStore.SIG_MODE_OFF) return NONE
            if (bypassLevel == NO_SOURCE.level) return NO_SOURCE
            if (bypassLevel == PLT.level) return PLT
            if (mode == SettingsStore.SIG_MODE_DEEP && bypassLevel == EXTREME.level) return EXTREME
            if (bypassLevel == SECCOMP.level) return SECCOMP
            if (mode == SettingsStore.SIG_MODE_JAVA_FILE || mode == SettingsStore.SIG_MODE_DEEP) return FILE
            if (bypassLevel <= STRICT.level) return STRICT
            return BASIC
        }

    }
}
