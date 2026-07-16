@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.glasssky.privateapp.glassskygallery.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.glasssky.privateapp.glassskygallery.data.db.TagEntity
import com.glasssky.privateapp.glassskygallery.data.model.LibrarySnapshot
import com.glasssky.privateapp.glassskygallery.data.model.MediaItem
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortDirection
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortField
import com.glasssky.privateapp.glassskygallery.data.repo.MediaSortPreference
import kotlin.math.roundToInt

private const val DETAIL_TOP_BAR_TEXT_SCALE = 1.2f

@Composable
fun MainTopBar(
    title: String,
    onImportMigration: () -> Unit,
    onExportMigration: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { expanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "更多")
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("导入迁移包") },
                        onClick = {
                            expanded = false
                            onImportMigration()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("导出迁移包") },
                        onClick = {
                            expanded = false
                            onExportMigration()
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun BottomNavigationBar(
    currentTab: BottomTab,
    onSwitchTab: (BottomTab) -> Unit,
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.navigationBarsPadding(),
    ) {
        listOf(
            Triple(BottomTab.Images, Icons.Rounded.Image, "图片"),
            Triple(BottomTab.Albums, Icons.Rounded.Collections, "图集"),
            Triple(BottomTab.Categories, Icons.Rounded.Edit, "分类"),
        ).forEach { (tab, icon, label) ->
            NavigationBarItem(
                selected = currentTab == tab,
                onClick = { onSwitchTab(tab) },
                icon = { Icon(icon, contentDescription = label) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
fun SearchPanel(
    snapshot: LibrarySnapshot,
    anyTags: Set<Long>,
    allTags: Set<Long>,
    excludedTags: Set<Long>,
    resultCount: Int,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenAnyPicker: () -> Unit,
    onOpenAllPicker: () -> Unit,
    onOpenExcludedPicker: () -> Unit,
    onViewResults: () -> Unit,
) {
    Surface(
        modifier = Modifier.padding(horizontal = 12.dp),
        color = MaterialTheme.colorScheme.surface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "标签查找",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "$resultCount 项",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(),
                exit = shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SearchTagSummaryRow(
                        title = "存在",
                        tags = anyTags.mapNotNull { id -> snapshot.tags.find { it.id == id } },
                        onClick = onOpenAnyPicker,
                    )
                    SearchTagSummaryRow(
                        title = "都包含",
                        tags = allTags.mapNotNull { id -> snapshot.tags.find { it.id == id } },
                        onClick = onOpenAllPicker,
                    )
                    SearchTagSummaryRow(
                        title = "排除",
                        tags = excludedTags.mapNotNull { id -> snapshot.tags.find { it.id == id } },
                        onClick = onOpenExcludedPicker,
                    )
                    OutlinedButton(
                        onClick = onViewResults,
                        enabled = resultCount > 0,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("查看")
                    }
                }
            }
        }
    }
}

@Composable
fun SearchTagSummaryRow(
    title: String,
    tags: List<TagEntity>,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline,
                androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontWeight = FontWeight.Medium, modifier = Modifier.width(56.dp))
        if (tags.isEmpty()) {
            Text("未选择", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tags.forEach { tag ->
                    AssistChip(onClick = onClick, label = { Text(tag.name) })
                }
            }
        }
        if (tags.isEmpty()) {
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
fun AlbumTopBar(
    title: String,
    count: Int,
    searchMode: Boolean,
    searchQuery: String,
    coverPickMode: Boolean,
    allowAlbumActions: Boolean,
    allowDeduplication: Boolean,
    editable: Boolean,
    expanded: Boolean,
    sortPreference: MediaSortPreference,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleExpanded: () -> Unit,
    onDismissMenu: () -> Unit,
    onSelect: () -> Unit,
    onSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onDeduplicate: () -> Unit,
    onChangeCover: () -> Unit,
    onRename: () -> Unit,
    onSortField: (MediaSortField) -> Unit,
) {
    var sortExpanded by rememberSaveable { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(searchMode) {
        if (searchMode) searchFocusRequester.requestFocus()
    }
    LaunchedEffect(expanded) {
        if (!expanded) sortExpanded = false
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回")
            }
            if (searchMode) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFocusRequester),
                    singleLine = true,
                    placeholder = { Text("搜索图片名称") },
                )
            } else {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("$count 项", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (coverPickMode) {
                Text(
                    text = "请选择封面",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新相册")
            }
            Box {
                IconButton(onClick = onToggleExpanded) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "更多")
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = onDismissMenu,
                ) {
                    if (editable) {
                        DropdownMenuItem(text = { Text("选择") }, onClick = onSelect)
                    }
                    if (!searchMode) {
                        DropdownMenuItem(text = { Text("搜索") }, onClick = onSearch)
                    }
                    if (allowDeduplication) {
                        DropdownMenuItem(text = { Text("去重") }, onClick = onDeduplicate)
                    }
                    DropdownMenuItem(
                        text = { Text("排序<>") },
                        onClick = { sortExpanded = !sortExpanded },
                    )
                    if (sortExpanded) {
                        MediaSortField.entries.forEach { field ->
                            val selected = sortPreference.field == field
                            val selectedColor = Color(0xFF2D7CFF)
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = field.label,
                                            modifier = Modifier.weight(1f),
                                            color = if (selected) selectedColor else MaterialTheme.colorScheme.onSurface,
                                        )
                                        if (selected) {
                                            Icon(
                                                imageVector = if (sortPreference.direction == MediaSortDirection.Descending) {
                                                    Icons.Rounded.KeyboardArrowDown
                                                } else {
                                                    Icons.Rounded.KeyboardArrowUp
                                                },
                                                contentDescription = if (sortPreference.direction == MediaSortDirection.Descending) "递减" else "递增",
                                                tint = selectedColor,
                                            )
                                        }
                                    }
                                },
                                onClick = { onSortField(field) },
                            )
                        }
                    }
                    if (allowAlbumActions) {
                        DropdownMenuItem(text = { Text("更换图集封面") }, onClick = onChangeCover)
                        DropdownMenuItem(text = { Text("重命名图集") }, onClick = onRename)
                    }
                }
            }
        }
    }
}

