package cn.shipan.app

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.*

private data class Quote(
    val date: LocalDate,
    val bar: Bar?,
    val kcal: Double?,
    val ma7: Average? = null,
    val ma30: Average? = null,
    val slot: Int? = null,
    val held: Double? = null
)

private fun LocalDate.bucket(period: Int) = when (period) {
    2 -> minusDays(dayOfWeek.value - 1L)
    3 -> withDayOfMonth(1)
    else -> this
}

private fun intraday(day: Day, metric: Int, status: StatusHistory?): List<Quote> = reportFor(day, metric, status).points.map { point ->
    val meal = day.meals.first { it.slot == point.slot }
    val kcal = meal.foods.map { it.values[0] }.takeIf { null !in it }?.filterNotNull()?.sum()
    val value = point.score
    Quote(day.date, Bar(day.date, value, value, value, value), kcal, slot = point.slot)
}

// Keep a slot for every calendar period, including days without an entry.
private fun history(days: List<Day>, period: Int, metric: Int): List<Quote> {
    if (days.isEmpty()) return emptyList()
    val status = if (metric == STATUS) statusHistory(days) else null
    val reports = days.associate { it.date to reportFor(it, metric, status) }
    val closes = days.filter { it.closed && reports[it.date]?.bar != null }
    if (period == 1) {
        val start = days.first().date
        val dates = (0L..ChronoUnit.DAYS.between(start, days.last().date)).map { start.plusDays(it) }
        val settled = closes.associate { it.date to reports.getValue(it.date).bar!!.close }
        val samples = dates.map { settled[it] }
        val ma7 = movingAverage(samples, 7)
        val ma30 = movingAverage(samples, 30)
        val held = carryForward(samples)
        return dates.mapIndexed { i, date ->
            val r = reports[date]
            Quote(date, r?.bar, r?.totals?.firstOrNull(), ma7[i], ma30[i],
                held = if (r?.bar == null) held[i] else null)
        }
    }
    val grouped = aggregate(days, period == 3, metric).associateBy { it.date.bucket(period) }
    val totals = closes.groupBy { it.date.bucket(period) }
    val start = days.first().date.bucket(period)
    val end = days.last().date.bucket(period)
    var last: Double? = null
    return generateSequence(start) { if (period == 3) it.plusMonths(1) else it.plusWeeks(1) }
        .takeWhile { it <= end }.map { key ->
            val bar = grouped[key]
            val kcal = totals[key]?.map { reports.getValue(it.date).totals[0] }
                ?.takeIf { null !in it }?.filterNotNull()?.sum()
            if (bar != null) last = bar.close
            Quote(bar?.date ?: key, bar, kcal, held = if (bar == null) last else null)
        }.toList()
}

private class TouchActions(
    val select: (Float) -> Unit,
    val move: (Float, Float, Float) -> Unit,
    val swipe: (Int) -> Unit
)

private val priceGutter = 30.dp

// A stationary press starts inspection. Horizontal drags scroll, leaving vertical
// motion unconsumed for the dashboard's own scroll container.
private fun Modifier.chartTouch(period: Int, actions: State<TouchActions>) = pointerInput(period) {
    awaitEachGesture {
        val initial = awaitFirstDown(requireUnconsumed = false)
        val left = priceGutter.toPx()
        val width = (size.width - left).coerceAtLeast(1f)
        fun fraction(x: Float) = ((x - left) / width).coerceIn(0f, 1f)
        val slop = viewConfiguration.touchSlop
        var inspecting = false
        var panning = false
        var distance = 0f
        val deadline = initial.uptimeMillis + viewConfiguration.longPressTimeoutMillis
        var remaining = viewConfiguration.longPressTimeoutMillis
        while (true) {
            val event = if (panning || inspecting) awaitPointerEvent()
                else withTimeoutOrNull(remaining.coerceAtLeast(1L)) { awaitPointerEvent() }
            if (event == null) {
                inspecting = true
                actions.value.select(fraction(initial.position.x))
                continue
            }
            val finger = event.changes.first()
            if (event.changes.any { it.isConsumed }) break
            if (event.changes.none { it.pressed }) {
                if (!panning && !inspecting) actions.value.select(fraction(finger.position.x))
                if (period == 0 && panning && abs(distance) > 32.dp.toPx()) {
                    actions.value.swipe(if (distance > 0) -1 else 1)
                }
                finger.consume()
                break
            }
            remaining = deadline - finger.uptimeMillis
            val delta = finger.position - initial.position
            val pinch = event.changes.count { it.pressed } > 1
            if (!panning && !inspecting && !pinch && abs(delta.y) > slop && abs(delta.y) > abs(delta.x)) break
            if (pinch || (!inspecting && abs(delta.x) > slop)) {
                panning = true
                inspecting = false
            }
            if (inspecting) actions.value.select(fraction(finger.position.x))
            if (panning) {
                val dx = event.calculatePan().x
                distance += dx
                val focus = fraction(event.calculateCentroid().x)
                if (period != 0) actions.value.move(dx / width, event.calculateZoom(), focus)
            }
            if (panning || inspecting) event.changes.forEach { it.consume() }
        }
    }
}

