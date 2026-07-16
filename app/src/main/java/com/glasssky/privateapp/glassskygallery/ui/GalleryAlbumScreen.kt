@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.glassskygallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.imageLoader
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortField
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortPreference
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.abs
import kotlin.math.roundToInt

//图集内图片减少动画
private const val GALLERY_ITEM_REMOVAL_FADE_DURATION_MS = 100
private const val GALLERY_ITEM_PLACEMENT_DURATION_MS = 100
private const val ALBUM_GRID_THUMBNAIL_CACHE_NAMESPACE = "album-grid-thumbnail"

@Composable
fun AlbumScreen(
    modifier: Modifier,
    title: String,
    items: List<MediaItem>,
    snapshot: LibrarySnapshot,
    sortPreference: MediaSortPreference,
    editable: Boolean,
    searchMode: Boolean,
    allowDeduplication: Boolean,
    gridState: LazyGridState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onDeduplicate: (List<MediaItem>) -> Unit,
    onSetSortField: (MediaSortField) -> Unit,
    onOpenDetail: (List<MediaItem>, Int, String, Set<Long>?, Map<Long, Rect>) -> Unit,
    onUpdateColumns: (Int) -> Unit,
    onReplaceTags: (List<Long>, Set<Long>) -> Unit,
    onAddTags: (List<Long>, Set<Long>) -> Unit,
    onRemoveTags: (List<Long>, Set<Long>) -> Unit,
    onImport: (List<MediaItem>, Set<Long>) -> Unit,
    onDeleteItems: (List<MediaItem>, String, (Boolean) -> Unit) -> Unit,
    onRenameAlbum: (List<MediaItem>, String) -> Unit,
    onCopyItems: (List<MediaItem>, String, MediaCopyMode) -> Unit,
    onCompressItems: (List<MediaItem>) -> Unit,
    onSetAlbumCover: (String, Long) -> Unit,
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
    detailReturnRequest: DetailReturnRequest?,
    onDetailReturnHandled: () -> Unit,
    onPreviewBoundsChanged: (Long, Rect) -> Unit,
    selectionIdsOverride: Set<Long>? = null,
    detailPreviewFocusId: Long? = null,
) {
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(setOf<Long>()) }
    var showTagActionDialog by rememberSaveable { mutableStateOf(false) }
    var tagMode by rememberSaveable { mutableStateOf<TagMutationMode?>(null) }
    var showRenameDialog by rememberSaveable { mutableStateOf(false) }
    var showCopySheet by rememberSaveable { mutableStateOf(false) }
    var copyMode by rememberSaveable { mutableStateOf(MediaCopyMode.Deep) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var coverPickMode by rememberSaveable { mutableStateOf(false) }
    var albumMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val previewBounds = remember { mutableMapOf<Long, Rect>() }
    val displayedSelectionMode = selectionIdsOverride != null || detailReturnRequest?.selectedIds != null || selectionMode
    val displayedSelectedIds = selectionIdsOverride ?: detailReturnRequest?.selectedIds ?: selectedIds

    val gapPx = with(LocalDensity.current) { 1.dp.toPx() }
    val allowImportSelection = !editable
    val selectionEnabled = editable || allowImportSelection
    val filteredItems = remember(items, searchMode, searchQuery) {
        if (!searchMode) {
            items
        } else {
            val normalizedQuery = searchQuery.trim()
            if (normalizedQuery.isEmpty()) {
                items
            } else {
                items.filter { item -> item.displayName.contains(normalizedQuery, ignoreCase = true) }
            }
        }
    }
    val sortedItems = remember(filteredItems, sortPreference) { sortItems(filteredItems, sortPreference) }
    val gridItems = remember(sortedItems) { sortedItems.reversed() }
    val scrollScope = rememberCoroutineScope()
    val selectedItems = remember(gridItems, displayedSelectedIds) { gridItems.filter { it.id in displayedSelectedIds } }
    var previousGridItems by remember { mutableStateOf(gridItems) }
    var pendingSelectionDeleteAnimationIds by remember { mutableStateOf(emptySet<Long>()) }
    var pendingSelectionClassificationAnimationIds by remember { mutableStateOf(emptySet<Long>()) }
    var pendingSelectionTransitionSource by remember { mutableStateOf<GridLayoutSnapshot?>(null) }
    var frozenSourceOverlays by remember { mutableStateOf(emptyList<MovingMediaOverlay>()) }
    var gridTransitionFrozen by remember { mutableStateOf(false) }
    var removalOverlays by remember { mutableStateOf(emptyList<RemovedMediaOverlay>()) }
    var movementOverlays by remember { mutableStateOf(emptyList<MovingMediaOverlay>()) }
    var movementTransitionActive by remember { mutableStateOf(false) }
    var hiddenGridItemIds by remember { mutableStateOf(emptySet<Long>()) }
    var removalTransitionActive by remember { mutableStateOf(false) }
    var returnTransitionSeed by remember { mutableStateOf<ReturnTransitionSeed?>(null) }
    var returnRemovalOverlays by remember { mutableStateOf(emptyList<RemovedMediaOverlay>()) }
    var returnTransitionActive by remember { mutableStateOf(false) }
    var gridBounds by remember { mutableStateOf(Rect.Zero) }
    var gridViewportWidthPx by remember { mutableStateOf(0) }
    val gridThumbnailSizePx = remember(gridViewportWidthPx, snapshot.imageGridColumns, gapPx) {
        if (gridViewportWidthPx <= 0) {
            GALLERY_THUMBNAIL_MAX_SIZE_PX
        } else {
            val totalGap = gapPx * (snapshot.imageGridColumns - 1).coerceAtLeast(0)
            (((gridViewportWidthPx - totalGap) / snapshot.imageGridColumns) * 1.15f)
                .roundToInt()
                .coerceIn(GALLERY_THUMBNAIL_MIN_SIZE_PX, GALLERY_THUMBNAIL_MAX_SIZE_PX)
        }
    }

    val animatedOverlayMediaIds = remember(
        frozenSourceOverlays,
        removalOverlays,
        returnRemovalOverlays,
        movementOverlays,
    ) {
        buildSet {
            frozenSourceOverlays.forEach { add(it.item.id) }
            removalOverlays.forEach { add(it.item.id) }
            returnRemovalOverlays.forEach { add(it.item.id) }
            movementOverlays.forEach { add(it.item.id) }
        }
    }
    AlbumGridThumbnailPrefetch(
        items = gridItems,
        gridState = gridState,
        columns = snapshot.imageGridColumns,
        targetSizePx = gridThumbnailSizePx,
        protectedCacheIds = animatedOverlayMediaIds,
    )

    LaunchedEffect(detailPreviewFocusId, gridItems.map { it.id }) {
        val focusId = detailPreviewFocusId ?: return@LaunchedEffect
        val itemIndex = gridItems.indexOfFirst { it.id == focusId }
        if (itemIndex >= 0) {
            gridState.ensureAlbumItemFullyVisible(itemIndex)
        }
    }

    LaunchedEffect(detailReturnRequest) {
        val request = detailReturnRequest ?: return@LaunchedEffect
        selectionMode = request.selectedIds != null
        selectedIds = request.selectedIds.orEmpty()
        request.focusMediaId?.let { mediaId ->
            val itemIndex = gridItems.indexOfFirst { it.id == mediaId }
            if (itemIndex >= 0) {
                gridState.ensureAlbumItemFullyVisible(itemIndex)
            }
        }
        if (request.animatedRemovalIds.isEmpty()) {
            onDetailReturnHandled()
            return@LaunchedEffect
        }
        withFrameNanos { }
        withFrameNanos { }
        val sourceLayout = captureGridLayoutSnapshot(
            gridState = gridState,
            items = gridItems,
            containerBounds = gridBounds,
            columns = snapshot.imageGridColumns,
            gapPx = gapPx,
        )
        frozenSourceOverlays = sourceLayout.frozenOverlays()
        gridTransitionFrozen = true
        returnTransitionSeed = ReturnTransitionSeed(
            sourceLayout = sourceLayout,
            liveAnchorMediaId = request.liveAnchorMediaId,
            animatedRemovalIds = request.animatedRemovalIds,
        )
        onDetailReturnHandled()
    }

    LaunchedEffect(
        returnTransitionSeed,
        detailReturnRequest,
        gridItems.map { it.id },
    ) {
        val seed = returnTransitionSeed ?: return@LaunchedEffect
        if (detailReturnRequest != null) return@LaunchedEffect
        val anchorIndex = seed.liveAnchorMediaId?.let { mediaId ->
            gridItems.indexOfFirst { it.id == mediaId }.takeIf { it >= 0 }
        }
        if (anchorIndex != null) {
            gridState.ensureAlbumItemFullyVisible(anchorIndex)
        } else {
            gridState.scrollToItem(0)
        }
        withFrameNanos { }
        withFrameNanos { }
        val targetIds = gridItems.mapTo(hashSetOf()) { it.id }
        val animatedRemovedIds = seed.animatedRemovalIds.filterTo(hashSetOf()) { it !in targetIds }
        if (animatedRemovedIds.isEmpty()) {
            frozenSourceOverlays = emptyList()
            gridTransitionFrozen = false
            returnRemovalOverlays = emptyList()
            returnTransitionSeed = null
            returnTransitionActive = false
            previousGridItems = gridItems
            return@LaunchedEffect
        }
        val targetLayout = captureGridLayoutSnapshot(
            gridState = gridState,
            items = gridItems,
            containerBounds = gridBounds,
            columns = snapshot.imageGridColumns,
            gapPx = gapPx,
        )
        val transition = buildGridRemovalTransition(
            source = seed.sourceLayout,
            target = targetLayout,
            animatedRemovedIds = animatedRemovedIds,
        )
        frozenSourceOverlays = emptyList()
        gridTransitionFrozen = false
        returnRemovalOverlays = transition.removedOverlays
        movementOverlays = transition.movementOverlays
        hiddenGridItemIds = transition.movementOverlays.mapTo(hashSetOf()) { it.item.id }
        returnTransitionActive = true
        try {
            delay(GALLERY_ITEM_REMOVAL_FADE_DURATION_MS.toLong())
            returnRemovalOverlays = emptyList()
            movementTransitionActive = true
            delay(GALLERY_ITEM_PLACEMENT_DURATION_MS.toLong())
        } finally {
            frozenSourceOverlays = emptyList()
            gridTransitionFrozen = false
            returnRemovalOverlays = emptyList()
            movementOverlays = emptyList()
            movementTransitionActive = false
            hiddenGridItemIds = emptySet()
            returnTransitionSeed = null
            returnTransitionActive = false
            previousGridItems = gridItems
        }
    }

    LaunchedEffect(
        gridItems.map { it.id },
        returnTransitionActive,
        returnTransitionSeed,
        detailPreviewFocusId,
        detailReturnRequest,
    ) {
        if (detailPreviewFocusId != null) {
            pendingSelectionDeleteAnimationIds = emptySet()
            pendingSelectionClassificationAnimationIds = emptySet()
            pendingSelectionTransitionSource = null
            frozenSourceOverlays = emptyList()
            gridTransitionFrozen = false
            removalOverlays = emptyList()
            movementOverlays = emptyList()
            movementTransitionActive = false
            hiddenGridItemIds = emptySet()
            removalTransitionActive = false
            previousGridItems = gridItems
            return@LaunchedEffect
        }
        if (detailReturnRequest != null) {
            pendingSelectionDeleteAnimationIds = emptySet()
            pendingSelectionClassificationAnimationIds = emptySet()
            pendingSelectionTransitionSource = null
            removalOverlays = emptyList()
            movementOverlays = emptyList()
            movementTransitionActive = false
            hiddenGridItemIds = emptySet()
            removalTransitionActive = false
            previousGridItems = gridItems
            return@LaunchedEffect
        }
        if (returnTransitionSeed != null) return@LaunchedEffect
        val previousIds = previousGridItems.mapTo(hashSetOf()) { it.id }
        val retainedIds = gridItems.mapTo(hashSetOf()) { it.id }
        val removedIds = previousIds - retainedIds
        val shouldAnimateSelectionDelete =
            pendingSelectionDeleteAnimationIds.isNotEmpty() &&
                removedIds == pendingSelectionDeleteAnimationIds
        val shouldAnimateSelectionClassification =
            pendingSelectionClassificationAnimationIds.isNotEmpty() &&
                removedIds.isNotEmpty() &&
                removedIds.all { it in pendingSelectionClassificationAnimationIds }
        if (
            !returnTransitionActive &&
            (shouldAnimateSelectionDelete || shouldAnimateSelectionClassification)
        ) {
            removalTransitionActive = true
            try {
                withFrameNanos { }
                val sourceLayout = pendingSelectionTransitionSource
                val targetLayout = captureGridLayoutSnapshot(
                    gridState = gridState,
                    items = gridItems,
                    containerBounds = gridBounds,
                    columns = snapshot.imageGridColumns,
                    gapPx = gapPx,
                )
                val transition = sourceLayout?.let {
                    buildGridRemovalTransition(
                        source = it,
                        target = targetLayout,
                        animatedRemovedIds = removedIds,
                    )
                }
                frozenSourceOverlays = emptyList()
                gridTransitionFrozen = false
                removalOverlays = transition?.removedOverlays.orEmpty()
                movementOverlays = transition?.movementOverlays.orEmpty()
                hiddenGridItemIds = movementOverlays.mapTo(hashSetOf()) { it.item.id }
                delay(GALLERY_ITEM_REMOVAL_FADE_DURATION_MS.toLong())
                removalOverlays = emptyList()
                movementTransitionActive = true
                delay(GALLERY_ITEM_PLACEMENT_DURATION_MS.toLong())
            } finally {
                pendingSelectionDeleteAnimationIds = emptySet()
                pendingSelectionClassificationAnimationIds = emptySet()
                pendingSelectionTransitionSource = null
                frozenSourceOverlays = emptyList()
                gridTransitionFrozen = false
                removalOverlays = emptyList()
                movementOverlays = emptyList()
                movementTransitionActive = false
                hiddenGridItemIds = emptySet()
                removalTransitionActive = false
                previousGridItems = gridItems
            }
        } else if (!returnTransitionActive) {
            if (removedIds.isNotEmpty()) {
                pendingSelectionDeleteAnimationIds = emptySet()
                pendingSelectionClassificationAnimationIds = emptySet()
                pendingSelectionTransitionSource = null
                frozenSourceOverlays = emptyList()
                gridTransitionFrozen = false
            }
            previousGridItems = gridItems
        }
    }

    BackHandler(enabled = selectionMode || coverPickMode) {
        when {
            selectionMode -> {
                selectionMode = false
                selectedIds = emptySet()
                showTagActionDialog = false
                tagMode = null
            }

            coverPickMode -> coverPickMode = false
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (gridTransitionFrozen || returnTransitionActive || removalTransitionActive) {
                    Modifier.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { change -> change.consume() }
                            }
                        }
                    }
                } else {
                    Modifier
                },
            ),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (displayedSelectionMode) {
                SelectionTopBar(
                    selectedCount = displayedSelectedIds.size,
                    totalCount = sortedItems.size,
                    onCancel = {
                        selectionMode = false
                        selectedIds = emptySet()
                    },
                    onSelectAll = {
                        selectedIds = if (displayedSelectedIds.size == sortedItems.size) {
                            emptySet()
                        } else {
                            sortedItems.map { it.id }.toSet()
                        }
                    },
                )
            } else {
                AlbumTopBar(
                    title = title,
                    count = sortedItems.size,
                    searchMode = searchMode,
                    searchQuery = searchQuery,
                    coverPickMode = coverPickMode,
                    allowAlbumActions = false,
                    allowDeduplication = allowDeduplication,
                    editable = selectionEnabled,
                    expanded = albumMenuExpanded,
                    sortPreference = sortPreference,
                    onBack = onBack,
                    onRefresh = onRefresh,
                    onToggleExpanded = { albumMenuExpanded = !albumMenuExpanded },
                    onDismissMenu = { albumMenuExpanded = false },
                    onSelect = {
                        albumMenuExpanded = false
                        selectionMode = true
                        selectedIds = emptySet()
                    },
                    onSearch = {
                        albumMenuExpanded = false
                        onSearch()
                    },
                    onSearchQueryChange = { searchQuery = it },
                    onDeduplicate = {
                        albumMenuExpanded = false
                        onDeduplicate(sortedItems)
                    },
                    onChangeCover = {
                        albumMenuExpanded = false
                        coverPickMode = true
                    },
                    onRename = {
                        albumMenuExpanded = false
                        showRenameDialog = true
                    },
                    onSortField = onSetSortField,
                )
            }
        },
        bottomBar = {
            if (displayedSelectionMode && allowImportSelection) {
                ImportSelectionActionBar(
                    enabled = displayedSelectedIds.isNotEmpty(),
                    onCompress = {
                        onCompressItems(selectedItems)
                        selectionMode = false
                        selectedIds = emptySet()
                    },
                    onImport = { showImportDialog = true },
                )
            } else if (displayedSelectionMode && editable) {
                SelectionActionBar(
                    enabled = selectedIds.isNotEmpty(),
                    onTag = { showTagActionDialog = true },
                    onDelete = { showDeleteDialog = true },
                    onShallowCopy = {
                        copyMode = MediaCopyMode.Shallow
                        showCopySheet = true
                    },
                    onDeepCopy = {
                        copyMode = MediaCopyMode.Deep
                        showCopySheet = true
                    },
                    onCompress = {
                        onCompressItems(selectedItems)
                        selectionMode = false
                        selectedIds = emptySet()
                    },
                )
            }
        },
    ) { innerPadding ->
        if (sortedItems.isEmpty()) {
            EmptyState(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
                title = "这里还是空的",
                body = "当前图集中没有图片或视频。",
                actionText = null,
                onAction = null,
            )
        } else {
            val gridModifier = if (selectionEnabled) {
                Modifier.albumRangeSelectionGesture(
                    editable = true,
                    selectionMode = selectionMode,
                    items = gridItems,
                    columns = snapshot.imageGridColumns,
                    gapPx = gapPx,
                    gridState = gridState,
                    selectedIds = selectedIds,
                    onAutoScroll = { delta ->
                        scrollScope.launch { gridState.scrollBy(delta) }
                    },
                    onSelectionModeChange = { selectionMode = it },
                    onSelectedIdsChange = { selectedIds = it },
                )
            } else {
                Modifier
            }.gridColumnResizeGesture(
                columns = snapshot.imageGridColumns,
                gapPx = gapPx,
                onUpdateColumns = onUpdateColumns,
            )

            Box(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .clipToBounds()
                    .onGloballyPositioned { coordinates ->
                        gridBounds = coordinates.boundsInRoot()
                        val measuredWidth = coordinates.size.width
                        if (gridViewportWidthPx != measuredWidth) {
                            gridViewportWidthPx = measuredWidth
                        }
                    },
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(snapshot.imageGridColumns),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(gridModifier),
                    contentPadding = PaddingValues(bottom = if (selectionMode) 72.dp else 1.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    items(
                        items = gridItems,
                        key = { item -> item.id },
                    ) { item ->
                        MediaGridCell(
                            item = item,
                            selected = displayedSelectedIds.contains(item.id),
                            showSelectionControls = displayedSelectionMode,
                            thumbnailSizePx = gridThumbnailSizePx,
                            thumbnailCacheNamespace = ALBUM_GRID_THUMBNAIL_CACHE_NAMESPACE,
                            modifier = Modifier.graphicsLayer {
                                alpha = if (gridTransitionFrozen || item.id in hiddenGridItemIds) 0f else 1f
                            },
                            onClick = { bounds ->
                                previewBounds[item.id] = bounds
                                when {
                                    editable && coverPickMode -> {
                                        onSetAlbumCover(item.albumKey, item.id)
                                        coverPickMode = false
                                    }

                                    selectionMode -> {
                                        selectedIds = toggleSelection(selectedIds, item.id)
                                    }

                                    else -> {
                                        val index = gridItems.indexOf(item)
                                        if (index >= 0) {
                                            onOpenDetail(gridItems, index, title, null, previewBounds.toMap())
                                        }
                                    }
                                }
                            },
                            onLongClick = {
                                if (selectionEnabled && !selectionMode) {
                                    selectionMode = true
                                    selectedIds = selectedIds + item.id
                                }
                            },
                            onExpand = { bounds ->
                                previewBounds[item.id] = bounds
                                val index = gridItems.indexOf(item)
                                if (index >= 0) {
                                    onOpenDetail(
                                        gridItems,
                                        index,
                                        title,
                                        displayedSelectedIds.takeIf { displayedSelectionMode },
                                        previewBounds.toMap(),
                                    )
                                }
                            },
                            onToggleSelected = {
                                if (selectionEnabled) {
                                    if (!selectionMode) {
                                        selectionMode = true
                                    }
                                    selectedIds = toggleSelection(selectedIds, item.id)
                                }
                            },
                            onBoundsChanged = { bounds ->
                                previewBounds[item.id] = bounds
                                onPreviewBoundsChanged(item.id, bounds)
                            },
                            trackBounds = item.id == detailPreviewFocusId,
                        )
                    }
                    item(
                        key = "bottom-placeholder-row",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(snapshot.imageGridColumns.toFloat()),
                        )
                    }
                }

                frozenSourceOverlays.forEach { overlay ->
                    MovingMediaOverlay(
                        overlay = overlay,
                        containerBounds = gridBounds,
                        animate = false,
                        thumbnailSizePx = gridThumbnailSizePx,
                        thumbnailCacheNamespace = ALBUM_GRID_THUMBNAIL_CACHE_NAMESPACE,
                    )
                }

                removalOverlays.forEach { overlay ->
                    RemovedMediaOverlay(
                        overlay = overlay,
                        containerBounds = gridBounds,
                        thumbnailSizePx = gridThumbnailSizePx,
                        thumbnailCacheNamespace = ALBUM_GRID_THUMBNAIL_CACHE_NAMESPACE,
                    )
                }

                returnRemovalOverlays.forEach { overlay ->
                    RemovedMediaOverlay(
                        overlay = overlay,
                        containerBounds = gridBounds,
                        thumbnailSizePx = gridThumbnailSizePx,
                        thumbnailCacheNamespace = ALBUM_GRID_THUMBNAIL_CACHE_NAMESPACE,
                    )
                }

                movementOverlays.forEach { overlay ->
                    MovingMediaOverlay(
                        overlay = overlay,
                        containerBounds = gridBounds,
                        animate = movementTransitionActive,
                        thumbnailSizePx = gridThumbnailSizePx,
                        thumbnailCacheNamespace = ALBUM_GRID_THUMBNAIL_CACHE_NAMESPACE,
                    )
                }

                GridPositionScrollbar(
                    gridState = gridState,
                    itemCount = gridItems.size + 1,
                    columns = snapshot.imageGridColumns,
                    bottomPadding = 136.dp,
                )

                if (gridTransitionFrozen || returnTransitionActive || removalTransitionActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(Float.MAX_VALUE)
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        event.changes.forEach { change -> change.consume() }
                                    }
                                }
                            },
                    )
                }
            }
        }
    }

    if (showTagActionDialog) {
        ActionChoiceDialog(
            title = "分类",
            actions = listOf(
                "选择分类" to { tagMode = TagMutationMode.Replace },
                "增加分类" to { tagMode = TagMutationMode.Add },
                "减少分类" to { tagMode = TagMutationMode.Remove },
            ),
            onDismiss = { showTagActionDialog = false },
            onActionChosen = {
                showTagActionDialog = false
                it()
            },
        )
    }

    tagMode?.let { mode ->
        TagPickerDialog(
            title = mode.title,
            snapshot = snapshot,
            initialSelected = emptySet(),
            onDismiss = { tagMode = null },
            onSave = { tagIds ->
                val classifiedIds = selectedIds
                val animationIds = classifiedIds
                pendingSelectionClassificationAnimationIds = animationIds
                val transitionSource = animationIds.takeIf { it.isNotEmpty() }?.let {
                    captureGridLayoutSnapshot(
                        gridState = gridState,
                        items = gridItems,
                        containerBounds = gridBounds,
                        columns = snapshot.imageGridColumns,
                        gapPx = gapPx,
                    )
                }
                pendingSelectionTransitionSource = transitionSource
                frozenSourceOverlays = transitionSource?.frozenOverlays().orEmpty()
                gridTransitionFrozen = transitionSource != null
                tagMode = null
                selectionMode = false
                selectedIds = emptySet()
                scrollScope.launch {
                    if (animationIds.isNotEmpty()) {
                        withFrameNanos { }
                    }
                    if (classifiedIds.isNotEmpty()) {
                        when (mode) {
                            TagMutationMode.Replace -> onReplaceTags(classifiedIds.toList(), tagIds)
                            TagMutationMode.Add -> onAddTags(classifiedIds.toList(), tagIds)
                            TagMutationMode.Remove -> onRemoveTags(classifiedIds.toList(), tagIds)
                        }
                    }
                    if (animationIds.isNotEmpty()) {
                        delay(
                            GALLERY_ITEM_REMOVAL_FADE_DURATION_MS.toLong() +
                                GALLERY_ITEM_PLACEMENT_DURATION_MS +
                                100L,
                        )
                        if (pendingSelectionClassificationAnimationIds == animationIds) {
                            pendingSelectionClassificationAnimationIds = emptySet()
                            pendingSelectionTransitionSource = null
                            frozenSourceOverlays = emptyList()
                            gridTransitionFrozen = false
                        }
                    }
                }
            },
            onCreateTag = onCreateTag,
            onCreateTagGroup = onCreateTagGroup,
        )
    }

    if (showImportDialog) {
        TagPickerDialog(
            title = "导入",
            snapshot = snapshot,
            initialSelected = emptySet(),
            onDismiss = { showImportDialog = false },
            onSave = { tagIds ->
                onImport(selectedItems, tagIds)
                showImportDialog = false
                selectionMode = false
                selectedIds = emptySet()
            },
            onCreateTag = onCreateTag,
            onCreateTagGroup = onCreateTagGroup,
        )
    }

    if (showRenameDialog) {
        NameInputDialog(
            title = "重命名图集",
            hint = "输入新的图集名称",
            confirmText = "保存",
            initialValue = title,
            onDismiss = { showRenameDialog = false },
            onConfirm = {
                onRenameAlbum(sortedItems, it)
                showRenameDialog = false
            },
        )
    }

    if (showCopySheet) {
        CopyToAlbumSheet(
            title = when (copyMode) {
                MediaCopyMode.Shallow -> "浅拷贝到图集"
                MediaCopyMode.Deep -> "深拷贝到图集"
            },
            snapshot = snapshot,
            onDismiss = { showCopySheet = false },
            onCopyToAlbum = { albumName ->
                onCopyItems(selectedItems, albumName, copyMode)
                showCopySheet = false
                selectionMode = false
                selectedIds = emptySet()
            },
        )
    }

    if (showDeleteDialog) {
        ConfirmDialog(
            title = "删除所选内容",
            body = "确认删除这 ${selectedItems.size} 项吗？",
            confirmText = "删除",
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                val itemsToDelete = selectedItems
                val animationIds = itemsToDelete.mapTo(hashSetOf()) { it.id }
                pendingSelectionDeleteAnimationIds = animationIds
                val transitionSource = animationIds.takeIf { it.isNotEmpty() }?.let {
                    captureGridLayoutSnapshot(
                        gridState = gridState,
                        items = gridItems,
                        containerBounds = gridBounds,
                        columns = snapshot.imageGridColumns,
                        gapPx = gapPx,
                    )
                }
                pendingSelectionTransitionSource = transitionSource
                frozenSourceOverlays = transitionSource?.frozenOverlays().orEmpty()
                gridTransitionFrozen = transitionSource != null
                showDeleteDialog = false
                selectionMode = false
                selectedIds = emptySet()
                scrollScope.launch {
                    if (animationIds.isNotEmpty()) {
                        withFrameNanos { }
                    }
                    onDeleteItems(itemsToDelete, "已删除所选项目") { succeeded ->
                        if (!succeeded) {
                            pendingSelectionDeleteAnimationIds = emptySet()
                            pendingSelectionTransitionSource = null
                            frozenSourceOverlays = emptyList()
                            gridTransitionFrozen = false
                        }
                    }
                }
            },
        )
    }
}

