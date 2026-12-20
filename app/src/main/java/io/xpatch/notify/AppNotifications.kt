package io.xpatch.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import io.xpatch.MainActivity
import io.xpatch.R
import io.xpatch.data.SettingsStore
import io.xpatch.patch.InstallHelper
import java.io.File

object AppNotifications {

    const val CHANNEL_RESTART = "xp_restart"
    const val CHANNEL_DOWNLOAD = "xp_download"
    const val CHANNEL_MODULE = "xp_module_v2"

    const val ACTION_RESTART_APP = "io.xpatch.action.RESTART_APP"
    const val ACTION_IGNORE_RESTART = "io.xpatch.action.IGNORE_RESTART"
    const val ACTION_DOWNLOAD_PAUSE = "io.xpatch.action.DOWNLOAD_PAUSE"
    const val ACTION_DOWNLOAD_RESUME = "io.xpatch.action.DOWNLOAD_RESUME"
    const val ACTION_DOWNLOAD_CANCEL = "io.xpatch.action.DOWNLOAD_CANCEL"

    const val EXTRA_TASK_ID = "task_id"
    const val EXTRA_PACKAGE = "package_name"
    const val EXTRA_LABEL = "label"
    const val EXTRA_REASON = "reason"
    const val EXTRA_ONLINE_TASK = "online_task"
    const val EXTRA_USER_ID = "user_id"

    object NotificationIds {
        const val RESTART_BASE = 2001
        const val RESTART_SPAN = 800
        const val MODULE_CRASH_BASE = 2901
        const val MODULE_CRASH_SPAN = 800
        const val DOWNLOAD_BASE = 4000
        const val DOWNLOAD_SPAN = 1000

        fun of(base: Int, span: Int, key: String): Int =
            base + (key.hashCode() and 0x7FFFFFFF) % span
    }

    const val ID_RESTART = NotificationIds.RESTART_BASE
    const val ID_MODULE_CRASH = NotificationIds.MODULE_CRASH_BASE

