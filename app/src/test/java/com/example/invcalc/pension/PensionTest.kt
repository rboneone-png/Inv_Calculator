package com.example.invcalc.pension

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PensionTest {
    @Test
    fun insuredCap() {
        assertEquals(45800.0, PensionCalc.insured(60000.0), 0.0)
        assertEquals(45800.0, PensionCalc.insured(45800.0), 0.0)
        assertEquals(30000.0, PensionCalc.insured(30000.0), 0.0)
    }

    @Test
    fun laborLumpSumUsesTotalYears() {
        // 30 年 → (30−15)×2+15 = 45；45,800 × 45 = 2,061,000
        assertEquals(45.0, PensionCalc.totalInsuredYears(30.0, 60), 0.0)
        assertEquals(2_061_000L, PensionCalc.laborLumpSum(45800.0, 30.0, 60))
        // 35 年 → 55：未滿 60 歲上限 45、滿 60 歲上限 50
        assertEquals(45.0, PensionCalc.totalInsuredYears(35.0, 59), 0.0)
        assertEquals(50.0, PensionCalc.totalInsuredYears(35.0, 60), 0.0)
        assertEquals(50.0, PensionCalc.totalInsuredYears(35.0, 65), 0.0)
        // 15 年以內以實際年資計
        assertEquals(10.0, PensionCalc.totalInsuredYears(10.0, 60), 0.0)
        assertEquals(10_000L * 10, PensionCalc.laborLumpSum(10000.0, 10.0, 60))
    }

    @Test
    fun laborMonthlyRules() {
        // 45,800 × 30 年，60 歲 f = 0.8：A = 11,518.8；B = 21,297×0.8 = 17,037.6 → 取 B
        assertEquals(17038L, PensionCalc.laborMonthly(45800.0, 30.0, 60))
        assertEquals(21297L, PensionCalc.laborMonthly(45800.0, 30.0, 65))
        assertEquals(21297L, PensionCalc.laborMonthly(45800.0, 30.0, 70))   // ≥65 以 65 計
        assertEquals(19593L, PensionCalc.laborMonthly(45800.0, 30.0, 63))   // 21,297 × 0.92
        // 低薪短年資時 A 式較高：10,000 × 15 年、65 歲：A = 1,162.5+3,000 = 4,162.5；B = 2,325 → 4,163
        assertEquals(4163L, PensionCalc.laborMonthly(10000.0, 15.0, 65))
    }

    @Test
    fun laborMonthlyNotApplicable() {
        assertNull(PensionCalc.laborMonthly(45800.0, 14.9, 65))   // 年資未滿 15 年
        assertNull(PensionCalc.laborMonthly(45800.0, 30.0, 59))   // 未滿 60 歲
    }

    @Test
    fun breakeven() {
        assertEquals(10.08, PensionCalc.breakevenYears(2_061_000L, 17038L)!!, 1e-9)
        assertEquals(2.0, PensionCalc.breakevenYears(24000L, 1000L)!!, 1e-9)
        assertNull(PensionCalc.breakevenYears(100L, 0L))
    }

    @Test
    fun lifeExpectancyTable() {
        assertEquals(23, PensionCalc.lifeExpectancy(60))
        assertEquals(23, PensionCalc.lifeExpectancy(61))
        assertEquals(20, PensionCalc.lifeExpectancy(64))
        assertEquals(19, PensionCalc.lifeExpectancy(65))
        assertEquals(19, PensionCalc.lifeExpectancy(66))
        assertEquals(16, PensionCalc.lifeExpectancy(69))
        assertEquals(16, PensionCalc.lifeExpectancy(70))
        assertNull(PensionCalc.lifeExpectancy(59))
        assertNull(PensionCalc.lifeExpectancy(71))
    }

    @Test
    fun pensionMonthlyMatchesFormula() {
        val i = 0.011473 / 12
        val n = 23 * 12
        val factor = (1 - Math.pow(1 + i, -n.toDouble())) / i * (1 + i)
        assertEquals(Math.round(1_000_000 / factor), PensionCalc.pensionMonthly(1_000_000L, 60)!!)
        assertNull(PensionCalc.pensionMonthly(1_000_000L, 55))
    }

    @Test
    fun initialTotalMatchesLoop() {
        val c = 45800.0 * 0.06
        val r = 0.0114373 / 12
        var sum = 0.0
        for (k in 0 until 360) sum += c * Math.pow(1 + r, k.toDouble())
        val got = PensionCalc.initialTotal(45800.0, 30.0, 0.0)
        assertEquals(sum, got.toDouble(), 1.0)
        // 有自提 6%：提繳率 12%，金額為無自提的兩倍
        val withSelf = PensionCalc.initialTotal(45800.0, 30.0, 6.0)
        assertEquals(got * 2.0, withSelf.toDouble(), 2.0)
    }

    @Test
    fun compareSchemes() {
        val s = PensionCalc.compare(1000L, 100L, 5000L, 50L, 20, 30)
        assertEquals(4, s.size)
        assertEquals(31, s[0].values.size)
        assertEquals(6000.0, s[0].values[30], 0.0)                       // A 固定
        assertEquals(1000.0 + 50 * 12 * 5, s[1].values[5], 0.0)          // B 第 5 年
        assertEquals(1000.0 + 50 * 12 * 20, s[1].values[30], 0.0)        // 達餘命 20 年後不再累加
        assertEquals(5000.0 + 100 * 12 * 30, s[2].values[30], 0.0)       // C
        assertEquals(100.0 * 12 * 30 + 50 * 12 * 20, s[3].values[30], 0.0) // D
        // 沒有月領時只剩方案 A
        assertEquals(1, PensionCalc.compare(1000L, null, 5000L, null, null).size)
        assertNotNull(PensionCalc.compare(1000L, 100L, 5000L, null, null).firstOrNull { it.name == "C" })
    }

    @Test
    fun compareInvestmentSchemes() {
        val s = PensionCalc.compare(1000L, 100L, 5000L, 50L, 20, 30, 10.0)
        assertEquals(7, s.size)
        val e = s.first { it.name == "E" }; val f = s.first { it.name == "F" }; val g = s.first { it.name == "G" }
        assertEquals(6000.0, e.values[0], 1e-9)
        assertEquals(6000.0 * 1.1, e.values[1], 1e-6)
        assertEquals(6000.0 * Math.pow(1.1, 30.0), e.values[30], 1e-3)
        assertEquals(1000.0 * Math.pow(1.1, 5.0) + 50 * 12 * 5, f.values[5], 1e-6)
        assertEquals(1000.0 * Math.pow(1.1, 30.0) + 50 * 12 * 20, f.values[30], 1e-3)  // 達餘命後不再累加
        assertEquals(100.0 * 12 * 3 + 5000.0 * Math.pow(1.1, 3.0), g.values[3], 1e-6)
        // 未輸入報酬率時不產生投資方案；沒有月領時只剩 E
        assertEquals(4, PensionCalc.compare(1000L, 100L, 5000L, 50L, 20, 30).size)
        assertEquals(listOf("A", "E"), PensionCalc.compare(1000L, null, 5000L, null, null, 30, 10.0).map { it.name })
    }
}
