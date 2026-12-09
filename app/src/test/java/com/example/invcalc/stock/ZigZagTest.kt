package com.example.invcalc.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZigZagTest {
    private val series = listOf(100.0, 103.0, 106.0, 100.0, 95.0, 101.0, 108.0)

    @Test
    fun findsPivotsAtFivePercent() {
        val p = ZigZag.pivots(series, 5.0)
        assertEquals(listOf(0, 2, 4, 6), p.map { it.index })
        assertEquals(listOf(false, true, false, true), p.map { it.high })
        assertEquals(listOf(100.0, 106.0, 95.0, 108.0), p.map { it.price })
    }

    @Test
    fun largerThresholdFiltersSmallMoves() {
        val p = ZigZag.pivots(series, 12.0)
        assertTrue(p.size <= 3)
        assertTrue(ZigZag.pivots(series, 50.0).isEmpty())
    }

    @Test
    fun legsAndSeries() {
        val p = ZigZag.pivots(series, 5.0)
        val g = ZigZag.legs(p)
        assertEquals(3, g.size)
        assertEquals(6.0, g[0].pct, 1e-9)
        assertEquals((95.0 / 106.0 - 1) * 100, g[1].pct, 1e-9)
        assertEquals(listOf(2, 2, 2), g.map { it.days })
        assertEquals(listOf(true, false, true), g.map { it.up })

        val line = ZigZag.line(series.size, p)
        assertEquals(103.0, line[1], 1e-9)   // 100→106 的中點
        assertEquals(100.5, line[3], 1e-9)   // 106→95 的中點
        assertEquals(108.0, line[6], 1e-9)
    }

    @Test
    fun nextTriggerMatchesAlgorithm() {
        // 上升中：極值為高點 108（index 6）
        val p = ZigZag.pivots(series, 5.0)
        val nx = ZigZag.next(p, 5.0)!!
        assertTrue(nx.upTrend)
        assertEquals(6, nx.extIndex)
        assertEquals(108.0 * 0.95, nx.confirmPrice, 1e-9)
        // 明日收在觸發價：高點 108 被確認，並出現新的（低點）極值
        val hit = ZigZag.pivots(series + nx.confirmPrice, 5.0)
        assertEquals(listOf(0, 2, 4, 6, 7), hit.map { it.index })
        assertEquals(false, hit.last().high)
        // 只差一點點沒到：高點仍未確認，最後轉折還是 index 6
        val miss = ZigZag.pivots(series + (nx.confirmPrice + 0.01), 5.0)
        assertEquals(6, miss.last().index)
        // 明日創新高：極值上移
        val higher = ZigZag.pivots(series + 110.0, 5.0)
        assertEquals(7, higher.last().index)
        assertEquals(true, higher.last().high)

        // 下降中
        val down = listOf(100.0, 90.0, 80.0)
        val pd = ZigZag.pivots(down, 5.0)
        val nd = ZigZag.next(pd, 5.0)!!
        assertEquals(false, nd.upTrend)
        assertEquals(80.0 * 1.05, nd.confirmPrice, 1e-9)
        val hitD = ZigZag.pivots(down + nd.confirmPrice, 5.0)
        assertEquals(listOf(0, 2, 3), hitD.map { it.index }) // 低點 80（index 2）被確認，新的上升極值在 index 3
        assertEquals(true, hitD.last().high)
    }

    @Test
    fun absoluteThresholdUsesFixedPriceDistance() {
        // 固定價差 5 元：100→106 反彈超過 5 → 確認低點 100；106→100 回落 6 ≥ 5 → 確認高點 106 ...
        val p = ZigZag.pivotsAbs(series, 5.0)
        assertEquals(listOf(0, 2, 4, 6), p.map { it.index })
        // 價差 12 元：只有 95→108（+13）成立
        val q = ZigZag.pivotsAbs(series, 12.0)
        assertTrue(q.size <= 3)
        assertTrue(ZigZag.pivotsAbs(series, 0.0).isEmpty())
        // 觸發價 = 極值 ± delta，並與演算法一致
        val nx = ZigZag.nextAbs(p, 5.0)!!
        assertTrue(nx.upTrend)
        assertEquals(103.0, nx.confirmPrice, 1e-9)
        val hit = ZigZag.pivotsAbs(series + nx.confirmPrice, 5.0)
        assertEquals(listOf(0, 2, 4, 6, 7), hit.map { it.index })
        val miss = ZigZag.pivotsAbs(series + (nx.confirmPrice + 0.01), 5.0)
        assertEquals(6, miss.last().index)
    }
}
