package app.mihonsy.komga.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mihonsy.komga.data.ShelfStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ShelfSection { ALL, CONTINUE, MINES }

/**
 * 新书架总入口：全部 / 继续 / 我的书架 三分区。
 *
 * - 全部：所有藏书的整理视图（AllBooksTab）
 * - 继续：仅进行中的书（NewContinueTab）
 * - 我的书架：多书架分组，支持新建 / 改名 / 删除 / 加锁 / 隐藏 / 加入成员（MyShelvesTab）
 *
 * 所有数据都是引用，添加走原文件目录，绝不复制文件到私有目录。
 */
@Composable
internal fun NewShelfTab(
    refreshTick: Int,
    onOpenFileTab: () -> Unit,
    onOpenReader: (String, Long?, Long?, Int) -> Unit,
    onOpenLocation: (String) -> Unit,
) {
    var section by rememberSaveable { mutableStateOf(ShelfSection.ALL) }

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = section.ordinal) {
            Tab(
                selected = section == ShelfSection.ALL,
                onClick = { section = ShelfSection.ALL },
                text = { Text("全部") },
            )
            Tab(
                selected = section == ShelfSection.CONTINUE,
                onClick = { section = ShelfSection.CONTINUE },
                text = { Text("继续") },
            )
            Tab(
                selected = section == ShelfSection.MINES,
                onClick = { section = ShelfSection.MINES },
                text = { Text("我的书架") },
            )
        }

        when (section) {
            ShelfSection.ALL -> AllBooksTab(refreshTick, onOpenFileTab, onOpenReader, onOpenLocation)
            ShelfSection.CONTINUE -> NewContinueTab(refreshTick, onOpenReader, onOpenLocation)
            ShelfSection.MINES -> MyShelvesTab(refreshTick, onOpenReader, onOpenLocation)
        }
    }
}

