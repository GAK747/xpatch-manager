package io.xpatch.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.util.Log
import io.xpatch.data.LogLimitCleaner
import io.xpatch.data.SettingsStore

class FrameworkBridgeProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == METHOD_GET_LOG_SETTINGS) {
            val ctx = context?.applicationContext ?: return null
            val settings = SettingsStore(ctx).load()
            return Bundle().apply {
                putBoolean(KEY_LOG_ENABLED, settings.logEnabled)
                putInt(KEY_LOG_FILTER_LEVEL, settings.logLevelFilter.index)
                putInt(KEY_LOG_FILE_SIZE_LIMIT_MB, settings.logFileSizeLimitMb)
                putInt(KEY_LOG_LIMIT_MODE, settings.logLimitMode.index)
                putInt(KEY_LOG_TOTAL_SIZE_LIMIT_MB, settings.logTotalSizeLimitMb)
                putInt(KEY_LOG_ENTRY_LIMIT, settings.logEntryLimit)
                putInt(KEY_LOG_FILE_COUNT_LIMIT, settings.logFileCountLimit)
            }
        }
        if (method == METHOD_ENFORCE_LOG_LIMITS) {
            val ctx = context?.applicationContext ?: return null
            LogLimitCleaner.enforce(ctx)
            return Bundle.EMPTY
        }
        if (method != METHOD_GET_REMOTE_ACCESS_BINDER) {
            return null
        }
        val ctx = context?.applicationContext ?: return null
        val declared = extras?.getString(KEY_APP_PACKAGE_NAME)
        val caller = resolveCallerPackage(ctx, declared) ?: run {
            Log.w(TAG, "reject call: cannot resolve caller package (declared=$declared)")
            return null
        }
        val service = RemoteAccessServiceImpl(ctx, caller)
        return Bundle().apply { putBinder(KEY_BINDER, service) }
    }

    private fun resolveCallerPackage(ctx: Context, declared: String?): String? {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) {
            return declared ?: ctx.packageName
        }
        val packages = runCatching { ctx.packageManager.getPackagesForUid(uid) }.getOrNull()
        if (packages.isNullOrEmpty()) {
            return null
        }
        return if (declared != null && packages.contains(declared)) declared else packages[0]
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        private const val TAG = "XPatchRemote"
        private const val METHOD_GET_REMOTE_ACCESS_BINDER = "getRemoteAccessBinder"
        private const val METHOD_GET_LOG_SETTINGS = "getLogSettings"
        private const val METHOD_ENFORCE_LOG_LIMITS = "enforceLogLimits"
        private const val KEY_APP_PACKAGE_NAME = "appPackageName"
        private const val KEY_BINDER = "binder"
        private const val KEY_LOG_ENABLED = "logEnabled"
        private const val KEY_LOG_FILTER_LEVEL = "logLevelFilter"
        private const val KEY_LOG_FILE_SIZE_LIMIT_MB = "logFileSizeLimitMb"
        private const val KEY_LOG_LIMIT_MODE = "logLimitMode"
        private const val KEY_LOG_TOTAL_SIZE_LIMIT_MB = "logTotalSizeLimitMb"
        private const val KEY_LOG_ENTRY_LIMIT = "logEntryLimit"
        private const val KEY_LOG_FILE_COUNT_LIMIT = "logFileCountLimit"
    }
}
