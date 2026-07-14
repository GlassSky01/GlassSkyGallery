@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.glassskygallery.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.glasssky.privateapp.glassskygallery.data.model.AlbumSummary
import com.glasssky.privateapp.glassskygallery.data.model.CategorySummary
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(
    modifier: Modifier,
    uiState: GalleryUiState,
    currentTab: BottomTab,
    onSwitchTab: (BottomTab) -> Unit,
    onOpenAlbum: (AlbumSummary) -> Unit,
    onOpenCategory: (CategorySummary) -> Unit,
    onOpenSearchResults: (List<MediaItem>, String) -> Unit,
    onOpenDetail: (List<MediaItem>, Int, String, Set<Long>?, Map<Long, Rect>) -> Unit,
    onImport: (List<MediaItem>, Set<Long>) -> Unit,
    onCompress: (List<MediaItem>) -> Unit,
    onRefresh: () -> Unit,
    onImportMigration: () -> Unit,
    onExportMigration: () -> Unit,
    onUpdateColumns: (Int) -> Unit,
    onSearchAnyChange: (Set<Long>) -> Unit,
    onSearchAllChange: (Set<Long>) -> Unit,
    onSearchExcludedChange: (Set<Long>) -> Unit,
    onCategorySearchExpandedChange: (Boolean) -> Unit,
    onReplaceTags: (List<Long>, Set<Long>) -> Unit,
    onAddTags: (List<Long>, Set<Long>) -> Unit,
    onRemoveTags: (List<Long>, Set<Long>) -> Unit,
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
    onRenameTag: (Long, String) -> Unit,
    onMoveTag: (Long, Long) -> Unit,
    onDeleteTag: (Long) -> Unit,
    onRenameGroup: (Long, String) -> Unit,
    onDeleteGroup: (Long) -> Unit,
    imagesListState: LazyListState,
    albumsGridState: LazyGridState,
    imagesInitialPositionApplied: Boolean,
    onImagesInitialPositionApplied: () -> Unit,
    detailReturnRequest: DetailReturnRequest?,
    onDetailReturnHandled: () -> Unit,
    onPreviewBoundsChanged: (Long, Rect) -> Unit,
    onReorderGroups: (List<Long>) -> Unit,
    onMoveAndReorderTag: (Long, Long, List<Long>) -> Unit,
    categoriesScrollState: LazyListState,
    selectionIdsOverride: Set<Long>? = null,
) {
    var imageSelectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedImageIds by rememberSaveable { mutableStateOf(setOf<Long>()) }
    val displayedImageSelectionMode = selectionIdsOverride != null || detailReturnRequest?.selectedIds != null || imageSelectionMode
    val displayedSelectedImageIds = selectionIdsOverride ?: detailReturnRequest?.selectedIds ?: selectedImageIds
    val deviceMediaIds = remember(uiState.snapshot.deviceMedia) {
        uiState.snapshot.deviceMedia.mapTo(linkedSetOf()) { it.id }
    }
    val showImageSelection = currentTab == BottomTab.Images && displayedImageSelectionMode

    LaunchedEffect(detailReturnRequest, currentTab) {
        if (currentTab == BottomTab.Images && detailReturnRequest != null) {
            imageSelectionMode = detailReturnRequest.selectedIds != null
            selectedImageIds = detailReturnRequest.selectedIds.orEmpty()
            if (!detailReturnRequest.repositionPreview) {
                onDetailReturnHandled()
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (showImageSelection) {
                SelectionTopBar(
                    selectedCount = displayedSelectedImageIds.size,
                    totalCount = deviceMediaIds.size,
                    onCancel = {
                        imageSelectionMode = false
                        selectedImageIds = emptySet()
                    },
                    onSelectAll = {
                        selectedImageIds = if (
                            displayedSelectedImageIds.size == deviceMediaIds.size && deviceMediaIds.isNotEmpty()
                        ) {
                            emptySet()
                        } else {
                            deviceMediaIds
                        }
                    },
                )
            } else {
                HomeMainTopBar(
                    title = when (currentTab) {
                        BottomTab.Images -> "图片"
                        BottomTab.Albums -> "图集"
                        BottomTab.Categories -> "分类"
                    },
                    onRefresh = onRefresh,
                    onImportMigration = onImportMigration,
                    onExportMigration = onExportMigration,
                )
            }
        },
        bottomBar = {
            if (!showImageSelection) {
                BottomNavigationBar(
                    currentTab = currentTab,
                    onSwitchTab = onSwitchTab,
                )
            }
        },
    ) { innerPadding ->
        val contentModifier = Modifier
            .padding(innerPadding)
            .fillMaxSize()

        when (currentTab) {
            BottomTab.Images -> EnhancedImagesScreen(
                modifier = contentModifier,
                snapshot = uiState.snapshot,
                onOpenDetail = onOpenDetail,
                onImport = onImport,
                onCompress = onCompress,
                selectionMode = displayedImageSelectionMode,
                selectedIds = displayedSelectedImageIds,
                onSelectionModeChange = { imageSelectionMode = it },
                onSelectedIdsChange = { selectedImageIds = it },
                onUpdateColumns = onUpdateColumns,
                onCreateTag = onCreateTag,
                onCreateTagGroup = onCreateTagGroup,
                listState = imagesListState,
                initialPositionApplied = imagesInitialPositionApplied,
                onInitialPositionApplied = onImagesInitialPositionApplied,
                focusMediaId = detailReturnRequest
                    ?.takeIf { it.repositionPreview }
                    ?.mediaId,
                onFocusMediaHandled = onDetailReturnHandled,
                onPreviewBoundsChanged = onPreviewBoundsChanged,
            )

            BottomTab.Albums -> AlbumsScreen(
                modifier = contentModifier,
                snapshot = uiState.snapshot,
                onOpenAlbum = onOpenAlbum,
                gridState = albumsGridState,
            )

            BottomTab.Categories -> CategoriesScreen(
                modifier = contentModifier,
                snapshot = uiState.snapshot,
                anyTags = uiState.anyTags,
                allTags = uiState.allTags,
                excludedTags = uiState.excludedTags,
                onAnyTagsChange = onSearchAnyChange,
                onAllTagsChange = onSearchAllChange,
                onExcludedTagsChange = onSearchExcludedChange,
                onOpenCategory = onOpenCategory,
                onOpenSearchResults = onOpenSearchResults,
                onReplaceTags = onReplaceTags,
                onAddTags = onAddTags,
                onRemoveTags = onRemoveTags,
                onCreateTag = onCreateTag,
                onCreateTagGroup = onCreateTagGroup,
                onRenameTag = onRenameTag,
                onMoveTag = onMoveTag,
                onDeleteTag = onDeleteTag,
                onRenameGroup = onRenameGroup,
                onDeleteGroup = onDeleteGroup,
                onReorderGroups = onReorderGroups,
                onMoveAndReorderTag = onMoveAndReorderTag,
                searchExpanded = uiState.categorySearchExpanded,
                onSearchExpandedChange = onCategorySearchExpandedChange,
                scrollState = categoriesScrollState,
            )
        }
    }
}

@Composable
fun ImagesScreen(
    modifier: Modifier,
    snapshot: LibrarySnapshot,
    onOpenDetail: (List<MediaItem>, Int, String, Set<Long>?, Map<Long, Rect>) -> Unit,
    onImport: (List<MediaItem>, Set<Long>) -> Unit,
    onUpdateColumns: (Int) -> Unit,
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
) {
    if (snapshot.deviceMedia.isEmpty()) {
        EmptyState(
            modifier = modifier,
            title = "手机里还没有图片或视频",
            body = "授予权限后，这里会像系统图库一样展示设备中的所有图片和视频。",
            actionText = null,
            onAction = null,
        )
        return
    }

    val grouped = remember(snapshot.deviceMedia) {
        snapshot.deviceMedia.groupBy { it.dayKey }.entries.sortedByDescending { it.key }
    }
    val gapPx = with(LocalDensity.current) { 1.dp.toPx() }

    LazyColumn(
        modifier = modifier.gridColumnResizeGesture(
            columns = snapshot.imageGridColumns,
            gapPx = gapPx,
            onUpdateColumns = onUpdateColumns,
        ),
        contentPadding = PaddingValues(bottom = 1.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        grouped.forEach { (date, items) ->
            item(key = "date-$date") {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Text(
                        text = date.format(DateTimeFormatter.ofPattern("yyyy年M月d日")),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
            items(
                items = chunkIntoRows(items, snapshot.imageGridColumns),
                key = { row -> row.joinToString("-") { it?.id?.toString().orEmpty() } },
            ) { row ->
                MediaRow(
                    row = row,
                    totalColumns = snapshot.imageGridColumns,
                    selectedIds = emptySet(),
                    showSelectionControls = false,
                    gap = 1.dp,
                    onClick = { item, bounds ->
                        val index = items.indexOf(item)
                        if (index >= 0) {
                            onOpenDetail(items, index, "图片", null, mapOf(item.id to bounds))
                        }
                    },
                    onLongClick = {},
                    onExpand = { _, _ -> },
                    onToggleSelected = {},
                )
            }
        }
    }
}

@Composable
fun AlbumsScreen(
    modifier: Modifier,
    snapshot: LibrarySnapshot,
    onOpenAlbum: (AlbumSummary) -> Unit,
    gridState: LazyGridState,
) {
    val albums = snapshot.albums()
    if (albums.isEmpty()) {
        EmptyState(
            modifier = modifier,
            title = "还没有图集",
            body = "这里会显示手机里所有包含图片或视频的文件夹。",
            actionText = null,
            onAction = null,
        )
        return
    }

    Box(modifier = modifier) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(albums, key = { it.key }) { album ->
                AlbumCard(
                    title = album.title,
                    count = album.count,
                    cover = album.cover,
                    onClick = { onOpenAlbum(album) },
                )
            }
        }
        GridPositionScrollbar(gridState = gridState, itemCount = albums.size)
    }
}

@Composable
fun CategoriesScreen(
    modifier: Modifier,
    snapshot: LibrarySnapshot,
    anyTags: Set<Long>,
    allTags: Set<Long>,
    excludedTags: Set<Long>,
    onAnyTagsChange: (Set<Long>) -> Unit,
    onAllTagsChange: (Set<Long>) -> Unit,
    onExcludedTagsChange: (Set<Long>) -> Unit,
    onOpenCategory: (CategorySummary) -> Unit,
    onOpenSearchResults: (List<MediaItem>, String) -> Unit,
    onReplaceTags: (List<Long>, Set<Long>) -> Unit,
    onAddTags: (List<Long>, Set<Long>) -> Unit,
    onRemoveTags: (List<Long>, Set<Long>) -> Unit,
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
    onRenameTag: (Long, String) -> Unit,
    onMoveTag: (Long, Long) -> Unit,
    onDeleteTag: (Long) -> Unit,
    onRenameGroup: (Long, String) -> Unit,
    onDeleteGroup: (Long) -> Unit,
    onReorderGroups: (List<Long>) -> Unit,
    onMoveAndReorderTag: (Long, Long, List<Long>) -> Unit,
    searchExpanded: Boolean,
    onSearchExpandedChange: (Boolean) -> Unit,
    scrollState: LazyListState,
) {
    var anyDialog by rememberSaveable { mutableStateOf(false) }
    var allDialog by rememberSaveable { mutableStateOf(false) }
    var excludedDialog by rememberSaveable { mutableStateOf(false) }
    var managementDialog by rememberSaveable { mutableStateOf(false) }

    val results = remember(snapshot, anyTags, allTags, excludedTags) {
        snapshot.search(anyTags, allTags, excludedTags)
    }
    val categories = remember(snapshot) { snapshot.categories() }
    val primaryCategories = remember(categories) {
        categories.filter { it.isAllMedia || it.isUncategorized || it.isCategorized }
    }
    val categoryByTagId = remember(categories) {
        categories.filter { it.tag != null }.associateBy { it.tag!!.id }
    }

    val primaryCategoryRows = remember(primaryCategories) { primaryCategories.chunked(3) }
    val groupedCategorySections = remember(snapshot, categoryByTagId) {
        snapshot.groupedTags().mapNotNull { section ->
            val rows = section.tags
                .mapNotNull { tag -> categoryByTagId[tag.id] }
                .chunked(3)
            if (rows.isEmpty()) null else section.group.name to rows
        }
    }
    val listItemCount = remember(primaryCategoryRows, groupedCategorySections) {
        3 + primaryCategoryRows.size + groupedCategorySections.sumOf { (_, rows) -> 1 + rows.size }
    }

    Box(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = scrollState,
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SearchPanel(
                    snapshot = snapshot,
                    anyTags = anyTags,
                    allTags = allTags,
                    excludedTags = excludedTags,
                    resultCount = results.size,
                    expanded = searchExpanded,
                    onToggleExpanded = { onSearchExpandedChange(!searchExpanded) },
                    onOpenAnyPicker = { anyDialog = true },
                    onOpenAllPicker = { allDialog = true },
                    onOpenExcludedPicker = { excludedDialog = true },
                    onViewResults = { onOpenSearchResults(results, "标签查看") },
                )
            }

            item {
                OutlinedButton(
                    onClick = { managementDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) {
                    Text("标签管理")
                }
            }

            item { SectionTitle(title = "分类图集") }
            items(primaryCategoryRows) { row ->
                CategoryGridRow(
                    categories = row,
                    onOpenCategory = onOpenCategory,
                )
            }

            groupedCategorySections.forEach { (groupName, rows) ->
                item { GroupSectionTitle(title = "$groupName:") }
                items(rows) { row ->
                    CategoryGridRow(
                        categories = row,
                        onOpenCategory = onOpenCategory,
                    )
                }
            }
        }
        GridPositionScrollbar(listState = scrollState, itemCount = listItemCount)
    }

    if (anyDialog) {
        TagPickerDialog(
            title = "存在",
            snapshot = snapshot,
            initialSelected = anyTags,
            onDismiss = { anyDialog = false },
            onSave = {
                onAnyTagsChange(it)
                anyDialog = false
            },
            onCreateTag = onCreateTag,
            onCreateTagGroup = onCreateTagGroup,
        )
    }

    if (allDialog) {
        TagPickerDialog(
            title = "都包含",
            snapshot = snapshot,
            initialSelected = allTags,
            onDismiss = { allDialog = false },
            onSave = {
                onAllTagsChange(it)
                allDialog = false
            },
            onCreateTag = onCreateTag,
            onCreateTagGroup = onCreateTagGroup,
        )
    }

    if (excludedDialog) {
        TagPickerDialog(
            title = "排除",
            snapshot = snapshot,
            initialSelected = excludedTags,
            onDismiss = { excludedDialog = false },
            onSave = {
                onExcludedTagsChange(it)
                excludedDialog = false
            },
            onCreateTag = onCreateTag,
            onCreateTagGroup = onCreateTagGroup,
        )
    }

    if (managementDialog) {
        TagManagementDialog(
            snapshot = snapshot,
            onDismiss = { managementDialog = false },
            onCreateTagGroup = onCreateTagGroup,
            onCreateTag = onCreateTag,
            onRenameTag = onRenameTag,
            onMoveTag = onMoveTag,
            onDeleteTag = onDeleteTag,
            onRenameGroup = onRenameGroup,
            onDeleteGroup = onDeleteGroup,
            onReorderGroups = onReorderGroups,
            onMoveAndReorderTag = onMoveAndReorderTag,
        )
    }
}
