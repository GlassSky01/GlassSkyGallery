@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.classifygallery.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.glasssky.privateapp.classifygallery.data.db.TagEntity
import com.glasssky.privateapp.classifygallery.data.db.TagGroupEntity
import com.glasssky.privateapp.classifygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.classifygallery.data.model.MediaItem
import com.glasssky.privateapp.classifygallery.data.model.TagGroupSection

@Composable
fun TagPickerDialog(
    title: String,
    snapshot: LibrarySnapshot,
    initialSelected: Set<Long>,
    onDismiss: () -> Unit,
    onSave: (Set<Long>) -> Unit,
    onCreateTag: ((String, Long, (Result<Long>) -> Unit) -> Unit)?,
    onCreateTagGroup: ((String, (Result<Long>) -> Unit) -> Unit)?,
) {
    var selected by remember(initialSelected) { mutableStateOf(initialSelected) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var newTagName by rememberSaveable { mutableStateOf("") }
    var newGroupName by rememberSaveable { mutableStateOf("") }
    var selectedGroupId by rememberSaveable {
        mutableStateOf(snapshot.tagGroups.firstOrNull { it.isDefault }?.id ?: snapshot.tagGroups.firstOrNull()?.id ?: 0L)
    }
    var groupMenuExpanded by rememberSaveable { mutableStateOf(false) }

    val groupedSections = remember(snapshot.tagGroups, snapshot.tags, searchQuery) {
        snapshot.groupedTags().map { section ->
            section.copy(
                tags = section.tags.filter {
                    searchQuery.isBlank() || it.name.contains(searchQuery.trim(), ignoreCase = true)
                },
            )
        }.filter { it.tags.isNotEmpty() || searchQuery.isBlank() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("鎼滅储鏍囩") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (groupedSections.isEmpty()) {
                    Text("还没有符合条件的标签。")
                    Text("还没有符合条件的标签。")
                    groupedSections.forEach { section ->
                        GroupedTagFlow(
                            section = section,
                            selectedIds = selected,
                            onToggle = { tagId -> selected = toggleSelection(selected, tagId) },
                        )
                    }
                }
                if (onCreateTag != null && onCreateTagGroup != null) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color.Black),
                    )
                    Box {
                        OutlinedButton(
                            onClick = { groupMenuExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(snapshot.tagGroups.firstOrNull { it.id == selectedGroupId }?.name ?: "榛樿")
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Rounded.ExpandMore, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = groupMenuExpanded,
                            onDismissRequest = { groupMenuExpanded = false },
                        ) {
                            snapshot.tagGroups.forEach { group ->
                                DropdownMenuItem(
                                    text = { Text(group.name) },
                                    onClick = {
                                        selectedGroupId = group.id
                                        groupMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = newTagName,
                            onValueChange = { newTagName = it },
                            label = { Text("鏂板缓鏍囩") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                val value = newTagName.trim()
                                if (value.isNotBlank()) {
                                    onCreateTag(value, selectedGroupId) { result ->
                                        if (result.isSuccess) {
                                            newTagName = ""
                                        }
                                    }
                                }
                            },
                            enabled = newTagName.isNotBlank(),
                        ) {
                            Text("鍒涘缓")
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = newGroupName,
                            onValueChange = { newGroupName = it },
                            label = { Text("新建标签组") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                val value = newGroupName.trim()
                                if (value.isNotBlank()) {
                                    onCreateTagGroup(value) { result ->
                                        if (result.isSuccess) {
                                            selectedGroupId = result.getOrNull() ?: selectedGroupId
                                            newGroupName = ""
                                        }
                                    }
                                }
                            },
                            enabled = newGroupName.isNotBlank(),
                        ) {
                            Text("创建组")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selected) }) {
                Text("淇濆瓨")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("鍙栨秷")
            }
        },
    )
}

@Composable
fun GroupedTagFlow(
    section: TagGroupSection,
    selectedIds: Set<Long>,
    onToggle: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "${section.group.name}:",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            section.tags.forEach { tag ->
                SelectableTagChip(
                    label = tag.name,
                    selected = selectedIds.contains(tag.id),
                    onClick = { onToggle(tag.id) },
                )
            }
        }
    }
}

