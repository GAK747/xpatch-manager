package io.xpatch.data

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

object IoPool {

    private val executor = Executors.newFixedThreadPool(THREADS, ThreadFactory {
        Thread(it, THREAD_NAME).apply { isDaemon = true }
    })

    data class IoResult<T, R>(
        val item: T,
        val value: R? = null,
        val error: Throwable? = null,
    ) {
        val ok: Boolean get() = error == null
    }

    fun <T, R> map(items: Collection<T>, transform: (T) -> R): List<IoResult<T, R>> {
        val list = items.toList()
        if (list.isEmpty()) return emptyList()
        if (list.size == 1) {
            val item = list.first()
            return listOf(
                runCatching { transform(item) }.fold(
                    onSuccess = { IoResult(item, it) },
                    onFailure = { IoResult(item, error = it) },
                ),
            )
        }
        val futures: List<Future<R>> = list.map {
            executor.submit(Callable { transform(it) })
        }
        return futures.mapIndexed { index, future ->
            val attempt: Result<R> = runCatching {
                future.get(TASK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            }
            if (attempt.isSuccess) {
                IoResult(list[index], attempt.getOrThrow())
            } else {
                runCatching { future.cancel(true) }
                IoResult(list[index], error = attempt.exceptionOrNull())
            }
        }
    }

    private const val THREADS = 8
    private const val THREAD_NAME = "xpatch-io"
    private const val TASK_TIMEOUT_MS = 10_000L
}