private data class RemovedMediaOverlay(
    val item: MediaItem,
    val bounds: Rect,
)

@Composable
private fun RemovedMediaOverlay(
    overlay: RemovedMediaOverlay,
    containerBounds: Rect,
    thumbnailSizePx: Int,
    thumbnailCacheNamespace: String,
) {
    if (containerBounds == Rect.Zero) return
    val density = LocalDensity.current
    val progress = remember(overlay.item.id, overlay.bounds) { Animatable(0f) }
    LaunchedEffect(overlay.item.id, overlay.bounds) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = GALLERY_ITEM_REMOVAL_FADE_DURATION_MS,
                easing = FastOutSlowInEasing,
            ),
        )
    }
    val width = with(density) { overlay.bounds.width.toDp() }
    val height = with(density) { overlay.bounds.height.toDp() }
    MediaThumbnail(
        item = overlay.item,
        contentDescription = null,
        targetSizePx = thumbnailSizePx,
        cacheNamespace = thumbnailCacheNamespace,
        loadPriority = MediaThumbnailLoadPriority.Visible,
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (overlay.bounds.left - containerBounds.left).roundToInt(),
                    y = (overlay.bounds.top - containerBounds.top).roundToInt(),
                )
            }
            .size(width, height)
            .graphicsLayer {
                val animatedProgress = progress.value
                scaleX = 1f - animatedProgress * 0.5f
                scaleY = 1f - animatedProgress * 0.5f
                alpha = 1f - animatedProgress
                transformOrigin = TransformOrigin.Center
            }
            .zIndex(2f),
    )
}

