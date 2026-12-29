package eu.kanade.presentation.reader.settings

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences.StatusItem
import eu.kanade.tachiyomi.ui.reader.setting.ReaderSettingsScreenModel
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import eu.kanade.tachiyomi.util.system.hasDisplayCutout
import tachiyomi.i18n.MR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.CheckboxItem
import tachiyomi.presentation.core.components.HeadingItem
import tachiyomi.presentation.core.components.SettingsChipRow
import tachiyomi.presentation.core.components.SliderItem
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private val themes = listOf(
    MR.strings.black_background to ReaderPreferences.ReaderTheme.BLACK,
    MR.strings.gray_background to ReaderPreferences.ReaderTheme.GRAY,
    MR.strings.white_background to ReaderPreferences.ReaderTheme.WHITE,
    // Komiho: 羊皮纸/牛皮纸为纸化档位——页面白场映射为纸色，与容器纸纹衬底同色衔接
    MR.strings.parchment_background to ReaderPreferences.ReaderTheme.PARCHMENT,
    MR.strings.kraft_background to ReaderPreferences.ReaderTheme.KRAFT,
)

private val flashColors = listOf(
    MR.strings.pref_flash_style_black to ReaderPreferences.FlashColor.BLACK,
    MR.strings.pref_flash_style_white to ReaderPreferences.FlashColor.WHITE,
    MR.strings.pref_flash_style_white_black to ReaderPreferences.FlashColor.WHITE_BLACK,
)

