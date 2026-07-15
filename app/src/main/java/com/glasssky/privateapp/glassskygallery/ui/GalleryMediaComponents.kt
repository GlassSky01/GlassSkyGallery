@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.glassskygallery.ui

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import coil.size.Precision
import coil.request.videoFrameMillis
import com.glasssky.privateapp.glassskygallery.data.model.CategorySummary
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import com.glasssky.privateapp.glassskygallery.data.model.MediaKind
import kotlinx.coroutines.flow.collectLatest

private const val DEFAULT_MEDIA_THUMBNAIL_CACHE_NAMESPACE = "media-thumbnail"
internal const val IMAGES_GRID_THUMBNAIL_CACHE_NAMESPACE = "images-grid-thumbnail"

internal object ImagesGridThumbnailCache {
    val keys = mutableMapOf<Long, MemoryCache.Key>()
    var viewportWidthPx: Int = 0
    private val values = mutableMapOf<MemoryCache.Key, MemoryCache.Value>()

    fun value(key: MemoryCache.Key): MemoryCache.Value? = values[key]

    fun retain(key: MemoryCache.Key, value: MemoryCache.Value) {
        values[key] = value
    }

    fun remove(key: MemoryCache.Key) {
        values.remove(key)
    }
}

@Composable
fun MediaThumbnail(
    item: MediaItem,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetSizePx: Int = 512,
    cacheNamespace: String = DEFAULT_MEDIA_THUMBNAIL_CACHE_NAMESPACE,
    loadPriority: MediaThumbnailLoadPriority = MediaThumbnailLoadPriority.Visible,
) {
    val context = LocalContext.current
    val imageLoader = context.imageLoader
    val cacheKey = remember(item.id, item.dateModified, targetSizePx, cacheNamespace) {
        mediaThumbnailMemoryCacheKey(item, targetSizePx, cacheNamespace)
    }
    val retainAcrossImagesTab = cacheNamespace == IMAGES_GRID_THUMBNAIL_CACHE_NAMESPACE
    var retainedBitmap by remember(cacheKey, retainAcrossImagesTab) {
        mutableStateOf(
            if (retainAcrossImagesTab) ImagesGridThumbnailCache.value(cacheKey)?.bitmap else null,
        )
    }
    val model = remember(
        item.id,
        item.uri,
        item.kind,
        item.dateModified,
        targetSizePx,
        cacheNamespace,
        loadPriority,
    ) {
        buildMediaThumbnailRequest(
            context = context,
            item = item,
            targetSizePx = targetSizePx,
            cacheNamespace = cacheNamespace,
            loadPriority = loadPriority,
        )
    }
    val bitmap = retainedBitmap
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
        )
    } else {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
            onSuccess = {
                if (retainAcrossImagesTab) {
                    imageLoader.memoryCache?.get(cacheKey)?.let { cachedValue ->
                        ImagesGridThumbnailCache.retain(cacheKey, cachedValue)
                        retainedBitmap = cachedValue.bitmap
                    }
                }
            },
        )
    }
}

internal fun mediaThumbnailMemoryCacheKey(
    item: MediaItem,
    targetSizePx: Int,
    cacheNamespace: String = DEFAULT_MEDIA_THUMBNAIL_CACHE_NAMESPACE,
): MemoryCache.Key {
    val boundedSize = targetSizePx.coerceAtLeast(1)
    return MemoryCache.Key("$cacheNamespace:${item.id}:${item.dateModified}:$boundedSize")
}

internal fun buildMediaThumbnailRequest(
    context: Context,
    item: MediaItem,
    targetSizePx: Int,
    cacheNamespace: String = DEFAULT_MEDIA_THUMBNAIL_CACHE_NAMESPACE,
    loadPriority: MediaThumbnailLoadPriority = MediaThumbnailLoadPriority.Visible,
) : ImageRequest {
    val boundedSize = targetSizePx.coerceAtLeast(1)
    return ImageRequest.Builder(context)
        .data(item.uri)
        .apply { if (item.kind == MediaKind.Video) videoFrameMillis(0) }
        .size(boundedSize)
        .precision(Precision.INEXACT)
        .memoryCacheKey(mediaThumbnailMemoryCacheKey(item, boundedSize, cacheNamespace))
        .dispatcher(ThumbnailLoadScheduler.dispatcher(loadPriority))
        .crossfade(false)
        .build()
}

