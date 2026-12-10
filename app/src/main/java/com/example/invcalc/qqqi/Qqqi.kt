package com.example.invcalc.qqqi

import com.example.invcalc.stock.DateUtil
import com.example.invcalc.stock.Http
import org.json.JSONObject
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.net.URLEncoder

/** 一筆配息。epochDay 為配息（除息）日。 */
class Div(val epochDay: Long, val amount: Double)

class ChartInfo(val price: Double?, val dividends: List<Div>)

/** 股價、配息與匯率資料來源：Yahoo Finance（非官方、免金鑰）。 */
object QqqiApi {
    const val DEFAULT_FX = 32.0
    const val AVG_COUNT = 6

    fun parse(json: String): ChartInfo {
        val chart = JSONObject(json).getJSONObject("chart")
        if (!chart.isNull("error")) {
            val desc = chart.getJSONObject("error").optString("description", "")
            throw IllegalArgumentException(if (desc.isBlank()) "查無資料" else desc)
        }
        if (chart.isNull("result")) throw IllegalArgumentException("查無資料")
        val result = chart.getJSONArray("result").getJSONObject(0)

        // 股價：優先用即時價，否則取最後一筆有效收盤價
        var price = result.optJSONObject("meta")?.optDouble("regularMarketPrice", Double.NaN) ?: Double.NaN
        if (!price.isFinite() || price <= 0) {
            price = Double.NaN
            val close = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close")
            if (close != null) {
                for (i in close.length() - 1 downTo 0) {
                    if (!close.isNull(i) && close.optDouble(i, Double.NaN) > 0) {
                        price = close.getDouble(i)
                        break
                    }
                }
            }
        }

        // 配息
        val divs = ArrayList<Div>()
        val ev = result.optJSONObject("events")?.optJSONObject("dividends")
        if (ev != null) {
            val keys = ev.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = ev.optJSONObject(k) ?: continue
                val amount = o.optDouble("amount", Double.NaN)
                val ts = o.optLong("date", k.toLongOrNull() ?: 0L)
                if (amount.isFinite() && amount > 0 && ts > 0) divs.add(Div(Math.floorDiv(ts, 86400L), amount))
            }
        }
        divs.sortBy { it.epochDay }
        return ChartInfo(if (price.isFinite() && price > 0) price else null, divs)
    }

    private fun chartUrl(symbol: String, range: String, events: Boolean) =
        "https://query1.finance.yahoo.com/v8/finance/chart/" + URLEncoder.encode(symbol, "UTF-8") +
            "?range=$range&interval=1d" + (if (events) "&events=div" else "")

    private fun fetch(symbol: String, range: String, events: Boolean): ChartInfo {
        val (code, body) = Http.get(chartUrl(symbol, range, events))
        if (code in 200..299) return parse(body)
        val msg = try {
            parse(body)
            null
        } catch (e: IllegalArgumentException) {
            e.message
        } catch (e: Exception) {
            null
        }
        throw IllegalStateException(msg ?: "連線失敗（HTTP $code）")
    }

    /** QQQI 股價與近一年配息。需在背景執行緒呼叫。 */
    fun fetchQqqi(): ChartInfo = fetch("QQQI", "1y", true)

    /** QQQI 完整配息歷史（回測用）。需在背景執行緒呼叫。 */
    fun fetchDividendHistory(): List<Div> = fetch("QQQI", "max", true).dividends

    /** 美元兌台幣近 5 年每日匯率（epochDay 與收盤價，依日期排序）。需在背景執行緒呼叫。 */
    fun fetchFxHistory(): List<Pair<Long, Double>> {
        val (code, body) = Http.get(chartUrl("TWD=X", "5y", false))
        if (code !in 200..299) throw IllegalStateException("連線失敗（HTTP $code）")
        return parseSeries(body)
    }

    fun parseSeries(json: String): List<Pair<Long, Double>> {
        val chart = JSONObject(json).getJSONObject("chart")
        if (chart.isNull("result")) return emptyList()
        val result = chart.getJSONArray("result").getJSONObject(0)
        val ts = result.optJSONArray("timestamp") ?: return emptyList()
        val close = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close")
            ?: return emptyList()
        val out = ArrayList<Pair<Long, Double>>()
        for (i in 0 until minOf(ts.length(), close.length())) {
            if (close.isNull(i)) continue
            val v = close.optDouble(i, Double.NaN)
            if (v in 20.0..50.0) out.add(Math.floorDiv(ts.getLong(i), 86400L) to v)
        }
        out.sortBy { it.first }
        return out
    }

    /** 美元兌台幣即時匯率（Yahoo 代號 TWD=X）。取不到或不合理時丟出例外。 */
    fun fetchUsdTwd(): Double {
        val p = fetch("TWD=X", "5d", false).price ?: throw IllegalStateException("查無匯率")
        if (p !in 20.0..50.0) throw IllegalStateException("匯率數值不合理：$p")
        return p
    }

    /** 最近 n 次配息（依日期排序後取最後 n 筆）。 */
    fun lastDividends(divs: List<Div>, n: Int = AVG_COUNT): List<Div> = divs.sortedBy { it.epochDay }.takeLast(n)

    /** 月配息平均值＝最近 n 次（QQQI 為月配息，約 6 個月）配息的平均。沒有配息資料時回傳 null。 */
    fun averageDividend(divs: List<Div>, n: Int = AVG_COUNT): Double? {
        val last = lastDividends(divs, n)
        if (last.isEmpty()) return null
        return last.fold(BigDecimal.ZERO) { acc, d -> acc.add(BigDecimal.valueOf(d.amount)) }
            .divide(BigDecimal(last.size), 10, RoundingMode.HALF_UP).toDouble()
    }
}