private data class MovingMediaOverlay(
    val item: MediaItem,
    val sourceBounds: Rect,
    val targetBounds: Rect,
)

@Composable
private fun MovingMediaOverlay(
    overlay: MovingMediaOverlay,
    containerBounds: Rect,
    animate: Boolean,
    thumbnailSizePx: Int,
    thumbnailCacheNamespace: String,
) {
    if (containerBounds == Rect.Zero) return
    val density = LocalDensity.current
    val progress = remember(overlay.item.id, overlay.sourceBounds, overlay.targetBounds) { Animatable(0f) }
    LaunchedEffect(animate, overlay.item.id, overlay.sourceBounds, overlay.targetBounds) {
        if (animate) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = GALLERY_ITEM_PLACEMENT_DURATION_MS,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
    }
    val bounds = interpolateRect(overlay.sourceBounds, overlay.targetBounds, progress.value)
    val width = with(density) { bounds.width.toDp() }
    val height = with(density) { bounds.height.toDp() }
    MediaThumbnail(
        item = overlay.item,
        contentDescription = null,
        targetSizePx = thumbnailSizePx,
        cacheNamespace = thumbnailCacheNamespace,
        loadPriority = MediaThumbnailLoadPriority.Visible,
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (bounds.left - containerBounds.left).roundToInt(),
                    y = (bounds.top - containerBounds.top).roundToInt(),
                )
            }
            .size(width, height)
            .zIndex(1f),
    )
}

