package app.mihonsy.komga.data

import app.mihonsy.komga.data.smb.SmbConnectionStore
import app.mihonsy.komga.data.smb.SmbSessionManager
import app.mihonsy.komga.data.webdav.WebDavConnectionStore
import app.mihonsy.komga.data.webdav.WebDavCredentialCrypto
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.core.common.archive.WebDavRandomAccessSource
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.EnumSet

/**
 * 1.9.24：书架目录树里可重命名 / 删除原文件的条目。
 *
 * [locator] 口径与目录列举一致：
 * - 本地：绝对路径；WebDAV：完整 http(s) URL；SMB：共享内相对路径；115：pickCode（暂不支持操作）。
 */
sealed class ShelfTreeTarget {
    abstract val sourceKey: String
    abstract val locator: String
    abstract val name: String
    abstract val isFolder: Boolean
    abstract val isImageBundle: Boolean

    data class Folder(
        override val sourceKey: String,
        override val locator: String,
        override val name: String,
    ) : ShelfTreeTarget() {
        override val isFolder: Boolean = true
        override val isImageBundle: Boolean = false
    }

    data class Book(
        override val sourceKey: String,
        override val locator: String,
        override val name: String,
        override val isImageBundle: Boolean = false,
    ) : ShelfTreeTarget() {
        override val isFolder: Boolean = false
    }
}

/**
 * 书架目录树对「原文件 / 原文件夹」的删除与重命名（直接作用于磁盘或远程来源，不可恢复）。
 *
 * 支持范围：
 * - 本地来源：File 重命名 / 删除（文件夹递归删除）；
 * - WebDAV：MOVE 重命名（Overwrite: F，同名拒绝）/ DELETE（文件夹由服务器递归删除）；
 * - SMB：DiskEntry.rename / rm / rmdir(recursive)；
 * - 115：尚未接入文件管理接口，调用会以 IOException 明确报错。
 *
 * 重命名 / 删除成功后由 UI 负责失效当前目录缓存并刷新列表。
 */
object ShelfTreeMutations {

    /** 校验新名称；合法返回 null，否则返回给用户看的错误文案。 */
    fun validateName(newNameRaw: String): String? {
        val n = newNameRaw.trim()
        return when {
            n.isEmpty() -> "名称不能为空"
            n == "." || n == ".." -> "名称不合法"
            n.contains('/') || n.contains('\\') -> "名称不能包含 / 或 \\"
            n.any { it.code < 0x20 } -> "名称包含不可见控制字符"
            else -> null
        }
    }

    /** 重命名单个文件 / 文件夹。失败抛异常（message 可直接展示）。 */
    suspend fun rename(source: ShelfSourceInfo, target: ShelfTreeTarget, newNameRaw: String) {
        val newName = newNameRaw.trim()
        validateName(newName)?.let { throw IOException(it) }
        if (newName == target.name) return
        withContext(Dispatchers.IO) {
            when (source.kind) {
                ShelfSourceKind.LOCAL -> renameLocal(source, target, newName)
                ShelfSourceKind.WEBDAV -> renameWebDav(source, target, newName)
                ShelfSourceKind.SMB -> renameSmb(source, target, newName)
                ShelfSourceKind.CLOUD115 -> throw IOException("115 来源暂不支持重命名原文件")
            }
        }
    }

    /**
     * 批量删除原文件 / 原文件夹。
     * @return 失败项说明列表（空 = 全部成功）；单条失败不影响其它条目继续删除。
     */
    suspend fun delete(source: ShelfSourceInfo, targets: List<ShelfTreeTarget>): List<String> =
        withContext(Dispatchers.IO) {
            val errors = mutableListOf<String>()
            for (t in targets) {
                try {
                    when (source.kind) {
                        ShelfSourceKind.LOCAL -> deleteLocal(source, t)
                        ShelfSourceKind.WEBDAV -> deleteWebDav(source, t)
                        ShelfSourceKind.SMB -> deleteSmb(source, t)
                        ShelfSourceKind.CLOUD115 -> throw IOException("115 来源暂不支持删除原文件")
                    }
                } catch (e: Exception) {
                    errors += "${t.name}：${e.message ?: "未知错误"}"
                }
            }
            errors
        }

    // ---------------- 本地 ----------------

    /** 防止误删 / 误改来源根目录（内置根或额外本地路径）。 */
    private fun guardLocalRoot(source: ShelfSourceInfo, file: File) {
        val raw = file.absolutePath.replace('\\', '/').trimEnd('/')
        val isDriveRoot = raw.length == 2 && raw[0].isLetter() && raw[1] == ':'
        if (raw.isEmpty() || raw == "/" || isDriveRoot) {
            throw IOException("不能操作磁盘根目录")
        }
        val root = source.rootLocator.replace('\\', '/').trimEnd('/')
        if (root.isNotEmpty() && raw.equals(root, ignoreCase = true)) {
            throw IOException("不能删除或重命名来源根目录")
        }
    }

    private fun renameLocal(source: ShelfSourceInfo, target: ShelfTreeTarget, newName: String) {
        val src = File(target.locator)
        if (!src.exists()) throw IOException("原文件不存在（可能已被移动或没有存储权限）")
        if (target.isFolder) guardLocalRoot(source, src)
        val parent = src.parentFile ?: throw IOException("无法访问所在目录")
        val dst = File(parent, newName)
        if (dst.exists()) throw IOException("同名文件或文件夹已存在")
        if (!src.renameTo(dst)) throw IOException("重命名失败（可能没有写入权限）")
    }

