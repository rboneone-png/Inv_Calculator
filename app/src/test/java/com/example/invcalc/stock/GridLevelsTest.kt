package com.example.invcalc.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridLevelsTest {
    @Test
    fun crossingsUpAndDown() {
        // 格寬 10：格線在 10、20、30…
        val close = listOf(12.0, 18.0, 21.0, 35.0, 29.0, 19.0, 19.5)
        val c = GridLevels.crossings(close, 10.0)
        // 12→18 同一格；18→21 上穿 20；21→35 上穿 30（1 格）；35→29 下穿 30；29→19 下穿 20；19→19.5 無
        assertEquals(listOf(2, 3, 4, 5), c.map { it.index })
        assertEquals(listOf(true, true, false, false), c.map { it.up })
        assertEquals(listOf(20.0, 30.0, 30.0, 20.0), c.map { it.levelPrice })
        assertEquals(listOf(1, 1, 1, 1), c.map { it.levels })
    }

    @Test
    fun multiLevelJump() {
        val c = GridLevels.crossings(listOf(5.0, 45.0, 5.0), 10.0)
        assertEquals(2, c.size)
        assertEquals(4, c[0].levels); assertEquals(40.0, c[0].levelPrice, 1e-9)
        assertEquals(false, c[1].up)
        assertEquals(4, c[1].levels); assertEquals(10.0, c[1].levelPrice, 1e-9) // 最後穿越（最低）的是 10
    }

    @Test
    fun linesAreIntegerMultiples() {
        val l = GridLevels.lines(12.0, 47.0, 10.0)
        assertEquals(listOf(20.0, 30.0, 40.0), l)
        assertTrue(GridLevels.lines(5.0, 4.0, 10.0).isEmpty())
        assertTrue(GridLevels.crossings(listOf(1.0, 2.0), 0.0).isEmpty())
    }

    @Test
    fun cellMatchesNextDayTriggers() {
        val step = 10.0
        val k = GridLevels.cell(35.0, step) // 3
        assertEquals(3L, k)
        assertEquals(1, GridLevels.crossings(listOf(35.0, (k + 1) * step), step).size)       // ≥40 上穿
        assertEquals(1, GridLevels.crossings(listOf(35.0, k * step - 0.01), step).size)       // <30 下穿
        assertEquals(0, GridLevels.crossings(listOf(35.0, k * step), step).size)              // =30 仍在格內
    }

    @Test
    fun dotsSitOnCloseSoUpAndDownAreSeparated() {
        // 價格在 20 這條格線上下來回：上穿的收盤在線上方、下穿的收盤在線下方
        val close = listOf(19.0, 21.0, 18.0, 22.0)
        val c = GridLevels.crossings(close, 10.0)
        val up = GridLevels.points(close, c, true)
        val down = GridLevels.points(close, c, false)
        assertEquals(21.0, up[1], 1e-9)
        assertEquals(22.0, up[3], 1e-9)
        assertEquals(18.0, down[2], 1e-9)
        assertTrue(up[2].isNaN() && down[1].isNaN())
    }

    @Test
    fun bufferSuppressesWhipsaw() {
        val close = listOf(19.0, 21.0, 19.0, 21.0, 25.0, 19.0, 15.0)
        // 無緩衝：在 20 附近來回，每次都出訊號
        val raw = GridLevels.crossings(close, 10.0)
        assertEquals(listOf(1, 2, 3, 5), raw.map { it.index })
        // 緩衝 2 元：要 ≥22 才算上穿、<18 才算下穿
        val buf = GridLevels.crossings(close, 10.0, 2.0)
        assertEquals(listOf(4, 6), buf.map { it.index })
        assertEquals(listOf(true, false), buf.map { it.up })
        assertEquals(20.0, buf[0].levelPrice, 1e-9)
        assertEquals(20.0, buf[1].levelPrice, 1e-9)
        assertEquals(1L, GridLevels.confirmedCell(close, 10.0, 2.0))
        // 緩衝 0 與原行為一致
        assertEquals(raw.map { it.index }, GridLevels.crossings(close, 10.0, 0.0).map { it.index })
    }
}