    @Volatile
    private var channelsReady = false

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager == null) return
        if (!channelsReady) {
            runCatching { manager.deleteNotificationChannel("xp_module") }
            channelsReady = true
        }
        applyChannel(
            manager,
            NotificationChannel(
                CHANNEL_RESTART,
                context.getString(R.string.notify_channel_restart_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.notify_channel_restart_desc)
            },
        )
        applyChannel(
            manager,
            NotificationChannel(
                CHANNEL_DOWNLOAD,
                context.getString(R.string.notify_channel_download_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notify_channel_download_desc)
                setShowBadge(false)
            },
        )
        applyChannel(
            manager,
            NotificationChannel(
                CHANNEL_MODULE,
                context.getString(R.string.notify_channel_module_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notify_channel_module_desc)
            },
        )
    }

    private fun applyChannel(manager: NotificationManager, channel: NotificationChannel) {
        val existing = manager.getNotificationChannel(channel.id)
        if (existing == null) {
            manager.createNotificationChannel(channel)
        } else {
            existing.name = channel.name
            existing.description = channel.description
            manager.createNotificationChannel(existing)
        }
    }

    fun enabled(context: Context): Boolean =
        runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(false)

    fun restart(
        context: Context,
        packageName: String,
        label: String,
        reason: String,
        userId: Int = 0,
    ): Notification {
        val restartIntent = actionIntent(context, ACTION_RESTART_APP, packageName, label, reason, userId)
        val ignoreIntent = actionIntent(context, ACTION_IGNORE_RESTART, packageName, label, reason, userId)
        val suffix = if (userId == 0) "" else context.getString(R.string.notify_restart_suffix, label)
        return NotificationCompat.Builder(context, CHANNEL_RESTART)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(context.getString(R.string.restart_needed_single, label + suffix))
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.notify_restart_big_text, reason)))
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .addAction(0, context.getString(R.string.notify_action_restart), restartIntent)
            .addAction(0, context.getString(R.string.notify_action_ignore), ignoreIntent)
            .build()
    }

    fun download(
        context: Context,
        taskId: Long,
        title: String,
        text: String,
        percent: Int,
        paused: Boolean,
        indeterminate: Boolean,
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(!paused)
            .setAutoCancel(false)
            .setContentIntent(openAppIntent(context))
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
        if (paused) {
            builder.addAction(0, context.getString(R.string.notify_action_resume), taskAction(context, ACTION_DOWNLOAD_RESUME, taskId))
        } else {
            builder.addAction(0, context.getString(R.string.notify_action_pause), taskAction(context, ACTION_DOWNLOAD_PAUSE, taskId))
        }
        builder.addAction(0, context.getString(R.string.action_cancel), taskAction(context, ACTION_DOWNLOAD_CANCEL, taskId))
        return builder.build()
    }

    fun onlineDownload(
        context: Context,
        taskId: Long,
        title: String,
        text: String,
        percent: Int,
        indeterminate: Boolean,
    ): Notification {
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openOnlineTaskIntent(context, taskId))
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .addAction(0, context.getString(R.string.action_cancel), taskAction(context, ACTION_DOWNLOAD_CANCEL, taskId))
            .build()
    }

    fun onlineFailed(context: Context, taskId: Long, title: String, text: String): Notification {
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openOnlineTaskIntent(context, taskId))
            .build()
    }

    fun onlineReady(context: Context, taskId: Long, title: String): Notification {
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.notify_online_ready))
            .setAutoCancel(true)
            .setContentIntent(openOnlineTaskIntent(context, taskId))
            .build()
    }

    fun installReady(context: Context, taskId: Long, title: String, apk: File): Notification {
        val uri = FileProvider.getUriForFile(context, "io.xpatch.files", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val preferredInstaller = runCatching {
            SettingsStore(context).load().installerPackage
        }.getOrDefault("")
        if (preferredInstaller.isNotBlank()) {
            InstallHelper.resolveInstallerActivity(context, preferredInstaller)
                ?.let { intent.setComponent(it) }
        }
        val pending = PendingIntent.getActivity(
            context,
            taskId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.notify_install_ready))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
    }

    fun moduleCrash(
        context: Context,
        moduleLabel: String,
        appLabel: String,
        scopeWritten: Boolean = true,
    ): Notification {
        val text = if (scopeWritten) {
            context.getString(R.string.notify_module_crash_removed, moduleLabel)
        } else {
            context.getString(R.string.notify_module_crash_remove_manual, moduleLabel)
        }
        val detail = if (scopeWritten) {
            context.getString(R.string.notify_module_crash_detail_removed, moduleLabel, appLabel)
        } else {
            context.getString(R.string.notify_module_crash_detail_manual, moduleLabel, appLabel)
        }
        return NotificationCompat.Builder(context, CHANNEL_MODULE)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(context.getString(R.string.notify_module_crash_title, appLabel))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setContentIntent(openAppIntent(context))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    fun moduleCrashId(appPackage: String): Int =
        NotificationIds.of(NotificationIds.MODULE_CRASH_BASE, NotificationIds.MODULE_CRASH_SPAN, appPackage)

    fun post(context: Context, id: Int, notification: Notification) {
        ensureChannels(context)
        if (!enabled(context)) return
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    fun cancel(context: Context, id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }

    fun downloadId(taskId: Long): Int =
        NotificationIds.DOWNLOAD_BASE + (taskId % NotificationIds.DOWNLOAD_SPAN).toInt()

    fun restartId(packageName: String, userId: Int = 0): Int =
        NotificationIds.of(
            NotificationIds.RESTART_BASE,
            NotificationIds.RESTART_SPAN,
            "$userId:$packageName",
        )

    private fun taskAction(context: Context, action: String, taskId: Long): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            setAction(action)
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            (action.hashCode() * 31 + taskId.toInt()),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(
        context: Context,
        action: String,
        packageName: String,
        label: String,
        reason: String,
        userId: Int = 0,
    ): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            setAction(action)
            putExtra(EXTRA_PACKAGE, packageName)
            putExtra(EXTRA_LABEL, label)
            putExtra(EXTRA_REASON, reason)
            putExtra(EXTRA_USER_ID, userId)
        }
        return PendingIntent.getBroadcast(
            context,
            (action.hashCode() * 31 + packageName.hashCode() + userId * 8191),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun openOnlineTaskIntent(context: Context, taskId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_ONLINE_TASK, taskId)
        }
        return PendingIntent.getActivity(
            context,
            (EXTRA_ONLINE_TASK.hashCode() + taskId.toInt()),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
