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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val GALLERY_ITEM_REMOVAL_ANIMATION_DURATION_MS = 100

@Composable
fun AlbumScreen(
    modifier: Modifier,
    title: String,
    items: List<MediaItem>,
    snapshot: LibrarySnapshot,
    sortMode: SortMode,
    editable: Boolean,
    gridState: LazyGridState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSetSortMode: (SortMode) -> Unit,
    onOpenDetail: (List<MediaItem>, Int, String, Set<Long>?, Map<Long, Rect>) -> Unit,
    onUpdateColumns: (Int) -> Unit,
    onReplaceTags: (List<Long>, Set<Long>) -> Unit,
    onAddTags: (List<Long>, Set<Long>) -> Unit,
    onRemoveTags: (List<Long>, Set<Long>) -> Unit,
    onImport: (List<MediaItem>, Set<Long>) -> Unit,
    onDeleteItems: (List<MediaItem>, String) -> Unit,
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
    val previewBounds = remember { mutableMapOf<Long, Rect>() }
    val displayedSelectionMode = selectionIdsOverride != null || detailReturnRequest?.selectedIds != null || selectionMode
    val displayedSelectedIds = selectionIdsOverride ?: detailReturnRequest?.selectedIds ?: selectedIds

    val gapPx = with(LocalDensity.current) { 1.dp.toPx() }
    val allowImportSelection = !editable
    val selectionEnabled = editable || allowImportSelection
    val sortedItems = remember(items, sortMode) { sortItems(items, sortMode) }
    val gridItems = remember(sortedItems) { sortedItems.reversed() }
    val scrollScope = rememberCoroutineScope()
    val selectedItems = remember(gridItems, displayedSelectedIds) { gridItems.filter { it.id in displayedSelectedIds } }
    var previousGridItems by remember { mutableStateOf(gridItems) }
    var removalOverlays by remember { mutableStateOf(emptyList<RemovedMediaOverlay>()) }
    var removalTransitionActive by remember { mutableStateOf(false) }
    var visibleGridIds by remember { mutableStateOf(emptySet<Long>()) }
    var returnTransitionSeed by remember { mutableStateOf<ReturnTransitionSeed?>(null) }
    var returnTransitionOverlays by remember { mutableStateOf(emptyList<ReturnGridOverlay>()) }
    val returnTransitionProgress = remember { Animatable(0f) }
    var returnTransitionActive by remember { mutableStateOf(false) }
    var gridBounds by remember { mutableStateOf(Rect.Zero) }

    LaunchedEffect(detailPreviewFocusId, gridItems.map { it.id }) {
        val focusId = detailPreviewFocusId ?: return@LaunchedEffect
        val itemIndex = gridItems.indexOfFirst { it.id == focusId }
        if (itemIndex >= 0) {
            gridState.ensureAlbumItemFullyVisible(itemIndex)
        }
    }

    LaunchedEffect(gridState) {
        snapshotFlow {
            gridState.layoutInfo.visibleItemsInfo
                .mapNotNull { info -> info.key as? Long }
                .toSet()
        }.collect { visibleIds ->
            visibleGridIds = visibleIds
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
        withFrameNanos { }
        withFrameNanos { }
        val visibleSourceBounds = visibleAlbumItemBounds(
            gridState = gridState,
            items = gridItems,
            containerBounds = gridBounds,
        )
        returnTransitionSeed = ReturnTransitionSeed(
            sourceItems = gridItems,
            sourceBounds = visibleSourceBounds,
            liveAnchorMediaId = request.liveAnchorMediaId,
        )
        returnTransitionOverlays = gridItems.mapNotNull { item ->
            visibleSourceBounds[item.id]?.let { bounds ->
                ReturnGridOverlay(item, bounds, bounds, disappears = false)
            }
        }
        returnTransitionProgress.snapTo(0f)
        returnTransitionActive = true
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
        if (seed.sourceItems.map { it.id } == gridItems.map { it.id }) {
            returnTransitionOverlays = emptyList()
            returnTransitionSeed = null
            returnTransitionActive = false
            previousGridItems = gridItems
            return@LaunchedEffect
        }
        val targetItems = gridItems.associateBy { it.id }
        val targetBounds = visibleAlbumItemBounds(
            gridState = gridState,
            items = gridItems,
            containerBounds = gridBounds,
        )
        val sourceItems = seed.sourceItems.associateBy { it.id }
        val overlayIds = linkedSetOf<Long>().apply {
            addAll(seed.sourceBounds.keys)
            addAll(targetBounds.keys)
        }
        returnTransitionOverlays = overlayIds.mapNotNull { mediaId ->
            val item = targetItems[mediaId] ?: sourceItems[mediaId] ?: return@mapNotNull null
            val sourceBounds = estimatedAlbumItemBounds(
                mediaId = mediaId,
                items = seed.sourceItems,
                visibleBounds = seed.sourceBounds,
                columns = snapshot.imageGridColumns,
                gapPx = gapPx,
            ) ?: estimatedAlbumItemBounds(
                mediaId = mediaId,
                items = gridItems,
                visibleBounds = targetBounds,
                columns = snapshot.imageGridColumns,
                gapPx = gapPx,
            ) ?: return@mapNotNull null
            val resolvedTargetBounds = estimatedAlbumItemBounds(
                mediaId = mediaId,
                items = gridItems,
                visibleBounds = targetBounds,
                columns = snapshot.imageGridColumns,
                gapPx = gapPx,
            ) ?: sourceBounds
            ReturnGridOverlay(
                item = item,
                sourceBounds = sourceBounds,
                targetBounds = resolvedTargetBounds,
                disappears = mediaId !in targetIds,
            )
        }
        returnTransitionProgress.snapTo(0f)
        try {
            returnTransitionProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = GALLERY_ITEM_REMOVAL_ANIMATION_DURATION_MS,
                    easing = FastOutSlowInEasing,
                ),
            )
        } finally {
            returnTransitionOverlays = emptyList()
            returnTransitionSeed = null
            returnTransitionActive = false
            previousGridItems = gridItems
        }
    }

    LaunchedEffect(
        gridItems.map { it.id },
        returnTransitionActive,
        detailPreviewFocusId,
        detailReturnRequest,
    ) {
        if (detailPreviewFocusId != null || detailReturnRequest != null) {
            removalOverlays = emptyList()
            removalTransitionActive = false
            previousGridItems = gridItems
            return@LaunchedEffect
        }
        if (!returnTransitionActive && gridItems.size < previousGridItems.size) {
            val retainedIds = gridItems.mapTo(hashSetOf()) { it.id }
            removalTransitionActive = true
            try {
                removalOverlays = previousGridItems.mapNotNull { item ->
                    if (item.id in retainedIds || item.id !in visibleGridIds) return@mapNotNull null
                    previewBounds[item.id]
                        ?.takeIf { bounds ->
                            gridBounds != Rect.Zero &&
                                bounds.width > 0f &&
                                bounds.height > 0f &&
                                bounds.overlaps(gridBounds)
                        }
                        ?.let { bounds -> RemovedMediaOverlay(item = item, bounds = bounds) }
                }
                delay(GALLERY_ITEM_REMOVAL_ANIMATION_DURATION_MS.toLong())
            } finally {
                removalOverlays = emptyList()
                removalTransitionActive = false
                previousGridItems = gridItems
            }
        } else if (!returnTransitionActive) {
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
                if (returnTransitionActive || removalTransitionActive) {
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
                    coverPickMode = coverPickMode,
                    allowAlbumActions = false,
                    editable = selectionEnabled,
                    expanded = albumMenuExpanded,
                    onBack = onBack,
                    onRefresh = onRefresh,
                    onToggleExpanded = { albumMenuExpanded = !albumMenuExpanded },
                    onDismissMenu = { albumMenuExpanded = false },
                    onSelect = {
                        albumMenuExpanded = false
                        selectionMode = true
                        selectedIds = emptySet()
                    },
                    onChangeCover = {
                        albumMenuExpanded = false
                        coverPickMode = true
                    },
                    onRename = {
                        albumMenuExpanded = false
                        showRenameDialog = true
                    },
                    onSort = {
                        albumMenuExpanded = false
                        onSetSortMode(it)
                    },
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
                    .onGloballyPositioned { gridBounds = it.boundsInRoot() },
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
                            modifier = Modifier
                                .graphicsLayer { alpha = if (returnTransitionActive) 0f else 1f }
                                .then(
                                    if (returnTransitionActive) {
                                        Modifier
                                    } else {
                                        Modifier.animateItemPlacement(
                                            animationSpec = tween(
                                                durationMillis = GALLERY_ITEM_REMOVAL_ANIMATION_DURATION_MS,
                                                easing = FastOutSlowInEasing,
                                            ),
                                        )
                                    },
                                ),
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

                removalOverlays.forEach { overlay ->
                    RemovedMediaOverlay(
                        overlay = overlay,
                        containerBounds = gridBounds,
                    )
                }

                returnTransitionOverlays.forEach { overlay ->
                    ReturnGridOverlay(
                        overlay = overlay,
                        containerBounds = gridBounds,
                        progress = returnTransitionProgress.value,
                        selected = overlay.item.id in displayedSelectedIds,
                        showSelectionControls = displayedSelectionMode,
                    )
                }

                GridPositionScrollbar(
                    gridState = gridState,
                    itemCount = gridItems.size + 1,
                    columns = snapshot.imageGridColumns,
                    bottomPadding = 136.dp,
                )

                if (returnTransitionActive || removalTransitionActive) {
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
            onSave = {
                if (selectedIds.isNotEmpty()) {
                    when (mode) {
                        TagMutationMode.Replace -> onReplaceTags(selectedIds.toList(), it)
                        TagMutationMode.Add -> onAddTags(selectedIds.toList(), it)
                        TagMutationMode.Remove -> onRemoveTags(selectedIds.toList(), it)
                    }
                }
                tagMode = null
                selectionMode = false
                selectedIds = emptySet()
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
                onDeleteItems(selectedItems, "已删除所选项目")
                showDeleteDialog = false
                selectionMode = false
                selectedIds = emptySet()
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
) {
    if (containerBounds == Rect.Zero) return
    val density = LocalDensity.current
    val progress = remember(overlay.item.id, overlay.bounds) { Animatable(0f) }
    LaunchedEffect(overlay.item.id, overlay.bounds) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = GALLERY_ITEM_REMOVAL_ANIMATION_DURATION_MS,
                easing = FastOutSlowInEasing,
            ),
        )
    }
    val width = with(density) { overlay.bounds.width.toDp() }
    val height = with(density) { overlay.bounds.height.toDp() }
    MediaThumbnail(
        item = overlay.item,
        contentDescription = null,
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

private data class ReturnTransitionSeed(
    val sourceItems: List<MediaItem>,
    val sourceBounds: Map<Long, Rect>,
    val liveAnchorMediaId: Long?,
)

private data class ReturnGridOverlay(
    val item: MediaItem,
    val sourceBounds: Rect,
    val targetBounds: Rect,
    val disappears: Boolean,
)

@Composable
private fun ReturnGridOverlay(
    overlay: ReturnGridOverlay,
    containerBounds: Rect,
    progress: Float,
    selected: Boolean,
    showSelectionControls: Boolean,
) {
    if (containerBounds == Rect.Zero) return
    val density = LocalDensity.current
    val animatedProgress = progress.coerceIn(0f, 1f)
    val animatedBounds = interpolateGridRect(
        start = overlay.sourceBounds,
        end = overlay.targetBounds,
        fraction = animatedProgress,
    )
    val width = with(density) { animatedBounds.width.toDp() }
    val height = with(density) { animatedBounds.height.toDp() }
    MediaGridCell(
        item = overlay.item,
        selected = selected,
        showSelectionControls = showSelectionControls,
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (animatedBounds.left - containerBounds.left).roundToInt(),
                    y = (animatedBounds.top - containerBounds.top).roundToInt(),
                )
            }
            .size(width, height)
            .graphicsLayer {
                if (overlay.disappears) {
                    scaleX = 1f - animatedProgress * 0.5f
                    scaleY = 1f - animatedProgress * 0.5f
                    alpha = 1f - animatedProgress
                    transformOrigin = TransformOrigin.Center
                }
            }
            .zIndex(3f),
        onClick = {},
        onLongClick = {},
        onExpand = {},
        onToggleSelected = {},
        onBoundsChanged = {},
    )
}

private fun interpolateGridRect(start: Rect, end: Rect, fraction: Float): Rect = Rect(
    left = start.left + (end.left - start.left) * fraction,
    top = start.top + (end.top - start.top) * fraction,
    right = start.right + (end.right - start.right) * fraction,
    bottom = start.bottom + (end.bottom - start.bottom) * fraction,
)

private fun visibleAlbumItemBounds(
    gridState: LazyGridState,
    items: List<MediaItem>,
    containerBounds: Rect,
): Map<Long, Rect> {
    if (containerBounds == Rect.Zero) return emptyMap()
    return buildMap {
        gridState.layoutInfo.visibleItemsInfo.forEach { info ->
            val item = items.getOrNull(info.index) ?: return@forEach
            val bounds = Rect(
                left = containerBounds.left + info.offset.x,
                top = containerBounds.top + info.offset.y,
                right = containerBounds.left + info.offset.x + info.size.width,
                bottom = containerBounds.top + info.offset.y + info.size.height,
            )
            if (bounds.width > 0f && bounds.height > 0f && bounds.overlaps(containerBounds)) {
                put(item.id, bounds)
            }
        }
    }
}

private fun estimatedAlbumItemBounds(
    mediaId: Long,
    items: List<MediaItem>,
    visibleBounds: Map<Long, Rect>,
    columns: Int,
    gapPx: Float,
): Rect? {
    visibleBounds[mediaId]?.let { return it }
    if (columns <= 0 || visibleBounds.isEmpty()) return null
    val targetIndex = items.indexOfFirst { it.id == mediaId }
    if (targetIndex < 0) return null
    val indexedBounds = visibleBounds.mapNotNull { (visibleId, bounds) ->
        items.indexOfFirst { it.id == visibleId }
            .takeIf { it >= 0 }
            ?.let { index -> index to bounds }
    }
    val anchor = indexedBounds.minByOrNull { (index, _) ->
        val rowDistance = kotlin.math.abs(index / columns - targetIndex / columns)
        val columnDistance = kotlin.math.abs(index % columns - targetIndex % columns)
        rowDistance * columns + columnDistance
    } ?: return null
    val anchorIndex = anchor.first
    val anchorBounds = anchor.second
    val rowDelta = targetIndex / columns - anchorIndex / columns
    val columnDelta = targetIndex % columns - anchorIndex % columns
    val horizontalStep = anchorBounds.width + gapPx
    val verticalStep = anchorBounds.height + gapPx
    val left = anchorBounds.left + columnDelta * horizontalStep
    val top = anchorBounds.top + rowDelta * verticalStep
    return Rect(
        left = left,
        top = top,
        right = left + anchorBounds.width,
        bottom = top + anchorBounds.height,
    )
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
