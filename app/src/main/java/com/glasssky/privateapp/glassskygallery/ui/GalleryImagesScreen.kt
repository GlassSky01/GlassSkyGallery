package com.glasssky.privateapp.glassskygallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

@Composable
fun EnhancedImagesScreen(
    modifier: Modifier,
    snapshot: LibrarySnapshot,
    onOpenDetail: (List<MediaItem>, Int, String, Set<Long>?, Map<Long, Rect>) -> Unit,
    onImport: (List<MediaItem>, Set<Long>) -> Unit,
    onCompress: (List<MediaItem>) -> Unit,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onSelectionModeChange: (Boolean) -> Unit,
    onSelectedIdsChange: (Set<Long>) -> Unit,
    onUpdateColumns: (Int) -> Unit,
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
    listState: LazyListState,
    initialPositionApplied: Boolean,
    onInitialPositionApplied: () -> Unit,
    focusMediaId: Long?,
    consumeFocusRequest: Boolean,
    onFocusMediaHandled: () -> Unit,
    onPreviewBoundsChanged: (Long, Rect) -> Unit,
) {
    if (snapshot.deviceMedia.isEmpty()) {
        EmptyState(
            modifier = modifier,
            title = "手机里还没有图片或视频",
            body = "授权后，这里会显示设备中的所有图片和视频。",
            actionText = null,
            onAction = null,
        )
        return
    }

    var showTagDialog by rememberSaveable { mutableStateOf(false) }
    val previewBounds = remember { mutableMapOf<Long, Rect>() }

    val sortedItems = remember(snapshot.deviceMedia) { snapshot.deviceMedia }
    val gridItems = remember(sortedItems) { sortedItems.reversed() }
    val grouped = remember(gridItems) {
        gridItems.groupBy { it.dayKey }.entries.sortedBy { it.key }
    }
    val listEntries = remember(grouped, snapshot.imageGridColumns) {
        buildList<ImagesListEntry> {
            grouped.forEach { (date, items) ->
                add(ImagesListEntry.Header(date))
                chunkIntoRows(items, snapshot.imageGridColumns).forEach { row ->
                    add(ImagesListEntry.Row(row))
                }
            }
        }
    }
    val rowStartIndexLookup = remember(listEntries) {
        IntArray(listEntries.size) { -1 }.also { mapping ->
            var itemStartIndex = 0
            listEntries.forEachIndexed { index, entry ->
                if (entry is ImagesListEntry.Row) {
                    mapping[index] = itemStartIndex
                    itemStartIndex += entry.items.count { it != null }
                }
            }
        }
    }
    val selectedItems = remember(gridItems, selectedIds) {
        gridItems.filter { it.id in selectedIds }
    }

    val scrollScope = rememberCoroutineScope()
    val gapPx = with(LocalDensity.current) { 1.dp.toPx() }

    LaunchedEffect(focusMediaId, listEntries) {
        if (focusMediaId != null) {
            val rowIndex = listEntries.indexOfFirst { entry ->
                entry is ImagesListEntry.Row && entry.items.any { it?.id == focusMediaId }
            }
            if (rowIndex >= 0) {
                listState.ensureItemFullyVisible(rowIndex)
            }
            if (consumeFocusRequest) {
                onFocusMediaHandled()
            }
        }
    }

    LaunchedEffect(listEntries.size, initialPositionApplied, focusMediaId) {
        if (focusMediaId == null && !initialPositionApplied && listEntries.isNotEmpty()) {
            listState.scrollToItem(listEntries.lastIndex)
            onInitialPositionApplied()
        }
    }

    BackHandler(enabled = selectionMode) {
        onSelectionModeChange(false)
        onSelectedIdsChange(emptySet())
    }

    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .albumRangeSelectionGesture(
                    editable = true,
                    selectionMode = selectionMode,
                    items = gridItems,
                    columns = snapshot.imageGridColumns,
                    gapPx = gapPx,
                    listState = listState,
                    selectedIds = selectedIds,
                    itemStartIndexForVisibleItem = { visibleIndex ->
                        if (visibleIndex in rowStartIndexLookup.indices) {
                            rowStartIndexLookup[visibleIndex].takeIf { it >= 0 }
                        } else {
                            null
                        }
                    },
                    onAutoScroll = { delta ->
                        scrollScope.launch { listState.scrollBy(delta) }
                    },
                    onSelectionModeChange = onSelectionModeChange,
                    onSelectedIdsChange = onSelectedIdsChange,
                )
                .gridColumnResizeGesture(
                    columns = snapshot.imageGridColumns,
                    gapPx = gapPx,
                    onUpdateColumns = onUpdateColumns,
                ),
            contentPadding = PaddingValues(bottom = if (selectionMode) 72.dp else 1.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            items(
                items = listEntries,
                key = { it.key },
            ) { entry ->
                when (entry) {
                    is ImagesListEntry.Header -> Surface(color = MaterialTheme.colorScheme.background) {
                        Text(
                            text = entry.date.format(DateTimeFormatter.ofPattern("yyyy年M月d日")),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }

                    is ImagesListEntry.Row -> MediaRow(
                        row = entry.items,
                        totalColumns = snapshot.imageGridColumns,
                        selectedIds = selectedIds,
                        showSelectionControls = selectionMode,
                        gap = 1.dp,
                        onClick = { item, bounds ->
                            previewBounds[item.id] = bounds
                            if (selectionMode) {
                                onSelectedIdsChange(toggleSelection(selectedIds, item.id))
                            } else {
                                val index = gridItems.indexOf(item)
                                if (index >= 0) {
                                    onOpenDetail(gridItems, index, "图片", null, previewBounds.toMap())
                                }
                            }
                        },
                        onLongClick = { item ->
                            if (!selectionMode) {
                                onSelectionModeChange(true)
                                onSelectedIdsChange(selectedIds + item.id)
                            }
                        },
                        onExpand = { item, bounds ->
                            previewBounds[item.id] = bounds
                            val index = gridItems.indexOf(item)
                            if (index >= 0) {
                                onOpenDetail(
                                    gridItems,
                                    index,
                                    "图片",
                                    selectedIds.takeIf { selectionMode },
                                    previewBounds.toMap(),
                                )
                            }
                        },
                        onToggleSelected = { item ->
                            if (!selectionMode) {
                                onSelectionModeChange(true)
                            }
                            onSelectedIdsChange(toggleSelection(selectedIds, item.id))
                        },
                        onBoundsChanged = { item, bounds ->
                            previewBounds[item.id] = bounds
                            onPreviewBoundsChanged(item.id, bounds)
                        },
                        trackedMediaId = focusMediaId,
                    )
                }
            }
            item(key = "bottom-placeholder-row") {
                MediaRow(
                    row = List(snapshot.imageGridColumns) { null },
                    totalColumns = snapshot.imageGridColumns,
                    selectedIds = emptySet(),
                    showSelectionControls = false,
                    gap = 1.dp,
                    onClick = { _, _ -> },
                    onLongClick = {},
                    onExpand = { _, _ -> },
                    onToggleSelected = {},
                )
            }
        }

        GridPositionScrollbar(
            listState = listState,
            itemCount = listEntries.size + 1,
        )

        if (selectionMode) {
            ImportSelectionActionBar(
                enabled = selectedItems.isNotEmpty(),
                onImport = { showTagDialog = true },
                onCompress = { onCompress(selectedItems) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (showTagDialog) {
        TagPickerDialog(
            title = "导入",
            snapshot = snapshot,
            initialSelected = emptySet(),
            onDismiss = { showTagDialog = false },
            onSave = { tagIds ->
                onImport(selectedItems, tagIds)
                showTagDialog = false
                onSelectionModeChange(false)
                onSelectedIdsChange(emptySet())
            },
            onCreateTag = onCreateTag,
            onCreateTagGroup = onCreateTagGroup,
        )
    }
}

private suspend fun LazyListState.ensureItemFullyVisible(index: Int) {
    val layoutInfo = layoutInfo
    val visibleItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (visibleItem != null) {
        val topDelta = visibleItem.offset - layoutInfo.viewportStartOffset
        val bottomDelta = visibleItem.offset + visibleItem.size - layoutInfo.viewportEndOffset
        when {
            topDelta < 0 -> animateScrollBy(topDelta.toFloat())
            bottomDelta > 0 -> animateScrollBy(bottomDelta.toFloat())
        }
        return
    }

    val firstVisible = layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: firstVisibleItemIndex
    if (index < firstVisible) {
        scrollToItem(index)
    } else {
        val estimatedSize = layoutInfo.visibleItemsInfo
            .filter { it.size > 0 }
            .map { it.size }
            .average()
            .takeIf { !it.isNaN() }
            ?.toInt()
            ?: 0
        val desiredOffset = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset - estimatedSize)
            .coerceAtLeast(0)
        scrollToItem(index, -desiredOffset)
    }
}

private sealed interface ImagesListEntry {
    val key: String

    data class Header(val date: LocalDate) : ImagesListEntry {
        override val key: String = "date-$date"
    }

    data class Row(val items: List<MediaItem?>) : ImagesListEntry {
        override val key: String = items.joinToString("-") { it?.id?.toString().orEmpty() }
    }
}
