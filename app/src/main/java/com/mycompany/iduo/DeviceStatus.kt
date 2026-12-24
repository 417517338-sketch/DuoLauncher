package com.mycompany.iduo

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.Settings
import android.telephony.SignalStrength
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import android.net.TrafficStats
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 单张 SIM 的信号与网络制式。 */
data class SimStatus(
    val slotIndex: Int,
    val subscriptionId: Int,
    /** 0..4，null 表示读不到。 */
    val level: Int?,
    val networkMode: NetworkMode,
)

/** 网络制式。5G_PLUS 表示 5G 且开启了载波聚合（MIUI 状态栏的「5G+」）。 */
enum class NetworkMode { NONE, TWO_G, THREE_G, FOUR_G, FIVE_G, FIVE_G_PLUS, UNKNOWN }

/**
 * 充电信息：功率、档位与电流。
 *
 * 全部来自 ACTION_BATTERY_CHANGED，无需任何权限。
 */
data class ChargingInfo(
    /** 充电功率（瓦）。电流 × 电压算出来，读不到就是 null。 */
    val watts: Float? = null,
    /** 快充档位：功率达到阈值才算，不看图标。 */
    val fast: Boolean = false,
    /** 瞬时电流（毫安），负值表示在放电。 */
    val milliAmp: Int? = null,
)

data class DeviceStatus(
    val battery: Int? = null,
    val charging: Boolean = false,
    val chargingInfo: ChargingInfo = ChargingInfo(),
    val wifiConnected: Boolean = false,
    val wifiLevel: Int? = null,
    /** WiFi 协商速率（Mbps），来自 WifiManager.linkSpeed。 */
    val wifiMbps: Int? = null,
    val cellularLevel: Int? = null,
    val airplane: Boolean = false,
    /** 双卡（及多卡）各自的信号与制式；没有授权时为空。 */
    val sims: List<SimStatus> = emptyList(),
    /** 是否拿到了 READ_PHONE_STATE；拿不到时只显示能公开读取的信息。 */
    val phoneStateGranted: Boolean = false,
    /** 上行速率（字节/秒），由 TrafficStats 前后采样做差得到。 */
    val uploadBytesPerSecond: Long = 0L,
    /** 下行速率（字节/秒）。 */
    val downloadBytesPerSecond: Long = 0L,
) {
    /** 有卡时取数据卡优先的制式。 */
    val primaryNetworkMode: NetworkMode
        get() = sims.firstOrNull { it.level != null || it.networkMode != NetworkMode.NONE }?.networkMode
            ?: if (sims.isEmpty()) NetworkMode.UNKNOWN else NetworkMode.NONE
    val dualSim: Boolean get() = sims.size > 1
    /** 有流量时箭头才点亮。 */
    val hasUpload: Boolean get() = uploadBytesPerSecond > TRAFFIC_FLOOR_BYTES_PER_SECOND
    val hasDownload: Boolean get() = downloadBytesPerSecond > TRAFFIC_FLOOR_BYTES_PER_SECOND
}

/** 低于这个速率就当作没流量，箭头置灰。 */
internal const val TRAFFIC_FLOOR_BYTES_PER_SECOND = 1024L

/** 快充判定阈值（瓦）。充电功率达到这个量级才显示双闪电。 */
internal const val FAST_CHARGE_WATTS = 20f

/** 流量采样窗口（毫秒）。 */
internal const val TRAFFIC_SAMPLE_MILLIS = 2000L

/** ACTION_BATTERY_CHANGED 里的瞬时电流 extra（微安）。公开 SDK 没有这个常量。 */
private const val EXTRA_CURRENT_NOW = "android.os.extra.CURRENT_NOW"

/** ACTION_BATTERY_CHANGED 里的累计充电量 extra（微安时）。公开 SDK 没有这个常量。 */
private const val EXTRA_CHARGE_COUNTER = "charge_counter"

