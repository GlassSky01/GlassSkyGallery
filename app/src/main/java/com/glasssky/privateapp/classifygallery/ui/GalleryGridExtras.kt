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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun GridPositionScrollbar(
    listState: LazyListState,
    itemCount: Int,
    modifier: Modifier = Modifier,
) {
    if (itemCount <= 0) return

    val scrollScope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress, dragging) {
        if (listState.isScrollInProgress || dragging) {
            visible = true
        } else {
            delay(900)
            if (!listState.isScrollInProgress && !dragging) {
                visible = false
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (!visible) return@BoxWithConstraints

        val density = LocalDensity.current
        val laneWidth = maxWidth / 8
        val knobWidth = laneWidth / 2
        val knobHeight = knobWidth * 2
        val maxOffsetPx = with(density) { (maxHeight - knobHeight).coerceAtLeast(0.dp).toPx() }
        val knobOffsetPx = maxOffsetPx * listScrollProgress(listState, itemCount)
        val knobOffsetDp = with(density) { knobOffsetPx.toDp() }
        val iconSize = knobWidth * 0.55f

        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(laneWidth)
                .fillMaxHeight()
                .pointerInput(itemCount, maxOffsetPx, knobOffsetPx) {
                    awaitEachGesture {
                        val knobWidthPx = size.width.toFloat() / 2f
                        val knobLeftPx = (size.width.toFloat() - knobWidthPx) / 2f
                        val knobRightPx = knobLeftPx + knobWidthPx
                        val knobHeightPx = knobWidthPx * 2f
                        val knobTopPx = knobOffsetPx
                        val knobBottomPx = knobTopPx + knobHeightPx

                        val firstDown = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        val insideKnob = firstDown.position.x in knobLeftPx..knobRightPx &&
                            firstDown.position.y in knobTopPx..knobBottomPx
                        if (!insideKnob) return@awaitEachGesture

                        dragging = true
                        try {
                            scrollScope.launch {
                                listState.scrollToItem(
                                    updateScrollTargetIndex(
                                        positionY = firstDown.position.y,
                                        knobHeightPx = knobHeightPx,
                                        maxOffsetPx = maxOffsetPx,
                                        itemCount = itemCount,
                                    ),
                                )
                            }
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                                if (!change.pressed) break
                                scrollScope.launch {
                                    listState.scrollToItem(
                                        updateScrollTargetIndex(
                                            positionY = change.position.y,
                                            knobHeightPx = knobHeightPx,
                                            maxOffsetPx = maxOffsetPx,
                                            itemCount = itemCount,
                                        ),
                                    )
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
                    .background(Color.Black.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(iconSize / 2),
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
    }
}

private fun listScrollProgress(
    listState: LazyListState,
    itemCount: Int,
): Float {
    if (itemCount <= 1) return 0f
    val firstVisible = listState.layoutInfo.visibleItemsInfo.firstOrNull() ?: return 0f
    val itemSize = firstVisible.size.takeIf { it > 0 } ?: return 0f
    val fractionalIndex = listState.firstVisibleItemIndex +
        (listState.firstVisibleItemScrollOffset.toFloat() / itemSize.toFloat())
    return (fractionalIndex / (itemCount - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
}

private fun updateScrollTargetIndex(
    positionY: Float,
    knobHeightPx: Float,
    maxOffsetPx: Float,
    itemCount: Int,
): Int {
    if (itemCount <= 0) return 0
    val desiredTop = (positionY - knobHeightPx / 2f).coerceIn(0f, maxOffsetPx)
    val progress = if (maxOffsetPx <= 0f) 0f else desiredTop / maxOffsetPx
    return ((itemCount - 1) * progress).roundToInt().coerceIn(0, itemCount - 1)
}
