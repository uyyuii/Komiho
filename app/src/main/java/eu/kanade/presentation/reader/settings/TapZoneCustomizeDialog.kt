package eu.kanade.presentation.reader.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.viewer.TapZoneModes
import eu.kanade.tachiyomi.ui.reader.viewer.TapZoneOverrides
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation.NavigationRegion
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

/**
 * Komiho: 自定义当前点击模式下各区域的动作。
 *
 * 预览图按该模式的分区真实比例绘制（含反转设置），点击任一区域后，在下方选择该区域的动作；
 * 未划出的其余区域（默认菜单区）也可点击预览空白处选中并自定义。动作按阅读器（分页/条漫）与
 * 点击模式分别持久化到 [ReaderPreferences.pagerTapZoneOverrides] / [ReaderPreferences.webtoonTapZoneOverrides]。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TapZoneCustomizeDialog(
    preferences: ReaderPreferences,
    isWebtoon: Boolean,
    mode: Int,
    onDismiss: () -> Unit,
) {
    val overridePref = if (isWebtoon) preferences.webtoonTapZoneOverrides else preferences.pagerTapZoneOverrides
    val invertPref = if (isWebtoon) preferences.webtoonNavInverted else preferences.pagerNavInverted
    val rawOverrides by overridePref.collectAsState()
    val invertMode by invertPref.collectAsState()

    val navigation = remember(mode, isWebtoon) { TapZoneModes.navigationFor(mode, isWebtoon) }
    navigation.invertMode = invertMode
    navigation.applyOverrides(mode, rawOverrides)
    val regions = navigation.getRegions()
    val backgroundAction = navigation.backgroundAction()

    var selectedIndex by remember(mode) {
        mutableStateOf(if (regions.isEmpty()) TapZoneOverrides.BACKGROUND_INDEX else 0)
    }

    val currentIndex = selectedIndex
    val isBackground = currentIndex == TapZoneOverrides.BACKGROUND_INDEX
    val currentAction = if (isBackground) {
        backgroundAction
    } else {
        regions.getOrNull(currentIndex)?.type ?: backgroundAction
    }
    val defaultAction = if (isBackground) {
        NavigationRegion.MENU
    } else {
        navigation.defaultActionForRegion(currentIndex)
    }
    val regionTitle = if (isBackground) {
        stringResource(MR.strings.tap_zone_background)
    } else {
        stringResource(MR.strings.tap_zone_region, currentIndex + 1)
    }
    val modeLabel = stringResource(ReaderPreferences.TapZones.getOrElse(mode) { MR.strings.label_default })

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("${stringResource(MR.strings.tap_zone_customize_title)} · $modeLabel")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(MR.strings.tap_zone_customize_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))

                // 分区预览：与阅读器覆盖层同色同标签，便于对照实际屏幕区域。
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .width(180.dp)
                            .aspectRatio(9f / 16f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(backgroundAction.color))
                            .pointerInput(regions) {
                                detectTapGestures { offset ->
                                    val x = offset.x / size.width.toFloat()
                                    val y = offset.y / size.height.toFloat()
                                    val hit = regions.indexOfFirst { it.rectF.contains(x, y) }
                                    selectedIndex = if (hit >= 0) hit else TapZoneOverrides.BACKGROUND_INDEX
                                }
                            },
                    ) {
                        val regionWidth = maxWidth
                        val regionHeight = maxHeight
                        // 其余区域的标签只在屏幕中心没有被具体分区覆盖时才画（L 形等模式的中心菜单区）。
                        if (regions.none { it.rectF.contains(0.5f, 0.5f) }) {
                            Box(Modifier.align(Alignment.Center)) {
                                Text(
                                    text = stringResource(backgroundAction.nameRes),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(2.dp),
                                )
                            }
                        }
                        regions.forEachIndexed { index, region ->
                            Box(
                                modifier = Modifier
                                    .offset(
                                        x = regionWidth * region.rectF.left,
                                        y = regionHeight * region.rectF.top,
                                    )
                                    .size(
                                        width = regionWidth * (region.rectF.right - region.rectF.left),
                                        height = regionHeight * (region.rectF.bottom - region.rectF.top),
                                    )
                                    .background(Color(region.type.color))
                                    .then(
                                        if (index == selectedIndex) {
                                            Modifier.border(2.dp, Color.White)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(region.type.nameRes),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 14.sp,
                                    maxLines = 2,
                                    modifier = Modifier.padding(2.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "$regionTitle · ${stringResource(currentAction.nameRes)}",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(4.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NavigationRegion.AllActions.forEach { action ->
                        FilterChip(
                            selected = currentAction == action,
                            onClick = {
                                overridePref.set(
                                    TapZoneOverrides.set(
                                        raw = rawOverrides,
                                        mode = mode,
                                        regionIndex = currentIndex,
                                        action = action,
                                        default = defaultAction,
                                    ),
                                )
                            },
                            label = { Text(stringResource(action.nameRes)) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(MR.strings.action_ok))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    overridePref.set(TapZoneOverrides.clearMode(rawOverrides, mode))
                },
            ) {
                Text(stringResource(MR.strings.tap_zone_reset))
            }
        },
    )
}
