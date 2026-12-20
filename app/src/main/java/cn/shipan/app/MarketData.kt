package cn.shipan.app

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.*
import kotlin.random.Random

val headline=listOf(STATUS,4,5)
val indices=headline+metrics.indices
val periods = listOf("分时","日K","周K","月K","五日")
val lengths = listOf(5,10,20,30)
fun LocalDate.bucket(period:Int) = when(period) {
    2 -> minusDays(dayOfWeek.value-1L)
    3 -> withDayOfMonth(1)
    else -> this
}

data class Quote(val date:LocalDate, val bar:Bar?, val kcal:Double?, val held:Double?=null,
    val slot:Int?=null, val sample:Boolean=false, val base:Double?=bar?.open?:held,
    val ma:List<Double?> = emptyList(), val volMa:List<Double?> = emptyList(),
    val dif:Double=0.0, val dea:Double=0.0, val activity:Boolean=false) {
    val close get()=bar?.close?:held
    val delta get()=base?.let { close?.minus(it) }
    val percent get()=change(close,base)
    val macd get()=2*(dif-dea)
}

const val DAILY_LIMIT = .10
private const val SEED_SWING = .015
internal const val CENTS_PER_UNIT = POINTS_PER_UNIT * 100.0

// Limit the rounded price too, so a fraction of a cent can't push it past the cap.
internal fun settle(open:Double, rate:Double):Double {
    val cents=round(open*CENTS_PER_UNIT)
    val limit=floor(cents*DAILY_LIMIT)
    val delta=round(cents*rate).coerceIn(-limit,limit)
    return max(1000.0*100,cents+delta)/CENTS_PER_UNIT
}

fun marketRate(score:Double,parts:List<Double?>,metric:Int):Double {
    require(metric in indices)
    val weighted=weightedMatch(parts,metric) ?: return 0.0
    val quality=when(metric) {
        STATUS -> earnedPoints(score,parts).let { it / if(it<0) 30.0 else 40.0 }
        in 0..3 -> (weighted-82)/18
        else -> {
            val goal=(weighted-78)/22
            val weakest=(parts.filterNotNull().min()-55)/45
            minOf(goal,(parts[0]!!-82)/18,.8*weakest+.2*goal,(parts[3]!!-60)/40)
        }
    }
    // Keep routine swings modest. A large shortfall or excess can hit limit down.
    val severity=when(metric) {
        in 0..3 -> weighted
        4,5 -> minOf(weighted,parts[0]!!,40.0+.6*parts[3]!!)
        else -> minOf(weighted,parts[0]!!)
    }
    val stress=((65.0-severity)/50.0).coerceIn(0.0,1.0)
    val normal=.015*tanh(2.25*quality)
    return normal + (-DAILY_LIMIT-normal)*stress*stress
}
// Every point starts from the same previous close. No compounding between meals.
internal fun Double.mealLimit()=coerceIn(-.015,.015)
private fun mealRate(point:Point,metric:Int) =
    marketRate(point.score,point.parts,metric).mealLimit()

fun Report.project(open:Double,metric:Int)=score?.let {
    val rate=marketRate(it,parts,metric)
    val diet=if(slot!=null) rate.mealLimit() else rate+(DAILY_LIMIT-rate)*precision
    settle(open,diet+if(metric in headline) activityBonus else 0.0)
}

// The activity point follows the meals, leaving each meal's original quote intact.
private fun Report.activityPrice(open:Double,metric:Int):Double? {
    if(activityBonus<=0.0 || metric !in headline) return null
    val last=points.lastOrNull() ?: return null
    return settle(open,mealRate(last,metric)+activityBonus)
}
fun marketReport(day:Day,metric:Int,open:Double):Report {
    val r=evaluate(day)
    val points=r.points.map { it.copy(score=settle(open,mealRate(it,metric))) }
    val close=r.project(open,metric)
    val bar=close?.let {
        val all=points.map { p->p.score } + listOfNotNull(open,it,r.activityPrice(open,metric))
        Bar(day.date,open,all.max(),all.min(),it)
    }
    return r.copy(score=close,points=points,bar=bar)
}

// A reproducible price-only launch history. No synthetic meals enter a personal book.
private fun initialPrice(metric:Int)=
    (BASE_POINTS+listOf(0.0,-52.76,91.04,16.55,-19.81,48.73,-61.35)[indices.indexOf(metric)])/POINTS_PER_UNIT

private fun seed(first:LocalDate,n:Int,metric:Int):List<Quote> {
    val rng=Random(18118+metric*239)
    val finish=initialPrice(metric)
    var open=0.0
    var residual=0.0
    val drift=List(n) { i->
        val t=(i+1.0)/n
        residual=(residual*.956+rng.nextDouble(-.009,.009))
        val curve=1-(1-t).pow(3.2)
        curve*(1+residual+.018*sin(37*t)+.014*sin(16*t)+.055*(1-t).pow(2)*sin(53*t))
    }
    // Work backwards from the launch price. Keep the original path wherever
    // possible, easing the steep early climb without shifting the last close.
    val closes=drift.map { round(finish*it/drift.last()*CENTS_PER_UNIT) }.toMutableList()
    val limits=Random(9247+metric)
    for(i in n-2 downTo 0) {
        val next=closes[i+1]
        val cap=SEED_SWING*limits.nextDouble(.50,1.0)
        closes[i]=closes[i].coerceIn(ceil(next/(1+cap)),floor(next/(1-SEED_SWING)))
    }
    return closes.mapIndexed { i,cents->
        val date=first.plusDays(i.toLong())
        val close=cents/CENTS_PER_UNIT
        val gap=if(i==0) 0.0 else open*rng.nextDouble(-.0024,.0024)
        val start=open+gap
        val high=min(max(start,close)*(1+rng.nextDouble(.0004,.005)),
            if(i==0) Double.POSITIVE_INFINITY else open*(1+SEED_SWING))
        val low=max(min(start,close)*(1-rng.nextDouble(.0004,.005)),open*(1-SEED_SWING))
        Quote(date,Bar(date,start,high,low,close),rng.nextInt(1470,2460).toDouble(),sample=true,base=open)
            .also {open=close}
    }
}

