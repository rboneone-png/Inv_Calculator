package com.example.invcalc.stock

/** ZigZag：只保留漲跌幅超過門檻的轉折（高點／低點），並由轉折點計算每段的落差百分比與反轉天數。 */
object ZigZag {
    class Pivot(val index: Int, val price: Double, val high: Boolean)

    /** 第 k 段（pivots[k-1] → pivots[k]）：落差百分比與經過的交易日數。 */
    class Leg(val endIndex: Int, val startIndex: Int, val pct: Double, val days: Int, val up: Boolean)

    /**
     * 以收盤價找轉折。價格自最近的極值反向走超過 thresholdPct（%）即確認該極值為轉折。
     * 最後一個轉折是「目前尚未被確認」的極值（之後若再反向超過門檻才會確認）。
     */
    fun pivots(close: List<Double>, thresholdPct: Double): List<Pivot> {
        val n = close.size
        if (n < 2 || thresholdPct <= 0.0) return emptyList()
        val t = thresholdPct / 100.0
        val out = ArrayList<Pivot>()
        var trend = 0
        var loI = 0; var loP = close[0]
        var hiI = 0; var hiP = close[0]
        var extI = 0; var extP = close[0]
        for (i in 1 until n) {
            val p = close[i]
            when (trend) {
                0 -> {
                    if (p < loP) { loI = i; loP = p }
                    if (p > hiP) { hiI = i; hiP = p }
                    if (p >= loP * (1 + t)) {
                        out.add(Pivot(loI, loP, false)); trend = 1; extI = i; extP = p
                    } else if (p <= hiP * (1 - t)) {
                        out.add(Pivot(hiI, hiP, true)); trend = -1; extI = i; extP = p
                    }
                }
                1 -> {
                    if (p > extP) { extI = i; extP = p }
                    else if (p <= extP * (1 - t)) {
                        out.add(Pivot(extI, extP, true)); trend = -1; extI = i; extP = p
                    }
                }
                else -> {
                    if (p < extP) { extI = i; extP = p }
                    else if (p >= extP * (1 + t)) {
                        out.add(Pivot(extI, extP, false)); trend = 1; extI = i; extP = p
                    }
                }
            }
        }
        if (trend != 0) out.add(Pivot(extI, extP, trend == 1))
        return out
    }

    fun legs(pivots: List<Pivot>): List<Leg> =
        (1 until pivots.size).map { k ->
            val a = pivots[k - 1]
            val b = pivots[k]
            Leg(b.index, a.index, (b.price / a.price - 1.0) * 100.0, b.index - a.index, b.high)
        }

    /** 折線：在相鄰轉折之間線性內插；轉折範圍之外為 NaN。 */
    fun line(n: Int, pivots: List<Pivot>): List<Double> {
        val out = MutableList(n) { Double.NaN }
        for (k in 1 until pivots.size) {
            val a = pivots[k - 1]
            val b = pivots[k]
            for (i in a.index..b.index) {
                out[i] = a.price + (b.price - a.price) * (i - a.index).toDouble() / (b.index - a.index)
            }
        }
        return out
    }

    /** 只在轉折點上有值（其餘 NaN）。 */
    fun points(n: Int, pivots: List<Pivot>, high: Boolean): List<Double> {
        val out = MutableList(n) { Double.NaN }
        pivots.filter { it.high == high }.forEach { out[it.index] = it.price }
        return out
    }

    /** 階梯曲線：每一段（前一轉折之後到本轉折為止）都取該段的值。 */
    fun step(n: Int, legs: List<Leg>, value: (Leg) -> Double): List<Double> {
        val out = MutableList(n) { Double.NaN }
        for (g in legs) for (i in g.startIndex + 1..g.endIndex) out[i] = value(g)
        return out
    }

    /** 只在各段終點（轉折點）上有值；up 指定取上升段或下降段。 */
    fun legPoints(n: Int, legs: List<Leg>, up: Boolean, value: (Leg) -> Double): List<Double> {
        val out = MutableList(n) { Double.NaN }
        legs.filter { it.up == up }.forEach { out[it.endIndex] = value(it) }
        return out
    }

    /**
     * 明日轉折觸發價：目前走勢的極值（最後一個未確認轉折）為 extPrice。
     * 上升中（極值為高點）：明日收盤 ≤ confirmPrice 即確認該高點、轉為下降；收盤 > extPrice 則高點上移。
     * 下降中（極值為低點）：明日收盤 ≥ confirmPrice 即確認該低點、轉為上升；收盤 < extPrice 則低點下移。
     */
    class Next(val upTrend: Boolean, val extIndex: Int, val extPrice: Double, val confirmPrice: Double)

    fun next(pivots: List<Pivot>, thresholdPct: Double): Next? {
        val last = pivots.lastOrNull() ?: return null
        if (thresholdPct <= 0.0) return null
        val t = thresholdPct / 100.0
        return if (last.high) Next(true, last.index, last.price, last.price * (1 - t))
        else Next(false, last.index, last.price, last.price * (1 + t))
    }
}
