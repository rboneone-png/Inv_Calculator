package com.example.invcalc.stock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import com.example.invcalc.team.Candle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 圖表目前顯示的範圍。多張圖共用同一個實例即可同步縮放與平移。 */
class ChartViewState(val n: Int, initialVisible: Int) {
    private val initial = min(n, initialVisible)
    var start by mutableFloatStateOf((n - initial).toFloat())
    var count by mutableFloatStateOf(initial.toFloat())
    var cursor by androidx.compose.runtime.mutableStateOf<Int?>(null) // 移動軸線所在的資料點（共用此狀態的圖會同步）

    fun reset() {
        cursor = null
        count = initial.toFloat()
        start = (n - initial).toFloat()
    }
}

@Composable
fun rememberChartViewState(n: Int, initialVisible: Int = 150): ChartViewState =
    remember(n, initialVisible) { ChartViewState(n, initialVisible) }

class ChartSeries(
    val name: String,
    val color: Color,
    val values: List<Double>, // 可含 NaN（該點不繪製）
    val strokeDp: Float = 1.6f,
    val dots: Boolean = false, // true 時以圓點繪製（散佈圖）
    val dotRadiusDp: Float = 1.8f, // 圓點半徑
    val bars: Boolean = false, // true 時以柱狀繪製（從 0 軸起算，如 MACD 柱狀體、營收）
    val negColor: Color? = null, // 柱狀圖負值的顏色
    val inLegend: Boolean = true // false 時不列入圖例（例如大量格線）
)

/**
 * 可手勢縮放的折線圖：雙指縮放（X 軸）、放大後單指左右拖曳平移、雙擊還原。
 * 只有在雙指或放大後的水平拖曳時才消耗手勢，其餘交給外層捲動／分頁滑動。
 */
@Composable
fun ZoomableLineChart(
    labels: List<String>,
    series: List<ChartSeries>,
    modifier: Modifier = Modifier,
    band: Pair<List<Double>, List<Double>>? = null,
    bandName: String = "",
    bandColor: Color = Color(0xFF90A4AE),
    chartHeight: Dp = 260.dp,
    initialVisible: Int = 150,
    state: ChartViewState? = null,
    showHint: Boolean = true,
    candles: List<Candle>? = null, // K 線（與 labels 等長）；紅漲綠跌
    crosshair: Boolean = false // true：點一下或長按拖曳，顯示移動軸線與數值
) {
    if (labels.size < 2) {
        Text("資料不足，無法繪圖", style = MaterialTheme.typography.bodyMedium, modifier = modifier)
    } else {
        ChartBody(labels, series, modifier, band, bandName, bandColor, chartHeight, initialVisible, state, showHint, candles, crosshair)
    }
}

