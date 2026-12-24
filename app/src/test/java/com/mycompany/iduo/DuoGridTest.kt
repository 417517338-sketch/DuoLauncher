package com.mycompany.iduo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抽屉网格的纯逻辑：分页与字母表排序。
 *
 * 网格列数、行数与桌面页共用 [DuoGrid]，这里锁住这两处约定，
 * 避免抽屉和桌面各写一套尺寸。
 */
class DuoGridTest {

    @Test
    fun `grid constants are shared with the home pages`() {
        assertEquals(4, DuoGrid.COLUMNS)
        assertEquals(6, DuoGrid.ROWS)
        assertEquals(24, DuoGrid.CELLS)
        assertEquals(DuoGrid.COLUMNS, GRID_COLUMNS)
        assertEquals(DuoGrid.ROWS, GRID_ROWS)
        assertEquals(DuoGrid.CELLS, HOME_CELLS)
    }

    @Test
    fun `grid pages hold a full page of cells`() {
        val pages = gridPages((1..50).toList())
        assertEquals(3, pages.size)
        assertEquals(24, pages[0].size)
        assertEquals(24, pages[1].size)
        assertEquals(2, pages[2].size)
        assertEquals((1..50).toList(), pages.flatten())
    }

    @Test
    fun `grid pages handle empty and short lists`() {
        assertTrue(gridPages(emptyList<Int>()).isEmpty())
        assertEquals(1, gridPages(listOf(7)).size)
        assertEquals(listOf(listOf(7)), gridPages(listOf(7)))
    }

    @Test
    fun `grid pages keep the original order inside a page`() {
        val pages = gridPages((1..30).toList())
        assertEquals((1..24).toList(), pages[0])
        assertEquals((25..30).toList(), pages[1])
    }

    @Test
    fun `alphabetical order sorts by label`() {
        val sorted = alphabeticalOrder(listOf("相机", "Alarm", "蓝牙", "Safari")) { it }
        assertEquals(listOf("Alarm", "Safari", "蓝牙", "相机"), sorted)
    }

    @Test
    fun `alphabetical order is stable for equal labels`() {
        val items = listOf("b" to 1, "a" to 2, "b" to 3, "a" to 4)
        val sorted = alphabeticalOrder(items) { it.first }
        assertEquals(listOf(2, 4, 1, 3), sorted.map { it.second })
    }
}
