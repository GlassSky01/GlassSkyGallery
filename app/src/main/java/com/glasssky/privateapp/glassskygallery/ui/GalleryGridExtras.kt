package com.glasssky.privateapp.glassskygallery.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.channels.Channel
import kotlin.math.roundToInt
import kotlin.math.floor

@Composable
fun GridPositionScrollbar(
    listState: LazyListState,
    itemCount: Int,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 56.dp,
) {
    if (itemCount <= 0 || (!listState.canScrollBackward && !listState.canScrollForward)) return

    val scrollRequests = remember { Channel<Pair<Int, Int>>(Channel.CONFLATED) }
    var dragging by remember { mutableStateOf(false) }
    var draggedKnobOffsetPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(listState, itemCount) {
        for ((targetIndex, targetOffset) in scrollRequests) {
            listState.scrollToItem(targetIndex, targetOffset)
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().padding(bottom = bottomPadding)) {
        val density = LocalDensity.current
        val laneWidth = maxWidth / 8
        val knobWidth = laneWidth / 2
        val knobHeight = knobWidth * 2.75f
        val maxOffsetPx = with(density) { (maxHeight - knobHeight).coerceAtLeast(0.dp).toPx() }
        val listKnobOffsetPx = maxOffsetPx * listScrollProgress(listState, itemCount)
        val knobOffsetPx = if (dragging) draggedKnobOffsetPx else listKnobOffsetPx
        val currentKnobOffsetPx by rememberUpdatedState(knobOffsetPx)
        val knobOffsetDp = with(density) { knobOffsetPx.toDp() }
        val iconSize = knobWidth * 1.1f
        val knobAlpha = if (listState.isScrollInProgress || dragging) 0.5f else 0.28f

        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(laneWidth)
                .fillMaxHeight(),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = knobOffsetDp)
                    .width(knobWidth)
                    .height(knobHeight)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(knobWidth / 2))
                    .background(Color.Black.copy(alpha = knobAlpha))
                    .pointerInput(itemCount, maxOffsetPx) {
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
                                    dragKnobOffsetPx = (dragKnobOffsetPx + dragAmount.y).coerceIn(0f, maxOffsetPx)
                                    draggedKnobOffsetPx = dragKnobOffsetPx
                                    val progress = dragKnobOffsetPx / maxOffsetPx
                                    val averageItemSize = averageVisibleItemSize(listState) ?: 1f
                                    val targetDistance = progress * estimatedScrollableDistance(listState, itemCount)
                                    val targetIndex = floor(targetDistance / averageItemSize).toInt()
                                        .coerceIn(0, itemCount - 1)
                                    val targetOffset = (targetDistance - targetIndex * averageItemSize)
                                        .roundToInt()
                                        .coerceAtLeast(0)
                                    scrollRequests.trySend(targetIndex to targetOffset)
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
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
fun GridPositionScrollbar(
    gridState: LazyGridState,
    itemCount: Int,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 56.dp,
) {
    val scrollRequests = remember { Channel<Int>(Channel.CONFLATED) }
    LaunchedEffect(gridState, itemCount) {
        for (targetIndex in scrollRequests) gridState.scrollToItem(targetIndex)
    }
    SimplePositionScrollbar(
        progress = when {
            itemCount <= 1 -> 0f
            !gridState.canScrollForward -> 1f
            else -> gridState.firstVisibleItemIndex.toFloat() / (itemCount - 1).toFloat()
        },
        visible = itemCount > 0 && (gridState.canScrollBackward || gridState.canScrollForward),
        active = gridState.isScrollInProgress,
        modifier = modifier,
        bottomPadding = bottomPadding,
        onProgress = { progress ->
            scrollRequests.trySend(((itemCount - 1) * progress).roundToInt().coerceIn(0, itemCount - 1))
        },
    )
}

@Composable
fun ScrollPositionScrollbar(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 56.dp,
) {
    val scrollRequests = remember { Channel<Int>(Channel.CONFLATED) }
    LaunchedEffect(scrollState) {
        for (targetValue in scrollRequests) scrollState.scrollTo(targetValue)
    }
    SimplePositionScrollbar(
        progress = if (scrollState.maxValue > 0) {
            scrollState.value.toFloat() / scrollState.maxValue.toFloat()
        } else 0f,
        visible = scrollState.maxValue > 0,
        active = scrollState.isScrollInProgress,
        modifier = modifier,
        bottomPadding = bottomPadding,
        onProgress = { progress ->
            scrollRequests.trySend((scrollState.maxValue * progress).roundToInt())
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
    onProgress: (Float) -> Unit,
) {
    if (!visible) return
    var dragging by remember { mutableStateOf(false) }
    var draggedKnobOffsetPx by remember { mutableFloatStateOf(0f) }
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
        val knobAlpha = if (active || dragging) 0.5f else 0.28f
        Box(
            modifier = Modifier.align(Alignment.CenterEnd).width(laneWidth).fillMaxHeight(),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = knobOffsetDp)
                    .width(knobWidth)
                    .height(knobHeight)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(knobWidth / 2))
                    .background(Color.Black.copy(alpha = knobAlpha))
                    .pointerInput(maxOffsetPx) {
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
                                    dragKnobOffsetPx = (dragKnobOffsetPx + dragAmount.y).coerceIn(0f, maxOffsetPx)
                                    draggedKnobOffsetPx = dragKnobOffsetPx
                                    onProgress(dragKnobOffsetPx / maxOffsetPx)
                                }
                            },
                        )
                    },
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
