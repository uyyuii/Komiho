package app.mihonsy.komga.data

import android.content.Context
import app.mihonsy.komga.data.cloud115.Cloud115Api
import app.mihonsy.komga.data.cloud115.Cloud115ConnectionStore
import app.mihonsy.komga.data.cloud115.Cloud115Entry
import app.mihonsy.komga.data.smb.SmbBrowse
import app.mihonsy.komga.data.smb.SmbConnectionStore
import app.mihonsy.komga.data.webdav.ChapterPageCountMemo
import app.mihonsy.komga.data.webdav.WebDavConnectionStore
import app.mihonsy.komga.data.webdav.WebDavCredentialCrypto
import app.mihonsy.komga.data.webdav.WebDavPropfind
import app.mihonsy.komga.ui.countChapterPages
import app.mihonsy.komga.ui.resolveLocalFile
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.coil.LocalCoverData
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.model.LocalHistoryItem
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.io.LocalSourceFileSystem
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 书架目录树里的来源类型（每个来源 = 首页一张大文件夹卡片）。 */
enum class ShelfSourceKind(val label: String) {
    LOCAL("本地"),
    WEBDAV("WebDAV"),
    SMB("SMB"),
    CLOUD115("115"),
}

/** 书架首页的一个「来源根」。 */
data class ShelfSourceInfo(
    /** 稳定键：local / webdav:<connId> / smb:<connId> / 115:<connId>。 */
    val key: String,
    val kind: ShelfSourceKind,
    val title: String,
    val subtitle: String,
    /** 根目录定位器：本地真实路径 / WebDAV baseUrl / SMB 起始 relPath / 115 rootCid。 */
    val rootLocator: String,
    val connId: String = "",
    /** 115 章节 URL 用的账号级 ownerId（其它来源为空）。 */
    val urlOwnerId: String = "",
    /** 1.9.16：本地额外路径来源（非内置本地根）对应的真实目录；内置来源为空。 */
    val extraLocalPath: String = "",
)

/** 目录里的一个子文件夹（含历史叠加出的已读统计与封面拼贴）。 */
data class ShelfTreeFolder(
    val sourceKey: String,
    val locator: String,
    val name: String,
    /**
     * 文件夹封面拼贴（0–4 张，1.9.15 起支持多张）：
     * 优先子树最近阅读的书封面；不足时按当前排序补子文件夹封面；纯书目录没有在读书时取第一本书封面。
     * 仅使用历史叠加与已访问过的目录缓存（只读），不新读目录/不下载封面。
     */
    val coverModels: List<Any> = emptyList(),
    val readCount: Int = 0,
    /** 仅当该文件夹的目录列表之前被访问过（有缓存）时才有值，不预取。 */
    val totalCount: Int? = null,
    /** 1.9.16：已访问过（有缓存）时里面的子文件夹数量；未知为 null。 */
    val folderCount: Int? = null,
    val lastReadAt: Long = 0L,
    val addedAt: Long = 0L,
    val latestBookName: String? = null,
    val latestPageLabel: String? = null,
) {
    val statsLabel: String?
        get() = when {
            totalCount != null && totalCount > 0 && readCount in 1..totalCount -> "$readCount/$totalCount"
            totalCount != null && totalCount > 0 -> "$totalCount 本"
            readCount > 0 -> "已读 $readCount 本"
            else -> null
        }

    /** 网格卡片副标题：显示里面有多少文件夹；没有文件夹则显示多少本书（仅用已访问缓存）。 */
    val subtitle: String
        get() = when {
            folderCount != null && folderCount > 0 -> buildString {
                append("$folderCount 个文件夹")
                val books = totalCount ?: 0
                if (books > 0) append(" · $books 本书")
            }
            totalCount != null && totalCount > 0 -> "$totalCount 本书"
            folderCount != null -> "空文件夹"
            readCount > 0 -> "已读 $readCount 本"
            else -> "文件夹"
        }

    /** 列表行副标题：文件夹/书籍数量 + 已读进度（不再显示正在读那本的页码）。 */
    val listSubtitle: String
        get() = listOfNotNull(
            subtitle,
            statsLabel?.takeIf { it.contains('/') || (readCount > 0 && totalCount == null) },
        ).distinct().joinToString(" · ")
}

/** 目录里的一个可读条目（归档/epub/pdf/mobi，或散图目录聚合出的一本）。 */
data class ShelfTreeBook(
    val sourceKey: String,
    /** 历史/章节使用的规范 chapterUrl（与打开函数写入的一致）。 */
    val chapterUrl: String,
    val name: String,
    val size: Long = 0L,
    val mtime: Long = 0L,
    val addedAt: Long = 0L,
    /** 散图目录聚合条目。 */
    val isImageBundle: Boolean = false,
    val imageCount: Int = 0,
    /** 打开用的原始定位器（图片聚合时取第一张图的 locator）。 */
    val openLocator: String = "",
    /** 最近的阅读历史（未读过为 null）。 */
    val history: LocalHistoryItem? = null,
    val allHistory: List<LocalHistoryItem> = emptyList(),
    val totalPages: Int = 0,
    val lastPageRead: Int = 0,
    val readAt: Long = 0L,
    val mangaTitle: String = "",
    val group: String = "",
    val finished: Boolean = false,
    val available: Boolean = true,
    val coverModel: Any? = null,
    val parentName: String = "",
    val cloudEntry: Cloud115Entry? = null,
)

data class ShelfDirContent(
    val folders: List<ShelfTreeFolder> = emptyList(),
    val books: List<ShelfTreeBook> = emptyList(),
)

data class ShelfBookOverlay(
    val chapterUrl: String,
    val rep: LocalHistoryItem,
    val all: List<LocalHistoryItem>,
    val totalPages: Int,
    val readAt: Long,
    val addedAt: Long,
    val finished: Boolean,
)

data class ShelfFolderReadStats(
    val readCount: Int,
    val lastReadAt: Long,
    val latest: ShelfBookOverlay?,
)

data class ShelfSourceReadStats(
    val readCount: Int,
    val lastReadAt: Long,
    val lastAddedAt: Long,
    val latest: ShelfBookOverlay?,
)