private data class GridLayoutSnapshot(
    val items: List<MediaItem>,
    val actualBounds: Map<Long, Rect>,
    val itemIndexById: Map<Long, Int>,
    val anchorIndex: Int?,
    val anchorBounds: Rect?,
    val columns: Int,
    val gapPx: Float,
    val containerBounds: Rect,
) {
    fun boundsFor(mediaId: Long): Rect? {
        actualBounds[mediaId]?.let { return it }
        val index = itemIndexById[mediaId] ?: return null
        val anchorItemIndex = anchorIndex ?: return null
        val anchor = anchorBounds ?: return null
        val safeColumns = columns.coerceAtLeast(1)
        val rowDelta = index / safeColumns - anchorItemIndex / safeColumns
        val columnDelta = index % safeColumns - anchorItemIndex % safeColumns
        val left = anchor.left + columnDelta * (anchor.width + gapPx)
        val top = anchor.top + rowDelta * (anchor.height + gapPx)
        return Rect(
            left = left,
            top = top,
            right = left + anchor.width,
            bottom = top + anchor.height,
        )
    }
}

private data class GridRemovalTransition(
    val removedOverlays: List<RemovedMediaOverlay>,
    val movementOverlays: List<MovingMediaOverlay>,
)

private data class ReturnTransitionSeed(
    val sourceLayout: GridLayoutSnapshot,
    val liveAnchorMediaId: Long?,
    val animatedRemovalIds: Set<Long>,
)

