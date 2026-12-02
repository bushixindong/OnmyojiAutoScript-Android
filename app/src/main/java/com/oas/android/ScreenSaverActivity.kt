// SPDX-License-Identifier: AGPL-3.0-only
package com.oas.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure-black OLED power-saving screen saver for background virtual-display runs.
 * Displays time + active running task name + runtime/battery, drifts periodically to prevent burn-in,
 * and exits cleanly via hardware Volume+ / Volume- keys.
 */
class ScreenSaverActivity : ComponentActivity() {
    companion object {
        const val ACTION_CLOSE = "com.oas.android.ACTION_CLOSE_SCREEN_SAVER"
        const val EXTRA_AUTO_STARTED = "auto_started"

        @JvmStatic
        fun launch(context: Context, autoStarted: Boolean = false) {
            val intent = Intent(context, ScreenSaverActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_AUTO_STARTED, autoStarted)
            }
            context.startActivity(intent)
        }

        @JvmStatic
        fun closeIfAuto(context: Context) {
            context.sendBroadcast(Intent(ACTION_CLOSE).setPackage(context.packageName))
        }
    }

    private var autoStarted = false
    private var closeReceiverRegistered = false
    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (autoStarted) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        autoStarted = intent?.getBooleanExtra(EXTRA_AUTO_STARTED, false) ?: false
        applyScreenSaverWindow()

        try {
            ContextCompat.registerReceiver(
                this,
                closeReceiver,
                IntentFilter(ACTION_CLOSE),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            closeReceiverRegistered = true
        } catch (_: Throwable) { }

        val session = (application as OasApp).session
        val prefs = getSharedPreferences("MainActivity", 0)
        val startedAtMs = SystemClock.elapsedRealtime()

        setContent {
            BackHandler(enabled = true) { /* Prevent accidental pocket back gestures */ }
            ScreenSaverContent(
                session = session,
                presetName = prefs.getString("activePreset", "android") ?: "android",
                startedAtMs = startedAtMs
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!intent.getBooleanExtra(EXTRA_AUTO_STARTED, false)) {
            autoStarted = false
        }
    }

    override fun onResume() {
        super.onResume()
        applyScreenSaverWindow()
    }

    override fun onDestroy() {
        if (closeReceiverRegistered) {
            try { unregisterReceiver(closeReceiver) } catch (_: Throwable) { }
            closeReceiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun applyScreenSaverWindow() {
        val brightness = getSharedPreferences("MainActivity", 0)
            .getFloat("screenSaverBrightness", WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val attrs = window.attributes
        attrs.screenBrightness = if (brightness < 0f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            brightness.coerceIn(0.05f, 1.0f)
        }
        window.attributes = attrs

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets.hide(WindowInsetsCompat.Type.systemBars())
    }
}

private data class DriftAnchor(val xRatio: Float, val yRatio: Float)

private val DRIFT_ANCHORS = listOf(
    DriftAnchor(0.50f, 0.28f),
    DriftAnchor(0.30f, 0.50f),
    DriftAnchor(0.70f, 0.38f),
    DriftAnchor(0.46f, 0.62f),
    DriftAnchor(0.68f, 0.24f),
    DriftAnchor(0.32f, 0.36f),
)

@Composable
private fun ScreenSaverContent(
    session: DeviceSession,
    presetName: String,
    startedAtMs: Long
) {
    var clockText by remember { mutableStateOf(formatNow("HH:mm")) }
    var dateText by remember { mutableStateOf(formatNow("M月d日 EEEE")) }
    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    var running by remember { mutableStateOf(session.taskActive.get()) }
    var runningTaskTitle by remember { mutableStateOf(session.runningTaskTitle) }
    var batteryPercent by remember { mutableIntStateOf(-1) }
    var batteryCharging by remember { mutableStateOf(false) }
    var fpsText by remember { mutableStateOf("") }

    var anchorIndex by remember { mutableIntStateOf(0) }
    var blockVisible by remember { mutableStateOf(true) }
    val blockAlpha by animateFloatAsState(
        targetValue = if (blockVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
        label = "saver_block_alpha"
    )

    val context = LocalContext.current

    DisposableEffect(session) {
        val listener = Runnable {
            running = session.taskActive.get()
            runningTaskTitle = session.runningTaskTitle
        }
        session.addListener(listener)
        onDispose { session.removeListener(listener) }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                if (level >= 0) batteryPercent = (level * 100) / scale
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        val sticky = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) receiver.onReceive(context, sticky)
        onDispose {
            try { context.unregisterReceiver(receiver) } catch (_: Throwable) { }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatNow("HH:mm")
            dateText = formatNow("M月d日 EEEE")
            elapsedSeconds = ((SystemClock.elapsedRealtime() - startedAtMs) / 1000L).coerceAtLeast(0L)
            running = session.taskActive.get()
            runningTaskTitle = session.runningTaskTitle
            val bridge = session.bridge
            if (bridge != null && bridge.asBinder().isBinderAlive) {
                try {
                    val info = JSONObject(bridge.systemStatus())
                    val fps = info.optDouble("fps", -1.0)
                    fpsText = if (fps >= 0.5) "${fps.roundToInt()} FPS" else ""
                } catch (_: Throwable) {
                    fpsText = ""
                }
            } else {
                fpsText = ""
            }
            delay(5_000L)
        }
    }

    // Periodic OLED burn-in drift (every 45s)
    LaunchedEffect(Unit) {
        while (true) {
            delay(45_000L)
            blockVisible = false
            delay(800L)
            anchorIndex = (anchorIndex + 1) % DRIFT_ANCHORS.size
            blockVisible = true
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "saver_dot_pulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "saver_dot_alpha"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val density = LocalDensity.current
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val blockWidthDp = 256.dp
        val blockWidthPx = with(density) { blockWidthDp.toPx() }
        val estimatedBlockHeightPx = with(density) { 196.dp.toPx() }
        val horizontalMarginPx = with(density) { 20.dp.toPx() }
        val topMarginPx = with(density) { 76.dp.toPx() }
        val bottomReservedPx = with(density) { 64.dp.toPx() }

        val anchor = DRIFT_ANCHORS[anchorIndex]
        val availableWidth = (screenWidthPx - blockWidthPx - horizontalMarginPx * 2f).coerceAtLeast(0f)
        val availableHeight = (screenHeightPx - estimatedBlockHeightPx - topMarginPx - bottomReservedPx).coerceAtLeast(0f)
        val offsetX = (horizontalMarginPx + availableWidth * anchor.xRatio).roundToInt()
        val offsetY = (topMarginPx + availableHeight * anchor.yRatio).roundToInt()

        val taskLabel = when {
            runningTaskTitle.isNotBlank() -> runningTaskTitle
            running -> "计划运行中"
            else -> "当前无运行任务"
        }

        // Drifting minimalist status block
        Column(
            modifier = Modifier
                .offset { IntOffset(offsetX, offsetY) }
                .width(blockWidthDp)
                .alpha(blockAlpha),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = clockText,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 64.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = 2.sp,
                lineHeight = 68.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = dateText,
                color = Color.White.copy(alpha = 0.56f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(16.dp))

            // Running task pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.09f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (running) Color(0xFF4ADE80).copy(alpha = dotAlpha)
                            else Color(0xFF94A3B8).copy(alpha = 0.72f)
                        )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = taskLabel,
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(10.dp))

            // Compact meta line: preset + elapsed + battery + fps
            val metaParts = buildList {
                add(presetName)
                add("运行 ${formatDuration(elapsedSeconds)}")
                if (batteryPercent >= 0) {
                    add(if (batteryCharging) "充电 $batteryPercent%" else "电量 $batteryPercent%")
                }
                if (fpsText.isNotEmpty()) add(fpsText)
            }
            Text(
                text = metaParts.joinToString("  ·  "),
                color = Color.White.copy(alpha = 0.58f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(22.dp))
            Text(
                text = "按音量 + / - 键退出挂机屏保",
                color = Color.White.copy(alpha = 0.36f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.6.sp
            )
        }
    }
}

private fun formatNow(pattern: String): String =
    SimpleDateFormat(pattern, Locale.CHINA).format(Date())

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