@Composable
internal fun ColumnScope.GeneralPage(screenModel: ReaderSettingsScreenModel) {
    val readerTheme by screenModel.preferences.readerTheme.collectAsState()
    // Komiho: E-Ink 模式下阅读背景恒为白（见 ReaderPreferences.effectiveReaderTheme），
    // 这一项直接隐藏 —— 留着只会让人以为「改了没生效」。
    val uiPreferences = remember { Injekt.get<UiPreferences>() }
    val einkMode by uiPreferences.einkMode.collectAsState()

    val flashPageState by screenModel.preferences.flashOnPageChange.collectAsState()

    val flashMillisPref = screenModel.preferences.flashDurationMillis
    val flashMillis by flashMillisPref.collectAsState()

    val flashIntervalPref = screenModel.preferences.flashPageInterval
    val flashInterval by flashIntervalPref.collectAsState()

    val flashColorPref = screenModel.preferences.flashColor
    val flashColor by flashColorPref.collectAsState()

    if (!einkMode) {
        SettingsChipRow(MR.strings.pref_reader_theme) {
            themes.map { (labelRes, value) ->
                FilterChip(
                    selected = readerTheme == value,
                    onClick = { screenModel.preferences.readerTheme.set(value) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }
    }

    // Komiho (issue #20): 总开关「显示状态栏」；开启后选显示项（页码/电量/时间）与位置。
    CheckboxItem(
        label = stringResource(MR.strings.pref_status_bar),
        pref = screenModel.preferences.showReaderStatusBar,
    )

    val showStatusBar by screenModel.preferences.showReaderStatusBar.collectAsState()
    if (showStatusBar) {
        ReaderStatusItemsChipRow(preferences = screenModel.preferences)

        val pageNumberPosition by screenModel.preferences.pageNumberPosition.collectAsState()
        SettingsChipRow(MR.strings.pref_status_position) {
            ReaderPreferences.PageNumberPosition.entries.forEach { position ->
                FilterChip(
                    selected = pageNumberPosition == position,
                    onClick = { screenModel.preferences.pageNumberPosition.set(position) },
                    label = { Text(stringResource(position.titleRes)) },
                )
            }
        }
    }

    val verticalNavigatorModes by screenModel.preferences.verticalNavigator.collectAsState()

    SettingsChipRow(MR.strings.pref_vertical_navigator) {
        ReadingMode.entries.filter { it != ReadingMode.DEFAULT }.forEach { mode ->
            FilterChip(
                selected = verticalNavigatorModes.contains(mode),
                onClick = {
                    val newModes = if (verticalNavigatorModes.contains(mode)) {
                        verticalNavigatorModes - mode
                    } else {
                        verticalNavigatorModes + mode
                    }
                    screenModel.preferences.verticalNavigator.set(newModes)
                },
                label = { Text(stringResource(mode.stringRes)) },
            )
        }
    }

    if (verticalNavigatorModes.isNotEmpty()) {
        val verticalNavigatorHeightPref = screenModel.preferences.verticalNavigatorHeight
        val verticalNavigatorHeight by verticalNavigatorHeightPref.collectAsState()

        CheckboxItem(
            label = stringResource(MR.strings.pref_webtoon_vertical_navigator_on_left),
            pref = screenModel.preferences.verticalNavigatorOnLeft,
        )

        SliderItem(
            label = stringResource(MR.strings.pref_vertical_navigator_height),
            value = verticalNavigatorHeight,
            valueRange = 65..100,
            steps = 6,
            onChange = { verticalNavigatorHeightPref.set(it) },
        )
    }

    CheckboxItem(
        label = stringResource(MR.strings.pref_fullscreen),
        pref = screenModel.preferences.fullscreen,
    )

    val isFullscreen by screenModel.preferences.fullscreen.collectAsState()
    if (LocalActivity.current?.hasDisplayCutout() == true && isFullscreen) {
        CheckboxItem(
            label = stringResource(MR.strings.pref_cutout_short),
            pref = screenModel.preferences.drawUnderCutout,
        )
    }

    CheckboxItem(
        label = stringResource(MR.strings.pref_keep_screen_on),
        pref = screenModel.preferences.keepScreenOn,
    )

    CheckboxItem(
        label = stringResource(MR.strings.pref_read_with_long_tap),
        pref = screenModel.preferences.readWithLongTap,
    )

    CheckboxItem(
        label = stringResource(MR.strings.pref_always_show_chapter_transition),
        pref = screenModel.preferences.alwaysShowChapterTransition,
    )

    // SY -->
    /*CheckboxItem(
        label = stringResource(MR.strings.pref_page_transitions),
        pref = screenModel.preferences.pageTransitions,
    ) SY <-- */

    CheckboxItem(
        label = stringResource(MR.strings.pref_flash_page),
        pref = screenModel.preferences.flashOnPageChange,
    )
    if (flashPageState) {
        SliderItem(
            value = flashMillis / ReaderPreferences.MILLI_CONVERSION,
            valueRange = 1..15,
            label = stringResource(MR.strings.pref_flash_duration),
            valueString = stringResource(MR.strings.pref_flash_duration_summary, flashMillis),
            onChange = { flashMillisPref.set(it * ReaderPreferences.MILLI_CONVERSION) },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SliderItem(
            value = flashInterval,
            valueRange = 1..10,
            label = stringResource(MR.strings.pref_flash_page_interval),
            valueString = pluralStringResource(MR.plurals.pref_pages, flashInterval, flashInterval),
            onChange = {
                flashIntervalPref.set(it)
            },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SettingsChipRow(MR.strings.pref_flash_with) {
            flashColors.map { (labelRes, value) ->
                FilterChip(
                    selected = flashColor == value,
                    onClick = { flashColorPref.set(value) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }
    }

    // SY -->
    CheckboxItem(
        label = stringResource(SYMR.strings.auto_webtoon_mode),
        pref = screenModel.preferences.useAutoWebtoon,
    )
    // SY <--

    // SY --> Komiho 1.8.8: 阅读器状态栏（时间 / 电量）。
    HeadingItem(MR.strings.reader_status_bar_heading)
    CheckboxItem(
        label = stringResource(MR.strings.pref_reader_status_bar_enabled),
        pref = screenModel.preferences.showReaderStatusBar,
    )
    val showStatusBar by screenModel.preferences.showReaderStatusBar.collectAsState()
    if (showStatusBar) {
        val atTop by screenModel.preferences.readerStatusBarAtTop.collectAsState()
        SettingsChipRow(MR.strings.reader_status_bar_edge) {
            listOf(
                true to MR.strings.reader_status_bar_top,
                false to MR.strings.reader_status_bar_bottom,
            ).forEach { (top, label) ->
                FilterChip(
                    selected = atTop == top,
                    onClick = { screenModel.preferences.readerStatusBarAtTop.set(top) },
                    label = { Text(stringResource(label)) },
                )
            }
        }

        // Komiho 1.9.0（同步上游）：页码 / 电量 / 时间的勾选与顺序统一由 chip 行管理。
        // 已选项按点击顺序排列，即状态栏内的显示顺序；取消再选可调整顺序。
        ReaderStatusItemsChipRow(preferences = screenModel.preferences)
        val statusItems by screenModel.preferences.statusItems.collectAsState()
        val selectedItems = remember(statusItems) { ReaderPreferences.parseStatusItems(statusItems) }
        if (StatusItem.CLOCK in selectedItems) {
            val timeAlign by screenModel.preferences.statusBarTimeAlignment.collectAsState()
            SettingsChipRow(MR.strings.pref_reader_status_bar_time_align) {
                ReaderPreferences.StatusBarAlignment.entries.forEach { align ->
                    FilterChip(
                        selected = timeAlign == align,
                        onClick = { screenModel.preferences.statusBarTimeAlignment.set(align) },
                        label = { Text(stringResource(align.titleRes)) },
                    )
                }
            }
        }
        if (StatusItem.BATTERY in selectedItems) {
            val batteryAlign by screenModel.preferences.statusBarBatteryAlignment.collectAsState()
            SettingsChipRow(MR.strings.pref_reader_status_bar_battery_align) {
                ReaderPreferences.StatusBarAlignment.entries.forEach { align ->
                    FilterChip(
                        selected = batteryAlign == align,
                        onClick = { screenModel.preferences.statusBarBatteryAlignment.set(align) },
                        label = { Text(stringResource(align.titleRes)) },
                    )
                }
            }
        }

        val fontSizePref = screenModel.preferences.statusBarFontSize
        val fontSize by fontSizePref.collectAsState()
        SliderItem(
            label = stringResource(MR.strings.pref_reader_status_bar_font_size),
            value = fontSize,
            valueRange = 8..24,
            steps = 8,
            valueString = "$fontSize sp",
            onChange = { fontSizePref.set(it) },
        )

        val alphaPref = screenModel.preferences.statusBarAlpha
        val alpha by alphaPref.collectAsState()
        SliderItem(
            label = stringResource(MR.strings.pref_reader_status_bar_alpha),
            value = alpha,
            valueRange = 20..100,
            steps = 8,
            valueString = "$alpha%",
            onChange = { alphaPref.set(it) },
        )
    }
    // SY <--
}