data class ShelfOverlayEntry(
    val overlay: ShelfBookOverlay,
    val sourceKey: String,
    val webDavFullUrl: String?,
    val smbRelPath: String?,
    val cloudParentCid: String?,
)

/** 历史叠加索引：按章节 URL 与各来源目录前缀查阅读状态/最近阅读。 */
class ShelfOverlayIndex internal constructor(private val allEntries: List<ShelfOverlayEntry>) {
    private val byUrl: Map<String, ShelfOverlayEntry> = allEntries.associateBy { it.overlay.chapterUrl }
    private val statsCache = ConcurrentHashMap<String, ShelfFolderReadStats>()
    private val recentCache = ConcurrentHashMap<String, List<ShelfBookOverlay>>()

    val lastRead: ShelfBookOverlay? = allEntries
        .filter { it.overlay.readAt > 0L }
        .maxByOrNull { it.overlay.readAt }
        ?.overlay

    fun entryFor(url: String): ShelfOverlayEntry? = byUrl[url]

    fun overlayFor(url: String): ShelfBookOverlay? = byUrl[url]?.overlay

    fun sourceStats(source: ShelfSourceInfo): ShelfSourceReadStats {
        val list = allEntries.filter { belongsToSource(it, source) }
        if (list.isEmpty()) return ShelfSourceReadStats(0, 0L, 0L, null)
        val latest = list.filter { it.overlay.readAt > 0L }.maxByOrNull { it.overlay.readAt }?.overlay
        return ShelfSourceReadStats(
            readCount = list.size,
            lastReadAt = list.maxOfOrNull { it.overlay.readAt } ?: 0L,
            lastAddedAt = list.maxOfOrNull { it.overlay.addedAt } ?: 0L,
            latest = latest,
        )
    }

    fun folderStats(source: ShelfSourceInfo, locator: String): ShelfFolderReadStats {
        val cacheKey = "${source.key}|$locator"
        statsCache[cacheKey]?.let { return it }
        val matched = allEntries.filter { matchesFolder(it, source, locator) }
        val value = if (matched.isEmpty()) {
            ShelfFolderReadStats(0, 0L, null)
        } else {
            val latest = matched.filter { it.overlay.readAt > 0L }.maxByOrNull { it.overlay.readAt }?.overlay
                ?: matched.maxByOrNull { it.overlay.addedAt }?.overlay?.takeIf { it.readAt > 0L }
            ShelfFolderReadStats(
                readCount = matched.size,
                lastReadAt = matched.maxOfOrNull { it.overlay.readAt } ?: 0L,
                latest = latest,
            )
        }
        synchronized(statsCache) {
            return statsCache.getOrPut(cacheKey) { value }
        }
    }

    /** 文件夹（含子目录）内最近阅读过的条目，按 readAt 倒序；115 只按直接父目录匹配。 */
    fun recentOverlaysInFolder(
        source: ShelfSourceInfo,
        locator: String,
        limit: Int = 4,
    ): List<ShelfBookOverlay> {
        val cacheKey = "${source.key}|$locator|$limit"
        recentCache[cacheKey]?.let { return it }
        val value = allEntries.asSequence()
            .filter { it.overlay.readAt > 0L && matchesFolder(it, source, locator) }
            .sortedByDescending { it.overlay.readAt }
            .map { it.overlay }
            .distinctBy { it.chapterUrl }
            .take(limit)
            .toList()
        synchronized(recentCache) {
            return recentCache.getOrPut(cacheKey) { value }
        }
    }

    /**
     * 1.9.23: 历史条目归属判断。本地来源的历史 URL 都是绝对路径（sourceKey 恒为 "local"），
     * 因此本地来源按「根目录前缀包含」归属——额外添加的本地路径来源也能拿到自己的
     * 最近阅读/已读进度，而不是全部算在内置本地根目录名下。
     */
    private fun belongsToSource(e: ShelfOverlayEntry, source: ShelfSourceInfo): Boolean = when (source.kind) {
        ShelfSourceKind.LOCAL -> {
            if (e.sourceKey != "local") {
                false
            } else {
                val root = source.rootLocator.trimEnd('/')
                if (root.isEmpty()) {
                    true
                } else {
                    val url = e.overlay.chapterUrl
                    url == root || url.startsWith("$root/")
                }
            }
        }
        else -> e.sourceKey == source.key
    }

    private fun matchesFolder(e: ShelfOverlayEntry, source: ShelfSourceInfo, locator: String): Boolean {
        if (source.kind == ShelfSourceKind.LOCAL) {
            if (e.sourceKey != "local") return false
            val p = locator.trimEnd('/')
            return p.isEmpty() || e.overlay.chapterUrl == p || e.overlay.chapterUrl.startsWith("$p/")
        }
        if (e.sourceKey != source.key) return false
        return when (source.kind) {
            ShelfSourceKind.LOCAL -> false
            ShelfSourceKind.WEBDAV -> {
                val full = e.webDavFullUrl?.trimEnd('/') ?: return false
                val p = locator.trimEnd('/')
                p.isEmpty() || full == p || full.startsWith("$p/")
            }
            ShelfSourceKind.SMB -> {
                val rel = e.smbRelPath?.trim('/') ?: return false
                val p = locator.trim('/')
                p.isEmpty() || rel == p || rel.startsWith("$p/")
            }
            ShelfSourceKind.CLOUD115 -> {
                // 115 章节 URL 只带直接父目录 cid，按直接父目录统计已读。
                val p = locator.ifBlank { source.rootLocator }
                e.cloudParentCid == p
            }
        }
    }

    companion object {
        val EMPTY = ShelfOverlayIndex(emptyList())
    }
}

/** 排序规格：复用既有 ShelfSort（最近阅读/添加时间/文件名称/进度）+ 方向。 */
data class ShelfSortSpec(val key: ShelfSort, val descending: Boolean)

