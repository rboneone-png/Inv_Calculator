package com.example.invcalc.stock

/**
 * 滾動區間分析：每個月都往前看 3 個月（含當月），取區間最高、最低價，
 * 振幅 ＝ (最高 − 最低) ÷ 最低 × 100%；當月漲跌 ＝ 當月收盤 vs. 上月收盤（上漲紅、下跌綠）。
 */
object RollingRange {
    const val WINDOW = 3

    class Month(val year: Int, val month: Int, val close: Double, val high: Double, val low: Double) {
        val label: String get() = String.format(java.util.Locale.US, "%04d-%02d", year, month)
    }

    class Point(
        val label: String,
        val close: Double,
        val high3: Double,
        val low3: Double,
        val ampPct: Double,      // 近 3 個月區間振幅 %
        val changePct: Double,   // 當月收盤相對上月收盤的漲跌 %
        val up: Boolean          // 當月上漲（紅）／下跌（綠）
    ) {
        /** 當月收盤在 3 個月區間中的位置：0 = 最低、1 = 最高。 */
        val position: Double get() = if (high3 > low3) (close - low3) / (high3 - low3) else 0.5
    }

    /** 以月為單位彙整日線（依日期排序的 bars）。 */
    fun months(bars: List<Bar>): List<Month> {
        val out = ArrayList<Month>()
        var key = -1; var y = 0; var m = 0
        var close = 0.0; var hi = Double.NEGATIVE_INFINITY; var lo = Double.POSITIVE_INFINITY
        fun flush() { if (key >= 0) out.add(Month(y, m, close, hi, lo)) }
        for (b in bars) {
            val (yy, mm, _) = DateUtil.civil(b.epochDay)
            val k = yy * 12 + mm
            if (k != key) {
                flush()
                key = k; y = yy; m = mm
                hi = Double.NEGATIVE_INFINITY; lo = Double.POSITIVE_INFINITY
            }
            close = b.close
            if (b.high > hi) hi = b.high
            if (b.low < lo) lo = b.low
        }
        flush()
        return out
    }

    /** 每個月一個點（需有前 2 個月與上月收盤，所以從第 3 個月起）。 */
    fun analyze(months: List<Month>): List<Point> {
        val out = ArrayList<Point>()
        for (i in (WINDOW - 1) until months.size) {
            val w = months.subList(i - WINDOW + 1, i + 1)
            val h = w.maxOf { it.high }
            val l = w.minOf { it.low }
            if (!(l > 0.0)) continue
            val cur = months[i]
            val prev = months[i - 1].close
            val chg = if (prev > 0.0) (cur.close - prev) / prev * 100.0 else 0.0
            out.add(Point(cur.label, cur.close, h, l, (h - l) / l * 100.0, chg, cur.close > prev))
        }
        return out
    }

    class Stat(val name: String, val total: Int, val ups: Int) {
        val upRate: Double get() = if (total == 0) Double.NaN else ups * 100.0 / total
    }

    fun median(v: List<Double>): Double {
        if (v.isEmpty()) return Double.NaN
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    /**
     * 歷史統計：某個月處於某種狀態時，「下個月」收紅（上漲）的比例。
     * 回傳 [位置在區間上半, 位置在區間下半, 振幅 ≥ 中位數, 振幅 < 中位數]。
     */
    fun stats(points: List<Point>): List<Stat> {
        val med = median(points.map { it.ampPct })
        fun count(name: String, pred: (Point) -> Boolean): Stat {
            var t = 0; var u = 0
            for (i in 0 until points.size - 1) if (pred(points[i])) { t++; if (points[i + 1].up) u++ }
            return Stat(name, t, u)
        }
        return listOf(
            count("收盤位於區間上半") { it.position >= 0.5 },
            count("收盤位於區間下半") { it.position < 0.5 },
            count("振幅偏大（≥ 中位數）") { it.ampPct >= med },
            count("振幅偏小（< 中位數）") { it.ampPct < med }
        )
    }
}
