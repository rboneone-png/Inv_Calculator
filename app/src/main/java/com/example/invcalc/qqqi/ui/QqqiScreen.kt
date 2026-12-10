package com.example.invcalc.qqqi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import com.example.invcalc.qqqi.QqqiBacktest
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.invcalc.CalcParams
import com.example.invcalc.NumField
import com.example.invcalc.ParamButtons
import com.example.invcalc.ScreenColumn
import com.example.invcalc.num
import com.example.invcalc.qqqi.Div
import com.example.invcalc.qqqi.QqqiApi
import com.example.invcalc.qqqi.QqqiCalc
import com.example.invcalc.stock.DateUtil
import com.example.invcalc.team.ui.Collapsible
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 輸入值與最新資料放在程序層級，切換分頁（頁面被回收）後不會遺失。 */
object QqqiSession {
    var amountText by mutableStateOf("1000000")  // A 投入金額（NT）
    var priceText by mutableStateOf("")          // B QQQI 股價（USD）
    var divText by mutableStateOf("")            // D 月股息（平均值，USD）
    var fxText by mutableStateOf("32")           // H 匯率（USD → NT）
    var taxText by mutableStateOf("30")          // O 美國預扣稅率（%）
    var rateText by mutableStateOf("4")          // J 利率（年利率 %），預設 4%
    var monthsText by mutableStateOf("84")       // K 貸款期數（月），預設 84

    private var savedFx: String? = null
    private var restored = false

    /** 第一次進入時，把儲存過的設定值載入（有儲存就以儲存值為優先）。 */
    fun restore(c: android.content.Context) {
        if (restored) return
        restored = true
        amountText = CalcParams.get(c, "qqqi.amount", amountText)
        priceText = CalcParams.get(c, "qqqi.price", priceText)
        divText = CalcParams.get(c, "qqqi.div", divText)
        fxText = CalcParams.get(c, "qqqi.fx", fxText)
        taxText = CalcParams.get(c, "qqqi.tax", taxText)
        rateText = CalcParams.get(c, "qqqi.rate", rateText)
        monthsText = CalcParams.get(c, "qqqi.months", monthsText)
        savedFx = CalcParams.get(c, "qqqi.fx", "").ifBlank { null }
    }

    // ---- 回測
    var btYear by mutableIntStateOf(2025)
    var btMonth by mutableIntStateOf(1)
    var btInitialText by mutableStateOf("0")
    var btRows by mutableStateOf<List<QqqiBacktest.Row>>(emptyList())
    var btStatus by mutableStateOf("")
    var btLoading by mutableStateOf(false)
    var btSnap by mutableStateOf("")

    fun btRestore(c: android.content.Context) {
        btYear = (CalcParams.get(c, "qqqi.bt.year", "2025").toIntOrNull() ?: 2025).coerceIn(2024, 2100)
        btMonth = (CalcParams.get(c, "qqqi.bt.month", "1").toIntOrNull() ?: 1).coerceIn(1, 12)
        btInitialText = CalcParams.get(c, "qqqi.bt.initial", "0")
    }
    fun btReset() { btYear = 2025; btMonth = 1; btInitialText = "0" }
    fun btValues() = mapOf(
        "qqqi.bt.year" to btYear.toString(), "qqqi.bt.month" to btMonth.toString(), "qqqi.bt.initial" to btInitialText
    )
    fun btKey(shares: Long, payment: Long) = "$btYear-$btMonth-$btInitialText-$monthsText-$shares-$payment"

