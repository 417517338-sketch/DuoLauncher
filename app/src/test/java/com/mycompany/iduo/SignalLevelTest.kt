// =============================================================================
// 出处：本工程自有代码（com.mycompany.iduo），非移植。
//
// 覆盖信号档位归一化。真机实测（小米 18 Fold / HyperOS）：
//   dumpsys telephony.registry → 厂商字段 miuiLevel = 4，平台 level = 1，SS-RSRP = -100 dBm
//   应用进程里 CellSignalStrengthNr 是原版 AOSP 类，读不到 miuiLevel；
//   公开 API getAsuLevel() 给 40/41 → 按 3GPP 阈值折算为 2 格（比平台的 1 格合理）。
// =============================================================================

package com.mycompany.iduo

import org.junit.Assert.*
import org.junit.Test

class SignalLevelTest {

    @Test fun `vendor level wins over everything else`() {
        assertEquals(4, resolveSignalLevel(miuiLevel = 4, asuLevel = 40, family = "NR", platformLevel = 1, dbm = -100))
        assertEquals(3, resolveSignalLevel(miuiLevel = 3, asuLevel = 90, family = "NR", platformLevel = 4, dbm = -80))
        assertEquals(0, resolveSignalLevel(miuiLevel = 0, asuLevel = 40, family = "NR", platformLevel = 4, dbm = -80))
    }

    @Test fun `nr asu mapping follows the 3gpp thresholds`() {
        assertEquals(4, resolveSignalLevel(null, 97, "NR", null, null))
        assertEquals(4, resolveSignalLevel(null, 80, "NR", null, null))
        assertEquals(3, resolveSignalLevel(null, 79, "NR", null, null))
        assertEquals(3, resolveSignalLevel(null, 55, "NR", null, null))
        assertEquals(2, resolveSignalLevel(null, 54, "NR", null, null))
        assertEquals(2, resolveSignalLevel(null, 40, "NR", null, null))
        assertEquals(1, resolveSignalLevel(null, 29, "NR", null, null))
        assertEquals(1, resolveSignalLevel(null, 1, "NR", null, null))
        assertEquals(0, resolveSignalLevel(null, 0, "NR", null, null))
    }

    @Test fun `lte asu mapping follows the 3gpp thresholds`() {
        assertEquals(4, resolveSignalLevel(null, 75, "LTE", null, null))
        assertEquals(3, resolveSignalLevel(null, 50, "LTE", null, null))
        assertEquals(2, resolveSignalLevel(null, 25, "LTE", null, null))
        assertEquals(1, resolveSignalLevel(null, 1, "LTE", null, null))
        assertEquals(0, resolveSignalLevel(null, 0, "LTE", null, null))
    }

    @Test fun `gsm asu is a 0 to 31 scale`() {
        assertEquals(4, resolveSignalLevel(null, 31, "GSM", null, null))
        assertEquals(2, resolveSignalLevel(null, 16, "GSM", null, null))
        assertEquals(0, resolveSignalLevel(null, 0, "GSM", null, null))
    }

    @Test fun `asu beats the legacy platform level`() {
        // 本机实测：ASU = 40/41 时平台仍给 1 格，必须以 ASU 为准。
        assertEquals(2, resolveSignalLevel(null, 40, "NR", platformLevel = 1, dbm = -100))
    }

    @Test fun `platform level is used when asu is missing`() {
        assertEquals(2, resolveSignalLevel(null, null, "NR", platformLevel = 2, dbm = -100))
        assertEquals(0, resolveSignalLevel(null, null, "NR", platformLevel = 0, dbm = -70))
    }

    @Test fun `dbm is the last resort`() {
        assertEquals(4, resolveSignalLevel(null, null, "NR", null, -80))
        assertEquals(3, resolveSignalLevel(null, null, "NR", null, -85))
        assertEquals(2, resolveSignalLevel(null, null, "NR", null, -95))
        assertEquals(1, resolveSignalLevel(null, null, "NR", null, -105))
        assertEquals(0, resolveSignalLevel(null, null, "NR", null, -120))
    }

    @Test fun `nothing readable gives null instead of a fake zero`() {
        assertNull(resolveSignalLevel(null, null, "NR", null, null))
    }

    @Test fun `out of range vendor levels are ignored`() {
        assertEquals(2, resolveSignalLevel(miuiLevel = 9, asuLevel = null, family = "NR", platformLevel = 2, dbm = null))
        assertEquals(2, resolveSignalLevel(miuiLevel = -1, asuLevel = null, family = "NR", platformLevel = 2, dbm = null))
    }

    @Test fun `dbm mapping is monotonic`() {
        val samples = listOf(-70, -85, -95, -105, -120).map { dbmToBars(it) }
        assertTrue(samples.zipWithNext().all { (a, b) -> b <= a })
        assertEquals(listOf(4, 3, 2, 1, 0), samples)
    }
}
