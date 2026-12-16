package com.example.invcalc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import android.content.Context
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.invcalc.stock.ui.StockTab
import com.example.invcalc.pension.ui.PensionTab
import com.example.invcalc.qqqi.ui.QqqiTab
import com.example.invcalc.team.ui.TeamPrefs
import com.example.invcalc.team.ui.TeamTab
import java.util.Locale
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.index = TeamPrefs(this).theme.coerceIn(0, AppTheme.options.lastIndex)
        setContent {
            MaterialTheme(colorScheme = AppTheme.scheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    App()
                }
            }
        }
    }
}

private val tabs = listOf("複利", "定期定額", "報酬率", "貸款", "網格", "股票分析", "AI 分析團隊", "QQQI", "勞退")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun App() {
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            "投資計算機",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(16.dp)
        )
        // 功能選項分成兩排（每排 4 個）
        val perRow = (tabs.size + 1) / 2
        tabs.indices.chunked(perRow).forEach { rowIdx ->
            val first = rowIdx.first()
            val inRow = pagerState.currentPage in rowIdx
            TabRow(
                selectedTabIndex = if (inRow) pagerState.currentPage - first else 0,
                indicator = { positions ->
                    if (inRow) {
                        TabRowDefaults.SecondaryIndicator(
                            Modifier.tabIndicatorOffset(positions[pagerState.currentPage - first])
                        )
                    }
                }
            ) {
                rowIdx.forEach { i ->
                    Tab(
                        selected = pagerState.currentPage == i,
                        onClick = { scope.launch { pagerState.animateScrollToPage(i) } },
                        text = { Text(tabs[i], maxLines = 1, fontSize = 13.sp) }
                    )
                }
            }
        }
        // 左右滑動切換分頁
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            when (page) {
                0 -> CompoundScreen()
                1 -> DcaScreen()
                2 -> ReturnScreen()
                3 -> LoanScreen()
                4 -> GridScreen()
                5 -> StockTab()
                6 -> TeamTab()
                7 -> QqqiTab()
                else -> PensionTab()
            }
        }
    }
}

@Composable
internal fun ScreenColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) { content() }
}

@Composable
internal fun NumField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
internal fun ResultCard(lines: List<Pair<String, String>>?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (lines == null) {
                Text("請輸入有效數字", style = MaterialTheme.typography.bodyMedium)
            } else {
                lines.forEach { (k, v) ->
                    Text(k, style = MaterialTheme.typography.labelMedium)
                    Text(v, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

internal fun money(v: Double) = String.format(Locale.US, "%,.2f", v)
/** 金額顯示為整數（四捨五入）。 */
internal fun moneyInt(v: Double) = Calculations.roundInt(v)
internal fun pct(v: Double) = String.format(Locale.US, "%.2f%%", v)
internal fun String.num(): Double? = toDoubleOrNull()?.takeIf { it.isFinite() }

/** 各計算分頁的「儲存設定」：有儲存過就以儲存值為起始值。 */
internal object CalcParams {
    private fun prefs(c: Context) = c.getSharedPreferences("calc_params", Context.MODE_PRIVATE)
    fun get(c: Context, key: String, def: String): String = prefs(c).getString(key, null) ?: def
    fun save(c: Context, values: Map<String, String>) {
        prefs(c).edit().apply { values.forEach { (k, v) -> putString(k, v) } }.apply()
    }
}

/** 「還原預設值」與「儲存設定」按鍵。 */
@Composable
internal fun ParamButtons(onReset: () -> Unit, values: () -> Map<String, String>) {
    val ctx = LocalContext.current
    var saved by remember { mutableStateOf(false) }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onReset(); saved = false }) { Text("還原預設值") }
        OutlinedButton(onClick = { CalcParams.save(ctx, values()); saved = true }) { Text("儲存設定") }
    }
    if (saved) Text("已儲存，下次開啟將以此為起始值", style = MaterialTheme.typography.bodySmall)
}

@Composable
fun CompoundScreen() {
    val ctx = LocalContext.current
    var principal by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "compound.principal", "100000")) }
    var rate by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "compound.rate", "5")) }
    var years by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "compound.years", "10")) }
    var perYear by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "compound.perYear", "12")) }
    ScreenColumn {
        NumField("本金", principal) { principal = it }
        NumField("年利率 (%)", rate) { rate = it }
        NumField("年數", years) { years = it }
        NumField("每年複利次數（12=月複利）", perYear) { perYear = it }
        ParamButtons(onReset = { principal = "100000"; rate = "5"; years = "10"; perYear = "12" }, values = { mapOf("compound.principal" to principal, "compound.rate" to rate, "compound.years" to years, "compound.perYear" to perYear) })
        val p = principal.num(); val r = rate.num(); val y = years.num()
        val n = perYear.toIntOrNull()
        ResultCard(
            if (p == null || r == null || y == null || n == null || n <= 0 || y < 0) null
            else Calculations.compound(p, r, y, n).let {
                listOf("期末金額" to moneyInt(it.futureValue), "利息收益" to moneyInt(it.totalInterest))
            }
        )
    }
}

