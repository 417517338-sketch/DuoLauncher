package com.mycompany.iduo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.sin

/**
 * 右上角圆形状态簇（对应 iPhone Duo 的 circular status bar）。
 *
 * 圆周放电池电量与信号格数，中心放 Wi-Fi 图标（未连 Wi-Fi 时退化为时钟），
 * 顶部显示当前网络制式（5G / 5G+ / 4G）。没有 READ_PHONE_STATE 时只显示公开可读的信息。
 */
@Composable
fun StatusCluster(
    status: DeviceStatus,
    modifier: Modifier = Modifier,
    clusterSize: Dp = 60.dp,
) {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_050L - (System.currentTimeMillis() % 60_000L))
        }
    }
    val format = if (android.text.format.DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm"
    val timeFormatter = remember(format) { DateTimeFormatter.ofPattern(format) }
    val modeLabel = networkModeLabel(status.primaryNetworkMode)
    val description = listOfNotNull(
        modeLabel.takeIf { it.isNotBlank() },
        status.battery?.let {
            if (status.charging) stringResource(R.string.status_battery_charging, it)
            else stringResource(R.string.status_battery_percent, it)
        } ?: stringResource(R.string.status_battery_unavailable),
        if (status.wifiConnected) stringResource(R.string.status_wifi_connected)
        else stringResource(R.string.status_wifi_disconnected),
        if (status.dualSim) stringResource(R.string.status_dual_sim) else null,
        status.sims.mapNotNull { sim ->
            sim.level?.let { stringResource(R.string.status_sim_signal, sim.slotIndex + 1, it) }
        }.joinToString("，").takeIf { it.isNotBlank() },
    ).joinToString("，")

    Box(modifier.size(clusterSize).clip(CircleShape)
        .background(Glass.copy(alpha = .32f))
        .border(1.dp, Color.White.copy(alpha = .3f), CircleShape)
        .testTag("status-cluster")
        .semantics(mergeDescendants = true) { contentDescription = description }) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val center = Offset(w / 2, w / 2)
            val radius = w * .40f
            val ringWidth = w * .068f
            val stroke = Stroke(width = ringWidth, cap = StrokeCap.Round)
            val arcSize = Size(radius * 2, radius * 2)
            val topLeft = Offset(center.x - radius, center.y - radius)
            // 电池电量走圆周。
            drawArc(Color.Black.copy(alpha = .15f), 150f, 240f, false, topLeft, arcSize,
                style = Stroke(width = ringWidth * 1.25f, cap = StrokeCap.Round))
            drawArc(Color.White.copy(alpha = .32f), 150f, 240f, false, topLeft, arcSize, style = stroke)
            status.battery?.let { drawArc(Color.White, 150f, 240f * it / 100, false, topLeft, arcSize, style = stroke) }
            // 每张 SIM 一排五格信号点，贴在圆周内侧。
            status.sims.forEachIndexed { index, sim ->
                val dots = sim.level ?: 0
                val dotRadius = w * .040f
                val rowRadius = radius - ringWidth - w * (.085f + index * .095f)
                for (i in 0..4) {
                    val angle = Math.toRadians((205 + i * 32.5).toDouble())
                    val lit = i < dots
                    val dotCenter = Offset(center.x + rowRadius * cos(angle).toFloat(), center.y + rowRadius * sin(angle).toFloat())
                    drawCircle(Color.Black.copy(alpha = .14f), dotRadius * 1.2f, dotCenter)
                    drawCircle(Color.White.copy(alpha = if (lit) 1f else .3f), dotRadius, dotCenter)
                }
            }
        }
        Column(Modifier.align(Alignment.Center).padding(bottom = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(modeLabel, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Clip)
            if (status.wifiConnected) {
                Icon(Icons.Rounded.Wifi, null, tint = Color.White, modifier = Modifier.size(16.dp))
            } else {
                Icon(Icons.Rounded.WifiOff, null, tint = Color.White.copy(alpha = .55f), modifier = Modifier.size(12.dp))
                Text(now.format(timeFormatter), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Clip)
            }
        }
    }
}

/** 网络制式的中文标签；未知时给出「未知」而不是空白。 */
@Composable
internal fun networkModeLabel(mode: NetworkMode): String = when (mode) {
    NetworkMode.FIVE_G_PLUS -> stringResource(R.string.network_mode_5g_plus)
    NetworkMode.FIVE_G -> stringResource(R.string.network_mode_5g)
    NetworkMode.FOUR_G -> stringResource(R.string.network_mode_4g)
    NetworkMode.THREE_G -> stringResource(R.string.network_mode_3g)
    NetworkMode.TWO_G -> stringResource(R.string.network_mode_2g)
    NetworkMode.NONE -> stringResource(R.string.network_mode_none)
    NetworkMode.UNKNOWN -> stringResource(R.string.network_mode_unknown)
}
