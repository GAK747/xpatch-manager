package io.xpatch.data

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import io.xpatch.R
import java.util.Locale

enum class AppLanguage(
    val code: String,
    val labelRes: Int,
    val locale: Locale,
) {
    ZH("zh", R.string.language_chinese, Locale.SIMPLIFIED_CHINESE),
    EN("en", R.string.language_english, Locale.ENGLISH),
    ;

    companion object {
        fun fromCodeOrNull(code: String?): AppLanguage? = entries.firstOrNull { it.code == code }

        fun fromCode(code: String?): AppLanguage = fromCodeOrNull(code) ?: ZH

        fun systemLanguage(context: Context): AppLanguage =
            if (context.resources.configuration.locales[0].language == "en") EN else ZH

        fun localizedContext(base: Context): Context {
            val code = base.getSharedPreferences(SettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
                .getString(SettingsStore.KEY_LANGUAGE, null)
            val language = fromCodeOrNull(code) ?: return base
            val configuration = Configuration(base.resources.configuration)
            configuration.setLocales(LocaleList(language.locale))
            return base.createConfigurationContext(configuration)
        }
    }
}
