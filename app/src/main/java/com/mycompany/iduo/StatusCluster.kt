package com.mycompany.iduo

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 右上角圆形状态簇。
 *
 * 画法整体**照搬 MiDuo v1.0.2** `app/src/main/java/com/jake/duolauncher/StatusRail.kt`
 * 第 88-148 行的 `status-connectivity-ring` 整块（MIT License，含上游 Duo Launcher 版权署名）：
 *
 * - 环：`radius = w * .44f`，`ringWidth = w * .072f`，`StrokeCap.Round`；
 *   底弧 `drawArc(Color.Black.copy(alpha = .15f), 150f, 240f, …, Stroke(ringWidth * 1.25f))`，
 *   白弧 `drawArc(Color.White.copy(alpha = .32f), 150f, 240f, …)`，
 *   电量弧 `drawArc(Color.White, 150f, 240f * level / 100, …)`。
 * - 底部缺口信号点：`for (i in 0..4)`，`angle = toRadians(130 - i * 20)`，
 *   先画黑底圆 `w * .052f` 再画白点 `w * .043f`，点亮 `1f` / 未点亮 `.3f`。
 * - 中心内容优先级：Wi-Fi 扇形 → 飞行模式图标 → 制式文字（11.sp / Bold / scaleX .88）
 *   → 信号格图标（17.dp）→「—」（12.sp，alpha .72f）。
 * - 环下方：电量百分比文字（alpha .94f，SemiBold，黑阴影）——MiDuo 本来就把电量放在圈外下方。
 *
 * 与 MiDuo 的差异**只有两处**（均为用户明确要求）：
 * 1. 充电时电量弧由白转绿，并在未填充段保留沿弧流动的充电粒子；
 * 2. 底部点阵支持双卡：外圈 = 卡 1（MiDuo 原样的 5 点），内圈 = 卡 2（半径略小、点略小），
 *    卡号不写文字，靠内外圈区分；没插卡或没权限的卡不画。
 *
 * 电量数字后面不跟「+」。
 */