    private fun deleteLocal(source: ShelfSourceInfo, target: ShelfTreeTarget) {
        val f = File(target.locator)
        if (!f.exists()) return
        if (target.isFolder) {
            guardLocalRoot(source, f)
            if (!f.deleteRecursively()) throw IOException("删除失败（可能没有写入权限）")
        } else {
            if (!f.delete()) throw IOException("删除失败（可能没有写入权限）")
        }
    }

    // ---------------- WebDAV ----------------

    private fun webDavConn(source: ShelfSourceInfo): app.mihonsy.komga.data.webdav.WebDavConnection =
        WebDavConnectionStore.all().firstOrNull { it.id == source.connId }
            ?: throw IOException("WebDAV 连接不存在")

    private fun webDavAuth(conn: app.mihonsy.komga.data.webdav.WebDavConnection): String? {
        val pass = WebDavCredentialCrypto.decryptStored(conn.passEnc)
        return WebDavRandomAccessSource.basicAuth(conn.user, pass)
    }

    private fun webDavClient(conn: app.mihonsy.komga.data.webdav.WebDavConnection) =
        if (conn.insecureTls) {
            WebDavRandomAccessSource.insecureHttpClient()
        } else {
            WebDavRandomAccessSource.sharedHttpClient()
        }

    private fun deleteWebDav(source: ShelfSourceInfo, target: ShelfTreeTarget) {
        val conn = webDavConn(source)
        val url = WebDavRandomAccessSource.normalizeUrl(target.locator)
        WebDavRandomAccessSource.deleteFile(url, webDavAuth(conn), webDavClient(conn))
    }

    private fun renameWebDav(source: ShelfSourceInfo, target: ShelfTreeTarget, newName: String) {
        val conn = webDavConn(source)
        val srcUrl = WebDavRandomAccessSource.normalizeUrl(target.locator)
        val clean = srcUrl.trimEnd('/')
        val schemeEnd = clean.indexOf("://")
        val slash = clean.lastIndexOf('/')
        if (slash <= schemeEnd + 2) throw IOException("无法解析所在目录")
        val base = clean.substring(0, slash)
        val encoded = URLEncoder.encode(newName, "UTF-8").replace("+", "%20")
        val dest = "$base/$encoded" + if (target.isFolder) "/" else ""
        val builder = Request.Builder()
            .url(srcUrl)
            .header("Destination", dest)
            .header("Overwrite", "F")
            .method("MOVE", ByteArray(0).toRequestBody(null))
        webDavAuth(conn)?.let { builder.header("Authorization", it) }
        webDavClient(conn).newCall(builder.build()).execute().use { resp ->
            if (resp.code == 412) throw IOException("同名文件或文件夹已存在")
            if (resp.code == 409) throw IOException("目标路径不存在或无法写入")
            if (!resp.isSuccessful) throw IOException("WebDAV 重命名失败 HTTP ${resp.code}")
        }
    }

    // ---------------- SMB ----------------

    private fun smbConn(source: ShelfSourceInfo) =
        SmbConnectionStore.all().firstOrNull { it.id == source.connId }
            ?: throw IOException("SMB 连接不存在")

    private fun smbShareAndPath(conn: app.mihonsy.komga.data.smb.SmbConnection, locator: String): Pair<String, String> {
        val rel = locator.trim('/')
        val shareName = if (conn.share.isBlank()) rel.substringBefore('/') else conn.share
        val inShare = if (conn.share.isBlank()) rel.substringAfter('/', "") else rel
        return shareName to inShare
    }

    private fun deleteSmb(source: ShelfSourceInfo, target: ShelfTreeTarget) {
        val conn = smbConn(source)
        val password = WebDavCredentialCrypto.decryptStored(conn.passEnc)
        val (shareName, inShare) = smbShareAndPath(conn, target.locator)
        if (shareName.isBlank() || inShare.isBlank()) throw IOException("不能删除共享根目录")
        val smbPath = SmbSessionManager.toSmbPath(inShare)
        fun once() {
            val share = SmbSessionManager.share(conn, password, shareName)
            if (target.isFolder) {
                share.rmdir(smbPath, true)
            } else {
                share.rm(smbPath)
            }
        }
        try {
            once()
        } catch (e: Exception) {
            // 会话可能因 NAS 休眠/换网断开：作废后重试一次（与目录列举同口径）。
            SmbSessionManager.invalidate(conn)
            once()
        }
    }

    private fun renameSmb(source: ShelfSourceInfo, target: ShelfTreeTarget, newName: String) {
        val conn = smbConn(source)
        val password = WebDavCredentialCrypto.decryptStored(conn.passEnc)
        val (shareName, inShare) = smbShareAndPath(conn, target.locator)
        if (shareName.isBlank() || inShare.isBlank()) throw IOException("不能重命名共享根目录")
        val smbPath = SmbSessionManager.toSmbPath(inShare)
        fun once() {
            val share = SmbSessionManager.share(conn, password, shareName)
            share.open(
                smbPath,
                EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            ).use { entry ->
                // replaceIfExist = false：同名即失败，避免误覆盖已有文件。
                entry.rename(newName)
            }
        }
        try {
            once()
        } catch (e: Exception) {
            SmbSessionManager.invalidate(conn)
            once()
        }
    }
}