class MarketData(val days:List<Day>,val today:LocalDate,anchor:LocalDate,sim:Boolean) {
    private val records=days.associateBy { it.date }
    private val first=minOf(anchor,days.filterNot {it.seeded}.minOfOrNull {it.date}?:anchor)
    private val count=if(sim) (365-ChronoUnit.DAYS.between(first,anchor).toInt()).coerceIn(90,365) else 365
    val start=first.minusDays(count.toLong())
    private val seedKcal=records.filterValues {it.seeded}.mapValues {evaluate(it.value).totals[0]}
    private val cache=mutableMapOf<Int,List<Quote>>()
    fun daily(metric:Int):List<Quote> = cache.getOrPut(metric) {
        val history=seed(start,count,metric).map { q->
            seedKcal[q.date]?.let {q.copy(kcal=it)}?:q
        }
        var open=history.last().close!!
        history+(0L..ChronoUnit.DAYS.between(first,today)).map { i->
            val date=first.plusDays(i)
            val d=records[date]
            val report=d?.let {marketReport(it,metric,open)}
            val bar=report?.bar?.takeIf { d.closed || date==today }
            val q=Quote(date,bar,report?.totals?.first(),if(bar==null) open else null,base=open)
            if(bar!=null && d.closed) open=bar.close
            q
        }
    }
    fun at(date:LocalDate,metric:Int):Quote {
        val i=ChronoUnit.DAYS.between(start,date).toInt()
        return daily(metric).getOrNull(i)?:Quote(date,null,null)
    }
    fun open(date:LocalDate,metric:Int)=at(date,metric).base?:BASE_POINTS/POINTS_PER_UNIT
    fun editOpen(date:LocalDate,metric:Int)=if(date<first) initialPrice(metric) else open(date,metric)
    fun intraday(d:Day,metric:Int):List<Quote> {
        val q=at(d.date,metric)
        val base=open(d.date,metric)
        if(q.sample && q.bar!=null) {
            val b=q.bar
            val path=if(b.close>b.open) listOf(b.open,b.low,b.high,b.close) else listOf(b.open,b.high,b.low,b.close)
            return path.mapIndexed { i,v->
                Quote(d.date,Bar(d.date,v,v,v,v),q.kcal?.div(4),slot=i,sample=true,base=base)
            }
        }
        val report=evaluate(d)
        val quotes=report.points.map { p->
            val price=settle(base,mealRate(p,metric))
            val kcal=d.meals.first { it.slot==p.slot }.foods.sumOf { it.values[0]!! }
            Quote(d.date,Bar(d.date,price,price,price,price),kcal,slot=p.slot,base=base)
        }
        val bonus=report.activityPrice(base,metric)
        val final=report.project(base,metric)
        return buildList {
            addAll(quotes)
            if(bonus!=null) add(Quote(d.date,Bar(d.date,bonus,bonus,bonus,bonus),null,base=base,activity=true))
            if(d.closed && final!=null) add(Quote(d.date,Bar(d.date,final,final,final,final),null,base=base))
        }
    }
    fun series(metric:Int,period:Int,day:Day):List<Quote> = when(period) {
        0 -> intraday(day,metric)
        4 -> indicators((4L downTo 0L).flatMap { offset->
            val date=day.date.minusDays(offset)
            val q=at(date,metric)
            intraday(records[date]?:Day(date),metric).ifEmpty { listOf(q) }
        })
        else -> indicators(groupQuotes(daily(metric),period))
    }
}

fun groupQuotes(daily:List<Quote>,period:Int):List<Quote> {
    if(period==1) return daily
    return daily.groupBy { it.date.bucket(period) }.values.map { group->
        val last=group.last()
        val bars=group.mapNotNull {it.bar}
        val bar=if(bars.isEmpty()) null else Bar(last.date,bars.first().open,bars.maxOf {it.high},
            bars.minOf {it.low},bars.last().close,bars.size)
        Quote(last.date,bar,group.mapNotNull {it.kcal}.takeIf {it.isNotEmpty()}?.sum(),
            if(bar==null) last.close else null,sample=group.any {it.sample},base=group.first().base)
    }
}
fun indicators(series:List<Quote>):List<Quote> {
    val prices=series.map {it.bar?.close}
    val ma=lengths.map { n->movingAverage(prices,n).mapIndexed {i,m->if(i+1<n) null else m} }
    val vol=lengths.take(2).map { n->movingAverage(series.map {it.kcal},n).mapIndexed {i,m->if(i+1<n) null else m} }
    var fast=prices.firstOrNull {it!=null}?:0.0
    var slow=fast
    var signal=0.0
    return series.mapIndexed { i,q->
        q.bar?.let {
            fast+=(it.close-fast)*2/13
            slow+=(it.close-slow)*2/27
            signal+=(fast-slow-signal)*.2
        }
        q.copy(ma=ma.map {it[i]?.value},volMa=vol.map {it[i]?.value},dif=fast-slow,dea=signal)
    }
}
