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
}