@Composable
fun SelectionTopBar(
    selectedCount: Int,
    totalCount: Int,
    onCancel: () -> Unit,
    onSelectAll: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) { Text("取消") }
            Spacer(Modifier.weight(1f))
            Text("已选择 $selectedCount 项")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onSelectAll) {
                Text(if (selectedCount == totalCount && totalCount > 0) "取消全选" else "全选")
            }
        }
    }
}

@Composable
fun SelectionActionBar(
    enabled: Boolean,
    allowImport: Boolean = false,
    onImport: () -> Unit = {},
    onTag: () -> Unit,
    onDelete: () -> Unit,
    onShallowCopy: () -> Unit,
    onDeepCopy: () -> Unit,
    onCompress: () -> Unit,
) {
    var moreMenu by rememberSaveable { mutableStateOf(false) }
    BottomActionSurface(
        modifier = Modifier.navigationBarsPadding(),
    ) {
        if (allowImport) {
            ActionBarButton(
                icon = Icons.Rounded.Image,
                label = "导入",
                enabled = enabled,
                modifier = Modifier.weight(1f),
                onClick = onImport,
            )
        }
        ActionBarButton(
            icon = Icons.Rounded.Edit,
            label = "分类",
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = onTag,
        )
        ActionBarButton(
            icon = Icons.Rounded.Delete,
            label = "删除",
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = onDelete,
        )
        Box(modifier = Modifier.weight(1f)) {
            ActionBarButton(
                icon = Icons.Rounded.MoreVert,
                label = "更多",
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                onClick = { moreMenu = true },
            )
            DropdownMenu(
                expanded = moreMenu,
                onDismissRequest = { moreMenu = false },
            ) {
                DropdownMenuItem(
                    text = { Text("浅拷贝到图集") },
                    onClick = {
                        moreMenu = false
                        onShallowCopy()
                    },
                )
                DropdownMenuItem(
                    text = { Text("深拷贝到图集") },
                    onClick = {
                        moreMenu = false
                        onDeepCopy()
                    },
                )
                DropdownMenuItem(
                    text = { Text("压缩原图") },
                    onClick = {
                        moreMenu = false
                        onCompress()
                    },
                )
            }
        }
    }
}

@Composable
fun DetailTopBar(
    modifier: Modifier,
    timestamp: String,
    onBack: () -> Unit,
    selected: Boolean? = null,
    onToggleSelected: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
        }
        Text(
            text = timestamp,
            color = Color.White,
            fontSize = MaterialTheme.typography.bodyLarge.fontSize * DETAIL_TOP_BAR_TEXT_SCALE,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected != null && onToggleSelected != null) {
            SelectionCornerButton(
                selected = selected,
                modifier = Modifier.size(34.dp),
                onClick = onToggleSelected,
            )
        }
    }
}

