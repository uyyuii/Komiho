package app.mihonsy.komga.data

import app.cash.sqldelight.db.SqlDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * 书架真表存储层。
 *
 * 设计要点：
 * - 通过 SqlDriver 直接建表（CREATE TABLE IF NOT EXISTS），不依赖 SQLDelight 迁移版本号，
 *   老用户升级不会因迁移编号错位而丢表。
 * - shelves / shelf_books 是真正的多对多关系：一本书可同时属于多个书架。
 * - bookKey 沿用 Komiho 既有的事实键 chapters.url（本地绝对路径 / webdav: / smb:// / 115://）。
 * - 只存引用元数据，绝不复制、移动任何源文件。
 */
object ShelfStore {
    private val driver: SqlDriver by lazy { Injekt.get<SqlDriver>() }
    private val initMutex = Mutex()
    private var initialized = false

    /** 书架（对应悠长漫影 shelves 表） */
    data class Shelf(
        val id: Long,
        val name: String,
        val createdAt: Long,
        val description: String,
        val coverPath: String,
        val lockPassword: String,
        val lockHint: String,
        val lockBiometric: Boolean,
        val hidden: Boolean,
        val privacyStyle: String,
        val bookCount: Int,
    )

    private suspend fun ensureInit() = initMutex.withLock {
        if (initialized) return
        withContext(Dispatchers.IO) {
            driver.execute(
                null,
                """
                CREATE TABLE IF NOT EXISTS shelves(
                    _id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    description TEXT NOT NULL DEFAULT '',
                    cover_path TEXT NOT NULL DEFAULT '',
                    lock_password TEXT NOT NULL DEFAULT '',
                    lock_hint TEXT NOT NULL DEFAULT '',
                    lock_biometric INTEGER NOT NULL DEFAULT 0,
                    hidden INTEGER NOT NULL DEFAULT 0,
                    privacy_style TEXT NOT NULL DEFAULT 'normal'
                )
                """.trimIndent(),
                0,
            ).await()

            driver.execute(
                null,
                """
                CREATE TABLE IF NOT EXISTS shelf_books(
                    shelf_id INTEGER NOT NULL,
                    book_key TEXT NOT NULL,
                    added_at INTEGER NOT NULL,
                    PRIMARY KEY(shelf_id, book_key)
                )
                """.trimIndent(),
                0,
            ).await()

            driver.execute(
                null,
                "CREATE INDEX IF NOT EXISTS idx_shelf_books_book ON shelf_books(book_key)",
                0,
            ).await()

            driver.execute(
                null,
                """
                CREATE TABLE IF NOT EXISTS reading_logs(
                    book_key TEXT NOT NULL,
                    epoch_day INTEGER NOT NULL,
                    duration_ms INTEGER NOT NULL DEFAULT 0,
                    page_turns INTEGER NOT NULL DEFAULT 0,
                    sessions INTEGER NOT NULL DEFAULT 0,
                    max_session_ms INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY(book_key, epoch_day)
                )
                """.trimIndent(),
                0,
            ).await()

            // 把旧的 SimplePreferences 分组迁移为真正的书架（仅首次）。
            migrateLegacyGroups()
        }
        initialized = true
    }

    /** 把 ShelfPreferences 里的旧分组字符串升级成 shelves + shelf_books 记录。 */
    private suspend fun migrateLegacyGroups() {
        val groups = ShelfPreferences.groups()
        if (groups.isEmpty()) return
        val done = driver.executeQuery(
            null,
            "SELECT count(*) FROM shelves WHERE name = ?",
            { cursor -> app.cash.sqldelight.db.QueryResult.Value(cursor.getLong(0) ?: 0L) },
            1,
        ) { bindString(0, "__legacy_migrated__") }.await() > 0
        if (done) return

        val now = System.currentTimeMillis()
        groups.keys.filter { it.isNotBlank() }.distinct().forEach { name ->
            val id = createShelfInternal(name, now)
            groups.filter { it.value == name }.keys.forEach { key ->
                addMemberInternal(id, key, now)
            }
        }
        driver.execute(
            null,
            "INSERT INTO shelves(name, created_at, description) VALUES('__legacy_migrated__', ?, '')",
            1,
        ) { bindLong(0, now) }.await()
    }

    private suspend fun createShelfInternal(name: String, now: Long): Long =
        driver.executeQuery(
            null,
            "INSERT INTO shelves(name, created_at) VALUES(?, ?) RETURNING _id",
            { cursor -> app.cash.sqldelight.db.QueryResult.Value(cursor.getLong(0) ?: 0L) },
            2,
        ) {
            bindString(0, name)
            bindLong(1, now)
        }.await()