    fun runBacktest(shares: Long, payment: Long, fallbackFx: Double) {
        if (btLoading) return
        val init = btInitialText.num()
        val k = monthsText.toIntOrNull()
        if (init == null || init < 0 || k == null || k !in 1..1200) {
            btStatus = "請輸入有效的初始庫存金額（≥ 0）與貸款期數 K（1–1200）。"
            return
        }
        val initial = java.math.BigDecimal.valueOf(init).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
        val key = btKey(shares, payment)
        val y = btYear; val m = btMonth
        btLoading = true
        btStatus = "取得完整配息與歷史匯率中…"
        scope.launch {
            try {
                val divJob = async(Dispatchers.IO) { runCatching { QqqiApi.fetchDividendHistory() } }
                val fxJob = async(Dispatchers.IO) { runCatching { QqqiApi.fetchFxHistory() } }
                val divs = divJob.await()
                val fx = fxJob.await()
                if (divs.isFailure) {
                    btStatus = "配息資料取得失敗：${divs.exceptionOrNull()?.message ?: "未知錯誤"}。請檢查網路後再按一次。"
                } else {
                    val series = fx.getOrNull() ?: emptyList()
                    btRows = QqqiBacktest.compute(y, m, k, initial, shares, payment, divs.getOrThrow(), QqqiBacktest.fxLookup(series, fallbackFx))
                    btSnap = key
                    btStatus = "已計算（共 ${btRows.size} 期）" +
                        if (series.isEmpty()) "；歷史匯率取得失敗，全部使用目前匯率 ${QqqiCalc.plain(fallbackFx, 4)}" else ""
                }
            } finally {
                btLoading = false
            }
        }
    }

    fun resetDefaults() {
        amountText = "1000000"; priceText = ""; divText = ""; fxText = "32"
        taxText = "30"; rateText = "4"; monthsText = "84"
    }

    fun values() = mapOf(
        "qqqi.amount" to amountText, "qqqi.price" to priceText, "qqqi.div" to divText,
        "qqqi.fx" to fxText, "qqqi.tax" to taxText, "qqqi.rate" to rateText, "qqqi.months" to monthsText
    )

    var status by mutableStateOf("")
    var fxNote by mutableStateOf("")
    var loading by mutableStateOf(false)
    var loaded by mutableStateOf(false)
    var allDividends by mutableStateOf(listOf<Div>())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun refresh() {
        if (loading) return
        loading = true
        status = "取得 QQQI 股價、配息與匯率中…"
        scope.launch {
            try {
                val fxJob = async(Dispatchers.IO) {
                    try {
                        Result.success(QqqiApi.fetchUsdTwd())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure<Double>(e)
                    }
                }
                val etfJob = async(Dispatchers.IO) {
                    try {
                        Result.success(QqqiApi.fetchQqqi())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure<com.example.invcalc.qqqi.ChartInfo>(e)
                    }
                }
                val fx = fxJob.await()
                val etf = etfJob.await()

                // H 匯率：取得失敗就用預設 32
                val rate = fx.getOrNull()
                if (rate != null) {
                    fxText = QqqiCalc.plain(rate, 4)
                    fxNote = "即時匯率（Yahoo Finance）"
                } else {
                    fxText = savedFx ?: QqqiCalc.plain(QqqiApi.DEFAULT_FX, 4)
                    fxNote = if (savedFx != null) "匯率取得失敗，已使用儲存的設定值（可手動修改）"
                    else "匯率取得失敗，已使用預設值 ${QqqiCalc.plain(QqqiApi.DEFAULT_FX, 0)}（可手動修改）"
                }

                val info = etf.getOrNull()
                if (info == null) {
                    status = "QQQI 資料取得失敗：${etf.exceptionOrNull()?.message ?: "未知錯誤"}。請檢查網路後按「重新取得」，或手動輸入股價與月股息。"
                } else {
                    val problems = ArrayList<String>()
                    if (info.price != null) priceText = QqqiCalc.plain(info.price, 4) else problems.add("查無股價")
                    val avg = QqqiApi.averageDividend(info.dividends)
                    if (avg != null) divText = QqqiCalc.plain(avg, 6) else problems.add("查無配息資料")
                    allDividends = info.dividends
                    val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
                    status = if (problems.isEmpty()) "已更新（$now）" else "已更新（$now），但${problems.joinToString("、")}，請手動輸入"
                }
            } finally {
                loading = false
                loaded = true
            }
        }
    }
}

private fun fmtInt(v: Long) = String.format(Locale.US, "%,d", v)
private fun fmtNt(v: Long) = "NT$ " + fmtInt(v)

