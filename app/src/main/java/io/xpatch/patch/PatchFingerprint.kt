package io.xpatch.patch

import android.content.Context
import io.xpatch.R
import io.xpatch.data.SettingsStore
import java.security.MessageDigest

object PatchFingerprint {

    fun of(sourceKey: String, options: PatchOptions): String {
        val raw = listOf(
            "schema=$SCHEMA",
            "source=$sourceKey",
            "core=${options.hookCore.index}",
            "bypass=${options.bypassLevel}",
            "inject=${options.injectSignature}",
            "profile=${options.signatureProfile?.id ?: "-"}",
            "fileProvider=${options.fileProvider}",
            "versionName=${options.versionName.orEmpty()}",
            "versionCode=${options.versionCode ?: -1}",
            "embed=${options.embedSource}",
            "forceOverwrite=${options.forceOverwrite}",
            "sigMode=${SettingsStore.normalizedSigMode(options.sigMode)}",
            "obfuscate=${options.obfuscate}",
            "keepCrashPerm=${options.obfuscateKeepCrashPermission}",
        ).joinToString("|")
        return sha256(raw)
    }

    fun summary(context: Context, options: PatchOptions): String {
        val core = options.hookCore.label
        val tier = tierOf(options)
        val sign = if (options.injectSignature) {
            options.signatureProfile?.name ?: context.getString(R.string.fingerprint_default_sign)
        } else {
            context.getString(R.string.fingerprint_no_sign)
        }
        val provider = if (options.fileProvider) {
            context.getString(R.string.fingerprint_file_provider)
        } else {
            context.getString(R.string.fingerprint_no_file_provider)
        }
        val parts = mutableListOf(
            core,
            context.getString(
                R.string.fingerprint_tier,
                tier,
                context.getString(BypassTier.of(options.sigMode, options.bypassLevel).labelRes),
            ),
            "sigMode=" + SettingsStore.normalizedSigMode(options.sigMode),
            sign,
            provider,
        )
        if (options.forceOverwrite) parts.add(context.getString(R.string.fingerprint_force_overwrite))
        if (options.obfuscate) {
            parts.add(context.getString(R.string.fingerprint_obfuscate))
            if (options.obfuscateKeepCrashPermission) parts.add(context.getString(R.string.fingerprint_keep_crash_permission))
        }
        val name = options.versionName.orEmpty()
        val code = options.versionCode
        if (name.isNotBlank() || code != null) {
            parts.add(context.getString(R.string.fingerprint_version, if (name.isNotBlank()) name else "-", code?.toString() ?: "-"))
        }
        return parts.joinToString(" · ")
    }

    private fun tierOf(options: PatchOptions): String =
        BypassTier.of(options.sigMode, options.bypassLevel).key

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        val hex = StringBuilder(digest.size * 2)
        for (byte in digest) {
            hex.append(HEX[(byte.toInt() shr 4) and 0x0F])
            hex.append(HEX[byte.toInt() and 0x0F])
        }
        return hex.toString()
    }

    private val HEX = "0123456789abcdef".toCharArray()

    private const val SCHEMA = 7
}
