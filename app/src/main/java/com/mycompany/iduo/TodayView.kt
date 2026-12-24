package com.mycompany.iduo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 负一页的 Today View 卡片区。
 *
 * 结构按 iPhone Duo 展开态最左列来：顶部固定 Spotlight 搜索栏，下面先是「今天」的概览卡片，
 * 再往下才是应用入口网格。卡片规格（圆角玻璃卡 + 4 列网格里的 2×2 卡片位）借鉴
 * MiDuo v1.0.2 的 Today View 卡片（MIT，含上游 DuoLauncher 版权署名），
 * 但内容只用我们手上有真实数据的两张：时钟日期与电量网络。
 *
 * 天气、当天日程、地图这三张卡需要额外的定位/日历权限与数据源，本轮不做，
 * 避免拿假数据充数；卡片行本身是横滑的，后续加卡不影响布局。
 */
@Composable
internal fun TodayViewRow(status: DeviceStatus, modifier: Modifier = Modifier) {
    LazyRow(modifier.fillMaxWidth().testTag("today-view-row"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 4.dp)) {
        item("today-clock") { TodayClockCard() }
        item("today-battery") { TodayBatteryCard(status) }
    }
}

/** 今天的概览卡片外壳：玻璃底 + 细描边，和负一页其它内容同一套材质。 */
@Composable
private fun TodayCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier
        .clip(RoundedCornerShape(20.dp))
        .background(Glass.copy(alpha = .34f))
        .border(1.dp, Color.White.copy(alpha = .26f), RoundedCornerShape(20.dp))
        .padding(horizontal = 14.dp, vertical = 10.dp)) {
        content()
    }
}

/** 时钟日期卡：时间、星期与日期，都来自设备本地时间。 */
@Composable
private fun TodayClockCard() {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(1000L)
        }
    }
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA) }
    val clockDescription = stringResource(R.string.today_card_clock_desc)
    TodayCard(Modifier.width(158.dp).height(96.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
            Text(now.format(timeFormatter), color = Color.White, fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Clip)
            Text(now.format(dateFormatter), color = Color.White.copy(alpha = .82f), fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Clip,
                modifier = Modifier.semantics { contentDescription = clockDescription })
        }
    }
}

/** 电量卡：圆环画法与右上角状态簇一致，中心写电量百分比，下面写制式与双卡。 */
@Composable
private fun TodayBatteryCard(status: DeviceStatus) {
    val modeLabel = networkModeLabel(status.primaryNetworkMode)
    val batteryText = status.battery?.let {
        stringResource(R.string.status_battery_percent_short, it)
    } ?: "—"
    val simText = status.sims.mapNotNull { sim ->
        sim.level?.let { stringResource(R.string.status_sim_signal, sim.slotIndex + 1, it) }
    }.joinToString("，")
    TodayCard(Modifier.width(158.dp).height(96.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                StatusRing(status, Modifier.size(52.dp))
                Text(batteryText, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Clip)
            }
            Column(Modifier.padding(start = 10.dp)) {
                Text(modeLabel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Clip)
                Text(simText.ifBlank { stringResource(R.string.status_no_sim) },
                    color = Color.White.copy(alpha = .82f), fontSize = 10.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