@Composable
fun Filmstrip(
    items: List<MediaItem>,
    currentIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val itemGap = with(LocalDensity.current) { 1.toDp() }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f)),
    ) {
        val slotWidth = 50.dp
        val state = rememberLazyListState(
            initialFirstVisibleItemIndex = currentIndex.coerceIn(items.indices),
        )
        val sidePadding = ((maxWidth - slotWidth) / 2).coerceAtLeast(0.dp)

        LaunchedEffect(currentIndex) {
            state.animateScrollToItem(currentIndex)
        }
        LaunchedEffect(state) {
            snapshotFlow { state.isScrollInProgress to state.firstVisibleItemIndex }
                .collectLatest { (isScrolling, firstIndex) ->
                    if (!isScrolling && firstIndex != currentIndex && firstIndex in items.indices) {
                        onSelect(firstIndex)
                    }
                }
        }

        LazyRow(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = sidePadding),
            horizontalArrangement = Arrangement.spacedBy(itemGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(items.size, key = { index -> items[index].id }) { index ->
                val item = items[index]
                val isCurrent = index == currentIndex
                Box(
                    modifier = Modifier.width(slotWidth),
                    contentAlignment = Alignment.Center,
                ) {
                    MediaThumbnail(
                        item = item,
                        contentDescription = item.displayName,
                        modifier = Modifier
                            .width(if (isCurrent) 50.dp else 36.dp)
                            .height(if (isCurrent) 50.dp else 56.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                width = if (isCurrent) 2.dp else 1.dp,
                                color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.28f),
                                shape = RoundedCornerShape(8.dp),
                            )
                            .combinedClickable(onClick = { onSelect(index) }, onLongClick = {}),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }
    }
}

@Composable
fun MediaRow(
    row: List<MediaItem?>,
    totalColumns: Int,
    selectedIds: Set<Long>,
    showSelectionControls: Boolean,
    gap: Dp,
    thumbnailSizePx: Int = 512,
    thumbnailCacheNamespace: String = DEFAULT_MEDIA_THUMBNAIL_CACHE_NAMESPACE,
    onClick: (MediaItem, Rect) -> Unit,
    onLongClick: (MediaItem) -> Unit,
    onExpand: (MediaItem, Rect) -> Unit,
    onToggleSelected: (MediaItem) -> Unit,
    onBoundsChanged: (MediaItem, Rect) -> Unit = { _, _ -> },
    trackedMediaId: Long? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        repeat(totalColumns) { index ->
            val item = row.getOrNull(index)
            Box(modifier = Modifier.weight(1f)) {
                if (item == null) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    )
                } else {
                    MediaGridCell(
                        item = item,
                        selected = selectedIds.contains(item.id),
                        showSelectionControls = showSelectionControls,
                        thumbnailSizePx = thumbnailSizePx,
                        thumbnailCacheNamespace = thumbnailCacheNamespace,
                        onClick = { bounds -> onClick(item, bounds) },
                        onLongClick = { onLongClick(item) },
                        onExpand = { bounds -> onExpand(item, bounds) },
                        onToggleSelected = { onToggleSelected(item) },
                        onBoundsChanged = { bounds -> onBoundsChanged(item, bounds) },
                        trackBounds = item.id == trackedMediaId,
                    )
                }
            }
        }
    }
}