/**
 * 股息試算（以 BigDecimal 計算，避免浮點誤差影響「捨去」與「四捨五入」）。
 *  C = A ÷ H ÷ B，小數點捨去
 *  E = C × D
 *  F = E × H，小數點四捨五入
 *  G = F × 12，小數點四捨五入
 */
object QqqiCalc {
    class Result(
        val shares: Long,          // C 股數
        val monthlyUsd: Double,    // E 月股息收入（USD）
        val monthlyNt: Long,       // F 月股息收入（NT）
        val yearlyNt: Long,        // G 年股息（NT）
        val investedNt: Double     // 實際買入金額（NT，參考）
    )

    fun compute(amountNt: Double, rate: Double, price: Double, monthlyDivUsd: Double): Result? {
        if (!(amountNt >= 0.0 && rate > 0.0 && price > 0.0 && monthlyDivUsd >= 0.0)) return null
        if (!(amountNt.isFinite() && rate.isFinite() && price.isFinite() && monthlyDivUsd.isFinite())) return null
        val a = BigDecimal.valueOf(amountNt)
        val h = BigDecimal.valueOf(rate)
        val b = BigDecimal.valueOf(price)
        val d = BigDecimal.valueOf(monthlyDivUsd)
        // A ÷ H ÷ B = A ÷ (H × B)，一次除並直接捨去小數
        val shares = a.divide(h.multiply(b), 0, RoundingMode.DOWN)
        val monthlyUsd = shares.multiply(d)
        val monthlyNt = monthlyUsd.multiply(h).setScale(0, RoundingMode.HALF_UP)
        val yearlyNt = monthlyNt.multiply(BigDecimal(12)).setScale(0, RoundingMode.HALF_UP)
        val invested = shares.multiply(b).multiply(h)
        return Result(shares.toLong(), monthlyUsd.toDouble(), monthlyNt.toLong(), yearlyNt.toLong(), invested.toDouble())
    }

