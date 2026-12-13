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
        // 2025-04：區間 02~04 最高 120（02 月）、最低 80（03 月）→ 先高後低 → 綠
        assertEquals(50.0, p[1].ampPct, 1e-9)
        assertFalse(p[1].up)
        assertEquals(0.375, p[1].position, 1e-9)
    }

    @Test
    fun statsCountNextMonth() {
        val p = RollingRange.analyze(RollingRange.months(bars))
        val st = RollingRange.stats(p)
        // 只有 03 月有「下個月」；03 月位置 (90-80)/40=0.25 → 下半；04 月判定為綠
        assertEquals(0, st[0].total)
        assertEquals(1, st[1].total); assertEquals(0, st[1].ups)
        assertEquals(0.0, st[1].upRate, 1e-9)
    }

    private fun mo(m: Int, hi: Double, lo: Double) = RollingRange.Month(2025, m, (hi + lo) / 2, hi, lo)

    @Test
    fun judgeByHighLowMonth() {
        // 先低後高 → 紅
        assertTrue(RollingRange.judge(listOf(mo(1, 100.0, 90.0), mo(2, 120.0, 95.0), mo(3, 110.0, 96.0))).first)
        // 先高後低 → 綠
        assertFalse(RollingRange.judge(listOf(mo(1, 120.0, 100.0), mo(2, 110.0, 95.0), mo(3, 105.0, 90.0))).first)
        // 高低同月（第 2 月）：第 3 月高點 ≥ 第 1 月高點 → 紅；否則綠
        assertTrue(RollingRange.judge(listOf(mo(1, 100.0, 95.0), mo(2, 130.0, 80.0), mo(3, 100.0, 90.0))).first)
        assertFalse(RollingRange.judge(listOf(mo(1, 100.0, 95.0), mo(2, 130.0, 80.0), mo(3, 99.0, 90.0))).first)
    }

    @Test
    fun nextMonthConditions() {
        // m2：高 110 低 100；m3：高 120 低 105 → 已知高點在 m3、低點在 m2（先低後高）
        val n = RollingRange.next(listOf(mo(1, 90.0, 80.0), mo(2, 110.0, 100.0), mo(3, 120.0, 105.0)))!!
        assertEquals(120.0, n.knownHigh, 0.0); assertEquals(100.0, n.knownLow, 0.0)
        assertEquals(true, n.innerRed)
        // 高低同在 m3 → 需看下個月最高價是否 ≥ m2 高點
        val n2 = RollingRange.next(listOf(mo(1, 90.0, 80.0), mo(2, 110.0, 100.0), mo(3, 120.0, 95.0)))!!
        assertEquals(null, n2.innerRed); assertEquals(110.0, n2.thresholdHigh, 0.0)
    }
}