@Composable
fun DcaScreen() {
    val ctx = LocalContext.current
    var initial by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "dca.initial", "0")) }
    var monthly by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "dca.monthly", "10000")) }
    var rate by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "dca.rate", "7")) }
    var years by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "dca.years", "20")) }
    ScreenColumn {
        NumField("初始本金", initial) { initial = it }
        NumField("每月投入", monthly) { monthly = it }
        NumField("預期年化報酬率 (%)", rate) { rate = it }
        NumField("投資年數", years) { years = it }
        ParamButtons(onReset = { initial = "0"; monthly = "10000"; rate = "7"; years = "20" }, values = { mapOf("dca.initial" to initial, "dca.monthly" to monthly, "dca.rate" to rate, "dca.years" to years) })
        val a = initial.num(); val m = monthly.num(); val r = rate.num(); val y = years.num()
        ResultCard(
            if (a == null || m == null || r == null || y == null || y < 0) null
            else Calculations.dca(a, m, r, y).let {
                listOf(
                    "期末資產" to moneyInt(it.futureValue),
                    "總投入本金" to moneyInt(it.totalInvested),
                    "投資獲利" to moneyInt(it.gain)
                )
            }
        )
    }
}

@Composable
fun ReturnScreen() {
    val ctx = LocalContext.current
    var initial by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "ret.initial", "100000")) }
    var final by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "ret.final", "150000")) }
    var years by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "ret.years", "3")) }
    ScreenColumn {
        NumField("初始金額", initial) { initial = it }
        NumField("期末金額", final) { final = it }
        NumField("持有年數", years) { years = it }
        ParamButtons(onReset = { initial = "100000"; final = "150000"; years = "3" }, values = { mapOf("ret.initial" to initial, "ret.final" to final, "ret.years" to years) })
        val a = initial.num(); val b = final.num(); val y = years.num()
        ResultCard(
            if (a == null || b == null || y == null || a <= 0 || b < 0 || y <= 0) null
            else Calculations.returnRate(a, b, y).let {
                listOf(
                    "損益金額" to moneyInt(it.profit),
                    "總報酬率" to pct(it.totalReturnPct),
                    "年化報酬率 (CAGR)" to pct(it.cagrPct)
                )
            }
        )
    }
}