/** Observe only while visible. No location, phone-state, or notification access required. */
class DeviceStatusMonitor(private val context: Context) : DefaultLifecycleObserver {
    private val connection = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val phone = context.applicationContext.getSystemService(TelephonyManager::class.java)
    private val subscriptions = context.applicationContext.getSystemService(SubscriptionManager::class.java)
    private val mutable = MutableStateFlow(DeviceStatus())
    val state = mutable.asStateFlow()
    private var networkRegistered = false
    private var phoneRegistered = false
    private var receiverRegistered = false
    private var simRefreshed = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var trafficJob: Job? = null
    private var lastChargeCounter = -1
    private var lastChargeAt = 0L
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = updateConnection()
        override fun onLost(network: Network) = updateConnection()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = updateConnection()
    }
    private val phoneCallback = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
            val (asu, family) = asuAndFamily(signalStrength)
            val level = resolveSignalLevel(
                miuiSignalLevel(signalStrength),
                asu,
                family,
                runCatching { signalStrength.level }.getOrNull(),
                null)
            mutable.update { it.copy(cellularLevel = level?.coerceIn(0, 4)) }
            refreshSims()
        }
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val charge = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                // 充电功率 = 电流 × 电压。API 31 起这个 extra 的单位是微安。
                val currentUa = intent.getIntExtra(EXTRA_CURRENT_NOW, Int.MIN_VALUE)
                val milliAmp = if (currentUa == Int.MIN_VALUE) null else currentUa / 1000
                val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
                val charging = charge == BatteryManager.BATTERY_STATUS_CHARGING ||
                    charge == BatteryManager.BATTERY_STATUS_FULL
                val watts = if (currentUa != Int.MIN_VALUE && voltageMv > 0) {
                    (currentUa.toLong() * voltageMv / 1_000_000.0).toFloat().takeIf { it > 0f }
                } else null
                mutable.update { it.copy(battery = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null,
                    charging = charging,
                    chargingInfo = ChargingInfo(
                        watts = watts,
                        fast = charging && (watts ?: 0f) >= FAST_CHARGE_WATTS,
                        milliAmp = milliAmp)) }
            }
            updateConnection()
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(WifiManager.RSSI_CHANGED_ACTION)
        })
        receiverRegistered = true
        networkRegistered = runCatching { connection.registerDefaultNetworkCallback(networkCallback); true }.getOrDefault(false)
        phoneRegistered = runCatching { phone.registerTelephonyCallback(context.mainExecutor, phoneCallback); true }.getOrDefault(false)
        mutable.update { it.copy(cellularLevel = runCatching { phone.signalStrength?.level }.getOrNull()) }
        updateConnection()
        refreshSims()
        startTrafficSampling()
    }

    @Suppress("DEPRECATION")
    private fun updateConnection() {
        val caps = runCatching { connection.getNetworkCapabilities(connection.activeNetwork) }.getOrNull()
        val info = (caps?.transportInfo as? WifiInfo) ?: runCatching { wifi.connectionInfo }.getOrNull()
        val connected = info?.supplicantState == SupplicantState.COMPLETED || caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val level = info?.rssi?.takeIf { connected && it > -127 }?.let { WifiManager.calculateSignalLevel(it, 5) }
        // linkSpeed 是协商速率（Mbps），只需要 ACCESS_WIFI_STATE，不必申请定位。
        val mbps = info?.linkSpeed?.takeIf { connected && it > 0 }
        val airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        mutable.update { it.copy(wifiConnected = connected, wifiLevel = level, wifiMbps = mbps, airplane = airplane) }
    }

    /**
     * 上下行速率：TrafficStats 的整机计数前后采样做差。
     *
     * TrafficStats 的 total 计数是设备级的，不需要额外权限；系统大约每几秒刷新一次，
     * 所以这里按 2 秒窗口采样，箭头只表示「有流量在跑」，不做精细速率承诺。
     */
    private fun startTrafficSampling() {
        if (trafficJob != null) return
        trafficJob = scope.launch {
            var lastRx = TrafficStats.getTotalRxBytes()
            var lastTx = TrafficStats.getTotalTxBytes()
            while (isActive) {
                delay(TRAFFIC_SAMPLE_MILLIS)
                val rx = TrafficStats.getTotalRxBytes()
                val tx = TrafficStats.getTotalTxBytes()
                val down = ((rx - lastRx) * 1000L / TRAFFIC_SAMPLE_MILLIS).coerceAtLeast(0L)
                val up = ((tx - lastTx) * 1000L / TRAFFIC_SAMPLE_MILLIS).coerceAtLeast(0L)
                android.util.Log.d("DuoTraffic", "down=$down up=$up (rx=$rx tx=$tx)")
                mutable.update { it.copy(downloadBytesPerSecond = down, uploadBytesPerSecond = up) }
                lastRx = rx
                lastTx = tx
                updateChargingRate()
                // 信号格会随基站切换变化，采样窗口里顺手刷新一次双卡状态。
                refreshSims()
            }
        }
    }

    /**
     * 充电功率：优先用瞬时电流 × 电压；这台机器不报电流时，用充电计数器的增长速率 × 电压。
     *
     * 充电计数器（BATTERY_PROPERTY_CHARGE_COUNTER / EXTRA_CHARGE_COUNTER）是累计充电量，
     * 对时间求导就是充电电流，与电压相乘得到功率，同样不需要任何权限。
     */
    private fun updateChargingRate() {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return
        val counter = intent.getIntExtra(EXTRA_CHARGE_COUNTER, -1)
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        if (counter <= 0 || voltageMv <= 0) return
        val now = SystemClock.elapsedRealtime()
        val previous = lastChargeCounter
        val previousAt = lastChargeAt
        lastChargeCounter = counter
        lastChargeAt = now
        if (previous <= 0 || previousAt <= 0L || now <= previousAt) return
        val hours = (now - previousAt) / 3_600_000f
        if (hours <= 0f) return
        val mahPerHour = (counter - previous) / hours
        val watts = mahPerHour / 1000f * (voltageMv / 1000f)
        mutable.update { current ->
            val existing = current.chargingInfo.watts
            val merged = when {
                existing != null && existing > 0f -> existing
                else -> watts
            }
            current.copy(chargingInfo = current.chargingInfo.copy(
                watts = merged.takeIf { it > 0f },
                fast = current.charging && (merged.takeIf { it > 0f } ?: 0f) >= FAST_CHARGE_WATTS))
        }
    }

    /**
     * 读取每张 SIM 的信号与网络制式。
     *
     * 订阅列表需要 READ_PHONE_STATE（运行时危险权限，启动器无法自行弹窗），拿不到时保持空列表，
     * 界面降级为「网络制式未知」，不崩溃也不整列表丢失。
     */
    @SuppressLint("MissingPermission")
    private fun refreshSims() {
        if (!hasPhoneStatePermission()) {
            if (simRefreshed) return
            simRefreshed = true
            mutable.update { it.copy(sims = emptyList(), phoneStateGranted = false) }
            return
        }
        simRefreshed = true
        // 激活 + 全部两份都取：插着卡但订阅被停用的那张（副卡关数据）只在 all 里，
        // 只取 active 会让第二张卡整行消失。
        // 注意 `getAllSubscriptionInfoList()` 是 API 34 才有的，低版本退回 `getAccessibleSubscriptionInfoList()`。
        val subs = runCatching {
            val active = subscriptions?.activeSubscriptionInfoList.orEmpty()
            val all = if (android.os.Build.VERSION.SDK_INT >= 34) {
                runCatching { subscriptions?.allSubscriptionInfoList }.getOrNull().orEmpty()
            } else {
                runCatching { subscriptions?.accessibleSubscriptionInfoList }.getOrNull().orEmpty()
            }
            (active + all).distinctBy { it.subscriptionId }.sortedBy { it.simSlotIndex }
        }.getOrDefault(emptyList())
        val sims = subs.mapNotNull { info ->
            val manager = runCatching { phone.createForSubscriptionId(info.subscriptionId) }.getOrNull()
                ?: return@mapNotNull null
            val level = signalLevelOf(manager)
            val mode = networkMode(manager)
            SimStatus(info.simSlotIndex, info.subscriptionId, level, mode)
        }
        val modemCount = activeModemCount()
        if (sims.size < modemCount) {
            // 有调制解调器槽位但没读到订阅：多半是那张卡没插或没激活，按口径不画。
            android.util.Log.d("DuoSignal", "订阅数=${sims.size} 调制解调器槽位=$modemCount")
        }
        mutable.update { it.copy(sims = sims.sortedBy { sim -> sim.slotIndex }, phoneStateGranted = true,
            cellularLevel = sims.firstOrNull { sim -> sim.level != null }?.level ?: it.cellularLevel) }
    }

    /**
     * 取某张订阅的信号格数（0..4）。
     *
     * 口径（按可获取性排序）：
     * 1. 厂商自己的档位（HyperOS 的 `miuiLevel`）——只有在系统侧扩展框架里才存在，
     *    第三方进程里读不到（实测本机运行时类是原版 AOSP `CellSignalStrengthNr`，无该字段）；
     * 2. **3GPP 标准 ASU 映射**——公开 API `CellSignalStrength.getAsuLevel()`，
     *    这是最可靠的一条：本机实测 ASU = 40/41（NR），平台给的旧版 `level = 1` 明显偏小；
     * 3. 平台 `SignalStrength.getLevel()`；
     * 4. dBm 折算兜底。
     */
    @SuppressLint("MissingPermission")
    private fun signalLevelOf(manager: TelephonyManager): Int? {
        val strength = runCatching { manager.signalStrength }.getOrNull() ?: return null
        val miui = miuiSignalLevel(strength)
        val platform = runCatching { strength.level }.getOrNull()
        val (asu, family) = asuAndFamily(strength)
        val dbm = runCatching {
            strength.cellSignalStrengths
                ?.mapNotNull { cell -> runCatching { cell.dbm }.getOrNull() }
                ?.filter { it in -160..-30 }
                ?.maxOrNull()
        }.getOrNull()
        val resolved = resolveSignalLevel(miui, asu, family, platform, dbm)
        android.util.Log.d("DuoSignal",
            "sub=${manager.subscriptionId} miui=$miui asu=$asu/$family platform=$platform dbm=$dbm -> $resolved")
        return resolved
    }

    /** 取主小区的 ASU 级（3GPP 定义）与制式族，公开 API。 */
    private fun asuAndFamily(strength: SignalStrength): Pair<Int?, String> {
        val cell = runCatching { strength.cellSignalStrengths?.firstOrNull() }.getOrNull()
            ?: return null to "OTHER"
        val asu = runCatching { cell.asuLevel }.getOrNull()
        val family = when (cell.javaClass.simpleName) {
            "CellSignalStrengthNr" -> "NR"
            "CellSignalStrengthLte" -> "LTE"
            "CellSignalStrengthWcdma", "CellSignalStrengthGsm", "CellSignalStrengthCdma" -> "GSM"
            else -> "OTHER"
        }
        return asu to family
    }

    /** 厂商（HyperOS）自己算的档位，公开 SDK 里没有，反射取。取不到返回 null。 */
    private fun miuiSignalLevel(strength: SignalStrength): Int? = runCatching {
        val cells = strength.cellSignalStrengths ?: return null
        var best: Int? = null
        for (cell in cells) {
            val cls = cell.javaClass
            val value = runCatching {
                val method = cls.methods.firstOrNull { it.name == "getMiuiLevel" && it.parameterCount == 0 }
                if (method != null) {
                    method.invoke(cell) as? Int
                } else {
                    val field = cls.declaredFields.firstOrNull { it.name == "miuiLevel" || it.name == "mMiuiLevel" }
                        ?: cls.fields.firstOrNull { it.name == "miuiLevel" || it.name == "mMiuiLevel" }
                    field?.let { f ->
                        f.isAccessible = true
                        f.get(cell) as? Int
                    }
                }
            }.onFailure { error ->
                android.util.Log.d("DuoSignal", "读取厂商档位失败 ${cls.name}: ${error.javaClass.simpleName}: ${error.message}")
            }.getOrNull()
            if (value == null) describeSignalClass(cls)
            if (value != null && value in 0..4) best = maxOf(best ?: 0, value)
        }
        best
    }.getOrNull()

    /** 诊断：把这个信号类里跟「档位」有关的成员名打出来，便于找到厂商字段的真实名字。 */
    private val describedClasses = mutableSetOf<String>()
    private fun describeSignalClass(cls: Class<*>) {
        if (!describedClasses.add(cls.name)) return
        val fields = cls.declaredFields.map { it.name }.filter { it.contains("level", true) || it.contains("miui", true) }
        val methods = cls.methods.map { it.name }.distinct()
            .filter { it.contains("level", true) || it.contains("miui", true) }
        android.util.Log.d("DuoSignal", "信号类 ${cls.name} 字段=$fields 方法=$methods")
    }

    /** 调制解调器槽位数（双卡双待是 2）。取不到按 0 处理。 */
    private fun activeModemCount(): Int = runCatching {
        val method = TelephonyManager::class.java.getMethod("getActiveModemCount")
        (method.invoke(phone) as? Int) ?: 0
    }.getOrDefault(0)

    private fun hasPhoneStatePermission(): Boolean =
        context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    /**
     * 网络制式判定。
     *
     * 口径与 MiDuo v1.0.2 `StatusSignalMapping.kt` 的 `cellularTechnology(networkType, overrideNetworkType)`
     * 一致：先看 TelephonyDisplayInfo 的 overrideNetworkType（NR_NSA / NR_ADVANCED / NR_NSA_MMWAVE
     * 记 5G，LTE_CA / LTE_ADVANCED_PRO 记 4G），再看 dataNetworkType。
     * 我们在这之上多一档「5G+」：NR 且开启载波聚合，对应 MIUI 状态栏的 5G+。
     */
    @SuppressLint("MissingPermission")
    private fun networkMode(manager: TelephonyManager): NetworkMode {
        val type = runCatching { manager.dataNetworkType }.getOrNull() ?: return NetworkMode.UNKNOWN
        val override = overrideNetworkType(manager)
        if (override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
            override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED ||
            override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE
        ) return if (isCarrierAggregating(manager)) NetworkMode.FIVE_G_PLUS else NetworkMode.FIVE_G
        if (override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA ||
            override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO
        ) return NetworkMode.FOUR_G
        return when (type) {
            TelephonyManager.NETWORK_TYPE_NR ->
                if (isCarrierAggregating(manager)) NetworkMode.FIVE_G_PLUS else NetworkMode.FIVE_G
            TelephonyManager.NETWORK_TYPE_LTE -> NetworkMode.FOUR_G
            TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSPA,
            TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_TD_SCDMA -> NetworkMode.THREE_G
            TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_GPRS,
            TelephonyManager.NETWORK_TYPE_CDMA -> NetworkMode.TWO_G
            else -> NetworkMode.UNKNOWN
        }
    }

    /** 载波聚合是隐藏 API，取不到就按普通 5G 显示。 */
    private fun isCarrierAggregating(manager: TelephonyManager): Boolean = runCatching {
        val method = TelephonyManager::class.java.getMethod("isUsingCarrierAggregation")
        method.invoke(manager) as? Boolean ?: false
    }.getOrDefault(false)

    /** TelephonyDisplayInfo 是系统 API，公开 SDK 里没有，用反射取运营商覆盖的网络类型。 */
    private fun overrideNetworkType(manager: TelephonyManager): Int? = runCatching {
        val display = TelephonyManager::class.java.getMethod("getTelephonyDisplayInfo").invoke(manager)
        display?.javaClass?.getMethod("getOverrideNetworkType")?.invoke(display) as? Int
    }.getOrNull()

    override fun onStop(owner: LifecycleOwner) {
        if (networkRegistered) runCatching { connection.unregisterNetworkCallback(networkCallback) }
        if (phoneRegistered) runCatching { phone.unregisterTelephonyCallback(phoneCallback) }
        if (receiverRegistered) runCatching { context.unregisterReceiver(receiver) }
        trafficJob?.cancel()
        trafficJob = null
        networkRegistered = false; phoneRegistered = false; receiverRegistered = false
    }
}

