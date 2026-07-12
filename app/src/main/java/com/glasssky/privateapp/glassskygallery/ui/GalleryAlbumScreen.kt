@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.glassskygallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import kotlinx.coroutines.launch

@Composable
fun AlbumScreen(
    modifier: Modifier,
    title: String,
    items: List<MediaItem>,
    snapshot: LibrarySnapshot,
    sortMode: SortMode,
    editable: Boolean,
    listState: LazyListState,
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
    onCopyItems: (List<MediaItem>, String) -> Unit,
    onCompressItems: (List<MediaItem>) -> Unit,
    onSetAlbumCover: (String, Long) -> Unit,
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
    detailReturnRequest: DetailReturnRequest?,
    onDetailReturnHandled: () -> Unit,
    onPreviewBoundsChanged: (Long, Rect) -> Unit,
) {
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(setOf<Long>()) }
    var showTagActionDialog by rememberSaveable { mutableStateOf(false) }
    var tagMode by rememberSaveable { mutableStateOf<TagMutationMode?>(null) }
    var showRenameDialog by rememberSaveable { mutableStateOf(false) }
    var showCopySheet by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var coverPickMode by rememberSaveable { mutableStateOf(false) }
    var albumMenuExpanded by rememberSaveable { mutableStateOf(false) }
    val previewBounds = remember { mutableMapOf<Long, Rect>() }
    val displayedSelectionMode = detailReturnRequest?.selectedIds != null || selectionMode
    val displayedSelectedIds = detailReturnRequest?.selectedIds ?: selectedIds

    val gapPx = with(LocalDensity.current) { 1.dp.toPx() }
    val allowImportSelection = !editable
    val selectionEnabled = editable || allowImportSelection
    val sortedItems = remember(items, sortMode) { sortItems(items, sortMode) }
    val gridItems = remember(sortedItems) { sortedItems.reversed() }
    val gridRows = remember(gridItems, snapshot.imageGridColumns) {
        chunkIntoRows(gridItems, snapshot.imageGridColumns)
    }
    val scrollScope = rememberCoroutineScope()
    val selectedItems = remember(gridItems, selectedIds) { gridItems.filter { it.id in selectedIds } }

    LaunchedEffect(detailReturnRequest, gridRows) {
        detailReturnRequest?.let { request ->
            selectionMode = request.selectedIds != null
            selectedIds = request.selectedIds.orEmpty()
            val rowIndex = gridRows.indexOfFirst { row -> row.any { it?.id == request.mediaId } }
            if (rowIndex >= 0) {
                listState.ensureAlbumItemFullyVisible(rowIndex)
            }
            onDetailReturnHandled()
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
        modifier = modifier.fillMaxSize(),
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
                    enabled = selectedIds.isNotEmpty(),
                    onCompress = { onCompressItems(selectedItems) },
                    onImport = { showImportDialog = true },
                )
            } else if (displayedSelectionMode && editable) {
                SelectionActionBar(
                    enabled = selectedIds.isNotEmpty(),
                    onTag = { showTagActionDialog = true },
                    onDelete = { showDeleteDialog = true },
                    onCopy = { showCopySheet = true },
                    onCompress = { onCompressItems(selectedItems) },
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
                    listState = listState,
                    selectedIds = selectedIds,
                    onAutoScroll = { delta ->
                        scrollScope.launch { listState.scrollBy(delta) }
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
                    .fillMaxSize(),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(gridModifier),
                    contentPadding = PaddingValues(bottom = if (selectionMode) 72.dp else 1.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    items(
                        items = gridRows,
                        key = { row -> row.joinToString("-") { it?.id?.toString().orEmpty() } },
                    ) { row ->
                        MediaRow(
                            row = row,
                            totalColumns = snapshot.imageGridColumns,
                            selectedIds = displayedSelectedIds,
                            showSelectionControls = displayedSelectionMode,
                            gap = 1.dp,
                            onClick = { item, bounds ->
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
                            onLongClick = { item ->
                                if (selectionEnabled && !selectionMode) {
                                    selectionMode = true
                                    selectedIds = selectedIds + item.id
                                }
                            },
                            onExpand = { item, bounds ->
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
                            onToggleSelected = { item ->
                                if (selectionEnabled) {
                                    if (!selectionMode) {
                                        selectionMode = true
                                    }
                                    selectedIds = toggleSelection(selectedIds, item.id)
                                }
                            },
                            onBoundsChanged = { item, bounds ->
                                previewBounds[item.id] = bounds
                                onPreviewBoundsChanged(item.id, bounds)
                            },
                        )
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
                    itemCount = gridRows.size + 1,
                    bottomPadding = 136.dp,
                )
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
            snapshot = snapshot,
            onDismiss = { showCopySheet = false },
            onCopyToAlbum = { albumName ->
                onCopyItems(selectedItems, albumName)
                showCopySheet = false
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
                selectedIds = emptySet()
            },
        )
    }
}

private suspend fun LazyListState.ensureAlbumItemFullyVisible(index: Int) {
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