private val loanTypes = listOf("房貸", "信貸", "車貸", "其他")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanScreen() {
    val ctx = LocalContext.current
    var type by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "loan.type", loanTypes[0])) }
    var name by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "loan.name", "")) }
    var amount by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "loan.amount", "")) }
    var rate by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "loan.rate", "")) }
    var months by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "loan.months", "")) }
    var paid by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "loan.paid", "0")) }
    var day by rememberSaveable { mutableIntStateOf(CalcParams.get(ctx, "loan.day", "5").toIntOrNull() ?: 5) }
    var dayExpanded by remember { mutableStateOf(false) }

    val a = amount.num()
    val r = rate.num()
    val n = months.toIntOrNull()
    val k = paid.toIntOrNull()
    val result =
        if (a != null && r != null && n != null && k != null &&
            a > 0 && r >= 0 && n > 0 && k in 0..n
        ) Calculations.loanByMonths(a, r, n) else null

    ScreenColumn {
        Text("貸款型式", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            loanTypes.forEach { t ->
                FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t) })
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("名稱／備註（選填）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        NumField("貸款金額（元）", amount) { amount = it }
        NumField("利率（年利率 %）", rate) { rate = it }
        OutlinedTextField(
            value = months,
            onValueChange = { months = it.filter(Char::isDigit) },
            label = { Text("貸款期數（每月一期）") },
            supportingText = { Text("例如 20 年 = 240 期") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = paid,
            onValueChange = { paid = it.filter(Char::isDigit) },
            label = { Text("已繳期數") },
            supportingText = { Text("建立時已繳的期數；之後每個繳款日自動再繳一期") },
            isError = n != null && k != null && k > n,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = result?.let { String.format(Locale.US, "%,d", it.monthlyPayment.roundToLong()) } ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text("每月繳款（自動計算，元）") },
            supportingText = {
                Text("本息平均攤還：貸款金額、利率、期數算出每月固定金額，四捨五入到整數")
            },
            modifier = Modifier.fillMaxWidth()
        )
        ExposedDropdownMenuBox(
            expanded = dayExpanded,
            onExpandedChange = { dayExpanded = it },
            modifier = Modifier.fillMaxWidth(0.78f)
        ) {
            OutlinedTextField(
                value = "$day 日",
                onValueChange = {},
                readOnly = true,
                label = { Text("繳款日（每月幾號）") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dayExpanded) },
                modifier = Modifier.menuAnchor().fillMaxWidth()
            )
            ExposedDropdownMenu(expanded = dayExpanded, onDismissRequest = { dayExpanded = false }) {
                (1..31).forEach { d ->
                    DropdownMenuItem(
                        text = { Text("$d 日") },
                        onClick = { day = d; dayExpanded = false }
                    )
                }
            }
        }
        ParamButtons(onReset = { type = loanTypes[0]; name = ""; amount = ""; rate = ""; months = ""; paid = "0"; day = 5 }, values = { mapOf("loan.type" to type, "loan.name" to name, "loan.amount" to amount, "loan.rate" to rate, "loan.months" to months, "loan.paid" to paid, "loan.day" to day.toString()) })
        if (result != null && a != null && r != null && n != null && k != null) {
            ResultCard(
                listOf(
                    "還款總額" to moneyInt(result.totalPayment),
                    "利息總額" to moneyInt(result.totalInterest),
                    "剩餘期數" to "${n - k} 期",
                    "剩餘本金" to moneyInt(Calculations.remainingBalance(a, r, n, k).coerceAtLeast(0.0))
                )
            )
        }
    }
}

@Composable
fun GridScreen() {
    val ctx = LocalContext.current
    var upper by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "grid.upper", "120")) }
    var lower by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "grid.lower", "100")) }
    var grids by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "grid.grids", "10")) }
    var capital by rememberSaveable { mutableStateOf(CalcParams.get(ctx, "grid.capital", "100000")) }
    ScreenColumn {
        Text(
            "網格投資：把價格區間切成多格，每跌一格買進、漲一格賣出，賺取區間震盪的價差。",
            style = MaterialTheme.typography.bodyMedium
        )
        NumField("價格上限", upper) { upper = it }
        NumField("價格下限", lower) { lower = it }
        OutlinedTextField(
            value = grids,
            onValueChange = { grids = it.filter(Char::isDigit) },
            label = { Text("格數") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        NumField("投入總資金", capital) { capital = it }
        ParamButtons(onReset = { upper = "120"; lower = "100"; grids = "10"; capital = "100000" }, values = { mapOf("grid.upper" to upper, "grid.lower" to lower, "grid.grids" to grids, "grid.capital" to capital) })
        val u = upper.num(); val l = lower.num(); val g = grids.toIntOrNull(); val c = capital.num()
        if (u == null || l == null || g == null || c == null || l <= 0 || u <= l || g !in 1..200 || c <= 0) {
            ResultCard(null)
        } else {
            val r = Calculations.grid(u, l, g, c)
            ResultCard(
                listOf(
                    "每格價差" to money(r.step),
                    "每格資金" to moneyInt(r.perGridCapital),
                    "單格報酬率（每完成一次買賣）" to
                        "${pct(r.minRatePct)} ～ ${pct(r.maxRatePct)}",
                    "價格由下限漲到上限的總獲利" to moneyInt(r.totalProfit)
                )
            )
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row {
                        Text("買進價", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        Text("賣出價", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        Text("買進數量", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        Text("單格獲利", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                    }
                    r.levels.forEach { lv ->
                        Row {
                            Text(money(lv.buyPrice), Modifier.weight(1f))
                            Text(money(lv.sellPrice), Modifier.weight(1f))
                            Text(Calculations.roundInt(lv.quantity), Modifier.weight(1f))
                            Text(Calculations.roundInt(lv.profit), Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
