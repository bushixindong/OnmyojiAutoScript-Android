// SPDX-License-Identifier: AGPL-3.0-only
package com.oas.android.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import com.oas.android.RuntimePowerGuard
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.delay

@Composable
fun SystemSettings(controller: OasController) {
    val activity = LocalActivity.current as ComponentActivity
    val lifecycle = activity.lifecycle
    var alarmAccess by remember { mutableStateOf(RuntimePowerGuard.exactAlarmsAvailable(activity)) }
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) alarmAccess = RuntimePowerGuard.exactAlarmsAvailable(activity)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(controller, controller.connected) {
        while(true) {
            if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) controller.refreshSystem()
            delay(2000)
        }
    }
    OasSettingCard("运行与省电") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SystemToggle("后台保活", "保持 CPU 与运行屏活跃", controller.keepAwake) { controller.systemOption("keepAwake", it) }
            if (Build.VERSION.SDK_INT >= 31 && !alarmAccess) {
                TextButton(onClick = {
                    try { activity.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.fromParts("package", activity.packageName, null))) }
                    catch (_: android.content.ActivityNotFoundException) { controller.notify("请在系统设置中允许 OASA 使用闹钟和提醒") }
                }) { Text("允许精确闹钟，以便长时间等待时休眠") }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("息屏方式", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (controller.screenOffMode == "panel") {
                        "点击息屏时关闭实体屏幕供电（强力省电），按音量键或电源键亮屏"
                    } else {
                        "点击息屏时进入纯黑防烧屏挂机页，不触发锁屏降帧，按音量 + / - 键退出"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("saver" to "挂机屏保 · 推荐", "panel" to "硬件断电").forEach { (value, label) ->
                        FilterChip(
                            selected = controller.screenOffMode == value,
                            onClick = { controller.updateScreenOffMode(value) },
                            label = { Text(label) }
                        )
                    }
                }
                if (controller.screenOffMode == "saver") {
                    Text(
                        "屏保亮度",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val presets = listOf(
                        -1f to "跟随系统",
                        0.20f to "20%",
                        0.40f to "40%",
                        0.60f to "60%",
                        0.80f to "80%",
                        1.00f to "100%"
                    )
                    presets.chunked(3).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowItems.forEach { (level, label) ->
                                val selected = if (level < 0f) {
                                    controller.screenSaverBrightness < 0f
                                } else {
                                    controller.screenSaverBrightness >= 0f &&
                                        kotlin.math.abs(controller.screenSaverBrightness - level) < 0.06f
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = { controller.updateScreenSaverBrightness(level) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }
            SystemToggle("自动静音游戏", "运行时静音游戏，结束恢复", controller.autoMute) { controller.systemOption("autoMute", it) }
            SystemToggle("帧率监测", "显示实时游戏帧率", controller.fpsEnabled) { controller.systemOption("fpsEnabled", it) }
            SystemToggle(
                "悬浮窗",
                "默认开启悬浮控制球，长按悬浮球可临时关闭",
                controller.floatingBallEnabled && controller.overlayGranted
            ) { controller.updateFloatingBallEnabled(it) }
            if (!controller.overlayGranted) {
                TextButton(onClick = controller::requestOverlayPermission) {
                    Text("去授予「显示在其他应用上层」悬浮窗权限")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Text("任务取图上限", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15 to "省电 · 15", 30 to "均衡 · 30", 60 to "流畅 · 60").forEach { (fps, label) ->
                    FilterChip(selected = controller.captureFps == fps, onClick = { controller.frameRate(capture = fps) }, label = { Text(label) }, enabled = !controller.systemBusy)
                }
            }
            Text("实时预览帧率", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60).forEach { fps -> FilterChip(selected = controller.previewFps == fps, onClick = { controller.frameRate(preview = fps) }, label = { Text("$fps FPS") }, enabled = !controller.systemBusy) }
            }
            if(controller.connected) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                val info = controller.systemInfo
                Text("运行屏幕：${info.optString("backend", "读取中…")}", style = MaterialTheme.typography.bodySmall)
                if(info.optBoolean("rawFrames")) Text("原始帧加速已启用", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                val fps = info.optDouble("fps", -1.0)
                if(controller.fpsEnabled && fps >= 0) Text("${info.optString("fpsSource")}：${"%.1f".format(fps)} FPS", style = MaterialTheme.typography.bodySmall)
                val warning = info.optString("powerError").trim()
                if(warning.isNotBlank()) Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = controller::toggleGameAudio, enabled = !controller.systemBusy) {
                        Text(if(controller.gameMuted) "恢复游戏声音" else "静音游戏")
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemToggle(title: String, description: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(value, change, modifier = Modifier.semantics { contentDescription = title })
    }
}
