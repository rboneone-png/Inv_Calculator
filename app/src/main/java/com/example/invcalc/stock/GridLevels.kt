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

    /**
     * 穿越訊號（含緩衝）：價格要比格線再多走 buffer（元）才算穿越，避免在格線附近來回時一直出訊號。
     * 以「已確認的格」c 為準：收盤 ≥ (c+1)×step + buffer → 確認上穿；收盤 < c×step − buffer → 確認下穿。
     * buffer = 0 時就是單純的格線穿越。
     */
    fun crossings(close: List<Double>, step: Double, buffer: Double = 0.0): List<Cross> =
        scan(close, step, buffer).first

    /** 掃描完所有收盤價後「已確認的格」。 */
    fun confirmedCell(close: List<Double>, step: Double, buffer: Double = 0.0): Long =
        scan(close, step, buffer).second

    private fun scan(close: List<Double>, step: Double, buffer: Double): Pair<List<Cross>, Long> {
        if (!(step > 0.0) || close.isEmpty()) return emptyList<Cross>() to 0L
        val b = if (buffer > 0.0) buffer else 0.0
        val out = ArrayList<Cross>()
        var c = cell(close[0], step)
        for (i in 1 until close.size) {
            val p = close[i]
            if (p >= (c + 1) * step + b) {
                val n = floor((p - b) / step).toLong()
                if (n > c) { out.add(Cross(i, true, (n - c).toInt(), n * step)); c = n }
            } else if (p < c * step - b) {
                val n = floor((p + b) / step).toLong()
                if (n < c) { out.add(Cross(i, false, (c - n).toInt(), (n + 1) * step)); c = n }
            }
        }
        return out to c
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
