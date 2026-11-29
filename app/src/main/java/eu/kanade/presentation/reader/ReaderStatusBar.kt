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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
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
import kotlinx.coroutines.delay
import java.util.Date

/**
 * Komiho 1.8.8: 阅读器状态栏 —— 在漫画页面上叠加当前时间与电池电量。
 *
 * 时间 / 电量各自可选左中右，同一位置的按「时间、电量」顺序并排；整体位于顶部或底部。
 * 文字沿用 [ReaderPageIndicator] 的双层描边方案，保证在任意漫画底色上可读；
 * 透明度直接作用在文字颜色上（不动 alpha 之外的绘制），不影响页面本身。
 *
 * 只在菜单隐藏时挂载（由调用方控制），避免与 ReaderTopBar / ReaderBottomBar 重叠。
 */
@Composable
internal fun ReaderStatusBar(
    atTop: Boolean,
    showTime: Boolean,
    showBattery: Boolean,
    timeAlignment: ReaderPreferences.StatusBarAlignment,
    batteryAlignment: ReaderPreferences.StatusBarAlignment,
    fontSize: Int,
    alpha: Int,
    modifier: Modifier = Modifier,
) {
    if (!showTime && !showBattery) return

    val context = LocalContext.current
    var timeText by remember { mutableStateOf("") }
    var batteryText by remember { mutableStateOf("") }

    // 分钟级显示，15 秒刷新一次即可覆盖跨分钟边界；不用 1 秒避免不必要的重组。
    LaunchedEffect(showTime) {
        if (!showTime) {
            timeText = ""
            return@LaunchedEffect
        }
        val formatter = DateFormat.getTimeFormat(context)
        while (true) {
            timeText = runCatching { formatter.format(Date()).toString() }.getOrDefault("")
            delay(15_000L)
        }
    }

    // ACTION_BATTERY_CHANGED 是 sticky 广播，不需要任何权限；动态注册还能跟随充电状态更新。
    DisposableEffect(showBattery) {
        if (!showBattery) {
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
            .then(
                if (atTop) {
                    Modifier.windowInsetsPadding(
                        androidx.compose.foundation.layout.WindowInsets.statusBars,
                    )
                } else {
                    Modifier.windowInsetsPadding(
                        androidx.compose.foundation.layout.WindowInsets.navigationBars,
                    )
                },
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showTime && timeAlignment == ReaderPreferences.StatusBarAlignment.LEFT) {
                StatusText(timeText, style, strokeStyle)
            }
            if (showBattery && batteryAlignment == ReaderPreferences.StatusBarAlignment.LEFT) {
                StatusText(batteryText, style, strokeStyle)
            }
        }
        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showTime && timeAlignment == ReaderPreferences.StatusBarAlignment.CENTER) {
                StatusText(timeText, style, strokeStyle)
            }
            if (showBattery && batteryAlignment == ReaderPreferences.StatusBarAlignment.CENTER) {
                StatusText(batteryText, style, strokeStyle)
            }
        }
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showTime && timeAlignment == ReaderPreferences.StatusBarAlignment.RIGHT) {
                StatusText(timeText, style, strokeStyle)
            }
            if (showBattery && batteryAlignment == ReaderPreferences.StatusBarAlignment.RIGHT) {
                StatusText(batteryText, style, strokeStyle)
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
