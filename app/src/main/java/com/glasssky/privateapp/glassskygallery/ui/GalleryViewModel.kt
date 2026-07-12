package com.glasssky.privateapp.glassskygallery.ui

import android.app.PendingIntent
import android.net.Uri
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.glasssky.privateapp.glassskygallery.data.db.TagEntity
import com.glasssky.privateapp.glassskygallery.data.model.AlbumSummary
import com.glasssky.privateapp.glassskygallery.data.model.CategorySummary
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import com.glasssky.privateapp.glassskygallery.data.repo.LibraryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class BottomTab {
    Images,
    Albums,
    Categories,
}

enum class SortMode {
    NewestFirst,
    OldestFirst,
    Name,
}

sealed interface Route {
    data class Home(val tab: BottomTab) : Route
    data class Album(
        val title: String,
        val albumKey: String? = null,
        val categoryKey: String? = null,
        val itemsOverride: List<MediaItem>? = null,
        val editable: Boolean = false,
        val backTab: BottomTab = BottomTab.Albums,
    ) : Route
    data class Detail(
        val items: List<MediaItem>,
        val startIndex: Int,
        val currentIndex: Int,
        val title: String,
        val editable: Boolean,
        val allowImport: Boolean,
        val selectedIds: Set<Long>?,
        val previewBounds: Map<Long, Rect>,
        val backRoute: Route,
    ) : Route
}

data class DetailReturnRequest(
    val mediaId: Long,
    val selectedIds: Set<Long>?,
)

data class GalleryUiState(
    val snapshot: LibrarySnapshot = LibrarySnapshot(),
    val route: Route = Route.Home(BottomTab.Images),
    val anyTags: Set<Long> = emptySet(),
    val allTags: Set<Long> = emptySet(),
    val excludedTags: Set<Long> = emptySet(),
    val categorySearchExpanded: Boolean = false,
    val sortMode: SortMode = SortMode.NewestFirst,
    val isBusy: Boolean = false,
    val busyTitle: String = "",
    val busyCompleted: Int = 0,
    val busyTotal: Int = 0,
    val busyInterruptionPrompt: BusyInterruptionPrompt? = null,
    val deleteAuthorizationRequest: DeleteAuthorizationRequest? = null,
    val detailReturnRequest: DetailReturnRequest? = null,
    val message: String? = null,
)

data class BusyInterruptionPrompt(
    val currentTitle: String,
    val nextTitle: String,
)

data class DeleteAuthorizationRequest(
    val id: Long,
    val pendingIntent: PendingIntent,
)

