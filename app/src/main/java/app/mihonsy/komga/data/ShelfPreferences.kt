package app.mihonsy.komga.data

import android.util.Base64
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** 新书架的筛选口径。全部为本地状态，不涉及在线漫画的“更新/追更”。 */
enum class ShelfFilter {
    ALL,
    UNFINISHED,
    FINISHED,
    RECENT_ADDED,
    FOLDER,
}

enum class ShelfSort {
    LAST_READ,
    ADDED,
    NAME,
    PROGRESS,
}

enum class ShelfViewMode {
    LIST,
    GRID,
}

/**
 * Komiho 新书架偏好。
 *
 * 只保存“引用元数据”：移出标记、读完标记、分组、加入时间、视图设置。
 * 绝不保存/复制任何漫画文件内容，也不改动阅读历史（历史由 HistoryRepository 管理）。
 */
object ShelfPreferences {

    private val prefs: PreferenceStore by lazy { Injekt.get() }
    private val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

    val filter = prefs.getEnum("shelf_filter", ShelfFilter.ALL)
    val sort = prefs.getEnum("shelf_sort", ShelfSort.LAST_READ)
    val viewMode = prefs.getEnum("shelf_view_mode", ShelfViewMode.LIST)

    // 1.9.14：来源目录树共用一套排序键 + 方向（默认最近阅读、降序），以及可选的限流预取开关。
    val treeSort = prefs.getEnum("shelf_tree_sort", ShelfSort.LAST_READ)
    val treeSortDesc = prefs.getBoolean("shelf_tree_sort_desc", true)
    val treePrefetch = prefs.getBoolean("shelf_tree_prefetch", false)

    /** 1.9.23：首页书架是否隐藏内置「本地根目录」来源卡片（只移除入口，不删文件与历史）。 */
    val localRootRemoved = prefs.getBoolean("shelf_local_root_removed", false)

    /** 网格列数（横向）；默认 3，可设 1–8。 */
    val gridColumns = prefs.getInt("shelf_grid_columns", 3)

    /** 网格一屏行数（纵向）；0 = 自动（沿用原固定高度）。 */
    val gridRows = prefs.getInt("shelf_grid_rows", 0)

    private val hiddenPref = prefs.getStringSet("shelf_hidden_refs", emptySet())
    private val finishedPref = prefs.getStringSet("shelf_finished_refs", emptySet())

    private val addedAtPref = prefs.getObjectFromString(
        key = "shelf_added_at",
        defaultValue = emptyMap<String, Long>(),
        serializer = { map -> map.entries.joinToString(";") { "${it.key}=${it.value}" } },
        deserializer = { raw ->
            raw.split(";").mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) return@mapNotNull null
                val ts = part.substring(i + 1).toLongOrNull() ?: return@mapNotNull null
                part.substring(0, i) to ts
            }.toMap()
        },
    )

    private val groupPref = prefs.getObjectFromString(
        key = "shelf_groups",
        defaultValue = emptyMap<String, String>(),
        serializer = { map -> map.entries.joinToString(";") { "${it.key}=${it.value}" } },
        deserializer = { raw ->
            raw.split(";").mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) return@mapNotNull null
                part.substring(0, i) to part.substring(i + 1)
            }.toMap()
        },
    )

    // 1.9.16：用户添加到「全部来源」的本地任意路径（path -> 显示名称，键值均 Base64 编码存储）。
    private val localExtraPathsPref = prefs.getObjectFromString(
        key = "shelf_local_extra_paths",
        defaultValue = emptyMap<String, String>(),
        serializer = { map ->
            map.entries.joinToString(";") { "${key(it.key)}=${key(it.value)}" }
        },
        deserializer = { raw ->
            raw.split(";").mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) return@mapNotNull null
                runCatching { decode(part.substring(0, i)) to decode(part.substring(i + 1)) }.getOrNull()
            }.toMap()
        },
    )

    private fun key(url: String): String =
        Base64.encodeToString(url.toByteArray(Charsets.UTF_8), flags)

    fun isHidden(url: String): Boolean = hiddenPref.get().contains(key(url))

    private fun decode(k: String): String =
        String(Base64.decode(k, flags), Charsets.UTF_8)

    fun hiddenUrls(): Set<String> = hiddenPref.get().map(::decode).toSet()

    fun hide(urls: Collection<String>) {
        if (urls.isEmpty()) return
        hiddenPref.set(hiddenPref.get() + urls.map(::key))
    }

    fun restore(url: String) {
        hiddenPref.set(hiddenPref.get() - key(url))
    }

    fun isFinished(url: String): Boolean = finishedPref.get().contains(key(url))

    fun setFinished(url: String, finished: Boolean) {
        val k = key(url)
        val next = if (finished) finishedPref.get() + k else finishedPref.get() - k
        finishedPref.set(next)
    }

    fun finishedUrls(): Set<String> = finishedPref.get().map(::decode).toSet()

    fun addedAt(url: String): Long = addedAtPref.get()[key(url)] ?: 0L

    /** 首次见到一条引用时记下加入时间；已有记录绝不覆盖。 */
    fun ensureAdded(urls: Collection<String>) {
        if (urls.isEmpty()) return
        val now = System.currentTimeMillis()
        val current = addedAtPref.get().toMutableMap()
        var changed = false
        urls.forEach {
            val k = key(it)
            if (!current.containsKey(k)) {
                current[k] = now
                changed = true
            }
        }
        if (changed) addedAtPref.set(current)
    }

    fun groupFor(url: String): String = groupPref.get()[key(url)].orEmpty()

    fun groups(): Map<String, String> = groupPref.get().mapKeys { decode(it.key) }

    fun setGroup(urls: Collection<String>, group: String) {
        if (urls.isEmpty()) return
        val next = groupPref.get().toMutableMap()
        urls.forEach { next[key(it)] = group }
        groupPref.set(next)
    }

    /** 已添加的本地路径来源：path -> 自定义名称（空串表示用目录名）。 */
    fun localExtraPaths(): List<Pair<String, String>> =
        localExtraPathsPref.get().entries
            .map { it.key to it.value }
            .sortedBy { it.first }

    fun addLocalExtraPath(path: String, title: String) {
        val p = path.trim()
        if (p.isEmpty()) return
        val next = localExtraPathsPref.get().toMutableMap()
        next[p] = title.trim()
        localExtraPathsPref.set(next)
    }

    fun updateLocalExtraPath(oldPath: String, newPath: String, title: String) {
        val next = localExtraPathsPref.get().toMutableMap()
        next.remove(oldPath)
        val p = newPath.trim()
        if (p.isNotEmpty()) next[p] = title.trim()
        localExtraPathsPref.set(next)
    }

    fun removeLocalExtraPath(path: String) {
        val next = localExtraPathsPref.get().toMutableMap()
        next.remove(path)
        localExtraPathsPref.set(next)
    }
}
