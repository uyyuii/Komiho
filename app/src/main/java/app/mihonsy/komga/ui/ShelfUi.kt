package app.mihonsy.komga.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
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
import app.mihonsy.komga.data.smb.SmbConnection
import app.mihonsy.komga.data.smb.SmbConnectionStore
import app.mihonsy.komga.data.webdav.WebDavConnection
import app.mihonsy.komga.data.webdav.WebDavConnectionStore
import app.mihonsy.komga.data.webdav.ChapterPageCountMemo
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import eu.kanade.tachiyomi.data.coil.LocalCoverData
import app.mihonsy.komga.data.cloud115.Cloud115CoverCache
import app.mihonsy.komga.data.smb.SmbCoverCache
import app.mihonsy.komga.data.webdav.WebDavCoverCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
    onOpenFileTab: () -> Unit,
    onOpenReader: (String, Long?, Long?, Int) -> Unit,
    onOpenLocation: (String) -> Unit,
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

    val conns = ShelfConnectionSnapshot()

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
    val totalDuration = remember(books) { books.sumOf { it.all.sumOf { r -> r.readDuration } } }

    fun refresh() { queryTick++ }

    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("已选 ${selection.size}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { selection = visible.map { it.chapterUrl }.toSet() }) { Text("全选") }
                TextButton(onClick = {
                    selection.forEach { ShelfPreferences.setFinished(it, true) }
                    selection = emptySet(); refresh()
                }) { Text("标记已读") }
                TextButton(onClick = {
                    groupText = ""
                    groupDialog = true
                }) { Text("分组") }
                TextButton(onClick = {
                    ShelfPreferences.hide(selection)
                    android.widget.Toast.makeText(context, "已移出书架（阅读历史保留）", android.widget.Toast.LENGTH_SHORT).show()
                    selection = emptySet(); refresh()
                }) { Text("移出书架") }
                TextButton(onClick = { selection = emptySet() }) { Text("取消") }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("搜索书名 / 路径 / 作者") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )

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
            FilterChip(
                selected = filter == ShelfFilter.RECENT_ADDED,
                onClick = { ShelfPreferences.filter.set(ShelfFilter.RECENT_ADDED) },
                label = { Text("最近新增") },
            )
            FilterChip(
                selected = filter == ShelfFilter.FOLDER,
                onClick = { ShelfPreferences.filter.set(ShelfFilter.FOLDER) },
                label = { Text("文件夹") },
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
                        text = { Text("打开原文件目录") },
                        onClick = { viewMenu = false; onOpenFileTab() },
                    )
                }
            }
        }

        ReadingStatsCard(totalDuration, books.size - hidden.size, books.count { !it.available })
        WeeklyReadingStrip(refreshTick)
        HorizontalDivider()

        if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("书架还是空的 · 用右上角 ＋ 打开原文件目录添加", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (viewMode == ShelfViewMode.LIST) {
            LazyColumn(Modifier.fillMaxSize()) {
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
                columns = GridCells.Adaptive(minSize = 112.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(visible, key = { it.chapterUrl }) { book ->
                    ShelfGridCard(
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
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp),
    ) {
        ShelfCover(book.coverModel, Modifier.fillMaxWidth().height(120.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            book.rep.chapterName.ifBlank { book.chapterUrl.substringAfterLast('/') },
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            chapterSourceLabel(book.chapterUrl, conns.first, conns.second, conns.third),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(progress = { book.progress() }, modifier = Modifier.fillMaxWidth().height(3.dp))
    }
}

@Composable
private fun ShelfCover(model: Any?, modifier: Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        if (model != null) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(model).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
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

/** 续读：仅“进行中”的书，按今天 / 昨天 / 更早分组。 */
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
    val now = System.currentTimeMillis()
    val dayStart = now - (now % (24L * 60 * 60 * 1000))

    fun bucket(book: ShelfBook): String = when {
        (book.rep.readAt?.time ?: 0L) >= dayStart -> "今天"
        (book.rep.readAt?.time ?: 0L) >= dayStart - 24L * 60 * 60 * 1000 -> "昨天"
        else -> "更早"
    }

    if (unfinished.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有正在阅读的书", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    LazyColumn(Modifier.fillMaxSize()) {
        var lastBucket = ""
        unfinished.forEach { book ->
            val b = bucket(book)
            if (b != lastBucket) {
                lastBucket = b
                item(key = "bucket_$b") {
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) { Text(b, style = MaterialTheme.typography.titleSmall) }
                }
            }
            item(key = book.chapterUrl) {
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
