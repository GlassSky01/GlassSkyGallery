package com.glasssky.privateapp.glassskygallery.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

fun Modifier.gridColumnResizeGesture(
    columns: Int,
    gapPx: Float,
    minColumns: Int = 2,
    maxColumns: Int = 8,
    onUpdateColumns: (Int) -> Unit,
): Modifier = composed {
    val currentColumns by rememberUpdatedState(columns)
    val currentOnUpdateColumns by rememberUpdatedState(onUpdateColumns)

    pointerInput(gapPx, minColumns, maxColumns) {
        awaitEachGesture {
            val firstDown = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )
            val pinchStart = awaitPinchStart(firstDown, 500L) ?: return@awaitEachGesture
            var activeColumns = currentColumns
            if (activeColumns <= 0) return@awaitEachGesture

            var anchorDistance = pinchStart.initialDistance
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val currentDistance = event.changes.distanceBetween(
                    firstId = firstDown.id,
                    secondId = pinchStart.secondPointerId,
                ) ?: break
                event.changes.filter { it.pressed }.forEach { it.consume() }

                val cellSizePx = calculateGridCellSizePx(
                    containerWidthPx = size.width.toFloat(),
                    columns = activeColumns,
                    gapPx = gapPx,
                )
                if (cellSizePx <= 0f) break

                val thresholdPx = cellSizePx / 2f
                val delta = currentDistance - anchorDistance
                when {
                    delta >= thresholdPx -> {
                        val nextColumns = (activeColumns - 1).coerceAtLeast(minColumns)
                        if (nextColumns != activeColumns) {
                            activeColumns = nextColumns
                            currentOnUpdateColumns(nextColumns)
                        }
                        anchorDistance = currentDistance
                    }
                    delta <= -thresholdPx -> {
                        val nextColumns = (activeColumns + 1).coerceAtMost(maxColumns)
                        if (nextColumns != activeColumns) {
                            activeColumns = nextColumns
                            currentOnUpdateColumns(nextColumns)
                        }
                        anchorDistance = currentDistance
                    }
                }
            }
        }
    }
}

fun Modifier.albumRangeSelectionGesture(
    editable: Boolean,
    selectionMode: Boolean,
    items: List<MediaItem>,
    columns: Int,
    gapPx: Float,
    listState: LazyListState,
    selectedIds: Set<Long>,
    itemStartIndexForVisibleItem: (Int) -> Int? = { visibleIndex -> visibleIndex * columns },
    onAutoScroll: (Float) -> Unit = {},
    onSelectionModeChange: (Boolean) -> Unit,
    onSelectedIdsChange: (Set<Long>) -> Unit,
): Modifier = composed {
    if (!editable || items.isEmpty() || columns <= 0) return@composed this

    val currentEditable by rememberUpdatedState(editable)
    val currentSelectionMode by rememberUpdatedState(selectionMode)
    val currentItems by rememberUpdatedState(items)
    val currentColumns by rememberUpdatedState(columns)
    val currentSelectedIds by rememberUpdatedState(selectedIds)
    val currentItemStartIndexForVisibleItem by rememberUpdatedState(itemStartIndexForVisibleItem)
    val currentOnAutoScroll by rememberUpdatedState(onAutoScroll)
    val currentOnSelectionModeChange by rememberUpdatedState(onSelectionModeChange)
    val currentOnSelectedIdsChange by rememberUpdatedState(onSelectedIdsChange)

    pointerInput(listState, gapPx) {
        awaitEachGesture {
            val itemsSnapshot = currentItems
            if (!currentEditable || itemsSnapshot.isEmpty()) return@awaitEachGesture
            val firstDown = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val columnCount = currentColumns
            val listWidth = size.width.toFloat()
            val startIndex = resolveAlbumGridIndex(
                firstDown.position,
                listWidth,
                columnCount,
                gapPx,
                listState,
                itemsSnapshot.size,
                currentItemStartIndexForVisibleItem,
            ) ?: return@awaitEachGesture
            val baseSelection = if (currentSelectionMode) currentSelectedIds else emptySet()
            val selecting = itemsSnapshot[startIndex].id !in baseSelection
            val rangeStart = awaitRangeSelectionStart(
                firstDown,
                startIndex,
                currentSelectionMode,
                listWidth,
                columnCount,
                gapPx,
                listState,
                itemsSnapshot.size,
                currentItemStartIndexForVisibleItem,
            ) ?: return@awaitEachGesture
            currentOnSelectionModeChange(true)
            currentOnSelectedIdsChange(
                applyRangeSelection(
                    baseSelection,
                    mediaIdsInRange(itemsSnapshot, startIndex, rangeStart.currentIndex),
                    selecting,
                ),
            )
            var lastIndex = rangeStart.currentIndex
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                if (!change.pressed) break
                event.changes.filter { it.pressed }.forEach { it.consume() }
                val autoScrollDelta = calculateAutoScrollDelta(change.position.y, size.height.toFloat())
                if (autoScrollDelta != 0f) currentOnAutoScroll(autoScrollDelta)
                val currentIndex = resolveAlbumGridIndex(
                    change.position,
                    listWidth,
                    columnCount,
                    gapPx,
                    listState,
                    itemsSnapshot.size,
                    currentItemStartIndexForVisibleItem,
                ) ?: continue
                if (currentIndex != lastIndex) {
                    currentOnSelectedIdsChange(
                        applyRangeSelection(
                            baseSelection,
                            mediaIdsInRange(itemsSnapshot, startIndex, currentIndex),
                            selecting,
                        ),
                    )
                    lastIndex = currentIndex
                }
            }
        }
    }
}

