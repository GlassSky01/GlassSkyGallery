@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.glassskygallery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem

@Composable
fun ImportPickerScreen(
    modifier: Modifier,
    snapshot: LibrarySnapshot,
    onBack: () -> Unit,
    onUpdateColumns: (Int) -> Unit,
    onImport: (List<MediaItem>, Set<Long>) -> Unit,
    onPreview: (List<MediaItem>, Int) -> Unit,
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
) {
    var selectedIds by rememberSaveable { mutableStateOf(setOf<Long>()) }
    var selectedAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
    var albumMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var showTagDialog by rememberSaveable { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val gapPx = with(LocalDensity.current) { 1.dp.toPx() }
    val albums = remember(snapshot.deviceMedia) {
        listOf(
            ImportAlbumOption(
                key = null,
                title = "\u56fe\u7247\u4e0e\u89c6\u9891",
                count = snapshot.deviceMedia.size,
                cover = snapshot.deviceMedia.firstOrNull(),
            ),
        ) + snapshot.albums().map { album ->
            ImportAlbumOption(
                key = album.key,
                title = album.title,
                count = album.count,
                cover = album.cover,
            )
        }
    }
    val currentAlbum = albums.firstOrNull { it.key == selectedAlbumKey } ?: albums.first()
    val filteredItems = remember(snapshot.deviceMedia, selectedAlbumKey) {
        snapshot.deviceMedia.filter { item ->
            selectedAlbumKey == null || item.albumKey == selectedAlbumKey
        }
    }
    val selectedItems = remember(filteredItems, selectedIds) {
        filteredItems.filter { it.id in selectedIds }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val unit = maxHeight / 13

        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(unit * 2f)
                    .statusBarsPadding()
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.Close, contentDescription = "\u5173\u95ed")
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { albumMenuExpanded = true },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = currentAlbum.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${currentAlbum.count} \u9879",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Rounded.ExpandMore, contentDescription = null)
                        }

                        DropdownMenu(
                            expanded = albumMenuExpanded,
                            onDismissRequest = { albumMenuExpanded = false },
                        ) {
                            albums.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (option.cover != null) {
                                                    MediaThumbnail(
                                                        item = option.cover,
                                                        contentDescription = option.title,
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentScale = ContentScale.Crop,
                                                    )
                                                } else {
                                                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                                                }
                                            }
                                            Text("${option.title} (${option.count})")
                                        }
                                    },
                                    onClick = {
                                        selectedAlbumKey = option.key
                                        selectedIds = emptySet()
                                        albumMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(unit * 10f)
                    .albumRangeSelectionGesture(
                        editable = true,
                        selectionMode = selectedIds.isNotEmpty(),
                        items = filteredItems,
                        columns = snapshot.imageGridColumns,
                        gapPx = gapPx,
                        listState = listState,
                        selectedIds = selectedIds,
                        onSelectionModeChange = {},
                        onSelectedIdsChange = { selectedIds = it },
                    )
                    .gridColumnResizeGesture(
                        columns = snapshot.imageGridColumns,
                        gapPx = gapPx,
                        onUpdateColumns = onUpdateColumns,
                    ),
                contentPadding = PaddingValues(bottom = 1.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(1.dp),
            ) {
                items(
                    items = chunkIntoRows(filteredItems, snapshot.imageGridColumns),
                    key = { row -> row.joinToString("-") { it?.id?.toString().orEmpty() } },
                ) { row ->
                    MediaRow(
                        row = row,
                        totalColumns = snapshot.imageGridColumns,
                        selectedIds = selectedIds,
                        showSelectionControls = true,
                        gap = 1.dp,
                        onClick = { item, _ ->
                            selectedIds = toggleSelection(selectedIds, item.id)
                        },
                        onLongClick = {},
                        onExpand = { item, _ ->
                            val index = filteredItems.indexOf(item)
                            if (index >= 0) {
                                onPreview(filteredItems, index)
                            }
                        },
                        onToggleSelected = { item ->
                            selectedIds = toggleSelection(selectedIds, item.id)
                        },
                    )
                }
            }

            BottomActionSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(unit)
                    .navigationBarsPadding(),
            ) {
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { showTagDialog = true },
                    enabled = selectedIds.isNotEmpty(),
                ) {
                    Text("\u9009\u62e9")
                }
            }
        }
    }

    if (showTagDialog) {
        TagPickerDialog(
            title = TagMutationMode.Add.title,
            snapshot = snapshot,
            initialSelected = emptySet(),
            onDismiss = { showTagDialog = false },
            onSave = { tagIds ->
                onImport(selectedItems, tagIds)
                showTagDialog = false
            },
            onCreateTag = onCreateTag,
            onCreateTagGroup = onCreateTagGroup,
        )
    }
}
