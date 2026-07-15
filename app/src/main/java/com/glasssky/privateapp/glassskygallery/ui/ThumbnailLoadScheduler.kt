package com.glasssky.privateapp.glassskygallery.ui

import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher

internal const val GALLERY_THUMBNAIL_MIN_SIZE_PX = 192
internal const val GALLERY_THUMBNAIL_MAX_SIZE_PX = 512
//预取前方屏幕图片数
internal const val GALLERY_THUMBNAIL_PREFETCH_AHEAD_SCREENS = 5
//预取后方屏幕图片数
internal const val GALLERY_THUMBNAIL_PREFETCH_BEHIND_SCREENS = 3
//缓存屏幕图片数
internal const val GALLERY_THUMBNAIL_CACHE_RETENTION_SCREENS = 5
//预取图片最多可用线程数
internal const val GALLERY_THUMBNAIL_PREFETCH_CONCURRENCY = 12

enum class MediaThumbnailLoadPriority(val order: Int) {
    Visible(0),
    Ahead(1),
    Behind(2),
}

internal object ThumbnailLoadScheduler {
    private const val THREAD_COUNT = 12
    private val sequence = AtomicLong()
    private val executor = ThreadPoolExecutor(
        THREAD_COUNT,
        THREAD_COUNT,
        30L,
        TimeUnit.SECONDS,
        PriorityBlockingQueue(),
        ThreadFactory { runnable ->
            Thread(runnable, "gallery-thumbnail-loader").apply { isDaemon = true }
        },
    )
    private val dispatchers = MediaThumbnailLoadPriority.entries.associateWith { priority ->
        PriorityDispatcher(executor, priority, sequence)
    }

    fun dispatcher(priority: MediaThumbnailLoadPriority): CoroutineDispatcher = dispatchers.getValue(priority)
}

private class PriorityDispatcher(
    private val executor: ThreadPoolExecutor,
    private val priority: MediaThumbnailLoadPriority,
    private val sequence: AtomicLong,
) : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        executor.execute(PriorityRunnable(priority.order, sequence.getAndIncrement(), block))
    }
}

private class PriorityRunnable(
    private val priority: Int,
    private val sequence: Long,
    private val block: Runnable,
) : Runnable, Comparable<PriorityRunnable> {
    override fun run() = block.run()

    override fun compareTo(other: PriorityRunnable): Int {
        val priorityComparison = priority.compareTo(other.priority)
        return if (priorityComparison != 0) priorityComparison else sequence.compareTo(other.sequence)
    }
}
