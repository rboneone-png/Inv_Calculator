package com.example.invcalc.stock

import kotlin.math.floor

/**
 * 網格投資：以「基準價 × 漲跌門檻 %」為一格，格線位於「格寬的整數倍」價位（格寬 × k）。
 * 收盤價跨越格線時：由下往上穿越記為上漲（紅點）、由上往下穿越記為下跌（綠點）。
 */
object GridLevels {
    /** index：發生穿越的 K 棒；levels：當日穿越的格數；levelPrice：最後穿越的那條格線價位。 */
    class Cross(val index: Int, val up: Boolean, val levels: Int, val levelPrice: Double)

    /** 價格所在的格（第 k 格 = 介於 k×step 與 (k+1)×step 之間）。 */
    fun cell(price: Double, step: Double): Long = floor(price / step).toLong()

    fun crossings(close: List<Double>, step: Double): List<Cross> {
        if (!(step > 0.0) || close.size < 2) return emptyList()
        val out = ArrayList<Cross>()
        var prev = cell(close[0], step)
        for (i in 1 until close.size) {
            val c = cell(close[i], step)
            if (c > prev) out.add(Cross(i, true, (c - prev).toInt(), c * step))
            else if (c < prev) out.add(Cross(i, false, (prev - c).toInt(), (c + 1) * step))
            prev = c
        }
        return out
    }

    /** 落在 [lo, hi] 內的格線價位（step 的整數倍，k ≥ 1），由低到高。 */
    fun lines(lo: Double, hi: Double, step: Double): List<Double> {
        if (!(step > 0.0) || hi < lo) return emptyList()
        val first = maxOf(1L, kotlin.math.ceil(lo / step).toLong())
        val last = floor(hi / step).toLong()
        return (first..last).map { it * step }
    }

    /** 只在穿越發生的 K 棒上有值（標在當日收盤價，避免和格線上的其他點疊在一起），其餘為 NaN。 */
    fun points(close: List<Double>, crosses: List<Cross>, up: Boolean): List<Double> {
        val out = MutableList(close.size) { Double.NaN }
        crosses.filter { it.up == up }.forEach { out[it.index] = close[it.index] }
        return out
    }
}