@Composable
fun DetailActionBar(
    currentItem: MediaItem,
    allowImport: Boolean,
    onImport: () -> Unit,
    onTag: () -> Unit,
    onDelete: () -> Unit,
    onShallowCopy: () -> Unit,
    onDeepCopy: () -> Unit,
    onRename: () -> Unit,
    onInfo: () -> Unit,
) {
    var expanded by rememberSaveable(currentItem.id) { mutableStateOf(false) }
    BottomActionSurface(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Black.copy(alpha = 0.28f),
        showBorder = false,
    ) {
        ActionBarButton(
            icon = Icons.Rounded.Edit,
            label = "分类",
            tint = Color.White,
            modifier = Modifier.weight(1f),
            onClick = onTag,
        )
        ActionBarButton(
            icon = Icons.Rounded.Delete,
            label = "删除",
            tint = Color.White,
            modifier = Modifier.weight(1f),
            onClick = onDelete,
        )
        Box(modifier = Modifier.weight(1f)) {
            ActionBarButton(
                icon = Icons.Rounded.MoreVert,
                label = "更多",
                tint = Color.White,
                modifier = Modifier.fillMaxWidth(),
                onClick = { expanded = true },
            )
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("浅拷贝到图集") },
                    onClick = {
                        expanded = false
                        onShallowCopy()
                    },
                )
                DropdownMenuItem(
                    text = { Text("深拷贝到图集") },
                    onClick = {
                        expanded = false
                        onDeepCopy()
                    },
                )
                DropdownMenuItem(
                    text = { Text("重命名") },
                    onClick = {
                        expanded = false
                        onRename()
                    },
                )
                if (allowImport) {
                    DropdownMenuItem(
                        text = { Text("导入") },
                        onClick = {
                            expanded = false
                            onImport()
                        },
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text("详细信息") },
                        onClick = {
                            expanded = false
                            onInfo()
                        },
                    )
                }
            }
        }
        if (allowImport) {
            ActionBarButton(
                icon = Icons.Rounded.MoreVert,
                label = "详细信息",
                tint = Color.White,
                modifier = Modifier.weight(1f),
                onClick = onInfo,
            )
        }
    }
}

@Composable
fun ReadOnlyDetailActionBar(
    allowImport: Boolean,
    onImport: () -> Unit,
    onInfo: () -> Unit,
) {
    BottomActionSurface(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Black.copy(alpha = 0.28f),
        showBorder = false,
    ) {
        if (allowImport) {
            ActionBarButton(
                icon = Icons.Rounded.Image,
                label = "导入",
                tint = Color.White,
                modifier = Modifier.weight(1f),
                onClick = onImport,
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        ActionBarButton(
            icon = Icons.Rounded.MoreVert,
            label = "详细信息",
            tint = Color.White,
            modifier = Modifier.weight(1f),
            onClick = onInfo,
        )
    }
}

@Composable
fun BusyOverlay(
    title: String,
    completed: Int,
    total: Int,
    onCancel: () -> Unit,
) {
    var minimized by rememberSaveable { mutableStateOf(false) }
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    var offsetX by rememberSaveable { mutableFloatStateOf(0f) }
    var offsetY by rememberSaveable { mutableFloatStateOf(0f) }
    var panelHeightPx by rememberSaveable { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val dragModifier = Modifier
        .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
        .pointerInput(Unit) {
            detectDragGestures { change, dragAmount ->
                change.consume()
                offsetX += dragAmount.x
                offsetY += dragAmount.y
            }
        }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        if (minimized) {
            Surface(
                modifier = Modifier
                    .offset {
                        val rightOffset = with(density) { 100.dp.toPx() }
                        val topOffset = -panelHeightPx / 2f + with(density) { 30.dp.toPx() }
                        IntOffset((offsetX + rightOffset).roundToInt(), (offsetY + topOffset).roundToInt())
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            offsetX += dragAmount.x
                            offsetY += dragAmount.y
                        }
                    },
                shape = androidx.compose.foundation.shape.CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                IconButton(onClick = { minimized = false }) {
                    Icon(Icons.Rounded.Add, contentDescription = "展开进度")
                }
            }
        } else {
            Surface(
                modifier = dragModifier.width(260.dp).onSizeChanged { panelHeightPx = it.height.toFloat() },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { minimized = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Remove, contentDescription = "最小化进度")
                        }
                    }
                    val progress = if (total > 0) completed.toFloat() / total else 0f
                    if (total > 0) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "${(progress * 100).roundToInt().coerceIn(0, 100)}%",
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "准备中",
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { confirmCancel = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "取消当前操作")
                        }
                    }
                }
            }
        }
    }
    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text("取消当前操作？") },
            text = { Text("已经生成的文件会保留，尚未处理的内容将停止。") },
            confirmButton = {
                TextButton(onClick = { confirmCancel = false; onCancel() }) { Text("确认取消") }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancel = false }) { Text("继续加载") }
            },
        )
    }
}
@Composable
fun BottomActionSurface(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    showBorder: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        border = if (showBorder) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
fun ActionBarButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val resolvedTint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        tint != Color.Unspecified -> tint
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier = modifier
            .combinedClickable(
                enabled = enabled,
                onClick = onClick,
                onLongClick = {},
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = label, tint = resolvedTint)
        Text(label, color = resolvedTint, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun SectionTitle(
    title: String,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}
