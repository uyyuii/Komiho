package eu.kanade.presentation.reader.settings

import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences.StatusItem
import tachiyomi.presentation.core.components.SettingsChipRow
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

/**
 * Komiho 1.9.0（同步上游）：状态栏「显示哪些项 + 顺序」。
 *
 * 已选中的项排在前面并保持点击顺序（即显示顺序），未选中的按枚举顺序跟在后面。
 * 同一个 chip 取消再选中即可把它挪到末尾，从而调整顺序。
 */
@Composable
fun ReaderStatusItemsChipRow(preferences: ReaderPreferences) {
    val raw by preferences.statusItems.collectAsState()
    val selected = remember(raw) { ReaderPreferences.parseStatusItems(raw) }
    val ordered = selected + StatusItem.entries.filterNot { it in selected }

    SettingsChipRow {
        ordered.forEach { item ->
            FilterChip(
                selected = item in selected,
                onClick = {
                    val next = if (item in selected) selected - item else selected + item
                    preferences.statusItems.set(ReaderPreferences.encodeStatusItems(next))
                },
                label = { Text(stringResource(item.titleRes)) },
            )
        }
    }
}
