package com.mycompany.iduo

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * 全局动效 token。
 *
 * 页面转场、图标落位与抽屉进出共用同一套物理参数，避免各处手写 spring 造成手感不一致。
 * 所有参数都来自 Compose 官方动画能力，不引入第三方依赖。
 */
object DuoMotion {
    /** 轻按、落位这类短促反馈：回弹快、几乎不过冲。 */
    fun <T> settle(): SpringSpec<T> = spring(dampingRatio = 0.72f, stiffness = 620f)

    /** 页面转场：阻尼略高，滑动停止时干净收尾。 */
    fun <T> page(): SpringSpec<T> = spring(dampingRatio = 0.94f, stiffness = 320f)

    /** 抽屉 / 浮层进出。 */
    fun <T> sheet(): SpringSpec<T> = spring(dampingRatio = 0.9f, stiffness = 380f)

    /** 淡入淡出时长（毫秒）。 */
    const val FADE_IN_MILLIS = 180
    const val FADE_OUT_MILLIS = 140

    fun <T> fadeIn(durationMillis: Int = FADE_IN_MILLIS): FiniteAnimationSpec<T> =
        tween(durationMillis = durationMillis)

    fun <T> fadeOut(durationMillis: Int = FADE_OUT_MILLIS): FiniteAnimationSpec<T> =
        tween(durationMillis = durationMillis)
}

/**
 * AGSL 着色器预留的 token 位置。
 *
 * 本轮只放参数与命名，实际 shader 目录见 `app/src/main/shaders`，
 * 后续折叠渐变、透视与模糊都从这里取统一参数。
 */
object ShaderTokens {
    /** 铰链在窗口中的中心线（归一化 0..1）。 */
    const val UNIFORM_HINGE_CENTER_X = "hingeCenterX"
    /** 开合进度 0..1。 */
    const val UNIFORM_PROGRESS = "progress"
    /** 模糊半径（像素）。 */
    const val UNIFORM_BLUR_RADIUS = "blurRadius"
    /** 渐变两端颜色。 */
    const val UNIFORM_EDGE_COLOR = "edgeColor"
    /** 渐变强度。 */
    const val UNIFORM_GRADIENT_STRENGTH = "gradientStrength"

    /** 折叠渐变的默认模糊半径（像素）。 */
    const val DEFAULT_BLUR_RADIUS = 24f
    /** 折叠渐变的默认强度。 */
    const val DEFAULT_GRADIENT_STRENGTH = 0.85f

    /** 供 shader 统一取用的参数集合。 */
    data class Params(
        val hingeCenterX: Float = 0.5f,
        val progress: Float = 0f,
        val blurRadius: Float = DEFAULT_BLUR_RADIUS,
        val gradientStrength: Float = DEFAULT_GRADIENT_STRENGTH,
    )
}