fun sortShelfFolders(list: List<ShelfTreeFolder>, spec: ShelfSortSpec): List<ShelfTreeFolder> {
    val nameCmp = Comparator<ShelfTreeFolder> { a, b -> a.name.compareToCaseInsensitiveNaturalOrder(b.name) }
    val primary: Comparator<ShelfTreeFolder> = when (spec.key) {
        ShelfSort.LAST_READ -> Comparator { a, b ->
            if (spec.descending) b.lastReadAt.compareTo(a.lastReadAt) else a.lastReadAt.compareTo(b.lastReadAt)
        }
        ShelfSort.ADDED -> Comparator { a, b ->
            if (spec.descending) b.addedAt.compareTo(a.addedAt) else a.addedAt.compareTo(b.addedAt)
        }
        ShelfSort.NAME -> Comparator { a, b ->
            if (spec.descending) {
                b.name.compareToCaseInsensitiveNaturalOrder(a.name)
            } else {
                a.name.compareToCaseInsensitiveNaturalOrder(b.name)
            }
        }
        ShelfSort.PROGRESS -> Comparator { a, b ->
            val pa = if ((a.totalCount ?: 0) > 0) a.readCount.toFloat() / (a.totalCount ?: 1) else 0f
            val pb = if ((b.totalCount ?: 0) > 0) b.readCount.toFloat() / (b.totalCount ?: 1) else 0f
            if (spec.descending) pb.compareTo(pa) else pa.compareTo(pb)
        }
    }
    return list.sortedWith { a, b ->
        val c = primary.compare(a, b)
        if (c != 0) c else nameCmp.compare(a, b)
    }
}

fun sortShelfBooks(list: List<ShelfTreeBook>, spec: ShelfSortSpec): List<ShelfTreeBook> {
    val nameCmp = Comparator<ShelfTreeBook> { a, b -> a.name.compareToCaseInsensitiveNaturalOrder(b.name) }
    val primary: Comparator<ShelfTreeBook> = when (spec.key) {
        ShelfSort.LAST_READ -> Comparator { a, b ->
            if (spec.descending) b.readAt.compareTo(a.readAt) else a.readAt.compareTo(b.readAt)
        }
        ShelfSort.ADDED -> Comparator { a, b ->
            if (spec.descending) b.addedAt.compareTo(a.addedAt) else a.addedAt.compareTo(b.addedAt)
        }
        ShelfSort.NAME -> Comparator { a, b ->
            if (spec.descending) {
                b.name.compareToCaseInsensitiveNaturalOrder(a.name)
            } else {
                a.name.compareToCaseInsensitiveNaturalOrder(b.name)
            }
        }
        ShelfSort.PROGRESS -> Comparator { a, b ->
            val pa = if (a.totalPages > 0) (a.lastPageRead + 1).toFloat() / a.totalPages else 0f
            val pb = if (b.totalPages > 0) (b.lastPageRead + 1).toFloat() / b.totalPages else 0f
            if (spec.descending) pb.compareTo(pa) else pa.compareTo(pb)
        }
    }
    return list.sortedWith { a, b ->
        val c = primary.compare(a, b)
        if (c != 0) c else nameCmp.compare(a, b)
    }
}

fun shelfPageLabel(lastPageRead: Long, totalPages: Int): String? =
    if (totalPages > 0) "${lastPageRead + 1}/$totalPages 页"
    else if (lastPageRead > 0) "已读第 ${lastPageRead + 1} 页"
    else null

private const val FOLDER_COVER_LIMIT = 4
private const val FOLDER_COVER_MAX_DEPTH = 2

private val LOCAL_BOOK_EXTS = setOf(
    "zip", "cbz", "rar", "cbr", "7z", "cb7", "tar", "cbt", "epub", "pdf", "mobi", "azw3", "azw",
)

/**
 * 书架目录树数据层：统一四类来源的逐层目录适配 + 一层缓存 + 历史叠加 + 文件夹键计算。
 *
 * 读取口径：只列当前层（Depth-1 / 115 分页直读），绝不递归扫描；文件夹本数/封面只用
 * 已有历史与已访问过的目录缓存，不做任何预取或整本下载。
 */
object ShelfTreeRepository {

    suspend fun loadSources(): List<ShelfSourceInfo> = withContext(Dispatchers.IO) {
        val out = mutableListOf<ShelfSourceInfo>()
        // 1.9.23: 内置「本地根目录」来源可在书架首页移除（只影响来源卡片，不删文件/历史）。
        if (!ShelfPreferences.localRootRemoved.get()) {
            val fs = Injekt.get<LocalSourceFileSystem>()
            val base = runCatching { fs.getBaseDirectory() }.getOrNull()
            val baseReal = base?.let { runCatching { fs.realPathOf(it) }.getOrNull() }?.takeIf { it.isNotBlank() }
                ?: base?.uri?.path?.takeIf { it.isNotBlank() }
            val localTitle = base?.name?.takeIf { it.isNotBlank() && it != "0" } ?: "本地存储"
            out += ShelfSourceInfo(
                key = "local",
                kind = ShelfSourceKind.LOCAL,
                title = localTitle,
                subtitle = baseReal ?: if (base == null) "未选择本地目录" else "",
                rootLocator = baseReal.orEmpty().trimEnd('/'),
                connId = "local",
            )
        }
        // 1.9.16：用户添加到「全部来源」的本地任意路径。
        ShelfPreferences.localExtraPaths().forEach { (path, customTitle) ->
            val title = customTitle.ifBlank {
                runCatching { File(path).name }.getOrNull().orEmpty().ifBlank { path }
            }
            out += ShelfSourceInfo(
                key = localPathSourceKey(path),
                kind = ShelfSourceKind.LOCAL,
                title = title,
                subtitle = path,
                rootLocator = path.trimEnd('/'),
                connId = "local",
                extraLocalPath = path,
            )
        }
        WebDavConnectionStore.all().forEach { c ->
            val host = runCatching { java.net.URI(c.baseUrl).host }.getOrNull().orEmpty()
            val title = c.name.ifBlank { host.ifBlank { "WebDAV" } }
            out += ShelfSourceInfo(
                key = "webdav:${c.id}",
                kind = ShelfSourceKind.WEBDAV,
                title = title,
                subtitle = c.baseUrl,
                rootLocator = c.baseUrl.trimEnd('/'),
                connId = c.id,
            )
        }
        SmbConnectionStore.all().forEach { c ->
            out += ShelfSourceInfo(
                key = "smb:${c.id}",
                kind = ShelfSourceKind.SMB,
                title = c.displayName(),
                subtitle = c.location(),
                rootLocator = c.path.trim('/'),
                connId = c.id,
            )
        }
        Cloud115ConnectionStore.all().forEach { c ->
            out += ShelfSourceInfo(
                key = "115:${c.id}",
                kind = ShelfSourceKind.CLOUD115,
                title = c.displayName(),
                subtitle = "115 网盘",
                rootLocator = c.rootCid.ifBlank { "0" },
                connId = c.id,
                urlOwnerId = c.urlOwnerId(),
            )
        }
        out
    }

