package app.mihonsy.komga.data

import tachiyomi.core.common.preference.PreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Komiho 1.9.11：封面加载质量控制（借鉴默读的「封面尺寸 / JPEG 质量」思路）。
 *
 * 档位作用于**新生成的封面缩略图**：解码时按 maxPx 等比缩放，落盘按 jpegQuality 压缩。
 * 每档对应一个 cacheTag，写进各来源封面缓存的文件名前缀——切换档位后旧缓存自然不命中，
 * 重新生成即生效，无需用户手动清缓存。默认「中」档的 tag 为空串，存量缓存文件名保持不变，
 * 老用户升级后不会被强制重刷全部封面。
 *
 * 注意：只读缓存 / 显示逻辑不受影响；本档位只决定「生成封面时」的清晰度与体积。
 */
enum class CoverQuality(
    val label: String,
    val maxPx: Int,
    val jpegQuality: Int,
    val cacheTag: String,
) {
    LOW("低（省空间）", 320, 62, "q1"),
    MEDIUM("中（推荐）", 450, 80, ""),
    HIGH("高（更清晰）", 720, 92, "q3"),
}

object CoverQualityPrefs {
    const val KEY = "komiho_cover_quality"

    private val pref: PreferenceStore by lazy { Injekt.get() }

    fun current(): CoverQuality {
        val name = runCatching { pref.getString(KEY, CoverQuality.MEDIUM.name).get() }
            .getOrDefault(CoverQuality.MEDIUM.name)
        return runCatching { CoverQuality.valueOf(name) }.getOrDefault(CoverQuality.MEDIUM)
    }

    fun set(value: CoverQuality) {
        runCatching { pref.getString(KEY, CoverQuality.MEDIUM.name).set(value.name) }
    }

    /**
     * 写入封面缓存 key 的前缀：默认「中」档返回空串，保证存量缓存文件名不变、升级后不被强制重刷。
     * 非默认档返回 "q1|" / "q3|"，使缓存 key 变化 → 重新按新档位生成。
     */
    fun keyPrefix(): String {
        val tag = current().cacheTag
        return if (tag.isEmpty()) "" else "$tag|"
    }
}