private fun captureGridLayoutSnapshot(
    gridState: LazyGridState,
    items: List<MediaItem>,
    containerBounds: Rect,
    columns: Int,
    gapPx: Float,
): GridLayoutSnapshot {
    val visibleMediaItems = gridState.layoutInfo.visibleItemsInfo
        .filter { it.index in items.indices }
    val actualBounds = buildMap {
        visibleMediaItems.forEach { info ->
            val item = items[info.index]
            put(
                item.id,
                Rect(
                    left = containerBounds.left + info.offset.x,
                    top = containerBounds.top + info.offset.y,
                    right = containerBounds.left + info.offset.x + info.size.width,
                    bottom = containerBounds.top + info.offset.y + info.size.height,
                ),
            )
        }
    }
    val anchorInfo = visibleMediaItems.firstOrNull()
    val anchorBounds = anchorInfo?.let { info -> actualBounds[items[info.index].id] }
    return GridLayoutSnapshot(
        items = items,
        actualBounds = actualBounds,
        itemIndexById = items.mapIndexed { index, item -> item.id to index }.toMap(),
        anchorIndex = anchorInfo?.index,
        anchorBounds = anchorBounds,
        columns = columns,
        gapPx = gapPx,
        containerBounds = containerBounds,
    )
}

private fun GridLayoutSnapshot.frozenOverlays(): List<MovingMediaOverlay> =
    items.mapNotNull { item ->
        actualBounds[item.id]
            ?.takeIf { it.isVisibleInside(containerBounds) }
            ?.let { bounds ->
                MovingMediaOverlay(
                    item = item,
                    sourceBounds = bounds,
                    targetBounds = bounds,
                )
            }
    }

