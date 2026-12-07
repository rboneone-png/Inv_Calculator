package com.example.invcalc.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendTest {
    @Test
    fun smaBasic() {
        val s = Trend.sma(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 3)
        assertTrue(s[0].isNaN() && s[1].isNaN())
        assertEquals(2.0, s[2], 1e-12)
        assertEquals(3.0, s[3], 1e-12)
        assertEquals(4.0, s[4], 1e-12)
    }

    @Test
    fun crossesDetectGoldenAndDeath() {
        val short = listOf(1.0, 2.0, 3.0, 2.0, 1.0)
        val long = listOf(2.0, 2.0, 2.0, 2.0, 2.0)
        val c = Trend.crosses(short, long)
        assertEquals(2, c.size)
        assertEquals(2, c[0].index); assertTrue(c[0].golden)
        assertEquals(4, c[1].index); assertTrue(!c[1].golden)
    }

    @Test
    fun momentumIsRateOfChange() {
        val m = Trend.momentum(listOf(100.0, 110.0, 121.0, 99.0), 2)
        assertTrue(m[0].isNaN() && m[1].isNaN())
        assertEquals(21.0, m[2], 1e-9)
        assertEquals((99.0 / 110.0 - 1) * 100, m[3], 1e-9)
    }

    @Test
    fun linregRecoversLine() {
        val y = (0 until 50).map { 10.0 + 0.5 * it }
        val r = Trend.linreg(y, 30)!!
        assertEquals(0.5, r.slope, 1e-9)
        assertEquals(1.0, r.r2, 1e-9)
        assertEquals(0.0, r.sigma, 1e-9)
        assertEquals(20, r.start)
        assertEquals(y.last(), r.fitted.last(), 1e-9)
        assertNull(Trend.linreg(y, 100))
    }

    @Test
    fun linregNoisyHasLowerR2() {
        val y = (0 until 60).map { 100.0 + (if (it % 2 == 0) 5.0 else -5.0) }
        val r = Trend.linreg(y, 60)
        assertNotNull(r)
        assertTrue(r!!.r2 < 0.1)
        assertTrue(r.sigma > 4.0)
    }
}
