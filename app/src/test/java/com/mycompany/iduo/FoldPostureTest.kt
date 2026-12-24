package com.mycompany.iduo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 折叠形态两层判定的单测。
 *
 * 覆盖 18 Fold 实测到的四态（外屏折叠 / 内屏竖持 / 内屏横持 / 半折）与宽度边界，
 * 以及「竖持摊平 ≠ 双页」「650dp 只是宽布局档位」「外屏绝不出双页」这三条语义。
 */
class FoldPostureTest {

    @Test
    fun `display layer maps folding feature to display form`() {
        assertEquals(FoldDisplay.COVER, foldDisplayOf(FoldFeatureState.NONE, 424.7f))
        assertEquals(FoldDisplay.INNER_FLAT, foldDisplayOf(FoldFeatureState.FLAT, 859.6f))
        assertEquals(FoldDisplay.INNER_HALF, foldDisplayOf(FoldFeatureState.HALF_OPENED, 859.6f))
    }

    @Test
    fun `no folding feature on a wide window is a transition artifact not the cover screen`() {
        // 真机瞬态：折叠特征还没上报，窗口已经是内屏横屏宽（859.6dp）。
        // 外屏只有 424.7dp 宽，这种读数不能当成外屏。
        assertEquals(FoldDisplay.INNER_FLAT, foldDisplayOf(FoldFeatureState.NONE, 859.63635f))
        // 真正的外屏窗口仍然是外屏。
        assertEquals(FoldDisplay.COVER, foldDisplayOf(FoldFeatureState.NONE, 424.7f))
        assertEquals(FoldDisplay.COVER, foldDisplayOf(FoldFeatureState.NONE, 608f))
    }

    @Test
    fun `posture distinguishes the four states`() {
        assertEquals(FoldPosture.COVER_FOLDED, foldPostureOf(FoldDisplay.COVER, landscape = false))
        assertEquals(FoldPosture.COVER_FOLDED, foldPostureOf(FoldDisplay.COVER, landscape = true))
        assertEquals(FoldPosture.INNER_PORTRAIT, foldPostureOf(FoldDisplay.INNER_FLAT, landscape = false))
        assertEquals(FoldPosture.INNER_LANDSCAPE, foldPostureOf(FoldDisplay.INNER_FLAT, landscape = true))
        assertEquals(FoldPosture.HALF_FOLDED, foldPostureOf(FoldDisplay.INNER_HALF, landscape = false))
        assertEquals(FoldPosture.HALF_FOLDED, foldPostureOf(FoldDisplay.INNER_HALF, landscape = true))
    }

    @Test
    fun `layout layer follows display form orientation and width`() {
        // 外屏折叠：竖持 424.7dp，单页。
        assertEquals(HomeLayoutMode.SINGLE_PAGE, homeLayoutModeOf(FoldDisplay.COVER, landscape = false, widthDp = 424.7f))
        // 内屏竖持：608dp 摊平，仍是单页。
        assertEquals(HomeLayoutMode.SINGLE_PAGE, homeLayoutModeOf(FoldDisplay.INNER_FLAT, landscape = false, widthDp = 608f))
        // 520dp 的平板竖持同样单页。
        assertEquals(HomeLayoutMode.SINGLE_PAGE, homeLayoutModeOf(FoldDisplay.INNER_FLAT, landscape = false, widthDp = 520f))
        // 内屏横持：859.6dp，双页并排。
        assertEquals(HomeLayoutMode.DUAL_PAGE, homeLayoutModeOf(FoldDisplay.INNER_FLAT, landscape = true, widthDp = 859.6f))
        // 650dp 只是宽布局档位阈值。
        assertEquals(HomeLayoutMode.SINGLE_PAGE, homeLayoutModeOf(FoldDisplay.INNER_FLAT, landscape = true, widthDp = 649.9f))
        assertEquals(HomeLayoutMode.DUAL_PAGE, homeLayoutModeOf(FoldDisplay.INNER_FLAT, landscape = true, widthDp = 650f))
        // 竖持摊平不等于双页：宽度够大也仍是单页。
        assertEquals(HomeLayoutMode.SINGLE_PAGE, homeLayoutModeOf(FoldDisplay.INNER_FLAT, landscape = false, widthDp = 859.6f))
    }