/** 正數顯示 NT$ +1,234，負數顯示 -NT$ 1,234。 */
private fun fmtSigned(v: Long) = if (v >= 0) "NT$ +" + fmtInt(v) else "-NT$ " + fmtInt(-v)

/** 整數金額不顯示小數，否則顯示到小數 2 位。 */
private fun fmtAmount(v: Double): String =
    if (v == Math.floor(v)) String.format(Locale.US, "%,.0f", v) else String.format(Locale.US, "%,.2f", v)

/** 點開選單挑選項目的按鈕。 */
@Composable
private fun PickButton(text: String, options: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(text) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, t -> DropdownMenuItem(text = { Text(t) }, onClick = { onPick(i); open = false }) }
        }
    }
}

/** 期數只接受整數。 */
@Composable
private fun OutlinedMonths(value: String, onChange: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit)) },
        label = { Text("K　貸款期數（月）") },
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun QqqiTab() {
    val s = QqqiSession
    val ctxQ = LocalContext.current
    s.restore(ctxQ)
    remember { s.btRestore(ctxQ); true }
    LaunchedEffect(Unit) { if (!s.loaded && !s.loading) s.refresh() }

    val a = s.amountText.num()
    val b = s.priceText.num()
    val d = s.divText.num()
    val h = s.fxText.num()
    val r = if (a != null && b != null && d != null && h != null) QqqiCalc.compute(a, h, b, d) else null
    val o = s.taxText.num()
    val nVal = if (r != null && o != null) QqqiCalc.withholdingNt(r.monthlyNt, o) else null
    val pVal = if (r != null && nVal != null) QqqiCalc.annualWithheldTotal(nVal) else null

    ScreenColumn {
        Text("QQQI 股息試算", style = MaterialTheme.typography.titleLarge)
        Text(
            "輸入投資金額（NT），自動換算可買股數與每月、每年的股息收入。股價、配息與匯率從網路取得（Yahoo Finance），也可手動修改。",
            style = MaterialTheme.typography.bodySmall
        )

        // ---------------------------------------------------------------- 輸入與即時資料（預設展開）
        Collapsible(
            "輸入與即時資料",
            subtitle = if (s.loading) "取得資料中…" else s.status.ifBlank { null },
            key = "qqqi:input",
            initiallyExpanded = true
        ) {
            NumField("A　投入金額（NT）", s.amountText) { s.amountText = it }
            NumField("B　QQQI 股價（USD，自動取得，可修改）", s.priceText) { s.priceText = it }
            NumField("H　匯率（USD → NT，取不到時預設 32）", s.fxText) { s.fxText = it }
            NumField("D　月股息・平均值（USD，近 6 個月配息平均）", s.divText) { s.divText = it }
            NumField("O　美國預扣稅率（%，預設 30）", s.taxText) { s.taxText = it }
            if (s.fxNote.isNotBlank()) Text(s.fxNote, style = MaterialTheme.typography.bodySmall)
            if (s.status.isNotBlank()) Text(s.status, style = MaterialTheme.typography.bodySmall)
            if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            ParamButtons(onReset = { s.resetDefaults() }, values = { s.values() })
            Text("儲存範圍含上方欄位與貸款利率、期數；股價、匯率、月股息在下次「取得最新資料」成功後會以最新值為準。", style = MaterialTheme.typography.labelSmall)
            Button(onClick = { s.refresh() }, enabled = !s.loading, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.loading) "取得中…" else "重新取得最新資料")
            }
        }

        // ---------------------------------------------------------------- 試算結果（預設收合）
        Collapsible(
            "試算結果",
            subtitle = if (r != null) "C ${fmtInt(r.shares)} 股・F ${fmtNt(r.monthlyNt)}・G ${fmtNt(r.yearlyNt)}" else "請檢查輸入",
            key = "qqqi:result",
            initiallyExpanded = false
        ) {
            if (r == null) {
                Text("請輸入有效數字：投入金額需 ≥ 0，股價與匯率需 > 0，月股息需 ≥ 0。", color = MaterialTheme.colorScheme.error)
            } else {
                ResultRow("C　股數（股）", "${fmtInt(r.shares)} 股", "C = A ÷ H ÷ B，小數點捨去")
                ResultRow("E　月股息收入（USD）", "US$ " + String.format(Locale.US, "%,.2f", r.monthlyUsd), "E = C × D")
                ResultRow("F　月股息收入（NT）", fmtNt(r.monthlyNt), "F = E × H，小數點四捨五入")
                ResultRow(
                    "N　月預扣稅股息（NT）",
                    if (nVal != null) fmtNt(nVal) else "—",
                    "N = F × O，小數點四捨五入"
                )
                ResultRow("G　年股息（NT）", fmtNt(r.yearlyNt), "G = F × 12，小數點四捨五入", highlight = true)
                ResultRow(
                    "P　年預扣總額（NT）",
                    if (pVal != null) fmtNt(pVal) else "—",
                    "P = N × 0.95 × 12，小數點四捨五入",
                    highlight = true
                )
                if (nVal == null) {
                    Text("請輸入 0–100 之間的美國預扣稅率（O），才會計算 N 與 P。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Text(
                    "實際買入約 NT$ ${String.format(Locale.US, "%,.0f", r.investedNt)}" +
                        "（${fmtInt(r.shares)} 股，零頭約 NT$ ${String.format(Locale.US, "%,.0f", (a ?: 0.0) - r.investedNt)} 未使用）",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // ---------------------------------------------------------------- 貸款估算（預設展開）
        val j = s.rateText.num()
        val k = s.monthsText.toIntOrNull()
        val loanOk = a != null && j != null && k != null && k in 1..1200
        val l = if (loanOk) QqqiCalc.loanPayment(a!!, j!!, k!!) else null
        val m = if (l != null && r != null) QqqiCalc.monthlyBalance(r.monthlyNt, l) else null
        val q = if (l != null && r != null && nVal != null) QqqiCalc.monthlyBalanceAfterTax(r.monthlyNt, nVal, l) else null
        Collapsible(
            "貸款估算",
            subtitle = if (l != null) "L 每月繳款 ${fmtNt(l)}" else null,
            key = "qqqi:loan",
            initiallyExpanded = true
        ) {
            Text("假設以貸款方式取得投入金額，用每月股息收入來支應每月繳款。", style = MaterialTheme.typography.bodySmall)
            ResultRow(
                "I　貸款金額（NT）",
                if (a != null) "NT$ " + fmtAmount(a) else "—",
                "I = A（同投入金額）"
            )
            NumField("J　利率（年利率 %）", s.rateText) { s.rateText = it }
            OutlinedMonths(s.monthsText) { s.monthsText = it }
            if (!loanOk) {
                Text("請輸入利率（≥ 0）與貸款期數（1–1200 個月的整數），才會計算每月繳款。", style = MaterialTheme.typography.bodySmall)
            } else if (l != null) {
                ResultRow("L　每月繳款（NT）", fmtNt(l), "本息平均攤還，小數點四捨五入")
            }
        }

        // ---------------------------------------------------------------- QQQI 分析結果（彙整，預設展開）
        Collapsible(
            "QQQI 分析結果",
            subtitle = if (m != null && q != null) "M ${fmtSigned(m)}・Q ${fmtSigned(q)}" else null,
            key = "qqqi:summary",
            initiallyExpanded = true
        ) {
            val okColor = MaterialTheme.colorScheme.primary
            val badColor = MaterialTheme.colorScheme.error
            val none = androidx.compose.ui.graphics.Color.Unspecified
            SummaryRow("F　月股息收入（NT）", if (r != null) fmtNt(r.monthlyNt) else "—", none)
            SummaryRow("L　每月繳款（NT）", if (l != null) fmtNt(l) else "—", none)
            SummaryRow("M　每月平衡預估-稅前（NT）", if (m != null) fmtSigned(m) else "—", if (m == null) none else if (m >= 0) okColor else badColor)
            SummaryRow("Q　每月平衡預估-稅後（NT）", if (q != null) fmtSigned(q) else "—", if (q == null) none else if (q >= 0) okColor else badColor)
            SummaryRow("N　月預扣稅股息（NT）", if (nVal != null) fmtNt(nVal) else "—", none)
            if (m != null) {
                Text(
                    (if (m >= 0) "稅前：每月股息收入足以支應繳款，約結餘 NT$ ${fmtInt(m)}。"
                    else "稅前：每月股息收入不足以支應繳款，每月約需自行補貼 NT$ ${fmtInt(-m)}。") +
                        (if (q == null) "" else if (q >= 0) "\n稅後：扣除預扣稅後仍可支應繳款，約結餘 NT$ ${fmtInt(q)}。"
                        else "\n稅後：扣除預扣稅後，每月約需自行補貼 NT$ ${fmtInt(-q)}。"),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (r != null && nVal == null) {
                Text("請輸入 0–100 之間的美國預扣稅率（O），才會計算 N 與稅後的 Q。", style = MaterialTheme.typography.bodySmall, color = badColor)
            }
            Text("M = F − L、Q = F − N − L。數值來自上方的股息試算與貸款估算；任一欄位顯示「—」代表該項的輸入尚未完整或無效。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // ---------------------------------------------------------------- 回測（需按壓計算）
        Collapsible(
            "回測",
            subtitle = if (s.btRows.isNotEmpty()) s.btRows.last().let { "期末庫存 ${fmtSigned(it.stockNt)}" } else "按「計算回測」產生",
            key = "qqqi:backtest",
            initiallyExpanded = false
        ) {
            val months = (1..12).toList()
            val years = (2024..2035).toList()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("回測開始月", style = MaterialTheme.typography.bodyMedium)
                PickButton("${s.btYear} 年", years.map { "$it 年" }) { s.btYear = years[it] }
                PickButton("${s.btMonth} 月", months.map { "$it 月" }) { s.btMonth = months[it] }
            }
            NumField("初始庫存金額（NT）", s.btInitialText) { s.btInitialText = it }
            Text("期數 = 貸款期數 K（目前 ${s.monthsText.ifBlank { "—" }} 期，含第一筆）；股數 C、每月繳款 L 取自上方試算。", style = MaterialTheme.typography.bodySmall)
            ParamButtons(onReset = { s.btReset() }, values = { s.btValues() })
            val btShares = r?.shares
            val btPay = l
            Button(
                onClick = { if (btShares != null && btPay != null) s.runBacktest(btShares, btPay, h ?: QqqiApi.DEFAULT_FX) },
                enabled = !s.btLoading && btShares != null && btPay != null,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (s.btLoading) "計算中…" else "計算回測") }
            if (btShares == null || btPay == null) {
                Text("需先有有效的試算結果（股數 C）與每月繳款 L。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (s.btLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (s.btStatus.isNotBlank()) Text(s.btStatus, style = MaterialTheme.typography.bodySmall)
            if (s.btRows.isNotEmpty()) {
                if (btShares != null && btPay != null && s.btSnap != s.btKey(btShares, btPay)) {
                    Text("參數已變更，下方仍是舊結果，請重新按「計算回測」。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
                    if (uri != null) {
                        s.btStatus = try {
                            ctxQ.contentResolver.openOutputStream(uri)?.use { it.write(QqqiBacktest.toCsv(s.btRows).toByteArray(Charsets.UTF_8)) }
                            "已下載回測結果（CSV，共 ${s.btRows.size} 筆）"
                        } catch (e: Exception) {
                            "下載失敗：${e.message ?: "無法寫入檔案"}"
                        }
                    }
                }
                OutlinedButton(onClick = {
                    val first = s.btRows.first()
                    saveLauncher.launch(String.format(Locale.US, "QQQI回測_%04d-%02d_%d期.csv", first.year, first.month, s.btRows.size))
                }, modifier = Modifier.fillMaxWidth()) { Text("下載回測結果（CSV）") }
                val widths = listOf(96.dp, 78.dp, 78.dp, 78.dp, 78.dp, 88.dp)
                val heads = listOf("日期", "QQQI配息(NT)", "每月繳款(NT)", "預扣金額(NT)", "預扣退款(NT)", "庫存金額(NT)")
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    Row { heads.forEachIndexed { i, t -> Text(t, Modifier.width(widths[i]), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) } }
                    s.btRows.forEach { w ->
                        val cells = if (w.first) listOf(w.label, "—", "—", "—", "—", fmtInt(w.stockNt))
                        else listOf(w.label, fmtInt(w.dividendNt), fmtInt(w.paymentNt), fmtInt(w.withheldNt), fmtInt(w.refundNt), fmtInt(w.stockNt))
                        val estColor = if (w.estimated) MaterialTheme.colorScheme.tertiary else androidx.compose.ui.graphics.Color.Unspecified
                        Row { cells.forEachIndexed { i, t -> Text(t, Modifier.width(widths[i]), style = MaterialTheme.typography.bodySmall, color = if (i == 0) estColor else if (i == 5 && w.stockNt < 0) androidx.compose.ui.graphics.Color(0xFFD32F2F) else androidx.compose.ui.graphics.Color.Unspecified) } }
                    }
                }
                Text("庫存金額（NT）曲線：雙指縮放、放大後左右拖曳、雙擊還原", style = MaterialTheme.typography.labelLarge)
                val labels = s.btRows.map { it.label }
                val view = com.example.invcalc.stock.ui.rememberChartViewState(labels.size, labels.size)
                com.example.invcalc.stock.ui.ZoomableLineChart(
                    labels = labels,
                    series = buildList {
                        add(com.example.invcalc.stock.ui.ChartSeries("庫存金額(NT)", androidx.compose.ui.graphics.Color(0xFF1E88E5), s.btRows.map { it.stockNt.toDouble() }))
                        if (s.btRows.any { it.stockNt < 0 }) add(com.example.invcalc.stock.ui.ChartSeries("0", androidx.compose.ui.graphics.Color(0xFF9E9E9E), s.btRows.map { 0.0 }, 1.0f))
                    },
                    initialVisible = labels.size,
                    state = view
                )
                Text(
                    "第一筆不計算，只代入初始庫存。配息(NT)＝當月配息(USD)×當時匯率×C；預扣金額＝配息×0.3；預扣退款＝前一年度預扣金額總和（每年第一筆發放）；庫存＝配息−預扣金額−繳款＋預扣退款＋上一筆庫存。無實際配息的月份（日期以不同顏色顯示）以前 6 期配息平均代入。",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---------------------------------------------------------------- 配息明細
        val last = QqqiApi.lastDividends(s.allDividends)
        Collapsible(
            "近 ${QqqiApi.AVG_COUNT} 次配息明細",
            subtitle = if (last.isEmpty()) "尚無資料" else "共 ${last.size} 筆，平均 US$ ${QqqiCalc.plain(QqqiApi.averageDividend(last) ?: 0.0, 4)}",
            key = "qqqi:dividends",
            initiallyExpanded = false
        ) {
            if (last.isEmpty()) {
                Text("沒有取得配息資料，請按「重新取得最新資料」，或在上方手動輸入月股息。", style = MaterialTheme.typography.bodyMedium)
            } else {
                last.reversed().forEach {
                    Row(Modifier.fillMaxWidth()) {
                        Text(DateUtil.format(it.epochDay), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text("US$ " + String.format(Locale.US, "%.4f", it.amount), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text("月股息（D）＝以上各次配息的平均值。", style = MaterialTheme.typography.bodySmall)
            }
        }

        Text(
            "提醒：QQQI 每月配息金額會變動，過去配息不代表未來；試算未計入股息預扣稅、手續費、匯差與貸款相關費用，僅供參考，不構成投資建議。",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun ResultRow(
    label: String,
    value: String,
    formula: String,
    highlight: Boolean = false,
    valueColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                value,
                style = if (highlight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (valueColor != androidx.compose.ui.graphics.Color.Unspecified) valueColor
                else if (highlight) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified
            )
        }
        Text(formula, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SummaryRow(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = valueColor)
    }
}
