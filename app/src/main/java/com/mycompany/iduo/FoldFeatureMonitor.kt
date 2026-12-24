package com.mycompany.iduo

import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 采集 Jetpack WindowManager 的折叠特征与当前窗口尺寸。
 *
 * 沿用 [DeviceStatusMonitor] 的既有状态流架构：onStart 订阅、onStop 取消，
 * 界面上只保留最新一次快照。折叠特征只用于判定「外屏 / 内屏摊平 / 内屏半折」，
 * 桌面页数由 [resolveFoldPosture] 结合朝向与宽度得出。
 */
class FoldFeatureMonitor(private val activity: ComponentActivity) : DefaultLifecycleObserver {
    private val tracker = WindowInfoTracker.getOrCreate(activity)
    private val mutable = MutableStateFlow(FoldSnapshot())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var maxWidthDp = 0f

    override fun onStart(owner: LifecycleOwner) {
        // 窗口尺寸先同步取一次，避免首次布局用不到真实宽度。
        refreshWindowSize()
        if (job != null) return
        job = activity.lifecycleScope.launch {
            tracker.windowLayoutInfo(activity).collect { layout ->
                val feature = layout.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                mutable.update { it.copy(feature = feature.toFoldFeatureState()) }
                refreshWindowSize()
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        job?.cancel()
        job = null
    }

    /** 窗口尺寸用于区分内屏竖持 / 横持，也用于日志取证。 */
    private fun refreshWindowSize() {
        val bounds = runCatching { activity.windowManager.currentWindowMetrics.bounds }.getOrNull() ?: return
        val density = activity.resources.displayMetrics.density
        if (density <= 0f) return
        val widthDp = bounds.width() / density
        val heightDp = bounds.height() / density
        if (widthDp > maxWidthDp) maxWidthDp = widthDp
        // androidx.window 不给折叠角度，这里用「窗口宽度相对历史最大宽度的收缩比」近似折叠进度：
        // 展开时收缩比为 0，合拢过程中窗口变窄，比值上升，桌面据此做玻璃过渡。
        val target = if (maxWidthDp > 0f) ((maxWidthDp - widthDp) / maxWidthDp).coerceIn(0f, 1f) else 0f
        mutable.update {
            it.copy(windowWidthDp = widthDp, windowHeightDp = heightDp,
                maxWindowWidthDp = maxWidthDp, foldAmountTarget = target)
        }
    }
}

/** androidx.window 1.5.1 的 FoldingFeature 没有 isFlat 属性，flat 由 state 推导。 */
private fun FoldingFeature?.toFoldFeatureState(): FoldFeatureState = when (this?.state) {
    FoldingFeature.State.FLAT -> FoldFeatureState.FLAT
    FoldingFeature.State.HALF_OPENED -> FoldFeatureState.HALF_OPENED
    else -> FoldFeatureState.NONE
}
