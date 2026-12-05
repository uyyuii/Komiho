package app.mihonsy.komga.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mihonsy.komga.data.cloud115.Cloud115Connection
import app.mihonsy.komga.data.cloud115.Cloud115ConnectionStore
import app.mihonsy.komga.data.ShelfFilter
import app.mihonsy.komga.data.ShelfPreferences
import app.mihonsy.komga.data.ShelfSort
import app.mihonsy.komga.data.ShelfStore
import app.mihonsy.komga.data.ShelfViewMode
import app.mihonsy.komga.data.isShelfFolderKey
import app.mihonsy.komga.data.shelfFolderKey
import app.mihonsy.komga.data.shelfFolderPath
import app.mihonsy.komga.data.smb.SmbConnection
import app.mihonsy.komga.data.smb.SmbConnectionStore
import app.mihonsy.komga.data.webdav.WebDavConnection
import app.mihonsy.komga.data.webdav.WebDavConnectionStore
import app.mihonsy.komga.data.webdav.ChapterPageCountMemo
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import eu.kanade.tachiyomi.data.coil.LocalCoverData
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import app.mihonsy.komga.data.cloud115.Cloud115CoverCache
import app.mihonsy.komga.data.smb.SmbCoverCache
import app.mihonsy.komga.data.webdav.WebDavCoverCache
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.source.local.io.Archive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.history.model.LocalHistoryItem
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** 书架/续读共用的一条“引用”，不含任何文件内容。 */
internal data class ShelfBook(
    val chapterUrl: String,
    val rep: LocalHistoryItem,
    val all: List<LocalHistoryItem>,
    val totalPages: Int,
    val fileSize: Long,
    val coverModel: Any?,
    val available: Boolean,
    val addedAt: Long,
    val group: String,
    val folder: String,
)

private fun shelfFolder(url: String): String {
    val body = if (url.contains("://")) url.substringAfter("://") else url
    return body.substringBeforeLast('/', "")
}

private fun shelfSourceKey(url: String): String = when {
    url.startsWith("webdav:") -> "WebDAV"
    url.startsWith("smb:") -> "SMB"
    url.startsWith("115://") -> "115"
    else -> "本地"
}

private fun ShelfBook.isFinished(): Boolean =
    ShelfPreferences.isFinished(chapterUrl) ||
        (totalPages > 0 && rep.lastPageRead + 1 >= totalPages)

private fun ShelfBook.progress(): Float =
    if (totalPages > 0) ((rep.lastPageRead + 1).toFloat() / totalPages).coerceIn(0f, 1f) else 0f

/** 从历史聚合出书架条目。只读历史，不写任何源文件。 */
@Composable
internal fun rememberShelfBooks(refreshTick: Int, queryTick: Int): List<ShelfBook> {
    val context = LocalContext.current
    val repo = remember { Injekt.get<HistoryRepository>() }
    val raw by remember(refreshTick, queryTick) {
        repo.getHistoryBySourceDetailed(LocalSource.ID)
    }.collectAsState(emptyList())

    return produceState(emptyList<ShelfBook>(), raw, refreshTick, queryTick, context) {
        value = withContext(Dispatchers.IO) {
            val webDavConns = WebDavConnectionStore.all()
            val smbConns = SmbConnectionStore.all()
            val c115Conns = Cloud115ConnectionStore.all()
            val groups = raw.groupBy { it.chapterUrl }
            ShelfPreferences.ensureAdded(groups.keys)
            groups.mapNotNull { (url, recs) ->
                val rep = recs.maxByOrNull { it.readAt?.time ?: 0L } ?: return@mapNotNull null
                val file = resolveLocalFile(url)
                val stat = getFileStat(url, file)
                val pages = file?.let { countChapterPages(context, url, it) }
                    ?: ChapterPageCountMemo.get(url)
                val cover = file?.let { LocalCoverData(it, stat.modified) }
                    ?: rep.thumbnailUrl?.takeIf { it.isNotBlank() }
                    ?: WebDavCoverCache.coverCachedOnly(context, url)
                    ?: SmbCoverCache.existingCoverFile(context, url)
                    ?: Cloud115CoverCache.coverCachedOnly(context, url)
                ShelfBook(
                    chapterUrl = url,
                    rep = rep,
                    all = recs.sortedByDescending { it.readAt?.time ?: 0L },
                    totalPages = pages,
                    fileSize = stat.size,
                    coverModel = cover,
                    available = localChapterFileAvailable(url),
                    addedAt = ShelfPreferences.addedAt(url),
                    group = ShelfPreferences.groupFor(url),
                    folder = shelfFolder(url),
                )
            }
        }
    }.value
}