fun Modifier.albumRangeSelectionGesture(
    editable: Boolean,
    selectionMode: Boolean,
    items: List<MediaItem>,
    columns: Int,
    gapPx: Float,
    gridState: LazyGridState,
    selectedIds: Set<Long>,
    onAutoScroll: (Float) -> Unit = {},
    onSelectionModeChange: (Boolean) -> Unit,
    onSelectedIdsChange: (Set<Long>) -> Unit,
): Modifier = composed {
    if (!editable || items.isEmpty() || columns <= 0) {
        return@composed this
    }

    val currentEditable by rememberUpdatedState(editable)
    val currentSelectionMode by rememberUpdatedState(selectionMode)
    val currentItems by rememberUpdatedState(items)
    val currentSelectedIds by rememberUpdatedState(selectedIds)
    val currentOnAutoScroll by rememberUpdatedState(onAutoScroll)
    val currentOnSelectionModeChange by rememberUpdatedState(onSelectionModeChange)
    val currentOnSelectedIdsChange by rememberUpdatedState(onSelectedIdsChange)

    pointerInput(gridState, gapPx) {
        awaitEachGesture {
            val itemsSnapshot = currentItems
            if (!currentEditable || itemsSnapshot.isEmpty()) return@awaitEachGesture

            val firstDown = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )
            val startIndex = resolveAlbumGridIndex(
                position = firstDown.position,
                gridState = gridState,
                itemCount = itemsSnapshot.size,
            ) ?: return@awaitEachGesture

            val baseSelection = if (currentSelectionMode) currentSelectedIds else emptySet()
            val selecting = itemsSnapshot[startIndex].id !in baseSelection
            val rangeStart = awaitRangeSelectionStart(
                firstDown = firstDown,
                startIndex = startIndex,
                selectionMode = currentSelectionMode,
                gridState = gridState,
                itemCount = itemsSnapshot.size,
            ) ?: return@awaitEachGesture

            currentOnSelectionModeChange(true)
            currentOnSelectedIdsChange(
                applyRangeSelection(
                    baseSelection = baseSelection,
                    rangeIds = mediaIdsInRange(
                        items = itemsSnapshot,
                        startIndex = startIndex,
                        endIndex = rangeStart.currentIndex,
                    ),
                    selecting = selecting,
                ),
            )

            var lastIndex = rangeStart.currentIndex
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                if (!change.pressed) break

                event.changes.filter { it.pressed }.forEach { it.consume() }
                val autoScrollDelta = calculateAutoScrollDelta(
                    pointerY = change.position.y,
                    viewportHeight = size.height.toFloat(),
                )
                if (autoScrollDelta != 0f) {
                    currentOnAutoScroll(autoScrollDelta)
                }
                val currentIndex = resolveAlbumGridIndex(
                    position = change.position,
                    gridState = gridState,
                    itemCount = itemsSnapshot.size,
                ) ?: continue

                if (currentIndex != lastIndex) {
                    currentOnSelectedIdsChange(
                        applyRangeSelection(
                            baseSelection = baseSelection,
                            rangeIds = mediaIdsInRange(
                                items = itemsSnapshot,
                                startIndex = startIndex,
                                endIndex = currentIndex,
                            ),
                            selecting = selecting,
                        ),
                    )
                    lastIndex = currentIndex
                }
            }
        }
    }
}

