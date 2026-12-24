package com.mycompany.iduo

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

/**
 * 状态簇用的「系统状态栏同款」图标。
 *
 * 取用顺序（按可行性从高到低，全部在运行时解析，不把任何厂商素材拷进仓库）：
 *
 * 1. **HyperOS SystemUI 的私有资源**（首选，无许可问题）：
 *    `createPackageContext("com.android.systemui")` + `Resources.getIdentifier`，
 *    实测 HyperOS 上存在 `stat_sys_signal_0..4`（信号格，带亮/暗两色）、
 *    `ic_5g_mobiledata` / `ic_5g_plus_mobiledata`（5G 字样）、`ic_activity_up` / `ic_activity_down`（上下行箭头）。
 *    小米自有素材属小米专有，**只在运行时引用，不进仓库**，因此不产生许可问题。
 *    Android 9+ 对跨包取资源有可见性限制，是否真的能取到以真机实测为准，
 *    取不到时下面两条兜底。
 * 2. **框架公开资源**：`android.R.drawable.stat_sys_upload` / `stat_sys_download`
 *    （API 1 起就是公开的，通知区用的就是这套）。
 * 3. **全部取不到时**：调用方退回自绘（自绘只做形状兜底，不是主路径）。
 *
 * 许可口径：仓库里不保存任何从小米 SystemUI 抽出来的图像资源；
 * AOSP 素材也不拷贝，运行时从系统取。
 */
internal data class StatusIconSet(
    /** 0..4 档信号格，取不到的那档是 null。 */
    val signal: List<Drawable?>,
    val fiveG: Drawable?,
    val fiveGPlus: Drawable?,
    val activityUp: Drawable?,
    val activityDown: Drawable?,
    /** 解析来源，仅用于日志与排查。 */
    val source: String,
) {
    fun signal(level: Int?): Drawable? =
        level?.takeIf { it in signal.indices }?.let { signal[it] }
}

internal object SystemStatusIcons {
    private const val TAG = "DuoIcons"
    private const val SYSTEM_UI = "com.android.systemui"

    @Volatile
    private var cached: StatusIconSet? = null

    /** 解析一次后缓存；解析结果与进程同生命周期。 */
    fun resolve(context: Context): StatusIconSet {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: build(context.applicationContext).also { cached = it }
        }
    }

    private fun build(context: Context): StatusIconSet {
        // 跨包取 SystemUI 资源：Android 9+ 可能因包可见性被拒，这里全部兜住。
        val systemUi = runCatching { context.createPackageContext(SYSTEM_UI, 0) }
            .onFailure { Log.i(TAG, "createPackageContext 失败：${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
        val systemUiRes = systemUi?.resources
        val frameworkRes = Resources.getSystem()

        // 信号格：优先 HyperOS 的深色变体（白色图标，和簇里其它白字一致），
        // 其次普通变体，最后框架内的同名资源。
        val signal = (0..4).map { level ->
            drawable(systemUiRes, SYSTEM_UI, "stat_sys_signal_${level}_darkmode")
                ?: drawable(systemUiRes, SYSTEM_UI, "stat_sys_signal_${level}")
                ?: drawable(frameworkRes, "android", "stat_sys_signal_${level}")
        }
        val fiveG = drawable(systemUiRes, SYSTEM_UI, "ic_5g_mobiledata")
        val fiveGPlus = drawable(systemUiRes, SYSTEM_UI, "ic_5g_plus_mobiledata")
        val up = drawable(systemUiRes, SYSTEM_UI, "ic_activity_up")
            ?: frameworkDrawable(context, android.R.drawable.stat_sys_upload)
        val down = drawable(systemUiRes, SYSTEM_UI, "ic_activity_down")
            ?: frameworkDrawable(context, android.R.drawable.stat_sys_download)

        val source = buildString {
            append(if (systemUiRes != null) "systemui" else "no-systemui")
            append(if (signal.any { it != null }) "+signal" else "")
            append(if (fiveG != null) "+5g" else "")
            append(if (up != null) "+arrows" else "")
        }
        Log.i(TAG, "图标解析：source=$source signal=${signal.count { it != null }}/5 5G=${fiveG != null} " +
            "5G+=${fiveGPlus != null} up=${up != null} down=${down != null}")
        Log.i(TAG, "图标细节：signal=${signal.map { it?.intrinsicWidth ?: 0 }}" +
            " 5g=${fiveG?.intrinsicWidth}x${fiveG?.intrinsicHeight}" +
            " up=${up?.intrinsicWidth}x${up?.intrinsicHeight}")
        return StatusIconSet(signal, fiveG, fiveGPlus, up, down, source)
    }

    private fun drawable(res: Resources?, pkg: String, name: String): Drawable? {
        if (res == null) return null
        return runCatching {
            val id = res.getIdentifier(name, "drawable", pkg)
            if (id == 0) null else res.getDrawable(id, null)
        }.getOrNull()
    }

    private fun frameworkDrawable(context: Context, id: Int): Drawable? =
        runCatching { context.getDrawable(id) }.getOrNull()
}

/**
 * 画一个运行时解析到的系统图标。
 *
 * - 不做整体 tint 覆盖，除非调用方明确给了 [tint]（单色图标才 tint）；
 *   信号格这类自带亮/暗两色的图标保持原色，避免把层次压平。
 * - 按图标自身宽高比渲染，不拉伸。
 */
@Composable
internal fun SystemIcon(
    drawable: Drawable?,
    modifier: Modifier = Modifier,
    height: Dp,
    tint: Color? = null,
    alpha: Float = 1f,
) {
    if (drawable == null) return
    val density = LocalDensity.current
    val heightPx = with(density) { height.toPx() }.roundToInt().coerceAtLeast(1)
    val intrinsicWidth = drawable.intrinsicWidth.takeIf { it > 0 } ?: 24
    val intrinsicHeight = drawable.intrinsicHeight.takeIf { it > 0 } ?: 24
    val widthPx = (heightPx * intrinsicWidth.toFloat() / intrinsicHeight).roundToInt().coerceAtLeast(1)
    val bitmap = remember(drawable, widthPx, heightPx, tint) {
        val copy = drawable.constantState?.newDrawable()?.mutate() ?: drawable.mutate()
        if (tint != null) copy.setTint(tint.toArgb())
        val created = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        copy.setBounds(0, 0, widthPx, heightPx)
        copy.draw(Canvas(created))
        created.asImageBitmap()
    }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = modifier.size(with(density) { widthPx.toDp() }, height),
        alpha = alpha,
    )
}
