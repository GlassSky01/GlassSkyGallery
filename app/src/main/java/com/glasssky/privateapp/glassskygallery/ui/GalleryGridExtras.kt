package com.glasssky.privateapp.glassskygallery.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

@Composable
fun GridPositionScrollbar(
    listState: LazyListState,
    itemCount: Int,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 56.dp,
) {
    if (itemCount <= 0 || (!listState.canScrollBackward && !listState.canScrollForward)) return
    val scrollRequests = remember { Channel<Unit>(Channel.CONFLATED) }
    val pendingDistance = remember { floatArrayOf(0f) }
    LaunchedEffect(listState, itemCount) {
        for (request in scrollRequests) {
            val distance = pendingDistance[0]
            pendingDistance[0] = 0f
            listState.scrollBy(distance)
        }
    }
    SimplePositionScrollbar(
        progress = listScrollProgress(listState, itemCount),
        visible = true,
        active = listState.isScrollInProgress,
        modifier = modifier,
        bottomPadding = bottomPadding,
        onProgressDelta = { progressDelta ->
            pendingDistance[0] += progressDelta * estimatedScrollableDistance(listState, itemCount)
            scrollRequests.trySend(Unit)
        },
    )
}

@Composable
fun GridPositionScrollbar(
    gridState: LazyGridState,
    itemCount: Int,
    columns: Int,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 56.dp,
) {
    val scrollRequests = remember { Channel<Unit>(Channel.CONFLATED) }
    val pendingDistance = remember { floatArrayOf(0f) }
    LaunchedEffect(gridState, itemCount, columns) {
        for (request in scrollRequests) {
            val distance = pendingDistance[0]
            pendingDistance[0] = 0f
            gridState.scrollBy(distance)
        }
    }
    SimplePositionScrollbar(
        progress = gridScrollProgress(gridState, itemCount, columns),
        visible = itemCount > 0 && (gridState.canScrollBackward || gridState.canScrollForward),
        active = gridState.isScrollInProgress,
        modifier = modifier,
        bottomPadding = bottomPadding,
        onProgressDelta = { progressDelta ->
            pendingDistance[0] += progressDelta * estimatedGridScrollableDistance(gridState, itemCount, columns)
            scrollRequests.trySend(Unit)
        },
    )
}

@Composable
fun ScrollPositionScrollbar(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 56.dp,
) {
    val scrollRequests = remember { Channel<Unit>(Channel.CONFLATED) }
    val pendingDistance = remember { floatArrayOf(0f) }
    LaunchedEffect(scrollState) {
        for (request in scrollRequests) {
            val distance = pendingDistance[0]
            pendingDistance[0] = 0f
            scrollState.scrollBy(distance)
        }
    }
    SimplePositionScrollbar(
        progress = if (scrollState.maxValue > 0) {
            scrollState.value.toFloat() / scrollState.maxValue.toFloat()
        } else 0f,
        visible = scrollState.maxValue > 0,
        active = scrollState.isScrollInProgress,
        modifier = modifier,
        bottomPadding = bottomPadding,
        onProgressDelta = { progressDelta ->
            pendingDistance[0] += scrollState.maxValue * progressDelta
            scrollRequests.trySend(Unit)
        },
    )
}

@Composable
private fun SimplePositionScrollbar(
    progress: Float,
    visible: Boolean,
    active: Boolean,
    modifier: Modifier,
    bottomPadding: Dp,
    onProgressDelta: (Float) -> Unit,
) {
    if (!visible) return
    var dragging by remember { mutableStateOf(false) }
    var draggedKnobOffsetPx by remember { mutableFloatStateOf(0f) }
    val alpha = remember { Animatable(0f) }
    val viewportSource = remember { Any() }
    DisposableEffect(viewportSource) {
        onDispose { ThumbnailLoadCoordinator.unregisterViewport(viewportSource) }
    }
    LaunchedEffect(active, dragging, viewportSource) {
        if (active || dragging) {
            ThumbnailLoadCoordinator.updateViewportMovement(viewportSource, true)
        } else {
            delay(150)
            ThumbnailLoadCoordinator.updateViewportMovement(viewportSource, false)
        }
    }
    LaunchedEffect(active, dragging) {
        if (active || dragging) {
            alpha.snapTo(1f)
        } else {
            delay(1_000)
            alpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 200),
            )
        }
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize().padding(bottom = bottomPadding)) {
        val density = LocalDensity.current
        val laneWidth = maxWidth / 8
        val knobWidth = laneWidth / 2
        val knobHeight = knobWidth * 2.75f
        val maxOffsetPx = with(density) { (maxHeight - knobHeight).coerceAtLeast(0.dp).toPx() }
        val listKnobOffsetPx = maxOffsetPx * progress.coerceIn(0f, 1f)
        val knobOffsetPx = if (dragging) draggedKnobOffsetPx else listKnobOffsetPx
        val currentKnobOffsetPx by rememberUpdatedState(knobOffsetPx)
        val knobOffsetDp = with(density) { knobOffsetPx.toDp() }
        val iconSize = knobWidth * 1.1f
        val interactive = alpha.value > 0f || active || dragging
        Box(
            modifier = Modifier.align(Alignment.CenterEnd).width(laneWidth).fillMaxHeight(),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = knobOffsetDp)
                    .width(knobWidth)
                    .height(knobHeight)
                    .graphicsLayer { this.alpha = alpha.value }
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(knobWidth / 2))
                    .background(Color.Black)
                    .then(
                        if (interactive) {
                            Modifier.pointerInput(maxOffsetPx) {
                                var dragKnobOffsetPx = 0f
                                detectDragGestures(
                                    onDragStart = {
                                        dragging = true
                                        dragKnobOffsetPx = currentKnobOffsetPx
                                        draggedKnobOffsetPx = dragKnobOffsetPx
                                    },
                                    onDragEnd = { dragging = false },
                                    onDragCancel = { dragging = false },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        if (dragAmount.y != 0f && maxOffsetPx > 0f) {
                                            val previousOffsetPx = dragKnobOffsetPx
                                            dragKnobOffsetPx = (dragKnobOffsetPx + dragAmount.y)
                                                .coerceIn(0f, maxOffsetPx)
                                            draggedKnobOffsetPx = dragKnobOffsetPx
                                            onProgressDelta(
                                                (dragKnobOffsetPx - previousOffsetPx) / maxOffsetPx,
                                            )
                                        }
                                    },
                                )
                            }
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.width(iconSize).height(iconSize),
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.width(iconSize).height(iconSize),
                    )
                }
            }
        }
    }
}