/** 我的书架：真正的多对多书架管理。 */
@Composable
private fun MyShelvesTab(
    refreshTick: Int,
    onOpenReader: (String, Long?, Long?, Int) -> Unit,
    onOpenLocation: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var dbTick by remember { mutableIntStateOf(0) }
    val shelves by produceState(emptyList<ShelfStore.Shelf>(), dbTick, refreshTick) {
        value = withContext(Dispatchers.IO) { ShelfStore.allShelves() }
    }

    var createDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var openShelf by remember { mutableStateOf<ShelfStore.Shelf?>(null) }
    var pendingUnlock by remember { mutableStateOf<ShelfStore.Shelf?>(null) }
    var lockInput by remember { mutableStateOf("") }
    var lockError by remember { mutableStateOf(false) }

    fun reload() { dbTick++ }

    val active = openShelf
    if (active != null) {
        ShelfDetailSheet(
            shelf = active,
            refreshTick = refreshTick,
            onDismiss = { openShelf = null },
            onOpenReader = onOpenReader,
            onChange = { reload() },
        )
        return
    }

    if (shelves.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("还没有自定义书架", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { newName = ""; createDialog = true }) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新建书架")
                }
            }
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                items(shelves, key = { it.id }) { shelf ->
                    ShelfListItem(
                        shelf = shelf,
                        onClick = {
                            if (shelf.lockPassword.isNotBlank()) {
                                lockInput = ""; lockError = false
                                pendingUnlock = shelf
                            } else {
                                openShelf = shelf
                            }
                        },
                        onDeleted = {
                            scope.launch {
                                withContext(Dispatchers.IO) { ShelfStore.deleteShelf(shelf.id) }
                                reload()
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            Surface(
                onClick = { newName = ""; createDialog = true },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("新建书架", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }

    if (createDialog) {
        AlertDialog(
            onDismissRequest = { createDialog = false },
            title = { Text("新建书架") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = { Text("例如：已读完、待看、漫画单行本") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newName.trim()
                    if (name.isNotBlank()) {
                        scope.launch {
                            withContext(Dispatchers.IO) { ShelfStore.createShelf(name) }
                            reload()
                        }
                    }
                    createDialog = false
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { createDialog = false }) { Text("取消") } },
        )
    }

    pendingUnlock?.let { shelf ->
        AlertDialog(
            onDismissRequest = { pendingUnlock = null },
            title = { Text("书架已锁定") },
            text = {
                Column {
                    if (shelf.lockHint.isNotBlank()) {
                        Text(shelf.lockHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedTextField(
                        value = lockInput,
                        onValueChange = { lockInput = it; lockError = false },
                        singleLine = true,
                        placeholder = { Text("输入书架密码") },
                        isError = lockError,
                    )
                    if (lockError) {
                        Text("密码错误", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (hashPin(lockInput) == shelf.lockPassword) {
                        openShelf = shelf
                        pendingUnlock = null
                    } else {
                        lockError = true
                    }
                }) { Text("解锁") }
            },
            dismissButton = { TextButton(onClick = { pendingUnlock = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun ShelfListItem(shelf: ShelfStore.Shelf, onClick: () -> Unit, onDeleted: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var deleteAsk by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(48.dp, 64.dp),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (shelf.lockPassword.isNotBlank()) {
                    Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                } else {
                    Text(
                        shelf.name.take(1),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                shelf.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append("${shelf.bookCount} 本")
                    if (shelf.hidden) append(" · 已隐藏")
                    if (shelf.description.isNotBlank()) append(" · ").append(shelf.description)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("删除书架") },
                    onClick = { menu = false; deleteAsk = true },
                )
            }
        }
    }
    if (deleteAsk) {
        AlertDialog(
            onDismissRequest = { deleteAsk = false },
            title = { Text("删除书架「${shelf.name}」？") },
            text = { Text("只删除这个书架和它的成员关系，源文件和阅读历史都不会被删除。") },
            confirmButton = {
                TextButton(onClick = { deleteAsk = false; onDeleted() }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleteAsk = false }) { Text("取消") } },
        )
    }
}

/** 书架详情：勾选成员书；一键加入 / 移出。 */
@Composable
private fun ShelfDetailSheet(
    shelf: ShelfStore.Shelf,
    refreshTick: Int,
    onDismiss: () -> Unit,
    onOpenReader: (String, Long?, Long?, Int) -> Unit,
    onChange: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var memberTick by remember { mutableIntStateOf(0) }
    val memberKeys by produceState(emptySet<String>(), shelf.id, memberTick) {
        value = withContext(Dispatchers.IO) { ShelfStore.memberKeys(shelf.id).toSet() }
    }
    val books = rememberShelfBooks(refreshTick, memberTick)

    var query by remember { mutableStateOf("") }
    var rename by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(shelf.name) }
    var lockDialog by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var pinHint by remember { mutableStateOf(shelf.lockHint) }
    var bio by remember { mutableStateOf(shelf.lockBiometric) }
    var hidden by remember { mutableStateOf(shelf.hidden) }

    fun toggle(bookKey: String, checked: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) {
                if (checked) ShelfStore.addMember(shelf.id, bookKey)
                else ShelfStore.removeMember(shelf.id, bookKey)
            }
            memberTick++
            onChange()
        }
    }

    fun saveSettings() {
        scope.launch {
            withContext(Dispatchers.IO) {
                val finalPin = if (pin.isBlank()) shelf.lockPassword else hashPin(pin)
                ShelfStore.setLock(shelf.id, finalPin, pinHint.trim(), bio)
                ShelfStore.setHidden(shelf.id, hidden)
            }
            onChange()
        }
    }

    val visible = remember(books, memberKeys, query) {
        val q = query.trim()
        books.filter { q.isBlank() || it.rep.chapterName.contains(q, true) || it.chapterUrl.contains(q, true) }
            .sortedWith(compareByDescending<ShelfBook> { it.chapterUrl in memberKeys }.thenBy { it.rep.chapterName })
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss) { Text("返回") }
            Text(
                shelf.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { renameText = shelf.name; rename = true }) { Icon(Icons.Filled.Edit, null) }
            IconButton(onClick = {
                pin = ""; pinHint = shelf.lockHint; bio = shelf.lockBiometric; hidden = shelf.hidden
                lockDialog = true
            }) { Icon(Icons.Filled.Lock, null) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("搜索书名 / 路径，勾选加入书架") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            items(visible, key = { it.chapterUrl }) { book ->
                val checked = book.chapterUrl in memberKeys
                Row(
                    Modifier.fillMaxWidth()
                        .combinedClickable(
                            onClick = { toggle(book.chapterUrl, !checked) },
                            onLongClick = {
                                if (book.available) {
                                    onOpenReader(
                                        book.chapterUrl,
                                        book.rep.mangaId,
                                        book.rep.chapterId,
                                        book.rep.lastPageRead.toInt(),
                                    )
                                }
                            },
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = checked, onCheckedChange = { toggle(book.chapterUrl, it) })
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            book.rep.chapterName.ifBlank { book.chapterUrl.substringAfterLast('/') },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            buildString {
                                append(book.rep.mangaTitle)
                                if (book.totalPages > 0) append(" · ${book.rep.lastPageRead + 1}/${book.totalPages} 页")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }

    if (rename) {
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("重命名书架") },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (renameText.isNotBlank()) {
                        scope.launch {
                            withContext(Dispatchers.IO) { ShelfStore.renameShelf(shelf.id, renameText.trim()) }
                            onChange()
                        }
                    }
                    rename = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("取消") } },
        )
    }

    if (lockDialog) {
        AlertDialog(
            onDismissRequest = { lockDialog = false },
            title = { Text("书架隐私设置") },
            text = {
                Column {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it },
                        singleLine = true,
                        placeholder = { Text(if (shelf.lockPassword.isNotBlank()) "留空保持原密码" else "密码（留空=不锁定）") },
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = pinHint, onValueChange = { pinHint = it }, singleLine = true, placeholder = { Text("密码提示（可选）") })
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = hidden, onCheckedChange = { hidden = it })
                        Text("在书架列表中标记为隐藏")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = bio, onCheckedChange = { bio = it })
                        Text("记录指纹解锁偏好")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { saveSettings(); lockDialog = false }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { lockDialog = false }) { Text("取消") } },
        )
    }
}

/**
 * 本周阅读条：显示最近 7 天、30 天的时长 / 会话 / 翻页，来自 reading_logs 真表。
 * 显示在「全部」分区统计卡下方。
 */
@Composable
internal fun WeeklyReadingStrip(refreshTick: Int) {
    var tick by remember { mutableIntStateOf(0) }
    val stats by produceState(emptyList<ShelfStore.DayStat>(), tick, refreshTick) {
        value = withContext(Dispatchers.IO) { ShelfStore.statsFor(null, 30) }
    }
    val todayEpoch = System.currentTimeMillis() / (24L * 60 * 60 * 1000)
    val weekMs = remember(stats) { stats.filter { it.epochDay >= todayEpoch - 6 }.sumOf { it.durationMs } }
    val weekSessions = remember(stats) { stats.filter { it.epochDay >= todayEpoch - 6 }.sumOf { it.sessions } }
    val weekTurns = remember(stats) { stats.filter { it.epochDay >= todayEpoch - 6 }.sumOf { it.pageTurns } }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildString {
                append("最近 7 天 ").append(formatReadDuration(weekMs))
                if (weekSessions > 0) append(" · ").append(weekSessions).append(" 次阅读")
                if (weekTurns > 0) append(" · ").append(weekTurns).append(" 页")
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { tick++ }) { Text("刷新") }
    }
}

/** 简单不可逆哈希，避免明文密码落库。书架遮挡用途，非高强度加密场景。 */
private fun hashPin(pin: String): String {
    if (pin.isBlank()) return ""
    var h = 1469598103934665603UL
    pin.forEach { c ->
        h = h xor c.code.toULong()
        h *= 1099511628211UL
    }
    return h.toString(16).padStart(16, '0')
}