private fun applyRangeSelection(
    baseSelection: Set<Long>,
    rangeIds: Set<Long>,
    selecting: Boolean,
): Set<Long> {
    return if (selecting) baseSelection + rangeIds else baseSelection - rangeIds
}

private data class PinchStart(
    val secondPointerId: PointerId,
    val initialDistance: Float,
)

private data class RangeSelectionStart(
    val currentIndex: Int,
)

private suspend fun AwaitPointerEventScope.awaitPinchStart(
    firstDown: PointerInputChange,
    windowMillis: Long,
): PinchStart? {
    return withTimeoutOrNull(windowMillis) {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressedChanges = event.changes.filter { it.pressed }
            val firstPointer = pressedChanges.firstOrNull { it.id == firstDown.id }
                ?: return@withTimeoutOrNull null
            val secondPointer = pressedChanges.firstOrNull { it.id != firstDown.id } ?: continue
            event.changes.filter { it.pressed }.forEach { it.consume() }
            return@withTimeoutOrNull PinchStart(
                secondPointerId = secondPointer.id,
                initialDistance = (firstPointer.position - secondPointer.position).getDistance(),
            )
        }
        null
    }
}

private suspend fun AwaitPointerEventScope.awaitRangeSelectionStart(
    firstDown: PointerInputChange,
    startIndex: Int,
    selectionMode: Boolean,
    listWidth: Float,
    rowCount: Int,
    gapPx: Float,
    listState: LazyListState,
    itemCount: Int,
    itemStartIndexForVisibleItem: (Int) -> Int?,
): RangeSelectionStart? {
    val touchSlop = viewConfiguration.touchSlop
    val longPressDeadline = firstDown.uptimeMillis + viewConfiguration.longPressTimeoutMillis.toLong()
    var armed = false
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.changes.count { it.pressed } > 1) return null
        val change = event.changes.firstOrNull { it.id == firstDown.id } ?: return null
        if (!change.pressed) return null
        val delta = change.position - firstDown.position
        if (!armed) {
            if (selectionMode && isHorizontalRangeSelectionStart(delta, touchSlop)) {
                armed = true
            } else if (change.uptimeMillis >= longPressDeadline) {
                armed = true
            } else if (delta.getDistance() > touchSlop) {
                return null
            }
        }
        if (armed) {
            event.changes.filter { it.pressed }.forEach { it.consume() }
            val currentIndex = resolveAlbumGridIndex(
                change.position,
                listWidth,
                rowCount,
                gapPx,
                listState,
                itemCount,
                itemStartIndexForVisibleItem,
            ) ?: continue
            if (!selectionMode) return RangeSelectionStart(startIndex)
            if (currentIndex != startIndex) return RangeSelectionStart(currentIndex)
        }
    }
}

private suspend fun AwaitPointerEventScope.awaitRangeSelectionStart(
    firstDown: PointerInputChange,
    startIndex: Int,
    selectionMode: Boolean,
    gridState: LazyGridState,
    itemCount: Int,
): RangeSelectionStart? {
    val touchSlop = viewConfiguration.touchSlop
    val longPressDeadline = firstDown.uptimeMillis + viewConfiguration.longPressTimeoutMillis.toLong()
    var armed = false

    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (event.changes.count { it.pressed } > 1) return null

        val change = event.changes.firstOrNull { it.id == firstDown.id } ?: return null
        if (!change.pressed) return null

        val delta = change.position - firstDown.position
        if (!armed) {
            if (selectionMode && isHorizontalRangeSelectionStart(delta, touchSlop)) {
                armed = true
            } else if (change.uptimeMillis >= longPressDeadline) {
                armed = true
            } else if (delta.getDistance() > touchSlop) {
                return null
            }
        }

        if (armed) {
            event.changes.filter { it.pressed }.forEach { it.consume() }
            val currentIndex = resolveAlbumGridIndex(
                position = change.position,
                gridState = gridState,
                itemCount = itemCount,
            ) ?: continue
            if (!selectionMode) return RangeSelectionStart(currentIndex = startIndex)
            if (currentIndex != startIndex) return RangeSelectionStart(currentIndex = currentIndex)
        }
    }
}