private fun buildGridRemovalTransition(
    source: GridLayoutSnapshot,
    target: GridLayoutSnapshot,
    animatedRemovedIds: Set<Long>,
): GridRemovalTransition {
    val targetIds = target.itemIndexById.keys
    val removedOverlays = source.items.mapNotNull { item ->
        if (item.id !in animatedRemovedIds || item.id in targetIds) return@mapNotNull null
        source.boundsFor(item.id)
            ?.takeIf { it.isVisibleInside(source.containerBounds) }
            ?.let { RemovedMediaOverlay(item = item, bounds = it) }
    }
    val movementOverlays = target.items.mapNotNull { item ->
        val sourceBounds = source.boundsFor(item.id) ?: return@mapNotNull null
        val targetBounds = target.boundsFor(item.id) ?: return@mapNotNull null
        if (
            !sourceBounds.isVisibleInside(source.containerBounds) &&
            !targetBounds.isVisibleInside(target.containerBounds)
        ) {
            return@mapNotNull null
        }
        if (sourceBounds.approximatelyEquals(targetBounds)) return@mapNotNull null
        MovingMediaOverlay(
            item = item,
            sourceBounds = sourceBounds,
            targetBounds = targetBounds,
        )
    }
    return GridRemovalTransition(
        removedOverlays = removedOverlays,
        movementOverlays = movementOverlays,
    )
}

