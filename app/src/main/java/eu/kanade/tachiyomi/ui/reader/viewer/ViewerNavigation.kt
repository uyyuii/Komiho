package eu.kanade.tachiyomi.ui.reader.viewer

import android.graphics.Color
import android.graphics.PointF
import android.graphics.RectF
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.lang.invert
import tachiyomi.i18n.MR

abstract class ViewerNavigation {

    sealed class NavigationRegion(val nameRes: StringResource, val color: Int) {
        data object MENU : NavigationRegion(MR.strings.action_menu, Color.argb(0xCC, 0x95, 0x81, 0x8D))
        data object PREV : NavigationRegion(MR.strings.nav_zone_prev, Color.argb(0xCC, 0xFF, 0x77, 0x33))
        data object NEXT : NavigationRegion(MR.strings.nav_zone_next, Color.argb(0xCC, 0x84, 0xE2, 0x96))
        data object LEFT : NavigationRegion(MR.strings.nav_zone_left, Color.argb(0xCC, 0x7D, 0x11, 0x28))
        data object RIGHT : NavigationRegion(MR.strings.nav_zone_right, Color.argb(0xCC, 0xA6, 0xCF, 0xD5))

        // Komiho: 可自定义到任意区域的额外动作。
        data object PREV_CHAPTER : NavigationRegion(MR.strings.action_previous_chapter, Color.argb(0xCC, 0xFF, 0xB7, 0x4D))
        data object NEXT_CHAPTER : NavigationRegion(MR.strings.action_next_chapter, Color.argb(0xCC, 0x66, 0xBB, 0x6A))
        data object NONE : NavigationRegion(MR.strings.nav_zone_none, Color.argb(0xCC, 0x61, 0x61, 0x61))

        /** 持久化用的稳定 id（不依赖类名混淆）。 */
        val id: String
            get() = when (this) {
                MENU -> "MENU"
                PREV -> "PREV"
                NEXT -> "NEXT"
                LEFT -> "LEFT"
                RIGHT -> "RIGHT"
                PREV_CHAPTER -> "PREV_CHAPTER"
                NEXT_CHAPTER -> "NEXT_CHAPTER"
                NONE -> "NONE"
            }

        companion object {
            /** 设置界面里可选的区域动作（顺序即显示顺序）。 */
            val AllActions: List<NavigationRegion> = listOf(
                MENU,
                PREV,
                NEXT,
                LEFT,
                RIGHT,
                PREV_CHAPTER,
                NEXT_CHAPTER,
                NONE,
            )

            fun fromId(id: String): NavigationRegion? = AllActions.firstOrNull { it.id == id }
        }
    }

    data class Region(
        val rectF: RectF,
        val type: NavigationRegion,
    ) {
        fun invert(invertMode: ReaderPreferences.TappingInvertMode): Region {
            if (invertMode == ReaderPreferences.TappingInvertMode.NONE) return this
            return this.copy(
                rectF = this.rectF.invert(invertMode),
            )
        }
    }

    var invertMode: ReaderPreferences.TappingInvertMode = ReaderPreferences.TappingInvertMode.NONE

    protected abstract var regionList: List<Region>

    /** 该模式默认的分区（未应用自定义动作、未反转）。仅供设置界面预览/编辑使用。 */
    val defaultRegions: List<Region>
        get() = regionList

    private var appliedMode: Int = -1
    private var rawOverrides: Set<String> = emptySet()
    private var overrideBackground: NavigationRegion = NavigationRegion.MENU

    /**
     * Komiho: 应用用户对「当前点击模式 + 当前阅读器」的区域自定义。
     * [overrides] 形如 `mode|regionIndex|ACTION`（regionIndex = -1 表示未划出的其余区域）。
     */
    fun applyOverrides(mode: Int, overrides: Set<String>) {
        appliedMode = mode
        rawOverrides = overrides
        overrideBackground = TapZoneOverrides.resolve(
            overrides,
            mode,
            TapZoneOverrides.BACKGROUND_INDEX,
            NavigationRegion.MENU,
        )
    }

    /** 未划出的其余区域（默认菜单区）当前生效的动作。 */
    fun backgroundAction(): NavigationRegion = overrideBackground

    /** 某个分区在该模式下「默认」的动作（用于设置界面判断是否需要写入覆盖值）。 */
    fun defaultActionForRegion(index: Int): NavigationRegion {
        if (index == TapZoneOverrides.BACKGROUND_INDEX) return NavigationRegion.MENU
        return regionList.getOrNull(index)?.type ?: NavigationRegion.MENU
    }

    /** 某个分区当前生效的动作（已应用自定义）。 */
    fun actionForRegion(index: Int): NavigationRegion {
        if (index == TapZoneOverrides.BACKGROUND_INDEX) return overrideBackground
        return TapZoneOverrides.resolve(rawOverrides, appliedMode, index, defaultActionForRegion(index))
    }

    /** Returns regions with applied inversion and user action overrides. */
    fun getRegions(): List<Region> {
        return regionList.mapIndexed { index, region ->
            region.copy(type = actionForRegion(index)).invert(invertMode)
        }
    }

    fun getAction(pos: PointF): NavigationRegion {
        val x = pos.x
        val y = pos.y
        val regions = getRegions()
        val hit = regions.indexOfFirst { it.rectF.contains(x, y) }
        return if (hit >= 0) regions[hit].type else overrideBackground
    }
}