    /** 把數字轉成不含科學記號的字串（供輸入欄位使用）。 */
    fun plain(v: Double, scale: Int): String =
        BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    /**
     * L 每月繳款：本息平均攤還，小數點四捨五入。
     *  月利率 i = 年利率 ÷ 12；每月繳款 = I × i × (1+i)^K ÷ ((1+i)^K − 1)；利率為 0 時 = I ÷ K。
     * 輸入無效（金額 < 0、利率 < 0、期數 < 1）時回傳 null。
     */
    fun loanPayment(principalNt: Double, annualRatePct: Double, months: Int): Long? {
        if (!(principalNt >= 0.0 && annualRatePct >= 0.0 && months >= 1)) return null
        if (!(principalNt.isFinite() && annualRatePct.isFinite())) return null
        val mc = MathContext(40)
        val p = BigDecimal.valueOf(principalNt)
        val i = BigDecimal.valueOf(annualRatePct).divide(BigDecimal(1200), mc)
        val pay = if (i.signum() == 0) {
            p.divide(BigDecimal(months), mc)
        } else {
            val base = BigDecimal.ONE.add(i)
            var pow = BigDecimal.ONE
            repeat(months) { pow = pow.multiply(base, mc) }
            p.multiply(i, mc).multiply(pow, mc).divide(pow.subtract(BigDecimal.ONE, mc), mc)
        }
        return pay.setScale(0, RoundingMode.HALF_UP).toLong()
    }

    /** M 每月平衡預估-稅前 = F（每月股息收入 NT）− L（每月繳款）。負數代表每月需自行補貼。 */
    fun monthlyBalance(monthlyDividendNt: Long, monthlyPaymentNt: Long): Long = monthlyDividendNt - monthlyPaymentNt

    /** P 公式中的係數。 */
    const val P_FACTOR = "0.95"
    const val DEFAULT_TAX_PCT = 30.0 // O 美國預扣稅率預設值（%）

    /**
     * N 月預扣稅股息（NT）= F × O，小數點四捨五入。O 為美國預扣稅率（%，0–100）。
     * 稅率不在 0–100 之間時回傳 null。
     */
    fun withholdingNt(monthlyNt: Long, taxRatePct: Double): Long? {
        if (!(taxRatePct.isFinite() && taxRatePct >= 0.0 && taxRatePct <= 100.0) || monthlyNt < 0) return null
        return BigDecimal(monthlyNt).multiply(BigDecimal.valueOf(taxRatePct)).divide(BigDecimal(100))
            .setScale(0, RoundingMode.HALF_UP).toLong()
    }

    /** P 年預扣總額（NT）= N × 0.95 × 12，小數點四捨五入（只在最後取整一次）。 */
    fun annualWithheldTotal(withholdingNt: Long): Long =
        BigDecimal(withholdingNt).multiply(BigDecimal(P_FACTOR)).multiply(BigDecimal(12))
            .setScale(0, RoundingMode.HALF_UP).toLong()

    /** Q 每月平衡預估-稅後 = F − N − L（每月股息收入 − 月預扣稅股息 − 每月繳款）。 */
    fun monthlyBalanceAfterTax(monthlyDividendNt: Long, withholdingNt: Long, monthlyPaymentNt: Long): Long =
        monthlyDividendNt - withholdingNt - monthlyPaymentNt
}

/**
 * QQQI 回測（所有金額四捨五入到整數）。
 *  第一筆不計算，只代入初始庫存；第二筆起：
 *   配息(NT) = 當月配息(USD) × 當時匯率 × 股數 C
 *   預扣金額 = 配息(NT) × 0.3
 *   預扣退款 = 前一年度預扣金額總和（每年第一筆發放一次）
 *   庫存 = 配息 − 預扣金額 − 每月繳款 + 預扣退款 + 上一筆庫存
 *  沒有實際配息的月份，配息以前 6 期（已計算者）的平均值代入。
 */
object QqqiBacktest {
    const val WITHHOLD_FACTOR = "0.3"
    const val AVG_PERIODS = 6

    class Row(
        val year: Int, val month: Int,
        val label: String,        // 日期（實際配息日；無資料為「yyyy-MM」，estimated=true）
        val estimated: Boolean,
        val first: Boolean,       // 第一筆：不計算
        val dividendNt: Long, val paymentNt: Long, val withheldNt: Long, val refundNt: Long,
        val stockNt: Long
    )

