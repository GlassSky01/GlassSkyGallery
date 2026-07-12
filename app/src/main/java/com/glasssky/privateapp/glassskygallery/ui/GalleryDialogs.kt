@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.glassskygallery.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.glasssky.privateapp.glassskygallery.data.db.TagEntity
import com.glasssky.privateapp.glassskygallery.data.db.TagGroupEntity
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import com.glasssky.privateapp.glassskygallery.data.model.TagGroupSection

private const val TAG_ACTION_FEEDBACK_DURATION_MS = 1000
private val TagActionFeedbackStartColor = Color(0xFF000000)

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
    var createTagGroupVisible by rememberSaveable { mutableStateOf(false) }
    var createTagForGroupId by rememberSaveable { mutableStateOf<Long?>(null) }
    val groupedSections = remember(snapshot.tagGroups, snapshot.tags, searchQuery) {
        snapshot.groupedTags().map { section ->
            section.copy(tags = section.tags.filter {
                searchQuery.isBlank() || it.name.contains(searchQuery.trim(), ignoreCase = true)
            })
        }.filter { it.tags.isNotEmpty() || searchQuery.isBlank() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("搜索标签") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Black,
                        unfocusedBorderColor = Color.Black,
                    ),
                )
                if (onCreateTagGroup != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { createTagGroupVisible = true },
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFFC0C0C0)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("新建标签组", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = Color.Black)
                            Text("+")
                        }
                    }
                }
                groupedSections.forEach { section ->
                    GroupedTagFlow(
                        section = section,
                        selectedIds = selected,
                        onToggle = { tagId -> selected = toggleSelection(selected, tagId) },
                        onCreateTag = if (onCreateTag != null) {
                            { createTagForGroupId = section.group.id }
                        } else null,
                    )
                }
                if (groupedSections.isEmpty()) Text("还没有符合条件的标签。")
            }
        },
        confirmButton = {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selected = emptySet() }) { Text("清空") }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                TextButton(onClick = { onSave(selected) }) { Text("保存") }
            }
        },
    )

    if (createTagGroupVisible && onCreateTagGroup != null) {
        InlineCreateDialog(
            title = "新建标签组",
            hint = "标签组名称",
            onDismiss = { createTagGroupVisible = false },
            onCreate = { name -> onCreateTagGroup(name) { if (it.isSuccess) createTagGroupVisible = false } },
        )
    }
    val targetGroupId = createTagForGroupId
    if (targetGroupId != null && onCreateTag != null) {
        InlineCreateDialog(
            title = "新建标签",
            hint = "标签名称",
            onDismiss = { createTagForGroupId = null },
            onCreate = { name ->
                onCreateTag(name, targetGroupId) { result ->
                    result.getOrNull()?.let { newTagId ->
                        selected = selected + newTagId
                        createTagForGroupId = null
                    }
                }
            },
        )
    }
}

