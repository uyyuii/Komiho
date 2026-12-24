package eu.kanade.tachiyomi.ui.reader.viewer

import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation.NavigationRegion
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.DisabledNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.EdgeNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.KindlishNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.LNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.RightAndLeftNavigation

/**
 * Komiho: 每个点击模式（[eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences.TapZones] 的下标）
 * 的每个区域，对应动作可单独覆盖。覆盖值以字符串集合持久化：
 * `mode|regionIndex|ACTION`；[BACKGROUND_INDEX] 表示模式里未显式划出的其余区域（默认菜单区）。
 */
object TapZoneOverrides {
    const val BACKGROUND_INDEX = -1
    private const val SEPARATOR = "|"

    fun resolve(
        raw: Set<String>,
        mode: Int,
        regionIndex: Int,
        default: NavigationRegion,
    ): NavigationRegion {
        if (mode < 0) return default
        for (entry in raw) {
            val parts = entry.split(SEPARATOR)
            if (parts.size != 3) continue
            val entryMode = parts[0].toIntOrNull() ?: continue
            val entryIndex = parts[1].toIntOrNull() ?: continue
            if (entryMode == mode && entryIndex == regionIndex) {
                return NavigationRegion.fromId(parts[2]) ?: default
            }
        }
        return default
    }

    /** 写入（或清除，等于默认值时）一个区域的动作覆盖，返回新的集合。 */
    fun set(
        raw: Set<String>,
        mode: Int,
        regionIndex: Int,
        action: NavigationRegion,
        default: NavigationRegion,
    ): Set<String> {
        val result = raw.filterTo(mutableSetOf()) { entry ->
            val parts = entry.split(SEPARATOR)
            !(parts.size == 3 && parts[0].toIntOrNull() == mode && parts[1].toIntOrNull() == regionIndex)
        }
        if (action != default) {
            result.add("$mode$SEPARATOR$regionIndex$SEPARATOR${action.id}")
        }
        return result
    }

    /** 清除某个模式下的全部自定义，恢复该模式默认分区动作。 */
    fun clearMode(raw: Set<String>, mode: Int): Set<String> {
        return raw.filterTo(mutableSetOf()) { entry ->
            val parts = entry.split(SEPARATOR)
            !(parts.size == 3 && parts[0].toIntOrNull() == mode)
        }
    }
}

/** Komiho: 按点击模式生成对应分区的导航对象（设置界面预览与镜像用）。 */
object TapZoneModes {
    fun navigationFor(mode: Int, isWebtoon: Boolean): ViewerNavigation = when (mode) {
        0 -> if (isWebtoon) LNavigation() else RightAndLeftNavigation()
        1 -> LNavigation()
        2 -> KindlishNavigation()
        3 -> EdgeNavigation()
        4 -> RightAndLeftNavigation()
        5 -> DisabledNavigation()
        else -> if (isWebtoon) LNavigation() else RightAndLeftNavigation()
    }
}
