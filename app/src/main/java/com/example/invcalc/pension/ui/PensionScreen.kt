package com.example.invcalc.pension.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.invcalc.CalcParams
import com.example.invcalc.NumField
import com.example.invcalc.ParamButtons
import com.example.invcalc.ScreenColumn
import com.example.invcalc.num
import com.example.invcalc.pension.PensionCalc
import com.example.invcalc.stock.ui.ChartSeries
import com.example.invcalc.stock.ui.ZoomableLineChart
import com.example.invcalc.stock.ui.rememberChartViewState
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

private fun fmt(v: Long) = String.format(Locale.US, "%,d", v)
private const val HORIZON = 30
private val schemeColors = mapOf(
    "A" to Color(0xFF1E88E5), "B" to Color(0xFFFB8C00),
    "C" to Color(0xFF43A047), "D" to Color(0xFFE53935),
    "E" to Color(0xFF8E24AA), "F" to Color(0xFF00ACC1), "G" to Color(0xFF6D4C41)
)

/** 左右並排的兩個結果（左：一次領、右：月領）。 */
@Composable
private fun TwoCol(leftTitle: String, left: String, rightTitle: String, right: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(Modifier.weight(1f)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(leftTitle, style = MaterialTheme.typography.labelMedium)
                Text(left, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
        Card(Modifier.weight(1f)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(rightTitle, style = MaterialTheme.typography.labelMedium)
                Text(right, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun PensionTab() {
    val ctx = LocalContext.current
    var salary by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "pension.salary", "45800")) }
    var ageText by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "pension.age", "60")) }
    var yearsText by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "pension.years", "30")) }
    var self by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "pension.self", "0") == "1") }
    var selfRate by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "pension.selfRate", "6")) }
    var rateText by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "pension.rate", "10")) }
    var manual by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "pension.totalManual", "0") == "1") }
    var totalText by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "pension.total", "")) }

    val avg = salary.num()
    val age = ageText.toIntOrNull()
    val years = yearsText.num()
    val selfPct = if (self) selfRate.num()?.takeIf { it in 1.0..6.0 } else 0.0
    val inputOk = avg != null && avg > 0 && age != null && age in 0..120 && years != null && years > 0 && selfPct != null
    val insured = if (avg != null) PensionCalc.insured(avg) else null
    val auto = if (inputOk) PensionCalc.initialTotal(insured!!, years!!, selfPct!!) else null
    val shownTotal = if (manual) totalText else (auto?.toString() ?: "")
    val total = shownTotal.num()?.let { BigDecimal.valueOf(it).setScale(0, RoundingMode.HALF_UP).toLong() }

    ScreenColumn {
        Text("勞退試算", style = MaterialTheme.typography.titleLarge)
        Text("勞保年金與勞退金的約略值，實際金額請以勞保局、勞動基金運用局公告為準。", style = MaterialTheme.typography.bodySmall)

        NumField("退休平均薪資（元）", salary) { salary = it }
        NumField("退休年齡（歲）", ageText) { ageText = it.filter(Char::isDigit) }
        NumField("投保年資（年）", yearsText) { yearsText = it }
        Text(
            "投保薪資（自動）：" + (insured?.let { fmt(Math.round(it)) + " 元" } ?: "—") +
                "（退休平均薪資 ≥ 45,800 取 45,800，否則取退休平均薪資）",
            style = MaterialTheme.typography.bodyMedium
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = self, onClick = { self = true }, label = { Text("有自提") })
            FilterChip(selected = !self, onClick = { self = false }, label = { Text("無自提") })
        }
        if (self) NumField("自提率（%，1–6，預設 6）", selfRate) { selfRate = it }
        else Text("自提率：0%", style = MaterialTheme.typography.bodyMedium)
        NumField("勞退金總額（元，預設依公式帶入，可修改）", shownTotal) { manual = true; totalText = it }
        OutlinedButton(onClick = { manual = false; totalText = "" }) { Text("以公式重算總額") }
        NumField("年化報酬率（%，比較分析的投資方案用，預設 10）", rateText) { rateText = it }
        Text(
            "初始值 ＝ 投保薪資 ×（雇主 6% ＋ 自提率）逐月提繳，以年化成長率 1.14373% 滾存 投保年資 × 12 個月，四捨五入到整數。",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ParamButtons(
            onReset = {
                salary = "45800"; ageText = "60"; yearsText = "30"; self = false; selfRate = "6"; rateText = "10"; manual = false; totalText = ""
            },
            values = {
                mapOf(
                    "pension.salary" to salary, "pension.age" to ageText, "pension.years" to yearsText,
                    "pension.self" to (if (self) "1" else "0"), "pension.selfRate" to selfRate, "pension.rate" to rateText,
                    "pension.totalManual" to (if (manual) "1" else "0"), "pension.total" to (if (manual) totalText else "")
                )
            }
        )

        if (!inputOk || insured == null || age == null || years == null) {
            Text("請輸入有效數字（自提率需介於 1–6%）。", color = MaterialTheme.colorScheme.error)
            return@ScreenColumn
        }

        // ---------------------------------------------------------------- 勞保年金
        val lump = PensionCalc.laborLumpSum(insured, years, age)
        val monthly = PensionCalc.laborMonthly(insured, years, age)
        Text("勞保年金", style = MaterialTheme.typography.titleMedium)
        TwoCol(
            "一次領", "NT$ " + fmt(lump),
            "月領", if (monthly != null) "NT$ " + fmt(monthly) + " / 月" else "不適用"
        )
        if (monthly == null) {
            Text(
                if (years < 15.0) "年資未滿 15 年，只能領老年一次領，月領不計算。" else "退休年齡未滿 60 歲，無法適用月領，月領不計算。",
                style = MaterialTheme.typography.bodySmall
            )
        } else {
            val be = PensionCalc.breakevenYears(lump, monthly)
            Text("月領超過一次領需 ${be?.let { String.format(Locale.US, "%.2f", it) } ?: "—"} 年（一次領 ÷ 12 ÷ 月領）", style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            "一次領＝投保薪資×投保總年資；投保總年資＝(年資−15)×2＋15，退休年齡未滿 60 歲最多 45、滿 60 歲最多 50（目前 ${String.format(Locale.US, "%.1f", PensionCalc.totalInsuredYears(years, age))}）。" +
                "月領：A 式＝投保薪資×年資×(1−(65−退休年齡)×4%)×0.775%＋3,000、B 式＝投保薪資×1.55%×年資×(1−(65−退休年齡)×4%)，取高者；退休年齡 ≥ 65 以 65 計。",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // ---------------------------------------------------------------- 勞退金
        val life = PensionCalc.lifeExpectancy(age)
        val pMonthly = if (total != null) PensionCalc.pensionMonthly(total, age) else null
        Text("勞退金", style = MaterialTheme.typography.titleMedium)
        TwoCol(
            "一次領", if (total != null) "NT$ " + fmt(total) else "—",
            "月領", if (pMonthly != null) "NT$ " + fmt(pMonthly) + " / 月" else "不適用"
        )
        if (life == null) {
            Text("退休年齡需介於 60–70 歲才能計算勞退金月領（平均餘命表範圍）。", style = MaterialTheme.typography.bodySmall)
        } else {
            Text(
                "平均餘命 $life 年（${life * 12} 期）、年利率 ${PensionCalc.PENSION_RATE_PCT}%，因子 ＝ " +
                    String.format(Locale.US, "%.4f", PensionCalc.annuityFactor(life)) + "；月領 ＝ 勞退金總額 ÷ 因子。",
                style = MaterialTheme.typography.bodySmall
            )
        }
        Text(
            "注意：這是約略值，實際金額會浮動。領取期間專戶剩餘的錢會繼續參與年度收益分配。",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // ---------------------------------------------------------------- 比較分析
        Text("比較分析（未來 $HORIZON 年）", style = MaterialTheme.typography.titleMedium)
        if (total == null) {
            Text("勞退金總額無效，無法比較。", color = MaterialTheme.colorScheme.error)
        } else {
            val ratePct = rateText.num()?.takeIf { it in 0.0..100.0 }
            val schemes = remember(lump, monthly, total, pMonthly, life, ratePct) {
                PensionCalc.compare(lump, monthly, total, pMonthly, life, HORIZON, ratePct)
            }
            if (ratePct == null) Text("年化報酬率需介於 0–100%，投資方案（E、F、G）暫不顯示。", color = MaterialTheme.colorScheme.error)
            val labels = remember { (0..HORIZON).map { "第 $it 年" } }
            val view = rememberChartViewState(labels.size, labels.size)
            ZoomableLineChart(
                labels = labels,
                series = schemes.map { ChartSeries(it.name, schemeColors[it.name] ?: Color.Gray, it.values, 1.8f) },
                initialVisible = labels.size,
                state = view,
                crosshair = true
            )
            schemes.forEach { sc ->
                Text(
                    "${sc.name}　${sc.description}　第 $HORIZON 年 NT$ ${fmt(Math.round(sc.values.last()))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = schemeColors[sc.name] ?: Color.Unspecified
                )
            }
            if (schemes.none { it.name == "D" }) {
                Text("沒有月領的選項不列入比較（勞保月領需年資 ≥ 15 年且年齡 ≥ 60；勞退月領需年齡 60–70）。", style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "X 軸：退休後的年數；Y 軸：累計金額（NT）。方案 B、D、F 的勞退月領累計到平均餘命為止；方案 C、D、G 的勞保月領每年累加；E、F、G 的一次領金額以年化報酬率（${rateText}%）逐年複利滾存。",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