@Composable
fun ImportSelectionActionBar(
    enabled: Boolean,
    onCompress: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BottomActionSurface(modifier = modifier) {
        ActionBarButton(
            icon = Icons.Rounded.Image,
            label = "导入",
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = onImport,
        )
        ActionBarButton(
            icon = Icons.Rounded.Collections,
            label = "压缩原图",
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = onCompress,
        )
    }
}

private fun gridScrollProgress(
    gridState: LazyGridState,
    itemCount: Int,
    columns: Int,
): Float {
    if (itemCount <= columns || columns <= 0) return 0f
    if (!gridState.canScrollForward) return 1f
    if (!gridState.canScrollBackward) return 0f
    val rowStep = averageVisibleGridRowStep(gridState) ?: return 0f
    val scrollableDistance = estimatedGridScrollableDistance(gridState, itemCount, columns)
    if (scrollableDistance <= 0f) return 0f
    val firstVisibleRow = gridState.firstVisibleItemIndex / columns
    val scrolledDistance = firstVisibleRow * rowStep + gridState.firstVisibleItemScrollOffset
    return (scrolledDistance / scrollableDistance).coerceIn(0f, 1f)
}

private fun estimatedGridScrollableDistance(
    gridState: LazyGridState,
    itemCount: Int,
    columns: Int,
): Float {
    if (columns <= 0) return 0f
    val rowStep = averageVisibleGridRowStep(gridState) ?: return 0f
    val rowCount = (itemCount + columns - 1) / columns
    val layoutInfo = gridState.layoutInfo
    val viewportSize = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(0)
    return (rowStep * rowCount - viewportSize).coerceAtLeast(0f)
}

private fun averageVisibleGridRowStep(gridState: LazyGridState): Float? {
    val visibleItems = gridState.layoutInfo.visibleItemsInfo
    if (visibleItems.isEmpty()) return null
    val rowOffsets = visibleItems.map { it.offset.y }.distinct().sorted()
    if (rowOffsets.size >= 2) {
        return rowOffsets.zipWithNext { first, second -> second - first }
            .filter { it > 0 }
            .average()
            .takeIf { !it.isNaN() }
            ?.toFloat()
    }
    return visibleItems.map { it.size.height }.average().toFloat()
}

private fun listScrollProgress(
    listState: LazyListState,
    itemCount: Int,
): Float {
    if (itemCount <= 1) return 0f
    if (!listState.canScrollForward) return 1f
    if (!listState.canScrollBackward) return 0f
    val averageItemSize = averageVisibleItemSize(listState) ?: return 0f
    val scrollableDistance = estimatedScrollableDistance(listState, itemCount)
    if (scrollableDistance <= 0f) return 0f
    val scrolledDistance = listState.firstVisibleItemIndex * averageItemSize +
        listState.firstVisibleItemScrollOffset
    return (scrolledDistance / scrollableDistance).coerceIn(0f, 1f)
}

private fun estimatedScrollableDistance(
    listState: LazyListState,
    itemCount: Int,
): Float {
    val averageItemSize = averageVisibleItemSize(listState) ?: return 0f
    val layoutInfo = listState.layoutInfo
    val viewportSize = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(0)
    return (averageItemSize * itemCount - viewportSize).coerceAtLeast(0f)
}

private fun averageVisibleItemSize(listState: LazyListState): Float? {
    val visibleItems = listState.layoutInfo.visibleItemsInfo
    if (visibleItems.isEmpty()) return null
    return visibleItems.sumOf { it.size }.toFloat() / visibleItems.size
}
