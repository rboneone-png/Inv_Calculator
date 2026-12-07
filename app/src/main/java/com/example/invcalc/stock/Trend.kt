package com.example.invcalc.stock

import kotlin.math.sqrt

/** 動態線（移動平均）、動能線（變動率）、趨勢線（線性迴歸）的純計算。 */
object Trend {

    /** 簡單移動平均；前 n-1 個為 NaN。 */
    fun sma(close: List<Double>, n: Int): List<Double> {
        val out = ArrayList<Double>(close.size)
        var sum = 0.0
        for (i in close.indices) {
            sum += close[i]
            if (i >= n) sum -= close[i - n]
            out.add(if (i >= n - 1) sum / n else Double.NaN)
        }
        return out
    }

    class Cross(val index: Int, val golden: Boolean)

    /** 短均線與長均線的交叉點（golden = 短線由下往上穿越長線）。 */
    fun crosses(short: List<Double>, long: List<Double>): List<Cross> {
        val out = ArrayList<Cross>()
        for (i in 1 until short.size) {
            val a0 = short[i - 1] - long[i - 1]
            val a1 = short[i] - long[i]
            if (!a0.isFinite() || !a1.isFinite()) continue
            if (a0 <= 0 && a1 > 0) out.add(Cross(i, true))
            else if (a0 >= 0 && a1 < 0) out.add(Cross(i, false))
        }
        return out
    }

    /** 動能線＝N 根變動率（%）：(收盤 / N 根前收盤 − 1) × 100；前 n 個為 NaN。 */
    fun momentum(close: List<Double>, n: Int): List<Double> =
        close.indices.map { i -> if (i >= n && close[i - n] != 0.0) (close[i] / close[i - n] - 1.0) * 100.0 else Double.NaN }

    class LinReg(
        val slope: Double,        // 每根 K 棒的價格變化
        val intercept: Double,
        val r2: Double,
        val sigma: Double,        // 殘差標準差
        val fitted: List<Double>, // 長度 = window
        val start: Int            // 在原序列中的起始索引
    )

    /** 取最後 window 根收盤價做線性迴歸（x = 0..window-1）。 */
    fun linreg(close: List<Double>, window: Int): LinReg? {
        if (window < 3 || close.size < window) return null
        val start = close.size - window
        val ys = close.subList(start, close.size)
        val m = window.toDouble()
        val xMean = (m - 1) / 2.0
        val yMean = ys.average()
        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for (i in ys.indices) {
            val dx = i - xMean
            val dy = ys[i] - yMean
            sxx += dx * dx
            sxy += dx * dy
            syy += dy * dy
        }
        val slope = if (sxx > 0) sxy / sxx else 0.0
        val intercept = yMean - slope * xMean
        val fitted = ys.indices.map { intercept + slope * it }
        var sse = 0.0
        for (i in ys.indices) { val e = ys[i] - fitted[i]; sse += e * e }
        val r2 = if (syy > 1e-12) 1.0 - sse / syy else 1.0
        return LinReg(slope, intercept, r2.coerceIn(0.0, 1.0), sqrt(sse / m), fitted, start)
    }
}
