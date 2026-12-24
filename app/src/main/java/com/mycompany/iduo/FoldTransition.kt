package com.mycompany.iduo

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import kotlin.math.abs

/**
 * 我们自己的折叠标定。
 *
 * MiDuo v1.0.2 的 `GlassProjectionMath.opticalTilt` 用的是铰链角度传感器（Sensor.TYPE_HINGE_ANGLE），
 * 它的 174° / 0.68 与 +5° / +1° 是在那台机器上标定的。我们走公开的 androidx.window
 * `FoldingFeature`，拿不到角度，只能用「窗口宽度相对历史最大宽度的收缩比」当折叠进度，
 * 量纲完全不同，所以这里自己定义一套标定，并把换算写进单元测试，跑偏了能立刻发现。
 *
 * 语义：
 * - `foldAmount` = 0 表示完全摊平，1 表示完全合拢。
 * - 内屏铰链从 180°（摊平）走到 0°（合拢），可用行程约 168°；外屏只有一半行程（约 96°）。
 * - 投影倾角上限 85°，与移植过来的 shader 一致（超过会有透视奇异点）。
 */
internal object DuoFoldCalibration {
    /** 内屏铰链可用行程（度）。摊平 180°，留 12° 余量避免奇异点。 */
    const val INNER_SWEEP_DEGREES = 168f

    /** 外屏铰链可用行程（度）。 */
    const val OUTER_SWEEP_DEGREES = 96f

    /** 投影倾角上限（度）。 */
    const val MAX_TILT_DEGREES = 85f

    /** 起点偏置（度），让完全合拢时仍保留一点立体感。 */
    const val TILT_BIAS_DEGREES = 3f

    /**
     * 折叠进度 → 投影倾角（度）。
     *
     * 线性映射到行程角，再夹到 [MAX_TILT_DEGREES]。
     */
    fun tiltDegrees(foldAmount: Float, inner: Boolean): Float {
        if (!foldAmount.isFinite()) return 0f
        val amount = foldAmount.coerceIn(0f, 1f)
        val sweep = if (inner) INNER_SWEEP_DEGREES else OUTER_SWEEP_DEGREES
        return (amount * sweep + TILT_BIAS_DEGREES).coerceAtMost(MAX_TILT_DEGREES)
    }

    /**
     * 折叠进度 → 移植过来的 `opticalTilt` 需要的归一化量。
     *
     * 那个函数的入参是「铰链角扫掠的比例」（0..1 对应 174°），我们把自家行程折算过去，
     * 这样 shader 侧一行都不用改。
     */
    fun amountForOpticalTilt(foldAmount: Float, inner: Boolean): Float {
        if (!foldAmount.isFinite()) return 0f
        val amount = foldAmount.coerceIn(0f, 1f)
        val sweep = if (inner) INNER_SWEEP_DEGREES else OUTER_SWEEP_DEGREES
        return (amount * sweep) / OPTICAL_TILT_SWEEP_DEGREES
    }

    /** MiDuo 那套 `opticalTilt` 归一化用的扫掠角。 */
    const val OPTICAL_TILT_SWEEP_DEGREES = 174f

    /** 兜底分支（API 31/32）用的模糊半径（dp）。 */
    fun fallbackBlurDp(foldAmount: Float): Float {
        if (!foldAmount.isFinite()) return 0f
        return (foldAmount.coerceIn(0f, 1f) * 6f)
    }

    /** 兜底分支的横向压缩比例。 */
    fun fallbackScaleX(foldAmount: Float): Float {
        if (!foldAmount.isFinite()) return 1f
        return 1f - foldAmount.coerceIn(0f, 1f) * 0.18f
    }

    /** 兜底分支的绕铰链旋转角（度）。 */
    fun fallbackRotationY(foldAmount: Float): Float {
        if (!foldAmount.isFinite()) return 0f
        return foldAmount.coerceIn(0f, 1f) * 24f
    }

    /** 兜底分支的不透明度。 */
    fun fallbackAlpha(foldAmount: Float): Float {
        if (!foldAmount.isFinite()) return 1f
        return 1f - foldAmount.coerceIn(0f, 1f) * 0.25f
    }
}

/**
 * 折叠过渡修饰符。
 *
 * API 33 及以上走 AGSL 透视 + RenderNode 高斯金字塔（移植自 MiDuo 的 GlassProjectionRenderer，MIT）；
 * API 31/32 没有 RuntimeShader，退回 graphicsLayer 的旋转 + 压缩 + 模糊，保证 minSdk 设备也有过渡。
 *
 * 角度层用我们自己的标定（[DuoFoldCalibration]），不是 MiDuo 的传感器角度。
 */
@Composable
internal fun Modifier.foldTransition(
    foldAmount: () -> Float,
    inner: Boolean,
    blur: Boolean = true,
    corners: FloatArray,
): Modifier {
    if (Build.VERSION.SDK_INT >= 33) {
        return glassProjectionCompat(
            amount = { DuoFoldCalibration.amountForOpticalTilt(foldAmount(), inner) },
            inner = inner, blur = blur, corners = corners)
    }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    return graphicsLayer {
        val amount = foldAmount().coerceIn(0f, 1f)
        clip = abs(amount) > .001f
        transformOrigin = if (inner) TransformOrigin(1f, .5f) else TransformOrigin(0f, .5f)
        cameraDistance = maxOf(size.width * 1.05f, 1f)
        scaleX = DuoFoldCalibration.fallbackScaleX(amount)
        rotationY = DuoFoldCalibration.fallbackRotationY(amount)
        alpha = DuoFoldCalibration.fallbackAlpha(amount)
        val blurDp = if (blur) DuoFoldCalibration.fallbackBlurDp(amount) else 0f
        renderEffect = if (blurDp > .1f) android.graphics.RenderEffect.createBlurEffect(
            blurDp * density, blurDp * density, android.graphics.Shader.TileMode.CLAMP).asComposeRenderEffect() else null
    }
}

/**
 * API 33+ 分支的薄包装：把版本判断收在一处，避免 [glassProjection] 的 `@RequiresApi(33)`
 * 在调用点上被 lint 判成缺失校验。
 */
@RequiresApi(33)
@Composable
private fun glassProjectionCompat(
    amount: () -> Float,
    inner: Boolean,
    blur: Boolean,
    corners: FloatArray,
): Modifier = Modifier.glassProjection(amount = amount, inner = inner, blur = blur, corners = corners)
