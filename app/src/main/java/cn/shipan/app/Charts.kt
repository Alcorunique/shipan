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

private class TouchActions(
    val select: (Float) -> Unit,
    val tap: (Float) -> Unit,
    val move: (Float, Float, Float) -> Unit,
    val swipe: (Int) -> Unit,
    val finish: () -> Unit
)

private val priceGutter = 2.dp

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
                if (!panning && !inspecting) actions.value.tap(fraction(finger.position.x))
                if (panning && period in 1..3) actions.value.finish()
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
fun MarketChart(vm:MarketModel,day:Day,metric:Int,info:()->Unit,settings:()->Unit) {
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var period by rememberSaveable(vm.defaultPeriod) { mutableIntStateOf(vm.defaultPeriod) }
    val line=period==0 || period==4
    val meansOnly=!line && vm.averageView
    val market=vm.market
    val series=remember(market,metric,period,if(line) day.date else null) {market.series(metric,period,day)}
    val maximum=series.size.coerceAtLeast(1)
    val minimum=if(line) maximum else min(6,maximum)
    var span by rememberSaveable(period,maximum){mutableFloatStateOf(if(line) maximum.toFloat() else min(36,maximum).toFloat())}
    var back by rememberSaveable(period,maximum){mutableFloatStateOf(0f)}
    var node by rememberSaveable(period,day.date,metric,vm.book){mutableIntStateOf(-1)}
    var detail by rememberSaveable(period,day.date,metric,vm.book){mutableStateOf(false)}
    val moves=remember(day,metric,series,period) {
        if(period==0) intradayMoves(day,metric,series) else emptyList()
    }
    val held=period==0 && moves.isNotEmpty() && market.at(day.date,metric).held!=null
    var inspect by rememberSaveable(period){mutableStateOf(false)}
    val count=span.roundToInt().coerceIn(minimum,maximum)
    val start=(maximum-count-back.roundToInt()).coerceIn(0,maximum-count)
    val window=series.subList(start,min(series.size,start+count))
    val selected=if(line) node.takeIf {it in series.indices}?:series.lastIndex
        else series.indexOfFirst { it.date.bucket(period)==day.date.bucket(period) }
    LaunchedEffect(period,day.date,maximum) {
        if(selected>=0 && selected !in start until start+count)
            back=(maximum-selected-count/2-1).coerceIn(0,maximum-count).toFloat()
    }
    val cursor=(selected-start).takeIf {it in window.indices}
    val focus=cursor?.let {window[it]} ?:window.lastOrNull()
    val shown=if(!line && selected<0) market.at(day.date,metric) else focus?:market.at(day.date,metric)
    val colors=listOf(ink,if(vm.light) Color(0xffc07700) else Color(0xffffb22d),
        if(vm.light) Color(0xffc82384) else Color(0xfff03a9c),if(vm.light) Color(0xff008367) else Color(0xff139577))
    fun transform(dx:Float,zoom:Float,pivot:Float) {
        if(!dx.isFinite() || !zoom.isFinite() || !pivot.isFinite() || zoom<=0) return
        val next=(span/zoom).coerceIn(minimum.toFloat(),maximum.toFloat())
        back=(back+dx*span+(span-next)*(1-pivot)).coerceIn(0f,maximum-next)
        span=next
        inspect=false
    }
    fun pick(i:Int) {
        val q=series.getOrNull(i)?:return
        inspect=true
        if(line) node=i else vm.selected=q.date
    }
    fun step(dir:Int) {
        if(line && period==0) vm.selected=day.date.plusDays(dir.toLong()).coerceIn(market.start,vm.today)
        else pick((if(cursor==null) start+window.lastIndex else selected)+dir)
    }
    fun locate(x:Float)=start+(x*count).toInt().coerceIn(0,count-1)
    fun showNode(i:Int) {
        pick(i)
        if(i in moves.indices) detail=true
    }
    val actions=rememberUpdatedState(TouchActions(
        {pick(locate(it))},{showNode(locate(it))},::transform,::step, {
            if(cursor==null && window.isNotEmpty()) vm.selected=window.last().date
        }))
    val focusDay=vm.day(shown.date)
    val chart: @Composable ColumnScope.(Boolean,Boolean)->Unit={large,wide->
        if(!wide) {
            Tape(if(line) market.at(shown.date,metric) else shown,info)
            Line()
            Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically) {
                val label=when {
                    !line && selected<0 -> "无历史行情"
                    shown.sample -> "模拟行情"
                    period in 2..3 -> "累计 "+(shown.bar?.count?:0)+" 天"
                    focusDay.closed -> "已收盘"
                    focusDay.meals.isEmpty() -> "未记餐 · 持平"
                    shown.bar==null -> "未结算"
                    else -> "盘中估算"
                }
                Text(label,color=if(shown.sample) Color(0xff598ff2) else muted,fontSize=12.sp)
                if(!vm.demo && window.any {it.sample} && !shown.sample)
                    Text("   含模拟历史",fontSize=12.sp,color=Color(0xff598ff2))
                else Text("   量 / kcal",fontSize=12.sp,color=muted)
                Spacer(Modifier.weight(1f))
                if(period==0 || period==1 && (cursor!=null || selected<0)) DateSwitch(vm)
                else Text(shown.date.toString(),fontSize=13.sp,color=ink)
            }
            Line()
        }
        Row(Modifier.fillMaxWidth().height(if(wide) 32.dp else 38.dp),verticalAlignment=Alignment.CenterVertically) {
            if(wide) Text(indexTitle(metric)+"  "+shown.close.price(),color=ink,fontSize=15.sp)
            periods.forEachIndexed { i,name->
                val active=i==period
                Box(Modifier.weight(1f).fillMaxHeight().semantics {this.selected=active}.clickable {
                    if(i==0 && active && moves.isNotEmpty()) showNode(selected) else period=i
                },contentAlignment=Alignment.Center) {
                    Text(name,fontSize=16.sp,color=if(active) ink else muted,fontWeight=if(active) FontWeight.Medium else FontWeight.Normal)
                    if(active) Box(Modifier.align(Alignment.BottomCenter).size(15.dp,3.dp).background(up,RoundedCornerShape(2.dp)))
                }
            }
            Text(if(large) "收起" else "设置",color=muted,fontSize=13.sp,modifier=Modifier.clickable {if(large) fullscreen=false else settings()}.padding(6.dp))
        }
        Line()
        Row(Modifier.fillMaxWidth().height(if(wide) 34.dp else 42.dp),verticalAlignment=Alignment.CenterVertically) {
            if(!line) {
                Row(Modifier.background(panel,RoundedCornerShape(3.dp))) {
                    listOf("K线","均线").forEachIndexed {i,name->
                        val on=(i==1)==meansOnly
                        Text(name,color=if(on) ink else muted,fontSize=13.sp,modifier=Modifier
                            .background(if(on) grid else Color.Transparent).clickable {vm.chooseAverage(i==1)}.padding(6.dp))
                    }
                }
                Spacer(Modifier.width(7.dp))
                repeat(2){ col-> Column(Modifier.weight(1f)) {
                    for(i in listOf(col,col+2)) {
                        val active=vm.maMask and (1 shl i)!=0
                        Text("M"+lengths[i]+":"+(if(active) shown.ma.getOrNull(i).price() else "关"),
                            fontSize=12.sp,lineHeight=17.sp,letterSpacing=0.sp,color=if(active) colors[i] else muted,maxLines=1,
                            modifier=Modifier.clickable {
                                val mask=vm.maMask xor (1 shl i)
                                if(mask!=0) {vm.maMask=mask;vm.settings()} else vm.toast("至少保留一条均线")
                            })
                    }
                }}
            } else if(period==0) {
                Text(if(moves.isEmpty()) "餐后分时" else shown.nodeLabel()+"详情 ›",
                    color=if(moves.isEmpty()) muted else accent,fontSize=14.sp,fontWeight=FontWeight.Medium,
                    modifier=Modifier.clickable(enabled=moves.isNotEmpty()) { showNode(selected) }.padding(vertical=6.dp))
                Spacer(Modifier.weight(1f))
                if(moves.isNotEmpty()) Note("点图查看明细  ")
                if(!wide) {
                    ZoomKey("今",true){inspect=false;node=-1;vm.selected=vm.today}
                    Spacer(Modifier.width(8.dp))
                    ZoomKey(if(large) "×" else "⛶",true){fullscreen=!large}
                }
            } else Text("近五日 · 餐后点位",modifier=Modifier.weight(1f),color=muted,fontSize=13.sp)
            if(!line) Text(if(vm.showMacd) "MACD ▾" else "副图 ▸",fontSize=12.sp,color=muted,modifier=Modifier.clickable {
                vm.showMacd=!vm.showMacd;vm.settings()
            }.padding(vertical=5.dp))
        }
        val screen=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
        val macd=vm.showMacd && !line && !wide
        val bounds=when {
            large -> Modifier.weight(1f)
            period==0 -> Modifier.height((screen-565).coerceIn(192,320).dp)
            else -> Modifier.height(((screen-420).coerceIn(348,545)-if(macd) 0 else 58).dp)
        }
        Box(bounds.fillMaxWidth()) {
            QuotePlot(window,period,meansOnly,vm.maMask,cursor,inspect,colors,macd,
                Modifier.fillMaxSize().chartTouch(period,actions))
            if(period!=0 && (!wide || !large)) Row(Modifier.fillMaxWidth().fillMaxHeight(if(macd) .50f else .66f).padding(horizontal=5.dp),
                horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.Bottom) {
                val pivot=cursor?.let {(it+.5f)/count}?:1f
                ZoomKey("今",true){back=0f;inspect=false;node=-1;vm.selected=vm.today}
                if(!line) {
                    ZoomKey("＋",count>minimum){transform(0f,1.35f,pivot)}
                    ZoomKey("−",count<maximum){transform(0f,.75f,pivot)}
                }
                ZoomKey("‹",true){step(-1)}
                ZoomKey("›",true){step(1)}
                ZoomKey(if(large) "×" else "⛶",true){fullscreen=!large}
            }
        }
        if(period==0 && !large) IntradayList(day,moves,selected,held,::showNode)
        else if(inspect || line) ChartDetails(period,focus,focusDay,wide,meansOnly)
    }
    Column(Modifier.fillMaxWidth()){chart(false,false)}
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
    if(detail && selected in moves.indices) MoveSheet(day,metric,moves,selected,held,::pick){detail=false}
}

