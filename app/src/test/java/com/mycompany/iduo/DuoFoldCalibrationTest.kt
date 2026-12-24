// =============================================================================
// 出处：本工程自有代码（com.mycompany.iduo），非移植。
//
// 覆盖 FoldTransition.kt 里 DuoFoldCalibration 的折叠标定：
// MiDuo 的 opticalTilt 用铰链角度传感器标定（174°/0.68、+5°/+1°），
// 我们走公开的 androidx.window FoldingFeature，量纲不同，必须自己重新标定，
// 并用单测锁住，避免换机型后倾角悄悄跑偏。
// =============================================================================

package com.mycompany.iduo

import org.junit.Assert.*
import org.junit.Test

class DuoFoldCalibrationTest {

    @Test fun `tilt is zero when fully unfolded and clamped at the shader ceiling`() {
        for (inner in listOf(false, true)) {
            assertEquals(DuoFoldCalibration.TILT_BIAS_DEGREES, DuoFoldCalibration.tiltDegrees(0f, inner), 1e-3f)
            assertEquals(DuoFoldCalibration.MAX_TILT_DEGREES, DuoFoldCalibration.tiltDegrees(1f, inner), 1e-3f)
            assertEquals(DuoFoldCalibration.MAX_TILT_DEGREES, DuoFoldCalibration.tiltDegrees(2f, inner), 1e-3f)
            // 负数（比完全摊平还平）夹到 0，回到起点偏置。
            assertEquals(DuoFoldCalibration.TILT_BIAS_DEGREES, DuoFoldCalibration.tiltDegrees(-1f, inner), 1e-3f)
        }
    }

    @Test fun `tilt stays inside the shader safe range for every sample`() {
        for (inner in listOf(false, true)) {
            for (i in 0..200) {
                val amount = i / 200f
                val tilt = DuoFoldCalibration.tiltDegrees(amount, inner)
                assertTrue("tilt=$tilt at amount=$amount", tilt in 0f..DuoFoldCalibration.MAX_TILT_DEGREES)
            }
        }
    }

    @Test fun `tilt is monotonic in fold amount`() {
        for (inner in listOf(false, true)) {
            val values = (0..100).map { DuoFoldCalibration.tiltDegrees(it / 100f, inner) }
            assertTrue(values.zipWithNext().all { (a, b) -> b >= a })
        }
    }

    @Test fun `inner and outer screens use different sweeps`() {
        val inner = DuoFoldCalibration.tiltDegrees(0.5f, inner = true)
        val outer = DuoFoldCalibration.tiltDegrees(0.5f, inner = false)
        assertTrue("inner=$inner outer=$outer", inner > outer)
        assertEquals(
            minOf(0.5f * DuoFoldCalibration.INNER_SWEEP_DEGREES + DuoFoldCalibration.TILT_BIAS_DEGREES,
                DuoFoldCalibration.MAX_TILT_DEGREES), inner, 1e-3f)
        assertEquals(
            0.5f * DuoFoldCalibration.OUTER_SWEEP_DEGREES + DuoFoldCalibration.TILT_BIAS_DEGREES, outer, 1e-3f)
    }

    @Test fun `non finite fold amount degrades to flat instead of NaN`() {
        for (inner in listOf(false, true)) {
            // 非有限值直接当成完全摊平（0），不能变成 NaN。
            assertEquals(0f, DuoFoldCalibration.tiltDegrees(Float.NaN, inner), 1e-3f)
            assertEquals(0f, DuoFoldCalibration.amountForOpticalTilt(Float.NaN, inner), 1e-6f)
            assertEquals(0f, DuoFoldCalibration.amountForOpticalTilt(Float.POSITIVE_INFINITY, inner), 1e-6f)
        }
    }

    @Test fun `optical tilt amount maps our sweep onto the upstream 174 degree normalization`() {
        for (inner in listOf(false, true)) {
            val sweep = if (inner) DuoFoldCalibration.INNER_SWEEP_DEGREES else DuoFoldCalibration.OUTER_SWEEP_DEGREES
            assertEquals(0f, DuoFoldCalibration.amountForOpticalTilt(0f, inner), 1e-6f)
            assertEquals(
                sweep / DuoFoldCalibration.OPTICAL_TILT_SWEEP_DEGREES,
                DuoFoldCalibration.amountForOpticalTilt(1f, inner), 1e-6f)
            assertEquals(
                0.5f * sweep / DuoFoldCalibration.OPTICAL_TILT_SWEEP_DEGREES,
                DuoFoldCalibration.amountForOpticalTilt(0.5f, inner), 1e-6f)
        }
        // 内屏行程比外屏长，归一化后的量也更大。
        assertTrue(
            DuoFoldCalibration.amountForOpticalTilt(0.8f, inner = true) >
                DuoFoldCalibration.amountForOpticalTilt(0.8f, inner = false))
    }

    @Test fun `optical tilt amount never exceeds the upstream normalized range`() {
        for (inner in listOf(false, true)) {
            for (i in 0..200) {
                val amount = DuoFoldCalibration.amountForOpticalTilt(i / 200f, inner)
                assertTrue("amount=$amount", amount in 0f..1f)
            }
        }
    }

    @Test fun `our calibration lands on the upstream optical tilt range`() {
        // 折到 100% 时，我们自己的倾角必须落在上游 opticalTilt 的可达范围内，
        // 否则 shader 会工作在未标定区间。
        for (inner in listOf(false, true)) {
            val upstream = GlassProjectionMath.opticalTilt(
                DuoFoldCalibration.amountForOpticalTilt(1f, inner), inner)
            assertTrue("upstream=$upstream", upstream in 0f..GlassProjectionMath.opticalTilt(1f, inner))
            assertTrue("upstream=$upstream", upstream > 60f)
        }
    }

    @Test fun `fallback branch for API 31 and 32 stays inside graphics layer safe range`() {
        for (i in 0..100) {
            val amount = i / 100f
            assertTrue(DuoFoldCalibration.fallbackScaleX(amount) in 0.5f..1f)
            assertTrue(DuoFoldCalibration.fallbackRotationY(amount) in 0f..45f)
            assertTrue(DuoFoldCalibration.fallbackAlpha(amount) in 0.5f..1f)
            assertTrue(DuoFoldCalibration.fallbackBlurDp(amount) in 0f..12f)
        }
        assertEquals(1f, DuoFoldCalibration.fallbackScaleX(0f), 1e-6f)
        assertEquals(1f, DuoFoldCalibration.fallbackAlpha(0f), 1e-6f)
        assertEquals(0f, DuoFoldCalibration.fallbackBlurDp(0f), 1e-6f)
        assertEquals(1f, DuoFoldCalibration.fallbackScaleX(Float.NaN), 1e-6f)
    }
}
