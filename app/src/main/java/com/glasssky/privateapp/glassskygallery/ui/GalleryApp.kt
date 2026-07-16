package com.glasssky.privateapp.glassskygallery.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import kotlinx.coroutines.delay

//图集转场动画
private const val GALLERY_ROUTE_TRANSITION_DURATION_MS = 150

@Composable
fun GalleryApp(viewModel: GalleryViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val detailInfo by viewModel.detailInfo.collectAsState()
    var hasPermission by remember { mutableStateOf(hasMediaPermissions(context)) }
    var pendingCompressedItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val imagesListState = rememberLazyListState()
    val albumsGridState = rememberLazyGridState()
    val categoriesScrollState = rememberLazyListState()
    val albumGridStates = remember { mutableMapOf<String, LazyGridState>() }
    var imagesInitialPositionApplied by rememberSaveable { mutableStateOf(false) }

    val importMigrationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        viewModel.importMigrationPackage(uri)
    }
    val exportMigrationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        viewModel.exportMigrationPackage(uri)
    }
    val compressSelectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-7z-compressed"),
    ) { uri ->
        viewModel.compressMedia(pendingCompressedItems, uri)
        pendingCompressedItems = emptyList()
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        hasPermission = result.values.all { it }
    }
    val deleteMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.completeDeleteAuthorization(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(uiState.deleteAuthorizationRequest?.id) {
        val request = uiState.deleteAuthorizationRequest ?: return@LaunchedEffect
        deleteMediaLauncher.launch(
            IntentSenderRequest.Builder(request.pendingIntent.intentSender).build(),
        )
        viewModel.consumeDeleteAuthorizationRequest()
    }

    LaunchedEffect(uiState.message) {
        if (uiState.message != null) {
            delay(1800)
            viewModel.consumeMessage()
        }
    }

    BackHandler(enabled = hasPermission && uiState.route !is Route.Home && uiState.route !is Route.Detail) {
        viewModel.navigateBack()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
    ) { _ ->
        if (!hasPermission) {
            PermissionScreen(
                modifier = Modifier.fillMaxSize(),
                onGrant = { permissionLauncher.launch(requiredMediaPermissions()) },
            )
        } else {
            val detailRoute = uiState.route as? Route.Detail
            val backgroundRoute = detailRoute?.backRoute ?: uiState.route
            Box(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = backgroundRoute,
                transitionSpec = {
                    val initialAlbum = initialState as? Route.Album
                    val targetAlbum = targetState as? Route.Album
                    when {
                        initialState is Route.Home && targetState is Route.Album -> {
                            slideInHorizontally(
                                animationSpec = tween(GALLERY_ROUTE_TRANSITION_DURATION_MS),
                                initialOffsetX = { width -> width },
                            ) togetherWith slideOutHorizontally(
                                animationSpec = tween(GALLERY_ROUTE_TRANSITION_DURATION_MS),
                                targetOffsetX = { width -> -width },
                            )
                        }

                        initialState is Route.Album && targetState is Route.Home -> {
                            slideInHorizontally(
                                animationSpec = tween(GALLERY_ROUTE_TRANSITION_DURATION_MS),
                                initialOffsetX = { width -> -width },
                            ) togetherWith slideOutHorizontally(
                                animationSpec = tween(GALLERY_ROUTE_TRANSITION_DURATION_MS),
                                targetOffsetX = { width -> width },
                            )
                        }

                        initialAlbum != null && targetAlbum != null &&
                            !initialAlbum.isFilenameSearch && targetAlbum.isFilenameSearch -> {
                            slideInHorizontally(
                                animationSpec = tween(GALLERY_ROUTE_TRANSITION_DURATION_MS),
                                initialOffsetX = { width -> width },
                            ) togetherWith slideOutHorizontally(
                                animationSpec = tween(GALLERY_ROUTE_TRANSITION_DURATION_MS),
                                targetOffsetX = { width -> -width },
                            )
                        }

                        initialAlbum != null && targetAlbum != null &&
                            initialAlbum.isFilenameSearch && !targetAlbum.isFilenameSearch -> {
                            slideInHorizontally(
                                animationSpec = tween(GALLERY_ROUTE_TRANSITION_DURATION_MS),
                                initialOffsetX = { width -> -width },
                            ) togetherWith slideOutHorizontally(
                                animationSpec = tween(GALLERY_ROUTE_TRANSITION_DURATION_MS),
                                targetOffsetX = { width -> width },
                            )
                        }

                        else -> EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                contentKey = { route ->
                    when (route) {
                        is Route.Home -> "home"
                        is Route.Album -> listOf(
                            "album",
                            route.albumKey.orEmpty(),
                            route.categoryKey.orEmpty(),
                            route.title,
                            route.isFilenameSearch.toString(),
                        ).joinToString("|")
                        is Route.Detail -> "detail"
                    }
                },
                label = "gallery-route-transition",
            ) { route ->
            when (route) {
                is Route.Home -> HomeScreen(
                    modifier = Modifier,
                    uiState = uiState,
                    currentTab = route.tab,
                    onSwitchTab = viewModel::switchTab,
                    onOpenAlbum = viewModel::openAlbum,
                    onOpenCategory = viewModel::openCategory,
                    onOpenSearchResults = viewModel::openSearchResults,
                    onOpenDetail = viewModel::openDetail,
                    onImport = viewModel::importMedia,
                    onCompress = { items ->
                        viewModel.requestOperationStart("正在导出图片") {
                            pendingCompressedItems = items
                            compressSelectionLauncher.launch(default7zName("所选原图"))
                        }
                    },
                    onRefresh = viewModel::refreshApp,
                    onImportMigration = {
                        viewModel.requestOperationStart("正在导入迁移包") {
                            importMigrationLauncher.launch(arrayOf("application/zip", "*/*"))
                        }
                    },
                    onExportMigration = {
                        viewModel.requestOperationStart("正在导出迁移包") {
                            exportMigrationLauncher.launch(defaultZipName("璃空相册迁移"))
                        }
                    },
                    onUpdateColumns = viewModel::updateImageColumns,
                    onSearchAnyChange = viewModel::setSearchAny,
                    onSearchAllChange = viewModel::setSearchAll,
                    onSearchExcludedChange = viewModel::setSearchExcluded,
                    onCategorySearchExpandedChange = viewModel::setCategorySearchExpanded,
                    onReplaceTags = viewModel::saveTags,
                    onAddTags = viewModel::addTags,
                    onRemoveTags = viewModel::removeTags,
                    onCreateTag = viewModel::createTag,
                    onCreateTagGroup = viewModel::createTagGroup,
                    onRenameTag = viewModel::renameTag,
                    onMoveTag = viewModel::moveTagToGroup,
                    onDeleteTag = viewModel::deleteTag,
                    onRenameGroup = viewModel::renameTagGroup,
                    onDeleteGroup = viewModel::deleteTagGroup,
                    imagesListState = imagesListState,
                    albumsGridState = albumsGridState,
                    imagesInitialPositionApplied = imagesInitialPositionApplied,
                    onImagesInitialPositionApplied = { imagesInitialPositionApplied = true },
                    detailReturnRequest = uiState.detailReturnRequest,
                    onDetailReturnHandled = viewModel::consumeDetailReturnRequest,
                    onPreviewBoundsChanged = viewModel::updateDetailPreviewBounds,
                    onReorderGroups = viewModel::reorderTagGroups,
                    onMoveAndReorderTag = viewModel::moveAndReorderTag,
                    categoriesScrollState = categoriesScrollState,
                    selectionIdsOverride = detailRoute?.selectedIds,
                    detailPreviewFocusId = detailRoute?.items?.getOrNull(detailRoute.currentIndex)?.id,
                )

                is Route.Album -> {
                    val albumItems = remember(uiState.snapshot, route) {
                        resolveAlbumItems(uiState.snapshot, route)
                    }
                    val stateKey = listOf(
                        route.albumKey.orEmpty(),
                        route.categoryKey.orEmpty(),
                        route.title,
                        route.isFilenameSearch.toString(),
                        uiState.sortPreference.field.name,
                        uiState.sortPreference.direction.name,
                    ).joinToString("|")
                    val initialItem = if (albumItems.isEmpty()) 0 else {
                        ((albumItems.lastIndex / uiState.snapshot.imageGridColumns) *
                            uiState.snapshot.imageGridColumns)
                    }
                    val albumGridState = albumGridStates.getOrPut(stateKey) {
                        LazyGridState(firstVisibleItemIndex = initialItem)
                    }
                    AlbumScreen(
                        modifier = Modifier,
                        title = route.title,
                        items = albumItems,
                        snapshot = uiState.snapshot,
                        sortPreference = uiState.sortPreference,
                        editable = route.editable,
                        searchMode = route.isFilenameSearch,
                        allowDeduplication = route.albumKey == null,
                        gridState = albumGridState,
                        onBack = viewModel::navigateBack,
                        onRefresh = viewModel::refreshApp,
                        onSearch = viewModel::openFilenameSearch,
                        onDeduplicate = viewModel::deduplicateAlbum,
                        onSetSortField = viewModel::setSortField,
                        onOpenDetail = viewModel::openDetail,
                        onUpdateColumns = viewModel::updateImageColumns,
                        onReplaceTags = viewModel::saveTags,
                        onAddTags = viewModel::addTags,
                        onRemoveTags = viewModel::removeTags,
                        onImport = viewModel::importMedia,
                        onDeleteItems = { items, successText, onCompleted ->
                            viewModel.deleteMedia(
                                items = items,
                                successText = successText,
                                onCompleted = onCompleted,
                            )
                        },
                        onRenameAlbum = viewModel::renameAlbum,
                        onCopyItems = viewModel::copyMedia,
                        onCompressItems = { items ->
                            viewModel.requestOperationStart("正在导出图片") {
                                pendingCompressedItems = items
                                compressSelectionLauncher.launch(default7zName("所选原图"))
                            }
                        },
                        onSetAlbumCover = viewModel::setAlbumCover,
                        onCreateTag = viewModel::createTag,
                        onCreateTagGroup = viewModel::createTagGroup,
                        detailReturnRequest = uiState.detailReturnRequest,
                        onDetailReturnHandled = viewModel::consumeDetailReturnRequest,
                        onPreviewBoundsChanged = viewModel::updateDetailPreviewBounds,
                        selectionIdsOverride = detailRoute?.selectedIds,
                        detailPreviewFocusId = detailRoute?.items?.getOrNull(detailRoute.currentIndex)?.id,
                    )
                }

                is Route.Detail -> Box(modifier = Modifier.fillMaxSize()) {
                    when (val previewRoute = route.backRoute) {
                        is Route.Home -> HomeScreen(
                            modifier = Modifier.fillMaxSize(),
                            uiState = uiState,
                            currentTab = previewRoute.tab,
                            onSwitchTab = viewModel::switchTab,
                            onOpenAlbum = viewModel::openAlbum,
                            onOpenCategory = viewModel::openCategory,
                            onOpenSearchResults = viewModel::openSearchResults,
                            onOpenDetail = viewModel::openDetail,
                            onImport = viewModel::importMedia,
                            onCompress = { items ->
                                viewModel.requestOperationStart("正在导出图片") {
                                    pendingCompressedItems = items
                                    compressSelectionLauncher.launch(default7zName("所选原图"))
                                }
                            },
                            onRefresh = viewModel::refreshApp,
                            onImportMigration = {},
                            onExportMigration = {},
                            onUpdateColumns = viewModel::updateImageColumns,
                            onSearchAnyChange = viewModel::setSearchAny,
                            onSearchAllChange = viewModel::setSearchAll,
                            onSearchExcludedChange = viewModel::setSearchExcluded,
                            onCategorySearchExpandedChange = viewModel::setCategorySearchExpanded,
                            onReplaceTags = viewModel::saveTags,
                            onAddTags = viewModel::addTags,
                            onRemoveTags = viewModel::removeTags,
                            onCreateTag = viewModel::createTag,
                            onCreateTagGroup = viewModel::createTagGroup,
                            onRenameTag = viewModel::renameTag,
                            onMoveTag = viewModel::moveTagToGroup,
                            onDeleteTag = viewModel::deleteTag,
                            onRenameGroup = viewModel::renameTagGroup,
                            onDeleteGroup = viewModel::deleteTagGroup,
                            imagesListState = imagesListState,
                            albumsGridState = albumsGridState,
                            imagesInitialPositionApplied = imagesInitialPositionApplied,
                            onImagesInitialPositionApplied = { imagesInitialPositionApplied = true },
                            detailReturnRequest = null,
                            onDetailReturnHandled = viewModel::consumeDetailReturnRequest,
                            onPreviewBoundsChanged = viewModel::updateDetailPreviewBounds,
                            onReorderGroups = viewModel::reorderTagGroups,
                            onMoveAndReorderTag = viewModel::moveAndReorderTag,
                            categoriesScrollState = categoriesScrollState,
                            selectionIdsOverride = route.selectedIds,
                            detailPreviewFocusId = route.items.getOrNull(route.currentIndex)?.id,
                        )

                        is Route.Album -> {
                            val albumItems = remember(uiState.snapshot, previewRoute) {
                                resolveAlbumItems(uiState.snapshot, previewRoute)
                            }
                            val stateKey = listOf(
                                previewRoute.albumKey.orEmpty(),
                                previewRoute.categoryKey.orEmpty(),
                                previewRoute.title,
                                previewRoute.isFilenameSearch.toString(),
                                uiState.sortPreference.field.name,
                                uiState.sortPreference.direction.name,
                            ).joinToString("|")
                            val initialItem = if (albumItems.isEmpty()) 0 else {
                                ((albumItems.lastIndex / uiState.snapshot.imageGridColumns) *
                                    uiState.snapshot.imageGridColumns)
                            }
                            val albumGridState = albumGridStates.getOrPut(stateKey) {
                                LazyGridState(firstVisibleItemIndex = initialItem)
                            }
                            AlbumScreen(
                                modifier = Modifier.fillMaxSize(),
                                title = previewRoute.title,
                                items = albumItems,
                                snapshot = uiState.snapshot,
                                sortPreference = uiState.sortPreference,
                                editable = previewRoute.editable,
                                searchMode = previewRoute.isFilenameSearch,
                                allowDeduplication = previewRoute.albumKey == null,
                                gridState = albumGridState,
                                onBack = {},
                                onRefresh = viewModel::refreshApp,
                                onSearch = {},
                                onDeduplicate = viewModel::deduplicateAlbum,
                                onSetSortField = viewModel::setSortField,
                                onOpenDetail = viewModel::openDetail,
                                onUpdateColumns = viewModel::updateImageColumns,
                                onReplaceTags = viewModel::saveTags,
                                onAddTags = viewModel::addTags,
                                onRemoveTags = viewModel::removeTags,
                                onImport = viewModel::importMedia,
                                onDeleteItems = { items, successText, onCompleted ->
                                    viewModel.deleteMedia(
                                        items = items,
                                        successText = successText,
                                        onCompleted = onCompleted,
                                    )
                                },
                                onRenameAlbum = viewModel::renameAlbum,
                                onCopyItems = viewModel::copyMedia,
                                onCompressItems = {},
                                onSetAlbumCover = viewModel::setAlbumCover,
                                onCreateTag = viewModel::createTag,
                                onCreateTagGroup = viewModel::createTagGroup,
                                detailReturnRequest = null,
                                onDetailReturnHandled = viewModel::consumeDetailReturnRequest,
                                onPreviewBoundsChanged = viewModel::updateDetailPreviewBounds,
                                selectionIdsOverride = route.selectedIds,
                                detailPreviewFocusId = route.items.getOrNull(route.currentIndex)?.id,
                            )
                        }

                        is Route.Detail -> Unit
                    }
                    MediaDetailScreen(
                    modifier = Modifier.fillMaxSize(),
                    items = route.items,
                    startIndex = route.startIndex,
                    editable = route.editable,
                    allowImport = route.allowImport,
                    selectionIds = route.selectedIds,
                    previewBounds = route.previewBounds,
                    snapshot = uiState.snapshot,
                    detailInfo = detailInfo,
                    onBack = viewModel::navigateBack,
                    onSaveTags = { mediaIds, tagIds ->
                        viewModel.saveTags(mediaIds, tagIds, showProgress = false)
                    },
                    onImport = { item, tagIds ->
                        viewModel.importMedia(listOf(item), tagIds, showProgress = false)
                    },
                    onDeleteItem = { item, onCompleted ->
                        viewModel.enqueueDetailDelete(
                            item = item,
                            onCompleted = onCompleted,
                        )
                    },
                    onDeleteCommitted = viewModel::commitDetailDeletion,
                    onRenameItem = { item, newName ->
                        viewModel.renameMedia(item, newName, showProgress = false)
                    },
                    onCopyItem = { item, albumName, mode ->
                        viewModel.copyMedia(listOf(item), albumName, mode)
                    },
                    onLoadDetails = viewModel::loadDetails,
                    onCreateTag = viewModel::createTag,
                    onCreateTagGroup = viewModel::createTagGroup,
                    onCurrentIndexChange = viewModel::updateDetailCurrentIndex,
                    onSelectionIdsChange = viewModel::updateDetailSelection,
                )
                }
            }
            detailRoute?.let { activeDetailRoute ->
                MediaDetailScreen(
                    modifier = Modifier.fillMaxSize(),
                    items = activeDetailRoute.items,
                    startIndex = activeDetailRoute.startIndex,
                    editable = activeDetailRoute.editable,
                    allowImport = activeDetailRoute.allowImport,
                    selectionIds = activeDetailRoute.selectedIds,
                    previewBounds = activeDetailRoute.previewBounds,
                    snapshot = uiState.snapshot,
                    detailInfo = detailInfo,
                    onBack = viewModel::navigateBack,
                    onSaveTags = { mediaIds, tagIds ->
                        viewModel.saveTags(mediaIds, tagIds, showProgress = false)
                    },
                    onImport = { item, tagIds ->
                        viewModel.importMedia(listOf(item), tagIds, showProgress = false)
                    },
                    onDeleteItem = { item, onCompleted ->
                        viewModel.enqueueDetailDelete(
                            item = item,
                            onCompleted = onCompleted,
                        )
                    },
                    onDeleteCommitted = viewModel::commitDetailDeletion,
                    onRenameItem = { item, newName ->
                        viewModel.renameMedia(item, newName, showProgress = false)
                    },
                    onCopyItem = { item, albumName, mode ->
                        viewModel.copyMedia(listOf(item), albumName, mode)
                    },
                    onLoadDetails = viewModel::loadDetails,
                    onCreateTag = viewModel::createTag,
                    onCreateTagGroup = viewModel::createTagGroup,
                    onCurrentIndexChange = viewModel::updateDetailCurrentIndex,
                    onSelectionIdsChange = viewModel::updateDetailSelection,
                )
            }
            }
            }
        }

        if (uiState.isBusy && uiState.busyOverlayVisible) {
            BusyOverlay(
                title = uiState.busyTitle,
                completed = uiState.busyCompleted,
                total = uiState.busyTotal,
                onCancel = viewModel::cancelBusyOperation,
            )
        }

        uiState.busyInterruptionPrompt?.let { prompt ->
            ConfirmDialog(
                title = "中断当前操作？",
                body = "${prompt.currentTitle}尚未完成。继续将中断当前操作，并开始${prompt.nextTitle}。",
                confirmText = "中断并继续",
                onDismiss = viewModel::dismissBusyInterruption,
                onConfirm = viewModel::confirmBusyInterruption,
            )
        }

        uiState.refreshDeduplicationPrompt?.let { prompt ->
            ConfirmDialog(
                title = "删除重复图片？",
                body = "发现${prompt.groupCount}组重复图片，去重后将删除${prompt.duplicateCount}个重复文件，并把标签合并到保留图片。",
                confirmText = "合并并删除",
                onDismiss = viewModel::dismissRefreshDeduplication,
                onConfirm = viewModel::confirmRefreshDeduplication,
            )
        }

        uiState.message?.let { message ->
            FloatingMessage(
                message = message,
                onDismiss = viewModel::consumeMessage,
            )
        }
    }
}