@Composable
fun InlineCreateDialog(
    title: String,
    hint: String,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var value by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    placeholder = { Text(hint) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                Button(onClick = { onCreate(value.trim()) }, enabled = value.isNotBlank()) { Text("创建") }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
@Composable
fun GroupedTagFlow(
    section: TagGroupSection,
    selectedIds: Set<Long>,
    onToggle: (Long) -> Unit,
    onCreateTag: (() -> Unit)? = null,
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
            if (onCreateTag != null) {
                SelectableTagChip(label = "+", selected = false, onClick = onCreateTag)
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
    onCreateTag: (String, Long, (Result<Long>) -> Unit) -> Unit,
    onRenameTag: (Long, String) -> Unit,
    onMoveTag: (Long, Long) -> Unit,
    onDeleteTag: (Long) -> Unit,
    onRenameGroup: (Long, String) -> Unit,
    onDeleteGroup: (Long) -> Unit,
    onReorderGroups: (List<Long>) -> Unit,
    onMoveAndReorderTag: (Long, Long, List<Long>) -> Unit,
) {
    var target by remember { mutableStateOf<TagManagementTarget?>(null) }
    var renameTarget by remember { mutableStateOf<TagManagementTarget?>(null) }
    var deleteTarget by remember { mutableStateOf<TagManagementTarget?>(null) }
    var moveTarget by remember { mutableStateOf<TagEntity?>(null) }
    var createGroup by rememberSaveable { mutableStateOf(false) }
    var createTagGroupId by rememberSaveable { mutableStateOf<Long?>(null) }
    var collapsedGroupIds by rememberSaveable { mutableStateOf(setOf<Long>()) }
    var feedbackKey by remember { mutableStateOf<String?>(null) }
    var feedbackToken by remember { mutableIntStateOf(0) }
    var groups by remember { mutableStateOf(snapshot.tagGroups.sortedWith(compareBy<TagGroupEntity> { it.sortOrder }.thenBy { it.id })) }
    var tags by remember { mutableStateOf(snapshot.tags.sortedWith(compareBy<TagEntity> { it.sortOrder }.thenBy { it.id })) }
    LaunchedEffect(snapshot.tagGroups) {
        groups = snapshot.tagGroups.sortedWith(compareBy<TagGroupEntity> { it.sortOrder }.thenBy { it.id })
    }
    LaunchedEffect(snapshot.tags) {
        tags = snapshot.tags.sortedWith(compareBy<TagEntity> { it.sortOrder }.thenBy { it.id })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("标签管理") },
        text = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(12.dp),
            ) {
                LazyColumn(
                    state = rememberLazyListState(),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                item(key = "create-group") {
                    CreateTagGroupRow(onClick = { createGroup = true })
                }
                groups.forEach { group ->
                    item(key = "group-${group.id}") {
                        TagManagementGroupRow(
                            group = group,
                            collapsed = group.id in collapsedGroupIds,
                            feedbackToken = feedbackToken.takeIf { feedbackKey == "group-${group.id}" } ?: 0,
                            onClick = { target = TagManagementTarget.Group(group) },
                            onToggle = {
                                collapsedGroupIds = if (group.id in collapsedGroupIds) {
                                    collapsedGroupIds - group.id
                                } else collapsedGroupIds + group.id
                            },
                        )
                    }
                    if (group.id !in collapsedGroupIds) {
                        val groupTags = tags.filter { it.groupId == group.id }
                        items(groupTags, key = { tag -> "tag-${tag.id}" }) { tag ->
                            TagManagementTagRow(
                                tag = tag,
                                cover = snapshot.libraryMedia.firstOrNull {
                                    snapshot.tagsOf(it.id).any { item -> item.id == tag.id }
                                },
                                count = snapshot.tagUsageCount(tag.id),
                                feedbackToken = feedbackToken.takeIf { feedbackKey == "tag-${tag.id}" } ?: 0,
                                onClick = { target = TagManagementTarget.Tag(tag) },
                            )
                        }
                        item(key = "create-tag-${group.id}") {
                            CreateTagRow(onClick = { createTagGroupId = group.id })
                        }
                    }
                }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )

    when (val currentTarget = target) {
        is TagManagementTarget.Group -> ActionChoiceDialog(
            title = currentTarget.group.name,
            actions = buildList {
                val index = groups.indexOfFirst { it.id == currentTarget.group.id }
                if (index > 0) add("上移" to {
                    val reordered = groups.toMutableList()
                    val moved = reordered.removeAt(index)
                    reordered.add(index - 1, moved)
                    groups = reordered
                    onReorderGroups(reordered.map { it.id })
                    feedbackKey = "group-${currentTarget.group.id}"
                    feedbackToken++
                })
                add("重命名" to { renameTarget = currentTarget })
                if (!currentTarget.group.isDefault) add("删除" to { deleteTarget = currentTarget })
            },
            onDismiss = { target = null },
            onActionChosen = { it(); target = null },
            blackOptionBorders = true,
        )
        is TagManagementTarget.Tag -> ActionChoiceDialog(
            title = currentTarget.tag.name,
            actions = buildList {
                val groupTags = tags.filter { it.groupId == currentTarget.tag.groupId }
                val index = groupTags.indexOfFirst { it.id == currentTarget.tag.id }
                if (index > 0) add("上移" to {
                    val reordered = groupTags.toMutableList()
                    val moved = reordered.removeAt(index)
                    reordered.add(index - 1, moved)
                    tags = tags.filterNot { it.groupId == currentTarget.tag.groupId } + reordered
                    onMoveAndReorderTag(currentTarget.tag.id, currentTarget.tag.groupId, reordered.map { it.id })
                    feedbackKey = "tag-${currentTarget.tag.id}"
                    feedbackToken++
                })
                add("重命名" to { renameTarget = currentTarget })
                add("修改组" to { moveTarget = currentTarget.tag })
                add("删除" to { deleteTarget = currentTarget })
            },
            onDismiss = { target = null },
            onActionChosen = { it(); target = null },
            blackOptionBorders = true,
        )
        null -> Unit
    }
    when (val currentDelete = deleteTarget) {
        is TagManagementTarget.Group -> ConfirmDialog(
            title = "删除标签组",
            body = "确认删除组:${currentDelete.group.name}?\n删除标签组会一并删除包含的所有标签",
            confirmText = "删除",
            onDismiss = { deleteTarget = null },
            onConfirm = {
                onDeleteGroup(currentDelete.group.id)
                deleteTarget = null
            },
        )
        is TagManagementTarget.Tag -> ConfirmDialog(
            title = "删除标签",
            body = "确认删除标签:${currentDelete.tag.name}?",
            confirmText = "删除",
            onDismiss = { deleteTarget = null },
            onConfirm = {
                onDeleteTag(currentDelete.tag.id)
                deleteTarget = null
            },
        )
        null -> Unit
    }
    when (val currentRename = renameTarget) {
        is TagManagementTarget.Group -> NameInputDialog(
            title = "重命名标签组", hint = "输入新的标签组名称", confirmText = "保存",
            initialValue = currentRename.group.name, onDismiss = { renameTarget = null },
            onConfirm = {
                onRenameGroup(currentRename.group.id, it)
                feedbackKey = "group-${currentRename.group.id}"
                feedbackToken++
                renameTarget = null
            },
        )
        is TagManagementTarget.Tag -> NameInputDialog(
            title = "重命名标签", hint = "输入新的标签名称", confirmText = "保存",
            initialValue = currentRename.tag.name, onDismiss = { renameTarget = null },
            onConfirm = {
                onRenameTag(currentRename.tag.id, it)
                feedbackKey = "tag-${currentRename.tag.id}"
                feedbackToken++
                renameTarget = null
            },
        )
        null -> Unit
    }
    moveTarget?.let { tag ->
        MoveTagDialog(
            tag = tag,
            groups = groups,
            onDismiss = { moveTarget = null },
            onMove = { groupId ->
                onMoveTag(tag.id, groupId)
                feedbackKey = "tag-${tag.id}"
                feedbackToken++
                moveTarget = null
            },
        )
    }
    if (createGroup) {
        InlineCreateDialog(
            title = "新建标签组", hint = "标签组名称", onDismiss = { createGroup = false },
            onCreate = { name -> onCreateTagGroup(name) { if (it.isSuccess) createGroup = false } },
        )
    }
    val targetCreateGroupId = createTagGroupId
    if (targetCreateGroupId != null) {
        InlineCreateDialog(
            title = "新建标签", hint = "标签名称", onDismiss = { createTagGroupId = null },
            onCreate = { name -> onCreateTag(name, targetCreateGroupId) { if (it.isSuccess) createTagGroupId = null } },
        )
    }
}

@Composable
private fun CreateTagGroupRow(onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color(0xFFC0C0C0)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("新建标签组", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), color = Color.Black)
            IconButton(onClick = onClick) {
                Icon(Icons.Rounded.Add, contentDescription = "新建标签组")
            }
        }
    }
}

