package com.mycompany.iduo

/**
 * 折叠形态的两层判定模型。
 *
 * 上游把「是不是折叠 / 是不是内屏展开」和「桌面是一页还是双页并排」混在同一个 650dp 阈值里，
 * 这里把它拆成两层：
 *
 * - **显示层**（[FoldDisplay]）：用 Jetpack WindowManager 的折叠特征判断当前用的是外屏，
 *   还是内屏摊平 / 内屏半折。窗口里没有折叠特征 = 设备折合、正在使用外屏。
 * - **布局层**（[HomeLayoutMode]）：用「朝向 + 可用宽度」判断桌面是一页还是双页并排。
 *
 * 650dp 在本模块里只表示「双页并排的宽布局档位」，不再承担折叠态判据的职责。
 *
 * 18 Fold 实测（见 W0 真机折叠感知报告）对应的四态与页数：
 *
 * | 形态          | 折叠特征   | 窗口宽度 | 朝向 | 桌面页数   |
 * |---------------|------------|----------|------|------------|
 * | 外屏折叠      | 无         | 424.7dp  | 竖持 | 单页       |
 * | 内屏竖持      | FLAT       | 608.0dp  | 竖持 | 单页       |
 * | 内屏横持      | FLAT       | 859.6dp  | 横持 | 双页并排   |
 * | 半折          | HALF_OPENED| 同朝向摊平 | —    | 跟随宽度档位 |
 *
 * 注意「竖持摊平 ≠ 双页」：内屏竖持虽然已经摊平，宽度仍不足以并排两页。
 */

/**
 * 显示层的原始输入：折叠特征状态。
 *
 * 用自有枚举而不是 androidx.window 的类型，保证判定逻辑可以在 JVM 单测里直接覆盖。
 */
enum class FoldFeatureState {
    /** 窗口里没有折叠特征：折叠屏设备处于折合状态，正在使用外屏。 */
    NONE,
    /** 折叠特征存在且完全摊平：内屏已展开。 */
    FLAT,
    /** 折叠特征存在且半折：内屏处于「笔记本」姿态。 */
    HALF_OPENED,
}

/** 显示层：当前用的是哪块屏、什么形态。 */
enum class FoldDisplay {
    /** 外屏（设备折合）。 */
    COVER,
    /** 内屏摊平。 */
    INNER_FLAT,
    /** 内屏半折。 */
    INNER_HALF,
}

/** 布局层：桌面是一页还是多页并排。 */
enum class HomeLayoutMode {
    /** 单页。 */
    SINGLE_PAGE,
    /** 双页并排（宽布局）。 */
    DUAL_PAGE,
}

/** 形态：显示层 × 朝向 的四态。 */
enum class FoldPosture {
    /** 外屏折叠。 */
    COVER_FOLDED,
    /** 内屏竖持摊平。 */
    INNER_PORTRAIT,
    /** 内屏横持摊平。 */
    INNER_LANDSCAPE,
    /** 内屏半折。 */
    HALF_FOLDED,
}

/**
 * 双页并排的宽布局档位阈值（dp）。
 *
 * 它只表示「宽布局档位」，不表示折叠态：竖持摊平（608dp）仍然是单页，
 * 只有横持（859.6dp）这种宽到能并排两页的窗口才进入双页档位。
 */
const val DUAL_PAGE_MIN_WIDTH_DP = 650f

/** 折叠形态判定日志的 tag，真机取证时按这个 tag 过滤。 */
const val FOLD_POSTURE_TAG = "DuoFoldPosture"

/**
 * 显示层判定：折叠特征 + 窗口宽度 → 显示形态。
 *
 * 折叠特征是主判据：FLAT = 内屏摊平，HALF_OPENED = 内屏半折，NONE = 外屏折合。
 *
 * 但 NONE 有一个过渡瞬态需要排除：折叠过程中窗口尺寸会先变成内屏的横屏宽
 * （859.6dp），而折叠特征要晚几十毫秒才上报。真机日志里出现过
 * `display=COVER widthDp=859.63635` —— 这时应用其实还画在内屏上（录像里这一段是内屏横屏），
 * 只是特征还没到。外屏只有 424.7dp 宽，窗口已经达到宽布局档位时不可能还在外屏，
 * 因此这种读数按内屏处理，避免把内屏误判成外屏。
 */
fun foldDisplayOf(feature: FoldFeatureState, widthDp: Float): FoldDisplay = when (feature) {
    FoldFeatureState.FLAT -> FoldDisplay.INNER_FLAT
    FoldFeatureState.HALF_OPENED -> FoldDisplay.INNER_HALF
    FoldFeatureState.NONE ->
        if (widthDp >= DUAL_PAGE_MIN_WIDTH_DP) FoldDisplay.INNER_FLAT else FoldDisplay.COVER
}

/** 形态判定：显示形态 + 朝向 → 四态。 */
fun foldPostureOf(display: FoldDisplay, landscape: Boolean): FoldPosture = when (display) {
    FoldDisplay.COVER -> FoldPosture.COVER_FOLDED
    FoldDisplay.INNER_HALF -> FoldPosture.HALF_FOLDED
    FoldDisplay.INNER_FLAT -> if (landscape) FoldPosture.INNER_LANDSCAPE else FoldPosture.INNER_PORTRAIT
}

