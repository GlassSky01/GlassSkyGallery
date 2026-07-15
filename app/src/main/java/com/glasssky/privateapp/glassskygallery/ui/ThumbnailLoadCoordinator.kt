package com.glasssky.privateapp.glassskygallery.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect

internal class ThumbnailLoadHandle {
    var permitted by mutableStateOf(false)
}

internal object ThumbnailLoadCoordinator {
    private const val MAX_CONCURRENT_LOADS = 4

    private enum class LoadState {
        Waiting,
        Loading,
        Complete,
    }

    private data class Entry(
        val sequence: Long,
        var distanceSquared: Float = Float.MAX_VALUE,
        var positioned: Boolean = false,
        var state: LoadState = LoadState.Waiting,
    )

    private val entries = LinkedHashMap<ThumbnailLoadHandle, Entry>()
    private val movingSources = mutableSetOf<Any>()
    private var nextSequence = 0L

    fun register(handle: ThumbnailLoadHandle) {
        if (entries.containsKey(handle)) return
        entries[handle] = Entry(sequence = nextSequence++)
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
        if (entry.positioned && entry.distanceSquared == distanceSquared) return
        entry.distanceSquared = distanceSquared
        entry.positioned = true
        rebalance()
    }

    fun markLoading(handle: ThumbnailLoadHandle) {
        val entry = entries[handle] ?: return
        entry.state = LoadState.Loading
    }

    fun markComplete(handle: ThumbnailLoadHandle) {
        val entry = entries[handle] ?: return
        entry.state = LoadState.Complete
        handle.permitted = true
        rebalance()
    }

    fun updateViewportMovement(source: Any, moving: Boolean) {
        if (moving) {
            movingSources += source
        } else {
            movingSources -= source
        }
        rebalance()
    }

    fun unregisterViewport(source: Any) {
        movingSources -= source
        rebalance()
    }

    private fun rebalance() {
        if (movingSources.isNotEmpty()) {
            entries.forEach { (handle, entry) ->
                if (entry.state != LoadState.Complete) {
                    entry.state = LoadState.Waiting
                    handle.permitted = false
                }
            }
            return
        }

        val activeLoads = entries.count { (_, entry) -> entry.state == LoadState.Loading }
        val availableSlots = (MAX_CONCURRENT_LOADS - activeLoads).coerceAtLeast(0)
        val nextHandles = entries
            .asSequence()
            .filter { (_, entry) -> entry.state == LoadState.Waiting && entry.positioned }
            .sortedWith(compareBy({ it.value.distanceSquared }, { it.value.sequence }))
            .take(availableSlots)
            .map { it.key }
            .toSet()

        entries.forEach { (handle, entry) ->
            when {
                entry.state == LoadState.Complete -> handle.permitted = true
                entry.state == LoadState.Loading -> handle.permitted = true
                handle in nextHandles -> {
                    entry.state = LoadState.Loading
                    handle.permitted = true
                }
                else -> handle.permitted = false
            }
        }
    }
}
