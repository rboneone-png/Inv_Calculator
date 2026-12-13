package com.example.invcalc.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RollingRangeTest {
    private fun bar(date: String, close: Double, hi: Double = close, lo: Double = close) =
        Bar(DateUtil.parse(date)!!, close, close, 0.0, close, hi, lo)

    private val bars = listOf(
        bar("2025-01-10", 100.0, 105.0, 95.0), bar("2025-01-30", 100.0, 105.0, 95.0),
        bar("2025-02-10", 110.0, 120.0, 100.0), bar("2025-02-27", 110.0, 120.0, 100.0),
        bar("2025-03-10", 90.0, 112.0, 80.0), bar("2025-03-31", 90.0, 112.0, 80.0),
        bar("2025-04-15", 95.0, 100.0, 85.0), bar("2025-04-30", 95.0, 100.0, 85.0)
    )

    @Test
    fun monthsAggregate() {
        val m = RollingRange.months(bars)
        assertEquals(4, m.size)
        assertEquals("2025-02", m[1].label)
        assertEquals(110.0, m[1].close, 0.0)
        assertEquals(120.0, m[1].high, 0.0)
        assertEquals(80.0, m[2].low, 0.0)
    }

    @Test
    fun rollingAmplitudeAndDirection() {
        val p = RollingRange.analyze(RollingRange.months(bars))
        assertEquals(2, p.size)
        // 2025-03：近 3 個月最高 120、最低 80 → 振幅 50%；收盤 90 < 上月 110 → 下跌
        assertEquals("2025-03", p[0].label)
        assertEquals(50.0, p[0].ampPct, 1e-9)
        assertFalse(p[0].up)
        assertEquals(-100.0 * 20 / 110, p[0].changePct, 1e-9)
        // 2025-04：區間 02~04 最高 120、最低 80；收盤 95 > 90 → 上漲
        assertEquals(50.0, p[1].ampPct, 1e-9)
        assertTrue(p[1].up)
        assertEquals(0.375, p[1].position, 1e-9)
    }

    @Test
    fun statsCountNextMonth() {
        val p = RollingRange.analyze(RollingRange.months(bars))
        val st = RollingRange.stats(p)
        // 只有 03 月有「下個月」；03 月位置 (90-80)/40=0.25 → 下半；04 月上漲
        assertEquals(0, st[0].total)
        assertEquals(1, st[1].total); assertEquals(1, st[1].ups)
        assertEquals(100.0, st[1].upRate, 1e-9)
    }
}