private fun isHorizontalRangeSelectionStart(delta: Offset, touchSlop: Float): Boolean {
    return abs(delta.x) > touchSlop && abs(delta.y) <= abs(delta.x)
}

private fun calculateGridCellSizePx(
    containerWidthPx: Float,
    columns: Int,
    gapPx: Float,
): Float {
    if (columns <= 0 || containerWidthPx <= 0f) return 0f
    return (containerWidthPx - gapPx * (columns - 1)) / columns
}

private fun List<PointerInputChange>.distanceBetween(
    firstId: PointerId,
    secondId: PointerId,
): Float? {
    val first = firstOrNull { it.id == firstId && it.pressed } ?: return null
    val second = firstOrNull { it.id == secondId && it.pressed } ?: return null
    return (first.position - second.position).getDistance()
}

private fun resolveAlbumGridIndex(
    position: Offset,
    listWidth: Float,
    rowCount: Int,
    gapPx: Float,
    listState: LazyListState,
    itemCount: Int,
    itemStartIndexForVisibleItem: (Int) -> Int?,
): Int? {
    val visibleItems = listState.layoutInfo.visibleItemsInfo
    val rowInfo = visibleItems.firstOrNull { info ->
        position.y >= info.offset && position.y < info.offset + info.size
    } ?: when {
        visibleItems.isEmpty() -> return null
        position.y < visibleItems.first().offset -> visibleItems.first()
        position.y >= visibleItems.last().offset + visibleItems.last().size -> visibleItems.last()
        else -> return null
    }
    val rowStart = itemStartIndexForVisibleItem(rowInfo.index) ?: return null
    val rowItemCount = (itemCount - rowStart).coerceIn(0, rowCount)
    if (rowItemCount <= 0) return null
    val cellWidth = calculateGridCellSizePx(listWidth, rowCount, gapPx)
    if (cellWidth <= 0f) return null
    var left = 0f
    var resolvedColumn = if (position.x < 0f) 0 else rowCount - 1
    for (column in 0 until rowCount) {
        val right = left + cellWidth
        if (position.x in left..right || (column == rowCount - 1 && position.x >= left)) {
            resolvedColumn = column
            break
        }
        left = right + gapPx
    }
    if (position.x >= 0f && position.x < left) {
        resolvedColumn = (position.x / (cellWidth + gapPx)).toInt().coerceIn(0, rowCount - 1)
    }
    return rowStart + resolvedColumn.coerceAtMost(rowItemCount - 1)
}

private fun resolveAlbumGridIndex(
    position: Offset,
    gridState: LazyGridState,
    itemCount: Int,
): Int? {
    return gridState.layoutInfo.visibleItemsInfo
        .filter { it.index in 0 until itemCount }
        .minByOrNull { info ->
            val left = info.offset.x.toFloat()
            val top = info.offset.y.toFloat()
            val right = left + info.size.width
            val bottom = top + info.size.height
            val dx = when {
                position.x < left -> left - position.x
                position.x > right -> position.x - right
                else -> 0f
            }
            val dy = when {
                position.y < top -> top - position.y
                position.y > bottom -> position.y - bottom
                else -> 0f
            }
            dx * dx + dy * dy
        }
        ?.index
}

private fun calculateAutoScrollDelta(
    pointerY: Float,
    viewportHeight: Float,
): Float {
    if (viewportHeight <= 0f) return 0f
    val edgeThreshold = (viewportHeight * 0.12f).coerceIn(48f, viewportHeight / 3f)
    val maxDelta = edgeThreshold / 3f
    return when {
        pointerY < edgeThreshold -> -((edgeThreshold - pointerY) / edgeThreshold * maxDelta)
        pointerY > viewportHeight - edgeThreshold -> ((pointerY - (viewportHeight - edgeThreshold)) / edgeThreshold * maxDelta)
        else -> 0f
    }
}
