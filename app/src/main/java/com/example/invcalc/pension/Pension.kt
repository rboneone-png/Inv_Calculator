package com.example.invcalc.pension

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.min
import kotlin.math.pow

/** 勞保年金、勞退金試算（約略值）。所有金額四捨五入到整數。 */
object PensionCalc {
    const val INSURED_CAP = 45800.0       // 投保薪資上限
    const val GROWTH_PCT = 1.14373        // 勞退金總額初始值的年化成長率（%）
    const val PENSION_RATE_PCT = 1.1473   // 勞退金月領的年利率（%）
    const val EMPLOYER_PCT = 6.0          // 雇主提繳率（%）

    private fun r0(v: BigDecimal): Long = v.setScale(0, RoundingMode.HALF_UP).toLong()

    /** 投保薪資：退休平均薪資 ≥ 45,800 取 45,800，否則取退休平均薪資。 */
    fun insured(avgSalary: Double): Double = if (avgSalary >= INSURED_CAP) INSURED_CAP else avgSalary

    /**
     * 勞退金總額初始值＝每月提繳（投保薪資 × (6% ＋ 自提率)）逐月累積，月利率＝年化成長率 ÷ 12，
     * 期數＝投保年資 × 12（期末年金終值），小數點第 1 位四捨五入。
     */
    fun initialTotal(insuredSalary: Double, years: Double, selfPct: Double): Long {
        val n = Math.round(years * 12).toInt()
        if (n <= 0 || !(insuredSalary > 0.0)) return 0L
        val mc = MathContext(40)
        val c = BigDecimal.valueOf(insuredSalary).multiply(BigDecimal.valueOf(EMPLOYER_PCT + selfPct)).divide(BigDecimal(100), mc)
        val r = BigDecimal.valueOf(GROWTH_PCT).divide(BigDecimal(1200), mc)
        var pow = BigDecimal.ONE
        repeat(n) { pow = pow.multiply(BigDecimal.ONE.add(r), mc) }
        return r0(c.multiply(pow.subtract(BigDecimal.ONE), mc).divide(r, mc))
    }

    /**
     * 勞保年金一次領＝投保薪資 × 投保總年資。
     * 投保總年資＝(投保年資 − 15) × 2 ＋ 15（15 年以內以實際年資計）；
     * 退休年齡未滿 60 歲上限 45 年，滿 60 歲上限 50 年。
     */
    fun totalInsuredYears(years: Double, retireAge: Int): Double {
        val total = if (years <= 15.0) years else (years - 15.0) * 2 + 15.0
        val cap = if (retireAge < 60) 45.0 else 50.0
        return minOf(total, cap)
    }

    fun laborLumpSum(insuredSalary: Double, years: Double, retireAge: Int): Long =
        r0(BigDecimal.valueOf(insuredSalary).multiply(BigDecimal.valueOf(totalInsuredYears(years, retireAge))))

    /**
     * 勞保年金月領（f ＝ 1 − (65 − 退休年齡) × 0.04；退休年齡 ≥ 65 以 65 計）：
     *  A 式＝投保薪資 × 年資 × f × 0.775% ＋ 3000
     *  B 式＝投保薪資 × 1.55% × 年資 × f
     * 取高者，小數點第 1 位四捨五入。年資未滿 15 年或退休年齡未滿 60 歲不適用（回傳 null）。
     */
    fun laborMonthly(insuredSalary: Double, years: Double, retireAge: Int): Long? {
        if (years < 15.0 || retireAge < 60) return null
        val age = if (retireAge >= 65) 65 else retireAge
        val f = BigDecimal.ONE.subtract(BigDecimal((65 - age) * 4).divide(BigDecimal(100)))
        val base = BigDecimal.valueOf(insuredSalary).multiply(BigDecimal.valueOf(years)).multiply(f)
        val a = base.multiply(BigDecimal("0.00775")).add(BigDecimal(3000))
        val b = base.multiply(BigDecimal("0.0155"))
        return r0(a.max(b))
    }

    /** 月領超過一次領需幾年＝一次領 ÷ 12 ÷ 月領，小數點第 2 位四捨五入。 */
    fun breakevenYears(lump: Long, monthly: Long): Double? {
        if (monthly <= 0L) return null
        return BigDecimal(lump).divide(BigDecimal(12L * monthly), 2, RoundingMode.HALF_UP).toDouble()
    }