@Composable
fun MarketChart(days: List<Day>, day: Day, metric: Int, averageView: Boolean, setAverage: (Boolean) -> Unit, onSelect: (LocalDate) -> Unit) {
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val isStatus = metric == STATUS
    var period by rememberSaveable { mutableIntStateOf(1) }
    val meansOnly = period == 1 && averageView
    var show7 by rememberSaveable { mutableStateOf(true) }
    var show30 by rememberSaveable { mutableStateOf(true) }
    var slot by rememberSaveable(day.date) { mutableStateOf<Int?>(null) }
    var inspect by rememberSaveable(period) { mutableStateOf(false) }
    val earlierDay = day.takeIf { days.isNotEmpty() && it.date < days.first().date }
    val series = if (period == 0) remember(day, metric, days) { intraday(day, metric, if (isStatus) statusHistory(days) else null) }
        else remember(days, period, earlierDay, metric) {
            history(if (earlierDay == null) days else listOf(earlierDay) + days, period, metric)
        }
    val maximum = series.size.coerceAtLeast(1)
    val minimum = min(6, maximum)
    val widest = min(90, maximum)
    var span by rememberSaveable(period, maximum) { mutableFloatStateOf(min(20, maximum).toFloat()) }
    var back by rememberSaveable(period, maximum) { mutableFloatStateOf(0f) }
    val count = span.roundToInt().coerceIn(minimum, widest)
    val start = (maximum - count - back.roundToInt()).coerceIn(0, maximum - count)
    val window = series.subList(start, min(series.size, start + count))
    val selected = if (period == 0) series.indexOfFirst { it.slot == slot }.takeIf { it >= 0 }
        ?: series.lastIndex else series.indexOfFirst { it.date.bucket(period) == day.date.bucket(period) }
    LaunchedEffect(day.date, period, maximum) {
        if (selected >= 0 && selected !in start until start + count) {
            back = (maximum - selected - count / 2 - 1).coerceIn(0, maximum - count).toFloat()
        }
    }
    val cursor = (selected - start).takeIf { it in window.indices }
    val focus = cursor?.let { window[it] } ?: window.lastOrNull()
    val light = surfaceBg.luminance() > .4f
    val firstColor = if (light) Color(0xFFD88100) else Color(0xFFFFBD4C)
    val secondColor = if (light) Color(0xFF8C48CE) else Color(0xFFD19DFF)
    fun transform(dx: Float, zoom: Float, pivot: Float) {
        if (!dx.isFinite() || !zoom.isFinite() || !pivot.isFinite() || zoom <= 0f) return
        val next = (span / zoom).coerceIn(minimum.toFloat(), widest.toFloat())
        back = (back + dx * span + (span - next) * (1f - pivot)).coerceIn(0f, maximum - next)
        span = next
        inspect = false
    }
    fun go(date: LocalDate) {
        if (date != day.date) onSelect(date)
    }
    val actions = rememberUpdatedState(TouchActions(
        select = { at ->
            val quote = window.getOrNull((at * count).toInt().coerceIn(0, count - 1))
            if (quote != null) {
                inspect = true
                if (period == 0) slot = quote.slot
                else if (period == 1 || quote.bar != null) go(quote.date)
            }
        },
        move = ::transform,
        swipe = { direction ->
            val next = if (direction < 0) days.lastOrNull { it.date < day.date }
                       else days.firstOrNull { it.date > day.date }
            if (next != null) go(next.date)
        }
    ))
    val focusDay = days.firstOrNull { it.date == focus?.date } ?: day
    val title = indexTitle(metric)
    val controls: @Composable (Boolean, Boolean) -> Unit = { large, wide ->
        if (large && !wide) {
            Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Spacer(Modifier.weight(1f))
                Text((focus?.date ?: day.date).toString(), fontFamily = mono, fontSize = 15.sp, color = muted)
            }
        }
        Row(Modifier.fillMaxWidth().height(37.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (large && wide) Text(title, color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            listOf(0 to "分时", 1 to "日线", 2 to "周K", 3 to "月K").forEach { (index, name) ->
                val active = index == period
                Box(Modifier.weight(1f).fillMaxHeight().semantics { this.selected = active }
                    .clickable { period = index }, contentAlignment = Alignment.Center) {
                    Text(name, fontSize = 15.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) ink else lerp(ink, muted, .55f))
                    if (active) Box(Modifier.align(Alignment.BottomCenter).size(26.dp, 2.dp)
                        .background(Color(0xFFEB3138)))
                }
            }
            Row(Modifier.fillMaxHeight().clickable { fullscreen = !large }.padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val color = muted
                Canvas(Modifier.size(14.dp)) {
                    val d = size.width
                    for (i in 0..1) for (j in 0..1) {
                        val x = if (i == 0) .08f else .92f
                        val y = if (j == 0) .08f else .92f
                        val dx = if (i == 0) .29f else -.29f
                        val dy = if (j == 0) .29f else -.29f
                        val a = if (large) x + dx else x
                        val b = if (large) y + dy else y
                        drawLine(color, Offset(a * d, y * d), Offset(a * d, (y + dy) * d), 1.7.dp.toPx())
                        drawLine(color, Offset(x * d, b * d), Offset((x + dx) * d, b * d), 1.7.dp.toPx())
                    }
                }
                Spacer(Modifier.width(5.dp))
                Text(if (large) "收起" else "大图", color = muted, fontSize = 13.sp)
            }
        }
        Line()
        Row(Modifier.fillMaxWidth().heightIn(min = 30.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (period == 1) {
                Row(Modifier.clip(RoundedCornerShape(4.dp)).background(panel)) {
                    listOf("K线","均线").forEachIndexed { i, title ->
                        val selectedMode = (i == 1) == meansOnly
                        Box(Modifier.size(34.dp,27.dp)
                            .background(if(selectedMode) accent.copy(.12f) else Color.Transparent)
                            .semantics { this.selected = selectedMode }
                            .clickable {
                                if (!show7 && !show30) {show7=true;show30=true}
                                setAverage(i==1)
                            },contentAlignment=Alignment.Center) {
                            Text(title,color=if(selectedMode) accent else muted,fontSize=12.sp,
                                fontWeight=if(selectedMode) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                Row(Modifier.weight(1f).horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
                listOf(7 to focus?.ma7, 30 to focus?.ma30).forEach { (length, mean) ->
                    val active = if (length == 7) show7 else show30
                    val color = if (!active) muted else if (length == 7) firstColor else secondColor
                    val description = if (!active) "关" else mean?.value.price()
                    Text("MA$length $description", color = color, fontSize = 11.sp, lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium, letterSpacing = 0.sp,
                        maxLines = 1, modifier = Modifier.clickable {
                            if (length == 7) {
                                show7 = !show7
                                if(meansOnly && !show7) show30=true
                            } else {
                                show30 = !show30
                                if(meansOnly && !show30) show7=true
                            }
                        }.padding(vertical = 5.dp))
                    Spacer(Modifier.width(7.dp))
                }
                }
            } else {
                val caption = when (period) {
                    0 -> "餐后指数 · 横滑切换日期"
                    2 -> "周内收盘指数"
                    else -> "月内收盘指数"
                }
                Text(caption, color = muted, fontSize = 12.sp)
                if (period != 0) Text("  有效 ${focus?.bar?.count ?: 0} 天", color = ink, fontSize = 12.sp)
            }
            if(period!=1) Spacer(Modifier.weight(1f))
            if (period != 0 && widest > minimum) {
                val pivot = cursor?.let { (it + .5f) / count } ?: 1f
                ZoomKey("−", count < widest) { transform(0f, .75f, pivot) }
                ZoomKey("＋", count > minimum) { transform(0f, 1.35f, pivot) }
            }
            if (days.isNotEmpty()) ZoomKey("今", true) {
                inspect = false
                back = 0f
                slot = null
                go(days.last().date)
            }
        }
    }
    val chart: @Composable ColumnScope.(Boolean, Boolean) -> Unit = { large, wide ->
        controls(large, wide)
        val screen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
        val bounds = if (large) Modifier.weight(1f) else Modifier.height((screen-480).coerceIn(248,305).dp)
        QuotePlot(window, period, isStatus, meansOnly, show7, show30, cursor, inspect, firstColor, secondColor,
            bounds.fillMaxWidth().chartTouch(period, actions))
        if (inspect || period == 0) ChartDetails(period, focus, focusDay, wide, meansOnly)
    }
    Column(Modifier.fillMaxWidth()) { chart(false, false) }
    if (fullscreen) {
        Dialog(onDismissRequest = { fullscreen = false }, properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false
        )) {
            val view = LocalView.current
            DisposableEffect(view) {
                val window = (view.parent as? DialogWindowProvider)?.window
                val controller = window?.let { WindowCompat.getInsetsController(it, view) }
                controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller?.hide(WindowInsetsCompat.Type.systemBars())
                onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
            }
            BoxWithConstraints(Modifier.fillMaxSize().background(surfaceBg)
                .displayCutoutPadding().padding(horizontal = 14.dp, vertical = 4.dp)) {
                val wide = maxWidth > maxHeight
                Column(Modifier.fillMaxSize()) { chart(true, wide) }
            }
        }
    }
}

@Composable
private fun ZoomKey(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    val description = when (symbol) {
        "今" -> "回到今天"
        "＋" -> "放大图表"
        else -> "缩小图表"
    }
    Box(Modifier.size(28.dp, 30.dp).semantics { contentDescription = description }
        .clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(symbol, color = if (enabled) muted else muted.copy(alpha = .38f),
            fontSize = if (symbol == "今") 12.sp else 18.sp)
    }
}

@Composable
private fun QuotePlot(
    quotes: List<Quote>, period: Int, isStatus: Boolean, meansOnly: Boolean, show7: Boolean, show30: Boolean, cursor: Int?,
    inspect: Boolean, shortColor: Color, longColor: Color, modifier: Modifier
) {
    val background = surfaceBg
    val dark = background.luminance() < .4f
    val positive = up
    val negative = down
    fun strong(color: Color) = when {
        !dark && color.red > color.green -> Color(0xFFE72B35)
        !dark -> Color(0xFF009D76)
        color.red > color.green -> Color(0xFFFF474F)
        else -> Color(0xFF00DBA3)
    }
    val rise = strong(positive)
    val fall = strong(negative)
    val intradayColor = if (dark) Color(0xFF80ABFF) else Color(0xFF2B76CE)
    val guide = if (dark) Color(0xFFADC0D5) else Color(0xFF65798B)
    val rule = if (dark) grid else Color(0xFFE6E8EB)
    val text = ink
    val axis = if (dark) muted else Color(0xFF81868C)
    fun Quote.mean() = if (show7) ma7?.value else ma30?.value
    val averages = quotes.filter { period == 1 }.flatMap {
        listOfNotNull(it.ma7?.value.takeIf { show7 }, it.ma30?.value.takeIf { show30 })
    }
    val bars = quotes.mapNotNull { it.bar }
    val held = quotes.mapNotNull { it.held }
    val prices = if (meansOnly) averages else bars.flatMap { listOf(it.low,it.high) } + held + averages
    if (prices.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(when {
                meansOnly -> "首次收盘后开始计算均线"
                period == 0 -> "暂无有效的餐后指数"
                period == 1 -> "暂无可绘制的饮食指数"
                else -> "这段时间还没有有效收盘"
            }, color = axis, fontSize = 13.sp)
        }
        return
    }
    val lowest = prices.min()
    val highest = prices.max()
    val candleLow = bars.minOfOrNull { it.low } ?: lowest
    val candleHigh = bars.maxOfOrNull { it.high } ?: highest
    val range = (highest - lowest).coerceAtLeast(if (isStatus) 1.0 else 4.0)
    val step = if (isStatus) {
        val raw = range * POINTS_PER_UNIT / 4
        val order = 10.0.pow(floor(log10(raw)))
        listOf(1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0)
            .first { it * order >= raw } * order / POINTS_PER_UNIT
    } else (listOf(1, 2, 3, 4, 5, 6, 8, 10, 15, 20, 25).firstOrNull { it * 4 >= range } ?: 25).toDouble()
    val center = (lowest + highest) / 2
    val bottom = if (isStatus) (center - 2 * step).coerceAtLeast(0.0)
        else (center - 2 * step).coerceIn(0.0, 100 - 4 * step)
    val top = bottom + step * 4
    val maxKcal = ceil(quotes.maxOf { it.kcal ?: 0.0 } / 100).coerceAtLeast(1.0) * 100
    val focus = cursor ?: quotes.lastIndex
    val quote = quotes[focus]
    val kcal = quote.kcal?.let { "${it.roundToLong()} kcal" } ?: if(quote.held!=null) "—" else "待补"
    val summary = quote.date.toString()+"，"+when {
        meansOnly -> "MA7 "+quote.ma7?.value.price()+"，MA30 "+quote.ma30?.value.price()
        quote.held!=null -> "沿用前值 "+quote.held.price()
        else -> "指数 "+quote.bar?.close.price()
    }+"，热量 "+kcal
    Canvas(modifier.semantics { contentDescription = summary }) {
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textSize = 10.5.sp.toPx().coerceIn(10.dp.toPx(), 11.5.dp.toPx())
        }
        val left = priceGutter.toPx()
        val right = size.width
        val width = right - left
        if (width < 90.dp.toPx() || size.height < 100.dp.toPx()) return@Canvas
        val compact = size.height < 242.dp.toPx()
        val volBottom = size.height - 21.dp.toPx()
        val volTop = volBottom - (size.height * .18f).coerceIn(26.dp.toPx(), 78.dp.toPx())
        val priceBottom = volTop - (if (compact) 18.dp else 22.dp).toPx()
        val startY = 1.dp.toPx()
        val height = priceBottom - startY
        val room = min(17.dp.toPx(), height * .14f)
        val labelY = size.height - 10.dp.toPx()
        val spacing = width / quotes.size
        val half = min(14.dp.toPx(), spacing * .325f)
        fun x(i: Int) = left + spacing * (i + .5f)
        fun y(value: Double) = startY + room + ((top - value) / (top - bottom)).toFloat() * (height - room * 2)
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
        val current = if(meansOnly) quote.mean() else quote.bar?.close ?: quote.held
        val border = .6.dp.toPx()
        val axisX = 3.dp.toPx()
        // The left labels live inside the grid. Leave a narrow clear strip so
        // even the earliest candle can be inspected without obscuring its wick.
        listOf(startY to priceBottom, volTop to volBottom).forEach { (a, b) ->
            drawRect(rule, Offset(border / 2, a), Size(right - border, b - a), style = Stroke(border))
            for (i in 1..3) {
                val vx = left + width * i / 4
                drawLine(rule, Offset(vx, a), Offset(vx, b), border)
            }
        }
        for (i in 0..4) {
            val price = top - i * step
            val at = y(price)
            if (height >= 112.dp.toPx() || i % 2 == 0) {
                drawLine(rule, Offset(left, at), Offset(right, at), border)
                label(pen, (price * POINTS_PER_UNIT).roundToInt().toString(), axisX, at, axis, Paint.Align.LEFT)
            }
        }
        val volY = (priceBottom + volTop) / 2
        label(pen, "VOL  热量", axisX, volY, axis, Paint.Align.LEFT)
        label(pen, kcal, pen.measureText("VOL  热量") + 10.dp.toPx(), volY, text, Paint.Align.LEFT)
        val stamp = when (period) {
            0 -> slots[quote.slot!!]
            3 -> "${quote.date.monthValue}月"
            else -> quote.date.stamp()
        }
        if (right > 220.dp.toPx()) label(pen, stamp, right - axisX, volY, axis, Paint.Align.RIGHT)
        val upperVolume = if (maxKcal >= 10000) "${(maxKcal / 1000).amount()}k" else maxKcal.roundToLong().toString()
        label(pen, upperVolume, axisX, volTop + 7.dp.toPx(), axis, Paint.Align.LEFT)
        label(pen, "0", axisX, volBottom - 7.dp.toPx(), axis, Paint.Align.LEFT)
        if (current != null && !inspect && quotes.size > 1) {
            drawLine(guide.copy(alpha = .55f), Offset(left, y(current)), Offset(right, y(current)),
                .65.dp.toPx(), pathEffect = dash)
        }
        val tracePoints = ArrayList<Offset?>()
        quotes.forEachIndexed { i, q ->
            val bar = q.bar
            val horizontal = x(i)
            val color = when {
                period == 0 -> intradayColor
                bar == null -> axis
                bar.close > bar.open -> rise
                bar.close < bar.open -> fall
                else -> axis
            }
            if (q.held != null && !meansOnly) {
                val at = y(q.held)
                drawLine(axis,Offset(horizontal-half,at),Offset(horizontal+half,at),1.3.dp.toPx())
            }
            if (bar != null && period != 0 && !meansOnly) {
                val upper = y(max(bar.open, bar.close))
                val lower = y(min(bar.open, bar.close))
                val wick = .9.dp.toPx()
                drawLine(color, Offset(horizontal, y(bar.high)), Offset(horizontal, upper), wick)
                drawLine(color, Offset(horizontal, lower), Offset(horizontal, y(bar.low)), wick)
                val edge = min(1.15.dp.toPx(), spacing * .15f)
                if (lower - upper < edge) {
                    val mid = (upper + lower) / 2f
                    drawLine(color, Offset(horizontal - half, mid), Offset(horizontal + half, mid), 1.5.dp.toPx())
                } else {
                    val origin = Offset(horizontal - half, upper)
                    val body = Size(half * 2, lower - upper)
                    if (bar.close > bar.open) {
                        drawRect(color, origin, body, style = Stroke(edge))
                    } else drawRect(color, origin, body)
                }
            }
            tracePoints += bar?.let { Offset(horizontal, y(it.close)) }
            if (q.kcal != null && q.kcal > 0.0) {
                val h = (volBottom - volTop) * (q.kcal / maxKcal).toFloat()
                val volumeHalf = half * .74f
                val corner = Offset(horizontal - volumeHalf, volBottom - h)
                val volume = Size(volumeHalf * 2, h)
                if (period != 0 && bar != null && bar.close > bar.open && h > 1.dp.toPx()) {
                    drawRect(color, corner, volume, style = Stroke(.85.dp.toPx()))
                } else drawRect(color, corner, volume)
            }
        }
        if (period == 0) {
            if (quotes.size == 1) {
                val at = tracePoints.first()!!
                val extent = Offset(11.dp.toPx(), 0f)
                drawLine(intradayColor, at - extent, at + extent, 1.8.dp.toPx())
            } else trace(tracePoints, intradayColor, 1.45.dp.toPx(), 2.5.dp.toPx())
        } else if (period == 1) {
            fun meanLine(short: Boolean) = quotes.mapIndexed { i, q ->
                (if (short) q.ma7 else q.ma30)?.let { Offset(x(i), y(it.value)) }
            }
            fun paintMean(short:Boolean,color:Color) {
                val line = meanLine(short)
                val stroke = if(meansOnly) 1.8.dp.toPx() else 1.1.dp.toPx()
                trace(line,color,stroke)
                if(meansOnly) line[focus]?.let { p ->
                    drawCircle(color.copy(.16f),5.dp.toPx(),p)
                    drawCircle(color,2.8.dp.toPx(),p)
                }
            }
            if (show30) paintMean(false,longColor)
            if (show7) paintMean(true,shortColor)
        }
        val ticks = min(quotes.size, (width / 58.dp.toPx()).toInt().coerceIn(2, 8))
        repeat(ticks) { j ->
            val i = if (ticks == 1) 0 else (j.toFloat() * quotes.lastIndex / (ticks - 1)).roundToInt()
            val q = quotes[i]
            val title = when (period) {
                0 -> slots[q.slot!!]
                3 -> "${q.date.monthValue}月"
                else -> q.date.stamp()
            }
            val edge = pen.measureText(title) / 2
            label(pen, title, x(i).coerceIn(edge, right - edge), labelY, axis)
        }
        if (cursor != null && inspect) {
            listOf(startY to priceBottom, volTop to volBottom).forEach { (a, b) ->
                drawLine(guide, Offset(x(focus), a), Offset(x(focus), b),
                    .8.dp.toPx(), pathEffect = dash)
            }
            if (current != null) {
                val at = y(current)
                drawLine(guide, Offset(0f, at), Offset(right, at), .8.dp.toPx(), pathEffect = dash)
                drawCircle(guide, 2.65.dp.toPx(), Offset(x(focus), at))
                val priceText = current.price()
                val tagWidth = pen.measureText(priceText) + 8.dp.toPx()
                val tagX = if (x(focus) < right / 2) right - tagWidth else 0f
                drawRect(guide, Offset(tagX, at - 8.dp.toPx()), Size(tagWidth, 16.dp.toPx()))
                label(pen, priceText, tagX + tagWidth / 2, at, if (dark) Color.Black else Color.White)
            }
        }
        // Labels extend into reserved space above and below the true OHLC range.
        if (!meansOnly && bars.isNotEmpty() && room >= 15.dp.toPx() && abs(y(candleLow) - y(candleHigh)) > 34.dp.toPx()) {
            fun annotate(index: Int, value: Double, side: Int) {
                val origin = Offset(x(index), y(value))
                val direction = if (origin.x > left + width / 2) -1 else 1
                val anchor = origin + Offset(6.dp.toPx() * direction, 8.dp.toPx() * side)
                val end = anchor + Offset(5.dp.toPx() * direction, 0f)
                drawLine(axis, origin, anchor, .75.dp.toPx())
                drawLine(axis, anchor, end, .75.dp.toPx())
                label(pen, value.price(), end.x + 3.dp.toPx() * direction, end.y, text,
                    if (direction == 1) Paint.Align.LEFT else Paint.Align.RIGHT)
            }
            annotate(quotes.indexOfFirst { it.bar?.high == candleHigh }, candleHigh, -1)
            annotate(quotes.indexOfLast { it.bar?.low == candleLow }, candleLow, 1)
        }
    }
}

@Composable
private fun ChartDetails(period: Int, quote: Quote?, day: Day, wide: Boolean, meansOnly: Boolean) {
    val bar = quote?.bar
    val date = quote?.date ?: day.date
    val head = when {
        meansOnly -> date.stamp()+"  MA7 "+quote?.ma7?.value.price()+"（"+(quote?.ma7?.count?:0)+"天）  MA30 "+
            quote?.ma30?.value.price()+"（"+(quote?.ma30?.count?:0)+"天）"+
            (if(!day.closed && quote?.ma7!=null) "  未收盘，沿用前值" else "")
        bar == null && quote?.held!=null -> date.stamp()+"  沿用前值 "+quote.held.price()+"，无新增收盘"
        bar == null -> "${date.stamp()}  暂无有效指数"
        period == 0 -> "${date.stamp()}  ${slots[quote.slot!!]}后 ${bar.close.price()} 点"
        else -> {
            val last = if (period == 1 && !day.closed) "暂" else "收"
            "${date.stamp()}  开${bar.open.price()}  高${bar.high.price()}  低${bar.low.price()}  $last${bar.close.price()}"
        }
    }
    Text(head, color = ink, fontSize = 11.sp, lineHeight = 17.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.sp, modifier = Modifier.padding(top = 4.dp))
    if (bar != null) {
        val meals = day.meals.filter { period != 0 || it.slot == quote.slot }.joinToString("  ") { meal ->
            val content = if (meal.skipped) "已跳过" else meal.foods.joinToString("、") { it.name }
            "${slots[meal.slot]} $content"
        }
        Text(if (period in 2..3) "最后一天 · $meals" else meals, color = muted, fontSize = 12.sp,
            lineHeight = 18.sp, maxLines = if (wide) 1 else 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp))
    }
}

private fun Double.tick() = String.format(Locale.US, "%.1f", this)
private fun Double.amount() = if (this == round(this)) roundToInt().toString() else tick()
private fun LocalDate.stamp() = "%02d/%02d".format(Locale.US, monthValue, dayOfMonth)

private data class Serving(val slot: Int, val food: Food, val value: Double?) {
    fun portion() = if (food.grams == 0.0) "整餐" else "${food.grams.amount()} g"
}

private data class Contribution(val name: String, val servings: List<Serving>) {
    val missing = servings.count { it.value == null }
    // A partial sum describes only the known servings. A wholly missing
    // contribution stays null so it cannot appear as zero in the list.
    val known = if (missing == servings.size) null else servings.mapNotNull { it.value }.sum()
    val byMeal = servings.groupBy { it.slot }

    fun description(): String {
        val meals = byMeal.keys.joinToString("、") { slots[it] }
        val portion = servings.singleOrNull()?.portion() ?: "${servings.size} 份"
        return "$meals · $portion"
    }
}

private data class Tile(val name: String, val share: Double, val entry: Contribution?) {
    val percent get() = if (share < .01) "<1%" else "${(share * 100).roundToInt()}%"
}

private fun tileColor(share: Double): Color {
    val strength = (share / .32).coerceIn(0.0, 1.0).toFloat()
    return if (strength < .5f) lerp(Color(0xFFD9E9FF), Color(0xFF75ABF4), strength * 2)
        else lerp(Color(0xFF75ABF4), Color(0xFF174687), strength * 2 - 1)
}

// Split near half the total area, always cutting the longer edge. No fixed-size
// minimum is applied to the cells, so their areas remain proportional.
@Composable
private fun TileGroup(tiles: List<Tile>, modifier: Modifier, pick: (Contribution?) -> Unit) {
    BoxWithConstraints(modifier) {
        if (tiles.size == 1) {
            val tile = tiles.first()
            val large = maxWidth >= 94.dp && maxHeight >= 75.dp
            val twoLines = maxWidth >= 40.dp && maxHeight >= 44.dp
            val caption = if (twoLines || maxWidth > 60.dp) tile.name else tile.percent
            val nameLines = if (maxHeight >= 68.dp) 2 else 1
            val fill = tileColor(tile.share)
            val foreground = if (fill.luminance() > .22f) Color(0xFF09292C) else Color.White
            Column(
                Modifier.fillMaxSize().padding(1.dp).clip(RoundedCornerShape(3.dp))
                    .background(fill)
                    .semantics { contentDescription = "${tile.name}，占${tile.percent}" }
                    .clickable { pick(tile.entry) }.padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(caption,
                    color = foreground, fontWeight = FontWeight.Bold,
                    fontSize = if (large) 16.sp else 13.sp, lineHeight = 18.sp,
                    overflow = TextOverflow.Ellipsis, maxLines = nameLines)
                if (twoLines) {
                    Text(tile.percent, fontFamily = mono, color = foreground, fontWeight = FontWeight.Bold,
                        fontSize = if (large) 19.sp else 14.sp, lineHeight = 22.sp, maxLines = 1)
                }
            }
        } else {
            val total = tiles.sumOf { it.share }
            val cut = (1 until tiles.size).minBy { n -> abs(tiles.take(n).sumOf { it.share } - total / 2) }
            val a = tiles.take(cut)
            val b = tiles.drop(cut)
            val wa = a.sumOf { it.share }.toFloat()
            val wb = b.sumOf { it.share }.toFloat()
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    TileGroup(a, Modifier.weight(wa).fillMaxHeight(), pick)
                    TileGroup(b, Modifier.weight(wb).fillMaxHeight(), pick)
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    TileGroup(a, Modifier.weight(wa).fillMaxWidth(), pick)
                    TileGroup(b, Modifier.weight(wb).fillMaxWidth(), pick)
                }
            }
        }
    }
}

