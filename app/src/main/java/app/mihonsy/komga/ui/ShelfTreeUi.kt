package app.mihonsy.komga.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mihonsy.komga.data.ShelfDirContent
import app.mihonsy.komga.data.ShelfOverlayIndex
import app.mihonsy.komga.data.ShelfPreferences
import app.mihonsy.komga.data.ShelfSort
import app.mihonsy.komga.data.ShelfSortSpec
import app.mihonsy.komga.data.ShelfSourceInfo
import app.mihonsy.komga.data.ShelfSourceKind
import app.mihonsy.komga.data.ShelfTreeBook
import app.mihonsy.komga.data.ShelfTreeCache
import app.mihonsy.komga.data.ShelfTreeFolder
import app.mihonsy.komga.data.ShelfTreeMutations
import app.mihonsy.komga.data.ShelfTreeRepository
import app.mihonsy.komga.data.ShelfTreeTarget
import app.mihonsy.komga.data.ShelfViewMode
import app.mihonsy.komga.data.sortShelfBooks
import app.mihonsy.komga.data.sortShelfFolders
import app.mihonsy.komga.data.cloud115.Cloud115Api
import app.mihonsy.komga.data.cloud115.Cloud115ConnectionStore
import app.mihonsy.komga.data.cloud115.Cloud115CoverCache
import app.mihonsy.komga.data.smb.SmbConnection
import app.mihonsy.komga.data.smb.SmbConnectionStore
import app.mihonsy.komga.data.smb.SmbCoverCache
import app.mihonsy.komga.data.webdav.WebDavConnectionStore
import app.mihonsy.komga.data.webdav.WebDavCoverCache
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.coil.LocalCoverData
import eu.kanade.tachiyomi.data.coil.LocalCoverFetcher
import tachiyomi.source.local.io.LocalSourceFileSystem
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date
import java.util.Locale

/** 1.9.14：目录树返回栈里的一层（来源根 / 子文件夹）。 */
private data class TreeCrumb(
    val sourceKey: String,
    val locator: String,
    val name: String,
)

private fun treeSortLabel(key: ShelfSort): String = when (key) {
    ShelfSort.LAST_READ -> "最近阅读"
    ShelfSort.ADDED -> "添加时间"
    ShelfSort.NAME -> "文件名称"
    ShelfSort.PROGRESS -> "阅读进度"
}

private fun treeSourceLabel(url: String): String = when {
    url.startsWith("webdav:") -> "WebDAV"
    url.startsWith("smb:") -> "SMB"
    url.startsWith("115://") -> "115"
    else -> "本地"
}

private fun treeBookFinished(book: ShelfTreeBook): Boolean =
    book.finished || (book.totalPages > 0 && book.lastPageRead + 1 >= book.totalPages)

private fun treeBookProgress(book: ShelfTreeBook): Float =
    if (book.totalPages > 0) ((book.lastPageRead + 1).toFloat() / book.totalPages).coerceIn(0f, 1f) else 0f

private fun treeBookPageLabel(book: ShelfTreeBook): String? = when {
    book.totalPages > 0 -> "${book.lastPageRead + 1}/${book.totalPages} 页"
    book.lastPageRead > 0 -> "已读第 ${book.lastPageRead + 1} 页"
    else -> null
}

// 1.9.24：目录树多选键带类型前缀，让文件夹与书籍能一起多选/批量删除。
private fun treeFolderSelKey(folder: ShelfTreeFolder): String = "f:${folder.locator}"
private fun treeBookSelKey(book: ShelfTreeBook): String = "b:${book.chapterUrl}"

// 1.9.24：长按/多选后对「原文件 / 原文件夹」操作的目标。书籍用 openLocator（归档文件本身路径/URL），
// 散图聚合条目的 openLocator 只是一张图片，不支持单独重命名/删除，因此保留 isImageBundle 标记。
private fun treeFolderTarget(folder: ShelfTreeFolder): ShelfTreeTarget =
    ShelfTreeTarget.Folder(folder.sourceKey, folder.locator, folder.name)

private fun treeBookTarget(book: ShelfTreeBook): ShelfTreeTarget = ShelfTreeTarget.Book(
    sourceKey = book.sourceKey,
    locator = book.openLocator.ifBlank { book.chapterUrl },
    name = book.name,
    isImageBundle = book.isImageBundle,
)

private fun formatTreeSize(size: Long): String = when {
    size >= 1024L * 1024L * 1024L ->
        String.format(Locale.US, "%.2f GB", size / 1024.0 / 1024.0 / 1024.0)
    size >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", size / 1024.0 / 1024.0)
    size >= 1024L -> "${size / 1024L} KB"
    size > 0L -> "$size B"
    else -> ""
}

private fun formatRelativeTime(ms: Long): String {
    if (ms <= 0L) return ""
    val diff = System.currentTimeMillis() - ms
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        diff < 7L * 86_400_000L -> "${diff / 86_400_000L} 天前"
        else -> java.text.SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(ms))
    }
}

// 1.9.23: 网格副标题固定显示文件大小（页数改由封面角标展示），阅读后不再把大小挤掉。
private fun treeBookGridSubtitle(book: ShelfTreeBook): String {
    if (!book.available) return "源文件失效"
    if (book.isImageBundle) return "散图 · ${book.imageCount} 张"
    if (book.size > 0) return formatTreeSize(book.size)
    return treeBookPageLabel(book) ?: "未读"
}

private fun treeBookRowSubtitle(book: ShelfTreeBook): String {
    val parts = mutableListOf<String>()
    if (!book.available) parts += "源文件失效"
    if (book.isImageBundle) parts += "散图 ${book.imageCount} 张"
    treeBookPageLabel(book)?.let { parts += it }
    if (treeBookFinished(book)) parts += "已读完"
    if (book.totalPages == 0 && book.lastPageRead == 0 && !book.isImageBundle) parts += "未读"
    if (book.size > 0) parts += formatTreeSize(book.size)
    if (book.group.isNotBlank()) parts += "分组：${book.group}"
    if (parts.isEmpty()) parts += book.parentName.ifBlank { "书籍" }
    return parts.joinToString(" · ")
}

/**
 * 1.9.14：书架首页 = 各来源根卡片；点进去 = 多级目录树（面包屑 + 返回栈 + 排序 + 搜索）。
 * 只列当前层，不做递归扫描；文件夹计数/封面仅用历史叠加与已访问过的目录缓存。
 */
