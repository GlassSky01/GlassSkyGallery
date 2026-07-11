package com.glasssky.privateapp.classifygallery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.floor

@Composable
fun GridPositionScrollbar(
    listState: LazyListState,
    itemCount: Int,
    modifier: Modifier = Modifier,
) {
    if (itemCount <= 0) return

    val scrollScope = rememberCoroutineScope()
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var draggedKnobOffsetPx by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(modifier = modifier.fillMaxSize().padding(bottom = 56.dp)) {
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
                .fillMaxHeight()
                .pointerInput(itemCount, maxOffsetPx) {
                    awaitEachGesture {
                        val knobWidthPx = size.width.toFloat() / 2f
                        val knobLeftPx = (size.width.toFloat() - knobWidthPx) / 2f
                        val knobRightPx = knobLeftPx + knobWidthPx
                        val knobHeightPx = knobWidthPx * 2.75f
                        val knobTopPx = currentKnobOffsetPx
                        val knobBottomPx = knobTopPx + knobHeightPx

                        val firstDown = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        val insideKnob = firstDown.position.x in knobLeftPx..knobRightPx &&
                            firstDown.position.y in knobTopPx..knobBottomPx
                        if (!insideKnob) return@awaitEachGesture

                        dragging = true
                        var dragKnobOffsetPx = currentKnobOffsetPx
                        draggedKnobOffsetPx = dragKnobOffsetPx
                        var previousY = firstDown.position.y
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                                if (!change.pressed) break
                                val deltaY = change.position.y - previousY
                                previousY = change.position.y
                                if (deltaY != 0f && maxOffsetPx > 0f) {
                                    dragKnobOffsetPx = (dragKnobOffsetPx + deltaY).coerceIn(0f, maxOffsetPx)
                                    draggedKnobOffsetPx = dragKnobOffsetPx
                                    val progress = dragKnobOffsetPx / maxOffsetPx
                                    val averageItemSize = averageVisibleItemSize(listState) ?: 1f
                                    val targetDistance = progress * estimatedScrollableDistance(listState, itemCount)
                                    val targetIndex = floor(targetDistance / averageItemSize).toInt()
                                        .coerceIn(0, itemCount - 1)
                                    val targetOffset = (targetDistance - targetIndex * averageItemSize)
                                        .roundToInt()
                                        .coerceAtLeast(0)
                                    scrollJob?.cancel()
                                    scrollJob = scrollScope.launch {
                                        listState.scrollToItem(targetIndex, targetOffset)
                                    }
                                }
                                change.consume()
                            }
                        } finally {
                            dragging = false
                        }
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = knobOffsetDp)
                    .width(knobWidth)
                    .height(knobHeight)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(knobWidth / 2))
                    .background(Color.Black.copy(alpha = knobAlpha)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(iconSize / 4),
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
fun ImportSelectionActionBar(
    enabled: Boolean,
    onCompress: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BottomActionSurface(modifier = modifier) {
        ActionBarButton(
            icon = Icons.Rounded.Collections,
            label = "压缩原图",
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = onCompress,
        )
        ActionBarButton(
            icon = Icons.Rounded.Image,
            label = "导入",
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = onImport,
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