@Composable
fun MediaGridCell(
    item: MediaItem,
    selected: Boolean,
    showSelectionControls: Boolean,
    modifier: Modifier = Modifier,
    thumbnailSizePx: Int = 512,
    thumbnailCacheNamespace: String = DEFAULT_MEDIA_THUMBNAIL_CACHE_NAMESPACE,
    onClick: (Rect) -> Unit,
    onLongClick: () -> Unit,
    onExpand: (Rect) -> Unit,
    onToggleSelected: () -> Unit,
    onBoundsChanged: (Rect) -> Unit = {},
    trackBounds: Boolean = false,
) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val positionModifier = if (trackBounds) {
        Modifier.onGloballyPositioned {
            coordinates[0] = it
            onBoundsChanged(it.boundsInRoot())
        }
    } else {
        Modifier.onPlaced { coordinates[0] = it }
    }
    val currentBounds = {
        coordinates[0]
            ?.takeIf { it.isAttached }
            ?.boundsInRoot()
            ?: Rect.Zero
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .then(positionModifier)
            .combinedClickable(onClick = { onClick(currentBounds()) }, onLongClick = onLongClick),
    ) {
        MediaThumbnail(
            item = item,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            targetSizePx = thumbnailSizePx,
            cacheNamespace = thumbnailCacheNamespace,
            loadPriority = MediaThumbnailLoadPriority.Visible,
            modifier = Modifier.fillMaxSize(),
        )

        if (item.kind == MediaKind.Video) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White)
            }
        }

        if (showSelectionControls) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .clip(RoundedCornerShape(bottomEnd = 8.dp))
                    .background(Color(0x66000000))
                    .clickable { onExpand(currentBounds()) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInFull,
                    contentDescription = "查看",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }

            SelectionCornerButton(
                selected = selected,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp),
                onClick = onToggleSelected,
            )
        }
    }
}

@Composable
fun ImportGridCell(
    item: MediaItem,
    selected: Boolean,
    onToggleSelected: () -> Unit,
    onExpand: () -> Unit,
) {
    MediaGridCell(
        item = item,
        selected = selected,
        showSelectionControls = true,
        onClick = { onToggleSelected() },
        onLongClick = onToggleSelected,
        onExpand = { onExpand() },
        onToggleSelected = onToggleSelected,
    )
}

@Composable
fun SelectionCornerButton(
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Color(0xFF2D7CFF) else Color(0x66000000))
            .border(
                width = if (selected) 0.dp else 1.dp,
                color = if (selected) Color.Transparent else Color.White,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选择",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Spacer(modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun AlbumCard(
    title: String,
    count: Int,
    cover: MediaItem?,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = {})
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            .padding(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (cover != null) {
                MediaThumbnail(
                    item = cover,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "$count 项",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun CategoryGrid(
    categories: List<CategorySummary>,
    onOpenCategory: (CategorySummary) -> Unit,
) {
    if (categories.isEmpty()) return

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        chunkIntoRows(categories, 3).forEach { row ->
            CategoryGridRow(
                categories = row,
                onOpenCategory = onOpenCategory,
            )
        }
    }
}

@Composable
fun CategoryGridRow(
    categories: List<CategorySummary?>,
    onOpenCategory: (CategorySummary) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(3) { index ->
            val category = categories.getOrNull(index)
            Box(modifier = Modifier.weight(1f)) {
                if (category == null) {
                    Spacer(modifier = Modifier.fillMaxWidth())
                } else {
                    AlbumCard(
                        title = category.title,
                        count = category.count,
                        cover = category.cover,
                        onClick = { onOpenCategory(category) },
                    )
                }
            }
        }
    }
}

@Composable
fun GroupSectionTitle(
    title: String,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

@Composable
fun VideoPane(item: MediaItem) {
    val context = LocalContext.current
    val player = remember(item.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(PlayerMediaItem.fromUri(item.uri))
            prepare()
            playWhenReady = false
        }
    }

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = true
                this.player = player
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

private fun chunkIntoRows(
    categories: List<CategorySummary>,
    columns: Int,
): List<List<CategorySummary?>> {
    val rows = mutableListOf<List<CategorySummary?>>()
    var index = 0
    while (index < categories.size) {
        val row = MutableList<CategorySummary?>(columns) { null }
        repeat(columns) { column ->
            if (index + column < categories.size) {
                row[column] = categories[index + column]
            }
        }
        rows += row
        index += columns
    }
    return rows
}