@Composable
fun StatusCluster(
    status: DeviceStatus,
    modifier: Modifier = Modifier,
    clusterSize: Dp = 52.dp,
) {
    val modeLabel = networkModeLabel(status.primaryNetworkMode)
    val modeKnown = status.primaryNetworkMode != NetworkMode.UNKNOWN &&
        status.primaryNetworkMode != NetworkMode.NONE
    val description = listOfNotNull(
        status.battery?.let {
            if (status.charging) stringResource(R.string.status_battery_charging, it)
            else stringResource(R.string.status_battery_percent, it)
        } ?: stringResource(R.string.status_battery_unavailable),
        if (status.chargingInfo.fast) stringResource(R.string.status_charge_fast) else null,
        if (status.wifiConnected) stringResource(R.string.status_wifi_connected)
        else stringResource(R.string.status_wifi_disconnected),
        if (status.airplane) stringResource(R.string.status_airplane) else null,
        if (!modeKnown) stringResource(R.string.status_no_sim) else modeLabel,
        status.sims.mapNotNull { sim ->
            stringResource(R.string.status_sim_signal, sim.slotIndex + 1, sim.level ?: 0)
        }.joinToString("，").takeIf { it.isNotBlank() },
    ).joinToString("，")

    val labelStyle = TextStyle(shadow = Shadow(Color.Black.copy(alpha = .3f), Offset(0f, 1f), 3f))
    val wifiVisual = wifiSignalVisual(status.wifiConnected, status.wifiLevel)
    val particlePhase = chargingParticlePhase(status.charging, status.chargingInfo.watts)

    Column(modifier.testTag("status-cluster").semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.size(clusterSize).testTag("status-connectivity-ring"), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val w = size.width
                val center = Offset(w / 2, w / 2)
                val radius = w * .44f
                val ringWidth = w * .072f
                val stroke = Stroke(width = ringWidth, cap = StrokeCap.Round)
                val arcSize = Size(radius * 2, radius * 2)
                val topLeft = Offset(center.x - radius, center.y - radius)
                drawArc(Color.Black.copy(alpha = .15f), 150f, 240f, false, topLeft, arcSize,
                    style = Stroke(width = ringWidth * 1.25f, cap = StrokeCap.Round))
                drawArc(Color.White.copy(alpha = .32f), 150f, 240f, false, topLeft, arcSize, style = stroke)
                val level = status.battery
                if (level != null) {
                    drawArc(if (status.charging) ChargeGreen else Color.White,
                        150f, 240f * level / 100, false, topLeft, arcSize, style = stroke)
                }
                // 充电粒子：沿未填充的弧段流动，密度与流速随充电功率变化。
                if (status.charging && level != null) {
                    val empty = 240f * (1 - level / 100f)
                    if (empty > 8f) {
                        val watts = status.chargingInfo.watts ?: 0f
                        val count = (6 + watts / 4f).toInt().coerceIn(6, 16)
                        val dot = w * .022f
                        for (i in 0 until count) {
                            val t = (particlePhase + i / count.toFloat()) % 1f
                            val angle = 150f + 240f * level / 100f + empty * t
                            val radians = angle * PI.toFloat() / 180f
                            val point = Offset(center.x + radius * cos(radians), center.y + radius * sin(radians))
                            val fade = (1f - kotlin.math.abs(t - .5f) * 1.6f).coerceIn(0f, 1f)
                            drawCircle(ChargeGreen.copy(alpha = .18f + .62f * fade), dot * 1.5f, point)
                            drawCircle(Color.White.copy(alpha = .25f + .6f * fade), dot, point)
                        }
                    }
                }
                // 底部缺口信号点：外圈 = 卡 1，内圈 = 卡 2（半径略小、点略小）。
                status.sims.take(2).forEachIndexed { index, sim ->
                    val rowRadius = if (index == 0) radius else radius * .78f
                    val dotRadius = if (index == 0) w * .043f else w * .034f
                    val haloRadius = if (index == 0) w * .052f else w * .041f
                    val activeDots = (cellularSignalVisual(sim.level, false) as? CellularSignalVisual.Available)
                        ?.activeDots ?: 0
                    for (i in 0..4) {
                        val angle = Math.toRadians((130 - i * 20).toDouble())
                        val lit = i < activeDots
                        val dotCenter = Offset(
                            center.x + rowRadius * cos(angle).toFloat(),
                            center.y + rowRadius * sin(angle).toFloat())
                        drawCircle(Color.Black.copy(alpha = .14f), haloRadius, dotCenter)
                        drawCircle(Color.White.copy(alpha = if (lit) 1f else .3f), dotRadius, dotCenter)
                    }
                }
            }
            // 中心内容：优先级与 MiDuo 一致。
            if (wifiVisual is WifiSignalVisual.Connected) {
                Canvas(Modifier.matchParentSize()) {
                    val w = size.width
                    // 圆心略低于几何中心，弧与点才平衡（MiDuo 原注释）。
                    val origin = Offset(w / 2f, w * .615f)
                    val radii = listOf(w * .10f, w * .185f, w * .27f)
                    radii.forEachIndexed { index, wifiRadius ->
                        val wifiBounds = Offset(origin.x - wifiRadius, origin.y - wifiRadius)
                        val wifiSize = Size(wifiRadius * 2f, wifiRadius * 2f)
                        drawArc(Color.Black.copy(alpha = .18f), 220f, 100f, false, wifiBounds, wifiSize,
                            style = Stroke(w * .068f, cap = StrokeCap.Round))
                        drawArc(Color.White.copy(alpha = signalAlpha(wifiVisual.elements[index + 1])),
                            220f, 100f, false, wifiBounds, wifiSize,
                            style = Stroke(w * .052f, cap = StrokeCap.Round))
                    }
                    drawCircle(Color.Black.copy(alpha = .18f), w * .047f, origin)
                    drawCircle(Color.White.copy(alpha = signalAlpha(wifiVisual.elements[0])), w * .038f, origin)
                }
            } else if (status.airplane) {
                Icon(Icons.Rounded.AirplanemodeActive, contentDescription = null, tint = Color.White,
                    modifier = Modifier.size(18.dp))
            } else if (modeKnown) {
                Text(modeLabel, color = Color.White, fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.graphicsLayer { scaleX = .88f }, style = labelStyle)
            } else if (status.cellularLevel != null) {
                Icon(Icons.Rounded.SignalCellularAlt, contentDescription = null,
                    tint = Color.White, modifier = Modifier.size(17.dp))
            } else {
                Text("—", color = Color.White.copy(alpha = .72f), fontSize = 12.sp,
                    textAlign = TextAlign.Center, style = labelStyle)
            }
        }
        // 环下方：电量百分比（MiDuo 就是这么放的；按用户要求去掉充电时的「+」）。
        Text(status.battery?.let { "$it%" } ?: "—",
            color = Color.White.copy(alpha = .94f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, style = labelStyle)
    }
}