    @Test
    fun `cover screen never renders the dual pane even with a landscape window`() {
        // 折叠过程中的真机瞬态：显示层判成外屏时，绝不能闪出两页并排。
        assertEquals(HomeLayoutMode.SINGLE_PAGE, homeLayoutModeOf(FoldDisplay.COVER, landscape = true, widthDp = 859.63635f))
        assertEquals(HomeLayoutMode.SINGLE_PAGE, homeLayoutModeOf(FoldDisplay.COVER, landscape = true, widthDp = 1000f))
        // 半折按朝向 + 宽度跟随，与摊平横持一致。
        assertEquals(HomeLayoutMode.DUAL_PAGE, homeLayoutModeOf(FoldDisplay.INNER_HALF, landscape = true, widthDp = 859.63635f))
        assertEquals(HomeLayoutMode.SINGLE_PAGE, homeLayoutModeOf(FoldDisplay.INNER_HALF, landscape = false, widthDp = 608f))
    }

    @Test
    fun `transition reading resolves to the inner display instead of the cover`() {
        // 真机瞬态的完整判定：无折叠特征 + 横屏宽窗口。
        val transient = resolveFoldPosture(FoldSnapshot(FoldFeatureState.NONE, 859.63635f, 608.0f), 0f, 0f)
        assertEquals(FoldPosture.INNER_LANDSCAPE, transient.posture)
        assertEquals(FoldDisplay.INNER_FLAT, transient.display)
        assertEquals(HomeLayoutMode.DUAL_PAGE, transient.layout)
        assertTrue(transient.dualPane)
        assertTrue(transient.layoutMatchesPosture)

        // 半折 + 横屏宽窗口同样是双页并排。
        val half = resolveFoldPosture(FoldSnapshot(FoldFeatureState.HALF_OPENED, 859.63635f, 608.0f), 0f, 0f)
        assertEquals(FoldPosture.HALF_FOLDED, half.posture)
        assertEquals(HomeLayoutMode.DUAL_PAGE, half.layout)
        assertTrue(half.layoutMatchesPosture)
    }

    @Test
    fun `cover state resolves to a single page`() {
        val cover = resolveFoldPosture(FoldSnapshot(FoldFeatureState.NONE, 424.7f, 622.5f), 0f, 0f)
        assertEquals(FoldPosture.COVER_FOLDED, cover.posture)
        assertEquals(FoldDisplay.COVER, cover.display)
        assertEquals(HomeLayoutMode.SINGLE_PAGE, cover.layout)
        assertFalse(cover.dualPane)
        assertTrue(cover.layoutMatchesPosture)
    }

    @Test
    fun `wide layout tier keeps the 650dp threshold`() {
        assertEquals(HomeLayoutMode.SINGLE_PAGE, wideLayoutTierOf(608f))
        assertEquals(HomeLayoutMode.DUAL_PAGE, wideLayoutTierOf(859.6f))
        assertEquals(HomeLayoutMode.DUAL_PAGE, wideLayoutTierOf(650f))
        assertEquals(HomeLayoutMode.SINGLE_PAGE, wideLayoutTierOf(649.9f))
    }