@Composable
private fun ShelfConnectionSnapshot(): Triple<List<WebDavConnection>, List<SmbConnection>, List<Cloud115Connection>> {
    var webDav by remember { mutableStateOf(emptyList<WebDavConnection>()) }
    var smb by remember { mutableStateOf(emptyList<SmbConnection>()) }
    var c115 by remember { mutableStateOf(emptyList<Cloud115Connection>()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val snapshot = withContext(Dispatchers.IO) {
            Triple(WebDavConnectionStore.all(), SmbConnectionStore.all(), Cloud115ConnectionStore.all())
        }
        webDav = snapshot.first
        smb = snapshot.second
        c115 = snapshot.third
    }
    return Triple(webDav, smb, c115)
}

/** 「全部」分区：所有藏书的整理视图。 */
@Composable
internal fun AllBooksTab(
    refreshTick: Int,
    searchOpen: Boolean,
    onCloseSearch: () -> Unit,
    onOpenFileTab: () -> Unit,
    onOpenReader: (String, Long?, Long?, Int) -> Unit,
    onOpenLocation: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var queryTick by remember { mutableIntStateOf(0) }
    val books = rememberShelfBooks(refreshTick, queryTick)
    val hidden = remember(books) { ShelfPreferences.hiddenUrls() }
    val finished = remember(books) { ShelfPreferences.finishedUrls() }

    val filter by remember { ShelfPreferences.filter }.changes().collectAsState(ShelfPreferences.filter.get())
    val sort by remember { ShelfPreferences.sort }.changes().collectAsState(ShelfPreferences.sort.get())
    val viewMode by remember { ShelfPreferences.viewMode }.changes().collectAsState(ShelfPreferences.viewMode.get())

    var query by rememberSaveable { mutableStateOf("") }
    var sourceFilter by rememberSaveable { mutableStateOf("全部来源") }
    var sourceMenu by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(setOf<String>()) }
    var infoBook by remember { mutableStateOf<ShelfBook?>(null) }
    var groupDialog by remember { mutableStateOf(false) }
    var groupText by remember { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }
    var viewMenu by remember { mutableStateOf(false) }
    var shelfPicker by remember { mutableStateOf(false) }
    var gridSettings by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 1.9.4：网格横/纵数量。纵向行数通过卡片高度控制，让一屏大约落下 N 行。
    val columns by remember { ShelfPreferences.gridColumns }.changes().collectAsState(ShelfPreferences.gridColumns.get())
    val rows by remember { ShelfPreferences.gridRows }.changes().collectAsState(ShelfPreferences.gridRows.get())
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val gridCoverHeight = if (rows > 0) {
        ((screenHeight - 250.dp) / rows).coerceIn(64.dp, 300.dp)
    } else {
        150.dp
    }

    // 1.9.4：书架里登记的文件夹引用（含多级目录），与书一起陈列。
    val folderPaths by produceState(emptyList<String>(), refreshTick, queryTick) {
        value = withContext(Dispatchers.IO) {
            ShelfStore.allShelves()
                .flatMap { ShelfStore.memberKeys(it.id) }
                .filter(::isShelfFolderKey)
                .map(::shelfFolderPath)
                .distinct()
        }
    }
    val visibleFolders = remember(folderPaths, query) {
        val q = query.trim()
        folderPaths.filter { q.isBlank() || it.contains(q, true) }
    }

    val conns = ShelfConnectionSnapshot()

    // 长按多选时返回键先退出多选，不让它落到底层 Activity 直接退出 app。
    BackHandler(enabled = selection.isNotEmpty()) { selection = emptySet() }

    val visible = remember(books, hidden, finished, filter, sort, sourceFilter, query) {
        var list = books.filterNot { it.chapterUrl in hidden }
        val q = query.trim()
        if (q.isNotBlank()) {
            list = list.filter {
                it.rep.chapterName.contains(q, true) ||
                    it.rep.mangaTitle.contains(q, true) ||
                    it.chapterUrl.contains(q, true) ||
                    it.group.contains(q, true)
            }
        }
        if (sourceFilter != "全部来源") list = list.filter { shelfSourceKey(it.chapterUrl) == sourceFilter }
        val now = System.currentTimeMillis()
        list = when (filter) {
            ShelfFilter.ALL -> list
            ShelfFilter.UNFINISHED -> list.filterNot { it.isFinished() }
            ShelfFilter.FINISHED -> list.filter { it.isFinished() }
            ShelfFilter.RECENT_ADDED -> list.filter { it.addedAt > 0 && now - it.addedAt < 7L * 24 * 60 * 60 * 1000 }
            ShelfFilter.FOLDER -> list.sortedBy { it.folder }
        }
        if (filter == ShelfFilter.FOLDER) {
            list.sortedWith(
                compareBy<ShelfBook> { it.folder }
                    .thenByDescending { it.rep.readAt?.time ?: 0L },
            )
        } else {
            when (sort) {
                ShelfSort.LAST_READ -> list.sortedByDescending { it.rep.readAt?.time ?: 0L }
                ShelfSort.ADDED -> list.sortedByDescending { it.addedAt }
                ShelfSort.NAME -> list.sortedBy { it.rep.chapterName }
                ShelfSort.PROGRESS -> list.sortedByDescending { it.progress() }
            }
        }
    }

    val sourceOptions = remember(books) {
        listOf("全部来源") + books.map { shelfSourceKey(it.chapterUrl) }.distinct().sorted()
    }
    fun refresh() { queryTick++ }

    Column(modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) {
            // 1.9.4：两行布局——状态/取消独占一行，操作按钮单独一行可横向滑，不再挤成一团。
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已选 ${selection.size} 项",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { selection = emptySet() }) { Text("取消") }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScrollPadded(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TextButton(onClick = {
                        selection = visible.map { it.chapterUrl }.toSet() + visibleFolders.map(::shelfFolderKey)
                    }) { Text("全选") }
                    TextButton(onClick = {
                        selection.filterNot(::isShelfFolderKey).forEach { ShelfPreferences.setFinished(it, true) }
                        selection = emptySet(); refresh()
                    }) { Text("标记已读") }
                    TextButton(onClick = {
                        groupText = ""
                        groupDialog = true
                    }) { Text("分组") }
                    TextButton(onClick = { shelfPicker = true }) { Text("加入书架") }
                    TextButton(onClick = {
                        val folderKeys = selection.filter(::isShelfFolderKey)
                        val bookKeys = selection - folderKeys.toSet()
                        ShelfPreferences.hide(bookKeys)
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                folderKeys.forEach { key ->
                                    ShelfStore.shelvesOf(key).forEach { ShelfStore.removeMember(it, key) }
                                }
                            }
                            refresh()
                        }
                        android.widget.Toast.makeText(context, "已移出书架（原文件保留）", android.widget.Toast.LENGTH_SHORT).show()
                        selection = emptySet()
                    }) { Text("移出书架") }
                }
            }
        }

        if (searchOpen) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("搜索书名 / 路径") },
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onCloseSearch) { Icon(Icons.Filled.Close, contentDescription = "关闭搜索") }
            }
        }

        Row(
            Modifier.fillMaxWidth().horizontalScrollPadded(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = filter == ShelfFilter.ALL,
                onClick = { ShelfPreferences.filter.set(ShelfFilter.ALL) },
                label = { Text("全部") },
            )
            FilterChip(
                selected = filter == ShelfFilter.UNFINISHED,
                onClick = { ShelfPreferences.filter.set(ShelfFilter.UNFINISHED) },
                label = { Text("未读完") },
            )
            FilterChip(
                selected = filter == ShelfFilter.FINISHED,
                onClick = { ShelfPreferences.filter.set(ShelfFilter.FINISHED) },
                label = { Text("已读完") },
            )
            Box {
                FilterChip(
                    selected = sourceFilter != "全部来源",
                    onClick = { sourceMenu = true },
                    label = { Text(sourceFilter) },
                )
                DropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                    sourceOptions.forEach {
                        DropdownMenuItem(
                            text = { Text(it) },
                            onClick = { sourceFilter = it; sourceMenu = false },
                        )
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                TextButton(onClick = { sortMenu = true }) {
                    Text(
                        when (sort) {
                            ShelfSort.LAST_READ -> "按最近阅读 ▾"
                            ShelfSort.ADDED -> "按添加时间 ▾"
                            ShelfSort.NAME -> "按书名 ▾"
                            ShelfSort.PROGRESS -> "按进度 ▾"
                        },
                    )
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    ShelfSort.entries.forEach {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    when (it) {
                                        ShelfSort.LAST_READ -> "最近阅读"
                                        ShelfSort.ADDED -> "添加时间"
                                        ShelfSort.NAME -> "书名"
                                        ShelfSort.PROGRESS -> "进度"
                                    },
                                )
                            },
                            onClick = { ShelfPreferences.sort.set(it); sortMenu = false },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(onClick = { viewMenu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "视图")
                }
                DropdownMenu(expanded = viewMenu, onDismissRequest = { viewMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (viewMode == ShelfViewMode.LIST) "切换网格视图" else "切换列表视图") },
                        onClick = {
                            ShelfPreferences.viewMode.set(
                                if (viewMode == ShelfViewMode.LIST) ShelfViewMode.GRID else ShelfViewMode.LIST,
                            )
                            viewMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("网格行列设置") },
                        onClick = { gridSettings = true; viewMenu = false },
                    )
                    DropdownMenuItem(
                        text = { Text("打开原文件目录") },
                        onClick = { viewMenu = false; onOpenFileTab() },
                    )
                }
            }
        }

        // 1.9.3：统计收进书架顶部一行，不再在书墙上方叠两张横幅。
        HorizontalDivider()

        if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("书架还是空的 · 点右上角 ＋ 打开原文件目录添加书籍", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (viewMode == ShelfViewMode.LIST) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (visibleFolders.isNotEmpty()) {
                    item(key = "shelf_folders_header") {
                        Text(
                            "文件夹（${visibleFolders.size}）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    items(visibleFolders, key = { "dir:$it" }) { path ->
                        ShelfFolderRow(
                            path = path,
                            tick = refreshTick + queryTick,
                            selected = shelfFolderKey(path) in selection,
                            onClick = {
                                if (selection.isNotEmpty()) {
                                    val key = shelfFolderKey(path)
                                    selection = if (key in selection) selection - key else selection + key
                                } else {
                                    onOpenFolder(path)
                                }
                            },
                            onLongClick = { selection = selection + shelfFolderKey(path) },
                        )
                    }
                }
                var lastFolder = ""
                visible.forEach { book ->
                    if (filter == ShelfFilter.FOLDER && book.folder != lastFolder) {
                        lastFolder = book.folder
                        item(key = "folder_$lastFolder") {
                            Row(
                                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Filled.Folder, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(lastFolder, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    item(key = book.chapterUrl) {
                        ShelfRow(
                            book = book,
                            conns = conns,
                            selected = book.chapterUrl in selection,
                            onClick = {
                                if (selection.isNotEmpty()) {
                                    selection = if (book.chapterUrl in selection) selection - book.chapterUrl else selection + book.chapterUrl
                                } else if (book.available) {
                                    onOpenReader(book.chapterUrl, book.rep.mangaId, book.rep.chapterId, book.rep.lastPageRead.toInt())
                                }
                            },
                            onLongClick = { selection = selection + book.chapterUrl },
                            onInfo = { infoBook = book },
                            onOpenLocation = { onOpenLocation(book.chapterUrl) },
                            onToggleFinished = {
                                ShelfPreferences.setFinished(book.chapterUrl, !book.isFinished())
                                refresh()
                            },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns.coerceIn(1, 8)),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(visibleFolders, key = { "dir:$it" }) { path ->
                    ShelfFolderCard(
                        path = path,
                        coverHeight = gridCoverHeight,
                        tick = refreshTick + queryTick,
                        selected = shelfFolderKey(path) in selection,
                        onClick = {
                            if (selection.isNotEmpty()) {
                                val key = shelfFolderKey(path)
                                selection = if (key in selection) selection - key else selection + key
                            } else {
                                onOpenFolder(path)
                            }
                        },
                        onLongClick = { selection = selection + shelfFolderKey(path) },
                    )
                }
                items(visible, key = { it.chapterUrl }) { book ->
                    ShelfGridCard(
                        book = book,
                        conns = conns,
                        coverHeight = gridCoverHeight,
                        selected = book.chapterUrl in selection,
                        onClick = {
                            if (selection.isNotEmpty()) {
                                selection = if (book.chapterUrl in selection) selection - book.chapterUrl else selection + book.chapterUrl
                            } else if (book.available) {
                                onOpenReader(book.chapterUrl, book.rep.mangaId, book.rep.chapterId, book.rep.lastPageRead.toInt())
                            }
                        },
                        onLongClick = { selection = selection + book.chapterUrl },
                    )
                }
            }
        }
    }

    infoBook?.let { book ->
        ShelfInfoDialog(book = book, onDismiss = { infoBook = null }, onOpenLocation = {
            infoBook = null
            onOpenLocation(book.chapterUrl)
        })
    }

    if (groupDialog) {
        AlertDialog(
            onDismissRequest = { groupDialog = false },
            title = { Text("移动到分组") },
            text = {
                OutlinedTextField(
                    value = groupText,
                    onValueChange = { groupText = it },
                    singleLine = true,
                    placeholder = { Text("输入分组名，留空则清除分组") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ShelfPreferences.setGroup(selection, groupText.trim())
                    groupDialog = false
                    selection = emptySet()
                    refresh()
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { groupDialog = false }) { Text("取消") } },
        )
    }

    if (shelfPicker) {
        ShelfPickDialog(
            bookKeys = selection.toList(),
            onDismiss = { shelfPicker = false },
            onDone = {
                shelfPicker = false
                selection = emptySet()
                refresh()
            },
        )
    }

    if (gridSettings) {
        GridSettingsDialog(columns, rows, onDismiss = { gridSettings = false })
    }
}

/** 供文件浏览页把文件夹路径直接加入书架；同样只写引用。 */
@Composable
internal fun ShelfPickFolderDialog(
    path: String,
    onDismiss: () -> Unit,
    onDone: () -> Unit,
) {
    ShelfPickDialog(
        bookKeys = listOf(shelfFolderKey(path)),
        itemLabel = "个文件夹",
        onDismiss = onDismiss,
        onDone = onDone,
    )
}

/** 把多选的书加入某个自定义书架（只写引用，不动源文件）。 */
@Composable
private fun ShelfPickDialog(
    bookKeys: List<String>,
    itemLabel: String = "本",
    onDismiss: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shelves by produceState(emptyList<ShelfStore.Shelf>()) {
        value = withContext(Dispatchers.IO) { ShelfStore.allShelves() }
    }
    var picked by remember { mutableStateOf(-1L) }
    var createName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("加入书架") },
        text = {
            Column {
                Text("已选 ${bookKeys.size} $itemLabel。选择目标书架：", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                shelves.forEach { shelf ->
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(onClick = { picked = shelf.id })
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = picked == shelf.id, onCheckedChange = { if (it) picked = shelf.id })
                        Spacer(Modifier.width(6.dp))
                        Text(shelf.name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (shelves.isEmpty()) {
                    Text("还没有书架，可以先新建一个：", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = createName,
                    onValueChange = { createName = it },
                    singleLine = true,
                    label = { Text("新书架名称（可选）") },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (picked < 0 && createName.isBlank()) return@TextButton
                scope.launch {
                    withContext(Dispatchers.IO) {
                        val target = if (picked >= 0) picked else ShelfStore.createShelf(createName.trim())
                        bookKeys.forEach { ShelfStore.addMember(target, it) }
                    }
                    android.widget.Toast.makeText(context, "已加入书架（原文件未移动）", android.widget.Toast.LENGTH_SHORT).show()
                    onDone()
                }
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 1.9.5：文件夹条目的封面来源。只列一层目录、只取前 4 个可阅读条目，
 * 每个条目交给已有 LocalCoverFetcher（目录会再取它自己的首页/首图），
 * 不递归、不合成新图、不复制任何原文件。
 */
@Composable
private fun rememberShelfFolderCovers(path: String, tick: Int): List<LocalCoverData> =
    produceState(emptyList<LocalCoverData>(), path, tick) {
        value = withContext(Dispatchers.IO) {
            val dir = resolveLocalFile(path) ?: return@withContext emptyList()
            dir.listFiles().orEmpty().asSequence()
                .filterNot { it.name.orEmpty().startsWith(".") }
                .filter {
                    val name = it.name.orEmpty()
                    val ext = name.substringAfterLast('.', "").lowercase()
                    it.isDirectory || Archive.isSupported(it) ||
                        ext == "epub" || ext == "pdf" ||
                        ext in tachiyomi.source.local.io.Format.MOBI_EXTENSIONS ||
                        ImageUtil.isImage(name)
                }
                .sortedWith { a, b -> a.name.orEmpty().compareToCaseInsensitiveNaturalOrder(b.name.orEmpty()) }
                .take(4)
                .map { LocalCoverData(it, runCatching { it.lastModified() }.getOrDefault(0L) ?: 0L) }
                .toList()
        }
    }.value

/** 文件夹封面：1 张铺满，2/3/4 张拼格，始终带文件夹角标；空目录回落为文件夹图标。 */
@Composable
private fun FolderCoverCollage(
    covers: List<LocalCoverData>,
    modifier: Modifier,
    iconSize: androidx.compose.ui.unit.Dp = 48.dp,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Box {
            when (covers.size) {
                0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Folder,
                        null,
                        Modifier.size(iconSize),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                1 -> ShelfCover(covers[0], Modifier.fillMaxSize(), ContentScale.Crop)
                else -> Column(Modifier.fillMaxSize()) {
                    Row(Modifier.weight(1f)) {
                        ShelfCover(covers[0], Modifier.weight(1f).fillMaxHeight(), ContentScale.Crop)
                        ShelfCover(covers[1], Modifier.weight(1f).fillMaxHeight(), ContentScale.Crop)
                    }
                    Row(Modifier.weight(1f)) {
                        ShelfCover(covers[2], Modifier.weight(1f).fillMaxHeight(), ContentScale.Crop)
                        if (covers.size > 3) {
                            ShelfCover(covers[3], Modifier.weight(1f).fillMaxHeight(), ContentScale.Crop)
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
            ) {
                Icon(
                    Icons.Filled.Folder,
                    null,
                    Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

/** 1.9.4：文件夹条目（可含二级以下目录），只引用路径，不复制任何内容。 */
@Composable
private fun ShelfFolderRow(
    path: String,
    tick: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val covers = rememberShelfFolderCovers(path, tick)
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderCoverCollage(covers, Modifier.size(52.dp, 70.dp), iconSize = 28.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(path.trimEnd('/').substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(path, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun ShelfFolderCard(
    path: String,
    coverHeight: androidx.compose.ui.unit.Dp,
    tick: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val covers = rememberShelfFolderCovers(path, tick)
    Column(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
    ) {
        FolderCoverCollage(covers, Modifier.fillMaxWidth().height(coverHeight))
        Spacer(Modifier.height(6.dp))
        Text(path.trimEnd('/').substringAfterLast('/'), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("文件夹 · ${covers.size} 项", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GridNumberPicker(
    label: String,
    value: Int,
    values: IntRange,
    valueLabel: (Int) -> String = { it.toString() },
    onPick: (Int) -> Unit,
) {
    Column {
        Text("$label：${valueLabel(value)}", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            values.forEach { n ->
                FilterChip(
                    selected = value == n,
                    onClick = { onPick(n) },
                    label = { Text(valueLabel(n)) },
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun GridSettingsDialog(
    columns: Int,
    rows: Int,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("网格行列设置") },
        text = {
            Column {
                // 1.9.5：改成分档按钮，避免 Slider 浮点吸附 + toInt() 截断导致「4」永远选不中。
                GridNumberPicker(
                    label = "横向列数",
                    value = columns.coerceIn(1, 8),
                    values = 1..8,
                    onPick = { ShelfPreferences.gridColumns.set(it) },
                )
                Spacer(Modifier.height(12.dp))
                GridNumberPicker(
                    label = "一屏行数",
                    value = rows.coerceIn(0, 8),
                    values = 0..8,
                    valueLabel = { if (it == 0) "自动" else it.toString() },
                    onPick = { ShelfPreferences.gridRows.set(it) },
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

@Composable
private fun Modifier.horizontalScrollPadded(): Modifier =
    this.horizontalScroll(rememberScrollState())

@Composable
private fun ShelfRow(
    book: ShelfBook,
    conns: Triple<List<WebDavConnection>, List<SmbConnection>, List<Cloud115Connection>>,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onInfo: () -> Unit,
    onOpenLocation: () -> Unit,
    onToggleFinished: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val progress = book.progress()
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShelfCover(book.coverModel, Modifier.size(52.dp, 70.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    book.rep.chapterName.ifBlank { book.chapterUrl.substringAfterLast('/') },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    chapterSourceLabel(book.chapterUrl, conns.first, conns.second, conns.third),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.background(
                        MaterialTheme.colorScheme.secondaryContainer,
                        RoundedCornerShape(4.dp),
                    ).padding(horizontal = 5.dp, vertical = 1.dp),
                )
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.MoreVert, null, Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("详情 / 路径") }, onClick = { menu = false; onInfo() })
                        DropdownMenuItem(
                            text = { Text(if (book.isFinished()) "标记为未读完" else "标记为已读完") },
                            onClick = { menu = false; onToggleFinished() },
                        )
                        DropdownMenuItem(text = { Text("打开原文件位置") }, onClick = { menu = false; onOpenLocation() })
                    }
                }
            }
            Text(
                buildString {
                    append(book.rep.mangaTitle)
                    if (book.group.isNotBlank()) append(" · ").append(book.group)
                    if (!book.available) append(" · 源文件失效")
                    if (book.totalPages > 0) append(" · ${book.rep.lastPageRead + 1}/${book.totalPages} 页")
                    if (book.fileSize > 0) append(" · ${book.fileSize / 1024 / 1024} MB")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
        }
    }
}

@Composable
private fun ShelfGridCard(
    book: ShelfBook,
    conns: Triple<List<WebDavConnection>, List<SmbConnection>, List<Cloud115Connection>>,
    coverHeight: androidx.compose.ui.unit.Dp,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
    ) {
        // 悠长漫影式封面墙：固定 2:3 封面 + 底部进度胶囊 + 左上角来源角标。
        Box(Modifier.fillMaxWidth().height(coverHeight)) {
            ShelfCover(book.coverModel, Modifier.fillMaxSize())
            Surface(
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
            ) {
                Text(
                    chapterSourceLabel(book.chapterUrl, conns.first, conns.second, conns.third),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            if (book.progress() > 0f) {
                Surface(
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp),
                ) {
                    Text(
                        "${(book.progress() * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            book.rep.chapterName.ifBlank { book.chapterUrl.substringAfterLast('/') },
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (book.totalPages > 0) "${book.rep.lastPageRead + 1}/${book.totalPages} 页" else book.rep.mangaTitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ShelfCover(
    model: Any?,
    modifier: Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    Surface(modifier = modifier, shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        if (model != null) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(model).build(),
                contentDescription = null,
                // 1.9.5：网格行列数变化会改变格子宽高比，Fit 保证封面自身比例不变（只留边，不拉伸/不裁没）。
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
                loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("…", style = MaterialTheme.typography.labelSmall) } },
                error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Image, null) } },
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ShelfInfoDialog(book: ShelfBook, onDismiss: () -> Unit, onOpenLocation: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(book.rep.chapterName.ifBlank { "书籍详情" }) },
        text = {
            Column {
                InfoLine("系列", book.rep.mangaTitle)
                InfoLine("路径 / 链接", book.chapterUrl)
                InfoLine("大小", if (book.fileSize > 0) "${book.fileSize / 1024 / 1024} MB" else "远程条目")
                InfoLine("进度", if (book.totalPages > 0) "${book.rep.lastPageRead + 1} / ${book.totalPages} 页" else "${book.rep.lastPageRead + 1} 页")
                InfoLine("阅读时长", formatReadDuration(book.all.sumOf { it.readDuration }))
                InfoLine("分组", book.group.ifBlank { "未分组" })
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = { TextButton(onClick = onOpenLocation) { Text("打开位置") } },
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text("$label：", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

/** 续读页：顶部大卡（最近一本）+ 其他正在读，对应悠长漫影「继续」页。 */
@Composable
internal fun NewContinueTab(
    refreshTick: Int,
    onOpenReader: (String, Long?, Long?, Int) -> Unit,
    onOpenLocation: (String) -> Unit,
) {
    var queryTick by remember { mutableIntStateOf(0) }
    val books = rememberShelfBooks(refreshTick, queryTick)
    val conns = ShelfConnectionSnapshot()
    val hidden = remember(books) { ShelfPreferences.hiddenUrls() }
    val unfinished = remember(books, hidden) {
        books.filterNot { it.chapterUrl in hidden || it.isFinished() }
            .sortedByDescending { it.rep.readAt?.time ?: 0L }
    }

    if (unfinished.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("没有正在阅读的书", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "从书架点开一本书后，它会留在这里",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val hero = unfinished.first()
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "continue_hero") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth().padding(12.dp),
            ) {
                Row(Modifier.padding(12.dp)) {
                    ShelfCover(hero.coverModel, Modifier.size(104.dp, 150.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "继续阅读",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            hero.rep.chapterName.ifBlank { hero.chapterUrl.substringAfterLast('/') },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            buildString {
                                append(hero.rep.mangaTitle)
                                if (hero.totalPages > 0) append(" · ${hero.rep.lastPageRead + 1}/${hero.totalPages} 页")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { hero.progress() },
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = {
                                onOpenReader(
                                    hero.chapterUrl,
                                    hero.rep.mangaId,
                                    hero.rep.chapterId,
                                    hero.rep.lastPageRead.toInt(),
                                )
                            }) { Text("继续读") }
                            Spacer(Modifier.width(6.dp))
                            TextButton(onClick = { onOpenLocation(hero.chapterUrl) }) { Text("文件位置") }
                        }
                    }
                }
            }
        }
        if (unfinished.size > 1) {
            item(key = "continue_others") {
                Text(
                    "其他正在读",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(unfinished.drop(1), key = { it.chapterUrl }) { book ->
                ShelfRow(
                    book = book,
                    conns = conns,
                    selected = false,
                    onClick = {
                        onOpenReader(book.chapterUrl, book.rep.mangaId, book.rep.chapterId, book.rep.lastPageRead.toInt())
                    },
                    onLongClick = {},
                    onInfo = {},
                    onOpenLocation = { onOpenLocation(book.chapterUrl) },
                    onToggleFinished = {
                        ShelfPreferences.setFinished(book.chapterUrl, true)
                        queryTick++
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
