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
import android.provider.Settings
import android.telephony.SignalStrength
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

data class DeviceStatus(
    val battery: Int? = null,
    val charging: Boolean = false,
    val wifiConnected: Boolean = false,
    val wifiLevel: Int? = null,
    val cellularLevel: Int? = null,
    val airplane: Boolean = false,
    /** 双卡（及多卡）各自的信号与制式；没有授权时为空。 */
    val sims: List<SimStatus> = emptyList(),
    /** 是否拿到了 READ_PHONE_STATE；拿不到时只显示能公开读取的信息。 */
    val phoneStateGranted: Boolean = false,
) {
    /** 有卡时取数据卡优先的制式。 */
    val primaryNetworkMode: NetworkMode
        get() = sims.firstOrNull { it.level != null || it.networkMode != NetworkMode.NONE }?.networkMode
            ?: if (sims.isEmpty()) NetworkMode.UNKNOWN else NetworkMode.NONE
    val dualSim: Boolean get() = sims.size > 1
}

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
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = updateConnection()
        override fun onLost(network: Network) = updateConnection()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = updateConnection()
    }
    private val phoneCallback = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
        override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
            mutable.update { it.copy(cellularLevel = signalStrength.level.coerceIn(0, 4)) }
            refreshSims()
        }
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val charge = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                mutable.update { it.copy(battery = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null,
                    charging = charge == BatteryManager.BATTERY_STATUS_CHARGING || charge == BatteryManager.BATTERY_STATUS_FULL) }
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
    }

    @Suppress("DEPRECATION")
    private fun updateConnection() {
        val caps = runCatching { connection.getNetworkCapabilities(connection.activeNetwork) }.getOrNull()
        val info = (caps?.transportInfo as? WifiInfo) ?: runCatching { wifi.connectionInfo }.getOrNull()
        val connected = info?.supplicantState == SupplicantState.COMPLETED || caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val level = info?.rssi?.takeIf { connected && it > -127 }?.let { WifiManager.calculateSignalLevel(it, 5) }
        val airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        mutable.update { it.copy(wifiConnected = connected, wifiLevel = level, airplane = airplane) }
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
        val active = runCatching { subscriptions?.activeSubscriptionInfoList }.getOrNull().orEmpty()
        val sims = active.mapNotNull { info ->
            val manager = runCatching { phone.createForSubscriptionId(info.subscriptionId) }.getOrNull() ?: return@mapNotNull null
            val level = runCatching { manager.signalStrength?.level }.getOrNull()?.coerceIn(0, 4)
            val mode = networkMode(manager)
            SimStatus(info.simSlotIndex, info.subscriptionId, level, mode)
        }.sortedBy { it.slotIndex }
        mutable.update { it.copy(sims = sims, phoneStateGranted = true,
            cellularLevel = sims.firstOrNull { it.level != null }?.level ?: it.cellularLevel) }
    }

    private fun hasPhoneStatePermission(): Boolean =
        context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun networkMode(manager: TelephonyManager): NetworkMode {
        val type = runCatching { manager.dataNetworkType }.getOrNull() ?: return NetworkMode.UNKNOWN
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

    override fun onStop(owner: LifecycleOwner) {
        if (networkRegistered) runCatching { connection.unregisterNetworkCallback(networkCallback) }
        if (phoneRegistered) runCatching { phone.unregisterTelephonyCallback(phoneCallback) }
        if (receiverRegistered) runCatching { context.unregisterReceiver(receiver) }
        networkRegistered = false; phoneRegistered = false; receiverRegistered = false
    }
}

/** 只保留订阅号，不暴露卡号等敏感信息。 */
internal fun SubscriptionInfo.safeSlotIndex(): Int = runCatching { simSlotIndex }.getOrDefault(0)
