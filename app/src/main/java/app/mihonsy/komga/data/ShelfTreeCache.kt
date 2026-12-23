package app.mihonsy.komga.data

import android.content.Context
import android.util.Base64
import java.io.File
import java.security.MessageDigest

/**
 * 1.9.14：书架来源目录树的一层原始条目（已从各来源目录列举接口归一化）。
 *
 * locator 的含义随来源而定：
 * - 本地：真实绝对路径；
 * - WebDAV：完整 http(s) URL；
 * - SMB：共享内相对路径；
 * - 115：目录为 fid，文件为 pickCode。
 */
data class ShelfRawEntry(
    val name: String,
    val isDir: Boolean,
    val locator: String,
    val size: Long = 0L,
    val mtime: Long = 0L,
    val isArchive: Boolean = false,
    val isImage: Boolean = false,
    val parentCid: String = "",
    val sha1: String = "",
)

/**
 * 书架目录缓存：内存 LRU + 磁盘快照（app filesDir/shelf_tree_cache）。
 *
 * - 只缓存「列目录结果」这一层元数据，不缓存也不预取任何封面/文件内容；
 * - 内存 30 分钟视为新鲜（命中直接返回）；磁盘快照 7 天内可用（先展示缓存再后台刷新）；
 * - 键 = sourceKey|locator，数据格式为逐行制表符分隔 + Base64 字符串字段。
 */
object ShelfTreeCache {
    private data class MemEntry(val at: Long, val entries: List<ShelfRawEntry>)

    private val mem = object : LinkedHashMap<String, MemEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MemEntry>): Boolean = size > 128
    }

    private const val MEM_TTL_MS = 30 * 60 * 1000L
    private const val DISK_TTL_MS = 7L * 24 * 60 * 60 * 1000L

    private fun flags(): Int = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

    fun key(sourceKey: String, locator: String): String = "$sourceKey|$locator"

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun enc(s: String): String = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), flags())

    private fun dec(s: String): String = runCatching { String(Base64.decode(s, flags()), Charsets.UTF_8) }.getOrDefault(s)

    private fun diskFile(context: Context, key: String): File {
        val dir = File(context.filesDir, "shelf_tree_cache")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, sha256(key) + ".txt")
    }

    /** 读缓存（不触发网络）；无缓存/过期/损坏返回 null。 */
    fun peek(context: Context, key: String): List<ShelfRawEntry>? {
        val now = System.currentTimeMillis()
        synchronized(mem) {
            val m = mem[key]
            if (m != null && now - m.at < MEM_TTL_MS) return m.entries
        }
        val f = runCatching { diskFile(context, key) }.getOrNull() ?: return null
        if (!f.isFile || f.length() == 0L) return null
        if (now - f.lastModified() > DISK_TTL_MS) return null
        val entries = runCatching { parse(f.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        // 内存新鲜度按磁盘写入时间算：从磁盘回填的旧快照不能被误当成刚刷新过的数据。
        synchronized(mem) { mem[key] = MemEntry(f.lastModified(), entries) }
        return entries
    }

    /** 缓存是否仍在内存 30 分钟新鲜期内（远程目录回退浏览时用来免一次重复列目录）。 */
    fun isFresh(context: Context, key: String): Boolean {
        val now = System.currentTimeMillis()
        synchronized(mem) {
            mem[key]?.let { if (now - it.at < MEM_TTL_MS) return true }
        }
        val f = runCatching { diskFile(context, key) }.getOrNull() ?: return false
        return f.isFile && now - f.lastModified() < MEM_TTL_MS
    }

    /** 写入缓存（内存 + 原子写盘）。 */
    fun put(context: Context, key: String, entries: List<ShelfRawEntry>) {
        val now = System.currentTimeMillis()
        synchronized(mem) { mem[key] = MemEntry(now, entries) }
        runCatching {
            val f = diskFile(context, key)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(encode(entries), Charsets.UTF_8)
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun invalidate(context: Context, key: String) {
        synchronized(mem) { mem.remove(key) }
        runCatching { diskFile(context, key).delete() }
    }

    private fun encode(entries: List<ShelfRawEntry>): String = entries.joinToString("\n") { e ->
        listOf(
            if (e.isDir) "1" else "0",
            if (e.isArchive) "1" else "0",
            if (e.isImage) "1" else "0",
            e.size.toString(),
            e.mtime.toString(),
            enc(e.name),
            enc(e.locator),
            enc(e.parentCid),
            enc(e.sha1),
        ).joinToString("\t")
    }

    private fun parse(text: String): List<ShelfRawEntry> = text.lineSequence().mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val p = line.split('\t')
        if (p.size < 9) return@mapNotNull null
        runCatching {
            ShelfRawEntry(
                name = dec(p[5]),
                isDir = p[0] == "1",
                locator = dec(p[6]),
                size = p[3].toLongOrNull() ?: 0L,
                mtime = p[4].toLongOrNull() ?: 0L,
                isArchive = p[1] == "1",
                isImage = p[2] == "1",
                parentCid = dec(p[7]),
                sha1 = dec(p[8]),
            )
        }.getOrNull()
    }.toList()
}
