package com.glasssky.privateapp.glassskygallery.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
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

@Composable
fun GalleryApp(viewModel: GalleryViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val detailInfo by viewModel.detailInfo.collectAsState()
    var hasPermission by remember { mutableStateOf(hasMediaPermissions(context)) }
    var pendingCompressedItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val imagesListState = rememberLazyListState()
    val albumsGridState = rememberLazyGridState()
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

    BackHandler(enabled = hasPermission && uiState.route !is Route.Home) {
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
            when (val route = uiState.route) {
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
                    onReorderGroups = viewModel::reorderTagGroups,
                    onMoveAndReorderTag = viewModel::moveAndReorderTag,
                )

                is Route.Album -> AlbumScreen(
                    modifier = Modifier,
                    title = route.title,
                    items = resolveAlbumItems(uiState.snapshot, route),
                    snapshot = uiState.snapshot,
                    sortMode = uiState.sortMode,
                    editable = route.editable,
                    onBack = viewModel::navigateBack,
                    onRefresh = viewModel::refreshApp,
                    onSetSortMode = viewModel::setSortMode,
                    onOpenDetail = viewModel::openDetail,
                    onUpdateColumns = viewModel::updateImageColumns,
                    onReplaceTags = viewModel::saveTags,
                    onAddTags = viewModel::addTags,
                    onRemoveTags = viewModel::removeTags,
                    onImport = viewModel::importMedia,
                    onDeleteItems = viewModel::deleteMedia,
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
                )

                is Route.Detail -> MediaDetailScreen(
                    modifier = Modifier,
                    title = route.title,
                    items = route.items,
                    startIndex = route.startIndex,
                    editable = route.editable,
                    allowImport = route.allowImport,
                    snapshot = uiState.snapshot,
                    detailInfo = detailInfo,
                    onBack = viewModel::navigateBack,
                    onSaveTags = viewModel::saveTags,
                    onImport = { item, tagIds -> viewModel.importMedia(listOf(item), tagIds) },
                    onDeleteItem = { item -> viewModel.deleteMedia(listOf(item)) },
                    onRenameItem = viewModel::renameMedia,
                    onCopyItem = { item, albumName -> viewModel.copyMedia(listOf(item), albumName) },
                    onLoadDetails = viewModel::loadDetails,
                    onCreateTag = viewModel::createTag,
                    onCreateTagGroup = viewModel::createTagGroup,
                )
            }
        }

        if (uiState.isBusy) {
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

        uiState.message?.let { message ->
            FloatingMessage(
                message = message,
                onDismiss = viewModel::consumeMessage,
            )
        }
    }
}

