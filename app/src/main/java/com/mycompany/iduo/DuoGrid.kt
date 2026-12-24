package com.mycompany.iduo

import java.text.Collator

/**
 * 桌面页网格、Today View 列与全部应用抽屉共用的网格尺寸常量。
 *
 * 之前抽屉与桌面页各写一套列数与标签尺寸，容易走偏；这里收敛成一处，
 * 后续 Today View 列也取同一套。
 */
object DuoGrid {
    /** 每行图标数：桌面页网格与抽屉网格一致。 */
    const val COLUMNS = 4
    /** 每页行数。 */
    const val ROWS = 6
    /** 每页格位数。 */
    const val CELLS = COLUMNS * ROWS
    /** 图标下方标签字号（sp）。 */
    const val LABEL_SP = 11
    /** 图标下方标签行高（sp）。 */
    const val LABEL_LINE_HEIGHT_SP = 14
    /** 图标与标签之间的间距（dp）。 */
    const val ICON_LABEL_GAP_DP = 4
    /** 网格单元格左右内边距（dp）。 */
    const val CELL_PADDING_DP = 2
    /** 抽屉网格单元格的图标最大边长（dp），实际值还会受列宽约束。 */
    const val DRAWER_ICON_MAX_DP = 64
}

/**
 * 网格分页：每页 [perPage] 个，最后一页可以不满。
 *
 * 抽屉网格用它把字母表排序后的应用切成 4 × 6 的翻页。
 */
fun <T> gridPages(items: List<T>, perPage: Int = DuoGrid.CELLS): List<List<T>> {
    if (items.isEmpty() || perPage <= 0) return emptyList()
    return items.chunked(perPage)
}

/**
 * 按标签做字母表排序。
 *
 * 用 [Collator] 而不是 String.compareTo，中文与英文混排时顺序和系统一致；
 * 相同标签的应用保持原有相对顺序（排序是稳定的）。
 */
fun <T> alphabeticalOrder(items: List<T>, label: (T) -> String): List<T> {
    val collator = Collator.getInstance()
    collator.strength = Collator.SECONDARY
    return items.sortedWith(compareBy(collator) { label(it) })
}