    suspend fun loadOverlay(context: Context): ShelfOverlayIndex = withContext(Dispatchers.IO) {
        val history = runCatching {
            Injekt.get<HistoryRepository>().getHistoryBySourceDetailed(LocalSource.ID).first()
        }.getOrDefault(emptyList())
        if (history.isEmpty()) return@withContext ShelfOverlayIndex.EMPTY
        val groups = history.groupBy { it.chapterUrl }
        ShelfPreferences.ensureAdded(groups.keys)
        val chapterRepo = Injekt.get<ChapterRepository>()
        val webDavConns = runCatching { WebDavConnectionStore.all() }.getOrDefault(emptyList())
        val smbConns = runCatching { SmbConnectionStore.all() }.getOrDefault(emptyList())
        val c115Conns = runCatching { Cloud115ConnectionStore.all() }.getOrDefault(emptyList())
        val entries = groups.mapNotNull { (url, recs) ->
            val rep = recs.maxByOrNull { it.readAt?.time ?: 0L } ?: return@mapNotNull null
            val isLocal = !url.startsWith("webdav:") && !url.startsWith("smb://") && !url.startsWith("115://")
            val file = if (isLocal) resolveLocalFile(url) else null
            val pages = if (isLocal) {
                file?.let { countChapterPages(context, url, it) }?.takeIf { it > 0 }
                    ?: ChapterPageCountMemo.get(url).takeIf { it > 0 }
                    ?: chapterRepo.getChapterById(rep.chapterId)?.totalPages?.takeIf { it > 0 }
                    ?: 0
            } else {
                ChapterPageCountMemo.get(url).takeIf { it > 0 }
                    ?: chapterRepo.getChapterById(rep.chapterId)?.totalPages?.takeIf { it > 0 }
                    ?: 0
            }
            val readAt = rep.readAt?.time ?: 0L
            val added = ShelfPreferences.addedAt(url).takeIf { it > 0 } ?: rep.dateUpload
            val finished = ShelfPreferences.isFinished(url) || (pages > 0 && rep.lastPageRead + 1 >= pages)
            val ov = ShelfBookOverlay(
                chapterUrl = url,
                rep = rep,
                all = recs.sortedByDescending { it.readAt?.time ?: 0L },
                totalPages = pages,
                readAt = readAt,
                addedAt = added,
                finished = finished,
            )
            var sourceKey = "local"
            var fullUrl: String? = null
            var smbRel: String? = null
            var cloudParent: String? = null
            when {
                url.startsWith("webdav:") -> {
                    val conn = runCatching { WebDavConnectionStore.matchIn(webDavConns, url) }.getOrNull()
                    sourceKey = "webdav:${conn?.id.orEmpty()}"
                    fullUrl = runCatching { WebDavConnectionStore.extractFullUrl(url) }.getOrNull()
                }
                url.startsWith(SmbConnectionStore.CONN_URL_PREFIX) -> {
                    val conn = runCatching { SmbConnectionStore.matchIn(smbConns, url) }.getOrNull()
                    sourceKey = "smb:${conn?.id ?: SmbConnectionStore.extractConnId(url)}"
                    smbRel = SmbConnectionStore.extractRelPath(url)
                }
                url.startsWith(Cloud115ConnectionStore.CONN_URL_PREFIX) -> {
                    val parsed = runCatching { Cloud115ConnectionStore.parseChapterUrl(url) }.getOrNull()
                    val conn = runCatching { Cloud115ConnectionStore.matchIn(c115Conns, url) }.getOrNull()
                    sourceKey = "115:${conn?.id.orEmpty()}"
                    cloudParent = parsed?.parentCid
                }
            }
            ShelfOverlayEntry(ov, sourceKey, fullUrl, smbRel, cloudParent)
        }
        ShelfOverlayIndex(entries)
    }

    /**
     * 仅从缓存解析（不触网、不触发生成封面）；无缓存返回 null。
     * 1.9.19：封面生成只发生在 [refreshDirectory] 的当前目录解析里，这里恒只读缓存。
     */
    fun peekCachedDirectory(
        context: Context,
        source: ShelfSourceInfo,
        locator: String,
        overlay: ShelfOverlayIndex,
        spec: ShelfSortSpec,
    ): ShelfDirContent? {
        val raw = ShelfTreeCache.peek(context, ShelfTreeCache.key(source.key, locator)) ?: return null
        return runCatching {
            resolveDirectory(context, source, locator, raw, overlay, spec, allowCoverGenerate = false)
        }.getOrNull()
    }

    /** 用已有原始条目重新解析（封面刷新等场景，不触网、不触发生成）。 */
    fun resolveCachedEntries(
        context: Context,
        source: ShelfSourceInfo,
        locator: String,
        raw: List<ShelfRawEntry>,
        overlay: ShelfOverlayIndex,
        spec: ShelfSortSpec,
    ): ShelfDirContent = resolveDirectory(context, source, locator, raw, overlay, spec, allowCoverGenerate = false)