@Composable
private fun ChartBody(
    labels: List<String>,
    series: List<ChartSeries>,
    modifier: Modifier,
    band: Pair<List<Double>, List<Double>>?,
    bandName: String,
    bandColor: Color,
    chartHeight: Dp,
    initialVisible: Int,
    state: ChartViewState?,
    showHint: Boolean,
    candles: List<Candle>?,
    crosshair: Boolean
) {
    val n = labels.size
    val own = remember(n, initialVisible) { ChartViewState(n, initialVisible) }
    val vs = if (state != null && state.n == n) state else own
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val paint = remember { android.graphics.Paint().apply { isAntiAlias = true } }
    val surfaceColor = MaterialTheme.colorScheme.surface
    val density = androidx.compose.ui.platform.LocalDensity.current
    val dragFlag = remember { BooleanArray(1) }
    fun pickIndex(x: Float, widthPx: Int) {
        with(density) {
            val lp = 54.dp.toPx()
            val pw = (widthPx - lp - 8.dp.toPx()).coerceAtLeast(1f)
            vs.cursor = (((x - lp) / pw) * vs.count + vs.start - 0.5f).roundToInt().coerceIn(0, n - 1)
        }
    }

    Column(modifier) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .pointerInput(n) {
                    detectTapGestures(
                        onDoubleTap = { vs.reset() },
                        onTap = if (crosshair) { pos -> pickIndex(pos.x, size.width) } else null
                    )
                }
                .pointerInput(n, crosshair) {
                    if (crosshair) detectDragGesturesAfterLongPress(
                        onDragStart = { pos -> dragFlag[0] = true; pickIndex(pos.x, size.width) },
                        onDrag = { change, _ -> change.consume(); pickIndex(change.position.x, size.width) },
                        onDragEnd = { dragFlag[0] = false },
                        onDragCancel = { dragFlag[0] = false }
                    )
                }
                .pointerInput(n) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val multi = event.changes.count { it.pressed } >= 2
                            val zoomed = vs.count < n - 0.5f
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            if (!dragFlag[0] && (multi || (zoomed && abs(pan.x) > abs(pan.y)))) {
                                if (multi && zoom != 1f) {
                                    val minCount = min(10, max(2, n / 2)).toFloat() // 資料點少（如年度營收）也能放大到 2 點
                                    val newCount = (vs.count / zoom).coerceIn(minCount, n.toFloat())
                                    val cx = (event.calculateCentroid().x / w).coerceIn(0f, 1f)
                                    vs.start += (vs.count - newCount) * cx
                                    vs.count = newCount
                                }
                                vs.start -= pan.x / w * vs.count
                                vs.start = vs.start.coerceIn(0f, max(0f, n - vs.count))
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
        ) {
            val leftPad = 54.dp.toPx()
            val rightPad = 8.dp.toPx()
            val topPad = 8.dp.toPx()
            val bottomPad = 22.dp.toPx()
            val plotW = size.width - leftPad - rightPad
            val plotH = size.height - topPad - bottomPad
            val s = vs.start
            val c = vs.count
            val i0 = floor(s).toInt().coerceIn(0, n - 1)
            val i1 = ceil(s + c - 1f).toInt().coerceIn(i0, n - 1)

            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            fun scan(vals: List<Double>) {
                for (i in i0..i1) {
                    val v = vals[i]
                    if (v.isFinite()) {
                        if (v < lo) lo = v
                        if (v > hi) hi = v
                    }
                }
            }
            series.forEach { scan(it.values) }
            band?.let { scan(it.first); scan(it.second) }
            candles?.let { cs ->
                for (ci in i0..i1) {
                    val cd = cs[ci]
                    if (cd.high.isFinite() && cd.high > hi) hi = cd.high
                    if (cd.low.isFinite() && cd.low < lo) lo = cd.low
                }
            }
            if (series.any { it.bars } && lo.isFinite() && hi.isFinite()) {
                if (lo > 0.0) lo = 0.0
                if (hi < 0.0) hi = 0.0
            }
            if (!lo.isFinite() || !hi.isFinite()) return@Canvas
            if (hi - lo < 1e-9) { lo -= 1.0; hi += 1.0 }
            val padV = (hi - lo) * 0.06
            lo -= padV
            hi += padV

            // 每個資料點置中於自己的格子，柱狀圖與 K 線在兩端不會被裁切；所有圖表共用同一公式，同步縮放時日期仍對齊
            fun xOf(i: Int) = leftPad + (i - s + 0.5f) / max(c, 1f) * plotW
            fun yOf(v: Double) = (topPad + (hi - v) / (hi - lo) * plotH).toFloat()

            paint.textSize = 10.dp.toPx()
            paint.color = textColor.toArgb()
            val nc = drawContext.canvas.nativeCanvas

            // 水平格線與 Y 軸標籤
            for (k in 0..4) {
                val v = lo + (hi - lo) * k / 4
                val y = yOf(v)
                drawLine(gridColor, Offset(leftPad, y), Offset(leftPad + plotW, y), strokeWidth = 1f)
                paint.textAlign = android.graphics.Paint.Align.RIGHT
                nc.drawText(fmtAxis(v), leftPad - 4.dp.toPx(), y + 3.5.dp.toPx(), paint)
            }
            // X 軸標籤與垂直格線
            paint.textAlign = android.graphics.Paint.Align.CENTER
            for (k in 0..3) {
                val idx = (s + c * k / 3 - 0.5f).roundToInt().coerceIn(0, n - 1)
                val gx = leftPad + plotW * k / 3
                drawLine(gridColor, Offset(gx, topPad), Offset(gx, topPad + plotH), strokeWidth = 1f)
                val x = gx.coerceIn(leftPad + 24.dp.toPx(), leftPad + plotW - 24.dp.toPx())
                nc.drawText(labels[idx], x, size.height - 6.dp.toPx(), paint)
            }
            // 零軸
            if (lo < 0 && hi > 0) {
                drawLine(textColor.copy(alpha = 0.6f), Offset(leftPad, yOf(0.0)), Offset(leftPad + plotW, yOf(0.0)), strokeWidth = 1.5f)
            }

            val step = max(1, (i1 - i0 + 1) / max(plotW.toInt(), 1))
            clipRect(leftPad, topPad, leftPad + plotW, topPad + plotH) {
                // K 線：紅漲綠跌
                candles?.let { cs ->
                    val cw = (plotW / max(c, 1f) * 0.7f).coerceIn(1.dp.toPx(), 12.dp.toPx())
                    var ci = i0
                    while (true) {
                        val cd = cs[ci]
                        if (cd.high.isFinite() && cd.low.isFinite()) {
                            val col = if (cd.close >= cd.open) candleUp else candleDown
                            val x = xOf(ci)
                            drawLine(col, Offset(x, yOf(cd.high)), Offset(x, yOf(cd.low)), strokeWidth = 1.dp.toPx())
                            val yo = yOf(cd.open)
                            val yc = yOf(cd.close)
                            drawRect(col, Offset(x - cw / 2, min(yo, yc)), Size(cw, max(abs(yo - yc), 1f)))
                        }
                        if (ci >= i1) break
                        ci = min(ci + step, i1)
                    }
                }
                // 區間帶
                band?.let { (up, low) ->
                    val idxs = ArrayList<Int>()
                    var i = i0
                    while (true) {
                        if (up[i].isFinite() && low[i].isFinite()) idxs.add(i)
                        if (i >= i1) break
                        i = min(i + step, i1)
                    }
                    if (idxs.size >= 2) {
                        val p = Path()
                        idxs.forEachIndexed { k, id ->
                            if (k == 0) p.moveTo(xOf(id), yOf(up[id])) else p.lineTo(xOf(id), yOf(up[id]))
                        }
                        for (k in idxs.indices.reversed()) p.lineTo(xOf(idxs[k]), yOf(low[idxs[k]]))
                        p.close()
                        drawPath(p, bandColor.copy(alpha = 0.25f))
                    }
                }
                // 折線／圓點
                series.forEach { sr ->
                    if (sr.bars) {
                        val bw = (plotW / max(c, 1f) * 0.6f).coerceIn(1f, 14.dp.toPx())
                        val y0 = yOf(0.0)
                        var bi = i0
                        while (true) {
                            val v = sr.values[bi]
                            if (v.isFinite()) {
                                val y = yOf(v)
                                val col = if (v >= 0) sr.color else (sr.negColor ?: sr.color)
                                drawRect(col, Offset(xOf(bi) - bw / 2, min(y, y0)), Size(bw, max(abs(y - y0), 1f)))
                            }
                            if (bi >= i1) break
                            bi = min(bi + step, i1)
                        }
                        return@forEach
                    }
                    if (sr.dots) {
                        val r = sr.dotRadiusDp.dp.toPx()
                        var di = i0
                        while (true) {
                            val v = sr.values[di]
                            if (v.isFinite()) drawCircle(sr.color, r, Offset(xOf(di), yOf(v)))
                            if (di >= i1) break
                            di = min(di + step, i1)
                        }
                        return@forEach
                    }
                    val path = Path()
                    var pen = false
                    var i = i0
                    while (true) {
                        val v = sr.values[i]
                        if (v.isFinite()) {
                            if (!pen) { path.moveTo(xOf(i), yOf(v)); pen = true } else path.lineTo(xOf(i), yOf(v))
                        } else pen = false
                        if (i >= i1) break
                        i = min(i + step, i1)
                    }
                    drawPath(
                        path, sr.color,
                        style = Stroke(width = sr.strokeDp.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }

            // 移動軸線與數值
            if (crosshair) vs.cursor?.let { ci0 ->
                val ci = ci0.coerceIn(0, n - 1)
                if (ci in i0..i1) {
                    val cx = xOf(ci)
                    drawLine(textColor, Offset(cx, topPad), Offset(cx, topPad + plotH), strokeWidth = 1.5f)
                    val rows = ArrayList<Triple<String, Color?, Pair<Double, Boolean>?>>()
                    rows.add(Triple(labels[ci], null, null))
                    series.forEach { sr ->
                        if (sr.inLegend && !sr.bars) {
                            val v = sr.values[ci]
                            if (v.isFinite()) {
                                rows.add(Triple("${sr.name}：" + String.format(Locale.US, "%,.2f", v), sr.color, v to true))
                                clipRect(leftPad, topPad, leftPad + plotW, topPad + plotH) {
                                    drawCircle(sr.color, 4.dp.toPx(), Offset(cx, yOf(v)))
                                }
                            }
                        } else if (sr.inLegend && sr.bars) {
                            val v = sr.values[ci]
                            if (v.isFinite()) rows.add(Triple("${sr.name}：" + String.format(Locale.US, "%,.2f", v), sr.color, null))
                        }
                    }
                    paint.textSize = 11.dp.toPx()
                    paint.textAlign = android.graphics.Paint.Align.LEFT
                    val lineH = 15.dp.toPx()
                    val padB = 6.dp.toPx()
                    val boxW = rows.maxOf { paint.measureText(it.first) } + padB * 2
                    val boxH = lineH * rows.size + padB
                    val bx = if (cx > leftPad + plotW / 2) cx - 8.dp.toPx() - boxW else cx + 8.dp.toPx()
                    val by = topPad + 4.dp.toPx()
                    drawRect(surfaceColor.copy(alpha = 0.92f), Offset(bx, by), Size(boxW, boxH))
                    drawRect(gridColor, Offset(bx, by), Size(boxW, boxH), style = Stroke(width = 1f))
                    rows.forEachIndexed { k, r ->
                        paint.color = (r.second ?: textColor).toArgb()
                        nc.drawText(r.first, bx + padB, by + lineH * (k + 1) - 2.dp.toPx(), paint)
                    }
                    paint.color = textColor.toArgb()
                }
            }
        }
        // 圖例
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            series.filter { it.inLegend }.forEach {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(width = 14.dp, height = 3.dp).background(it.color))
                    Spacer(Modifier.width(4.dp))
                    Text(it.name, style = MaterialTheme.typography.labelSmall)
                }
            }
            if (band != null && bandName.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(width = 14.dp, height = 8.dp).background(bandColor.copy(alpha = 0.4f)))
                    Spacer(Modifier.width(4.dp))
                    Text(bandName, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (showHint) {
            Text(
                (if (candles != null) "紅漲綠跌；雙指縮放、放大後左右拖曳、雙擊還原" else "雙指縮放、放大後左右拖曳、雙擊還原") +
                    (if (crosshair) "；點一下或長按拖曳可移動軸線看數值" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = textColor
            )
        }
    }
}

private val candleUp = Color(0xFFE53935)
private val candleDown = Color(0xFF2E7D32)

private fun fmtAxis(v: Double): String = when {
    abs(v) >= 1000 -> String.format(Locale.US, "%.0f", v)
    abs(v) >= 10 -> String.format(Locale.US, "%.1f", v)
    else -> String.format(Locale.US, "%.2f", v)
}
