package com.example.invcalc.stock.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.invcalc.NumField
import com.example.invcalc.ScreenColumn
import com.example.invcalc.num
import com.example.invcalc.stock.Bar
import com.example.invcalc.stock.DateUtil
import com.example.invcalc.stock.GridLevels
import com.example.invcalc.stock.RollingRange
import com.example.invcalc.stock.Indicators
import com.example.invcalc.stock.Period
import com.example.invcalc.stock.Prophet
import com.example.invcalc.stock.ProphetParams
import com.example.invcalc.stock.ProphetResult
import com.example.invcalc.stock.Resample
import com.example.invcalc.stock.Stock
import com.example.invcalc.stock.StockCache
import com.example.invcalc.stock.StockStore
import com.example.invcalc.stock.Trend
import com.example.invcalc.stock.TwNames
import com.example.invcalc.stock.SymbolUtil
import com.example.invcalc.stock.YahooApi
import com.example.invcalc.stock.ZigZag
import com.example.invcalc.team.ui.Collapsible
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

// ---------------------------------------------------------------- 股票清單

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StockTab() {
    val context = LocalContext.current
    val store = remember { StockStore(context) }
    var stocks by remember { mutableStateOf(store.load()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dragList by remember { mutableStateOf<List<Stock>?>(null) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    var itemHeight by remember { mutableStateOf(0f) }

    fun update(list: List<Stock>) {
        stocks = list
        store.save(list)
    }

    // 已存的台股若還是英文名稱，背景補上中文簡稱
    LaunchedEffect(Unit) {
        val targets = stocks.filter { SymbolUtil.isTaiwanSymbol(it.symbol) && !SymbolUtil.hasCjk(it.name) }
        if (targets.isEmpty()) return@LaunchedEffect
        val found = withContext(Dispatchers.IO) {
            targets.mapNotNull { st -> TwNames.lookup(st.symbol)?.let { st.symbol to it.name } }.toMap()
        }
        if (found.isNotEmpty()) update(stocks.map { st -> found[st.symbol]?.let { st.copy(name = it) } ?: st })
    }

    val current = stocks.firstOrNull { it.symbol == selected }
    if (current != null) {
        BackHandler { selected = null }
        StockDetail(current, onBack = { selected = null })
        return
    }

    ScreenColumn {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showAdd = true }, modifier = Modifier.weight(1f)) { Text("新增股票") }
            OutlinedButton(
                onClick = { checked = emptySet(); showDelete = true },
                enabled = stocks.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) { Text("刪除") }
        }
        if (stocks.isEmpty()) {
            Text(
                "尚未新增股票。台股輸入數字即可（例如 2330，上櫃請輸入 6488.TWO），美股輸入代號（例如 AAPL）。",
                style = MaterialTheme.typography.bodyMedium
            )
        } else {
            Text("點一下查看分析，長按後上下拖曳可調整順序。", style = MaterialTheme.typography.bodySmall)
        }
        val spacingPx = with(LocalDensity.current) { 12.dp.toPx() }
        (dragList ?: stocks).forEach { stock ->
            key(stock.symbol) {
                val isDragging = draggingKey == stock.symbol
                Card(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                        .onSizeChanged { itemHeight = it.height.toFloat() }
                        .pointerInput(stock.symbol) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    draggingKey = stock.symbol
                                    dragOffset = 0f
                                    dragList = stocks
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                    val list = dragList
                                    if (list != null) {
                                        val idx = list.indexOfFirst { it.symbol == stock.symbol }
                                        val step = itemHeight + spacingPx
                                        if (dragOffset > step / 2 && idx in 0 until list.size - 1) {
                                            val m = list.toMutableList()
                                            m.add(idx + 1, m.removeAt(idx))
                                            dragList = m
                                            dragOffset -= step
                                        } else if (dragOffset < -step / 2 && idx > 0) {
                                            val m = list.toMutableList()
                                            m.add(idx - 1, m.removeAt(idx))
                                            dragList = m
                                            dragOffset += step
                                        }
                                    }
                                },
                                onDragEnd = {
                                    dragList?.let { update(it) }
                                    dragList = null
                                    draggingKey = null
                                    dragOffset = 0f
                                },
                                onDragCancel = {
                                    dragList = null
                                    draggingKey = null
                                    dragOffset = 0f
                                }
                            )
                        }
                        .clickable { selected = stock.symbol }
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stock.name.ifBlank { stock.symbol },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1
                            )
                            Text(stock.symbol, style = MaterialTheme.typography.bodySmall)
                        }
                        Text("≡", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
    }

    if (showAdd) {
        AddStockDialog(
            existing = stocks.map { it.symbol },
            onDismiss = { showAdd = false },
            onAdded = { update(stocks + it); showAdd = false }
        )
    }
    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("選擇要刪除的股票") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                checked = if (checked.size == stocks.size) emptySet() else stocks.map { it.symbol }.toSet()
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked.size == stocks.size && stocks.isNotEmpty(),
                            onCheckedChange = null
                        )
                        Text("全選", Modifier.padding(start = 8.dp))
                    }
                    stocks.forEach { st ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    checked = if (st.symbol in checked) checked - st.symbol else checked + st.symbol
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = st.symbol in checked, onCheckedChange = null)
                            Text(
                                "${st.name.ifBlank { st.symbol }}（${st.symbol}）",
                                Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = checked.isNotEmpty(),
                    onClick = {
                        update(stocks.filter { it.symbol !in checked })
                        checked = emptySet()
                        showDelete = false
                    }
                ) { Text("刪除（${checked.size}）") }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("取消") } }
        )
    }
}

private sealed interface NameState {
    object Idle : NameState
    object Searching : NameState
    class Found(val symbol: String, val name: String) : NameState
    object NotFound : NameState
}

/** 依代號找名稱：台股用證交所／櫃買中心的中文簡稱，其餘（或查無時）用 Yahoo 名稱。需在背景執行緒呼叫。 */
private fun findName(input: String): TwNames.Match? {
    TwNames.lookup(input)?.let { return it }
    val raw = input.trim().uppercase(Locale.US)
    val candidates = if (SymbolUtil.isTaiwanCode(raw)) listOf("$raw.TW", "$raw.TWO") else listOf(SymbolUtil.normalize(raw))
    for (c in candidates) {
        try {
            return TwNames.Match(c, YahooApi.fetchNameBlocking(c))
        } catch (e: Exception) {
            // 試下一個
        }
    }
    return null
}

@Composable
private fun AddStockDialog(existing: List<String>, onDismiss: () -> Unit, onAdded: (Stock) -> Unit) {
    var symbol by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var nameTouched by remember { mutableStateOf(false) }
    var lookup by remember { mutableStateOf<NameState>(NameState.Idle) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // 輸入代號後自動帶入名稱（停止輸入 0.5 秒後查詢）
    LaunchedEffect(symbol) {
        if (symbol.isBlank()) {
            lookup = NameState.Idle
            return@LaunchedEffect
        }
        lookup = NameState.Searching
        delay(500)
        val found = try {
            withContext(Dispatchers.IO) { findName(symbol) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (found != null) {
            lookup = NameState.Found(found.symbol, found.name)
            if (!nameTouched) name = found.name
        } else {
            lookup = NameState.NotFound
            if (!nameTouched) name = ""
        }
    }

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text("新增股票") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = symbol,
                    onValueChange = { symbol = it; error = null },
                    label = { Text("股票代號（如 2330、6488、AAPL）") },
                    singleLine = true,
                    enabled = !loading
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameTouched = true },
                    label = { Text("名稱（自動帶入，可修改）") },
                    singleLine = true,
                    enabled = !loading
                )
                when (val l = lookup) {
                    is NameState.Searching -> Text("查詢名稱中…", style = MaterialTheme.typography.bodySmall)
                    is NameState.Found -> Text("✔ ${l.symbol}：${l.name}", style = MaterialTheme.typography.bodySmall)
                    is NameState.NotFound -> Text(
                        "查不到名稱（仍可按新增，會連線驗證代號）",
                        style = MaterialTheme.typography.bodySmall
                    )
                    is NameState.Idle -> Unit
                }
                if (loading) Text("新增中…", style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !loading && symbol.isNotBlank(),
                onClick = {
                    val found = lookup as? NameState.Found
                    val raw = symbol.trim().uppercase(Locale.US)
                    val candidates = when {
                        found != null -> listOf(found.symbol)
                        SymbolUtil.isTaiwanCode(raw) -> listOf("$raw.TW", "$raw.TWO")
                        else -> listOf(SymbolUtil.normalize(raw))
                    }
                    if (candidates.any { it in existing }) {
                        error = "已在清單中"
                        return@TextButton
                    }
                    loading = true
                    error = null
                    scope.launch {
                        var parsed: YahooApi.Parsed? = null
                        var usedSymbol = ""
                        var lastError: String? = null
                        for (c in candidates) {
                            try {
                                parsed = withContext(Dispatchers.IO) { YahooApi.fetchBlocking(c) }
                                usedSymbol = c
                                break
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                lastError = e.message
                            }
                        }
                        if (parsed == null) {
                            error = lastError ?: "查詢失敗，請檢查代號與網路"
                            loading = false
                            return@launch
                        }
                        StockCache.put(usedSymbol, parsed.bars)
                        onAdded(Stock(usedSymbol, name.trim().ifBlank { found?.name ?: parsed.name }))
                    }
                }
            ) { Text("新增") }
        },
        dismissButton = { TextButton(enabled = !loading, onClick = onDismiss) { Text("取消") } }
    )
}