    /**
     * 从来源列当前层并写缓存，然后叠加历史与已有封面缓存。失败抛异常。
     *
     * [allowCoverGenerate]（1.9.19）：只有**用户当前正在看的这一层目录**才允许触发封面后台生成；
     * 目录预取、缓存重解析、来源页统计一律传 false（只读已有缓存），否则一进 app 就会把所有
     * WebDAV 来源/多级子目录的封面全排进后台队列。
     */
    suspend fun refreshDirectory(
        context: Context,
        source: ShelfSourceInfo,
        locator: String,
        overlay: ShelfOverlayIndex,
        spec: ShelfSortSpec,
        allowCoverGenerate: Boolean = true,
    ): ShelfDirContent {
        val raw = listRawEntries(source, locator)
        ShelfTreeCache.put(context, ShelfTreeCache.key(source.key, locator), raw)
        return withContext(Dispatchers.Default) {
            resolveDirectory(context, source, locator, raw, overlay, spec, allowCoverGenerate)
        }
    }

    /** 来源根卡片等场景：只用历史与已访问过的目录缓存算文件夹封面拼贴，不新读目录、不触发生成。 */
    fun peekFolderCovers(
        context: Context,
        source: ShelfSourceInfo,
        locator: String,
        overlay: ShelfOverlayIndex,
        spec: ShelfSortSpec,
    ): List<Any> = folderCoverModels(context, source, locator, overlay, spec, 0, generateFolderCover = false)

    private suspend fun listRawEntries(source: ShelfSourceInfo, locator: String): List<ShelfRawEntry> =
        withContext(Dispatchers.IO) {
            when (source.kind) {
                ShelfSourceKind.LOCAL -> listLocal(source, locator)
                ShelfSourceKind.WEBDAV -> {
                    val conn = WebDavConnectionStore.all().firstOrNull { it.id == source.connId }
                        ?: error("WebDAV 连接不存在")
                    val dirUrl = locator.ifBlank { conn.baseUrl }
                    WebDavPropfind.list(conn, dirUrl).map { e ->
                        ShelfRawEntry(
                            name = e.name,
                            isDir = e.isDir,
                            locator = e.url,
                            size = e.size,
                            mtime = e.lastModified,
                            isArchive = e.isArchive,
                            isImage = e.isImage,
                        )
                    }
                }
                ShelfSourceKind.SMB -> {
                    val conn = SmbConnectionStore.all().firstOrNull { it.id == source.connId }
                        ?: error("SMB 连接不存在")
                    val password = WebDavCredentialCrypto.decryptStored(conn.passEnc)
                    SmbBrowse.list(conn, password, locator).map { e ->
                        ShelfRawEntry(
                            name = e.name,
                            isDir = e.isDir,
                            locator = e.path,
                            size = e.size,
                            mtime = e.lastModified,
                            isArchive = e.isArchive,
                            isImage = e.isImage,
                        )
                    }
                }
                ShelfSourceKind.CLOUD115 -> {
                    val conn = Cloud115ConnectionStore.all().firstOrNull { it.id == source.connId }
                        ?: error("115 连接不存在")
                    Cloud115Api.listBlocking(conn.id, locator.ifBlank { conn.rootCid }).entries.map { e ->
                        ShelfRawEntry(
                            name = e.name,
                            isDir = e.isDir,
                            locator = if (e.isDir) e.fid else e.pickCode,
                            size = e.size,
                            mtime = e.lastModified,
                            isArchive = e.isArchive,
                            isImage = false,
                            parentCid = e.parentCid.ifBlank { locator },
                            sha1 = e.sha1,
                        )
                    }
                }
            }
        }

    private fun listLocal(source: ShelfSourceInfo, locator: String): List<ShelfRawEntry> {
        val fs = Injekt.get<LocalSourceFileSystem>()
        val base = if (locator.isBlank() || (source.extraLocalPath.isBlank() && locator == source.rootLocator)) {
            fs.getBaseDirectory() ?: error("未设置本地目录")
        } else {
            null
        }
        val dir = base ?: (
            fs.resolveUnderBase(locator)
                ?: runCatching {
                    File(locator).takeIf { it.isDirectory }?.let { UniFile.fromFile(it) }
                }.getOrNull()
                ?: error("目录不可访问")
            )
        val rootPath = source.rootLocator.ifBlank {
            base?.let { runCatching { fs.realPathOf(it) }.getOrNull() }.orEmpty()
        }
        val out = mutableListOf<ShelfRawEntry>()
        dir.listFiles()?.forEach { f ->
            val name = f.name ?: return@forEach
            if (name.startsWith(".")) return@forEach
            val isDir = f.isDirectory
            val abs = runCatching { fs.realPathOf(f) }.getOrNull() ?: run {
                val parent = locator.ifBlank { rootPath }
                if (parent.isBlank()) return@forEach
                if (parent.endsWith("/")) parent + name else "$parent/$name"
            }
            val ext = name.substringAfterLast('.', "").lowercase()
            val isBook = !isDir && ext in LOCAL_BOOK_EXTS
            val isImage = !isDir && ImageUtil.isImage(name)
            val size = if (isDir) 0L else runCatching { f.length() ?: 0L }.getOrDefault(0L)
            val mtime = runCatching { f.lastModified() ?: 0L }.getOrDefault(0L)
            out += ShelfRawEntry(
                name = name,
                isDir = isDir,
                locator = abs,
                size = size,
                mtime = mtime,
                isArchive = isBook,
                isImage = isImage,
            )
        }
        return out
    }

    private fun resolveDirectory(
        context: Context,
        source: ShelfSourceInfo,
        locator: String,
        raw: List<ShelfRawEntry>,
        overlay: ShelfOverlayIndex,
        spec: ShelfSortSpec,
        allowCoverGenerate: Boolean,
    ): ShelfDirContent {
        val parentName = dirDisplayName(source, locator)
        val folders = raw.filter { it.isDir }.map { e ->
            baseTreeFolder(context, source, e, overlay).copy(
                // 只有当前正在看的这一层目录的直接子文件夹才允许生成自己的目录封面；
                // 拼贴里的递归子文件夹只读缓存。
                coverModels = folderCoverModels(
                    context, source, e.locator, overlay, spec, 0,
                    generateFolderCover = allowCoverGenerate,
                ),
            )
        }
        val books = mutableListOf<ShelfTreeBook>()
        raw.asSequence().filter { !it.isDir && it.isArchive }.forEach { e ->
            val book = buildTreeBook(context, source, locator, e, overlay, parentName, allowCoverGenerate) ?: return@forEach
            if (!ShelfPreferences.isHidden(book.chapterUrl)) books += book
        }
        if (source.kind != ShelfSourceKind.CLOUD115) {
            val images = raw.filter { !it.isDir && it.isImage }
            if (images.isNotEmpty()) {
                val bundle = buildImageBundle(context, source, locator, images, overlay, parentName, allowCoverGenerate)
                if (bundle != null && !ShelfPreferences.isHidden(bundle.chapterUrl)) books += bundle
            }
        }
        return ShelfDirContent(folders = folders, books = books)
    }