@Composable
private fun ZoomKey(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    val description=when(symbol) {
        "今"->"回到今天"; "＋"->"放大图表"; "−"->"缩小图表"; "‹"->"前移"; "›"->"后移";else->"切换全屏"
    }
    Box(Modifier.size(32.dp).background(muted.copy(.23f),RoundedCornerShape(50)).semantics {contentDescription=description}
        .clickable(enabled=enabled,onClick=onClick),contentAlignment=Alignment.Center) {
        Text(symbol,color=ink.copy(if(enabled) .85f else .36f),fontSize=if(symbol=="今") 13.sp else 20.sp)
    }
}

@Composable
private fun QuotePlot(quotes:List<Quote>,period:Int,meansOnly:Boolean,mask:Int,cursor:Int?,
    inspect:Boolean,colors:List<Color>,macd:Boolean,modifier:Modifier) {
    val dark=surfaceBg.luminance()<.4f
    val rise=up
    val fall=if(dark) Color(0xff37a83a) else down
    val intradayColor=if(dark) Color(0xffe9e9e9) else Color(0xff2b76ce)
    val guide=if(dark) Color(0xffd0c699) else Color(0xff65798b)
    val rule=grid
    val text=ink
    val axis=muted
    val line=period==0 || period==4
    val visible=lengths.indices.filter {mask and (1 shl it)!=0}
    val averages=if(line) emptyList() else quotes.flatMap {q->visible.mapNotNull {q.ma.getOrNull(it)}}
    val bars=quotes.mapNotNull {it.bar}
    val prices=if(meansOnly) averages else bars.flatMap {listOf(it.low,it.high)}+quotes.mapNotNull {it.held}+averages
    if(prices.isEmpty()) {
        Box(modifier,contentAlignment=Alignment.Center){Text(if(meansOnly) "当前周期样本不足，请开启较短均线" else "本日还没有有效的餐后点位",color=axis,fontSize=13.sp)}
        return
    }
    val lowest=prices.min()
    val highest=prices.max()
    val candleLow=bars.minOfOrNull {it.low}?:lowest
    val candleHigh=bars.maxOfOrNull {it.high}?:highest
    val range=(highest-lowest).coerceAtLeast(.25)
    val step=range/4
    val bottom=((lowest+highest-range)/2).coerceAtLeast(0.0)
    val top=bottom+4*step
    val maxKcal=quotes.flatMap {it.volMa.filterNotNull()+listOfNotNull(it.kcal)}.maxOrNull()?.coerceAtLeast(1.0)?:1.0
    val focus=cursor?:quotes.lastIndex
    val quote=quotes[focus]
    val kcal=quote.kcal.fmt(0)
    val summary=quote.date.toString()+" 指数 "+quote.close.price()+" 热量 "+kcal
    Canvas(modifier.semantics { contentDescription = summary }) {
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textSize = 12.sp.toPx().coerceIn(10.dp.toPx(), 13.dp.toPx())
        }
        val left = priceGutter.toPx()
        val right = size.width
        val width = right - left
        if (width < 90.dp.toPx() || size.height < 100.dp.toPx()) return@Canvas
        val compact = size.height < 242.dp.toPx()
        val volBottom=size.height*(if(macd) .80f else 1f)
        val volTop=volBottom-size.height*(if(macd) .145f else .20f)
        val priceBottom=volTop-(if(period==0 && size.height>=168.dp.toPx()) 40.dp else if(compact) 30.dp else 43.dp).toPx()
        val startY=1.dp.toPx()
        val height=priceBottom-startY
        val room=min(16.dp.toPx(),height*.14f)
        val labelY=priceBottom+10.dp.toPx()
        val spacing = width / quotes.size
        val half = min(14.dp.toPx(), spacing * .325f)
        fun x(i: Int) = left + spacing * (i + .5f)
        fun y(value: Double) = startY + room + ((top - value) / (top - bottom)).toFloat() * (height - room * 2)
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
        val current=if(meansOnly) visible.firstNotNullOfOrNull {quote.ma.getOrNull(it)} else quote.close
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
                drawLine(rule, Offset(left, at), Offset(right, at), border,pathEffect=dash)
                if(i!=4) {
                    val intersects=quotes.take(ceil(47.dp.toPx()/spacing).toInt()).any { q->
                        q.bar?.let {at in (y(it.high)-5.dp.toPx())..(y(it.low)+5.dp.toPx())}==true
                    }
                    if(!intersects || meansOnly) label(pen,price.price(),axisX,at,axis.copy(.82f),Paint.Align.LEFT)
                }
            }
        }
        val volY=volTop-10.dp.toPx()
        val volumeLabel=if(period==0 && quote.kcal==null) "各餐热量 · kcal" else "热量  "+kcal+" kcal"
        label(pen,volumeLabel,axisX,volY,if(quote.kcal==null) axis else if((quote.delta?:0.0)>0) rise else if((quote.delta?:0.0)<0) fall else axis,Paint.Align.LEFT)
        if(!line && width>266.dp.toPx()){
            label(pen,"M5:"+quote.volMa.getOrNull(0).fmt(0),right*.43f,volY,text,Paint.Align.LEFT)
            label(pen,"M10:"+quote.volMa.getOrNull(1).fmt(0),right*.71f,volY,colors[1],Paint.Align.LEFT)
        }
        if (current != null && !inspect && quotes.size > 1) {
            drawLine(guide.copy(alpha = .55f), Offset(left, y(current)), Offset(right, y(current)),
                .65.dp.toPx(), pathEffect = dash)
        }
        val tracePoints = ArrayList<Offset?>()
        quotes.forEachIndexed { i, q ->
            val bar = q.bar
            val horizontal = x(i)
            val color = when {
                line -> intradayColor
                bar == null -> axis
                bar.close > bar.open -> rise
                bar.close < bar.open -> fall
                else -> axis
            }
            if (q.held != null && !meansOnly) {
                val at = y(q.held)
                drawLine(axis,Offset(horizontal-half,at),Offset(horizontal+half,at),1.3.dp.toPx())
            }
            if (bar != null && !line && !meansOnly) {
                val upper = y(max(bar.open, bar.close))
                val lower = y(min(bar.open, bar.close))
                val wick = min(.95.dp.toPx(),spacing*.55f)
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
            tracePoints += q.close?.let {Offset(horizontal,y(it))}
            if (q.kcal != null && q.kcal > 0.0) {
                val h = (volBottom - volTop) * (q.kcal / maxKcal).toFloat()
                val volumeHalf = half * .93f
                val corner = Offset(horizontal - volumeHalf, volBottom - h)
                val volume = Size(volumeHalf * 2, h)
                if (!line && bar != null && bar.close > bar.open && h > 1.dp.toPx()) {
                    drawRect(color, corner, volume, style = Stroke(.85.dp.toPx()))
                } else drawRect(color, corner, volume)
            }
        }
        if(line) {
            trace(tracePoints,intradayColor,1.45.dp.toPx(),2.5.dp.toPx())
            if(period==0) tracePoints.forEachIndexed { i,point->
                if(point!=null) {
                    val prior=quotes.getOrNull(i-1)?.close ?: quotes[i].base
                    val delta=(quotes[i].close?:0.0)-(prior?:0.0)
                    val tone=if(delta>0) rise else if(delta<0) fall else axis
                    if(i==cursor) drawCircle(tone.copy(alpha=.20f),10.dp.toPx(),point)
                    drawCircle(tone,4.dp.toPx(),point)
                }
            }
        }
        else {
            for(j in visible.reversed()) {
                val points=quotes.mapIndexed {i,q->q.ma[j]?.let {Offset(x(i),y(it))}}
                trace(points,colors[j],if(meansOnly) 1.65.dp.toPx() else 1.1.dp.toPx())
            }
            repeat(2){ j->
                trace(quotes.mapIndexed {i,q->q.volMa[j]?.let { Offset(x(i),volBottom-(volBottom-volTop)*(it/maxKcal).toFloat()) }},
                    colors[j],1.dp.toPx())
            }
        }
        if(macd) {
            val header=volBottom+12.dp.toPx()
            val a=volBottom+25.dp.toPx()
            val b=size.height-3.dp.toPx()
            val zero=(a+b)/2
            val scale=quotes.maxOf {maxOf(abs(it.dif),abs(it.dea),abs(it.macd))}.coerceAtLeast(.00001)
            fun my(v:Double)=zero-(zero-a)*(v/scale).toFloat()
            pen.textSize=11.5.dp.toPx()
            label(pen,"MACD(12,26,9)",axisX,header,axis,Paint.Align.LEFT)
            label(pen,quote.macd.pointDelta(),right*.35f,header,if(quote.macd>0) rise else fall)
            label(pen,"DIF "+quote.dif.price(),right*.593f,header,text)
            label(pen,"DEA "+quote.dea.price(),right-axisX,header,colors[1],Paint.Align.RIGHT)
            drawLine(rule,Offset(0f,zero),Offset(right,zero),border,pathEffect=dash)
            quotes.forEachIndexed { i,q->
                drawLine(if(q.macd>0) rise else fall,Offset(x(i),zero),Offset(x(i),my(q.macd)),min(1.15.dp.toPx(),spacing*.65f))
            }
            trace(quotes.mapIndexed {i,q->Offset(x(i),my(q.dif))},text,1.15.dp.toPx())
            trace(quotes.mapIndexed {i,q->Offset(x(i),my(q.dea))},colors[1],1.15.dp.toPx())
            if(cursor!=null && inspect) drawLine(guide,Offset(x(focus),a),Offset(x(focus),b),border,pathEffect=dash)
        }
        val ticks = min(quotes.size, if(period==0) 6 else if(period==4) 5 else (width / 65.dp.toPx()).toInt().coerceIn(2, 8))
        repeat(ticks) { j ->
            val i = if (ticks == 1) 0 else (j.toFloat() * quotes.lastIndex / (ticks - 1)).roundToInt()
            val q = quotes[i]
            val title = when (period) {
                0 -> if(q.activity) "运动" else if(q.sample) listOf("开盘","盘中","盘中","收盘")[q.slot!!] else q.slot?.let { slots[it] }?:"收盘"
                3 -> if(i==0 || i==quotes.lastIndex) "%02d/%02d".format(q.date.year%100,q.date.monthValue) else "${q.date.monthValue}月"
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
        if (!line && !meansOnly && bars.isNotEmpty() && room >= 15.dp.toPx() && abs(y(candleLow) - y(candleHigh)) > 34.dp.toPx()) {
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
        meansOnly -> date.stamp()+"  "+lengths.mapIndexed {i,n->"M$n "+quote?.ma?.getOrNull(i).price()}.joinToString("  ")
        bar == null && quote?.held!=null -> date.stamp()+"  沿用前值 "+quote.held.price()+"，无新增收盘"
        bar == null -> "${date.stamp()}  暂无有效指数"
        period == 0 && quote.sample -> "${date.stamp()}  模拟分时  ${bar.close.price()} 点"
        period == 0 && quote.activity -> "${date.stamp()}  运动后  ${bar.close.price()} 点"
        period == 0 && quote.slot==null -> "${date.stamp()}  全天收盘  ${bar.close.price()} 点"
        period == 0 -> "${date.stamp()}  ${slots[quote.slot!!]}后 ${bar.close.price()} 点"
        else -> {
            val last = if (period == 1 && !day.closed) "暂" else "收"
            "${date.stamp()}  开${bar.open.price()}  高${bar.high.price()}  低${bar.low.price()}  $last${bar.close.price()}"
        }
    }
    Text(head, color = ink, fontSize = 11.sp, lineHeight = 17.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.sp, modifier = Modifier.padding(top = 4.dp))
    if (bar != null && !quote.sample) {
        val meals = day.meals.filter { period != 0 || quote.slot==null || it.slot == quote.slot }.joinToString("  ") { meal ->
            val content = if (meal.skipped) "已跳过" else meal.foods.joinToString("、") { it.name }
            "${slots[meal.slot]} $content"
        }
        val description=when {
            quote.activity -> "额外运动 ${day.workouts.filter {it.extra}.sumOf {it.minutes}} 分钟  ·  ${day.extraKcal} kcal"
            period in 2..3 -> "最后一天 · $meals"
            else -> meals
        }
        Text(description, color = muted, fontSize = 12.sp,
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