/** 充电时的电量弧颜色（MiDuo 是恒白）。 */
internal val ChargeGreen = Color(0xFF3DDc84)

/**
 * 充电粒子相位。
 *
 * 0..1 循环；周期随充电功率缩短（功率越大跑得越快）。
 */
@Composable
private fun chargingParticlePhase(charging: Boolean, watts: Float?): Float {
    val period = (2600f - (watts ?: 0f) * 55f).coerceIn(900f, 2600f)
    val transition = rememberInfiniteTransition(label = "charge-particles")
    val phase by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(period.toInt(), easing = LinearEasing)),
        label = "charge-particle-phase")
    return if (charging) phase else 0f
}

/**
 * 状态簇的圆环本体（Today View 的电量卡复用）。
 *
 * 与右上角状态簇同一套画法：MiDuo 原版的 150°/240° 白弧 + 底部点阵。
 */
@Composable
internal fun StatusRing(status: DeviceStatus, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val center = Offset(w / 2, w / 2)
        val radius = w * .44f
        val ringWidth = w * .072f
        val stroke = Stroke(width = ringWidth, cap = StrokeCap.Round)
        val arcSize = Size(radius * 2, radius * 2)
        val topLeft = Offset(center.x - radius, center.y - radius)
        drawArc(Color.Black.copy(alpha = .15f), 150f, 240f, false, topLeft, arcSize,
            style = Stroke(width = ringWidth * 1.25f, cap = StrokeCap.Round))
        drawArc(Color.White.copy(alpha = .32f), 150f, 240f, false, topLeft, arcSize, style = stroke)
        status.battery?.let {
            drawArc(if (status.charging) ChargeGreen else Color.White,
                150f, 240f * it / 100, false, topLeft, arcSize, style = stroke)
        }
        status.sims.take(2).forEachIndexed { index, sim ->
            val rowRadius = if (index == 0) radius else radius * .78f
            val dotRadius = if (index == 0) w * .043f else w * .034f
            val haloRadius = if (index == 0) w * .052f else w * .041f
            val activeDots = (cellularSignalVisual(sim.level, false) as? CellularSignalVisual.Available)
                ?.activeDots ?: 0
            for (i in 0..4) {
                val angle = Math.toRadians((130 - i * 20).toDouble())
                val lit = i < activeDots
                val dotCenter = Offset(
                    center.x + rowRadius * cos(angle).toFloat(),
                    center.y + rowRadius * sin(angle).toFloat())
                drawCircle(Color.Black.copy(alpha = .14f), haloRadius, dotCenter)
                drawCircle(Color.White.copy(alpha = if (lit) 1f else .3f), dotRadius, dotCenter)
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