    @Test
    fun `eighteen fold matrix resolves to the expected posture and page count`() {
        // 18 Fold 实测窗口尺寸（见 W0 真机折叠感知报告）。
        val cover = resolveFoldPosture(FoldSnapshot(FoldFeatureState.NONE, 424.7f, 622.5f), 0f, 0f)
        assertEquals(FoldPosture.COVER_FOLDED, cover.posture)
        assertEquals(FoldDisplay.COVER, cover.display)
        assertEquals(HomeLayoutMode.SINGLE_PAGE, cover.layout)
        assertFalse(cover.innerDisplay)
        assertTrue(cover.layoutMatchesPosture)

        val portrait = resolveFoldPosture(FoldSnapshot(FoldFeatureState.FLAT, 608.0f, 859.6f), 0f, 0f)
        assertEquals(FoldPosture.INNER_PORTRAIT, portrait.posture)
        assertEquals(FoldDisplay.INNER_FLAT, portrait.display)
        assertEquals(HomeLayoutMode.SINGLE_PAGE, portrait.layout)
        assertTrue(portrait.innerDisplay)
        assertTrue(portrait.innerUnfolded)
        assertTrue(portrait.layoutMatchesPosture)

        val landscape = resolveFoldPosture(FoldSnapshot(FoldFeatureState.FLAT, 859.6f, 608.0f), 0f, 0f)
        assertEquals(FoldPosture.INNER_LANDSCAPE, landscape.posture)
        assertEquals(HomeLayoutMode.DUAL_PAGE, landscape.layout)
        assertTrue(landscape.dualPane)
        assertTrue(landscape.layoutMatchesPosture)

        // 半折时窗口尺寸与同朝向摊平一致。
        val half = resolveFoldPosture(FoldSnapshot(FoldFeatureState.HALF_OPENED, 608.0f, 859.6f), 0f, 0f)
        assertEquals(FoldPosture.HALF_FOLDED, half.posture)
        assertEquals(FoldDisplay.INNER_HALF, half.display)
        assertEquals(HomeLayoutMode.SINGLE_PAGE, half.layout)
        assertTrue(half.layoutMatchesPosture)

        // 半折横持：跟随朝向 + 宽度档位，与摊平横持一致。
        val halfLandscape = resolveFoldPosture(FoldSnapshot(FoldFeatureState.HALF_OPENED, 859.6f, 608.0f), 0f, 0f)
        assertEquals(FoldPosture.HALF_FOLDED, halfLandscape.posture)
        assertEquals(HomeLayoutMode.DUAL_PAGE, halfLandscape.layout)
        assertTrue(halfLandscape.layoutMatchesPosture)
    }

    @Test
    fun `expected layout matches the four state matrix`() {
        assertEquals(HomeLayoutMode.SINGLE_PAGE, expectedHomeLayoutOf(FoldPosture.COVER_FOLDED, landscape = false, widthDp = 424.7f))
        assertEquals(HomeLayoutMode.SINGLE_PAGE, expectedHomeLayoutOf(FoldPosture.INNER_PORTRAIT, landscape = false, widthDp = 608f))
        assertEquals(HomeLayoutMode.DUAL_PAGE, expectedHomeLayoutOf(FoldPosture.INNER_LANDSCAPE, landscape = true, widthDp = 859.6f))
        assertEquals(HomeLayoutMode.SINGLE_PAGE, expectedHomeLayoutOf(FoldPosture.HALF_FOLDED, landscape = false, widthDp = 608f))
        assertEquals(HomeLayoutMode.DUAL_PAGE, expectedHomeLayoutOf(FoldPosture.HALF_FOLDED, landscape = true, widthDp = 859.6f))
    }

    @Test
    fun `window size falls back to the content size before the first reading`() {
        val fallback = resolveFoldPosture(FoldSnapshot(), contentWidthDp = 859.6f, contentHeightDp = 608f)
        assertEquals(859.6f, fallback.widthDp, 0.01f)
        assertEquals(608f, fallback.heightDp, 0.01f)
        // 折叠特征还没上报时按窗口实际所在的内屏处理，不会误判成外屏。
        assertEquals(FoldDisplay.INNER_FLAT, fallback.display)
        assertEquals(FoldPosture.INNER_LANDSCAPE, fallback.posture)
        assertEquals(HomeLayoutMode.DUAL_PAGE, fallback.layout)
    }

    @Test
    fun `today view only appears on the unfolded inner display`() {
        val cover = resolveFoldPosture(FoldSnapshot(FoldFeatureState.NONE, 424.7f, 622.5f), 0f, 0f)
        val flat = resolveFoldPosture(FoldSnapshot(FoldFeatureState.FLAT, 859.6f, 608f), 0f, 0f)
        val half = resolveFoldPosture(FoldSnapshot(FoldFeatureState.HALF_OPENED, 608f, 859.6f), 0f, 0f)
        assertFalse("折叠态不显示 Today View", cover.showTodayView)
        assertTrue(flat.showTodayView)
        assertFalse("半折按未展开处理", half.showTodayView)
    }
}