/**
 * 布局层判定：显示形态 + 朝向 + 可用宽度 → 单页还是双页并排。
 *
 * 三条约束：
 * 1. 显示层不是外屏。外屏（424.7dp）永远单页，折叠过程里也不许闪出两页并排。
 * 2. 横持。竖持摊平不等于双页：608dp 并排两页放不下。
 * 3. 宽度达到宽布局档位（[DUAL_PAGE_MIN_WIDTH_DP]）。
 *
 * 半折按「朝向 + 宽度」跟随：半折时窗口尺寸与同朝向摊平一致，
 * 因此半折横持同样是双页并排，内屏没有完全摊平时不额外收窄。
 */
fun homeLayoutModeOf(display: FoldDisplay, landscape: Boolean, widthDp: Float): HomeLayoutMode =
    if (display != FoldDisplay.COVER && landscape && widthDp >= DUAL_PAGE_MIN_WIDTH_DP) {
        HomeLayoutMode.DUAL_PAGE
    } else {
        HomeLayoutMode.SINGLE_PAGE
    }

/**
 * 宽布局档位：只按可用宽度判断，不区分显示层与朝向。
 *
 * 用于拿不到显示层的场合（例如 Discover 浮层按主界面窗口宽度选预设）。
 * 它仍然只表示「宽布局档位」，不是折叠态判据。
 */
fun wideLayoutTierOf(widthDp: Float): HomeLayoutMode =
    if (widthDp >= DUAL_PAGE_MIN_WIDTH_DP) HomeLayoutMode.DUAL_PAGE else HomeLayoutMode.SINGLE_PAGE

/**
 * 形态 → 该形态应有的桌面页数。
 *
 * 用于一致性自检与日志：实际档位与期望不一致时说明出现了矩阵之外的新形态
 * （例如内屏横持但宽度不足 650dp 的设备）。
 */
fun expectedHomeLayoutOf(posture: FoldPosture, landscape: Boolean, widthDp: Float): HomeLayoutMode = when (posture) {
    FoldPosture.COVER_FOLDED -> HomeLayoutMode.SINGLE_PAGE
    FoldPosture.INNER_PORTRAIT -> HomeLayoutMode.SINGLE_PAGE
    FoldPosture.INNER_LANDSCAPE -> HomeLayoutMode.DUAL_PAGE
    FoldPosture.HALF_FOLDED ->
        if (landscape && widthDp >= DUAL_PAGE_MIN_WIDTH_DP) HomeLayoutMode.DUAL_PAGE else HomeLayoutMode.SINGLE_PAGE
}

/** 折叠特征的原始快照：特征状态 + 当前窗口尺寸（dp）。 */
data class FoldSnapshot(
    val feature: FoldFeatureState = FoldFeatureState.NONE,
    val windowWidthDp: Float = 0f,
    val windowHeightDp: Float = 0f,
    /** 历史最大窗口宽度（dp），用来算折叠进度。 */
    val maxWindowWidthDp: Float = 0f,
    /**
     * 折叠进度目标值（0..1）。
     *
     * androidx.window 不提供折叠角度，这里用窗口宽度的收缩比近似：
     * 展开时为 0，合拢时上升。桌面据此驱动玻璃过渡。
     */
    val foldAmountTarget: Float = 0f,
)

/** 折叠形态的判定结果。 */
data class FoldPostureState(
    val posture: FoldPosture,
    val display: FoldDisplay,
    val layout: HomeLayoutMode,
    val widthDp: Float,
    val heightDp: Float,
) {
    /** 是否正在使用内屏（外屏折叠时为 false）。 */
    val innerDisplay: Boolean get() = display != FoldDisplay.COVER

    /** 内屏是否已完全摊平。 */
    val innerUnfolded: Boolean get() = display == FoldDisplay.INNER_FLAT

    /**
     * Today View 只在内屏展开时出现，外屏折叠态不出现。
     * 半折暂时按「未展开」处理，等 Today View 真正落地时再复核。
     */
    val showTodayView: Boolean get() = innerUnfolded

    /** 桌面是否为双页并排。 */
    val dualPane: Boolean get() = layout == HomeLayoutMode.DUAL_PAGE

    /** 实际档位是否与四态矩阵一致。 */
    val layoutMatchesPosture: Boolean
        get() = layout == expectedHomeLayoutOf(posture, widthDp > heightDp, widthDp)
}

/**
 * 合并两层判定，得到最终的形态与桌面页数。
 *
 * @param snapshot 折叠特征与窗口尺寸快照。
 * @param contentWidthDp 界面可用宽度，作为窗口尺寸尚未上报时的兜底。
 * @param contentHeightDp 界面可用高度，作为窗口尺寸尚未上报时的兜底。
 */
fun resolveFoldPosture(
    snapshot: FoldSnapshot,
    contentWidthDp: Float,
    contentHeightDp: Float,
): FoldPostureState {
    val width = if (snapshot.windowWidthDp > 0f) snapshot.windowWidthDp else contentWidthDp
    val height = if (snapshot.windowHeightDp > 0f) snapshot.windowHeightDp else contentHeightDp
    val display = foldDisplayOf(snapshot.feature, width)
    val landscape = width > height
    return FoldPostureState(
        posture = foldPostureOf(display, landscape),
        display = display,
        layout = homeLayoutModeOf(display, landscape, width),
        widthDp = width,
        heightDp = height,
    )
}