    /** 取「當日或之前最近一個交易日」的匯率；Long.MAX_VALUE 取最新；沒有資料用 fallback。 */
    fun fxLookup(series: List<Pair<Long, Double>>, fallback: Double): (Long) -> Double = { day ->
        if (series.isEmpty()) fallback
        else if (day >= series.last().first) series.last().second
        else if (day < series.first().first) series.first().second
        else {
            var lo = 0; var hi = series.lastIndex
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (series[mid].first <= day) lo = mid else hi = mid - 1
            }
            series[lo].second
        }
    }

    /** 匯出 CSV（開頭加 BOM，Excel 開啟中文不亂碼）。第一筆的計算欄位留空；備註欄標示預估月份。 */
    fun toCsv(rows: List<Row>): String {
        val sb = StringBuilder("\uFEFF")
        sb.append("日期,QQQI配息(NT),每月繳款(NT),預扣金額(NT),預扣退款(NT),庫存金額(NT),備註\r\n")
        rows.forEach { r ->
            val note = if (r.first) "初始庫存" else if (r.estimated) "預估（前6期平均）" else ""
            if (r.first) sb.append("${r.label},,,,,${r.stockNt},$note\r\n")
            else sb.append("${r.label},${r.dividendNt},${r.paymentNt},${r.withheldNt},${r.refundNt},${r.stockNt},$note\r\n")
        }
        return sb.toString()
    }

    private fun round(v: BigDecimal) = v.setScale(0, RoundingMode.HALF_UP).toLong()

    fun compute(
        startYear: Int, startMonth: Int, periods: Int,
        initialNt: Long, shares: Long, paymentNt: Long,
        divs: List<Div>, fxAt: (Long) -> Double
    ): List<Row> {
        if (periods < 1 || startMonth !in 1..12) return emptyList()
        val sorted = divs.sortedBy { it.epochDay }
        val rows = ArrayList<Row>()
        val keep = BigDecimal(WITHHOLD_FACTOR)
        for (idx in 0 until periods) {
            val ym = startYear * 12 + (startMonth - 1) + idx
            val y = Math.floorDiv(ym, 12); val m = Math.floorMod(ym, 12) + 1
            val actual = sorted.lastOrNull { val (dy, dm, _) = DateUtil.civil(it.epochDay); dy == y && dm == m }
            val label = if (actual != null) DateUtil.format(actual.epochDay)
            else String.format(java.util.Locale.US, "%04d-%02d", y, m)
            if (idx == 0) {
                rows.add(Row(y, m, label, actual == null, true, 0, 0, 0, 0, initialNt))
                continue
            }
            val div: Long = if (actual != null) {
                round(BigDecimal.valueOf(actual.amount).multiply(BigDecimal.valueOf(fxAt(actual.epochDay))).multiply(BigDecimal(shares)))
            } else {
                val prev = rows.filter { !it.first }.takeLast(AVG_PERIODS)
                if (prev.isNotEmpty()) {
                    round(prev.fold(BigDecimal.ZERO) { a, r -> a.add(BigDecimal(r.dividendNt)) }
                        .divide(BigDecimal(prev.size), 10, RoundingMode.HALF_UP))
                } else {
                    val avg = QqqiApi.averageDividend(sorted) ?: 0.0
                    round(BigDecimal.valueOf(avg).multiply(BigDecimal.valueOf(fxAt(Long.MAX_VALUE))).multiply(BigDecimal(shares)))
                }
            }
            val withheld = round(BigDecimal(div).multiply(keep))
            val refund = if (y != rows.last().year)
                rows.filter { !it.first && it.year == y - 1 }.sumOf { it.withheldNt } else 0L
            val stock = div - withheld - paymentNt + refund + rows.last().stockNt
            rows.add(Row(y, m, label, actual == null, false, div, paymentNt, withheld, refund, stock))
        }
        return rows
    }
}