class GalleryViewModel(
    private val repository: LibraryRepository,
) : ViewModel() {
    private var busyJob: Job? = null
    private var busyOperationId = 0L
    private var deleteAuthorizationId = 0L
    private var pendingDeleteSuccessText = "已删除"
    private var pendingBusyAction: (() -> Unit)? = null
    private val _uiState = MutableStateFlow(GalleryUiState())
    val uiState: StateFlow<GalleryUiState> = _uiState.asStateFlow()

    val detailInfo = MutableStateFlow<Map<String, String>>(emptyMap())

    init {
        viewModelScope.launch {
            repository.snapshot.collect { snapshot ->
                _uiState.update { current -> current.copy(snapshot = snapshot) }
            }
        }
        viewModelScope.launch {
            repository.refresh()
        }
    }

    fun switchTab(tab: BottomTab) {
        _uiState.update { it.copy(route = Route.Home(tab)) }
    }

    fun setCategorySearchExpanded(expanded: Boolean) {
        _uiState.update { it.copy(categorySearchExpanded = expanded) }
    }

    fun openAlbum(album: AlbumSummary) {
        _uiState.update {
            it.copy(
                route = Route.Album(
                    title = album.title,
                    albumKey = album.key,
                    editable = false,
                    backTab = BottomTab.Albums,
                ),
            )
        }
    }

    fun openCategory(category: CategorySummary) {
        _uiState.update {
            it.copy(
                route = Route.Album(
                    title = category.title,
                    categoryKey = category.key,
                    editable = true,
                    backTab = BottomTab.Categories,
                ),
            )
        }
    }

    fun openSearchResults(items: List<MediaItem>, title: String = "查看") {
        _uiState.update {
            it.copy(
                route = Route.Album(
                    title = title,
                    itemsOverride = items,
                    editable = true,
                    backTab = BottomTab.Categories,
                ),
            )
        }
    }

    fun openDetail(
        items: List<MediaItem>,
        index: Int,
        title: String,
        selectedIds: Set<Long>?,
        previewBounds: Map<Long, Rect>,
    ) {
        val currentRoute = _uiState.value.route
        val editable = when (currentRoute) {
            is Route.Home -> currentRoute.tab == BottomTab.Categories
            is Route.Album -> currentRoute.editable
            is Route.Detail -> currentRoute.editable
        }
        val allowImport = when (currentRoute) {
            is Route.Home -> currentRoute.tab == BottomTab.Images
            is Route.Album -> currentRoute.backTab == BottomTab.Albums
            is Route.Detail -> currentRoute.allowImport
        }
        openDetailWithOptions(items, index, title, editable, allowImport, selectedIds, previewBounds)
    }

    fun refreshApp() {
        requestOperationStart("正在刷新相册") {
            launchBusyOperation(
                title = "正在刷新相册",
                successText = "相册已刷新",
                cancellationText = "刷新已取消",
                failureText = "刷新失败",
            ) {
                repository.refresh()
            }
        }
    }

    private fun openDetailWithOptions(
        items: List<MediaItem>,
        index: Int,
        title: String,
        editable: Boolean,
        allowImport: Boolean = false,
        selectedIds: Set<Long>? = null,
        previewBounds: Map<Long, Rect> = emptyMap(),
    ) {
        val currentRoute = _uiState.value.route
        _uiState.update {
            it.copy(
                route = Route.Detail(
                    items = items,
                    startIndex = index,
                    currentIndex = index,
                    title = title,
                    editable = editable,
                    allowImport = allowImport,
                    selectedIds = selectedIds,
                    previewBounds = previewBounds,
                    backRoute = currentRoute,
                ),
            )
        }
    }

    fun navigateBack() {
        val route = _uiState.value.route
        val fallback = when (route) {
            is Route.Detail -> route.backRoute
            is Route.Album -> Route.Home(route.backTab)
            is Route.Home -> route
        }
        val returnRequest = if (route is Route.Detail && route.items.isNotEmpty()) {
            DetailReturnRequest(
                mediaId = route.items[route.currentIndex.coerceIn(route.items.indices)].id,
                selectedIds = route.selectedIds,
            )
        } else {
            null
        }
        _uiState.update { it.copy(route = fallback, detailReturnRequest = returnRequest) }
    }

    fun updateDetailCurrentIndex(index: Int) {
        _uiState.update { state ->
            val route = state.route as? Route.Detail ?: return@update state
            val currentIndex = index.coerceIn(route.items.indices)
            state.copy(
                route = route.copy(currentIndex = currentIndex),
                detailReturnRequest = DetailReturnRequest(
                    mediaId = route.items[currentIndex].id,
                    selectedIds = route.selectedIds,
                ),
            )
        }
    }

    fun updateDetailPreviewBounds(mediaId: Long, bounds: Rect) {
        _uiState.update { state ->
            val route = state.route as? Route.Detail ?: return@update state
            if (route.previewBounds[mediaId] == bounds) {
                state
            } else {
                state.copy(route = route.copy(previewBounds = route.previewBounds + (mediaId to bounds)))
            }
        }
    }

    fun updateDetailSelection(selectedIds: Set<Long>) {
        _uiState.update { state ->
            val route = state.route as? Route.Detail ?: return@update state
            state.copy(route = route.copy(selectedIds = selectedIds))
        }
    }

    fun consumeDetailReturnRequest() {
        _uiState.update { it.copy(detailReturnRequest = null) }
    }

    fun setSearchAny(tags: Set<Long>) {
        _uiState.update { it.copy(anyTags = tags) }
    }

    fun setSearchAll(tags: Set<Long>) {
        _uiState.update { it.copy(allTags = tags) }
    }

    fun setSearchExcluded(tags: Set<Long>) {
        _uiState.update { it.copy(excludedTags = tags) }
    }

    fun setSortMode(mode: SortMode) {
        _uiState.update { it.copy(sortMode = mode) }
    }

    fun updateImageColumns(value: Int) {
        viewModelScope.launch {
            repository.updateImageColumns(value)
        }
    }

    fun importMedia(items: List<MediaItem>, tagIds: Set<Long>) {
        if (items.isEmpty()) return
        progressRepositoryTask(title = "正在导入图片", successText = "已完成导入与分类") { onProgress ->
            repository.importIntoLibrary(items, tagIds, onProgress = onProgress)
        }
    }

    fun importMigrationPackage(uri: Uri?) {
        if (uri == null) return
        progressRepositoryTask(title = "正在导入迁移包", successText = "迁移包已导入") { onProgress ->
            repository.importLibraryPackage(uri, onProgress)
        }
    }

    fun exportMigrationPackage(uri: Uri?) {
        if (uri == null) return
        progressRepositoryTask(title = "正在导出迁移包", successText = "迁移包已导出") { onProgress ->
            repository.exportLibraryPackage(uri, onProgress)
        }
    }

    fun compressMedia(items: List<MediaItem>, uri: Uri?) {
        if (uri == null || items.isEmpty()) return
        progressRepositoryTask(title = "正在导出图片", successText = "压缩包已生成") { onProgress ->
            repository.compressMediaTo7z(items, uri, onProgress)
        }
    }

    fun saveTags(mediaIds: List<Long>, tagIds: Set<Long>) {
        progressRepositoryTask(title = "正在保存分类", successText = "分类已保存") { onProgress ->
            repository.saveTagsForMediaIds(mediaIds, tagIds, onProgress)
        }
    }

    fun addTags(mediaIds: List<Long>, tagIds: Set<Long>) {
        progressRepositoryTask(title = "正在保存分类", successText = "分类已保存") { onProgress ->
            repository.addTagsForMediaIds(mediaIds, tagIds, onProgress)
        }
    }

    fun removeTags(mediaIds: List<Long>, tagIds: Set<Long>) {
        progressRepositoryTask(title = "正在保存分类", successText = "分类已保存") { onProgress ->
            repository.removeTagsForMediaIds(mediaIds, tagIds, onProgress)
        }
    }

    fun createTag(name: String, groupId: Long, onDone: (Result<Long>) -> Unit) {
        viewModelScope.launch {
            val result = repository.createTag(name, groupId)
            if (result.isFailure) {
                _uiState.update { it.copy(message = result.exceptionOrNull()?.message ?: "创建标签失败") }
            }
            onDone(result)
        }
    }

    fun createTagGroup(name: String, onDone: (Result<Long>) -> Unit) {
        viewModelScope.launch {
            val result = repository.createTagGroup(name)
            if (result.isFailure) {
                _uiState.update { it.copy(message = result.exceptionOrNull()?.message ?: "创建标签组失败") }
            }
            onDone(result)
        }
    }

    fun renameTag(tagId: Long, name: String) {
        repositoryTask(successText = "标签已重命名") {
            repository.renameTag(tagId, name)
        }
    }

    fun moveTagToGroup(tagId: Long, groupId: Long) {
        repositoryTask(successText = "标签组已更新") {
            repository.moveTagToGroup(tagId, groupId)
        }
    }

    fun reorderTagGroups(groupIds: List<Long>) {
        repositoryTask(successText = "标签组顺序已更新") {
            repository.reorderTagGroups(groupIds)
        }
    }

    fun moveAndReorderTag(tagId: Long, targetGroupId: Long, orderedTagIds: List<Long>) {
        repositoryTask(successText = "标签顺序已更新") {
            repository.moveAndReorderTag(tagId, targetGroupId, orderedTagIds)
        }
    }

    fun deleteTag(tagId: Long) {
        repositoryTask(successText = "标签已删除") {
            repository.deleteTag(tagId)
        }
    }

    fun renameTagGroup(groupId: Long, name: String) {
        repositoryTask(successText = "标签组已重命名") {
            repository.renameTagGroup(groupId, name)
        }
    }

    fun deleteTagGroup(groupId: Long) {
        repositoryTask(successText = "标签组已删除") {
            repository.deleteTagGroup(groupId)
        }
    }

    fun deleteMedia(items: List<MediaItem>, successText: String = "已删除") {
        if (items.isEmpty()) return
        requestOperationStart("正在删除图片") {
            val deleteRequest = repository.createDeleteRequest(items)
            if (deleteRequest != null) {
                pendingDeleteSuccessText = successText
                _uiState.update {
                    it.copy(
                        deleteAuthorizationRequest = DeleteAuthorizationRequest(
                            id = ++deleteAuthorizationId,
                            pendingIntent = deleteRequest,
                        ),
                    )
                }
            } else {
                launchBusyOperation(title = "正在删除图片", successText = successText) { onProgress ->
                    repository.deleteMedia(items, onProgress)
                }
            }
        }
    }

    fun consumeDeleteAuthorizationRequest() {
        _uiState.update { it.copy(deleteAuthorizationRequest = null) }
    }

    fun completeDeleteAuthorization(granted: Boolean) {
        if (!granted) {
            _uiState.update { it.copy(message = "已取消删除") }
            return
        }
        launchBusyOperation(title = "正在刷新图库", successText = pendingDeleteSuccessText) {
            repository.refresh()
        }
    }

    fun renameMedia(item: MediaItem, newName: String) {
        repositoryTask(successText = "名称已更新") {
            repository.renameMedia(item, newName)
        }
    }

    fun copyMedia(items: List<MediaItem>, targetAlbumName: String) {
        repositoryTask(successText = "已复制到图集") {
            repository.copyMediaToAlbum(items, targetAlbumName)
        }
    }

    fun renameAlbum(items: List<MediaItem>, newAlbumName: String) {
        repositoryTask(successText = "图集已重命名") {
            repository.renameAlbum(items, newAlbumName)
        }
    }

    fun setAlbumCover(albumKey: String, mediaId: Long) {
        repositoryTask(successText = "图集封面已更新") {
            repository.setAlbumCover(albumKey, mediaId)
        }
    }

    fun loadDetails(item: MediaItem) {
        viewModelScope.launch {
            detailInfo.value = repository.readDetails(item)
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    fun cancelBusyOperation() {
        dismissBusyInterruption()
        busyJob?.cancel()
    }

    fun requestOperationStart(title: String, action: () -> Unit) {
        if (busyJob?.isActive == true || _uiState.value.isBusy) {
            pendingBusyAction = action
            _uiState.update {
                it.copy(
                    busyInterruptionPrompt = BusyInterruptionPrompt(
                        currentTitle = it.busyTitle.ifBlank { "当前操作" },
                        nextTitle = title,
                    ),
                )
            }
        } else {
            action()
        }
    }

    fun confirmBusyInterruption() {
        val action = pendingBusyAction ?: return dismissBusyInterruption()
        pendingBusyAction = null
        _uiState.update { it.copy(busyInterruptionPrompt = null) }
        busyJob?.cancel()
        action()
    }

    fun dismissBusyInterruption() {
        pendingBusyAction = null
        _uiState.update { it.copy(busyInterruptionPrompt = null) }
    }

    private fun progressRepositoryTask(
        title: String,
        successText: String,
        block: suspend ((Int, Int) -> Unit) -> Unit,
    ) {
        requestOperationStart(title) {
            launchBusyOperation(title = title, successText = successText) { onProgress ->
                block(onProgress)
            }
        }
    }

    private fun repositoryTask(successText: String, block: suspend () -> Unit) {
        requestOperationStart("正在处理") {
            launchBusyOperation(title = "正在处理", successText = successText) {
                block()
            }
        }
    }

    private fun launchBusyOperation(
        title: String,
        successText: String,
        cancellationText: String = "操作已取消",
        failureText: String = "操作失败",
        block: suspend (onProgress: (Int, Int) -> Unit) -> Unit,
    ) {
        val operationId = ++busyOperationId
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    busyTitle = title,
                    busyCompleted = 0,
                    busyTotal = 0,
                    busyInterruptionPrompt = null,
                )
            }
            val onProgress: (Int, Int) -> Unit = { completed, total ->
                if (busyOperationId == operationId) {
                    _uiState.update {
                        it.copy(
                            busyCompleted = completed.coerceAtLeast(0),
                            busyTotal = total.coerceAtLeast(0),
                        )
                    }
                }
            }
            try {
                block(onProgress)
                if (busyOperationId == operationId) {
                    _uiState.update { it.copy(message = successText) }
                }
            } catch (_: CancellationException) {
                if (busyOperationId == operationId) {
                    _uiState.update { it.copy(message = cancellationText) }
                }
            } catch (error: Throwable) {
                if (busyOperationId == operationId) {
                    _uiState.update { it.copy(message = error.message ?: failureText) }
                }
            } finally {
                if (busyOperationId == operationId) {
                    _uiState.update {
                        it.copy(isBusy = false, busyCompleted = 0, busyTotal = 0)
                    }
                    busyJob = null
                }
            }
        }
        busyJob = job
        job.start()
    }
}