// ---------------------------------------------------------------- 單一股票分析

private sealed interface LoadState {
    object Loading : LoadState
    class Failed(val message: String) : LoadState
    class Ready(val bars: List<Bar>) : LoadState
}

@Composable
private fun StockDetail(stock: Stock, onBack: () -> Unit) {
    var state by remember(stock.symbol) { mutableStateOf<LoadState>(LoadState.Loading) }
    var reload by remember(stock.symbol) { mutableIntStateOf(0) }

    LaunchedEffect(stock.symbol, reload) {
        state = LoadState.Loading
        state = try {
            val cached = if (reload == 0) StockCache.get(stock.symbol) else null
            val bars = cached ?: withContext(Dispatchers.IO) { YahooApi.fetchBlocking(stock.symbol).bars }
            StockCache.put(stock.symbol, bars)
            LoadState.Ready(bars)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadState.Failed(e.message ?: "載入失敗")
        }
    }

    ScreenColumn {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← 返回") }
            Column(Modifier.weight(1f)) {
                Text(stock.name.ifBlank { stock.symbol }, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(stock.symbol, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { reload++ }) { Text("重新整理") }
        }
        when (val s = state) {
            is LoadState.Loading -> Text("載入股價資料中…")
            is LoadState.Failed -> {
                Text("載入失敗：${s.message}", color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { reload++ }) { Text("重試") }
            }
            is LoadState.Ready -> {
                val last = s.bars.last()
                Text(
                    "最新收盤 ${String.format(Locale.US, "%,.2f", last.close)}（${DateUtil.format(last.epochDay)}），" +
                        "共 ${s.bars.size} 個交易日資料",
                    style = MaterialTheme.typography.bodyMedium
                )
                SharpeSection(s.bars)
                BollingerSection(s.bars)
                VolumeSection(s.bars)
                SortinoSection(s.bars)
                TreynorSection(stock, s.bars)
                CapeSection(stock, s.bars)
                ProphetSection(s.bars)
                MovingAverageSection(s.bars)
                MomentumSection(s.bars)
                TrendLineSection(s.bars)
                ZigZagSection(s.bars)
                GridZigZagSection(s.bars)
                RollingSection(s.bars)
                Text("以上分析僅供參考，不構成投資建議。", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ---------------------------------------------------------------- 分析參數的儲存

/** 股票分析各項目的使用者輸入參數；按「儲存設定」後寫入，下次開啟時作為初始值。 */
private object StockParams {
    private fun prefs(c: Context) = c.getSharedPreferences("stock_params", Context.MODE_PRIVATE)
    fun get(c: Context, key: String, def: String): String = prefs(c).getString(key, null) ?: def
    fun periodIdx(c: Context, key: String): Int =
        (get(c, key, "0").toIntOrNull() ?: 0).coerceIn(0, Period.values().lastIndex)
    fun save(c: Context, values: Map<String, String>) {
        prefs(c).edit().apply { values.forEach { (k, v) -> putString(k, v) } }.apply()
    }
}

/** 「儲存設定」按鍵：把本項目目前的輸入值存起來，下次開啟程式時作為起始值。 */
@Composable
private fun SaveParamsButton(values: () -> Map<String, String>) {
    val ctx = LocalContext.current
    var saved by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { StockParams.save(ctx, values()); saved = true }) { Text("儲存設定") }
        if (saved) Text("已儲存，下次開啟將以此為起始值", style = MaterialTheme.typography.bodySmall)
    }
}

/** 分析區塊：可展開／收合，預設收合（收合時不會建立圖表）。 */
@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Collapsible(title, key = "stock:section:$title") { content() }
}

@Composable
private fun PeriodChips(selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Period.values().forEachIndexed { i, p ->
            FilterChip(selected = selected == i, onClick = { onSelect(i) }, label = { Text(p.label) })
        }
    }
}

private val cBlue = Color(0xFF1E88E5)
private val cOrange = Color(0xFFFB8C00)
private val cRed = Color(0xFFE53935)
private val cGreen = Color(0xFF43A047)
private val cGray = Color(0xFF757575)
private val cProphet = Color(0xFF0072B2) // Prophet 官方圖的藍色

private fun f2(v: Double) = if (v.isFinite()) String.format(Locale.US, "%.2f", v) else "—"

// ---------------------------------------------------------------- 1. 夏普值

@Composable
private fun SharpeSection(bars: List<Bar>) {
    val ctx = LocalContext.current
    var periodIdx by rememberSaveable { mutableIntStateOf(StockParams.periodIdx(ctx, "sharpe.period")) }
    var rf by rememberSaveable { mutableStateOf(StockParams.get(ctx, "sharpe.rf", "1.5")) }
    val period = Period.values()[periodIdx]
    val data = remember(bars, periodIdx) { Resample.toPeriod(bars, period) }
    val res = remember(data, periodIdx, rf) { Indicators.sharpe(data, period, rf.num() ?: 0.0) }

    SectionCard("1. 夏普值（Sharpe Ratio）") {
        PeriodChips(periodIdx) { periodIdx = it }
        NumField("無風險利率（年化 %）", rf) { rf = it }
        SaveParamsButton { mapOf("sharpe.period" to periodIdx.toString(), "sharpe.rf" to rf) }
        if (res == null) {
            Text("資料不足：${period.label}至少需要 ${period.sharpeWindow + 1} 根 K 棒。")
        } else {
            val latest = res.rolling.lastOrNull { it.isFinite() } ?: Double.NaN
            Text(
                "最新滾動夏普值（近 ${res.window} 根${period.label}，年化）：${f2(latest)}\n" +
                    "整段期間夏普值：${f2(res.overall)}\n" +
                    "一般來說 >1 為佳、>2 為優、<0 表示報酬不及無風險利率。",
                style = MaterialTheme.typography.bodyMedium
            )
            ZoomableLineChart(
                labels = res.dates.map { DateUtil.format(it) },
                series = listOf(ChartSeries("滾動夏普值", cBlue, res.rolling)),
                initialVisible = 150
            )
        }
    }
}

// ---------------------------------------------------------------- 2. 布林通道 + 成交量

@Composable
private fun BollingerSection(bars: List<Bar>) {
    val ctx = LocalContext.current
    var periodIdx by rememberSaveable { mutableIntStateOf(StockParams.periodIdx(ctx, "boll.period")) }
    var maText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "boll.ma", "20")) }
    var kText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "boll.k", "2")) }
    val period = Period.values()[periodIdx]
    val data = remember(bars, periodIdx) { Resample.toPeriod(bars, period) }
    val window = maText.toIntOrNull()
    val k = kText.num()
    val paramsOk = window != null && k != null && window in 2..250 && k > 0.0 && k <= 10.0
    val res = remember(data, window, k) {
        if (window != null && k != null && window in 2..250 && k > 0.0 && k <= 10.0)
            Indicators.bollinger(data, window, k) else null
    }
    val vol = remember(data) { Indicators.volumeFull(data, 20, 2.0) }

    SectionCard("2. 布林通道與成交量") {
        PeriodChips(periodIdx) { periodIdx = it }
        NumField("均線根數（預設 20，範圍 2–250）", maText) { maText = it.filter(Char::isDigit) }
        NumField("標準差倍數（預設 2，範圍 0–10）", kText) { kText = it }
        OutlinedButton(onClick = { maText = "20"; kText = "2" }) { Text("還原預設值（20、2）") }
        SaveParamsButton { mapOf("boll.period" to periodIdx.toString(), "boll.ma" to maText, "boll.k" to kText) }
        if (!paramsOk) {
            Text("參數無效：均線根數需為 2–250 的整數，標準差倍數需大於 0 且不超過 10。", color = MaterialTheme.colorScheme.error)
        } else if (res == null) {
            Text("資料不足：${period.label}至少需要 $window 根 K 棒。")
        } else {
            val i = res.close.lastIndex
            val c = res.close[i]
            val position = when {
                c > res.upper[i] -> "收盤價高於上軌（偏強／可能過熱）"
                c < res.lower[i] -> "收盤價低於下軌（偏弱／可能超跌）"
                else -> "收盤價位於通道內"
            }
            val pctB = (c - res.lower[i]) / (res.upper[i] - res.lower[i]) * 100
            Text(
                "${window} 根均線 ± ${kText} 倍標準差\n" +
                    "最新${period.label}：上軌 ${f2(res.upper[i])}、中軌 ${f2(res.mid[i])}、下軌 ${f2(res.lower[i])}\n" +
                    "$position（%B = ${f2(pctB)}%）",
                style = MaterialTheme.typography.bodyMedium
            )
            val labels = res.dates.map { DateUtil.format(it) }
            // 兩張圖共用同一個檢視狀態：日期完全對齊，縮放與平移同步
            val view = rememberChartViewState(labels.size, 150)
            ZoomableLineChart(
                labels = labels,
                series = listOf(
                    ChartSeries("收盤價", cBlue, res.close),
                    ChartSeries("中軌", cOrange, res.mid, 1.2f),
                    ChartSeries("上軌", cRed, res.upper, 1.2f),
                    ChartSeries("下軌", cGreen, res.lower, 1.2f)
                ),
                band = res.upper to res.lower,
                bandName = "通道",
                bandColor = cGray,
                state = view,
                showHint = false
            )
            // 成交量：與上圖相同的日期範圍（前 window-1 根沒有布林通道，故從 offset 起）
            val off = data.size - labels.size
            Text("成交量（日期與上圖對齊）", style = MaterialTheme.typography.labelLarge)
            ZoomableLineChart(
                labels = labels,
                series = listOf(
                    ChartSeries("成交量", cBlue, vol.volume.subList(off, data.size), 1.2f),
                    ChartSeries("均量（20 根）", cOrange, vol.average.subList(off, data.size), 1.6f),
                    ChartSeries("2 倍門檻", cRed, vol.threshold.subList(off, data.size), 1.2f)
                ),
                chartHeight = 150.dp,
                state = view
            )
            Text(
                "成交量線高過紅色門檻線（均量的 2 倍）的日期即為量能突高。兩張圖同步縮放與拖曳。",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

// ---------------------------------------------------------------- 3. 交易量突高

@Composable
private fun VolumeSection(bars: List<Bar>) {
    val res = remember(bars) { Indicators.volumeSpike(bars, 20, 2.0) }
    val series = remember(bars) { Indicators.volumeSeries(bars, 20, 2.0) }
    SectionCard("3. 交易量突高判斷") {
        if (res == null || series == null) {
            Text("資料不足，無法計算（需至少 21 個交易日且有成交量）。")
        } else {
            Text(
                if (res.isSpike) "⚠ 量能突高" else "量能正常",
                style = MaterialTheme.typography.titleLarge,
                color = if (res.isSpike) cRed else cGreen
            )
            Text(
                "日期：${DateUtil.format(res.date)}\n" +
                    "當日成交量：${String.format(Locale.US, "%,.0f", res.volume)}\n" +
                    "近 20 個交易日平均量（月均量）：${String.format(Locale.US, "%,.0f", res.average)}\n" +
                    "倍數：${f2(res.ratio)} 倍（判斷標準：當日量 ≥ 月均量的 2 倍）\n" +
                    "近一年（約 250 個交易日）量能突高天數：${series.spikeFlags.takeLast(250).count { it }} 天",
                style = MaterialTheme.typography.bodyMedium
            )
            Text("成交量曲線圖請見上方「2. 布林通道與成交量」下方。", style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---------------------------------------------------------------- 4. 索提諾比率

@Composable
private fun SortinoSection(bars: List<Bar>) {
    val ctx = LocalContext.current
    var periodIdx by rememberSaveable { mutableIntStateOf(StockParams.periodIdx(ctx, "sortino.period")) }
    var rf by rememberSaveable { mutableStateOf(StockParams.get(ctx, "sortino.rf", "1.5")) }
    val period = Period.values()[periodIdx]
    val data = remember(bars, periodIdx) { Resample.toPeriod(bars, period) }
    val res = remember(data, periodIdx, rf) { Indicators.sortino(data, period, rf.num() ?: 0.0) }

    SectionCard("4. 索提諾比率（Sortino Ratio）") {
        Text(
            "與夏普值類似，但只把「低於無風險利率的下跌波動」視為風險，不懲罰向上的波動。",
            style = MaterialTheme.typography.bodySmall
        )
        PeriodChips(periodIdx) { periodIdx = it }
        NumField("無風險利率（年化 %）", rf) { rf = it }
        SaveParamsButton { mapOf("sortino.period" to periodIdx.toString(), "sortino.rf" to rf) }
        if (res == null) {
            Text("資料不足：${period.label}至少需要 ${period.sharpeWindow + 1} 根 K 棒。")
        } else {
            val latest = res.rolling.lastOrNull { it.isFinite() } ?: Double.NaN
            Text(
                "最新滾動索提諾比率（近 ${res.window} 根${period.label}，年化）：${f2(latest)}\n" +
                    "整段期間索提諾比率：${f2(res.overall)}\n" +
                    "數值越高代表每承擔一單位下檔風險所得的超額報酬越高；期間內完全沒有下跌時無法計算（圖上斷線）。",
                style = MaterialTheme.typography.bodyMedium
            )
            ZoomableLineChart(
                labels = res.dates.map { DateUtil.format(it) },
                series = listOf(ChartSeries("滾動索提諾比率", cGreen, res.rolling)),
                initialVisible = 150
            )
        }
    }
}

// ---------------------------------------------------------------- 5. 崔納比率

@Composable
private fun TreynorSection(stock: Stock, bars: List<Bar>) {
    val taiwan = SymbolUtil.isTaiwanSymbol(stock.symbol)
    val indexSymbol = if (taiwan) "^TWII" else "^GSPC"
    val indexName = if (taiwan) "台灣加權指數" else "S&P 500 指數"
    var idx by remember(indexSymbol) { mutableStateOf<LoadState>(LoadState.Loading) }
    val ctx = LocalContext.current
    var periodIdx by rememberSaveable { mutableIntStateOf(StockParams.periodIdx(ctx, "treynor.period")) }
    var rf by rememberSaveable { mutableStateOf(StockParams.get(ctx, "treynor.rf", "1.5")) }
    val period = Period.values()[periodIdx]

    LaunchedEffect(indexSymbol) {
        idx = try {
            val b = StockCache.get(indexSymbol)
                ?: withContext(Dispatchers.IO) { YahooApi.fetchBlocking(indexSymbol).bars }
            StockCache.put(indexSymbol, b)
            LoadState.Ready(b)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadState.Failed(e.message ?: "載入失敗")
        }
    }
    val idxBars = (idx as? LoadState.Ready)?.bars
    val res = remember(bars, idxBars, periodIdx, rf) {
        idxBars?.let { Indicators.treynor(bars, it, period, rf.num() ?: 0.0) }
    }

    SectionCard("5. 崔納比率（Treynor Ratio）") {
        Text(
            "每承擔一單位「市場風險（Beta）」所得到的年化超額報酬，市場基準為$indexName。",
            style = MaterialTheme.typography.bodySmall
        )
        PeriodChips(periodIdx) { periodIdx = it }
        NumField("無風險利率（年化 %）", rf) { rf = it }
        SaveParamsButton { mapOf("treynor.period" to periodIdx.toString(), "treynor.rf" to rf) }
        when (val s = idx) {
            is LoadState.Loading -> Text("載入大盤資料中…")
            is LoadState.Failed -> Text("大盤資料載入失敗：${s.message}", color = MaterialTheme.colorScheme.error)
            is LoadState.Ready -> if (res == null) {
                Text("資料不足：${period.label}與大盤重疊的資料至少需要 ${period.sharpeWindow + 1} 根 K 棒。")
            } else {
                val latest = res.treynorPct.lastOrNull { it.isFinite() } ?: Double.NaN
                val latestBeta = res.beta.lastOrNull { it.isFinite() } ?: Double.NaN
                Text(
                    "最新滾動崔納比率（近 ${res.window} 根${period.label}）：${f2(latest)}%（Beta ${f2(latestBeta)}）\n" +
                        "整段期間：崔納比率 ${f2(res.overallTreynorPct)}%、Beta ${f2(res.overallBeta)}\n" +
                        "Beta > 1 代表波動大於大盤；崔納比率越高越好。Beta 接近 0 時比率無意義（圖上斷線）。",
                    style = MaterialTheme.typography.bodyMedium
                )
                val labels = res.dates.map { DateUtil.format(it) }
                ZoomableLineChart(
                    labels = labels,
                    series = listOf(ChartSeries("滾動崔納比率（%）", cBlue, res.treynorPct)),
                    initialVisible = 150
                )
                ZoomableLineChart(
                    labels = labels,
                    series = listOf(ChartSeries("滾動 Beta", cOrange, res.beta)),
                    initialVisible = 150
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 6. 席勒本益比

@Composable
private fun CapeSection(stock: Stock, bars: List<Bar>) {
    var eps by remember(stock.symbol) { mutableStateOf<List<Indicators.EpsPoint>?>(StockCache.getEps(stock.symbol)) }
    LaunchedEffect(stock.symbol) {
        if (eps == null) {
            val list = try {
                withContext(Dispatchers.IO) { YahooApi.fetchEpsBlocking(stock.symbol) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            StockCache.putEps(stock.symbol, list)
            eps = list
        }
    }
    val monthly = remember(bars) { Resample.toPeriod(bars, Period.MONTH) }
    val e = eps
    val res = remember(monthly, e) { e?.let { Indicators.cape(monthly, it) } }

    SectionCard("6. 席勒本益比（Shiller P/E，CAPE）") {
        Text(
            "股價 ÷ 過去最多 10 年的平均年度 EPS，用來平滑景氣循環。本程式未做通膨調整；" +
                "Yahoo 免費資料通常只有近 4–5 年的年度 EPS，因此多半不足 10 年，數值僅供參考。",
            style = MaterialTheme.typography.bodySmall
        )
        when {
            e == null -> Text("載入財報 EPS 中…")
            e.isEmpty() -> Text("Yahoo 未提供此股票的歷年 EPS，無法計算席勒本益比。")
            res == null -> Text("EPS 平均為負或資料不足，無法計算。")
            else -> {
                val ratio = res.latest / res.median
                val verdict = when {
                    ratio > 1.2 -> "高於自身歷史中位數（相對偏貴）"
                    ratio < 0.8 -> "低於自身歷史中位數（相對偏便宜）"
                    else -> "接近自身歷史中位數"
                }
                Text(
                    "最新席勒本益比：${f2(res.latest)} 倍\n" +
                        "採用 ${res.yearsUsed} 年平均 EPS：${f2(res.avgEps)}\n" +
                        "此區間歷史中位數：${f2(res.median)} 倍\n$verdict",
                    style = MaterialTheme.typography.bodyMedium
                )
                ZoomableLineChart(
                    labels = res.dates.map { DateUtil.format(it) },
                    series = listOf(
                        ChartSeries("席勒本益比", cBlue, res.cape),
                        ChartSeries("歷史中位數", cGray, List(res.cape.size) { res.median }, 1.2f)
                    ),
                    initialVisible = 120
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 8. 動態線（移動平均線）

@Composable
private fun MovingAverageSection(bars: List<Bar>) {
    val ctx = LocalContext.current
    var periodIdx by rememberSaveable { mutableIntStateOf(StockParams.periodIdx(ctx, "ma.period")) }
    var sText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "ma.s", "5")) }
    var mText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "ma.m", "20")) }
    var lText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "ma.l", "60")) }
    val period = Period.values()[periodIdx]
    val data = remember(bars, periodIdx) { Resample.toPeriod(bars, period) }
    val s = sText.toIntOrNull()
    val m = mText.toIntOrNull()
    val l = lText.toIntOrNull()
    val ok = s != null && m != null && l != null && s in 2..500 && m in 2..500 && l in 2..500 && s < m && m < l

    SectionCard("8. 動態線（移動平均線）") {
        PeriodChips(periodIdx) { periodIdx = it }
        NumField("短期均線根數（預設 5）", sText) { sText = it.filter(Char::isDigit) }
        NumField("中期均線根數（預設 20）", mText) { mText = it.filter(Char::isDigit) }
        NumField("長期均線根數（預設 60）", lText) { lText = it.filter(Char::isDigit) }
        OutlinedButton(onClick = { sText = "5"; mText = "20"; lText = "60" }) { Text("還原預設值（5、20、60）") }
        SaveParamsButton { mapOf("ma.period" to periodIdx.toString(), "ma.s" to sText, "ma.m" to mText, "ma.l" to lText) }
        if (!ok) {
            Text("參數無效：三個根數需為 2–500 的整數，且 短期 < 中期 < 長期。", color = MaterialTheme.colorScheme.error)
        } else if (data.size < l!!) {
            Text("資料不足：${period.label}至少需要 $l 根 K 棒。")
        } else {
            val close = data.map { it.close }
            val ma1 = remember(data, s) { Trend.sma(close, s!!) }
            val ma2 = remember(data, m) { Trend.sma(close, m!!) }
            val ma3 = remember(data, l) { Trend.sma(close, l) }
            val i = close.lastIndex
            val c = close[i]
            val align = when {
                c > ma1[i] && ma1[i] > ma2[i] && ma2[i] > ma3[i] -> "多頭排列（價格 > 短 > 中 > 長），趨勢向上"
                c < ma1[i] && ma1[i] < ma2[i] && ma2[i] < ma3[i] -> "空頭排列（價格 < 短 < 中 < 長），趨勢向下"
                else -> "均線糾結／無明確排列，方向未明"
            }
            val cross = Trend.crosses(ma1, ma2).lastOrNull()
            val crossText = if (cross == null) "區間內沒有短、中期均線交叉"
            else "最近一次：${if (cross.golden) "黃金交叉（偏多）" else "死亡交叉（偏空）"}，" +
                "${DateUtil.format(data[cross.index].epochDay)}（${i - cross.index} 根${period.label}前）"
            Text(
                "最新${period.label}收盤 ${f2(c)}\n" +
                    "MA$s ${f2(ma1[i])}、MA$m ${f2(ma2[i])}、MA$l ${f2(ma3[i])}\n" +
                    "$align\n短、中期均線交叉：$crossText",
                style = MaterialTheme.typography.bodyMedium
            )
            ZoomableLineChart(
                labels = data.map { DateUtil.format(it.epochDay) },
                series = listOf(
                    ChartSeries("收盤價", cGray, close, 1.2f),
                    ChartSeries("MA$s", cRed, ma1, 1.4f),
                    ChartSeries("MA$m", cOrange, ma2, 1.6f),
                    ChartSeries("MA$l", cBlue, ma3, 1.8f)
                ),
                initialVisible = 150
            )
        }
    }
}

// ---------------------------------------------------------------- 9. 動能線（變動率）

@Composable
private fun MomentumSection(bars: List<Bar>) {
    val ctx = LocalContext.current
    var periodIdx by rememberSaveable { mutableIntStateOf(StockParams.periodIdx(ctx, "mom.period")) }
    var nText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "mom.n", "12")) }
    val period = Period.values()[periodIdx]
    val data = remember(bars, periodIdx) { Resample.toPeriod(bars, period) }
    val n = nText.toIntOrNull()
    val ok = n != null && n in 1..250

    SectionCard("9. 動能線（Momentum／變動率）") {
        PeriodChips(periodIdx) { periodIdx = it }
        NumField("動能期數 N（預設 12，範圍 1–250）", nText) { nText = it.filter(Char::isDigit) }
        OutlinedButton(onClick = { nText = "12" }) { Text("還原預設值（12）") }
        SaveParamsButton { mapOf("mom.period" to periodIdx.toString(), "mom.n" to nText) }
        if (!ok) {
            Text("參數無效：N 需為 1–250 的整數。", color = MaterialTheme.colorScheme.error)
        } else if (data.size <= n!! + 5) {
            Text("資料不足：${period.label}至少需要 ${n + 6} 根 K 棒。")
        } else {
            val close = data.map { it.close }
            val mom = remember(data, n) { Trend.momentum(close, n) }
            val i = mom.lastIndex
            val now = mom[i]
            val prev = mom[i - 5]
            val strength = when {
                now > 0 && now > prev -> "動能為正且增強（上漲加速）"
                now > 0 -> "動能為正但減弱（上漲趨緩，留意轉折）"
                now < 0 && now < prev -> "動能為負且擴大（下跌加速）"
                now < 0 -> "動能為負但收斂（跌勢趨緩，可能築底）"
                else -> "動能為零（持平）"
            }
            Text(
                "最新動能（近 $n 根${period.label}變動率）：${f2(now)}%\n" +
                    "5 根${period.label}前：${f2(prev)}%\n$strength\n" +
                    "動能線在 0 以上代表價格高於 $n 根前，穿越 0 軸常被視為趨勢轉換訊號。",
                style = MaterialTheme.typography.bodyMedium
            )
            ZoomableLineChart(
                labels = data.map { DateUtil.format(it.epochDay) },
                series = listOf(
                    ChartSeries("動能 %", cBlue, mom, 1.6f),
                    ChartSeries("0 軸", cGray, mom.map { if (it.isFinite()) 0.0 else Double.NaN }, 1.0f)
                ),
                initialVisible = 150
            )
        }
    }
}

// ---------------------------------------------------------------- 10. 趨勢線（線性迴歸）

@Composable
private fun TrendLineSection(bars: List<Bar>) {
    val ctx = LocalContext.current
    var periodIdx by rememberSaveable { mutableIntStateOf(StockParams.periodIdx(ctx, "trend.period")) }
    var wText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "trend.w", "120")) }
    val period = Period.values()[periodIdx]
    val data = remember(bars, periodIdx) { Resample.toPeriod(bars, period) }
    val w = wText.toIntOrNull()
    val ok = w != null && w in 10..1000

    SectionCard("10. 趨勢線（線性迴歸）") {
        PeriodChips(periodIdx) { periodIdx = it }
        NumField("取樣根數（預設 120，範圍 10–1000）", wText) { wText = it.filter(Char::isDigit) }
        OutlinedButton(onClick = { wText = "120" }) { Text("還原預設值（120）") }
        SaveParamsButton { mapOf("trend.period" to periodIdx.toString(), "trend.w" to wText) }
        if (!ok) {
            Text("參數無效：取樣根數需為 10–1000 的整數。", color = MaterialTheme.colorScheme.error)
        } else if (data.size < w!!) {
            Text("資料不足：${period.label}至少需要 $w 根 K 棒。")
        } else {
            val close = data.map { it.close }
            val reg = remember(data, w) { Trend.linreg(close, w) }
            if (reg == null) {
                Text("無法計算趨勢線。")
            } else {
                val last = reg.fitted.last()
                val z = if (reg.sigma > 1e-12) (close.last() - last) / reg.sigma else 0.0
                val perBarPct = if (last != 0.0) reg.slope / last * 100.0 else 0.0
                val dir = when {
                    reg.slope > 0 && reg.r2 >= 0.6 -> "明確上升趨勢"
                    reg.slope < 0 && reg.r2 >= 0.6 -> "明確下降趨勢"
                    reg.slope > 0 -> "緩升但走勢雜亂（趨勢可信度低）"
                    reg.slope < 0 -> "緩降但走勢雜亂（趨勢可信度低）"
                    else -> "橫向盤整"
                }
                val pos = when {
                    z > 2 -> "收盤價高於趨勢線上緣（+2σ），短線偏熱"
                    z > 1 -> "收盤價在趨勢線之上（+1σ 以上），偏強"
                    z < -2 -> "收盤價低於趨勢線下緣（−2σ），短線超跌"
                    z < -1 -> "收盤價在趨勢線之下（−1σ 以下），偏弱"
                    else -> "收盤價貼近趨勢線（±1σ 內）"
                }
                Text(
                    "近 $w 根${period.label}：$dir\n" +
                        "斜率每根約 ${f2(perBarPct)}%（${f2(reg.slope)} 元），R² = ${f2(reg.r2)}\n" +
                        "最新收盤 ${f2(close.last())}，趨勢線 ${f2(last)}，偏離 ${f2(z)} 個標準差\n$pos",
                    style = MaterialTheme.typography.bodyMedium
                )
                val n = close.size
                fun padded(f: (Int) -> Double): List<Double> =
                    List(n) { idx -> if (idx >= reg.start) f(idx - reg.start) else Double.NaN }
                ZoomableLineChart(
                    labels = data.map { DateUtil.format(it.epochDay) },
                    series = listOf(
                        ChartSeries("收盤價", cGray, close, 1.2f),
                        ChartSeries("趨勢線", cBlue, padded { reg.fitted[it] }, 1.8f),
                        ChartSeries("+2σ", cRed, padded { reg.fitted[it] + 2 * reg.sigma }, 1.0f),
                        ChartSeries("−2σ", cGreen, padded { reg.fitted[it] - 2 * reg.sigma }, 1.0f)
                    ),
                    initialVisible = minOf(n, w + 30)
                )
                Text("趨勢線以最近 $w 根收盤價做線性迴歸，紅綠線為 ±2 倍殘差標準差通道。", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ---------------------------------------------------------------- 11. ZigZag 轉折分析

@Composable
private fun ZigZagSection(bars: List<Bar>) {
    val ctx = LocalContext.current
    var thText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "zigzag.th", "5")) }
    val th = thText.num()
    val ok = th != null && th > 0.0 && th <= 50.0

    SectionCard("11. ZigZag 轉折分析") {
        NumField("反轉門檻（%，預設 5，範圍 0.1–50）", thText) { thText = it }
        OutlinedButton(onClick = { thText = "5" }) { Text("還原預設值（5）") }
        SaveParamsButton { mapOf("zigzag.th" to thText) }
        if (!ok) {
            Text("參數無效：反轉門檻需大於 0 且不超過 50。", color = MaterialTheme.colorScheme.error)
        } else {
            val close = remember(bars) { bars.map { it.close } }
            val pivots = remember(bars, th) { ZigZag.pivots(close, th!!) }
            val nx = remember(pivots, th) { ZigZag.next(pivots, th!!) }
            ZigZagResult(
                bars, pivots, nx,
                ruleText = "價格自高點回落或自低點反彈超過 ${thText}% 才算一次反轉",
                lowThresholdHint = "在目前門檻 ${thText}% 下轉折不足（至少需要 3 個轉折點），請調低反轉門檻。",
                noteThreshold = "門檻 ${thText}%"
            )
        }
    }
}

/** ZigZag 結果顯示：摘要、明日轉折觸發價、三張同步圖表（ZigZag 折線／落差百分比／反轉天數）。 */
@Composable
private fun ZigZagResult(
    bars: List<Bar>,
    pivots: List<ZigZag.Pivot>,
    nx: ZigZag.Next?,
    ruleText: String,
    lowThresholdHint: String,
    noteThreshold: String
) {
    if (pivots.size < 3) {
        Text(lowThresholdHint)
        return
    }
    val close = remember(bars) { bars.map { it.close } }
    val n = close.size
    val legs = remember(pivots) { ZigZag.legs(pivots) }
    val labels = remember(bars) { bars.map { DateUtil.format(it.epochDay) } }
    val view = rememberChartViewState(n, minOf(n, 250))
    val last = pivots.last()
    val ups = legs.filter { it.up }
    val downs = legs.filter { !it.up }
    fun avg(l: List<Double>) = if (l.isEmpty()) "—" else f2(l.average())
    Text(
        "以收盤價計算：$ruleText。\n" +
            "共 ${pivots.size} 個轉折（高點 ${pivots.count { it.high }}、低點 ${pivots.count { !it.high }}）\n" +
            "平均上升段 +${avg(ups.map { it.pct })}%、平均下降段 ${avg(downs.map { it.pct })}%\n" +
            "平均反轉天數 ${avg(legs.map { it.days.toDouble() })} 個交易日\n" +
            "最近轉折：${if (last.high) "高點" else "低點"} ${f2(last.price)}（${DateUtil.format(bars[last.index].epochDay)}，" +
            "尚未確認，後續反向超過門檻才成立）",
        style = MaterialTheme.typography.bodyMedium
    )

    if (nx != null) {
        val lastClose = close.last()
        val dist = (nx.confirmPrice / lastClose - 1.0) * 100.0
        val ext = if (nx.upTrend) "高點" else "低點"
        val confirmLine =
            if (nx.upTrend) "明日收盤 ≤ ${f2(nx.confirmPrice)}（較今日收盤 ${f2(dist)}%）→ 確認 ${f2(nx.extPrice)} 為轉折高點，轉為下降段"
            else "明日收盤 ≥ ${f2(nx.confirmPrice)}（較今日收盤 +${f2(dist)}%）→ 確認 ${f2(nx.extPrice)} 為轉折低點，轉為上升段"
        val extendLine =
            if (nx.upTrend) "明日收盤 > ${f2(nx.extPrice)} → 高點上移（目前上升段延續）"
            else "明日收盤 < ${f2(nx.extPrice)} → 低點下移（目前下降段延續）"
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("明日轉折觸發價（目前為${if (nx.upTrend) "上升" else "下降"}段，極值$ext ${f2(nx.extPrice)}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("• $confirmLine", style = MaterialTheme.typography.bodyMedium)
                Text("• $extendLine", style = MaterialTheme.typography.bodyMedium)
                Text("• 介於兩者之間：維持現狀，轉折尚未確認。", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "說明：ZigZag 的轉折要等價格反向走完門檻才成立，無法預測明日高低點本身，" +
                        "這裡算的是「明日收盤價到哪裡才會確認反轉」，以收盤價、$noteThreshold 精確計算。",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }

    Text("① ZigZag 折線（紅＝高點、綠＝低點）", style = MaterialTheme.typography.labelLarge)
    ZoomableLineChart(
        labels = labels,
        series = listOf(
            ChartSeries("收盤價", cGray, close, 1.0f),
            ChartSeries("ZigZag", cBlue, ZigZag.line(n, pivots), 1.8f),
            ChartSeries("高點", cRed, ZigZag.points(n, pivots, true), dots = true, dotRadiusDp = 4.5f),
            ChartSeries("低點", cGreen, ZigZag.points(n, pivots, false), dots = true, dotRadiusDp = 4.5f)
        ),
        state = view,
        showHint = false
    )

    Text("② 轉折落差百分比（每段高低點之間的漲跌幅 %）", style = MaterialTheme.typography.labelLarge)
    ZoomableLineChart(
        labels = labels,
        series = listOf(
            ChartSeries("落差 %", cBlue, ZigZag.step(n, legs) { it.pct }, 1.6f),
            ChartSeries("上升段終點", cRed, ZigZag.legPoints(n, legs, true) { it.pct }, dots = true, dotRadiusDp = 4.5f),
            ChartSeries("下降段終點", cGreen, ZigZag.legPoints(n, legs, false) { it.pct }, dots = true, dotRadiusDp = 4.5f)
        ),
        chartHeight = 170.dp,
        state = view,
        showHint = false
    )

    Text("③ 反轉天數（相鄰高低點間隔的交易日數）", style = MaterialTheme.typography.labelLarge)
    ZoomableLineChart(
        labels = labels,
        series = listOf(
            ChartSeries("反轉天數", cOrange, ZigZag.step(n, legs) { it.days.toDouble() }, 1.6f),
            ChartSeries("上升段終點", cRed, ZigZag.legPoints(n, legs, true) { it.days.toDouble() }, dots = true, dotRadiusDp = 4.5f),
            ChartSeries("下降段終點", cGreen, ZigZag.legPoints(n, legs, false) { it.days.toDouble() }, dots = true, dotRadiusDp = 4.5f)
        ),
        chartHeight = 170.dp,
        state = view
    )
    Text(
        "三張圖日期對齊並同步縮放、拖曳；階梯線代表該段（前一轉折之後到本轉折）的數值，圓點標在轉折發生日。",
        style = MaterialTheme.typography.bodySmall
    )
}

// ---------------------------------------------------------------- 12. 網格投資（3 年最高價為基準）

private const val GRID_LOOKBACK_DAYS = 1095L // 3 年
private const val GRID_MAX_LINES = 40

@Composable
private fun GridZigZagSection(bars: List<Bar>) {
    val ctx = LocalContext.current
    var thText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "gridzz.th", "5")) }
    var bufText by rememberSaveable { mutableStateOf(StockParams.get(ctx, "gridzz.buf", "20")) }
    val th = thText.num()
    val bufPct = bufText.num()
    val ok = th != null && th > 0.0 && th <= 50.0 && bufPct != null && bufPct >= 0.0 && bufPct <= 90.0

    SectionCard("12. 網格投資（3 年最高價為基準）") {
        Text(
            "以過往 3 年的最高股價為基準價，格寬 ＝ 基準價 × 漲跌門檻 %；格線位於格寬的整數倍價位。" +
                "收盤價由下往上穿越格線標示紅點（上漲），由上往下穿越標示綠點（下跌）；紅綠點標在當日收盤價上，" +
                "所以上穿的點在格線上方、下穿的點在格線下方，來回震盪時也不會疊在一起。",
            style = MaterialTheme.typography.bodySmall
        )
        NumField("漲跌門檻（%，以基準價計算，預設 5，範圍 0.1–50）", thText) { thText = it }
        NumField("緩衝（% 格寬，價格多走這一段才算訊號，預設 20，範圍 0–90）", bufText) { bufText = it }
        OutlinedButton(onClick = { thText = "5"; bufText = "20" }) { Text("還原預設值（5、20）") }
        SaveParamsButton { mapOf("gridzz.th" to thText, "gridzz.buf" to bufText) }
        if (!ok) {
            Text("參數無效：漲跌門檻需大於 0 且不超過 50，緩衝需介於 0 到 90。", color = MaterialTheme.colorScheme.error)
        } else {
            val window = remember(bars) {
                val cutoff = bars.last().epochDay - GRID_LOOKBACK_DAYS
                bars.filter { it.epochDay >= cutoff }
            }
            val baseBar = remember(window) { window.maxByOrNull { it.high } }
            if (baseBar == null || window.size < 30) {
                Text("資料不足：近 3 年至少需要 30 個交易日。")
            } else {
                val base = baseBar.high
                val step = base * th!! / 100.0
                val close = remember(window) { window.map { it.close } }
                val buffer = step * bufPct!! / 100.0
                val crosses = remember(close, step, buffer) { GridLevels.crossings(close, step, buffer) }
                val n = close.size
                val ups = crosses.filter { it.up }
                val downs = crosses.filter { !it.up }
                val k = remember(close, step, buffer) { GridLevels.confirmedCell(close, step, buffer) }
                val upTrig = (k + 1) * step + buffer
                val downTrig = k * step - buffer
                Text(
                    "基準價：近 3 年最高價 ${f2(base)}（${DateUtil.format(baseBar.epochDay)}）\n" +
                        "格寬：${f2(base)} × ${thText}% ＝ ${f2(step)}（格線 = ${f2(step)} 的整數倍）\n" +
                        "緩衝：格寬的 ${bufText}% ＝ ${f2(buffer)}（價格要越過格線再多走這一段才算訊號）\n" +
                        "分析範圍：${DateUtil.format(window.first().epochDay)} ～ ${DateUtil.format(window.last().epochDay)}（$n 個交易日）\n" +
                        "上漲穿越（紅點）${ups.size} 次、共 ${ups.sumOf { it.levels }} 格；" +
                        "下跌穿越（綠點）${downs.size} 次、共 ${downs.sumOf { it.levels }} 格",
                    style = MaterialTheme.typography.bodyMedium
                )
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("目前位置與明日觸發價", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "目前確認的格：第 $k 格（${f2(k * step)} ～ ${f2((k + 1) * step)}）；最新收盤 ${f2(close.last())}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text("• 明日收盤 ≥ ${f2(upTrig)}（上一條格線 ${f2((k + 1) * step)} + 緩衝）→ 上漲穿越（紅點）", style = MaterialTheme.typography.bodyMedium)
                        Text("• 明日收盤 < ${f2(downTrig)}（下一條格線 ${f2(k * step)} − 緩衝）→ 下跌穿越（綠點）", style = MaterialTheme.typography.bodyMedium)
                        Text("• 介於兩者之間：仍視為同一格，沒有訊號。", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                val lo = close.minOrNull() ?: 0.0
                val hi = close.maxOrNull() ?: 0.0
                val lines = remember(lo, hi, step) { GridLevels.lines(lo, hi, step) }
                val gridColor = Color(0x66757575)
                val series = ArrayList<ChartSeries>()
                series.add(ChartSeries("收盤價", cBlue, close, 1.4f))
                if (lines.size <= GRID_MAX_LINES) {
                    lines.forEachIndexed { i, lv ->
                        series.add(ChartSeries("格線", gridColor, List(n) { lv }, 0.8f, inLegend = i == 0))
                    }
                }
                series.add(ChartSeries("上漲穿越", cRed, GridLevels.points(close, crosses, true), dots = true, dotRadiusDp = 4.5f))
                series.add(ChartSeries("下跌穿越", cGreen, GridLevels.points(close, crosses, false), dots = true, dotRadiusDp = 4.5f))
                ZoomableLineChart(
                    labels = window.map { DateUtil.format(it.epochDay) },
                    series = series,
                    initialVisible = minOf(n, 250)
                )
                if (lines.size > GRID_MAX_LINES) {
                    Text("格線共 ${lines.size} 條，過密不繪製格線（紅綠點仍會標示）；調高漲跌門檻可顯示格線。", style = MaterialTheme.typography.bodySmall)
                }
                if (crosses.isNotEmpty()) {
                    Text("最近的穿越紀錄", style = MaterialTheme.typography.labelLarge)
                    crosses.takeLast(8).reversed().forEach { c ->
                        Text(
                            "${DateUtil.format(window[c.index].epochDay)}　${if (c.up) "🔴 上漲" else "🟢 下跌"}　" +
                                "${c.levels} 格　格線 ${f2(c.levelPrice)}　收盤 ${f2(close[c.index])}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 13. 滾動分析

@Composable
private fun RollingSection(bars: List<Bar>) {
    SectionCard("13. 滾動分析（3 個月區間振幅）") {
        Text(
            "每個月都往前看 3 個月（含當月）找最高點與最低點，振幅 ＝ (最高 − 最低) ÷ 最低；" +
                "曲線為每月滾動的區間振幅。紅綠判定看區間內高、低點出現的月份：先低後高＝紅（上漲）、先高後低＝綠（下跌）；" +
                "高低點在同一個月時，比較第 3 個月高點與第 1 個月高點，≥ 紅、< 綠。最新一個月若尚未結束，以目前價格計算。",
            style = MaterialTheme.typography.bodySmall
        )
        val points = remember(bars) { RollingRange.analyze(RollingRange.months(bars)) }
        if (points.size < 4) {
            Text("資料不足：至少需要約 6 個月的日線資料。")
        } else {
            val amp = points.map { it.ampPct }
            val rView = rememberChartViewState(points.size, minOf(points.size, 36))
            ZoomableLineChart(
                labels = points.map { it.label },
                state = rView,
                series = listOf(
                    ChartSeries("區間振幅 %", cBlue, amp, 1.6f),
                    ChartSeries("紅（上漲）", cRed, points.map { if (it.up) it.ampPct else Double.NaN }, dots = true, dotRadiusDp = 4.5f),
                    ChartSeries("綠（下跌）", cGreen, points.map { if (!it.up) it.ampPct else Double.NaN }, dots = true, dotRadiusDp = 4.5f)
                ),
                initialVisible = minOf(points.size, 36),
                crosshair = true
            )
            Text("對應的 3 個月區間股價高點與低點（月份與上圖對齊，縮放同步）", style = MaterialTheme.typography.labelLarge)
            ZoomableLineChart(
                labels = points.map { it.label },
                state = rView,
                series = listOf(
                    ChartSeries("區間最高價", cRed, points.map { it.high3 }, 1.6f),
                    ChartSeries("區間最低價", cGreen, points.map { it.low3 }, 1.6f),
                    ChartSeries("月收盤", cGray, points.map { it.close }, 1.2f),
                    ChartSeries("紅（上漲）", cRed, points.map { if (it.up) it.close else Double.NaN }, dots = true, dotRadiusDp = 4.5f),
                    ChartSeries("綠（下跌）", cGreen, points.map { if (!it.up) it.close else Double.NaN }, dots = true, dotRadiusDp = 4.5f)
                ),
                band = points.map { it.high3 } to points.map { it.low3 },
                bandName = "3 個月區間",
                initialVisible = minOf(points.size, 36),
                crosshair = true
            )
            Text("對應的 3 個月區間股價高點與低點（月份與上圖對齊，縮放同步）", style = MaterialTheme.typography.labelLarge)
            ZoomableLineChart(
                labels = points.map { it.label },
                state = rView,
                series = listOf(
                    ChartSeries("區間最高價", cRed, points.map { it.high3 }, 1.6f),
                    ChartSeries("區間最低價", cGreen, points.map { it.low3 }, 1.6f),
                    ChartSeries("月收盤", cGray, points.map { it.close }, 1.2f)
                ),
                band = points.map { it.high3 } to points.map { it.low3 },
                bandName = "3 個月區間",
                initialVisible = minOf(points.size, 36)
            )
            Text("近 6 個月", style = MaterialTheme.typography.labelLarge)
            points.takeLast(6).reversed().forEach { p ->
                Text(
                    "${p.label}　振幅 ${f2(p.ampPct)}%（${f2(p.low3)} ～ ${f2(p.high3)}）　" +
                        (if (p.up) "🔴 上漲　" else "🟢 下跌　") + p.reason,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            val last = points.last()
            val med = RollingRange.median(amp)
            val stats = RollingRange.stats(points)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("下個月的紅綠燈", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "目前：本月收盤 ${f2(last.close)}，3 個月區間 ${f2(last.low3)} ～ ${f2(last.high3)}，" +
                            "收盤位於區間 ${f2(last.position * 100)}% 的位置（${if (last.position >= 0.5) "上半" else "下半"}）；" +
                            "振幅 ${f2(last.ampPct)}%（歷史中位數 ${f2(med)}，${if (last.ampPct >= med) "偏大" else "偏小"}）。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    val nx = remember(bars) { RollingRange.next(RollingRange.months(bars)) }
                    if (nx != null) {
                        Text("下個月的視窗＝最近兩個月＋下個月；已知區間最高 ${f2(nx.knownHigh)}、最低 ${f2(nx.knownLow)}。", style = MaterialTheme.typography.bodyMedium)
                        Text("🔴 紅燈：下個月最高價 > ${f2(nx.knownHigh)}（創區間新高，高點落在最晚的月份）。", style = MaterialTheme.typography.bodyMedium)
                        Text("🟢 綠燈：下個月最高價 ≤ ${f2(nx.knownHigh)} 且最低價 < ${f2(nx.knownLow)}（創區間新低，低點落在最晚的月份）。", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "⚪ 都沒突破（最高價 ≤ ${f2(nx.knownHigh)}、最低價 ≥ ${f2(nx.knownLow)}）：" + when (nx.innerRed) {
                                true -> "${nx.innerNote} → 🔴 紅燈"
                                false -> "${nx.innerNote} → 🟢 綠燈"
                                null -> "${nx.innerNote.substringBefore('，')}，下個月最高價 ≥ ${f2(nx.thresholdHigh)} → 🔴 紅燈，否則 🟢 綠燈"
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text("歷史上，某月處於以下狀態時，下個月判定為紅（上漲）的比例：", style = MaterialTheme.typography.bodyMedium)
                    stats.forEach { st ->
                        val now = when (st.name) {
                            "收盤位於區間上半" -> last.position >= 0.5
                            "收盤位於區間下半" -> last.position < 0.5
                            "振幅偏大（≥ 中位數）" -> last.ampPct >= med
                            else -> last.ampPct < med
                        }
                        Text(
                            (if (now) "▶ " else "• ") + "${st.name}：" +
                                if (st.total == 0) "無樣本" else "${st.ups}／${st.total} 次（${f2(st.upRate)}%）",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (now) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                    Text("▶ 為目前所處的狀態。統計為過去資料的次數比例，不代表未來。", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 7. Prophet

private sealed interface ProphetState {
    object Running : ProphetState
    class Failed(val message: String) : ProphetState
    class Done(val result: ProphetResult, val trainDays: Int) : ProphetState
}

/** 訓練資料取最近約 5 年（1260 個交易日）的日線收盤價。 */
private const val PROPHET_TRAIN_BARS = 1260

/** 使用者可調的 Prophet 參數（預設值＝Prophet 內建）。yearly：0 自動、1 開、2 關。 */
private data class ProphetCfg(
    val periods: Int = 90,
    val cps: Double = 0.05,
    val sps: Double = 10.0,
    val nCp: Int = 25,
    val cpRange: Double = 0.8,
    val interval: Double = 0.8,
    val yearly: Int = 0,
    val weekly: Boolean = true
)

/** 把輸入文字轉成合法範圍內的 Prophet 參數（空白或無效時用預設值）。 */
private fun prophetCfgOf(
    periodsT: String, cpsT: String, spsT: String, nCpT: String,
    rangeT: String, intervalT: String, yearly: Int, weekly: Boolean
): ProphetCfg {
    val d = ProphetCfg()
    return ProphetCfg(
        periods = (periodsT.toIntOrNull() ?: d.periods).coerceIn(1, 365),
        cps = (cpsT.toDoubleOrNull() ?: d.cps).coerceIn(0.001, 5.0),
        sps = (spsT.toDoubleOrNull() ?: d.sps).coerceIn(0.01, 100.0),
        nCp = (nCpT.toIntOrNull() ?: d.nCp).coerceIn(0, 100),
        cpRange = (rangeT.toDoubleOrNull() ?: d.cpRange).coerceIn(0.1, 1.0),
        interval = (intervalT.toDoubleOrNull() ?: d.interval).coerceIn(0.5, 0.99),
        yearly = yearly,
        weekly = weekly
    )
}

private fun fmtNum(d: Double): String =
    if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()

@Composable
private fun ProphetSection(bars: List<Bar>) {
    var state by remember(bars) { mutableStateOf<ProphetState>(ProphetState.Running) }
    val ctx = LocalContext.current
    var periodsT by remember { mutableStateOf(StockParams.get(ctx, "prophet.periods", "90")) }
    var cpsT by remember { mutableStateOf(StockParams.get(ctx, "prophet.cps", "0.05")) }
    var spsT by remember { mutableStateOf(StockParams.get(ctx, "prophet.sps", "10")) }
    var nCpT by remember { mutableStateOf(StockParams.get(ctx, "prophet.ncp", "25")) }
    var rangeT by remember { mutableStateOf(StockParams.get(ctx, "prophet.range", "0.8")) }
    var intervalT by remember { mutableStateOf(StockParams.get(ctx, "prophet.interval", "0.8")) }
    var yearlyMode by remember { mutableIntStateOf((StockParams.get(ctx, "prophet.yearly", "0").toIntOrNull() ?: 0).coerceIn(0, 2)) }
    var weekly by remember { mutableStateOf(StockParams.get(ctx, "prophet.weekly", "true") == "true") }
    var cfg by remember { mutableStateOf(prophetCfgOf(periodsT, cpsT, spsT, nCpT, rangeT, intervalT, yearlyMode, weekly)) }

    LaunchedEffect(bars, cfg) {
        state = ProphetState.Running
        state = try {
            val recent = bars.takeLast(PROPHET_TRAIN_BARS)
            // 年季節性「自動」＝資料跨度 ≥ 2 年才啟用（與 Prophet 的 "auto" 相同）
            val spanDays = recent.last().epochDay - recent.first().epochDay
            val yearly = when (cfg.yearly) { 1 -> true; 2 -> false; else -> spanDays >= 730 }
            val params = ProphetParams(
                periods = cfg.periods,
                changepointPriorScale = cfg.cps,
                seasonalityPriorScale = cfg.sps,
                nChangepoints = cfg.nCp,
                changepointRange = cfg.cpRange,
                intervalWidth = cfg.interval,
                yearlySeasonality = yearly,
                weeklySeasonality = cfg.weekly
            )
            val res = withContext(Dispatchers.Default) {
                Prophet.fit(recent.map { it.epochDay }, recent.map { it.close }, params)
            }
            ProphetState.Done(res, recent.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ProphetState.Failed(e.message ?: "預測失敗")
        }
    }

    SectionCard("7. Prophet 預測") {
        Text(
            "以近約 5 年日線收盤價訓練，預測未來的交易日（不含週六日）。下列參數預設為 Facebook Prophet 內建值，可自行調整後按「套用」重新計算。",
            style = MaterialTheme.typography.bodySmall
        )
        Collapsible(title = "預測參數設定", key = "prophet_params", level = 1, initiallyExpanded = true) {
            NumField("預測天數（日曆天，預設 90，範圍 1–365）", periodsT) { periodsT = it.filter(Char::isDigit) }
            NumField("趨勢彈性 changepoint_prior_scale（預設 0.05，範圍 0.001–5）", cpsT) { cpsT = it }
            NumField("季節性強度 seasonality_prior_scale（預設 10，範圍 0.01–100）", spsT) { spsT = it }
            NumField("轉折點數量 n_changepoints（預設 25，範圍 0–100）", nCpT) { nCpT = it.filter(Char::isDigit) }
            NumField("轉折點範圍 changepoint_range（預設 0.8，範圍 0.1–1）", rangeT) { rangeT = it }
            NumField("信賴區間 interval_width（預設 0.8，範圍 0.5–0.99）", intervalT) { intervalT = it }
            Text("年季節性（預設：自動）", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("自動", "開啟", "關閉").forEachIndexed { i, label ->
                    FilterChip(selected = yearlyMode == i, onClick = { yearlyMode = i }, label = { Text(label) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("週季節性（預設：開啟）", Modifier.weight(1f))
                Switch(checked = weekly, onCheckedChange = { weekly = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val c = prophetCfgOf(periodsT, cpsT, spsT, nCpT, rangeT, intervalT, yearlyMode, weekly)
                        periodsT = c.periods.toString(); cpsT = fmtNum(c.cps); spsT = fmtNum(c.sps)
                        nCpT = c.nCp.toString(); rangeT = fmtNum(c.cpRange); intervalT = fmtNum(c.interval)
                        cfg = c
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("套用並重新計算") }
                OutlinedButton(
                    onClick = {
                        val d = ProphetCfg()
                        periodsT = "90"; cpsT = "0.05"; spsT = "10"; nCpT = "25"; rangeT = "0.8"; intervalT = "0.8"
                        yearlyMode = 0; weekly = true
                        cfg = d
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("恢復預設") }
            }
            SaveParamsButton {
                val c = prophetCfgOf(periodsT, cpsT, spsT, nCpT, rangeT, intervalT, yearlyMode, weekly)
                mapOf(
                    "prophet.periods" to c.periods.toString(), "prophet.cps" to fmtNum(c.cps),
                    "prophet.sps" to fmtNum(c.sps), "prophet.ncp" to c.nCp.toString(),
                    "prophet.range" to fmtNum(c.cpRange), "prophet.interval" to fmtNum(c.interval),
                    "prophet.yearly" to yearlyMode.toString(), "prophet.weekly" to weekly.toString()
                )
            }
        }
        when (val s = state) {
            is ProphetState.Running -> Text("計算中…")
            is ProphetState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
            is ProphetState.Done -> ProphetChart(s.result, s.trainDays)
        }
    }
}

@Composable
private fun ProphetChart(r: ProphetResult, trainDays: Int) {
    val nh = r.histDays.size
    val nf = r.futureDays.size
    val labels = remember(r) { (r.histDays + r.futureDays).map { DateUtil.format(it) } }
    val nan = Double.NaN
    val actual = remember(r) { r.histActual + List(nf) { nan } }
    val fit = remember(r) { r.histFit + r.yhat }
    val bandLow = remember(r) { r.histLower + r.lower }
    val bandUp = remember(r) { r.histUpper + r.upper }
    val end = nf - 1
    Text(
        "訓練資料 $trainDays 個交易日；預測至 ${DateUtil.format(r.futureDays[end])}（$nf 個交易日）：" +
            "${f2(r.yhat[end])}（區間 ${f2(r.lower[end])} ～ ${f2(r.upper[end])}）",
        style = MaterialTheme.typography.bodyMedium
    )
    ZoomableLineChart(
        labels = labels,
        series = listOf(
            ChartSeries("實際收盤", MaterialTheme.colorScheme.onSurface, actual, dots = true),
            ChartSeries("預測 yhat", cProphet, fit, 1.6f)
        ),
        band = bandUp to bandLow,
        bandName = "信賴區間",
        bandColor = cProphet,
        chartHeight = 300.dp,
        initialVisible = nh + nf // 與 Prophet 官方圖相同：預設顯示整段歷史與預測
    )
}
