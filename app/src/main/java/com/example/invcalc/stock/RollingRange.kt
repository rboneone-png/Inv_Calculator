package com.example.invcalc.stock

/**
 * 滾動區間分析：每個月都往前看 3 個月（含當月），取區間最高、最低價，
 * 振幅 ＝ (最高 − 最低) ÷ 最低 × 100%。
 * 紅綠判定（比較區間內高點、低點所在的月份）：
 *  - 最低點月份早於最高點月份（先低後高）→ 紅（上漲）
 *  - 最高點月份早於最低點月份（先高後低）→ 綠（下跌）
 *  - 高低點在同一個月 → 比較第 3 個月高點與第 1 個月高點：≥ 紅、< 綠
 *  - 高點（或低點）有並列時取最早的月份。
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
        val reason: String,      // 判定說明
        val up: Boolean          // 紅（上漲）／綠（下跌）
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
            val (up, why) = judge(w)
            out.add(Point(cur.label, cur.close, h, l, (h - l) / l * 100.0, why, up))
        }
        return out
    }

    /** 判定一個 3 個月視窗是紅（true）或綠（false），並回傳說明。 */
    fun judge(w: List<Month>): Pair<Boolean, String> {
        var hi = 0; var lo = 0
        for (k in 1 until w.size) {
            if (w[k].high > w[hi].high) hi = k
            if (w[k].low < w[lo].low) lo = k
        }
        return when {
            lo < hi -> true to "先低後高（低 ${w[lo].label}、高 ${w[hi].label}）"
            lo > hi -> false to "先高後低（高 ${w[hi].label}、低 ${w[lo].label}）"
            else -> {
                val first = w.first(); val last = w.last()
                if (last.high >= first.high) true to "高低同月（${w[hi].label}），第3月高點 ≥ 第1月高點"
                else false to "高低同月（${w[hi].label}），第3月高點 < 第1月高點"
            }
        }
    }

    /**
     * 下個月紅綠燈條件（以最近兩個月加上「下個月」組成新視窗）：
     *  - 下個月最高價 > knownHigh（創新高）→ 紅
     *  - 沒創新高但最低價 < knownLow（創新低）→ 綠
     *  - 都沒有（在區間內）→ innerRed：true 紅、false 綠、null 要看下個月最高價是否 ≥ thresholdHigh
     */
    class Next(
        val knownHigh: Double, val knownLow: Double,
        val innerRed: Boolean?, val thresholdHigh: Double, val innerNote: String
    )

    fun next(months: List<Month>): Next? {
        if (months.size < 2) return null
        val m2 = months[months.size - 2]; val m3 = months.last()
        val hk = if (m3.high > m2.high) 1 else 0     // 0 = m2、1 = m3（並列取較早）
        val lk = if (m3.low < m2.low) 1 else 0
        val h = if (hk == 0) m2.high else m3.high
        val l = if (lk == 0) m2.low else m3.low
        return when {
            lk < hk -> Next(h, l, true, m2.high, "區間內震盪：先低後高")
            lk > hk -> Next(h, l, false, m2.high, "區間內震盪：先高後低")
            hk == 0 -> Next(h, l, false, m2.high, "區間內震盪：高低點同在 ${m2.label}")
            else -> Next(h, l, null, m2.high, "區間內震盪：高低點同在 ${m3.label}，看下個月最高價是否 ≥ ${"%.2f".format(m2.high)}")
        }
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
