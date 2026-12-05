package app.mihonsy.komga.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalConfiguration
import app.mihonsy.komga.data.ShelfPreferences
import app.mihonsy.komga.data.ShelfStore
import app.mihonsy.komga.data.isShelfFolderKey
import app.mihonsy.komga.data.shelfFolderKey
import app.mihonsy.komga.data.shelfFolderPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ShelfSection { ALL, MINES }

/**
 * 书架总入口。
 *
 * 信息架构对齐悠长漫影，但去掉在线连载语义：
 * - 「全部」= 所有书，封面墙陈列；
 * - 「我的书架」= 自定义书架，点进去是独立详情页（有自己的返回层）。
 * 「继续」由底部 tab 承担，不再在这里重复一份。
 *
 * 所有条目都是指向原文件的引用；添加只会打开原文件浏览器或登记引用，绝不复制文件。
 */
@Composable
internal fun NewShelfTab(
    refreshTick: Int,
    searchOpen: Boolean,
    onCloseSearch: () -> Unit,
    onOpenFileTab: () -> Unit,
    onOpenReader: (String, Long?, Long?, Int) -> Unit,
    onOpenLocation: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onAddFolder: (Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var section by rememberSaveable { mutableStateOf(ShelfSection.ALL) }
    // -1 表示没有打开/没有待解锁的书架。用 Long 而不是 Long? 避免 rememberSaveable 丢类型。
    var openShelfId by rememberSaveable { mutableLongStateOf(-1L) }
    var unlockShelfId by rememberSaveable { mutableLongStateOf(-1L) }
    var createDialog by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newDescription by rememberSaveable { mutableStateOf("") }
    var pinInput by rememberSaveable { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }
    var dbTick by remember { mutableIntStateOf(0) }

    val shelves by produceState(emptyList<ShelfStore.Shelf>(), dbTick, refreshTick) {
        value = withContext(Dispatchers.IO) { ShelfStore.allShelves() }
    }
    val activeShelf = shelves.firstOrNull { it.id == openShelfId }
    val unlockShelf = shelves.firstOrNull { it.id == unlockShelfId }

    fun reload() { dbTick++ }

    // 这一层只管列表页自己的弹窗。详情页有自己的 BackHandler（注册更晚，优先接管）。
    BackHandler(enabled = createDialog || unlockShelfId >= 0) {
        when {
            unlockShelfId >= 0 -> unlockShelfId = -1L
            createDialog -> createDialog = false
        }
    }

    // 详情页：独立返回层。系统返回 / 侧滑返回 / 顶部箭头都走同一个 onBack。
    if (openShelfId >= 0 && activeShelf != null) {
        ShelfDetailPage(
            shelf = activeShelf,
            refreshTick = refreshTick,
            tick = dbTick,
            onChanged = { reload() },
            onBack = { openShelfId = -1L },
            onOpenReader = onOpenReader,
            onOpenLocation = onOpenLocation,
            onOpenFolder = onOpenFolder,
            onAddFolder = onAddFolder,
        )
        return
    }

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = section.ordinal) {
            Tab(
                selected = section == ShelfSection.ALL,
                onClick = { section = ShelfSection.ALL },
                text = { Text("全部") },
            )
            Tab(
                selected = section == ShelfSection.MINES,
                onClick = { section = ShelfSection.MINES },
                text = { Text("我的书架") },
            )
        }

        when (section) {
            ShelfSection.ALL -> AllBooksTab(
                refreshTick = refreshTick,
                searchOpen = searchOpen,
                onCloseSearch = onCloseSearch,
                onOpenFileTab = onOpenFileTab,
                onOpenReader = onOpenReader,
                onOpenLocation = onOpenLocation,
                onOpenFolder = onOpenFolder,
            )
            ShelfSection.MINES -> MyShelvesGrid(
                shelves = shelves,
                refreshTick = refreshTick,
                onOpen = { shelf ->
                    if (shelf.lockPassword.isNotBlank()) {
                        pinInput = ""
                        pinError = false
                        unlockShelfId = shelf.id
                    } else {
                        openShelfId = shelf.id
                    }
                },
                onCreate = { newName = ""; newDescription = ""; createDialog = true },
                onChanged = { reload() },
            )
        }
    }

    if (createDialog) {
        AlertDialog(
            onDismissRequest = { createDialog = false },
            title = { Text("新建书架") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        label = { Text("书架名称") },
                        placeholder = { Text("例如：已读完、漫画单行本") },
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = newDescription,
                        onValueChange = { newDescription = it },
                        singleLine = true,
                        label = { Text("描述（可选）") },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newName.trim()
                    if (name.isBlank()) return@TextButton
                    scope.launch {
                        val id = withContext(Dispatchers.IO) { ShelfStore.createShelf(name) }
                        if (newDescription.isNotBlank()) {
                            withContext(Dispatchers.IO) { ShelfStore.setDescription(id, newDescription.trim()) }
                        }
                        reload()
                    }
                    createDialog = false
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { createDialog = false }) { Text("取消") } },
        )
    }

    unlockShelf?.let { shelf ->
        AlertDialog(
            onDismissRequest = { unlockShelfId = -1L },
            title = { Text("书架已锁定") },
            text = {
                Column {
                    if (shelf.lockHint.isNotBlank()) {
                        Text(
                            shelf.lockHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it; pinError = false },
                        singleLine = true,
                        label = { Text("密码") },
                        isError = pinError,
                    )
                    if (pinError) {
                        Text("密码错误", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (hashPin(pinInput) == shelf.lockPassword) {
                        openShelfId = shelf.id
                        unlockShelfId = -1L
                    } else {
                        pinError = true
                    }
                }) { Text("解锁") }
            },
            dismissButton = { TextButton(onClick = { unlockShelfId = -1L }) { Text("取消") } },
        )
    }
}

