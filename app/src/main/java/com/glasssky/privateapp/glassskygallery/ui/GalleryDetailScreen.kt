@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.glassskygallery.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Size
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import com.glasssky.privateapp.glassskygallery.data.model.MediaKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
//大图媒体转场
private const val DETAIL_MEDIA_TRANSITION_DURATION_MS = 100
//操作栏淡入淡出
private const val DETAIL_CHROME_ANIMATION_DURATION_MS = 300

@Composable
fun MediaDetailScreen(
    modifier: Modifier,
    items: List<MediaItem>,
    startIndex: Int,
    editable: Boolean,
    allowImport: Boolean,
    selectionIds: Set<Long>?,
    previewBounds: Map<Long, Rect>,
    snapshot: LibrarySnapshot,
    detailInfo: DetailInfoState,
    onBack: () -> Unit,
    onSaveTags: (List<Long>, Set<Long>) -> Unit,
    onImport: (MediaItem, Set<Long>) -> Unit,
    onDeleteItem: (MediaItem, (Boolean) -> Unit) -> Unit,
    onDeleteCommitted: (Long, Long?) -> Unit,
    onRenameItem: (MediaItem, String) -> Unit,
    onCopyItem: (MediaItem, String, MediaCopyMode) -> Unit,
    onLoadDetails: (MediaItem) -> Unit,
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
    onCurrentIndexChange: (Int) -> Unit,
    onSelectionIdsChange: (Set<Long>) -> Unit,
) {
    val detailItems = remember(items) { mutableStateListOf<MediaItem>().apply { addAll(items) } }
    if (detailItems.isEmpty()) {
        EmptyState(
            modifier = modifier.fillMaxSize(),
            title = "找不到图片",
            body = "当前图片列表已经为空。",
            actionText = null,
            onAction = onBack,
        )
        return
    }

    val initialIndex = startIndex.coerceIn(0, detailItems.lastIndex)
    val initialItemId = remember { detailItems[initialIndex].id }
    val pagerState = rememberPagerState(initialPage = initialIndex) { detailItems.size }
    val detailScope = rememberCoroutineScope()
    val currentPage = pagerState.currentPage.coerceIn(0, detailItems.lastIndex)
    val settledPage = pagerState.settledPage.coerceIn(0, detailItems.lastIndex)
    val currentItem = detailItems[currentPage]
    val currentDetailInfo = detailInfo.values.takeIf { detailInfo.mediaId == currentItem.id }.orEmpty()
    val currentTags = remember(snapshot, currentItem.id) {
        snapshot.tagsOf(currentItem.id).map { it.id }.toSet()
    }

    var showChrome by rememberSaveable { mutableStateOf(true) }
    var showTagDialog by rememberSaveable { mutableStateOf(false) }
    var showRenameDialog by rememberSaveable { mutableStateOf(false) }
    var showCopySheet by rememberSaveable { mutableStateOf(false) }
    var copyMode by rememberSaveable { mutableStateOf(MediaCopyMode.Deep) }
    var showInfoDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var deleteSlideDirection by remember { mutableIntStateOf(0) }
    val deleteSlideProgress = remember { Animatable(0f) }
    var pagerScrollEnabled by remember { mutableStateOf(true) }
    val transitionProgress = remember { Animatable(0f) }
    val readyDetailImageIds = remember { mutableStateMapOf<Long, Boolean>() }
    val detailImageScales = remember { mutableStateMapOf<Long, Float>() }
    val detailImageOffsets = remember { mutableStateMapOf<Long, Offset>() }
    var mediaBounds by remember { mutableStateOf<Rect?>(null) }
    var exiting by remember { mutableStateOf(false) }
    val targetPreviewBounds = previewBounds[currentItem.id]
        ?: previewBounds[detailItems[initialIndex].id]
    val context = LocalContext.current
    val activity = context as? Activity

    DisposableEffect(activity) {
        val window = activity?.window
        val insetsController = window?.let {
            WindowCompat.getInsetsController(it, it.decorView)
        }
        val wasLightStatusBars = insetsController?.isAppearanceLightStatusBars
        insetsController?.isAppearanceLightStatusBars = false
        onDispose {
            insetsController?.show(WindowInsetsCompat.Type.statusBars())
            if (wasLightStatusBars != null) {
                insetsController.isAppearanceLightStatusBars = wasLightStatusBars
            }
        }
    }

    LaunchedEffect(activity, showChrome) {
        val window = activity?.window
        val insetsController = window?.let {
            WindowCompat.getInsetsController(it, it.decorView)
        }
        if (showChrome) {
            insetsController?.show(WindowInsetsCompat.Type.statusBars())
        } else {
            insetsController?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController?.hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    fun requestBack() {
        if (exiting) return
        exiting = true
        detailScope.launch {
            transitionProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(DETAIL_MEDIA_TRANSITION_DURATION_MS),
            )
            onBack()
        }
    }

    BackHandler(onBack = ::requestBack)

    LaunchedEffect(mediaBounds, exiting) {
        if (mediaBounds != null && !exiting) {
            if (targetPreviewBounds == null) {
                transitionProgress.snapTo(1f)
            } else {
                transitionProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(DETAIL_MEDIA_TRANSITION_DURATION_MS),
                )
            }
        }
    }

    LaunchedEffect(currentItem.id) {
        pagerScrollEnabled = true
        onCurrentIndexChange(currentPage)
        onLoadDetails(currentItem)
    }
    LaunchedEffect(settledPage, detailItems.size) {
        listOf(settledPage - 1, settledPage + 1)
            .mapNotNull(detailItems::getOrNull)
            .filter { it.kind == MediaKind.Image }
            .forEach { item ->
                context.imageLoader.enqueue(
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .size(Size.ORIGINAL)
                        .precision(Precision.EXACT)
                        .crossfade(false)
                        .build(),
                )
            }
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = transitionProgress.value.coerceIn(0f, 1f))),
    ) {
        val unit = maxHeight / 13
        val detailWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val transitionFinished = transitionProgress.value >= 0.999f && !exiting
        val initialMediaReady = detailItems.firstOrNull { it.id == initialItemId }?.let { item ->
            item.kind == MediaKind.Video || readyDetailImageIds[item.id] == true
        } ?: true
        val sharedTransitionVisible = exiting ||
            !transitionFinished ||
            (currentItem.id == initialItemId && !initialMediaReady)
        val detailMediaVisible = !sharedTransitionVisible
        val currentImageScale = detailImageScales[currentItem.id] ?: 1f
        val currentImageOffset = detailImageOffsets[currentItem.id] ?: Offset.Zero
        val chromeVisible = showChrome && !exiting
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .onGloballyPositioned { mediaBounds = it.boundsInRoot() }
                .graphicsLayer {
                    alpha = if (detailMediaVisible) 1f else 0f
                },
        ) {
            HorizontalPager(
                state = pagerState,
                key = { page -> detailItems[page].id },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = detailWidthPx * deleteSlideDirection * deleteSlideProgress.value
                    },
                userScrollEnabled = pagerScrollEnabled && deleteSlideDirection == 0,
                flingBehavior = PagerDefaults.flingBehavior(
                    state = pagerState,
                    snapPositionalThreshold = 0.25f,
                ),
            ) { page ->
                val item = detailItems.getOrNull(page) ?: return@HorizontalPager
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .then(
                            if (item.kind == MediaKind.Video) {
                                Modifier.combinedClickable(
                                    onClick = { showChrome = !showChrome },
                                    onLongClick = {},
                                )
                            } else Modifier
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (item.kind == MediaKind.Video && page == currentPage) {
                        VideoPane(item = item)
                    } else if (item.kind == MediaKind.Video) {
                        MediaThumbnail(
                            item = item,
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        ZoomableDetailImage(
                            item = item,
                            active = page == settledPage,
                            onImageReady = { readyDetailImageIds[item.id] = true },
                            onTransformChanged = { scale, offset ->
                                detailImageScales[item.id] = scale
                                detailImageOffsets[item.id] = offset
                            },
                            onClick = { showChrome = !showChrome },
                            onPagerScrollEnabledChange = { enabled ->
                                if (page == currentPage) pagerScrollEnabled = enabled
                            },
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = chromeVisible,
            modifier = Modifier
                .fillMaxWidth()
                .height(unit + statusBarHeight)
                .align(Alignment.TopCenter)
                .zIndex(1f),
            enter = fadeIn(animationSpec = tween(DETAIL_CHROME_ANIMATION_DURATION_MS)),
            exit = fadeOut(animationSpec = tween(DETAIL_CHROME_ANIMATION_DURATION_MS)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f)),
            ) {
                DetailTopBar(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(bottom = 4.dp),
                    timestamp = currentDetailInfo["保存时间"]
                        ?: formatDetailTimestamp(currentItem.savedTimestamp),
                    onBack = ::requestBack,
                    selected = selectionIds?.let { currentItem.id in it },
                    onToggleSelected = selectionIds?.let { selectedIds ->
                        { onSelectionIdsChange(toggleSelection(selectedIds, currentItem.id)) }
                    },
                )
            }
        }
        AnimatedVisibility(
            visible = chromeVisible,
            modifier = Modifier
                .fillMaxWidth()
                .height(unit * 2f)
                .align(Alignment.BottomCenter)
                .zIndex(1f),
            enter = fadeIn(animationSpec = tween(DETAIL_CHROME_ANIMATION_DURATION_MS)),
            exit = fadeOut(animationSpec = tween(DETAIL_CHROME_ANIMATION_DURATION_MS)),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.height(unit)) {
                    Filmstrip(
                        items = detailItems,
                        currentIndex = currentPage,
                        onSelect = { index ->
                            if (index in detailItems.indices) {
                                detailScope.launch { pagerState.animateScrollToPage(index) }
                            }
                        },
                    )
                    }
                    Box(modifier = Modifier.height(unit)) {
                        if (editable) {
                            DetailActionBar(
                                currentItem = currentItem,
                                allowImport = allowImport,
                                onImport = { showImportDialog = true },
                                onTag = { showTagDialog = true },
                                onDelete = { showDeleteDialog = true },
                                onShallowCopy = {
                                    copyMode = MediaCopyMode.Shallow
                                    showCopySheet = true
                                },
                                onDeepCopy = {
                                    copyMode = MediaCopyMode.Deep
                                    showCopySheet = true
                                },
                                onRename = { showRenameDialog = true },
                                onInfo = { showInfoDialog = true },
                            )
                        } else {
                            ReadOnlyDetailActionBar(
                                allowImport = allowImport,
                                onImport = { showImportDialog = true },
                                onInfo = { showInfoDialog = true },
                            )
                        }
                    }
            }
        }
        val destinationBounds = mediaBounds?.let { fittedImageBounds(it, currentItem) }
        if (sharedTransitionVisible && destinationBounds != null) {
            SharedTransitionImage(
                item = currentItem,
                sourceBounds = targetPreviewBounds ?: destinationBounds,
                destinationBounds = destinationBounds,
                progress = transitionProgress.value,
                imageScale = currentImageScale,
                imageOffset = currentImageOffset,
            )
        }
        if (!transitionFinished) {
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

    if (showTagDialog) {
        TagPickerDialog(
            title = "分类",
            snapshot = snapshot,
            initialSelected = currentTags,
            onDismiss = { showTagDialog = false },
            onSave = {
                onSaveTags(listOf(currentItem.id), it)
                showTagDialog = false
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
            onSave = {
                onImport(currentItem, it)
                showImportDialog = false
            },
            onCreateTag = onCreateTag,
            onCreateTagGroup = onCreateTagGroup,
        )
    }
    if (showRenameDialog) {
        NameInputDialog(
            title = "重命名",
            hint = "输入新的名称",
            initialValue = currentItem.displayName.substringBeforeLast('.'),
            confirmText = "保存",
            onDismiss = { showRenameDialog = false },
            onConfirm = {
                onRenameItem(currentItem, it)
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
                onCopyItem(currentItem, albumName, copyMode)
                showCopySheet = false
            },
        )
    }
    if (showInfoDialog) {
        InfoDialog(
            info = currentDetailInfo,
            onDismiss = { showInfoDialog = false },
        )
    }
    if (showDeleteDialog) {
        ConfirmDialog(
            title = "删除当前图片",
            body = "确认删除这张图片吗？",
            confirmText = "删除",
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                val deletedItem = currentItem
                showDeleteDialog = false
                onDeleteItem(deletedItem) { deleted ->
                    if (!deleted) return@onDeleteItem
                    val deletedIndex = detailItems.indexOfFirst { it.id == deletedItem.id }
                    if (deletedIndex < 0) return@onDeleteItem
                    val hasRightItem = deletedIndex < detailItems.lastIndex
                    detailScope.launch {
                        deleteSlideDirection = if (hasRightItem) 1 else -1
                        deleteSlideProgress.snapTo(1f)
                        detailItems.removeAt(deletedIndex)
                        val replacementIndex = deletedIndex.coerceAtMost(detailItems.lastIndex)
                        val replacementId = detailItems.getOrNull(replacementIndex)?.id
                        onDeleteCommitted(deletedItem.id, replacementId)
                        try {
                            if (detailItems.isEmpty()) {
                                onBack()
                            } else {
                                pagerState.scrollToPage(replacementIndex)
                                deleteSlideProgress.animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(DETAIL_MEDIA_TRANSITION_DURATION_MS),
                                )
                            }
                        } finally {
                            withContext(NonCancellable) {
                                deleteSlideProgress.snapTo(0f)
                            }
                            deleteSlideDirection = 0
                            pagerScrollEnabled = true
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun SharedTransitionImage(
    item: MediaItem,
    sourceBounds: Rect,
    destinationBounds: Rect,
    progress: Float,
    imageScale: Float,
    imageOffset: Offset,
) {
    val clampedProgress = progress.coerceIn(0f, 1f)
    val animatedBounds = interpolateRect(sourceBounds, destinationBounds, clampedProgress)
    val animatedScale = 1f + (imageScale - 1f) * clampedProgress
    val animatedOffset = Offset(
        x = imageOffset.x * clampedProgress,
        y = imageOffset.y * clampedProgress,
    )
    Box(
        modifier = Modifier
            .offset {
                IntOffset(animatedBounds.left.toInt(), animatedBounds.top.toInt())
            }
            .layout { measurable, _ ->
                val width = animatedBounds.width.toInt().coerceAtLeast(1)
                val height = animatedBounds.height.toInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(width, height) { placeable.place(0, 0) }
            }
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
                translationX = animatedOffset.x
                translationY = animatedOffset.y
            }
            .clipToBounds(),
    ) {
        MediaThumbnail(
            item = item,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun fittedImageBounds(container: Rect, item: MediaItem): Rect {
    val imageRatio = if (item.width > 0 && item.height > 0) {
        item.width.toFloat() / item.height.toFloat()
    } else {
        1f
    }
    val containerRatio = container.width / container.height
    val width: Float
    val height: Float
    if (imageRatio >= containerRatio) {
        width = container.width
        height = width / imageRatio
    } else {
        height = container.height
        width = height * imageRatio
    }
    val left = container.left + (container.width - width) / 2f
    val top = container.top + (container.height - height) / 2f
    return Rect(left, top, left + width, top + height)
}

private fun formatDetailTimestamp(value: Long): String {
    if (value <= 0L) return "未知"
    return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(value))
}

private fun interpolateRect(start: Rect, end: Rect, progress: Float): Rect = Rect(
    left = start.left + (end.left - start.left) * progress,
    top = start.top + (end.top - start.top) * progress,
    right = start.right + (end.right - start.right) * progress,
    bottom = start.bottom + (end.bottom - start.bottom) * progress,
)

@Composable
private fun ZoomableDetailImage(
    item: MediaItem,
    active: Boolean,
    onImageReady: () -> Unit,
    onTransformChanged: (Float, Offset) -> Unit,
    onClick: () -> Unit,
    onPagerScrollEnabledChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val clickInteractionSource = remember(item.id) { MutableInteractionSource() }
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var fullImageReady by remember(item.id) { mutableStateOf(false) }
    SideEffect { onTransformChanged(scale, offset) }
    LaunchedEffect(active) {
        if (!active) {
            scale = 1f
            offset = Offset.Zero
            onPagerScrollEnabledChange(true)
        }
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .clickable(
                interactionSource = clickInteractionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val imageAspectRatio = if (item.width > 0 && item.height > 0) {
            item.width.toFloat() / item.height.toFloat()
        } else 1f
        val containerAspectRatio = maxWidth.value / maxHeight.value
        val fittedWidth = if (imageAspectRatio >= containerAspectRatio) {
            maxWidth
        } else {
            maxHeight * imageAspectRatio
        }
        val fittedHeight = if (imageAspectRatio >= containerAspectRatio) {
            maxWidth / imageAspectRatio
        } else maxHeight
        val fittedWidthPx = with(density) { fittedWidth.toPx() }
        val fittedHeightPx = with(density) { fittedHeight.toPx() }
        Box(
            modifier = Modifier
                .width(fittedWidth)
                .height(fittedHeight)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        ) {
            MediaThumbnail(
                item = item,
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            AsyncImage(
                model = remember(item.uri) {
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .size(Size.ORIGINAL)
                        .precision(Precision.EXACT)
                        .crossfade(false)
                        .build()
                },
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                onSuccess = {
                    fullImageReady = true
                    onImageReady()
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = if (fullImageReady) 1f else 0f
                    },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(item.id, fittedWidthPx, fittedHeightPx) {
                    coroutineScope {
                        val animationScope = this
                        var flingJob: Job? = null
                        awaitEachGesture {
                            val velocityTracker = VelocityTracker()
                            var handledSinglePointerPan = false
                            var accumulatedPan = Offset.Zero
                            var maximumPointerCount = 1
                            var zoomChanged = false
                            val firstDown = awaitFirstDown(requireUnconsumed = false)
                            flingJob?.cancel()
                            velocityTracker.addPosition(firstDown.uptimeMillis, firstDown.position)
                            do {
                                val event = awaitPointerEvent()
                                val pressedChanges = event.changes.filter { it.pressed }
                                val pressedPointers = pressedChanges.size
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                accumulatedPan += panChange
                                maximumPointerCount = maxOf(maximumPointerCount, pressedPointers)
                                zoomChanged = zoomChanged || kotlin.math.abs(zoomChange - 1f) > 0.001f
                                if (pressedPointers <= 1) {
                                    event.changes.firstOrNull { it.id == firstDown.id }?.let { change ->
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    }
                                }
                                val handlesGesture = scale > 1f || pressedPointers > 1 || zoomChange != 1f
                                if (handlesGesture) {
                                    val previousScale = scale
                                    val newScale = (previousScale * zoomChange).coerceIn(1f, 5f)
                                    val maxX = fittedWidthPx * (newScale - 1f) / 2f
                                    val maxY = fittedHeightPx * (newScale - 1f) / 2f
                                    val atLeftBoundary = offset.x >= maxX - 1f
                                    val atRightBoundary = offset.x <= -maxX + 1f
                                    val pagingOutward = pressedPointers == 1 &&
                                        kotlin.math.abs(panChange.x) > kotlin.math.abs(panChange.y) &&
                                        ((atLeftBoundary && panChange.x > 0f) ||
                                            (atRightBoundary && panChange.x < 0f))
                                    if (pagingOutward) {
                                        onPagerScrollEnabledChange(true)
                                    } else {
                                        if (newScale == 1f) {
                                            offset = Offset.Zero
                                        } else {
                                            val appliedZoom = newScale / previousScale
                                            val centroid = pressedChanges
                                                .map { it.position }
                                                .reduceOrNull { total, position -> total + position }
                                                ?.let { it / pressedPointers.coerceAtLeast(1).toFloat() }
                                                ?: Offset(size.width / 2f, size.height / 2f)
                                            val centroidFromCenter = centroid -
                                                Offset(size.width / 2f, size.height / 2f)
                                            val anchoredOffset = offset +
                                                (centroidFromCenter - offset) * (1f - appliedZoom) +
                                                panChange
                                            offset = Offset(
                                                x = anchoredOffset.x.coerceIn(-maxX, maxX),
                                                y = anchoredOffset.y.coerceIn(-maxY, maxY),
                                            )
                                        }
                                        scale = newScale
                                        event.changes.forEach { change -> change.consume() }
                                        if (pressedPointers == 1 &&
                                            accumulatedPan.getDistance() >= viewConfiguration.touchSlop
                                        ) {
                                            handledSinglePointerPan = true
                                        }
                                        val onHorizontalBoundary = newScale == 1f ||
                                            offset.x >= maxX - 1f || offset.x <= -maxX + 1f
                                        onPagerScrollEnabledChange(onHorizontalBoundary)
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            val isTap = scale > 1f &&
                                maximumPointerCount == 1 &&
                                !zoomChanged &&
                                accumulatedPan.getDistance() < viewConfiguration.touchSlop
                            if (isTap) {
                                onClick()
                            } else if (handledSinglePointerPan && scale > 1f) {
                                val velocity = velocityTracker.calculateVelocity()
                                val maxX = fittedWidthPx * (scale - 1f) / 2f
                                val maxY = fittedHeightPx * (scale - 1f) / 2f
                                flingJob = animationScope.launch {
                                    Animatable(offset, Offset.VectorConverter).apply {
                                        updateBounds(
                                            lowerBound = Offset(-maxX, -maxY),
                                            upperBound = Offset(maxX, maxY),
                                        )
                                        animateDecay(
                                            initialVelocity = Offset(velocity.x, velocity.y),
                                            animationSpec = exponentialDecay(frictionMultiplier = 1.1f),
                                        ) {
                                            offset = value
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
        )
    }
}
