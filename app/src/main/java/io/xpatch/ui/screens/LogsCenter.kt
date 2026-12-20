package io.xpatch.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.xpatch.R
import io.xpatch.data.CrashCatalog
import io.xpatch.data.CrashReport
import io.xpatch.data.HostCrashImporter
import io.xpatch.data.ManagerServices
import io.xpatch.data.RuntimeLogStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class LogsSnapshot(
    val runtime: RuntimeLogsState = RuntimeLogsState(hasAccess = false),
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val crashes: List<CrashReport> = emptyList(),
    val crashImportError: String? = null,
    val crashTick: Int = 0,
)

internal class LogsCenter(
    private val services: ManagerServices,
) : ViewModel() {

    private val _state = MutableStateFlow(LogsSnapshot())
    val state: StateFlow<LogsSnapshot> = _state.asStateFlow()

    private val cache = HashMap<Int, RuntimeLogsState>()

    fun storeFor(userId: Int): RuntimeLogStore = RuntimeLogStore(
        userId = userId,
        pfdReader = services.registry.shell::openRead,
        context = services.context,
    )

    fun loadRuntimeLogs(requestUser: Int) {
        val store = storeFor(requestUser)
        viewModelScope.launch {
            if (_state.value.refreshing) return@launch
            _state.update { previous ->
                val kept = previous.runtime.takeIf { it.userId == requestUser }
                previous.copy(
                    refreshing = true,
                    runtime = kept?.copy(loading = true, error = null, hasAccess = store.hasAccess())
                        ?: RuntimeLogsState(
                            loading = true,
                            hasAccess = store.hasAccess(),
                            userId = requestUser,
                        ),
                )
            }
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val shellReady = services.registry.refresh().granted
                    val targets = services.repository.patchedPackageNames()
                    val merged = if (shellReady) {
                        store.loadFirstPageMerged(
                            reader = services.commands.reader() ?: { null },
                            targets = targets,
                            fileReader = services.commands.fileReader(),
                        )
                    } else {
                        null
                    }
                    val firstPage = merged ?: store.loadFirstPage(targets)
                    capLogSnapshot(firstPage)
                }
                val (snapshot, truncated) = loaded
                if (_state.value.runtime.userId != requestUser) return@launch
                _state.update { previous ->
                    previous.copy(
                        runtime = previous.runtime.copy(
                            snapshot = snapshot,
                            loading = false,
                            loadingMore = false,
                            error = null,
                            truncated = truncated,
                            hasAccess = true,
                            userId = requestUser,
                        ),
                        refreshing = false,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (_state.value.runtime.userId != requestUser) return@launch
                _state.update { previous ->
                    previous.copy(
                        refreshing = false,
                        runtime = previous.runtime.copy(
                            loading = false,
                            error = services.context.getString(R.string.logs_center_read_failed, error.message ?: services.context.getString(R.string.error_unknown)),
                            userId = requestUser,
                        ),
                    )
                }
            } finally {
                if (_state.value.runtime.userId == requestUser) {
                    _state.update { it.copy(refreshing = false) }
                }
            }
        }
    }

    fun loadMoreRuntimeLogs(userId: Int) {
        viewModelScope.launch {
            val current = _state.value.runtime.snapshot
            if (_state.value.loadingMore || current == null || !current.hasMore) return@launch
            _state.update { it.copy(loadingMore = true, runtime = it.runtime.copy(loadingMore = true)) }
            try {
                val next = withContext(Dispatchers.IO) {
                    storeFor(userId).loadMore(current)
                }
                if (_state.value.runtime.userId != userId) return@launch
                _state.update { previous ->
                    val (capped, truncated) = capLogSnapshot(next)
                    previous.copy(
                        loadingMore = false,
                        runtime = previous.runtime.copy(
                            snapshot = capped,
                            loadingMore = false,
                            error = null,
                            truncated = truncated,
                        ),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (_state.value.runtime.userId != userId) return@launch
                _state.update { previous ->
                    previous.copy(
                        loadingMore = false,
                        runtime = previous.runtime.copy(
                            loadingMore = false,
                            error = services.context.getString(R.string.logs_center_load_more_failed, error.message ?: services.context.getString(R.string.error_unknown)),
                        ),
                    )
                }
            } finally {
                _state.update { it.copy(loadingMore = false) }
            }
        }
    }

    fun restoreCached(userId: Int) {
        val cached = cache[userId]
        if (cached != null) {
            _state.update { it.copy(runtime = cached) }
        } else {
            _state.update {
                it.copy(
                    runtime = RuntimeLogsState(
                        hasAccess = storeFor(userId).hasAccess(),
                        userId = userId,
                    ),
                )
            }
            loadRuntimeLogs(userId)
        }
    }

    fun rememberCache(userId: Int) {
        val runtime = _state.value.runtime
        if (runtime.userId == userId) cache[userId] = runtime
    }

    fun setHasAccess(granted: Boolean) {
        _state.update { it.copy(runtime = it.runtime.copy(hasAccess = granted)) }
    }

    fun refreshCrashes(userId: Int) {
        viewModelScope.launch {
            val scanError = withContext(Dispatchers.IO) {
                runCatching {
                    HostCrashImporter(
                        services.context,
                        userId,
                        pfdReader = services.registry.shell::openRead,
                    ).scan(
                        targets = services.repository.patchedPackageNames(),
                        shellReader = services.commands.reader()?.let { reader ->
                            HostCrashImporter.ShellReader { command -> reader(command) }
                        },
                    )
                }.exceptionOrNull()?.message
            }
            val loaded = withContext(Dispatchers.IO) {
                runCatching { CrashCatalog.load(services.context) }.getOrDefault(emptyList())
            }
            _state.update {
                it.copy(
                    crashes = loaded,
                    crashImportError = scanError,
                )
            }
        }
    }
}

internal fun capLogSnapshot(
    snapshot: RuntimeLogStore.Snapshot,
): Pair<RuntimeLogStore.Snapshot, Boolean> {
    var chars = 0L
    var keep = 0
    for (entry in snapshot.entries) {
        val cost = (entry.message.length + entry.detail.length + LOG_ENTRY_OVERHEAD_CHARS).toLong()
        if (keep >= MAX_LOG_ENTRIES || chars + cost > MAX_LOG_CHARS) break
        chars += cost
        keep++
    }
    if (keep >= snapshot.entries.size) return snapshot to false
    return snapshot.copy(
        entries = snapshot.entries.subList(0, keep).toList(),
    ) to true
}

private const val MAX_LOG_ENTRIES = 20_000

private const val MAX_LOG_CHARS = 16L * 1024 * 1024

private const val LOG_ENTRY_OVERHEAD_CHARS = 160
