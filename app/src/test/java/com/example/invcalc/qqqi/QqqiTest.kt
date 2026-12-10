package com.example.invcalc.qqqi

import com.example.invcalc.stock.DateUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QqqiTest {

    @Test
    fun basicExample() {
        // A=100,000 NT、H=32、B=50 USD → 100000/32/50 = 62.5 → 62 股
        val r = QqqiCalc.compute(100000.0, 32.0, 50.0, 0.5)!!
        assertEquals(62L, r.shares)
        assertEquals(31.0, r.monthlyUsd, 1e-9)      // E = 62 × 0.5
        assertEquals(992L, r.monthlyNt)             // F = 31 × 32
        assertEquals(11904L, r.yearlyNt)            // G = 992 × 12
        assertEquals(62 * 50.0 * 32.0, r.investedNt, 1e-6)
    }

    @Test
    fun sharesAreTruncatedNotRounded() {
        // 9.99… 股也只能買 9 股
        assertEquals(9L, QqqiCalc.compute(99.99, 1.0, 10.0, 0.0)!!.shares)
        assertEquals(0L, QqqiCalc.compute(100.0, 32.0, 50.0, 0.5)!!.shares) // 不足 1 股
    }

    @Test
    fun floatingPointNoiseDoesNotBreakFloor() {
        // 浮點數 0.3 / 0.1 = 2.9999999999999996，直接 floor 會得到 2；BigDecimal 應得 3
        assertEquals(2.9999999999999996, 0.3 / 0.1, 0.0)
        assertEquals(3L, QqqiCalc.compute(0.3, 0.1, 1.0, 0.0)!!.shares)
    }

    @Test
    fun roundingIsHalfUp() {
        // E = 2 × 1.0 = 2、H = 52.25 → F = 104.5 → 四捨五入為 105（銀行家捨入會是 104）
        val r = QqqiCalc.compute(2 * 52.25 * 1.0, 52.25, 1.0, 1.0)!!
        assertEquals(2L, r.shares)
        assertEquals(105L, r.monthlyNt)
        assertEquals(105L * 12, r.yearlyNt)
        // 104.4999 → 104
        assertEquals(104L, QqqiCalc.compute(2 * 52.2495, 52.2495, 1.0, 1.0)!!.monthlyNt) // 104.499 → 104
    }

    @Test
    fun yearlyUsesRoundedMonthly() {
        // F 先四捨五入再乘 12：E = 3.333、H = 31.5 → F = 104.9895 → 105，G = 1260
        // （若用未取整的 F 計算則是 104.9895 × 12 = 1259.874 → 1260，此例相同；再看下例）
        val r = QqqiCalc.compute(3 * 31.5, 31.5, 1.0, 1.111)!!
        assertEquals(3L, r.shares)
        assertEquals(105L, r.monthlyNt)       // 3 × 1.111 × 31.5 = 104.9895
        assertEquals(1260L, r.yearlyNt)       // 105 × 12
        // 另一例：F 的小數 0.4 被捨去後再乘 12，與先乘 12 再取整不同
        val r2 = QqqiCalc.compute(10.0 * 1.0, 1.0, 1.0, 0.0404)!!   // E = 10 × 0.0404 = 0.404 → F = 0
        assertEquals(0L, r2.monthlyNt)
        assertEquals(0L, r2.yearlyNt)
    }

    @Test
    fun invalidInputs() {
        assertNull(QqqiCalc.compute(-1.0, 32.0, 50.0, 0.5))
        assertNull(QqqiCalc.compute(1000.0, 0.0, 50.0, 0.5))
        assertNull(QqqiCalc.compute(1000.0, 32.0, 0.0, 0.5))
        assertNull(QqqiCalc.compute(1000.0, 32.0, 50.0, -0.1))
        assertNull(QqqiCalc.compute(Double.NaN, 32.0, 50.0, 0.5))
        assertNotNull(QqqiCalc.compute(0.0, 32.0, 50.0, 0.5)) // 投入 0 → 0 股，仍可計算
    }

    @Test
    fun parseChartWithDividends() {
        val json = """
        {"chart":{"result":[{"meta":{"regularMarketPrice":51.23},
        "events":{"dividends":{
          "1700000000":{"amount":0.60,"date":1700000000},
          "1710000000":{"amount":0.50,"date":1710000000},
          "1720000000":{"amount":0.52,"date":1720000000},
          "1730000000":{"amount":0.48,"date":1730000000},
          "1740000000":{"amount":0.55,"date":1740000000},
          "1750000000":{"amount":0.56,"date":1750000000},
          "1760000000":{"amount":0.54,"date":1760000000},
          "1705000000":{"amount":0.0,"date":1705000000}}},
        "indicators":{"quote":[{"close":[50.0,null,51.0]}]}}],"error":null}}
        """.trimIndent()
        val info = QqqiApi.parse(json)
        assertEquals(51.23, info.price!!, 1e-12)
        assertEquals(7, info.dividends.size)                 // 金額為 0 的略過
        assertTrue(info.dividends.zipWithNext().all { (a, b) -> a.epochDay <= b.epochDay }) // 依日期排序
        // 最近 6 次：0.50, 0.52, 0.48, 0.55, 0.56, 0.54 → 平均 0.525
        assertEquals(6, QqqiApi.lastDividends(info.dividends).size)
        assertEquals(0.525, QqqiApi.averageDividend(info.dividends)!!, 1e-12)
        assertEquals(DateUtil.format(Math.floorDiv(1760000000L, 86400L)), DateUtil.format(info.dividends.last().epochDay))
    }

    @Test
    fun parseFallsBackToLastCloseAndHandlesErrors() {
        val noMeta = """{"chart":{"result":[{"meta":{},"indicators":{"quote":[{"close":[50.0,null,51.5,null]}]}}],"error":null}}"""
        assertEquals(51.5, QqqiApi.parse(noMeta).price!!, 1e-12)
        assertTrue(QqqiApi.parse(noMeta).dividends.isEmpty())
        assertNull(QqqiApi.averageDividend(emptyList()))
        // 不足 6 次就用現有的平均
        assertEquals(0.5, QqqiApi.averageDividend(listOf(Div(1, 0.4), Div(2, 0.6)))!!, 1e-12)
        var msg: String? = null
        try {
            QqqiApi.parse("""{"chart":{"result":null,"error":{"code":"Not Found","description":"No data found"}}}""")
        } catch (e: IllegalArgumentException) {
            msg = e.message
        }
        assertEquals("No data found", msg)
    }

    @Test
    fun plainFormatting() {
        assertEquals("0.525", QqqiCalc.plain(0.525, 6))
        assertEquals("32", QqqiCalc.plain(32.0, 4))
        assertEquals("31.7425", QqqiCalc.plain(31.74250000001, 4))
        assertEquals("10000000", QqqiCalc.plain(1.0E7, 2))
    }

    @Test
    fun loanPaymentMatchesStandardAmortization() {
        // 預期值以獨立的高精度計算驗證
        assertEquals(5299L, QqqiCalc.loanPayment(1_000_000.0, 2.5, 240))   // 5299.0289…
        assertEquals(8885L, QqqiCalc.loanPayment(100_000.0, 12.0, 12))     // 8884.8788… → 四捨五入
        assertEquals(4216L, QqqiCalc.loanPayment(1_000_000.0, 3.0, 360))   // 4216.0403…
        assertEquals(5147L, QqqiCalc.loanPayment(1_000_000.0, 2.185, 240)) // 5146.9144…
        assertEquals(11391L, QqqiCalc.loanPayment(3_000_000.0, 2.2, 360))  // 11391.0252…
    }

    @Test
    fun loanPaymentZeroRateAndEdgeCases() {
        assertEquals(10000L, QqqiCalc.loanPayment(120_000.0, 0.0, 12))     // 零利率：本金 ÷ 期數
        assertEquals(0L, QqqiCalc.loanPayment(0.0, 2.5, 240))              // 貸款 0 → 每月 0
        // 1 期：一次還清本金加 1 個月利息 = 1,000,000 × (1 + 2.5%/12) = 1,002,083.33 → 1,002,083
        assertEquals(1_002_083L, QqqiCalc.loanPayment(1_000_000.0, 2.5, 1))
        assertNull(QqqiCalc.loanPayment(-1.0, 2.5, 240))
        assertNull(QqqiCalc.loanPayment(1_000_000.0, -0.1, 240))
        assertNull(QqqiCalc.loanPayment(1_000_000.0, 2.5, 0))
        assertNull(QqqiCalc.loanPayment(Double.NaN, 2.5, 240))
    }

    @Test
    fun loanPaymentRoundsHalfUp() {
        // 零利率下 100 ÷ 8 = 12.5 → 四捨五入為 13（銀行家捨入會是 12）
        assertEquals(13L, QqqiCalc.loanPayment(100.0, 0.0, 8))
        assertEquals(12L, QqqiCalc.loanPayment(99.0, 0.0, 8)) // 12.375 → 12
    }

    @Test
    fun monthlyBalance() {
        assertEquals(992L - 5299L, QqqiCalc.monthlyBalance(992L, 5299L)) // 負數：每月需補貼
        assertEquals(500L, QqqiCalc.monthlyBalance(5800L, 5300L))
    }

    @Test
    fun loanUsesInvestmentAmountAsPrincipal() {
        // I = A：貸款金額即投入金額；F 來自股息試算
        val a = 1_000_000.0
        val r = QqqiCalc.compute(a, 32.0, 50.0, 0.5)!!             // C = 625 股、E = 312.5 USD、F = 10000 NT
        assertEquals(625L, r.shares)
        assertEquals(10000L, r.monthlyNt)
        val l = QqqiCalc.loanPayment(a, 2.5, 240)!!                 // 5299
        assertEquals(10000L - 5299L, QqqiCalc.monthlyBalance(r.monthlyNt, l)) // M = 4701
    }

    @Test
    fun withholdingAndAnnualTotal() {
        // F = 992、O = 30% → N = 297.6 → 298；P = 298 × 0.95 × 12 = 3397.2 → 3397
        val n = QqqiCalc.withholdingNt(992L, 30.0)!!
        assertEquals(298L, n)
        assertEquals(3397L, QqqiCalc.annualWithheldTotal(n))
    }

    @Test
    fun withholdingRoundsHalfUp() {
        // N = 5 × 50% = 2.5 → 3（四捨五入）；P = 3 × 0.95 × 12 = 34.2 → 34
        assertEquals(3L, QqqiCalc.withholdingNt(5L, 50.0))
        assertEquals(34L, QqqiCalc.annualWithheldTotal(3L))
        // N = 10 × 5% = 0.5 → 1（銀行家捨入會是 0）；P = 1 × 11.4 = 11.4 → 11
        assertEquals(1L, QqqiCalc.withholdingNt(10L, 5.0))
        assertEquals(11L, QqqiCalc.annualWithheldTotal(1L))
        // 進位：N = 2 → 22.8 → 23；整除：N = 5 → 57.0 → 57
        assertEquals(23L, QqqiCalc.annualWithheldTotal(2L))
        assertEquals(57L, QqqiCalc.annualWithheldTotal(5L))
    }

    @Test
    fun annualTotalRoundsOnlyOnce() {
        // 先乘 12 再取整一次：298 × 11.4 = 3397.2 → 3397
        // 若先把 298 × 0.95 = 283.1 取整成 283 再 × 12 = 3396，結果不同
        assertEquals(3397L, QqqiCalc.annualWithheldTotal(298L))
    }

    @Test
    fun withholdingEdgeCases() {
        assertEquals(0L, QqqiCalc.withholdingNt(992L, 0.0))        // 不扣稅
        assertEquals(992L, QqqiCalc.withholdingNt(992L, 100.0))    // 全額預扣
        assertEquals(0L, QqqiCalc.annualWithheldTotal(0L))         // N = 0 → P = 0
        assertEquals(11309L, QqqiCalc.annualWithheldTotal(992L))   // 992 × 11.4 = 11308.8 → 11309
        assertNull(QqqiCalc.withholdingNt(992L, -1.0))
        assertNull(QqqiCalc.withholdingNt(992L, 100.1))
        assertNull(QqqiCalc.withholdingNt(992L, Double.NaN))
        assertEquals(0L, QqqiCalc.withholdingNt(0L, 30.0))
        assertEquals(30.0, QqqiCalc.DEFAULT_TAX_PCT, 0.0)
    }

    @Test
    fun fullChainWithDefaults() {
        // A = 1,000,000、B = 50、H = 32、D = 0.5 → C = 625、E = 312.5 USD、F = 10,000
        // 預設 O = 30% → N = 3,000；P = 3,000 × 0.95 × 12 = 34,200
        val r = QqqiCalc.compute(1_000_000.0, 32.0, 50.0, 0.5)!!
        val n = QqqiCalc.withholdingNt(r.monthlyNt, QqqiCalc.DEFAULT_TAX_PCT)!!
        assertEquals(10_000L, r.monthlyNt)
        assertEquals(3_000L, n)
        assertEquals(34_200L, QqqiCalc.annualWithheldTotal(n))
        // 預設 J = 4%、K = 84：100 萬的每月繳款 = 13,668.806… → 13,669（獨立計算驗證）
        val l = QqqiCalc.loanPayment(1_000_000.0, 4.0, 84)!!
        assertEquals(13_669L, l)
        assertEquals(10_000L - 13_669L, QqqiCalc.monthlyBalance(r.monthlyNt, l)) // M = −3,669
    }

    @Test
    fun monthlyBalanceAfterTax() {
        // Q = F − N − L
        assertEquals(992L - 298L - 5299L, QqqiCalc.monthlyBalanceAfterTax(992L, 298L, 5299L)) // −4,605
        // Q = M − N：稅後平衡 = 稅前平衡 − 月預扣稅股息
        val f = 10_000L
        val n = QqqiCalc.withholdingNt(f, QqqiCalc.DEFAULT_TAX_PCT)!!        // 3,000
        val l = QqqiCalc.loanPayment(1_000_000.0, 4.0, 84)!!                  // 13,669
        val m = QqqiCalc.monthlyBalance(f, l)                                 // −3,669
        val q = QqqiCalc.monthlyBalanceAfterTax(f, n, l)                      // −6,669
        assertEquals(-3_669L, m)
        assertEquals(-6_669L, q)
        assertEquals(m - n, q)
        // 稅率 0% 時，稅後 = 稅前
        assertEquals(m, QqqiCalc.monthlyBalanceAfterTax(f, QqqiCalc.withholdingNt(f, 0.0)!!, l))
        // 股息足以支應時為正數
        assertEquals(1_000L, QqqiCalc.monthlyBalanceAfterTax(10_000L, 3_000L, 6_000L))
    }

    private fun d(date: String, amt: Double) = Div(DateUtil.parse(date)!!, amt)

    @Test
    fun backtestBasicAndEstimated() {
        val divs = listOf(d("2025-01-10", 1.0), d("2025-02-10", 2.0), d("2025-03-10", 3.0))
        val rows = QqqiBacktest.compute(2025, 1, 4, 1000, 10, 5, divs) { 30.0 }
        assertEquals(4, rows.size)
        assertTrue(rows[0].first); assertEquals(1000L, rows[0].stockNt)
        assertEquals(600L, rows[1].dividendNt); assertEquals(180L, rows[1].withheldNt)
        assertEquals(1000L + 600 - 180 - 5, rows[1].stockNt)
        assertEquals(900L, rows[2].dividendNt); assertEquals(270L, rows[2].withheldNt)
        assertEquals(1415L + 900 - 270 - 5, rows[2].stockNt)
        // 4 月沒有資料：前 6 期（已計算者）平均 (600+900)/2 = 750
        assertTrue(rows[3].estimated); assertEquals(750L, rows[3].dividendNt)
        assertEquals(225L, rows[3].withheldNt)
        assertEquals(2040L + 750 - 225 - 5, rows[3].stockNt)
        assertEquals("2025-02-10", rows[1].label)
    }

    @Test
    fun backtestRefundOncePerYear() {
        val divs = listOf(d("2025-11-10", 1.0), d("2025-12-10", 1.0), d("2026-01-10", 1.0), d("2026-02-10", 1.0))
        val rows = QqqiBacktest.compute(2025, 11, 4, 0, 10, 0, divs) { 100.0 }
        // 每期配息 1000、預扣 300；第一筆(2025-11)不計算，2025 年預扣只有 12 月的 300
        assertEquals(300L, rows[2].refundNt)   // 2026-01 退還 2025 年總和
        assertEquals(0L, rows[3].refundNt)
        assertEquals(1000L - 300L, rows[1].stockNt)
        assertEquals(700L + 1000 - 300 + 300, rows[2].stockNt)
    }

    @Test
    fun backtestCsv() {
        val divs = listOf(d("2025-01-10", 1.0), d("2025-02-10", 2.0))
        val rows = QqqiBacktest.compute(2025, 1, 3, 1000, 10, 5, divs) { 30.0 }
        val lines = QqqiBacktest.toCsv(rows).trimEnd().split("\r\n")
        assertEquals(4, lines.size)
        assertEquals("2025-01-10,,,,,1000,初始庫存", lines[1])
        assertEquals("2025-02-10,600,5,180,0,1415,", lines[2])
        assertTrue(lines[3].startsWith("2025-03,") && lines[3].endsWith(",預估（前6期平均）"))
    }

    @Test
    fun fxLookupPicksLastOnOrBefore() {
        val f = QqqiBacktest.fxLookup(listOf(10L to 30.0, 20L to 31.0, 30L to 32.0), 99.0)
        assertEquals(30.0, f(5), 0.0); assertEquals(30.0, f(10), 0.0)
        assertEquals(30.0, f(19), 0.0); assertEquals(31.0, f(20), 0.0)
        assertEquals(32.0, f(Long.MAX_VALUE), 0.0)
        assertEquals(99.0, QqqiBacktest.fxLookup(emptyList(), 99.0)(1), 0.0)
    }
}
