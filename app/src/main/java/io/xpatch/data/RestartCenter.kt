package io.xpatch.data

import android.content.Context
import io.xpatch.R
import io.xpatch.notify.AppNotifications
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object RestartCenter {

    data class Request(
        val packageName: String,
        val label: String,
        val reason: String,
        val userId: Int = UserDirectory.currentUserId(),
    ) {
        val key: String get() = "$userId:$packageName"
    }

    private const val FILE_NAME = "restart_pending.json"

    private val LOCK = Any()

    private val _pending = MutableStateFlow<List<Request>>(emptyList())
    val pending: StateFlow<List<Request>> = _pending

    private val _dialog = MutableStateFlow<List<Request>>(emptyList())
    val dialog: StateFlow<List<Request>> = _dialog

    private val queued = LinkedHashSet<String>()

    private var appContext: Context? = null

    private var initialized = false

    fun init(context: Context) {
        val app = AppLanguage.localizedContext(context.applicationContext)
        val loaded = synchronized(LOCK) {
            appContext = app
            if (initialized) return@synchronized emptyList()
            initialized = true
            readPending(app).also { _pending.value = it }
        }
        AppNotifications.ensureChannels(app)
        loaded.forEach { request ->
            runCatching {
                AppNotifications.post(
                    app,
                    AppNotifications.restartId(request.packageName, request.userId),
                    AppNotifications.restart(app, request.packageName, request.label, request.reason, request.userId),
                )
            }
        }
    }

    fun request(
        context: Context,
        packageName: String,
        label: String,
        reason: String,
        userId: Int = UserDirectory.currentUserId(),
    ) {
        if (packageName.isBlank()) return
        init(context)
        val request = Request(packageName, label.ifBlank { packageName }, reason, userId)
        synchronized(LOCK) {
            _pending.value = _pending.value.filterNot { it.key == request.key } + request
            queued.add(request.key)
            persist()
        }
    }

    fun flush(showDialog: Boolean) {
        val app = appContext
        val targets = synchronized(LOCK) {
            if (queued.isEmpty()) return
            val keys = queued.toList()
            queued.clear()
            val pendingByKey = _pending.value.associateBy { it.key }
            keys.mapNotNull { pendingByKey[it] }
        }
        if (app == null || targets.isEmpty()) return
        targets.forEach { request ->
            AppNotifications.post(
                app,
                AppNotifications.restartId(request.packageName, request.userId),
                AppNotifications.restart(app, request.packageName, request.label, request.reason, request.userId),
            )
        }
        if (showDialog) {
            synchronized(LOCK) {
                val pendingKeys = _pending.value.map { it.key }.toSet()
                val active = targets.filter { it.key in pendingKeys }
                if (active.isNotEmpty()) {
                    _dialog.value = (active + _dialog.value).distinctBy { it.key }
                }
            }
        }
    }

    fun dismissDialog() {
        synchronized(LOCK) { _dialog.value = emptyList() }
    }

    fun ignore(context: Context, packageName: String, userId: Int = UserDirectory.currentUserId()) {
        init(context)
        val key = "$userId:$packageName"
        synchronized(LOCK) {
            _pending.value = _pending.value.filterNot { it.key == key }
            queued.remove(key)
            _dialog.value = _dialog.value.filterNot { it.key == key }
            persist()
        }
        AppNotifications.cancel(context, AppNotifications.restartId(packageName, userId))
    }

    fun ignoreAll(context: Context) {
        init(context)
        val removed = synchronized(LOCK) {
            val current = _pending.value
            _pending.value = emptyList()
            queued.clear()
            _dialog.value = emptyList()
            persist()
            current
        }
        removed.forEach {
            AppNotifications.cancel(context, AppNotifications.restartId(it.packageName, it.userId))
        }
    }

    fun restartNow(context: Context, packageName: String, userId: Int = UserDirectory.currentUserId()): Boolean {
        init(context)
        val ok = restartInternal(context, packageName, userId)
        if (ok) {
            AppNotifications.cancel(context, AppNotifications.restartId(packageName, userId))
        } else {
            toastFailure(context)
        }
        return ok
    }

    fun restartAll(context: Context, targets: List<Request>) {
        init(context)
        if (targets.isEmpty()) return
        var failed = 0
        targets.forEach { request ->
            val active = synchronized(LOCK) { _pending.value.any { it.key == request.key } }
            if (!active) return@forEach
            if (restartInternal(context, request.packageName, request.userId)) {
                AppNotifications.cancel(context, AppNotifications.restartId(request.packageName, request.userId))
            } else {
                failed++
            }
        }
        if (failed > 0) toastFailure(context)
    }

    private fun restartInternal(context: Context, packageName: String, userId: Int): Boolean {
        val ok = runCatching {
            ManagerServices.of(context).commands.restart(packageName, userId)
        }.getOrDefault(false)
        if (ok) {
            val key = "$userId:$packageName"
            synchronized(LOCK) {
                _pending.value = _pending.value.filterNot {
                    it.packageName == packageName && it.userId == userId
                }
                queued.remove(key)
                _dialog.value = _dialog.value.filterNot {
                    it.packageName == packageName && it.userId == userId
                }
                persist()
            }
        }
        return ok
    }

    private fun toastFailure(context: Context) {
        val app = AppLanguage.localizedContext(context.applicationContext)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching {
                val reason = if (ManagerServices.of(app).registry.refresh().granted) {
                    app.getString(R.string.restart_failure_channel)
                } else {
                    app.getString(R.string.restart_failure_grant)
                }
                android.widget.Toast.makeText(app, reason, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun readPending(context: Context): List<Request> = runCatching {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile) return emptyList()
        val array = JSONArray(file.readText())
        val list = ArrayList<Request>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val packageName = item.optString("packageName")
            if (packageName.isBlank()) continue
            list += Request(
                packageName = packageName,
                label = item.optString("label").ifBlank { packageName },
                reason = item.optString("reason"),
                userId = item.optInt("userId", UserDirectory.currentUserId()),
            )
        }
        list
    }.getOrDefault(emptyList())

    private fun persist() {
        val context = appContext ?: return
        runCatching {
            val array = JSONArray()
            _pending.value.forEach { request ->
                array.put(
                    JSONObject().apply {
                        put("packageName", request.packageName)
                        put("label", request.label)
                        put("reason", request.reason)
                        put("userId", request.userId)
                    },
                )
            }
            File(context.filesDir, FILE_NAME).writeText(array.toString())
        }
    }
}
