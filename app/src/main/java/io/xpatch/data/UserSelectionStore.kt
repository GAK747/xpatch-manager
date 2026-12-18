package io.xpatch.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock

class UserSelectionStore(context: Context) {

    private val prefs = context.getSharedPreferences("user_view", Context.MODE_PRIVATE)

    fun of(slot: String): Int {
        val stored = prefs.getInt("slot_$slot", -1)
        return if (stored < 0) UserDirectory.currentUserId() else stored
    }

    fun set(slot: String, userId: Int) =
        prefs.edit().putInt("slot_$slot", userId).apply()

    fun allSlots(): Map<String, Int> = SLOTS.associateWith { of(it) }

    companion object {
        const val HOME = "home"
        const val MODULES = "modules"
        const val LOGS = "logs"

        val SLOTS = listOf(HOME, MODULES, LOGS)
    }
}

class UserPackages(
    private val commands: ShellCommands,
    private val packageManager: PackageManager,
) {

    private val lock = Any()
    private val cache = HashMap<Int, Entry>()

    private class Entry(val packages: Set<String>, val at: Long)

    fun packagesOf(userId: Int): Set<String>? = synchronized(lock) {
        cache[userId]?.let { return it.packages }
        refresh(userId)
    }

    fun refresh(userId: Int): Set<String>? {
        val now = SystemClock.elapsedRealtime()
        val parsed = if (userId == UserDirectory.currentUserId()) {
            localPackages()
        } else {
            commands.installedPackages(userId) ?: return null
        }
        synchronized(lock) { cache[userId] = Entry(parsed, now) }
        return parsed
    }

    private fun localPackages(): Set<String> = runCatching {
        packageManager.getInstalledPackages(0).mapTo(LinkedHashSet()) { it.packageName }
    }.getOrDefault(emptySet())

    fun refreshAll(users: Collection<Int>) {
        synchronized(lock) { cache.clear() }
        val distinct = users.distinct().toList()
        IoPool.map(distinct) { refresh(it) }.forEach { result ->
            if (!result.ok) {
                DiagLog.add(3, 28)
            }
        }
    }

    fun visibleIn(userId: Int, packages: Collection<String>): Set<String>? {
        val listed = packagesOf(userId) ?: return null
        return packages.filterTo(LinkedHashSet()) { it in listed }
    }

    fun invalidate(userId: Int? = null) {
        synchronized(lock) {
            if (userId == null) cache.clear() else cache.remove(userId)
        }
    }

    companion object {
        fun of(context: Context, services: ManagerServices = ManagerServices.of(context)): UserPackages =
            UserPackages(services.commands, context.applicationContext.packageManager)
    }
}