@Composable
fun FoodMap(day: Day, onEdit: (Int) -> Unit) {
    var metric by rememberSaveable { mutableIntStateOf(0) }
    var listing by rememberSaveable { mutableStateOf(false) }
    var expanded by remember(day, metric) { mutableStateOf(false) }
    var selected by remember(day, metric) { mutableStateOf<Contribution?>(null) }
    val entries = remember(day, metric) {
        day.meals.flatMap { meal ->
            meal.foods.map { Serving(meal.slot, it, it.values[metric]) }
        }.groupBy { it.food.name.trim() }.map { (name, servings) ->
            Contribution(name, servings)
        }.sortedByDescending { it.known }
    }
    val known = entries.filter { it.known != null && it.known > 0.0 }
    val missing = entries.sumOf { it.missing }
    val total = known.sumOf { it.known!! }
    val visible = known.take(8).takeWhile { it.known!! / total >= .04 }
    val others = known.drop(visible.size)
    val tiles = visible.map { Tile(it.name, it.known!! / total, it) }.toMutableList()
    if (others.isNotEmpty()) tiles.add(Tile("其他", others.sumOf { it.known!! } / total, null))
    fun amountOf(value: Double?) = value?.let { "${if (metric == 0) it.roundToInt() else it.amount()} ${unitOf(metric)}" } ?: "待补"
    fun subtotal(item: Contribution) =
        (if (item.missing > 0 && item.known != null) "已知 " else "") + amountOf(item.known)
    Column(Modifier.fillMaxWidth()) {
        Tabs(metrics, metric) { metric = it }
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            val scope = if (missing > 0) "已知" else "合计"
            val sum = if (entries.none { it.known != null }) null else total
            Text("${metrics[metric]}$scope ${amountOf(sum)}", fontSize = 14.sp, color = ink,
                modifier = Modifier.weight(1f))
            Text(if (listing) "看树图" else "看列表", fontSize = 14.sp, color = accent,
                modifier = Modifier.clickable { listing = !listing; expanded = false }.padding(vertical = 8.dp))
        }
        if (entries.isEmpty()) {
            Text("记录食物后可查看各项贡献", color = muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 20.dp))
        } else if (!listing && tiles.isNotEmpty()) {
            TileGroup(tiles, Modifier.fillMaxWidth().height(226.dp)) { entry ->
                if (entry == null) expanded = !expanded else selected = entry
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("面积与深浅表示${metrics[metric]}占比", fontSize = 13.sp, color = muted,
                    modifier = Modifier.weight(1f))
                Text("少 ", fontSize = 13.sp, color = muted)
                repeat(5) { i ->
                    Box(Modifier.padding(horizontal = 1.dp).size(12.dp, 9.dp)
                        .background(tileColor(i * .08), RoundedCornerShape(1.dp)))
                }
                Text(" 多", fontSize = 13.sp, color = muted)
            }
            if (others.isNotEmpty()) {
                Text("其他 ${others.size} 项  ${if (expanded) "收起" else "展开"}",
                    fontSize = 12.sp, color = accent,
                    modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 7.dp))
            }
        }
        if (missing > 0) Text("有 $missing 份食物的${metrics[metric]}待补，占比仅按已知值计算",
            color = muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        val rows = when {
            listing || tiles.isEmpty() -> entries
            expanded -> others
            else -> emptyList()
        }
        rows.forEach { item ->
            Line()
            Row(Modifier.fillMaxWidth().clickable { selected = item }.padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, color = ink, fontSize = 14.sp)
                    Text(item.description(), color = muted, fontSize = 12.sp)
                }
                Text(subtotal(item), color = ink, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
    selected?.let { item ->
        fun editMeal(slot: Int) {
            selected = null
            onEdit(slot)
        }
        AlertDialog(onDismissRequest = { selected = null },
            title = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${metrics[metric]}  ${subtotal(item)}", color = ink, fontWeight = FontWeight.SemiBold)
                    item.byMeal.forEach { (slot, servings) ->
                        Line()
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(slots[slot], color = ink, modifier = Modifier.weight(1f))
                            if (item.byMeal.size > 1) {
                                TextButton(onClick = { editMeal(slot) }) { Text("修改${slots[slot]}") }
                            }
                        }
                        servings.forEach { serving ->
                            Text("${serving.portion()} · ${amountOf(serving.value)}", color = ink)
                            Text("来源  ${serving.food.source}", color = muted, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                if (item.byMeal.size == 1) {
                    TextButton(onClick = { editMeal(item.byMeal.keys.first()) }) { Text("修改这餐") }
                }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("关闭") } })
    }
}

private fun DrawScope.chartPaint() = Paint(Paint.ANTI_ALIAS_FLAG).also {
    it.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    it.textSize = 13.sp.toPx().coerceIn(12.5.dp.toPx(), 15.dp.toPx())
}

private fun DrawScope.label(
    paint: Paint, text: String, x: Float, y: Float, color: Color,
    align: Paint.Align = Paint.Align.CENTER
) {
    paint.textAlign = align
    paint.color = color.toArgb()
    drawContext.canvas.nativeCanvas.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2, paint)
}

