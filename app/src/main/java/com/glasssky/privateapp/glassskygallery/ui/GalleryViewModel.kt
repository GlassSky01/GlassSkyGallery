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
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortDirection
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortField
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortPreference
import com.glasssky.privateapp.glassskygallery.data.repo.MediaDeduplicationPlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.ArrayDeque

enum class BottomTab {
    Images,
    Albums,
    Categories,
}

enum class MediaCopyMode {
    Shallow,
    Deep,
}

data class TagSearchCriteria(
    val anyTags: Set<Long>,
    val allTags: Set<Long>,
    val excludedTags: Set<Long>,
)

data class DetailPreviewAnchors(
    val currentLegalMediaId: Long? = null,
    val leftLegalMediaId: Long? = null,
    val rightLegalMediaId: Long? = null,
    val liveAnchorMediaId: Long? = null,
)

sealed interface Route {
    data class Home(val tab: BottomTab) : Route
    data class Album(
        val title: String,
        val albumKey: String? = null,
        val categoryKey: String? = null,
        val searchCriteria: TagSearchCriteria? = null,
        val itemsOverride: List<MediaItem>? = null,
        val editable: Boolean = false,
        val backTab: BottomTab = BottomTab.Albums,
        val isFilenameSearch: Boolean = false,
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
        val liveBackRoute: Route,
        val previewAnchors: DetailPreviewAnchors,
        val previewRemovalAnimationMediaIds: Set<Long> = emptySet(),
    ) : Route
}

data class DetailReturnRequest(
    val selectedIds: Set<Long>?,
    val returnRoute: Route,
    val targetRoute: Route,
    val focusMediaId: Long?,
    val liveAnchorMediaId: Long?,
    val animatedRemovalIds: Set<Long>,
)

