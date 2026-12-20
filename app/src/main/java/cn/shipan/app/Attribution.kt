package cn.shipan.app

import kotlin.math.abs
import kotlin.math.roundToLong

// Values are hundredths of a displayed index point, not internal chart units.
internal fun Double.priceCents()=(this*CENTS_PER_UNIT).roundToLong()
internal data class Impact(val label:String,val cents:Long,val nutrient:Int?=null)

internal data class IntradayMove(
    val quote:Quote, val before:Double, val previousLabel:String,
    val impacts:List<Impact>, val parts:List<Double> = emptyList(),
    val priorParts:List<Double> = emptyList(), val intake:List<Double> = emptyList(),
    val fraction:Double=0.0
) {
    val label get()=quote.nodeLabel()
    val cents get()=quote.close!!.priceCents()-before.priceCents()
    val largest get()=impacts.filter {it.cents!=0L}.maxByOrNull {abs(it.cents)}
}

internal fun Quote.nodeLabel()=when {
    sample -> listOf("开盘","盘中一","盘中二","收盘")[slot!!]
    activity -> "运动"
    else -> slot?.let {slots[it]} ?: "收盘"
}

// Shapley decomposition over four matching scores. Each of the 16 subsets is
// priced with the very same caps and rounding used for the actual chart.
private fun nutrientImpacts(base:Double,metric:Int,from:List<Double>,to:List<Double>,bonus:Double):List<Impact> {
    val values=LongArray(16) { mask->
        val parts=List(4) {i-> if(mask and (1 shl i)==0) from[i] else to[i]}
        val rate=marketRate(indexOfParts(parts),parts,metric).mealLimit()
        settle(base,rate+bonus).priceCents()
    }
    // A subset of k earlier nutrients occurs in k! (3-k)! of the 24 orders.
    val frequency=intArrayOf(6,2,2,6)
    val sums=LongArray(4) { i->
        val bit=1 shl i
        (0..15).sumOf {mask->
            if(mask and bit!=0) 0L else (values[mask or bit]-values[mask])*frequency[mask.countOneBits()]
        }
    }
    // Largest remainders preserve the exact quoted delta, including negative moves.
    val result=LongArray(4){Math.floorDiv(sums[it],24L)}
    val remaining=(values.last()-values.first()-result.sum()).toInt()
    sums.indices.sortedByDescending {Math.floorMod(sums[it],24L)}.take(remaining).forEach { result[it]++ }
    return metrics.indices.map { Impact(metrics[it],result[it],it) }
}

internal fun intradayMoves(day:Day,metric:Int,quotes:List<Quote>):List<IntradayMove> {
    if(quotes.isEmpty()) return emptyList()
    val r=evaluate(day)
    val base=quotes.first().base!!
    // All seven formulas give zero return when every match is 82.
    var prior=List(4){82.0}
    var bonus=0.0
    return quotes.mapIndexed { index,q->
        val previous=quotes.getOrNull(index-1)
        val before=previous?.close ?: base
        val previousLabel=previous?.nodeLabel() ?: "前收"
        val change=q.close!!.priceCents()-before.priceCents()
        when {
            q.sample -> IntradayMove(q,before,previousLabel,emptyList())
            q.activity -> {
                bonus=r.activityBonus
                IntradayMove(q,before,previousLabel,listOf(Impact("额外运动",change)))
            }
            else -> {
                val slot=q.slot
                val meal=slot?.let {s->day.meals.first {it.slot==s}}
                val parts=if(slot==null) r.parts.map {it!!} else r.points.first {it.slot==slot}.parts
                val fraction=if(slot==null) 1.0 else day.plan.ratios[slot]/100.0
                val intake=if(meal==null) r.totals.map {it!!}
                    else metrics.indices.map {i->meal.foods.sumOf {it.values[i]!!}}
                val impacts=nutrientImpacts(base,metric,prior,parts,bonus).toMutableList()
                if(slot==null) {
                    // Compare meals first, then remove the single-meal limit and apply
                    // the closing adjustment. Activity is already in the previous node.
                    val rate=marketRate(r.score!!,r.parts,metric)
                    val regular=settle(base,rate+bonus).priceCents()
                    val release=regular-settle(base,rate.mealLimit()+bonus).priceCents()
                    val precision=q.close!!.priceCents()-regular
                    if(release!=0L) impacts.add(Impact("全天结算限幅",release))
                    if(precision!=0L) impacts.add(Impact("全天精准达标",precision))
                }
                IntradayMove(q,before,previousLabel,impacts,parts,prior,intake,fraction).also {prior=parts}
            }
        }
    }
}