/** 只保留订阅号，不暴露卡号等敏感信息。 */
internal fun SubscriptionInfo.safeSlotIndex(): Int = runCatching { simSlotIndex }.getOrDefault(0)

/**
 * 信号档位归一化（纯函数，便于单测）。
 *
 * 优先级：厂商档位（HyperOS 的 `miuiLevel`）→ **3GPP 标准 ASU 映射** → 平台 `SignalStrength.level` → dBm 折算。
 *
 * 为什么不能直接用平台的 `SignalStrength.getLevel()`：本机（小米 18 Fold / HyperOS）上它给的是
 * 旧版 ASU 映射结果，`parametersUseForLevel = 0`，实测 ASU = 40/41（NR，SS-RSRP ≈ -100 dBm）时
 * 平台仍返回 `level = 1`，会把接近满格的信号画成 1 格；而系统状态栏（厂商自己的 `miuiLevel = 4`）是 4 格。
 * 厂商字段只存在于系统侧的扩展框架，第三方进程读不到（运行时类是原版 AOSP `CellSignalStrengthNr`），
 * 所以退到公开 API `getAsuLevel()` + 3GPP 标准阈值折算。
 */
internal fun resolveSignalLevel(
    miuiLevel: Int?,
    asuLevel: Int?,
    family: String,
    platformLevel: Int?,
    dbm: Int?,
): Int? {
    miuiLevel?.takeIf { it in 0..4 }?.let { return it }
    asuLevel?.let { asu ->
        if (asu <= 0) return 0
        return when (family) {
            // 3GPP TS 38.133：NR ASU 0..97。
            "NR" -> when {
                asu >= 80 -> 4
                asu >= 55 -> 3
                asu >= 30 -> 2
                else -> 1
            }
            // LTE ASU 0..97。
            "LTE" -> when {
                asu >= 75 -> 4
                asu >= 50 -> 3
                asu >= 25 -> 2
                else -> 1
            }
            // GSM/WCDMA ASU 0..31。
            else -> (asu / 7).coerceIn(0, 4)
        }
    }
    platformLevel?.takeIf { it in 0..4 }?.let { return it }
    dbm?.let { return dbmToBars(it) }
    return null
}

/** dBm 折算成 0..4 格，按常见的 NR/LTE 阈值。 */
internal fun dbmToBars(dbm: Int): Int = when {
    dbm >= -80 -> 4
    dbm >= -90 -> 3
    dbm >= -100 -> 2
    dbm >= -110 -> 1
    else -> 0
}