    private fun baseTreeFolder(
        context: Context,
        source: ShelfSourceInfo,
        e: ShelfRawEntry,
        overlay: ShelfOverlayIndex,
    ): ShelfTreeFolder {
        val stats = overlay.folderStats(source, e.locator)
        val childKey = ShelfTreeCache.key(source.key, e.locator)
        val cachedKids = ShelfTreeCache.peek(context, childKey)
        val total = cachedKids?.let { countReadableBooks(it) }
        val foldersInside = cachedKids?.count { it.isDir }
        val childAdded = cachedKids?.maxOfOrNull { child ->
            entryAddedAt(source, e.locator, child)
        } ?: 0L
        val latest = stats.latest
        return ShelfTreeFolder(
            sourceKey = source.key,
            locator = e.locator,
            name = e.name,
            coverModels = emptyList(),
            readCount = stats.readCount,
            totalCount = total,
            folderCount = foldersInside,
            lastReadAt = stats.lastReadAt,
            addedAt = maxOf(e.mtime, childAdded),
            latestBookName = latest?.rep?.chapterName?.takeIf { it.isNotBlank() },
            latestPageLabel = latest?.let { shelfPageLabel(it.rep.lastPageRead, it.totalPages) },
        )
    }

    /**
     * 1.9.15：文件夹封面拼贴（最多 4 张；只读历史叠加与已访问过的目录缓存，不新读目录/不下载封面）。
     * 1) 子树最近阅读过的书封面（按 readAt 倒序，最多 4 张）；
     * 2) 不足 4 张时，按当前排序取已缓存子项里靠前的子文件夹主封面补齐（子文件夹不足 4 个时有几个显示几个）；
     * 3) 纯书目录：有在读书时显示其封面；没有在读书时默认排序第一本书的封面。
     */
    private fun folderCoverModels(
        context: Context,
        source: ShelfSourceInfo,
        locator: String,
        overlay: ShelfOverlayIndex,
        spec: ShelfSortSpec,
        depth: Int,
        generateFolderCover: Boolean = false,
    ): List<Any> {
        val covers = mutableListOf<Any>()
        fun add(model: Any?) {
            if (model == null || covers.size >= FOLDER_COVER_LIMIT) return
            if (covers.none { it == model }) covers += model
        }

        // 1) 最近阅读过的书封面（子树历史叠加，只读已有缓存）。
        val recent = overlay.recentOverlaysInFolder(source, locator, FOLDER_COVER_LIMIT)
        recent.forEach { ov ->
            if (covers.size < FOLDER_COVER_LIMIT) add(coverModelForOverlay(context, ov))
        }
        if (covers.size >= FOLDER_COVER_LIMIT) return covers
        if (depth > FOLDER_COVER_MAX_DEPTH) return covers

        // 2) 仅用已访问过的目录缓存补足（未访问过的子目录保持不预取）。
        val raw = ShelfTreeCache.peek(context, ShelfTreeCache.key(source.key, locator)) ?: run {
            // 1.9.19：只有当前浏览层的直接子文件夹（generateFolderCover=true）才会触发生成
            // 自己的目录封面（首个归档/散图首图）；递归子目录/来源卡片页只读已有缓存。
            add(webDavFolderCover(context, source, locator, generateFolderCover))
            return covers
        }
        val dirEntries = raw.filter { it.isDir }
        val bookEntries = raw.filter { !it.isDir && it.isArchive }
        val imageEntries = if (source.kind == ShelfSourceKind.CLOUD115) {
            emptyList()
        } else {
            raw.filter { !it.isDir && it.isImage }
        }

        if (dirEntries.isNotEmpty()) {
            val orderedFolders = sortShelfFolders(
                dirEntries.map { baseTreeFolder(context, source, it, overlay) },
                spec,
            )
            for (folder in orderedFolders) {
                if (covers.size >= FOLDER_COVER_LIMIT) break
                // 递归子文件夹只读缓存，不触发生成。
                val sub = folderCoverModels(context, source, folder.locator, overlay, spec, depth + 1, false)
                add(sub.firstOrNull())
            }
            if (covers.isEmpty()) {
                // 子文件夹都还没有封面缓存时，回退到本层排序第一本有封面的书（只读缓存），避免只剩文件夹图标。
                add(firstSortedBookCover(context, source, locator, bookEntries, imageEntries, overlay, spec))
            }
            if (covers.isEmpty()) {
                add(webDavFolderCover(context, source, locator, generateFolderCover))
            }
            return covers
        }

        // 3) 纯书目录：有在读书时用其封面（不足 4 张也不拿未读书硬凑）；没有在读书时默认第一本书封面（只读缓存）。
        if (recent.isEmpty() || covers.isEmpty()) {
            add(firstSortedBookCover(context, source, locator, bookEntries, imageEntries, overlay, spec))
        }
        if (covers.isEmpty()) {
            add(webDavFolderCover(context, source, locator, generateFolderCover))
        }
        return covers
    }

    /**
     * WebDAV 文件夹自身封面（目录章节 URL 以尾斜杠标识）。
     * [generate]=true 时走展示入口（缓存缺失则后台生成首本归档/散图首图）；false 只读缓存。
     */
    private fun webDavFolderCover(
        context: Context,
        source: ShelfSourceInfo,
        locator: String,
        generate: Boolean,
    ): Any? {
        if (source.kind != ShelfSourceKind.WEBDAV) return null
        val dirUrl = locator.trimEnd('/') + "/"
        val chapterUrl = WebDavConnectionStore.toChapterUrl(source.connId, dirUrl)
        return remoteCoverDisplay(context, chapterUrl, generate)
    }

