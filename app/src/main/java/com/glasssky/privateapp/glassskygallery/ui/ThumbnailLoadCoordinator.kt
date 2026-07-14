package com.glasssky.privateapp.glassskygallery.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect

internal class ThumbnailLoadHandle {
    var permitted by mutableStateOf(false)
}

internal object ThumbnailLoadCoordinator {
    private const val MAX_CONCURRENT_LOADS = 8

    private enum class LoadState {
        Waiting,
        Loading,
        Complete,
    }

    private data class Entry(
        val sequence: Long,
        var distanceSquared: Float = Float.MAX_VALUE,
        var state: LoadState = LoadState.Waiting,
    )

    private val entries = LinkedHashMap<ThumbnailLoadHandle, Entry>()
    private var nextSequence = 0L

    fun register(handle: ThumbnailLoadHandle) {
        if (entries.containsKey(handle)) return
        entries[handle] = Entry(sequence = nextSequence++)
        rebalance()
    }

    fun unregister(handle: ThumbnailLoadHandle) {
        entries.remove(handle)
        rebalance()
    }

    fun updateDistance(
        handle: ThumbnailLoadHandle,
        bounds: Rect,
        viewportWidth: Int,
        viewportHeight: Int,
    ) {
        val entry = entries[handle] ?: return
        val horizontalDistance = bounds.center.x - viewportWidth / 2f
        val verticalDistance = bounds.center.y - viewportHeight / 2f
        val distanceSquared =
            horizontalDistance * horizontalDistance + verticalDistance * verticalDistance
        if (entry.distanceSquared == distanceSquared) return
        entry.distanceSquared = distanceSquared
        rebalance()
    }

    fun markLoading(handle: ThumbnailLoadHandle) {
        val entry = entries[handle] ?: return
        entry.state = LoadState.Loading
        rebalance()
    }

    fun markComplete(handle: ThumbnailLoadHandle) {
        val entry = entries[handle] ?: return
        entry.state = LoadState.Complete
        handle.permitted = true
        rebalance()
    }

    private fun rebalance() {
        val permittedHandles = entries
            .asSequence()
            .filter { (_, entry) -> entry.state != LoadState.Complete }
            .sortedWith(compareBy({ it.value.distanceSquared }, { it.value.sequence }))
            .take(MAX_CONCURRENT_LOADS)
            .map { it.key }
            .toSet()

        entries.forEach { (handle, entry) ->
            when {
                entry.state == LoadState.Complete -> handle.permitted = true
                handle in permittedHandles -> {
                    entry.state = LoadState.Loading
                    handle.permitted = true
                }

                else -> {
                    entry.state = LoadState.Waiting
                    handle.permitted = false
                }
            }
        }
    }
}
