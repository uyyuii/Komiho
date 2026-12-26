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
import app.mihonsy.komga.data.cloud115.Cloud115Api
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
import app.mihonsy.komga.data.smb.SmbBrowse
import app.mihonsy.komga.data.smb.SmbConnection
import app.mihonsy.komga.data.smb.SmbConnectionStore
import app.mihonsy.komga.data.webdav.WebDavConnection
import app.mihonsy.komga.data.webdav.WebDavConnectionStore
import app.mihonsy.komga.data.webdav.WebDavPropfind
import app.mihonsy.komga.data.webdav.ChapterPageCountMemo
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import eu.kanade.tachiyomi.data.coil.LocalCoverData
import eu.kanade.tachiyomi.data.coil.LocalCoverFetcher
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import app.mihonsy.komga.data.cloud115.Cloud115CoverCache
import app.mihonsy.komga.data.smb.SmbCoverCache
import app.mihonsy.komga.data.webdav.WebDavCoverCache
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.source.local.io.Archive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.chapter.repository.ChapterRepository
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

/**
 * 1.9.11：长按「重新加载封面」——按来源删除该书对应的磁盘封面缓存，清掉失败退避，
 * 并清 Coil 内存缓存；随后由调用方递增 queryTick 触发重新生成。只动缓存，不碰原文件。
 */
private fun reloadShelfBookCover(context: android.content.Context, book: ShelfBook) {
    try {
        val url = book.chapterUrl
        when {
            WebDavCoverCache.isWebDavChapter(url) -> WebDavCoverCache.invalidateCache(context, url)
            SmbCoverCache.isSmbChapter(url) -> SmbCoverCache.invalidateCache(context, url)
            Cloud115CoverCache.isCloud115Chapter(url) -> Cloud115CoverCache.invalidateCache(context, url)
            else -> {
                // 本地来源：从 coverModel 反推 LocalCoverData；若拿不到则按 URL 解析文件。
                val data = book.coverModel as? LocalCoverData
                if (data != null) {
                    LocalCoverFetcher.invalidateCache(context, data)
                } else {
                    resolveLocalFile(url)?.let { f ->
                        LocalCoverFetcher.invalidateCache(
                            context,
                            LocalCoverData(f, runCatching { f.lastModified() }.getOrDefault(0L)),
                        )
                    }
                }
            }
        }
        coil3.SingletonImageLoader.get(context.applicationContext).memoryCache?.clear()
    } catch (t: Throwable) {
        android.widget.Toast.makeText(context, "封面缓存清理失败：${t.message}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/**
 * 1.9.9：叶子文件夹聚合条目。一个「下面没有子文件夹」的目录里读过 >=2 本书时，
 * 在书架上聚合成一条，封面用最新阅读的那本，点击打开该目录（本地/远程都走 openLocationInApp）。
 */
private data class ShelfFolderAggregate(
    val folder: String,
    val name: String,
    val cover: Any?,
    val count: Int,
    /** 1.9.13：文件夹内可读书的总本数（含未读）。统计失败为 0，UI 回退显示 count。 */
    val total: Int,
    val latest: ShelfBook,
) {
    /** 角标文案：已读/总数；总数未知时退化为「N 本」。 */
    val countLabel: String get() = if (total > count) "$count/$total" else "$count 本"
}

/**
 * 1.9.13：统计某章节所在文件夹内「可读书」的本数（目录一层），用于聚合角标 x。
 * 按来源分派：本地 listFiles / WebDAV PROPFIND / SMB list / 115 listBlocking。
 * 只数文件、不数子目录；扩展名口径与文件库「可打开的书」一致（归档/epub/pdf/mobi/图片散图页除外——
 * 散图目录一整本算 1 本，用目录自身何时被当成一本由历史决定，这里按「顶层条目数」计）。
 *
 * 内存 TTL 缓存：书架重组频繁，命中缓存零网络；失败也缓存短 TTL，避免离线时反复重试风暴。
 */
private val folderBookCountCache = object : LinkedHashMap<String, Pair<Long, Int>>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, Int>>) = size > 256
}

private suspend fun countFolderBooks(chapterUrl: String, folder: String): Int {
    val now = System.currentTimeMillis()
    val cached = synchronized(folderBookCountCache) { folderBookCountCache[folder] }
    if (cached != null && now - cached.first < FOLDER_COUNT_TTL_MS) return cached.second
    val count = withContext(Dispatchers.IO) {
        runCatching {
            when {
                chapterUrl.startsWith("webdav:") -> {
                    val conn = WebDavConnectionStore.match(chapterUrl) ?: return@runCatching 0
                    val dirUrl = WebDavConnectionStore.extractFullUrl(chapterUrl).substringBeforeLast('/')
                        .let { if (it.endsWith('/')) it else "$it/" }
                    WebDavPropfind.list(conn, dirUrl).count { it.isArchive || it.isImage }
                }
                chapterUrl.startsWith("smb://") -> {
                    val target = SmbConnectionStore.resolve(chapterUrl) ?: return@runCatching 0
                    val dirRel = target.relPath.substringBeforeLast('/')
                    SmbBrowse.list(target.conn, target.password, dirRel).count { it.isArchive || it.isImage }
                }
                chapterUrl.startsWith("115://") -> {
                    val ref = Cloud115ConnectionStore.parseChapterUrl(chapterUrl) ?: return@runCatching 0
                    val conn = Cloud115ConnectionStore.match(chapterUrl) ?: return@runCatching 0
                    Cloud115Api.listBlocking(conn.id, ref.parentCid).entries.count { !it.isDir && it.isArchive }
                }
                else -> {
                    val dir = resolveLocalFile(folder) ?: return@runCatching 0
                    dir.listFiles().orEmpty().count { f ->
                        val name = f.name.orEmpty()
                        if (name.startsWith(".")) false
                        else if (f.isDirectory) true
                        else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            Archive.isSupported(f) || ext == "epub" || ext == "pdf" ||
                                ext in tachiyomi.source.local.io.Format.MOBI_EXTENSIONS ||
                                ImageUtil.isImage(name)
                        }
                    }
                }
            }
        }.getOrDefault(0)
    }
    synchronized(folderBookCountCache) {
        folderBookCountCache[folder] = now to count
    }
    return count
}