    private fun firstSortedBookCover(
        context: Context,
        source: ShelfSourceInfo,
        locator: String,
        bookEntries: List<ShelfRawEntry>,
        imageEntries: List<ShelfRawEntry>,
        overlay: ShelfOverlayIndex,
        spec: ShelfSortSpec,
    ): Any? {
        val dirName = dirDisplayName(source, locator)
        val books = mutableListOf<ShelfTreeBook>()
        bookEntries.forEach { e ->
            // 只读缓存：拼贴/文件夹封面回落不触发生成。
            buildTreeBook(context, source, locator, e, overlay, dirName, generateCover = false)?.let { b ->
                if (!ShelfPreferences.isHidden(b.chapterUrl)) books += b
            }
        }
        if (imageEntries.isNotEmpty()) {
            buildImageBundle(context, source, locator, imageEntries, overlay, dirName, generateCover = false)?.let { b ->
                if (!ShelfPreferences.isHidden(b.chapterUrl)) books += b
            }
        }
        if (books.isEmpty()) return null
        return sortShelfBooks(books, spec).firstOrNull { it.coverModel != null }?.coverModel
    }

    private fun buildTreeBook(
        context: Context,
        source: ShelfSourceInfo,
        parentLocator: String,
        e: ShelfRawEntry,
        overlay: ShelfOverlayIndex,
        parentName: String,
        generateCover: Boolean,
    ): ShelfTreeBook? {
        val url: String = when (source.kind) {
            ShelfSourceKind.LOCAL -> e.locator
            ShelfSourceKind.WEBDAV -> WebDavConnectionStore.toChapterUrl(source.connId, e.locator)
            ShelfSourceKind.SMB -> SmbConnectionStore.toChapterUrl(source.connId, e.locator)
            ShelfSourceKind.CLOUD115 -> Cloud115ConnectionStore.toChapterUrl(
                ownerId = source.urlOwnerId,
                parentCid = e.parentCid.ifBlank { parentLocator },
                pickCode = e.locator,
                fileName = e.name,
            )
        }
        if (url.isBlank()) return null
        val ov = overlay.overlayFor(url)
        val localFile = if (source.kind == ShelfSourceKind.LOCAL) resolveLocalFile(url) else null
        val available = if (source.kind == ShelfSourceKind.LOCAL) localFile?.exists() == true else true
        val mtime = e.mtime
        val cover: Any? = when {
            localFile != null -> LocalCoverData(
                localFile,
                runCatching { localFile.lastModified() ?: mtime }.getOrDefault(mtime),
            )
            // 1.9.19：历史叠加只读缓存；只有当前正在看的目录条目才允许触发生成（generateCover）。
            ov != null -> coverModelForOverlay(context, ov)
                ?: if (generateCover) remoteCoverDisplay(context, url, true) else null
            else -> remoteCoverDisplay(context, url, generateCover)
        }
        val addedAt = ShelfPreferences.addedAt(url).takeIf { it > 0 } ?: mtime
        val cloudEntry = if (source.kind == ShelfSourceKind.CLOUD115) {
            Cloud115Entry(
                name = e.name,
                isDir = false,
                fid = "",
                parentCid = e.parentCid.ifBlank { parentLocator },
                pickCode = e.locator,
                size = e.size,
                lastModified = mtime,
                sha1 = e.sha1,
            )
        } else {
            null
        }
        return ShelfTreeBook(
            sourceKey = source.key,
            chapterUrl = url,
            name = e.name,
            size = e.size,
            mtime = mtime,
            addedAt = addedAt,
            openLocator = e.locator,
            history = ov?.rep,
            allHistory = ov?.all ?: emptyList(),
            totalPages = ov?.totalPages ?: 0,
            lastPageRead = (ov?.rep?.lastPageRead ?: 0L).toInt(),
            readAt = ov?.readAt ?: 0L,
            mangaTitle = parentName,
            group = ShelfPreferences.groupFor(url),
            finished = ov?.finished ?: false,
            available = available,
            coverModel = cover,
            parentName = parentName,
            cloudEntry = cloudEntry,
        )
    }

    private fun buildImageBundle(
        context: Context,
        source: ShelfSourceInfo,
        locator: String,
        images: List<ShelfRawEntry>,
        overlay: ShelfOverlayIndex,
        parentName: String,
        generateCover: Boolean,
    ): ShelfTreeBook? {
        if (source.kind == ShelfSourceKind.CLOUD115) return null
        val dirLocator = when (source.kind) {
            ShelfSourceKind.LOCAL -> locator.ifBlank { source.rootLocator }
            ShelfSourceKind.WEBDAV -> locator.trimEnd('/') + "/"
            ShelfSourceKind.SMB -> locator.trim('/')
            ShelfSourceKind.CLOUD115 -> return null
        }
        val chapterUrl: String = when (source.kind) {
            ShelfSourceKind.LOCAL -> dirLocator
            ShelfSourceKind.WEBDAV -> WebDavConnectionStore.toChapterUrl(source.connId, dirLocator)
            ShelfSourceKind.SMB -> SmbConnectionStore.toChapterUrl(source.connId, dirLocator) + "/"
            ShelfSourceKind.CLOUD115 -> return null
        }
        if (chapterUrl.isBlank()) return null
        val sorted = images.sortedWith { a, b -> a.name.compareToCaseInsensitiveNaturalOrder(b.name) }
        val first = sorted.first()
        val ov = overlay.overlayFor(chapterUrl)
        val mtime = images.maxOfOrNull { it.mtime } ?: 0L
        val localDir = if (source.kind == ShelfSourceKind.LOCAL) resolveLocalFile(chapterUrl) else null
        val cover: Any? = when {
            localDir != null -> LocalCoverData(
                localDir,
                runCatching { localDir.lastModified() ?: mtime }.getOrDefault(mtime),
            )
            ov != null -> coverModelForOverlay(context, ov)
                ?: if (generateCover) remoteCoverDisplay(context, chapterUrl, true) else null
            // 1.9.19：只读缓存；仅当前目录（generateCover=true）才触发生成。
            else -> remoteCoverDisplay(context, chapterUrl, generateCover)
        }
        val name = "散图 · ${images.size} 张"
        val addedAt = ShelfPreferences.addedAt(chapterUrl).takeIf { it > 0 } ?: mtime
        return ShelfTreeBook(
            sourceKey = source.key,
            chapterUrl = chapterUrl,
            name = name,
            size = images.sumOf { it.size },
            mtime = mtime,
            addedAt = addedAt,
            isImageBundle = true,
            imageCount = images.size,
            openLocator = first.locator,
            history = ov?.rep,
            allHistory = ov?.all ?: emptyList(),
            totalPages = ov?.totalPages ?: 0,
            lastPageRead = (ov?.rep?.lastPageRead ?: 0L).toInt(),
            readAt = ov?.readAt ?: 0L,
            mangaTitle = parentName,
            group = ShelfPreferences.groupFor(chapterUrl),
            finished = ov?.finished ?: false,
            available = if (source.kind == ShelfSourceKind.LOCAL) localDir?.exists() == true else true,
            coverModel = cover,
            parentName = parentName,
        )
    }