data class GalleryUiState(
    val snapshot: LibrarySnapshot = LibrarySnapshot(),
    val route: Route = Route.Home(BottomTab.Images),
    val anyTags: Set<Long> = emptySet(),
    val allTags: Set<Long> = emptySet(),
    val excludedTags: Set<Long> = emptySet(),
    val categorySearchExpanded: Boolean = false,
    val sortPreference: MediaSortPreference = MediaSortPreference(),
    val isBusy: Boolean = false,
    val busyOverlayVisible: Boolean = true,
    val busyTitle: String = "",
    val busyCompleted: Int = 0,
    val busyTotal: Int = 0,
    val busyInterruptionPrompt: BusyInterruptionPrompt? = null,
    val refreshDeduplicationPrompt: RefreshDeduplicationPrompt? = null,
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

data class RefreshDeduplicationPrompt(
    val duplicateCount: Int,
    val groupCount: Int,
)

data class DetailInfoState(
    val mediaId: Long? = null,
    val values: Map<String, String> = emptyMap(),
)

private data class DetailDeleteTask(
    val item: MediaItem,
    val successText: String,
    val onCompleted: (Boolean) -> Unit,
)

class GalleryViewModel(
    private val repository: LibraryRepository,
) : ViewModel() {
    private var busyJob: Job? = null
    private var busyOperationId = 0L
    private var deleteAuthorizationId = 0L
    private var pendingDeleteSuccessText = "已删除"
    private var pendingDeleteShowProgress = true
    private var pendingDeleteCompletion: (Boolean) -> Unit = {}
    private var pendingDeleteItems: List<MediaItem> = emptyList()
    private val detailDeleteQueue = ArrayDeque<DetailDeleteTask>()
    private var detailDeleteQueueJob: Job? = null
    private var pendingDetailDeleteAuthorization: CompletableDeferred<Boolean>? = null
    private var pendingRefreshDeduplicationPlan: MediaDeduplicationPlan? = null
    private var pendingRefreshDeduplicationAuthorization: MediaDeduplicationPlan? = null
    private var pendingBusyAction: (() -> Unit)? = null
    private var pendingSnapshot: LibrarySnapshot? = null
    private val _uiState = MutableStateFlow(GalleryUiState())
    val uiState: StateFlow<GalleryUiState> = _uiState.asStateFlow()

    val detailInfo = MutableStateFlow(DetailInfoState())

    init {
        viewModelScope.launch {
            repository.snapshot.collect { snapshot ->
                if (_uiState.value.isBusy) {
                    pendingSnapshot = snapshot
                } else {
                    _uiState.update { current -> current.copy(snapshot = snapshot) }
                }
            }
        }
        viewModelScope.launch {
            repository.mediaSortPreference.collect { preference ->
                _uiState.update { state -> state.copy(sortPreference = preference) }
            }
        }
        viewModelScope.launch {
            repository.refresh()
        }
    }

    fun switchTab(tab: BottomTab) {
        _uiState.update {
            it.copy(route = Route.Home(tab), detailReturnRequest = null)
        }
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
                detailReturnRequest = null,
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
                detailReturnRequest = null,
            )
        }
    }

    fun openSearchResults(title: String = "查看") {
        _uiState.update { state ->
            state.copy(
                route = Route.Album(
                    title = title,
                    searchCriteria = TagSearchCriteria(
                        anyTags = state.anyTags,
                        allTags = state.allTags,
                        excludedTags = state.excludedTags,
                    ),
                    editable = true,
                    backTab = BottomTab.Categories,
                ),
                detailReturnRequest = null,
            )
        }
    }

    fun openFilenameSearch() {
        _uiState.update { state ->
            val route = state.route as? Route.Album ?: return@update state
            state.copy(
                route = route.copy(isFilenameSearch = true),
                detailReturnRequest = null,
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

    fun deduplicateAlbum(items: List<MediaItem>) {
        if (items.size < 2) {
            _uiState.update { it.copy(message = "未发现重复图片") }
            return
        }
        requestOperationStart("正在检查重复图片") {
            var plan = MediaDeduplicationPlan()
            launchBusyOperation(
                title = "正在检查重复图片",
                successText = "未发现重复图片",
                cancellationText = "去重检查已取消",
                failureText = "去重检查失败",
                onResult = { succeeded ->
                    if (succeeded && plan.duplicateItems.isNotEmpty()) {
                        pendingRefreshDeduplicationPlan = plan
                        _uiState.update { state ->
                            state.copy(
                                refreshDeduplicationPrompt = RefreshDeduplicationPrompt(
                                    duplicateCount = plan.duplicateItems.size,
                                    groupCount = plan.groups.size,
                                ),
                                message = null,
                            )
                        }
                    }
                },
            ) {
                plan = repository.findDuplicateMedia(items)
            }
        }
    }

    fun dismissRefreshDeduplication() {
        pendingRefreshDeduplicationPlan = null
        _uiState.update {
            it.copy(refreshDeduplicationPrompt = null, message = "已取消去重")
        }
    }

    fun confirmRefreshDeduplication() {
        val plan = pendingRefreshDeduplicationPlan ?: return dismissRefreshDeduplication()
        pendingRefreshDeduplicationPlan = null
        _uiState.update { it.copy(refreshDeduplicationPrompt = null) }
        requestOperationStart("正在合并重复图片") {
            val deleteRequest = repository.createDeleteRequest(plan.duplicateItems)
            if (deleteRequest != null) {
                pendingRefreshDeduplicationAuthorization = plan
                _uiState.update { state ->
                    state.copy(
                        deleteAuthorizationRequest = DeleteAuthorizationRequest(
                            id = ++deleteAuthorizationId,
                            pendingIntent = deleteRequest,
                        ),
                    )
                }
            } else {
                launchBusyOperation(
                    title = "正在合并重复图片",
                    successText = "重复图片已合并",
                    failureText = "去重失败",
                ) { onProgress ->
                    repository.applyDuplicateMediaPlan(
                        plan = plan,
                        filesAlreadyDeleted = false,
                        onProgress = onProgress,
                    )
                }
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
        _uiState.update { state ->
            val sourceRoute = state.route
            val frozenBackRoute = when (sourceRoute) {
                is Route.Album -> sourceRoute.copy(itemsOverride = items)
                else -> sourceRoute
            }
            val liveBackRoute = when (sourceRoute) {
                is Route.Album -> sourceRoute.copy(itemsOverride = null)
                else -> sourceRoute
            }
            val detailRoute = Route.Detail(
                items = items,
                startIndex = index,
                currentIndex = index,
                title = title,
                editable = editable,
                allowImport = allowImport,
                selectedIds = selectedIds,
                previewBounds = previewBounds,
                backRoute = frozenBackRoute,
                liveBackRoute = liveBackRoute,
                previewAnchors = DetailPreviewAnchors(),
            ).withUpdatedPreviewAnchors(state.snapshot, state.sortPreference)
            state.copy(route = detailRoute, detailReturnRequest = null)
        }
    }

    fun navigateBack() {
        _uiState.update { state ->
            when (val route = state.route) {
                is Route.Detail -> {
                    val refreshedRoute = route.withUpdatedPreviewAnchors(state.snapshot, state.sortPreference)
                    state.copy(
                        route = refreshedRoute.backRoute,
                        detailReturnRequest = buildDetailReturnRequest(
                            refreshedRoute,
                            state.snapshot,
                            state.sortPreference,
                        ),
                    )
                }

                is Route.Album -> state.copy(
                    route = if (route.isFilenameSearch) {
                        route.copy(isFilenameSearch = false)
                    } else {
                        Route.Home(route.backTab)
                    },
                    detailReturnRequest = null,
                )

                is Route.Home -> state
            }
        }
    }

    fun updateDetailCurrentIndex(index: Int) {
        _uiState.update { state ->
            val route = state.route as? Route.Detail ?: return@update state
            if (route.items.isEmpty()) return@update state
            val updatedRoute = route.copy(
                currentIndex = index.coerceIn(route.items.indices),
            ).withUpdatedPreviewAnchors(state.snapshot, state.sortPreference)
            state.copy(route = updatedRoute)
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

    fun commitDetailDeletion(mediaId: Long, replacementMediaId: Long?) {
        _uiState.update { state ->
            val route = state.route as? Route.Detail ?: return@update state
            val remainingItems = route.items.filterNot { it.id == mediaId }
            val updatedBackRoute = route.backRoute.withoutPreviewMedia(mediaId)
            val updatedLiveBackRoute = route.liveBackRoute.withoutPreviewMedia(mediaId)
            val updatedSelectedIds = route.selectedIds?.minus(mediaId)
            val replacementIndex = if (remainingItems.isEmpty()) {
                0
            } else {
                remainingItems.indexOfFirst { it.id == replacementMediaId }
                    .takeIf { it >= 0 }
                    ?: route.currentIndex.coerceIn(remainingItems.indices)
            }
            val updatedRoute = route.copy(
                items = remainingItems,
                startIndex = replacementIndex,
                currentIndex = replacementIndex,
                selectedIds = updatedSelectedIds,
                backRoute = updatedBackRoute,
                liveBackRoute = updatedLiveBackRoute,
            ).withUpdatedPreviewAnchors(state.snapshot, state.sortPreference)
            state.copy(route = updatedRoute, detailReturnRequest = null)
        }
    }

    fun consumeDetailReturnRequest() {
        _uiState.update { state ->
            val request = state.detailReturnRequest ?: return@update state
            if (state.route != request.returnRoute) {
                state.copy(detailReturnRequest = null)
            } else {
                state.copy(route = request.targetRoute, detailReturnRequest = null)
            }
        }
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

    fun setSortField(field: MediaSortField) {
        val current = _uiState.value.sortPreference
        val updated = if (current.field == field) {
            current.copy(
                direction = if (current.direction == MediaSortDirection.Descending) {
                    MediaSortDirection.Ascending
                } else {
                    MediaSortDirection.Descending
                },
            )
        } else {
            MediaSortPreference(field = field, direction = MediaSortDirection.Descending)
        }
        _uiState.update { it.copy(sortPreference = updated) }
        viewModelScope.launch { repository.updateMediaSortPreference(updated) }
    }

    fun updateImageColumns(value: Int) {
        viewModelScope.launch {
            repository.updateImageColumns(value)
        }
    }

    fun importMedia(items: List<MediaItem>, tagIds: Set<Long>, showProgress: Boolean = true) {
        if (items.isEmpty()) return
        progressRepositoryTask(
            title = "正在导入图片",
            successText = "已完成导入与分类",
            showProgress = showProgress,
        ) { onProgress ->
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

    fun saveTags(
        mediaIds: List<Long>,
        tagIds: Set<Long>,
        showProgress: Boolean = true,
    ) {
        _uiState.update { state ->
            val route = state.route as? Route.Detail ?: return@update state
            val updatedSnapshot = state.snapshot.withUpdatedMediaTags(mediaIds) { tagIds }
            val liveIdsBefore = previewItemsForRoute(
                state.snapshot,
                route.liveBackRoute,
                state.sortPreference,
            ).mapTo(hashSetOf()) { it.id }
            val liveIdsAfter = previewItemsForRoute(
                updatedSnapshot,
                route.liveBackRoute,
                state.sortPreference,
            ).mapTo(hashSetOf()) { it.id }
            val newlyIllegalIds = mediaIds.toSet().intersect(liveIdsBefore) - liveIdsAfter
            if (newlyIllegalIds.isEmpty()) {
                state
            } else {
                state.copy(
                    route = route.copy(
                        previewRemovalAnimationMediaIds =
                            route.previewRemovalAnimationMediaIds + newlyIllegalIds,
                    ),
                )
            }
        }
        progressRepositoryTask(
            title = "正在保存分类",
            successText = "分类已保存",
            showProgress = showProgress,
            optimisticSnapshot = { snapshot ->
                snapshot.withUpdatedMediaTags(mediaIds) { tagIds }
            },
        ) { onProgress ->
            repository.saveTagsForMediaIds(mediaIds, tagIds, onProgress)
        }
    }

    fun addTags(mediaIds: List<Long>, tagIds: Set<Long>) {
        progressRepositoryTask(
            title = "正在保存分类",
            successText = "分类已保存",
            optimisticSnapshot = { snapshot ->
                snapshot.withUpdatedMediaTags(mediaIds) { current -> current + tagIds }
            },
        ) { onProgress ->
            repository.addTagsForMediaIds(mediaIds, tagIds, onProgress)
        }
    }

    fun removeTags(mediaIds: List<Long>, tagIds: Set<Long>) {
        progressRepositoryTask(
            title = "正在保存分类",
            successText = "分类已保存",
            optimisticSnapshot = { snapshot ->
                snapshot.withUpdatedMediaTags(mediaIds) { current -> current - tagIds }
            },
        ) { onProgress ->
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

    fun deleteMedia(
        items: List<MediaItem>,
        successText: String = "已删除",
        showProgress: Boolean = true,
        onCompleted: (Boolean) -> Unit = {},
    ) {
        if (items.isEmpty()) return
        requestOperationStart("正在删除图片") {
            val deleteRequest = repository.createDeleteRequest(items)
            if (deleteRequest != null) {
                pendingDeleteSuccessText = successText
                pendingDeleteShowProgress = showProgress
                pendingDeleteCompletion = onCompleted
                pendingDeleteItems = items
                _uiState.update {
                    it.copy(
                        deleteAuthorizationRequest = DeleteAuthorizationRequest(
                            id = ++deleteAuthorizationId,
                            pendingIntent = deleteRequest,
                        ),
                    )
                }
            } else {
                val deletedIds = items.mapTo(hashSetOf()) { it.id }
                _uiState.update { state ->
                    state.copy(snapshot = state.snapshot.withoutMediaIds(deletedIds))
                }
                onCompleted(true)
                launchBusyOperation(
                    title = "正在删除图片",
                    successText = successText,
                    showOverlay = showProgress,
                    onResult = { succeeded ->
                        if (!succeeded) {
                            viewModelScope.launch { repository.refresh() }
                        }
                    },
                ) { onProgress ->
                    repository.deleteMedia(items, onProgress)
                }
            }
        }
    }

    fun enqueueDetailDelete(
        item: MediaItem,
        successText: String = "已删除",
        onCompleted: (Boolean) -> Unit = {},
    ) {
        detailDeleteQueue.addLast(
            DetailDeleteTask(
                item = item,
                successText = successText,
                onCompleted = onCompleted,
            ),
        )
        if (detailDeleteQueueJob?.isActive == true) return
        detailDeleteQueueJob = viewModelScope.launch {
            while (detailDeleteQueue.isNotEmpty()) {
                processDetailDelete(detailDeleteQueue.removeFirst())
            }
            detailDeleteQueueJob = null
        }
    }

    fun consumeDeleteAuthorizationRequest() {
        _uiState.update { it.copy(deleteAuthorizationRequest = null) }
    }

    fun completeDeleteAuthorization(granted: Boolean) {
        pendingRefreshDeduplicationAuthorization?.let { plan ->
            pendingRefreshDeduplicationAuthorization = null
            if (!granted) {
                _uiState.update { it.copy(message = "已取消去重") }
                return
            }
            launchBusyOperation(
                title = "正在合并重复图片",
                successText = "重复图片已合并",
                failureText = "去重失败",
            ) { onProgress ->
                repository.applyDuplicateMediaPlan(
                    plan = plan,
                    filesAlreadyDeleted = true,
                    onProgress = onProgress,
                )
            }
            return
        }
        pendingDetailDeleteAuthorization?.let { authorization ->
            if (!authorization.isCompleted) authorization.complete(granted)
            return
        }
        val onCompleted = pendingDeleteCompletion
        val showProgress = pendingDeleteShowProgress
        val successText = pendingDeleteSuccessText
        val items = pendingDeleteItems
        pendingDeleteCompletion = {}
        pendingDeleteShowProgress = true
        pendingDeleteItems = emptyList()
        if (!granted) {
            onCompleted(false)
            return
        }
        val deletedIds = items.mapTo(hashSetOf()) { it.id }
        _uiState.update { state ->
            state.copy(snapshot = state.snapshot.withoutMediaIds(deletedIds))
        }
        onCompleted(true)
        launchBusyOperation(
            title = "正在删除图片",
            successText = successText,
            showOverlay = showProgress,
            onResult = {},
            optimisticSnapshot = { snapshot ->
                snapshot.withoutMediaIds(deletedIds)
            },
        ) { onProgress ->
            repository.refreshAfterAuthorizedDelete(items, onProgress)
        }
    }

    private suspend fun processDetailDelete(task: DetailDeleteTask) {
        val item = task.item
        val deletedIds = setOf(item.id)
        var completionDelivered = false
        try {
            val deleteRequest = repository.createDeleteRequest(listOf(item))
            if (deleteRequest != null) {
                val authorization = CompletableDeferred<Boolean>()
                pendingDetailDeleteAuthorization = authorization
                _uiState.update {
                    it.copy(
                        deleteAuthorizationRequest = DeleteAuthorizationRequest(
                            id = ++deleteAuthorizationId,
                            pendingIntent = deleteRequest,
                        ),
                    )
                }
                val granted = authorization.await()
                pendingDetailDeleteAuthorization = null
                if (!granted) {
                    task.onCompleted(false)
                    return
                }
                optimisticallyRemoveMedia(deletedIds)
                task.onCompleted(true)
                completionDelivered = true
                repository.refreshAfterAuthorizedDelete(listOf(item))
            } else {
                optimisticallyRemoveMedia(deletedIds)
                task.onCompleted(true)
                completionDelivered = true
                repository.deleteMedia(listOf(item))
            }
            _uiState.update { it.copy(message = task.successText) }
        } catch (error: CancellationException) {
            pendingDetailDeleteAuthorization = null
            if (!completionDelivered) task.onCompleted(false)
            throw error
        } catch (error: Throwable) {
            pendingDetailDeleteAuthorization = null
            if (!completionDelivered) task.onCompleted(false)
            _uiState.update { it.copy(message = error.message ?: "删除失败") }
            repository.refresh()
        }
    }

    private fun optimisticallyRemoveMedia(mediaIds: Set<Long>) {
        pendingSnapshot = pendingSnapshot?.withoutMediaIds(mediaIds)
        _uiState.update { state ->
            state.copy(snapshot = state.snapshot.withoutMediaIds(mediaIds))
        }
    }

    fun renameMedia(item: MediaItem, newName: String, showProgress: Boolean = true) {
        repositoryTask(successText = "名称已更新", showProgress = showProgress) {
            repository.renameMedia(item, newName)
        }
    }

    fun copyMedia(
        items: List<MediaItem>,
        targetAlbumName: String,
        mode: MediaCopyMode = MediaCopyMode.Deep,
        showProgress: Boolean = true,
    ) {
        val operationTitle = when (mode) {
            MediaCopyMode.Shallow -> "浅拷贝到图集"
            MediaCopyMode.Deep -> "深拷贝到图集"
        }
        progressRepositoryTask(
            title = operationTitle,
            successText = "已复制到图集",
            showProgress = showProgress,
        ) { onProgress ->
            repository.copyMediaToAlbum(
                items = items,
                targetAlbumName = targetAlbumName,
                preserveTimestamps = mode == MediaCopyMode.Deep,
                onProgress = onProgress,
            )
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
        detailInfo.value = DetailInfoState(mediaId = item.id)
        viewModelScope.launch {
            val values = repository.readDetails(item)
            val route = _uiState.value.route as? Route.Detail
            val currentItemId = route?.items
                ?.getOrNull(route.currentIndex)
                ?.id
            if (currentItemId == item.id) {
                detailInfo.value = DetailInfoState(mediaId = item.id, values = values)
            }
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
        showProgress: Boolean = true,
        optimisticSnapshot: ((LibrarySnapshot) -> LibrarySnapshot)? = null,
        block: suspend ((Int, Int) -> Unit) -> Unit,
    ) {
        requestOperationStart(title) {
            launchBusyOperation(
                title = title,
                successText = successText,
                showOverlay = showProgress,
                optimisticSnapshot = optimisticSnapshot,
            ) { onProgress ->
                block(onProgress)
            }
        }
    }

    private fun repositoryTask(
        successText: String,
        showProgress: Boolean = true,
        block: suspend () -> Unit,
    ) {
        requestOperationStart("正在处理") {
            launchBusyOperation(
                title = "正在处理",
                successText = successText,
                showOverlay = showProgress,
            ) {
                block()
            }
        }
    }

    private fun launchBusyOperation(
        title: String,
        successText: String,
        cancellationText: String = "操作已取消",
        failureText: String = "操作失败",
        showOverlay: Boolean = true,
        onResult: (Boolean) -> Unit = {},
        optimisticSnapshot: ((LibrarySnapshot) -> LibrarySnapshot)? = null,
        block: suspend (onProgress: (Int, Int) -> Unit) -> Unit,
    ) {
        val operationId = ++busyOperationId
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var operationSucceeded = false
            _uiState.update { current ->
                val baseSnapshot = pendingSnapshot ?: current.snapshot
                pendingSnapshot = null
                val resolvedSnapshot = optimisticSnapshot?.invoke(baseSnapshot) ?: baseSnapshot
                current.copy(
                    snapshot = resolvedSnapshot,
                    isBusy = true,
                    busyOverlayVisible = showOverlay,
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
                operationSucceeded = true
                if (busyOperationId == operationId) {
                    _uiState.update { it.copy(message = successText) }
                    onResult(true)
                }
            } catch (_: CancellationException) {
                if (busyOperationId == operationId) {
                    _uiState.update { it.copy(message = cancellationText) }
                    onResult(false)
                }
            } catch (error: Throwable) {
                if (busyOperationId == operationId) {
                    _uiState.update { it.copy(message = error.message ?: failureText) }
                    onResult(false)
                }
            } finally {
                if (busyOperationId == operationId) {
                    _uiState.update { current ->
                        val baseSnapshot = pendingSnapshot ?: current.snapshot
                        pendingSnapshot = null
                        val resolvedSnapshot = if (operationSucceeded) {
                            optimisticSnapshot?.invoke(baseSnapshot) ?: baseSnapshot
                        } else {
                            baseSnapshot
                        }
                        current.copy(
                            snapshot = resolvedSnapshot,
                            isBusy = false,
                            busyOverlayVisible = true,
                            busyCompleted = 0,
                            busyTotal = 0,
                        )
                    }
                    busyJob = null
                }
            }
        }
        busyJob = job
        job.start()
    }

    private fun LibrarySnapshot.withUpdatedMediaTags(
        mediaIds: List<Long>,
        update: (Set<Long>) -> Set<Long>,
    ): LibrarySnapshot {
        if (mediaIds.isEmpty()) return this
        val updatedTags = mediaTags.toMutableMap()
        mediaIds.forEach { mediaId ->
            val tags = update(updatedTags[mediaId].orEmpty())
            if (tags.isEmpty()) {
                updatedTags.remove(mediaId)
            } else {
                updatedTags[mediaId] = tags
            }
        }
        return copy(mediaTags = updatedTags)
    }

    private fun LibrarySnapshot.withoutMediaIds(mediaIds: Set<Long>): LibrarySnapshot {
        if (mediaIds.isEmpty()) return this
        return copy(
            deviceMedia = deviceMedia.filterNot { it.id in mediaIds },
            libraryMedia = libraryMedia.filterNot { it.id in mediaIds },
            mediaTags = mediaTags.filterKeys { it !in mediaIds },
            albumCoverMediaIds = albumCoverMediaIds.filterValues { it !in mediaIds },
        )
    }

    private fun Route.Detail.withUpdatedPreviewAnchors(
        snapshot: LibrarySnapshot,
        sortPreference: MediaSortPreference,
    ): Route.Detail {
        val liveItems = previewItemsForRoute(snapshot, liveBackRoute, sortPreference)
        val liveIds = liveItems.mapTo(hashSetOf()) { it.id }
        val index = currentIndex.takeIf { it in items.indices }
        val currentId = index?.let { items[it].id }
        val leftId = index?.let { items.getOrNull(it - 1)?.id }
        val rightId = index?.let { items.getOrNull(it + 1)?.id }
        val currentLegalId = currentId
            ?.takeIf { it in liveIds }
            ?: previewAnchors.currentLegalMediaId?.takeIf { it in liveIds }
        val leftLegalId = leftId
            ?.takeIf { it in liveIds }
            ?: previewAnchors.leftLegalMediaId?.takeIf { it in liveIds }
        val rightLegalId = rightId
            ?.takeIf { it in liveIds }
            ?: previewAnchors.rightLegalMediaId?.takeIf { it in liveIds }
        return copy(
            previewAnchors = DetailPreviewAnchors(
                currentLegalMediaId = currentLegalId,
                leftLegalMediaId = leftLegalId,
                rightLegalMediaId = rightLegalId,
                liveAnchorMediaId = currentLegalId
                    ?: leftLegalId
                    ?: rightLegalId
                    ?: liveItems.lastOrNull()?.id,
            ),
        )
    }

    private fun previewItemsForRoute(
        snapshot: LibrarySnapshot,
        route: Route,
        sortPreference: MediaSortPreference,
    ): List<MediaItem> = when (route) {
        is Route.Home -> if (route.tab == BottomTab.Images) snapshot.deviceMedia.reversed() else emptyList()
        is Route.Album -> sortItems(resolveAlbumItems(snapshot, route), sortPreference).reversed()
        is Route.Detail -> route.items
    }

    private fun Route.withoutPreviewMedia(mediaId: Long): Route = when (this) {
        is Route.Album -> copy(itemsOverride = itemsOverride?.filterNot { it.id == mediaId })
        else -> this
    }

    private fun buildDetailReturnRequest(
        route: Route.Detail,
        snapshot: LibrarySnapshot,
        sortPreference: MediaSortPreference,
    ): DetailReturnRequest {
        val sourceIds = previewItemsForRoute(snapshot, route.backRoute, sortPreference)
            .mapTo(hashSetOf()) { it.id }
        val targetIds = previewItemsForRoute(snapshot, route.liveBackRoute, sortPreference)
            .mapTo(hashSetOf()) { it.id }
        val removedIds = sourceIds - targetIds
        return DetailReturnRequest(
            selectedIds = route.selectedIds,
            returnRoute = route.backRoute,
            targetRoute = route.liveBackRoute,
            focusMediaId = route.items.getOrNull(route.currentIndex)?.id,
            liveAnchorMediaId = route.previewAnchors.liveAnchorMediaId,
            animatedRemovalIds = removedIds
                .intersect(route.previewRemovalAnimationMediaIds),
        )
    }
}