    /** 平均餘命（年）：60→23；61–64→84−年齡；65→19；66–69→85−年齡；70→16。其他年齡不適用。 */
    fun lifeExpectancy(age: Int): Int? = when (age) {
        60 -> 23
        in 61..64 -> 84 - age
        65 -> 19
        in 66..69 -> 85 - age
        70 -> 16
        else -> null
    }

    /** 因子＝(1 − (1+i)^−n) ÷ i × (1+i)，n＝餘命 × 12 個月，i＝年利率 ÷ 12。 */
    fun annuityFactor(lifeYears: Int, annualPct: Double = PENSION_RATE_PCT): Double {
        val n = lifeYears * 12
        val i = annualPct / 100.0 / 12.0
        return (1 - (1 + i).pow(-n)) / i * (1 + i)
    }

    /** 勞退金月領＝勞退金總額 ÷ 因子，小數點第 1 位四捨五入。年齡不在 60–70 歲回傳 null。 */
    fun pensionMonthly(total: Long, retireAge: Int): Long? {
        val life = lifeExpectancy(retireAge) ?: return null
        return r0(BigDecimal(total).divide(BigDecimal.valueOf(annuityFactor(life)), MathContext(30)))
    }

    class Scheme(val name: String, val description: String, val values: List<Double>)

    /**
     * 未來 horizon 年的累計金額（第 0 年＝退休當時）：
     *  A 勞保一次領＋勞退一次領：金額固定不變
     *  B 勞保一次領＋勞退月領：一次領 ＋ 勞退月領×12 逐年累加，累積年數達平均餘命後不再累加
     *  C 勞保月領＋勞退一次領：勞退一次領 ＋ 勞保月領×12 逐年累加
     *  D 勞保月領＋勞退月領：勞保月領×12 逐年累加（不設上限）＋ 勞退月領×12 逐年累加（達平均餘命停止）
 *  E A 方案投資：(勞保一次領＋勞退一次領) × (1＋年化報酬率)^年數
 *  F B 方案投資：勞保一次領 × (1＋年化報酬率)^年數 ＋ 勞退月領×12 逐年累加（達平均餘命停止）
 *  G C 方案投資：勞保月領×12 逐年累加 ＋ 勞退一次領 × (1＋年化報酬率)^年數
     * 沒有月領（年資不足、年齡不適用）的方案不列出。
     */
    fun compare(
        laborLump: Long, laborMonthly: Long?, pensionLump: Long, pensionMonthly: Long?, life: Int?, horizon: Int = 30,
        returnPct: Double? = null
    ): List<Scheme> {
        val out = ArrayList<Scheme>()
        val ts = 0..horizon
        out.add(Scheme("A", "勞保一次領＋勞退一次領", ts.map { (laborLump + pensionLump).toDouble() }))
        if (pensionMonthly != null && life != null) {
            out.add(Scheme("B", "勞保一次領＋勞退月領", ts.map { (laborLump + pensionMonthly * 12L * min(it, life)).toDouble() }))
        }
        if (laborMonthly != null) {
            out.add(Scheme("C", "勞保月領＋勞退一次領", ts.map { (pensionLump + laborMonthly * 12L * it).toDouble() }))
        }
        if (laborMonthly != null && pensionMonthly != null && life != null) {
            out.add(Scheme("D", "勞保月領＋勞退月領", ts.map { (laborMonthly * 12L * it + pensionMonthly * 12L * min(it, life)).toDouble() }))
        }
        if (returnPct != null) {
            val g = 1.0 + returnPct / 100.0
            fun grow(v: Long, t: Int) = v * g.pow(t)
            out.add(Scheme("E", "A 方案投資（一次領金額以年化報酬率滾存）", ts.map { grow(laborLump + pensionLump, it) }))
            if (pensionMonthly != null && life != null) {
                out.add(Scheme("F", "B 方案投資（勞保一次領以年化報酬率滾存＋勞退月領逐年累加）",
                    ts.map { grow(laborLump, it) + pensionMonthly * 12.0 * min(it, life) }))
            }
            if (laborMonthly != null) {
                out.add(Scheme("G", "C 方案投資（勞保月領逐年累加＋勞退一次領以年化報酬率滾存）",
                    ts.map { laborMonthly * 12.0 * it + grow(pensionLump, it) }))
            }
        }
        return out
    }
}
