@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.classifygallery.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.exponentialDecay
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Size
import com.glasssky.privateapp.classifygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.classifygallery.data.model.MediaItem
import com.glasssky.privateapp.classifygallery.data.model.MediaKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
fun MediaDetailScreen(
    modifier: Modifier,
    title: String,
    items: List<MediaItem>,
    startIndex: Int,
    editable: Boolean,
    allowImport: Boolean,
    snapshot: LibrarySnapshot,
    detailInfo: Map<String, String>,
    onBack: () -> Unit,
    onSaveTags: (List<Long>, Set<Long>) -> Unit,
    onImport: (MediaItem, Set<Long>) -> Unit,
    onDeleteItem: (MediaItem) -> Unit,
    onRenameItem: (MediaItem, String) -> Unit,
    onCopyItem: (MediaItem, String) -> Unit,
    onLoadDetails: (MediaItem) -> Unit,
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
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
    val pagerState = rememberPagerState(initialPage = initialIndex) { detailItems.size }
    val detailScope = rememberCoroutineScope()
    val currentPage = pagerState.currentPage.coerceIn(0, detailItems.lastIndex)
    val settledPage = pagerState.settledPage.coerceIn(0, detailItems.lastIndex)
    val currentItem = detailItems[currentPage]
    val currentTags = remember(snapshot, currentItem.id) {
        snapshot.tagsOf(currentItem.id).map { it.id }.toSet()
    }

    var showChrome by rememberSaveable { mutableStateOf(true) }
    var showTagDialog by rememberSaveable { mutableStateOf(false) }
    var showRenameDialog by rememberSaveable { mutableStateOf(false) }
    var showCopySheet by rememberSaveable { mutableStateOf(false) }
    var showInfoDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var pendingPageAfterDelete by rememberSaveable { mutableIntStateOf(-1) }
    var pagerScrollEnabled by remember { mutableStateOf(true) }

    LaunchedEffect(currentItem.id) {
        pagerScrollEnabled = true
        onLoadDetails(currentItem)
    }
    LaunchedEffect(detailItems.size, pendingPageAfterDelete) {
        if (pendingPageAfterDelete >= 0 && detailItems.isNotEmpty()) {
            pagerState.scrollToPage(pendingPageAfterDelete.coerceIn(0, detailItems.lastIndex))
            pendingPageAfterDelete = -1
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val unit = maxHeight / 13
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.height(unit)) {
                if (showChrome) {
                    DetailTopBar(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding(),
                        timestamp = detailInfo["保存时间"] ?: title,
                        onBack = onBack,
                    )
                }
            }
            Box(modifier = Modifier.height(unit * 10f)) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = pagerScrollEnabled,
                    flingBehavior = PagerDefaults.flingBehavior(
                        state = pagerState,
                        snapPositionalThreshold = 0.25f,
                    ),
                ) { page ->
                    val item = detailItems.getOrNull(page) ?: return@HorizontalPager
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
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
                                resetKey = settledPage,
                                onClick = { showChrome = !showChrome },
                                onPagerScrollEnabledChange = { enabled ->
                                    if (page == currentPage) pagerScrollEnabled = enabled
                                },
                            )
                        }
                    }
                }
            }
            Box(modifier = Modifier.height(unit)) {
                if (showChrome) {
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
            }
            Box(modifier = Modifier.height(unit)) {
                if (showChrome) {
                    if (editable) {
                        DetailActionBar(
                            currentItem = currentItem,
                            allowImport = allowImport,
                            onImport = { showImportDialog = true },
                            onTag = { showTagDialog = true },
                            onDelete = { showDeleteDialog = true },
                            onCopy = { showCopySheet = true },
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
            snapshot = snapshot,
            onDismiss = { showCopySheet = false },
            onCopyToAlbum = { albumName ->
                onCopyItem(currentItem, albumName)
                showCopySheet = false
            },
        )
    }
    if (showInfoDialog) {
        InfoDialog(
            info = detailInfo,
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
                val currentIndex = currentPage
                onDeleteItem(currentItem)
                detailItems.removeAt(currentIndex)
                showDeleteDialog = false
                if (detailItems.isEmpty()) {
                    onBack()
                } else {
                    pendingPageAfterDelete = currentIndex.coerceAtMost(detailItems.lastIndex)
                }
            },
        )
    }
}

@Composable
private fun ZoomableDetailImage(
    item: MediaItem,
    resetKey: Int,
    onClick: () -> Unit,
    onPagerScrollEnabledChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val clickInteractionSource = remember(item.id) { MutableInteractionSource() }
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(resetKey) {
        scale = 1f
        offset = Offset.Zero
        onPagerScrollEnabledChange(true)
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
            modifier = Modifier
                .width(fittedWidth)
                .height(fittedHeight)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
                ,
        )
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