    private fun entryAddedAt(source: ShelfSourceInfo, parentLocator: String, e: ShelfRawEntry): Long {
        if (e.isDir) return e.mtime
        val url = when (source.kind) {
            ShelfSourceKind.LOCAL -> e.locator
            ShelfSourceKind.WEBDAV -> WebDavConnectionStore.toChapterUrl(source.connId, e.locator)
            ShelfSourceKind.SMB -> SmbConnectionStore.toChapterUrl(source.connId, e.locator)
            ShelfSourceKind.CLOUD115 -> if (e.isArchive) {
                Cloud115ConnectionStore.toChapterUrl(
                    source.urlOwnerId,
                    e.parentCid.ifBlank { parentLocator },
                    e.locator,
                    e.name,
                )
            } else {
                return e.mtime
            }
        }
        return if (e.isArchive) {
            ShelfPreferences.addedAt(url).takeIf { it > 0 } ?: e.mtime
        } else {
            e.mtime
        }
    }

    private fun countReadableBooks(entries: List<ShelfRawEntry>): Int {
        var n = entries.count { !it.isDir && it.isArchive }
        if (entries.any { !it.isDir && it.isImage }) n += 1
        return n
    }

    /** 历史叠加条的封面：只读已有缓存，不触发生成；本地用 LocalCoverData。 */
    private fun coverModelForOverlay(context: Context, ov: ShelfBookOverlay): Any? {
        val url = ov.chapterUrl
        return when {
            url.startsWith("webdav:") ->
                remoteCoverDisplay(context, url, false)
                    ?: ov.rep.thumbnailUrl?.takeIf { it.isNotBlank() }
            url.startsWith("smb://") ->
                remoteCoverDisplay(context, url, false)
                    ?: ov.rep.thumbnailUrl?.takeIf { it.isNotBlank() }
            url.startsWith("115://") ->
                app.mihonsy.komga.data.cloud115.Cloud115CoverCache.coverCachedOnly(context, url)
                    ?: ov.rep.thumbnailUrl?.takeIf { it.isNotBlank() }
            else -> {
                val file = resolveLocalFile(url)
                if (file != null) {
                    val mtime = runCatching { file.lastModified() ?: 0L }.getOrDefault(0L)
                    LocalCoverData(file, mtime)
                } else {
                    ov.rep.thumbnailUrl?.takeIf { it.isNotBlank() }
                }
            }
        }
    }

    /**
     * 1.9.19：远程封面的统一入口，按 [generate] 严格区分「读缓存」与「允许后台生成」：
     * - generate=false（来源卡片页、文件夹拼贴递归、历史叠加、缓存重解析、目录预取）：
     *   只读已有封面文件，**绝不发请求**。这是「一进 app 就把所有 WebDAV 来源封面全加载」的根治点。
     * - generate=true（仅用户当前正在看的这一层目录的条目）：WebDAV 走
     *   [WebDavCoverCache.coverForDisplay] 的限流队列生成；SMB 在开关打开时 generateAsync；
     *   115 维持只读缓存（取链配额敏感）。生成完成后 UI 侧 collect coverTick 重解析当前层。
     */
    private fun remoteCoverDisplay(context: Context, url: String, generate: Boolean): Any? = when {
        url.startsWith("webdav:") -> {
            if (generate) {
                val enabled = runCatching {
                    Injekt.get<StoragePreferences>().webdavBrowseShowCover.get()
                }.getOrDefault(false)
                app.mihonsy.komga.data.webdav.WebDavCoverCache.coverForDisplay(context, url, enabled)
            } else {
                app.mihonsy.komga.data.webdav.WebDavCoverCache.coverCachedOnly(context, url)
            }
        }
        url.startsWith("smb://") -> {
            val existing = app.mihonsy.komga.data.smb.SmbCoverCache.existingCoverFile(context, url)
            if (existing == null && generate) {
                val enabled = runCatching {
                    Injekt.get<StoragePreferences>().smbBrowseShowCover.get()
                }.getOrDefault(false)
                if (enabled) runCatching { app.mihonsy.komga.data.smb.SmbCoverCache.generateAsync(context, url) }
            }
            existing
        }
        url.startsWith("115://") -> app.mihonsy.komga.data.cloud115.Cloud115CoverCache.coverCachedOnly(context, url)
        else -> null
    }

    private fun dirDisplayName(source: ShelfSourceInfo, locator: String): String = when (source.kind) {
        ShelfSourceKind.LOCAL -> locator.trimEnd('/').substringAfterLast('/').ifBlank { source.title }
        ShelfSourceKind.WEBDAV -> {
            val raw = locator.trimEnd('/').substringAfterLast('/')
            runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw).ifBlank { source.title }
        }
        ShelfSourceKind.SMB -> locator.trim('/').substringAfterLast('/').ifBlank { source.title }
        ShelfSourceKind.CLOUD115 -> source.title
    }

    /** 本地额外路径来源的稳定 key（Base64 避免路径里的分隔符影响缓存键）。 */
    private fun localPathSourceKey(path: String): String {
        val encoded = android.util.Base64.encodeToString(
            path.toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
        )
        return "localpath:$encoded"
    }
}