@Composable
internal fun ShelfTreeTab(
    refreshTick: Int,
    searchOpen: Boolean,
    onCloseSearch: () -> Unit,
    onOpenFileTab: () -> Unit,
    onOpenReader: (String, Long?, Long?, Int) -> Unit,
    onOpenLocation: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenTreeBook: (ShelfTreeBook) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf(emptyList<ShelfSourceInfo>()) }
    var overlay by remember { mutableStateOf(ShelfOverlayIndex.EMPTY) }
    var bootstrapping by remember { mutableStateOf(true) }
    var bootError by remember { mutableStateOf<String?>(null) }
    var localTick by remember { mutableIntStateOf(0) }
    var trail by remember { mutableStateOf(emptyList<TreeCrumb>()) }
    var query by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf(setOf<String>()) }

    var content by remember { mutableStateOf<ShelfDirContent?>(null) }
    var loadedDirKey by remember { mutableStateOf<String?>(null) }
    var dirLoading by remember { mutableStateOf(false) }
    var dirRefreshing by remember { mutableStateOf(false) }
    var dirError by remember { mutableStateOf<String?>(null) }

    var sortMenu by remember { mutableStateOf(false) }
    var treeMenu by remember { mutableStateOf(false) }
    var gridSettings by remember { mutableStateOf(false) }
    var bookMenu by remember { mutableStateOf<ShelfTreeBook?>(null) }
    // 1.9.24：文件夹长按菜单 / 重命名 / 删除原文件确认（mutating 期间禁用按钮防止重复提交）。
    var folderMenu by remember { mutableStateOf<ShelfTreeFolder?>(null) }
    var renameTarget by remember { mutableStateOf<ShelfTreeTarget?>(null) }
    var deleteTargets by remember { mutableStateOf<List<ShelfTreeTarget>?>(null) }
    var mutating by remember { mutableStateOf(false) }
    var infoBook by remember { mutableStateOf<ShelfTreeBook?>(null) }
    var rootCovers by remember { mutableStateOf<Map<String, List<Any>>>(emptyMap()) }
    // 1.9.18：WebDAV 封面异步生成完成后（coverTick++）重解析当前层/来源根封面，
    // 不改目录缓存、不重新 PROPFIND。
    val webDavCoverTick by WebDavCoverCache.coverTick.collectAsState()

    // 1.9.16：来源长按管理 + 本地任意路径添加/编辑。
    var sourceMenuFor by remember { mutableStateOf<ShelfSourceInfo?>(null) }
    var editRemoteSource by remember { mutableStateOf<ShelfSourceInfo?>(null) }
    var deleteSource by remember { mutableStateOf<ShelfSourceInfo?>(null) }
    var editLocalSource by remember { mutableStateOf<ShelfSourceInfo?>(null) }
    var addLocalPathOpen by remember { mutableStateOf(false) }
    var addSourceMenu by remember { mutableStateOf(false) }

    // 1.9.16：记住每个目录（含网格/列表两种视图）上次滑动位置，进入子目录返回后恢复。
    val savedScrollPositions = remember { mutableMapOf<String, Pair<Int, Int>>() }
    val rootGridState = rememberLazyGridState()

    val viewMode by remember { ShelfPreferences.viewMode }.changes()
        .collectAsState(ShelfPreferences.viewMode.get())
    val columns by remember { ShelfPreferences.gridColumns }.changes()
        .collectAsState(ShelfPreferences.gridColumns.get())
    val rows by remember { ShelfPreferences.gridRows }.changes()
        .collectAsState(ShelfPreferences.gridRows.get())
    val sortKey by remember { ShelfPreferences.treeSort }.changes()
        .collectAsState(ShelfPreferences.treeSort.get())
    val sortDesc by remember { ShelfPreferences.treeSortDesc }.changes()
        .collectAsState(ShelfPreferences.treeSortDesc.get())
    val prefetchEnabled by remember { ShelfPreferences.treePrefetch }.changes()
        .collectAsState(ShelfPreferences.treePrefetch.get())
    val spec = remember(sortKey, sortDesc) { ShelfSortSpec(sortKey, sortDesc) }

    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val gridCoverHeight = if (rows > 0) {
        ((screenHeight - 250.dp) / rows).coerceIn(64.dp, 300.dp)
    } else {
        150.dp
    }

    // 回到上一级 / 退出多选：返回键先在书架目录树内部消费，不直接退出 app。
    BackHandler(enabled = selection.isNotEmpty() || trail.isNotEmpty()) {
        if (selection.isNotEmpty()) {
            selection = emptySet()
        } else {
            trail = trail.dropLast(1)
        }
    }

    // 来源根 + 历史叠加：refreshTick/localTick 变化时重读（不触网）。
    LaunchedEffect(refreshTick, localTick) {
        if (sources.isEmpty()) bootstrapping = true
        try {
            val pair = withContext(Dispatchers.IO) {
                ShelfTreeRepository.loadSources() to ShelfTreeRepository.loadOverlay(context)
            }
            sources = pair.first
            overlay = pair.second
            bootError = null
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            bootError = t.message ?: "读取来源失败"
        } finally {
            bootstrapping = false
        }
    }

    // 层级切换/刷新时清空搜索与多选。
    LaunchedEffect(trail.lastOrNull()?.sourceKey, trail.lastOrNull()?.locator) {
        selection = emptySet()
        query = ""
    }

    val top = trail.lastOrNull()
    val dirKey = top?.let { "${it.sourceKey}|${it.locator}" }
    val currentContent = if (loadedDirKey == dirKey) content else null

    // 当前层目录：先展示缓存（若有），再从来源列一次并写缓存。
    LaunchedEffect(dirKey, refreshTick, localTick, overlay) {
        val crumb = top
        if (crumb == null) {
            // 1.9.19：离开目录回到来源卡片页时，把上一目录尚未执行的封面任务作废，
            // 避免离开后后台还在继续下载封面。
            runCatching { WebDavCoverCache.beginDirectory() }
            content = null
            loadedDirKey = null
            dirLoading = false
            dirRefreshing = false
            dirError = null
            return@LaunchedEffect
        }
        val src = sources.firstOrNull { it.key == crumb.sourceKey }
        if (src == null) {
            content = null
            loadedDirKey = null
            dirLoading = false
            dirRefreshing = false
            dirError = "来源已不存在"
            return@LaunchedEffect
        }
        if (loadedDirKey != dirKey) {
            // 1.9.19：进入新目录 → 代号自增，上一目录排队中的封面任务全部作废（最新目录优先）。
            runCatching { WebDavCoverCache.beginDirectory() }
            val cached = try {
                withContext(Dispatchers.IO) {
                    ShelfTreeRepository.peekCachedDirectory(context, src, crumb.locator, overlay, spec)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            content = cached
            loadedDirKey = if (cached != null) dirKey else null
        }
        val showingCache = content != null && loadedDirKey == dirKey
        dirLoading = !showingCache
        dirRefreshing = showingCache
        dirError = null
        try {
            val resolved = withContext(Dispatchers.IO) {
                ShelfTreeRepository.refreshDirectory(context, src, crumb.locator, overlay, spec)
            }
            content = resolved
            loadedDirKey = dirKey
            dirError = null
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (content != null && loadedDirKey == dirKey) {
                dirError = "刷新失败：${t.message ?: "未知错误"}"
            } else {
                content = null
                loadedDirKey = null
                dirError = t.message ?: "加载目录失败"
            }
        } finally {
            dirLoading = false
            dirRefreshing = false
        }
    }

    // 1.9.18：WebDAV 封面后台生成完成（coverTick++）后，只用目录缓存重解析当前层，
    // 让书本封面与文件夹拼贴即时上屏（不重新 PROPFIND）。
    LaunchedEffect(dirKey, loadedDirKey, overlay, spec, webDavCoverTick) {
        val crumb = top ?: return@LaunchedEffect
        if (loadedDirKey != dirKey) return@LaunchedEffect
        val src = sources.firstOrNull { it.key == crumb.sourceKey } ?: return@LaunchedEffect
        val resolved = withContext(Dispatchers.IO) {
            runCatching {
                ShelfTreeRepository.peekCachedDirectory(context, src, crumb.locator, overlay, spec)
            }.getOrNull()
        } ?: return@LaunchedEffect
        if (trail.lastOrNull()?.let { it.sourceKey == crumb.sourceKey && it.locator == crumb.locator } == true) {
            content = resolved
        }
    }

    // 排序切换时只用缓存按新排序重解析当前层（不重新列目录/不联网），让文件夹封面顺序跟着排序更新。
    LaunchedEffect(dirKey, spec) {
        val crumb = top ?: return@LaunchedEffect
        val src = sources.firstOrNull { it.key == crumb.sourceKey } ?: return@LaunchedEffect
        if (loadedDirKey != dirKey) return@LaunchedEffect
        val resolved = withContext(Dispatchers.IO) {
            runCatching {
                ShelfTreeRepository.peekCachedDirectory(context, src, crumb.locator, overlay, spec)
            }.getOrNull()
        } ?: return@LaunchedEffect
        if (trail.lastOrNull()?.let { it.sourceKey == crumb.sourceKey && it.locator == crumb.locator } == true) {
            content = resolved
        }
    }

    // 可选的限流预取：仅当用户在菜单里显式开启，且只预取当前层前 8 个子目录（串行 + 间隔）。
    val prefetchSig = currentContent?.folders?.take(8)?.joinToString("|") { it.locator }.orEmpty()
    LaunchedEffect(dirKey, prefetchEnabled, prefetchSig, overlay, spec) {
        if (!prefetchEnabled || dirKey == null) return@LaunchedEffect
        val crumb = top ?: return@LaunchedEffect
        val src = sources.firstOrNull { it.key == crumb.sourceKey } ?: return@LaunchedEffect
        val targets = currentContent?.folders?.take(8).orEmpty()
        if (targets.isEmpty()) return@LaunchedEffect
        for (folder in targets) {
            if (!isActive) break
            if (ShelfTreeCache.peek(context, ShelfTreeCache.key(src.key, folder.locator)) != null) continue
            try {
                withContext(Dispatchers.IO) {
                    // 1.9.19：预取子目录只缓存目录列表，不触发这些子目录的封面生成。
                    ShelfTreeRepository.refreshDirectory(
                        context, src, folder.locator, overlay, spec,
                        allowCoverGenerate = false,
                    )
                }
                // 子目录有缓存了：纯缓存重解析当前层，让它的计数/封面立刻出现。
                val parentResolved = withContext(Dispatchers.IO) {
                    ShelfTreeRepository.peekCachedDirectory(context, src, crumb.locator, overlay, spec)
                }
                if (parentResolved != null &&
                    trail.lastOrNull()?.let { it.sourceKey == crumb.sourceKey && it.locator == crumb.locator } == true
                ) {
                    content = parentResolved
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 单个子目录预取失败不影响其它
            }
            delay(250L)
        }
    }

    fun openBook(book: ShelfTreeBook) {
        if (!book.available) {
            Toast.makeText(context, "源文件已失效", Toast.LENGTH_SHORT).show()
            return
        }
        val h = book.history
        if (h != null) {
            onOpenReader(book.chapterUrl, h.mangaId, h.chapterId, h.lastPageRead.toInt())
        } else {
            onOpenTreeBook(book)
        }
    }

    // ---------------- 首页：来源根卡片 ----------------
    if (trail.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            if (searchOpen) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("搜索来源") },
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { query = ""; onCloseSearch() }) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭搜索")
                    }
                }
            }
            if (bootstrapping && sources.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text("正在读取来源目录…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                return@Column
            }
            if (sources.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Icon(
                            Icons.Filled.FolderOpen,
                            contentDescription = null,
                            Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            bootError?.let { "读取来源失败：$it" } ?: "还没有可用的来源目录",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "在「文件」里选好本地目录，或添加 WebDAV / SMB / 115 连接后会显示在这里",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onOpenFileTab) { Text("打开文件目录") }
                            TextButton(onClick = { addLocalPathOpen = true }) { Text("添加本地路径") }
                            TextButton(onClick = { localTick++ }) { Text("重试") }
                        }
                        if (ShelfPreferences.localRootRemoved.get()) {
                            TextButton(onClick = {
                                ShelfPreferences.localRootRemoved.set(false)
                                localTick++
                            }) { Text("恢复默认本地来源") }
                        }
                    }
                }
                return@Column
            }

            val q = query.trim()
            // 来源根卡片的封面拼贴：只读历史叠加 + 已访问目录缓存 + 已生成的 WebDAV 目录封面缓存；
            // 1.9.19：来源卡片页绝不触发任何封面生成（进入某个来源后才加载该来源的封面）。
            LaunchedEffect(sources, overlay, spec) {
                rootCovers = withContext(Dispatchers.IO) {
                    sources.associate { src ->
                        src.key to runCatching {
                            ShelfTreeRepository.peekFolderCovers(context, src, src.rootLocator, overlay, spec)
                        }.getOrDefault(emptyList())
                    }
                }
            }
            val rootSources = remember(sources, overlay, q) {
                sources
                    .filter {
                        q.isBlank() || it.title.contains(q, true) ||
                            it.subtitle.contains(q, true) || it.kind.label.contains(q, true)
                    }
                    .sortedByDescending { overlay.sourceStats(it).lastReadAt }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "全部来源",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { addSourceMenu = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "添加来源")
                    }
                    DropdownMenu(expanded = addSourceMenu, onDismissRequest = { addSourceMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("添加本地路径") },
                            onClick = { addSourceMenu = false; addLocalPathOpen = true },
                        )
                        if (sources.none { it.kind == ShelfSourceKind.LOCAL && it.extraLocalPath.isBlank() }) {
                            DropdownMenuItem(
                                text = { Text("恢复默认本地来源") },
                                onClick = {
                                    addSourceMenu = false
                                    ShelfPreferences.localRootRemoved.set(false)
                                    localTick++
                                },
                            )
                        }
                    }
                }
                Text(
                    if (q.isBlank()) "${rootSources.size} 个来源" else "匹配 ${rootSources.size} 个来源",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(Modifier.fillMaxSize()) {
                if (rootSources.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "没有匹配的来源",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        state = rootGridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(rootSources, key = { "src:${it.key}" }) { src ->
                            SourceRootCard(
                                source = src,
                                covers = rootCovers[src.key].orEmpty(),
                                statsText = buildString {
                                    val stats = overlay.sourceStats(src)
                                    append(if (stats.readCount > 0) "已读 ${stats.readCount} 本" else "未读")
                                    if (stats.lastReadAt > 0) {
                                        append(" · 最近 ").append(formatRelativeTime(stats.lastReadAt))
                                    }
                                },
                                onClick = {
                                    query = ""
                                    selection = emptySet()
                                    trail = listOf(TreeCrumb(src.key, src.rootLocator, src.title))
                                },
                                onLongClick = { sourceMenuFor = src },
                            )
                        }
                    }
                }
                // 右下角悬浮按钮：快速打开上一次阅读的书籍。
                val lastRead = overlay.lastRead
                if (lastRead != null) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            onOpenReader(
                                lastRead.chapterUrl,
                                lastRead.rep.mangaId,
                                lastRead.rep.chapterId,
                                lastRead.rep.lastPageRead.toInt(),
                            )
                        },
                        icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                        text = {
                            Text(
                                "续读上次",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    )
                }
            }
        }
        // 1.9.16：来源长按菜单 / 本地路径增改 / 远程来源编辑 / 删除确认。
        sourceMenuFor?.let { src ->
            SourceMenuDialog(
                source = src,
                onDismiss = { sourceMenuFor = null },
                onAddLocalPath = { sourceMenuFor = null; addLocalPathOpen = true },
                onOpenFileTab = { sourceMenuFor = null; onOpenFileTab() },
                onEditLocal = { sourceMenuFor = null; editLocalSource = src },
                onEditRemote = { sourceMenuFor = null; editRemoteSource = src },
                onDelete = { sourceMenuFor = null; deleteSource = src },
                onRemoveLocalRoot = {
                    sourceMenuFor = null
                    ShelfPreferences.localRootRemoved.set(true)
                    localTick++
                    Toast.makeText(context, "已移除默认本地来源（原文件与历史保留）", Toast.LENGTH_SHORT).show()
                },
            )
        }
        if (addLocalPathOpen) {
            LocalPathEditDialog(
                existing = null,
                onDismiss = { addLocalPathOpen = false },
                onSaved = { newPath, title ->
                    ShelfPreferences.addLocalExtraPath(newPath, title)
                    addLocalPathOpen = false
                    localTick++
                },
            )
        }
        editLocalSource?.let { src ->
            LocalPathEditDialog(
                existing = src,
                onDismiss = { editLocalSource = null },
                onSaved = { newPath, title ->
                    ShelfPreferences.updateLocalExtraPath(src.extraLocalPath, newPath, title)
                    editLocalSource = null
                    localTick++
                },
            )
        }
        editRemoteSource?.let { src ->
            RemoteSourceEditDialog(
                source = src,
                onDismiss = { editRemoteSource = null },
                onSaved = {
                    editRemoteSource = null
                    localTick++
                },
            )
        }
        deleteSource?.let { src ->
            DeleteSourceDialog(
                source = src,
                onDismiss = { deleteSource = null },
                onDeleted = {
                    deleteSource = null
                    localTick++
                },
            )
        }
        return
    }

    // ---------------- 目录层级 ----------------
    val crumb = top ?: return
    val srcInfo = sources.firstOrNull { it.key == crumb.sourceKey }
    val folders = currentContent?.folders.orEmpty()
    val books = currentContent?.books.orEmpty()
    val q = query.trim()
    val sortedFolders = remember(folders, spec, q) {
        val list = if (q.isBlank()) folders else folders.filter { it.name.contains(q, true) }
        sortShelfFolders(list, spec)
    }
    val sortedBooks = remember(books, spec, q) {
        val list = if (q.isBlank()) {
            books
        } else {
            books.filter {
                it.name.contains(q, true) || it.parentName.contains(q, true) ||
                    it.group.contains(q, true) || it.chapterUrl.contains(q, true)
            }
        }
        sortShelfBooks(list, spec)
    }

    fun enterFolder(folder: ShelfTreeFolder) {
        val parent = trail.lastOrNull() ?: return
        selection = emptySet()
        trail = trail + TreeCrumb(parent.sourceKey, folder.locator, folder.name)
    }

    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 12.dp, vertical = 2.dp),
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
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TextButton(onClick = {
                        selection = (
                            sortedFolders.map { treeFolderSelKey(it) } +
                                sortedBooks.map { treeBookSelKey(it) }
                            ).toSet()
                    }) { Text("全选本层") }
                    TextButton(onClick = {
                        val urls = selection.filter { it.startsWith("b:") }.map { it.removePrefix("b:") }
                        if (urls.isEmpty()) {
                            Toast.makeText(context, "没有选中的书籍", Toast.LENGTH_SHORT).show()
                        } else {
                            urls.forEach { ShelfPreferences.setFinished(it, true) }
                            selection = emptySet()
                            localTick++
                        }
                    }) { Text("标记已读") }
                    TextButton(onClick = {
                        val urls = selection.filter { it.startsWith("b:") }.map { it.removePrefix("b:") }
                        if (urls.isEmpty()) {
                            Toast.makeText(context, "没有选中的书籍", Toast.LENGTH_SHORT).show()
                        } else {
                            ShelfPreferences.hide(urls)
                            selection = emptySet()
                            localTick++
                            Toast.makeText(context, "已移出书架（原文件保留）", Toast.LENGTH_SHORT).show()
                        }
                    }) { Text("移出书架") }
                    TextButton(onClick = {
                        if (srcInfo?.kind == ShelfSourceKind.CLOUD115) {
                            Toast.makeText(context, "115 来源暂不支持删除原文件", Toast.LENGTH_SHORT).show()
                        } else {
                            val pickedFolders = sortedFolders.filter { treeFolderSelKey(it) in selection }
                            val pickedBooks = sortedBooks.filter { treeBookSelKey(it) in selection }
                            val targets = buildList<ShelfTreeTarget> {
                                pickedFolders.forEach { add(treeFolderTarget(it)) }
                                pickedBooks.filterNot { it.isImageBundle }.forEach { add(treeBookTarget(it)) }
                            }
                            val skippedBundles = pickedBooks.count { it.isImageBundle }
                            if (targets.isEmpty()) {
                                Toast.makeText(
                                    context,
                                    if (skippedBundles > 0) {
                                        "散图由目录图片聚合而成，不能单独删除；请删除所在文件夹"
                                    } else {
                                        "没有可删除的项"
                                    },
                                    Toast.LENGTH_LONG,
                                ).show()
                            } else {
                                if (skippedBundles > 0) {
                                    Toast.makeText(
                                        context,
                                        "已跳过 $skippedBundles 个散图条目（请删除所在文件夹）",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                deleteTargets = targets
                            }
                        }
                    }) { Text("删除原文件", color = MaterialTheme.colorScheme.error) }
                }
            }
        }

        if (searchOpen) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("搜索当前目录") },
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { query = ""; onCloseSearch() }) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭搜索")
                }
            }
        }

        // 返回 / 面包屑 / 刷新
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { trail = trail.dropLast(1) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回上一级")
            }
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                trail.forEachIndexed { idx, item ->
                    if (idx > 0) {
                        Text(
                            "›",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (idx == trail.lastIndex) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        modifier = Modifier.combinedClickable(onClick = { trail = trail.take(idx + 1) }),
                    ) {
                        Text(
                            item.name,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            IconButton(onClick = { localTick++ }) {
                Icon(Icons.Filled.Refresh, contentDescription = "刷新")
            }
        }

        // 排序 / 视图 / 更多
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                TextButton(onClick = { sortMenu = true }) {
                    Text("${treeSortLabel(sortKey)} ${if (sortDesc) "↓" else "↑"}")
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    ShelfSort.entries.forEach { key ->
                        DropdownMenuItem(
                            text = {
                                Text((if (sortKey == key) "✓ " else "  ") + treeSortLabel(key))
                            },
                            onClick = {
                                ShelfPreferences.treeSort.set(key)
                                // 1.9.24：切换到「文件名称」时默认升序（A→Z，0001.jpg 在 0001[0].jpg 前），
                                // 其它按时间/进度的键默认降序（新→旧）；之后仍可用下方升/降序菜单手动切换。
                                ShelfPreferences.treeSortDesc.set(key != ShelfSort.NAME)
                                sortMenu = false
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text((if (sortDesc) "✓ " else "  ") + "降序（新 → 旧 / Z → A）") },
                        onClick = {
                            ShelfPreferences.treeSortDesc.set(true)
                            sortMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text((if (!sortDesc) "✓ " else "  ") + "升序（旧 → 新 / A → Z）") },
                        onClick = {
                            ShelfPreferences.treeSortDesc.set(false)
                            sortMenu = false
                        },
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                ShelfPreferences.viewMode.set(
                    if (viewMode == ShelfViewMode.LIST) ShelfViewMode.GRID else ShelfViewMode.LIST,
                )
            }) { Text(if (viewMode == ShelfViewMode.LIST) "网格" else "列表") }
            Box {
                IconButton(onClick = { treeMenu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                }
                DropdownMenu(expanded = treeMenu, onDismissRequest = { treeMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("网格行列设置") },
                        onClick = { gridSettings = true; treeMenu = false },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (prefetchEnabled) "关闭子目录预取" else "开启子目录预取（限流）",
                            )
                        },
                        onClick = {
                            ShelfPreferences.treePrefetch.set(!prefetchEnabled)
                            treeMenu = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("刷新当前目录") },
                        onClick = { treeMenu = false; localTick++ },
                    )
                    DropdownMenuItem(
                        text = { Text("打开原文件目录") },
                        onClick = { treeMenu = false; onOpenFileTab() },
                    )
                }
            }
        }

        if (dirRefreshing) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        }

        if (dirError != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(8.dp),
            ) {
                Row(
                    Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        dirError.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { localTick++ }) { Text("重试") }
                }
            }
        }

        if (srcInfo == null && !dirLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("来源已不存在", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { trail = emptyList() }) { Text("返回书架首页") }
                }
            }
            return@Column
        }

        when {
            currentContent == null && dirLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text("正在读取目录…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            currentContent == null && dirError != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Text("目录加载失败", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            dirError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { localTick++ }) { Text("重试") }
                            TextButton(onClick = { trail = trail.dropLast(1) }) { Text("返回上一级") }
                        }
                    }
                }
            }
            currentContent != null && sortedFolders.isEmpty() && sortedBooks.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (q.isNotBlank()) "当前层级没有匹配项" else "这个目录里没有可显示的书籍或子文件夹",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            viewMode == ShelfViewMode.LIST -> {
                val currentKey = "${crumb.sourceKey}|${crumb.locator}"
                val scrollKey = "$currentKey|LIST"
                key(currentKey, "LIST") {
                    val saved = savedScrollPositions[scrollKey]
                    val listState = rememberLazyListState(
                        initialFirstVisibleItemIndex = saved?.first ?: 0,
                        initialFirstVisibleItemScrollOffset = saved?.second ?: 0,
                    )
                    DisposableEffect(currentKey, viewMode) {
                        onDispose {
                            savedScrollPositions[scrollKey] =
                                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                        if (sortedFolders.isNotEmpty()) {
                            item(key = "hdr_folders") {
                                TreeSectionHeader("文件夹（${sortedFolders.size}）")
                            }
                            items(sortedFolders, key = { "f:${it.locator}" }) { folder ->
                                val key = treeFolderSelKey(folder)
                                TreeFolderRow(
                                    folder = folder,
                                    selected = key in selection,
                                    onClick = {
                                        if (selection.isNotEmpty()) {
                                            selection = if (key in selection) selection - key else selection + key
                                        } else {
                                            enterFolder(folder)
                                        }
                                    },
                                    onLongClick = { folderMenu = folder },
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                        if (sortedBooks.isNotEmpty()) {
                            item(key = "hdr_books") {
                                TreeSectionHeader("书籍（${sortedBooks.size}）")
                            }
                            items(sortedBooks, key = { "b:${it.chapterUrl}" }) { book ->
                                val key = treeBookSelKey(book)
                                TreeBookRow(
                                    book = book,
                                    selected = key in selection,
                                    onClick = {
                                        if (selection.isNotEmpty()) {
                                            selection = if (key in selection) selection - key else selection + key
                                        } else {
                                            openBook(book)
                                        }
                                    },
                                    onLongClick = { bookMenu = book },
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }
            else -> {
                val currentKey = "${crumb.sourceKey}|${crumb.locator}"
                val scrollKey = "$currentKey|GRID"
                key(currentKey, "GRID") {
                    val saved = savedScrollPositions[scrollKey]
                    val gridState = rememberLazyGridState(
                        initialFirstVisibleItemIndex = saved?.first ?: 0,
                        initialFirstVisibleItemScrollOffset = saved?.second ?: 0,
                    )
                    DisposableEffect(currentKey, viewMode) {
                        onDispose {
                            savedScrollPositions[scrollKey] =
                                gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns.coerceIn(1, 8)),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                        items(sortedFolders, key = { "f:${it.locator}" }) { folder ->
                            val key = treeFolderSelKey(folder)
                            TreeFolderCard(
                                folder = folder,
                                coverHeight = gridCoverHeight,
                                selected = key in selection,
                                onClick = {
                                    if (selection.isNotEmpty()) {
                                        selection = if (key in selection) selection - key else selection + key
                                    } else {
                                        enterFolder(folder)
                                    }
                                },
                                onLongClick = { folderMenu = folder },
                            )
                        }
                        items(sortedBooks, key = { "b:${it.chapterUrl}" }) { book ->
                            val key = treeBookSelKey(book)
                            TreeBookCard(
                                book = book,
                                coverHeight = gridCoverHeight,
                                selected = key in selection,
                                onClick = {
                                    if (selection.isNotEmpty()) {
                                        selection = if (key in selection) selection - key else selection + key
                                    } else {
                                        openBook(book)
                                    }
                                },
                                onLongClick = { bookMenu = book },
                            )
                        }
                    }
                }
            }
        }
    }

    // 1.9.24：文件夹长按菜单（重命名 / 删除原文件夹 / 进入多选）。
    folderMenu?.let { folder ->
        val is115 = srcInfo?.kind == ShelfSourceKind.CLOUD115
        AlertDialog(
            onDismissRequest = { folderMenu = null },
            title = {
                Text(
                    folder.name.ifBlank { "文件夹操作" },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column {
                    Text(
                        "路径：${folder.locator}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    TextButton(
                        onClick = {
                            selection = selection + treeFolderSelKey(folder)
                            folderMenu = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("选择此文件夹（多选）") }
                    if (!is115) {
                        TextButton(
                            onClick = {
                                folderMenu = null
                                renameTarget = treeFolderTarget(folder)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("重命名") }
                        TextButton(
                            onClick = {
                                folderMenu = null
                                deleteTargets = listOf(treeFolderTarget(folder))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("删除原文件夹", color = MaterialTheme.colorScheme.error) }
                    } else {
                        Text(
                            "115 来源暂不支持重命名 / 删除原文件，请到 115 客户端操作。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { folderMenu = null }) { Text("关闭") } },
        )
    }

    bookMenu?.let { book ->
        val is115 = srcInfo?.kind == ShelfSourceKind.CLOUD115
        AlertDialog(
            onDismissRequest = { bookMenu = null },
            title = {
                Text(
                    book.name.ifBlank { "书籍操作" },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column {
                    Text(
                        "路径：${book.chapterUrl}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    TextButton(
                        onClick = {
                            reloadTreeBookCover(context, book)
                            bookMenu = null
                            localTick++
                            Toast.makeText(context, "正在重新加载封面", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("重新加载封面") }
                    TextButton(
                        onClick = { bookMenu = null; infoBook = book },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("详情 / 路径") }
                    TextButton(
                        onClick = {
                            selection = selection + treeBookSelKey(book)
                            bookMenu = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("选择此书（多选）") }
                    if (!is115 && !book.isImageBundle) {
                        TextButton(
                            onClick = {
                                bookMenu = null
                                renameTarget = treeBookTarget(book)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("重命名") }
                        TextButton(
                            onClick = {
                                bookMenu = null
                                deleteTargets = listOf(treeBookTarget(book))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("删除原文件", color = MaterialTheme.colorScheme.error) }
                    } else if (book.isImageBundle) {
                        Text(
                            "散图由所在目录的图片聚合而成，不能单独重命名或删除；请对所在文件夹操作。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    } else if (is115) {
                        Text(
                            "115 来源暂不支持重命名 / 删除原文件，请到 115 客户端操作。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                    TextButton(
                        onClick = {
                            ShelfPreferences.setFinished(book.chapterUrl, !treeBookFinished(book))
                            bookMenu = null
                            localTick++
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (treeBookFinished(book)) "标记为未读完" else "标记为已读完") }
                    TextButton(
                        onClick = {
                            ShelfPreferences.hide(listOf(book.chapterUrl))
                            bookMenu = null
                            localTick++
                            Toast.makeText(context, "已移出书架（原文件保留）", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("移出书架（隐藏）") }
                    TextButton(
                        onClick = { bookMenu = null; onOpenLocation(book.chapterUrl) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("打开原文件位置") }
                }
            },
            confirmButton = { TextButton(onClick = { bookMenu = null }) { Text("关闭") } },
        )
    }

    // 1.9.24：重命名原文件 / 原文件夹。
    renameTarget?.let { target ->
        var newName by remember(target) { mutableStateOf(target.name) }
        var renameError by remember(target) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!mutating) renameTarget = null },
            title = { Text(if (target.isFolder) "重命名文件夹" else "重命名原文件") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it; renameError = null },
                        label = { Text("新名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        buildString {
                            if (!target.isFolder) {
                                append("请保留扩展名（如 .zip / .cbz / .epub），否则可能无法识别。\n")
                            }
                            append("只重命名原").append(if (target.isFolder) "文件夹" else "文件")
                            append("，不改文件内容；重命名后旧路径的阅读进度与历史不会跟随新名称。")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    renameError?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !mutating,
                    onClick = {
                        val validation = ShelfTreeMutations.validateName(newName)
                        val src = sources.firstOrNull { it.key == target.sourceKey }
                        if (validation != null) {
                            renameError = validation
                        } else if (src == null) {
                            renameError = "来源已不存在"
                        } else {
                            mutating = true
                            renameError = null
                            scope.launch {
                                val result = runCatching { ShelfTreeMutations.rename(src, target, newName) }
                                mutating = false
                                result.onSuccess {
                                    ShelfTreeCache.invalidate(context, ShelfTreeCache.key(src.key, crumb.locator))
                                    renameTarget = null
                                    localTick++
                                    Toast.makeText(
                                        context,
                                        "已重命名为「${newName.trim()}」",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }.onFailure {
                                    renameError = "重命名失败：${it.message ?: "未知错误"}"
                                }
                            }
                        }
                    },
                ) { Text("重命名") }
            },
            dismissButton = {
                TextButton(onClick = { if (!mutating) renameTarget = null }) { Text("取消") }
            },
        )
    }

    // 1.9.24：删除原文件 / 原文件夹确认（不可恢复，必须二次确认）。
    deleteTargets?.let { targets ->
        val folderCount = targets.count { it.isFolder }
        val bookCount = targets.size - folderCount
        AlertDialog(
            onDismissRequest = { if (!mutating) deleteTargets = null },
            title = {
                Text(
                    when {
                        targets.size > 1 -> "删除所选原文件（${targets.size} 项）"
                        folderCount > 0 -> "删除原文件夹"
                        else -> "删除原文件"
                    },
                )
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        buildString {
                            append("将从")
                            append(
                                when (srcInfo?.kind) {
                                    ShelfSourceKind.LOCAL -> "本机磁盘"
                                    ShelfSourceKind.WEBDAV -> "WebDAV 服务器"
                                    ShelfSourceKind.SMB -> "SMB 共享"
                                    else -> "来源"
                                },
                            )
                            append("永久删除以下 ").append(targets.size).append(" 项，无法恢复")
                            if (folderCount > 0) {
                                append("（文件夹会连同其中全部文件与子文件夹一起删除）")
                            }
                            append("：")
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(6.dp))
                    targets.take(8).forEach { target ->
                        Text(
                            "· " + (if (target.isFolder) "[文件夹] " else "") + target.name,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (targets.size > 8) {
                        Text(
                            "… 等共 ${targets.size} 项",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (bookCount > 0) "只删除原文件，已有阅读历史仍会保留。" else "只删除原文件夹，已有阅读历史仍会保留。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !mutating,
                    onClick = {
                        val src = sources.firstOrNull { it.key == targets.first().sourceKey }
                        if (src == null) {
                            Toast.makeText(context, "来源已不存在", Toast.LENGTH_SHORT).show()
                            deleteTargets = null
                        } else {
                            mutating = true
                            scope.launch {
                                val errors = ShelfTreeMutations.delete(src, targets)
                                mutating = false
                                ShelfTreeCache.invalidate(context, ShelfTreeCache.key(src.key, crumb.locator))
                                selection = emptySet()
                                deleteTargets = null
                                localTick++
                                val ok = targets.size - errors.size
                                val msg = when {
                                    errors.isEmpty() -> "已删除 $ok 项原文件"
                                    ok == 0 -> "删除失败：${errors.first()}"
                                    else -> "已删除 $ok 项，${errors.size} 项失败：${errors.first()}"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { if (!mutating) deleteTargets = null }) { Text("取消") }
            },
        )
    }

    infoBook?.let { book ->
        TreeBookInfoDialog(
            book = book,
            onDismiss = { infoBook = null },
            onOpenLocation = {
                infoBook = null
                onOpenLocation(book.chapterUrl)
            },
        )
    }

    if (gridSettings) {
        GridSettingsDialog(columns, rows, onDismiss = { gridSettings = false })
    }
}

@Composable
private fun TreeSectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

@Composable
private fun sourceIcon(kind: ShelfSourceKind): ImageVector = when (kind) {
    ShelfSourceKind.LOCAL -> Icons.Filled.Folder
    ShelfSourceKind.WEBDAV -> Icons.Filled.CloudQueue
    ShelfSourceKind.SMB -> Icons.Filled.FolderOpen
    ShelfSourceKind.CLOUD115 -> Icons.Filled.CloudQueue
}

@Composable
private fun SourceRootCard(
    source: ShelfSourceInfo,
    covers: List<Any>,
    statsText: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (covers.isNotEmpty()) {
                    FolderCoverMosaic(
                        models = covers,
                        modifier = Modifier.size(46.dp),
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                sourceIcon(source.kind),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        source.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        source.subtitle.ifBlank { source.kind.label },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                statsText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 1.9.16：来源卡片长按菜单（本地内置根 / 本地额外路径 / 远程连接）。 */
@Composable
private fun SourceMenuDialog(
    source: ShelfSourceInfo,
    onDismiss: () -> Unit,
    onAddLocalPath: () -> Unit,
    onOpenFileTab: () -> Unit,
    onEditLocal: () -> Unit,
    onEditRemote: () -> Unit,
    onDelete: () -> Unit,
    onRemoveLocalRoot: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(source.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text(
                    source.subtitle.ifBlank { source.kind.label },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                when {
                    source.kind == ShelfSourceKind.LOCAL && source.extraLocalPath.isBlank() -> {
                        Text(
                            "内置本地根目录",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = onAddLocalPath, modifier = Modifier.fillMaxWidth()) {
                            Text("添加本地路径")
                        }
                        TextButton(onClick = onOpenFileTab, modifier = Modifier.fillMaxWidth()) {
                            Text("编辑本地根目录（打开文件目录）")
                        }
                        TextButton(onClick = onRemoveLocalRoot, modifier = Modifier.fillMaxWidth()) {
                            Text("移除默认本地来源", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    source.kind == ShelfSourceKind.LOCAL -> {
                        TextButton(onClick = onEditLocal, modifier = Modifier.fillMaxWidth()) {
                            Text("编辑路径")
                        }
                        TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                            Text("删除来源", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    else -> {
                        TextButton(onClick = onEditRemote, modifier = Modifier.fillMaxWidth()) {
                            Text("编辑来源")
                        }
                        TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                            Text("删除来源", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 添加 / 编辑本地任意路径来源。 */
@Composable
private fun LocalPathEditDialog(
    existing: ShelfSourceInfo?,
    onDismiss: () -> Unit,
    onSaved: (String, String) -> Unit,
) {
    val initialTitle = remember(existing) {
        existing?.let { s ->
            ShelfPreferences.localExtraPaths().firstOrNull { it.first == s.extraLocalPath }?.second.orEmpty()
        }.orEmpty()
    }
    var path by remember(existing) { mutableStateOf(existing?.extraLocalPath.orEmpty()) }
    var title by remember(existing) { mutableStateOf(initialTitle) }
    var error by remember(existing) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val fs = remember { Injekt.get<LocalSourceFileSystem>() }
    // 1.9.18：本地路径不再只能手填——弹系统目录选择器，选中后解析成真实绝对路径回填。
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val real = runCatching {
                UniFile.fromUri(context, uri)?.let { fs.realPathOf(it) }
            }.getOrNull() ?: runCatching {
                // 兜底：部分设备的 UniFile 不识别 tree URI，直接按 tree 文档 ID 还原真实路径。
                val docId = android.provider.DocumentsContract.getTreeDocumentId(uri)
                val decoded = android.net.Uri.decode(docId)
                val colon = decoded.indexOf(':')
                if (colon < 0) {
                    File(File.separator, decoded).canonicalPath
                } else {
                    val volume = decoded.substring(0, colon)
                    val rel = decoded.substring(colon + 1).trimStart('/')
                    val root = when (volume) {
                        "primary", "home" -> android.os.Environment.getExternalStorageDirectory()
                        else -> File("/storage", volume)
                    }
                    File(root, rel).canonicalPath
                }
            }.getOrNull()
            if (!real.isNullOrBlank()) {
                path = real
                error = null
            } else {
                error = "无法解析所选文件夹的绝对路径，请确认已授予存储访问权限"
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "添加本地路径" else "编辑本地路径") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it; error = null },
                    label = { Text("绝对路径") },
                    placeholder = { Text("/storage/emulated/0/Books") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    onClick = { runCatching { folderPicker.launch(null) }.onFailure { error = "无法打开系统文件夹选择器" } },
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("选择文件夹")
                }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("显示名称（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "点「选择文件夹」选取，或直接输入绝对路径；名称留空时自动使用文件夹名。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val raw = path.trim()
                if (raw.isEmpty()) {
                    error = "请输入路径"
                } else if (!raw.startsWith("/")) {
                    error = "请输入以 / 开头的绝对路径"
                } else {
                    val f = File(raw)
                    when {
                        !f.exists() -> error = "路径不存在：$raw"
                        !f.isDirectory -> error = "不是文件夹：$raw"
                        else -> {
                            val norm = runCatching { f.canonicalPath }.getOrDefault(raw)
                            onSaved(norm, title.trim())
                        }
                    }
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun RemoteSourceEditDialog(
    source: ShelfSourceInfo,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    when (source.kind) {
        ShelfSourceKind.WEBDAV -> WebDavSourceEditDialog(source, onDismiss, onSaved)
        ShelfSourceKind.SMB -> SmbSourceEditDialog(source, onDismiss, onSaved)
        ShelfSourceKind.CLOUD115 -> Cloud115SourceEditDialog(source, onDismiss, onSaved)
        ShelfSourceKind.LOCAL -> Unit
    }
}

@Composable
private fun WebDavSourceEditDialog(
    source: ShelfSourceInfo,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val conn = remember(source.key) { WebDavConnectionStore.all().firstOrNull { it.id == source.connId } }
    if (conn == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("WebDAV 来源") },
            text = { Text("连接不存在或已被删除") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        )
        return
    }
    var name by remember(conn.id) { mutableStateOf(conn.name) }
    var baseUrl by remember(conn.id) { mutableStateOf(conn.baseUrl) }
    var user by remember(conn.id) { mutableStateOf(conn.user) }
    var pass by remember(conn.id) { mutableStateOf("") }
    var insecure by remember(conn.id) { mutableStateOf(conn.insecureTls) }
    var error by remember(conn.id) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑 WebDAV 来源") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("来源名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; error = null },
                    label = { Text("服务器地址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("用户名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("密码（留空表示不修改）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth().clickable { insecure = !insecure },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = insecure, onCheckedChange = { insecure = it })
                    Text("忽略 HTTPS 证书校验", style = MaterialTheme.typography.bodySmall)
                }
                error?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val url = baseUrl.trim()
                if (url.isEmpty()) {
                    error = "请填写服务器地址"
                } else {
                    runCatching { WebDavConnectionStore.update(conn.id, name, url, user, pass, insecure) }
                        .onSuccess { onSaved() }
                        .onFailure { error = "保存失败：${it.message}" }
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun SmbSourceEditDialog(
    source: ShelfSourceInfo,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val conn = remember(source.key) { SmbConnectionStore.all().firstOrNull { it.id == source.connId } }
    if (conn == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("SMB 来源") },
            text = { Text("连接不存在或已被删除") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        )
        return
    }
    var name by remember(conn.id) { mutableStateOf(conn.name) }
    var host by remember(conn.id) { mutableStateOf(conn.host) }
    var portText by remember(conn.id) { mutableStateOf(conn.port.toString()) }
    var share by remember(conn.id) { mutableStateOf(conn.share) }
    var path by remember(conn.id) { mutableStateOf(conn.path) }
    var domain by remember(conn.id) { mutableStateOf(conn.domain) }
    var user by remember(conn.id) { mutableStateOf(conn.user) }
    var pass by remember(conn.id) { mutableStateOf("") }
    var error by remember(conn.id) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑 SMB 来源") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("来源名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it; error = null },
                    label = { Text("主机 / IP") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it; error = null },
                        label = { Text("端口") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = share,
                        onValueChange = { share = it; error = null },
                        label = { Text("共享名") },
                        singleLine = true,
                        modifier = Modifier.weight(2f),
                    )
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("起始路径（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text("域（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("用户名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("密码（留空表示不修改）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val h = host.trim()
                if (h.isEmpty()) {
                    error = "请填写主机 / IP"
                } else {
                    val port = portText.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: SmbConnection.DEFAULT_PORT
                    runCatching {
                        SmbConnectionStore.update(
                            conn.id, name, h, port, share, path, domain, user, pass,
                        )
                    }
                        .onSuccess { onSaved() }
                        .onFailure { error = "保存失败：${it.message}" }
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun Cloud115SourceEditDialog(
    source: ShelfSourceInfo,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val conn = remember(source.key) { Cloud115ConnectionStore.get(source.connId) }
    if (conn == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("115 来源") },
            text = { Text("连接不存在或已被删除") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        )
        return
    }
    var name by remember(conn.id) { mutableStateOf(conn.name) }
    var rootCid by remember(conn.id) { mutableStateOf(conn.rootCid) }
    var error by remember(conn.id) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑 115 来源") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("来源名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = rootCid,
                    onValueChange = { rootCid = it; error = null },
                    label = { Text("起始目录 CID（0 为根目录）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "授权令牌不在这里显示；如需重新授权请到来源管理删除后重新添加。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                runCatching { Cloud115ConnectionStore.update(conn.id, name, rootCid, "") }
                    .onSuccess { onSaved() }
                    .onFailure { error = "保存失败：${it.message}" }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun DeleteSourceDialog(
    source: ShelfSourceInfo,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除来源") },
        text = {
            Text(
                "确定删除来源「${source.title}」？\n只移除这个来源入口，不会删除本地或远程文件；已有阅读历史与进度仍会保留。",
            )
        },
        confirmButton = {
            TextButton(onClick = {
                runCatching {
                    when (source.kind) {
                        ShelfSourceKind.LOCAL -> {
                            if (source.extraLocalPath.isNotBlank()) {
                                ShelfPreferences.removeLocalExtraPath(source.extraLocalPath)
                            } else {
                                // 1.9.23: 内置本地根来源可移除（等价于隐藏来源卡片）。
                                ShelfPreferences.localRootRemoved.set(true)
                            }
                        }
                        ShelfSourceKind.WEBDAV -> WebDavConnectionStore.remove(source.connId)
                        ShelfSourceKind.SMB -> SmbConnectionStore.remove(source.connId)
                        ShelfSourceKind.CLOUD115 -> {
                            Cloud115ConnectionStore.remove(source.connId)
                            Cloud115Api.invalidateCache(source.connId)
                        }
                    }
                }
                onDeleted()
            }) { Text("删除", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 文件夹封面拼贴：1 张满铺 / 2 张左右 / 3 张左一右二 / 4 张 2×2。 */
@Composable
private fun FolderCoverMosaic(
    models: List<Any>,
    modifier: Modifier,
) {
    val shown = models.take(4)
    Box(modifier.clip(RoundedCornerShape(6.dp))) {
        when (shown.size) {
            1 -> MosaicCoverCell(shown[0], Modifier.fillMaxSize())
            2 -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                MosaicCoverCell(shown[0], Modifier.weight(1f).fillMaxHeight())
                MosaicCoverCell(shown[1], Modifier.weight(1f).fillMaxHeight())
            }
            3 -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                MosaicCoverCell(shown[0], Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    MosaicCoverCell(shown[1], Modifier.weight(1f).fillMaxWidth())
                    MosaicCoverCell(shown[2], Modifier.weight(1f).fillMaxWidth())
                }
            }
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    MosaicCoverCell(shown[0], Modifier.weight(1f).fillMaxHeight())
                    MosaicCoverCell(shown[1], Modifier.weight(1f).fillMaxHeight())
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    MosaicCoverCell(shown[2], Modifier.weight(1f).fillMaxHeight())
                    MosaicCoverCell(shown[3], Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun MosaicCoverCell(model: Any, modifier: Modifier) {
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.surfaceVariant) {
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(model).build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            error = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Image,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }
}

/** 文件夹封面：有封面拼贴（最多 4 张）用拼贴，否则文件夹图标；左上角带角标（已读/总数 或 总本数）。 */
@Composable
private fun TreeFolderArt(
    models: List<Any>,
    modifier: Modifier,
    iconSize: Dp = 36.dp,
    badge: String? = null,
) {
    Box(modifier) {
        if (models.isNotEmpty()) {
            FolderCoverMosaic(models, Modifier.fillMaxSize())
        } else {
            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(iconSize),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Icon(
                    Icons.Filled.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
                if (badge != null) {
                    Spacer(Modifier.width(2.dp))
                    Text(
                        badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun TreeFolderCard(
    folder: ShelfTreeFolder,
    coverHeight: Dp,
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
        TreeFolderArt(
            models = folder.coverModels,
            modifier = Modifier.fillMaxWidth().height(coverHeight),
            badge = folder.statsLabel,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            folder.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            folder.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TreeFolderRow(
    folder: ShelfTreeFolder,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TreeFolderArt(
            models = folder.coverModels,
            modifier = Modifier.size(52.dp, 70.dp),
            iconSize = 28.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                folder.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                folder.listSubtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TreeBookCard(
    book: ShelfTreeBook,
    coverHeight: Dp,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val progress = treeBookProgress(book)
    Column(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(coverHeight)) {
            ShelfCover(book.coverModel, Modifier.fillMaxSize())
            Surface(
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
            ) {
                Text(
                    treeSourceLabel(book.chapterUrl),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            if (treeBookFinished(book)) {
                Surface(
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                ) {
                    Text(
                        "读完",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            // 1.9.23: 页数显示在封面角标上；卡片副标题继续显示文件大小。
            val pageLabel = treeBookPageLabel(book)
            if (pageLabel != null) {
                Surface(
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp),
                ) {
                    Text(
                        pageLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            } else if (progress > 0f) {
                Surface(
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp),
                ) {
                    Text(
                        "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            book.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            treeBookGridSubtitle(book),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TreeBookRow(
    book: ShelfTreeBook,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val progress = treeBookProgress(book)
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
                    book.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    treeSourceLabel(book.chapterUrl),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.background(
                        MaterialTheme.colorScheme.secondaryContainer,
                        RoundedCornerShape(4.dp),
                    ).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Text(
                treeBookRowSubtitle(book),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (progress > 0f || book.history != null) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                )
            }
        }
    }
}

@Composable
private fun TreeBookInfoDialog(
    book: ShelfTreeBook,
    onDismiss: () -> Unit,
    onOpenLocation: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                book.name.ifBlank { "书籍详情" },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column {
                TreeInfoLine("来源", treeSourceLabel(book.chapterUrl))
                TreeInfoLine("所在目录", book.parentName.ifBlank { "—" })
                TreeInfoLine("路径 / 链接", book.chapterUrl)
                TreeInfoLine("大小", if (book.size > 0) formatTreeSize(book.size) else "未知")
                TreeInfoLine(
                    "进度",
                    when {
                        book.totalPages > 0 -> "${book.lastPageRead + 1} / ${book.totalPages} 页"
                        book.lastPageRead > 0 -> "已读第 ${book.lastPageRead + 1} 页"
                        else -> "未读"
                    },
                )
                if (book.isImageBundle) {
                    TreeInfoLine("类型", "散图目录（${book.imageCount} 张）")
                }
                if (book.history != null) {
                    TreeInfoLine("最近阅读", formatRelativeTime(book.readAt))
                    TreeInfoLine(
                        "阅读时长",
                        formatReadDuration(book.allHistory.sumOf { it.readDuration }),
                    )
                }
                if (book.group.isNotBlank()) {
                    TreeInfoLine("分组", book.group)
                }
                if (!book.available) {
                    TreeInfoLine("状态", "源文件失效")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = { TextButton(onClick = onOpenLocation) { Text("打开位置") } },
    )
}

@Composable
private fun TreeInfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            "$label：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

/** 长按「重新加载封面」：按来源清缓存 + 清 Coil 内存缓存，随后重解析目录的封面模型。 */
private fun reloadTreeBookCover(context: Context, book: ShelfTreeBook) {
    try {
        val url = book.chapterUrl
        when {
            WebDavCoverCache.isWebDavChapter(url) -> WebDavCoverCache.invalidateCache(context, url)
            SmbCoverCache.isSmbChapter(url) -> SmbCoverCache.invalidateCache(context, url)
            Cloud115CoverCache.isCloud115Chapter(url) -> Cloud115CoverCache.invalidateCache(context, url)
            else -> {
                val data = book.coverModel as? LocalCoverData
                if (data != null) {
                    LocalCoverFetcher.invalidateCache(context, data)
                } else {
                    resolveLocalFile(url)?.let { f ->
                        LocalCoverFetcher.invalidateCache(
                            context,
                            LocalCoverData(f, runCatching { f.lastModified() ?: 0L }.getOrDefault(0L)),
                        )
                    }
                }
            }
        }
        coil3.SingletonImageLoader.get(context.applicationContext).memoryCache?.clear()
    } catch (t: Throwable) {
        Toast.makeText(context, "封面缓存清理失败：${t.message}", Toast.LENGTH_SHORT).show()
    }
}