@Composable
fun SelectableTagChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (selected) Color(0xFF2D7CFF) else Color(0xFFF0F0F0),
        border = BorderStroke(1.dp, Color.Black),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else Color.Black,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}

@Composable
fun TagManagementDialog(
    snapshot: LibrarySnapshot,
    onDismiss: () -> Unit,
    onCreateTagGroup: (String, (Result<Long>) -> Unit) -> Unit,
    onRenameTag: (Long, String) -> Unit,
    onMoveTag: (Long, Long) -> Unit,
    onDeleteTag: (Long) -> Unit,
    onRenameGroup: (Long, String) -> Unit,
    onDeleteGroup: (Long) -> Unit,
) {
    var target by remember { mutableStateOf<TagManagementTarget?>(null) }
    var renameTarget by remember { mutableStateOf<TagManagementTarget?>(null) }
    var moveTarget by remember { mutableStateOf<TagEntity?>(null) }
    var newGroupName by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("鏍囩绠＄悊") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newGroupName,
                        onValueChange = { newGroupName = it },
                        label = { Text("新建标签组") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    OutlinedButton(
                        onClick = {
                            val value = newGroupName.trim()
                            if (value.isNotBlank()) {
                                onCreateTagGroup(value) {
                                    if (it.isSuccess) {
                                        newGroupName = ""
                                    }
                                }
                            }
                        },
                        enabled = newGroupName.isNotBlank(),
                    ) {
                        Text("鍒涘缓")
                    }
                }
                snapshot.groupedTags().forEach { section ->
                    TagManagementGroupRow(
                        group = section.group,
                        onLongPress = { target = TagManagementTarget.Group(section.group) },
                    )
                    section.tags.forEach { tag ->
                        TagManagementTagRow(
                            tag = tag,
                            cover = snapshot.libraryMedia.firstOrNull { snapshot.tagsOf(it.id).any { item -> item.id == tag.id } },
                            count = snapshot.tagUsageCount(tag.id),
                            onLongPress = { target = TagManagementTarget.Tag(tag) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("鍏抽棴")
            }
        },
    )

    when (val currentTarget = target) {
        is TagManagementTarget.Group -> {
            ActionChoiceDialog(
                title = currentTarget.group.name,
                actions = buildList {
                    add("重命名" to { renameTarget = currentTarget })
                    if (!currentTarget.group.isDefault) {
                        add("鍒犻櫎" to { onDeleteGroup(currentTarget.group.id) })
                    }
                },
                onDismiss = { target = null },
                onActionChosen = {
                    it()
                    target = null
                },
            )
        }

        is TagManagementTarget.Tag -> {
            ActionChoiceDialog(
                title = currentTarget.tag.name,
                actions = listOf(
                    "重命名" to { renameTarget = currentTarget },
                    "修改组" to { moveTarget = currentTarget.tag },
                    "鍒犻櫎" to { onDeleteTag(currentTarget.tag.id) },
                ),
                onDismiss = { target = null },
                onActionChosen = {
                    it()
                    target = null
                },
            )
        }

        null -> Unit
    }

    when (val currentRename = renameTarget) {
        is TagManagementTarget.Group -> NameInputDialog(
            title = "閲嶅懡鍚嶆爣绛剧粍",
            hint = "输入新的标签组名称",
            confirmText = "淇濆瓨",
            initialValue = currentRename.group.name,
            onDismiss = { renameTarget = null },
            onConfirm = {
                onRenameGroup(currentRename.group.id, it)
                renameTarget = null
            },
        )

        is TagManagementTarget.Tag -> NameInputDialog(
            title = "重命名标签",
            hint = "杈撳叆鏂扮殑鏍囩鍚嶇О",
            confirmText = "淇濆瓨",
            initialValue = currentRename.tag.name,
            onDismiss = { renameTarget = null },
            onConfirm = {
                onRenameTag(currentRename.tag.id, it)
                renameTarget = null
            },
        )

        null -> Unit
    }

    moveTarget?.let { tag ->
        MoveTagDialog(
            tag = tag,
            groups = snapshot.tagGroups,
            onDismiss = { moveTarget = null },
            onMove = { groupId ->
                onMoveTag(tag.id, groupId)
                moveTarget = null
            },
        )
    }
}

@Composable
fun TagManagementGroupRow(
    group: TagGroupEntity,
    onLongPress: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = {}, onLongClick = onLongPress)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (group.isDefault) "${group.name}" else group.name,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun TagManagementTagRow(
    tag: TagEntity,
    cover: MediaItem?,
    count: Int,
    onLongPress: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = {}, onLongClick = onLongPress)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    AsyncImage(
                        model = cover.uri,
                        contentDescription = tag.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(Icons.Rounded.Edit, contentDescription = null)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(tag.name, fontWeight = FontWeight.Medium)
                Text("$count 张", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun MoveTagDialog(
    tag: TagEntity,
    groups: List<TagGroupEntity>,
    onDismiss: () -> Unit,
    onMove: (Long) -> Unit,
) {
    var selectedGroupId by rememberSaveable { mutableStateOf(tag.groupId) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改组") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEach { group ->
                    OutlinedButton(
                        onClick = { selectedGroupId = group.id },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(
                            1.dp,
                            if (selectedGroupId == group.id) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                        ),
                    ) {
                        Text(group.name)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onMove(selectedGroupId) }) {
                Text("淇濆瓨")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("鍙栨秷")
            }
        },
    )
}

@Composable
fun CopyToAlbumSheet(
    snapshot: LibrarySnapshot,
    onDismiss: () -> Unit,
    onCopyToAlbum: (String) -> Unit,
) {
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    val albums = snapshot.albums()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle(title = "复制到图集")
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 154.dp * 4),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "new-album") {
                    NewAlbumCard(onClick = { showCreateDialog = true })
                }
                items(albums, key = { it.key }) { album ->
                    AlbumCard(
                        title = album.title,
                        count = album.count,
                        cover = album.cover,
                        onClick = { onCopyToAlbum(album.title) },
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        NameInputDialog(
            title = "鏂板缓鍥鹃泦",
            hint = "杈撳叆鍥鹃泦鍚嶇О",
            confirmText = "鍒涘缓",
            onDismiss = { showCreateDialog = false },
            onConfirm = {
                onCopyToAlbum(it)
                showCreateDialog = false
            },
        )
    }
}

@Composable
fun NewAlbumCard(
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
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(102.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFF0F0F0)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE2E2E2)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = Color(0xFF555555))
            }
        }
        Text("鏂板缓鍥鹃泦", fontWeight = FontWeight.Medium)
        Text("鍒涘缓", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun NameInputDialog(
    title: String,
    hint: String,
    confirmText: String,
    initialValue: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by rememberSaveable { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(hint) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value.trim()) },
                enabled = value.isNotBlank(),
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("鍙栨秷")
            }
        },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("鍙栨秷")
            }
        },
    )
}

@Composable
fun ActionChoiceDialog(
    title: String,
    actions: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
    onActionChosen: (() -> Unit) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { (label, action) ->
                    OutlinedButton(
                        onClick = { onActionChosen(action) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("鍏抽棴")
            }
        },
    )
}

@Composable
fun InfoDialog(
    info: Map<String, String>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("璇︾粏淇℃伅") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                info.forEach { (label, value) ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(label, fontWeight = FontWeight.SemiBold)
                        Text(value)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("鍏抽棴")
            }
        },
    )
}