private const val FOLDER_COUNT_TTL_MS = 5 * 60 * 1000L

/**
 * 判断一个本地目录是否直接含有子文件夹（远程 URL 解析不到本地文件 → 返回 null，交给历史推断）。
 */
private fun localFolderHasChildDirs(folder: String): Boolean? {
    if (folder.isBlank()) return false
    val dir = resolveLocalFile(folder) ?: return null
    if (!dir.isDirectory) return false
    return dir.listFiles().orEmpty().any { it.isDirectory && !it.name.orEmpty().startsWith(".") }
}

/**
 * 1.9.9：把 [visible] 里属于「叶子文件夹」且成员 >=2 的书聚合成文件夹条目。
 * [allFolders] 用全部藏书的 folder（不受搜索/筛选影响）推断远程目录是否有更深一层读过书。
 * 返回的 [ShelfFolderAggregate] 里成员会被调用方从单本列表移除。
 */
private suspend fun buildFolderAggregates(
    visible: List<ShelfBook>,
    allFolders: Set<String>,
): List<ShelfFolderAggregate> = withContext(Dispatchers.IO) {
    val grouped = visible.groupBy { it.folder }
    val candidates = grouped.mapNotNull { (folder, members) ->
        if (folder.isBlank() || members.size < 2) return@mapNotNull null
        // 叶子判定：本地目录真实扫描优先；远程用「历史里是否有更深一层的 folder」推断。
        val hasChildren = localFolderHasChildDirs(folder)
            ?: allFolders.any { it != folder && it.startsWith(folder.trimEnd('/') + "/") }
        if (hasChildren) return@mapNotNull null
        val latest = members.maxByOrNull { it.rep.readAt?.time ?: 0L } ?: return@mapNotNull null
        Triple(folder, members, latest)
    }
    // 1.9.13：并行统计每个文件夹的总本数（远程走网络）——单次进入书架不串行等待。
    coroutineScope {
        candidates.map { (folder, members, latest) ->
            async(Dispatchers.IO) {
                val total = countFolderBooks(latest.chapterUrl, folder)
                ShelfFolderAggregate(
                    folder = folder,
                    name = folder.trimEnd('/').substringAfterLast('/').ifBlank { folder },
                    cover = latest.coverModel,
                    count = members.size,
                    total = total,
                    latest = latest,
                )
            }
        }.awaitAll()
    }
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

/** 1.9.13：聚合卡片封面书（正在读的那本）的当前页码，与普通书卡片同口径。 */
private fun ShelfBook.pageLabel(): String =
    if (totalPages > 0) "${rep.lastPageRead + 1}/${totalPages} 页"
    else if (rep.lastPageRead > 0) "已读第 ${rep.lastPageRead + 1} 页"
    else rep.chapterName

/** 从历史聚合出书架条目。只读历史，不写任何源文件。 */
@Composable
internal fun rememberShelfBooks(refreshTick: Int, queryTick: Int): List<ShelfBook> {
    val context = LocalContext.current
    val repo = remember { Injekt.get<HistoryRepository>() }
    // 1.9.8：远程章节（WebDAV/SMB/115）的总页数兜底。阅读器打开章节时已把页数写进
    // chapters.total_pages（见 ReaderViewModel.updateChapterProgress），但书架此前只读
    // 本地文件计数 + 进程内存 Memo，远程书两者皆空 → 退回显示 mangaTitle（文件夹名）。
    // 这里按 chapterId 直读持久值，进程重启/connId 变化/URL 编码差异都不影响。
    val chapterRepo = remember { Injekt.get<ChapterRepository>() }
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
                    ?.takeIf { it > 0 }
                    ?: ChapterPageCountMemo.get(url).takeIf { it > 0 }
                    ?: chapterRepo.getChapterById(rep.chapterId)?.totalPages?.takeIf { it > 0 }
                    ?: 0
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
    // 1.9.11：长按单本书弹出菜单（重新加载封面 / 多选此书），不再直接进多选。
    var coverMenuBook by remember { mutableStateOf<ShelfBook?>(null) }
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
                ShelfSort.NAME -> list.sortedWith { a, b ->
                    a.rep.chapterName.compareToCaseInsensitiveNaturalOrder(b.rep.chapterName)
                }
                ShelfSort.PROGRESS -> list.sortedByDescending { it.progress() }
            }
        }
    }

    // 1.9.9：叶子文件夹（无子目录）读过 >=2 本时，在书架聚合成一个文件夹条目，
    // 封面取最新阅读那本。成员单本从普通列表里剔除，避免同一目录重复出现。
    // 空态文案要等聚合结果算完再判断，故 aggregates 需在 IO 派生并纳入 dataReady。
    val allFolders = remember(books) { books.map { it.folder }.filter { it.isNotBlank() }.toSet() }
    val aggregates by produceState(emptyList<ShelfFolderAggregate>(), visible, allFolders) {
        value = buildFolderAggregates(visible, allFolders)
    }
    val aggregatedUrls = remember(aggregates) {
        aggregates.flatMap { a -> visible.filter { it.folder == a.folder }.map { it.chapterUrl } }.toSet()
    }
    val plainBooks = remember(visible, aggregatedUrls) {
        visible.filterNot { it.chapterUrl in aggregatedUrls }
    }
    // 首帧 books 为空 → 历史查询尚未返回，不要闪「书架还是空的」。
    // 用一个短延迟放行：有书时 books 早已非空（不会显示空态），真空时延迟后正常显示空态。
    var dataReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(350)
        dataReady = true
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

        if (dataReady && visible.isEmpty()) {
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
                // 1.9.9：叶子文件夹自动聚合条目（读过 >=2 本）。
                if (aggregates.isNotEmpty()) {
                    item(key = "auto_folders_header") {
                        Text(
                            "文件夹（${aggregates.size}）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    items(aggregates, key = { "agg:${it.folder}" }) { agg ->
                        ShelfAggregateRow(agg = agg, onClick = { onOpenLocation(agg.latest.chapterUrl) })
                    }
                }
                var lastFolder = ""
                plainBooks.forEach { book ->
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
                            onLongClick = { coverMenuBook = book },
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
                // 1.9.9：叶子文件夹自动聚合，单张封面 = 最新阅读那本。
                items(aggregates, key = { "agg:${it.folder}" }) { agg ->
                    ShelfAggregateCard(agg = agg, coverHeight = gridCoverHeight, onClick = { onOpenLocation(agg.latest.chapterUrl) })
                }
                items(plainBooks, key = { it.chapterUrl }) { book ->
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
                        onLongClick = { coverMenuBook = book },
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

    // 1.9.11：长按单本书的菜单——重新加载封面 / 进入多选。
    coverMenuBook?.let { book ->
        AlertDialog(
            onDismissRequest = { coverMenuBook = null },
            title = { Text(book.rep.chapterName.ifBlank { "书籍操作" }) },
            text = {
                Column {
                    Text(
                        "当前封面加载档位：${app.mihonsy.komga.data.CoverQualityPrefs.current().label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    TextButton(
                        onClick = {
                            reloadShelfBookCover(context, book)
                            queryTick++
                            coverMenuBook = null
                            android.widget.Toast.makeText(context, "正在重新加载封面", android.widget.Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("重新加载封面") }
                    TextButton(
                        onClick = {
                            selection = selection + book.chapterUrl
                            coverMenuBook = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("选择此书（多选）") }
                }
            },
            confirmButton = { TextButton(onClick = { coverMenuBook = null }) { Text("关闭") } },
        )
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

/**
 * 1.9.6：产品上只有一个书架，加入时不再让用户选书架或填名字，直接落到默认书架。
 * 只写引用、不动源文件。保留无 UI 的副作用组件形态，两个调用方无需改动。
 */
@Composable
private fun ShelfPickDialog(
    bookKeys: List<String>,
    itemLabel: String = "本",
    onDismiss: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val target = ShelfStore.defaultShelfId()
            bookKeys.forEach { ShelfStore.addMember(target, it) }
        }
        android.widget.Toast.makeText(context, "已加入书架（原文件未移动）", android.widget.Toast.LENGTH_SHORT).show()
        onDone()
    }
}

/** 1.9.7：文件夹封面（最多 4 张）+ 实际可阅读子项总数，一次扫描同时得到。 */
private data class FolderCoverInfo(val covers: List<LocalCoverData>, val total: Int)

/**
 * 1.9.5：文件夹条目的封面来源。只列一层目录、只取前 4 个可阅读条目，
 * 每个条目交给已有 LocalCoverFetcher（目录会再取它自己的首页/首图），
 * 不递归、不合成新图、不复制任何原文件。
 * 1.9.7：额外统计这一层的实际子项数，供条目显示真实数量（不再被封面的 4 张上限误导）。
 */
@Composable
private fun rememberShelfFolderInfo(path: String, tick: Int): FolderCoverInfo =
    produceState(FolderCoverInfo(emptyList(), 0), path, tick) {
        value = withContext(Dispatchers.IO) {
            val dir = resolveLocalFile(path) ?: return@withContext FolderCoverInfo(emptyList(), 0)
            val children = dir.listFiles().orEmpty().asSequence()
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
                .toList()
            val covers = children.take(4)
                .map { LocalCoverData(it, runCatching { it.lastModified() }.getOrDefault(0L) ?: 0L) }
            FolderCoverInfo(covers, children.size)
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
    val info = rememberShelfFolderInfo(path, tick)
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderCoverCollage(info.covers, Modifier.size(52.dp, 70.dp), iconSize = 28.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(path.trimEnd('/').substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${info.total} 项 · $path", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val info = rememberShelfFolderInfo(path, tick)
    Column(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
    ) {
        FolderCoverCollage(info.covers, Modifier.fillMaxWidth().height(coverHeight))
        Spacer(Modifier.height(6.dp))
        Text(path.trimEnd('/').substringAfterLast('/'), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("文件夹 · ${info.total} 项", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 1.9.9：聚合文件夹网格卡片。单张封面取自最新阅读那本，左上角文件夹角标 + 本数。 */
@Composable
private fun ShelfAggregateCard(
    agg: ShelfFolderAggregate,
    coverHeight: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick).padding(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(coverHeight)) {
            ShelfCover(agg.cover, Modifier.fillMaxSize())
            Surface(
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Folder,
                        null,
                        Modifier.size(13.dp).padding(start = 3.dp),
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                    Text(
                        agg.countLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(agg.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(agg.latest.pageLabel(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 1.9.9：聚合文件夹列表行。 */
@Composable
private fun ShelfAggregateRow(
    agg: ShelfFolderAggregate,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShelfCover(agg.cover, Modifier.size(52.dp, 70.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(agg.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${agg.countLabel} · ${agg.latest.pageLabel()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
internal fun GridSettingsDialog(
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
                    // 1.9.8：总页数未知但有阅读进度时显示已读页码，不再只显示文件夹名。
                    if (book.totalPages > 0) append(" · ${book.rep.lastPageRead + 1}/${book.totalPages} 页")
                    else if (book.rep.lastPageRead > 0) append(" · 已读第 ${book.rep.lastPageRead + 1} 页")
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
        // 1.9.8：总页数未知时显示「已读第 N 页」，不再退回 mangaTitle（远程单本书会显示所在文件夹名）。
        Text(
            if (book.totalPages > 0) "${book.rep.lastPageRead + 1}/${book.totalPages} 页"
            else if (book.rep.lastPageRead > 0) "已读第 ${book.rep.lastPageRead + 1} 页"
            else book.rep.mangaTitle,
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
    contentScale: ContentScale = ContentScale.Crop,
) {
    // 1.9.6：封面铺满格子，不再露出比封面更大的 surfaceVariant 灰色底（Fit 留边造成的）。
    // Crop 保持图片自身比例、只做居中裁切，不会拉伸变形。
    Surface(modifier = modifier, shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        if (model != null) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(model).build(),
                contentDescription = null,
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