private fun Rect.isVisibleInside(containerBounds: Rect): Boolean =
    width > 0f && height > 0f && containerBounds != Rect.Zero && overlaps(containerBounds)

private fun Rect.approximatelyEquals(other: Rect): Boolean =
    abs(left - other.left) < 0.5f &&
        abs(top - other.top) < 0.5f &&
        abs(right - other.right) < 0.5f &&
        abs(bottom - other.bottom) < 0.5f

private fun interpolateRect(start: Rect, end: Rect, progress: Float): Rect = Rect(
    left = start.left + (end.left - start.left) * progress,
    top = start.top + (end.top - start.top) * progress,
    right = start.right + (end.right - start.right) * progress,
    bottom = start.bottom + (end.bottom - start.bottom) * progress,
)

private data class GridThumbnailPrefetchViewport(
    val firstIndex: Int,
    val lastIndex: Int,
)

private data class GridThumbnailPrefetchCandidate(
    val item: MediaItem,
    val priority: MediaThumbnailLoadPriority,
)

private data class ActiveGridThumbnailPrefetch(
    val job: Job,
    val priority: MediaThumbnailLoadPriority,
    var started: Boolean = false,
)

@Composable
private fun AlbumGridThumbnailPrefetch(
    items: List<MediaItem>,
    gridState: LazyGridState,
    columns: Int,
    targetSizePx: Int,
    protectedCacheIds: Set<Long>,
) {
    val context = LocalContext.current
    val imageLoader = context.imageLoader
    val retainedCacheKeys = remember { mutableMapOf<Long, coil.memory.MemoryCache.Key>() }
    DisposableEffect(imageLoader) {
        onDispose {
            retainedCacheKeys.values.forEach { imageLoader.memoryCache?.remove(it) }
            retainedCacheKeys.clear()
        }
    }

    LaunchedEffect(items, gridState, columns, targetSizePx, protectedCacheIds) {
        if (items.isEmpty() || columns <= 0) return@LaunchedEffect
        val prefetchSemaphore = Semaphore(THREAD_COUNT)
        val activePrefetches = mutableMapOf<Long, ActiveGridThumbnailPrefetch>()
        var previousFirstIndex: Int? = null
        var movingForward = true

        try {
            snapshotFlow {
                val visibleItems = gridState.layoutInfo.visibleItemsInfo
                if (visibleItems.isEmpty()) {
                    null
                } else {
                    GridThumbnailPrefetchViewport(
                        firstIndex = visibleItems.minOf { it.index }.coerceIn(items.indices),
                        lastIndex = visibleItems.maxOf { it.index }.coerceIn(items.indices),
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
                        add(GridThumbnailPrefetchCandidate(items[index], MediaThumbnailLoadPriority.Ahead))
                    }
                    oppositeDirectionIndices.forEach { index ->
                        add(GridThumbnailPrefetchCandidate(items[index], MediaThumbnailLoadPriority.Behind))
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
                            cacheNamespace = ALBUM_GRID_THUMBNAIL_CACHE_NAMESPACE,
                        )
                    }
                (retainedCacheKeys.keys - newRetainedCacheKeys.keys).forEach { mediaId ->
                    if (mediaId !in protectedCacheIds) {
                        retainedCacheKeys.remove(mediaId)?.let { imageLoader.memoryCache?.remove(it) }
                    }
                }
                newRetainedCacheKeys.forEach { (mediaId, cacheKey) ->
                    val previousKey = retainedCacheKeys.put(mediaId, cacheKey)
                    if (previousKey != null && previousKey != cacheKey) {
                        imageLoader.memoryCache?.remove(previousKey)
                    }
                }

                candidates.forEach { candidate ->
                    val item = candidate.item
                    if (item.id in activePrefetches) return@forEach
                    val cacheKey = mediaThumbnailMemoryCacheKey(
                        item = item,
                        targetSizePx = targetSizePx,
                        cacheNamespace = ALBUM_GRID_THUMBNAIL_CACHE_NAMESPACE,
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
                                        cacheNamespace = ALBUM_GRID_THUMBNAIL_CACHE_NAMESPACE,
                                        loadPriority = candidate.priority,
                                    ),
                                )
                            }
                        } finally {
                            if (activePrefetches[item.id]?.job === prefetchJob) {
                                activePrefetches.remove(item.id)
                            }
                        }
                    }
                    activePrefetches[item.id] = ActiveGridThumbnailPrefetch(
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

private suspend fun LazyGridState.ensureAlbumItemFullyVisible(index: Int) {
    val currentLayoutInfo = layoutInfo
    val visibleItem = currentLayoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (visibleItem != null) {
        val topDelta = visibleItem.offset.y - currentLayoutInfo.viewportStartOffset
        val bottomDelta = visibleItem.offset.y + visibleItem.size.height - currentLayoutInfo.viewportEndOffset
        when {
            topDelta < 0 -> animateScrollBy(topDelta.toFloat())
            bottomDelta > 0 -> animateScrollBy(bottomDelta.toFloat())
        }
        return
    }

    val firstVisible = currentLayoutInfo.visibleItemsInfo.minOfOrNull { it.index } ?: firstVisibleItemIndex
    if (index < firstVisible) {
        scrollToItem(index)
    } else {
        val estimatedSize = currentLayoutInfo.visibleItemsInfo
            .filter { it.size.height > 0 }
            .map { it.size.height }
            .average()
            .takeIf { !it.isNaN() }
            ?.toInt()
            ?: 0
        val desiredOffset = (
            currentLayoutInfo.viewportEndOffset -
                currentLayoutInfo.viewportStartOffset -
                estimatedSize
            ).coerceAtLeast(0)
        scrollToItem(index, -desiredOffset)
    }
}