/** 我的书架：书柜式陈列，点封面格进书架，长按出管理菜单。 */
@Composable
private fun MyShelvesGrid(
    shelves: List<ShelfStore.Shelf>,
    refreshTick: Int,
    onOpen: (ShelfStore.Shelf) -> Unit,
    onCreate: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val books = rememberShelfBooks(refreshTick, 0)
    var menuFor by remember { mutableStateOf<ShelfStore.Shelf?>(null) }
    var renameTarget by remember { mutableStateOf<ShelfStore.Shelf?>(null) }
    var renameText by remember { mutableStateOf("") }
    var privacyTarget by remember { mutableStateOf<ShelfStore.Shelf?>(null) }

    if (shelves.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("还没有书架", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "把正在看、已看完的书分门别类；不会改动原文件",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onCreate) { Text("新建书架") }
            }
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(shelves, key = { it.id }) { shelf ->
                ShelfCard(
                    shelf = shelf,
                    books = books,
                    onClick = { onOpen(shelf) },
                    onLongClick = { menuFor = shelf },
                )
            }
        }
        Surface(
            onClick = onCreate,
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            shadowElevation = 6.dp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("新建书架", style = MaterialTheme.typography.labelLarge)
            }
        }
    }

    menuFor?.let { shelf ->
        DropdownMenu(expanded = true, onDismissRequest = { menuFor = null }) {
            DropdownMenuItem(
                text = { Text("重命名") },
                onClick = {
                    renameTarget = shelf; renameText = shelf.name; menuFor = null
                },
            )
            DropdownMenuItem(
                text = { Text("隐私 / 隐藏") },
                onClick = { privacyTarget = shelf; menuFor = null },
            )
            DropdownMenuItem(
                text = { Text("删除书架") },
                onClick = {
                    menuFor = null
                    scope.launch {
                        withContext(Dispatchers.IO) { ShelfStore.deleteShelf(shelf.id) }
                        onChanged()
                        Toast.makeText(context, "已删除书架，源文件和阅读历史保留", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }

    renameTarget?.let { shelf ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名书架") },
            text = {
                OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameText.isNotBlank()) {
                        scope.launch {
                            withContext(Dispatchers.IO) { ShelfStore.renameShelf(shelf.id, renameText.trim()) }
                            onChanged()
                        }
                    }
                    renameTarget = null
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("取消") } },
        )
    }

    privacyTarget?.let { shelf -> PrivacyDialog(shelf = shelf, onDismiss = { privacyTarget = null }, onChanged = onChanged) }
}

@Composable
private fun ShelfCard(
    shelf: ShelfStore.Shelf,
    books: List<ShelfBook>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val memberKeys by produceState(emptySet<String>(), shelf.id, books) {
        value = withContext(Dispatchers.IO) { ShelfStore.memberKeys(shelf.id).toSet() }
    }
    val covers = remember(memberKeys, books) {
        memberKeys.mapNotNull { key -> books.firstOrNull { it.chapterUrl == key } }.take(3)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 2.dp,
    ) {
        Column(
            Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(10.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(104.dp).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    covers.forEach { book ->
                        ShelfCover(book.coverModel, Modifier.size(42.dp, 62.dp))
                        Spacer(Modifier.width(3.dp))
                    }
                    repeat(3 - covers.size) {
                        Surface(
                            Modifier.size(42.dp, 62.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) { }
                        Spacer(Modifier.width(3.dp))
                    }
                }
                if (shelf.lockPassword.isNotBlank() || shelf.hidden) {
                    Surface(
                        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Lock,
                                null,
                                Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.onPrimary,
                            )
                            if (shelf.hidden) {
                                Spacer(Modifier.width(3.dp))
                                Text("隐", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                // 木质托板：给书架卡片一点“柜子”的语义，而不是普通列表项。
                Box(
                    Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                shelf.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append("${shelf.bookCount} 本")
                    if (shelf.description.isNotBlank()) append(" · ").append(shelf.description)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PrivacyDialog(
    shelf: ShelfStore.Shelf,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf(shelf.lockHint) }
    var hidden by remember { mutableStateOf(shelf.hidden) }
    var bio by remember { mutableStateOf(shelf.lockBiometric) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("「${shelf.name}」隐私设置") },
        text = {
            Column {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    singleLine = true,
                    label = { Text(if (shelf.lockPassword.isNotBlank()) "留空保持原密码" else "打开密码（留空=不锁）") },
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = hint, onValueChange = { hint = it }, singleLine = true, label = { Text("密码提示") })
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = hidden, onCheckedChange = { hidden = it })
                    Text("隐藏此书架（仅在这里标记，不删书）")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = bio, onCheckedChange = { bio = it })
                    Text("偏好指纹解锁（本机支持时生效）")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        ShelfStore.setLock(
                            shelf.id,
                            if (pin.isBlank()) shelf.lockPassword else hashPin(pin),
                            hint.trim(),
                            bio,
                        )
                        ShelfStore.setHidden(shelf.id, hidden)
                        ShelfStore.setPrivacyStyle(shelf.id, if (hidden) "hidden" else "normal")
                    }
                    onChanged()
                }
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 书架详情：进入后只显示这个书架里的书。
 * 返回箭头、系统返回、侧滑返回全部走 onBack，退回「我的书架」，不会跳到来源页。
 */
@Composable
private fun ShelfDetailPage(
    shelf: ShelfStore.Shelf,
    refreshTick: Int,
    tick: Int,
    onChanged: () -> Unit,
    onBack: () -> Unit,
    onOpenReader: (String, Long?, Long?, Int) -> Unit,
    onOpenLocation: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onAddFolder: (Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picker by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var renameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(shelf.name) }
    var privacyDialog by remember { mutableStateOf(false) }
    var deleteAsk by remember { mutableStateOf(false) }
    var localTick by remember { mutableIntStateOf(0) }

    val currentShelf by produceState(shelf, shelf.id, tick, refreshTick) {
        value = withContext(Dispatchers.IO) { ShelfStore.allShelves().firstOrNull { it.id == shelf.id } ?: shelf }
    }
    val memberKeys by produceState(emptySet<String>(), shelf.id, localTick, tick) {
        value = withContext(Dispatchers.IO) { ShelfStore.memberKeys(shelf.id).toSet() }
    }
    val books = rememberShelfBooks(refreshTick, localTick + tick)
    val folderPaths = remember(memberKeys) {
        memberKeys.filter(::isShelfFolderKey).map(::shelfFolderPath)
    }
    val columns by remember { ShelfPreferences.gridColumns }.changes().collectAsState(ShelfPreferences.gridColumns.get())
    val rows by remember { ShelfPreferences.gridRows }.changes().collectAsState(ShelfPreferences.gridRows.get())
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val detailCoverHeight = if (rows > 0) {
        ((screenHeight - 250.dp) / rows).coerceIn(64.dp, 300.dp)
    } else {
        150.dp
    }

    fun reload() {
        localTick++
        onChanged()
    }

    BackHandler(enabled = true) {
        when {
            deleteAsk -> deleteAsk = false
            renameDialog -> renameDialog = false
            privacyDialog -> privacyDialog = false
            picker -> { picker = false; selected = emptySet(); query = "" }
            else -> onBack()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回我的书架")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    currentShelf.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${currentShelf.bookCount} 本 · 原文件引用",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, null) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("重命名书架") },
                        onClick = { menu = false; renameText = currentShelf.name; renameDialog = true },
                    )
                    DropdownMenuItem(
                        text = { Text("隐私 / 隐藏") },
                        onClick = { menu = false; privacyDialog = true },
                    )
                    DropdownMenuItem(
                        text = { Text("退出书架（返回）") },
                        onClick = { menu = false; onBack() },
                    )
                    DropdownMenuItem(
                        text = { Text("删除书架") },
                        onClick = { menu = false; deleteAsk = true },
                    )
                }
            }
        }

        if (picker) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("已选 ${selected.size} 本", modifier = Modifier.weight(1f))
                TextButton(onClick = { selected = books.map { it.chapterUrl }.toSet() }) { Text("全选") }
                Button(onClick = {
                    val keys = selected
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            keys.forEach { ShelfStore.addMember(shelf.id, it) }
                        }
                        reload()
                    }
                    selected = emptySet()
                    picker = false
                }) { Text("加入") }
                TextButton(onClick = { picker = false; selected = emptySet() }) { Text("取消") }
            }
            TextButton(onClick = {
                picker = false
                selected = emptySet()
                onAddFolder(shelf.id)
            }) { Text("从原文件目录添加文件夹（可含子目录）") }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = { Text("搜索书名 / 路径") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
            val q = query.trim()
            val candidates = books.filter { q.isBlank() || it.rep.chapterName.contains(q, true) || it.chapterUrl.contains(q, true) }
            LazyColumn(Modifier.fillMaxSize()) {
                items(candidates, key = { it.chapterUrl }) { book ->
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(onClick = {
                            selected = if (book.chapterUrl in selected) selected - book.chapterUrl else selected + book.chapterUrl
                        }).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = book.chapterUrl in selected,
                            onCheckedChange = {
                                selected = if (it) selected + book.chapterUrl else selected - book.chapterUrl
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        ShelfCover(book.coverModel, Modifier.size(34.dp, 46.dp))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                book.rep.chapterName.ifBlank { book.chapterUrl.substringAfterLast('/') },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (book.chapterUrl in memberKeys) "已在此书架" else book.rep.mangaTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        } else {
            val members = books.filter { it.chapterUrl in memberKeys }
            if (members.isEmpty() && folderPaths.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("这个书架还是空的")
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { picker = true }) { Text("从全部书籍添加") }
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { onAddFolder(shelf.id) }) { Text("添加文件夹") }
                    }
                }
            } else {
                Box(Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns.coerceIn(1, 8)),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(folderPaths, key = { "dir:$it" }) { path ->
                            ShelfFolderCard(
                                path = path,
                                coverHeight = detailCoverHeight,
                                selected = false,
                                onClick = { onOpenFolder(path) },
                                onLongClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            ShelfStore.removeMember(shelf.id, shelfFolderKey(path))
                                        }
                                        reload()
                                        Toast.makeText(context, "已从书架移除文件夹（原目录保留）", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            )
                        }
                        items(members, key = { it.chapterUrl }) { book ->
                            Column(
                                Modifier.combinedClickable(
                                    onClick = {
                                        onOpenReader(
                                            book.chapterUrl,
                                            book.rep.mangaId,
                                            book.rep.chapterId,
                                            book.rep.lastPageRead.toInt(),
                                        )
                                    },
                                    onLongClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) { ShelfStore.removeMember(shelf.id, book.chapterUrl) }
                                            reload()
                                            Toast.makeText(context, "已从书架移除（原文件保留）", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                ),
                            ) {
                                ShelfCover(book.coverModel, Modifier.fillMaxWidth().height(150.dp))
                                Text(
                                    book.rep.chapterName.ifBlank { book.chapterUrl.substringAfterLast('/') },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    if (book.totalPages > 0) "${book.rep.lastPageRead + 1}/${book.totalPages}" else "继续阅读",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Surface(
                        onClick = { onAddFolder(shelf.id) },
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shadowElevation = 6.dp,
                        modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Folder, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("文件夹", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    Surface(
                        onClick = { picker = true },
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shadowElevation = 6.dp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("添加书籍", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    if (renameDialog) {
        AlertDialog(
            onDismissRequest = { renameDialog = false },
            title = { Text("重命名书架") },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (renameText.isNotBlank()) {
                        scope.launch {
                            withContext(Dispatchers.IO) { ShelfStore.renameShelf(shelf.id, renameText.trim()) }
                            reload()
                        }
                    }
                    renameDialog = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { renameDialog = false }) { Text("取消") } },
        )
    }
    if (privacyDialog) {
        PrivacyDialog(shelf = currentShelf, onDismiss = { privacyDialog = false }, onChanged = { reload() })
    }
    if (deleteAsk) {
        AlertDialog(
            onDismissRequest = { deleteAsk = false },
            title = { Text("删除书架「${currentShelf.name}」？") },
            text = { Text("只删除书架和成员关系，原文件与阅读历史都保留。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { ShelfStore.deleteShelf(shelf.id) }
                        reload()
                        onBack()
                    }
                    deleteAsk = false
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleteAsk = false }) { Text("取消") } },
        )
    }
}

/** 简单不可逆哈希，避免明文密码落库；仅用于书架遮挡，不是高强度加密。 */
private fun hashPin(pin: String): String {
    if (pin.isBlank()) return ""
    var h = 1469598103934665603UL
    pin.forEach { c ->
        h = h xor c.code.toULong()
        h *= 1099511628211UL
    }
    return h.toString(16).padStart(16, '0')
}
