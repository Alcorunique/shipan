package cn.shipan.app

import kotlin.math.roundToInt

// Adult Compendium (2024), codes 17200, 12020 and 01016. Subtract resting MET.
val exerciseNames=listOf("快走","慢跑","骑行","手填")
private val mets=listOf(4.8,7.5,7.0)
@kotlinx.serialization.Serializable
data class Workout(val kind:Int,val minutes:Int,val kcal:Int,val extra:Boolean) {
    init {
        require(kind in exerciseNames.indices && minutes in 0..1440 &&
            (kind==3 || minutes>0) && kcal in 1..20000)
    }
}

fun exerciseEstimate(kind:Int,minutes:Int,kg:Double?):Int? {
    if(kind !in mets.indices || minutes !in 1..1440 || kg==null || kg !in 30.0..250.0) return null
    return ((mets[kind]-1)*kg*minutes/60).roundToInt().takeIf {it in 1..20000}
}

val Day.extraKcal get()=workouts.filter {it.extra}.sumOf {it.kcal}
// Apply once to the day's return, never to meal targets or raw intake.
val Day.activityBonus:Double get() =
    workouts.filter { it.extra }.sumOf { it.minutes }.coerceAtMost(60) / 10000.0

fun Day.withMeal(meal:Meal):Day {
    val updated=if(meals.any {it.slot==meal.slot}) meals.map {if(it.slot==meal.slot) meal else it} else meals+meal
    val changed=copy(meals=updated,seeded=false)
    return changed.copy(closed=closed && changed.ready())
}

data class Projection(val before:Double?,val after:Double?,val base:Double,val final:Double?) {
    val delta get()=before?.let {after?.minus(it)}
    val percent get()=change(after,base)
    val closingPercent get()=change(final,base)
}

fun MarketData.forecast(day:Day,proposed:Day,metric:Int=STATUS):Projection {
    val base=editOpen(day.date,metric)
    val current=at(day.date,metric)
    val before=if(current.sample) base else current.close?:base
    val after=when {
        !proposed.closed && day.date<today -> base
        proposed.meals.isEmpty() -> base
        else -> evaluate(proposed).project(base,metric) ?: base
    }
    val final=if(proposed.ready()) evaluate(proposed.copy(closed=true)).project(base,metric) else null
    return Projection(before,after,base,final)
}
