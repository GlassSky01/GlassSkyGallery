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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.imageLoader
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.roundToInt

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
    val prefetchItems = remember(listEntries) {
        listEntries.flatMap { entry ->
            (entry as? ImagesListEntry.Row)?.items?.filterNotNull().orEmpty()
        }
    }
    var listViewportWidthPx by remember {
        mutableStateOf(ImagesGridThumbnailCache.viewportWidthPx)
    }
    val thumbnailSizePx = remember(listViewportWidthPx, snapshot.imageGridColumns, gapPx) {
        if (listViewportWidthPx <= 0) {
            GALLERY_THUMBNAIL_MAX_SIZE_PX
        } else {
            val totalGap = gapPx * (snapshot.imageGridColumns - 1).coerceAtLeast(0)
            (((listViewportWidthPx - totalGap) / snapshot.imageGridColumns) * 1.15f)
                .roundToInt()
                .coerceIn(GALLERY_THUMBNAIL_MIN_SIZE_PX, GALLERY_THUMBNAIL_MAX_SIZE_PX)
        }
    }

    ImagesListThumbnailPrefetch(
        items = prefetchItems,
        listEntries = listEntries,
        rowStartIndexLookup = rowStartIndexLookup,
        listState = listState,
        columns = snapshot.imageGridColumns,
        targetSizePx = thumbnailSizePx,
    )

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

    Box(
        modifier = modifier.onGloballyPositioned { coordinates ->
            val measuredWidth = coordinates.size.width
            if (listViewportWidthPx != measuredWidth) {
                ImagesGridThumbnailCache.viewportWidthPx = measuredWidth
                listViewportWidthPx = measuredWidth
            }
        },
    ) {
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
                        thumbnailSizePx = thumbnailSizePx,
                        thumbnailCacheNamespace = IMAGES_GRID_THUMBNAIL_CACHE_NAMESPACE,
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

private data class ImagesThumbnailPrefetchViewport(
    val firstIndex: Int,
    val lastIndex: Int,
)

private data class ImagesThumbnailPrefetchCandidate(
    val item: MediaItem,
    val priority: MediaThumbnailLoadPriority,
)

private data class ActiveImagesThumbnailPrefetch(
    val job: Job,
    val priority: MediaThumbnailLoadPriority,
    var started: Boolean = false,
)

@Composable
private fun ImagesListThumbnailPrefetch(
    items: List<MediaItem>,
    listEntries: List<ImagesListEntry>,
    rowStartIndexLookup: IntArray,
    listState: LazyListState,
    columns: Int,
    targetSizePx: Int,
) {
    val context = LocalContext.current
    val imageLoader = context.imageLoader
    val retainedCacheKeys = ImagesGridThumbnailCache.keys

    LaunchedEffect(items, listEntries, rowStartIndexLookup, listState, columns, targetSizePx) {
        if (items.isEmpty() || columns <= 0) return@LaunchedEffect
        val prefetchSemaphore = Semaphore(GALLERY_THUMBNAIL_PREFETCH_CONCURRENCY)
        val activePrefetches = mutableMapOf<Long, ActiveImagesThumbnailPrefetch>()
        var previousFirstIndex: Int? = null
        var movingForward = true

        try {
            snapshotFlow {
                val visibleRanges = listState.layoutInfo.visibleItemsInfo.mapNotNull { visibleItem ->
                    val entryIndex = visibleItem.index
                    val startIndex = rowStartIndexLookup.getOrNull(entryIndex)?.takeIf { it >= 0 }
                        ?: return@mapNotNull null
                    val row = listEntries.getOrNull(entryIndex) as? ImagesListEntry.Row
                        ?: return@mapNotNull null
                    val itemCount = row.items.count { it != null }
                    if (itemCount == 0) null else startIndex..(startIndex + itemCount - 1)
                }
                if (visibleRanges.isEmpty()) {
                    null
                } else {
                    ImagesThumbnailPrefetchViewport(
                        firstIndex = visibleRanges.minOf { it.first }.coerceIn(items.indices),
                        lastIndex = visibleRanges.maxOf { it.last }.coerceIn(items.indices),
                    )
                }
            }.collect { viewport ->
                if (viewport == null) return@collect

                previousFirstIndex?.let { previousIndex ->
                    when {
                        viewport.firstIndex > previousIndex -> movingForward = true
                        viewport.firstIndex < previousIndex -> movingForward = false
                    }
                }
                previousFirstIndex = viewport.firstIndex

                val visibleCount = (viewport.lastIndex - viewport.firstIndex + 1).coerceAtLeast(columns)
                val aheadCount = visibleCount * GALLERY_THUMBNAIL_PREFETCH_AHEAD_SCREENS
                val behindCount = visibleCount * GALLERY_THUMBNAIL_PREFETCH_BEHIND_SCREENS
                val movingDirectionIndices = if (movingForward) {
                    ((viewport.lastIndex + 1)..minOf(items.lastIndex, viewport.lastIndex + aheadCount))
                        .takeIf { !it.isEmpty() }
                        ?.toList()
                        .orEmpty()
                } else {
                    ((viewport.firstIndex - 1) downTo maxOf(0, viewport.firstIndex - aheadCount))
                        .takeIf { !it.isEmpty() }
                        ?.toList()
                        .orEmpty()
                }
                val oppositeDirectionIndices = if (movingForward) {
                    ((viewport.firstIndex - 1) downTo maxOf(0, viewport.firstIndex - behindCount))
                        .takeIf { !it.isEmpty() }
                        ?.toList()
                        .orEmpty()
                } else {
                    ((viewport.lastIndex + 1)..minOf(items.lastIndex, viewport.lastIndex + behindCount))
                        .takeIf { !it.isEmpty() }
                        ?.toList()
                        .orEmpty()
                }
                val candidates = buildList {
                    movingDirectionIndices.forEach { index ->
                        add(ImagesThumbnailPrefetchCandidate(items[index], MediaThumbnailLoadPriority.Ahead))
                    }
                    oppositeDirectionIndices.forEach { index ->
                        add(ImagesThumbnailPrefetchCandidate(items[index], MediaThumbnailLoadPriority.Behind))
                    }
                }
                val candidateById = candidates.associateBy { it.item.id }
                val visibleIds = items.subList(viewport.firstIndex, viewport.lastIndex + 1)
                    .mapTo(mutableSetOf()) { it.id }

                activePrefetches.toMap().forEach { (mediaId, active) ->
                    val candidate = candidateById[mediaId]
                    val shouldCancel = when {
                        candidate != null -> !active.started ||
                            candidate.priority.order < active.priority.order
                        mediaId in visibleIds -> !active.started
                        else -> true
                    }
                    if (shouldCancel) {
                        activePrefetches.remove(mediaId)
                        active.job.cancel()
                    }
                }

                val retentionCount = visibleCount * GALLERY_THUMBNAIL_CACHE_RETENTION_SCREENS
                val retentionStart = maxOf(0, viewport.firstIndex - retentionCount)
                val retentionEnd = minOf(items.lastIndex, viewport.lastIndex + retentionCount)
                val newRetainedCacheKeys = items.subList(retentionStart, retentionEnd + 1)
                    .associate { item ->
                        item.id to mediaThumbnailMemoryCacheKey(
                            item = item,
                            targetSizePx = targetSizePx,
                            cacheNamespace = IMAGES_GRID_THUMBNAIL_CACHE_NAMESPACE,
                        )
                    }
                (retainedCacheKeys.keys - newRetainedCacheKeys.keys).forEach { mediaId ->
                    retainedCacheKeys.remove(mediaId)?.let { cacheKey ->
                        ImagesGridThumbnailCache.remove(cacheKey)
                        imageLoader.memoryCache?.remove(cacheKey)
                    }
                }
                newRetainedCacheKeys.forEach { (mediaId, cacheKey) ->
                    val previousKey = retainedCacheKeys.put(mediaId, cacheKey)
                    if (previousKey != null && previousKey != cacheKey) {
                        ImagesGridThumbnailCache.remove(previousKey)
                        imageLoader.memoryCache?.remove(previousKey)
                    }
                }

                candidates.forEach { candidate ->
                    val item = candidate.item
                    if (item.id in activePrefetches) return@forEach
                    val cacheKey = mediaThumbnailMemoryCacheKey(
                        item = item,
                        targetSizePx = targetSizePx,
                        cacheNamespace = IMAGES_GRID_THUMBNAIL_CACHE_NAMESPACE,
                    )
                    if (imageLoader.memoryCache?.get(cacheKey) != null) return@forEach

                    lateinit var prefetchJob: Job
                    prefetchJob = launch(start = CoroutineStart.LAZY) {
                        try {
                            prefetchSemaphore.withPermit {
                                activePrefetches[item.id]?.started = true
                                imageLoader.execute(
                                    buildMediaThumbnailRequest(
                                        context = context,
                                        item = item,
                                        targetSizePx = targetSizePx,
                                        cacheNamespace = IMAGES_GRID_THUMBNAIL_CACHE_NAMESPACE,
                                        loadPriority = candidate.priority,
                                    ),
                                )
                                imageLoader.memoryCache?.get(cacheKey)?.let { cachedValue ->
                                    ImagesGridThumbnailCache.retain(cacheKey, cachedValue)
                                }
                            }
                        } finally {
                            if (activePrefetches[item.id]?.job === prefetchJob) {
                                activePrefetches.remove(item.id)
                            }
                        }
                    }
                    activePrefetches[item.id] = ActiveImagesThumbnailPrefetch(
                        job = prefetchJob,
                        priority = candidate.priority,
                    )
                    prefetchJob.start()
                }
            }
        } finally {
            activePrefetches.values.forEach { it.job.cancel() }
        }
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