// Plot isolated measurements as dots and start a fresh stroke after each missing value.
private fun DrawScope.trace(points: List<Offset?>, color: Color, width: Float, dots: Float = 0f) {
    val path = Path()
    points.forEachIndexed { i, point ->
        if (point != null) {
            if (points.getOrNull(i - 1) == null) {
                path.moveTo(point.x, point.y)
                if (points.getOrNull(i + 1) == null && dots == 0f) drawCircle(color, width, point)
            } else path.lineTo(point.x, point.y)
            if (dots > 0f) drawCircle(color, dots, point)
        }
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round))
}

@Composable
fun Trend(values: List<Double?>, low: Double?, high: Double?) {
    val line = Color(0xFF397FDA)
    val axis = muted
    val rule = grid
    val band = Color(0xFF6B93D7)
    val available = values.filterNotNull()
    if (available.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(104.dp), contentAlignment = Alignment.Center) {
            Text("本段暂无记录", color = axis, fontSize = 12.sp)
        }
        return
    }
    val bounds = available + listOfNotNull(low, high)
    val min = bounds.min()
    val max = bounds.max()
    val pad = max((max - min) * .16, max(.5, max * .015))
    val bottom = max(0.0, min - pad)
    val top = max + pad
    val summary = "最近${values.size}天，记录${available.size}天，最新值${available.last().amount()}"
    Canvas(Modifier.fillMaxWidth().height(174.dp).semantics { contentDescription = summary }) {
        val pen = chartPaint()
        val left = 4.dp.toPx()
        val right = size.width - 54.dp.toPx()
        val height = size.height - 44.dp.toPx()
        val y0 = 14.dp.toPx()
        fun x(i: Int) = left + (right - left) * i / (values.size - 1).coerceAtLeast(1)
        fun y(v: Double) = y0 + height * ((top - v) / (top - bottom)).toFloat()
        for (i in 0..4) {
            val at = y0 + i * height / 4
            drawLine(rule, Offset(left, at), Offset(right, at), 1f)
            if (i % 2 == 0) {
                val n = top - (top - bottom) * i / 4
                label(pen, if (top - bottom >= 25) n.roundToInt().toString() else n.tick(),
                    size.width, at, axis, Paint.Align.RIGHT)
            }
        }
        if (low != null && high != null && high >= low) {
            drawRect(band.copy(alpha = .22f), Offset(left, y(high)), Size(right - left, y(low) - y(high)))
            listOf(low, high).forEach {
                drawLine(band.copy(alpha = .70f), Offset(left, y(it)), Offset(right, y(it)), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
            }
        }
        val points = carryForward(values).mapIndexed { i, v -> v?.let { Offset(x(i), y(it)) } }
        trace(points, line, 2.2.dp.toPx(), if (values.size <= 10) 3.4.dp.toPx() else 0f)
        drawCircle(line, 4.5.dp.toPx(), points[values.indexOfLast { it != null }]!!)
        val baseline = size.height - 11.dp.toPx()
        val today = LocalDate.now()
        val first = today.minusDays(values.lastIndex.toLong())
        label(pen, first.stamp(), 0f, baseline, axis, Paint.Align.LEFT)
        label(pen, first.plusDays(values.lastIndex / 2L).stamp(), x(values.lastIndex / 2), baseline, axis)
        label(pen, today.stamp(), right, baseline, axis, Paint.Align.RIGHT)
    }
}