@Composable
private fun CreateTagRow(onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
            Text("新建标签", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
fun TagManagementGroupRow(
    group: TagGroupEntity,
    collapsed: Boolean,
    feedbackToken: Int,
    onClick: () -> Unit,
    onToggle: () -> Unit,
) {
    val borderProgress = remember { Animatable(0f) }
    LaunchedEffect(feedbackToken) {
        if (feedbackToken > 0) {
            borderProgress.snapTo(1f)
            borderProgress.animateTo(0f, animationSpec = tween(TAG_ACTION_FEEDBACK_DURATION_MS))
        }
    }
    val borderColor = lerp(Color(0xFFC0C0C0), TagActionFeedbackStartColor, borderProgress.value)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(group.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), color=Color.Black)
            IconButton(onClick = onToggle) {
                Icon(if (collapsed) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = if (collapsed) "展开" else "收起")
            }
        }
    }
}

@Composable
fun TagManagementTagRow(
    tag: TagEntity,
    cover: MediaItem?,
    count: Int,
    feedbackToken: Int,
    onClick: () -> Unit,
) {
    val originalBorderColor = MaterialTheme.colorScheme.outline
    val borderProgress = remember { Animatable(0f) }
    LaunchedEffect(feedbackToken) {
        if (feedbackToken > 0) {
            borderProgress.snapTo(1f)
            borderProgress.animateTo(0f, animationSpec = tween(TAG_ACTION_FEEDBACK_DURATION_MS))
        }
    }
    val borderColor = lerp(originalBorderColor, TagActionFeedbackStartColor, borderProgress.value)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) MediaThumbnail(cover, tag.name, Modifier.fillMaxSize())
                else Icon(Icons.Rounded.Edit, contentDescription = null)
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
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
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
            title = "新建图集",
            hint = "输入图集名称",
            confirmText = "创建",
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
        Text("新建图集", fontWeight = FontWeight.Medium)
        Text("创建", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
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
                Text("取消")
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
                Text("取消")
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
    blackOptionBorders: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { (label, action) ->
                    if (blackOptionBorders) {
                        OutlinedButton(
                            onClick = { onActionChosen(action) },
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, Color.Black),
                        ) {
                            Text(label)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onActionChosen(action) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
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
        title = { Text("详细信息") },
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
                Text("关闭")
            }
        },
    )
}