    private suspend fun addMemberInternal(shelfId: Long, bookKey: String, now: Long) {
        driver.execute(
            null,
            "INSERT OR IGNORE INTO shelf_books(shelf_id, book_key, added_at) VALUES(?, ?, ?)",
            3,
        ) {
            bindLong(0, shelfId)
            bindString(1, bookKey)
            bindLong(2, now)
        }.await()
    }

    suspend fun allShelves(): List<Shelf> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            driver.executeQuery(
                null,
                """
                SELECT s._id, s.name, s.created_at, s.description, s.cover_path,
                       s.lock_password, s.lock_hint, s.lock_biometric, s.hidden, s.privacy_style,
                       count(sb.book_key) AS book_count
                FROM shelves s
                LEFT JOIN shelf_books sb ON sb.shelf_id = s._id
                WHERE s.name != '__legacy_migrated__'
                GROUP BY s._id
                ORDER BY s.created_at DESC
                """.trimIndent(),
                { cursor -> app.cash.sqldelight.db.QueryResult.Value(readShelf(cursor)) },
                0,
            ).await()
        }
    }

    private fun readShelf(c: app.cash.sqldelight.db.SqlCursor) = Shelf(
        id = c.getLong(0) ?: 0L,
        name = c.getString(1) ?: "",
        createdAt = c.getLong(2) ?: 0L,
        description = c.getString(3) ?: "",
        coverPath = c.getString(4) ?: "",
        lockPassword = c.getString(5) ?: "",
        lockHint = c.getString(6) ?: "",
        lockBiometric = (c.getLong(7) ?: 0L) == 1L,
        hidden = (c.getLong(8) ?: 0L) == 1L,
        privacyStyle = c.getString(9) ?: "normal",
        bookCount = (c.getLong(10) ?: 0L).toInt(),
    )

    suspend fun memberKeys(shelfId: Long): List<String> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            driver.executeQuery(
                null,
                "SELECT book_key FROM shelf_books WHERE shelf_id = ? ORDER BY added_at DESC",
                { cursor -> app.cash.sqldelight.db.QueryResult.Value(cursor.getString(0) ?: "") },
                1,
            ) { bindLong(0, shelfId) }.await()
        }
    }

    /** 一次性取回所有书架成员，避免逐架查询。 */
    suspend fun allMembers(): Map<Long, List<String>> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val result = linkedMapOf<Long, MutableList<String>>()
            driver.executeQuery(
                null,
                "SELECT shelf_id, book_key FROM shelf_books ORDER BY added_at DESC",
                { cursor ->
                    val sid = cursor.getLong(0) ?: 0L
                    val key = cursor.getString(1) ?: ""
                    result.getOrPut(sid) { mutableListOf() }.add(key)
                    app.cash.sqldelight.db.QueryResult.Value(Unit)
                },
                0,
            ).await()
            result
        }
    }

    suspend fun shelvesOf(bookKey: String): List<Long> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            driver.executeQuery(
                null,
                "SELECT shelf_id FROM shelf_books WHERE book_key = ?",
                { cursor -> app.cash.sqldelight.db.QueryResult.Value(cursor.getLong(0) ?: 0L) },
                1,
            ) { bindString(0, bookKey) }.await()
        }
    }

    suspend fun createShelf(name: String): Long {
        ensureInit()
        return withContext(Dispatchers.IO) { createShelfInternal(name.trim(), System.currentTimeMillis()) }
    }

    suspend fun renameShelf(id: Long, name: String) {
        ensureInit()
        withContext(Dispatchers.IO) {
            driver.execute(null, "UPDATE shelves SET name = ? WHERE _id = ?", 2) {
                bindString(0, name.trim()); bindLong(1, id)
            }.await()
        }
    }

    suspend fun setDescription(id: Long, text: String) {
        ensureInit()
        withContext(Dispatchers.IO) {
            driver.execute(null, "UPDATE shelves SET description = ? WHERE _id = ?", 2) {
                bindString(0, text); bindLong(1, id)
            }.await()
        }
    }

    suspend fun setLock(id: Long, password: String, hint: String, biometric: Boolean) {
        ensureInit()
        withContext(Dispatchers.IO) {
            driver.execute(
                null,
                "UPDATE shelves SET lock_password = ?, lock_hint = ?, lock_biometric = ? WHERE _id = ?",
                4,
            ) {
                bindString(0, password)
                bindString(1, hint)
                bindLong(2, if (biometric) 1L else 0L)
                bindLong(3, id)
            }.await()
        }
    }

    suspend fun setHidden(id: Long, hidden: Boolean) {
        ensureInit()
        withContext(Dispatchers.IO) {
            driver.execute(null, "UPDATE shelves SET hidden = ? WHERE _id = ?", 2) {
                bindLong(0, if (hidden) 1L else 0L); bindLong(1, id)
            }.await()
        }
    }

    suspend fun setPrivacyStyle(id: Long, style: String) {
        ensureInit()
        withContext(Dispatchers.IO) {
            driver.execute(null, "UPDATE shelves SET privacy_style = ? WHERE _id = ?", 2) {
                bindString(0, style); bindLong(1, id)
            }.await()
        }
    }

    suspend fun deleteShelf(id: Long) {
        ensureInit()
        withContext(Dispatchers.IO) {
            driver.execute(null, "DELETE FROM shelf_books WHERE shelf_id = ?", 1) { bindLong(0, id) }.await()
            driver.execute(null, "DELETE FROM shelves WHERE _id = ?", 1) { bindLong(0, id) }.await()
        }
    }

    suspend fun addMember(shelfId: Long, bookKey: String) {
        ensureInit()
        withContext(Dispatchers.IO) { addMemberInternal(shelfId, bookKey, System.currentTimeMillis()) }
    }

    suspend fun removeMember(shelfId: Long, bookKey: String) {
        ensureInit()
        withContext(Dispatchers.IO) {
            driver.execute(null, "DELETE FROM shelf_books WHERE shelf_id = ? AND book_key = ?", 2) {
                bindLong(0, shelfId); bindString(1, bookKey)
            }.await()
        }
    }

    suspend fun toggleMember(shelfId: Long, bookKey: String): Boolean {
        val ids = shelvesOf(bookKey)
        return if (shelfId in ids) {
            removeMember(shelfId, bookKey)
            false
        } else {
            addMember(shelfId, bookKey)
            true
        }
    }

    /** 记录一次阅读会话，用于「今天 / 时段 / 单本」精细统计。 */
    suspend fun logReading(bookKey: String, durationMs: Long, pageTurns: Int) {
        if (durationMs <= 0L) return
        ensureInit()
        withContext(Dispatchers.IO) {
            val epochDay = System.currentTimeMillis() / (24L * 60 * 60 * 1000)
            driver.execute(
                null,
                """
                INSERT INTO reading_logs(book_key, epoch_day, duration_ms, page_turns, sessions, max_session_ms)
                VALUES(?, ?, ?, ?, 1, ?)
                ON CONFLICT(book_key, epoch_day) DO UPDATE SET
                    duration_ms = duration_ms + excluded.duration_ms,
                    page_turns = page_turns + excluded.page_turns,
                    sessions = sessions + 1,
                    max_session_ms = max(max_session_ms, excluded.max_session_ms)
                """.trimIndent(),
                5,
            ) {
                bindString(0, bookKey)
                bindLong(1, epochDay)
                bindLong(2, durationMs)
                bindLong(3, pageTurns.toLong())
                bindLong(4, durationMs)
            }.await()
        }
    }

    data class DayStat(val epochDay: Long, val durationMs: Long, val sessions: Int, val pageTurns: Int)

    suspend fun statsFor(bookKey: String?, days: Int): List<DayStat> {
        ensureInit()
        return withContext(Dispatchers.IO) {
            val today = System.currentTimeMillis() / (24L * 60 * 60 * 1000)
            val from = today - days + 1
            if (bookKey == null) {
                driver.executeQuery(
                    null,
                    """
                    SELECT epoch_day, sum(duration_ms), sum(sessions), sum(page_turns)
                    FROM reading_logs WHERE epoch_day >= ?
                    GROUP BY epoch_day ORDER BY epoch_day DESC
                    """.trimIndent(),
                    { cursor -> app.cash.sqldelight.db.QueryResult.Value(readDayStat(cursor)) },
                    1,
                ) { bindLong(0, from) }.await()
            } else {
                driver.executeQuery(
                    null,
                    """
                    SELECT epoch_day, sum(duration_ms), sum(sessions), sum(page_turns)
                    FROM reading_logs WHERE epoch_day >= ? AND book_key = ?
                    GROUP BY epoch_day ORDER BY epoch_day DESC
                    """.trimIndent(),
                    { cursor -> app.cash.sqldelight.db.QueryResult.Value(readDayStat(cursor)) },
                    2,
                ) {
                    bindLong(0, from)
                    bindString(1, bookKey)
                }.await()
            }
        }
    }

    private fun readDayStat(c: app.cash.sqldelight.db.SqlCursor) = DayStat(
        epochDay = c.getLong(0) ?: 0L,
        durationMs = c.getLong(1) ?: 0L,
        sessions = (c.getLong(2) ?: 0L).toInt(),
        pageTurns = (c.getLong(3) ?: 0L).toInt(),
    )
}
