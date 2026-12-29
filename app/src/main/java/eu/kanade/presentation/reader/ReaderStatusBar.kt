package eu.kanade.presentation.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences.StatusItem
import kotlinx.coroutines.delay
import java.util.Date

/**
 * Komiho 1.9.0: 阅读器状态栏 —— 在漫画页面上叠加页码 / 时间 / 电量。
 *
 * 显示哪些项、以及项之间的顺序，由 [items] 决定（上游 1.9.0 的「顺序可调」）：
 * 同一水平位置（左 / 中 / 右）有多个项时，按 [items] 的顺序从左到右排列。
 * 每种项落在左 / 中 / 右哪一槽位仍由 fork 的独立偏好决定（页码复用 pageNumberPosition），
 * 整体位于顶部或底部；字号与透明度可调。
 *
 * 文字沿用 [ReaderPageIndicator] 的双层描边方案，保证在任意漫画底色上可读。
 * 只在菜单隐藏时挂载（由调用方控制），避免与 ReaderTopBar / ReaderBottomBar 重叠。
 */
@Composable
internal fun ReaderStatusBar(
    currentPage: Int,
    totalPages: Int,
    items: List<StatusItem>,
    panelCurrent: Int = 0,
    panelTotal: Int = 0,
    enhanceStatus: String? = null,
    atTop: Boolean,
    timeAlignment: ReaderPreferences.StatusBarAlignment,
    batteryAlignment: ReaderPreferences.StatusBarAlignment,
    pageAlignment: ReaderPreferences.StatusBarAlignment,
    fontSize: Int,
    alpha: Int,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return

    val wantClock = StatusItem.CLOCK in items
    val wantBattery = StatusItem.BATTERY in items

    val context = LocalContext.current
    var timeText by remember { mutableStateOf("") }
    var batteryText by remember { mutableStateOf("") }

    // 分钟级显示，对齐到整分钟刷新，覆盖跨分钟边界且尽量少重组。
    LaunchedEffect(wantClock) {
        if (!wantClock) {
            timeText = ""
            return@LaunchedEffect
        }
        val formatter = DateFormat.getTimeFormat(context)
        while (true) {
            timeText = runCatching { formatter.format(Date()).toString() }.getOrDefault("")
            delay(60_000L - (System.currentTimeMillis() % 60_000L))
        }
    }

    // ACTION_BATTERY_CHANGED 是 sticky 广播，不需要任何权限；动态注册还能跟随充电状态更新。
    DisposableEffect(wantBattery) {
        if (!wantBattery) {
            batteryText = ""
            onDispose {}
        } else {
            val appContext = context.applicationContext
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    batteryText = formatBatteryPercent(intent)
                }
            }
            appContext.registerReceiver(receiver, filter)
            // 某些机型 sticky 广播不会立即回调，主动取一次避免开头空白。
            appContext.registerReceiver(null, filter)?.let { batteryText = formatBatteryPercent(it) }
            onDispose { runCatching { appContext.unregisterReceiver(receiver) } }
        }
    }

    val inPanel = panelCurrent > 0 && panelTotal > 0
    val pageText = if (StatusItem.PAGE_NUMBER in items && currentPage > 0 && totalPages > 0) {
        if (inPanel) {
            "$panelCurrent/$panelTotal [${currentPage}]"
        } else {
            "$currentPage / $totalPages"
        }
    } else {
        ""
    }

    // 每项最终文本：未就绪的项不占位（时间/电量首帧可能为空）。
    val textOf: (StatusItem) -> String = { item ->
        when (item) {
            StatusItem.PAGE_NUMBER -> pageText
            StatusItem.BATTERY -> batteryText
            StatusItem.CLOCK -> timeText
            StatusItem.ENHANCE_STATUS -> enhanceStatus.orEmpty()
        }
    }
    val alignmentOf: (StatusItem) -> ReaderPreferences.StatusBarAlignment = { item ->
        when (item) {
            StatusItem.PAGE_NUMBER -> pageAlignment
            StatusItem.BATTERY -> batteryAlignment
            StatusItem.CLOCK -> timeAlignment
            StatusItem.ENHANCE_STATUS -> pageAlignment
        }
    }

    val textAlpha = (alpha.coerceIn(0, 100) / 100f)
    val style = TextStyle(
        color = Color(235, 235, 235).copy(alpha = textAlpha),
        fontSize = fontSize.coerceIn(8, 24).sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
    )
    val strokeStyle = style.copy(
        color = Color(45, 45, 45).copy(alpha = textAlpha),
        drawStyle = Stroke(width = 3f),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            // 顶部让开系统状态栏（含刘海）；底部让开导航栏。全屏模式下 insets 为 0，
            // 固定 8dp 内边距保证不贴死屏幕边缘 / 圆角。
            .then(if (atTop) Modifier.statusBarsPadding() else Modifier.navigationBarsPadding())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        ReaderPreferences.StatusBarAlignment.entries.forEach { slot ->
            val rowAlignment = when (slot) {
                ReaderPreferences.StatusBarAlignment.LEFT -> Alignment.CenterStart
                ReaderPreferences.StatusBarAlignment.CENTER -> Alignment.Center
                ReaderPreferences.StatusBarAlignment.RIGHT -> Alignment.CenterEnd
            }
            Row(
                modifier = Modifier.align(rowAlignment),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // items 的顺序即同一槽位内的显示顺序。
                items.filter { alignmentOf(it) == slot }.forEach { item ->
                    StatusText(textOf(item), style, strokeStyle)
                }
            }
        }
    }
}

@Composable
private fun StatusText(
    text: String,
    style: TextStyle,
    strokeStyle: TextStyle,
) {
    if (text.isEmpty()) return
    Box(contentAlignment = Alignment.Center) {
        Text(text = text, style = strokeStyle)
        Text(text = text, style = style)
    }
}

private fun formatBatteryPercent(intent: Intent): String {
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return ""
    return "${level * 100 / scale}%"
}
